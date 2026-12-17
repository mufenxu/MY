package cn.pxyb.mycontrol.ui.feature.tools

import android.annotation.SuppressLint
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.draggable2D
import androidx.compose.foundation.gestures.rememberDraggable2DState
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import cn.pxyb.mycontrol.data.PumpStatus
import cn.pxyb.mycontrol.ui.components.interaction.pressFeedback
import cn.pxyb.mycontrol.ui.theme.isReduceMotionEnabled

private const val PumpModelUrl = "file:///android_asset/heat-pump.html"

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun HeatPumpModel(
    status: PumpStatus,
    powered: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val active = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    val motion = !isReduceMotionEnabled()
    val mode = when {
        !powered -> 0
        status.mode == "heating" -> 1
        status.mode == "cold" -> -1
        else -> 0
    }
    // 设备仅上报主机运行频率，动画按频率示意，不推算或展示风机转速。
    val frequency = status.frequency ?: 0.0
    val running = powered && !status.defrost && frequency > 0
    val turns = .4 + .55 * (frequency / 90).coerceIn(0.0, 1.0)
    val target = status.target?.takeIf { it in 0..99 }
    var loaded by remember { mutableStateOf(false) }
    var yaw by remember { mutableFloatStateOf(26f) }
    var pitch by remember { mutableFloatStateOf(13f) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val interaction = remember { MutableInteractionSource() }
    val label = if (expanded) "收起热泵模型" else "放大热泵模型"
    fun rotate(dx: Float) {
        yaw = (yaw - dx * 245f / size.width.coerceAtLeast(1)) % 360f
    }

    Box(modifier.fillMaxWidth().aspectRatio(1.58f).onSizeChanged { size = it }
        .pressFeedback(interaction).clip(RoundedCornerShape(12.dp))) {
        AndroidView(
            modifier = Modifier.matchParentSize(),
            factory = { context ->
                WebView(context).apply {
                    setBackgroundColor(Color.Transparent.toArgb())
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    isFocusable = false
                    settings.apply {
                        allowContentAccess = false
                        allowFileAccess = false
                        blockNetworkLoads = true
                        javaScriptEnabled = true
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                        override fun onPageFinished(view: WebView, url: String) {
                            if (url == PumpModelUrl) loaded = true
                        }
                    }
                    loadUrl(PumpModelUrl)
                }
            },
            onRelease = { it.destroy() },
            update = { view ->
                if (loaded) {
                    // 只传数字和布尔值，模型不持有设备接口或控制权限。
                    view.evaluateJavascript(
                        "window.setPump($active,$mode,$target,$running,$motion,$turns,$yaw,$pitch)", null,
                    )
                }
            },
        )
        // 缩略图只接管横向拖动，纵向手势留给页面滚动和下拉刷新。
        val drag = if (expanded) {
            Modifier.draggable2D(rememberDraggable2DState { delta ->
                rotate(delta.x)
                pitch = (pitch + delta.y * 53f / size.height.coerceAtLeast(1)).coerceIn(2f, 43f)
            })
        } else {
            Modifier.draggable(rememberDraggableState { rotate(it) }, Orientation.Horizontal)
        }
        Box(Modifier.matchParentSize().then(drag)
            .semantics { contentDescription = "空气能热泵三维模型" }
            .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                onClickLabel = label, onClick = onToggle))
    }
}
