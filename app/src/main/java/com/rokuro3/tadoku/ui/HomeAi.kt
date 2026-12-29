package com.rokuro3.tadoku.ui

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.rokuro3.tadoku.data.Level
import com.rokuro3.tadoku.data.Relay
import com.rokuro3.tadoku.data.Repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection

/** 家の PC の AI とのやりとり（1回分の質問と回答） */
internal class AiTurn(val question: String) {
    var answer by mutableStateOf("")
    var error by mutableStateOf<String?>(null)
    var done by mutableStateOf(false)
    var stopped by mutableStateOf(false)
}

/** 文の訳と説明をたのむ質問文（Gemini に送るものと同じ） */
internal fun sentencePrompt(lk: Lookup): String =
    "次の英文を自然な日本語に訳して、文の組み立てやわかりにくい語句を簡単に説明してください。" +
        (if (lk.word != null) "特に「${lk.word}」の意味と使い方も教えてください。" else "") +
        "\n\n英文: ${lk.sentence}"

/** 新しい会話の最初につける前置き。中継の決まり文句は論文向けなので、ここで多読の場面だと伝える */
private fun preamble(bookTitle: String): String {
    val est = runCatching { Level.estimate(Repo.allBooks()) }.getOrNull()
    val level = est?.let { "（読む力の目安はTOEIC ${Level.step50(it.score)}点くらい）" } ?: ""
    return "これは英語多読アプリ「多読リーダー」からの質問です。論文ではなく、英語を学んでいる人が" +
        "本「$bookTitle」を読みながら聞いています$level。" +
        "このあとの質問には、学習者にわかるやさしい日本語で、短めに答えてください。"
}

/**
 * 訳の画面の下に出す、家の PC の AI の回答欄。
 * 同じ本の質問は、PC の agy の同じ会話の続きとして聞く（本ごとに会話を分ける）。
 */
@Composable
internal fun HomeAiPanel(bookId: String, bookTitle: String, first: String, onUseGemini: () -> Unit) {
    val scope = rememberCoroutineScope()
    val main = remember { Handler(Looper.getMainLooper()) }
    val turns = remember { mutableStateListOf<AiTurn>() }
    var busy by remember { mutableStateOf(false) }
    var stopping by remember { mutableStateOf(false) }
    var unreachable by remember { mutableStateOf(false) }
    var follow by remember { mutableStateOf("") }
    val holder = remember { arrayOfNulls<HttpURLConnection>(1) }
    var job by remember { mutableStateOf<Job?>(null) }
    val conv = remember(bookId) { Relay.conversationId(bookId) }

    fun stop() {
        if (!busy) return
        stopping = true
        Thread { Relay.cancel(conv); runCatching { holder[0]?.disconnect() } }.start()
    }

    fun ask(question: String) {
        if (busy) return
        val turn = AiTurn(question)
        turns.add(turn)
        busy = true
        stopping = false
        unreachable = false
        job = scope.launch {
            var received = false
            suspend fun once(session: String?, text: String): JSONObject? = withContext(Dispatchers.IO) {
                var done: JSONObject? = null
                Relay.ask(conv, session, text, holder) { ev ->
                    when (ev.optString("t")) {
                        "session" -> Relay.setSession(bookId, ev.optString("id").ifEmpty { null })
                        "chunk" -> {
                            val t = ev.optString("text")
                            received = true
                            main.post { turn.answer += t }
                        }
                        "done", "resume_failed" -> done = ev
                    }
                }
                done
            }
            try {
                val session = Relay.sessionFor(bookId)
                val fresh = { preamble(bookTitle) + "\n\n" + question }
                var done = once(session, if (session == null) fresh() else question)
                if (done?.optString("t") == "resume_failed" && !stopping) {
                    // PC の会話が見つからない（PC を再起動したなど）ときは、新しい会話で聞き直す
                    Relay.setSession(bookId, null)
                    done = once(null, fresh())
                }
                when {
                    done == null -> if (stopping) turn.stopped = true else turn.error = "回答が途中で切れました"
                    done.optBoolean("stopped") -> turn.stopped = true
                    !done.optBoolean("ok") -> turn.error = done.optString("error").ifEmpty { "AIがエラーを返しました" }
                }
            } catch (e: Exception) {
                if (stopping) turn.stopped = true
                else {
                    turn.error = Relay.describe(e)
                    unreachable = !received && e !is Relay.RelayError
                }
            }
            turn.done = true
            busy = false
            stopping = false
        }
    }

    // 画面を開いたらすぐ最初の質問を送る。閉じたら回答中でも止める
    DisposableEffect(first) {
        ask(first)
        onDispose { if (busy) { Thread { Relay.cancel(conv); runCatching { holder[0]?.disconnect() } }.start() }; job?.cancel() }
    }

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp)
    ) {
        Text("家のPCのAI（Antigravity）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        turns.forEachIndexed { i, t ->
            if (i > 0) {
                Spacer(Modifier.height(10.dp))
                Text("Q. ${t.question}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(4.dp))
            if (t.answer.isNotEmpty()) {
                Text(markdownLite(t.answer), style = MaterialTheme.typography.bodyLarge)
            } else if (!t.done) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.height(16.dp).padding(end = 8.dp), strokeWidth = 2.dp)
                    Text("家のPCに聞いています…", style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (t.stopped) Text("（止めました）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            t.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        }
        Spacer(Modifier.height(8.dp))
        if (busy) {
            TextButton({ stop() }, enabled = !stopping) { Text(if (stopping) "止めています…" else "止める") }
        } else {
            if (unreachable) {
                TextButton(onUseGemini) { Text("Geminiアプリで聞く") }
            }
            OutlinedTextField(
                follow, { follow = it }, Modifier.fillMaxWidth(),
                label = { Text("続けて質問する") }, maxLines = 4,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(enabled = follow.isNotBlank(), onClick = { val q = follow.trim(); follow = ""; ask(q) }) { Text("送る") }
            }
        }
    }
}

/**
 * AI の回答の Markdown を、そのまま読める程度に整える（**太字**・見出し・箇条書き・`コード`）。
 * 表や数式は書かれたまま出す。
 */
internal fun markdownLite(md: String): AnnotatedString = buildAnnotatedString {
    val lines = md.replace("\r", "").split('\n')
    lines.forEachIndexed { li, raw ->
        var line = raw
        val heading = Regex("^#{1,6}\\s+").find(line)
        if (heading != null) line = line.substring(heading.range.last + 1)
        Regex("^(\\s*)[-*+]\\s+").find(line)?.let { m -> line = m.groupValues[1] + "・" + line.substring(m.range.last + 1) }
        line = line.replace("`", "")
        if (heading != null) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(line.replace("**", "")) }
        } else {
            var bold = false
            var i = 0
            while (i < line.length) {
                if (line.startsWith("**", i)) { bold = !bold; i += 2; continue }
                val c = line[i]
                if (bold) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(c) } else append(c)
                i++
            }
        }
        if (li < lines.size - 1) append('\n')
    }
}

