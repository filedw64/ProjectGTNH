package moze_intel.projecte.integration.gt;

import java.util.Set;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;

/**
 * The red matter ultimate hatch - the second of the three blocks of the line and, together with
 * {@link MTEHatchPanGalactic}, the reason {@link HatchRole} is a table plus a per block supported set instead of one
 * hard coded block. It carries thirty-one of the sixty rows, and every one of those thirty-one has code behind it.
 *
 * <p>What exists today: the block itself, its {@link #pe$supportedRoles()} declaration, the NBT slots of its own
 * parameters and a port for every row the list carries. Row 6 (essentia) is deliberately not on that list: the wanted
 * family exists only as goodgenerator's Thaumcraft tile entities, so there is nothing here to extend, see
 * {@link HatchRole#ESSENTIA_OUTPUT_ME}.</p>
 *
 * <p><b>No texture of its own, and none planned for the block:</b> it renders through the same chain as every other GT
 * hatch - {@code MTEHatchOutputBus.getTexturesActive/Inactive} over the casing background {@code updateTexture(casing)}
 * sets during the structure check - so it matches the hatches around it. The placeholder
 * {@code pe_super_hatch_red_matter.png} stays in the assets, unreferenced, for a wave that wants an icon for the
 * <em>item</em> form.</p>
 *
 * <p>Role 8 (maintenance) on this block is the <i>primordial</i> tier: the host's recipe duration is scaled by this
 * block's time multiplier, {@value #PE_MIN_MAINTENANCE_PERCENT}%..{@value #PE_MAX_MAINTENANCE_PERCENT}% of it
 * ({@code d * pct / 100}), and the arithmetic itself lives in {@link PEMaintenanceDuration}.</p>
 *
 * <p><b>Role 37 is carried by this block</b> - {@link HatchRole#MOX_REACTOR_DREAM}: with the module on, and the block
 * standing next to an IC2 reactor, the reactor is held at 99% of its heat capacity, i.e. at the largest output a MOX
 * reactor gives without melting, and it never stops on its own. The row is detached
 * ({@link MTEHatchProjectEBase#pe$detached}) and owns no GT list. <b>It ships switched off</b>: a reactor row takes over
 * another block's reactor, so nothing may arm it on its own and the panel switch is the only way on.</p>
 *
 * <p><b>Role 41 is carried by this block</b> - {@link HatchRole#ALTAR_OVERCLOCK_RED_MATTER}: with the module on, and the
 * block standing next to a BloodMagic altar ({@code WayofTime.alchemicalWizardry.common.tileEntity.TEAltar}), the altar's
 * capacity and its owner's soul network are widened to int32 and every rune adds 64. The row is detached, owns no GT
 * list, ships switched off like the altar rows of the other two blocks ({@code pe$armAltarRow} only records that an altar
 * was seen), and owns this block's BloodMagic input slots ({@code MTEHatchBloodInputPort}).</p>
 *
 * <p><b>Role 58 is carried by this block</b> - {@link HatchRole#BEE_EDEN_RED}, the bee module of the line: the two gene
 * slots, a breeding slot that also takes the mutation block, the swarm panel and the comb payout behind it, served by
 * the block's own ports of the private family {@link HatchRole.Target#PRIVATE_BEE_WORLD}. That family has no host, so
 * nothing here reaches a GT list, and the row is not one of the {@code pe$detached} rows either - it ships switched off
 * and the panel is its only switch. Row 59 is the same module on the celestial tier, the pan-galactic block's alone.</p>
 *
 * <p><b>Role 61 is carried by this block</b> - {@link HatchRole#BIOSPHERE_RED}, <i>人造生物圈</i>, the bacterial vat
 * module: a real item slot whose content the block <b>owns</b> (the item leaves the player's hand and lives in
 * {@code MTEHatchProjectEBase#NBT_BIOSPHERE_ITEM} through every save) and the recipe sievert that material stands for,
 * supplied forever without consuming or decaying it. The row reaches no GT list and owns no port: it is
 * {@link HatchRole.Target#OUTPUT_BUS} only so {@code HatchRoles.pe$attach} files this block into the host's
 * {@code mOutputBusses}, which is how the host-side injection finds it and asks {@link PeBioVatModule#pe$bioVatMode}.
 * The pan-galactic block carries the sibling row 62 ({@link HatchRole#HEAVEN_PLAN_PAN}) and this block does not.</p>
 */
