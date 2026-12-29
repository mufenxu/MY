package cn.pxyb.mycontrol.ui.feature.auth

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.filter.AppSegmentedControl

@Composable
internal fun SecondFactorSelector(selected: SecondFactorMode, onSelect: (SecondFactorMode) -> Unit) {
    AppSegmentedControl(
        options = SecondFactorMode.entries,
        selected = selected,
        onSelect = onSelect,
        label = { if (it == SecondFactorMode.Totp) "动态验证码" else "恢复码" },
    )
}

@Composable
internal fun PrimaryLoginButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean,
    loading: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector? = Icons.Outlined.Lock,
) {
    AppButton(
        text = text,
        icon = icon,
        onClick = onClick,
        enabled = enabled,
        loading = loading,
        height = 50.dp,
        modifier = modifier.fillMaxWidth(),
    )
}
