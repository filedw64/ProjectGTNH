package moze_intel.projecte.config;

import moze_intel.projecte.utils.PELogger;
import net.minecraft.item.Item;
import net.minecraftforge.common.config.Configuration;

import java.io.File;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ProjectEConfig {
	public static boolean showUnlocalizedNames;
	public static boolean showODNames;
	public static boolean showEMCTooltip;
	public static boolean showStatTooltip;
	public static boolean showPedestalTooltip;
	public static boolean showPedestalTooltipInGUI;

	public static boolean enableTimeWatch;
	public static boolean enableTimeWatchWireless;
	/** 进存档后自动重算一次 EMC（部分模组的配方晚于 serverStarting 才注册）。 */
	public static boolean autoReloadEmcOnJoin;
	/** 保存时是否剪掉「当前 EMC 表里没有值」的知识条目。默认 false：那是不可恢复的删除。 */
	public static boolean pruneStaleKnowledgeOnSave;
	/** 强制无 EMC 的物品类名前缀（默认 AE2 存储元件）；见 {@code PeForbiddenEmc}。 */
	public static String[] forbiddenEmcClassPrefixes;
	/** 自动重算的延迟 tick 数，让迟到模组与客户端同步落定。 */
	public static int autoReloadEmcDelayTicks;
	public static int timeWatchMaxBindings;
	// Forge Configuration 没有 BigInteger 读取，配置项是十进制字符串，这里存解析后的值
	public static final BigInteger TIME_WATCH_CAPACITY_DEFAULT = new BigInteger("100000000000000000000");
	public static BigInteger timeWatchCapacityEU = TIME_WATCH_CAPACITY_DEFAULT;
	public static long timeWatchPullPerTickLimit = -1L;
	/** 普通方块加速的全局预算（毫秒），规格 21.4 只允许 1 / 2 / 5 三档；玩家可在面板里另行选择 */
	public static int timeWatchBudgetMs = 1;
	/** 加速预算的「玩家上限」（毫秒）：规格 22.1 里 clamp 的上界，三档 1 / 2 / 5 */
	public static double timeWatchTargetMspt = 50.0D;
	/** 硬熔断天花板（毫秒）：连续超限到触发（规格 22.4） */
	public static double timeWatchHardCeilingMspt = 55.0D;
	/**
	 * 硬熔断需要连续超限的 tick 数（默认 3，规格 22.10）。
	 * <p>
	 * 不能取大：单 tick 爆炸之后滚动平均立刻越过目标值、预算归零、{@code spent} 变 false、计数器当 tick 归零，
	 * 所以「瞬时超限 + 连续 N」里的 N 必须小到能在一次持续性成本低估里凑满（规格 22.10.1）。
	 */
	public static int timeWatchHardCeilingTicks = 3;
	/** 软刹车安全系数（规格 22.1 的 SAFETY=0.5）与目标 tick 时间（TARGET=50ms），折进预算公式 */
	public static final double TIME_WATCH_BUDGET_SAFETY = 0.5D;
	/** 预算上限的合法档位（规格 22.1）：玩家只能在 1 / 2 / 5 ms 之间切换 */
	public static final int[] TIME_WATCH_BUDGET_TIERS = {1, 2, 5};
	public static boolean enableArcaneTablet;
	public static boolean enableExpansionStar;
	public static boolean enableInfiniteFuel;
	public static boolean enableInfiniteSteak;
	public static boolean enableBuildersWand;
	public static boolean enableRodOfHarmony;
	public static int buildersWandMaxBlocks;
	public static int buildersWandBlocksPerTick;
	public static int rodOfHarmonyCostPerBlock;
	public static int rodOfHarmonyCostPerWallBlock;
	public static int rodOfHarmonyMaxDistance;
	public static int rodOfHarmonySafeRadius;
	public static boolean enableAEGU;
	public static boolean enableUEGA;
	public static boolean enableStoneAlwaysEdible;

	// 三把 PE 弓（暗物质 / 红物质 / 星辰）的强化参数，统一放在 gemBows 分类
	public static boolean bowOnlyHostileTargets;
	public static boolean bowTargetsPlayers;
	public static int bowMultishotCount;
	public static float bowMultishotSpread;
	public static float bowMultishotDamageScale;
	public static int bowPierceCount;
	public static float bowPierceDamageScale;
	public static float bowStarlightDamageScale;

	// 宝石套装（Gem Armor）的跨模组能力，四件齐全才生效
	public static boolean gemArmorSpacesuit;
	public static boolean gemArmorHazmat;

	// 穿戴中的宝石护甲不许被第三方扒掉丢到地上（见 GemArmorStripGuard）
	public static boolean gemArmorNoStrip;

	// 宝石护腿（重力护腿）的加速下坠：开关、倍率，以及是否在飞行中也叠加

	// 宝石靴子的速度档位上限不再走配置：硬编码在 GemArmorSetting 的 maxValue（8.0）里
	// 宝石头盔（深渊头盔）的 RF 太阳能板：基准出力与升级上限
	public static int gemArmorRfPerTick;
	public static int gemArmorRfMaxLevel;

	public static boolean craftableTome;
	public static boolean altCraftingMat;
	public static boolean useOldDamage;
	public static int archangelPedCooldown;
	public static int bodyPedCooldown;
	public static int evertidePedCooldown;
	public static int harvestPedCooldown;
	public static int ignitePedCooldown;
	public static int lifePedCooldown;
	public static int repairPedCooldown;
	public static int swrgPedCooldown;
	public static int soulPedCooldown;
	public static int volcanitePedCooldown;
	public static int zeroPedCooldown;

	public static boolean interdictionMode;
	public static boolean pickaxeAoeVeinMining;
	public static boolean harvBandGrass;
	public static boolean useLootBalls;
	public static boolean pulsatingOverlay;
	public static boolean unsafeKeyBinds;
	public static float katarDeathAura;
	public static int projectileCooldown;
	public static boolean disableAllRadiusMining;

	public static boolean enablePickBlockTransmute;
	public static int pickBlockMaxStacks;
	public static boolean pickBlockCreativeFree;

	public static String sciFormat;

	public static boolean ignitionRingIgniteBlocks;
	public static boolean zeroRingPlaceSnow;

	// GTNH Integration Config
	public static boolean questMode;
	public static boolean enableNutritionIntegration;

	// emc 热重载
	public static boolean emcAutoReload;
	public static boolean verifyIncrementalEMC;

	// nbt 白名单 与 动态 nbt emc 计算
	public static String[] nbtWhitelistConfig;
	public static String[] dynamicEmcNbtConfig;

	// 消除 Item.itemRegistry.getNameForObject() 开销
	public static Map<Item, List<String>> nbtDistinctlist = new HashMap<>();
	public static Map<String, Double> dynamicEmcNbt = new HashMap<>();

	public static void init(File configFile) {

		Configuration config = new Configuration(configFile);
		try {
			config.load();

			// Load GTNH Integration config
			questMode = config.getBoolean("questMode", "integration", true, "Whether to add quest when BetterQuesting is loaded");
			enableNutritionIntegration = config.getBoolean("enableNutritionIntegration", "nutrition", true, "If true and the Nutrition mod is loaded, the Body and Life Stones will also restore Nutrition nutrient values when they restore hunger.");

			emcAutoReload = config.getBoolean("autoReloadEMC", "emc", true, "Watch config/ProjectE/custom_emc.cfg for external changes and hot reload the EMC values incrementally.");
			verifyIncrementalEMC = config.getBoolean("verifyIncrementalEMC", "emc", false, "Verify incremental EMC with a full remap at most once per 60 seconds. Debug only: runs synchronously on the server thread and may stall ticks. Does not save mapping.cfg. Verification failure rolls back the update.");

			showUnlocalizedNames = config.getBoolean("unToolTips", "misc", false, "Show item unlocalized names in tooltips (useful for custom EMC registration)");
			showODNames = config.getBoolean("odToolTips", "misc", false, "Show item Ore Dictionary names in tooltips (useful for custom EMC registration)");
			showEMCTooltip = config.getBoolean("emcToolTips", "misc", true, "Show the EMC value as a tooltip on items and blocks");
			showStatTooltip = config.getBoolean("statToolTips", "misc", true, "Show stats as tooltips for various ProjectE blocks");
			showPedestalTooltip = config.getBoolean("pedestalToolTips", "misc", true, "Show DM pedestal functions in item tooltips");
			showPedestalTooltipInGUI = config.getBoolean("pedestalToolTipsInGUI", "misc", false, "Show pedestal function tooltips only in pedestal GUI");
			useLootBalls = config.getBoolean("useLootBalls", "misc", false, "Make loot balls for drops. Disabling this may potentially cause bad performance when large amounts of loot are spawned!");
			pulsatingOverlay = config.getBoolean("pulsatingOverlay", "misc", false, "The Philosopher's Stone overlay softly pulsates");
			unsafeKeyBinds = config.getBoolean("unsafeKeyBinds", "misc", false, "False requires your hand be empty for Gem Armor Offensive Abilities to be readied or triggered");
			projectileCooldown = config.getInt("projectileCooldown", "misc", 0, 0, Integer.MAX_VALUE, "A cooldown (in ticks) for firing projectiles");
			enablePickBlockTransmute = config.getBoolean("enablePickBlockTransmute", "misc", true, "Consume EMC to get the targeted block directly when pick blocking it (middle click)");
			pickBlockMaxStacks = config.getInt("pickBlockMaxStacks", "misc", 1, 1, 64, "Maximum number of stacks given by one pick block transmutation");
			pickBlockCreativeFree = config.getBoolean("pickBlockCreativeFree", "misc", true, "If true pick block transmutation costs no EMC in creative mode");
			sciFormat = config.getString("sciFormat", "misc", "e", "The string used as a separator for scientific notation in tooltips");

			enableTimeWatch = config.getBoolean("enableTimeWatch", "items", true, "Enable Watch of Flowing Time");
			enableTimeWatchWireless = config.getBoolean("enableTimeWatchWireless", "items", true, "Enable wireless block binding on the Watch of Flowing Time (shift + right click a block to bind, shift + right click air to open the binding panel)");
			// 默认关：EMC 演算已经放在 FMLServerStartedEvent（严格晚于所有 FMLServerStartingEvent
			// 回调），已知在 serverStarting 里灌配方/删配方的模组（如 ScienceNotLeisure 的
			// RecipeLoader.loadServerStart）都已被覆盖。只有当某个模组晚到「世界加载阶段」才注册配方
			// 时才需要打开这个开关——症状就是进存档若干秒内物品无 EMC、手动 /projecte reloadEMC 后出现。
			// 2026-11-27 用户要求重新打开（默认 true）。剪枝是永久删除，判据是运行期 EMC 表，
			// 所以 TransmutationProps.pruneStaleKnowledge 里保留了 35% 质量损失闸门：
			// 一轮要删超过 35% 就整轮跳过并打 warning，避免 EMC 表塌掉时把玩家知识一起销毁。
			pruneStaleKnowledgeOnSave = config.getBoolean("pruneStaleKnowledgeOnSave", "emc", true,
				"Drop knowledge entries whose item currently has no EMC value, on every load and save. "
					+ "Enabled by default. The prune is permanent, so a 35% mass-loss guard stays in place: a round that "
					+ "would drop more than 35% of the entries is skipped with a warning, because that usually means the EMC "
					+ "table itself is incomplete this session (mapper failure, mod id shift) rather than the knowledge being stale.");
			forbiddenEmcClassPrefixes = config.getStringList("forbiddenEmcClassPrefixes", "emc", new String[] {
				"appeng.items.storage.",
				"appeng.items.tools.powered.ToolPortableCell" },
				"Item classes that are FORCED to have no EMC, even if /projecte setEMC or custom_emc.cfg gives them a value. Matched against the item class name (startsWith). Default blocks every AE2 storage cell: a cell is a container, so pricing one turns it into an infinite item duplicator through the transmutation table.");
			autoReloadEmcOnJoin = config.getBoolean("autoReloadEmcOnJoin", "emc", false,
				"Backstop only: recompute the whole EMC table once shortly after a player joins. Leave false normally; enable only if a mod registers recipes later than FMLServerStartedEvent (symptom: items without EMC until a manual /projecte reloadEMC).");
			autoReloadEmcDelayTicks = config.getInt("autoReloadEmcDelayTicks", "emc", 100, 1, 12000,
				"Delay in ticks between the first player login and the automatic EMC recompute. The full remap is synchronous, so keep this well above the world load burst.");
			timeWatchMaxBindings = config.getInt("timeWatchMaxBindings", "items", 32, 1, 1024, "Maximum number of blocks a single Watch of Flowing Time may bind (acceleration targets and bound power sources together)");
			timeWatchCapacityEU = parseBigInteger(config.getString("timeWatchCapacityEU", "items", TIME_WATCH_CAPACITY_DEFAULT.toString(),
				"EU capacity of one Watch of Flowing Time, as a decimal string. BigInteger is required because late game GT EU values exceed the long range."), TIME_WATCH_CAPACITY_DEFAULT);
			// Forge 1.7.10 的 Configuration/Property 都没有读取 long 的方法，这条同样走十进制字符串
			timeWatchPullPerTickLimit = parseLong(config.getString("timeWatchPullPerTickLimit", "items", "-1",
				"Maximum EU the Watch may pull out of its bound power sources per tick, across all bindings. -1 = unlimited."), -1L);
			// 规格 22.1：加速上限只有 1 / 2 / 5 ms 三档，配成别的值一律折到最近的档位
			timeWatchBudgetMs = snapBudgetMs(config.getInt("timeWatchBudgetMs", "items", 1, 1, 5,
				"Upper bound (in milliseconds) of the adaptive time budget the Watch of Flowing Time may spend on plain block acceleration per tick. Allowed tiers are 1, 2 and 5; other values snap to the nearest tier. The actual budget shrinks as server MSPT rises."));
			timeWatchTargetMspt = config.getFloat("timeWatchTargetMspt", "items", 50.0F, 1.0F, 1000.0F,
				"Target server tick time (milliseconds). Budget = clamp((target - current MSPT) * 0.5, 0, upper bound); once MSPT exceeds the target the budget becomes 0 and nothing is accelerated.");
			timeWatchHardCeilingMspt = config.getFloat("timeWatchHardCeilingMspt", "items", 55.0F, 1.0F, 1000.0F,
				"MSPT (milliseconds) the adaptive soft brake is never supposed to reach. Used only by the hard safety breaker.");
			timeWatchHardCeilingTicks = config.getInt("timeWatchHardCeilingTicks", "items", 3, 1, 1200,
				"Number of consecutive ticks the measured last-tick time must stay above the hard ceiling, while budget was really spent, before the safety breaker pauses measured-poll acceleration (spec 22.9 / 22.10). Default 3.");
			enableArcaneTablet = config.getBoolean("enableArcaneTablet", "items", true, "Enable Arcane Transmutation Tablet");
			enableExpansionStar = config.getBoolean("enableExpansionStar", "items", true, "Enable Stars backported from Project Expansion");
			enableInfiniteFuel = config.getBoolean("enableInfiniteFuel", "items", true, "Enable Infinite Fuel backported from Project Expansion");
			enableInfiniteSteak = config.getBoolean("enableInfiniteSteak", "items", true, "Enable Infinite Steak backported from Project Expansion");
			enableBuildersWand = config.getBoolean("enableBuildersWand", "items", true, "Enable EMC Builders Wand");
			enableRodOfHarmony = config.getBoolean("enableRodOfHarmony", "items", true, "Enable Rod of Harmony");
			buildersWandMaxBlocks = config.getInt("buildersWandMaxBlocks", "items", 1024, 1, 4096, "Maximum number of blocks a single Builders Wand operation may place");
			buildersWandBlocksPerTick = config.getInt("buildersWandBlocksPerTick", "items", 128, 1, 4096, "Maximum number of blocks the Builders Wand may place per server tick");
			rodOfHarmonyCostPerBlock = config.getInt("rodOfHarmonyCostPerBlock", "items", 8, 0, Integer.MAX_VALUE, "EMC cost per block flown with the Rod of Harmony");
			rodOfHarmonyCostPerWallBlock = config.getInt("rodOfHarmonyCostPerWallBlock", "items", 576, 0, Integer.MAX_VALUE, "EMC cost per solid block tunnelled through with the Rod of Harmony");
			rodOfHarmonyMaxDistance = config.getInt("rodOfHarmonyMaxDistance", "items", 0, 0, 512, "Maximum Rod of Harmony travel distance in blocks; 0 means server view distance * 16");
			rodOfHarmonySafeRadius = config.getInt("rodOfHarmonySafeRadius", "items", 2, 0, 8, "Horizontal radius searched for a safe landing spot by the Rod of Harmony");
			enableAEGU = config.getBoolean("enableAEGU", "items", true, "Enable Alchemical Energy Generating Unit");
			enableUEGA = config.getBoolean("enableUEGA", "items", true, "Enable Ultimate Energy Generating Array");
			enableStoneAlwaysEdible = config.getBoolean("enableStoneAlwaysEdible", "items", true, "If true, carrying a Body Stone or Life Stone in the main inventory or a Baubles slot lets you keep eating while your hunger bar is full. Does not consume EMC.");
			// 三把弓的强化参数：追踪的目标筛选、多重射击、穿透、星辰长弓的伤害倍率
			bowOnlyHostileTargets = config.getBoolean("bowOnlyHostileTargets", "gemBows", true,
				"If true, a homing arrow only locks onto hostile mobs (IMob): farm animals, villagers and pets are ignored. Set to false to let homing pick any living creature.");
			bowTargetsPlayers = config.getBoolean("bowTargetsPlayers", "gemBows", false,
				"If true, homing arrows and the Starlight Longbow's hitscan may also hit players. Off by default so a shot never lands on a bystander.");
			bowMultishotCount = config.getInt("bowMultishotCount", "gemBows", 3, 1, 9,
				"Arrows the Dark Matter Bow fires per shot (a fan). 1 restores the plain single-arrow behaviour; the EMC cost is charged once per shot, not per arrow.");
			bowMultishotSpread = config.getFloat("bowMultishotSpread", "gemBows", 7.0F, 0.0F, 45.0F,
				"Half-angle in degrees between adjacent arrows of the Dark Matter Bow's fan.");
			bowMultishotDamageScale = config.getFloat("bowMultishotDamageScale", "gemBows", 0.7F, 0.1F, 1.0F,
				"Damage multiplier applied to every arrow of the Dark Matter Bow's fan, so spreading the shot is not a free damage buff.");
			bowPierceCount = config.getInt("bowPierceCount", "gemBows", 2, 0, 8,
				"Targets the Red Matter Bow's arrow may pass through before it stops. 0 disables piercing.");
			bowPierceDamageScale = config.getFloat("bowPierceDamageScale", "gemBows", 0.8F, 0.1F, 1.0F,
				"Damage multiplier applied each time a Red Matter arrow pierces through a target.");
			bowStarlightDamageScale = config.getFloat("bowStarlightDamageScale", "gemBows", 1.0F, 0.1F, 10.0F,
				"Damage multiplier for the Starlight Longbow's hitscan hit. Base damage is the Red Matter Katar's attack (23), so 1.0 means one full-draw shot hits as hard as one Katar swing.");

			ignitionRingIgniteBlocks = config.getBoolean("ignitionRingIgniteBlocks", "items", false, "If true, the Ignition Ring will passively ignite surrounding blocks.");
			zeroRingPlaceSnow = config.getBoolean("zeroRingPlaceSnow", "items", false, "If true, the Zero Ring will passively freeze water and place snow around the player.");

			// 宝石套装的跨界能力：两个开关都只影响"外套齐全"的判定结果，不改变宝石套装本身的伤害减免
			gemArmorSpacesuit = config.getBoolean("gemArmorSpacesuit", "gemarmor", true,
				"If true, wearing the full Gem Armor set makes it act as a Galacticraft spacesuit: Galacticraft's oxygen suffocation damage is cancelled, so the set supplies its own oxygen. Requires Galacticraft; has no effect when it is absent.");
			gemArmorHazmat = config.getBoolean("gemArmorHazmat", "gemarmor", true,
				"If true, each Gem Armor piece declares protection against all of GregTech's standard hazards (biological, gas, radiological, frost, heat, electrical), so the full set counts as a complete hazmat suit. The SPACE hazard is granted to the full set as well. Requires GregTech.");
			gemArmorNoStrip = config.getBoolean("gemArmorNoStrip", "gemarmor", true,
				"If true, a worn Gem Armor piece can no longer be knocked off the player by another mod. Implemented generically: if an armor slot is emptied while an item entity holding that very stack appears nearby in the same tick, the slot is restored and the dropped copy is removed. No mod is special-cased; player-initiated removal and death are unaffected.");

			// 重力护腿：潜行 + 空中 + 正在向下 -> 额外下坠。原版每 tick 的重力加速度是 0.08，
			// 所以 5.0 恰好等于历史行为那行写死的 -0.40，改配置不会改变已有手感

			// 宝石靴子的移速/飞行上限已硬编码为 8.0（GemArmorSetting 的 maxValue），不再提供配置项
			// 头盔的 RF 太阳能板：靠游离 EMC 发电，不看白天/露天，也不花玩家自己的 EMC
			gemArmorRfPerTick = config.getInt("gemArmorRfPerTick", "gemarmor", 4000, 0, 1000000,
				"Base RF per tick the Gem Helmet feeds into every RF item carried (CoFH Redstone Flux only, EU is never touched). The helmet's upgrade level multiplies this. 0 disables the solar panel.");
			gemArmorRfMaxLevel = config.getInt("gemArmorRfMaxLevel", "gemarmor", 66, 0, 66,
				"Highest upgrade level the in-game panel allows on the Gem Helmet. Default 66 = one Energy Collector MK1 + one MK2 + one stack of 64 MK3: the first three levels multiply output by 1.5 / 1.5 / 2.5 and every level past that by a further 1.01.");

			craftableTome = config.getBoolean("craftableTome", "difficulty", false, "The Tome of Knowledge can be crafted.");
			altCraftingMat = config.getBoolean("altCraftingMat", "difficulty", false, "If true some ProjectE items require a nether star instead of a diamond.");
			useOldDamage = config.getBoolean("useOldDamage", "difficulty", false, "If true the old damage amounts from ProjectE 1.4.7 and before will be used for weapons.");
			katarDeathAura = config.getFloat("katarDeathAura", "difficulty", 1000F, 0, Integer.MAX_VALUE, "Amount of damage Katar AOE deals");

			config.getCategory("pedestalcooldown").setComment("Cooldown for various items within the pedestal. A cooldown of -1 will disable the functionality.\n" +
				"A cooldown of 0 will cause the actions to happen every tick. Use caution as a very low value could cause TPS issues.");

			archangelPedCooldown = config.getInt("archangelPedCooldown", "pedestalcooldown", 40, -1, Integer.MAX_VALUE, "Delay between Archangel Smite shooting arrows while in the pedestal.");
			bodyPedCooldown = config.getInt("bodyPedCooldown", "pedestalcooldown", 10, -1, Integer.MAX_VALUE, "Delay between Body Stone healing 0.5 shanks while in the pedestal.");
			evertidePedCooldown = config.getInt("evertidePedCooldown", "pedestalcooldown", 20, -1, Integer.MAX_VALUE, "Delay between Evertide Amulet trying to start rain while in the pedestal.");
			harvestPedCooldown = config.getInt("harvestPedCooldown", "pedestalcooldown", 10, -1, Integer.MAX_VALUE, "Delay between Harvest Goddess trying to grow and harvest while in the pedestal.");
			ignitePedCooldown = config.getInt("ignitePedCooldown", "pedestalcooldown", 40, -1, Integer.MAX_VALUE, "Delay between Ignition Ring trying to light entities on fire while in the pedestal.");
			lifePedCooldown = config.getInt("lifePedCooldown", "pedestalcooldown", 5, -1, Integer.MAX_VALUE, "Delay between Life Stone healing both food and hunger by 0.5 shank/heart while in the pedestal.");
			repairPedCooldown = config.getInt("repairPedCooldown", "pedestalcooldown", 20, -1, Integer.MAX_VALUE, "Delay between Talisman of Repair trying to repair player items while in the pedestal.");
			swrgPedCooldown = config.getInt("swrgPedCooldown", "pedestalcooldown", 70, -1, Integer.MAX_VALUE, "Delay between SWRG trying to smite mobs while in the pedestal.");
			soulPedCooldown = config.getInt("soulPedCooldown", "pedestalcooldown", 10, -1, Integer.MAX_VALUE, "Delay between Soul Stone healing 0.5 hearts while in the pedestal.");
			volcanitePedCooldown = config.getInt("volcanitePedCooldown", "pedestalcooldown", 20, -1, Integer.MAX_VALUE, "Delay between Volcanite Amulet trying to stop rain while in the pedestal.");
			zeroPedCooldown = config.getInt("zeroPedCooldown", "pedestalcooldown", 40, -1, Integer.MAX_VALUE, "Delay between Zero Ring trying to extinguish entities and freezing ground while in the pedestal.");

			interdictionMode = config.getBoolean("interdictionMode", "effects", true, "If true the Interdiction Torch only affects hostile mobs. If false it affects all non blacklisted living entities.");

			pickaxeAoeVeinMining = config.getBoolean("pickaxeAoeVeinMining", "items", false, "Instead of vein mining the ore you right click with your Dark/Red Matter Pick/Star it vein mines all ores in an AOE around you like it did in ProjectE before version 1.4.4.");
			harvBandGrass = config.getBoolean("harvBandGrass", "items", false, "Allows the Harvest Goddess Band to passively grow tall grass, flowers, etc, on top of grass blocks.");
			disableAllRadiusMining = config.getBoolean("disableAllRadiusMining", "items", false, "If set to true, disables all radius-based mining functionaliy (right click of tools)");

			nbtWhitelistConfig = config.getStringList("nbtWhitelist", "nbt", new String[]{
				"Botania:specialFlower|type",
				"Botania:specialFlower|color",
				"etfuturum:shulker_box|color"
			}, "Format: modid:itemname|nbt_key. These NBT tags will be preserved and act as distinct items in the transmutation table.");

			dynamicEmcNbtConfig = config.getStringList("dynamicEmcNbt", "nbt", new String[]{
				"mana|0.001"
			}, "Format: nbt_key|emc_multiplier. When an item with this NBT is consumed, the value will be multiplied by the multiplier and added to EMC, then the tag is stripped.");

			parseNBTConfigs();

			PELogger.logInfo("Configuration file loaded.");
		}
		catch (Exception e) {
			PELogger.logFatal("Caught exception while loading config file!");
			e.printStackTrace();
		}
		finally {
			if (config.hasChanged())
				config.save();
		}
	}

	private static void parseNBTConfigs() {
		nbtDistinctlist.clear();
		for (String entry : nbtWhitelistConfig) {
			String[] split = entry.split("\\|");
			if (split.length != 2) continue;
			// 启动时直接解析出 Item
			Object obj = Item.itemRegistry.getObject(split[0]);
			if (obj instanceof Item item)
				nbtDistinctlist.computeIfAbsent(item, k -> new ArrayList<>()).add(split[1]);
		}

		dynamicEmcNbt.clear();
		for (String entry : dynamicEmcNbtConfig) {
			String[] split = entry.split("\\|");
			if (split.length == 2) {
				try {
					dynamicEmcNbt.put(split[0], Double.parseDouble(split[1]));
				} catch (NumberFormatException e) {
					PELogger.logError("Invalid multiplier for dynamic EMC NBT: " + entry);
				}
			}
		}
	}

	/**
	 * 把任意的毫秒预算折到最近的合法档位（规格 21.4）：1 / 2 / 5 ms。
	 * 配置里写 3 会落到 2，写 4 会落到 5，写负数落到 1。
	 */
	public static int snapBudgetMs(int millis) {
		int best = TIME_WATCH_BUDGET_TIERS[0];
		int bestDistance = Integer.MAX_VALUE;

		for (int tier : TIME_WATCH_BUDGET_TIERS) {
			int distance = Math.abs(millis - tier);

			if (distance < bestDistance) {
				bestDistance = distance;
				best = tier;
			}
		}

		return best;
	}

	/**
	 * 十进制字符串转 long：非法内容回退默认值，负数统一按 -1（不限）处理。
	 */
	private static long parseLong(String raw, long fallback) {
		if (raw == null || raw.trim().isEmpty()) return fallback;

		try {
			long value = Long.parseLong(raw.trim());
			return value < 0L ? -1L : value;
		} catch (NumberFormatException e) {
			PELogger.logError("Invalid long config value: " + raw + ", falling back to " + fallback);
			return fallback;
		}
	}

	/**
	 * 十进制字符串转 BigInteger：非法内容回退默认值，负数归零。
	 */
	private static BigInteger parseBigInteger(String raw, BigInteger fallback) {
		if (raw == null || raw.trim().isEmpty()) return fallback;

		try {
			BigInteger value = new BigInteger(raw.trim());
			return value.signum() < 0 ? BigInteger.ZERO : value;
		} catch (NumberFormatException e) {
			PELogger.logError("Invalid BigInteger config value: " + raw + ", falling back to " + fallback);
			return fallback;
		}
	}
}
