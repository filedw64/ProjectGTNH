package moze_intel.projecte.network.packets;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.INetHandler;

/** Position of the feet; the local player and EntityPlayerMP use different yOffsets. */
public final class GemCruisePositionPKT implements IMessage, IMessageHandler<GemCruisePositionPKT, IMessage> {
    public double x, feetY, z;
    public int dimension, entity;
    private java.lang.ref.WeakReference<INetHandler> connection;
    private static GemCruisePositionPKT latest;

    public GemCruisePositionPKT() {}
    public GemCruisePositionPKT(EntityPlayer p) {
        dimension = p.dimension; entity = p.getEntityId();
        x = p.posX; feetY = p.boundingBox.minY; z = p.posZ;
    }
    public void fromBytes(ByteBuf buf) {
        entity = buf.readInt(); dimension = buf.readInt();
        x = buf.readDouble(); feetY = buf.readDouble(); z = buf.readDouble();
    }
    public void toBytes(ByteBuf buf) {
        buf.writeInt(entity); buf.writeInt(dimension);
        buf.writeDouble(x); buf.writeDouble(feetY); buf.writeDouble(z);
    }
    public IMessage onMessage(GemCruisePositionPKT msg, MessageContext ctx) {
        synchronized (GemCruisePositionPKT.class) {
            msg.connection = new java.lang.ref.WeakReference<INetHandler>(ctx.netHandler);
            latest = msg;
        }
        return null;
    }
    public static synchronized GemCruisePositionPKT latestFor(INetHandler handler, EntityPlayer p) {
        GemCruisePositionPKT msg = latest;
        return msg != null && msg.connection.get() == handler && msg.entity == p.getEntityId() && msg.dimension == p.dimension ? msg : null;
    }
    public static synchronized void clear() { latest = null; }
}
