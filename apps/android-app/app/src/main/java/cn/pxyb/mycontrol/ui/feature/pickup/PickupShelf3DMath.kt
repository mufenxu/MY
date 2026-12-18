package cn.pxyb.mycontrol.ui.feature.pickup

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

internal data class Vec2XZ(val x: Float, val z: Float)

internal data class Vec3(val x: Float, val y: Float, val z: Float)

internal data class ShelfRegion3D(
    val region: PickupShelfRegion,
    val regIndex: Int,
    val x0: Float,
    val x1: Float,
    val z0: Float,
    val z1: Float,
) {
    val wx: Float get() = (x0 + x1) * 0.5f
    val wz: Float get() = (z0 + z1) * 0.5f
    val lenX: Float get() = x1 - x0
    val lenZ: Float get() = z1 - z0
}

internal data class ShelfPickable3D(
    val region: ShelfRegion3D,
    val min: Vec3,
    val max: Vec3,
    val labelAnchor: Vec3,
)

internal data class ShelfRouteResult(
    val toShelf: List<Vec2XZ>,
    val toCounter: List<Vec2XZ>,
    val toShelfMeters: Int,
    val toCounterMeters: Int,
    val location: String,
    val directions: String,
)

internal enum class ShelfCameraPreset(val label: String) {
    Overview("全景"),
    Isometric("立体"),
    TopDown("俯视"),
    Entrance("入口"),
}

internal class ParsedShelf3DLayout(val layout: PickupShelfLayout) {
    val wallRaw: List<Vec2XZ> = layout.walls.firstOrNull()
        ?.map { Vec2XZ(it.x, it.y) }
        .orEmpty()
    val minRawX: Float = wallRaw.minOfOrNull { it.x } ?: 0f
    val maxRawX: Float = wallRaw.maxOfOrNull { it.x } ?: layout.columns.toFloat()
    val minRawZ: Float = wallRaw.minOfOrNull { it.z } ?: 0f
    val maxRawZ: Float = wallRaw.maxOfOrNull { it.z } ?: layout.rows.toFloat()
    val centerX: Float = (minRawX + maxRawX) * 0.5f
    val centerZ: Float = (minRawZ + maxRawZ) * 0.5f
    val span: Float = max(maxRawX - minRawX, maxRawZ - minRawZ).coerceAtLeast(4f)
    val wallCentered: List<Vec2XZ> = wallRaw.map { Vec2XZ(it.x - centerX, it.z - centerZ) }

    val regions: List<ShelfRegion3D> = layout.regions.mapIndexed { index, reg ->
        ShelfRegion3D(
            region = reg,
            regIndex = index,
            x0 = reg.minColumn.toFloat() - centerX,
            x1 = reg.maxColumn.toFloat() - centerX,
            z0 = reg.minRow.toFloat() - centerZ,
            z1 = reg.maxRow.toFloat() - centerZ,
        )
    }

    private val blockedGrid: BooleanArray = buildWalkGrid(layout, wallRaw)

    fun regionById(id: String?): ShelfRegion3D? = if (id == null) null else regions.firstOrNull { it.region.id == id }

    fun computeRoute(target: ShelfRegion3D): ShelfRouteResult {
        val rows = layout.rows
        val cols = layout.columns
        val door = regions.firstOrNull { it.region.kind == PickupShelfKind.Door }
        val counters = regions.filter { it.region.kind == PickupShelfKind.Counter }

        val doorCells = if (door != null) {
            regionCells(door.region)
        } else {
            listOf((rows - 1).coerceAtLeast(0) to (cols / 2))
        }
        val shelfAdj = adjacentWalkableCells(target.region, rows, cols, blockedGrid)
        val inCells = aStar(rows, cols, blockedGrid, doorCells, shelfAdj)

        val outCells = if (!inCells.isNullOrEmpty() && counters.isNotEmpty()) {
            val stopCell = inCells.last()
            val counterAdj = counters.flatMap { adjacentWalkableCells(it.region, rows, cols, blockedGrid) }
            aStar(rows, cols, blockedGrid, listOf(stopCell), counterAdj)
        } else {
            null
        }

        val toShelfPts = if (inCells != null && inCells.size >= 2) {
            val raw = ArrayList<Vec2XZ>(inCells.size + 1)
            if (door != null) {
                raw.add(Vec2XZ(door.wx, door.z1 + 0.42f))
            }
            for ((r, c) in inCells) {
                raw.add(Vec2XZ(c + 0.5f - centerX, r + 0.5f - centerZ))
            }
            smoothPolylineXZ(raw, iterations = 2)
        } else {
            emptyList()
        }

        val toCounterPts = if (outCells != null && outCells.size >= 2) {
            val raw = outCells.map { (r, c) -> Vec2XZ(c + 0.5f - centerX, r + 0.5f - centerZ) }
            smoothPolylineXZ(raw, iterations = 2)
        } else {
            emptyList()
        }

        return ShelfRouteResult(
            toShelf = toShelfPts,
            toCounter = toCounterPts,
            toShelfMeters = if (inCells != null && inCells.size >= 2) max(2, (inCells.size * 0.92f).roundToInt()) else 0,
            toCounterMeters = if (outCells != null && outCells.size >= 2) max(2, (outCells.size * 0.92f).roundToInt()) else 0,
            location = describeLocation(target, door),
            directions = describeWalk(inCells.orEmpty()),
        )
    }

