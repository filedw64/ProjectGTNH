package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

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
import org.spongepowered.asm.lib.tree.FieldNode;
import org.spongepowered.asm.lib.tree.LdcInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;
import org.spongepowered.asm.lib.tree.TypeInsnNode;

import moze_intel.projecte.mixins.ae2.AEMixinPlugin;

/**
 * The batch summary on TecTech's own tooltip rows - the third renderer of the one line.
 *
 * <p><b>Why a third renderer is needed at all.</b> {@code TTMultiblockBase} overrides {@code getInfoData}
 * ({@code TTMultiblockBase.java:367}) and every Forge of the Gods module descends from it ({@code MTEBaseModule:68}),
 * so the append point this mod already owns - the {@code RETURN} of {@code MTEMultiBlockBase.getInfoData} - is never
 * the method that answers a TT machine's WAILA tooltip. The override returns TecTech's own rows and that array is what
 * is printed, which is why a recorded batch stayed invisible on those machines.</p>
 *
 * <p><b>The claims pinned below.</b> The new class targets TT's override and is registered, it appends only onto a
 * copy of the host's array (a null answer stays null and an empty line changes nothing), it reads the one rendered
 * line instead of building a second one, and its diagnostic prints the agreed wording behind the debug switch at most
 * once a second on a clock of its own.</p>
 */
public class PeTtWailaBatchTest {

    /** The class under test: it declares {@code package moze_intel.projecte.mixins.ae2}; the file sits in {@code mixins/gt}. */
    private static final String MIXIN = "moze_intel.projecte.mixins.ae2.PeTtWailaBatchMixin";
    /** The wide controller's mixin, which owns the one renderer both other channels append. */
    private static final String WIDE = "moze_intel.projecte.mixins.ae2.PeGtWideControllerMixin";
    private static final String CONTROLLER = "moze_intel.projecte.integration.gt.PeWideController";
    /** The same class as ASM stores an owner: internal name, slashes. */
    private static final String CONTROLLER_OWNER = "moze_intel/projecte/integration/gt/PeWideController";
    private static final String CALLBACK_OWNER = "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";
    private static final String CALLBACK_RETURNABLE =
            "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;";
    private static final String MIXIN_DESC = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String INJECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String DEBUG_CONFIG = "moze_intel/projecte/integration/gt/GTHatchConfig";
    private static final String LOGGER = "moze_intel/projecte/utils/PELogger";
    private static final String ARRAY_COPY = "java/util/Arrays";
    /** {@code TTMultiblockBase}, the host whose own {@code getInfoData} shadows GT's. */
    private static final String TT_TARGET = "Ltectech/thing/metaTileEntity/multi/base/TTMultiblockBase;";
    /** The one godforge module that overrides {@code getInfoData} itself, so TT's append point is unreachable there. */
    private static final String MELTING = "moze_intel.projecte.mixins.ae2.PeMeltingWailaBatchMixin";
    private static final String MELTING_TARGET = "Ltectech/thing/metaTileEntity/multi/godforge/MTESmeltingModule;";
    private static final String MELTING_HOST = "tectech.thing.metaTileEntity.multi.godforge.MTESmeltingModule";
    /** Its superclass, i.e. the module that inherits TT's rows and the append point the TT mixin patches. */
    private static final String MELTING_BASE = "tectech.thing.metaTileEntity.multi.godforge.MTEBaseModule";
    /** The line {@code pe$describe} rendered once; both the panel's handler and this one append it. */
    private static final String RENDERED_LINE = "pe$lastBatchInfo";

    @Test
    public void theMixinIsRegisteredAndNamesTtsOwnInformationRows() throws Exception {
        assertTrue("a name in getMixins() is the only way the config reaches this class",
                new AEMixinPlugin().getMixins().contains("PeTtWailaBatchMixin"));
        // The class file has to exist as well: a registered name with nothing behind it is a startup crash.
        final AnnotationNode annotation = classAnnotation(read(MIXIN), MIXIN_DESC);
        assertNotNull("the mixin must carry @Mixin", annotation);
        assertEquals("TTMultiblockBase is the host that overrides getInfoData",
                Arrays.asList(TT_TARGET), types(annotation, "value"));
        assertEquals("a TecTech class has no SRG name to remap to", Boolean.FALSE, value(annotation, "remap"));
    }

