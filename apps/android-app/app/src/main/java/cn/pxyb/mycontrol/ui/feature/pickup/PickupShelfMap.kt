package cn.pxyb.mycontrol.ui.feature.pickup

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.PowerManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.button.AppTextAction
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.feedback.AppErrorState
import cn.pxyb.mycontrol.ui.components.feedback.AppLoadingState
import cn.pxyb.mycontrol.ui.components.filter.AppFilterChip
import cn.pxyb.mycontrol.ui.components.filter.AppSegmentedControl
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.theme.AppHaptics
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import cn.pxyb.mycontrol.ui.theme.isAppInDarkTheme
import cn.pxyb.mycontrol.ui.theme.isReduceMotionEnabled
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MapZoomStep = 1.32f

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PickupShelfMap(
    stationName: String,
    stationBrandColor: Color,
    layout: PickupShelfLayout,
    recent: List<String>,
    onHistoryChange: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val darkTheme = isAppInDarkTheme()
    val reduceMotion = isReduceMotionEnabled()
    val powerSaveMode = remember(context) {
        runCatching {
            context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        }.getOrDefault(false)
    }

    val colors = MaterialTheme.colorScheme
    val blueColors = ColorTokens.Blue
    val doorColors = ColorTokens.Green
    val counterColors = ColorTokens.Amber
    val deskColors = ColorTokens.Purple
    val shelfColors = ColorTokens.Sky
    val orangeColors = ColorTokens.Orange

    val parsed = remember(layout) { ParsedShelf3DLayout(layout) }
    val palette = remember(colors, darkTheme, stationBrandColor, blueColors, doorColors, counterColors, orangeColors, shelfColors) {
        PickupShelf3DPalette.fromTheme(
            colors = colors,
            darkTheme = darkTheme,
            stationBrand = stationBrandColor,
            blue = blueColors,
            green = doorColors,
            amber = counterColors,
            orange = orangeColors,
            sky = shelfColors,
        )
    }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var cameraPreset by rememberSaveable { mutableStateOf<ShelfCameraPreset?>(ShelfCameraPreset.Overview) }
    var closeUp by rememberSaveable { mutableStateOf(false) }
    var cutawayEnabled by rememberSaveable { mutableStateOf(true) }
    var buildAttempt by remember { mutableIntStateOf(0) }
    val scene by key(parsed, palette, buildAttempt) {
        produceState<Result<DioramaSceneData3D>?>(null) {
            value = withContext(Dispatchers.Default) { runCatching { buildDioramaScene3D(parsed, palette) } }
        }
    }
    val sceneData = scene?.getOrNull()
    if (sceneData == null) {
        if (scene == null) AppLoadingState("正在准备货架导航…")
        else AppErrorState(
            title = "货架地图生成失败",
            message = "仍可打开取件身份码。",
            onRetry = { buildAttempt++ },
        )
        return
    }
    val controller = remember(parsed, sceneData) {
        PickupShelf3DController(parsed, sceneData).apply {
            selectShelf(selectedId)
            if (closeUp) showCloseUp() else applyPreset(cameraPreset ?: ShelfCameraPreset.Overview, instant = true)
        }
    }
    var snapshot by remember(parsed) { mutableStateOf<ShelfCameraSnapshot?>(null) }
    var activeRoute by remember(controller) { mutableStateOf(controller.routeResult) }
    var query by remember { mutableStateOf("") }
    var toolsOpen by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    val latestRecent by rememberUpdatedState(recent)
    val focus = LocalFocusManager.current
    val mapPosition = remember { BringIntoViewRequester() }
    var locateRequest by remember { mutableIntStateOf(0) }
    var fullscreenOpen by remember(parsed) { mutableStateOf(false) }
    var renderUnsupported by remember(parsed) { mutableStateOf(false) }
    val activeTextureView = remember(parsed) { arrayOfNulls<PickupShelf3DTextureView>(1) }

    LaunchedEffect(locateRequest) {
        if (locateRequest > 0) {
            withFrameNanos { }
            mapPosition.bringIntoView()
        }
    }

    LaunchedEffect(controller, reduceMotion, powerSaveMode, cutawayEnabled) {
        controller.updatePreferences(
            reduceMotion = reduceMotion,
            powerSaveMode = powerSaveMode,
            cutaway = cutawayEnabled,
        )
    }

    val onSelectPreset: (ShelfCameraPreset?) -> Unit = { preset ->
        if (preset != null) {
            closeUp = false
            cameraPreset = preset
            controller.applyPreset(preset)
        }
    }
    val onResetView = { onSelectPreset(ShelfCameraPreset.Overview) }
    val onToggleCloseUp = {
        if (closeUp) {
            onResetView()
        } else {
            cameraPreset = null
            closeUp = true
            controller.showCloseUp()
        }
    }
    val onSelectShelf: (String) -> Unit = { id ->
        focus.clearFocus()
        query = ""
        searchOpen = false
        toolsOpen = false
        if (!fullscreenOpen) locateRequest++
        selectedId = id
        activeRoute = controller.selectShelf(id)
        parsed.regionById(id)?.region?.code?.let { code ->
            val updated = (listOf(code) + latestRecent).distinct().take(3)
            if (updated != latestRecent) onHistoryChange(updated)
        }
        if (cameraPreset != ShelfCameraPreset.Overview && cameraPreset != ShelfCameraPreset.TopDown) {
            onResetView()
        }
    }
    val onClearSelection = {
        selectedId = null
        activeRoute = controller.selectShelf(null)
        if (closeUp) onResetView()
    }

    DisposableEffect(controller) {
        controller.onSnapshotUpdated = { snap -> snapshot = snap }
        controller.onShelfPicked = { id ->
            AppHaptics.tick(haptics)
            onSelectShelf(id)
        }
        controller.onDoubleTapReset = {
            AppHaptics.tick(haptics)
            onResetView()
        }
        controller.onUserCameraGesture = {
            if (cameraPreset != null) cameraPreset = null
        }
        controller.onRenderError = {
            fullscreenOpen = false
            renderUnsupported = true
        }
        onDispose {
            controller.onSnapshotUpdated = null
            controller.onShelfPicked = null
            controller.onDoubleTapReset = null
            controller.onUserCameraGesture = null
            controller.onRenderError = null
        }
    }

    DisposableEffect(lifecycleOwner, activeTextureView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> activeTextureView[0]?.setPaused(true)
                Lifecycle.Event.ON_RESUME -> activeTextureView[0]?.setPaused(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val options = remember(layout) {
        layout.regions
            .filter { it.kind == PickupShelfKind.Shelf }
            .sortedWith(compareBy<PickupShelfRegion> { it.code.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it.code })
    }
    val kinds = remember(layout) {
        PickupShelfKind.entries.filter { kind -> layout.regions.any { it.kind == kind } }
    }
    val legendColors = mapOf(
        PickupShelfKind.Shelf to lerp(shelfColors.container, shelfColors.border, 0.55f),
        PickupShelfKind.Door to doorColors.foreground,
        PickupShelfKind.Counter to counterColors.foreground,
        PickupShelfKind.Desk to deskColors.foreground,
    )

    val zoomLabel = snapshot?.zoomPercent ?: 100
    val canZoomIn = snapshot?.canZoomIn ?: true
    val canZoomOut = snapshot?.canZoomOut ?: true
    val selectedRegion = remember(parsed, selectedId) { parsed.regionById(selectedId) }

    val overlayStyle = remember(colors, darkTheme, doorColors, counterColors, deskColors) {
        ShelfLabelOverlayStyle(
            pillBg = colors.surface.copy(alpha = if (darkTheme) 0.90f else 0.94f),
            pillText = colors.onSurface,
            pillBorder = colors.outlineVariant,
            selectedBg = colors.primary,
            selectedText = colors.onPrimary,
            selectedBorder = colors.surface,
            doorBg = doorColors.foreground,
            doorText = colors.surface,
            counterBg = counterColors.foreground,
            counterText = colors.surface,
            deskBg = deskColors.foreground,
            deskText = colors.surface,
            leadLine = colors.primary,
            shadow = colors.onSurface.copy(alpha = 0.22f),
        )
    }

    val viewport: @Composable (Modifier) -> Unit = { viewportModifier ->
        Shelf3DViewportCanvas(
            stationName = stationName,
            parsed = parsed,
            sceneData = sceneData,
            controller = controller,
            snapshot = snapshot,
            selectedId = selectedId,
            overlayStyle = overlayStyle,
            activeTextureView = activeTextureView,
            modifier = viewportModifier.clipToBounds().semantics {
                contentDescription = "${stationName}3D 货架地图"
                stateDescription = selectedRegion?.region?.name ?: "未定位货架"
            },
        )
    }

    val mapFooter: @Composable () -> Unit = {
        if (!renderUnsupported) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                AppSegmentedControl<ShelfCameraPreset?>(
                    options = listOf(ShelfCameraPreset.Overview, ShelfCameraPreset.TopDown, ShelfCameraPreset.Isometric),
                    selected = cameraPreset,
                    onSelect = onSelectPreset,
                    label = { it?.label.orEmpty() },
                    modifier = Modifier.weight(1f),
                    singleLineLabels = true,
                )
                AppHeaderIconButton(
                    icon = Icons.Outlined.MoreHoriz,
                    contentDescription = if (toolsOpen) "收起地图工具" else "更多地图工具和图例",
                    onClick = { toolsOpen = !toolsOpen },
                    iconTint = if (toolsOpen) colors.primary else colors.onSurfaceVariant,
                    useTopBarIcon = false,
                )
            }
            if (toolsOpen) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppHeaderIconButton(
                            icon = Icons.Outlined.Remove,
                            contentDescription = "缩小地图",
                            onClick = {
                                cameraPreset = null
                                controller.zoomBy(1f / MapZoomStep)
                            },
                            enabled = canZoomOut,
                            useTopBarIcon = false,
                        )
                        Text("$zoomLabel%", style = MaterialTheme.typography.labelMedium)
                        AppHeaderIconButton(
                            icon = Icons.Outlined.Add,
                            contentDescription = "放大地图",
                            onClick = {
                                cameraPreset = null
                                controller.zoomBy(MapZoomStep)
                            },
                            enabled = canZoomIn,
                            useTopBarIcon = false,
                        )
                    }
                    AppFilterChip(
                        label = "入口视角",
                        selected = cameraPreset == ShelfCameraPreset.Entrance,
                        onClick = { onSelectPreset(ShelfCameraPreset.Entrance) },
                    )
                    AppFilterChip("智能剖墙", cutawayEnabled, onClick = { cutawayEnabled = !cutawayEnabled })
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    kinds.forEach { kind -> ShelfLegendItem(kind.label, legendColors.getValue(kind)) }
                    ShelfLegendItem("取件路线", blueColors.foreground)
                    ShelfLegendItem("出库路线", doorColors.foreground)
                }
                Text(
                    "全景下方是大门。点货架看路线，单指旋转，双指缩放或平移，双击回到全景。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        if (selectedRegion != null) {
            SelectedShelfRouteBanner(
                selectedRegion = selectedRegion,
                activeRoute = activeRoute,
                closeUp = closeUp,
                onToggleCloseUp = if (renderUnsupported) null else onToggleCloseUp,
                onClear = onClearSelection,
            )
        }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("货架导航", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            AppTextAction(
                text = "全部 ${options.size} 个",
                onClick = {
                    focus.clearFocus()
                    searchOpen = true
                },
                showChevron = true,
            )
            AppHeaderIconButton(
                icon = Icons.Outlined.OpenInFull,
                contentDescription = "全屏查看货架地图",
                onClick = {
                    focus.clearFocus()
                    fullscreenOpen = true
                },
                enabled = !renderUnsupported,
                iconTint = colors.primary,
                useTopBarIcon = false,
            )
        }
        ShelfSearch(
            options = options,
            selectedId = selectedId,
            query = query,
            onQueryChange = { query = it },
            recent = recent,
            onClearRecent = { onHistoryChange(emptyList()) },
            onSelect = onSelectShelf,
        )

        Column(
            modifier = Modifier.fillMaxWidth().bringIntoViewRequester(mapPosition),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (renderUnsupported) {
                AppErrorState(
                    title = "暂时无法显示 3D 地图",
                    message = "仍可搜索货架查看文字路线，或直接打开取件身份码。",
                    onRetry = { renderUnsupported = false },
                )
            } else {
                AppInsetPanel {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val mapHeight = (maxWidth * 1.16f).coerceIn(360.dp, 460.dp)
                        // 全屏时保留原页面占位，同一时间只让一个 TextureView 驱动控制器。
                        Box(Modifier.fillMaxWidth().height(mapHeight)) {
                            if (!fullscreenOpen) viewport(Modifier.fillMaxSize())
                        }
                    }
                }
            }
            if (!fullscreenOpen) mapFooter()
        }
    }

    if (fullscreenOpen && !renderUnsupported) {
        FullscreenShelfMapDialog(
            stationName = stationName,
            onSearch = { searchOpen = true },
            onDismiss = { fullscreenOpen = false },
            viewport = viewport,
            mapFooter = mapFooter,
        )
    }
    if (searchOpen) {
        var dialogQuery by remember { mutableStateOf("") }
        AppDialog(
            title = "$stationName · 查找货架",
            onDismissRequest = { searchOpen = false },
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ShelfSearch(
                    options = options,
                    selectedId = selectedId,
                    query = dialogQuery,
                    onQueryChange = { dialogQuery = it },
                    recent = recent,
                    onClearRecent = { onHistoryChange(emptyList()) },
                    onSelect = onSelectShelf,
                    showAll = true,
                )
            }
        }
    }
}

