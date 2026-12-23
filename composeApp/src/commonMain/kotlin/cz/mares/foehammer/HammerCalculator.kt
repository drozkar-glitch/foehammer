package cz.mares.foehammer

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

data class PositionCalcRow(
    val place: Int,
    val baseReward: Int,
    val chosenMultiplier: Double,
    val chosenDeposit: Int,
    val myRealReturn: Int,
    val profitAtChosen: Int,
    val isChosenOverpaid: Boolean,
    val isChosenExceedsRemaining: Boolean,
    val isChosenLockedNow: Boolean,
    val missingForChosenLock: Int,
    val minSnipeDeposit: Int?,
    val snipeEffectiveMult: Double?,
    val profitAtSnipe: Int?,
    val validSnipeDeposit: Int?,
    val validSnipeProfit: Int?,
    val validSnipeMult: Double?,
    val isSlotAlreadyTaken: Boolean,
    val takenByInvestorFp: Int?,
    val canPrimeNow: Boolean,
    val waitAfterPlace: Int?,
    val ownerTotalNeeded: Int,
    val ownerAddNow: Int,
    val ownerStepAfterPrev: Int,
    val existingHolderFp: Int?
)

data class BuildingCalculationResult(
    val building: FoeBuilding,
    val targetLevel: Int,
    val tier: PrestigeTier,
    val totalLevelFp: Int,
    val currentTotalFp: Int,
    val ownerCurrentFp: Int,
    val remainingFp: Int,
    val placesCount: Int,
    val positions: List<PositionCalcRow>
)

object HammerCalculator {

    private val copperNumerators = intArrayOf(120, 60, 20, 5, 1)
    private const val copperDenominator = 206.0

    private val goldNumerators = intArrayOf(5040, 2520, 840, 210, 42, 7, 1)
    private const val goldDenominator = 8660.0

    fun resolveTier(
        building: FoeBuilding,
        targetLevel: Int,
        forcedTier: PrestigeTier? = null
    ): PrestigeTier {
        if (forcedTier != null) {
            return if (forcedTier == PrestigeTier.GOLD && !building.hasGoldTier) {
                PrestigeTier.COPPER
            } else {
                forcedTier
            }
        }
        return if (building.hasGoldTier && targetLevel >= 101) {
            PrestigeTier.GOLD
        } else {
            PrestigeTier.COPPER
        }
    }

    fun poolShareForLevel(targetLevel: Int): Double = when {
        targetLevel <= 9 -> 0.25
        targetLevel <= 39 -> 0.30
        targetLevel <= 69 -> 0.40
        targetLevel <= 100 -> 0.25
        targetLevel <= 200 -> 0.15
        targetLevel <= 300 -> 0.10
        targetLevel <= 400 -> 0.07
        else -> 0.05
    }

    fun computeBaseRewards(
        totalLevelFp: Int,
        targetLevel: Int,
        tier: PrestigeTier,
        customBaseOverrides: kotlin.collections.Map<Int, Int> = emptyMap()
    ): List<Int> {
        val count = if (tier == PrestigeTier.GOLD) 7 else 5
        if (totalLevelFp <= 0) {
            return List(count) { idx -> customBaseOverrides[idx + 1] ?: 0 }
        }
        val pool = totalLevelFp.toDouble() * poolShareForLevel(targetLevel)
        return if (tier == PrestigeTier.GOLD) {
            goldNumerators.mapIndexed { index, num ->
                customBaseOverrides[index + 1]
                    ?: floor(pool * num / goldDenominator + 0.5).toInt()
            }
        } else {
            copperNumerators.mapIndexed { index, num ->
                customBaseOverrides[index + 1]
                    ?: floor(pool * num / copperDenominator + 0.5).toInt()
            }
        }
    }

    fun calcDepositForMultiplier(
        baseReward: Int,
        multiplier: Double,
        roundUpDeposits: Boolean = true
    ): Int {
        if (baseReward <= 0 || multiplier <= 0.0) return 0
        val raw = baseReward.toDouble() * multiplier
        return if (roundUpDeposits) {
            ceil(raw - 1e-9).toInt().coerceAtLeast(1)
        } else {
            floor(raw + 0.5).toInt().coerceAtLeast(1)
        }
    }

