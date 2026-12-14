package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.EnumMap;
import java.util.Map;

import org.junit.Test;

import moze_intel.projecte.integration.gt.PePetrochemicalTables.Fluid;
import moze_intel.projecte.integration.gt.PePetrochemicalTables.Item;
import moze_intel.projecte.integration.gt.PePetrochemicalTables.Recipe;

/**
 * 石化模块的四件事：十五条配方的每一个数、时长与润滑油两个换算方法、三档仲裁与"附录三条角色"的位序、注册的幂等。
 *
 * <p><b>为什么这里全是字符串与原始类型。</b>本仓库的 JUnit JVM 里没有 Forge 的注册表：让 {@code Materials} /
 * {@code OrePrefixes} 做静态初始化，或者构造 {@code FluidStack} / {@code ItemStack}，都会在跑到断言之前失败
 * （见 {@code PeHotIngotConversionTest:22-27} 与那里引用的记录）。所以被测的是
 * {@link PePetrochemicalTables} 的数据、{@link PePetrochemical#durationTicks} 的算术、
 * {@link PePetrochemical#arbitrate} 的仲裁与 {@link PePetrochemical#pe$registerOnce} 的交付次数；游戏内那一层
 * （把材质键解析成 {@code Materials}、把表建出来、把行交给 GT）只能在游戏里验，本文件不假装覆盖了它。</p>
 */
public class PePetrochemicalTest {

    private static final HatchRole DARK = HatchRole.PETROCHEM_DARK_MATTER;
    private static final HatchRole RED = HatchRole.PETROCHEM_RED_MATTER;
    private static final HatchRole GALACTIC = HatchRole.PETROCHEM_PAN_GALACTIC;

    /**
     * 一张表的六条（五条油料 + 第六条木化），缺一条或条数不对都在这里炸，后面的逐条断言才有意义。
     *
     * <p>第六条的输入量不是升数而是原木个数，所以"有输入"这一条要按行类型分开问：油料行 {@code litres > 0}、木化行
     * {@code logs > 0}；两者都靠 {@link Recipe#inputAmount()} 归一。</p>
     */
    @Test public void everyModuleTableHasExactlySixRows() {
        for (HatchRole role : PePetrochemicalTables.roles()) {
            final Recipe[] rows = PePetrochemicalTables.forRole(role);
            assertEquals(role + " must have exactly six rows", 6, rows.length);
            for (int i = 0; i < rows.length; i++) {
                assertTrue(role + " row " + i + " has no fluid", rows[i].fluids.length > 0);
                assertTrue(role + " row " + i + " has no item", rows[i].items.length > 0);
                assertTrue(role + " row " + i + " has an input amount", rows[i].inputAmount() > 0);
            }
            // 前五条是油料行、第六条是木化行——顺序是 NEI 上看到的顺序，也是"新行只追加在末尾"。
            for (int i = 0; i < 5; i++) {
                assertFalse(role + " row " + i + " must be an oil row", rows[i].isWood());
                assertEquals(role + " row " + i + " litres", rows[i].litres, rows[i].inputAmount());
            }
            assertTrue(role + " row 5 must be the wood row", rows[5].isWood());
            assertEquals(role + " row 5 logs", rows[5].logs, rows[5].inputAmount());
            assertEquals(role + " row 5 ore dict", "logWood", rows[5].oreDictInput);
            assertNull(role + " row 5 must have no fluid input", rows[5].input);
            assertEquals(role + " row 5 may not produce lubricant", 0, rows[5].lubricantPerKilolitre);
        }
        assertEquals(3, PePetrochemicalTables.roles().length);
    }

    /** 表与角色一一对应：别的角色没有表，三个石化角色各有各的表。 */
    @Test public void tablesBelongToTheirRoleOnly() {
        assertEquals(DARK, PePetrochemicalTables.roles()[0]);
        assertEquals(RED, PePetrochemicalTables.roles()[1]);
        assertEquals(GALACTIC, PePetrochemicalTables.roles()[2]);
        assertNull(PePetrochemicalTables.forRole(HatchRole.ME_OUTPUT_BUS));
        assertNull(PePetrochemicalTables.forRole(HatchRole.ME_OUTPUT_HATCH));
        assertNull(PePetrochemicalTables.forRole(null));
        assertTrue(PePetrochemicalTables.forRole(DARK) != PePetrochemicalTables.forRole(RED));
    }

    /** 暗物质表：输入、升数、系数、五个流体、一个物品，五条逐条断言。 */
    @Test public void darkMatterRowsCarryTheirExactNumbers() {
        final Recipe[] rows = PePetrochemicalTables.forRole(DARK);
        assertEquals(6, rows.length);

        assertEquals("Oil", rows[0].input);
        assertEquals(48_000, rows[0].litres);
        assertEquals(64, rows[0].ticksPerKilolitre);
        assertFluids(rows[0], "LightFuel", 48_000, "Naphtha", 19_200, "HeavyFuel", 14_400, "Gas", 57_600,
            "NaphthenicAcid", 720);
        assertItems(rows[0], "dust", "Sulfur", 11);

        assertEquals("OilMedium", rows[1].input);
        assertEquals(60_000, rows[1].litres);
        assertEquals(32, rows[1].ticksPerKilolitre);
        assertFluids(rows[1], "LightFuel", 30_000, "Naphtha", 90_000, "HeavyFuel", 6_000, "Gas", 36_000,
            "NaphthenicAcid", 750);
        assertItems(rows[1], "dust", "Sulfur", 13);

        assertEquals("OilLight", rows[2].input);
        assertEquals(800_000, rows[2].litres);
        assertEquals(21, rows[2].ticksPerKilolitre);
        assertFluids(rows[2], "LightFuel", 104_000, "Naphtha", 160_000, "HeavyFuel", 56_000, "Gas", 1_280_000,
            "NaphthenicAcid", 12_000);
        assertItems(rows[2], "dust", "Sulfur", 109);

        assertEquals("OilHeavy", rows[3].input);
        assertEquals(80_000, rows[3].litres);
        assertEquals(100, rows[3].ticksPerKilolitre);
        assertFluids(rows[3], "LightFuel", 36_000, "Naphtha", 12_000, "HeavyFuel", 80_000, "Gas", 48_000,
            "NaphthenicAcid", 4_000);
        assertItems(rows[3], "dust", "Sulfur", 17);

        assertEquals("OilExtraHeavy", rows[4].input);
        assertEquals(160_000, rows[4].litres);
        assertEquals(150, rows[4].ticksPerKilolitre);
        assertFluids(rows[4], "LightFuel", 108_000, "Naphtha", 36_000, "HeavyFuel", 240_000, "Gas", 144_000,
            "NaphthenicAcid", 12_000);
        assertItems(rows[4], "dust", "Sulfur", 51);
    }

