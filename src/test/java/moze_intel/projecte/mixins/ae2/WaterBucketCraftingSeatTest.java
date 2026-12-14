package moze_intel.projecte.mixins.ae2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.lib.tree.AnnotationNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.FieldNode;
import org.spongepowered.asm.lib.tree.MethodNode;

/**
 * 暗物质桶顶替水桶进合成台的「席位」：两个 mixin 各自的目标、注入方法名、锚的形态、注册的两处门，以及 B2 那个漏洞的
 * 回归闸门——全部读<b>编译产物字节</b>。
 *
 * <p><b>为什么读字节而不是读类。</b>本仓库编译期只有 GregTech / 原版的 {@code compileOnly} 依赖，测试 JVM 里没有
 * {@code SlotCrafting} 也没有 {@code CraftingManager} 可加载；而这里要守的东西（目标类名、注入方法名、{@code @At} 的
 * 形态、某个方法还在不在）恰好就是 class 文件里的字符串与声明——写错一个字符，实机上是"卡在 Initializing game"或者
 * "静默不应用"，两种都不是 {@code compileJava} 能发现的。同一手法见 {@code PeGtTargetChamberMixinTest}。</p>
 *
 * <p><b>锚的形态为什么单独成一条断言。</b>本工程实测过：{@code @At} 的 {@code target} 一旦点名 {@code net.minecraft}
 * 成员，refmap 里没有对应条目（{@code reobfJar} 只重映射代码，插件注册的 mixin 不在 refmap 里），Mixin 扫不到注入点，
 * 变换在 {@code Initializing game} 阶段直接抛 {@code InjectionError}。所以"这里只许有 HEAD / RETURN、不许有 target"
 * 是一条独立的纪律，不是实现细节。</p>
 *
 * <p><b>没被这条测试覆盖的部分。</b>真实合成台里「水桶配方命中 → 扣水 → 不再匹配」的完整链路、批量 Shift 连做依赖
 * {@code Container.retrySlotClick} 递归这一点、以及"红物质桶配方在桶里有水时不再返还桶"——三条都只有静态推理，需要
 * 进游戏才能定论。</p>
 */
public class WaterBucketCraftingSeatTest {

    /** 两个 mixin：包名写死 {@code mixins.ae2}（目录名不可信，#MIXIN-01），文件也在 {@code mixins/ae2} 下。 */
    private static final String CRAFTING_MANAGER_MIXIN =
            "moze_intel/projecte/mixins/ae2/CraftingManagerWaterBucketMixin";
    private static final String SLOT_CRAFTING_MIXIN =
            "moze_intel/projecte/mixins/ae2/SlotCraftingWaterBucketMixin";
    /** 替身网格与账本：必须在 mixin 包外面，注入体才能直接 {@code new}/{@code static} 调用它们。 */
    private static final String GRID = "moze_intel/projecte/integration/crafting/WaterBucketSubstitutedGrid";
    private static final String CRAFTING = "moze_intel/projecte/integration/crafting/WaterBucketCrafting";
    /** B2 的回归闸门：这个物品的字节里不许再出现这三个方法。 */
    private static final String BUCKET = "moze_intel/projecte/gameObjs/items/DarkMatterBucket";

    private static final String MIXIN_DESC = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String INJECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Inject;";

    /** 两个原版宿主，按类文件的内部名写。 */
    private static final String CRAFTING_MANAGER_TARGET = "Lnet/minecraft/item/crafting/CraftingManager;";
    private static final String SLOT_CRAFTING_TARGET = "Lnet/minecraft/inventory/SlotCrafting;";
    /** 注入的两个方法名，与 {@code CraftingManager.java:280} / {@code SlotCrafting.java:124} 一致。 */
    private static final String FIND_MATCHING = "findMatchingRecipe";
    private static final String ON_PICKUP = "onPickupFromSlot";

    private static final String CONFIG = "src/main/resources/mixins.ProjectE.json";
    private static final String PLUGIN = "src/main/java/moze_intel/projecte/mixins/ae2/AEMixinPlugin.java";

    private static ClassNode node(String internalName) throws IOException {
        final ClassNode node = new ClassNode();
        try (InputStream in = WaterBucketCraftingSeatTest.class.getClassLoader()
                .getResourceAsStream(internalName + ".class")) {
            assertNotNull(internalName + ".class is not on the test classpath", in);
            // 这一行就是"读到资源"的证据：ClassReader 在字节不合法时会抛 IllegalArgument/ArrayIndexOutOfBounds。
            new ClassReader(in).accept(node, 0);
        }
        assertEquals("the reader must have parsed the class file itself", internalName, node.name);
        return node;
    }

