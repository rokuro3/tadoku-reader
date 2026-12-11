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
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
fun StatsScreen(modifier: Modifier) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val today = LocalDate.now()
    val days = (13 downTo 0).map { today.minusDays(it.toLong()) }
    val week = (0..6).sumOf { Repo.wordsOn(today.minusDays(it.toLong()).toString()) }
    val month = Repo.logs.values.filter { it.date.startsWith(today.toString().take(7)) }.sumOf { it.words }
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
        Text("読み終えた本", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        val finished = Repo.books.filter { it.finishCount > 0 }.sortedByDescending { it.finishedOn ?: "" }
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