    private fun describeLocation(target: ShelfRegion3D, door: ShelfRegion3D?): String {
        // 四个站点都从地图下沿进门，左右以入口为准，纵深按整座驿站划分。
        val offset = target.wx - (door?.wx ?: 0f)
        val side = when {
            abs(offset) <= (door?.lenX ?: 2f) * 0.5f -> "正前方"
            offset < 0f -> "左侧"
            else -> "右侧"
        }
        val depth = (target.wz + centerZ - minRawZ) / (maxRawZ - minRawZ).coerceAtLeast(1f)
        val zone = when {
            depth < 1f / 3f -> "里段"
            depth < 2f / 3f -> "中段"
            else -> "入口段"
        }
        fun gap(other: ShelfRegion3D) = hypot(
            max(0f, max(other.x0 - target.x1, target.x0 - other.x1)),
            max(0f, max(other.z0 - target.z1, target.z0 - other.z1)),
        )
        val nearby = regions.asSequence()
            .filter { it.region.kind == PickupShelfKind.Shelf && it != target && gap(it) <= 2f }
            .sortedWith(compareBy<ShelfRegion3D> { gap(it) }.thenBy { hypot(it.wx - target.wx, it.wz - target.wz) })
            .take(2).joinToString("、") { it.region.code }
        return "进门$side · $zone" + if (nearby.isEmpty()) "" else " · 邻近 $nearby"
    }

    private fun describeWalk(cells: List<Pair<Int, Int>>): String {
        if (cells.size < 2) return ""
        val steps = mutableListOf<String>()
        var dr = -1
        var dc = 0
        var start = 0
        while (start < cells.lastIndex) {
            val nextR = cells[start + 1].first - cells[start].first
            val nextC = cells[start + 1].second - cells[start].second
            val turn = dc * nextR - dr * nextC
            val action = when {
                turn > 0 -> "↱ 右转"
                turn < 0 -> "↰ 左转"
                else -> "↑ 直行"
            }
            dr = nextR
            dc = nextC
            var end = start + 1
            while (end < cells.lastIndex && cells[end + 1].first - cells[end].first == dr &&
                cells[end + 1].second - cells[end].second == dc
            ) end++
            steps.add("${action}约${((end - start) * 0.92f).roundToInt()}米")
            start = end
        }
        return steps.joinToString("  ")
    }
}

internal data class TriangulatedPolygonXZ(
    val orderedPoints: List<Vec2XZ>,
    val triangles: List<Triple<Vec2XZ, Vec2XZ, Vec2XZ>>,
    val reversedFromInput: Boolean,
)

/**
 * 2D 有向面积（X 向右，Z 向前）。在右手系 Y 朝上时，顶面朝 +Y 对应 signedArea < 0。
 */
internal fun polySignedAreaXZ(points: List<Vec2XZ>): Float {
    if (points.size < 3) return 0f
    var sum = 0f
    for (i in points.indices) {
        val p = points[i]
        val q = points[(i + 1) % points.size]
        sum += p.x * q.z - q.x * p.z
    }
    return sum * 0.5f
}

/**
 * 耳切法三角化任意简单凹多边形（如 L 型驿站地板），保证所有三角形法线严格朝 +Y。
 */
