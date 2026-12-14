package moze_intel.projecte.network.packets;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import moze_intel.projecte.events.GemCruiseServer;

/** Input only. A burst replaces the pending sample and cannot add movement ticks. */
public final class GemCruiseInputPKT implements IMessage, IMessageHandler<GemCruiseInputPKT, IMessage> {
    public int keys, dimension;

    public GemCruiseInputPKT() {}
    public GemCruiseInputPKT(int keys, int dimension) { this.keys = keys; this.dimension = dimension; }
    public void fromBytes(ByteBuf buf) { keys = buf.readUnsignedByte() & 63; dimension = buf.readInt(); }
    public void toBytes(ByteBuf buf) { buf.writeByte(keys); buf.writeInt(dimension); }
    public IMessage onMessage(GemCruiseInputPKT msg, MessageContext ctx) {
        GemCruiseServer.offer(ctx.getServerHandler().playerEntity, msg);
        return null;
    }
}
