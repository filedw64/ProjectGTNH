package moze_intel.projecte.integration.gt;

import java.util.Set;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;

/**
 * The pan-galactic hatch - the third block of the line and the only one that carries the debug data hatch (role 18)
 * instead of the two cloud roles 16/17.
 *
 * <p>What exists: the block, its {@link #pe$supportedRoles()} declaration, the two NBT slots of its own parameters (the
 * general role parameter compound and role 8's duration cap) and a port for every row the list carries. Row 6 (essentia)
 * is not on that list: the family exists only as goodgenerator's Thaumcraft tile entities, see
 * {@link HatchRole#ESSENTIA_OUTPUT_ME}. Row 18 is on it and stays a placeholder - TecTech's {@code MTEHatchCreativeData}
 * is a creative data source, not a collectable hatch, so there is no host list to fill
 * ({@link HatchRole#DEBUG_DATA_HATCH}).</p>
 *
 * <p><b>Role 8 on this block is the celestial tier, and it is the widest of the line:</b> a time multiplier of
 * {@value #PE_MIN_MAINTENANCE_PERCENT}%..{@value #PE_MAX_MAINTENANCE_PERCENT}% of the recipe GregTech computed, plus the
 * line's only <i>lock</i> - while the lock is on, the duration is
 * {@value MTEHatchProjectEBase#PE_DEFAULT_MAINTENANCE_LOCK_TICKS}..{@code Integer.MAX_VALUE} ticks exactly and the
 * multiplier stops applying. Both are stored by the base class and applied by {@link PEMaintenanceDuration}; the lock is
 * not a clamp, so it may stretch a recipe (the power draw stays what GregTech computed, only the time changes).</p>
 *
 * <p><b>Row 29 is the only exclusive row of the line, and this block is its only carrier.</b> It claims one recipe mode
 * of its host and serves only that one; two blocks of the same structure cannot both hold the same mode, so the block at
 * the lower {@code (x,y,z)} keeps it and the other is refused with the holder's coordinates. The exclusion is resolved
 * through the host's typed hatch list, which is why the row's {@link HatchRole.Target} has to stay a standard one - see
 * {@link HatchRole#SECOND_SELF_STACK}.
 *
 * <p><b>No texture of its own, and none planned for the block:</b> it renders through the same chain as every other GT
 * hatch - {@code MTEHatchOutputBus.getTexturesActive/Inactive} over the casing background {@code updateTexture(casing)}
 * sets during the structure check. {@code pe_super_hatch_pan_galactic.png} stays in the assets, unreferenced, for an
 * <em>item</em> form icon.</p>
 *
 * <p><b>Role 38 is carried by this block</b> - {@link HatchRole#PHONON_CIRCULATION}: with the module on, and the block
 * standing next to an IC2 reactor, that reactor's heat ceiling is removed and every one of its fuel rods keeps its
 * durability with a 50% chance per reactor cycle. The row is detached
 * ({@link MTEHatchProjectEBase#pe$detached}) and owns no GT list. <b>It ships switched off</b>: a reactor row takes over
 * another block's reactor, so nothing may arm it on its own and the panel switch is the only way on.</p>
 *
 * <p><b>Roles 42 and 43 are carried by this block</b> - {@link HatchRole#AMONK_HEART_PAN_GALACTIC} and
 * {@link HatchRole#STAR_CRUSHING_PAN_GALACTIC}, the two BloodMagic rows of the line. The Amonk heart locks the altar's
 * capacity and life essence at int32, makes every rune add 127 and reads the altar's item inputs from this block's
 * pattern slots ({@code MTEHatchBloodPatternPort}). Star crushing makes the falling-tower ritual emit its expected
 * products into this block's ME output instead of summoning a meteor, and its host is a ritual master stone
 * ({@code WayofTime.alchemicalWizardry.common.rituals.RitualEffectSummonMeteor} is the ritual it drives) rather than an
 * altar. Both rows are detached ({@link MTEHatchProjectEBase#pe$detached}) and own no GT list; <b>both ship switched
 * off</b>. Nothing arms them on its own - {@code pe$armAltarRow} and {@code pe$armStarRow} only record that the host was
 * seen - so the panel switch is the only way on.</p>
 *
 * <p><b>Role 59 is carried by this block</b> - {@link HatchRole#BEE_PARADISE_PAN}, the celestial half of the bee
 * module: the same two gene slots, swarm panel and comb payout as row 58, without the mutation block slot in its
 * breeding row, which is the whole of what the two rows differ in. Its family,
 * {@link HatchRole.Target#PRIVATE_BEE_WORLD}, has no host, so nothing here reaches a GT list, and the row is not one of
 * the {@code pe$detached} rows - it ships switched off and the panel is its only switch.</p>
 *
 * <p><b>Role 62 is carried by this block</b> - {@link HatchRole#HEAVEN_PLAN_PAN}, <i>天国计划</i>, the bacterial vat
 * module: four <b>ghost</b> culture dish slots, at least one filled to enable the row, nothing consumed and nothing taken
 * from the player (a ghost slot records a copy). The row reaches no GT list and owns no port: it is
 * {@link HatchRole.Target#OUTPUT_BUS} only so {@code HatchRoles.pe$attach} files this block into the host's
 * {@code mOutputBusses}, which is how the host-side injection finds it and asks {@link PeBioVatModule#pe$bioVatCultures}.
 * The red matter block carries the sibling row 61 ({@link HatchRole#BIOSPHERE_RED}) and this block does not.</p>
 *
 * <p><b>角色 15（进气仓）在这一档上带维度标记格</b>（PLAN §0.0 覆盖 1 + §0.3 第 2 条）：三档里只有本方块覆写
 * {@link #pe$dimensionMarkerSupported()}，标记住在方块自己持有的 1 格适配器
 * （{@link PeDimensionMarkerSlot}，{@link #pe$dimensionMarkerInventory()}），<b>不在</b> {@code mInventory} 里——
 * 库存因此仍是 {@link #PE_SLOTS}（16）格，GT 数输出空间时看不见标记，机器的产物也不可能落进那一格。玩家窗口里照常
 * 注册一个真 {@code Slot}，标准槽位语义（光标放取、Shift+左键两个方向、右键半组），只收 {@code ItemDimensionDisplay}。
 * 容量 2,000,000,000 L、一周期灌满、免堵无条件，三个数按 §0 第 3 条写死在本类的常量里——它们与另外两档的差别只有
 * 数值，判据与端口是同一份。</p>
 */