    @Test
    public void theAppenderSitsOnTheReturnOfThatOverride() throws Exception {
        final ClassNode node = read(MIXIN);
        MethodNode handler = null;
        AnnotationNode inject = null;
        int found = 0;
        for (MethodNode method : node.methods) {
            final AnnotationNode candidate = methodAnnotation(method, INJECT_DESC);
            if (candidate == null) continue;
            handler = method;
            inject = candidate;
            found++;
        }
        assertEquals("one handler, one injection point", 1, found);
        assertNotNull("the class must inject somewhere", handler);
        assertEquals("pe$appendBatch is the handler this test reads", "pe$appendBatch", handler.name);
        assertEquals("getInfoData answers String[], so the callback has to return one",
                "(" + CALLBACK_RETURNABLE + ")V", handler.desc);
        assertEquals("the override on TTMultiblockBase is the target", Arrays.asList("getInfoData"),
                types(inject, "method"));
        final Object at = first(value(inject, "at"));
        assertTrue("@Inject.at() is an array of @At", at instanceof AnnotationNode);
        assertEquals("the rows are appended after TecTech built them", "RETURN",
                value((AnnotationNode) at, "value"));
        assertEquals("without cancellable there is no way to hand the longer array back", Boolean.TRUE,
                value(inject, "cancellable"));
        assertEquals("and a host that renamed the method must fail loudly, not silently", 1,
                value(inject, "require"));
    }

    /**
     * The four guards the handler owes: a null answer goes back null, an empty line changes nothing, the host's array
     * is copied rather than grown, and the copy - never the host's array - is what the host is handed back.
     */
    @Test
    public void nothingIsAppendedWithoutABatchAndTheHostArrayIsNeverWritten() throws Exception {
        final List<AbstractInsnNode> body = code(read(MIXIN), "pe$appendBatch", "(" + CALLBACK_RETURNABLE + ")V");
        final int nullGuard = indexOfEither(body, Opcodes.IFNULL, Opcodes.IFNONNULL);
        final int fetched = indexOfCall(body, CONTROLLER_OWNER, "pe$lastBatchLine");
        final int tested = indexOf(body, Opcodes.INVOKEVIRTUAL, "java/lang/String", "isEmpty");
        final int changed = indexOfReturnAfter(body, tested);
        final int copied = indexOf(body, Opcodes.INVOKESTATIC, ARRAY_COPY, "copyOf");
        final int written = indexOf(body, Opcodes.AASTORE, null, null);
        final int replaced = indexOf(body, Opcodes.INVOKEVIRTUAL, CALLBACK_OWNER, "setReturnValue");
        assertTrue("guard one: a null answer must be tested before anything is appended", nullGuard >= 0);
        assertTrue("the rendered line is read from the controller", fetched > nullGuard);
        assertTrue("guard two: an empty line is tested", tested > fetched);
        assertTrue("and returns before any copy is made, so the host's rows stay character for character",
                changed > tested && copied > changed);
        assertTrue("the host's array is copied into a longer one", copied > nullGuard);
        assertTrue("the line is written into that copy", written > copied);
        assertEquals("exactly one element is written, in the copy: the host's array is never grown or written", 1,
                count(body, Opcodes.AASTORE));
        assertTrue("and the copy is what the host is handed back", replaced > written);
        assertEquals("no field of this mod is written by the append", 0, count(body, Opcodes.PUTFIELD));
    }