    /** 红物质表：第一条 14 个流体（没有环烷酸），其余 15 个，每条 2 个物品。 */
    @Test public void redMatterRowsCarryTheirExactNumbers() {
        final Recipe[] rows = PePetrochemicalTables.forRole(RED);
        assertEquals(6, rows.length);

        assertEquals("Oil", rows[0].input);
        assertEquals(323_000, rows[0].litres);
        assertEquals(64, rows[0].ticksPerKilolitre);
        assertFluids(rows[0], "Toluene", 21_231, "Benzene", 77_623, "Phenol", 5_107, "Butene", 26_019, "Butadiene",
            27_317, "Octane", 10_454, "Butane", 94_311, "Propane", 179_923, "Propene", 87_665, "Ethane", 251_312,
            "Ethylene", 121_533, "Methane", 689_700, "Hydrogen", 549_245, "Helium", 43_293);
        assertItems(rows[0], "dustTiny", "Carbon", 828, "dust", "Sulfur", 74);

        assertEquals("OilMedium", rows[1].input);
        assertEquals(646_000, rows[1].litres);
        assertEquals(32, rows[1].ticksPerKilolitre);
        assertFluids(rows[1], "Toluene", 34_148, "Benzene", 133_919, "Phenol", 4_734, "Butene", 55_128, "Butadiene",
            71_133, "Octane", 11_598, "Butane", 256_762, "Propane", 415_022, "Propene", 219_533, "Ethane", 592_329,
            "Ethylene", 273_613, "Methane", 1_118_196, "Hydrogen", 549_245, "Helium", 43_293, "NaphthenicAcid", 16_154);
        assertItems(rows[1], "dustTiny", "Carbon", 1_567, "dust", "Sulfur", 140);

        assertEquals("OilLight", rows[2].input);
        assertEquals(1_292_000, rows[2].litres);
        assertEquals(21, rows[2].ticksPerKilolitre);
        assertFluids(rows[2], "Toluene", 18_200, "Benzene", 63_168, "Phenol", 4_587, "Butene", 22_074, "Butadiene",
            25_841, "Octane", 6_067, "Butane", 93_879, "Propane", 157_701, "Propene", 101_837, "Ethane", 242_178,
            "Ethylene", 289_540, "Methane", 2_338_192, "Hydrogen", 2_929_304, "Helium", 230_898, "NaphthenicAcid",
            19_385);
        assertItems(rows[2], "dustTiny", "Carbon", 1_588, "dust", "Sulfur", 176);

        assertEquals("OilHeavy", rows[3].input);
        assertEquals(1_292_000, rows[3].litres);
        assertEquals(100, rows[3].ticksPerKilolitre);
        assertFluids(rows[3], "Toluene", 136_952, "Benzene", 372_228, "Phenol", 56_677, "Butene", 90_594, "Butadiene",
            86_215, "Octane", 27_487, "Butane", 347_043, "Propane", 562_826, "Propene", 257_479, "Ethane", 721_852,
            "Ethylene", 339_587, "Methane", 1_672_237, "Hydrogen", 1_098_489, "Helium", 86_587, "NaphthenicAcid",
            64_617);
        assertItems(rows[3], "dustTiny", "Carbon", 2_815, "dust", "Sulfur", 274);

        assertEquals("OilExtraHeavy", rows[4].input);
        assertEquals(2_584_000, rows[4].litres);
        assertEquals(150, rows[4].ticksPerKilolitre);
        assertFluids(rows[4], "Toluene", 410_856, "Benzene", 1_116_684, "Phenol", 170_031, "Butene", 271_782,
            "Butadiene", 258_645, "Octane", 82_461, "Butane", 1_041_129, "Propane", 1_688_478, "Propene", 772_437,
            "Ethane", 2_165_556, "Ethylene", 1_018_761, "Methane", 5_016_711, "Hydrogen", 3_295_467, "Helium",
            259_761, "NaphthenicAcid", 193_851);
        assertItems(rows[4], "dustTiny", "Carbon", 8_445, "dust", "Sulfur", 822);
    }

    /** 泛银河表：每条 15 个流体 + 2 个物品，这一张也是全部十五行里量级最大的。 */
    @Test public void panGalacticRowsCarryTheirExactNumbers() {
        final Recipe[] rows = PePetrochemicalTables.forRole(GALACTIC);
        assertEquals(6, rows.length);

        assertEquals("Oil", rows[0].input);
        assertEquals(1_640_000, rows[0].litres);
        assertEquals(64, rows[0].ticksPerKilolitre);
        assertFluids(rows[0], "Toluene", 1_026_370, "Benzene", 3_637_850, "Phenol", 219_500, "Butene", 1_240_870,
            "Butadiene", 1_378_685, "Octane", 416_330, "Butane", 4_820_925, "Propane", 8_718_544, "Propene", 4_305_000,
            "Ethane", 12_139_001, "Ethylene", 5_487_400, "Methane", 26_601_825, "Hydrogen", 16_728_000, "Helium",
            1_318_560, "NaphthenicAcid", 24_600);
        assertItems(rows[0], "dustTiny", "Carbon", 36_649, "dust", "Sulfur", 376);

        assertEquals("OilMedium", rows[1].input);
        assertEquals(6_560_000, rows[1].litres);
        assertEquals(32, rows[1].ticksPerKilolitre);
        assertFluids(rows[1], "Toluene", 3_172_950, "Benzene", 11_816_750, "Phenol", 502_500, "Butene", 4_612_850,
            "Butadiene", 5_816_975, "Octane", 1_019_150, "Butane", 20_929_375, "Propane", 34_231_680, "Propene",
            17_815_320, "Ethane", 48_419_715, "Ethylene", 21_456_600, "Methane", 83_470_875, "Hydrogen", 33_456_000,
            "Helium", 2_637_120, "NaphthenicAcid", 164_000);
        assertItems(rows[1], "dustTiny", "Carbon", 127_283, "dust", "Sulfur", 1_421);

        assertEquals("OilLight", rows[2].input);
        assertEquals(13_120_000, rows[2].litres);
        assertEquals(21, rows[2].ticksPerKilolitre);
        assertFluids(rows[2], "Toluene", 1_706_950, "Benzene", 5_853_150, "Phenol", 378_500, "Butene", 2_035_010,
            "Butadiene", 2_393_895, "Octane", 539_070, "Butane", 8_605_175, "Propane", 14_540_032, "Propene", 8_657_560,
            "Ethane", 21_557_883, "Ethylene", 20_287_000, "Methane", 150_899_475, "Hydrogen", 178_432_000, "Helium",
            14_064_640, "NaphthenicAcid", 196_800);
        assertItems(rows[2], "dustTiny", "Carbon", 114_251, "dust", "Sulfur", 1_788);

        assertEquals("OilHeavy", rows[3].input);
        assertEquals(13_120_000, rows[3].litres);
        assertEquals(100, rows[3].ticksPerKilolitre);
        assertFluids(rows[3], "Toluene", 12_694_610, "Benzene", 37_273_050, "Phenol", 3_983_500, "Butene", 10_472_710,
            "Butadiene", 11_023_605, "Octane", 2_988_090, "Butane", 40_879_525, "Propane", 69_428_032, "Propene",
            32_978_760, "Ethane", 92_323_313, "Ethylene", 39_197_000, "Methane", 161_959_225, "Hydrogen", 66_912_000,
            "Helium", 5_274_240, "NaphthenicAcid", 656_000);
        assertItems(rows[3], "dustTiny", "Carbon", 296_801, "dust", "Sulfur", 2_788);

        assertEquals("OilExtraHeavy", rows[4].input);
        assertEquals(26_240_000, rows[4].litres);
        assertEquals(150, rows[4].ticksPerKilolitre);
        assertFluids(rows[4], "Toluene", 38_083_830, "Benzene", 111_819_150, "Phenol", 11_950_500, "Butene",
            31_418_130, "Butadiene", 33_070_815, "Octane", 8_964_270, "Butane", 122_638_575, "Propane", 208_284_096,
            "Propene", 98_936_280, "Ethane", 276_969_939, "Ethylene", 117_591_000, "Methane", 485_877_675, "Hydrogen",
            200_736_000, "Helium", 15_822_720, "NaphthenicAcid", 1_968_000);
        assertItems(rows[4], "dustTiny", "Carbon", 890_403, "dust", "Sulfur", 8_364);
    }

