package com.erthi.amanah.ui.viewmodel

import com.erthi.amanah.BuildConfig
import com.erthi.amanah.data.security.CredentialMinimums
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.system.Os
import android.system.OsConstants
import android.util.Base64
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.erthi.amanah.data.backup.AndroidDocumentArchiveProvider
import com.erthi.amanah.data.backup.BackupCrypto
import com.erthi.amanah.data.backup.DriveBackupFile
import com.erthi.amanah.data.backup.DriveBackupManager
import com.erthi.amanah.data.backup.GoogleDriveArchiveProvider
import com.erthi.amanah.data.backup.PortableBackupSeal
import com.erthi.amanah.data.backup.RestoreCancellation
import com.erthi.amanah.data.backup.RestoreCancelled
import com.erthi.amanah.data.backup.RestoreFiles
import com.erthi.amanah.data.db.ErthiDatabase
import com.erthi.amanah.data.db.dao.*
import com.erthi.amanah.data.db.entity.*
import com.erthi.amanah.data.db.dao.RestoreJournalDao
import com.erthi.amanah.data.db.entity.RestoreJournalEntity
import com.erthi.amanah.data.security.CryptoManager
import com.erthi.amanah.data.security.DocumentEncryption
import com.erthi.amanah.data.security.LegacyDocumentKeyException
import com.erthi.amanah.data.security.VaultCrypto
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject

sealed class BackupState {
    data object Idle : BackupState()
    data object InProgress : BackupState()
    data class Success(val message: String, val warnings: List<String> = emptyList()) : BackupState()
    data class Error(val message: String) : BackupState()
}

sealed class DriveState {
    data object Idle : DriveState()
    data object InProgress : DriveState()
    data class Success(val message: String) : DriveState()
    data class Error(val message: String) : DriveState()
}

internal const val WASI_VID_MAGIC = "WASI_VID"

