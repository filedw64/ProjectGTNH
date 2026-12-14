package moze_intel.projecte.integration.gt;

import java.lang.reflect.Field;

import cpw.mods.fml.common.Loader;
import net.minecraft.item.ItemStack;

import moze_intel.projecte.utils.PELogger;

/**
 * <b>InfiniStack（{@code infinistack} 1.1.0-beta1）在本模组里的唯一入口</b>：一处检测、三个数值口径、一处纠正它
 * 自己的配置。本类不持有状态、不缓存物品、不碰世界：它回答的每一个问题都是"InfiniStack 在场时这个数字该是多少"。
 *
 * <p><b>检测只有一条正确的路。</b>InfiniStack 的 {@code @Mod(modid = "infinistack")} 在 {@code InfiniStackMod.java:14-17}，
 * 所以 {@link Loader#isModLoaded(String)} 是唯一不会误判的判据；{@code Class.forName} 之类的替代品会在它被
 * 混淆/改包名的版本上答"不在"，而 {@code Loader} 读的是 FML 已经解析过的 mod 列表。</p>
 *
 * <p><b>它改了什么，我们为什么要跟着改。</b>{@code MixinItem} 把每件物品的 {@code getItemStackLimit} 抬到
 * {@code Configurables.maxStackSize}（默认 1_000_000_000，{@code infinistack.cfg} 可改），{@code MixinItemStack} 让
 * {@code ItemStack#getMaxStackSize()} 跟着答同一个值，{@code MixinCommonMetaTileEntity} 又把
 * {@code CommonMetaTileEntity#func_70297_j_}（{@code IInventory#getInventoryStackLimit()}）覆写成同一个数字。于是
 * **一格能放多少**这件事在 InfiniStack 下不再等于 64，而等于它的配置项；本模组里那些写死 {@code 64} 的地方因此
 * 会把它真实给出的容量砍掉三个数量级（最典型的是仓室之间搬物品时只并到 64 就停，或者一次 shift-click 只拿 64）。</p>
 *
 * <p><b>缺席时逐字节等价。</b>三个数值口径在 InfiniStack 不在场时都退化成改动前那些常数的值：
 * {@link #slotCap(ItemStack)} 对任何 {@code getMaxStackSize() <= 64} 的物品等于 {@code min(64, getMaxStackSize())}
 * （见该方法的注释，两个式子逐值相等），{@link #containerLimit()} 等于 64，{@link #saturatedAdd(int, int)} 在两个操作数
 * 都是普通叠数时不可能溢出、结果与直接相加逐位相同。所以本层没有"关掉它"的开关：它自己就是开关。</p>
 *
 * <p><b>为什么是反射而不是 import。</b>InfiniStack 是软依赖：写进依赖会把它变成必装，直接引用它的类字面量则会让
 * 本模组在没有它的整合包里 {@code NoClassDefFoundError}。{@link #configuredLimit()} 与
 * {@link #unclampTransmutationLimit()} 都只在方法体内 {@code Class.forName}，且第一次求值就被 {@code try/catch}
 * 兜住，所以"它不在"和"它改了字段名"都只是同一条兜底路径，不会漏到调用方。</p>
 *
 * <p><b>不 mixin 它。</b>它的 {@code Configurables} 只是一个配置容器，字段是 {@code public static}，反射读写即可；
 * 对它下一条 mixin 只会换来一条加载期耦合，没有任何收益。</p>
 */
public final class PeInfiniStackCompat {

    /** 与 {@code InfiniStackMod.MODID} 一致。 */
    private static final String MODID = "infinistack";
    /** 它的配置容器：{@code maxStackSize} 与 {@code transmutationLimit} 都是这里的 {@code public static int}。 */
    private static final String CONFIGURABLES = "com.phasico.infinistack.helper.Configurables";
    /** 单格上限，默认 {@code 1_000_000_000}，cfg 取值范围 {@code 1..Integer.MAX_VALUE}（{@code Configurables.java:32}）。 */
    private static final String FIELD_MAX_STACK = "maxStackSize";
    /** 转化桌一次能拿多少，默认 64，cfg 取值范围 {@code 1..Integer.MAX_VALUE}（{@code Configurables.java:70}）。 */
    private static final String FIELD_TRANSMUTATION = "transmutationLimit";

    /** InfiniStack 不在场时一格的上限，与改动前那些写死的 {@code 64} 逐值相同。 */
    private static final int VANILLA_LIMIT = 64;

    /** {@link #configured} 的"还没读"哨兵。0 与负数都不是合法配置值（cfg 下界是 1），所以它不会与真值撞车。 */
    private static final int UNREAD = 0;

    /** 三态缓存：{@code null} = 还没求值。{@link Boolean} 不可变，并发求值只会各写一次同一个值，不需要加锁。 */
    private static Boolean loaded;

    /** 那条一次性诊断的闸门，见 {@link #pe$announce()}。 */
    private static boolean announced;

