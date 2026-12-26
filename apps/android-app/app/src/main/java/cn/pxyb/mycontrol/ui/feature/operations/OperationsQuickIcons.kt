package cn.pxyb.mycontrol.ui.feature.operations

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * 状态页「工程与运维直达」四宫格专用图标（方案 D · 实心徽章，2026-12-26 用户选定）：
 * 24×24 网格内绘制 19.2dp 实心圆角方块，图形以 EvenOdd 镂空透出 AppIconTile 的 accent 容器底色；
 * 路径与预览 `.workbuddy/preview/android-operations-quick-icons.html` 的 D1–D4 同源，改形需两侧同步。
 * 单色黑填充，最终颜色由 Icon(tint) 统一着色。
 */
internal val OperationsQuickReleaseIcon: ImageVector by lazy {
    buildOperationsQuickIcon(
        name = "OperationsQuickRelease",
        pathData = "M8.8 2.4h6.4a6.4 6.4 0 0 1 6.4 6.4v6.4a6.4 6.4 0 0 1-6.4 6.4H8.8" +
            "a6.4 6.4 0 0 1-6.4-6.4V8.8a6.4 6.4 0 0 1 6.4-6.4Z" +
            "M12 6.5l-5.2 5.9h3.1v5.2h4.2v-5.2h3.1Z",
    )
}

internal val OperationsQuickProjectsIcon: ImageVector by lazy {
    buildOperationsQuickIcon(
        name = "OperationsQuickProjects",
        pathData = "M8.8 2.4h6.4a6.4 6.4 0 0 1 6.4 6.4v6.4a6.4 6.4 0 0 1-6.4 6.4H8.8" +
            "a6.4 6.4 0 0 1-6.4-6.4V8.8a6.4 6.4 0 0 1 6.4-6.4Z" +
            "M4.2 7.4a2.2 2.2 0 0 1 2.2-2.2h2.9a2 2 0 0 1 1.6.8l1.1 1.5h5.6" +
            "a2.2 2.2 0 0 1 2.2 2.2v7a2.2 2.2 0 0 1-2.2 2.2H6.4a2.2 2.2 0 0 1-2.2-2.2Z",
    )
}

internal val OperationsQuickRegistryIcon: ImageVector by lazy {
    buildOperationsQuickIcon(
        name = "OperationsQuickRegistry",
        pathData = "M8.8 2.4h6.4a6.4 6.4 0 0 1 6.4 6.4v6.4a6.4 6.4 0 0 1-6.4 6.4H8.8" +
            "a6.4 6.4 0 0 1-6.4-6.4V8.8a6.4 6.4 0 0 1 6.4-6.4Z" +
            "M12 4.6 18.2 8.1 12 11.6 5.8 8.1Z" +
            "M5.8 9.9 12 13.4 18.2 9.9 18.2 12 12 15.5 5.8 12Z" +
            "M5.8 13.6 12 17.1 18.2 13.6 18.2 15.7 12 19.2 5.8 15.7Z",
    )
}

internal val OperationsQuickEnvIcon: ImageVector by lazy {
    buildOperationsQuickIcon(
        name = "OperationsQuickEnv",
        pathData = "M8.8 2.4h6.4a6.4 6.4 0 0 1 6.4 6.4v6.4a6.4 6.4 0 0 1-6.4 6.4H8.8" +
            "a6.4 6.4 0 0 1-6.4-6.4V8.8a6.4 6.4 0 0 1 6.4-6.4Z" +
            "M5.75 7.85H9.25A0.95 0.95 0 0 1 9.25 9.75H5.75A0.95 0.95 0 0 1 5.75 7.85Z" +
            "M11.05 8.8a2.35 2.35 0 1 0 4.7 0 2.35 2.35 0 1 0-4.7 0Z" +
            "M17.7 7.85H18.25A0.95 0.95 0 0 1 18.25 9.75H17.7A0.95 0.95 0 0 1 17.7 7.85Z" +
            "M5.75 14.25H6.45A0.95 0.95 0 0 1 6.45 16.15H5.75A0.95 0.95 0 0 1 5.75 14.25Z" +
            "M8.25 15.2a2.35 2.35 0 1 0 4.7 0 2.35 2.35 0 1 0-4.7 0Z" +
            "M14.75 14.25H18.25A0.95 0.95 0 0 1 18.25 16.15H14.75A0.95 0.95 0 0 1 14.75 14.25Z",
    )
}

private fun buildOperationsQuickIcon(name: String, pathData: String): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        addPath(
            pathData = PathParser().parsePathString(pathData).toNodes(),
            pathFillType = PathFillType.EvenOdd,
            fill = SolidColor(Color.Black),
        )
    }.build()
