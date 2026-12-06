package kr.javajoa.geckoviewtv

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal object UpdateReleases {
    private const val REPO = "JavaJoaKR/GeckoViewTV"
    private const val MAX_APK_BYTES = 256L * 1024 * 1024
    private val RELEASE_TAG = Regex("build-([1-9][0-9]*)-[0-9a-f]{7}")
    private val HASH = Regex("sha256:([0-9a-f]{64})")
    private val API_HOSTS = setOf("api.github.com")
    private val DOWNLOAD_HOSTS = setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

    data class Asset(val version: Long, val url: String, val size: Long, val hash: String)

    fun latest(abi: String): Asset? {
        val release = connect("https://api.github.com/repos/$REPO/releases/latest", API_HOSTS).let { connection ->
            try {
                connection.inputStream.bufferedReader().use { reader ->
                    val buffer = CharArray(4096)
                    val body = StringBuilder()
                    while (true) {
                        val count = reader.read(buffer)
                        if (count < 0) break
                        require(body.length + count <= 256 * 1024)
                        body.append(buffer, 0, count)
                    }
                    JSONObject(body.toString())
                }
            } finally {
                connection.disconnect()
            }
        }
        if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null
        val tag = release.optString("tag_name")
        val match = RELEASE_TAG.matchEntire(tag) ?: return null
        val target = match.groupValues[1].toLong()
        val name = "GeckoViewTV-$abi.apk"
        val canonical = "https://github.com/$REPO/releases/download/$tag/$name"
        val assets = release.getJSONArray("assets")
        for (i in 0 until assets.length()) {
            val entry = assets.getJSONObject(i)
            if (entry.optString("name") != name || entry.optString("state") != "uploaded") continue
            require(entry.optString("browser_download_url") == canonical)
            val hash = HASH.matchEntire(entry.optString("digest"))?.groupValues?.get(1)
                ?: error("Release digest missing")
            val size = entry.optLong("size")
            require(size in 1..MAX_APK_BYTES)
            return Asset(target, canonical, size, hash)
        }
        error("No release APK for this ABI")
    }

    fun openDownload(asset: Asset): HttpURLConnection = connect(asset.url, DOWNLOAD_HOSTS)

    private fun connect(address: String, hosts: Set<String>): HttpURLConnection {
        var url = URL(address)
        repeat(5) {
            require(url.protocol == "https" && url.host in hosts && url.userInfo == null && url.port in listOf(-1, 443))
            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 25_000
                connection.setRequestProperty("User-Agent", "GeckoViewTV")
                val status = connection.responseCode
                if (status == HttpURLConnection.HTTP_OK) return connection
                require(status in 300..399)
                url = URL(url, connection.getHeaderField("Location") ?: error("Redirect location missing"))
            } catch (error: Exception) {
                connection.disconnect()
                throw error
            }
            connection.disconnect()
        }
        error("Too many redirects")
    }
}
