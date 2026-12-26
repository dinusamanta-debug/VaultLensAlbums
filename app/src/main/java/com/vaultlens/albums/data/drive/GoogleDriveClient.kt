package com.vaultlens.albums.data.drive

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

class GoogleDriveApiException(
    val httpCode: Int,
    override val message: String
) : IOException(message)

/**
 * Minimal, dependency-free Google Drive REST API v3 client using the least-privilege
 * `drive.file` scope. Supports multipart uploads for small files and streaming resumable
 * uploads for large videos so memory usage stays flat.
 */
class GoogleDriveClient {

    companion object {
        private const val FILES_API = "https://www.googleapis.com/drive/v3/files"
        private const val UPLOAD_API = "https://www.googleapis.com/upload/drive/v3/files"
        private const val FOLDER_MIME = "application/vnd.google-apps.folder"
        private const val MULTIPART_THRESHOLD_BYTES = 5L * 1024L * 1024L // 5 MB
        private const val STREAM_BUFFER_BYTES = 64 * 1024
        private const val CONNECT_TIMEOUT_MS = 20_000
        private const val READ_TIMEOUT_MS = 60_000
    }

    fun ensureFolder(accessToken: String, name: String, parentId: String? = null): String {
        val existingId = findFolderId(accessToken, name, parentId)
        if (existingId != null) return existingId

        val meta = JSONObject().apply {
            put("name", name)
            put("mimeType", FOLDER_MIME)
            if (!parentId.isNullOrBlank()) {
                put("parents", JSONArray().put(parentId))
            }
        }
        val conn = openJsonConnection(FILES_API, "POST", accessToken)
        try {
            val bytes = meta.toString().toByteArray(Charsets.UTF_8)
            conn.outputStream.use { it.write(bytes) }
            val body = readResponseOrThrow(conn)
            return JSONObject(body).getString("id")
        } finally {
            conn.disconnect()
        }
    }

    private fun findFolderId(accessToken: String, name: String, parentId: String?): String? {
        val escapedName = DriveBackupPolicy.escapeDriveQueryLiteral(name)
        val parentClause = if (!parentId.isNullOrBlank()) {
            " and '${DriveBackupPolicy.escapeDriveQueryLiteral(parentId)}' in parents"
        } else {
            " and 'root' in parents"
        }
        val q = "name = '$escapedName' and mimeType = '$FOLDER_MIME' and trashed = false$parentClause"
        val url = "$FILES_API?q=${urlEncode(q)}&fields=files(id,name)&pageSize=10"
        val conn = openConnection(url, "GET", accessToken)
        try {
            val body = readResponseOrThrow(conn)
            val files = JSONObject(body).optJSONArray("files") ?: return null
            return if (files.length() > 0) files.getJSONObject(0).getString("id") else null
        } finally {
            conn.disconnect()
        }
    }

    fun uploadFile(
        accessToken: String,
        file: File,
        driveName: String,
        mimeType: String,
        parentFolderId: String,
        localPath: String,
        dateModifiedMs: Long
    ): String {
        val size = file.length()
        return if (size <= MULTIPART_THRESHOLD_BYTES) {
            uploadMultipart(accessToken, file, driveName, mimeType, parentFolderId, localPath, dateModifiedMs)
        } else {
            uploadResumable(accessToken, file, driveName, mimeType, parentFolderId, localPath, dateModifiedMs)
        }
    }

