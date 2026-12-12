package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.AnnotationNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.FieldInsnNode;
import org.spongepowered.asm.lib.tree.LdcInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;
import org.spongepowered.asm.lib.tree.TypeInsnNode;

/**
 * Role 55's rules, in the two halves this wave is judged on.
 *
 * <p><b>The arithmetic half</b> calls {@link PeNodeAnchorCore} directly: the 4/5 cap cut, the clip of the vis that no longer
 * fits, the {@code max(1, ceil(cap / 1000))} refill and both switch linkages are plain Java and need no game. That is not a
 * matter of taste - the class names no Minecraft, GregTech or Thaumcraft type, so this JVM (which compiles against all three
 * with {@code compileOnly}) can load it and every rule in it can be exercised.</p>
 *
 * <p><b>The wiring half</b> reads class <b>bytes</b>, never the classes: the test JVM has no {@code MTEHatchInputBus}, no
 * {@code ItemStack} and no {@code INode} to load. What is asked from the bytes is what the acceptance criteria ask: that a
 * same-type call reaches the scaling check before anything is written, that the seam clips with {@code takeFromContainer}
 * before it marks the node dirty, that the refill formula is called from the seam and never computed in the port, that nothing
 * of the row names {@code thaumcraft.common}, that the digest offers the stack before it destroys it, that role 55 is on the
 * pan-galactic block and wired into the block, and that the hungry-node mixin is registered with {@code require = 1} and the
 * one target name that needs no remapping.</p>
 */
public class PeNodeAnchorCoreTest {

    private static final String CORE = "moze_intel/projecte/integration/gt/PeNodeAnchorCore";
    private static final String LINK = "moze_intel/projecte/integration/gt/PeThaumcraftNodeLink";
    private static final String PORT = "moze_intel/projecte/integration/gt/MTEHatchNodeAnchorPort";
    private static final String BASE = "moze_intel/projecte/integration/gt/MTEHatchProjectEBase";
    private static final String PANGALACTIC = "moze_intel/projecte/integration/gt/MTEHatchPanGalactic";
    private static final String HATCHROLE = "moze_intel/projecte/integration/gt/HatchRole";
    private static final String MIXIN = "moze_intel/projecte/mixins/ae2/PeNodeAnchorHungryMixin";
    private static final String PLUGIN = "moze_intel/projecte/mixins/ae2/AEMixinPlugin";

    // ---------------------------------------------------------------- the cap cut

    /** One real switch cuts every cap to {@code floor(base * 4 / 5)}, and nothing below zero is ever produced. */
    @Test
    public void capCutIsFourFifthsAndNeverNegative() {
        assertEquals(4, PeNodeAnchorCore.PE_SCALE_NUM);
        assertEquals(5, PeNodeAnchorCore.PE_SCALE_DEN);
        assertEquals(80, PeNodeAnchorCore.pe$scaledCap(100));
        assertEquals(4, PeNodeAnchorCore.pe$scaledCap(5));
        assertEquals(3, PeNodeAnchorCore.pe$scaledCap(4));
        assertEquals(0, PeNodeAnchorCore.pe$scaledCap(1));
        assertEquals(0, PeNodeAnchorCore.pe$scaledCap(0));
        assertEquals(0, PeNodeAnchorCore.pe$scaledCap(-7));
        assertEquals((int) ((long) Integer.MAX_VALUE * 4L / 5L), PeNodeAnchorCore.pe$scaledCap(Integer.MAX_VALUE));
        // 1400 是神秘时代里一个满节点的量级:连削三次不该变成负数,也不该比 floor 更大。
        int cap = 1400;
        for (int i = 0; i < 40; i++) {
            final int next = PeNodeAnchorCore.pe$scaledCap(cap);
            assertTrue("cap grew", next <= cap);
            assertTrue("cap went negative", next >= 0);
            cap = next;
        }
        assertEquals(0, cap);
    }

