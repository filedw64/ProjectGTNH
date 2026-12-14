package moze_intel.projecte.integration.ae2;

import java.util.concurrent.ConcurrentLinkedQueue;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.NBTTagCompound;

@SideOnly(Side.CLIENT)
public final class ClientAENetwork {
    private static final ConcurrentLinkedQueue<NBTTagCompound> snapshots = new ConcurrentLinkedQueue<>();
    private static boolean registered;
    public static void init() {
        if (!registered) { FMLCommonHandler.instance().bus().register(new ClientAENetwork()); registered = true; }
    }
    public static void enqueue(NBTTagCompound data) { snapshots.add(data); }
    @SubscribeEvent public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        NBTTagCompound data;
        while ((data = snapshots.poll()) != null) {
            net.minecraft.entity.player.EntityPlayer player = Minecraft.getMinecraft().thePlayer;
            if (player != null && player.openContainer instanceof TerminalContainer
                    && player.openContainer.windowId == data.getInteger("window")) {
                ((TerminalContainer) player.openContainer).clientSnapshot = data;
            }
        }
    }
}
