package moze_intel.projecte.mixins.ae2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.IntInsnNode;
import org.spongepowered.asm.lib.tree.LdcInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;

/**
 * The fields this file's diagnosis grew: <b>which machine</b> a {@code [PEHatch] merge:} line belongs to, <b>why</b> the
 * host's own table contributed nothing when it did, and <b>which of the host's other tables</b> answered instead.
 *
 * <p>The <b>bytes</b> of {@code PeGtSecondSelfUnionMixin} are read, never the class: this mod compiles against GregTech with
 * {@code compileOnly}, so the test JVM has no {@code ProcessingLogic} to load. That is not a weaker check here, because the
 * two properties worth guarding are properties of the instruction list - a line that mentions {@code at=} and reads a
 * coordinate, a probe that is reached from one branch only, and an own-table search that still stops at its
 * {@code findFirst}.</p>
 */
public class SecondSelfUnionDiagnosticsTest {

    private static final String MIXIN_CLASS = "moze_intel/projecte/mixins/ae2/PeGtSecondSelfUnionMixin";

    private static ClassNode mixin() throws Exception {
        final ClassNode node = new ClassNode();
        try (InputStream in = SecondSelfUnionDiagnosticsTest.class.getClassLoader()
            .getResourceAsStream(MIXIN_CLASS + ".class")) {
            assertNotNull("PeGtSecondSelfUnionMixin.class is not on the test classpath", in);
            new ClassReader(in).accept(node, 0);
        }
        return node;
    }

    private static List<MethodNode> named(ClassNode node, String name) {
        final List<MethodNode> out = new ArrayList<>();
        for (MethodNode method : node.methods) {
            if (method.name.equals(name)) out.add(method);
        }
        return out;
    }

    private static MethodNode only(ClassNode node, String name) {
        final List<MethodNode> found = named(node, name);
        assertEquals(name + " is declared once", 1, found.size());
        return found.get(0);
    }

    /** Every string constant the method loads, in instruction order. */
    private static List<String> constants(MethodNode method) {
        final List<String> out = new ArrayList<>();
        for (AbstractInsnNode instruction : method.instructions.toArray()) {
            if (instruction instanceof LdcInsnNode && ((LdcInsnNode) instruction).cst instanceof String) {
                out.add((String) ((LdcInsnNode) instruction).cst);
            }
        }
        return out;
    }

    private static List<MethodInsnNode> calls(MethodNode method) {
        final List<MethodInsnNode> out = new ArrayList<>();
        for (AbstractInsnNode instruction : method.instructions.toArray()) {
            if (instruction instanceof MethodInsnNode) out.add((MethodInsnNode) instruction);
        }
        return out;
    }

    private static int countCalls(MethodNode method, String name) {
        int n = 0;
        for (MethodInsnNode call : calls(method)) {
            if (call.name.equals(name)) n++;
        }
        return n;
    }

    /** The instruction index of the first call to {@code name}; fails when the method never makes it. */
    private static int callAt(MethodNode method, String name) {
        final AbstractInsnNode[] instructions = method.instructions.toArray();
        for (int i = 0; i < instructions.length; i++) {
            if (instructions[i] instanceof MethodInsnNode && ((MethodInsnNode) instructions[i]).name.equals(name)) {
                return i;
            }
        }
        fail(method.name + method.desc + " never calls " + name);
        return -1;
    }

    /** The opcode of the nearest real instruction before {@code index}, skipping labels, frames and line numbers. */
    private static int opcodeBefore(MethodNode method, int index) {
        final AbstractInsnNode[] instructions = method.instructions.toArray();
        for (int i = index - 1; i >= 0; i--) {
            final int opcode = instructions[i].getOpcode();
            if (opcode >= 0) return opcode;
        }
        fail("no instruction before index " + index);
        return -1;
    }

    /** The one {@code pe$logMerge} overload that builds the line, i.e. the one that loads the {@code at=} fragment. */
    private static MethodNode line() throws Exception {
        for (MethodNode method : named(mixin(), "pe$logMerge")) {
            if (constants(method).contains(" | at=")) return method;
        }
        fail("no pe$logMerge overload writes a position");
        return null;
    }

    /**
     * <b>D1, the field the report needed.</b> The line names the machine: {@code at=} sits between the conclusion and
     * {@code extras}, which is the position {@code [PEOut] attach: block=(x,y,z)} already prints for an attach, and it is
     * read through {@link #pe$atText} rather than inlined - so a machine without a tile can be answered {@code ?}.
     */
    @Test
    public void theLineCarriesTheMachinePosition() throws Exception {
        final MethodNode line = line();
        final List<String> constants = constants(line);
        final int at = constants.indexOf(" | at=");
        final int extras = constants.indexOf(" | extras=");
        assertTrue("at= is written before extras=", at >= 0 && extras > at);
        assertEquals("the position is built by pe$atText and nowhere else", 1, countCalls(line, "pe$atText"));
    }

