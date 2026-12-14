package moze_intel.projecte.integration.gt;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import moze_intel.projecte.utils.PELogger;

/**
 * 把 EyeOfHarmonyBuffer（下称 EOHB）里与本模组抢同一批鸿蒙之眼注入点的三个开关压成 {@code false}。
 *
 * <p><b>为什么要在代码里压，而不是让玩家去改配置。</b>EOHB 1.4.6 有三个开关直接坐在鸿蒙之眼的注入点上，它们不是
 * "数值不同"而是"提前 return"：{@code EyeOfHarmonyWorkTime} 在 {@code recipeProcessTimeCalculator} 的 HEAD 就
 * {@code setReturnValue}，{@code EyeOfHarmonySuccessRateControl} 在 {@code recipeChanceCalculator} 的 HEAD 同样
 * cancel——而无量鸿蒙仓的时长与成功率注入读的正是这两个方法的 RETURN
 * （{@code PeGtHarmonyModuleMixin.java:99-104}），被 HEAD 取消之后那段 RETURN 永远不会执行。
 * {@code EOHAstralArrayAmount} 更直接：它换掉 {@code processRecipe} 里同一条 {@code ldc2_w 8637}。
 * 三个开关留着任何一个，"无量鸿蒙仓"这个角色都会看起来半失效，而玩家没有理由知道该去改另一个模组的配置文件。</p>
 *
 * <p><b>只关这三个。</b>EOHB 的流体/气体/物品输入、EU 输出、零电启动等开关落在鸿蒙之眼的其它方法上，与无量鸿蒙仓
 * 没有交集，一个都不碰。</p>
 *
 * <p><b>为什么是反射。</b>EOHB 是可选模组，写进依赖就会把它变成必装；反射查类相当于直接问"这个类在不在"，
 * 模组不在时 {@link #enforce()} 一个字节都不输出、一个字段都不碰。这里不用 {@code Loader.isModLoaded}：
 * 那个判断把这条逻辑绑到 FML 的运行期状态上，而 {@code Class.forName} 回答的是同一个问题，还能在纯 JVM 的单测里跑。</p>
 *
 * <p><b>每次调用都重新读字段，不缓存"已执行"。</b>EOHB 的 {@code /reload} 会重新读配置文件，把字段刷回玩家选的值，
 * 所以"压过一次"不能当结论记住。日志只跟着"这一次真的从 true 写成 false"走，已经压过的那一轮因此天然安静。</p>
 */
public final class PeEyeOfHarmonyBufferCompat {

    /** EOHB 的配置类。模组没装时这个类不存在，所有判断都从"找不到"开始。 */
    private static final String CONFIG_CLASS = "com.EyeOfHarmonyBuffer.Config.MainConfig";

    /**
     * 被压掉的三个开关，顺序即日志顺序。
     *
     * <p>三个都是 EOHB 的 {@code public static boolean}：星阵上限换的是 {@code processRecipe} 的 8637 常量，
     * 另外两个在 HEAD 处取消鸿蒙之眼的成功率与时长计算方法。</p>
     */
    private static final List<String> SUPPRESSED = Collections.unmodifiableList(
        Arrays.asList("EOHAstralArrayAmount", "EOHSuccessRateControls", "EOHWorkTime"));

    /** 已经报过的字段名：这条路径每次进世界都会走，重复的 WARN 只会把真正的告警淹掉。 */
    private static final Set<String> PE_WARNED = Collections.synchronizedSet(new HashSet<String>());

    private PeEyeOfHarmonyBufferCompat() {}

    /** 被压掉的字段名，只读；单测拿它钉住这三个名字。 */
    public static List<String> suppressedFieldNames() {
        return SUPPRESSED;
    }

    /**
     * 压一次。幂等、可重复调用：{@code PECore} 在加载完成与每次进世界时各调一次，覆盖 EOHB 中途 {@code /reload}
     * 把字段刷回 {@code true} 的情况。
     */
    public static void enforce() {
        final Class<?> config = pe$configClass();
        if (config == null) return;
        for (String name : SUPPRESSED) {
            pe$suppress(config, name);
        }
    }

    /** EOHB 的配置类，不在这一侧时 {@code null}：那是"模组没装"，不是错误。 */
    private static Class<?> pe$configClass() {
        try {
            return Class.forName(CONFIG_CLASS, false, PeEyeOfHarmonyBufferCompat.class.getClassLoader());
        } catch (ClassNotFoundException absent) {
            return null;
        } catch (LinkageError broken) {
            // 类在、但装不起来（依赖缺失、版本错位）：仍然按"不在"处理，不把别人的启动问题变成我们的崩溃。
            return null;
        }
    }

    private static void pe$suppress(Class<?> config, String name) {
        final Field field;
        try {
            field = config.getField(name);
        } catch (NoSuchFieldException absent) {
            pe$warnOnce(name, "字段不存在");
            return;
        }
        if (!Modifier.isStatic(field.getModifiers()) || field.getType() != boolean.class) {
            pe$warnOnce(name, "不是 public static boolean");
            return;
        }
        try {
            if (!field.getBoolean(null)) return;
            field.setBoolean(null, false);
            PELogger.logInfo(
                "已关闭 EyeOfHarmonyBuffer 的 %s：鸿蒙之眼的配方时长、成功率与星阵上限由无量鸿蒙仓（角色 23）与天界分歧引擎接管。",
                name);
        } catch (IllegalAccessException locked) {
            pe$warnOnce(name, "不可写");
        }
    }

    private static void pe$warnOnce(String name, String why) {
        if (!PE_WARNED.add(name)) return;
        PELogger.logWarn("EyeOfHarmonyBuffer 的 %s 无法压制（%s）；该功能可能与无量鸿蒙仓冲突。", name, why);
    }
}
