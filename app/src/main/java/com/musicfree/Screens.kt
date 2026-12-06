package com.musicfree

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.widget.Toast
import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

val Green = Color(0xFF1DB954)
val Background = Color(0xFF121212)
private val CardBg = Color(0xFF242424)
private val Subtle = Color(0xFFB3B3B3)

private val audioPermission =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
    else Manifest.permission.READ_EXTERNAL_STORAGE

// ---------- Root ----------

@Composable
fun App(controller: MediaController?) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = it[audioPermission] == true
    }
    val askPermission = {
        launcher.launch(
            when {
                Build.VERSION.SDK_INT >= 33 -> arrayOf(audioPermission, Manifest.permission.POST_NOTIFICATIONS)
                Build.VERSION.SDK_INT < 29 -> arrayOf(audioPermission, Manifest.permission.WRITE_EXTERNAL_STORAGE) // to delete songs
                else -> arrayOf(audioPermission)
            }
        )
    }
    LaunchedEffect(Unit) { if (!granted) askPermission() }

    if (!granted) return PermissionScreen(askPermission)

    var songs by remember { mutableStateOf<List<Song>?>(null) }
    LaunchedEffect(Unit) { songs = withContext(Dispatchers.IO) { loadSongs(context) } }
    val ui = rememberPlayerUi(controller)
    val store = remember { MusicStore(context.applicationContext) }
    var nowPlayingOpen by rememberSaveable { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Library(songs, controller, ui.item?.mediaId, store, Modifier.weight(1f)) { gone ->
                songs = songs?.filter { it.id != gone.id }
                controller?.removeSong(gone.id)
            }
            if (controller != null && ui.item != null) MiniPlayer(controller, ui, store) { nowPlayingOpen = true }
        }
        if (controller != null) {
            AnimatedVisibility(
                visible = nowPlayingOpen && ui.item != null,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                NowPlaying(controller, ui, store) { nowPlayingOpen = false }
            }
        }
    }
    // Declared after Library so it takes priority over the playlist back button.
    BackHandler(nowPlayingOpen) { nowPlayingOpen = false }
}

@Composable
fun PermissionScreen(onAsk: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.LibraryMusic, null, Modifier.size(72.dp), tint = Green)
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.perm_title), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.perm_body), color = Subtle)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onAsk, colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Color.Black)) {
            Text(stringResource(R.string.perm_button), fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.perm_hint), color = Subtle, fontSize = 12.sp)
    }
}

// ---------- Library ----------

