package moze_intel.projecte.integration.ae2;

import java.util.concurrent.ConcurrentLinkedQueue;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;

public final class AENetwork {
    public static SimpleNetworkWrapper channel;
    private static final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    public static void init() {
        channel = NetworkRegistry.INSTANCE.newSimpleChannel("ProjectEAE");
        channel.registerMessage(ActionHandler.class, Action.class, 0, Side.SERVER);
        channel.registerMessage(SnapshotHandler.class, Snapshot.class, 1, Side.CLIENT);
        FMLCommonHandler.instance().bus().register(new AENetwork());
    }
    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        for (int i = 0; i < 1024; i++) { Runnable task = tasks.poll(); if (task == null) break; task.run(); }
    }
    public static final class Action implements IMessage {
        int window, action, index, version; String text = "";
        public Action() {}
        public Action(int window, int action, int index, int version, String text) {
            this.window = window; this.action = action; this.index = index; this.version = version; this.text = text;
        }
        public void fromBytes(ByteBuf buf) { window = buf.readInt(); action = buf.readInt(); index = buf.readInt(); version = buf.readInt(); text = ByteBufUtils.readUTF8String(buf); }
        public void toBytes(ByteBuf buf) { buf.writeInt(window); buf.writeInt(action); buf.writeInt(index); buf.writeInt(version); ByteBufUtils.writeUTF8String(buf, text); }
    }
    public static final class ActionHandler implements IMessageHandler<Action, IMessage> {
        public IMessage onMessage(final Action message, MessageContext context) {
            final EntityPlayerMP player = context.getServerHandler().playerEntity;
            tasks.add(() -> {
                if (player.openContainer == null || player.openContainer.windowId != message.window
                        || !player.openContainer.canInteractWith(player)) return;
                if (player.openContainer instanceof TerminalContainer) ((TerminalContainer) player.openContainer)
                        .action(message.action, message.index, message.version, message.text);
                else if (player.openContainer instanceof PagedContainer && message.action == 1)
                    ((PagedContainer) player.openContainer).changePage(Integer.signum(message.index));
            });
            return null;
        }
    }
    public static final class Snapshot implements IMessage {
        NBTTagCompound data;
        public Snapshot() {}
        public Snapshot(NBTTagCompound data) { this.data = data; }
        public void fromBytes(ByteBuf buf) { data = ByteBufUtils.readTag(buf); }
        public void toBytes(ByteBuf buf) { ByteBufUtils.writeTag(buf, data); }
    }
    public static final class SnapshotHandler implements IMessageHandler<Snapshot, IMessage> {
        public IMessage onMessage(Snapshot message, MessageContext context) {
            ClientAENetwork.enqueue(message.data);
            return null;
        }
    }
}
