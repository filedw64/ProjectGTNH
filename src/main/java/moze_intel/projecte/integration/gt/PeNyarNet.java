package moze_intel.projecte.integration.gt;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * <b>组网池的入口</b>：频率 → 池，频率 → 成员方块。
 *
 * <p><b>两张表，两种寿命。</b>池（{@link #pe$pool(int)}）按频率全局共享并随存档走（{@link PeNyarWorldData}）；成员表
 * （{@link #pe$join} / {@link #pe$leave}）只是"现在有哪些方块登记着这个频率"的运行时索引，<b>不写档</b>——方块自己知道它
 * 登记的是哪个频率，重启后重新登记即可，把坐标写进存档反而会留下已经拆掉的方块。</p>
 *
 * <p><b>频率的合法范围</b>：{@link #PE_MIN_FREQ}..{@link #PE_MAX_FREQ}，{@code 0} 表示"未填"。所有入口都先过
 * {@link #pe$clamp(int)}，于是 {@code 32768} 与 {@code 32767} 是同一个池、同一张成员表，越界的输入不可能在内存里
 * 造出第二份状态。</p>
 *
 * <p><b>写盘通知在 {@link #pe$touch()} 一处。</b>池与白名单每改一次都叫它，它转手叫存档记录的 {@code markDirty()}；
 * 没有世界/服务端时（{@link PeNyarWorldData#pe$get()} 那份不落盘的记录）静默通过，不抛异常——客户端和读档前的自检
 * 都要能走到这里。</p>
 */
public final class PeNyarNet {

    /** 最小合法频率；{@code 0} 留给"未填"。 */
    public static final int PE_MIN_FREQ = 1;
    /** 最大合法频率（{@code short} 的正半区）。 */
    public static final int PE_MAX_FREQ = 32767;

    /** 频率 → 登记着的方块。运行时索引，不写档。 */
    private static final Map<Integer, Set<MTEHatchProjectEBase>> pe$memberTable = new LinkedHashMap<>();

    private PeNyarNet() {}

    /** GT fill returns the offered amount without changing the caller. The pool takes a simulate flag. */
    static int fill(int amount, boolean doFill, java.util.function.Predicate<Boolean> store) {
        return amount > 0 && store.test(!doFill) ? amount : 0;
    }

    /** Role 3 supplies both input channels. Roles 4 and 5 supply their respective outputs. */
    static boolean provides(HatchRole role) {
        return role == HatchRole.DUAL_INPUT_ME || role == HatchRole.ME_OUTPUT_BUS || role == HatchRole.ME_OUTPUT_HATCH;
    }

    static boolean managed(HatchRole role, boolean grouped) {
        return grouped && (provides(role) || role == HatchRole.PATTERN_INPUT);
    }

    static boolean effective(HatchRole role, boolean switchedOn, boolean grouped) {
        if (!grouped) return switchedOn;
        if (role == HatchRole.PATTERN_INPUT) return false;
        return switchedOn || provides(role);
    }

    /** {@code freq <= 0} 答 0（未填）；{@code > PE_MAX_FREQ} 夹到 {@link #PE_MAX_FREQ}；其余原样。 */
    public static int pe$clamp(int freq) {
        if (freq <= 0) return 0;
        return freq > PE_MAX_FREQ ? PE_MAX_FREQ : freq;
    }

    /** {@code freq <= 0} 答 {@code null}；否则按需创建，同频同对象，<b>永不返回 {@code null}</b>（{@code freq > 0} 时）。 */
    public static PeNyarPool pe$pool(int freq) {
        final int key = pe$clamp(freq);
        if (key <= 0) return null;
        return PeNyarWorldData.pe$get().pe$pool(key);
    }

    /** 池或白名单改过之后的通知入口：让存档记录脏掉。没有服务端时静默通过。 */
    static void pe$touch() {
        PeNyarWorldData.pe$get().markDirty();
    }

    /** 把一台方块登记进某频率的成员表（幂等）。频率非法或方块为 {@code null} 时什么都不做。 */
    public static void pe$join(int freq, MTEHatchProjectEBase member) {
        final int key = pe$clamp(freq);
        if (key <= 0 || member == null) return;
        Set<MTEHatchProjectEBase> members = pe$memberTable.get(key);
        if (members == null) {
            members = Collections.newSetFromMap(new WeakHashMap<MTEHatchProjectEBase, Boolean>());
            pe$memberTable.put(key, members);
        }
        members.add(member);
    }

    /** 从成员表摘掉一台方块；最后一名成员走掉时整条频率记录一起消失。 */
    public static void pe$leave(int freq, MTEHatchProjectEBase member) {
        final int key = pe$clamp(freq);
        if (key <= 0 || member == null) return;
        Set<MTEHatchProjectEBase> members = pe$memberTable.get(key);
        if (members == null || !members.remove(member)) return;
        if (members.isEmpty()) pe$memberTable.remove(key);
    }

    /** 该频率的成员快照，<b>永不为 {@code null}</b>；顺序不做保证。 */
    public static MTEHatchProjectEBase[] pe$members(int freq) {
        Set<MTEHatchProjectEBase> members = pe$memberTable.get(pe$clamp(freq));
        if (members == null || members.isEmpty()) return new MTEHatchProjectEBase[0];
        return members.toArray(new MTEHatchProjectEBase[members.size()]);
    }
}
