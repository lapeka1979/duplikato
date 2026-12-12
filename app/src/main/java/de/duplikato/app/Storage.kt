package de.duplikato.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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

    /** Wurzel des Speichers, auf dem eine Datei liegt (für den Papierkorb). */
    fun volumeRootOf(context: Context, file: File): File {
        val path = file.absolutePath
        return storageRoots(context)
            .filter { path.startsWith(it.absolutePath + "/") }
            .maxByOrNull { it.absolutePath.length }
            ?: file.parentFile!!
    }

    /** Meldet geänderte Pfade der Mediathek (Galerie). */
    fun notifyMediaStore(context: Context, paths: Collection<String>) {
        if (paths.isNotEmpty()) {
            MediaScannerConnection.scanFile(context.applicationContext, paths.toTypedArray(), null, null)
        }
    }

    /** Lädt ein Bild als 9×8 Graustufen-Pixel für den Ähnlichkeitsvergleich. */
    fun grayPixels9x8(path: String): IntArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 64 && bounds.outHeight / (sample * 2) >= 64) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeFile(path, opts) ?: return null
        val small = Bitmap.createScaledBitmap(bmp, 9, 8, true)
        val px = IntArray(72)
        small.getPixels(px, 0, 9, 0, 0, 9, 8)
        if (small !== bmp) small.recycle()
        bmp.recycle()
        return IntArray(72) { i ->
            val c = px[i]
            val r = (c shr 16) and 0xff
            val g = (c shr 8) and 0xff
            val b = c and 0xff
            (r * 299 + g * 587 + b * 114) / 1000
        }
    }

    /** Auflösung eines Bildes oder Videos als Text, z. B. "4032 × 3024". */
    fun resolution(path: String, isVideo: Boolean): String? = runCatching {
        if (isVideo) {
            val r = android.media.MediaMetadataRetriever()
            try {
                r.setDataSource(path)
                val w = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                val h = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                val d = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                val dur = d?.let { " · ${it / 60000}:${"%02d".format((it / 1000) % 60)} min" } ?: ""
                if (w != null && h != null) "$w × $h$dur" else null
            } finally {
                r.release()
            }
        } else {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, o)
            if (o.outWidth > 0) "${o.outWidth} × ${o.outHeight}" else null
        }
    }.getOrNull()

    /** Löscht eine Datei und meldet das der Mediathek, damit sie aus der Galerie verschwindet. */
    fun delete(context: Context, paths: List<String>): Set<String> {
        val deleted = mutableSetOf<String>()
        for (path in paths) {
            val file = File(path)
            if (file.delete() || !file.exists()) deleted += path
        }
        notifyMediaStore(context, deleted)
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