/** 記録画面の「家のPCのAI」の設定（AI PDF リーダーと同じ中継・同じ3つを入れる） */
@Composable
internal fun HomeAiSettings() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var host by remember { mutableStateOf(Relay.host) }
    var port by remember { mutableStateOf(Relay.port.toString()) }
    var token by remember { mutableStateOf(Relay.token) }
    var showToken by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }

    fun save(): Boolean {
        val p = port.trim().toIntOrNull()
        if (p == null || p !in 1..65535) {
            status = "ポート番号は 1〜65535 の数字です"
            return false
        }
        if (host.isNotBlank() && !Relay.isTailscaleHost(host)) {
            status = "PCのアドレスはTailscaleのもの（100.で始まる数字か、.ts.netで終わる名前）を入れてください"
            return false
        }
        Relay.save(host, p, token)
        return true
    }

    Column(Modifier.fillMaxWidth()) {
        Text("家のPCのAI", style = MaterialTheme.typography.titleMedium)
        Text(
            "家のPCで AI PDF リーダーの中継プログラムを動かしていれば、同じ3つを入れると、訳の画面の「家のPCに聞く」で" +
                "PCの Antigravity の回答をこのアプリの中に出せます。空にしておくと「Geminiに聞く」だけになります。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            host, { host = it }, Modifier.fillMaxWidth(), label = { Text("PCのアドレス（例 100.101.102.103）") }, singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            port, { port = it }, Modifier.fillMaxWidth(), label = { Text("ポート番号") }, singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            token, { token = it }, Modifier.fillMaxWidth(), label = { Text("合言葉") }, singleLine = true,
            visualTransformation = if (showToken) androidx.compose.ui.text.input.VisualTransformation.None
            else androidx.compose.ui.text.input.PasswordVisualTransformation(),
            trailingIcon = { TextButton({ showToken = !showToken }) { Text(if (showToken) "隠す" else "表示") } },
        )
        Spacer(Modifier.height(8.dp))
        Button(
            enabled = !checking,
            onClick = {
                if (!save()) return@Button
                if (!Relay.configured) {
                    status = "保存しました（アドレスか合言葉が空なので、家のPCには聞きません）"
                    return@Button
                }
                checking = true
                status = "確かめています…"
                scope.launch {
                    status = withContext(Dispatchers.IO) { runCatching { Relay.health() }.getOrElse { Relay.describe(it) } }
                    checking = false
                }
            },
        ) { Text("保存してつながるか確かめる") }
        status?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
        }
        TextButton({
            runCatching {
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(Relay.SETUP_URL)))
            }
        }) { Text("PC側の準備の手順を見る") }
    }
}
