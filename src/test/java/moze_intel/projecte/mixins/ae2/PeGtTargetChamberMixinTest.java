package moze_intel.projecte.mixins.ae2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
import org.spongepowered.asm.lib.tree.AnnotationNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.FieldInsnNode;
import org.spongepowered.asm.lib.tree.FieldNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;

/**
 * Role 32's chamber seam: the target, the one injection point, the one list it writes, and the two guards that keep it
 * inert everywhere else - all read from the <b>bytes</b> of the compiled mixin.
 *
 * <p><b>Why the bytes and not the class.</b> This mod compiles against GregTech with {@code compileOnly}, so the test JVM
 * has no {@code MTETargetChamber} to load and no {@code MTEHatchProjectEBase} either; the whole seam is a set of strings
 * and declarations in the class file, and those are exactly what a mistyped descriptor or a forgotten guard would break -
 * before a launch would have crashed on it. The same evidence {@code PeGtGuiOpenDiagTest} and
 * {@code CosmicEnergyPortBytecodeTest} take from their targets.</p>
 *
 * <p><b>What is not covered here.</b> That GT's structure check really reaches this injection and that the chamber then
 * forms with the block in Dot 5 cannot be asked without a Forge world: it stays UNVERIFIED by this file, as does the
 * package-private registry rule's effect on the chamber ({@code PeQuantumBeamRegistryTest} drives that rule itself).</p>
 *
 * <p><b>The anchor rule, and what it does not ban.</b> {@code aPerfectCollisionHatchNeverWearsItsMask} holds the real
 * invariant this file exists for - no {@code @At} target string in this class may name a {@code net.minecraft} member,
 * because the refmap holds no entry for a mixin the plugin registers and {@code reobfJar} only remaps code, so such a
 * target is scanned for, not found, and the transform dies at {@code Initializing game}. A <b>non-remapped owner is legal
 * and is not banned</b>: {@code java.util.*} and {@code gregtech.*} have no srg name, so they are identical at runtime -
 * the four structure-waiver redirects on {@code checkMachine} point at {@code Ljava/util/ArrayList;size()I} and are exactly
 * this case.</p>
 */
public class PeGtTargetChamberMixinTest {

    /** The class under test: it declares {@code package moze_intel.projecte.mixins.ae2}; the file sits in {@code mixins/gt}. */
    private static final String MIXIN = "moze_intel/projecte/mixins/ae2/PeGtTargetChamberMixin";
    private static final String MIXIN_NAME = "PeGtTargetChamberMixin";
    private static final String MIXIN_DESC = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String INJECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String SHADOW_DESC = "Lorg/spongepowered/asm/mixin/Shadow;";
    private static final String FINAL_DESC = "Lorg/spongepowered/asm/mixin/Final;";
    /** The host, by its class file name and by the dotted name the plugin's target check resolves. */
    private static final String CHAMBER = "Lgtnhlanth/common/tileentity/MTETargetChamber;";
    private static final String CHAMBER_NAME = "gtnhlanth.common.tileentity.MTETargetChamber";
    /** The private adder, exactly as {@code javap -p} on gregtech-5.09.51.482 prints it ({@code MTETargetChamber.java:115}). */
    private static final String ADDER = "addBeamLineInputHatch(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z";
    private static final String HANDLER = "pe$collectObserver";
    private static final String HANDLER_DESC = "(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I"
            + "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V";
    /** The owner of the two answers the handler asks for. */
    private static final String BLOCK = "moze_intel/projecte/integration/gt/MTEHatchProjectEBase";
    private static final String ROLES = "moze_intel/projecte/integration/gt/HatchRoles";
    private static final String DIAGNOSTICS = "moze_intel/projecte/integration/gt/PEDiagnostics";
    /** The machine's own beamline list ({@code MTETargetChamber.java:67}), reached through {@code @Shadow}. */
    private static final String LIST = "mInputBeamline";
    /**
     * An {@code @At} target string is the shape that took the game down once. Used by the anchor rule below: every
     * {@code @Redirect} in this class must name exactly one {@code @At} target.
     */
    private static final String REDIRECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Redirect;";
    /** The chamber's own recipe check, exactly as {@code javap -p} prints it. */
    private static final String CHECK_PROCESSING = "checkProcessing()Lgregtech/api/recipe/check/CheckRecipeResult;";
    private static final String REMEMBER = "pe$rememberMasks";
    private static final String RESTORE = "pe$restoreMasks";
    private static final String PERFECT = "pe$perfectCollision";
    /** The focus bus the masks live in ({@code MTETargetChamber.java:69}). */
    private static final String FOCUS = "mInputFocus";