private const val LIKED = 0L // id used to open "Liked Songs"; real playlists use timestamps

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Library(
    songs: List<Song>?, controller: MediaController?, playingId: String?, store: MusicStore, modifier: Modifier,
    onSongDeleted: (Song) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var openList by rememberSaveable { mutableStateOf<Long?>(null) } // playlist opened from the Playlists tab
    var creating by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var addingSong by remember { mutableStateOf<Long?>(null) }
    var confirmSongDelete by remember { mutableStateOf<Song?>(null) } // only before Android 11, which has its own dialog
    val deleteSong = rememberSongDeleter(onSongDeleted)
    BackHandler(openList != null) { openList = null }
    // Inside a playlist the sort starts as the playlist's own order; reset when another one opens.
    var listSort by rememberSaveable { mutableStateOf(SortBy.CUSTOM) }
    var listDesc by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openList) { listSort = SortBy.CUSTOM; listDesc = false }

    val unknown = stringResource(R.string.unknown)
    val byId = remember(songs) { songs.orEmpty().associateBy { it.id } }
    val playlist = store.playlists.find { it.id == openList }
    val listIds: List<Long>? = when {
        openList == LIKED -> store.favorites
        playlist != null -> playlist.songIds
        else -> null
    }
    val showingOverview = tab == 3 && listIds == null
    val sort = if (listIds != null) listSort else store.sort
    val descending = if (listIds != null) listDesc else store.descending
    val customOrder = sort == SortBy.CUSTOM && !descending // moving songs only makes sense here

    val groups = remember(songs, query, tab, unknown, listIds, sort, descending) {
        val q = query.trim()
        val source = listIds?.mapNotNull { byId[it] } ?: songs.orEmpty() // ids of deleted files are skipped
        val filtered = source.filter { s ->
            q.isEmpty() || listOfNotNull(s.title, s.artist, s.album).any { it.contains(q, ignoreCase = true) }
        }
        val sorted = filtered.sortSongs(sort, descending)
        when {
            listIds != null || tab == 0 -> mapOf("" to sorted)
            tab == 1 -> sorted.groupSorted(sort, descending) { it.artist }
            tab == 2 -> sorted.groupSorted(sort, descending) { it.album ?: unknown }
            else -> emptyMap() // playlists overview
        }
    }
    // The queue is whatever is visible right now, in the same order.
    val queue = remember(groups) { groups.values.flatten() }

    val title = when {
        openList == LIKED -> stringResource(R.string.liked_songs)
        playlist != null -> playlist.name
        else -> stringResource(R.string.library_title)
    }
    val subtitle = when {
        songs == null -> stringResource(R.string.loading)
        showingOverview -> pluralStringResource(R.plurals.playlist_count, store.playlists.size, store.playlists.size)
        else -> pluralStringResource(R.plurals.song_count, queue.size, queue.size)
    }

    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(start = if (listIds != null) 4.dp else 16.dp, end = 16.dp, top = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (listIds != null) IconButton(onClick = { openList = null }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back))
            }
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = Subtle, fontSize = 13.sp)
            }
            if (playlist != null) Box {
                var headerMenu by remember { mutableStateOf(false) }
                IconButton(onClick = { headerMenu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more), tint = Subtle) }
                DropdownMenu(expanded = headerMenu, onDismissRequest = { headerMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.rename_playlist)) },
                        leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                        onClick = { headerMenu = false; renaming = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.delete_playlist)) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                        onClick = { headerMenu = false; confirmDelete = true },
                    )
                }
            }
            if (controller != null && queue.isNotEmpty()) {
                // Big green "shuffle play" button, like Spotify
                IconButton(
                    onClick = {
                        controller.shuffleModeEnabled = true
                        controller.playQueue(queue, queue.indices.random())
                    },
                    modifier = Modifier.size(52.dp).background(Green, CircleShape),
                ) {
                    Icon(Icons.Rounded.Shuffle, stringResource(R.string.shuffle_play), tint = Color.Black)
                }
            }
        }

        if (!showingOverview) TextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, stringResource(R.string.clear)) }
            },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = CardBg,
                unfocusedContainerColor = CardBg,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                cursorColor = Green,
            ),
        )

        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(R.string.tab_songs, R.string.tab_artists, R.string.tab_albums, R.string.tab_playlists).forEachIndexed { i, label ->
                val selected = tab == i
                Text(
                    stringResource(label),
                    Modifier.clip(CircleShape)
                        .background(if (selected) Green else CardBg)
                        .clickable { tab = i; openList = null }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    color = if (selected) Color.Black else Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        if (!showingOverview) SortBar(sort, descending, showCustom = listIds != null) { by, desc ->
            if (listIds != null) { listSort = by; listDesc = desc } else store.setSort(by, desc)
        }
        if (songs?.isEmpty() == true) {
            Text(stringResource(R.string.no_music), Modifier.padding(16.dp), color = Subtle)
        }
        LazyColumn(Modifier.fillMaxSize()) {
            if (showingOverview) {
                item(key = "new") {
                    CollectionRow(stringResource(R.string.new_playlist), null, { creating = true }) {
                        Box(Modifier.fillMaxSize().background(CardBg), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Add, null, Modifier.size(28.dp))
                        }
                    }
                }
                item(key = "liked") {
                    CollectionRow(
                        stringResource(R.string.liked_songs),
                        pluralStringResource(R.plurals.song_count, store.favorites.size, store.favorites.size),
                        { openList = LIKED },
                    ) {
                        Box(
                            Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF4A1FB8), Color(0xFF8FAFD8)))),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Favorite, null, Modifier.size(24.dp)) }
                    }
                }
                items(store.playlists, key = { it.id }) { p ->
                    CollectionRow(p.name, pluralStringResource(R.plurals.song_count, p.songIds.size, p.songIds.size), { openList = p.id }) {
                        Artwork(p.songIds.firstOrNull(), Modifier.fillMaxSize())
                    }
                }
            }
            if (listIds?.isEmpty() == true) item {
                Text(stringResource(R.string.empty_playlist), Modifier.padding(16.dp), color = Subtle)
            }
            groups.forEach { (header, list) ->
                if (header.isNotEmpty()) stickyHeader(key = header) {
                    Text(
                        header,
                        Modifier.fillMaxWidth().background(Background).padding(horizontal = 16.dp, vertical = 10.dp),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                items(list, key = { header to it.id }) { song ->
                    val fav = store.isFavorite(song.id)
                    val actions = mutableListOf(
                        SongAction(
                            stringResource(if (fav) R.string.remove_from_liked else R.string.add_to_liked),
                            if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        ) { store.toggleFavorite(song.id) },
                        SongAction(stringResource(R.string.add_to_playlist), Icons.AutoMirrored.Rounded.PlaylistAdd) { addingSong = song.id },
                    )
                    if (controller != null) {
                        val nextMsg = stringResource(R.string.queued_next)
                        val queuedMsg = stringResource(R.string.queued)
                        actions += SongAction(stringResource(R.string.play_next), Icons.Rounded.QueuePlayNext) {
                            controller.playNext(song)
                            Toast.makeText(context, nextMsg, Toast.LENGTH_SHORT).show()
                        }
                        actions += SongAction(stringResource(R.string.add_to_queue), Icons.Rounded.AddToQueue) {
                            controller.addToQueue(song)
                            Toast.makeText(context, queuedMsg, Toast.LENGTH_SHORT).show()
                        }
                    }
                    if (playlist != null) {
                        val i = playlist.songIds.indexOf(song.id)
                        actions += SongAction(stringResource(R.string.move_up), Icons.Rounded.ArrowUpward, enabled = customOrder && i > 0) {
                            store.moveInPlaylist(playlist.id, song.id, -1)
                        }
                        actions += SongAction(stringResource(R.string.move_down), Icons.Rounded.ArrowDownward, enabled = customOrder && i < playlist.songIds.lastIndex) {
                            store.moveInPlaylist(playlist.id, song.id, +1)
                        }
                        actions += SongAction(stringResource(R.string.remove_from_playlist), Icons.Rounded.RemoveCircleOutline) {
                            store.removeFromPlaylist(playlist.id, song.id)
                        }
                    }
                    actions += SongAction(stringResource(R.string.delete_from_phone), Icons.Rounded.DeleteOutline) {
                        if (Build.VERSION.SDK_INT >= 30) deleteSong(song) else confirmSongDelete = song
                    }
                    SongRow(
                        song,
                        playing = song.id.toString() == playingId,
                        isFavorite = fav,
                        onClick = { controller?.playQueue(queue, queue.indexOf(song)) },
                        actions = actions,
                        modifier = Modifier.animateItem(), // smooth slide when moving songs up/down
                    )
                }
            }
        }
    }

    if (creating) NewPlaylistDialog({ creating = false }) { name ->
        openList = store.createPlaylist(name).id
        creating = false
    }
    if (confirmDelete && playlist != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.delete_playlist)) },
        text = { Text(stringResource(R.string.delete_playlist_confirm, playlist.name)) },
        confirmButton = {
            TextButton(onClick = { store.deletePlaylist(playlist.id); openList = null; confirmDelete = false }) {
                Text(stringResource(R.string.delete), color = Color(0xFFFF6B6B))
            }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (renaming && playlist != null) PlaylistNameDialog(
        stringResource(R.string.rename_playlist), stringResource(R.string.save), playlist.name, { renaming = false },
    ) { name ->
        store.renamePlaylist(playlist.id, name)
        renaming = false
    }
    addingSong?.let { AddToPlaylistDialog(store, it) { addingSong = null } }
    confirmSongDelete?.let { s ->
        AlertDialog(
            onDismissRequest = { confirmSongDelete = null },
            title = { Text(stringResource(R.string.delete_from_phone)) },
            text = { Text(stringResource(R.string.delete_song_confirm, s.title)) },
            confirmButton = {
                TextButton(onClick = { deleteSong(s); confirmSongDelete = null }) {
                    Text(stringResource(R.string.delete), color = Color(0xFFFF6B6B))
                }
            },
            dismissButton = { TextButton(onClick = { confirmSongDelete = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/**
 * Deletes the song's file from the phone. Android 11+ shows its own "Allow musicFree to delete...?" dialog;
 * Android 10 asks for access the first time; older versions delete directly (the app's dialog confirms first).
 */
@Composable
fun rememberSongDeleter(onDeleted: (Song) -> Unit): (Song) -> Unit {
    val context = LocalContext.current
    val failed = stringResource(R.string.delete_failed)
    val done = stringResource(R.string.song_deleted)
    var pending by remember { mutableStateOf<Song?>(null) }
    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    fun finished(s: Song) { onDeleted(s); toast(done) }
    fun deleteNow(s: Song): Boolean = context.contentResolver.delete(s.uri, null, null) > 0
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val s = pending ?: return@rememberLauncherForActivityResult
        pending = null
        if (r.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult // user said no
        // Android 11+ already deleted it; Android 10 only granted access, so delete now.
        if (Build.VERSION.SDK_INT >= 30 || runCatching { deleteNow(s) }.getOrDefault(false)) finished(s) else toast(failed)
    }
    return { s ->
        pending = s
        if (Build.VERSION.SDK_INT >= 30) {
            val request = MediaStore.createDeleteRequest(context.contentResolver, listOf(s.uri))
            launcher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        } else try {
            if (deleteNow(s)) finished(s) else toast(failed)
        } catch (e: SecurityException) {
            if (Build.VERSION.SDK_INT == 29 && e is RecoverableSecurityException)
                launcher.launch(IntentSenderRequest.Builder(e.userAction.actionIntent.intentSender).build())
            // ponytail: Android 8-9 users who granted access before this version lack write access; reinstalling fixes it.
            else toast(failed)
        }
    }
}

/** "⇅ Recently added  ↓" — tap the name to pick a sort, tap the arrow to flip the direction. */
@Composable
fun SortBar(sort: SortBy, descending: Boolean, showCustom: Boolean, onChange: (SortBy, Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val arrow = if (descending) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward
    Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
            TextButton(onClick = { open = true }) {
                Icon(Icons.AutoMirrored.Rounded.Sort, null, Modifier.size(18.dp), tint = Subtle)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(sort.label), color = Color.White, fontSize = 13.sp)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                SortBy.entries.filter { showCustom || it != SortBy.CUSTOM }.forEach { s ->
                    val selected = s == sort
                    DropdownMenuItem(
                        text = { Text(stringResource(s.label), color = if (selected) Green else Color.Unspecified) },
                        trailingIcon = { if (selected) Icon(arrow, null, tint = Green) },
                        // picking the current sort again flips it
                        onClick = { open = false; onChange(s, if (selected) !descending else s.defaultDescending) },
                    )
                }
            }
        }
        IconButton(onClick = { onChange(sort, !descending) }) {
            Icon(arrow, stringResource(R.string.sort_direction), Modifier.size(18.dp), tint = Green)
        }
    }
}

@Composable
fun CollectionRow(title: String, subtitle: String?, onClick: () -> Unit, cover: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(4.dp))) { cover() }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, color = Subtle, fontSize = 13.sp)
        }
    }
}

