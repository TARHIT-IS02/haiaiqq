package com.tzerone.tzphotoedit.engine

import android.content.Context
import android.graphics.Color
import android.graphics.PointF
import android.graphics.RectF
import com.tzerone.tzphotoedit.model.BoundedShapeLabel
import com.tzerone.tzphotoedit.model.CanvasLayer
import com.tzerone.tzphotoedit.model.FillType
import com.tzerone.tzphotoedit.model.MediaImportHelper
import com.tzerone.tzphotoedit.model.ProjectState
import com.tzerone.tzphotoedit.model.ShapeLayer
import com.tzerone.tzphotoedit.model.StrokeConfig
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class ShaperPoint(val x: Float, val y: Float)

enum class RecognizedShaperKind(val displayName: String, val shapeLabel: BoundedShapeLabel, val forceSquare: Boolean = false) {
    CIRCLE("Circle", BoundedShapeLabel.OVAL, forceSquare = true),
    ELLIPSE("Ellipse", BoundedShapeLabel.OVAL, forceSquare = false),
    SQUARE("Square", BoundedShapeLabel.RECT, forceSquare = true),
    RECTANGLE("Rectangle", BoundedShapeLabel.RECT, forceSquare = false),
    TRIANGLE("Triangle", BoundedShapeLabel.TRI1, forceSquare = false),
    RIGHT_TRIANGLE("Right Triangle", BoundedShapeLabel.TRI2, forceSquare = false),
    DIAMOND("Diamond", BoundedShapeLabel.DIAMOND, forceSquare = false),
    PENTAGON("Pentagon", BoundedShapeLabel.PENT, forceSquare = false),
    HEXAGON("Hexagon", BoundedShapeLabel.HEX, forceSquare = false),
    OCTAGON("Octagon", BoundedShapeLabel.OCT, forceSquare = false),
    STAR("Star", BoundedShapeLabel.STAR, forceSquare = false),
    HEART("Heart", BoundedShapeLabel.HEART, forceSquare = false),
    LIGHTNING("Lightning", BoundedShapeLabel.LIGHTNING, forceSquare = false),
    DROPLET("Droplet", BoundedShapeLabel.DROP, forceSquare = false),
    HALF_ARC("Half Arc", BoundedShapeLabel.ARC, forceSquare = false),
    ARROW("Arrow", BoundedShapeLabel.ARROW, forceSquare = false),
    DOUBLE_ARROW("Double Arrow", BoundedShapeLabel.DARROW, forceSquare = false),
    VERTICAL_ARROW("Vert Arrow", BoundedShapeLabel.VARROW, forceSquare = false),
    SPEECH_BUBBLE("Speech Bubble", BoundedShapeLabel.BUBBLE1, forceSquare = false),
    ROUND_BUBBLE("Round Bubble", BoundedShapeLabel.BUBBLE2, forceSquare = false),
    THOUGHT_BUBBLE("Thought", BoundedShapeLabel.BUBBLE3, forceSquare = false),
    RIBBON_BANNER("Banner", BoundedShapeLabel.EXIT, forceSquare = false),
    SIGNPOST("Signpost", BoundedShapeLabel.POST, forceSquare = false),
    CURVED_SIGN("Curved Sign", BoundedShapeLabel.CPOST, forceSquare = false),
    LINE("Line", BoundedShapeLabel.LINE, forceSquare = false)
}

sealed class ShaperGesture {
    data class Scribble(
        val minX: Float,
        val minY: Float,
        val maxX: Float,
        val maxY: Float
    ) : ShaperGesture()

    data class Recognized(
        val kind: RecognizedShaperKind,
        val cx: Float,
        val cy: Float,
        val width: Float,
        val height: Float,
        val isOpenStroke: Boolean
    ) : ShaperGesture()

    data class OpenStroke(
        val minX: Float,
        val minY: Float,
        val maxX: Float,
        val maxY: Float
    ) : ShaperGesture()
}

data class ShaperExecutionResult(
    val project: ProjectState,
    val selectedLayerIds: Set<String>,
    val statusMessage: String,
    val isShapeCreation: Boolean = false
)

/**
 * Adobe Illustrator-style Shaper Engine:
 * - Recognizes freehand gestures into clean geometric shapes (Circle, Ellipse, Square, Rectangle,
 *   Triangle, Diamond, Pentagon, Hexagon, Octagon, Star, Line) with tolerance for natural
 *   hand-drawn imperfections, minor edge curvature, and crooked lines.
 * - Detects scribble gestures to punch/remove overlapping areas or shapes.
 * - Merges overlapping shapes when stroking across them.
 */
object ShaperEngine {

