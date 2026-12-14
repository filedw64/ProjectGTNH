package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.Random;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.common.blocks.TileEntityOres;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.integration.gt.PeOreHarvestState;
import moze_intel.projecte.utils.ToolSetting;

/**
 * <b>GT 矿石掉落的两个改造：贫瘠矿折回普通矿 + 玩家手持工具时掉落 4~16 倍。</b>
 *
 * <h2>为什么落点选在 {@code TileEntityOres#getDrops(Block, int)}</h2>
 * 那是 GT 真正算数的地方：{@code BlockOresAbstract#getDrops(World, int, int, int, int, int)} 只是取到方块实体后
 * 转调 {@code ((TileEntityOres) tTileEntity).getDrops(getDroppedBlock(), aFortune)}（{@code BlockOresAbstract.java:312}），
 * 所有分支（石头变体、地狱岩/末地石双倍、时运、丝触、粗矿与粉碎矿）都在这个方法体里。改这里等于改所有入口，
 * 而不用逐个去追 {@code Block#getDrops} 的调用方。
 *
 * <h2>贫瘠矿是怎么变成普通矿的</h2>
 * 只改一个字段：{@code mMetaData >= 16000} 时把它折成 {@code mMetaData % 16000}。
 * GT 自己的分支看到的就是一个普通矿，于是石头变体、双倍、时运、丝触全部照它的原样跑——
 * 本类<b>只改 meta 一个字段，不构造任何掉落物</b>，也不碰矿石辞书的统一化，不碰 {@code mNatural}。
 * （16000 % 1000 == 0，所以 {@code meta % 1000} 这个材料索引在折算前后一致，材料不会变。）
 *
 * <h2>两条触发条件与"丝触优先"</h2>
 * a. <b>丝触</b>：GT 的普通矿丝触分支直接产出"对应的矿脉矿石方块"。用户明确接受这个近似行为
 * ——GT 原生对贫瘠矿丝触是掉贫瘠矿方块本身，折成普通矿后掉的是矿脉矿石。
 * b. <b>富集</b>（{@code ToolSetting.STAR_ENRICH}）：走普通矿的粗矿/粉碎分支。
 * 两者同时成立时不需要我们再分叉：折完之后 GT 内部先命中 {@code shouldSilkTouch} 那一支，
 * 丝触是"保留方块"语义、富集是"换成粗矿"语义，前者更具体，这正是"丝触优先"。
 *
 * <p>丝触的判据取 {@code shouldSilkTouch} 的<b>当前有效值</b>而不只是 {@link PeOreHarvestState#forceSilk()}：
 * 单块挖掘那条路上 GT 会在 {@code BlockOres#harvestBlock} 里自己按精准采集置位（{@code BlockOres.java:134-135}），
 * 我们传进去的 {@code forceSilk} 是 false —— 只认 {@code forceSilk()} 会漏掉玩家手持精准采集工具挖贫瘠矿这最常见的一路。
 *
 * <h2>倍率</h2>
 * 4~16 倍，不看 {@code mNatural}、没有开关——用户明确要求"无条件"。
 * 但"无条件"只对<b>红物质钉头锤</b>成立：{@code WorldHelper.getBlockDrops} 是全工程共用的取掉落入口
 * （AOE、矿脉、区段清理都走它），任何工具经过它都会往栈里压自己那件，只判"栈非空"会让暗物质镐、
 * 红物质锤、丰收女神挖 GT 普通矿也翻 4~16 倍。所以两处都过 {@link #pe$isStar} 这一道。
 * 机器/爆炸走 {@code getDrops} 时栈里没有工具，同样不放大。
 * 判据用<b>折算后</b>的 meta：普通矿与"被折过"的贫瘠矿都乘，没折的贫瘠矿不乘。
 */
@Mixin(value = TileEntityOres.class, remap = false)
public class PeGtOreDropMixin
{
	/** 本类所在类的 meta，普通矿 {@code < 16000}、贫瘠矿 {@code >= 16000}；只做 shadow，不改语义。 */
	@Shadow
	public short mMetaData;

	/** GT 的丝触开关：只在 {@code BlockOres#harvestBlock} 与 {@code getSilkTouchDrops} 里置位，在本类的 {@code getDrops} 里被读。 */
	@Shadow
	protected static boolean shouldSilkTouch;

	/** 进 {@code getDrops} 之前的 meta；RETURN 用它复原（它是折算前的值）。 */
	@Unique
	private short pe$origMeta;

	/** GT 实际算掉落时看到的 meta（可能已被折算过）；倍率按它判断"这批掉落是不是普通矿分支产出的"。 */
	@Unique
	private short pe$effectiveMeta;

	/** 进 {@code getDrops} 之前的丝触值；RETURN 用它复原。 */
	@Unique
	private boolean pe$origSilk;

