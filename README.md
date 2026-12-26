# Hummochi

<img src="desktop/icons/icon-1024.png" width="128" alt="Hummochi icon: a happy mochi humming a note">

A YouTube Music player for the Mac, based on
[OuterTune](https://github.com/OuterTune/OuterTune), an Android app. It is an
**unofficial** project, not made or endorsed by the OuterTune project, YouTube or
Google, and not affiliated with them.

<img src="docs/screenshot.png" width="800" alt="Hummochi searching for a song: a Top result, a list of songs, and the player bar at the bottom">

*A search in Hummochi. The colours follow the cover of the song that is playing.*

## Credits

This app exists because of other people's work:

- **[OuterTune](https://github.com/OuterTune/OuterTune)** by
  [DD3Boh](https://github.com/DD3Boh) and
  [its contributors](https://github.com/OuterTune/OuterTune/graphs/contributors). The
  design this app copies and the YouTube Music code are theirs; Hummochi has its own name
  and icon. If you like it, please support them.
- **[InnerTune](https://github.com/z-huang/InnerTune)** by
  [z-huang](https://github.com/z-huang), the base OuterTune is built on.
- [mpv](https://mpv.io) plays the sound, [yt-dlp](https://github.com/yt-dlp/yt-dlp) and
  [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) work with YouTube,
  and [LRCLIB](https://lrclib.net) provides lyrics.

## How this was made

**Almost all of the desktop app's code was written by AI** (Claude). I am not a programmer:
I decided what to build, used it on my Mac, reported what was wrong and checked the
fixes. The YouTube Music code it stands on was written by the people behind OuterTune
and InnerTune, not by me or the AI.

What that means for you:

- I use it myself, and there are a few automated tests.
- No experienced programmer has reviewed the code, so expect mistakes.
- It has only run on my own Mac.

## Feedback and help

If you want to read the code, report a problem, suggest a change or tell me how to do
something better, please do. I am learning, and advice is welcome.

- **Something broken, or an idea?** Open an [issue](../../issues).
- **Want to change the code?** Fork the project and open a
  [pull request](../../pulls).

I do this in my spare time, so replies may be slow.

## Mac only for now: help wanted

Hummochi has only been built and run on a Mac with Apple Silicon. **There is no Linux or
Windows version yet, and I can't make or test one myself**, because I only have a Mac.
The app is written in Kotlin with Compose Multiplatform, which can run on those systems,
but three parts are written for macOS and would need their own versions:

- **Media keys and Control Center** use a small Swift helper (`desktop/native`).
- **Signing in** reads the browser's YouTube login, using macOS folders and the Keychain
  (`BrowserCookieReader.kt`). There is some groundwork for other systems, but it has
  never been tried.
- **Installing the helper programs** (mpv, yt-dlp, deno, ffmpeg) is described for Homebrew.

If you use Linux or Windows and would like to port it, or just test and report what
breaks, that would be very welcome. Open an [issue](../../issues) to say you're on it so
we don't both do the same work. Even a note about what fails on your system helps.

## What it does

- **Browse and search** YouTube Music: home, albums, artists and playlists. Search shows
  YouTube Music's own top result, then songs, artists, albums, videos and playlists, with
  suggestions as you type.
- **Play** with a queue you can edit, lyrics, likes, a sleep timer and your Mac's media keys. The
  song options menu (play next, add to queue, add to playlist) is on every song, including
  the bottom bar and the full player.
- **Your own playlists**, kept on this Mac, with the total running time shown.
- **Downloads for offline listening**: one song at a time, or a whole playlist or album with
  **Download all** (it shows progress, can be cancelled, and asks first for long lists).
- **Your own music files** from a folder on this Mac.
- **Stats and a Recap.** The Recap is a story-style look back at your listening. Your own top
  songs play while you look through it, and it ends with a summary card. It only counts what you
  play in Hummochi, on this Mac.
- **If you say yes,** what you play is added to your YouTube history. This sometimes fails for a
  while when YouTube refuses the request, and those plays are not added later. Hummochi's own
  stats still count them.

## What you need

- A Mac with Apple Silicon (M1 or newer), macOS 12 or newer. So far it has only been
  run on the newest macOS.
- [Homebrew](https://brew.sh)

## Install

1. Install the helper programs. Paste this into Terminal:

   ```bash
   brew install mpv yt-dlp deno ffmpeg
   ```

2. Download the `.dmg` from the Releases page, open it, and drag Hummochi into
   Applications.

3. Open it once from Applications. macOS will stop it with a message that it can't check
   the app. That happens because the app isn't registered with Apple, which costs a
   yearly fee. It is not a sign that the app is harmful, but only continue if you trust
   where you downloaded it from.

### Opening it the first time

1. Click **Done** (or **OK**) on the message. Don't move the app to the Trash.
2. Open **System Settings > Privacy & Security** and scroll down to **Security**.
3. Next to "Hummochi was blocked", click **Open Anyway**, then confirm with your
   password or Touch ID.
4. Open Hummochi again and choose **Open**.

You only have to do this once. Each new version you download asks again.

If macOS instead says the app **is damaged and can't be opened**, the download was
marked by your browser. Paste this into Terminal, then open the app again:

```bash
xattr -dr com.apple.quarantine /Applications/Hummochi.app
```

## Signing in (optional)

Without signing in, you can still browse and search. Signing in adds your YouTube Music likes,
library and (if you say yes) your history.

Sign in to YouTube Music in your browser, then in Hummochi go to **Settings** and choose
that browser. The app reads that browser's YouTube sign-in. It is kept on your Mac, in
`~/.outertune` (the folder keeps its old name so older data carries over), **without encryption**, and is sent only to YouTube and Google.

Other people's accounts on the same Mac can't open that folder, unless they are an administrator.
It also holds small log files, for finding problems, that include the titles of songs you
played. The logs are never sent anywhere.

Which browsers work:

| Browser | Status |
|---|---|
| **Zen** | Tested and used every day. Needs no extra permission. |
| **Chrome** | **Works, but needs Full Disk Access** (tested on macOS 27.2). macOS blocks apps from reading Chrome's data unless you allow it: see below. |
| **Brave, Firefox, LibreWolf, Floorp, Edge, Vivaldi, Chromium** | **Not tried.** Brave's and Firefox's folders carry the same macOS protection as Chrome's, so they probably need Full Disk Access too. |
| **Safari** | **Not supported.** |

**To sign in with Chrome** (and probably the others above):

1. Open **System Settings > Privacy & Security > Full Disk Access**, click **+**, choose
   Hummochi from Applications and switch it on.
2. Quit and reopen Hummochi, then choose your browser in **Settings**. If macOS asks for
   permission, press **Allow**.

Full Disk Access lets an app read almost all of your files, so only give it if you are
comfortable with that. Hummochi uses it only to read the browser's YouTube login, but its code
has not been reviewed by an experienced programmer. Because the app isn't registered with
Apple, **each new version needs the permission again**: remove Hummochi from the list with
**-** and add it again.

If you'd rather not give that permission, use Zen, or **"Paste cookie"** (Settings > Other
options), which lets you copy your YouTube login by hand. It is fiddly, so only do it if you
are comfortable with it, and never share what you copy.

If sign-in does or doesn't work for you, please open an [issue](../../issues) and say which
browser and macOS version you have. Don't paste any cookie or login text into it.

Lyrics are looked up on [LRCLIB](https://lrclib.net), which receives the song's title and
artist.

## If songs stop playing

YouTube changes often. Updating the helper usually fixes it:

```bash
brew upgrade yt-dlp deno
```

## Build it yourself

Needs JDK 21 and Xcode's command line tools.

```bash
cd desktop
./gradlew test
./gradlew packageDmg
```

The `.dmg` appears in `desktop/build/compose/binaries/main/dmg/`.

## Licence

GPL-3.0, the same as OuterTune, which this is based on (see [LICENSE](LICENSE)). The colour code in
`desktop/material-color` is Google's, under its own licence.
