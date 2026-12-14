package moze_intel.projecte.events;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import moze_intel.projecte.PECore;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.gameObjs.container.AlchBagContainer;
import moze_intel.projecte.gameObjs.entity.EntityPEArrow;
import moze_intel.projecte.gameObjs.items.AlchemicalBag;
import moze_intel.projecte.gameObjs.tiles.AEGUTile;
import moze_intel.projecte.gameObjs.tiles.CondenserTile;
import moze_intel.projecte.gameObjs.tiles.UEGATile;
import moze_intel.projecte.handlers.PlayerChecks;
import moze_intel.projecte.playerData.AlchBagProps;
import moze_intel.projecte.playerData.AlchemicalBags;
import moze_intel.projecte.playerData.Transmutation;
import moze_intel.projecte.playerData.TransmutationOffline;
import moze_intel.projecte.playerData.TransmutationProps;
import moze_intel.projecte.utils.ChatHelper;
import moze_intel.projecte.utils.ItemHelper;
import moze_intel.projecte.utils.PELogger;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.EntityEvent;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import java.util.ArrayList;

public class PlayerEvents {
	// Handles playerData props from being wiped on death
	@SubscribeEvent
	public void onPlayerClone(PlayerEvent.Clone evt) {
		if (!evt.wasDeath) return; // Vanilla handles it for us.

		NBTTagCompound bag = new NBTTagCompound();
		NBTTagCompound transmute = new NBTTagCompound();

		AlchBagProps.getDataFor(evt.original).saveNBTData(bag); // Cache old
		TransmutationProps.getDataFor(evt.original).saveNBTData(transmute);

		AlchBagProps.getDataFor(evt.entityPlayer).loadNBTData(bag); // Reapply on new
		TransmutationProps.getDataFor(evt.entityPlayer).loadNBTData(transmute);

		PELogger.logDebug("Reapplied bag and knowledge on player respawning");
	}

	@SubscribeEvent
	public void onEntityJoinWorld(EntityJoinWorldEvent event) {
		Entity ent = event.entity;
		if (!ent.worldObj.isRemote && ent instanceof EntityPlayerMP player) {
			Transmutation.sync(player);
			AlchemicalBags.syncFull(player);
		}
	}

	@SubscribeEvent
	public void onConstruct(EntityEvent.EntityConstructing event) {
		Entity ent = event.entity;
		if (ent instanceof EntityPlayer player && !(ent instanceof FakePlayer)) {
			TransmutationOffline.clear(ent.getUniqueID());
			PELogger.logDebug("Clearing offline data cache in preparation to load online data");

			TransmutationProps.register(player);
			AlchBagProps.register(player);
		}
	}

	@SubscribeEvent
	public void onPlayerJoin(cpw.mods.fml.common.gameevent.PlayerEvent.PlayerLoggedInEvent evt) {
		EntityPlayer player = evt.player;
		if (PECore.AUTHOR_UUID.contains(player.getUniqueID().toString())) {
			IChatComponent prior = ChatHelper.modifyColor(new ChatComponentTranslation("pe.server.high_alchemist"), EnumChatFormatting.BLUE);
			IChatComponent playername = ChatHelper.modifyColor(new ChatComponentText(" " + player.getCommandSenderName() + " "), EnumChatFormatting.GOLD);
			IChatComponent latter = ChatHelper.modifyColor(new ChatComponentTranslation("pe.server.has_joined"), EnumChatFormatting.BLUE);
			MinecraftServer.getServer().getConfigurationManager().sendChatMsg(prior.appendSibling(playername).appendSibling(latter)); // Sends to all everywhere, not just same world like before.
		}
		// 工业转化桌的全局样板清单：登录即发全量，客户端 NEI 的「非等价交换」那一页从此刻起就是权威镜像。
		// 缺 GT/AE2 或配置关着时 pe$syncTo 自己什么都不做，所以这一行对既有登录路径没有任何影响。
		if (player instanceof EntityPlayerMP) {
			moze_intel.projecte.integration.gt.PeIndustrialPatternBook.pe$syncTo((EntityPlayerMP) player);
		}
	}

	@SubscribeEvent
	public void onPlayerChangeDimension(cpw.mods.fml.common.gameevent.PlayerEvent.PlayerChangedDimensionEvent event) {
		PlayerChecks.onPlayerChangeDimension((EntityPlayerMP) event.player);
	}

