package cn.pxyb.mycontrol.ui.feature.pickup

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import cn.pxyb.mycontrol.ui.theme.AccentColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

internal data class Rgb3(val r: Float, val g: Float, val b: Float) {
    fun toArray(): FloatArray = floatArrayOf(r, g, b)
}

internal fun Color.toRgb3(): Rgb3 = Rgb3(red, green, blue)

/**
 * 方案 A（写实微缩沙盘）全套色板，所有颜色均从主题 ColorScheme 与 ColorTokens 派生，不硬编码十六进制色值。
 */
internal data class PickupShelf3DPalette(
    val bgTop: Rgb3,
    val bgBottom: Rgb3,
    val floor: Rgb3,
    val floorSide: Rgb3,
    val floorLine: Rgb3,
    val wall: Rgb3,
    val wallTop: Rgb3,
    val baseboard: Rgb3,
    val lamp: Rgb3,
    val frame: Rgb3,
    val board: Rgb3,
    val boardTrim: Rgb3,
    val deskBody: Rgb3,
    val deskTop: Rgb3,
    val monitorShell: Rgb3,
    val monitorScreen: Rgb3,
    val counterBody: Rgb3,
    val counterTop: Rgb3,
    val counterGlow: Rgb3,
    val doorFrame: Rgb3,
    val doorGlass: Rgb3,
    val doorMat: Rgb3,
    val doorSignBrand: Rgb3,
    val doorSignText: Rgb3,
    val parcels: List<Rgb3>,
    val tape: Rgb3,
    val labelPaper: Rgb3,
    val accent: Rgb3,
    val routeToShelf: Rgb3,
    val routeToCounter: Rgb3,
    val sunColor: Rgb3,
    val skyColor: Rgb3,
    val groundColor: Rgb3,
    val ambientMul: Float,
    val shadowStrength: Float,
) {
    companion object {
        fun fromTheme(
            colors: ColorScheme,
            darkTheme: Boolean,
            stationBrand: Color,
            blue: AccentColors,
            green: AccentColors,
            amber: AccentColors,
            orange: AccentColors,
            sky: AccentColors,
        ): PickupShelf3DPalette {
            val whiteLike = if (darkTheme) colors.onSurface else colors.surface
            val darkInk = if (darkTheme) colors.surfaceContainerLowest else colors.onSurface
            val warmCardboard1 = lerp(orange.border, orange.foreground, if (darkTheme) 0.42f else 0.36f)
            val warmCardboard2 = lerp(amber.border, orange.foreground, if (darkTheme) 0.50f else 0.46f)
            val warmCardboard3 = lerp(amber.border, whiteLike, if (darkTheme) 0.16f else 0.18f)
            val warmCardboard4 = lerp(orange.foreground, colors.surfaceVariant, if (darkTheme) 0.42f else 0.28f)
            val softBagLight = lerp(colors.surface, colors.surfaceContainerHighest, if (darkTheme) 0.65f else 0.12f)
            val softBagSky = lerp(sky.container, sky.border, if (darkTheme) 0.55f else 0.48f)

            return if (darkTheme) {
                PickupShelf3DPalette(
                    bgTop = lerp(colors.surfaceContainerLowest, colors.background, 0.45f).toRgb3(),
                    bgBottom = lerp(colors.background, colors.surfaceContainerHigh, 0.38f).toRgb3(),
                    floor = lerp(colors.surface, colors.surfaceContainerHighest, 0.42f).toRgb3(),
                    floorSide = lerp(colors.background, colors.surface, 0.55f).toRgb3(),
                    floorLine = lerp(colors.surfaceContainerHighest, colors.outline, 0.35f).toRgb3(),
                    wall = lerp(colors.surfaceContainerHigh, colors.outline, 0.38f).toRgb3(),
                    wallTop = lerp(colors.surfaceContainerHighest, colors.onSurfaceVariant, 0.28f).toRgb3(),
                    baseboard = lerp(colors.background, colors.surfaceContainerHigh, 0.65f).toRgb3(),
                    lamp = lerp(amber.container, colors.onSurface, 0.72f).toRgb3(),
                    frame = lerp(blue.border, colors.primary, 0.35f).toRgb3(),
                    board = lerp(colors.surfaceContainerHighest, colors.onSurfaceVariant, 0.42f).toRgb3(),
                    boardTrim = lerp(blue.border, blue.foreground, 0.55f).toRgb3(),
                    deskBody = lerp(orange.container, orange.border, 0.42f).toRgb3(),
                    deskTop = lerp(colors.surfaceContainerHighest, colors.onSurface, 0.42f).toRgb3(),
                    monitorShell = lerp(colors.surfaceContainerLowest, colors.surface, 0.5f).toRgb3(),
                    monitorScreen = lerp(sky.border, sky.foreground, 0.72f).toRgb3(),
                    counterBody = lerp(colors.surfaceContainerHigh, colors.outline, 0.18f).toRgb3(),
                    counterTop = lerp(colors.surfaceContainerHighest, colors.onSurface, 0.55f).toRgb3(),
                    counterGlow = green.foreground.toRgb3(),
                    doorFrame = lerp(colors.surfaceContainerHighest, colors.outline, 0.35f).toRgb3(),
                    doorGlass = lerp(sky.border, sky.foreground, 0.60f).toRgb3(),
                    doorMat = lerp(colors.surfaceContainerLow, colors.surfaceContainerHighest, 0.55f).toRgb3(),
                    doorSignBrand = lerp(stationBrand, colors.onSurface, 0.08f).toRgb3(),
                    doorSignText = colors.onSurface.toRgb3(),
                    parcels = listOf(
                        warmCardboard1.toRgb3(),
                        warmCardboard2.toRgb3(),
                        warmCardboard3.toRgb3(),
                        warmCardboard4.toRgb3(),
                        softBagLight.toRgb3(),
                        softBagSky.toRgb3(),
                    ),
                    tape = lerp(amber.border, colors.onSurface, 0.40f).toRgb3(),
                    labelPaper = colors.onSurface.toRgb3(),
                    accent = colors.primary.toRgb3(),
                    routeToShelf = blue.foreground.toRgb3(),
                    routeToCounter = green.foreground.toRgb3(),
                    sunColor = lerp(colors.onSurface, amber.foreground, 0.16f).toRgb3(),
                    skyColor = lerp(blue.container, blue.foreground, 0.45f).toRgb3(),
                    groundColor = lerp(colors.background, colors.surfaceContainerHigh, 0.45f).toRgb3(),
                    ambientMul = 0.62f,
                    shadowStrength = 0.46f,
                )
            } else {
                PickupShelf3DPalette(
                    bgTop = lerp(blue.container, colors.background, 0.42f).toRgb3(),
                    bgBottom = colors.background.toRgb3(),
                    floor = lerp(colors.surfaceContainerLow, colors.surfaceContainerHigh, 0.48f).toRgb3(),
                    floorSide = lerp(colors.surfaceContainerHighest, colors.outline, 0.25f).toRgb3(),
                    floorLine = lerp(colors.outlineVariant, colors.outline, 0.16f).toRgb3(),
                    wall = lerp(colors.surface, colors.surfaceContainerLow, 0.28f).toRgb3(),
                    wallTop = lerp(colors.surfaceContainerHigh, colors.outlineVariant, 0.55f).toRgb3(),
                    baseboard = lerp(colors.outline, colors.surfaceContainerHighest, 0.28f).toRgb3(),
                    lamp = lerp(colors.surface, amber.container, 0.55f).toRgb3(),
                    frame = lerp(colors.primary, darkInk, 0.34f).toRgb3(),
                    board = lerp(colors.surface, colors.surfaceContainerHigh, 0.58f).toRgb3(),
                    boardTrim = lerp(colors.primary, blue.foreground, 0.50f).toRgb3(),
                    deskBody = lerp(orange.foreground, amber.border, 0.38f).toRgb3(),
                    deskTop = lerp(colors.surface, colors.surfaceContainerLow, 0.35f).toRgb3(),
                    monitorShell = lerp(darkInk, colors.outline, 0.15f).toRgb3(),
                    monitorScreen = lerp(sky.border, sky.foreground, 0.52f).toRgb3(),
                    counterBody = lerp(colors.outline, darkInk, 0.28f).toRgb3(),
                    counterTop = lerp(colors.surface, colors.surfaceContainerLow, 0.40f).toRgb3(),
                    counterGlow = lerp(green.foreground, green.border, 0.18f).toRgb3(),
                    doorFrame = lerp(darkInk, colors.outline, 0.35f).toRgb3(),
                    doorGlass = lerp(sky.border, sky.foreground, 0.26f).toRgb3(),
                    doorMat = lerp(colors.outline, darkInk, 0.42f).toRgb3(),
                    doorSignBrand = stationBrand.toRgb3(),
                    doorSignText = colors.surface.toRgb3(),
                    parcels = listOf(
                        warmCardboard1.toRgb3(),
                        warmCardboard2.toRgb3(),
                        warmCardboard3.toRgb3(),
                        warmCardboard4.toRgb3(),
                        softBagLight.toRgb3(),
                        softBagSky.toRgb3(),
                    ),
                    tape = lerp(amber.container, amber.border, 0.58f).toRgb3(),
                    labelPaper = colors.surface.toRgb3(),
                    accent = colors.primary.toRgb3(),
                    routeToShelf = blue.foreground.toRgb3(),
                    routeToCounter = green.foreground.toRgb3(),
                    sunColor = lerp(colors.surface, amber.container, 0.18f).toRgb3(),
                    skyColor = lerp(blue.border, colors.surface, 0.28f).toRgb3(),
                    groundColor = lerp(colors.outline, colors.surfaceContainerHighest, 0.48f).toRgb3(),
                    ambientMul = 0.68f,
                    shadowStrength = 0.36f,
                )
            }
        }
    }
}

