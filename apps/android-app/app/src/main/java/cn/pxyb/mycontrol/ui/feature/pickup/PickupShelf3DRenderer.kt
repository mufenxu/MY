package cn.pxyb.mycontrol.ui.feature.pickup

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.TextureView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

internal data class ShelfCameraSnapshot(
    val viewProj: FloatArray,
    val invViewProj: FloatArray,
    val widthPx: Int,
    val heightPx: Int,
    val zoomPercent: Int,
    val canZoomIn: Boolean,
    val canZoomOut: Boolean,
    val revision: Long,
)

/**
 * 3D 渲染线程与 Compose UI 之间的线程安全状态桥。
 */
internal class PickupShelf3DController(
    initialParsed: ParsedShelf3DLayout,
    initialScene: DioramaSceneData3D,
) {
    val stateLock = Any()

    var parsed: ParsedShelf3DLayout = initialParsed
        private set
    var sceneData: DioramaSceneData3D = initialScene
        private set
    var sceneVersion: Long = 1L
        private set

    val camera: ShelfOrbitCamera = ShelfOrbitCamera(initialParsed.span).apply {
        val door = initialParsed.regions.firstOrNull { it.region.kind == PickupShelfKind.Door }
        applyPreset(ShelfCameraPreset.Isometric, door, instant = true)
    }

    var selectedRegId: String? = null
        private set
    var selectedRegIdx: Int = -1
        private set
    var routeResult: ShelfRouteResult? = null
        private set
    var fxVersion: Long = 0L
        private set
    var pulseMesh: FxMeshData3D? = null
        private set
    var routeInMesh: FxMeshData3D? = null
        private set
    var routeOutMesh: FxMeshData3D? = null
        private set

    var cutawayEnabled: Boolean = true
    var reduceMotion: Boolean = false
    var powerSaveMode: Boolean = false

    val latestSnapshot = AtomicReference<ShelfCameraSnapshot?>(null)

    @Volatile
    var onSnapshotUpdated: ((ShelfCameraSnapshot) -> Unit)? = null

    @Volatile
    var onShelfPicked: ((String) -> Unit)? = null

    @Volatile
    var onDoubleTapReset: (() -> Unit)? = null

    @Volatile
    var onUserCameraGesture: (() -> Unit)? = null

    @Volatile
    var onRenderError: (() -> Unit)? = null

    private var wakeOwner: Any? = null
    private var wakeCallback: (() -> Unit)? = null

    fun attachWakeCallback(owner: Any, callback: () -> Unit) {
        synchronized(stateLock) {
            wakeOwner = owner
            wakeCallback = callback
        }
    }

    fun detachWakeCallback(owner: Any) {
        synchronized(stateLock) {
            if (wakeOwner === owner) {
                wakeOwner = null
                wakeCallback = null
            }
        }
    }

    fun requestRender() {
        val wake = synchronized(stateLock) { wakeCallback }
        wake?.invoke()
    }

    fun updateScene(newParsed: ParsedShelf3DLayout, newScene: DioramaSceneData3D, resetCamera: Boolean) {
        synchronized(stateLock) {
            parsed = newParsed
            sceneData = newScene
            sceneVersion++
            camera.reconfigureForSpan(newParsed.span)
            if (resetCamera) {
                selectedRegId = null
                selectedRegIdx = -1
                routeResult = null
                pulseMesh = null
                routeInMesh = null
                routeOutMesh = null
                fxVersion++
                val door = newParsed.regions.firstOrNull { it.region.kind == PickupShelfKind.Door }
                camera.applyPreset(ShelfCameraPreset.Isometric, door, instant = true)
            } else if (selectedRegId != null) {
                val found = newParsed.regionById(selectedRegId)
                if (found != null) {
                    selectedRegIdx = found.regIndex
                    rebuildSelectionFxLocked(found)
                } else {
                    selectedRegId = null
                    selectedRegIdx = -1
                    routeResult = null
                    pulseMesh = null
                    routeInMesh = null
                    routeOutMesh = null
                    fxVersion++
                }
            }
        }
        requestRender()
    }

    fun updatePreferences(reduceMotion: Boolean, powerSaveMode: Boolean, cutaway: Boolean) {
        var changed = false
        synchronized(stateLock) {
            if (this.reduceMotion != reduceMotion || this.powerSaveMode != powerSaveMode || this.cutawayEnabled != cutaway) {
                this.reduceMotion = reduceMotion
                this.powerSaveMode = powerSaveMode
                this.cutawayEnabled = cutaway
                changed = true
            }
        }
        if (changed) requestRender()
    }

    fun applyPreset(preset: ShelfCameraPreset, instant: Boolean = false) {
        synchronized(stateLock) {
            val door = parsed.regions.firstOrNull { it.region.kind == PickupShelfKind.Door }
            camera.applyPreset(preset, door, instant = instant || reduceMotion)
        }
        requestRender()
    }

    fun zoomBy(factor: Float) {
        synchronized(stateLock) {
            camera.zoomByFactor(factor)
            if (reduceMotion) camera.snapToTarget()
        }
        requestRender()
    }

    fun selectShelf(regionId: String?, flyCamera: Boolean = true): ShelfRouteResult? {
        val route: ShelfRouteResult?
        synchronized(stateLock) {
            if (regionId == null) {
                selectedRegId = null
                selectedRegIdx = -1
                routeResult = null
                pulseMesh = null
                routeInMesh = null
                routeOutMesh = null
                fxVersion++
                route = null
            } else {
                val target = parsed.regionById(regionId)
                if (target == null) {
                    route = routeResult
                } else {
                    selectedRegId = target.region.id
                    selectedRegIdx = target.regIndex
                    rebuildSelectionFxLocked(target)
                    if (flyCamera) {
                        camera.focusOn(target, instant = reduceMotion)
                    }
                    route = routeResult
                }
            }
        }
        requestRender()
        return route
    }

    private fun rebuildSelectionFxLocked(target: ShelfRegion3D) {
        val pal = sceneData.palette
        val route = parsed.computeRoute(target)
        routeResult = route
        val rad = max(target.lenX, target.lenZ) * 0.72f + 0.55f
        pulseMesh = buildPulseQuadMesh3D(target.wx, target.wz, rad, pal.accent, 0.92f)
        routeInMesh = buildRouteRibbonMesh3D(route.toShelf, y = 0.085f, width = 0.34f, color = pal.routeToShelf, alpha = 0.96f)
        routeOutMesh = buildRouteRibbonMesh3D(route.toCounter, y = 0.072f, width = 0.26f, color = pal.routeToCounter, alpha = 0.90f)
        fxVersion++
    }

    fun orbit(dx: Float, dy: Float) {
        synchronized(stateLock) {
            camera.orbitBy(dx, dy)
            if (reduceMotion) camera.snapToTarget()
        }
        requestRender()
    }

    fun pan(dx: Float, dy: Float) {
        synchronized(stateLock) {
            camera.panBy(dx, dy)
            if (reduceMotion) camera.snapToTarget()
        }
        requestRender()
    }

    fun pickAt(viewX: Float, viewY: Float, viewW: Float, viewH: Float): String? {
        val snap = latestSnapshot.get() ?: return null
        val pickables = synchronized(stateLock) { sceneData.pickables }
        return pickShelfByRay(snap.invViewProj, pickables, viewX, viewY, viewW, viewH)?.region?.id
    }
}

