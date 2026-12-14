package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.List;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import org.lwjgl.opengl.GL11;

/**
 * <b>工业转化桌头顶那片法阵的世界版：平躺悬在桌上、按 tick 自转。</b>
 *
 * <p><b>为什么是 {@link RenderWorldLastEvent} 而不是 TESR。</b>转化桌从始至终<b>不加 TileEntity</b>——这是这条线的长期
 * 设计决定（桌只是一块方块，判据全在 {@link PeIndustrialTable} 的坐标谓词里）。没有 TileEntity 就没有可以挂 TESR 的
 * 对象，而这片阵也不属于任何方块实体：它属于「桌 + 仓室」这一对坐标。{@code RenderWorldLastEvent} 正好是 1.7.10 里
 * 唯一能画这种「世界里有位置、背后却没有 TileEntity」的东西的钩子。</p>
 *
 * <p><b>不需要新包，也不需要服务端参与。</b>客户端本地就知道全部三件事：仓室正上方这一格是不是那张桌
 * （{@link PeIndustrialTable#pe$covers}）、这座仓室是不是唯一能当宿主的那一档（泛银河天界仓室的类型）、这套东西开没开
 * （{@link PeIndustrialTable#pe$enabled()}）。所以每个玩家<b>自动</b>都能看见自己加载范围内的阵，服务端一行都不必知道
 * 世界上有这东西——这也是本类没有任何一个字段流向服务端的原因。</p>
 *
 * <p><b>为什么不能直接问 {@code MTEHatchProjectEBase#pe$industrialMode()}。</b>那是个按秒缓存的位，只在
 * {@code onPostTick} 里刷新，而那段在 {@code pe$tickIndustrial} 之前就因为 {@code isServerSide()} 返回了——客户端这一位
 * <b>永远是 false</b>。所以本类把同一个判据（开关 + 这一档的类型 + 桌在头上）自己拼一遍，用的仍是同一批谓词，规则不抄
 * 第二份。</p>
 *
 * <p><b>为什么扫表要缓存。</b>{@code loadedTileEntityList} 是世界里所有已加载的方块实体，逐帧扫它是随整合包规模线性
 * 增长的实打实开销，而这批坐标一秒才可能变一次。所以每 {@link #PE_REBUILD_INTERVAL} tick 重建一次，重建时就把
 * {@link #PE_CULL_DISTANCE_SQ} 之外的丢掉；绘制时对每个缓存点再做一次廉价的距离判断（传送后那一秒的旧缓存不用画出来）。</p>
 *
 * <p><b>转角来自世界时间，不来自帧。</b>{@code world.getTotalWorldTime()} 是客户端本来就有的单调计数，用它就不必再挂
 * 一个 {@code ClientTickEvent}；{@code partialTicks} 只用来把这一 tick 内的位置插值平滑，转速本身仍是「每 tick
 * {@link #PE_SPIN_PER_TICK} 度」——高帧率玩家不会看到一张转得飞快的阵（同一个理由写在
 * {@code PeIndustrialTableGui#pe$spinCircle} 里）。</p>
 */
@SideOnly(Side.CLIENT)
public class PeIndustrialCircleRenderer {

    /**
     * 世界半径（格）：1.5 格 = 直径 3 格。60px 的设计半径在世界里没有意义，这里换成「比一块方块宽一圈」的量级，
     * 符号格子随半径等比放大到 0.4 格，远看仍是可读的笔画而不是一圈绒毛。
     */
    private static final float PE_WORLD_RADIUS = 1.5F;

    /**
     * 悬停高度：相对<b>桌方块底面</b> +0.75 格。桌自身是 0.25 高的薄板，所以阵离板面正好 0.5 格——够高到不切进桌面，
     * 又够低到仍读作「悬在桌上」，而不是一块挂在半空的招牌。
     */
    private static final float PE_HOVER = 0.75F;

