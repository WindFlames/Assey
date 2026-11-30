package io.savant.assey.ui.components

import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.sp

/**
 * 单选枚举的下拉菜单。
 *
 * 选项少但文案长（每条都带一句说明）时，铺开成单选框或芯片会占掉半屏；
 * 收进菜单后每行照样能放说明，页面高度也稳定。当前值直接显示在输入框里，
 * 不用再去找「哪一个是选中的」。
 *
 * 菜单开合属于瞬时视图状态（和滚动位置同类），留在组合函数里；
 * 选中的值仍然只通过 [onSelect] 往外发，由调用方的 UiState 持有。
 */
@Composable
fun <T> OptionMenuField(
    label: String,
    selected: T,
    options: List<T>,
    optionLabel: (T) -> String,
    optionDescription: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    supporting: String? = null
) {
    var expanded by remember { mutableStateOf(false) }

    val supportingContent: (@Composable () -> Unit)? =
        if (supporting.isNullOrBlank()) null else { { Text(supporting) } }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (enabled) expanded = it },
        modifier = modifier.fillMaxWidth()
    ) {
        OutlinedTextField(
            value = optionLabel(selected),
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            supportingText = supportingContent,
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled)
        )

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                optionLabel(option),
                                fontSize = 14.sp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                optionDescription(option),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    onClick = {
                        expanded = false
                        if (!isSelected) onSelect(option)
                    },
                )
            }
        }
    }
}

private enum class Sample(val title: String, val hint: String) {
    AUTO("自动", "有 Token 走精准，否则轻量"),
    LITE("轻量", "免 Token，无图片")
}

@Preview(showBackground = true)
@Composable
private fun OptionMenuFieldPreview() {
    OptionMenuField(
        label = "解析后端",
        selected = Sample.AUTO,
        options = Sample.entries,
        optionLabel = { it.title },
        optionDescription = { it.hint },
        onSelect = {},
        supporting = "当前选择会用于新建任务"
    )
}
