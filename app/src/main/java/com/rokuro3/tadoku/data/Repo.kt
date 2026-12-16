package com.rokuro3.tadoku.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.UUID

/**
 * アプリの全データ。本文は files/books/<id>.txt、
 * それ以外（本の一覧・日別の記録・単語帳・設定）は files/state.json に保存する。
 */
object Repo {
    private lateinit var dir: File
    private val stateFile get() = File(dir, "state.json")
    private val booksDir get() = File(dir, "books").apply { mkdirs() }

    val books = mutableStateListOf<Book>()
    val logs = mutableStateMapOf<String, DayLog>()
    val vocab = mutableStateListOf<VocabEntry>()
    var dailyGoal by mutableIntStateOf(3000)
        private set

    fun today(): String = LocalDate.now().toString()

    fun init(context: Context) {
        if (::dir.isInitialized) return
        dir = context.filesDir
        load()
    }

    // ---------- 本 ----------

    fun addBook(title: String, text: String): Book {
        val id = UUID.randomUUID().toString()
        File(booksDir, "$id.txt").writeText(text)
        val book = Book(
            id = id, title = title.ifBlank { "無題" }, totalWords = TextUtil.countWords(text),
            level = Level.textLevel(text),
        )
        books.add(0, book)
        save()
        return book
    }

    fun bookText(id: String): String =
        File(booksDir, "$id.txt").takeIf { it.exists() }?.readText() ?: ""

    fun book(id: String): Book? = books.firstOrNull { it.id == id }

    private fun update(id: String, f: (Book) -> Book) {
        val i = books.indexOfFirst { it.id == id }
        if (i >= 0) {
            books[i] = f(books[i])
            save()
        }
    }

    /**
     * 読み進めた位置を記録する。
     * これまで読んだ所より先に進んだ分だけを今日の語数に足す。
     * 最後まで読んだら読了にして true を返す。
     */
    /** 本ごとの「最後に読み進めた時刻」（読む速さの計算用。保存はしない） */
    private val lastProgressAt = mutableMapOf<String, Long>()

    /** 本を開いた時刻を記録（ここから読書時間を数える） */
    fun startSession(id: String) {
        lastProgressAt[id] = System.currentTimeMillis()
    }

    fun recordProgress(id: String, position: Int, wordsReadNow: Int): Boolean {
        val b = book(id) ?: return false
        val now = wordsReadNow.coerceAtMost(b.totalWords)
        val delta = now - b.wordsRead
        var justFinished = false
        // 読んだ時間：前回読み進めてからの時間。長すぎる（手を止めていた）ときは数えない
        val t = System.currentTimeMillis()
        var addMillis = 0L
        var addWords = 0
        if (delta > 0) {
            lastProgressAt[id]?.let { last ->
                val gap = t - last
                val cap = maxOf(120_000L, delta * 60_000L / 40)   // 1分40語より遅いなら放置とみなす
                if (gap in 1..cap) { addMillis = gap; addWords = delta }
            }
            lastProgressAt[id] = t
        }
        update(id) { old ->
            var nb = old.copy(position = position, lastReadAt = System.currentTimeMillis())
            // その日はじめて読んだら、読み始めた位置を覚えておく
            if (old.todayDate != today()) nb = nb.copy(todayDate = today(), todayStart = old.position)
            if (delta > 0) {
                nb = nb.copy(wordsRead = now, readMillis = old.readMillis + addMillis, timedWords = old.timedWords + addWords)
                if (nb.status == BookStatus.UNREAD) nb = nb.copy(status = BookStatus.READING)
                if (now >= old.totalWords && old.status != BookStatus.FINISHED) {
                    nb = nb.copy(
                        status = BookStatus.FINISHED,
                        finishCount = old.finishCount + 1,
                        finishedOn = today(),
                    )
                    justFinished = true
                }
            }
            nb
        }
        if (delta > 0) addToToday(words = delta, finished = if (justFinished) 1 else 0)
        return justFinished
    }