internal fun triangulateXZ(rawPoints: List<Vec2XZ>): TriangulatedPolygonXZ {
    if (rawPoints.size < 3) return TriangulatedPolygonXZ(rawPoints, emptyList(), false)
    val reversed = polySignedAreaXZ(rawPoints) > 0f
    val pts = if (reversed) rawPoints.reversed() else rawPoints.toList()
    val indices = MutableList(pts.size) { it }
    val tris = ArrayList<Triple<Vec2XZ, Vec2XZ, Vec2XZ>>(pts.size - 2)
    var guard = 0
    while (indices.size > 3 && guard++ < 512) {
        var cut = false
        for (i in indices.indices) {
            val i0 = indices[(i - 1 + indices.size) % indices.size]
            val i1 = indices[i]
            val i2 = indices[(i + 1) % indices.size]
            val a = pts[i0]
            val b = pts[i1]
            val c = pts[i2]
            val cross = (b.x - a.x) * (c.z - b.z) - (b.z - a.z) * (c.x - b.x)
            if (cross >= -1e-5f) continue
            var hasInside = false
            for (j in indices.indices) {
                val ij = indices[j]
                if (ij == i0 || ij == i1 || ij == i2) continue
                val p = pts[ij]
                if (pointInTriangleXZ(p.x, p.z, a.x, a.z, b.x, b.z, c.x, c.z)) {
                    hasInside = true
                    break
                }
            }
            if (!hasInside) {
                tris.add(Triple(a, b, c))
                indices.removeAt(i)
                cut = true
                break
            }
        }
        if (!cut) break
    }
    if (indices.size == 3) {
        tris.add(Triple(pts[indices[0]], pts[indices[1]], pts[indices[2]]))
    }
    return TriangulatedPolygonXZ(pts, tris, reversed)
}

private fun pointInTriangleXZ(
    px: Float,
    pz: Float,
    ax: Float,
    az: Float,
    bx: Float,
    bz: Float,
    cx: Float,
    cz: Float,
): Boolean {
    val v0x = cx - ax
    val v0z = cz - az
    val v1x = bx - ax
    val v1z = bz - az
    val v2x = px - ax
    val v2z = pz - az
    val dot00 = v0x * v0x + v0z * v0z
    val dot01 = v0x * v1x + v0z * v1z
    val dot02 = v0x * v2x + v0z * v2z
    val dot11 = v1x * v1x + v1z * v1z
    val dot12 = v1x * v2x + v1z * v2z
    val denom = dot00 * dot11 - dot01 * dot01
    if (abs(denom) < 1e-10f) return false
    val inv = 1f / denom
    val u = (dot11 * dot02 - dot01 * dot12) * inv
    val v = (dot00 * dot12 - dot01 * dot02) * inv
    return u >= -1e-4f && v >= -1e-4f && u + v <= 1f + 1e-4f
}

internal fun pointInPolygonXZ(x: Float, z: Float, poly: List<Vec2XZ>): Boolean {
    var inside = false
    var j = poly.lastIndex
    for (i in poly.indices) {
        val xi = poly[i].x
        val zi = poly[i].z
        val xj = poly[j].x
        val zj = poly[j].z
        val intersect = ((zi > z) != (zj > z)) && (x < (xj - xi) * (z - zi) / (zj - zi + 1e-12f) + xi)
        if (intersect) inside = !inside
        j = i
    }
    return inside
}

private fun regionCells(region: PickupShelfRegion): List<Pair<Int, Int>> {
    val out = ArrayList<Pair<Int, Int>>()
    for (r in region.minRow until region.maxRow) {
        for (c in region.minColumn until region.maxColumn) {
            out.add(r to c)
        }
    }
    return out
}

private fun buildWalkGrid(layout: PickupShelfLayout, wallPolyRaw: List<Vec2XZ>): BooleanArray {
    val rows = layout.rows
    val cols = layout.columns
    val blocked = BooleanArray(rows * cols)
    for (r in 0 until rows) {
        for (c in 0 until cols) {
            if (!pointInPolygonXZ(c + 0.5f, r + 0.5f, wallPolyRaw)) {
                blocked[r * cols + c] = true
            }
        }
    }
    for (reg in layout.regions) {
        if (reg.kind == PickupShelfKind.Door) continue
        for (r in reg.minRow until reg.maxRow) {
            for (c in reg.minColumn until reg.maxColumn) {
                if (r in 0 until rows && c in 0 until cols) {
                    blocked[r * cols + c] = true
                }
            }
        }
    }
    return blocked
}

private fun adjacentWalkableCells(
    region: PickupShelfRegion,
    rows: Int,
    cols: Int,
    blocked: BooleanArray,
): List<Pair<Int, Int>> {
    val out = ArrayList<Pair<Int, Int>>()
    val seen = HashSet<Int>()
    val dirs = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
    for (r in region.minRow until region.maxRow) {
        for (c in region.minColumn until region.maxColumn) {
            for ((dr, dc) in dirs) {
                val nr = r + dr
                val nc = c + dc
                if (nr !in 0 until rows || nc !in 0 until cols) continue
                val key = nr * cols + nc
                if (!blocked[key] && seen.add(key)) {
                    out.add(nr to nc)
                }
            }
        }
    }
    return out
}

