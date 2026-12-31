package cn.pxyb.mycontrol.ui.components.picker

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.input.AppPickerField
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import java.time.LocalDate

@Composable
internal fun AppDateField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    valueLabel: String = value,
    pickerTitle: String = label,
    today: LocalDate = LocalDate.now(),
    daysCount: Int = 30,
    pastDaysCount: Int = 2,
    placeholder: String = "请选择",
    enabled: Boolean = true,
    editable: Boolean = false,
    errorMessage: String? = null,
    compact: Boolean = false,
) {
    var expanded by remember { mutableStateOf(false) }
    if (editable) {
        AppTextField(
            value = value,
            onValueChange = onValueChange,
            label = label,
            placeholder = placeholder,
            modifier = modifier,
            enabled = enabled,
            clearable = false,
            errorMessage = errorMessage,
            trailingIcon = {
                AppHeaderIconButton(Icons.Outlined.CalendarMonth, "选择日期", onClick = { expanded = true }, enabled = enabled)
            },
        )
    } else {
        AppPickerField(
            label = label,
            value = valueLabel,
            onClick = { expanded = true },
            modifier = modifier,
            icon = Icons.Outlined.CalendarMonth,
            placeholder = placeholder,
            enabled = enabled,
            expanded = expanded,
            compact = compact,
        )
    }
    if (expanded) {
        AppDatePickerModal(
            title = pickerTitle,
            currentDate = value,
            onDismiss = { expanded = false },
            onConfirm = onValueChange,
            today = today,
            daysCount = daysCount,
            pastDaysCount = pastDaysCount,
        )
    }
}

@Composable
internal fun AppTimeField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    pickerTitle: String = label,
    initialTime: String = value,
    minTime: String = "00:00",
    maxTime: String = "23:59",
    minuteStep: Int = 1,
    icon: ImageVector? = Icons.Outlined.AccessTime,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    AppPickerField(
        label = label,
        value = value,
        onClick = { expanded = true },
        modifier = modifier,
        icon = icon,
        enabled = enabled,
        expanded = expanded,
    )
    if (expanded) {
        AppTimePickerModal(
            title = pickerTitle,
            currentTime = initialTime,
            onDismiss = { expanded = false },
            onConfirm = onValueChange,
            minTime = minTime,
            maxTime = maxTime,
            minuteStep = minuteStep,
        )
    }
}

@Composable
internal fun AppTimeSettingRow(
    title: String,
    hour: Int,
    enabled: Boolean,
    pickerTitle: String = title,
    onHourChange: (Int) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val time = "%02d:00".format(hour)
    AppActionRow(title, subtitle = time, icon = Icons.Outlined.AccessTime, enabled = enabled, onClick = { expanded = true })
    if (expanded) AppTimePickerModal(
        title = pickerTitle,
        currentTime = time,
        minuteStep = 60,
        onDismiss = { expanded = false },
        onConfirm = { onHourChange(it.substringBefore(':').toInt()) },
    )
}