internal class MeshData3D(
    val positions: FloatArray,
    val normals: FloatArray,
    val colors: FloatArray,
    val metas: FloatArray,
) {
    val vertexCount: Int get() = positions.size / 3
}

internal class FxMeshData3D(
    val positions: FloatArray,
    val uvs: FloatArray,
    val colors: FloatArray,
) {
    val vertexCount: Int get() = positions.size / 3
}

internal class WallSegmentMesh3D(
    val mesh: MeshData3D,
    val normalX: Float,
    val normalZ: Float,
)

internal class DioramaSceneData3D(
    val opaque: MeshData3D,
    val glass: MeshData3D,
    val wallSegments: List<WallSegmentMesh3D>,
    val pickables: List<ShelfPickable3D>,
    val palette: PickupShelf3DPalette,
)

private class FloatList(initialCapacity: Int = 1024) {
    private var data = FloatArray(initialCapacity)
    var size: Int = 0
        private set

    fun add(v: Float) {
        if (size == data.size) {
            data = data.copyOf(data.size * 2)
        }
        data[size++] = v
    }

    fun add3(a: Float, b: Float, c: Float) {
        ensure(3)
        data[size++] = a
        data[size++] = b
        data[size++] = c
    }

    fun add4(a: Float, b: Float, c: Float, d: Float) {
        ensure(4)
        data[size++] = a
        data[size++] = b
        data[size++] = c
        data[size++] = d
    }

