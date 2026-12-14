package moze_intel.projecte.mixins.ae2;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import ic2.core.block.reactor.tileentity.TileEntityNuclearReactorElectric;
import moze_intel.projecte.integration.gt.PeI2ReactorLink;

/**
 * IC2 核反应堆（{@code ic2.core.block.reactor.tileentity.TileEntityNuclearReactorElectric}，下称 RTE）上属于
 * 本模组三种超级仓室的 12 个注入点（其中一个是 calculateHeatEffects 里 4 处 World.setBlock 的 @Redirect）。所有判断都在 {@link PeI2ReactorLink} 里：没有登记（本模组仓室不在 6 邻面、模块被
 * 玩家关掉、或登记已过期）时每个注入点都原样放行，原版反应堆一个字节都不变。
 *
 * <p><b>为什么不在 {@code @At} 里写 MC 成员名。</b>本类走 {@code AEMixinPlugin.getMixins()} 通道，没有 refmap
 * （{@code PeGtTargetChamberMixin.java:83-92} 记了这条教训：注解里的 MC 名没有 refmap 支撑，运行时是 {@code func_} 名，
 * {@code Scanned 0 target(s)} 会带着 {@code require = 1} 把启动打死）。所以这里每个注入点要么只写 {@code HEAD}/
 * {@code RETURN}，要么写的就是 IC2 自己声明的方法名——IC2 的 jar 未混淆，下面 11 个签名逐个用 {@code javap}
 * 在这颗运行时 jar（{@code industrialcraft-2-2.2.828-experimental.jar}）上核过。</p>
 *
 * <p><b>为什么没有 {@code @Shadow}。</b>RTE 的 {@code heat}、{@code maxHeat}、{@code output} 是 IC2 自己的 public
 * 字段（{@code javap}: {@code public int heat;} 等，未混淆的成员名恒等于源码名），{@link PeI2ReactorLink} 直接读写它们，
 * 不需要影子声明——也就没有"影子名字写错 → 运行时 NoSuchFieldError"这条路。</p>
 *
 * <p><b>每个点为什么是它。</b>{@code getReactorSize} 的 RETURN 是扩槽唯一需要动的地方：{@code InvSlotReactor.size()}
 * （{@code getReactorSize()*6}）、{@code ContainerNuclearReactor:23}、{@code GuiNuclearReactor:177}、
 * {@code RTE:701/708} 的边界全都跟着它走，而物理数组固定 54，所以这里夹到 9 列。
 * {@code calculateHeatEffects} 的 HEAD 只给天界用：它的字节码 :35-46 是 {@code i2f/i2f/fdiv}，{@code power} 是真正的
 * 浮点比值（JD-Core 反编译的 .java 把强转丢了，别信那个文件），所以四档副作用 :463 点燃/烧毁、:484 辐射、:491 蒸发、
 * :502 点燃可燃物在 {@code heat >= 0.4 * maxHeat} 后全都可达，{@code hem} 是它们的乘数——天界"整段跳过"一次压掉爆炸
 * 与四档；红物质要保留这四档（热量锁在 99%，{@code power = 0.99} 稳定命中），暗物质不改副作用行为。这两个模式的爆炸
 * 只靠 {@code explode} 的 HEAD 兜底：:714 先清槽位再删方块最后才 {@code new ExplosionIC2}，ExplosionEvent 拦不住，
 * 只有方法头能救。{@code processChambers}/{@code produceEnergy} 是停机语义（不烧燃料、不产热、不发电、无视红石）。
 * {@code getHeat}/{@code setHeat}/{@code addHeat} 是超频散热的"热量恒 0"与红物质的"热量锁 99%"。
 * {@code addOutput} 是超频散热的发电量缩放（所有燃料棒的发电量都从 :785 汇进来，这里自行累加而不是改 RETURN 的局部变量）。
 * {@code gaugeHeatScaled} 是溢出修正。{@code updateEntityServer} 的 RETURN 是每 tick 一次的模式执行器：
 * 它挂在这个方法上，方法里每一处 {@code return}（含 :300 的节流提前返回）都会走到，所以每 tick 恰好执行一次。</p>
 */
@Mixin(value = TileEntityNuclearReactorElectric.class, remap = false)
public abstract class PeI2ReactorMixin {

