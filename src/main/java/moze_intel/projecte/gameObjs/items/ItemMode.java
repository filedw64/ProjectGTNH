package moze_intel.projecte.gameObjs.items;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import moze_intel.projecte.api.item.IModeChanger;
import moze_intel.projecte.api.item.IModeSelectable;

import java.util.List;

public abstract class ItemMode extends ItemCharge implements IModeChanger, IModeSelectable
{
	private final byte numModes;
	private final String[] modes;

	public ItemMode(String unlocalName, byte numCharge, String[] modeDescrp)
	{
		super(unlocalName, numCharge);
		this.numModes = (byte) modeDescrp.length;
		this.modes = modeDescrp;
	}

	public byte getMode(ItemStack stack)
	{
		// NBT 还没建时回答 0，而不是让 stackTagCompound 为 null 直接 NPE。
		// 触发场景：新造出来还没切过模式的物品（墨丘利之眼首切模式就会走到这里），
		// 以及服务端在处理切换模式的网络包时读它 —— 那条路径上抛异常会被 FML
		// 当成握手期致命错误直接踢掉连接（"A fatal error has occurred during the network handshake"）。
		if (stack.stackTagCompound == null)
			return 0;

		return stack.stackTagCompound.getByte("Mode");
	}

	public String getModeDescription(ItemStack stack)
	{
		byte mode = getMode(stack);
		return mode >= 0 && mode < modes.length ? modes[mode] : modes[0];
	}

	// ==================== 点名选模式（IModeSelectable） ====================
	// 四个方法都只读/只写同一个 "Mode" 键，与上面的 getMode 同源；面板每帧都会查一遍，所以不能抛异常。

	@Override
	public int getSelectableModeCount(ItemStack stack)
	{
		return numModes;
	}

	/** 与 {@link #getMode} 同源，但 NBT 还没建时回答 0 而不是 NPE（新造出来还没切过模式的物品就是这种状态）。 */
	@Override
	public int getSelectableMode(ItemStack stack)
	{
		if (stack.stackTagCompound == null)
			return 0;

		return stack.stackTagCompound.getByte("Mode");
	}

	@Override
	public String getSelectableModeName(ItemStack stack, int index)
	{
		return index >= 0 && index < modes.length ? modes[index] : "";
	}

	@Override
	public void setSelectableMode(EntityPlayer player, ItemStack stack, int index)
	{
		if (numModes <= 0)
			return;

		final int clamped = Math.max(0, Math.min(numModes - 1, index));

		if (stack.stackTagCompound == null)
			stack.stackTagCompound = new NBTTagCompound();

		stack.stackTagCompound.setByte("Mode", (byte) clamped);
	}

	protected void changeMode(ItemStack stack)
	{
		// 写路径同样要建 NBT：setSelectedMode 那条已经建了，这条（键盘切换模式，
		// KeyPressPKT → changeMode）漏了 —— 新造出来还没切过模式的物品首切必 NPE，
		// 而它发生在网络包处理线程里，FML 会直接掐断连接。
		if (stack.stackTagCompound == null)
			stack.stackTagCompound = new NBTTagCompound();

		byte newMode = (byte) (getMode(stack) + 1);
		stack.stackTagCompound.setByte("Mode", (byte) (newMode > numModes - 1 ? 0 : newMode));
	}

	@Override
	public void changeMode(EntityPlayer player, ItemStack stack)
	{
		if (numModes == 0)
		{
			return;
		}
		changeMode(stack);
		player.addChatComponentMessage(new ChatComponentTranslation("pe.item.mode_switch", modes[getMode(stack)]));
	}

	@Override
	@SideOnly(Side.CLIENT)
	public void addInformation(ItemStack stack, EntityPlayer player, List<String> list, boolean par4)
	{
		if (stack.hasTagCompound() && this.numModes > 0)
		{
			list.add(StatCollector.translateToLocal("pe.item.mode") + ": " + EnumChatFormatting.AQUA + getModeDescription(stack));
		}
	}
}
