package moze_intel.projecte.gameObjs.blocks;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.gameObjs.tiles.UEGATile;
import net.minecraft.block.Block;
import net.minecraft.block.BlockContainer;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;

/**
 * UEGA（终极能量阵列）方块。与 {@link AEGU} 完全同形，只有三处不同：
 * 贴图根路径 projecte:uega/*、方块名 pe_uega、以及下方必须放 MK3（AEGU 只吃 MK1/MK2）。
 *
 * 三态 meta 与 AEGU 一致：0 = 没有合格收集器（error 贴图）/ 1 = 待机（idle）/ 2 = 运行中（active）。
 */
public class UEGA extends BlockContainer
{
	@SideOnly(Side.CLIENT)
	private IIcon iconError;
	@SideOnly(Side.CLIENT)
	private IIcon iconIdle;
	@SideOnly(Side.CLIENT)
	private IIcon iconActive;

	public UEGA()
	{
		super(Material.iron);
		this.setBlockName("pe_uega");
		this.setCreativeTab(ObjHandler.tab);
		this.setHardness(3.0F);
		this.setResistance(10.0F);
		this.setLightOpacity(0); // 保证不阻挡收集器吸收阳光
	}

	@Override
	public TileEntity createNewTileEntity(World world, int meta)
	{
		return new UEGATile();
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
		this.iconError = register.registerIcon("projecte:uega/error");
		this.blockIcon = this.iconIdle = register.registerIcon("projecte:uega/idle");
		this.iconActive = register.registerIcon("projecte:uega/active");
	}

	@Override
	@SideOnly(Side.CLIENT)
	public IIcon getIcon(int side, int meta)
	{
		if (meta == 1) return iconIdle;
		if (meta == 2) return iconActive;
		return iconError; // meta 为 0 或其他异常值时返回报错贴图
	}

	@Override
	public boolean onBlockActivated(World world, int x, int y, int z, EntityPlayer player, int side, float hitX, float hitY, float hitZ)
	{
		if (world.isRemote) return true;

		ItemStack stack = player.getHeldItem();

		// 空手 = 只读查询缓冲，格式化逻辑与 AEGU 共用 AEGU.sendEmcInfo（型号差异由 tile.messagePrefix()
		// 报成 "pe.uega"）。与贤者之石分支严格互斥：这里 return 之后，石头那支只在 stack != null 时才可达。
		if (stack == null)
		{
			TileEntity tile = world.getTileEntity(x, y, z);
			if (tile instanceof UEGATile uega)
			{
				AEGU.sendEmcInfo(player, uega);
			}
			return true;
		}

		if (stack.getItem() == ObjHandler.philosStone)
		{
			TileEntity tile = world.getTileEntity(x, y, z);
			if (tile instanceof UEGATile uega)
			{
				if (!uega.hasCollectorBelow()) {
					player.addChatMessage(new ChatComponentTranslation(
						uega.hasWrongCollectorBelow() ? "pe.uega.wrongcollector" : "pe.uega.nocollector"));
					return true;
				}

				// 贤者之石刚合成出来时没有 NBT；不先补一个，下面第一行 setInteger 就是服务端 NPE。
				if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());

				// 键名必须是 aegu_bind_*：选中之后「右击目标完成绑定」那一步在
				// PlayerEvents.java:177 读的就是这四个键，本轮不可改该文件，所以 UEGA 复用同一组键。
				// 名字带 aegu 只是历史包袱，语义是「石头上记着的那台机器的坐标」，与方块型号无关。
				stack.stackTagCompound.setInteger("aegu_bind_x", x);
				stack.stackTagCompound.setInteger("aegu_bind_y", y);
				stack.stackTagCompound.setInteger("aegu_bind_z", z);
				stack.stackTagCompound.setInteger("aegu_bind_dim", world.provider.dimensionId);

				player.addChatMessage(new ChatComponentTranslation("pe.uega.selected"));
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
			if (tile instanceof UEGATile)
			{
				((UEGATile) tile).validateEnvironment(); // 邻居方块改变时立刻校验，刷新贴图
			}
		}
	}

	@Override
	public void onBlockPlacedBy(World world, int x, int y, int z, EntityLivingBase entityLiving, ItemStack stack)
	{
		if (!world.isRemote)
		{
			TileEntity tile = world.getTileEntity(x, y, z);
			if (tile instanceof UEGATile)
			{
				((UEGATile) tile).validateEnvironment(); // 放置时立刻校验一次以显示正确的贴图
			}
		}
	}
}
