package cn.pxyb.mycontrol.ui.feature.account

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.display.AppSectionHeader
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.input.AppVerificationCodeField

@Composable
internal fun DialogError(text: String?) {
    if (!text.isNullOrBlank()) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun AccountReauthFields(
    reauthenticated: Boolean,
    enabled: Boolean,
    password: String,
    onPasswordChange: (String) -> Unit,
    totp: String?,
    onTotpChange: (String) -> Unit,
) {
    if (reauthenticated) return
    AppTextField(
        value = password,
        onValueChange = onPasswordChange,
        label = "当前密码",
        isPassword = true,
        enabled = enabled,
    )
    if (totp != null) AppVerificationCodeField(
        value = totp,
        onValueChange = onTotpChange,
        label = "6 位动态验证码",
        enabled = enabled,
    )
}

@Composable
internal fun AccountSectionHeader(title: String) {
    AppSectionHeader(
        title = title,
        modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 6.dp),
    )
}

internal fun roleLabel(role: String): String = when (role) {
    "super_admin" -> "超级管理员"
    "operator" -> "运维人员"
    "viewer" -> "只读账号"
    else -> role
}
