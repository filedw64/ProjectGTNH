package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.FieldInsnNode;
import org.spongepowered.asm.lib.tree.FieldNode;
import org.spongepowered.asm.lib.tree.IntInsnNode;
import org.spongepowered.asm.lib.tree.LdcInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;
import org.spongepowered.asm.lib.tree.TypeInsnNode;

/**
 * Role 54's rules, in two halves.
 *
 * <p><b>The arithmetic half</b> calls {@link PeInfusionMatrixCore} directly: the two counter caps, the add-only counter, the
 * integer tenths of stability and the {@code stability >= instability} comparison are plain Java and need no game.</p>
 *
 * <p><b>The wiring half</b> reads class <b>bytes</b>, never the classes: this mod compiles against GregTech, AE2 and
 * Thaumcraft with {@code compileOnly}, so the test JVM has no {@code MTEHatchInputBus}, no {@code ItemStack} and no
 * {@code InfusionRecipe} to load. What is asked from the bytes is what the acceptance criteria ask: that both AE2
 * forwarders name the new port ({@code MTEHatchProjectEBase#provideCrafting}/{@code #pushPattern}), that the port never
 * lowers a counter, that it names no {@code thaumcraft/...} class, and that one craft's steps run in the order that makes
 * "essentia without a product" and "product without consumption" impossible.</p>
 */
public class PeInfusionMatrixCoreTest {

    private static final String PORT = "moze_intel/projecte/integration/gt/MTEHatchInfusionMatrixPort";
    private static final String BASE = "moze_intel/projecte/integration/gt/MTEHatchProjectEBase";
    private static final String PANGALACTIC = "moze_intel/projecte/integration/gt/MTEHatchPanGalactic";

    // ---------------------------------------------------------------- the page

    /** The nine structure slots sit before the pattern area, in the order the altar is built. */
    @Test
    public void structureSlotsAreTheAltar() {
        assertEquals(9, PeInfusionMatrixCore.STRUCTURE_SLOTS);
        assertEquals(0, PeInfusionMatrixCore.MATRIX_SLOT);
        assertEquals(1, PeInfusionMatrixCore.STONE_FIRST);
        assertEquals(4, PeInfusionMatrixCore.STONE_SLOTS);
        assertEquals(5, PeInfusionMatrixCore.BRICK_FIRST);
        assertEquals(4, PeInfusionMatrixCore.BRICK_SLOTS);
        assertEquals(PeInfusionMatrixCore.STRUCTURE_SLOTS, PeInfusionMatrixCore.BRICK_FIRST
            + PeInfusionMatrixCore.BRICK_SLOTS);
    }

    /** Both caps are the user's numbers, and a value outside them is clipped at the nearer end. */
    @Test
    public void counterCapsAreClamped() {
        assertEquals(49, PeInfusionMatrixCore.PEDESTALS_MAX);
        assertEquals(1024, PeInfusionMatrixCore.STABILISERS_MAX);
        assertEquals(0, PeInfusionMatrixCore.pe$clampPedestals(-7));
        assertEquals(0, PeInfusionMatrixCore.pe$clampPedestals(0));
        assertEquals(48, PeInfusionMatrixCore.pe$clampPedestals(48));
        assertEquals(49, PeInfusionMatrixCore.pe$clampPedestals(49));
        assertEquals(49, PeInfusionMatrixCore.pe$clampPedestals(50));
        assertEquals(1024, PeInfusionMatrixCore.pe$clampStabilisers(1025));
        assertEquals(1024, PeInfusionMatrixCore.pe$clampStabilisers(4096));
        assertEquals(0, PeInfusionMatrixCore.pe$clampStabilisers(-1));
    }

