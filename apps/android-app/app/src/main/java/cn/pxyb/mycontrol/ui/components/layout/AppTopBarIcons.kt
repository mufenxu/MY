/*
 * Icon paths adapted from Lucide (https://lucide.dev).
 * Copyright (c) Lucide Contributors 2022. Portions are held by
 * Cole Bemis 2013-2022 as part of Feather (MIT).
 *
 * Permission to use, copy, modify, and/or distribute this software for any
 * purpose with or without fee is hereby granted, provided that the above
 * copyright notice and this permission notice appear in all copies.
 *
 * THE SOFTWARE IS PROVIDED "AS IS" AND THE AUTHOR DISCLAIMS ALL WARRANTIES
 * WITH REGARD TO THIS SOFTWARE INCLUDING ALL IMPLIED WARRANTIES OF
 * MERCHANTABILITY AND FITNESS. IN NO EVENT SHALL THE AUTHOR BE LIABLE FOR
 * ANY SPECIAL, DIRECT, INDIRECT, OR CONSEQUENTIAL DAMAGES OR ANY DAMAGES
 * WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR PROFITS, WHETHER IN AN
 * ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION, ARISING OUT OF
 * OR IN CONNECTION WITH THE USE OR PERFORMANCE OF THIS SOFTWARE.
 */
package cn.pxyb.mycontrol.ui.components.layout

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

