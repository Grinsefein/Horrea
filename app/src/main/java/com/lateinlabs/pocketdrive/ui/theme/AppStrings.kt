package com.lateinlabs.pocketdrive.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import com.lateinlabs.pocketdrive.data.local.AppLanguage
import java.util.Locale

@Immutable
data class AppStrings(
    val searchInDrive: String = "Search in Drive",
    val navHome: String = "Home",
    val navStarred: String = "Starred",
    val navShared: String = "Shared",
    val navFiles: String = "Files",
    val actionNew: String = "New",
    val drawerMyDrive: String = "My Drive",
    val drawerRecent: String = "Recent",
    val drawerOffline: String = "Offline",
    val drawerSpam: String = "Spam",
    val drawerTrash: String = "Trash",
    val drawerStorage: String = "Storage",
    val drawerSettings: String = "Settings",
    val settingsAccountSection: String = "Account",
    val settingsSyncBackupSection: String = "Sync, Backup & Access",
    val settingsPersonalizationSection: String = "Personalization & Quality",
    val settingsNotificationsSection: String = "Notifications",
    val settingsStorageSharingSection: String = "Storage & Sharing",
    val settingsServerAdminSection: String = "Server & Administration",
    val appLanguage: String = "App language",
    val automaticBackup: String = "Automatic backup",
    val networkUsage: String = "Network usage",
    val syncStatus: String = "Sync status",
    val readOnlyMode: String = "Read-only mode",
    val notificationCategories: String = "Notification categories",
    val chooseTheme: String = "Theme",
    val themeColors: String = "Primary & secondary color",
    val hapticFeedback: String = "Haptic feedback",
    val sharingQuality: String = "Quality for sharing",
    val releaseStorage: String = "Release storage"
)

private val EnglishStrings = AppStrings()

private val GermanStrings = AppStrings(
    searchInDrive = "In Drive suchen",
    navHome = "Start",
    navStarred = "Markiert",
    navShared = "Geteilt",
    navFiles = "Dateien",
    actionNew = "Neu",
    drawerMyDrive = "Meine Ablage",
    drawerRecent = "Zuletzt",
    drawerOffline = "Offline",
    drawerSpam = "Spam",
    drawerTrash = "Papierkorb",
    drawerStorage = "Speicherplatz",
    drawerSettings = "Einstellungen",
    settingsAccountSection = "Konto",
    settingsSyncBackupSection = "Synchronisation, Backup & Zugriff",
    settingsPersonalizationSection = "Personalisierung & Qualität",
    settingsNotificationsSection = "Benachrichtigungen",
    settingsStorageSharingSection = "Speicher & Freigabe",
    settingsServerAdminSection = "Server & Verwaltung",
    appLanguage = "App-Sprache",
    automaticBackup = "Automatisches Backup",
    networkUsage = "Netzwerk",
    syncStatus = "Sync-Status",
    readOnlyMode = "Schreibgeschützter Modus",
    notificationCategories = "Benachrichtigungskategorien",
    chooseTheme = "Design",
    themeColors = "Primär- & Sekundärfarbe",
    hapticFeedback = "Haptisches Feedback",
    sharingQuality = "Qualität beim Teilen",
    releaseStorage = "Speicher freigeben"
)

private val SpanishStrings = AppStrings(
    searchInDrive = "Buscar en Drive",
    navHome = "Inicio",
    navStarred = "Destacados",
    navShared = "Compartido",
    navFiles = "Archivos",
    actionNew = "Nuevo",
    drawerMyDrive = "Mi unidad",
    drawerRecent = "Recientes",
    drawerOffline = "Sin conexión",
    drawerSpam = "Spam",
    drawerTrash = "Papelera",
    drawerStorage = "Almacenamiento",
    drawerSettings = "Ajustes",
    settingsAccountSection = "Cuenta",
    settingsSyncBackupSection = "Sincronización, Copia y Acceso",
    settingsPersonalizationSection = "Personalización y Calidad",
    settingsNotificationsSection = "Notificaciones",
    settingsStorageSharingSection = "Almacenamiento y Uso Compartido",
    settingsServerAdminSection = "Servidor y Administración",
    appLanguage = "Idioma de la app",
    automaticBackup = "Copia automática",
    networkUsage = "Red",
    syncStatus = "Estado de sincronización",
    readOnlyMode = "Modo solo lectura",
    notificationCategories = "Categorías de notificaciones",
    chooseTheme = "Tema",
    themeColors = "Color primario y secundario",
    hapticFeedback = "Respuesta háptica",
    sharingQuality = "Calidad al compartir",
    releaseStorage = "Liberar almacenamiento"
)

private val FrenchStrings = AppStrings(
    searchInDrive = "Rechercher dans Drive",
    navHome = "Accueil",
    navStarred = "Suivis",
    navShared = "Partagés",
    navFiles = "Fichiers",
    actionNew = "Nouveau",
    drawerMyDrive = "Mon Drive",
    drawerRecent = "Récents",
    drawerOffline = "Hors connexion",
    drawerSpam = "Spam",
    drawerTrash = "Corbeille",
    drawerStorage = "Stockage",
    drawerSettings = "Paramètres",
    settingsAccountSection = "Compte",
    settingsSyncBackupSection = "Synchronisation, Sauvegarde & Accès",
    settingsPersonalizationSection = "Personnalisation & Qualité",
    settingsNotificationsSection = "Notifications",
    settingsStorageSharingSection = "Stockage & Partage",
    settingsServerAdminSection = "Serveur & Administration",
    appLanguage = "Langue de l'application",
    automaticBackup = "Sauvegarde automatique",
    networkUsage = "Réseau",
    syncStatus = "État de synchronisation",
    readOnlyMode = "Mode lecture seule",
    notificationCategories = "Catégories de notifications",
    chooseTheme = "Thème",
    themeColors = "Couleurs principale et secondaire",
    hapticFeedback = "Retour haptique",
    sharingQuality = "Qualité de partage",
    releaseStorage = "Libérer du stockage"
)

fun resolveAppStrings(language: AppLanguage): AppStrings {
    val langCode = if (language == AppLanguage.SYSTEM) {
        Locale.getDefault().language.lowercase()
    } else {
        language.tag.lowercase()
    }
    return when {
        langCode.startsWith("de") -> GermanStrings
        langCode.startsWith("es") -> SpanishStrings
        langCode.startsWith("fr") -> FrenchStrings
        else -> EnglishStrings
    }
}

val LocalAppStrings = staticCompositionLocalOf { EnglishStrings }
