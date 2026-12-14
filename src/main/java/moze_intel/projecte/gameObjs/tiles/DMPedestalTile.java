package moze_intel.projecte.gameObjs.tiles;

import moze_intel.projecte.api.item.IPedestalItem;
import moze_intel.projecte.gameObjs.items.IPedestalFluidSource;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.SyncPedestalPKT;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.Packet;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTankInfo;
import net.minecraftforge.fluids.IFluidHandler;

public class DMPedestalTile extends TileEmc implements IInventory, IFluidHandler
{
	private boolean isActive = false;
	private ItemStack[] inventory = new ItemStack[1];
	private AxisAlignedBB effectBounds;
	private int particleCooldown = 10;
	private int activityCooldown = 0;
	public double centeredX, centeredY, centeredZ;

	/** 每个动作向每个相邻流体容器最多推这么多 mB；目标满了会被 fill 自身拒收。 */
	public static final int PE_PUSH_MB = 1000;

	public DMPedestalTile() {
		super();
	}

	@Override
	public void updateEntity()
	{
		// 失效检查
		if (this.isInvalid())
			return;

		// 优化：坐标和边界框是固定的，只需计算一次，不必每Tick重复计算
		if (effectBounds == null) {
			centeredX = xCoord + 0.5;
			centeredY = yCoord + 0.5;
			centeredZ = zCoord + 0.5;
			effectBounds = AxisAlignedBB.getBoundingBox(centeredX - 4.5, centeredY - 4.5, centeredZ - 4.5,
				centeredX + 4.5, centeredY + 4.5, centeredZ + 4.5);
		}

		// 流体源与激活解耦：未激活也要往邻居推（GT 裸管道不会主动 drain 邻居）
		pe$pushToNeighbours();

		if (!isActive) return;

		ItemStack stack = inventory[0];
		if (stack != null)
		{
			Item item = stack.getItem();
			// 不但要有物品，而且必须是合法的 ProjectE 饰品
			if (item instanceof IPedestalItem pedestalItem) {
				pedestalItem.updateInPedestal(worldObj, xCoord, yCoord, zCoord);
				// 仅在客户端进行粒子运算，切断服务端的无效开销
				if (!worldObj.isRemote) return;

				if (particleCooldown <= 0) {
					spawnParticles();
					particleCooldown = 10;
				}
				else particleCooldown--;
			}
			else setActive(false); // 如果物品被拿走，或者被替换成了普通物品（作为展示台），自动静默关闭
		}
		else if (!worldObj.isRemote)
			setActive(false);
	}

	private void spawnParticles()
	{
		// 降低火焰粒子数量，原来是固定的8个，现在改为随机 1~2 个，位置随机选取
		final int flameCount = worldObj.rand.nextInt(2) + 1;
		for (int i = 0; i < flameCount; i++)
		{
			final double xOff = (worldObj.rand.nextInt(3) * 0.3) + 0.2; // 0.2, 0.5, 或 0.8
			final double zOff = (worldObj.rand.nextInt(3) * 0.3) + 0.2;
			worldObj.spawnParticle("flame", xCoord + xOff, yCoord + 0.3, zCoord + zOff,
				0, 0, 0);
		}

		// 将原本的3个传送门粒子减少为1个
		final int i1 = worldObj.rand.nextInt(2) * 2 - 1;
		final int j1 = worldObj.rand.nextInt(2) * 2 - 1;
		final double d0 = xCoord + 0.5D + 0.25D * i1;
		final double d1 = yCoord + worldObj.rand.nextFloat();
		final double d2 = zCoord + 0.5D + 0.25D * j1;
		final double d3 = worldObj.rand.nextFloat() * i1;
		final double d4 = (worldObj.rand.nextFloat() - 0.5D) * 0.125D;
		final double d5 = worldObj.rand.nextFloat() * j1;
		worldObj.spawnParticle("portal", d0, d1, d2, d3, d4, d5);
	}

	public int getActivityCooldown() {
		return activityCooldown;
	}

	public void setActivityCooldown(int i) {
		activityCooldown = i;
	}

	public void decrementActivityCooldown() {
		activityCooldown--;
	}

	public ItemStack getItemStack() {
		return getStackInSlot(0);
	}

	public AxisAlignedBB getEffectBounds()
	{
		// Chunk is still loading weirdness, return an empty box just for this tick.
		return effectBounds == null ? AxisAlignedBB.getBoundingBox(0, 0, 0, 0, 0, 0) : effectBounds;
	}

