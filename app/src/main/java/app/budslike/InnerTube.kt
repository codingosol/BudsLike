package app.budslike

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

class ApiException(val code: Int, message: String) : IOException(message)

/**
 * Client for the internal API the YouTube website itself uses, authenticated with the user's
 * web session cookie. It is undocumented and can change without notice, so parsing looks for
 * known building blocks anywhere in a response instead of relying on exact paths.
 */
class InnerTube(private val session: YouTubeSession.Session) {

    data class Playlist(val id: String, val title: String)

    data class Video(val id: String, val title: String, val channel: String = "", val durationMs: Long = 0)

    /**
     * The user's playlists, as offered by the "Save to playlist" dialog. That dialog is always
     * about some video, so [anyVideoId] can be any public video.
     */
    fun playlists(anyVideoId: String): List<Playlist> {
        val json = post(
            "playlist/get_add_to_playlist",
            JSONObject().put("videoIds", JSONArray().put(anyVideoId)).put("excludeWatchLater", false),
        )
        val playlists = find(json, "playlistAddToOptionRenderer").mapNotNull { (_, option) ->
            val id = option.optString("playlistId").ifEmpty { return@mapNotNull null }
            Playlist(id, text(option.opt("title")))
        }
        if (playlists.isEmpty()) logShape("get_add_to_playlist", json)
        return playlists
    }

    /**
     * Adds the video unless the playlist already has it. Returns false if it was already there.
     *
     * Without a dedupe option YouTube happily adds the same video twice. With
     * DROP_DUPLICATE a repeat still reports success but carries no edit result, which is how the
     * two cases are told apart. (Asking beforehand via "Save to playlist" does not work: right
     * after an add it still answers that no playlist contains the video.)
     */
    fun addToPlaylist(playlistId: String, videoId: String): Boolean {
        val action = JSONObject()
            .put("action", "ACTION_ADD_VIDEO")
            .put("addedVideoId", videoId)
            .put("dedupeOption", "DEDUPE_OPTION_DROP_DUPLICATE")
        val json = post(
            "browse/edit_playlist",
            JSONObject().put("playlistId", playlistId).put("actions", JSONArray().put(action)),
            fieldMask = "status,playlistEditResults",
        )
        val status = json.optString("status")
        if (status != "STATUS_SUCCEEDED") throw ApiException(200, "edit_playlist: $status")
        return json.has("playlistEditResults")
    }

    /**
     * Watch history, most recent first. The full page is several megabytes, so a field mask asks
     * for the video entries only. The mask depends on the page layout; if it stops matching
     * (empty result or rejected), the full response is fetched instead so this keeps working.
     */
    fun history(): List<Video> {
        fun request() = JSONObject().put("browseId", "FEhistory")
        val masked = try {
            videosIn(post("browse", request(), HISTORY_MASK))
        } catch (e: ApiException) {
            if (e.code == 400) emptyList() else throw e
        }
        if (masked.isNotEmpty()) return masked

        val json = post("browse", request())
        val videos = videosIn(json)
        Log.d(TAG, "history: mask gave nothing, full response gave ${videos.size}; first video at ${firstVideoPath(json)}")
        if (videos.isEmpty()) logShape("history", json)
        return videos
    }

    fun search(query: String): List<Video> {
        // The params value is the website's own "videos only" filter.
        val json = post("search", JSONObject().put("query", query).put("params", "EgIQAQ%3D%3D"), SEARCH_MASK)
        return videosIn(json)
    }

    /** Videos in document order, from both the older renderer and the newer view model shape. */
    private fun videosIn(json: JSONObject): List<Video> =
        find(json, "videoRenderer", "lockupViewModel").mapNotNull { (key, node) ->
            if (key == "videoRenderer") {
                val id = node.optString("videoId").ifEmpty { return@mapNotNull null }
                val channel = sequenceOf("ownerText", "longBylineText", "shortBylineText")
                    .map { text(node.opt(it)) }
                    .firstOrNull { it.isNotEmpty() }
                    .orEmpty()
                Video(id, text(node.opt("title")), channel, durationMs(text(node.opt("lengthText"))))
            } else {
                if (node.optString("contentType") != "LOCKUP_CONTENT_TYPE_VIDEO") return@mapNotNull null
                val id = node.optString("contentId").ifEmpty { return@mapNotNull null }
                val title = node.optJSONObject("metadata")
                    ?.optJSONObject("lockupMetadataViewModel")
                    ?.optJSONObject("title")
                    ?.optString("content")
                    .orEmpty()
                Video(id, title)
            }
        }

