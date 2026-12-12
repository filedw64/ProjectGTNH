package moze_intel.projecte.mixins.ae2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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
import org.spongepowered.asm.lib.tree.AnnotationNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.FieldInsnNode;
import org.spongepowered.asm.lib.tree.LdcInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;

/**
 * The two diagnostic lines this file's class adds, and the four properties that make them worth reading: they hang off
 * the calls a panel build actually executes, they say the agreed wording, they cannot alter the build, and each one is
 * throttled on a clock of its own.
 *
 * <p>The <b>bytes</b> of {@code PeGtGuiOpenDiagMixin} are read, never the class: this mod compiles against GregTech with
 * {@code compileOnly}, so the test JVM has no {@code MTEMultiBlockBase} to load. That is not a weaker check here - the
 * injection target is a string in the class file, and a mistyped descriptor is invisible until a launch would have
 * crashed on it, which is exactly what these assertions read instead.</p>
 */
public class PeGtGuiOpenDiagTest {

    /** The class under test: it declares {@code package moze_intel.projecte.mixins.ae2}; the file sits in {@code mixins/gt}. */
    private static final String MIXIN = "moze_intel/projecte/mixins/ae2/PeGtGuiOpenDiagMixin";
    private static final String MIXIN_DESC = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String INJECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String MACHINE_BASE = "Lgregtech/api/metatileentity/implementations/MTEMultiBlockBase;";
    private static final String CALLBACK =
            "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V";
    private static final String CALLBACK_RETURNABLE_OWNER =
            "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";
    private static final String CALLBACK_RETURNABLE_DESC =
            "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V";
    private static final String DEBUG_CONFIG = "moze_intel/projecte/integration/gt/GTHatchConfig";
    private static final String LOGGER = "moze_intel/projecte/utils/PELogger";
    /** The two probe points, exactly as {@code javap -p} on gregtech-5.09.51.482.jar prints them. */
    private static final String BUILD_UI = "buildUI(Lcom/cleanroommc/modularui/factory/PosGuiData;"
            + "Lcom/cleanroommc/modularui/value/sync/PanelSyncManager;Lcom/cleanroommc/modularui/screen/UISettings;)"
            + "Lcom/cleanroommc/modularui/screen/ModularPanel;";
    private static final String GET_GUI =
            "getGui()Lgregtech/api/metatileentity/implementations/gui/MTEMultiBlockBaseGui;";
    private static final String OPEN_LINE = "[PEOut] gui open: machine=";
    private static final String CONTAINER_LINE = "[PEOut] gui container: ";