    private static ClassNode mixin() throws Exception {
        final ClassNode node = new ClassNode();
        try (InputStream in = PeGtTargetChamberMixinTest.class.getClassLoader()
            .getResourceAsStream(MIXIN + ".class")) {
            assertNotNull("PeGtTargetChamberMixin.class is not on the test classpath", in);
            new ClassReader(in).accept(node, 0);
        }
        return node;
    }

    private static List<AnnotationNode> annotations(List<AnnotationNode> invisible, List<AnnotationNode> visible) {
        final List<AnnotationNode> all = new ArrayList<>();
        if (invisible != null) all.addAll(invisible);
        if (visible != null) all.addAll(visible);
        return all;
    }

    private static AnnotationNode annotationOf(MethodNode node, String desc) {
        for (AnnotationNode annotation : annotations(node.invisibleAnnotations, node.visibleAnnotations)) {
            if (desc.equals(annotation.desc)) return annotation;
        }
        return null;
    }

    private static AnnotationNode annotationOf(FieldNode node, String desc) {
        for (AnnotationNode annotation : annotations(node.invisibleAnnotations, node.visibleAnnotations)) {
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

    /**
     * The {@code @At} nodes owned by one injection annotation. ASM stores a single {@code @At} as an
     * {@link AnnotationNode} and an array of them as a {@code List}; both shapes reach the runtime, so both are read here
     * instead of only the one this class happens to use today.
     */
    private static List<AnnotationNode> atsOf(AnnotationNode injection) {
        final List<AnnotationNode> answer = new ArrayList<>();
        final Object raw = value(injection, "at");
        if (raw instanceof List) {
            for (Object item : (List<?>) raw) {
                if (item instanceof AnnotationNode) answer.add((AnnotationNode) item);
            }
        } else if (raw instanceof AnnotationNode) {
            answer.add((AnnotationNode) raw);
        }
        return answer;
    }

    /**
     * Every {@code @At} of every method in {@code node}, whatever injection annotation owns it - {@code @Inject},
     * {@code @Redirect}, and any other mixin annotation that carries an {@code at}. The rule "no {@code net.minecraft}
     * member may be named here" is a property of the anchor, not of the annotation that owns it, so the walk is by shape
     * (does this annotation have an {@code at}?) and not by a whitelist of two annotation names.
     */
    private static List<AnnotationNode> allAts(ClassNode node) {
        final List<AnnotationNode> answer = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AnnotationNode annotation : annotations(method.invisibleAnnotations, method.visibleAnnotations)) {
                answer.addAll(atsOf(annotation));
            }
        }
        return answer;
    }

