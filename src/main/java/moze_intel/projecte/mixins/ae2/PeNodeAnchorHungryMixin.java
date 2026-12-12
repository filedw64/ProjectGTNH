package moze_intel.projecte.mixins.ae2;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import moze_intel.projecte.integration.gt.PEDiagnostics;
import moze_intel.projecte.integration.gt.PeNodeAnchorCore;
import moze_intel.projecte.integration.gt.PeThaumcraftNodeLink;

/**
 * 饕餮节点上的两条接管：<b>不吃我们的仓室</b>（{@code @Redirect}，本波之前就有），以及<b>按仓室的视界半径行动</b>
 * （两个 {@code @Inject}，本波新增）。
 *
 * <p><b>为什么需要第一条。</b>饕餮（{@code HUNGRY}）节点每 50 tick 朝半径 16 内随机一个方向打一条射线，命中的方块
 * 只要硬度在 {@code [0, 5)} 就直接被 {@code World.destroyBlock} 抹掉（{@code TileNode.java:843-848}，那一处调用在
 * {@code :847}）。三大仓室方块对这条射线来说就是一块普通的铁块——方块本身没有任何东西告诉它"这是机器"——于是
 * 摆在节点旁边的仓室连同里面的 ME 网络会被 quietly 吃掉。这是一条<b>常开</b>规则：它不看任何角色位，也不看配置，
 * 只回答"坐标上是不是我们的三台仓室之一"（{@link PeThaumcraftNodeLink#pe$celestialBlock}）。</p>
 *
 * <p><b>第二条是半径。</b>角色 55 的「视界半径」把它原来那个布尔换成了 {@code 0..32} 的整数半径（默认 16 =
 * 神秘时代原生，没有 -1）。半径由<b>端口每秒续租</b>进 {@link PeNodeAnchorCore} 的注册表，本类只做一次查表
 * （{@link PeThaumcraftNodeLink#pe$hungryRadius}），<b>绝不遍历世界去找仓室</b>：</p>
 * <ul>
 * <li><b>{@code 0}</b> —— 两个 {@code @Inject} 都在 {@code HEAD} 处 {@code cancel}，方块破坏与实体吸引/伤害全停；</li>
 * <li><b>{@code 1..32} 且不等于 16</b> —— 方块那一半由我们自己吞（{@link PeThaumcraftNodeLink#pe$hungryEat}：在
 * {@code ±R} 的立方里随机取点、距离 {@code ≤ R}、硬度 {@code [0,5)}、跳过本模组仓室），然后 {@code cancel}；</li>
 * <li><b>恰好 16</b> —— <b>不介入</b>，原方法照旧跑一遍：这一格半径的行为与本波之前逐位一致；</li>
 * <li>查表答"没有仓室认领"（{@code -1}）—— 同样不介入。</li>
 * </ul>
 *
 * <p><b>一处不对称，写在明处：实体半径仍是原生 15 格。</b>本波只改方块破坏那一半（{@code handleHungryNodeSecond}）；
 * {@code handleHungryNodeFirst} 的实体吸引与伤害<b>不随半径缩放</b>，只在半径 0 时被关掉。所以半径 32 的节点方块吃
 * 到 32 格、仍然只吸 15 格内的实体。这是本波的取舍，不是遗漏：实体那一半的半径藏在一个与本类无关的
 * {@code AxisAlignedBB} 里，改它要另立一条规格。</p>
 *
 * <p><b>{@code require = 1} 是故意留在这里的。</b>{@code TileNode.java} 里 {@code func_147480_a} 只出现一次，且就在
 * {@code handleHungryNodeSecond} 里；三个注入点各自只认一个目标，所以神秘时代哪天改了这条路径，本类会在启动期大声
 * 失败，而不是安静地退回"仓室照吃、半径失灵"。</p>
 *
 * <p><b>{@code @Pseudo} + 字符串 targets + 条件注册。</b>神秘时代是软依赖：本类一个神秘时代的类型都不 import（
 * {@code TileEntity}、{@code World} 是原版的），目标只以字符串出现，所以没装这个 mod 时本类连类都不会被定义（见
 * {@code AEMixinPlugin.shouldApplyMixin} 里那两条判定：{@code Loader.isModLoaded("Thaumcraft")} 与目标类资源存在）。</p>
 *
 * <p><b>两个 {@code @Inject} 的实体都是一次查表</b>：{@code (TileEntity) (Object) this} 交给 seam，坐标、维度与租约
 * 判断全在那边，本类不碰任何原版字段名——这正是"没有 refmap"下唯一稳妥的写法（{@code func_147480_a} 之所以能写名字，
 * 是因为它在 MCP 与 SRG 两边同名，见下一个注释）。</p>
 */