    private static List<AnnotationNode> annotations(List<AnnotationNode> invisible, List<AnnotationNode> visible) {
        final List<AnnotationNode> all = new ArrayList<AnnotationNode>();
        if (invisible != null) all.addAll(invisible);
        if (visible != null) all.addAll(visible);
        return all;
    }

    private static AnnotationNode annotationOf(ClassNode node, String desc) {
        for (AnnotationNode annotation : annotations(node.invisibleAnnotations, node.visibleAnnotations)) {
            if (desc.equals(annotation.desc)) return annotation;
        }
        return null;
    }

    private static AnnotationNode annotationOf(MethodNode node, String desc) {
        for (AnnotationNode annotation : annotations(node.invisibleAnnotations, node.visibleAnnotations)) {
            if (desc.equals(annotation.desc)) return annotation;
        }
        return null;
    }

    /** ASM 把注解存成扁平的 {@code name, value, name, value} 列表。 */
    private static Object value(AnnotationNode node, String key) {
        final List<Object> values = node.values;
        if (values == null) return null;
        for (int i = 0; i + 1 < values.size(); i += 2) {
            if (key.equals(values.get(i))) return values.get(i + 1);
        }
        return null;
    }

    /** 数组型成员的单个元素；单值形态原样返回。 */
    private static Object first(Object member) {
        if (!(member instanceof List) || ((List<?>) member).isEmpty()) return member;
        return ((List<?>) member).get(0);
    }

    /** 一个注入注解自己的 {@code @At}：单值形态是 {@link AnnotationNode}，数组形态是 {@code List}，两种都读。 */
    private static List<AnnotationNode> atsOf(AnnotationNode injection) {
        final List<AnnotationNode> answer = new ArrayList<AnnotationNode>();
        final Object raw = value(injection, "at");
        if (raw instanceof List) {
            for (Object item : (List<?>) raw) {
                if (item instanceof AnnotationNode) answer.add((AnnotationNode) item);
            }
        } else if (raw instanceof AnnotationNode) {
            answer.add((AnnotationNode) raw);
        }
        return answer;
    }

    private static List<String> types(AnnotationNode node, String key) {
        final List<String> answer = new ArrayList<String>();
        final Object raw = value(node, key);
        if (!(raw instanceof List)) return answer;
        for (Object item : (List<?>) raw) answer.add(String.valueOf(item));
        return answer;
    }

