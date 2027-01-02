package com.rokuro3.tadoku.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/** ほかの端末の記録（共有フォルダのテキストファイルから読んだもの） */
data class RemoteLog(
    val id: String,
    val name: String,
    val updated: String,
    val days: Map<String, DayLog>,
)

/** ほかの端末の本と単語帳（共有フォルダの tadoku-data-<端末ID>.json から読んだもの） */
data class RemoteData(
    val id: String,
    val name: String,
    val updated: String,
    val books: List<Book>,
    val vocab: List<VocabEntry>,
    val vocabDeleted: Set<String>,
    /** その端末のアプリの版（この仕組みより前の版は空） */
    val appVersion: String = "",
    /** 既読・未読を端末間で合わせられない古い版（12/24 より前）のファイルか */
    val oldApp: Boolean = false,
)

/**
 * 端末間の共有。
 * Syncthing などで同期しているフォルダに、端末ごとに1つのテキストファイル
 * （tadoku-log-<端末ID>.txt）を書き出し、ほかの端末のファイルを読み込んで合計する。
 * 端末ごとにファイルを分けるので、同時に書いても競合しない。
 *
 * 本ごとの読書記録と単語帳は tadoku-data-<端末ID>.json に書き出し、ほかの端末の分を読み込んで
 * 読み終えた本・推定レベル・おすすめ・単語帳を全端末分でまとめる（本文は共有しない）。
 * 古い版のアプリはこのファイルを読まないので、混ざっていても問題ない。
 *
 * いつ同期するか：アプリを開いている間は数秒ごとに共有フォルダを見て、ほかの端末のファイルが
 * 変わっていたら、すぐに全端末のファイルを読み直す（変わっていなくても1分ごとに読み直す）。
 * この端末で読み進めたり状態を変えたりしたら、数秒のうちに書き出す。
 * 書き出すのは中身が変わったときだけ（同じ中身を書き直すと、ほかの端末が「変わった」と読み直し続けてしまうため）。
 */
object Sync {
    private const val PREFIX = "tadoku-log-"
    private const val DATA_PREFIX = "tadoku-data-"
    private lateinit var appContext: Context
    private val prefs get() = appContext.getSharedPreferences("sync", Context.MODE_PRIVATE)

    var folder by mutableStateOf<Uri?>(null)
        private set
    var deviceName by mutableStateOf("")
        private set
    var lastSync by mutableStateOf("")
        private set
    var lastError by mutableStateOf<String?>(null)
        private set

