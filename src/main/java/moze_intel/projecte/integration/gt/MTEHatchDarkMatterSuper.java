package moze_intel.projecte.integration.gt;

import java.util.Set;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;

/**
 * The dark matter super hatch - the first of the three blocks of the line (dark matter / red matter / pan-galactic)
 * and the reference implementation of {@link MTEHatchProjectEBase}.
 *
 * <p>It is one GT machine-block meta id ({@code GregTechAPI.METATILEENTITIES[id]}, see {@link GTContent}); its item
 * form is GT's own machine block with that meta ({@code MetaTileEntity.java:186-188}), so nothing new is registered
 * into the item registry and NEI lists it with the other hatches.</p>
 *
 * <p><b>No texture of its own - on purpose.</b> The block renders exactly like any other GT hatch: the background is
 * the casing {@code MTEHatch.getTexture} takes from
 * {@code Textures.BlockIcons.casingTexturePages[texturePage][textureIndex]}, which {@code updateTexture(casing)} fills
 * on every structure check ({@link HatchRoles#pe$attach}, :131 for the block and :147 for every port), and the
 * overlay comes from {@code MTEHatchOutputBus.getTexturesActive/Inactive}. The {@code pe_super_hatch_*.png}
 * placeholders stay in the assets, unreferenced, for a later wave that wants a dedicated icon for the <em>item</em>
 * form; the custom {@code IIconContainer} that used to sit here is gone, because an icon for a texture the block
 * never renders is a missing texture, and overriding {@code getTextures*} with it hid the casing look the host
 * structure expects.</p>
 *
 * <p><b>Role 36 (the IC2 reactor module) is carried by this block</b> - {@link HatchRole#SELF_CONTROL_REACTOR}: with the
 * module on and the block attached to any face of an IC2 reactor, that reactor is regulated. At 100% of its heat capacity
 * the explosion is intercepted and the reactor is stopped at once; while it is stopped its heat falls by t% of the current
 * heat per second, where t is the number of seconds it has been stopped; and it only runs again once that heat is at or
 * below the <b>restart temperature</b> this block stores
 * ({@code MTEHatchProjectEBase#NBT_REACTOR_THRESHOLD}, 10..90% of the hull's own heat capacity, default 50%, step 5) -
 * that number is the point the reactor is resumed at, never the point it trips at. The block's second mode, the overclock
 * radiator ({@code MTEHatchProjectEBase#NBT_REACTOR_OVERCLOCK}), pins the heat at 0 instead and multiplies the reactor's
 * EU output by the average remaining durability of every fuel rod inside it.</p>
 *
 * <p>The row is detached ({@link MTEHatchProjectEBase#pe$detached}): it reaches no GT list and its activation does not
 * depend on a structure check. <b>It ships switched off</b> - a reactor row takes over another block's reactor, so
 * nothing may arm it on its own and the panel switch is the only way on. The whole setup is that switch plus the block
 * touching any neighbouring face of the reactor.</p>
 *
 * <p><b>Role 40 is carried by this block</b> - {@link HatchRole#BLOOD_TIDE_DARK_MATTER}: with the module on, and the block
 * standing next to a BloodMagic altar ({@code WayofTime.alchemicalWizardry.common.tileEntity.TEAltar}), the altar's input
 * and output limits are removed and it may move int32-magnitude life essence per tick. The row is detached
 * ({@link MTEHatchProjectEBase#pe$detached}): no GT list, no structure check, and it ships switched off like the altar
 * rows of the other two blocks - {@code pe$armAltarRow} only records that an altar was seen, it never writes the bit.</p>
 */
public class MTEHatchDarkMatterSuper extends MTEHatchProjectEBase {

