package io.savant.assey.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.savant.assey.R

/**
 * Token 专用输入框。
 *
 * 三件事分开做，互不越界：
 *  - 输入：原样交给 [onValueChange]，不擅自 trim、不猜前缀、不补全；
 *  - 判断：颜色与文字全部来自 [hint]（本地能看出的明显错误 / 最近一次联网检测的结论）；
 *  - 动作：右侧两个图标按钮——显隐、检测。
 *
 * 结论只出现在 `supportingText`，不再另开结果卡片，视线不需要在页面上来回跳。
 */
@Composable
internal fun TokenField(
    value: String,
    visible: Boolean,
    hint: FieldHint,
    testing: Boolean,
    enabled: Boolean,
    canTest: Boolean,
    onValueChange: (String) -> Unit,
    onToggleVisibility: () -> Unit,
    onTest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val toneColor = hint.tone.color()

    // 加密输入框的新写法（OutlinedSecureTextField + TextFieldState）要求状态由
    // rememberTextFieldState 持有，与「状态全在 ViewModel」冲突；这里仍然用值驱动，
    // 宁可背一个弃用告警，也不让 Token 出现第二个真相源。
    @Suppress("DEPRECATION")
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        enabled = enabled,
        isError = hint.isError,
        label = { Text("Token") },
        placeholder = { Text(stringResource(R.string.token_placeholder)) },
        visualTransformation = if (visible) VisualTransformation.None
        else PasswordVisualTransformation(),
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onToggleVisibility, enabled = enabled) {
                    Icon(
                        imageVector = if (visible) Icons.Default.VisibilityOff
                        else Icons.Default.Visibility,
                        contentDescription = if (visible) stringResource(R.string.cd_hide_token) else stringResource(R.string.cd_show_token)
                    )
                }
                IconButton(onClick = onTest, enabled = canTest && !testing) {
                    if (testing) {
                        CircularProgressIndicator(
                            Modifier.size(18.dp),
                            //strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.FactCheck,
                            contentDescription = stringResource(R.string.cd_test_token),
                            tint = toneColor
                        )
                    }
                }
            }
        },
        supportingText = { Text(hint.text, color = toneColor) },
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
private fun FieldTone.color(): Color = when (this) {
    FieldTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
    FieldTone.POSITIVE -> MaterialTheme.colorScheme.primary
    FieldTone.NEGATIVE -> MaterialTheme.colorScheme.error
}

@Preview(showBackground = true)
@Composable
private fun TokenFieldPreview() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TokenField(
            value = "",
            visible = false,
            hint = FieldHint(FieldTone.NEUTRAL, "未填写：只能用免 Token 的轻量解析"),
            testing = false,
            enabled = true,
            canTest = true,
            onValueChange = {},
            onToggleVisibility = {},
            onTest = {}
        )
        TokenField(
            value = "Bearer eyJhbGciOi",
            visible = true,
            hint = FieldHint(FieldTone.NEGATIVE, "只填 Token 本身，不要带「Bearer 」前缀"),
            testing = false,
            enabled = true,
            canTest = true,
            onValueChange = {},
            onToggleVisibility = {},
            onTest = {}
        )
        TokenField(
            value = "eyJhbGciOiJIUzI1NiJ9.payload.sig",
            visible = false,
            hint = FieldHint(FieldTone.POSITIVE, "Token 有效，可以使用精准解析"),
            testing = false,
            enabled = true,
            canTest = true,
            onValueChange = {},
            onToggleVisibility = {},
            onTest = {}
        )
        TokenField(
            value = "eyJhbGciOiJIUzI1NiJ9.payload.sig",
            visible = false,
            hint = FieldHint(FieldTone.NEUTRAL, "正在检测 Token…"),
            testing = true,
            enabled = true,
            canTest = false,
            onValueChange = {},
            onToggleVisibility = {},
            onTest = {}
        )
    }
}