internal fun buildAppTopBarIcon(icon: ImageVector, ink: Color, accent: Color): ImageVector? {
    val glyph = topBarGlyph(icon) ?: return null
    return ImageVector.Builder(
        name = "${icon.name}.LightFill",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = icon.autoMirror,
    ).apply {
        glyph.shade?.let {
            addPath(
                pathData = PathParser().parsePathString(it).toNodes(),
                fill = SolidColor(accent),
                fillAlpha = 0.29f * ink.alpha,
            )
        }
        glyph.outline?.let {
            addPath(
                pathData = PathParser().parsePathString(it).toNodes(),
                stroke = SolidColor(ink),
                strokeLineWidth = 1.95f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        glyph.solid?.let {
            addPath(pathData = PathParser().parsePathString(it).toNodes(), fill = SolidColor(ink))
        }
    }.build()
}

private data class TopBarGlyph(
    val outline: String? = null,
    val shade: String? = null,
    val solid: String? = null,
)

private const val SearchLens = "M3 11a8 8 0 1 0 16 0 8 8 0 1 0-16 0Z"
private const val AppsTile = "h2.4a2.3 2.3 0 0 1 2.3 2.3v2.4a2.3 2.3 0 0 1-2.3 2.3" +
    "h-2.4a2.3 2.3 0 0 1-2.3-2.3v-2.4a2.3 2.3 0 0 1 2.3-2.3Z"
private const val AppsShade = "M5.3 14" + AppsTile +
    "M16.1 2.9Q17.5 1.5 18.9 2.9L21.1 5.1Q22.5 6.5 21.1 7.9L18.9 10.1" +
    "Q17.5 11.5 16.1 10.1L13.9 7.9Q12.5 6.5 13.9 5.1Z"
private const val BellBody = "M3.262 15.326A1 1 0 0 0 4 17h16a1 1 0 0 0 .74-1.673" +
    "C19.41 13.956 18 12.499 18 8A6 6 0 0 0 6 8c0 4.499-1.411 5.956-2.738 7.326Z"
private const val CalendarFrame = "M5 4h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2Z"
private const val GlobeRim = "M2 12a10 10 0 1 0 20 0 10 10 0 1 0-20 0Z"
private const val SettingsCenter = "M9 12a3 3 0 1 0 6 0 3 3 0 1 0-6 0Z"
private const val FolderShape = "M6 14l1.5-2.9A2 2 0 0 1 9.24 10H20a2 2 0 0 1 1.94 2.5" +
    "l-1.54 6a2 2 0 0 1-1.95 1.5H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h3.9" +
    "a2 2 0 0 1 1.69.9l.81 1.2a2 2 0 0 0 1.67.9H18a2 2 0 0 1 2 2v2"
private const val QrFinders = "M4 3h3a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1Z" +
    "M17 3h3a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1h-3a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1Z" +
    "M4 16h3a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-3a1 1 0 0 1 1-1Z"
private const val ScanCorners = "M3 7V5a2 2 0 0 1 2-2h2 M17 3h2a2 2 0 0 1 2 2v2 " +
    "M21 17v2a2 2 0 0 1-2 2h-2 M7 21H5a2 2 0 0 1-2-2v-2"

private fun topBarGlyph(icon: ImageVector): TopBarGlyph? = when (icon) {
    Icons.Outlined.Apps -> TopBarGlyph(
        outline = "M5.3 3" + AppsTile + "M16.3 14" + AppsTile + AppsShade,
        shade = AppsShade,
    )
    Icons.Outlined.Search -> TopBarGlyph(SearchLens + "M21 21l-4.3-4.3", shade = SearchLens)
    Icons.Outlined.Notifications -> TopBarGlyph(BellBody + "M10.268 21a2 2 0 0 0 3.464 0", shade = BellBody)
    AppScanIcon -> TopBarGlyph(
        ScanCorners + " M17 12v4a1 1 0 0 1-1 1h-4 M17 8V7 M7 17h.01 " +
            "M8 7h3a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1V8a1 1 0 0 1 1-1Z",
    )
    Icons.AutoMirrored.Outlined.ArrowBack -> TopBarGlyph("M12 19l-7-7 7-7 M19 12H5")
    Icons.Outlined.MoreHoriz -> TopBarGlyph(
        solid = "M3 12a2 2 0 1 0 4 0 2 2 0 1 0-4 0Z " +
            "M10 12a2 2 0 1 0 4 0 2 2 0 1 0-4 0Z M17 12a2 2 0 1 0 4 0 2 2 0 1 0-4 0Z",
    )
    Icons.Outlined.MoreVert -> TopBarGlyph(
        solid = "M10 5a2 2 0 1 0 4 0 2 2 0 1 0-4 0Z " +
            "M10 12a2 2 0 1 0 4 0 2 2 0 1 0-4 0Z M10 19a2 2 0 1 0 4 0 2 2 0 1 0-4 0Z",
    )
    Icons.Outlined.Close -> TopBarGlyph("M18 6L6 18 M6 6l12 12")
    Icons.Outlined.DoneAll -> TopBarGlyph("M18 6L7 17l-5-5 M22 10l-7.5 7.5L13 16")
    Icons.Outlined.DeleteOutline -> TopBarGlyph(
        "M3 6h18 M19 6v14c0 1-1 2-2 2H7c-1 0-2-1-2-2V6 M8 6V4c0-1 1-2 2-2h4c1 0 2 1 2 2v2 " +
            "M10 11v6 M14 11v6",
    )
    Icons.Outlined.Refresh -> TopBarGlyph("M21 12a9 9 0 1 1-9-9c2.52 0 4.93 1 6.74 2.74L21 8 M21 3v5h-5")
    Icons.Outlined.CalendarMonth -> TopBarGlyph(
        CalendarFrame + "M8 2v4 M16 2v4 M3 10h18 M8 14h.01 M12 14h.01 M16 14h.01 M8 18h.01 M12 18h.01 M16 18h.01",
        shade = CalendarFrame,
    )
    Icons.Outlined.QrCode -> TopBarGlyph(
        QrFinders + "M21 16h-3a2 2 0 0 0-2 2v3 M21 21v.01 M12 7v3a2 2 0 0 1-2 2H7 " +
            "M3 12h.01 M12 3h.01 M12 16v.01 M16 12h1 M21 12v.01 M12 21v-1",
        solid = QrFinders,
    )
    Icons.Outlined.Public -> TopBarGlyph(
        GlobeRim + "M12 2a14.5 14.5 0 0 0 0 20 14.5 14.5 0 0 0 0-20 M2 12h20",
        shade = GlobeRim,
    )
    Icons.Outlined.Key -> TopBarGlyph(
        "M2.586 17.414A2 2 0 0 0 2 18.828V21a1 1 0 0 0 1 1h3a1 1 0 0 0 1-1v-1a1 1 0 0 1 1-1h1" +
            "a1 1 0 0 0 1-1v-1a1 1 0 0 1 1-1h.172a2 2 0 0 0 1.414-.586l.814-.814a6.5 6.5 0 1 0-4-4Z",
        solid = "M15 7.5a1.5 1.5 0 1 0 3 0 1.5 1.5 0 1 0-3 0Z",
    )
    Icons.Outlined.Add -> TopBarGlyph("M5 12h14 M12 5v14")
    Icons.Outlined.Tune -> TopBarGlyph(
        "M21 4h-7 M10 4H3 M21 12h-9 M8 12H3 M21 20h-5 M12 20H3 M14 2v4 M8 10v4 M16 18v4",
    )
    Icons.Outlined.Settings -> TopBarGlyph(
        "M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08" +
            "a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51" +
            "a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08" +
            "a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18" +
            "a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39" +
            "a2 2 0 0 0-.73-2.73l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09" +
            "a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08a2 2 0 0 1-2 0l-.43-.25" +
            "a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2Z" + SettingsCenter,
        shade = SettingsCenter,
    )
    Icons.Outlined.Edit -> TopBarGlyph(
        "M21.174 6.812a1 1 0 0 0-3.986-3.987L3.842 16.174a2 2 0 0 0-.5.83" +
            "l-1.321 4.352a.5.5 0 0 0 .623.622l4.353-1.32a2 2 0 0 0 .83-.497Z M15 5l4 4",
    )
    Icons.Outlined.FolderOpen -> TopBarGlyph(FolderShape, shade = FolderShape)
    Icons.Outlined.CloudDownload -> TopBarGlyph(
        "M20 16.6a4.5 4.5 0 0 0-2.5-8.2h-1.1a6.3 6.3 0 1 0-12.5 1.3A3.8 3.8 0 0 0 5.5 17H7 " +
            "M12 12v10 M8 18l4 4 4-4",
    )
    Icons.Outlined.FileDownload -> TopBarGlyph(
        "M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7Z M14 2v4a2 2 0 0 0 2 2h4 M12 18v-6 M9 15l3 3 3-3",
    )
    else -> null
}
