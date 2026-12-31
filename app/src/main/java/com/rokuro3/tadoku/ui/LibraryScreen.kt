package com.rokuro3.tadoku.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.mutableStateListOf
import androidx.activity.compose.BackHandler
import com.rokuro3.tadoku.data.Sync
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rokuro3.tadoku.data.Book
import com.rokuro3.tadoku.data.BookStatus
import com.rokuro3.tadoku.data.DEFAULT_GENRES
import com.rokuro3.tadoku.data.Repo
import com.rokuro3.tadoku.data.ScoreBand
import com.rokuro3.tadoku.data.ShelfFilter
import com.rokuro3.tadoku.data.SeriesIndex
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import com.rokuro3.tadoku.data.TextUtil
import com.rokuro3.tadoku.data.feelingLabel
import com.rokuro3.tadoku.data.Level
import com.rokuro3.tadoku.data.Estimate
import com.rokuro3.tadoku.Segment
import com.rokuro3.tadoku.Speaker
import androidx.compose.material3.Button

@Composable
fun LibraryScreen(
    modifier: Modifier,
    onOpen: (String) -> Unit,
    onImport: (Uri, Boolean) -> Unit,
    onListen: (List<Segment>) -> Unit,
    onShowPlayer: () -> Unit,
) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { onImport(it, false) }
    }
    var renaming by remember { mutableStateOf<Book?>(null) }
    var deleting by remember { mutableStateOf<Book?>(null) }
    var listening by remember { mutableStateOf<Book?>(null) }
    var feelingFor by remember { mutableStateOf<Book?>(null) }
    var tagging by remember { mutableStateOf<Book?>(null) }
    // 確認の画面を出した時点の本だけを消す（そのあと同期で増えた本は消さない）
    var deletingAll by remember { mutableStateOf<List<Book>?>(null) }
    // 本を選んでまとめて操作する（長押しか「選択」で始める）
    var selecting by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    var bulk by remember { mutableStateOf<BulkAction?>(null) }
    fun endSelect() { selecting = false; selected.clear() }
    fun toggle(id: String) { if (id in selected) selected.remove(id) else selected.add(id) }
    BackHandler(enabled = selecting) { endSelect() }
    val est = Level.estimate(Repo.allBooks())
    val index = SeriesIndex(Repo.books)
    val shown = Repo.books.filter { ShelfFilter.matches(it, index) }
        .sortedWith(compareByDescending<Book> { it.lastReadAt }.thenByDescending { it.addedAt })

    Box(modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize()) {
            item { TodayHeader() }
            item { ListenBar(onListen, onShowPlayer) }
            item { ShelfFilters(index) }
            if (Repo.books.isNotEmpty()) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${shown.size}冊を表示", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        if (ShelfFilter.active) TextButton({ ShelfFilter.clear() }) { Text("条件を解除") }
                        if (shown.isNotEmpty() && !selecting) TextButton({ selecting = true }) { Text("選択") }
                        if (shown.isNotEmpty() && !selecting) TextButton({ deletingAll = shown }) { Text("まとめて削除") }
                    }
                }
            }
            if (Repo.books.isEmpty()) {
                item { EmptyLibrary(onPick = { picker.launch(arrayOf("text/*", "application/octet-stream")) }) }
            }
            val row: @Composable (Book) -> Unit = { b ->
                BookRow(
                    b,
                    selecting = selecting,
                    checked = b.id in selected,
                    onOpen = { if (selecting) toggle(b.id) else onOpen(b.id) },
                    onLongPress = { if (!selecting) selecting = true; toggle(b.id) },
                    onRename = { renaming = b },
                    onDelete = { deleting = b },
                    onListen = { listening = b },
                    est = est,
                    onFeeling = { feelingFor = b },
                    onTags = { tagging = b },
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            }
            if (ShelfFilter.bySeries) {
                // 最近読んだシリーズから順に。シリーズの中は話数の順。シリーズに入らない本は最後にふだんの順で
                val groups = shown.groupBy(index::key)
                groups.filterKeys { it.isNotEmpty() }.forEach { (key, list) ->
                    val whole = index.inOrder(key, Repo.books.filter { index.key(it) == key })
                    val open = key in ShelfFilter.opened || ShelfFilter.active
                    val ids = list.map { it.id }
                    item(key = "series:$key") {
                        SeriesHeader(
                            name = index.nameOf(key), books = whole, open = open,
                            onToggle = { ShelfFilter.toggleOpen(key) },
                            onOpenBook = onOpen,
                            selecting = selecting,
                            checked = ids.all { it in selected },
                            onCheck = {
                                if (ids.all { it in selected }) selected.removeAll(ids.toSet())
                                else ids.forEach { if (it !in selected) selected.add(it) }
                            },
                        )
                    }
                    if (open) items(index.inOrder(key, list), key = { it.id }) { row(it) }
                }
                groups[""]?.let { singles ->
                    if (groups.size > 1) item(key = "series:") { SinglesHeader(singles.size) }
                    items(singles, key = { it.id }) { row(it) }
                }
            } else {
                items(shown, key = { it.id }) { row(it) }
            }
            item { Spacer(Modifier.height(if (selecting) 140.dp else 96.dp)) }
        }
        if (selecting) {
            SelectionBar(
                count = selected.size,
                allShownSelected = shown.isNotEmpty() && shown.all { it.id in selected },
                onSelectAll = {
                    if (shown.all { it.id in selected }) selected.removeAll(shown.map { it.id }.toSet())
                    else shown.forEach { if (it.id !in selected) selected.add(it.id) }
                },
                onAction = { bulk = it },
                onClose = { endSelect() },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        } else {
            ExtendedFloatingActionButton(
                onClick = { picker.launch(arrayOf("text/*", "application/octet-stream")) },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("本を追加") },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            )
        }
    }

    bulk?.let { action ->
        // 本棚から消えた本（同期などで）は外す
        val ids = selected.filter { id -> Repo.books.any { it.id == id } }
        AlertDialog(
            onDismissRequest = { bulk = null },
            title = { Text(action.title(ids.size)) },
            text = { Text(action.note) },
            confirmButton = {
                TextButton({
                    when (action) {
                        BulkAction.DELETE -> Repo.deleteBooks(ids.toSet())
                        BulkAction.FINISH -> Repo.setStatusMany(ids, BookStatus.FINISHED)
                        BulkAction.UNREAD -> Repo.setStatusMany(ids, BookStatus.UNREAD)
                    }
                    Sync.syncAsync()
                    bulk = null
                    endSelect()
                }) { Text(action.button, color = if (action == BulkAction.DELETE) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified) }
            },
            dismissButton = { TextButton({ bulk = null }) { Text("やめる") } },
        )
    }

    renaming?.let { b ->
        var text by remember(b.id) { mutableStateOf(b.title) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("タイトルを変更") },
            text = { OutlinedTextField(text, { text = it }, singleLine = true) },
            confirmButton = { TextButton({ Repo.rename(b.id, text); renaming = null }) { Text("保存") } },
            dismissButton = { TextButton({ renaming = null }) { Text("やめる") } },
        )
    }
    feelingFor?.let { b0 ->
        val b = Repo.book(b0.id) ?: b0
        AlertDialog(
            onDismissRequest = { feelingFor = null },
            title = { Text("「${b.title}」の感想") },
            text = {
                Column {
                    Text("読んでみてどうでしたか？次のおすすめレベルに反映します。", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    FeelingButtons(b.feeling) { Repo.setFeeling(b.id, it) }
                }
            },
            confirmButton = { TextButton({ feelingFor = null }) { Text("閉じる") } },
            dismissButton = {
                if (b.feeling > 0) TextButton({ Repo.setFeeling(b.id, 0); feelingFor = null }) { Text("消す") }
            },
        )
    }
    listening?.let { b ->
        AlertDialog(
            onDismissRequest = { listening = null },
            title = { Text("「${b.title}」を聞く") },
            text = {
                Column {
                    val todayRange = todaySegment(b)
                    if (todayRange != null) {
                        TextButton({ onListen(listOf(todayRange)); listening = null }) { Text("今日読んだところ") }
                    }
                    if (b.wordsRead > 0) {
                        TextButton({ onListen(listOf(readSegment(b))); listening = null }) {
                            Text(if (b.status == BookStatus.FINISHED) "読んだところ（全部）" else "読んだところ（最初〜今の位置）")
                        }
                    }
                    TextButton({ onListen(listOf(Segment(b.id, 0, Int.MAX_VALUE))); listening = null }) { Text("最初から最後まで") }
                    if (b.position > 0 && b.status != BookStatus.FINISHED) {
                        TextButton({ onListen(listOf(Segment(b.id, b.position, Int.MAX_VALUE))); listening = null }) { Text("今の位置から（先読み）") }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton({ listening = null }) { Text("やめる") } },
        )
    }
    tagging?.let { b ->
        var series by remember(b.id) { mutableStateOf(b.series) }
        var genre by remember(b.id) { mutableStateOf(b.genre) }
        AlertDialog(
            onDismissRequest = { tagging = null },
            title = { Text("「${b.title}」の分類") },
            text = {
                Column {
                    OutlinedTextField(series, { series = it }, singleLine = true, label = { Text("作品") })
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(genre, { genre = it }, singleLine = true, label = { Text("ジャンル") })
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        (DEFAULT_GENRES + Repo.books.map { it.genre }).filter { it.isNotEmpty() }.distinct().forEach { g ->
                            FilterChip(selected = genre == g, onClick = { genre = g }, label = { Text(g) })
                        }
                    }
                }
            },
            confirmButton = { TextButton({ Repo.setTags(b.id, series, genre); tagging = null }) { Text("保存") } },
            dismissButton = { TextButton({ tagging = null }) { Text("やめる") } },
        )
    }
    deletingAll?.let { list ->
        AlertDialog(
            onDismissRequest = { deletingAll = null },
            title = { Text("表示中の${list.size}冊を削除しますか？") },
            text = {
                Text(
                    list.take(5).joinToString("\n") { "・${it.title}" } +
                        (if (list.size > 5) "\nほか${list.size - 5}冊" else "") +
                        "\n\n元に戻せません。日ごとの語数と読了冊数は残りますが、本ごとの読み方や感想は消えます。" +
                        "\ninbox のファイルは消えませんが、この端末にはもう取り込まれません。",
                )
            },
            confirmButton = {
                TextButton({ Repo.deleteBooks(list.map { it.id }.toSet()); deletingAll = null }) {
                    Text("${list.size}冊を削除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ deletingAll = null }) { Text("やめる") } },
        )
    }
    deleting?.let { b ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("「${b.title}」を削除しますか？") },
            text = { Text("本文は消えますが、これまでの読書記録（語数）は残ります。") },
            confirmButton = { TextButton({ Repo.deleteBook(b.id); deleting = null }) { Text("削除") } },
            dismissButton = { TextButton({ deleting = null }) { Text("やめる") } },
        )
    }
}

/** 本棚の絞り込み（検索・状態・ジャンル・スコア・シリーズ） */
@Composable
private fun ShelfFilters(index: SeriesIndex) {
    val f = ShelfFilter
    val books = Repo.books
    if (books.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        OutlinedTextField(
            f.query, { f.query = it }, singleLine = true,
            placeholder = { Text("タイトル・作品名で検索") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(selected = f.status == null, onClick = { f.status = null }, label = { Text("すべて ${books.size}") })
            BookStatus.entries.forEach { s ->
                FilterChip(
                    selected = f.status == s, onClick = { f.status = s },
                    label = { Text("${s.label} ${books.count { it.status == s }}") },
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(selected = f.bySeries, onClick = { f.bySeries = !f.bySeries }, label = { Text("シリーズにまとめる") })
            PickChip("ジャンル", f.genre, tagOptions(books.map { it.genre })) { f.genre = it }
            PickChip("スコア", f.score, ScoreBand.entries.map { it to it.label }) { f.score = it }
            PickChip("シリーズ", f.series, seriesOptions(books, index)) { f.series = it }
        }
    }
}

/** 今あるシリーズと冊数の一覧。シリーズに入らない本は「シリーズなし」として最後に出す */
private fun seriesOptions(books: List<Book>, index: SeriesIndex): List<Pair<String, String>> =
    books.groupingBy(index::key).eachCount().toList()
        .sortedWith(compareBy<Pair<String, Int>> { it.first.isEmpty() }.thenByDescending { it.second })
        .map { (k, c) -> k to "${index.nameOf(k).ifEmpty { "シリーズなし" }}（$c）" }

/** 今ある名前と冊数の一覧。空の名前は「未分類」として最後に出す */
private fun tagOptions(names: List<String>): List<Pair<String, String>> =
    names.groupingBy { it }.eachCount().toList()
        .sortedWith(compareBy<Pair<String, Int>> { it.first.isEmpty() }.thenByDescending { it.second })
        .map { (n, c) -> n to "${n.ifEmpty { "未分類" }}（$c）" }

/** 押すと選択肢が出るチップ */
@Composable
private fun <T : Any> PickChip(name: String, selected: T?, options: List<Pair<T, String>>, onPick: (T?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected != null, onClick = { open = true },
            label = { Text(if (selected == null) name else options.firstOrNull { it.first == selected }?.second ?: name) },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null) },
        )
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("すべて") }, { onPick(null); open = false })
            options.forEach { (v, label) -> DropdownMenuItem({ Text(label) }, { onPick(v); open = false }) }
        }
    }
}

