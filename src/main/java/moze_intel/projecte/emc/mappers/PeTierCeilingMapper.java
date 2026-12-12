package moze_intel.projecte.emc.mappers;

import java.util.Collections;

import net.minecraft.item.ItemStack;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.oredict.OreDictionary;

import moze_intel.projecte.emc.NormalizedSimpleStack;
import moze_intel.projecte.emc.collector.IMappingCollector;
import moze_intel.projecte.utils.PELogger;

/**
 * 原材料「档位封顶」映射：每个原材料的价格上限挂在一个 {@link NormalizedSimpleStack#forFake(String)} 节点上，
 * 再用一条 {@code 目标 <- fake} 的转换把它接进求解图。
 *
 * <p>为什么不直接 {@code setValueBefore(目标)}：那是「固定值」，{@code SimpleGraphMapper} 命中固定值就跳过配方更新
 * （见 {@code SimpleGraphMapper} 的生成循环），任何更便宜的产线都会变成套利通道
 * （煤粉电解出的碳粉实测 16，按档位写死会顶成 512，差 32 倍的印钞机）。
 * 走 fake 节点则进入 {@code min()} 语义：<b>配方能算出更低值就以配方为准</b>，本表只在「配方算不出来」或「配方更贵」时生效。</p>
 *
 * <p>优先级（本工程约定，从高到低）：手动 {@code /projecte setEMC}（{@code custom_emc.cfg}，{@code CustomEMCMapper}
 * 对目标物品 {@code setValueBefore}，冻结） &gt; 配方推导 &gt; 本表封顶。因此本 mapper 必须排在
 * {@code CustomEMCMapper} 之前。</p>
 *
 * <p>本表由 {@code Temp/emc-audit/elements-draft.json} 生成；改数值请改那份 JSON 再重新生成，保持单一来源。</p>
 */
public class PeTierCeilingMapper implements IEMCMapper<NormalizedSimpleStack, Double> {

	/** 档位序列，每档 x4。索引即档位号：0=石器 1=蒸汽 2=LV 3=MV 4=HV 5=EV 6=IV 7=LuV 8=ZPM 9=UV 10=UHV 11=UEV 12=UIV 13=UMV 14=UXV。 */
	private static final double[] TIER = {
		32D, 128D, 512D, 2048D, 8192D, 32768D, 131072D, 524288D,
		2097152D, 8388608D, 33554432D, 134217728D, 536870912D, 2147483648D, 8589934592D
	};

	/** 形态：粉走矿辞 {@code dust<Name>}（逐个成员建边），流体走 {@code forFluid(名)}（按 1000 mB 建边）。 */
	private enum Form { DUST, FLUID }

	private static final class Entry {

		final String name;
		final Form form;
		final int tier;

		Entry(String name, Form form, int tier) {
			this.name = name;
			this.form = form;
			this.tier = tier;
		}
	}

