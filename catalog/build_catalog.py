#!/usr/bin/env python3
"""
Builds catalog.json: the pre-filtered video list for the top channels, so every MyTV app downloads one small file
instead of crawling YouTube and sorting episodes from teasers on its own.

Needs the environment variable YT_API_KEY (a YouTube Data API v3 key that is NOT restricted to Android apps).
Output format per video is the same as the app's videos.json:
  i=id c=channel t=title p=published(ms) d=duration(s) s=series k=series-key e=episode f=flags(1 episode, 2 teaser)
"""
import json, os, re, sys, time, urllib.error, urllib.parse, urllib.request
from episode_parser import parse

KEY = os.environ.get("YT_API_KEY", "").strip()
HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(os.path.dirname(HERE), "catalog.json")
PREV_URL = os.environ.get("PREV_URL", "")
MIN_EPISODE_SEC = 30 * 60
DRAMA_MIN_SEC = 25 * 60
MAX_DRAMA_SCAN = 9000     # first run: how far back each drama channel is read (later runs only read what is new)
KEEP_DRAMA = 800          # newest videos kept per drama channel (the apps keep this many)
FULL = os.environ.get("FULL_SCAN", "") == "1"
MAX_OTHER = 40            # newest uploads kept per non-drama channel


def api(path, **params):
    params["key"] = KEY
    url = "https://www.googleapis.com/youtube/v3/" + path + "?" + urllib.parse.urlencode(params)
    # the same headers the app sends, so a key restricted to "Android apps" in Google Cloud is accepted too
    req = urllib.request.Request(url, headers={
        "X-Android-Package": "com.maaz.mytv",
        "X-Android-Cert": "E97931EC8429C9FDF6495E19A9567C50BD31C103",
    })
    for attempt in range(3):
        try:
            with urllib.request.urlopen(req, timeout=30) as r:
                return json.load(r)
        except urllib.error.HTTPError as e:
            body = e.read().decode("utf-8", "replace")[:400]
            if e.code in (400, 401, 403, 404):   # won't get better by retrying: show Google's reason
                raise RuntimeError(f"HTTP {e.code} from {path}: {body}")
            if attempt == 2:
                raise RuntimeError(f"HTTP {e.code} from {path}: {body}")
            time.sleep(2 + attempt * 3)
        except Exception:
            if attempt == 2:
                raise
            time.sleep(2 + attempt * 3)


def norm(s):
    return "".join(c for c in s.lower() if c.isalnum())


def iso_secs(d):
    m = re.fullmatch(r"P(?:(\d+)D)?T?(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?", d or "")
    if not m:
        return 0
    dd, h, mi, s = (int(x or 0) for x in m.groups())
    return dd * 86400 + h * 3600 + mi * 60 + s


def ts_ms(iso):
    return int(time.mktime(time.strptime(iso[:19], "%Y-%m-%dT%H:%M:%S"))) * 1000 - time.timezone * 1000


def load_prev():
    if not PREV_URL:
        return {}
    try:
        with urllib.request.urlopen(PREV_URL, timeout=30) as r:
            return json.load(r)
    except Exception:
        return {}


def channel_info(ids=None, handle=None):
    p = {"part": "snippet,contentDetails,statistics"}
    if ids:
        p["id"] = ids
    else:
        p["forHandle"] = handle
    items = api("channels", **p).get("items", [])
    return items[0] if items else None


def resolve(entry, prev_ids):
    if entry.get("id"):
        return channel_info(ids=entry["id"])
    if entry.get("handle"):
        return channel_info(handle=entry["handle"])
    if entry["name"] in prev_ids:
        return channel_info(ids=prev_ids[entry["name"]])
    res = api("search", part="snippet", type="channel", q=entry["name"], maxResults=5).get("items", [])
    for r in res:
        if norm(r["snippet"]["channelTitle"]) == norm(entry["name"]):
            info = channel_info(ids=r["snippet"]["channelId"])
            if info and int(info["statistics"].get("subscriberCount", 0)) >= 1_000_000:
                return info
    return None


def scan_uploads(playlist, limit, since_ms=None):
    out, token, stop = [], None, False
    while len(out) < limit and not stop:
        p = {"part": "contentDetails", "playlistId": playlist, "maxResults": 50}
        if token:
            p["pageToken"] = token
        d = api("playlistItems", **p)
        for it in d.get("items", []):
            cd = it["contentDetails"]
            if cd.get("videoPublishedAt"):
                if since_ms is not None and ts_ms(cd["videoPublishedAt"]) < since_ms:
                    stop = True
                    continue
                out.append((cd["videoId"], cd["videoPublishedAt"]))
        token = d.get("nextPageToken")
        if not token:
            break
    return out[:limit]


VIEWERS = {}


def details(ids):
    res = {}
    for i in range(0, len(ids), 50):
        d = api("videos", part="snippet,contentDetails,liveStreamingDetails", id=",".join(ids[i:i + 50]))
        for v in d.get("items", []):
            live = v["snippet"].get("liveBroadcastContent") == "live"
            res[v["id"]] = (v["snippet"]["title"], iso_secs(v["contentDetails"].get("duration")), live)
            VIEWERS[v["id"]] = int(v.get("liveStreamingDetails", {}).get("concurrentViewers", 0) or 0)
    return res