    fun analyzeStroke(rawPoints: List<ShaperPoint>): ShaperGesture? {
        if (rawPoints.size < 2) return null
        val filtered = resampleAndFilter(rawPoints, minStep = 4f)
        if (filtered.size < 2) return null
        val pts = smoothStroke(filtered, passes = 1)

        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var totalLen = 0f

        for (i in filtered.indices) {
            val p = filtered[i]
            if (p.x < minX) minX = p.x
            if (p.y < minY) minY = p.y
            if (p.x > maxX) maxX = p.x
            if (p.y > maxY) maxY = p.y
            if (i > 0) {
                totalLen += hypot(p.x - filtered[i - 1].x, p.y - filtered[i - 1].y)
            }
        }

        val w = (maxX - minX).coerceAtLeast(1f)
        val h = (maxY - minY).coerceAtLeast(1f)
        val diag = hypot(w, h).coerceAtLeast(1f)
        if (diag < 18f || totalLen < 18f) return null

        val start = pts.first()
        val end = pts.last()
        val endDist = hypot(end.x - start.x, end.y - start.y)

        // 1. Scribble detection: dense chaotic back-and-forth scribbling (avoid swallowing lightning bolts)
        val reversals = countDirectionReversals(filtered, stepDist = max(8f, diag * 0.06f))
        if (reversals >= 5 && totalLen > diag * 2.25f) {
            return ShaperGesture.Scribble(minX, minY, maxX, maxY)
        }

        val isClosed = endDist <= diag * 0.50f && totalLen >= diag * 1.55f
        val cx = (minX + maxX) * 0.5f
        val cy = (minY + maxY) * 0.5f

        // 2. Open stroke: check straight line, half arc, lightning bolt, arrows, or general open stroke (for merging)
        if (!isClosed) {
            val maxPerpDist = maxPerpendicularDistance(pts, start, end)
            if (endDist > diag * 0.65f && maxPerpDist <= diag * 0.14f) {
                return ShaperGesture.Recognized(
                    kind = RecognizedShaperKind.LINE,
                    cx = cx,
                    cy = cy,
                    width = w.coerceAtLeast(24f),
                    height = h.coerceAtLeast(16f),
                    isOpenStroke = true
                )
            }
            // Half arc: smooth open arch with endpoints near same vertical/horizontal baseline
            if (isHalfArcGesture(pts, minX, minY, maxX, maxY, w, h, endDist, diag)) {
                return ShaperGesture.Recognized(
                    kind = RecognizedShaperKind.HALF_ARC,
                    cx = cx,
                    cy = cy,
                    width = w.coerceAtLeast(48f),
                    height = h.coerceAtLeast(32f),
                    isOpenStroke = true
                )
            }
            // Open zigzag lightning bolt (tall, sharp alternating diagonal reversals)
            if (isOpenLightningGesture(pts, w, h, diag, reversals)) {
                return ShaperGesture.Recognized(
                    kind = RecognizedShaperKind.LIGHTNING,
                    cx = cx,
                    cy = cy,
                    width = max(w, h * 0.55f).coerceAtLeast(36f),
                    height = h.coerceAtLeast(48f),
                    isOpenStroke = true
                )
            }
            return ShaperGesture.OpenStroke(minX, minY, maxX, maxY)
        }

        // 3. Closed shape recognition with multi-feature geometric analysis
        val rx = (w * 0.5f).coerceAtLeast(1f)
        val ry = (h * 0.5f).coerceAtLeast(1f)
        val aspect = min(w, h) / max(w, h)

        val normRadii = FloatArray(pts.size)
        var normSum = 0f
        var rectSqSum = 0f
        var ellSqSum = 0f
        for (i in pts.indices) {
            val p = pts[i]
            val nx = (p.x - cx) / rx
            val ny = (p.y - cy) / ry
            val nr = hypot(nx, ny)
            normRadii[i] = nr
            normSum += nr

            val dxEdge = min(abs(p.x - minX) / rx, abs(p.x - maxX) / rx)
            val dyEdge = min(abs(p.y - minY) / ry, abs(p.y - maxY) / ry)
            val dRect = min(dxEdge, dyEdge)
            rectSqSum += dRect * dRect

            val dEll = abs(nr - 1f)
            ellSqSum += dEll * dEll
        }
        val normMean = (normSum / pts.size).coerceAtLeast(0.001f)
        var normVar = 0f
        for (r in normRadii) {
            val d = r - normMean
            normVar += d * d
        }
        val normCv = sqrt(normVar / pts.size) / normMean
        val rectErr = sqrt(rectSqSum / pts.size)
        val ellErr = sqrt(ellSqSum / pts.size)

        val polyArea = polygonArea(pts)
        val areaRatio = polyArea / max(1f, w * h)

        val simplified = simplifyClosedPolygon(pts, epsilon = diag * 0.065f, diag = diag)
        val cornerCount = simplified.size
        val simpArea = polygonArea(simplified).coerceAtLeast(1f)
        val triRatio = if (cornerCount >= 3) maxTriangleArea(simplified) / simpArea else 0f

        // Advanced template recognition before basic polygons (all 25 Shaper shapes supported)
        val specialKind = detectSpecialClosedShape(pts, simplified, minX, minY, maxX, maxY, cx, cy, w, h, diag, aspect, areaRatio, normCv, rectErr, ellErr)
        if (specialKind != null) {
            val finalW = if (specialKind.forceSquare) (w + h) * 0.5f else w
            val finalH = if (specialKind.forceSquare) finalW else h
            return ShaperGesture.Recognized(specialKind, cx, cy, finalW, finalH, isOpenStroke = false)
        }

        // Star check: alternating peaks & valleys in radial distance
        if (cornerCount in 8..12) {
            var alternations = 0
            for (i in simplified.indices) {
                val prev = simplified[(i - 1 + cornerCount) % cornerCount]
                val curr = simplified[i]
                val next = simplified[(i + 1) % cornerCount]
                val rPrev = hypot(prev.x - cx, prev.y - cy)
                val rCurr = hypot(curr.x - cx, curr.y - cy)
                val rNext = hypot(next.x - cx, next.y - cy)
                if ((rCurr > rPrev * 1.15f && rCurr > rNext * 1.15f) ||
                    (rCurr < rPrev * 0.85f && rCurr < rNext * 0.85f)
                ) {
                    alternations++
                }
            }
            if (alternations >= 6) {
                val size = max(w, h)
                return ShaperGesture.Recognized(RecognizedShaperKind.STAR, cx, cy, size, size, isOpenStroke = false)
            }
        }

        val kind = when {
            cornerCount == 3 -> {
                if (isRightTriangle(simplified)) RecognizedShaperKind.RIGHT_TRIANGLE
                else RecognizedShaperKind.TRIANGLE
            }
            cornerCount == 4 -> {
                if (isDiamondOrientation(simplified, cx, cy, w, h) && areaRatio < 0.65f) {
                    RecognizedShaperKind.DIAMOND
                } else if (areaRatio < 0.62f && triRatio >= 0.87f && rectErr > 0.14f) {
                    // Imperfect 3-sided hand-drawn triangle with one slightly bowed side
                    RecognizedShaperKind.TRIANGLE
                } else if (aspect >= 0.82f) {
                    RecognizedShaperKind.SQUARE
                } else {
                    RecognizedShaperKind.RECTANGLE
                }
            }
            // Imperfect triangle with 1-2 extra vertices from hand jitter or closure hook
            cornerCount in 5..6 && areaRatio < 0.62f && triRatio >= 0.86f && rectErr > 0.14f -> {
                RecognizedShaperKind.TRIANGLE
            }
            // Hand-drawn square/rectangle with slightly bowed edges that caused extra RDP vertices
            rectErr < ellErr * 0.92f && areaRatio >= 0.76f -> {
                if (aspect >= 0.82f) RecognizedShaperKind.SQUARE else RecognizedShaperKind.RECTANGLE
            }
            // Smooth circle or ellipse
            normCv < 0.14f && ellErr <= rectErr * 1.15f -> {
                if (aspect >= 0.80f) RecognizedShaperKind.CIRCLE else RecognizedShaperKind.ELLIPSE
            }
            cornerCount == 5 -> RecognizedShaperKind.PENTAGON
            cornerCount == 6 -> RecognizedShaperKind.HEXAGON
            cornerCount in 7..8 -> {
                if (normCv < 0.15f && ellErr < rectErr) {
                    if (aspect >= 0.80f) RecognizedShaperKind.CIRCLE else RecognizedShaperKind.ELLIPSE
                } else {
                    RecognizedShaperKind.OCTAGON
                }
            }
            else -> {
                if (normCv < 0.18f && ellErr <= rectErr) {
                    if (aspect >= 0.80f) RecognizedShaperKind.CIRCLE else RecognizedShaperKind.ELLIPSE
                } else if (aspect >= 0.82f) {
                    RecognizedShaperKind.SQUARE
                } else {
                    RecognizedShaperKind.RECTANGLE
                }
            }
        }

        val finalW = if (kind.forceSquare) (w + h) * 0.5f else w
        val finalH = if (kind.forceSquare) finalW else h
        return ShaperGesture.Recognized(kind, cx, cy, finalW, finalH, isOpenStroke = false)
    }

