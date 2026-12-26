package com.tzerone.tzphotoedit.ui.tools.vector

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.tzerone.tzphotoedit.engine.MirrorAndVectorPaintEngine
import com.tzerone.tzphotoedit.model.CanvasLayer
import com.tzerone.tzphotoedit.model.ProjectState
import com.tzerone.tzphotoedit.model.ShapeLayer
import com.tzerone.tzphotoedit.ui.ThemeManager
import com.tzerone.tzphotoedit.ui.tools.ToolPanelHost
import com.tzerone.tzphotoedit.ui.tools.addTzPhotoEditSlider
import com.tzerone.tzphotoedit.ui.tools.buildPopupShell
import com.tzerone.tzphotoedit.ui.tools.cardPillDrawable
import com.tzerone.tzphotoedit.ui.tools.dp
import com.tzerone.tzphotoedit.ui.tools.isDark
import com.tzerone.tzphotoedit.view.CanvasStageView
import java.util.ArrayDeque

private val QUICK_VECTOR_COLORS = intArrayOf(
    Color.BLACK,
    Color.WHITE,
    Color.parseColor("#EF4444"),
    Color.parseColor("#F97316"),
    Color.parseColor("#EAB308"),
    Color.parseColor("#22C55E"),
    Color.parseColor("#06B6D4"),
    Color.parseColor("#3B82F6"),
    Color.parseColor("#8B5CF6"),
    Color.parseColor("#EC4899")
)

private fun ToolPanelHost.addColorSwatchRow(
    parent: LinearLayout,
    selectedColor: () -> Int,
    onPick: (Int) -> Unit
): () -> Unit {
    val d = isDark()
    val hs = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4); bottomMargin = dp(4) }
    }
    val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val views = ArrayList<Pair<Int, View>>(QUICK_VECTOR_COLORS.size)

    fun refresh() {
        val cur = selectedColor()
        for ((col, v) in views) {
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(col)
                setStroke(
                    if (col == cur) dp(3) else dp(1),
                    if (col == cur) Color.parseColor("#3B82F6")
                    else if (d) Color.argb(90, 255, 255, 255)
                    else Color.argb(60, 0, 0, 0)
                )
            }
        }
    }

    for (col in QUICK_VECTOR_COLORS) {
        val swatch = View(context).apply {
            val sz = dp(26)
            layoutParams = LinearLayout.LayoutParams(sz, sz).apply { marginEnd = dp(8) }
            setOnClickListener {
                onPick(col)
                refresh()
            }
        }
        views.add(col to swatch)
        row.addView(swatch)
    }
    hs.addView(row)
    parent.addView(hs)
    refresh()
    return ::refresh
}

/**
 * Mirror Tool (matching Illustrator Object -> Repeat -> Mirror).
 * Displays a draggable vertical symmetry axis on the canvas.
 * - Draw freehand on either side to create symmetrical vector ShapeLayers automatically.
 * - Or tap "Mirror Selected" to reflect/merge an existing ShapeLayer across the axis.
 */
