package com.musicfree

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

data class Playlist(val id: Long, val name: String, val songIds: List<Long>)

/**
 * Favorites ("Liked Songs") and playlists, saved as JSON in SharedPreferences.
 * Both are built into Android, so no database library is needed.
 * ponytail: rewrites the whole JSON on every change; fine for hundreds of playlists, use Room if it grows to thousands.
 */
class MusicStore(context: Context) {
    private val prefs = context.getSharedPreferences("music_store", Context.MODE_PRIVATE)

    var favorites by mutableStateOf(emptyList<Long>()) // newest first, like Spotify
        private set
    var playlists by mutableStateOf(emptyList<Playlist>())
        private set

    // Library sort, remembered between sessions. Default: newest downloads first.
    var sort by mutableStateOf(
        runCatching { SortBy.valueOf(prefs.getString("sort", null)!!) }.getOrDefault(SortBy.RECENT)
    )
        private set
    var descending by mutableStateOf(prefs.getBoolean("descending", true))
        private set

    fun setSort(by: SortBy, desc: Boolean) {
        sort = by
        descending = desc
        prefs.edit().putString("sort", by.name).putBoolean("descending", desc).apply()
    }

    init {
        prefs.getString("data", null)?.let { raw ->
            runCatching {
                val json = JSONObject(raw)
                favorites = json.optJSONArray("favorites").toLongs()
                val arr = json.optJSONArray("playlists") ?: JSONArray()
                playlists = (0 until arr.length()).map { i ->
                    val p = arr.getJSONObject(i)
                    Playlist(p.getLong("id"), p.getString("name"), p.optJSONArray("songs").toLongs())
                }
            }.onFailure {
                // Never crash on bad data, but keep a copy instead of silently overwriting it.
                prefs.edit().putString("data_corrupt", raw).apply()
            }
        }
    }

    fun isFavorite(songId: Long) = songId in favorites

    fun toggleFavorite(songId: Long) {
        favorites = if (songId in favorites) favorites - songId else listOf(songId) + favorites
        save()
    }

    fun createPlaylist(name: String): Playlist {
        val p = Playlist(System.currentTimeMillis(), name.trim(), emptyList())
        playlists = playlists + p
        save()
        return p
    }

    fun addToPlaylist(playlistId: Long, songId: Long) =
        update(playlistId) { if (songId in it.songIds) it else it.copy(songIds = it.songIds + songId) }

    fun removeFromPlaylist(playlistId: Long, songId: Long) =
        update(playlistId) { it.copy(songIds = it.songIds - songId) }

    fun renamePlaylist(playlistId: Long, name: String) = update(playlistId) { it.copy(name = name.trim()) }

    /** Moves a song up (by = -1) or down (by = +1) inside the playlist. */
    fun moveInPlaylist(playlistId: Long, songId: Long, by: Int) = update(playlistId) { p ->
        val from = p.songIds.indexOf(songId)
        val to = from + by
        if (from < 0 || to !in p.songIds.indices) p
        else p.copy(songIds = p.songIds.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun deletePlaylist(playlistId: Long) {
        playlists = playlists.filter { it.id != playlistId }
        save()
    }

    private fun update(playlistId: Long, change: (Playlist) -> Playlist) {
        playlists = playlists.map { if (it.id == playlistId) change(it) else it }
        save()
    }

    private fun save() {
        val json = JSONObject()
            .put("favorites", JSONArray(favorites))
            .put("playlists", JSONArray(playlists.map {
                JSONObject().put("id", it.id).put("name", it.name).put("songs", JSONArray(it.songIds))
            }))
        prefs.edit().putString("data", json.toString()).apply()
    }
}

private fun JSONArray?.toLongs(): List<Long> = if (this == null) emptyList() else (0 until length()).map { getLong(it) }

// ---------- Dialogs ----------

@Composable
fun NewPlaylistDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) =
    PlaylistNameDialog(stringResource(R.string.new_playlist), stringResource(R.string.create), "", onDismiss, onCreate)

/** Asks for a playlist name; used to create and to rename. */
@Composable
fun PlaylistNameDialog(title: String, confirmLabel: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    // Current name comes pre-selected, so typing replaces it.
    var name by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() } // open the keyboard right away
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.focusRequester(focus),
                placeholder = { Text(stringResource(R.string.playlist_name)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.text.trim()) }, enabled = name.text.isNotBlank()) {
                Text(confirmLabel)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun AddToPlaylistDialog(store: MusicStore, songId: Long, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var creating by remember { mutableStateOf(store.playlists.isEmpty()) }

    fun addTo(p: Playlist) {
        store.addToPlaylist(p.id, songId)
        Toast.makeText(context, context.getString(R.string.added_to, p.name), Toast.LENGTH_SHORT).show()
        onDismiss()
    }

    if (creating) {
        NewPlaylistDialog(onDismiss) { name -> addTo(store.createPlaylist(name)) }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_to_playlist)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TextButton(onClick = { creating = true }) {
                    Icon(Icons.Rounded.Add, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.new_playlist))
                }
                store.playlists.forEach { p ->
                    val already = songId in p.songIds
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = !already) { addTo(p) }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(p.name, Modifier.weight(1f))
                        if (already) Icon(Icons.Rounded.Check, null, tint = Green)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