	@Override
	public void readFromNBT(NBTTagCompound tag)
	{
		super.readFromNBT(tag);

		inventory = new ItemStack[getSizeInventory()];
		NBTTagList tagList = tag.getTagList("Items", 10);
		for (int i = 0; i < tagList.tagCount(); ++i)
		{
			NBTTagCompound compound = tagList.getCompoundTagAt(i);
			// NBT槽位安全读取
			int slot = compound.getByte("Slot") & 255;
			if (slot < inventory.length)
				inventory[slot] = ItemStack.loadItemStackFromNBT(compound);
		}
		setActive(tag.getBoolean("isActive"));
		activityCooldown = tag.getInteger("activityCooldown");
	}

	@Override
	public void writeToNBT(NBTTagCompound tag)
	{
		super.writeToNBT(tag);

		NBTTagList tagList = new NBTTagList();

		for (int i = 0; i < this.inventory.length; ++i)
		{
			if (this.inventory[i] == null) continue;

			NBTTagCompound compound = new NBTTagCompound();
			compound.setByte("Slot", (byte)i);
			this.inventory[i].writeToNBT(compound);
			tagList.appendTag(compound);
		}

		tag.setTag("Items", tagList);
		tag.setBoolean("isActive", getActive());
		tag.setInteger("activityCooldown", activityCooldown);
	}

	@Override
	public int getSizeInventory() {
		return inventory.length;
	}

	@Override
	public ItemStack getStackInSlot(int slot) {
		return inventory[slot];
	}

	@Override
	public ItemStack decrStackSize(int slot, int amt)
	{
		ItemStack result = inventory[slot];
		if (inventory[slot] != null)
		{
			if (amt > inventory[slot].stackSize)
				setInventorySlotContents(slot, null);
			else {
				result = inventory[slot].splitStack(amt);
				if (inventory[slot].stackSize <= 0)
					setInventorySlotContents(slot, null);
			}
		}
		return result;
	}

	@Override
	public ItemStack getStackInSlotOnClosing(int slot) {
		return inventory[slot];
	}

	@Override
	public void setInventorySlotContents(int slot, ItemStack itemStack)
	{
		inventory[slot] = itemStack;

		if (itemStack != null && itemStack.stackSize > this.getInventoryStackLimit())
			itemStack.stackSize = this.getInventoryStackLimit();

		this.markDirty();
		pe$notifyNeighbours();
	}

	@Override
	public String getInventoryName() {
		return "pe.pedestal.shortname";
	}

	@Override
	public boolean hasCustomInventoryName() {
		return false;
	}

	@Override
	public int getInventoryStackLimit() {
		return 64;
	}

	@Override
	public boolean isUseableByPlayer(EntityPlayer var1) {
		// 简化三元运算符
		return this.worldObj.getTileEntity(this.xCoord, this.yCoord, this.zCoord) == this
			&& var1.getDistanceSq(this.xCoord + 0.5D, this.yCoord + 0.5D, this.zCoord + 0.5D) <= 64.0D;
	}

	@Override
	public void openInventory() {}

	@Override
	public void closeInventory() {
		this.markDirty();
	}

	@Override
	public boolean isItemValidForSlot(int p_94041_1_, ItemStack p_94041_2_) {
		return true; // 允许放入任何物品作为展示台
	}

	@Override
	public Packet getDescriptionPacket() {
		return PacketHandler.getMCPacket(new SyncPedestalPKT(this));
	}

	public boolean getActive() {
		return isActive;
	}

	private final static double MULTIPLIER = 0.12999999523162842D;

	public void setActive(boolean newState)
	{
		// 如果尝试开启，但里面不是 ProjectE 饰品，则拒绝开启
		if (newState) {
			ItemStack stack = inventory[0];
			if (stack == null || !(stack.getItem() instanceof IPedestalItem))
				newState = false;
		}

		if (newState != isActive && worldObj != null)
		{
			if (newState)
			{
				worldObj.playSoundEffect(centeredX, centeredY, centeredZ, "projecte:item.pecharge", 1.0F, 1.0F);

				// 优化：切断服务端的无效粒子计算，仅客户端渲染
				if (worldObj.isRemote)
				{
					for (int i = 0; i < worldObj.rand.nextInt(10) + 5; ++i)
					{
						this.worldObj.spawnParticle("witchMagic", centeredX + worldObj.rand.nextGaussian() * 0.13D,
							yCoord + 1 + worldObj.rand.nextGaussian() * MULTIPLIER,
							centeredZ + worldObj.rand.nextGaussian() * MULTIPLIER,
							0.0D, 0.0D, 0.0D);
					}
				}
			}
			else
			{
				worldObj.playSoundEffect(centeredX, centeredY, centeredZ, "projecte:item.peuncharge", 1.0F, 1.0F);

				if (worldObj.isRemote)
				{
					for (int i = 0; i < worldObj.rand.nextInt(10) + 5; ++i)
					{
						this.worldObj.spawnParticle("smoke", centeredX + worldObj.rand.nextGaussian() * 0.13D,
							yCoord + 1 + worldObj.rand.nextGaussian() * MULTIPLIER,
							centeredZ + worldObj.rand.nextGaussian() * MULTIPLIER,
							0.0D, 0.0D, 0.0D);
					}
				}
			}
		}
		this.isActive = newState;
	}

