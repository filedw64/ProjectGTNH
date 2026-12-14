package moze_intel.projecte.gameObjs.items;

import cpw.mods.fml.common.network.NetworkRegistry.TargetPoint;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.Direction;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import moze_intel.projecte.PECore;
import moze_intel.projecte.api.item.IExtraFunction;
import moze_intel.projecte.api.item.IProjectileShooter;
import moze_intel.projecte.gameObjs.entity.EntityMobRandomizer;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.ParticlePKT;
import moze_intel.projecte.utils.AchievementHandler;
import moze_intel.projecte.utils.ClientKeyHelper;
import moze_intel.projecte.utils.Constants;
import moze_intel.projecte.utils.Coordinates;
import moze_intel.projecte.utils.MetaBlock;
import moze_intel.projecte.utils.PEKeybind;
import moze_intel.projecte.utils.PlayerHelper;
import moze_intel.projecte.utils.WorldTransmutations;

import java.util.List;

public class PhilosophersStone extends ItemMode implements IProjectileShooter, IExtraFunction
{
	public PhilosophersStone()
	{
		super("philosophers_stone", (byte)4, new String[] {
			StatCollector.translateToLocal("pe.philstone.mode1"),
			StatCollector.translateToLocal("pe.philstone.mode2"),
			StatCollector.translateToLocal("pe.philstone.mode3")});
		this.setContainerItem(this);
		this.setNoRepair();
	}

	@Override
	public boolean doesContainerItemLeaveCraftingGrid(ItemStack stack)
	{
		return false;
	}

	@Override
    public boolean onItemUseFirst(ItemStack stack, EntityPlayer player, World world, int x, int y, int z,
            int side, float hitX, float hitY, float hitZ) {
        // ==== W4 BEGIN (wireless send) ====
        // The hatch binding is asked first and the AE2 remote access second: the two features keep their selection in
        // different places (this one on the block's NBT, that one in the stone's "peRemoteAccess"), so each has to be
        // offered the click before the other can misread it. WirelessSendBinder answers false on the client and for
        // every click it does not consume - the timing rule of RemoteBinding.java:21-31 - which is what leaves the AE2
        // branch and the stone's own transmutation untouched below. While the stone is between its two clicks the binder
        // consumes every click, and that is exactly what turns the transmutation off for the flow.
        if (moze_intel.projecte.integration.gt.WirelessSendBinder.use(stack, player, world, x, y, z)) return true;
        // ==== W4 END ====
        return moze_intel.projecte.integration.ae2.AEIntegration.bind(stack, player, world, x, y, z, side);
    }

