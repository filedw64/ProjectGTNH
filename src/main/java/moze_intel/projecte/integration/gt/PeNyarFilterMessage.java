package moze_intel.projecte.integration.gt;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/**
 * <b>Client to server: one edit of the frequency's whitelist page, or a request for its contents.</b> The payload is the
 * sender block's coordinates, the frequency, which page (items or fluids), which cell of the 3x3 and - for one of the four
 * operations - a {@code long} retention number.
 *
 * <p><b>Why a message of its own.</b> {@code RoleMessage} carries one {@code int} next to a role index and an operation,
 * and a page here needs a page, a cell, a frequency and a {@code long}: the retention of a fluid cell is measured in mB and
 * a bucket count overflows an {@code int} on the way to a storage bus. The four fields also have to be checked together -
 * a legal cell on an illegal page is still an illegal edit - so they travel together.</p>
 *
 * <p><b>What is not on the wire: the mark itself.</b> Recording a cell means "this type", not "this stack": the server reads
 * {@code player.inventory.getItemStack()} and resolves it exactly as the wireless filter page does, through
 * {@link PeWirelessFilter#pe$fluidForMarker(net.minecraft.item.ItemStack)} for the fluid page and by copying the stack for
 * the item page. A null cursor is the clear gesture, which is why {@link #PE_OP_CLEAR} exists as well: it is the same
 * thing said explicitly, for the page's right-click. Every write goes through
 * {@link PEGTHatchNyarFilterContainer#pe$applyMark(byte, int, net.minecraft.item.ItemStack)}, which is the one function
 * that calls {@link PeNyarFilter#pe$item(int, net.minecraft.item.ItemStack)} and {@link PeNyarFilter#pe$fluid(int,
 * net.minecraftforge.fluids.FluidStack)} - so the page, this message and any future gesture cannot disagree about a
 * cell.</p>
 *
 * <p><b>The server trusts nothing.</b> {@link Handler} resolves <b>the page the player actually has open</b> through
 * {@link PEGTHatchNetwork#pe$nyarPage(net.minecraft.entity.player.EntityPlayerMP, int, int, int, int, int)} - this player's open
 * container, at these coordinates, on this frequency, still interacting - re-checks every field, and runs the write on the
 * server thread ({@link PEGTHatchNetwork#pe$tasks}), never on the netty thread. Every answer is the whole page back
 * ({@link PEGTHatchNetwork.NyarPanelMessage}), so a value the server clamped or refused is corrected by the answer and
 * never by a client-side guess.</p>
 */
public final class PeNyarFilterMessage implements IMessage {

    /** Asks for the page's contents and changes nothing. The answer is a {@link PEGTHatchNetwork.NyarPanelMessage}. */
    public static final byte PE_OP_REQUEST = 0;
    /** Records whatever the player's cursor holds into that cell, or clears the cell when the cursor is empty. */
    public static final byte PE_OP_MARK = 1;
    /** Clears that cell, whatever the cursor holds. */
    public static final byte PE_OP_CLEAR = 2;
    /** Stores {@link #value} as that cell's retention; the server clamps it into {@code [0, PE_KEEP_MAX]}. */
    public static final byte PE_OP_KEEP = 3;

    /**
     * The largest retention this page accepts, in items or mB. Only a sanity bound: the page's own number field holds ten
     * digits, so a hand-made packet cannot store a value the player then cannot type back over.
     */
    public static final long PE_KEEP_MAX = 2147483647L;

    private int x;
    private int y;
    private int z;
    /** The frequency whose whitelist this edit belongs to; the page opened on it, and a mismatch changes nothing. */
    private int freq;
    private byte op;
    /** {@link PEGTHatchNyarFilterContainer#PE_PAGE_ITEMS} or {@code PE_PAGE_FLUIDS}. */
    private byte page;
    private int cell;
    /** Only meaningful for {@link #PE_OP_KEEP}; every other operation ignores it. */
    private long value;

    public PeNyarFilterMessage() {}

    private int window;
    private long session;

