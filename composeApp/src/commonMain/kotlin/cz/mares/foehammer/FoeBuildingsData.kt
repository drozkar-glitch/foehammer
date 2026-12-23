package cz.mares.foehammer

enum class PrestigeTier {
    COPPER,
    GOLD
}

data class LevelCostFormula(
    val l1Step: Int,
    val l11Base: Int,
    val l11Step: Int,
    val l41Base: Int,
    val l41Step: Int,
    val l71Base: Int,
    val l71Step: Int,
    val l101Cost: Int,
    val l102Base: Int,
    val l102Step: Int,
    val verifiedMaxLevel: Int
) {
    fun costForLevel(level: Int): Int? {
        if (level < 1 || level > verifiedMaxLevel) return null
        return when {
            level <= 10 -> level * l1Step
            level <= 40 -> l11Base + (level - 11) * l11Step
            level <= 70 -> l41Base + (level - 41) * l41Step
            level <= 100 -> l71Base + (level - 71) * l71Step
            level == 101 -> l101Cost
            else -> l102Base + (level - 102) * l102Step
        }
    }
}

data class FoeBuilding(
    val id: String,
    val nameCs: String,
    val nameEn: String,
    val shortCode: String,
    val eraCs: String,
    val hasGoldTier: Boolean,
    val verifiedFormula: LevelCostFormula? = null,
    val aliases: List<String> = emptyList()
) {
    val maxSupportedLevel: Int
        get() = if (hasGoldTier) 1000 else 200
}

object FoeBuildingsCatalog {

    private val bronzeCopperFormula = LevelCostFormula(
        l1Step = 44, l11Base = 461, l11Step = 21, l41Base = 1104, l41Step = 34,
        l71Base = 2173, l71Step = 83, l101Cost = 4809, l102Base = 5759, l102Step = 950,
        verifiedMaxLevel = 200
    )
    private val bronzeGoldFormula = LevelCostFormula(
        l1Step = 44, l11Base = 461, l11Step = 21, l41Base = 1104, l41Step = 34,
        l71Base = 2173, l71Step = 83, l101Cost = 4809, l102Base = 6295, l102Step = 1486,
        verifiedMaxLevel = 240
    )
    private val progressiveGoldFormula = LevelCostFormula(
        l1Step = 72, l11Base = 754, l11Step = 34, l41Base = 1796, l41Step = 56,
        l71Base = 3553, l71Step = 133, l101Cost = 7781, l102Base = 9237, l102Step = 1456,
        verifiedMaxLevel = 180
    )
    private val futureGoldFormula = LevelCostFormula(
        l1Step = 84, l11Base = 880, l11Step = 40, l41Base = 2105, l41Step = 65,
        l71Base = 4146, l71Step = 156, l101Cost = 9104, l102Base = 10547, l102Step = 1443,
        verifiedMaxLevel = 240
    )
    private val oceanicGoldFormula = LevelCostFormula(
        l1Step = 100, l11Base = 1048, l11Step = 48, l41Base = 2517, l41Step = 77,
        l71Base = 4938, l71Step = 188, l101Cost = 10910, l102Base = 12334, l102Step = 1424,
        verifiedMaxLevel = 188
    )
    private val stellarGoldFormula = LevelCostFormula(
        l1Step = 4150, l11Base = 45650, l11Step = 4150, l41Base = 170150, l41Step = 4150,
        l71Base = 294650, l71Step = 4150, l101Cost = 421225, l102Base = 419150, l102Step = 4150,
        verifiedMaxLevel = 180
    )

