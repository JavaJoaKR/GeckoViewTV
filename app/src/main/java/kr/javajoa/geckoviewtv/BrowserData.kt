package kr.javajoa.geckoviewtv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder

internal data class Page(val url: String, val title: String = url)

internal fun webUrl(value: String): Boolean {
    val uri = runCatching { URI(value) }.getOrNull() ?: return false
    return (uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) &&
        !uri.host.isNullOrBlank() && uri.userInfo == null
}

internal fun addressFor(input: String): String? {
    val value = input.trim()
    if (value.isBlank()) return null
    if (webUrl(value)) return value
    if (!value.any(Char::isWhitespace)) {
        val candidate = "https://" + value
        val host = runCatching { URI(candidate).host }.getOrNull()
        if (host != null && (host.contains('.') || host.startsWith('[') || host == "localhost") &&
            webUrl(candidate)
        ) return candidate
    }
    return "https://duckduckgo.com/?q=" + URLEncoder.encode(value, "UTF-8")
}

internal class BrowserData(context: Context) {
    private val prefs = context.getSharedPreferences("browser", Context.MODE_PRIVATE)
    private fun read(key: String, limit: Int): List<Page> =
        runCatching {
            val array = JSONArray(prefs.getString(key, "[]") ?: "[]")
            (0 until array.length().coerceAtMost(limit)).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val url = item.optString("url")
                if (webUrl(url)) Page(url, item.optString("title", url)) else null
            }
        }.getOrDefault(emptyList())

    private fun json(pages: List<Page>): String = JSONArray().apply {
        pages.forEach { put(JSONObject().put("url", it.url).put("title", it.title)) }
    }.toString()

    var favorites = read("favorites", 80)
        private set

    var history = read("history", 80)
        private set

    fun remember(page: Page) {
        if (history.firstOrNull() == page || !webUrl(page.url)) return
        history = (listOf(page) + history.filterNot { it.url == page.url }).take(80)
        prefs.edit().putString("history", json(history)).apply()
    }

    fun toggle(page: Page) {
        if (!webUrl(page.url)) return
        favorites = if (favorites.any { it.url == page.url }) {
            favorites.filterNot { it.url == page.url }
        } else {
            (listOf(page) + favorites).take(80)
        }
        prefs.edit().putString("favorites", json(favorites)).apply()
    }

    var recentlyClosed = read("closed", 8)
        private set

    fun rememberClosed(page: Page) {
        if (!webUrl(page.url)) return
        recentlyClosed = (listOf(page) + recentlyClosed.filterNot { it.url == page.url }).take(8)
        prefs.edit().putString("closed", json(recentlyClosed)).apply()
    }

    fun forgetClosed(page: Page) {
        recentlyClosed = recentlyClosed.filterNot { it.url == page.url }
        prefs.edit().putString("closed", json(recentlyClosed)).apply()
    }

    fun quickLinks(): List<Page> = (favorites + history).distinctBy { it.url }.take(4)

    fun clearHistory() {
        history = emptyList()
        recentlyClosed = emptyList()
        prefs.edit().remove("history").remove("closed").apply()
    }

    var blockingEnabled: Boolean
        get() = prefs.getBoolean("blocking", true)
        set(value) { prefs.edit().putBoolean("blocking", value).apply() }

    fun restoreTabs(): List<Page> = read("tabs", 8)

    fun storeTabs(active: Page?, tabs: List<Page>) {
        val pages = listOfNotNull(active) + tabs.filterNot { it === active }
        prefs.edit().putString("tabs", json(pages)).apply()
    }
}