private data class AStarNode(val idx: Int, val r: Int, val c: Int, val f: Float)

private fun aStar(
    rows: Int,
    cols: Int,
    blocked: BooleanArray,
    starts: List<Pair<Int, Int>>,
    goals: List<Pair<Int, Int>>,
): List<Pair<Int, Int>>? {
    if (starts.isEmpty() || goals.isEmpty()) return null
    val goalSet = HashSet<Int>(goals.size * 2)
    for ((gr, gc) in goals) {
        if (gr in 0 until rows && gc in 0 until cols) goalSet.add(gr * cols + gc)
    }
    if (goalSet.isEmpty()) return null

    val total = rows * cols
    val gScore = FloatArray(total) { Float.POSITIVE_INFINITY }
    val parent = IntArray(total) { -1 }
    val closed = BooleanArray(total)
    val open = PriorityQueue<AStarNode>(compareBy { it.f })

    fun heuristic(r: Int, c: Int): Float {
        var best = Float.POSITIVE_INFINITY
        for ((gr, gc) in goals) {
            val d = (abs(r - gr) + abs(c - gc)).toFloat()
            if (d < best) best = d
        }
        return best
    }

    for ((sr, sc) in starts) {
        if (sr !in 0 until rows || sc !in 0 until cols) continue
        val idx = sr * cols + sc
        gScore[idx] = 0f
        open.add(AStarNode(idx, sr, sc, heuristic(sr, sc)))
    }

    val dirs = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
    while (open.isNotEmpty()) {
        val cur = open.poll() ?: break
        if (closed[cur.idx]) continue
        closed[cur.idx] = true
        if (cur.idx in goalSet) {
            val path = ArrayList<Pair<Int, Int>>()
            var k = cur.idx
            while (k != -1) {
                path.add((k / cols) to (k % cols))
                k = parent[k]
            }
            path.reverse()
            return path
        }
        for ((dr, dc) in dirs) {
            val nr = cur.r + dr
            val nc = cur.c + dc
            if (nr !in 0 until rows || nc !in 0 until cols) continue
            val nIdx = nr * cols + nc
            if (closed[nIdx]) continue
            if (blocked[nIdx] && nIdx !in goalSet) continue
            var turnCost = 0f
            val pIdx = parent[cur.idx]
            if (pIdx != -1) {
                val pr = pIdx / cols
                val pc = pIdx % cols
                if ((cur.r - pr) != dr || (cur.c - pc) != dc) turnCost = 0.14f
            }
            val ng = gScore[cur.idx] + 1f + turnCost
            if (ng < gScore[nIdx]) {
                gScore[nIdx] = ng
                parent[nIdx] = cur.idx
                open.add(AStarNode(nIdx, nr, nc, ng + heuristic(nr, nc)))
            }
        }
    }
    return null
}

internal fun smoothPolylineXZ(rawPoints: List<Vec2XZ>, iterations: Int = 2): List<Vec2XZ> {
    if (rawPoints.size <= 2) return rawPoints
    val simplified = ArrayList<Vec2XZ>(rawPoints.size)
    simplified.add(rawPoints.first())
    for (i in 1 until rawPoints.lastIndex) {
        val a = simplified.last()
        val b = rawPoints[i]
        val c = rawPoints[i + 1]
        val cross = abs((b.x - a.x) * (c.z - b.z) - (b.z - a.z) * (c.x - b.x))
        if (cross > 1e-4f) simplified.add(b)
    }
    simplified.add(rawPoints.last())
    var pts: List<Vec2XZ> = simplified
    repeat(iterations) {
        if (pts.size <= 2) return pts
        val next = ArrayList<Vec2XZ>(pts.size * 2)
        next.add(pts.first())
        for (i in 0 until pts.lastIndex) {
            val p = pts[i]
            val q = pts[i + 1]
            val dist = hypot(q.x - p.x, q.z - p.z)
            val t = min(0.26f, 0.36f / max(dist, 0.5f))
            if (i > 0) next.add(Vec2XZ(p.x + (q.x - p.x) * t, p.z + (q.z - p.z) * t))
            if (i < pts.lastIndex - 1) next.add(Vec2XZ(q.x - (q.x - p.x) * t, q.z - (q.z - p.z) * t))
        }
        next.add(pts.last())
        pts = next
    }
    return pts
}