    private fun ensure(extra: Int) {
        val needed = size + extra
        if (needed > data.size) {
            var cap = data.size * 2
            while (cap < needed) cap *= 2
            data = data.copyOf(cap)
        }
    }

    fun toArray(): FloatArray = data.copyOf(size)
}

private class MeshBuilder3D(initialVerts: Int = 512) {
    private val pos = FloatList(initialVerts * 3)
    private val norm = FloatList(initialVerts * 3)
    private val col = FloatList(initialVerts * 3)
    private val meta = FloatList(initialVerts * 4)

    fun pushVert(
        px: Float,
        py: Float,
        pz: Float,
        nx: Float,
        ny: Float,
        nz: Float,
        c: Rgb3,
        spec: Float,
        emis: Float,
        regIdx: Int,
        matTag: Int,
    ) {
        pos.add3(px, py, pz)
        norm.add3(nx, ny, nz)
        col.add3(c.r, c.g, c.b)
        meta.add4(spec, emis, regIdx.toFloat(), matTag.toFloat())
    }

    fun addTri(
        a: Vec3,
        b: Vec3,
        c: Vec3,
        n: Vec3,
        color: Rgb3,
        spec: Float = 0.2f,
        emis: Float = 0f,
        regIdx: Int = -1,
        matTag: Int = 0,
    ) {
        pushVert(a.x, a.y, a.z, n.x, n.y, n.z, color, spec, emis, regIdx, matTag)
        pushVert(b.x, b.y, b.z, n.x, n.y, n.z, color, spec, emis, regIdx, matTag)
        pushVert(c.x, c.y, c.z, n.x, n.y, n.z, color, spec, emis, regIdx, matTag)
    }

    fun addQuad(
        a: Vec3,
        b: Vec3,
        c: Vec3,
        d: Vec3,
        n: Vec3,
        color: Rgb3,
        spec: Float = 0.2f,
        emis: Float = 0f,
        regIdx: Int = -1,
        matTag: Int = 0,
    ) {
        addTri(a, b, c, n, color, spec, emis, regIdx, matTag)
        addTri(a, c, d, n, color, spec, emis, regIdx, matTag)
    }

    fun addBox(
        cx: Float,
        cy: Float,
        cz: Float,
        sx: Float,
        sy: Float,
        sz: Float,
        color: Rgb3,
        rotY: Float = 0f,
        spec: Float = 0.25f,
        emis: Float = 0f,
        regIdx: Int = -1,
        matTag: Int = 0,
        colTop: Rgb3 = color,
        skipBottom: Boolean = false,
    ) {
        val hx = sx * 0.5f
        val hy = sy * 0.5f
        val hz = sz * 0.5f
        val c = cos(rotY)
        val s = sin(rotY)
        fun tf(lx: Float, ly: Float, lz: Float) = Vec3(cx + lx * c - lz * s, cy + ly, cz + lx * s + lz * c)
        fun tn(nx: Float, ny: Float, nz: Float) = Vec3(nx * c - nz * s, ny, nx * s + nz * c)

        val p000 = tf(-hx, -hy, -hz)
        val p100 = tf(hx, -hy, -hz)
        val p110 = tf(hx, hy, -hz)
        val p010 = tf(-hx, hy, -hz)
        val p001 = tf(-hx, -hy, hz)
        val p101 = tf(hx, -hy, hz)
        val p111 = tf(hx, hy, hz)
        val p011 = tf(-hx, hy, hz)

        // Top (+Y)
        addQuad(p010, p011, p111, p110, tn(0f, 1f, 0f), colTop, spec, emis, regIdx, matTag)
        // Bottom (-Y)
        if (!skipBottom) {
            addQuad(p000, p100, p101, p001, tn(0f, -1f, 0f), color, spec * 0.5f, emis, regIdx, matTag)
        }
        // Front (+Z)
        addQuad(p001, p101, p111, p011, tn(0f, 0f, 1f), color, spec, emis, regIdx, matTag)
        // Back (-Z)
        addQuad(p100, p000, p010, p110, tn(0f, 0f, -1f), color, spec, emis, regIdx, matTag)
        // Right (+X)
        addQuad(p101, p100, p110, p111, tn(1f, 0f, 0f), color, spec, emis, regIdx, matTag)
        // Left (-X)
        addQuad(p000, p001, p011, p010, tn(-1f, 0f, 0f), color, spec, emis, regIdx, matTag)
    }