internal fun ToolPanelHost.populateMirrorTool(
    body: LinearLayout,
    sel: CanvasLayer?,
    proj: ProjectState
) {
    val d = isDark()
    val fg = ThemeManager.textPrimary(d)
    val ab = proj.activeArtboard()
    val baseProject = proj
    val undoStack = ArrayDeque<ProjectState>()

    // Initialize mirror axis at artboard center if not already positioned
    if (!canvasStage.mirrorAxisInitialized) {
        canvasStage.mirrorAxisX = ab.x + ab.width * 0.5f
        canvasStage.mirrorAxisInitialized = true
    }
    canvasStage.toolMode = CanvasStageView.StageToolMode.MIRROR

    fun pushUndoSnapshot() {
        if (undoStack.size >= 25) undoStack.removeFirst()
        undoStack.addLast(getProject())
    }

    canvasStage.onMirrorStrokeFinished = { pts ->
        pushUndoSnapshot()
        val res = MirrorAndVectorPaintEngine.paintStrokeToProject(
            context = context,
            project = getProject(),
            points = pts,
            brushWidth = canvasStage.vectorPaintBrushWidth,
            color = canvasStage.vectorPaintColor,
            mirrorAxisX = canvasStage.mirrorAxisX,
            mergeOverlapping = canvasStage.mirrorAutoMerge
        )
        if (res != null) {
            updateProjectLive(res.first)
            res.second?.let { id ->
                onSelectLayerIds(setOf(id))
                onRestoreSelection(id)
            }
        }
    }

    buildPopupShell(
        body = body,
        centerVertically = false,
        showActionCol = true,
        onReset = {
            canvasStage.mirrorAxisX = ab.x + ab.width * 0.5f
            canvasStage.mirrorAutoMerge = true
            canvasStage.vectorPaintBrushWidth = 14f
            updateProjectLive(baseProject)
            undoStack.clear()
            canvasStage.invalidate()
            refreshActiveTool()
        }
    ) { left ->
        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }

        fun makePill(label: String, active: Boolean): TextView = TextView(context).apply {
            text = label
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = cardPillDrawable(active)
            setTextColor(if (active) Color.WHITE else fg)
            setPadding(dp(6), dp(7), dp(6), dp(7))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(4)
            }
        }

        val mergePill = makePill(
            if (canvasStage.mirrorAutoMerge) "Merge: ON" else "Merge: OFF",
            canvasStage.mirrorAutoMerge
        )
        mergePill.setOnClickListener {
            canvasStage.mirrorAutoMerge = !canvasStage.mirrorAutoMerge
            mergePill.text = if (canvasStage.mirrorAutoMerge) "Merge: ON" else "Merge: OFF"
            mergePill.background = cardPillDrawable(canvasStage.mirrorAutoMerge)
            mergePill.setTextColor(if (canvasStage.mirrorAutoMerge) Color.WHITE else fg)
        }
        actionRow.addView(mergePill)

        val mirrorSelPill = makePill("Mirror Shape", sel is ShapeLayer)
        mirrorSelPill.setOnClickListener {
            val target = (getProject().layers.firstOrNull { it.id == sel?.id } as? ShapeLayer)
                ?: (getProject().layers.lastOrNull { it is ShapeLayer && !it.locked && !it.hidden } as? ShapeLayer)
                ?: return@setOnClickListener
            pushUndoSnapshot()
            val res = MirrorAndVectorPaintEngine.mirrorShapeAcrossAxis(
                context = context,
                project = getProject(),
                shape = target,
                axisX = canvasStage.mirrorAxisX,
                mergeCenter = canvasStage.mirrorAutoMerge
            )
            if (res != null) {
                updateProjectLive(res.first)
                onSelectLayerIds(setOf(res.second))
                onRestoreSelection(res.second)
            }
        }
        actionRow.addView(mirrorSelPill)

        val undoPill = makePill("Undo", false).apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = 0
        }
        undoPill.setOnClickListener {
            if (undoStack.isNotEmpty()) {
                updateProjectLive(undoStack.removeLast())
            }
        }
        actionRow.addView(undoPill)
        left.addView(actionRow)

        addColorSwatchRow(
            parent = left,
            selectedColor = { canvasStage.vectorPaintColor },
            onPick = { canvasStage.vectorPaintColor = it }
        )

        addTzPhotoEditSlider(
            parent = left,
            label = "Brush Size",
            min = 2,
            max = 120,
            current = canvasStage.vectorPaintBrushWidth.toInt().coerceIn(2, 120),
            formatValue = { "${it}px" }
        ) { v ->
            canvasStage.vectorPaintBrushWidth = v.toFloat()
        }

        val abMin = ab.x.toInt()
        val abMax = (ab.x + ab.width.coerceAtLeast(10f)).toInt()
        addTzPhotoEditSlider(
            parent = left,
            label = "Axis X",
            min = 0,
            max = 100,
            current = (((canvasStage.mirrorAxisX - abMin) / (abMax - abMin).coerceAtLeast(1)) * 100f)
                .toInt().coerceIn(0, 100),
            formatValue = { "${it}%" }
        ) { pct ->
            canvasStage.mirrorAxisX = abMin + (abMax - abMin) * (pct / 100f)
            canvasStage.invalidate()
        }
    }
}

/**
 * Vector Paint Tool (inside Shape Tools empty strip).
 * Freehand strokes become real editable vector ShapeLayers (with optional Auto-Unite).
 */
