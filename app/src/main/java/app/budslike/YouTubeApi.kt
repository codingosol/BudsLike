package app.budslike

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Duration

class ApiException(val code: Int, message: String) : IOException(message)

/** Minimal YouTube Data API v3 client for the calls this app needs. */
class YouTubeApi(private val accessToken: String) {

    data class Playlist(val id: String, val title: String)

    data class Video(val id: String, val title: String, val channel: String, val durationMs: Long = 0)

    fun myPlaylists(): List<Playlist> {
        val json = get("playlists", mapOf("part" to "snippet", "mine" to "true", "maxResults" to "50"))
        return json.items().map { Playlist(it.getString("id"), it.getJSONObject("snippet").getString("title")) }
    }

    fun searchVideoIds(query: String, max: Int): List<String> {
        val json = get(
            "search",
            mapOf("part" to "id", "type" to "video", "q" to query, "maxResults" to max.toString()),
        )
        return json.items().mapNotNull { it.optJSONObject("id")?.optString("videoId")?.ifEmpty { null } }
    }

    /** Title, channel and duration for the given video IDs. */
    fun videos(ids: List<String>): List<Video> {
        if (ids.isEmpty()) return emptyList()
        val json = get("videos", mapOf("part" to "snippet,contentDetails", "id" to ids.joinToString(",")))
        return json.items().map {
            val snippet = it.getJSONObject("snippet")
            val duration = it.getJSONObject("contentDetails").optString("duration")
            Video(
                id = it.getString("id"),
                title = snippet.optString("title"),
                channel = snippet.optString("channelTitle"),
                durationMs = runCatching { Duration.parse(duration).toMillis() }.getOrDefault(0),
            )
        }
    }

    fun playlistContains(playlistId: String, videoId: String): Boolean = try {
        get(
            "playlistItems",
            mapOf("part" to "id", "playlistId" to playlistId, "videoId" to videoId, "maxResults" to "1"),
        ).items().isNotEmpty()
    } catch (e: ApiException) {
        if (e.code == 404) false else throw e
    }

    fun addToPlaylist(playlistId: String, videoId: String) {
        val body = JSONObject().put(
            "snippet",
            JSONObject()
                .put("playlistId", playlistId)
                .put("resourceId", JSONObject().put("kind", "youtube#video").put("videoId", videoId)),
        )
        request("POST", "playlistItems", mapOf("part" to "snippet"), body)
    }

    private fun get(path: String, params: Map<String, String>) = request("GET", path, params, null)

    private fun request(method: String, path: String, params: Map<String, String>, body: JSONObject?): JSONObject {
        val query = params.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
        val connection = URL("$BASE_URL/$path?$query").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Authorization", "Bearer $accessToken")
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw ApiException(code, errorMessage(text) ?: "HTTP $code")
            return JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    private fun errorMessage(text: String): String? = runCatching {
        val error = JSONObject(text).getJSONObject("error")
        val reason = error.optJSONArray("errors")?.optJSONObject(0)?.optString("reason").orEmpty()
        "${error.optInt("code")} $reason: ${error.optString("message")}"
    }.getOrNull()

    private fun JSONObject.items(): List<JSONObject> {
        val array = optJSONArray("items") ?: return emptyList()
        return (0 until array.length()).map { array.getJSONObject(it) }
    }

    private companion object {
        const val BASE_URL = "https://www.googleapis.com/youtube/v3"
    }
}
