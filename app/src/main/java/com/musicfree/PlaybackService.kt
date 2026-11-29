package com.musicfree

import android.content.Context
import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.provider.MediaStore
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.json.JSONArray
import org.json.JSONObject

/** Keeps the music playing in the background. Media3 handles the notification and lock-screen controls. */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val prefs by lazy { getSharedPreferences("playback", Context.MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true, // pause when another app plays audio (calls, YouTube, etc.)
            )
            .setHandleAudioBecomingNoisy(true) // pause when headphones are unplugged
            .setDeviceVolumeControlEnabled(true) // lets the app change the phone volume
            .build()

        restoreQueue(player)
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(
                        Player.EVENT_TIMELINE_CHANGED,
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_IS_PLAYING_CHANGED,
                        Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                        Player.EVENT_REPEAT_MODE_CHANGED,
                    )
                ) saveQueue(player)
            }
        })

        session = MediaSession.Builder(this, player)
            // Tapping the notification / lock-screen player opens the app (launcher intent resumes the existing task).
            .setSessionActivity(
                PendingIntent.getActivity(
                    this, 0, packageManager.getLaunchIntentForPackage(packageName),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            )
            .setCustomLayout(listOf(closeButton()))
            .setCallback(object : MediaSession.Callback {
                // Let the notification/lock-screen send our "close" command.
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                ): MediaSession.ConnectionResult {
                    val r = super.onConnect(session, controller)
                    return MediaSession.ConnectionResult.accept(
                        r.availableSessionCommands.buildUpon().add(CLOSE).build(), r.availablePlayerCommands,
                    )
                }

                override fun onCustomCommand(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand,
                    args: Bundle,
                ): ListenableFuture<SessionResult> {
                    if (customCommand == CLOSE) {
                        saveQueue(session.player) // stop() keeps the queue, so next launch resumes here
                        session.player.stop()     // idle player → Media3 removes the notification
                        stopSelf()
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                // The controller can strip the URI when sending items; restore it from requestMetadata.
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
                    mediaItems.map {
                        it.buildUpon().setUri(it.requestMetadata.mediaUri ?: it.localConfiguration?.uri).build()
                    }.toMutableList()
                )
            })
            .build()
    }

    private fun closeButton() = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
        .setCustomIconResId(R.drawable.ic_close)
        .setDisplayName(getString(R.string.close))
        .setSessionCommand(CLOSE)
        .build()

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player ?: return stopSelf()
        saveQueue(player)
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.run {
            saveQueue(player)
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    private companion object {
        val CLOSE = SessionCommand("com.musicfree.CLOSE", Bundle.EMPTY)
    }

    // ---------- Remember the last song ----------

    // ponytail: position is saved on pause/skip/close, not every second; a crash mid-song resumes a bit earlier.
    private fun saveQueue(p: Player) {
        if (p.mediaItemCount == 0) return
        val items = JSONArray()
        for (i in 0 until p.mediaItemCount) {
            val m = p.getMediaItemAt(i)
            items.put(
                JSONObject()
                    .put("id", m.mediaId)
                    .put("title", m.mediaMetadata.title?.toString())
                    .put("artist", m.mediaMetadata.artist?.toString())
                    .put("album", m.mediaMetadata.albumTitle?.toString())
            )
        }
        val state = JSONObject()
            .put("items", items)
            .put("currentId", p.currentMediaItem?.mediaId)
            .put("position", p.currentPosition)
            .put("shuffle", p.shuffleModeEnabled)
            .put("repeat", p.repeatMode)
        prefs.edit().putString("queue", state.toString()).apply()
    }

    /** Loads the last queue, paused at the same song and second. */
    private fun restoreQueue(p: Player) {
        val state = prefs.getString("queue", null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return
        val existing = existingSongIds() // songs deleted from the phone since then are skipped
        val arr = state.optJSONArray("items") ?: return
        val items = (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { it.optString("id").toLongOrNull() in existing }
            .map { o ->
                val id = o.getString("id").toLong()
                Song(
                    id = id,
                    title = o.optString("title"),
                    artist = o.optString("artist"),
                    album = o.optString("album").ifEmpty { null },
                    durationMs = 0,
                ).toMediaItem()
            }
        if (items.isEmpty()) return
        val index = items.indexOfFirst { it.mediaId == state.optString("currentId") }
        p.setMediaItems(items, index.coerceAtLeast(0), if (index >= 0) state.optLong("position") else 0)
        p.shuffleModeEnabled = state.optBoolean("shuffle")
        p.repeatMode = state.optInt("repeat")
        p.prepare() // ready to play, but stays paused
    }

    private fun existingSongIds(): Set<Long> = runCatching {
        contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media._ID), null, null, null,
        )?.use { c -> buildSet { while (c.moveToNext()) add(c.getLong(0)) } }
    }.getOrNull().orEmpty() // no permission yet → nothing to restore
}
