package com.mundymorning.touchrecipe.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

sealed interface FetchOutcome {
    data class Page(val body: String, val finalUrl: String) : FetchOutcome
    data class Blocked(val status: Int, val message: String) : FetchOutcome
    /** [wrongAddress]: nothing is wrong with the phone or the website, there just is no such page. */
    data class Failure(val message: String, val offline: Boolean = false, val wrongAddress: Boolean = false) : FetchOutcome
}

interface PageFetcher {
    suspend fun fetchPage(url: String): FetchOutcome
    suspend fun fetchBytes(url: String, maxBytes: Int = 8 * 1024 * 1024): ByteArray?
    /** A picture belonging to [page]. Many picture hosts only answer when told which page is asking, the way a browser does. */
    suspend fun fetchImage(url: String, page: String?): ByteArray? = fetchBytes(url)
}

/** What a person reads when a web address leads nowhere. The iPhone app says the same (www/js/data/importer.js). */
internal object WebWords {
    const val NO_PAGE = "This website has no page at that address. A letter may be missing, or the page was taken down."
    const val NO_SITE = "There is no website at that address. Look for a typing mistake."
    const val OFFLINE = "This phone has no internet connection right now. Your own recipes work without one."
    const val TROUBLE = "This website has trouble right now. Try again in a little while."
    const val SLOW = "The website took too long to answer. Try again in a moment."
    const val DECLINED = "This website didn’t let the app read the page by itself."
    fun forStatus(code: Int): FetchOutcome = when {
        code == 404 || code == 410 -> FetchOutcome.Failure(NO_PAGE, wrongAddress = true)
        // websites turn away what is not a browser with all kinds of answers (400, 402, 403, 406, 429, 503 ...); a real browser is what shows whether the page is there
        code in 400..499 || code == 503 -> FetchOutcome.Blocked(code, DECLINED)
        code >= 500 -> FetchOutcome.Failure(TROUBLE)
        else -> FetchOutcome.Failure("The website answered with an error ($code).")
    }
}

/** Plain user-directed HTTP GET. Does not log in, solve challenges or evade blocks: a blocked page is reported as blocked. [online]: whether the phone itself has a connection. */
class HttpPageFetcher(private val online: () -> Boolean = { true }) : PageFetcher {
    private val ua = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36 TouchRecipe/1.0"

    private fun open(url: String, accept: String, referer: String? = null): HttpURLConnection {
        var current = url
        repeat(6) {
            val u = URL(current)
            require(u.protocol == "https" || u.protocol == "http") { "Only web links can be imported." }
            val c = (if (u.protocol == "http") URL(current.replaceFirst("http://", "https://")) else u).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 12_000; c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", ua)
            c.setRequestProperty("Accept", accept)
            if (referer != null) c.setRequestProperty("Referer", referer)
            c.setRequestProperty("Accept-Language", java.util.Locale.getDefault().toLanguageTag() + ",en;q=0.8")
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: return c
                current = URL(c.url, loc).toString(); c.disconnect()
            } else return c
        }
        throw java.io.IOException("Too many redirects")
    }

    override suspend fun fetchPage(url: String): FetchOutcome = withContext(Dispatchers.IO) {
        try {
            val c = open(url, "text/html,application/xhtml+xml;q=0.9,*/*;q=0.5")
            val code = c.responseCode
            val final = c.url.toString()
            if (code !in 200..299) return@withContext WebWords.forStatus(code)
            val type = c.contentType.orEmpty().lowercase()
            if (type.isNotEmpty() && !type.contains("html") && !type.contains("xml") && !type.contains("text")) return@withContext FetchOutcome.Failure("That link is not a web page.")
            val charset = Regex("""charset=([\w-]+)""").find(type)?.groupValues?.get(1) ?: "UTF-8"
            val out = ByteArrayOutputStream()
            c.inputStream.use { ins ->
                val buf = ByteArray(16 * 1024); var total = 0
                while (true) { val n = ins.read(buf); if (n < 0) break; total += n; if (total > 6 * 1024 * 1024) break; out.write(buf, 0, n) }
            }
            FetchOutcome.Page(String(out.toByteArray(), runCatching { charset(charset) }.getOrDefault(Charsets.UTF_8)), final)
        } catch (e: java.net.UnknownHostException) { if (online()) FetchOutcome.Failure(WebWords.NO_SITE, wrongAddress = true) else FetchOutcome.Failure(WebWords.OFFLINE, offline = true)
        } catch (e: java.net.SocketTimeoutException) { if (online()) FetchOutcome.Failure(WebWords.SLOW) else FetchOutcome.Failure(WebWords.OFFLINE, offline = true)
        } catch (e: javax.net.ssl.SSLException) { FetchOutcome.Failure("A secure connection to the site could not be made.")
        } catch (e: java.io.IOException) { if (online()) FetchOutcome.Failure("The page could not be loaded. Try again in a moment.") else FetchOutcome.Failure(WebWords.OFFLINE, offline = true)
        } catch (e: IllegalArgumentException) { FetchOutcome.Failure(e.message ?: "That doesn’t look like a web link.")
        } catch (e: Exception) { FetchOutcome.Failure("The page could not be loaded.") }
    }

    override suspend fun fetchImage(url: String, page: String?): ByteArray? = fetch(url, 12 * 1024 * 1024, page)
    override suspend fun fetchBytes(url: String, maxBytes: Int): ByteArray? = fetch(url, maxBytes, null)

    private suspend fun fetch(url: String, maxBytes: Int, referer: String?): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val c = open(url, "image/avif,image/webp,image/png,image/jpeg,image/*;q=0.8", referer)
            if (c.responseCode !in 200..299) return@withContext null
            val out = ByteArrayOutputStream()
            c.inputStream.use { ins ->
                val buf = ByteArray(16 * 1024); var total = 0
                while (true) { val n = ins.read(buf); if (n < 0) break; total += n; if (total > maxBytes) return@withContext null; out.write(buf, 0, n) }
            }
            out.toByteArray()
        } catch (e: Exception) { null }
    }
}
