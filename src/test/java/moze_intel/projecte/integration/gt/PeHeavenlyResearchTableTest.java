package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import net.minecraft.nbt.NBTTagCompound;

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
 * Role 56's rules, in the two halves this wave is judged on.
 *
 * <p><b>The arithmetic half</b> calls {@link PeHeavenlyResearchTable} directly: the six-aspects-of-ten check, the B dice chain
 * of the warp and the one-rung-down ladder are plain Java and need no game. That is not a matter of taste - the class reaches
 * Thaumcraft by name only, so this JVM (which compiles against the mod with {@code compileOnly}) can load it and every rule in
 * it can be exercised.</p>
 *
 * <p><b>The wiring half</b> reads class <b>bytes</b>, never the classes: this mod compiles against GregTech, AE2 and Thaumcraft
 * with {@code compileOnly}, so the test JVM has no {@code MTEHatchInputBus}, no {@code ItemStack} and no {@code INode} to
 * load. What is asked from the bytes is what the acceptance criteria ask: that both AE2 forwarders name the new port, that
 * neither the port nor the table links {@code thaumcraft.common}, that the six primordial tags are spelled in exactly one
 * class, that permanent warp is never raised, and that one settlement asks for the output before it draws and spends - which
 * is what makes "essentia spent, no product" impossible.</p>
 */
public class PeHeavenlyResearchTableTest {

    private static final String TABLE = "moze_intel/projecte/integration/gt/PeHeavenlyResearchTable";
    private static final String LINK = "moze_intel/projecte/integration/gt/PeThaumcraftNodeLink";
    private static final String PORT = "moze_intel/projecte/integration/gt/MTEHatchHeavenlyResearchPort";
    private static final String BASE = "moze_intel/projecte/integration/gt/MTEHatchProjectEBase";
    private static final String PANGALACTIC = "moze_intel/projecte/integration/gt/MTEHatchPanGalactic";
    private static final String HATCHROLE = "moze_intel/projecte/integration/gt/HatchRole";
    private static final String DIAGNOSTICS = "moze_intel/projecte/integration/gt/PEDiagnostics";
    private static final String ITEM = "moze_intel/projecte/gameObjs/items/ItemPureNote";

    /** The six primordial tags, spelled here so the seam's array can be checked without loading a Thaumcraft class. */
    private static final String[] SIX = { "aer", "ignis", "aqua", "terra", "ordo", "perditio" };

    /** A coin the test controls: {@code nextBoolean} answers from the script instead of from a seed. */
    private static final class Coin extends Random {

        private final boolean[] script;
        private int read;

        Coin(boolean... script) {
            this.script = script;
        }

        @Override
        public boolean nextBoolean() {
            if (script.length == 0) return false;
            return script[read++ % script.length];
        }
    }

    // ---------------------------------------------------------------- the price

    /** One settlement bills all six primordial aspects, ten apiece, and one short one refuses the whole thing. */
    @Test
    public void sixAspectsOfTenRefuseAsOne() {
        assertEquals(10, PeHeavenlyResearchTable.PE_PRIMAL_COST);
        final Map<String, Integer> full = new LinkedHashMap<String, Integer>();
        for (String tag : SIX) full.put(tag, Integer.valueOf(10));
        assertNull(PeHeavenlyResearchTable.pe$shortfall(full, SIX, 10));
        full.put("ignis", Integer.valueOf(9));
        assertEquals("ignis", PeHeavenlyResearchTable.pe$shortfall(full, SIX, 10));
        full.put("ignis", Integer.valueOf(10));
        full.remove("ordo");
        assertEquals("ordo", PeHeavenlyResearchTable.pe$shortfall(full, SIX, 10));
        assertEquals(0, PeHeavenlyResearchTable.pe$amount(full, "ordo"));
        assertEquals(0, PeHeavenlyResearchTable.pe$amount(full, null));
        assertEquals(0, PeHeavenlyResearchTable.pe$amount(null, "aer"));
        assertEquals(10, PeHeavenlyResearchTable.pe$amount(full, "aqua"));
        assertNull(PeHeavenlyResearchTable.pe$shortfall(full, null, 10));
        assertEquals("essentia short aer 6 < 10", PeHeavenlyResearchTable.pe$shortfallText("aer", 6, 10));
    }

