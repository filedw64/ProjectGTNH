package moze_intel.projecte.integration.gt;

import net.minecraft.item.ItemStack;

import bartworks.API.WerkstoffAdderRegistry;
import bartworks.system.material.Werkstoff;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.enums.TextureSet;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTModHandler;
import gregtech.common.items.IDMetaTool01;
import gregtech.common.items.MetaGeneratedTool01;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.utils.PELogger;

/**
 * Dark Matter / Red Matter as BartWorks Werkstoffe.
 *
 * <p>GT 工具不是"每种材料一件物品"：所有材料共用 {@code metatool.01}，材料信息存在
 * {@link gregtech.api.items.MetaGeneratedTool} 的 {@code GT.ToolStats} NBT 里。BartWorks 的
 * {@code ToolLoader} 会为每个"桥材料耐久 != 0 且拥有 plate 前缀"的 Werkstoff 自动生成一整批 GT 工具表，
 * 所以这里只负责把材料本身登记进去，不新建任何工具物品类、不调用 {@code addTool}。</p>
 *
 * <p>耐久链：{@link Werkstoff.Stats#setDurOverride(int)} 的值经 BW 的 {@code BridgeMaterialsLoader}
 * 写进桥材料的 durability，而 GT 用 {@code MaxDamage = 100 * mDurability * multiplier} 计算，
 * 9 种工具 stats 类的 multiplier 均为 1.0F——所以传的是 <b>目标耐久 / 100</b>。</p>
 *
 * <p>锭不由 BW 生成：两个材料的"锭"直接就是 ProjectE 的暗/红物质本体，桥材料只保留板/杆/工具头等
 * 金属加工前缀。矿辞必须在 BW 生成物品<b>之前</b>就站住（见 {@link #run()}），否则 BW 造工具表时
 * {@code OrePrefixes.ingot.get(bridge)} 抓不到 ProjectE 物质。</p>
 *
 * <p>时序：BW 的 {@code MainMod#init} 在 {@code WerkstoffLoader#runInit} 的第一行调
 * {@code WerkstoffAdderRegistry.run()}，所以本类必须在 preInit 里用
 * {@link WerkstoffAdderRegistry#addWerkstoffAdder(Runnable)} 登记，由 BW 在 init 时回调 {@link #run()}。
 * 依赖 init 之后的收尾（手柄改绑）放在 {@link #finalizeTools()}，由 {@code PECore} 在
 * {@code FMLLoadCompleteEvent} 门控调用。</p>
 */
public class PeGtMaterials implements Runnable {

	/** BW 尚未回调前的值；{@link #run()} 之后才可用。 */
	public static Werkstoff darkMatter;

	/** BW 尚未回调前的值；{@link #run()} 之后才可用。 */
	public static Werkstoff redMatter;

	/**
	 * 只做登记。真正的 {@link Werkstoff} 由 BW 在它自己的 init 里回调 {@link #run()} 创建，
	 * 因为材料必须赶在 BW 的 prefix / loader 扫描之前就存在于 registry 里。
	 */
	public static void register() {
		WerkstoffAdderRegistry.addWerkstoffAdder(new PeGtMaterials());
	}

