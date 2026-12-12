package io.savant.assey.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 胶囊开关里的一段：文字必填，图标可选（不传就是纯文字的一段）。 */
@Immutable
data class PillSwitchOption(
    val label: String,
    @DrawableRes val iconRes: Int? = null
)

/**
 * 胶囊式互斥开关：一整条圆角药丸里并排放几段，点哪段就是哪段。
 *
 * 用在任务页切换「原文 / 译文」——比 Tab 更轻，不需要下划线占地方，
 * 也不会像 TabRow 那样撑满整行宽度。
 *
 * 段数不做限制（两段是常见形态），[selectedIndex] 越界时按最后一段处理，
 * 这样调用方即使状态里带了个脏值也不会画出「全都没选中」的怪样子。
 */
@Composable
fun PillSwitch(
    options: List<PillSwitchOption>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (options.isEmpty()) return
    val selected = selectedIndex.coerceIn(options.indices)

    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEachIndexed { index, option ->
            val active = index == selected
            val container by animateColorAsState(
                targetValue = if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
                label = "pillContainer"
            )
            val content by animateColorAsState(
                targetValue = if (active) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                label = "pillContent"
            )

            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(container)
                    .clickable { onSelect(index) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                option.iconRes?.let { iconRes ->
                    // 文字已经说清是哪一段，图标只做视觉提示，不进无障碍朗读
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        tint = content,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    text = option.label,
                    color = content,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1
                )
            }
        }
    }
}
