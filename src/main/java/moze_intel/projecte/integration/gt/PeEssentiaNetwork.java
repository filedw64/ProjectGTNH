package moze_intel.projecte.integration.gt;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

import cpw.mods.fml.common.Loader;

/**
 * <b>The Thaumic Energistics seam: essentia out of an ME network, reached by reflection only.</b> Nothing here names a
 * Thaumic Energistics type in a signature or an import - the interface, the monitor method and AE2's helpers are
 * resolved by name at runtime - so this build keeps compiling, loading and running with Thaumic Energistics absent.
 *
 * <p><b>Why reflection and not a dependency.</b> {@code dependencies.gradle} carries no Thaumic Energistics artifact,
 * and adding one just to ask a network for essentia would turn an optional mod into a required one. The seam is
 * therefore a probe plus a handful of cached {@code Class}, {@code Method} and {@code Constructor} handles:
 * {@link #pe$present()} asks {@code Loader.isModLoaded} <em>and</em> resolves every class, so "the mod is listed but its
 * classes are not linkable" answers false instead of throwing later.</p>
 *
 * <p><b>What TE actually exposes.</b> There is no custom AE2 storage channel behind essentia: essentia rides the stock
 * fluid channel as a pseudo fluid, and the network side is one grid cache. {@code grid.getCache(IEssentiaGrid.class)}
 * answers an {@code IEssentiaGrid}, which <em>is</em> an {@code IMEEssentiaMonitor} ({@code IEssentiaGrid.java:11-13}
 * declares {@code extends IGridCache, IMEEssentiaMonitor}), and the one call this seam makes is
 * {@code extractEssentia(Aspect, long, Actionable, BaseActionSource, boolean)} - it answers the amount actually taken,
 * never the amount asked for ({@code IMEEssentiaMonitor.java:38-47}).</p>
 *
 * <p><b>The four arguments that are not numbers.</b> The aspect comes from {@code Aspect.getAspect(String)}, keyed by the
 * very {@code Aspect.getTag()} string this package already uses for every aspect table it publishes, so no aspect object
 * ever crosses the seam. The mode is {@code Actionable.SIMULATE} when the caller only asks and {@code MODULATE} when it
 * really takes ({@code simulate}). The source is {@code new MachineSource(machine)} - the same construction TE's own
 * tiles use ({@code TileProviderBase.java:97}) - which is why the caller hands in the machine it acts as. And
 * {@code powered} is always {@code true}: TE then charges 0.3 AE per unit of essentia, so a caller with no power gets
 * nothing, which is the honest answer rather than a free draw.</p>
 *
 * <p><b>Nothing here throws.</b> A missing class, a proxy that answers no grid, a machine that is not an
 * {@code IActionHost}, an unpowered network - every one of them ends in {@code 0} taken and, when it is worth a line, one
 * {@link PEDiagnostics} entry. A caller can therefore treat the answer as "this much essentia, possibly none" and does
 * not need a try block of its own.</p>
 */
public final class PeEssentiaNetwork {

    /** The mod this seam speaks to. Listed under this id in the pack's own mod list. */
    private static final String MOD_ID = "ThaumicEnergistics";

    /** TE's grid cache; it is also the monitor, so one name answers both the cache lookup and the extraction. */
    private static final String ESSENTIA_GRID = "thaumicenergistics.api.grid.IEssentiaGrid";

    /** Thaumcraft's aspect registry: one static lookup from the tag strings this package already stores. */
    private static final String ASPECT = "thaumcraft.api.aspects.Aspect";

    /** AE2's storage access mode, and the two constants this seam uses. */
    private static final String ACTIONABLE = "appeng.api.config.Actionable";
    private static final String ACTION_SIMULATE = "SIMULATE";
    private static final String ACTION_MODULATE = "MODULATE";

    /** AE2's "this machine did it" action source, and the two types its constructor and the call need. */
    private static final String MACHINE_SOURCE = "appeng.api.networking.security.MachineSource";
    private static final String ACTION_HOST = "appeng.api.networking.security.IActionHost";
    private static final String BASE_ACTION_SOURCE = "appeng.api.networking.security.BaseActionSource";

    /** AE2's grid, and the node accessor a machine answers when the caller cannot hand a grid in directly. */
    private static final String GRID = "appeng.api.networking.IGrid";
    private static final String ACTIONABLE_NODE = "getActionableNode";
    private static final String GET_GRID = "getGrid";
    private static final String GET_CACHE = "getCache";

    /** The one method this seam calls on the network; the monitor's own name, with its five parameter types. */
    private static final String EXTRACT = "extractEssentia";

    /** The write half of the same monitor, with exactly the same five parameter types as {@link #EXTRACT}. */
    private static final String INJECT = "injectEssentia";

