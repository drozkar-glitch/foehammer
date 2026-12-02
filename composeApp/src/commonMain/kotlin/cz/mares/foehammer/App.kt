package cz.mares.foehammer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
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
import androidx.compose.ui.text.style.TextOverflow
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

        var isOwnerMode by remember { mutableStateOf(true) }
        var currentProgressText by remember { mutableStateOf("0") }
        var investorsCsv by remember { mutableStateOf("") }
        var customMultInput by remember { mutableStateOf("") }
        var ownerSelectedPlaces by remember { mutableStateOf(setOf(1)) }
        var selectedThreadPlaces by remember { mutableStateOf(setOf(1, 2, 3, 4, 5, 6, 7)) }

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

        val activeWorld = settings.activeWorld()
        val tierAccent = if (resolvedTier == PrestigeTier.GOLD) GoldAccent else CopperAccent

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "🔨 FoE Hammer PM",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Aktivní svět: ${activeWorld.code} (${activeWorld.name})",
                    fontSize = 12.sp,
                    color = tierAccent,
                    fontWeight = FontWeight.SemiBold
                )

                Spacer(Modifier.height(8.dp))

                // Horní záložky s krátkými popisky bez zalamování
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (overlayStatus.isAndroid) {
                        TabPill("Kladivo", activeTab == 0, Modifier.weight(1f)) { activeTab = 0 }
                    }
                    TabPill("Kalkulačka", activeTab == 1, Modifier.weight(1f)) { activeTab = 1 }
                    TabPill("Světy", activeTab == 2, Modifier.weight(1f)) { activeTab = 2 }
                }

                Spacer(Modifier.height(8.dp))

                // Rychlá lišta světů H · B · A · C · D · E · F · G
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (w in settings.enabledWorlds()) {
                        val isSel = w.code == activeWorld.code
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 42.dp, minHeight = 36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSel) tierAccent else MaterialTheme.colorScheme.surface)
                                .clickable { updateSettings(settings.copy(activeWorldCode = w.code)) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isSel) "🌍 ${w.code}" else w.code,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isSel) Color.Black else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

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
                            onOpenAccessibility = { bridge.openAccessibilitySettings() },
                            onPreview = { bridge.showOverlayPreview() }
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
                            onSetOwnerMode = { isOwnerMode = it },
                            currentProgressText = currentProgressText,
                            onProgressChange = { currentProgressText = it },
                            investorsCsv = investorsCsv,
                            onInvestorsChange = { investorsCsv = it },
                            settings = settings,
                            world = activeWorld,
                            ownerSelectedPlaces = ownerSelectedPlaces,
                            onUpdateOwnerSelectedPlaces = { ownerSelectedPlaces = it },
                            customMultInput = customMultInput,
                            onCustomMultChange = { customMultInput = it },
                            onApplyMult = { mult, addToBar ->
                                var next = if (isOwnerMode) {
                                    val validPlaces = ownerSelectedPlaces.filter {
                                        it in 1..(if (resolvedTier == PrestigeTier.GOLD) 7 else 5)
                                    }.toSet().ifEmpty { setOf(1) }
                                    settings.updateActiveWorld { w -> w.withOwnerPlaceMults(resolvedTier, validPlaces, mult) }
                                } else {
                                    settings.updateActiveWorld { w ->
                                        if (resolvedTier == PrestigeTier.GOLD) w.copy(foreignGoldMult = mult)
                                        else w.copy(foreignCopperMult = mult)
                                    }
                                }
                                if (addToBar) next = next.withAddedPreset(resolvedTier, mult)
                                updateSettings(next)
                            },
                            selectedThreadPlaces = selectedThreadPlaces,
                            onToggleThreadPlace = { p ->
                                selectedThreadPlaces = if (p in selectedThreadPlaces) selectedThreadPlaces - p else selectedThreadPlaces + p
                            },
                            onCopy = { label, txt -> bridge.copyToClipboard(label, txt) }
                        )
                        else -> WorldsSettingsSection(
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
            .defaultMinSize(minHeight = 42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FieldCaption(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 2.dp)
    )
}

