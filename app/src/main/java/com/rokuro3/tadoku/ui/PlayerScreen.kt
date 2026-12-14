package com.rokuro3.tadoku.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rokuro3.tadoku.Speaker
import kotlinx.coroutines.delay

// 寝る前に見ても眩しくない、夜用の色
private val Night = Color(0xFF0E1622)
private val NightText = Color(0xFFD9D4C7)
private val NightDim = Color(0xFF7A8597)

/** ベッドで聞く用の読み上げ画面 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val items = Speaker.items
    val i = Speaker.index.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Speaker.sleepAt) {
        while (Speaker.sleepAt > 0) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }

    Column(Modifier.fillMaxSize().background(Night).statusBarsPadding().navigationBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClose) { Icon(Icons.Filled.ArrowBack, "戻る", tint = NightText) }
            Text(
                items.getOrNull(i)?.bookTitle ?: "読み上げ",
                color = NightText, fontSize = 17.sp, maxLines = 1, modifier = Modifier.weight(1f),
            )
        }

        // いま読んでいる段落（前後は薄く）
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            if (items.isEmpty()) {
                Text("聞くところがありません。本を読み進めてから試してください。", color = NightDim)
            }
            items.getOrNull(i - 1)?.let {
                Text(it.text, color = NightDim, fontSize = 15.sp, fontFamily = FontFamily.Serif, maxLines = 3)
                Spacer(Modifier.height(16.dp))
            }
            items.getOrNull(i)?.let {
                Text(it.text, color = NightText, fontSize = 21.sp, lineHeight = 32.sp, fontFamily = FontFamily.Serif)
            }
            items.getOrNull(i + 1)?.let {
                Spacer(Modifier.height(16.dp))
                Text(it.text, color = NightDim, fontSize = 15.sp, fontFamily = FontFamily.Serif, maxLines = 3)
            }
        }

        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Speaker.message?.let { msg ->
                Text(msg, color = Color(0xFFF2A541), fontSize = 13.sp)
                TextButton({ Speaker.openTtsSettings(context) }) { Text("音声の設定を開く", color = Color(0xFFF2A541)) }
            }
            if (items.isNotEmpty()) {
                LinearProgressIndicator(
                    progress = { (i + 1f) / items.size },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = Amber, trackColor = NightDim.copy(alpha = 0.3f),
                )
                Text("${i + 1} / ${items.size}", color = NightDim, fontSize = 13.sp)
            }
            Spacer(Modifier.height(8.dp))

            // 再生ボタン
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                TextButton({ Speaker.previous() }) { Text("⏮ 前へ", color = NightText, fontSize = 16.sp) }
                Spacer(Modifier.size(16.dp))
                FilledIconButton(
                    onClick = { Speaker.toggle() },
                    modifier = Modifier.size(76.dp),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Amber, contentColor = Night),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(if (Speaker.playing) "❚❚" else "▶", fontSize = 28.sp, color = Night)
                    }
                }
                Spacer(Modifier.size(16.dp))
                TextButton({ Speaker.next() }) { Text("次へ ⏭", color = NightText, fontSize = 16.sp) }
            }
            Spacer(Modifier.height(12.dp))

            Text("速さ", color = NightDim, fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0.7f to "ゆっくり", 0.85f to "やや遅く", 1.0f to "ふつう", 1.15f to "速め").forEach { (r, label) ->
                    NightChip(label, Speaker.rate == r) { Speaker.changeRate(r) }
                }
            }
            Text("発音", color = NightDim, fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NightChip("アメリカ英語", !Speaker.british) { Speaker.changeAccent(false) }
                NightChip("イギリス英語", Speaker.british) { Speaker.changeAccent(true) }
            }
            val left = if (Speaker.sleepAt > 0) ((Speaker.sleepAt - now) / 60_000 + 1).coerceAtLeast(1) else 0
            Text(
                if (left > 0) "スリープタイマー（あと${left}分で止まる）" else "スリープタイマー",
                color = NightDim, fontSize = 13.sp,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NightChip("オフ", Speaker.sleepAt == 0L) { Speaker.setSleepTimer(0) }
                listOf(10, 20, 30, 45).forEach { m ->
                    NightChip("${m}分", false) { Speaker.setSleepTimer(m) }
                }
            }
        }
    }
}

@Composable
private fun NightChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            labelColor = NightText,
            selectedContainerColor = Amber,
            selectedLabelColor = Night,
        ),
    )
}