	@SubscribeEvent
	public void onPlayerPickupItem(EntityItemPickupEvent event) {
		EntityPlayer player = event.entityPlayer;
		World world = player.worldObj;

		if (world.isRemote)
			return;

		ItemStack picked = event.item.getEntityItem();

		if (player.openContainer instanceof AlchBagContainer bag) {
			IInventory inv = bag.inventory;

			if (ItemHelper.invContainsItem(inv, new ItemStack(ObjHandler.blackHole, 1, 1))
				|| ItemHelper.invContainsItem(inv, new ItemStack(ObjHandler.voidRing, 1, 1))
				&& ItemHelper.hasSpaceForSingle(inv, picked))
			{
				ItemStack remain = ItemHelper.pushStackInInv(inv, picked);

				if (remain == null) {
					event.item.delayBeforeCanPickup = 10;
					event.item.setDead();
					world.playSoundAtEntity(player, "random.pop", 0.2F, ((world.rand.nextFloat() - world.rand.nextFloat()) * 0.7F + 1.0F) * 2.0F);
				}
				else event.item.setEntityItemStack(remain);

				event.setCanceled(true);
			}
		}
		else {
			ItemStack bag = AlchemicalBag.getFirstBagWithSuctionItem(player, player.inventory.mainInventory);

			if (bag == null)
				return;

			ItemStack[] inv = AlchemicalBags.get(player, (byte) bag.getItemDamage());

			if (ItemHelper.hasSpaceForSingle(inv, picked)) {
				ItemStack remain = ItemHelper.pushStackInInv(inv, picked);

				if (remain == null) {
					event.item.delayBeforeCanPickup = 10;
					event.item.setDead();
					world.playSoundAtEntity(player, "random.pop", 0.2F, ((world.rand.nextFloat() - world.rand.nextFloat()) * 0.7F + 1.0F) * 2.0F);
				}
				else event.item.setEntityItemStack(remain);

				AlchemicalBags.set(player, (byte) bag.getItemDamage(), inv);
				AlchemicalBags.syncPartial(player, bag.getItemDamage());

				event.setCanceled(true);
			}
		}
	}

	@SubscribeEvent
	public void onItemCrafted(cpw.mods.fml.common.gameevent.PlayerEvent.ItemCraftedEvent event) {
		if (event.crafting == null || event.crafting.getItem() != ObjHandler.buildersWand) return;

		for (int i = 0, size = event.craftMatrix.getSizeInventory(); i < size; i++) {
			ItemStack stack = event.craftMatrix.getStackInSlot(i);
			if (stack != null && stack.getItem() == ObjHandler.philosStone) {
				event.craftMatrix.setInventorySlotContents(i, null);
				break;
			}
		}
	}

