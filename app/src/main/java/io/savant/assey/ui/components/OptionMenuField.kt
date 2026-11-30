package io.savant.assey.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 单选枚举的下拉菜单。
 *
 * 选项少但文案长（每条都带一句说明）时，铺开成单选框或芯片会占掉半屏；
 * 收进菜单后每行只留选项名，说明改成**长按弹出**，菜单因此只有单行高度，
 * 而说明文案一点没少。带说明的选项行尾有一个浅色 info 图标，提示这里可按。
 *
 * 菜单开合属于瞬时视图状态（和滚动位置同类），留在组合函数里；
 * 选中的值仍然只通过 [onSelect] 往外发，由调用方的 UiState 持有。
 */
@OptIn(ExperimentalMaterial3Api::class)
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
                // 按选项本身取 key：候选项增减时 TooltipBox 的状态不会错位到别的行上
                key(option) {
                    val isSelected = option == selected
                    val description = optionDescription(option)

                    val item: @Composable () -> Unit = {
                        DropdownMenuItem(
                            text = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        optionLabel(option),
                                        fontSize = 14.sp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (description.isNotBlank()) {
                                        // 说明藏进长按里，得留个「可按」的暗示，否则等于没写
                                        Icon(
                                            imageVector = Icons.Outlined.Info,
                                            contentDescription = "长按查看说明",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                .copy(alpha = 0.6f),
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            },
                            onClick = {
                                expanded = false
                                if (!isSelected) onSelect(option)
                            }
                        )
                    }

                    if (description.isBlank()) {
                        item()
                    } else {
                        TooltipBox(
                            positionProvider =
                                TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Above
                                ),
                            tooltip = {
                                PlainTooltip(maxWidth = 280.dp) {
                                    Text(description, fontSize = 12.sp)
                                }
                            },
                            state = rememberTooltipState()
                        ) {
                            item()
                        }
                    }
                }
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