    /**
     * <b>The position is the machine's own base tile.</b> {@code machine} is an {@code IVoidable}, so the coordinates come
     * off the multiblock's base tile through the same three reads {@code HatchRoles.pe$debugOutput} prints; the {@code ?}
     * constant is the answer when there is no tile to read.
     */
    @Test
    public void thePositionIsReadFromTheBaseTile() throws Exception {
        final MethodNode at = only(mixin(), "pe$atText");
        final List<String> called = new ArrayList<>();
        for (MethodInsnNode call : calls(at)) called.add(call.name);
        assertTrue(called.toString(), called.contains("getBaseMetaTileEntity"));
        assertTrue(called.toString(), called.contains("getXCoord"));
        assertTrue(called.toString(), called.contains("getYCoord"));
        assertTrue(called.toString(), called.contains("getZCoord"));
        assertTrue("a machine without a tile answers ?", constants(at).contains("?"));
    }

    /**
     * <b>D2 and D3, the three fields of the refusal.</b> The probe names the table and counts its rows and the usable ones
     * among them, it reads the debug gate itself, and its walk is bounded: the {@code BIPUSH} that compares against the cap
     * is the only number the loop can run to.
     */
    @Test
    public void theRefusalNamesTheTableAndCountsItsRows() throws Exception {
        final MethodNode probe = only(mixin(), "pe$ownProbe");
        final List<String> constants = constants(probe);
        assertTrue("the table is named", constants.contains("ownMap="));
        assertTrue("the rows are counted", constants.contains(" ownRaw="));
        assertTrue("the usable rows are counted", constants.contains(" ownFiltered="));
        assertTrue("a search that throws is still named", constants.contains(" ownRaw=err ownFiltered=err"));

        boolean gate = false;
        final List<String> called = new ArrayList<>();
        for (MethodInsnNode call : calls(probe)) {
            called.add(call.name);
            if (call.name.equals("debug") && call.owner.contains("GTHatchConfig")) gate = true;
        }
        assertTrue("the statistics run only while debug is on: " + called, gate);
        assertTrue(called.toString(), called.contains("pe$tableName"));
        assertTrue(called.toString(), called.contains("pe$guardedMatch"));
        assertTrue(called.toString(), called.contains("pe$usableMember"));

        boolean capped = false;
        for (AbstractInsnNode instruction : probe.instructions.toArray()) {
            if (instruction instanceof IntInsnNode && instruction.getOpcode() == Opcodes.BIPUSH
                && ((IntInsnNode) instruction).operand == 8) {
                capped = true;
            }
        }
        assertTrue("the walk stops at the cap of rows", capped);
    }

    /**
     * <b>The refusal branch is the only caller, and it is downstream of the search.</b> The probe is reached once in the
     * whole class, inside {@code pe$merge}, after the host's own {@code pe$memberOf} has answered and before the claimed
     * tables are asked - i.e. on the {@code !ownMember} exit and on no other path.
     */
    @Test
    public void theProbeRunsOnlyOnTheOwnRefusal() throws Exception {
        final ClassNode node = mixin();
        int total = 0;
        for (MethodNode method : node.methods) total += countCalls(method, "pe$ownProbe");
        assertEquals("pe$ownProbe has exactly one call site", 1, total);

        final MethodNode merge = only(node, "pe$merge");
        final int ownSearch = callAt(merge, "pe$memberOf");
        final int probe = callAt(merge, "pe$ownProbe");
        assertTrue("the probe runs after the host's own search: " + ownSearch + " then " + probe, probe > ownSearch);
        int members = 0;
        for (MethodInsnNode call : calls(merge)) {
            if (call.name.equals("pe$memberOf")) members++;
        }
        assertEquals("ownMember, then one search per claimed table", 2, members);
        final AbstractInsnNode[] instructions = merge.instructions.toArray();
        boolean loopAfter = false;
        for (int i = probe; i < instructions.length; i++) {
            if (instructions[i] instanceof MethodInsnNode && ((MethodInsnNode) instructions[i]).name.equals("pe$memberOf")) {
                loopAfter = true;
                break;
            }
        }
        assertTrue("the probe sits before the claimed tables are searched", loopAfter);
    }

    /**
     * <b>The main path did not grow a second search.</b> {@code pe$memberOf} still takes the first row its own
     * {@code filter/findFirst} answers - two such statements, the plain one and the rotated retry, and nothing else: no
     * iterator, no probe, no cap of its own. That is the property the two new fields must not have moved.
     */
    @Test
    public void theOwnSearchStillStopsAtItsFindFirst() throws Exception {
        final MethodNode memberOf = only(mixin(), "pe$memberOf");
        assertEquals("the plain search and the rotated retry, and no third", 2, countCalls(memberOf, "findFirst"));
        assertEquals("both end in orElse(null)", 2, countCalls(memberOf, "orElse"));
        assertEquals("the diagnosis never runs inside the search", 0, countCalls(memberOf, "pe$ownProbe"));
        assertEquals("the search stream is never walked by hand", 0, countCalls(memberOf, "iterator"));
        assertEquals("the table is searched twice at most in source: plain, then rotated", 2,
            countCalls(memberOf, "pe$guardedMatch"));
    }