    /** Metadata name; GT turns it into {@code gt.blockmachines.<name>.name} for the item name. */
    public static final String PE_META_NAME = "pe.super_hatch.dark_matter";
    /** Literal name; GT stores it in its language manager ({@code CommonMetaTileEntity.java:98}). */
    public static final String PE_DISPLAY_NAME = "Dark Matter Super Hatch";
    /** Tier of the block itself (structure tier check); the ME side is tier independent. */
    public static final int PE_TIER = 6;
    public static final int PE_SLOTS = 16;
    /**
     * 角色 15 的罐容量（L）：256,000，按 {@link #PE_AIR_PER_SECOND} 计 10 s 灌满（PLAN §0 第 3 条）。
     * 三档共用一个端口类，数值由方块答（{@link #pe$airIntakeCapacity()}），所以这一档的规格只写在这里。
     */
    public static final int PE_AIR_CAPACITY = PeAirIntakeRules.PE_CAPACITY_DARK;
    /** 角色 15 每 20 tick 灌入的量（L）：25,600 = 容量 / 10。 */
    public static final int PE_AIR_PER_SECOND = PeAirIntakeRules.PE_PER_SECOND_DARK;
    /**
     * 角色 15 的免堵半径：±2，即 5x5x5 内任意一格空气即可产气（{@link MTEHatchProjectEBase#pe$airClearancePasses()}）。
     * 暗物质档的 5x5x5 与消声仓那一档的判据是同一个数，但本波只有进气仓读它（PLAN §0.0 HOLD 1）。
     */
    public static final int PE_AIR_RADIUS = PeAirIntakeRules.PE_RADIUS_DARK;
    /**
     * 角色 7（消声仓）的减污比例：<b>本档固定 75%</b>（千分比 750），不再走 GT 的 {@code 100-12.5×(tier-1)}
     * （PLAN §0 第 2 条 + §3.5；数值与 {@link PeMufflerRefund} 同一份）。端口的
     * {@code calculatePollutionReduction} 拿它算出"还排出去 25%"。
     */
    public static final int PE_MUFFLER_REDUCTION_PERMILLE = PeMufflerRefund.PE_REDUCE_PERMILLE_DARK;
    /** 角色 7 的触发概率：<b>1%</b>（万分比 100，PLAN §0.0 HOLD 1 v4-b 第一步）。 */
    public static final int PE_MUFFLER_CHANCE_PERMYRIAD = PeMufflerRefund.PE_CHANCE_PERMYRIAD_DARK;
    /** 角色 7 的返还率：命中时按本批实际消耗的 <b>0.1%</b>（千分比 1；万分比写法 10，v4-b 第二步）。 */
    public static final int PE_MUFFLER_REFUND_PERMILLE = PeMufflerRefund.PE_REFUND_PERMILLE_DARK;
    /**
     * Role 2's manual input grid on this block: <b>121</b>, i.e. 11x11 - the largest of the line, because this is the block
     * the player loads by hand (wave 25 turned it from the ME output block into the manual input one). The other two carry
     * 16 (4x4).
     */
    public static final int PE_MANUAL_SLOTS = 121;
    /**
     * Role 50's daisy cap: how many pure daisies this block's white daisy field counts, and therefore the divisor of its
     * rate - 8 matches every {@code max(1, 1200/n)} ticks, i.e. 8 per second at this cap of 60.
     */
    public static final int PE_DAISY_CAP = 60;
    /**
     * 角色 51 的机器槽数：这一档的 {@code N} 按它们求和，并行度取 {@code N} / {@code N*N} / {@code N^4}
     * （见 {@link PeViolentMoon#pe$parallelFor(int, int)}），所以槽数就是档位本身。
     */
    public static final int PE_VIOLENT_MOON_SLOTS = 1;
    /** Role 51's machine kinds on this block, as {@code PeBotaniaRecipes.PE_MACHINE_*} values: the petal apothecary. */
    public static final int[] PE_VIOLENT_MOON_KINDS = new int[] {
        PeBotaniaRecipes.PE_MACHINE_PETAL_APOTHECARY };
    /**
     * 角色 52 的奥术区个数：本档只有一个 3x9 区，即一枚工作台槽加一个法杖槽在前、27 格幽灵样板在后
     * （见 {@link MTEHatchThaumcraftArcanePort#pe$inventorySize(int)}，本档 {@code 29} 格）。
     */
    public static final int PE_ARCANE_AREAS = 1;

    /**
     * Role 8's time multiplier of this tier, in percent: {@value #PE_DEFAULT_MAINTENANCE_PERCENT} means "the recipe
     * GregTech computed", lower shortens it and higher stretches it.
     */
    public static final int PE_DEFAULT_MAINTENANCE_PERCENT = 100;
    /** Lower end of the configurable range: 80% of the original duration. */
    public static final int PE_MIN_MAINTENANCE_PERCENT = 80;
    /** Upper end: 120% of the original duration. */
    public static final int PE_MAX_MAINTENANCE_PERCENT = 120;
    /** Step of one click on the GUI's multiplier row; a Shift click takes five of them. */
    public static final int PE_MAINTENANCE_STEP = 5;

