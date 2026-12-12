package moze_intel.projecte.mixins.ae2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import gregtech.common.blocks.BlockOres;
import moze_intel.projecte.integration.gt.PeOreHarvestState;

/**
 * <b>单块挖掘也要让 GT 的掉落代码知道"是谁在挖"。</b>
 *
 * <h2>为什么单独立一条</h2>
 * {@link PeGtOreDropMixin} 只在 {@code PeOreHarvestState} 里已经有工具时才会乘倍率。玩家的普攻挖矿走的是
 * {@code Block#harvestBlock} 这条路：它不经过本工程的 {@code WorldHelper.getBlockDrops}，栈里没人 push，
 * 于是 {@code tool()} 为 null、倍率不生效——挖普通矿和以前一模一样。这里在 GT 自己的
 * {@code BlockOres#harvestBlock} 上补一次 push/pop，把这把工具带进 {@code getDrops}。
 *
 * <h2>目标为什么是 {@code BlockOres} 而不是 {@code BlockOresAbstract}</h2>
 * {@code harvestBlock(World, EntityPlayer, int, int, int, int)} 是 {@code BlockOres} 自己覆写的
 * （{@code BlockOres.java:133}），父类 {@code BlockOresAbstract} 里没有这个方法——注到父类上不会命中。
 *
 * <h2>forceSilk 传 false 是刻意的</h2>
 * 单块挖掘时不用我们代劳：{@code BlockOres#harvestBlock} 自己会因为精准采集置位
 * {@code TileEntityOres.shouldSilkTouch}（{@code BlockOres.java:134-135}），并负责恢复。
 * 我们再传 true 反而会把"没开精准采集"的那一次也变成丝触。
 *
 * <p>两条注入都带 {@code require = 1}：目标方法一旦改名或换签名（GT 升级），启动期当场报错，
 * 而不是安静地退化成"倍率对单块挖掘不生效"。
 *
 * <h2>为什么这里<b>不能</b>写 {@code remap = false}</h2>
 * {@code harvestBlock} 是<b>原版</b> {@code Block} 的方法，模组 jar 会被 reobf 成 SRG 名
 * {@code func_149636_a}（生产 jar 实测：{@code javap gregtech.common.blocks.BlockOres} 里只有
 * {@code public void func_149636_a(World, EntityPlayer, int, int, int, int)}，<b>没有</b> {@code harvestBlock}）。
 * 加了 {@code remap = false} 就等于按字面量去找 {@code harvestBlock}，生产环境必然找不到 ⇒ {@code require = 1}
 * 当场抛 {@code InvalidInjectionException} ⇒ {@code BlockOres} 变换失败 ⇒ {@code NoClassDefFoundError}
 * ⇒ GT 的 preInit 崩 ⇒ <b>游戏起不来</b>（2026-12-01 实机崩过一次，见 #ITEM2-20）。
 * 去掉之后由 refmap 把 {@code harvestBlock} 映射成 SRG 名：生产对、开发（MCP 名）也对。
 *
 * <p>对照：同目录的 {@link PeGtOreDropMixin} 打的是 GT 自己的 {@code TileEntityOres#getDrops(Block,int)}，
 * 那不是原版方法、不做 reobf，所以它保留 {@code remap = false} 是对的。**判据是"目标方法是否覆写了原版方法"**。
 */
@Mixin(BlockOres.class)
public class PeGtOreHarvestMixin
{
	/** {@link PeOreHarvestState#push} 的返回值，RETURN 时原样交回去。 */
	@Unique
	private ItemStack pe$previous;

	@Inject(method = "harvestBlock", at = @At("HEAD"), require = 1)
	private void pe$pushTool(World worldIn, EntityPlayer player, int x, int y, int z, int meta, CallbackInfo ci)
	{
		pe$previous = PeOreHarvestState.push(player == null ? null : player.getHeldItem(), false);
	}

	@Inject(method = "harvestBlock", at = @At("RETURN"), require = 1)
	private void pe$popTool(World worldIn, EntityPlayer player, int x, int y, int z, int meta, CallbackInfo ci)
	{
		PeOreHarvestState.pop(pe$previous);
		pe$previous = null;
	}
}