public class MTEHatchPanGalactic extends MTEHatchProjectEBase implements PeBioVatModule {

    /** Metadata name; GT turns it into {@code gt.blockmachines.<name>.name} for the item name. */
    public static final String PE_META_NAME = "pe.super_hatch.pan_galactic";
    /** Literal name; GT stores it in its language manager ({@code CommonMetaTileEntity.java:98}). */
    public static final String PE_DISPLAY_NAME = "Pan-Galactic Hatch";
    /** Tier of the block itself (structure tier check); the ME side is tier independent. */
    public static final int PE_TIER = 8;
    public static final int PE_SLOTS = 16;
    /**
     * 角色 15 的罐容量（L）：2,000,000,000，仍小于 {@code Integer.MAX_VALUE}（PLAN §0 第 3 条）。
     * <b>与 GT++ 火箭引擎的 int 求和冲突</b>（两个满的泛银河仓就溢出成负数 → {@code no_air} 停机）由
     * {@code PeGtRocketEngineMixin} 用 long 累加解决，数值本身不改（PLAN 覆盖 3）。
     */
    public static final int PE_AIR_CAPACITY = PeAirIntakeRules.PE_CAPACITY_PAN;
    /** 角色 15 每 20 tick 灌入的量（L）：2,000,000,000，即一周期灌满。 */
    public static final int PE_AIR_PER_SECOND = PeAirIntakeRules.PE_PER_SECOND_PAN;
    /** 角色 15 的免堵半径：无条件，一次扫描都不做。 */
    public static final int PE_AIR_RADIUS = PeAirIntakeRules.PE_RADIUS_UNLIMITED;
    /**
     * 角色 7（消声仓）的减污比例：<b>本档固定 100%</b>（千分比 1000），即<b>排放 0</b>——主机不再积累污染
     * （PLAN §0 第 2 条 + §3.5；数值与 {@link PeMufflerRefund} 同一份）。
     */
    public static final int PE_MUFFLER_REDUCTION_PERMILLE = PeMufflerRefund.PE_REDUCE_PERMILLE_PAN;
    /** 角色 7 的触发概率：<b>5%</b>（万分比 500，PLAN §0.0 HOLD 1 v4-b 第一步）。 */
    public static final int PE_MUFFLER_CHANCE_PERMYRIAD = PeMufflerRefund.PE_CHANCE_PERMYRIAD_PAN;
    /** 角色 7 的返还率：命中时按本批实际消耗的 <b>1%</b>（千分比 10；万分比写法 100，v4-b 第二步）。 */
    public static final int PE_MUFFLER_REFUND_PERMILLE = PeMufflerRefund.PE_REFUND_PERMILLE_PAN;
    /** Pattern slots of this block's role 1 bus: 1152 since wave 25 (was 720) - the pan-galactic hatch is the big one. */
    public static final int PE_PATTERN_COUNT = 1152;
    /**
     * Role 2's manual input grid on this block: 16, i.e. 4x4. Wave 25 moved the wide manual grid to the dark matter block
     * (11x11 = 121 slots); on this block the pattern grid ({@link #PE_PATTERN_COUNT}) is what the tier is for.
     */
    public static final int PE_MANUAL_SLOTS = 16;
    /** Role 3's stocking capacity <b>per channel</b> (item types and fluid types each), the largest of the line. */
    public static final int PE_STOCKING_SLOTS = 256;
    /**
     * Role 50's daisy cap on this block: exactly one pure daisy - 白雏菊奇点 - and one flower is enough because this tier
     * converts every match once a second instead of scaling a quota.
     */
    public static final int PE_DAISY_CAP = 1;
    /**
     * 角色 51 的机器槽数：这一档的 {@code N} 按它们求和，并行度取 {@code N} / {@code N*N} / {@code N^4}
     * （见 {@link PeViolentMoon#pe$parallelFor(int, int)}），所以槽数就是档位本身。
     */
    public static final int PE_VIOLENT_MOON_SLOTS = 4;
    /** Role 51's machine kinds on this block, as {@code PeBotaniaRecipes.PE_MACHINE_*} values: all four. */
    public static final int[] PE_VIOLENT_MOON_KINDS = new int[] {
        PeBotaniaRecipes.PE_MACHINE_PETAL_APOTHECARY, PeBotaniaRecipes.PE_MACHINE_ELVEN_GATEWAY,
        PeBotaniaRecipes.PE_MACHINE_RUNE_ALTAR, PeBotaniaRecipes.PE_MACHINE_TERRA_PLATE };
    /**
     * 角色 48 的样板区个数：两个 3x9 区——转换区读池子的普通灌注行，炼金区读炼金催化器行
     * （见 {@link PeAlchemyChambers#pe$rows(int)}）。天界档按规范不扣任何魔力。
     */
    public static final int PE_ALCHEMY_AREAS = 2;
    /**
     * 角色 52 的奥术区个数：五个 3x9 区，每区前置一枚工作台槽与一个「大功率件」槽——本档那一格收的是缸中节点，
     * 视作无限 vis（见 {@link #pe$arcaneUsesNode()}）。
     */
    public static final int PE_ARCANE_AREAS = 5;
    /** 角色 53 的坩埚区个数：三个 3x9 区，每区前置一格坩埚。 */
    public static final int PE_CRUCIBLE_AREAS = 3;

