package kr.javajoa.geckoviewtv

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

internal class BrowserUpdater(private val activity: Activity) {
    private val preferences = activity.getSharedPreferences("updates", Activity.MODE_PRIVATE)
    private val worker = Executors.newSingleThreadExecutor()
    private val readyApk = File(activity.cacheDir, "updates/update.apk")
    private enum class State { IDLE, CHECKING, DOWNLOADING, READY }

    private var state = State.IDLE
    private var waitingForPermission = false

    val label: String
        get() = when (state) {
            State.IDLE -> "업데이트 확인"
            State.CHECKING -> "업데이트 확인 중"
            State.DOWNLOADING -> "업데이트 다운로드 중"
            State.READY -> "업데이트 설치"
        }

    fun click() {
        when (state) {
            State.IDLE -> check(automatic = false)
            State.READY -> install()
            State.CHECKING, State.DOWNLOADING -> Unit
        }
    }

    fun resume() {
        if (!waitingForPermission) return
        waitingForPermission = false
        if (activity.packageManager.canRequestPackageInstalls()) install()
    }

    fun check(automatic: Boolean = true) {
        if (state == State.CHECKING || state == State.DOWNLOADING) return
        state = State.CHECKING
        worker.execute {
            var available = false
            var message: String? = null
            try {
                val installed = installedPackage()
                val current = version(installed)
                val cached = verifiedVersion(readyApk, installed)
                if (cached == null && readyApk.exists()) readyApk.delete()
                available = cached != null
                val age = System.currentTimeMillis() - preferences.getLong("checked", 0)
                if (!automatic || age !in 0 until CHECK_INTERVAL) {
                    val abi = deviceAbi()
                    val asset = UpdateReleases.latest(abi)
                    if (asset != null && asset.version > maxOf(current, cached ?: 0)) {
                        activity.runOnUiThread { state = State.DOWNLOADING }
                        download(asset, installed)
                        available = true
                        message = "다운로드를 완료했어요. 메뉴에서 업데이트 설치를 선택하세요."
                    } else if (!automatic && !available) {
                        message = if (asset == null) "서명된 업데이트가 아직 없어요." else "최신 버전이에요."
                    }
                    preferences.edit().putLong("checked", System.currentTimeMillis()).apply()
                }
            } catch (error: Exception) {
                Log.w("BrowserUpdater", "Update check failed", error)
                if (!automatic) message = "업데이트를 확인하지 못했어요. 연결과 저장 공간을 확인하세요."
            } finally {
                activity.runOnUiThread {
                    state = if (available) State.READY else State.IDLE
                    if (!activity.isDestroyed && !activity.isFinishing) message?.let(::toast)
                }
            }
        }
    }

    private fun download(asset: UpdateReleases.Asset, installed: PackageInfo) {
        val directory = readyApk.parentFile ?: error("Cache directory unavailable")
        check(directory.isDirectory || directory.mkdirs())
        val temporary = File.createTempFile("download-", ".apk", directory)
        try {
            val sha = MessageDigest.getInstance("SHA-256")
            val connection = UpdateReleases.openDownload(asset)
            var total = 0L
            try {
                connection.inputStream.use { input ->
                    temporary.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            check(!Thread.currentThread().isInterrupted)
                            val count = input.read(buffer)
                            if (count == -1) break
                            total += count
                            require(total <= asset.size)
                            sha.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                        }
                    }
                }
            } finally {
                connection.disconnect()
            }
            val hash = sha.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            require(total == asset.size && hash == asset.hash)
            require(verifiedVersion(temporary, installed) == asset.version)
            check(!Thread.currentThread().isInterrupted)
            check(temporary.renameTo(readyApk))
        } finally {
            temporary.delete()
        }
    }

    private fun install() {
        if (!readyApk.isFile) {
            state = State.IDLE
            check(automatic = false)
            return
        }
        try {
            if (!activity.packageManager.canRequestPackageInstalls()) {
                waitingForPermission = true
                activity.startActivity(Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", activity.packageName, null),
                ))
                return
            }
            val uri = FileProvider.getUriForFile(activity, activity.packageName + ".updates", readyApk)
            activity.startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (error: RuntimeException) {
            waitingForPermission = false
            toast("TV의 앱 설치 확인 화면을 열지 못했어요.")
        }
    }

    private fun deviceAbi(): String = Build.SUPPORTED_ABIS.firstOrNull {
        if (Process.is64Bit()) it in listOf("arm64-v8a", "x86_64") else it == "armeabi-v7a"
    } ?: error("Unsupported ABI")

    @Suppress("DEPRECATION")
    private fun installedPackage(): PackageInfo = activity.packageManager.getPackageInfo(activity.packageName, signingFlags)

    @Suppress("DEPRECATION")
    private val signingFlags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun version(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> =
        (if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures)
            ?.map { it.toCharsString() }?.toSet().orEmpty()

    @Suppress("DEPRECATION")
    private fun verifiedVersion(file: File, installed: PackageInfo): Long? {
        if (!file.isFile) return null
        val archive = activity.packageManager.getPackageArchiveInfo(file.absolutePath, signingFlags) ?: return null
        val current = signers(installed)
        return version(archive).takeIf {
            it > version(installed) && archive.packageName == activity.packageName &&
                current.isNotEmpty() && current == signers(archive)
        }
    }

    private fun toast(text: String) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
    fun close() = worker.shutdownNow()

    private companion object {
        const val CHECK_INTERVAL = 6L * 60 * 60 * 1000
    }
}
