package moze_intel.projecte.events;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.InputEvent.KeyInputEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentTranslation;
import moze_intel.projecte.gameObjs.gui.GUIGemConfig;
import moze_intel.projecte.gameObjs.gui.GUIMercurialShape;
import moze_intel.projecte.gameObjs.gui.GUITimeWatch;
import moze_intel.projecte.gameObjs.items.MercurialEye;
import moze_intel.projecte.gameObjs.items.TimeWatch;
import moze_intel.projecte.gameObjs.items.armor.GemArmorBase;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchBindings;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.KeyPressPKT;
import moze_intel.projecte.utils.ClientKeyHelper;
import moze_intel.projecte.utils.PEKeybind;
import moze_intel.projecte.utils.ToolSetting;

import java.util.Map;

@SideOnly(Side.CLIENT)
public class KeyPressEvent
{
	@SubscribeEvent
	public void keyPress(KeyInputEvent event) {
		// 避免高频事件下的重复哈希查找开销
		for (Map.Entry<KeyBinding, PEKeybind> entry : ClientKeyHelper.mcToPe.entrySet()) {
			if (entry.getKey().isPressed()) {
				// 宝石套装设置面板只在客户端打开，改值走 GemConfigPKT，没必要再发一个空操作包
				if (entry.getValue() == PEKeybind.ARMOR_CONFIG) {
					openGemConfig();
					continue;
				}
				// MercurialEye 的菜单仅在客户端打开，无需额外发送一个空操作包。
				if (entry.getValue() != PEKeybind.EXTRA_FUNCTION || !openMercurialGui()) {
					PacketHandler.sendToServer(new KeyPressPKT(entry.getValue()));
				}
				// 怀表的 G：切模式在服务端做，面板在客户端开——两边算的是同一页（见 openTimeWatchGui）
				if (entry.getValue() == PEKeybind.MODE) openTimeWatchGui();
			}
		}
	}

	/**
	 * 按 G 时把怀表面板翻到<b>下一个模式</b>那一页。
	 * <p>
	 * 服务端那一步要一个来回，所以这里按同一个公式先算：{@code changeMode} 就是
	 * {@code (damage + 1) % 4}，本地与服务端必然算出同一页，面板不会先闪一下旧页。
	 * <p>
	 * 面板已经开着时不重开（{@code currentScreen != null}）：那种情况由 {@code GUITimeWatch.keyTyped}
	 * 自己认 G 键翻页，重开反而会把正在编辑的倍率框丢掉。
	 */
	private void openTimeWatchGui() {
		Minecraft mc = Minecraft.getMinecraft();
		if (mc.thePlayer == null || mc.currentScreen != null) return;

		ItemStack held = mc.thePlayer.getHeldItem();
		if (held == null || !(held.getItem() instanceof TimeWatch)) return;

		mc.displayGuiScreen(new GUITimeWatch((held.getItemDamage() + 1) % TimeWatchBindings.MODE_COUNT));
	}

	/**
	 * 打开宝石套装设置面板。面板里用页签切换四件套装 + 一个「手持物品」页签，所以穿着任意一件、
	 * 或者手上拿着可调物品（{@link ToolSetting#isSupported}：钉头锤 / 拳剑 / 奥法指环……）就开得出来；
	 * 每帧现读对应护甲槽与手持物品的 NBT，点按钮只发包。
	 */
	private boolean openGemConfig() {
		Minecraft mc = Minecraft.getMinecraft();
		if (mc.thePlayer == null || mc.currentScreen != null) return false;

		if (!GemArmorBase.hasAnyPiece(mc.thePlayer) && !ToolSetting.isSupported(mc.thePlayer.getHeldItem())) {
			mc.thePlayer.addChatMessage(new ChatComponentTranslation("pe.gem.config.no_boots"));
			return false;
		}

		mc.displayGuiScreen(new GUIGemConfig());
		return true;
	}

	/**
	 * 手持墨丘利之眼按下 EXTRA_FUNCTION 时打开形状/目标方块轮盘 GUI。
	 * 形状取自物品的 getBuildShape（与建造逻辑同源，无 NBT 时为 CUBE），目标方块从 NBT 还原，缺失时为 null。
	 */
	private boolean openMercurialGui() {
		Minecraft mc = Minecraft.getMinecraft();
		if (mc.thePlayer == null || mc.currentScreen != null) return false;
		// 潜行是重置选区，交给服务端处理
		if (mc.thePlayer.isSneaking()) return false;

		ItemStack held = mc.thePlayer.getHeldItem();
		if (held == null || !(held.getItem() instanceof MercurialEye)) return false;

		MercurialEye eye = (MercurialEye) held.getItem();
		// 形状以物品自身的判定为准：无 NBT / 越界时 getBuildShape 返回 CUBE，
		// 直读 NBT 会得到 0(LINE)，并在 GUIMercurialShape 回发 MercurialShapePKT 时把形状静默改掉
		byte shapeOrdinal = (byte) eye.getBuildShape(held).ordinal();

		ItemStack targetItem = null;
		NBTTagCompound nbt = held.getTagCompound();
		if (nbt != null && nbt.hasKey("TargetItem"))
			targetItem = ItemStack.loadItemStackFromNBT(nbt.getCompoundTag("TargetItem"));

		mc.displayGuiScreen(new GUIMercurialShape(shapeOrdinal, targetItem));
		return true;
	}
}
