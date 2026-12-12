package moze_intel.projecte.emc;

import moze_intel.projecte.PECore;
import moze_intel.projecte.api.event.EMCRemapEvent;
import moze_intel.projecte.emc.arithmetics.DoubleArithmetic;
import moze_intel.projecte.emc.collector.IMappingCollector;
import moze_intel.projecte.emc.mappers.APICustomConversionMapper;
import moze_intel.projecte.emc.mappers.APICustomEMCMapper;
import moze_intel.projecte.emc.mappers.CraftingMapper;
import moze_intel.projecte.emc.mappers.CustomEMCMapper;
import moze_intel.projecte.emc.mappers.FluidMapper;
import moze_intel.projecte.emc.mappers.IEMCMapper;
import moze_intel.projecte.emc.mappers.IntegrationMapper;
import moze_intel.projecte.emc.mappers.LazyMapper;
import moze_intel.projecte.emc.mappers.OreDictionaryMapper;
import moze_intel.projecte.emc.mappers.PeTierCeilingMapper;
import moze_intel.projecte.emc.mappers.SmeltingMapper;
import moze_intel.projecte.emc.mappers.customConversions.CustomConversionMapper;
import moze_intel.projecte.playerData.Transmutation;
import moze_intel.projecte.utils.PELogger;
import moze_intel.projecte.utils.PrefixConfiguration;
import net.minecraft.item.Item;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.oredict.OreDictionary;

