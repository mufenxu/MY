package cn.pxyb.mycontrol.ui.components.navigation

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.filter.AppFilterBar

/**
 * 工程与运维子页同级切换项：在 Android 发版、GitHub、容器镜像、CT8 与环境变量之间平级直切。
 */
enum class EngineeringSection(val label: String) {
    AndroidReleases("Android 发版"),
    GitHubProjects("GitHub 项目"),
    RegistryImages("容器镜像"),
    Projects("CT8 与项目"),
    EnvReference("环境变量"),
}

/**
 * 工程子页顶部同级快切胶囊条：
 * 点击非当前项时平级替换当前页面，避免多级返回栈层层叠加。
 */
@Composable
fun EngineeringQuickSwitcher(
    current: EngineeringSection,
    onSelect: (EngineeringSection) -> Unit,
    modifier: Modifier = Modifier,
) {
    AppFilterBar(
        items = EngineeringSection.entries,
        selectedItem = current,
        onItemSelected = { target ->
            if (target != current) onSelect(target)
        },
        labelProvider = { it.label },
        contentPadding = PaddingValues(horizontal = 0.dp),
        modifier = modifier,
    )
}