    /** Reserved NBT slot of this block's own parameters; empty until a later wave gives them a meaning. */
    public static final String NBT_ROLE_PARAMS = "pePanGalacticParams";
    /** Role 8's time multiplier of this tier, in percent; 100 means "the recipe as GregTech computed it". */
    public static final int PE_DEFAULT_MAINTENANCE_PERCENT = 100;
    /** Lower end of the configurable range: 1% of the original duration. */
    public static final int PE_MIN_MAINTENANCE_PERCENT = 1;
    /** Upper end: 10000% of the original duration, i.e. a hundred times longer. */
    public static final int PE_MAX_MAINTENANCE_PERCENT = 10000;
    /** Step of one click on the GUI's multiplier row; a Shift click takes five of them. */
    public static final int PE_MAINTENANCE_STEP = 100;

    private static final String[] PE_DESCRIPTION = new String[] {
        "Pan-galactic hatch, tier 8: one block, several GregTech hatch roles",
        "48 of the line's 67 roles, from the ME inputs to the bacterial vat module",
        "Maintenance: the celestial tier, a time multiplier and a duration lock" };

    /**
     * Rows 1-5 and 7-13, the intake rows 14/15, the debug data hatch 18, the universal rows 19-27 except row 20, the
     * exclusive row 29 and the quantum beam pair 32/33; role 8 is the celestial tier on this block, row 6 (essentia) is not
     * on the list at all (see the class doc), and row 28 belongs to the red matter block.
     *
     * <p><b>Row 20 is not carried by this block since this version, because row 21 makes it redundant:</b>
     * {@link HatchRole#MULTIVERSE_COLLAPSE} (row 21) is strictly wider than {@link HatchRole#PROBABILITY_COLLAPSE}
     * (row 20) - it makes every chanced product drop instead of producing its exact expectation - so a block that carries
     * row 21 has nothing left for row 20 to do. The row itself stays in {@link HatchRole} at its old ordinal, the red matter
     * hatch still carries it ({@code MTEHatchRedMatterUltimate.pe$supportedRoles()}), and a bit for it on this block is only
     * clipped away on load ({@code MTEHatchProjectEBase#pe$migrateRoles()}) - it is not carried over to row 21.</p>
     *
     * <p>Row 27 is the one rounding rule of this list that is not a switch: it rounds each merged output type up with
     * ceil(n^E) ({@link HatchRole#SPECTRAL_DECOMPOSITION}), and it wins over the linear row 28 of the other blocks
     * ({@code PeCelestialModules.spectralRule}). <b>E is adjustable on this block:</b> the player types it into row 27's
     * pane, 0.50 to 1.50 in steps of 0.05, default 1.25 - the fixed 5/4 of the row's first version is only that default. It
     * is stored on the block ({@code MTEHatchProjectEBase#NBT_SPECTRAL_EXPONENT}) and therefore survives a save, while the
     * red matter block's row 28 keeps the fixed ceil(5n/4) rule and stays unadjustable.</p>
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
        HatchRole.DEBUG_DATA_HATCH,
        HatchRole.INFINITE_PARALLEL,
        HatchRole.MULTIVERSE_COLLAPSE,
        HatchRole.COSMIC_ENERGY,
        HatchRole.BOUNDLESS_HARMONY,
        HatchRole.CELESTIAL_DIVERGENCE,
        HatchRole.SPACETIME_STASIS,
        HatchRole.HYPERSPACETIME_BOOST,
        HatchRole.SPECTRAL_DECOMPOSITION,
        HatchRole.SECOND_SELF_STACK,
        HatchRole.HOT_INGOT_ZERO_COOLING,
        HatchRole.HOT_INGOT_HEAT_TRANSFER,
        // The quantum beam pair: this block only. Both rows are one private family (Target.PRIVATE_QUANTUM_BEAM), and the
        // dark and red matter tiers carry neither - a bit for them on those blocks is clipped on load.
        HatchRole.QUANTUM_BEAM_EMITTER,
        HatchRole.QUANTUM_BEAM_OBSERVER,
        // 角色 35：石化模块，只由这一个方块携带（仲裁里优先级最高的那一张，见 HatchRole#PETROCHEM_PAN_GALACTIC）。
        HatchRole.PETROCHEM_PAN_GALACTIC,
        // 角色 38：IC2 反应堆模块「声子循环」，只由这一个方块携带（detached 族，见 HatchRole.Target#PRIVATE_IC2_REACTOR）。
        HatchRole.PHONON_CIRCULATION,
        // 角色 42/43：BloodMagic 的两行（祭坛「天心」与仪式「碎星」），都只由这一个方块携带，
        // 祭坛那行属 HatchRole.Target#PRIVATE_BLOOD_ALTAR，仪式那行属 HatchRole.Target#PRIVATE_RITUAL_STONE。
        HatchRole.AMONK_HEART_PAN_GALACTIC,
        HatchRole.STAR_CRUSHING_PAN_GALACTIC,
        // 角色 46：Botania 模块「天界 天庭洞虚大阵」——每秒把绑定池灌满，并一键完成旁边的泰拉凝聚板/符文祭坛，
        // 只由这一个方块携带（私族，见 HatchRole.Target#PRIVATE_BOTANIA）。
        HatchRole.CELESTIAL_MANA_OVERFLOW,
        // 角色 50：Botania 模块「白雏菊奇点」，本档只点一朵白雏菊，却是每秒把仓里能配的全部配完的那一档。
        HatchRole.PURE_DAISY_FIELD,
        // 角色 51：Botania 模块「Vazkii的暴力之月」，天界档 4 个机器槽、四种机器全收且不扣魔力（私族）。
        HatchRole.VIOLENT_MOON,
        // 角色 48：Botania 模块「天界 太古羲和烈阳仓」——两个 3x9 幽灵样板区（转换区 / 炼金区），两区都直接转化，
        // 并且都不扣魔力（私族，见 HatchRole.Target#PRIVATE_BOTANIA）。
        HatchRole.SOLAR_TRANSMUTE_CELESTIAL,
        // 角色 49：Botania 模块「盖亚的梦魇」——一个卡塔纳槽加九个输入槽，只由这一个方块携带（私族，见
        // HatchRole.Target#PRIVATE_BOTANIA）；槽里没有红物质卡塔纳时这一行什么都不做，产物只走 ME 输出。
        HatchRole.GAIA_NIGHTMARE,
        // 角色 52/53：神秘时代的两行——五个奥术区与三个坩埚区（私族，见 HatchRole.Target#PRIVATE_THAUMCRAFT）。本档是
        // 天界档：奥术区的大功率件槽收缸中节点，vis 视作无限，既不检查也不扣。
        HatchRole.AURA_CORE_ARCANE,
        HatchRole.AURA_CORE_CRUCIBLE,
        // 角色 54：神秘时代的第三行「注魔矩阵核心」——符文矩阵 + 四石块 + 四石砖的结构件九格、奥术基座与稳定物两个计数器，
        // 源质从本体所在的 ME 网络按 aspect 抽取。同样只由这一个方块携带（私族，见 HatchRole.Target#PRIVATE_THAUMCRAFT）。
        HatchRole.INFUSION_MATRIX_CELESTIAL,
        // 角色 55：神秘时代的「天际中介点」——五种节点类型的强制切换、炼化每秒回补、四个待规格状态位，以及一个吃物品换源质的
        // 输入槽。绑定与角色 56 共用同一份（每方块一份 peNodeX/Y/Z + peNodeBound），窗口在 W4。
        // 只由这一个方块携带（私族，见 HatchRole.Target#PRIVATE_THAUMCRAFT）。
        HatchRole.NODE_ANCHOR_CELESTIAL,
        // 角色 56：神秘时代的第四行「天堂研究台」——一本研究笔记进、一本纯净笔记出，代价是所绑定节点上六种原初源质各 10 份。
        // 同样只由这一个方块携带（私族，见 HatchRole.Target#PRIVATE_THAUMCRAFT）。
        HatchRole.RESEARCH_TABLE_CELESTIAL,
        // 角色 57：PCB 工厂的升级面板，与红物质仓同一行——两档都携带，暗物质仓不带。
        HatchRole.PCB_FACTORY,
        // 角色 59：蜜蜂波次的天界模块「失乐园·嗡嗡回响」——同一套基因与种群面板，3 号栏没有 D 槽（突变块格），
        // 只由这一个方块携带（私族，见 HatchRole.Target#PRIVATE_BEE_WORLD）。
        HatchRole.BEE_PARADISE_PAN,
        // 角色 60：连续统化·全纯解析化（名字即档位）。本档是第三层也是最后一层——热折扣 + 分数热超频 + 分数常规超频：
        // 供电余量不再被 log4 的取整丢掉，而是折算成速度（最高约 ×2 吞吐）。深度由方块类决定（PeContinuum.gradeOf）。
        HatchRole.CONTINUUM_MECHANICS,
        // 角色 62：细菌培养缸模块「天国计划」——四个「幽灵」培养皿槽（只记副本、不动玩家物品），最少一格有东西才启用。
        // 只由这一个方块携带；本行是 OUTPUT_BUS 且无 port，宿主侧靠 HatchRoles.pe$attach 写进 mOutputBusses 之后
        // 再用 PeBioVatModule 问它，见 HatchRole.HEAVEN_PLAN_PAN。
        HatchRole.HEAVEN_PLAN_PAN,
        // 角色 63：地下油田模块的<b>第三档「龙脉分析仪」</b>——槽里放一枚六级卡莱恩能量之星（Klein Star Omega）持续启用，
        // 护住以本方块为中心的 5x5、每 30 秒把每一格抬当前值的 25%（上限是该流体配置最大值的 10 倍），并把那 25 个油田
        // 打通成一台油机能同时采的一片。三档共用一个角色，档位由本类的 pe$oilFieldTier() 回答（见 HatchRole#OIL_FIELD_GUARD）。
        HatchRole.OIL_FIELD_GUARD,
        // 角色 67：奈亚拉托提普之触-产线组网。只由红物质与天界两档携带（暗物质仓不带这一行）。
        HatchRole.NYAR_TOUCH_NET);

    /**
     * 角色 62 的幽灵培养皿槽数：<b>四个</b>，就是契约里 {@code PeBioVatModule#pe$bioVatCultures()} 说的那个上限。
     * 这个值只有一份，真身是 {@link MTEHatchProjectEBase#PE_HEAVEN_CULTURE_SLOTS}——槽的存储与读写在基类里（两个方块
     * 共用一套 NBT 与一套 op），这里是它在"拥有这一行的方块"上的公开别名，好让契约文档里
     * {@code MTEHatchPanGalactic.PE_HEAVEN_CULTURE_SLOTS} 这个名字真的解析得到。
     */
    public static final int PE_HEAVEN_CULTURE_SLOTS = MTEHatchProjectEBase.PE_HEAVEN_CULTURE_SLOTS;