    private static MethodNode declared(ClassNode node, String name) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name)) return method;
        }
        return null;
    }

    private static String source(String path) throws IOException {
        final File file = new File(path);
        assertTrue("cannot find " + path + ", working directory is " + new File(".").getAbsolutePath(),
                file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /** 把 {@code json} 里某个顶格键的方括号内容整段取出来，用来分清"通用侧"与 {@code client}。 */
    private static String array(String json, String key) {
        final int start = json.indexOf("\"" + key + "\"");
        assertTrue(key + " must be declared in the config", start >= 0);
        final int open = json.indexOf('[', start);
        final int close = json.indexOf(']', open);
        assertTrue(key + " must be an array", open > start && close > open);
        return json.substring(open, close + 1);
    }

    /**
     * 两个 mixin 的目标就是原版那两个类，且读得动。目标写错的形态是启动期 {@code ClassNotFoundException}/
     * {@code InvalidMixinException}，这里在字节层就拦住。
     */
    @Test
    public void theTwoMixinsTargetTheVanillaCraftingClasses() throws IOException {
        final ClassNode manager = node(CRAFTING_MANAGER_MIXIN);
        assertEquals("the package is mixins.ae2 whatever the directory is called",
                "moze_intel/projecte/mixins/ae2", manager.name.substring(0, manager.name.lastIndexOf('/')));
        final AnnotationNode managerMixin = annotationOf(manager, MIXIN_DESC);
        assertNotNull("CraftingManagerWaterBucketMixin must carry @Mixin", managerMixin);
        assertEquals("the recipe entry point is CraftingManager", Arrays.asList(CRAFTING_MANAGER_TARGET),
                types(managerMixin, "value"));

        final ClassNode slot = node(SLOT_CRAFTING_MIXIN);
        final AnnotationNode slotMixin = annotationOf(slot, MIXIN_DESC);
        assertNotNull("SlotCraftingWaterBucketMixin must carry @Mixin", slotMixin);
        assertEquals("the keep-in-grid seam is SlotCrafting", Arrays.asList(SLOT_CRAFTING_TARGET),
                types(slotMixin, "value"));
    }

    /**
     * 注入的是原版那两个方法，且 {@code @At} 只有 HEAD / RETURN。这不是风格问题：{@code @Inject} 若写了
     * {@code cancellable = true} 再自己抄一遍原版消耗循环，等价于 {@code @Overwrite} 换皮，本工程那是 0 条。
     */
    @Test
    public void eachAnchorNamesItsVanillaMethodAndOnlyAPhase() throws IOException {
        final ClassNode manager = node(CRAFTING_MANAGER_MIXIN);
        final List<String> managerPhases = new ArrayList<String>();
        for (MethodNode method : manager.methods) {
            final AnnotationNode inject = annotationOf(method, INJECT_DESC);
            if (inject == null) continue;
            // 两处锚：HEAD 回答替身命中，RETURN 给结果盖上升桶要带的流体账。两处都不写 target。
            assertEquals("the recipe entry point is findMatchingRecipe", Arrays.asList(FIND_MATCHING),
                    types(inject, "method"));
            final List<AnnotationNode> ats = atsOf(inject);
            assertEquals(method.name + ": exactly one anchor", 1, ats.size());
            managerPhases.add(String.valueOf(value(ats.get(0), "value")));
            assertEquals(method.name + ": a bare phase, never a target string", true,
                    "HEAD".equals(value(ats.get(0), "value")) || "RETURN".equals(value(ats.get(0), "value")));
            assertEquals(method.name + ": the stock match must be answered instead of run", Boolean.TRUE,
                    value(inject, "cancellable"));
        }
        assertEquals("the substitution is decided at HEAD and the result stamped at RETURN", 2,
                managerPhases.size());
        assertTrue("the substitute match runs before the stock one", managerPhases.contains("HEAD"));
        assertTrue("and the fluid ledger is stamped on the way out", managerPhases.contains("RETURN"));

        final ClassNode slot = node(SLOT_CRAFTING_MIXIN);
        final List<String> phases = new ArrayList<String>();
        for (MethodNode method : slot.methods) {
            final AnnotationNode inject = annotationOf(method, INJECT_DESC);
            if (inject == null) continue;
            assertEquals("both anchors are the pickup", Arrays.asList(ON_PICKUP), types(inject, "method"));
            final List<AnnotationNode> ats = atsOf(inject);
            assertEquals(method.name + ": exactly one anchor", 1, ats.size());
            phases.add(String.valueOf(value(ats.get(0), "value")));
            // 这两个注入体只许在前后各记一笔，绝不许替原版跑消耗循环——没有 cancellable 就没有"抄一遍"。
            assertEquals(method.name + ": a return-phase hook must not cancel the stock body", null,
                    value(inject, "cancellable"));
        }
        assertEquals("the buckets are remembered before the vanilla consumption loop runs", 2, phases.size());
        assertTrue("which slots keep their bucket is decided at HEAD", phases.contains("HEAD"));
        assertTrue("and the drained bucket goes back at RETURN", phases.contains("RETURN"));
    }

    /**
     * <b>本仓库实测过的致命形态</b>：{@code @At} 的 {@code target} 点名 {@code net.minecraft} 成员时，refmap 里没有
     * 对应条目（插件注册的 mixin 不进 refmap，{@code reobfJar} 只重映射代码），Mixin 于是扫不到注入点，变换在
     * {@code Initializing game} 阶段抛 {@code InjectionError}。这两个类只许用不写 target 的 HEAD / RETURN。
     */
    @Test
    public void noAnchorNamesANetMinecraftMember() throws IOException {
        int anchors = 0;
        for (String mixin : Arrays.asList(CRAFTING_MANAGER_MIXIN, SLOT_CRAFTING_MIXIN)) {
            final ClassNode node = node(mixin);
            for (MethodNode method : node.methods) {
                // @At 是嵌套在 @Inject 里的注解，不会作为方法注解单独出现：按形状把每个注解的 at 成员取出来，
                // 不按注解名字白名单走——"锚上不许点名 net.minecraft"这条纪律属于锚本身，不属于拥有它的注解。
                for (AnnotationNode owner : annotations(method.invisibleAnnotations, method.visibleAnnotations)) {
                    for (AnnotationNode anchor : atsOf(owner)) {
                        anchors++;
                        final Object target = value(anchor, "target");
                        assertFalse("no @At target may name a net.minecraft member in " + mixin + ": " + target,
                                target != null && String.valueOf(target).contains("net/minecraft"));
                        final String phase = String.valueOf(value(anchor, "value"));
                        assertTrue("only HEAD / RETURN are used here, not " + phase,
                                "HEAD".equals(phase) || "RETURN".equals(phase));
                    }
                }
            }
        }
        assertEquals("four anchors: the match, the fluid stamp, the snapshot and the write-back", 4, anchors);
    }

    /**
     * 注册分两处（#MIXIN-02）：配置的 {@code mixins} 数组（通用侧）加两条，门卫 {@code shouldApplyMixin} 里两条
     * {@code pe$isMixin} 白名单。少任一处，本 mixin 的失效方式都是"静默不应用"——游戏正常启动，桶就是顶替不了水桶，
     * 而 B2 那条漏洞也会照旧打开。
     */
    @Test
    public void theConfigAndTheGateArmBothCommonSideMixins() throws IOException {
        final String json = source(CONFIG);
        final String common = array(json, "mixins");
        assertTrue("CraftingManagerWaterBucketMixin is registered in the common array",
                common.contains("\"CraftingManagerWaterBucketMixin\""));
        assertTrue("SlotCraftingWaterBucketMixin is registered in the common array",
                common.contains("\"SlotCraftingWaterBucketMixin\""));
        final String client = array(json, "client");
        assertFalse("both sides need the substitution, so neither belongs to the client list",
                client.contains("WaterBucketMixin"));

        final String plugin = source(PLUGIN);
        assertTrue("the recipe mixin needs its own whitelist branch: the default resource lookup is srg-blind",
                plugin.contains("pe$isMixin(mixin, \"CraftingManagerWaterBucketMixin\")"));
        assertTrue("and so does the pickup seam",
                plugin.contains("pe$isMixin(mixin, \"SlotCraftingWaterBucketMixin\")"));
    }

    /**
     * <b>B2 的回归闸门。</b>这三个方法一旦回到 {@code DarkMatterBucket}，原版就会对每一个原料问一次容器返还——
     * 而「红物质桶」那条配方正是把暗物质桶当普通原料用的（{@code ObjHandler.java:779-786}）：桶里有水时桶被还回来，
     * 4 个红物质无限换红物质桶。留格与扣水已改由 {@code SlotCrafting} 的两个注入按"是不是靠替身成立"决定，所以
     * 这个物品必须一个字都不实现。
     */
    @Test
    public void theBucketNoLongerHandsItselfBackAsAContainerItem() throws IOException {
        final ClassNode bucket = node(BUCKET);
        for (String forbidden : Arrays.asList("hasContainerItem", "doesContainerItemLeaveCraftingGrid",
                "getContainerItem")) {
            assertEquals(BUCKET + " must not implement " + forbidden + " again: it would hand the bucket back for "
                    + "every recipe that lists it as a plain ingredient", null, declared(bucket, forbidden));
        }
        assertNotNull("the world interaction is untouched", declared(bucket, "hasWorldInteraction"));
    }

    /**
     * 替身与账本必须从原版包与注入体两边都够得着：类与构造器 public（{@code net.minecraft.item.crafting} 的调用点
     * 够不着包级可见）、{@code getStackInRowAndColumn} 被覆盖（否则 3x3 以外的有序配方读错格子）、四个静态入口齐全。
     */
    @Test
    public void theSubstituteGridIsReachableFromTheVanillaPackage() throws IOException {
        final ClassNode grid = node(GRID);
        assertEquals("it is an InventoryCrafting, the type every recipe already accepts",
                "net/minecraft/inventory/InventoryCrafting", grid.superName);
        assertTrue("the class must be public: the caller lives in net.minecraft.item.crafting",
                (grid.access & Opcodes.ACC_PUBLIC) != 0);
        final MethodNode constructor = declared(grid, "<init>");
        assertNotNull("the substitute is built from the real grid", constructor);
        assertEquals("(Lnet/minecraft/inventory/InventoryCrafting;)V", constructor.desc);
        assertTrue("and the constructor must be public too", (constructor.access & Opcodes.ACC_PUBLIC) != 0);
        final MethodNode rowColumn = declared(grid, "getStackInRowAndColumn");
        assertNotNull("shaped recipes ask for a cell, and only this override answers with the real geometry",
                rowColumn);
        assertEquals("(II)Lnet/minecraft/item/ItemStack;", rowColumn.desc);
        final MethodNode chargeable = declared(grid, "isChargeable");
        assertNotNull("one predicate decides both the substitution and the water cost", chargeable);
        assertTrue("the fast path in the mixin calls it",
                (chargeable.access & Opcodes.ACC_STATIC) != 0 && (chargeable.access & Opcodes.ACC_PUBLIC) != 0);

        final ClassNode crafting = node(CRAFTING);
        for (String entry : Arrays.asList("hasChargeableWaterBucket", "matchSubstituted", "rememberChargeableSlots",
                "restoreChargeableSlots")) {
            final MethodNode method = declared(crafting, entry);
            assertNotNull("WaterBucketCrafting." + entry + " is the seam the mixin bodies call", method);
            assertTrue("and it is a public static entry point",
                    (method.access & Opcodes.ACC_STATIC) != 0 && (method.access & Opcodes.ACC_PUBLIC) != 0);
        }
        assertEquals("the pending state is thread local, so a second grid cannot overwrite the first",
                "Ljava/lang/ThreadLocal;", fieldDesc(crafting, "PE$PENDING"));
    }

    private static String fieldDesc(ClassNode node, String name) {
        for (FieldNode field : node.fields) {
            if (field.name.equals(name)) return field.desc;
        }
        return null;
    }
}
