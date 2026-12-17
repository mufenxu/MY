package cn.pxyb.mycontrol.ui.feature.pickup

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.R
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.display.AppDivider
import cn.pxyb.mycontrol.ui.components.display.AppStatusBadge
import cn.pxyb.mycontrol.ui.components.display.AppStatusSemantic
import cn.pxyb.mycontrol.ui.components.feedback.LocalAppFeedback
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.delay
import org.json.JSONObject

private data class PickupStation(
    val id: Int,
    val name: String,
    @DrawableRes val icon: Int,
    val carriers: String,
    val carrierIcons: List<Int>,
    val opensAt: LocalTime,
    val closesAt: LocalTime,
    val appName: String,
    val packageName: String,
    val identityLink: Uri,
)

private val campusTimeZone = ZoneId.of("Asia/Shanghai")

// 营业时间和站点编号来自河地大几何地图的公开驿站列表。
private val pickupStations = listOf(
    PickupStation(
        id = 2,
        name = "菜鸟驿站",
        icon = R.drawable.pickup_cainiao,
        carriers = "申通、邮政",
        carrierIcons = listOf(R.drawable.pickup_carrier_sto, R.drawable.pickup_carrier_ems),
        opensAt = LocalTime.of(8, 0),
        closesAt = LocalTime.of(20, 30),
        appName = "淘宝",
        packageName = "com.taobao.taobao",
        identityLink = Uri.parse("tbopen://m.taobao.com/tbopen/index.html").buildUpon()
            .appendQueryParameter(
                "h5Url",
                "https://pages-fast.m.taobao.com/wow/z/uniapp/1100333/last-mile-fe/m-end-school-tab/home" +
                    "?forceThemis=true&skeleton=true&stationCode=1167066&from=XY&source=ST_SCAN",
            )
            .appendQueryParameter("action", "ali.open.nav")
            .appendQueryParameter("module", "h5")
            .build(),
    ),
    PickupStation(
        id = 3,
        name = "多多驿站",
        icon = R.drawable.pickup_pinduoduo,
        carriers = "极兔、中通、韵达、圆通",
        carrierIcons = listOf(
            R.drawable.pickup_carrier_jt,
            R.drawable.pickup_carrier_zto,
            R.drawable.pickup_carrier_yunda,
            R.drawable.pickup_carrier_yto,
        ),
        opensAt = LocalTime.of(8, 30),
        closesAt = LocalTime.of(21, 0),
        appName = "拼多多",
        packageName = "com.xunmeng.pinduoduo",
        identityLink = Uri.parse("pinduoduo://com.xunmeng.pinduoduo/mdkd/package?station_code=A088716769&tab=ID_CODE"),
    ),
    PickupStation(
        id = 4,
        name = "顺丰快递",
        icon = R.drawable.pickup_sf,
        carriers = "顺丰",
        carrierIcons = listOf(R.drawable.pickup_carrier_sf),
        opensAt = LocalTime.of(8, 30),
        closesAt = LocalTime.of(21, 0),
        appName = "支付宝",
        packageName = "com.eg.android.AlipayGphone",
        identityLink = Uri.parse("alipays://platformapi/startapp").buildUpon()
            .appendQueryParameter("appId", "2021002184606135")
            .appendQueryParameter("page", "pages/index/index")
            .build(),
    ),
    PickupStation(
        id = 5,
        name = "京东快递",
        icon = R.drawable.pickup_jd,
        carriers = "京东",
        carrierIcons = listOf(R.drawable.pickup_carrier_jd),
        opensAt = LocalTime.of(9, 0),
        closesAt = LocalTime.of(21, 0),
        appName = "京东",
        packageName = "com.jingdong.app.mall",
        identityLink = Uri.parse("openapp.jdmobile://virtual").buildUpon()
            .appendQueryParameter(
                "params",
                JSONObject()
                    .put("category", "jump")
                    .put("des", "m")
                    .put("sourceType", "babel")
                    .put("sourceValue", "babel-act")
                    .put("url", "https://convenient-h5.jd.com/identityCode?channel=xueshengjirukou")
                    .toString(),
            )
            .build(),
    ),
)