    /**
     * TE 用来标记"这个流体是源质"的接口：{@code GaseousEssentia extends Fluid implements IThEEssentiaGas}。
     * 检测源质靠这个标记，不靠流体名字里的字符串。
     */
    private static final String ESSENTIA_GAS = "thaumicenergistics.api.IThEEssentiaGas";
    /** {@code IThEEssentiaGas#getAspect}：从那个流体拿到 Aspect。 */
    private static final String GAS_ASPECT = "getAspect";
    /** {@code Aspect#getTag}：与本包每一张 aspect 表同一个键，所以 aspect 对象从不跨过这道缝。 */
    private static final String ASPECT_TAG = "getTag";

    /** Not {@code Boolean} so the field stays a cached answer for ever; {@code null} means "not asked yet". */
    private static Boolean pe$present;

    private static boolean pe$resolved;
    /** The cache class asked for by {@code IGrid.getCache}, and the type {@link #pe$gridOf(Object)} answers. */
    private static Class<?> pe$gridApi;
    private static Class<?> pe$gridClass;
    /** {@code Actionable}, whose constants are matched by name. */
    private static Class<?> pe$actionableClass;
    private static Constructor<?> pe$machineSource;
    private static Method pe$extract;
    private static Method pe$aspectOf;
    /**
     * {@code injectEssentia}，与 {@link #pe$extract} 同签名；老一点的 TE 没有它时这里是 {@code null}，而那<b>只影响注入</b>
     * ——抽取照旧可用，所以它自己一段 try/catch，不与主解析绑在一起。
     */
    private static Method pe$inject;
    /** {@code IThEEssentiaGas}，源质流体的标记接口；TE 没有它时为 {@code null}，于是认不出源质（按普通物品处理）。 */
    private static Class<?> pe$essentiaGas;
    /** {@code IThEEssentiaGas#getAspect}，以及 {@code Aspect#getTag}；两个都与 {@link #pe$essentiaGas} 同生共死。 */
    private static Method pe$gasAspect;
    private static Method pe$aspectTag;

    private PeEssentiaNetwork() {}

    /**
     * Whether this build can talk to a Thaumic Energistics network: the mod is loaded <em>and</em> every class this seam
     * names resolves. Answered once and cached - a mod cannot appear or disappear while the game runs, and a caller in a
     * tick loop must not pay a {@code Class.forName} per tick.
     *
     * <p>{@code false} is the neutral answer and never an error: with TE absent this seam is simply inert, exactly as
     * {@code PeThaumcraftRecipes} answers empty lists when Thaumcraft is absent.</p>
     */
    public static boolean pe$present() {
        final Boolean cached = pe$present;
        if (cached != null) return cached.booleanValue();
        boolean present;
        try {
            present = Loader.isModLoaded(MOD_ID) && pe$resolve();
        } catch (Throwable noFml) {
            // No FML at all (a plain JVM): the mod cannot be there either.
            present = false;
        }
        pe$present = Boolean.valueOf(present);
        return present;
    }

    /**
     * The {@code IGrid} behind a machine's grid node, or {@code null} when the argument answers none.
     *
     * <p>Three shapes are accepted, in this order, so a caller does not have to know which one it holds: an argument that
     * already <em>is</em> a grid is handed straight back, an {@code IGridHost} tile answers {@code getGrid()}, and an
     * {@code IActionHost} machine answers {@code getActionableNode().getGrid()}. A {@code null} answer means "this object
     * is not on a network", which is the normal state of a machine placed before its cable.</p>
     */
    public static Object pe$gridOf(Object proxyOrNode) {
        if (proxyOrNode == null || !pe$present()) return null;
        try {
            if (pe$gridClass.isInstance(proxyOrNode)) return proxyOrNode;
            final Object direct = pe$callOrNull(proxyOrNode, GET_GRID);
            if (pe$gridClass.isInstance(direct)) return direct;
            final Object node = pe$callOrNull(proxyOrNode, ACTIONABLE_NODE);
            if (node == null) return null;
            final Object viaNode = pe$callOrNull(node, GET_GRID);
            return pe$gridClass.isInstance(viaNode) ? viaNode : null;
        } catch (Throwable failed) {
            PEDiagnostics.note("essentia grid lookup", failed);
            return null;
        }
    }

