package com.tzerone.tzphotoedit.ui.tools

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.switchmaterial.SwitchMaterial
import com.tzerone.tzphotoedit.R
import com.tzerone.tzphotoedit.engine.TzPhotoEditRenderer
import android.os.Handler
import android.os.Looper
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.Toast
import com.tzerone.tzphotoedit.engine.MaterialEngine
import com.tzerone.tzphotoedit.engine.RenderCacheManager
import com.tzerone.tzphotoedit.model.EmbossConfig
import com.tzerone.tzphotoedit.model.ShiningConfig
import com.tzerone.tzphotoedit.model.CanvasLayer
import com.tzerone.tzphotoedit.model.FillType
import com.tzerone.tzphotoedit.model.ImageLayer
import com.tzerone.tzphotoedit.model.ReflectionConfig
import com.tzerone.tzphotoedit.model.ShapeLayer
import com.tzerone.tzphotoedit.model.TextBackgroundConfig
import com.tzerone.tzphotoedit.model.TextLayer
import com.tzerone.tzphotoedit.ui.Dialogs
import com.tzerone.tzphotoedit.ui.ThemeManager
import kotlin.math.roundToInt

internal fun ToolPanelHost.buildTextSizeToolUi(body: LinearLayout, sel: CanvasLayer?): Boolean {
    val tl = (getTargetLayers().firstOrNull { it is TextLayer } ?: sel) as? TextLayer ?: return true
    buildPopupShell(
        body = body,
        onReset = {
            updateTargetLayersLive { cur ->
                if (cur is TextLayer) TzPhotoEditRenderer.remeasureTextLayer(cur.copy(fontSize = 96f), cur, context) else cur
            }
            refreshActiveTool()
        }
    ) { left ->
        addTzPhotoEditSlider(left, "size", 1, 1200, tl.fontSize.toInt().coerceIn(1, 1200), { "${it}px" }) { v ->
            updateTargetLayersLive { cur ->
                if (cur is TextLayer) TzPhotoEditRenderer.remeasureTextLayer(cur.copy(fontSize = v.toFloat()), cur, context) else cur
            }
        }
    }
    return true
}