/** One entry of a song's ⋮ menu. */
class SongAction(val label: String, val icon: ImageVector, val enabled: Boolean = true, val onClick: () -> Unit)

@Composable
fun SongRow(
    song: Song,
    playing: Boolean,
    isFavorite: Boolean,
    onClick: () -> Unit,
    actions: List<SongAction>,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(song.id, Modifier.size(52.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.title,
                color = if (playing) Green else Color.White,
                fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(song.artist, song.album).joinToString(" • "),
                color = Subtle, fontSize = 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (isFavorite) {
            Icon(Icons.Rounded.Favorite, null, Modifier.size(16.dp), tint = Green)
            Spacer(Modifier.width(8.dp))
        }
        if (playing) Icon(Icons.Rounded.GraphicEq, stringResource(R.string.now_playing), Modifier.size(20.dp), tint = Green)
        else Text(formatTime(song.durationMs), color = Subtle, fontSize = 12.sp)
        Box {
            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more), tint = Subtle) }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                actions.forEach { a ->
                    DropdownMenuItem(
                        text = { Text(a.label) },
                        leadingIcon = { Icon(a.icon, null) },
                        enabled = a.enabled,
                        onClick = { menuOpen = false; a.onClick() },
                    )
                }
            }
        }
    }
}

@Composable
fun HeartButton(liked: Boolean, size: Dp = 24.dp, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            stringResource(if (liked) R.string.remove_from_liked else R.string.add_to_liked),
            Modifier.size(size),
            tint = if (liked) Green else Color.White,
        )
    }
}

