package cz.mares.foehammer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
fun App() {
    FoeHammerTheme {
        val bridge = remember { getPlatformHammerBridge() }
        var settings by remember { mutableStateOf(bridge.loadSettings()) }
        var overlayStatus by remember { mutableStateOf(bridge.getOverlayStatus()) }
        var activeTab by remember { mutableStateOf(if (overlayStatus.isAndroid) 0 else 1) }

        var selectedBuilding by remember { mutableStateOf(FoeBuildingsCatalog.byId("arc")) }
        var showBuildingDialog by remember { mutableStateOf(false) }
        var levelInput by remember { mutableStateOf("100") }
        val targetLevel = levelInput.toIntOrNull()?.coerceIn(1, selectedBuilding.maxSupportedLevel) ?: 100
        var forcedTier by remember { mutableStateOf<PrestigeTier?>(null) }

        val resolvedTier = HammerCalculator.resolveTier(selectedBuilding, targetLevel, forcedTier)
        var levelCostText by remember(selectedBuilding.id, targetLevel) {
            val learned = bridge.loadLearnedLevelCost(selectedBuilding.id, targetLevel)
            val verified = selectedBuilding.verifiedFormula?.costForLevel(targetLevel)
            mutableStateOf((learned ?: verified)?.toString() ?: "")
        }

        var isOwnerMode by remember { mutableStateOf(false) }
        var currentProgressText by remember { mutableStateOf("0") }
        var investorsCsv by remember { mutableStateOf("") }
        var customMultInput by remember { mutableStateOf("") }
        var selectedPlaces by remember { mutableStateOf(setOf(1, 2, 3, 4, 5, 6, 7)) }

        LaunchedEffect(activeTab) {
            while (activeTab == 0 && overlayStatus.isAndroid) {
                overlayStatus = bridge.getOverlayStatus()
                delay(1500L)
            }
        }

        fun updateSettings(next: HammerSettings) {
            settings = next
            bridge.saveSettings(next)
        }

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                // Hlavička
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "🔨 FoE Hammer PM",
                            fontSize = 21.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Měděné (P1 až P5) i Zlaté (P1 až P7) náhozy a podhozy",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Přepínač záložek
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (overlayStatus.isAndroid) {
                        TabPill(
                            title = "Plovoucí kladivo",
                            selected = activeTab == 0,
                            modifier = Modifier.weight(1f),
                            onClick = { activeTab = 0 }
                        )
                    }
                    TabPill(
                        title = "Kalkulačka VB",
                        selected = activeTab == 1,
                        modifier = Modifier.weight(1f),
                        onClick = { activeTab = 1 }
                    )
                    TabPill(
                        title = "Bonusy & Lišta",
                        selected = activeTab == 2,
                        modifier = Modifier.weight(1f),
                        onClick = { activeTab = 2 }
                    )
                }

                Spacer(Modifier.height(10.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (activeTab) {
                        0 -> OverlaySetupSection(
                            status = overlayStatus,
                            settings = settings,
                            onUpdateSettings = ::updateSettings,
                            onOpenOverlayPerm = { bridge.openOverlayPermissionSettings() },
                            onOpenAccessibility = { bridge.openAccessibilitySettings() }
                        )
                        1 -> CalculatorSection(
                            building = selectedBuilding,
                            onPickBuilding = { showBuildingDialog = true },
                            levelInput = levelInput,
                            onLevelChange = { levelInput = it.filter { ch -> ch.isDigit() }.take(4) },
                            onStepLevel = { delta ->
                                val next = (targetLevel + delta).coerceIn(1, selectedBuilding.maxSupportedLevel)
                                levelInput = next.toString()
                            },
                            tier = resolvedTier,
                            onToggleTier = {
                                forcedTier = if (resolvedTier == PrestigeTier.GOLD) PrestigeTier.COPPER else PrestigeTier.GOLD
                            },
                            levelCostText = levelCostText,
                            onLevelCostChange = { raw ->
                                val digits = raw.filter { it.isDigit() }.take(9)
                                levelCostText = digits
                                digits.toIntOrNull()?.let { fp ->
                                    if (fp > 0) bridge.saveLearnedLevelCost(selectedBuilding.id, targetLevel, fp)
                                }
                            },
                            isOwnerMode = isOwnerMode,
                            onToggleOwnerMode = { isOwnerMode = !isOwnerMode },
                            currentProgressText = currentProgressText,
                            onProgressChange = { currentProgressText = it },
                            investorsCsv = investorsCsv,
                            onInvestorsChange = { investorsCsv = it },
                            settings = settings,
                            customMultInput = customMultInput,
                            onCustomMultChange = { customMultInput = it },
                            onApplyMult = { mult, addToBar ->
                                val next = if (resolvedTier == PrestigeTier.GOLD) {
                                    val list = if (addToBar && settings.goldPresets.none { abs(it - mult) < 0.0005 }) settings.goldPresets + mult else settings.goldPresets
                                    settings.copy(goldActiveMult = mult, goldPresets = list)
                                } else {
                                    val list = if (addToBar && settings.copperPresets.none { abs(it - mult) < 0.0005 }) settings.copperPresets + mult else settings.copperPresets
                                    settings.copy(copperActiveMult = mult, copperPresets = list)
                                }
                                updateSettings(next)
                            },
                            selectedPlaces = selectedPlaces,
                            onTogglePlace = { p ->
                                selectedPlaces = if (p in selectedPlaces) selectedPlaces - p else selectedPlaces + p
                            },
                            onCopy = { label, txt -> bridge.copyToClipboard(label, txt) }
                        )
                        else -> BonusSettingsSection(
                            settings = settings,
                            onUpdateSettings = ::updateSettings
                        )
                    }

                    Text(
                        text = "© 2026 Created by Pavel Mareš",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                    )
                }
            }
        }

        if (showBuildingDialog) {
            BuildingPickerDialog(
                current = selectedBuilding,
                onDismiss = { showBuildingDialog = false },
                onSelect = { picked ->
                    selectedBuilding = picked
                    forcedTier = null
                    showBuildingDialog = false
                }
            )
        }
    }
}