def main():
    if not KEY:
        sys.exit("YT_API_KEY is not set")
    try:
        api("channels", part="id", id="UC4JCksJF76g_MdzPVBJoC3Q")
    except Exception as ex:
        sys.exit(f"The YouTube API key was rejected: {ex}\n"
                 "Check: (1) 'YouTube Data API v3' is enabled for the key's project, "
                 "(2) the key has no restriction other than 'Android apps' (package com.maaz.mytv, SHA-1 E9:79:31:EC:...) or API restriction to YouTube Data API v3, "
                 "(3) the secret was pasted without spaces.")
    cfg = json.load(open(os.path.join(HERE, "channels.json"), encoding="utf-8"))["channels"]
    prev = load_prev()
    prev_ids = {c["name"]: c["id"] for c in prev.get("channels", []) if "name" in c}
    channels, videos = [], []
    scan_mark = dict(prev.get("scan", {}))
    prev_by_ch = {}
    for v in prev.get("videos", []):
        prev_by_ch.setdefault(v["c"], []).append(v)
    for e in cfg:
        try:
            info = resolve(e, prev_ids)
        except Exception as ex:
            print("FAILED", e["name"], ex)
            info = None
        if not info:
            print("skipped (not confirmed):", e["name"])
            continue
        cid = info["id"]
        uploads = info["contentDetails"]["relatedPlaylists"]["uploads"]
        limit = MAX_DRAMA_SCAN if e["cat"] == "Dramas" else (200 if e["cat"] == "News" else (150 if e["cat"] == "Punjabi" else MAX_OTHER))
        try:
            if e["cat"] == "News":
                # a 24/7 stream can be older than the newest uploads, so ask YouTube for what is live right now
                found = api("search", part="snippet", channelId=cid, type="video", eventType="live", maxResults=10).get("items", [])
                rows = [(it["id"]["videoId"], it["snippet"].get("publishedAt") or "2000-01-01T00:00:00Z") for it in found]
            else:
                since = None
                if e["cat"] == "Dramas" and not FULL and cid in scan_mark and prev_by_ch.get(cid):
                    since = scan_mark[cid] - 2 * 86400 * 1000      # only what is new since the last run
                rows = scan_uploads(uploads, limit, since)
            det = details([r[0] for r in rows])
            if e["cat"] == "News":
                # one tile per channel: the live stream with the most people watching (the real 24/7 broadcast)
                live_rows = [r for r in rows if r[0] in det and det[r[0]][2]]
                live_rows.sort(key=lambda r: VIEWERS.get(r[0], 0), reverse=True)
                rows = live_rows[:1]
        except Exception as ex:          # one broken channel must never stop the whole catalogue
            print("FAILED to list", e["name"], str(ex)[:120])
            continue
        kept = 0
        new_rows = []
        for vid, pub in rows:
            if vid not in det:
                continue
            title, dur, live = det[vid]
            if e["cat"] == "News":
                if not live:
                    continue            # news: only the live stream, never clips
            elif live:
                continue
            if e["cat"] == "Dramas" and dur < DRAMA_MIN_SEC:
                continue            # dramas: full episodes only (25 minutes or more); no teasers, promos or clips
            series, ep, is_ep, is_teaser = parse(title)
            short = 0 < dur < (DRAMA_MIN_SEC if e["cat"] == "Dramas" else MIN_EPISODE_SEC)
            teaser = is_teaser or (short and is_ep)
            episode = is_ep and not short
            if e["cat"] == "Dramas" and not (episode or teaser):
                continue
            if e["cat"] == "Punjabi" and dur < 75 * 60:
                continue            # full films only, not songs and clips
            if e["cat"] == "Vloggers" and (dur < 191 or "#short" in title.lower()):
                continue            # phone-shaped clips: half a TV screen
            if e["cat"] == "Informative" and 0 < dur < 120:
                continue            # no shorts
            o = {"i": vid, "c": cid, "t": title, "p": ts_ms(pub), "d": dur, "s": series,
                 "k": norm(series), "f": (1 if episode else 0) | (2 if teaser else 0)}
            if ep is not None:
                o["e"] = ep
            new_rows.append(o)
            kept += 1
        if e["cat"] == "Dramas":
            got = {o["i"] for o in new_rows}
            merged = new_rows + [v for v in prev_by_ch.get(cid, []) if v["i"] not in got and v.get("d", 0) >= DRAMA_MIN_SEC]
            merged.sort(key=lambda o: o["p"], reverse=True)
            new_rows = merged[:KEEP_DRAMA]
            if rows:
                scan_mark[cid] = max(scan_mark.get(cid, 0), max(ts_ms(r[1]) for r in rows))
        videos.extend(new_rows)
        thumb = info["snippet"]["thumbnails"].get("default", {}).get("url", "")
        channels.append({"id": cid, "name": e["name"], "title": info["snippet"]["title"], "thumb": thumb, "cat": e["cat"], "subs": int(info["statistics"].get("subscriberCount", 0))})
        print(f"{e['name']}: {kept} videos")
    if not channels:
        sys.exit("nothing resolved - refusing to publish an empty catalogue")
    out = {"v": 1, "t": int(time.time() * 1000), "channels": channels, "videos": videos, "scan": scan_mark}
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    print("wrote", OUT, len(videos), "videos", os.path.getsize(OUT) // 1024, "KB")


if __name__ == "__main__":
    main()
