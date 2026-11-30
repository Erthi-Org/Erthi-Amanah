package com.erthi.amanah.data.backup

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant

/** Read operations for existing archives in Drive's appDataFolder. */
internal class DriveRecoveryClient(
    private val open: (String) -> HttpURLConnection,
) {
    suspend fun listBackups(): List<DriveBackupFile> {
        val backups = linkedMapOf<String, DriveBackupFile>()
        val seenTokens = mutableSetOf<String>()
        var nextPage: String? = null
        repeat(MAX_PAGES) {
            val page = nextPage?.let { "&pageToken=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
            val json = readJson(
                "/files?spaces=appDataFolder&orderBy=modifiedTime+desc&pageSize=100" +
                    "&fields=nextPageToken,files(id,name,size,createdTime,modifiedTime)$page",
            )
            val files = json.optJSONArray("files")
            if (files != null) {
                for (index in 0 until files.length()) {
                    val entry = files.getJSONObject(index)
                    val id = validId(entry.getString("id"))
                    backups.putIfAbsent(
                        id, DriveBackupFile(
                            id = id,
                            name = entry.optString("name", "backup"),
                            sizeBytes = entry.optLong("size", 0L),
                            createdTimeMs = timestamp(entry.optString("createdTime")),
                            modifiedTimeMs = timestamp(entry.optString("modifiedTime")),
                        ),
                    )
                }
            }
            nextPage = json.optString("nextPageToken").takeIf(String::isNotEmpty)
            val token = nextPage ?: return backups.values.toList()
            require(seenTokens.add(token)) { "Drive returned a repeated page token" }
        }
        throw DriveApiException("Drive archive listing exceeded the page limit")
    }

    suspend fun download(fileId: String, destination: File, maxBytes: Long) {
        val path = "/files/${validId(fileId)}"
        val metadata = readJson("$path?fields=spaces,size,md5Checksum")
        val spaces = metadata.getJSONArray("spaces")
        require((0 until spaces.length()).any { spaces.getString(it) == "appDataFolder" }) {
            "The file is outside the app data folder"
        }
        val size = metadata.getLong("size")
        require(size in 1..maxBytes) { "Drive archive length exceeds the permitted range" }
        val expectedMd5 = metadata.getString("md5Checksum")
        require(expectedMd5.matches(Regex("[a-fA-F0-9]{32}"))) { "Drive did not provide a file checksum" }

        request("$path?alt=media") { connection ->
            val digest = MessageDigest.getInstance("MD5")
            var received = 0L
            connection.inputStream.use { input ->
                destination.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count == -1) break
                        received += count
                        require(received <= size) { "Drive sent more bytes than listed" }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
            require(received == size) { "Drive archive transfer ended early" }
            val checksum = digest.digest().joinToString("") { "%02x".format(it) }
            require(checksum.equals(expectedMd5, ignoreCase = true)) { "Drive archive transfer checksum mismatch" }
        }
        // The archive reader still authenticates the backup itself before replacing any data.
    }

    private suspend fun readJson(path: String): JSONObject = request(path) { connection ->
        connection.inputStream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(4 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count == -1) break
                require(output.size() + count <= MAX_JSON_BYTES) { "Drive metadata exceeds the response limit" }
                output.write(buffer, 0, count)
            }
            JSONObject(output.toString(Charsets.UTF_8.name()))
        }
    }

    private suspend fun <T> request(path: String, read: suspend (HttpURLConnection) -> T): T {
        currentCoroutineContext().ensureActive()
        val connection = open(path)
        try {
            val status = connection.responseCode
            if (status !in 200..299) throw DriveApiException("Drive recovery request failed (HTTP $status)")
            return read(connection)
        } finally {
            connection.disconnect()
        }
    }

    private fun validId(id: String): String {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,256}"))) { "Invalid Drive archive identifier" }
        return id
    }

    private fun timestamp(value: String) = runCatching { Instant.parse(value).toEpochMilli() }.getOrDefault(0L)

    private companion object {
        const val MAX_PAGES = 100
        const val MAX_JSON_BYTES = 512 * 1024
    }
}