internal fun ToolPanelHost.buildPaddingToolUi(body: LinearLayout, sel: CanvasLayer?): Boolean {
    val target = getTargetLayers().firstOrNull {
        it is TextLayer || it is ImageLayer || it is ShapeLayer
    } ?: sel ?: return true

    fun readPad(l: CanvasLayer): com.tzerone.tzphotoedit.model.LayerPaddingConfig = when (l) {
        is TextLayer -> l.boxPadding
        is ImageLayer -> l.boxPadding
        is ShapeLayer -> l.boxPadding
        else -> com.tzerone.tzphotoedit.model.LayerPaddingConfig()
    }

    fun applyPad(
        transform: (com.tzerone.tzphotoedit.model.LayerPaddingConfig) -> com.tzerone.tzphotoedit.model.LayerPaddingConfig
    ) {
        updateTargetLayersLive { cur ->
            when (cur) {
                is TextLayer -> {
                    val next = transform(cur.boxPadding)
                    val effL = if (next.enabled) (12f + next.left).coerceIn(0f, 360f) else 12f
                    val effR = if (next.enabled) (12f + next.right).coerceIn(0f, 360f) else 12f
                    TzPhotoEditRenderer.remeasureTextLayer(
                        cur.copy(boxPadding = next, paddingLeft = effL, paddingRight = effR),
                        cur,
                        context
                    )
                }
                is ImageLayer -> cur.copy(boxPadding = transform(cur.boxPadding))
                is ShapeLayer -> cur.copy(boxPadding = transform(cur.boxPadding))
                else -> cur
            }
        }
    }

    val initPad = readPad(target)
    var isLocked = initPad.locked
    val d = isDark()
    val lockAccentBlue = if (d) Color.parseColor("#2F6BFF") else Color.parseColor("#1E88E5")

    buildPopupShell(
        body = body,
        centerVertically = false,
        onReset = {
            applyPad {
                com.tzerone.tzphotoedit.model.LayerPaddingConfig(
                    enabled = false,
                    locked = true,
                    top = 0f,
                    bottom = 0f,
                    left = 0f,
                    right = 0f
                )
            }
            refreshActiveTool()
        }
    ) { left ->
        val content = addEnabledSection(left, initPad.enabled) { en ->
            applyPad { it.copy(enabled = en) }
        }

        // Modern boxy mode cards matching Relative Position / Align theme
        val modeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2); bottomMargin = dp(10) }
        }

        val slidersContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        val presetRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2); bottomMargin = dp(12) }
        }
        val presetValues = listOf(0, 8, 16, 24, 40, 64)
        val presetBtns = ArrayList<TextView>(presetValues.size)

        lateinit var btnLockedMode: TextView
        lateinit var btnUnlockedMode: TextView

        fun refreshPresetChips() {
            val curPad = readPad(getTargetLayers().firstOrNull() ?: getSelectedLayer() ?: target)
            val allEqual = curPad.top == curPad.bottom && curPad.bottom == curPad.left && curPad.left == curPad.right
            val activeVal = if (allEqual && curPad.enabled) curPad.top.roundToInt() else -1
            for (i in presetValues.indices) {
                val isAct = presetValues[i] == activeVal
                presetBtns[i].background = GradientDrawable().apply {
                    setColor(
                        if (isAct) ThemeManager.accentSoftBg(d)
                        else ThemeManager.cardElevatedBg(d)
                    )
                    cornerRadius = dp(9).toFloat()
                    setStroke(
                        dp(1),
                        if (isAct) lockAccentBlue else ThemeManager.borderColor(d)
                    )
                }
                presetBtns[i].setTextColor(
                    if (isAct) (if (d) Color.WHITE else lockAccentBlue)
                    else ThemeManager.textPrimary(d)
                )
            }
        }

        fun styleModeBtn(btn: TextView, active: Boolean) {
            btn.background = GradientDrawable().apply {
                setColor(if (active) ThemeManager.accentSoftBg(d) else ThemeManager.cardElevatedBg(d))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1.2f.toInt().coerceAtLeast(1)), if (active) lockAccentBlue else ThemeManager.borderColor(d))
            }
            btn.setTextColor(if (active) (if (d) Color.WHITE else lockAccentBlue) else ThemeManager.textPrimary(d))
            btn.typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }

        fun refreshLockVisual() {
            styleModeBtn(btnLockedMode, isLocked)
            styleModeBtn(btnUnlockedMode, !isLocked)
            refreshPresetChips()
        }

        fun rebuildSliders() {
            slidersContainer.removeAllViews()
            val curPad = readPad(getTargetLayers().firstOrNull() ?: getSelectedLayer() ?: target)
            if (isLocked) {
                val avg = ((curPad.top + curPad.bottom + curPad.left + curPad.right) / 4f)
                    .roundToInt().coerceIn(0, 300)
                addTzPhotoEditSlider(slidersContainer, "padding (all sides)", 0, 300, avg, { "${it}px" }) { v ->
                    val fv = v.toFloat()
                    applyPad {
                        it.copy(enabled = true, locked = true, top = fv, bottom = fv, left = fv, right = fv)
                    }
                    refreshPresetChips()
                }
            } else {
                addTzPhotoEditSlider(slidersContainer, "top (up)", 0, 300, curPad.top.roundToInt().coerceIn(0, 300), { "${it}px" }) { v ->
                    applyPad { it.copy(enabled = true, locked = false, top = v.toFloat()) }
                    refreshPresetChips()
                }
                addTzPhotoEditSlider(slidersContainer, "bottom (down)", 0, 300, curPad.bottom.roundToInt().coerceIn(0, 300), { "${it}px" }) { v ->
                    applyPad { it.copy(enabled = true, locked = false, bottom = v.toFloat()) }
                    refreshPresetChips()
                }
                addTzPhotoEditSlider(slidersContainer, "left", 0, 300, curPad.left.roundToInt().coerceIn(0, 300), { "${it}px" }) { v ->
                    applyPad { it.copy(enabled = true, locked = false, left = v.toFloat()) }
                    refreshPresetChips()
                }
                addTzPhotoEditSlider(slidersContainer, "right", 0, 300, curPad.right.roundToInt().coerceIn(0, 300), { "${it}px" }) { v ->
                    applyPad { it.copy(enabled = true, locked = false, right = v.toFloat()) }
                    refreshPresetChips()
                }
            }
            refreshPanelScroll(left)
        }

        btnLockedMode = TextView(context).apply {
            text = "All Sides"
            textSize = 12.5f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(6) }
            setOnClickListener {
                if (!isLocked) {
                    isLocked = true
                    val curPad = readPad(getTargetLayers().firstOrNull() ?: getSelectedLayer() ?: target)
                    val uni = maxOf(curPad.top, curPad.bottom, curPad.left, curPad.right)
                    applyPad { it.copy(locked = true, top = uni, bottom = uni, left = uni, right = uni) }
                    refreshLockVisual()
                    rebuildSliders()
                }
            }
        }

        btnUnlockedMode = TextView(context).apply {
            text = "Directional"
            textSize = 12.5f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(6) }
            setOnClickListener {
                if (isLocked) {
                    isLocked = false
                    applyPad { it.copy(locked = false) }
                    refreshLockVisual()
                    rebuildSliders()
                }
            }
        }

        modeRow.addView(btnLockedMode)
        modeRow.addView(btnUnlockedMode)

        for ((pIdx, pv) in presetValues.withIndex()) {
            val chip = TextView(context).apply {
                text = "${pv}"
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply {
                    val mStart = if (pIdx == 0) 0 else dp(3)
                    val mEnd = if (pIdx == presetValues.lastIndex) 0 else dp(3)
                    setMargins(mStart, 0, mEnd, 0)
                }
                setOnClickListener {
                    val fv = pv.toFloat()
                    applyPad {
                        it.copy(enabled = pv > 0, locked = true, top = fv, bottom = fv, left = fv, right = fv)
                    }
                    isLocked = true
                    refreshLockVisual()
                    rebuildSliders()
                }
            }
            presetBtns.add(chip)
            presetRow.addView(chip)
        }
        content.addView(modeRow)
        content.addView(slidersContainer)
        content.addView(presetRow)

        refreshLockVisual()
        rebuildSliders()

        content.addView(TextView(context).apply {
            text = "Expands bounding-box margin without resizing subject so blur and effects never clip."
            textSize = 11f
            setTextColor(ThemeManager.textSecondary(d))
            setPadding(dp(2), dp(4), dp(2), dp(2))
        })
    }
    return true
}

