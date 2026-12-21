package com.rokuro3.tadoku.data

/**
 * 英和辞書（EJDict-hand、パブリックドメイン）を引く。Android に依存しない部分。
 *
 * 辞書の1行は「見出し語[,異表記...]<TAB>意味1 / 意味2 / ...」。
 * 見出しに無い活用形（stopped, cities, making など）は、もとの形を推測して引く。
 * went → 「goの過去」のように別の語を指している項目は、その語（go）も一緒に出す。
 */
class EjDict(lines: Sequence<String>, private val rank: (String) -> Int = { 0 }) {

    /** 辞書の1項目 */
    data class Entry(val headword: String, val pron: String?, val senses: List<String>)

    /** 引いた結果。base は見出しに無い活用形から推測したもとの形（stopped → stop） */
    data class Result(val entries: List<Entry>, val base: String?)

    // 小文字の見出し語 → その行（大文字小文字違いで複数ありうる）
    private val index = HashMap<String, MutableList<String>>(60_000)

    init {
        for (line in lines) {
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            for (h in line.substring(0, tab).split(',')) {
                val k = h.trim().lowercase()
                if (k.isNotEmpty()) index.getOrPut(k) { ArrayList(1) }.add(line)
            }
        }
    }

    val size: Int get() = index.size

    fun lookup(raw: String): Result? {
        val word = raw.trim().replace('’', '\'').trim('\'', '-')
        if (word.isEmpty()) return null
        val lower = word.lowercase()
        val out = LinkedHashMap<String, Entry>() // 行 → 項目（重複を除く）
        var guessed: String? = null

        fun addLine(line: String, query: String) {
            if (line in out) return
            out[line] = parse(line, query)
        }

        val exact = find(word)
        exact.forEach { addLine(it, word) }

        // 所有格（Tom's）や -'s を外す
        if (out.isEmpty() && (lower.endsWith("'s"))) {
            val base = word.dropLast(2)
            find(base).forEach { addLine(it, base) }
        }

        // 見出しに無ければ、活用形からもとの形を推測する
        // （running, making のように見出しがあるときは推測しない。evening→even のような誤りを避ける）
        val base = if (out.isEmpty()) guessBase(lower) else null
        if (base != null && base != lower) {
            val before = out.size
            find(base).forEach { addLine(it, base) }
            if (out.size > before) guessed = base
        }

        // 「goの過去」「childの複数形」「=them」のように別の語を指している項目は、その語も出す
        for (e in out.values.toList()) {
            for (ref in references(e)) {
                if (ref.lowercase() == lower) continue
                find(ref).forEach { addLine(it, ref) }
            }
        }

        if (out.isEmpty()) return null
        return Result(out.values.toList().take(4), guessed)
    }

    /** 大文字小文字を区別して、ちょうど合う見出しを先に返す */
    private fun find(w: String): List<String> {
        val hits = index[w.lowercase()] ?: return emptyList()
        if (hits.size <= 1) return hits
        val exact = hits.filter { line -> line.substring(0, line.indexOf('\t')).split(',').any { it.trim() == w } }
        val rest = hits - exact.toSet()
        // 文頭の大文字（The など）のときは小文字の見出しを先に
        val lowerFirst = rest.sortedBy { line -> if (line[0].isLowerCase()) 0 else 1 }
        return (exact + lowerFirst).distinct()
    }

    private fun has(w: String) = w.length >= 2 && index.containsKey(w)

