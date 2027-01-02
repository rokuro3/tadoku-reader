package com.rokuro3.tadoku.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rokuro3.tadoku.data.BookStatus
import com.rokuro3.tadoku.data.Repo
import com.rokuro3.tadoku.data.feelingLabel
import com.rokuro3.tadoku.data.NextText
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import com.rokuro3.tadoku.data.Level
import com.rokuro3.tadoku.data.Fit
import com.rokuro3.tadoku.data.Sync
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import com.rokuro3.tadoku.data.LevelPoint

@Composable
fun StatsScreen(modifier: Modifier) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val today = LocalDate.now()
    val days = (13 downTo 0).map { today.minusDays(it.toLong()) }
    val week = (0..6).sumOf { Repo.wordsOn(today.minusDays(it.toLong()).toString()) }
    val month = Repo.wordsInMonth(today.toString().take(7))
    val total = Repo.totalWords
    val goal = Repo.dailyGoal

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("多読の記録", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Big("今日", "%,d".format(Repo.wordsOn(today.toString())), "語", Modifier.weight(1f))
            Big("7日間", "%,d".format(week), "語", Modifier.weight(1f))
            Big("今月", "%,d".format(month), "語", Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Big("累計", "%,d".format(total), "語", Modifier.weight(1f))
            Big("読了", "${Repo.totalFinished}", "冊", Modifier.weight(1f))
            Big("連続", "${Repo.streak()}", "日", Modifier.weight(1f))
        }

        Spacer(Modifier.height(24.dp))
        LevelSection()
        Spacer(Modifier.height(16.dp))
        NextTextCard()

        // 100万語までの道のり（多読でよく使われる目安）
        Spacer(Modifier.height(24.dp))
        Text("100万語まで", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { (total / 1_000_000f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)),
            color = MaterialTheme.colorScheme.secondary,
        )
        Text(
            "あと %,d 語（%.1f%%）".format((1_000_000 - total).coerceAtLeast(0), total / 10_000f),
            style = MaterialTheme.typography.bodySmall,
        )

        // 14日分の棒グラフ
        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("最近14日", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text("1日の目標 %,d語".format(goal), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton({ Repo.changeGoal(goal - 500) }, Modifier.padding(start = 8.dp)) { Text("−") }
            OutlinedButton({ Repo.changeGoal(goal + 500) }, Modifier.padding(start = 4.dp)) { Text("＋") }
        }
        Spacer(Modifier.height(8.dp))
        val maxW = (days.maxOf { Repo.wordsOn(it.toString()) }).coerceAtLeast(goal).toFloat()
        Box(Modifier.fillMaxWidth().height(160.dp)) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
                days.forEach { d ->
                    val w = Repo.wordsOn(d.toString())
                    val frac = (w / maxW).coerceIn(0f, 1f)
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.fillMaxWidth()
                                .fillMaxHeight(frac.coerceAtLeast(0.01f))
                                .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                .background(
                                    if (w >= goal) MaterialTheme.colorScheme.secondary
                                    else MaterialTheme.colorScheme.primary.copy(alpha = if (w > 0) 0.8f else 0.15f)
                                )
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            days.forEach { d ->
                Text(
                    "${d.dayOfMonth}", Modifier.weight(1f), fontSize = 11.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    fontWeight = if (d == today) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
        Text("オレンジ＝目標達成の日", style = MaterialTheme.typography.bodySmall)

        // 読み終えた本
        Spacer(Modifier.height(24.dp))
        Text("読み終えた本（全端末）", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        val finished = Repo.allBooks().filter { it.finishCount > 0 }.sortedByDescending { it.finishedOn ?: "" }
        if (finished.isEmpty()) Text("まだありません。最初の1冊を読み切りましょう。", style = MaterialTheme.typography.bodyMedium)
        finished.forEach { b ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(b.title, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "%,d語".format(b.totalWords) +
                            (if (b.finishCount > 1) " ・ ${b.finishCount}回" else "") +
                            (if (b.status != BookStatus.FINISHED) " ・ 再読中" else ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(b.finishedOn ?: "", style = MaterialTheme.typography.bodySmall)
            }
        }

        Spacer(Modifier.height(24.dp))
        SyncSection()

        Spacer(Modifier.height(24.dp))
        HomeAiSettings()

        Spacer(Modifier.height(24.dp))
        OutlinedButton({
            clipboard.setText(AnnotatedString(Repo.logMarkdown()))
            Toast.makeText(context, "Markdownでコピーしました（Obsidianに貼れます）", Toast.LENGTH_SHORT).show()
        }, Modifier.fillMaxWidth()) { Text("記録をMarkdownでコピー") }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Big(label: String, value: String, unit: String, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(unit, Modifier.padding(start = 2.dp, bottom = 3.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** 端末間の共有（Syncthing などで同期しているフォルダにテキストで書き出す） */
@Composable
private fun SyncSection() {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) Sync.chooseFolder(uri)
    }
    var renaming by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).padding(16.dp)
    ) {
        Text("端末間の共有", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        if (Sync.folder == null) {
            Text(
                "Syncthing などで同期しているフォルダを選ぶと、この端末の記録をテキストファイルで書き出し、" +
                    "ほかの端末の記録も読み込んで合計します。",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(12.dp))
            Button({ pick.launch(null) }) { Text("共有フォルダを選ぶ") }
            return@Column
        }

        val folderName = Sync.folder?.lastPathSegment?.substringAfterLast(':') ?: ""
        Text("フォルダ: $folderName", style = MaterialTheme.typography.bodyMedium)
        Text(
            "この端末: ${Sync.deviceName}（tadoku-log-${Sync.deviceId}.txt）",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            if (Sync.lastSync.isEmpty()) "まだ同期していません" else "最終同期: ${Sync.lastSync}",
            style = MaterialTheme.typography.bodySmall,
        )
        Sync.lastError?.let {
            Text("同期できませんでした: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        Spacer(Modifier.height(12.dp))
        Text("端末ごとの累計", style = MaterialTheme.typography.labelLarge)
        DeviceRow("${Sync.deviceName}（この端末）", Repo.ownTotalWords, Repo.ownWordsOn(Repo.today()), "")
        Repo.others.values.sortedBy { it.name }.forEach { r ->
            val data = Repo.remote[r.id]
            DeviceRow(
                r.name, r.days.values.sumOf { it.words }, r.days[Repo.today()]?.words ?: 0, r.updated,
                warning = if (data?.oldApp == true) "この端末のアプリは古い版です。更新すると既読・未読と読んだ位置も揃います" else null,
            )
        }
        if (Repo.others.isEmpty()) {
            Text(
                "ほかの端末の記録はまだありません。ほかの端末でも同じフォルダを選んでください。",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ Sync.syncAsync() }) { Text("今すぐ同期") }
            TextButton({ renaming = true }) { Text("端末名") }
            TextButton({ pick.launch(null) }) { Text("フォルダ変更") }
        }
        TextButton({ Sync.clearFolder() }) { Text("共有をやめる") }
    }

    if (renaming) {
        var name by remember { mutableStateOf(Sync.deviceName) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("この端末の名前") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton({ Sync.rename(name); renaming = false }) { Text("保存") } },
            dismissButton = { TextButton({ renaming = false }) { Text("やめる") } },
        )
    }
}

@Composable
private fun DeviceRow(name: String, total: Int, today: Int, updated: String, warning: String? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium)
            if (updated.isNotEmpty()) Text("更新 $updated", style = MaterialTheme.typography.bodySmall)
            warning?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("%,d 語".format(total), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            Text("今日 %,d".format(today), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** 読み方から推定したレベル */
@Composable
private fun LevelSection() {
    val books = Repo.allBooks()
    val est = Level.estimate(books)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.primary).padding(16.dp)
    ) {
        val on = MaterialTheme.colorScheme.onPrimary
        Text(if (Repo.remote.isEmpty()) "推定レベル（読み方から）" else "推定レベル（読み方から・全端末）", color = on, style = MaterialTheme.typography.labelLarge)
        if (est == null) {
            Text(
                "まだ判定できません。どれか1冊を300語以上読むと、読む速さと辞書の回数から推定を始めます。",
                color = on, style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            val s = Level.step50(est.score)
            Row(verticalAlignment = Alignment.Bottom) {
                Text("TOEIC $s", color = on, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                Text(" 点前後", color = on, modifier = Modifier.padding(bottom = 8.dp))
            }
            Text(
                "スムーズに読めそうな本：${Level.step50(est.score - 100)}〜$s 点相当\n" +
                    "根拠 ${est.books} 冊 ・ 目安なので ±100点ほどの幅があります（リーディング寄り）",
                color = on, style = MaterialTheme.typography.bodySmall,
            )
        }
    }

    if (est != null) {
        Spacer(Modifier.height(12.dp))
        LevelHistory(Level.history(books))
    }

    // 本ごとの内訳
    val judged = books.filter { Level.fit(it) != null && Level.bookLevel(it) > 0 }
        .sortedByDescending { Level.bookLevel(it) }
    if (judged.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        judged.forEach { b ->
            val f = Level.fit(b)!!
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(b.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    Text(
                        "TOEIC ${Level.step50(Level.bookLevel(b))}相当" +
                            (Level.wpm(b)?.let { " ・ 毎分${it}語" } ?: "") +
                            " ・ 辞書 %.1f回/千語".format(Level.lookupsPer1000(b)) +
                            (feelingLabel(b.feeling)?.let { " ・ 感想: $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                val color = when (f) {
                    Fit.SMOOTH -> MaterialTheme.colorScheme.secondary
                    Fit.SOME -> MaterialTheme.colorScheme.surfaceVariant
                    else -> MaterialTheme.colorScheme.errorContainer
                }
                Text(
                    f.label,
                    Modifier.clip(RoundedCornerShape(6.dp)).background(color).padding(horizontal = 8.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Text(
            "感想を記録した本は感想を優先します。数字での判定の基準：スムーズ＝毎分150語以上かつ辞書が千語に3回以下／難しい＝毎分90語未満か辞書が千語に10回超／" +
                "中断＝読みかけのまま2週間以上",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** 推定レベル（TOEICの目安）の移り変わり。全端末の本から日ごとに計算し直したもの */
@Composable
private fun LevelHistory(points: List<LevelPoint>) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).padding(16.dp)
    ) {
        Text("推定レベルの移り変わり", style = MaterialTheme.typography.titleMedium)
        if (points.size < 2) {
            Text(
                "判定できた日がまだ1日分だけです。読んだ本が増えると、ここに移り変わりのグラフが出ます。",
                style = MaterialTheme.typography.bodySmall,
            )
            return@Column
        }
        val first = points.first()
        val last = points.last()
        Text(
            "${first.date.monthValue}/${first.date.dayOfMonth}  TOEIC ${Level.step50(first.score)} → " +
                "いま ${Level.step50(last.score)} 点前後",
            style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))

        val lo = ((points.minOf { it.score } - 50) / 100 * 100).coerceAtLeast(200)
        val hi = ((points.maxOf { it.score } + 149) / 100 * 100).coerceAtMost(1000).coerceAtLeast(lo + 100)
        val start = first.date
        val span = ChronoUnit.DAYS.between(start, last.date).coerceAtLeast(1).toFloat()
        val lineColor = MaterialTheme.colorScheme.primary
        val gridColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)

        Row(Modifier.fillMaxWidth().height(160.dp)) {
            // 縦軸の目盛り（100点ごと）
            Column(Modifier.width(36.dp).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                Text("$hi", fontSize = 11.sp)
                Text("$lo", fontSize = 11.sp)
            }
            Canvas(Modifier.weight(1f).fillMaxHeight().padding(vertical = 7.dp)) {
                fun y(score: Int) = size.height * (1f - (score - lo).toFloat() / (hi - lo))
                fun x(p: LevelPoint) = size.width * ChronoUnit.DAYS.between(start, p.date) / span
                var g = lo
                while (g <= hi) {
                    drawLine(
                        gridColor, Offset(0f, y(g)), Offset(size.width, y(g)), strokeWidth = 1.dp.toPx(),
                        pathEffect = if (g == lo || g == hi) null else PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
                    )
                    g += 100
                }
                // 階段状につなぐ（次に本が増えるまで推定は変わらないため）
                val path = Path()
                points.forEachIndexed { i, p ->
                    if (i == 0) path.moveTo(x(p), y(p.score))
                    else {
                        path.lineTo(x(p), y(points[i - 1].score))
                        path.lineTo(x(p), y(p.score))
                    }
                }
                drawPath(path, lineColor, style = Stroke(width = 2.5.dp.toPx()))
                points.forEach { p -> drawCircle(lineColor, 3.5.dp.toPx(), Offset(x(p), y(p.score))) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 36.dp)) {
            Text("${first.date.monthValue}/${first.date.dayOfMonth}", fontSize = 11.sp, modifier = Modifier.weight(1f))
            Text("${last.date.monthValue}/${last.date.dayOfMonth}", fontSize = 11.sp)
        }

        // 50点刻みの表示が変わった日（新しい順）
        val changes = points.filterIndexed { i, p ->
            i == 0 || Level.step50(p.score) != Level.step50(points[i - 1].score)
        }.reversed().take(8)
        Spacer(Modifier.height(8.dp))
        changes.forEach { p ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Text(p.date.toString(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Text(
                    "TOEIC ${Level.step50(p.score)} ・ 根拠 ${p.books} 冊",
                    style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "その日までに読んだ本（全端末）で計算し直した目安です。本ごとの判定は今の記録（感想・速さ）を使うので、" +
                "その日に表示されていた値と少しずれることがあります。",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** 次に作ってもらう英文のおすすめ構成と、Claude への依頼文 */
@Composable
private fun NextTextCard() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("nexttext", Context.MODE_PRIVATE) }
    var topic by remember { mutableStateOf(prefs.getString("topic", "") ?: "") }
    val plan = NextText.plan()

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).padding(16.dp)
    ) {
        Text("次に読む英文をつくる", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            "TOEIC ${plan.level}点相当 ・ 約${plan.words}語 ・ 上位${"%,d".format(plan.vocabRank)}語 ・ 1文${plan.sentenceLen}語前後",
            style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold,
        )
        Text(plan.reason, style = MaterialTheme.typography.bodySmall)
        if (plan.reviewWords.isNotEmpty()) {
            Text("復習で混ぜる単語：${plan.reviewWords.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            topic,
            { topic = it; prefs.edit().putString("topic", it).apply() },
            label = { Text("内容の希望（空なら物語や日常の場面）") },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ sendToAi(context, NextText.prompt(plan, topic), CLAUDE_PACKAGE) }) { Text("Claudeで作る") }
            OutlinedButton({
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("prompt", NextText.prompt(plan, topic)))
                Toast.makeText(context, "依頼文をコピーしました", Toast.LENGTH_SHORT).show()
            }) { Text("依頼文をコピー") }
        }
        Text(
            "できた英文は、Claudeの回答を長押し→共有→「多読リーダー」で本棚に入ります。",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private const val CLAUDE_PACKAGE = "com.anthropic.claude"

private fun sendToAi(context: Context, text: String, pkg: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    try {
        context.startActivity(Intent(send).setPackage(pkg))
    } catch (e: Exception) {
        try {
            context.startActivity(Intent.createChooser(send, "AIアプリで作る"))
        } catch (e2: Exception) {
            Toast.makeText(context, "送れるアプリがありません", Toast.LENGTH_SHORT).show()
        }
    }
}