    /**
     * 每 tick 转 0.8°：与窗口里的 {@code CIRCLE_SPIN} 同一个值，窗口那张阵与桌上这张看起来是同一个转速。一圈 450 tick
     * （22.5 秒），所以取模处无缝（0.8 × 450 = 360）：归零那一格和绕满一整圈是同一个姿态，看不出接缝。
     */
    private static final float PE_SPIN_PER_TICK = 0.8F;
    private static final long PE_SPIN_TICKS = 450L;

    /**
     * 整张阵的亮度乘数。{@link PeAlchemicalCircle#pe$draw} 各层自己的 alpha 最高 0.92，乘完最亮的一层是 0.32：世界里
     * 这是一片环境光晕，不是一块面板；比窗口里仪式那一屏的 0.34 略亮一点，因为它下面没有字要读。
     */
    private static final float PE_ALPHA = 0.35F;

    /** 重扫间隔（tick）：坐标只在地图被改动时变，一秒一次足够；顺带把逐帧扫表的开销摊成 1/20。 */
    private static final int PE_REBUILD_INTERVAL = 20;

    /** 缓存与绘制用的距离平方（64 格）：更远的阵在屏幕上已经小到看不出形状，留着只会白花顶点。 */
    private static final double PE_CULL_DISTANCE_SQ = 64.0D * 64.0D;

    /** 缓存里的锚点 {x, y, z}：阵心的世界坐标。double 而不是 float——远离原点时 float 定位会抖。 */
    private final List<double[]> pe$anchors = new ArrayList<double[]>();

    /** 缓存属于哪个世界、建在哪一 tick；世界换了或时间倒流都要求立即重建。 */
    private World pe$cacheWorld;
    private long pe$cacheTick = Long.MIN_VALUE;