/**
 * 嵌入 Compose AppInsetPanel 的原生 OpenGL ES 3.0 TextureView：
 * 完美服从外层圆角裁剪、LazyColumn 滚动以及顶部悬浮液态玻璃胶囊叠层。
 */
internal class PickupShelf3DTextureView(
    context: Context,
    private val controller: PickupShelf3DController,
) : TextureView(context), TextureView.SurfaceTextureListener {

    private var renderThread: Shelf3DRenderThread? = null
    private var paused: Boolean = false

    // 手势状态（单指旋转、双指缩放与平移、点击射线拾取、双击复位）
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var downTimeMs = 0L
    private var lastTapTimeMs = 0L
    private var totalDragPx = 0f
    private var hadMultiTouch = false
    private var lastPinchDist = 0f
    private var lastPinchMidX = 0f
    private var lastPinchMidY = 0f
    private val touchSlopPx = 10f * resources.displayMetrics.density

    init {
        isOpaque = true
        surfaceTextureListener = this
    }

    fun setPaused(pause: Boolean) {
        paused = pause
        renderThread?.setPaused(pause)
    }

    fun releaseRenderer() {
        stopThread()
        controller.detachWakeCallback(this)
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        stopThread()
        val thread = Shelf3DRenderThread(surface, width, height, controller).apply {
            setPaused(paused)
            start()
        }
        renderThread = thread
        controller.attachWakeCallback(this) { thread.requestFrame() }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        renderThread?.resize(width, height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        stopThread()
        controller.detachWakeCallback(this)
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    private fun stopThread() {
        renderThread?.let { thread ->
            thread.shutdown()
            runCatching { thread.join(600L) }
        }
        renderThread = null
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = event.x
                downY = event.y
                lastX = event.x
                lastY = event.y
                downTimeMs = SystemClock.uptimeMillis()
                totalDragPx = 0f
                hadMultiTouch = false
                lastPinchDist = 0f
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                hadMultiTouch = true
                if (event.pointerCount >= 2) {
                    val x0 = event.getX(0)
                    val y0 = event.getY(0)
                    val x1 = event.getX(1)
                    val y1 = event.getY(1)
                    lastPinchDist = hypot(x1 - x0, y1 - y0)
                    lastPinchMidX = (x0 + x1) * 0.5f
                    lastPinchMidY = (y0 + y1) * 0.5f
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                if (event.pointerCount >= 2) {
                    hadMultiTouch = true
                    val x0 = event.getX(0)
                    val y0 = event.getY(0)
                    val x1 = event.getX(1)
                    val y1 = event.getY(1)
                    val dist = hypot(x1 - x0, y1 - y0)
                    val midX = (x0 + x1) * 0.5f
                    val midY = (y0 + y1) * 0.5f
                    if (lastPinchDist > 4f && dist > 4f) {
                        val factor = dist / lastPinchDist
                        controller.zoomBy(factor)
                        val mdx = midX - lastPinchMidX
                        val mdy = midY - lastPinchMidY
                        controller.pan(mdx / resources.displayMetrics.density, mdy / resources.displayMetrics.density)
                        controller.onUserCameraGesture?.invoke()
                    }
                    lastPinchDist = dist
                    lastPinchMidX = midX
                    lastPinchMidY = midY
                } else if (!hadMultiTouch && event.pointerCount == 1) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    totalDragPx += hypot(dx, dy)
                    lastX = event.x
                    lastY = event.y
                    val dpr = resources.displayMetrics.density.coerceAtLeast(1f)
                    controller.orbit(dx / dpr, dy / dpr)
                    if (totalDragPx > touchSlopPx) {
                        controller.onUserCameraGesture?.invoke()
                    }
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                lastPinchDist = 0f
                return true
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                val now = SystemClock.uptimeMillis()
                if (!hadMultiTouch && totalDragPx < touchSlopPx && (now - downTimeMs) < 350L) {
                    if (now - lastTapTimeMs < 280L) {
                        lastTapTimeMs = 0L
                        controller.onDoubleTapReset?.invoke()
                    } else {
                        lastTapTimeMs = now
                        val hitId = controller.pickAt(event.x, event.y, width.toFloat(), height.toFloat())
                        if (hitId != null) {
                            controller.onShelfPicked?.invoke(hitId)
                        }
                    }
                    performClick()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                lastPinchDist = 0f
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()
}

private class GpuMesh(val vao: Int, val vbos: IntArray, val count: Int) {
    fun dispose() {
        if (vao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
        if (vbos.isNotEmpty()) GLES30.glDeleteBuffers(vbos.size, vbos, 0)
    }
}

private class GpuWallSegment(
    val mesh: GpuMesh,
    val normalX: Float,
    val normalZ: Float,
    var curScale: Float = 1f,
)

private class Shelf3DRenderThread(
    private val surfaceTexture: SurfaceTexture,
    initialWidth: Int,
    initialHeight: Int,
    private val controller: PickupShelf3DController,
) : Thread("PickupShelf3D-GL") {

    private val renderLock = Object()
    private val running = AtomicBoolean(true)
    @Volatile private var paused = false
    @Volatile private var dirty = true
    @Volatile private var viewWidth = max(1, initialWidth)
    @Volatile private var viewHeight = max(1, initialHeight)
    @Volatile private var sizeChanged = true

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var progShadow = 0
    private var progMain = 0
    private var progFx = 0
    private var progBg = 0
    private var bgVao = 0

    // 预缓存 Uniform 位置，避免渲染循环内每帧产生 JNI 字符串查找开销
    private var sLightVpLoc = -1
    private var sModelLoc = -1
    private var sSelectedIdLoc = -1
    private var sTimeLoc = -1

    private var bTopLoc = -1
    private var bBotLoc = -1

    private var mShadowMapLoc = -1
    private var mViewProjLoc = -1
    private var mLightVpLoc = -1
    private var mModelLoc = -1
    private var mCamPosLoc = -1
    private var mSunDirLoc = -1
    private var mSunColorLoc = -1
    private var mSkyColorLoc = -1
    private var mGroundColorLoc = -1
    private var mFloorLineLoc = -1
    private var mAccentLoc = -1
    private var mBgColorLoc = -1
    private var mAmbientMulLoc = -1
    private var mShadowStrengthLoc = -1
    private var mSelectedIdLoc = -1
    private var mFocusDimLoc = -1
    private var mTimeLoc = -1
    private var mOffsetXLoc = -1
    private var mOffsetZLoc = -1
    private var mAlphaLoc = -1

    private var fViewProjLoc = -1
    private var fTimeLoc = -1
    private var fFxModeLoc = -1

    private val mainHandler = Handler(Looper.getMainLooper())

    private var shadowFbo = 0
    private var shadowTex = 0
    private var shadowReady = false
    private val shadowSize = 1024

    private var uploadedSceneVersion = -1L
    private var uploadedFxVersion = -1L
    private var opaqueGpu: GpuMesh? = null
    private var glassGpu: GpuMesh? = null
    private var wallGpus: List<GpuWallSegment> = emptyList()
    private var pulseGpu: GpuMesh? = null
    private var routeInGpu: GpuMesh? = null
    private var routeOutGpu: GpuMesh? = null

    private var snapshotRevision = 0L
    private var lastReportedZoom = -1
    private var lastReportedViewProj: FloatArray? = null

    fun requestFrame() {
        synchronized(renderLock) {
            dirty = true
            renderLock.notifyAll()
        }
    }

    fun resize(w: Int, h: Int) {
        synchronized(renderLock) {
            viewWidth = max(1, w)
            viewHeight = max(1, h)
            sizeChanged = true
            dirty = true
            renderLock.notifyAll()
        }
    }

    fun setPaused(p: Boolean) {
        synchronized(renderLock) {
            paused = p
            if (!p) dirty = true
            renderLock.notifyAll()
        }
    }

    fun shutdown() {
        running.set(false)
        synchronized(renderLock) {
            renderLock.notifyAll()
        }
    }

    override fun run() {
        if (!initEgl()) {
            mainHandler.post { controller.onRenderError?.invoke() }
            return
        }
        try {
            initGlResources()
            var lastNs = System.nanoTime()
            val startNs = lastNs
            while (running.get()) {
                synchronized(renderLock) {
                    while (running.get() && (paused || !dirty)) {
                        try {
                            renderLock.wait()
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                    if (!running.get()) break
                    dirty = false
                }
                val nowNs = System.nanoTime()
                val dt = ((nowNs - lastNs) / 1_000_000_000.0).toFloat().coerceIn(0.001f, 0.05f)
                lastNs = nowNs
                val elapsedSec = ((nowNs - startNs) / 1_000_000_000.0).toFloat()

                val needsMoreFrames = drawFrame(dt, elapsedSec)
                EGL14.eglSwapBuffers(eglDisplay, eglSurface)
                if (needsMoreFrames && running.get() && !paused) {
                    synchronized(renderLock) {
                        dirty = true
                    }
                }
            }
        } catch (_: Throwable) {
            mainHandler.post { controller.onRenderError?.invoke() }
        } finally {
            releaseGlResources()
            releaseEgl()
        }
    }

    private fun initEgl(): Boolean {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (eglDisplay === EGL14.EGL_NO_DISPLAY) return false
        val version = IntArray(2)
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return false

        val candidates = arrayOf(
            intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 24,
                EGL14.EGL_SAMPLE_BUFFERS, 1, EGL14.EGL_SAMPLES, 4,
                EGL14.EGL_NONE,
            ),
            intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 24,
                EGL14.EGL_NONE,
            ),
            intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 16,
                EGL14.EGL_NONE,
            ),
            intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 16,
                EGL14.EGL_NONE,
            ),
        )
        var chosenConfig: EGLConfig? = null
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        for (attribs in candidates) {
            if (EGL14.eglChooseConfig(eglDisplay, attribs, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0) {
                chosenConfig = configs[0]
                break
            }
        }
        val config = chosenConfig ?: return false
        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
        if (eglContext === EGL14.EGL_NO_CONTEXT) return false
        val surfAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, config, surfaceTexture, surfAttribs, 0)
        if (eglSurface === EGL14.EGL_NO_SURFACE) return false
        return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
    }

    private fun initGlResources() {
        progShadow = buildProgram(SHADOW_VS, SHADOW_FS)
        progMain = buildProgram(MAIN_VS, MAIN_FS)
        progFx = buildProgram(FX_VS, FX_FS)
        progBg = buildProgram(BG_VS, BG_FS)

        sLightVpLoc = GLES30.glGetUniformLocation(progShadow, "uLightVP")
        sModelLoc = GLES30.glGetUniformLocation(progShadow, "uModel")
        sSelectedIdLoc = GLES30.glGetUniformLocation(progShadow, "uSelectedId")
        sTimeLoc = GLES30.glGetUniformLocation(progShadow, "uTime")

        bTopLoc = GLES30.glGetUniformLocation(progBg, "uTop")
        bBotLoc = GLES30.glGetUniformLocation(progBg, "uBot")

        mShadowMapLoc = GLES30.glGetUniformLocation(progMain, "uShadowMap")
        mViewProjLoc = GLES30.glGetUniformLocation(progMain, "uViewProj")
        mLightVpLoc = GLES30.glGetUniformLocation(progMain, "uLightVP")
        mModelLoc = GLES30.glGetUniformLocation(progMain, "uModel")
        mCamPosLoc = GLES30.glGetUniformLocation(progMain, "uCamPos")
        mSunDirLoc = GLES30.glGetUniformLocation(progMain, "uSunDir")
        mSunColorLoc = GLES30.glGetUniformLocation(progMain, "uSunColor")
        mSkyColorLoc = GLES30.glGetUniformLocation(progMain, "uSkyColor")
        mGroundColorLoc = GLES30.glGetUniformLocation(progMain, "uGroundColor")
        mFloorLineLoc = GLES30.glGetUniformLocation(progMain, "uFloorLineColor")
        mAccentLoc = GLES30.glGetUniformLocation(progMain, "uAccentColor")
        mBgColorLoc = GLES30.glGetUniformLocation(progMain, "uBgColor")
        mAmbientMulLoc = GLES30.glGetUniformLocation(progMain, "uAmbientMul")
        mShadowStrengthLoc = GLES30.glGetUniformLocation(progMain, "uShadowStrength")
        mSelectedIdLoc = GLES30.glGetUniformLocation(progMain, "uSelectedId")
        mFocusDimLoc = GLES30.glGetUniformLocation(progMain, "uFocusDim")
        mTimeLoc = GLES30.glGetUniformLocation(progMain, "uTime")
        mOffsetXLoc = GLES30.glGetUniformLocation(progMain, "uStationOffsetX")
        mOffsetZLoc = GLES30.glGetUniformLocation(progMain, "uStationOffsetZ")
        mAlphaLoc = GLES30.glGetUniformLocation(progMain, "uAlpha")

        fViewProjLoc = GLES30.glGetUniformLocation(progFx, "uViewProj")
        fTimeLoc = GLES30.glGetUniformLocation(progFx, "uTime")
        fFxModeLoc = GLES30.glGetUniformLocation(progFx, "uFxMode")

        val vaos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        bgVao = vaos[0]

        initShadowFramebuffer()
    }

    private fun initShadowFramebuffer() {
        val texIds = IntArray(1)
        GLES30.glGenTextures(1, texIds, 0)
        shadowTex = texIds[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTex)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24,
            shadowSize, shadowSize, 0,
            GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT, null,
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_COMPARE_MODE, GLES30.GL_NONE)

        val fboIds = IntArray(1)
        GLES30.glGenFramebuffers(1, fboIds, 0)
        shadowFbo = fboIds[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_TEXTURE_2D, shadowTex, 0)
        GLES30.glDrawBuffers(1, intArrayOf(GLES30.GL_NONE), 0)
        GLES30.glReadBuffer(GLES30.GL_NONE)
        shadowReady = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun syncMeshesIfNeeded() {
        var newScene: DioramaSceneData3D? = null
        var newPulse: FxMeshData3D? = null
        var newRouteIn: FxMeshData3D? = null
        var newRouteOut: FxMeshData3D? = null
        var needFxUpload = false

        synchronized(controller.stateLock) {
            if (uploadedSceneVersion != controller.sceneVersion) {
                newScene = controller.sceneData
                uploadedSceneVersion = controller.sceneVersion
            }
            if (uploadedFxVersion != controller.fxVersion) {
                newPulse = controller.pulseMesh
                newRouteIn = controller.routeInMesh
                newRouteOut = controller.routeOutMesh
                uploadedFxVersion = controller.fxVersion
                needFxUpload = true
            }
        }

        newScene?.let { sc ->
            opaqueGpu?.dispose()
            glassGpu?.dispose()
            wallGpus.forEach { it.mesh.dispose() }
            opaqueGpu = uploadMainMesh(sc.opaque)
            glassGpu = uploadMainMesh(sc.glass)
            wallGpus = sc.wallSegments.map { GpuWallSegment(uploadMainMesh(it.mesh), it.normalX, it.normalZ) }
        }

        if (needFxUpload) {
            pulseGpu?.dispose()
            routeInGpu?.dispose()
            routeOutGpu?.dispose()
            pulseGpu = newPulse?.let(::uploadFxMesh)
            routeInGpu = newRouteIn?.let(::uploadFxMesh)
            routeOutGpu = newRouteOut?.let(::uploadFxMesh)
        }
    }

    private fun drawFrame(dt: Float, elapsedSec: Float): Boolean {
        syncMeshesIfNeeded()
        val opaque = opaqueGpu ?: return false
        val glass = glassGpu ?: return false

        val w = viewWidth
        val h = viewHeight
        val aspect = w.toFloat() / max(1, h).toFloat()

        val selectedIdx: Int
        val cutaway: Boolean
        val reduceMotion: Boolean
        val powerSave: Boolean
        val pal: PickupShelf3DPalette
        val span: Float
        val stationOffsetX: Float
        val stationOffsetZ: Float
        val viewProj: FloatArray
        val eye: Vec3
        val cameraTarget: Vec3
        val zoomPct: Int
        val canZoomIn: Boolean
        val canZoomOut: Boolean
        val camMoving: Boolean

        synchronized(controller.stateLock) {
            reduceMotion = controller.reduceMotion
            powerSave = controller.powerSaveMode
            cutaway = controller.cutawayEnabled
            selectedIdx = controller.selectedRegIdx
            pal = controller.sceneData.palette
            span = controller.parsed.span
            stationOffsetX = controller.parsed.centerX
            stationOffsetZ = controller.parsed.centerZ
            camMoving = controller.camera.step(dt, reduceMotion)
            val pair = controller.camera.buildViewProj(aspect)
            viewProj = pair.first
            eye = pair.second
            cameraTarget = Vec3(controller.camera.tx, controller.camera.ty, controller.camera.tz)
            zoomPct = controller.camera.zoomPercent()
            canZoomIn = controller.camera.canZoomIn()
            canZoomOut = controller.camera.canZoomOut()
        }

        // 动态智能剖墙（面向镜头的近侧墙优雅压矮，背面墙保持完整高度）
        val camDirLen = hypot(eye.x - cameraTarget.x, eye.z - cameraTarget.z).coerceAtLeast(1e-4f)
        val camDirX = (eye.x - cameraTarget.x) / camDirLen
        val camDirZ = (eye.z - cameraTarget.z) / camDirLen
        val wallDamp = if (reduceMotion) 1f else (1f - exp(-10.5f * dt))
        var wallsMoving = false
        for (seg in wallGpus) {
            val facing = seg.normalX * camDirX + seg.normalZ * camDirZ
            val targetScale = if (cutaway && facing > 0.14f) 0.15f else 1.0f
            val diff = targetScale - seg.curScale
            if (abs(diff) > 0.004f) {
                seg.curScale += diff * wallDamp
                wallsMoving = true
            } else {
                seg.curScale = targetScale
            }
        }

        val animTime = if (reduceMotion) 0f else elapsedSec
        val useShadow = shadowReady && !powerSave

        // 光源与阴影正交矩阵（自动适配不同大小驿站）
        val sunLen = hypot(hypot(0.52f, 0.88f), 0.44f)
        val sunN = floatArrayOf(0.52f / sunLen, 0.88f / sunLen, 0.44f / sunLen)
        val boundR = span * 0.78f + 3f
        val lightEye = Vec3(sunN[0] * (boundR + 14f), sunN[1] * (boundR + 14f), sunN[2] * (boundR + 14f))
        val lightView = Mat4.lookAt(lightEye, Vec3(0f, 0.6f, 0f))
        val lightProj = Mat4.ortho(-boundR, boundR, -boundR, boundR, 2f, boundR * 2f + 30f)
        val lightVP = Mat4.multiply(lightProj, lightView)
        val idMat = Mat4.identity()

        // PASS 1: 实时阴影深度图
        if (useShadow) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
            GLES30.glViewport(0, 0, shadowSize, shadowSize)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
            GLES30.glCullFace(GLES30.GL_BACK)
            GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)

            GLES30.glUseProgram(progShadow)
            GLES30.glUniformMatrix4fv(sLightVpLoc, 1, false, lightVP, 0)
            GLES30.glUniform1f(sSelectedIdLoc, selectedIdx.toFloat())
            GLES30.glUniform1f(sTimeLoc, animTime)

            GLES30.glUniformMatrix4fv(sModelLoc, 1, false, idMat, 0)
            GLES30.glBindVertexArray(opaque.vao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, opaque.count)

            for (seg in wallGpus) {
                GLES30.glUniformMatrix4fv(sModelLoc, 1, false, Mat4.scaleYAtBase(seg.curScale), 0)
                GLES30.glBindVertexArray(seg.mesh.vao)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, seg.mesh.count)
            }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        }

        // PASS 2: 柔和背景渐变
        GLES30.glViewport(0, 0, w, h)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(progBg)
        GLES30.glUniform3fv(bTopLoc, 1, pal.bgTop.toArray(), 0)
        GLES30.glUniform3fv(bBotLoc, 1, pal.bgBottom.toArray(), 0)
        GLES30.glBindVertexArray(bgVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        // PASS 3: 主写实光照与 3x3 PCF 柔影渲染
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)

        GLES30.glUseProgram(progMain)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTex)
        GLES30.glUniform1i(mShadowMapLoc, 0)
        GLES30.glUniformMatrix4fv(mViewProjLoc, 1, false, viewProj, 0)
        GLES30.glUniformMatrix4fv(mLightVpLoc, 1, false, lightVP, 0)
        GLES30.glUniform3f(mCamPosLoc, eye.x, eye.y, eye.z)
        GLES30.glUniform3fv(mSunDirLoc, 1, sunN, 0)
        GLES30.glUniform3fv(mSunColorLoc, 1, pal.sunColor.toArray(), 0)
        GLES30.glUniform3fv(mSkyColorLoc, 1, pal.skyColor.toArray(), 0)
        GLES30.glUniform3fv(mGroundColorLoc, 1, pal.groundColor.toArray(), 0)
        GLES30.glUniform3fv(mFloorLineLoc, 1, pal.floorLine.toArray(), 0)
        GLES30.glUniform3fv(mAccentLoc, 1, pal.accent.toArray(), 0)
        GLES30.glUniform3fv(mBgColorLoc, 1, pal.bgBottom.toArray(), 0)
        GLES30.glUniform1f(mAmbientMulLoc, pal.ambientMul)
        GLES30.glUniform1f(mShadowStrengthLoc, if (useShadow) pal.shadowStrength else 0f)
        GLES30.glUniform1f(mSelectedIdLoc, selectedIdx.toFloat())
        GLES30.glUniform1f(mFocusDimLoc, 0.24f)
        GLES30.glUniform1f(mTimeLoc, animTime)
        GLES30.glUniform1f(mOffsetXLoc, stationOffsetX)
        GLES30.glUniform1f(mOffsetZLoc, stationOffsetZ)
        GLES30.glUniform1f(mAlphaLoc, 1.0f)

        GLES30.glUniformMatrix4fv(mModelLoc, 1, false, idMat, 0)
        GLES30.glBindVertexArray(opaque.vao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, opaque.count)

        for (seg in wallGpus) {
            GLES30.glUniformMatrix4fv(mModelLoc, 1, false, Mat4.scaleYAtBase(seg.curScale), 0)
            GLES30.glBindVertexArray(seg.mesh.vao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, seg.mesh.count)
        }

        // PASS 4: 半透明磨砂玻璃门扇与高拍仪柔和扫描光区
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glUniformMatrix4fv(mModelLoc, 1, false, idMat, 0)
        GLES30.glUniform1f(mAlphaLoc, 0.36f)
        GLES30.glBindVertexArray(glass.vao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, glass.count)

        // PASS 5: A* 流动导航路径丝带与选中货架脉冲光环
        if (pulseGpu != null || routeInGpu != null || routeOutGpu != null) {
            GLES30.glUseProgram(progFx)
            GLES30.glUniformMatrix4fv(fViewProjLoc, 1, false, viewProj, 0)
            GLES30.glUniform1f(fTimeLoc, animTime)

            pulseGpu?.let { mesh ->
                GLES30.glUniform1i(fFxModeLoc, 1)
                GLES30.glBindVertexArray(mesh.vao)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, mesh.count)
            }
            routeOutGpu?.let { mesh ->
                GLES30.glUniform1i(fFxModeLoc, 0)
                GLES30.glBindVertexArray(mesh.vao)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, mesh.count)
            }
            routeInGpu?.let { mesh ->
                GLES30.glUniform1i(fFxModeLoc, 0)
                GLES30.glBindVertexArray(mesh.vao)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, mesh.count)
            }
        }

        GLES30.glDepthMask(true)
        GLES30.glBindVertexArray(0)

        // 仅当视图矩阵或缩放百分比发生变化时通知 2D 标牌叠层重绘，避免静止帧触发多余重组
        if (sizeChanged || hasMatrixChanged(viewProj) || lastReportedZoom != zoomPct) {
            sizeChanged = false
            lastReportedZoom = zoomPct
            lastReportedViewProj = viewProj.copyOf()
            val snap = ShelfCameraSnapshot(
                viewProj = viewProj.copyOf(),
                invViewProj = Mat4.invert(viewProj),
                widthPx = w,
                heightPx = h,
                zoomPercent = zoomPct,
                canZoomIn = canZoomIn,
                canZoomOut = canZoomOut,
                revision = ++snapshotRevision,
            )
            controller.latestSnapshot.set(snap)
            mainHandler.post { controller.onSnapshotUpdated?.invoke(snap) }
        }

        // 有运动或处于选中脉冲/流光状态（且未开启减弱动效）才继续调度下一帧，静止时彻底省电休眠
        val hasContinuousSelectionAnim = !reduceMotion && selectedIdx >= 0
        return camMoving || wallsMoving || hasContinuousSelectionAnim
    }

    private fun hasMatrixChanged(vp: FloatArray): Boolean {
        val prev = lastReportedViewProj ?: return true
        for (i in 0 until 16) {
            if (abs(prev[i] - vp[i]) > 1e-4f) return true
        }
        return false
    }

    private fun uploadMainMesh(mesh: MeshData3D): GpuMesh {
        val vaos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        val vbos = IntArray(4)
        GLES30.glGenBuffers(4, vbos, 0)
        GLES30.glBindVertexArray(vaos[0])
        bindFloatAttrib(vbos[0], 0, 3, mesh.positions)
        bindFloatAttrib(vbos[1], 1, 3, mesh.normals)
        bindFloatAttrib(vbos[2], 2, 3, mesh.colors)
        bindFloatAttrib(vbos[3], 3, 4, mesh.metas)
        GLES30.glBindVertexArray(0)
        return GpuMesh(vaos[0], vbos, mesh.vertexCount)
    }

    private fun uploadFxMesh(mesh: FxMeshData3D): GpuMesh {
        val vaos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        val vbos = IntArray(3)
        GLES30.glGenBuffers(3, vbos, 0)
        GLES30.glBindVertexArray(vaos[0])
        bindFloatAttrib(vbos[0], 0, 3, mesh.positions)
        bindFloatAttrib(vbos[1], 1, 2, mesh.uvs)
        bindFloatAttrib(vbos[2], 2, 4, mesh.colors)
        GLES30.glBindVertexArray(0)
        return GpuMesh(vaos[0], vbos, mesh.vertexCount)
    }

    private fun bindFloatAttrib(vbo: Int, loc: Int, size: Int, data: FloatArray) {
        val buf: FloatBuffer = ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(data)
                position(0)
            }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(loc)
        GLES30.glVertexAttribPointer(loc, size, GLES30.GL_FLOAT, false, 0, 0)
    }

    private fun buildProgram(vsSrc: String, fsSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSrc)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val status = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (status[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(prog)
            GLES30.glDeleteProgram(prog)
            error("GLSL link failed: $log")
        }
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            error("GLSL compile failed: $log")
        }
        return shader
    }

    private fun releaseGlResources() {
        opaqueGpu?.dispose()
        glassGpu?.dispose()
        wallGpus.forEach { it.mesh.dispose() }
        pulseGpu?.dispose()
        routeInGpu?.dispose()
        routeOutGpu?.dispose()
        if (bgVao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(bgVao), 0)
        if (shadowFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(shadowFbo), 0)
        if (shadowTex != 0) GLES30.glDeleteTextures(1, intArrayOf(shadowTex), 0)
        if (progShadow != 0) GLES30.glDeleteProgram(progShadow)
        if (progMain != 0) GLES30.glDeleteProgram(progMain)
        if (progFx != 0) GLES30.glDeleteProgram(progFx)
        if (progBg != 0) GLES30.glDeleteProgram(progBg)
    }

    private fun releaseEgl() {
        if (eglDisplay !== EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface !== EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
            if (eglContext !== EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
            EGL14.eglTerminate(eglDisplay)
        }
        eglSurface = EGL14.EGL_NO_SURFACE
        eglContext = EGL14.EGL_NO_CONTEXT
        eglDisplay = EGL14.EGL_NO_DISPLAY
    }

    private companion object {
        const val EGL_OPENGL_ES3_BIT = 0x0040

        const val SHADOW_VS = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 3) in vec4 aMeta;
uniform mat4 uLightVP;
uniform mat4 uModel;
uniform float uSelectedId;
uniform float uTime;
void main() {
    vec3 p = aPos;
    if (uSelectedId >= 0.0 && abs(aMeta.z - uSelectedId) < 0.25) {
        p.y += 0.08 + 0.025 * sin(uTime * 3.8);
    }
    gl_Position = uLightVP * uModel * vec4(p, 1.0);
}"""

        const val SHADOW_FS = """#version 300 es
precision mediump float;
void main() {}"""

        const val MAIN_VS = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNorm;
layout(location = 2) in vec3 aColor;
layout(location = 3) in vec4 aMeta;
uniform mat4 uViewProj;
uniform mat4 uLightVP;
uniform mat4 uModel;
uniform float uSelectedId;
uniform float uTime;
out vec3 vWorldPos;
out vec3 vNorm;
out vec3 vColor;
out vec4 vMeta;
out vec4 vLightSpace;
out float vIsSel;
void main() {
    vec3 p = aPos;
    float isSel = (uSelectedId >= 0.0 && abs(aMeta.z - uSelectedId) < 0.25) ? 1.0 : 0.0;
    if (isSel > 0.5) {
        p.y += 0.08 + 0.025 * sin(uTime * 3.8);
    }
    vec4 world = uModel * vec4(p, 1.0);
    vWorldPos = world.xyz;
    mat3 nMat = mat3(uModel);
    vNorm = normalize(vec3(
        aNorm.x / max(length(nMat[0]), 0.0001),
        aNorm.y / max(length(nMat[1]), 0.0001),
        aNorm.z / max(length(nMat[2]), 0.0001)
    ));
    vColor = aColor;
    vMeta = aMeta;
    vLightSpace = uLightVP * world;
    vIsSel = isSel;
    gl_Position = uViewProj * world;
}"""

        const val MAIN_FS = """#version 300 es
precision highp float;
in vec3 vWorldPos;
in vec3 vNorm;
in vec3 vColor;
in vec4 vMeta;
in vec4 vLightSpace;
in float vIsSel;

uniform sampler2D uShadowMap;
uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform vec3 uSkyColor;
uniform vec3 uGroundColor;
uniform vec3 uFloorLineColor;
uniform vec3 uAccentColor;
uniform vec3 uBgColor;
uniform float uAmbientMul;
uniform float uShadowStrength;
uniform float uSelectedId;
uniform float uFocusDim;
uniform float uTime;
uniform float uStationOffsetX;
uniform float uStationOffsetZ;
uniform float uAlpha;

out vec4 fragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float calcShadow(vec4 lightSpace, vec3 N, vec3 L) {
    vec3 proj = lightSpace.xyz / lightSpace.w;
    proj = proj * 0.5 + 0.5;
    if (proj.z > 1.0 || proj.x < 0.0 || proj.x > 1.0 || proj.y < 0.0 || proj.y > 1.0) return 0.0;
    float bias = max(0.0022 * (1.0 - dot(N, L)), 0.00075);
    vec2 texel = 1.0 / vec2(textureSize(uShadowMap, 0));
    float shadow = 0.0;
    for (int x = -1; x <= 1; x++) {
        for (int y = -1; y <= 1; y++) {
            float d = texture(uShadowMap, proj.xy + vec2(float(x), float(y)) * texel * 1.45).r;
            shadow += (proj.z - bias > d) ? 1.0 : 0.0;
        }
    }
    return shadow / 9.0;
}

void main() {
    vec3 N = normalize(vNorm);
    vec3 V = normalize(uCamPos - vWorldPos);
    vec3 L = normalize(uSunDir);
    vec3 baseCol = vColor;
    float specPow = mix(14.0, 68.0, vMeta.x);
    float specAmt = vMeta.x;
    float emissive = vMeta.y;
    int matTag = int(vMeta.w + 0.5);

    vec2 gridXZ = vec2(vWorldPos.x + uStationOffsetX, vWorldPos.z + uStationOffsetZ);
    if (matTag == 1) {
        // 写实水磨石地砖与抗锯齿接缝
        vec2 g1 = abs(fract(gridXZ - 0.5) - 0.5) / max(fwidth(gridXZ), vec2(0.002));
        float line1 = 1.0 - min(min(g1.x, g1.y), 1.0);
        float tileId = hash21(floor(gridXZ));
        float speck = hash21(floor(gridXZ * 14.0));
        baseCol *= (0.975 + 0.032 * tileId) * (0.985 + 0.025 * speck);
        baseCol = mix(baseCol, uFloorLineColor, line1 * 0.52);
    } else if (matTag == 2) {
        // 瓦楞纸箱细腻纤维颗粒
        float grain = hash21(floor(vWorldPos.xz * 24.0 + vWorldPos.y * 16.0));
        baseCol *= (0.96 + 0.06 * grain);
    }

    vec3 albedo = pow(max(baseCol, vec3(0.0)), vec3(2.2));
    vec3 sunColLin = pow(max(uSunColor, vec3(0.0)), vec3(2.2)) * 1.50;
    vec3 skyColLin = pow(max(uSkyColor, vec3(0.0)), vec3(2.2)) * 1.15;
    vec3 gndColLin = pow(max(uGroundColor, vec3(0.0)), vec3(2.2)) * 0.95;
    vec3 accColLin = pow(max(uAccentColor, vec3(0.0)), vec3(2.2));

    float NdotL = max(dot(N, L), 0.0);
    vec3 fillDir = normalize(vec3(-L.x * 0.75, 0.55, -L.z * 0.75));
    float fillDiff = max(dot(N, fillDir), 0.0) * 0.30;
    float shadow = (matTag == 5 || uShadowStrength <= 0.001) ? 0.0 : calcShadow(vLightSpace, N, L) * uShadowStrength;

    float contactAO = (matTag == 1) ? 1.0 : mix(0.76, 1.0, clamp(vWorldPos.y * 2.1, 0.0, 1.0));
    float hemiMix = N.y * 0.5 + 0.5;
    vec3 hemi = mix(gndColLin, skyColLin, hemiMix) * uAmbientMul * contactAO;

    vec3 H = normalize(L + V);
    float spec = pow(max(dot(N, H), 0.0), specPow) * specAmt * (1.0 - shadow * 0.85);
    float fresnel = pow(1.0 - max(dot(N, V), 0.0), 3.0);
    vec3 rimCol = mix(skyColLin, accColLin * 1.3, 0.25) * fresnel * 0.10;

    vec3 lit = albedo * (hemi + sunColLin * NdotL * (1.0 - shadow) + skyColLin * fillDiff)
             + sunColLin * spec * 0.36
             + rimCol
             + albedo * emissive * 1.42;

    if (vIsSel > 0.5) {
        float pulse = 0.5 + 0.5 * sin(uTime * 4.2);
        lit = mix(lit, accColLin * 1.25, 0.28 + 0.12 * pulse);
        lit += accColLin * (0.36 * fresnel + 0.10 * pulse);
    } else if (uSelectedId >= 0.0 && vMeta.z >= 0.0 && uFocusDim > 0.01) {
        float lum = dot(lit, vec3(0.299, 0.587, 0.114));
        vec3 bgLin = pow(max(uBgColor, vec3(0.0)), vec3(2.2));
        lit = mix(lit, mix(vec3(lum), bgLin, 0.26), uFocusDim);
    }

    // ACES Filmic 色调映射 + Gamma 转回 sRGB
    lit = (lit * (2.51 * lit + 0.03)) / (lit * (2.43 * lit + 0.59) + 0.14);
    lit = pow(clamp(lit, 0.0, 1.0), vec3(1.0 / 2.2));

    float distCam = length(uCamPos - vWorldPos);
    float fog = smoothstep(56.0, 130.0, distCam);
    lit = mix(lit, uBgColor, fog * 0.40);
    fragColor = vec4(lit, uAlpha);
}"""

        const val FX_VS = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aUv;
layout(location = 2) in vec4 aColor;
uniform mat4 uViewProj;
out vec2 vUv;
out vec4 vColor;
void main() {
    vUv = aUv;
    vColor = aColor;
    gl_Position = uViewProj * vec4(aPos, 1.0);
}"""

        const val FX_FS = """#version 300 es
precision highp float;
in vec2 vUv;
in vec4 vColor;
uniform float uTime;
uniform int uFxMode;
out vec4 fragColor;
void main() {
    if (uFxMode == 0) {
        float edge = 1.0 - smoothstep(0.32, 0.50, abs(vUv.y - 0.5));
        float flow = fract(vUv.x * 1.15 - uTime * 1.85);
        float chevron = abs(vUv.y - 0.5) * 0.72;
        float band = smoothstep(0.18, 0.0, abs(fract(flow - chevron) - 0.5));
        vec3 col = mix(vColor.rgb, vec3(1.0), band * 0.62);
        float alpha = edge * (0.48 + 0.50 * band) * vColor.a;
        fragColor = vec4(col, alpha);
    } else {
        vec2 p = vUv * 2.0 - 1.0;
        float r = length(p);
        if (r > 1.0) discard;
        float wave1 = fract(uTime * 0.72);
        float wave2 = fract(uTime * 0.72 + 0.5);
        float ring1 = smoothstep(0.10, 0.0, abs(r - wave1)) * (1.0 - wave1);
        float ring2 = smoothstep(0.10, 0.0, abs(r - wave2)) * (1.0 - wave2);
        float baseGlow = smoothstep(1.0, 0.35, r) * 0.24;
        float a = clamp(ring1 * 0.85 + ring2 * 0.85 + baseGlow, 0.0, 1.0) * vColor.a;
        fragColor = vec4(vColor.rgb * 1.12, a);
    }
}"""

        const val BG_VS = """#version 300 es
out vec2 vUv;
void main() {
    vec2 p = vec2((gl_VertexID == 1) ? 3.0 : -1.0, (gl_VertexID == 2) ? 3.0 : -1.0);
    vUv = p * 0.5 + 0.5;
    gl_Position = vec4(p, 0.9999, 1.0);
}"""

        const val BG_FS = """#version 300 es
precision mediump float;
in vec2 vUv;
uniform vec3 uTop;
uniform vec3 uBot;
out vec4 fragColor;
void main() {
    vec3 c = mix(uBot, uTop, smoothstep(0.0, 1.0, vUv.y));
    fragColor = vec4(c, 1.0);
}"""
    }
}
