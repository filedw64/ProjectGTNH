package moze_intel.projecte.network.packets;

import net.minecraft.entity.player.EntityPlayerMP;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import moze_intel.projecte.integration.gt.PeIndustrialTable;

/**
 * <b>工业转化桌窗口里的三个设置控件共用的一个客户端 → 服务端的包。</b>判别号 40（{@code PacketHandler} 里那一行），
 * 包体是 {@code field} + {@code value}：
 *
 * <ul>
 * <li>{@link #PE_FIELD_MULTIPLIER}：{@code value} 是玩家在输入框里填的十进制文本（空/非法由服务端按 1 处理）；</li>
 * <li>{@link #PE_FIELD_ORE_DICT} / {@link #PE_FIELD_MULTI_INPUT}：{@code value} 是 {@code "1"} 或 {@code "0"}。</li>
 * </ul>
 *
 * <p><b>为什么复用同一个判别号而不是再开一个。</b>三者都是"改本窗口背后那座方块的三个字段"，走的也是同一条路径
 * （排队到服务端线程 → 校验窗口 → 写端口 → {@code markDirty}）。一个包体两个字段比三个近乎相同的类更不容易走岔。
 * 包的名字留着 {@code Multiplier}：它是第一个用途，改名会连带改 {@code PacketHandler} 的注册行，收益为零。</p>
 *
 * <p><b>客户端不命名最终值。</b>它只交"我填了什么"。倍数由服务端解析（空/非法回 1、负数抬到 1）、落盘，再沿原版的进度条
 * 通道回显；两个开关同理，客户端只交"我点了"。所以镜像晚一 tick 也只会让屏幕慢一帧，不会把两端的值弄成两份。</p>
 *
 * <p><b>线程。</b>handler 只把活儿排进服务端 tick（{@code PeIndustrialTable#pe$applySetting}）——它要写方块 NBT，而
 * handler 本身跑在 netty 线程上。</p>
 */
public class PeIndustrialMultiplierPKT implements IMessage {

    /** 放大倍数：{@code value} 是十进制文本。 */
    public static final byte PE_FIELD_MULTIPLIER = 0;
    /** 矿典输入开关：{@code value} 是 {@code "1"}/{@code "0"}。 */
    public static final byte PE_FIELD_ORE_DICT = 1;
    /** 多重输入开关。 */
    public static final byte PE_FIELD_MULTI_INPUT = 2;

    /** 改的是哪一个设置。 */
    private byte pe$field;
    /** 新值（文本；开关用 {@code "1"}/{@code "0"}）。 */
    private String pe$value = "";

    /** 反射/反序列化用的空构造。 */
    public PeIndustrialMultiplierPKT() {}

    public PeIndustrialMultiplierPKT(byte field, String value) {
        this.pe$field = field;
        this.pe$value = value == null ? "" : value;
    }

    /** 开关用的构造：{@code on} 直接写成 {@code "1"}/{@code "0"}，两端不需要第三套编码。 */
    public PeIndustrialMultiplierPKT(byte field, boolean on) {
        this(field, on ? "1" : "0");
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        pe$field = buf.readByte();
        pe$value = ByteBufUtils.readUTF8String(buf);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeByte(pe$field);
        ByteBufUtils.writeUTF8String(buf, pe$value == null ? "" : pe$value);
    }

    public static class Handler implements IMessageHandler<PeIndustrialMultiplierPKT, IMessage> {

        @Override
        public IMessage onMessage(PeIndustrialMultiplierPKT message, MessageContext ctx) {
            if (!ctx.side.isServer() || message == null) return null;
            final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) return null;
            // 服务端线程上才读容器、才改端口：见 PeIndustrialTable#pe$applySetting 的说明。
            PeIndustrialTable.pe$applySetting(player, message.pe$field, message.pe$value);
            return null;
        }
    }
}
