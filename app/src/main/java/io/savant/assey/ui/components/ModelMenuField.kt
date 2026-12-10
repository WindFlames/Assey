package io.savant.assey.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import io.savant.assey.R

/**
 * 带候选菜单的模型名字段，渲染成一行：左边标签、右边当前值和箭头。
 *
 * 和 [OptionMenuField] 的区别只有一点：那个是只读单选，这里允许敲自己的值。
 * 模型名没法穷举——各家不断出新版本，还有自建别名、微调模型——所以菜单末尾留一项
 * 「自定义…」，点了弹输入框；没有候选（比如选了「自定义」服务商）时，点整行直接进输入框。
 *
 * 排版不用 `OutlinedTextField`：浮动标签会让每个字段占两行，一屏七八个字段就散了。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelMenuField(
    label: String,
    value: String,
    options: List<String>,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    placeholder: String? = null,
    supporting: String? = null,
    flat: Boolean = false
) {
    var expanded by remember { mutableStateOf(false) }
    var customOpen by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }

    val hasOptions = options.isNotEmpty()
    val placeholderContent: (@Composable () -> Unit)? =
        if (placeholder.isNullOrBlank()) null else { { Text(placeholder) } }
    val openCustom = {
        draft = value
        customOpen = true
    }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { open ->
            if (enabled) {
                // 没有候选就没菜单可弹，直接进自定义输入，别让用户点出一个空菜单
                if (hasOptions) expanded = open else openCustom()
            }
        },
        modifier = modifier.fillMaxWidth()
    ) {
        MenuFieldRow(
            label = label,
            value = value,
            placeholder = placeholder,
            supporting = supporting,
            enabled = enabled,
            expanded = expanded,
            flat = flat,
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled)
        )

        if (hasOptions) {
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                option,
                                fontSize = 14.sp,
                                color = if (option == value) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface
                            )
                        },
                        onClick = {
                            expanded = false
                            onValueChange(option)
                        }
                    )
                }

                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_custom), fontSize = 14.sp) },
                    leadingIcon = {
                        Icon(Icons.Filled.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    },
                    onClick = {
                        expanded = false
                        openCustom()
                    }
                )
            }
        }
    }

    if (customOpen) {
        AlertDialog(
            onDismissRequest = { customOpen = false },
            title = { Text(stringResource(R.string.custom_field_title, label)) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    placeholder = placeholderContent
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onValueChange(draft.trim())
                        customOpen = false
                    },
                    enabled = draft.isNotBlank()
                ) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { customOpen = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}
