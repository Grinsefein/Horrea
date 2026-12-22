package com.lateinlabs.pocketdrive

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.IntentCompat
import com.lateinlabs.pocketdrive.data.notifications.DriveNotificationHelper
import com.lateinlabs.pocketdrive.ui.PocketDriveApp
import com.lateinlabs.pocketdrive.ui.components.IncomingSharePayload
import com.lateinlabs.pocketdrive.widget.PocketDriveWidgetProvider

class MainActivity : ComponentActivity() {
    private val shortcutActionState = mutableStateOf<String?>(null)
    private val incomingShareState = mutableStateOf<IncomingSharePayload?>(null)
    private val authCallbackUriState = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DriveNotificationHelper.ensureChannels(this)
        handleIncomingIntent(intent)
        enableEdgeToEdge()
        setContent {
            PocketDriveApp(
                initialShortcutAction = shortcutActionState.value,
                incomingShare = incomingShareState.value,
                onConsumeIncomingShare = { incomingShareState.value = null },
                authCallbackUri = authCallbackUriState.value,
                onConsumeAuthCallback = { authCallbackUriState.value = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == Intent.ACTION_VIEW) {
            val data = intent.data
            if (data != null &&
                data.scheme.equals("pocketdrive", ignoreCase = true) &&
                data.host.equals("auth", ignoreCase = true) &&
                data.path?.startsWith("/callback") == true
            ) {
                authCallbackUriState.value = data
                return
            }
        }
        shortcutActionState.value = intent.getStringExtra(PocketDriveWidgetProvider.EXTRA_SHORTCUT_ACTION)
        val parsed = parseIncomingShare(intent)
        if (parsed != null && !parsed.isEmpty) {
            incomingShareState.value = parsed
        }
    }

    companion object {
        fun parseIncomingShare(intent: Intent): IncomingSharePayload? {
            return when (intent.action) {
                Intent.ACTION_SEND -> {
                    val stream = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                    val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
                    val uris = if (stream != null) listOf(stream) else emptyList()
                    IncomingSharePayload(
                        uris = uris,
                        sharedText = text,
                        suggestedTitle = subject
                    ).takeIf { !it.isEmpty }
                }
                Intent.ACTION_SEND_MULTIPLE -> {
                    val streams = IntentCompat.getParcelableArrayListExtra(
                        intent,
                        Intent.EXTRA_STREAM,
                        Uri::class.java
                    ).orEmpty()
                    val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
                    IncomingSharePayload(
                        uris = streams,
                        suggestedTitle = subject
                    ).takeIf { !it.isEmpty }
                }
                else -> null
            }
        }
    }
}