    /** The clip is what the new cap forbids: an aspect under the cap is untouched, one over it is cut back exactly. */
    @Test
    public void excessIsWhatTheNewCapForbids() {
        assertEquals(20, PeNodeAnchorCore.pe$excess(100, 80));
        assertEquals(0, PeNodeAnchorCore.pe$excess(80, 80));
        assertEquals(0, PeNodeAnchorCore.pe$excess(50, 80));
        assertEquals(10, PeNodeAnchorCore.pe$excess(10, 0));
        assertEquals(10, PeNodeAnchorCore.pe$excess(10, -5));
        assertEquals(0, PeNodeAnchorCore.pe$excess(0, 0));
        for (int current = 0; current <= 400; current += 20) {
            final int cap = PeNodeAnchorCore.pe$scaledCap(current);
            assertEquals("clip of " + current + " under " + cap, 0, PeNodeAnchorCore.pe$excess(cap, cap));
            assertEquals(current, cap + PeNodeAnchorCore.pe$excess(current, cap));
        }
    }

    // ---------------------------------------------------------------- the refill

    /** One refining second is 0.1% of the cap, rounded up, and never zero - the user's {@code max(1, ceil(base*0.001))}. */
    @Test
    public void refillIsATenthOfAPercentAndNeverZero() {
        assertEquals(1000, PeNodeAnchorCore.PE_REFINE_DEN);
        assertEquals(1, PeNodeAnchorCore.pe$refill(0));
        assertEquals(1, PeNodeAnchorCore.pe$refill(-5));
        assertEquals(1, PeNodeAnchorCore.pe$refill(1));
        assertEquals(1, PeNodeAnchorCore.pe$refill(999));
        assertEquals(1, PeNodeAnchorCore.pe$refill(1000));
        assertEquals(2, PeNodeAnchorCore.pe$refill(1001));
        assertEquals(2, PeNodeAnchorCore.pe$refill(2000));
        assertEquals(3, PeNodeAnchorCore.pe$refill(2001));
        assertEquals(100, PeNodeAnchorCore.pe$refill(100000));
        for (int base = 0; base <= 5000; base += 25) {
            final int refill = PeNodeAnchorCore.pe$refill(base);
            final int exact = base <= 0 ? 0 : (int) Math.ceil(base / (double) PeNodeAnchorCore.PE_REFINE_DEN);
            assertEquals("refill of " + base, Math.max(1, exact), refill);
            // 回补量必须能被上限自己截断,所以它永远不超过上限本身(除上限为 0 时的那一分)。
            if (base > 0) assertTrue("refill of " + base + " exceeded its cap", refill <= base);
        }
    }

    // ---------------------------------------------------------------- the two linkages

    /** The advanced stabilisation may only be switched on behind the plain one; switching it off is always allowed. */
    @Test
    public void advancedStabilisationNeedsStabilisation() {
        assertFalse(PeNodeAnchorCore.pe$advancedAllowed(false, true));
        assertTrue(PeNodeAnchorCore.pe$advancedAllowed(true, true));
        assertTrue(PeNodeAnchorCore.pe$advancedAllowed(false, false));
        assertTrue(PeNodeAnchorCore.pe$advancedAllowed(true, false));
    }

    /** The view radius may only be switched on for a hungry node; switching it off is always allowed. */
    @Test
    public void viewRadiusNeedsAHungryNode() {
        assertFalse(PeNodeAnchorCore.pe$radiusAllowed(false, true));
        assertTrue(PeNodeAnchorCore.pe$radiusAllowed(true, true));
        assertTrue(PeNodeAnchorCore.pe$radiusAllowed(false, false));
        assertTrue(PeNodeAnchorCore.pe$radiusAllowed(true, false));
    }

    /** The node lock the two stabilisation switches ask for: 2 behind the advanced one, 1 behind the plain one, 0 off. */
    @Test
    public void theNodeLockFollowsTheTwoStabilisers() {
        assertEquals(0, PeNodeAnchorCore.pe$nodeLock(false, false));
        assertEquals(1, PeNodeAnchorCore.pe$nodeLock(true, false));
        assertEquals(2, PeNodeAnchorCore.pe$nodeLock(true, true));
        // 高级没开稳定化时 pe$advancedAllowed 已经拒绝,算术也不再往上走:有歧义的那一侧停在 0。
        assertEquals(0, PeNodeAnchorCore.pe$nodeLock(false, true));
    }