    val allBuildings: List<FoeBuilding> = listOf(
        FoeBuilding("obs", "Observatoř", "Observatory", "OBS", "Žádný věk", true),
        FoeBuilding("tor", "Chrám relikvií", "Temple of Relics", "ChR", "Žádný věk", false),
        FoeBuilding("ood", "Věštkyně z Delf", "Oracle of Delphi", "VzD", "Žádný věk", false),
        FoeBuilding("tob", "Babylónská věž", "Tower of Babel", "BV", "Doba bronzová", false, bronzeCopperFormula, listOf("Babylonská věž")),
        FoeBuilding("zeus", "Diova socha", "Statue of Zeus", "Zeus", "Doba bronzová", true, bronzeGoldFormula),
        FoeBuilding("colo", "Koloseum", "Colosseum", "Kolo", "Doba železná", true),
        FoeBuilding("loa", "Alexandrijský maják", "Lighthouse of Alexandria", "AM", "Doba železná", false),
        FoeBuilding("hs", "Hagia Sofia", "Hagia Sophia", "HS", "Raný středověk", false),
        FoeBuilding("coa", "Cášská katedrála", "Cathedral of Aachen", "Cáš", "Raný středověk", true),
        FoeBuilding("gt", "Galatská věž", "Galata Tower", "Galata", "Raný středověk", false),
        FoeBuilding("smb", "Bazilika svatého Marka", "St. Mark's Basilica", "Marek", "Vrcholný středověk", true, aliases = listOf("Bazilika sv Marka", "Bazilika sv. Marka")),
        FoeBuilding("nd", "Notre Dame", "Notre Dame", "ND", "Vrcholný středověk", false, aliases = listOf("Katedrála Notre Dame")),
        FoeBuilding("sbc", "Chrám Vasila Blaženého", "Saint Basil's Cathedral", "Vasil", "Pozdní středověk", false),
        FoeBuilding("cdm", "Castel del Monte", "Castel del Monte", "CdM", "Pozdní středověk", true),
        FoeBuilding("fok", "Drážďanský kostel Panny Marie", "Frauenkirche of Dresden", "DKPM", "Koloniální doba", false),
        FoeBuilding("dc", "Dealský hrad", "Deal Castle", "Deal", "Koloniální doba", true),
        FoeBuilding("rah", "Royal Albert Hall", "Royal Albert Hall", "RAH", "Průmyslový věk", true),
        FoeBuilding("cap", "Kapitol", "Capitol", "Kapitol", "Průmyslový věk", false),
        FoeBuilding("cf", "Château Frontenac", "Chateau Frontenac", "CF", "Doba Pokroku", true, progressiveGoldFormula),
        FoeBuilding("alca", "Alcatraz", "Alcatraz", "Alca", "Doba Pokroku", true, progressiveGoldFormula),
        FoeBuilding("sn", "Space Needle", "Space Needle", "SN", "Moderní doba", false),
        FoeBuilding("atom", "Atomium", "Atomium", "Atom", "Moderní doba", false),
        FoeBuilding("cc", "Mys Canaveral", "Cape Canaveral", "Mys", "Postmoderní doba", false),
        FoeBuilding("hab", "Habitat", "The Habitat", "Hab", "Postmoderní doba", false),
        FoeBuilding("lt", "Lotosový chrám", "Lotus Temple", "Lotos", "Současnost", true),
        FoeBuilding("inno", "Innovation Tower", "Innovation Tower", "Inno", "Současnost", false),
        FoeBuilding("tt", "Věž smíru", "Truce Tower", "VS", "Zítra", false),
        FoeBuilding("v1", "Voyager V1", "Voyager V1", "V1", "Zítra", false),
        FoeBuilding("arc", "Arc", "The Arc", "Arc", "Budoucnost", true, futureGoldFormula),
        FoeBuilding("rfp", "Projekt deštný prales", "Rain Forest Project", "PDP", "Budoucnost", false),
        FoeBuilding("gaea", "Socha Gaea", "Gaea Statue", "Gaea", "Ledová budoucnost", false),
        FoeBuilding("sv", "Semenná banka", "Seed Vault", "SB", "Ledová budoucnost", true),
        FoeBuilding("ao", "Arktická oranžerie", "Arctic Orangery", "AO", "Ledová budoucnost", true),
        FoeBuilding("atl", "Muzeum Atlantidy", "Atlantis Museum", "MA", "Oceánská budoucnost", false),
        FoeBuilding("krak", "Kraken", "The Kraken", "Kraken", "Oceánská budoucnost", true, oceanicGoldFormula),
        FoeBuilding("bg", "Modrá galaxie", "Blue Galaxy", "MG", "Oceánská budoucnost", true, oceanicGoldFormula),
        FoeBuilding("ta", "Terakotová armáda", "Terracotta Army", "TA", "Virtuální budoucnost", true),
        FoeBuilding("hc", "Hrad Himedži", "Himeji Castle", "HH", "Virtuální budoucnost", true, aliases = listOf("Hrad Himeji")),
        FoeBuilding("sg", "Star Gazer", "Star Gazer", "SG", "Kolonizace Marsu", false),
        FoeBuilding("virgo", "Projekt Virgo", "The Virgo Project", "Virgo", "Kolonizace Marsu", true),
        FoeBuilding("sc", "Vesmírný transportér", "Space Carrier", "VT", "Kolonizace pásu planetek", true),
        FoeBuilding("fi", "Létající ostrov", "Flying Island", "LO", "Kolonizace Venuše", false),
        FoeBuilding("ai", "Jádro umělé inteligence", "A.I. Core", "AI", "Osidlování měsíce Jupiteru", false, aliases = listOf("AI Core", "Jádro UI")),
        FoeBuilding("cent", "Brána CENTAURUS", "Saturn VI Gate CENTAURUS", "Centaurus", "Osidlování Titanu", false, aliases = listOf("Saturn VI brána CENTAURUS", "Centaurus")),
        FoeBuilding("pega", "Brána PEGASUS", "Saturn VI Gate PEGASUS", "Pegasus", "Osidlování Titanu", false, aliases = listOf("Saturn VI brána PEGASUS", "Pegasus")),
        FoeBuilding("hydr", "Brána HYDRA", "Saturn VI Gate HYDRA", "Hydra", "Osidlování Titanu", false, aliases = listOf("Saturn VI brána HYDRA", "Hydra")),
        FoeBuilding("sw", "Hvězdná válečná loď", "Stellar Warship", "HVL", "Vesmírný uzel", false),
        FoeBuilding("cosc", "Kosmický katalyzátor", "Cosmic Catalyst", "KK", "Vesmírný uzel", false),
        FoeBuilding("shs", "Sifon roztříštěného obzoru", "Shattered Horizon Siphon", "Sifon", "Hvězdný věk: Objevování", true, stellarGoldFormula)
    )