    /**
     * 三条木化行：原木数、17 个流体、1 个物品，逐个断言——数值只来自任务书，不做任何二次换算。
     *
     * <p><b>三个二甲苯的材质键是 GT 的 aName，不是 lang 键。</b>{@code MATERIALS_MAP} 的键是
     * {@code Materials#mName}（{@code Materials.java:1143-1144}），而 {@code mName} 在
     * {@code MaterialBuilder} 里由"默认本地名去掉空格与连字符"生成（{@code MaterialBuilder.java:41-47}）：邻二甲苯
     * 另写了 {@code setName("Dimethylbenzene")}（{@code MaterialsInit1.java:846}），间/对二甲苯只有默认本地名
     * {@code "1,3-Dimethylbenzene"} / {@code "1,4-Dimethylbenzene"}（{@code MaterialsKevlar.java:438} / {@code :447}），
     * 所以键是 {@code 1,3Dimethylbenzene} / {@code 1,4Dimethylbenzene}——逗号留着、连字符去掉、D 是大写。lang 键是
     * {@code mName.toLowerCase()}（{@code Materials.java:2844}），才是 {@code 1,3dimethylbenzene} 那个小写形式；
     * 拿 lang 键去 {@code Materials.get} 是查不到的，这两件事在这条测试里分开断言（见
     * {@link #theXyleneKeysAreTheGtMaterialNamesBehindTheirLowerCasedLangKeys()}）。</p>
     */
    @Test public void woodRowsCarryTheirExactNumbers() {
        final Recipe[] dark = PePetrochemicalTables.forRole(DARK);
        assertEquals("logWood", dark[5].oreDictInput);
        assertEquals(24, dark[5].logs);
        assertFluids(dark[5], "AceticAcid", 240, "MethylAcetate", 24, "Methanol", 720, "Ethanol", 24, "Acetone", 120,
            "CarbonDioxide", 585, "CarbonMonoxide", 360, "Methane", 195, "Hydrogen", 180, "Ethylene", 180, "Benzene",
            600, "Toluene", 150, "Phenol", 150, "Dimethylbenzene", 275, "1,3Dimethylbenzene", 275,
            "1,4Dimethylbenzene", 275, "Creosote", 375);
        assertItems(dark[5], "dustSmall", "Charcoal", 6);

        final Recipe[] red = PePetrochemicalTables.forRole(RED);
        assertEquals(2_000, red[5].logs);
        assertFluids(red[5], "AceticAcid", 24_000, "MethylAcetate", 2_400, "Methanol", 72_000, "Ethanol", 2_400,
            "Acetone", 12_000, "CarbonDioxide", 58_500, "CarbonMonoxide", 36_000, "Methane", 19_500, "Hydrogen", 18_000,
            "Ethylene", 18_000, "Benzene", 60_000, "Toluene", 15_000, "Phenol", 15_000, "Dimethylbenzene", 27_500,
            "1,3Dimethylbenzene", 27_500, "1,4Dimethylbenzene", 27_500, "Creosote", 37_500);
        assertItems(red[5], "dustSmall", "Charcoal", 600);

        final Recipe[] galactic = PePetrochemicalTables.forRole(GALACTIC);
        assertEquals(160_000, galactic[5].logs);
        assertFluids(galactic[5], "AceticAcid", 2_400_000, "MethylAcetate", 240_000, "Methanol", 7_200_000,
            "Ethanol", 240_000, "Acetone", 1_200_000, "CarbonDioxide", 5_850_000, "CarbonMonoxide", 3_600_000, "Methane",
            1_950_000, "Hydrogen", 1_800_000, "Ethylene", 1_800_000, "Benzene", 6_000_000, "Toluene", 1_500_000,
            "Phenol", 1_500_000, "Dimethylbenzene", 2_750_000, "1,3Dimethylbenzene", 2_750_000,
            "1,4Dimethylbenzene", 2_750_000, "Creosote", 3_750_000);
        assertItems(galactic[5], "dustSmall", "Charcoal", 60_000);

        // 三条木化行是"同一张表按 100 与 10000 放大"：流体与物品逐字段都成同一比例，原木数也成同一比例。
        for (int i = 0; i < dark[5].fluids.length; i++) {
            assertEquals("red wood fluid " + i, dark[5].fluids[i].material, red[5].fluids[i].material);
            assertEquals("red wood fluid " + i, dark[5].fluids[i].millibuckets * 100, red[5].fluids[i].millibuckets);
            assertEquals("galactic wood fluid " + i, dark[5].fluids[i].material, galactic[5].fluids[i].material);
            assertEquals("galactic wood fluid " + i, dark[5].fluids[i].millibuckets * 10_000,
                galactic[5].fluids[i].millibuckets);
        }
        assertEquals(17, dark[5].fluids.length);
        assertEquals(8, PePetrochemical.woodDurationTicks(dark[5].logs));
        assertEquals(625, PePetrochemical.woodDurationTicks(red[5].logs));
        assertEquals(50_000, PePetrochemical.woodDurationTicks(galactic[5].logs));
    }

    /** 时长换算：四档系数 × 三档体量的九个已知值，再加"向上取整"的四个边界。 */
    @Test public void durationIsKilolitresTimesRateRoundedUp() {
        // 石油 64 t/kL，三档：暗物质、红物质、泛银河的第一条。
        assertEquals(3_072, PePetrochemical.durationTicks(48_000, 64));
        assertEquals(20_672, PePetrochemical.durationTicks(323_000, 64));
        assertEquals(104_960, PePetrochemical.durationTicks(1_640_000, 64));
        // 原油 32 t/kL。
        assertEquals(1_920, PePetrochemical.durationTicks(60_000, 32));
        assertEquals(20_672, PePetrochemical.durationTicks(646_000, 32));
        assertEquals(209_920, PePetrochemical.durationTicks(6_560_000, 32));
        // 轻油 21 t/kL。
        assertEquals(16_800, PePetrochemical.durationTicks(800_000, 21));
        assertEquals(27_132, PePetrochemical.durationTicks(1_292_000, 21));
        assertEquals(275_520, PePetrochemical.durationTicks(13_120_000, 21));
        // 重油 100 t/kL。
        assertEquals(8_000, PePetrochemical.durationTicks(80_000, 100));
        assertEquals(129_200, PePetrochemical.durationTicks(1_292_000, 100));
        assertEquals(1_312_000, PePetrochemical.durationTicks(13_120_000, 100));
        // 向上取整：1500 L × 21 = 31.5 t -> 32；1 L × 100 = 0.1 t -> 1；999 L × 1 -> 1；1001 L × 1 -> 2；整千不取整。
        assertEquals(32, PePetrochemical.durationTicks(1_500, 21));
        assertEquals(1, PePetrochemical.durationTicks(1, 100));
        assertEquals(1, PePetrochemical.durationTicks(999, 1));
        assertEquals(2, PePetrochemical.durationTicks(1_001, 1));
        assertEquals(1, PePetrochemical.durationTicks(1_000, 1));
        // 非正数没有时长；钳位分支对现有一切输入都不可达。
        assertEquals(0, PePetrochemical.durationTicks(0, 64));
        assertEquals(0, PePetrochemical.durationTicks(-1, 64));
        assertEquals(0, PePetrochemical.durationTicks(1_000, 0));
        assertEquals(Integer.MAX_VALUE, PePetrochemical.durationTicks(Long.MAX_VALUE, 100));
    }

    /**
     * 木化行的时长换算：<b>ceil(原木数 × 5 ÷ 16)</b>，三个真实值 + 六个上取整边界 + 两个钳位。
     *
     * <p>这一条是"全仓库唯一实现点"的正面证据：24 / 2000 / 160000 三个数直接问
     * {@link PePetrochemical#woodDurationTicks(long)}，16 与 17 两个相邻值把 {@code 16 → 5}、{@code 17 → 6} 的进位点
     * 钉死（{@code 16 × 5 ÷ 16 = 5} 整除、{@code 17 × 5 ÷ 16 = 5.3125} 进到 6）。</p>
     */
    @Test public void woodDurationIsLogsTimesFiveOverSixteenRoundedUp() {
        assertEquals(8, PePetrochemical.woodDurationTicks(24));
        assertEquals(625, PePetrochemical.woodDurationTicks(2_000));
        assertEquals(50_000, PePetrochemical.woodDurationTicks(160_000));
        // 上取整的边界：1 → 0.3125 → 1；16 → 5（整除不多算）；17 → 5.3125 → 6；32 → 10；48 → 15。
        assertEquals(1, PePetrochemical.woodDurationTicks(1));
        assertEquals(5, PePetrochemical.woodDurationTicks(16));
        assertEquals(6, PePetrochemical.woodDurationTicks(17));
        assertEquals(10, PePetrochemical.woodDurationTicks(32));
        assertEquals(15, PePetrochemical.woodDurationTicks(48));
        // 非正数没有时长；上限钳在 int 而不是回绕（与 durationTicks 同一口径）。
        assertEquals(0, PePetrochemical.woodDurationTicks(0));
        assertEquals(0, PePetrochemical.woodDurationTicks(-1));
        assertEquals(Integer.MAX_VALUE, PePetrochemical.woodDurationTicks(Long.MAX_VALUE));
        // 换算的两个常数记在表一侧，算术只在上面的方法里。
        assertEquals("logWood", PePetrochemicalTables.WOOD_ORE_DICT);
        assertEquals(16, PePetrochemicalTables.WOOD_LOGS_PER_UNIT);
        assertEquals(5, PePetrochemicalTables.WOOD_TICKS_PER_UNIT);
    }