internal fun ToolPanelHost.populateVectorPaintTool(
    body: LinearLayout,
    proj: ProjectState
) {
    val d = isDark()
    val fg = ThemeManager.textPrimary(d)
    val baseProject = proj
    val undoStack = ArrayDeque<ProjectState>()

    canvasStage.toolMode = CanvasStageView.StageToolMode.VECTOR_PAINT

    canvasStage.onVectorPaintStrokeFinished = { pts ->
        if (undoStack.size >= 25) undoStack.removeFirst()
        undoStack.addLast(getProject())
        val res = MirrorAndVectorPaintEngine.paintStrokeToProject(
            context = context,
            project = getProject(),
            points = pts,
            brushWidth = canvasStage.vectorPaintBrushWidth,
            color = canvasStage.vectorPaintColor,
            mirrorAxisX = null,
            mergeOverlapping = canvasStage.vectorPaintAutoUnite
        )
        if (res != null) {
            updateProjectLive(res.first)
            res.second?.let { id ->
                onSelectLayerIds(setOf(id))
                onRestoreSelection(id)
            }
        }
    }

    buildPopupShell(
        body = body,
        centerVertically = false,
        showActionCol = true,
        onReset = {
            canvasStage.vectorPaintBrushWidth = 18f
            canvasStage.vectorPaintAutoUnite = true
            updateProjectLive(baseProject)
            undoStack.clear()
            refreshActiveTool()
        }
    ) { left ->
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }

        val unitePill = TextView(context).apply {
            text = if (canvasStage.vectorPaintAutoUnite) "Auto-Unite: ON" else "Auto-Unite: OFF"
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = cardPillDrawable(canvasStage.vectorPaintAutoUnite)
            setTextColor(if (canvasStage.vectorPaintAutoUnite) Color.WHITE else fg)
            setPadding(dp(8), dp(7), dp(8), dp(7))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
            setOnClickListener {
                canvasStage.vectorPaintAutoUnite = !canvasStage.vectorPaintAutoUnite
                text = if (canvasStage.vectorPaintAutoUnite) "Auto-Unite: ON" else "Auto-Unite: OFF"
                background = cardPillDrawable(canvasStage.vectorPaintAutoUnite)
                setTextColor(if (canvasStage.vectorPaintAutoUnite) Color.WHITE else fg)
            }
        }
        topRow.addView(unitePill)

        val undoPill = TextView(context).apply {
            text = "Undo"
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = cardPillDrawable(false)
            setTextColor(fg)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener {
                if (undoStack.isNotEmpty()) {
                    updateProjectLive(undoStack.removeLast())
                }
            }
        }
        topRow.addView(undoPill)
        left.addView(topRow)

        addColorSwatchRow(
            parent = left,
            selectedColor = { canvasStage.vectorPaintColor },
            onPick = { canvasStage.vectorPaintColor = it }
        )

        addTzPhotoEditSlider(
            parent = left,
            label = "Paint Size",
            min = 2,
            max = 160,
            current = canvasStage.vectorPaintBrushWidth.toInt().coerceIn(2, 160),
            formatValue = { "${it}px" }
        ) { v ->
            canvasStage.vectorPaintBrushWidth = v.toFloat()
        }
    }
}

/**
 * Vector Eraser Tool (inside Shape Tools empty strip).
 * Drags across existing ShapeLayers to subtract clean vector geometry via `Path.Op.DIFFERENCE`.
 */
internal fun ToolPanelHost.populateVectorEraserTool(
    body: LinearLayout,
    sel: CanvasLayer?,
    proj: ProjectState
) {
    val d = isDark()
    val fg = ThemeManager.textPrimary(d)
    val baseProject = proj
    val undoStack = ArrayDeque<ProjectState>()

    canvasStage.toolMode = CanvasStageView.StageToolMode.VECTOR_ERASER

    canvasStage.onVectorEraseStrokeFinished = { pts ->
        val targets = if (canvasStage.vectorEraserSelectedOnly && sel != null) setOf(sel.id) else null
        val updated = MirrorAndVectorPaintEngine.eraseShapesWithStroke(
            context = context,
            project = getProject(),
            points = pts,
            eraserWidth = canvasStage.vectorEraserWidth,
            targetLayerIds = targets
        )
        if (updated != null) {
            if (undoStack.size >= 25) undoStack.removeFirst()
            undoStack.addLast(getProject())
            updateProjectLive(updated)
        }
    }

    buildPopupShell(
        body = body,
        centerVertically = false,
        showActionCol = true,
        onReset = {
            canvasStage.vectorEraserWidth = 28f
            canvasStage.vectorEraserSelectedOnly = false
            updateProjectLive(baseProject)
            undoStack.clear()
            refreshActiveTool()
        }
    ) { left ->
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }

        val scopePill = TextView(context).apply {
            text = if (canvasStage.vectorEraserSelectedOnly) "Selected Only" else "All Shapes"
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = cardPillDrawable(canvasStage.vectorEraserSelectedOnly)
            setTextColor(if (canvasStage.vectorEraserSelectedOnly) Color.WHITE else fg)
            setPadding(dp(8), dp(7), dp(8), dp(7))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
            setOnClickListener {
                canvasStage.vectorEraserSelectedOnly = !canvasStage.vectorEraserSelectedOnly
                text = if (canvasStage.vectorEraserSelectedOnly) "Selected Only" else "All Shapes"
                background = cardPillDrawable(canvasStage.vectorEraserSelectedOnly)
                setTextColor(if (canvasStage.vectorEraserSelectedOnly) Color.WHITE else fg)
            }
        }
        topRow.addView(scopePill)

        val undoPill = TextView(context).apply {
            text = "Undo"
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = cardPillDrawable(false)
            setTextColor(fg)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener {
                if (undoStack.isNotEmpty()) {
                    updateProjectLive(undoStack.removeLast())
                }
            }
        }
        topRow.addView(undoPill)
        left.addView(topRow)

        addTzPhotoEditSlider(
            parent = left,
            label = "Eraser Size",
            min = 4,
            max = 200,
            current = canvasStage.vectorEraserWidth.toInt().coerceIn(4, 200),
            formatValue = { "${it}px" }
        ) { v ->
            canvasStage.vectorEraserWidth = v.toFloat()
        }
    }
}