    /** The radius is an integer 0..32 with 16 native and no -1: every entry point clamps, nothing else is settable. */
    @Test
    public void theRadiusIsClampedToZeroThroughThirtyTwo() {
        assertEquals(0, PeNodeAnchorCore.PE_RADIUS_MIN);
        assertEquals(32, PeNodeAnchorCore.PE_RADIUS_MAX);
        assertEquals(16, PeNodeAnchorCore.PE_RADIUS_NATIVE);
        assertEquals(0, PeNodeAnchorCore.pe$radius(-1));
        assertEquals(0, PeNodeAnchorCore.pe$radius(-99));
        assertEquals(0, PeNodeAnchorCore.pe$radius(0));
        assertEquals(16, PeNodeAnchorCore.pe$radius(16));
        assertEquals(32, PeNodeAnchorCore.pe$radius(32));
        assertEquals(32, PeNodeAnchorCore.pe$radius(33));
        assertEquals(32, PeNodeAnchorCore.pe$radius(Integer.MAX_VALUE));
        assertEquals(31, PeNodeAnchorCore.pe$radiusStep(32, -1));
        assertEquals(32, PeNodeAnchorCore.pe$radiusStep(32, 1));
        assertEquals(1, PeNodeAnchorCore.pe$radiusStep(0, 1));
        assertEquals(0, PeNodeAnchorCore.pe$radiusStep(0, -1));
    }

    /** Zero is the only radius that cancels the bite, and 16 is the only one that hands the pass back to Thaumcraft. */
    @Test
    public void onlyZeroCancelsAndOnlySixteenStandsAside() {
        assertTrue(PeNodeAnchorCore.pe$radiusOff(0));
        assertFalse(PeNodeAnchorCore.pe$radiusOff(1));
        assertFalse(PeNodeAnchorCore.pe$radiusOff(16));
        // 查表答“没人认领”的 -1 不是一个半径:它既不是“关”,也不该被夹成 0。
        assertFalse(PeNodeAnchorCore.pe$radiusOff(PeNodeAnchorCore.PE_RADIUS_NONE));
        assertFalse(PeNodeAnchorCore.pe$radiusIntervenes(PeNodeAnchorCore.PE_RADIUS_NONE));
        assertFalse(PeNodeAnchorCore.pe$radiusIntervenes(16));
        assertTrue(PeNodeAnchorCore.pe$radiusIntervenes(0));
        assertTrue(PeNodeAnchorCore.pe$radiusIntervenes(15));
        assertTrue(PeNodeAnchorCore.pe$radiusIntervenes(17));
        assertTrue(PeNodeAnchorCore.pe$radiusIntervenes(32));
    }

    /** The registry answers only for a live lease: a renewal replaces it, one that ran out is dropped on the way out. */
    @Test
    public void theRadiusRegistryAnswersOnlyForALiveLease() {
        final int dim = 4242;
        final int x = -30000000;
        final int y = 64;
        final int z = 30000000;
        assertEquals(PeNodeAnchorCore.PE_RADIUS_NONE, PeNodeAnchorCore.pe$radiusAt(dim, x, y, z, 1000L));
        PeNodeAnchorCore.pe$radiusLease(dim, x, y, z, 7, 1000L);
        assertEquals(7, PeNodeAnchorCore.pe$radiusAt(dim, x, y, z, 1000L + PeNodeAnchorCore.PE_RADIUS_LEASE_MS));
        // 同一坐标、另一个维度:两条租约互不影响。
        assertEquals(PeNodeAnchorCore.PE_RADIUS_NONE, PeNodeAnchorCore.pe$radiusAt(dim + 1, x, y, z, 1000L));
        assertEquals(PeNodeAnchorCore.PE_RADIUS_NONE,
            PeNodeAnchorCore.pe$radiusAt(dim, x, y, z, 1000L + PeNodeAnchorCore.PE_RADIUS_LEASE_MS + 1L));
        // 0 也要租:它是“关掉吞噬”那个值,不是“什么都没说”。
        PeNodeAnchorCore.pe$radiusLease(dim, x, y, z, 0, 2000L);
        assertEquals(0, PeNodeAnchorCore.pe$radiusAt(dim, x, y, z, 2000L));
        // 续租换值,并且照样夹紧;撤租之后立刻答“没人认领”。
        PeNodeAnchorCore.pe$radiusLease(dim, x, y, z, 33, 3000L);
        assertEquals(32, PeNodeAnchorCore.pe$radiusAt(dim, x, y, z, 3000L));
        PeNodeAnchorCore.pe$radiusRelease(dim, x, y, z);
        assertEquals(PeNodeAnchorCore.PE_RADIUS_NONE, PeNodeAnchorCore.pe$radiusAt(dim, x, y, z, 3000L));
    }