    /** [fieldMask] limits the response to the named parts, which shrinks it by orders of magnitude. */
    private fun post(endpoint: String, payload: JSONObject, fieldMask: String? = null): JSONObject {
        val locale = Locale.getDefault()
        val client = JSONObject()
            .put("clientName", "WEB")
            .put("clientVersion", session.clientVersion)
            .put("hl", locale.language.ifEmpty { "en" })
            .put("gl", locale.country.ifEmpty { "US" })
        payload.put("context", JSONObject().put("client", client))

        val connection = URL("${YouTubeSession.ORIGIN}/youtubei/v1/$endpoint?prettyPrint=false")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            // Never follow a redirect: it could carry the session cookie to another host.
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Cookie", session.cookie)
            connection.setRequestProperty("Authorization", authorization())
            connection.setRequestProperty("Origin", YouTubeSession.ORIGIN)
            connection.setRequestProperty("X-Origin", YouTubeSession.ORIGIN)
            connection.setRequestProperty("X-Goog-AuthUser", "0")
            connection.setRequestProperty("X-Youtube-Client-Name", "1")
            connection.setRequestProperty("X-Youtube-Client-Version", session.clientVersion)
            connection.setRequestProperty("User-Agent", YouTubeSession.USER_AGENT)
            if (fieldMask != null) connection.setRequestProperty("X-Goog-FieldMask", fieldMask)
            connection.outputStream.use { it.write(payload.toString().toByteArray()) }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            Log.d(TAG, "$endpoint -> HTTP $code, ${text.length} chars")
            if (code !in 200..299) throw ApiException(code, "$endpoint: HTTP $code")
            return JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    /** The website's proof that the caller holds the session cookie: a hash of time, cookie, origin. */
    private fun authorization(): String {
        val sapisid = cookieValue("__Secure-3PAPISID") ?: cookieValue("SAPISID")
            ?: throw ApiException(401, "session cookie has no SAPISID")
        val time = System.currentTimeMillis() / 1000
        val digest = MessageDigest.getInstance("SHA-1").digest("$time $sapisid ${YouTubeSession.ORIGIN}".toByteArray())
        return "SAPISIDHASH ${time}_" + digest.joinToString("") { "%02x".format(it) }
    }

    private fun cookieValue(name: String): String? =
        session.cookie.split(";").map { it.trim() }.firstOrNull { it.startsWith("$name=") }?.substringAfter("=")

    /** Every object stored under one of [keys], anywhere in [node], in document order. */
    private fun find(node: Any?, vararg keys: String): List<Pair<String, JSONObject>> {
        val found = mutableListOf<Pair<String, JSONObject>>()
        fun walk(current: Any?) {
            when (current) {
                is JSONObject -> for (name in current.keys()) {
                    val child = current.opt(name)
                    if (name in keys && child is JSONObject) found += name to child else walk(child)
                }
                is JSONArray -> for (i in 0 until current.length()) walk(current.opt(i))
            }
        }
        walk(node)
        return found
    }

    /** YouTube text nodes are either {"simpleText": ..} or {"runs": [{"text": ..}, ..]}. */
    private fun text(node: Any?): String {
        if (node !is JSONObject) return ""
        node.optString("simpleText").ifEmpty { null }?.let { return it }
        val runs = node.optJSONArray("runs") ?: return ""
        return (0 until runs.length()).joinToString("") { runs.optJSONObject(it)?.optString("text").orEmpty() }
    }

    /** "2:17" or "1:02:03" to milliseconds; 0 if not a duration. */
    private fun durationMs(text: String): Long {
        val parts = text.split(":").map { it.trim().toLongOrNull() ?: return 0 }
        return parts.fold(0L) { total, part -> total * 60 + part } * 1000
    }

    /**
     * Development aid for when a response no longer contains the expected blocks: logs which
     * renderer / view model names it does contain. Names only, never content.
     */
    private fun logShape(label: String, json: JSONObject) {
        val names = linkedSetOf<String>()
        fun walk(current: Any?) {
            when (current) {
                is JSONObject -> for (name in current.keys()) {
                    if (name.endsWith("Renderer") || name.endsWith("ViewModel")) names += name
                    walk(current.opt(name))
                }
                is JSONArray -> for (i in 0 until current.length()) walk(current.opt(i))
            }
        }
        walk(json)
        Log.d(TAG, "$label: nothing parsed. top keys=${json.keys().asSequence().toList()} blocks=${names.take(40)}")
    }

    /** Development aid: where the first video entry sits, e.g. to correct a field mask. */
    private fun firstVideoPath(json: JSONObject): String? {
        fun walk(current: Any?, path: String): String? {
            when (current) {
                is JSONObject -> for (name in current.keys()) {
                    if (name == "videoRenderer" || name == "lockupViewModel") return "$path.$name"
                    walk(current.opt(name), "$path.$name")?.let { return it }
                }
                is JSONArray -> for (i in 0 until current.length()) walk(current.opt(i), path)?.let { return it }
            }
            return null
        }
        return walk(json, "")?.removePrefix(".")
    }

    private companion object {
        const val TAG = "BudsLike"

        private const val SECTION_ITEMS = "sectionListRenderer.contents.itemSectionRenderer.contents"

        /** Video entries of the history page, in both shapes [videosIn] understands. */
        const val HISTORY_MASK =
            "contents.twoColumnBrowseResultsRenderer.tabs.tabRenderer.content.$SECTION_ITEMS" +
                "(videoRenderer(videoId,title)," +
                "lockupViewModel(contentId,contentType,metadata.lockupMetadataViewModel.title.content))"

        const val SEARCH_MASK =
            "contents.twoColumnSearchResultsRenderer.primaryContents.$SECTION_ITEMS" +
                ".videoRenderer(videoId,title,ownerText,lengthText)"
    }
}
