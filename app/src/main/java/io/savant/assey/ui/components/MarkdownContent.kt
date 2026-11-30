package io.savant.assey.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hrm.latex.renderer.model.LatexConfig
import com.hrm.latex.renderer.model.LatexTheme
import com.hrm.markdown.parser.MarkdownParserConfig
import com.hrm.markdown.renderer.Markdown
import com.hrm.markdown.renderer.MarkdownComponents
import com.hrm.markdown.renderer.MarkdownDefaults
import com.hrm.markdown.renderer.MarkdownImageRenderer
import com.hrm.markdown.renderer.MarkdownLayout
import com.hrm.markdown.renderer.MarkdownTypography
import com.hrm.markdown.runtime.MarkdownDirectivePlugin
import com.hrm.markdown.runtime.MarkdownInputTransformer
import com.hrm.markdown.runtime.MarkdownTransformResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLDecoder

/**
 * Markdown 渲染统一出口，底层是 huarangmeng 的 KMP Markdown 引擎
 * （CommonMark 0.31.2 全量 + GFM + 代码高亮 + LaTeX + 流式增量）。
 *
 * 两种用法，区别只在排版：
 *  - [MarkdownDocument]：整页阅读解析结果，字号大，自己管滚动。
 *  - [MarkdownBubble]：聊天气泡里的一段，字号收紧、不自己滚动，
 *    由外层 LazyColumn 负责滚动，并打开流式增量解析。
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
//object VideoDirectivePlugin : MarkdownDirectivePlugin {
//    override val id: String = "video"
//
//    override val inputTransformers = listOf(VideoSyntaxTransformer())
//
//    override val blockDirectiveRenderers = mapOf(
//        "video" to { scope ->
//            VideoPlayer(
//                url = scope.directive.args.getValue("url"),
//                poster = scope.directive.args["poster"],
//                title = scope.directive.args["title"],
//            )
//        }
//    )
//}
//
//class VideoSyntaxTransformer : MarkdownInputTransformer {
//    override val id: String = "video-syntax"
//
//    override fun transform(input: String): MarkdownTransformResult {
//        val normalized = input.replace(
//            Regex("""!VIDEO\[(.*?)\]\((.*?)\)\{poster=(.*?)\}""")
//        ) { match ->
//            val title = match.groupValues[1]
//            val url = match.groupValues[2]
//            val poster = match.groupValues[3]
//            """{% video title="$title" url="$url" poster="$poster" %}"""
//        }
//        return MarkdownTransformResult(markdown = normalized)
//    }
//}
@Composable
private fun MarkdownContent(
    markdown: String,
    assetsDir: File?,
    compact: Boolean,
    streaming: Boolean,
    modifier: Modifier
) {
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
        //directivePlugins = listOf(VideoDirectivePlugin)
    )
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
