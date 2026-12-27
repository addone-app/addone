<p align="center"><img src="docs/img/cover.jpg" alt="aDDone on a phone and a foldable" width="100%"></p>

# aDDone

A video player for Android that plays YouTube videos without ads. Free, open source, no account needed.

**[Download the APK](https://github.com/addone-app/addone/releases/latest)** · Android 12 or newer, 64-bit phones

## What it does

- **No ads** before or in the middle of a video. Sponsor segments inside a video can be skipped too: it's a switch, off by default.
- **Background play.** Turn the screen off and keep listening, with controls on the lock screen and headphones.
- **Up to 4K**, with quality that adapts to your connection.
- **Picture-in-picture**, double-tap seek, hold for 2× speed, sleep timer, chapters, subtitles, audio tracks.
- **Downloads** for watching offline.
- **Notifications** about new videos and replies to your comments, with quiet hours and a once-a-day digest. A reply opens right at that comment.
- **Chromecast** up to 1080p.
- **Your own feed** built on the phone from what you watch. Sign in only if you want your subscriptions, likes and comments.
- **Foldables:** set the phone down half-folded, video stays on top and controls move below.
- English and Russian, dark and light themes.

<p align="center"><img src="docs/img/menu.jpg" alt="Settings menu opens where you tap" width="49%"> <img src="docs/img/fold.jpg" alt="Half-folded phone: video on top, controls below" width="49%"></p>

## Install

1. Download `aDDone-….apk` from [Releases](https://github.com/addone-app/addone/releases/latest).
2. Open it. Android will ask to allow installs from your browser or file manager, so allow it once.
3. Google Play Protect may offer to scan the app. That's normal for apps outside the store.

New versions arrive inside the app: it checks when you open it and once a day, and updates when you tap **Update**.

To check that an APK is ours, compare its signing certificate (`apksigner verify --print-certs`):

```
SHA-256: b5e24ccabad75a237cac0fbfe44bdd84db315958ab31034c2f23c6d219321e09
```

## Privacy

- aDDone collects nothing about you and has no servers of its own. The app talks to YouTube and Google, GitHub (updates) and, if you turn ad skipping on, SponsorBlock.
- Your sign-in is stored encrypted on your phone and is sent only to YouTube. Only what you watch while signed in goes to your YouTube history.
- Chromecast support uses Google's Cast library, which may send its own usage statistics to Google.
- SponsorBlock sees your IP address and a short hash prefix, not which video you watch.

## Good to know

- YouTube doesn't approve of third-party players. If you sign in, use a spare account.
- YouTube changes often, so a video may stop opening until the next update.
- Chromecast hasn't been tested on a real TV yet.

Something broke? [Open an issue](https://github.com/addone-app/addone/issues) and attach the log from **Settings → Activity log**. It lists the IDs of videos you watched, so look through it first. Links and network addresses are removed from it.

## Build it yourself

Kotlin, Jetpack Compose and Media3. You need JDK 21 and the Android SDK (API 36). Tests that rely on recorded YouTube responses are left out of this repository.

```
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

- `data/` talks to YouTube, keeps history and builds the feed. `assets/ytserver.py` runs yt-dlp on the phone.
- `player/` is playback, quality, downloads and casting.
- `ui/` is the interface. Text is written in Russian in the code and translated in `assets/lang/en.json`. Comments are in Russian too.

## Licence and credits

aDDone is free software under the [GPL-3.0](LICENSE).

[yt-dlp](https://github.com/yt-dlp/yt-dlp) · [youtubedl-android](https://github.com/yausername/youtubedl-android) (GPL-3.0) · [SponsorBlock](https://sponsor.ajay.app) data (CC BY-NC-SA 4.0) · Inter and Fira Code fonts (OFL) · Frames in the pictures: *Big Buck Bunny*, *Sintel*, *Tears of Steel*, *Spring*, *Cosmos Laundromat*, © Blender Foundation and Blender Studio (CC BY)

aDDone is an independent project. It is not affiliated with YouTube or Google.
