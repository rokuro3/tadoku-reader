package com.rokuro3.tadoku.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rokuro3.tadoku.Segment
import com.rokuro3.tadoku.Speaker
import com.rokuro3.tadoku.Translator
import com.rokuro3.tadoku.WordVoice
import com.rokuro3.tadoku.data.Book
import com.rokuro3.tadoku.data.BookStatus
import com.rokuro3.tadoku.data.Dictionary
import com.rokuro3.tadoku.data.EjDict
import com.rokuro3.tadoku.data.Relay
import com.rokuro3.tadoku.data.Repo
import com.rokuro3.tadoku.data.Sync
import com.rokuro3.tadoku.data.TextUtil
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged

/** 調べたいもの：word があれば単語、なければ文 */
internal data class Lookup(val word: String?, val sentence: String)

@OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)
@Composable
fun ReaderScreen(book: Book, onClose: () -> Unit, onListen: (List<Segment>) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("reader", Context.MODE_PRIVATE) }
    var fontSize by remember { mutableFloatStateOf(prefs.getFloat("fontSize", 19f)) }

    val paragraphs = remember(book.id) { TextUtil.splitParagraphs(Repo.bookText(book.id)) }
    // prefix[i] = 段落 i より前にある語数
    val prefix = remember(paragraphs) {
        val p = IntArray(paragraphs.size + 1)
        paragraphs.forEachIndexed { i, s -> p[i + 1] = p[i] + TextUtil.countWords(s) }
        p
    }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = book.position.coerceIn(0, (paragraphs.size - 1).coerceAtLeast(0))
    )
    var lookup by remember { mutableStateOf<Lookup?>(null) }
    var finishedDialog by remember { mutableStateOf(false) }

    // 単語をタップしたらすぐ引けるよう、英和辞書を先に読み込んでおく
    LaunchedEffect(Unit) { Dictionary.preload() }

    // スクロールして通り過ぎた段落の分だけ「読んだ」と記録する
    LaunchedEffect(book.id) {
        Repo.startSession(book.id)
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .debounce(800)
            .collect { idx ->
                val i = idx.coerceIn(0, paragraphs.size)
                // スクロールで最後まで来て読了になったときも、感想を聞く
                if (Repo.recordProgress(book.id, i.coerceAtMost(paragraphs.size - 1), prefix[i])) finishedDialog = true
            }
    }
    DisposableEffect(book.id) {
        Repo.openBookId = book.id
        onDispose {
            val i = listState.firstVisibleItemIndex.coerceIn(0, paragraphs.size)
            Repo.recordProgress(book.id, i.coerceAtMost(paragraphs.size - 1), prefix[i])
            if (Repo.openBookId == book.id) Repo.openBookId = null
            Sync.syncAsync()
        }
    }

    val live = Repo.book(book.id) ?: book
    val pct = (listState.firstVisibleItemIndex.coerceAtMost(paragraphs.size).let { prefix[it] }.toFloat() /
        prefix.last().coerceAtLeast(1) * 100).toInt()

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // ---- 上のバー ----
        Surface(color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
            Column(Modifier.statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClose) { Icon(Icons.Filled.ArrowBack, "戻る") }
                    Text(
                        live.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    TextButton({
                        onListen(listOf(Segment(book.id, listState.firstVisibleItemIndex, paragraphs.size)))
                    }) { Text("聞く", color = MaterialTheme.colorScheme.onPrimary) }
                    TextButton({ fontSize = (fontSize - 1).coerceAtLeast(13f); prefs.edit().putFloat("fontSize", fontSize).apply() }) {
                        Text("A−", color = MaterialTheme.colorScheme.onPrimary)
                    }
                    TextButton({ fontSize = (fontSize + 1).coerceAtMost(32f); prefs.edit().putFloat("fontSize", fontSize).apply() }) {
                        Text("A＋", color = MaterialTheme.colorScheme.onPrimary)
                    }
                }
                LinearProgressIndicator(
                    progress = { pct / 100f },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = MaterialTheme.colorScheme.secondary,
                    trackColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.2f),
                )
            }
        }

        // ---- 本文 ----
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy((fontSize * 0.8f).dp),
            contentPadding = PaddingValues(top = 12.dp),
        ) {
            // 段落の番号＝リストの番号になるよう、先頭に余計な項目は置かない
            itemsIndexed(paragraphs) { _, para ->
                Paragraph(
                    para, fontSize,
                    onTap = { off ->
                        TextUtil.wordAt(para, off)?.let { w ->
                            lookup = Lookup(w, TextUtil.sentenceAt(para, off))
                            Repo.countLookup(book.id)
                        }
                    },
                    onLongPress = { off ->
                        lookup = Lookup(null, TextUtil.sentenceAt(para, off))
                        Repo.countLookup(book.id)
                    },
                )
            }
            item {
                Column(
                    Modifier.fillMaxWidth().padding(24.dp).navigationBarsPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("— おわり —", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(16.dp))
                    if (live.status != BookStatus.FINISHED) {
                        Button({
                            Repo.recordProgress(book.id, paragraphs.size - 1, prefix.last())
                            finishedDialog = true
                        }) { Text("読み終えた！（%,d語を記録）".format(live.totalWords - live.wordsRead)) }
                    } else {
                        Text("読了済み（${live.finishCount}回）", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton({ Repo.reread(book.id) }) { Text("もう一度読む（語数を数え直す）") }
                    }
                    Spacer(Modifier.height(48.dp))
                }
            }
        }
    }

    // 翻訳シート
    lookup?.let { lk ->
        ModalBottomSheet(onDismissRequest = { lookup = null }) {
            LookupSheet(lk, book.id, live.title, onDone = { lookup = null })
        }
    }

    if (finishedDialog) {
        AlertDialog(
            onDismissRequest = { finishedDialog = false },
            title = { Text("読了おめでとう！") },
            text = {
                Column {
                    Text(
                        "「${live.title}」を読み終えました。\n" +
                            "今日 %,d 語 ・ 累計 %,d 語 ・ 読了 ${Repo.totalFinished} 冊".format(
                                Repo.wordsOn(Repo.today()), Repo.totalWords,
                            )
                    )
                    Spacer(Modifier.height(16.dp))
                    Text("読んでみてどうでしたか？", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    FeelingButtons(live.feeling) { Repo.setFeeling(book.id, it) }
                }
            },
            confirmButton = { TextButton({ finishedDialog = false; onClose() }) { Text("本棚へ") } },
            dismissButton = { TextButton({ finishedDialog = false }) { Text("閉じる") } },
        )
    }
}

