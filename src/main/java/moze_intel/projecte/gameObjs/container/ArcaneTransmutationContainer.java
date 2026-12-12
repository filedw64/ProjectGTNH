package moze_intel.projecte.gameObjs.container;

import moze_intel.projecte.emc.EMCMapper;
import moze_intel.projecte.gameObjs.container.arcane.PeArcaneSmelt;
import moze_intel.projecte.gameObjs.container.arcane.PeArcaneStorageFill;
import moze_intel.projecte.gameObjs.container.inventory.ArcaneExtraInventory;
import moze_intel.projecte.gameObjs.container.inventory.TransmutationInventory;
import moze_intel.projecte.gameObjs.container.slots.transmutation.ArcaneCraftingSlot;
import moze_intel.projecte.gameObjs.container.slots.transmutation.SlotConsume;
import moze_intel.projecte.gameObjs.container.slots.transmutation.SlotInput;
import moze_intel.projecte.gameObjs.container.slots.transmutation.SlotLock;
import moze_intel.projecte.gameObjs.container.slots.transmutation.SlotOutput;
import moze_intel.projecte.gameObjs.container.slots.transmutation.SlotSmeltInput;
import moze_intel.projecte.gameObjs.container.slots.transmutation.SlotStorage;
import moze_intel.projecte.gameObjs.container.slots.transmutation.SlotUnlearn;
import moze_intel.projecte.integration.helpers.GTItemHelper;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.ArcaneMultiplierPKT;
import moze_intel.projecte.network.packets.ArcaneStoragePagePKT;
import moze_intel.projecte.network.packets.ArcaneTransmutationEmcPKT;
import moze_intel.projecte.playerData.Transmutation;
import moze_intel.projecte.utils.EMCHelper;
import moze_intel.projecte.utils.ItemHelper;
import cpw.mods.fml.common.Loader;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.items.MetaGeneratedTool;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCraftResult;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class ArcaneTransmutationContainer extends TransmutationContainer {
	// 73..96 是本界面新增的两段：熔炼槽在前、存储区在后，索引一经冻结就不能再插队
	public static final int SMELT_START = 73, SMELT_COUNT = 4;
	public static final int STORAGE_START = 77, STORAGE_COUNT = 20;
	public static final int ARCANE_SLOT_COUNT = 97;

	public InventoryCrafting craftMatrix = new InventoryCrafting(this, 3, 3);
	public IInventory craftResult = new InventoryCraftResult();
	public final ArcaneExtraInventory arcaneExtra = new ArcaneExtraInventory();
	private final EntityPlayer player;
	// GT 是 compileOnly 软依赖：运行期没有 GT 时绝不能去解析 MetaGeneratedTool 这个类，否则 NoClassDefFoundError
	private static final boolean GT_PRESENT = Loader.isModLoaded("gregtech");

	private static final int[] ROTATION_SLOTS = {0, 1, 2, 5, 8, 7, 6, 3};

	// 左栏加宽 18px（76→94）把主面板左边界从 guiLeft+76 顶到 guiLeft+94，主面板里的槽位全是面板内坐标，
	// 因此整体 +18 才能继续贴在面板上（y 不变）
	private static final int MAIN_PANEL_X_SHIFT = 18;
	// 窗口 217 -> 240 后主面板底部多出 23px；玩家背包/快捷栏整体下移同样的量，
	// 否则底部会留一条没有内容的空边（快捷栏底边 209 到窗口底 240 差 31px）。下移后快捷栏底边 232，留 8px。
	private static final int MAIN_PANEL_Y_SHIFT = 23;

	// 服务端上次推给客户端的页码与页数：detectAndSendChanges 每 tick 都跑，靠它只推变化，别每 tick 刷一包
	private int sentPage = -1, sentPages = -1;

	// 两个倍率都只由服务端持有并夹紧（见 PeArcaneStorageFill.clampCraftMultiplier / clampTransferMultiplier）：
	// 客户端只发「我想设成多少」，服务端 clamp 后回发权威值，客户端回填输入框。
	// craftMultiplier 管 3x3 摆料，transferMultiplier 管存储区填充（含结构填料，那条也走 pe$storageFill）。
	private int craftMultiplier = 1;
	private int transferMultiplier = 1;
	// 与页码同理：只推变化，别每 tick 刷包
	private int sentCraftMultiplier = -1, sentTransferMultiplier = -1;

	public ArcaneTransmutationContainer(InventoryPlayer invPlayer, EntityPlayer player) {
		super(invPlayer, new TransmutationInventory(player), true);
		this.player = player;

		for (Slot slot : this.inventorySlots) {
			if (slot instanceof SlotInput) {
				int id = slot.getSlotIndex();
				switch (id) {
					case 0 -> {
						slot.xDisplayPosition = 106;
						slot.yDisplayPosition = 21;
					}
					case 1 -> {
						slot.xDisplayPosition = 206;
						slot.yDisplayPosition = 21;
					}
					case 2 -> {
						slot.xDisplayPosition = 84;
						slot.yDisplayPosition = 43;
					}
					case 3 -> {
						slot.xDisplayPosition = 228;
						slot.yDisplayPosition = 43;
					}
					case 4 -> {
						slot.xDisplayPosition = 84;
						slot.yDisplayPosition = 94;
					}
					case 5 -> {
						slot.xDisplayPosition = 228;
						slot.yDisplayPosition = 94;
					}
					case 6 -> {
						slot.xDisplayPosition = 106;
						slot.yDisplayPosition = 115;
					}
					case 7 -> {
						slot.xDisplayPosition = 206;
						slot.yDisplayPosition = 115;
					}
				}
			}
			else if (slot instanceof SlotOutput) {
				int id = slot.getSlotIndex();
				switch (id) {
					case 10 -> {
						slot.xDisplayPosition = 156;
						slot.yDisplayPosition = 20;
					}
					case 11 -> {
						slot.xDisplayPosition = 181;
						slot.yDisplayPosition = 26;
					}
					case 12 -> {
						slot.xDisplayPosition = 131;
						slot.yDisplayPosition = 26;
					}
					case 13 -> {
						slot.xDisplayPosition = 199;
						slot.yDisplayPosition = 44;
					}
					case 14 -> {
						slot.xDisplayPosition = 113;
						slot.yDisplayPosition = 44;
					}
					case 15 -> {
						slot.xDisplayPosition = 204;
						slot.yDisplayPosition = 68;
					}
					case 16 -> {
						slot.xDisplayPosition = 108;
						slot.yDisplayPosition = 68;
					}
					case 17 -> {
						slot.xDisplayPosition = 199;
						slot.yDisplayPosition = 92;
					}
					case 18 -> {
						slot.xDisplayPosition = 113;
						slot.yDisplayPosition = 92;
					}
					case 19 -> {
						slot.xDisplayPosition = 181;
						slot.yDisplayPosition = 110;
					}
					case 20 -> {
						slot.xDisplayPosition = 131;
						slot.yDisplayPosition = 110;
					}
					case 21 -> {
						slot.xDisplayPosition = 156;
						slot.yDisplayPosition = 116;
					}
					case 22 -> {
						slot.xDisplayPosition = 136;
						slot.yDisplayPosition = 48;
					}
					case 23 -> {
						slot.xDisplayPosition = 176;
						slot.yDisplayPosition = 48;
					}
					case 24 -> {
						slot.xDisplayPosition = 136;
						slot.yDisplayPosition = 88;
					}
					case 25 -> {
						slot.xDisplayPosition = 176;
						slot.yDisplayPosition = 88;
					}
				}
			}
			else if (slot instanceof SlotLock) {
				slot.xDisplayPosition = 156;
				slot.yDisplayPosition = 68;
			}
			else if (slot instanceof SlotConsume) {
				slot.xDisplayPosition = 228;
				slot.yDisplayPosition = 115;
			}
			else if (slot instanceof SlotUnlearn) {
				slot.xDisplayPosition = 84;
				slot.yDisplayPosition = 115;
			}
			else if (slot.inventory == invPlayer) {
				int id = slot.getSlotIndex();
				if (id < 9) {
					slot.xDisplayPosition = 84 + id * 18;
					slot.yDisplayPosition = 193 + MAIN_PANEL_Y_SHIFT;
				}
				else {
					int x = (id - 9) % 9;
					int y = (id - 9) / 9;
					slot.xDisplayPosition = 84 + x * 18;
					slot.yDisplayPosition = 135 + y * 18 + MAIN_PANEL_Y_SHIFT;
				}
			}
			// 上面这些是主面板内坐标，基准是面板左边（原 guiLeft+76）。左栏加宽 18 后主面板挪到 guiLeft+94，
			// 整个主面板因此要在 gui 坐标里 +18；统一在这里加偏移，而不是把上面三十来个字面量逐个改（漏一个错位一格）。
			// 左栏自己的槽位在本循环之后才注册，不吃这个偏移。
			slot.xDisplayPosition += MAIN_PANEL_X_SHIFT;
		}

		// 添加合成输出槽 (ID 63)
		this.addSlotToContainer(new ArcaneCraftingSlot(this.transmutationInventory, player, this.craftMatrix, this.craftResult, 0, 62, 75));

		// 添加合成网格 (ID 64-72)
		for (int i = 0; i < 3; i++)
			for (int j = 0; j < 3; j++)
				this.addSlotToContainer(new Slot(this.craftMatrix, j + i * 3, 26 + j * 18, 17 + i * 18));

		// 熔炼槽 (ID 73-76)：贴左栏第一排，与检索按钮纵向相邻
		for (int i = 0; i < SMELT_COUNT; i++)
			this.addSlotToContainer(new SlotSmeltInput(this.arcaneExtra, i, 11 + i * 18, 105));

		// 存储区 (ID 77-96)：4 列 × 5 行，行优先编号，与坐标列表同序
		for (int row = 0; row < STORAGE_COUNT / 4; row++)
			for (int col = 0; col < 4; col++)
				this.addSlotToContainer(new SlotStorage(this.arcaneExtra, ArcaneExtraInventory.MELT_COUNT + row * 4 + col, 11 + col * 18, 127 + row * 18));

		this.onCraftMatrixChanged(this.craftMatrix);

		// 24 格的权威值在玩家数据里，两侧都靠它初始化；客户端随后由槽位同步覆盖
		this.arcaneExtra.loadFrom(Transmutation.getArcaneExtra(player));
	}

	@Override
	public void onCraftMatrixChanged(IInventory inventory) {
		this.craftResult.setInventorySlotContents(0, CraftingManager.getInstance().findMatchingRecipe(this.craftMatrix, this.player.worldObj));
	}

	@Override
	public void onContainerClosed(EntityPlayer player) {
		super.onContainerClosed(player);
		if (player.worldObj.isRemote) return;

		// 关界面时再压一次：最后一 tick 之后才拿空的页也要销毁，否则空页会跟着存档一路带下去
		this.arcaneExtra.compactEmptyPages();

		// 只由服务端回写：客户端那份是同步下来的镜像，写回去会把服务端的真实内容覆盖掉
		Transmutation.setArcaneExtra(this.arcaneExtra.saveTo(), player);

		for (int i = 0; i < 9; i++) {
			ItemStack itemstack = this.craftMatrix.getStackInSlotOnClosing(i);
			if (itemstack != null)
				player.dropPlayerItemWithRandomChoice(itemstack, false);
		}
	}

	// --- 存储区翻页 ---

	/**
	 * 服务端每 tick 一次，顺序不能反：先把整页空的存储页压实（客户端不许做权威修改），
	 * 再把页码/页数的变化推下去，最后才是槽位内容同步 —— 客户端必须先知道当前页，
	 * 那批槽位更新才会落到对的格子上。
	 */
	@Override
	public void detectAndSendChanges() {
		if (this.player.worldObj != null && !this.player.worldObj.isRemote) {
			this.arcaneExtra.compactEmptyPages();
			if (this.arcaneExtra.getPages() != sentPages || this.arcaneExtra.getPage() != sentPage)
				pe$pushPages();
			// 倍率同样只在变化时推：客户端开界面时靠这一条拿到权威值（sentCraftMultiplier 初值 -1）
			if (this.craftMultiplier != sentCraftMultiplier || this.transferMultiplier != sentTransferMultiplier)
				pe$pushMultipliers();
		}
		super.detectAndSendChanges();
	}

	/** 把权威页码推给客户端，并记下已推的值。 */
	public void pe$pushPages() {
		sentPage = this.arcaneExtra.getPage();
		sentPages = this.arcaneExtra.getPages();
		if (this.player instanceof EntityPlayerMP)
			PacketHandler.sendTo(new ArcaneStoragePagePKT(sentPage, sentPages), (EntityPlayerMP) this.player);
	}

	/**
	 * 客户端请求翻页（只由服务端执行）：压掉空页、夹进合法范围，然后把权威页码回发。
	 * 客户端不自己改页码 —— 它那份镜像的格位下标按页码平移，先改页码再收槽位更新会把内容写到错的页上；
	 * 这一页的新内容由下一次 detectAndSendChanges 的槽位同步带过去（服务端缓存与当前页内容必然不同）。
	 */
	public void pe$setPage(int requested) {
		if (this.player.worldObj == null || this.player.worldObj.isRemote) return;
		this.arcaneExtra.compactEmptyPages();
		this.arcaneExtra.setPage(requested);
		pe$pushPages();
	}

	/** 客户端照抄服务端下发的页码与页数：页数可能因压缩/加页而变，镜像数组跟着伸缩后再夹页码。 */
	public void pe$applyPage(int requested, int pages) {
		this.arcaneExtra.setPages(pages);
		this.arcaneExtra.setPage(requested);
	}

	// --- 倍率 ---

	/** 3x3 摆料倍率的权威值（客户端那份是服务端下发的镜像，只用于显示与发包）。 */
	public int pe$craftMultiplier() {
		return this.craftMultiplier;
	}

	/** 存储区填充倍率的权威值。倍率为 1 时所有填充路径与引入倍率前完全一致。 */
	public int pe$transferMultiplier() {
		return this.transferMultiplier;
	}

	/**
	 * 客户端请求设倍率（只由服务端执行）：夹进 1..上限，再把权威值回发。
	 * 客户端不自己改字段 —— 它只显示回值，否则服务端夹紧之后两边会一直显示不同的数。
	 */
	public void pe$setMultipliers(int craft, int transfer) {
		if (this.player.worldObj == null || this.player.worldObj.isRemote) return;
		this.craftMultiplier = PeArcaneStorageFill.clampCraftMultiplier(craft);
		this.transferMultiplier = PeArcaneStorageFill.clampTransferMultiplier(transfer);
		pe$pushMultipliers();
	}

	/** 把权威倍率推给客户端，并记下已推的值。 */
	public void pe$pushMultipliers() {
		sentCraftMultiplier = this.craftMultiplier;
		sentTransferMultiplier = this.transferMultiplier;
		if (this.player instanceof EntityPlayerMP)
			PacketHandler.sendTo(new ArcaneMultiplierPKT(sentCraftMultiplier, sentTransferMultiplier),
					(EntityPlayerMP) this.player);
	}

	/** 客户端照抄服务端下发的倍率：只回填显示与后续发包，绝不在这里改填充行为。 */
	public void pe$applyMultipliers(int craft, int transfer) {
		this.craftMultiplier = PeArcaneStorageFill.clampCraftMultiplier(craft);
		this.transferMultiplier = PeArcaneStorageFill.clampTransferMultiplier(transfer);
	}

	// 修复普通的鼠标点击导致不刷新的问题（合成输出槽的学习由 ArcaneCraftingSlot 负责）
	@Override
	public ItemStack slotClick(int slot, int button, int clickType, EntityPlayer player) {
		// 存储区只出不进，Q 键丢弃等于凭空销毁配方料，直接吞掉这次点击
		if (clickType == 4 && slot >= STORAGE_START && slot < STORAGE_START + STORAGE_COUNT)
			return null;

		ItemStack result = super.slotClick(slot, button, clickType, player);

		// 保险机制：只要和原版的输入/消耗槽互动过，强制刷新右侧列表
		if (slot >= 0 && slot <= 9)
			this.transmutationInventory.updateOutputs();

		return result;
	}

	@Override
	public boolean canDragIntoSlot(Slot slot) {
		if (slot instanceof SlotStorage) return false;
		if (slot instanceof SlotSmeltInput) return true;
		return super.canDragIntoSlot(slot);
	}

	@Override
	public ItemStack transferStackInSlot(EntityPlayer player, int slotIndex) {
		// 73..96 必须在父类之前拦下：父类把 slotIndex >= 27 一律当成「卖进转化桌」，会吞掉存储区里的配方料
		if (slotIndex >= SMELT_START && slotIndex < SMELT_START + SMELT_COUNT) {
			Slot slot = this.inventorySlots.get(slotIndex);
			if (slot == null || !slot.getHasStack()) return null;

			ItemStack remainder = ItemHelper.pushStackInInv(player.inventory, slot.getStack());
			slot.putStack(null);
			if (remainder != null)
				player.dropPlayerItemWithRandomChoice(remainder, false);
			return null;
		}

		if (slotIndex >= STORAGE_START && slotIndex < STORAGE_START + STORAGE_COUNT) {
			Slot slot = this.inventorySlots.get(slotIndex);
			if (slot == null || !slot.getHasStack()) return null;

			ItemStack itemstack1 = slot.getStack();
			ItemStack itemstack = itemstack1.copy();

			// mergeItemStack 自己按 min(getMaxStackSize(), getSlotStackLimit()) 截组并跨槽分发，装不下的留在存储格
			this.mergeItemStack(itemstack1, 27, 63, true);

			if (itemstack1.stackSize == 0) slot.putStack(null);
			else slot.onSlotChanged();

			if (itemstack1.stackSize == itemstack.stackSize)
				return null;
			slot.onPickupFromSlot(player, itemstack1);
			return itemstack;
		}

		if (slotIndex >= 63 && slotIndex <= 72) {
			Slot slot = this.inventorySlots.get(slotIndex);
			if (slot == null || !slot.getHasStack()) return null;

			ItemStack itemstack1 = slot.getStack();
			ItemStack itemstack = itemstack1.copy();

			// 与 ContainerWorkbench 同序：先合并，再清槽/通知，最后才触发拾取；onCreated 由 SlotCrafting 内部触发，不能在这里补
			if (!this.mergeItemStack(itemstack1, 27, 63, true))
				return null;

			if (itemstack1.stackSize == 0) slot.putStack(null);
			else slot.onSlotChanged();

			if (itemstack1.stackSize == itemstack.stackSize)
				return null;
			slot.onPickupFromSlot(player, itemstack1);
			return itemstack;
		}

		// 原版的 Shift 点击逻辑（玩家背包 -> 转化桌）
		ItemStack ret = super.transferStackInSlot(player, slotIndex);
		// 强制刷新输出列表，防止假死
		if (slotIndex >= 27)
			this.transmutationInventory.updateOutputs();
		return ret;
	}

	/**
	 * 检索熔炼配方（服务端）。EMC 的权威值是 transmutationInventory.emc，写 Transmutation 会被关界面时覆写，
	 * 所以只在真扣了 EMC 之后把新值推给客户端。
	 */
	public void pe$smeltSearch(EntityPlayer player) {
		if (player.worldObj.isRemote) return;

		double before = this.transmutationInventory.emc;
		PeArcaneSmelt.pe$search(player, this.transmutationInventory, this.arcaneExtra);
		if (this.transmutationInventory.emc != before && player instanceof EntityPlayerMP)
			PacketHandler.sendTo(new ArcaneTransmutationEmcPKT(this.transmutationInventory.emc), (EntityPlayerMP) player);
	}

	/**
	 * 按配方把产物填进存储区（服务端）。填充是原子的：失败时什么都不该留在格子里，所以这里不补发 EMC，
	 * 只在成功时把新值推给客户端。
	 */
	public boolean pe$storageFill(EntityPlayer player, List<List<ItemStack>> ingredients) {
		if (player.worldObj.isRemote) return false;

		if (!PeArcaneStorageFill.pe$fill(player, this.transmutationInventory, this.arcaneExtra, ingredients,
				this.transferMultiplier))
			return false;

		if (player instanceof EntityPlayerMP) {
			PacketHandler.sendTo(new ArcaneTransmutationEmcPKT(this.transmutationInventory.emc), (EntityPlayerMP) player);
			// 填充可能加页：新页数要立刻告诉客户端，否则界面上「下一页」还灰着，第 2 页的东西看得见摸不着
			pe$pushPages();
		}
		return true;
	}

	/**
	 * GT 流体展示物品 → 等量的流体单元物品（存储区一键填充专用：NEI 里流体配料是展示物品，本身不能入格也没有 EMC）。
	 * <p>
	 * 展示物品的流体 id 在 {@code getItemDamage()}、量在 NBT {@code mFluidDisplayAmount} ——
	 * {@code ItemFluidDisplay} 自己的 tooltip 与 {@code GTItemHelper.GTfluidDisplayEMC} 都是这么读的。
	 * 件数一律 {@code ceil(mB / 144)}：熔融金属一个单元 144mB、气体一个单元 1000mB，统一按 144 算只会多给不会少给
	 * （少给会让配方匹配不上，多给只是多收 EMC）。
	 * <p>
	 * 取单元物品走两级：先 {@code Materials.FLUID_MAP} 反查材质再 {@code getCells}（流体名 {@code molten.glass}
	 * 与材质名 {@code Glass} 不同名，所以不能拿流体名去 {@code Materials.get}）；查不到材质、或该材质没有 cell
	 * 形态时退回 Forge 的容器注册表。两条都拿不到就返回 null，调用方据此把这一格留空。
	 * <p>
	 * GT 是 compileOnly 软依赖：所有 GT 引用都排在 {@link #GT_PRESENT} 之后，缺 GT 的整合包不会去解析这些类。
	 */
	public static ItemStack pe$fluidCell(ItemStack display) {
		return pe$fluidCell(display, 1);
	}

	/**
	 * 同上，但流体量先乘存储区填充倍率：件数 = {@code ceil(mB × 倍率 / 144)}。
	 * 倍率只放大数量，折算口径（144）不变；倍率为 1 时与单参版本逐字一致。
	 */
	public static ItemStack pe$fluidCell(ItemStack display, int multiplier) {
		if (!GT_PRESENT) return null;
		if (!GTItemHelper.isGTfluidDisplay(display) || display.stackTagCompound == null) return null;

		int count = PeArcaneStorageFill.cellCountFor(display.stackTagCompound.getLong("mFluidDisplayAmount"), multiplier);
		if (count <= 0) return null;

		Fluid fluid = FluidRegistry.getFluid(display.getItemDamage());
		if (fluid == null) return null;

		Materials material = Materials.getGtMaterialFromFluid(fluid);
		if (material != null) {
			ItemStack cells = material.getCells(count);
			if (cells != null && cells.getItem() != null) {
				cells.stackSize = count;
				return cells;
			}
		}

		// 退回容器注册表：让 Forge 自己找能装这种流体的空单元。量必须给足（终端流体传输也是传上限）——
		// fillFluidContainer 要求传入的 amount 不小于该容器的容量，给 1 会一路返回 null
		ItemStack empty = ItemList.Cell_Empty.get(1L);
		if (empty == null || empty.getItem() == null) return null;
		ItemStack filled = FluidContainerRegistry.fillFluidContainer(new FluidStack(fluid, Integer.MAX_VALUE), empty);
		if (filled == null || filled.getItem() == null) return null;
		filled.stackSize = count;
		return filled;
	}

	public void clearCrafting(EntityPlayer player) {
		clearCrafting(player, true);
	}

	/**
	 * syncEmc = false 时由调用方统一发包：fillRecipe 的包处理会在结算完再发一次，
	 * 重复发会让一次 NEI 摆料推两个包。
	 */
	private void clearCrafting(EntityPlayer player, boolean syncEmc) {
		boolean emcChanged = false;
		for (int i = 0; i < this.craftMatrix.getSizeInventory(); i++) {
			ItemStack stack = this.craftMatrix.getStackInSlot(i);
			if (stack == null) continue;
			if (isCreatableFromEmc(player, stack)) {
				// 打开界面期间 EMC 的权威值是 transmutationInventory.emc，写 Transmutation 会被关界面时覆写
				this.transmutationInventory.addEmc(emcValueOf(stack) * stack.stackSize);
				this.craftMatrix.setInventorySlotContents(i, null);
				emcChanged = true;
			} else {
				// 背包满时剩余必须留在格子里，不能丢
				ItemStack remainder = ItemHelper.pushStackInInv(player.inventory, stack);
				this.craftMatrix.setInventorySlotContents(i, remainder);
			}
		}
		this.onCraftMatrixChanged(this.craftMatrix);
		if (emcChanged && syncEmc && player instanceof EntityPlayerMP)
			PacketHandler.sendTo(new ArcaneTransmutationEmcPKT(this.transmutationInventory.emc), (EntityPlayerMP) player);
	}

	public void rotateCrafting(boolean clockwise) {
		ItemStack[] stacks = new ItemStack[ROTATION_SLOTS.length];
		if (clockwise) {
			for (int i = 0; i < ROTATION_SLOTS.length; i++) {
				int j = i - 1;
				if (j < 0) j = ROTATION_SLOTS.length - 1;
				stacks[i] = craftMatrix.getStackInSlot(ROTATION_SLOTS[j % ROTATION_SLOTS.length]);
			}
		} else {
			for (int i = 0; i < ROTATION_SLOTS.length; i++) stacks[i] = craftMatrix.getStackInSlot(ROTATION_SLOTS[(i + 1) % ROTATION_SLOTS.length]);
		}
		for (int i = 0; i < ROTATION_SLOTS.length; i++) craftMatrix.setInventorySlotContents(ROTATION_SLOTS[i], stacks[i]);
		this.onCraftMatrixChanged(this.craftMatrix);
	}

	public void balanceCrafting() {
		java.util.List<java.util.List<Integer>> groups = new java.util.ArrayList<java.util.List<Integer>>();
		for (int i = 0; i < this.craftMatrix.getSizeInventory(); i++) {
			ItemStack stack = this.craftMatrix.getStackInSlot(i);
			if (stack != null && stack.getMaxStackSize() > 1) {
				boolean foundGroup = false;
				for (java.util.List<Integer> group : groups) {
					ItemStack firstItem = this.craftMatrix.getStackInSlot(group.get(0));
					if (firstItem.getItem() == stack.getItem() && firstItem.getItemDamage() == stack.getItemDamage() && ItemStack.areItemStackTagsEqual(firstItem, stack)) {
						group.add(i); foundGroup = true; break;
					}
				}
				if (!foundGroup) {
					java.util.List<Integer> newGroup = new java.util.ArrayList<Integer>();
					newGroup.add(i); groups.add(newGroup);
				}
			}
		}
		for (java.util.List<Integer> group : groups) {
			int totalCount = 0;
			for (int slotIndex : group) totalCount += this.craftMatrix.getStackInSlot(slotIndex).stackSize;
			int countPerSlot = totalCount / group.size();
			int remainder = totalCount % group.size();
			for (int slotIndex : group) this.craftMatrix.getStackInSlot(slotIndex).stackSize = countPerSlot;
			int idx = 0;
			// 有界保护：stackSize 超过槽上限时可能没有任何槽能再加，不能死循环
			for (int attempt = 0; attempt < 9 && remainder > 0; attempt++) {
				ItemStack stack = this.craftMatrix.getStackInSlot(group.get(idx));
				if (stack.stackSize < stack.getMaxStackSize()) { stack.stackSize++; remainder--; }
				idx++; if (idx >= group.size()) idx = 0;
			}
		}
		this.onCraftMatrixChanged(this.craftMatrix);
	}

	public void spreadCrafting() {
		while (true) {
			int biggestSlot = -1, biggestSize = 1;
			for (int i = 0; i < this.craftMatrix.getSizeInventory(); i++) {
				ItemStack stack = this.craftMatrix.getStackInSlot(i);
				if (stack != null && stack.stackSize > biggestSize) { biggestSize = stack.stackSize; biggestSlot = i; }
			}
			if (biggestSlot == -1) break;
			ItemStack biggestStack = this.craftMatrix.getStackInSlot(biggestSlot);
			boolean emptySlotFilled = false;
			for (int i = 0; i < this.craftMatrix.getSizeInventory(); i++) {
				if (this.craftMatrix.getStackInSlot(i) == null) {
					if (biggestStack.stackSize > 1) {
						ItemStack newStack = biggestStack.copy(); newStack.stackSize = 1;
						this.craftMatrix.setInventorySlotContents(i, newStack);
						biggestStack.stackSize--; emptySlotFilled = true;
					} else break;
				}
			}
			if (!emptySlotFilled) break;
		}
		this.balanceCrafting();
	}

	// --- NEI 一键填装配方 ---

	/**
	 * target 的通配符损伤匹配任意损伤；NBT 是否参与比较跟随 EMCMapper.enableNBTprocess。
	 */
	public static boolean matchesStack(ItemStack target, ItemStack other) {
		if (target == null || other == null || target.getItem() == null || other.getItem() == null) return false;
		if (target.getItem() != other.getItem()) return false;

		boolean wildcard = target.getItemDamage() == OreDictionary.WILDCARD_VALUE;
		if (!wildcard && target.getItemDamage() != other.getItemDamage()) return false;

		// GT 工具：damage 只编码**工具种类**（HARDHAMMER=12、WRENCH=16），材质与磨损全在 NBT
		// （MetaGeneratedTool.getToolWithStats 写 PrimaryMaterial / MaxDamage，getToolDamage 读 "Damage"）。
		// 所以同种类、不同材质必须算同一件——否则背包里的红物质锤认不出显示为铁锤的配料格，
		// NEI 摆料时那一格永远是红叉。**damage 不能忽略**：锤与扳手是同一个 Item 的不同 damage，
		// 放过它会让锤满足扳手格，比现在的 bug 更糟。
		if (GT_PRESENT && target.getItem() instanceof MetaGeneratedTool) return true;

		if (!EMCMapper.enableNBTprocess) return true;
		return wildcard ? ItemStack.areItemStackTagsEqual(target, other) : ItemHelper.areItemStacksEqual(target, other);
	}

	/**
	 * 查 EMC 前的归一化：只处理通配符损伤。耐久必须保持原值，否则会绕过
	 * EMCHelper.getEmcValue 里按 (maxDamage - damage) / maxDamage 的折算分支，
	 * 让残血装备按全新价折算成 EMC。
	 */
	public static ItemStack cleanForEmc(ItemStack stack) {
		if (stack == null || stack.getItem() == null) return null;
		ItemStack clean = stack.copy();
		clean.stackSize = 1;
		if (clean.getItemDamage() == OreDictionary.WILDCARD_VALUE) clean.setItemDamage(0);
		return clean;
	}

	/**
	 * 与知识库比对的归一化：知识条目本身已把「无子类型、有耐久」的物品归到 damage 0。
	 */
	public static ItemStack cleanForKnowledge(ItemStack stack) {
		ItemStack clean = cleanForEmc(stack);
		if (clean != null && !clean.getHasSubtypes() && clean.getMaxDamage() != 0) clean.setItemDamage(0);
		return clean;
	}

	public static double emcValueOf(ItemStack stack) {
		ItemStack clean = cleanForEmc(stack);
		return clean == null ? 0 : EMCHelper.getEmcValue(clean);
	}

	public static boolean isCreatableFromEmc(EntityPlayer player, ItemStack stack) {
		ItemStack knowledgeStack = cleanForKnowledge(stack);
		ItemStack emcStack = cleanForEmc(stack);
		return knowledgeStack != null && emcStack != null && EMCHelper.getEmcValue(emcStack) > 0
			&& Transmutation.hasKnowledgeForStack(knowledgeStack, player);
	}

	/**
	 * 与 Transmutation.hasKnowledgeForStack 相同的相等语义（NBT 是否参与比较跟随 EMCMapper.enableNBTprocess）。
	 */
	public static String knowledgeKey(ItemStack stack) {
		if (stack == null || stack.getItem() == null) return null;
		String key = Item.getIdFromItem(stack.getItem()) + ":" + stack.getItemDamage();
		if (!EMCMapper.enableNBTprocess || stack.stackTagCompound == null) return key;
		return key + ":" + stack.stackTagCompound;
	}

	/**
	 * 把玩家知识库建成 key 集合。知识库有几千条时，逐个候选做线性扫描会把
	 * NEI 配方预览（每帧一次）和 NEI 一键摆料拖出可见卡顿。
	 */
	public static Set<String> knowledgeIndexOf(EntityPlayer player) {
		List<ItemStack> knowledge = Transmutation.getKnowledge(player);
		Set<String> index = new HashSet<>((int) (knowledge.size() / 0.75F) + 16);
		for (ItemStack stack : knowledge) {
			String key = knowledgeKey(stack);
			if (key != null) index.add(key);
		}
		return index;
	}

	public static boolean isCreatableFromEmc(Set<String> knowledgeIndex, ItemStack stack) {
		ItemStack knowledgeStack = cleanForKnowledge(stack);
		ItemStack emcStack = cleanForEmc(stack);
		if (knowledgeStack == null || emcStack == null || EMCHelper.getEmcValue(emcStack) <= 0) return false;
		String key = knowledgeKey(knowledgeStack);
		return key != null && knowledgeIndex.contains(key);
	}

	public void fillRecipe(EntityPlayer player, List<List<ItemStack>> recipe) {
		if (player.worldObj.isRemote) return;

		clearCrafting(player, false);

		boolean[] done = new boolean[9];
		// 索引只建一次：9 格 × 候选的「是否已解锁」判断不再逐次线性扫知识库
		Set<String> knowledgeIndex = knowledgeIndexOf(player);

		// 第一遍：全部格子，只用背包
		for (int slot = 0; slot < 9; slot++) {
			if (this.craftMatrix.getStackInSlot(slot) != null) {
				// clearCrafting 在背包满时会把剩余留在格子里，那是玩家的东西，不能被摆料覆盖
				done[slot] = true;
				continue;
			}

			List<ItemStack> candidates = candidatesAt(recipe, slot);
			if (candidates.isEmpty()) continue;
			int required = requiredOf(candidates);
			if (required <= 0) continue;

			for (ItemStack candidate : candidates) {
				if (candidate == null) continue;
				// 工作台的每格基数就是候选栈自己的 stackSize（NEI 给的候选栈是 1 件），乘合成倍率后
				// 再夹到这一件自己的组上限：一格物理上只放得下一组，取料也只取这么多，
				// 绝不多扣玩家背包（多扣了料却没多给货是最坏的形态：料没了、东西也没多）
				int wanted = PeArcaneStorageFill.scaled(required, this.craftMultiplier, candidate.getMaxStackSize());
				if (wanted <= 0 || asStack(candidate, wanted) == null) continue;

				List<ItemStack> taken = new ArrayList<>();
				if (takeFromInventory(player, candidate, wanted, taken)) {
					// 落格必须用真正扣下来的那件的身份（damage/NBT 都要保真）
					ItemStack placed = taken.isEmpty() ? asStack(candidate, wanted) : taken.get(0).copy();
					placed.stackSize = Math.min(wanted, placed.getMaxStackSize());
					this.craftMatrix.setInventorySlotContents(slot, placed);
					done[slot] = true;
					break;
				}

				// 取不满：已取出的放回背包
				ItemStack leftover = refundToInventory(player, taken);
				if (leftover != null) {
					// 背包满时的降级：宁可少填也不丢料。这一格数量不足、配方匹配不上，也不会再由第二遍补足
					this.craftMatrix.setInventorySlotContents(slot, leftover);
					done[slot] = true;
					break;
				}
			}
		}

		// 第二遍：第一遍没填成的格子，用已解锁知识 + EMC 补，候选按 EMC 升序取最便宜
		for (int slot = 0; slot < 9; slot++) {
			if (done[slot] || this.craftMatrix.getStackInSlot(slot) != null) continue;

			List<ItemStack> candidates = candidatesAt(recipe, slot);
			if (candidates.isEmpty()) continue;
			int required = requiredOf(candidates);
			if (required <= 0) continue;

			List<ItemStack> creatable = new ArrayList<>();
			for (ItemStack candidate : candidates) {
				if (candidate != null && isCreatableFromEmc(knowledgeIndex, candidate) && emcValueOf(candidate) > 0)
					creatable.add(candidate);
			}
			creatable.sort((a, b) -> Double.compare(emcValueOf(a), emcValueOf(b)));

			for (ItemStack candidate : creatable) {
				// 基数(候选栈的 stackSize，工作台恒 1 件) × 合成倍率，再夹到该物品自己的组上限 ——
				// 组上限只读 getMaxStackSize()：InfiniStack 一类模组会把一组抬到 1e9，写死任何常数都会少填
				int wanted = PeArcaneStorageFill.scaled(required, this.craftMultiplier, candidate.getMaxStackSize());
				ItemStack placed = asStack(candidate, wanted);
				if (placed == null || placed.stackSize <= 0) continue;

				// 只按实际落进格子的件数计费：夹到组上限时「扣落格那么多的钱、给落格那么多的货」，
				// 按乘完的原值收费就是多收（收的比落进格子的多）
				double cost = emcValueOf(candidate) * placed.stackSize;
				if (cost > this.transmutationInventory.emc) continue; // 缺料就留空

				this.transmutationInventory.removeEmc(cost);
				this.craftMatrix.setInventorySlotContents(slot, placed);
				break;
			}
		}

		this.onCraftMatrixChanged(this.craftMatrix);
		this.transmutationInventory.updateOutputs();
	}

	private static List<ItemStack> candidatesAt(List<List<ItemStack>> recipe, int slot) {
		if (recipe == null || slot >= recipe.size() || recipe.get(slot) == null) return new ArrayList<>();
		return recipe.get(slot);
	}

	private static int requiredOf(List<ItemStack> candidates) {
		for (ItemStack stack : candidates) {
			// 数量来自客户端（ArcaneRecipeTransferPKT），必须夹到该物品自身的堆叠上限
			if (stack != null) return Math.max(1, Math.min(stack.stackSize, stack.getMaxStackSize()));
		}
		return 0;
	}

	private static ItemStack asStack(ItemStack stack, int size) {
		ItemStack clean = cleanForEmc(stack);
		if (clean != null) clean.stackSize = Math.max(1, Math.min(size, clean.getMaxStackSize()));
		return clean;
	}

	private static boolean takeFromInventory(EntityPlayer player, ItemStack target, int required, List<ItemStack> taken) {
		int collected = 0;
		ItemStack identity = null;
		for (int i = 0; i < player.inventory.mainInventory.length && collected < required; i++) {
			ItemStack invStack = player.inventory.mainInventory[i];
			if (invStack == null || invStack.stackSize <= 0 || !matchesStack(target, invStack)) continue;
			// 只从同一种身份的堆里取，避免把 damage 不同的物品混着填进一格（通配符候选时才会出现）
			if (identity != null && !ItemHelper.areItemStacksEqual(identity, invStack)) continue;

			ItemStack removed = player.inventory.decrStackSize(i, Math.min(required - collected, invStack.stackSize));
			if (removed == null) continue;
			if (identity == null) identity = removed.copy();
			taken.add(removed);
			collected += removed.stackSize;
		}
		return collected >= required;
	}

	private static ItemStack refundToInventory(EntityPlayer player, List<ItemStack> taken) {
		ItemStack leftover = null;
		for (ItemStack stack : taken) {
			ItemStack remainder = ItemHelper.pushStackInInv(player.inventory, stack);
			if (remainder == null) continue;
			if (leftover == null) leftover = remainder;
			else if (ItemHelper.areItemStacksEqual(leftover, remainder)) leftover.stackSize += remainder.stackSize;
		}
		taken.clear();
		return leftover;
	}
}
