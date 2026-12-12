package moze_intel.projecte.integration.gt;

import java.math.BigInteger;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.Fluid;

import appeng.api.AEApi;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import cpw.mods.fml.common.Loader;

/**
 * <b>这一整套特性里唯一与 AE2FC / Thaumic Energistics 打交道的文件。</b>一次推入的每一样产物在这里被分类，然后按
 * 两条通道出去：<b>物品通道</b>（含流体，见下）与<b>源质</b>（唯一特例）。
 *
 * <p><b>为什么流体走物品通道。</b>{@code ICraftingPatternDetails#getOutputs()} 只给 {@code IAEItemStack[]}，AE2 的合成
 * CPU 也只按物品核销任务；AE2FC 把自己表示的流体包装成<b>物品</b>（{@code ItemFluidDrop}）。所以一个真正的 AE2FC
 * 分子装配室拿到流体产物时做的事就是"把它当物品交给网络"，让 AE2FC 自己的 {@code CoreModHooks.storeFluidItem} 去做
 * 剩下的转换。这里照同一口径：<b>逐项分类，然后当物品注入</b>。<b>没有流体通道这一路，也没有"先流体、被拒再退回 drop"
 * 的两段式</b>——那是两套账，而玩家只会对其中一套收货。</p>
 *
 * <p><b>数量是 {@link BigInteger}，不是 {@code long}。</b>物品交给
 * {@link MTEHatchProjectEBase#pe$storeBulk(ItemStack, BigInteger)}：一次推入、一个缓存条目、一次精确注入，可见的
 * {@code long} 段与溢出段一起交给 AE2（那两段的组合由方块自己维护，{@code 3.95e24} 是一次注入而不是
 * {@code 3.95e24 / Long.MAX_VALUE} 次）。<b>物品产物</b>的数量先乘上端口那一档放大倍数，再封顶 {@link #PE_MAX_AMOUNT}——
 * 封顶是为了让一道乘错的倍数不至于在存档里写下一个要用 GB 才存得下的数字。源质不走这条量尺（见下）。</p>
 *
 * <p><b>源质是唯一的特例。</b>它虽然在 ME 里也是伪流体，但 Thaumic Energistics 把份数记在自己的 monitor 上，物品通道
 * 插不进去，所以它走 {@link PeEssentiaNetwork#pe$insert}（反射，可选依赖不在签名里，见那个类）。<b>源质也不受放大倍数
 * 支配</b>：那条 API 只收 {@code long} 且按 {@code 0.3 AE/份} 计费，乘上 10^18 只会让模拟必然被拒，所以它永远按样板
 * 自身的原始份数交付（理由在 {@code pe$transfer} 的源质那一段）。</p>
 *
 * <p><b>可选依赖的接触面只有这里。</b>AE2FC 与 Thaumic Energistics 的类型<b>只出现在方法体内</b>，而且都在
 * {@code Loader.isModLoaded(...)} 之后：签名、字段、父类里一个都没有。缺 AE2FC 时流体/源质样板在存档里根本不会存在
 * （它们是 AE2FC 编出来的），面元路径只剩纯物品；缺 Thaumic Energistics 时认不出源质，那样产物按普通物品处理——
 * AE2FC 的 drop 在物品通道里本来就是一个物品，不会被静默吞掉。</p>
 *
 * <p><b>原子性由调用方持有。</b>每次推入先整份 {@link #pe$simulate}，再整份 {@link #pe$commit}：前者只读，问的是
 * "这一份接得下吗"；后者真写。两个方法的参数与顺序完全相同，所以"模拟通过、提交却少一件"只可能是网络在两次调用
 * 之间变了。</p>
 */
public final class PeIndustrialOutputs {

    /** 产物是个普通物品：投进制品网络/方块输出缓存的物品通道。 */
    public static final int PE_KIND_ITEM = 0;
    /** 产物是源质：投进 Thaumic Energistics 的 monitor，见 {@link PeEssentiaNetwork#pe$insert}。 */
    public static final int PE_KIND_ESSENTIA = 1;

