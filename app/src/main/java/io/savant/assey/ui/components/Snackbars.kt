package io.savant.assey.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 全局 Snackbar 外观：悬浮圆角浮层。
 *
 * 系统默认的 Snackbar 是通栏矩形贴底，看起来像调试输出；这里收成圆角、
 * 左右留 16dp 的悬浮卡片，配色走 inverseSurface（浅色下是深墨、深色下是亮纸），
 * 动作按钮用主色点亮。四个页面共用这一份，提示语言全局统一。
 */
@Composable
fun AsseySnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier
) {
    SnackbarHost(hostState, modifier) { data ->
        Snackbar(
            data,
            shape = RoundedCornerShape(16.dp),
            containerColor = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            actionColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
    }
}
