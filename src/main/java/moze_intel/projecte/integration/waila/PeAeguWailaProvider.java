package moze_intel.projecte.integration.waila;

import java.util.List;

import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;
import mcp.mobius.waila.api.IWailaDataProvider;
import mcp.mobius.waila.api.IWailaRegistrar;
import moze_intel.projecte.gameObjs.blocks.AEGU;
import moze_intel.projecte.gameObjs.blocks.UEGA;
import moze_intel.projecte.gameObjs.tiles.AEGUTile;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

/**
 * AEGU / UEGA 的 WAILA（含 HWYLA）悬停信息：缓冲余额、本 tick 产量、绑定数。
 *
 * <p><b>软依赖</b>：本类是整个工程里唯一 import {@code mcp.mobius.waila.*} 的地方，而且它只由 Waila
 * 自己按 IMC 字符串加载（见 {@code PECore#preInit}）。Waila 缺席时没有任何常驻类会碰它，
 * 所以 {@code NoClassDefFoundError} 不可能从这里冒出来，本模组照常启动。
 * 因此：<b>不要在 PECore 或任何其它常驻类里 import 本类</b>，也不要把本类写进 mixin 注册表。
 *
 * <p>数据走 Waila 的 NBT 通道而不是直接读 {@code accessor.getTileEntity()}：客户端那边的 TileEntity
 * 是 Waila 造的、只带默认值，读到的永远是 0。服务端在 {@link #getNBTData} 里写进 tag，
 * 客户端在 {@link #getWailaBody} 里读回来。键名统一加 {@code pe_aegu_} 前缀，避免与别的 provider 撞键。
 */
public class PeAeguWailaProvider implements IWailaDataProvider
{
	/** NBT 键前缀。四个值都靠它区分，缺键一律视为「不是我们写的」。 */
	private static final String NBT_PREFIX = "pe_aegu_";

	@Override
	public ItemStack getWailaStack(IWailaDataAccessor accessor, IWailaConfigHandler config)
	{
		// null = 交回 Waila 的默认行为（显示方块自身的物品图标），我们不替换图标。
		return null;
	}

	@Override
	public List<String> getWailaHead(ItemStack stack, List<String> currenttip, IWailaDataAccessor accessor, IWailaConfigHandler config)
	{
		return currenttip;
	}

	@Override
	public List<String> getWailaTail(ItemStack stack, List<String> currenttip, IWailaDataAccessor accessor, IWailaConfigHandler config)
	{
		return currenttip;
	}

	@Override
	public List<String> getWailaBody(ItemStack stack, List<String> currenttip, IWailaDataAccessor accessor, IWailaConfigHandler config)
	{
		NBTTagCompound tag = accessor.getNBTData();
		// 缺键就整段不显示，不抛异常：老存档、别人注册到同一个方块上的 provider、
		// 以及 NBT 通道还没跑过的那一帧，都会走到这里。每行再各自判一次键，
		// 保证「只有一半数据」时也不会打出 "1234 / 0" 这种假数字。
		if (tag == null) return currenttip;

		if (tag.hasKey(NBT_PREFIX + "buffer") && tag.hasKey(NBT_PREFIX + "cap"))
		{
			currenttip.add(String.format(StatCollector.translateToLocal("pe.aegu.waila.buffer"),
				tag.getLong(NBT_PREFIX + "buffer"), tag.getLong(NBT_PREFIX + "cap")));
		}
		if (tag.hasKey(NBT_PREFIX + "produced"))
		{
			currenttip.add(String.format(StatCollector.translateToLocal("pe.aegu.waila.produced"),
				tag.getLong(NBT_PREFIX + "produced")));
		}
		if (tag.hasKey(NBT_PREFIX + "bindings") && tag.hasKey(NBT_PREFIX + "maxbindings"))
		{
			currenttip.add(String.format(StatCollector.translateToLocal("pe.aegu.waila.bindings"),
				tag.getInteger(NBT_PREFIX + "bindings"), tag.getInteger(NBT_PREFIX + "maxbindings")));
		}
		return currenttip;
	}

	@Override
	public NBTTagCompound getNBTData(EntityPlayerMP player, TileEntity te, NBTTagCompound tag, World world, int x, int y, int z)
	{
		// 服务端侧：只有 AEGU/UEGA 的 tile 才写。tag 由 Waila 传进来，必须原样返回同一个实例。
		if (te instanceof AEGUTile)
		{
			AEGUTile tile = (AEGUTile) te;
			tag.setLong(NBT_PREFIX + "buffer", tile.emcBufferForDisplay());
			tag.setLong(NBT_PREFIX + "cap", tile.emcBufferCapForDisplay());
			tag.setLong(NBT_PREFIX + "produced", tile.productionPerTickForDisplay());
			tag.setInteger(NBT_PREFIX + "bindings", tile.boundCountForDisplay());
			tag.setInteger(NBT_PREFIX + "maxbindings", tile.maxBindingsForDisplay());
		}
		return tag;
	}

	/**
	 * IMC 入口：{@code PECore} 把本方法的名字写成字符串发给 Waila，由 Waila 反射调用。
	 * 签名必须原样是 {@code static void register(IWailaRegistrar)}——改名字或改参数都会静默失效
	 * （Waila 找不到方法只会打一行日志），所以这里不动。
	 */
	public static void register(IWailaRegistrar registrar)
	{
		PeAeguWailaProvider provider = new PeAeguWailaProvider();
		// body 负责显示，NBT 负责把服务端的数值送到客户端；两个都注册，缺一个就什么都看不到。
		for (Class<?> blockClass : new Class<?>[] { AEGU.class, UEGA.class })
		{
			registrar.registerBodyProvider(provider, blockClass);
			registrar.registerNBTProvider(provider, blockClass);
		}
	}
}