    /**
     * One formatter, three renderers: the panel, GT's own multiblocks and TT's override all append the string
     * {@code pe$describe} rendered where the batch was booked. The new channel therefore reads an accessor, and the
     * number of {@code pe$preview} call sites in the controller must not grow.
     */
    @Test
    public void theThirdChannelReadsTheOneRenderedLine() throws Exception {
        assertEquals("pe$preview is still reached from pe$describe and from nowhere else", 1,
                callSites(read(WIDE), "pe$preview"));
        assertEquals("the appender must not format a second line", 0, callSites(read(MIXIN), "pe$preview"));
        assertEquals("nor re-render through pe$describe", 0, callSites(read(MIXIN), "pe$describe"));
        assertFalse("nor carry the wording of the language key", constants(read(MIXIN)).contains("pe.big.output"));
        // The accessor itself: an ordinary abstract instance method - J8 has no private or static interface methods.
        final MethodNode accessor = method(read(CONTROLLER), "pe$lastBatchLine", "()Ljava/lang/String;");
        assertNotNull("the interface must expose the rendered line", accessor);
        assertEquals("it is abstract", Opcodes.ACC_ABSTRACT, accessor.access & Opcodes.ACC_ABSTRACT);
        assertEquals("it is not static", 0, accessor.access & Opcodes.ACC_STATIC);
        // And the controller answers it with the field itself: a body that formatted would be the second formatter.
        final List<AbstractInsnNode> answer = code(read(WIDE), "pe$lastBatchLine", "()Ljava/lang/String;");
        assertEquals("the field is read and returned, nothing else", 3, answer.size());
        assertEquals(Opcodes.ALOAD, answer.get(0).getOpcode());
        assertEquals(Opcodes.GETFIELD, answer.get(1).getOpcode());
        assertEquals(RENDERED_LINE, ((FieldInsnNode) answer.get(1)).name);
        assertEquals(Opcodes.ARETURN, answer.get(2).getOpcode());
        assertFalse("a line assembled here would be the second formatter", formats(answer));
    }

    @Test
    public void theThirdChannelPrintsTheAgreedWording() throws Exception {
        final MethodNode log = method(read(MIXIN), "pe$logPreview", "(Ljava/lang/String;)V");
        assertNotNull("the channel must have its own diagnostic", log);
        assertEquals("one line, made of these fragments only",
                Arrays.asList("[PEOut] batch preview: rows=", " chars=", " source=ttwaila"), fragments(log));
        // rows is the emptiness of the line and chars its length: this side holds the rendered string, not the ledger.
        final List<AbstractInsnNode> body = code(read(MIXIN), "pe$logPreview", "(Ljava/lang/String;)V");
        final int length = indexOf(body, Opcodes.INVOKEVIRTUAL, "java/lang/String", "length");
        final int printed = indexOf(body, Opcodes.INVOKESTATIC, LOGGER, "logInfo");
        assertTrue("chars is the length of the appended line", length >= 0 && printed > length);
        assertEquals("one print, one place", 1, countCalls(body, LOGGER, "logInfo"));
        // Printed before the emptiness test, or a renderer that ran and found nothing could not be told apart.
        final List<AbstractInsnNode> handler = code(read(MIXIN), "pe$appendBatch", "(" + CALLBACK_RETURNABLE + ")V");
        final int logged = indexOfCall(handler, null, "pe$logPreview");
        final int tested = indexOf(handler, Opcodes.INVOKEVIRTUAL, "java/lang/String", "isEmpty");
        assertTrue("the line is printed on both paths", logged > 0 && tested > logged);
    }

    @Test
    public void theDiagnosticIsGatedAndKeepsAClockOfItsOwn() throws Exception {
        final ClassNode node = read(MIXIN);
        final List<AbstractInsnNode> body = code(node, "pe$logPreview", "(Ljava/lang/String;)V");
        final int asked = indexOf(body, Opcodes.INVOKESTATIC, DEBUG_CONFIG, "debug");
        final int offReturn = indexOfReturnAfter(body, asked);
        final int clock = indexOf(body, Opcodes.INVOKESTATIC, "java/lang/System", "currentTimeMillis");
        final int compared = indexOfAfter(body, clock, Opcodes.LCMP);
        final int throttled = indexOfReturnAfter(body, compared);
        final int printed = indexOf(body, Opcodes.INVOKESTATIC, LOGGER, "logInfo");
        assertTrue("it asks gt_hatch.cfg: debug first", asked >= 0);
        assertTrue("and returns before it builds a line", offReturn > asked);
        assertTrue("the throttle reads the wall clock", clock > offReturn);
        assertTrue("and compares the elapsed interval", compared > clock);
        assertTrue("a render inside that interval prints nothing", throttled > compared);
        assertTrue("the line is printed on the remaining path", printed > throttled);
        assertFalse("and never through System.out", writesSystemOut(body));
        final FieldNode interval = field(node, "PE_TT_PREVIEW_LOG_MS");
        assertNotNull("the interval is this class's own constant", interval);
        assertEquals("a duration is a long", "J", interval.desc);
        assertTrue("one second, inlined into the comparison", hasLongConstant(body, 1000L));
        // Its own timestamp, not the panel's and not GT's tooltip's: one machine's open panel must not silence
        // another machine's tooltip.
        final FieldNode stamp = field(node, "pe$ttPreviewAt");
        assertNotNull("this channel keeps a timestamp of its own", stamp);
        assertEquals("a timestamp is a long", "J", stamp.desc);
        assertTrue("and it is shared by the channel", (stamp.access & Opcodes.ACC_STATIC) != 0);
        assertNull("the panel's clock is not reused", field(node, "pe$guiPreviewAt"));
        assertNull("neither is GT's tooltip clock", field(node, "pe$wailaPreviewAt"));
        assertNull("and the other mixin does not grow this one's", field(read(WIDE), "pe$ttPreviewAt"));
    }

