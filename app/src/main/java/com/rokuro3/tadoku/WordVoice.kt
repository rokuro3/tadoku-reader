package com.rokuro3.tadoku

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import java.util.Locale

/**
 * 辞書の画面で単語の発音を聞く（Android標準の TextToSpeech、無料・オフライン）。
 * 本の読み上げ（Speaker）とは別のエンジンにして、本の読み上げの位置を崩さないようにする。
 * アメリカ英語／イギリス英語は、本の読み上げと同じ設定（Speaker.british）を使う。
 */
object WordVoice {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null
    private val main = Handler(Looper.getMainLooper())

    /** 読み上げられないときの説明（null なら問題なし） */
    var message by mutableStateOf<String?>(null)
        private set

    fun speak(context: Context, word: String) {
        message = null
        // 本の読み上げ中なら止めて、単語の音と重ならないようにする
        if (Speaker.playing) Speaker.pause()
        val t = tts
        if (t == null) {
            pending = word
            tts = TextToSpeech(context.applicationContext) { status ->
                main.post {
                    if (status == TextToSpeech.SUCCESS) {
                        ready = true
                        pending?.let { say(it) }
                    } else {
                        tts = null
                        message = "音声読み上げを使えません。端末の設定の「テキスト読み上げ」を確認してください"
                    }
                    pending = null
                }
            }
            return
        }
        if (!ready) { pending = word; return }
        say(word)
    }

    private fun say(word: String) {
        val t = tts ?: return
        val r = runCatching { t.setLanguage(if (Speaker.british) Locale.UK else Locale.US) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            message = "${if (Speaker.british) "イギリス" else "アメリカ"}英語の音声が入っていません。" +
                "端末の設定の「テキスト読み上げ」で英語の音声データを入れてください"
            return
        }
        t.setSpeechRate(0.85f)
        if (t.speak(word, TextToSpeech.QUEUE_FLUSH, null, "word") == TextToSpeech.ERROR) {
            message = "読み上げられませんでした"
        }
    }

    /** スピーカーの絵（Material Icons の volume_up と同じ形。icons-core に無いのでここで作る） */
    val icon: ImageVector by lazy {
        ImageVector.Builder("VolumeUp", 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(
                "M3,9v6h4l5,5V4L7,9H3zM16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v8.05c1.48,-0.73 2.5,-2.25 2.5,-4.02z" +
                    "M14,3.23v2.06c2.89,0.86 5,3.54 5,6.71s-2.11,5.85 -5,6.71v2.06c4.01,-0.91 7,-4.49 7,-8.77s-2.99,-7.86 -7,-8.77z"
            ),
            fill = SolidColor(Color.Black),
        ).build()
    }
}