	@Override
	public void run() {
		// 两个材料各自 try/catch：Integration 最外层那个 catch (Throwable) 会把整块吞掉，
		// 任何一个失败都必须自己隔离，否则另一个也一起没了。
		try {
			darkMatter = new Werkstoff(
				new short[] { 0x2E, 0x00, 0x4F },
				"Dark Matter",
				new Werkstoff.Stats().setDurOverride(102_400)
					.setSpeedOverride(32F)
					.setQualityOverride((byte) 7),
				Werkstoff.Types.MATERIAL,
				new Werkstoff.GenerationFeatures().disable()
					.addSimpleMetalWorkingItems()
					.addCraftingMetalWorkingItems(),
				26000,
				TextureSet.SET_DULL);
		} catch (Throwable t) {
			PELogger.logWarn("Failed to register the Dark Matter Werkstoff: " + t);
		}

		try {
			redMatter = new Werkstoff(
				new short[] { 0x99, 0x00, 0x00 },
				"Red Matter",
				new Werkstoff.Stats().setDurOverride(104_857_600)
					.setSpeedOverride(64F)
					.setQualityOverride((byte) 16),
				Werkstoff.Types.MATERIAL,
				new Werkstoff.GenerationFeatures().disable()
					.addSimpleMetalWorkingItems()
					.addCraftingMetalWorkingItems(),
				26001,
				TextureSet.SET_DULL);
		} catch (Throwable t) {
			PELogger.logWarn("Failed to register the Red Matter Werkstoff: " + t);
		}

		// 必须赶在 BW 生成物品之前：矿辞里先站住 ingotDarkMatter / ingotRedMatter，
		// 之后 BW 造工具表时 OrePrefixes.ingot.get(bridge) 才会解析到 ProjectE 物质。
		registerMatterIngot("ingotDarkMatter", 0, "Dark Matter");
		registerMatterIngot("ingotRedMatter", 1, "Red Matter");
	}

	/** 把一个 ProjectE 物质堆叠挂到桥材料的锭矿辞上。 */
	private static void registerMatterIngot(String oreName, int meta, String name) {
		try {
			GTOreDictUnificator.registerOre(oreName, new ItemStack(ObjHandler.matter, 1, meta));
			PELogger.logInfo("Linked " + oreName + " to the ProjectE " + name);
		} catch (Throwable t) {
			PELogger.logWarn("Failed to link " + oreName + " to the ProjectE " + name + ": " + t);
		}
	}

	/**
	 * BW 的 {@code ToolLoader} 生成了一整批 GT 工具表，但<b>不生成研钵</b>——研钵是 9 种工具里唯一缺的那个，
	 * 所以这里按 GT 自己的写法（{@code MetaGeneratedTool01#initCraftingShapedRecipes}）各补一条。
	 */
	public static void registerTools() {
		addMortar(darkMatter, "Dark Matter");
		addMortar(redMatter, "Red Matter");
	}

	private static void addMortar(Werkstoff werkstoff, String name) {
		try {
			if (werkstoff == null) {
				PELogger.logWarn("No " + name + " Werkstoff registered, skipping the mortar recipe");
				return;
			}
			Materials bridge = werkstoff.getBridgeMaterial();
			if (bridge == null) {
				PELogger.logWarn("The " + name + " Werkstoff has no bridge material yet, skipping the mortar recipe");
				return;
			}
			ItemStack ingot = werkstoff.get(OrePrefixes.ingot, 1);
			if (ingot == null) {
				PELogger.logWarn("The " + name + " Werkstoff has no ingot, skipping the mortar recipe");
				return;
			}
			GTModHandler.addCraftingRecipe(
				MetaGeneratedTool01.INSTANCE.getToolWithStats(
					IDMetaTool01.MORTAR.ID,
					1,
					bridge,
					Materials.Stone,
					null),
				GTModHandler.RecipeBits.NOT_REMOVABLE,
				new Object[] { " I ", "SIS", "SSS", 'I', ingot, 'S', OrePrefixes.stone });
		} catch (Throwable t) {
			PELogger.logWarn("Failed to add the " + name + " mortar recipe: " + t);
		}
	}

	/**
	 * 把 4 种"带独立手柄"的 GT 工具（硬锤 / 螺丝刀 / 锉刀 / 锯）改绑到钻石杆与暗物质杆，并重建它们的配方。
	 *
	 * <p>BW 在 init 里就按 {@code bridge.mHandleMaterial}（耐久 &gt; 5120 时被设成钨钢）把配方写进了
	 * 注册表，而 {@code GTShapedRecipe} 按具体堆叠匹配配料（{@code OreDictionary.itemMatches}，只看
	 * item + damage），改矿辞不会动到已落库的旧配方，所以只能删掉再建。</p>
	 *
	 * <p>删除必须 NBT 敏感：单参版 {@code removeRecipeByOutput(stack)} 内部是 {@code aIgnoreNBT = true}，
	 * 会把<b>所有材料</b>的同款工具配方一起删掉。</p>
	 */
	public static void finalizeTools() {
		rebuildToolRecipes(darkMatter, "Dark Matter", 0);
		rebuildToolRecipes(redMatter, "Red Matter", 1);
	}

