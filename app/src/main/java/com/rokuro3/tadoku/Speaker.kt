package com.rokuro3.tadoku

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.rokuro3.tadoku.data.Repo
import com.rokuro3.tadoku.data.TextUtil
import java.util.Locale

/** 聞く範囲：本の段落 from 〜 to（to は含まない） */
data class Segment(val bookId: String, val from: Int, val to: Int)

/** 読み上げる1かたまり（段落。長い段落は分ける） */
data class SpeechItem(val bookTitle: String, val text: String)

/**
 * 英文の読み上げ（Android標準の TextToSpeech）。
 * 段落をまとめて読み上げエンジンに渡すので、画面を消しても続けて読む。
 */
object Speaker {
    private var tts: TextToSpeech? = null
    private lateinit var appContext: Context
    private val main = Handler(Looper.getMainLooper())
    private val prefs get() = appContext.getSharedPreferences("speaker", Context.MODE_PRIVATE)

    var ready by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var index by mutableIntStateOf(0)
        private set
    var items by mutableStateOf<List<SpeechItem>>(emptyList())
        private set
    var rate by mutableFloatStateOf(0.9f)
        private set
    var british by mutableStateOf(false)
        private set
    /** スリープタイマーで止まる時刻（0 ならオフ） */
    var sleepAt by mutableLongStateOf(0L)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    /** 再生が終わったか止まったかを区別するための世代番号 */
    private var generation = 0
    private var pendingPlay = false
    private val sleepRunnable = Runnable { pause(); sleepAt = 0L }

    fun init(context: Context) {
        if (tts != null) return
        appContext = context.applicationContext
        rate = prefs.getFloat("rate", 0.9f)
        british = prefs.getBoolean("british", false)
        tts = TextToSpeech(appContext) { status ->
            main.post {
                if (status == TextToSpeech.SUCCESS) {
                    ready = true
                    applyVoice()
                    if (pendingPlay) { pendingPlay = false; play() }
                } else {
                    message = "音声読み上げを使えません。端末の設定で「テキスト読み上げ」を確認してください"
                }
            }
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) {
                val (gen, i) = parse(id) ?: return
                main.post { if (gen == generation) index = i }
            }

            override fun onDone(id: String) {
                val (gen, i) = parse(id) ?: return
                main.post {
                    if (gen == generation && i >= items.lastIndex) {
                        playing = false
                        index = 0
                    }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(id: String) {
                main.post { message = "読み上げ中にエラーが起きました" }
            }
        })
    }

    private fun parse(id: String): Pair<Int, Int>? {
        val parts = id.split(':')
        if (parts.size != 2) return null
        return (parts[0].toIntOrNull() ?: return null) to (parts[1].toIntOrNull() ?: return null)
    }

    private fun applyVoice() {
        val t = tts ?: return
        val r = t.setLanguage(if (british) Locale.UK else Locale.US)
        message = if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            "${if (british) "イギリス" else "アメリカ"}英語の音声が入っていません。" +
                "端末の設定 →「テキスト読み上げ」→ 音声データをインストールしてください"
        } else null
        t.setSpeechRate(rate)
    }

    /** 聞く範囲を読み込んで、最初から再生する */
    fun load(segments: List<Segment>) {
        val list = mutableListOf<SpeechItem>()
        segments.forEach { seg ->
            val book = Repo.book(seg.bookId) ?: return@forEach
            val paras = TextUtil.splitParagraphs(Repo.bookText(seg.bookId))
            val to = seg.to.coerceAtMost(paras.size)
            for (i in seg.from.coerceIn(0, to) until to) {
                chunk(paras[i]).forEach { list.add(SpeechItem(book.title, it)) }
            }
        }
        start(list)
    }

    /** 渡された段落を読み上げる（ゲームブックの今の場面用） */
    fun loadText(title: String, paragraphs: List<String>) =
        start(paragraphs.flatMap(::chunk).map { SpeechItem(title, it) })

    private fun start(list: List<SpeechItem>) {
        stopEngine()
        items = list
        index = 0
        if (list.isNotEmpty()) {
            if (ready) play() else pendingPlay = true
        }
    }

    /** 読み上げエンジンの上限を超えないよう、長い段落を文ごとに分ける */
    private fun chunk(p: String): List<String> {
        if (p.length <= 1500) return listOf(p)
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        p.split(Regex("(?<=[.!?][\"”’']?)\\s+")).forEach { s ->
            if (sb.length + s.length > 1500 && sb.isNotEmpty()) {
                out.add(sb.toString()); sb.clear()
            }
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(s)
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return out
    }

    fun play() {
        val t = tts ?: return
        if (!ready || items.isEmpty()) return
        if (index > items.lastIndex) index = 0
        generation++
        t.stop()
        t.setSpeechRate(rate)
        for (i in index..items.lastIndex) {
            t.speak(items[i].text, TextToSpeech.QUEUE_ADD, null, "$generation:$i")
        }
        playing = true
    }

    fun pause() {
        stopEngine()
        playing = false
    }

    private fun stopEngine() {
        generation++
        tts?.stop()
    }

    fun toggle() = if (playing) pause() else play()

    fun next() = jump(index + 1)
    fun previous() = jump(index - 1)

    private fun jump(i: Int) {
        if (items.isEmpty()) return
        index = i.coerceIn(0, items.lastIndex)
        if (playing) play()
    }

    fun changeRate(r: Float) {
        rate = r
        prefs.edit().putFloat("rate", r).apply()
        if (playing) play()
    }

    fun changeAccent(uk: Boolean) {
        british = uk
        prefs.edit().putBoolean("british", uk).apply()
        applyVoice()
        if (playing) play()
    }

    /** minutes 分後に止める。0 でオフ */
    fun setSleepTimer(minutes: Int) {
        main.removeCallbacks(sleepRunnable)
        if (minutes <= 0) {
            sleepAt = 0L
        } else {
            sleepAt = System.currentTimeMillis() + minutes * 60_000L
            main.postDelayed(sleepRunnable, minutes * 60_000L)
        }
    }

    /** 端末の音声設定画面を開く（音声データのインストール用） */
    fun openTtsSettings(context: Context) {
        runCatching {
            context.startActivity(android.content.Intent("com.android.settings.TTS_SETTINGS"))
        }
    }
}