/** シリーズの見出し。押すと開け閉めする。何話中何話読んだかと、次に読む話を出す */
@Composable
private fun SeriesHeader(
    name: String, books: List<Book>, open: Boolean, onToggle: () -> Unit, onOpenBook: (String) -> Unit,
    selecting: Boolean, checked: Boolean, onCheck: () -> Unit,
) {
    val done = books.count { it.status == BookStatus.FINISHED }
    val next = books.firstOrNull { it.status == BookStatus.READING }
        ?: books.firstOrNull { it.status != BookStatus.FINISHED }
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.padding(top = 1.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle)
                .padding(start = if (selecting) 4.dp else 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selecting) Checkbox(checked = checked, onCheckedChange = { onCheck() })
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("${books.size}話中 $done 話読了", style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { if (books.isEmpty()) 0f else done.toFloat() / books.size },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                )
                if (next != null && !selecting) {
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            (if (next.status == BookStatus.READING) "読書中: " else "次: ") + next.title,
                            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        TextButton({ onOpenBook(next.id) }) { Text(if (next.status == BookStatus.READING) "続きを読む" else "読む") }
                    }
                } else if (next == null) {
                    Spacer(Modifier.height(4.dp))
                    Text("全部読み終えました", style = MaterialTheme.typography.bodySmall)
                }
            }
            Icon(
                if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                if (open) "閉じる" else "開く",
            )
        }
    }
}

