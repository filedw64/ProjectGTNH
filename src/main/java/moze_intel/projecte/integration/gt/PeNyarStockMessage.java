package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** Window-bound request and response. The client sends no stacks, quantities or anchor coordinates. */
public final class PeNyarStockMessage implements IMessage {
    static final int REFRESH = 0, PAGE = 1, REFLOW = 2;
    private int window, frequency, x, y, z, sequence, operation, page;
    private long session;
    private boolean fluids;
    boolean valid;

    public PeNyarStockMessage() {}

    static void request(PEGTHatchNyarFilterContainer c, int operation, boolean fluids, int page) {
        if (PEGTHatchNetwork.pe$channel == null || c.session == 0) return;
        PeNyarStockMessage m = new PeNyarStockMessage();
        m.window = c.windowId;
        m.session = c.session;
        m.frequency = c.pe$freq();
        m.x = c.x(); m.y = c.y(); m.z = c.z();
        m.sequence = ++c.stockSequence;
        m.operation = operation; m.fluids = fluids; m.page = page;
        PEGTHatchNetwork.pe$channel.sendToServer(m);
    }

    @Override public void toBytes(ByteBuf b) {
        b.writeInt(window).writeLong(session).writeInt(frequency).writeInt(x).writeInt(y).writeInt(z)
            .writeInt(sequence).writeByte(operation).writeBoolean(fluids).writeInt(page);
    }

    @Override public void fromBytes(ByteBuf b) {
        if (b.readableBytes() != 38) return;
        window = b.readInt(); session = b.readLong(); frequency = b.readInt();
        x = b.readInt(); y = b.readInt(); z = b.readInt(); sequence = b.readInt();
        operation = b.readUnsignedByte(); int kind = b.readUnsignedByte(); fluids = kind == 1; page = b.readInt();
        valid = sequence > 0 && session != 0 && frequency >= PeNyarNet.PE_MIN_FREQ && frequency <= PeNyarNet.PE_MAX_FREQ
            && kind <= 1 && operation <= REFLOW && page >= 0;
    }

    public static final class Handler implements IMessageHandler<PeNyarStockMessage, IMessage> {
        @Override public IMessage onMessage(PeNyarStockMessage m, MessageContext ctx) {
            if (ctx.side.isServer() && m.valid) PEGTHatchNetwork.pe$tasks.add(() -> m.apply(ctx.getServerHandler().playerEntity));
            return null;
        }
    }

    private void apply(EntityPlayerMP player) {
        PEGTHatchNyarFilterContainer c = PEGTHatchNetwork.pe$nyarPage(player, x, y, z, frequency, window);
        if (c == null || c.session != session || sequence <= c.stockSequence) return;
        c.stockSequence = sequence;
        if (!c.host().pe$nyarActive()) {
            player.closeScreen();
            return;
        }
        PeNyarPool pool = c.host().pe$nyarPool();
        if (pool == null) return;
        if (operation != REFRESH && (c.stock == null || c.stock.fluids != fluids || page >= c.stock.pages())) return;
        PeNyarOperations.Result status = operation == REFLOW ? PeNyarOperations.reflow(c.host()) : PeNyarOperations.inspect(c.host());
        if (operation != PAGE) c.stock = PeNyarStock.read(pool, fluids);
        int current = Math.min(page, c.stock.pages() - 1);
        Reply result = new Reply();
        result.window = window; result.session = session; result.frequency = frequency; result.sequence = sequence;
        result.page = current; result.pages = c.stock.pages(); result.fluids = fluids;
        result.members = status.members; result.hasAnchor = status.hasAnchor; result.dim = status.dim;
        result.x = status.x; result.y = status.y; result.z = status.z;
        result.reflow = operation == REFLOW; result.items = status.movedItems; result.mb = status.movedFluids;
        result.rows = c.stock.page(current);
        PEGTHatchNetwork.pe$channel.sendTo(result, player);
    }

    public static final class Reply implements IMessage {
        int window, frequency, sequence, page, pages, members, dim, x, y, z;
        long session;
        boolean fluids, hasAnchor, reflow, valid;
        BigInteger items, mb;
        PeNyarStock.Row[] rows;

