package com.nova.studyplayer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Video(
    val id: String,
    var title: String,
    var watched: Boolean = false,
    var position: Int = 0
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("watched", watched)
        .put("position", position)

    companion object {
        fun fromJson(o: JSONObject) = Video(
            id = o.getString("id"),
            title = o.optString("title", "Untitled video"),
            watched = o.optBoolean("watched", false),
            position = o.optInt("position", 0)
        )
    }
}

class Playlist(
    val id: String = UUID.randomUUID().toString(),
    var name: String,
    var ytListId: String? = null,
    val videos: MutableList<Video> = mutableListOf()
) {
    fun toJson(): JSONObject {
        val arr = JSONArray()
        videos.forEach { arr.put(it.toJson()) }
        return JSONObject()
            .put("id", id)
            .put("name", name)
            .put("ytListId", ytListId ?: JSONObject.NULL)
            .put("videos", arr)
    }

    companion object {
        fun fromJson(o: JSONObject): Playlist {
            val list = mutableListOf<Video>()
            val arr = o.optJSONArray("videos") ?: JSONArray()
            for (i in 0 until arr.length()) {
                try {
                    list.add(Video.fromJson(arr.getJSONObject(i)))
                } catch (e: Exception) {
                    // skip a broken entry
                }
            }
            return Playlist(
                id = o.optString("id", UUID.randomUUID().toString()),
                name = o.optString("name", "Playlist"),
                ytListId = if (o.isNull("ytListId")) null else o.optString("ytListId"),
                videos = list
            )
        }
    }
}

/** Keeps everything in SharedPreferences as one JSON blob. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("nova_study", Context.MODE_PRIVATE)

    val playlists = mutableListOf<Playlist>()
    var currentPlaylistId: String? = null
    var currentVideoId: String? = null
    var shuffle = false
    var repeat = 0          // 0 = off, 1 = repeat playlist, 2 = repeat one
    var speed = 1f

    init {
        load()
    }

    private fun load() {
        try {
            val raw = prefs.getString("data", null)
            if (raw != null) {
                val o = JSONObject(raw)
                val arr = o.optJSONArray("playlists") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    playlists.add(Playlist.fromJson(arr.getJSONObject(i)))
                }
                currentPlaylistId = if (o.isNull("currentPlaylistId")) null else o.optString("currentPlaylistId")
                currentVideoId = if (o.isNull("currentVideoId")) null else o.optString("currentVideoId")
                shuffle = o.optBoolean("shuffle", false)
                repeat = o.optInt("repeat", 0)
                speed = o.optDouble("speed", 1.0).toFloat()
            }
        } catch (e: Exception) {
            playlists.clear()
        }
        if (playlists.isEmpty()) {
            playlists.add(Playlist(name = "My Classes"))
        }
        if (playlists.none { it.id == currentPlaylistId }) {
            currentPlaylistId = playlists.first().id
        }
    }

    fun save() {
        val arr = JSONArray()
        playlists.forEach { arr.put(it.toJson()) }
        val o = JSONObject()
            .put("playlists", arr)
            .put("currentPlaylistId", currentPlaylistId ?: JSONObject.NULL)
            .put("currentVideoId", currentVideoId ?: JSONObject.NULL)
            .put("shuffle", shuffle)
            .put("repeat", repeat)
            .put("speed", speed.toDouble())
        prefs.edit().putString("data", o.toString()).apply()
    }
}
