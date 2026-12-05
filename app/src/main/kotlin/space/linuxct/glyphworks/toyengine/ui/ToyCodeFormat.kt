package space.linuxct.glyphworks.toyengine.ui

/**
 * The stored code uses one space per level so it stays small. To read and edit it, two spaces per
 * level is kinder. The parser accepts any consistent indentation, so nothing is lost either way.
 */
object ToyCodeFormat {
    fun pretty(code: String): String =
        code.lines().joinToString("\n") { line ->
            val n = line.indexOfFirst { it != ' ' }.let { if (it < 0) 0 else it }
            " ".repeat(n * 2) + line.substring(n)
        }
}
