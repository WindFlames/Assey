package io.savant.assey.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.savant.assey.R

/**
 * 单选枚举的下拉菜单，渲染成一行：左边标签、右边当前值和箭头。
 *
 * 不用 `OutlinedTextField` 的原因：它的浮动标签在未聚焦时缩在框里，有了值又浮到边框上，
 * 一屏里放七八个字段会显得又高又乱。这里保留同样的边框和行高，只把标签固定到行首，
 * 点击整行打开菜单，「一行」和「像个输入框」两头都占。
 *
 * 选项少但文案长（每条都带一句说明）时，铺开成单选框或芯片会占掉半屏；
 * 收进菜单后每行只留选项名，说明改成**长按弹出**，菜单因此只有单行高度，
 * 而说明文案一点没少。带说明的选项行尾有一个浅色 info 图标，提示这里可按。
 *
 * 菜单开合属于瞬时视图状态（和滚动位置同类），留在组合函数里；
 * 选中的值仍然只通过 [onSelect] 往外发，由调用方的 UiState 持有。
 *
 * optionLabel / optionDescription 是 @Composable lambda：调用方可以直接在里面
 * `stringResource(...)`，枚举标签跟随界面语言切换，不必先在组合期拼映射表。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> OptionMenuField(
    label: String,
    selected: T,
    options: List<T>,
    optionLabel: @Composable (T) -> String,
    optionDescription: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    supporting: String? = null,
    // flat：不画边框，渲染成设置卡片里的列表行（标签左、值右、行尾箭头）；
    // 默认 false 保持「长得像输入框」的描边样式，供独立摆放的字段使用
    flat: Boolean = false
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (enabled) expanded = it },
        modifier = modifier.fillMaxWidth()
    ) {
        MenuFieldRow(
            label = label,
            value = optionLabel(selected),
            supporting = supporting,
            enabled = enabled,
            expanded = expanded,
            flat = flat,
            // menuAnchor 自带展开语义与点击处理，整行都可点，不需要再叠 clickable
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled)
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
                                            painter = painterResource(R.drawable.ic_info),
                                            contentDescription = stringResource(R.string.cd_long_press_hint),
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

/**
 * 下拉字段的单行外观：`标签 ······ 当前值 ⌄`，外加一圈和普通输入框同样的边框。
 *
 * 两个下拉组件共用这一份，免得单选和可编辑两种字段长成两个样子。
 * [modifier] 由调用方传入 `menuAnchor`，点击语义挂在整行上。
 *
 * 边框、圆角、56dp 行高都用 `OutlinedTextFieldDefaults` 的默认值，
 * 所以和面板里的普通输入框（页码范围、Base URL）摞在一起时左右边线对齐、高度齐平；
 * 展开时边框转 primary，给一点「正在选」的反馈。
 * 层级是「标签暗、值亮」：标签只是说明，当前选择才是这一行要读的信息。
 */
@Composable
internal fun MenuFieldRow(
    label: String,
    value: String,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    supporting: String? = null,
    enabled: Boolean = true,
    flat: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val shape = OutlinedTextFieldDefaults.shape
    val labelColor = if (enabled) colors.onSurfaceVariant else colors.onSurface.copy(alpha = 0.38f)
    val valueColor = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        // 没值时把 placeholder 当值显示，颜色压淡一点，看得出是「还没选」
        value.isBlank() -> colors.onSurfaceVariant.copy(alpha = 0.7f)
        else -> colors.onSurface
    }
    val borderColor = when {
        !enabled -> colors.onSurface.copy(alpha = 0.12f)
        expanded -> colors.primary
        else -> colors.outline
    }

    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .then(
                    if (flat) Modifier
                    else Modifier.clip(shape).border(1.dp, borderColor, shape)
                )
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontSize = 14.sp,
                color = labelColor,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = value.ifBlank { placeholder.orEmpty() },
                fontSize = 15.sp,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(8.dp))
            if (flat) {
                // 卡片内的列表行用箭头表达「可点进去」，比下拉的 caret 更贴近设置页语义
                Icon(
                    painterResource(R.drawable.ic_arrow_right_s),
                    contentDescription = null,
                    tint = colors.onSurfaceVariant
                )
            } else {
                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
            }
        }

        if (!supporting.isNullOrBlank()) {
            Text(
                text = supporting,
                fontSize = 12.sp,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp)
            )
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