public class MTEHatchRedMatterUltimate extends MTEHatchProjectEBase implements PeBioVatModule {

    /** Metadata name; GT turns it into {@code gt.blockmachines.<name>.name} for the item name. */
    public static final String PE_META_NAME = "pe.super_hatch.red_matter";
    /** Literal name; GT stores it in its language manager ({@code CommonMetaTileEntity.java:98}). */
    public static final String PE_DISPLAY_NAME = "Red Matter Ultimate Hatch";
    /** Tier of the block itself (structure tier check); the ME side is tier independent. */
    public static final int PE_TIER = 7;
    public static final int PE_SLOTS = 16;
    /**
     * 角色 15 的罐容量（L）：7,680,000，按 {@link #PE_AIR_PER_SECOND} 计 3 s 灌满（PLAN §0 第 3 条）。
     */
    public static final int PE_AIR_CAPACITY = PeAirIntakeRules.PE_CAPACITY_RED;
    /** 角色 15 每 20 tick 灌入的量（L）：2,560,000 = 容量 / 3（整除无余）。 */
    public static final int PE_AIR_PER_SECOND = PeAirIntakeRules.PE_PER_SECOND_RED;
    /** 角色 15 的免堵半径：±3，即 7x7x7 内任意一格空气即可产气。 */
    public static final int PE_AIR_RADIUS = PeAirIntakeRules.PE_RADIUS_RED;
    /**
     * 角色 7（消声仓）的减污比例：<b>本档固定 87.5%</b>（千分比 875），不再走 GT 的 {@code 100-12.5×(tier-1)}
     * （PLAN §0 第 2 条 + §3.5；数值与 {@link PeMufflerRefund} 同一份）。注意
     * {@code getAveragePollutionPercentage} 会把它截成 {@code 12}，所以 WAILA 显示 12% 而不是 87.5%（R8）。
     */
    public static final int PE_MUFFLER_REDUCTION_PERMILLE = PeMufflerRefund.PE_REDUCE_PERMILLE_RED;
    /** 角色 7 的触发概率：<b>2.5%</b>（万分比 250，PLAN §0.0 HOLD 1 v4-b 第一步）。 */
    public static final int PE_MUFFLER_CHANCE_PERMYRIAD = PeMufflerRefund.PE_CHANCE_PERMYRIAD_RED;
    /** 角色 7 的返还率：命中时按本批实际消耗的 <b>0.5%</b>（千分比 5；万分比写法 50，v4-b 第二步）。 */
    public static final int PE_MUFFLER_REFUND_PERMILLE = PeMufflerRefund.PE_REFUND_PERMILLE_RED;
    /**
     * Role 2's manual input grid on this block: 16, i.e. 4x4. The manual grid is no longer what the tiers are ranked by -
     * the dark matter block carries the 11x11 hand-loading one (121 slots) since wave 25, and the pattern grid is what
     * separates this block ({@link #PE_PATTERN_COUNT}) from the celestial one.
     */
    public static final int PE_MANUAL_SLOTS = 16;
    /**
     * Role 1's pattern slots on this block: <b>576</b> (wave 25; the base class default was 240 and the celestial block is
     * 1152). The port allocates its inventory from this number, so it is a property of the block class - like
     * {@code PE_MANUAL_SLOTS}, never persisted and never synced.
     */
    public static final int PE_PATTERN_COUNT = 576;
    /** Role 3's stocking capacity <b>per channel</b> (item types and fluid types each), the middle tier of the line. */
    public static final int PE_STOCKING_SLOTS = 64;
    /**
     * Role 50's daisy cap on this block: the largest field of the line, 3000 pure daisies - 9 matches every
     * {@code ceil(900/n)} ticks while that period is longer than a second, and {@code max(1, n/5)} per second from 45 up
     * (600 per second at this cap).
     */
    public static final int PE_DAISY_CAP = 3000;
    /**
     * 角色 51 的机器槽数：这一档的 {@code N} 按它们求和，并行度取 {@code N} / {@code N*N} / {@code N^4}
     * （见 {@link PeViolentMoon#pe$parallelFor(int, int)}），所以槽数就是档位本身。
     */
    public static final int PE_VIOLENT_MOON_SLOTS = 2;
    /** Role 51's machine kinds on this block, as {@code PeBotaniaRecipes.PE_MACHINE_*} values: the apothecary and the gateway. */
    public static final int[] PE_VIOLENT_MOON_KINDS = new int[] {
        PeBotaniaRecipes.PE_MACHINE_PETAL_APOTHECARY, PeBotaniaRecipes.PE_MACHINE_ELVEN_GATEWAY };
    /** 角色 47 的样板区个数：这一档只有一个 3x9 区，只读池子的普通灌注行（见 {@link PeAlchemyChambers#pe$rows(int)}）。 */
    public static final int PE_ALCHEMY_AREAS = 1;
    /**
     * 角色 52 的奥术区个数：三个 3x9 区，每区前置一枚工作台槽与一个法杖槽
     * （见 {@link MTEHatchThaumcraftArcanePort#pe$inventorySize(int)}，本档 {@code 87} 格）。
     */
    public static final int PE_ARCANE_AREAS = 3;
    /**
     * 角色 53 的坩埚区个数：一个 3x9 区，区前置一格坩埚（见 {@link MTEHatchThaumcraftCruciblePort#pe$inventorySize(int)}，
     * 本档 {@code 28} 格）。
     */
    public static final int PE_CRUCIBLE_AREAS = 1;

