# Reel

A Fabric mod that streams a video into your Minecraft world as a full-screen player, or projected onto an in-world screen built out of ordinary blocks.

The server sends a video source to connected clients. Each client pipes it through a local [`ffmpeg`](https://ffmpeg.org/) binary and displays the decoded frames either in a large on-screen player with a close button, or on a rectangular wall of blocks you designate in the world, with synced positional audio.

## Requirements

- Minecraft 26.2
- [Fabric Loader](https://fabricmc.net/) `>=0.19.3`
- [Fabric API](https://modrinth.com/mod/fabric-api)
- Java 21+
- An `ffmpeg` (or `ffmpeg.exe` on Windows) binary in your `.minecraft` directory. Get one from the [BtbN/FFmpeg-Builds releases](https://github.com/BtbN/FFmpeg-Builds/releases). If it's missing, the mod will tell you in chat. `ffprobe` next to it is optional but recommended - it's used to read the source's native frame rate for audio/video sync.

## Sources

Anywhere a `<url>` is expected, you can pass:

- An `http://` or `https://` URL.
- `local:<name>`, referencing a file in `.minecraft/reel/videos/` on each viewing client's own machine (there's no file transfer, everyone who wants to watch a local file needs their own copy at that path). Paths that would resolve outside that folder (`local:../secrets.txt`, absolute paths, etc.) are rejected.

For `http`/`https` sources, the mod resolves the host and refuses to play anything that points at a private, loopback, or otherwise internal network address, so a malicious or compromised operator can't use `/reel play` to probe your local network.

## Usage

From the server console or as an operator (permission level 2+):

```
/reel play <url>
/reel play <url> <player>
/reel play <url> <x1> <y1> <z1> <x2> <y2> <z2>
/reel stop
/reel open
```

- `/reel play <url>` broadcasts the source to every connected player and opens the full-screen player for them.
- `/reel play <url> <player>` does the same, but only for that one player.
- `/reel play <url> <x1 y1 z1> <x2 y2 z2>` projects the video onto the wall of blocks between those two corners, for every connected player. The region must be:
  - exactly 1 block deep on one axis (a flat rectangle, not a box or a line), and
  - fully solid - every block position in the rectangle must be filled; the command fails and tells you where the first gap is otherwise.

  The video is never stretched: it's scaled down (preserving its own aspect ratio) to fit inside
  the rectangle, with black bars filling whatever space is left over on the sides that don't
  match, exactly like a widescreen video letterboxed on an old 4:3 TV. Audio plays positionally
  from the screen and fades with distance, instead of following the player around.
- `/reel stop` stops playback on every client (whichever mode it's in - overlay or world screen) and closes their player screen.
- `/reel open` reopens the full-screen player for you (the player running the command) without touching playback, useful if you closed it and want the current stream back. It does not affect anyone else.

Players can close the full-screen player at any time with the **Close** button (or Escape); this only hides the screen and does not stop the underlying stream, so `/reel open` can bring it right back. World screens have no "screen" to close, they just keep playing on the wall until `/reel stop` or a new `/reel play` replaces them.

Only one stream plays per client at a time (in either mode); starting a new one replaces whatever that client was previously watching.

### Client-side controls

These run entirely on your own machine:

```
/reel pause
/reel resume
/reel volume <0-100>
/reel status
```

- `/reel pause` freezes the picture and mutes audio for you only. The stream itself keeps decoding in the background, so `/reel resume` picks back up live rather than rewinding.
- `/reel volume <0-100>` sets your own playback volume.
- `/reel status` reports what you're currently playing, whether it's paused, and your volume.

## How it works

1. `/reel play` broadcasts a packet with the source to the targeted player(s); the world-screen variant instead sends the two corner positions and the server validates the wall shape first.
2. Each client resolves the source (URL, or a `local:` file on its own disk) and checks it's allowed to play it.
3. `ffmpeg` decodes it into raw RGBA frames piped over stdout scaled to the player screen for the overlay mode (or scaled-and-padded to the screen rectangle's own aspect ratio for world screens) plus a separate PCM audio stream, both paced to real time via `-re`.
4. Frames are uploaded to a dynamic GPU texture. For the overlay, it's drawn in a screen sized to most of the display; for a world screen, the same texture is drawn as a quad spanning the designated wall, visible from both sides.
5. Audio is played back through Minecraft's own sound engine (via a small mixin that redirects a synthetic sound instance to the live ffmpeg PCM feed), positionless for the overlay or positional at the screen's center for world screens.

If ffmpeg exits unexpectedly, the last few lines of its stderr are included in the in-chat error so you have something to go on beyond a bare exit code.

## Building

```sh
./gradlew build
```

The compiled mod jar is written to `build/libs/`.

## License

Licensed under the [MIT License](LICENSE).
