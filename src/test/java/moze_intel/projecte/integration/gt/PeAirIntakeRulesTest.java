package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import org.junit.Test;

/**
 * 角色 15（进气仓）的纯算术：三档数字、免堵半径、气路三态与维度键映射。
 *
 * <p><b>为什么这些用例能跑在无游戏环境的 JVM 里。</b>被测类 {@link PeAirIntakeRules} 一个 Forge/GT 类型都不 import：
 * 没有 {@code FluidStack}、没有 {@code ItemStack}、没有注册表。所以数值被改错时先在这里失败，而不是等进游戏发现
 * "暗物质仓 10 s 灌满了却显示 256 L"（同 {@code PeHarmonySpacetimeTest} 的分工）。</p>
 *
 * <p><b>覆盖率已经补齐（C）。</b>B 阶段钉住的是<b>常量之间的关系</b>与三个映射函数的三条主路径；这一版补上了
 * 20 个维度键逐条的产物条数、空输出维度表、{@code DD} 的 28 条总量、{@code ED} 的 SNL 回落，以及"不再要求整除
 * 20"（71,428,571 L/s）这几组断言。断言里的十进制字面量是规格本身（PLAN §0 第 3 条、§0.0 覆盖 2 与 §0.4 v5），
 * 改它们等于改需求，不要为了"让它绿"而改。</p>
 */
public class PeAirIntakeRulesTest {

    // ---------------------------------------------------------------- 三档容量与速率（PLAN §0 第 3 条）

    /** 三档容量就是规格里那三个数，而且都还落在 int 里。 */
    @Test
    public void capacitiesAreTheSpecNumbers() {
        assertEquals(256_000, PeAirIntakeRules.PE_CAPACITY_DARK);
        assertEquals(7_680_000, PeAirIntakeRules.PE_CAPACITY_RED);
        assertEquals(2_000_000_000, PeAirIntakeRules.PE_CAPACITY_PAN);
        assertTrue(PeAirIntakeRules.PE_CAPACITY_PAN < Integer.MAX_VALUE);
    }

    /** 每秒量 = 容量 / 灌满秒数，且是<b>整除</b>（暗 10 s、红 3 s、泛银河 1 s）。 */
    @Test
    public void perSecondIsTheCapacityDividedExactly() {
        assertEquals(PeAirIntakeRules.PE_CAPACITY_DARK / 10, PeAirIntakeRules.PE_PER_SECOND_DARK);
        assertEquals(PeAirIntakeRules.PE_CAPACITY_RED / 3, PeAirIntakeRules.PE_PER_SECOND_RED);
        assertEquals(PeAirIntakeRules.PE_CAPACITY_PAN, PeAirIntakeRules.PE_PER_SECOND_PAN);
        // 红物质那一档除不尽就会少一分量：3 s 灌不满是规格错误，不是截断口味问题。
        assertEquals(0, PeAirIntakeRules.PE_CAPACITY_RED % 3);
    }

    /** GT++ 的周期是 20 tick，"每秒"这个说法就是从这里来的（一次填 = 一周期）。 */
    @Test
    public void periodIsTwentyTicks() {
        assertEquals(20, PeAirIntakeRules.PE_TICKS_PER_FILL);
    }

    // ---------------------------------------------------------------- 免堵半径（PLAN §0 第 1 条，进气仓那一半）

    /** 三档半径：±2 / ±3 / 无条件，基类默认 -1 表示沿用父类正面判据。 */
    @Test
    public void clearanceRadiiAreTheSpecNumbers() {
        assertEquals(-1, PeAirIntakeRules.PE_RADIUS_PARENT);
        assertEquals(2, PeAirIntakeRules.PE_RADIUS_DARK);
        assertEquals(3, PeAirIntakeRules.PE_RADIUS_RED);
        assertEquals(Integer.MAX_VALUE, PeAirIntakeRules.PE_RADIUS_UNLIMITED);
        assertTrue(PeAirIntakeRules.PE_RADIUS_UNLIMITED > PeAirIntakeRules.PE_RADIUS_RED);
    }

    /** 标记格缺省是"没有这一格"，与库存长度、{@code isItemValidForSlot} 的判定共用同一个数。 */
    @Test
    public void noMarkerSlotIsMinusOne() {
        assertEquals(-1, PeAirIntakeRules.PE_NO_MARKER_SLOT);
    }

    // ---------------------------------------------------------------- 维度键映射（PLAN §0 第 6 条）

