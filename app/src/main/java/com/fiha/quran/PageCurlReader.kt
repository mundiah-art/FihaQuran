package com.fiha.quran

import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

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
 * Engine Interactive Paper Page Curl bebas jitter:
 * - Lookup bitmap sinkron dari LruCache (`getCachedBitmap`) sehingga saat pergantian halaman selesai,
 *   bitmap halaman baru langsung tersedia di frame yang sama tanpa pernah menjadi `null` (0-frame flicker/jitter).
 * - Koordinat gambar dibulatkan ke integer (`Rect`) agar anti-aliasing teks mushaf tidak bergetar sub-pixel.
 * - Menampilkan nomor halaman angka Arab (١٢٣٤٥٦٧٨٩٠) di bawah tengah mushaf:
 *   1. Nomor halaman keseluruhan (١ - ٦٠٤)
 *   2. Nomor halaman per Juz (١ - ٢٠)
 */
@Composable
fun InteractivePageCurlReader(
    currentPage: Int,
    nightMode: Boolean,
    getCachedBitmap: (Int) -> Bitmap?,
    loadPageBitmap: suspend (Int) -> Bitmap?,
    onPageChanged: (Int) -> Unit,
    onSingleTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density

    // Bump version whenever an async bitmap finishes loading so Canvas redraws immediately
    var cacheVersion by remember { mutableIntStateOf(0) }

    // Synchronous lookup first -> zero frame delay when flipping to an already-preloaded neighbor page!
    val currBitmap = remember(currentPage, cacheVersion) { getCachedBitmap(currentPage) }
    val nextBitmap = remember(currentPage, cacheVersion) {
        if (currentPage < QuranData.TOTAL_PAGES) getCachedBitmap(currentPage + 1) else null
    }
    val prevBitmap = remember(currentPage, cacheVersion) {
        if (currentPage > 1) getCachedBitmap(currentPage - 1) else null
    }

    // Async preload current, next, prev, and 2 pages ahead
    LaunchedEffect(currentPage) {
        for (p in intArrayOf(currentPage, currentPage + 1, currentPage - 1, currentPage + 2)) {
            if (p in 1..QuranData.TOTAL_PAGES && getCachedBitmap(p) == null) {
                launch {
                    if (loadPageBitmap(p) != null) {
                        cacheVersion++
                    }
                }
            }
        }
    }

    // Pinch-to-zoom state when not curling
    var zoomScale by remember(currentPage) { mutableFloatStateOf(1f) }
    var zoomOffset by remember(currentPage) { mutableStateOf(Offset.Zero) }

    // Page curl interaction states
    var curlDirection by remember { mutableIntStateOf(0) }
    var originCorner by remember { mutableStateOf(Offset.Zero) }
    var touchPoint by remember { mutableStateOf(Offset.Zero) }
    var isAnimatingRelease by remember { mutableStateOf(false) }

    val animProgress = remember { Animatable(0f) }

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
        val footerPillPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
        val footerBorderPaint = remember {
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1f * density
            }
        }
        val footerMainTextPaint = remember {
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            }
        }
        val footerSubTextPaint = remember {
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
            }
        }
        val dstRect = remember { Rect() }
        val pillRect = remember { RectF() }
        val reflectMatrix = remember { Matrix() }
        val householderMatrix = remember { Matrix() }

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
                                if (hypot(totalDx, totalDy) > touchSlop) {
                                    zoomOffset += delta
                                    change.consume()
                                }
                                continue
                            }

                            if (!isDraggingCurl && !isPinching) {
                                val dist = hypot(totalDx, totalDy)
                                if (dist > touchSlop) {
                                    if (totalDx > 0f && currentPage < QuranData.TOTAL_PAGES) {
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
                                        curlDirection = -1
                                        val cornerY = when {
                                            downPos.y < h * 0.35f -> 0f
                                            downPos.y > h * 0.65f -> h
                                            totalDy < -12f -> h
                                            totalDy > 12f -> 0f
                                            else -> h * 0.85f
                                        }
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
                                    constrainCurlPoint(
                                        touch = Offset(raw.x.coerceAtLeast(4f), raw.y),
                                        origin = originCorner,
                                        spineX = w,
                                        h = h
                                    )
                                } else {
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

                            // Target point places the fold line completely past the screen edge
                            // so when the animation finishes, the new page is already 100% visible in the exact same position!
                            val targetPt = if (completeFlip) {
                                if (dir == +1) {
                                    Offset(w * 2.02f, originCorner.y)
                                } else {
                                    Offset(-w * 1.02f, originCorner.y)
                                }
                            } else {
                                if (dir == +1) {
                                    Offset(0.5f, originCorner.y)
                                } else {
                                    Offset(w - 0.5f, originCorner.y)
                                }
                            }

                            isAnimatingRelease = true
                            scope.launch {
                                animProgress.snapTo(0f)
                                animProgress.animateTo(
                                    targetValue = 1f,
                                    animationSpec = tween(
                                        durationMillis = if (completeFlip) 320 else 220,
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
                                // Update page FIRST while currBitmap is synchronously cached, then clear curlDirection
                                if (targetPage != currentPage) {
                                    onPageChanged(targetPage)
                                }
                                curlDirection = 0
                                isAnimatingRelease = false
                            }
                        }
                    }
                }
        ) {
            val canvas = drawContext.canvas.nativeCanvas
            val bgCol = if (nightMode) android.graphics.Color.rgb(14, 14, 14) else android.graphics.Color.rgb(251, 248, 239)
            canvas.drawColor(bgCol)
            pagePaint.colorFilter = if (nightMode) InvertAndroidFilter else null

            // Case 1: Idle (no active curl)
            if (curlDirection == 0) {
                canvas.save()
                if (zoomScale > 1.01f) {
                    canvas.translate(w / 2f + zoomOffset.x, h / 2f + zoomOffset.y)
                    canvas.scale(zoomScale, zoomScale)
                    canvas.translate(-w / 2f, -h / 2f)
                }
                drawPageWithArabicFooter(
                    canvas = canvas,
                    bmp = currBitmap,
                    pageNumber = currentPage,
                    w = w,
                    h = h,
                    density = density,
                    dstRect = dstRect,
                    pillRect = pillRect,
                    pagePaint = pagePaint,
                    pillPaint = footerPillPaint,
                    borderPaint = footerBorderPaint,
                    mainTextPaint = footerMainTextPaint,
                    subTextPaint = footerSubTextPaint,
                    nightMode = nightMode,
                    drawFooter = true
                )
                canvas.restore()
                return@Canvas
            }

            // Case 2: Active Interactive Page Curl
            val topBmp = currBitmap
            val underPage = if (curlDirection == +1) {
                (currentPage + 1).coerceAtMost(QuranData.TOTAL_PAGES)
            } else {
                (currentPage - 1).coerceAtLeast(1)
            }
            val underBmp = if (curlDirection == +1) nextBitmap else prevBitmap

            val ox = originCorner.x
            val oy = originCorner.y
            val tx = touchPoint.x
            val ty = touchPoint.y

            val dx = tx - ox
            val dy = ty - oy
            val dist = hypot(dx, dy)
            if (dist < 2f) {
                drawPageWithArabicFooter(
                    canvas = canvas,
                    bmp = topBmp,
                    pageNumber = currentPage,
                    w = w,
                    h = h,
                    density = density,
                    dstRect = dstRect,
                    pillRect = pillRect,
                    pagePaint = pagePaint,
                    pillPaint = footerPillPaint,
                    borderPaint = footerBorderPaint,
                    mainTextPaint = footerMainTextPaint,
                    subTextPaint = footerSubTextPaint,
                    nightMode = nightMode,
                    drawFooter = true
                )
                return@Canvas
            }

            val mx = (ox + tx) * 0.5f
            val my = (oy + ty) * 0.5f
            val ux = -dx / dist
            val uy = -dy / dist

            // 1. Draw the TOP page across the full canvas first
            drawPageWithArabicFooter(
                canvas = canvas,
                bmp = topBmp,
                pageNumber = currentPage,
                w = w,
                h = h,
                density = density,
                dstRect = dstRect,
                pillRect = pillRect,
                pagePaint = pagePaint,
                pillPaint = footerPillPaint,
                borderPaint = footerBorderPaint,
                mainTextPaint = footerMainTextPaint,
                subTextPaint = footerSubTextPaint,
                nightMode = nightMode,
                drawFooter = true
            )

            // Build polygon of the lifted half-plane (d(P) >= 0)
            buildHalfPlanePolygon(clipUnderPath, w, h, mx, my, ux, uy)

            // 2. Inside the lifted region, draw the UNDERLYING page + cast shadow
            canvas.save()
            canvas.clipPath(clipUnderPath.asAndroidPath())
            canvas.drawColor(bgCol)
            drawPageWithArabicFooter(
                canvas = canvas,
                bmp = underBmp,
                pageNumber = underPage,
                w = w,
                h = h,
                density = density,
                dstRect = dstRect,
                pillRect = pillRect,
                pagePaint = pagePaint,
                pillPaint = footerPillPaint,
                borderPaint = footerBorderPaint,
                mainTextPaint = footerMainTextPaint,
                subTextPaint = footerSubTextPaint,
                nightMode = nightMode,
                drawFooter = true
            )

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

            // 3. Draw the BACKSIDE of the curled sheet
            buildReflectedFlapPolygon(clipBacksidePath, w, h, mx, my, ux, uy)

            canvas.save()
            canvas.clipPath(clipBacksidePath.asAndroidPath())

            backsidePaperPaint.color = if (nightMode) {
                android.graphics.Color.rgb(34, 35, 38)
            } else {
                android.graphics.Color.rgb(243, 238, 224)
            }
            canvas.drawRect(0f, 0f, w, h, backsidePaperPaint)

            val r00 = 1f - 2f * ux * ux
            val r01 = -2f * ux * uy
            val r10 = -2f * ux * uy
            val r11 = 1f - 2f * uy * uy
            reflectMatrix.reset()
            reflectMatrix.postTranslate(-mx, -my)
            householderMatrix.setValues(
                floatArrayOf(
                    r00, r01, 0f,
                    r10, r11, 0f,
                    0f, 0f, 1f
                )
            )
            reflectMatrix.postConcat(householderMatrix)
            reflectMatrix.postTranslate(mx, my)

            canvas.save()
            canvas.concat(reflectMatrix)
            backsideBitmapPaint.colorFilter = if (nightMode) BacksideNightFilter else BacksideDayFilter
            drawPageWithArabicFooter(
                canvas = canvas,
                bmp = topBmp,
                pageNumber = currentPage,
                w = w,
                h = h,
                density = density,
                dstRect = dstRect,
                pillRect = pillRect,
                pagePaint = backsideBitmapPaint,
                pillPaint = footerPillPaint,
                borderPaint = footerBorderPaint,
                mainTextPaint = footerMainTextPaint,
                subTextPaint = footerSubTextPaint,
                nightMode = nightMode,
                drawFooter = false
            )
            canvas.restore()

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

            creaseLinePaint.color = if (nightMode) {
                android.graphics.Color.argb(90, 255, 255, 255)
            } else {
                android.graphics.Color.argb(95, 120, 110, 95)
            }
            canvas.drawPath(clipBacksidePath.asAndroidPath(), creaseLinePaint)
            canvas.restore()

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

private fun constrainCurlPoint(
    touch: Offset,
    origin: Offset,
    spineX: Float,
    h: Float
): Offset {
    var tx = touch.x
    var ty = touch.y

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

/**
 * Menggambar halaman mushaf dengan koordinat integer (`Rect`) agar bebas getaran sub-pixel,
 * ditambah Nomor Halaman Angka Arab (١٢٣٤٥٦٧٨٩٠) di bawah tengah mushaf:
 * - Jenis 1: Nomor Halaman Keseluruhan (١ - ٦٠٤)
 * - Jenis 2: Nomor Halaman Per Juz (١ - ٢٠)
 */
internal fun drawPageWithArabicFooter(
    canvas: android.graphics.Canvas,
    bmp: Bitmap?,
    pageNumber: Int,
    w: Float,
    h: Float,
    density: Float,
    dstRect: Rect,
    pillRect: RectF,
    pagePaint: Paint,
    pillPaint: Paint,
    borderPaint: Paint,
    mainTextPaint: Paint,
    subTextPaint: Paint,
    nightMode: Boolean,
    drawFooter: Boolean
) {
    if (bmp != null) {
        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        // Reserve a clean bottom margin for the Arabic page number badge so it never overlaps Quran verses
        val footerReserve = 34f * density
        val availH = (h - footerReserve).coerceAtLeast(1f)
        val scale = min(w / bw, availH / bh)
        val dw = (bw * scale).roundToInt()
        val dh = (bh * scale).roundToInt()
        val left = ((w - dw) * 0.5f).roundToInt()
        val top = ((availH - dh) * 0.5f).roundToInt()
        dstRect.set(left, top, left + dw, top + dh)
        canvas.drawBitmap(bmp, null, dstRect, pagePaint)
    }

    if (drawFooter) {
        val (juz, pageInJuz) = pageInJuzTwenty(pageNumber)
        val totalArabic = pageNumber.toArabicDigits()
        val juzPageArabic = pageInJuz.toArabicDigits()
        val juzNumArabic = juz.toArabicDigits()

        // Teks di bawah tengah mushaf:
        // Baris/Bagian utama: Halaman keseluruhan (misal ٤٢) & Halaman per juz (١ / ٢٠)
        val labelText = "$totalArabic   •   جُزْء $juzNumArabic  ( $juzPageArabic / ٢٠ )"

        mainTextPaint.textSize = 13.5f * density
        mainTextPaint.color = if (nightMode) {
            android.graphics.Color.rgb(230, 225, 210)
        } else {
            android.graphics.Color.rgb(45, 38, 28)
        }

        val textWidth = mainTextPaint.measureText(labelText)
        val padH = 14f * density
        val pillW = textWidth + padH * 2f
        val pillH = 24f * density
        val centerX = w * 0.5f
        val bottomY = h - 10f * density
        val topY = bottomY - pillH

        pillRect.set(centerX - pillW * 0.5f, topY, centerX + pillW * 0.5f, bottomY)

        pillPaint.color = if (nightMode) {
            android.graphics.Color.argb(215, 28, 28, 30)
        } else {
            android.graphics.Color.argb(230, 244, 238, 223)
        }
        borderPaint.color = if (nightMode) {
            android.graphics.Color.argb(110, 190, 175, 140)
        } else {
            android.graphics.Color.argb(140, 175, 158, 125)
        }

        val radius = pillH * 0.5f
        canvas.drawRoundRect(pillRect, radius, radius, pillPaint)
        canvas.drawRoundRect(pillRect, radius, radius, borderPaint)

        val fm = mainTextPaint.fontMetrics
        val textBaseline = pillRect.centerY() - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(labelText, centerX, textBaseline, mainTextPaint)
    }
}