    private NBTTagCompound pe$roleParams = new NBTTagCompound();

    public MTEHatchPanGalactic(int aID, String aName, String aNameRegional, int aTier) {
        super(aID, aName, aNameRegional, aTier, PE_SLOTS, PE_DESCRIPTION);
    }

    public MTEHatchPanGalactic(String aName, int aTier, String[] aDescription, ITexture[][][] aTextures) {
        super(aName, aTier, PE_SLOTS, aDescription, aTextures);
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchPanGalactic(mName, mTier, mDescriptionArray, mTextures);
    }

    @Override
    protected Set<HatchRole> pe$supportedRoles() {
        return PE_SUPPORTED;
    }

    // ---------------------------------------------------------------- 角色 63 的档位（地下油田模块）

    /**
     * <b>这一档是「龙脉分析仪」：档 2。</b>启用条件是槽里有一枚<b>六级卡莱恩能量之星</b>（Klein Star Omega，{@code ObjHandler.kleinStars}
     * meta 5）——它是<b>钥匙</b>而不是耗材，在位即供能、永不消耗。生效时：护住以本方块区块为中心的 <b>5x5</b>（25 个区块）、
     * 每 30 秒把每一格存量抬当前值的 25%（上限是该流体配置最大值的 10 倍），并把那 25 个油田<b>打通</b>——油机的抽取被接管为这一片，并在
     * 多种流体之间<b>轮转</b>，一台机就能把 25 个油田里每一种油都抽走（{@code PeGtOilDrillFieldMixin}）。逐项数值在 {@link PeOilFieldGuard} 里。
     */
    @Override
    public int pe$oilFieldTier() {
        return 2;
    }

