package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.io.InputStream;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.FieldInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;
import org.spongepowered.asm.lib.tree.TypeInsnNode;

/**
 * Role 22's port must answer the two EU accessors itself. The inherited bodies cast the base tile to
 * {@code BaseMetaTileEntity} ({@code MetaTileEntity.java:406-418}) and this port's base tile is the proxy view
 * {@code MTEHatchProjectEBase#pe$portTileView} builds, so that cast is the {@code ClassCastException} TecTech's
 * {@code powerInput} (:1299) threw once a minute for every tick it walked {@code mEnergyHatches}.
 *
 * <p>The class <b>bytes</b> are read, never the class: this mod compiles against GregTech with {@code compileOnly}, so the
 * test JVM has no {@code MTEHatchEnergy} to load. The two questions asked here - "is the override in the class's own
 * method table" and "is the cast gone from it" - are answered by the method table and the instruction list anyway, which
 * is the same evidence {@link moze_intel.projecte.integration.ae2.ExactAEBytecodeTest} takes from AE2.</p>
 */
public class CosmicEnergyPortBytecodeTest {

    private static final String BASE_TILE = "gregtech/api/metatileentity/BaseMetaTileEntity";

    private static ClassNode port() throws Exception {
        final ClassNode node = new ClassNode();
        try (InputStream in = CosmicEnergyPortBytecodeTest.class.getClassLoader()
            .getResourceAsStream("moze_intel/projecte/integration/gt/MTEHatchCosmicEnergyPort.class")) {
            assertNotNull("MTEHatchCosmicEnergyPort.class is not on the test classpath", in);
            new ClassReader(in).accept(node, 0);
        }
        return node;
    }

    private static MethodNode declared(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return method;
        }
        fail(node.name + " does not declare " + name + desc + ": the inherited body would cast the proxy base tile");
        return null;
    }

    /** The last instruction that is code: a debug LocalVariableTable leaves labels behind the return. */
    private static AbstractInsnNode lastReal(MethodNode method) {
        AbstractInsnNode last = null;
        for (AbstractInsnNode instruction : method.instructions.toArray()) {
            if (instruction.getOpcode() >= 0) last = instruction;
        }
        assertNotNull("no executable instruction in " + method.name, last);
        return last;
    }

    private static void noBaseTileCast(MethodNode method) {
        for (AbstractInsnNode instruction : method.instructions.toArray()) {
            if (instruction instanceof TypeInsnNode && instruction.getOpcode() == Opcodes.CHECKCAST) {
                assertFalse(method.name + method.desc + " still casts the base tile",
                    ((TypeInsnNode) instruction).desc.contains(BASE_TILE));
            }
        }
    }

    /** Both accessors are overridden in the port itself, which is what keeps the superclass cast off the call path. */
    @Test
    public void euAccessorsAreDeclaredByThePort() throws Exception {
        final ClassNode node = port();
        declared(node, "getEUVar", "()J");
        declared(node, "setEUVar", "(J)V");
        noBaseTileCast(declared(node, "getEUVar", "()J"));
        noBaseTileCast(declared(node, "setEUVar", "(J)V"));
    }

    /** The read answers the fact - the port stores nothing - as a constant, with no field access behind it. */
    @Test
    public void readAnswersZeroWithoutTouchingTheBaseTile() throws Exception {
        final MethodNode method = declared(port(), "getEUVar", "()J");
        boolean zero = false;
        for (AbstractInsnNode instruction : method.instructions.toArray()) {
            assertFalse("getEUVar must not read the base tile's fields",
                instruction.getOpcode() == Opcodes.GETFIELD || instruction.getOpcode() == Opcodes.PUTFIELD);
            if (instruction.getOpcode() == Opcodes.LCONST_0) zero = true;
        }
        assertTrue("getEUVar must return the constant 0L", zero);
        assertEquals("getEUVar must end in LRETURN", Opcodes.LRETURN, lastReal(method).getOpcode());
    }

    /** The write is a no-op: nothing may be stored, and nothing may be forwarded to the host tile either. */
    @Test
    public void writeIsANoOp() throws Exception {
        final MethodNode method = declared(port(), "setEUVar", "(J)V");
        for (AbstractInsnNode instruction : method.instructions.toArray()) {
            assertFalse("setEUVar must not call anything",
                instruction instanceof MethodInsnNode || instruction.getOpcode() == Opcodes.GETFIELD
                    || instruction.getOpcode() == Opcodes.PUTFIELD);
        }
        assertEquals("setEUVar must be an empty method", Opcodes.RETURN, lastReal(method).getOpcode());
    }

    /** The voltage head the recipe checks read must stay exactly what it was: V[14] amperes 1, and not an enet input. */
    @Test
    public void voltageHeadIsUnchanged() throws Exception {
        final ClassNode node = port();
        boolean tierVoltage = false;
        for (AbstractInsnNode instruction : declared(node, "maxEUInput", "()J").instructions.toArray()) {
            if (instruction instanceof FieldInsnNode) {
                final FieldInsnNode field = (FieldInsnNode) instruction;
                if (field.owner.equals("gregtech/api/enums/GTValues") && field.name.equals("V")) tierVoltage = true;
            }
        }
        assertTrue("maxEUInput must still answer GTValues.V[14] for a registered role", tierVoltage);
        boolean zeroAmps = false;
        for (AbstractInsnNode instruction : declared(node, "maxAmperesIn", "()J").instructions.toArray()) {
            if (instruction.getOpcode() == Opcodes.LCONST_1) zeroAmps = true;
        }
        assertTrue("maxAmperesIn must still answer 1 for a registered role", zeroAmps);
        boolean notAnInput = false;
        for (AbstractInsnNode instruction : declared(node, "isEnetInput", "()Z").instructions.toArray()) {
            if (instruction.getOpcode() == Opcodes.ICONST_0) notAnInput = true;
        }
        assertTrue("isEnetInput must still answer false", notAnInput);
    }
}
