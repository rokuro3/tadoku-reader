package com.rokuro3.tadoku.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 家の PC の中継とのやりとり。中継は AI PDF リーダー（rokuro3/claude-pdf-reader）の
 * relay/ai-pdf-relay.mjs をそのまま使う（同じ PC・同じ合言葉で、両方のアプリから使える）。
 * 中継は PC の公式の Antigravity CLI（agy acp）に質問を渡し、回答を1行ずつ返す。
 * 合言葉（トークン）を送るので、Tailscale のアドレスか *.ts.net の名前にだけつなぐ。
 */
object Relay {
    class RelayError(message: String) : IOException(message)

    const val SETUP_URL = "https://github.com/rokuro3/claude-pdf-reader/blob/claude/android-app/relay/README.md"

    private lateinit var prefs: SharedPreferences

    var host by mutableStateOf(""); private set
    var port by mutableStateOf(8765); private set
    var token by mutableStateOf(""); private set

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("relay", Context.MODE_PRIVATE)
        host = prefs.getString("host", "")!!
        port = prefs.getInt("port", 8765)
        token = prefs.getString("token", "")!!
    }

    fun save(host: String, port: Int, token: String) {
        this.host = host.trim(); this.port = port; this.token = token.trim()
        prefs.edit().putString("host", this.host).putInt("port", port).putString("token", this.token).apply()
    }

    val configured: Boolean get() = host.isNotBlank() && token.isNotBlank()

    /** 本ごとの会話（中継の agy のセッション）。同じ本の質問は前の質問の続きとして聞ける */
    fun sessionFor(bookId: String): String? = prefs.getString("session-$bookId", null)
    fun setSession(bookId: String, session: String?) {
        prefs.edit().apply { if (session == null) remove("session-$bookId") else putString("session-$bookId", session) }.apply()
    }

    /** 中継は会話の区別に16進の ID を使う（PDF リーダーの論文 ID と重ならないよう、前置きをつけてハッシュする） */
    fun conversationId(bookId: String): String =
        MessageDigest.getInstance("SHA-256").digest("tadoku-reader:$bookId".toByteArray())
            .joinToString("") { "%02x".format(it) }.take(32)

    /** 100.64.0.0/10、fd7a:115c:a1e0::/48、*.ts.net（MagicDNS の名前）なら true */
    fun isTailscaleHost(host: String): Boolean {
        val h = host.trim().trim('[', ']').lowercase()
        if (h.endsWith(".ts.net")) return true
        val v4 = Regex("""^(\d+)\.(\d+)\.(\d+)\.(\d+)$""").find(h)
        if (v4 != null) {
            val (a, b) = v4.destructured
            return a.toInt() == 100 && b.toInt() in 64..127
        }
        return h.startsWith("fd7a:115c:a1e0:")
    }

    private fun base(): String {
        val h = host.trim()
        if (!isTailscaleHost(h)) throw RelayError("PCのアドレスはTailscaleのもの（100.で始まる数字か、.ts.netで終わる名前）を入れてください")
        val hostPart = if (h.contains(':') && !h.startsWith("[")) "[$h]" else h
        return "http://$hostPart:$port"
    }

    private fun connect(path: String, method: String, readTimeoutMs: Int): HttpURLConnection {
        val c = URL(base() + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 6000
        c.readTimeout = readTimeoutMs
        c.setRequestProperty("Authorization", "Bearer $token")
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        c.instanceFollowRedirects = false
        return c
    }

    private fun errorOf(c: HttpURLConnection): String {
        val body = runCatching { c.errorStream?.bufferedReader()?.readText() }.getOrNull()
        val msg = runCatching { JSONObject(body ?: "").optString("error") }.getOrNull()
        return when (c.responseCode) {
            401 -> "合言葉が違います（PCで node ai-pdf-relay.mjs --show を実行すると表示されます）"
            409 -> "前の質問への回答中です"
            else -> msg?.ifEmpty { null } ?: "PCの中継がエラーを返しました（${c.responseCode}）"
        }
    }

    /** つながるか確かめる（設定のボタン） */
    fun health(): String {
        val c = connect("/v1/health", "GET", 8000)
        try {
            if (c.responseCode != 200) throw RelayError(errorOf(c))
            val o = JSONObject(c.inputStream.bufferedReader().readText())
            if (!o.optBoolean("agy", true)) throw RelayError("PCにはつながりましたが、PCで agy コマンドが見つかりません")
            return "家のPCにつながりました"
        } finally {
            c.disconnect()
        }
    }

    /**
     * 質問を送り、回答を1行ずつ受け取る。onEvent には中継の JSON（t = session / chunk / done / resume_failed）。
     * holder に接続を入れておくので、止めたいときは cancel() する。
     */
    fun ask(conversation: String, session: String?, text: String, holder: Array<HttpURLConnection?>, onEvent: (JSONObject) -> Unit) {
        val c = connect("/v1/ask", "POST", 15 * 60_000)
        holder[0] = c
        try {
            c.doOutput = true
            val body = JSONObject().put("paper", conversation).put("session", session ?: JSONObject.NULL).put("text", text)
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (c.responseCode != 200) throw RelayError(errorOf(c))
            c.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    if (line.isBlank()) continue
                    val o = runCatching { JSONObject(line) }.getOrNull() ?: continue
                    onEvent(o)
                }
            }
        } finally {
            holder[0] = null
            c.disconnect()
        }
    }

    fun cancel(conversation: String) {
        runCatching {
            val c = connect("/v1/cancel", "POST", 5000)
            c.doOutput = true
            c.outputStream.use { it.write(JSONObject().put("paper", conversation).toString().toByteArray()) }
            c.responseCode
            c.disconnect()
        }
    }

    /** つながらない理由をわかりやすくする */
    fun describe(e: Throwable): String = when (e) {
        is RelayError -> e.message ?: "エラー"
        is java.net.SocketTimeoutException -> "家のPCから返事がありません（PCが起きているか、Tailscaleがつながっているか確かめてください）"
        is java.net.ConnectException, is java.net.NoRouteToHostException ->
            "家のPCにつながりません（PCの電源、Tailscale、中継プログラムが動いているか確かめてください）"
        is java.net.UnknownHostException -> "PCの名前が見つかりません（スマホのTailscaleがオンか確かめてください）"
        else -> "家のPCとの通信に失敗しました: ${e.message ?: e.javaClass.simpleName}"
    }
}
