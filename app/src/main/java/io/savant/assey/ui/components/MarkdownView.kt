package io.savant.assey.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.savant.assey.md.MarkdownBlocks
import io.savant.assey.md.MdAlign
import io.savant.assey.md.MdBlock
import io.savant.assey.md.MdItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLDecoder

/**
 * 自绘 Markdown 预览：标题 / 段落 / 列表 / 任务项 / 引用 / 表格 / 代码 / 公式 / 本地图片。
 *
 * 两层用法：
 *  - [MarkdownView]：整页阅读（解析结果），字号更大，自带滚动。
 *  - [MarkdownBlockColumn]：嵌进聊天或卡片里的一段列，字号收紧，配合外层 LazyColumn。
 *
 * 视觉上有个原则：**所有容器色都由 `inverseSurface` 的透明度叠加出来**，
 * 而不是直接取 `surfaceVariant` 之类的具体色阶——这样无论宿主背景是页面底色
 * 还是聊天气泡，代码块、表头、行内代码都能保持稳定的对比度（亮/暗主题同理）。
 */
@Composable
fun MarkdownView(markdown: String, assetsDir: File?, modifier: Modifier = Modifier) {
    val blocks = remember(markdown) { MarkdownBlocks.parse(markdown) }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        itemsIndexed(blocks) { _, block -> BlockView(block, assetsDir, compact = false) }
    }
}

/**
 * 把 Markdown 渲染成一段**不可滚动**的列，用于嵌进外层的 LazyColumn（例如聊天气泡）。
 * 与 [MarkdownView] 共用同一套 [BlockView]，只是外层由 LazyColumn 换成 Column。
 */
@Composable
fun MarkdownBlockColumn(
    markdown: String,
    assetsDir: File? = null,
    modifier: Modifier = Modifier
) {
    val blocks = remember(markdown) { MarkdownBlocks.parse(markdown) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        blocks.forEach { block -> BlockView(block, assetsDir, compact = true) }
    }
}

@Composable
private fun BlockView(block: MdBlock, assetsDir: File?, compact: Boolean) {
    when (block) {
        is MdBlock.Heading -> HeadingView(block.level, block.text, compact)
        is MdBlock.Paragraph -> Text(
            text = inlineText(block.text),
            fontSize = if (compact) 15.sp else 15.5.sp,
            lineHeight = if (compact) 24.sp else 26.sp,
            color = MaterialTheme.colorScheme.onSurface
        )

        is MdBlock.Code -> CodeBlock(block)
        is MdBlock.Quote -> QuoteBlock(block.text)
        is MdBlock.Bullets -> BulletList(block.items)
        is MdBlock.Table -> TableView(block, compact)
        is MdBlock.Image -> ImageBlock(block, assetsDir)
        is MdBlock.Math -> MathBlock(block.text)

        MdBlock.Divider -> HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.padding(vertical = 2.dp)
        )
    }
}

@Composable
private fun HeadingView(level: Int, text: String, compact: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val size = if (compact) {
        when (level) {
            1 -> 19.sp
            2 -> 17.sp
            3 -> 15.5.sp
            4 -> 15.sp
            else -> 14.5.sp
        }
    } else {
        when (level) {
            1 -> 25.sp
            2 -> 21.sp
            3 -> 18.sp
            4 -> 16.sp
            else -> 15.sp
        }
    }
    Column(Modifier.padding(top = if (level <= 2) 10.dp else 4.dp)) {
        Text(
            text = inlineText(text),
            fontSize = size,
            lineHeight = (size.value * 1.35f).sp,
            fontWeight = if (level <= 2) FontWeight.Bold else FontWeight.SemiBold,
            letterSpacing = (-0.1).sp,
            color = scheme.onSurface
        )
        if (level == 1) {
            Spacer(Modifier.height(7.dp))
            HorizontalDivider(
                thickness = 1.dp,
                color = scheme.primary.copy(alpha = 0.35f)
            )
        } else if (level == 2 && !compact) {
            Spacer(Modifier.height(6.dp))
            HorizontalDivider(
                thickness = 0.7.dp,
                color = scheme.outlineVariant.copy(alpha = 0.8f)
            )
        }
    }
}

