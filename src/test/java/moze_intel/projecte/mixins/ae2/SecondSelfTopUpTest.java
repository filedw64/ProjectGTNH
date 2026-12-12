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
import org.spongepowered.asm.lib.Type;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.FieldInsnNode;
import org.spongepowered.asm.lib.tree.FieldNode;
import org.spongepowered.asm.lib.tree.LdcInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;
import org.spongepowered.asm.lib.tree.TryCatchBlockNode;

/**
 * <b>Cross-recipe parallel inside one table</b> - role 29 merging several different recipes of the <i>same</i> recipe map
 * into one progress (25T of magnesium dust and 25T of beryllium dust out of one furnace table) - read off the bytes of
 * {@code PeGtSecondSelfUnionMixin} and {@code GTHatchConfig}.
 *
 * <p>The bytes and not the classes, for the reason {@link SecondSelfUnionDiagnosticsTest} gives: GregTech is
 * {@code compileOnly} here, so the test JVM holds no {@code ProcessingLogic} to load. That is no weaker here, because
 * every property worth guarding is a property of an instruction list: which method searches a table, what is copied and
 * what is written in place, where the refusal sits relative to the claimed loop, and which constant the line ends with.</p>
 *
 * <p>One test per rule of the feature: the switch is a config key with its own range (C); the merge keeps its two
 * {@code pe$memberOf} searches and hands the top-up to a method of its own (B, and the bytecode assertion
 * {@code SecondSelfUnionDiagnosticsTest} already pins); the remaining view is a copy and a catalyst is never debited (B);
 * a candidate is compared by content and not by instance (B); a sum the top-up made unbuildable drops the top-up and
 * keeps the merge (D); the line ends with the new segment and no older field moved (E); a failed own search no longer
 * returns before the claimed tables (A); and both methods that replace the input view restore it in a {@code finally}.</p>
 */
public class SecondSelfTopUpTest {

    private static final String MIXIN_CLASS = "moze_intel/projecte/mixins/ae2/PeGtSecondSelfUnionMixin";
    private static final String CONFIG_CLASS = "moze_intel/projecte/integration/gt/GTHatchConfig";
    private static final String ITEM_STACK = "net/minecraft/item/ItemStack";

    private static ClassNode read(String internalName) throws Exception {
        final ClassNode node = new ClassNode();
        try (InputStream in = SecondSelfTopUpTest.class.getClassLoader()
            .getResourceAsStream(internalName + ".class")) {
            assertNotNull(internalName + ".class is not on the test classpath", in);
            new ClassReader(in).accept(node, 0);
        }
        return node;
    }

    /** The one method of that name; fails when the name is overloaded. */
    private static MethodNode only(ClassNode node, String name) {
        MethodNode found = null;
        int count = 0;
        for (MethodNode method : node.methods) {
            if (!method.name.equals(name)) continue;
            found = method;
            count++;
        }
        assertEquals(name + " is declared once", 1, count);
        assertNotNull(name + " is declared", found);
        return found;
    }

    /** The one method of that name taking {@code arity} arguments - {@code pe$logMerge} has four overloads. */
    private static MethodNode overload(ClassNode node, String name, int arity) {
        MethodNode found = null;
        int count = 0;
        for (MethodNode method : node.methods) {
            if (!method.name.equals(name) || Type.getArgumentTypes(method.desc).length != arity) continue;
            found = method;
            count++;
        }
        assertEquals(name + "/" + arity + " is declared once", 1, count);
        assertNotNull(name + "/" + arity + " is declared", found);
        return found;
    }

    private static FieldNode field(ClassNode node, String name) {
        for (FieldNode candidate : node.fields) {
            if (candidate.name.equals(name)) return candidate;
        }
        fail(name + " is not declared");
        return null;
    }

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

    /** The instruction index of the {@code nth} (0-based) call to {@code name}; fails when there is none. */
    private static int callAt(MethodNode method, String name, int nth) {
        int seen = 0;
        final AbstractInsnNode[] instructions = method.instructions.toArray();
        for (int i = 0; i < instructions.length; i++) {
            if (instructions[i] instanceof MethodInsnNode && ((MethodInsnNode) instructions[i]).name.equals(name)) {
                if (seen++ == nth) return i;
            }
        }
        fail(method.name + method.desc + " makes fewer than " + (nth + 1) + " calls to " + name);
        return -1;
    }

    private static int callAt(MethodNode method, String name) {
        return callAt(method, name, 0);
    }