@Composable
private fun Shelf3DViewportCanvas(
    stationName: String,
    parsed: ParsedShelf3DLayout,
    sceneData: DioramaSceneData3D,
    controller: PickupShelf3DController,
    snapshot: ShelfCameraSnapshot?,
    selectedId: String?,
    overlayStyle: ShelfLabelOverlayStyle,
    activeTextureView: Array<PickupShelf3DTextureView?>,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val textPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            isSubpixelText = true
        }
    }
    val bgPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL } }
    val strokePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE } }

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PickupShelf3DTextureView(ctx, controller).also { view ->
                    activeTextureView[0] = view
                }
            },
            onRelease = { view ->
                view.releaseRenderer()
                if (activeTextureView[0] === view) activeTextureView[0] = null
            },
        )
        Canvas(Modifier.fillMaxSize()) {
            if (snapshot != null &&
                abs(snapshot.widthPx - size.width) <= 2f &&
                abs(snapshot.heightPx - size.height) <= 2f
            ) {
                drawProjectedLabels(
                    stationName = stationName,
                    parsed = parsed,
                    pickables = sceneData.pickables,
                    snapshot = snapshot,
                    selectedId = selectedId,
                    density = density.density,
                    style = overlayStyle,
                    textPaint = textPaint,
                    bgPaint = bgPaint,
                    strokePaint = strokePaint,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShelfSearch(
    options: List<PickupShelfRegion>,
    selectedId: String?,
    query: String,
    onQueryChange: (String) -> Unit,
    recent: List<String>,
    onClearRecent: () -> Unit,
    onSelect: (String) -> Unit,
    showAll: Boolean = false,
) {
    val numeric = remember(options) { options.all { it.code.toIntOrNull() != null } }
    val maxLength = remember(options) { options.maxOfOrNull { it.code.length } ?: 0 }
    val matches = remember(options, query) { options.filter { it.code.startsWith(query) } }
    val exact = matches.firstOrNull { it.code == query }
    val focus = LocalFocusManager.current
    val recentShelves = remember(options, recent) {
        recent.mapNotNull { code -> options.firstOrNull { it.code == code } }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppTextField(
            value = query,
            onValueChange = { value ->
                if (value.length <= maxLength && value.all { if (numeric) it.isDigit() else it.isLetter() }) {
                    onQueryChange(value.uppercase())
                }
            },
            modifier = Modifier.weight(1f),
            placeholder = if (numeric) "输入货架编号" else "输入区域字母",
            leadingIcon = Icons.Outlined.Search,
            errorMessage = if (query.isNotEmpty() && matches.isEmpty()) "本站没有这个货架" else null,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Ascii,
                capitalization = if (numeric) KeyboardCapitalization.None else KeyboardCapitalization.Characters,
                imeAction = ImeAction.Search,
            ),
            keyboardActions = KeyboardActions(onSearch = {
                focus.clearFocus()
                if (exact != null) onSelect(exact.id)
            }),
        )
        AppSecondaryButton(
            text = "定位",
            onClick = { if (exact != null) onSelect(exact.id) },
            enabled = exact != null,
            height = 40.dp,
            compact = true,
        )
    }
    if (query.isEmpty() && recentShelves.isNotEmpty()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("最近查找", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                recentShelves.forEach { shelf ->
                    ShelfCodeChip(shelf, selectedId, onSelect)
                }
            }
            AppTextAction("清空", onClick = onClearRecent)
        }
    }
    if (matches.isNotEmpty() && (query.isNotEmpty() || showAll || !numeric)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            matches.forEach { shelf -> ShelfCodeChip(shelf, selectedId, onSelect) }
        }
    }
}