@Composable
private fun CodeBlock(block: MdBlock.Code) {
    val theme = rememberCodeTheme()
    val highlighted = remember(block.code, block.language, theme.palette) {
        CodeHighlighter.highlight(block.code, block.language, theme.palette)
    }
    val context = LocalContext.current
    var wrap by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }

    Surface(
        color = theme.panel,
        contentColor = theme.palette.plain,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, theme.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.03f))
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = block.language.ifBlank { "code" }.uppercase(),
                    fontSize = 10.sp,
                    letterSpacing = 0.8.sp,
                    fontWeight = FontWeight.Medium,
                    color = theme.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                CodeAction(
                    label = if (wrap) "不换行" else "换行",
                    color = theme.action
                ) { wrap = !wrap }
                CodeAction(
                    label = if (copied) "已复制" else "复制",
                    icon = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                    color = theme.action
                ) {
                    copyToClipboard(context, block.code)
                    copied = true
                }
            }
            HorizontalDivider(color = theme.divider)
            Box(
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (wrap) Modifier else Modifier.horizontalScroll(rememberScrollState())
                    )
            ) {
                Text(
                    text = highlighted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    softWrap = wrap,
                    color = theme.palette.plain,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun CodeAction(
    label: String,
    icon: ImageVector? = null,
    color: Color,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(13.dp)
            )
            Spacer(Modifier.width(4.dp))
        }
        Text(label, fontSize = 11.sp, color = color)
    }
}

@Composable
private fun QuoteBlock(text: String) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        Box(
            Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(scheme.primary.copy(alpha = 0.5f), RoundedCornerShape(2.dp))
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = inlineText(text),
            fontSize = 14.5.sp,
            lineHeight = 23.sp,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun BulletList(items: List<MdItem>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { item -> BulletRow(item) }
    }
}

@Composable
private fun BulletRow(item: MdItem) {
    val scheme = MaterialTheme.colorScheme
    val indent = (item.level.coerceIn(0, 4) * 14).dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = indent),
        verticalAlignment = Alignment.Top
    ) {
        when {
            item.task != null -> TaskMark(checked = item.task)
            else -> Text(
                text = if (item.ordered) item.marker else bulletGlyph(item.level),
                fontSize = 14.sp,
                lineHeight = 24.sp,
                textAlign = if (item.ordered) TextAlign.End else TextAlign.Center,
                fontFamily = if (item.ordered) FontFamily.Monospace else FontFamily.Default,
                color = if (item.ordered) scheme.onSurfaceVariant else scheme.primary,
                modifier = Modifier.width(26.dp)
            )
        }
        Spacer(Modifier.width(4.dp))
        Text(
            text = inlineText(item.text),
            fontSize = 15.sp,
            lineHeight = 24.sp,
            color = if (item.task == true) {
                scheme.onSurfaceVariant
            } else {
                Color.Unspecified
            },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun TaskMark(checked: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(width = 26.dp, height = 20.dp)
            .padding(top = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(15.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (checked) scheme.primary else Color.Transparent)
                .border(
                    width = 1.5.dp,
                    color = if (checked) scheme.primary else scheme.outline,
                    shape = RoundedCornerShape(4.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = scheme.onPrimary,
                    modifier = Modifier.size(11.dp)
                )
            }
        }
    }
}

@Composable
private fun TableView(table: MdBlock.Table, compact: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val columns = maxOf(
        table.header.size,
        table.rows.maxOfOrNull { it.size } ?: 0
    ).coerceAtLeast(1)
    val widths = remember(table, compact) { columnWidths(table, columns, compact) }
    val shape = RoundedCornerShape(10.dp)
    val dividerColor = scheme.outlineVariant.copy(alpha = 0.55f)

    Column(
        Modifier
            .horizontalScroll(rememberScrollState())
            .clip(shape)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.8f), shape)
    ) {
        Row(Modifier.background(scheme.inverseSurface.copy(alpha = 0.08f))) {
            for (column in 0 until columns) {
                TableCell(
                    text = table.header.getOrElse(column) { "" },
                    width = widths[column],
                    align = table.aligns.getOrNull(column) ?: MdAlign.START,
                    header = true,
                    compact = compact
                )
            }
        }
        HorizontalDivider(thickness = 0.7.dp, color = dividerColor)
        table.rows.forEachIndexed { index, row ->
            Row(
                Modifier.background(
                    if (index % 2 == 1) scheme.inverseSurface.copy(alpha = 0.03f) else Color.Transparent
                )
            ) {
                for (column in 0 until columns) {
                    TableCell(
                        text = row.getOrElse(column) { "" },
                        width = widths[column],
                        align = table.aligns.getOrNull(column) ?: MdAlign.START,
                        header = false,
                        compact = compact
                    )
                }
            }
            if (index != table.rows.lastIndex) {
                HorizontalDivider(thickness = 0.6.dp, color = dividerColor)
            }
        }
    }
}

