package moze_intel.projecte.network.packets;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import moze_intel.projecte.integration.gt.PeIndustrialTable;

/**
 * <b>「这个存档还没看过那场仪式，播一次」——服务端 → 客户端，一个没有包体的包。</b>
 *
 * <p>按需发给<b>那一个</b>玩家（{@code PeIndustrialRite#pe$offer}），所以它从不广播、也从不在登录时发：仪式的触发点是"第一次
 * 在工业态下打开泛银河天界仓室"，其余时刻它一个字节都不该出现在网络上。文案在客户端（{@link PeIndustrialTable} 的五个
 * 常量）而不是包体里，因为那几句话是这一页的一部分，不是可配置数据。</p>
 *
 * <p>判别号 38，{@code Side.CLIENT}（{@code PacketHandler} 里那一行注册）。</p>
 */
public class PeIndustrialRitePKT implements IMessage {

    /** 反射/反序列化用的空构造。 */
    public PeIndustrialRitePKT() {}

    @Override
    public void fromBytes(ByteBuf buf) {
        // 无包体：这一包的全部信息就是"它来了"。
    }

    @Override
    public void toBytes(ByteBuf buf) {
        // 同上。
    }

    public static class Handler implements IMessageHandler<PeIndustrialRitePKT, IMessage> {

        @Override
        public IMessage onMessage(PeIndustrialRitePKT message, MessageContext ctx) {
            // 客户端置起待播标志；点过选择后由 PeIndustrialTable#pe$riteConsumed 清掉。
            PeIndustrialTable.pe$riteOffered();
            return null;
        }
    }
}