    private fun uploadMultipart(
        accessToken: String,
        file: File,
        driveName: String,
        mimeType: String,
        parentFolderId: String,
        localPath: String,
        dateModifiedMs: Long
    ): String {
        val boundary = "vaultlens_${UUID.randomUUID()}"
        val metadata = JSONObject().apply {
            put("name", driveName)
            put("parents", JSONArray().put(parentFolderId))
            put(
                "appProperties",
                JSONObject().apply {
                    put("vaultlens_size", file.length().toString())
                    put("vaultlens_mtime", dateModifiedMs.toString())
                    put("vaultlens_name", localPath.substringAfterLast('/'))
                }
            )
        }

        val url = "$UPLOAD_API?uploadType=multipart&fields=id,name,size"
        val conn = openConnection(url, "POST", accessToken).apply {
            doOutput = true
            setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            setChunkedStreamingMode(STREAM_BUFFER_BYTES)
        }
        try {
            BufferedOutputStream(conn.outputStream, STREAM_BUFFER_BYTES).use { out ->
                val preamble = (
                    "--$boundary\r\n" +
                        "Content-Type: application/json; charset=UTF-8\r\n\r\n" +
                        metadata.toString() + "\r\n" +
                        "--$boundary\r\n" +
                        "Content-Type: $mimeType\r\n\r\n"
                    ).toByteArray(Charsets.UTF_8)
                out.write(preamble)

                BufferedInputStream(FileInputStream(file), STREAM_BUFFER_BYTES).use { input ->
                    val buf = ByteArray(STREAM_BUFFER_BYTES)
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        out.write(buf, 0, read)
                    }
                }

                out.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
                out.flush()
            }
            val body = readResponseOrThrow(conn)
            return JSONObject(body).getString("id")
        } finally {
            conn.disconnect()
        }
    }

    private fun uploadResumable(
        accessToken: String,
        file: File,
        driveName: String,
        mimeType: String,
        parentFolderId: String,
        localPath: String,
        dateModifiedMs: Long
    ): String {
        val totalBytes = file.length()
        val metadata = JSONObject().apply {
            put("name", driveName)
            put("parents", JSONArray().put(parentFolderId))
            put(
                "appProperties",
                JSONObject().apply {
                    put("vaultlens_size", totalBytes.toString())
                    put("vaultlens_mtime", dateModifiedMs.toString())
                    put("vaultlens_name", localPath.substringAfterLast('/'))
                }
            )
        }

        // Step 1: Start resumable session
        val initUrl = "$UPLOAD_API?uploadType=resumable&fields=id,name,size"
        val initConn = openJsonConnection(initUrl, "POST", accessToken).apply {
            setRequestProperty("X-Upload-Content-Type", mimeType)
            setRequestProperty("X-Upload-Content-Length", totalBytes.toString())
        }
        val sessionUrl: String
        try {
            initConn.outputStream.use { it.write(metadata.toString().toByteArray(Charsets.UTF_8)) }
            val code = initConn.responseCode
            if (code !in 200..299) {
                val err = initConn.errorStream?.bufferedReader()?.readText().orEmpty()
                throw GoogleDriveApiException(code, "Drive upload init failed ($code): $err")
            }
            sessionUrl = initConn.getHeaderField("Location")
                ?: throw GoogleDriveApiException(500, "Missing resumable upload Location header")
        } finally {
            initConn.disconnect()
        }

        // Step 2: Stream file body directly to session URL
        val putConn = (URL(sessionUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = 180_000
            doOutput = true
            setRequestProperty("Content-Type", mimeType)
            setFixedLengthStreamingMode(totalBytes)
        }
        try {
            BufferedOutputStream(putConn.outputStream, STREAM_BUFFER_BYTES).use { out ->
                BufferedInputStream(FileInputStream(file), STREAM_BUFFER_BYTES).use { input ->
                    val buf = ByteArray(STREAM_BUFFER_BYTES)
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        out.write(buf, 0, read)
                    }
                }
                out.flush()
            }
            val body = readResponseOrThrow(putConn)
            return JSONObject(body).getString("id")
        } finally {
            putConn.disconnect()
        }
    }

    fun listFilesInSubfolder(
        accessToken: String,
        folderId: String,
        folderLabel: String
    ): List<DriveRemoteFile> {
        val result = ArrayList<DriveRemoteFile>()
        var pageToken: String? = null
        val q = "'${DriveBackupPolicy.escapeDriveQueryLiteral(folderId)}' in parents and mimeType != '$FOLDER_MIME' and trashed = false"
        do {
            val tokenParam = if (!pageToken.isNullOrBlank()) "&pageToken=${urlEncode(pageToken)}" else ""
            val url = "$FILES_API?q=${urlEncode(q)}&fields=nextPageToken,files(id,name,mimeType,size,modifiedTime)&orderBy=modifiedTime%20desc&pageSize=100$tokenParam"
            val conn = openConnection(url, "GET", accessToken)
            try {
                val body = readResponseOrThrow(conn)
                val json = JSONObject(body)
                val files = json.optJSONArray("files") ?: JSONArray()
                for (i in 0 until files.length()) {
                    val obj = files.getJSONObject(i)
                    result.add(
                        DriveRemoteFile(
                            id = obj.getString("id"),
                            name = obj.optString("name", "media"),
                            mimeType = obj.optString("mimeType", "application/octet-stream"),
                            sizeBytes = obj.optString("size", "0").toLongOrNull() ?: 0L,
                            modifiedTime = obj.optString("modifiedTime", ""),
                            folderLabel = folderLabel
                        )
                    )
                }
                pageToken = json.optString("nextPageToken", "").takeIf { it.isNotBlank() }
            } finally {
                conn.disconnect()
            }
        } while (pageToken != null && result.size < 500)
        return result
    }

    fun downloadFile(accessToken: String, fileId: String, targetFile: File) {
        val url = "$FILES_API/${urlEncode(fileId)}?alt=media"
        val conn = openConnection(url, "GET", accessToken)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                throw GoogleDriveApiException(code, "Drive download failed ($code): $err")
            }
            targetFile.parentFile?.mkdirs()
            BufferedInputStream(conn.inputStream, STREAM_BUFFER_BYTES).use { input ->
                BufferedOutputStream(FileOutputStream(targetFile), STREAM_BUFFER_BYTES).use { output ->
                    val buf = ByteArray(STREAM_BUFFER_BYTES)
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        output.write(buf, 0, read)
                    }
                    output.flush()
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun openJsonConnection(url: String, method: String, accessToken: String): HttpURLConnection {
        return openConnection(url, method, accessToken).apply {
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
    }

    private fun openConnection(url: String, method: String, accessToken: String): HttpURLConnection {
        return (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Authorization", "Bearer $accessToken")
        }
    }

    private fun readResponseOrThrow(conn: HttpURLConnection): String {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            throw GoogleDriveApiException(code, "Google Drive API error ($code): ${text.take(260)}")
        }
        return text
    }

    private fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
