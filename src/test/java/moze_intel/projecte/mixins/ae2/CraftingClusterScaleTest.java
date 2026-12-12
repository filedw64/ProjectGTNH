package moze_intel.projecte.mixins.ae2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.math.BigInteger;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.ClassWriter;
import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.FieldInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;

/** Execute the production arithmetic bytecode without loading AE/GT's compileOnly classes.
 * Only the owning class name/access flags are changed; the actual branch and multiply instructions are preserved. */
public class CraftingClusterScaleTest {
    private static final String SOURCE = "moze_intel/projecte/mixins/ae2/CraftingClusterMixin";
    private static final String HARNESS = "moze_intel/projecte/mixins/ae2/ScaleArithmeticHarness";

    private Object harness() throws Exception {
        final ClassNode source = new ClassNode();
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(SOURCE + ".class")) {
            assertNotNull(input);
            new ClassReader(input).accept(source, 0);
        }
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, HARNESS, null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_PUBLIC, "pe$f", "J", null, null).visitEnd();
        final org.spongepowered.asm.lib.MethodVisitor constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitCode();
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(1, 1);
        constructor.visitEnd();
        int copied = 0;
        for (MethodNode method : source.methods) {
            if (!method.name.equals("pe$scale") && !method.name.equals("pe$times")) continue;
            copied++;
            method.access = Opcodes.ACC_PUBLIC;
            for (AbstractInsnNode instruction : method.instructions.toArray()) {
                if (instruction instanceof FieldInsnNode && ((FieldInsnNode) instruction).owner.equals(SOURCE))
                    ((FieldInsnNode) instruction).owner = HARNESS;
                if (instruction instanceof MethodInsnNode && ((MethodInsnNode) instruction).owner.equals(SOURCE))
                    ((MethodInsnNode) instruction).owner = HARNESS;
            }
            method.accept(writer);
        }
        assertEquals(2, copied);
        writer.visitEnd();
        final byte[] bytes = writer.toByteArray();
        return new ClassLoader(getClass().getClassLoader()) {
            Class<?> define() { return defineClass(HARNESS.replace('/', '.'), bytes, 0, bytes.length); }
        }.define().getDeclaredConstructor().newInstance();
    }

    @Test
    public void bothEntryPointsMatchExactArithmeticAcrossBoundaries() throws Exception {
        final Object target = harness();
        final Method times = target.getClass().getMethod("pe$times", long.class, long.class);
        final Method scale = target.getClass().getMethod("pe$scale", long.class);
        final long[] values = { Long.MIN_VALUE, -1L, 0L, 1L, 2L, 46341L,
            Integer.MAX_VALUE - 1L, Integer.MAX_VALUE, Integer.MAX_VALUE + 1L, Long.MAX_VALUE };
        for (long size : values) {
            for (long multiplier : values) {
                final long expected = size <= 0 || multiplier <= 0 ? 0L
                    : BigInteger.valueOf(size).multiply(BigInteger.valueOf(multiplier))
                        .min(BigInteger.valueOf(Integer.MAX_VALUE)).longValueExact();
                target.getClass().getField("pe$f").setLong(target, multiplier);
                final String label = "size=" + size + " multiplier=" + multiplier;
                assertEquals(label, expected, ((Long) times.invoke(target, size, multiplier)).longValue());
                assertEquals(label, expected, ((Long) scale.invoke(target, size)).longValue());
            }
        }
    }
}