    /** The B scheme exactly: halve while the coin keeps coming up heads, never below one, and nothing at a warp of zero. */
    @Test
    public void warpDiceHalvesAndNeverFallsBelowOne() {
        assertEquals(0, PeHeavenlyResearchTable.pe$warp(0, new Coin(true)));
        assertEquals(0, PeHeavenlyResearchTable.pe$warp(-5, new Coin(true)));
        assertEquals(1, PeHeavenlyResearchTable.pe$warp(1, new Coin(true)));
        // 一路正面：64 → 32 → 16 → 8 → 4 → 2 → 1，循环在 add == 1 处停下。
        assertEquals(1, PeHeavenlyResearchTable.pe$warp(64, new Coin(true)));
        // 一路反面：一次也不减半。
        assertEquals(64, PeHeavenlyResearchTable.pe$warp(64, new Coin(false)));
        // 正、正、反：64 → 32 → 16，第三掷是反面所以停。
        assertEquals(16, PeHeavenlyResearchTable.pe$warp(64, new Coin(true, true, false)));
        for (int warp = 1; warp <= 64; warp++) {
            for (int seed = 0; seed < 8; seed++) {
                final int add = PeHeavenlyResearchTable.pe$warp(warp, new Random(seed));
                assertTrue("warp " + warp + " seed " + seed + " gave " + add, add >= 1 && add <= warp);
            }
        }
    }

    /** The ladder moves the whole existing warp one rung down, and its permanent element is zero by construction. */
    @Test
    public void theLadderMovesEveryTierOneRungDown() {
        assertArrayEquals(new int[] { 0, 5, 3 }, PeHeavenlyResearchTable.pe$ladder(5, 3, 2));
        assertArrayEquals(new int[] { 0, 0, 0 }, PeHeavenlyResearchTable.pe$ladder(0, 0, 0));
        assertArrayEquals(new int[] { 0, 7, 0 }, PeHeavenlyResearchTable.pe$ladder(7, 0, 9));
        // 旧的临时扭曲归零:下降一档的最后一级就是消失,没有叠加上去的说法。
        assertArrayEquals(new int[] { 0, 0, 0 }, PeHeavenlyResearchTable.pe$ladder(0, 0, 4));
        assertArrayEquals(new int[] { 0, 0, 0 }, PeHeavenlyResearchTable.pe$ladder(-3, -1, -2));
        for (int perm = 0; perm <= 40; perm += 4) {
            for (int sticky = 0; sticky <= 40; sticky += 4) {
                for (int temp = 0; temp <= 40; temp += 4) {
                    final int[] now = PeHeavenlyResearchTable.pe$ladder(perm, sticky, temp);
                    assertEquals("permanent warp grew", 0, now[0]);
                    assertEquals("sticky did not take the old permanent", perm, now[1]);
                    assertEquals("temporary did not take the old sticky", sticky, now[2]);
                }
            }
        }
    }

    /** The key a pure note carries is its own NBT string, and a note without one answers null. */
    @Test
    public void thePureKeyIsOneNbtString() {
        assertEquals("pePureKey", PeHeavenlyResearchTable.NBT_PURE_KEY);
        assertNull(PeHeavenlyResearchTable.pe$keyOf(null));
        assertNull(PeHeavenlyResearchTable.pe$keyOf(new NBTTagCompound()));
        final NBTTagCompound tag = new NBTTagCompound();
        tag.setString(PeHeavenlyResearchTable.NBT_PURE_KEY, "");
        assertNull(PeHeavenlyResearchTable.pe$keyOf(tag));
        tag.setString(PeHeavenlyResearchTable.NBT_PURE_KEY, "BASICTHAUMATURGY");
        assertEquals("BASICTHAUMATURGY", PeHeavenlyResearchTable.pe$keyOf(tag));
    }

    // ---------------------------------------------------------------- the wiring, read from the bytes

    /** The six primordial tags are spelled in the seam and nowhere else - the one definition this wave asks for. */
    @Test
    public void theSixPrimalTagsAreDefinedOnce() throws Exception {
        final List<String> seam = ldcStrings(bytes(LINK));
        final List<String> port = ldcStrings(bytes(PORT));
        final List<String> table = ldcStrings(bytes(TABLE));
        for (String tag : SIX) {
            assertTrue("PeThaumcraftNodeLink does not spell " + tag, seam.contains(tag));
            assertFalse("the port spells " + tag + " itself", port.contains(tag));
            assertFalse("the table spells " + tag + " itself", table.contains(tag));
        }
    }

