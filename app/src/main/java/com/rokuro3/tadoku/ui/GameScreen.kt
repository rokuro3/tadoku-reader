package com.rokuro3.tadoku.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rokuro3.tadoku.data.Book
import com.rokuro3.tadoku.data.Dictionary
import com.rokuro3.tadoku.data.Gamebook
import com.rokuro3.tadoku.data.Repo
import com.rokuro3.tadoku.data.Sync
import com.rokuro3.tadoku.data.TextUtil

/** 選択肢で話が変わる読み物（ゲームブック）の画面 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameScreen(book: Book, onClose: () -> Unit, onListen: (String, List<String>) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("reader", Context.MODE_PRIVATE) }
    var fontSize by remember { mutableFloatStateOf(prefs.getFloat("fontSize", 19f)) }
    val game = remember(book.id) { Gamebook.parse(Repo.bookText(book.id)) }
    var lookup by remember { mutableStateOf<Lookup?>(null) }

    LaunchedEffect(Unit) { Dictionary.preload() }
    DisposableEffect(book.id) {
        Repo.openBookId = book.id
        onDispose {
            if (Repo.openBookId == book.id) Repo.openBookId = null
            Sync.syncAsync()
        }
    }

    val live = Repo.book(book.id) ?: book
    // 途中で本文が変わっていて場面が見つからなければ、最初から
    val path = game?.let { g -> live.path.takeIf { p -> p.isNotEmpty() && p.all { it in g.scenes } } ?: listOf(g.start) } ?: emptyList()
    val scene = game?.scenes?.get(path.lastOrNull())
    val paragraphs = remember(scene) { scene?.let { TextUtil.splitParagraphs(it.text) } ?: emptyList() }

    // 場面を開いた時刻から、読む速さを計る
    LaunchedEffect(book.id, scene?.id) { Repo.startSession(book.id) }

    fun look(word: String?, sentence: String) {
        lookup = Lookup(word, sentence)
        Repo.countLookup(book.id)
    }
    fun resize(d: Int) {
        fontSize = (fontSize + d).coerceIn(13f, 32f)
        prefs.edit().putFloat("fontSize", fontSize).apply()
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Surface(color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(Icons.Filled.ArrowBack, "戻る") }
                Text(
                    live.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                val onBar = MaterialTheme.colorScheme.onPrimary
                TextButton({ onListen(live.title, paragraphs) }) { Text("聞く", color = onBar) }
                TextButton({ resize(-1) }) { Text("A−", color = onBar) }
                TextButton({ resize(1) }) { Text("A＋", color = onBar) }
            }
        }
        if (game == null || scene == null) {
            Text("この話を読み込めませんでした。", Modifier.padding(24.dp))
            return@Column
        }
        // 場面が変わったら、いちばん上から表示する
        key(path.size, scene.id) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy((fontSize * 0.8f).dp),
            ) {
                paragraphs.forEach { para ->
                    Paragraph(
                        para, fontSize,
                        onTap = { off -> TextUtil.wordAt(para, off)?.let { look(it, TextUtil.sentenceAt(para, off)) } },
                        onLongPress = { off -> look(null, TextUtil.sentenceAt(para, off)) },
                    )
                }
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    scene.choices.forEach { c ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(
                                onClick = { Repo.playScene(book.id, scene, path + c.target) },
                                modifier = Modifier.weight(1f),
                            ) { Text(c.text, fontSize = (fontSize * 0.95f).sp, fontFamily = FontFamily.Serif, modifier = Modifier.fillMaxWidth()) }
                            TextButton({ look(null, c.text) }) { Text("訳") }
                        }
                    }
                    if (scene.ending != null) {
                        val found = scene.id in live.endings
                        Text("— ${scene.ending} —", style = MaterialTheme.typography.titleMedium)
                        if (!found) {
                            Button({ Repo.playScene(book.id, scene, path) }) { Text("この結末を記録する") }
                        } else {
                            Text("見つけた結末 ${live.endings.size}／${game.endings.size}", style = MaterialTheme.typography.bodyMedium)
                            game.endings.forEach {
                                Text(if (it.id in live.endings) "・${it.ending}" else "・？？？", style = MaterialTheme.typography.bodySmall)
                            }
                            Text("読んでみてどうでしたか？", style = MaterialTheme.typography.titleSmall)
                            FeelingButtons(live.feeling) { Repo.setFeeling(book.id, it) }
                            Button({ Repo.setPath(book.id, game.backToLastChoice(path)) }) { Text("最後の選択に戻る") }
                            OutlinedButton({ Repo.setPath(book.id, emptyList()) }) { Text("最初から遊ぶ") }
                            TextButton(onClose) { Text("本棚へ") }
                        }
                    }
                    Spacer(Modifier.height(48.dp))
                }
            }
        }
    }

    lookup?.let { lk ->
        ModalBottomSheet(onDismissRequest = { lookup = null }) {
            LookupSheet(lk, book.id, live.title, onDone = { lookup = null })
        }
    }
}