    /**
     * <b>The fallback runs after the host's own table answered, and the own path is not touched.</b> The own search is
     * still the method's first {@code pe$memberOf} call and it still passes {@code false} - the plain search, no rotation -
     * while the fallback attempt sits after it and is made once, not once per candidate. Two {@code pe$memberOf} calls in
     * {@code pe$merge} is the shape the method had before the fallback existed: the own table, then one call per claimed
     * table.
     */
    @Test
    public void theFallbackIsTriedOnlyAfterTheOwnTableRefused() throws Exception {
        final ClassNode node = mixin();
        final MethodNode merge = only(node, "pe$merge");
        final MethodNode fallback = only(node, "pe$fallbackBase");
        final int ownSearch = callAt(merge, "pe$memberOf");
        final int attempt = callAt(merge, "pe$fallbackBase");
        assertTrue("the fallback is tried after the own table answered: " + ownSearch + " then " + attempt,
            attempt > ownSearch);
        assertEquals("one attempt, not one per candidate table", 1, countCalls(merge, "pe$fallbackBase"));
        assertEquals("the own search and the claimed loop, and no third", 2, countCalls(merge, "pe$memberOf"));
        assertEquals("the own table keeps its single plain search", Opcodes.ICONST_0,
            opcodeBefore(merge, ownSearch));
        assertTrue("the probe stays on the refusal, now behind the fallback attempt",
            callAt(merge, "pe$ownProbe") > attempt);
        assertEquals("the fallback is decided once per merge", 1, countCalls(fallback, "pe$memberOf"));
        assertEquals("a fallback table is asked once per stack, i.e. with the rotation", Opcodes.ICONST_1,
            opcodeBefore(fallback, callAt(fallback, "pe$memberOf")));
    }

    /**
     * <b>One table is never both the base and an extra table.</b> The candidates are read from the host's own list - the
     * one place that knows which tables the machine actually runs - and the own table and every claimed table are skipped
     * by identity ({@code newSetFromMap(IdentityHashMap)}, {@code add}/{@code addAll}), the same identity
     * {@code pe$extraMaps} and {@code MTEHatchProjectEBase.pe$hostOwned} rely on. The candidate list is built once, in one
     * method, and reached from the merge through the fallback attempt only.
     */
    @Test
    public void theFallbackSkipsTheOwnAndTheClaimedTables() throws Exception {
        final ClassNode node = mixin();
        final MethodNode other = only(node, "pe$otherTables");
        final List<String> called = new ArrayList<>();
        for (MethodInsnNode call : calls(other)) called.add(call.name);
        assertEquals("the host's own list is the only source: " + called, 1,
            countCalls(other, "getAvailableRecipeMaps"));
        assertTrue("the skips are identity based: " + called, called.contains("newSetFromMap"));
        assertTrue("the own table is skipped: " + called, called.contains("add"));
        assertTrue("the claimed tables are skipped: " + called, called.contains("addAll"));
        assertEquals("a candidate is never searched before it is chosen", 0, countCalls(other, "pe$memberOf"));

        int toOther = 0;
        int toFallback = 0;
        for (MethodNode method : node.methods) {
            toOther += countCalls(method, "pe$otherTables");
            toFallback += countCalls(method, "pe$fallbackBase");
        }
        assertEquals("pe$otherTables has exactly one call site", 1, toOther);
        assertEquals("pe$fallbackBase has exactly one call site", 1, toFallback);
        assertEquals("and it is the merge's", 1, countCalls(only(node, "pe$merge"), "pe$fallbackBase"));
    }

    /**
     * <b>The new segment is appended, and every field the line had keeps its place.</b> The field constants appear in the
     * order the line has always written them and {@code | ownFallback=} is the last one, so a log written by an older build
     * still reads by the same offsets; the table is named through {@code pe$tableName}, once per line.
     */
    @Test
    public void theLineAppendsTheFallbackAfterEveryFieldItHad() throws Exception {
        final MethodNode line = line();
        final List<String> fields = new ArrayList<>();
        for (String constant : constants(line)) {
            if (constant.startsWith(" ") && constant.endsWith("=")) fields.add(constant);
        }
        assertEquals("the fields of the line, in order, with the new segment last", Arrays.asList(
            " | at=",
            " | extras=",
            " members=",
            " viewItems=",
            " viewFluids=",
            " own=",
            " extra=",
            " eu=",
            " dur=",
            " | tries=",
            " | ownFallback="), fields);
        assertEquals("the table is named by pe$tableName and nowhere else", 1, countCalls(line, "pe$tableName"));
    }
}