	// ==== T10 BEGIN (clear pending bindings) ====
	/**
	 * Sneak + right-click on <b>air</b> drops every unfinished binding selection the stone carries.
	 *
	 * <p><b>Two different clicks arrive here, and the line-of-sight test below is what tells them apart.</b> A real air
	 * click is obvious; the second kind is the client's <em>supplementary</em> packet. When
	 * {@code PlayerControllerMP.onPlayerRightClick} answers {@code false} - which it does for every sneak-click on a
	 * block, i.e. exactly the gesture that selects a wireless hatch or an AE2 connector -
	 * {@code Minecraft.func_147121_ag} keeps the "treat this as an air click" flag it starts with
	 * ({@code Minecraft.java:1501}, cleared only on a {@code true} answer at {@code :1528-1533}) and then sends an
	 * air-use packet ({@code :1552-1557}). The server runs that packet through {@code ItemInWorldManager.tryUseItem}
	 * into this method, so a click on a block does reach it after all.</p>
	 *
	 * <p>The three selections live in three different places and each is cleared by whoever writes it: the AEGU/UEGA one
	 * is four flat ints with no owning class ({@code gameObjs/blocks/AEGU.java:124-127},
	 * {@code UEGA.java:111-114}), the wireless-send one is {@code WirelessSendBinder.clearPending} and the AE2 one is
	 * {@code RemoteBinding.clearPending}. No compound tag is nulled and no other key is touched.</p>
	 */
	@Override
	public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player)
	{
		if (stack == null || world == null || player == null)
		{
			return stack;
		}
		// Both sides call this (server: NetHandlerPlayServer.processPlayerBlockPlacement:566-577; client:
		// PlayerControllerMP.sendUseItem), and the NBT belongs to the server's copy of the stack - clearing it on the
		// client would report a selection that is still there on the server.
		if (world.isRemote)
		{
			return stack;
		}
		// A plain right-click on air had no behaviour here and gains none: every existing use of this stone is a click
		// on a block or a keybind.
		if (!player.isSneaking())
		{
			return stack;
		}
		// A click on a block reaches this method as well, and the caller is not at fault: when
		// PlayerControllerMP.onPlayerRightClick answers false - which it does for every sneak-click on a block, i.e. the
		// very gesture that selects a wireless hatch or an AE2 connector - Minecraft.func_147121_ag keeps its "treat this
		// as an air click" flag (Minecraft.java:1501 starts it true, :1528-1533 clears it only on a true answer) and
		// sends a second, air-use packet (:1552-1557), which the server runs through ItemInWorldManager.tryUseItem into
		// this method. Without a test here the stone clears the selection it was just asked to make. The line of sight is
		// that test, and it is the semantically right one rather than a tick-based debounce: the gesture is "right-click
		// air", so what has to be known is whether the player is aiming at a block.
		// Entity.rayTrace does not exist in this mapping (javap on Entity lists no method returning
		// MovingObjectPosition), so this is Item#getMovingObjectPositionFromPlayer, the project's own idiom
		// (VolcaniteAmulet.java:78, DiviningRodLow.java:57): eye position + look vector, 5.0 reach, World#rayTraceBlocks.
		MovingObjectPosition aim = this.getMovingObjectPositionFromPlayer(world, player, false);
		if (aim != null && aim.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK)
		{
			return stack; // aiming at a block: this is the supplementary packet, never clear
		}

		boolean cleared = clearAeguSelection(stack);
		cleared |= moze_intel.projecte.integration.gt.WirelessSendBinder.clearPending(stack);
		cleared |= moze_intel.projecte.integration.ae2.RemoteBinding.clearPending(stack);
		player.addChatMessage(new ChatComponentTranslation(cleared ? "pe.philos.clear.done" : "pe.philos.clear.none"));
		return stack;
	}

	/** The AEGU/UEGA selection: four flat ints on this stack, read back by {@code PlayerEvents} when a target is clicked. */
	private static boolean clearAeguSelection(ItemStack stack)
	{
		if (!stack.hasTagCompound() || !stack.getTagCompound().hasKey("aegu_bind_x"))
		{
			return false;
		}
		stack.getTagCompound().removeTag("aegu_bind_x");
		stack.getTagCompound().removeTag("aegu_bind_y");
		stack.getTagCompound().removeTag("aegu_bind_z");
		stack.getTagCompound().removeTag("aegu_bind_dim");
		return true;
	}
	// ==== T10 END ====

	@Override
	public boolean onItemUse(ItemStack stack, EntityPlayer player, World world, int blockX, int blockY, int blockZ, int sideHit, float px, float py, float pz)
	{
		if (world.isRemote)
		{
			return false;
		}

		MetaBlock mBlock = new MetaBlock(world, blockX, blockY, blockZ);

		MetaBlock result = WorldTransmutations.getWorldTransmutation(world, blockX, blockY, blockZ, player.isSneaking());

		if (result != null)
		{
			Coordinates pos = new Coordinates(blockX, blockY,blockZ);
			int mode = this.getMode(stack);
			int charge = this.getCharge(stack);
			ForgeDirection direction = ForgeDirection.getOrientation(sideHit);

			if (mode == 0)
			{
				doWorldTransmutation(world, mBlock, result, pos, 0, 0, charge, player);
			}
			else if (mode == 1)
			{
				getAxisOrientedPanel(direction, charge, mBlock, result, pos, world, player);
			}
			else
			{
				getAxisOrientedLine(direction, charge, mBlock, result, pos, world, player);
			}

			world.playSoundAtEntity(player, "projecte:item.petransmute", 1.0F, 1.0F);

			PlayerHelper.swingItem(player);
		}

		return true;
	}

	private void getAxisOrientedPanel(ForgeDirection direction, int charge, MetaBlock pointed, MetaBlock result, Coordinates coords, World world, EntityPlayer player)
	{
		int side;

		if (direction.offsetY != 0)
		{
			side = 0;
		}
		else if (direction.offsetX != 0)
		{
			side = 1;
		}
		else
		{
			side = 2;
		}

		doWorldTransmutation(world, pointed, result, coords, 1, side, charge, player);
	}

	private void getAxisOrientedLine(ForgeDirection direction, int charge, MetaBlock pointed, MetaBlock result, Coordinates coords, World world, EntityPlayer player)
	{
		int side;

		if (direction.offsetX != 0)
		{
			side = 0;
		}
		else if (direction.offsetZ != 0)
		{
			side = 1;
		}
		else
		{
			String dir = Direction.directions[MathHelper.floor_double((double)((player.rotationYaw * 4F) / 360F) + 0.5D) & 3];

			if (dir.equals("NORTH") || dir.equals("SOUTH"))
			{
				side = 0;
			}
			else
			{
				side = 1;
			}
		}

		doWorldTransmutation(world, pointed, result, coords, 2, side, charge, player);
	}

	/**
	 * type 0 = cube, type 1 = panel, type 2 = line
	 */
	private void doWorldTransmutation(World world, MetaBlock pointed, MetaBlock result, Coordinates coords, int type, int side, int charge, EntityPlayer player)
	{
		// 优化：引入数组作为引用传递的计数器，限制单次操作的粒子发包上限
		int[] particleCount = new int[] {0};

		if (type == 0)
		{
			for (int i = coords.x - charge; i <= coords.x + charge; i++)
				for (int j = coords.y - charge; j <= coords.y + charge; j++)
					for (int k = coords.z - charge; k <= coords.z + charge; k++)
					{
						changeBlock(world, pointed, result, i, j, k, player, particleCount);
					}
		}
		else if (type == 1)
		{
			if (side == 0)
			{
				for (int i = coords.x - charge; i <= coords.x + charge; i++)
					for (int j = coords.z - charge; j <= coords.z + charge; j++)
					{
						changeBlock(world, pointed, result, i, coords.y, j, player, particleCount);
					}
			}
			else if (side == 1)
			{
				for (int i = coords.y - charge; i <= coords.y + charge; i++)
					for (int j = coords.z - charge; j <= coords.z + charge; j++)
					{
						changeBlock(world, pointed, result, coords.x, i, j, player, particleCount);
					}
			}
			else
			{
				for (int i = coords.x - charge; i <= coords.x + charge; i++)
					for (int j = coords.y - charge; j <= coords.y + charge; j++)
					{
						changeBlock(world, pointed, result, i, j, coords.z, player, particleCount);
					}
			}
		}
		else
		{
			if (side == 0)
			{
				for (int i = coords.z - charge; i <= coords.z + charge; i++)
				{
					changeBlock(world, pointed, result, coords.x, coords.y, i, player, particleCount);
				}
			}
			else
			{
				for (int i = coords.x - charge; i <= coords.x + charge; i++)
				{
					changeBlock(world, pointed, result, i, coords.y, coords.z, player, particleCount);
				}
			}
		}
	}

	private void changeBlock(World world, MetaBlock pointed, MetaBlock result, int x, int y, int z, EntityPlayer player, int[] particleCount)
	{
		MetaBlock block = new MetaBlock(world, x, y, z);

		if (block.equals(pointed))
		{
			PlayerHelper.checkedReplaceBlock(((EntityPlayerMP) player), x, y, z, result.getBlock(), result.getMeta());

			// 优化：发包风暴拦截。只允许前10次随机触发发送粒子包
			if (particleCount[0] < 10 && world.rand.nextInt(8) == 0)
			{
				PacketHandler.sendToAllAround(new ParticlePKT("largesmoke", x, y + 1, z), new TargetPoint(world.provider.dimensionId, x, y + 1, z, 32));
				particleCount[0]++;
			}
		}
	}

	@Override
	public void onCreated(ItemStack stack, World world, EntityPlayer player)
	{
		super.onCreated(stack, world, player);

		if (!world.isRemote)
		{
			player.addStat(AchievementHandler.PHIL_STONE, 1);
		}
	}

	@Override
	public boolean shootProjectile(EntityPlayer player, ItemStack stack)
	{
		World world = player.worldObj;
		world.playSoundAtEntity(player, "projecte:item.petransmute", 1.0F, 1.0F);
		world.spawnEntityInWorld(new EntityMobRandomizer(world, player));
		return true;
	}

	@Override
	public void doExtraFunction(ItemStack stack, EntityPlayer player)
	{
		if (!player.worldObj.isRemote)
		{
			player.openGui(PECore.instance, Constants.PHILOS_STONE_GUI, player.worldObj, (int) player.posX, (int) player.posY, (int) player.posZ);
		}
	}

	@Override
	@SideOnly(Side.CLIENT)
	public void addInformation(ItemStack stack, EntityPlayer player, List<String> list, boolean par4)
	{
		list.add(String.format(StatCollector.translateToLocal("pe.philstone.tooltip1"), ClientKeyHelper.getKeyName(PEKeybind.EXTRA_FUNCTION)));
	}

	@Override
	@SideOnly(Side.CLIENT)
	public void registerIcons(IIconRegister register)
	{
		this.itemIcon = register.registerIcon(this.getTexture("philosophers_stone"));
	}
}