// ---------- Mini player (bottom bar) ----------

@Composable
fun MiniPlayer(c: MediaController, ui: PlayerUi, store: MusicStore, onOpen: () -> Unit) {
    val item = ui.item ?: return
    Column(
        Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF2E2E2E))
            .clickable(onClick = onOpen),
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(ui.songId, Modifier.size(44.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    item.mediaMetadata.title?.toString().orEmpty(),
                    fontWeight = FontWeight.Bold, fontSize = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    item.mediaMetadata.artist?.toString().orEmpty(),
                    color = Subtle, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            ui.songId?.let { id -> HeartButton(store.isFavorite(id)) { store.toggleFavorite(id) } }
            IconButton(onClick = { c.togglePlay() }) {
                Icon(
                    if (ui.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    stringResource(if (ui.isPlaying) R.string.pause else R.string.play),
                    Modifier.size(32.dp),
                )
            }
        }
        Box(Modifier.padding(horizontal = 8.dp).fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = 0.2f))) {
            Box(Modifier.fillMaxWidth(ui.progress).fillMaxHeight().background(Color.White))
        }
    }
}

// ---------- Now playing (full screen) ----------

@Composable
fun NowPlaying(c: MediaController, ui: PlayerUi, store: MusicStore, onClose: () -> Unit) {
    val item = ui.item ?: return
    var seeking by remember { mutableStateOf<Float?>(null) }
    var adding by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF1E5A3A), Background, Background)))
            // swallow taps so they don't reach the list underneath
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
            .safeDrawingPadding()
            .padding(horizontal = 24.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.close), Modifier.size(32.dp)) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.playing_from), color = Subtle, fontSize = 11.sp, letterSpacing = 1.sp)
                Text(
                    item.mediaMetadata.albumTitle?.toString() ?: stringResource(R.string.library_title),
                    fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(48.dp))
        }

        Spacer(Modifier.weight(1f))
        Artwork(ui.songId, Modifier.fillMaxWidth().aspectRatio(1f), corner = 8.dp)
        Spacer(Modifier.weight(1f))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    item.mediaMetadata.title?.toString().orEmpty(),
                    fontSize = 24.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    item.mediaMetadata.artist?.toString().orEmpty(),
                    color = Subtle, fontSize = 16.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            ui.songId?.let { id ->
                IconButton(onClick = { adding = true }) {
                    Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, stringResource(R.string.add_to_playlist), Modifier.size(28.dp))
                }
                HeartButton(store.isFavorite(id), size = 28.dp) { store.toggleFavorite(id) }
            }
        }
        Spacer(Modifier.height(12.dp))

        ThinSlider(
            value = seeking ?: ui.position.toFloat(),
            onValueChange = { seeking = it },
            onValueChangeFinished = {
                seeking?.let { c.seekTo(it.toLong()); ui.position = it.toLong() }
                seeking = null
            },
            valueRange = 0f..ui.duration.coerceAtLeast(1).toFloat(),
        )
        Row(Modifier.fillMaxWidth()) {
            Text(formatTime(seeking?.toLong() ?: ui.position), color = Subtle, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(formatTime(ui.duration), color = Subtle, fontSize = 12.sp)
        }
        Spacer(Modifier.height(8.dp))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToggleIcon(Icons.Rounded.Shuffle, stringResource(R.string.shuffle), ui.shuffle) { c.shuffleModeEnabled = !c.shuffleModeEnabled }
            IconButton(onClick = { c.seekToPrevious() }, Modifier.size(56.dp)) {
                Icon(Icons.Rounded.SkipPrevious, stringResource(R.string.previous), Modifier.size(40.dp))
            }
            Box(
                Modifier.size(68.dp).clip(CircleShape).background(Color.White).clickable { c.togglePlay() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (ui.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    stringResource(if (ui.isPlaying) R.string.pause else R.string.play),
                    Modifier.size(40.dp),
                    tint = Color.Black,
                )
            }
            IconButton(onClick = { c.seekToNext() }, Modifier.size(56.dp)) {
                Icon(Icons.Rounded.SkipNext, stringResource(R.string.next), Modifier.size(40.dp))
            }
            ToggleIcon(
                if (ui.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                stringResource(R.string.repeat),
                ui.repeat != Player.REPEAT_MODE_OFF,
            ) { c.cycleRepeat() }
        }
        Spacer(Modifier.height(16.dp))

        // Volume: controls the phone's media volume, stays in sync with the hardware buttons.
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { c.decreaseDeviceVolume(0) }) {
                Icon(
                    if (ui.volume == 0) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeDown,
                    stringResource(R.string.volume_down),
                    tint = Subtle,
                )
            }
            ThinSlider(
                value = ui.volume.toFloat(),
                onValueChange = { c.setDeviceVolume(it.roundToInt(), 0) },
                valueRange = 0f..ui.maxVolume.toFloat(),
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { c.increaseDeviceVolume(0) }) {
                Icon(Icons.AutoMirrored.Rounded.VolumeUp, stringResource(R.string.volume_up), tint = Subtle)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
    if (adding) ui.songId?.let { AddToPlaylistDialog(store, it) { adding = false } }
}

@Composable
fun ToggleIcon(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, label, tint = if (active) Green else Color.White)
            Box(
                Modifier.padding(top = 2.dp).size(4.dp)
                    .background(if (active) Green else Color.Transparent, CircleShape)
            )
        }
    }
}

