package com.rokuro3.tadoku.data

import android.content.Context
import android.content.SharedPreferences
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
    private var prefs: SharedPreferences? = null

    var status by mutableStateOf<BookStatus?>(null)
    /** null は「すべて」、"" は「未分類」 */
    var genre by mutableStateOf<String?>(null)
    /** シリーズの見分け（[SeriesIndex.key]）。null は「すべて」、"" はシリーズなし */
    var series by mutableStateOf<String?>(null)
    var score by mutableStateOf<ScoreBand?>(null)
    var query by mutableStateOf("")
    private var bySeriesState by mutableStateOf(true)
    /** シリーズごとにまとめて並べる（アプリを閉じても覚えておく） */
    var bySeries: Boolean
        get() = bySeriesState
        set(v) { bySeriesState = v; prefs?.edit()?.putBoolean("bySeries", v)?.apply() }
    private var openState by mutableStateOf<Set<String>>(emptySet())
    /** 開いているシリーズ（アプリを閉じても覚えておく） */
    val opened: Set<String> get() = openState

    fun init(context: Context) {
        val p = context.getSharedPreferences("shelf", Context.MODE_PRIVATE)
        prefs = p
        bySeriesState = p.getBoolean("bySeries", true)
        openState = p.getStringSet("opened", emptySet())!!.toSet()
    }

    fun toggleOpen(key: String) {
        openState = if (key in openState) openState - key else openState + key
        prefs?.edit()?.putStringSet("opened", openState)?.apply()
    }

    val active: Boolean
        get() = status != null || genre != null || series != null || score != null || query.isNotBlank()

    fun clear() {
        status = null; genre = null; series = null; score = null; query = ""
    }

    fun matches(b: Book, index: SeriesIndex): Boolean {
        val q = query.trim()
        return (status == null || b.status == status) &&
            (genre == null || b.genre == genre) &&
            (series == null || index.key(b) == series) &&
            (score == null || Level.bookLevel(b).let { it > 0 && Level.step50(it) in score!!.range }) &&
            (q.isEmpty() || b.title.contains(q, ignoreCase = true) || index.name(b).contains(q, ignoreCase = true))
    }
}

/**
 * 本棚の本を、シリーズ（続きもの）ごとに分ける。
 * 本文の「作品:」の行で付いた作品名があればそれで、なければ共有フォルダの inbox で入っていたフォルダで分ける。
 * 同じフォルダに作品名の付いた本があれば、付いていない本もその作品に入れる。
 * inbox の直下や「other」など1話だけのものを置くフォルダの本、手で追加した本はシリーズなし（キーが ""）。
 */
class SeriesIndex(books: List<Book>) {
    private val keys = HashMap<String, String>()
    private val names = HashMap<String, String>()
    private val byFile = HashSet<String>()

    init {
        // フォルダごとに、そこで一番多く付いている作品名
        val folderTag = books.filter { it.folder.isNotEmpty() && it.series.isNotEmpty() }
            .groupBy { it.folder }
            .mapValues { (_, l) -> l.groupingBy { it.series }.eachCount().maxBy { it.value }.key }
        fun keyOf(b: Book): String = when {
            b.series.isNotEmpty() -> "作品:" + b.series
            b.folder.isNotEmpty() && !isLoose(b.folder) ->
                folderTag[b.folder]?.let { "作品:$it" } ?: ("フォルダ:" + b.folder)
            else -> ""
        }
        books.forEach { keys[it.id] = keyOf(it) }
        books.groupBy { keys[it.id]!! }.forEach { (k, list) ->
            names[k] = when {
                k.isEmpty() -> ""
                k.startsWith("作品:") -> k.removePrefix("作品:")
                else -> folderName(k.removePrefix("フォルダ:"), list.map { it.title })
            }
            // ファイル名に番号があれば、シリーズの中はファイル名の順に並べる（タイトルに番号がないことがあるので）
            if (k.isNotEmpty() && list.all { it.file.isNotEmpty() } &&
                list.all { it.file.any(Char::isDigit) } && !list.all { it.title.any(Char::isDigit) }
            ) byFile.add(k)
        }
    }

    fun key(b: Book): String = keys[b.id] ?: ""
    fun name(b: Book): String = names[key(b)] ?: ""
    fun nameOf(key: String): String = names[key] ?: ""

    /** シリーズの中の並べ順（話数の順） */
    fun inOrder(key: String, list: List<Book>): List<Book> =
        if (key in byFile) list.sortedWith(compareBy<Book, String>(TextUtil.naturalOrder) { it.file })
        else list.sortedWith(compareBy<Book, String>(TextUtil.naturalOrder) { it.title }.thenBy { it.file })

    companion object {
        private val LOOSE = setOf("other", "others", "misc", "single", "singles", "oneshot", "one-shot", "その他", "単発")

        /** 1話だけのものを集めるフォルダか */
        fun isLoose(folder: String) = folder.substringAfterLast('/').lowercase() in LOOSE

        private val SEPARATORS = "-–—_:：（(［[「#＃第".toSet()
        private val TRAIL = " 0123456789０１２３４５６７８９-–—_:：.,、。（(［[「#＃第".toSet()

        /**
         * フォルダにまとまった本のシリーズ名。タイトルの共通する頭（「Fabre's Insects 03 …」なら Fabre's Insects）、
         * うまく取れなければフォルダ名（bird-science → Bird Science）
         */
        fun folderName(folder: String, titles: List<String>): String {
            if (titles.size >= 2) {
                var p = titles.reduce { a, b -> a.commonPrefixWith(b, ignoreCase = true) }
                // 単語の途中で切れていたら、単語の切れ目まで戻す（英語のタイトル）
                if (p.isNotEmpty() && p.last().isLetter() && p.last().code < 0x3000 &&
                    titles.any { it.length > p.length && it[p.length].isLetter() }
                ) p = p.dropLastWhile { it.isLetter() }
                val head = p.trimEnd { it in TRAIL }
                // 頭のあとが番号か区切り（「03」「:」「（」など）のときだけシリーズ名とみなす（「Why Birds Sing / Fly」は取らない）
                val cut = p.substring(head.length)
                if (head.length >= 4 && cut.any { it.isDigit() || it in SEPARATORS }) return head
            }
            return folder.substringAfterLast('/').split('-', '_', ' ').filter { it.isNotEmpty() }
                .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        }
    }
}