    /** 手動で状態を変える（本棚のメニューから） */
    fun setStatus(id: String, status: BookStatus) {
        val b = book(id) ?: return
        when (status) {
            BookStatus.FINISHED -> if (b.status != BookStatus.FINISHED) {
                val remaining = b.totalWords - b.wordsRead
                update(id) {
                    it.copy(status = status, wordsRead = it.totalWords, finishCount = it.finishCount + 1, finishedOn = today())
                }
                addToToday(words = remaining.coerceAtLeast(0), finished = 1)
            }
            BookStatus.READING -> update(id) { it.copy(status = status) }
            BookStatus.UNREAD -> update(id) { it.copy(status = status, wordsRead = 0, position = 0) }
        }
    }

    /** 再読：位置を最初に戻し、もう一度語数を数えられるようにする（読了回数は残す） */
    fun reread(id: String) = update(id) {
        it.copy(status = BookStatus.READING, wordsRead = 0, position = 0)
    }

    fun setFeeling(id: String, feeling: Int) = update(id) { it.copy(feeling = feeling) }

    fun setManualLevel(id: String, level: Int) = update(id) { it.copy(levelManual = level) }

    /** レベル未計算の本（以前に追加した本）を計算する。時間がかかるので裏で呼ぶ */
    fun ensureLevels() {
        books.filter { it.level == 0 }.map { it.id }.forEach { id ->
            val lv = Level.textLevel(bookText(id))
            update(id) { it.copy(level = lv) }
        }
    }

    fun rename(id: String, title: String) = update(id) { it.copy(title = title.ifBlank { it.title }) }

    fun countLookup(id: String) = update(id) { it.copy(lookups = it.lookups + 1) }

    fun deleteBook(id: String) {
        books.removeAll { it.id == id }
        File(booksDir, "$id.txt").delete()
        save()
    }

    // ---------- 記録 ----------

    private fun addToToday(words: Int, finished: Int) {
        val d = today()
        val old = logs[d] ?: DayLog(d)
        logs[d] = old.copy(words = old.words + words, booksFinished = old.booksFinished + finished)
        save()
    }

    /** ほかの端末の記録（共有フォルダから読み込んだもの）。合計にはこれも含める */
    val others = mutableStateMapOf<String, RemoteLog>()

    fun ownWordsOn(date: String) = logs[date]?.words ?: 0
    fun wordsOn(date: String) = ownWordsOn(date) + others.values.sumOf { it.days[date]?.words ?: 0 }
    fun wordsInMonth(prefix: String) =
        (logs.values.asSequence() + others.values.asSequence().flatMap { it.days.values.asSequence() })
            .filter { it.date.startsWith(prefix) }.sumOf { it.words }
    val ownTotalWords get() = logs.values.sumOf { it.words }
    val totalWords get() = ownTotalWords + others.values.sumOf { r -> r.days.values.sumOf { it.words } }
    val totalFinished get() = books.sumOf { it.finishCount } + others.values.sumOf { r -> r.days.values.sumOf { it.booksFinished } }

    /** 今日（または昨日）から遡って、1語以上読んだ日が何日続いているか */
    fun streak(): Int {
        var d = LocalDate.now()
        if (wordsOn(d.toString()) == 0) d = d.minusDays(1)
        var n = 0
        while (wordsOn(d.toString()) > 0) {
            n++
            d = d.minusDays(1)
        }
        return n
    }

    fun changeGoal(goal: Int) {
        dailyGoal = goal.coerceIn(500, 50000)
        save()
    }

    // ---------- 単語帳 ----------

    fun addVocab(word: String, meaning: String, context: String, bookTitle: String) {
        if (vocab.any { it.word.equals(word, ignoreCase = true) && it.context == context }) return
        vocab.add(0, VocabEntry(UUID.randomUUID().toString(), word, meaning, context, bookTitle, today()))
        save()
    }

    fun deleteVocab(id: String) {
        vocab.removeAll { it.id == id }
        save()
    }

    // ---------- Markdown（Obsidian などに貼る用） ----------

