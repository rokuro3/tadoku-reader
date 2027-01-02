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

    /** 本を追加する。本文の先頭に「作品:」「ジャンル:」の行があれば、分類として読み取る */
    fun addBook(title: String, rawText: String, folder: String = "", file: String = ""): Book {
        val id = UUID.randomUUID().toString()
        val (text, series, genre) = TextUtil.splitTags(rawText)
        File(booksDir, "$id.txt").writeText(text)
        val game = Gamebook.parse(text)
        val book = Book(
            id = id, title = title.ifBlank { "無題" }, totalWords = game?.totalWords ?: TextUtil.countWords(text),
            level = Level.textLevel(game?.plainText ?: text), series = series, genre = genre,
            endingsTotal = game?.endings?.size ?: 0, folder = folder, file = file,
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
            books[i] = stamp(books[i], f(books[i]))
            save()
        }
    }

    /** 状態か読んだ位置が変わったら、変えた時刻を記録する（ほかの端末の状態を写したときは写した時刻のまま） */
    private fun stamp(old: Book, nb: Book): Book {
        val changed = !sameState(old, nb)
        return if (changed && nb.stateAt == old.stateAt) nb.copy(stateAt = System.currentTimeMillis()) else nb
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

    /**
     * ゲームブックの場面を読み終えて、次へ進む（結末なら、その結末を記録する）。
     * 語数は、初めて読んだ場面の分だけ数える。最初の結末を見つけたら読了にする。
     */
    fun playScene(id: String, scene: Scene, newPath: List<String>) {
        val b = book(id) ?: return
        val words = if (scene.id in b.seen) 0 else scene.words
        val now = System.currentTimeMillis()
        val gap = lastProgressAt[id]?.let { now - it } ?: 0L
        val timed = words > 0 && gap in 1..maxOf(120_000L, words * 60_000L / 40)
        lastProgressAt[id] = now
        val firstEnding = scene.ending != null && b.endings.isEmpty()
        update(id) { old ->
            old.copy(
                path = newPath,
                seen = if (words > 0) old.seen + scene.id else old.seen,
                endings = if (scene.ending != null && scene.id !in old.endings) old.endings + scene.id else old.endings,
                wordsRead = (old.wordsRead + words).coerceAtMost(old.totalWords),
                lastReadAt = now,
                readMillis = old.readMillis + if (timed) gap else 0L,
                timedWords = old.timedWords + if (timed) words else 0,
                status = if (firstEnding) BookStatus.FINISHED else if (old.status == BookStatus.UNREAD) BookStatus.READING else old.status,
                finishCount = old.finishCount + if (firstEnding) 1 else 0,
                finishedOn = if (firstEnding) today() else old.finishedOn,
            )
        }
        if (words > 0 || firstEnding) addToToday(words = words, finished = if (firstEnding) 1 else 0)
    }

    fun setPath(id: String, path: List<String>) = update(id) { it.copy(path = path) }

    /** ゲームブックに対応する前の版で、ふつうの本として取り込んだものを直す */
    fun convertGames() {
        books.filter { !it.isGame }.map { it.id }.forEach { id ->
            val text = bookText(id)
            val game = (if (Gamebook.looksLike(text)) Gamebook.parse(text) else null) ?: return@forEach
            update(id) {
                it.copy(
                    totalWords = game.totalWords, level = Level.textLevel(game.plainText), endingsTotal = game.endings.size,
                    status = BookStatus.UNREAD, wordsRead = 0, position = 0, todayDate = null, todayStart = 0,
                )
            }
        }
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
            BookStatus.UNREAD -> update(id) {
                it.copy(
                    status = status, wordsRead = 0, position = 0,
                    path = emptyList(), seen = emptyList(), endings = emptyList(),
                )
            }
        }
    }

    /** 再読：位置を最初に戻し、もう一度語数を数えられるようにする（読了回数は残す） */
    fun reread(id: String) = update(id) {
        it.copy(status = BookStatus.READING, wordsRead = 0, position = 0)
    }

    fun setFeeling(id: String, feeling: Int) = update(id) { it.copy(feeling = feeling) }

    /** レベル未計算の本（以前に追加した本）を計算する。時間がかかるので裏で呼ぶ */
    fun ensureLevels() {
        books.filter { it.level == 0 }.map { it.id }.forEach { id ->
            val lv = Level.textLevel(bookText(id))
            update(id) { it.copy(level = lv) }
        }
    }

    fun rename(id: String, title: String) = update(id) { it.copy(title = title.ifBlank { it.title }) }

    fun countLookup(id: String) = update(id) { it.copy(lookups = it.lookups + 1) }

    fun setTags(id: String, series: String, genre: String) =
        update(id) { it.copy(series = series.trim(), genre = genre.trim()) }

    /** タイトルが同じで、まだ何も分類していない本にタグを付ける（手で付けた分類は変えない） */
    fun fillTags(title: String, series: String, genre: String) {
        val key = title.trim().lowercase()
        books.filter { it.title.trim().lowercase() == key && it.series.isEmpty() && it.genre.isEmpty() }
            .map { it.id }.forEach { setTags(it, series, genre) }
    }

    /** 以前に取り込んだ本に、inbox のどのフォルダ・ファイルから来たかを付ける（タイトルで見分ける） */
    fun fillSource(title: String, folder: String, file: String) {
        val key = title.trim().lowercase()
        books.filter { it.title.trim().lowercase() == key && it.file.isEmpty() }
            .map { it.id }.forEach { id -> update(id) { it.copy(folder = folder, file = file) } }
    }

    /** 自分で追加した本など、まだ分類のない本のタイトルに、分類済みの作品名が入っていれば同じ分類を付ける */
    fun fillTagsFromTitles() {
        val known = allBooks().filter { it.series.length >= 3 }.distinctBy { it.series }
        books.filter { it.series.isEmpty() && it.genre.isEmpty() }.forEach { b ->
            known.firstOrNull { it.series in b.title }?.let { setTags(b.id, it.series, it.genre) }
        }
    }

    fun deleteBook(id: String) = deleteBooks(setOf(id))

    /** まとめて削除（この端末の本棚から。ほかの端末の本棚と、日ごとの読書記録は残る） */
    fun deleteBooks(ids: Set<String>) {
        if (ids.isEmpty()) return
        books.removeAll { it.id in ids }
        ids.forEach { File(booksDir, "$it.txt").delete() }
        save()
    }

    /** 状態・読んだ位置（ゲームブックは通った場面と見つけた結末も）が同じか */
    private fun sameState(a: Book, b: Book) =
        a.status == b.status && a.wordsRead == b.wordsRead && a.position == b.position &&
            a.path == b.path && a.seen == b.seen && a.endings == b.endings

    /** まとめて状態を変える。ゲームブックは結末を見つけて読了になるので、手で読了にはしない */
    fun setStatusMany(ids: Collection<String>, status: BookStatus) = ids.forEach { id ->
        if (status == BookStatus.FINISHED && book(id)?.isGame == true) return@forEach
        setStatus(id, status)
    }

    /**
     * ほかの端末で同じ本の状態（未読・読書中・読了と読んだ位置）がより新しく変わっていたら、この端末の本棚もそれに合わせる。
     * 決め方：最後に状態を変えた端末のものが勝つ。読了回数・語数の記録はそれぞれの端末のまま（二重に数えない）。
     */
    fun applyRemoteStates() {
        if (remote.isEmpty()) return
        val open = openBookId
        val byKey = remote.values.flatMap { it.books }.groupBy(::bookKey)
        var changed = false
        for (i in books.indices) {
            val local = books.getOrNull(i) ?: break   // 同期中に画面で削除されたとき
            // 今この端末で開いている本は、読んでいる位置が飛ばないよう閉じてから合わせる
            // （閉じるまでに読み進めればこの端末の状態が新しくなり、ほかの端末へ伝わる）
            if (local.id == open) continue
            val best = byKey[bookKey(local)]?.maxByOrNull { it.stateTime } ?: continue
            if (best.stateTime <= local.stateTime) continue
            if (sameState(best, local)) continue
            books[i] = local.copy(
                status = best.status,
                wordsRead = best.wordsRead.coerceIn(0, local.totalWords),
                position = best.position,
                path = best.path, seen = best.seen, endings = (local.endings + best.endings).distinct(),
                finishedOn = if (best.status == BookStatus.FINISHED) best.finishedOn ?: local.finishedOn else local.finishedOn,
                stateAt = best.stateTime,
            )
            changed = true
        }
        if (changed) save()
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
    /** 読了冊数（全端末）。日ごとの記録から数えるので、本を削除しても減らない */
    val totalFinished get() = logs.values.sumOf { it.booksFinished } + others.values.sumOf { r -> r.days.values.sumOf { it.booksFinished } }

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
        if (allVocab().any { it.word.equals(word, ignoreCase = true) && it.context == context }) return
        vocab.add(0, VocabEntry(UUID.randomUUID().toString(), word, meaning, context, bookTitle, today()))
        save()
    }

    /**
     * 単語を消す。ほかの端末で登録した単語でも消せるよう、消した単語の ID を覚えておき、
     * 共有フォルダ経由でほかの端末にも伝える（ほかの端末は自分の単語帳からも消す）。
     */
    fun deleteVocab(id: String) {
        vocab.removeAll { it.id == id }
        if (id !in vocabDeleted) vocabDeleted.add(id)
        while (vocabDeleted.size > MAX_DELETED) vocabDeleted.removeAt(0)
        save()
    }

    /** ほかの端末で消された単語を、この端末の単語帳からも消す */
    fun applyRemoteDeletes(ids: Set<String>) {
        if (ids.isEmpty()) return
        val hit = vocab.filter { it.id in ids }
        if (hit.isEmpty()) return
        vocab.removeAll { it.id in ids }
        hit.forEach { if (it.id !in vocabDeleted) vocabDeleted.add(it.id) }
        save()
    }

    // ---------- 全端末の合算 ----------

    /** ほかの端末の本と単語帳（共有フォルダの tadoku-data-<端末ID>.json から読んだもの） */
    val remote = mutableStateMapOf<String, RemoteData>()

    /** 消した単語の ID（ほかの端末にも伝える） */
    val vocabDeleted = mutableStateListOf<String>()
    private const val MAX_DELETED = 2000

    /** 同じ本かどうか：タイトル（大文字小文字・前後の空白は無視）と語数が同じなら同じ本とみなす */
    private fun bookKey(b: Book) = b.title.trim().lowercase() + "|" + b.totalWords

    /**
     * 全端末の本をまとめた一覧（記録・推定レベル・おすすめ用。本文は持たない）。
     * 同じ本が複数の端末にあれば1冊にまとめる：
     * 読了回数・辞書の回数・読書時間は足し、状態や読んだ所は最後に状態を変えた端末のもの、
     * 感想と手で決めたレベルは、最後に読んだ端末で付いているものを使う。
     */
    fun allBooks(): List<Book> {
        if (remote.isEmpty()) return books.toList()
        val groups = LinkedHashMap<String, MutableList<Book>>()
        (books.asSequence() + remote.values.asSequence().flatMap { it.books.asSequence() })
            .forEach { groups.getOrPut(bookKey(it)) { mutableListOf() }.add(it) }
        return groups.values.map(::mergeBooks)
    }

    private fun mergeBooks(list: List<Book>): Book {
        if (list.size == 1) return list[0]
        val byRecent = list.sortedByDescending { it.lastReadAt }
        val latest = byRecent.first()
        // 状態と読んだ位置は、最後に状態を変えた端末のもの
        val state = list.maxBy { it.stateTime }
        return latest.copy(
            status = state.status,
            wordsRead = state.wordsRead,
            position = state.position,
            path = state.path,
            seen = state.seen,
            stateAt = state.stateAt,
            id = list.first().id,   // この端末の本があればその ID
            finishCount = list.sumOf { it.finishCount },
            lookups = list.sumOf { it.lookups },
            readMillis = list.sumOf { it.readMillis },
            timedWords = list.sumOf { it.timedWords },
            addedAt = list.minOf { it.addedAt },
            finishedOn = list.mapNotNull { it.finishedOn }.maxOrNull(),
            level = list.firstOrNull { it.level > 0 }?.level ?: 0,
            feeling = byRecent.firstOrNull { it.feeling != 0 }?.feeling ?: 0,
            series = list.firstOrNull { it.series.isNotEmpty() }?.series ?: "",
            genre = list.firstOrNull { it.genre.isNotEmpty() }?.genre ?: "",
            endings = list.flatMap { it.endings }.distinct(),
        )
    }

    /** 全端末の単語帳（新しい順）。同じ単語・同じ例文は1つにまとめ、どこかの端末で消したものは出さない */
    fun allVocab(): List<VocabEntry> {
        if (remote.isEmpty()) return vocab.toList()
        val deleted = vocabDeleted.toSet() + remote.values.flatMap { it.vocabDeleted }
        val seen = HashSet<String>()
        return (vocab.asSequence() + remote.values.asSequence().flatMap { it.vocab.asSequence() })
            .filter { it.id !in deleted && seen.add(it.word.lowercase() + "|" + it.context) }
            .toList()
            .sortedByDescending { it.date }   // 安定ソートなので同じ日付の中は元の順のまま
    }

    /** 日付ごとの語数・読了冊数（全端末の合計） */
    fun allDays(): List<DayLog> {
        val m = HashMap<String, DayLog>()
        (logs.values.asSequence() + others.values.asSequence().flatMap { it.days.values.asSequence() }).forEach { d ->
            val o = m[d.date]
            m[d.date] = if (o == null) d else o.copy(words = o.words + d.words, booksFinished = o.booksFinished + d.booksFinished)
        }
        return m.values.sortedByDescending { it.date }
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
        allDays().forEach {
            appendLine("| ${it.date} | ${it.words} | ${it.booksFinished} |")
        }
        appendLine()
        appendLine("### 本")
        allBooks().sortedByDescending { it.lastReadAt }.forEach {
            val pct = (it.progress * 100).toInt()
            appendLine("- ${it.title}（${it.totalWords}語）: ${it.status.label} $pct%" +
                (if (it.finishCount > 1) "・${it.finishCount}回読了" else "") +
                (if (it.finishedOn != null) "・読了日 ${it.finishedOn}" else ""))
        }
    }

    fun vocabMarkdown(): String = buildString {
        appendLine("## 単語帳")
        appendLine()
        allVocab().forEach {
            appendLine("- **${it.word}** — ${it.meaning}")
            appendLine("  - ${it.context}（${it.bookTitle}, ${it.date}）")
        }
    }

    // ---------- 保存・読み込み ----------

    /** 今開いている本（その間はほかの端末の状態で上書きしない） */
    @Volatile
    var openBookId: String? = null

    /** 保存したら呼ぶ（共有フォルダへの書き出しを頼む） */
    var onSaved: (() -> Unit)? = null

    private fun save() {
        saveFile()
        onSaved?.invoke()
    }

    private fun saveFile() {
        val root = JSONObject()
        root.put("version", 1)
        root.put("dailyGoal", dailyGoal)
        root.put("books", JSONArray().apply {
            books.forEach { put(bookToJson(it)) }
        })
        root.put("logs", JSONArray().apply {
            logs.values.forEach { l ->
                put(JSONObject().apply {
                    put("date", l.date); put("words", l.words); put("booksFinished", l.booksFinished)
                })
            }
        })
        root.put("vocab", JSONArray().apply {
            vocab.forEach { put(vocabToJson(it)) }
        })
        root.put("vocabDeleted", JSONArray().apply { vocabDeleted.forEach { put(it) } })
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
            for (i in 0 until arr.length()) books.add(bookFromJson(arr.getJSONObject(i)))
        }
        root.optJSONArray("logs")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val d = o.getString("date")
                logs[d] = DayLog(d, o.optInt("words"), o.optInt("booksFinished"))
            }
        }
        root.optJSONArray("vocab")?.let { arr ->
            for (i in 0 until arr.length()) vocab.add(vocabFromJson(arr.getJSONObject(i)))
        }
        root.optJSONArray("vocabDeleted")?.let { arr ->
            for (i in 0 until arr.length()) vocabDeleted.add(arr.optString(i))
        }
    }

    // ---------- JSON（state.json と共有フォルダの tadoku-data-*.json で共通） ----------

    fun bookToJson(b: Book) = JSONObject().apply {
        put("id", b.id); put("title", b.title); put("totalWords", b.totalWords)
        put("position", b.position); put("wordsRead", b.wordsRead)
        put("status", b.status.name); put("finishCount", b.finishCount)
        put("lookups", b.lookups); put("addedAt", b.addedAt)
        put("lastReadAt", b.lastReadAt); put("finishedOn", b.finishedOn ?: "")
        put("todayDate", b.todayDate ?: ""); put("todayStart", b.todayStart)
        put("level", b.level)
        put("readMillis", b.readMillis); put("timedWords", b.timedWords); put("feeling", b.feeling)
        put("series", b.series); put("genre", b.genre)
        if (b.file.isNotEmpty()) { put("folder", b.folder); put("file", b.file) }
        if (b.isGame) {
            put("endingsTotal", b.endingsTotal); put("path", JSONArray(b.path))
            put("seen", JSONArray(b.seen)); put("endings", JSONArray(b.endings))
        }
        put("stateAt", b.stateAt)
    }

    fun bookFromJson(o: JSONObject) = Book(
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
        readMillis = o.optLong("readMillis"),
        timedWords = o.optInt("timedWords"),
        feeling = o.optInt("feeling"),
        series = o.optString("series"),
        genre = o.optString("genre"),
        folder = o.optString("folder"),
        file = o.optString("file"),
        endingsTotal = o.optInt("endingsTotal"),
        path = strings(o, "path"), seen = strings(o, "seen"), endings = strings(o, "endings"),
        stateAt = o.optLong("stateAt"),
    )

    private fun strings(o: JSONObject, key: String): List<String> =
        o.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()

    fun vocabToJson(v: VocabEntry) = JSONObject().apply {
        put("id", v.id); put("word", v.word); put("meaning", v.meaning)
        put("context", v.context); put("bookTitle", v.bookTitle); put("date", v.date)
    }

    fun vocabFromJson(o: JSONObject) = VocabEntry(
        o.getString("id"), o.optString("word"), o.optString("meaning"),
        o.optString("context"), o.optString("bookTitle"), o.optString("date"),
    )
}
