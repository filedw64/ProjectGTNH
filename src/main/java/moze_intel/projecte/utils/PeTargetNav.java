package moze_intel.projecte.utils;

import java.util.Collections;
import java.util.List;

import appeng.api.util.DimensionalCoord;
import appeng.client.render.highlighter.BlockPosHighlighter;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * 「把一个坐标指给玩家看 / 把玩家送到它旁边 / 让玩家转向它」三件事的唯一定义处。
 *
 * <p>为什么要有这个类：同一套动作此前散在两处各写一遍——高亮写在 GUI 面板里（客户端），传送与落脚点搜索写在
 * 终端容器里（服务端）——于是「落到哪里算安全」「怎么把玩家挪过去」这两条口径只能靠人肉保持一致。怀表面板那一侧
 * 之后也要同样的动作，第三次照抄就是三条会各自漂移的规则，所以提成一个类：三个 API 只用原版类型（不含任何
 * {@code gameObjs.items.*}），调用方是谁都不影响这里。</p>
 *
 * <p>服务端/客户端的边界：{@link #teleport} 与 {@link #faceTarget(EntityPlayerMP, double, double, double)} 只在
 * 服务端有意义（{@code EntityPlayerMP} 那边才有 {@code playerNetServerHandler}）；{@link #highlight} 只在客户端
 * 有意义（AE2 的高亮器要 {@code Minecraft.getMinecraft()} 与 {@code RenderWorldLastEvent}）。因此高亮两个重载
 * 带 {@code @SideOnly(Side.CLIENT)}：FML 的 SideTransformer 在专用服务器上把这两个方法整个从字节码里摘掉，
 * 本类在服务端因此不持有 AE2 客户端类的引用——所以即使整合包里没有 AE2，服务端加载本类也不会炸。</p>
 */
public final class PeTargetNav {

    private PeTargetNav() {}

    /**
     * 高亮的聊天文案。AE2 把这两个字符串当 lang key 交给 {@code ChatComponentTranslation}
     * （BlockPosHighlighter:59-67 与 :75-82），所以这里放的是 key，不是翻好的文本。
     */
    private static final String KEY_FOUND = "pe.ae.locate_found";
    private static final String KEY_WRONG_DIM = "pe.ae.locate_wrong_dim";

    /**
     * 落脚点搜索：环半径上限，以及每个环尝试的高度（近层优先）。
     * 从 {@code TerminalContainer} 原样提上来，数值与遍历顺序都没改，所以传到的地方和以前一样。
     */
    private static final int SPOT_RADIUS = 3;
    private static final int[] SPOT_HEIGHTS = {0, -1, 1, -2, 2};

    /**
     * 目标维度是不是玩家此刻站着的维度。
     *
     * <p>这是「同维度才转视角、异维度不转」这条口径的唯一判据：两个动作（高亮、传送）都在这里问一次，而不是在
     * 各自的调用点各写一遍 {@code dim == player.dimension}。口径本身为什么是这样：跨维度时客户端会收到
     * {@code S07PacketRespawn} 并重建整个世界视图（ServerConfigurationManager:539），朝向由那次重生自己决定，
     * 此时再发一个朝向包只会和它抢同一帧。</p>
     */
    public static boolean sameDimension(EntityPlayer player, int dim) {
        return player != null && player.worldObj != null && player.dimension == dim;
    }

    /**
     * 在世界里画出这个坐标，并在聊天栏报一次位置——AE2 自己的高亮器做完这两件事，这里只是把它调起来。
     *
     * <p>只对<b>同维度</b>目标生效：给的 world 不是玩家所在的维度就直接不画。AE2 的渲染循环本来也会跳过异维度的
     * 坐标（BlockPosHighlighter:129-131），但它仍然会为那条坐标发一条「在维度 X」的聊天消息；这里的判断让调用方
     * 不必先知道目标的维度就能安全地把坐标递进来——高亮永远只落在玩家看得见的世界里。</p>
     *
     * <p>高亮能活多久由 AE2 自己算，没有 setter，所以本 API 不收时长参数：它按玩家与目标的曼哈顿距离取
     * {@code 500ms/格}，夹在 {@code MIN_TIME=3000} 与 {@code MAX_TIME=30000}（毫秒）之间，并写进
     * {@code expireHighlightTime}（BlockPosHighlighter:29-30 声明、:88 赋值、:28 是 protected、:25 的 INSTANCE
     * 是包私有）。传一个 ticks 进来也兑现不了，那只会是一个说谎的参数。每次调用都会先 {@code INSTANCE.clear()}
     * （:41），所以高亮不叠加，后一次覆盖前一次。</p>
     *
     * <p>两个文案用本类自己的 lang key。</p>
     */
    @SideOnly(Side.CLIENT)
    public static void highlight(EntityPlayer player, World world, int x, int y, int z) {
        highlight(player, world, x, y, z, KEY_FOUND, KEY_WRONG_DIM);
    }

    /**
     * 同上，但文案由调用方给。
     *
     * <p>存在的唯一理由是「行为不变」：AE 终端那两个调用点此前传的是 {@code gui.tr("locate_found")}，也就是
     * <b>已经翻好</b>的字符串，而 AE2 又把它当 key 塞进 {@code ChatComponentTranslation}，于是聊天栏显示的是模板
     * 原文（{@code "§eInterface at %s %s %s"}）。这算既有缺陷，但改它就是改行为，所以这里保留出口：调用方照旧传
     * 自己的串，新调用方用上面那个五参重载（传 key，能正确渲染）。</p>
     */
    @SideOnly(Side.CLIENT)
    public static void highlight(EntityPlayer player, World world, int x, int y, int z, String foundMsg,
            String wrongDimMsg) {
        if (player == null || world == null || player.worldObj == null) return;
        // 异维度直接不画：见五参重载的 javadoc。
        if (world.provider.dimensionId != player.worldObj.provider.dimensionId) return;
        List<DimensionalCoord> target = Collections.<DimensionalCoord>singletonList(
                new DimensionalCoord(x, y, z, world.provider.dimensionId));
        BlockPosHighlighter.highlightBlocks(player, target, foundMsg, wrongDimMsg);
    }

    /**
     * 把玩家挪到目标坐标旁边，并（只在同维度时）让他转过去看目标。成功搬动返回 true。
     *
     * <p>同维度：先 {@link #safeSpot} 找落脚点，找不到就返回 false 而一步都不动；找到了走
     * {@code EntityPlayerMP.setPositionAndUpdate}（EntityPlayerMP:1020-1023，它把当前朝向原样转发给
     * {@code setPlayerLocation}），然后单独调一次 {@link #faceTarget} 转向。两个 {@code S08PacketPlayerPosLook}
     * 落在同一个 tick 里，客户端以第二条为准，所以不会看到先转头再转回；分成两步而不是合成一条，是为了让
     * 「位置按 setPositionAndUpdate 的语义走」这件事保持原样，转向是叠加在它上面的独立一步。</p>
     *
     * <p>跨维度：三步，顺序不能换。</p>
     * <ol>
     * <li>{@code ServerConfigurationManager.transferPlayerToDimension(player, dim)}（:528-531，两参版本给目标
     * 世界的默认传送器）。不用 {@code Entity.travelToDimension}：那个方法（Entity 上确实存在，javap 可查）只搬
     * 实体本身，搬完再放不回来——世界列表、玩家列表、{@code theItemInWorldManager}、时间天气、药水效果、
     * {@code PlayerChangedDimensionEvent} 全是这个 SCM 方法在做（:539-554），绕开它就会留下一个半搬迁的玩家
     * （幽灵实体、维度守卫收不到事件）。</li>
     * <li>搬完<b>重新取</b> {@code player.worldObj} 再算落点：传送器落地前的那个 worldObj 已经被换掉了，沿用旧
     * 引用就是在新世界里拿老世界的方块状态判空。落点在搬之前先在目标世界里查一次（{@code worldServerForDimension}）
     * ，查不到就返回 false 什么都不做——跨维度不应该出现「已经在另一个世界，却没有落脚点」这种半成品状态。</li>
     * <li>{@code playerNetServerHandler.setPlayerLocation(x, y, z, yaw, pitch)} 把落点与朝向一次发出去：SCM 在
     * :544 已经用传送器给的坐标发过一次 {@code S08}，紧接着的那条 {@code S07PacketRespawn}（:539）又会让客户端
     * 先按重生坐标摆一次。补这一条，客户端才会在同一次同步里落到安全点上。</li>
     * </ol>
     *
     * <p>跨维度<b>不</b>转向（见 {@link #sameDimension}）。落点安全性与同维度用的是同一套判据，因为先查后搬、
     * 搬完再查，两次都走 {@link #safeSpot}。</p>
     */
    public static boolean teleport(EntityPlayerMP player, int dim, int x, int y, int z) {
        if (player == null || player.worldObj == null) return false;
        if (sameDimension(player, dim)) {
            int[] spot = safeSpot(player.worldObj, x, y, z);
            if (spot == null) return false;
            player.setPositionAndUpdate(spot[0] + 0.5D, spot[1], spot[2] + 0.5D);
            // 口径：同维度才转向。落点在上面，眼睛在这条线之后，所以看的是目标块而不是脚下的地面。
            faceTarget(player, x + 0.5D, y + 0.5D, z + 0.5D);
            return true;
        }
        MinecraftServer server = player.mcServer;
        if (server == null) return false;
        WorldServer destination = server.worldServerForDimension(dim);
        if (destination == null) return false;
        // 搬之前先确认目标世界里有落脚点：没有就一步都不搬，绝不留半成品状态。
        int[] checked = safeSpot(destination, x, y, z);
        if (checked == null) return false;
        // 第一步：整个玩家的跨维度搬迁（世界列表、玩家列表、事件、重生包都在里面）。
        server.getConfigurationManager().transferPlayerToDimension(player, dim);
        // 第二步：重新取世界。这一步不能省，旧的 worldObj 引用在传球之后已经不代表玩家所在的世界了。
        World landedWorld = player.worldObj;
        int[] landed = landedWorld == null ? null : safeSpot(landedWorld, x, y, z);
        // 新世界此刻的答案优先；万一此刻查不到（区块状态与搬之前不同），退回刚验过的那组坐标，仍然是安全的。
        if (landed == null) landed = checked;
        // 第三步：落点与朝向一条包发出去，盖掉传送器/重生给出的坐标。
        player.playerNetServerHandler.setPlayerLocation(landed[0] + 0.5D, landed[1], landed[2] + 0.5D,
                player.rotationYaw, player.rotationPitch);
        return true;
    }

    /**
     * 让服务端上的玩家转向一个坐标。不会回弹，因为一次调用同时改了三样东西——只改其中一两样必回弹：
     * <ul>
     * <li>实体自身的 {@code rotationYaw} / {@code rotationPitch}（{@code setPositionAndRotation}）；</li>
     * <li>连接记录的 {@code lastPosX/Y/Z}，并把 {@code hasMoved} 清零——不更新它，服务端会认为客户端还在旧位置
     * 上报，下一次移动就差出「moved wrongly」的距离，然后被一条 S08 强行拉回去；</li>
     * <li>下发的 {@code S08PacketPlayerPosLook}，客户端据此改自己的相机。</li>
     * </ul>
     * 这三步不是本类发明的：{@code NetHandlerPlayServer.setPlayerLocation}（:443-451）本来就是这三步，所以这里
     * 直接调它，而不是手写半套。位置用玩家当前位置（只转不挪），朝向由 {@link #anglesTo} 算。</p>
     */
    public static void faceTarget(EntityPlayerMP player, double x, double y, double z) {
        if (player == null || player.playerNetServerHandler == null) return;
        float[] angles = anglesTo(player.posX, player.posY + player.getEyeHeight(), player.posZ, x, y, z);
        player.playerNetServerHandler.setPlayerLocation(player.posX, player.posY, player.posZ, angles[0], angles[1]);
    }

    /**
     * 同上，客户端用：本地玩家的相机就是这个进程自己的字段，没有包可以发也不需要包。
     *
     * <p>为什么客户端这条路不会回弹：朝向唯一的修正来源是服务端发来的 S08，而 S08 只在服务端认为位置不对时发；
     * 客户端下一 tick 上报的 C03 会带着新朝向，服务端照收。所以这里改 {@code rotationYaw/rotationPitch} 以及对应
     * 的 {@code prev*}（渲染插值用）就够。</p>
     *
     * <p>参数刻意收 {@code EntityPlayer} 而不是 {@code EntityPlayerMP}：调用点手里的静态类型常常是
     * {@code EntityPlayer}（例如 {@code TerminalContainer.player}），如果只留一个 {@code EntityPlayerMP} 重载，
     * 那些地方就得强转；反过来若只留 {@code EntityPlayer} 一个方法，服务端传进来时又会走进客户端分支、只改一半
     * 字段——正好是上面说的必回弹。所以重载保留两个入口，并且这个 {@code EntityPlayer} 版本自己再判一次类型，
     * 静态类型是什么都不会走错路。</p>
     */
    public static void faceTarget(EntityPlayer player, double x, double y, double z) {
        if (player == null) return;
        if (player instanceof EntityPlayerMP) {
            faceTarget((EntityPlayerMP) player, x, y, z);
            return;
        }
        if (player.worldObj == null) return;
        float[] angles = anglesTo(player.posX, player.posY + player.getEyeHeight(), player.posZ, x, y, z);
        player.rotationYaw = angles[0];
        player.prevRotationYaw = angles[0];
        player.rotationPitch = angles[1];
        player.prevRotationPitch = angles[1];
    }

    /**
     * 从眼睛指向目标的 yaw/pitch。约定与原版一致（EntityLookHelper/EntityAIAttackOnCollide 用的是同一组公式）：
     * yaw 以 -Z 为 0 顺时针，pitch 向下为正，水平距离为 0 时不算出 NaN 而是夹到 ±90。
     */
    private static float[] anglesTo(double fromX, double fromY, double fromZ, double x, double y, double z) {
        double dx = x - fromX;
        double dy = y - fromY;
        double dz = z - fromZ;
        float yaw = MathHelper.wrapAngleTo180_float((float) (Math.atan2(dz, dx) * 180.0D / Math.PI) - 90.0F);
        double flat = Math.sqrt(dx * dx + dz * dz);
        float pitch = MathHelper.clamp_float((float) (-Math.atan2(dy, flat) * 180.0D / Math.PI), -90.0F, 90.0F);
        return new float[] {yaw, pitch};
    }

    /**
     * Nearest standing place beside a block coordinate: Chebyshev rings of radius 1, then 2, then 3 around it. The cell
     * of the target is no candidate at all - it holds the machine - and each ring is walked on the level of the target
     * first, then one block below, one above, two below and two above ({@link #SPOT_HEIGHTS}), so the nearest ring
     * always wins and a place beside the machine beats one above or below it.
     *
     * <p>Air is asked with World.isAirBlock (World:408-412), which is Block.isAir (Block:1622-1625) comparing the
     * material against Material.air. Water and lava (MaterialLiquid, Material:12-13), fire (Material.fire, :19) and
     * cactus (Material.cactus, :32) carry a material of their own, so that one test already keeps the feet and the
     * head out of them and no separate liquid test is needed.</p>
     *
     * <p>The ground is asked with World.isSideSolid(..., ForgeDirection.UP) (World:4424-4453), the placement-logic
     * question "does this surface carry a solid top". It delegates to Block.isSideSolid (Block:1548-1578, which
     * special cases slabs, stairs, farmland, snow layers, hoppers) and falls through to Block.isNormalCube
     * (:1533-1536), i.e. a full opaque cube - so water, lava, fire and cactus are no ground either, and so is a
     * non-cube surface. The price of that strictness is that glass, leaves, farmland and a bottom slab are not
     * accepted as ground: those coordinates are simply skipped, a ring that finds nothing answers a weaker result (no
     * safe spot, no teleport, a notice) and never a player inside a block.</p>
     *
     * <p>World.blockExists (:417-420) is asked before either of them: it refuses a coordinate outside 0..255 or in a
     * chunk that is not loaded, so this search never loads - let alone generates - a chunk of a world it does not own.
     * The same price applies to cross dimension use: a target whose chunk is not loaded answers null and the teleport
     * is refused instead of forcing a chunk load.</p>
     *
     * <p>原文出自 {@code TerminalContainer.safeSpot}（W46 的传送），提取到这里之后两份口径只剩一份：终端容器与
     * 怀表面板将来都调这一个方法。</p>
     *
     * @return x, y (feet) and z of the first standing place, or null when the whole 7x7x5 box around the target is
     *         unusable.
     */
    public static int[] safeSpot(World world, int x, int y, int z) {
        if (world == null) return null;
        for (int radius = 1; radius <= SPOT_RADIUS; radius++)
            for (int height : SPOT_HEIGHTS)
                for (int dx = -radius; dx <= radius; dx++)
                    for (int dz = -radius; dz <= radius; dz++)
                        if (Math.max(Math.abs(dx), Math.abs(dz)) == radius
                                && standable(world, x + dx, y + height, z + dz))
                            return new int[] {x + dx, y + height, z + dz};
        return null;
    }

    /** Feet and head in air, a solid top under the feet; see {@link #safeSpot}. */
    private static boolean standable(World world, int x, int y, int z) {
        return space(world, x, y, z) && space(world, x, y + 1, z) && solidTop(world, x, y - 1, z);
    }

    private static boolean space(World world, int x, int y, int z) {
        return world.blockExists(x, y, z) && world.isAirBlock(x, y, z);
    }

    private static boolean solidTop(World world, int x, int y, int z) {
        return world.blockExists(x, y, z) && world.isSideSolid(x, y, z, ForgeDirection.UP);
    }
}
