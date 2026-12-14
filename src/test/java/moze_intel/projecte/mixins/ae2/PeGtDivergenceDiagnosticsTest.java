package moze_intel.projecte.mixins.ae2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.AnnotationNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.FieldInsnNode;
import org.spongepowered.asm.lib.tree.FieldNode;
import org.spongepowered.asm.lib.tree.IntInsnNode;
import org.spongepowered.asm.lib.tree.LdcInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;
import org.spongepowered.asm.lib.tree.TypeInsnNode;

import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;

/**
 * Role 24's diagnosis: when the divergence schedule does not run, <b>which precondition refused</b>, <b>on which machine</b>
 * - and the guarantee that saying so did not move anything the schedule does.
 *
 * <p>The <b>bytes</b> of {@code PeGtDivergenceMixin} are read, never the class: this mod compiles against GregTech with
 * {@code compileOnly}, so the test JVM has no {@code ProcessingLogic} to load. That is not a weaker check here, because
 * every property worth guarding is a property of the instruction list - the refused conjunct is named where it is tested,
 * the line it feeds is behind the debug gate and one clock, and the guards, their returns and the lane loops are the ones
 * that were here before.</p>
 */
public class PeGtDivergenceDiagnosticsTest {

    private static final String MIXIN = "moze_intel/projecte/mixins/ae2/PeGtDivergenceMixin";
    private static final String DEBUG_CONFIG = "moze_intel/projecte/integration/gt/GTHatchConfig";
    private static final String LOGGER = "moze_intel/projecte/utils/PELogger";
    private static final String PROCESSING_LOGIC = "gregtech/api/logic/ProcessingLogic";
    private static final String PE_BIG_PARALLEL = "moze_intel/projecte/integration/gt/PeBigParallel";
    private static final String PE_PREPAID = "moze_intel/projecte/integration/gt/PePrepaidLogic";
    private static final String HATCH = "moze_intel/projecte/integration/gt/MTEHatchProjectEBase";
    private static final String STOCKING = "moze_intel/projecte/integration/gt/MTEHatchStockingInputPort";
    private static final String INJECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    /** The role panel, whose role 24 pane carries the slot; the {@code Screen} is what the handlers live in. */
    private static final String CLIENT = "moze_intel/projecte/integration/gt/PEGTHatchClient$Screen";
    private static final String INVENTORY = "net/minecraft/entity/player/InventoryPlayer";
    /** The one item role 24's slot takes, by the class the block tests it with. */
    private static final String ASTRAL_ITEM = "tectech/thing/item/ItemAstralArrayFabricator";
    /** The slot's tag, as the block writes and reads it. */
    private static final String ASTRAL_TAG = "peAstralArrays";
    /** The four labels the slot's pane prints, one set per language. */
    private static final List<String> SLOT_KEYS = Arrays.asList(
        "pe.gt.hatch.gui.celestial_divergence_slot",
        "pe.gt.hatch.gui.celestial_divergence_threads",
        "pe.gt.hatch.gui.celestial_divergence_paradox",
        "pe.gt.hatch.gui.celestial_divergence_slot_hint");
    private static final String LINE = "[PEDiv] divergence: ";

    /** The ten refusals and the one success, exactly as the report reads them. */
    private static final List<String> REASONS = Arrays.asList(
        "blocked=not-committed-and-not-prepaid",
        "blocked=recipe-failed",
        "blocked=locked",
        "blocked=not-pan-galactic",
        "blocked=no-divergence-hatch",
        "blocked=not-a-wide-controller",
        "blocked=missing-output-role item",
        "blocked=missing-output-role fluid",
        "blocked=no-stocking",
        "blocked=not-owning-exposure",
        "scheduled");

    /**
     * The order {@code pe$schedule} loads its reasons in, i.e. the order of the conjuncts it walks - and, inside the
     * guard that used to merge two of them, of the two halves it now names, and inside the endpoint guard, of the two
     * sides it now names.
     */
    private static final List<String> SCHEDULE_ORDER = Arrays.asList(
        "blocked=recipe-failed",
        "blocked=not-committed-and-not-prepaid",
        "blocked=locked",
        "blocked=not-pan-galactic",
        "blocked=no-divergence-hatch",
        "blocked=not-a-wide-controller",
        "blocked=missing-output-role item",
        "blocked=missing-output-role fluid");

    /** The same for {@code pe$scheduleBig}, whose loop the {@code scheduled} line announces. */
    private static final List<String> BIG_ORDER = Arrays.asList(
        "blocked=recipe-failed",
        "blocked=no-divergence-hatch",
        "blocked=locked",
        "blocked=not-pan-galactic",
        "blocked=no-stocking",
        "blocked=not-owning-exposure",
        "scheduled");

    private static ClassNode mixin() throws Exception {
        return bytes(MIXIN);
    }

