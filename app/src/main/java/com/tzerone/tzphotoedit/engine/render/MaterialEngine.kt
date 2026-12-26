package com.tzerone.tzphotoedit.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.util.LruCache
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Photorealistic metallic & foil Material library (zero network dependencies, offline cached).
 * Generates crisp 512x512 lossless PNG textures cached in filesDir/materials/ using
 * multi-band physically-inspired specular reflection curves, champagne/ivory peaks,
 * anisotropic brushed grain, and seamless periodic edge continuity so tiling at scale < 100%
 * flows smoothly without harsh seams.
 */
object MaterialEngine {

    private const val CACHE_VERSION = "v4"
    private val thumbCache = object : LruCache<String, Bitmap>(32) {}

    data class MaterialPreset(
        val id: String,
        val name: String,
        val colors: IntArray,
        val positions: FloatArray,
        val brushedAlpha: Int = 24,
        val specularColor: Int = Color.WHITE,
        val foilRippleStrength: Float = 0.22f,
        val softboxAlpha: Int = 92,
        val isCustom: Boolean = false,
        val customFilePath: String? = null
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is MaterialPreset) return false
            return id == other.id
        }
        override fun hashCode(): Int = id.hashCode()
    }

    val builtInPresets: List<MaterialPreset> = listOf(
        // Authentic 24K studio-lit luxury gold with deep amber shadows & warm champagne specular peaks
        MaterialPreset(
            id = "mat_gold",
            name = "Gold",
            colors = intArrayOf(
                Color.parseColor("#5C3B02"),
                Color.parseColor("#A67511"),
                Color.parseColor("#DFAC32"),
                Color.parseColor("#FFF4B8"),
                Color.parseColor("#C99219"),
                Color.parseColor("#F5D36A"),
                Color.parseColor("#FFFBE0"),
                Color.parseColor("#B57E12"),
                Color.parseColor("#6B4504")
            ),
            positions = floatArrayOf(0f, 0.14f, 0.29f, 0.42f, 0.56f, 0.69f, 0.80f, 0.90f, 1f),
            brushedAlpha = 22,
            specularColor = Color.parseColor("#FFF8D1"),
            foilRippleStrength = 0.28f,
            softboxAlpha = 115
        ),
        MaterialPreset(
            id = "mat_rose_gold",
            name = "Rose Gold",
            colors = intArrayOf(
                Color.parseColor("#5D2F2D"),
                Color.parseColor("#A9625C"),
                Color.parseColor("#DC9790"),
                Color.parseColor("#FFE4DF"),
                Color.parseColor("#BD726C"),
                Color.parseColor("#F6C5BC"),
                Color.parseColor("#FFF1EE"),
                Color.parseColor("#9C5550"),
                Color.parseColor("#5E302E")
            ),
            positions = floatArrayOf(0f, 0.14f, 0.29f, 0.43f, 0.57f, 0.70f, 0.81f, 0.91f, 1f),
            brushedAlpha = 20,
            specularColor = Color.parseColor("#FFEFEB"),
            foilRippleStrength = 0.25f,
            softboxAlpha = 108
        ),
        MaterialPreset(
            id = "mat_silver",
            name = "Silver",
            colors = intArrayOf(
                Color.parseColor("#4B5158"),
                Color.parseColor("#9AA2AA"),
                Color.parseColor("#D9DFE5"),
                Color.parseColor("#FFFFFF"),
                Color.parseColor("#889098"),
                Color.parseColor("#E6ECF1"),
                Color.parseColor("#FFFFFF"),
                Color.parseColor("#7D868F"),
                Color.parseColor("#4A5057")
            ),
            positions = floatArrayOf(0f, 0.14f, 0.29f, 0.43f, 0.57f, 0.70f, 0.81f, 0.91f, 1f),
            brushedAlpha = 18,
            specularColor = Color.WHITE,
            foilRippleStrength = 0.24f,
            softboxAlpha = 120
        ),
        MaterialPreset(
            id = "mat_steel",
            name = "Steel",
            colors = intArrayOf(
                Color.parseColor("#2D343C"),
                Color.parseColor("#6E7883"),
                Color.parseColor("#B6BFC8"),
                Color.parseColor("#EAEFF4"),
                Color.parseColor("#616B76"),
                Color.parseColor("#C7CFD7"),
                Color.parseColor("#F1F5F8"),
                Color.parseColor("#5A646E"),
                Color.parseColor("#2C333B")
            ),
            positions = floatArrayOf(0f, 0.14f, 0.29f, 0.43f, 0.57f, 0.70f, 0.81f, 0.91f, 1f),
            brushedAlpha = 42,
            specularColor = Color.parseColor("#F4F8FB"),
            foilRippleStrength = 0.18f,
            softboxAlpha = 98
        ),
        MaterialPreset(
            id = "mat_iron",
            name = "Iron",
            colors = intArrayOf(
                Color.parseColor("#14171B"),
                Color.parseColor("#353B43"),
                Color.parseColor("#666E78"),
                Color.parseColor("#9AA3AE"),
                Color.parseColor("#2A2F36"),
                Color.parseColor("#6E7682"),
                Color.parseColor("#A5AEBA"),
                Color.parseColor("#383E47"),
                Color.parseColor("#15181C")
            ),
            positions = floatArrayOf(0f, 0.14f, 0.29f, 0.43f, 0.57f, 0.70f, 0.81f, 0.91f, 1f),
            brushedAlpha = 46,
            specularColor = Color.parseColor("#D9E0E8"),
            foilRippleStrength = 0.16f,
            softboxAlpha = 78
        ),
        MaterialPreset(
            id = "mat_copper",
            name = "Copper",
            colors = intArrayOf(
                Color.parseColor("#471D0A"),
                Color.parseColor("#96431D"),
                Color.parseColor("#D17444"),
                Color.parseColor("#FFD2B4"),
                Color.parseColor("#A14B22"),
                Color.parseColor("#E69666"),
                Color.parseColor("#FFE4D1"),
                Color.parseColor("#8C3E1A"),
                Color.parseColor("#451C09")
            ),
            positions = floatArrayOf(0f, 0.14f, 0.29f, 0.43f, 0.57f, 0.70f, 0.81f, 0.91f, 1f),
            brushedAlpha = 28,
            specularColor = Color.parseColor("#FFE6D4"),
            foilRippleStrength = 0.24f,
            softboxAlpha = 104
        ),
        MaterialPreset(
            id = "mat_bronze",
            name = "Bronze",
            colors = intArrayOf(
                Color.parseColor("#3B270F"),
                Color.parseColor("#825B28"),
                Color.parseColor("#BF9352"),
                Color.parseColor("#F5DBA9"),
                Color.parseColor("#8D652E"),
                Color.parseColor("#D4AA6A"),
                Color.parseColor("#FAE6BD"),
                Color.parseColor("#755122"),
                Color.parseColor("#3D2810")
            ),
            positions = floatArrayOf(0f, 0.14f, 0.29f, 0.43f, 0.57f, 0.70f, 0.81f, 0.91f, 1f),
            brushedAlpha = 32,
            specularColor = Color.parseColor("#FFF0CC"),
            foilRippleStrength = 0.22f,
            softboxAlpha = 96
        ),
        MaterialPreset(
            id = "mat_titanium",
            name = "Titanium",
            colors = intArrayOf(
                Color.parseColor("#32373E"),
                Color.parseColor("#6E747E"),
                Color.parseColor("#AEB5C0"),
                Color.parseColor("#E6ECF5"),
                Color.parseColor("#5B616B"),
                Color.parseColor("#BAC2CD"),
                Color.parseColor("#EFF3F9"),
                Color.parseColor("#5F6670"),
                Color.parseColor("#32373E")
            ),
            positions = floatArrayOf(0f, 0.14f, 0.29f, 0.43f, 0.57f, 0.70f, 0.81f, 0.91f, 1f),
            brushedAlpha = 30,
            specularColor = Color.parseColor("#F2F6FC"),
            foilRippleStrength = 0.20f,
            softboxAlpha = 96
        ),
        MaterialPreset(
            id = "mat_platinum",
            name = "Platinum",
            colors = intArrayOf(
                Color.parseColor("#666E78"),
                Color.parseColor("#B0B8C2"),
                Color.parseColor("#E4E9EE"),
                Color.parseColor("#FFFFFF"),
                Color.parseColor("#9AA3AE"),
                Color.parseColor("#ECF0F4"),
                Color.parseColor("#FFFFFF"),
                Color.parseColor("#939CA7"),
                Color.parseColor("#666E78")
            ),
            positions = floatArrayOf(0f, 0.14f, 0.29f, 0.43f, 0.57f, 0.70f, 0.81f, 0.91f, 1f),
            brushedAlpha = 14,
            specularColor = Color.WHITE,
            foilRippleStrength = 0.22f,
            softboxAlpha = 122
        ),
        MaterialPreset(
            id = "mat_emerald",
            name = "Emerald",
            colors = intArrayOf(
                Color.parseColor("#022B1C"),
                Color.parseColor("#0A6E4B"),
                Color.parseColor("#1DA877"),
                Color.parseColor("#A6FFE0"),
                Color.parseColor("#06573A"),
                Color.parseColor("#3ED49D"),
                Color.parseColor("#CCFFEE"),
                Color.parseColor("#086142"),
                Color.parseColor("#022B1C")
            ),
            positions = floatArrayOf(0f, 0.14f, 0.29f, 0.43f, 0.57f, 0.70f, 0.81f, 0.91f, 1f),
            brushedAlpha = 18,
            specularColor = Color.parseColor("#D8FFF0"),
            foilRippleStrength = 0.24f,
            softboxAlpha = 100
        ),
        MaterialPreset(
            id = "mat_sapphire",
            name = "Sapphire",
            colors = intArrayOf(
                Color.parseColor("#061638"),
                Color.parseColor("#144296"),
                Color.parseColor("#2E73E0"),
                Color.parseColor("#C2E0FF"),
                Color.parseColor("#0E3278"),
                Color.parseColor("#5498FF"),
                Color.parseColor("#E0F0FF"),
                Color.parseColor("#123C8C"),
                Color.parseColor("#061638")
            ),
            positions = floatArrayOf(0f, 0.14f, 0.29f, 0.43f, 0.57f, 0.70f, 0.81f, 0.91f, 1f),
            brushedAlpha = 18,
            specularColor = Color.parseColor("#E0F0FF"),
            foilRippleStrength = 0.24f,
            softboxAlpha = 102
        ),
        MaterialPreset(
            id = "mat_ruby",
            name = "Ruby",
            colors = intArrayOf(
                Color.parseColor("#360310"),
                Color.parseColor("#960D30"),
                Color.parseColor("#D92956"),
                Color.parseColor("#FFC2D1"),
                Color.parseColor("#7D0826"),
                Color.parseColor("#F0597F"),
                Color.parseColor("#FFE0E8"),
                Color.parseColor("#8A0B2B"),
                Color.parseColor("#360310")
            ),
            positions = floatArrayOf(0f, 0.14f, 0.29f, 0.43f, 0.57f, 0.70f, 0.81f, 0.91f, 1f),
            brushedAlpha = 18,
            specularColor = Color.parseColor("#FFE2EA"),
            foilRippleStrength = 0.24f,
            softboxAlpha = 102
        ),
        MaterialPreset(
            id = "mat_holographic",
            name = "Holo",
            colors = intArrayOf(
                Color.parseColor("#A5B4FC"),
                Color.parseColor("#F9A8D4"),
                Color.parseColor("#FDE68A"),
                Color.parseColor("#6EE7B7"),
                Color.parseColor("#67E8F9"),
                Color.parseColor("#C4B5FD"),
                Color.parseColor("#FBCFE8"),
                Color.parseColor("#A5B4FC")
            ),
            positions = floatArrayOf(0f, 0.15f, 0.30f, 0.45f, 0.60f, 0.75f, 0.88f, 1f),
            brushedAlpha = 12,
            specularColor = Color.WHITE,
            foilRippleStrength = 0.28f,
            softboxAlpha = 110
        ),
        MaterialPreset(
            id = "mat_carbon",
            name = "Carbon",
            colors = intArrayOf(
                Color.parseColor("#111316"),
                Color.parseColor("#282D34"),
                Color.parseColor("#4B535E"),
                Color.parseColor("#181C21"),
                Color.parseColor("#39404A"),
                Color.parseColor("#101215")
            ),
            positions = floatArrayOf(0f, 0.22f, 0.44f, 0.64f, 0.84f, 1f),
            brushedAlpha = 38,
            specularColor = Color.parseColor("#CFD6DF"),
            foilRippleStrength = 0.10f,
            softboxAlpha = 68
        )
    )

    private fun materialsDir(context: Context): File = File(context.filesDir, "materials").apply { mkdirs() }
    private fun customDir(context: Context): File = File(materialsDir(context), "custom").apply { mkdirs() }

    fun getOrCreatePresetFile(context: Context, preset: MaterialPreset, size: Int = 512): String {
        if (preset.isCustom && !preset.customFilePath.isNullOrBlank()) {
            val f = File(preset.customFilePath)
            if (f.exists()) return f.absolutePath
        }
        val dir = materialsDir(context)
        // Remove obsolete v1/v2 caches so user immediately sees bundled studio-lit textures
        for (oldName in listOf("${preset.id}.png", "${preset.id}_v2.png", "${preset.id}_v3.png")) {
            val oldFile = File(dir, oldName)
            if (oldFile.exists()) runCatching { oldFile.delete() }
        }

        val outFile = File(dir, "${preset.id}_$CACHE_VERSION.png")
        if (outFile.exists() && outFile.length() > 1024L) {
            return outFile.absolutePath
        }

        // Preferred: copy real bundled 512x512 seamless PNG from assets/materials/
        val copiedFromAsset = runCatching {
            context.assets.open("materials/${preset.id}.png").use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            }
            outFile.exists() && outFile.length() > 1024L
        }.getOrDefault(false)

        if (copiedFromAsset) {
            return outFile.absolutePath
        }

        // Safe fallback if asset missing
        val bmp = renderMaterialBitmap(preset, size)
        try {
            FileOutputStream(outFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
        return outFile.absolutePath
    }

    private fun computeInSampleSize(reqW: Int, reqH: Int, outW: Int, outH: Int): Int {
        var sample = 1
        if (outH > reqH || outW > reqW) {
            val halfH = outH / 2
            val halfW = outW / 2
            while ((halfH / sample) >= reqH && (halfW / sample) >= reqW) {
                sample *= 2
            }
        }
        return sample.coerceAtLeast(1)
    }

    fun clearThumbnailCache() {
        thumbCache.evictAll()
    }

    fun loadPresetThumbnail(context: Context, preset: MaterialPreset, targetSize: Int = 112): Bitmap? {
        val cacheKey = "${preset.id}_${CACHE_VERSION}_${preset.customFilePath.orEmpty()}"
        thumbCache.get(cacheKey)?.let { cached ->
            if (!cached.isRecycled) return cached
            thumbCache.remove(cacheKey)
        }
        val bmp = if (preset.isCustom && !preset.customFilePath.isNullOrBlank()) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(preset.customFilePath, bounds)
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = computeInSampleSize(targetSize, targetSize, bounds.outWidth, bounds.outHeight)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeFile(preset.customFilePath, opts)
            }.getOrNull()
        } else {
            runCatching {
                context.assets.open("materials/${preset.id}.png").use { input ->
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = 4
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    BitmapFactory.decodeStream(input, null, opts)
                }
            }.getOrNull() ?: runCatching { renderMaterialBitmap(preset, targetSize) }.getOrNull()
        }
        if (bmp != null && !bmp.isRecycled) {
            thumbCache.put(cacheKey, bmp)
        }
        return bmp
    }

    fun loadCustomPresets(context: Context): List<MaterialPreset> {
        val dir = customDir(context)
        val files = dir.listFiles { f -> f.isFile && f.extension.equals("png", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?: return emptyList()
        return files.mapIndexed { idx, f ->
            MaterialPreset(
                id = "custom_${f.nameWithoutExtension}",
                name = "Custom ${idx + 1}",
                colors = intArrayOf(Color.DKGRAY, Color.LTGRAY),
                positions = floatArrayOf(0f, 1f),
                isCustom = true,
                customFilePath = f.absolutePath
            )
        }
    }

    fun saveCustomMaterialFromFile(context: Context, sourcePath: String): MaterialPreset? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(sourcePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val outSize = 512
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(outSize, outSize, bounds.outWidth, bounds.outHeight)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val src = BitmapFactory.decodeFile(sourcePath, decodeOpts) ?: return null
            val bmp = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            // Center-crop to 1:1 square so custom material never distorts aspect ratio
            val side = min(src.width, src.height)
            val sx = (src.width - side) / 2
            val sy = (src.height - side) / 2
            val srcRect = Rect(sx, sy, sx + side, sy + side)
            val dstRect = Rect(0, 0, outSize, outSize)
            canvas.drawBitmap(src, srcRect, dstRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            if (!src.isRecycled) src.recycle()

            val stamp = System.currentTimeMillis()
            val outFile = File(customDir(context), "mat_$stamp.png")
            FileOutputStream(outFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            if (!bmp.isRecycled) bmp.recycle()
            MaterialPreset(
                id = "custom_mat_$stamp",
                name = "Custom",
                colors = intArrayOf(Color.DKGRAY, Color.LTGRAY),
                positions = floatArrayOf(0f, 1f),
                isCustom = true,
                customFilePath = outFile.absolutePath
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun deleteCustomPreset(preset: MaterialPreset): Boolean {
        val path = preset.customFilePath ?: return false
        val cacheKey = "${preset.id}_${CACHE_VERSION}_$path"
        thumbCache.remove(cacheKey)
        return try {
            File(path).delete()
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Renders a studio-lit, seamless-friendly metallic texture.
     * Periodic sine/cosine foil undulations keep edges visually cohesive when tiled at scale < 100%.
     */
    fun renderMaterialBitmap(preset: MaterialPreset, size: Int, angleDeg: Float = 36f): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val s = size.toFloat()

        // 1. Multi-band diagonal metallic reflection base (seamless MIRROR wrap)
        val rad = Math.toRadians(angleDeg.toDouble())
        val dx = (cos(rad) * s * 0.56f).toFloat()
        val dy = (sin(rad) * s * 0.56f).toFloat()
        val cx = s * 0.5f
        val cy = s * 0.5f
        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                cx - dx, cy - dy, cx + dx, cy + dy,
                preset.colors, preset.positions,
                Shader.TileMode.MIRROR
            )
        }
        canvas.drawRect(0f, 0f, s, s, basePaint)

        // 2. Foil micro-undulations (periodic so tiled edges match smoothly!)
        if (preset.foilRippleStrength > 0f && size >= 128) {
            val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val bands = 64
            val step = s / bands
            val phaseSeed = (preset.id.hashCode() and 0xFF) / 255.0 * PI * 2.0
            for (i in 0 until bands) {
                val t = i.toFloat() / bands
                val wave = 0.5 + 0.5 * sin(t * PI * 4.0 + phaseSeed)
                val peak = wave.pow(2.4).toFloat()
                val alpha = (peak * 68f * preset.foilRippleStrength).toInt().coerceIn(0, 80)
                if (alpha > 1) {
                    ripplePaint.color = Color.argb(
                        alpha,
                        Color.red(preset.specularColor),
                        Color.green(preset.specularColor),
                        Color.blue(preset.specularColor)
                    )
                    val y0 = i * step
                    canvas.drawRect(0f, y0, s, y0 + step + 0.5f, ripplePaint)
                }
            }
        }

        // 3. Dual softbox studio specular highlights for realistic metallic depth
        val sr = Color.red(preset.specularColor)
        val sg = Color.green(preset.specularColor)
        val sb = Color.blue(preset.specularColor)

        val specPrimary = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                s * 0.30f, s * 0.24f, s * 0.58f,
                intArrayOf(
                    Color.argb(preset.softboxAlpha, sr, sg, sb),
                    Color.argb((preset.softboxAlpha * 0.35f).toInt(), sr, sg, sb),
                    Color.argb(0, sr, sg, sb)
                ),
                floatArrayOf(0f, 0.42f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, s, s, specPrimary)

        val specSecondary = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                s * 0.78f, s * 0.72f, s * 0.48f,
                intArrayOf(
                    Color.argb((preset.softboxAlpha * 0.65f).toInt(), sr, sg, sb),
                    Color.argb(0, sr, sg, sb)
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, s, s, specSecondary)

        // 4. Anisotropic brushed metal grain / carbon twill weave
        if (preset.id == "mat_carbon") {
            val weavePaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val step = (size / 26).coerceAtLeast(6)
            var row = 0
            var y = 0
            while (y < size) {
                var x = if (row % 2 == 0) 0 else step / 2
                while (x < size) {
                    weavePaint.color = Color.argb(56, 255, 255, 255)
                    canvas.drawRect(x.toFloat(), y.toFloat(), x + step * 0.46f, y + step * 0.46f, weavePaint)
                    weavePaint.color = Color.argb(72, 0, 0, 0)
                    canvas.drawRect(x + step * 0.48f, y.toFloat(), x + step * 0.94f, y + step * 0.46f, weavePaint)
                    x += step
                }
                row++
                y += step / 2
            }
        } else if (preset.brushedAlpha > 0) {
            val rnd = Random(preset.id.hashCode())
            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = (size / 420f).coerceAtLeast(0.8f) }
            val lines = (size * 0.9f).toInt().coerceAtLeast(80)
            for (i in 0 until lines) {
                val yPos = rnd.nextFloat() * s
                val bright = rnd.nextBoolean()
                val alpha = rnd.nextInt((preset.brushedAlpha / 3).coerceAtLeast(4), preset.brushedAlpha + 1)
                linePaint.color = if (bright) {
                    Color.argb(alpha, sr, sg, sb)
                } else {
                    Color.argb((alpha * 0.85f).toInt(), 20, 12, 0)
                }
                val tilt = (rnd.nextFloat() - 0.5f) * (s * 0.006f)
                canvas.drawLine(0f, yPos, s, yPos + tilt, linePaint)
            }
        }

        // 5. Crisp diagonal foil specular ribbon
        val streakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, s * 0.06f, s, s * 0.94f,
                intArrayOf(
                    Color.argb(0, sr, sg, sb),
                    Color.argb((preset.softboxAlpha * 0.72f).toInt(), sr, sg, sb),
                    Color.argb(0, sr, sg, sb)
                ),
                floatArrayOf(0.41f, 0.495f, 0.58f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, s, s, streakPaint)

        // 6. Subtle warm metallic micro-glint across the opposite diagonal
        val counterStreak = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                s * 0.1f, s * 0.9f, s * 0.9f, s * 0.1f,
                intArrayOf(
                    Color.argb(0, sr, sg, sb),
                    Color.argb((preset.softboxAlpha * 0.32f).toInt(), sr, sg, sb),
                    Color.argb(0, sr, sg, sb)
                ),
                floatArrayOf(0.32f, 0.50f, 0.68f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, s, s, counterStreak)

        return bmp
    }

    fun primarySwatchColor(preset: MaterialPreset): Int {
        return when (preset.id) {
            "mat_gold" -> Color.parseColor("#E5B63B")
            "mat_rose_gold" -> Color.parseColor("#D68E87")
            "mat_silver" -> Color.parseColor("#C8CFD6")
            else -> preset.colors.getOrNull(preset.colors.size / 2) ?: preset.colors.firstOrNull() ?: Color.GRAY
        }
    }

    fun findPresetByFilePath(path: String?): MaterialPreset? {
        if (path.isNullOrBlank()) return null
        val name = File(path).name
        return builtInPresets.firstOrNull { name.startsWith(it.id) }
    }
}