    // ---------------------------------------------------------------- 角色 15 的三个数值与标记格（进气仓）

    /** 角色 15 的罐容量：2,000,000,000 L。 */
    @Override
    public int pe$airIntakeCapacity() {
        return PE_AIR_CAPACITY;
    }

    /** 角色 15 的速率：2,000,000,000 L / 20 tick，即一周期灌满。 */
    @Override
    public int pe$airIntakePerSecond() {
        return PE_AIR_PER_SECOND;
    }

    /** 角色 15 的免堵半径：无条件（{@code PE_RADIUS_UNLIMITED}），一次扫描都不做。 */
    @Override
    public int pe$airClearanceRadius() {
        return PE_AIR_RADIUS;
    }

    // ---------------------------------------------------------------- 角色 7 的三档数值（消声仓，v4-b）

    /** 角色 7 的减污比例：1000‰，即<b>排放 0</b>（主机不再积累污染）。 */
    @Override
    public int pe$mufflerReductionPermille() {
        return PE_MUFFLER_REDUCTION_PERMILLE;
    }

    /** 角色 7 的触发概率：500/10000，即 5%。 */
    @Override
    public int pe$mufflerChancePermyriad() {
        return PE_MUFFLER_CHANCE_PERMYRIAD;
    }

    /** 角色 7 的返还率：10‰，即命中时返还本批消耗量的 1%。 */
    @Override
    public int pe$mufflerRefundPermille() {
        return PE_MUFFLER_REFUND_PERMILLE;
    }

