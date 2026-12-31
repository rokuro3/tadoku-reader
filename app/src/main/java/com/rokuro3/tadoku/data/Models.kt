package com.rokuro3.tadoku.data

/** 感想の表示名 */
fun feelingLabel(f: Int): String? = when (f) {
    1 -> "やさしい"
    2 -> "ちょうどいい"
    3 -> "難しい"
    else -> null
}

enum class BookStatus(val label: String) {
    UNREAD("未読"),
    READING("読書中"),
    FINISHED("読了"),
}

data class Book(
    val id: String,
    val title: String,
    val totalWords: Int,
    /** 再開位置（段落の番号） */
    val position: Int = 0,
    /** 今回の通読で読んだ語数（戻って読み直しても二重に数えない） */
    val wordsRead: Int = 0,
    val status: BookStatus = BookStatus.UNREAD,
    /** 読み終えた回数（再読も多読では大事なので数える） */
    val finishCount: Int = 0,
    /** 翻訳を引いた回数 */
    val lookups: Int = 0,
    val addedAt: Long = System.currentTimeMillis(),
    val lastReadAt: Long = 0L,
    val finishedOn: String? = null,
    /** 今日読み始めた位置（今日読んだところを聞く用） */
    val todayDate: String? = null,
    val todayStart: Int = 0,
    /** 本文から推定した難しさ（TOEIC相当の点数。0 は未計算） */
    val level: Int = 0,
    /** 実際に読んでいた時間と、その間に読んだ語数（読む速さの計算用。手を止めていた時間は除く） */
    val readMillis: Long = 0L,
    val timedWords: Int = 0,
    /** 読んだあとの感想（0=なし 1=やさしい 2=ちょうどいい 3=難しい） */
    val feeling: Int = 0,
    /** 作品名（例：銀河鉄道の夜）。空なら未分類 */
    val series: String = "",
    /** ジャンル（例：文学）。空なら未分類 */
    val genre: String = "",
    /** 共有フォルダの inbox から取り込んだとき、入っていたフォルダ（inbox からの道筋。例：fabre）。シリーズの見分けに使う */
    val folder: String = "",
    /** 取り込んだファイルの名前（シリーズの中の並べ順に使う） */
    val file: String = "",
    /** ゲームブックの結末の数（0 ならふつうの本） */
    val endingsTotal: Int = 0,
    /** ゲームブック：今回通ってきた場面。最後が今いる場面で、空なら最初から */
    val path: List<String> = emptyList(),
    /** ゲームブック：読んだことのある場面（語数は場面ごとに一度だけ数える） */
    val seen: List<String> = emptyList(),
    /** ゲームブック：見つけた結末の場面 */
    val endings: List<String> = emptyList(),
    /**
     * 読書の状態（未読・読書中・読了と、読んだ位置）を最後に変えた時刻。
     * 端末間で状態を合わせるとき、これが新しいほうに合わせる（0 は古い版で記録したもの）。
     */
    val stateAt: Long = 0L,
) {
    /** 状態の新しさ。古い版の記録（stateAt なし）は最後に読んだ時刻で代わりにする */
    val stateTime: Long get() = if (stateAt > 0) stateAt else lastReadAt

    val isGame: Boolean get() = endingsTotal > 0

    val progress: Float
        get() = if (totalWords == 0) 0f else (wordsRead.toFloat() / totalWords).coerceIn(0f, 1f)
}

data class DayLog(
    val date: String,          // yyyy-MM-dd（端末の日付）
    val words: Int = 0,
    val booksFinished: Int = 0,
)

data class VocabEntry(
    val id: String,
    val word: String,
    val meaning: String,
    val context: String,
    val bookTitle: String,
    val date: String,
)
