package moze_intel.projecte.mixins.ae2;

import net.minecraft.world.World;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.common.tileentities.machines.multi.MTEOilDrillBase;
import moze_intel.projecte.integration.gt.PeOilFieldGuard;

/**
 * <b>角色 63 的第三档（龙脉分析仪）的另一半：把一台油机的抽取范围换成一处 5x5 大区域，并让它在多种流体之间轮转。</b>
 *
 * <p><b>目标：{@code MTEOilDrillBase.pumpOil(float, boolean)}（{@code MTEOilDrillBase.java:335-368}）。</b>这一台抽象类
 * 被 GT 的四台油机与无限油机继承（{@code getRangeInChunks} 分别答 1 / 2 / 4 / 8），它们的整个"这次采哪些区块"就是这一
 * 个方法：遍历 {@code mOilFieldChunks}（GT 自己按范围铺的那张表），逐个区块调
 * {@code UndergroundOil.undergroundOil(chunk, ±speed)} 并按流体相等求和。把这一层换掉，抽出量、输出仓、虚空保护、电路
 * 阈值全都还是 GT 的代码——改变的只有"范围"。</p>
 *
 * <p><b>为什么不是把它自己那张区块表填成 1600 个 {@code Chunk}。</b>GT 的表是 {@code ArrayList<Chunk>}，元素来自
 * {@code world.getChunkFromChunkCoords}：1600 格那么铺开等于一次把 1600 个区块加载进内存，服务端直接趴下。而 GT 的油藏
 * 数据本来就<b>与区块解耦</b>（{@code UndergroundOil} 的类注释写着 "Decouple data storage with chunk, making it possible
 * to pump oil from unloaded chunks"），所以这里走它的 {@code (World, int, int, float)} 重载，<b>按坐标抽</b>：不加载区块、
 * 不建对象。</p>
 *
 * <p><b>接管时机与两个 {@code mOil} 判据。</b>第一次抽取时 {@code mOil} 还是 null（那是 GT 的 {@code tryFillChunkList}
 * 从<b>油机自己那一格</b>读出来的种类），本 mixin 直接返回、让 GT 走原路；从第二次起 {@code mOil} 已知，本 mixin 才接管。
 * 这样"采什么流体"仍由油机自己的位置决定，5x5 只是把同一片区域里更多区块接进来。没有打通区覆盖这台油机时
 * （{@link PeOilFieldGuard#pe$connectionKey} 答 null）同样原样返回，GT 的行为逐字节不变。</p>
 *
 * <p><b>仿真与真抽都要接管。</b>GT 的 {@code tryPumpOil} 会先用 {@code simulate = true} 试算一次（虚空保护要用），再真抽
 * 一次；两趟都进本方法，所以两趟都必须换成同一个范围，否则"试算说有空间、真抽却更多"会让保护失效。</p>
 */
@Mixin(value = MTEOilDrillBase.class, remap = false)
public abstract class PeGtOilDrillFieldMixin {

    /** 本区块表的流体种类，GT 在自己的 {@code tryFillChunkList} 里从油机所在区块定下（{@code MTEOilDrillBase.java:64}）。 */
    @Shadow
    private Fluid mOil;

    /**
     * 这台油机<b>轮到哪一种流体</b>了：跨种类抽取的下标，{@code 0} 起步，每真抽一次前进一位。
     *
     * <p><b>为什么是油机上的字段而不是某个静态表。</b>轮转是"这一台机器"的状态：两台油机各转各的。字段由 mixin 合并进
     * {@code MTEOilDrillBase}，不存盘——重进世界从第 0 种开始转，这没有语义损失（总要把每一种都轮到）。</p>
     */
    @Unique
    private int pe$fluidCursor;

    /**
     * <b>让"油机站在空白区块上"也能开。</b>GT 的 {@code mOil} 从油机自己那一格读出；那一格没有油田时它永远是 null，
     * {@code tryFillChunkList} 恒 false，机器连"到底了"那一段都进不去——而 5x5 里空 vein 很常见。这里在 GT 判定之前补一手：
     * 被打通区覆盖、但自己那格没油时，把 {@code mOil} 定成这片区域里第一个有油的种类，并直接答"有活干"。此后每一次操作仍由
     * {@link PeOilFieldGuard#pe$pumpWideField} 按轮转决定抽哪一种。
     */
    @Inject(method = "tryFillChunkList()Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$seedKindFromField(CallbackInfoReturnable<Boolean> cir) {
        if (mOil != null) return;
        final MTEOilDrillBase self = (MTEOilDrillBase) (Object) this;
        final IGregTechTileEntity base = self.getBaseMetaTileEntity();
        if (base == null) return;
        final World world = base.getWorld();
        if (world == null || world.isRemote) return;
        final Long center = PeOilFieldGuard.pe$connectionKey(world, base.getXCoord() >> 4, base.getZCoord() >> 4);
        if (center == null) return;
        final Fluid kind = PeOilFieldGuard.pe$firstKind(world, center);
        if (kind == null) return;
        mOil = kind;
        cir.setReturnValue(Boolean.TRUE);
    }

    @Inject(method = "pumpOil(FZ)Lnet/minecraftforge/fluids/FluidStack;", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$pumpWideField(float speed, boolean simulate, CallbackInfoReturnable<FluidStack> cir) {
        final MTEOilDrillBase self = (MTEOilDrillBase) (Object) this;
        final IGregTechTileEntity base = self.getBaseMetaTileEntity();
        if (base == null) return;
        final World world = base.getWorld();
        if (world == null || world.isRemote) return;
        // 种类还没定下来：让 GT 自己先跑一遍（它顺手把 mOil 读出来），下一次抽取再由本 mixin 接管。
        if (mOil == null) return;
        final Long center = PeOilFieldGuard.pe$connectionKey(world, base.getXCoord() >> 4, base.getZCoord() >> 4);
        if (center == null) return;
        // 轮转：一次操作抽一种流体，下一次抽下一种。cursor 由本方法在真抽成功后推进，仿真趟不推进，
        // 所以 GT 的"试算 + 真抽"两趟永远落在同一种油上（虚空保护检查才对得上）。
        final int[] cursor = new int[] { pe$fluidCursor };
        final FluidStack widened = PeOilFieldGuard.pe$pumpWideField(world, center, speed, simulate, cursor);
        if (widened == null) return;
        pe$fluidCursor = cursor[0];
        cir.setReturnValue(widened);
    }
}
