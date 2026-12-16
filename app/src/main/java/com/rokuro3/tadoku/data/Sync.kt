package com.rokuro3.tadoku.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

/**
 * 端末間の共有。
 * Syncthing などで同期しているフォルダに、端末ごとに1つのテキストファイル
 * （tadoku-log-<端末ID>.txt）を書き出し、ほかの端末のファイルを読み込んで合計する。
 * 端末ごとにファイルを分けるので、同時に書いても競合しない。
 */
object Sync {
    private const val PREFIX = "tadoku-log-"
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
    }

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
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 画面を止めないよう、裏で同期する */
    fun syncAsync() {
        if (folder == null) return
        scope.launch { syncNow() }
    }

    /** 自分の記録を書き出し、ほかの端末の記録を読み込む */
    @Synchronized
    fun syncNow() {
        val uri = folder ?: return
        try {
            val dir = DocumentFile.fromTreeUri(appContext, uri)
                ?: throw IllegalStateException("フォルダを開けません")
            if (!dir.canWrite()) throw IllegalStateException("フォルダに書き込めません。選び直してください")
            writeOwn(dir)
            writeProfile(dir)
            readOthers(dir)
            importInbox(dir)
            lastSync = LocalDateTime.now().format(DateTimeFormatter.ofPattern("M/d HH:mm"))
            prefs.edit().putString("lastSync", lastSync).apply()
            lastError = null
        } catch (e: Exception) {
            lastError = e.message ?: e.toString()
        }
    }

    private fun ownFileName() = "$PREFIX$deviceId.txt"

    private fun writeOwn(dir: DocumentFile) {
        val name = ownFileName()
        val file = dir.findFile(name) ?: dir.createFile("text/plain", name)
            ?: throw IllegalStateException("ファイルを作れません")
        val text = buildOwnText()
        appContext.contentResolver.openOutputStream(file.uri, "wt")?.use { it.write(text.toByteArray()) }
            ?: throw IllegalStateException("ファイルに書き込めません")
    }

    private fun buildOwnText(): String = buildString {
        val now = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        val own = Repo.logs.values.sortedByDescending { it.date }
        appendLine("# 多読の記録（$deviceName）")
        appendLine()
        appendLine("- 端末ID: $deviceId")
        appendLine("- 端末名: $deviceName")
        appendLine("- 更新: $now")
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
        val file = dir.findFile(name) ?: dir.createFile("text/markdown", name) ?: return
        val est = Level.estimate(Repo.books)
        val plan = NextText.plan()
        val text = buildString {
            appendLine("# 多読プロフィール（$deviceName）")
            appendLine()
            appendLine("更新: ${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))}")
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
            appendLine("| タイトル | レベル | 語数 | 状態 | 読み方 | 感想 | 毎分語数 | 辞書/千語 | 最後に読んだ日 |")
            appendLine("|---|---:|---:|---|---|---|---:|---:|---|")
            Repo.books.sortedByDescending { it.lastReadAt }.take(20).forEach { b ->
                val last = if (b.lastReadAt > 0)
                    java.time.Instant.ofEpochMilli(b.lastReadAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString() else ""
                appendLine(
                    "| ${b.title.replace("|", "/")} | ${Level.bookLevel(b).takeIf { it > 0 }?.let(Level::step50) ?: ""} | ${b.totalWords} | " +
                        "${b.status.label} ${(b.progress * 100).toInt()}% | ${Level.fit(b)?.label ?: ""} | ${feelingLabel(b.feeling) ?: ""} | ${Level.wpm(b) ?: ""} | " +
                        "${"%.1f".format(Level.lookupsPer1000(b))} | $last |"
                )
            }
            appendLine()
            appendLine("## 単語帳（新しい順、最大50語）")
            Repo.vocab.take(50).forEach { appendLine("- ${it.word} — ${it.meaning}") }
        }
        appContext.contentResolver.openOutputStream(file.uri, "wt")?.use { it.write(text.toByteArray()) }
    }

    /**
     * 共有フォルダの inbox/ に置かれた .txt を本棚に取り込む（Claude が作った英文の受け口）。
     * 取り込んだファイル名は端末ごとに覚えておき、二度は取り込まない。
     */
    private fun importInbox(dir: DocumentFile) {
        val inbox = dir.findFile("inbox") ?: dir.createDirectory("inbox") ?: return
        val done = prefs.getStringSet("imported", emptySet())!!.toMutableSet()
        var changed = false
        inbox.listFiles().sortedBy { it.name }.forEach { f ->
            val n = f.name ?: return@forEach
            if (!n.endsWith(".txt") || n.contains("sync-conflict") || n in done) return@forEach
            val text = runCatching {
                appContext.contentResolver.openInputStream(f.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }.getOrNull() ?: return@forEach
            if (text.isBlank()) return@forEach
            val (title, body) = TextUtil.splitTitle(text, n.removeSuffix(".txt"))
            Repo.addBook(title, body)
            done.add(n)
            changed = true
        }
        if (changed) prefs.edit().putStringSet("imported", done).apply()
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
            }.getOrNull() ?: return@forEach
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
}