    /** The page: the 3x3 note queue first, then the 3x9 ghost pattern area AE2 needs. */
    @Test
    public void nineNoteSlotsThenTwentySevenPatterns() throws Exception {
        final ClassNode port = bytes(PORT);
        assertEquals(3, fieldConstant(port, "PE_INPUT_COLUMNS"));
        assertEquals(3, fieldConstant(port, "PE_INPUT_ROWS"));
        assertEquals(9, fieldConstant(port, "PE_INPUT_SLOTS"));
        assertEquals(9, fieldConstant(port, "PE_PATTERN_COLUMNS"));
        assertEquals(3, fieldConstant(port, "PE_PATTERN_ROWS"));
        assertEquals(27, fieldConstant(port, "PE_PATTERN_SLOTS"));
        assertEquals(0, fieldConstant(port, "PE_INPUT_SLOT"));
        // 九格笔记在前、样板区在后：样板从 9 起，整份库存 9 + 27 = 36。
        assertEquals(9, fieldConstant(port, "PE_PATTERN_START"));
        assertEquals(36, fieldConstant(port, "PE_INVENTORY_SIZE"));
        assertEquals(fieldConstant(port, "PE_INPUT_SLOTS") + fieldConstant(port, "PE_PATTERN_SLOTS"),
            fieldConstant(port, "PE_INVENTORY_SIZE"));
    }

    /**
     * <b>One settlement names the slot it settles, and the passive clock walks the whole queue.</b> {@code pe$craft} takes
     * the note slot as its third argument and is entered by {@code pe$tick}, which reads the queue's head first - so the nine
     * slots are a real queue, one book each per round, instead of one slot the round keeps re-reading.
     */
    @Test
    public void oneSettlementNamesItsSlotAndTheClockWalksTheQueue() throws Exception {
        final ClassNode port = bytes(PORT);
        final MethodNode craft = method(port, "pe$craft");
        assertTrue("pe$craft does not take the note slot: " + craft.desc, craft.desc.endsWith("I)Z"));
        assertTrue("pe$craft does not read that slot", indexOfCall(craft, PORT, "pe$noteAt") >= 0);
        assertEquals("the settlement spends something other than the slot it named", 1,
            countCalls(craft, PORT, "pe$spend"));
        final MethodNode tick = method(port, "pe$tick");
        assertTrue("pe$tick never reads the head of the queue", indexOfCall(tick, PORT, "pe$firstNoteSlot") >= 0);
        assertTrue("pe$tick never enters the settlement", indexOfCall(tick, PORT, "pe$craft") >= 0);
    }

    /** Both AE2 forwarders of the block name the new port: the lesson is that a missing one is invisible, not broken. */
    @Test
    public void bothAe2ForwardersNameTheNewPort() throws Exception {
        final ClassNode base = bytes(BASE);
        assertTrue("provideCrafting does not forward to the new port",
            indexOfCall(method(base, "provideCrafting"), PORT, "provideCrafting") >= 0);
        assertTrue("pushPattern does not forward to the new port",
            indexOfCall(method(base, "pushPattern"), PORT, "pushPattern") >= 0);
    }

    /** The block carries the row: a pan-galactic block without role 56 could never switch the port on. */
    @Test
    public void thePanGalacticBlockCarriesTheRow() throws Exception {
        boolean found = false;
        for (FieldInsnNode field : fields(bytes(PANGALACTIC))) {
            if (HATCHROLE.equals(field.owner) && "RESEARCH_TABLE_CELESTIAL".equals(field.name)) found = true;
        }
        assertTrue("MTEHatchPanGalactic never reads HatchRole.RESEARCH_TABLE_CELESTIAL", found);
    }

    /** Neither the port nor the table links a {@code thaumcraft.common} class; the seam stays inside {@code api}. */
    @Test
    public void nothingLinksThaumcraftCommon() throws Exception {
        for (String name : new String[] { PORT, TABLE, LINK }) {
            for (String ref : classRefs(bytes(name))) {
                if (!ref.startsWith("thaumcraft/")) continue;
                assertTrue(name + " links " + ref, ref.startsWith("thaumcraft/api/"));
            }
        }
    }