        @Override public void toBytes(ByteBuf b) {
            b.writeInt(window).writeLong(session).writeInt(frequency).writeInt(sequence).writeInt(page).writeInt(pages)
                .writeBoolean(fluids).writeInt(members).writeBoolean(hasAnchor).writeInt(dim).writeInt(x).writeInt(y)
                .writeInt(z).writeBoolean(reflow);
            writeTotal(b, items); writeTotal(b, mb);
            b.writeByte(rows.length);
            for (PeNyarStock.Row row : rows) {
                byte[] name = row.name.getBytes(StandardCharsets.UTF_8);
                byte[] key = row.translationKey.getBytes(StandardCharsets.UTF_8);
                b.writeShort(key.length).writeBytes(key);
                b.writeShort(name.length).writeBytes(name).writeInt(row.id).writeInt(row.damage);
                if (row.exactAmount.bitLength() <= Long.SIZE - 1) b.writeLong(row.exactAmount.longValue());
                else {
                    b.writeLong(0L);
                    writeTotal(b, row.exactAmount);
                }
                int prefix = Math.min(8, row.variant.length());
                b.writeByte(prefix).writeBytes(row.variant.substring(0, prefix).getBytes(StandardCharsets.US_ASCII));
            }
        }

        @Override public void fromBytes(ByteBuf b) {
            if (b.readableBytes() < 56 || b.readableBytes() > 28000) return;
            try {
                window = b.readInt(); session = b.readLong(); frequency = b.readInt(); sequence = b.readInt();
                page = b.readInt(); pages = b.readInt(); fluids = b.readBoolean(); members = b.readInt();
                hasAnchor = b.readBoolean(); dim = b.readInt(); x = b.readInt(); y = b.readInt(); z = b.readInt();
                reflow = b.readBoolean(); items = readTotal(b); mb = readTotal(b);
                if (items == null || mb == null || page < 0 || page >= pages || members < 0) return;
                int count = b.readUnsignedByte();
                if (count > PeNyarStock.ROWS) return;
                rows = new PeNyarStock.Row[count];
                for (int i = 0; i < count; i++) {
                    int keyLength = b.readUnsignedShort();
                    if (keyLength > PeNyarStock.NAME_CHARS * 4 || keyLength > b.readableBytes()) return;
                    String key = b.readSlice(keyLength).toString(StandardCharsets.UTF_8);
                    int length = b.readUnsignedShort();
                    if (length > PeNyarStock.NAME_CHARS * 4 || length > b.readableBytes()) return;
                    String name = b.readSlice(length).toString(StandardCharsets.UTF_8);
                    int id = b.readInt(), damage = b.readInt();
                    long legacyAmount = b.readLong();
                    BigInteger amount = legacyAmount == 0 ? readTotal(b) : BigInteger.valueOf(legacyAmount);
                    if (amount == null || amount.signum() <= 0) return;
                    int prefix = b.readUnsignedByte();
                    if (prefix > 8 || prefix > b.readableBytes()) return;
                    String variant = b.readSlice(prefix).toString(StandardCharsets.US_ASCII);
                    rows[i] = new PeNyarStock.Row(id, damage, variant, name, key, amount);
                }
                valid = !b.isReadable();
            } catch (IndexOutOfBoundsException truncated) {
                valid = false;
            }
        }
    }

    static void writeTotal(ByteBuf b, BigInteger n) {
        if (n.signum() < 0) throw new IllegalArgumentException("total");
        byte[] bytes = n.toByteArray();
        if (bytes.length <= 16) b.writeByte(bytes.length);
        else b.writeByte(0).writeInt(bytes.length);
        b.writeBytes(bytes);
    }

    static BigInteger readTotal(ByteBuf b) {
        if (!b.isReadable()) return null;
        int size = b.readUnsignedByte();
        if (size == 0) {
            if (b.readableBytes() < Integer.BYTES) return null;
            size = b.readInt();
            if (size <= 16) return null;
        } else if (size > 16) return null;
        if (size > 2048 || size > b.readableBytes()) return null;
        byte[] bytes = new byte[size];
        b.readBytes(bytes);
        return new BigInteger(1, bytes);
    }

    public static final class ReplyHandler implements IMessageHandler<Reply, IMessage> {
        @Override public IMessage onMessage(Reply m, MessageContext ctx) {
            if (ctx.side.isClient() && m.valid) Minecraft.getMinecraft().func_152344_a(() -> {
                EntityPlayer p = Minecraft.getMinecraft().thePlayer;
                if (p == null || !(p.openContainer instanceof PEGTHatchNyarFilterContainer)) return;
                PEGTHatchNyarFilterContainer c = (PEGTHatchNyarFilterContainer) p.openContainer;
                if (c.windowId == m.window && c.session == m.session && c.pe$freq() == m.frequency
                    && c.stockSequence == m.sequence) c.stockReply = m;
            });
            return null;
        }
    }
}
