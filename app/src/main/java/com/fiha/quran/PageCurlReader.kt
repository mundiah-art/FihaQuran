package com.fiha.quran

import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private val InvertAndroidFilter = ColorMatrixColorFilter(
    floatArrayOf(
        -1f, 0f, 0f, 0f, 255f,
        0f, -1f, 0f, 0f, 255f,
        0f, 0f, -1f, 0f, 255f,
        0f, 0f, 0f, 1f, 0f
    )
)

private val BacksideDayFilter = ColorMatrixColorFilter(
    floatArrayOf(
        0.35f, 0f, 0f, 0f, 158f,
        0f, 0.34f, 0f, 0f, 152f,
        0f, 0f, 0.32f, 0f, 140f,
        0f, 0f, 0f, 0.42f, 0f
    )
)

private val BacksideNightFilter = ColorMatrixColorFilter(
    floatArrayOf(
        -0.35f, 0f, 0f, 0f, 95f,
        0f, -0.35f, 0f, 0f, 95f,
        0f, 0f, -0.35f, 0f, 98f,
        0f, 0f, 0f, 0.48f, 0f
    )
)

/**
 * Engine Interactive Paper Page Curl (seperti membalik lembaran buku/PDF fisik).
 *
 * Arah Mushaf Arab (RTL):
 * - Tarik dari tepi/sudut KIRI ke arah KANAN -> membalik lembaran saat ini untuk membuka HALAMAN BERIKUTNYA (page + 1).
 * - Tarik dari tepi/sudut KANAN ke arah KIRI -> menarik kembali lembaran HALAMAN SEBELUMNYA (page - 1).
 *
 * Geometri lipatan (Perpendicular Bisector Fold):
 * - Sudut kertas asli `O = (originX, originY)` dilipat ke posisi jari `T = (touchX, touchY)`.
 * - Garis lipatan kertas `L` adalah sumbu tegak lurus di titik tengah `M = (O + T) / 2` dengan vektor normal `N = O - T`.
 * - Semua titik di sisi `O` dari garis `L` telah terangkat: menampilkan halaman di bawahnya + bagian belakang kertas yang tercermin terhadap `L` lengkap dengan bayangan silinder 3D.
 */
