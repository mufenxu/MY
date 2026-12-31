package cn.pxyb.mycontrol.ui.components.input

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton

@Composable
internal fun AppNumberStepper(
    label: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
    enabled: Boolean = true,
    unit: String = "",
    compact: Boolean = false,
) {
    val canDecrease = enabled && value > range.first
    val canIncrease = enabled && value < range.last
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = if (compact) Modifier else Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (compact) Arrangement.spacedBy(8.dp) else Arrangement.SpaceEvenly,
    ) {
        AppHeaderIconButton(
            Icons.Outlined.Remove, "减少$label", { onChange(value - 1) },
            enabled = canDecrease,
            iconTint = colors.onSurface.copy(alpha = if (canDecrease) 1f else 0.35f),
            containerColor = colors.surfaceContainerHigh,
        )
        Text(
            "$value$unit", modifier = Modifier.widthIn(min = 24.dp), textAlign = TextAlign.Center,
            style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
            fontWeight = if (compact) FontWeight.Medium else FontWeight.Bold,
        )
        AppHeaderIconButton(
            Icons.Outlined.Add, "增加$label", { onChange(value + 1) },
            enabled = canIncrease,
            iconTint = colors.onSurface.copy(alpha = if (canIncrease) 1f else 0.35f),
            containerColor = colors.surfaceContainerHigh,
        )
    }
}
