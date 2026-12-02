package cz.mares.foehammer

import android.graphics.Bitmap
import android.graphics.Color
import com.google.android.gms.common.api.OptionalModuleApi
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.mlkit.common.MlKit
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class DetectedGbScreen(
    val rawTitle: String,
    val building: FoeBuilding,
    val forcedTier: PrestigeTier?,
    val targetLevel: Int,
    val currentTotalFp: Int,
    val totalLevelFp: Int,
    val ownerFpVisible: Int?,
    val visibleInvestorsFp: List<Int>
)

object ScreenOcrParser {

    @Volatile
    private var mlKitInitialized = false

    @Volatile
    private var moduleInstallRequested = false

    @Volatile
    private var cachedRecognizer: TextRecognizer? = null

    private val progressRegex = Regex("(\\d[\\d\\s.]*)\\s*/\\s*(\\d[\\d\\s.]*)")
    private val levelRegex = Regex("(?:[uúůüv]?rove[nň]|level|lvl)\\s*(\\d+)", RegexOption.IGNORE_CASE)
    private val contribFpRegex = Regex("(\\d[\\d\\s.]*)\\s*(?:bod|fp|forge)", RegexOption.IGNORE_CASE)

    private fun getOrInitRecognizer(): TextRecognizer? {
        val ctx = AndroidBridgeHolder.appContext ?: return null
        if (!mlKitInitialized) {
            synchronized(this) {
                if (!mlKitInitialized) {
                    try {
                        MlKit.initialize(ctx)
                    } catch (_: Throwable) {
                        // Již inicializováno
                    }
                    mlKitInitialized = true
                }
            }
        }
        return try {
            val client = cachedRecognizer ?: TextRecognition
                .getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                .also { cachedRecognizer = it }

            if (!moduleInstallRequested) {
                moduleInstallRequested = true
                (client as? OptionalModuleApi)?.let { api ->
                    val request = ModuleInstallRequest.newBuilder().addApi(api).build()
                    ModuleInstall.getClient(ctx).installModules(request)
                }
            }
            client
        } catch (_: Throwable) {
            null
        }
    }

    fun isLikelyGbWindowOpen(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 200 || h < 200) return false
        val mW = min(w.toFloat(), 1.531f * h.toFloat())
        val mLeft = (w.toFloat() - mW) / 2f

        val leftHeader = samplePixel(bitmap, (mLeft + 0.21f * mW).toInt(), (0.062f * h).toInt())
        val rightHeader = samplePixel(bitmap, (mLeft + 0.72f * mW).toInt(), (0.062f * h).toInt())
        val leftParch = samplePixel(bitmap, (mLeft + 0.08f * mW).toInt(), (0.45f * h).toInt())
        val rightParch = samplePixel(bitmap, (mLeft + 0.92f * mW).toInt(), (0.45f * h).toInt())