    fun addCylinder(
        cx: Float,
        yBot: Float,
        cz: Float,
        radius: Float,
        height: Float,
        segments: Int,
        color: Rgb3,
        spec: Float = 0.5f,
    ) {
        val yTop = yBot + height
        val up = Vec3(0f, 1f, 0f)
        for (i in 0 until segments) {
            val a0 = (i.toDouble() / segments) * PI * 2.0
            val a1 = ((i + 1).toDouble() / segments) * PI * 2.0
            val c0 = cos(a0).toFloat()
            val s0 = sin(a0).toFloat()
            val c1 = cos(a1).toFloat()
            val s1 = sin(a1).toFloat()
            val b0 = Vec3(cx + c0 * radius, yBot, cz + s0 * radius)
            val b1 = Vec3(cx + c1 * radius, yBot, cz + s1 * radius)
            val t0 = Vec3(cx + c0 * radius, yTop, cz + s0 * radius)
            val t1 = Vec3(cx + c1 * radius, yTop, cz + s1 * radius)
            val mid = (a0 + a1) * 0.5
            val nm = Vec3(cos(mid).toFloat(), 0f, sin(mid).toFloat())
            addQuad(b1, b0, t0, t1, nm, color, spec)
            addTri(Vec3(cx, yTop, cz), t1, t0, up, color, spec)
        }
    }

    fun build(): MeshData3D = MeshData3D(pos.toArray(), norm.toArray(), col.toArray(), meta.toArray())
}

private class DeterministicRng(seed: Int) {
    private var state: Long = (seed.toLong() and 0xFFFF_FFFFL).let { if (it == 0L) 1L else it }

    fun nextFloat(): Float {
        state = (state * 1664525L + 1013904223L) and 0xFFFF_FFFFL
        return state.toFloat() / 4294967296f
    }
}

private fun fnv1aHash(text: String): Int {
    var h = 2166136261L
    for (ch in text) {
        h = h xor ch.code.toLong()
        h = (h * 16777619L) and 0xFFFF_FFFFL
    }
    return h.toInt()
}

private const val ShelfHeightDiorama = 1.92f
private const val WallHeightDiorama = 2.38f
private const val WallThicknessDiorama = 0.24f
private const val FloorSlabHeight = 0.46f

/**
 * 构建「方案 A · 写实微缩沙盘」完整 3D 几何体（不透明主体、半透明玻璃/光锥、动态剖切墙段与射线拾取盒）。
 */
internal fun buildDioramaScene3D(
    parsed: ParsedShelf3DLayout,
    palette: PickupShelf3DPalette,
): DioramaSceneData3D {
    val opaque = MeshBuilder3D(4096)
    val glass = MeshBuilder3D(256)
    val wallSegments = ArrayList<WallSegmentMesh3D>(12)
    val pickables = ArrayList<ShelfPickable3D>(parsed.regions.size)

    // 1. 凹多边形建筑地板 + 剖面厚底座
    val tri = triangulateXZ(parsed.wallCentered)
    val up = Vec3(0f, 1f, 0f)
    val down = Vec3(0f, -1f, 0f)
    for ((a, b, c) in tri.triangles) {
        opaque.addTri(Vec3(a.x, 0f, a.z), Vec3(b.x, 0f, b.z), Vec3(c.x, 0f, c.z), up, palette.floor, spec = 0.14f, matTag = 1)
        opaque.addTri(
            Vec3(a.x, -FloorSlabHeight, a.z),
            Vec3(c.x, -FloorSlabHeight, c.z),
            Vec3(b.x, -FloorSlabHeight, b.z),
            down,
            palette.floorSide,
            spec = 0.05f,
        )
    }
    val fPts = tri.orderedPoints
    for (i in fPts.indices) {
        val p = fPts[i]
        val q = fPts[(i + 1) % fPts.size]
        val dx = q.x - p.x
        val dz = q.z - p.z
        val len = hypot(dx, dz)
        if (len < 1e-4f) continue
        val n = Vec3(-dz / len, 0f, dx / len)
        opaque.addQuad(
            Vec3(p.x, -FloorSlabHeight, p.z),
            Vec3(q.x, -FloorSlabHeight, q.z),
            Vec3(q.x, 0f, q.z),
            Vec3(p.x, 0f, p.z),
            n,
            palette.floorSide,
            spec = 0.10f,
        )
    }

    // 2. 分段实体墙体（踢脚线 + 主墙 + 压边盖条 + 室内长墙壁灯条，支持智能近墙剖切）
    val rawWall = parsed.wallCentered
    val wallSign = if (polySignedAreaXZ(rawWall) > 0f) -1f else 1f
    for (i in 0 until rawWall.lastIndex) {
        val a = rawWall[i]
        val b = rawWall[i + 1]
        val dx = b.x - a.x
        val dz = b.z - a.z
        val len = hypot(dx, dz)
        if (len < 0.05f) continue
        val nx = (-dz / len) * wallSign
        val nz = (dx / len) * wallSign
        val midX = (a.x + b.x) * 0.5f + nx * (WallThicknessDiorama * 0.5f)
        val midZ = (a.z + b.z) * 0.5f + nz * (WallThicknessDiorama * 0.5f)
        val rotY = wallAngleY(dx, dz)

        val wb = MeshBuilder3D(128)
        val baseH = 0.16f
        wb.addBox(
            cx = midX, cy = baseH * 0.5f, cz = midZ,
            sx = len + WallThicknessDiorama, sy = baseH, sz = WallThicknessDiorama + 0.02f,
            color = palette.baseboard, rotY = rotY, spec = 0.22f, matTag = 3, skipBottom = true,
        )
        wb.addBox(
            cx = midX, cy = baseH + (WallHeightDiorama - baseH - 0.08f) * 0.5f, cz = midZ,
            sx = len + WallThicknessDiorama, sy = WallHeightDiorama - baseH - 0.08f, sz = WallThicknessDiorama,
            color = palette.wall, rotY = rotY, spec = 0.14f, matTag = 3, colTop = palette.wallTop, skipBottom = true,
        )
        wb.addBox(
            cx = midX, cy = WallHeightDiorama - 0.04f, cz = midZ,
            sx = len + WallThicknessDiorama + 0.04f, sy = 0.08f, sz = WallThicknessDiorama + 0.04f,
            color = palette.wallTop, rotY = rotY, spec = 0.35f, matTag = 3,
        )
        if (len >= 5f) {
            val lampCount = min(3, floor(len / 5.5f).toInt())
            for (k in 0 until lampCount) {
                val t = (k + 0.5f) / lampCount
                val lx = a.x + dx * t - nx * 0.04f
                val lz = a.z + dz * t - nz * 0.04f
                wb.addBox(
                    cx = lx, cy = WallHeightDiorama * 0.78f, cz = lz,
                    sx = 0.85f, sy = 0.06f, sz = 0.06f,
                    color = palette.lamp, rotY = rotY, spec = 0.55f, emis = 0.45f, matTag = 5,
                )
            }
        }
        wallSegments.add(WallSegmentMesh3D(wb.build(), nx, nz))
    }

    // 3. 区域建模：大门、出库点、前台、4 层钢制货架 + 多样真实快递包裹
    for (reg in parsed.regions) {
        when (reg.region.kind) {
            PickupShelfKind.Door -> buildDoorDiorama(opaque, glass, reg, palette)
            PickupShelfKind.Counter -> buildCounterDiorama(opaque, glass, reg, palette)
            PickupShelfKind.Desk -> buildDeskDiorama(opaque, reg, palette)
            PickupShelfKind.Shelf -> {
                val sx = max(0.54f, reg.lenX - 0.12f)
                val sz = max(0.54f, reg.lenZ - 0.12f)
                buildShelfRackDiorama(opaque, reg, sx, sz, palette)
                pickables.add(
                    ShelfPickable3D(
                        region = reg,
                        min = Vec3(reg.wx - sx * 0.55f, 0f, reg.wz - sz * 0.55f),
                        max = Vec3(reg.wx + sx * 0.55f, ShelfHeightDiorama + 0.36f, reg.wz + sz * 0.55f),
                        labelAnchor = Vec3(reg.wx, ShelfHeightDiorama + 0.36f, reg.wz),
                    ),
                )
            }
        }
    }

    return DioramaSceneData3D(
        opaque = opaque.build(),
        glass = glass.build(),
        wallSegments = wallSegments,
        pickables = pickables,
        palette = palette,
    )
}

