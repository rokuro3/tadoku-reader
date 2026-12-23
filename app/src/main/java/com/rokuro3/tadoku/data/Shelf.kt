package com.rokuro3.tadoku.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 本棚のスコア（TOEIC相当、50点刻み）の区切り */
enum class ScoreBand(val label: String, val range: IntRange) {
    LOW("〜400", 1..400),
    MID("450〜500", 401..500),
    HIGH("550〜", 501..Int.MAX_VALUE),
}

/** よく使うジャンル。これ以外の名前も自由に付けられる */
val DEFAULT_GENRES = listOf("文学", "冒険", "自然・科学", "ビジネス")

/** 本棚の絞り込み。本を開いて戻っても残るように、画面の外に置く */
object ShelfFilter {
    var status by mutableStateOf<BookStatus?>(null)
    /** null は「すべて」、"" は「未分類」 */
    var genre by mutableStateOf<String?>(null)
    var series by mutableStateOf<String?>(null)
    var score by mutableStateOf<ScoreBand?>(null)
    var query by mutableStateOf("")
    var bySeries by mutableStateOf(false)

    val active: Boolean
        get() = status != null || genre != null || series != null || score != null || query.isNotBlank()

    fun clear() {
        status = null; genre = null; series = null; score = null; query = ""
    }

    fun matches(b: Book): Boolean {
        val q = query.trim()
        return (status == null || b.status == status) &&
            (genre == null || b.genre == genre) &&
            (series == null || b.series == series) &&
            (score == null || Level.bookLevel(b).let { it > 0 && Level.step50(it) in score!!.range }) &&
            (q.isEmpty() || b.title.contains(q, ignoreCase = true) || b.series.contains(q, ignoreCase = true))
    }
}