    fun calcGameReturn(baseReward: Int, myRealMultiplier: Double): Int {
        if (baseReward <= 0) return 0
        val bonusFraction = (myRealMultiplier - 1.0).coerceAtLeast(0.0)
        val bonusFp = floor(baseReward.toDouble() * bonusFraction + 0.5).toInt()
        return baseReward + bonusFp
    }

    fun isDepositLockedForPlace(
        deposit: Int,
        place: Int,
        remainingFpBeforeDeposit: Int,
        sortedExternalInvestors: List<Int>
    ): Boolean {
        if (deposit <= 0 || deposit > remainingFpBeforeDeposit) return false
        val aheadCount = sortedExternalInvestors.count { it >= deposit }
        if (aheadCount >= place) return false

        val neededOvertakers = place - aheadCount
        val behindInvestors = sortedExternalInvestors.filter { it < deposit }
        var totalFpNeededToPushOut = 0L
        for (i in 0 until neededOvertakers) {
            val existingBehind = behindInvestors.getOrElse(i) { 0 }
            totalFpNeededToPushOut += (deposit.toLong() + 1L - existingBehind.toLong())
        }
        val remainingAfterMyDeposit = (remainingFpBeforeDeposit - deposit).toLong()
        return totalFpNeededToPushOut > remainingAfterMyDeposit
    }