    /**
     * 三个二甲苯的键就是 GT 的 aName：{@code Dimethylbenzene} / {@code 1,3Dimethylbenzene} / {@code 1,4Dimethylbenzene}。
     *
     * <p><b>为什么这里只断字符串。</b>测试 JVM 里没有 Forge 的材质注册表（见类注释），{@code Materials.get} 跑不起来；
     * 所以钉住的是"表里的键与 GT 源码里的 aName 逐字相同"这件事，依据写在
     * {@link #woodRowsCarryTheirExactNumbers()} 的注释里：{@code MaterialBuilder.java:41-47} 去掉空格与连字符、
     * {@code MaterialsInit1.java:846} 给邻二甲苯改名、{@code MaterialsKevlar.java:438} / {@code :447} 给间/对二甲苯
     * 只有默认本地名，{@code Materials.java:2844} 才把 lang 键小写化。小写形式在这条测试里单独断言一次，防的是把它们
     * 当材质键抄进表——那种错在游戏内只表现为这一条流体静默消失。</p>
     */
    @Test public void theXyleneKeysAreTheGtMaterialNamesBehindTheirLowerCasedLangKeys() {
        final Recipe[] wood = PePetrochemicalTables.forRole(DARK);
        final Recipe row = wood[5];
        // 三条二甲苯在表里的位置与逐字内容（第 14 / 15 / 16 条流体，0 基）。
        assertEquals("Dimethylbenzene", row.fluids[13].material);
        assertEquals("1,3Dimethylbenzene", row.fluids[14].material);
        assertEquals("1,4Dimethylbenzene", row.fluids[15].material);
        // lang 键是小写的 mName，与材质键不是同一个字符串：表里绝不能是小写形式。
        assertEquals("dimethylbenzene", "Dimethylbenzene".toLowerCase());
        assertEquals("1,3dimethylbenzene", "1,3Dimethylbenzene".toLowerCase());
        assertEquals("1,4dimethylbenzene", "1,4Dimethylbenzene".toLowerCase());
        for (HatchRole role : PePetrochemicalTables.roles()) {
            for (Fluid fluid : PePetrochemicalTables.forRole(role)[5].fluids) {
                assertFalse(role + " must not carry a lower-cased lang key instead of the material name",
                    fluid.material.equals(fluid.material.toLowerCase()));
            }
        }
        // 木炭与杂酚油同理：键就是 Materials 的名字。
        assertEquals("Charcoal", row.items[0].material);
        assertEquals("dustSmall", row.items[0].prefix);
        assertEquals("Creosote", row.fluids[16].material);
    }

    /** 十五条油料行的时长都由那一个方法算出来，且都落在 GT 的 int 时长里（第六条木化行走 woodDurationTicks）。 */
    @Test public void everyRowDurationComesFromTheSingleConversion() {
        final long[] expected = new long[] { 3_072, 1_920, 16_800, 8_000, 24_000, // 暗物质
            20_672, 20_672, 27_132, 129_200, 387_600, // 红物质
            104_960, 209_920, 275_520, 1_312_000, 3_936_000 }; // 泛银河
        final long[] woodExpected = new long[] { 8, 625, 50_000 };
        int index = 0;
        int woodIndex = 0;
        for (HatchRole role : PePetrochemicalTables.roles()) {
            for (Recipe row : PePetrochemicalTables.forRole(role)) {
                if (row.isWood()) {
                    final int ticks = PePetrochemical.woodDurationTicks(row.logs);
                    assertEquals(role + " " + row.label(), (int) woodExpected[woodIndex], ticks);
                    assertTrue(ticks > 0 && ticks < Integer.MAX_VALUE);
                    woodIndex++;
                    continue;
                }
                final int ticks = PePetrochemical.durationTicks(row.litres, row.ticksPerKilolitre);
                assertEquals(role + " " + row.input, (int) expected[index], ticks);
                assertTrue(ticks > 0 && ticks < Integer.MAX_VALUE);
                index++;
            }
        }
        assertEquals(15, index);
        assertEquals(3, woodIndex);
    }

    /** 三档仲裁：只有暗、只有红、只有天界、三者都有、暗 + 红、都没有。 */
    @Test public void arbitrationPrefersGalacticThenRedThenDark() {
        assertNull(PePetrochemical.arbitrate(false, false, false));
        assertEquals(DARK, PePetrochemical.arbitrate(true, false, false));
        assertEquals(RED, PePetrochemical.arbitrate(false, true, false));
        assertEquals(GALACTIC, PePetrochemical.arbitrate(false, false, true));
        assertEquals(GALACTIC, PePetrochemical.arbitrate(true, false, true));
        assertEquals(GALACTIC, PePetrochemical.arbitrate(false, true, true));
        assertEquals(GALACTIC, PePetrochemical.arbitrate(true, true, true));
        assertEquals(RED, PePetrochemical.arbitrate(true, true, false));
    }

    /** 注册只交一次：十八行、每张表六条，第二次调用一行都不交。 */
    @Test public void registrationDeliversEveryRowExactlyOnce() {
        final Map<HatchRole, Integer> counts = new EnumMap<>(HatchRole.class);
        final PePetrochemical.PeRecipeSink counter = (role, recipe) -> counts.merge(role, 1, Integer::sum);

        assertTrue(PePetrochemical.pe$registerOnce(counter));
        assertEquals(Integer.valueOf(6), counts.get(DARK));
        assertEquals(Integer.valueOf(6), counts.get(RED));
        assertEquals(Integer.valueOf(6), counts.get(GALACTIC));
        assertEquals(3, counts.size());

        assertFalse(PePetrochemical.pe$registerOnce(counter));
        assertEquals(Integer.valueOf(6), counts.get(DARK));
        assertEquals(Integer.valueOf(6), counts.get(RED));
        assertEquals(Integer.valueOf(6), counts.get(GALACTIC));
        assertEquals(3, counts.size());
        assertFalse(PePetrochemical.pe$registerOnce(null));
    }