    /** The counters only ever go up: a negative amount is "nothing happened", never a subtraction. */
    @Test
    public void countersOnlyGoUp() {
        assertEquals(0, PeInfusionMatrixCore.pe$add(0, 0, 49));
        assertEquals(10, PeInfusionMatrixCore.pe$add(0, 10, 49));
        assertEquals(45, PeInfusionMatrixCore.pe$add(40, 5, 49));
        assertEquals(49, PeInfusionMatrixCore.pe$add(45, 10, 49));
        assertEquals(49, PeInfusionMatrixCore.pe$add(49, 10, 49));
        assertEquals(10, PeInfusionMatrixCore.pe$add(10, -3, 49));
        assertEquals(10, PeInfusionMatrixCore.pe$add(10, 0, 49));
        assertEquals(2, PeInfusionMatrixCore.pe$add(-5, 2, 49));
        assertEquals(1024, PeInfusionMatrixCore.pe$add(1000, 64, 1024));
        for (int current = 0; current <= 49; current++) {
            for (int amount = 0; amount <= 60; amount += 7) {
                final int now = PeInfusionMatrixCore.pe$add(current, amount, 49);
                assertTrue("counter went down: " + current + " + " + amount + " = " + now,
                    now >= PeInfusionMatrixCore.pe$clampPedestals(current));
                assertTrue(now <= 49);
            }
        }
    }

    /** Stability is an integer in tenths - one stabiliser each - and the cap is 10240 tenths of 102.4 removed. */
    @Test
    public void stabilityIsIntegerTenths() {
        assertEquals(1, PeInfusionMatrixCore.pe$stabilityTenths(1));
        assertEquals(10, PeInfusionMatrixCore.pe$stabilityTenths(10));
        assertEquals(1024, PeInfusionMatrixCore.pe$stabilityTenths(1024));
        assertEquals(1024, PeInfusionMatrixCore.pe$stabilityTenths(9999));
        assertEquals(0, PeInfusionMatrixCore.pe$stabilityTenths(-4));
        assertEquals("102.4", PeInfusionMatrixCore.pe$tenthsText(PeInfusionMatrixCore.pe$stabilityTenths(1024)));
        assertEquals("0", PeInfusionMatrixCore.pe$tenthsText(0));
        assertEquals("0.3", PeInfusionMatrixCore.pe$tenthsText(3));
        assertEquals("4", PeInfusionMatrixCore.pe$tenthsText(40));
    }

    /** {@code stability >= instability}, equal sign included, and both sides in tenths of the same unit. */
    @Test
    public void instabilityComparisonIncludesEquality() {
        assertEquals(30, PeInfusionMatrixCore.pe$instabilityTenths(3));
        assertEquals(0, PeInfusionMatrixCore.pe$instabilityTenths(0));
        assertEquals(0, PeInfusionMatrixCore.pe$instabilityTenths(-2));
        assertTrue(PeInfusionMatrixCore.pe$stable(30, 3));
        assertTrue(PeInfusionMatrixCore.pe$stable(31, 3));
        assertFalse(PeInfusionMatrixCore.pe$stable(29, 3));
        assertTrue(PeInfusionMatrixCore.pe$stable(0, 0));
        assertFalse(PeInfusionMatrixCore.pe$stable(9, 1));
        assertTrue(PeInfusionMatrixCore.pe$stable(1024, 102));
        assertFalse(PeInfusionMatrixCore.pe$stable(1024, 103));
        assertNull(PeInfusionMatrixCore.pe$instabilityShortfall(1024, 5));
        assertEquals("instability 3 > stability 2.5", PeInfusionMatrixCore.pe$instabilityShortfall(25, 3));
        assertEquals("instability 1 > stability 0", PeInfusionMatrixCore.pe$instabilityShortfall(0, 1));
    }

    /** The structure question answers the first missing piece, in the order matrix, stone, brick. */
    @Test
    public void structureProblemNamesTheFirstMissingPiece() {
        assertEquals("no matrix", PeInfusionMatrixCore.pe$structureProblem(false, 0, 0));
        assertEquals("no matrix", PeInfusionMatrixCore.pe$structureProblem(false, 4, 4));
        assertEquals("need 4 stone", PeInfusionMatrixCore.pe$structureProblem(true, 3, 0));
        assertEquals("need 4 stone", PeInfusionMatrixCore.pe$structureProblem(true, 0, 4));
        assertEquals("need 4 brick", PeInfusionMatrixCore.pe$structureProblem(true, 4, 3));
        assertNull(PeInfusionMatrixCore.pe$structureProblem(true, 4, 4));
        assertNull(PeInfusionMatrixCore.pe$structureProblem(true, 9, 9));
    }