    /**
     * <b>Twenty-five rows: the whole line except the debug data hatch</b> (18, which only the celestial chamber carries), the
     * retired essentia row (6: the wanted family exists only as goodgenerator's Thaumcraft tile entities, see
     * {@link HatchRole#ESSENTIA_OUTPUT_ME}) and the celestial module rows 20-28 this block does not carry. Role 8 is the
     * configurable maintenance tier on this block.
     *
     * <p><b>Wave 25 widened this block from "ME in, ME out" to "manual in, wireless out"</b> ({@code PLAN-super-hatch-wave25}
     * §2.1): the pattern row (1), the ME item output (4), the ME fluid output (5) and the ME stocking input (3) are gone,
     * so nothing on this block touches the ME network any more, and the three rows it now owns are the last three of the
     * table - {@link HatchRole#WIRELESS_SEND_BUS} (items out, 121 slots of cache),
     * {@link HatchRole#MANUAL_FLUID_INPUT} (25 fluid tanks filled by hand) and {@link HatchRole#WIRELESS_SEND_HATCH} (the
     * wireless fluid half of the same binding). Nothing else of the set moved.</p>
     */
    private static final Set<HatchRole> PE_SUPPORTED = HatchRole.setOf(
        HatchRole.MANUAL_INPUT_4X4,
        HatchRole.MUFFLER,
        HatchRole.MAINTENANCE,
        HatchRole.UNCERTAINTY_PARSER,
        HatchRole.CATALYST,
        HatchRole.BULK_CATALYST,
        HatchRole.DATA_ORB,
        HatchRole.DATA_ACCESS,
        HatchRole.WATER_INTAKE,
        HatchRole.AIR_INTAKE,
        HatchRole.CLOUD_CLIENT,
        HatchRole.CLOUD_SERVER,
        HatchRole.INFINITE_PARALLEL,
        // 角色 33：石化模块，只由这一个方块携带（优先级最低的那一档，见 HatchRole#PETROCHEM_DARK_MATTER）。
        HatchRole.PETROCHEM_DARK_MATTER,
        // 角色 36：IC2 反应堆模块「核能自控」，只由这一个方块携带（detached 族，见 HatchRole.Target#PRIVATE_IC2_REACTOR）。
        HatchRole.SELF_CONTROL_REACTOR,
        // 角色 40：BloodMagic 模块「血潮」，只由这一个方块携带（detached 族，见 HatchRole.Target#PRIVATE_BLOOD_ALTAR）。
        HatchRole.BLOOD_TIDE_DARK_MATTER,
        // 角色 44：Botania 模块「暗物质 游离魔力负压仓」——太阳花 + 夜颠茄产魔、7x7x7 枯萎扫场，只由这一个方块携带
        // （私族，见 HatchRole.Target#PRIVATE_BOTANIA）。上限 256/256 是模块的常数，不随档位变，所以这里没有覆写。
        HatchRole.MANA_VACUUM_DARK,
        // 角色 50：Botania 模块「白雏菊田」，本档的点数上限是 60 朵（私族，见 HatchRole.Target#PRIVATE_BOTANIA）。
        HatchRole.PURE_DAISY_FIELD,
        // 角色 51：Botania 模块「Vazkii的暴力之月」，暗物质档 1 个机器槽、只收花药台（私族，见 HatchRole.Target#PRIVATE_BOTANIA）。
        HatchRole.VIOLENT_MOON,
        // 角色 52：神秘时代模块「奥术核心」——一个 3x9 幽灵样板区，前置一枚奥术工作台与一根法杖（私族，见
        // HatchRole.Target#PRIVATE_THAUMCRAFT）。本档不带坩埚区（{@link #pe$crucibleAreas()} 保持基类默认 0）。
        HatchRole.AURA_CORE_ARCANE,
        // 角色 60：连续统化·连续化（名字即档位）。本档是第一层——只把热折扣按曲线取，即高炉词条从「每 900K −5%」变成
        // 「每 1K −0.0057%」；深度由方块类决定（PeContinuum.gradeOf），所以这一行在三个方块上没有参数。
        HatchRole.CONTINUUM_MECHANICS,
        // 角色 63：地下油田模块的<b>第一档「地脉保护单元」</b>——护住本区块的虚拟油田、每 30 秒花掉 1 暗物质把存量抬
        // 5%（上限是该流体配置最大值的 1 倍，示数 750 的流体即抬到 750）。三档共用一个角色，档位由本类的 pe$oilFieldTier() 回答（见 HatchRole#OIL_FIELD_GUARD）。
        HatchRole.OIL_FIELD_GUARD,
        // 角色 64：无线发送总线——本方块的物品输出口，121 格缓存，投递到玩家绑定的坐标（没绑定就玩家手动取）。它同时替掉了
        // 角色 4 原先承担的那一件事：HatchRoles.pe$attach 的「本方块是不是主机的输出总线」判定读的是「有没有 OUTPUT_BUS 族
        // 的行注册着」（HatchRoles.java:213-224），所以本行注册着，主机就照样把本方块收进 mOutputBusses，GT 的
        // MTEMultiBlockBase.addOutputPartial（:1638-1659）就照样遍历到它。真正收下产物的是端口那份 storePartial：方块自己的
        // 那一份仍只认角色 4（MTEHatchProjectEBase.java:7798），本档没有角色 4，所以它照旧答 false。
        // 见 HatchRole#WIRELESS_SEND_BUS。
        HatchRole.WIRELESS_SEND_BUS,
        // 角色 65：人工输入仓——玩家自己往里灌的 25 个流体罐，每罐 12,800,000 mB（见 HatchRole#MANUAL_FLUID_INPUT）。
        HatchRole.MANUAL_FLUID_INPUT,
        // 角色 66：人工发送仓——同一份绑定上的流体无线输出，25 罐 × 12,800,000 mB（见 HatchRole#WIRELESS_SEND_HATCH）。
        HatchRole.WIRELESS_SEND_HATCH);

