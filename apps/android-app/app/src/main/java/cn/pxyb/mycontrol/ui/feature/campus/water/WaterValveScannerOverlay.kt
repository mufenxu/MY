package cn.pxyb.mycontrol.ui.feature.campus.water

import androidx.compose.runtime.Composable
import cn.pxyb.mycontrol.ui.scanner.QrScanner

@Composable
internal fun WaterValveScannerOverlay(
    onCodeDetected: (String) -> Unit,
    onClose: () -> Unit,
) {
    QrScanner(
        instructions = "将饮水机二维码放入框内，识别后自动绑定",
        permissionHint = "授权后即可扫描饮水机二维码",
        onCodeDetected = onCodeDetected,
        onClose = onClose,
    )
}