        val headerOk = isMaroonHeaderColor(leftHeader) || isMaroonHeaderColor(rightHeader)
        val parchmentOk = isWarmParchmentColor(leftParch) || isWarmParchmentColor(rightParch)
        return headerOk && parchmentOk
    }

    suspend fun parseScreenshot(
        bitmap: Bitmap,
        forceScan: Boolean,
        fallbackBuilding: FoeBuilding
    ): DetectedGbScreen? {
        if (!forceScan && !isLikelyGbWindowOpen(bitmap)) return null

        val visionText = recognizeTextSuspend(bitmap) ?: return null
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val mW = min(w, 1.531f * h)
        val mLeft = (w - mW) / 2f

        val titleParts = mutableListOf<Pair<Float, String>>()
        var foundCurrentFp: Int? = null
        var foundTotalFp: Int? = null
        val detectedLevels = mutableListOf<Pair<Float, Int>>()
        val rankDigitYs = mutableListOf<Float>()
        val contributorCandidates = mutableListOf<Pair<Int, Int>>()

        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val box = line.boundingBox ?: continue
                val text = line.text.trim()
                if (text.isBlank()) continue

                val cyNorm = box.exactCenterY() / h
                val uNorm = (box.exactCenterX() - mLeft) / mW
                if (uNorm < 0.03f || uNorm > 0.97f) continue

                if (cyNorm in 0.02f..0.135f && uNorm in 0.14f..0.82f) {
                    if (text.length >= 2 && text != "?" && !text.equals("X", ignoreCase = true)) {
                        titleParts.add(box.exactCenterX() to text)
                    }
                }

                if (cyNorm in 0.22f..0.42f && text.contains('/')) {
                    val normalizedDigits = text.replace('O', '0').replace('o', '0')
                    val m = progressRegex.find(normalizedDigits)
                    if (m != null) {
                        val cur = parseDigits(m.groupValues[1])
                        val tot = parseDigits(m.groupValues[2])
                        if (tot != null && tot > 0 && cur != null && cur in 0..tot) {
                            foundCurrentFp = cur
                            foundTotalFp = tot
                        }
                    }
                }

                if (cyNorm in 0.28f..0.45f) {
                    for (lm in levelRegex.findAll(text)) {
                        val lvl = lm.groupValues[1].toIntOrNull()
                        if (lvl != null && lvl in 0..2000) {
                            detectedLevels.add(uNorm to lvl)
                        }
                    }
                }

                if (cyNorm in 0.54f..0.98f) {
                    val pureRank = text.toIntOrNull()
                    if (pureRank != null && pureRank in 1..99 && uNorm in 0.11f..0.19f) {
                        rankDigitYs.add(cyNorm)
                    }
                    if (!text.contains("Dostupn", ignoreCase = true) && !text.contains("Pou", ignoreCase = true)) {
                        val cm = contribFpRegex.find(text)
                        if (cm != null) {
                            val fp = parseDigits(cm.groupValues[1])
                            if (fp != null && fp > 0) {
                                contributorCandidates.add(box.centerY() to fp)
                            }
                        }
                    }
                }
            }
        }

        val totalFp = foundTotalFp ?: return null
        val currentFp = foundCurrentFp ?: 0

        val rawTitle = titleParts.sortedBy { it.first }.joinToString(" ") { it.second }.trim()
        val (matchedBuilding, titleTier) = FoeBuildingsCatalog.matchFromScreenTitle(rawTitle)
        val resolvedBuilding = matchedBuilding ?: fallbackBuilding

        val targetLevel = when {
            detectedLevels.size >= 2 -> detectedLevels.maxOf { it.second }
            detectedLevels.size == 1 -> {
                val (uPos, lvl) = detectedLevels.first()
                if (uPos < 0.48f) lvl + 1 else max(1, lvl)
            }
            else -> if (titleTier == PrestigeTier.GOLD) 101 else 10
        }

        var ownerFp: Int? = null
        val investors = mutableListOf<Int>()

        for ((rowCenterY, fpVal) in contributorCandidates.sortedBy { it.first }) {
            val rowCyNorm = rowCenterY.toFloat() / h
            val hasOcrRank = rankDigitYs.any { abs(it - rowCyNorm) < 0.038f }
            val hasPixelRank = hasBrightRankDigitInBox(bitmap, mLeft, mW, rowCenterY, h)
            if (hasOcrRank || hasPixelRank) {
                investors.add(fpVal)
            } else if (ownerFp == null) {
                ownerFp = fpVal
            } else {
                investors.add(fpVal)
            }
        }

        return DetectedGbScreen(
            rawTitle = rawTitle.ifBlank { resolvedBuilding.nameCs },
            building = resolvedBuilding,
            forcedTier = titleTier,
            targetLevel = targetLevel,
            currentTotalFp = currentFp,
            totalLevelFp = totalFp,
            ownerFpVisible = ownerFp,
            visibleInvestorsFp = investors
        )
    }

    private fun hasBrightRankDigitInBox(
        bitmap: Bitmap,
        mLeft: Float,
        mW: Float,
        rowCenterY: Int,
        screenH: Float
    ): Boolean {
        val xStart = (mLeft + 0.134f * mW).toInt().coerceIn(0, bitmap.width - 1)
        val xEnd = (mLeft + 0.168f * mW).toInt().coerceIn(xStart, bitmap.width - 1)
        val halfH = (0.020f * screenH).toInt().coerceAtLeast(4)
        val yStart = (rowCenterY - halfH).coerceIn(0, bitmap.height - 1)
        val yEnd = (rowCenterY + halfH).coerceIn(yStart, bitmap.height - 1)

        var brightCount = 0
        var minR = 255
        var maxR = 0
        var y = yStart
        while (y <= yEnd) {
            var x = xStart
            while (x <= xEnd) {
                val c = bitmap.getPixel(x, y)
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                if (r < minR) minR = r
                if (r > maxR) maxR = r
                if (r > 168 && g > 142 && b > 105) brightCount++
                x += 2
            }
            y += 2
        }
        return brightCount >= 2 && (maxR - minR) > 55
    }

    private fun parseDigits(raw: String): Int? =
        raw.replace(" ", "").replace("\u00A0", "").replace(".", "").toIntOrNull()

    private fun samplePixel(bmp: Bitmap, x: Int, y: Int): Int =
        bmp.getPixel(x.coerceIn(0, bmp.width - 1), y.coerceIn(0, bmp.height - 1))

    private fun isMaroonHeaderColor(color: Int): Boolean {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        return r in 40..185 && g in 4..80 && b in 4..70 && r > g + 22 && r > b + 24
    }

    private fun isWarmParchmentColor(color: Int): Boolean {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        return r > 150 && g > 125 && b in 80..205 && r > b + 18
    }

    private suspend fun recognizeTextSuspend(bitmap: Bitmap): Text? {
        val client = getOrInitRecognizer() ?: return null
        return suspendCancellableCoroutine { cont ->
            try {
                val image = InputImage.fromBitmap(bitmap, 0)
                client.process(image)
                    .addOnSuccessListener { result ->
                        if (cont.isActive) cont.resume(result)
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(null)
                    }
            } catch (_: Throwable) {
                if (cont.isActive) cont.resume(null)
            }
        }
    }
}