    /**
     * Reserved NBT slot of this block's own parameters: empty for now, written and read so a later wave can put its
     * keys in it without changing where the block keeps them.
     */
    public static final String NBT_ROLE_PARAMS = "peRedMatterParams";
    /**
     * Role 8's time multiplier of this tier, in percent: {@value #PE_DEFAULT_MAINTENANCE_PERCENT} means "the recipe
     * GregTech computed", lower shortens it and higher stretches it.
     */
    public static final int PE_DEFAULT_MAINTENANCE_PERCENT = 100;
    /** Lower end of the configurable range: 50% of the original duration. */
    public static final int PE_MIN_MAINTENANCE_PERCENT = 50;
    /** Upper end: 200% of the original duration - the middle tier's stretch. */
    public static final int PE_MAX_MAINTENANCE_PERCENT = 200;
    /** Step of one click on the GUI's multiplier row; a Shift click takes five of them. */
    public static final int PE_MAINTENANCE_STEP = 5;

    private static final String[] PE_DESCRIPTION = new String[] {
        "Ultimate hatch, tier 7: one block, several GregTech hatch roles",
        "34 of the line's 67 roles, from the ME inputs to the bacterial vat module",
        "Right-click: the role switches, saved per block" };

    /**
     * Roles 1-13 plus the intake/cloud roles 14-17, the universal rows 19/20 and the atomic spectral row 28; role 8 is
     * the primordial maintenance tier on this block. Row 28 is the linear ceil(5n/4) ceiling this block rounds with,
     * while the celestial block keeps the power rule of row 27 ({@link HatchRole#ATOM_SPECTRAL}).
     */
    private static final Set<HatchRole> PE_SUPPORTED = HatchRole.setOf(
        HatchRole.PATTERN_INPUT,
        HatchRole.MANUAL_INPUT_4X4,
        HatchRole.DUAL_INPUT_ME,
        HatchRole.ME_OUTPUT_BUS,
        HatchRole.ME_OUTPUT_HATCH,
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
        HatchRole.PROBABILITY_COLLAPSE,
        HatchRole.ATOM_SPECTRAL,
        // 角色 34：石化模块，只由这一个方块携带（仲裁里压过暗物质那一张，见 HatchRole#PETROCHEM_RED_MATTER）。
        HatchRole.PETROCHEM_RED_MATTER,
        // 角色 37：IC2 反应堆模块「MOX 之梦」，只由这一个方块携带（detached 族，见 HatchRole.Target#PRIVATE_IC2_REACTOR）。
        HatchRole.MOX_REACTOR_DREAM,
        // 角色 41：BloodMagic 模块「祭坛超频」，只由这一个方块携带（detached 族，见 HatchRole.Target#PRIVATE_BLOOD_ALTAR）。
        HatchRole.ALTAR_OVERCLOCK_RED_MATTER,
        // 角色 45：Botania 模块「红物质 超炽热魔力循环阵列」——火红莲 + 启命英 + 增生之种产魔，燃料口与细胞块口各 64 格，
        // 只由这一个方块携带（私族，见 HatchRole.Target#PRIVATE_BOTANIA）。三个上限 1024/64/64 是模块常数，故无覆写。
        HatchRole.ENDOFLAME_ARRAY_RED,
        // 角色 50：Botania 模块「特大白雏菊田」，本档的上限是 3000 朵（私族，见 HatchRole.Target#PRIVATE_BOTANIA）。
        HatchRole.PURE_DAISY_FIELD,
        // 角色 51：Botania 模块「Vazkii的暴力之月」，红物质档 2 个机器槽、收花药台与精灵门（私族）。
        HatchRole.VIOLENT_MOON,
        // 角色 47：Botania 模块「红物质 大贤者魔法炼金仓」——一个 3x9 幽灵样板区，直接转化绑定魔力池的普通灌注配方，
        // 每次扣该配方自身魔力的 66%（私族，见 HatchRole.Target#PRIVATE_BOTANIA）。
        HatchRole.SAGE_ALCHEMY_RED,
        // 角色 52/53：神秘时代的两行——三个奥术工作台区（前置工作台 + 法杖）与一个坩埚区（私族，见
        // HatchRole.Target#PRIVATE_THAUMCRAFT）。本档的 vis 由法杖支付，不是天界档的缸中节点。
        HatchRole.AURA_CORE_ARCANE,
        HatchRole.AURA_CORE_CRUCIBLE,
        // 角色 57：PCB 工厂的升级面板——五套结构用材料买下来，主机照常检查结构时跳过已授权的那几件。
        // 只由红物质与天界两档携带（暗物质仓不带这一行），见 HatchRole.PCB_FACTORY。
        HatchRole.PCB_FACTORY,
        // 角色 58：蜜蜂波次的红物质模块「伊甸园·嗡嗡蜂群」——1/2 号栏基因操作、3 号栏杂交（带 D 槽）与 6 号栏种群面板，
        // 只由这一个方块携带（私族，见 HatchRole.Target#PRIVATE_BEE_WORLD）。
        HatchRole.BEE_EDEN_RED,
        // 角色 60：连续统化·光滑化（名字即档位）。本档是第二层——热折扣 + 分数热超频：炉温每超出 900K，配方时长减半
        // （原本要 1800K 才给一个整完美超频），EU 账单不动。深度由方块类决定（PeContinuum.gradeOf）。
        HatchRole.CONTINUUM_MECHANICS,
        // 角色 61：细菌培养缸模块「人造生物圈」——面板上一个真持有的放射材料槽，放进去的材料会把它的 recipeSievert
        // 恒定供给宿主（不消耗、不衰减）。只由这一个方块携带；本行是 OUTPUT_BUS 且无 port，宿主侧靠
        // HatchRoles.pe$attach 写进 mOutputBusses 之后再用 PeBioVatModule 问它，见 HatchRole.BIOSPHERE_RED。
        HatchRole.BIOSPHERE_RED,
        // 角色 63：地下油田模块的<b>第二档「压射反应仓」</b>——护住所在的 8x8 大区域、每 30 秒花掉 1 红物质把每一格抬 10%
        // （上限是该流体配置最大值的 3 倍，示数 750 的流体即抬到 2250）。三档共用一个角色，档位由本类的 pe$oilFieldTier() 回答（见 HatchRole#OIL_FIELD_GUARD）。
        HatchRole.OIL_FIELD_GUARD,
        // 角色 67：奈亚拉托提普之触-产线组网。只由红物质与天界两档携带（暗物质仓不带这一行）。
        HatchRole.NYAR_TOUCH_NET);