    /**
     * 新行只追加在末尾：石化 33/34/35，其后是核反应堆 36/37/38、BloodMagic 39/40/41/42，再其后是 Botania 八行
     * 43..50（行号 44..51），其后是神秘时代五行 51..55（行号 52..56）与 PCB 一行 56，末尾是蜜蜂两行 57/58（行号
     * 58/59）与连续统化一行 59（行号 60），既有 0..42 一位不动；表名与文案键是纯文本。
     * 组网一行 66（行号 67）追加在末尾（60..65 那六行本段未逐行列出）。
     * Botania 那一波的逐行契约在 {@link PeBotaniaRoleTableTest}，神秘时代五行在 {@link PeThaumcraftRoleTableTest}，
     * 这里只钉位序。
     */
    @Test public void newRowsAreAppendedAndNothingMoved() {
        assertEquals(67, HatchRole.values().length);
        assertEquals(32, HatchRole.QUANTUM_BEAM_OBSERVER.ordinal());
        assertEquals(33, DARK.ordinal());
        assertEquals(34, RED.ordinal());
        assertEquals(35, GALACTIC.ordinal());
        assertEquals(DARK, HatchRole.byIndex(33));
        assertEquals(RED, HatchRole.byIndex(34));
        assertEquals(GALACTIC, HatchRole.byIndex(35));
        // 石化三行之后又追加了核反应堆三兄弟，表尾随之后移："追加在末尾"这条检查跟着走到新的表尾。
        assertEquals(36, HatchRole.SELF_CONTROL_REACTOR.ordinal());
        assertEquals(37, HatchRole.MOX_REACTOR_DREAM.ordinal());
        assertEquals(38, HatchRole.PHONON_CIRCULATION.ordinal());
        assertEquals(HatchRole.SELF_CONTROL_REACTOR, HatchRole.byIndex(36));
        assertEquals(HatchRole.MOX_REACTOR_DREAM, HatchRole.byIndex(37));
        assertEquals(HatchRole.PHONON_CIRCULATION, HatchRole.byIndex(38));
        // 核反应堆三兄弟之后又追加了 BloodMagic 四行，表尾再次后移："追加在末尾"这条检查跟着走到新的表尾。
        assertEquals(39, HatchRole.BLOOD_TIDE_DARK_MATTER.ordinal());
        assertEquals(40, HatchRole.ALTAR_OVERCLOCK_RED_MATTER.ordinal());
        assertEquals(41, HatchRole.AMONK_HEART_PAN_GALACTIC.ordinal());
        assertEquals(42, HatchRole.STAR_CRUSHING_PAN_GALACTIC.ordinal());
        assertEquals(HatchRole.BLOOD_TIDE_DARK_MATTER, HatchRole.byIndex(39));
        assertEquals(HatchRole.ALTAR_OVERCLOCK_RED_MATTER, HatchRole.byIndex(40));
        assertEquals(HatchRole.AMONK_HEART_PAN_GALACTIC, HatchRole.byIndex(41));
        assertEquals(HatchRole.STAR_CRUSHING_PAN_GALACTIC, HatchRole.byIndex(42));
        // 表尾继续后移:神秘时代五行 51..55 之后是 PCB 一行 56，再之后是蜜蜂两行 57/58，最后由连续统化一行 59 收尾——
        // "追加在末尾"这条检查跟着走到现在的表尾，三行各按名字钉住，位序不是猜出来的。
        assertEquals(56, HatchRole.PCB_FACTORY.ordinal());
        assertEquals(57, HatchRole.BEE_EDEN_RED.ordinal());
        assertEquals(58, HatchRole.BEE_PARADISE_PAN.ordinal());
        assertEquals(59, HatchRole.CONTINUUM_MECHANICS.ordinal());
        assertEquals(HatchRole.PCB_FACTORY, HatchRole.byIndex(56));
        assertEquals(HatchRole.BEE_EDEN_RED, HatchRole.byIndex(57));
        assertEquals(HatchRole.BEE_PARADISE_PAN, HatchRole.byIndex(58));
        assertEquals(HatchRole.CONTINUUM_MECHANICS, HatchRole.byIndex(59));
        assertEquals("pe.gt.hatch.role.petrochem_dark_matter", DARK.langKey());
        assertEquals("pe.gt.hatch.role.petrochem_red_matter", RED.langKey());
        assertEquals("pe.gt.hatch.role.petrochem_pan_galactic", GALACTIC.langKey());
        assertEquals(HatchRole.Target.OUTPUT_BUS, DARK.target());
        assertEquals(HatchRole.Target.OUTPUT_BUS, RED.target());
        assertEquals(HatchRole.Target.OUTPUT_BUS, GALACTIC.target());
        assertTrue(DARK.implemented() && RED.implemented() && GALACTIC.implemented());
        // NEI 分类名就是 i18n 键，纯文本：三张表三个名字，都挂在 pe.recipe.petrochemical. 下面。
        assertEquals("pe.recipe.petrochemical.dark_matter", PePetrochemical.PE_MAP_DARK);
        assertEquals("pe.recipe.petrochemical.red_matter", PePetrochemical.PE_MAP_RED);
        assertEquals("pe.recipe.petrochemical.pan_galactic", PePetrochemical.PE_MAP_GALACTIC);
        // 未注册时 mapOf 只认这三个角色，别的角色没有表（这里不碰 GT：注册位在测试里始终是空的）。
        assertNull(PePetrochemical.mapOf(HatchRole.ME_OUTPUT_BUS));
        assertNull(PePetrochemical.mapOf(null));
    }

    // ---------------------------------------------------------------- 润滑油（每条配方的最后一个流体输出）

    /**
     * 十五条的润滑油量：<b>只由 {@link PePetrochemical#lubricantLitres(long, int)} 从输入量与表里的系数算出来</b>。
     *
     * <p>这一张表就是用户给的口径（暗物质每 kL 250 L、红物质 750 L、泛银河 4000 L，极重油那一条按 1.5 倍），
     * 逐个断言而不是抽查：换算只在一处，十二条时期就已经这么测了，多一条只是多一行预期值。</p>
     */
    @Test public void everyRowProducesItsLubricantAtTheRateOfItsTable() {
        final int[] expected = new int[] { 12_000, 15_000, 200_000, 20_000, 60_000, // 暗物质
            242_250, 484_500, 969_000, 969_000, 2_907_000, // 红物质
            6_560_000, 26_240_000, 52_480_000, 52_480_000, 157_440_000 }; // 泛银河
        int index = 0;
        for (HatchRole role : PePetrochemicalTables.roles()) {
            for (Recipe row : PePetrochemicalTables.forRole(role)) {
                final int lubricant = PePetrochemical.lubricantLitres(row.litres, row.lubricantPerKilolitre);
                if (row.isWood()) {
                    // 木化行不产润滑油：系数 0，换算回 0，流体产物表里因此没有那一条。
                    assertEquals(role + " wood row must not produce lubricant", 0, lubricant);
                    assertEquals(role + " wood row lubricant factor", 0, row.lubricantPerKilolitre);
                    continue;
                }
                assertEquals(role + " " + row.input + " lubricant", expected[index], lubricant);
                // 现有十五条都能整除：向下取整的分支只是给后来加的行兜底。
                assertEquals(role + " " + row.input + " must divide evenly by 1000", 0,
                    (row.litres * (long) row.lubricantPerKilolitre) % 1000L);
                assertTrue(role + " " + row.input + " lubricant positive", lubricant > 0);
                index++;
            }
        }
        assertEquals(15, index);
    }

    /** 表里只有三个系数（暗物质 250 / 红物质 750 / 泛银河 4000）与极重油那三个 1.5 倍值；润滑油不进 {@code fluids}。 */
    @Test public void theLubricantFactorsLiveInTheTableAndNowhereElse() {
        assertEquals(250, PePetrochemicalTables.DARK_LUBRICANT_PER_KILOLITRE);
        assertEquals(750, PePetrochemicalTables.RED_LUBRICANT_PER_KILOLITRE);
        assertEquals(4_000, PePetrochemicalTables.GALACTIC_LUBRICANT_PER_KILOLITRE);
        assertEquals(375, PePetrochemicalTables.DARK_EXTRA_HEAVY_LUBRICANT_PER_KILOLITRE);
        assertEquals(1_125, PePetrochemicalTables.RED_EXTRA_HEAVY_LUBRICANT_PER_KILOLITRE);
        assertEquals(6_000, PePetrochemicalTables.GALACTIC_EXTRA_HEAVY_LUBRICANT_PER_KILOLITRE);
        assertEquals(150, PePetrochemicalTables.OIL_EXTRA_HEAVY_TICKS_PER_KILOLITRE);
        assertEquals("Lubricant", PePetrochemical.PE_LUBRICANT);
        final int[] perTable = new int[] { PePetrochemicalTables.DARK_LUBRICANT_PER_KILOLITRE,
            PePetrochemicalTables.RED_LUBRICANT_PER_KILOLITRE,
            PePetrochemicalTables.GALACTIC_LUBRICANT_PER_KILOLITRE };
        final HatchRole[] roles = PePetrochemicalTables.roles();
        for (int r = 0; r < roles.length; r++) {
            for (Recipe row : PePetrochemicalTables.forRole(roles[r])) {
                final boolean extraHeavy = "OilExtraHeavy".equals(row.input);
                assertEquals(roles[r] + " " + row.input + " factor", row.isWood() ? 0
                    : extraHeavy ? perTable[r] * 3 / 2 : perTable[r], row.lubricantPerKilolitre);
                // 润滑油不是表里的一行：十五条的声明流体里一个 "Lubricant" 都没有，量只能由系数算。
                for (Fluid fluid : row.fluids) {
                    assertFalse(roles[r] + " " + row.input + " must not carry a lubricant row",
                        PePetrochemical.PE_LUBRICANT.equals(fluid.material));
                }
                assertEquals(roles[r] + " " + row.input + " fluid output count",
                    row.fluids.length + (row.lubricantPerKilolitre > 0 ? 1 : 0), row.fluidOutputCount());
            }
        }
    }

