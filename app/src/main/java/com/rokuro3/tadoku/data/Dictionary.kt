package com.rokuro3.tadoku.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * アプリに入れた英和辞書（assets/ejdict.txt、EJDict-hand・パブリックドメイン、約4万6千語）。
 * ネット接続なしで引ける。初回に読み込む（1秒もかからない）。
 */
object Dictionary {
    private lateinit var appContext: Context
    private val lock = Mutex()
    @Volatile private var dict: EjDict? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private suspend fun load(): EjDict = dict ?: lock.withLock {
        dict ?: withContext(Dispatchers.IO) {
            appContext.assets.open("ejdict.txt").bufferedReader().useLines { lines ->
                EjDict(lines) { Level.rank(it) }
            }
        }.also { dict = it }
    }

    /** 先に読み込んでおく（本を開いたとき） */
    suspend fun preload() { runCatching { load() } }

    /** 単語を引く。辞書に無ければ null */
    suspend fun lookup(word: String): EjDict.Result? = withContext(Dispatchers.Default) {
        load().lookup(word)
    }
}