    private NBTTagCompound pe$roleParams = new NBTTagCompound();

    public MTEHatchRedMatterUltimate(int aID, String aName, String aNameRegional, int aTier) {
        super(aID, aName, aNameRegional, aTier, PE_SLOTS, PE_DESCRIPTION);
    }

    public MTEHatchRedMatterUltimate(String aName, int aTier, String[] aDescription, ITexture[][][] aTextures) {
        super(aName, aTier, PE_SLOTS, aDescription, aTextures);
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchRedMatterUltimate(mName, mTier, mDescriptionArray, mTextures);
    }

    @Override
    protected Set<HatchRole> pe$supportedRoles() {
        return PE_SUPPORTED;
    }

    // ---------------------------------------------------------------- 角色 15 的三档数值（进气仓）

    /** 角色 15 的罐容量：7,680,000 L。 */
    @Override
    public int pe$airIntakeCapacity() {
        return PE_AIR_CAPACITY;
    }

    /** 角色 15 的速率：2,560,000 L / 20 tick（= 容量 / 3）。 */
    @Override
    public int pe$airIntakePerSecond() {
        return PE_AIR_PER_SECOND;
    }

    /** 角色 15 的免堵半径：±3（7x7x7 内任意一格空气即可产气）。 */
    @Override
    public int pe$airClearanceRadius() {
        return PE_AIR_RADIUS;
    }

