package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.FieldInsnNode;
import org.spongepowered.asm.lib.tree.LdcInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;

/**
 * The stocking window of a machine can stand on <b>another block of the same structure</b> than the one a caller resolved,
 * and the divergence lane must then still find it - without ever accepting a window that belongs to a different batch.
 *
 * <p>Roles 1 and 3 are rivals ({@code MTEHatchProjectEBase:948-949}, refused together at {@code :1114-1121}), so a block
 * that serves patterns
 * can never serve stocking, while the role 3 port exists only for a <em>registered</em> role 3 ({@code :2229}). A caller
 * that reads {@code pe$stockingInputPortIfAny()} off the block it happens to hold therefore reports
 * {@code blocked=no-stocking} on a machine that does hold a port, which is the defect these bytes pin down: the lookup
 * moves to {@code PeBigParallel.pe$stockingPortFor}, and the exposure test that decides whether the window found is this
 * check's input stays where it was.</p>
 *
 * <p>The class <b>bytes</b> are read, never the class: this mod compiles against GregTech with {@code compileOnly}, so the
 * test JVM has no {@code MTEMultiBlockBase} to load. What is asked here - which method a call site names, what that method
 * walks, and that the refusal chain still names both stockings - is a property of the instruction list anyway, the same
 * evidence {@code PeGtDivergenceDiagnosticsTest} takes from the same mixin.</p>
 */
public class BigStockingPortLookupTest {

    private static final String PE_BIG_PARALLEL = "moze_intel/projecte/integration/gt/PeBigParallel";
    private static final String HATCH = "moze_intel/projecte/integration/gt/MTEHatchProjectEBase";
    private static final String STOCKING = "moze_intel/projecte/integration/gt/MTEHatchStockingInputPort";
    private static final String ROLE = "moze_intel/projecte/integration/gt/HatchRole";
    private static final String MIXIN = "moze_intel/projecte/mixins/ae2/PeGtDivergenceMixin";

    private static final String LOOKUP = "pe$stockingPortFor";
    /** The one signature the mixin compiles against: the machine, the block that was asked, and this check's own view. */
    private static final String LOOKUP_DESC = "(Lgregtech/api/interfaces/tileentity/IVoidable;"
        + "Lmoze_intel/projecte/integration/gt/MTEHatchProjectEBase;[Lnet/minecraft/item/ItemStack;"
        + "[Lnet/minecraftforge/fluids/FluidStack;)Lmoze_intel/projecte/integration/gt/MTEHatchStockingInputPort;";

    private static ClassNode bytes(String internalName) throws Exception {
        final ClassNode node = new ClassNode();
        try (InputStream in = BigStockingPortLookupTest.class.getClassLoader()
            .getResourceAsStream(internalName + ".class")) {
            assertNotNull(internalName + ".class is not on the test classpath", in);
            new ClassReader(in).accept(node, 0);
        }
        return node;
    }

