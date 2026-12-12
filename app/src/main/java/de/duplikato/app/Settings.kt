package de.duplikato.app

import android.content.Context

/** Alle Einstellungen der App. */
data class AppSettings(
    val similarEnabled: Boolean = false,
    /** Maximaler Bitabstand (von 64) für „ähnlich“. */
    val similarThreshold: Int = 8,
    val trashEnabled: Boolean = true,
    val trashDays: Int = 30,
    val cacheEnabled: Boolean = true,
    val protectedFolders: Set<String> = emptySet(),
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load() = AppSettings(
        similarEnabled = prefs.getBoolean("similarEnabled", false),
        similarThreshold = prefs.getInt("similarThreshold", 8),
        trashEnabled = prefs.getBoolean("trashEnabled", true),
        trashDays = prefs.getInt("trashDays", 30),
        cacheEnabled = prefs.getBoolean("cacheEnabled", true),
        protectedFolders = prefs.getStringSet("protectedFolders", emptySet())!!.toSet(),
    )

    fun save(s: AppSettings) {
        prefs.edit()
            .putBoolean("similarEnabled", s.similarEnabled)
            .putInt("similarThreshold", s.similarThreshold)
            .putBoolean("trashEnabled", s.trashEnabled)
            .putInt("trashDays", s.trashDays)
            .putBoolean("cacheEnabled", s.cacheEnabled)
            .putStringSet("protectedFolders", s.protectedFolders)
            .apply()
    }
}