    // ---------------------------------------------------------------- 角色 7 的三档数值（消声仓，v4-b）

    /** 角色 7 的减污比例：875‰，即还排出去 12.5%。 */
    @Override
    public int pe$mufflerReductionPermille() {
        return PE_MUFFLER_REDUCTION_PERMILLE;
    }

    /** 角色 7 的触发概率：250/10000，即 2.5%。 */
    @Override
    public int pe$mufflerChancePermyriad() {
        return PE_MUFFLER_CHANCE_PERMYRIAD;
    }

    /** 角色 7 的返还率：5‰，即命中时返还本批消耗量的 0.5%。 */
    @Override
    public int pe$mufflerRefundPermille() {
        return PE_MUFFLER_REFUND_PERMILLE;
    }

    /** Role 2's grid on this block: 4x4 ({@link #PE_MANUAL_SLOTS}). */
    @Override
    protected int pe$manualSlots() {
        return PE_MANUAL_SLOTS;
    }

    /** Role 1's pattern slots on this block: 576 ({@link #PE_PATTERN_COUNT}), the middle tier of the line. */
    @Override
    protected int pe$patternCount() {
        return PE_PATTERN_COUNT;
    }

    /**
     * Role 1 on this block is a <b>pattern input bus</b>, not the celestial hatch's total assembly: it does <b>not</b>
     * accept patterns that carry fluids.
     *
     * <p>That is GT5u's {@code supportFluids = false} ({@code MTEHatchCraftingInputME.java:443-475} carries the field and
     * builds both constructors' description text from it, {@code :1077-1085} refuses a pushed batch that contains a fluid
     * packet, {@code :1250-1254} reports it through {@code supportsFluids()}). The capability is enforced in
     * {@code MTEHatchPatternInputPort}, which reads this hook: the push is refused, the pattern's own fluid lists stay
     * empty and its declared fluid demand never enters the recipe search. The celestial hatch overrides nothing and
     * therefore keeps the base default ({@code true}).</p>
     */
    @Override
    protected boolean pe$patternFluids() {
        return false;
    }

    /** Role 3's tier of the line: 64 item types and 64 fluid types, per channel as {@link #PE_STOCKING_SLOTS}. */
    @Override
    protected int pe$stockingSlots() {
        return PE_STOCKING_SLOTS;
    }

    /** Role 50's field size on this block, see {@link MTEHatchDaisyFieldPort#pe$periodTicks(int, int)}. */
    @Override
    protected int pe$daisyCap() {
        return PE_DAISY_CAP;
    }

    /** Role 51's tier of the line: two machine slots, i.e. parallelism {@code N*N} ({@link PeViolentMoon#pe$parallelFor}). */
    @Override
    protected int pe$violentMoonSlots() {
        return PE_VIOLENT_MOON_SLOTS;
    }

    /** Role 51's machine kinds on this block: the petal apothecary and the elven gateway, the two this tier pays for. */
    @Override
    protected int[] pe$violentMoonKinds() {
        return PE_VIOLENT_MOON_KINDS;
    }

    /** The alchemy chamber this block carries: row 47, the one that pays 66% of the recipe's mana out of the bound pool. */
    @Override
    protected HatchRole pe$alchemyRole() {
        return HatchRole.SAGE_ALCHEMY_RED;
    }

    /** Role 47's one 3x9 area, see {@link PeAlchemyChambers#pe$rows(int)}. */
    @Override
    protected int pe$alchemyAreas() {
        return PE_ALCHEMY_AREAS;
    }