internal fun ToolPanelHost.buildTextStyleToolUi(body: LinearLayout, sel: CanvasLayer?): Boolean {
    val tl = (getTargetLayers().firstOrNull { it is TextLayer } ?: sel) as? TextLayer ?: return true
    buildPopupShell(
        body = body,
        centerVertically = true,
        onReset = {
            updateTargetLayersLive { cur ->
                if (cur is TextLayer) {
                    TzPhotoEditRenderer.remeasureTextLayer(
                        cur.copy(bold = false, italic = false, underline = false, strikethrough = false),
                        cur,
                        context
                    )
                } else cur
            }
            refreshActiveTool()
        }
    ) { left ->
        fun applyStyleUpdate(transform: (TextLayer) -> TextLayer) {
            updateTargetLayersLive { cur ->
                if (cur is TextLayer) TzPhotoEditRenderer.remeasureTextLayer(transform(cur), cur, context) else cur
            }
        }

        lateinit var cardBold: LinearLayout
        lateinit var cardItalic: LinearLayout
        lateinit var cardUnderline: LinearLayout
        lateinit var cardStrike: LinearLayout

        fun syncCards() {
            val cur = (getTargetLayers().firstOrNull { it is TextLayer } ?: getSelectedLayer()) as? TextLayer ?: tl
            styleBoxyGridIconCard(cardBold, cur.bold)
            styleBoxyGridIconCard(cardItalic, cur.italic)
            styleBoxyGridIconCard(cardUnderline, cur.underline)
            styleBoxyGridIconCard(cardStrike, cur.strikethrough)
        }

        val styleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setPadding(0, dp(4), 0, dp(4))
        }

        fun makeBox(iconRes: Int, active: Boolean, onClick: () -> Unit): LinearLayout {
            return createBoxyGridIconCard(
                iconRes = iconRes,
                active = active,
                forceDarkCardWhiteIcon = true,
                iconSizeDp = 26,
                onClick = onClick
            ).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(62), 1f).apply {
                    setMargins(dp(4), dp(2), dp(4), dp(2))
                }
            }
        }

        cardBold = makeBox(R.drawable.ic_text_bold, tl.bold) {
            val cur = (getTargetLayers().firstOrNull { it is TextLayer } ?: getSelectedLayer()) as? TextLayer ?: tl
            applyStyleUpdate { it.copy(bold = !cur.bold) }
            syncCards()
        }
        cardItalic = makeBox(R.drawable.ic_text_italic, tl.italic) {
            val cur = (getTargetLayers().firstOrNull { it is TextLayer } ?: getSelectedLayer()) as? TextLayer ?: tl
            applyStyleUpdate { it.copy(italic = !cur.italic) }
            syncCards()
        }
        cardUnderline = makeBox(R.drawable.ic_text_underline, tl.underline) {
            val cur = (getTargetLayers().firstOrNull { it is TextLayer } ?: getSelectedLayer()) as? TextLayer ?: tl
            applyStyleUpdate { it.copy(underline = !cur.underline) }
            syncCards()
        }
        cardStrike = makeBox(R.drawable.ic_text_strikethrough, tl.strikethrough) {
            val cur = (getTargetLayers().firstOrNull { it is TextLayer } ?: getSelectedLayer()) as? TextLayer ?: tl
            applyStyleUpdate { it.copy(strikethrough = !cur.strikethrough) }
            syncCards()
        }

        styleRow.addView(cardBold)
        styleRow.addView(cardItalic)
        styleRow.addView(cardUnderline)
        styleRow.addView(cardStrike)
        left.addView(styleRow)
    }
    return true
}