    /**
     * The melting module's own append point, and the boundary that lets it be a class of its own rather than a second
     * target on the TT mixin: one class, one host, and the TT class keeps its single target.
     */
    @Test
    public void theMeltingOverrideGetsAnAppendPointOfItsOwn() throws Exception {
        assertTrue("a name in getMixins() is the only way the config reaches this class",
                new AEMixinPlugin().getMixins().contains("PeMeltingWailaBatchMixin"));
        final AnnotationNode annotation = classAnnotation(read(MELTING), MIXIN_DESC);
        assertNotNull("the melting append point must carry @Mixin", annotation);
        assertEquals("one target: the module that overrides getInfoData itself, and nothing above it",
                Arrays.asList(MELTING_TARGET), types(annotation, "value"));
        assertEquals("a TecTech class has no SRG name to remap to", Boolean.FALSE, value(annotation, "remap"));
        // One append point per class: the TT class keeps its single target, so no method is patched twice.
        assertEquals("the TT mixin must not grow the melting target",
                Arrays.asList(TT_TARGET), types(classAnnotation(read(MIXIN), MIXIN_DESC), "value"));
    }

    @Test
    public void theMeltingAppenderSitsOnTheReturnOfThatOverride() throws Exception {
        final ClassNode node = read(MELTING);
        final MethodNode handler = onlyHandler(node, "pe$appendBatchMelting");
        assertEquals("getInfoData answers String[], so the callback has to return one",
                "(" + CALLBACK_RETURNABLE + ")V", handler.desc);
        final AnnotationNode inject = methodAnnotation(handler, INJECT_DESC);
        assertNotNull("the handler must inject somewhere", inject);
        assertEquals("the module's own override is the target", Arrays.asList("getInfoData"),
                types(inject, "method"));
        final Object at = first(value(inject, "at"));
        assertTrue("@Inject.at() is an array of @At", at instanceof AnnotationNode);
        assertEquals("the rows are appended after the module built them", "RETURN",
                value((AnnotationNode) at, "value"));
        assertEquals("without cancellable there is no way to hand the longer array back", Boolean.TRUE,
                value(inject, "cancellable"));
        assertEquals("and a host that renamed the method must fail loudly, not silently", 1,
                value(inject, "require"));
        // @Inject cannot reach an inherited method: the host has to declare this one itself, or require=1 fails at launch.
        assertNotNull("MTESmeltingModule declares getInfoData itself",
                method(read(MELTING_HOST), "getInfoData", "()[Ljava/lang/String;"));
    }

    /** The same four guards the TT channel owes: null stays null, an empty line changes nothing, the host is copied. */
    @Test
    public void theMeltingAppenderKeepsTheSameFourGuards() throws Exception {
        final List<AbstractInsnNode> body = code(read(MELTING), "pe$appendBatchMelting",
                "(" + CALLBACK_RETURNABLE + ")V");
        final int nullGuard = indexOfEither(body, Opcodes.IFNULL, Opcodes.IFNONNULL);
        final int fetched = indexOfCall(body, CONTROLLER_OWNER, "pe$lastBatchLine");
        final int tested = indexOf(body, Opcodes.INVOKEVIRTUAL, "java/lang/String", "isEmpty");
        final int changed = indexOfReturnAfter(body, tested);
        final int copied = indexOf(body, Opcodes.INVOKESTATIC, ARRAY_COPY, "copyOf");
        final int written = indexOf(body, Opcodes.AASTORE, null, null);
        final int replaced = indexOf(body, Opcodes.INVOKEVIRTUAL, CALLBACK_OWNER, "setReturnValue");
        assertTrue("guard one: a null answer must be tested before anything is appended", nullGuard >= 0);
        assertTrue("the rendered line is read from the controller", fetched > nullGuard);
        assertTrue("guard two: an empty line is tested", tested > fetched);
        assertTrue("and returns before any copy is made, so the module's rows stay character for character",
                changed > tested && copied > changed);
        assertTrue("the host's array is copied into a longer one", copied > nullGuard);
        assertTrue("the line is written into that copy", written > copied);
        assertEquals("exactly one element is written, in the copy: the host's array is never grown or written", 1,
                count(body, Opcodes.AASTORE));
        assertTrue("and the copy is what the host is handed back", replaced > written);
        assertEquals("no field of this mod is written by the append", 0, count(body, Opcodes.PUTFIELD));
        // One formatter, four readers: this channel formats nothing of its own either.
        assertEquals("the appender must not format a second line", 0, callSites(read(MELTING), "pe$preview"));
        assertEquals("nor re-render through pe$describe", 0, callSites(read(MELTING), "pe$describe"));
        assertFalse("nor carry the wording of the language key",
                constants(read(MELTING)).contains("pe.big.output"));
    }