    /** The bytes of any class of this build, by internal name - the only way a GT-linked class can be read here. */
    private static ClassNode bytes(String internalName) throws Exception {
        final ClassNode node = new ClassNode();
        try (InputStream in = PeGtDivergenceDiagnosticsTest.class.getClassLoader()
            .getResourceAsStream(internalName + ".class")) {
            assertNotNull(internalName + ".class is not on the test classpath", in);
            new ClassReader(in).accept(node, 0);
        }
        return node;
    }

    private static MethodNode only(ClassNode node, String name) {
        MethodNode found = null;
        for (MethodNode method : node.methods) {
            if (!method.name.equals(name)) continue;
            assertEquals(name + " is declared once", null, found);
            found = method;
        }
        assertNotNull(name + " is declared", found);
        return found;
    }

    private static FieldNode field(ClassNode node, String name) {
        FieldNode found = null;
        for (FieldNode candidate : node.fields) {
            if (!candidate.name.equals(name)) continue;
            assertEquals(name + " is declared once", null, found);
            found = candidate;
        }
        assertNotNull(name + " is declared", found);
        return found;
    }

    private static AnnotationNode annotationOf(MethodNode node, String desc) {
        final List<AnnotationNode> all = new ArrayList<>();
        if (node.invisibleAnnotations != null) all.addAll(node.invisibleAnnotations);
        if (node.visibleAnnotations != null) all.addAll(node.visibleAnnotations);
        for (AnnotationNode annotation : all) {
            if (desc.equals(annotation.desc)) return annotation;
        }
        return null;
    }

    /** The value {@code key} of an annotation, out of ASM's flat {@code name, value, name, value} list. */
    private static Object value(AnnotationNode node, String key) {
        final List<Object> values = node.values;
        if (values == null) return null;
        for (int i = 0; i + 1 < values.size(); i += 2) {
            if (key.equals(values.get(i))) return values.get(i + 1);
        }
        return null;
    }

    /** The single element of an array-valued annotation member. */
    private static Object first(Object member) {
        if (!(member instanceof List) || ((List<?>) member).isEmpty()) return member;
        return ((List<?>) member).get(0);
    }

    private static List<AbstractInsnNode> code(MethodNode method) {
        return Arrays.asList(method.instructions.toArray());
    }

    /** Every string constant the method loads, in instruction order: the constant pool entries it can reach. */
    private static List<String> constants(MethodNode method) {
        final List<String> out = new ArrayList<>();
        for (AbstractInsnNode instruction : code(method)) {
            if (instruction instanceof LdcInsnNode && ((LdcInsnNode) instruction).cst instanceof String) {
                out.add((String) ((LdcInsnNode) instruction).cst);
            }
        }
        return out;
    }

    /** The members of {@link #REASONS} this method loads, in the order it loads them. */
    private static List<String> reasons(MethodNode method) {
        final List<String> out = new ArrayList<>();
        for (String constant : constants(method)) {
            if (REASONS.contains(constant)) out.add(constant);
        }
        return out;
    }

