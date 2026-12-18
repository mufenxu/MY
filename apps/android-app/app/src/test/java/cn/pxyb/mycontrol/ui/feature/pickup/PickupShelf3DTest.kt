package cn.pxyb.mycontrol.ui.feature.pickup

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 锁定取件身份码 3D 写实微缩沙盘的核心几何、寻路与拾取不变量，
 * 直接基于仓库内真实的 4 个驿站（129 个货架）布局资产做全量回归校验。
 */
class PickupShelf3DTest {

    private fun loadRealLayouts(): Map<Int, PickupShelfLayout> {
        val candidates = listOf(
            File("src/main/assets/pickup-shelves.json"),
            File("app/src/main/assets/pickup-shelves.json"),
            File("apps/android-app/app/src/main/assets/pickup-shelves.json"),
        )
        val asset = candidates.firstOrNull { it.isFile }
            ?: error("无法定位 pickup-shelves.json，当前工作目录：${File(".").absolutePath}")
        return parsePickupShelfLayoutsJson(asset.readText())
    }

    private fun testPalette(darkTheme: Boolean): PickupShelf3DPalette = PickupShelf3DPalette.fromTheme(
        colors = if (darkTheme) darkColorScheme() else lightColorScheme(),
        darkTheme = darkTheme,
        stationBrand = if (darkTheme) ColorTokens.BlueDark.foreground else ColorTokens.BlueLight.foreground,
        blue = if (darkTheme) ColorTokens.BlueDark else ColorTokens.BlueLight,
        green = if (darkTheme) ColorTokens.GreenDark else ColorTokens.GreenLight,
        amber = if (darkTheme) ColorTokens.AmberDark else ColorTokens.AmberLight,
        orange = if (darkTheme) ColorTokens.OrangeDark else ColorTokens.OrangeLight,
        sky = if (darkTheme) ColorTokens.SkyDark else ColorTokens.SkyLight,
    )

    @Test
    fun `四个真实驿站凹多边形地板耳切三角化面积守恒且法线朝上`() {
        val layouts = loadRealLayouts()
        assertEquals(setOf(2, 3, 4, 5), layouts.keys)

        layouts.forEach { (stationId, layout) ->
            val parsed = ParsedShelf3DLayout(layout)
            val tri = triangulateXZ(parsed.wallCentered)
            assertEquals("驿站 $stationId 三角形数量应为 n - 2", parsed.wallCentered.size - 2, tri.triangles.size)

            val expectedArea = abs(polySignedAreaXZ(parsed.wallCentered))
            var triAreaSum = 0f
            for ((a, b, c) in tri.triangles) {
                val cross = (b.x - a.x) * (c.z - b.z) - (b.z - a.z) * (c.x - b.x)
                assertTrue("驿站 $stationId 存在倒置法线三角形 (cross=$cross)", cross < -1e-4f)
                triAreaSum += abs(cross) * 0.5f
            }
            assertEquals("驿站 $stationId 三角化面积应守恒", expectedArea, triAreaSum, 1e-2f)
        }
    }

    @Test
    fun `全部129个真实货架的进店取件与出库A星路线均可达`() {
        val layouts = loadRealLayouts()
        var totalShelves = 0

        layouts.forEach { (stationId, layout) ->
            val parsed = ParsedShelf3DLayout(layout)
            val shelves = parsed.regions.filter { it.region.kind == PickupShelfKind.Shelf }
            totalShelves += shelves.size

            for (shelf in shelves) {
                val route = parsed.computeRoute(shelf)
                assertTrue(
                    "驿站 $stationId 货架 ${shelf.region.name} 未规划出进店路径",
                    route.toShelf.size >= 2 && route.toShelfMeters >= 2,
                )
                assertTrue(
                    "驿站 $stationId 货架 ${shelf.region.name} 未规划出出库路径",
                    route.toCounter.size >= 2 && route.toCounterMeters >= 2,
                )
                val ribbonIn = buildRouteRibbonMesh3D(route.toShelf, 0.085f, 0.34f, Rgb3(0.2f, 0.5f, 0.9f), 0.95f)
                val ribbonOut = buildRouteRibbonMesh3D(route.toCounter, 0.072f, 0.26f, Rgb3(0.1f, 0.7f, 0.5f), 0.90f)
                assertNotNull(ribbonIn)
                assertNotNull(ribbonOut)
                assertTrue(ribbonIn!!.vertexCount >= 6)
                assertTrue(ribbonOut!!.vertexCount >= 6)
            }
        }
        assertEquals(129, totalShelves)
    }

