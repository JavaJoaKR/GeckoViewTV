package kr.javajoa.geckoviewtv

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import androidx.core.content.FileProvider
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

internal class BrowserDownloads(
    private val activity: Activity,
    private val onStatus: (String) -> Unit,
) {
    data class Request(val filename: String, val response: WebResponse)

    private val directory = File(activity.filesDir, "web-downloads")
    private val executor = Executors.newSingleThreadExecutor()
    var busy = false
        private set

    fun request(response: WebResponse): Request? {
        if (response.body == null) return null
        val mime = response.header("Content-Type")?.substringBefore(';')?.trim()
        val guessed = URLUtil.guessFileName(response.uri, response.header("Content-Disposition"), mime)
        val name = guessed.replace(FILE_UNSAFE, "_").trim(' ', '.').ifBlank { "download" }
        val extension = name.substringAfterLast('.', "").takeIf { it.length in 1..15 }
        val filename = if (name.toByteArray(Charsets.UTF_8).size <= 220) name else {
            val suffix = extension?.let { ".$it" }.orEmpty()
            val base = if (suffix.isEmpty()) name else name.removeSuffix(suffix)
            base.take(60).trimEnd() + suffix
        }
        return Request(filename, response)
    }

    fun discard(request: Request) {
        runCatching { request.response.body?.close() }
    }

    fun save(request: Request) {
        if (busy) {
            discard(request)
            onStatus("다운로드 중인 파일이 있어요.")
            return
        }
        busy = true
        onStatus("다운로드를 시작했어요.")
        executor.execute {
            val id = UUID.randomUUID().toString()
            val staging = File(directory, ".$id")
            val target = File(directory, id)
            val result = runCatching {
                check(staging.mkdirs())
                val size = request.response.header("Content-Length")?.toLongOrNull()
                require(size == null || size <= MAX_FILE_BYTES)
                request.response.setReadTimeoutMillis(25_000L)
                requireNotNull(request.response.body).use { input ->
                    File(staging, request.filename).outputStream().buffered().use { output ->
                        val buffer = ByteArray(32 * 1024)
                        var written = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count == -1) break
                            written += count
                            require(written <= MAX_FILE_BYTES)
                            output.write(buffer, 0, count)
                        }
                    }
                }
                check(staging.renameTo(target))
            }
            discard(request)
            if (result.isFailure) staging.deleteRecursively()
            activity.runOnUiThread {
                busy = false
                if (!activity.isDestroyed && !activity.isFinishing) {
                    onStatus(if (result.isSuccess) "다운로드 완료 · ${request.filename}" else
                        "파일을 저장하지 못했어요. 연결, 파일 크기 또는 저장 공간을 확인하세요.")
                }
            }
        }
    }

    fun files(): List<File> = directory.listFiles().orEmpty().asSequence()
        .filter { it.isDirectory && !it.name.startsWith('.') }
        .sortedByDescending { it.lastModified() }
        .mapNotNull { it.listFiles()?.singleOrNull()?.takeIf(File::isFile) }
        .toList()

    fun size(file: File): String = Formatter.formatFileSize(activity, file.length())

    fun isApk(file: File): Boolean = file.extension.equals("apk", ignoreCase = true)

    fun open(file: File) {
        if (!file.isFile) {
            onStatus("파일이 없어요.")
            return
        }
        try {
            if (isApk(file) && !activity.packageManager.canRequestPackageInstalls()) {
                activity.startActivity(Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", activity.packageName, null),
                ))
                onStatus("설치 권한을 허용한 후 다운로드에서 파일을 다시 선택하세요.")
                return
            }
            val mime = if (isApk(file)) "application/vnd.android.package-archive" else
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase(Locale.ROOT)) ?: "*/*"
            val uri = FileProvider.getUriForFile(activity, activity.packageName + ".updates", file)
            activity.startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: RuntimeException) {
            onStatus("이 파일을 열 수 있는 앱이 없거나 시스템에서 열기를 허용하지 않아요.")
        }
    }

    fun delete(file: File) {
        if (!file.delete()) {
            onStatus("파일을 삭제하지 못했어요.")
            return
        }
        file.parentFile?.delete()
        onStatus("파일을 삭제했어요.")
    }

    fun close() = executor.shutdown()

    private fun WebResponse.header(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    private companion object {
        const val MAX_FILE_BYTES = 512L * 1024 * 1024
        val FILE_UNSAFE = Regex("[\\\\/\\p{C}\\p{Zl}\\p{Zp}]")
    }
}