    private static final String[] PE_DESCRIPTION = new String[] {
        "Super hatch, tier 6: one block, several GregTech hatch roles",
        "25 of the line's 67 roles, from the manual inputs to the wireless sends",
        "Right-click: the role switches, saved per block" };

    public MTEHatchDarkMatterSuper(int aID, String aName, String aNameRegional, int aTier) {
        super(aID, aName, aNameRegional, aTier, PE_SLOTS, PE_DESCRIPTION);
    }

    public MTEHatchDarkMatterSuper(String aName, int aTier, String[] aDescription, ITexture[][][] aTextures) {
        super(aName, aTier, PE_SLOTS, aDescription, aTextures);
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchDarkMatterSuper(mName, mTier, mDescriptionArray, mTextures);
    }

    @Override
    protected Set<HatchRole> pe$supportedRoles() {
        return PE_SUPPORTED;
    }

    // ---------------------------------------------------------------- 角色 15 的三档数值（进气仓）

    /** 角色 15 的罐容量：256,000 L。 */
    @Override
    public int pe$airIntakeCapacity() {
        return PE_AIR_CAPACITY;
    }

    /** 角色 15 的速率：25,600 L / 20 tick（= 容量 / 10）。 */
    @Override
    public int pe$airIntakePerSecond() {
        return PE_AIR_PER_SECOND;
    }

    /** 角色 15 的免堵半径：±2（5x5x5 内任意一格空气即可产气）。 */
    @Override
    public int pe$airClearanceRadius() {
        return PE_AIR_RADIUS;
    }

    // ---------------------------------------------------------------- 角色 7 的三档数值（消声仓，v4-b）

    /** 角色 7 的减污比例：750‰，即还排出去 25%。 */
    @Override
    public int pe$mufflerReductionPermille() {
        return PE_MUFFLER_REDUCTION_PERMILLE;
    }

    /** 角色 7 的触发概率：100/10000，即 1%。 */
    @Override
    public int pe$mufflerChancePermyriad() {
        return PE_MUFFLER_CHANCE_PERMYRIAD;
    }

    /** 角色 7 的返还率：1‰，即命中时返还本批消耗量的 0.1%（逐类型向下取整）。 */
    @Override
    public int pe$mufflerRefundPermille() {
        return PE_MUFFLER_REFUND_PERMILLE;
    }

    /** Role 2's grid on this block: 11x11 ({@link #PE_MANUAL_SLOTS}), the hand-loading half of wave 25. */
    @Override
    protected int pe$manualSlots() {
        return PE_MANUAL_SLOTS;
    }