    private static int countCalls(List<AbstractInsnNode> code, String owner, String name) {
        int n = 0;
        for (AbstractInsnNode instruction : code) {
            if (!(instruction instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) instruction;
            if (owner.equals(call.owner) && name.equals(call.name)) n++;
        }
        return n;
    }

    private static MethodInsnNode onlyCall(List<AbstractInsnNode> code, String owner, String name) {
        MethodInsnNode found = null;
        for (AbstractInsnNode instruction : code) {
            if (!(instruction instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) instruction;
            if (!owner.equals(call.owner) || !name.equals(call.name)) continue;
            assertEquals(owner + "." + name + " is called once", null, found);
            found = call;
        }
        assertNotNull(owner + "." + name + " is never called", found);
        return found;
    }

    private static int indexOfCall(List<AbstractInsnNode> code, String owner, String name) {
        for (int i = 0; i < code.size(); i++) {
            final AbstractInsnNode instruction = code.get(i);
            if (!(instruction instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) instruction;
            if (owner.equals(call.owner) && name.equals(call.name)) return i;
        }
        return -1;
    }

    /** The opcode of the first real instruction at or after {@code from}, skipping labels, frames and line numbers. */
    private static int opcodeAt(List<AbstractInsnNode> code, int from) {
        for (int i = from; i < code.size(); i++) {
            final int opcode = code.get(i).getOpcode();
            if (opcode >= 0) return opcode;
        }
        return -1;
    }

    /** How many of this method's {@code pe$logDivergence} calls are followed immediately by a {@code return}. */
    private static int refusalsThatReturn(List<AbstractInsnNode> code) {
        int n = 0;
        for (int i = 0; i < code.size(); i++) {
            final AbstractInsnNode instruction = code.get(i);
            if (!(instruction instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) instruction;
            if (!MIXIN.equals(call.owner) || !call.name.equals("pe$logDivergence")) continue;
            if (opcodeAt(code, i + 1) == Opcodes.RETURN) n++;
        }
        return n;
    }

    private static int countOpcodes(List<AbstractInsnNode> code, int opcode) {
        int n = 0;
        for (AbstractInsnNode instruction : code) {
            if (instruction.getOpcode() == opcode) n++;
        }
        return n;
    }

    private static boolean hasLong(List<AbstractInsnNode> code, long value) {
        for (AbstractInsnNode instruction : code) {
            if (instruction instanceof LdcInsnNode && Long.valueOf(value).equals(((LdcInsnNode) instruction).cst)) {
                return true;
            }
        }
        return false;
    }

    /** Whether this method pushes {@code value} by any of the three encodings javac uses for an int constant. */
    private static boolean hasInt(List<AbstractInsnNode> code, int value) {
        for (AbstractInsnNode instruction : code) {
            final int opcode = instruction.getOpcode();
            if (opcode >= Opcodes.ICONST_M1 && opcode <= Opcodes.ICONST_5) {
                if (opcode - Opcodes.ICONST_0 == value) return true;
                continue;
            }
            if (instruction instanceof IntInsnNode && (opcode == Opcodes.BIPUSH || opcode == Opcodes.SIPUSH)
                && ((IntInsnNode) instruction).operand == value) {
                return true;
            }
            if (instruction instanceof LdcInsnNode && Integer.valueOf(value).equals(((LdcInsnNode) instruction).cst)) {
                return true;
            }
        }
        return false;
    }

    private static int countBytePush(List<AbstractInsnNode> code, int operand) {
        int n = 0;
        for (AbstractInsnNode instruction : code) {
            if (instruction instanceof IntInsnNode && instruction.getOpcode() == Opcodes.BIPUSH
                && ((IntInsnNode) instruction).operand == operand) {
                n++;
            }
        }
        return n;
    }

    /**
     * <b>The eleven lines exist and nothing else says {@code blocked=}.</b> Each reason is a {@code String} constant the
     * class loads - the bytecode form of "it can be found in the constant pool" - and the set of them is exactly the ten
     * refusals plus the one success, so an eleventh refusal cannot be invented silently.
     */
    @Test
    public void theElevenLinesAreInTheClass() throws Exception {
        final ClassNode node = mixin();
        final List<String> all = new ArrayList<>();
        for (MethodNode method : node.methods) all.addAll(constants(method));
        for (String reason : REASONS) {
            assertTrue(reason + " is not loaded anywhere: " + all, all.contains(reason));
        }
        final Set<String> blocked = new LinkedHashSet<>();
        for (String constant : all) {
            if (constant.startsWith("blocked=")) blocked.add(constant);
        }
        assertEquals("the ten refusals and no others: " + blocked, 10, blocked.size());
        for (String reason : REASONS) {
            if (reason.equals("scheduled")) continue;
            assertTrue(reason + " is not a refusal of this class", blocked.contains(reason));
        }
    }

    /**
     * <b>Each reason sits on the condition it names, in the order that condition is tested.</b> {@code pe$schedule} walks
     * its conjuncts in the order the guards always had - recipe, prepaid, lock, then the owner and the hatch the merged
     * guard names one at a time, then the controller, then the two endpoint sides; {@code pe$scheduleBig} walks its six and
     * then announces {@code scheduled} - the last load, because it is the only line written when nothing refused.
     */
    @Test
    public void eachReasonSitsOnTheConditionItNames() throws Exception {
        final ClassNode node = mixin();
        assertEquals(SCHEDULE_ORDER, reasons(only(node, "pe$schedule")));
        assertEquals(BIG_ORDER, reasons(only(node, "pe$scheduleBig")));
    }

    /**
     * <b>A refusal cannot change what the method was going to answer.</b> Every {@code pe$logDivergence} call in
     * {@code pe$schedule} is followed immediately by a {@code return} - the log is written on the exit, never on a path
     * that continues - and in {@code pe$scheduleBig} all but one are: the remaining call is the {@code scheduled} line,
     * which is written before the loop and followed by it. The line has exactly these two callers.
     */
    @Test
    public void everyRefusalReturnsAndTheSuccessLineDoesNot() throws Exception {
        final ClassNode node = mixin();
        final List<AbstractInsnNode> schedule = code(only(node, "pe$schedule"));
        final List<AbstractInsnNode> big = code(only(node, "pe$scheduleBig"));

        // Three refusals share the head chain's one call site - three conjuncts of one guard and one return. The other
        // three sites, one per guard, were silent until now: the merged hatch guard, the controller guard and the
        // endpoint guard.
        assertEquals("pe$schedule prints from four sites", 4, countCalls(schedule, MIXIN, "pe$logDivergence"));
        assertEquals("every one of them exits", 4, refusalsThatReturn(schedule));
        assertEquals("the big path prints from four sites", 4, countCalls(big, MIXIN, "pe$logDivergence"));
        assertEquals("all but the announcement exit", 3, refusalsThatReturn(big));

        int total = 0;
        for (MethodNode method : node.methods) total += countCalls(code(method), MIXIN, "pe$logDivergence");
        assertEquals("the diagnosis lives on the two scheduling paths and nowhere else", 8, total);
    }

    /**
     * <b>The two exits that used to be silent now speak, and the merged one names its half.</b> The controller guard
     * that used to fall through without a word prints {@code blocked=not-a-wide-controller} - one line for both halves
     * of its disjunction, because {@code PeGtWideControllerMixin} is mixed into {@code MTEMultiBlockBase}, so nothing is
     * a wide controller without being a multiblock. The endpoint guard prints the side that is absent, one string per
     * side and no third. The guard that used to merge "not pan-galactic" with "no divergence hatch" prints the half it
     * tested first.
     *
     * <p><b>Naming them bought nothing.</b> The owner lookup, the hatch lookup, the prepaid flag, the stocking port,
     * the exposure reads and the three role reads are the counts measured before the two lines existed - naming a side
     * re-reads no role, because the chain that names it is the guard itself - so every decision is still taken by the
     * expression that always took it.</p>
     */
    @Test
    public void theTwoSilentExitsSpeakAndTheMergedOneNamesItsHalf() throws Exception {
        final MethodNode schedule = only(mixin(), "pe$schedule");
        final List<AbstractInsnNode> body = code(schedule);
        final List<String> loaded = reasons(schedule);

        assertTrue("the controller guard names itself: " + loaded, loaded.contains("blocked=not-a-wide-controller"));
        assertTrue("the endpoint guard names the item side: " + loaded,
            loaded.contains("blocked=missing-output-role item"));
        assertTrue("the endpoint guard names the fluid side: " + loaded,
            loaded.contains("blocked=missing-output-role fluid"));
        assertEquals("one string per endpoint side and no third", 2,
            loaded.stream().filter(reason -> reason.startsWith("blocked=missing-output-role")).count());
        assertTrue("the owner is named before the hatch, as the guard tested them: " + loaded,
            loaded.indexOf("blocked=not-pan-galactic") < loaded.indexOf("blocked=no-divergence-hatch"));

        assertEquals("the owner lookup is still taken once", 1, countCalls(body, PE_BIG_PARALLEL, "hostFor"));
        assertEquals("the hatch lookup is still taken once", 1, countCalls(body, PE_BIG_PARALLEL, "moduleHost"));
        assertEquals("the prepaid flag is still read once", 1, countCalls(body, PE_PREPAID, "pe$lastPrepaid"));
        assertEquals("the stocking port is still resolved once", 1,
            countCalls(body, HATCH, "pe$stockingInputPortIfAny"));
        assertEquals("the exposure is still read three times, where the lanes read it", 3,
            countCalls(body, STOCKING, "pe$ownsExposure"));
        assertEquals("naming a side cost no role read: two endpoints, then the dual-input gate", 3,
            countCalls(body, HATCH, "pe$roleEnabled"));
    }

    /**
     * <b>The gate, the clock and the position.</b> The line is built only while {@code GTHatchConfig.debug()} is on: the
     * switch is read once, before anything is printed. It is throttled by one {@code System.currentTimeMillis} read against
     * the 1000 ms floor and by one write of the class's own static {@code long} clock, taken before the print - so a machine
     * that checks a recipe every tick writes at most one line per second, however many machines are refusing. The position
     * is the machine's base tile and the three coordinate reads the {@code [PEHatch] merge:} line already prints, with
     * {@code ?} when there is no tile to name.
     */
    @Test
    public void theLineIsGatedClockThrottledAndNamesTheMachine() throws Exception {
        final ClassNode node = mixin();
        final List<AbstractInsnNode> line = code(only(node, "pe$logDivergence"));

        assertEquals("the debug switch is read once", 1, countCalls(line, DEBUG_CONFIG, "debug"));
        final int print = indexOfCall(line, LOGGER, "logInfo");
        assertTrue("the line is printed", print >= 0);
        assertTrue("the gate is read before anything is printed", indexOfCall(line, DEBUG_CONFIG, "debug") < print);
        assertEquals("one clock read per print", 1, countCalls(line, "java/lang/System", "currentTimeMillis"));
        assertTrue("the floor is the 1000 ms constant", hasLong(line, 1000L));

        final FieldNode clock = field(node, "pe$divergenceLogAt");
        assertEquals("the clock is a long", "J", clock.desc);
        assertTrue("the clock is static", (clock.access & Opcodes.ACC_STATIC) != 0);
        assertTrue("the clock is private", (clock.access & Opcodes.ACC_PRIVATE) != 0);
        int writes = 0;
        int write = -1;
        for (int i = 0; i < line.size(); i++) {
            if (!(line.get(i) instanceof FieldInsnNode)) continue;
            final FieldInsnNode access = (FieldInsnNode) line.get(i);
            if (access.getOpcode() != Opcodes.PUTSTATIC) continue;
            assertEquals("the clock is the mixin's own field", MIXIN, access.owner);
            assertEquals(clock.name, access.name);
            writes++;
            write = i;
        }
        assertEquals("the clock is written once", 1, writes);
        assertTrue("the clock is spent before the print, never after", write < print);

        final List<String> called = new ArrayList<>();
        for (AbstractInsnNode instruction : line) {
            if (instruction instanceof MethodInsnNode) called.add(((MethodInsnNode) instruction).name);
        }
        assertTrue(called.toString(), called.contains("getBaseMetaTileEntity"));
        assertTrue(called.toString(), called.contains("getXCoord"));
        assertTrue(called.toString(), called.contains("getYCoord"));
        assertTrue(called.toString(), called.contains("getZCoord"));
        assertEquals("one print, and it is the single-String overload", "(Ljava/lang/String;)V",
            onlyCall(line, LOGGER, "logInfo").desc);

        final List<String> strings = constants(only(node, "pe$logDivergence"));
        final int at = strings.indexOf(" | at=");
        assertTrue("the line carries a position at the end: " + strings,
            strings.contains(LINE) && at > strings.indexOf(" | stage=") && at > 0);
        assertTrue("a machine without a tile answers ?", strings.contains("?"));
    }

    /**
     * <b>Nothing else moved.</b> The two scheduling handlers still carry the injection points they had - four {@code @Inject}
     * methods in the whole class, {@code pe$schedule} on {@code process} at {@code RETURN} with {@code require = 1}, and no
     * annotation on the helper - and both keep the exit count and the lane loop they were measured with before the diagnosis
     * existed: seven {@code RETURN} in {@code pe$schedule} and four in {@code pe$scheduleBig}, the 5 ms deadline, the two
     * {@code nanoTime} reads that spend it, and the one re-entrant {@code process} call per lane.
     *
     * <p><b>The big path's lane cap is the machine's own now.</b> {@code pe$scheduleBig} used to run {@code candidate <
     * 64}; it runs {@code candidate < threads}, where {@code threads} is read once off role 24's hatch
     * ({@code MTEHatchProjectEBase.pe$threads}, the astral array slot). The two facts that make that substitution safe are
     * pinned here: the literal is <b>gone</b> from the big path and the accessor is called exactly once in it - while
     * {@code pe$schedule}'s wide path keeps its 64 explicitly out of scope - and the deadline, which is the only thing
     * that can end that loop under the paradox value {@link Integer#MAX_VALUE}, is still loaded there.</p>
     *
     * <p>Naming the refused conjunct therefore did not split a guard into several exits and did not add an exit: the
     * conjuncts are the ones that always decided the return.</p>
     */
    @Test
    public void theInjectionPointsAndTheLaneLoopsDidNotMove() throws Exception {
        final ClassNode node = mixin();

        int handlers = 0;
        for (MethodNode method : node.methods) {
            if (annotationOf(method, INJECT_DESC) != null) handlers++;
        }
        assertEquals("no injection point was added", 4, handlers);
        final AnnotationNode inject = annotationOf(only(node, "pe$schedule"), INJECT_DESC);
        assertNotNull("pe$schedule still injects into process", inject);
        assertEquals("process", first(value(inject, "method")));
        assertEquals("a renamed host must fail loudly", 1, value(inject, "require"));
        assertEquals("the helper is not a third handler", null, annotationOf(only(node, "pe$scheduleBig"), INJECT_DESC));

        for (String name : Arrays.asList("pe$schedule", "pe$scheduleBig")) {
            final List<AbstractInsnNode> body = code(only(node, name));
            final int expected = name.equals("pe$schedule") ? 7 : 4;
            assertEquals(name + " keeps the exits it had", expected, countOpcodes(body, Opcodes.RETURN));
            assertTrue(name + " keeps its one deadline", hasLong(body, 5_000_000L));
            assertEquals(name + " keeps the two nanoTime reads that spend it", 2,
                countCalls(body, "java/lang/System", "nanoTime"));
            assertEquals(name + " keeps its one re-entrant lane", 1, countCalls(body, PROCESSING_LOGIC, "process"));
        }
        // The wide path is out of the slot's scope and keeps its literal; the big path takes the machine's quota.
        assertEquals("pe$schedule keeps its one lane cap", 1, countBytePush(code(only(node, "pe$schedule")), 64));
        final List<AbstractInsnNode> big = code(only(node, "pe$scheduleBig"));
        assertEquals("the big path has no lane cap literal left", 0, countBytePush(big, 64));
        assertEquals("the big path takes its quota from the machine", 1, countCalls(big, HATCH, "pe$threads"));
    }

    /**
     * <b>The diagnosis added no state and is reachable only as a method.</b> The class holds one static field - the clock -
     * and {@code pe$logDivergence} is a private instance method, so nothing it says can be handed to the target class as
     * new mutable state beyond the one {@code long}.
     *
     * <p>The seven pe$ fields include the candidate/source list captured before consumption and the forced pattern
     * inventory. They preserve live source identity across lanes; neither stores a copied ingredient quantity.</p>
     */
    @Test
    public void theOnlyStateAddedIsTheClock() throws Exception {
        final ClassNode node = mixin();
        final List<String> statics = new ArrayList<>();
        int fields = 0;
        for (FieldNode candidate : node.fields) {
            if (!candidate.name.startsWith("pe$")) continue;
            fields++;
            if ((candidate.access & Opcodes.ACC_STATIC) != 0) statics.add(candidate.name);
        }
        assertEquals("scheduler, ledger, copy count, forced recipe, clock, candidate sources and forced inventory", 7, fields);
        assertEquals(Arrays.asList("pe$divergenceLogAt"), statics);

        final MethodNode line = only(node, "pe$logDivergence");
        assertEquals("private", Opcodes.ACC_PRIVATE, line.access & Opcodes.ACC_PRIVATE);
        assertEquals("an instance method, not a static one", 0, line.access & Opcodes.ACC_STATIC);
    }

    /** Candidate discovery belongs before consumption, and must visit the structure's inventories rather than
     * searching only the already-consumed first lane. Live item/fluid arrays, including shared tools, are retained. */
    @Test
    public void candidatesAreCapturedBeforeConsumptionFromEachInventory() throws Exception {
        final ClassNode node = mixin();
        final MethodNode begin = only(node, "pe$begin");
        final AnnotationNode inject = annotationOf(begin, INJECT_DESC);
        assertEquals("process", first(value(inject, "method")));
        assertEquals(1, countCalls(code(begin), MIXIN, "pe$captureCandidates"));
        assertEquals(0, countCalls(code(only(node, "pe$scheduleBig")), MIXIN, "findRecipeMatches"));
        final List<AbstractInsnNode> capture = code(only(node, "pe$captureCandidates"));
        assertEquals(1, countCalls(capture, "gregtech/common/tileentities/machines/IDualInputHatch", "inventories"));
        assertEquals(1, countCalls(capture, "gregtech/common/tileentities/machines/IDualInputHatch", "getSharedItems"));
        assertEquals(1, countCalls(capture, "org/apache/commons/lang3/ArrayUtils", "addAll"));
        assertEquals(1, countCalls(code(only(node, "pe$collectCandidates")), MIXIN, "findRecipeMatches"));
        assertEquals(0, countCalls(capture, "net/minecraft/item/ItemStack", "copy"));
    }

    /** GT's activeDualInv cache bypasses findRecipeMatches. Clear it before process and restore only the
     * transactional PatternSlot in the search hook, so the helper reserves the actual pattern's stock. */
    @Test
    public void forcedLaneBindsItsSourceAndBypassesTheCachedPatternBranch() throws Exception {
        final ClassNode node = mixin();
        final List<AbstractInsnNode> big = code(only(node, "pe$scheduleBig"));
        int process = -1, forcedInventory = -1, clearedCache = -1;
        for (int i = 0; i < big.size(); i++) {
            final AbstractInsnNode instruction = big.get(i);
            if (instruction instanceof MethodInsnNode && ((MethodInsnNode) instruction).name.equals("process")) process = i;
            if (instruction instanceof FieldInsnNode && instruction.getOpcode() == Opcodes.PUTFIELD) {
                final String field = ((FieldInsnNode) instruction).name;
                if (field.equals("pe$forcedInventory") && process < 0) forcedInventory = i;
                if (field.equals("activeDualInv") && process < 0) clearedCache = i;
            }
        }
        assertTrue("source is bound before process", forcedInventory >= 0 && forcedInventory < process);
        assertTrue("cached-pattern fast path is disabled before process", clearedCache > forcedInventory && clearedCache < process);
        final List<AbstractInsnNode> distinct = code(only(node, "pe$distinct"));
        boolean restoresPattern = false;
        for (AbstractInsnNode instruction : distinct) {
            if (instruction instanceof FieldInsnNode && instruction.getOpcode() == Opcodes.PUTFIELD
                && ((FieldInsnNode) instruction).name.equals("activeDualInv")) restoresPattern = true;
        }
        assertTrue("search restores the source for transactional reservation", restoresPattern);
        assertEquals(2, countCalls(distinct, "java/util/stream/Stream", "filter"));
    }

    /** Regression: candidate collection must retain a first match even when a lazy query spends the budget,
     * and another populated inventory must be considered before the clock may stop the scan. */
    @Test
    public void budgetCannotDiscardTheFirstAlternative() throws Exception {
        final ClassNode node = mixin();
        final List<AbstractInsnNode> collect = code(only(node, "pe$collectCandidates"));
        assertTrue("source query has an identity deduplication set",
            countCalls(collect, "java/util/Set", "add") > 0);
        final List<AbstractInsnNode> capture = code(only(node, "pe$captureCandidates"));
        assertEquals("an unrelated stocking port must not suppress pattern discovery", 1,
            countCalls(capture, STOCKING, "pe$ownsExposure"));
        assertTrue("at least one alternative source bypasses the elapsed budget",
            countOpcodes(capture, Opcodes.IFEQ) > 0);
        final List<AbstractInsnNode> big = code(only(node, "pe$scheduleBig"));
        assertEquals("only the port exposing the current inputs selects the stocking branch", 1,
            countCalls(big, STOCKING, "pe$ownsExposure"));
    }

    // ---------------------------------------------------------------- role 24's astral array slot

    /**
     * <b>One number in, one number out, four bands and one return each.</b> The formula is
     * {@code MTEHatchProjectEBase.pe$threadsFor(int)}, private static by rule, so it is read off the bytes like every
     * other piece of GregTech-linked arithmetic in this tree: the test JVM has no {@code ProcessingLogic} and no
     * {@code MTEHatchOutputBus}, so the class itself cannot be loaded - but every band is a constant of the instruction
     * list, and that is exactly what a changed band would move.
     *
     * <p>The eight boundary values the spec names, computed from those constants by hand: {@code n = 0} - 1,
     * {@code 1} - 2, {@code 2} - 4, {@code 16} - 65536, {@code 17} - 65536, {@code 63} - 65536,
     * {@code 64} - {@link Integer#MAX_VALUE}, {@code 65} - {@link Integer#MAX_VALUE} (clamped to 64 first).</p>
     */
    @Test
    public void theThreadCountFormulaHasFourBands() throws Exception {
        final MethodNode formula = only(bytes(HATCH), "pe$threadsFor");
        assertEquals("private", Opcodes.ACC_PRIVATE, formula.access & Opcodes.ACC_PRIVATE);
        assertEquals("static: no block state can leak into the arithmetic", Opcodes.ACC_STATIC,
            formula.access & Opcodes.ACC_STATIC);
        assertEquals("one int in, one int out", "(I)I", formula.desc);

        final List<AbstractInsnNode> body = code(formula);
        assertEquals("the count is clamped on the way in", 1, countCalls(body, "java/lang/Math", "min"));
        assertEquals("at both ends", 1, countCalls(body, "java/lang/Math", "max"));
        assertTrue("the cap is the slot's own", hasInt(body, MTEHatchProjectEBase.PE_ASTRAL_SLOT_CAP));
        assertTrue("the doubling band ends at 16", hasInt(body, 16));
        assertTrue("the saturated band pays 65536", hasInt(body, MTEHatchProjectEBase.PE_THREADS_SATURATED));
        assertTrue("a full slot pays Integer.MAX_VALUE", hasInt(body, Integer.MAX_VALUE));
        assertEquals("2^n is one shift, not a loop", 1, countOpcodes(body, Opcodes.ISHL));
        assertEquals("four bands, one return each", 4, countOpcodes(body, Opcodes.IRETURN));
    }

    /**
     * <b>The slot is one int of the block's own, and nothing else may go in.</b> The count is a <b>private instance</b>
     * field - never a static, which is what a global counter would have been - and the tag it is saved and synced under is
     * the same key in all four places that touch it: the two halves of the save file and the two halves of the description
     * packet. The item rule is the fabricator's own class, tested by {@code instanceof}, so a dirt cannot be put in even by
     * a hand-built packet.
     */
    @Test
    public void theSlotIsOneNumberOnTheBlockAndNeverAStatic() throws Exception {
        final ClassNode hatch = bytes(HATCH);
        final FieldNode slot = field(hatch, "pe$astralArrays");
        assertEquals("the slot's content is one int", "I", slot.desc);
        assertEquals("private", Opcodes.ACC_PRIVATE, slot.access & Opcodes.ACC_PRIVATE);
        assertEquals("and never a global", 0, slot.access & Opcodes.ACC_STATIC);

        for (String name : Arrays.asList("saveNBTData", "loadNBTData", "getDescriptionData", "onDescriptionPacket")) {
            assertTrue(name + " does not carry the slot", constants(only(hatch, name)).contains(ASTRAL_TAG));
        }

        final List<AbstractInsnNode> accept = code(only(hatch, "pe$isAstralArray"));
        int tested = 0;
        for (AbstractInsnNode instruction : accept) {
            if (instruction.getOpcode() != Opcodes.INSTANCEOF) continue;
            if (ASTRAL_ITEM.equals(((TypeInsnNode) instruction).desc)) tested++;
        }
        assertEquals("the slot takes the fabricator and nothing else", 1, tested);

        final MethodNode move = only(hatch, "pe$moveAstral");
        assertEquals("public: the panel's packet reaches it", Opcodes.ACC_PUBLIC, move.access & Opcodes.ACC_PUBLIC);
        final List<AbstractInsnNode> body = code(move);
        assertEquals("what fits is debited from the hand", 1, countCalls(body, INVENTORY, "decrStackSize"));
        assertEquals("and the slot is handed back through the inventory", 1,
            countCalls(body, INVENTORY, "addItemStackToInventory"));
    }

    /**
     * <b>The panel prints what the block holds, and the slot is drawn before the row's switch is asked.</b> The count and
     * the thread count both come off the tile (two accessor calls, no arithmetic on this side), the four labels are
     * language keys rather than literals, and the slot is drawn <b>above</b> the {@code pe$isRegistered} return of
     * {@code pe$drawNotesPane} - a switched off row that still holds the player's arrays must not be able to hide them.
     * One click is one packet on role 24's own operation.
     */
    @Test
    public void thePanelDrawsTheSlotBeforeTheSwitchAndSendsTheDirection() throws Exception {
        final ClassNode panel = bytes(CLIENT);

        final MethodNode draw = only(panel, "pe$drawAstralSlot");
        final List<AbstractInsnNode> body = code(draw);
        assertEquals("the count is the block's", 1, countCalls(body, CLIENT, "pe$astralArrays"));
        assertEquals("and so is the thread count", 1, countCalls(body, CLIENT, "pe$threads"));
        assertEquals("the slot's own reader asks the block", 1,
            countCalls(code(only(panel, "pe$astralArrays")), HATCH, "pe$astralArrays"));
        assertEquals("and so does the thread reader", 1, countCalls(code(only(panel, "pe$threads")), HATCH, "pe$threads"));

        final List<String> printed = constants(draw);
        for (String key : SLOT_KEYS) {
            assertTrue(key + " is not a key of the slot pane: " + printed, printed.contains(key));
        }

        final List<AbstractInsnNode> notes = code(only(panel, "pe$drawNotesPane"));
        final int slotAt = indexOfCall(notes, CLIENT, "pe$drawAstralSlot");
        final int registeredAt = indexOfCall(notes, CLIENT, "pe$isRegistered");
        assertTrue("the pane still draws the slot", slotAt >= 0);
        assertTrue("the pane still asks whether the row is registered", registeredAt >= 0);
        assertTrue("the slot is drawn before the switch is asked", slotAt < registeredAt);

        final List<AbstractInsnNode> click = code(only(panel, "pe$clickAstral"));
        assertEquals("one click, one packet", 1,
            countCalls(click, "moze_intel/projecte/integration/gt/PEGTHatchNetwork", "sendOp"));
        assertTrue("the operation is role 24's own", hasInt(click, MTEHatchProjectEBase.PE_OP_ASTRAL_ARRAYS));
    }

    /** <b>Every label the slot prints exists in both languages, and the two disagree</b> - i.e. zh_CN translates it. */
    @Test
    public void theFourSlotKeysExistInBothLanguages() throws Exception {
        final Map<String, String> en = langFile("en_US.lang");
        final Map<String, String> zh = langFile("zh_CN.lang");
        for (String key : SLOT_KEYS) {
            assertTrue(key + " is missing from en_US.lang", en.containsKey(key));
            assertTrue(key + " is missing from zh_CN.lang", zh.containsKey(key));
            assertFalse(key + " is not translated", en.get(key).equals(zh.get(key)));
        }
    }

    /** One {@code .lang} file of this mod as key/value pairs; blank lines and {@code #} comments are skipped. */
    private static Map<String, String> langFile(String name) throws Exception {
        final Map<String, String> out = new LinkedHashMap<>();
        try (InputStream in = PeGtDivergenceDiagnosticsTest.class.getClassLoader()
            .getResourceAsStream("assets/projecte/lang/" + name)) {
            assertNotNull(name + " is not on the test classpath", in);
            final BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (line.isEmpty() || line.charAt(0) == '#') continue;
                final int eq = line.indexOf('=');
                if (eq <= 0) continue;
                out.put(line.substring(0, eq), line.substring(eq + 1));
            }
        }
        return out;
    }
}