    fun executeShaperStroke(
        context: Context,
        project: ProjectState,
        rawPoints: List<PointF>,
        defaultFillColor: Int = Color.WHITE
    ): ShaperExecutionResult? {
        if (rawPoints.size < 2) return null
        val shaperPts = rawPoints.map { ShaperPoint(it.x, it.y) }
        val gesture = analyzeStroke(shaperPts) ?: return null

        val strokeRect = RectF(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (p in rawPoints) {
            if (p.x < strokeRect.left) strokeRect.left = p.x
            if (p.y < strokeRect.top) strokeRect.top = p.y
            if (p.x > strokeRect.right) strokeRect.right = p.x
            if (p.y > strokeRect.bottom) strokeRect.bottom = p.y
        }
        strokeRect.inset(-10f, -10f)

        val touchedLayers = findLayersTouchedByStroke(project, rawPoints, strokeRect)

        // Case 1: Scribble -> punch/remove overlapping areas or scribbled shapes
        if (gesture is ShaperGesture.Scribble) {
            if (touchedLayers.isEmpty()) return null
            if (touchedLayers.size >= 2) {
                val ids = touchedLayers.mapTo(LinkedHashSet()) { it.id }
                val intersectRes = VectorBooleanEngine.executeBooleanOp(context, project, ids, VectorBooleanOp.INTERSECT)
                if (intersectRes != null) {
                    val exclRes = VectorBooleanEngine.executeBooleanOp(context, project, ids, VectorBooleanOp.EXCLUDE)
                    val exclId = exclRes?.second
                    if (exclRes != null && exclId != null) {
                        return ShaperExecutionResult(
                            project = exclRes.first,
                            selectedLayerIds = setOf(exclId),
                            statusMessage = "Removed overlapping area",
                            isShapeCreation = false
                        )
                    }
                }
            }
            val removeIds = touchedLayers.mapTo(HashSet()) { it.id }
            val remaining = project.layers.filterNot { it.id in removeIds }
            return ShaperExecutionResult(
                project = project.copy(layers = remaining),
                selectedLayerIds = emptySet(),
                statusMessage = if (removeIds.size == 1) "Removed shape" else "Removed ${removeIds.size} shapes",
                isShapeCreation = false
            )
        }

        // Case 2: Open stroke (or line) drawn across 2+ overlapping shapes -> Merge (Unite)
        val isOpen = gesture is ShaperGesture.OpenStroke || (gesture is ShaperGesture.Recognized && gesture.isOpenStroke)
        if (isOpen && touchedLayers.size >= 2) {
            val ids = touchedLayers.mapTo(LinkedHashSet()) { it.id }
            val uniteRes = VectorBooleanEngine.executeBooleanOp(context, project, ids, VectorBooleanOp.UNITE)
            val uniteId = uniteRes?.second
            if (uniteRes != null && uniteId != null) {
                return ShaperExecutionResult(
                    project = uniteRes.first,
                    selectedLayerIds = setOf(uniteId),
                    statusMessage = "Merged ${touchedLayers.size} shapes",
                    isShapeCreation = false
                )
            }
        }

        // Case 3: Recognized geometric shape -> insert new ShapeLayer silently with colorEnabled = true
        if (gesture is ShaperGesture.Recognized) {
            val newId = "shape_${System.currentTimeMillis()}_${MediaImportHelper.nextSequenceId()}"
            val isLine = gesture.kind == RecognizedShaperKind.LINE
            val newLayer = ShapeLayer(
                id = newId,
                name = gesture.kind.displayName,
                x = gesture.cx,
                y = gesture.cy,
                width = gesture.width.coerceAtLeast(36f),
                height = if (isLine) 4f else gesture.height.coerceAtLeast(36f),
                shapeLabel = gesture.kind.shapeLabel,
                fillType = FillType.COLOR,
                colorEnabled = !isLine,
                color = defaultFillColor,
                fillOpacity = if (isLine) 0 else 100,
                stroke = if (isLine) StrokeConfig(enabled = true, color = defaultFillColor, width = 4f, fillType = FillType.COLOR) else StrokeConfig(enabled = false)
            )
            return ShaperExecutionResult(
                project = project.copy(layers = project.layers + newLayer),
                selectedLayerIds = setOf(newId),
                statusMessage = "Created ${gesture.kind.displayName}",
                isShapeCreation = true
            )
        }

        return null
    }

    fun insertTemplateShape(
        project: ProjectState,
        kind: RecognizedShaperKind,
        defaultFillColor: Int = Color.WHITE
    ): ShaperExecutionResult {
        val ab = project.activeArtboard()
        val baseDim = min(ab.width, ab.height).toFloat().coerceAtLeast(180f)
        val size = (baseDim * 0.34f).coerceIn(110f, 420f)
        val w = when (kind) {
            RecognizedShaperKind.RECTANGLE,
            RecognizedShaperKind.ARROW,
            RecognizedShaperKind.DOUBLE_ARROW,
            RecognizedShaperKind.RIBBON_BANNER,
            RecognizedShaperKind.SIGNPOST,
            RecognizedShaperKind.CURVED_SIGN,
            RecognizedShaperKind.LINE -> size * 1.35f
            RecognizedShaperKind.VERTICAL_ARROW -> size * 0.65f
            else -> size
        }
        val h = when (kind) {
            RecognizedShaperKind.LINE -> 4f
            RecognizedShaperKind.RIBBON_BANNER,
            RecognizedShaperKind.SIGNPOST,
            RecognizedShaperKind.CURVED_SIGN,
            RecognizedShaperKind.ARROW,
            RecognizedShaperKind.DOUBLE_ARROW -> size * 0.62f
            RecognizedShaperKind.VERTICAL_ARROW -> size * 1.25f
            else -> size
        }
        val newId = "shape_${System.currentTimeMillis()}_${MediaImportHelper.nextSequenceId()}"
        val isLine = kind == RecognizedShaperKind.LINE
        val newLayer = ShapeLayer(
            id = newId,
            name = kind.displayName,
            x = ab.x + ab.width * 0.5f,
            y = ab.y + ab.height * 0.5f,
            width = w,
            height = h,
            shapeLabel = kind.shapeLabel,
            fillType = FillType.COLOR,
            colorEnabled = !isLine,
            color = defaultFillColor,
            fillOpacity = if (isLine) 0 else 100,
            stroke = if (isLine) StrokeConfig(enabled = true, color = defaultFillColor, width = 4f, fillType = FillType.COLOR) else StrokeConfig(enabled = false)
        )
        return ShaperExecutionResult(
            project = project.copy(layers = project.layers + newLayer),
            selectedLayerIds = setOf(newId),
            statusMessage = "Added ${kind.displayName}",
            isShapeCreation = true
        )
    }

    private fun findLayersTouchedByStroke(
        project: ProjectState,
        strokePoints: List<PointF>,
        strokeRect: RectF
    ): List<CanvasLayer> {
        val candidates = project.layers.filter { !it.hidden && !it.locked && VectorBooleanEngine.isBooleanSupported(it) }
        val touched = ArrayList<CanvasLayer>()
        for (layer in candidates) {
            val aabb = MultiSelectAndArtboardMath.computeLayerAabb(layer)
            val overlaps = strokeRect.left <= aabb.right && strokeRect.right >= aabb.left &&
                strokeRect.top <= aabb.bottom && strokeRect.bottom >= aabb.top
            if (!overlaps) continue
            val hitAny = strokePoints.any { pt -> pt.x in aabb.left..aabb.right && pt.y in aabb.top..aabb.bottom }
            if (hitAny) touched.add(layer)
        }
        return touched
    }

    private fun resampleAndFilter(points: List<ShaperPoint>, minStep: Float): List<ShaperPoint> {
        if (points.size <= 2) return points
        val out = ArrayList<ShaperPoint>(points.size)
        out.add(points.first())
        for (i in 1 until points.size - 1) {
            val prev = out.last()
            val cur = points[i]
            if (hypot(cur.x - prev.x, cur.y - prev.y) >= minStep) {
                out.add(cur)
            }
        }
        out.add(points.last())
        return out
    }

    private fun smoothStroke(points: List<ShaperPoint>, passes: Int): List<ShaperPoint> {
        if (points.size < 5 || passes <= 0) return points
        var cur = points
        repeat(passes) {
            val next = ArrayList<ShaperPoint>(cur.size)
            next.add(cur.first())
            for (i in 1 until cur.size - 1) {
                val p0 = cur[i - 1]
                val p1 = cur[i]
                val p2 = cur[i + 1]
                next.add(
                    ShaperPoint(
                        x = 0.22f * p0.x + 0.56f * p1.x + 0.22f * p2.x,
                        y = 0.22f * p0.y + 0.56f * p1.y + 0.22f * p2.y
                    )
                )
            }
            next.add(cur.last())
            cur = next
        }
        return cur
    }

    private fun countDirectionReversals(pts: List<ShaperPoint>, stepDist: Float): Int {
        val sparse = resampleAndFilter(pts, stepDist)
        if (sparse.size < 3) return 0
        var reversals = 0
        var prevDx = sparse[1].x - sparse[0].x
        var prevDy = sparse[1].y - sparse[0].y
        var prevLen = hypot(prevDx, prevDy).coerceAtLeast(0.001f)
        for (i in 2 until sparse.size) {
            val dx = sparse[i].x - sparse[i - 1].x
            val dy = sparse[i].y - sparse[i - 1].y
            val len = hypot(dx, dy).coerceAtLeast(0.001f)
            val dot = (prevDx * dx + prevDy * dy) / (prevLen * len)
            if (dot < -0.25f) {
                reversals++
            }
            prevDx = dx
            prevDy = dy
            prevLen = len
        }
        return reversals
    }

    private fun maxPerpendicularDistance(pts: List<ShaperPoint>, a: ShaperPoint, b: ShaperPoint): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy).coerceAtLeast(0.001f)
        var maxD = 0f
        for (p in pts) {
            val d = abs(dy * p.x - dx * p.y + b.x * a.y - b.y * a.x) / len
            if (d > maxD) maxD = d
        }
        return maxD
    }

    private fun polygonArea(pts: List<ShaperPoint>): Float {
        if (pts.size < 3) return 0f
        var sum = 0f
        val n = pts.size
        for (i in 0 until n) {
            val p1 = pts[i]
            val p2 = pts[(i + 1) % n]
            sum += p1.x * p2.y - p2.x * p1.y
        }
        return abs(sum) * 0.5f
    }

    private fun maxTriangleArea(pts: List<ShaperPoint>): Float {
        val n = pts.size
        if (n < 3) return 0f
        var best = 0f
        for (i in 0 until n) {
            for (j in i + 1 until n) {
                for (k in j + 1 until n) {
                    val a = polygonArea(listOf(pts[i], pts[j], pts[k]))
                    if (a > best) best = a
                }
            }
        }
        return best
    }

    private fun simplifyClosedPolygon(pts: List<ShaperPoint>, epsilon: Float, diag: Float): List<ShaperPoint> {
        if (pts.size <= 4) return pts
        // Re-anchor at vertex farthest from centroid so RDP split never breaks a flat edge
        var sumX = 0f
        var sumY = 0f
        for (p in pts) {
            sumX += p.x
            sumY += p.y
        }
        val cx = sumX / pts.size
        val cy = sumY / pts.size
        var farIdx = 0
        var farDist = -1f
        for (i in pts.indices) {
            val d = hypot(pts[i].x - cx, pts[i].y - cy)
            if (d > farDist) {
                farDist = d
                farIdx = i
            }
        }
        val reordered = ArrayList<ShaperPoint>(pts.size + 1)
        for (i in pts.indices) {
            reordered.add(pts[(farIdx + i) % pts.size])
        }
        reordered.add(pts[farIdx])

        val simplified = rdp(reordered, epsilon)
        val cleaned = if (simplified.size > 3 && hypot(
                simplified.last().x - simplified.first().x,
                simplified.last().y - simplified.first().y
            ) < epsilon * 1.5f
        ) {
            simplified.dropLast(1)
        } else {
            simplified
        }

        // Merge vertices that are too close together (closure hooks / tiny corner jitters)
        val minVertexDist = diag * 0.11f
        val merged = ArrayList<ShaperPoint>(cleaned.size)
        for (p in cleaned) {
            if (merged.isEmpty() || hypot(p.x - merged.last().x, p.y - merged.last().y) >= minVertexDist) {
                merged.add(p)
            }
        }
        if (merged.size > 3 && hypot(merged.last().x - merged.first().x, merged.last().y - merged.first().y) < minVertexDist) {
            merged.removeAt(merged.lastIndex)
        }

        // Iteratively prune near-collinear consecutive vertices
        val cur = merged.toMutableList()
        while (cur.size > 3) {
            val n = cur.size
            var bestDot = -2f
            var bestIdx = -1
            for (i in 0 until n) {
                val prev = cur[(i - 1 + n) % n]
                val curr = cur[i]
                val next = cur[(i + 1) % n]
                val v1x = curr.x - prev.x
                val v1y = curr.y - prev.y
                val v2x = next.x - curr.x
                val v2y = next.y - curr.y
                val l1 = hypot(v1x, v1y).coerceAtLeast(0.001f)
                val l2 = hypot(v2x, v2y).coerceAtLeast(0.001f)
                val dot = (v1x * v2x + v1y * v2y) / (l1 * l2)
                if (dot > 0.88f && dot > bestDot) {
                    bestDot = dot
                    bestIdx = i
                }
            }
            if (bestIdx >= 0) {
                cur.removeAt(bestIdx)
            } else {
                break
            }
        }
        return if (cur.size >= 3) cur else cleaned
    }

    private fun rdp(pts: List<ShaperPoint>, epsilon: Float): List<ShaperPoint> {
        if (pts.size < 3) return pts
        val start = pts.first()
        val end = pts.last()
        var maxDist = 0f
        var maxIdx = 0
        for (i in 1 until pts.size - 1) {
            val d = pointToSegmentDist(pts[i], start, end)
            if (d > maxDist) {
                maxDist = d
                maxIdx = i
            }
        }
        return if (maxDist > epsilon) {
            val left = rdp(pts.subList(0, maxIdx + 1), epsilon)
            val right = rdp(pts.subList(maxIdx, pts.size), epsilon)
            left.dropLast(1) + right
        } else {
            listOf(start, end)
        }
    }

    private fun pointToSegmentDist(p: ShaperPoint, a: ShaperPoint, b: ShaperPoint): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-6f) return hypot(p.x - a.x, p.y - a.y)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq).coerceIn(0f, 1f)
        val px = a.x + t * dx
        val py = a.y + t * dy
        return hypot(p.x - px, p.y - py)
    }

    private fun isDiamondOrientation(
        corners: List<ShaperPoint>,
        cx: Float,
        cy: Float,
        w: Float,
        h: Float
    ): Boolean {
        if (corners.size != 4) return false
        var axisAlignedMidpoints = 0
        val tolX = w * 0.18f
        val tolY = h * 0.18f
        for (c in corners) {
            if (abs(c.x - cx) <= tolX || abs(c.y - cy) <= tolY) {
                axisAlignedMidpoints++
            }
        }
        return axisAlignedMidpoints >= 3
    }

    private fun isRightTriangle(corners: List<ShaperPoint>): Boolean {
        if (corners.size != 3) return false
        for (i in 0 until 3) {
            val prev = corners[(i + 2) % 3]
            val curr = corners[i]
            val next = corners[(i + 1) % 3]
            val v1x = prev.x - curr.x
            val v1y = prev.y - curr.y
            val v2x = next.x - curr.x
            val v2y = next.y - curr.y
            val l1 = hypot(v1x, v1y).coerceAtLeast(0.001f)
            val l2 = hypot(v2x, v2y).coerceAtLeast(0.001f)
            val cosAngle = abs((v1x * v2x + v1y * v2y) / (l1 * l2))
            if (cosAngle <= 0.22f) {
                // Confirm legs are roughly axis-aligned (classic right triangle orientation)
                val leg1Aligned = abs(v1x) / l1 < 0.28f || abs(v1y) / l1 < 0.28f
                val leg2Aligned = abs(v2x) / l2 < 0.28f || abs(v2y) / l2 < 0.28f
                if (leg1Aligned && leg2Aligned) return true
            }
        }
        return false
    }

    private fun isHalfArcGesture(
        pts: List<ShaperPoint>,
        minX: Float,
        minY: Float,
        maxX: Float,
        maxY: Float,
        w: Float,
        h: Float,
        endDist: Float,
        diag: Float
    ): Boolean {
        if (pts.size < 6) return false
        val start = pts.first()
        val end = pts.last()
        val wideEnough = w >= h * 0.9f
        val baselineAligned = abs(start.y - end.y) <= h * 0.36f
        val nearBottom = (start.y + end.y) * 0.5f >= minY + h * 0.58f
        val maxPerp = maxPerpendicularDistance(pts, start, end)
        val curved = maxPerp >= diag * 0.20f && endDist >= diag * 0.52f
        if (wideEnough && baselineAligned && nearBottom && curved) {
            val mid = pts[pts.size / 2]
            if (mid.y <= minY + h * 0.32f && mid.x in (minX + w * 0.22f)..(maxX - w * 0.22f)) {
                return true
            }
        }
        return false
    }

    private fun isOpenLightningGesture(
        pts: List<ShaperPoint>,
        w: Float,
        h: Float,
        diag: Float,
        reversals: Int
    ): Boolean {
        if (pts.size < 5) return false
        if (h < w * 0.72f) return false
        val simp = rdp(pts, diag * 0.065f)
        if (simp.size !in 4..8) return false
        if (reversals !in 1..5) return false
        // Alternating horizontal zig-zag changes (Z / S-bolt silhouette)
        var dirFlips = 0
        var lastSign = 0
        for (i in 0 until simp.lastIndex) {
            val dx = simp[i + 1].x - simp[i].x
            if (abs(dx) < w * 0.12f) continue
            val sign = if (dx > 0f) 1 else -1
            if (lastSign != 0 && sign != lastSign) dirFlips++
            lastSign = sign
        }
        // Also ensure overall vertical progression from top to bottom (or bottom to top)
        val verticalSpan = abs(pts.last().y - pts.first().y)
        return dirFlips >= 2 && verticalSpan >= h * 0.55f
    }

    private fun detectSpecialClosedShape(
        pts: List<ShaperPoint>,
        simplified: List<ShaperPoint>,
        minX: Float,
        minY: Float,
        maxX: Float,
        maxY: Float,
        cx: Float,
        cy: Float,
        w: Float,
        h: Float,
        diag: Float,
        aspect: Float,
        areaRatio: Float,
        normCv: Float,
        rectErr: Float,
        ellErr: Float
    ): RecognizedShaperKind? {
        if (pts.size < 10) return null
        val cornerCount = simplified.size

        // 1. Heart: top-center cleft between two upper lobes + narrower tapered bottom tip
        if (aspect >= 0.52f && areaRatio in 0.36f..0.82f) {
            val topCenterPts = pts.filter { abs(it.x - cx) <= w * 0.18f && it.y <= cy + h * 0.12f }
            val upperLeftPts = pts.filter { it.x < cx - w * 0.08f && it.y < cy + h * 0.05f }
            val upperRightPts = pts.filter { it.x > cx + w * 0.08f && it.y < cy + h * 0.05f }
            val bottomPts = pts.filter { it.y >= maxY - h * 0.18f }
            if (topCenterPts.isNotEmpty() && upperLeftPts.isNotEmpty() && upperRightPts.isNotEmpty() && bottomPts.isNotEmpty()) {
                val topCenterDipY = topCenterPts.minOf { it.y }
                val leftPeakY = upperLeftPts.minOf { it.y }
                val rightPeakY = upperRightPts.minOf { it.y }
                val cleftDepth = topCenterDipY - max(leftPeakY, rightPeakY)
                val upperMidBand = pts.filter { it.y in (minY + h * 0.18f)..(minY + h * 0.48f) }
                val upperSpan = if (upperMidBand.isEmpty()) 0f else (upperMidBand.maxOf { it.x } - upperMidBand.minOf { it.x }) / w
                val bottomSpan = (bottomPts.maxOf { it.x } - bottomPts.minOf { it.x }) / w
                val bottomCenterDist = abs(bottomPts.map { it.x }.average().toFloat() - cx) / w
                if (cleftDepth >= h * 0.055f && bottomSpan <= 0.46f && upperSpan >= 0.72f && bottomCenterDist <= 0.26f) {
                    return RecognizedShaperKind.HEART
                }
            }
        }

        // 2. Droplet (teardrop): narrow pointed top + wide rounded bottom (never steal crisp triangles)
        if (cornerCount >= 5 && h >= w * 0.90f && areaRatio in 0.56f..0.82f) {
            val topBand = pts.filter { it.y <= minY + h * 0.28f }
            val bottomBand = pts.filter { it.y >= minY + h * 0.52f && it.y <= maxY - h * 0.06f }
            val lowestBand = pts.filter { it.y >= maxY - h * 0.12f }
            if (topBand.isNotEmpty() && bottomBand.isNotEmpty() && lowestBand.isNotEmpty()) {
                val topSpan = (topBand.maxOf { it.x } - topBand.minOf { it.x }) / w
                val botSpan = (bottomBand.maxOf { it.x } - bottomBand.minOf { it.x }) / w
                val lowestSpan = (lowestBand.maxOf { it.x } - lowestBand.minOf { it.x }) / w
                val topCenterDist = abs(topBand.map { it.x }.average().toFloat() - cx) / w
                val roundedBottom = lowestSpan < botSpan * 0.90f
                if (roundedBottom && topSpan <= 0.48f && botSpan >= 0.65f && topSpan < botSpan * 0.72f && topCenterDist <= 0.24f) {
                    return RecognizedShaperKind.DROPLET
                }
            }
        }

        // 3. Thought Bubble: cloudy scalloped outline (many alternating local radial bumps around an oval)
        if (cornerCount >= 11 && w >= h * 0.80f && areaRatio in 0.55f..0.85f && normCv in 0.09f..0.28f) {
            var bumps = 0
            val radii = pts.map { hypot((it.x - cx) / (w * 0.5f), (it.y - cy) / (h * 0.5f)) }
            for (i in 2 until radii.size - 2) {
                val r = radii[i]
                if (r > radii[i - 2] * 1.06f && r > radii[i + 2] * 1.06f) bumps++
            }
            if (bumps >= 5) {
                return RecognizedShaperKind.THOUGHT_BUBBLE
            }
        }

        // 4. Speech Bubble / Round Bubble: main body + small tail sticking out near bottom
        if (cornerCount in 5..10 && w >= h * 0.75f) {
            val bottomTailPts = pts.filter { it.y >= maxY - h * 0.20f }
            val bodyPts = pts.filter { it.y < maxY - h * 0.22f }
            if (bottomTailPts.isNotEmpty() && bodyPts.size >= 6) {
                val tailSpan = (bottomTailPts.maxOf { it.x } - bottomTailPts.minOf { it.x }) / w
                val bodyBottom = bodyPts.maxOf { it.y }
                val bodyH = (bodyBottom - minY).coerceAtLeast(1f)
                val bodySpan = (bodyPts.maxOf { it.x } - bodyPts.minOf { it.x }) / w
                if (tailSpan <= 0.28f && bodySpan >= 0.82f && (maxY - bodyBottom) >= h * 0.14f && bodyH >= h * 0.55f) {
                    return if (ellErr < rectErr * 1.05f) {
                        RecognizedShaperKind.ROUND_BUBBLE
                    } else {
                        RecognizedShaperKind.SPEECH_BUBBLE
                    }
                }
            }
        }

        // 5. Ribbon Banner: wide horizontal shape with inward V-notches on both left and right sides
        if (w >= h * 1.45f && areaRatio in 0.58f..0.88f && cornerCount in 6..10) {
            val leftMid = pts.filter { it.x <= minX + w * 0.18f && abs(it.y - cy) <= h * 0.20f }
            val rightMid = pts.filter { it.x >= maxX - w * 0.18f && abs(it.y - cy) <= h * 0.20f }
            if (leftMid.isNotEmpty() && rightMid.isNotEmpty()) {
                val leftNotch = leftMid.maxOf { it.x } - minX
                val rightNotch = maxX - rightMid.minOf { it.x }
                if (leftNotch >= w * 0.08f && rightNotch >= w * 0.08f) {
                    return RecognizedShaperKind.RIBBON_BANNER
                }
            }
        }

        // 6. Signpost: wide horizontal rectangle on left, pointed tip on right
        if (w >= h * 1.35f && cornerCount == 5 && areaRatio in 0.65f..0.90f) {
            val rightBand = pts.filter { it.x >= maxX - w * 0.18f }
            val leftBand = pts.filter { it.x <= minX + w * 0.12f }
            if (rightBand.isNotEmpty() && leftBand.isNotEmpty()) {
                val rightSpan = (rightBand.maxOf { it.y } - rightBand.minOf { it.y }) / h
                val leftSpan = (leftBand.maxOf { it.y } - leftBand.minOf { it.y }) / h
                if (rightSpan <= 0.42f && leftSpan >= 0.72f) {
                    return RecognizedShaperKind.SIGNPOST
                }
            }
        }

        // 7. Curved Sign: wide horizontal ribbon curved upward/downward
        if (w >= h * 1.55f && areaRatio in 0.42f..0.72f && rectErr > 0.16f && cornerCount in 5..12) {
            val leftAvgY = pts.filter { it.x <= minX + w * 0.20f }.map { it.y }.average().toFloat()
            val midAvgY = pts.filter { abs(it.x - cx) <= w * 0.20f }.map { it.y }.average().toFloat()
            val rightAvgY = pts.filter { it.x >= maxX - w * 0.20f }.map { it.y }.average().toFloat()
            if (abs(leftAvgY - rightAvgY) <= h * 0.22f && abs(midAvgY - (leftAvgY + rightAvgY) * 0.5f) >= h * 0.20f) {
                return RecognizedShaperKind.CURVED_SIGN
            }
        }

        // 8. Arrow / Double Arrow / Vertical Arrow (closed elongated arrow outlines)
        if (w >= h * 1.35f && cornerCount in 6..12) {
            val leftBand = pts.filter { it.x <= minX + w * 0.22f }
            val rightBand = pts.filter { it.x >= maxX - w * 0.22f }
            val midBand = pts.filter { abs(it.x - cx) <= w * 0.22f }
            if (leftBand.isNotEmpty() && rightBand.isNotEmpty() && midBand.isNotEmpty()) {
                val leftSpan = (leftBand.maxOf { it.y } - leftBand.minOf { it.y }) / h
                val rightSpan = (rightBand.maxOf { it.y } - rightBand.minOf { it.y }) / h
                val midSpan = (midBand.maxOf { it.y } - midBand.minOf { it.y }) / h
                if (leftSpan <= 0.48f && rightSpan <= 0.48f && midSpan <= 0.72f && areaRatio < 0.68f) {
                    return RecognizedShaperKind.DOUBLE_ARROW
                }
                if ((rightSpan <= 0.40f && leftSpan <= 0.68f && areaRatio < 0.72f) ||
                    (leftSpan <= 0.40f && rightSpan <= 0.68f && areaRatio < 0.72f)
                ) {
                    return RecognizedShaperKind.ARROW
                }
            }
        }
        if (h >= w * 1.35f && cornerCount in 6..10) {
            val topBand = pts.filter { it.y <= minY + h * 0.22f }
            val botBand = pts.filter { it.y >= maxY - h * 0.22f }
            if (topBand.isNotEmpty() && botBand.isNotEmpty()) {
                val topSpan = (topBand.maxOf { it.x } - topBand.minOf { it.x }) / w
                val botSpan = (botBand.maxOf { it.x } - botBand.minOf { it.x }) / w
                if ((topSpan <= 0.40f && botSpan <= 0.68f && areaRatio < 0.72f) ||
                    (botSpan <= 0.40f && topSpan <= 0.68f && areaRatio < 0.72f)
                ) {
                    return RecognizedShaperKind.VERTICAL_ARROW
                }
            }
        }

        // 9. Closed Lightning Bolt (jagged diagonal zig-zag outline with tapered bottom tip)
        if (h >= w * 0.85f && cornerCount in 5..14 && areaRatio in 0.18f..0.68f) {
            val topSpan = pts.filter { it.y <= minY + h * 0.18f }.let {
                if (it.isEmpty()) 1f else (it.maxOf { p -> p.x } - it.minOf { p -> p.x }) / w
            }
            val botSpan = pts.filter { it.y >= maxY - h * 0.18f }.let {
                if (it.isEmpty()) 1f else (it.maxOf { p -> p.x } - it.minOf { p -> p.x }) / w
            }
            val midLeftPts = pts.filter { it.y in (minY + h * 0.30f)..(minY + h * 0.65f) && it.x < cx }
            val midRightPts = pts.filter { it.y in (minY + h * 0.30f)..(minY + h * 0.65f) && it.x > cx }
            if (topSpan <= 0.62f && botSpan <= 0.48f && normCv >= 0.14f && midLeftPts.isNotEmpty() && midRightPts.isNotEmpty()) {
                return RecognizedShaperKind.LIGHTNING
            }
        }

        return null
    }
}
