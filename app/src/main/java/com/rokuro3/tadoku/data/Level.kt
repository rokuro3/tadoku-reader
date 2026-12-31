package com.rokuro3.tadoku.data

import android.content.Context
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ln
import kotlin.math.roundToInt

/** 本ごとの読み方の判定 */
enum class Fit(val label: String) {
    SMOOTH("スムーズ"),
    SOME("ややつっかえ"),
    HARD("難しい"),
    ABANDONED("中断"),
}

data class Estimate(val score: Int, val books: Int)

/** 推定スコアの移り変わりの1点（その日までに読んだ本で計算した値） */
data class LevelPoint(val date: LocalDate, val score: Int, val books: Int)

/**
 * 本の難しさ（TOEIC相当）の推定と、読み方からの実力の推定。
 * すべて端末内で計算する目安。
 */
object Level {
    private var ranks: Map<String, Int> = emptyMap()
    private const val UNKNOWN = 40_000
    private val token = Regex("[A-Za-z]+(?:['’][A-Za-z]+)*")

    /** 英単語の頻度順位リスト（assets/freq_en.txt。上ほどよく使われる単語） */
    fun init(context: Context) {
        if (ranks.isNotEmpty()) return
        val m = HashMap<String, Int>(32_000)
        context.assets.open("freq_en.txt").bufferedReader().useLines { lines ->
            lines.forEachIndexed { i, w -> if (w.isNotBlank()) m[w.trim()] = i + 1 }
        }
        ranks = m
    }

    private fun rankOf(w: String): Int = ranks[w] ?: ranks[w.substringBefore('\'')] ?: UNKNOWN

    /** 単語の頻度順位（小さいほどよく使われる。知らない語は 40000） */
    fun rank(w: String): Int = ranks[w] ?: UNKNOWN

    // 「異なり語の85%がわかるのに必要な語彙の順位」→ TOEIC相当の点数
    private val table = listOf(
        1000 to 300, 2000 to 400, 3000 to 500, 4500 to 600,
        6500 to 730, 10000 to 850, 20000 to 950, 40000 to 990,
    )

    private fun interp(v: Int): Int {
        if (v <= table.first().first) return table.first().second
        for (k in 1 until table.size) {
            val (a, x) = table[k - 1]
            val (b, y) = table[k]
            if (v <= b) return (x + (y - x) * (v - a).toDouble() / (b - a)).roundToInt()
        }
        return 990
    }

    /**
     * 本文の難しさを TOEIC 相当の点数で返す（目安）。
     * 300語ごとの区切りで「出てくる単語（重複なし）の85%をカバーする語彙順位」を出し、その中央値を使う。
     * 文の長さでも少し補正する。固有名詞（文中の大文字始まり）は除く。
     */
    fun textLevel(text: String): Int {
        if (ranks.isEmpty()) return 0
        val words = ArrayList<String>()
        var sentences = 0
        var lastEnd = 0
        for (m in token.findAll(text)) {
            val before = text.substring(lastEnd, m.range.first)
            lastEnd = m.range.last + 1
            // 直前の記号（間が空白だけなら前の単語の続き＝文の途中）
            val prevChar = before.trimEnd().lastOrNull() ?: if (words.isEmpty() && sentences == 0) null else 'a'
            val sentenceStart = prevChar == null || prevChar in ".!?\"“”"
            if (before.any { it == '.' || it == '!' || it == '?' }) sentences++
            val w = m.value
            if (w[0].isUpperCase() && !sentenceStart && w != "I") continue
            words.add(w.lowercase().replace('’', '\''))
        }
        if (words.size < 30) return 0
        val windows = words.chunked(300).filter { it.size >= 100 }.ifEmpty { listOf(words) }
        val vs = windows.map { win ->
            val r = win.toSet().map(::rankOf).sorted()
            r[((r.size * 0.85).toInt() - 1).coerceIn(0, r.size - 1)]
        }.sorted()
        val v = vs[vs.size / 2]
        val avgLen = words.size.toDouble() / (sentences + 1)
        val adj = ((avgLen - 12) * 4).coerceIn(-50.0, 50.0)
        return (interp(v) + adj).roundToInt().coerceIn(200, 990) / 5 * 5
    }

    // ---------- 読み方から ----------

    /** 表示用：50点刻みに丸める（推定には±100点ほどの誤差がある前提） */
    fun step50(score: Int): Int = ((score + 25) / 50 * 50).coerceIn(200, 990)

    fun bookLevel(b: Book): Int = b.level