    fun logMarkdown(): String = buildString {
        appendLine("## 多読の記録")
        appendLine()
        appendLine("- 総語数: ${"%,d".format(totalWords)} 語")
        appendLine("- 読了: $totalFinished 冊")
        appendLine()
        appendLine("| 日付 | 語数 | 読了 |")
        appendLine("|---|---:|---:|")
        logs.values.sortedByDescending { it.date }.forEach {
            appendLine("| ${it.date} | ${it.words} | ${it.booksFinished} |")
        }
        appendLine()
        appendLine("### 本")
        books.forEach {
            val pct = (it.progress * 100).toInt()
            appendLine("- ${it.title}（${it.totalWords}語）: ${it.status.label} $pct%" +
                (if (it.finishCount > 1) "・${it.finishCount}回読了" else "") +
                (if (it.finishedOn != null) "・読了日 ${it.finishedOn}" else ""))
        }
    }

    fun vocabMarkdown(): String = buildString {
        appendLine("## 単語帳")
        appendLine()
        vocab.forEach {
            appendLine("- **${it.word}** — ${it.meaning}")
            appendLine("  - ${it.context}（${it.bookTitle}, ${it.date}）")
        }
    }

    // ---------- 保存・読み込み ----------

    private fun save() {
        val root = JSONObject()
        root.put("version", 1)
        root.put("dailyGoal", dailyGoal)
        root.put("books", JSONArray().apply {
            books.forEach { b ->
                put(JSONObject().apply {
                    put("id", b.id); put("title", b.title); put("totalWords", b.totalWords)
                    put("position", b.position); put("wordsRead", b.wordsRead)
                    put("status", b.status.name); put("finishCount", b.finishCount)
                    put("lookups", b.lookups); put("addedAt", b.addedAt)
                    put("lastReadAt", b.lastReadAt); put("finishedOn", b.finishedOn ?: "")
                    put("todayDate", b.todayDate ?: ""); put("todayStart", b.todayStart)
                    put("level", b.level); put("levelManual", b.levelManual)
                    put("readMillis", b.readMillis); put("timedWords", b.timedWords); put("feeling", b.feeling)
                })
            }
        })
        root.put("logs", JSONArray().apply {
            logs.values.forEach { l ->
                put(JSONObject().apply {
                    put("date", l.date); put("words", l.words); put("booksFinished", l.booksFinished)
                })
            }
        })
        root.put("vocab", JSONArray().apply {
            vocab.forEach { v ->
                put(JSONObject().apply {
                    put("id", v.id); put("word", v.word); put("meaning", v.meaning)
                    put("context", v.context); put("bookTitle", v.bookTitle); put("date", v.date)
                })
            }
        })
        // 書きかけで壊れないよう、一時ファイルに書いてから置き換える
        val tmp = File(dir, "state.json.tmp")
        tmp.writeText(root.toString())
        tmp.renameTo(stateFile)
    }

    private fun load() {
        val f = stateFile
        if (!f.exists()) return
        val root = try { JSONObject(f.readText()) } catch (e: Exception) { return }
        dailyGoal = root.optInt("dailyGoal", 3000)
        root.optJSONArray("books")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                books.add(
                    Book(
                        id = o.getString("id"),
                        title = o.optString("title"),
                        totalWords = o.optInt("totalWords"),
                        position = o.optInt("position"),
                        wordsRead = o.optInt("wordsRead"),
                        status = runCatching { BookStatus.valueOf(o.optString("status")) }.getOrDefault(BookStatus.UNREAD),
                        finishCount = o.optInt("finishCount"),
                        lookups = o.optInt("lookups"),
                        addedAt = o.optLong("addedAt"),
                        lastReadAt = o.optLong("lastReadAt"),
                        finishedOn = o.optString("finishedOn").ifEmpty { null },
                        todayDate = o.optString("todayDate").ifEmpty { null },
                        todayStart = o.optInt("todayStart"),
                        level = o.optInt("level"),
                        levelManual = o.optInt("levelManual"),
                        readMillis = o.optLong("readMillis"),
                        timedWords = o.optInt("timedWords"),
                        feeling = o.optInt("feeling"),
                    )
                )
            }
        }
        root.optJSONArray("logs")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val d = o.getString("date")
                logs[d] = DayLog(d, o.optInt("words"), o.optInt("booksFinished"))
            }
        }
        root.optJSONArray("vocab")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                vocab.add(
                    VocabEntry(
                        o.getString("id"), o.optString("word"), o.optString("meaning"),
                        o.optString("context"), o.optString("bookTitle"), o.optString("date"),
                    )
                )
            }
        }
    }
}
