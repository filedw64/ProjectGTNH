package moze_intel.projecte.integration.gt;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/**
 * <b>Client to server: one ghost cell of the target filter page, dragged in from NEI.</b> The payload is the sender block's
 * coordinates, which target of it, which page (items or fluids), which cell of the 3x3, and the stack. It is the second
 * message of this mod that carries an {@link ItemStack} - the first is {@link PeNeiGhostDishMessage} - and it exists for
 * the same reason: the identity of what the player dropped is the stack's item and NBT, which no {@code int} of
 * {@code RoleMessage} can encode.
 *
 * <p><b>Why a message instead of the existing click path.</b> The page records a cell from the player's <em>cursor</em>
 * ({@code PEGTHatchWirelessFilterContainer#pe$applyCell}), and an NEI drag never puts the stack there - the cursor stays
 * {@code null} for the whole gesture, so that path reads "hand empty" and clears the cell. The stack therefore has to
 * travel in a packet, and it travels only when NEI is present: without it no sender of this message exists.</p>
 *
 * <p><b>Both gestures land in one function.</b> The handler below ends at
 * {@code PEGTHatchWirelessFilterContainer#pe$applyMark(byte, int, ItemStack)}, which is the same entry the mouse click
 * takes ({@code pe$applyCell} reads the cursor and calls it), and that entry does the writing through
 * {@code PeWirelessFilter#pe$mark(byte, int, ItemStack)}. There is no second parser here: a stack this message cannot
 * resolve as a fluid writes nothing at all, exactly as an unresolvable cursor stack does.</p>
 *
 * <p><b>This message never clears a cell.</b> A {@code null} stack, a stack of size zero and an item-less stack are all
 * dropped on the floor by the handler below - clearing stays where it was, on an empty-cursor click. A {@code null} stack
 * reaching the decoder is treated the same way rather than as "empty this cell", which is the opposite of
 * {@link PeNeiGhostDishMessage}'s contract and is deliberate: two gestures, two meanings.</p>
 *
 * <p><b>The two pages take different stacks and are never mixed.</b> The fluid page records whatever
 * {@link PeWirelessFilter#pe$fluidForMarker(ItemStack)} resolves - a <b>FluidDisplay</b> (GT's {@code ItemList.Display_Fluid},
 * the very stack NEI's fluid page drags out), an AE2FC fluid packet, an {@code IFluidContainerItem} or a GT/IC2 filled cell -
 * and the item page records anything except one; a drop that does not match the page it landed on writes nothing, on either
 * side of the wire. Which of the two a stack is, is answered by that one function.</p>
 *
 * <p><b>The server trusts nothing here.</b> The handler resolves <b>the page the player actually has open</b> through
 * {@link PEGTHatchNetwork#pe$filterPage(net.minecraft.entity.player.EntityPlayerMP, int, int, int)} - this player's open
 * container, at these coordinates, still interacting - then checks it edits the target the message names, then writes one
 * cell through the same function the mouse click uses. Every step is re-checked inside {@link PeWirelessFilter}, and all of
 * it runs on the server thread ({@link PEGTHatchNetwork#pe$tasks}), never on the netty thread.</p>
 */
public final class PeNeiFilterDropMessage implements IMessage {

    private int x;
    private int y;
    private int z;
    /** Which of the sender's bound targets this page edits. */
    private int targetIndex;
    /** {@link PEGTHatchWirelessFilterContainer#PE_PAGE_ITEMS} or {@code PE_PAGE_FLUIDS}. */
    private byte page;
    /** 0..{@link PeWirelessFilter#PE_CELLS}-1: the cell's position in the 3x3 (the same index the page hits by rectangle). */
    private int cell;
    /** The mark to record. Never {@code null} from a legitimate sender; a null one changes nothing. */
    private ItemStack stack;

    public PeNeiFilterDropMessage() {}

