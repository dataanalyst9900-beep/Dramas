package com.mytv.data

data class Channel(
    val id: String,
    val title: String,
    val thumb: String?,
    val isPlaylist: Boolean = false,
    val category: String = "Dramas",
    val useVpn: Boolean = false,
)

val CATEGORIES = listOf("Dramas", "News", "Cartoons", "Movies", "Punjabi", "Sports", "Vloggers", "Shows", "Music", "Other")

data class Video(
    val id: String,
    val channelId: String,
    val title: String,
    val published: Long,
    val series: String,
    val seriesKey: String,
    val episode: Int?,
    val isEpisode: Boolean,
    val isTeaser: Boolean = false,
    val durationSec: Long = 0,
) {
    val thumb: String get() = "https://i.ytimg.com/vi/$id/mqdefault.jpg"
    val bigThumb: String get() = "https://i.ytimg.com/vi/$id/sddefault.jpg"
    /** True 16:9 full-HD artwork (no black bars); not every video has one, so callers fall back to [bigThumb]. */
    val hdThumb: String get() = "https://i.ytimg.com/vi/$id/maxresdefault.jpg"
    val groupKey: String get() = "$channelId|$seriesKey"

    companion object {
        /** Rebuilds a saved video without re-running the title parser (that was the slow part of startup). */
        fun restore(id: String, channelId: String, title: String, published: Long, durationSec: Long,
                    series: String, seriesKey: String, episode: Int?, isEpisode: Boolean, isTeaser: Boolean) =
            Video(id, channelId, title, published, series, seriesKey, episode, isEpisode, isTeaser, durationSec)

        fun create(id: String, channelId: String, title: String, published: Long, durationSec: Long = 0): Video {
            val p = EpisodeParser.parse(title)
            // a real episode runs 30+ minutes; anything shorter is a teaser / promo clip
            val short = durationSec in 1 until MIN_EPISODE_SEC
            val teaser = p.isTeaser || (short && p.isEpisode)
            val episode = p.episode
            return Video(
                id = id,
                channelId = channelId,
                title = title,
                published = published,
                series = p.series,
                seriesKey = p.series.lowercase().filter { it.isLetterOrDigit() },
                episode = episode,
                isEpisode = p.isEpisode && !short,
                isTeaser = teaser,
                durationSec = durationSec,
            )
        }
    }
}

const val MIN_EPISODE_SEC = 30 * 60L

data class Progress(val pos: Long, val dur: Long, val updated: Long) {
    val fraction: Float get() = if (dur <= 0) 0f else (pos.toFloat() / dur).coerceIn(0f, 1f)
    val watched: Boolean get() = fraction >= 0.9f
}

/** One drama = all episodes of the same title from one channel, sorted by episode number. */
data class Series(
    val key: String,
    val title: String,
    val channelId: String,
    val episodes: List<Video>,
    val teasers: Map<Int, Video> = emptyMap(),
) {
    val latestPublished: Long = episodes.maxOf { it.published }
    val newest: Video get() = episodes.last()
    val first: Video get() = episodes.first()
    val thumb: String get() = episodes.last().thumb
    val bigThumb: String get() = episodes.last().bigThumb
}

/** The teaser for the episode that follows [v], if the channel uploaded one. */
fun Series.teaserAfter(v: Video): Video? = v.episode?.let { teasers[it + 1] }

fun buildSeries(videos: List<Video>): List<Series> {
    val teaserGroups = videos.filter { it.isTeaser }.groupBy { it.groupKey }
    return videos.filter { it.isEpisode && it.episode != null }
        .groupBy { it.groupKey }
        .map { (key, list) ->
            val sorted = list
                .sortedWith(compareBy<Video>({ it.episode }, { it.published }))
                .distinctBy { it.episode }
            val title = list.groupingBy { it.series }.eachCount().maxByOrNull { it.value }!!.key
            val tl = teaserGroups[key].orEmpty().sortedBy { it.published }
            val teasers = LinkedHashMap<Int, Video>()
            tl.filter { it.episode != null }.forEach { teasers.putIfAbsent(it.episode!!, it) }
            // teaser titled without a number ("Next episode promo"): it previews the episode after the latest one uploaded before it
            tl.filter { it.episode == null }.forEach { t ->
                val last = sorted.filter { it.published <= t.published }.maxByOrNull { it.published } ?: return@forEach
                teasers.putIfAbsent(last.episode!! + 1, t)
            }
            Series(key, title, list.first().channelId, sorted, teasers)
        }
        .sortedByDescending { it.latestPublished }
}

/** Which episode should "Play / Resume" start? Returns the episode and whether the user has history. */
fun Series.resumeTarget(progress: Map<String, Progress>): Pair<Video, Boolean> {
    val last = episodes.filter { progress[it.id] != null }.maxByOrNull { progress[it.id]!!.updated }
        ?: return first to false
    val p = progress[last.id]!!
    if (p.watched) {
        val idx = episodes.indexOf(last)
        return if (idx + 1 < episodes.size) episodes[idx + 1] to true else last to true
    }
    return last to true
}

/** Only channels filed under "Dramas" are grouped into series by episode number. */
fun dramaSeries(channels: List<Channel>, videos: List<Video>): List<Series> {
    val ids = channels.filter { it.category == "Dramas" }.map { it.id }.toSet()
    return buildSeries(videos.filter { it.channelId in ids })
}

/** Episodes released after the last one watched (or after the drama was added to My List); 0 when it isn't followed. */
/** True once the newest episode has been watched to the end: the drama is finished for now (it reappears when another episode is uploaded). */
fun Series.finished(progress: Map<String, Progress>): Boolean = episodes.isNotEmpty() && progress[episodes.last().id]?.watched == true

/**
 * Unwatched new episodes, for the red mark on a tile. A drama you follow counts everything after the last episode you
 * opened; one you don't follow counts episodes uploaded in the last 3 days.
 */
fun Series.newMark(progress: Map<String, Progress>, seen: Map<String, Int>): Int {
    val followed = newEpisodes(progress, seen)
    if (episodes.any { progress[it.id] != null } || key in seen) return followed
    val cutoff = System.currentTimeMillis() - 3L * 86_400_000L
    return episodes.count { it.published >= cutoff && progress[it.id]?.watched != true }
}

fun Series.newEpisodes(progress: Map<String, Progress>, seen: Map<String, Int>): Int {
    val lastWatched = episodes.filter { progress[it.id] != null }.maxOfOrNull { it.episode ?: 0 }
    val base = lastWatched ?: seen[key] ?: return 0
    return episodes.count { (it.episode ?: 0) > base }
}

/** Phone-shaped uploads (Shorts and other vertical clips): they fill half of a TV screen, so the Vlogs tab skips them. */
fun Video.isVertical(): Boolean = durationSec in 1..190 || title.contains("#short", ignoreCase = true)
