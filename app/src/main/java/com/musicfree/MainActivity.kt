package com.musicfree

import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.annotation.StringRes
import java.text.Collator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.delay

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String?, // null = file has no album tag
    val durationMs: Long,
    val dateAdded: Long = 0, // seconds since 1970, when the file landed on the phone
) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
}

// ---------- Sorting ----------

enum class SortBy(@StringRes val label: Int, val defaultDescending: Boolean) {
    CUSTOM(R.string.sort_custom, false), // playlist order (only inside playlists)
    RECENT(R.string.sort_recent, true),  // newest downloads first
    TITLE(R.string.sort_title, false),   // A → Z
    ARTIST(R.string.sort_artist, false),
    DURATION(R.string.sort_duration, false),
}

/** Accent- and case-insensitive text order: "Álvaro" sorts with the A's. */
private fun textOrder() = Collator.getInstance().apply { strength = Collator.PRIMARY }

fun List<Song>.sortSongs(sort: SortBy, descending: Boolean): List<Song> {
    val text = textOrder()
    val order: Comparator<Song> = when (sort) {
        SortBy.CUSTOM -> return if (descending) reversed() else this
        SortBy.RECENT -> compareBy { it.dateAdded }
        SortBy.TITLE -> compareBy(text) { it.title }
        SortBy.ARTIST -> compareBy<Song, String>(text) { it.artist }.thenBy(text) { it.title }
        SortBy.DURATION -> compareBy { it.durationMs }
    }
    return sortedWith(if (descending) order.reversed() else order)
}

/**
 * Groups already-sorted songs (Artists / Albums tabs).
 * By date or duration, groups keep the order of their first song (newest artist first);
 * otherwise groups go alphabetically, following the same direction.
 */
fun List<Song>.groupSorted(sort: SortBy, descending: Boolean, key: (Song) -> String): Map<String, List<Song>> {
    val groups = groupBy(key) // keeps first-appearance order
    if (sort == SortBy.RECENT || sort == SortBy.DURATION) return groups
    val text = textOrder()
    val keys = groups.keys.sortedWith(if (descending) text.reversed() else text)
    return keys.associateWith { groups.getValue(it) }
}

class MainActivity : ComponentActivity() {
    private var controller by mutableStateOf<MediaController?>(null)
    private lateinit var controllerFuture: ListenableFuture<MediaController>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Green,
                    background = Background,
                    surface = Background,
                )
            ) {
                Surface(Modifier.fillMaxSize(), color = Background) { App(controller) }
            }
        }
    }

    // Connect to the background service while the screen is visible.
    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture.addListener(
            { controller = controllerFuture.get() },
            ContextCompat.getMainExecutor(this),
        )
    }

    override fun onStop() {
        controller = null
        MediaController.releaseFuture(controllerFuture)
        super.onStop()
    }
}

// ---------- Reading songs from the phone ----------

fun loadSongs(context: Context): List<Song> {
    val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val projection = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.AudioColumns.DURATION,
        MediaStore.Audio.Media.DISPLAY_NAME,
        MediaStore.Audio.Media.DATA, // file path; its folder name is what Android invents as album
        MediaStore.Audio.Media.DATE_ADDED,
    )
    val songs = mutableListOf<Song>()
    context.contentResolver.query(
        collection, projection,
        "${MediaStore.Audio.Media.IS_MUSIC} != 0", null,
        "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE",
    )?.use { c ->
        val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
        val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
        val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
        val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
        val durCol = c.getColumnIndexOrThrow(MediaStore.Audio.AudioColumns.DURATION)
        val fileCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
        val pathCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
        val addedCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
        val unknown = context.getString(R.string.unknown)
        while (c.moveToNext()) {
            val id = c.getLong(idCol)
            val (title, tagArtist) = cleanTitle(c.getString(titleCol), c.getString(artistCol))
            // No artist in the tags? The file name often has it: "Beret - Vuelve (LETRA).mp3"
            val artist = tagArtist ?: cleanTitle(c.getString(fileCol)?.substringBeforeLast('.'), null).second
            songs += Song(
                id = id,
                title = title.ifEmpty { context.getString(R.string.untitled) },
                artist = artist ?: unknown,
                album = c.getString(albumCol)?.takeUnless {
                    // Without an album tag Android uses the folder name ("Music", "Download"…)
                    it.isBlank() || it == "<unknown>" || it == c.getString(pathCol)?.substringBeforeLast('/')?.substringAfterLast('/')
                },
                durationMs = c.getLong(durCol),
                dateAdded = c.getLong(addedCol),
            )
        }
    }
    return songs
}

