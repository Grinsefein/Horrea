package com.lateinlabs.pocketdrive.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lateinlabs.pocketdrive.ui.theme.JetBrainsMonoFamily

private enum class EditorMode(val label: String) {
    PREVIEW("Preview"),
    EDIT("Edit"),
    SPLIT("Split")
}

@Composable
fun MarkdownLiveEditor(
    fileName: String,
    text: String,
    onTextChange: (String) -> Unit,
    isDirty: Boolean,
    isReadOnly: Boolean,
    onSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isMarkdown = remember(fileName) {
        fileName.endsWith(".md", ignoreCase = true) ||
            fileName.endsWith(".markdown", ignoreCase = true) ||
            fileName.endsWith(".txt", ignoreCase = true)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val canSplit = maxWidth >= 680.dp && isMarkdown
        var mode by remember(isMarkdown, canSplit) {
            mutableStateOf(
                when {
                    canSplit -> EditorMode.SPLIT
                    isMarkdown -> EditorMode.PREVIEW
                    else -> EditorMode.EDIT
                }
            )
        }
        val activeMode = if (mode == EditorMode.SPLIT && !canSplit) EditorMode.PREVIEW else mode

        Column(modifier = Modifier.fillMaxSize()) {
            // Compact toolbar
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isMarkdown) {
                        FilterChip(
                            selected = activeMode == EditorMode.PREVIEW,
                            onClick = { mode = EditorMode.PREVIEW },
                            label = { Text("Preview") },
                            leadingIcon = { Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.testTag("editor_mode_preview")
                        )
                        if (!isReadOnly) {
                            FilterChip(
                                selected = activeMode == EditorMode.EDIT,
                                onClick = { mode = EditorMode.EDIT },
                                label = { Text("Edit") },
                                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                modifier = Modifier.testTag("editor_mode_edit")
                            )
                        }
                        if (canSplit && !isReadOnly) {
                            FilterChip(
                                selected = activeMode == EditorMode.SPLIT,
                                onClick = { mode = EditorMode.SPLIT },
                                label = { Text("Split") },
                                leadingIcon = { Icon(Icons.Filled.VerticalSplit, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                modifier = Modifier.testTag("editor_mode_split")
                            )
                        }
                    } else {
                        Text(
                            text = if (isReadOnly) "Read-only" else "Plain text / code editor",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (!isReadOnly && isDirty) {
                        Button(
                            onClick = onSave,
                            modifier = Modifier.testTag("editor_save_button")
                        ) {
                            Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save")
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            AnimatedContent(
                targetState = activeMode,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "markdown_editor_mode",
                modifier = Modifier.weight(1f)
            ) { current ->
                when (current) {
                    EditorMode.PREVIEW -> {
                        MarkdownRenderedPane(
                            markdown = text,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("markdown_preview_pane")
                        )
                    }
                    EditorMode.EDIT -> {
                        PlainEditorPane(
                            text = text,
                            readOnly = isReadOnly,
                            monospace = !isMarkdown,
                            onTextChange = onTextChange,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("markdown_edit_pane")
                        )
                    }
                    EditorMode.SPLIT -> {
                        Row(modifier = Modifier.fillMaxSize()) {
                            PlainEditorPane(
                                text = text,
                                readOnly = isReadOnly,
                                monospace = false,
                                onTextChange = onTextChange,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .testTag("markdown_edit_pane")
                            )
                            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            MarkdownRenderedPane(
                                markdown = text,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .testTag("markdown_preview_pane")
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlainEditorPane(
    text: String,
    readOnly: Boolean,
    monospace: Boolean,
    onTextChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val textColor = MaterialTheme.colorScheme.onSurface
    val scroll = rememberScrollState()
    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(scroll)
            .padding(16.dp)
    ) {
        if (text.isEmpty()) {
            Text(
                text = "Start writing… Supports # headings, **bold**, *italic*, - lists, [ ] tasks, and ```code```.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
        }
        BasicTextField(
            value = text,
            onValueChange = onTextChange,
            readOnly = readOnly,
            textStyle = TextStyle(
                color = textColor,
                fontFamily = if (monospace) JetBrainsMonoFamily else FontFamily.Default,
                fontSize = if (monospace) 13.5.sp else 15.sp,
                lineHeight = 23.sp
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun MarkdownRenderedPane(
    markdown: String,
    modifier: Modifier = Modifier
) {
    val lines = remember(markdown) { markdown.lines() }
    val scroll = rememberScrollState()
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(scroll)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (markdown.isBlank()) {
            Text(
                text = "Nothing to preview yet",
                style = MaterialTheme.typography.bodyMedium,
                color = muted
            )
            return@Column
        }

        var inCodeBlock = false
        val codeBuffer = mutableListOf<String>()

        @Composable
        fun flushCodeBlock() {
            if (codeBuffer.isNotEmpty()) {
                val blockText = codeBuffer.joinToString("\n")
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(codeBg)
                        .padding(12.dp)
                ) {
                    Text(
                        text = blockText,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 12.5.sp,
                        lineHeight = 19.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                codeBuffer.clear()
            }
        }

        lines.forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.startsWith("```")) {
                if (inCodeBlock) {
                    inCodeBlock = false
                    flushCodeBlock()
                } else {
                    inCodeBlock = true
                }
                return@forEach
            }
            if (inCodeBlock) {
                codeBuffer += rawLine
                return@forEach
            }

            when {
                trimmed.isEmpty() -> Spacer(Modifier.height(4.dp))
                trimmed == "---" || trimmed == "***" -> {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                }
                trimmed.startsWith("### ") -> Text(
                    text = parseInlineMarkdown(trimmed.removePrefix("### "), codeBg),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 6.dp)
                )
                trimmed.startsWith("## ") -> Text(
                    text = parseInlineMarkdown(trimmed.removePrefix("## "), codeBg),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp)
                )
                trimmed.startsWith("# ") -> Text(
                    text = parseInlineMarkdown(trimmed.removePrefix("# "), codeBg),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 6.dp)
                )
                trimmed.startsWith("- [x] ", ignoreCase = true) || trimmed.startsWith("- [ ] ") -> {
                    val checked = trimmed.startsWith("- [x] ", ignoreCase = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (checked) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank,
                            contentDescription = if (checked) "Completed" else "Pending",
                            tint = if (checked) primary else muted,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = parseInlineMarkdown(trimmed.substring(6), codeBg),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodyLarge,
                            color = primary,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        Text(
                            text = parseInlineMarkdown(trimmed.substring(2), codeBg),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
                trimmed.startsWith("> ") -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(20.dp)
                                .background(primary)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = parseInlineMarkdown(trimmed.substring(2), codeBg),
                            style = MaterialTheme.typography.bodyMedium,
                            fontStyle = FontStyle.Italic,
                            color = muted
                        )
                    }
                }
                else -> Text(
                    text = parseInlineMarkdown(rawLine, codeBg),
                    style = MaterialTheme.typography.bodyLarge,
                    lineHeight = 23.sp
                )
            }
        }
        flushCodeBlock()
    }
}

private fun parseInlineMarkdown(input: String, codeBg: androidx.compose.ui.graphics.Color): AnnotatedString {
    return buildAnnotatedString {
        var i = 0
        while (i < input.length) {
            when {
                input.startsWith("**", i) -> {
                    val end = input.indexOf("**", i + 2)
                    if (end > i + 2) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                            append(input.substring(i + 2, end))
                        }
                        i = end + 2
                    } else {
                        append("**"); i += 2
                    }
                }
                input[i] == '`' -> {
                    val end = input.indexOf('`', i + 1)
                    if (end > i + 1) {
                        withStyle(SpanStyle(fontFamily = JetBrainsMonoFamily, background = codeBg, fontSize = 13.sp)) {
                            append(" ${input.substring(i + 1, end)} ")
                        }
                        i = end + 1
                    } else {
                        append('`'); i++
                    }
                }
                input[i] == '*' -> {
                    val end = input.indexOf('*', i + 1)
                    if (end > i + 1) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                            append(input.substring(i + 1, end))
                        }
                        i = end + 1
                    } else {
                        append('*'); i++
                    }
                }
                else -> {
                    append(input[i]); i++
                }
            }
        }
    }
}