@Composable
fun InteractivePageCurlReader(
    currentPage: Int,
    nightMode: Boolean,
    loadPageBitmap: suspend (Int) -> Bitmap?,
    onPageChanged: (Int) -> Unit,
    onSingleTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density

    // Preload current, next, and previous bitmaps
    val currBitmap by produceState<Bitmap?>(initialValue = null, key1 = currentPage) {
        value = loadPageBitmap(currentPage)
    }
    val nextBitmap by produceState<Bitmap?>(initialValue = null, key1 = currentPage + 1) {
        value = if (currentPage < QuranData.TOTAL_PAGES) loadPageBitmap(currentPage + 1) else null
    }
    val prevBitmap by produceState<Bitmap?>(initialValue = null, key1 = currentPage - 1) {
        value = if (currentPage > 1) loadPageBitmap(currentPage - 1) else null
    }

    // Pinch-to-zoom state when not curling
    var zoomScale by remember(currentPage) { mutableFloatStateOf(1f) }
    var zoomOffset by remember(currentPage) { mutableStateOf(Offset.Zero) }

    // Page curl interaction states
    // curlDirection: +1 = flipping to next page (left-to-right drag), -1 = flipping to prev page (right-to-left drag), 0 = idle
    var curlDirection by remember { mutableIntStateOf(0) }
    var originCorner by remember { mutableStateOf(Offset.Zero) }
    var touchPoint by remember { mutableStateOf(Offset.Zero) }
    var isAnimatingRelease by remember { mutableStateOf(false) }

    val animProgress = remember { Animatable(0f) }

    // Reset curl if page changed externally (e.g. via bottom slider)
    LaunchedEffect(currentPage) {
        curlDirection = 0
        isAnimatingRelease = false
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val h = constraints.maxHeight.toFloat().coerceAtLeast(1f)

        val pagePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
        val backsideBitmapPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
        val backsidePaperPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
        val shadowPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
        val creaseLinePaint = remember {
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
            }
        }
        val dstRect = remember { RectF() }
        val reflectMatrix = remember { Matrix() }

        val clipUnderPath = remember { Path() }
        val clipBacksidePath = remember { Path() }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(currentPage, w, h) {
                    val touchSlop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (isAnimatingRelease) return@awaitEachGesture

                        val downPos = down.position
                        var pointerCount = 1
                        var totalDx = 0f
                        var totalDy = 0f
                        var isDraggingCurl = false
                        var isPinching = false
                        val velocityTracker = VelocityTracker()
                        velocityTracker.addPosition(down.uptimeMillis, downPos)

                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break

                            if (pressed.size >= 2) {
                                // Multi-touch pinch zoom
                                isPinching = true
                                isDraggingCurl = false
                                curlDirection = 0
                                val p1 = pressed[0].position
                                val p2 = pressed[1].position
                                val prevP1 = pressed[0].previousPosition
                                val prevP2 = pressed[1].previousPosition
                                val prevDist = (prevP1 - prevP2).getDistance()
                                val currDist = (p1 - p2).getDistance()
                                if (prevDist > 10f) {
                                    val zoomFactor = currDist / prevDist
                                    val newScale = (zoomScale * zoomFactor).coerceIn(1f, 3.5f)
                                    val pan = ((p1 + p2) * 0.5f) - ((prevP1 + prevP2) * 0.5f)
                                    zoomScale = newScale
                                    zoomOffset = if (newScale > 1.02f) zoomOffset + pan else Offset.Zero
                                }
                                pressed.forEach { it.consume() }
                                continue
                            }

                            val change = pressed.first()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val delta = change.positionChange()
                            totalDx += delta.x
                            totalDy += delta.y

                            if (zoomScale > 1.05f) {
                                // Pan when zoomed in
                                if (hypot(totalDx, totalDy) > touchSlop) {
                                    zoomOffset += delta
                                    change.consume()
                                }
                                continue
                            }

                            if (!isDraggingCurl && !isPinching) {
                                val dist = hypot(totalDx, totalDy)
                                if (dist > touchSlop) {
                                    // Determine flip direction from drag gesture or edge touch
                                    if (totalDx > 0f && currentPage < QuranData.TOTAL_PAGES) {
                                        // Dragging Left -> Right: Flip current page from LEFT edge to reveal NEXT page (page + 1)
                                        curlDirection = +1
                                        val cornerY = when {
                                            downPos.y < h * 0.35f -> 0f
                                            downPos.y > h * 0.65f -> h
                                            totalDy < -12f -> h
                                            totalDy > 12f -> 0f
                                            else -> h * 0.85f
                                        }
                                        originCorner = Offset(0f, cornerY)
                                        touchPoint = Offset(
                                            change.position.x.coerceIn(4f, w * 1.8f),
                                            change.position.y.coerceIn(-h * 0.35f, h * 1.35f)
                                        )
                                        isDraggingCurl = true
                                        change.consume()
                                    } else if (totalDx < 0f && currentPage > 1) {
                                        // Dragging Right -> Left: Pull back previous page from RIGHT edge (page - 1)
                                        curlDirection = -1
                                        val cornerY = when {
                                            downPos.y < h * 0.35f -> 0f
                                            downPos.y > h * 0.65f -> h
                                            totalDy < -12f -> h
                                            totalDy > 12f -> 0f
                                            else -> h * 0.85f
                                        }
                                        // For pulling previous page back from right edge, we fold current page from right corner (w, cornerY) to left
                                        originCorner = Offset(w, cornerY)
                                        touchPoint = Offset(
                                            change.position.x.coerceIn(-w * 0.8f, w - 4f),
                                            change.position.y.coerceIn(-h * 0.35f, h * 1.35f)
                                        )
                                        isDraggingCurl = true
                                        change.consume()
                                    }
                                }
                            } else if (isDraggingCurl) {
                                val raw = change.position
                                touchPoint = if (curlDirection == +1) {
                                    // Spine is on the RIGHT edge (x = w). Constrain so spine doesn't rip off.
                                    constrainCurlPoint(
                                        touch = Offset(raw.x.coerceAtLeast(4f), raw.y),
                                        origin = originCorner,
                                        spineX = w,
                                        h = h
                                    )
                                } else {
                                    // Spine is on the LEFT edge (x = 0).
                                    constrainCurlPoint(
                                        touch = Offset(raw.x.coerceAtMost(w - 4f), raw.y),
                                        origin = originCorner,
                                        spineX = 0f,
                                        h = h
                                    )
                                }
                                change.consume()
                            }
                        }

                        // Pointer Up: Handle single tap or animate release of paper curl
                        if (!isDraggingCurl && !isPinching && hypot(totalDx, totalDy) <= touchSlop) {
                            onSingleTap()
                        } else if (isDraggingCurl && curlDirection != 0) {
                            val vx = velocityTracker.calculateVelocity().x
                            val startPt = touchPoint
                            val dir = curlDirection
                            val completeFlip = if (dir == +1) {
                                startPt.x > w * 0.34f || vx > 380f
                            } else {
                                startPt.x < w * 0.66f || vx < -380f
                            }

                            val targetPt = if (completeFlip) {
                                if (dir == +1) {
                                    Offset(w * 1.95f, originCorner.y)
                                } else {
                                    Offset(-w * 0.95f, originCorner.y)
                                }
                            } else {
                                if (dir == +1) {
                                    Offset(2f, originCorner.y)
                                } else {
                                    Offset(w - 2f, originCorner.y)
                                }
                            }

                            isAnimatingRelease = true
                            scope.launch {
                                animProgress.snapTo(0f)
                                animProgress.animateTo(
                                    targetValue = 1f,
                                    animationSpec = tween(
                                        durationMillis = if (completeFlip) 340 else 240,
                                        easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
                                    )
                                ) {
                                    val t = value
                                    touchPoint = Offset(
                                        x = startPt.x + (targetPt.x - startPt.x) * t,
                                        y = startPt.y + (targetPt.y - startPt.y) * t
                                    )
                                }
                                val targetPage = if (completeFlip) {
                                    (currentPage + dir).coerceIn(1, QuranData.TOTAL_PAGES)
                                } else {
                                    currentPage
                                }
                                curlDirection = 0
                                isAnimatingRelease = false
                                if (targetPage != currentPage) {
                                    onPageChanged(targetPage)
                                }
                            }
                        }
                    }
                }
        ) {
            val canvas = drawContext.canvas.nativeCanvas
            val bgCol = if (nightMode) android.graphics.Color.rgb(14, 14, 14) else android.graphics.Color.rgb(251, 248, 239)
            canvas.drawColor(bgCol)
            pagePaint.colorFilter = if (nightMode) InvertAndroidFilter else null

            // Case 1: Idle (no active curl) -> draw current page with zoom/pan
            if (curlDirection == 0) {
                canvas.save()
                if (zoomScale > 1.01f) {
                    canvas.translate(w / 2f + zoomOffset.x, h / 2f + zoomOffset.y)
                    canvas.scale(zoomScale, zoomScale)
                    canvas.translate(-w / 2f, -h / 2f)
                }
                drawPageBitmapFit(canvas, currBitmap, w, h, dstRect, pagePaint, nightMode)
                canvas.restore()
                return@Canvas
            }

            // Case 2: Active Interactive Page Curl
            // topBmp = the sheet being lifted/folded; underBmp = the sheet revealed underneath
            val topBmp = currBitmap
            val underBmp = if (curlDirection == +1) nextBitmap else prevBitmap

            val ox = originCorner.x
            val oy = originCorner.y
            var tx = touchPoint.x
            var ty = touchPoint.y

            val dx = tx - ox
            val dy = ty - oy
            val dist = hypot(dx, dy)
            if (dist < 2f) {
                drawPageBitmapFit(canvas, topBmp, w, h, dstRect, pagePaint, nightMode)
                return@Canvas
            }

            // Fold line L is the perpendicular bisector of segment O -> T:
            // Midpoint M = ((ox + tx)/2, (oy + ty)/2)
            // Unit normal pointing from T toward O (the lifted side): u = (-dx/dist, -dy/dist)
            val mx = (ox + tx) * 0.5f
            val my = (oy + ty) * 0.5f
            val ux = -dx / dist
            val uy = -dy / dist
            // Signed distance of any point P(x,y) to fold line L:
            // d(P) = (x - mx)*ux + (y - my)*uy
            // Points with d(P) > 0 are on the LIFTED side (where underlying page is exposed).

            // 1. Draw the TOP page across the full canvas first
            drawPageBitmapFit(canvas, topBmp, w, h, dstRect, pagePaint, nightMode)

            // Build polygon of the lifted half-plane (d(P) >= 0) clipped to screen [0,w]x[0,h]
            buildHalfPlanePolygon(clipUnderPath, w, h, mx, my, ux, uy)

            // 2. Inside the lifted region, draw the UNDERLYING page + cast shadow from the fold
            canvas.save()
            canvas.clipPath(clipUnderPath.asAndroidPath())
            canvas.drawColor(bgCol)
            drawPageBitmapFit(canvas, underBmp, w, h, dstRect, pagePaint, nightMode)

            // Deep drop shadow cast by the curled paper onto the underlying page along fold line L
            val dropShadowWidth = (dist * 0.28f).coerceIn(18f * density, 75f * density)
            shadowPaint.shader = LinearGradient(
                mx, my,
                mx + ux * dropShadowWidth, my + uy * dropShadowWidth,
                intArrayOf(
                    android.graphics.Color.argb(135, 0, 0, 0),
                    android.graphics.Color.argb(55, 0, 0, 0),
                    android.graphics.Color.argb(0, 0, 0, 0)
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, shadowPaint)
            canvas.restore()

            // 3. Draw the BACKSIDE of the curled sheet (the lifted portion reflected across fold line L)
            // Any point P on the lifted side (d(P) > 0) reflects to P' = P - 2 * d(P) * u, which has d(P') < 0.
            // And only points coming from inside the page bounds [0,w]x[0,h] belong to the curled paper flap!
            buildReflectedFlapPolygon(clipBacksidePath, w, h, mx, my, ux, uy)

            canvas.save()
            // Clip to the unlifted side (d <= 0) intersected with the reflected flap polygon
            canvas.clipPath(clipBacksidePath.asAndroidPath())

            // Base paper tint for the backside of the sheet
            backsidePaperPaint.color = if (nightMode) {
                android.graphics.Color.rgb(34, 35, 38)
            } else {
                android.graphics.Color.rgb(243, 238, 224)
            }
            canvas.drawRect(0f, 0f, w, h, backsidePaperPaint)

            // Reflection matrix across fold line L (through M with normal u = (ux, uy)):
            // Householder reflection: I - 2 * u * u^T
            val r00 = 1f - 2f * ux * ux
            val r01 = -2f * ux * uy
            val r10 = -2f * ux * uy
            val r11 = 1f - 2f * uy * uy
            reflectMatrix.reset()
            reflectMatrix.postTranslate(-mx, -my)
            val mVals = floatArrayOf(
                r00, r01, 0f,
                r10, r11, 0f,
                0f, 0f, 1f
            )
            val householder = Matrix().apply { setValues(mVals) }
            reflectMatrix.postConcat(householder)
            reflectMatrix.postTranslate(mx, my)

            canvas.save()
            canvas.concat(reflectMatrix)
            backsideBitmapPaint.colorFilter = if (nightMode) BacksideNightFilter else BacksideDayFilter
            drawPageBitmapFit(canvas, topBmp, w, h, dstRect, backsideBitmapPaint, nightMode, drawBg = false)
            canvas.restore()

            // 3D Cylindrical Roll Shading on the curled backside flap (highlight + curved shadow near fold line)
            val flapWidth = (dist * 0.5f).coerceAtLeast(16f * density)
            val rollShadeWidth = min(flapWidth, 95f * density)
            shadowPaint.shader = LinearGradient(
                mx, my,
                mx - ux * rollShadeWidth, my - uy * rollShadeWidth,
                if (nightMode) {
                    intArrayOf(
                        android.graphics.Color.argb(120, 0, 0, 0),
                        android.graphics.Color.argb(25, 255, 255, 255),
                        android.graphics.Color.argb(0, 0, 0, 0),
                        android.graphics.Color.argb(95, 0, 0, 0)
                    )
                } else {
                    intArrayOf(
                        android.graphics.Color.argb(75, 0, 0, 0),
                        android.graphics.Color.argb(65, 255, 255, 255),
                        android.graphics.Color.argb(0, 0, 0, 0),
                        android.graphics.Color.argb(55, 0, 0, 0)
                    )
                },
                floatArrayOf(0f, 0.18f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, shadowPaint)

            // Crisp paper edge border on the backside flap
            creaseLinePaint.color = if (nightMode) {
                android.graphics.Color.argb(90, 255, 255, 255)
            } else {
                android.graphics.Color.argb(95, 120, 110, 95)
            }
            canvas.drawPath(clipBacksidePath.asAndroidPath(), creaseLinePaint)
            canvas.restore()

            // 4. Subtle ambient shadow in front of the fold crease on the uncurled top sheet
            val frontCreaseWidth = (dist * 0.12f).coerceIn(8f * density, 28f * density)
            shadowPaint.shader = LinearGradient(
                mx, my,
                mx - ux * frontCreaseWidth, my - uy * frontCreaseWidth,
                intArrayOf(
                    android.graphics.Color.argb(45, 0, 0, 0),
                    android.graphics.Color.argb(0, 0, 0, 0)
                ),
                null,
                Shader.TileMode.CLAMP
            )
            // Draw along the fold line
            val tangentX = -uy * (w + h)
            val tangentY = ux * (w + h)
            canvas.drawLine(
                mx - tangentX, my - tangentY,
                mx + tangentX, my + tangentY,
                creaseLinePaint.apply {
                    color = if (nightMode) {
                        android.graphics.Color.argb(110, 90, 90, 90)
                    } else {
                        android.graphics.Color.argb(120, 175, 165, 148)
                    }
                }
            )
        }
    }
}