    /** Role 52's three arcane areas on this block, see {@link MTEHatchThaumcraftArcanePort}. */
    @Override
    protected int pe$arcaneAreas() {
        return PE_ARCANE_AREAS;
    }

    /** Role 53's one crucible area on this block, see {@link MTEHatchThaumcraftCruciblePort}. */
    @Override
    protected int pe$crucibleAreas() {
        return PE_CRUCIBLE_AREAS;
    }

    /**
     * <b>The primordial tier's range:</b> 50%..200% of the recipe GregTech computed, with the step the GUI's multiplier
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

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        aNBT.setTag(NBT_ROLE_PARAMS, pe$roleParams.copy());
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        if (aNBT.hasKey(NBT_ROLE_PARAMS) && aNBT.getTag(NBT_ROLE_PARAMS) instanceof NBTTagCompound) {
            pe$roleParams = (NBTTagCompound) aNBT.getTag(NBT_ROLE_PARAMS)
                .copy();
        }
    }

    // ---------------------------------------------------------------- role 63: the underground-oil guard

    /**
     * <b>这一档是「压射反应仓」：档 1。</b>护住仓室所在的 <b>8x8 区块大区域</b>（GT 自己的 vein 边界，{@code >> 3}），每 30 秒
     * 消耗 1 红物质把每格存量抬当前值的 10%，上限是该流体配置最大值的 3 倍。逐项数值在 {@link PeOilFieldGuard} 里。
     */
    @Override
    public int pe$oilFieldTier() {
        return 1;
    }

    // ---------------------------------------------------------------- role 61: the artificial biosphere

    /**
     * <b>Role 61 asks the Bacterial Vat for nothing but a number, and this is where it comes from.</b>
     * {@link PeBioVatMode#BIOSPHERE} exactly while the row is switched on <em>and</em> the slot holds something
     * Bartworks' radioactive material table knows ({@link PeBioVatSievert}); every other state answers
     * {@link PeBioVatMode#NONE} - including a slot that holds an item of the wrong kind, which is a state the panel
     * names rather than one this method hides.
     *
     * <p><b>Four states, one answer.</b> Row not carried by this block, row off in the panel (or the line's master
     * switch off), slot empty, item not in the table: all four are {@code NONE}, because the host must not be told to
     * expect sievert this block cannot supply. The gate is {@link #pe$roleEnabled(HatchRole)}, i.e. the switch the player
     * clicks - not registration, which only says GregTech accepted the block into an output-bus slot.</p>
     */
    @Override
    public PeBioVatMode pe$bioVatMode() {
        if (!pe$supportsRole(HatchRole.BIOSPHERE_RED) || !pe$roleEnabled(HatchRole.BIOSPHERE_RED)) {
            return PeBioVatMode.NONE;
        }
        return pe$bioVatSievert() > 0 ? PeBioVatMode.BIOSPHERE : PeBioVatMode.NONE;
    }

    /**
     * The material's own {@code recipeSievert}, unchanged forever: the same number the radioactive hatch displays and the
     * one {@code MTEBioVat} compares its {@code SIEVERT} metadata against. Nothing is consumed and nothing decays, so this
     * is a function of the item in the slot and of nothing else - no timer, no amount, no per tick budget. {@code 0}
     * whenever the mode is not {@link PeBioVatMode#BIOSPHERE}, which the interface's javadoc requires.
     */
    @Override
    public int pe$bioVatSievert() {
        if (!pe$roleEnabled(HatchRole.BIOSPHERE_RED)) return 0;
        return PeBioVatSievert.pe$sievertOf(pe$biosphereItem());
    }

    /**
     * <b>Always empty on this block.</b> Row 62 is the pan-galactic hatch's alone
     * ({@code MTEHatchPanGalactic.pe$supportedRoles()}), so a red matter block has no culture dishes to report and hands
     * the host a zero length array instead of four nulls - "this block does not do that" rather than "my four slots are
     * empty", which the host would otherwise have to tell apart by the mode. The contract allows any length up to
     * {@link MTEHatchProjectEBase#PE_HEAVEN_CULTURE_SLOTS}.
     */
    @Override
    public ItemStack[] pe$bioVatCultures() {
        return new ItemStack[0];
    }
}