    private static List<String> types(AnnotationNode node, String key) {
        final List<String> answer = new ArrayList<>();
        final Object raw = value(node, key);
        if (!(raw instanceof List)) return answer;
        for (Object item : (List<?>) raw) answer.add(String.valueOf(item));
        return answer;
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

    private static FieldNode shadowed(ClassNode node, String name) {
        FieldNode found = null;
        for (FieldNode field : node.fields) {
            if (!field.name.equals(name)) continue;
            assertEquals(name + " is shadowed once", null, found);
            found = field;
        }
        assertNotNull(name + " is not shadowed", found);
        return found;
    }

    private static List<AbstractInsnNode> body(ClassNode node, String name) {
        final List<AbstractInsnNode> code = new ArrayList<>();
        for (AbstractInsnNode instruction : only(node, name).instructions.toArray()) code.add(instruction);
        return code;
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

    /** Whether a class resource is on this classpath at all, which is the plugin's own question ({@code AEMixinPlugin.java:42}). */
    private static boolean present(String dottedName) {
        return PeGtTargetChamberMixinTest.class.getClassLoader()
            .getResource(dottedName.replace('.', '/') + ".class") != null;
    }

    /**
     * A registered name with nothing behind it is a startup crash, and a {@code @Mixin} without {@code remap = false} on a
     * GT class is a mapping miss. The plugin applies a mixin only when its target is on the classpath: that answer is the
     * target's own presence for this name, and never a hard-coded one.
     */
    @Test
    public void theMixinIsRegisteredAndTargetsTheChamber() throws Exception {
        final AEMixinPlugin plugin = new AEMixinPlugin();
        assertTrue("a name in getMixins() is the only way the config reaches this class",
                plugin.getMixins().contains(MIXIN_NAME));
        assertFalse("a target that is not on this classpath is left unpatched",
                plugin.shouldApplyMixin("com.example.notinstalled.Fake", MIXIN_NAME));
        assertEquals("the plugin's answer is the target's presence, not a special case",
                present(CHAMBER_NAME), plugin.shouldApplyMixin(CHAMBER_NAME, MIXIN_NAME));

        final ClassNode node = mixin();
        AnnotationNode annotation = null;
        for (AnnotationNode candidate : annotations(node.invisibleAnnotations, node.visibleAnnotations)) {
            if (MIXIN_DESC.equals(candidate.desc)) annotation = candidate;
        }
        assertNotNull("the mixin must carry @Mixin", annotation);
        assertEquals("the collision target chamber is the one machine this observes", Arrays.asList(CHAMBER),
                types(annotation, "value"));
        assertEquals("a GregTech class has no SRG name to remap to", Boolean.FALSE, value(annotation, "remap"));
    }

    /**
     * One injection, on the private adder, at its head, cancellable - and the machine's own list is the field it writes.
     * {@code require = 1} keeps a renamed host a crash instead of a silent no-op, which is the failure mode a chamber that
     * silently never forms would hide behind.
     */
    @Test
    public void theObserverIsCollectedAtTheChambersOwnAdder() throws Exception {
        final ClassNode node = mixin();
        int handlers = 0;
        for (MethodNode method : node.methods) {
            final AnnotationNode inject = annotationOf(method, INJECT_DESC);
            if (inject == null) continue;
            // The mask rule anchors checkProcessing twice; this assertion is about the adder's single seam.
            if (Arrays.asList(ADDER).equals(types(inject, "method"))) handlers++;
        }
        assertEquals("one seam, one injection point on the adder", 1, handlers);

        final MethodNode handler = only(node, HANDLER);
        assertEquals("the private adder of the chamber, by its own descriptor", HANDLER_DESC, handler.desc);
        final AnnotationNode inject = annotationOf(handler, INJECT_DESC);
        assertNotNull(HANDLER + " must inject", inject);
        assertEquals("the stock body is answered for, not patched after it ran", Arrays.asList(ADDER),
                types(inject, "method"));
        assertEquals("HEAD", value((AnnotationNode) first(value(inject, "at")), "value"));
        assertEquals("a renamed adder must fail loudly", 1, value(inject, "require"));
        assertEquals("the stock body is answered instead of being run", Boolean.TRUE, value(inject, "cancellable"));

        final FieldNode list = shadowed(node, LIST);
        assertEquals("the machine's own ArrayList, the field the stock body writes", "Ljava/util/ArrayList;", list.desc);
        assertNotNull(LIST + " is a @Shadow", annotationOf(list, SHADOW_DESC));
        assertNotNull("the target field is final, so the shadow is too", annotationOf(list, FINAL_DESC));

        final List<AbstractInsnNode> code = body(node, HANDLER);
        assertEquals("the list is written once, and only through this field", 1,
                countCalls(code, "java/util/ArrayList", "add"));
        boolean read = false;
        for (AbstractInsnNode instruction : code) {
            if (!(instruction instanceof FieldInsnNode)) continue;
            final FieldInsnNode field = (FieldInsnNode) instruction;
            if (!LIST.equals(field.name)) continue;
            assertEquals("a shadow is declared on the mixin, so the bytes name the mixin", MIXIN, field.owner);
            read = true;
        }
        assertTrue("the injected body reads the shadowed list", read);
    }

    /**
     * The gate is the block's role switch and nothing else: the first two calls of the handler are the block test and the
     * role test, and the port is only asked for after both. A block of this mod with the observer row off therefore leaves
     * the stock body to answer, which is the same answer an unpatched server gives.
     */
    @Test
    public void theGateIsTheHostsRoleSwitch() throws Exception {
        final List<AbstractInsnNode> code = body(mixin(), HANDLER);
        assertEquals("a tile of any other block is not this mod's business", 1, countCalls(code, ROLES, "pe$isProjectEHatch"));
        assertEquals("the role switch is the one gate", 1, countCalls(code, BLOCK, "pe$roleEnabled"));
        assertEquals("the port is the block's, and it is asked for once", 1,
                countCalls(code, BLOCK, "pe$quantumObserverPortIfAny"));
        assertEquals("an exception leaves the stock answer standing", 1, countCalls(code, DIAGNOSTICS, "note"));
    }

    /**
     * <b>The mask rule, checked on the rule itself instead of on a proxy for it.</b> The invariant is: <b>no {@code @At}
     * target string anywhere in this class may name a {@code net.minecraft} member.</b> Such a target never reaches the
     * runtime name in this project - the refmap holds no entry for a mixin the plugin registers, and {@code reobfJar} only
     * remaps code - so Mixin scans for it, finds nothing, and the transform dies with {@code Scanned 0 target(s)} /
     * {@code InjectionError} at {@code Initializing game}. That is the crash this method exists to keep from coming back.
     *
     * <p><b>What it replaces.</b> The first assertion used to be "one {@code @Redirect} in this class is already a
     * failure", a proxy that was only ever true because the class carried no redirect when it was written. It stopped
     * being a proxy for anything once the four structure-waiver redirects landed on {@code checkMachine}: their target is
     * {@code Ljava/util/ArrayList;size()I}, and {@code java.util} has <b>no srg name</b>, so the owner is identical at
     * runtime and the injection point is matched normally. A non-remapped owner - {@code java.util.*},
     * {@code gregtech.*}, this mod's own classes - is legal and is <b>not</b> what this test bans; only
     * {@code net.minecraft*} is.</p>
     *
     * <p><b>Wider than the loop it replaces, in two ways.</b> Every annotation of every method is walked, not just
     * {@code @Redirect} - the {@code @Inject} anchors own an {@code at} too and were never inspected. And the {@code at}
     * member is read in both shapes ASM produces: a single {@code @At} and an array of them.</p>
     */
    @Test
    public void aPerfectCollisionHatchNeverWearsItsMask() throws Exception {
        final ClassNode node = mixin();
        final List<AnnotationNode> ats = allAts(node);
        assertFalse("the scan must see this class's injection points, or this rule proves nothing", ats.isEmpty());
        for (AnnotationNode anchor : ats) {
            final Object target = value(anchor, "target");
            if (target == null) continue;
            final String named = String.valueOf(target);
            assertFalse(
                "no @At target string may name a net.minecraft member again: this project's refmap holds no entry for a "
                    + "mixin the plugin registers and reobfJar only remaps code, so such a target is never matched at "
                    + "runtime (Scanned 0 target(s) -> InjectionError, stuck at 'Initializing game'). A non-remapped "
                    + "owner such as java.util.* or gregtech.* is legal and is not what this bans. Offending target: "
                    + named,
                named.contains("net/minecraft"));
        }

        // The same rule seen from the other side, and the one part of the old proxy worth keeping: a @Redirect that names
        // no @At target is not a narrower check but a malformed one - Mixin refuses that transform outright - so every
        // redirect this class carries must point at exactly one member, and the loop above has already ruled out
        // net.minecraft for it.
        for (MethodNode method : node.methods) {
            final AnnotationNode redirect = annotationOf(method, REDIRECT_DESC);
            if (redirect == null) continue;
            final List<AnnotationNode> own = atsOf(redirect);
            assertEquals(method.name + ": a @Redirect must name exactly one injection point", 1, own.size());
            assertNotNull(method.name + ": ...and that point must name a member, not a bare phase",
                    value(own.get(0), "target"));
        }

        int anchored = 0;
        boolean head = false;
        boolean tail = false;
        for (MethodNode method : node.methods) {
            final AnnotationNode inject = annotationOf(method, INJECT_DESC);
            if (inject == null) continue;
            if (!Arrays.asList(CHECK_PROCESSING).equals(types(inject, "method"))) continue;
            anchored++;
            final AnnotationNode at = (AnnotationNode) first(value(inject, "at"));
            assertEquals("an anchor carries no target", null, value(at, "target"));
            if ("HEAD".equals(value(at, "value"))) head = true;
            if ("RETURN".equals(value(at, "value"))) tail = true;
        }
        assertEquals("both ends of the recipe check are anchored", 2, anchored);
        assertTrue("the state is taken before the wear", head);
        assertTrue("and written back at every exit", tail);
        // A non-void target makes CallbackInfoReturnable mandatory on both anchors - a plain CallbackInfo aborted the
        // class transform with 'Invalid descriptor ... CallbackInfoReturnable is required' at 'Initializing game'.
        final String cbr = "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V";
        assertEquals("the HEAD anchor must take CallbackInfoReturnable", cbr, only(node, REMEMBER).desc);
        assertEquals("the RETURN anchor must take it too", cbr, only(node, RESTORE).desc);

        final FieldNode focus = shadowed(node, FOCUS);
        assertNotNull(FOCUS + " is a @Shadow", annotationOf(focus, SHADOW_DESC));
        assertNotNull("the machine's field is final, so the shadow is too", annotationOf(focus, FINAL_DESC));

        final List<AbstractInsnNode> restore = body(node, RESTORE);
        assertEquals("the damage goes back through the stock setter", 1,
                countCalls(restore, "net/minecraft/item/ItemStack", "setItemDamage"));
        boolean size = false;
        for (AbstractInsnNode instruction : restore) {
            if (!(instruction instanceof FieldInsnNode)) continue;
            if ("stackSize".equals(((FieldInsnNode) instruction).name)) size = true;
        }
        assertTrue("and so does the stack size", size);
        assertEquals("nothing is remembered unless role 32 feeds the machine", 1,
                countCalls(body(node, REMEMBER), MIXIN, PERFECT));
    }

    /**
     * The gate asks two questions and no more: is one of the machine's beamline entries this mod's observer port, and is
     * that port's row switched on. The second half is what stops a block whose row was just turned off from granting free
     * masks during the ticks before the chamber's next structure check drops the port.
     */
    @Test
    public void thePerfectCollisionGateAsksTheObserverAndItsRoleSwitch() throws Exception {
        final List<AbstractInsnNode> code = body(mixin(), PERFECT);
        assertEquals("the port's own switch decides, so an off row wears masks again", 1,
                countCalls(code, "moze_intel/projecte/integration/gt/MTEHatchQuantumObserverPort", "functional"));
        boolean readsList = false;
        for (AbstractInsnNode instruction : code) {
            if (!(instruction instanceof FieldInsnNode)) continue;
            if (LIST.equals(((FieldInsnNode) instruction).name)) readsList = true;
        }
        assertTrue("the gate reads the machine's own beamline list", readsList);
    }
}