internal fun ToolPanelHost.buildTextCurveToolUi(body: LinearLayout, sel: CanvasLayer?): Boolean {
    val tl = (getTargetLayers().firstOrNull { it is TextLayer } ?: sel) as? TextLayer ?: return true
    buildPopupShell(
        body = body,
        onReset = {
            updateTargetLayersLive { cur ->
                if (cur is TextLayer) TzPhotoEditRenderer.remeasureTextLayer(cur.copy(curve = 0), cur, context) else cur
            }
            refreshActiveTool()
        }
    ) { left ->
        addTzPhotoEditSlider(left, "bending", -100, 100, tl.curve, { "${it}°" }) { v ->
            updateTargetLayersLive { cur ->
                if (cur is TextLayer) TzPhotoEditRenderer.remeasureTextLayer(cur.copy(curve = v), cur, context) else cur
            }
        }
    }
    return true
}

internal fun ToolPanelHost.buildTextBgToolUi(body: LinearLayout, sel: CanvasLayer?): Boolean {
    val tl = (getTargetLayers().firstOrNull { it is TextLayer } ?: sel) as? TextLayer ?: return true
    fun updateTextBg(transform: (TextBackgroundConfig) -> TextBackgroundConfig) {
        updateTargetLayersLive { cur ->
            if (cur is TextLayer) {
                val next = cur.copy(background = transform(cur.background))
                TzPhotoEditRenderer.remeasureTextLayer(next, cur, context)
            } else cur
        }
    }
    buildPopupShell(
        body = body,
        centerVertically = false,
        onReset = {
            updateTextBg { TextBackgroundConfig(enabled = false) }
            refreshActiveTool()
        }
    ) { left ->
        val content = addUnifiedColorSection(
            parent = left,
            sectionKey = "text_bg",
            showEnableToggle = true,
            initialEnabled = tl.background.enabled,
            supportsGradient = true,
            initialGradientMode = tl.background.fillType == FillType.GRADIENT,
            currentColor = { ((getTargetLayers().firstOrNull { it is TextLayer } ?: getSelectedLayer()) as? TextLayer)?.background?.color ?: tl.background.color },
            currentGradient = { ((getTargetLayers().firstOrNull { it is TextLayer } ?: getSelectedLayer()) as? TextLayer)?.background?.gradient ?: tl.background.gradient },
            onToggleEnabled = { en ->
                updateTextBg { it.copy(enabled = en) }
            },
            onPickColor = { c ->
                updateTextBg { it.copy(enabled = true, fillType = FillType.COLOR, color = c) }
            },
            onPickGradient = { g ->
                updateTextBg { it.copy(enabled = true, fillType = FillType.GRADIENT, gradient = g) }
            }
        )
        addTzPhotoEditSlider(content, "corner radius", 0, 200, tl.background.radius.toInt().coerceIn(0, 200), { "${it}px" }) { v ->
            updateTextBg { it.copy(enabled = true, radius = v.toFloat()) }
        }
        addTzPhotoEditSlider(content, "background size", 0, 500, tl.background.size.coerceIn(0, 500), { "$it%" }) { v ->
            updateTextBg { it.copy(enabled = true, size = v) }
        }
    }
    return true
}

internal fun ToolPanelHost.buildTextAlignToolUi(body: LinearLayout, sel: CanvasLayer?): Boolean {
    val tl = (getTargetLayers().firstOrNull { it is TextLayer } ?: sel) as? TextLayer ?: return true
    buildPopupShell(
        body = body,
        centerVertically = true,
        onReset = {
            updateTargetLayersLive { cur ->
                if (cur is TextLayer) cur.copy(align = 1) else cur
            }
            refreshActiveTool()
        }
    ) { left ->
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        fun rebuild() {
            row.removeAllViews()
            val cur = (getTargetLayers().firstOrNull { it is TextLayer } ?: getSelectedLayer()) as? TextLayer ?: tl
            fun addAlignBox(iconRes: Int, alignValue: Int) {
                val card = createBoxyGridIconCard(
                    iconRes = iconRes,
                    active = cur.align == alignValue,
                    forceDarkCardWhiteIcon = true,
                    iconSizeDp = 26
                ) {
                    updateTargetLayersLive { if (it is TextLayer) it.copy(align = alignValue) else it }
                    rebuild()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, dp(58), 1f).apply {
                        setMargins(dp(4), dp(3), dp(4), dp(3))
                    }
                }
                row.addView(card)
            }
            addAlignBox(R.drawable.ic_text_align_left, 0)
            addAlignBox(R.drawable.ic_text_align_center, 1)
            addAlignBox(R.drawable.ic_text_align_right, 2)
        }
        rebuild()
        left.addView(row)
    }
    return true
}

