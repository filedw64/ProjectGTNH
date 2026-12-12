package moze_intel.projecte.mixins.ae2;

import moze_intel.projecte.integration.ae2.CarryN;

import net.minecraft.inventory.InventoryCrafting;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * N（一次 pushPattern 携带几条配方）的物理载体：挂在被推给机器的那张 {@link InventoryCrafting} 上，而不是机器方块上的
 * 一个字段。
 *
 * <p>为什么不拿 TileParallelAssembler.setAssemblerSize 当"主"载体（该入口原样保留，仍是真正的投递通道，见
 * 695 me/cluster/implementations/CraftingCPUCluster.java:868 {@code medium.pushPattern(details, craftingInventory)}）：
 * 拆分 CPU 的多条 lane 在同一个 tick 里依次 push，"set 与 push 之间"理论上可以插进另一条 lane 的一次 set，让 A 的 N
 * 被 B 的 N 顶掉。{@link InventoryCrafting} 是 pushPattern 的实参、由调用方现场 new 出来（695 :822-823）、只喂给
 * 这一次 push，物理上不可交错：写进它之后读回来的一定还是自己写进去的那个值。science 用的是同一招（science
 * utils/LargeInventoryCrafting.java:5-7 定义接口、science mixins/early/Minecraft/MixinInventoryCrafting.java:11-25
 * 挂字段）。
 *
 * <p>没被写过的表读出来必须是一条配方（1），所以归一化放在读方法里而不是字段初始值里：字段默认 0，读方法把 0 与
 * 负数都读成 1。这样即便本 mixin 的字段初始化没有被合进构造器，没写过的表也不会被读成 0。
 */
@Mixin(InventoryCrafting.class)
public abstract class InventoryCraftingMixin implements CarryN {
    @Unique private long pe$assemblerSize;

    @Override public void pe$assemblerSize(long n) {
        pe$assemblerSize = n < 1L ? 1L : n;
    }

    @Override public long pe$assemblerSize() {
        return pe$assemblerSize < 1L ? 1L : pe$assemblerSize;
    }
}