private fun buildShelfRackDiorama(
    b: MeshBuilder3D,
    reg: ShelfRegion3D,
    sx: Float,
    sz: Float,
    pal: PickupShelf3DPalette,
) {
    val alongZ = sz >= sx
    val length = max(sx, sz)
    val depth = min(sx, sz)
    val postW = 0.072f
    val regIdx = reg.regIndex
    val pxOff = sx * 0.5f - postW * 0.5f
    val pzOff = sz * 0.5f - postW * 0.5f

    // 4 根冲孔钢制立柱 + 橡胶防滑垫片
    val corners = arrayOf(-pxOff to -pzOff, pxOff to -pzOff, -pxOff to pzOff, pxOff to pzOff)
    for ((ox, oz) in corners) {
        b.addBox(
            cx = reg.wx + ox, cy = 0.028f, cz = reg.wz + oz,
            sx = postW * 1.42f, sy = 0.056f, sz = postW * 1.42f,
            color = pal.baseboard, spec = 0.2f, regIdx = regIdx, matTag = 4, skipBottom = true,
        )
        b.addBox(
            cx = reg.wx + ox, cy = ShelfHeightDiorama * 0.5f, cz = reg.wz + oz,
            sx = postW, sy = ShelfHeightDiorama, sz = postW,
            color = pal.frame, spec = 0.55f, regIdx = regIdx, matTag = 4, skipBottom = true,
        )
    }

    // 两侧端头加强横撑
    val braceHeights = floatArrayOf(ShelfHeightDiorama * 0.33f, ShelfHeightDiorama * 0.67f, ShelfHeightDiorama - 0.045f)
    for (bh in braceHeights) {
        if (alongZ) {
            b.addBox(reg.wx, bh, reg.wz - pzOff, sx - postW, 0.042f, 0.038f, pal.frame, spec = 0.45f, regIdx = regIdx, matTag = 4)
            b.addBox(reg.wx, bh, reg.wz + pzOff, sx - postW, 0.042f, 0.038f, pal.frame, spec = 0.45f, regIdx = regIdx, matTag = 4)
        } else {
            b.addBox(reg.wx - pxOff, bh, reg.wz, 0.038f, 0.042f, sz - postW, pal.frame, spec = 0.45f, regIdx = regIdx, matTag = 4)
            b.addBox(reg.wx + pxOff, bh, reg.wz, 0.038f, 0.042f, sz - postW, pal.frame, spec = 0.45f, regIdx = regIdx, matTag = 4)
        }
    }

    // 4 层金属层板 + 前缘蓝色标签槽 + 真实快递包裹
    val levels = floatArrayOf(0.18f, 0.70f, 1.22f, 1.72f)
    val boardH = 0.064f
    val rng = DeterministicRng(fnv1aHash("${reg.region.id}_${reg.region.code}"))

    for (li in levels.indices) {
        val ly = levels[li]
        b.addBox(reg.wx, ly - boardH * 0.5f, reg.wz, sx - 0.02f, boardH, sz - 0.02f, pal.board, spec = 0.36f, regIdx = regIdx, matTag = 4)
        val trimThick = 0.032f
        if (alongZ) {
            b.addBox(reg.wx - sx * 0.5f + 0.012f, ly - boardH * 0.5f, reg.wz, trimThick, boardH * 0.88f, sz - postW * 1.5f, pal.boardTrim, spec = 0.48f, regIdx = regIdx, matTag = 4)
            b.addBox(reg.wx + sx * 0.5f - 0.012f, ly - boardH * 0.5f, reg.wz, trimThick, boardH * 0.88f, sz - postW * 1.5f, pal.boardTrim, spec = 0.48f, regIdx = regIdx, matTag = 4)
        } else {
            b.addBox(reg.wx, ly - boardH * 0.5f, reg.wz - sz * 0.5f + 0.012f, sx - postW * 1.5f, boardH * 0.88f, trimThick, pal.boardTrim, spec = 0.48f, regIdx = regIdx, matTag = 4)
            b.addBox(reg.wx, ly - boardH * 0.5f, reg.wz + sz * 0.5f - 0.012f, sx - postW * 1.5f, boardH * 0.88f, trimThick, pal.boardTrim, spec = 0.48f, regIdx = regIdx, matTag = 4)
        }

        val isTop = li == levels.lastIndex
        val maxParcelH = if (isTop) 0.28f else min(0.40f, (levels[li + 1] - ly) - 0.11f)
        val slotCount = max(1, (length * 1.5f).roundToInt())
        val usableLen = length - 0.16f
        val slotSpan = usableLen / slotCount

        for (si in 0 until slotCount) {
            val u = (si + 0.5f) / slotCount - 0.5f
            if (isTop && abs(u) < 0.22f && length < 2.5f) continue
            if (rng.nextFloat() < if (isTop) 0.26f else 0.12f) continue

            val pLen = slotSpan * (0.66f + rng.nextFloat() * 0.26f)
            val pDep = depth * (0.56f + rng.nextFloat() * 0.26f)
            val isSoftBag = rng.nextFloat() < 0.20f
            val pH = if (isSoftBag) {
                0.09f + rng.nextFloat() * 0.07f
            } else {
                min(maxParcelH, 0.17f + rng.nextFloat() * max(0.05f, maxParcelH - 0.14f))
            }

            val offsetAlong = u * usableLen + (rng.nextFloat() - 0.5f) * slotSpan * 0.10f
            val offsetAcross = (rng.nextFloat() - 0.5f) * (depth - pDep) * 0.45f
            val px = reg.wx + if (alongZ) offsetAcross else offsetAlong
            val pz = reg.wz + if (alongZ) offsetAlong else offsetAcross
            val psx = if (alongZ) pDep else pLen
            val psz = if (alongZ) pLen else pDep
            val rotY = (rng.nextFloat() - 0.5f) * 0.22f

            val colorIdx = if (isSoftBag) {
                4 + (rng.nextFloat() * 2f).toInt().coerceAtMost(1)
            } else {
                (rng.nextFloat() * 4f).toInt().coerceAtMost(3)
            }
            val pCol = pal.parcels[colorIdx % pal.parcels.size]
            b.addBox(
                cx = px, cy = ly + pH * 0.5f, cz = pz,
                sx = psx, sy = pH, sz = psz,
                color = pCol, rotY = rotY, spec = if (isSoftBag) 0.42f else 0.12f,
                regIdx = regIdx, matTag = if (isSoftBag) 0 else 2, skipBottom = true,
            )

            // 瓦楞纸箱顶部封箱胶带 + 白色快递面单
            if (!isSoftBag) {
                val tapeW = min(psx, psz) * 0.16f
                if (psx >= psz) {
                    b.addBox(px, ly + pH + 0.004f, pz, psx * 0.98f, 0.008f, tapeW, pal.tape, rotY = rotY, spec = 0.35f, regIdx = regIdx, skipBottom = true)
                } else {
                    b.addBox(px, ly + pH + 0.004f, pz, tapeW, 0.008f, psz * 0.98f, pal.tape, rotY = rotY, spec = 0.35f, regIdx = regIdx, skipBottom = true)
                }
                if (psx > 0.24f && psz > 0.24f) {
                    val cRot = cos(rotY)
                    val sRot = sin(rotY)
                    val lx = psx * 0.20f
                    val lz = psz * 0.18f
                    b.addBox(
                        cx = px + lx * cRot - lz * sRot,
                        cy = ly + pH + 0.007f,
                        cz = pz + lx * sRot + lz * cRot,
                        sx = psx * 0.28f, sy = 0.006f, sz = psz * 0.32f,
                        color = pal.labelPaper, rotY = rotY, spec = 0.15f, regIdx = regIdx, skipBottom = true,
                    )
                }
            }
        }
    }

    // 顶部立式编号牌支架与牌座
    b.addBox(reg.wx, ShelfHeightDiorama + 0.07f, reg.wz, 0.052f, 0.14f, 0.052f, pal.frame, spec = 0.5f, regIdx = regIdx)
    b.addBox(
        cx = reg.wx, cy = ShelfHeightDiorama + 0.16f, cz = reg.wz,
        sx = if (alongZ) 0.072f else 0.48f, sy = 0.16f, sz = if (alongZ) 0.48f else 0.072f,
        color = pal.boardTrim, spec = 0.35f, emis = 0.08f, regIdx = regIdx,
    )
}

