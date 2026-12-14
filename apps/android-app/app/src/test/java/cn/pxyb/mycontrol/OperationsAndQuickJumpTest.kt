package cn.pxyb.mycontrol

import cn.pxyb.mycontrol.data.OverviewData
import cn.pxyb.mycontrol.data.ServiceInfo
import cn.pxyb.mycontrol.ui.feature.operations.computeOperationsHealthRate
import cn.pxyb.mycontrol.ui.feature.operations.selectOperationsPreviewServices
import cn.pxyb.mycontrol.ui.navigation.AppRoute
import cn.pxyb.mycontrol.ui.navigation.MainTab
import cn.pxyb.mycontrol.ui.navigation.filterQuickJumpEntries
import cn.pxyb.mycontrol.ui.navigation.parentRouteForSubScreen
import cn.pxyb.mycontrol.ui.navigation.quickJumpCatalog
import cn.pxyb.mycontrol.ui.navigation.recordRecentQuickJump
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OperationsAndQuickJumpTest {
    private fun service(id: String, name: String, state: String) = ServiceInfo(
        id = id,
        name = name,
        category = "core",
        state = state,
        latencyMs = 24L,
        httpStatus = 200,
        adminUrl = null,
    )

    @Test
    fun healthRateIgnoresUnmonitoredServices() {
        assertEquals(0f, computeOperationsHealthRate(null), 0.0001f)
        val overview = OverviewData(
            services = listOf(
                service("s1", "A", "healthy"),
                service("s2", "B", "healthy"),
                service("s3", "C", "unhealthy"),
                service("s4", "D", "unmonitored"),
            ),
            incidents = emptyList(),
            audits = emptyList(),
            refreshedAt = null,
        )
        assertEquals(2f / 3f, computeOperationsHealthRate(overview), 0.001f)
    }

    @Test
    fun previewServicesPrioritizeIssuesAndNeverDropUnhealthy() {
        val mixed = listOf(
            service("h1", "Alpha", "healthy"),
            service("h2", "Beta", "healthy"),
            service("h3", "Gamma", "healthy"),
            service("h4", "Delta", "healthy"),
            service("e1", "Zeta", "unhealthy"),
            service("u1", "Other", "unmonitored"),
        )
        val preview = selectOperationsPreviewServices(mixed, limit = 4)
        assertEquals(4, preview.size)
        assertEquals("e1", preview.first().id)

        val manyIssues = (1..6).map { service("err-$it", "Err$it", "unhealthy") } +
            listOf(service("ok-1", "Ok1", "healthy"))
        val allIssuesKept = selectOperationsPreviewServices(manyIssues, limit = 4)
        assertEquals(6, allIssuesKept.size)
        assertTrue(allIssuesKept.all { it.state == "unhealthy" })
    }

    @Test
    fun quickJumpFiltersByTabAndSearchesAcrossAllTabs() {
        val opsOnly = filterQuickJumpEntries(quickJumpCatalog, MainTab.Operations, "")
        assertTrue(opsOnly.isNotEmpty())
        assertTrue(opsOnly.all { it.group == MainTab.Operations })

        // 即便当前选中了“状态”Tab，输入“水控”也能跨全模块搜到“宿舍水控”
        val crossTabMatch = filterQuickJumpEntries(quickJumpCatalog, MainTab.Operations, "水控")
        assertTrue(crossTabMatch.any { it.route == AppRoute.CampusWaterValve })

        val multiToken = filterQuickJumpEntries(quickJumpCatalog, null, "acr 镜像")
        assertTrue(multiToken.any { it.route == AppRoute.RegistryImages })
    }

    @Test
    fun recentQuickJumpDeduplicatesAndCapsLength() {
        var recent = emptyList<String>()
        recent = recordRecentQuickJump(recent, AppRoute.AndroidReleases, maxSize = 3)
        recent = recordRecentQuickJump(recent, AppRoute.RegistryImages, maxSize = 3)
        recent = recordRecentQuickJump(recent, AppRoute.EnvReference, maxSize = 3)
        recent = recordRecentQuickJump(recent, AppRoute.AndroidReleases, maxSize = 3)
        assertEquals(
            listOf(AppRoute.AndroidReleases, AppRoute.EnvReference, AppRoute.RegistryImages),
            recent,
        )
        recent = recordRecentQuickJump(recent, AppRoute.GitHubProjects, maxSize = 3)
        assertEquals(
            listOf(AppRoute.GitHubProjects, AppRoute.AndroidReleases, AppRoute.EnvReference),
            recent,
        )
    }

    @Test
    fun engineeringRoutesReturnToOperationsUnlessEnteredFromProjects() {
        assertEquals(
            AppRoute.Operations,
            parentRouteForSubScreen(AppRoute.AndroidReleases, AppRoute.Operations),
        )
        assertEquals(
            AppRoute.Operations,
            parentRouteForSubScreen(AppRoute.GitHubProjects, null),
        )
        assertEquals(
            AppRoute.Projects,
            parentRouteForSubScreen(AppRoute.RegistryImages, AppRoute.Projects),
        )
    }
}
