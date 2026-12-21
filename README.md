<p align="center">
  <img src="icon/field-of-streams-icon-preview.png" alt="Field of Streams icon: a corn field at twilight with five glowing TV screens" width="180">
</p>

# Field of Streams

Find a movie or show, then see where to watch it. Field of Streams searches across streaming services for your region and groups the offers as Free, Subscription, Rent, or Buy. When you pick an offer, it opens the official service app or website.

Watching happens in the official service. Field of Streams does not store streaming passwords and does not play DRM-protected video.

## Install

1. Download [FieldOfStreams-1.1.0.apk](dist/FieldOfStreams-1.1.0.apk).
2. Open the file on an Android phone or tablet (Android 8.0 or newer).
3. Allow install from this source if Android asks.

The APK is signed for local sideloading. It is not on Google Play.

## What it does

- Search movies and TV shows by title.
- Compare offers as Free, Subscription, Rent, or Buy.
- Switch the availability region (for example, US or GB).
- Open official service apps and websites from the Services tab.
- Lists 21 services: Netflix, Disney+, ESPN, Peacock, Apple TV, Hulu, HBO Max, Prime Video, Paramount+, Plex, FOX One, TNT, YouTube, YouTube TV, Tubi, Pluto TV, Crunchyroll, Fubo, Starz, Fandango at Home, and Discovery+.

Availability data comes from JustWatch. Some links may be affiliate links. Availability and prices can change. Field of Streams is not affiliated with any streaming service.

## Build the APK

Needs JDK 17 or 21, Android SDK Platform 36, and Android SDK Build-Tools 36.0.0. Gradle is not used.

```bash
bash build-apk.sh
```

The script compiles resources, Java, and dex files, then aligns and signs the APK. Output: `dist/FieldOfStreams-1.1.0.apk`.

`signing/streamfinder.keystore` is not in the repository. The build script creates a local key when it is missing. Keep that key to install later builds as updates.

## App icon

The icon and its source are in `icon/`:

- `field-of-streams-icon-1024.png` — master art
- `field-of-streams-icon.svg` — vector source
- `field-of-streams-icon-preview.png` — round launcher preview
- `build-icon.mjs` — generates the SVG
- `make-icons.ps1` — generates the Android launcher resources

## Project layout

- `app/src/main/` — Android manifest, Java code, and resources
- `dist/` — signed APK
- `icon/` — source art and icon tools
- `build-apk.sh` — command-line build script

Package: `com.streamfinder.app`
