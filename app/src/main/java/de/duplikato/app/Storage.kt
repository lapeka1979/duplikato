package de.duplikato.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File

/** Alles rund um Speicherzugriff, Berechtigungen und das Löschen von Dateien. */
object Storage {

    /** Hat die App Zugriff auf den gesamten Speicher? */
    fun hasFullAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            LEGACY_PERMISSIONS.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        }

    val LEGACY_PERMISSIONS = arrayOf(
        Manifest.permission.READ_EXTERNAL_STORAGE,
        Manifest.permission.WRITE_EXTERNAL_STORAGE,
    )

    /** Intent für die Systemeinstellung "Zugriff auf alle Dateien" (Android 11+). */
    fun allFilesAccessIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )

    fun allFilesAccessFallbackIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)

    /** Alle eingehängten Speicher: interner Speicher und SD-Karten / USB-Sticks. */
    fun storageRoots(context: Context): List<File> {
        val roots = LinkedHashSet<File>()
        @Suppress("DEPRECATION")
        roots += Environment.getExternalStorageDirectory()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val sm = context.getSystemService(StorageManager::class.java)
            sm?.storageVolumes?.forEach { volume ->
                if (volume.state == Environment.MEDIA_MOUNTED) volume.directory?.let { roots += it }
            }
        } else {
            // .../Android/data/<paket>/files → Wurzel des Speichers
            context.getExternalFilesDirs(null).filterNotNull().forEach { dir ->
                val path = dir.absolutePath
                val idx = path.indexOf("/Android/data/")
                if (idx > 0) roots += File(path.substring(0, idx))
            }
        }
        return roots.filter { it.isDirectory && it.canRead() }
    }

    /** Löscht eine Datei und meldet das der Mediathek, damit sie aus der Galerie verschwindet. */
    fun delete(context: Context, paths: List<String>): Set<String> {
        val deleted = mutableSetOf<String>()
        for (path in paths) {
            val file = File(path)
            if (file.delete() || !file.exists()) deleted += path
        }
        if (deleted.isNotEmpty()) {
            MediaScannerConnection.scanFile(context.applicationContext, deleted.toTypedArray(), null, null)
        }
        return deleted
    }

    /** Öffnet eine Datei in der Galerie oder dem Videoplayer. */
    fun open(context: Context, path: String): Boolean {
        val file = File(path)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val ext = file.extension.lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }
}
