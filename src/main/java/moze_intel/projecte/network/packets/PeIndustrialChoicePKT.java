package moze_intel.projecte.network.packets;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import moze_intel.projecte.integration.gt.PeIndustrialRite;
import moze_intel.projecte.integration.gt.PeIndustrialTable;

/**
 * <b>「玩家点了那一个选项」——客户端 → 服务端，包里只有一个选项号。</b>
 *
 * <p>三个选项「接受永恒」/「拒绝宿命」/「触摸群星」<b>效果完全相同</b>：服务端收到就永久标记这个存档，此后不再播。选项号因此
 * 只作为诊断信息随包走，服务端<b>不按它分支</b>——这不是省略，而是这一页的设计（用户明确要求三选一只是风味）。</p>
 *
 * <p>判别号 39，{@code Side.SERVER}（{@code PacketHandler} 里那一行注册）。</p>
 *
 * <p><b>线程。</b>handler 在 netty 线程上被调，而它要做的是 {@code WorldSavedData} 的写——所以真正那一句排进服务端
 * tick（{@code PeIndustrialTable#pe$onServerThread}），不在 handler 里直接落盘。</p>
 */
public class PeIndustrialChoicePKT implements IMessage {

    /** 0/1/2 是三个选项；越界由服务端照单全收——它不判断这个数，也就不需要校验它。 */
    private int choice;

    /** 反射/反序列化用的空构造。 */
    public PeIndustrialChoicePKT() {}

    public PeIndustrialChoicePKT(int choice) {
        this.choice = choice;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        choice = buf.readByte();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeByte(choice);
    }

    public static class Handler implements IMessageHandler<PeIndustrialChoicePKT, IMessage> {

        @Override
        public IMessage onMessage(PeIndustrialChoicePKT message, MessageContext ctx) {
            if (!ctx.side.isServer()) return null;
            // 这一包在 netty 线程上到：落盘那一句是 WorldSavedData 的写，必须回服务端线程（1.7.10 的唯一线程模型）。
            // 走的是本工程既有的那条队列（PEGTHatchNetwork#pe$tasks → ServerTickEvent），与仓室面板的十二个 handler
            // 和 PeNeiGhostDishMessage 同一个手法，不是新发明的一种。
            final int choice = message.choice;
            PeIndustrialTable.pe$onServerThread(new Runnable() {

                @Override
                public void run() {
                    PeIndustrialRite.pe$chosen(choice);
                }
            });
            return null;
        }
    }
}