    /** The wording of the other three channels, a source tag of its own, and a clock that is not TT's. */
    @Test
    public void theMeltingChannelPrintsItsOwnSourceTag() throws Exception {
        final ClassNode node = read(MELTING);
        final MethodNode log = method(node, "pe$logPreviewMelting", "(Ljava/lang/String;)V");
        assertNotNull("the channel must have its own diagnostic", log);
        assertEquals("one line, made of these fragments only",
                Arrays.asList("[PEOut] batch preview: rows=", " chars=", " source=melting"), fragments(log));
        final List<AbstractInsnNode> body = code(node, "pe$logPreviewMelting", "(Ljava/lang/String;)V");
        final int asked = indexOf(body, Opcodes.INVOKESTATIC, DEBUG_CONFIG, "debug");
        final int offReturn = indexOfReturnAfter(body, asked);
        final int clock = indexOf(body, Opcodes.INVOKESTATIC, "java/lang/System", "currentTimeMillis");
        final int compared = indexOfAfter(body, clock, Opcodes.LCMP);
        final int printed = indexOf(body, Opcodes.INVOKESTATIC, LOGGER, "logInfo");
        assertTrue("it asks gt_hatch.cfg: debug first", asked >= 0);
        assertTrue("and returns before it builds a line", offReturn > asked);
        assertTrue("the throttle reads the wall clock", clock > offReturn);
        assertTrue("and compares the elapsed interval", compared > clock);
        assertTrue("the line is printed on the remaining path", printed > compared);
        assertEquals("one print, one place", 1, countCalls(body, LOGGER, "logInfo"));
        assertTrue("one second, inlined into the comparison", hasLongConstant(body, 1000L));
        // Its own interval and its own timestamp: the TT channel's statics live in TTMultiblockBase after the merge,
        // so one machine's tooltip must not be silenced by the other's.
        final FieldNode interval = field(node, "PE_MELTING_PREVIEW_LOG_MS");
        assertNotNull("the interval is this class's own constant", interval);
        assertEquals("a duration is a long", "J", interval.desc);
        final FieldNode stamp = field(node, "pe$meltingPreviewAt");
        assertNotNull("this channel keeps a timestamp of its own", stamp);
        assertTrue("and it is shared by the channel", (stamp.access & Opcodes.ACC_STATIC) != 0);
        assertNull("the TT channel's clock is not reused", field(node, "pe$ttPreviewAt"));
        assertNull("nor its handler", method(node, "pe$appendBatch", null));
        assertNull("and the TT class does not grow this one's", field(read(MIXIN), "pe$meltingPreviewAt"));
        // Printed before the emptiness test, or a channel that ran and found nothing could not be told apart.
        final List<AbstractInsnNode> handler = code(node, "pe$appendBatchMelting",
                "(" + CALLBACK_RETURNABLE + ")V");
        final int logged = indexOfCall(handler, null, "pe$logPreviewMelting");
        final int tested = indexOf(handler, Opcodes.INVOKEVIRTUAL, "java/lang/String", "isEmpty");
        assertTrue("the line is printed on both paths", logged > 0 && tested > logged);
    }