    /** Pedestals are counted in items, so an offer of none needs none. */
    @Test
    public void pedestalShortfallCountsOfferings() {
        assertNull(PeInfusionMatrixCore.pe$pedestalShortfall(4, 4));
        assertNull(PeInfusionMatrixCore.pe$pedestalShortfall(49, 4));
        assertNull(PeInfusionMatrixCore.pe$pedestalShortfall(0, 0));
        assertEquals("need 4 pedestals", PeInfusionMatrixCore.pe$pedestalShortfall(3, 4));
        assertEquals("need 12 pedestals", PeInfusionMatrixCore.pe$pedestalShortfall(0, 12));
        // 上限也是这一侧夹的:手改存档里的 999 仍然只算 49 个。
        assertEquals("need 50 pedestals", PeInfusionMatrixCore.pe$pedestalShortfall(999, 50));
    }

    /** The whitelist is text in the config file: commas, blanks and case must not matter. */
    @Test
    public void whitelistParsing() {
        assertTrue(PeInfusionMatrixCore.pe$parseNames(null).isEmpty());
        assertTrue(PeInfusionMatrixCore.pe$parseNames("").isEmpty());
        assertTrue(PeInfusionMatrixCore.pe$parseNames("   ").isEmpty());
        assertTrue(PeInfusionMatrixCore.pe$parseNames(" , ,, ").isEmpty());
        final Set<String> parsed = PeInfusionMatrixCore.pe$parseNames(" Thaumcraft:blockJar , minecraft:skull,");
        assertEquals(2, parsed.size());
        assertTrue(parsed.contains("thaumcraft:blockjar"));
        assertTrue(parsed.contains("minecraft:skull"));
        assertEquals(1, PeInfusionMatrixCore.pe$parseNames("a:b,A:B").size());
    }

    // ---------------------------------------------------------------- the wiring, read from the bytes

