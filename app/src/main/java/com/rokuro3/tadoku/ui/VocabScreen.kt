package com.rokuro3.tadoku.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rokuro3.tadoku.data.Repo

@Composable
fun VocabScreen(modifier: Modifier) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val all = Repo.allVocab()   // 全端末の単語帳
    val shown = all.filter {
        query.isBlank() || it.word.contains(query, true) || it.meaning.contains(query) || it.bookTitle.contains(query, true)
    }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "単語帳 ${all.size}", style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
            )
            TextButton({
                clipboard.setText(AnnotatedString(Repo.vocabMarkdown()))
                Toast.makeText(context, "Markdownでコピーしました", Toast.LENGTH_SHORT).show()
            }, enabled = all.isNotEmpty()) { Text("Markdownでコピー") }
        }
        OutlinedTextField(
            query, { query = it }, singleLine = true, placeholder = { Text("検索") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        if (all.isEmpty()) {
            Text(
                "読書中に単語をタップして「単語帳に追加」すると、ここに例文つきで貯まります。",
                Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium,
            )
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(shown, key = { it.id }) { v ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, bottom = 10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(v.word, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("  ${v.meaning}", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(v.context, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Serif)
                        Text("${v.bookTitle} ・ ${v.date}", style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton({ Repo.deleteVocab(v.id) }) { Icon(Icons.Filled.Delete, "削除") }
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}