@Composable
private fun TableCell(
    text: String,
    width: Dp,
    align: MdAlign,
    header: Boolean,
    compact: Boolean
) {
    Text(
        text = inlineText(text),
        modifier = Modifier
            .width(width)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        fontSize = if (compact) 12.sp else 12.5.sp,
        lineHeight = 18.sp,
        textAlign = when (align) {
            MdAlign.START -> TextAlign.Start
            MdAlign.CENTER -> TextAlign.Center
            MdAlign.END -> TextAlign.End
        },
        fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal,
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun MathBlock(text: String) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(
            color = scheme.inverseSurface.copy(alpha = 0.05f),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            Text(
                text = text,
                fontFamily = FontFamily.Serif,
                fontSize = 14.sp,
                lineHeight = 22.sp,
                softWrap = false,
                textAlign = TextAlign.Center,
                color = scheme.onSurface,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun ImageBlock(block: MdBlock.Image, assetsDir: File?) {
    val file = remember(block.path, assetsDir?.absolutePath) { resolveImage(block.path, assetsDir) }
    val bitmap by produceState<ImageBitmap?>(initialValue = null, file?.absolutePath) {
        value = if (file == null) null else withContext(Dispatchers.IO) { decodeSampled(file) }
    }
    Column(Modifier.fillMaxWidth()) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = block.alt,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(
                        width = 0.7.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(10.dp)
                    ),
                contentScale = ContentScale.Fit
            )
        } else {
            Surface(
                color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.05f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (file == null) {
                        "图片未找到：${block.path}"
                    } else {
                        "图片无法解码：${block.path}"
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
        if (block.alt.isNotBlank()) {
            Text(
                text = block.alt,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 5.dp, start = 2.dp)
            )
        }
    }
}

@Composable
private fun inlineText(text: String): AnnotatedString {
    val scheme = MaterialTheme.colorScheme
    val linkColor = scheme.primary
    val codeBackground = scheme.inverseSurface.copy(alpha = 0.09f)
    return remember(text, linkColor, codeBackground) {
        buildAnnotatedString { appendInline(text, SpanStyle(), linkColor, codeBackground) }
    }
}

/**
 * 行内解析：粗体 / 斜体 / 行内代码 / 删除线 / 链接 / 裸链接 / 行内公式。
 *
 * 全部手写而不引第三方解析器，原因是这里只需要「把记号变成 Span」，
 * 但不能容忍解析器改写文本（聊天里要能照原样复制）。
 */
private fun AnnotatedString.Builder.appendInline(
    text: String,
    base: SpanStyle,
    linkColor: Color,
    codeBackground: Color
) {
    var i = 0
    val plain = StringBuilder()

    fun flush() {
        if (plain.isNotEmpty()) {
            withStyle(base) { append(plain.toString()) }
            plain.clear()
        }
    }

    while (i < text.length) {
        // 反斜杠转义：原样输出下一个字符
        if (text[i] == '\\' && i + 1 < text.length) {
            plain.append(text[i + 1])
            i += 2
            continue
        }

        // 行内图片：只显示 alt
        if (text.startsWith("![", i)) {
            val close = text.indexOf("](", i)
            val end = if (close > 0) text.indexOf(')', close) else -1
            if (close in 1..<end) {
                flush()
                withStyle(base.merge(SpanStyle(fontStyle = FontStyle.Italic))) {
                    append(text.substring(i + 2, close))
                }
                i = end + 1
                continue
            }
        }

        // 粗斜体
        if (text.startsWith("***", i)) {
            val end = text.indexOf("***", i + 3)
            if (end > i + 3) {
                flush()
                val merged = base.merge(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic))
                withStyle(merged) {
                    appendInline(text.substring(i + 3, end), merged, linkColor, codeBackground)
                }
                i = end + 3
                continue
            }
        }

        // 粗体
        if (text.startsWith("**", i) || text.startsWith("__", i)) {
            val marker = text.substring(i, i + 2)
            val end = text.indexOf(marker, i + 2)
            if (end > i + 2) {
                flush()
                val merged = base.merge(SpanStyle(fontWeight = FontWeight.Bold))
                withStyle(merged) {
                    appendInline(text.substring(i + 2, end), merged, linkColor, codeBackground)
                }
                i = end + 2
                continue
            }
        }

        // 删除线
        if (text.startsWith("~~", i)) {
            val end = text.indexOf("~~", i + 2)
            if (end > i + 2) {
                flush()
                val merged = base.merge(SpanStyle(textDecoration = TextDecoration.LineThrough))
                withStyle(merged) {
                    appendInline(text.substring(i + 2, end), merged, linkColor, codeBackground)
                }
                i = end + 2
                continue
            }
        }

        // 行内代码：两侧补细空格，让底色看起来像一枚胶囊
        if (text[i] == '`') {
            var ticks = 1
            while (i + ticks < text.length && text[i + ticks] == '`') ticks++
            val delimiter = "`".repeat(ticks)
            val end = text.indexOf(delimiter, i + ticks)
            if (end > i + ticks) {
                flush()
                val code = text.substring(i + ticks, end).trim()
                val merged = base.merge(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        background = codeBackground
                    )
                )
                withStyle(merged) { append("\u2009$code\u2009") }
                i = end + ticks
                continue
            }
        }

        // [文本](链接 "标题")
        if (text[i] == '[') {
            val close = text.indexOf("](", i)
            val end = if (close > 0) text.indexOf(')', close) else -1
            if (close in 1..<end) {
                flush()
                val label = text.substring(i + 1, close)
                val target = text.substring(close + 2, end).trim()
                    .substringBefore(' ')
                    .trim('<', '>')
                withLink(
                    LinkAnnotation.Url(
                        url = target,
                        styles = TextLinkStyles(
                            style = base.merge(
                                SpanStyle(
                                    color = linkColor,
                                    textDecoration = TextDecoration.Underline
                                )
                            )
                        )
                    )
                ) {
                    appendInline(label, base, linkColor, codeBackground)
                }
                i = end + 1
                continue
            }
        }

        // 行内公式：$ 后紧跟非空白、收尾不落在空白上，避免把 "$5 ... $10" 当公式
        if (text[i] == '$' && i + 1 < text.length && !text[i + 1].isWhitespace()) {
            var end = text.indexOf('$', i + 1)
            while (end > 0 && text[end - 1].isWhitespace()) {
                end = text.indexOf('$', end + 1)
            }
            if (end > i + 1) {
                flush()
                val merged = base.merge(
                    SpanStyle(
                        fontFamily = FontFamily.Serif,
                        fontStyle = FontStyle.Italic,
                        background = codeBackground
                    )
                )
                withStyle(merged) { append(text.substring(i + 1, end)) }
                i = end + 1
                continue
            }
        }

        // 裸链接
        if (text[i] == 'h' &&
            (text.startsWith("https://", i) || text.startsWith("http://", i)) &&
            (i == 0 || !text[i - 1].isLetterOrDigit())
        ) {
            var end = i
            while (end < text.length && !text[end].isWhitespace() && text[end] !in URL_STOP_CHARS) {
                end++
            }
            val url = text.substring(i, end).trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}')
            flush()
            withLink(
                LinkAnnotation.Url(
                    url = url,
                    styles = TextLinkStyles(
                        style = base.merge(
                            SpanStyle(
                                color = linkColor,
                                textDecoration = TextDecoration.Underline
                            )
                        )
                    )
                )
            ) {
                append(url)
            }
            i += url.length
            continue
        }

        // 斜体：中文里 "*重点*" 前面常是汉字，不能按「前一字符不是字母」来判定
        val c = text[i]
        if (c == '*' || c == '_') {
            val prev = if (i == 0) null else text[i - 1]
            val canOpen = when {
                prev == null -> true
                c == '_' -> !prev.isLetterOrDigit() && prev != '_'
                prev.isCjk() -> true
                else -> !prev.isLetterOrDigit()
            }
            if (canOpen) {
                var end = text.indexOf(c, i + 1)
                if (end == i + 1) end = text.indexOf(c, end + 1)
                val canClose = end > i + 1 &&
                    !text[end - 1].isWhitespace() &&
                    (end + 1 >= text.length ||
                        !text[end + 1].isLetterOrDigit() ||
                        text[end + 1].isCjk()) &&
                    !text.startsWith("$c$c", i) // 交给前面的粗体分支
                if (canClose) {
                    flush()
                    val merged = base.merge(SpanStyle(fontStyle = FontStyle.Italic))
                    withStyle(merged) {
                        appendInline(text.substring(i + 1, end), merged, linkColor, codeBackground)
                    }
                    i = end + 1
                    continue
                }
            }
        }

        plain.append(text[i])
        i++
    }
    flush()
}

