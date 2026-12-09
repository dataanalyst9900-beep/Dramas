package com.maaz.dramatv.data

data class Parsed(val series: String, val episode: Int?, val isEpisode: Boolean, val isTeaser: Boolean)

/**
 * Turns a YouTube title such as
 *   "Mere Humsafar Episode 12 | Hania Aamir | Farhan Saeed | ARY Digital"
 *   "Ishq Murshid - Ep 31 - [Eng Sub]"
 *   "Episode 5 | Tere Bin | Yumna Zaidi"
 * into (series = "Mere Humsafar", episode = 12).
 */
object EpisodeParser {
    private val epRegex = Regex(
        "(?i)(?<![a-z])(?:episode|epi|eps|ep)(?![a-z])\\.?\\s*(?:no\\.?)?\\s*[-:#.]?\\s*0*(\\d{1,3})(?!\\d)"
    )
    private val urduRegex = Regex("قسط\\s*(?:نمبر)?\\s*[-:#]?\\s*(\\d{1,3})")
    private val extraRegex = Regex(
        "(?i)\\b(teaser|promo|trailer|ost|making of|behind the scenes|bts|interview|review|reaction|recap|best scenes|highlights|full song|title song|sneak peek|bloopers)\\b"
    )
    // "Episode 13 Teaser" / "Promo" / "Sneak Peek" = preview of episode 13, NOT episode 13 itself
    private val teaserRegex = Regex("(?i)\\b(teaser|promo|preview|sneak peek|trailer)\\b")
    private val splitRegex = Regex("\\s*\\|\\s*|\\s+[-–—•:]\\s+")
    private val bracketRegex = Regex("\\[[^\\]]*\\]|\\([^)]*\\)|【[^】]*】")
    private val hashRegex = Regex("#\\S+")
    private val fullRegex = Regex("(?i)\\bfull\\s+(drama|episode|hd)\\b")
    private val leadRegex = Regex("(?i)^\\s*(new\\s+)?(drama|serial)\\s*[:|\\-–—]\\s*")
    private val tailWordRegex = Regex("(?i)\\s+(2nd\\s+last|second\\s+last|last|final|new|latest|hd)\\s*$")
    private val spaceRegex = Regex("\\s+")
    private val edgeRegex = Regex("^[\\s\\-–—|:•.,]+|[\\s\\-–—|:•.,]+$")

    private fun strip(s: String) = s.replace(edgeRegex, "")

    private fun clean(s0: String): String {
        var s = s0.replace(bracketRegex, " ").replace(hashRegex, " ").replace(teaserRegex, " ")
        s = s.replace(fullRegex, " ").replace(leadRegex, "")
        s = strip(s.replace(spaceRegex, " "))
        s = strip(s.replace(tailWordRegex, ""))
        s = strip(s.replace(tailWordRegex, ""))
        return s
    }

    private fun firstSegment(s: String): String =
        s.split(splitRegex).firstOrNull { clean(it).isNotBlank() } ?: ""

    fun parse(raw: String): Parsed {
        val t = raw.replace('｜', '|').replace(' ', ' ').trim()
        val m = epRegex.find(t) ?: urduRegex.find(t)
        val extra = extraRegex.containsMatchIn(t)
        if (m == null) {
            return Parsed(clean(firstSegment(t)).ifBlank { t }, null, false, teaserRegex.containsMatchIn(t))
        }
        val ep = m.groupValues[1].toIntOrNull()
        var name = clean(firstSegment(t.substring(0, m.range.first)))
        if (name.isBlank()) {
            val after = t.substring(m.range.last + 1).trimStart(' ', '-', '–', '—', '|', ':', '•')
            name = clean(firstSegment(after))
        }
        if (name.isBlank()) name = "Unknown"
        val teaser = ep != null && teaserRegex.containsMatchIn(t)
        return Parsed(name, ep, ep != null && !extra && !teaser, teaser)
    }
}