    /**
     * 每张表每条配方的真实流体产物条数（声明 + 润滑油）：暗物质 6；红物质 15 / 16 / 16 / 16 / 16；泛银河 16 × 5。
     *
     * <p>这是 {@link PePetrochemicalTables.Recipe#fluidOutputCount()} 的直接断言，也是 NEI 槽位表与溢出账本的输入：
     * 它必须等于"声明条数 + 1"，而不是另一份手抄的数字。</p>
     */
    @Test public void fluidOutputCountIsTheDeclaredCountPlusTheLubricant() {
        final String[] expected = new String[] { "6,6,6,6,6,17", "15,16,16,16,16,17", "16,16,16,16,16,17" };
        final HatchRole[] roles = PePetrochemicalTables.roles();
        assertEquals(expected.length, roles.length);
        for (int r = 0; r < roles.length; r++) {
            final Recipe[] rows = PePetrochemicalTables.forRole(roles[r]);
            final StringBuilder counts = new StringBuilder();
            for (int i = 0; i < rows.length; i++) {
                final int count = rows[i].fluidOutputCount();
                // 油料行是"声明条数 + 润滑油"，木化行是"声明条数 + 0"：17 条声明就报 17，不是 18。
                assertEquals(roles[r] + " row " + i + " = declared + the lubricant",
                    rows[i].fluids.length + (rows[i].lubricantPerKilolitre > 0 ? 1 : 0), count);
                if (i > 0) counts.append(',');
                counts.append(count);
            }
            assertEquals(roles[r] + " per-row fluid output counts", expected[r], counts.toString());
        }
        // 极重油那一条与同表的重油行同宽。
        assertEquals(6, pe$row(DARK, "OilExtraHeavy").fluidOutputCount());
        assertEquals(16, pe$row(RED, "OilExtraHeavy").fluidOutputCount());
        assertEquals(16, pe$row(GALACTIC, "OilExtraHeavy").fluidOutputCount());
        assertEquals(pe$row(RED, "OilHeavy").fluidOutputCount(), pe$row(RED, "OilExtraHeavy").fluidOutputCount());
        // 三条木化行都是 17：17 条声明 + 0 条润滑油，比最宽的油料行多一条。
        for (HatchRole role : PePetrochemicalTables.roles()) {
            final Recipe wood = PePetrochemicalTables.forRole(role)[5];
            assertEquals(role + " wood row declared fluids", 17, wood.fluids.length);
            assertEquals(role + " wood row fluid outputs", 17, wood.fluidOutputCount());
            assertEquals(role + " wood row equals its declaration", wood.fluids.length, wood.fluidOutputCount());
        }
    }

    /** 换算本身的取舍：乘除都是整数、除不尽时向下取整、非正数没有产物、上限钳在 int 而不是回绕。 */
    @Test public void lubricantIsKilolitresTimesRateRoundedDown() {
        // 整千的输入：直接是 千升数 × 系数。
        assertEquals(12_000, PePetrochemical.lubricantLitres(48_000, 250));
        assertEquals(969_000, PePetrochemical.lubricantLitres(1_292_000, 750));
        assertEquals(52_480_000, PePetrochemical.lubricantLitres(13_120_000, 4_000));
        // 向下取整：999 × 250 = 249.75 -> 249；1 × 4000 = 4；1 × 1 = 0.001 -> 0。
        assertEquals(249, PePetrochemical.lubricantLitres(999, 250));
        assertEquals(4, PePetrochemical.lubricantLitres(1, 4_000));
        assertEquals(0, PePetrochemical.lubricantLitres(1, 1));
        assertEquals(250, PePetrochemical.lubricantLitres(1_000, 250));
        assertEquals(1, PePetrochemical.lubricantLitres(1_001, 1));
        // 非正数没有产物；系数为 0 也一样（与 durationTicks 同一口径）。
        assertEquals(0, PePetrochemical.lubricantLitres(0, 250));
        assertEquals(0, PePetrochemical.lubricantLitres(-1, 250));
        assertEquals(0, PePetrochemical.lubricantLitres(1_000, 0));
        // 钳位分支：回绕会得到一个负数，这里宁可顶在天花板上（现有十五条都到不了）。
        assertEquals(Integer.MAX_VALUE, PePetrochemical.lubricantLitres(Long.MAX_VALUE, 4_000));
    }

    /**
     * 极重油那一行 = 重油那一行的 <b>3 倍产物 + 2 倍输入体积 + 1.5 倍系数</b>，逐字段比。
     *
     * <p>这就是"1 kL 极重油按 1.5 kL 重油计"的通分形式：{@code 2 kL 极重油 ≡ 3 kL 重油}，于是时长与润滑油量天然是
     * 重油那条的 3 倍，表里一个分数都不出现；这条断言把两行绑在一起，改一边而不改另一边会当场炸。</p>
     */
    @Test public void theExtraHeavyRowIsTheHeavyRowScaledByTwoAndThree() {
        for (HatchRole role : PePetrochemicalTables.roles()) {
            final Recipe heavy = pe$row(role, "OilHeavy");
            final Recipe extra = pe$row(role, "OilExtraHeavy");
            assertEquals(role + " litres", heavy.litres * 2, extra.litres);
            assertEquals(role + " ticksPerKilolitre", heavy.ticksPerKilolitre * 3 / 2, extra.ticksPerKilolitre);
            assertEquals(role + " lubricantPerKilolitre", heavy.lubricantPerKilolitre * 3 / 2,
                extra.lubricantPerKilolitre);
            assertEquals(role + " fluid count", heavy.fluids.length, extra.fluids.length);
            for (int i = 0; i < heavy.fluids.length; i++) {
                assertEquals(role + " fluid " + i + " material", heavy.fluids[i].material, extra.fluids[i].material);
                assertEquals(role + " fluid " + i + " amount", heavy.fluids[i].millibuckets * 3,
                    extra.fluids[i].millibuckets);
            }
            assertEquals(role + " item count", heavy.items.length, extra.items.length);
            for (int i = 0; i < heavy.items.length; i++) {
                assertEquals(role + " item " + i + " prefix", heavy.items[i].prefix, extra.items[i].prefix);
                assertEquals(role + " item " + i + " material", heavy.items[i].material, extra.items[i].material);
                assertEquals(role + " item " + i + " count", heavy.items[i].count * 3, extra.items[i].count);
            }
            // 两个换算方法上也是 3 倍：时长 3 倍、润滑油 3 倍。
            assertEquals(role + " duration", PePetrochemical.durationTicks(heavy.litres, heavy.ticksPerKilolitre) * 3,
                PePetrochemical.durationTicks(extra.litres, extra.ticksPerKilolitre));
            assertEquals(role + " lubricant",
                PePetrochemical.lubricantLitres(heavy.litres, heavy.lubricantPerKilolitre) * 3,
                PePetrochemical.lubricantLitres(extra.litres, extra.lubricantPerKilolitre));
        }
    }

    // ---------------------------------------------------------------- 解析后的流体条数（2026-XX 那次实测的回归）

