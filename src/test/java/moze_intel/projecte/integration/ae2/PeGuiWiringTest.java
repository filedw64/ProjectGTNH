package moze_intel.projecte.integration.ae2;

import static org.junit.Assert.*;

import java.io.InputStream;
import java.util.List;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.AnnotationNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.FieldNode;
import org.spongepowered.asm.lib.tree.IntInsnNode;
import org.spongepowered.asm.lib.tree.LdcInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;
import org.spongepowered.asm.lib.tree.TypeInsnNode;

/**
 * Reads the compiled classes instead of calling them: it checks the two halves of the push face picker are wired to
 * each other - the container's sync channels and action sentinel on one side, the GUI's click path on the other -
 * without a client to click in.
 */
public class PeGuiWiringTest {

    private static final String CONTAINER = "moze_intel/projecte/integration/ae2/InterfaceContainer";
    private static final String GUI = "moze_intel/projecte/integration/ae2/InterfaceGui";
    private static final String PANEL = "moze_intel/projecte/integration/ae2/PeFacePanel";
    private static final String PACKET = "appeng/core/sync/packets/PacketInventoryAction";
    private static final String GUI_SYNC = "Lappeng/container/guisync/GuiSync;";

    /** Reads a class file off the test classpath; nothing is loaded, so a class with missing mods still reads fine. */
    private static ClassNode read(String internalName) throws Exception {
        try (InputStream in = PeGuiWiringTest.class.getClassLoader()
                .getResourceAsStream(internalName + ".class")) {
            assertNotNull("bytecode of " + internalName + " is not on the test classpath", in);
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, 0);
            return node;
        }
    }

    @Test
    public void containerSyncsThePickedFaceOnChannelTwoAndTheMountFaceOnEleven() throws Exception {
        ClassNode container = read(CONTAINER);
        assertSyncedInt(container, 2);
        assertSyncedInt(container, 11);
    }

    @Test
    public void containerKeepsTheFaceSentinelOffBothSwitchSentinelsAndTheSlotRange() throws Exception {
        FieldNode target = null;
        for (FieldNode field : read(CONTAINER).fields) {
            if ("FACE_TARGET".equals(field.name)) target = field;
        }
        assertNotNull(CONTAINER + " declares no FACE_TARGET field", target);
        assertEquals("FACE_TARGET must be an int", "I", target.desc);
        int flags = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL;
        assertEquals("FACE_TARGET must be public static final", flags, target.access & flags);
        assertNotNull("FACE_TARGET must be a compile time constant", target.value);
        // SWITCH_FLUID is -2 and SWITCH_ITEM -3; anything but a negative number could collide with a real slot click.
        assertEquals("FACE_TARGET must stay negative and clear of -2 and -3", -4, ((Integer) target.value).intValue());
    }

    @Test
    public void guiSendsThePickedFaceOnTheContainerSentinel() throws Exception {
        // A public static final int is a compile time constant, so javac inlines it: the GUI carries BIPUSH -4 where a
        // source reader would expect GETSTATIC InterfaceContainer.FACE_TARGET (the SWITCH_FLUID path beside it has
        // always been bipush -2 for the same reason). The value is read back from the container, not copied here.
        int sentinel = faceTarget();
        ClassNode gui = read(GUI);
        for (MethodNode method : gui.methods) {
            boolean packet = false;
            boolean constructor = false;
            for (AbstractInsnNode instruction : method.instructions.toArray()) {
                if (instruction instanceof TypeInsnNode) {
                    TypeInsnNode type = (TypeInsnNode) instruction;
                    if (type.getOpcode() == Opcodes.NEW && PACKET.equals(type.desc)) packet = true;
                }
                if (instruction instanceof MethodInsnNode) {
                    MethodInsnNode call = (MethodInsnNode) instruction;
                    if (call.getOpcode() == Opcodes.INVOKESPECIAL && PACKET.equals(call.owner)
                            && "<init>".equals(call.name)
                            && "(Lappeng/helpers/InventoryAction;IJ)V".equals(call.desc)) {
                        constructor = true;
                    }
                }
            }
            if (packet && constructor && pushes(method, sentinel)) return;
        }
        fail("InterfaceGui has no method that both builds " + PACKET + " in its (action, slot, id) form and passes "
                + "InterfaceContainer.FACE_TARGET (" + sentinel + ") as the slot: the picked face would never reach "
                + "the server");
    }

    @Test
    public void guiTakesThePanelGeometryAndLabelsFromTheTestedClass() throws Exception {
        ClassNode gui = read(GUI);
        for (String member : new String[] {"faceAt", "cellX", "cellY", "langKey"}) {
            assertStaticCall(gui, PANEL, member);
        }
    }

    /** The FACE_TARGET value as compiled into the container, so the GUI side is compared against one source of truth. */
    private static int faceTarget() throws Exception {
        for (FieldNode field : read(CONTAINER).fields) {
            if ("FACE_TARGET".equals(field.name)) {
                assertNotNull("FACE_TARGET must carry a constant value", field.value);
                return ((Integer) field.value).intValue();
            }
        }
        fail(CONTAINER + " declares no FACE_TARGET field");
        return 0;
    }

    /** True when the method loads {@code value} as a constant: an inlined compile time constant is a BIPUSH, not a GETSTATIC. */
    private static boolean pushes(MethodNode method, int value) {
        for (AbstractInsnNode instruction : method.instructions.toArray()) {
            if (instruction instanceof IntInsnNode) {
                IntInsnNode push = (IntInsnNode) instruction;
                if ((push.getOpcode() == Opcodes.BIPUSH || push.getOpcode() == Opcodes.SIPUSH)
                        && push.operand == value) {
                    return true;
                }
            }
            if (instruction instanceof LdcInsnNode) {
                LdcInsnNode load = (LdcInsnNode) instruction;
                if (load.cst instanceof Integer && ((Integer) load.cst).intValue() == value) return true;
            }
        }
        return false;
    }

    /** A public int field carrying {@code @GuiSync(channel)}; both annotation lists are read, whatever ASM filed it in. */
    private static void assertSyncedInt(ClassNode node, int channel) {
        for (FieldNode field : node.fields) {
            if ((field.access & Opcodes.ACC_PUBLIC) == 0 || !"I".equals(field.desc)) continue;
            Integer value = guiSyncValue(field.visibleAnnotations);
            if (value == null) value = guiSyncValue(field.invisibleAnnotations);
            if (value != null && value.intValue() == channel) return;
        }
        fail(node.name + " declares no public int field with @GuiSync(" + channel + "); it has " + fieldsOf(node));
    }

    private static Integer guiSyncValue(List<AnnotationNode> annotations) {
        if (annotations == null) return null;
        for (AnnotationNode annotation : annotations) {
            if (!GUI_SYNC.equals(annotation.desc)) continue;
            if (annotation.values == null) return Integer.valueOf(0);
            for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
                if ("value".equals(annotation.values.get(i))) return (Integer) annotation.values.get(i + 1);
            }
        }
        return null;
    }

    private static void assertStaticCall(ClassNode node, String owner, String name) {
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode instruction : method.instructions.toArray()) {
                if (!(instruction instanceof MethodInsnNode)) continue;
                MethodInsnNode call = (MethodInsnNode) instruction;
                if (call.getOpcode() == Opcodes.INVOKESTATIC && owner.equals(call.owner) && name.equals(call.name)) {
                    return;
                }
            }
        }
        fail(node.name + " never calls " + owner + "." + name + ": that geometry would be hard coded in the GUI");
    }

    private static String fieldsOf(ClassNode node) {
        StringBuilder names = new StringBuilder();
        for (FieldNode field : node.fields) {
            if (names.length() > 0) names.append(", ");
            names.append(field.name).append(':').append(field.desc);
        }
        return names.toString();
    }
}
