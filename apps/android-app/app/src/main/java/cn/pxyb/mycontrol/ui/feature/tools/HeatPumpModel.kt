package cn.pxyb.mycontrol.ui.feature.tools

import android.annotation.SuppressLint
import android.util.Log
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.draggable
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import cn.pxyb.mycontrol.R
import cn.pxyb.mycontrol.data.PumpStatus
import cn.pxyb.mycontrol.ui.components.interaction.pressFeedback
import cn.pxyb.mycontrol.ui.theme.isReduceMotionEnabled

private const val PumpModelUrl = "file:///android_asset/heat-pump.html"
private fun Double?.jsNumber() = this?.takeIf(Double::isFinite)?.toString() ?: "null"

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun HeatPumpModel(
    status: PumpStatus,
    powered: Boolean,
    expanded: Boolean,
    xray: Boolean,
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
    val defrost = powered && status.defrost
    val turns = .4 + .55 * (frequency / 90).coerceIn(0.0, 1.0)
    val target = status.target?.takeIf { it in 0..99 }
    val water = status.water.jsNumber()
    val tank = status.sensors["水箱温度"].jsNumber()
    val freq = status.frequency.jsNumber()
    val showXray = expanded && xray
    var available by remember { mutableStateOf(WebView.getCurrentWebViewPackage() != null) }
    var frameReady by remember { mutableStateOf(false) }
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
        if (available) AndroidView(
            modifier = Modifier.matchParentSize(),
            factory = { context ->
                WebView(context).apply {
                    setBackgroundColor(Color.Transparent.toArgb())
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    isFocusable = false
                    isClickable = false
                    isLongClickable = false
                    settings.apply {
                        allowContentAccess = false
                        allowFileAccess = false
                        blockNetworkLoads = true
                        javaScriptEnabled = true
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                            if (request.isForMainFrame) available = false
                        }
                        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                            available = false
                            return true
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        private var latestTitle: String? = null

                        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                            if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                Log.w("HeatPumpModel", "WebView JS error: ${message.message()} (line ${message.lineNumber()})")
                            }
                            return super.onConsoleMessage(message)
                        }

                        override fun onReceivedTitle(view: WebView, title: String?) {
                            latestTitle = title
                            if (title == "pump-lost") {
                                frameReady = false
                                return
                            }
                            if (title != "pump-ready") return
                            // 模型确认画布已有像素后，等待 WebView 呈现该帧；避免受滞后的 view.title 影响，并加短暂兜底。
                            val markReady = {
                                if (latestTitle == "pump-ready") frameReady = true
                            }
                            view.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
                                override fun onComplete(requestId: Long) {
                                    markReady()
                                }
                            })
                            view.postDelayed(markReady, 180L)
                        }
                    }
                    loadUrl(PumpModelUrl)
                }
            },
            onRelease = { it.destroy() },
            update = { view ->
                if (frameReady) {
                    // 只传数字和布尔值，模型不持有设备接口或控制权限。
                    view.evaluateJavascript(
                        "window.setPump($active,$mode,$target,$running,$motion,$turns,$yaw,$pitch,$defrost,$water,$tank,$freq,$showXray)",
                        null,
                    )
                }
            },
        )
        if (!available || !frameReady) {
            Image(
                painter = painterResource(R.drawable.heat_pump_preview),
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
            )
        }
        // 缩略图只接管横向拖动，纵向留给页面滚动；展开态全方向拖动并消费事件，避免被列表或下拉刷新抢占。
        val drag = if (expanded) {
            Modifier.pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    rotate(dragAmount.x)
                    pitch = (pitch + dragAmount.y * 58f / size.height.coerceAtLeast(1)).coerceIn(-6f, 56f)
                }
            }
        } else {
            Modifier.draggable(rememberDraggableState { rotate(it) }, Orientation.Horizontal)
        }
        Box(Modifier.matchParentSize().then(drag)
            .semantics { contentDescription = "空气能热泵三维模型" }
            .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                onClickLabel = label, onClick = onToggle))
    }
}