@Composable
internal fun Paragraph(text: String, fontSize: Float, onTap: (Int) -> Unit, onLongPress: (Int) -> Unit) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val tap by rememberUpdatedState(onTap)
    val longPress by rememberUpdatedState(onLongPress)
    Text(
        text = text,
        fontSize = fontSize.sp,
        lineHeight = (fontSize * 1.6f).sp,
        fontFamily = FontFamily.Serif,
        color = MaterialTheme.colorScheme.onBackground,
        onTextLayout = { layout = it },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .pointerInput(text) {
                detectTapGestures(
                    onTap = { pos -> layout?.let { tap(it.getOffsetForPosition(pos)) } },
                    onLongPress = { pos -> layout?.let { longPress(it.getOffsetForPosition(pos)) } },
                )
            },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LookupSheet(lk: Lookup, bookId: String, bookTitle: String, onDone: () -> Unit) {
    var wordJa by remember(lk) { mutableStateOf<String?>(null) }
    var sentenceJa by remember(lk) { mutableStateOf<String?>(null) }
    // 文の訳は Google 翻訳アプリで出す。アプリが無いときだけ端末内の機械翻訳をここに出す
    var wantSentence by remember(lk) { mutableStateOf(false) }
    // 単語は英和辞典で引く。辞書に無いときだけ機械翻訳
    var dict by remember(lk) { mutableStateOf<EjDict.Result?>(null) }
    var dictDone by remember(lk) { mutableStateOf(lk.word == null) }
    var wantWordMt by remember(lk) { mutableStateOf(false) }
    var showAll by remember(lk) { mutableStateOf(false) }
    // 英和と英英のどちらを見ているか（最後に見たほうを覚えておく）
    var kind by remember { mutableStateOf(Dictionary.lastKind) }
    var ee by remember(lk) { mutableStateOf<EjDict.Result?>(null) }
    var eeDone by remember(lk) { mutableStateOf(false) }
    // 家の PC の AI に聞いた質問（null ならまだ聞いていない）
    var homeAsk by remember(lk) { mutableStateOf<String?>(null) }
    var error by remember(lk) { mutableStateOf<String?>(null) }
    var saved by remember(lk) { mutableStateOf(false) }
    val context = LocalContext.current
    val translateSentence = {
        if (!openGoogleTranslate(context, lk.sentence)) wantSentence = true
    }

    LaunchedEffect(lk) {
        // 長押し（文だけ）のときは、すぐ Google 翻訳の小さな画面を開く
        if (lk.word == null) translateSentence()
        if (lk.word != null) {
            val r = runCatching { Dictionary.lookup(lk.word) }.getOrNull()
            dict = r
            dictDone = true
            if (r == null) wantWordMt = true
        }
    }
    LaunchedEffect(lk, kind) {
        if (lk.word != null && kind == Dictionary.Kind.EE && !eeDone) {
            ee = runCatching { Dictionary.lookup(lk.word, Dictionary.Kind.EE) }.getOrNull()
            eeDone = true
        }
    }
    LaunchedEffect(lk, wantWordMt) {
        if (lk.word != null && wantWordMt && wordJa == null) {
            try { wordJa = Translator.translate(lk.word) } catch (e: Exception) { error = e.message }
        }
    }
    LaunchedEffect(lk, wantSentence) {
        if (wantSentence && sentenceJa == null) {
            try { sentenceJa = Translator.translate(lk.sentence) } catch (e: Exception) { error = e.message }
        }
    }
    // 単語帳に入れる訳：辞書の最初のいくつかの意味（無ければ機械翻訳）
    val meaning = dict?.let { EjDict.shortMeaning(it) } ?: wordJa

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp).padding(bottom = 32.dp)
    ) {
        if ((wantWordMt || wantSentence) && !Translator.modelReady && error == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.height(16.dp).padding(end = 8.dp), strokeWidth = 2.dp)
                Text("翻訳モデルを準備中（初回のみ約30MBをダウンロード）", style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(12.dp))
        }
        // 長押しで一部だけ選んでコピーもできるように、選択可能にしておく
        SelectionContainer {
            Column {
                if (lk.word != null) {
                    TabRow(selectedTabIndex = if (kind == Dictionary.Kind.EE) 1 else 0) {
                        Tab(selected = kind == Dictionary.Kind.EJ, onClick = { kind = Dictionary.Kind.EJ; Dictionary.lastKind = kind }, text = { Text("英和") })
                        Tab(selected = kind == Dictionary.Kind.EE, onClick = { kind = Dictionary.Kind.EE; Dictionary.lastKind = kind }, text = { Text("英英") })
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(lk.word, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        // 発音を聞く（端末の読み上げ。アメリカ／イギリスは本の読み上げと同じ設定）
                        IconButton({ WordVoice.speak(context, lk.word) }) {
                            Icon(WordVoice.icon, "発音を聞く", tint = MaterialTheme.colorScheme.primary)
                        }
                        TextButton({
                            Speaker.changeAccent(!Speaker.british)
                            WordVoice.speak(context, lk.word)
                        }) {
                            Text(if (Speaker.british) "イギリス英語" else "アメリカ英語", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    WordVoice.message?.let { msg ->
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        TextButton({ Speaker.openTtsSettings(context) }) { Text("読み上げの設定を開く") }
                    }
                    val d = dict
                    if (kind == Dictionary.Kind.EE) {
                        EnglishEntries(lk.word, ee, eeDone, showAll) { showAll = true }
                    } else if (d != null) {
                        d.base?.let {
                            Text("もとの形: $it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        var hidden = 0
                        d.entries.forEachIndexed { i, e ->
                            val limit = if (showAll) Int.MAX_VALUE else if (i == 0) 5 else 3
                            Spacer(Modifier.height(if (i == 0) 4.dp else 12.dp))
                            // 2つ目からは見出し（went → go など）も出す
                            if (i > 0 || !e.headword.equals(lk.word, ignoreCase = true)) {
                                Text(e.headword, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }
                            e.pron?.let {
                                Text("［$it］", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            e.senses.take(limit).forEachIndexed { n, s ->
                                Text(
                                    senseText(if (e.senses.size > 1) "${n + 1}. $s" else s),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            hidden += (e.senses.size - limit).coerceAtLeast(0)
                        }
                        if (hidden > 0) {
                            TextButton({ showAll = true }) { Text("ほかの意味も見る（${hidden}件）") }
                        }
                        Text("英和辞書: EJDict-hand", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (!dictDone) {
                        Text("…", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    if (wantWordMt && kind == Dictionary.Kind.EJ) {
                        Spacer(Modifier.height(8.dp))
                        if (d != null) Text("機械翻訳", style = MaterialTheme.typography.labelMedium)
                        Text(wordJa ?: "…", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(16.dp))
                }
                Text(lk.sentence, style = MaterialTheme.typography.bodyLarge, fontFamily = FontFamily.Serif)
                if (wantSentence) {
                    Spacer(Modifier.height(8.dp))
                    Text(sentenceJa ?: "…", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        error?.let {
            Spacer(Modifier.height(8.dp))
            Text("翻訳できませんでした（初回はネット接続が必要です）: $it", color = MaterialTheme.colorScheme.error)
        }
        homeAsk?.let { q ->
            Spacer(Modifier.height(16.dp))
            HomeAiPanel(bookId, bookTitle, q, onUseGemini = { askAi(context, lk, gemini = true) })
        }
        Spacer(Modifier.height(20.dp))
        // ほかのAIアプリや辞書で調べる用
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (lk.word != null) {
                OutlinedButton({ copy(context, lk.word) }) { Text("単語をコピー") }
            }
            OutlinedButton({ copy(context, lk.sentence) }) { Text("文をコピー") }
            // 家の PC の中継を設定してあれば、アプリの中で回答を出す（Gemini アプリも残す）
            if (Relay.configured && homeAsk == null) {
                Button(
                    onClick = { homeAsk = sentencePrompt(lk) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary,
                    ),
                ) { Text("家のPCに聞く") }
            }
            if (Relay.configured) {
                OutlinedButton({ askAi(context, lk, gemini = true) }) { Text("Geminiに聞く") }
            } else {
                Button(
                    onClick = { askAi(context, lk, gemini = true) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary,
                    ),
                ) { Text("Geminiに聞く") }
            }
            TextButton({ askAi(context, lk, gemini = false) }) { Text("他のAIアプリ") }
        }
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ translateSentence() }) { Text(if (lk.word == null) "Google翻訳をもう一度" else "文をGoogle翻訳") }
            if (lk.word != null && dict != null && !wantWordMt) {
                OutlinedButton({ wantWordMt = true }) { Text("機械翻訳も見る") }
            }
            if (lk.word != null) {
                Button(
                    enabled = meaning != null && !saved,
                    onClick = {
                        Repo.addVocab(lk.word, meaning ?: "", lk.sentence, bookTitle)
                        saved = true
                    },
                ) { Text(if (saved) "追加しました" else "単語帳に追加") }
            }
            TextButton(onDone) { Text("閉じる") }
        }
    }
}

/** 英英辞書（Open English WordNet）の結果 */
@Composable
private fun EnglishEntries(word: String, r: EjDict.Result?, done: Boolean, showAll: Boolean, onShowAll: () -> Unit) {
    if (r == null) {
        Text(
            if (done) "英英辞書に見つかりませんでした" else "英英辞書を読み込んでいます…",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    r.base?.let { Text("base form: $it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    var hidden = 0
    r.entries.forEachIndexed { i, e ->
        val limit = if (showAll) Int.MAX_VALUE else if (i == 0) 5 else 3
        Spacer(Modifier.height(if (i == 0) 4.dp else 12.dp))
        if (i > 0 || !e.headword.equals(word, ignoreCase = true)) {
            Text(e.headword, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        e.pron?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        e.senses.take(limit).forEachIndexed { n, s -> EnglishSense(if (e.senses.size > 1) "${n + 1}. $s" else s) }
        hidden += (e.senses.size - limit).coerceAtLeast(0)
    }
    if (hidden > 0) TextButton(onShowAll) { Text("ほかの意味も見る（${hidden}件）") }
    Text(
        "英英辞書: Open English WordNet 2026（CC BY 4.0）",
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 英英の1つの意味: 「(n.) 定義; "例文" ‖ 同義語」を分けて見せる（AI PDF リーダーと同じ見せ方） */
@Composable
private fun EnglishSense(s: String) {
    val (main, syn) = s.split(" ‖ ", limit = 2).let { it[0] to it.getOrNull(1) }
    val q = main.indexOf("; \"")
    val def = if (q >= 0) main.substring(0, q) else main
    val ex = if (q >= 0) main.substring(q + 2) else null
    Column(Modifier.padding(top = 6.dp)) {
        Text(def, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
        ex?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Serif, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        syn?.let { Text("= $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** 辞書の意味。『』（大事な意味の印）は太字にして記号は外す */
private fun senseText(s: String): AnnotatedString = buildAnnotatedString {
    var bold = false
    for (c in s) {
        when (c) {
            '『' -> bold = true
            '』' -> bold = false
            else -> if (bold) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(c) } else append(c)
        }
    }
}

private fun copy(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("tadoku", text))
    Toast.makeText(context, "コピーしました", Toast.LENGTH_SHORT).show()
}

private const val GEMINI_PACKAGE = "com.google.android.apps.bard"
private const val GOOGLE_TRANSLATE_PACKAGE = "com.google.android.apps.translate"

/**
 * Google 翻訳アプリの小さな翻訳画面（タップして翻訳と同じもの）で文を訳す。
 * アプリが入っていなければ false を返す（呼び出し側で端末内の機械翻訳に切り替える）。
 */
private fun openGoogleTranslate(context: Context, text: String): Boolean {
    val intent = Intent(Intent.ACTION_PROCESS_TEXT).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_PROCESS_TEXT, text)
        putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        setPackage(GOOGLE_TRANSLATE_PACKAGE)
    }
    return try {
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "Google翻訳アプリが見つからないので、アプリ内の翻訳を出します", Toast.LENGTH_SHORT).show()
        false
    } catch (e: SecurityException) {
        false
    }
}

/**
 * 質問文をつけてAIアプリに送る。
 * gemini=true なら Gemini アプリを直接開く（入力欄に質問が入るので、送信ボタンを押すだけ）。
 * Gemini が無いときや gemini=false のときは共有メニューから選ぶ。
 */
internal fun askAi(context: Context, lk: Lookup, gemini: Boolean) {
    // 単語をタップしたときも、文全体を聞く（AIに聞きたいのはたいてい文の意味）
    val prompt = sentencePrompt(lk)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, prompt)
    }
    if (gemini) {
        try {
            context.startActivity(Intent(send).setPackage(GEMINI_PACKAGE))
            return
        } catch (e: Exception) {
            Toast.makeText(context, "Geminiアプリが見つからないので、共有メニューを開きます", Toast.LENGTH_SHORT).show()
        }
    }
    try {
        context.startActivity(Intent.createChooser(send, "AIアプリで聞く"))
    } catch (e: Exception) {
        copy(context, prompt)
    }
}