private fun buildDoorDiorama(
    opaque: MeshBuilder3D,
    glass: MeshBuilder3D,
    reg: ShelfRegion3D,
    pal: PickupShelf3DPalette,
) {
    val w = reg.lenX
    val zEdge = reg.z1
    val doorH = 2.18f
    val frameW = 0.12f

    // 室外门口台阶平台
    opaque.addBox(reg.wx, -0.10f, zEdge + 0.54f, w + 0.72f, 0.20f, 0.96f, pal.floorSide, spec = 0.12f)
    opaque.addBox(reg.wx, 0.006f, zEdge + 0.52f, w + 0.64f, 0.02f, 0.88f, pal.floor, spec = 0.15f, skipBottom = true)
    // 欢迎防滑地垫 + 地面进入绿标
    opaque.addBox(reg.wx, 0.015f, reg.wz + 0.12f, w * 0.86f, 0.026f, 0.74f, pal.doorMat, spec = 0.05f, skipBottom = true)
    opaque.addBox(reg.wx, 0.022f, zEdge + 0.50f, w * 0.44f, 0.014f, 0.14f, pal.counterGlow, spec = 0.4f, emis = 0.18f, skipBottom = true)

    // 左右门柱 + 品牌灯箱门楣
    opaque.addBox(reg.x0 + frameW * 0.5f, doorH * 0.5f, zEdge, frameW, doorH, 0.22f, pal.doorFrame, spec = 0.5f)
    opaque.addBox(reg.x1 - frameW * 0.5f, doorH * 0.5f, zEdge, frameW, doorH, 0.22f, pal.doorFrame, spec = 0.5f)
    opaque.addBox(reg.wx, doorH + 0.14f, zEdge + 0.04f, w + 0.26f, 0.30f, 0.28f, pal.doorSignBrand, spec = 0.4f, emis = 0.18f)
    opaque.addBox(reg.wx, doorH + 0.14f, zEdge + 0.19f, w * 0.78f, 0.08f, 0.02f, pal.doorSignText, spec = 0.5f, emis = 0.60f, matTag = 5)

    // 半开迎客的双开磨砂玻璃门扇
    val leafW = min(0.82f, (w - frameW * 2f) * 0.36f)
    glass.addBox(
        cx = reg.x0 + frameW + leafW * 0.45f, cy = doorH * 0.48f, cz = zEdge - leafW * 0.35f,
        sx = leafW, sy = doorH * 0.92f, sz = 0.04f,
        color = pal.doorGlass, rotY = 0.55f, spec = 0.85f, emis = 0.05f, matTag = 5,
    )
    glass.addBox(
        cx = reg.x1 - frameW - leafW * 0.45f, cy = doorH * 0.48f, cz = zEdge - leafW * 0.35f,
        sx = leafW, sy = doorH * 0.92f, sz = 0.04f,
        color = pal.doorGlass, rotY = -0.55f, spec = 0.85f, emis = 0.05f, matTag = 5,
    )
}

