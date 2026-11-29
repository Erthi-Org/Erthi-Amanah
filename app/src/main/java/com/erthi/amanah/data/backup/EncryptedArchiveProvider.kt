package com.erthi.amanah.data.backup

import android.content.ContentProviderClient
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/** Providers transfer sealed archives. The caller keeps the crypto keys and handles restore. */
internal interface EncryptedArchiveProvider<Source, Destination> {
    suspend fun read(source: Source, consume: suspend (DataInputStream) -> Unit)
    suspend fun write(destination: Destination, archive: File)
}

internal class AndroidDocumentArchiveProvider(
    private val context: Context,
) : EncryptedArchiveProvider<Uri, Uri> {
    override suspend fun read(source: Uri, consume: suspend (DataInputStream) -> Unit) =
        withContext(Dispatchers.IO) {
            withDocumentClient(source) { client ->
                client?.openTypedAssetFileDescriptor(source, "*/*", null).use { descriptor ->
                    val input = if (client != null) descriptor?.createInputStream()
                    else context.contentResolver.openInputStream(source)
                    if (input == null) throw FileNotFoundException("Document provider returned no input stream")
                    DataInputStream(input.buffered()).use { consume(it) }
                }
            }
        }

    override suspend fun write(destination: Uri, archive: File) = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()
        job.ensureActive()
        withDocumentClient(destination) { client ->
            client?.openAssetFile(destination, "wt").use { descriptor ->
                val stream = if (client != null) descriptor?.createOutputStream()
                else context.contentResolver.openOutputStream(destination, "wt")
                if (stream == null) throw IOException("Document provider returned no output stream")
                stream.use { output ->
                    archive.inputStream().use { input ->
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            job.ensureActive()
                            val count = input.read(buffer)
                            if (count == -1) break
                            output.write(buffer, 0, count)
                        }
                    }
                }
            }
        }
    }

    private suspend fun withDocumentClient(uri: Uri, transfer: suspend (ContentProviderClient?) -> Unit) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
            transfer(null)
            return
        }
        // A stable provider reference can make Android stop the app when a remote provider dies.
        val client = context.contentResolver.acquireUnstableContentProviderClient(uri)
            ?: throw FileNotFoundException("Document provider is unavailable")
        client.use { transfer(it) }
    }
}

internal class GoogleDriveArchiveProvider(
    private val context: Context,
    private val drive: DriveBackupManager,
) : EncryptedArchiveProvider<String, String> {
    override suspend fun read(source: String, consume: suspend (DataInputStream) -> Unit) =
        withContext(Dispatchers.IO) {
            val file = File.createTempFile("drive-import-", ".tmp", context.cacheDir)
            try {
                drive.downloadBackupToFile(source, file, MAX_TRANSFER_BYTES)
                DataInputStream(file.inputStream().buffered()).use { consume(it) }
            } finally {
                file.delete()
            }
        }

    override suspend fun write(destination: String, archive: File): Unit = withContext(Dispatchers.IO) {
        require(archive.length() <= MAX_TRANSFER_BYTES) { "حجم النسخة يتجاوز حد النقل إلى Drive" }
        drive.uploadBackupFile(archive, destination)
    }

    private companion object {
        const val MAX_TRANSFER_BYTES = 500L * 1024 * 1024
    }
}
