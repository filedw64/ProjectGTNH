package moze_intel.projecte.integration.gt;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** One NEI sample addressed to a slot on the exact stocking view that accepted it. */
public final class PeStockingDropMessage implements IMessage {

    private int window;
    private int view;
    private boolean fluid;
    private int cell;
    private ItemStack sample;

    public PeStockingDropMessage() {}

    PeStockingDropMessage(int window, int view, boolean fluid, int cell, ItemStack sample) {
        this.window = window;
        this.view = view;
        this.fluid = fluid;
        this.cell = cell;
        this.sample = copySample(sample);
    }

    static ItemStack copySample(ItemStack source) {
        if (source == null || source.getItem() == null || source.stackSize < 0) return null;
        // GT's NEI fluid display may be a zero-size stack. Stocking records the sample's identity only.
        final ItemStack sample = source.copy();
        sample.stackSize = 1;
        return sample;
    }

    static boolean send(PEGTHatchPatternContainer container, boolean fluid, int cell, ItemStack sample) {
        if (PEGTHatchNetwork.pe$channel == null || !container.pe$inputViewReady()) return false;
        PEGTHatchNetwork.pe$channel.sendToServer(
            new PeStockingDropMessage(container.windowId, container.pe$inputView(), fluid, cell, sample));
        return true;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        window = buf.readInt();
        view = buf.readInt();
        fluid = buf.readBoolean();
        cell = buf.readUnsignedByte();
        sample = ByteBufUtils.readItemStack(buf);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(window);
        buf.writeInt(view);
        buf.writeBoolean(fluid);
        buf.writeByte(cell);
        ByteBufUtils.writeItemStack(buf, sample);
    }

    public static final class Handler implements IMessageHandler<PeStockingDropMessage, IMessage> {

        @Override
        public IMessage onMessage(PeStockingDropMessage message, MessageContext context) {
            if (!context.side.isServer()) return null;
            final EntityPlayerMP player = context.getServerHandler().playerEntity;
            if (player != null) PEGTHatchNetwork.pe$tasks.add(() -> {
                final PEGTHatchPatternContainer container = PEGTHatchNetwork.pe$inputWindow(player, message.window,
                    message.view);
                if (container != null) container.pe$applyStockingDrop(message.fluid, message.cell, message.sample);
            });
            return null;
        }
    }
}