    /**
     * The no-duplicate argument made checkable: the module's override never calls {@code getInfoData} - not through
     * {@code super}, not through anything else - so TT's method body, and the append point merged into it, cannot run
     * for a melting tooltip. The host is read as a class file, so this pins the shipped GT5U jar and fails the moment a
     * future jar makes the module call {@code super} (which would append the line a second time).
     */
    @Test
    public void theMeltingTooltipCannotReachTtsAppendPoint() throws Exception {
        final ClassNode host = read(MELTING_HOST);
        assertEquals("TecTech's base is an ancestor, so a super call was possible",
                "tectech/thing/metaTileEntity/multi/godforge/MTEBaseModule", host.superName);
        assertEquals("and the method the TT mixin patches is declared further up",
                "tectech/thing/metaTileEntity/multi/base/TTMultiblockBase", read(MELTING_BASE).superName);
        final List<AbstractInsnNode> body = code(host, "getInfoData", "()[Ljava/lang/String;");
        int calls = 0;
        for (AbstractInsnNode insn : body) {
            if (insn instanceof MethodInsnNode && "getInfoData".equals(((MethodInsnNode) insn).name)) calls++;
        }
        assertEquals("no call to getInfoData here: TT's rows, and TT's append, are never reached", 0, calls);
        assertTrue("the rows are this method's own ArrayList, built and returned here",
                indexOfCall(body, "java/util/ArrayList", "toArray") >= 0);
    }

    // ---------------------------------------------------------------- helpers

    /** The one {@code @Inject} handler of a channel class: a second injection point would be a second append. */
    private static MethodNode onlyHandler(ClassNode node, String name) {
        MethodNode handler = null;
        int found = 0;
        for (MethodNode method : node.methods) {
            if (methodAnnotation(method, INJECT_DESC) == null) continue;
            handler = method;
            found++;
        }
        assertEquals("one handler, one injection point", 1, found);
        assertNotNull("the class must inject somewhere", handler);
        if (handler == null) return null;
        assertEquals("the handler this test reads", name, handler.name);
        return handler;
    }