private fun Char.isCjk(): Boolean =
    code in 0x2E80..0x9FFF || code in 0xF900..0xFAFF || code in 0xFF00..0xFFEF

private fun bulletGlyph(level: Int): String = when (level.coerceIn(0, 3)) {
    0 -> "•"
    1 -> "◦"
    2 -> "▪"
    else -> "·"
}

private fun columnWidths(table: MdBlock.Table, columns: Int, compact: Boolean): List<Dp> {
    val unit = if (compact) 6.6f else 7.0f
    return (0 until columns).map { column ->
        val widest = (listOf(table.header.getOrElse(column) { "" }) +
            table.rows.map { it.getOrElse(column) { "" } })
            .maxOfOrNull { visualLength(it) }
            ?: 1
        (widest.coerceIn(7, 34) * unit).dp
    }
}

/** 估算单元格宽度：中日韩字符按 2 个西文字符宽计。 */
private fun visualLength(text: String): Int = text.sumOf { if (it.isCjk()) 2 else 1 }

private fun copyToClipboard(context: Context, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    manager.setPrimaryClip(ClipData.newPlainText("assistant", text))
}

private fun resolveImage(path: String, assetsDir: File?): File? {
    var candidate = path.trim().substringBefore(' ').trim('<', '>')
    if (candidate.startsWith("http://") || candidate.startsWith("https://")) return null
    candidate = runCatching { URLDecoder.decode(candidate, "UTF-8") }.getOrDefault(candidate)
    candidate = candidate.removePrefix("./")
    val files = buildList {
        if (assetsDir != null) {
            add(File(assetsDir, candidate))
            assetsDir.parentFile?.let { add(File(it, candidate)) }
        }
        add(File(candidate))
    }
    return files.firstOrNull { it.isFile }
}