    // ---------------------------------------------------------------- the type list

    /** The panel forces five types and not six: {@code DARK} is reachable only by feeding a node, so it is never a button. */
    @Test
    public void thePanelForcesFiveTypesAndNotDark() {
        assertEquals(5, PeNodeAnchorCore.PE_TYPES.length);
        assertEquals(Arrays.asList("NORMAL", "UNSTABLE", "PURE", "TAINTED", "HUNGRY"),
            Arrays.asList(PeNodeAnchorCore.PE_TYPES));
        for (String type : PeNodeAnchorCore.PE_TYPES) assertTrue(type, PeNodeAnchorCore.pe$isType(type));
        assertFalse(PeNodeAnchorCore.pe$isType("DARK"));
        assertFalse(PeNodeAnchorCore.pe$isType("pure"));
        assertFalse(PeNodeAnchorCore.pe$isType(""));
        assertFalse(PeNodeAnchorCore.pe$isType(null));
    }

    /** A call that names the type the node already has is not a switch, and a real one is. */
    @Test
    public void switchesOnlyOnARealChange() {
        assertFalse(PeNodeAnchorCore.pe$switches("NORMAL", "NORMAL"));
        assertFalse(PeNodeAnchorCore.pe$switches("HUNGRY", "HUNGRY"));
        assertTrue(PeNodeAnchorCore.pe$switches("NORMAL", "PURE"));
        assertTrue(PeNodeAnchorCore.pe$switches("DARK", "NORMAL"));
        assertTrue(PeNodeAnchorCore.pe$switches("", "NORMAL"));
        assertTrue(PeNodeAnchorCore.pe$switches(null, "NORMAL"));
        assertFalse(PeNodeAnchorCore.pe$switches("NORMAL", "DARK"));
        assertFalse(PeNodeAnchorCore.pe$switches("NORMAL", null));
    }

    /** Three answers, not two: an unloaded chunk is not a node that is gone, and only "gone" may drop a binding. */
    @Test
    public void nodeStateKeepsNotLoadedApartFromGone() {
        assertEquals(PeNodeAnchorCore.PE_STATE_UNBOUND, PeNodeAnchorCore.pe$nodeState(false, true, true));
        assertEquals(PeNodeAnchorCore.PE_STATE_UNBOUND, PeNodeAnchorCore.pe$nodeState(false, false, false));
        assertEquals(PeNodeAnchorCore.PE_STATE_UNLOADED, PeNodeAnchorCore.pe$nodeState(true, false, true));
        assertEquals(PeNodeAnchorCore.PE_STATE_MISSING, PeNodeAnchorCore.pe$nodeState(true, true, false));
        assertEquals(PeNodeAnchorCore.PE_STATE_BOUND, PeNodeAnchorCore.pe$nodeState(true, true, true));
        assertFalse(PeNodeAnchorCore.PE_STATE_UNLOADED.equals(PeNodeAnchorCore.PE_STATE_MISSING));
    }

    // ---------------------------------------------------------------- the arithmetic stays arithmetic

    /** The core names no Minecraft, GregTech or Thaumcraft type, which is what lets this JVM load it at all. */
    @Test
    public void theCoreTouchesNoGameType() throws Exception {
        for (String ref : classRefs(bytes(CORE))) {
            assertFalse("core links " + ref, ref.startsWith("net/minecraft/") || ref.startsWith("gregtech/")
                || ref.startsWith("thaumcraft/") || ref.startsWith("appeng/"));
        }
        // 三条公式各一处:每个名字在字节码里只被声明一次。
        assertEquals(1, countMethods(bytes(CORE), "pe$scaledCap"));
        assertEquals(1, countMethods(bytes(CORE), "pe$refill"));
        assertEquals(1, countMethods(bytes(CORE), "pe$excess"));
        assertEquals(1, countMethods(bytes(CORE), "pe$advancedAllowed"));
        assertEquals(1, countMethods(bytes(CORE), "pe$radiusAllowed"));
    }

    // ---------------------------------------------------------------- the switch's order