    private static ClassNode read(String name) throws Exception {
        final InputStream in = PeTtWailaBatchTest.class.getClassLoader()
                .getResourceAsStream(name.replace('.', '/') + ".class");
        assertNotNull(name + " must exist as a compiled class", in);
        if (in == null) return null;
        try {
            final ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, 0);
            return node;
        } finally {
            in.close();
        }
    }

    private static List<AbstractInsnNode> code(ClassNode node, String name, String desc) {
        final MethodNode method = method(node, name, desc);
        assertNotNull(name + " must be declared as " + desc, method);
        final List<AbstractInsnNode> insns = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (insn.getOpcode() >= 0) insns.add(insn);
        }
        return insns;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (name.equals(method.name) && (desc == null || desc.equals(method.desc))) return method;
        }
        return null;
    }

    private static FieldNode field(ClassNode node, String name) {
        for (FieldNode field : node.fields) {
            if (name.equals(field.name)) return field;
        }
        return null;
    }

    private static int indexOf(List<AbstractInsnNode> code, int opcode, String owner, String name) {
        for (int i = 0; i < code.size(); i++) {
            final AbstractInsnNode insn = code.get(i);
            if (insn.getOpcode() != opcode) continue;
            if (owner == null && name == null) return i;
            if (!(insn instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) insn;
            if (owner != null && !owner.equals(call.owner)) continue;
            if (name != null && !name.equals(call.name)) continue;
            return i;
        }
        return -1;
    }

    /** Where {@code owner.name} is called, whichever of the three call opcodes javac chose. */
    private static int indexOfCall(List<AbstractInsnNode> code, String owner, String name) {
        for (int i = 0; i < code.size(); i++) {
            final AbstractInsnNode insn = code.get(i);
            if (!(insn instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) insn;
            if (owner != null && !owner.equals(call.owner)) continue;
            if (name != null && !name.equals(call.name)) continue;
            return i;
        }
        return -1;
    }

    private static int count(List<AbstractInsnNode> code, int opcode) {
        int found = 0;
        for (AbstractInsnNode insn : code) {
            if (insn.getOpcode() == opcode) found++;
        }
        return found;
    }

    /** How many times {@code owner.name} is called in the body, so a second print cannot hide behind the first. */
    private static int countCalls(List<AbstractInsnNode> code, String owner, String name) {
        int found = 0;
        for (AbstractInsnNode insn : code) {
            if (!(insn instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) insn;
            if (owner.equals(call.owner) && name.equals(call.name)) found++;
        }
        return found;
    }

    private static int indexOfEither(List<AbstractInsnNode> code, int first, int second) {
        for (int i = 0; i < code.size(); i++) {
            final int opcode = code.get(i).getOpcode();
            if (opcode == first || opcode == second) return i;
        }
        return -1;
    }

    private static int indexOfAfter(List<AbstractInsnNode> code, int from, int opcode) {
        if (from < 0) return -1;
        for (int i = from; i < code.size(); i++) {
            if (code.get(i).getOpcode() == opcode) return i;
        }
        return -1;
    }

    private static int indexOfReturnAfter(List<AbstractInsnNode> code, int from) {
        return indexOfAfter(code, from < 0 ? -1 : from + 1, Opcodes.RETURN);
    }

    /** How many call sites of {@code name} the whole class holds, whichever call opcode javac chose. */
    private static int callSites(ClassNode node, String name) {
        int found = 0;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn instanceof MethodInsnNode && name.equals(((MethodInsnNode) insn).name)) found++;
            }
        }
        return found;
    }

    private static List<String> constants(ClassNode node) {
        final List<String> constants = new ArrayList<>();
        for (MethodNode method : node.methods) constants.addAll(constants(method));
        return constants;
    }

    /** The {@code LDC} string constants of one method, in code order. */
    private static List<String> constants(MethodNode method) {
        final List<String> constants = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (insn instanceof LdcInsnNode && ((LdcInsnNode) insn).cst instanceof String) {
                constants.add((String) ((LdcInsnNode) insn).cst);
            }
        }
        return constants;
    }

    /** The pieces one diagnostic line is built from: its {@code [PEOut]} head and every {@code " key="} after it. */
    private static List<String> fragments(MethodNode method) {
        final List<String> fragments = new ArrayList<>();
        for (String constant : constants(method)) {
            if (constant.startsWith("[PEOut]") || constant.startsWith(" ")) fragments.add(constant);
        }
        return fragments;
    }

    private static boolean hasLongConstant(List<AbstractInsnNode> code, long value) {
        for (AbstractInsnNode insn : code) {
            if (insn instanceof LdcInsnNode && Long.valueOf(value).equals(((LdcInsnNode) insn).cst)) return true;
        }
        return false;
    }

    /** Whether the body assembles a string itself: a second formatter instead of a second reader. */
    private static boolean formats(List<AbstractInsnNode> code) {
        for (AbstractInsnNode insn : code) {
            if (insn.getOpcode() == Opcodes.INVOKEDYNAMIC) return true;
            if (insn instanceof TypeInsnNode && "java/lang/StringBuilder".equals(((TypeInsnNode) insn).desc)) {
                return true;
            }
        }
        return false;
    }

    private static boolean writesSystemOut(List<AbstractInsnNode> code) {
        for (AbstractInsnNode insn : code) {
            if (!(insn instanceof FieldInsnNode)) continue;
            final FieldInsnNode field = (FieldInsnNode) insn;
            if ("java/lang/System".equals(field.owner) && "out".equals(field.name)) return true;
        }
        return false;
    }

    private static AnnotationNode classAnnotation(ClassNode node, String desc) {
        return find(node.invisibleAnnotations, node.visibleAnnotations, desc);
    }

    private static AnnotationNode methodAnnotation(MethodNode node, String desc) {
        return find(node.invisibleAnnotations, node.visibleAnnotations, desc);
    }

    private static AnnotationNode find(List<AnnotationNode> invisible, List<AnnotationNode> visible, String desc) {
        final List<AnnotationNode> all = new ArrayList<>();
        if (invisible != null) all.addAll(invisible);
        if (visible != null) all.addAll(visible);
        for (AnnotationNode node : all) {
            if (desc.equals(node.desc)) return node;
        }
        return null;
    }

    /** The single element of an array-valued annotation member, or the member itself when ASM stored no list. */
    private static Object first(Object member) {
        if (!(member instanceof List) || ((List<?>) member).isEmpty()) return member;
        return ((List<?>) member).get(0);
    }

    /** {@code node}'s Class-valued {@code key}, as the descriptors ASM stores. */
    private static List<String> types(AnnotationNode node, String key) {
        final Object raw = value(node, key);
        if (!(raw instanceof List)) return new ArrayList<>();
        final List<String> answer = new ArrayList<>();
        for (Object item : (List<?>) raw) answer.add(String.valueOf(item));
        return answer;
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
}