/**
 * Menjaga agar titik sentuh `touch` tidak menarik kertas melewati punggung jilid buku (`spineX`),
 * sehingga sudut atas atau bawah punggung buku tetap tertambat seperti jilidan mushaf asli.
 */
private fun constrainCurlPoint(
    touch: Offset,
    origin: Offset,
    spineX: Float,
    h: Float
): Offset {
    var tx = touch.x
    var ty = touch.y

    // Spine anchor point at the same vertical corner (top or bottom of spine)
    val anchorY = if (origin.y <= h * 0.5f) 0f else h
    val spineAnchor = Offset(spineX, anchorY)
    val maxRadius = abs(spineX - origin.x).coerceAtLeast(1f)
    val dx = tx - spineAnchor.x
    val dy = ty - spineAnchor.y
    val dist = hypot(dx, dy)
    if (dist > maxRadius) {
        val ratio = maxRadius / dist
        tx = spineAnchor.x + dx * ratio
        ty = spineAnchor.y + dy * ratio
    }

    // Also constrain against the opposite spine corner so the opposite edge doesn't detach from spine
    val oppAnchorY = if (anchorY == 0f) h else 0f
    val oppSpineAnchor = Offset(spineX, oppAnchorY)
    val maxDiagRadius = hypot(spineX - origin.x, oppAnchorY - origin.y).coerceAtLeast(1f)
    val odx = tx - oppSpineAnchor.x
    val ody = ty - oppSpineAnchor.y
    val odist = hypot(odx, ody)
    if (odist > maxDiagRadius) {
        val ratio = maxDiagRadius / odist
        tx = oppSpineAnchor.x + odx * ratio
        ty = oppSpineAnchor.y + ody * ratio
    }
    return Offset(tx, ty)
}

