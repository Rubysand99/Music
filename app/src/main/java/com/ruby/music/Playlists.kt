package com.ruby.music

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Playlist(val name: String, val songs: List<Long>)

/** Playlist lưu trong bộ nhớ riêng của app. */
class Playlists(context: Context) {
    private val prefs = context.getSharedPreferences("playlists", Context.MODE_PRIVATE)

    var all: List<Playlist> = read()
        private set

    fun find(name: String?) = all.firstOrNull { it.name == name }

    /** Trả về false nếu tên trống hoặc đã có. */
    fun create(name: String): Boolean {
        if (name.isBlank() || find(name) != null) return false
        write(all + Playlist(name, emptyList()))
        return true
    }

    fun rename(old: String, new: String): Boolean {
        if (new.isBlank() || find(new) != null) return false
        write(all.map { if (it.name == old) it.copy(name = new) else it })
        return true
    }

    fun delete(name: String) = write(all.filterNot { it.name == name })

    fun add(name: String, id: Long) =
        write(all.map { if (it.name == name) it.copy(songs = Logic.add(it.songs, id)) else it })

    fun remove(name: String, id: Long) =
        write(all.map { if (it.name == name) it.copy(songs = it.songs - id) else it })

    private fun write(list: List<Playlist>) {
        all = list
        val json = JSONArray()
        list.forEach { json.put(JSONObject().put("name", it.name).put("songs", JSONArray(it.songs))) }
        prefs.edit().putString("list", json.toString()).apply()
    }

    private fun read(): List<Playlist> = runCatching {
        val json = JSONArray(prefs.getString("list", "[]"))
        List(json.length()) { i ->
            val item = json.getJSONObject(i)
            val songs = item.getJSONArray("songs")
            Playlist(item.getString("name"), List(songs.length()) { songs.getLong(it) })
        }
    }.getOrDefault(emptyList())
}
