package io.savant.assey.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
 * 全局底栏。
 *
 * 首页 / 对话 / 设置三个一级页共用同一条，任务详情页是二级页、不带底栏。
 * [onImport] 只该在首页给：导入面板、待上传列表、任务记录都属于首页；
 * 传 null 时右侧留出与 FAB 等宽的空位，切页时三个栏目不会左右跳。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AsseyBottomBar(
    current: BottomTab,
    onSelect: (BottomTab) -> Unit,
    onImport: (() -> Unit)? = null
) {
    // 先落到有 @Composable 类型的变量上，否则 let 里那个 lambda 只是普通函数类型，调不了 FAB
    val fab: (@Composable () -> Unit)? = onImport?.let { import ->
        { FloatingActionButton(onClick = import) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.import_title)) } }
    }

    BottomAppBar(
        actions = {
            BottomTab.entries.forEach { tab ->
                BottomBarItem(
                    tab = tab,
                    selected = tab == current,
                    // 已经在这一页就不重复导航，免得把栈里的状态又刷一遍
                    onClick = { if (tab != current) onSelect(tab) }
                )
            }

            if (onImport == null) {
                // BottomAppBar 给 FAB 留的位置是 56dp + 16dp 边距，这里照着占住
                Spacer(Modifier.width(72.dp))
            }
        },
        floatingActionButton = fab
    )
}

/**
 * 底栏里的一个栏目：图标在上、文字在下，选中时图标套一层指示器底。
 *
 * 和 M3 `NavigationBarItem` 一个思路，但 `BottomAppBar` 的 actions 只给 Row，
 * 所以这里自己拼；用 selectable 而不是 IconButton，读屏会把它报成「标签页、已选中」。
 */
@Composable
private fun RowScope.BottomBarItem(
    tab: BottomTab,
    selected: Boolean,
    onClick: () -> Unit
) {
    val contentColor = if (selected) MaterialTheme.colorScheme.onSurface
    else MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = Modifier
            .weight(1f)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(vertical = 8.dp),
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
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(tab.labelRes),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else null,
            color = contentColor,
            maxLines = 1
        )
    }
}
