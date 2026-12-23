package com.rokuro3.tadoku.data

data class Choice(val target: String, val text: String)

/** ゲームブックの1場面。ending があれば結末 */
data class Scene(val id: String, val text: String, val choices: List<Choice>, val ending: String?) {
    /** 読む語数（選択肢も含む） */
    val words: Int = TextUtil.countWords(text) + choices.sumOf { TextUtil.countWords(it.text) }
}

/**
 * 選択肢で話が変わる読み物。書き方は docs/next-text.md の「ゲームブック」。
 *
 *     == beach ==
 *     （本文）
 *     -> cave: Go into the cave.
 *     -> village: Go back to the village.
 *
 *     == home ==
 *     （本文）
 *     結末: A Quiet Night
 */
class Gamebook(val scenes: Map<String, Scene>, val start: String) {
    val endings: List<Scene> = scenes.values.filter { it.ending != null }
    val totalWords: Int = scenes.values.sumOf { it.words }

    /** 印を除いた英文だけ（レベルの計算用） */
    val plainText: String
        get() = scenes.values.joinToString("\n\n") { s -> (listOf(s.text) + s.choices.map { it.text }).joinToString("\n\n") }

    /** 通った道のうち、最後に選択肢が2つ以上あった場面までの道。なければ最初の場面 */
    fun backToLastChoice(path: List<String>): List<String> {
        val i = path.dropLast(1).indexOfLast { (scenes[it]?.choices?.size ?: 0) >= 2 }
        return if (i >= 0) path.take(i + 1) else listOf(start)
    }

    companion object {
        private val sceneRegex = Regex("^==\\s*([A-Za-z0-9_-]+)\\s*==$")
        private val choiceRegex = Regex("^->\\s*([A-Za-z0-9_-]+)\\s*:\\s*(.+)$")
        private val endingRegex = Regex("^結末\\s*[:：]\\s*(.+)$")

        /** 最初の行が場面の印なら、ゲームブックの形をしている */
        fun looksLike(text: String): Boolean =
            text.trimStart('\uFEFF').trimStart().lineSequence().firstOrNull()?.trim()?.let(sceneRegex::matches) ?: false

        /** ゲームブックでない、または行き先のない選択肢などがあって遊べないときは null */
        fun parse(text: String): Gamebook? {
            if (!looksLike(text)) return null
            val scenes = LinkedHashMap<String, Scene>()
            var id: String? = null
            val body = StringBuilder()
            var choices = mutableListOf<Choice>()
            var ending: String? = null
            fun close() {
                id?.let { scenes[it] = Scene(it, body.toString().trim(), choices, ending) }
                body.clear(); choices = mutableListOf(); ending = null
            }
            text.trimStart('\uFEFF').lineSequence().forEach { raw ->
                val line = raw.trim()
                val scene = sceneRegex.find(line)
                val choice = choiceRegex.find(line)
                val end = endingRegex.find(line)
                when {
                    scene != null -> { close(); id = scene.groupValues[1] }
                    choice != null -> choices.add(Choice(choice.groupValues[1], choice.groupValues[2].trim()))
                    end != null -> ending = end.groupValues[1].trim()
                    else -> body.append(line).append('\n')
                }
            }
            close()
            val ok = scenes.values.any { it.ending != null } && scenes.values.all { s ->
                (s.ending != null) != s.choices.isNotEmpty() && s.choices.all { it.target in scenes }
            }
            return if (ok) Gamebook(scenes, scenes.keys.first()) else null
        }
    }
}
