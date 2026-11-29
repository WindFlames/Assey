package io.savant.assey.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.withStyle

/**
 * 代码着色只用这几个色槽，具体颜色由主题推导（亮/暗各一套），
 * 保证在动态取色的主题下也不会出现看不清的搭配。
 */
internal data class CodePalette(
    val plain: Color,
    val keyword: Color,
    val string: Color,
    val number: Color,
    val comment: Color,
    val call: Color
)

/**
 * 轻量语法着色：只认注释、字符串、数字、关键字、调用名。
 *
 * 刻意不做真正的词法/语法分析——它跑在渲染路径上，而且**绝不能改变代码内容**
 * （Chat 里的代码块是要被复制的）。认不出的语言原样返回，不做任何猜测。
 */
internal object CodeHighlighter {

    fun highlight(code: String, language: String, palette: CodePalette): AnnotatedString {
        val spec = LanguageSpec.of(language) ?: return AnnotatedString(code)
        return buildAnnotatedString {
            var i = 0
            val n = code.length
            while (i < n) {
                val c = code[i]
                val lineComment = spec.lineComment
                if (lineComment != null && code.startsWith(lineComment, i)) {
                    var end = code.indexOf('\n', i)
                    if (end < 0) end = n
                    withStyle(SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic)) {
                        append(code.substring(i, end))
                    }
                    i = end
                    continue
                }

                val blockOpen = spec.blockOpen
                if (blockOpen != null && code.startsWith(blockOpen, i)) {
                    val close = code.indexOf(spec.blockClose, i + blockOpen.length)
                    val end = if (close < 0) n else close + spec.blockClose.length
                    withStyle(SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic)) {
                        append(code.substring(i, end))
                    }
                    i = end
                    continue
                }

                val quoteAllowed = c == '"' || c == '\'' || (c == '`' && spec.backtick)
                if (quoteAllowed) {
                    val triple = spec.tripleQuoted && i + 2 < n && code[i + 1] == c && code[i + 2] == c
                    val delimiter = if (triple) "$c$c$c" else c.toString()
                    var j = i + delimiter.length
                    while (j < n) {
                        if (!triple && code[j] == '\n') break
                        if (code[j] == '\\' && spec.backslashEscape) {
                            j += 2
                            continue
                        }
                        if (code.startsWith(delimiter, j)) {
                            j += delimiter.length
                            break
                        }
                        j++
                    }
                    val end = j.coerceAtMost(n)
                    withStyle(SpanStyle(color = palette.string)) { append(code.substring(i, end)) }
                    i = end
                    continue
                }

                if (c.isDigit()) {
                    var j = i
                    while (j < n && (code[j].isLetterOrDigit() || code[j] == '_' || code[j] == '.')) j++
                    withStyle(SpanStyle(color = palette.number)) { append(code.substring(i, j)) }
                    i = j
                    continue
                }

                if (c.isLetter() || c == '_') {
                    var j = i
                    while (j < n && (code[j].isLetterOrDigit() || code[j] == '_')) j++
                    val word = code.substring(i, j)
                    val style = when {
                        word in spec.keywords -> SpanStyle(color = palette.keyword)
                        word in CONSTANTS -> SpanStyle(color = palette.number)
                        looksLikeCall(code, j) -> SpanStyle(color = palette.call)
                        else -> null
                    }
                    if (style == null) append(word) else withStyle(style) { append(word) }
                    i = j
                    continue
                }

                append(c)
                i++
            }
        }
    }

    private fun looksLikeCall(code: String, from: Int): Boolean {
        var k = from
        while (k < code.length && (code[k] == ' ' || code[k] == '\t')) k++
        return k < code.length && code[k] == '('
    }

    private val CONSTANTS = setOf(
        "true", "false", "null", "nil", "None", "True", "False", "undefined", "NaN"
    )
}