@Composable
private fun ShelfCodeChip(shelf: PickupShelfRegion, selectedId: String?, onSelect: (String) -> Unit) {
    AppFilterChip(
        label = shelf.code,
        selected = selectedId == shelf.id,
        onClick = { onSelect(shelf.id) },
        modifier = Modifier.semantics { contentDescription = shelf.name },
    )
}

@Composable
private fun ShelfLegendItem(label: String, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectedShelfRouteBanner(
    selectedRegion: ShelfRegion3D,
    activeRoute: ShelfRouteResult?,
    closeUp: Boolean,
    onToggleCloseUp: (() -> Unit)?,
    onClear: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    AppInsetPanel(containerColor = colors.primaryContainer) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    selectedRegion.region.name,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onPrimaryContainer,
                )
                if (onToggleCloseUp != null) {
                    AppTextAction(
                        text = if (closeUp) "回到全景" else "查看近景",
                        onClick = onToggleCloseUp,
                        color = colors.onPrimaryContainer,
                    )
                }
                AppHeaderIconButton(
                    icon = Icons.Outlined.Close,
                    contentDescription = "取消定位货架",
                    onClick = onClear,
                    iconSize = 18.dp,
                    iconTint = colors.onPrimaryContainer,
                    useTopBarIcon = false,
                )
            }
            if (activeRoute != null) {
                Text(activeRoute.location, style = MaterialTheme.typography.labelMedium, color = colors.onPrimaryContainer)
            }
            if (activeRoute != null && activeRoute.toShelfMeters > 0) {
                Text(
                    "大门出发  ${activeRoute.directions}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onPrimaryContainer,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ShelfLegendItem("取件约 ${activeRoute.toShelfMeters} 米", ColorTokens.Blue.foreground)
                    if (activeRoute.toCounterMeters > 0) {
                        ShelfLegendItem("出库约 ${activeRoute.toCounterMeters} 米", ColorTokens.Green.foreground)
                    }
                }
            } else {
                Text("暂无步行路线，请对照周围编号。", style = MaterialTheme.typography.bodySmall, color = colors.onPrimaryContainer)
            }
        }
    }
}