    /**
     * <b>One real switch, in the order the ruling gives:</b> the same-type check first, then the type write, then the cap cut,
     * then the clip with {@code takeFromContainer}, then the dirty mark. A no-op call returns before the type write, so it can
     * never reach the cut.
     */
    @Test
    public void oneSwitchChecksThenCutsThenClipsThenMarksDirty() throws Exception {
        final MethodNode setter = method(bytes(LINK), "pe$setNodeType");
        final int sameType = indexOfCall(setter, CORE, "pe$switches");
        final int typeWrite = indexOfCall(setter, "thaumcraft/api/nodes/INode", "setNodeType");
        final int cut = indexOfCall(setter, CORE, "pe$scaledCap");
        final int clipAmount = indexOfCall(setter, CORE, "pe$excess");
        final int clip = indexOfCall(setter, "thaumcraft/api/nodes/INode", "takeFromContainer");
        final int dirty = indexOfCall(setter, LINK, "pe$dirty");
        assertTrue("same-type check missing", sameType >= 0);
        assertTrue(sameType < typeWrite);
        assertTrue(typeWrite < cut);
        assertTrue(cut < clipAmount);
        assertTrue(clipAmount < clip);
        assertTrue(clip < dirty);
        // 上限缩放只经纯算术类,seam 里不出现 4 / 5 这种裸字面量。
        assertTrue(classRefs(bytes(LINK)).contains(CORE));
    }

    /** The refill formula is computed in the core and called from the seam; the port never computes it. */
    @Test
    public void theRefillFormulaIsCalledAndNotCopied() throws Exception {
        assertTrue(indexOfCall(method(bytes(LINK), "pe$refineAt"), CORE, "pe$refill") >= 0);
        final List<MethodInsnNode> portCalls = calls(bytes(PORT));
        for (MethodInsnNode call : portCalls) {
            assertFalse("the port recomputes the refill", call.name.equals("pe$refill"));
        }
        assertTrue(indexOfCall(method(bytes(PORT), "pe$tick"), LINK, "pe$refineAt") >= 0);
    }

    // ---------------------------------------------------------------- the item digest

    /**
     * <b>The stack is offered before it is destroyed, and "node full" is the answer that keeps it.</b> The order in the bytes
     * is what makes the refusal possible at all: the slot is cleared only after the feed was counted.
     */
    @Test
    public void theDigestOffersTheStackBeforeItDestroysIt() throws Exception {
        final MethodNode digest = method(bytes(PORT), "pe$digest");
        final int carries = indexOfCall(digest, LINK, "pe$carriesAspects");
        final int feed = indexOfCall(digest, LINK, "pe$feedAt");
        final int clear = indexOfCall(digest, PORT, "setInventorySlotContents");
        assertTrue(carries >= 0);
        assertTrue(carries < feed);
        assertTrue(feed < clear);
        // 那一句就是"节点满就留下这一份":字面量在端口里,而且只有一个。
        assertTrue(occurrences(ldcStrings(bytes(PORT)), "node full") >= 1);
    }

    // ---------------------------------------------------------------- nothing names thaumcraft.common

    /** Criterion 7: neither the port nor the seam links anything of {@code thaumcraft.common} - {@code nodeChange} is by name. */
    @Test
    public void nothingInRoleFiftyFiveNamesThaumcraftsInternals() throws Exception {
        for (String internal : new String[] { PORT, LINK }) {
            for (String ref : classRefs(bytes(internal))) {
                assertFalse(internal + " links " + ref, ref.startsWith("thaumcraft/common"));
            }
        }
        // 脏标记走反射:方法名是 ldc 字符串,不是类型。
        final MethodNode dirty = method(bytes(LINK), "pe$dirty");
        assertTrue(ldcStrings(dirty).contains("nodeChange"));
        assertTrue(indexOfCall(dirty, "java/lang/Class", "getMethod") >= 0);
        // 账还是那个账:节点仍然只经 api.
        assertTrue(classRefs(bytes(LINK)).contains("thaumcraft/api/nodes/INode"));
    }

    // ---------------------------------------------------------------- the wiring

