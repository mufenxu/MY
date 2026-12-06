package cn.pxyb.mycontrol.ui.feature.pickup

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imeAnimationSource
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import cn.pxyb.mycontrol.ui.components.filter.AppSegmentedControl
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppPageHorizontalPadding
import cn.pxyb.mycontrol.ui.components.layout.AppPageTopSpacing
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage

internal enum class PickupIdentityProvider(
    val label: String,
    val entryUrl: String,
    private val navigationDomains: Set<String>,
) {
    Taobao(
        "淘宝",
        "https://pages-fast.m.taobao.com/wow/z/uniapp/1011717/last-mile-fe/end-collect-platform/identity-code",
        setOf("taobao.com", "tmall.com", "alipay.com", "cainiao.com", "alibaba.com"),
    ),
    Pinduoduo(
        "拼多多",
        "https://m.pinduoduo.net/mdkd/package?tab=ID_CODE",
        setOf("m.pinduoduo.net"),
    );

    fun allowsNavigation(uri: Uri): Boolean {
        val host = uri.host?.lowercase() ?: return false
        return uri.scheme == "https" && (uri.port == -1 || uri.port == 443) &&
            navigationDomains.any { host == it || host.endsWith(".$it") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PickupIdentityCodeScreen(
    onBack: () -> Unit,
    onRefresh: (PickupIdentityProvider) -> Unit,
    onOpenPinduoduo: () -> Unit,
    webContent: @Composable (PickupIdentityProvider) -> Unit,
) {
    var provider by rememberSaveable { mutableStateOf(PickupIdentityProvider.Taobao) }
    AppSubPage(
        title = "取件身份码",
        onBack = onBack,
        contentPadding = PaddingValues(),
        modifier = Modifier.statusBarsPadding()
            .navigationBarsPadding()
            .windowInsetsPadding(WindowInsets.imeAnimationSource),
        actions = {
            if (provider == PickupIdentityProvider.Pinduoduo) {
                AppHeaderIconButton(Icons.AutoMirrored.Outlined.OpenInNew, "在拼多多 App 打开", onClick = onOpenPinduoduo)
            }
            AppHeaderIconButton(Icons.Outlined.Refresh, "刷新取件身份码", onClick = { onRefresh(provider) })
        },
        body = { topContentPadding ->
            Column(Modifier.fillMaxSize().padding(top = topContentPadding)) {
                AppSegmentedControl(
                    options = PickupIdentityProvider.entries,
                    selected = provider,
                    onSelect = { provider = it },
                    label = { it.label },
                    modifier = Modifier.padding(
                        horizontal = AppPageHorizontalPadding,
                        vertical = AppPageTopSpacing,
                    ),
                )
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    webContent(provider)
                }
            }
        },
    )
}