    /**
     * 三档里<b>只有这一档</b>带维度标记格（PLAN §0.0 覆盖 1 + §0.3 第 2 条）：标记住在方块自己持有的
     * {@link PeDimensionMarkerSlot} 里，<b>不占</b> {@code mInventory} 的一格，所以本类的库存仍是 {@link #PE_SLOTS}
     * 格、构造器传的也是 {@code PE_SLOTS}；准入判定（只收 {@code ItemDimensionDisplay}）在适配器里，取维度键走
     * {@link PeDimensionMarker#pe$token(net.minecraft.item.ItemStack)}。
     *
     * <p>暗物质与红物质档保持基类默认 {@code false}（没有这一格），它们的库存长度同样是 {@link #PE_SLOTS}。</p>
     */
    @Override
    public boolean pe$dimensionMarkerSupported() {
        return true;
    }

    /**
     * <b>Role 57's six switches are independent on this block.</b> The celestial tier is the one that may run S+O+M+R at
     * once ({@link PePcbParams#pe$multiFlags()}): {@link PePcbParams#pe$setFlag} then moves one bit at a time instead of
     * clearing the group, and {@link PePcbParams#pe$valid()} asks the formula's multi flag form of its check, so a click,
     * a save file and a preset all keep the combination the player chose.
     */
    @Override
    public boolean pe$multiFlags() {
        return true;
    }