    /** 维度 id：0 主世界、-1 下界、1 末地，其余一切（模组维度）主世界。 */
    @Test
    public void dimensionIdsMapToTheThreeFamilies() {
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindOfDimension(0));
        assertEquals(PeAirIntakeRules.Kind.NETHER_AIR, PeAirIntakeRules.pe$kindOfDimension(-1));
        assertEquals(PeAirIntakeRules.Kind.ENDER_AIR, PeAirIntakeRules.pe$kindOfDimension(1));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindOfDimension(7));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindOfDimension(-100));
    }

    /** 维度标记键：{@code Ow}/{@code Ne}/{@code ED} 三键，其余（暮色/月球/火星…）与空值主世界。 */
    @Test
    public void markerTokensMapToTheThreeFamilies() {
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindOfToken("Ow"));
        assertEquals(PeAirIntakeRules.Kind.NETHER_AIR, PeAirIntakeRules.pe$kindOfToken("Ne"));
        assertEquals(PeAirIntakeRules.Kind.ENDER_AIR, PeAirIntakeRules.pe$kindOfToken("ED"));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindOfToken("TF"));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindOfToken("Mo"));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindOfToken("Ma"));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindOfToken("As"));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindOfToken("EA"));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindOfToken(null));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindOfToken(""));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindOfToken("XX"));
    }

    /** 标记优先，空槽按所在维度：这就是"站在主世界放一枚下界标记产下界空气"的规则。 */
    @Test
    public void markerWinsAndAnEmptySlotFallsBackToTheDimension() {
        assertEquals(PeAirIntakeRules.Kind.ENDER_AIR, PeAirIntakeRules.pe$kindFor("ED", -1));
        assertEquals(PeAirIntakeRules.Kind.NETHER_AIR, PeAirIntakeRules.pe$kindFor("Ne", 0));
        assertEquals(PeAirIntakeRules.Kind.NETHER_AIR, PeAirIntakeRules.pe$kindFor(null, -1));
        assertEquals(PeAirIntakeRules.Kind.ENDER_AIR, PeAirIntakeRules.pe$kindFor("", 1));
    }

    // ---------------------------------------------------------------- 气路三态（PLAN §0.0 覆盖 2）

    /** 模式值就是规格表里的 0/1/2，缺省与"合法数"是同一套判定。 */
    @Test
    public void airModesAreZeroOneTwo() {
        assertEquals(0, PeAirIntakeRules.PE_AIR_MODE_GAS);
        assertEquals(1, PeAirIntakeRules.PE_AIR_MODE_LIQUID);
        assertEquals(2, PeAirIntakeRules.PE_AIR_MODE_RARE);
        assertEquals(3, PeAirIntakeRules.PE_AIR_MODE_COUNT);
        assertEquals(PeAirIntakeRules.PE_AIR_MODE_GAS, PeAirIntakeRules.PE_AIR_MODE_DEFAULT);
        assertTrue(PeAirIntakeRules.pe$validAirMode(0));
        assertTrue(PeAirIntakeRules.pe$validAirMode(1));
        assertTrue(PeAirIntakeRules.pe$validAirMode(2));
        assertFalse(PeAirIntakeRules.pe$validAirMode(-1));
        assertFalse(PeAirIntakeRules.pe$validAirMode(3));
        assertFalse(PeAirIntakeRules.pe$validAirMode(99));
    }

    /** 越界的模式：op 那一侧拒绝（{@code valid == false}），存档那一侧收拾成气态。 */
    @Test
    public void invalidModesNormalizeToGas() {
        assertEquals(PeAirIntakeRules.PE_AIR_MODE_GAS, PeAirIntakeRules.pe$normalizeAirMode(-1));
        assertEquals(PeAirIntakeRules.PE_AIR_MODE_GAS, PeAirIntakeRules.pe$normalizeAirMode(3));
        assertEquals(PeAirIntakeRules.PE_AIR_MODE_GAS, PeAirIntakeRules.pe$normalizeAirMode(99));
        assertEquals(PeAirIntakeRules.PE_AIR_MODE_LIQUID, PeAirIntakeRules.pe$normalizeAirMode(1));
        assertEquals(PeAirIntakeRules.PE_AIR_MODE_RARE, PeAirIntakeRules.pe$normalizeAirMode(2));
    }

    /** 按钮是循环键：0 → 1 → 2 → 0，且从越界值出发也回到 1（先归一再加一档）。 */
    @Test
    public void theButtonCyclesGasLiquidRare() {
        assertEquals(PeAirIntakeRules.PE_AIR_MODE_LIQUID, PeAirIntakeRules.pe$nextAirMode(PeAirIntakeRules.PE_AIR_MODE_GAS));
        assertEquals(PeAirIntakeRules.PE_AIR_MODE_RARE, PeAirIntakeRules.pe$nextAirMode(PeAirIntakeRules.PE_AIR_MODE_LIQUID));
        assertEquals(PeAirIntakeRules.PE_AIR_MODE_GAS, PeAirIntakeRules.pe$nextAirMode(PeAirIntakeRules.PE_AIR_MODE_RARE));
        assertEquals(PeAirIntakeRules.PE_AIR_MODE_LIQUID, PeAirIntakeRules.pe$nextAirMode(99));
    }

    /** 只有液态档要液态那一半材质；稀有档是气体（{@code Materials.NefariousGas}）。 */
    @Test
    public void onlyTheLiquidModeAsksForTheLiquidPhase() {
        assertFalse(PeAirIntakeRules.pe$liquidMode(PeAirIntakeRules.PE_AIR_MODE_GAS));
        assertTrue(PeAirIntakeRules.pe$liquidMode(PeAirIntakeRules.PE_AIR_MODE_LIQUID));
        assertFalse(PeAirIntakeRules.pe$liquidMode(PeAirIntakeRules.PE_AIR_MODE_RARE));
    }

    /** 稀有气的支持面只有下界那一族；主世界与末地都回落气态普通空气。 */
    @Test
    public void rareGasExistsOnlyForTheNether() {
        assertTrue(PeAirIntakeRules.pe$rareSupported(PeAirIntakeRules.Kind.NETHER_AIR));
        assertFalse(PeAirIntakeRules.pe$rareSupported(PeAirIntakeRules.Kind.AIR));
        assertFalse(PeAirIntakeRules.pe$rareSupported(PeAirIntakeRules.Kind.ENDER_AIR));
        assertEquals(
            PeAirIntakeRules.Kind.NETHER_AIR,
            PeAirIntakeRules.pe$applyMode(PeAirIntakeRules.Kind.NETHER_AIR, PeAirIntakeRules.PE_AIR_MODE_RARE));
        assertEquals(
            PeAirIntakeRules.Kind.AIR,
            PeAirIntakeRules.pe$applyMode(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.PE_AIR_MODE_RARE));
        assertEquals(
            PeAirIntakeRules.Kind.AIR,
            PeAirIntakeRules.pe$applyMode(PeAirIntakeRules.Kind.ENDER_AIR, PeAirIntakeRules.PE_AIR_MODE_RARE));
    }

    /** 气态/液态只改物态、不改族；{@code null} 一律当主世界（解析层的兜底路径依赖这一条）。 */
    @Test
    public void gasAndLiquidKeepTheFamily() {
        assertEquals(
            PeAirIntakeRules.Kind.ENDER_AIR,
            PeAirIntakeRules.pe$applyMode(PeAirIntakeRules.Kind.ENDER_AIR, PeAirIntakeRules.PE_AIR_MODE_GAS));
        assertEquals(
            PeAirIntakeRules.Kind.NETHER_AIR,
            PeAirIntakeRules.pe$applyMode(PeAirIntakeRules.Kind.NETHER_AIR, PeAirIntakeRules.PE_AIR_MODE_LIQUID));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$applyMode(null, PeAirIntakeRules.PE_AIR_MODE_GAS));
    }

    // ---------------------------------------------------------------- 边界：越界值、空标记、三态的每一种组合

    /**
     * 立方体边长由半径算出来：±2 是 {@code 5x5x5}、±3 是 {@code 7x7x7}。
     *
     * <p>这一条钉的是"半径 → 面板/info 行印的那个 {@code %dx%dx%d}"的换算，免得两边各写一遍 {@code 2r+1} 而漂成
     * 5 与 7 之外的数（{@code MTEHatchAirIntakePort#getCustomTooltip} 与面板的行 1 都是这个式子）。</p>
     */
    @Test
    public void clearanceCubeSidesFollowTheRadius() {
        assertEquals(5, 2 * PeAirIntakeRules.PE_RADIUS_DARK + 1);
        assertEquals(7, 2 * PeAirIntakeRules.PE_RADIUS_RED + 1);
        // -1 与 MAX 是两个哨兵值，不参与立方体换算——它们各有自己的文案（"沿用宿主正面"/"无条件"）。
        assertTrue(PeAirIntakeRules.PE_RADIUS_PARENT < 0);
        assertEquals(Integer.MAX_VALUE, PeAirIntakeRules.PE_RADIUS_UNLIMITED);
    }

    /** 越界模式在 {@code applyMode} 里不抛也不改族：它只认"稀有"这一个特殊档（归一在 setter/读档那一侧做）。 */
    @Test
    public void applyModeOnlySpecialCasesTheRareTier() {
        assertEquals(
            PeAirIntakeRules.Kind.NETHER_AIR,
            PeAirIntakeRules.pe$applyMode(PeAirIntakeRules.Kind.NETHER_AIR, 99));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$applyMode(PeAirIntakeRules.Kind.AIR, -7));
        // null 与三态的组合：null 族先归一成主世界，稀有档再把它判成"不支持稀有"→ 主世界气态。
        assertEquals(
            PeAirIntakeRules.Kind.AIR,
            PeAirIntakeRules.pe$applyMode(null, PeAirIntakeRules.PE_AIR_MODE_RARE));
        assertEquals(
            PeAirIntakeRules.Kind.AIR,
            PeAirIntakeRules.pe$applyMode(null, PeAirIntakeRules.PE_AIR_MODE_LIQUID));
    }

    /** 三态的每一种组合都在"族 × 模式"这张表上，没有一种落空（{@code applyMode} 是总函数）。 */
    @Test
    public void everyModeResolvesOnEveryFamily() {
        final PeAirIntakeRules.Kind[] families = { PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.Kind.NETHER_AIR,
            PeAirIntakeRules.Kind.ENDER_AIR };
        for (PeAirIntakeRules.Kind family : families) {
            for (int mode = 0; mode < PeAirIntakeRules.PE_AIR_MODE_COUNT; mode++) {
                assertNotNull(family.name() + " x " + mode, PeAirIntakeRules.pe$applyMode(family, mode));
            }
        }
    }

    /**
     * 标记优先的反例：标记说"主世界"而方块在下界时，产物是主世界空气。
     *
     * <p>这不是"标记只在特殊维度生效"，也不是"标记 + 维度取并集"——标记一旦存在，维度就完全不参与（PLAN §0 第 6 条
     * "标记优先"）。同时确认标记键大小写敏感：{@code ED} 是末地，{@code ed} 不是。</p>
     */
    @Test
    public void aMarkerOfTheOverworldWinsOverTheNetherDimension() {
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindFor("Ow", -1));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindFor("TF", -1));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindFor("ed", 1));
        assertEquals(PeAirIntakeRules.Kind.ENDER_AIR, PeAirIntakeRules.pe$kindFor("ED", -1));
    }

    /** 空标记的三种写法（{@code null} / 空串）都按维度走；维度本身的边界再看一次。 */
    @Test
    public void anEmptyMarkerFallsBackToTheDimensionOnEveryBranch() {
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindFor(null, 0));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindFor("", 0));
        assertEquals(PeAirIntakeRules.Kind.NETHER_AIR, PeAirIntakeRules.pe$kindFor("", -1));
        assertEquals(PeAirIntakeRules.Kind.ENDER_AIR, PeAirIntakeRules.pe$kindFor(null, 1));
        // 模组维度：没有专属气体的维度一律主世界（与 pe$kindOfDimension 同一条兜底）。
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindFor(null, 42));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindFor(null, Integer.MIN_VALUE));
    }

    /** 模式的极值：{@code Integer.MIN/MAX_VALUE} 既不是合法值，也不可能被归一成除缺省以外的任何一档。 */
    @Test
    public void extremeModesAreNeitherValidNorSurvivingNormalisation() {
        assertFalse(PeAirIntakeRules.pe$validAirMode(Integer.MIN_VALUE));
        assertFalse(PeAirIntakeRules.pe$validAirMode(Integer.MAX_VALUE));
        assertEquals(PeAirIntakeRules.PE_AIR_MODE_GAS, PeAirIntakeRules.pe$normalizeAirMode(Integer.MIN_VALUE));
        assertEquals(PeAirIntakeRules.PE_AIR_MODE_GAS, PeAirIntakeRules.pe$normalizeAirMode(Integer.MAX_VALUE));
        // 循环键从极值出发也只会走到 1（先归一成 0，再加一档）。
        assertEquals(PeAirIntakeRules.PE_AIR_MODE_LIQUID, PeAirIntakeRules.pe$nextAirMode(Integer.MIN_VALUE));
        assertEquals(PeAirIntakeRules.PE_AIR_MODE_LIQUID, PeAirIntakeRules.pe$nextAirMode(Integer.MAX_VALUE));
    }

    /** 维度键表：三个真正的键原样认出，未知/空白/带空格的键一律主世界（标记名不参与解析）。 */
    @Test
    public void unknownTokensNeverLeakIntoAFamily() {
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindOfToken(" "));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindOfToken("NE"));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindOfToken("Ne "));
        assertEquals(PeAirIntakeRules.Kind.AIR, PeAirIntakeRules.pe$kindOfToken("end"));
        assertEquals(PeAirIntakeRules.Kind.NETHER_AIR, PeAirIntakeRules.pe$kindOfToken("Ne"));
        assertEquals(PeAirIntakeRules.Kind.ENDER_AIR, PeAirIntakeRules.pe$kindOfToken("ED"));
    }

    /** 三档容量都远小于 {@code Integer.MAX_VALUE}，而"每周期量"也都在 int 里（端口把它们原样递给 {@code fill}）。 */
    @Test
    public void everySpecNumberFitsAnInt() {
        assertTrue(PeAirIntakeRules.PE_PER_SECOND_PAN <= PeAirIntakeRules.PE_CAPACITY_PAN);
        assertTrue(PeAirIntakeRules.PE_PER_SECOND_RED < PeAirIntakeRules.PE_CAPACITY_RED);
        assertTrue(PeAirIntakeRules.PE_PER_SECOND_DARK < PeAirIntakeRules.PE_CAPACITY_DARK);
        // 2e9 + 2e9 会溢出 int：这正是火箭引擎 mixin 要处理的边界，规格本身不能改（PLAN R1）。
        assertTrue((long) PeAirIntakeRules.PE_CAPACITY_PAN * 2L > Integer.MAX_VALUE);
    }

    // ---------------------------------------------------------------- 多气直排：按维度键查表（PLAN §0.4 v5 + 本切片）

    /** 主世界的产物表：五条、token 与顺序与规格一致，速率就是规格里那五个数（L/s）。 */
    @Test
    public void overworldRareProductsAreTheSpecList() {
        final PeAirIntakeRules.Product[] products = PeAirIntakeRules
            .pe$rareProducts(PeAirIntakeRules.DIM_OVERWORLD, true);
        assertEquals(5, products.length);
        assertProduct(products[0], PeAirIntakeRules.PRODUCT_HELIUM, 10_480);
        assertProduct(products[1], PeAirIntakeRules.PRODUCT_NEON, 36_360);
        assertProduct(products[2], PeAirIntakeRules.PRODUCT_ARGON, 18_680_000);
        assertProduct(products[3], PeAirIntakeRules.PRODUCT_KRYPTON, 2_280);
        assertProduct(products[4], PeAirIntakeRules.PRODUCT_XENON, 180);
    }

    /** 下界的产物表：三条。蒽是芳香烃、不是稀有气体，但走同一条投递路径（见 PRODUCT_ANTHRACENE 的注释）。 */
    @Test
    public void netherRareProductsAreTheSpecList() {
        final PeAirIntakeRules.Product[] products = PeAirIntakeRules
            .pe$rareProducts(PeAirIntakeRules.DIM_NETHER, true);
        assertEquals(3, products.length);
        assertProduct(products[0], PeAirIntakeRules.PRODUCT_NEFARIOUS_GAS, 160_000_000);
        assertProduct(products[1], PeAirIntakeRules.PRODUCT_NEON, 720_000_000);
        assertProduct(products[2], PeAirIntakeRules.PRODUCT_ANTHRACENE, 1_320_000_000);
        // 三条之和超出 int，但每一条都在 int 里（表里从不求和，见 PE_PRODUCTS_NETHER 的注释）。
        assertTrue(160_000_000L + 720_000_000L + 1_320_000_000L > Integer.MAX_VALUE);
        assertEquals(1_320_000_000, products[2].perSecond);
    }

    /** 末地（装了 SNL）的产物表：六条，氦-3 就是那个带下划线的 token。 */
    @Test
    public void endRareProductsAreTheSpecList() {
        final PeAirIntakeRules.Product[] products = PeAirIntakeRules
            .pe$rareProducts(PeAirIntakeRules.DIM_END, true);
        assertEquals(6, products.length);
        assertProduct(products[0], PeAirIntakeRules.PRODUCT_DEUTERIUM, 400_000_000);
        assertProduct(products[1], PeAirIntakeRules.PRODUCT_TRITIUM, 100_000_000);
        assertProduct(products[2], PeAirIntakeRules.PRODUCT_HELIUM_3, 120_000_000);
        assertProduct(products[3], PeAirIntakeRules.PRODUCT_KRYPTON, 10_000_000);
        assertProduct(products[4], PeAirIntakeRules.PRODUCT_XENON, 10_000_000);
        assertProduct(products[5], PeAirIntakeRules.PRODUCT_RADON, 10_000_000);
    }

    /**
     * <b>20 个维度键逐条的产物条数。</b>
     *
     * <p>数组顺序就是 {@link PeAirIntakeRules#PE_RARE_DIMENSIONS} 的顺序（GTNEI 的进度序）。这张表是规格本身：
     * 任何一维多一条或少一条，本用例先红，不用等进游戏数页面上的行。括号里是该维度的产物条数。</p>
     */
    @Test
    public void everyDimensionKeyHasTheSpecProductCount() {
        assertEquals(20, PeAirIntakeRules.PE_RARE_DIMENSIONS.length);
        final String[] keys = PeAirIntakeRules.PE_RARE_DIMENSIONS;
        // Ow(5) Ne(3) TF(6，含 TST 液态魔力；无 TST 时 5) ED(6，需 SNL) EA(0) / Mo(3) Ma(5) Me(1) Ve(5)
        // As(0) Rb(5) Ra(4) / Ha(0) BC(3) BE(0) BF(0) TE(2) VB(0) MB(0) / DD(28)
        final int[] counts = { 5, 3, 6, 6, 0, 3, 5, 1, 5, 0, 5, 4, 0, 3, 0, 0, 2, 0, 0, 28 };
        assertEquals(keys.length, counts.length);
        for (int i = 0; i < keys.length; i++) {
            assertEquals(keys[i] + " product count", counts[i],
                PeAirIntakeRules.pe$rareProducts(keys[i], true).length);
        }
        // 两个"有产物但条数最少/最多"的端点也单独钉一次，免得 counts 数组整体错位还能通过。
        assertEquals(
            6,
            PeAirIntakeRules.pe$rareProducts(PeAirIntakeRules.DIM_TWILIGHT, true, true).length);
        assertEquals(
            5,
            PeAirIntakeRules.pe$rareProducts(PeAirIntakeRules.DIM_TWILIGHT, true, false).length);
        assertEquals(28, PeAirIntakeRules.pe$rareProducts(PeAirIntakeRules.DIM_UNDERDARK, true, true).length);
    }

    /**
     * <b>空输出维度列表：7 个键，而且表外的任何键同样空。</b>
     *
     * <p>"空"是一条正常答案（页面印"无法捕集有效成分"），不是解析失败；所以这里断言的是产物表本身，
     * 与材质能不能解析无关。</p>
     */
    @Test
    public void theEmptyDimensionsAreTheSevenSpecKeysAndEverythingOutsideTheTable() {
        assertEquals(7, PeAirIntakeRules.PE_RARE_EMPTY_DIMENSIONS.length);
        for (String key : PeAirIntakeRules.PE_RARE_EMPTY_DIMENSIONS) {
            assertTrue(key, PeAirIntakeRules.pe$rareEmpty(key));
            assertEquals(key, 0, PeAirIntakeRules.pe$rareProducts(key, true).length);
            assertEquals(key, 0, PeAirIntakeRules.pe$rareProducts(key, false).length);
        }
        // 表外的键、空键：空输出（De 火卫二、Pl 冥王星、XX 未定义）。
        assertEquals(0, PeAirIntakeRules.pe$rareProducts("De", true).length);
        assertEquals(0, PeAirIntakeRules.pe$rareProducts("Pl", true).length);
        assertEquals(0, PeAirIntakeRules.pe$rareProducts("XX", true).length);
        assertEquals(0, PeAirIntakeRules.pe$rareProducts(null, true).length);
        assertEquals(0, PeAirIntakeRules.pe$rareProducts("", true).length);
        assertTrue(PeAirIntakeRules.pe$rareEmpty("XX"));
        // 20 个键里恰好这 7 个是空表（其余 13 个都有产物）。
        int empty = 0;
        for (String key : PeAirIntakeRules.PE_RARE_DIMENSIONS) {
            if (PeAirIntakeRules.pe$rareEmpty(key)) empty++;
        }
        assertEquals(7, empty);
    }

    /**
     * <b>漆黑世界：28 条 × 71,428,571 L/s，合计 1,999,999,988 L/s。</b>
     *
     * <p>这一条同时钉住"不再要求整除 20"：71,428,571 / 20 的参考值向下取整是 3,571,428，余 11 L；
     * 投递量取 {@link PeAirIntakeRules.Product#perDelivery()}（= 每秒数），所以那 11 L 一条都不丢。</p>
     */
    @Test
    public void theUnderdarkServesTwentyEightProductsOfSeventyOneMillionEach() {
        final PeAirIntakeRules.Product[] products = PeAirIntakeRules
            .pe$rareProducts(PeAirIntakeRules.DIM_UNDERDARK, false);
        assertEquals(28, products.length);
        long total = 0;
        for (PeAirIntakeRules.Product product : products) {
            assertEquals(71_428_571, product.perSecond);
            assertEquals(71_428_571, product.perDelivery());
            total += product.perDelivery();
        }
        assertEquals(1_999_999_988L, total);
        assertEquals(28L * 71_428_571L, total);
        // 除不尽 20 的那一位：perTick 只是参考值，perDelivery 不截断。
        assertEquals(3_571_428, products[0].perTick);
        assertEquals(
            11,
            products[0].perSecond - products[0].perTick * PeAirIntakeRules.PE_TICKS_PER_FILL);
        assertTrue(products[0].perTick * PeAirIntakeRules.PE_TICKS_PER_FILL < products[0].perSecond);
        // 两条"特殊材质"的 token 都在这一组里（不明液体 unknowwater、碘）。
        boolean unknownLiquid = false;
        boolean iodine = false;
        for (PeAirIntakeRules.Product product : products) {
            if (PeAirIntakeRules.PRODUCT_UNKNOWN_LIQUID.equals(product.token)) unknownLiquid = true;
            if (PeAirIntakeRules.PRODUCT_IODINE.equals(product.token)) iodine = true;
        }
        assertTrue("DD must carry the unknown liquid", unknownLiquid);
        assertTrue("DD must carry iodine", iodine);
    }

    /** 末地（鲸鱼座T星E）那两条：不明液体 24,000,000 与碘 3,000,000。 */
    @Test
    public void taucetiECarriesTheUnknownLiquidAndIodine() {
        final PeAirIntakeRules.Product[] products = PeAirIntakeRules
            .pe$rareProducts(PeAirIntakeRules.DIM_TAUCETI_E, true);
        assertEquals(2, products.length);
        assertProduct(products[0], PeAirIntakeRules.PRODUCT_UNKNOWN_LIQUID, 24_000_000);
        assertProduct(products[1], PeAirIntakeRules.PRODUCT_IODINE, 3_000_000);
    }

    /**
     * 暮色森林：装了 TST 时 = 主世界那五条 + 液态魔力；没装时 = 纯主世界那五条。
     * 月球/火星/水星/金星/罗斯两星/巴纳德C 的 token 与速率逐条对规格。
     */
    @Test
    public void theRemainingDimensionsAreTheSpecLists() {
        final PeAirIntakeRules.Product[] twilightWithTst = PeAirIntakeRules
            .pe$rareProducts(PeAirIntakeRules.DIM_TWILIGHT, true, true);
        assertEquals(6, twilightWithTst.length);
        assertProduct(twilightWithTst[0], PeAirIntakeRules.PRODUCT_HELIUM, 10_480);
        assertProduct(twilightWithTst[4], PeAirIntakeRules.PRODUCT_XENON, 180);
        assertProduct(twilightWithTst[5], PeAirIntakeRules.PRODUCT_LIQUID_MANA, 120_000_000);
        // TST 缺席：退回纯主世界那一组（与主世界是同一条共享表）。
        final PeAirIntakeRules.Product[] twilightWithoutTst = PeAirIntakeRules
            .pe$rareProducts(PeAirIntakeRules.DIM_TWILIGHT, true, false);
        assertSame(PeAirIntakeRules.pe$rareProducts(PeAirIntakeRules.DIM_OVERWORLD, true, false), twilightWithoutTst);
        assertEquals(5, twilightWithoutTst.length);

        final PeAirIntakeRules.Product[] moon = PeAirIntakeRules.pe$rareProducts(PeAirIntakeRules.DIM_MOON, true);
        assertEquals(3, moon.length);
        assertProduct(moon[0], PeAirIntakeRules.PRODUCT_METHANE, 12_000_000);
        assertProduct(moon[1], PeAirIntakeRules.PRODUCT_AMMONIA, 12_000_000);
        assertProduct(moon[2], PeAirIntakeRules.PRODUCT_CARBON_DIOXIDE, 12_000_000);

        final PeAirIntakeRules.Product[] mars = PeAirIntakeRules.pe$rareProducts(PeAirIntakeRules.DIM_MARS, true);
        assertEquals(5, mars.length);
        assertProduct(mars[0], PeAirIntakeRules.PRODUCT_NITROGEN, 54_000_000);
        assertProduct(mars[1], PeAirIntakeRules.PRODUCT_ARGON, 32_000_000);
        assertProduct(mars[2], PeAirIntakeRules.PRODUCT_OXYGEN, 2_600_000);
        assertProduct(mars[3], PeAirIntakeRules.PRODUCT_CARBON_MONOXIDE, 1_500_000);
        assertProduct(mars[4], PeAirIntakeRules.PRODUCT_NITRIC_OXIDE, 200_000);

        final PeAirIntakeRules.Product[] mercury = PeAirIntakeRules
            .pe$rareProducts(PeAirIntakeRules.DIM_MERCURY, true);
        assertEquals(1, mercury.length);
        assertProduct(mercury[0], PeAirIntakeRules.PRODUCT_MOLTEN_POTASSIUM, 10_000_000);

        final PeAirIntakeRules.Product[] venus = PeAirIntakeRules.pe$rareProducts(PeAirIntakeRules.DIM_VENUS, true);
        assertEquals(5, venus.length);
        assertProduct(venus[0], PeAirIntakeRules.PRODUCT_SULFUR_DIOXIDE, 300_000);
        assertProduct(venus[1], PeAirIntakeRules.PRODUCT_ARGON, 140_000);
        assertProduct(venus[2], PeAirIntakeRules.PRODUCT_CARBON_MONOXIDE, 47_000);
        assertProduct(venus[3], PeAirIntakeRules.PRODUCT_HELIUM, 24_000);
        assertProduct(venus[4], PeAirIntakeRules.PRODUCT_NEON, 14_000);

        final PeAirIntakeRules.Product[] ross128b = PeAirIntakeRules
            .pe$rareProducts(PeAirIntakeRules.DIM_ROSS128B, true);
        assertEquals(5, ross128b.length);
        assertProduct(ross128b[0], PeAirIntakeRules.PRODUCT_NEON, 1_600_000);
        assertProduct(ross128b[1], PeAirIntakeRules.PRODUCT_ARGON, 300_000);
        assertProduct(ross128b[2], PeAirIntakeRules.PRODUCT_METHANE, 80_000);
        assertProduct(ross128b[3], PeAirIntakeRules.PRODUCT_NITROUS_OXIDE, 20_000);
        assertProduct(ross128b[4], PeAirIntakeRules.PRODUCT_CARBON_MONOXIDE, 10_000);

        final PeAirIntakeRules.Product[] ross128ba = PeAirIntakeRules
            .pe$rareProducts(PeAirIntakeRules.DIM_ROSS128BA, true);
        assertEquals(4, ross128ba.length);
        assertProduct(ross128ba[0], PeAirIntakeRules.PRODUCT_MOLTEN_POTASSIUM, 20_000_000);
        assertProduct(ross128ba[1], PeAirIntakeRules.PRODUCT_MOLTEN_IRON, 16_000_000);
        assertProduct(ross128ba[2], PeAirIntakeRules.PRODUCT_MOLTEN_CALCIUM, 3_000_000);
        assertProduct(ross128ba[3], PeAirIntakeRules.PRODUCT_MOLTEN_SILICON, 1_000_000);

        final PeAirIntakeRules.Product[] barnardC = PeAirIntakeRules
            .pe$rareProducts(PeAirIntakeRules.DIM_BARNARD_C, true);
        assertEquals(3, barnardC.length);
        assertProduct(barnardC[0], PeAirIntakeRules.PRODUCT_XENOXENE, 120_000_000);
        assertProduct(barnardC[1], PeAirIntakeRules.PRODUCT_MOLTEN_MAGNESIUM, 16_000_000);
        assertProduct(barnardC[2], PeAirIntakeRules.PRODUCT_MOLTEN_IRON, 4_000_000);
    }

    /** 维度键 = 标记优先、空槽按方块所在维度；表外的标记键原样返回（由表答空输出）。 */
    @Test
    public void theDimensionKeyIsTheMarkerOrTheDimension() {
        assertEquals(PeAirIntakeRules.DIM_OVERWORLD, PeAirIntakeRules.pe$dimensionKeyFor(null, 0));
        assertEquals(PeAirIntakeRules.DIM_NETHER, PeAirIntakeRules.pe$dimensionKeyFor(null, -1));
        assertEquals(PeAirIntakeRules.DIM_END, PeAirIntakeRules.pe$dimensionKeyFor(null, 1));
        assertEquals(PeAirIntakeRules.DIM_OVERWORLD, PeAirIntakeRules.pe$dimensionKeyFor("", 42));
        // 标记优先：站在主世界放一枚暮色标记，查的就是暮色的表。
        assertEquals(PeAirIntakeRules.DIM_TWILIGHT, PeAirIntakeRules.pe$dimensionKeyFor("TF", 0));
        // 表外的键不折叠成主世界（"其它任何维度键 = 空输出"靠的是这一点）。
        assertEquals("De", PeAirIntakeRules.pe$dimensionKeyFor("De", 0));
        assertEquals(PeAirIntakeRules.DIM_UNDERDARK, PeAirIntakeRules.pe$dimensionKeyFor("DD", 0));
        // 20 个键全量往返：标记给的键与表里那一行必须同名。
        for (String key : PeAirIntakeRules.PE_RARE_DIMENSIONS) {
            assertEquals(key, PeAirIntakeRules.pe$dimensionKeyFor(key, 0));
        }
    }

    /**
     * 提示行：{@code Me}/{@code Ra}/{@code BC} 的表面溅射、{@code BC} 的异常、{@code BF} 的悖论、{@code VB} 的离子化大气。
     *
     * <p>提示<b>只影响显示</b>：橙/蓝两种颜色各自对上，且 {@code BC} 的产物仍是三条（提示不进产物表）。</p>
     */
    @Test
    public void theNotesAreDisplayOnly() {
        assertNotes(PeAirIntakeRules.DIM_MERCURY, PeAirIntakeRules.NOTE_SPUTTER);
        assertNotes(PeAirIntakeRules.DIM_ROSS128BA, PeAirIntakeRules.NOTE_SPUTTER);
        assertNotes(PeAirIntakeRules.DIM_BARNARD_C, PeAirIntakeRules.NOTE_SPUTTER, PeAirIntakeRules.NOTE_ANOMALY);
        assertNotes(PeAirIntakeRules.DIM_BARNARD_F, PeAirIntakeRules.NOTE_PARADOX);
        assertNotes(PeAirIntakeRules.DIM_VEGA_B, PeAirIntakeRules.NOTE_IONIZED_ATMOSPHERE);
        assertEquals(0, PeAirIntakeRules.pe$rareNotes(PeAirIntakeRules.DIM_OVERWORLD).length);
        assertEquals(0, PeAirIntakeRules.pe$rareNotes(PeAirIntakeRules.DIM_UNDERDARK).length);
        assertEquals(0, PeAirIntakeRules.pe$rareNotes(null).length);
        assertEquals(0, PeAirIntakeRules.pe$rareNotes("").length);
        assertEquals(
            PeAirIntakeRules.NOTE_COLOR_ORANGE,
            PeAirIntakeRules.pe$rareNotes(PeAirIntakeRules.DIM_MERCURY)[0].color);
        assertEquals(
            PeAirIntakeRules.NOTE_COLOR_BLUE,
            PeAirIntakeRules.pe$rareNotes(PeAirIntakeRules.DIM_BARNARD_C)[1].color);
        // 提示不影响产出：巴纳德C 仍是三条、巴纳德F 仍是空表。
        assertEquals(3, PeAirIntakeRules.pe$rareProducts(PeAirIntakeRules.DIM_BARNARD_C, true).length);
        assertEquals(0, PeAirIntakeRules.pe$rareProducts(PeAirIntakeRules.DIM_BARNARD_F, true).length);
    }

    /**
     * <b>两张单位表始终一致</b>：{@code perTick} 是 {@code perSecond / 20} 的向下取整，投递量就是 {@code perSecond}。
     *
     * <p>旧版要求"全部整除 20"，本切片放开后 {@code DD} 是反例；主世界/下界/末地这三张表仍整除 20，所以那三张的
     * 每 tick 数继续逐条钉一遍（{@code 524 / 1,818 / 934,000 / 114 / 9} 这些数是规格 ÷20 的结果）。</p>
     */
    @Test
    public void everyRareRateKeepsBothUnitsAndNeverTruncatesTheDelivery() {
        for (String key : PeAirIntakeRules.PE_RARE_DIMENSIONS) {
            for (boolean snl : new boolean[] { true, false }) {
                for (PeAirIntakeRules.Product product : PeAirIntakeRules.pe$rareProducts(key, snl)) {
                    final String where = key + " (snl=" + snl + ") " + product.token;
                    assertTrue(where + ": perSecond must be positive", product.perSecond > 0);
                    assertEquals(where + ": perTick is perSecond / 20 rounded down",
                        product.perSecond / PeAirIntakeRules.PE_TICKS_PER_FILL, product.perTick);
                    assertEquals(where + ": one delivery is exactly perSecond", product.perSecond,
                        product.perDelivery());
                }
            }
        }
        // 三张老表仍然整除 20（规格里 650,000,000 与 2,200,000,000 那些数都能被 20 除尽）。
        for (String key : new String[] { PeAirIntakeRules.DIM_OVERWORLD, PeAirIntakeRules.DIM_NETHER,
            PeAirIntakeRules.DIM_END }) {
            for (PeAirIntakeRules.Product product : PeAirIntakeRules.pe$rareProducts(key, true)) {
                assertEquals(key + " " + product.token, 0,
                    product.perSecond % PeAirIntakeRules.PE_TICKS_PER_FILL);
            }
        }
        final PeAirIntakeRules.Product[] overworld = PeAirIntakeRules
            .pe$rareProducts(PeAirIntakeRules.DIM_OVERWORLD, false);
        assertEquals(524, overworld[0].perTick);
        assertEquals(1_818, overworld[1].perTick);
        assertEquals(934_000, overworld[2].perTick);
        assertEquals(114, overworld[3].perTick);
        assertEquals(9, overworld[4].perTick);
        final PeAirIntakeRules.Product[] nether = PeAirIntakeRules
            .pe$rareProducts(PeAirIntakeRules.DIM_NETHER, false);
        assertEquals(8_000_000, nether[0].perTick);
        assertEquals(36_000_000, nether[1].perTick);
        assertEquals(66_000_000, nether[2].perTick);
        final PeAirIntakeRules.Product[] end = PeAirIntakeRules.pe$rareProducts(PeAirIntakeRules.DIM_END, true);
        assertEquals(20_000_000, end[0].perTick);
        assertEquals(5_000_000, end[1].perTick);
        assertEquals(6_000_000, end[2].perTick);
        assertEquals(500_000, end[3].perTick);
        assertEquals(500_000, end[4].perTick);
        assertEquals(500_000, end[5].perTick);
    }

    /**
     * <b>只有泛银河走多气直排。</b>暗/红两档的稀有档保持旧行为（单项稀有气进罐），所以判据必须按方块 token 答 false。
     */
    @Test
    public void onlyThePanGalacticTierTakesTheMultiGasOutlet() {
        assertTrue(PeAirIntakeRules.pe$multiRareSupported(PeAirIntakeRules.BLOCK_PAN));
        assertFalse(PeAirIntakeRules.pe$multiRareSupported(PeAirIntakeRules.BLOCK_DARK));
        assertFalse(PeAirIntakeRules.pe$multiRareSupported(PeAirIntakeRules.BLOCK_RED));
        assertFalse(PeAirIntakeRules.pe$multiRareSupported(null));
        assertFalse(PeAirIntakeRules.pe$multiRareSupported(""));
        assertFalse(PeAirIntakeRules.pe$multiRareSupported("Pan_Galactic"));
        // 组合判据：泛银河 + 稀有才是多气直排；泛银河的气态/液态与暗红的一切模式都不是。
        assertTrue(PeAirIntakeRules.pe$multiRareTier(PeAirIntakeRules.BLOCK_PAN, PeAirIntakeRules.PE_AIR_MODE_RARE));
        assertFalse(PeAirIntakeRules.pe$multiRareTier(PeAirIntakeRules.BLOCK_PAN, PeAirIntakeRules.PE_AIR_MODE_GAS));
        assertFalse(PeAirIntakeRules.pe$multiRareTier(PeAirIntakeRules.BLOCK_PAN, PeAirIntakeRules.PE_AIR_MODE_LIQUID));
        assertFalse(PeAirIntakeRules.pe$multiRareTier(PeAirIntakeRules.BLOCK_DARK, PeAirIntakeRules.PE_AIR_MODE_RARE));
        assertFalse(PeAirIntakeRules.pe$multiRareTier(PeAirIntakeRules.BLOCK_RED, PeAirIntakeRules.PE_AIR_MODE_RARE));
        // 越界模式先归一成气态（与 normalizeAirMode 同一条），所以不会误判成稀有档。
        assertFalse(PeAirIntakeRules.pe$multiRareTier(PeAirIntakeRules.BLOCK_PAN, 99));
        assertFalse(PeAirIntakeRules.pe$multiRareTier(null, PeAirIntakeRules.PE_AIR_MODE_RARE));
    }

    /**
     * <b>未装 SNL 的末地回落：退成主世界那五条。</b>
     *
     * <p>宿主口径（2026-11-11）：末地稀有档的六条产物是"在末地空气之上再分出来的"，SNL 缺席时那套材质不在，
     * 整档退成 {@code PE_PRODUCTS_OVERWORLD}（氦 / 氖 / 氩 / 氪 / 氙）——宁可给一组真能产出的稀有气，
     * 也不要合成一条凑数的气态空气。其余 19 个键不看 SNL，所以它们的表在两种情况下是同一个数组。</p>
     */
    @Test
    public void theEndFallsBackToTheOverworldProductsWithoutSnl() {
        final PeAirIntakeRules.Product[] without = PeAirIntakeRules
            .pe$rareProducts(PeAirIntakeRules.DIM_END, false);
        // 与主世界那一组是同一个数组（不复制、不改写），且五条齐全。
        assertSame(PeAirIntakeRules.pe$rareProducts(PeAirIntakeRules.DIM_OVERWORLD, false), without);
        assertEquals(5, without.length);
        assertEquals(PeAirIntakeRules.PRODUCT_HELIUM, without[0].token);
        assertEquals(PeAirIntakeRules.PRODUCT_XENON, without[4].token);
        // 装了 SNL 的末地那一支仍是六条，且与回落组不是同一个数组。
        assertEquals(6, PeAirIntakeRules.pe$rareProducts(PeAirIntakeRules.DIM_END, true).length);
        assertNotSame(PeAirIntakeRules.pe$rareProducts(PeAirIntakeRules.DIM_END, true), without);
        // 旧的那条"合成气态空气"的回落常量只留作历史断言：它仍是六条之和。
        int sum = 0;
        for (PeAirIntakeRules.Product product : PeAirIntakeRules
            .pe$rareProducts(PeAirIntakeRules.DIM_END, true)) {
            sum += product.perSecond;
        }
        assertEquals(sum, PeAirIntakeRules.PE_END_FALLBACK_PER_SECOND);
        assertEquals(650_000_000, PeAirIntakeRules.PE_END_FALLBACK_PER_SECOND);
        // 其余 19 个键不看 SNL。
        for (String key : PeAirIntakeRules.PE_RARE_DIMENSIONS) {
            if (PeAirIntakeRules.DIM_END.equals(key)) continue;
            assertSame(key, PeAirIntakeRules.pe$rareProducts(key, true),
                PeAirIntakeRules.pe$rareProducts(key, false));
        }
    }

    /** 一条产物表的断言：token 与两个速率单位必须同时对上（只对上秒钟那个数会漏掉 ÷20 的错）。 */
    private static void assertProduct(PeAirIntakeRules.Product product, String token, int perSecond) {
        assertEquals(token, product.token);
        assertEquals(token + " perSecond", perSecond, product.perSecond);
        assertEquals(token + " perTick", perSecond / PeAirIntakeRules.PE_TICKS_PER_FILL, product.perTick);
        assertEquals(token + " perDelivery", perSecond, product.perDelivery());
    }

    /** 一组提示行的断言：token 逐个对上，颜色各自属于三个合法值之一。 */
    private static void assertNotes(String dimensionKey, String... tokens) {
        final PeAirIntakeRules.Note[] notes = PeAirIntakeRules.pe$rareNotes(dimensionKey);
        assertEquals(dimensionKey + " note count", tokens.length, notes.length);
        for (int i = 0; i < tokens.length; i++) {
            assertEquals(dimensionKey + " note " + i, tokens[i], notes[i].token);
            final String color = notes[i].color;
            assertTrue(
                dimensionKey + " note " + i + " color",
                PeAirIntakeRules.NOTE_COLOR_ORANGE.equals(color) || PeAirIntakeRules.NOTE_COLOR_BLUE.equals(color)
                    || PeAirIntakeRules.NOTE_COLOR_DIM.equals(color));
        }
    }
}