    private static List<AbstractInsnNode> code(MethodNode method) {
        return Arrays.asList(method.instructions.toArray());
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

    private static int countCalls(List<AbstractInsnNode> body, String owner, String name) {
        int n = 0;
        for (AbstractInsnNode instruction : body) {
            if (!(instruction instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) instruction;
            if (owner.equals(call.owner) && name.equals(call.name)) n++;
        }
        return n;
    }

    private static int countFieldReads(List<AbstractInsnNode> body, String owner, String name) {
        int n = 0;
        for (AbstractInsnNode instruction : body) {
            if (!(instruction instanceof FieldInsnNode)) continue;
            final FieldInsnNode field = (FieldInsnNode) instruction;
            if (owner.equals(field.owner) && name.equals(field.name)) n++;
        }
        return n;
    }

    /** The String constants this method loads, in instruction order. */
    private static List<String> constants(MethodNode method) {
        final List<String> out = new ArrayList<>();
        for (AbstractInsnNode instruction : code(method)) {
            if (instruction instanceof LdcInsnNode && ((LdcInsnNode) instruction).cst instanceof String) {
                out.add((String) ((LdcInsnNode) instruction).cst);
            }
        }
        return out;
    }

    /**
     * <b>The lookup is one public static method with one signature.</b> The caller is a mixin in another package, so the
     * method cannot be private and cannot be given a second overload the mixin would silently bind to after a refactor;
     * the descriptor is asserted whole for exactly that reason.
     */
    @Test
    public void theLookupIsOnePublicStaticMethod() throws Exception {
        final ClassNode node = bytes(PE_BIG_PARALLEL);
        int declared = 0;
        for (MethodNode method : node.methods) {
            if (!method.name.equals(LOOKUP)) continue;
            declared++;
            assertEquals("the signature the mixin binds to", LOOKUP_DESC, method.desc);
            assertEquals("public", Opcodes.ACC_PUBLIC, method.access & Opcodes.ACC_PUBLIC);
            assertEquals("static", Opcodes.ACC_STATIC, method.access & Opcodes.ACC_STATIC);
        }
        assertEquals(LOOKUP + " is declared once", 1, declared);
    }

    /**
     * <b>The lookup walks the whole structure, and a lookup does not create a port.</b> It reads the asked block's own
     * window, then every live sibling's - asked through {@code pe$siblings}, i.e. the registry entry that is both
     * {@code isValid} and still {@code attached} to this machine - keeping only blocks whose role 3 is switched on. It
     * calls {@code pe$stockingInputPortIfAny} and never the lazy creator {@code pe$stockingInputPort}, so a getter that
     * was asked where the window is cannot build one.
     */
    @Test
    public void theLookupWalksTheWholeMachine() throws Exception {
        final List<AbstractInsnNode> body = code(only(bytes(PE_BIG_PARALLEL), LOOKUP));

        assertEquals("the asked block answers first, then each candidate sibling", 2,
            countCalls(body, HATCH, "pe$stockingInputPortIfAny"));
        assertEquals("the registry copy is the sibling source", 1, countCalls(body, PE_BIG_PARALLEL, "pe$siblings"));
        assertEquals("only a switched-on role 3 is a candidate", 1, countCalls(body, HATCH, "pe$roleEnabled"));
        assertEquals("role 3 is the candidate filter", 1, countFieldReads(body, ROLE, "DUAL_INPUT_ME"));
        assertEquals("the asked block's exposure and the candidate's are both tested", 2,
            countCalls(body, STOCKING, "pe$ownsExposure"));
        assertEquals("a lookup never creates the port it reports", 0,
            countCalls(body, HATCH, "pe$stockingInputPort"));
    }

    /**
     * <b>The divergence lane asks the machine, and keeps the ownership test.</b> {@code pe$scheduleBig} resolves the window
     * through {@link #LOOKUP} once and no longer through the block's own field; the chain that names the refusal still
     * loads {@code blocked=no-stocking} before {@code blocked=not-owning-exposure}, and it still calls
     * {@code pe$ownsExposure} - so a window found on a sibling that did not feed this check is refused as before, and
     * {@code no-stocking} now means "no stocking port anywhere in this machine".
     */
    @Test
    public void theDivergenceLaneAsksTheMachineAndStillTestsTheExposure() throws Exception {
        final MethodNode big = only(bytes(MIXIN), "pe$scheduleBig");
        final List<AbstractInsnNode> body = code(big);

        assertEquals("the window is resolved once, through the machine-wide lookup", 1,
            countCalls(body, PE_BIG_PARALLEL, LOOKUP));
        assertEquals("the block's own field is no longer the answer", 0,
            countCalls(body, HATCH, "pe$stockingInputPortIfAny"));
        assertEquals("the ownership test survives", 1, countCalls(body, STOCKING, "pe$ownsExposure"));

        final List<String> loaded = constants(big);
        final int noStocking = loaded.indexOf("blocked=no-stocking");
        final int notOwning = loaded.indexOf("blocked=not-owning-exposure");
        assertTrue("both refusals are still named: " + loaded, noStocking >= 0 && notOwning >= 0);
        assertTrue("no-stocking still precedes the ownership refusal, as the chain tests them",
            noStocking < notOwning);
    }
}