    /**
     * 一份产物最终数量的封顶：{@code 10^30}。
     *
     * <p>倍数最高是 {@code 10^18}，样板自己的数量最高是 {@code long}（{@code ~1.8e19}），乘积的位数本来没有上界。
     * {@code 10^30} 是一个"仍然荒唐、但一定存得下"的数：{@code BigInteger} 里它只要 13 字节，进缓存、进存档、
     * 进包体都不会因为这一个数字把内存撑爆。它只封顶，从不缩小任何本来更小的数量。</p>
     */
    public static final BigInteger PE_MAX_AMOUNT = BigInteger.TEN.pow(30);

    private PeIndustrialOutputs() {}

    /**
     * 这一项产物属于哪一类：{@link #PE_KIND_ESSENTIA} 当且仅当它是一个被 TE 的 {@code IThEEssentiaGas} 标记过的流体
     * 物品，其余一律 {@link #PE_KIND_ITEM}（{@code null} 也归物品，调用方随后会跳过它）。
     */
    public static int pe$classify(IAEItemStack output) {
        if (output == null) return PE_KIND_ITEM;
        if (!Loader.isModLoaded("ae2fc")) return PE_KIND_ITEM;
        try {
            if (!com.glodblock.github.common.item.ItemFluidDrop.isFluidStack(output)) return PE_KIND_ITEM;
            final IAEFluidStack fluid = com.glodblock.github.common.item.ItemFluidDrop.getAeFluidStack(output);
            final Fluid resolved = fluid == null ? null : fluid.getFluid();
            return PeEssentiaNetwork.pe$isEssentiaFluid(resolved) ? PE_KIND_ESSENTIA : PE_KIND_ITEM;
        } catch (Throwable t) {
            // AE2FC 的解码失败只该让这一项按普通物品处理，不该让整次推入失败。
            PEDiagnostics.note("pe.industrial.classify", t);
            return PE_KIND_ITEM;
        }
    }

    /** 源质产物的 aspect 标签（{@code Aspect#getTag}，与全工程每一张 aspect 表同一个键），非源质或认不出时为 {@code null}。 */
    public static String pe$aspectOf(IAEItemStack output) {
        if (output == null || !Loader.isModLoaded("ae2fc")) return null;
        try {
            if (!com.glodblock.github.common.item.ItemFluidDrop.isFluidStack(output)) return null;
            final IAEFluidStack fluid = com.glodblock.github.common.item.ItemFluidDrop.getAeFluidStack(output);
            return fluid == null ? null : PeEssentiaNetwork.pe$aspectOfFluid(fluid.getFluid());
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.aspect", t);
            return null;
        }
    }

    /**
     * <b>一份产物这一次要注入的精确量</b>：样板自己的那一份数量乘上端口选中的倍数，封顶 {@link #PE_MAX_AMOUNT}。
     *
     * <p>只用在<b>物品通道</b>上。源质不经过这里，也不乘倍数（见 {@code pe$transfer} 的源质分支）：倍数是为"一次产出越过
     * long"的数量准备的，而源质那头是一只按 {@code 0.3 AE/份} 计费的 {@code long}。</p>
     *
     * <p>乘法在 {@code BigInteger} 里做完再夹，所以中间结果不会被任何一个 {@code long} 截断；
     * {@code null} 或非正的倍数按 {@code 1} 算，没有端口的调用方不会凭空放大。</p>
     */
    public static BigInteger pe$amount(long own, BigInteger multiplier) {
        if (own <= 0L) return BigInteger.ZERO;
        final BigInteger factor = multiplier == null || multiplier.signum() <= 0 ? BigInteger.ONE : multiplier;
        final BigInteger exact = BigInteger.valueOf(own).multiply(factor);
        return exact.compareTo(PE_MAX_AMOUNT) > 0 ? PE_MAX_AMOUNT : exact;
    }