	/**
	 * 倍率用的随机源。不用 {@code worldObj.rand} 是刻意的：本 mixin 是 {@code remap = false}，
	 * 而 {@code worldObj} 是原版 {@code TileEntity} 的字段、运行期叫 srg 名，直接引用有 remap 风险；
	 * 自带一个 {@link Random} 既没有这个风险，也不需要 shadow 一个继承自父类的字段。
	 */
	@Unique
	private static Random pe$rand;

	@Inject(method = "getDrops", at = @At("HEAD"))
	private void pe$beforeDrops(Block aDroppedOre, int aFortune, CallbackInfoReturnable<ArrayList<ItemStack>> cir)
	{
		pe$origMeta = mMetaData;
		pe$origSilk = shouldSilkTouch;

		// 1) 强制丝触：把"本次要丝触"这件事交给 GT —— 它只在 getDrops 内部读 shouldSilkTouch。
		if (PeOreHarvestState.forceSilk())
		{
			shouldSilkTouch = true;
		}

		final ItemStack tool = PeOreHarvestState.tool();

		// 2) 贫瘠矿折回普通矿。两条触发条件并列，任一成立就折算：
		//    a. 丝触（shouldSilkTouch 此刻已经包含上面那个 forceSilk()，以及 GT 自己在 harvestBlock 里置的那次）
		//    b. 富集（手里是红物质钉头锤且 STAR_ENRICH 开着）
		//    丝触那条<b>不限工具</b>：折算是 GT 自己的语义，任何丝触工具挖贫瘠矿都该得到矿脉矿石方块；
		//    富集那条才限钉头锤（"贫瘠矿按普通矿处理"是钉头锤的属性）。
		//    两者同时开时实际由 GT 的分支顺序决定为"丝触优先"：折完之后它先命中 shouldSilkTouch 那一支。
		if (mMetaData >= 16000 && (shouldSilkTouch || pe$enrichEnabled(tool)))
		{
			mMetaData = (short) (mMetaData % 16000);
		}

		pe$effectiveMeta = mMetaData;
	}

	@Inject(method = "getDrops", at = @At("RETURN"), cancellable = true)
	private void pe$afterDrops(Block aDroppedOre, int aFortune, CallbackInfoReturnable<ArrayList<ItemStack>> cir)
	{
		// 先无条件复原。@At("RETURN") 在每个 return 之前都会触发，所以 GT 那些早退分支也走得到这里；
		// 无论从哪条分支退出，mMetaData 与 shouldSilkTouch 都必须回到进来时的样子。
		// 不复原的后果不是"多算一次倍率"，而是折算过的 meta 留在方块实体上——它会被写进 NBT、被 PacketOres
		// 发给客户端，贫瘠矿会从世界上"变成"普通矿。
		mMetaData = pe$origMeta;
		shouldSilkTouch = pe$origSilk;

		final ArrayList<ItemStack> drops = cir.getReturnValue();
		if (!pe$isStar(PeOreHarvestState.tool()) || pe$effectiveMeta <= 0 || pe$effectiveMeta >= 16000 || drops == null)
		{
			// 手里不是红物质钉头锤 → 机器/爆炸/自然掉落/别的工具（暗物质镐的 AOE、红物质锤的矿脉挖掘、
			// 丰收女神……它们同样经过 getBlockDrops 并 push 自己的栈），一律不放大。
			// pe$effectiveMeta 落在贫瘠矿区间 → 这一批没被折算过（既非富集也非丝触），按 GT 原样给。
			return;
		}

		for (int i = 0; i < drops.size(); i++)
		{
			final ItemStack stack = drops.get(i);
			if (stack != null)
			{
				stack.stackSize *= (4 + pe$random().nextInt(13));
			}
		}
	}

	/** 只有红物质钉头锤才吃这套：{@code getBlockDrops} 是全工程共用的入口，别的工具也会 push 自己的栈。 */
	@Unique
	private static boolean pe$isStar(ItemStack tool)
	{
		return tool != null && tool.getItem() != null && tool.getItem() == ObjHandler.rmStar;
	}

	/** 钉头锤 + 富集开关，二者同时成立才算开启。比 {@code appliesTo} 直接，也顺手堵掉"别的工具碰巧带同名 NBT 键"。 */
	@Unique
	private static boolean pe$enrichEnabled(ItemStack tool)
	{
		return pe$isStar(tool) && ToolSetting.STAR_ENRICH.isEnabled(tool);
	}

	/** 懒加载的随机源：静态字段带初始化器会落到 mixin 的 {@code <clinit>}，这里避开那条路。 */
	@Unique
	private static Random pe$random()
	{
		if (pe$rand == null)
		{
			pe$rand = new Random();
		}

		return pe$rand;
	}
}