private fun decodeSampled(file: File, maxSize: Int = 1600): ImageBitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxSize || bounds.outHeight / sample > maxSize) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(file.absolutePath, options)?.asImageBitmap()
    } catch (e: Throwable) {
        null
    }
}

/** 代码面板的固定配色：不论宿主主题，都是深色终端风。 */
private data class CodeTheme(
    val panel: Color,
    val border: Color,
    val divider: Color,
    val label: Color,
    val action: Color,
    val palette: CodePalette
)

/**
 * 终端面板固定走深色，只按页面亮度微调底色：
 *  - 浅色页面 → 近黑（对比最强，像贴在纸上的一段终端）
 *  - 深色页面 → 比 surface 再深一档 + 亮边框，否则会和背景糊在一起
 * 语法色用同一套亮色，两种主题下的可读性一致。
 */
@Composable
private fun rememberCodeTheme(): CodeTheme {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return remember(dark) {
        if (dark) {
            CodeTheme(
                panel = Color(0xFF0B0D11),
                border = Color(0xFF2A2F38),
                divider = Color(0xFF232830),
                label = Color(0xFF7E8796),
                action = Color(0xFFADB5C3),
                palette = CodePalette(
                    plain = Color(0xFFDDE1E8),
                    keyword = Color(0xFFCBA6F7),
                    string = Color(0xFFA6E3A1),
                    number = Color(0xFFFAB387),
                    comment = Color(0xFF7E8696),
                    call = Color(0xFF89B4FA)
                )
            )
        } else {
            CodeTheme(
                panel = Color(0xFF14161B),
                border = Color(0xFF2C313A),
                divider = Color(0xFF262B33),
                label = Color(0xFF7F8896),
                action = Color(0xFFA8B0BE),
                palette = CodePalette(
                    plain = Color(0xFFD8DCE3),
                    keyword = Color(0xFFC792EA),
                    string = Color(0xFFA5D6A7),
                    number = Color(0xFFFFB86C),
                    comment = Color(0xFF818B9A),
                    call = Color(0xFF82AAFF)
                )
            )
        }
    }
}

private val URL_STOP_CHARS = charArrayOf(
    '<', '>', '"', '\'', '，', '。', '；', '：', '！', '？',
    '（', '）', '【', '】', '《', '》', '、'
)
