package com.tzerone.tzphotoedit.engine

import android.content.Context
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import com.tzerone.tzphotoedit.model.BoundedShapeLabel
import com.tzerone.tzphotoedit.model.CanvasLayer
import com.tzerone.tzphotoedit.model.FillType
import com.tzerone.tzphotoedit.model.MediaImportHelper
import com.tzerone.tzphotoedit.model.ProjectState
import com.tzerone.tzphotoedit.model.ShapeLayer
import kotlin.math.abs

/**
 * Vector Mirror, Paint (freehand vector brush -> ShapeLayer), and Eraser (Path.Op.DIFFERENCE
 * against existing ShapeLayers) engine.
 *
 * All outputs are real, editable vector ShapeLayer objects compatible with Shape Builder,
 * Pathfinder, Edit Points, Color, Stroke, and SVG export.
 */
object MirrorAndVectorPaintEngine {

    /**
     * Reflects a ShapeLayer horizontally across the vertical axis `x = axisX`.
     */
    fun createMirroredCopy(
        layer: ShapeLayer,
        axisX: Float,
        id: String = "shp_mir_${System.currentTimeMillis()}_${MediaImportHelper.nextSequenceId()}",
        name: String = "${layer.name} (Mirror)"
    ): ShapeLayer {
        val mirroredX = 2f * axisX - layer.x
        val mirroredRotation = -layer.rotation
        return layer.copy(
            id = id,
            name = name,
            x = mirroredX,
            rotation = mirroredRotation
        )
    }

    /**
     * Mirrors a world-space Path horizontally across the vertical line `x = axisX`.
     */
    fun mirrorPathHorizontally(src: Path, axisX: Float): Path {
        val out = Path(src)
        val m = Matrix()
        m.setScale(-1f, 1f, axisX, 0f)
        out.transform(m)
        return out
    }

    /**
     * Mirrors an existing ShapeLayer across `axisX`.
     * When [mergeCenter] is true and the original + mirror overlap across the axis,
     * they are united into a single seamless symmetrical ShapeLayer (like Illustrator Repeat -> Mirror).
     */
    fun mirrorShapeAcrossAxis(
        context: Context,
        project: ProjectState,
        shape: ShapeLayer,
        axisX: Float,
        mergeCenter: Boolean = true
    ): Pair<ProjectState, String>? {
        val stamp = System.currentTimeMillis()
        val seq = MediaImportHelper.nextSequenceId()
        if (mergeCenter) {
            val origWorld = VectorBooleanEngine.extractWorldVectorPath(context, shape)
            if (!origWorld.isEmpty) {
                val mirrorWorld = mirrorPathHorizontally(origWorld, axisX)
                val b1 = RectF()
                val b2 = RectF()
                origWorld.computeBounds(b1, true)
                mirrorWorld.computeBounds(b2, true)
                if (RectF.intersects(b1, b2)) {
                    val united = Path()
                    val ok = united.op(origWorld, mirrorWorld, Path.Op.UNION) && !united.isEmpty
                    val combinedPath = if (ok) united else Path(origWorld).apply { addPath(mirrorWorld) }
                    val mergedShape = VectorBooleanEngine.serializeWorldPathToShapeLayer(
                        worldPath = combinedPath,
                        templateLayer = shape,
                        id = "shp_mir_${stamp}_$seq",
                        name = "${shape.name} (Mirrored)"
                    )
                    if (mergedShape != null) {
                        val updatedLayers = project.layers.map { if (it.id == shape.id) mergedShape else it }
                        return project.copy(layers = updatedLayers) to mergedShape.id
                    }
                }
            }
        }
        val mirroredCustom = if (shape.customVectorPath != null) {
            val origWorld = VectorBooleanEngine.extractWorldVectorPath(context, shape)
            if (!origWorld.isEmpty) {
                val mirrorWorld = mirrorPathHorizontally(origWorld, axisX)
                VectorBooleanEngine.serializeWorldPathToShapeLayer(
                    worldPath = mirrorWorld,
                    templateLayer = shape,
                    id = "shp_mir_${stamp}_$seq",
                    name = "${shape.name} (Mirror)"
                )
            } else null
        } else null
        val copyLayer = mirroredCustom ?: createMirroredCopy(
            layer = shape,
            axisX = axisX,
            id = "shp_mir_${stamp}_$seq",
            name = "${shape.name} (Mirror)"
        )
        val idx = project.layers.indexOfFirst { it.id == shape.id }
        val newLayers = project.layers.toMutableList()
        if (idx >= 0) newLayers.add(idx + 1, copyLayer) else newLayers.add(copyLayer)
        return project.copy(layers = newLayers) to copyLayer.id
    }