    fun byId(id: String): FoeBuilding =
        allBuildings.firstOrNull { it.id == id } ?: allBuildings.first { it.id == "arc" }

    private val accentMap = mapOf(
        'á' to 'a', 'à' to 'a', 'â' to 'a', 'ä' to 'a', 'ã' to 'a', 'å' to 'a',
        'č' to 'c', 'ç' to 'c', 'ć' to 'c',
        'ď' to 'd',
        'é' to 'e', 'ě' to 'e', 'è' to 'e', 'ê' to 'e', 'ë' to 'e', 'ę' to 'e',
        'í' to 'i', 'ì' to 'i', 'î' to 'i', 'ï' to 'i',
        'ľ' to 'l', 'ĺ' to 'l', 'ł' to 'l',
        'ň' to 'n', 'ñ' to 'n', 'ń' to 'n',
        'ó' to 'o', 'ò' to 'o', 'ô' to 'o', 'ö' to 'o', 'õ' to 'o',
        'ř' to 'r', 'ŕ' to 'r',
        'š' to 's', 'ś' to 's',
        'ť' to 't',
        'ú' to 'u', 'ů' to 'u', 'ù' to 'u', 'û' to 'u', 'ü' to 'u',
        'ý' to 'y', 'ÿ' to 'y',
        'ž' to 'z', 'ź' to 'z', 'ż' to 'z'
    )

    fun normalizeForMatch(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw.lowercase()) {
            val mapped = accentMap[ch] ?: ch
            if (mapped in 'a'..'z' || mapped in '0'..'9' || mapped == ' ') {
                sb.append(mapped)
            } else {
                sb.append(' ')
            }
        }
        return sb.toString().trim().replace(Regex("\\s+"), " ")
    }

    fun matchFromScreenTitle(rawTitle: String): Pair<FoeBuilding?, PrestigeTier?> {
        val norm = normalizeForMatch(rawTitle)
        if (norm.isBlank()) return null to null

        val detectedTier: PrestigeTier? = when {
            norm.contains("zlat") || norm.contains("gold") -> PrestigeTier.GOLD
            norm.contains("meden") || norm.contains("copper") -> PrestigeTier.COPPER
            else -> null
        }

        val cleaned = norm
            .replace("zlate", "")
            .replace("zlata", "")
            .replace("zlaty", "")
            .replace("medene", "")
            .replace("medena", "")
            .replace("medeny", "")
            .replace("gold", "")
            .replace("copper", "")
            .trim()
            .replace(Regex("\\s+"), " ")

        if (cleaned.isBlank()) return null to detectedTier

        for (b in allBuildings) {
            val candidates = listOf(b.nameCs, b.nameEn) + b.aliases
            if (candidates.any { normalizeForMatch(it) == cleaned }) {
                return b to detectedTier
            }
        }

        val bestContains = allBuildings
            .mapNotNull { b ->
                val candidates = listOf(b.nameCs, b.nameEn) + b.aliases
                val bestLen = candidates.mapNotNull { cand ->
                    val c = normalizeForMatch(cand)
                    if (c.length >= 3 && (cleaned.contains(c) || c.contains(cleaned))) {
                        kotlin.math.min(c.length, cleaned.length)
                    } else {
                        null
                    }
                }.maxOrNull()
                if (bestLen != null) b to bestLen else null
            }
            .maxByOrNull { it.second }
            ?.first

        return bestContains to detectedTier
    }
}