    /** 読む速さ（1分あたりの語数）。300語以上の計測がないと null */
    fun wpm(b: Book): Int? =
        if (b.timedWords >= 300 && b.readMillis > 0) (b.timedWords / (b.readMillis / 60_000.0)).roundToInt() else null

    /** 1000語あたりの辞書を引いた回数 */
    fun lookupsPer1000(b: Book): Float {
        val words = maxOf(b.wordsRead, b.timedWords, 1)
        return b.lookups * 1000f / words
    }

    fun isAbandoned(b: Book): Boolean =
        b.status == BookStatus.READING && b.wordsRead >= 200 && b.progress < 0.9f &&
            System.currentTimeMillis() - b.lastReadAt > 14L * 24 * 3600 * 1000

    /** 数字（速さと辞書の回数）だけで見た判定 */
    fun measuredFit(b: Book): Fit? {
        val w = wpm(b) ?: return null
        val lk = lookupsPer1000(b)
        return when {
            w >= 150 && lk <= 3f -> Fit.SMOOTH
            w < 90 || lk > 10f -> Fit.HARD
            else -> Fit.SOME
        }
    }

    /**
     * 読み方の判定。本人の感想があればそれを優先する。
     * やさしい→スムーズ、難しい→難しい、ちょうどいい→数字がスムーズならスムーズ、それ以外はややつっかえ。
     */
    fun fit(b: Book): Fit? {
        val m = measuredFit(b)
        return when (b.feeling) {
            1 -> Fit.SMOOTH
            3 -> Fit.HARD
            2 -> if (m == Fit.SMOOTH) Fit.SMOOTH else Fit.SOME
            else -> if (isAbandoned(b)) Fit.ABANDONED else m
        }
    }

    /**
     * 推定スコア。本ごとに「この読み方なら実力はこのくらい」を出し、読んだ量で重みをつけて平均する。
     * スムーズ：本のレベル＋50、ややつっかえ：±0、難しい：−100、中断：−150
     */
    fun estimate(books: List<Book>): Estimate? {
        var sum = 0.0
        var wsum = 0.0
        var n = 0
        books.forEach { b ->
            val lv = bookLevel(b)
            val f = fit(b) ?: return@forEach
            if (lv <= 0) return@forEach
            val implied = lv + when (f) {
                Fit.SMOOTH -> 50
                Fit.SOME -> 0
                Fit.HARD -> -100
                Fit.ABANDONED -> -150
            }
            val weight = ln(1.0 + maxOf(b.timedWords, b.wordsRead) / 500.0) + 0.5
            sum += implied * weight
            wsum += weight
            n++
        }
        if (n == 0) return null
        return Estimate(((sum / wsum).roundToInt().coerceIn(200, 990)) / 5 * 5, n)
    }

    private fun dateOf(millis: Long): LocalDate =
        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

    /**
     * その本が推定に入るようになった日。
     * 読み終えた本は読了日、中断は最後に読んでから2週間後、それ以外は最後に読んだ日。
     */
    private fun countedOn(b: Book): LocalDate? {
        if (b.feeling == 0 && isAbandoned(b)) return dateOf(b.lastReadAt).plusDays(14)
        b.finishedOn?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.let { return it }
        if (b.lastReadAt > 0) return dateOf(b.lastReadAt)
        return if (b.addedAt > 0) dateOf(b.addedAt) else null
    }

    /**
     * 推定スコアの移り変わり。日ごとの値は保存していないので、
     * 本が推定に入った日ごとに「その日までの本」で estimate を計算し直す。
     * 本ごとの読み方の判定（感想・速さ）は今の記録を使うので、当時の表示とは少しずれることがある。
     * 最後の点は今の推定と同じになる。
     */
    fun history(books: List<Book>, today: LocalDate = LocalDate.now()): List<LevelPoint> {
        val dated = books.mapNotNull { b ->
            if (bookLevel(b) <= 0 || fit(b) == null) return@mapNotNull null
            val d = countedOn(b) ?: return@mapNotNull null
            (if (d.isAfter(today)) today else d) to b
        }
        if (dated.isEmpty()) return emptyList()
        return dated.map { it.first }.distinct().sorted().mapNotNull { day ->
            estimate(dated.filter { !it.first.isAfter(day) }.map { it.second })
                ?.let { LevelPoint(day, it.score, it.books) }
        }
    }

    /** 推定スコアに対して、その本がどうか */
    fun suitability(b: Book, est: Estimate?): String? {
        val lv = bookLevel(b)
        if (est == null || lv <= 0) return null
        val d = lv - est.score
        return when {
            d <= -100 -> "やさしい"
            d <= 30 -> "ちょうどいい"
            d <= 120 -> "少し難しめ"
            else -> "難しい"
        }
    }
}