    lateinit var deviceId: String
        private set

    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        deviceId = prefs.getString("deviceId", null) ?: UUID.randomUUID().toString().take(8).also {
            prefs.edit().putString("deviceId", it).apply()
        }
        deviceName = prefs.getString("deviceName", null) ?: defaultName()
        folder = prefs.getString("folder", null)?.let(Uri::parse)
        lastSync = prefs.getString("lastSync", "") ?: ""
        appVersion = runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName
        }.getOrNull() ?: ""
        // 本棚の変化（読み進めた・状態を変えた・単語を足した）を数秒のうちに共有フォルダへ
        Repo.onSaved = { requestSoon() }
    }

    /** この端末のアプリの版（ほかの端末に、古い版のままか分かるよう書き出す） */
    var appVersion = ""
        private set

    private fun defaultName(): String =
        runCatching { Settings.Global.getString(appContext.contentResolver, Settings.Global.DEVICE_NAME) }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: Build.MODEL

    fun rename(name: String) {
        deviceName = name.trim().ifEmpty { defaultName() }
        prefs.edit().putString("deviceName", deviceName).apply()
        syncAsync()
    }

    /** フォルダ選択画面（OpenDocumentTree）で選ばれたフォルダを保存 */
    fun chooseFolder(uri: Uri) {
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        folder = uri
        prefs.edit().putString("folder", uri.toString()).apply()
        syncAsync()
    }

    fun clearFolder() {
        folder?.let { u ->
            runCatching {
                appContext.contentResolver.releasePersistableUriPermission(
                    u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        folder = null
        prefs.edit().remove("folder").apply()
        Repo.others.clear()
        Repo.remote.clear()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 画面を止めないよう、裏で同期する */
    fun syncAsync() {
        if (folder == null) return
        scope.launch { syncNow() }
    }

    // syncNow（@Synchronized で Sync 自体を鍵にする）と別の鍵。画面の側から呼んでも同期の終わりを待たせない
    private val jobLock = Any()
    private var soonJob: Job? = null

    /** 数秒後に同期する。続けて呼ばれても、待っている間はまとめて1回（読みながら何度も書かないように） */
    fun requestSoon() {
        synchronized(jobLock) {
            if (folder == null || soonJob?.isActive == true) return
            soonJob = scope.launch {
                delay(3_000)
                syncNow()
            }
        }
    }

    private var watchJob: Job? = null

    /**
     * アプリを開いている間、共有フォルダを見張る。
     * 4秒ごとにほかの端末のファイル（と inbox）の更新日時と大きさを調べ、変わっていたらすぐ全部読み直す。
     * 変わったように見えなくても、1分ごとに読み直す（取りこぼし対策）。
     */
    fun startWatching() {
        synchronized(jobLock) { startWatchingLocked() }
    }

    private fun startWatchingLocked() {
        if (watchJob?.isActive == true) return
        watchJob = scope.launch {
            var sinceFull = 0L
            while (isActive) {
                delay(4_000)
                sinceFull += 4_000
                if (folder == null) continue
                val snap = runCatching { snapshot() }.getOrNull()
                if (sinceFull >= 60_000 || (snap != null && snap != lastSnapshot)) {
                    sinceFull = 0
                    syncNow()
                }
            }
        }
    }

    fun stopWatching() {
        synchronized(jobLock) {
            watchJob?.cancel()
            watchJob = null
        }
    }

    /** 前回の同期を始めたときの、ほかの端末のファイルの様子 */
    @Volatile
    private var lastSnapshot: String? = null

    /**
     * ほかの端末のファイルと inbox の「名前・更新日時・大きさ」を1回の問い合わせでまとめて取る
     * （DocumentFile で1つずつ聞くより軽い）。
     */
    private fun snapshot(): String? {
        val uri = folder ?: return null
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        val rows = mutableListOf<String>()
        appContext.contentResolver.query(children, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val n = c.getString(0) ?: continue
                val watched = n == "inbox" ||
                    ((n.startsWith(PREFIX) || n.startsWith(DATA_PREFIX)) && !n.contains(deviceId) && !n.contains("sync-conflict"))
                if (watched) rows.add("$n|${c.getLong(1)}|${c.getLong(2)}")
            }
        } ?: return null
        return rows.sorted().joinToString("\n")
    }

    /** 最後に書き出した中身（更新時刻の行を除く）。同じなら書き直さない */
    private val written = mutableMapOf<String, String>()

    /** 中身が前回と同じで、ファイルもそのまま残っていれば書かない */
    private fun writeIfChanged(dir: DocumentFile, name: String, mime: String, key: String, text: () -> String) {
        val existing = dir.findFile(name)
        if (existing != null && written[name] == key) return
        val file = existing ?: dir.createFile(mime, name) ?: throw IllegalStateException("ファイルを作れません")
        appContext.contentResolver.openOutputStream(file.uri, "wt")?.use { it.write(text().toByteArray()) }
            ?: throw IllegalStateException("ファイルに書き込めません")
        written[name] = key
    }

    /** 自分の記録を書き出し、ほかの端末の記録を読み込む */
    @Synchronized
    fun syncNow() {
        val uri = folder ?: return
        try {
            val dir = DocumentFile.fromTreeUri(appContext, uri)
                ?: throw IllegalStateException("フォルダを開けません")
            if (!dir.canWrite()) throw IllegalStateException("フォルダに書き込めません。選び直してください")
            // 読む前の様子を覚えておく（読んでいる間に届いた変化は、次の見張りで拾う）
            lastSnapshot = runCatching { snapshot() }.getOrNull()
            // 先に読み込んで、ほかの端末で消した単語・変えた既読未読を反映してから書き出す
            readOthers(dir)
            readOtherData(dir)
            writeOwn(dir)
            writeOwnData(dir)
            writeProfile(dir)
            importInbox(dir)
            lastSync = LocalDateTime.now().format(DateTimeFormatter.ofPattern("M/d HH:mm"))
            prefs.edit().putString("lastSync", lastSync).apply()
            lastError = null
        } catch (e: Exception) {
            lastError = e.message ?: e.toString()
        }
    }

    private fun ownFileName() = "$PREFIX$deviceId.txt"

    private fun nowText() = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))

    private fun writeOwn(dir: DocumentFile) {
        writeIfChanged(dir, ownFileName(), "text/plain", buildOwnText("")) { buildOwnText(nowText()) }
    }

    private fun buildOwnText(now: String): String = buildString {
        val own = Repo.logs.values.sortedByDescending { it.date }
        appendLine("# 多読の記録（$deviceName）")
        appendLine()
        appendLine("- 端末ID: $deviceId")
        appendLine("- 端末名: $deviceName")
        appendLine("- 更新: $now")
        appendLine("- アプリ: $appVersion")
        appendLine("- この端末の累計: %,d 語 / 読了 %d 冊".format(own.sumOf { it.words }, own.sumOf { it.booksFinished }))
        appendLine()
        appendLine("| 日付 | 語数 | 読了 |")
        appendLine("|---|---:|---:|")
        own.forEach { appendLine("| ${it.date} | ${it.words} | ${it.booksFinished} |") }
    }

    /**
     * Claude などが次の英文を作るための資料（tadoku-profile-<端末ID>.md）。
     * 推定レベル・おすすめ構成・最近の本の読み方・単語帳を書き出す。
     */
    private fun writeProfile(dir: DocumentFile) {
        val name = "tadoku-profile-$deviceId.md"
        val allBooks = Repo.allBooks()
        val est = Level.estimate(allBooks)
        val plan = NextText.plan()
        fun text(now: String) = buildString {
            appendLine("# 多読プロフィール（$deviceName）")
            appendLine()
            appendLine("更新: $now")
            appendLine("範囲: 全端末（${(listOf(deviceName) + Repo.remote.values.map { it.name }).joinToString("、")}）の記録をまとめたもの")
            appendLine()
            appendLine("## 推定レベル")
            appendLine(if (est == null) "- まだ判定なし" else "- TOEIC ${Level.step50(est.score)} 点前後（根拠 ${est.books} 冊、±100点ほどの目安）")
            appendLine("- 累計 %,d 語（全端末） / 読了 %d 冊".format(Repo.totalWords, Repo.totalFinished))
            appendLine()
            appendLine("## 次の英文のおすすめ構成")
            appendLine("- level: ${plan.level}")
            appendLine("- words: ${plan.words}")
            appendLine("- vocab_rank: ${plan.vocabRank}")
            appendLine("- sentence_len: ${plan.sentenceLen}")
            appendLine("- review_words: ${plan.reviewWords.joinToString(", ")}")
            appendLine("- reason: ${plan.reason}")
            appendLine()
            appendLine("## 最近の本")
            appendLine("| タイトル | レベル | 語数 | 状態 | 読み方 | 感想 | 毎分語数 | 辞書/千語 | 最後に読んだ日 | 作品 | ジャンル |")
            appendLine("|---|---:|---:|---|---|---|---:|---:|---|---|---|")
            allBooks.sortedByDescending { it.lastReadAt }.take(20).forEach { b ->
                val last = if (b.lastReadAt > 0)
                    java.time.Instant.ofEpochMilli(b.lastReadAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString() else ""
                appendLine(
                    "| ${b.title.replace("|", "/")} | ${Level.bookLevel(b).takeIf { it > 0 }?.let(Level::step50) ?: ""} | ${b.totalWords} | " +
                        "${b.status.label} ${(b.progress * 100).toInt()}% | ${Level.fit(b)?.label ?: ""} | ${feelingLabel(b.feeling) ?: ""} | ${Level.wpm(b) ?: ""} | " +
                        "${"%.1f".format(Level.lookupsPer1000(b))} | $last | ${b.series.replace("|", "/")} | ${b.genre.replace("|", "/")} |"
                )
            }
            appendLine()
            appendLine("## 単語帳（新しい順、最大50語）")
            Repo.allVocab().take(50).forEach { appendLine("- ${it.word} — ${it.meaning}") }
        }
        runCatching { writeIfChanged(dir, name, "text/markdown", text("")) { text(nowText()) } }
    }

    /**
     * 共有フォルダの inbox/ に置かれた .txt を本棚に取り込む（Claude が作った英文の受け口）。
     * 中のフォルダも見る。取り込んだファイル名は端末ごとに覚えておき、二度は取り込まない
     * （名前だけで見分けるので、フォルダを移しても取り込み直さない）。
     * 取り込み済みのファイルにあとからタグの行が付いたら、本棚の本にも付ける。
     * 入っていたフォルダとファイル名も本に覚えておき、本棚でシリーズにまとめるのに使う
     * （この仕組みより前に取り込んだ本には、一度だけ全部のファイルを読み直して付ける）。
     */
    private fun importInbox(dir: DocumentFile) {
        val inbox = dir.findFile("inbox") ?: dir.createDirectory("inbox") ?: return
        val done = prefs.getStringSet("imported", emptySet())!!.toMutableSet()
        // タグを確かめたファイル（名前と更新日時）。変わっていなければ読み直さない
        val sourcesFilled = prefs.getBoolean("sourcesFilled", false)
        val tagged = if (sourcesFilled) prefs.getStringSet("tagged", emptySet())!! else emptySet()
        val seen = mutableSetOf<String>()
        var changed = false
        inboxFiles(inbox).sortedBy { it.name }.forEach { f ->
            val n = f.name
            val stamp = "$n|${f.doc.lastModified()}"
            if (n in done && stamp in tagged) { seen.add(stamp); return@forEach }
            val text = runCatching {
                appContext.contentResolver.openInputStream(f.doc.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }.getOrNull() ?: return@forEach
            if (text.isBlank()) return@forEach
            val (title, body) = TextUtil.splitTitle(text, n.removeSuffix(".txt"))
            if (n in done) {
                val t = TextUtil.splitTags(body)
                if (t.series.isNotEmpty() || t.genre.isNotEmpty()) Repo.fillTags(title, t.series, t.genre)
                Repo.fillSource(title, f.folder, n)
            } else {
                Repo.addBook(title, body, f.folder, n)
                done.add(n)
            }
            seen.add(stamp)
            changed = true
        }
        if (changed) Repo.fillTagsFromTitles()
        prefs.edit().putStringSet("imported", done).putStringSet("tagged", seen)
            .putBoolean("sourcesFilled", true).apply()
    }

    private class InboxFile(val name: String, val folder: String, val doc: DocumentFile)

    /** inbox の中の .txt（フォルダの中も含む）。「.」で始まるフォルダは同期ソフトの控えなので見ない */
    private fun inboxFiles(dir: DocumentFile, path: String = "", depth: Int = 0): List<InboxFile> =
        dir.listFiles().flatMap { f ->
            val n = f.name ?: return@flatMap emptyList()
            when {
                n.startsWith(".") -> emptyList()
                f.isDirectory -> if (depth < 3) inboxFiles(f, if (path.isEmpty()) n else "$path/$n", depth + 1) else emptyList()
                n.endsWith(".txt") && !n.contains("sync-conflict") -> listOf(InboxFile(n, path, f))
                else -> emptyList()
            }
        }

    private val rowRegex = Regex("""^\|\s*(\d{4}-\d{2}-\d{2})\s*\|\s*(\d+)\s*\|\s*(\d+)\s*\|""")

    private fun readOthers(dir: DocumentFile) {
        val found = mutableMapOf<String, RemoteLog>()
        dir.listFiles().forEach { f ->
            val n = f.name ?: return@forEach
            // Syncthing の競合コピー（.sync-conflict-…）は無視する
            if (!n.startsWith(PREFIX) || !n.endsWith(".txt") || n.contains("sync-conflict")) return@forEach
            val id = n.removePrefix(PREFIX).removeSuffix(".txt")
            if (id == deviceId) return@forEach
            val text = runCatching {
                appContext.contentResolver.openInputStream(f.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }.getOrNull()
            if (text.isNullOrBlank()) {
                // 同期の途中などで読めなかったら、前回の分を使う（合計から一時的に消えないように）
                Repo.others[id]?.let { found[id] = it }
                return@forEach
            }
            val days = mutableMapOf<String, DayLog>()
            var name = id
            var updated = ""
            text.lineSequence().forEach { line ->
                val l = line.trim()
                when {
                    l.startsWith("- 端末名:") -> name = l.substringAfter(":").trim()
                    l.startsWith("- 更新:") -> updated = l.substringAfter(":").trim()
                    else -> rowRegex.find(l)?.let { m ->
                        val (d, w, b) = m.destructured
                        days[d] = DayLog(d, w.toInt(), b.toInt())
                    }
                }
            }
            found[id] = RemoteLog(id, name, updated, days)
        }
        Repo.others.keys.filter { it !in found }.forEach { Repo.others.remove(it) }
        Repo.others.putAll(found)
    }

    private fun writeOwnData(dir: DocumentFile) {
        val name = "$DATA_PREFIX$deviceId.json"
        val root = JSONObject().apply {
            put("version", 1)
            put("deviceId", deviceId)
            put("deviceName", deviceName)
            put("appVersion", appVersion)
            put("books", JSONArray().apply { Repo.books.toList().forEach { put(Repo.bookToJson(it)) } })
            put("vocab", JSONArray().apply { Repo.vocab.toList().forEach { put(Repo.vocabToJson(it)) } })
            put("vocabDeleted", JSONArray().apply { Repo.vocabDeleted.toList().forEach { put(it) } })
        }
        val key = root.toString()
        runCatching {
            writeIfChanged(dir, name, "application/json", key) { root.put("updated", nowText()).toString(1) }
        }
    }

    private fun readOtherData(dir: DocumentFile) {
        val found = mutableMapOf<String, RemoteData>()
        dir.listFiles().forEach { f ->
            val n = f.name ?: return@forEach
            if (!n.startsWith(DATA_PREFIX) || !n.endsWith(".json") || n.contains("sync-conflict")) return@forEach
            val id = n.removePrefix(DATA_PREFIX).removeSuffix(".json")
            if (id == deviceId) return@forEach
            val data = runCatching {
                val text = appContext.contentResolver.openInputStream(f.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                    ?: return@forEach
                val o = JSONObject(text)
                val books = o.optJSONArray("books")?.let { a -> (0 until a.length()).map { Repo.bookFromJson(a.getJSONObject(it)) } } ?: emptyList()
                val vocab = o.optJSONArray("vocab")?.let { a -> (0 until a.length()).map { Repo.vocabFromJson(a.getJSONObject(it)) } } ?: emptyList()
                val deleted = o.optJSONArray("vocabDeleted")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet()
                // 既読・未読を合わせる仕組み（stateAt）がない版の書き出しか
                val old = o.optJSONArray("books")?.let { a -> a.length() > 0 && (0 until a.length()).none { a.getJSONObject(it).has("stateAt") } } ?: false
                RemoteData(id, o.optString("deviceName", id), o.optString("updated"), books, vocab, deleted, o.optString("appVersion"), old)
            }.getOrNull() ?: return@forEach   // 同期の途中などで壊れていたら、今回は前の分を使う
            found[id] = data
        }
        // 読めなかった端末は前回の分を残す（ファイル自体がなくなった端末だけ消す）
        val present = dir.listFiles().mapNotNull { it.name }
            .filter { it.startsWith(DATA_PREFIX) && it.endsWith(".json") && !it.contains("sync-conflict") }
            .map { it.removePrefix(DATA_PREFIX).removeSuffix(".json") }.toSet()
        Repo.remote.keys.filter { it !in present }.forEach { Repo.remote.remove(it) }
        Repo.remote.putAll(found)
        Repo.applyRemoteDeletes(found.values.flatMap { it.vocabDeleted }.toSet())
        Repo.applyRemoteStates()
    }
}