    @SubscribeEvent
    public void onWorldRenderLast(RenderWorldLastEvent event) {
        final Minecraft mc = Minecraft.getMinecraft();
        final EntityPlayer player = mc.thePlayer;
        if (player == null || player.worldObj == null) {
            pe$clearCache();
            return;
        }
        final World world = player.worldObj;
        // 开关关掉时连缓存一起丢：配置在运行时被重载过，也不会剩下一张没人认领的阵挂在世界上
        if (!PeIndustrialTable.pe$enabled()) {
            pe$clearCache();
            return;
        }

        final long now = world.getTotalWorldTime();
        // 世界换了、时间倒流（另一个存档的世界时间更小）或窗口到了：重建。同一 tick 内会渲染多帧，
        // 「建在哪一 tick」这一格保证一个窗口里只扫一遍表。
        if (world != pe$cacheWorld || now < pe$cacheTick || now - pe$cacheTick >= PE_REBUILD_INTERVAL) {
            pe$rebuildCache(world, player);
            pe$cacheWorld = world;
            pe$cacheTick = now;
        }
        if (pe$anchors.isEmpty()) {
            return;
        }

        // 相机位置：与 MercurialEyeRenderer 同一个写法（上一 tick 与本 tick 插值后的玩家位置），帧与帧之间
        // 阵才不会跟着玩家一顿一顿地漂
        final double px = player.lastTickPosX + (player.posX - player.lastTickPosX) * event.partialTicks;
        final double py = player.lastTickPosY + (player.posY - player.lastTickPosY) * event.partialTicks;
        final double pz = player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * event.partialTicks;
        // 转角按 tick 涨，partialTicks 只把这一 tick 内部插值：帧率再高转速也不变
        final float spin = ((now % PE_SPIN_TICKS) + event.partialTicks) * PE_SPIN_PER_TICK;

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT
            | GL11.GL_LINE_BIT | GL11.GL_CURRENT_BIT);
        GL11.glPushMatrix();
        try {
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            // 符号块是顺时针绕序（正面对着设计图的 +Z），平躺之后那一面朝上：开着剔除就只能从桌底下看见阵
            GL11.glDisable(GL11.GL_CULL_FACE);
            // 阵用顶点色而不是纹理；前一位若把 alpha 测试留在 0.5 那种阈值上，整张阵会一声不响地整片消失
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            OpenGlHelper.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
            // 它是世界里的物件，不是 UI 叠层：站在阵与玩家之间的方块必须能挡住它
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            // 但半透明的阵不写深度，否则同一帧稍后画的粒子/实体会被这片看不见的深度挡住
            GL11.glDepthMask(false);

            for (int i = 0; i < pe$anchors.size(); i++) {
                final double[] anchor = pe$anchors.get(i);
                if (player.getDistanceSq(anchor[0], anchor[1], anchor[2]) > PE_CULL_DISTANCE_SQ) {
                    continue;
                }
                GL11.glPushMatrix();
                try {
                    // 相对相机的位移用 glTranslated：原点在 3000 万格外的存档里，float 平移会把阵抖成碎点
                    GL11.glTranslated(anchor[0] - px, anchor[1] - py, anchor[2] - pz);
                    // 平躺：pe$draw 画的是局部 z=0 平面里的 2D 阵，绕 X 转 -90° 后它就落在 XZ 地平面上；
                    // 阵自己的转角仍绕局部 Z，于是旋转全部发生在这个平面内，不需要第二处 glRotatef
                    GL11.glRotatef(-90.0F, 1.0F, 0.0F, 0.0F);
                    PeAlchemicalCircle.pe$draw(0.0F, 0.0F, PE_WORLD_RADIUS, spin, PE_ALPHA);
                } finally {
                    GL11.glPopMatrix();
                }
            }
        } finally {
            // 上面每一位（blend/纹理/光照/剔除/alpha 测试/深度/颜色）都由这一次出栈还原：世界渲染还要接着画下去
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    /**
     * 扫一遍已加载的方块实体，把「工业转化桌」的阵心收进缓存。
     *
     * <p>三个条件都是「与」，与 {@code MTEHatchProjectEBase#pe$industrialMode} 那四条一一对应：配置开关由
     * {@link PeIndustrialTable#pe$enabled()} 挡住，这一档的能力就是它的类型（全线只有泛银河天界仓室覆写
     * {@code pe$industrialCapable()} 为 true），桌在不在头上只有 {@link PeIndustrialTable#pe$covers} 一份。</p>
     */
    private void pe$rebuildCache(World world, EntityPlayer player) {
        pe$anchors.clear();
        try {
            for (Object object : world.loadedTileEntityList) {
                // 表里装的是方块实体本身（GT 的 BaseMetaTileEntity），MTE 要先从它身上取出来
                if (!(object instanceof IGregTechTileEntity)) {
                    continue;
                }
                final IGregTechTileEntity base = (IGregTechTileEntity) object;
                // 类型就是能力：省掉一次虚调用，也不必（也不能在客户端）去问工业态那一位缓存
                if (!(base.getMetaTileEntity() instanceof MTEHatchPanGalactic)) {
                    continue;
                }
                final int x = base.getXCoord();
                final int y = base.getYCoord();
                final int z = base.getZCoord();
                // 桌压在仓室正上方一格；判据只有 PeIndustrialTable#pe$covers 那一份，本类不重写
                if (!PeIndustrialTable.pe$covers(world, x, y + 1, z)) {
                    continue;
                }
                // 重建时就按距离筛一遍：远处的仓室不进缓存，绘制循环因此只剩身边这几座
                if (player.getDistanceSq(x + 0.5D, y + 0.5D, z + 0.5D) > PE_CULL_DISTANCE_SQ) {
                    continue;
                }
                // 阵心 = 桌方块底面中心 y+1，再抬高 PE_HOVER
                pe$anchors.add(new double[] { x + 0.5D, y + 1.0D + PE_HOVER, z + 0.5D });
            }
        } catch (Throwable t) {
            // 一个坏掉的方块实体不该让整个世界渲染跟着崩：清空缓存，并按工程惯例记一条（PEDiagnostics 自己节流）
            pe$anchors.clear();
            PEDiagnostics.note("pe.industrial.circle", t);
        }
    }

    private void pe$clearCache() {
        pe$anchors.clear();
        pe$cacheWorld = null;
        pe$cacheTick = Long.MIN_VALUE;
    }
}