@Composable
private fun FullscreenShelfMapDialog(
    stationName: String,
    onSearch: () -> Unit,
    onDismiss: () -> Unit,
    viewport: @Composable (Modifier) -> Unit,
    mapFooter: @Composable () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        val view = LocalView.current
        val dark = isAppInDarkTheme()
        val colors = MaterialTheme.colorScheme
        LaunchedEffect(view, dark) {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
            window.setDimAmount(0f)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isStatusBarContrastEnforced = false
            }
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.background)
                .statusBarsPadding()
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("$stationName · 货架导航", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                AppHeaderIconButton(
                    icon = Icons.Outlined.Search,
                    contentDescription = "查找货架",
                    onClick = onSearch,
                    useTopBarIcon = false,
                )
                AppHeaderIconButton(
                    icon = Icons.Outlined.CloseFullscreen,
                    contentDescription = "退出全屏",
                    onClick = onDismiss,
                    useTopBarIcon = false,
                )
            }

            viewport(Modifier.fillMaxWidth().weight(1f))

            BoxWithConstraints(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .heightIn(max = maxHeight * 0.5f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    mapFooter()
                }
            }
        }
    }
}

private class ShelfLabelOverlayStyle(
    val pillBg: Color,
    val pillText: Color,
    val pillBorder: Color,
    val selectedBg: Color,
    val selectedText: Color,
    val selectedBorder: Color,
    val doorBg: Color,
    val doorText: Color,
    val counterBg: Color,
    val counterText: Color,
    val deskBg: Color,
    val deskText: Color,
    val leadLine: Color,
    val shadow: Color,
)

