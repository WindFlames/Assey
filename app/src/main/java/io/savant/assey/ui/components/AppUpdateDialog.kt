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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.savant.assey.R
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
        title = { Text(stringResource(R.string.update_title, update.version)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.update_message, currentVersion, update.version),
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
        confirmButton = { TextButton(onClick = onOpen) { Text(stringResource(R.string.action_download)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_later)) } }
    )
}

@Preview
@Composable
private fun AppUpdateDialogPreview() {

    AppUpdateDialog(AppUpdate("v2.0.1", "dfasasasasasasasasasasasasasasasasasasasasasasasasasasasasasasasasasasasasasasasasasas", ""),
        "v2.0.0", {} ,{})
}