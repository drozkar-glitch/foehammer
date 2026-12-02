package cz.mares.foehammer

import kotlin.math.abs

data class FoeWorldProfile(
    val code: String,
    val name: String,
    val enabled: Boolean = true,
    val myCopperBonusMult: Double = 1.9,
    val myGoldBonusMult: Double = 1.2,
    val foreignCopperMult: Double = 1.9,
    val foreignGoldMult: Double = 1.43,
    val ownerCopperMults: List<Double> = listOf(1.9, 1.9, 1.9, 1.9, 1.9),
    val ownerGoldMults: List<Double> = listOf(1.73, 1.69, 1.3, 1.2, 1.2, 1.2, 1.2),
    val threadPrefix: String = ""
) {
    fun ownerMultForPlace(tier: PrestigeTier, place: Int): Double {
        val list = if (tier == PrestigeTier.GOLD) ownerGoldMults else ownerCopperMults
        return list.getOrElse(place - 1) { list.lastOrNull() ?: 1.9 }
    }

    fun ownerMultMap(tier: PrestigeTier): kotlin.collections.Map<Int, Double> {
        val count = if (tier == PrestigeTier.GOLD) 7 else 5
        return (1..count).associateWith { place -> ownerMultForPlace(tier, place) }
    }

    fun withOwnerPlaceMults(
        tier: PrestigeTier,
        places: Set<Int>,
        mult: Double
    ): FoeWorldProfile {
        return if (tier == PrestigeTier.GOLD) {
            val next = (1..7).map { p -> if (p in places) mult else ownerMultForPlace(PrestigeTier.GOLD, p) }
            copy(ownerGoldMults = next)
        } else {
            val next = (1..5).map { p -> if (p in places) mult else ownerMultForPlace(PrestigeTier.COPPER, p) }
            copy(ownerCopperMults = next)
        }
    }
}

object HammerWorlds {
    // Přesné pořadí serverů: H (primární), B, A, C, D, E, F, G
    val orderedSpecs: List<Pair<String, String>> = listOf(
        "H" to "Houndsmoor",
        "B" to "Brisgard",
        "A" to "Arvahall",
        "C" to "Cirgard",
        "D" to "Dinegu",
        "E" to "East-Nagach",
        "F" to "Fel Dranghyr",
        "G" to "Greifental"
    )

    fun defaultWorlds(): List<FoeWorldProfile> =
        orderedSpecs.map { (code, name) -> FoeWorldProfile(code = code, name = name) }
}

data class HammerSettings(
    val activeWorldCode: String = "H",
    val worlds: List<FoeWorldProfile> = HammerWorlds.defaultWorlds(),
    val copperPresets: List<Double> = listOf(1.9, 1.92, 1.85, 1.5, 1.2, 1.0),
    val goldPresets: List<Double> = listOf(1.73, 1.69, 1.5, 1.43, 1.3, 1.2, 1.0),
    val roundUpDeposits: Boolean = true,
    val autoScanEnabled: Boolean = true,
    val overlayBubbleEnabled: Boolean = true
) {
    fun activeWorld(): FoeWorldProfile =
        worlds.firstOrNull { it.code == activeWorldCode }
            ?: worlds.firstOrNull()
            ?: FoeWorldProfile("H", "Houndsmoor")

    fun enabledWorlds(): List<FoeWorldProfile> {
        val list = worlds.filter { it.enabled }
        return list.ifEmpty { listOf(activeWorld()) }
    }

    fun updateActiveWorld(transform: (FoeWorldProfile) -> FoeWorldProfile): HammerSettings =
        updateWorld(activeWorld().code, transform)

    fun updateWorld(code: String, transform: (FoeWorldProfile) -> FoeWorldProfile): HammerSettings {
        val nextWorlds = worlds.map { w -> if (w.code == code) transform(w) else w }
        val validActive = if (nextWorlds.any { it.code == activeWorldCode && it.enabled }) {
            activeWorldCode
        } else {
            nextWorlds.firstOrNull { it.enabled }?.code ?: activeWorldCode
        }
        return copy(activeWorldCode = validActive, worlds = nextWorlds)
    }

    fun copyProfileValues(fromCode: String, toCode: String): HammerSettings {
        val src = worlds.firstOrNull { it.code == fromCode } ?: return this
        return updateWorld(toCode) { dst ->
            dst.copy(
                myCopperBonusMult = src.myCopperBonusMult,
                myGoldBonusMult = src.myGoldBonusMult,
                foreignCopperMult = src.foreignCopperMult,
                foreignGoldMult = src.foreignGoldMult,
                ownerCopperMults = src.ownerCopperMults,
                ownerGoldMults = src.ownerGoldMults,
                threadPrefix = src.threadPrefix
            )
        }
    }

    fun withAddedPreset(tier: PrestigeTier, mult: Double): HammerSettings {
        return if (tier == PrestigeTier.GOLD) {
            if (goldPresets.any { abs(it - mult) < 0.0005 }) this
            else copy(goldPresets = goldPresets + mult)
        } else {
            if (copperPresets.any { abs(it - mult) < 0.0005 }) this
            else copy(copperPresets = copperPresets + mult)
        }
    }
}