    /**
     * 十条气体产物：丁烯、丁二烯、丁烷、丙烷、丙烯、乙烷、乙烯、甲烷、氢气、氦。
     *
     * <p>{@code Materials#getFluid} 对它们返回 {@code null}——GT 把 {@code GAS} 状态的流体写进 {@code mGas}
     * （{@code GTFluid.java:158-165}），只有 {@code getGas}（{@code Materials.java:3222-3225}）拿得到。所以这张名单
     * 就是"只问液态入口会丢掉的那十条"。</p>
     */
    private static final String[] PE_GASES = new String[] { "Butene", "Butadiene", "Butane", "Propane", "Propene",
        "Ethane", "Ethylene", "Methane", "Hydrogen", "Helium" };

    /** 只答液态入口：气体材质在这一侧没有流体，正是旧代码看到的那个世界。 */
    private static final PePetrochemical.PeFluidSource<String> PE_LIQUID_ONLY = new PePetrochemical.PeFluidSource<String>() {

        @Override
        public String liquid(String material, int millibuckets) {
            return pe$isGas(material) ? null : material + ":" + millibuckets;
        }

        @Override
        public String gas(String material, int millibuckets) {
            return null;
        }
    };

    /** 只答液态入口，但每一行都答得出：问一遍液态入口就够了的世界。 */
    private static final PePetrochemical.PeFluidSource<String> PE_LIQUID_ENTRANCE = new PePetrochemical.PeFluidSource<String>() {

        @Override
        public String liquid(String material, int millibuckets) {
            return material + ":" + millibuckets;
        }

        @Override
        public String gas(String material, int millibuckets) {
            return null;
        }
    };

    /** 只答气态入口：每一行都在气态这一侧，液态入口一个也拿不到——旧代码在这个 source 下会一条流体都解析不出来。 */
    private static final PePetrochemical.PeFluidSource<String> PE_GAS_ENTRANCE = new PePetrochemical.PeFluidSource<String>() {

        @Override
        public String liquid(String material, int millibuckets) {
            return null;
        }

        @Override
        public String gas(String material, int millibuckets) {
            return material + ":" + millibuckets;
        }
    };

    /** 与 GT 一致：液体走液态入口，气体走气态入口，两条路都通。 */
    private static final PePetrochemical.PeFluidSource<String> PE_GT_LIKE = new PePetrochemical.PeFluidSource<String>() {

        @Override
        public String liquid(String material, int millibuckets) {
            return pe$isGas(material) ? null : material + ":" + millibuckets;
        }

        @Override
        public String gas(String material, int millibuckets) {
            return pe$isGas(material) ? material + ":" + millibuckets : null;
        }
    };

    private static boolean pe$isGas(String material) {
        for (int i = 0; i < PE_GASES.length; i++) {
            if (PE_GASES[i].equals(material)) return true;
        }
        return false;
    }

    /** 截图里的那两条：泛银河的轻油与重油，各 15 条声明流体（其中 10 条是气体）+ 一条润滑油。 */
    @Test public void theScreenshotShapeIsReproducedThenFixed() {
        final Recipe light = pe$row(GALACTIC, "OilLight");
        final Recipe heavy = pe$row(GALACTIC, "OilHeavy");
        assertEquals(15, light.fluids.length);
        assertEquals(15, heavy.fluids.length);
        // 旧代码只问液态入口：十条气体整条消失，正好是截图里的 5 条；润滑油是液体，所以现在剩下的是 5 + 1。
        assertEquals(6, PePetrochemical.pe$resolveFluids(light, PE_LIQUID_ONLY)
            .size());
        assertEquals(6, PePetrochemical.pe$resolveFluids(heavy, PE_LIQUID_ONLY)
            .size());
        // 现在两个入口都问：15 条声明产物 + 润滑油，一条不少。
        assertEquals(16, PePetrochemical.pe$resolveFluids(light, PE_GT_LIKE)
            .size());
        assertEquals(16, PePetrochemical.pe$resolveFluids(heavy, PE_GT_LIKE)
            .size());
    }

    /**
     * 木化行不产润滑油的正面证据：三种 source 下都交 <b>17</b> 条，而不是 18 条，且没有一条是润滑油。
     *
     * <p>这一个数是 {@code fluidOutputCount()} 与 {@code pe$resolveFluids} 对同一条配方的两次回答，两边必须相等：
     * 前者说"应有 17 条"，后者说"交出 17 条"。若润滑油在系数为 0 时仍然被追加一次，这里会读到 18，而 NEI 的槽位表
     * 与 {@code PeLayeredFluidOverflow} 的下标集合会跟着一起错。</p>
     */
    @Test public void theWoodRowsResolveSeventeenFluidsAndNoLubricant() {
        final PePetrochemical.PeFluidSource<?>[] sources = new PePetrochemical.PeFluidSource<?>[] { PE_LIQUID_ENTRANCE,
            PE_GAS_ENTRANCE, PE_GT_LIKE };
        final String[] sourceNames = new String[] { "liquid entrance", "gas entrance", "GT-like" };
        for (int s = 0; s < sources.length; s++) {
            for (HatchRole role : PePetrochemicalTables.roles()) {
                final Recipe wood = PePetrochemicalTables.forRole(role)[5];
                final java.util.List<?> resolved = PePetrochemical.pe$resolveFluids(wood, sources[s]);
                assertEquals(sourceNames[s] + " " + role + " wood row must resolve 17 fluids", 17, resolved.size());
                assertEquals(wood.fluidOutputCount(), resolved.size());
                for (int i = 0; i < resolved.size(); i++) {
                    assertFalse(sourceNames[s] + " " + role + " wood row " + i + " must not be the lubricant",
                        String.valueOf(resolved.get(i))
                            .startsWith(PePetrochemical.PE_LUBRICANT + ":"));
                }
            }
        }
        // 同样的三条在"只答液态"的旧世界里也一条不丢：木化产物里没有 GT 的 GAS 状态材质（二氧化碳/一氧化碳在 GT 里
        // 是 gas，但 PE_LIQUID_ONLY 只按这份测试的固定名单判断，名单之外一律走液态入口）。
        for (HatchRole role : PePetrochemicalTables.roles()) {
            final Recipe wood = PePetrochemicalTables.forRole(role)[5];
            assertTrue(PePetrochemical.pe$resolveFluids(wood, PE_LIQUID_ONLY)
                .size() > 0);
        }
    }

    /**
     * 十五条油料行在解析之后都拿到表里声明的全部流体再加那一条润滑油，且条数与"材质是不是气体"无关：只答液态、只答气态、
     * GT 那样分开答，三种 source 给出同一组条数 6/6/6/6/6、15/16/16/16/16、16/16/16/16/16。
     */
    @Test public void everyRecipeResolvesAllOfItsFluidsWhicheverEntranceAnswers() {
        final String[] expected = new String[] { "6,6,6,6,6,17", "15,16,16,16,16,17", "16,16,16,16,16,17" };
        final PePetrochemical.PeFluidSource<?>[] sources = new PePetrochemical.PeFluidSource<?>[] {
            PE_LIQUID_ENTRANCE, PE_GAS_ENTRANCE, PE_GT_LIKE };
        final String[] sourceNames = new String[] { "liquid entrance", "gas entrance", "GT-like" };
        final HatchRole[] roles = PePetrochemicalTables.roles();
        assertEquals(expected.length, roles.length);
        for (int s = 0; s < sources.length; s++) {
            for (int r = 0; r < roles.length; r++) {
                final Recipe[] rows = PePetrochemicalTables.forRole(roles[r]);
                final StringBuilder counts = new StringBuilder();
                for (int i = 0; i < rows.length; i++) {
                    final int resolved = PePetrochemical.pe$resolveFluids(rows[i], sources[s])
                        .size();
                    assertEquals(sourceNames[s] + " " + roles[r] + " row " + i, rows[i].fluidOutputCount(), resolved);
                    if (i > 0) counts.append(',');
                    counts.append(resolved);
                }
                assertEquals(sourceNames[s] + " " + roles[r] + " per-row fluid counts", expected[r],
                    counts.toString());
            }
        }
    }