    PeNeiFilterDropMessage(int x, int y, int z, int targetIndex, byte page, int cell, ItemStack stack) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.targetIndex = targetIndex;
        this.page = page;
        this.cell = cell;
        // Copied on the way out so a later mutation of the dragged stack cannot change a message that is already queued.
        this.stack = stack == null ? null : stack.copy();
    }

    /**
     * Sends one filter cell. Silently does nothing while the channel is not up yet, the shape every other sender of this
     * mod follows: a message is an optimisation of a gesture the page also accepts by hand, never the only path.
     */
    public static void pe$send(int x, int y, int z, int targetIndex, byte page, int cell, ItemStack stack) {
        if (PEGTHatchNetwork.pe$channel == null) return;
        PEGTHatchNetwork.pe$channel
            .sendToServer(new PeNeiFilterDropMessage(x, y, z, targetIndex, page, cell, stack));
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        x = buf.readInt();
        y = buf.readInt();
        z = buf.readInt();
        targetIndex = buf.readByte();
        page = buf.readByte();
        cell = buf.readByte();
        stack = ByteBufUtils.readItemStack(buf);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(x);
        buf.writeInt(y);
        buf.writeInt(z);
        buf.writeByte(targetIndex);
        buf.writeByte(page);
        buf.writeByte(cell);
        ByteBufUtils.writeItemStack(buf, stack);
    }

    /**
     * The server half: validate the payload on the netty thread (pure fields, no world access), then queue the resolution and
     * the write for the server thread, exactly as {@code RoleHandler} does with {@link PEGTHatchNetwork#pe$tasks}.
     */
    public static final class Handler implements IMessageHandler<PeNeiFilterDropMessage, IMessage> {

        @Override
        public IMessage onMessage(PeNeiFilterDropMessage message, MessageContext ctx) {
            if (!ctx.side.isServer()) return null;
            final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) return null;
            // A dropped stack that is absent, empty or item-less writes nothing at all: this message is not the clear
            // gesture (that one is an empty-cursor click, PEGTHatchWirelessFilterContainer#pe$applyCell).
            final ItemStack dropped = message.stack;
            if (dropped == null || dropped.stackSize <= 0 || dropped.getItem() == null) return null;
            // The page is one of exactly two, and the cell one of exactly nine: anything else is a hand-made packet.
            if (message.page != PEGTHatchWirelessFilterContainer.PE_PAGE_ITEMS
                && message.page != PEGTHatchWirelessFilterContainer.PE_PAGE_FLUIDS) {
                return null;
            }
            if (message.cell < 0 || message.cell >= PeWirelessFilter.PE_CELLS) return null;
            // The page has to match the kind of stack: the fluid page takes whatever PeWirelessFilter#pe$fluidForMarker
            // resolves (a FluidDisplay, an AE2FC fluid packet, an IFluidContainerItem, a GT/IC2 cell) and the item page
            // takes anything but one. A cross-page drop writes nothing, here as well as in the page - the server does not
            // take the sender's word for which page it was on.
            final boolean fluid = PeWirelessFilter.pe$fluidForMarker(dropped) != null;
            if ((message.page == PEGTHatchWirelessFilterContainer.PE_PAGE_FLUIDS) != fluid) return null;
            // The stack is copied once more here so the compound the filter stores cannot alias the one the decoder built
            // for a message that is about to go out of scope.
            final ItemStack mark = dropped.copy();
            final byte channel = message.page == PEGTHatchWirelessFilterContainer.PE_PAGE_FLUIDS
                ? PeWirelessFilter.PE_CHANNEL_FLUIDS : PeWirelessFilter.PE_CHANNEL_ITEMS;
            final int cell = message.cell;
            PEGTHatchNetwork.pe$tasks.add(() -> {
                // The container the player actually has open, resolved by the one helper that knows what "this page" means
                // (PEGTHatchNetwork#pe$filterPage). It replaces pe$host here for the reason it replaces it for the click
                // ops: the page is opened on the <em>sending</em> block while the player stands at the target, so an
                // 8-block test around the coordinates would drop every drop made from a distance.
                final PEGTHatchWirelessFilterContainer page = PEGTHatchNetwork.pe$filterPage(
                    player,
                    message.x,
                    message.y,
                    message.z);
                if (page == null || page.target() != message.targetIndex) return;
                // The one write function the mouse click also ends at; it answers false for a stack it cannot resolve,
                // which is this message's "write nothing" as well.
                page.pe$applyMark(channel, cell, mark);
            });
            return null;
        }
    }
}
