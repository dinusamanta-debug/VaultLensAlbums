package com.vaultlens.albums.data.drive

import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Environment
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import com.vaultlens.albums.data.db.DriveBackupEntity
import com.vaultlens.albums.data.db.VaultLensDatabase
import com.vaultlens.albums.data.prefs.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File

data class DriveSyncStatus(
    val isConnected: Boolean = false,
    val accountEmail: String = "",
    val isBackingUp: Boolean = false,
    val isLoadingRemote: Boolean = false,
    val uploadedThisRun: Int = 0,
    val totalThisRun: Int = 0,
    val currentFileName: String = "",
    val lastBackupTimeMs: Long = 0L,
    val remoteFiles: List<DriveRemoteFile> = emptyList(),
    val error: String? = null
)

class GoogleDriveSyncManager private constructor(private val appContext: Context) {

    private val database = VaultLensDatabase.getInstance(appContext)
    private val mediaDao = database.mediaDao()
    private val backupDao = database.driveBackupDao()
    private val settingsRepo = SettingsRepository(appContext)
    private val driveClient = GoogleDriveClient()
    private val backupMutex = Mutex()

    private val _status = MutableStateFlow(DriveSyncStatus())
    val status: StateFlow<DriveSyncStatus> = _status.asStateFlow()

    private val signInClient: GoogleSignInClient by lazy {
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(DriveBackupPolicy.DRIVE_FILE_SCOPE))
            .build()
        GoogleSignIn.getClient(appContext, gso)
    }

    fun getSignInIntent(): Intent = signInClient.signInIntent

    suspend fun refreshConnectionState() {
        val account = getAuthorizedAccount()
        val settings = settingsRepo.getSettings()
        val email = account?.email ?: ""
        _status.value = _status.value.copy(
            isConnected = account != null,
            accountEmail = email,
            lastBackupTimeMs = settings.driveLastBackupTimeMs
        )
    }

    suspend fun handleSignInResult(account: GoogleSignInAccount?) {
        if (account != null && !account.email.isNullOrBlank()) {
            settingsRepo.setDriveAccountEmail(account.email!!)
            _status.value = _status.value.copy(
                isConnected = true,
                accountEmail = account.email!!,
                error = null
            )
        } else {
            _status.value = _status.value.copy(
                isConnected = false,
                accountEmail = "",
                error = "Google sign-in cancelled or OAuth client ID not configured yet."
            )
        }
    }

    suspend fun disconnect() {
        withContext(Dispatchers.IO) {
            runCatching { signInClient.signOut() }
        }
        settingsRepo.clearDriveAccount()
        _status.value = DriveSyncStatus(
            isConnected = false,
            accountEmail = "",
            lastBackupTimeMs = _status.value.lastBackupTimeMs
        )
    }

    fun isConnected(): Boolean = getAuthorizedAccount() != null

    private fun getAuthorizedAccount(): GoogleSignInAccount? {
        val account = GoogleSignIn.getLastSignedInAccount(appContext) ?: return null
        val hasScope = GoogleSignIn.hasPermissions(account, Scope(DriveBackupPolicy.DRIVE_FILE_SCOPE))
        return if (hasScope) account else null
    }

    private fun isOnWifi(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private suspend fun fetchAccessToken(account: GoogleSignInAccount): String =
        withContext(Dispatchers.IO) {
            val androidAccount = account.account
                ?: throw IllegalStateException("Google account object missing")
            GoogleAuthUtil.getToken(
                appContext,
                androidAccount,
                DriveBackupPolicy.OAUTH_SCOPE_STRING
            )
        }

    suspend fun runBackup(respectWifiOnly: Boolean = true, maxFilesPerRun: Int = 50): Result<Int> =
        withContext(Dispatchers.IO) {
            val account = getAuthorizedAccount()
            if (account == null) {
                return@withContext Result.failure(IllegalStateException("Google Drive not connected"))
            }

            val settings = settingsRepo.getSettings()
            if (respectWifiOnly && settings.driveWifiOnly && !isOnWifi()) {
                _status.value = _status.value.copy(
                    error = "Waiting for Wi-Fi (Wi-Fi only backup is enabled)"
                )
                return@withContext Result.success(0)
            }

            if (!backupMutex.tryLock()) {
                return@withContext Result.success(0)
            }

            try {
                val allItems = mediaDao.getAllOnce()
                val existingBackups = backupDao.getAllOnce()
                val pending = DriveBackupPolicy.selectPendingUploads(allItems, existingBackups, settings)
                    .take(maxFilesPerRun)

                if (pending.isEmpty()) {
                    val now = System.currentTimeMillis()
                    settingsRepo.recordDriveBackupCompleted(now)
                    _status.value = _status.value.copy(
                        isBackingUp = false,
                        uploadedThisRun = 0,
                        totalThisRun = 0,
                        currentFileName = "",
                        lastBackupTimeMs = now,
                        error = null
                    )
                    return@withContext Result.success(0)
                }

                _status.value = _status.value.copy(
                    isBackingUp = true,
                    uploadedThisRun = 0,
                    totalThisRun = pending.size,
                    currentFileName = "Connecting to Google Drive...",
                    error = null
                )

                var token = fetchAccessToken(account)
                val rootFolderId = try {
                    driveClient.ensureFolder(token, DriveBackupPolicy.ROOT_FOLDER_NAME)
                } catch (e: GoogleDriveApiException) {
                    if (e.httpCode == 401) {
                        GoogleAuthUtil.clearToken(appContext, token)
                        token = fetchAccessToken(account)
                        driveClient.ensureFolder(token, DriveBackupPolicy.ROOT_FOLDER_NAME)
                    } else throw e
                }
                settingsRepo.setDriveRootFolderId(rootFolderId)

                val subfolderCache = HashMap<String, String>()
                var uploadedCount = 0

                for (item in pending) {
                    val file = File(item.path)
                    if (!file.exists() || !file.isFile || file.length() <= 0L) continue

                    val subfolderName = DriveBackupPolicy.subfolderForItem(item)
                    val targetFolderId = subfolderCache.getOrPut(subfolderName) {
                        driveClient.ensureFolder(token, subfolderName, rootFolderId)
                    }

                    val driveName = DriveBackupPolicy.sanitizeDriveFileName(item.displayName)
                    _status.value = _status.value.copy(
                        isBackingUp = true,
                        uploadedThisRun = uploadedCount,
                        totalThisRun = pending.size,
                        currentFileName = driveName
                    )

                    val driveFileId = driveClient.uploadFile(
                        accessToken = token,
                        file = file,
                        driveName = driveName,
                        mimeType = item.mimeType,
                        parentFolderId = targetFolderId,
                        localPath = item.path,
                        dateModifiedMs = item.dateModifiedMs
                    )

                    backupDao.upsert(
                        DriveBackupEntity(
                            localPath = item.path,
                            driveFileId = driveFileId,
                            driveName = driveName,
                            folderLabel = subfolderName,
                            sizeBytes = item.sizeBytes,
                            dateModifiedMs = item.dateModifiedMs,
                            backedUpAtMs = System.currentTimeMillis()
                        )
                    )
                    uploadedCount++
                }

                val now = System.currentTimeMillis()
                settingsRepo.recordDriveBackupCompleted(now)
                _status.value = _status.value.copy(
                    isBackingUp = false,
                    uploadedThisRun = uploadedCount,
                    totalThisRun = pending.size,
                    currentFileName = "",
                    lastBackupTimeMs = now,
                    error = null
                )
                Result.success(uploadedCount)
            } catch (t: Throwable) {
                _status.value = _status.value.copy(
                    isBackingUp = false,
                    currentFileName = "",
                    error = t.message ?: "Google Drive backup failed"
                )
                Result.failure(t)
            } finally {
                backupMutex.unlock()
            }
        }

    suspend fun loadRemoteFiles(): Result<List<DriveRemoteFile>> = withContext(Dispatchers.IO) {
        val account = getAuthorizedAccount()
            ?: return@withContext Result.failure(IllegalStateException("Google Drive not connected"))
        _status.value = _status.value.copy(isLoadingRemote = true, error = null)
        try {
            val token = fetchAccessToken(account)
            val rootFolderId = driveClient.ensureFolder(token, DriveBackupPolicy.ROOT_FOLDER_NAME)
            val allRemote = ArrayList<DriveRemoteFile>()
            listOf(
                DriveBackupPolicy.SUBFOLDER_TRASHED,
                DriveBackupPolicy.SUBFOLDER_HIDDEN,
                DriveBackupPolicy.SUBFOLDER_GALLERY
            ).forEach { label ->
                val subId = driveClient.ensureFolder(token, label, rootFolderId)
                allRemote.addAll(driveClient.listFilesInSubfolder(token, subId, label))
            }
            _status.value = _status.value.copy(
                isLoadingRemote = false,
                remoteFiles = allRemote,
                error = null
            )
            Result.success(allRemote)
        } catch (t: Throwable) {
            _status.value = _status.value.copy(
                isLoadingRemote = false,
                error = t.message ?: "Failed to load Drive backups"
            )
            Result.failure(t)
        }
    }

    suspend fun restoreFromDrive(remote: DriveRemoteFile): Result<String> =
        withContext(Dispatchers.IO) {
            val account = getAuthorizedAccount()
                ?: return@withContext Result.failure(IllegalStateException("Google Drive not connected"))
            try {
                val token = fetchAccessToken(account)
                val dcim = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM)
                val restoreDir = File(dcim, "VaultLens Drive/${remote.folderLabel}").apply { mkdirs() }
                val targetFile = uniqueTargetFile(restoreDir, remote.name)
                driveClient.downloadFile(token, remote.id, targetFile)
                MediaScannerConnection.scanFile(appContext, arrayOf(targetFile.absolutePath), null, null)
                Result.success("Restored to DCIM/VaultLens Drive/${remote.folderLabel}/${targetFile.name}")
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    private fun uniqueTargetFile(dir: File, desiredName: String): File {
        var candidate = File(dir, desiredName)
        if (!candidate.exists()) return candidate
        val dotIdx = desiredName.lastIndexOf('.')
        val base = if (dotIdx > 0) desiredName.substring(0, dotIdx) else desiredName
        val ext = if (dotIdx > 0) desiredName.substring(dotIdx) else ""
        var i = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_drive_$i$ext")
            i++
        }
        return candidate
    }

    companion object {
        @Volatile
        private var INSTANCE: GoogleDriveSyncManager? = null

        fun getInstance(context: Context): GoogleDriveSyncManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: GoogleDriveSyncManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