    /**
     * <b>This block carries role 57's celestial mode, and no other tier of the line does.</b> With it on, the host side
     * settles a fixed output and ignores the nine parameters; the bit is stored with them
     * ({@link PePcbParams#NBT_PCB_CELESTIAL}) and travels to the panel in the open packet.
     */
    @Override
    public boolean pe$celestialSupported() {
        return true;
    }

    /**
     * The pan-galactic hatch is the 1152 pattern block; the red matter one is 576 ({@code MTEHatchRedMatterUltimate
     * .PE_PATTERN_COUNT}) and the dark matter hatch carries no pattern row at all since wave 25. Same port class, same slot
     * formula, only P differs.
     */
    @Override
    protected int pe$patternCount() {
        return PE_PATTERN_COUNT;
    }

    /** Role 2's grid on this block: 4x4 ({@link #PE_MANUAL_SLOTS}). */
    @Override
    protected int pe$manualSlots() {
        return PE_MANUAL_SLOTS;
    }

    /** Role 3's tier of the line: 256 item types and 256 fluid types, per channel as {@link #PE_STOCKING_SLOTS}. */
    @Override
    protected int pe$stockingSlots() {
        return PE_STOCKING_SLOTS;
    }

    /** Role 50's field size on this block, see {@link MTEHatchDaisyFieldPort#pe$periodTicks(int, int)}. */
    @Override
    protected int pe$daisyCap() {
        return PE_DAISY_CAP;
    }

    /** Role 51's tier of the line: four machine slots, i.e. parallelism {@code N^4} ({@link PeViolentMoon#pe$parallelFor}). */
    @Override
    protected int pe$violentMoonSlots() {
        return PE_VIOLENT_MOON_SLOTS;
    }

    /** Role 51's machine kinds on this block: all four, the celestial tier being free of mana by spec. */
    @Override
    protected int[] pe$violentMoonKinds() {
        return PE_VIOLENT_MOON_KINDS;
    }

    /** The alchemy chamber this block carries: row 48, the celestial tier, which pays nothing for either area. */
    @Override
    protected HatchRole pe$alchemyRole() {
        return HatchRole.SOLAR_TRANSMUTE_CELESTIAL;
    }

    /** Role 48's two 3x9 areas: conversion first, alchemy second ({@link PeAlchemyChambers#pe$areaOrder}). */
    @Override
    protected int pe$alchemyAreas() {
        return PE_ALCHEMY_AREAS;
    }