// Bracket groups that are download noise: "(Video Oficial)", "[LETRA]", "[ListenVid.com]", "[hAYUQ1ltJj0]" (YouTube id)…
private val noise = Regex(
    """\s*(\[[A-Za-z0-9_-]{11}]|[\[(][^\])]*(oficial|official|letra|lyrics|audio|video|listenvid|\bhd\b)[^\])]*[\])])""",
    RegexOption.IGNORE_CASE,
)

/**
 * Tidies titles from badly tagged downloads without touching the files.
 * MediaStore already falls back to the file name when the file has no title tag.
 * ponytail: heuristic; Mp3tag fixes the files themselves if something still looks off.
 */
fun cleanTitle(rawTitle: String?, rawArtist: String?): Pair<String, String?> {
    var title = (rawTitle ?: "")
        .replace(noise, "")                 // before '_' → ' ', YouTube ids can contain '_'
        .replace(Regex("""\s*\(\d\)$"""), "") // "(1)" duplicate-download suffix
        .replace('_', ' ')
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace(Regex("""\s+"""), " ")
        .trim(' ', '-')
    var artist = rawArtist?.trim()?.takeUnless { it.isEmpty() || it == "<unknown>" }
    if (artist == null && " - " in title) {           // "Charlie Zaa - Flor Sin Retono"
        artist = title.substringBefore(" - ").trim()
        title = title.substringAfter(" - ").trim()
    } else if (artist != null && title.length > artist.length && title.startsWith(artist, ignoreCase = true)) {
        title = title.substring(artist.length).trim(' ', '-')  // "Rio Roma Nuestra Noche" by Rio Roma
    }
    return title to artist
}

fun Song.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(id.toString())
    .setUri(uri)
    .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
    .setMediaMetadata(
        MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album).build()
    )
    .build()

// ---------- Player actions ----------

fun MediaController.playQueue(queue: List<Song>, index: Int) {
    setMediaItems(queue.map { it.toMediaItem() }, index, 0)
    prepare()
    play()
}

// ponytail: with shuffle on, ExoPlayer may place the inserted song elsewhere in the shuffled order.
fun MediaController.playNext(song: Song) {
    if (mediaItemCount == 0) playQueue(listOf(song), 0)
    else addMediaItem(currentMediaItemIndex + 1, song.toMediaItem())
}

fun MediaController.addToQueue(song: Song) {
    if (mediaItemCount == 0) playQueue(listOf(song), 0) else addMediaItem(song.toMediaItem())
}

/** Drops a deleted song from the queue (if it was playing, the next one starts). */
fun MediaController.removeSong(id: Long) {
    for (i in mediaItemCount - 1 downTo 0) if (getMediaItemAt(i).mediaId == id.toString()) removeMediaItem(i)
}

fun MediaController.togglePlay() {
    if (isPlaying) return pause()
    if (playbackState == Player.STATE_IDLE) prepare()
    if (playbackState == Player.STATE_ENDED) seekToDefaultPosition(0)
    play()
}

// Same cycle as Spotify: off → all → one → off
fun MediaController.cycleRepeat() {
    repeatMode = when (repeatMode) {
        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
        else -> Player.REPEAT_MODE_OFF
    }
}

fun formatTime(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

// ---------- Player state for the UI ----------

class PlayerUi {
    var isPlaying by mutableStateOf(false)
    var item by mutableStateOf<MediaItem?>(null)
    var shuffle by mutableStateOf(false)
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF)
    var position by mutableLongStateOf(0L)
    var duration by mutableLongStateOf(0L)
    var volume by mutableIntStateOf(0)
    var maxVolume by mutableIntStateOf(15)

    val progress get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val songId get() = item?.mediaId?.toLongOrNull()
}

@Composable
fun rememberPlayerUi(c: MediaController?): PlayerUi {
    val ui = remember { PlayerUi() }
    DisposableEffect(c) {
        if (c == null) return@DisposableEffect onDispose {}
        fun sync() {
            ui.isPlaying = c.isPlaying
            ui.item = c.currentMediaItem
            ui.shuffle = c.shuffleModeEnabled
            ui.repeat = c.repeatMode
            ui.volume = c.deviceVolume
            ui.maxVolume = c.deviceInfo.maxVolume.coerceAtLeast(1)
        }
        sync()
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = sync()
        }
        c.addListener(listener)
        onDispose { c.removeListener(listener) }
    }
    // ponytail: poll position every 500 ms; plenty for a progress bar.
    LaunchedEffect(c) {
        while (c != null) {
            ui.position = c.currentPosition
            ui.duration = c.duration.coerceAtLeast(0)
            ui.isPlaying = c.isPlaying // also refresh here: once on first play the listener update didn't show
            delay(500)
        }
    }
    return ui
}
