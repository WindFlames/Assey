package io.savant.assey.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp

/**
 * 带候选菜单的文本输入框，专给「模型名」这种既想选也想敲的字段用。
 *
 * 与 [OptionMenuField] 的区别只有一点：那个是只读的单选，这里是可编辑的。
 * 模型名没法穷举——各家不断出新版本，还有自建别名、微调模型——把输入框锁成菜单
 * 会逼着用户去改代码，所以候选只当提示，文本框始终可敲。
 *
 * 没有候选（比如选了「自定义」服务商）时，菜单不会弹，行为退化成普通输入框。
 */
@Composable
fun ModelMenuField(
    label: String,
    value: String,
    options: List<String>,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    placeholder: String? = null,
    supporting: String? = null
) {
    var expanded by remember { mutableStateOf(false) }
    val hasOptions = options.isNotEmpty()

    val placeholderContent: (@Composable () -> Unit)? =
        if (placeholder.isNullOrBlank()) null else { { Text(placeholder) } }
    val supportingContent: (@Composable () -> Unit)? =
        if (supporting.isNullOrBlank()) null else { { Text(supporting) } }
    val trailing: (@Composable () -> Unit)? =
        if (!hasOptions) null else { { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) } }

    ExposedDropdownMenuBox(
        expanded = expanded && hasOptions,
        onExpandedChange = { if (enabled && hasOptions) expanded = it },
        modifier = modifier.fillMaxWidth()
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            placeholder = placeholderContent,
            singleLine = true,
            enabled = enabled,
            trailingIcon = trailing,
            supportingText = supportingContent,
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable, enabled)
        )

        ExposedDropdownMenu(
            expanded = expanded && hasOptions,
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
        }
    }
}