    /**
     * <b>This is the one block of the three that pulls from its neighbours.</b> The user's specification names
     * «accepts automatic input» for the dark matter hatch alone; the red matter and pan-galactic rows only fix the
     * 4x4 = 16 slots and say nothing about a neighbour scan, so they keep the base answer and never scan
     * ({@link #pe$tickManualSuction}).
     */
    @Override
    protected boolean pe$manualSuction() {
        return true;
    }
    /** Role 65's row on this block: the 5x5 = 25 fluid tanks of the manual fluid input, 12,800,000 mB each. */
    public static final int PE_MANUAL_FLUID_SLOTS = 25;

    /**
     * Role 65's width on this block: 25 tanks ({@link #PE_MANUAL_FLUID_SLOTS}). The base answers 0, which means "this block
     * carries no manual fluid input at all" - the red matter and the pan-galactic hatch keep that answer, so only this row
     * ever builds {@code MTEHatchManualFluidInputPort}.
     */
    @Override
    protected int pe$manualFluidSlots() {
        return PE_MANUAL_FLUID_SLOTS;
    }

    /** Role 50's field size on this block, see {@link MTEHatchDaisyFieldPort#pe$periodTicks(int, int)}. */
    @Override
    protected int pe$daisyCap() {
        return PE_DAISY_CAP;
    }

    /** Role 51's tier of the line: one machine slot, i.e. parallelism {@code N} ({@link PeViolentMoon#pe$parallelFor}). */
    @Override
    protected int pe$violentMoonSlots() {
        return PE_VIOLENT_MOON_SLOTS;
    }

    /** Role 51's machine kinds on this block: the petal apothecary alone, its rows carrying no mana. */
    @Override
    protected int[] pe$violentMoonKinds() {
        return PE_VIOLENT_MOON_KINDS;
    }

    /** Role 52's one arcane area on this block, see {@link MTEHatchThaumcraftArcanePort}. */
    @Override
    protected int pe$arcaneAreas() {
        return PE_ARCANE_AREAS;
    }

    // ---------------------------------------------------------------- 角色 63 的档位（地下油田模块）

    /**
     * <b>这一档是「地脉保护单元」：档 0。</b>护住本区块的虚拟油田（抽取时只出油、存量不减），每 30 秒消耗 1 暗物质把该格
     * 存量抬当前值的 5%，上限是该流体配置最大值的 1 倍。逐项数值在 {@link PeOilFieldGuard} 里，本类只答"我是第几档"。
     */
    @Override
    public int pe$oilFieldTier() {
        return 0;
    }

    /**
     * <b>The configurable tier's range:</b> 80%..120% of the recipe GregTech computed, with the step the GUI's multiplier
     * row moves by. The parameter itself is the base class's ({@link #pe$maintenancePercent()}), so every writer goes
     * through one clamp.
     */
    @Override
    public final int pe$maintenanceMinPercent() {
        return PE_MIN_MAINTENANCE_PERCENT;
    }

    @Override
    public final int pe$maintenanceMaxPercent() {
        return PE_MAX_MAINTENANCE_PERCENT;
    }

    @Override
    public final int pe$maintenanceStep() {
        return PE_MAINTENANCE_STEP;
    }
    /**
     * Role 64's cache on this block: <b>121 item slots</b>, the 11x11 grid the manual input row also uses (wave 25 D4 -
     * the send bus is the same order of magnitude as the input bus it replaced).
     */
    public static final int PE_WIRELESS_SEND_SLOTS = 121;
    /**
     * Role 66's cache on this block: <b>25 fluid tanks</b> of {@link MTEHatchWirelessSendHatchPort#PE_TANK_SIZE}
     * (12,800,000 mB) each, i.e. the same 25 x 12.8M mB the manual fluid input row carries (wave 25 D4).
     */
    public static final int PE_WIRELESS_SEND_HATCH_TANKS = 25;

    /** Role 64's cache size on this block, see {@link #PE_WIRELESS_SEND_SLOTS}. */
    @Override
    protected int pe$wirelessSendSlots() {
        return PE_WIRELESS_SEND_SLOTS;
    }

    /** Role 66's tank count on this block, see {@link #PE_WIRELESS_SEND_HATCH_TANKS}. */
    @Override
    protected int pe$wirelessSendHatchSlots() {
        return PE_WIRELESS_SEND_HATCH_TANKS;
    }
}
