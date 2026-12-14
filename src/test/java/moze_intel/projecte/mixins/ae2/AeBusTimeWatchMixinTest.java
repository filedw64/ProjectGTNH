package moze_intel.projecte.mixins.ae2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.lib.Type;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.AnnotationNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.FieldInsnNode;
import org.spongepowered.asm.lib.tree.LdcInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;
import org.spongepowered.asm.lib.tree.TypeInsnNode;

/**
 * 怀表的 AE2 总线加速接缝：目标类、加进去的接口与方法、注册处，以及"物品类不引用 AE2"这条启动安全前提——
 * 全部从<b>编译产物</b>的字节里读，不去加载它们。
 *
 * <p><b>为什么必须读字节而不是读类。</b>本工程对 AE2 是 {@code compileOnly}，测试 JVM 的 classpath 上没有
 * {@code appeng.*}，也没有 {@code PartSharedItemBus}；而这个接缝真正会坏的方式恰恰是声明层面的：
 * {@code @Mixin} 的目标写错、{@code @Shadow} 写了个不存在的方法名、{@code getMixins()} 漏登记、
 * 或者 {@code TimeWatch} 里不小心留下一个 {@code appeng.*} 的具名引用（那样 AE2 缺席时物品类的静态初始化
 * 就会抛 {@code NoClassDefFoundError}，整包启动失败）。这四种都不需要 AE2 在场就能查出来。
 * 同一手法见 {@code PeGtTargetChamberMixinTest}。</p>
 *
 * <p><b>本文件不覆盖的部分。</b>mixin 真的应用上去之后、{@code doBusWork()} 在同一 tick 内被多调几次是否
 * 真的多搬了东西、以及按件扣费的实际数值，都要一台装了 AE2 的游戏才能问，这里一律标为未验证。</p>
 */
public class AeBusTimeWatchMixinTest {

    /** 被测 mixin。 */
    private static final String MIXIN = "moze_intel/projecte/mixins/ae2/PeTtAeBusMixin";
    /** 它的宿主：两个总线的共同基类（{@code PartImportBus} / {@code PartExportBus} 都继承它）。 */
    private static final String BUS = "Lappeng/parts/automation/PartSharedItemBus;";
    /** mixin 声明实现的接口：怀表侧就是靠它 {@code instanceof} 认领加速目标的。 */
    private static final String ACCELERABLE =
        "moze_intel/projecte/gameObjs/items/timewatch/TimeWatchPaymentContext$Accelerable";
    private static final String MIXIN_DESC = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String SHADOW_DESC = "Lorg/spongepowered/asm/mixin/Shadow;";
    /** 加进宿主类的那一个方法。 */
    private static final String ADVANCE = "timewatch$advance";
    private static final String ADVANCE_DESC = "(I)I";
    /** 被 {@code @Shadow} 的两个成员：无状态工作单元与单轮搬运上限。 */
    private static final String DO_BUS_WORK = "doBusWork";
    private static final String DO_BUS_WORK_DESC = "()Lappeng/api/networking/ticking/TickRateModulation;";
    private static final String ITEMS_TO_SEND = "calculateItemsToSend";
    private static final String ITEMS_TO_SEND_DESC = "()I";
    /** 注册处（注册进 {@code getMixins()} 而不是 json，见该文件的类注释与 #MIXIN-02）。 */
    private static final String PLUGIN = "moze_intel/projecte/mixins/ae2/AEMixinPlugin";
    private static final String MIXIN_NAME = "PeTtAeBusMixin";
    /** 量尺 mixin：挂在网格唯一的对外扣电口上，"这一轮搬了几件"从这里来。 */
    private static final String METER = "moze_intel/projecte/mixins/ae2/PeTtAeEnergyMeterMixin";
    private static final String METER_NAME = "PeTtAeEnergyMeterMixin";
    private static final String ENERGY_GRID = "Lappeng/me/cache/EnergyGridCache;";
    private static final String EXTRACT_DESC =
        "extractAEPower(DLappeng/api/config/Actionable;Lappeng/api/config/PowerMultiplier;)D";
    private static final String INJECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    /** 物品类：它必须一个 {@code appeng.*} 引用都不带。 */
    private static final String TIME_WATCH = "moze_intel/projecte/gameObjs/items/TimeWatch";
    /** 加速器实体：{@code AEIntegration} 的静态嵌套类，只在 AE2 在场时由 {@code register()} 实例化。 */
    private static final String ACCELERATOR =
        "moze_intel/projecte/integration/ae2/AEIntegration$AeBusAccelerator";
    /** 在 AE2 缺席时也会被引入的外层类：它自己一个 {@code appeng.*} 引用都不许有。 */
    private static final String INTEGRATION = "moze_intel/projecte/integration/ae2/AEIntegration";