    /** The port names no Thaumcraft type at all, not even as a string: both seams answer for it. */
    @Test
    public void thePortSpeaksOnlyThroughTheSeams() throws Exception {
        final ClassNode port = bytes(PORT);
        assertTrue(classRefs(port).contains(LINK));
        assertTrue(classRefs(port).contains(TABLE));
        for (String string : ldcStrings(port)) {
            assertFalse("the port names " + string, string.startsWith("thaumcraft."));
            assertFalse("the port names " + string, string.startsWith("thaumcraft/"));
        }
    }

    /**
     * <b>One settlement asks for the output before it draws and before it spends.</b> In {@code pe$craft} the first
     * {@code storePartial} precedes the draw, and the draw precedes the note's consumption - which is exactly what makes
     * "essentia spent, no product" and "product landed, note kept" impossible, and why nothing after that point may refuse.
     */
    @Test
    public void oneSettlementCommitsBeforeItDrawsAndSpends() throws Exception {
        final MethodNode craft = method(bytes(PORT), "pe$craft");
        final int store = indexOfCall(craft, BASE, "storePartial");
        final int draw = indexOfCall(craft, PORT, "pe$draw");
        final int spend = indexOfCall(craft, PORT, "pe$spend");
        assertTrue("pe$craft never asks for the output", store >= 0);
        assertTrue("pe$craft never draws the essentia", draw >= 0);
        assertTrue("pe$craft never spends the note", spend >= 0);
        assertTrue("the draw runs before the output is committed: " + store + " > " + draw, store < draw);
        assertTrue("the note is spent before the essentia is drawn: " + draw + " > " + spend, draw < spend);
        assertEquals("the draw appears more than once", 1, countCalls(craft, PORT, "pe$draw"));
        assertEquals("the spend appears more than once", 1, countCalls(craft, PORT, "pe$spend"));
        // 全量判够的那一步在提交之前:pe$shortfall 的调用必须排在第一个 storePartial 前面。
        final int shortfall = indexOfCall(craft, TABLE, "pe$shortfall");
        assertTrue("the six aspects are not checked before the output is committed", shortfall >= 0 && shortfall < store);
    }

    /** The draw walks the seam once per aspect and diagnoses a shortfall instead of un-settling the craft. */
    @Test
    public void theDrawWalksTheSeamAndOnlyDiagnoses() throws Exception {
        final MethodNode draw = method(bytes(PORT), "pe$draw");
        assertTrue(indexOfCall(draw, LINK, "pe$takeAt") >= 0);
        assertTrue(indexOfCall(draw, DIAGNOSTICS, "note") >= 0);
    }

    /** Permanent warp is never raised: no {@code addWarpPerm} anywhere, one {@code setWarpPerm} writing the ladder's zero. */
    @Test
    public void permanentWarpIsNeverRaised() throws Exception {
        final ClassNode table = bytes(TABLE);
        final List<String> strings = ldcStrings(table);
        assertFalse("the table names addWarpPerm", strings.contains("addWarpPerm"));
        assertTrue("the table never writes a warp tier", strings.contains("setWarpPerm"));
        assertTrue(strings.contains("setWarpSticky"));
        assertTrue(strings.contains("setWarpTemp"));
        // 唯一抬高扭曲的那一次是 addStickyWarpToPlayer（粘性），而 addWarpToPlayer 只在零增量同步里出现。
        assertTrue(strings.contains("addStickyWarpToPlayer"));
        assertTrue(strings.contains("addWarpToPlayer"));
        final MethodNode sync = method(table, "pe$sync");
        assertTrue("the sync call does not push a zero", pushesConstant(sync, 0));
        assertTrue("the sync call does not go through reflection", indexOfCall(sync, "java/lang/Class", "getMethod") >= 0);
    }