	private static void rebuildToolRecipes(Werkstoff werkstoff, String name, int matterMeta) {
		try {
			if (werkstoff == null) {
				PELogger.logWarn("No " + name + " Werkstoff registered, skipping the tool recipes");
				return;
			}
			Materials bridge = werkstoff.getBridgeMaterial();
			if (bridge == null) {
				PELogger.logWarn("The " + name + " Werkstoff has no bridge material, skipping the tool recipes");
				return;
			}
			// canonical 也指向 ProjectE 物质，否则 NEI 与配方解析各走各的。
			GTOreDictUnificator.set(OrePrefixes.ingot, bridge, new ItemStack(ObjHandler.matter, 1, matterMeta));

			Materials newHandle;
			if (werkstoff == darkMatter) {
				newHandle = Materials.Diamond;
			} else {
				if (darkMatter == null) {
					PELogger.logWarn(
						"No Dark Matter Werkstoff to use as the " + name + " handle, skipping the tool recipes");
					return;
				}
				newHandle = darkMatter.getBridgeMaterial();
				if (newHandle == null) {
					PELogger.logWarn(
						"The Dark Matter Werkstoff has no bridge material, skipping the " + name + " tool recipes");
					return;
				}
			}

			// 手柄杆解析不到时 GT 的配方会静默丢弃（addCraftingRecipe 返回 false），
			// 结果是少掉几条配方却没有任何报警；宁可保留旧配方，也不要删完建不回来。
			ItemStack newHandleStick = GTOreDictUnificator.get(OrePrefixes.stick, newHandle, 1L);
			if (newHandleStick == null) {
				PELogger.logWarn(
					"Handle stick for " + newHandle.name() + " is null; keeping the original tool recipes for " + name);
				return;
			}

			ItemStack hardhammer = newTool(IDMetaTool01.HARDHAMMER.ID, bridge, newHandle);
			ItemStack screwdriver = newTool(IDMetaTool01.SCREWDRIVER.ID, bridge, newHandle);
			ItemStack file = newTool(IDMetaTool01.FILE.ID, bridge, newHandle);
			ItemStack saw = newTool(IDMetaTool01.SAW.ID, bridge, newHandle);
			if (hardhammer == null || screwdriver == null || file == null || saw == null) {
				PELogger.logWarn(
					"Could not build the new " + name + " tool stacks; keeping the original tool recipes");
				return;
			}

			Materials oldHandle = bridge.mHandleMaterial;
			int removed = removeToolRecipes(bridge, oldHandle, name);
			// 必须在删除之后、添加之前改：旧配方的 NBT 记的是旧手柄。
			bridge.mHandleMaterial = newHandle;

			int added = 0;
			// BW 为"无 gem"的材料生成了两条硬锤：无形状（工具头 + 手柄杆）与用锭（"XX " / "XXS" / "XX "）。
			// 两条的输出是同一个 ItemStack，所以一次 NBT 敏感删除会把它们一起清掉，这里再补回两条。
			added += addShapelessToolRecipe(
				hardhammer,
				GTModHandler.RecipeBits.DO_NOT_CHECK_FOR_COLLISIONS,
				new Object[] { OrePrefixes.toolHeadHammer.get(bridge), newHandleStick },
				name + " hard hammer (tool head)");
			added += addShapedToolRecipe(
				hardhammer,
				GTModHandler.RecipeBits.DO_NOT_CHECK_FOR_COLLISIONS,
				new Object[] { "XX ", "XXS", "XX ", 'X', OrePrefixes.ingot.get(bridge), 'S', newHandleStick },
				name + " hard hammer (ingot)");
			added += addShapedToolRecipe(
				screwdriver,
				GTModHandler.RecipeBits.DO_NOT_CHECK_FOR_COLLISIONS,
				new Object[] { " fS", " Sh", "W  ", 'S', OrePrefixes.stick.get(bridge), 'W', newHandleStick },
				name + " screwdriver");
			added += addShapedToolRecipe(
				file,
				GTModHandler.RecipeBits.MIRRORED | GTModHandler.RecipeBits.DO_NOT_CHECK_FOR_COLLISIONS,
				new Object[] { "P", "P", "S", 'P', OrePrefixes.plate.get(bridge), 'S', newHandleStick },
				name + " file");
			added += addShapelessToolRecipe(
				saw,
				GTModHandler.RecipeBits.DO_NOT_CHECK_FOR_COLLISIONS,
				new Object[] { OrePrefixes.toolHeadSaw.get(bridge), newHandleStick },
				name + " saw");

			PELogger.logInfo(
				"Rebuilt " + added + "/5 tool recipes for " + name
					+ " (handle -> " + newHandle.name() + ", removed " + removed + " stale)");
		} catch (Throwable t) {
			PELogger.logWarn("Failed to rebuild the " + name + " tool recipes: " + t);
		}
	}