/**
 * 纯 Kotlin 列主序 4x4 矩阵工具，供渲染线程、射线拾取与 JVM 单测共同使用。
 */
internal object Mat4 {
    fun identity(): FloatArray = FloatArray(16).apply {
        this[0] = 1f
        this[5] = 1f
        this[10] = 1f
        this[15] = 1f
    }

    fun scaleYAtBase(scaleY: Float): FloatArray = identity().apply {
        this[5] = scaleY
    }

    fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (c in 0 until 4) {
            for (r in 0 until 4) {
                out[c * 4 + r] =
                    a[0 * 4 + r] * b[c * 4 + 0] +
                    a[1 * 4 + r] * b[c * 4 + 1] +
                    a[2 * 4 + r] * b[c * 4 + 2] +
                    a[3 * 4 + r] * b[c * 4 + 3]
            }
        }
        return out
    }

    fun perspective(fovRad: Float, aspect: Float, near: Float, far: Float): FloatArray {
        val f = 1f / tan(fovRad * 0.5f)
        val nf = 1f / (near - far)
        val m = FloatArray(16)
        m[0] = f / aspect.coerceAtLeast(0.1f)
        m[5] = f
        m[10] = (far + near) * nf
        m[11] = -1f
        m[14] = (2f * far * near) * nf
        return m
    }

    fun ortho(left: Float, right: Float, bottom: Float, top: Float, near: Float, far: Float): FloatArray {
        val m = FloatArray(16)
        val lr = 1f / (left - right)
        val bt = 1f / (bottom - top)
        val nf = 1f / (near - far)
        m[0] = -2f * lr
        m[5] = -2f * bt
        m[10] = 2f * nf
        m[12] = (left + right) * lr
        m[13] = (top + bottom) * bt
        m[14] = (far + near) * nf
        m[15] = 1f
        return m
    }

    fun lookAt(eye: Vec3, target: Vec3, up: Vec3 = Vec3(0f, 1f, 0f)): FloatArray {
        var zx = eye.x - target.x
        var zy = eye.y - target.y
        var zz = eye.z - target.z
        var len = hypot(hypot(zx, zy), zz).coerceAtLeast(1e-6f)
        zx /= len
        zy /= len
        zz /= len
        var xx = up.y * zz - up.z * zy
        var xy = up.z * zx - up.x * zz
        var xz = up.x * zy - up.y * zx
        len = hypot(hypot(xx, xy), xz)
        if (len < 1e-6f) {
            xx = 1f
            xy = 0f
            xz = 0f
        } else {
            xx /= len
            xy /= len
            xz /= len
        }
        val yx = zy * xz - zz * xy
        val yy = zz * xx - zx * xz
        val yz = zx * xy - zy * xx
        return floatArrayOf(
            xx, yx, zx, 0f,
            xy, yy, zy, 0f,
            xz, yz, zz, 0f,
            -(xx * eye.x + xy * eye.y + xz * eye.z),
            -(yx * eye.x + yy * eye.y + yz * eye.z),
            -(zx * eye.x + zy * eye.y + zz * eye.z),
            1f,
        )
    }

    fun invert(m: FloatArray): FloatArray {
        val inv = FloatArray(16)
        val a00 = m[0]; val a01 = m[1]; val a02 = m[2]; val a03 = m[3]
        val a10 = m[4]; val a11 = m[5]; val a12 = m[6]; val a13 = m[7]
        val a20 = m[8]; val a21 = m[9]; val a22 = m[10]; val a23 = m[11]
        val a30 = m[12]; val a31 = m[13]; val a32 = m[14]; val a33 = m[15]
        val b00 = a00 * a11 - a01 * a10; val b01 = a00 * a12 - a02 * a10
        val b02 = a00 * a13 - a03 * a10; val b03 = a01 * a12 - a02 * a11
        val b04 = a01 * a13 - a03 * a11; val b05 = a02 * a13 - a03 * a12
        val b06 = a20 * a31 - a21 * a30; val b07 = a20 * a32 - a22 * a30
        val b08 = a20 * a33 - a23 * a30; val b09 = a21 * a32 - a22 * a31
        val b10 = a21 * a33 - a23 * a31; val b11 = a22 * a33 - a23 * a32
        var det = b00 * b11 - b01 * b10 + b02 * b09 + b03 * b08 - b04 * b07 + b05 * b06
        if (abs(det) < 1e-12f) return identity()
        det = 1f / det
        inv[0] = (a11 * b11 - a12 * b10 + a13 * b09) * det
        inv[1] = (a02 * b10 - a01 * b11 - a03 * b09) * det
        inv[2] = (a31 * b05 - a32 * b04 + a33 * b03) * det
        inv[3] = (a22 * b04 - a21 * b05 - a23 * b03) * det
        inv[4] = (a12 * b08 - a10 * b11 - a13 * b07) * det
        inv[5] = (a00 * b11 - a02 * b08 + a03 * b07) * det
        inv[6] = (a32 * b02 - a30 * b05 - a33 * b01) * det
        inv[7] = (a20 * b05 - a22 * b02 + a23 * b01) * det
        inv[8] = (a10 * b10 - a11 * b08 + a13 * b06) * det
        inv[9] = (a01 * b08 - a00 * b10 - a03 * b06) * det
        inv[10] = (a30 * b04 - a31 * b02 + a33 * b00) * det
        inv[11] = (a21 * b02 - a20 * b04 - a23 * b00) * det
        inv[12] = (a11 * b07 - a10 * b09 - a12 * b06) * det
        inv[13] = (a00 * b09 - a01 * b07 + a02 * b06) * det
        inv[14] = (a31 * b01 - a30 * b03 - a32 * b00) * det
        inv[15] = (a20 * b03 - a21 * b01 + a22 * b00) * det
        return inv
    }

    fun transformVec4(m: FloatArray, x: Float, y: Float, z: Float, w: Float = 1f): FloatArray = floatArrayOf(
        m[0] * x + m[4] * y + m[8] * z + m[12] * w,
        m[1] * x + m[5] * y + m[9] * z + m[13] * w,
        m[2] * x + m[6] * y + m[10] * z + m[14] * w,
        m[3] * x + m[7] * y + m[11] * z + m[15] * w,
    )
}

