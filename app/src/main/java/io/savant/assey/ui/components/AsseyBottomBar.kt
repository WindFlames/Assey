package io.savant.assey.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.savant.assey.R

/**
 * 底部栏上的一级目的地。
 *
 * 只用 filled 一套图标：选中态靠指示器底色和着色区分，既省掉 filled/outlined 同名 import 的冲突，
 * 也让底栏只有一种图形语言。
 */
enum class BottomTab(@StringRes val labelRes: Int, val icon: ImageVector) {
    Home(R.string.tab_home, Icons.Filled.Home),
    Chat(R.string.tab_chat, Icons.AutoMirrored.Filled.Chat),
    Settings(R.string.tab_settings, Icons.Filled.Settings),
}

/**
 * 全局底栏：悬浮透明胶囊（iOS 26 风格）。
 *
 * 首页 / 对话 / 设置三个一级页共用同一条，任务详情页是二级页、不带底栏。
 * [onImport] 只该在首页给：导入面板、待上传列表、任务记录都属于首页。
 *
 * 形态：左右 16dp、底部 10dp 离屏的圆角胶囊，半透明 surfaceContainer 打底加轻投影，
 * 不再铺满整条——胶囊外露出的就是页面内容区，读起来是「浮在页面上」而不是「贴在底边」。
 * 导入钮排进胶囊行尾，非首页用等宽空位补齐，三个页面的栏目排布保持一致。
 */
@Composable
fun AsseyBottomBar(
    current: BottomTab,
    onSelect: (BottomTab) -> Unit,
    onImport: (() -> Unit)? = null
) {
    // 半透明玻璃感：透出 Scaffold 背景色。真「背景模糊」要 RenderEffect 方案，暂不引依赖
    val pillColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.82f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .shadow(elevation = 8.dp, shape = RoundedCornerShape(percent = 50))
                .clip(RoundedCornerShape(percent = 50))
                .background(pillColor)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BottomTab.entries.forEach { tab ->
                BottomBarItem(
                    tab = tab,
                    selected = tab == current,
                    // 已经在这一页就不重复导航，免得把栈里的状态又刷一遍
                    onClick = { if (tab != current) onSelect(tab) },
                    modifier = Modifier.weight(1f)
                )
            }

            if (onImport == null) {
                // 导入钮 40dp + 8dp 间距；两页共用这一份行布局，tab 不会左右跳
                Spacer(Modifier.width(48.dp))
            } else {
                SmallFloatingActionButton(
                    onClick = onImport,
                    modifier = Modifier.padding(start = 8.dp),
                    shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.import_title))
                }
            }
        }
    }
}

/**
 * 底栏里的一个栏目：图标在上、文字在下，选中时图标套一层指示器底。
 *
 * 用 selectable 而不是 IconButton，读屏会把它报成「标签页、已选中」。
 */
@Composable
private fun BottomBarItem(
    tab: BottomTab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val contentColor = if (selected) MaterialTheme.colorScheme.onSurface
    else MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(
                    if (selected) MaterialTheme.colorScheme.secondaryContainer
                    else Color.Transparent
                )
                .padding(horizontal = 14.dp, vertical = 2.dp)
        ) {
            // 文字已经把栏目名字念出来了，图标不再重复播报
            Icon(
                imageVector = tab.icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else contentColor
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(tab.labelRes),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else null,
            color = contentColor,
            maxLines = 1
        )
    }
}