    /**
     * 活用形（-s, -es, -ies, -ed, -ing, -er, -est, -ly）から、辞書にあるもとの形を探す。
     * 候補が複数あるときは、よく使われる単語（頻度順位が上）を選ぶ。
     */
    fun guessBase(w: String): String? {
        val cands = ArrayList<String>()
        fun add(b: String) { if (b.length >= 3 || b in SHORT_OK) if (has(b)) cands.add(b) }
        fun undouble(stem: String) {
            if (stem.length >= 3 && stem[stem.length - 1] == stem[stem.length - 2] && stem.last() !in "aeiouwy")
                add(stem.dropLast(1))
        }
        when {
            w.endsWith("ied") && w.length > 4 -> add(w.dropLast(3) + "y")
            w.endsWith("ed") && w.length > 3 -> {
                val stem = w.dropLast(2)
                add(stem + "e"); add(stem); undouble(stem)
            }
            w.endsWith("ying") && w.length > 5 -> { add(w.dropLast(4) + "ie"); add(w.dropLast(3)) }
            w.endsWith("ing") && w.length > 4 -> {
                val stem = w.dropLast(3)
                add(stem + "e"); add(stem); undouble(stem)
            }
        }
        run {
            when {
                w.endsWith("ies") && w.length > 4 -> add(w.dropLast(3) + "y")
                w.endsWith("ves") && w.length > 4 -> { add(w.dropLast(3) + "f"); add(w.dropLast(3) + "fe") }
                w.endsWith("es") && w.length > 3 -> { add(w.dropLast(2)); add(w.dropLast(1)) }
                w.endsWith("s") && !w.endsWith("ss") && w.length > 3 -> add(w.dropLast(1))
            }
            when {
                w.endsWith("iest") && w.length > 5 -> add(w.dropLast(4) + "y")
                w.endsWith("est") && w.length > 4 -> { val s = w.dropLast(3); add(s + "e"); add(s); undouble(s) }
                w.endsWith("ier") && w.length > 4 -> add(w.dropLast(3) + "y")
                w.endsWith("er") && w.length > 3 -> { val s = w.dropLast(2); add(s + "e"); add(s); undouble(s) }
            }
            when {
                w.endsWith("ily") && w.length > 4 -> add(w.dropLast(3) + "y")
                w.endsWith("ly") && w.length > 4 -> add(w.dropLast(2))
            }
        }
        if (cands.isEmpty()) return null
        // よく使われる語を優先（同じなら規則の順）
        return cands.withIndex().minWith(compareBy({ rank(it.value) }, { it.index })).value
    }

    /** 「goの過去」「childの複数形」「=them」などが指している語 */
    private fun references(e: Entry): List<String> {
        val refs = ArrayList<String>()
        for (s in e.senses.take(3)) {
            REF.findAll(s).forEach { refs.add(it.groupValues[1]) }
            // 'em → =them のように、意味が「=別の語」だけの項目
            if (e.senses.size == 1) EQ.find(s)?.let { refs.add(it.groupValues[1]) }
        }
        return refs.distinct().take(2)
    }

    private fun parse(line: String, query: String): Entry {
        val tab = line.indexOf('\t')
        val heads = line.substring(0, tab).split(',').map { it.trim() }
        val head = heads.firstOrNull { it.equals(query, ignoreCase = true) } ?: heads.first()
        var pron: String? = null
        val senses = line.substring(tab + 1).split(" / ").mapNotNull { s0 ->
            var s = s0
            PRON.find(s)?.let { m ->
                if (pron == null) pron = m.groupValues[1].trim()
                s = s.removeRange(m.range)
            }
            s.trim().ifEmpty { null }
        }
        return Entry(head, pron, senses)
    }

    companion object {
        private val PRON = Regex("【([^】]*)】")
        private val REF = Regex("([A-Za-z][A-Za-z'\\-]*)の(?:過去分詞|過去|複数形|現在分詞|三人称|比較級|最上級|古形)")
        private val EQ = Regex("^=\\s*([A-Za-z][A-Za-z'\\-]*)")
        private val SHORT_OK = setOf("be", "do", "go", "up", "ox")

        /** 『』（大事な意味の印）を外し、品詞などの《》を除いた短い訳。単語帳用 */
        fun plain(sense: String): String =
            sense.replace(Regex("《[^》]*》"), "").replace("『", "").replace("』", "").trim()

        /** 単語帳に入れる短い訳（最初の数個の意味） */
        fun shortMeaning(r: Result, max: Int = 3): String {
            val parts = r.entries.flatMap { e -> e.senses.map { plain(it) } }.filter { it.isNotEmpty() }.distinct()
            val s = parts.take(max).joinToString(" / ")
            return if (s.length > 90) s.take(90) + "…" else s
        }
    }
}
