# Moodify for Android

The Android client for **Moodify** — the local-first music player
(YouTube / Spotify / Jamendo / Deezer catalogs, downloads, lyrics,
podcasts, mixes and an FFmpeg DSP chain on desktop). This repository
is the phone/tablet/Android Auto counterpart of the desktop app in
<https://github.com/Novencry/Moodify-Music-Streaming-plaform>.

**Base:** [ArchiveTune](https://github.com/rukamori/ArchiveTune) by
Rukamori (itself built on Metrolist) — a Kotlin / Jetpack Compose /
Media3 YouTube Music client with local-file playback, downloads,
synced lyrics, loudnorm/EQ/spatial audio, statistics, backup/restore
and Discord Rich Presence. Moodify Android adopts that codebase
(GPL-3.0, see [NOTICE.md](NOTICE.md) and [LICENSE](LICENSE)) and
rebrands/restyles it as the Moodify client.

## Moodify styling & defaults

Same visual language as the desktop app, applied as defaults
(users can change all of these in Settings → Appearance):

- **Accent:** `#FA2D48` (the desktop theme's default accent), with
  album-art-derived dynamic color on by default — the same
  "theme follows the cover" behavior as desktop `Theme::setAccent`.
- **Dark glass:** dark mode defaults **on**; mini-player and
  navigation bar default to the **glass** (blurred artwork backdrop)
  styles, like the desktop's glass panels and floating player pill.
- **Player background:** `BLUR_GRADIENT` by default — blurred
  artwork with a darkening gradient, the desktop Now Playing feel.
- **Identity:** app name, launcher icon (white beamed note on
  `#FA2D48`), Discord Rich Presence app + texts (`Listening to
  Moodify`), in-app updater (this repository's Releases), and
  package `com.moodify.player`. No ArchiveTune branding remains in
  the UI; upstream is credited in source headers, NOTICE.md and
  below, as the GPL requires.

## Features (inherited base + Moodify defaults)

- YouTube Music streaming (InnerTube, no yt-dlp subprocess needed),
  ad-free background playback, Android Auto, SponsorBlock.
- Local files, downloads and a streaming cache for offline listening.
- EBU R128 loudness normalization, tempo/pitch, crossfade,
  customizable EQ + spatial audio.
- Synced lyrics (multiple providers incl. LRCLib/BetterLyrics),
  lyrics translation/romanization, Shazam recognition.
- Playlists, liked songs, subscriptions, history and listening
  statistics; Spotify playlist import; backup & restore (local file
  and cloud drive); Last.fm/ListenBrainz scrobbling.
- Discord Rich Presence via the **Moodify** Discord application
  (default id `1471077862894207160`, the same app the desktop uses;
  override with `DISCORD_APPLICATION_ID` in `local.properties`).
- `.arch` module packages (JS providers) — see [MODULES.md](MODULES.md).
- Together listening sessions (server list in `KoiverseServer.txt`).

Moodify additions on top of the base (Home screen actions):

- **DJ Session** — themed sets (On repeat, Throwbacks, artist deep
  dives, New discoveries, Liked rewind, time-of-day vibe) built from
  your on-device stats, opened by a spoken intro (Android TTS).
  Intros are written by the AI provider configured in
  Settings → AI integration when one is set up (Groq works via a
  Custom endpoint: `https://api.groq.com/openai/v1`, model
  `openai/gpt-oss-120b`); otherwise local templates are used.
  Press DJ again for the next set — themes skipped three times
  drop out of the rotation.
- **Deezer catalog** — chart/search tracks, albums and artists via
  the public Deezer API; tracks resolve to full-length YouTube
  Music streams (Deezer preview as fallback).
- **RSS Podcasts** — subscribe by feed URL (Library → Podcasts →
  Open RSS podcasts), episode lists, per-episode downloads and
  resume positions, optional auto-download of the latest episode.

Still desktop-only for now: Jamendo/iTunes-preview catalogs,
prompt-to-playlist AI, exportable Wrapped card, and the desktop's
yt-dlp cache model (Android resolves streams directly and
caches/downloads like the base player).

## Building

Requirements (pinned by the project):

- JDK **21** (Gradle daemon toolchain also provisions it via foojay)
- Android SDK platform **37.2** (`platforms;android-37.2`),
  build-tools **37.0.0**, NDK **30.0.16248370**, CMake **3.22.1**
- Git submodules: `core`, `lyrics`, `IconPack`, `morideobfuscator`

```bash
git clone --recurse-submodules https://github.com/Novencry/Moodify-Music-Streaming-plaform-Android.git
cd Moodify-Music-Streaming-plaform-Android
echo "sdk.dir=$ANDROID_HOME" > local.properties   # Windows: use \\ separators
./gradlew :app:assembleGmsMobileArm64Debug        # phone, arm64 (debug APK)
./gradlew :app:assembleFossMobileUniversalRelease # F-Droid style, needs signing config
```

Release signing is configured from `app/keystore/release.keystore`
plus `STORE_PASSWORD` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` /
`KEY_PASSWORD` environment variables (see `app/build.gradle.kts`);
without them release builds are unsigned. Optional
`local.properties` keys: `LASTFM_API_KEY`, `LASTFM_SECRET`,
`TOGETHER_BEARER_TOKEN`, `DISCORD_APPLICATION_ID`, `GITHUB_OWNER`,
`GITHUB_REPO`.

The upstream gatekeeper/data-server is disabled in this build
(`GATEKEEPER_ENABLED=false`, no data-server URL configured).

## Privacy

Local-first like the desktop app: library, history and settings
live on the device (Room/DataStore). Network calls happen only for
the features you use — catalogs, lyrics, artwork, scrobbling,
Discord presence, Together sessions and update checks against this
repository's Releases. See [PRIVACY.md](PRIVACY.md).

## License & attribution

GPL-3.0 (see [LICENSE](LICENSE)). Based on
[ArchiveTune](https://github.com/rukamori/ArchiveTune)
(© Rukamori and contributors), which is based on
[Metrolist](https://github.com/mostafaalagamy/Metrolist) — full
credits in [NOTICE.md](NOTICE.md). The ArchiveTune name/logo/icon
are not used; this is an independent Moodify client, not affiliated
with Google, YouTube, or the ArchiveTune project. Please support
artists through official channels when you can.