    /** {@link #configuredLimit()} 的缓存：首次求值后固化，失败也固化（失败即 64，不要每次都抛一次）。 */
    private static int configured = UNREAD;

    /** {@link #unclampTransmutationLimit()} 的闸门：每次进 JVM 只真正写一次字段、只留一条日志。 */
    private static boolean transmutationUnclamped;

    private PeInfiniStackCompat() {}

    /**
     * InfiniStack 在不在场。<b>求值一次并缓存</b>，且 {@code Loader} 未就绪（类加载早期、纯 JVM 单测）时一律答
     * {@code false} 而不是抛出去：本层是被几百个 tick 调用的，一次异常会把整个搬运循环带走。
     */
    public static boolean loaded() {
        Boolean cached = loaded;
        if (cached == null) {
            cached = Boolean.valueOf(pe$load());
            loaded = cached;
            if (cached.booleanValue()) pe$announce();
        }
        return cached.booleanValue();
    }

    private static boolean pe$load() {
        try {
            return Loader.isModLoaded(MODID);
        } catch (Throwable t) {
            // 类加载早期 FML 的 mod 列表可能还不存在；这不是错误，答案就是"当它不在"。
            return false;
        }
    }

    /**
     * 首次认出 InfiniStack 时留一行痕迹。<b>只打一次</b>：这条路径每次启动都会走，重复的 INFO 只会把真正的告警淹掉。
     * 它同时把 {@link #configuredLimit()} 的读数记进来，所以下一轮取证时"适配层认出它了"与"读到的是哪个上限"
     * 是同一行证据。
     */
    private static void pe$announce() {
        if (announced) return;
        announced = true;
        try {
            PELogger.logInfo("[ProjectE] InfiniStack detected: slot cap now follows the item (" + containerLimit() + ")");
        } catch (Throwable ignored) {
            // 日志通道坏掉不该影响任何一个调用点。
        }
    }

    /**
     * 一格能放多少件 {@code stack}：<b>问物品自己</b>。
     *
     * <p><b>为什么它就是改动前那个式子。</b>没有 InfiniStack 时物品的 {@code getMaxStackSize()} 落在
     * {@code 1..64}（1.7.10 的常规上限，只有把上限抬到 64 以上的模组才例外），于是在这段区间上
     * {@code max(1, getMaxStackSize())} 与 {@code min(64, getMaxStackSize())} 逐值相等
     * （{@code getMaxStackSize() >= 1} 是 {@code Item} 的契约，所以两个式子都不会落到 0 以下）。
     * 有 InfiniStack 时它答 1e9（或 cfg 里那个值），而这正是那个格子上限真正允许的数量。</p>
     *
     * <p>调用点都已先判过 {@code stack != null}（搬物品的循环据此跳过空格），所以这里不复述那一句：
     * 真漏进来一个 null 时它抛的是与改动前同一处的 {@link NullPointerException}。</p>
     */
    public static int slotCap(ItemStack stack) {
        return Math.max(1, stack.getMaxStackSize());
    }

    /**
     * 饱和加法：{@code a + b} 超出 {@code int} 时夹到端点，而不是回绕成负数。<b>用 {@code long} 算再夹</b>。
     *
     * <p>不写成 {@code a + b > 0 ? a + b : Integer.MAX_VALUE}：那个式子把"结果为正"当成"没溢出"，只要 {@code a}
     * 或 {@code b} 本身是负数（或者 {@code a + b} 恰好回绕成正数）它就答错。用 {@code long} 算一条溢出都不存在，
     * 夹完再窄化成 {@code int}。</p>
     *
     * <p>四条边界（{@code a}, {@code b} -> 结果）：{@code (0, 0) -> 0}；{@code (1_000_000_000, 1_000_000_000) -> 2_000_000_000}
     * （不溢出，不夹）；{@code (Integer.MAX_VALUE, 1) -> Integer.MAX_VALUE}；{@code (Integer.MAX_VALUE, Integer.MAX_VALUE)
     * -> Integer.MAX_VALUE}。下界同样夹在 {@code Integer.MIN_VALUE}：叠数是 int，两个 1e9 相加就到不了下界，但
     * "饱和"这个语义不该只守一头。</p>
     */
    public static int saturatedAdd(int a, int b) {
        final long sum = (long) a + (long) b;
        if (sum > Integer.MAX_VALUE) return Integer.MAX_VALUE;
        if (sum < Integer.MIN_VALUE) return Integer.MIN_VALUE;
        return (int) sum;
    }