/** Thin white slider like Spotify's. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThinSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val colors = SliderDefaults.colors(
        thumbColor = Color.White,
        activeTrackColor = Color.White,
        inactiveTrackColor = Color.White.copy(alpha = 0.25f),
    )
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        valueRange = valueRange,
        onValueChangeFinished = onValueChangeFinished,
        colors = colors,
        thumb = { Box(Modifier.size(14.dp).background(Color.White, CircleShape)) },
        track = {
            SliderDefaults.Track(
                sliderState = it,
                modifier = Modifier.height(4.dp),
                colors = colors,
                drawStopIndicator = null,
                thumbTrackGapSize = 0.dp,
            )
        },
    )
}

// ---------- Album art ----------

// ponytail: in-memory cache only (~32 MB); add disk cache if libraries get huge.
private val artCache = object : LruCache<Long, ImageBitmap>(32 * 1024 * 1024) {
    override fun sizeOf(key: Long, value: ImageBitmap) = value.asAndroidBitmap().byteCount
}
private val noArt = HashSet<Long>()

/** Reads the cover embedded in the audio file, downscaled to ~400 px. */
private fun readCover(context: Context, uri: Uri): ImageBitmap? = runCatching {
    // MediaMetadataRetriever instead of loadThumbnail: the latter failed on some real MP3s.
    val bytes = MediaMetadataRetriever().run {
        try { setDataSource(context, uri); embeddedPicture } finally { release() }
    } ?: return null
    // Some badly tagged MP3s put stray bytes before the JPEG; skip to its start marker (FF D8).
    val start = (0 until minOf(16, bytes.size - 1))
        .firstOrNull { bytes[it] == 0xFF.toByte() && bytes[it + 1] == 0xD8.toByte() } ?: 0
    val length = bytes.size - start
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, start, length, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= 400) sample *= 2
    BitmapFactory.decodeByteArray(bytes, start, length, BitmapFactory.Options().apply { inSampleSize = sample })
        ?.asImageBitmap()
}.getOrNull()

@Composable
fun Artwork(songId: Long?, modifier: Modifier = Modifier, corner: Dp = 4.dp) {
    val context = LocalContext.current
    val art by produceState<ImageBitmap?>(null, songId) {
        value = songId?.let { artCache.get(it) }
        if (songId == null || value != null || songId in noArt) return@produceState
        val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, songId)
        val bmp = withContext(Dispatchers.IO) { readCover(context, uri) }
        if (bmp != null) artCache.put(songId, bmp) else noArt += songId
        value = bmp
    }
    Box(
        modifier.clip(RoundedCornerShape(corner))
            .background(Brush.linearGradient(listOf(Color(0xFF454545), Color(0xFF282828)))),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = art
        if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Rounded.MusicNote, null, Modifier.fillMaxSize(0.45f), tint = Color(0xFF8A8A8A))
    }
}
