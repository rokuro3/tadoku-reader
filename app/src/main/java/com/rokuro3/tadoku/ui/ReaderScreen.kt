package com.rokuro3.tadoku.ui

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
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rokuro3.tadoku.Segment
import com.rokuro3.tadoku.Translator
import com.rokuro3.tadoku.data.Book
import com.rokuro3.tadoku.data.BookStatus
import com.rokuro3.tadoku.data.Repo
import com.rokuro3.tadoku.data.Sync
import com.rokuro3.tadoku.data.TextUtil
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged

/** 調べたいもの：word があれば単語、なければ文 */
private data class Lookup(val word: String?, val sentence: String)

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
        onDispose {
            val i = listState.firstVisibleItemIndex.coerceIn(0, paragraphs.size)
            Repo.recordProgress(book.id, i.coerceAtMost(paragraphs.size - 1), prefix[i])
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
            LookupSheet(lk, live.title, onDone = { lookup = null })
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
private fun Paragraph(text: String, fontSize: Float, onTap: (Int) -> Unit, onLongPress: (Int) -> Unit) {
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
private fun LookupSheet(lk: Lookup, bookTitle: String, onDone: () -> Unit) {
    var wordJa by remember(lk) { mutableStateOf<String?>(null) }
    var sentenceJa by remember(lk) { mutableStateOf<String?>(null) }
    var wantSentence by remember(lk) { mutableStateOf(lk.word == null) }
    var error by remember(lk) { mutableStateOf<String?>(null) }
    var saved by remember(lk) { mutableStateOf(false) }
    val context = LocalContext.current

    LaunchedEffect(lk) {
        if (lk.word != null) {
            try { wordJa = Translator.translate(lk.word) } catch (e: Exception) { error = e.message }
        }
    }
    LaunchedEffect(lk, wantSentence) {
        if (wantSentence && sentenceJa == null) {
            try { sentenceJa = Translator.translate(lk.sentence) } catch (e: Exception) { error = e.message }
        }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
        if (!Translator.modelReady && error == null) {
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
                    Text(lk.word, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(wordJa ?: "…", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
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
        Spacer(Modifier.height(20.dp))
        // ほかのAIアプリや辞書で調べる用
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (lk.word != null) {
                OutlinedButton({ copy(context, lk.word) }) { Text("単語をコピー") }
            }
            OutlinedButton({ copy(context, lk.sentence) }) { Text("文をコピー") }
            Button(
                onClick = { askAi(context, lk, gemini = true) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                ),
            ) { Text("Geminiに聞く") }
            TextButton({ askAi(context, lk, gemini = false) }) { Text("他のAIアプリ") }
        }
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!wantSentence) OutlinedButton({ wantSentence = true }) { Text("文を訳す") }
            if (lk.word != null) {
                Button(
                    enabled = wordJa != null && !saved,
                    onClick = {
                        Repo.addVocab(lk.word, wordJa ?: "", lk.sentence, bookTitle)
                        saved = true
                    },
                ) { Text(if (saved) "追加しました" else "単語帳に追加") }
            }
            TextButton(onDone) { Text("閉じる") }
        }
    }
}

private fun copy(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("tadoku", text))
    Toast.makeText(context, "コピーしました", Toast.LENGTH_SHORT).show()
}

private const val GEMINI_PACKAGE = "com.google.android.apps.bard"

/**
 * 質問文をつけてAIアプリに送る。
 * gemini=true なら Gemini アプリを直接開く（入力欄に質問が入るので、送信ボタンを押すだけ）。
 * Gemini が無いときや gemini=false のときは共有メニューから選ぶ。
 */
private fun askAi(context: Context, lk: Lookup, gemini: Boolean) {
    val prompt = if (lk.word != null) {
        "次の英文の中で「${lk.word}」はどういう意味ですか？文脈に合わせて日本語で簡単に説明し、英文全体の自然な日本語訳もつけてください。\n\n英文: ${lk.sentence}"
    } else {
        "次の英文を自然な日本語に訳して、わかりにくい語句があれば簡単に説明してください。\n\n英文: ${lk.sentence}"
    }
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