    /** 暗物质主模式：6 邻面里有一个自控仓室，列数 +1，上限 9（{@code InvSlotReactor} 的物理数组是 54）。 */
    @Inject(method = "getReactorSize()S", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$sizeWithChamber(CallbackInfoReturnable<Short> cir) {
        final int bonus = PeI2ReactorLink.pe$sizeBonus(this);
        if (bonus == 0) return;
        final Short stock = cir.getReturnValue();
        final int size = stock == null ? 9 : stock;
        cir.setReturnValue((short) Math.min(9, size + bonus));
    }

    /** 任何模式都取消爆炸：方块不能被删，槽位不能被清。 */
    @Inject(method = "explode()V", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$cancelExplosion(CallbackInfo ci) {
        if (PeI2ReactorLink.pe$blockExplosion(this)) ci.cancel();
    }

    /**
     * 天界模式整段跳过热量副作用：{@code cir.setReturnValue(Boolean.FALSE)} 让方法立刻返回 false（"没有热量副作用"），
     * 于是爆炸与四档副作用一次全压掉，{@code updateEntityServer} 的 :367 也照常继续往下走。红物质与暗物质放行，
     * 原版四档照跑。
     */
    @Inject(method = "calculateHeatEffects()Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$noHeatEffects(CallbackInfoReturnable<Boolean> cir) {
        if (PeI2ReactorLink.pe$suppressHeatEffects(this)) cir.setReturnValue(Boolean.FALSE);
    }

    /** 暗物质停机：拦掉整个双趟 {@code processChamber} 循环（不烧燃料、不产热、不发电）。 */
    @Inject(method = "processChambers()V", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$haltProcessChambers(CallbackInfo ci) {
        if (PeI2ReactorLink.pe$haltProcessing(this)) ci.cancel();
    }

    /** 暗物质停机：发电判定恒 false（无视红石）。 */
    @Inject(method = "produceEnergy()Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$haltProduceEnergy(CallbackInfoReturnable<Boolean> cir) {
        if (PeI2ReactorLink.pe$haltEnergy(this)) cir.setReturnValue(Boolean.FALSE);
    }

    /** 超频散热：读到的热量恒 0。 */
    @Inject(method = "getHeat()I", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$readHeat(CallbackInfoReturnable<Integer> cir) {
        final int heat = PeI2ReactorLink.pe$readHeat(this);
        if (heat != Integer.MIN_VALUE) cir.setReturnValue(Integer.valueOf(heat));
    }

    /** 超频散热 / 停机 / 红物质锁定期间，外部写热量一律丢弃，热量只由每 tick 的执行器写。 */
    @Inject(method = "setHeat(I)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$vetoSetHeat(int heat, CallbackInfo ci) {
        if (PeI2ReactorLink.pe$vetoHeatWrite(this)) ci.cancel();
    }

    /** 超频散热把热量压回 0、红物质把热量压回 99%、停机期间不升温。 */
    @Inject(method = "addHeat(I)I", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$addHeat(int amount, CallbackInfoReturnable<Integer> cir) {
        final Integer result = PeI2ReactorLink.pe$addHeat(this, amount);
        if (result != null) cir.setReturnValue(result);
    }

    /** 超频散热：汇入的发电量按燃料棒剩余耐久均值缩放后自行累加；停机期间丢弃。 */
    @Inject(method = "addOutput(F)F", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$addOutput(float energy, CallbackInfoReturnable<Float> cir) {
        final Float result = PeI2ReactorLink.pe$addOutput(this, energy);
        if (result != null) cir.setReturnValue(result);
    }

    /**
     * 溢出修正：原版 {@code (i * heat) / ((maxHeat / 100) * 85)} 在 {@code i = 160}、{@code heat} 上千万时先溢出 int。
     * 天界的热量上限已经收紧到 maxHeat 的 10007%，这条主要留给没有登记在案、热量又极高的反应堆。
     */
    @Inject(method = "gaugeHeatScaled(I)I", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$gaugeHeat(int scale, CallbackInfoReturnable<Integer> cir) {
        final Integer result = PeI2ReactorLink.pe$gaugeHeat(this, scale);
        if (result != null) cir.setReturnValue(result);
    }

    /**
     * 三大仓室防岩浆：{@code calculateHeatEffects()} 在 {@code heat >= 0.85 * maxHeat} 那一档里会随机挑半径 2 内的一个
     * 坐标，那里的方块材质若是 rock/iron/anvil/sand/tnt 就被 {@code Blocks.flowing_lava} 覆盖——仓室材质是铁，必中。
     *
     * <p><b>target 为什么写 SRG 名 {@code func_147465_d}。</b>本类走 {@code AEMixinPlugin.getMixins()} 通道，没有 refmap
     * （见类头），所以在 {@code @At} 里写 MCP 名 {@code World.setBlock} 不会被重映射，运行时匹配不到任何指令，
     * {@code require = 1} 直接把启动打死。运行时 jar 上 {@code javap -c} 的实际指令是
     * {@code invokevirtual #624 // Method net/minecraft/world/World.func_147465_d:(IIILnet/minecraft/block/Block;II)Z}，
     * {@code calculateHeatEffects} 里共 4 处（字节码偏移 155 / 269 / 295 / 622，描述符完全相同），所以这一个
     * {@code @Redirect} 把这 4 处全接管：岩浆那处在偏移 269、紧跟在 {@code getstatic Blocks.field_150356_k}（偏移 262）
     * 之后，另外 3 处是 {@code Blocks.fire}。</p>
     *
     * <p><b>放行必须真的转调。</b>被接管之后原指令不再执行，所以 handler 自己调 {@code world.setBlock(...)} 还原原行为；
     * 只有"要放的是流动岩浆"且"坐标上是我们的三仓室之一"（{@link PeI2ReactorLink#pe$protectedBlock(World, int, int, int)}）
     * 时返回 {@code false} 跳过这一次。本类不出现任何 GT/ProjectE 类型，判定全在桥里。</p>
     */
    @Redirect(method = "calculateHeatEffects()Z",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/World;func_147465_d(IIILnet/minecraft/block/Block;II)Z"),
            require = 1, remap = false)
    private boolean pe$noLavaOnChamber(World world, int x, int y, int z, Block block, int meta, int flags) {
        if (block == Blocks.flowing_lava && PeI2ReactorLink.pe$protectedBlock(world, x, y, z)) return false;
        return world.setBlock(x, y, z, block, meta, flags);
    }

    /** 每 tick 一次的模式执行器（这个方法里每一处 return 都会走到这里）。 */
    @Inject(method = "updateEntityServer()V", at = @At("RETURN"), require = 1)
    private void pe$tick(CallbackInfo ci) {
        PeI2ReactorLink.pe$tick(this);
    }
}