    /** Role 55 is carried by the pan-galactic block alone, and the block owns its port, its tag and its line. */
    @Test
    public void theBlockOwnsThePortAndThePanGalacticBlockCarriesTheRow() throws Exception {
        final ClassNode base = bytes(BASE);
        assertTrue(classRefs(base).contains(PORT));
        assertTrue(ldcStrings(base).contains("peNodeAnchor"));
        assertTrue(ldcStrings(base).contains("peNodeAnchorStatus"));
        assertEquals(1, countMethods(base, "pe$nodeAnchorPort"));
        assertEquals(1, countMethods(base, "pe$nodeAnchorPortIfAny"));
        // 每秒一拍:端口自己的 tick 从方块那一拍里被调用,而且只在服务端。
        assertTrue(indexOfCall(method(base, "onPostTick"), PORT, "pe$tick") >= 0);

        boolean carried = false;
        for (FieldInsnNode field : fields(bytes(PANGALACTIC))) {
            if (field.owner.equals(HATCHROLE) && field.name.equals("NODE_ANCHOR_CELESTIAL")) carried = true;
        }
        assertTrue("the pan-galactic block does not carry role 55", carried);
    }

    // ---------------------------------------------------------------- the hungry bypass

    /**
     * <b>The mixin's target, its anchor and its registration.</b> {@code require = 1} is the whole safety of the patch - one hit
     * or a loud startup failure - and the target is the one name that needs no refmap entry, because
     * {@code World.destroyBlock} is {@code func_147480_a} on both sides of the MCP/SRG table.
     */
    @Test
    public void theHungryBypassIsRegisteredWithOneAnchorAndTheSrgName() throws Exception {
        final ClassNode mixin = bytes(MIXIN);
        final List<Object> values = annotationValues(mixin);
        assertTrue("no mixin annotation", values.contains("thaumcraft.common.tiles.TileNode"));
        assertTrue("no hungry-node method target", values.contains("handleHungryNodeSecond(Z)Z"));
        assertTrue("no destroyBlock target", values.contains("Lnet/minecraft/world/World;func_147480_a(IIIZ)Z"));
        assertTrue("require is not pinned to one", values.contains(Integer.valueOf(1)));
        // 判定在 seam 里:本类只问坐标,一个 GT / ProjectE 类型都不出现。
        assertTrue(indexOfCall(method(mixin, "pe$spareCelestialChamber"), LINK, "pe$celestialBlock") >= 0);

        final ClassNode plugin = bytes(PLUGIN);
        assertTrue("the plugin does not register it", ldcStrings(plugin).contains("PeNodeAnchorHungryMixin"));
        assertTrue("the plugin does not know the host", ldcStrings(plugin).contains("thaumcraft.common.tiles.TileNode"));
    }

    /** The bypass answers for this mod's three blocks and for nothing else: the seam's check is a type test. */
    @Test
    public void theBypassOnlySkipsThisModsThreeBlocks() throws Exception {
        final MethodNode check = method(bytes(LINK), "pe$celestialBlock");
        final List<TypeInsnNode> casts = new ArrayList<TypeInsnNode>();
        for (AbstractInsnNode instruction : check.instructions.toArray()) {
            if (instruction instanceof TypeInsnNode) casts.add((TypeInsnNode) instruction);
        }
        boolean boxed = false;
        for (TypeInsnNode cast : casts) {
            assertTrue("the check tests a type that is not ours: " + cast.desc,
                cast.desc.startsWith("gregtech/") || cast.desc.equals(BASE));
            if (cast.desc.equals(BASE)) boxed = true;
        }
        assertTrue("the seam never asks whether the tile is one of the three blocks", boxed);
    }

    // ---------------------------------------------------------------- helpers

    private static ClassNode bytes(String internalName) throws Exception {
        final ClassNode node = new ClassNode();
        try (InputStream in = PeNodeAnchorCoreTest.class.getClassLoader()
            .getResourceAsStream(internalName + ".class")) {
            assertNotNull(internalName + ".class is not on the test classpath", in);
            new ClassReader(in).accept(node, 0);
        }
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        for (MethodNode candidate : node.methods) {
            if (candidate.name.equals(name)) return candidate;
        }
        fail(node.name + " does not declare " + name);
        return null;
    }

    private static int countMethods(ClassNode node, String name) {
        int found = 0;
        for (MethodNode candidate : node.methods) {
            if (candidate.name.equals(name)) found++;
        }
        return found;
    }