    private static ClassNode mixin() throws Exception {
        final ClassNode node = new ClassNode();
        try (InputStream in = PeGtGuiOpenDiagTest.class.getClassLoader().getResourceAsStream(MIXIN + ".class")) {
            assertNotNull("PeGtGuiOpenDiagMixin.class is not on the test classpath", in);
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

    private static List<String> types(AnnotationNode node, String key) {
        final List<String> answer = new ArrayList<>();
        final Object raw = value(node, key);
        if (!(raw instanceof List)) return answer;
        for (Object item : (List<?>) raw) answer.add(String.valueOf(item));
        return answer;
    }

    private static List<AbstractInsnNode> body(ClassNode node, String name) {
        final List<AbstractInsnNode> code = new ArrayList<>();
        for (AbstractInsnNode instruction : only(node, name).instructions.toArray()) code.add(instruction);
        return code;
    }

    private static List<String> strings(List<AbstractInsnNode> code) {
        final List<String> out = new ArrayList<>();
        for (AbstractInsnNode instruction : code) {
            if (instruction instanceof LdcInsnNode && ((LdcInsnNode) instruction).cst instanceof String) {
                out.add((String) ((LdcInsnNode) instruction).cst);
            }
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

    /** The one call to {@code owner.name}: the assertion that it exists once is part of the caller's claim. */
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
        fail(owner + "." + name + " is never called");
        return -1;
    }

    /** {@code [name, index]} of the one static field this body writes, owned by the mixin itself. */
    private static FieldInsnNode staticWrite(List<AbstractInsnNode> code, String name) {
        final List<FieldInsnNode> writes = new ArrayList<>();
        for (AbstractInsnNode instruction : code) {
            if (!(instruction instanceof FieldInsnNode)) continue;
            final FieldInsnNode field = (FieldInsnNode) instruction;
            if (field.getOpcode() != Opcodes.PUTSTATIC) continue;
            if (!MIXIN.equals(field.owner)) fail(field.name + " is written on " + field.owner + ", not on the mixin");
            writes.add(field);
        }
        assertEquals(name + " writes exactly one static field", 1, writes.size());
        return writes.get(0);
    }

    private static boolean hasLongConstant(List<AbstractInsnNode> code, long value) {
        for (AbstractInsnNode instruction : code) {
            if (instruction instanceof LdcInsnNode && Long.valueOf(value).equals(((LdcInsnNode) instruction).cst)) {
                return true;
            }
        }
        return false;
    }

    private static int indexOfWrite(List<AbstractInsnNode> code, String field, String owner) {
        for (int i = 0; i < code.size(); i++) {
            if (!(code.get(i) instanceof FieldInsnNode)) continue;
            final FieldInsnNode write = (FieldInsnNode) code.get(i);
            if (write.getOpcode() == Opcodes.PUTSTATIC && owner.equals(write.owner) && field.equals(write.name)) {
                return i;
            }
        }
        fail(owner + "." + field + " is never written");
        return -1;
    }

    /** A registered name with nothing behind it is a startup crash; a @Mixin without {@code remap = false} on a GT class is a mapping miss. */
    @Test
    public void theMixinIsRegisteredAndTargetsTheMachineBase() throws Exception {
        assertTrue("a name in getMixins() is the only way the config reaches this class",
                new AEMixinPlugin().getMixins().contains("PeGtGuiOpenDiagMixin"));
        final ClassNode node = mixin();
        AnnotationNode annotation = null;
        final List<AnnotationNode> all = new ArrayList<>();
        if (node.invisibleAnnotations != null) all.addAll(node.invisibleAnnotations);
        if (node.visibleAnnotations != null) all.addAll(node.visibleAnnotations);
        for (AnnotationNode candidate : all) {
            if (MIXIN_DESC.equals(candidate.desc)) annotation = candidate;
        }
        assertNotNull("the mixin must carry @Mixin", annotation);
        assertEquals("MTEMultiBlockBase is where this generation's panel is built",
                Arrays.asList(MACHINE_BASE), types(annotation, "value"));
        assertEquals("a GregTech class has no SRG name to remap to", Boolean.FALSE, value(annotation, "remap"));
    }

    /**
     * Both handlers sit on the one call that builds a panel: the entry point the right-click executes, and the
     * {@code getGui} call its body makes. {@code require = 1} keeps a renamed host a crash instead of a silent no-op.
     */
    @Test
    public void bothLinesHangOffTheOnePanelBuild() throws Exception {
        final ClassNode node = mixin();
        int handlers = 0;
        for (MethodNode method : node.methods) {
            if (annotationOf(method, INJECT_DESC) != null) handlers++;
        }
        assertEquals("one diagnostic, one injection point", 1, handlers);

        final MethodNode container = only(node, "pe$logGuiClass");
        assertEquals("getGui answers MTEMultiBlockBaseGui, so the callback returns one", CALLBACK_RETURNABLE_DESC,
                container.desc);
        final AnnotationNode containerInject = annotationOf(container, INJECT_DESC);
        assertNotNull("pe$logGuiClass must inject", containerInject);
        assertEquals("the GUI class is taken from the call buildUI makes in the same open", Arrays.asList(GET_GUI),
                types(containerInject, "method"));
        assertEquals("RETURN", value((AnnotationNode) first(value(containerInject, "at")), "value"));
        assertEquals("a renamed host must fail loudly", 1, value(containerInject, "require"));
        assertNull("nothing here may cancel or alter the build", value(containerInject, "cancellable"));
    }

    /** The agreed wording, one line each, built only from the two class names. */
    @Test
    public void theTwoLinesSayWhatTheReportReads() throws Exception {
        final ClassNode node = mixin();

        final List<AbstractInsnNode> container = body(node, "pe$logGuiClass");
        final List<String> containerStrings = strings(container);
        assertTrue(containerStrings.toString(), containerStrings.contains(OPEN_LINE));
        assertTrue(containerStrings.toString(), containerStrings.contains(" container="));
        assertTrue("a null answer is printed as the word null, not skipped", containerStrings.contains("null"));
        assertEquals("the class is asked of the value the host returned", 1,
                countCalls(container, CALLBACK_RETURNABLE_OWNER, "getReturnValue"));
        assertEquals("the machine class and the GUI class, one each", 2,
                countCalls(container, "java/lang/Object", "getClass"));
        assertEquals("one print, and it is the single-String overload", "(Ljava/lang/String;)V",
                onlyCall(container, LOGGER, "logInfo").desc);
        assertEquals("the debug switch is read once", 1, countCalls(container, DEBUG_CONFIG, "debug"));
        assertTrue("the switch is read before anything is printed",
                indexOfCall(container, DEBUG_CONFIG, "debug") < indexOfCall(container, LOGGER, "logInfo"));
    }

    /**
     * The throttle: one {@code System.currentTimeMillis} read, one comparison against the 1000 ms floor, one write of the
     * handler's own static clock - and the two clocks are two fields, so the {@code HEAD} print cannot spend the second
     * that the {@code RETURN} print of the same open needs.
     */
    @Test
    public void eachLineIsThrottledOnItsOwnClock() throws Exception {
        final ClassNode node = mixin();
        final List<AbstractInsnNode> container = body(node, "pe$logGuiClass");
        assertEquals("one clock read per print", 1, countCalls(container, "java/lang/System", "currentTimeMillis"));
        assertTrue("the floor is the 1000 ms constant", hasLongConstant(container, 1000L));
        final FieldInsnNode clock = staticWrite(container, "the line owns a clock");
        assertEquals("the clock is a long", "J", clock.desc);
        assertTrue("the clock is written before the print, never after",
                indexOfWrite(container, clock.name, MIXIN) < indexOfCall(container, LOGGER, "logInfo"));
    }
}