internal fun ToolPanelHost.buildTextSpacingToolUi(body: LinearLayout, sel: CanvasLayer?): Boolean {
    val tl = (getTargetLayers().firstOrNull { it is TextLayer } ?: sel) as? TextLayer ?: return true
    buildPopupShell(
        body = body,
        onReset = {
            updateTargetLayersLive { cur ->
                if (cur is TextLayer) {
                    TzPhotoEditRenderer.remeasureTextLayer(cur.copy(letterSpacing = 0f, lineSpacing = 1.15f), cur, context)
                } else cur
            }
            refreshActiveTool()
        }
    ) { left ->
        addTzPhotoEditSlider(left, "letter spacing", -30, 200, (tl.letterSpacing * 100f).roundToInt().coerceIn(-30, 200), { "$it" }) { v ->
            updateTargetLayersLive { cur ->
                if (cur is TextLayer) TzPhotoEditRenderer.remeasureTextLayer(cur.copy(letterSpacing = v / 100f), cur, context) else cur
            }
        }
        addTzPhotoEditSlider(left, "line spacing", 40, 400, (tl.lineSpacing * 100f).roundToInt().coerceIn(40, 400), { "$it" }) { v ->
            updateTargetLayersLive { cur ->
                if (cur is TextLayer) TzPhotoEditRenderer.remeasureTextLayer(cur.copy(lineSpacing = v / 100f), cur, context) else cur
            }
        }
    }
    return true
}

internal fun ToolPanelHost.buildReflectionToolUi(body: LinearLayout, sel: CanvasLayer?): Boolean {
    val refLayer = getTargetLayers().firstOrNull { it is TextLayer || it is ImageLayer } ?: sel
    val refl = when (refLayer) {
        is TextLayer -> refLayer.reflection
        is ImageLayer -> refLayer.reflection
        else -> {
            buildPopupShell(body) { left ->
                left.addView(TextView(context).apply {
                    text = "Select a text or image layer to adjust Reflection."
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setTextColor(ThemeManager.textSecondary(isDark()))
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                })
            }
            return true
        }
    }
    fun updateRefl(transform: (ReflectionConfig) -> ReflectionConfig) {
        updateTargetLayersLive { cur ->
            when (cur) {
                is TextLayer -> cur.copy(reflection = transform(cur.reflection))
                is ImageLayer -> cur.copy(reflection = transform(cur.reflection))
                else -> cur
            }
        }
    }
    buildPopupShell(
        body = body,
        centerVertically = false,
        onReset = {
            updateRefl { ReflectionConfig(enabled = false) }
            refreshActiveTool()
        }
    ) { left ->
        val content = addEnabledSection(left, refl.enabled) { en ->
            updateRefl { it.copy(enabled = en) }
        }
        addTzPhotoEditSlider(content, "vertical offset", -500, 500, refl.offset.roundToInt().coerceIn(-500, 500), { "${it}px" }) { v ->
            updateRefl { it.copy(enabled = true, offset = v.toFloat()) }
        }
        addTzPhotoEditSlider(content, "opacity", 0, 100, refl.opacity.coerceIn(0, 100), { "$it%" }) { v ->
            updateRefl { it.copy(enabled = true, opacity = v) }
        }
        addTzPhotoEditSlider(content, "stretch", 10, 300, refl.stretch.coerceIn(10, 300), { "$it%" }) { v ->
            updateRefl { it.copy(enabled = true, stretch = v) }
        }
        addTzPhotoEditSlider(content, "gradient", 0, 100, refl.gradient.coerceIn(0, 100), { "$it%" }) { v ->
            updateRefl { it.copy(enabled = true, gradient = v) }
        }
        val d = isDark()
        val revRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(4), dp(2), dp(4))
        }
        revRow.addView(TextView(context).apply {
            text = "Gradient Reverse"
            textSize = 13f
            setTextColor(ThemeManager.textSecondary(d))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val swRev = SwitchMaterial(context).apply {
            isChecked = refl.gradientReverse
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            ThemeManager.applySwitchTheme(this, d)
            setOnCheckedChangeListener { _, checked ->
                updateRefl { it.copy(enabled = true, gradientReverse = checked) }
            }
        }
        revRow.addView(swRev)
        content.addView(revRow)
    }
    return true
}