@Composable
private fun SinglesHeader(count: Int) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.padding(top = 1.dp)) {
        Text(
            "シリーズに入っていない本（${count}冊）",
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            style = MaterialTheme.typography.titleSmall,
        )
    }
}

@Composable
private fun TodayHeader() {
    val today = Repo.wordsOn(Repo.today())
    val goal = Repo.dailyGoal
    Surface(color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Text("今日読んだ語数", style = MaterialTheme.typography.labelLarge)
            Row(verticalAlignment = Alignment.Bottom) {
                Text("%,d".format(today), fontSize = 44.sp, fontWeight = FontWeight.Bold)
                Text(" / %,d 語".format(goal), Modifier.padding(bottom = 8.dp))
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { (today.toFloat() / goal).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = MaterialTheme.colorScheme.secondary,
                trackColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.25f),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "連続 ${Repo.streak()} 日 ・ 累計 %,d 語 ・ 読了 ${Repo.totalFinished} 冊".format(Repo.totalWords),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookRow(
    b: Book, selecting: Boolean, checked: Boolean, onOpen: () -> Unit, onLongPress: () -> Unit,
    onRename: () -> Unit, onDelete: () -> Unit, onListen: () -> Unit,
    est: Estimate?, onFeeling: () -> Unit, onTags: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = onOpen, onLongClick = onLongPress)
            .padding(start = if (selecting) 4.dp else 16.dp, top = 12.dp, bottom = 12.dp, end = if (selecting) 16.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selecting) Checkbox(checked = checked, onCheckedChange = { onOpen() })
        Column(Modifier.weight(1f)) {
            Text(b.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusTag(b.status)
                Spacer(Modifier.width(8.dp))
                Text(
                    "%,d語".format(b.totalWords) +
                        (if (b.isGame) " ・ ゲーム 結末${b.endings.size}／${b.endingsTotal}" else "") +
                        (if (!b.isGame && b.finishCount > 0) " ・ ${b.finishCount}回読了" else "") +
                        (if (b.lookups > 0) " ・ 辞書${b.lookups}回" else ""),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            val tags = listOf(b.series, b.genre).filter { it.isNotEmpty() }
            if (tags.isNotEmpty()) Text(tags.joinToString(" ・ "), style = MaterialTheme.typography.bodySmall)
            // レベルと、今の推定実力に対してどうか・実際の読み方の判定
            val lv = Level.bookLevel(b)
            if (lv > 0) {
                val fit = Level.fit(b)
                Text(
                    "TOEIC ${Level.step50(lv)}点相当" +
                        (Level.suitability(b, est)?.let { " ・ $it" } ?: "") +
                        (fit?.let { " ・ 読み方: ${it.label}" } ?: "") +
                        (feelingLabel(b.feeling)?.let { " ・ 感想: $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (b.status == BookStatus.READING) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LinearProgressIndicator(progress = { b.progress }, modifier = Modifier.weight(1f).height(4.dp))
                    Text("  ${(b.progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (!selecting) Box {
            IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "メニュー") }
            DropdownMenu(menu, { menu = false }) {
                if (!b.isGame) DropdownMenuItem({ Text("聞く（読み上げ）") }, { onListen(); menu = false })
                if (!b.isGame && b.status != BookStatus.FINISHED)
                    DropdownMenuItem({ Text("読了にする") }, { Repo.setStatus(b.id, BookStatus.FINISHED); Sync.syncAsync(); menu = false })
                if (!b.isGame && b.status == BookStatus.FINISHED)
                    DropdownMenuItem({ Text("もう一度読む") }, { Repo.reread(b.id); Sync.syncAsync(); menu = false })
                if (b.status != BookStatus.UNREAD)
                    DropdownMenuItem({ Text("未読に戻す") }, { Repo.setStatus(b.id, BookStatus.UNREAD); Sync.syncAsync(); menu = false })
                DropdownMenuItem({ Text("感想を記録") }, { onFeeling(); menu = false })
                DropdownMenuItem({ Text("作品・ジャンルを設定") }, { onTags(); menu = false })
                DropdownMenuItem({ Text("タイトルを変更") }, { onRename(); menu = false })
                DropdownMenuItem({ Text("削除") }, { onDelete(); menu = false })
            }
        }
    }
}

/** まとめて行う操作 */
private enum class BulkAction(val button: String, val note: String) {
    FINISH("読了にする", "まだ読んでいない残りの語数は、1冊ずつ読了にしたときと同じく今日読んだ分に入ります。ほかの端末の本棚でも読了になります。ゲームブックは結末を見つけたときに読了になるので、ここでは変えません。"),
    UNREAD("未読に戻す", "読んだ位置は最初に戻ります。ほかの端末の本棚でも未読になります。日ごとの語数と読了冊数は残ります。"),
    DELETE("削除", "この端末の本棚から消えます（ほかの端末の本棚には残ります）。元に戻せません。日ごとの語数と読了冊数は残ります。");

    fun title(n: Int) = when (this) {
        FINISH -> "${n}冊を読了にしますか？"
        UNREAD -> "${n}冊を未読に戻しますか？"
        DELETE -> "${n}冊を削除しますか？"
    }
}

/** 選択中に下に出す操作の帯 */
@Composable
private fun SelectionBar(
    count: Int, allShownSelected: Boolean, onSelectAll: () -> Unit,
    onAction: (BulkAction) -> Unit, onClose: () -> Unit, modifier: Modifier,
) {
    Surface(modifier.fillMaxWidth(), tonalElevation = 6.dp, shadowElevation = 6.dp) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${count}冊を選択中", Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleSmall)
                TextButton(onSelectAll) { Text(if (allShownSelected) "選択を外す" else "表示中をすべて選ぶ") }
                IconButton(onClose) { Icon(Icons.Filled.Close, "選択をやめる") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ onAction(BulkAction.FINISH) }, enabled = count > 0) { Text("読了にする") }
                OutlinedButton({ onAction(BulkAction.UNREAD) }, enabled = count > 0) { Text("未読に戻す") }
                Button(
                    { onAction(BulkAction.DELETE) }, enabled = count > 0,
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("削除") }
            }
        }
    }
}

/** 今日読んだところ（段落の範囲）。今日読んでいなければ null */
fun todaySegment(b: Book): Segment? {
    if (b.todayDate != Repo.today()) return null
    val from = if (b.todayStart > b.position) 0 else b.todayStart
    val to = if (b.wordsRead >= b.totalWords) Int.MAX_VALUE else b.position + 1
    return if (to > from) Segment(b.id, from, to) else null
}

/** これまで読んだところ全体 */
fun readSegment(b: Book): Segment =
    Segment(b.id, 0, if (b.wordsRead >= b.totalWords) Int.MAX_VALUE else b.position + 1)

/** ベッドで聞く用：今日読んだところをまとめて聞く */
@Composable
private fun ListenBar(onListen: (List<Segment>) -> Unit, onShowPlayer: () -> Unit) {
    val today = Repo.books.filter { it.todayDate == Repo.today() }.sortedBy { it.lastReadAt }.mapNotNull(::todaySegment)
    if (today.isEmpty() && Speaker.items.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (today.isNotEmpty()) {
            Button({ onListen(today) }) { Text("今日読んだところを聞く（${today.size}冊）") }
        }
        if (Speaker.items.isNotEmpty()) {
            OutlinedButton(onShowPlayer) { Text(if (Speaker.playing) "再生中 ▶" else "読み上げ画面") }
        }
    }
}

/** 感想の3択ボタン（選んだものが強調される） */
@Composable
fun FeelingButtons(current: Int, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(1 to "やさしい", 2 to "ちょうどいい", 3 to "難しい").forEach { (v, label) ->
            FilterChip(selected = current == v, onClick = { onPick(v) }, label = { Text(label) })
        }
    }
}

@Composable
fun StatusTag(s: BookStatus) {
    val (bg, fg) = when (s) {
        BookStatus.UNREAD -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurface
        BookStatus.READING -> MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.onPrimary
        BookStatus.FINISHED -> MaterialTheme.colorScheme.secondary to MaterialTheme.colorScheme.onSecondary
    }
    Surface(color = bg, contentColor = fg, shape = MaterialTheme.shapes.small) {
        Text(s.label, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun EmptyLibrary(onPick: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("まだ本がありません", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "英語のテキストファイル（.txt）を追加してください。" +
                "ブラウザなどで選んだ英文を「共有」→「多読リーダー」で送っても本になります。",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onPick) { Text("ファイルを選ぶ") }
            OutlinedButton({ Repo.addBook("Sample: The Lost Umbrella", SAMPLE) }) { Text("サンプルで試す") }
        }
    }
}

private const val SAMPLE = """Mia had a red umbrella. She loved it very much. Every morning, she took it to the station, even on sunny days.

One rainy Monday, Mia got on a crowded train. She held her umbrella in one hand and her phone in the other. At her stop, the doors opened, and people pushed her out onto the platform. The train left. Her hand was empty.

"Oh no," she said. "My umbrella!"

She walked to the office in the rain. Her hair was wet, and her shoes were full of water. All day, she thought about the red umbrella.

In the evening, Mia went back to the station. She asked a man at the lost and found. "Did anyone bring a red umbrella?"

The man smiled and opened a large box. There were black umbrellas, blue umbrellas, and clear plastic umbrellas. At the very bottom, there was one red umbrella.

"Is this yours?" he asked.

"Yes!" said Mia. "Thank you so much."

She walked home under the red umbrella. The rain did not stop, but Mia did not mind at all."""
