package moze_intel.projecte.gameObjs.blocks;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.gameObjs.tiles.AEGUTile;
import net.minecraft.block.Block;
import net.minecraft.block.BlockContainer;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;

public class AEGU extends BlockContainer
{
	@SideOnly(Side.CLIENT)
	private IIcon iconError;
	@SideOnly(Side.CLIENT)
	private IIcon iconIdle;
	@SideOnly(Side.CLIENT)
	private IIcon iconActive;

	public AEGU()
	{
		super(Material.iron);
		this.setBlockName("pe_aegu");
		this.setCreativeTab(ObjHandler.tab);
		this.setHardness(3.0F);
		this.setResistance(10.0F);
		this.setLightOpacity(0); // 保证不阻挡收集器吸收阳光
	}

	@Override
	public TileEntity createNewTileEntity(World world, int meta)
	{
		return new AEGUTile();
	}

	@Override
	public boolean isOpaqueCube()
	{
		return false;
	}

	@Override
	@SideOnly(Side.CLIENT)
	public void registerBlockIcons(IIconRegister register)
	{
		this.iconError = register.registerIcon("projecte:aegu/error");
		this.blockIcon = this.iconIdle = register.registerIcon("projecte:aegu/idle");
		this.iconActive = register.registerIcon("projecte:aegu/active");
	}

	@Override
	@SideOnly(Side.CLIENT)
	public IIcon getIcon(int side, int meta)
	{
		// 根据元数据返回不同的贴图，6个面一致
		if (meta == 1) return iconIdle;
		if (meta == 2) return iconActive;
		return iconError; // meta 为 0 或其他异常值时返回报错贴图（希望不会出Bug……）
	}

	/**
	 * 空手右键的三行信息输出，AEGU 与 UEGA 共用这一份：型号差异全部走 {@link AEGUTile#messagePrefix()}，
	 * 所以不存在两遍复制的格式化逻辑。三行分别对应 lang 的 {@code .info.buffer} / {@code .info.produced} /
	 * {@code .info.bindings}。
	 * 包内静态即可：UEGA 与本类同包，没有第五个调用方，所以不开成 public。
	 */
	static void sendEmcInfo(EntityPlayer player, AEGUTile tile)
	{
		String prefix = tile.messagePrefix() + ".info.";
		player.addChatMessage(new ChatComponentTranslation(prefix + "buffer",
			tile.emcBufferForDisplay(), tile.emcBufferCapForDisplay()));
		player.addChatMessage(new ChatComponentTranslation(prefix + "produced",
			tile.productionPerTickForDisplay()));
		player.addChatMessage(new ChatComponentTranslation(prefix + "bindings",
			tile.boundCountForDisplay(), tile.maxBindingsForDisplay()));
	}

	@Override
	public boolean onBlockActivated(World world, int x, int y, int z, EntityPlayer player, int side, float hitX, float hitY, float hitZ)
	{
		if (world.isRemote) return true;

		ItemStack stack = player.getHeldItem();

		// 空手 = 只读查询缓冲。这一支在贤者之石分支之前并且直接 return，所以两者严格互斥：
		// 手持贤者之石时 stack 不为 null，走不到这里；空手时也永远到不了下面的绑定逻辑，
		// 不存在「既打印信息又改选中坐标」。手里拿着别的物品则原样落到 return false，
		// 与改动前一致（不吞掉别人的右键）。
		if (stack == null)
		{
			TileEntity tile = world.getTileEntity(x, y, z);
			if (tile instanceof AEGUTile aegu)
			{
				sendEmcInfo(player, aegu);
			}
			return true;
		}

		if (stack.getItem() == ObjHandler.philosStone)
		{
			TileEntity tile = world.getTileEntity(x, y, z);
			if (tile instanceof AEGUTile aegu)
			{
				if (!aegu.hasCollectorBelow()) {
					// 「没放」与「放错档」分开报：AEGU 只吃 MK1/MK2，下面放 MK3 时贴图同样是 error 态、
					// 同样不产出，但玩家必须知道是放错了款，而不是压根没放（否则会一直重放同一台 MK3）。
					player.addChatMessage(new ChatComponentTranslation(
						aegu.hasWrongCollectorBelow() ? "pe.aegu.wrongcollector" : "pe.aegu.nocollector"));
					return true;
				}

				// 贤者之石刚合成出来时没有 NBT；不先补一个，下面第一行 setInteger 就是服务端 NPE，
				// AEGU 的「选中」这一步直接崩，绑定流程走不下去。同款写法见 TimeWatch.java:167。
				if (!stack.hasTagCompound()) stack.setTagCompound(new net.minecraft.nbt.NBTTagCompound());

				stack.stackTagCompound.setInteger("aegu_bind_x", x);
				stack.stackTagCompound.setInteger("aegu_bind_y", y);
				stack.stackTagCompound.setInteger("aegu_bind_z", z);
				stack.stackTagCompound.setInteger("aegu_bind_dim", world.provider.dimensionId);

				player.addChatMessage(new ChatComponentTranslation("pe.aegu.selected"));
			}
			return true;
		}
		return false;
	}

	// 瞬间响应环境变化（不用等Tick）
	@Override
	public void onNeighborBlockChange(World world, int x, int y, int z, Block neighbor)
	{
		if (!world.isRemote)
		{
			TileEntity tile = world.getTileEntity(x, y, z);
			if (tile instanceof AEGUTile)
			{
				((AEGUTile) tile).validateEnvironment(); // 邻居方块改变时立刻校验，刷新贴图
			}
		}
	}

	@Override
	public void onBlockPlacedBy(World world, int x, int y, int z, EntityLivingBase entityLiving, ItemStack stack)
	{
		if (!world.isRemote)
		{
			TileEntity tile = world.getTileEntity(x, y, z);
			if (tile instanceof AEGUTile)
			{
				((AEGUTile) tile).validateEnvironment(); // 放置时立刻校验一次以显示正确的贴图
			}
		}
	}
}
