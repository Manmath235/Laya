package com.music.laya.playback

import android.content.Context
import android.content.SharedPreferences
import com.music.laya.data.model.Song
import com.music.laya.ui.isDeviceFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * What was played on this phone, newest first. It is the History page for someone with no Google
 * account (Spotify only): YouTube Music keeps its own history, but only for a signed-in account.
 */
object LocalHistory {
    private const val PREFS = "laya_local_history"
    private const val KEY = "songs"
    private const val MAX = 300

    @Serializable
    private class Entry(
        val id: String,
        val title: String,
        val artist: String,
        val artwork: String? = null,
        val duration: String? = null,
        val album: String? = null,
        val explicit: Boolean? = null,
        val video: Boolean = false,
    )

    private lateinit var prefs: SharedPreferences
    private val json = Json { ignoreUnknownKeys = true }
    private val _songs = MutableStateFlow<List<Song>>(emptyList())
    val songs: StateFlow<List<Song>> = _songs.asStateFlow()

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _songs.value = runCatching {
            json.decodeFromString(ListSerializer(Entry.serializer()), prefs.getString(KEY, null).orEmpty())
        }.getOrNull().orEmpty().map { it.toSong() }
    }

    /** Puts [song] at the top, moving it up if it was already there. */
    fun record(song: Song) {
        if (!::prefs.isInitialized || song.videoId.isBlank() || song.isDeviceFile) return
        if (_songs.value.firstOrNull()?.videoId == song.videoId) return
        save((listOf(song) + _songs.value.filterNot { it.videoId == song.videoId }).take(MAX))
    }

    fun remove(videoIds: Set<String>) {
        if (!::prefs.isInitialized) return
        save(_songs.value.filterNot { it.videoId in videoIds })
    }

    private fun save(list: List<Song>) {
        _songs.value = list
        val encoded = runCatching {
            json.encodeToString(ListSerializer(Entry.serializer()), list.map { it.toEntry() })
        }.getOrNull() ?: return
        prefs.edit().putString(KEY, encoded).apply()
    }

    private fun Song.toEntry() = Entry(videoId, title, artist, thumbnailUrl, durationText, albumName, isExplicit, isVideo)

    private fun Entry.toSong() = Song(
        videoId = id,
        title = title,
        artist = artist,
        thumbnailUrl = artwork,
        durationText = duration,
        albumName = album,
        isExplicit = explicit,
        isVideo = video,
    )
}