	/**
	 * 解析当前对外供出的流体：槽空、物品不提供、或物品明说关闭（如冷却 -1）时返回 null。
	 * <b>不要求台座已激活</b>——只要槽里是供流饰品，台座就是源。
	 */
	private FluidStack pe$pedestalFluid()
	{
		ItemStack stack = inventory[0];
		if (stack == null || !(stack.getItem() instanceof IPedestalFluidSource source))
			return null;

		FluidStack fluid = source.getPedestalFluid(stack);
		if (fluid == null || fluid.getFluid() == null || fluid.amount <= 0)
			return null;

		return fluid;
	}

	/**
	 * 每 tick 主动把源流体 fill 进相邻 6 面的流体容器。
	 *
	 * <p>GT5U 的 {@code MTEFluidPipe} 全文没有对邻居调用过 {@code drain}——它只靠 {@code fill} 进水、
	 * 再 {@code distributeFluid()} 推出去，所以「实现 IFluidHandler 等着被抽」对裸管道永远无效，
	 * 必须由台座推进去。Mek 之类的主动 drain 消费者走的是同一套 {@code IFluidHandler}，两条路都通。</p>
	 */
	private void pe$pushToNeighbours()
	{
		if (worldObj == null || worldObj.isRemote)
			return;

		FluidStack src = pe$pedestalFluid();
		if (src == null)
			return;

		for (ForgeDirection dir : ForgeDirection.VALID_DIRECTIONS)
		{
			TileEntity te = worldObj.getTileEntity(xCoord + dir.offsetX, yCoord + dir.offsetY, zCoord + dir.offsetZ);
			if (!(te instanceof IFluidHandler target) || te == this)
				continue;

			target.fill(dir.getOpposite(), new FluidStack(src.getFluid(), PE_PUSH_MB), true);
		}
	}

	/**
	 * 槽位内容变化后通知邻居重算：GT 管道要 {@code getTankInfo(side).length > 0} 才会连上来，
	 * 而它的重连挂在 {@code onNeighborBlockChange} → {@code setCheckConnections()} 上。
	 */
	private void pe$notifyNeighbours()
	{
		if (worldObj == null || worldObj.isRemote)
			return;

		worldObj.notifyBlocksOfNeighborChange(xCoord, yCoord, zCoord, getBlockType());
	}

	/** 台座是「源」不是「槽」：往里灌永远是 0。 */
	@Override
	public int fill(ForgeDirection from, FluidStack resource, boolean doFill) {
		return 0;
	}

	@Override
	public boolean canFill(ForgeDirection from, Fluid fluid) {
		return false;
	}

	@Override
	public boolean canDrain(ForgeDirection from, Fluid fluid)
	{
		FluidStack src = pe$pedestalFluid();
		return fluid != null && src != null && src.getFluid() == fluid;
	}

	/** 无限：不扣任何存量，{@code doDrain} 两个取值返回同一个结果。 */
	@Override
	public FluidStack drain(ForgeDirection from, int maxDrain, boolean doDrain)
	{
		FluidStack src = pe$pedestalFluid();
		if (src == null)
			return null;

		return new FluidStack(src.getFluid(), Math.min(Math.max(maxDrain, 0), src.amount));
	}

	@Override
	public FluidStack drain(ForgeDirection from, FluidStack resource, boolean doDrain)
	{
		FluidStack src = pe$pedestalFluid();
		if (resource == null || src == null || !resource.isFluidEqual(src))
			return null;

		return new FluidStack(src.getFluid(), Math.min(resource.amount, src.amount));
	}

	/** 每次都新建 FluidStack —— 调用方可以随意改返回值，不能影响下一次查询。 */
	@Override
	public FluidTankInfo[] getTankInfo(ForgeDirection from)
	{
		FluidStack src = pe$pedestalFluid();
		if (src == null)
			return new FluidTankInfo[0];

		return new FluidTankInfo[] { new FluidTankInfo(new FluidStack(src.getFluid(), src.amount), src.amount) };
	}
}
