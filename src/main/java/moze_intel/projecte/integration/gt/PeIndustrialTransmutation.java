package moze_intel.projecte.integration.gt;

import java.math.BigInteger;

import net.minecraft.inventory.InventoryCrafting;

import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.storage.data.IAEItemStack;

/**
 * <b>一次 ME 推入的结算体：原子、当场、只此一处。</b>端口（{@link MTEHatchIndustrialPort}）只持有样板并把推入转交过来，
 * 方块只把推入转交给端口，所以"哪些产物、怎么注入、什么时候清空缓冲区、什么时候不许再返回 false"这四个决定都只在这个
 * 类里读得到。
 *
 * <p><b>顺序是固定的，而且每一步都是"写之前拒绝"。</b></p>
 * <ol>
 * <li>端口的 {@code functional()} 为假（桌被拆、配置关）→ {@code false}；</li>
 * <li>读 {@code details.getOutputs()}（空 → {@code false}），输入只用于诊断；</li>
 * <li>逐项分类：物品走进物品通道，源质是唯一特例（{@link PeIndustrialOutputs}）。<b>没有流体通道</b>——AE2 的
 * {@code getOutputs()} 只给 {@code IAEItemStack}，流体在 AE2FC 里本来就是一个物品（{@code ItemFluidDrop}），
 * 这里按真实 AE2FC 分子装配室的口径把它当物品交出去；</li>
 * <li>全部模拟一遍，任何一项注入不了 → {@code false}，<b>什么都没写</b>；</li>
 * <li>提交（物品、然后是源质），每次用新副本；</li>
 * <li>清空合成缓冲区里仍非空的槽；</li>
 * <li>从提交那一刻起<b>任何失败都只记 {@code PEDiagnostics.note}，返回值恒为 {@code true}</b>。</li>
 * </ol>
 *
 * <p><b>为什么第 7 步必须恒 true。</b>AE2 把 {@code false} 读作"什么都没做"并把同一份推入重新派发，一次真实提交
 * 之后返回 false 就会把一份产物变成两份。这不是可以靠重试恢复的错误，所以它不是一个错误。</p>
 *
 * <p><b>没有防重复保护，也不需要。</b>用户明确要求不设任何"防刷"：第 7 步只负责把已经发生的提交如实确认，AE2 自己的
 * 任务核销决定玩家拿到几份。</p>
 *
 * <p><b>数量可以越过 {@code long}。</b>每一份产物都是"样板自己的数量 × 端口那一档放大倍数"，两边相乘与封顶
 * （{@code 10^30}）都在 {@link PeIndustrialOutputs#pe$amount} 里用 {@code BigInteger} 做完，然后一次
 * {@code pe$storeBulk} 交进方块自己的输出缓存——所以一次"2^63 个"的样板是一次注入，不是一个循环。</p>
 *
 * <p><b>没有代价。</b>不查 {@code pe$spectralAmount}（27/28 两行在工业态本来就关）、不扣 EMC、不耗时间；电费由 AE2 的
 * 合成 CPU 按样板自己付。</p>
 */
public final class PeIndustrialTransmutation {

    private PeIndustrialTransmutation() {}

    /**
     * <b>结算一次推入</b>，回答"是否真的发生了"；{@code false} 的含义是"再试一次"，因此它只在没有任何写入时才允许出现。
     *
     * @param host    桌下那座仓室，提供 ME 网络的代理与动作来源
     * @param port    27 格样板区，{@code functional()} 是这里的第一道拒绝
     * @param details 被推入的编码样板
     * @param table   合成 CPU 装好的输入缓冲区（AE2FC 在场时可能是它包过一层的那一个）
     */
    public static boolean pe$craft(MTEHatchProjectEBase host, MTEHatchIndustrialPort port,
        ICraftingPatternDetails details, InventoryCrafting table) {
        if (host == null || port == null || details == null || table == null || !port.functional()) return false;
        try {
            return pe$push(host, port, details, table);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.push", t);
            return false;
        }
    }

    /**
     * 一次推入的本体。第一次写入之前的一切都只读，所以这里任何一步的 {@code false} 都让合成缓冲区、ME 网络与源质账
     * 原样不动；第一次写入之后返回值只能是 {@code true}。
     *
     * <p>放大倍数在<b>这一刻</b>从端口读一次，然后整次推入用同一个值：读两次就会让"模拟的是 10^18、提交的是 10^0"成为
     * 可能（玩家正好在这一 tick 按了按钮）。</p>
     */
    private static boolean pe$push(MTEHatchProjectEBase host, MTEHatchIndustrialPort port,
        ICraftingPatternDetails details, InventoryCrafting table) {
        final IAEItemStack[] outputs = details.getOutputs();
        if (outputs == null || outputs.length <= 0) {
            // 输入只用来让这一行诊断说得清"是哪种样板"，它不参与任何决定。
            final IAEItemStack[] inputs = details.getInputs();
            PEDiagnostics.note("pe.industrial.outputs", new IllegalStateException(
                "pushed pattern has no outputs (inputs " + (inputs == null ? 0 : inputs.length) + ")"));
            return false;
        }
        final BigInteger multiplier = port.pe$multiplier();
        // 全部模拟：任何一项接不进去就整段拒绝，此刻产物与缓冲区都还没动过。
        if (!PeIndustrialOutputs.pe$simulate(host, outputs, multiplier)) return false;
        // 提交与清空自成一段 try：**模拟通过之后的任何异常都不许再变成 false**——false 会让 AE2 把同一份推入重新派发，
        // 一份产物变成两份。所以这一段的失败只记诊断，返回值在段落之外恒为 true。
        try {
            final boolean committed = PeIndustrialOutputs.pe$commit(host, outputs, multiplier);
            if (!committed) {
                PEDiagnostics.note("pe.industrial.commit", new IllegalStateException(
                    "the network took the simulation and then refused part of the commit; the products are already out"));
            }
            pe$clear(table);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.commit", t);
        }
        return true;
    }

    /**
     * 清空合成缓冲区里仍非空的槽：CPU 装的正好是一次配方量，这也是 AE2 / AE2FC 自己推完后的清理口径
     * （{@code CoreModHooks.removeFluidPackets} 随后是空操作）。
     */
    private static void pe$clear(InventoryCrafting table) {
        final int size = table.getSizeInventory();
        for (int i = 0; i < size; i++) {
            if (table.getStackInSlot(i) != null) table.setInventorySlotContents(i, null);
        }
        table.markDirty();
    }
}
