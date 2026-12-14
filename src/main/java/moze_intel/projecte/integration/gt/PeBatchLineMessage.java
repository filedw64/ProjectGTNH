package moze_intel.projecte.integration.gt;

import net.minecraft.client.Minecraft;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import io.netty.buffer.ByteBuf;

/**
 * The settled-batch line of one controller, server to the players near that block.
 *
 * <p><b>Why a packet at all.</b> In a single-player world the client and the server each hold their own copy of the
 * same tile entity, so the string {@code PeGtWideControllerMixin.pe$rememberBatch} writes on the server is never the
 * string {@code MTEMultiBlockBase.generateCurrentProgress} reads on the client: the panel answered
 * {@code rows=0 chars=0 source=progress} at the very coordinates the server had just booked a batch at. GregTech
 * itself solves this with a {@code StringSyncValue} inside ModularUI, which is not on this mod's compile classpath;
 * this message is that sync, on the mod's own channel.</p>
 *
 * <p><b>What it carries, and what it does not.</b> Only the block's coordinates and the already rendered line - the
 * one {@code PeWideController.pe$preview} built, clipped to {@link #PE_BATCH_LINE_CHARS} so no settlement can turn a
 * display into a large packet. The ledger stays on the server: a client needs the text, not a second copy of the
 * batch, and nothing here is written to NBT. A world that is re-entered gets a line again at the next booking.</p>
 */
public final class PeBatchLineMessage implements IMessage {

    /** Wire cap of the line. The panel's own cap is 120 characters, so this only bounds a hand-built string. */
    public static final int PE_BATCH_LINE_CHARS = 200;

    /**
     * How far the line travels, in blocks - four chunks. A player watching the machine is within reach of it; a player
     * on the other side of the world is not sent anything, which is why this is a {@code TargetPoint} and not
     * {@code sendToAll}.
     */
    public static final double PE_BATCH_LINE_RANGE = 64.0D;

    private int x;
    private int y;
    private int z;
    private String line = "";

    public PeBatchLineMessage() {}

    public PeBatchLineMessage(int x, int y, int z, String line) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.line = pe$clip(line);
    }

    public int pe$x() { return x; }
    public int pe$y() { return y; }
    public int pe$z() { return z; }
    public String pe$line() { return line; }

    /**
     * The one truncation: the sender clips what it hands over and the reader clips what it accepts, so a line longer
     * than {@link #PE_BATCH_LINE_CHARS} can neither leave nor enter this message.
     */
    private static String pe$clip(String text) {
        if (text == null) return "";
        return text.length() <= PE_BATCH_LINE_CHARS ? text : text.substring(0, PE_BATCH_LINE_CHARS);
    }

    /**
     * Server half of the send: broadcasts this message around the block it names, in that block's dimension, to the
     * players within {@link #PE_BATCH_LINE_RANGE} blocks and to nobody else.
     *
     * <p>Written as an instance method rather than a static helper so the packet API in
     * {@link PEGTHatchNetwork} keeps its public static senders and this class adds no static surface of its own.</p>
     */
    public void pe$sendNearby(World world) {
        if (world == null || world.isRemote || line == null || line.isEmpty()) return;
        final SimpleNetworkWrapper channel = PEGTHatchNetwork.pe$channel;
        if (channel == null) return;
        channel.sendToAllAround(this, new NetworkRegistry.TargetPoint(world.provider.dimensionId, x + 0.5D, y + 0.5D,
            z + 0.5D, PE_BATCH_LINE_RANGE));
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        x = buf.readInt();
        y = buf.readInt();
        z = buf.readInt();
        // Clipped rather than refused: a longer line is a display problem, not a reason to drop an unknown packet.
        line = pe$clip(ByteBufUtils.readUTF8String(buf));
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(x);
        buf.writeInt(y);
        buf.writeInt(z);
        ByteBufUtils.writeUTF8String(buf, line == null ? "" : line);
    }

    /**
     * Client half: find the block this line belongs to and hand the string to its controller.
     *
     * <p>The lookup is the one {@code NetHandlerPlayClient.handleUpdateTileEntity} already makes - a
     * {@code blockExists} guard and then {@code getTileEntity} - because a client is the only side that can resolve a
     * tile entity from coordinates. Every way this can fail is a silent {@code null}: no world, no block, a tile that is
     * not a GregTech base, or a meta tile entity that is not a {@link PeWideController}. A packet never throws on the
     * client, and never touches a block it cannot prove is the one the server meant.</p>
     */
    public static final class Handler implements IMessageHandler<PeBatchLineMessage, IMessage> {

        @Override
        public IMessage onMessage(PeBatchLineMessage message, MessageContext ctx) {
            if (!ctx.side.isClient()) return null;
            final World world = Minecraft.getMinecraft().theWorld;
            if (world == null || !world.blockExists(message.x, message.y, message.z)) return null;
            final TileEntity tile = world.getTileEntity(message.x, message.y, message.z);
            if (!(tile instanceof IGregTechTileEntity)) return null;
            final IMetaTileEntity mte = ((IGregTechTileEntity) tile).getMetaTileEntity();
            if (!(mte instanceof PeWideController)) return null;
            ((PeWideController) mte).pe$setLastBatchLine(message.line);
            return null;
        }
    }
}
