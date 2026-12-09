# DramaTV - Android TV app for Pakistani drama channels

Add YouTube channels, and the app fetches every upload, groups them into dramas by episode number
and gives you a TV-style browse screen: hero banner, "Continue Watching", "Latest Episodes", a row per channel,
drama pages with an episode grid, resume, auto-play next episode.

## Build the APK (no Android Studio needed)

Your other apps build through GitHub Actions; this one is the same. In CMD:

```
cd DramaTV
git init
git add .
git commit -m "DramaTV"
git branch -M main
git remote add origin https://github.com/<your-username>/DramaTV.git
git push -u origin main
```

Create the empty `DramaTV` repository on GitHub first. The workflow builds on every push and publishes
`DramaTV.apk` under Releases ("latest") and as a run artifact. If the build fails, open the Actions run and
send me the error lines.

## Install on the TV

Install "Downloader" from the TV's app store, enter the release URL, install the APK (allow unknown sources when asked).
Or over Wi-Fi from CMD with adb: `adb connect <tv-ip>:5555` then `adb install -r DramaTV.apk`.

## First run

1. **Channels > Add**, or **Add from phone** (open the shown address in your phone browser and type there).
   Accepted: `@ARYDigital`, a channel URL, a playlist URL, or a `UC...` channel id.
2. Optional but recommended: add a free **YouTube Data API key** (Settings). Without it a channel shows only its
   latest ~15 uploads (RSS limit); with it, the full back catalogue loads. Free quota is 10,000 units/day;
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
3. Connect. Default is "only route DramaTV", so the rest of the TV is unaffected.

Honest limits: free tiers have few countries and are slow, so choose a server in the country where the video is
available. You can also keep using a VPN app installed on the TV (the VPN screen lists the ones it finds).

## Remote controls

Player: OK = play/pause + controls, Left/Right = -/+10 s, Up/Down = show controls, media keys supported, Back = exit.

## Notes

- Playback uses the official YouTube embedded player, so some uploads that block embedding show a "Can't play" panel
  with an "Open in YouTube app" button.
- Interface is original (dark, red accent) but follows the standard streaming-app layout; no third-party branding.