@HiltViewModel
class BackupViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: ErthiDatabase,
    private val willDao: WillDao,
    private val debtDao: DebtDao,
    private val assetDao: AssetDao,
    private val entrustedDao: EntrustedDao,
    private val beneficiaryDao: BeneficiaryDao,
    private val digitalAccountDao: DigitalAccountDao,
    private val documentDao: DocumentDao,
    private val vaultItemDao: VaultItemDao,
    private val crypto: CryptoManager,
    private val vaultCrypto: VaultCrypto,
    private val driveManager: DriveBackupManager,
    private val restoreJournalDao: RestoreJournalDao,
) : ViewModel() {

    private val documentArchives = AndroidDocumentArchiveProvider(context)
    private val driveArchives = GoogleDriveArchiveProvider(context, driveManager)

    val hasPendingRestore = restoreJournalDao.hasPendingRestore()

    private val _state = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = _state.asStateFlow()
    private val _canCancelRestore = MutableStateFlow(false)
    val canCancelRestore = _canCancelRestore.asStateFlow()

    @Volatile private var localRestore: RestoreCancellation? = null

    fun cancelRestore() {
        localRestore?.request()
        _canCancelRestore.value = false
    }

    private val _driveState = MutableStateFlow<DriveState>(DriveState.Idle)
    val driveState: StateFlow<DriveState> = _driveState.asStateFlow()

    private val _driveAccount = MutableStateFlow<GoogleSignInAccount?>(
        if (BuildConfig.DIRECT_DRIVE_ENABLED) driveManager.getSignedInAccount() else null,
    )
    val driveAccount: StateFlow<GoogleSignInAccount?> = _driveAccount.asStateFlow()

    private val _driveBackups = MutableStateFlow<List<DriveBackupFile>>(emptyList())
    val driveBackups: StateFlow<List<DriveBackupFile>> = _driveBackups.asStateFlow()

    // ── Drive ─────────────────────────────────────────────────────────────

    fun driveSignInIntent(): Intent {
        check(BuildConfig.DIRECT_DRIVE_ENABLED)
        return driveManager.buildSignInIntent()
    }

    fun handleDriveSignInResult(data: Intent?) {
        if (!BuildConfig.DIRECT_DRIVE_ENABLED) return
        val account = driveManager.handleSignInResult(data)
        _driveAccount.value = account
        if (account != null && driveManager.hasRequiredScopes()) {
            loadDriveBackups()
        } else if (account != null) {
            _driveState.value = DriveState.Error("لم يتم منح صلاحية الوصول إلى Drive. أعد المحاولة.")
        } else {
            _driveState.value = DriveState.Error("فشل تسجيل الدخول إلى Google.")
        }
    }

    fun driveSignOut() {
        if (!BuildConfig.DIRECT_DRIVE_ENABLED) return
        viewModelScope.launch {
            driveManager.signOut()
            _driveAccount.value = null
            _driveBackups.value = emptyList()
            _driveState.value = DriveState.Idle
        }
    }

    fun loadDriveBackups() {
        if (!BuildConfig.DIRECT_DRIVE_ENABLED) return
        viewModelScope.launch {
            _driveState.value = DriveState.InProgress
            try {
                _driveBackups.value = driveManager.listBackups()
                _driveState.value = DriveState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _driveBackups.value = emptyList()
                _driveState.value = DriveState.Error("تعذّر فتح قائمة نسخ Drive. تحقق من الاتصال وصلاحية الحساب.")
            }
        }
    }

    fun clearDriveState() { _driveState.value = DriveState.Idle }
    fun clearState() { _state.value = BackupState.Idle }

    fun deleteDriveBackup(fileId: String) {
        if (!BuildConfig.DIRECT_DRIVE_ENABLED) return
        viewModelScope.launch {
            _driveState.value = DriveState.InProgress
            try {
                driveManager.deleteBackup(fileId)
                _driveState.value = DriveState.Success("✅ تم حذف النسخة من Drive")
                loadDriveBackups()
            } catch (e: Exception) {
                _driveState.value = DriveState.Error("❌ فشل الحذف: ${e.localizedMessage}")
            }
        }
    }

    // ── ENC/DEC helpers ───────────────────────────────────────────────────

    private val ENC_PREFIX = "[enc]"

    private fun String.enc(): String {
        val encData = crypto.encrypt(toByteArray(Charsets.UTF_8))
        return ENC_PREFIX + Base64.encodeToString(encData.toByteArray(), Base64.NO_WRAP)
    }

    private fun String.dec(): String {
        if (!startsWith(ENC_PREFIX)) return this
        val bytes = Base64.decode(removePrefix(ENC_PREFIX), Base64.NO_WRAP)
        return String(crypto.decrypt(CryptoManager.EncryptedData.fromByteArray(bytes)), Charsets.UTF_8)
    }

    // ── Export ────────────────────────────────────────────────────────────

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            _state.value = BackupState.InProgress
            try {
                val size = withExportArchive(::buildDeviceStreamingArchive) { documentArchives.write(uri, it) }
                _state.value = BackupState.Success("✅ تم تصدير النسخة بنجاح — ${size / 1024} كيلوبايت")
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                _state.value = BackupState.Error("❌ ${e.message}")
            } catch (_: Exception) {
                _state.value = BackupState.Error(ERROR_EXPORT_DOCUMENT)
            }
        }
    }

    fun exportPortableBackup(uri: Uri, passphrase: String) {
        if (!CredentialMinimums.validNewBackupPassphrase(passphrase)) {
            _state.value = BackupState.Error("كلمة المرور يجب أن تكون 12 حرفاً على الأقل")
            return
        }
        viewModelScope.launch {
            _state.value = BackupState.InProgress
            try {
                val size = withExportArchive({ buildPortableArchive(passphrase, it) }) {
                    documentArchives.write(uri, it)
                }
                _state.value = BackupState.Success("✅ تم تصدير النسخة المحمولة — ${size / 1024} كيلوبايت")
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                _state.value = BackupState.Error("❌ ${e.message}")
            } catch (_: Exception) {
                _state.value = BackupState.Error(ERROR_EXPORT_DOCUMENT)
            }
        }
    }

    private suspend fun withExportArchive(
        build: suspend (File) -> Unit,
        send: suspend (File) -> Unit,
    ): Long = withContext(Dispatchers.IO) {
        val archive = File.createTempFile("encrypted-backup-", ".tmp", context.cacheDir)
        try {
            build(archive)
            currentCoroutineContext().ensureActive()
            send(archive)
            archive.length()
        } finally {
            archive.delete()
        }
    }

    private suspend fun buildPortableArchive(passphrase: String, archive: File) {
        val salt = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val key = BackupCrypto.pbkdf2Key(passphrase, salt)
        buildPortableStreamingArchive(key, salt, archive)
    }

    fun exportDriveBackup(passphrase: String) {
        if (!BuildConfig.DIRECT_DRIVE_ENABLED) return
        if (!CredentialMinimums.validNewBackupPassphrase(passphrase)) {
            _driveState.value = DriveState.Error("كلمة المرور يجب أن تكون 12 حرفاً على الأقل")
            return
        }
        viewModelScope.launch {
            _driveState.value = DriveState.InProgress
            try {
                val date = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
                withExportArchive({ buildPortableArchive(passphrase, it) }) {
                    driveArchives.write("wasiyyati_drive_$date.wasi5bak", it)
                }
                _driveState.value = DriveState.Success("✅ تم رفع النسخة إلى Google Drive")
                loadDriveBackups()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                _driveState.value = DriveState.Error("❌ ${e.message}")
            } catch (_: Exception) {
                _driveState.value = DriveState.Error("❌ تعذّر رفع النسخة إلى Drive. تحقق من الاتصال والصلاحيات والمساحة.")
            }
        }
    }

    // ── Import ────────────────────────────────────────────────────────────

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            if (localRestore != null) return@launch
            val cancellation = RestoreCancellation()
            localRestore = cancellation
            _canCancelRestore.value = true
            _state.value = BackupState.InProgress
            try {
                documentArchives.read(uri) { source ->
                    val din = cancellation.reading(source)
                    val magic9 = ByteArray(9).also { din.readFully(it) }
                    val magic9Str = String(magic9, Charsets.UTF_8)
                    val magic8Str = String(magic9, 0, 8, Charsets.UTF_8)
                    when {
                        magic9Str == WASI_BAK4_MAGIC -> restoreFromDeviceArchive(din, cancellation)
                        magic9Str == WASI_BAK3_MAGIC || magic9Str == PortableBackupSeal.MAGIC ->
                            throw IllegalArgumentException("هذه نسخة محمولة. استخدم «استعادة نسخة محمولة».")
                        magic8Str == "WASI_BAK" -> {
                            // Last byte of magic9 is the first byte of the 4-byte ivLen
                            val ivLen = ((magic9[8].toInt() and 0xFF) shl 24) or
                                    ((din.read() and 0xFF) shl 16) or
                                    ((din.read() and 0xFF) shl 8) or (din.read() and 0xFF)
                            require(ivLen == 12) { "ترويسة التشفير غير صالحة" }
                            val iv = ByteArray(12).also { din.readFully(it) }
                            val ct = din.readBoundedBytes(MAX_LEGACY_ARCHIVE_BYTES)
                            val plain = crypto.decrypt(CryptoManager.EncryptedData(iv, ct))
                            restoreAllStaged(String(plain, Charsets.UTF_8), reEncrypt = false, cancellation = cancellation)
                        }
                        else -> throw IllegalArgumentException("الملف غير صالح أو تالف")
                    }
                }
                _state.value = BackupState.Success("✅ تمت الاستعادة بنجاح")
            } catch (_: RestoreCancelled) {
                _state.value = BackupState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                _state.value = BackupState.Error("❌ ${e.message}")
            } catch (_: GeneralSecurityException) {
                _state.value = BackupState.Error(ERROR_CROSS_DEVICE_RESTORE)
            } catch (_: SecurityException) {
                _state.value = BackupState.Error(ERROR_IMPORT_DOCUMENT)
            } catch (_: FileNotFoundException) {
                _state.value = BackupState.Error(ERROR_IMPORT_DOCUMENT)
            } catch (_: Exception) {
                _state.value = BackupState.Error(ERROR_RESTORE)
            } finally {
                _canCancelRestore.value = false
                localRestore = null
            }
        }
    }

    fun importPortableBackup(uri: Uri, passphrase: String) {
        viewModelScope.launch {
            if (localRestore != null) return@launch
            val cancellation = RestoreCancellation()
            localRestore = cancellation
            _canCancelRestore.value = true
            _state.value = BackupState.InProgress
            try {
                documentArchives.read(uri) { restorePortableArchive(cancellation.reading(it), passphrase, cancellation) }
                _state.value = BackupState.Success("✅ تمت الاستعادة المحمولة بنجاح")
            } catch (_: RestoreCancelled) {
                _state.value = BackupState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                _state.value = BackupState.Error("❌ ${e.message}")
            } catch (_: SecurityException) {
                _state.value = BackupState.Error(ERROR_IMPORT_DOCUMENT)
            } catch (_: FileNotFoundException) {
                _state.value = BackupState.Error(ERROR_IMPORT_DOCUMENT)
            } catch (e: LegacyDocumentKeyException) {
                _state.value = BackupState.Error(requireNotNull(e.message))
            } catch (_: Exception) {
                _state.value = BackupState.Error(ERROR_RESTORE)
            } finally {
                _canCancelRestore.value = false
                localRestore = null
            }
        }
    }

    fun importDriveBackup(fileId: String, passphrase: String) {
        if (!BuildConfig.DIRECT_DRIVE_ENABLED) return
        viewModelScope.launch {
            _driveState.value = DriveState.InProgress
            try {
                driveArchives.read(fileId) { restorePortableArchive(it, passphrase) }
                _driveState.value = DriveState.Success("✅ تمت الاستعادة من Google Drive بنجاح")
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                _driveState.value = DriveState.Error("❌ ${e.message}")
            } catch (e: LegacyDocumentKeyException) {
                _driveState.value = DriveState.Error(requireNotNull(e.message))
            } catch (_: Exception) {
                _driveState.value = DriveState.Error("❌ تعذّرت الاستعادة من Drive. تحقق من الاتصال والصلاحيات والنسخة.")
            }
        }
    }

    private suspend fun restorePortableArchive(
        input: DataInputStream, passphrase: String, cancellation: RestoreCancellation? = null,
    ) {
        val magic = ByteArray(9).also(input::readFully).toString(Charsets.US_ASCII)
        when (magic) {
            WASI_BAK3_MAGIC -> restoreFromPortableArchive(input, passphrase, sealed = false, cancellation = cancellation)
            PortableBackupSeal.MAGIC -> restoreFromPortableArchive(input, passphrase, sealed = true, cancellation = cancellation)
            WASI_BAK2_MAGIC -> {
                val salt = ByteArray(32).also(input::readFully)
                val iv = ByteArray(12).also(input::readFully)
                val ciphertext = input.readBoundedBytes(MAX_LEGACY_ARCHIVE_BYTES)
                val key = BackupCrypto.pbkdf2Key(passphrase, salt)
                val plaintext = try {
                    BackupCrypto.decrypt(key, iv, ciphertext)
                } catch (_: GeneralSecurityException) {
                    throw IllegalArgumentException("كلمة المرور خاطئة أو الملف تالف")
                }
                try {
                    restoreAllStaged(plaintext.toString(Charsets.UTF_8), reEncrypt = true, cancellation = cancellation)
                } finally {
                    plaintext.fill(0)
                }
            }
            else -> throw IllegalArgumentException("ملف النسخة ليس نسخة محمولة صالحة")
        }
    }

    // ── Streaming archive builders ────────────────────────────────────────

    private suspend fun buildDeviceStreamingArchive(tmpFile: File) {
        val wills = willDao.getAllWills().first()
        val debts = debtDao.getAllDebts().first()
        val assets = assetDao.getAllAssets().first()
        val entrusted = entrustedDao.getAllEntrusted().first()
        val beneficiaries = beneficiaryDao.getAllBeneficiaries().first()
        val digitalAccounts = digitalAccountDao.getAllAccounts().first()
        val documents = documentDao.getAllDocuments().first()
        val vaultItems = vaultItemDao.getAllItems().first()
        val mediaFiles = mutableListOf<MediaFile>()
        val metaJson = buildStreamingMetadata(
            wills, debts, assets, entrusted, beneficiaries,
            digitalAccounts, documents, vaultItems, mediaFiles, portable = false,
        )
        require(mediaFiles.size <= MAX_ARCHIVE_FILE_COUNT) { "عدد المرفقات يتجاوز الحد المسموح به" }
        val metaBytes = metaJson.toByteArray(Charsets.UTF_8)
        require(metaBytes.size <= MAX_METADATA_BYTES) { "حجم بيانات التعريف يتجاوز الحد" }
        val encMeta = crypto.encrypt(metaBytes)
        DataOutputStream(tmpFile.outputStream().buffered()).use { out ->
            out.write(WASI_BAK4_MAGIC.toByteArray(Charsets.UTF_8))
            out.write(encMeta.iv)
            out.writeInt(encMeta.ciphertext.size)
            out.write(encMeta.ciphertext)
            out.writeInt(mediaFiles.size)
            for (mf in mediaFiles) {
                val idBytes = mf.fileId.toByteArray(Charsets.UTF_8)
                out.writeShort(idBytes.size)
                out.write(idBytes)
                exportFileToDeviceArchive(mf.file, out)
            }
        }
    }

    private suspend fun buildPortableStreamingArchive(key: SecretKeySpec, salt: ByteArray, tmpFile: File) {
        val wills = willDao.getAllWills().first()
        val debts = debtDao.getAllDebts().first()
        val assets = assetDao.getAllAssets().first()
        val entrusted = entrustedDao.getAllEntrusted().first()
        val beneficiaries = beneficiaryDao.getAllBeneficiaries().first()
        val digitalAccounts = digitalAccountDao.getAllAccounts().first()
        val documents = documentDao.getAllDocuments().first()
        val vaultItems = vaultItemDao.getAllItems().first()
        val mediaFiles = mutableListOf<MediaFile>()
        val metaJson = buildStreamingMetadata(
            wills, debts, assets, entrusted, beneficiaries,
            digitalAccounts, documents, vaultItems, mediaFiles, portable = true,
        )
        require(mediaFiles.size <= MAX_ARCHIVE_FILE_COUNT) { "عدد المرفقات يتجاوز الحد المسموح به" }
        val metaBytes = metaJson.toByteArray(Charsets.UTF_8)
        require(metaBytes.size <= MAX_METADATA_BYTES) { "حجم بيانات التعريف يتجاوز الحد" }
        val (metaIv, metaCt) = BackupCrypto.encrypt(key, metaBytes)
        DataOutputStream(tmpFile.outputStream().buffered()).use { output ->
            PortableBackupSeal.write(output, key) { out ->
                out.write(salt)
                out.write(metaIv)
                out.writeInt(metaCt.size)
                out.write(metaCt)
                out.writeInt(mediaFiles.size)
                for (mf in mediaFiles) {
                    val idBytes = mf.fileId.toByteArray(Charsets.UTF_8)
                    out.writeShort(idBytes.size)
                    out.write(idBytes)
                    when (mf.type) {
                        MediaType.AUDIO -> exportAudioToPortableArchive(mf.file, key, out)
                        MediaType.VIDEO -> exportVideoToPortableArchive(mf.file, key, out)
                        MediaType.DOCUMENT -> exportDocumentToPortableArchive(mf.file, key, out)
                    }
                }
            }
        }
    }

    private fun buildStreamingMetadata(
        wills: List<WillEntity>,
        debts: List<DebtEntity>,
        assets: List<AssetEntity>,
        entrusted: List<EntrustedEntity>,
        beneficiaries: List<BeneficiaryEntity>,
        digitalAccounts: List<DigitalAccountEntity>,
        documents: List<DocumentEntity>,
        vaultItems: List<VaultItemEntity>,
        mediaFiles: MutableList<MediaFile>,
        portable: Boolean,
    ): String {
        return JSONObject().apply {
            put("version", if (portable) 5 else 3)
            if (portable) {
                put("portableDocumentsPlaintext", true)
                put("portableWillContentPlaintext", true)
            }
            put("appName", "وصيتي")
            put("exportDate", System.currentTimeMillis())
            put("wills", JSONArray(wills.mapIndexed { i, w ->
                JSONObject().apply {
                    put("title", w.title)
                    put("content", if (portable) w.content.dec() else w.content)
                    put("isDraft", w.isDraft); put("updatedAt", w.updatedAt)
                    put("createdAt", w.createdAt); put("legalDisclaimer", w.legalDisclaimer)
                    w.audioPath?.let { path ->
                        val f = File(path)
                        require(f.isFile) { "ملف مرفق غير متاح للنسخ الاحتياطي" }
                        val fid = "audio_will_$i"
                        put("audioFileId", fid)
                        mediaFiles.add(MediaFile(fid, f, MediaType.AUDIO))
                    }
                    w.videoPath?.let { path ->
                        val f = File(path)
                        require(f.isFile) { "ملف مرفق غير متاح للنسخ الاحتياطي" }
                        val fid = "video_will_$i"
                        put("videoFileId", fid)
                        mediaFiles.add(MediaFile(fid, f, MediaType.VIDEO))
                    }
                }
            }))
            put("debts", buildDebtsArray(debts, portable))
            put("assets", buildAssetsArray(assets, portable))
            put("entrusted", buildEntrustedArray(entrusted, portable))
            put("beneficiaries", buildBeneficiariesArray(beneficiaries, portable))
            put("digitalAccounts", buildDigitalAccountsArray(digitalAccounts, portable))
            put("documents", JSONArray(documents.mapIndexed { i, doc ->
                JSONObject().apply {
                    put("title", doc.title); put("category", doc.category)
                    put("mimeType", doc.mimeType); put("notes", doc.notes)
                    put("createdAt", doc.createdAt); put("updatedAt", doc.updatedAt)
                    if (doc.filePath.isNotEmpty()) {
                        val f = File(doc.filePath)
                        require(f.isFile) { "ملف مرفق غير متاح للنسخ الاحتياطي" }
                        val fid = "doc_$i"
                        put("fileId", fid)
                        put("fileName", f.name)
                        mediaFiles.add(MediaFile(fid, f, MediaType.DOCUMENT))
                    }
                }
            }))
            put("vaultItems", JSONArray(vaultItems.map { v ->
                JSONObject().apply {
                    put("serviceName", vaultBackupField(v.serviceName, portable))
                    put("category", v.category.name)
                    put("password", vaultBackupField(v.password, portable))
                    put("username", vaultBackupField(v.username, portable))
                    put("email", vaultBackupField(v.email, portable))
                    put("websiteUrl", vaultBackupField(v.websiteUrl, portable))
                    put("accountIdentifier", vaultBackupField(v.accountIdentifier, portable))
                    put("recoveryEmail", vaultBackupField(v.recoveryEmail, portable))
                    put("recoveryPhone", vaultBackupField(v.recoveryPhone, portable))
                    put("recoveryCodes", vaultBackupField(v.recoveryCodes, portable))
                    put("notes", vaultBackupField(v.notes, portable))
                    put("createdAt", v.createdAt); put("updatedAt", v.updatedAt)
                }
            }))
        }.toString()
    }

    // ── BAK4 export helpers ───────────────────────────────────────────────

    private fun exportFileToDeviceArchive(file: File, out: DataOutputStream) {
        val fileSize = file.length()
        require(fileSize > 0) { "ملف مرفق فارغ" }
        require(fileSize <= MAX_CHUNK_COUNT.toLong() * BACKUP_CHUNK_SIZE) {
            "ملف مرفق يتجاوز الحد المسموح به"
        }
        val chunkCount = (fileSize + BACKUP_CHUNK_SIZE - 1) / BACKUP_CHUNK_SIZE
        out.writeInt(chunkCount.toInt())
        val buf = ByteArray(BACKUP_CHUNK_SIZE)
        DataInputStream(file.inputStream().buffered()).use { ins ->
            var remaining = fileSize
            while (remaining > 0) {
                val toRead = minOf(BACKUP_CHUNK_SIZE.toLong(), remaining).toInt()
                ins.readFully(buf, 0, toRead)
                out.writeInt(toRead)
                out.write(buf, 0, toRead)
                remaining -= toRead
            }
        }
    }

    // ── Portable export helpers ───────────────────────────────────────────────

    private fun exportAudioToPortableArchive(audioFile: File, key: SecretKeySpec, out: DataOutputStream) {
        val fileSize = audioFile.length()
        require(fileSize <= MAX_AUDIO_FILE_BYTES) {
            "ملف الصوت ${audioFile.name} حجمه ${fileSize / 1024 / 1024} ميجابايت — يتجاوز الحد"
        }
        DataInputStream(audioFile.inputStream().buffered()).use { din ->
            val magicBytes = ByteArray(8); din.readFully(magicBytes)
            when (val magic = String(magicBytes, Charsets.UTF_8)) {
                WASI_AUD_MAGIC -> {
                    // Legacy single-block format: iv(12) + ciphertext
                    val ivBytes = ByteArray(12); din.readFully(ivBytes)
                    val ct = din.readBytes()
                    val raw = crypto.decrypt(CryptoManager.EncryptedData(ivBytes, ct))
                    writePortableChunks(raw, key, out)
                }
                WASI_AU2_MAGIC -> {
                    // Chunked format: chunkCount(4) + [iv(12)+ctLen(4)+ct]*N — re-encrypt each chunk
                    val chunkCount = din.readInt()
                    require(chunkCount in 1..MAX_CHUNK_COUNT) { "عدد أجزاء الصوت غير صالح: $chunkCount" }
                    out.writeInt(chunkCount)
                    repeat(chunkCount) {
                        val iv = ByteArray(12); din.readFully(iv)
                        val ctLen = din.readInt()
                        require(ctLen in 1..MAX_CHUNK_BYTES) { "حجم جزء الصوت غير صالح: $ctLen" }
                        val ct = ByteArray(ctLen); din.readFully(ct)
                        val rawChunk = crypto.decrypt(CryptoManager.EncryptedData(iv, ct))
                        val (piv, pct) = BackupCrypto.encrypt(key, rawChunk)
                        out.write(piv); out.writeInt(pct.size); out.write(pct)
                    }
                }
                else -> throw IllegalStateException("ملف الصوت بتنسيق غير متوقع: $magic — ${audioFile.name}")
            }
        }
    }

    private fun exportVideoToPortableArchive(videoFile: File, key: SecretKeySpec, out: DataOutputStream) {
        DataInputStream(videoFile.inputStream().buffered()).use { din ->
            val magic = ByteArray(8); din.readFully(magic)
            when (val magicStr = String(magic, Charsets.UTF_8)) {
                "WASI_VD2" -> {
                    val chunkCount = din.readInt()
                    require(chunkCount in 1..MAX_CHUNK_COUNT) { "عدد أجزاء الفيديو غير صالح: $chunkCount" }
                    out.writeInt(chunkCount)
                    repeat(chunkCount) {
                        val iv = ByteArray(12); din.readFully(iv)
                        val ctLen = din.readInt()
                        require(ctLen in 1..MAX_CHUNK_BYTES) { "حجم جزء الفيديو غير صالح: $ctLen" }
                        val ct = ByteArray(ctLen); din.readFully(ct)
                        val rawChunk = crypto.decrypt(CryptoManager.EncryptedData(iv, ct))
                        val (piv, pct) = BackupCrypto.encrypt(key, rawChunk)
                        out.write(piv); out.writeInt(pct.size); out.write(pct)
                    }
                }
                WASI_VID_MAGIC -> {
                    // Legacy single-block video — bounded load
                    val fileSize = videoFile.length()
                    require(fileSize <= MAX_LEGACY_SINGLE_BLOCK_BYTES) {
                        "الفيديو القديم حجمه ${fileSize / 1024 / 1024} ميجابايت — يتجاوز حد المعالجة في الذاكرة"
                    }
                    val iv = ByteArray(12); din.readFully(iv)
                    val ctSize = (fileSize - 20).toInt()
                    require(ctSize > 0) { "بيانات الفيديو القديم تالفة" }
                    val ct = ByteArray(ctSize); din.readFully(ct)
                    val raw = crypto.decrypt(CryptoManager.EncryptedData(iv, ct))
                    writePortableChunks(raw, key, out)
                }
                else -> throw IllegalStateException("تنسيق فيديو غير متوقع: $magicStr")
            }
        }
    }

    private fun exportDocumentToPortableArchive(docFile: File, key: SecretKeySpec, out: DataOutputStream) {
        // WASI_DOC format: magic(8:"WASI_DOC") + iv(12) + GCM-ciphertext (device-bound).
        // We must decrypt to plaintext before PBKDF2-encrypting so the destination device
        // can re-encrypt under its own Keystore key on import (cross-device restore fix).
        val docBytes = DataInputStream(docFile.inputStream().buffered()).use { input ->
            input.readBoundedBytes((DocumentEncryption.MAX_BYTES + DocumentEncryption.ENVELOPE_OVERHEAD).toInt())
        }
        val magicBytes = "WASI_DOC".toByteArray(Charsets.US_ASCII)
        require(docBytes.size >= magicBytes.size + 12 + 1) { "Malformed WASI_DOC: too short" }
        require(docBytes.copyOfRange(0, magicBytes.size).contentEquals(magicBytes)) {
            "Malformed WASI_DOC: unexpected magic"
        }
        val iv = docBytes.copyOfRange(magicBytes.size, magicBytes.size + 12)
        val ciphertext = docBytes.copyOfRange(magicBytes.size + 12, docBytes.size)
        val plaintext = crypto.decrypt(CryptoManager.EncryptedData(iv, ciphertext))
        try {
            writePortableChunks(plaintext, key, out)
        } finally {
            plaintext.fill(0)
        }
    }

    private fun writePortableChunks(raw: ByteArray, key: SecretKeySpec, out: DataOutputStream) {
        val chunkCount = ((raw.size + BACKUP_CHUNK_SIZE - 1) / BACKUP_CHUNK_SIZE).coerceAtLeast(1)
        out.writeInt(chunkCount)
        var offset = 0
        while (offset < raw.size) {
            val end = minOf(offset + BACKUP_CHUNK_SIZE, raw.size)
            val (iv, ct) = BackupCrypto.encrypt(key, raw.copyOfRange(offset, end))
            out.write(iv); out.writeInt(ct.size); out.write(ct)
            offset = end
        }
        if (raw.isEmpty()) {
            val (iv, ct) = BackupCrypto.encrypt(key, ByteArray(0))
            out.write(iv); out.writeInt(ct.size); out.write(ct)
        }
    }

    // ── BAK4 restore (streaming) ───────────────────────────────────────────

    private suspend fun restoreFromDeviceArchive(din: DataInputStream, cancellation: RestoreCancellation) {
        val metaIv = ByteArray(12); din.readFully(metaIv)
        val metaCtLen = din.readInt()
        require(metaCtLen in 16..(MAX_METADATA_BYTES + 16)) { "حجم بيانات التعريف غير صالح" }
        val metaCt = ByteArray(metaCtLen); din.readFully(metaCt)
        val metaBytes = crypto.decrypt(CryptoManager.EncryptedData(metaIv, metaCt))
        val metaJson = JSONObject(String(metaBytes, Charsets.UTF_8))
        require(metaJson.optInt("version") == 3) { "إصدار الأرشيف غير مدعوم" }
        val sessionId = RestoreFiles.ROLLBACK_SESSION_PREFIX + UUID.randomUUID()
        val stagingDir = RestoreFiles.createStaging(context.filesDir, sessionId)
        val stagedFiles = mutableListOf<StagedFile>()
        // After handing off staging, the transaction or recovery worker owns cleanup.
        var journalOwned = false
        try {
            val fileCount = din.readInt()
            require(fileCount in 0..MAX_ARCHIVE_FILE_COUNT) { "عدد الملفات في النسخة غير صالح: $fileCount" }
            val seenIds = mutableSetOf<String>()
            val stagedByFileId = mutableMapOf<String, File>()
            repeat(fileCount) {
                cancellation.check()
                val idLen = din.readUnsignedShort()
                require(idLen in 1..MAX_FILE_ID_LEN) { "طول معرف الملف غير صالح: $idLen" }
                val idBytes = ByteArray(idLen); din.readFully(idBytes)
                val fileId = String(idBytes, Charsets.UTF_8)
                validateFileId(fileId)
                require(seenIds.add(fileId)) { "معرف ملف مكرر في النسخة: $fileId" }
                val stagingFile = File(stagingDir, fileId)
                stageFileFromDeviceArchive(
                    din, stagingFile, fileId.startsWith("doc_"), cancellation,
                )
                stagedByFileId[fileId] = stagingFile
            }
            require(din.read() == -1) { "Trailing archive data" }
            buildStagedFilesFromStreamingMetadata(metaJson, stagedByFileId, stagedFiles)
            require(stagedFiles.size == fileCount) { "ملفات الأرشيف لا تطابق بياناته الوصفية" }
            for (file in stagedFiles) {
                cancellation.check()
                when (file.final.parentFile?.name) {
                    "documents" -> validateStagedDeviceDocument(file)
                    "audio_wills" -> validateStagedDeviceMedia(file.staged, audio = true, cancellation = cancellation)
                    "video_wills" -> validateStagedDeviceMedia(file.staged, audio = false, cancellation = cancellation)
                }
            }
            journalOwned = true
            restoreAllStagedWithJournal(metaJson, sessionId, stagingDir, stagedFiles, reEncrypt = false, cancellation = cancellation)
        } catch (e: Exception) {
            if (!journalOwned) stagingDir.deleteRecursively()
            throw e
        } finally {
            RestoreFiles.releaseStaging(stagingDir)
        }
    }

    private fun stageFileFromDeviceArchive(
        din: DataInputStream, stagingFile: File, isDocument: Boolean, cancellation: RestoreCancellation,
    ) {
        val chunkCount = din.readInt()
        require(chunkCount in 1..MAX_CHUNK_COUNT) { "عدد الأجزاء غير صالح: $chunkCount" }
        var total = 0L
        stagingFile.outputStream().buffered().use { out ->
            repeat(chunkCount) {
                cancellation.check()
                val rawLen = din.readInt()
                require(rawLen in 0..MAX_CHUNK_BYTES) { "حجم الجزء غير صالح: $rawLen" }
                total += rawLen
                require(!isDocument || total <= DocumentEncryption.MAX_BYTES + DocumentEncryption.ENVELOPE_OVERHEAD) {
                    "حجم المستند يتجاوز الحد المسموح به"
                }
                val raw = ByteArray(rawLen); din.readFully(raw)
                out.write(raw)
            }
        }
    }

    private fun validateStagedDeviceMedia(file: File, audio: Boolean, cancellation: RestoreCancellation?) {
        val singleBlock = if (audio) WASI_AUD_MAGIC else WASI_VID_MAGIC
        val chunked = if (audio) WASI_AU2_MAGIC else "WASI_VD2"
        val maxSingleBlock = if (audio) MAX_AUDIO_FILE_BYTES else MAX_LEGACY_SINGLE_BLOCK_BYTES
        require(!audio || file.length() <= MAX_AUDIO_FILE_BYTES) { "حجم الصوت يتجاوز الحد المسموح به" }
        DataInputStream(file.inputStream().buffered()).use { input ->
            val magic = ByteArray(8).also(input::readFully).toString(Charsets.US_ASCII)
            fun authenticateChunk(size: Int, iv: ByteArray) {
                val ciphertext = ByteArray(size).also(input::readFully)
                crypto.decrypt(CryptoManager.EncryptedData(iv, ciphertext)).fill(0)
            }
            when (magic) {
                singleBlock -> {
                    require(file.length() in 36L..maxSingleBlock) { "حجم المرفق القديم غير صالح" }
                    val iv = ByteArray(12).also(input::readFully)
                    authenticateChunk((file.length() - 20).toInt(), iv)
                }
                chunked -> {
                    val count = input.readInt()
                    require(count in 1..MAX_CHUNK_COUNT) { "عدد أجزاء المرفق غير صالح" }
                    repeat(count) {
                        cancellation?.check()
                        val iv = ByteArray(12).also(input::readFully)
                        val size = input.readInt()
                        require(size in 16..MAX_CHUNK_BYTES) { "حجم جزء المرفق غير صالح" }
                        authenticateChunk(size, iv)
                    }
                }
                else -> throw IllegalArgumentException("تنسيق المرفق غير مدعوم")
            }
            require(input.read() == -1) { "بيانات زائدة بعد نهاية المرفق" }
        }
    }

    private fun validateStagedDeviceDocument(document: StagedFile) {
        val input = document.staged.inputStream().buffered()
        input.use {
            val size = document.staged.length()
            require(size <= DocumentEncryption.MAX_BYTES + DocumentEncryption.ENVELOPE_OVERHEAD)
            val key = crypto.getOrCreateKey()
            if (document.final.extension.equals("wasi_doc", ignoreCase = true) || DocumentEncryption.hasEnvelope(input)) {
                DocumentEncryption.verifyEnvelope(input, size, key)
            } else {
                // Earlier Android document imports could store the original file in private storage.
                val encrypted = File.createTempFile("document-", ".encrypted", document.staged.parentFile)
                try {
                    encrypted.outputStream().buffered().use { output -> DocumentEncryption.write(input, output, key) }
                    Files.move(encrypted.toPath(), document.staged.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                } finally {
                    encrypted.delete()
                }
            }
        }
    }

    // ── BAK3/BAK5 restore (streaming) ──────────────────────────────────────────

    private suspend fun restoreFromPortableArchive(
        input: DataInputStream, passphrase: String, sealed: Boolean, cancellation: RestoreCancellation?,
    ) {
        val seal = if (sealed) PortableBackupSeal.Reader(input) else null
        val din = seal?.body ?: input
        val salt = ByteArray(32); din.readFully(salt)
        RestoreFiles.checkpoint("archive-read")
        val metaIv = ByteArray(12); din.readFully(metaIv)
        val metaCtLen = din.readInt()
        require(metaCtLen in 16..(MAX_METADATA_BYTES + 16)) { "حجم بيانات التعريف غير صالح" }
        val metaCt = ByteArray(metaCtLen); din.readFully(metaCt)
        val key = BackupCrypto.pbkdf2Key(passphrase, salt)
        val metaBytes = try { BackupCrypto.decrypt(key, metaIv, metaCt) }
        catch (_: Exception) { throw IllegalArgumentException("كلمة المرور خاطئة أو الملف تالف") }
        val metaJson = JSONObject(String(metaBytes, Charsets.UTF_8))
        val expectedVersion = if (sealed) 5 else 3
        require(metaJson.optInt("version") == expectedVersion) { "إصدار الأرشيف غير مدعوم" }
        val declaredPlaintext = metaJson.optBoolean("portableDocumentsPlaintext", false)
        val encryptedDocumentIds = buildSet {
            val documents = metaJson.optJSONArray("documents") ?: JSONArray()
            for (index in 0 until documents.length()) {
                val document = documents.getJSONObject(index)
                if (document.optString("fileName").endsWith(".wasi_doc", ignoreCase = true)) {
                    add(document.optString("fileId"))
                }
            }
        }
        val sessionId = RestoreFiles.ROLLBACK_SESSION_PREFIX + UUID.randomUUID()
        val stagingDir = RestoreFiles.createStaging(context.filesDir, sessionId)
        val stagedFiles = mutableListOf<StagedFile>()
        var journalOwned = false
        try {
            val fileCount = din.readInt()
            require(fileCount in 0..MAX_ARCHIVE_FILE_COUNT) { "عدد الملفات غير صالح: $fileCount" }
            val seenIds = mutableSetOf<String>()
            val stagedByFileId = mutableMapOf<String, File>()
            repeat(fileCount) {
                val idLen = din.readUnsignedShort()
                require(idLen in 1..MAX_FILE_ID_LEN) { "طول معرف الملف غير صالح: $idLen" }
                val idBytes = ByteArray(idLen); din.readFully(idBytes)
                val fileId = String(idBytes, Charsets.UTF_8)
                validateFileId(fileId)
                require(seenIds.add(fileId)) { "معرف ملف مكرر: $fileId" }
                val stagingFile = File(stagingDir, fileId)
                when {
                    fileId.startsWith("audio_will_") -> stageAudioFromPortableArchive(din, stagingFile, key)
                    fileId.startsWith("video_will_") -> stageVideoFromPortableArchive(din, stagingFile, key)
                    else -> stageDocumentFromPortableArchive(
                        din, stagingFile, key, declaredPlaintext, fileId in encryptedDocumentIds,
                    )
                }
                stagedByFileId[fileId] = stagingFile
                RestoreFiles.checkpoint("attachment-staged")
            }
            if (seal != null) seal.verify(key)
            else require(din.read() == -1) { "بيانات زائدة في نهاية الأرشيف" }
            buildStagedFilesFromStreamingMetadata(metaJson, stagedByFileId, stagedFiles)
            require(stagedFiles.size == fileCount) { "ملفات الأرشيف لا تطابق بياناته الوصفية" }
            journalOwned = true
            restoreAllStagedWithJournal(metaJson, sessionId, stagingDir, stagedFiles, reEncrypt = true, cancellation = cancellation)
        } catch (e: Exception) {
            if (!journalOwned) stagingDir.deleteRecursively()
            throw e
        } finally {
            RestoreFiles.releaseStaging(stagingDir)
        }
    }

    // Writes WASI_AU2: magic(8) + chunkCount(4) + [iv(12)+ctLen(4)+ct]*N
    // Each portable chunk is decrypted then immediately re-encrypted with the device key,
    // keeping memory bounded to one chunk at a time regardless of total audio size.
    private fun stageAudioFromPortableArchive(din: DataInputStream, stagingFile: File, key: SecretKeySpec) {
        val chunkCount = din.readInt()
        require(chunkCount in 1..MAX_CHUNK_COUNT) { "عدد أجزاء الصوت غير صالح" }
        DataOutputStream(stagingFile.outputStream().buffered()).use { out ->
            out.write(WASI_AU2_MAGIC.toByteArray(Charsets.UTF_8))
            out.writeInt(chunkCount)
            repeat(chunkCount) {
                val iv = ByteArray(12); din.readFully(iv)
                val ctLen = din.readInt()
                require(ctLen in 1..MAX_CHUNK_BYTES) { "حجم جزء الصوت غير صالح: $ctLen" }
                val ct = ByteArray(ctLen); din.readFully(ct)
                val rawChunk = BackupCrypto.decrypt(key, iv, ct)
                val enc = crypto.encrypt(rawChunk)
                out.write(enc.iv); out.writeInt(enc.ciphertext.size); out.write(enc.ciphertext)
            }
        }
    }

    private fun stageVideoFromPortableArchive(din: DataInputStream, stagingFile: File, key: SecretKeySpec) {
        val chunkCount = din.readInt()
        require(chunkCount in 1..MAX_CHUNK_COUNT) { "عدد أجزاء الفيديو غير صالح: $chunkCount" }
        DataOutputStream(stagingFile.outputStream().buffered()).use { out ->
            out.write("WASI_VD2".toByteArray(Charsets.UTF_8))
            out.writeInt(chunkCount)
            repeat(chunkCount) {
                val iv = ByteArray(12); din.readFully(iv)
                val ctLen = din.readInt()
                require(ctLen in 1..MAX_CHUNK_BYTES) { "حجم جزء الفيديو غير صالح: $ctLen" }
                val ct = ByteArray(ctLen); din.readFully(ct)
                val rawChunk = BackupCrypto.decrypt(key, iv, ct)
                val enc = crypto.encrypt(rawChunk)
                out.write(enc.iv); out.writeInt(enc.ciphertext.size); out.write(enc.ciphertext)
            }
        }
    }

    private fun stageDocumentFromPortableArchive(
        din: DataInputStream,
        stagingFile: File,
        key: SecretKeySpec,
        declaredPlaintext: Boolean,
        expectDeviceEnvelope: Boolean,
    ) {
        val chunkCount = din.readInt()
        require(chunkCount in 1..MAX_CHUNK_COUNT) { "عدد أجزاء المستند غير صالح: $chunkCount" }
        val chunks = ArrayList<ByteArray>(chunkCount)
        var totalSize = 0L
        val maxSize = DocumentEncryption.MAX_BYTES +
            if (declaredPlaintext) 0 else DocumentEncryption.ENVELOPE_OVERHEAD
        try {
            repeat(chunkCount) {
                val iv = ByteArray(12)
                din.readFully(iv)
                val ctLen = din.readInt()
                require(ctLen in 1..MAX_CHUNK_BYTES) { "حجم جزء المستند غير صالح: $ctLen" }
                val ciphertext = ByteArray(ctLen)
                din.readFully(ciphertext)
                val chunk = BackupCrypto.decrypt(key, iv, ciphertext)
                chunks.add(chunk)
                RestoreFiles.checkpoint("attachment-decrypted")
                totalSize += chunk.size
                require(totalSize <= maxSize) { "حجم المستند يتجاوز الحد المسموح به" }
            }
            val document = ByteArray(totalSize.toInt())
            try {
                var offset = 0
                for (chunk in chunks) {
                    chunk.copyInto(document, offset)
                    offset += chunk.size
                    chunk.fill(0)
                }
                chunks.clear()
                stagingFile.outputStream().buffered().use { output ->
                    DocumentEncryption.restorePortable(
                        document, output, crypto.getOrCreateKey(), declaredPlaintext, expectDeviceEnvelope,
                    )
                }
            } finally {
                document.fill(0)
            }
        } finally {
            chunks.forEach { it.fill(0) }
        }
    }

    private fun buildStagedFilesFromStreamingMetadata(
        metaJson: JSONObject,
        stagedByFileId: Map<String, File>,
        stagedFiles: MutableList<StagedFile>,
    ) {
        val audioDir = File(context.filesDir, "audio_wills")
        val videoDir = File(context.filesDir, "video_wills")
        val docsDir = File(context.filesDir, "documents")
        val willsArr = metaJson.optJSONArray("wills") ?: JSONArray()
        for (i in 0 until willsArr.length()) {
            val w = willsArr.getJSONObject(i)
            val audioFid = w.optString("audioFileId", "")
            val videoFid = w.optString("videoFileId", "")
            if (audioFid.isNotEmpty()) {
                val stagedAudio = stagedByFileId[audioFid]
                    ?: throw IllegalArgumentException("ملف صوت مشار إليه غير موجود في الأرشيف")
                stagedFiles.add(StagedFile(stagedAudio, File(audioDir, "$audioFid.wasi_audio")))
            }
            if (videoFid.isNotEmpty()) {
                val stagedVideo = stagedByFileId[videoFid]
                    ?: throw IllegalArgumentException("ملف فيديو مشار إليه غير موجود في الأرشيف")
                stagedFiles.add(StagedFile(stagedVideo, File(videoDir, "$videoFid.wasi_video")))
            }
        }
        val docsArr = metaJson.optJSONArray("documents") ?: JSONArray()
        for (i in 0 until docsArr.length()) {
            val doc = docsArr.getJSONObject(i)
            val fid = doc.optString("fileId", "")
            val fileName = doc.optString("fileName", "")
            require(fid.isNotEmpty() == fileName.isNotEmpty()) { "Incomplete document reference" }
            if (fid.isNotEmpty()) {
                validateFileId(fileName)
                val stagedDoc = stagedByFileId[fid]
                    ?: throw IllegalArgumentException("مستند مشار إليه غير موجود في الأرشيف")
                stagedFiles.add(StagedFile(stagedDoc, File(docsDir, fileName)))
            }
        }
    }

    // ── Atomic restore with Room journal ─────────────────────────────────

    private suspend fun restoreAllStagedWithJournal(
        metaJson: JSONObject,
        sessionId: String,
        stagingDir: File,
        stagedFiles: List<StagedFile>,
        reEncrypt: Boolean,
        cancellation: RestoreCancellation?,
    ) {
        var journalOwnsStaging = false
        try {
            RestoreFiles.mutex.withLock {
                cancellation?.check()
                check(restoreJournalDao.getPendingJournal() == null) { "An earlier restore is pending" }
                val filesDir = context.filesDir.canonicalFile
                val allowedDirectories = setOf("documents", "audio_wills", "video_wills")
                    .map { File(filesDir, it) }.toSet()
                val entries = stagedFiles.mapIndexed { index, sf ->
                    val requested = sf.final.canonicalFile
                    require(requested.name == sf.final.name && requested.parentFile in allowedDirectories) {
                        "Invalid restore destination"
                    }
                    val dest = RestoreFiles.rollbackDestination(requested, sessionId, index)
                    require(sf.staged.isFile && sf.staged.canonicalFile.parentFile == stagingDir.canonicalFile) {
                        "Missing or invalid staged restore file"
                    }
                    check(!Files.exists(dest.toPath(), NOFOLLOW_LINKS)) { "Restore destination already exists" }
                    java.io.RandomAccessFile(sf.staged, "rw").use { it.fd.sync() }
                    RestoreFiles.Entry(sf.staged, dest, sf.staged.length(), RestoreFiles.sha256(sf.staged))
                }
                val destinations = stagedFiles.map { it.final.absolutePath }
                require(destinations.toSet().size == entries.size &&
                    entries.map { it.staged }.toSet().size == entries.size
                ) { "Duplicate restore attachment" }
                val restoredPaths = destinations.zip(entries.map { it.destination.absolutePath }).toMap()
                val journalJson = JSONArray(entries.map { it.toJson() }).toString()
                try {
                    cancellation?.check()
                    RestoreFiles.checkpoint("before-journal")
                    withContext(NonCancellable) {
                        journalOwnsStaging = true
                        restoreJournalDao.insertJournal(
                            RestoreJournalEntity(sessionId, journalJson, stagingDir.absolutePath)
                        )
                    }
                    RestoreFiles.checkpoint("after-journal")
                    RestoreFiles.checkpoint("before-first-move")
                    for ((index, entry) in entries.withIndex()) {
                        currentCoroutineContext().ensureActive()
                        cancellation?.check()
                        RestoreFiles.moveNewAttachment(entry)
                        if (index < entries.lastIndex) RestoreFiles.checkpoint("between-moves")
                    }
                    RestoreFiles.checkpoint("after-moves")
                    // Publish under fresh names and sync directory entries before Room can reference them.
                    val directories = entries.mapNotNull { it.destination.parentFile }.toSet()
                    for (directory in directories + filesDir) {
                        val fd = Os.open(directory.absolutePath, OsConstants.O_RDONLY, 0)
                        try {
                            Os.fsync(fd)
                        } finally {
                            Os.close(fd)
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    RestoreFiles.checkpoint("before-room")
                    if (cancellation != null) {
                        cancellation.beginCommit()
                        _canCancelRestore.value = false
                    }
                    withContext(NonCancellable) {
                        db.withTransaction {
                            willDao.deleteAllWills()
                            debtDao.deleteAll()
                            assetDao.deleteAll()
                            entrustedDao.deleteAll()
                            beneficiaryDao.deleteAll()
                            digitalAccountDao.deleteAll()
                            documentDao.deleteAll()
                            vaultItemDao.deleteAll()
                            RestoreFiles.checkpoint("inside-room")
                            restoreWillsFromStaged(
                                metaJson.getJSONArray("wills"), reEncrypt,
                                metaJson.optBoolean("portableWillContentPlaintext", false), restoredPaths,
                            )
                            val protectFields: (String) -> String = when {
                                !reEncrypt -> { value -> value }
                                metaJson.optInt("version") in 1..2 -> ::restoreLegacyPortableField
                                else -> { value -> value.enc() }
                            }
                            restoreDebts(metaJson, protectFields)
                            restoreAssets(metaJson, protectFields)
                            restoreEntrusted(metaJson, protectFields)
                            restoreBeneficiaries(metaJson, protectFields)
                            restoreDigitalAccounts(metaJson, protectFields)
                            restoreDocumentsFromStaged(metaJson.getJSONArray("documents"), restoredPaths)
                            restoreVaultItems(metaJson, reEncrypt)
                            restoreJournalDao.deleteJournal(sessionId)
                        }
                        journalOwnsStaging = false
                        RestoreFiles.checkpoint("after-room")
                    }
                } catch (e: Exception) {
                    withContext(NonCancellable) {
                        // The journal row and the original data survive together if Room rolled back.
                        runCatching {
                            if (restoreJournalDao.getPendingJournal()?.sessionId == sessionId) {
                                RestoreFiles.rollBackUncommitted(filesDir, sessionId, entries)
                                restoreJournalDao.deleteJournal(sessionId)
                            }
                            journalOwnsStaging = false
                        }.exceptionOrNull()?.let(e::addSuppressed)
                    }
                    throw e
                }
            }
        } finally {
            if (!journalOwnsStaging) {
                RestoreFiles.checkpoint("staging-cleanup")
                stagingDir.deleteRecursively()
            }
        }
    }

    // ── Legacy BAK/BAK2 restore ───────────────────────────────────────────

    private data class StagedFile(val staged: File, val final: File)

    private suspend fun restoreAllStaged(
        json: String, reEncrypt: Boolean, cancellation: RestoreCancellation?,
    ) {
        val root = JSONObject(json)
        val version = root.optInt("version")
        require(version in 1..2) { "إصدار ملف النسخة غير مدعوم: $version" }
        val requiredKeys = listOf("wills", "debts", "assets", "entrusted",
            "beneficiaries", "digitalAccounts", "documents", "vaultItems")
        for (key in requiredKeys) require(root.has(key)) { "بيانات ناقصة: $key" }
        val sessionId = RestoreFiles.ROLLBACK_SESSION_PREFIX + UUID.randomUUID()
        val stagingDir = RestoreFiles.createStaging(context.filesDir, sessionId)
        val stagedFiles = mutableListOf<StagedFile>()
        var journalOwned = false
        try {
            val willsArr = root.getJSONArray("wills")
            for (i in 0 until willsArr.length()) {
                cancellation?.check()
                stageWillMediaFiles(willsArr.getJSONObject(i), i, stagingDir, stagedFiles, reEncrypt, cancellation)
            }
            val docsArr = root.getJSONArray("documents")
            for (i in 0 until docsArr.length()) {
                cancellation?.check()
                stageDocumentFile(docsArr.getJSONObject(i), i, stagingDir, stagedFiles, cancellation)
            }
            journalOwned = true
            restoreAllStagedWithJournal(root, sessionId, stagingDir, stagedFiles, reEncrypt, cancellation)
        } catch (e: Exception) {
            if (!journalOwned) stagingDir.deleteRecursively()
            throw e
        } finally {
            RestoreFiles.releaseStaging(stagingDir)
        }
    }

    private fun stageWillMediaFiles(
        w: JSONObject, index: Int, stagingDir: File,
        staged: MutableList<StagedFile>, reEncrypt: Boolean, cancellation: RestoreCancellation?,
    ) {
        val audioFileName = w.optString("audioFileName", "")
        val audioDataB64 = w.optString("audioData", "")
        require(audioFileName.isNotEmpty() == audioDataB64.isNotEmpty()) { "ملف صوت مشار إليه غير مكتمل" }
        if (audioFileName.isNotEmpty() && audioDataB64.isNotEmpty()) {
            validateFileId(audioFileName)
            val rawBytes = Base64.decode(audioDataB64, Base64.NO_WRAP)
            require(rawBytes.isNotEmpty()) { "بيانات الصوت للوصية ${index + 1} فارغة" }
            val finalDir = File(context.filesDir, "audio_wills")
            val (stagingBytes, finalFileName) = if (reEncrypt) {
                val enc = crypto.encrypt(rawBytes)
                (WASI_AUD_MAGIC.toByteArray(Charsets.UTF_8) + enc.iv + enc.ciphertext) to
                        (audioFileName.substringBeforeLast(".") + ".wasi_audio")
            } else rawBytes to audioFileName
            val stagingFile = File(stagingDir, "audio_will_$index")
            stagingFile.writeBytes(stagingBytes)
            validateStagedDeviceMedia(stagingFile, audio = true, cancellation = cancellation)
            staged.add(StagedFile(stagingFile, File(finalDir, finalFileName)))
        }
        val videoFileName = w.optString("videoFileName", "")
        val videoDataB64 = w.optString("videoData", "")
        val videoSkipped = w.optBoolean("videoSkipped", false)
        require(videoSkipped || videoFileName.isNotEmpty() == videoDataB64.isNotEmpty()) {
            "ملف فيديو مشار إليه غير مكتمل"
        }
        if (videoFileName.isNotEmpty() && videoDataB64.isNotEmpty() && !videoSkipped) {
            validateFileId(videoFileName)
            val rawBytes = Base64.decode(videoDataB64, Base64.NO_WRAP)
            require(rawBytes.isNotEmpty()) { "بيانات الفيديو للوصية ${index + 1} فارغة" }
            val finalDir = File(context.filesDir, "video_wills")
            val (stagingBytes, finalFileName) = if (reEncrypt) {
                val enc = crypto.encrypt(rawBytes)
                (WASI_VID_MAGIC.toByteArray(Charsets.UTF_8) + enc.iv + enc.ciphertext) to
                        (videoFileName.substringBeforeLast(".") + ".wasi_video")
            } else rawBytes to videoFileName
            val stagingFile = File(stagingDir, "video_will_$index")
            stagingFile.writeBytes(stagingBytes)
            validateStagedDeviceMedia(stagingFile, audio = false, cancellation = cancellation)
            staged.add(StagedFile(stagingFile, File(finalDir, finalFileName)))
        }
    }

    private fun stageDocumentFile(
        doc: JSONObject, index: Int, stagingDir: File, staged: MutableList<StagedFile>,
        cancellation: RestoreCancellation?,
    ) {
        val fileDataB64 = doc.optString("fileData", "")
        val fileName = doc.optString("fileName", "")
        val finalDir = File(context.filesDir, "documents")
        val stagingFile = File(stagingDir, "doc_$index")
        require(fileDataB64.isEmpty() || fileName.isNotEmpty()) { "اسم المستند مفقود من الأرشيف" }
        if (fileName.isNotEmpty()) {
            require(fileDataB64.isNotEmpty()) { "المستند مفقود من الأرشيف" }
            validateFileId(fileName)
            val rawBytes = Base64.decode(fileDataB64, Base64.NO_WRAP)
            try {
                stagingFile.outputStream().buffered().use { output ->
                    DocumentEncryption.restorePortable(
                        rawBytes, output, crypto.getOrCreateKey(), declaredPlaintext = false,
                        expectDeviceEnvelope = fileName.endsWith(".wasi_doc", ignoreCase = true),
                    )
                }
                staged.add(StagedFile(stagingFile, File(finalDir, fileName)))
            } finally {
                rawBytes.fill(0)
            }
        } else {
            val path = doc.optString("filePath", "").takeIf(String::isNotEmpty) ?: return
            val existing = File(path)
            validateFileId(existing.name)
            require(existing.isAbsolute && existing.canonicalFile.parentFile == finalDir.canonicalFile &&
                Files.isRegularFile(existing.toPath(), NOFOLLOW_LINKS)) { "Missing or invalid legacy attachment" }
            existing.inputStream().buffered().use { input ->
                stagingFile.outputStream().buffered().use { output ->
                    val buffer = ByteArray(STREAM_COPY_BUF)
                    var copied = 0L
                    while (true) {
                        cancellation?.check()
                        val count = input.read(buffer)
                        if (count == -1) break
                        copied += count
                        require(copied <= DocumentEncryption.MAX_BYTES + DocumentEncryption.ENVELOPE_OVERHEAD)
                        output.write(buffer, 0, count)
                    }
                    require(copied > 0L) { "Empty legacy attachment" }
                }
            }
            val document = StagedFile(stagingFile, File(finalDir, existing.name))
            validateStagedDeviceDocument(document)
            staged.add(document)
        }
    }

    // ── Restore DB rows ───────────────────────────────────────────────────

    private suspend fun restoreWillsFromStaged(
        arr: JSONArray, reEncrypt: Boolean, declaredPlaintext: Boolean, restoredPaths: Map<String, String>,
    ) {
        val audioDir = File(context.filesDir, "audio_wills")
        val videoDir = File(context.filesDir, "video_wills")
        for (i in 0 until arr.length()) {
            val w = arr.getJSONObject(i)
            val audioFileId = w.optString("audioFileId", "")
            val videoFileId = w.optString("videoFileId", "")
            val audioFileName = w.optString("audioFileName", "")
            val audioDataB64 = w.optString("audioData", "")
            val videoFileName = w.optString("videoFileName", "")
            val videoDataB64 = w.optString("videoData", "")
            val videoSkipped = w.optBoolean("videoSkipped", false)
            val restoredAudioPath: String? = when {
                audioFileId.isNotEmpty() -> File(audioDir, "$audioFileId.wasi_audio").absolutePath
                audioFileName.isNotEmpty() && audioDataB64.isNotEmpty() -> {
                    val fn = if (reEncrypt) audioFileName.substringBeforeLast(".") + ".wasi_audio" else audioFileName
                    File(audioDir, fn).absolutePath
                }
                else -> null
            }
            val restoredVideoPath: String? = when {
                videoFileId.isNotEmpty() -> File(videoDir, "$videoFileId.wasi_video").absolutePath
                videoFileName.isNotEmpty() && !videoSkipped && videoDataB64.isNotEmpty() -> {
                    val fn = if (reEncrypt) videoFileName.substringBeforeLast(".") + ".wasi_video" else videoFileName
                    File(videoDir, fn).absolutePath
                }
                else -> null
            }
            val archivedContent = w.getString("content")
            val content = when {
                !reEncrypt -> archivedContent
                declaredPlaintext -> archivedContent.enc()
                else -> {
                    val plaintext = try {
                        archivedContent.dec()
                    } catch (e: java.security.GeneralSecurityException) {
                        throw IllegalArgumentException(
                            "تعذّر فتح نص وصية في النسخة القديمة. أعد تصدير النسخة من الجهاز الأصلي.", e,
                        )
                    }
                    plaintext.enc()
                }
            }
            willDao.insertWill(WillEntity(
                title = w.getString("title"), content = content,
                audioPath = restoredAudioPath?.let(restoredPaths::getValue),
                videoPath = restoredVideoPath?.let(restoredPaths::getValue),
                isDraft = w.optBoolean("isDraft", true),
                legalDisclaimer = w.optBoolean("legalDisclaimer", false),
                createdAt = w.optLong("createdAt", System.currentTimeMillis()),
                updatedAt = w.optLong("updatedAt", System.currentTimeMillis()),
            ))
        }
    }

    private suspend fun restoreDocumentsFromStaged(arr: JSONArray, restoredPaths: Map<String, String>) {
        val finalDir = File(context.filesDir, "documents")
        for (i in 0 until arr.length()) {
            val doc = arr.getJSONObject(i)
            val fileId = doc.optString("fileId", "")
            val fileDataB64 = doc.optString("fileData", "")
            val fileName = doc.optString("fileName", "")
            val legacyFilePath = doc.optString("filePath", "")
            val restoredFilePath = when {
                fileId.isNotEmpty() && fileName.isNotEmpty() -> restoredPaths.getValue(File(finalDir, fileName).absolutePath)
                fileName.isNotEmpty() && fileDataB64.isNotEmpty() -> restoredPaths.getValue(File(finalDir, fileName).absolutePath)
                legacyFilePath.isNotEmpty() -> restoredPaths.getValue(File(finalDir, File(legacyFilePath).name).absolutePath)
                else -> ""
            }
            documentDao.insertDocument(DocumentEntity(
                title = doc.getString("title"),
                category = doc.optString("category", ""),
                filePath = restoredFilePath,
                mimeType = doc.optString("mimeType", "application/octet-stream"),
                notes = doc.optString("notes", ""),
                createdAt = doc.optLong("createdAt", System.currentTimeMillis()),
                updatedAt = doc.optLong("updatedAt", System.currentTimeMillis()),
            ))
        }
    }

    private fun restoreLegacyPortableField(value: String): String {
        val plaintext = try {
            value.dec()
        } catch (e: GeneralSecurityException) {
            throw IllegalArgumentException("تتطلب بعض حقول النسخة القديمة مفاتيح التثبيت الأصلي.", e)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("يتعذّر التحقق من حقل مشفّر في النسخة القديمة.", e)
        }
        return plaintext.enc()
    }

    private suspend fun restoreDebts(root: JSONObject, protect: (String) -> String) {
        val arr = root.getJSONArray("debts")
        for (i in 0 until arr.length()) {
            val d = arr.getJSONObject(i)
            debtDao.insertDebt(DebtEntity(
                direction = DebtDirection.valueOf(d.getString("direction")),
                personName = protect(d.getString("personName")),
                amount = d.getDouble("amount"),
                currency = d.optString("currency", "EGP"),
                dueDate = d.optLong("dueDate", 0L).takeIf { it > 0L },
                description = protect(d.optString("description", "")),
                evidence = protect(d.optString("evidence", "")),
                status = RepaymentStatus.valueOf(d.getString("status")),
                createdAt = d.optLong("createdAt", System.currentTimeMillis()),
                updatedAt = d.optLong("updatedAt", System.currentTimeMillis()),
            ))
        }
    }

    private suspend fun restoreAssets(root: JSONObject, protect: (String) -> String) {
        val arr = root.getJSONArray("assets")
        for (i in 0 until arr.length()) {
            val a = arr.getJSONObject(i)
            assetDao.insertAsset(AssetEntity(
                type = AssetType.valueOf(a.getString("type")),
                name = protect(a.getString("name")),
                description = protect(a.optString("description", "")),
                estimatedValue = a.optDouble("estimatedValue", 0.0).takeIf { it > 0.0 },
                currency = a.optString("currency", "EGP"),
                location = protect(a.optString("location", "")),
                accountReference = protect(a.optString("accountReference", "")),
                notes = protect(a.optString("notes", "")),
                createdAt = a.optLong("createdAt", System.currentTimeMillis()),
                updatedAt = a.optLong("updatedAt", System.currentTimeMillis()),
            ))
        }
    }

    private suspend fun restoreEntrusted(root: JSONObject, protect: (String) -> String) {
        val arr = root.getJSONArray("entrusted")
        for (i in 0 until arr.length()) {
            val e = arr.getJSONObject(i)
            entrustedDao.insertEntrusted(EntrustedEntity(
                ownerName = protect(e.getString("ownerName")),
                ownerPhone = protect(e.optString("ownerPhone", "")),
                itemDescription = protect(e.getString("itemDescription")),
                returnInstructions = protect(e.optString("returnInstructions", "")),
                evidence = protect(e.optString("evidence", "")),
                createdAt = e.optLong("createdAt", System.currentTimeMillis()),
                updatedAt = e.optLong("updatedAt", System.currentTimeMillis()),
            ))
        }
    }

    private suspend fun restoreBeneficiaries(root: JSONObject, protect: (String) -> String) {
        val arr = root.getJSONArray("beneficiaries")
        for (i in 0 until arr.length()) {
            val b = arr.getJSONObject(i)
            beneficiaryDao.insertBeneficiary(BeneficiaryEntity(
                fullName = protect(b.getString("fullName")),
                relation = b.optString("relation", ""),
                phone = protect(b.optString("phone", "")),
                email = protect(b.optString("email", "")),
                nationalId = protect(b.optString("nationalId", "")),
                isEmergencyContact = b.optBoolean("isEmergency", false),
                emergencyPriority = b.optInt("emergencyPriority", 0),
                canAccessWill = b.optBoolean("canAccessWill", false),
                notes = protect(b.optString("notes", "")),
                createdAt = b.optLong("createdAt", System.currentTimeMillis()),
                updatedAt = b.optLong("updatedAt", System.currentTimeMillis()),
            ))
        }
    }

    private suspend fun restoreDigitalAccounts(root: JSONObject, protect: (String) -> String) {
        val arr = root.getJSONArray("digitalAccounts")
        for (i in 0 until arr.length()) {
            val da = arr.getJSONObject(i)
            digitalAccountDao.insertAccount(DigitalAccountEntity(
                platform = protect(da.getString("platform")),
                accountIdentifier = protect(da.getString("accountIdentifier")),
                instructions = protect(da.optString("instructions", "")),
                subscriptionCost = da.optDouble("subscriptionCost", 0.0).takeIf { it > 0.0 },
                currency = da.optString("currency", "EGP"),
                notes = protect(da.optString("notes", "")),
                createdAt = da.optLong("createdAt", System.currentTimeMillis()),
                updatedAt = da.optLong("updatedAt", System.currentTimeMillis()),
            ))
        }
    }

    private fun vaultBackupField(value: String?, portable: Boolean): String {
        if (value == null) return ""
        if (portable) return vaultCrypto.decrypt(value)
        return if (vaultCrypto.isProtected(value)) vaultCrypto.decrypt(value).enc() else value
    }

    private suspend fun restoreVaultItems(root: JSONObject, reEncrypt: Boolean) {
        val arr = root.getJSONArray("vaultItems")
        for (i in 0 until arr.length()) {
            val v = arr.getJSONObject(i)
            val category = runCatching { VaultCategory.valueOf(v.optString("category", "OTHER")) }
                .getOrDefault(VaultCategory.OTHER)
            val encOrRaw: (String) -> String? = { raw ->
                raw.takeIf { it.isNotEmpty() }?.let { if (reEncrypt) vaultCrypto.encrypt(it) else vaultCrypto.encrypt(vaultCrypto.decrypt(it)) }
            }
            vaultItemDao.insert(VaultItemEntity(
                serviceName = encOrRaw(v.getString("serviceName")) ?: vaultCrypto.encrypt(""),
                category = category,
                password = encOrRaw(v.getString("password")) ?: vaultCrypto.encrypt(""),
                username = encOrRaw(v.optString("username", "")),
                email = encOrRaw(v.optString("email", "")),
                websiteUrl = encOrRaw(v.optString("websiteUrl", "")),
                accountIdentifier = encOrRaw(v.optString("accountIdentifier", "")),
                recoveryEmail = encOrRaw(v.optString("recoveryEmail", "")),
                recoveryPhone = encOrRaw(v.optString("recoveryPhone", "")),
                recoveryCodes = encOrRaw(v.optString("recoveryCodes", "")),
                notes = encOrRaw(v.optString("notes", "")),
                createdAt = v.optLong("createdAt", System.currentTimeMillis()),
                updatedAt = v.optLong("updatedAt", System.currentTimeMillis()),
            ))
        }
    }

    // ── Shared array builders ─────────────────────────────────────────────

    private fun buildDebtsArray(debts: List<DebtEntity>, portable: Boolean) = JSONArray(debts.map { d ->
        JSONObject().apply {
            put("createdAt", d.createdAt); put("updatedAt", d.updatedAt)
            put("direction", d.direction.name)
            put("personName", if (portable) d.personName.dec() else d.personName)
            put("amount", d.amount); put("currency", d.currency)
            put("dueDate", d.dueDate ?: 0L)
            put("description", if (portable) d.description.dec() else d.description)
            put("evidence", if (portable) d.evidence.dec() else d.evidence)
            put("status", d.status.name)
        }
    })

    private fun buildAssetsArray(assets: List<AssetEntity>, portable: Boolean) = JSONArray(assets.map { a ->
        JSONObject().apply {
            put("createdAt", a.createdAt); put("updatedAt", a.updatedAt)
            put("type", a.type.name)
            put("name", if (portable) a.name.dec() else a.name)
            put("description", if (portable) a.description.dec() else a.description)
            put("estimatedValue", a.estimatedValue ?: 0.0); put("currency", a.currency)
            put("location", if (portable) a.location.dec() else a.location)
            put("accountReference", if (portable) a.accountReference.dec() else a.accountReference)
            put("notes", if (portable) a.notes.dec() else a.notes)
        }
    })

    private fun buildEntrustedArray(entrusted: List<EntrustedEntity>, portable: Boolean) = JSONArray(entrusted.map { e ->
        JSONObject().apply {
            put("createdAt", e.createdAt); put("updatedAt", e.updatedAt)
            put("ownerName", if (portable) e.ownerName.dec() else e.ownerName)
            put("ownerPhone", if (portable) e.ownerPhone.dec() else e.ownerPhone)
            put("itemDescription", if (portable) e.itemDescription.dec() else e.itemDescription)
            put("returnInstructions", if (portable) e.returnInstructions.dec() else e.returnInstructions)
            put("evidence", if (portable) e.evidence.dec() else e.evidence)
        }
    })

    private fun buildBeneficiariesArray(beneficiaries: List<BeneficiaryEntity>, portable: Boolean) = JSONArray(beneficiaries.map { b ->
        JSONObject().apply {
            put("createdAt", b.createdAt); put("updatedAt", b.updatedAt)
            put("fullName", if (portable) b.fullName.dec() else b.fullName)
            put("relation", b.relation)
            put("phone", if (portable) b.phone.dec() else b.phone)
            put("email", if (portable) b.email.dec() else b.email)
            put("nationalId", if (portable) b.nationalId.dec() else b.nationalId)
            put("isEmergency", b.isEmergencyContact); put("emergencyPriority", b.emergencyPriority)
            put("canAccessWill", b.canAccessWill)
            put("notes", if (portable) b.notes.dec() else b.notes)
        }
    })

    private fun buildDigitalAccountsArray(accounts: List<DigitalAccountEntity>, portable: Boolean) = JSONArray(accounts.map { da ->
        JSONObject().apply {
            put("createdAt", da.createdAt); put("updatedAt", da.updatedAt)
            put("platform", if (portable) da.platform.dec() else da.platform)
            put("accountIdentifier", if (portable) da.accountIdentifier.dec() else da.accountIdentifier)
            put("instructions", if (portable) da.instructions.dec() else da.instructions)
            put("subscriptionCost", da.subscriptionCost ?: 0.0); put("currency", da.currency)
            put("notes", if (portable) da.notes.dec() else da.notes)
        }
    })

    // ── Validation helpers ────────────────────────────────────────────────

    private fun validateFileId(id: String) {
        require(id.isNotEmpty() && id != "." && id.length <= MAX_FILE_ID_LEN) { "معرف الملف طويل جداً" }
        require(!id.contains('/') && !id.contains('\\') && !id.contains("..")) {
            "معرف الملف يحتوي على محارف غير مسموح بها"
        }
        require(id.none { it.isISOControl() }) { "معرف الملف يحتوي على محارف تحكم" }
    }


    private fun DataInputStream.readBoundedBytes(limit: Int): ByteArray {
        val buf = java.io.ByteArrayOutputStream()
        val tmp = ByteArray(STREAM_COPY_BUF)
        var total = 0
        var n: Int
        while (read(tmp).also { n = it } != -1) {
            total += n
            require(total <= limit) { "الأرشيف أكبر من الحد المسموح به ($limit بايت)" }
            buf.write(tmp, 0, n)
        }
        return buf.toByteArray()
    }

    private data class MediaFile(val fileId: String, val file: File, val type: MediaType)
    private enum class MediaType { AUDIO, VIDEO, DOCUMENT }

    companion object {
        internal const val ERROR_IMPORT_DOCUMENT = "❌ تعذّرت قراءة الملف. تحقق من صلاحية الوصول واختره مجدداً."
        private const val ERROR_EXPORT_DOCUMENT = "❌ تعذّرت كتابة النسخة. تحقق من مساحة التخزين والوجهة."
        private const val ERROR_RESTORE = "❌ تعذّرت الاستعادة. تحقق من سلامة الملف ومساحة التخزين."

        /** Shown when a device-bound (BAK4) archive is opened on a different device. */
        internal const val ERROR_CROSS_DEVICE_RESTORE =
            "❌ تعذّر فك تشفير النسخة — هذا الملف مخصص لجهاز آخر."

        const val WASI_AUD_MAGIC = "WASI_AUD"
        const val WASI_AU2_MAGIC = "WASI_AU2"  // chunked device-encrypted audio (bounded memory)
        const val WASI_BAK2_MAGIC = "WASI_BAK2"
        const val WASI_BAK3_MAGIC = "WASI_BAK3"
        const val WASI_BAK4_MAGIC = "WASI_BAK4"
        const val BACKUP_CHUNK_SIZE = 4 * 1024 * 1024
        const val STREAM_COPY_BUF = 256 * 1024
        const val MAX_METADATA_BYTES = 10 * 1024 * 1024        // 10 MB metadata
        const val MAX_CHUNK_BYTES = 5 * 1024 * 1024            // 5 MB per encrypted chunk
        const val MAX_CHUNK_COUNT = 500_000                    // ~2 TB at 4MB chunks
        const val MAX_ARCHIVE_FILE_COUNT = 10_000
        const val MAX_FILE_ID_LEN = 128
        const val MAX_LEGACY_ARCHIVE_BYTES = 200 * 1024 * 1024  // 200 MB legacy BAK/BAK2
        const val MAX_LEGACY_SINGLE_BLOCK_BYTES = 200 * 1024 * 1024L
        const val MAX_AUDIO_FILE_BYTES = 100 * 1024 * 1024L    // 100 MB per audio (voice memos)
    }
}