    /** The index of the first access to the field {@code name} at or after {@code from}, or {@code -1}. */
    private static int fieldAt(MethodNode method, String name, int from) {
        final AbstractInsnNode[] instructions = method.instructions.toArray();
        for (int i = Math.max(from, 0); i < instructions.length; i++) {
            if (instructions[i] instanceof FieldInsnNode && ((FieldInsnNode) instructions[i]).name.equals(name)) {
                return i;
            }
        }
        return -1;
    }

    /** Whether a return instruction sits in {@code [from, to)} - i.e. whether that range can exit the method. */
    private static boolean exitsBetween(MethodNode method, int from, int to) {
        final AbstractInsnNode[] instructions = method.instructions.toArray();
        for (int i = Math.max(from, 0); i < to && i < instructions.length; i++) {
            final int opcode = instructions[i].getOpcode();
            if (opcode == Opcodes.RETURN || opcode == Opcodes.ARETURN || opcode == Opcodes.IRETURN
                || opcode == Opcodes.LRETURN || opcode == Opcodes.DRETURN || opcode == Opcodes.FRETURN) {
                return true;
            }
        }
        return false;
    }

    /** Whether any branch instruction sits in {@code [from, from + window)}. */
    private static boolean branchesWithin(MethodNode method, int from, int window) {
        final AbstractInsnNode[] instructions = method.instructions.toArray();
        for (int i = Math.max(from, 0); i < from + window && i < instructions.length; i++) {
            final int opcode = instructions[i].getOpcode();
            if (opcode >= Opcodes.IFEQ && opcode <= Opcodes.IF_ACMPNE) return true;
            if (opcode == Opcodes.IFNULL || opcode == Opcodes.IFNONNULL || opcode == Opcodes.GOTO) return true;
        }
        return false;
    }

    /**
     * <b>C: the switch is a config key with its own range.</b> The three bounds are compile-time constants of
     * {@code GTHatchConfig} - {@code 1} (off), {@code 8} (the ceiling) and {@code 4} (the default) - {@code load} passes
     * the key to the same bounded-int reader every other count of that file uses and writes the field, and the getter
     * reads that one field.
     */
    @Test
    public void theSameTableCapIsAConfigKeyOfItsOwnRange() throws Exception {
        final ClassNode config = read(CONFIG_CLASS);
        assertEquals("1 = one member per table, i.e. the top-up off", Integer.valueOf(1),
            field(config, "MIN_SECOND_SELF_TABLE_MEMBERS").value);
        assertEquals("the ceiling", Integer.valueOf(8), field(config, "MAX_SECOND_SELF_TABLE_MEMBERS").value);
        assertEquals("the default", Integer.valueOf(4), field(config, "DEFAULT_SECOND_SELF_TABLE_MEMBERS").value);

        final MethodNode load = only(config, "load");
        final int key = constantAt(load, "secondSelfSameTableMembers");
        assertTrue("the key is named in load", key >= 0);
        final int reader = callAfter(load, "pe$readStockingInt", key);
        assertTrue("the key is handed to the bounded reader the other counts use: " + key + " then " + reader,
            reader > key && reader - key < 20);
        boolean written = false;
        for (AbstractInsnNode instruction : load.instructions.toArray()) {
            if (instruction instanceof FieldInsnNode && instruction.getOpcode() == Opcodes.PUTSTATIC
                && ((FieldInsnNode) instruction).name.equals("secondSelfSameTableMembers")) {
                written = true;
            }
        }
        assertTrue("load writes the field it read", written);

        final MethodNode getter = only(config, "secondSelfSameTableMembers");
        assertTrue("a static read, so a recipe check costs one field", (getter.access & Opcodes.ACC_STATIC) != 0);
        assertEquals("no argument", 0, Type.getArgumentTypes(getter.desc).length);
        assertEquals("an int", Type.INT_TYPE, Type.getReturnType(getter.desc));
        assertTrue("and it reads the one field of that name", fieldAt(getter, "secondSelfSameTableMembers", 0) >= 0);
    }

    /** The index of the first call to {@code name} at or after {@code from}, or {@code -1}. */
    private static int callAfter(MethodNode method, String name, int from) {
        final AbstractInsnNode[] instructions = method.instructions.toArray();
        for (int i = Math.max(from, 0); i < instructions.length; i++) {
            if (instructions[i] instanceof MethodInsnNode && ((MethodInsnNode) instructions[i]).name.equals(name)) {
                return i;
            }
        }
        return -1;
    }