    @Test
    fun `方案A写实沙盘在浅色与深色主题下生成的3D网格合法且无NaN`() {
        val layouts = loadRealLayouts()
        for (dark in listOf(false, true)) {
            val palette = testPalette(dark)
            layouts.forEach { (stationId, layout) ->
                val parsed = ParsedShelf3DLayout(layout)
                val scene = buildDioramaScene3D(parsed, palette)

                assertValidMesh("驿站$stationId 不透明主体", scene.opaque)
                assertValidMesh("驿站$stationId 玻璃半透层", scene.glass)
                assertTrue("驿站 $stationId 应包含动态剖切墙体分段", scene.wallSegments.isNotEmpty())
                for (seg in scene.wallSegments) {
                    assertValidMesh("驿站$stationId 墙体分段", seg.mesh)
                    val nLen = hypot(seg.normalX, seg.normalZ)
                    assertEquals("墙体外法线应为单位向量", 1f, nLen, 1e-3f)
                }

                val shelfCount = parsed.regions.count { it.region.kind == PickupShelfKind.Shelf }
                assertEquals("驿站 $stationId 可拾取货架数量应一致", shelfCount, scene.pickables.size)
                for (pk in scene.pickables) {
                    assertTrue(pk.max.x > pk.min.x)
                    assertTrue(pk.max.y > pk.min.y)
                    assertTrue(pk.max.z > pk.min.z)
                }

                val pulse = buildPulseQuadMesh3D(0f, 0f, 1.4f, palette.accent, 0.9f)
                assertEquals(6, pulse.vertexCount)
                assertTrue(pulse.positions.all { it.isFinite() })
            }
        }
    }

    @Test
    fun `轨道相机阻尼过渡与3D射线拾取能准确命中目标货架`() {
        val layouts = loadRealLayouts()
        val parsed = ParsedShelf3DLayout(layouts.getValue(2))
        val scene = buildDioramaScene3D(parsed, testPalette(darkTheme = false))
        val door = parsed.regions.first { it.region.kind == PickupShelfKind.Door }
        val targetShelf = scene.pickables.first()

        val camera = ShelfOrbitCamera(parsed.span)
        camera.applyPreset(ShelfCameraPreset.Isometric, door, instant = true)
        assertFalse(camera.isMoving())

        // 切换到俯视预设并验证阻尼平滑推进
        camera.applyPreset(ShelfCameraPreset.TopDown, door, instant = false)
        assertTrue(camera.isMoving())
        repeat(80) { camera.step(0.016f, reduceMotion = false) }
        assertFalse("80 帧阻尼插值后应已稳定到位", camera.isMoving())

        // 聚焦到目标货架，分别在竖屏卡片(0.86)与手机全屏(0.48)比例下校验投影和射线拾取均能准确命中
        camera.focusOn(targetShelf.region, instant = true)
        assertTrue("聚焦特写距离应明显近于全景默认距离", camera.dist < camera.baseDist * 0.72f)

        val center3D = Vec3(
            (targetShelf.min.x + targetShelf.max.x) * 0.5f,
            (targetShelf.min.y + targetShelf.max.y) * 0.5f,
            (targetShelf.min.z + targetShelf.max.z) * 0.5f,
        )
        for ((w, h) in listOf(1080f to 1250f, 1080f to 2250f)) {
            val (vp, _) = camera.buildViewProj(aspect = w / h)
            val invVp = Mat4.invert(vp)
            val projected = projectToScreen(vp, center3D, w, h)
            assertNotNull("聚焦后的货架中心应位于 ${w.toInt()}x${h.toInt()} 视口内", projected)
            val picked = pickShelfByRay(invVp, scene.pickables, projected!!.x, projected.y, w, h)
            assertEquals(targetShelf.region.region.id, picked?.region?.id)
        }
    }

    private fun assertValidMesh(label: String, mesh: MeshData3D) {
        assertTrue("$label 应包含至少一个三角形", mesh.vertexCount >= 3 && mesh.vertexCount % 3 == 0)
        assertEquals(mesh.vertexCount * 3, mesh.positions.size)
        assertEquals(mesh.vertexCount * 3, mesh.normals.size)
        assertEquals(mesh.vertexCount * 3, mesh.colors.size)
        assertEquals(mesh.vertexCount * 4, mesh.metas.size)
        assertTrue("$label positions 包含非有限浮点值", mesh.positions.all { it.isFinite() })
        assertTrue("$label normals 包含非有限浮点值", mesh.normals.all { it.isFinite() })
        assertTrue("$label colors 包含非有限浮点值", mesh.colors.all { it.isFinite() })
        assertTrue("$label metas 包含非有限浮点值", mesh.metas.all { it.isFinite() })
    }
}