object HammerSettingsCodec {
    private fun escapeText(s: String): String =
        s.replace("%", "%25").replace("|", "%7C").replace("\n", " ")

    private fun unescapeText(s: String): String =
        s.replace("%7C", "|").replace("%25", "%")

    fun encode(s: HammerSettings): String {
        val lines = mutableListOf<String>()
        lines.add(
            listOf(
                "CFG",
                s.activeWorldCode,
                s.roundUpDeposits.toString(),
                s.autoScanEnabled.toString(),
                s.overlayBubbleEnabled.toString(),
                s.copperPresets.joinToString(","),
                s.goldPresets.joinToString(",")
            ).joinToString("|")
        )
        for (w in s.worlds) {
            lines.add(
                listOf(
                    "W",
                    w.code,
                    w.enabled.toString(),
                    w.myCopperBonusMult.toString(),
                    w.myGoldBonusMult.toString(),
                    w.foreignCopperMult.toString(),
                    w.foreignGoldMult.toString(),
                    w.ownerCopperMults.joinToString(","),
                    w.ownerGoldMults.joinToString(","),
                    escapeText(w.threadPrefix)
                ).joinToString("|")
            )
        }
        return lines.joinToString("\n")
    }

    fun decode(raw: String?): HammerSettings {
        if (raw.isNullOrBlank()) return HammerSettings()
        var base = HammerSettings()
        val parsedWorlds = mutableMapOf<String, FoeWorldProfile>()

        for (line in raw.lines()) {
            val parts = line.split('|')
            if (parts.isEmpty()) continue
            when (parts[0]) {
                "CFG" -> if (parts.size >= 7) {
                    base = base.copy(
                        activeWorldCode = parts[1].ifBlank { "H" },
                        roundUpDeposits = parts[2].toBooleanStrictOrNull() ?: true,
                        autoScanEnabled = parts[3].toBooleanStrictOrNull() ?: true,
                        overlayBubbleEnabled = parts[4].toBooleanStrictOrNull() ?: true,
                        copperPresets = parseMultList(parts[5], base.copperPresets),
                        goldPresets = parseMultList(parts[6], base.goldPresets)
                    )
                }
                "W" -> if (parts.size >= 10) {
                    val code = parts[1]
                    val specName = HammerWorlds.orderedSpecs.firstOrNull { it.first == code }?.second ?: code
                    val def = FoeWorldProfile(code = code, name = specName)
                    val cList = parseFixedMultList(parts[7], 5, def.ownerCopperMults)
                    val gList = parseFixedMultList(parts[8], 7, def.ownerGoldMults)
                    parsedWorlds[code] = FoeWorldProfile(
                        code = code,
                        name = specName,
                        enabled = parts[2].toBooleanStrictOrNull() ?: true,
                        myCopperBonusMult = parts[3].toDoubleOrNull()?.takeIf { it in 0.05..5.0 } ?: 1.9,
                        myGoldBonusMult = parts[4].toDoubleOrNull()?.takeIf { it in 0.05..5.0 } ?: 1.2,
                        foreignCopperMult = parts[5].toDoubleOrNull()?.takeIf { it in 0.05..5.0 } ?: 1.9,
                        foreignGoldMult = parts[6].toDoubleOrNull()?.takeIf { it in 0.05..5.0 } ?: 1.43,
                        ownerCopperMults = cList,
                        ownerGoldMults = gList,
                        threadPrefix = unescapeText(parts[9])
                    )
                }
            }
        }

        val ordered = HammerWorlds.orderedSpecs.map { (code, name) ->
            parsedWorlds[code] ?: FoeWorldProfile(code = code, name = name)
        }
        return base.copy(worlds = ordered)
    }

    private fun parseMultList(raw: String, fallback: List<Double>): List<Double> {
        val list = raw.split(',').mapNotNull { it.toDoubleOrNull() }.filter { it in 0.05..5.0 }
        return list.ifEmpty { fallback }
    }

    private fun parseFixedMultList(raw: String, size: Int, fallback: List<Double>): List<Double> {
        val parsed = raw.split(',').mapNotNull { it.toDoubleOrNull() }.filter { it in 0.05..5.0 }
        if (parsed.isEmpty()) return fallback
        return (0 until size).map { idx -> parsed.getOrElse(idx) { parsed.last() } }
    }
}

data class OverlayStatus(
    val isAndroid: Boolean,
    val canDrawOverlays: Boolean,
    val isAccessibilityEnabled: Boolean
)

interface PlatformHammerBridge {
    fun getOverlayStatus(): OverlayStatus
    fun openOverlayPermissionSettings()
    fun openAccessibilitySettings()
    fun showOverlayPreview()
    fun triggerOverlayRefresh()
    fun loadSettings(): HammerSettings
    fun saveSettings(settings: HammerSettings)
    fun loadLearnedLevelCost(buildingId: String, level: Int): Int?
    fun saveLearnedLevelCost(buildingId: String, level: Int, totalFp: Int)
    fun copyToClipboard(label: String, text: String)
}

expect fun getPlatformHammerBridge(): PlatformHammerBridge