/**
 * Memotong poligon layar `[0,w]x[0,h]` terhadap setengah bidang `(P - M) . u >= 0`
 * menggunakan algoritma Sutherland-Hodgman polygon clipping.
 */
private fun buildHalfPlanePolygon(
    outPath: Path,
    w: Float,
    h: Float,
    mx: Float,
    my: Float,
    ux: Float,
    uy: Float
) {
    val rect = listOf(
        Offset(0f, 0f),
        Offset(w, 0f),
        Offset(w, h),
        Offset(0f, h)
    )
    val clipped = clipPolygonHalfPlane(rect, mx, my, ux, uy)
    outPath.reset()
    if (clipped.isNotEmpty()) {
        outPath.moveTo(clipped[0].x, clipped[0].y)
        for (i in 1 until clipped.size) {
            outPath.lineTo(clipped[i].x, clipped[i].y)
        }
        outPath.close()
    }
}

/**
 * Membangun poligon bagian belakang kertas yang terlipat:
 * Mengambil bagian halaman `[0,w]x[0,h]` yang berada di sisi terangkat `(P - M) . u >= 0`,
 * lalu mencerminkan seluruh titik sudutnya terhadap garis lipatan `L`.
 */
private fun buildReflectedFlapPolygon(
    outPath: Path,
    w: Float,
    h: Float,
    mx: Float,
    my: Float,
    ux: Float,
    uy: Float
) {
    val rect = listOf(
        Offset(0f, 0f),
        Offset(w, 0f),
        Offset(w, h),
        Offset(0f, h)
    )
    val lifted = clipPolygonHalfPlane(rect, mx, my, ux, uy)
    outPath.reset()
    if (lifted.isNotEmpty()) {
        val first = reflectPoint(lifted[0], mx, my, ux, uy)
        outPath.moveTo(first.x, first.y)
        for (i in 1 until lifted.size) {
            val pt = reflectPoint(lifted[i], mx, my, ux, uy)
            outPath.lineTo(pt.x, pt.y)
        }
        outPath.close()
    }
}

