package com.rokuro3.tadoku.data

/** タグの行を外した本文と、読み取ったタグ */
data class TaggedText(val body: String, val series: String, val genre: String)

object TextUtil {
    private val wordRegex = Regex("[A-Za-z]+(?:['’\\-][A-Za-z]+)*")

    fun countWords(text: String): Int = wordRegex.findAll(text).count()

    /**
     * テキストを段落に分ける。
     * 空行区切りがあればそれを段落とし、段落内の改行（ハードラップ）は空白にする。
     * 空行がない場合は1行を1段落とする。
     */
    fun splitParagraphs(raw: String): List<String> {
        val text = raw.replace("\r\n", "\n").replace('\r', '\n').trimStart('﻿')
        val blocks = text.split(Regex("\\n\\s*\\n"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val paras = if (blocks.size <= 1) {
            text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        } else {
            blocks.map { it.replace(Regex("\\s*\\n\\s*"), " ") }
        }
        return paras.ifEmpty { listOf("") }
    }

    private fun isWordChar(c: Char) = c.isLetter() || c == '\'' || c == '’' || c == '-'

    /** offset の位置にある単語（前後の記号は除く） */
    fun wordAt(text: String, offset: Int): String? {
        if (text.isEmpty()) return null
        var i = offset.coerceIn(0, text.length - 1)
        if (!isWordChar(text[i]) && i > 0 && isWordChar(text[i - 1])) i -= 1
        if (!isWordChar(text[i])) return null
        var s = i
        var e = i
        while (s > 0 && isWordChar(text[s - 1])) s--
        while (e < text.length - 1 && isWordChar(text[e + 1])) e++
        val w = text.substring(s, e + 1).trim('\'', '’', '-')
        return w.ifEmpty { null }
    }

    /** offset を含む文 */
    fun sentenceAt(text: String, offset: Int): String {
        if (text.isEmpty()) return ""
        val o = offset.coerceIn(0, text.length - 1)
        val enders = setOf('.', '!', '?')
        var s = o
        while (s > 0) {
            val c = text[s - 1]
            if (c in enders && (s >= text.length || text[s].isWhitespace() || text[s] == '"' || text[s] == '”')) break
            s--
        }
        var e = o
        while (e < text.length && text[e] !in enders) e++
        // 閉じ引用符まで含める
        e = (e + 1).coerceAtMost(text.length)
        while (e < text.length && (text[e] == '"' || text[e] == '”' || text[e] == '\'' || text[e] == '’')) e++
        return text.substring(s, e).trim()
    }

    /** 1行目が短ければタイトルとみなして分ける（AIに作ってもらった英文用） */
    fun splitTitle(text: String, fallback: String): Pair<String, String> {
        val lines = text.trim().lines()
        val first = lines.firstOrNull()?.trim()?.trim('#', '*', ' ') ?: ""
        return if (first.isNotEmpty() && first.length <= 80 && lines.size > 2)
            first to lines.drop(1).joinToString("\n").trim()
        else fallback to text
    }

    private val tagRegex = Regex("^(作品|ジャンル)\\s*[:：]\\s*(.*)$")

    /**
     * 本文の先頭にあるタグの行（「作品: 銀河鉄道の夜」「ジャンル: 文学」）を読み取り、本文から外す。
     * タグの行がなければ、本文はそのまま返す。
     */
    fun splitTags(body: String): TaggedText {
        val lines = body.trimStart('\uFEFF').trimStart().lines()
        val tags = lines.map { tagRegex.find(it.trim()) }.takeWhile { it != null }.filterNotNull()
        if (tags.isEmpty()) return TaggedText(body, "", "")
        fun value(key: String) = tags.firstOrNull { it.groupValues[1] == key }?.groupValues?.get(2)?.trim() ?: ""
        return TaggedText(lines.drop(tags.size).joinToString("\n").trim(), value("作品"), value("ジャンル"))
    }

    private val chunkRegex = Regex("\\d+|\\D+")

    /** 数字を数として比べる並べ方（「第2話」を「第10話」より前にする） */
    val naturalOrder: Comparator<String> = Comparator { a, b ->
        val x = chunkRegex.findAll(a).map { it.value }.toList()
        val y = chunkRegex.findAll(b).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val m = x[i].toBigIntegerOrNull()
            val n = y[i].toBigIntegerOrNull()
            val c = if (m != null && n != null) m.compareTo(n) else x[i].compareTo(y[i], ignoreCase = true)
            if (c != 0) return@Comparator c
        }
        x.size - y.size
    }
}