	private static final Entry[] TABLE = {
		new Entry("Adamantium", Form.DUST, 8),
		new Entry("Alduorite", Form.DUST, 6),
		new Entry("Americium", Form.DUST, 9),
		new Entry("Antimony", Form.DUST, 2),
		new Entry("Arsenic", Form.DUST, 2),
		new Entry("Barium", Form.DUST, 4),
		new Entry("Bedrockium", Form.DUST, 9),
		new Entry("Beryllium", Form.DUST, 7),
		new Entry("Bismuth", Form.DUST, 6),
		new Entry("Boron", Form.DUST, 3),
		new Entry("Cadmium", Form.DUST, 2),
		new Entry("Caesium", Form.DUST, 8),
		new Entry("Calcium", Form.DUST, 2),
		new Entry("Californium", Form.DUST, 9),
		new Entry("CallistoIce", Form.DUST, 6),
		new Entry("Cerium", Form.DUST, 6),
		new Entry("Chrome", Form.DUST, 3),
		new Entry("CosmicNeutronium", Form.DUST, 9),
		new Entry("Desh", Form.DUST, 5),
		new Entry("Dilithium", Form.DUST, 11),
		new Entry("Draconium", Form.DUST, 8),
		new Entry("DraconiumAwakened", Form.DUST, 9),
		new Entry("Dysprosium", Form.DUST, 8),
		new Entry("Endium", Form.DUST, 9),
		new Entry("Erbium", Form.DUST, 8),
		new Entry("Europium", Form.DUST, 8),
		new Entry("Firestone", Form.DUST, 12),
		new Entry("Flerovium", Form.DUST, 13),
		new Entry("Force", Form.DUST, 7),
		new Entry("Gadolinium", Form.DUST, 6),
		new Entry("Gallium", Form.DUST, 2),
		new Entry("Holmium", Form.DUST, 9),
		new Entry("Ichorium", Form.DUST, 6),
		new Entry("Indium", Form.DUST, 6),
		new Entry("InfinityCatalyst", Form.DUST, 10),
		new Entry("Iridium", Form.DUST, 6),
		new Entry("Knightmetal", Form.DUST, 6),
		new Entry("Lanthanum", Form.DUST, 8),
		new Entry("Ledox", Form.DUST, 6),
		new Entry("Lithium", Form.DUST, 2),
		new Entry("Lutetium", Form.DUST, 8),
		new Entry("Magnesium", Form.DUST, 2),
		new Entry("Manganese", Form.DUST, 3),
		new Entry("MeteoricIron", Form.DUST, 4),
		new Entry("Mithril", Form.DUST, 6),
		new Entry("Molybdenum", Form.DUST, 5),
		new Entry("MysteriousCrystal", Form.DUST, 8),
		new Entry("Mytryl", Form.DUST, 7),
		new Entry("Naquadah", Form.DUST, 6),
		new Entry("NaquadahEnriched", Form.DUST, 8),
		new Entry("Naquadria", Form.DUST, 8),
		new Entry("Neodymium", Form.DUST, 5),
		new Entry("Neutronium", Form.DUST, 8),
		new Entry("Niobium", Form.DUST, 5),
		new Entry("Orichalcum", Form.DUST, 6),
		new Entry("Oriharukon", Form.DUST, 8),
		new Entry("Palladium", Form.DUST, 6),
		new Entry("Phosphorus", Form.DUST, 4),
		new Entry("Plutonium", Form.DUST, 6),
		new Entry("Plutonium241", Form.DUST, 4),
		new Entry("Potassium", Form.DUST, 5),
		new Entry("Praseodymium", Form.DUST, 10),
		new Entry("Promethium", Form.DUST, 14),
		new Entry("Quantium", Form.DUST, 7),
		new Entry("Rhodium", Form.DUST, 7),
		new Entry("Rubidium", Form.DUST, 11),
		new Entry("Runite", Form.DUST, 10),
		new Entry("Ruthenium", Form.DUST, 6),
		new Entry("Samarium", Form.DUST, 7),
		new Entry("Scandium", Form.DUST, 8),
		new Entry("Shadow", Form.DUST, 3),
		// 多晶硅粉：产线约分掉循环产物后严格等于 1 硅粉 -> 1 多晶硅粉（用户实测），
		// 所以这里跟硅粉同档（LV=512）。它自己的所有配方都是多产物（钠+四氯硅烷 / 氢单元+
		// 三氯硅烷 / 硅烷…），会被 GTMapper 的单产出闸门整条丢弃，只能靠这张表兜住。
		// 多晶硅粉：产线约分掉循环产物后严格等于 1 硅粉 -> 1 多晶硅粉（用户实测），
		// 所以与硅粉同档（MV=2048）。多晶硅自己的配方全是多产物（钠+四氯硅烷 / 氢单元+
		// 三氯硅烷 / 硅烷…），会被单产出闸门整条丢弃，只能靠这张表兜住。
		new Entry("SiliconSolarGrade", Form.DUST, 3),
		new Entry("Silicon", Form.DUST, 3),
		new Entry("Sodium", Form.DUST, 3),
		new Entry("Strontium", Form.DUST, 8),
		new Entry("Sulfur", Form.DUST, 1),
		new Entry("Tantalum", Form.DUST, 2),
		new Entry("Tellurium", Form.DUST, 7),
		new Entry("Terbium", Form.DUST, 14),
		new Entry("Thorium", Form.DUST, 5),
		new Entry("Thulium", Form.DUST, 10),
		new Entry("Tiberium", Form.DUST, 8),
		new Entry("Titanium", Form.DUST, 5),
		new Entry("Trinium", Form.DUST, 7),
		new Entry("Tritanium", Form.DUST, 8),
		new Entry("Tungsten", Form.DUST, 6),
		new Entry("Uranium", Form.DUST, 5),
		new Entry("Vanadium", Form.DUST, 3),
		new Entry("Vinteum", Form.DUST, 6),
		new Entry("Ytterbium", Form.DUST, 8),
		new Entry("Yttrium", Form.DUST, 6),
		new Entry("Zinc", Form.DUST, 2),
		new Entry("Zirconium", Form.DUST, 6),
		new Entry("argon", Form.FLUID, 4),
		new Entry("chlorine", Form.FLUID, 3),
		new Entry("fluorine", Form.FLUID, 4),
		new Entry("helium", Form.FLUID, 4),
		new Entry("hydrogen", Form.FLUID, 2),
		new Entry("krypton", Form.FLUID, 5),
		new Entry("mercury", Form.FLUID, 2),
		new Entry("molten.dragonblood", Form.FLUID, 12),
		new Entry("molten.hypogen", Form.FLUID, 12),
		new Entry("molten.magic", Form.FLUID, 2),
		new Entry("neon", Form.FLUID, 5),
		new Entry("nitrogen", Form.FLUID, 2),
		new Entry("oganesson", Form.FLUID, 9),
		new Entry("oxygen", Form.FLUID, 2),
		new Entry("radon", Form.FLUID, 5),
		new Entry("xenon", Form.FLUID, 6),
	};

