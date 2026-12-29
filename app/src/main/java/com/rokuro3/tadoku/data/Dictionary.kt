package com.rokuro3.tadoku.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.zip.GZIPInputStream

/**
 * アプリに入れた辞書。どちらもネット接続なしで引ける。
 *  - 英和: EJDict-hand（パブリックドメイン、約4万6千語）assets/ejdict.txt
 *  - 英英: Open English WordNet 2026（CC BY 4.0、約12万8千語）assets/oewn-en.txt.gz
 *    （AI PDF リーダー rokuro3/claude-pdf-reader の dict/ と同じファイル。tools/build_english_dict.py で作ったもの）
 * どちらも「見出し語<TAB>意味 / 意味」の形なので、同じ EjDict で引く（活用形の推測も同じ）。
 * 初めて引くときに読み込む。
 */
object Dictionary {
    enum class Kind { EJ, EE }

    private lateinit var appContext: Context
    private val lock = Mutex()
    private val dicts = HashMap<Kind, EjDict>()

    /** 辞書で最後に見たほう（英和か英英） */
    var lastKind: Kind
        get() = runCatching { Kind.valueOf(prefs().getString("kind", "EJ")!!) }.getOrDefault(Kind.EJ)
        set(k) { prefs().edit().putString("kind", k.name).apply() }

    private fun prefs() = appContext.getSharedPreferences("dictionary", Context.MODE_PRIVATE)

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private suspend fun load(kind: Kind): EjDict = dicts[kind] ?: lock.withLock {
        dicts[kind] ?: withContext(Dispatchers.IO) {
            val stream = when (kind) {
                Kind.EJ -> appContext.assets.open("ejdict.txt")
                // ビルドのとき .gz は展開されて oewn-en.txt として入ることがあるので、先にそちらを探す
                Kind.EE -> runCatching { appContext.assets.open("oewn-en.txt") }.getOrElse {
                    GZIPInputStream(appContext.assets.open("oewn-en.txt.gz"), 1 shl 16)
                }
            }
            stream.bufferedReader(Charsets.UTF_8).useLines { lines -> EjDict(lines) { Level.rank(it) } }
        }.also { dicts[kind] = it }
    }

    /** 先に読み込んでおく（本を開いたとき）。英英は最後に英英を見ていたときだけ */
    suspend fun preload() {
        runCatching { load(Kind.EJ) }
        if (lastKind == Kind.EE) runCatching { load(Kind.EE) }
    }

    /** 単語を引く。辞書に無ければ null */
    suspend fun lookup(word: String, kind: Kind = Kind.EJ): EjDict.Result? = withContext(Dispatchers.Default) {
        load(kind).lookup(word)
    }
}