private fun buildCounterDiorama(
    opaque: MeshBuilder3D,
    glass: MeshBuilder3D,
    reg: ShelfRegion3D,
    pal: PickupShelf3DPalette,
) {
    val sx = max(0.65f, reg.lenX - 0.16f)
    val sz = max(0.65f, reg.lenZ - 0.16f)
    val deskH = 0.78f
    opaque.addBox(reg.wx, deskH * 0.5f, reg.wz, sx * 0.92f, deskH, sz * 0.92f, pal.counterBody, spec = 0.30f, skipBottom = true)
    opaque.addBox(reg.wx, deskH + 0.03f, reg.wz, sx, 0.06f, sz, pal.counterTop, spec = 0.45f)
    opaque.addBox(reg.wx, deskH + 0.068f, reg.wz, sx * 0.56f, 0.014f, sz * 0.56f, pal.counterGlow, spec = 0.6f, emis = 0.52f, matTag = 5)
    // 高拍仪立杆与悬臂扫描头
    opaque.addCylinder(reg.wx, deskH + 0.06f, reg.wz - sz * 0.32f, 0.032f, 0.62f, 10, pal.doorFrame, spec = 0.6f)
    opaque.addBox(reg.wx, deskH + 0.68f, reg.wz - sz * 0.10f, 0.16f, 0.06f, sz * 0.52f, pal.doorFrame, spec = 0.55f)
    opaque.addBox(reg.wx, deskH + 0.64f, reg.wz + sz * 0.06f, 0.12f, 0.025f, 0.12f, pal.counterGlow, spec = 0.8f, emis = 0.85f, matTag = 5)
    // 半透明柔和扫描光区
    glass.addBox(reg.wx, deskH + 0.35f, reg.wz, sx * 0.40f, 0.54f, sz * 0.40f, pal.counterGlow, spec = 0.1f, emis = 0.65f, matTag = 5)
}