	@Override
	public String getName() {
		return "PeTierCeilingMapper";
	}

	@Override
	public String getDescription() {
		return "Cap raw-material EMC at a per-tier ceiling; recipes may still lower it.";
	}

	@Override
	public boolean isAvailable() {
		return true;
	}

	@Override
	public void addMappings(IMappingCollector<NormalizedSimpleStack, Double> mapper, Configuration config) {
		if (!config.getBoolean("enableTierCeiling", "general", true,
			"把原材料价格封顶在档位值。关掉它则这些材料完全由配方推导。")) {
			return;
		}
		int items = 0, fluids = 0, missing = 0;
		for (Entry e : TABLE) {
			NormalizedSimpleStack fake = NormalizedSimpleStack.forFake("pe.tierCeiling." + e.name);
			if (e.form == Form.DUST) {
				mapper.setValueBefore(fake, TIER[e.tier]);
				int hit = 0;
				for (ItemStack stack : OreDictionary.getOres("dust" + e.name)) {
					if (stack == null || stack.getItem() == null) continue;
					mapper.addConversion(1, NormalizedSimpleStack.forItem(stack), Collections.singletonList(fake));
					hit++;
				}
				if (hit == 0) missing++; else items += hit;
			} else {
				// 表里存的是 per-mB，fake 的值按每桶（1000 mB）折算，转换也按 1000 mB 写
				mapper.setValueBefore(fake, TIER[e.tier]);
				NormalizedSimpleStack fluid = NormalizedSimpleStack.forFluid(e.name);
				if (fluid == null) { missing++; continue; }
				mapper.addConversion(1000, fluid, Collections.singletonList(fake));
				fluids++;
			}
		}
		PELogger.logInfo("Tier ceiling applied: " + items + " dust item(s), " + fluids + " fluid(s), " + missing + " missing");
	}
}
