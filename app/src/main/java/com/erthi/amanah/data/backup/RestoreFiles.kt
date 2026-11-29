package com.erthi.amanah.data.backup

import kotlinx.coroutines.sync.Mutex
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

internal object RestoreFiles {
    val mutex = Mutex()
    const val ROLLBACK_SESSION_PREFIX = "rollback-"

    private val attachmentDirectories = setOf("documents", "audio_wills", "video_wills")
    private val sessionPattern = Regex("rollback-[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
    private val extensionPattern = Regex("[A-Za-z0-9_]{1,16}")

    fun rollbackDestination(original: File, sessionId: String, index: Int): File {
        val suffix = original.extension.takeIf(extensionPattern::matches)?.let { ".$it" }.orEmpty()
        return File(original.parentFile, "${sessionId}_$index$suffix")
    }

    fun moveNewAttachment(entry: Entry) {
        check(matches(entry.staged, entry.size, requireNotNull(entry.sha256))) {
            "Invalid staged restore file"
        }
        val directory = requireNotNull(entry.destination.parentFile)
        Files.createDirectories(directory.toPath())
        check(!Files.exists(entry.destination.toPath(), NOFOLLOW_LINKS)) {
            "Restore destination already exists"
        }
        Files.move(entry.staged.toPath(), entry.destination.toPath(), ATOMIC_MOVE)
    }

    /** A new-style journal exists only while the original Room rows remain authoritative. */
    fun rollBackUncommitted(filesDir: File, sessionId: String, entries: List<Entry>) {
        require(sessionPattern.matches(sessionId)) { "Invalid restore session" }
        val canonicalRoot = filesDir.canonicalFile
        val allowedDirectories = attachmentDirectories.map { File(canonicalRoot, it) }.toSet()
        val published = entries.mapIndexedNotNull { index, entry ->
            val file = entry.destination
            require(file.parentFile in allowedDirectories && file.canonicalFile == file &&
                file == rollbackDestination(file, sessionId, index) && entry.sha256 != null
            ) { "Invalid rollback destination" }
            if (!Files.exists(file.toPath(), NOFOLLOW_LINKS)) {
                return@mapIndexedNotNull null
            }
            require(matches(file, entry.size, entry.sha256)) { "Unexpected rollback destination content" }
            file
        }
        // Validate every destination before deleting any files.
        published.forEach { Files.deleteIfExists(it.toPath()) }
    }

    data class Entry(val staged: File, val destination: File, val size: Long, val sha256: String?) {
        fun toJson() = JSONObject().apply {
            put("staged", staged.absolutePath)
            put("final", destination.absolutePath)
            put("expectedSize", size)
            put("sha256", sha256)
        }
    }

    fun entries(json: String): List<Entry> {
        val array = JSONArray(json)
        return List(array.length()) { index ->
            val value = array.getJSONObject(index)
            val hash = if (value.isNull("sha256")) null else value.getString("sha256")
            val size = value.optLong("expectedSize", -1)
            require(hash == null || (hash.matches(Regex("[0-9a-f]{64}")) && size >= 0)) {
                "Invalid restore journal integrity metadata"
            }
            Entry(
                File(value.getString("staged")),
                File(value.getString("final")),
                size,
                hash,
            )
        }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count == -1) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    /** Staging stays intact until every entry has been verified and the journal is removed. */
    fun publish(entry: Entry) {
        val stagedExists = entry.staged.isFile
        val hash = entry.sha256 ?: if (stagedExists) sha256(entry.staged)
            else throw IOException("Legacy restore entry has no staged copy or integrity hash")
        val size = if (entry.sha256 == null && entry.size <= 0 && stagedExists) {
            entry.staged.length()
        } else {
            entry.size
        }
        if (matches(entry.destination, size, hash)) return
        if (!matches(entry.staged, size, hash)) throw IOException("Invalid staged restore file")

        val directory = requireNotNull(entry.destination.parentFile)
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Cannot create restore destination")
        }
        val temporary = File.createTempFile(".restore-", ".tmp", directory)
        try {
            entry.staged.inputStream().use { input ->
                temporary.outputStream().use { output ->
                    input.copyTo(output)
                    output.fd.sync()
                }
            }
            if (!matches(temporary, size, hash)) throw IOException("Restore copy failed integrity verification")
            Files.move(temporary.toPath(), entry.destination.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            if (!matches(entry.destination, size, hash)) throw IOException("Restore destination failed integrity verification")
        } finally {
            temporary.delete()
        }
    }

    private fun matches(file: File, size: Long, hash: String): Boolean =
        file.isFile && file.length() == size && sha256(file) == hash
}