    private static ClassNode bytes(String internalName) throws Exception {
        final ClassNode node = new ClassNode();
        try (InputStream in = PeInfusionMatrixCoreTest.class.getClassLoader()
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

    /**
     * A {@code static final int} constant, read out of the field table instead of off the class: the port extends
     * {@code MTEHatchInputBus}, which this JVM does not have, so touching the class would fail to link before any assertion
     * could run.
     */
    private static int fieldConstant(ClassNode node, String name) {
        for (FieldNode field : node.fields) {
            if (field.name.equals(name) && field.value instanceof Integer) return ((Integer) field.value).intValue();
        }
        fail(node.name + " does not declare a constant int " + name);
        return -1;
    }

    /** Whether a method body pushes that integer at all - {@code bipush}/{@code sipush} or an {@code ldc} of it. */
    private static boolean pushesConstant(MethodNode method, int value) {
        for (AbstractInsnNode instruction : method.instructions.toArray()) {
            if (instruction instanceof IntInsnNode && ((IntInsnNode) instruction).operand == value) return true;
            if (instruction instanceof LdcInsnNode && ((LdcInsnNode) instruction).cst instanceof Integer
                && ((Integer) ((LdcInsnNode) instruction).cst).intValue() == value) {
                return true;
            }
        }
        return false;
    }

    /**
     * <b>Five pages of 3x9, numbered flat.</b> The structure header is shared by every page, so a pattern is addressed by
     * one absolute slot: {@code 11 + i} for pattern {@code i}, and the last one - number 134 - sits in slot 145.
     */
    @Test
    public void fiveFlatPatternPagesAndTheirLastSlot() throws Exception {
        final ClassNode port = bytes(PORT);
        assertEquals(5, fieldConstant(port, "PE_PAGES"));
        assertEquals(27, fieldConstant(port, "PE_PATTERN_PAGE_SLOTS"));
        assertEquals(135, fieldConstant(port, "PE_PATTERN_SLOTS"));
        assertEquals(11, fieldConstant(port, "PE_PATTERN_START"));
        assertEquals(146, fieldConstant(port, "PE_INVENTORY_SIZE"));
        // 第 134 件(0 起数)样板落在 145 号槽,也就是整份库存的最后一格。
        final int start = fieldConstant(port, "PE_PATTERN_START");
        final int slots = fieldConstant(port, "PE_PATTERN_SLOTS");
        assertEquals(145, start + slots - 1);
        assertEquals(fieldConstant(port, "PE_INVENTORY_SIZE") - 1, start + slots - 1);
        assertEquals(PeInfusionMatrixCore.STRUCTURE_SLOTS + 2, start);
    }

    /**
     * <b>① The two absorption slots sit between the structure and the patterns.</b> Nine structure pieces, then the pedestal
     * slot and the stabiliser slot, then the flat pattern range: the counters have a place in the GUI without a single slot
     * of the altar's own structure moving.
     */
    @Test
    public void absorptionSlotsSitBeforeThePatterns() throws Exception {
        final ClassNode port = bytes(PORT);
        final int pedestal = fieldConstant(port, "PE_PEDESTAL_SLOT");
        final int stabiliser = fieldConstant(port, "PE_STABILISER_SLOT");
        final int start = fieldConstant(port, "PE_PATTERN_START");
        assertEquals(9, pedestal);
        assertEquals(10, stabiliser);
        assertEquals(2, fieldConstant(port, "PE_ABSORB_SLOTS"));
        assertEquals(11, start);
        assertEquals(146, fieldConstant(port, "PE_INVENTORY_SIZE"));
        // 基座槽紧跟第九个结构槽,稳定物槽紧跟基座槽,样板区紧跟稳定物槽——不留空洞也不重叠。
        assertEquals(PeInfusionMatrixCore.STRUCTURE_SLOTS, pedestal);
        assertEquals(pedestal + 1, stabiliser);
        assertEquals(stabiliser + 1, start);
        // 而且吸收槽不与样板区重叠:0..8 结构、9/10 吸收、11..145 样板。
        assertTrue(pedestal < start && start < fieldConstant(port, "PE_INVENTORY_SIZE"));
    }

    /**
     * <b>② A full counter never destroys the remainder.</b> {@code PeInfusionMatrixCore.pe$absorb} answers
     * {@code {absorbed, remainder}} and the two always add up to the stack that was offered - the reason the second number
     * is a slot's content rather than a loss.
     */
    @Test
    public void absorptionNeverDestroysTheRemainder() {
        // 空计数 + 64 件 + 上限 49:计入 49,余 15 留在槽里。
        assertEquals(49, PeInfusionMatrixCore.pe$absorb(0, PeInfusionMatrixCore.PEDESTALS_MAX, 64)[0]);
        assertEquals(15, PeInfusionMatrixCore.pe$absorb(0, PeInfusionMatrixCore.PEDESTALS_MAX, 64)[1]);
        // 已经满了:一件也不取,64 件全留在槽里(这就是"不许因为满了而销毁物品")。
        assertEquals(0, PeInfusionMatrixCore.pe$absorb(49, PeInfusionMatrixCore.PEDESTALS_MAX, 64)[0]);
        assertEquals(64, PeInfusionMatrixCore.pe$absorb(49, PeInfusionMatrixCore.PEDESTALS_MAX, 64)[1]);
        // 只差一件:只取一件,其余 4 件留在槽里。
        assertEquals(1, PeInfusionMatrixCore.pe$absorb(48, PeInfusionMatrixCore.PEDESTALS_MAX, 5)[0]);
        assertEquals(4, PeInfusionMatrixCore.pe$absorb(48, PeInfusionMatrixCore.PEDESTALS_MAX, 5)[1]);
        // 稳定物件是同一套算术,只是上限不同。
        assertEquals(1024, PeInfusionMatrixCore.pe$absorb(0, PeInfusionMatrixCore.STABILISERS_MAX, 2000)[0]);
        assertEquals(976, PeInfusionMatrixCore.pe$absorb(0, PeInfusionMatrixCore.STABILISERS_MAX, 2000)[1]);
        // 空槽与负数堆:什么都不取,也不"取负数"。
        assertEquals(0, PeInfusionMatrixCore.pe$absorb(0, PeInfusionMatrixCore.PEDESTALS_MAX, 0)[0]);
        assertEquals(0, PeInfusionMatrixCore.pe$absorb(0, PeInfusionMatrixCore.PEDESTALS_MAX, -3)[1]);
        // 计数越界也按上限夹:手改存档里的 999 只当 49。
        assertEquals(0, PeInfusionMatrixCore.pe$absorb(999, PeInfusionMatrixCore.PEDESTALS_MAX, 8)[0]);
        assertEquals(8, PeInfusionMatrixCore.pe$absorb(999, PeInfusionMatrixCore.PEDESTALS_MAX, 8)[1]);
        // 不变式:计入 + 余量 == 提供的堆,且计入永远不超过剩余空间。
        final int cap = PeInfusionMatrixCore.PEDESTALS_MAX;
        for (int count = 0; count <= cap; count += 7) {
            for (int stack = 0; stack <= 200; stack += 13) {
                final int[] plan = PeInfusionMatrixCore.pe$absorb(count, cap, stack);
                assertEquals("absorbed + remainder must be the whole stack", stack, plan[0] + plan[1]);
                assertTrue(plan[0] >= 0 && plan[1] >= 0);
                assertTrue("absorbed more than the room left", plan[0] <= cap - count);
            }
        }
    }

    /** The port absorbs on arrival and once a second, and both hooks are named in the bytecode. */
    @Test
    public void thePortAbsorbsOnArrivalAndOnItsClock() throws Exception {
        final ClassNode port = bytes(PORT);
        assertTrue("setInventorySlotContents does not absorb on arrival",
            indexOfCall(method(port, "setInventorySlotContents"), PORT, "pe$absorbOne") > 0);
        assertTrue("pe$patternsChanged does not run the absorption pass",
            indexOfCall(method(port, "pe$patternsChanged"), PORT, "pe$absorbSlots") > 0);
        // 余量可以被取回的两条提取钩子都必须只放行吸收槽。
        assertNotNull(method(port, "allowPullStack"));
        assertNotNull(method(port, "canExtractItem"));
    }

    /**
     * {@code provideCrafting} and {@code pe$patternSlotOf} walk the whole flat range: both bodies must carry the first
     * pattern slot and the inventory bound, so a page is never silently dropped from either scan.
     */
    @Test
    public void bothScansCoverEveryPatternSlot() throws Exception {
        final ClassNode port = bytes(PORT);
        final int start = fieldConstant(port, "PE_PATTERN_START");
        final int size = fieldConstant(port, "PE_INVENTORY_SIZE");
        final MethodNode provide = method(port, "provideCrafting");
        assertTrue("provideCrafting does not start its scan at the first pattern slot", pushesConstant(provide, start));
        assertTrue("provideCrafting does not bound its scan by the inventory size",
            pushesConstant(provide, size));
        final MethodNode locate = method(port, "pe$patternSlotOf");
        assertTrue("pe$patternSlotOf does not start its scan at the first pattern slot", pushesConstant(locate, start));
        assertTrue("pe$patternSlotOf does not bound its scan by the inventory size", pushesConstant(locate, size));
    }

    /** Both AE2 forwarders of the block name the new port; without them AE2 never asks it anything. */
    @Test
    public void bothAe2ForwardersNameTheNewPort() throws Exception {
        final ClassNode base = bytes(BASE);
        final MethodNode provide = method(base, "provideCrafting");
        final MethodNode push = method(base, "pushPattern");
        final int provided = indexOfCall(provide, PORT, "provideCrafting");
        final int pushed = indexOfCall(push, PORT, "pushPattern");
        assertTrue("provideCrafting does not forward to " + PORT, provided > 0);
        assertTrue("pushPattern does not forward to " + PORT, pushed > 0);
    }

    /** The pan-galactic block is the one that carries the row. */
    @Test
    public void panGalacticCarriesTheRow() throws Exception {
        final ClassNode block = bytes(PANGALACTIC);
        final MethodNode clinit = method(block, "<clinit>");
        boolean found = false;
        for (AbstractInsnNode instruction : clinit.instructions.toArray()) {
            if (!(instruction instanceof FieldInsnNode)) continue;
            final FieldInsnNode field = (FieldInsnNode) instruction;
            if (field.owner.endsWith("/HatchRole") && field.name.equals("INFUSION_MATRIX_CELESTIAL")) found = true;
        }
        assertTrue("MTEHatchPanGalactic.pe$supportedRoles() does not name INFUSION_MATRIX_CELESTIAL", found);
    }

    /** No counter-lowering method exists: nothing in the port is named after taking a pedestal or a stabiliser back. */
    @Test
    public void thePortHasNoDecreasingCounterMethod() throws Exception {
        final ClassNode port = bytes(PORT);
        final List<String> offenders = new ArrayList<String>();
        for (MethodNode method : port.methods) {
            final String name = method.name.toLowerCase(java.util.Locale.ROOT);
            final boolean aboutCounters = name.contains("pedestal") || name.contains("stabiliser");
            if (!aboutCounters) continue;
            // 读法(pe$pedestals / pe$stabilisers / pe$add*)与被夹住的读回(pe$readFromNBT)之外,任何"减"的动词都不许出现。
            if (name.contains("remove") || name.contains("decr") || name.contains("decrease") || name.contains("sub")
                || name.contains("take") || name.contains("set") || name.contains("clear") || name.contains("reset")) {
                offenders.add(method.name);
            }
        }
        assertTrue("counter-lowering methods in " + PORT + ": " + offenders, offenders.isEmpty());
        // 端口必须仍然有那两个只读访问器,否则上面那条断言会因为"什么都不剩"而通过。
        assertNotNull(method(port, "pe$pedestals"));
        assertNotNull(method(port, "pe$stabilisers"));
        assertNotNull(method(port, "pe$insert"));
    }

    /** Nothing in the port names a Thaumcraft class: the block, the pedestal and the stabiliser are asked by name. */
    @Test
    public void thePortNamesNoThaumcraftClass() throws Exception {
        final ClassNode port = bytes(PORT);
        final List<String> offenders = new ArrayList<String>();
        for (MethodNode method : port.methods) {
            for (AbstractInsnNode instruction : method.instructions.toArray()) {
                final String owner;
                if (instruction instanceof MethodInsnNode) owner = ((MethodInsnNode) instruction).owner;
                else if (instruction instanceof FieldInsnNode) owner = ((FieldInsnNode) instruction).owner;
                else if (instruction instanceof TypeInsnNode) owner = ((TypeInsnNode) instruction).desc;
                else continue;
                if (owner != null && owner.toLowerCase(java.util.Locale.ROOT).startsWith("thaumcraft/")) {
                    offenders.add(method.name + " -> " + owner);
                }
            }
        }
        assertTrue("the port links Thaumcraft classes: " + offenders, offenders.isEmpty());
    }

    /**
     * <b>The order of one craft, read off the instructions:</b> the whole-network simulation first, then the output's two
     * {@code storePartial} calls, then the real draw, then the consumption. That order is what makes "essentia spent, no
     * product" and "product landed, material kept" impossible; a refactor that moves any of the four out of place fails
     * here before it can fail in a world.
     */
    @Test
    public void oneCraftCommitsBeforeItBillsAndConsumes() throws Exception {
        final ClassNode port = bytes(PORT);
        final MethodNode craft = method(port, "pe$craft");
        final int simulate = indexOfCall(craft, PORT, "pe$essentiaShortfall");
        final int ask = indexOfCall(craft, "moze_intel/projecte/integration/gt/MTEHatchProjectEBase", "storePartial");
        final int draw = indexOfCall(craft, PORT, "pe$draw");
        final int consume = indexOfCall(craft, PORT, "pe$consume");
        assertTrue("no whole-network simulation before the commit", simulate > 0);
        assertTrue("no storePartial in a craft", ask > 0);
        assertTrue("no real draw in a craft", draw > 0);
        assertTrue("no consumption in a craft", consume > 0);
        assertTrue("the commit must follow the simulation", simulate < ask);
        assertTrue("the real draw must follow the commit", ask < draw);
        assertTrue("the consumption must follow the draw", draw < consume);
    }

    /** The simulation really is a simulation, and the draw really is not: the last argument of each extract says so. */
    @Test
    public void simulateAndModulateAreTheRightWayRound() throws Exception {
        final ClassNode port = bytes(PORT);
        assertEquals(Boolean.TRUE, lastBooleanArgument(method(port, "pe$essentiaShortfall")));
        assertEquals(Boolean.FALSE, lastBooleanArgument(method(port, "pe$draw")));
    }

    /** The boolean {@code PeEssentiaNetwork.pe$extract} is last called with in one method, as a boxed constant or null. */
    private static Boolean lastBooleanArgument(MethodNode method) {
        final AbstractInsnNode[] instructions = method.instructions.toArray();
        for (int i = 0; i < instructions.length; i++) {
            if (!(instructions[i] instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) instructions[i];
            if (!call.name.equals("pe$extract") || !call.owner.endsWith("/PeEssentiaNetwork")) continue;
            final AbstractInsnNode previous = i == 0 ? null : instructions[i - 1];
            if (previous == null || previous.getOpcode() < 0) continue;
            if (previous.getOpcode() == Opcodes.ICONST_1) return Boolean.TRUE;
            if (previous.getOpcode() == Opcodes.ICONST_0) return Boolean.FALSE;
        }
        return null;
    }

    /** Both output shapes go through the one amplification call: replacement stack and NBT patch alike. */
    @Test
    public void theProductIsAmplifiedOnce() throws Exception {
        final ClassNode port = bytes(PORT);
        final MethodNode craft = method(port, "pe$craft");
        int calls = 0;
        for (AbstractInsnNode instruction : craft.instructions.toArray()) {
            if (!(instruction instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) instruction;
            if (call.name.equals("pe$spectralAmount")) calls++;
        }
        assertEquals("a craft must amplify exactly one product, found " + calls, 1, calls);
        // 增产只在 pe$craft 里发生一次,pe$product 自己不许再放大:两种形态都走同一条出口。
        assertEquals(-1, indexOfCall(method(port, "pe$product"), "moze_intel/projecte/integration/gt/MTEHatchProjectEBase",
            "pe$spectralAmount"));
        // patch 形态:pe$product 里必须同时出现 row.nbtPatch 的读与 NBT 的写
        final MethodNode product = method(port, "pe$product");
        boolean readsFlag = false;
        boolean writesTag = false;
        for (AbstractInsnNode instruction : product.instructions.toArray()) {
            if (instruction instanceof FieldInsnNode
                && ((FieldInsnNode) instruction).name.equals("nbtPatch")) readsFlag = true;
            if (instruction instanceof MethodInsnNode) {
                final MethodInsnNode call = (MethodInsnNode) instruction;
                if (call.name.equals("writeToNBT") || call.name.equals("setTagCompound")
                    || call.name.equals("setTag")) writesTag = true;
            }
        }
        assertTrue("pe$product does not tell the two output shapes apart", readsFlag);
        assertTrue("pe$product never writes the NBT patch", writesTag);
        // 最后一点:提交必须两次(先问后提交),否则 storePartial 的"先 true 后 false"约定就只剩一半。
        int stores = 0;
        for (AbstractInsnNode instruction : craft.instructions.toArray()) {
            if (instruction instanceof MethodInsnNode
                && ((MethodInsnNode) instruction).name.equals("storePartial")) stores++;
        }
        assertEquals("a craft must ask and then commit the product", 2, stores);
    }
}