@Composable
private fun TabPill(title: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun OverlaySetupSection(
    status: OverlayStatus,
    settings: HammerSettings,
    onUpdateSettings: (HammerSettings) -> Unit,
    onOpenOverlayPerm: () -> Unit,
    onOpenAccessibility: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "1. Povolení překrytí a automatického čtení VB",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
            Text(
                text = "Kladívko se automaticky ukáže při spuštění Forge of Empires. Jakmile ve hře otevřeš jakoukoliv Velkolepou budovu, samo si přečte název, úroveň, stav bodů i přispěvatele a vypočítá pozice.",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            PermissionRow(
                title = "Zobrazit nad hrou (Překrytí obrazovky)",
                granted = status.canDrawOverlays,
                buttonText = "Povolit",
                onClick = onOpenOverlayPerm
            )

            PermissionRow(
                title = "Čtení otevřené budovy (Usnadnění)",
                granted = status.isAccessibilityEnabled,
                buttonText = "Zapnout",
                onClick = onOpenAccessibility
            )

            if (!status.isAccessibilityEnabled) {
                Text(
                    text = "Tip pro Samsung / Android 15+: Pokud je přepínač FoE Hammer PM Asistent v Usnadnění zašedlý, otevři Nastavení -> Aplikace -> FoE Hammer PM -> menu ⋮ vpravo nahoře -> Povolit omezená nastavení.",
                    fontSize = 12.sp,
                    color = GoldAccent
                )
            }
        }
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Zobrazovat plovoucí kladívko", fontWeight = FontWeight.SemiBold)
                    Text("Aktivní nad hrou Forge of Empires", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = settings.overlayBubbleEnabled,
                    onCheckedChange = { onUpdateSettings(settings.copy(overlayBubbleEnabled = it)) }
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Automaticky číst budovu po otevření", fontWeight = FontWeight.SemiBold)
                    Text("Když je vypnuto, čte jen po klepnutí na kladívko", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = settings.autoScanEnabled,
                    onCheckedChange = { onUpdateSettings(settings.copy(autoScanEnabled = it)) }
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(title: String, granted: Boolean, buttonText: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(
                text = if (granted) "✅ Aktivní" else "⚠️ Vyžaduje zapnutí",
                fontSize = 12.sp,
                color = if (granted) SafeGreen else GoldAccent
            )
        }
        if (!granted) {
            Button(onClick = onClick, shape = RoundedCornerShape(12.dp)) {
                Text(buttonText)
            }
        }
    }
}

@Composable
private fun CalculatorSection(
    building: FoeBuilding,
    onPickBuilding: () -> Unit,
    levelInput: String,
    onLevelChange: (String) -> Unit,
    onStepLevel: (Int) -> Unit,
    tier: PrestigeTier,
    onToggleTier: () -> Unit,
    levelCostText: String,
    onLevelCostChange: (String) -> Unit,
    isOwnerMode: Boolean,
    onToggleOwnerMode: () -> Unit,
    currentProgressText: String,
    onProgressChange: (String) -> Unit,
    investorsCsv: String,
    onInvestorsChange: (String) -> Unit,
    settings: HammerSettings,
    customMultInput: String,
    onCustomMultChange: (String) -> Unit,
    onApplyMult: (Double, Boolean) -> Unit,
    selectedPlaces: Set<Int>,
    onTogglePlace: (Int) -> Unit,
    onCopy: (String, String) -> Unit
) {
    val activeMult = if (tier == PrestigeTier.GOLD) settings.goldActiveMult else settings.copperActiveMult
    val myBonus = if (tier == PrestigeTier.GOLD) settings.myGoldBonusMult else settings.myCopperBonusMult
    val presets = if (tier == PrestigeTier.GOLD) settings.goldPresets else settings.copperPresets
    val accent = if (tier == PrestigeTier.GOLD) GoldAccent else CopperAccent

    val targetLevel = levelInput.toIntOrNull()?.coerceAtLeast(1) ?: 1
    val totalFp = levelCostText.toIntOrNull() ?: 0
    val parsedInvestors = investorsCsv.split(',', ';', ' ')
        .mapNotNull { it.trim().toIntOrNull() }
        .filter { it > 0 }
    val progressVal = HammerCalculator.parseFpExpression(currentProgressText)

    val result = HammerCalculator.calculate(
        building = building,
        targetLevel = targetLevel,
        totalLevelFp = totalFp,
        ownerCurrentFp = if (isOwnerMode) progressVal else (progressVal - parsedInvestors.sum()).coerceAtLeast(0),
        externalInvestorsFp = parsedInvestors,
        forcedTier = tier,
        explicitCurrentTotalFp = if (isOwnerMode) null else progressVal,
        globalMultiplier = activeMult,
        myRealMultiplier = myBonus,
        roundUpDeposits = settings.roundUpDeposits
    )

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onPickBuilding,
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("${building.nameCs} (${building.shortCode}) ▾", fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onToggleTier,
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(if (tier == PrestigeTier.GOLD) "Zlatá · 7" else "Měď · 5", fontWeight = FontWeight.Bold)
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = { onStepLevel(-1) }, modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)) { Text("-1") }
                OutlinedTextField(
                    value = levelInput,
                    onValueChange = onLevelChange,
                    label = { Text("Cílová úroveň") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = { onStepLevel(1) }, modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)) { Text("+1") }
                OutlinedTextField(
                    value = levelCostText,
                    onValueChange = onLevelCostChange,
                    label = { Text("Cena úrovně (FP)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1.2f)
                )
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { if (isOwnerMode) onToggleOwnerMode() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (!isOwnerMode) SafeGreen else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (!isOwnerMode) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("🔨 Cizí VB (Nához/Podhoz)", fontSize = 12.sp, fontWeight = FontWeight.Bold) }

                Button(
                    onClick = { if (!isOwnerMode) onToggleOwnerMode() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isOwnerMode) GoldAccent else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (isOwnerMode) Color.Black else MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("👑 Moje VB (Zajištění)", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = currentProgressText,
                    onValueChange = onProgressChange,
                    label = { Text(if (isOwnerMode) "Vloženo majitelem (lze 100+50)" else "Celkem v budově (FP)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = investorsCsv,
                    onValueChange = onInvestorsChange,
                    label = { Text("Cizí vklady (např. 500,200)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            // Lišta koeficientů
            Text(
                text = "Zvolený násobitel (${if (tier == PrestigeTier.GOLD) "Zlatá" else "Měděná"}): ${HammerCalculator.formatMultiplier(activeMult)}x",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = accent
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (p in presets) {
                    val sel = abs(p - activeMult) < 0.0005
                    OutlinedButton(
                        onClick = { onApplyMult(p, false) },
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (sel) accent else Color.Transparent,
                            contentColor = if (sel) Color.Black else MaterialTheme.colorScheme.onSurface
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(HammerCalculator.formatMultiplier(p), fontWeight = FontWeight.Bold)
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = customMultInput,
                    onValueChange = onCustomMultChange,
                    label = { Text("Vlastní násobitel (např. 1,43 nebo 0,85)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        HammerCalculator.parseMultiplierInput(customMultInput)?.let { onApplyMult(it, true) }
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) { Text("Použít + Uložit") }
            }
        }
    }

    if (totalFp <= 0) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Text(
                text = "Zadej prosím cenu této úrovně v bodech výzkumu nahoře (nebo otevři budovu přímo ve hře se zapnutým kladívkem a cena se uloží automaticky).",
                modifier = Modifier.padding(16.dp),
                fontSize = 13.sp,
                color = GoldAccent
            )
        }
    } else {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Stav: ${HammerCalculator.formatFp(result.currentTotalFp)} / ${HammerCalculator.formatFp(result.totalLevelFp)} FP (zbývá ${HammerCalculator.formatFp(result.remainingFp)})",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )

                for (row in result.positions) {
                    PositionResultItem(
                        row = row,
                        isOwnerMode = isOwnerMode,
                        checked = row.place in selectedPlaces,
                        onToggleCheck = { onTogglePlace(row.place) },
                        onCopy = onCopy
                    )
                }

                if (isOwnerMode) {
                    val threadMsg = HammerCalculator.buildThreadMessage(settings.threadPrefix, result, selectedPlaces)
                    Button(
                        onClick = { onCopy("Vlákno", threadMsg) },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("📋 Zkopírovat: $threadMsg", maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun PositionResultItem(
    row: PositionCalcRow,
    isOwnerMode: Boolean,
    checked: Boolean,
    onToggleCheck: () -> Unit,
    onCopy: (String, String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!isOwnerMode) {
            Column(Modifier.width(72.dp)) {
                Text("P${row.place}", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                Text("zákl. ${HammerCalculator.formatFp(row.baseReward)}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val lockText = if (row.isChosenLockedNow) "🔒 Jisté" else "⚠️ -${HammerCalculator.formatFp(row.missingForChosenLock)}"
            Button(
                onClick = { if (row.chosenDeposit > 0) onCopy("P${row.place}", row.chosenDeposit.toString()) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (row.isChosenLockedNow) SafeGreen else MaterialTheme.colorScheme.surface,
                    contentColor = if (row.isChosenLockedNow) Color.White else MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("${HammerCalculator.formatFp(row.chosenDeposit)}\n$lockText", fontSize = 11.sp, textAlign = TextAlign.Center, lineHeight = 14.sp)
            }
            val snipeTxt = if (row.minSnipeDeposit != null) {
                val p = row.profitAtSnipe ?: 0
                val s = if (p >= 0) "+$p" else "$p"
                "⚡ ${HammerCalculator.formatFp(row.minSnipeDeposit)}\n($s FP)"
            } else {
                "⚡ Nelze"
            }
            Button(
                onClick = { row.minSnipeDeposit?.let { onCopy("Podhoz P${row.place}", it.toString()) } },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if ((row.profitAtSnipe ?: -1) >= 0 && row.minSnipeDeposit != null) CopperAccent else MaterialTheme.colorScheme.surface
                ),
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(snipeTxt, fontSize = 11.sp, textAlign = TextAlign.Center, lineHeight = 14.sp)
            }
        } else {
            OutlinedButton(
                onClick = onToggleCheck,
                modifier = Modifier.defaultMinSize(minWidth = 64.dp, minHeight = 48.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(if (checked) "☑ P${row.place}" else "☐ P${row.place}", fontWeight = FontWeight.Bold)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { if (row.chosenDeposit > 0) onCopy("P${row.place}", row.chosenDeposit.toString()) }
            ) {
                Text("Nához: ${HammerCalculator.formatFp(row.chosenDeposit)} FP", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("Základ: ${HammerCalculator.formatFp(row.baseReward)}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(
                onClick = { if (row.ownerAddNow > 0) onCopy("Dohodit", row.ownerAddNow.toString()) },
                colors = ButtonDefaults.buttonColors(containerColor = if (row.ownerAddNow == 0) SafeGreen else CopperAccent),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(if (row.ownerAddNow == 0) "🔒 Zajištěno" else "+${HammerCalculator.formatFp(row.ownerAddNow)}", fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun BonusSettingsSection(
    settings: HammerSettings,
    onUpdateSettings: (HammerSettings) -> Unit
) {
    var myCopperText by remember(settings.myCopperBonusMult) { mutableStateOf(HammerCalculator.formatMultiplier(settings.myCopperBonusMult)) }
    var myGoldText by remember(settings.myGoldBonusMult) { mutableStateOf(HammerCalculator.formatMultiplier(settings.myGoldBonusMult)) }
    var prefixText by remember(settings.threadPrefix) { mutableStateOf(settings.threadPrefix) }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Moje skutečné bonusy ve hře (pro výpočet zisku podhozu)", fontWeight = FontWeight.Bold)

            OutlinedTextField(
                value = myCopperText,
                onValueChange = { raw ->
                    myCopperText = raw
                    HammerCalculator.parseMultiplierInput(raw)?.let { onUpdateSettings(settings.copy(myCopperBonusMult = it)) }
                },
                label = { Text("Můj Měděný bonus Arcu (např. 1,9 nebo 90%)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = myGoldText,
                onValueChange = { raw ->
                    myGoldText = raw
                    HammerCalculator.parseMultiplierInput(raw)?.let { onUpdateSettings(settings.copy(myGoldBonusMult = it)) }
                },
                label = { Text("Můj Zlatý bonus (Zlatý Arc + Sifon + tech., např. 1,22)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = prefixText,
                onValueChange = {
                    prefixText = it
                    onUpdateSettings(settings.copy(threadPrefix = it))
                },
                label = { Text("Předpona zprávy do vlákna (např. nick)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Zaokrouhlovat náhozy nahoru (jako FOE Tools)", modifier = Modifier.weight(1f))
                Switch(
                    checked = settings.roundUpDeposits,
                    onCheckedChange = { onUpdateSettings(settings.copy(roundUpDeposits = it)) }
                )
            }

            OutlinedButton(
                onClick = {
                    onUpdateSettings(
                        settings.copy(
                            copperPresets = listOf(1.9, 1.92, 1.85, 1.5, 1.2, 1.0),
                            goldPresets = listOf(1.5, 1.43, 1.2, 1.1, 1.0, 0.9)
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Obnovit výchozí lišty koeficientů")
            }
        }
    }
}

@Composable
private fun BuildingPickerDialog(
    current: FoeBuilding,
    onDismiss: () -> Unit,
    onSelect: (FoeBuilding) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val normQ = FoeBuildingsCatalog.normalizeForMatch(query)
    val filtered = remember(normQ) {
        if (normQ.isBlank()) {
            FoeBuildingsCatalog.allBuildings
        } else {
            FoeBuildingsCatalog.allBuildings.filter { b ->
                FoeBuildingsCatalog.normalizeForMatch(b.nameCs).contains(normQ) ||
                    FoeBuildingsCatalog.normalizeForMatch(b.shortCode).contains(normQ) ||
                    FoeBuildingsCatalog.normalizeForMatch(b.eraCs).contains(normQ)
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth().height(520.dp)
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("Vyber Velkolepou budovu (49)", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Hledat budovu nebo éru...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filtered) { b ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (b.id == current.id) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent
                                )
                                .clickable { onSelect(b) }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(b.nameCs, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(b.eraCs, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                text = if (b.hasGoldTier) "Zlatá" else "Měděná",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (b.hasGoldTier) GoldAccent else CopperAccent
                            )
                        }
                    }
                }
            }
        }
    }
}
