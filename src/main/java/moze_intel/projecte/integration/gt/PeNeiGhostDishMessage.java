package moze_intel.projecte.integration.gt;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/**
 * <b>Client to server: one ghost culture dish of role 62, dragged in from NEI.</b> The payload is the block's coordinates,
 * the slot and the stack, and it is the <b>only</b> message of this mod that carries an {@link ItemStack} - which is the
 * whole reason it exists.
 *
 * <p><b>Why no existing message could carry this.</b> {@code RoleMessage} (and every operation of the role panel with it)
 * puts one {@code int} next to an operation code; the dish a Bacterial Vat matches is identified by the <em>culture in the
 * stack's NBT</em> ({@code BioItemList#getPetriDish} builds a dish as {@code vanillaBioLabParts} plus a culture tag), so the
 * thing to transmit is a stack and not a number. Nor can the block read it off the player: an NEI drag is a phantom copy
 * that is usually not in the player's inventory at all, so {@code pe$moveCultureDish}'s "copy what the hand holds" is the
 * wrong source ({@code MTEHatchProjectEBase.java:4566}).</p>
 *
 * <p><b>The server trusts nothing here.</b> This handler only resolves the block through
 * {@link PEGTHatchNetwork#pe$host(EntityPlayerMP, int, int, int)} - the same resolver every other message uses, i.e. loaded
 * chunk, player within 64 blocks squared and a tile that really is an {@link MTEHatchProjectEBase} - and then queues
 * {@link MTEHatchProjectEBase#pe$recordCultureDish(int, ItemStack)} on the server thread, which re-checks the role, the
 * slot range and the dish gate itself. Nothing is written from the netty thread, and nothing the client sends is believed
 * beyond "the player pointed at these coordinates with this stack in hand".</p>
 *
 * <p><b>A {@code null} stack means "clear this slot".</b> {@code ByteBufUtils} writes a null stack as a absent-entry
 * marker and reads it back as {@code null}, so the same message sets a slot and empties it; that is one operation with two
 * outcomes rather than two messages, and it matches the right click of the panel, which clears without a payload. A clear
 * never hands anything back, because nothing was ever taken (a ghost slot records a copy).</p>
 */
public final class PeNeiGhostDishMessage implements IMessage {

    private int x;
    private int y;
    private int z;
    private int slot;
    /** The dish to record, or {@code null} to clear the slot. */
    private ItemStack stack;

    public PeNeiGhostDishMessage() {}

    PeNeiGhostDishMessage(int x, int y, int z, int slot, ItemStack stack) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.slot = slot;
        // Copied on the way out so a later mutation of the dragged stack cannot change a message that is already queued.
        this.stack = stack == null ? null : stack.copy();
    }

    /**
     * Sends one ghost-slot record. Silently does nothing while the channel is not up yet, the shape every other sender of
     * this mod follows: a message is an optimisation of a click that the block also accepts by hand, never the only path.
     */
    public static void pe$send(int x, int y, int z, int slot, ItemStack stack) {
        if (PEGTHatchNetwork.pe$channel == null) return;
        PEGTHatchNetwork.pe$channel.sendToServer(new PeNeiGhostDishMessage(x, y, z, slot, stack));
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        x = buf.readInt();
        y = buf.readInt();
        z = buf.readInt();
        slot = buf.readByte();
        stack = ByteBufUtils.readItemStack(buf);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(x);
        buf.writeInt(y);
        buf.writeInt(z);
        buf.writeByte(slot);
        ByteBufUtils.writeItemStack(buf, stack);
    }

    /**
     * The server half: resolve the block on the netty thread (cheap and safe - it only reads the world reference), then
     * queue the write for the server thread, exactly as {@code RoleHandler} does with {@link PEGTHatchNetwork#pe$tasks}.
     */
    public static final class Handler implements IMessageHandler<PeNeiGhostDishMessage, IMessage> {

        @Override
        public IMessage onMessage(PeNeiGhostDishMessage message, MessageContext ctx) {
            if (!ctx.side.isServer()) return null;
            final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) return null;
            // The stack is copied once more here so the compound the block stores cannot alias the one the decoder built
            // for a message that is about to go out of scope.
            final ItemStack dish = message.stack == null ? null : message.stack.copy();
            final int slot = message.slot;
            PEGTHatchNetwork.pe$tasks.add(() -> {
                final MTEHatchProjectEBase host = PEGTHatchNetwork.pe$host(player, message.x, message.y, message.z);
                if (host == null) return;
                // The block owns every rule that matters (role registered, slot in range, must be a dish) and answers
                // whether anything changed; a refusal is silent here for the same reason a refused click is - the panel
                // prints the state, and the block's own diagnostics are the ones worth reading.
                host.pe$recordCultureDish(slot, dish);
            });
            return null;
        }
    }
}