internal data class ProjectedPoint(val x: Float, val y: Float, val depth: Float)

internal fun projectToScreen(
    viewProj: FloatArray,
    point: Vec3,
    width: Float,
    height: Float,
): ProjectedPoint? {
    val c = Mat4.transformVec4(viewProj, point.x, point.y, point.z, 1f)
    if (c[3] <= 0.1f) return null
    val ndcX = c[0] / c[3]
    val ndcY = c[1] / c[3]
    val ndcZ = c[2] / c[3]
    if (ndcZ < -1f || ndcZ > 1f || abs(ndcX) > 1.15f || abs(ndcY) > 1.15f) return null
    return ProjectedPoint(
        x = (ndcX * 0.5f + 0.5f) * width,
        y = (0.5f - ndcY * 0.5f) * height,
        depth = c[3],
    )
}

internal fun pickShelfByRay(
    invViewProj: FloatArray,
    pickables: List<ShelfPickable3D>,
    screenX: Float,
    screenY: Float,
    width: Float,
    height: Float,
): ShelfRegion3D? {
    if (width <= 1f || height <= 1f) return null
    val nx = (screenX / width) * 2f - 1f
    val ny = 1f - (screenY / height) * 2f
    val pNear = Mat4.transformVec4(invViewProj, nx, ny, -1f, 1f)
    val pFar = Mat4.transformVec4(invViewProj, nx, ny, 1f, 1f)
    if (abs(pNear[3]) < 1e-6f || abs(pFar[3]) < 1e-6f) return null
    val ox = pNear[0] / pNear[3]
    val oy = pNear[1] / pNear[3]
    val oz = pNear[2] / pNear[3]
    val fx = pFar[0] / pFar[3]
    val fy = pFar[1] / pFar[3]
    val fz = pFar[2] / pFar[3]
    var dx = fx - ox
    var dy = fy - oy
    var dz = fz - oz
    val len = hypot(hypot(dx, dy), dz).coerceAtLeast(1e-6f)
    dx /= len
    dy /= len
    dz /= len

    var bestT = Float.POSITIVE_INFINITY
    var bestRegion: ShelfRegion3D? = null
    for (item in pickables) {
        var tMin = Float.NEGATIVE_INFINITY
        var tMax = Float.POSITIVE_INFINITY
        val hit = intersectAxis(ox, dx, item.min.x, item.max.x) { a, b ->
            tMin = max(tMin, a)
            tMax = min(tMax, b)
        } && intersectAxis(oy, dy, item.min.y, item.max.y) { a, b ->
            tMin = max(tMin, a)
            tMax = min(tMax, b)
        } && intersectAxis(oz, dz, item.min.z, item.max.z) { a, b ->
            tMin = max(tMin, a)
            tMax = min(tMax, b)
        }
        if (hit && tMin <= tMax && tMax > 0f && tMin < bestT) {
            bestT = tMin
            bestRegion = item.region
        }
    }
    return bestRegion
}