    /**
     * Draws essentia out of the network behind {@code grid}, aspect by aspect: <b>the amount actually extracted</b>, or
     * {@code 0} for everything from a {@code null} grid to an unpowered network.
     *
     * <p>The call is TE's own {@code extractEssentia(aspect, amount, mode, source, true)}: {@code Actionable.SIMULATE}
     * when {@code simulate} is true and {@code Actionable.MODULATE} when it is not, so the two answers a caller needs -
     * "could this be taken" and "take it" - go through one code path and cannot disagree about the amount.
     * {@code machine} becomes the {@code MachineSource} of the request (TE's own tiles build theirs the same way), which
     * is what makes the draw attributable to a machine rather than anonymous.</p>
     *
     * <p><b>{@code powered} is always true.</b> TE then charges 0.3 AE per unit of essentia against the network's
     * energy, respecting the mode: a simulate costs nothing and takes nothing, a modulate pays and moves. The answer is
     * clamped to {@code [0, amount]} - a network cannot hand back more than was asked, and a negative answer is not an
     * amount - and any failure along the way (a grid that is not a subgrid of the cache, an aspect tag TE does not know,
     * a machine that is not an {@code IActionHost}) ends in {@code 0} with one diagnostic line.</p>
     */
    public static long pe$extract(Object grid, String aspectTag, long amount, Object machine, boolean simulate) {
        if (grid == null || machine == null || aspectTag == null || aspectTag.isEmpty() || amount <= 0L) return 0L;
        if (!pe$present()) return 0L;
        try {
            final Object monitor = pe$monitor(grid);
            if (monitor == null) return 0L;
            final Object aspect = pe$aspectOf.invoke(null, aspectTag);
            if (aspect == null) {
                PEDiagnostics.mark("essentia aspect unknown: " + aspectTag);
                return 0L;
            }
            final Object mode = pe$actionable(simulate);
            if (mode == null) return 0L;
            final Object source = pe$machineSource.newInstance(machine);
            final Object taken = pe$extract.invoke(monitor, aspect, Long.valueOf(amount), mode, source, Boolean.TRUE);
            if (!(taken instanceof Number)) return 0L;
            final long got = ((Number) taken).longValue();
            if (got <= 0L) return 0L;
            return got > amount ? amount : got;
        } catch (Throwable failed) {
            PEDiagnostics.note("essentia extraction", failed);
            return 0L;
        }
    }

    /**
     * <b>把源质注进网络</b>：与 {@link #pe$extract} 完全镜像的一笔账，返回<b>实际注入量</b>（{@code injectEssentia} 的实现
     * 逐条读过：返回值 = {@code amount - 未注入部分}）。
     *
     * <p>{@code powered} 恒 {@code true}：TE 会按 {@code 0.3 AE × 份数} 从网格的能量里扣，扣不起就一份都不注入并返回
     * {@code amount}。{@code simulate} 走 {@code Actionable.SIMULATE}，所以"能不能接"与"接进去"永远同一个判断。</p>
     */
    public static long pe$insert(Object grid, String aspectTag, long amount, Object machine, boolean simulate) {
        if (grid == null || machine == null || aspectTag == null || aspectTag.isEmpty() || amount <= 0L) return 0L;
        if (!pe$present() || pe$inject == null) return 0L;
        try {
            final Object monitor = pe$monitor(grid);
            if (monitor == null) return 0L;
            final Object aspect = pe$aspectOf.invoke(null, aspectTag);
            if (aspect == null) {
                PEDiagnostics.mark("essentia aspect unknown: " + aspectTag);
                return 0L;
            }
            final Object mode = pe$actionable(simulate);
            if (mode == null) return 0L;
            final Object source = pe$machineSource.newInstance(machine);
            final Object given = pe$inject.invoke(monitor, aspect, Long.valueOf(amount), mode, source, Boolean.TRUE);
            if (!(given instanceof Number)) return 0L;
            final long got = ((Number) given).longValue();
            if (got <= 0L) return 0L;
            return got > amount ? amount : got;
        } catch (Throwable failed) {
            PEDiagnostics.note("essentia injection", failed);
            return 0L;
        }
    }

    /** 这个流体是不是源质：{@link #pe$aspectOfFluid} 认得出就是。缺 TE 时恒 {@code false}（那样产物按普通物品处理）。 */
    public static boolean pe$isEssentiaFluid(Object fluid) {
        return pe$aspectOfFluid(fluid) != null;
    }

    /**
     * 源质流体的 aspect 标签，不是源质（或 TE 不在、认不出）时为 {@code null}。
     *
     * <p>判据是 TE 自己的标记接口（{@code GaseousEssentia extends Fluid implements IThEEssentiaGas}），不是流体名字里
     * 的字符串：一个模组注册的"看起来像源质"的流体不会被误认。</p>
     */
    public static String pe$aspectOfFluid(Object fluid) {
        // pe$present 在这里也是"解析引擎"：标记接口与两个访问器都是它解析出来的，所以这一句同时保证了第一次问就有答案。
        if (fluid == null || !pe$present()) return null;
        if (pe$essentiaGas == null || !pe$essentiaGas.isInstance(fluid)) return null;
        try {
            final Object aspect = pe$gasAspect.invoke(fluid);
            if (aspect == null) return null;
            final Object tag = pe$aspectTag.invoke(aspect);
            return tag instanceof String ? (String) tag : null;
        } catch (Throwable failed) {
            PEDiagnostics.note("essentia fluid probe", failed);
            return null;
        }
    }

