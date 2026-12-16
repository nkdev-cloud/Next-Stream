package com.nova.studyplayer

import android.net.Uri
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object YtUtils {
    private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")
    private val LIST_ID = Regex("^[A-Za-z0-9_-]{10,}$")
    private val URL_IN_TEXT = Regex("https?://\\S+")

    /** Finds the first http(s) link inside shared text. */
    fun extractUrl(text: String): String? = URL_IN_TEXT.find(text)?.value

    private fun hostOf(u: Uri): String? =
        u.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.")?.removePrefix("music.")

    fun videoId(url: String): String? {
        val u = try { Uri.parse(url.trim()) } catch (e: Exception) { return null }
        val host = hostOf(u) ?: return null
        val id: String? = when (host) {
            "youtu.be" -> u.pathSegments.firstOrNull()
            "youtube.com", "youtube-nocookie.com" -> {
                if (u.path == "/watch") {
                    u.getQueryParameter("v")
                } else {
                    val seg = u.pathSegments
                    if (seg.size >= 2 && seg[0] in setOf("live", "embed", "shorts", "v")) seg[1] else null
                }
            }
            else -> null
        }
        return id?.takeIf { VIDEO_ID.matches(it) }
    }

    /** Returns the playlist id of a link, ignoring auto-generated mixes (RD...) and private lists. */
    fun listId(url: String, allowMix: Boolean = false): String? {
        val u = try { Uri.parse(url.trim()) } catch (e: Exception) { return null }
        val host = hostOf(u) ?: return null
        if (host != "youtube.com" && host != "youtu.be") return null
        val list = u.getQueryParameter("list") ?: return null
        if (list == "WL" || list == "LL") return null
        if (!allowMix && list.startsWith("RD")) return null
        return list.takeIf { LIST_ID.matches(it) }
    }

    /** A bare id pasted without any link: 11 chars = video, PL/OL/UU/FL... = playlist. */
    fun bareId(text: String): Pair<String?, String?> {
        val t = text.trim()
        if (VIDEO_ID.matches(t) && !t.startsWith("PL")) return Pair(t, null)
        if (LIST_ID.matches(t) && Regex("^(PL|OL|UU|FL|RD)").containsMatchIn(t)) return Pair(null, t)
        return Pair(null, null)
    }

    /** Blocking. Call from a background thread. Uses YouTube's public oEmbed endpoint (no API key). */
    fun fetchTitle(pageUrl: String): String? {
        return try {
            val api = "https://www.youtube.com/oembed?format=json&url=" +
                URLEncoder.encode(pageUrl, "UTF-8")
            val c = URL(api).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.setRequestProperty("User-Agent", "Mozilla/5.0")
            if (c.responseCode != 200) {
                null
            } else {
                val body = c.inputStream.bufferedReader().use { it.readText() }
                JSONObject(body).optString("title").ifBlank { null }
            }
        } catch (e: Exception) {
            null
        }
    }
}
