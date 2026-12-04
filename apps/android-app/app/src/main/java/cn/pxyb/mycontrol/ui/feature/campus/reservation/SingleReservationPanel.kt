package cn.pxyb.mycontrol.ui.feature.campus.reservation

import cn.pxyb.mycontrol.ui.components.input.AppTextField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.CampusMyReservation
import cn.pxyb.mycontrol.data.CampusReservationRequest
import cn.pxyb.mycontrol.data.CampusReservationSpace
import cn.pxyb.mycontrol.data.CampusReservationTimeWindow
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.display.AppDetailRow
import cn.pxyb.mycontrol.ui.components.display.AppSectionHeader
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.input.AppSelectField
import cn.pxyb.mycontrol.ui.components.input.AppSelectOption
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.useTwoPaneLayout
import cn.pxyb.mycontrol.ui.components.picker.AppDatePickerModal
import cn.pxyb.mycontrol.ui.components.picker.AppTimeRangePicker
import cn.pxyb.mycontrol.util.DateTimeUtils.parseTimeMinutes
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.components.display.AppDivider
import cn.pxyb.mycontrol.ui.components.display.AppSwitchRow
import cn.pxyb.mycontrol.ui.components.input.AppPickerField
import cn.pxyb.mycontrol.ui.components.filter.AppFilterChip
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import androidx.compose.foundation.selection.selectableGroup

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SingleReservationPanel(
    spaces: List<CampusReservationSpace>,
    spacesLoading: Boolean,
    queryLoading: Boolean,
    availableSpaces: List<CampusReservationSpace>,
    availableSpacesQueryText: String?,
    availableSpacesLoading: Boolean,
    submitLoading: Boolean,
    rules: String?,
    availability: String?,
    freeWindows: List<CampusReservationTimeWindow>,
    busyWindows: List<CampusReservationTimeWindow>,
    availabilitySpaceId: Int?,
    availabilityDate: String?,
    myReservations: List<CampusMyReservation>,
    onReloadSpaces: () -> Unit,
    onQuery: (Int, String) -> Unit,
    onQuerySpacesByTime: (String, String, String, String?) -> Unit,
    onSubmit: (CampusReservationRequest, () -> Unit) -> Unit,
    onNavigateToMyReservations: () -> Unit,
    onClearFeedback: () -> Unit,
) {
    val today = remember { LocalDate.now() }
    var selectedSpaceId by rememberSaveable { mutableIntStateOf(0) }
    var dayOffset by rememberSaveable { mutableIntStateOf(1) } // 默认预约明天
    val selectedDate = remember(dayOffset) {
        today.plusDays(dayOffset.toLong()).format(DateTimeFormatter.ISO_LOCAL_DATE)
    }
    var startTime by rememberSaveable { mutableStateOf("09:00") }
    var endTime by rememberSaveable { mutableStateOf("11:00") }
    var title by rememberSaveable { mutableStateOf("个人课程研读与学习") }
    var content by rememberSaveable { mutableStateOf("用于个人课程自主研读、文献查阅及学术研讨。") }
    var mobile by rememberSaveable { mutableStateOf("") }
    var open by rememberSaveable { mutableStateOf(false) }
    var participants by rememberSaveable { mutableStateOf("") }

    var spaceDropdownOpen by remember { mutableStateOf(false) }
    var showConfirmDialog by remember { mutableStateOf(false) }
    var formValidationNotice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(spaces) {
        if (selectedSpaceId == 0 && spaces.isNotEmpty()) {
            selectedSpaceId = spaces.first().id
        }
    }

    val selectedSpace = spaces.firstOrNull { it.id == selectedSpaceId }
    val policy = selectedSpace?.bookingPolicy
    val minMinutes = policy?.minMinutes ?: 60
    val maxMinutes = policy?.maxMinutes ?: 240
    val selectedSpaceName = selectedSpace?.name ?: if (spacesLoading) "正在加载空间..." else "请选择空间"
    val isQueriedCurrent = availabilitySpaceId == selectedSpaceId && availabilityDate == selectedDate
    val currentFreeWindows = if (isQueriedCurrent) freeWindows else emptyList()
    val currentBusyWindows = if (isQueriedCurrent) busyWindows else emptyList()
    val queriedWindowText = reservationWindowText(currentFreeWindows)

    // 计算当前所选时长及合法性提示
    val startMin = parseTimeMinutes(startTime, allowEndOfDay = true)
    val endMin = parseTimeMinutes(endTime, allowEndOfDay = true)
    val durationMin = if (startMin != null && endMin != null && endMin > startMin) endMin - startMin else null
    val isDurationValid = durationMin != null && durationMin in minMinutes..maxMinutes

    // 现代统一提交确认弹窗
    if (showConfirmDialog) {
        AppConfirmDialog(
            title = "提交前确认",
            detail = "请核对研讨间预约详情，确认无误后提交。",
            confirmLabel = "确认提交",
            dismissLabel = "返回修改",
            icon = Icons.Outlined.MeetingRoom,
            busy = submitLoading,
            onDismiss = { showConfirmDialog = false },
            onConfirm = {
                showConfirmDialog = false
                val req = CampusReservationRequest(
                    areaId = selectedSpaceId,
                    date = selectedDate,
                    startTime = startTime,
                    endTime = endTime,
                    title = title.trim(),
                    content = content.trim(),
                    mobile = mobile.trim(),
                    open = open,
                    participants = if ((policy?.minPeople ?: 1) > 1) participants else "",
                )
                onSubmit(req) {}
            },
            extraContent = {
                AppInsetPanel {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AppDetailRow("预约空间", selectedSpaceName)
                        AppDetailRow("预约日期", "$selectedDate (${weekdayName(today.plusDays(dayOffset.toLong()))})")
                        AppDetailRow("预约时段", "$startTime - $endTime (${durationMin?.let { "${it / 60}小时${if (it % 60 > 0) "${it % 60}分" else ""}" } ?: ""})")
                        AppDivider(paddingStart = 0.dp, paddingEnd = 0.dp)
                        AppDetailRow("申请主题", title)
                        AppDetailRow("联系电话", mobile)
                        AppDetailRow("公开申请", if (open) "是" else "否")
                        if (content.isNotBlank()) {
                            AppDetailRow("申请用途", content)
                        }
                    }
                }
            },
        )
    }

    val isTablet = useTwoPaneLayout()

    val cardSpaceAndTime = @Composable {
        AppPanel {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppSectionHeader(
                    title = "空间与时段",
                    subtitle = "选择研讨间与目标日期，快速查看并选取空闲时段",
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "预约空间",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.weight(1f),
                        )
                        AppSecondaryButton(
                            text = "刷新空间",
                            icon = Icons.Outlined.Refresh,
                            onClick = onReloadSpaces,
                            loading = spacesLoading,
                            height = 36.dp,
                            compact = true,
                        )
                    }
                    AppSelectField(
                        label = "研讨间",
                        value = selectedSpaceId,
                        options = spaces.map { AppSelectOption(it.id, it.name) },
                        onValueChange = {
                            selectedSpaceId = it
                            onClearFeedback()
                        },
                        expanded = spaceDropdownOpen,
                        onExpandedChange = { spaceDropdownOpen = it },
                        placeholder = selectedSpaceName,
                        enabled = !spacesLoading,
                        icon = Icons.Outlined.MeetingRoom,
                    )
                }

                var singleDatePickerOpen by remember { mutableStateOf(false) }
                if (singleDatePickerOpen) {
                    AppDatePickerModal(
                        title = "选择预约日期",
                        currentDate = selectedDate,
                        today = today,
                        daysCount = (policy?.advanceDays ?: 3) + 1,
                        pastDaysCount = 0,
                        onDismiss = { singleDatePickerOpen = false },
                        onConfirm = { chosenDate ->
                            val parsed = runCatching { LocalDate.parse(chosenDate, DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()
                            if (parsed != null) {
                                val offset = java.time.temporal.ChronoUnit.DAYS.between(today, parsed).toInt()
                                dayOffset = offset
                                onClearFeedback()
                            }
                        },
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReservationQuickDateSelector(
                        today = today,
                        selectedDate = today.plusDays(dayOffset.toLong()),
                        onSelect = { date ->
                            dayOffset = java.time.temporal.ChronoUnit.DAYS.between(today, date).toInt()
                            onClearFeedback()
                        },
                    )
                    AppPickerField(
                        label = "预约日期",
                        value = "$selectedDate · ${weekdayName(today.plusDays(dayOffset.toLong()))}",
                        onClick = { singleDatePickerOpen = true },
                        icon = Icons.Outlined.CalendarMonth,
                    )
                }

                AppSecondaryButton(
                    text = if (isQueriedCurrent) "刷新当前空间空闲时段" else "查询该空间开放规则与空闲时段",
                    icon = Icons.Outlined.Search,
                    onClick = {
                        onQuery(selectedSpaceId, selectedDate)
                        onClearFeedback()
                    },
                    loading = queryLoading,
                    enabled = selectedSpaceId > 0,
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "可预约空闲时段",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    when {
                        !isQueriedCurrent -> ReservationHint("选择空间和日期后，点击下方按钮查询空间空闲与已预约时段")
                        currentFreeWindows.isEmpty() -> AppFeedbackBanner(
                            message = "该空间在所选日期无空闲时段或已被全部约满",
                            type = AppFeedbackType.Warning,
                            icon = Icons.Outlined.EventBusy,
                            showCloseButton = false,
                        )
                        else -> FlowRow(
                            modifier = Modifier.fillMaxWidth().selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            currentFreeWindows.forEach { win ->
                                AppFilterChip(
                                    label = "${win.start} - ${win.end}",
                                    selected = startTime == win.start && endTime == win.end,
                                    onClick = {
                                        startTime = win.start
                                        endTime = win.end
                                        onClearFeedback()
                                    },
                                )
                            }
                        }
                    }
                }

                AppDivider(paddingStart = 0.dp, paddingEnd = 0.dp)

                AppTimeRangePicker(
                    startTime = startTime,
                    endTime = endTime,
                    onStartTimeChange = { startTime = it; onClearFeedback() },
                    onEndTimeChange = { endTime = it; onClearFeedback() },
                    sectionTitle = "预约时段（单次可约 1 ~ 4 小时）",
                    minStartTime = CAMPUS_LIBROOM_MIN_START_TIME,
                    maxStartTime = CAMPUS_LIBROOM_MAX_START_TIME,
                    minEndTime = CAMPUS_LIBROOM_MIN_END_TIME,
                    maxEndTime = CAMPUS_LIBROOM_MAX_END_TIME,
                    minuteStep = CAMPUS_LIBROOM_TIME_STEP_MINUTES,
                    minDurationMinutes = 60,
                    maxDurationMinutes = 240,
                    quickDurationOptions = listOf(60, 90, 120, 180, 240),
                )

                // 双向查询操作栏
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AppSecondaryButton(
                        text = "查空间空闲时段",
                        icon = Icons.Outlined.Search,
                        onClick = {
                            if (selectedSpaceId <= 0) {
                                formValidationNotice = "请先选择空间"
                                return@AppSecondaryButton
                            }
                            formValidationNotice = null
                            onQuery(selectedSpaceId, selectedDate)
                        },
                        loading = queryLoading,
                        enabled = !queryLoading && selectedSpaceId > 0,
                        modifier = Modifier.weight(1f),
                    )

                    AppButton(
                        text = "查时段空闲房间",
                        icon = Icons.Outlined.MeetingRoom,
                        onClick = {
                            if (!isDurationValid) {
                                formValidationNotice = "请先设置有效的时间段（1至4小时）"
                                return@AppButton
                            }
                            formValidationNotice = null
                            onQuerySpacesByTime(selectedDate, startTime, endTime, null)
                        },
                        loading = availableSpacesLoading,
                        enabled = !availableSpacesLoading && isDurationValid,
                        modifier = Modifier.weight(1f),
                    )
                }

                // 按时段查询空闲学习间结果展示
                if (availableSpacesLoading || availableSpacesQueryText != null) {
                    AvailableSpacesByTimeBlock(
                        queryText = availableSpacesQueryText,
                        availableSpaces = availableSpaces,
                        selectedSpaceId = selectedSpaceId,
                        loading = availableSpacesLoading,
                        onSelectSpace = { space ->
                            selectedSpaceId = space.id
                            onClearFeedback()
                        },
                    )
                }
            }
        }
    }

    val cardRulesAndAvailability = @Composable {
        if (rules != null || availability != null) {
            AppPanel {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppSectionHeader(
                        title = "空间开放规则与说明",
                        subtitle = "该研讨间的详细预约开放规则与时段细则",
                    )

                    if (availability != null) {
                        AppInsetPanel {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "空闲时段说明",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = availability,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }

                    if (rules != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "详细预约规则",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            ScrollableRuleText(text = rules)
                        }
                    }
                }
            }
        }
    }

    val cardApplicationInfo = @Composable {
        AppPanel {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppSectionHeader(
                    title = "预约申请信息",
                    subtitle = "填写研讨间用途与申请人联系方式",
                )

                AppTextField(
                    value = title,
                    onValueChange = { title = it; onClearFeedback() },
                    label = "申请主题 *",
                    placeholder = "例如：小组课程研讨 / 论文开题讨论",
                    leadingIcon = Icons.Outlined.EditNote,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )

                AppTextField(
                    value = mobile,
                    onValueChange = { mobile = it; onClearFeedback() },
                    label = "联系电话 *",
                    placeholder = "11 位手机号码",
                    leadingIcon = Icons.Outlined.Phone,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )

                if (policy?.requiresOfficial == true) {
                    ReservationHint("该空间需在学校预约系统办理。大型研讨间可提前 30 天，至少提前 1 个工作日申请。")
                } else if ((policy?.minPeople ?: 1) > 1) {
                    AppTextField(
                        value = participants,
                        onValueChange = { participants = it; onClearFeedback() },
                        label = "参与成员学号",
                        placeholder = "用逗号分隔",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                AppTextField(
                    value = content,
                    onValueChange = { content = it; onClearFeedback() },
                    label = "申请用途 / 说明 *",
                    placeholder = "简要说明使用研讨间的具体用途与参与人数（最多 500 字）",
                    leadingIcon = Icons.Outlined.Description,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = false,
                    minLines = 3,
                    maxLines = 5,
                )

                AppInsetPanel {
                    AppSwitchRow(
                        title = "公开本次申请",
                        subtitle = "在系统中公开展示申请主题与预约时段",
                        icon = Icons.Outlined.Public,
                        checked = open,
                        onCheckedChange = { open = it; onClearFeedback() },
                    )
                }

                formValidationNotice?.let { notice ->
                    AppFeedbackBanner(message = notice, error = true)
                }

                AppButton(
                    text = "核对并提交预约",
                    icon = Icons.Outlined.FactCheck,
                    onClick = {
                        if (selectedSpaceId <= 0) {
                            formValidationNotice = "请选择预约空间"
                            return@AppButton
                        }
                        if (policy?.requiresOfficial == true) {
                            formValidationNotice = "请使用学校预约系统办理该空间的预约"
                            return@AppButton
                        }
                        if (currentFreeWindows.isEmpty()) {
                            formValidationNotice = "请先点击上方“查询该空间开放规则与空闲时段”"
                            return@AppButton
                        }
                        if (!isDurationValid) {
                            formValidationNotice = "该空间的预约时长需为 $minMinutes 至 $maxMinutes 分钟"
                            return@AppButton
                        }
                        if (title.isBlank()) {
                            formValidationNotice = "请填写申请主题"
                            return@AppButton
                        }
                        if (mobile.isBlank()) {
                            formValidationNotice = "请填写联系电话"
                            return@AppButton
                        }
                        if (content.isBlank()) {
                            formValidationNotice = "请填写申请用途说明"
                            return@AppButton
                        }
                        formValidationNotice = null
                        showConfirmDialog = true
                    },
                    loading = submitLoading,
                    enabled = !submitLoading,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (isTablet) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                cardSpaceAndTime()
                cardRulesAndAvailability()
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                cardApplicationInfo()
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            cardSpaceAndTime()
            cardApplicationInfo()
            cardRulesAndAvailability()
        }
    }
}
