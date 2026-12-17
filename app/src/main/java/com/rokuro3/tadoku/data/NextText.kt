package com.rokuro3.tadoku.data

import java.time.LocalDate
import kotlin.math.roundToInt

/** 次に作る英文のおすすめ構成 */
data class NextPlan(
    val level: Int,          // TOEIC相当（50点刻み）
    val words: Int,          // 長さ（語）
    val vocabRank: Int,      // 単語は「よく使われる上位◯語」まで
    val sentenceLen: Int,    // 1文の平均語数
    val reviewWords: List<String>,  // 単語帳から混ぜる語
    val reason: String,      // なぜこのレベルか
)

/**
 * これまでの記録から、次に Claude などで作ってもらう英文の構成を決める。
 * 多読の考え方（やさしめを大量に）に合わせ、基本は推定レベルより少し下にする。
 */
object NextText {

    fun plan(): NextPlan {
        // 全端末の本で判断する
        val books = Repo.allBooks()
        val est = Level.estimate(books)
        val judged = books.filter { Level.fit(it) != null && Level.bookLevel(it) > 0 }
            .sortedByDescending { it.lastReadAt }
        val recent = judged.take(2).mapNotNull { Level.fit(it) }

        val lastFeeling = judged.firstOrNull()?.feeling ?: 0
        val (level, reason) = when {
            est == null -> 400 to "まだ判定材料がないので、やさしめから始めます"
            lastFeeling == 1 ->
                Level.step50(est.score + 50) to "前の本を「やさしい」と感じたので、推定より50点上げます"
            lastFeeling == 2 ->
                Level.step50(est.score) to "前の本が「ちょうどいい」だったので、推定レベルのままにします"
            lastFeeling == 3 ->
                Level.step50(est.score - 100) to "前の本を「難しい」と感じたので、推定より100点下げます"
            recent.firstOrNull() == Fit.HARD || recent.firstOrNull() == Fit.ABANDONED ->
                Level.step50(est.score - 100) to "最近の本が難しめだったので、推定より100点下げます"
            recent.size == 2 && recent.all { it == Fit.SMOOTH } ->
                Level.step50(est.score) to "最近2冊ともスムーズなので、推定レベルちょうどにします"
            else -> Level.step50(est.score - 50) to "多読はやさしめが基本なので、推定より50点下にします"
        }

        // 長さ：最近よく読んだ日の語数くらい（1日で読み切れる量）
        val today = LocalDate.now()
        val daily = (0..13).map { Repo.wordsOn(today.minusDays(it.toLong()).toString()) }.filter { it > 0 }.sorted()
        val words = if (daily.isEmpty()) 600 else daily[daily.size / 2].coerceIn(300, 3000)

        val review = Repo.allVocab().take(6).map { it.word }

        return NextPlan(
            // 物語は語彙の判定上 300点相当より下には作りにくいので、300点を下限にする
            level = level.coerceAtLeast(300),
            words = (words + 50) / 100 * 100,
            vocabRank = vocabFor(level),
            sentenceLen = sentenceFor(level),
            reviewWords = review,
            reason = reason,
        )
    }

    /** レベル → 使う単語の範囲（Level の換算表の逆） */
    private fun vocabFor(level: Int): Int {
        val t = listOf(300 to 1000, 400 to 2000, 500 to 3000, 600 to 4500, 730 to 6500, 850 to 10000, 950 to 20000)
        if (level <= t.first().first) return 1000
        for (k in 1 until t.size) {
            val (a, x) = t[k - 1]
            val (b, y) = t[k]
            if (level <= b) return ((x + (y - x) * (level - a).toDouble() / (b - a)) / 500).roundToInt() * 500
        }
        return 20000
    }

    private fun sentenceFor(level: Int): Int = (6 + (level - 250) / 50.0).roundToInt().coerceIn(6, 22)

    /** Claude に渡す依頼文 */
    fun prompt(p: NextPlan, topic: String): String = buildString {
        appendLine("英語多読用の読み物を1つ書いてください。")
        appendLine()
        appendLine("- レベル：TOEIC ${p.level}点くらいの学習者が、辞書なしでスムーズに読める英文")
        appendLine("- 長さ：約${p.words}語")
        appendLine("- 単語：よく使われる英単語の上位${"%,d".format(p.vocabRank)}語程度までを中心に。難しい単語は文脈で意味がわかるように")
        appendLine("- 文の長さ：1文あたり平均${p.sentenceLen}語くらい")
        if (topic.isNotBlank()) appendLine("- 内容：$topic")
        else appendLine("- 内容：大人が楽しめる短い物語か、日常・仕事の場面")
        if (p.reviewWords.isNotEmpty()) {
            appendLine("- 次の単語を自然な形で入れてください（復習用）：${p.reviewWords.joinToString(", ")}")
        }
        appendLine()
        appendLine("出力は、1行目に英語のタイトル、2行目から本文だけにしてください。段落の間は空行にしてください。日本語訳や解説、単語リストは書かないでください。")
    }
}