private inline fun intersectAxis(
    origin: Float,
    dir: Float,
    minBound: Float,
    maxBound: Float,
    update: (Float, Float) -> Unit,
): Boolean {
    if (abs(dir) < 1e-8f) {
        return origin in minBound..maxBound
    }
    var t1 = (minBound - origin) / dir
    var t2 = (maxBound - origin) / dir
    if (t1 > t2) {
        val tmp = t1
        t1 = t2
        t2 = tmp
    }
    update(t1, t2)
    return true
}

/**
 * 阻尼轨道相机状态：所有手势和预设都写入 target*，由渲染帧平滑逼近，实现 60fps 丝滑手感。
 */
internal class ShelfOrbitCamera(span: Float) {
    private var sceneSpan: Float = span.coerceAtLeast(6f)
    private var viewportAspect = 0f
    private var overviewDist = sceneSpan * 1.6f
    private var topDownDist = overviewDist
    private var fittedPreset: ShelfCameraPreset? = null
    var minDist: Float = max(3.2f, sceneSpan * 0.16f)
        private set
    var maxDist: Float = max(24f, sceneSpan * 2.20f)
        private set
    var baseDist: Float = (sceneSpan * 1.02f).coerceAtLeast(7.2f)
        private set

    var yaw: Float = 0.42f
    var pitch: Float = 0.66f
    var dist: Float = baseDist
    var tx: Float = 0f
    var ty: Float = 0.55f
    var tz: Float = 0.25f

    var targetYaw: Float = yaw
    var targetPitch: Float = pitch
    var targetDist: Float = dist
    var targetTx: Float = tx
    var targetTy: Float = ty
    var targetTz: Float = tz

    fun reconfigureForSpan(span: Float) {
        sceneSpan = span.coerceAtLeast(6f)
        viewportAspect = 0f
        minDist = max(3.2f, sceneSpan * 0.16f)
        maxDist = max(24f, sceneSpan * 2.20f)
        baseDist = (sceneSpan * 1.02f).coerceAtLeast(7.2f)
    }

    private fun verticalFov(aspect: Float): Float {
        val base = Math.toRadians(42.0).toFloat()
        val limit = Math.toRadians(62.0).toFloat()
        return if (aspect < 0.88f) (2f * atan(tan(base * 0.5f) * 0.88f / aspect)).coerceAtMost(limit) else base
    }

    fun fitViewport(layout: ParsedShelf3DLayout, aspect: Float) {
        if (viewportAspect == aspect) return
        viewportAspect = aspect
        val halfWidth = (layout.maxRawX - layout.minRawX) * 0.5f + 0.25f
        val halfDepth = (layout.maxRawZ - layout.minRawZ) * 0.5f + 0.5f
        val slope = tan(verticalFov(aspect) * 0.5f)
        // 将包含地台和门牌的包围盒投影到相机坐标，取每个角点所需的最小后退距离。
        fun distance(angle: Float): Float {
            val c = cos(angle)
            val s = sin(angle)
            var required = minDist
            for (z in floatArrayOf(-halfDepth, halfDepth)) {
                for (y in floatArrayOf(-1.6f, 1.6f)) {
                    val towardEye = z * c + y * s
                    val vertical = abs(y * c - z * s)
                    required = max(required, towardEye + max(halfWidth / (slope * aspect * 0.93f), vertical / (slope * 0.90f)))
                }
            }
            return required
        }
        overviewDist = distance(OverviewPitch)
        topDownDist = distance(TopDownPitch)
        baseDist = overviewDist
        maxDist = max(sceneSpan * 2.2f, max(overviewDist, topDownDist) * 1.2f)
        fittedPreset?.let { applyPreset(it, null, instant = true) }
    }

    fun applyPreset(preset: ShelfCameraPreset, door: ShelfRegion3D?, instant: Boolean) {
        fittedPreset = null
        when (preset) {
            ShelfCameraPreset.Overview, ShelfCameraPreset.TopDown -> {
                fittedPreset = preset
                targetYaw = 0f
                targetPitch = if (preset == ShelfCameraPreset.Overview) OverviewPitch else TopDownPitch
                targetDist = if (preset == ShelfCameraPreset.Overview) overviewDist else topDownDist
                targetTx = 0f
                targetTy = 1.1f
                targetTz = 0f
            }
            ShelfCameraPreset.Isometric -> {
                targetYaw = 0.42f
                targetPitch = 0.66f
                targetDist = baseDist
                targetTx = 0f
                targetTy = 0.55f
                targetTz = 0.25f
            }
            ShelfCameraPreset.Entrance -> {
                targetYaw = 0.12f
                targetPitch = 0.38f
                targetDist = max(6.2f, sceneSpan * 0.58f)
                targetTx = (door?.wx ?: 0f) * 0.52f
                targetTy = 0.78f
                targetTz = (door?.wz ?: 2f) * 0.32f
            }
        }
        if (instant) snapToTarget()
    }

