package com.erthi.amanah.data.db

import com.erthi.amanah.data.backup.RestoreFiles
import com.erthi.amanah.data.db.dao.WillDao
import com.erthi.amanah.data.db.entity.WillEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

internal suspend fun WillDao.deleteWithMedia(will: WillEntity, filesDir: File) =
    withContext(Dispatchers.IO) {
        RestoreFiles.mutex.withLock {
            withContext(NonCancellable) {
                check(deleteVersion(will.id, will.updatedAt, will.audioPath, will.videoPath) == 1) {
                    "The will changed before deletion"
                }
                val remaining = getMediaPaths().map { File(it).canonicalFile }.toSet()
                val attachments = listOf(will.audioPath to "audio_wills", will.videoPath to "video_wills")
                for ((path, name) in attachments) {
                    val reference = path?.let(::File) ?: continue
                    val attachment = reference.canonicalFile
                    if (attachment.parentFile == File(filesDir, name).canonicalFile &&
                        attachment !in remaining && Files.isRegularFile(reference.toPath(), NOFOLLOW_LINKS)) {
                        Files.deleteIfExists(attachment.toPath())
                    }
                }
            }
        }
    }