private fun reflectPoint(p: Offset, mx: Float, my: Float, ux: Float, uy: Float): Offset {
    val d = (p.x - mx) * ux + (p.y - my) * uy
    return Offset(p.x - 2f * d * ux, p.y - 2f * d * uy)
}

private fun clipPolygonHalfPlane(
    poly: List<Offset>,
    mx: Float,
    my: Float,
    ux: Float,
    uy: Float
): List<Offset> {
    if (poly.isEmpty()) return emptyList()
    val result = ArrayList<Offset>(8)
    var prev = poly.last()
    var prevDist = (prev.x - mx) * ux + (prev.y - my) * uy

    for (curr in poly) {
        val currDist = (curr.x - mx) * ux + (curr.y - my) * uy
        if (currDist >= 0f) {
            if (prevDist < 0f) {
                val t = prevDist / (prevDist - currDist)
                result.add(
                    Offset(
                        prev.x + (curr.x - prev.x) * t,
                        prev.y + (curr.y - prev.y) * t
                    )
                )
            }
            result.add(curr)
        } else if (prevDist >= 0f) {
            val t = prevDist / (prevDist - currDist)
            result.add(
                Offset(
                    prev.x + (curr.x - prev.x) * t,
                    prev.y + (curr.y - prev.y) * t
                )
            )
        }
        prev = curr
        prevDist = currDist
    }
    return result
}

private fun drawPageBitmapFit(
    canvas: android.graphics.Canvas,
    bmp: Bitmap?,
    w: Float,
    h: Float,
    dstRect: RectF,
    paint: Paint,
    nightMode: Boolean,
    drawBg: Boolean = true
) {
    if (bmp == null) return
    val bw = bmp.width.toFloat().coerceAtLeast(1f)
    val bh = bmp.height.toFloat().coerceAtLeast(1f)
    val scale = min(w / bw, h / bh)
    val dw = bw * scale
    val dh = bh * scale
    val left = (w - dw) * 0.5f
    val top = (h - dh) * 0.5f
    dstRect.set(left, top, left + dw, top + dh)
    canvas.drawBitmap(bmp, null, dstRect, paint)
}
