package com.rokuro3.tadoku

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.rokuro3.tadoku.data.Dictionary
import com.rokuro3.tadoku.data.Relay
import com.rokuro3.tadoku.data.Level
import com.rokuro3.tadoku.data.Repo
import com.rokuro3.tadoku.data.TextUtil
import com.rokuro3.tadoku.data.Sync
import com.rokuro3.tadoku.ui.GameScreen
import com.rokuro3.tadoku.ui.LibraryScreen
import com.rokuro3.tadoku.ui.PlayerScreen
import com.rokuro3.tadoku.ui.ReaderScreen
import com.rokuro3.tadoku.ui.StatsScreen
import com.rokuro3.tadoku.ui.TadokuTheme
import com.rokuro3.tadoku.ui.VocabScreen

class MainActivity : ComponentActivity() {

    /** 外から開かれた本を、画面側で開くための受け渡し */
    private var openRequest by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Level.init(applicationContext)
        com.rokuro3.tadoku.data.ShelfFilter.init(applicationContext)
        Repo.init(applicationContext)
        // 以前に追加した本のレベルを裏で計算する
        Thread { runCatching { Repo.convertGames(); Repo.ensureLevels() } }.start()
        Sync.init(applicationContext)
        Speaker.init(applicationContext)
        Dictionary.init(applicationContext)
        Relay.init(applicationContext)
        if (savedInstanceState == null) handleIntent(intent)

        setContent {
            TadokuTheme {
                var tab by rememberSaveable { mutableStateOf(0) }
                var openId by rememberSaveable { mutableStateOf<String?>(null) }
                var player by rememberSaveable { mutableStateOf(false) }
                val listen: (List<Segment>) -> Unit = { segs ->
                    Speaker.load(segs)
                    player = true
                }

                openRequest?.let { openId = it; openRequest = null }

                val current = openId?.let { Repo.book(it) }
                if (player) {
                    // 読み上げ画面を閉じても、再生は止めない（止めるのは一時停止ボタン）
                    BackHandler { player = false }
                    PlayerScreen(onClose = { player = false })
                } else if (current != null && current.isGame) {
                    BackHandler { openId = null }
                    GameScreen(
                        book = current, onClose = { openId = null },
                        onListen = { title, paras -> Speaker.loadText(title, paras); player = true },
                    )
                } else if (current != null) {
                    BackHandler { openId = null }
                    ReaderScreen(book = current, onClose = { openId = null }, onListen = listen)
                } else {
                    Scaffold(
                        bottomBar = {
                            NavigationBar {
                                NavigationBarItem(
                                    selected = tab == 0, onClick = { tab = 0 },
                                    icon = { Icon(Icons.Filled.List, null) }, label = { Text("本棚") },
                                )
                                NavigationBarItem(
                                    selected = tab == 1, onClick = { tab = 1 },
                                    icon = { Icon(Icons.Filled.DateRange, null) }, label = { Text("記録") },
                                )
                                NavigationBarItem(
                                    selected = tab == 2, onClick = { tab = 2 },
                                    icon = { Icon(Icons.Filled.Star, null) }, label = { Text("単語帳") },
                                )
                            }
                        }
                    ) { pad ->
                        val m = Modifier.padding(pad)
                        when (tab) {
                            0 -> LibraryScreen(m, onOpen = { openId = it }, onImport = ::importUri, onListen = listen, onShowPlayer = { player = true })
                            1 -> StatsScreen(m)
                            else -> VocabScreen(m)
                        }
                    }
                }
            }
        }
    }

    // アプリを開いたとき・閉じたときに共有フォルダと同期する。開いている間は見張って、変化があればすぐ同期する
    override fun onResume() {
        super.onResume()
        Sync.syncAsync()
        Sync.startWatching()
    }

    override fun onPause() {
        super.onPause()
        Sync.stopWatching()
        Sync.syncAsync()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { importUri(it, open = true) }
            Intent.ACTION_SEND -> {
                val stream: Uri? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (stream != null) {
                    importUri(stream, open = true)
                } else {
                    val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                    if (!text.isNullOrBlank()) {
                        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
                        val (title, body) = if (subject != null) subject to text
                        else TextUtil.splitTitle(text, text.trim().lineSequence().first().take(40))
                        openRequest = Repo.addBook(title, body).id
                    }
                }
            }
        }
    }

    /** テキストファイルを本棚に取り込む */
    fun importUri(uri: Uri, open: Boolean = false) {
        try {
            val text = contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            if (text.isNullOrBlank()) {
                Toast.makeText(this, "テキストが空でした", Toast.LENGTH_SHORT).show()
                return
            }
            var name: String? = null
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) name = c.getString(0)
            }
            val title = (name ?: uri.lastPathSegment ?: "無題").substringAfterLast('/').removeSuffix(".txt")
            val book = Repo.addBook(title, text)
            Toast.makeText(this, "「${book.title}」を追加しました（${book.totalWords}語）", Toast.LENGTH_SHORT).show()
            if (open) openRequest = book.id
        } catch (e: Exception) {
            Toast.makeText(this, "読み込めませんでした: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
