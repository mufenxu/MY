package cn.pxyb.mycontrol.ui.components.input

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.input.KeyboardType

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