	private static ItemStack newTool(int toolID, Materials primary, Materials handle) {
		try {
			return MetaGeneratedTool01.INSTANCE.getToolWithStats(toolID, 1, primary, handle, null);
		} catch (Throwable t) {
			PELogger.logWarn("Failed to build the metatool.01 stack " + toolID + ": " + t);
			return null;
		}
	}

	private static int removeToolRecipes(Materials bridge, Materials oldHandle, String name) {
		int removed = 0;
		removed += removeToolRecipe(IDMetaTool01.HARDHAMMER.ID, "hard hammer", bridge, oldHandle, name);
		removed += removeToolRecipe(IDMetaTool01.SCREWDRIVER.ID, "screwdriver", bridge, oldHandle, name);
		removed += removeToolRecipe(IDMetaTool01.FILE.ID, "file", bridge, oldHandle, name);
		removed += removeToolRecipe(IDMetaTool01.SAW.ID, "saw", bridge, oldHandle, name);
		return removed;
	}

	private static int removeToolRecipe(int toolID, String toolName, Materials bridge, Materials oldHandle,
		String name) {
		try {
			ItemStack output = MetaGeneratedTool01.INSTANCE.getToolWithStats(toolID, 1, bridge, oldHandle, null);
			if (output == null) {
				PELogger.logWarn(
					"Could not build the old " + name + " " + toolName + " stack, skipping its removal");
				return 0;
			}
			// 第 2 个实参 false = NBT 敏感，否则连别的材料的手柄变体也会一起被删掉。
			if (!GTModHandler.removeRecipeByOutput(output, false, false, false)) {
				PELogger.logWarn("No " + name + " " + toolName + " recipe matched the NBT-sensitive removal");
				return 0;
			}
			return 1;
		} catch (Throwable t) {
			PELogger.logWarn("Failed to remove the " + name + " " + toolName + " recipe: " + t);
			return 0;
		}
	}

	private static int addShapedToolRecipe(ItemStack result, long aBitMask, Object[] aRecipe, String description) {
		try {
			if (!GTModHandler.addCraftingRecipe(result, aBitMask, aRecipe)) {
				PELogger.logWarn("GT rejected the " + description + " recipe");
				return 0;
			}
			return 1;
		} catch (Throwable t) {
			PELogger.logWarn("Failed to add the " + description + " recipe: " + t);
			return 0;
		}
	}

	private static int addShapelessToolRecipe(ItemStack result, long aBitMask, Object[] aRecipe,
		String description) {
		try {
			if (!GTModHandler.addShapelessCraftingRecipe(result, aBitMask, aRecipe)) {
				PELogger.logWarn("GT rejected the shapeless " + description + " recipe");
				return 0;
			}
			return 1;
		} catch (Throwable t) {
			PELogger.logWarn("Failed to add the shapeless " + description + " recipe: " + t);
			return 0;
		}
	}
}