    /** Role 52's five arcane areas on this block, see {@link MTEHatchThaumcraftArcanePort}. */
    @Override
    protected int pe$arcaneAreas() {
        return PE_ARCANE_AREAS;
    }

    /** Role 53's three crucible areas on this block, see {@link MTEHatchThaumcraftCruciblePort}. */
    @Override
    protected int pe$crucibleAreas() {
        return PE_CRUCIBLE_AREAS;
    }

    /**
     * <b>The celestial tier's power item is a jarred node, not a wand</b>: the second header slot of every arcane area takes
     * {@link PeThaumcraftLink#pe$isJarNode} and vis is treated as infinite - {@link PeAuraCoreArcane} checks no cost and pays
     * none, while still requiring the node to be there.
     */
    @Override
    protected boolean pe$arcaneUsesNode() {
        return true;
    }

    /**
     * <b>The celestial tier's range:</b> 1%..10000% of the recipe GregTech computed, with the step the GUI's multiplier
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

    /** The lock is this block's own: no other tier of the line carries it. */
    @Override
    public final boolean pe$maintenanceLockSupported() {
        return true;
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

    // ---------------------------------------------------------------- role 62: the heaven plan

    /**
     * <b>Row 62's answer: at least one of the four ghost slots must hold a dish.</b>
     * {@link PeBioVatMode#HEAVEN} while the row is switched on and {@link MTEHatchProjectEBase#pe$heavenCultureCount()}
     * is one or more, {@link PeBioVatMode#NONE} otherwise - a switched off row, or four empty slots, is a row that asks
     * nothing of the host. The interface's javadoc names the same three facts, and the panel refuses to be read as "on"
     * while the slots are empty for exactly this reason.
     *
     * <p><b>Why the count and not "a specific slot".</b> The vat compares one culture dish per recipe; which of the four
     * slots it came from is not a fact the host can use, so the row enables as soon as any of them is filled and lets
     * {@link #pe$bioVatCultures()} carry the whole set.</p>
     */
    @Override
    public PeBioVatMode pe$bioVatMode() {
        if (!pe$supportsRole(HatchRole.HEAVEN_PLAN_PAN) || !pe$roleEnabled(HatchRole.HEAVEN_PLAN_PAN)) {
            return PeBioVatMode.NONE;
        }
        return pe$heavenCultureCount() > 0 ? PeBioVatMode.HEAVEN : PeBioVatMode.NONE;
    }

    /**
     * <b>Always {@code 0} on this block:</b> row 62 supplies no radioactivity at all - the vat's {@code SIEVERT} metadata
     * is answered by the other module (row 61) or by a real radioactive hatch, and the interface requires this method to
     * be {@code 0} unless the mode is {@link PeBioVatMode#BIOSPHERE}.
     */
    @Override
    public int pe$bioVatSievert() {
        return 0;
    }

    /**
     * The four ghost dishes in slot order, empty slots as {@code null}, as an array of exactly
     * {@link #PE_HEAVEN_CULTURE_SLOTS} entries. <b>This is a copy</b> - of the array and of every stack in it
     * ({@link MTEHatchProjectEBase#pe$heavenCulturesCopy()}) - because the host compares a recipe's
     * {@code mSpecialItems} against them and must not be able to reach, or mutate, the block's own specimens.
     *
     * <p>Answered even while the row is off: the array is a description of the slots, and the mode is the separate
     * question of whether the host may use them - which is what lets the panel draw the four dishes of a row the player
     * has switched off without pretending the row is active.</p>
     */
    @Override
    public ItemStack[] pe$bioVatCultures() {
        return pe$heavenCulturesCopy();
    }

    // ---------------------------------------------------------------- 工业转化桌

    /**
     * <b>这一档是全线唯一能做工业转化桌宿主的一档。</b>基类缺省 {@code false}，所以暗物质与红物质两块不会因为桌上放了
     * 一个转化桌就失去全部角色；能力是这一档的物理事实，不是配置，所以它在代码里而不在 {@code gt_hatch.cfg} 里。
     * 判据链：{@code pe$industrialCapable()} → {@code GTHatchConfig#industrialTransmutation()} →
     * {@code PeIndustrialTable#pe$covers(world, x, y + 1, z)}，见 {@code MTEHatchProjectEBase#pe$industrialMode}。
     */
    @Override
    protected boolean pe$industrialCapable() {
        return true;
    }
}