    static void send(PEGTHatchNyarFilterContainer c, byte op, byte page, int cell, long value) {
        if (PEGTHatchNetwork.pe$channel == null || (op != PE_OP_REQUEST && c.session == 0)) return;
        PeNyarFilterMessage m = new PeNyarFilterMessage();
        m.x = c.x(); m.y = c.y(); m.z = c.z(); m.window = c.windowId; m.session = c.session;
        m.freq = c.session == 0 ? 0 : c.pe$freq();
        m.op = op; m.page = page; m.cell = cell; m.value = value;
        PEGTHatchNetwork.pe$channel.sendToServer(m);
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        if (buf.readableBytes() != 39) {
            op = -1;
            return;
        }
        window = buf.readInt();
        session = buf.readLong();
        x = buf.readInt();
        y = buf.readInt();
        z = buf.readInt();
        freq = buf.readInt();
        op = buf.readByte();
        page = buf.readByte();
        cell = buf.readByte();
        value = buf.readLong();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(window);
        buf.writeLong(session);
        buf.writeInt(x);
        buf.writeInt(y);
        buf.writeInt(z);
        buf.writeInt(freq);
        buf.writeByte(op);
        buf.writeByte(page);
        buf.writeByte(cell);
        buf.writeLong(value);
    }

    /**
     * The server half. Field validation on the netty thread (pure numbers, no world access), then the resolution and the
     * write queued for the server thread - exactly the split {@code RoleHandler} makes with
     * {@link PEGTHatchNetwork#pe$tasks}.
     */
    public static final class Handler implements IMessageHandler<PeNyarFilterMessage, IMessage> {

        @Override
        public IMessage onMessage(PeNyarFilterMessage message, MessageContext ctx) {
            if (!ctx.side.isServer()) return null;
            // The page is one of exactly two, the cell one of exactly nine, and the frequency one a pool can be keyed by:
            // anything else is a hand-made packet.
            if (message.page != PEGTHatchNyarFilterContainer.PE_PAGE_ITEMS
                && message.page != PEGTHatchNyarFilterContainer.PE_PAGE_FLUIDS) {
                return null;
            }
            if (message.cell < 0 || message.cell >= PEGTHatchNetwork.PE_NYAR_CELLS) return null;
            // A write names the frequency it edits, and a request may name none: the client's copy of the block's NBT can be
            // one packet older than the window, and a page that refused to be read would show nine empty cells forever.
            // {@link PEGTHatchNetwork#pe$nyarPage} treats "below the floor" as "the page's own" for exactly that reason.
            if (message.freq < 0 || message.freq > PeNyarNet.PE_MAX_FREQ) return null;
            if (message.op != PE_OP_REQUEST && message.op != PE_OP_MARK && message.op != PE_OP_CLEAR
                && message.op != PE_OP_KEEP) {
                return null;
            }
            PEGTHatchNetwork.pe$tasks.add(() -> {
                final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
                final PEGTHatchNyarFilterContainer page = PEGTHatchNetwork
                    .pe$nyarPage(player, message.x, message.y, message.z, message.freq, message.window);
                if (page == null) return;
                boolean opening = message.op == PE_OP_REQUEST && message.freq == 0 && message.session == 0;
                if (!opening && (message.freq != page.pe$freq() || message.session != page.session)) return;
                switch (message.op) {
                    case PE_OP_MARK:
                        page.pe$applyMark(message.page, message.cell, player.inventory.getItemStack());
                        break;
                    case PE_OP_CLEAR:
                        page.pe$applyMark(message.page, message.cell, null);
                        break;
                    case PE_OP_KEEP:
                        page.pe$setKeep(message.page, message.cell, message.value);
                        break;
                    default:
                        // A request writes nothing; it only falls through to the answer below.
                        break;
                }
                // Every operation is answered with the whole page, including the request: the retentions are longs and
                // travel in that message, so the page is never patched locally.
                PEGTHatchNetwork.NyarPanelMessage answer = PEGTHatchNetwork.pe$nyarPanel(
                    page.x(), page.y(), page.z(), page.pe$freq(), page.host().pe$nyarActive(), true);
                answer.window = page.windowId;
                answer.session = page.session;
                PEGTHatchNetwork.pe$sendNyarPanel(player, answer);
            });
            return null;
        }
    }

    /**
     * Resolves one cursor stack into the fluid it marks, or {@code null}: the one function that decides what counts as a
     * fluid marker, so the page and this message cannot give two answers about the same stack.
     */
    static FluidStack pe$fluidOf(ItemStack stack) {
        return stack == null || stack.getItem() == null ? null : PeWirelessFilter.pe$fluidForMarker(stack);
    }
}
