package cn.pxyb.mycontrol.ui.components.input

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton

internal fun String.verificationCodeDigits(length: Int = 6): String = filter(Char::isDigit).take(length)

@Composable
internal fun AppVerificationCodeField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    length: Int = 6,
    placeholder: String? = null,
    enabled: Boolean = true,
    clearable: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    testTag: String? = null,
) {
    AppTextField(
        value = value,
        onValueChange = { onValueChange(it.verificationCodeDigits(length)) },
        label = label,
        placeholder = placeholder,
        enabled = enabled,
        clearable = clearable,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        testTag = testTag,
    )
}

@Composable
internal fun AppSmsCodeButton(
    cooldownSeconds: Long,
    sending: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    resend: Boolean = false,
) {
    val text = when {
        cooldownSeconds > 0 -> "${cooldownSeconds} 秒后可重发"
        resend -> "重新发送验证码"
        else -> "发送验证码"
    }
    val available = enabled && cooldownSeconds <= 0
    if (resend) {
        AppSecondaryButton(text, onClick, modifier, enabled = available, loading = sending, height = 40.dp, compact = true)
    } else {
        AppButton(text, onClick, modifier, enabled = available, loading = sending)
    }
}
