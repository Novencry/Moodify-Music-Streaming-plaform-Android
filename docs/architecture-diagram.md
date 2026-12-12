# Moodify Android — architecture diagram

Rendered version: [`../moodify-android-architecture.html`](../moodify-android-architecture.html)
(single-file SVG: [`../moodify-android-architecture.svg`](../moodify-android-architecture.svg)).
The Mermaid sources below are the editable copies — they render directly on GitHub.

## 1 · System architecture

```mermaid
flowchart TB
    subgraph SURFACES["1 · Surfaces"]
        direction LR
        MOB["Mobile UI<br/>MainActivity.kt · Compose Material 3"]
        SCR["Home · Search · Library<br/>Player · Lyrics · Settings<br/>DJ · Prompt · Catalogs · Podcasts"]
        TV["TV &amp; Automotive flavors<br/>Android Auto"]
        SYS["Notification · Widgets<br/>QS tile · AOD · Cast"]
    end

    subgraph STATE["2 · UI state &amp; domain"]
        direction LR
        VM["ViewModels + screens<br/>viewmodels/ · ui/"]
        REPO["Repositories / domain<br/>repository/ · domain/<br/>generation-guarded search"]
        VM --- REPO
    end

    subgraph PLAY["3 · Playback engine — MusicService (Media3)"]
        direction LR
        Q["Queues<br/>YouTubeQueue · LocalMixQueue<br/>album radio · DJ / Prompt"]
        MS["<b>MusicService</b><br/>MediaLibrarySessionService<br/>ExoPlayer · repeat/shuffle<br/>crossfade · SponsorBlock<br/>loudnorm · EQ · tempo/pitch · spatial<br/>next-track preloader"]
        CB["MediaLibrarySessionCallback<br/>Auto · Bluetooth · media buttons<br/>like / download / radio commands"]
        Q --> MS --> CB
    end

    subgraph RESOLVE["4 · Stream resolution — first hit wins (playback + downloads)"]
        direction LR
        R1["① Local / downloaded file"]
        R2["② Streaming cache<br/>CacheTierPolicy"]
        R3["③ .arch JS modules (QuickJS)<br/>searchTracks → match → getTrackStreamUrl"]
        R4["④ Catalogs → YouTube Music<br/>Deezer · Jamendo · iTunes · MusicBrainz<br/>Radio Browser (direct streams)"]
        R5["⑤ YouTube Music — InnerTube (:core)<br/>proxy/DNS-aware"]
        R1 --> R2 --> R3 --> R4 --> R5
    end

    subgraph EXT["Fetched only on demand"]
        direction LR
        LYR["Lyrics :lyrics:* ×10<br/>+ lyrics.ovh plain fallback"]
        CAN["Canvas video"]
        SHA["Shazam"]
        IMP["Spotify import"]
        RSS["RSS podcasts"]
        AI["AI provider<br/>DJ intros / Prompt playlists"]
        DISC["Discord presence"]
        TOG["Together sessions"]
        SCR2["Last.fm / ListenBrainz"]
        SPON["SponsorBlock"]
    end

    subgraph STORE["5 · On-device storage (local-first)"]
        direction LR
        DB[("Room — MusicDatabase v41<br/>songs · playlists · history · lyrics cache")]
        DS[("DataStore / preferences<br/>theme · audio · AI · accounts")]
        FILES[("Files &amp; caches<br/>downloads · streams · artwork · canvas")]
        SEC["Android Keystore secrets<br/>SHA-256 verified backup/restore"]
    end

    MOB --> VM
    SCR --> VM
    TV --> CB
    SYS --> CB
    VM --> Q
    REPO --> Q
    MS -->|"needs playable URL"| R1
    MS -.-> EXT
    R2 <-->|"cache read/write"| FILES
    STORE --- PLAY

    subgraph BUILD["6 · Gradle modules"]
        direction LR
        BAPP[":app — shipped APK/AAB"]
        BCORE[":core InnerTube"]
        BLYR[":lyrics:* ×10"]
        BLAST[":lastfm"]
        BCAN[":canvas"]
        BSHA[":shazamkit"]
        BSPOT[":spotifycore"]
        BMOD[":modules .arch runtime"]
        BOBF[":morideobfuscator"]
    end

    style PLAY fill:#22141b,stroke:#FA2D48,stroke-width:2px,color:#fff
    style MS fill:#2b1620,stroke:#FA2D48,color:#fff
    style RESOLVE fill:#12201d,stroke:#2dd4bf,color:#fff
    style STORE fill:#1d1a12,stroke:#f5b544,color:#fff
```

Flavors: `gms` / `foss` × `mobile` / `tv` / `automotive`. The upstream gatekeeper/data-server is disabled in this build.

## 2 · What happens when you play a song

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant UI as Compose UI / ViewModel
    participant SVC as MusicService (Media3)
    participant RES as Stream resolver
    participant NET as Catalogs / InnerTube (:core)
    participant DB as Room DB + caches

    User->>UI: Tap a track
    UI->>SVC: Bind + play queue (YouTube / local / radio / DJ)
    SVC->>RES: Resolve audio for current track
    RES->>DB: Local file or streaming cache hit?
    alt Cache miss
        RES->>.arch modules: searchTracks → match → getTrackStreamUrl
        alt No module stream
            RES->>NET: Catalog (Deezer/Jamendo/iTunes/MusicBrainz) → resolve to YouTube Music;<br/>Radio Browser → direct station stream
            NET-->>RES: Playable URL (InnerTube, proxy/DNS-aware)
        end
    end
    RES-->>SVC: Stream URL / local Uri
    SVC->>SVC: ExoPlayer + DSP (loudnorm, EQ, spatial)<br/>preload next track
    SVC-->>UI: Position + metadata flows<br/>(also: notification, widget, Android Auto, Bluetooth)
    SVC->>DB: Record play event / history
    SVC->>NET: Scrobble · Discord presence · lyrics & canvas (on demand)
    Note over SVC,RES: Stream fails → module onPlaybackError:<br/>retry ≤2 with fresh URL → fallback to next provider → error dialog
```

## 3 · Privacy boundary

Library, history, playlists, settings and caches are stored **on the device** (Room + DataStore + files).
Network calls happen only for features you use: catalogs (YouTube Music / Deezer / Jamendo / iTunes /
MusicBrainz / Radio Browser), lyrics (incl. the plain-text lyrics.ovh fallback), artwork/canvas, Shazam,
Spotify import, RSS podcasts, AI (DJ intros & Prompt
playlists, user-configured endpoint), scrobbling, Discord Rich Presence, Together sessions, SponsorBlock,
and update checks against this repository's GitHub Releases. See [`../PRIVACY.md`](../PRIVACY.md).