    /**
     * Converts freehand touch points into a smooth closed vector ribbon Path using
     * midpoint quadratic Beziers expanded with round caps and joins.
     */
    fun buildVectorStrokePath(points: List<PointF>, widthPx: Float): Path {
        val center = Path()
        if (points.isEmpty()) return center
        val w = widthPx.coerceIn(2f, 220f)
        if (points.size == 1) {
            val out = Path()
            out.addCircle(points[0].x, points[0].y, w * 0.5f, Path.Direction.CW)
            return out
        }
        center.moveTo(points[0].x, points[0].y)
        if (points.size == 2) {
            center.lineTo(points[1].x, points[1].y)
        } else {
            for (i in 1 until points.lastIndex) {
                val p = points[i]
                val next = points[i + 1]
                val mx = (p.x + next.x) * 0.5f
                val my = (p.y + next.y) * 0.5f
                center.quadTo(p.x, p.y, mx, my)
            }
            val last = points.last()
            center.lineTo(last.x, last.y)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = w
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val outline = Path()
        paint.getFillPath(center, outline)
        return outline
    }

    private fun makeTemplateShape(color: Int, strokeWidth: Float): ShapeLayer {
        val ab = ShapeLayer(
            id = "tmpl",
            name = "Vector Shape",
            x = 0f,
            y = 0f,
            width = 100f,
            height = 100f,
            shapeLabel = BoundedShapeLabel.CUSTOM_PATH,
            fillType = FillType.COLOR,
            colorEnabled = true,
            color = color,
            fillOpacity = 100
        )
        return ab.copy(stroke = ab.stroke.copy(enabled = false, width = strokeWidth))
    }

    /**
     * Converts a freehand painted stroke into an editable vector ShapeLayer.
     * If [mirrorAxisX] is non-null, automatically reflects the painted stroke across
     * the vertical axis (and optionally merges overlapping center strokes).
     */
    fun paintStrokeToProject(
        context: Context,
        project: ProjectState,
        points: List<PointF>,
        brushWidth: Float,
        color: Int,
        mirrorAxisX: Float? = null,
        mergeOverlapping: Boolean = false
    ): Pair<ProjectState, String?>? {
        if (points.isEmpty()) return null
        val worldStroke = buildVectorStrokePath(points, brushWidth)
        if (worldStroke.isEmpty) return null

        val finalWorld = if (mirrorAxisX != null) {
            val mirrored = mirrorPathHorizontally(worldStroke, mirrorAxisX)
            val b1 = RectF()
            val b2 = RectF()
            worldStroke.computeBounds(b1, true)
            mirrored.computeBounds(b2, true)
            if (mergeOverlapping && RectF.intersects(b1, b2)) {
                val united = Path()
                if (united.op(worldStroke, mirrored, Path.Op.UNION) && !united.isEmpty) {
                    united
                } else {
                    Path(worldStroke).apply { addPath(mirrored) }
                }
            } else {
                // Keep both sides together or as separate shapes below
                val template = makeTemplateShape(color, brushWidth)
                val stamp = System.currentTimeMillis()
                val seq = MediaImportHelper.nextSequenceId()
                val leftShape = VectorBooleanEngine.serializeWorldPathToShapeLayer(
                    worldPath = worldStroke,
                    templateLayer = template,
                    id = "shp_mp_${stamp}_${seq}_a",
                    name = "Mirror Stroke"
                )
                val rightShape = VectorBooleanEngine.serializeWorldPathToShapeLayer(
                    worldPath = mirrored,
                    templateLayer = template,
                    id = "shp_mp_${stamp}_${seq}_b",
                    name = "Mirror Stroke (R)"
                )
                val newLayers = project.layers.toMutableList()
                if (leftShape != null) newLayers.add(leftShape)
                if (rightShape != null) newLayers.add(rightShape)
                if (leftShape == null && rightShape == null) return null
                return project.copy(layers = newLayers) to (leftShape?.id ?: rightShape?.id)
            }
        } else {
            worldStroke
        }

        // Auto-unite with the topmost same-color overlapping vector shape when enabled (Vector Paint mode)
        if (mirrorAxisX == null && mergeOverlapping) {
            val strokeBounds = RectF()
            finalWorld.computeBounds(strokeBounds, true)
            for (i in project.layers.indices.reversed()) {
                val candidate = project.layers[i] as? ShapeLayer ?: continue
                if (candidate.locked || candidate.hidden) continue
                if (candidate.shapeLabel != BoundedShapeLabel.CUSTOM_PATH) continue
                if (candidate.color != color || !candidate.colorEnabled) continue
                val cPath = VectorBooleanEngine.extractWorldVectorPath(context, candidate)
                if (cPath.isEmpty) continue
                val cBounds = RectF()
                cPath.computeBounds(cBounds, true)
                if (!RectF.intersects(strokeBounds, cBounds)) continue
                val united = Path()
                if (united.op(cPath, finalWorld, Path.Op.UNION) && !united.isEmpty) {
                    val updated = VectorBooleanEngine.serializeWorldPathToShapeLayer(
                        worldPath = united,
                        templateLayer = candidate,
                        id = candidate.id,
                        name = candidate.name
                    )
                    if (updated != null) {
                        val layers = project.layers.toMutableList()
                        layers[i] = updated
                        return project.copy(layers = layers) to updated.id
                    }
                }
            }
        }

        val template = makeTemplateShape(color, brushWidth)
        val stamp = System.currentTimeMillis()
        val seq = MediaImportHelper.nextSequenceId()
        val created = VectorBooleanEngine.serializeWorldPathToShapeLayer(
            worldPath = finalWorld,
            templateLayer = template,
            id = "shp_vp_${stamp}_$seq",
            name = if (mirrorAxisX != null) "Mirrored Shape" else "Painted Shape"
        ) ?: return null

        val newLayers = project.layers.toMutableList()
        newLayers.add(created)
        return project.copy(layers = newLayers) to created.id
    }

    /**
     * Erases vector geometry along the freehand stroke using exact `Path.Op.DIFFERENCE`.
     * Removes shapes that are completely erased and updates partially erased shapes in place.
     */
    fun eraseShapesWithStroke(
        context: Context,
        project: ProjectState,
        points: List<PointF>,
        eraserWidth: Float,
        targetLayerIds: Set<String>? = null
    ): ProjectState? {
        if (points.isEmpty()) return null
        val eraserPath = buildVectorStrokePath(points, eraserWidth)
        if (eraserPath.isEmpty) return null
        val eraserBounds = RectF()
        eraserPath.computeBounds(eraserBounds, true)

        var anyChanged = false
        val newLayers = ArrayList<CanvasLayer>(project.layers.size)
        for (layer in project.layers) {
            val shape = layer as? ShapeLayer
            val eligible = shape != null &&
                !shape.locked &&
                !shape.hidden &&
                (targetLayerIds == null || shape.id in targetLayerIds)
            if (!eligible || shape == null) {
                newLayers.add(layer)
                continue
            }
            val worldPath = VectorBooleanEngine.extractWorldVectorPath(context, shape)
            if (worldPath.isEmpty) {
                newLayers.add(layer)
                continue
            }
            val sBounds = RectF()
            worldPath.computeBounds(sBounds, true)
            if (!RectF.intersects(sBounds, eraserBounds)) {
                newLayers.add(layer)
                continue
            }
            val diff = Path()
            val ok = diff.op(worldPath, eraserPath, Path.Op.DIFFERENCE)
            if (!ok) {
                newLayers.add(layer)
                continue
            }
            anyChanged = true
            if (diff.isEmpty) {
                // Entire shape was erased cleanly
                continue
            }
            val diffB = RectF()
            diff.computeBounds(diffB, true)
            if (diffB.width() < 0.8f || diffB.height() < 0.8f) {
                continue
            }
            val updated = VectorBooleanEngine.serializeWorldPathToShapeLayer(
                worldPath = diff,
                templateLayer = shape,
                id = shape.id,
                name = shape.name
            )
            if (updated != null) {
                newLayers.add(updated)
            }
        }
        return if (anyChanged) project.copy(layers = newLayers) else null
    }
}