    /** The monitor behind {@code grid}: the argument itself when it already is one, else the grid's own cache. */
    private static Object pe$monitor(Object grid) throws Exception {
        if (pe$gridApi.isInstance(grid)) return grid;
        final Method cache = grid.getClass().getMethod(GET_CACHE, Class.class);
        return cache.invoke(grid, pe$gridApi);
    }

    /** The {@code Actionable} constant for one call, matched by name so no raw {@code Enum.valueOf} cast is needed. */
    private static Object pe$actionable(boolean simulate) {
        final String wanted = simulate ? ACTION_SIMULATE : ACTION_MODULATE;
        final Object[] constants = pe$actionableClass.getEnumConstants();
        if (constants == null) return null;
        for (Object constant : constants) {
            if (constant instanceof Enum && wanted.equals(((Enum<?>) constant).name())) return constant;
        }
        return null;
    }

    /** One no-argument call on {@code target}, or {@code null} when the method does not exist there. */
    private static Object pe$callOrNull(Object target, String method) {
        try {
            final Method found = target.getClass().getMethod(method);
            return found.invoke(target);
        } catch (NoSuchMethodException absent) {
            return null;
        } catch (Throwable failed) {
            PEDiagnostics.note("essentia grid lookup: " + method, failed);
            return null;
        }
    }

    /**
     * Resolves and caches every handle this seam needs; {@code false} when any of them is not on the classpath, which is
     * what {@code pe$present()} reports. Resolved once, under the class lock, because two tiles may ask on the same tick.
     */
    private static synchronized boolean pe$resolve() {
        if (pe$resolved) return true;
        try {
            final Class<?> gridApi = Class.forName(ESSENTIA_GRID);
            final Class<?> aspect = Class.forName(ASPECT);
            final Class<?> actionable = Class.forName(ACTIONABLE);
            final Class<?> source = Class.forName(BASE_ACTION_SOURCE);
            final Class<?> host = Class.forName(ACTION_HOST);
            final Constructor<?> machineSource = Class.forName(MACHINE_SOURCE).getConstructor(host);
            final Method extract = gridApi.getMethod(EXTRACT, aspect, long.class, actionable, source, boolean.class);
            final Method aspectOf = aspect.getMethod("getAspect", String.class);
            final Class<?> grid = Class.forName(GRID);
            pe$gridApi = gridApi;
            pe$actionableClass = actionable;
            pe$machineSource = machineSource;
            pe$extract = extract;
            pe$aspectOf = aspectOf;
            pe$gridClass = grid;
            // 注入与"认不认得出源质"各自一段：这两样缺了只该关掉它们自己，不该把抽取一起带走（抽取是既有行为）。
            pe$inject = pe$resolveInject(gridApi, aspect, actionable, source);
            pe$resolveGasType(aspect);
            pe$resolved = true;
            return true;
        } catch (Throwable absent) {
            PEDiagnostics.note("essentia seam unresolved", absent);
            return false;
        }
    }

    /**
     * {@code injectEssentia} 的句柄，或者 {@code null}——一个没有它的 TE 版本只该让注入答 0，不该让抽取失效，所以这一段
     * 自带 try/catch 而不是并进 {@link #pe$resolve} 的主解析。
     */
    private static Method pe$resolveInject(Class<?> gridApi, Class<?> aspect, Class<?> actionable, Class<?> source) {
        try {
            return gridApi.getMethod(INJECT, aspect, long.class, actionable, source, boolean.class);
        } catch (Throwable absent) {
            PEDiagnostics.note("essentia injectEssentia unresolved", absent);
            return null;
        }
    }

    /**
     * 源质流体的标记接口与它的两个访问器；同样自带 try/catch：认不出源质只会让那些产物按普通物品处理，而这是本特性允许的
     * 降级（见 {@code PeIndustrialOutputs}），不是一次装载失败。
     */
    private static void pe$resolveGasType(Class<?> aspect) {
        try {
            final Class<?> gas = Class.forName(ESSENTIA_GAS);
            pe$gasAspect = gas.getMethod(GAS_ASPECT);
            pe$aspectTag = aspect.getMethod(ASPECT_TAG);
            pe$essentiaGas = gas;
        } catch (Throwable absent) {
            PEDiagnostics.note("essentia gas interface unresolved", absent);
            pe$essentiaGas = null;
            pe$gasAspect = null;
            pe$aspectTag = null;
        }
    }
}
