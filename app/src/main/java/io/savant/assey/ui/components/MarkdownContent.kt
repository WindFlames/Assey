package io.savant.assey.ui.components

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import com.hrm.latex.renderer.model.LatexConfig
import com.hrm.latex.renderer.model.LatexTheme
import com.hrm.markdown.parser.MarkdownParserConfig
import com.hrm.markdown.renderer.Markdown
import com.hrm.markdown.renderer.MarkdownDefaults
import com.hrm.markdown.renderer.MarkdownImageData
import com.hrm.markdown.renderer.MarkdownImageRenderer
import com.hrm.markdown.runtime.MarkdownDirectivePlugin
import com.hrm.markdown.renderer.MarkdownLayout
import com.hrm.markdown.renderer.MarkdownRenderKeys
import com.hrm.markdown.renderer.MarkdownTypography
import com.hrm.markdown.runtime.MarkdownPluginRegistrar
import java.io.File
import java.net.URLDecoder
import io.savant.assey.R
import androidx.core.net.toUri

/**
 * Markdown 渲染统一出口，底层是 huarangmeng 的 KMP Markdown 引擎
 * （CommonMark 0.31.2 全量 + GFM + 代码高亮 + LaTeX + 流式增量）。
 *
 * 两种用法，区别只在排版：
 *  - [MarkdownDocument]：整页阅读解析结果，字号大，自己管滚动。
 *  - [MarkdownBubble]：聊天气泡里的一段，字号收紧、不自己滚动，
 *    由外层 LazyColumn 负责滚动，并打开流式增量解析。
 *
 * 图片交给 Coil（引擎自带的默认实现也是 Coil，但它把 Markdown 里的原始路径
 * 直接丢给 AsyncImage）。MinerU 产出的是 `images/0.jpg` 这种**相对路径**，
 * 相对的是 full.md 所在目录，Coil 拿到相对路径只会去找进程工作目录，于是
 * 一律加载失败。这里在交给 Coil 之前先按 [assetsDir] 解析成绝对文件。
 *
 * 1.8 起引擎取消了 `MarkdownComponents.image` 插槽，改成「渲染能力注册表」：
 * 注册一个 [MarkdownDirectivePlugin]，在 `registerReplacements` 里把
 * [MarkdownRenderKeys.Image] 换成自己的实现。
 *
 * 配色直接映射 Material3 色板，深浅色跟随 App 主题，不再单独维护一套颜色。
 */
@Composable
fun MarkdownDocument(
    markdown: String,
    assetsDir: File?,
    modifier: Modifier = Modifier
) {
    MarkdownContent(
        markdown = markdown,
        assetsDir = assetsDir,
        compact = false,
        streaming = false,
        modifier = modifier
    )
}

@Composable
fun MarkdownBubble(
    markdown: String,
    modifier: Modifier = Modifier,
    streaming: Boolean = false
) {
    MarkdownContent(
        markdown = markdown,
        assetsDir = null,
        compact = true,
        streaming = streaming,
        modifier = modifier
    )
}

@Composable
private fun MarkdownContent(
    markdown: String,
    assetsDir: File?,
    compact: Boolean,
    streaming: Boolean,
    modifier: Modifier
) {
    // 插件实例必须稳定：每帧新建会让引擎重建解析会话，流式输出直接卡死
    val plugins = remember(assetsDir) { listOf(MarkdownImagePlugin(assetsDir)) }
    Markdown(
        markdown = markdown,
        modifier = modifier,
        colors = MarkdownDefaults.material3Colors(MaterialTheme.colorScheme),
        typography = if (compact) bubbleTypography() else documentTypography(),
        layout = layout(compact),
        // 气泡高度由外层 LazyColumn 决定，内部再套滚动容器会量到无限高度
        enableScroll = !compact,
        enableSelection = true,
        isStreaming = streaming,
        parserConfig = if (streaming) MarkdownParserConfig.LlmStreaming else MarkdownParserConfig.Default,
        latexConfig = LatexConfig(
            fontSize = 24.sp,
            theme = LatexTheme.material3(),
            accessibilityEnabled = true,
            onHyperlinkClick = { url -> /* host navigation */ },
        ),
        directivePlugins = plugins
    )
}

/**
 * 把「图片怎么加载」注册进引擎。
 *
 * 引擎只在这一处调用我们的渲染器：传入图片信息与它量好的 [Modifier]，
 * 我们负责把 URL 解析成 Coil 能吃的模型并画出来。
 */
private class MarkdownImagePlugin(private val assetsDir: File?) : MarkdownDirectivePlugin {

    override val id: String = "assey.image"

    override fun registerReplacements(registrar: MarkdownPluginRegistrar) {
        val renderer: MarkdownImageRenderer = { data, modifier ->
            MarkdownImage(data, modifier, assetsDir)
        }
        registrar.replace(MarkdownRenderKeys.Image, renderer)
    }
}