@Pseudo
@Mixin(targets = "thaumcraft.common.tiles.TileNode", remap = false)
public abstract class PeNodeAnchorHungryMixin {

    /**
     * 那一次 {@code World.destroyBlock(x, y, z, drop)}：目标坐标上是本模组的三台仓室之一就<b>不破坏</b>并答
     * {@code false}（原指令的返回值本来就被丢弃），其余一律转调原方法，行为与不改这一处时完全一致。
     *
     * <p>{@code target} 为什么写 {@code func_147480_a}：{@code World.destroyBlock} 在 MCP 里没有名字，SRG 表里就是
     * {@code func_147480_a → func_147480_a}（{@code srgs/mcp-srg.srg:14959}），所以这个名字既是编译期名也是运行期名。
     * 反面的教训写在 {@code PeI2ReactorMixin} 的类头：本类走 {@code AEMixinPlugin.getMixins()} 通道，<b>没有 refmap</b>，
     * 一个真正的 MCP 名（如 {@code setItemDamage}）在运行期匹配不到任何指令，{@code require = 1} 会直接把启动打死。</p>
     */
    @Redirect(method = "handleHungryNodeSecond(Z)Z",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;func_147480_a(IIIZ)Z"),
        require = 1, remap = false)
    private boolean pe$spareCelestialChamber(World world, int x, int y, int z, boolean drop) {
        try {
            if (PeThaumcraftNodeLink.pe$celestialBlock(world, x, y, z)) return false;
        } catch (Throwable t) {
            // 判定炸了不等于"是我们的方块":照旧让节点吃,与原行为一致。
            PEDiagnostics.note("pe.thaumcraft.hungry.bypass", t);
        }
        return world.func_147480_a(x, y, z, drop);
    }

    /**
     * <b>吞方块那一半的半径。</b>{@code HEAD} 处先查租约：
     * <ul>
     * <li>半径 0 → {@code cancel}，什么都不做；</li>
     * <li>半径 1..32 且不是 16 → {@link PeThaumcraftNodeLink#pe$hungryEat} 自己吞一次，然后 {@code cancel}；</li>
     * <li>半径 16 或没有租约 → 直接返回，<b>原方法照旧</b>（这一格与原行为逐位一致）。</li>
     * </ul>
     * {@code cancel} 之后返回 {@code false}：原方法的返回值只是"继续"的标记，被取消的一拍本来就什么都没做。
     */
    @Inject(method = "handleHungryNodeSecond(Z)Z", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void pe$radiusSecond(boolean hungry, CallbackInfoReturnable<Boolean> cir) {
        final int radius = PeThaumcraftNodeLink.pe$hungryRadius((TileEntity) (Object) this);
        if (radius == PeNodeAnchorCore.PE_RADIUS_NONE) return;
        if (PeNodeAnchorCore.pe$radiusOff(radius)) {
            cir.setReturnValue(Boolean.FALSE);
            return;
        }
        if (!PeNodeAnchorCore.pe$radiusIntervenes(radius)) return;
        try {
            PeThaumcraftNodeLink.pe$hungryEat((TileEntity) (Object) this, radius);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.hungry.radius", t);
        }
        cir.setReturnValue(Boolean.FALSE);
    }

    /**
     * <b>实体吸引与伤害那一半的半径：本波只关不开。</b>半径 0 时 {@code cancel}，于是 {@code ±15} 格内的实体不再被吸、
     * 也不再被伤；半径 1..32（含 16）时<b>原方法照旧</b>——实体半径仍是神秘的 15 格，不随这一格半径缩放，这一处不对称
     * 写在类头与本方法的这一行里。
     */
    @Inject(method = "handleHungryNodeFirst(Z)Z", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void pe$radiusFirst(boolean hungry, CallbackInfoReturnable<Boolean> cir) {
        final int radius = PeThaumcraftNodeLink.pe$hungryRadius((TileEntity) (Object) this);
        if (radius == PeNodeAnchorCore.PE_RADIUS_NONE) return;
        if (PeNodeAnchorCore.pe$radiusOff(radius)) cir.setReturnValue(Boolean.FALSE);
    }
}