    /** The index of the last load of {@code constant}, or {@code -1}. */
    private static int lastConstantAt(MethodNode method, String constant) {
        final AbstractInsnNode[] instructions = method.instructions.toArray();
        int found = -1;
        for (int i = 0; i < instructions.length; i++) {
            if (instructions[i] instanceof LdcInsnNode && constant.equals(((LdcInsnNode) instructions[i]).cst)) {
                found = i;
            }
        }
        return found;
    }

    /** The index of the first load of {@code constant}, or {@code -1}. */
    private static int constantAt(MethodNode method, String constant) {
        final AbstractInsnNode[] instructions = method.instructions.toArray();
        for (int i = 0; i < instructions.length; i++) {
            if (instructions[i] instanceof LdcInsnNode && constant.equals(((LdcInsnNode) instructions[i]).cst)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * <b>B, and the shape {@code SecondSelfUnionDiagnosticsTest} pins.</b> {@code pe$merge} still makes exactly two
     * {@code pe$memberOf} calls - the host's own table and the claimed loop - one {@code pe$fallbackBase} attempt and one
     * {@code pe$ownProbe}; the top-up is one call to a method of its own, which is what lets a table be searched again
     * without touching the {@code filter/findFirst} shape of {@code pe$memberOf}. The cap is read before the top-up, and
     * the top-up runs before the sum is built.
     */
    @Test
    public void theTopUpIsItsOwnMethodBehindTheConfigGetter() throws Exception {
        final ClassNode node = read(MIXIN_CLASS);
        final MethodNode merge = only(node, "pe$merge");
        assertEquals("own, then the claimed loop", 2, countCalls(merge, "pe$memberOf"));
        assertEquals("the base member is looked for once per merge", 1, countCalls(merge, "pe$fallbackBase"));
        assertEquals("the own=0 probe keeps its one call site", 1, countCalls(merge, "pe$ownProbe"));
        assertEquals("the top-up is one call, not one per table", 1, countCalls(merge, "pe$topUp"));
        assertEquals("and the merge searches nothing itself", 0, countCalls(merge, "pe$moreMembers"));

        final int want = callAt(merge, "secondSelfSameTableMembers");
        final int topUp = callAt(merge, "pe$topUp");
        final int combined = callAt(merge, "pe$combined");
        assertTrue("the cap is read first: " + want + " then " + topUp, want < topUp);
        assertTrue("collect, top up, then build the sum: " + topUp + " then " + combined, topUp < combined);

        final MethodNode driver = only(node, "pe$topUp");
        assertEquals("the host's own table and the claimed loop, i.e. every table once", 2,
            countCalls(driver, "pe$moreMembers"));
        assertEquals("every table that fed a member is named there", 2, countCalls(driver, "pe$tableName"));

        final MethodNode more = only(node, "pe$moreMembers");
        assertEquals("the remaining view is built once per call", 1, countCalls(more, "pe$remainingItems"));
        assertEquals("each candidate is a fresh row", 1, countCalls(more, "pe$freshMatch"));
        assertEquals("and each accepted member is debited before the next search", 1, countCalls(more, "pe$debitItems"));
    }

    /**
     * <b>B: the remaining view is a copy, and the debit lands on that copy.</b> {@code pe$copyItems} is the only producer
     * of the view and it copies every stack; {@code pe$debitItems} is the only writer and writes {@code stackSize} on the
     * stacks of that copy - it never calls {@code copy} itself - and it walks the recipe's own combined ingredient rows
     * (ore dictionary resolved) rather than the raw {@code mInputs}.
     */
    @Test
    public void theRemainingViewIsACopyAndTheDebitLandsOnIt() throws Exception {
        final ClassNode node = read(MIXIN_CLASS);

        final MethodNode copy = only(node, "pe$copyItems");
        boolean copies = false;
        for (MethodInsnNode call : calls(copy)) {
            if (call.name.equals("copy") && call.owner.equals(ITEM_STACK)) copies = true;
        }
        assertTrue("the view holds copies, so a debit can never move GregTech's own stacks", copies);

        final MethodNode view = only(node, "pe$remainingItems");
        assertEquals("the view starts as a copy of the entry view", 1, countCalls(view, "pe$copyItems"));
        assertEquals("and every collected member is paid out of it", 1, countCalls(view, "pe$debitItems"));

        final MethodNode debit = only(node, "pe$debitItems");
        assertEquals("the rows GregTech itself charges, not mInputs", 1, countCalls(debit, "pe$combinedInputs"));
        assertEquals("one match test per row and slot", 1, countCalls(debit, "pe$ingredientMatches"));
        assertEquals("the debit never copies: it moves the view's own stacks", 0, countCalls(debit, "copy"));
        assertTrue("the view's own stackSize is what it writes", fieldAt(debit, "stackSize", 0) >= 0);

        // The catalyst guard: the amount is read, a branch leaves the row, and only then may the row be matched.
        final int amount = fieldAt(debit, "inputAmount", 0);
        assertTrue("inputAmount is read", amount >= 0);
        final int match = callAt(debit, "pe$ingredientMatches");
        assertTrue("a row of amount 0 (a catalyst) never reaches the match, so it never debits: " + amount + " .. "
            + match, amount < match && branchesWithin(debit, amount, 10));
    }

    /**
     * <b>B: a candidate is compared by content, not by instance.</b> The signature covers the two item arrays and the two
     * fluid arrays, entry by entry and amount by amount ({@code stackSize} included, which {@code ItemStack#isItemEqual}
     * alone ignores), and the top-up's filter is {@code pe$usableMember} <i>and</i> that test - which is what keeps a
     * backend that rebuilds its recipe per search from contributing the same row twice.
     */
    @Test
    public void aCandidateIsComparedByContentAndNotByIdentity() throws Exception {
        final ClassNode node = read(MIXIN_CLASS);

        final MethodNode signature = only(node, "pe$sameSignature");
        assertEquals("the item inputs and outputs", 2, countCalls(signature, "pe$sameItems"));
        assertEquals("the fluid inputs and outputs", 2, countCalls(signature, "pe$sameFluids"));

        final MethodNode item = only(node, "pe$sameItem");
        final List<String> itemCalls = new ArrayList<>();
        for (MethodInsnNode call : calls(item)) itemCalls.add(call.name);
        assertTrue("the item and its damage: " + itemCalls, itemCalls.contains("isItemEqual"));
        assertTrue("the tag: " + itemCalls, itemCalls.contains("areItemStackTagsEqual"));
        assertTrue("the amount, which isItemEqual ignores", fieldAt(item, "stackSize", 0) >= 0);

        final MethodNode fresh = only(node, "pe$freshMember");
        assertEquals("a candidate must be usable", 1, countCalls(fresh, "pe$usableMember"));
        assertEquals("and must be new by content", 1, countCalls(fresh, "pe$sameSignature"));

        final MethodNode match = only(node, "pe$freshMatch");
        assertEquals("the plain search and the rotated retry both ask for a fresh row", 2, countCalls(match, "pe$firstFresh"));
        assertEquals("within the same per-item cap as the collecting loop", 1, countCalls(match, "pe$rotatedItems"));
        assertEquals("one search, one guard", 1, countCalls(only(node, "pe$firstFresh"), "pe$freshMember"));
    }

    /**
     * <b>D: a sum the top-up made unbuildable drops the added members, not the merge.</b> {@code pe$combined} is called
     * twice - once over every member, once over the collected ones after the tail the top-up appended is removed - and the
     * removal sits between the two attempts, so the merge the tables had without the top-up is still offered.
     */
    @Test
    public void anUnbuildableSumDropsOnlyWhatTheTopUpAdded() throws Exception {
        final MethodNode merge = only(read(MIXIN_CLASS), "pe$merge");
        assertEquals("the sum is built again from the collected members", 2, countCalls(merge, "pe$combined"));
        assertEquals("the top-up members are the tail of the list", 1, countCalls(merge, "subList"));
        assertTrue("they are removed, and the debug tokens with them", countCalls(merge, "clear") >= 2);
        final int drop = callAt(merge, "subList");
        final int first = callAt(merge, "pe$combined", 0);
        final int second = callAt(merge, "pe$combined", 1);
        assertTrue("the drop sits between the two attempts: " + first + " " + drop + " " + second,
            first < drop && drop < second);
    }

    /**
     * <b>E: the new segment is appended after every field the line had.</b> The builder's own constant list is unchanged -
     * the eleven fields in the order they have always been written, {@code | ownFallback=} last - and the new
     * {@code | topup=} lives in {@code pe$topupSegment}, which is called once and names no table itself. Every other exit
     * still writes the segment, with the empty answer, through the overload that passes {@code null}.
     */
    @Test
    public void theLineAppendsTheTopUpAfterEveryFieldItHad() throws Exception {
        final ClassNode node = read(MIXIN_CLASS);
        MethodNode line = null;
        for (MethodNode method : node.methods) {
            if (method.name.equals("pe$logMerge") && constants(method).contains(" | at=")) line = method;
        }
        assertNotNull("the overload that writes the line", line);
        final List<String> fields = new ArrayList<>();
        for (String constant : constants(line)) {
            if (constant.startsWith(" ") && constant.endsWith("=")) fields.add(constant);
        }
        assertEquals("every field an older build wrote, in its old order, with the fallback last", Arrays.asList(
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
        assertEquals("the new segment is written by its own method", 1, countCalls(line, "pe$topupSegment"));

        final MethodNode segment = only(node, "pe$topupSegment");
        assertTrue("the segment names itself: " + constants(segment), constants(segment).contains(" | topup="));
        assertTrue("several tables are joined, so the one-table case is still name:count",
            constants(segment).contains(", "));
        assertEquals("the names are read where the tables are asked", 0, countCalls(segment, "pe$tableName"));

        final MethodNode withoutTopUp = overload(node, "pe$logMerge", 8);
        final int delegate = callAt(withoutTopUp, "pe$logMerge");
        assertTrue("the overload that cannot report a top-up passes an empty one", passesNullLast(withoutTopUp, delegate));
    }

    /** Whether the argument pushed immediately before {@code call} is {@code null} - i.e. the call is handed no list. */
    private static boolean passesNullLast(MethodNode method, int call) {
        final AbstractInsnNode[] instructions = method.instructions.toArray();
        for (int i = call - 1; i >= 0; i--) {
            if (instructions[i].getOpcode() >= 0) return instructions[i].getOpcode() == Opcodes.ACONST_NULL;
        }
        return false;
    }

    /**
     * <b>A: a failed own search no longer ends the merge before the claimed tables are searched.</b> Between the one
     * {@code pe$fallbackBase} attempt and the claimed loop's {@code pe$memberOf} call there is no return at all any more -
     * the shape that reported {@code extra=[gt.recipe.furnace:skip]} and made "furnace material in a machine switched to
     * the blast furnace" unreachable - and the refusal that branch used to be now comes from the shared group test below
     * the top-up.
     */
    @Test
    public void aFailedOwnSearchNoLongerReturnsBeforeTheClaimedTables() throws Exception {
        final MethodNode merge = only(read(MIXIN_CLASS), "pe$merge");
        final int fallback = callAt(merge, "pe$fallbackBase");
        final int claimedLoop = callAt(merge, "pe$memberOf", 1);
        assertTrue("the fallback still precedes the claimed loop", fallback < claimedLoop);
        assertTrue("no exit between them, so every claimed table is searched", !exitsBetween(merge, fallback, claimedLoop));

        final int topUp = callAt(merge, "pe$topUp");
        final int refusal = lastConstantAt(merge, "too-few-members");
        assertTrue("the group refusal runs after the top-up: " + topUp + " then " + refusal, refusal > topUp);
    }

    /**
     * <b>Nothing throws the view away.</b> Both methods that replace {@code inputItems} have a {@code finally} covering the
     * window - an exception-table entry with no type, the only form the compiler emits for one - so the field is restored to
     * the reference that was there on entry on the hit, on the miss and on a throw.
     */
    @Test
    public void theViewIsRestoredInAFinally() throws Exception {
        final ClassNode node = read(MIXIN_CLASS);
        for (String name : new String[] {"pe$moreMembers", "pe$freshMatch"}) {
            final MethodNode method = only(node, name);
            boolean writes = false;
            for (AbstractInsnNode instruction : method.instructions.toArray()) {
                if (instruction instanceof FieldInsnNode && instruction.getOpcode() == Opcodes.PUTFIELD
                    && ((FieldInsnNode) instruction).name.equals("inputItems")) {
                    writes = true;
                }
            }
            assertTrue(name + " replaces the view", writes);
            assertTrue(name + " restores it in a finally", !method.tryCatchBlocks.isEmpty());
            boolean catchAll = false;
            for (TryCatchBlockNode block : method.tryCatchBlocks) {
                if (block.type == null) catchAll = true;
            }
            assertTrue(name + " has a catch-all, i.e. a finally", catchAll);
        }
    }
}