    /**
     * <b>全部模拟一遍</b>：物品只问"AE2 认不认得这个栈"（答案 {@code false} 时 {@code pe$storeBulk} 会当场拒绝，
     * 所以它是那条路上唯一的失败原因，网络容量由方块自己的缓存与后续 flush 负责），源质按
     * {@link PeEssentiaNetwork#pe$insert} 的 {@code simulate = true} 真问一次。任一项接不进去就返回 {@code false}，
     * 调用方因此<b>一项都不写</b>——这份"要么全进、要么全不进"是整个结算的原子性来源。
     */
    public static boolean pe$simulate(MTEHatchProjectEBase host, IAEItemStack[] outputs, BigInteger multiplier) {
        return pe$transfer(host, outputs, multiplier, true);
    }

    /**
     * <b>提交</b>：物品走一次精确的 {@code pe$storeBulk}（每个产物一份新副本），源质走 monitor。调用前必须已经有一次
     * 成功的 {@link #pe$simulate}，并且这里返回 {@code false} 之后<b>不允许</b>调用方再返回 {@code false}——那时产物
     * 已经落到网络上了。
     */
    public static boolean pe$commit(MTEHatchProjectEBase host, IAEItemStack[] outputs, BigInteger multiplier) {
        return pe$transfer(host, outputs, multiplier, false);
    }

    /**
     * 两遍，顺序固定：<b>先物品、后源质</b>（源质自带 {@code 0.3 AE/份} 的能源账，最后付）。
     *
     * <p>模拟时任何一项被拒就立刻答 {@code false}；提交时一项被拒不妨碍其余各项继续提交（"一件不丢"优先于"要么全进"），
     * 但整体答案记 {@code false}，由调用方只写诊断、绝不返回 {@code false}。</p>
     */
    private static boolean pe$transfer(MTEHatchProjectEBase host, IAEItemStack[] outputs, BigInteger multiplier,
        boolean simulate) {
        if (host == null || outputs == null || outputs.length == 0) return false;
        boolean everything = true;
        // 第一遍：物品（含 AE2FC 的流体 drop，它在这一路上本来就是一个物品）。
        for (int i = 0; i < outputs.length; i++) {
            final IAEItemStack output = outputs[i];
            if (output == null || output.getStackSize() <= 0L) continue;
            if (pe$classify(output) == PE_KIND_ESSENTIA) continue;
            final ItemStack template = pe$template(output);
            final BigInteger exact = pe$amount(output.getStackSize(), multiplier);
            if (template == null || exact.signum() <= 0) {
                if (simulate) return false;
                PEDiagnostics.note("pe.industrial.template", new IllegalStateException(
                    "no item form for an output of " + output.getStackSize()));
                everything = false;
                continue;
            }
            if (simulate) {
                // 只读：{@code pe$storeBulk} 在 AE2 叫不出这个名字时就是它返回 false 的那一种情形。
                if (!pe$canName(template)) return false;
                continue;
            }
            if (!pe$deliver(host, template, exact)) everything = false;
        }
        // 第二遍：源质，永远最后。
        for (int i = 0; i < outputs.length; i++) {
            final IAEItemStack output = outputs[i];
            if (output == null || output.getStackSize() <= 0L) continue;
            if (pe$classify(output) != PE_KIND_ESSENTIA) continue;
            final String aspect = pe$aspectOf(output);
            // 源质<b>不受倍数支配</b>：TE 的 injectEssentia 只收 long，而且按 0.3 AE/份 计费——乘上 10^18 就是 2.7e18
            // AE，模拟阶段必然被拒，等于默认档下"源质这一路"直接失效。所以这条通道始终按样板自身的原始份数交付。
            // 模拟与提交在这同一个方法里、读的是同一个 output.getStackSize()，不存在"模拟原量、提交乘过量"的错配。
            final long amount = output.getStackSize();
            if (aspect == null || amount <= 0L) {
                // 认得出是源质却叫不出 aspect：这不是"网络不认"，而是接缝缺失，只能在写入之前拒绝。
                if (simulate) return false;
                PEDiagnostics.note("pe.industrial.essentia", new IllegalStateException(
                    "essentia output without a readable aspect tag"));
                everything = false;
                continue;
            }
            final long took = PeEssentiaNetwork.pe$insert(
                host.pe$essentiaGrid(), aspect, amount, host.pe$essentiaMachine(), simulate);
            if (took < amount) {
                if (simulate) return false;
                PEDiagnostics.note("pe.industrial.essentia", new IllegalStateException(
                    "network took " + took + "/" + amount + " " + aspect));
                everything = false;
            }
        }
        return everything;
    }