internal fun ToolPanelHost.buildTextureToolUi(body: LinearLayout, sel: CanvasLayer?): Boolean {
    val hasTextureTarget = getTargetLayers().any { it is TextLayer || it is ShapeLayer || it is ImageLayer } ||
        sel is TextLayer || sel is ShapeLayer || sel is ImageLayer
    if (!hasTextureTarget) return true

    val d = isDark()
    val fg = ThemeManager.textPrimary(d)
    val mainHandler = Handler(Looper.getMainLooper())

    var lastAppliedPath: String? = when (sel) {
        is TextLayer -> sel.textureUri
        is ShapeLayer -> sel.textureUri
        else -> null
    }
    var texEnabled = when (sel) {
        is TextLayer -> sel.materialEnabled || !sel.textureUri.isNullOrBlank()
        is ShapeLayer -> sel.materialEnabled || !sel.textureUri.isNullOrBlank()
        is ImageLayer -> sel.shining.enabled
        else -> false
    }
    var texScalePct = when (sel) {
        is TextLayer -> (sel.textureScale * 100f).roundToInt().coerceIn(15, 300)
        is ShapeLayer -> (sel.textureScale * 100f).roundToInt().coerceIn(15, 300)
        else -> 100
    }
    var texOffsetXPct = when (sel) {
        is TextLayer -> sel.textureOffsetX.roundToInt().coerceIn(-100, 100)
        is ShapeLayer -> sel.textureOffsetX.roundToInt().coerceIn(-100, 100)
        else -> 0
    }
    var texOffsetYPct = when (sel) {
        is TextLayer -> sel.textureOffsetY.roundToInt().coerceIn(-100, 100)
        is ShapeLayer -> sel.textureOffsetY.roundToInt().coerceIn(-100, 100)
        else -> 0
    }
    var shineStrength = when (sel) {
        is TextLayer -> if (sel.shining.enabled) sel.shining.intensity else 0
        is ShapeLayer -> if (sel.shining.enabled) sel.shining.intensity else 0
        is ImageLayer -> if (sel.shining.enabled) sel.shining.intensity else 0
        else -> 0
    }
    var embossOn = when (sel) {
        is TextLayer -> sel.emboss.enabled
        is ShapeLayer -> sel.emboss.enabled
        is ImageLayer -> sel.emboss.enabled
        else -> false
    }
    var activePresetId: String? = MaterialEngine.findPresetByFilePath(lastAppliedPath)?.id
    var rememberedPreset: MaterialEngine.MaterialPreset =
        MaterialEngine.builtInPresets.firstOrNull { it.id == activePresetId }
            ?: MaterialEngine.builtInPresets.first()

    fun applyTextureLive(texPath: String?, tintColor: Int?, enabled: Boolean = texEnabled) {
        if (enabled && !texPath.isNullOrBlank()) {
            lastAppliedPath = texPath
        }
        val scaleFloat = (texScalePct.coerceIn(15, 300) / 100f)
        val oxFloat = texOffsetXPct.coerceIn(-100, 100).toFloat()
        val oyFloat = texOffsetYPct.coerceIn(-100, 100).toFloat()
        val isMat = enabled && (activePresetId != null || shineStrength > 0)

        updateTargetLayersLive { layer ->
            val nextShining = if (isMat && shineStrength > 0 && (texPath != null || tintColor != null)) {
                ShiningConfig(
                    enabled = true,
                    intensity = shineStrength,
                    specularBoost = (shineStrength * 0.78f).toInt().coerceIn(0, 100),
                    opacity = (45 + (shineStrength * 0.55f).toInt()).coerceIn(0, 100)
                )
            } else {
                ShiningConfig(enabled = false)
            }
            val nextEmboss: (EmbossConfig) -> EmbossConfig = { cur ->
                if (enabled && embossOn && (texPath != null || tintColor != null)) {
                    cur.copy(
                        enabled = true,
                        intensity = (40 + (shineStrength * 0.35f).toInt()).coerceIn(20, 95),
                        ambient = 42,
                        hardness = 58
                    )
                } else if (!enabled) {
                    cur.copy(enabled = false)
                } else {
                    cur
                }
            }
            when (layer) {
                is TextLayer -> layer.copy(
                    textureUri = if (enabled) texPath else null,
                    textureScale = scaleFloat,
                    textureOffsetX = oxFloat,
                    textureOffsetY = oyFloat,
                    materialEnabled = enabled,
                    shining = nextShining,
                    emboss = nextEmboss(layer.emboss)
                )
                is ShapeLayer -> layer.copy(
                    textureUri = if (enabled) texPath else null,
                    textureScale = scaleFloat,
                    textureOffsetX = oxFloat,
                    textureOffsetY = oyFloat,
                    materialEnabled = enabled,
                    shining = nextShining,
                    emboss = nextEmboss(layer.emboss)
                )
                is ImageLayer -> layer.copy(
                    shining = nextShining,
                    emboss = nextEmboss(layer.emboss)
                )
                else -> layer
            }
        }
    }

    fun removeTextures() {
        texEnabled = false
        activePresetId = null
        lastAppliedPath = null
        shineStrength = 0
        applyTextureLive(null, null, enabled = false)
    }

    fun selectPreset(preset: MaterialEngine.MaterialPreset) {
        rememberedPreset = preset
        activePresetId = preset.id
        texEnabled = true
        if (shineStrength == 0) shineStrength = 68
        val tint = MaterialEngine.primarySwatchColor(preset)
        RenderCacheManager.ioExecutor.execute {
            val path = runCatching {
                MaterialEngine.getOrCreatePresetFile(context, preset, size = 512)
            }.getOrNull()
            mainHandler.post {
                if (path != null) {
                    applyTextureLive(path, tint, enabled = true)
                } else {
                    Toast.makeText(context, "Could not apply material", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    buildPopupShell(
        body = body,
        centerVertically = false,
        onReset = {
            texScalePct = 100
            texOffsetXPct = 0
            texOffsetYPct = 0
            removeTextures()
            refreshActiveTool()
        }
    ) { left ->
        lateinit var controlsContainer: LinearLayout
        val cardViews = LinkedHashMap<String, LinearLayout>()

        fun styleSwatchCard(card: LinearLayout, active: Boolean) {
            val bgCol = when {
                d && active -> Color.parseColor("#3A3A40")
                d -> Color.parseColor("#262628")
                active -> Color.parseColor("#DCECE9")
                else -> ThemeManager.cardElevatedBg(false)
            }
            val strokeCol = when {
                active && d -> Color.parseColor("#A5F3FC")
                active -> Color.parseColor("#5FA399")
                d -> Color.parseColor("#37363B")
                else -> ThemeManager.borderColor(false)
            }
            card.background = GradientDrawable().apply {
                setColor(bgCol)
                cornerRadius = dp(12).toFloat()
                setStroke(if (active) dp(2) else dp(1), strokeCol)
            }
            (card.getChildAt(1) as? TextView)?.setTextColor(fg)
        }

        fun updateSelection() {
            cardViews.forEach { (id, card) ->
                styleSwatchCard(card, active = texEnabled && id == activePresetId)
            }
        }

        // Top On/Off toggle switch
        controlsContainer = addEnabledSection(
            parent = left,
            initialEnabled = texEnabled
        ) { enabled ->
            texEnabled = enabled
            if (!enabled) {
                applyTextureLive(null, null, enabled = false)
                updateSelection()
            } else {
                val existing = lastAppliedPath
                if (!existing.isNullOrBlank()) {
                    val preset = MaterialEngine.findPresetByFilePath(existing)
                    if (preset != null) {
                        selectPreset(preset)
                    } else {
                        applyTextureLive(existing, null, enabled = true)
                    }
                } else {
                    selectPreset(rememberedPreset)
                }
                updateSelection()
            }
        }

        // Classic Texture actions: Pick Image & Remove Texture
        addPillButtonRow(
            controlsContainer,
            listOf(
                "Pick Image" to { onPickTextureImage() },
                "Remove Texture" to {
                    removeTextures()
                    updateSelection()
                    refreshActiveTool()
                }
            )
        )

        // Merged realistic Material & custom texture swatch strip
        val cardScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
                bottomMargin = dp(8)
            }
        }
        val cardRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }

        fun buildCardItem(preset: MaterialEngine.MaterialPreset): Pair<FrameLayout, LinearLayout> {
            val wrapper = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(74), dp(80)).apply {
                    setMargins(dp(3), dp(2), dp(3), dp(2))
                }
            }
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setPadding(dp(5), dp(6), dp(5), dp(5))
                layoutParams = FrameLayout.LayoutParams(dp(70), dp(76), Gravity.CENTER)
            }
            val swatch = ImageView(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { bottomMargin = dp(4) }
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                background = GradientDrawable().apply {
                    cornerRadius = dp(9).toFloat()
                    setColor(MaterialEngine.primarySwatchColor(preset))
                }
            }
            val thumb = runCatching { MaterialEngine.loadPresetThumbnail(context, preset, 112) }.getOrNull()
            if (thumb != null && !thumb.isRecycled) {
                swatch.setImageBitmap(thumb)
            } else {
                RenderCacheManager.ioExecutor.execute {
                    val loaded = runCatching { MaterialEngine.loadPresetThumbnail(context, preset, 112) }.getOrNull()
                    mainHandler.post {
                        if (loaded != null && !loaded.isRecycled) swatch.setImageBitmap(loaded)
                    }
                }
            }
            val tv = TextView(context).apply {
                text = preset.name
                textSize = 10f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                isSingleLine = true
                includeFontPadding = false
                setTextColor(fg)
            }
            card.addView(swatch)
            card.addView(tv)
            card.setOnClickListener {
                selectPreset(preset)
                controlsContainer.alpha = 1f
                updateSelection()
            }
            styleSwatchCard(card, active = texEnabled && activePresetId == preset.id)
            wrapper.addView(card)

            if (preset.isCustom) {
                val closeBtn = TextView(context).apply {
                    text = "×"
                    textSize = 11.5f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    setTextColor(Color.WHITE)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(ThemeManager.dangerColor(d))
                        setStroke(dp(1), if (d) Color.parseColor("#262628") else Color.WHITE)
                    }
                    layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP or Gravity.END).apply {
                        topMargin = 0
                        marginEnd = 0
                    }
                    setOnClickListener {
                        Dialogs.showConfirmDialog(
                            context = context,
                            title = "Remove Texture",
                            message = "Are you sure you want to remove \"${preset.name}\" from your custom textures?",
                            confirmLabel = "Delete",
                            cancelLabel = "Cancel",
                            destructive = true
                        ) {
                            MaterialEngine.deleteCustomPreset(preset)
                            if (activePresetId == preset.id) {
                                removeTextures()
                            }
                            refreshActiveTool()
                        }
                    }
                }
                wrapper.addView(closeBtn)
            }
            return wrapper to card
        }

        // Symmetrical "+" Add custom 1:1 cropped texture/material card
        val addWrapper = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(74), dp(80)).apply {
                setMargins(dp(3), dp(2), dp(3), dp(2))
            }
        }
        val addCard = createProBoxyCard(
            iconRes = R.drawable.ic_add,
            label = "Add",
            active = false,
            widthDp = 70,
            heightDp = 76
        ) {
            onPickPaletteAnalyzeImage { path ->
                if (path.isBlank()) return@onPickPaletteAnalyzeImage
                RenderCacheManager.ioExecutor.execute {
                    val saved = MaterialEngine.saveCustomMaterialFromFile(context, path)
                    mainHandler.post {
                        if (saved != null) {
                            texEnabled = true
                            activePresetId = saved.id
                            rememberedPreset = saved
                            applyTextureLive(saved.customFilePath, null, enabled = true)
                            refreshActiveTool()
                        } else {
                            Toast.makeText(context, "Could not add custom texture", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
        addCard.layoutParams = FrameLayout.LayoutParams(dp(70), dp(76), Gravity.CENTER)
        addWrapper.addView(addCard)
        cardRow.addView(addWrapper)

        for (preset in MaterialEngine.loadCustomPresets(context)) {
            val (wrapper, card) = buildCardItem(preset)
            cardViews[preset.id] = card
            cardRow.addView(wrapper)
        }
        for (preset in MaterialEngine.builtInPresets) {
            val (wrapper, card) = buildCardItem(preset)
            cardViews[preset.id] = card
            cardRow.addView(wrapper)
        }
        cardScroll.addView(cardRow)
        controlsContainer.addView(cardScroll)

        // Scale slider (100% = full 1:1 fit; < 100% = repeat tiles; > 100% = zoom in)
        addTzPhotoEditSlider(
            parent = controlsContainer,
            label = "Scale (Tile < 100%)",
            min = 15,
            max = 300,
            current = texScalePct,
            formatValue = { "$it%" }
        ) { v ->
            texScalePct = v.coerceIn(15, 300)
            if (texEnabled && !lastAppliedPath.isNullOrBlank()) {
                applyTextureLive(lastAppliedPath, null, enabled = true)
            }
        }

        // Position X (Left / Right)
        addTzPhotoEditSlider(
            parent = controlsContainer,
            label = "Position X",
            min = -100,
            max = 100,
            current = texOffsetXPct,
            formatValue = { if (it > 0) "+$it%" else "$it%" }
        ) { v ->
            texOffsetXPct = v.coerceIn(-100, 100)
            if (texEnabled && !lastAppliedPath.isNullOrBlank()) {
                applyTextureLive(lastAppliedPath, null, enabled = true)
            }
        }

        // Position Y (Up / Down)
        addTzPhotoEditSlider(
            parent = controlsContainer,
            label = "Position Y",
            min = -100,
            max = 100,
            current = texOffsetYPct,
            formatValue = { if (it > 0) "+$it%" else "$it%" }
        ) { v ->
            texOffsetYPct = v.coerceIn(-100, 100)
            if (texEnabled && !lastAppliedPath.isNullOrBlank()) {
                applyTextureLive(lastAppliedPath, null, enabled = true)
            }
        }

        // Shine / Gloss slider
        addTzPhotoEditSlider(
            parent = controlsContainer,
            label = "Shine / Gloss",
            min = 0,
            max = 100,
            current = shineStrength,
            formatValue = { "$it%" }
        ) { v ->
            shineStrength = v.coerceIn(0, 100)
            if (texEnabled && (!lastAppliedPath.isNullOrBlank() || activePresetId != null)) {
                applyTextureLive(lastAppliedPath, null, enabled = true)
            }
        }

        // 3D Emboss toggle pill
        val embossRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        val embossPill = TextView(context).apply {
            text = if (embossOn) "3D Emboss: ON" else "3D Emboss: OFF"
            textSize = 11.2f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = cardPillDrawable(embossOn)
            setTextColor(if (embossOn) Color.WHITE else fg)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener {
                embossOn = !embossOn
                text = if (embossOn) "3D Emboss: ON" else "3D Emboss: OFF"
                background = cardPillDrawable(embossOn)
                setTextColor(if (embossOn) Color.WHITE else fg)
                if (texEnabled && (!lastAppliedPath.isNullOrBlank() || activePresetId != null)) {
                    applyTextureLive(lastAppliedPath, null, enabled = true)
                }
            }
        }
        embossRow.addView(embossPill)
        controlsContainer.addView(embossRow)
    }
    return true
}