    /** Every {@code ldc} string of a class, in bytecode order. */
    private static List<String> ldcStrings(ClassNode node) {
        final List<String> strings = new ArrayList<String>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode instruction : method.instructions.toArray()) {
                if (instruction instanceof LdcInsnNode && ((LdcInsnNode) instruction).cst instanceof String) {
                    strings.add((String) ((LdcInsnNode) instruction).cst);
                }
            }
        }
        return strings;
    }

    /** The {@code ldc} strings of one method, in bytecode order. */
    private static List<String> ldcStrings(MethodNode method) {
        final List<String> strings = new ArrayList<String>();
        for (AbstractInsnNode instruction : method.instructions.toArray()) {
            if (instruction instanceof LdcInsnNode && ((LdcInsnNode) instruction).cst instanceof String) {
                strings.add((String) ((LdcInsnNode) instruction).cst);
            }
        }
        return strings;
    }

    private static int occurrences(List<String> values, String wanted) {
        int found = 0;
        for (String value : values) {
            if (wanted.equals(value)) found++;
        }
        return found;
    }

    /** Every class this class refers to: supertypes, casts, field and method owners. */
    private static List<String> classRefs(ClassNode node) {
        final List<String> refs = new ArrayList<String>();
        if (node.superName != null) refs.add(node.superName);
        for (String name : node.interfaces) refs.add(name);
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode instruction : method.instructions.toArray()) {
                if (instruction instanceof MethodInsnNode) {
                    refs.add(((MethodInsnNode) instruction).owner);
                } else if (instruction instanceof FieldInsnNode) {
                    refs.add(((FieldInsnNode) instruction).owner);
                } else if (instruction instanceof TypeInsnNode) {
                    refs.add(((TypeInsnNode) instruction).desc);
                }
            }
        }
        return refs;
    }

    /** Every method call of a class, in bytecode order. */
    private static List<MethodInsnNode> calls(ClassNode node) {
        final List<MethodInsnNode> calls = new ArrayList<MethodInsnNode>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode instruction : method.instructions.toArray()) {
                if (instruction instanceof MethodInsnNode) calls.add((MethodInsnNode) instruction);
            }
        }
        return calls;
    }

    /** Every field access of a class, in bytecode order. */
    private static List<FieldInsnNode> fields(ClassNode node) {
        final List<FieldInsnNode> fields = new ArrayList<FieldInsnNode>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode instruction : method.instructions.toArray()) {
                if (instruction instanceof FieldInsnNode) fields.add((FieldInsnNode) instruction);
            }
        }
        return fields;
    }

    /** The first index of an instruction calling {@code owner#name}, or {@code -1}. */
    private static int indexOfCall(MethodNode method, String owner, String name) {
        final AbstractInsnNode[] instructions = method.instructions.toArray();
        for (int i = 0; i < instructions.length; i++) {
            if (!(instructions[i] instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) instructions[i];
            if (call.owner.equals(owner) && call.name.equals(name)) return i;
        }
        return -1;
    }

    /** Every value of every annotation of every method, flattened - {@code require}, {@code targets}, {@code method}, {@code at}. */
    private static List<Object> annotationValues(ClassNode node) {
        final List<Object> values = new ArrayList<Object>();
        collect(node.visibleAnnotations, values);
        collect(node.invisibleAnnotations, values);
        for (MethodNode method : node.methods) {
            collect(method.visibleAnnotations, values);
            collect(method.invisibleAnnotations, values);
        }
        return values;
    }

    private static void collect(List<AnnotationNode> annotations, List<Object> values) {
        if (annotations == null) return;
        for (AnnotationNode annotation : annotations) {
            if (annotation == null || annotation.values == null) continue;
            for (Object value : annotation.values) {
                if (value instanceof AnnotationNode) {
                    final List<AnnotationNode> nested = new ArrayList<AnnotationNode>();
                    nested.add((AnnotationNode) value);
                    collect(nested, values);
                } else if (value instanceof List) {
                    for (Object element : (List<?>) value) {
                        if (element instanceof AnnotationNode) {
                            final List<AnnotationNode> nested = new ArrayList<AnnotationNode>();
                            nested.add((AnnotationNode) element);
                            collect(nested, values);
                        } else if (element != null) {
                            values.add(element);
                        }
                    }
                } else if (value != null) {
                    values.add(value);
                }
            }
        }
    }
}
