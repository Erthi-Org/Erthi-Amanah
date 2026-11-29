package com.erthi.amanah

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import android.system.ErrnoException
import android.system.OsConstants
import java.io.File
import java.io.FileNotFoundException
import java.io.RandomAccessFile

/** Installed under the instrumentation APK UID. All data is synthetic. */
class RestoreLabDocumentsProvider : DocumentsProvider() {
    override fun onCreate() = true

    override fun queryRoots(projection: Array<out String>?): Cursor =
        MatrixCursor(projection ?: arrayOf(DocumentsContract.Root.COLUMN_ROOT_ID))

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        checkId(documentId)
        val columns = projection ?: arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_FLAGS,
        )
        return MatrixCursor(columns).apply {
            addRow(columns.map { column ->
                when (column) {
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID -> documentId
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME -> "$documentId.wasi5bak"
                    DocumentsContract.Document.COLUMN_MIME_TYPE -> "application/octet-stream"
                    DocumentsContract.Document.COLUMN_SIZE -> documentFile(documentId).length()
                    DocumentsContract.Document.COLUMN_FLAGS -> if (documentId == PARTIAL) {
                        DocumentsContract.Document.FLAG_SUPPORTS_WRITE
                    } else 0
                    else -> null
                }
            })
        }
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?,
    ): Cursor = MatrixCursor(projection ?: arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID))

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        checkId(documentId)
        if (documentId == ARCHIVE && mode == "r") {
            return ParcelFileDescriptor.open(documentFile(ARCHIVE), ParcelFileDescriptor.MODE_READ_ONLY)
        }
        if (documentId != PARTIAL || !mode.startsWith("w")) throw FileNotFoundException()
        val target = RandomAccessFile(documentFile(PARTIAL), "rw")
        target.setLength(0)
        val thread = HandlerThread("restore-lab-document-writer").apply { start() }
        return try {
            val store = requireNotNull(requireNotNull(context).getSystemService(StorageManager::class.java))
            store.openProxyFileDescriptor(
                ParcelFileDescriptor.MODE_WRITE_ONLY,
                object : ProxyFileDescriptorCallback() {
                    override fun onGetSize(): Long = target.length()

                    override fun onWrite(offset: Long, size: Int, data: ByteArray): Int {
                        val writable = (64 - offset).coerceIn(0L, size.toLong()).toInt()
                        target.seek(offset)
                        target.write(data, 0, writable)
                        target.fd.sync()
                        if (writable < size) throw ErrnoException("fixture provider write interrupted", OsConstants.EIO)
                        return writable
                    }

                    override fun onRelease() {
                        target.close()
                        thread.quitSafely()
                    }
                },
                Handler(thread.looper),
            )
        } catch (e: Exception) {
            target.close()
            thread.quitSafely()
            throw e
        }
    }

    private fun checkId(id: String) {
        if (id != ARCHIVE && id != PARTIAL) throw FileNotFoundException()
    }

    private fun documentFile(id: String) = File(requireNotNull(context).filesDir, id)

    companion object {
        const val AUTHORITY = "com.erthi.amanah.restorelab.documents"
        const val ARCHIVE = "archive"
        const val PARTIAL = "partial"
    }
}

class RestoreLabGrantReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val target = "com.erthi.amanah.debug"
        val archive = DocumentsContract.buildDocumentUri(RestoreLabDocumentsProvider.AUTHORITY, RestoreLabDocumentsProvider.ARCHIVE)
        val partial = DocumentsContract.buildDocumentUri(RestoreLabDocumentsProvider.AUTHORITY, RestoreLabDocumentsProvider.PARTIAL)
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        when (intent.getStringExtra("operation")) {
            "grant" -> {
                context.grantUriPermission(target, archive, read)
                context.grantUriPermission(target, partial, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            "revoke" -> context.revokeUriPermission(target, archive, read)
            else -> return
        }
        resultCode = Activity.RESULT_OK
    }
}