    fun findMinSnipeDeposit(
        place: Int,
        remainingFp: Int,
        sortedExternalInvestors: List<Int>
    ): Int? {
        if (remainingFp <= 0) return null
        val currentAtPlace = sortedExternalInvestors.getOrElse(place - 1) { 0 }
        val minCandidate = max(1, currentAtPlace + 1)
        if (minCandidate > remainingFp) return null
        if (!isDepositLockedForPlace(remainingFp, place, remainingFp, sortedExternalInvestors)) {
            return null
        }

        var low = minCandidate
        var high = remainingFp
        var ans = remainingFp
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (isDepositLockedForPlace(mid, place, remainingFp, sortedExternalInvestors)) {
                ans = mid
                high = mid - 1
            } else {
                low = mid + 1
            }
        }
        return ans
    }

    private fun findMaxSafeRemainingForDeposit(
        deposit: Int,
        place: Int,
        sortedExternalInvestors: List<Int>
    ): Int {
        val aheadCount = sortedExternalInvestors.count { it >= deposit }
        if (aheadCount >= place) return 0
        val neededOvertakers = place - aheadCount
        val behindInvestors = sortedExternalInvestors.filter { it < deposit }
        var totalFpNeededToPushOut = 0L
        for (i in 0 until neededOvertakers) {
            val existingBehind = behindInvestors.getOrElse(i) { 0 }
            totalFpNeededToPushOut += (deposit.toLong() + 1L - existingBehind.toLong())
        }
        return (deposit.toLong() + totalFpNeededToPushOut - 1L)
            .coerceIn(0L, Int.MAX_VALUE.toLong())
            .toInt()
    }

    fun calculate(
        building: FoeBuilding,
        targetLevel: Int,
        totalLevelFp: Int,
        ownerCurrentFp: Int,
        externalInvestorsFp: List<Int>,
        forcedTier: PrestigeTier? = null,
        explicitCurrentTotalFp: Int? = null,
        globalMultiplier: Double,
        perPlaceMultipliers: kotlin.collections.Map<Int, Double> = emptyMap(),
        myRealMultiplier: Double,
        roundUpDeposits: Boolean = true,
        customBaseOverrides: kotlin.collections.Map<Int, Int> = emptyMap()
    ): BuildingCalculationResult {
        val tier = resolveTier(building, targetLevel, forcedTier)
        val placesCount = if (tier == PrestigeTier.GOLD) 7 else 5
        val sortedInvestors = externalInvestorsFp.filter { it > 0 }.sortedDescending()
        val investorsSum = sortedInvestors.sumOf { it.toLong() }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val safeOwnerFp = ownerCurrentFp.coerceAtLeast(0)
        val computedTotal = (safeOwnerFp.toLong() + investorsSum.toLong())
            .coerceAtMost(totalLevelFp.coerceAtLeast(0).toLong())
            .toInt()
        val currentTotalFp = explicitCurrentTotalFp
            ?.coerceIn(0, totalLevelFp.coerceAtLeast(0))
            ?: computedTotal
        val remainingFp = (totalLevelFp - currentTotalFp).coerceAtLeast(0)
        val effectiveOwnerAlreadyIn = max(safeOwnerFp, (currentTotalFp - investorsSum).coerceAtLeast(0))

        val baseRewards = computeBaseRewards(totalLevelFp, targetLevel, tier, customBaseOverrides)

        val simUnassigned = sortedInvestors.toMutableList()
        var simPlacedInvestorsSum = 0L
        var prevOwnerTotalNeeded = 0
        var firstOpenOwnerNeeded: Int? = null

        val rows = (1..placesCount).map { place ->
            val base = baseRewards[place - 1]
            val mult = perPlaceMultipliers[place] ?: globalMultiplier
            val chosenDeposit = if (totalLevelFp > 0) {
                calcDepositForMultiplier(base, mult, roundUpDeposits)
            } else {
                0
            }
            val realReturn = calcGameReturn(base, myRealMultiplier)
            val profitChosen = realReturn - chosenDeposit
            val holderAtPlace = sortedInvestors.getOrNull(place - 1)
            val overpaid = holderAtPlace != null && chosenDeposit > 0 && holderAtPlace >= chosenDeposit
            val exceedsRemaining = chosenDeposit > remainingFp

            val lockedNow = !overpaid && !exceedsRemaining && chosenDeposit > 0 &&
                isDepositLockedForPlace(chosenDeposit, place, remainingFp, sortedInvestors)

            val missingLock = if (totalLevelFp <= 0 || chosenDeposit <= 0 || lockedNow || overpaid) {
                0
            } else {
                val neededRem = findMaxSafeRemainingForDeposit(chosenDeposit, place, sortedInvestors)
                (remainingFp - neededRem).coerceAtLeast(1)
            }

            val snipeDeposit = findMinSnipeDeposit(place, remainingFp, sortedInvestors)
            val snipeMult = if (snipeDeposit != null && base > 0) {
                snipeDeposit.toDouble() / base.toDouble()
            } else {
                null
            }
            val snipeProfit = snipeDeposit?.let { realReturn - it }

            // Jistý podhoz mimo cech: 100% neohrozitelný A ZÁROVEŇ striktně nižší než můj bonus (a bez prodělku)
            val validSnipe = snipeDeposit?.takeIf {
                chosenDeposit > 0 && it < chosenDeposit && it <= realReturn
            }
            val validProfit = validSnipe?.let { realReturn - it }
            val validMult = if (validSnipe != null && base > 0) {
                validSnipe.toDouble() / base.toDouble()
            } else {
                null
            }

            val topUnassigned = simUnassigned.firstOrNull()
            val slotTaken = chosenDeposit > 0 && topUnassigned != null && topUnassigned >= chosenDeposit
            val takenFp: Int?
            val reqOwnerTotal: Int
            val stepAfterPrev: Int

            if (slotTaken) {
                takenFp = simUnassigned.removeAt(0)
                reqOwnerTotal = prevOwnerTotalNeeded
                stepAfterPrev = 0
                simPlacedInvestorsSum += takenFp.toLong()
            } else {
                takenFp = null
                val otherTrailingSum = simUnassigned.drop(1).sumOf { it.toLong() }
                reqOwnerTotal = if (totalLevelFp <= 0 || chosenDeposit <= 0) {
                    prevOwnerTotalNeeded
                } else {
                    val rawNeeded = (
                        totalLevelFp.toLong() -
                            simPlacedInvestorsSum -
                            otherTrailingSum -
                            2L * chosenDeposit.toLong()
                        ).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
                    max(prevOwnerTotalNeeded, rawNeeded)
                }
                stepAfterPrev = (reqOwnerTotal - prevOwnerTotalNeeded).coerceAtLeast(0)
                prevOwnerTotalNeeded = reqOwnerTotal
                if (firstOpenOwnerNeeded == null && chosenDeposit > 0) {
                    firstOpenOwnerNeeded = reqOwnerTotal
                }
                simPlacedInvestorsSum += chosenDeposit.toLong()
            }

            val canPrimeNow = !slotTaken &&
                (firstOpenOwnerNeeded == null || reqOwnerTotal <= firstOpenOwnerNeeded!!)
            val waitAfter = if (!slotTaken && !canPrimeNow && place > 1) place - 1 else null
            val ownerAddNow = if (slotTaken) 0 else (reqOwnerTotal - effectiveOwnerAlreadyIn).coerceAtLeast(0)

            PositionCalcRow(
                place = place,
                baseReward = base,
                chosenMultiplier = mult,
                chosenDeposit = chosenDeposit,
                myRealReturn = realReturn,
                profitAtChosen = profitChosen,
                isChosenOverpaid = overpaid,
                isChosenExceedsRemaining = exceedsRemaining,
                isChosenLockedNow = lockedNow,
                missingForChosenLock = missingLock,
                minSnipeDeposit = snipeDeposit,
                snipeEffectiveMult = snipeMult,
                profitAtSnipe = snipeProfit,
                validSnipeDeposit = validSnipe,
                validSnipeProfit = validProfit,
                validSnipeMult = validMult,
                isSlotAlreadyTaken = slotTaken,
                takenByInvestorFp = takenFp,
                canPrimeNow = canPrimeNow,
                waitAfterPlace = waitAfter,
                ownerTotalNeeded = reqOwnerTotal,
                ownerAddNow = ownerAddNow,
                ownerStepAfterPrev = stepAfterPrev,
                existingHolderFp = holderAtPlace
            )
        }

        return BuildingCalculationResult(
            building = building,
            targetLevel = targetLevel,
            tier = tier,
            totalLevelFp = totalLevelFp,
            currentTotalFp = currentTotalFp,
            ownerCurrentFp = effectiveOwnerAlreadyIn,
            remainingFp = remainingFp,
            placesCount = placesCount,
            positions = rows
        )
    }

    fun parseMultiplierInput(raw: String): Double? {
        val cleaned = raw.trim().replace(',', '.')
        if (cleaned.isBlank()) return null
        if (cleaned.endsWith("%")) {
            val pct = cleaned.removeSuffix("%").trim().toDoubleOrNull() ?: return null
            return if (pct in -95.0..300.0) 1.0 + pct / 100.0 else null
        }
        val value = cleaned.toDoubleOrNull() ?: return null
        return when {
            value in 0.05..5.0 -> value
            value in 5.01..300.0 -> 1.0 + value / 100.0
            else -> null
        }
    }

    fun formatMultiplier(mult: Double): String {
        val rounded = (mult * 1000.0).roundToInt() / 1000.0
        val str = rounded.toString()
        val trimmed = if (str.contains('.')) str.trimEnd('0').trimEnd('.') else str
        return if (!trimmed.contains('.')) "$trimmed,0" else trimmed.replace('.', ',')
    }

    fun parseFpExpression(expr: String): Int {
        val cleaned = expr.replace(" ", "").replace("\u00A0", "").replace(".", "")
        if (cleaned.isBlank()) return 0
        var sum = 0L
        for (match in Regex("[+-]?\\d+").findAll(cleaned)) {
            sum += match.value.toLongOrNull() ?: 0L
        }
        return sum.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    }

    fun formatFp(value: Int): String {
        val negative = value < 0
        val digits = abs(value.toLong()).toString()
        val sb = StringBuilder()
        for (i in digits.indices) {
            if (i > 0 && (digits.length - i) % 3 == 0) sb.append(' ')
            sb.append(digits[i])
        }
        return if (negative) "-$sb" else sb.toString()
    }

    fun buildThreadMessage(
        prefix: String,
        result: BuildingCalculationResult,
        selectedPlaces: Set<Int>,
        showPointsInParens: Boolean = true
    ): String {
        val chosenRows = result.positions
            .filter { !it.isSlotAlreadyTaken && it.place in selectedPlaces && it.chosenDeposit > 0 }
            .sortedByDescending { it.place }
        val head = buildString {
            if (prefix.isNotBlank()) {
                append(prefix.trim())
                append(' ')
            }
            append(result.building.shortCode)
        }
        if (chosenRows.isEmpty()) return head
        val spots = chosenRows.joinToString(" ") { row ->
            if (showPointsInParens) "P${row.place}(${row.chosenDeposit})" else "P${row.place}"
        }
        return "$head $spots"
    }
}