    fun focusOn(region: ShelfRegion3D, instant: Boolean) {
        fittedPreset = null
        targetTx = region.wx
        targetTy = 0.82f
        targetTz = region.wz
        val shelfSpan = max(region.lenX, region.lenZ)
        val idealFocusDist = max(5.6f, shelfSpan * 2.35f)
            .coerceAtMost(max(7.8f, sceneSpan * 0.36f))
        targetDist = min(targetDist, idealFocusDist).coerceIn(minDist, maxDist)
        targetPitch = targetPitch.coerceIn(0.46f, 0.86f)
        if (instant) snapToTarget()
    }

    fun orbitBy(deltaX: Float, deltaY: Float) {
        fittedPreset = null
        targetYaw -= deltaX * 0.0068f
        targetPitch = (targetPitch + deltaY * 0.0064f).coerceIn(0.24f, 1.50f)
    }

    fun panBy(deltaX: Float, deltaY: Float) {
        fittedPreset = null
        val scale = targetDist * 0.00145f
        val sinY = sin(yaw)
        val cosY = cos(yaw)
        val limit = sceneSpan * 0.65f
        targetTx = (targetTx - (cosY * deltaX + sinY * deltaY) * scale).coerceIn(-limit, limit)
        targetTz = (targetTz - (-sinY * deltaX + cosY * deltaY) * scale).coerceIn(-limit, limit)
    }

    fun zoomByFactor(factor: Float) {
        fittedPreset = null
        targetDist = (targetDist / factor.coerceIn(0.25f, 4f)).coerceIn(minDist, maxDist)
    }

    fun zoomPercent(): Int = ((baseDist / dist.coerceAtLeast(0.1f)) * 100f).roundToInt().coerceIn(35, 450)

    fun canZoomIn(): Boolean = targetDist > minDist * 1.03f

    fun canZoomOut(): Boolean = targetDist < maxDist * 0.97f

    fun snapToTarget() {
        yaw = targetYaw
        pitch = targetPitch
        dist = targetDist
        tx = targetTx
        ty = targetTy
        tz = targetTz
    }

    /**
     * 推进阻尼插值；返回 true 表示相机仍在平滑运动中，需继续请求下一帧。
     */
    fun step(dtSeconds: Float, reduceMotion: Boolean): Boolean {
        if (reduceMotion) {
            val moved = isMoving()
            snapToTarget()
            return moved
        }
        val damp = 1f - exp(-10f * dtSeconds.coerceIn(0.001f, 0.05f))
        yaw += (targetYaw - yaw) * damp
        pitch += (targetPitch - pitch) * damp
        dist += (targetDist - dist) * damp
        tx += (targetTx - tx) * damp
        ty += (targetTy - ty) * damp
        tz += (targetTz - tz) * damp
        if (!isMoving()) {
            snapToTarget()
            return false
        }
        return true
    }

    fun isMoving(): Boolean =
        abs(targetYaw - yaw) > 5e-4f ||
            abs(targetPitch - pitch) > 5e-4f ||
            abs(targetDist - dist) > 5e-3f ||
            abs(targetTx - tx) > 5e-3f ||
            abs(targetTy - ty) > 5e-3f ||
            abs(targetTz - tz) > 5e-3f

    fun eyePosition(): Vec3 {
        val cp = cos(pitch)
        val sp = sin(pitch)
        val cy = cos(yaw)
        val sy = sin(yaw)
        return Vec3(
            x = tx + dist * cp * sy,
            y = ty + dist * sp,
            z = tz + dist * cp * cy,
        )
    }

    fun buildViewProj(aspect: Float): Pair<FloatArray, Vec3> {
        val eye = eyePosition()
        val proj = Mat4.perspective(fovRad = verticalFov(aspect), aspect = aspect, near = 0.35f, far = max(180f, dist + sceneSpan))
        val view = Mat4.lookAt(eye, Vec3(tx, ty, tz))
        return Mat4.multiply(proj, view) to eye
    }

    private companion object {
        const val OverviewPitch = 1.22f
        const val TopDownPitch = 1.46f
    }
}

internal fun wallAngleY(dx: Float, dz: Float): Float = -atan2(dz, dx)