    private static ClassNode read(String resource) throws Exception {
        final ClassNode node = new ClassNode();
        try (InputStream in = AeBusTimeWatchMixinTest.class.getClassLoader()
            .getResourceAsStream(resource + ".class")) {
            assertNotNull(resource + ".class is not on the test classpath", in);
            new ClassReader(in).accept(node, 0);
        }
        return node;
    }

    private static AnnotationNode annotationOf(List<AnnotationNode> invisible, List<AnnotationNode> visible,
        String desc) {
        final List<AnnotationNode> all = new ArrayList<AnnotationNode>();
        if (invisible != null) all.addAll(invisible);
        if (visible != null) all.addAll(visible);
        for (AnnotationNode annotation : all) {
            if (desc.equals(annotation.desc)) return annotation;
        }
        return null;
    }

    private static Object value(AnnotationNode node, String key) {
        final List<Object> values = node.values;
        if (values == null) return null;
        for (int i = 0; i + 1 < values.size(); i += 2) {
            if (key.equals(values.get(i))) return values.get(i + 1);
        }
        return null;
    }

    /** {@code @Mixin}'s {@code value} 是 Class[]:单个元素在 ASM 里是一个 {@link Type},多个元素是一个 List。 */
    private static List<String> classValues(Object raw) {
        final List<String> answer = new ArrayList<String>();
        if (raw instanceof Type) {
            answer.add(((Type) raw).getDescriptor());
        } else if (raw instanceof List) {
            for (Object item : (List<?>) raw) {
                if (item instanceof Type) answer.add(((Type) item).getDescriptor());
                else if (item != null) answer.add(item.toString());
            }
        } else if (raw != null) {
            answer.add(raw.toString());
        }
        return answer;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (name.equals(method.name) && desc.equals(method.desc)) return method;
        }
        return null;
    }

    /**
     * 目标、接口、方法、两个 {@code @Shadow} 四件套。
     * <p>
     * 目标写错 = mixin 要么不应用（AE2 缺席时正常，AE2 在场时不正常）、要么应用到一个装不下
     * {@code doBusWork} 的类上而启动即崩；{@code @Shadow} 的名字写错 = Mixin 在应用期抛
     * "Shadow method was not located"，同样是启动期失败而不是静默降级——这条用例把这两类提前到构建期。
     */
    @Test
    public void theBusMixinTargetsTheSharedItemBusAndAddsTheAdvanceSeam() throws Exception {
        final ClassNode mixin = read(MIXIN);
        final AnnotationNode annotation = annotationOf(mixin.invisibleAnnotations, mixin.visibleAnnotations,
            MIXIN_DESC);

        assertNotNull("PeTtAeBusMixin 上没有 @Mixin", annotation);
        assertEquals("mixin 的目标必须是两个总线共同的基类",
            java.util.Collections.singletonList(BUS), classValues(value(annotation, "value")));
        assertEquals("目标是 AE2 的类，必须 remap = false", Boolean.FALSE, value(annotation, "remap"));
        assertTrue("mixin 必须实现 Accelerable，加速器才认得出它",
            mixin.interfaces.contains(ACCELERABLE));

        final MethodNode advance = method(mixin, ADVANCE, ADVANCE_DESC);

        assertNotNull("缺少 " + ADVANCE + ADVANCE_DESC, advance);
        assertTrue("advance 必须是 public（Accelerable 的接口方法）",
            (advance.access & Opcodes.ACC_PUBLIC) != 0);

        final MethodNode work = method(mixin, DO_BUS_WORK, DO_BUS_WORK_DESC);
        final MethodNode items = method(mixin, ITEMS_TO_SEND, ITEMS_TO_SEND_DESC);

        assertNotNull("缺少 doBusWork 的 @Shadow", work);
        assertNotNull("缺少 calculateItemsToSend 的 @Shadow", items);
        assertNotNull("doBusWork 必须是 @Shadow 而不是自己实现",
            annotationOf(work.invisibleAnnotations, work.visibleAnnotations, SHADOW_DESC));
        assertNotNull("calculateItemsToSend 必须是 @Shadow",
            annotationOf(items.invisibleAnnotations, items.visibleAnnotations, SHADOW_DESC));
        assertTrue("doBusWork 必须是抽象声明（实现留在两个子类里）",
            (work.access & Opcodes.ACC_ABSTRACT) != 0);
    }

    /**
     * 登记在 {@code AEMixinPlugin#getMixins()} 里。
     * <p>
     * 未登记时这个 mixin 从不应用，而症状只是"绑上去不加速"——与"没写这条分支"完全一样，
     * 属于这一批改动里最难查的失效方式（AGENTS.md §5：{@code compileJava} 不等于生效）。
     * 这里查的是 {@code getMixins()} 方法体里那串常量，也就是 {@code Arrays.asList(...)} 的字面量
     * （不在 {@code <clinit>} 里：它是方法内的局部 {@code Arrays.asList} 调用）。
     */
    @Test
    public void theAdvanceSeamIsRegisteredInTheAeMixinPlugin() throws Exception {
        final ClassNode plugin = read(PLUGIN);
        final MethodNode registry = method(plugin, "getMixins", "()Ljava/util/List;");
        final List<String> registered = new ArrayList<String>();

        assertNotNull("AEMixinPlugin 没有 getMixins()，注册表搬走了？", registry);

        for (AbstractInsnNode insn : registry.instructions.toArray()) {
            if (insn instanceof LdcInsnNode) {
                final Object cst = ((LdcInsnNode) insn).cst;
                if (cst instanceof String) registered.add((String) cst);
            }
        }

        assertTrue("AEMixinPlugin.getMixins() 里没有 " + MIXIN_NAME + "，这条 mixin 永远不会被应用",
            registered.contains(MIXIN_NAME));
        assertTrue("AEMixinPlugin.getMixins() 里没有 " + METER_NAME + "，加速会变成全免费（件数恒 0）",
            registered.contains(METER_NAME));
    }

    /**
     * {@code TimeWatch} 一个 {@code appeng.*} 引用都不许有。
     * <p>
     * 它对 AE2 只有字符串级的接触：{@code AeBusAccelerator.ID} 是编译期常量（JLS 13.1 内联），
     * 所以 {@code equals} 那一句落到字节码里只是一个字符串字面量。这条不变式一旦被破坏（比如有人把
     * {@code getId()} 换成 {@code instanceof AeBusAccelerator}），AE2 缺席的整合包里
     * {@code TimeWatch} 的静态初始化就会抛 {@code NoClassDefFoundError} —— 整包启动失败，
     * 而本工程的 AE2 集成本来只有 {@code AEMixinPlugin} 的门卫与 {@code AEIntegration} 的 modid 分支。
     */
    @Test
    public void theTimeWatchItemCarriesNoAe2OrAcceleratorReference() throws Exception {
        final ClassNode watch = read(TIME_WATCH);

        assertNoReference(watch, "appeng/", "TimeWatch");
        assertNoReference(watch, ACCELERATOR, "TimeWatch");
        // 外层 AEIntegration 同样要在 AE2 缺席时可加载：appeng 引用只允许出现在它的嵌套加速器里
        assertNoReference(read(INTEGRATION), "appeng/", "AEIntegration");
    }

    /**
     * 加速器只认"宿主格上的、被 mixin 加了 Accelerable 的部件"。
     * <p>
     * 认领链路的两个必须项都写在字节码里：{@code IPartHost#getPart(ForgeDirection)} 找部件，
     * {@code TimeWatchPaymentContext$Accelerable} 做 {@code instanceof} 判定。少了前者就找不到部件
     * （总线不是独立方块，挂在 {@code TileCableBus} 上），少了后者就会把任意 AE 部件当成可加速目标。
     */
    @Test
    public void theAcceleratorClaimsPartsThroughThePartHostAndTheAccelerableInterface() throws Exception {
        final ClassNode accelerator = read(ACCELERATOR);
        boolean partHost = false;
        boolean accelerable = false;

        for (MethodNode method : accelerator.methods) {
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn instanceof MethodInsnNode) {
                    final MethodInsnNode call = (MethodInsnNode) insn;

                    if ("appeng/api/parts/IPartHost".equals(call.owner) && "getPart".equals(call.name)) {
                        partHost = true;
                    }
                }

                if (insn instanceof TypeInsnNode) {
                    final TypeInsnNode type = (TypeInsnNode) insn;

                    if (Opcodes.INSTANCEOF == type.getOpcode() && ACCELERABLE.equals(type.desc)) {
                        accelerable = true;
                    }
                }
            }
        }

        assertTrue("AeBusAccelerator 没有通过 IPartHost#getPart 找部件", partHost);
        assertTrue("AeBusAccelerator 没有用 Accelerable 判定可加速目标", accelerable);
    }

    /**
     * 量尺的注入点：{@code EnergyGridCache.extractAEPower(double, Actionable, PowerMultiplier)} 的头部，
     * 且 {@code require = 1}。
     * <p>
     * 这条是整个按件计费的地基：{@code doBusWork()} 不返回件数，件数只能从这里拿。它失效时的症状是
     * "东西在搬、钱没扣"——沉默且对玩家有利，没有人会来报告，所以必须由构建期用例盯着。
     * {@code require} 必须是 1 而不是 0：AE2 改签名时要启动即失败，而不是静默退化。
     */
    @Test
    public void theMeterHooksTheGridPowerEntryWithRequireOne() throws Exception {
        final ClassNode meter = read(METER);
        final AnnotationNode annotation = annotationOf(meter.invisibleAnnotations, meter.visibleAnnotations,
            MIXIN_DESC);

        assertNotNull("PeTtAeEnergyMeterMixin 上没有 @Mixin", annotation);
        assertEquals("量尺必须挂在网格的扣电口上", java.util.Collections.singletonList(ENERGY_GRID),
            classValues(value(annotation, "value")));

        final MethodNode handler = method(meter, "timewatch$meterBusPower",
            "(DLappeng/api/config/Actionable;Lappeng/api/config/PowerMultiplier;"
                + "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V");

        assertNotNull("量尺的处理方法签名不对（它必须与注入点同形 + 一个 CallbackInfoReturnable）", handler);

        final AnnotationNode inject = annotationOf(handler.invisibleAnnotations, handler.visibleAnnotations,
            INJECT_DESC);

        assertNotNull("量尺上没有 @Inject", inject);
        assertEquals("注入点必须是那个三参数重载", EXTRACT_DESC, single(value(inject, "method")));
        assertEquals("require 必须是 1：AE2 改形状时启动即失败，而不是静默不计数",
            Integer.valueOf(1), single(value(inject, "require")));
    }

    private static void assertNoReference(ClassNode node, String needle, String what) {
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                final String reference = reference(insn);

                assertTrue(what + "." + method.name + method.desc + " 里出现了 " + needle
                    + " 的引用（" + reference + "）：AE2 缺席时这个类会 NoClassDefFoundError",
                    reference == null || reference.indexOf(needle) < 0);
            }
        }
    }

    /** 注解的数组型成员：单个元素在 ASM 里可能是元素本身，也可能是一层 List，两种都读。 */
    private static Object single(Object member) {
        if (member instanceof List) {
            final List<?> list = (List<?>) member;

            return list.isEmpty() ? null : list.get(0);
        }

        return member;
    }

    /** 一条指令可能引用的类型/成员全名，没有就 null。 */
    private static String reference(AbstractInsnNode insn) {
        if (insn instanceof MethodInsnNode) {
            final MethodInsnNode call = (MethodInsnNode) insn;

            return call.owner + "." + call.name + call.desc;
        }

        if (insn instanceof FieldInsnNode) {
            final FieldInsnNode field = (FieldInsnNode) insn;

            return field.owner + "." + field.name + field.desc;
        }

        if (insn instanceof TypeInsnNode) return ((TypeInsnNode) insn).desc;

        if (insn instanceof LdcInsnNode) {
            final Object cst = ((LdcInsnNode) insn).cst;

            if (cst instanceof Type) return ((Type) cst).getDescriptor();
            if (cst instanceof String) return (String) cst;
        }

        return null;
    }
}