    // ---------------------------------------------------------------- NEI 布局

    /**
     * 三张表的 NEI 布局换成 {@code LargeNEIFrontend}：一行三个槽位，<b>17</b> 个流体槽是 3 列 × 6 行、背景 136 高。
     *
     * <p>坐标按那个类的写法算（{@code LargeNEIFrontend.java:39-56} 的 {@code UIHelper.getGridPositions(…, 106, 26, 3)}）：
     * 流体输出从 {@code (106, 8 + 物品行 * 18 = 26)} 起，每行 18，所以六行是 {@code 26/44/62/80/98/116}，三列的
     * {@code x} 是 {@code 106/124/142}。17 个槽 = 5 整行 + 第 6 行的前两格，<b>第 17 格在 {@code (124, 116)}</b>，
     * 底边 {@code 116 + 16 = 132 < 136}；横向仍有第 3 列，右缘 {@code 142 + 16 = 158 < 170}——都在那个类的背景里。</p>
     *
     * <p><b>页容量。</b>{@code LargeNEIFrontend} 的类注释提醒"行数 ≥ 6 时一页放不下两条配方"，而我们正好是 6 行；
     * 这条对本模块不成立——GT 的每个配方表都由 {@code GTNEIDefaultHandler} 画，它的 {@code recipiesPerPage()} 恒返回 1
     * （一页一条），所以 6 行只把背景长到 136，两条配方不会叠在一起。这条结论写在 {@code PePetrochemical} 的类注释与
     * {@link PePetrochemical#pe$neiRowCount(int, int)} 上。</p>
     */
    @Test public void neiLayoutPutsSeventeenFluidsOnSixRowsOfThree() {
        assertEquals(3, PePetrochemical.PE_NEI_SLOTS_PER_ROW);
        assertEquals(18, PePetrochemical.PE_NEI_ROW_HEIGHT);
        // 17 个流体输出 = 木化行（17 条产物、0 条润滑油），三张表共用的这一份 maxIO 由它定。
        assertEquals(17, PePetrochemical.PE_MAX_FLUID_OUTPUTS);
        assertEquals(1,
            PePetrochemical.pe$neiRowCount(PePetrochemical.PE_MAX_ITEM_INPUTS, PePetrochemical.PE_MAX_ITEM_OUTPUTS));
        assertEquals(6,
            PePetrochemical.pe$neiRowCount(PePetrochemical.PE_MAX_FLUID_INPUTS, PePetrochemical.PE_MAX_FLUID_OUTPUTS));
        assertEquals(136, PePetrochemical.pe$neiBackgroundHeight(1, 6));
        // 六个流体行的 y、末槽底边、右缘：全部落在那个类的 170 × 136 背景里。
        assertEquals(26, 8 + 1 * PePetrochemical.PE_NEI_ROW_HEIGHT);
        assertEquals(116, 8 + 1 * PePetrochemical.PE_NEI_ROW_HEIGHT + 5 * PePetrochemical.PE_NEI_ROW_HEIGHT);
        assertEquals(132, 8 + 1 * PePetrochemical.PE_NEI_ROW_HEIGHT + 5 * PePetrochemical.PE_NEI_ROW_HEIGHT + 16);
        assertTrue("the last fluid slot must end inside the 136px background",
            8 + 1 * PePetrochemical.PE_NEI_ROW_HEIGHT + 5 * PePetrochemical.PE_NEI_ROW_HEIGHT + 16 < 136);
        assertEquals(158, 106 + 2 * 18 + 16);
        assertTrue("the right column must stay inside the 170px background", 106 + 2 * 18 + 16 < 170);
        // 一行三个：17 个槽位正好 6 行、16 个槽位也 6 行、6 个槽位 2 行（暗物质油料行的最大值）。
        assertEquals(6, PePetrochemical.pe$neiRowCount(1, 17));
        assertEquals(6, PePetrochemical.pe$neiRowCount(1, 16));
        assertEquals(2, PePetrochemical.pe$neiRowCount(1, 6));
        // 每张表最宽的那一条都是木化行（17 条声明 + 0 条润滑油）；油料行最宽 16。
        assertEquals(17, pe$maxFluids(DARK));
        assertEquals(17, pe$maxFluids(RED));
        assertEquals(17, pe$maxFluids(GALACTIC));
        // 第 17 格（下标 16）的坐标：行 16 / 3 = 5、列 16 % 3 = 1。
        assertEquals(5, 16 / PePetrochemical.PE_NEI_SLOTS_PER_ROW);
        assertEquals(1, 16 % PePetrochemical.PE_NEI_SLOTS_PER_ROW);
        assertEquals(124, 106 + (16 % PePetrochemical.PE_NEI_SLOTS_PER_ROW) * PePetrochemical.PE_NEI_ROW_HEIGHT);
        assertEquals(116, 26 + (16 / PePetrochemical.PE_NEI_SLOTS_PER_ROW) * PePetrochemical.PE_NEI_ROW_HEIGHT);
        assertTrue("the 17th fluid slot must end inside the 136px background",
            116 + 16 < PePetrochemical.pe$neiBackgroundHeight(1, 6));
        assertEquals(136, PePetrochemical.pe$neiBackgroundHeight(1, 6));
        for (HatchRole role : PePetrochemicalTables.roles()) {
            assertTrue(role + " fits the maxIO fluid output count", pe$maxFluids(role)
                <= PePetrochemical.PE_MAX_FLUID_OUTPUTS);
        }
        assertEquals(6, PePetrochemical.pe$neiRowCount(1, pe$maxFluids(RED)));
    }

    /** 一张表里最宽的那一条的流体产物条数（油料行是声明 + 润滑油，木化行是声明 + 0）。 */
    private static int pe$maxFluids(HatchRole role) {
        final Recipe[] rows = PePetrochemicalTables.forRole(role);
        int max = 0;
        for (int i = 0; i < rows.length; i++) max = Math.max(max, rows[i].fluidOutputCount());
        return max;
    }

    private static Recipe pe$row(HatchRole role, String input) {
        final Recipe[] rows = PePetrochemicalTables.forRole(role);
        for (int i = 0; i < rows.length; i++) {
            if (input.equals(rows[i].input)) return rows[i];
        }
        throw new AssertionError("no row '" + input + "' in " + role);
    }

    /** {@code name, amount, ...} 成对断完一张表的全部流体产物，含条数。 */
    private static void assertFluids(Recipe recipe, Object... nameAmount) {
        assertEquals(recipe.input + " fluid count", nameAmount.length / 2, recipe.fluids.length);
        for (int i = 0; i < recipe.fluids.length; i++) {
            final Fluid fluid = recipe.fluids[i];
            assertEquals(recipe.input + " fluid " + i + " material", nameAmount[i * 2], fluid.material);
            assertEquals(recipe.input + " fluid " + i + " amount", ((Integer) nameAmount[i * 2 + 1]).intValue(),
                fluid.millibuckets);
            assertTrue(recipe.input + " fluid " + i + " positive", fluid.millibuckets > 0);
        }
    }

    /** {@code prefix, material, count, ...} 成组断完一张表的全部物品产物，含条数。 */
    private static void assertItems(Recipe recipe, Object... prefixMaterialCount) {
        assertEquals(recipe.input + " item count", prefixMaterialCount.length / 3, recipe.items.length);
        for (int i = 0; i < recipe.items.length; i++) {
            final Item item = recipe.items[i];
            assertEquals(recipe.input + " item " + i + " prefix", prefixMaterialCount[i * 3], item.prefix);
            assertEquals(recipe.input + " item " + i + " material", prefixMaterialCount[i * 3 + 1], item.material);
            assertEquals(recipe.input + " item " + i + " count",
                ((Integer) prefixMaterialCount[i * 3 + 2]).intValue(), item.count);
            assertTrue(recipe.input + " item " + i + " positive", item.count > 0);
        }
    }
}