private fun buildDeskDiorama(
    opaque: MeshBuilder3D,
    reg: ShelfRegion3D,
    pal: PickupShelf3DPalette,
) {
    val sx = max(0.65f, reg.lenX - 0.12f)
    val sz = max(0.65f, reg.lenZ - 0.12f)
    val alongZ = sz >= sx
    val h = 0.88f
    opaque.addBox(reg.wx, h * 0.5f, reg.wz, sx * 0.90f, h, sz * 0.90f, pal.deskBody, spec = 0.25f, skipBottom = true)
    opaque.addBox(reg.wx, h + 0.035f, reg.wz, sx, 0.07f, sz, pal.deskTop, spec = 0.45f)
    opaque.addBox(
        cx = reg.wx + if (alongZ) sx * 0.36f else 0f,
        cy = h + 0.18f,
        cz = reg.wz + if (alongZ) 0f else sz * 0.36f,
        sx = if (alongZ) 0.12f else sx * 0.82f,
        sy = 0.22f,
        sz = if (alongZ) sz * 0.82f else 0.12f,
        color = pal.deskTop,
        spec = 0.35f,
    )
    // 台面电脑显示器
    val pcCount = max(1, min(2, floor(max(sx, sz) / 2.4f).toInt()))
    for (i in 0 until pcCount) {
        val frac = if (pcCount == 1) 0f else if (i == 0) -0.26f else 0.26f
        val cx = reg.wx + if (alongZ) -0.08f else frac * sx
        val cz = reg.wz + if (alongZ) frac * sz else -0.08f
        opaque.addBox(cx, h + 0.09f, cz, 0.18f, 0.04f, 0.18f, pal.doorFrame, spec = 0.5f)
        opaque.addBox(cx, h + 0.20f, cz, 0.05f, 0.20f, 0.05f, pal.doorFrame, spec = 0.5f)
        opaque.addBox(
            cx = cx, cy = h + 0.36f, cz = cz,
            sx = if (alongZ) 0.045f else 0.48f, sy = 0.30f, sz = if (alongZ) 0.48f else 0.045f,
            color = pal.monitorShell, spec = 0.6f,
        )
        opaque.addBox(
            cx = cx + if (alongZ) -0.026f else 0f, cy = h + 0.36f, cz = cz + if (alongZ) 0f else -0.026f,
            sx = if (alongZ) 0.01f else 0.42f, sy = 0.24f, sz = if (alongZ) 0.42f else 0.01f,
            color = pal.monitorScreen, spec = 0.9f, emis = 0.68f, matTag = 5,
        )
    }
    if (alongZ) {
        val slats = min(14, max(2, floor(sz * 2.5f).toInt()))
        for (i in 0 until slats) {
            val z = reg.wz - sz * 0.40f + (i.toFloat() / max(1, slats - 1)) * sz * 0.80f
            opaque.addBox(reg.wx + sx * 0.46f, h * 0.48f, z, 0.03f, h * 0.82f, 0.05f, pal.deskTop, spec = 0.2f)
        }
    }
}

/**
 * 构建 3D 悬浮流动导航丝带网格（A* 路线）。
 */
internal fun buildRouteRibbonMesh3D(
    points: List<Vec2XZ>,
    y: Float,
    width: Float,
    color: Rgb3,
    alpha: Float,
): FxMeshData3D? {
    if (points.size < 2) return null
    val pos = FloatList(points.size * 18)
    val uv = FloatList(points.size * 12)
    val col = FloatList(points.size * 24)

    class EdgeVert(val lx: Float, val lz: Float, val rx: Float, val rz: Float, val u: Float)
    val verts = ArrayList<EdgeVert>(points.size)
    var accLen = 0f
    for (i in points.indices) {
        val prev = points[max(0, i - 1)]
        val next = points[min(points.lastIndex, i + 1)]
        var tx = next.x - prev.x
        var tz = next.z - prev.z
        val len = hypot(tx, tz).coerceAtLeast(1e-4f)
        tx /= len
        tz /= len
        if (i > 0) {
            accLen += hypot(points[i].x - points[i - 1].x, points[i].z - points[i - 1].z)
        }
        val nx = -tz * (width * 0.5f)
        val nz = tx * (width * 0.5f)
        verts.add(EdgeVert(points[i].x + nx, points[i].z + nz, points[i].x - nx, points[i].z - nz, accLen))
    }

    fun push(x: Float, yy: Float, z: Float, u: Float, v: Float) {
        pos.add3(x, yy, z)
        uv.add(u)
        uv.add(v)
        col.add4(color.r, color.g, color.b, alpha)
    }

    for (i in 0 until verts.lastIndex) {
        val a = verts[i]
        val b = verts[i + 1]
        push(a.lx, y, a.lz, a.u, 0f)
        push(a.rx, y, a.rz, a.u, 1f)
        push(b.rx, y, b.rz, b.u, 1f)
        push(a.lx, y, a.lz, a.u, 0f)
        push(b.rx, y, b.rz, b.u, 1f)
        push(b.lx, y, b.lz, b.u, 0f)
    }
    return FxMeshData3D(pos.toArray(), uv.toArray(), col.toArray())
}

/**
 * 构建选中货架地面呼吸脉冲光环四边形。
 */
internal fun buildPulseQuadMesh3D(
    cx: Float,
    cz: Float,
    radius: Float,
    color: Rgb3,
    alpha: Float,
): FxMeshData3D {
    val y = 0.055f
    val pos = floatArrayOf(
        cx - radius, y, cz - radius,
        cx - radius, y, cz + radius,
        cx + radius, y, cz + radius,
        cx - radius, y, cz - radius,
        cx + radius, y, cz + radius,
        cx + radius, y, cz - radius,
    )
    val uv = floatArrayOf(0f, 0f, 0f, 1f, 1f, 1f, 0f, 0f, 1f, 1f, 1f, 0f)
    val col = FloatArray(24)
    for (i in 0 until 6) {
        col[i * 4 + 0] = color.r
        col[i * 4 + 1] = color.g
        col[i * 4 + 2] = color.b
        col[i * 4 + 3] = alpha
    }
    return FxMeshData3D(pos, uv, col)
}
