<p align="center">
  <img src="docs/icon.png" width="96" alt="musicFree icon">
</p>

<h1 align="center">musicFree</h1>

<p align="center">
  A free, offline music player for Android.<br>
  Plays the songs already on your phone: no account, no ads, no internet needed.
</p>

<p align="center">
  <a href="https://github.com/JoseEnriqueMendo/musicFree/releases/latest"><b>⬇ Download the latest APK</b></a>
</p>

<p align="center">
  <img src="docs/library.png" width="180" alt="Library">
  <img src="docs/player.png" width="180" alt="Now playing">
  <img src="docs/playlists.png" width="180" alt="Playlists">
  <img src="docs/menu.png" width="180" alt="Song options">
</p>

## Features

- **Your whole library**: finds every song on the phone automatically. Browse by songs, artists or albums.
- **Search**: by title, artist or album.
- **Sort**: by recently added, title, artist or duration. Tap the arrow to reverse the order.
- **Player**: play/pause, next/previous, shuffle, repeat (all / one), seek bar and a volume slider.
- **Background playback**: keeps playing with the screen off. Controls appear in the notification and on the lock screen.
- **Liked Songs and playlists**: create, rename, delete and reorder playlists.
- **Queue**: "Play next" and "Add to queue" on any song.
- **Delete songs**: remove a song from the phone from its menu (*Delete from phone*). Android asks you to confirm first.
- **Resumes where you left off**: the last song, queue and position come back when you reopen the app.
- **Album art**: reads the cover embedded in each file.
- **Cleans up messy titles**: strips things like `(Video Oficial)`, `[Lyrics]`, `_` and YouTube ids, and takes the artist from the file name when the tags lack it. Your files are never modified.
- **English and Spanish**: follows the phone's language, or set it in *Settings → Apps → musicFree → Language*.

## Install

1. On your Android phone, open the [**latest release**](https://github.com/JoseEnriqueMendo/musicFree/releases/latest) and download the `.apk` file.
2. Open the downloaded file. If Android asks, allow your browser or file manager to **install unknown apps**.
3. If Google Play Protect warns about an unknown developer, tap **More details → Install anyway**. This happens with any app not installed from the Play Store.
4. Open **musicFree** and allow access to your music.

**Requirements:** Android 8.0 or newer.

> **Installed v1.0?** Starting with v1.0.1 the app is signed with its permanent release key, so Android can't update v1.0 in place. Uninstall v1.0 once, then install the new version. Future updates install normally on top.

### Xiaomi / Redmi / POCO (MIUI, HyperOS)

MIUI's battery saver can stop the music when the screen turns off. To prevent it:
*Settings → Apps → musicFree → Battery saver → **No restrictions***.

### Where do my songs come from?

musicFree plays audio files stored on the phone (MP3, M4A, FLAC, OGG, WAV…), in any folder. Copy music to the phone with a USB cable, from a computer, or with any file manager. New files show up the next time you open the app.

Covers and titles come from each file's tags. To fix missing covers or wrong titles in bulk, try the free [Mp3tag](https://www.mp3tag.de/en/) on a computer.

## Permissions

| Permission | Why |
|---|---|
| Music and audio (`READ_MEDIA_AUDIO`) | To list and play the songs on your phone |
| Storage write (`WRITE_EXTERNAL_STORAGE`, Android 8-9 only) | To delete songs you choose. Android 10+ asks you per file instead |
| Notifications | To show the player controls in the notification |
| Foreground service | To keep playing with the screen off |

musicFree has no internet permission: nothing ever leaves your phone.

## Build from source

You need [Android Studio](https://developer.android.com/studio) (it bundles the JDK and the Android SDK).

```bash
git clone https://github.com/JoseEnriqueMendo/musicFree.git
```

Open the folder in Android Studio, wait for the Gradle sync, choose a device and press **Run ▶**.

From a terminal (JDK 17 to 21):

```bash
./gradlew installDebug        # build and install on the connected phone or emulator
./gradlew assembleRelease     # optimized APK (~2 MB) → app/build/outputs/apk/release/
./gradlew testDebugUnitTest   # run the unit tests
```

### Release signing

Release builds are signed with the key listed in a `keystore.properties` file in the project root. That file is git-ignored and exists only on the maintainer's computer:

```properties
storeFile=C:/path/to/musicfree-release.jks
storePassword=...
keyAlias=musicfree
keyPassword=...
```

Without that file, `assembleRelease` signs with the local debug key, so the project still builds for anyone. Android only installs an update if it is signed with the same key as the installed version.

### Tech stack

- Kotlin, Jetpack Compose and Material 3
- [Media3 / ExoPlayer](https://developer.android.com/media/media3) for playback, the background service and media controls
- `MediaStore` to read the music library, and `SharedPreferences` to store playlists and settings

### Project structure

```
app/src/main/java/com/musicfree/
├── MainActivity.kt      # entry point, reads the library, sorting, title cleanup
├── Screens.kt           # library, mini player and "now playing" screens
├── Playlists.kt         # favorites and playlists storage, dialogs
└── PlaybackService.kt   # background playback and resuming the last song
app/src/main/res/
├── values/strings.xml       # English texts
└── values-es/strings.xml    # Spanish texts
```

To add a language, copy `values/strings.xml` into `values-xx/`, translate it, and add the language to `res/xml/locales_config.xml`.

## Contributing

Issues and pull requests are welcome. Please run `./gradlew testDebugUnitTest` before opening a pull request.

## License

[MIT](LICENSE): free to use, modify and share.
