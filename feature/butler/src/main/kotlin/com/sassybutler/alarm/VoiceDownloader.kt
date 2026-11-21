package com.sassybutler.alarm

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.util.Log
import android.widget.Toast
import com.jeeves.core.settings.VoiceCatalog as CoreVoiceCatalog
import java.io.File

/**
 * Downloads the full Kokoro v1.0 voice pack (all 54 voices) next to the app's one bundled voice.
 *
 * The pack is the kokoro-onnx release file — the same NumPy .npz layout [TtsEngine] reads from
 * its bundled voices-v1.0.bin. (The old URL, hexgrad/Kokoro-82M/resolve/main/voices.bin, returns
 * 404, so no voice beyond the bundled one could ever be installed.)
 */
object VoiceDownloader {
    private const val TAG = "VoiceDownloader"
    private const val VOICES_URL =
        "https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.0/voices-v1.0.bin"

    /** The real pack is ~28 MB; anything far smaller is an error page or a truncated download. */
    private const val MIN_PACK_BYTES = 20L * 1024 * 1024

    const val DOWNLOADED_VOICES_FILE = CoreVoiceCatalog.FULL_PACK_FILE

    @Volatile private var downloadId: Long = -1L
    @Volatile private var isDownloading = false

    fun isDownloaded(context: Context): Boolean = CoreVoiceCatalog.isFullPackInstalled(context)

    fun downloadVoices(context: Context, onComplete: () -> Unit) {
        // The receiver outlives the screen that started the download, so it must not hold an Activity.
        val app = context.applicationContext
        if (isDownloaded(app)) {
            onComplete()
            return
        }
        if (isDownloading) {
            Toast.makeText(app, "Voice bundle is already downloading...", Toast.LENGTH_SHORT).show()
            return
        }

        val externalFile = File(app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), DOWNLOADED_VOICES_FILE)
        externalFile.delete() // a leftover from an earlier attempt would make DownloadManager pick a new name

        val request = DownloadManager.Request(Uri.parse(VOICES_URL)).apply {
            setTitle("Downloading Jeeves Voices")
            setDescription("The butler requires his vocal cords.")
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            // DownloadManager can only write to external storage; the file is moved inside afterwards.
            setDestinationInExternalFilesDir(app, Environment.DIRECTORY_DOWNLOADS, DOWNLOADED_VOICES_FILE)
        }

        val manager = app.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val id = manager.enqueue(request)
        downloadId = id
        isDownloading = true
        Toast.makeText(app, "Downloading additional voices...", Toast.LENGTH_SHORT).show()

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) != id) return
                runCatching { app.unregisterReceiver(this) }
                isDownloading = false
                if (install(app, manager, id, externalFile)) {
                    Log.d(TAG, "Voice pack installed")
                    onComplete()
                } else {
                    Toast.makeText(app, "Couldn't download the extra voices. Daniel will keep speaking.", Toast.LENGTH_LONG).show()
                }
            }
        }

        // DOWNLOAD_COMPLETE is sent by the system's download provider, another app, so the
        // receiver has to accept broadcasts from outside this app.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            app.registerReceiver(receiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            app.registerReceiver(receiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE))
        }
    }

    /** Moves a successful download into filesDir atomically; returns false (and cleans up) otherwise. */
    private fun install(app: Context, manager: DownloadManager, id: Long, externalFile: File): Boolean {
        try {
            val status = manager.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) else null
            }
            if (status != DownloadManager.STATUS_SUCCESSFUL) {
                Log.w(TAG, "Voice pack download did not succeed (status=$status)")
                return false
            }
            if (!looksLikePack(externalFile)) {
                Log.w(TAG, "Downloaded voice pack is not a valid archive (${externalFile.length()} bytes)")
                return false
            }
            val target = File(app.filesDir, DOWNLOADED_VOICES_FILE)
            val partial = File(app.filesDir, "$DOWNLOADED_VOICES_FILE.part")
            externalFile.copyTo(partial, overwrite = true)
            // A half-copied file must never look installed: copy aside, then rename into place.
            if (!partial.renameTo(target)) {
                partial.delete()
                return false
            }
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to install the voice pack", e)
            return false
        } finally {
            externalFile.delete()
        }
    }

    /** An .npz is a ZIP: "PK\u0003\u0004" at the start, and the real pack is tens of MB. */
    internal fun looksLikePack(file: File): Boolean {
        if (!file.isFile || file.length() < MIN_PACK_BYTES) return false
        val head = ByteArray(4)
        val read = file.inputStream().use { it.read(head) }
        return read == 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() &&
            head[2] == 3.toByte() && head[3] == 4.toByte()
    }
}