    /**
     * 容器自己的 {@code getInventoryStackLimit()} 该答多少：InfiniStack 在场时答<b>它自己配置的那个单格上限</b>，
     * 不在场时答 64。
     *
     * <p><b>为什么答配置值而不是 {@code Integer.MAX_VALUE}。</b>InfiniStack 对整合包里其它容器用的就是
     * {@code Configurables.maxStackSize}（它的 compat-* 模块逐条都是这一句，{@code MixinCommonMetaTileEntity}
     * 就是一例），本模组的占位库存跟那个
     * 口径对齐，就不会出现"GT 仓室能放 1e9、本模组容器只放 64"这种同一格两种答案的局面。玩家把 cfg 改成 256 时，
     * 这里也跟着答 256。</p>
     *
     * <p><b>为什么答一个大数是安全的。</b>这两处覆写在**永远为空的占位库存**上
     * （{@code PEGTHatchPatternContainer#EMPTY} 与 {@code PeIndustrialTableContainer#PE_EMPTY}：
     * {@code getSizeInventory()} 答 0、{@code setInventorySlotContents} 是空实现、{@code getStackInSlot} 恒答 null），
     * 槽位表里那些格子的读写都不落到任何真实物品上，所以上限改大改小都不改变可观察行为。1.7.10 里更一般的那条
     * 保证也指向同一结论：读它的只有 {@code Slot#getSlotStackLimit()}，而真正写进槽位的路径还要与该叠自己的
     * {@code getMaxStackSize()} 取 min，所以上限大于物品上限时物品上限说了算。</p>
     */
    public static int containerLimit() {
        return loaded() ? configuredLimit() : VANILLA_LIMIT;
    }

    /**
     * 它当前配置的单格上限（反射读 {@code Configurables.maxStackSize}）。<b>首次求值后缓存，失败也缓存</b>：
     * 类不在、字段改名、字段不是静态，三种情况都退回 64 并停在那，不会每次调用都抛一次。
     *
     * <p>读到 0 或负数（它的 {@code Configurables.init} 在 cfg 加载异常时字段就停在 0）同样退回 64：一个非正的
     * 格子上限没有任何调用方能用，退化成"没有 InfiniStack"比传一个 0 出去更接近正确。</p>
     */
    public static int configuredLimit() {
        int cached = configured;
        if (cached != UNREAD) return cached;
        cached = pe$readConfiguredLimit();
        configured = cached;
        return cached;
    }

    private static int pe$readConfiguredLimit() {
        try {
            final int value = Class.forName(CONFIGURABLES).getField(FIELD_MAX_STACK).getInt(null);
            return value < 1 ? VANILLA_LIMIT : value;
        } catch (Throwable t) {
            return VANILLA_LIMIT;
        }
    }

    /**
     * 把 InfiniStack 的 {@code transmutationLimit}（默认 64）抬到 {@link Integer#MAX_VALUE}，解掉它对转化桌的两处钳制。
     *
     * <p><b>它钳了哪两处。</b>它的 {@code compat-projecte} 模块里有两条读同一个字段的注入：
     * {@code MixinTransmutationInventory} 用 {@code @Overwrite} 把我们
     * {@code TransmutationInventory#getInventoryStackLimit()} 整个换成这个值；{@code MixinTransmutationContainer}
     * 用 {@code @Redirect} 把 {@code TransmutationContainer#transferStackInSlot} 里那次
     * {@code ItemStack#getMaxStackSize()} 换成 {@code min(transmutationLimit, getMaxStackSize())}。全模块只有这两个
     * 读点，所以改字段就等于同时改那两处。</p>
     *
     * <p><b>为什么必须在 postInit 调。</b>它的 {@code Configurables.init} 跑在自己的 preInit
     * （{@code InfiniStackMod.java:27}，handler 在 {@code :19-33}），会把 cfg 里的值读进这个字段；FML 保证所有 mod 的
     * preInit 都早于任何 mod 的 postInit，所以在这里写不会被它读回去。{@code TransmutationContainer} 打开时的
     * 那次调用是同一函数的第二个入口，只在 postInit 那条路没跑到时才真正写字段（闸门已置位时它什么都不做）。</p>
     *
     * <p><b>幂等、不抛。</b>{@link #transmutationUnclamped} 保证真正写字段与留日志各只发生一次；整个包在
     * {@code try/catch(Throwable)} 里，失败只留一行日志。它不在场时第一句就返回，一个类都不加载。</p>
     */
    public static void unclampTransmutationLimit() {
        if (transmutationUnclamped || !loaded()) return;
        transmutationUnclamped = true;
        try {
            final Field field = Class.forName(CONFIGURABLES).getField(FIELD_TRANSMUTATION);
            final int before = field.getInt(null);
            if (before == Integer.MAX_VALUE) {
                PELogger.logInfo("[ProjectE] InfiniStack transmutation limit already unbounded: " + before);
                return;
            }
            field.setInt(null, Integer.MAX_VALUE);
            PELogger.logInfo("[ProjectE] InfiniStack transmutation limit unclamped: " + before + " -> " + Integer.MAX_VALUE);
        } catch (Throwable t) {
            PELogger.logWarn("[ProjectE] InfiniStack transmutation limit left as configured: " + t);
        }
    }
}