    /** The note is spent only where the whole thing landed, and the click that gets there is the server's. */
    @Test
    public void thePureNoteIsServerSideAndSpendsExactlyOne() throws Exception {
        final MethodNode use = method(bytes(TABLE), "pe$use");
        boolean spent = false;
        for (AbstractInsnNode instruction : use.instructions.toArray()) {
            if (!(instruction instanceof FieldInsnNode)) continue;
            final FieldInsnNode field = (FieldInsnNode) instruction;
            if ("stackSize".equals(field.name) && field.getOpcode() == Opcodes.PUTFIELD) spent = true;
        }
        assertTrue("pe$use never decrements the note's stack size", spent);
        final MethodNode click = method(bytes(ITEM), "onItemRightClick");
        boolean guarded = false;
        for (AbstractInsnNode instruction : click.instructions.toArray()) {
            if (instruction instanceof FieldInsnNode && "isRemote".equals(((FieldInsnNode) instruction).name)) {
                guarded = true;
            }
        }
        assertTrue("ItemPureNote does not test world.isRemote", guarded);
        assertTrue("ItemPureNote does not call the use seam", indexOfCall(click, TABLE, "pe$use") >= 0);
    }

    /** The pure note reuses a texture this mod already ships - a new png is the one thing it must not need. */
    @Test
    public void thePureNoteReusesAnExistingTexture() throws Exception {
        assertTrue("the note does not reuse the tome texture", ldcStrings(bytes(ITEM)).contains("tome"));
    }

    /** The ray is sixteen blocks of half a block each, and both numbers live in the seam. */
    @Test
    public void theRayIsSixteenBlocksOfHalfABlock() throws Exception {
        final ClassNode link = bytes(LINK);
        assertEquals(16, fieldConstant(link, "PE_RAY_LENGTH"));
        assertEquals(0.5D, doubleConstant(link, "PE_STEP"), 0.0D);
        final List<String> strings = ldcStrings(link);
        assertTrue(strings.contains("peNodeX"));
        assertTrue(strings.contains("peNodeY"));
        assertTrue(strings.contains("peNodeZ"));
        assertTrue(strings.contains("peNodeBound"));
        // 绑定只认第一个命中:pe$walk 里那一处 instanceof INode 之后直接 return。
        assertTrue(classRefs(link).contains("thaumcraft/api/nodes/INode"));
    }

    // ---------------------------------------------------------------- helpers

    private static ClassNode bytes(String internalName) throws Exception {
        final ClassNode node = new ClassNode();
        try (InputStream in = PeHeavenlyResearchTableTest.class.getClassLoader()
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

    private static int countCalls(MethodNode method, String owner, String name) {
        int count = 0;
        for (AbstractInsnNode instruction : method.instructions.toArray()) {
            if (!(instruction instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) instruction;
            if (call.owner.equals(owner) && call.name.equals(name)) count++;
        }
        return count;
    }

    /** A {@code static final int} constant, read out of the field table instead of off the class. */
    private static int fieldConstant(ClassNode node, String name) {
        for (FieldNode field : node.fields) {
            if (field.name.equals(name) && field.value instanceof Integer) return ((Integer) field.value).intValue();
        }
        fail(node.name + " does not declare a constant int " + name);
        return -1;
    }

    /** A {@code static final double} constant, read the same way. */
    private static double doubleConstant(ClassNode node, String name) {
        for (FieldNode field : node.fields) {
            if (field.name.equals(name) && field.value instanceof Double) return ((Double) field.value).doubleValue();
        }
        fail(node.name + " does not declare a constant double " + name);
        return -1.0D;
    }

    /**
     * Whether a method body pushes that integer at all - {@code iconst_0..5}, {@code bipush}/{@code sipush} or an {@code ldc}
     * of it. The small ones are single-byte opcodes and not {@code IntInsnNode}s, which is exactly the zero this test asks
     * about ({@code Integer.valueOf(0)} is {@code iconst_0} followed by the boxing call).
     */
    private static boolean pushesConstant(MethodNode method, int value) {
        for (AbstractInsnNode instruction : method.instructions.toArray()) {
            if (value >= 0 && value <= 5 && instruction.getOpcode() == Opcodes.ICONST_0 + value) return true;
            if (instruction instanceof IntInsnNode && ((IntInsnNode) instruction).operand == value) return true;
            if (instruction instanceof LdcInsnNode && ((LdcInsnNode) instruction).cst instanceof Integer
                && ((Integer) ((LdcInsnNode) instruction).cst).intValue() == value) {
                return true;
            }
        }
        return false;
    }
}