@Composable
private fun OverlaySetupSection(
    status: OverlayStatus,
    settings: HammerSettings,
    onUpdateSettings: (HammerSettings) -> Unit,
    onOpenOverlayPerm: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onPreview: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Plovoucí kladívko nad hrou FOE", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(
                text = "Kladívko je v této aplikaci skryté, aby nezakrývalo tlačítka, a automaticky naskočí při spuštění Forge of Empires. V otevřeném okně Velkolepé budovy samo přečte úroveň i body.",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            PermissionRow("1. Zobrazit nad hrou (Překrytí)", status.canDrawOverlays, "Povolit", onOpenOverlayPerm)
            PermissionRow("2. Čtení budovy (Usnadnění)", status.isAccessibilityEnabled, "Zapnout", onOpenAccessibility)

            if (!status.isAccessibilityEnabled) {
                Text(
                    text = "Tip pro Samsung: Pokud je přepínač v Usnadnění zašedlý, otevři Nastavení -> Aplikace -> FoE Hammer PM -> menu ⋮ vpravo nahoře -> Povolit omezená nastavení.",
                    fontSize = 12.sp,
                    color = GoldAccent
                )
            }

            OutlinedButton(
                onClick = onPreview,
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("👁️ Vyzkoušet plovoucí okno nanečisto", fontWeight = FontWeight.Bold)
            }
        }
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Zobrazovat plovoucí kladívko ve hře", fontWeight = FontWeight.SemiBold)
                    Text("Automaticky při spuštěném Forge of Empires", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = settings.overlayBubbleEnabled,
                    onCheckedChange = { onUpdateSettings(settings.copy(overlayBubbleEnabled = it)) }
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Automaticky číst otevřenou VB", fontWeight = FontWeight.SemiBold)
                    Text("Když je vypnuto, čte až po klepnutí na kladívko", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            Button(onClick = onClick, shape = RoundedCornerShape(12.dp)) { Text(buttonText) }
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
    onSetOwnerMode: (Boolean) -> Unit,
    currentProgressText: String,
    onProgressChange: (String) -> Unit,
    investorsCsv: String,
    onInvestorsChange: (String) -> Unit,
    settings: HammerSettings,
    world: FoeWorldProfile,
    ownerSelectedPlaces: Set<Int>,
    onUpdateOwnerSelectedPlaces: (Set<Int>) -> Unit,
    customMultInput: String,
    onCustomMultChange: (String) -> Unit,
    onApplyMult: (Double, Boolean) -> Unit,
    selectedThreadPlaces: Set<Int>,
    onToggleThreadPlace: (Int) -> Unit,
    onCopy: (String, String) -> Unit
) {
    val placesCount = if (tier == PrestigeTier.GOLD) 7 else 5
    val validOwnerSel = ownerSelectedPlaces.filter { it in 1..placesCount }.toSet().ifEmpty { setOf(1) }
    val foreignMult = if (tier == PrestigeTier.GOLD) world.foreignGoldMult else world.foreignCopperMult
    val myBonus = if (tier == PrestigeTier.GOLD) world.myGoldBonusMult else world.myCopperBonusMult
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
        globalMultiplier = foreignMult,
        perPlaceMultipliers = if (isOwnerMode) world.ownerMultMap(tier) else emptyMap(),
        myRealMultiplier = myBonus,
        roundUpDeposits = settings.roundUpDeposits
    )

    val buildingLabel = if (building.nameCs.equals(building.shortCode, ignoreCase = true)) {
        "${building.nameCs} ▾"
    } else {
        "${building.nameCs} (${building.shortCode}) ▾"
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // 1. Budova + Prestiž
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onPickBuilding,
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(buildingLabel, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

            // 2. Cílová úroveň na vlastním širokém řádku
            Column(Modifier.fillMaxWidth()) {
                FieldCaption("Cílová úroveň budovy")
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onStepLevel(-1) },
                        modifier = Modifier.defaultMinSize(minWidth = 54.dp, minHeight = 48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("-1", fontWeight = FontWeight.Bold) }

                    OutlinedTextField(
                        value = levelInput,
                        onValueChange = onLevelChange,
                        placeholder = { Text("100") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )

                    OutlinedButton(
                        onClick = { onStepLevel(1) },
                        modifier = Modifier.defaultMinSize(minWidth = 54.dp, minHeight = 48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("+1", fontWeight = FontWeight.Bold) }
                }
            }

            // 3. Cena úrovně na vlastním širokém řádku
            Column(Modifier.fillMaxWidth()) {
                FieldCaption("Celková cena úrovně v bodech (FP)")
                OutlinedTextField(
                    value = levelCostText,
                    onValueChange = onLevelCostChange,
                    placeholder = { Text("Zadej celkem FP úrovně") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // 4. Přepínač Cizí VB / Moje VB
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onSetOwnerMode(false) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (!isOwnerMode) SafeGreen else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (!isOwnerMode) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("🔨 Cizí VB\nNához / Podhoz", fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, lineHeight = 15.sp)
                }

                Button(
                    onClick = { onSetOwnerMode(true) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isOwnerMode) GoldAccent else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (isOwnerMode) Color.Black else MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("👑 Moje VB\nPojištění pozic", fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, lineHeight = 15.sp)
                }
            }

            // 5. Vložené body a cizí vklady pod sebou na plnou šířku
            Column(Modifier.fillMaxWidth()) {
                FieldCaption(if (isOwnerMode) "Vloženo majitelem (lze psát i součet 120+35)" else "Celkem vloženo v budově (FP)")
                OutlinedTextField(
                    value = currentProgressText,
                    onValueChange = onProgressChange,
                    placeholder = { Text("0") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Column(Modifier.fillMaxWidth()) {
                FieldCaption("Cizí vklady v budově (oddělené čárkou, např. 500, 200)")
                OutlinedTextField(
                    value = investorsCsv,
                    onValueChange = onInvestorsChange,
                    placeholder = { Text("Žádné cizí vklady") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // 6. Nastavení poměrů (pro jednotlivá pořadí v Moje VB, nebo globálně v Cizí VB)
            if (isOwnerMode) {
                FieldCaption("Poměry pojištění na světě ${world.code} (označ pozice a klepni na poměr):")
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (p in 1..placesCount) {
                        val isSel = p in validOwnerSel
                        val pm = world.ownerMultForPlace(tier, p)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSel) accent else MaterialTheme.colorScheme.surfaceVariant)
                                .border(1.dp, if (isSel) accent else Color.Transparent, RoundedCornerShape(10.dp))
                                .clickable {
                                    val next = if (isSel && validOwnerSel.size > 1) validOwnerSel - p else validOwnerSel + p
                                    onUpdateOwnerSelectedPlaces(next)
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "P$p · ${HammerCalculator.formatMultiplier(pm)}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isSel) Color.Black else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { onUpdateOwnerSelectedPlaces(setOf(1)) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                        Text("Jen P1", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { onUpdateOwnerSelectedPlaces((4..placesCount).toSet()) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                        Text("P4–P$placesCount", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { onUpdateOwnerSelectedPlaces((1..placesCount).toSet()) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                        Text("Vše P1–P$placesCount", fontSize = 12.sp)
                    }
                }
            } else {
                Text(
                    text = "Násobitel Cizí VB (${world.code}): ${HammerCalculator.formatMultiplier(foreignMult)}x · můj bonus ${HammerCalculator.formatMultiplier(myBonus)}x",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = accent
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (p in presets) {
                    val sel = !isOwnerMode && abs(p - foreignMult) < 0.0005
                    OutlinedButton(
                        onClick = { onApplyMult(p, false) },
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (sel) accent else Color.Transparent,
                            contentColor = if (sel) Color.Black else MaterialTheme.colorScheme.onSurface
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(HammerCalculator.formatMultiplier(p), fontWeight = FontWeight.Bold)
                    }
                }
            }

            Column(Modifier.fillMaxWidth()) {
                FieldCaption(
                    if (isOwnerMode) "Vlastní poměr pro ${validOwnerSel.sorted().joinToString(",") { "P$it" }} (např. 1,73 nebo 1,69)"
                    else "Vlastní koeficient náhozu (např. 1,43 nebo 0,85)"
                )
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = customMultInput,
                        onValueChange = onCustomMultChange,
                        placeholder = { Text("1,73") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { HammerCalculator.parseMultiplierInput(customMultInput)?.let { onApplyMult(it, true) } },
                        modifier = Modifier.defaultMinSize(minHeight = 52.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("Uložit") }
                }
            }
        }
    }

    if (totalFp <= 0) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Text(
                text = "Zadej prosím celkovou cenu této úrovně v bodech nahoře (nebo otevři budovu přímo ve hře se zapnutým kladívkem a cena se načte sama).",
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
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )

                for (row in result.positions) {
                    PositionResultCard(
                        row = row,
                        isOwnerMode = isOwnerMode,
                        checked = row.place in selectedThreadPlaces,
                        onToggleCheck = { onToggleThreadPlace(row.place) },
                        onSelectPlaceForRatio = { onUpdateOwnerSelectedPlaces(setOf(row.place)) },
                        onCopy = onCopy
                    )
                }

                if (isOwnerMode) {
                    val threadMsg = HammerCalculator.buildThreadMessage(world.threadPrefix, result, selectedThreadPlaces)
                    Button(
                        onClick = { onCopy("Vlákno", threadMsg) },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("📋 Zkopírovat: $threadMsg", maxLines = 2, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
private fun PositionResultCard(
    row: PositionCalcRow,
    isOwnerMode: Boolean,
    checked: Boolean,
    onToggleCheck: () -> Unit,
    onSelectPlaceForRatio: () -> Unit,
    onCopy: (String, String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (!isOwnerMode) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("P${row.place} · základ ${HammerCalculator.formatFp(row.baseReward)} FP", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                Text("Návrat ${HammerCalculator.formatFp(row.myRealReturn)} FP", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val lockTxt = when {
                    row.existingHolderFp != null && row.existingHolderFp >= row.chosenDeposit -> "⛔ Přeplaceno (${row.existingHolderFp})"
                    row.isChosenLockedNow -> "🔒 Jisté"
                    else -> "⚠️ Chybí ${HammerCalculator.formatFp(row.missingForChosenLock)}"
                }
                Button(
                    onClick = { if (row.chosenDeposit > 0) onCopy("P${row.place}", row.chosenDeposit.toString()) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (row.isChosenLockedNow) SafeGreen else MaterialTheme.colorScheme.surface,
                        contentColor = if (row.isChosenLockedNow) Color.White else MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("${HammerCalculator.formatFp(row.chosenDeposit)} FP\n$lockTxt", fontSize = 11.5.sp, textAlign = TextAlign.Center, lineHeight = 14.sp)
                }

                val snipeTxt = if (row.minSnipeDeposit != null) {
                    val p = row.profitAtSnipe ?: 0
                    val s = if (p >= 0) "+$p" else "$p"
                    "⚡ Podhoz ${HammerCalculator.formatFp(row.minSnipeDeposit)}\n($s FP)"
                } else {
                    "⚡ Podhoz\nNelze zamknout"
                }
                Button(
                    onClick = { row.minSnipeDeposit?.let { onCopy("Podhoz P${row.place}", it.toString()) } },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if ((row.profitAtSnipe ?: -1) >= 0 && row.minSnipeDeposit != null) CopperAccent else MaterialTheme.colorScheme.surface,
                        contentColor = if ((row.profitAtSnipe ?: -1) >= 0 && row.minSnipeDeposit != null) Color.White else MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(snipeTxt, fontSize = 11.5.sp, textAlign = TextAlign.Center, lineHeight = 14.sp)
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable { onToggleCheck() }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(if (checked) "☑ P${row.place}" else "☐ P${row.place}", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable { onSelectPlaceForRatio() }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Text("${HammerCalculator.formatMultiplier(row.chosenMultiplier)}x", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = GoldAccent)
                    }
                }
                Text("Základ ${HammerCalculator.formatFp(row.baseReward)} FP", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { if (row.chosenDeposit > 0) onCopy("P${row.place}", row.chosenDeposit.toString()) },
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 46.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Nához: ${HammerCalculator.formatFp(row.chosenDeposit)} FP", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }

                val (btnLabel, btnBg, copyVal) = when {
                    row.isSlotAlreadyTaken -> Triple("✅ Obsazeno (${HammerCalculator.formatFp(row.takenByInvestorFp ?: 0)})", SafeGreen, 0)
                    row.canPrimeNow && row.ownerAddNow == 0 -> Triple("🔒 Zajištěno", SafeGreen, 0)
                    row.canPrimeNow -> Triple("Dohodit +${HammerCalculator.formatFp(row.ownerAddNow)}", CopperAccent, row.ownerAddNow)
                    row.ownerStepAfterPrev == 0 -> Triple("Společně (+0)", MaterialTheme.colorScheme.surface, 0)
                    else -> Triple("Po P${row.waitAfterPlace ?: (row.place - 1)} +${HammerCalculator.formatFp(row.ownerStepAfterPrev)}", MaterialTheme.colorScheme.surface, row.ownerStepAfterPrev)
                }
                val fg = if (btnBg == SafeGreen || btnBg == CopperAccent) Color.White else MaterialTheme.colorScheme.onSurface
                Button(
                    onClick = { if (copyVal > 0) onCopy("Dohodit", copyVal.toString()) },
                    colors = ButtonDefaults.buttonColors(containerColor = btnBg, contentColor = fg),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 46.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(btnLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun WorldsSettingsSection(
    settings: HammerSettings,
    onUpdateSettings: (HammerSettings) -> Unit
) {
    var editCode by remember { mutableStateOf(settings.activeWorldCode) }
    val editWorld = settings.worlds.firstOrNull { it.code == editCode } ?: settings.activeWorld()

    var myCopperText by remember(editWorld.code, editWorld.myCopperBonusMult) {
        mutableStateOf(HammerCalculator.formatMultiplier(editWorld.myCopperBonusMult))
    }
    var myGoldText by remember(editWorld.code, editWorld.myGoldBonusMult) {
        mutableStateOf(HammerCalculator.formatMultiplier(editWorld.myGoldBonusMult))
    }
    var prefixText by remember(editWorld.code, editWorld.threadPrefix) {
        mutableStateOf(editWorld.threadPrefix)
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Nastavení serverů (pořadí H · B · A · C · D · E · F · G)", fontWeight = FontWeight.Bold, fontSize = 15.sp)

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (w in settings.worlds) {
                    val sel = w.code == editWorld.code
                    OutlinedButton(
                        onClick = {
                            editCode = w.code
                            if (w.enabled) onUpdateSettings(settings.copy(activeWorldCode = w.code))
                        },
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (sel) GoldAccent else Color.Transparent,
                            contentColor = if (sel) Color.Black else MaterialTheme.colorScheme.onSurface
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(if (w.enabled) "${w.code} · ${w.name}" else "(${w.code})", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Zobrazovat svět ${editWorld.code} (${editWorld.name}) v liště", fontWeight = FontWeight.SemiBold)
                    Text("Nehraný svět můžeš z horní lišty skrýt", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = editWorld.enabled,
                    onCheckedChange = { checked ->
                        if (!checked && settings.worlds.count { it.enabled } <= 1) return@Switch
                        onUpdateSettings(settings.updateWorld(editWorld.code) { it.copy(enabled = checked) })
                    }
                )
            }

            Column(Modifier.fillMaxWidth()) {
                FieldCaption("Můj Měděný bonus (Arc) na světě ${editWorld.code} (např. 1,9 nebo 90%)")
                OutlinedTextField(
                    value = myCopperText,
                    onValueChange = { raw ->
                        myCopperText = raw
                        HammerCalculator.parseMultiplierInput(raw)?.let { parsed ->
                            onUpdateSettings(settings.updateWorld(editWorld.code) { it.copy(myCopperBonusMult = parsed) })
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Column(Modifier.fillMaxWidth()) {
                FieldCaption("Můj Zlatý bonus na světě ${editWorld.code} (Zlatý Arc + Sifon + tech., např. 1,22)")
                OutlinedTextField(
                    value = myGoldText,
                    onValueChange = { raw ->
                        myGoldText = raw
                        HammerCalculator.parseMultiplierInput(raw)?.let { parsed ->
                            onUpdateSettings(settings.updateWorld(editWorld.code) { it.copy(myGoldBonusMult = parsed) })
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Column(Modifier.fillMaxWidth()) {
                FieldCaption("Předpona zprávy do vlákna na světě ${editWorld.code}")
                OutlinedTextField(
                    value = prefixText,
                    onValueChange = { raw ->
                        prefixText = raw
                        onUpdateSettings(settings.updateWorld(editWorld.code) { it.copy(threadPrefix = raw) })
                    },
                    placeholder = { Text("Volitelné jméno / poznámka") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            FieldCaption("Zkopírovat bonusy a poměry do světa ${editWorld.code} ze světa:")
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (src in settings.worlds.filter { it.code != editWorld.code }) {
                    OutlinedButton(
                        onClick = { onUpdateSettings(settings.copyProfileValues(src.code, editWorld.code)) },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Ze světa ${src.code}")
                    }
                }
            }
        }
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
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
                            goldPresets = listOf(1.73, 1.69, 1.5, 1.43, 1.3, 1.2, 1.0)
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Obnovit výchozí lišty rychlých koeficientů")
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
                    placeholder = { Text("Hledat budovu nebo éru...") },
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
                                .background(if (b.id == current.id) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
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