private class LanguageSpec(
    val keywords: Set<String>,
    val lineComment: String? = "//",
    val blockOpen: String? = null,
    val blockClose: String = "",
    val tripleQuoted: Boolean = false,
    val backtick: Boolean = false,
    val backslashEscape: Boolean = true
) {

    companion object {
        private val KOTLIN = setOf(
            "fun", "val", "var", "if", "else", "when", "for", "while", "do", "return",
            "class", "object", "interface", "data", "sealed", "enum", "annotation",
            "override", "open", "abstract", "final", "private", "public", "internal", "protected",
            "suspend", "inline", "noinline", "crossinline", "reified", "operator", "infix",
            "import", "package", "in", "is", "as", "by", "companion", "init", "constructor",
            "this", "super", "try", "catch", "finally", "throw", "break", "continue",
            "lateinit", "const", "typealias", "where", "out", "vararg", "expect", "actual",
            "get", "set", "field"
        )
        private val JAVA = setOf(
            "public", "private", "protected", "class", "interface", "enum", "record", "extends",
            "implements", "new", "return", "if", "else", "for", "while", "do", "switch", "case",
            "default", "break", "continue", "static", "final", "void", "int", "long", "short",
            "byte", "char", "float", "double", "boolean", "try", "catch", "finally", "throw",
            "throws", "import", "package", "this", "super", "instanceof", "abstract", "synchronized",
            "volatile", "transient", "native", "assert", "var", "yield", "sealed", "permits"
        )
        private val JS = setOf(
            "const", "let", "var", "function", "return", "if", "else", "for", "while", "do",
            "switch", "case", "default", "break", "continue", "new", "class", "extends", "super",
            "static", "get", "set", "async", "await", "yield", "try", "catch", "finally", "throw",
            "typeof", "instanceof", "delete", "void", "in", "of", "this", "import", "export",
            "from", "as", "default", "interface", "type", "enum", "namespace", "declare", "readonly"
        )
        private val PYTHON = setOf(
            "def", "class", "lambda", "return", "if", "elif", "else", "for", "while", "break",
            "continue", "pass", "import", "from", "as", "with", "try", "except", "finally",
            "raise", "assert", "del", "global", "nonlocal", "yield", "async", "await", "in", "is",
            "and", "or", "not", "None", "True", "False", "self", "cls", "match", "case"
        )
        private val GO = setOf(
            "func", "package", "import", "var", "const", "type", "struct", "interface", "map",
            "chan", "go", "defer", "select", "range", "return", "if", "else", "for", "switch",
            "case", "default", "break", "continue", "fallthrough", "goto", "nil", "true", "false"
        )
        private val RUST = setOf(
            "fn", "let", "mut", "struct", "enum", "impl", "trait", "use", "mod", "pub", "crate",
            "super", "self", "Self", "return", "if", "else", "match", "for", "while", "loop",
            "break", "continue", "as", "where", "dyn", "ref", "move", "async", "await", "unsafe",
            "const", "static", "type", "in", "true", "false", "Some", "None", "Ok", "Err"
        )
        private val SHELL = setOf(
            "if", "then", "else", "elif", "fi", "for", "in", "do", "done", "while", "until",
            "case", "esac", "function", "return", "export", "local", "readonly", "source", "eval",
            "sudo", "cd", "echo", "exit", "set", "unset", "shift", "trap"
        )
        private val SQL = setOf(
            "select", "from", "where", "insert", "into", "values", "update", "set", "delete",
            "join", "left", "right", "inner", "outer", "full", "cross", "on", "group", "by",
            "order", "having", "limit", "offset", "as", "and", "or", "not", "null", "is",
            "create", "table", "index", "view", "drop", "alter", "primary", "key", "foreign",
            "references", "distinct", "union", "all", "exists", "like", "between", "case", "when",
            "then", "else", "end", "with", "returning"
        )
        private val C_FAMILY = setOf(
            "int", "char", "float", "double", "void", "struct", "union", "enum", "typedef",
            "return", "if", "else", "for", "while", "do", "switch", "case", "default", "break",
            "continue", "goto", "const", "static", "extern", "inline", "unsigned", "signed",
            "long", "short", "sizeof", "include", "define", "ifdef", "ifndef", "endif", "class",
            "public", "private", "protected", "namespace", "template", "typename", "using",
            "new", "delete", "this", "try", "catch", "throw", "virtual", "override", "nullptr"
        )
        private val SWIFT = setOf(
            "func", "let", "var", "class", "struct", "enum", "protocol", "extension", "import",
            "return", "if", "else", "guard", "for", "in", "while", "repeat", "switch", "case",
            "default", "break", "continue", "defer", "try", "catch", "throw", "throws", "self",
            "super", "init", "deinit", "static", "final", "public", "private", "internal",
            "override", "mutating", "lazy", "weak", "unowned", "where", "as", "is", "nil"
        )
        private val KOTLIN_SPEC = LanguageSpec(
            KOTLIN, blockOpen = "/*", blockClose = "*/", tripleQuoted = true
        )
        private val SPECS: Map<String, LanguageSpec> = mapOf(
            "kotlin" to KOTLIN_SPEC,
            "java" to LanguageSpec(JAVA, blockOpen = "/*", blockClose = "*/", tripleQuoted = true),
            "javascript" to LanguageSpec(
                JS, blockOpen = "/*", blockClose = "*/", tripleQuoted = true, backtick = true
            ),
            "json" to LanguageSpec(emptySet(), lineComment = null, backslashEscape = true),
            "python" to LanguageSpec(
                PYTHON, lineComment = "#", tripleQuoted = true
            ),
            "go" to LanguageSpec(GO, blockOpen = "/*", blockClose = "*/", backtick = true),
            "rust" to LanguageSpec(RUST, blockOpen = "/*", blockClose = "*/"),
            "shell" to LanguageSpec(SHELL, lineComment = "#", backtick = true),
            "sql" to LanguageSpec(SQL, lineComment = "--", blockOpen = "/*", blockClose = "*/"),
            "c" to LanguageSpec(C_FAMILY, blockOpen = "/*", blockClose = "*/"),
            "swift" to LanguageSpec(
                SWIFT, blockOpen = "/*", blockClose = "*/", tripleQuoted = true
            ),
            "yaml" to LanguageSpec(emptySet(), lineComment = "#"),
            "markup" to LanguageSpec(
                emptySet(), lineComment = null, blockOpen = "<!--", blockClose = "-->"
            )
        )

        private val ALIASES = mapOf(
            "kt" to "kotlin", "kts" to "kotlin",
            "js" to "javascript", "jsx" to "javascript", "mjs" to "javascript",
            "cjs" to "javascript", "node" to "javascript",
            "ts" to "javascript", "tsx" to "javascript", "typescript" to "javascript",
            "py" to "python", "python3" to "python",
            "golang" to "go",
            "rs" to "rust",
            "sh" to "shell", "bash" to "shell", "zsh" to "shell", "console" to "shell",
            "shell-session" to "shell", "terminal" to "shell",
            "psql" to "sql", "mysql" to "sql", "postgresql" to "sql", "sqlite" to "sql",
            "c++" to "c", "cc" to "c", "cpp" to "c", "cxx" to "c", "h" to "c", "hpp" to "c",
            "objc" to "c", "objective-c" to "c", "csharp" to "c", "cs" to "c",
            "yml" to "yaml",
            "html" to "markup", "xml" to "markup", "svg" to "markup", "vue" to "markup",
            "xsd" to "markup", "plist" to "markup",
            "jsonc" to "json", "json5" to "json",
            "properties" to "yaml", "toml" to "yaml", "ini" to "yaml"
        )

        fun of(language: String): LanguageSpec? {
            val key = language.trim().lowercase().substringBefore(' ').substringBefore('{')
            if (key.isEmpty()) return null
            val canonical = ALIASES[key] ?: key
            return SPECS[canonical]
        }
    }
}