    /**
     * <b>一份物品产物的一次精确交付。</b>{@link MTEHatchProjectEBase#pe$storeBulk(ItemStack, BigInteger)} 一次收下整个
     * {@code BigInteger}：可见的 {@code long} 与溢出段由方块自己维护，flush 再把它们按精确量交给网络。
     *
     * <p><b>为什么没有第二条路（曾经有一条，写错了）。</b>这里以前在 {@code pe$storeBulk} 答 {@code false} 时退回
     * {@code storePartial}，注释说那是"工业态在推入这一刻已经结束"。那句话不成立：能走到本方法的每一条链都先过了
     * {@code port.functional()}，也就是 {@code pe$industrialMode()} 此刻为真，而
     * {@code pe$roleEnabled == GTHatchConfig.enabled() && !pe$industrialMode() && pe$isOn(role)}——所以
     * {@code pe$storePartial} 第一行那道角色闸门（{@code pe$roleEnabled(ME_OUTPUT_BUS)}）必然答"不"，退回分支一次都进不去。
     * {@code pe$storeBulk} 另外两道拒绝也都不成立：角色位关且非工业态那道与角色闸门同源，量的那道不会触发
     * （{@code pe$unboundedOutput()} 恒真），剩下的"AE2 叫不出这个名字"在模拟阶段的 {@code pe$canName} 已经问过同一句。
     * 退回不是"也许用得上"，而是一段
     * <b>永远不执行、却让人以为产物还有第二条出路</b>的死代码：删掉它，这里的 {@code false} 就只剩一个含义——网络这一次
     * 没有收下，由调用方记诊断（不静默丢件）。</p>
     */
    private static boolean pe$deliver(MTEHatchProjectEBase host, ItemStack template, BigInteger exact) {
        try {
            if (host.pe$storeBulk(template, exact)) return true;
            PEDiagnostics.note("pe.industrial.bulk", new IllegalStateException(
                "pe$storeBulk refused " + exact + " x " + template.getDisplayName()));
            return false;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.bulk", t);
            return false;
        }
    }

    /**
     * 产物那个物品的<b>模板</b>：尺寸归一成 {@code 1}，数量另走 {@link #pe$amount}（它才是可能越过 {@code long} 的那一半）。
     *
     * <p>用 {@code IAEItemStack#getItemStack()} 而不是自己拼一个 {@code new ItemStack(...)}：AE2 自己的转换会带上 NBT，
     * 而样板的产物可以带 NBT（附魔书、容器之类）。</p>
     */
    private static ItemStack pe$template(IAEItemStack output) {
        try {
            final ItemStack stack = output.getItemStack();
            if (stack == null || stack.getItem() == null) return null;
            stack.stackSize = 1;
            return stack;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.template", t);
            return null;
        }
    }

    /** AE2 认不认得这个栈：{@code createItemStack} 是 {@code pe$storeBulk} 内部的第一道拒绝，这里只读地问同一句。 */
    private static boolean pe$canName(ItemStack template) {
        try {
            return template != null && template.getItem() != null
                && AEApi.instance().storage().createItemStack(template) != null;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.name", t);
            return false;
        }
    }
}