import java.io.File;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class EMCMapper
{
	public static boolean enableNBTprocess = true;
	public static Map<SimpleStack, Double> emc = new HashMap<>();

	/**
	 * 求解之后的补救钩子：在 {@code generateValues()} 之后再跑一轮，给「求解器算不出来」的节点补值。
	 *
	 * <p>存在的理由：ProjectE 的转换只有「输出 ← 输入」这一种加法语法，多产物配方只能整条丢弃
	 * （{@code GTMapper} 的 {@code out.size() != 1}）。可真实存在的多产物配方往往是
	 * 「主产物 + 残渣」，例如板材切割机的「硅锭 → 16 晶圆 + 4 多晶硅粉」——主产物因此永远没有 EMC。
	 * 这类配方可以用一次方程解出来：{@code 主产物 = (输入总价 − 其它产物的价格) / 数量}，
	 * 但这个方程需要「其它产物已有解」，所以只能在求解之后做，不能在建图时做。</p>
	 *
	 * <p>写入用 {@code setValueBefore}（冻结），因为解出来的值就是盈亏平衡价：按这个价买卖不赚不亏。</p>
	 */
	public interface PostSolveHook {

		/**
		 * @param mapper 收集器，可用 {@code setValueBefore} 写入新值
		 * @param solved 上一轮求解结果（只读，用作「谁已经有值」的判据）
		 * @return 本轮新写入的节点数；0 表示没有新增，迭代提前结束
		 */
		int solve(IMappingCollector<NormalizedSimpleStack, Double> mapper, Map<NormalizedSimpleStack, Double> solved);
	}

	/** 由 {@code Integration} 在 GT 存在时注册；核心模块不引用任何 GT 类。 */
	public static final List<PostSolveHook> postSolveHooks = new ArrayList<>();

	/** 求解后钩子的总开关，落盘在 {@code config/ProjectE/mapping.cfg}。 */
	public static boolean enableResidualSolve = true;

	public static void map()
	{
		// 在开始映射前清空之前的记录
		clearMaps();

		List<IEMCMapper<NormalizedSimpleStack, Double>> emcMappers = Arrays.asList(
			new OreDictionaryMapper(),
			new LazyMapper(),
			// 原材料档位封顶：位置必须在 CustomEMCMapper 之前，手动 setEMC 才能压过它。
			// 它走 fake 节点而不是 setValueBefore，所以配方能算出更低值时以配方为准。
			new PeTierCeilingMapper(),
			APICustomEMCMapper.instance,
			new CustomConversionMapper(),
			new CustomEMCMapper(),
			new CraftingMapper(),
			new FluidMapper(),
			new SmeltingMapper(),
			new APICustomConversionMapper(),
			new IntegrationMapper()
		);

		// 废弃了 DoubleCollector 和 DoubleGenerator，直接使用单一实例！
		SimpleGraphMapper<NormalizedSimpleStack, Double> mapper = new SimpleGraphMapper<>(DoubleArithmetic.INSTANCE);

		Configuration config = new Configuration(new File(PECore.CONFIG_DIR, "mapping.cfg"));
		config.load();

		enableNBTprocess = config.getBoolean("enableNBTprocess", "general", true, "Process items that have different NBT tags as different items.");
		enableResidualSolve = config.getBoolean("residualSolve", "general", true,
			"After the normal solve, run one extra pass that prices the main output of multi-output recipes by solving (main = (inputs - other outputs) / amount). Needed for items like GT silicon wafers, whose recipes are always 'wafer + dust'.");

		PELogger.logInfo("Start to collect Mappings");
		for (IEMCMapper<NormalizedSimpleStack, Double> emcMapper : emcMappers) {
			if (!config.getBoolean(emcMapper.getName(), "enabledMappers", emcMapper.isAvailable(), emcMapper.getDescription()) || !emcMapper.isAvailable())
				continue;
			long start = System.currentTimeMillis();
			try {
				emcMapper.addMappings(mapper, new PrefixConfiguration(config, "mapperConfigurations." + emcMapper.getName()));
			}
			catch (Exception e) {
				PELogger.logFatal("Exception during Mapping Collection from Mapper %s. PLEASE REPORT THIS! EMC VALUES MIGHT BE INCONSISTENT!", emcMapper.getClass().getName());
				e.printStackTrace();
				continue;
			}
			PELogger.logInfo("Collected Mappings from %s. (took %.3fs)", emcMapper.getClass().getName(), (System.currentTimeMillis() - start) / 1e3);
		}

		long start = System.currentTimeMillis();
		NormalizedSimpleStack.addMappings(mapper);
		PELogger.logInfo("Collected Mappings from NormalizedSimpleStack. (took %.3fs)", (System.currentTimeMillis() - start) / 1e3);

		PELogger.logInfo("Mapping Collection finished");
		mapper.finishCollection();

		config.save();
		PELogger.logInfo("Start to generate Values");

		start = System.currentTimeMillis();
		// 将 graphMapperValues 写入 map() 内，生成结束后释放内存
		Map<NormalizedSimpleStack, Double> graphMapperValues = mapper.generateValues();
		graphMapperValues = runPostSolveHooks(mapper, graphMapperValues);
		filterEMCMap(graphMapperValues);
		// 强制无 EMC 的类别（AE2 存储元件等）放在最后剔：这样 setEMC / custom_emc.cfg 的
		// 冻结值也压不过它，手动定价同样拿不到 EMC。
		int forbidden = PeForbiddenEmc.prune(graphMapperValues);
		if (forbidden > 0) PELogger.logInfo("Pruned %d forbidden item(s) from the EMC table (see emc.forbiddenEmcClassPrefixes).", forbidden);
		PELogger.logInfo("EMC Values Generated! (took %.3fs)", (System.currentTimeMillis() - start) / 1e3);

		graphMapperValues.forEach((nss, val) -> {
			if (nss instanceof NormalizedSimpleStack.NSSItem nssItem) {
				Object obj = Item.itemRegistry.getObject(nssItem.itemName);
				int id = Item.itemRegistry.getIDForObject(obj);
				if (id == -1) {
					// 还是做一下判断，万一呢
					PELogger.logWarn("Item not found in registry for NSSItem: %s. Skipping...", nssItem.itemName);
					return;
				}
				if (nss instanceof NormalizedSimpleStack.NBTNSSItem nbtnssItem)
					emc.put(new NBTSimpleStack(id, nbtnssItem.damage, nbtnssItem.nbt), val);
				else emc.put(new SimpleStack(id, nssItem.damage), val);
			}
			else if (nss instanceof NormalizedSimpleStack.NSSFluid nssFluid) {
				emc.put(new FluidSimpleStack(nssFluid.fluid.getID()), val);
			}
		});

		NormalizedSimpleStack.clearMap();
		MinecraftForge.EVENT_BUS.post(new EMCRemapEvent());
		Transmutation.cacheFullKnowledge();
		FuelMapper.loadMap();
	}

	/**
	 * 反复「跑钩子 → 重新求解」，直到没有新节点或到达轮数上限。
	 *
	 * <p>为什么需要多轮：解出一条链上的主产物后，它才成为下一条链的「已知产物」。
	 * 轮数上限 8 是防病态的保险（正常 2~3 轮就收敛）。</p>
	 */
	private static Map<NormalizedSimpleStack, Double> runPostSolveHooks(SimpleGraphMapper<NormalizedSimpleStack, Double> mapper,
		Map<NormalizedSimpleStack, Double> values)
	{
		if (!enableResidualSolve || postSolveHooks.isEmpty())
			return values;

		for (int round = 1; round <= 8; round++) {
			int added = 0;
			for (PostSolveHook hook : postSolveHooks) {
				try {
					added += hook.solve(mapper, values);
				} catch (Throwable t) {
					// 钩子是可选增强：任何一个失败都不能让整张表没了
					PELogger.logWarn("Post-solve hook %s failed: %s", hook.getClass().getName(), t);
				}
			}
			if (added <= 0)
				return values;
			long start = System.currentTimeMillis();
			values = mapper.generateValues();
			PELogger.logInfo("Residual solve round %d: %d node(s) added. (took %.3fs)", round, added, (System.currentTimeMillis() - start) / 1e3);
		}
		return values;
	}

	/**
	 * Remove all entrys from the map, that are not {@link NormalizedSimpleStack.NSSItem} or {@link NormalizedSimpleStack.NSSFluid},
	 * have a value <= 0 or WILDCARD_VALUE as metadata.
	 */
	static void filterEMCMap(Map<NormalizedSimpleStack, Double> map) {
		// 使用 entrySet() 代替 keySet()，避免重复寻址查询
		// 接管之前 DoubleGenerator 负责的 <= 0 过滤，原地剔除，不产生新的 HashMap
		map.entrySet().removeIf(entry -> {
			if (entry.getValue() <= 0) return true;
			NormalizedSimpleStack nss = entry.getKey();
			if (nss instanceof NormalizedSimpleStack.NSSItem nssItem)
				return nssItem.damage == OreDictionary.WILDCARD_VALUE;
			return !(nss instanceof NormalizedSimpleStack.NSSFluid);
		});
	}

	public static boolean mapContains(SimpleStack key) {
		return emc.containsKey(key);
	}

	public static Double getEmcValue(SimpleStack stack) {
		return emc.get(stack);
	}

	public static void clearMaps() {
		emc.clear();
	}
}
