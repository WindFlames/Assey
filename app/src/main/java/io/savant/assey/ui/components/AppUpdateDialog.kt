package io.savant.assey.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.savant.assey.data.update.AppUpdate

/**
 * 发现新版本时的提示框。
 *
 * 纯展示：显示当前版本与 release 摘要，两个出口交给调用方。
 * 每个版本只弹一次的限制在 [io.savant.assey.data.update.UpdateChecker] 里，
 * 这里不掺和「弹过没有」的状态。
 */
@Composable
fun AppUpdateDialog(
    update: AppUpdate,
    currentVersion: String,
    onOpen: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.NewReleases, contentDescription = null) },
        title = { Text("有新版本 ${update.version}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "当前版本 $currentVersion，GitHub 上已经发布了 ${update.version}。",
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
                if (update.notes.isNotBlank()) {
                    Text(
                        update.notes,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onOpen) { Text("去下载") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("以后再说") } }
    )
}
