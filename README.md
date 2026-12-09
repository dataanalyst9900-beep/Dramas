# MyTV - Android TV app for YouTube dramas, news and shows

Add YouTube channels, and the app fetches every upload, groups them into dramas by episode number
and gives you a TV-style browse screen: hero banner, "Continue Watching", "Latest Episodes", a row per channel,
drama pages with an episode grid, resume, auto-play next episode.

## Build the APKs (no Android Studio needed)

Your other apps build through GitHub Actions; this one is the same. In CMD:

```
cd MyTV
git init
git add .
git commit -m "MyTV"
git branch -M main
git remote add origin https://github.com/<your-username>/MyTV.git
git push -u origin main
```

Create the empty `MyTV` repository on GitHub first. The workflow builds on every push and publishes
`MyTV.apk` under Releases ("latest") and as a run artifact. If the build fails, open the Actions run and
send me the error lines.

## Install on the TV

Install "Downloader" from the TV's app store, enter the release URL, install the APK (allow unknown sources when asked).
Or over Wi-Fi from CMD with adb: `adb connect <tv-ip>:5555` then `adb install -r MyTV.apk`.

## Phone companion: MyTV Remote

The same build also produces `MyTVRemote.apk` for your Android phone (install it from the same Releases page).

1. On the TV open **Channels > Add from phone**. It shows the TV address and a 6-digit **PIN**.
2. Open MyTV Remote on the phone (same Wi-Fi). It finds the TV automatically (or type the address) - enter the PIN once.
3. Three tabs:
   - **Library**: browse every drama, tap an episode and it starts on the TV (with teasers and auto-next).
   - **Remote**: now-playing bar, D-pad (Up/Down/Left/Right/OK/Back) and player buttons (prev, -10s, play/pause, +10s, next, skip ad, exit).
   - **Manage**: add/remove/refresh channels, ad blocker and teaser switches, extra blocked domains, YouTube API key,
     VPN (import a `.conf` file straight from the phone, connect/disconnect, "only MyTV" switch).
4. No phone app? `http://<tv-address>:8765/<PIN>` in any phone browser still lets you add channels, the API key and a VPN config.

Notes: the TV listens only while MyTV is open on screen. Everything stays on your home network (plain HTTP + PIN, so
don't use it on public Wi-Fi). "Generate a new PIN" on the same TV screen locks out old pairings. The first VPN connect
asks for the Android VPN permission on the TV; accept it once with the TV remote.

## First run

1. **Channels > Add**, or add from the phone app. Accepted: `@ARYDigital`, a channel URL, a playlist URL, or a `UC...` channel id.
2. Optional but recommended: add a free **YouTube Data API key** (Settings, or the phone app). Without it a channel shows
   only its latest ~15 uploads (RSS limit); with it, the full back catalogue loads. Free quota is 10,000 units/day;
   a 1,000-video channel costs about 20 units.

## How episodes and teasers are organised

- "Mere Humsafar Episode 12 | Hania Aamir | ARY Digital" becomes drama *Mere Humsafar*, episode 12.
- Also understood: `Ep 12`, `Ep.12`, `EP-12`, `Episode-12`, `Last Episode 56`, "Episode 5 | Drama Name | Cast", Urdu `قسط 8`.
- **Teasers / promos / previews / sneak peeks** are detected separately. "Mere Humsafar Episode 13 Teaser" is not an
  episode: it is kept out of the episode grid and attached to the drama. When Episode 12 finishes, the teaser for
  Episode 13 plays automatically, then Episode 13 follows. Skip it with the "Skip teaser" button (or Next).
  Toggle in Settings > Library.
- OSTs, interviews, reviews, behind-the-scenes and telefilms appear under "Telefilms, Promos & More".
- Re-uploads of the same episode number are collapsed to the earliest upload.

## Ad blocker

Request-level blocker for everything the app loads (about 50 ad/tracker networks plus your own list in Settings).
**It does not remove YouTube's own in-video ads.** Those are part of the YouTube player that the app embeds, and
removing them would violate YouTube's terms (and breaks without notice). Skippable ads: use the **Skip Ad** button in
the player overlay (it taps YouTube's skip button; may need a second try). For ad-free viewing, YouTube Premium is the
legitimate route. Optional TV-wide filtering: Android TV Settings > Network > Private DNS > `dns.adguard-dns.com`.

## VPN

Built-in WireGuard client (Settings > VPN):
1. Get a free-plan WireGuard `.conf` from a VPN provider (e.g. Proton VPN's free servers; check which countries are free).
2. VPN screen > Import config from phone > paste it on your phone's browser page.
3. Connect. Default is "only route MyTV", so the rest of the TV is unaffected.

Honest limits: free tiers have few countries and are slow, so choose a server in the country where the video is
available. You can also keep using a VPN app installed on the TV (the VPN screen lists the ones it finds).

## Remote controls

Player: OK = play/pause + controls, Left/Right = -/+10 s, Up/Down = show controls, media keys supported, Back = exit.

## Notes

- Playback uses the official YouTube embedded player, so some uploads that block embedding show a "Can't play" panel
  with an "Open in YouTube app" button.
- Interface is original (dark, red accent) but follows the standard streaming-app layout; no third-party branding.


## Categories and per-channel VPN

- When you add a channel, pick a category (Dramas, News, Shows, Music, Other). Only **Dramas** channels are grouped into
  series by episode number; the others appear as plain video lists under their own tab and as rails on Home.
  Tap the category button on a channel (TV: Channels tab, phone: Manage tab) to change it later.
- **VPN per channel:** import your WireGuard config once (Settings > VPN), then switch "VPN" on for just the channels that need
  it (for example @ARYDigital). Opening a video from that channel connects the VPN automatically and disconnects when you leave
  the player. All other channels play normally without VPN. Only playback goes through the VPN; refreshing channel lists does not.
- If a channel will not load, the error message now lists what was tried. A free YouTube Data API key (Settings) makes loading
  the most reliable.

## Playback

Videos play in a built-in ExoPlayer using stream addresses found by NewPipe Extractor (open source). If that fails, the app falls back
to YouTube's embedded player, then to the normal YouTube watch page. The built-in player shows no YouTube ads; whether that is
acceptable under YouTube's terms is your call as the user of your own app.