private data class ProjectedShelfLabel(
    val pickable: ShelfPickable3D,
    val screen: ProjectedPoint,
    val selected: Boolean,
)

private fun DrawScope.drawProjectedLabels(
    stationName: String,
    parsed: ParsedShelf3DLayout,
    pickables: List<ShelfPickable3D>,
    snapshot: ShelfCameraSnapshot,
    selectedId: String?,
    density: Float,
    style: ShelfLabelOverlayStyle,
    textPaint: Paint,
    bgPaint: Paint,
    strokePaint: Paint,
) {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return
    val vp = snapshot.viewProj

    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas

        // 1. 设施标注（大门、扫描出库、前台服务）
        textPaint.textSize = 11f * density
        textPaint.isFakeBoldText = true
        val facilityPadH = 7f * density
        val facilityH = 20f * density
        val facilityRadius = 10f * density
        val rect = RectF()
        val occupied = ArrayList<RectF>(parsed.regions.size)

        for (reg in parsed.regions) {
            if (reg.region.kind == PickupShelfKind.Shelf) continue
            val anchorY = when (reg.region.kind) {
                PickupShelfKind.Door -> 0.15f
                PickupShelfKind.Counter -> 1.76f
                PickupShelfKind.Desk -> 1.56f
                PickupShelfKind.Shelf -> continue
            }
            val pt = projectToScreen(vp, Vec3(reg.wx, anchorY, reg.wz), w, h) ?: continue
            val label = when (reg.region.kind) {
                PickupShelfKind.Door -> if (snapshot.zoomPercent > 135) "${stationName}大门" else "大门"
                PickupShelfKind.Counter -> "出库"
                PickupShelfKind.Desk -> "前台"
                PickupShelfKind.Shelf -> ""
            }
            val (bg, fg) = when (reg.region.kind) {
                PickupShelfKind.Door -> style.doorBg to style.doorText
                PickupShelfKind.Counter -> style.counterBg to style.counterText
                PickupShelfKind.Desk -> style.deskBg to style.deskText
                PickupShelfKind.Shelf -> style.pillBg to style.pillText
            }
            val tw = textPaint.measureText(label)
            val pw = tw + facilityPadH * 2f
            rect.set(pt.x - pw * 0.5f, pt.y - facilityH * 0.5f, pt.x + pw * 0.5f, pt.y + facilityH * 0.5f)
            if (reg.region.kind != PickupShelfKind.Door && occupied.any { RectF.intersects(it, rect) }) continue
            occupied.add(RectF(rect))

            bgPaint.color = style.shadow.toArgb()
            native.drawRoundRect(
                rect.left, rect.top + 1.5f * density, rect.right, rect.bottom + 1.5f * density,
                facilityRadius, facilityRadius, bgPaint,
            )
            bgPaint.color = bg.toArgb()
            native.drawRoundRect(rect, facilityRadius, facilityRadius, bgPaint)
            textPaint.color = fg.toArgb()
            native.drawText(label, pt.x, pt.y - (textPaint.ascent() + textPaint.descent()) * 0.5f, textPaint)
        }

        // 2. 货架编号标牌（选中置顶 + 距离排序 + 按缩放自适应防重叠碰撞剔除）
        val projected = ArrayList<ProjectedShelfLabel>(pickables.size)
        for (pk in pickables) {
            val pt = projectToScreen(vp, pk.labelAnchor, w, h) ?: continue
            projected.add(ProjectedShelfLabel(pk, pt, pk.region.region.id == selectedId))
        }
        val target = projected.firstOrNull { it.selected }?.screen
        projected.sortWith(compareByDescending<ProjectedShelfLabel> { it.selected }.thenBy {
            if (target == null) it.screen.depth else abs(it.screen.x - target.x) + abs(it.screen.y - target.y)
        })

        val zoomedIn = snapshot.zoomPercent >= 135
        val densityPad = when {
            zoomedIn -> 1.5f * density
            pickables.size > 40 -> 3.5f * density
            else -> 2.2f * density
        }

        for (item in projected) {
            val isSel = item.selected
            val text = if (isSel) item.pickable.region.region.name else item.pickable.region.region.code
            if (text.isEmpty()) continue

            textPaint.textSize = (if (isSel) 12.5f else if (item.screen.depth < 16f || zoomedIn) 11f else 10f) * density
            textPaint.isFakeBoldText = isSel
            val tw = textPaint.measureText(text)
            val pw = max((if (isSel) 56f else 22f) * density, tw + (if (isSel) 18f else 10f) * density)
            val ph = (if (isSel) 25f else 18f) * density
            val left = item.screen.x - pw * 0.5f
            val margin = 4f * density
            val bx = if (isSel) left.coerceIn(margin, max(margin, w - pw - margin)) else left
            val below = isSel && item.screen.y < ph + 16f * density
            val by = when {
                below -> item.screen.y + 12f * density
                isSel -> item.screen.y - ph - 12f * density
                else -> item.screen.y - ph * 0.5f
            }

            if (!isSel) {
                var overlaps = false
                for (o in occupied) {
                    if (bx < o.right + densityPad && bx + pw + densityPad > o.left &&
                        by < o.bottom + densityPad && by + ph + densityPad > o.top
                    ) {
                        overlaps = true
                        break
                    }
                }
                if (overlaps) continue
            }
            val box = RectF(bx, by, bx + pw, by + ph)
            occupied.add(box)

            if (isSel) {
                val cx = item.screen.x
                val cy = item.screen.y
                occupied.add(RectF(cx - margin, minOf(cy, by), cx + margin, maxOf(cy, box.bottom)))
                strokePaint.color = style.leadLine.toArgb()
                strokePaint.strokeWidth = 2f * density
                native.drawLine(cx, cy, box.centerX(), box.centerY(), strokePaint)
                bgPaint.color = style.selectedBorder.toArgb()
                native.drawCircle(cx, cy, 5f * density, bgPaint)
                bgPaint.color = style.leadLine.toArgb()
                native.drawCircle(cx, cy, 3.5f * density, bgPaint)
            }

            val alphaMul = if (selectedId != null && !isSel) 0.80f else 1f
            val radius = ph * 0.5f
            bgPaint.color = style.shadow.copy(alpha = style.shadow.alpha * alphaMul).toArgb()
            native.drawRoundRect(
                box.left, box.top + 1.2f * density, box.right, box.bottom + 1.2f * density,
                radius, radius, bgPaint,
            )

            val fillColor = (if (isSel) style.selectedBg else style.pillBg).let {
                if (alphaMul < 1f) it.copy(alpha = it.alpha * alphaMul) else it
            }
            val borderColor = (if (isSel) style.selectedBorder else style.pillBorder).let {
                if (alphaMul < 1f) it.copy(alpha = it.alpha * alphaMul) else it
            }
            val inkColor = (if (isSel) style.selectedText else style.pillText).let {
                if (alphaMul < 1f) it.copy(alpha = it.alpha * alphaMul) else it
            }

            bgPaint.color = fillColor.toArgb()
            native.drawRoundRect(box, radius, radius, bgPaint)
            strokePaint.color = borderColor.toArgb()
            strokePaint.strokeWidth = (if (isSel) 1.4f else 0.9f) * density
            native.drawRoundRect(box, radius, radius, strokePaint)

            textPaint.color = inkColor.toArgb()
            native.drawText(
                text,
                box.centerX(),
                box.centerY() - (textPaint.ascent() + textPaint.descent()) * 0.5f,
                textPaint,
            )
        }
    }
}
