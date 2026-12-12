package moze_intel.projecte.network.packets;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import moze_intel.projecte.integration.gt.PeIndustrialPatternBook;

/**
 * <b>工业转化桌全局样板清单的全量同步包，分片。</b>一份最多 {@value PeIndustrialPatternBook#PE_MAX_ROWS} 行的清单装不进
 * 一个 MC 包，所以它按 {@code part} 递增发出，客户端在 {@code part == parts - 1} 那一片到达时整体替换镜像
 * （{@link PeIndustrialPatternBook#pe$acceptPart}）——最后一片之前任何一片都不改玩家的视图。
 *
 * <p><b>为什么整个清单重发而不做增量。</b>页面是**实时映射**：样板放进样板区、被拿走、桌被拆，这三种变化都只在玩家动一下
 * 的时候发生，一整局里是几十次量级；增量要维护序号、要处理丢包与重登、还要处理"删了一行"这种负向变化，两套逻辑换不来
 * 任何体感。NEI 那一页也不缓存：每次查询都重新建 handler 读镜像。</p>
 *
 * <p><b>走既有的 {@code SimpleNetworkWrapper}，判别号 37，{@code Side.CLIENT}</b>（{@code PacketHandler} 里那一行注册）。</p>
 */
public class PeIndustrialPatternsPKT implements IMessage {

    /** 片的序号，从 0 起。 */
    private int part;
    /** 这一份清单一共几片；{@code part + 1 == parts} 就是最后一片。 */
    private int parts;
    /** 这一片携带的行：每项 {@code { Pattern: <ItemStack 的 NBTTagCompound> }}。 */
    private NBTTagList rows;

    /** 反射/反序列化用的空构造。 */
    public PeIndustrialPatternsPKT() {}

    public PeIndustrialPatternsPKT(int part, int parts, NBTTagList rows) {
        this.part = part;
        this.parts = parts;
        this.rows = rows;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        // 三个字段装在一个 compound 里过一次 ByteBufUtils：分片序号与行表因此永远同一个包，不会错配。
        final NBTTagCompound tag = ByteBufUtils.readTag(buf);
        part = tag == null ? 0 : tag.getInteger("Part");
        parts = tag == null ? 0 : tag.getInteger("Parts");
        rows = tag == null ? null : tag.getTagList("Rows", 10);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        final NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("Part", part);
        tag.setInteger("Parts", parts);
        if (rows != null) tag.setTag("Rows", rows);
        ByteBufUtils.writeTag(buf, tag);
    }

    public static class Handler implements IMessageHandler<PeIndustrialPatternsPKT, IMessage> {

        @Override
        public IMessage onMessage(PeIndustrialPatternsPKT message, MessageContext ctx) {
            // 客户端线程写镜像：只调清单自己的那一个方法，分片累积的规则不在包里重复一遍。
            PeIndustrialPatternBook.pe$acceptPart(message.part, message.parts, message.rows);
            return null;
        }
    }
}