	@SubscribeEvent
	public void onPlayerInteract(PlayerInteractEvent event)
	{
		// 波次 26 D3：贤者之石在**已绑定的容器**上的一次普通左键打开「该目标的筛选页」，Shift+左键解除这一个绑定。
		// 闸门必须严格，因为 cancel 掉的那一下正是「挖这个方块」：命中才 cancel；不命中一律不动事件、不改任何状态。
		// 四项缺一即返回：服务端、LEFT_CLICK_BLOCK、手持贤者之石、那个坐标确实绑在某台本模组仓室上（最后一项在
		// WirelessSendBinder.pe$leftClick 里，它连"石头记不记得发送方"一起问）。
		// 全限定名而不 import：GT 缺席时这一行永不执行，那个类也就不会被加载——与本文件里 AEGUTile 那条闸门同一条规矩。
		if (!event.world.isRemote && event.action == PlayerInteractEvent.Action.LEFT_CLICK_BLOCK)
		{
			EntityPlayer clicking = event.entityPlayer;
			ItemStack inHand = clicking == null ? null : clicking.getHeldItem();
			if (inHand != null && inHand.getItem() == ObjHandler.philosStone
				&& cpw.mods.fml.common.Loader.isModLoaded("gregtech")
				&& moze_intel.projecte.integration.gt.WirelessSendBinder.pe$leftClick(
					inHand, clicking, event.world, event.x, event.y, event.z))
			{
				event.setCanceled(true);
			}
			return;
		}
		if (event.world.isRemote || event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) return;

		EntityPlayer player = event.entityPlayer;
		ItemStack heldItem = player.getHeldItem();

		if (heldItem != null && heldItem.getItem() == ObjHandler.philosStone && heldItem.hasTagCompound() && heldItem.stackTagCompound.hasKey("aegu_bind_x"))
		{
			TileEntity targetTile = event.world.getTileEntity(event.x, event.y, event.z);

			// 闸门放宽到「凝聚阵 或 GT 机器」。GT 机器那侧走 AEGUTile.isGtMachineTile，本文件因此
			// 一个 gregtech 类型都不用引（GT 缺席时它恒答 false，闸门等于还是只认凝聚阵）。
			boolean gtMachine = !(targetTile instanceof CondenserTile) && AEGUTile.isGtMachineTile(targetTile);

			if (targetTile instanceof CondenserTile || gtMachine)
			{
				int aeguX = heldItem.stackTagCompound.getInteger("aegu_bind_x");
				int aeguY = heldItem.stackTagCompound.getInteger("aegu_bind_y");
				int aeguZ = heldItem.stackTagCompound.getInteger("aegu_bind_z");
				int aeguDim = heldItem.stackTagCompound.getInteger("aegu_bind_dim");

				// 源 tile 必须在这里就取：下面 wrongdim / toofar 两条文案也要按 AEGU / UEGA 选前缀，
				// 而前缀只有 tile 自己知道（AEGUTile.messagePrefix()，UEGA 覆写成 pe.uega）。
				// 跨维度时这里查到的是「当前维度同坐标」的方块，拿不到真源方块，于是回落到 pe.aegu——
				// 跨维度绑定本来就是被拒绝的路径，文案前缀错一项不影响任何逻辑。
				TileEntity tile = event.world.getTileEntity(aeguX, aeguY, aeguZ);
				String prefix = tile instanceof AEGUTile ? ((AEGUTile) tile).messagePrefix() : "pe.aegu";
				// GT 机器用 .gt 变体、凝聚阵用基础键，两种型号一视同仁：pe.aegu.* 与 pe.uega.* 现在
				// 都同时登记了 bindsuccess/bindfull 及其 .gt 变体（措辞不同：一个说「注入 EMC」，
				// 一个说「灌 EU」），所以这里不再需要「某型号缺键」的降级分支。

				if (aeguDim != event.world.provider.dimensionId)
				{
					player.addChatMessage(new ChatComponentTranslation(prefix + ".wrongdim"));
					event.setCanceled(true);
					return;
				}

				double distSq = Math.pow(aeguX - event.x, 2) + Math.pow(aeguY - event.y, 2) + Math.pow(aeguZ - event.z, 2);
				// UEGA 同维度不限距离：只跳过「距离」这一条。跨维度的 wrongdim 在上面已经拦掉了，
				// 不受这里影响。AEGU（MK1/MK2）与任何非 UEGATile 的 AEGUTile 保持 8 格原样。
				if (!(tile instanceof UEGATile) && distSq > 64.0)
				{
					player.addChatMessage(new ChatComponentTranslation(prefix + ".toofar"));
					event.setCanceled(true);
					return;
				}

				if (tile instanceof AEGUTile aegu)
				{
					// 目标坐标已经在这台 AEGU 的绑定表里 ⇒ 这次右键是「解除绑定」，不是再绑一遍。
					// 判据由 AEGUTile 自己回答（isBoundTo），事件层不碰 tile 的私有列表；解绑只需要坐标，
					// 不区分凝聚阵 / GT 机器（同一坐标不可能既是这个又是那个），gtMachine 在这里只用来挑文案。
					if (aegu.isBoundTo(event.x, event.y, event.z))
					{
						if (aegu.unbindTarget(event.x, event.y, event.z))
							player.addChatMessage(new ChatComponentTranslation(gtMachine
								? prefix + ".unbindsuccess.gt" : prefix + ".unbindsuccess"));
					}
					// GT 机器与凝聚阵给不同的成功/失败文案：绑上之后一个是"灌 EU"，一个是"注入 EMC"，
					// 玩家看不出区别就没法判断自己绑对了没有。
					else if (aegu.bindTarget(event.x, event.y, event.z, gtMachine))
						player.addChatMessage(new ChatComponentTranslation(gtMachine
							? prefix + ".bindsuccess.gt" : prefix + ".bindsuccess"));
					else player.addChatMessage(new ChatComponentTranslation(gtMachine
						? prefix + ".bindfull.gt" : prefix + ".bindfull"));
				}

				event.setCanceled(true);
			}
		}
	}

	// 弓自带抢夺以「额外掉落」的形式实现，不依赖玩家手持附魔
	@SubscribeEvent
	public void onLivingDrops(LivingDropsEvent event) {
		if (event.entityLiving == null || event.entityLiving.worldObj == null || event.entityLiving.worldObj.isRemote) return;

		// 只认本 mod 的箭：等级来自那支箭，避免与玩家手持附魔双倍计入
		Entity directSource = event.source.getSourceOfDamage();
		if (!(directSource instanceof EntityPEArrow)) return;

		int looting = ((EntityPEArrow) directSource).getLootingLevel();
		if (looting <= 0) return;

		// 遍历快照：下方会往 event.drops 里追加，直接遍历原列表会并发修改
		for (EntityItem original : new ArrayList<EntityItem>(event.drops)) {
			if (original == null || original.getEntityItem() == null) continue;

			int extra = event.entityLiving.worldObj.rand.nextInt(looting + 1);
			if (extra <= 0) continue;

			// 用 ItemStack 副本另起一个实体，不改原 EntityItem 的 stackSize
			ItemStack bonusStack = original.getEntityItem().copy();
			// 不可堆叠物品（工具/护甲）按 maxStackSize 截断，避免造出非法堆叠
			bonusStack.stackSize = Math.min(extra, bonusStack.getMaxStackSize());
			if (bonusStack.stackSize <= 0) continue;
			event.drops.add(new EntityItem(event.entityLiving.worldObj, original.posX, original.posY, original.posZ, bonusStack));
		}
	}
}