@Composable
internal fun PickupIdentityCodeScreen(contentPadding: PaddingValues, onBack: () -> Unit) {
    val context = LocalContext.current
    val feedback = LocalAppFeedback.current
    var stationId by rememberSaveable { mutableIntStateOf(pickupStations.first().id) }
    val station = pickupStations.first { it.id == stationId }
    val layouts by rememberPickupShelfLayouts()
    val campusTime by produceState(initialValue = LocalTime.now(campusTimeZone)) {
        while (true) {
            value = LocalTime.now(campusTimeZone)
            delay(60_000L - System.currentTimeMillis().mod(60_000L))
        }
    }
    AppSubPage(
        title = "取件身份码",
        onBack = onBack,
        contentPadding = contentPadding,
    ) {
        item(key = "pickup-stations") {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PickupStationSelector(stationId, onSelect = { stationId = it })
                    AppPanel {
                        PickupStationRow(station, campusTime) {
                            try {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, station.identityLink).setPackage(station.packageName),
                                )
                            } catch (_: ActivityNotFoundException) {
                                feedback.show("请安装或更新${station.appName}后再打开身份码。", error = true)
                            } catch (_: SecurityException) {
                                feedback.show("${station.appName}暂时无法打开此身份码页面。", error = true)
                            }
                        }
                        AppDivider()
                        val stationBrandColor = when (station.id) {
                            2 -> ColorTokens.Blue.foreground
                            4 -> ColorTokens.Amber.foreground
                            else -> ColorTokens.Red.foreground
                        }
                        key(station.id) {
                            PickupShelfMap(
                                stationName = station.name,
                                stationBrandColor = stationBrandColor,
                                layout = layouts?.get(station.id),
                                loading = layouts == null,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                    Text(
                        if (station.id == 4) "货架布局和营业时间参考河地大几何地图。顺丰身份码在支付宝小程序中打开。"
                        else "货架布局和营业时间参考河地大几何地图。",
                        modifier = Modifier.padding(horizontal = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun PickupStationSelector(stationId: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        pickupStations.forEach { station ->
            val selected = station.id == stationId
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 64.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(if (selected) colors.primaryContainer else colors.surface)
                    .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(station.id) })
                    .padding(horizontal = 2.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
                Image(
                    painter = painterResource(station.icon),
                    contentDescription = null,
                    modifier = Modifier.size(30.dp).clip(MaterialTheme.shapes.small),
                    contentScale = ContentScale.Crop,
                )
                Text(
                    station.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PickupStationRow(station: PickupStation, now: LocalTime, onOpen: () -> Unit) {
    val (status, semantic) = when {
        now < station.opensAt.minusMinutes(30) || now >= station.closesAt -> "已关闭" to AppStatusSemantic.Neutral
        now < station.opensAt -> "即将营业" to AppStatusSemantic.Warning
        now >= station.closesAt.minusMinutes(30) -> "即将关门" to AppStatusSemantic.Warning
        else -> "营业中" to AppStatusSemantic.Success
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    station.name,
                    modifier = Modifier.align(Alignment.CenterVertically),
                    style = MaterialTheme.typography.titleMedium,
                )
                AppStatusBadge(
                    status,
                    semantic,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
                Text(
                    "营业 ${station.opensAt}–${station.closesAt}",
                    modifier = Modifier.align(Alignment.CenterVertically),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    softWrap = false,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.align(Alignment.CenterVertically),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    station.carrierIcons.forEach { icon ->
                        Image(
                            painter = painterResource(icon),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp).clip(CircleShape),
                            contentScale = ContentScale.Crop,
                        )
                    }
                }
                Text(
                    station.carriers,
                    modifier = Modifier.align(Alignment.CenterVertically),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        AppSecondaryButton(
            text = "身份码",
            onClick = onOpen,
            modifier = Modifier.semantics { contentDescription = "在${station.appName}打开${station.name}身份码" },
            icon = Icons.Outlined.QrCode,
            compact = true,
        )
    }
}