/**
 * 图片占位与解码都交给 Coil；这里只负责把 Markdown 里的引用翻译成 Coil 认识的模型。
 *
 * 加载中显示一个小转圈，失败显示替代文本 —— 图片挂掉时至少能看出「这里本该有张图」，
 * 而不是版面莫名少一块。
 */
@Composable
private fun MarkdownImage(data: MarkdownImageData, modifier: Modifier, assetsDir: File?) {
    val model = remember(data.url, assetsDir) { imageModel(data.url, assetsDir) }
    if (model == null) {
        ImagePlaceholder(data.altText.ifBlank { data.title.orEmpty() }, stringResource(R.string.image_invalid_path))
        return
    }
    SubcomposeAsyncImage(
        model = model,
        contentDescription = data.altText.ifBlank { data.title.orEmpty() },
        modifier = modifier.fillMaxWidth(),
        contentScale = ContentScale.FillWidth,
        loading = {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        },
        error = {
            ImagePlaceholder(data.altText.ifBlank { data.title.orEmpty() }, stringResource(R.string.image_load_failed))
        }
    )
}

@Composable
private fun ImagePlaceholder(caption: String, reason: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            caption.ifBlank { stringResource(R.string.image_caption) },
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            reason,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.outline
        )
    }
}

/**
 * Markdown 里的图片引用 → Coil 能直接吃的模型。
 *
 * 优先级：`data:` / `http(s):` 原样给字符串；`content:` / `file:` 归一化成 Uri；
 * 其余按相对路径处理，基准是 Markdown 文件所在目录（即 [assetsDir]），并做一次
 * URL 解码（MinerU 会把中文文件名编码成 `%E8%AE%BA...`）。
 */
private fun imageModel(raw: String, assetsDir: File?): Any? {
    val cleaned = raw.trim().substringBefore(' ').trim('<', '>')
    if (cleaned.isEmpty()) return null
    return when {
        cleaned.startsWith("data:", ignoreCase = true) -> cleaned
        cleaned.startsWith("http://", ignoreCase = true) ||
            cleaned.startsWith("https://", ignoreCase = true) -> cleaned

        cleaned.startsWith("file://", ignoreCase = true) ||
            cleaned.startsWith("content://", ignoreCase = true) -> cleaned.toUri()

        // 绝对路径（少数工具会写死 /data/...）
        cleaned.startsWith("/") -> File(cleaned).takeIf { it.isFile }

        else -> {
            val decoded = runCatching { URLDecoder.decode(cleaned, "UTF-8") }
                .getOrDefault(cleaned)
                .removePrefix("./")
            val base = assetsDir ?: return null
            File(base, decoded).takeIf { it.isFile }
        }
    }
}

@Composable
private fun documentTypography(): MarkdownTypography {
    val base = MarkdownDefaults.typography()
    return base.copy(
        text = MaterialTheme.typography.bodyLarge.copy(lineHeight = 27.sp),
        h1 = base.h1.copy(fontSize = 28.sp, lineHeight = 36.sp),
        h2 = base.h2.copy(fontSize = 22.sp, lineHeight = 30.sp),
        h3 = base.h3.copy(fontSize = 19.sp, lineHeight = 26.sp),
        h4 = base.h4.copy(fontSize = 17.sp, lineHeight = 24.sp),
        h5 = base.h5.copy(fontSize = 15.sp, lineHeight = 22.sp),
        h6 = base.h6.copy(fontSize = 15.sp, lineHeight = 22.sp)
    )
}

@Composable
private fun bubbleTypography(): MarkdownTypography {
    val base = MarkdownDefaults.typography()
    return base.copy(
        text = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
        h1 = base.h1.copy(fontSize = 19.sp, lineHeight = 26.sp),
        h2 = base.h2.copy(fontSize = 17.sp, lineHeight = 24.sp),
        h3 = base.h3.copy(fontSize = 15.5.sp, lineHeight = 22.sp),
        h4 = base.h4.copy(fontSize = 14.5.sp, lineHeight = 21.sp),
        h5 = base.h5.copy(fontSize = 14.sp, lineHeight = 21.sp),
        h6 = base.h6.copy(fontSize = 14.sp, lineHeight = 21.sp)
    )
}

@Composable
private fun layout(compact: Boolean): MarkdownLayout {
    val spacing: Dp = if (compact) 8.dp else 14.dp
    return MarkdownDefaults.layout().copy(
        blockSpacing = spacing,
        listIndent = if (compact) 18.dp else 24.dp,
        tableCellPadding = if (compact) 6.dp else 8.dp,
        blockPadding = if (compact) 10.dp else 12.dp,
        blockCornerRadius = 8.dp
    )
}
