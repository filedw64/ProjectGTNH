package moze_intel.projecte.integration.helpers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.Type;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.FieldInsnNode;
import org.spongepowered.asm.lib.tree.LdcInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;
import org.spongepowered.asm.lib.tree.TypeInsnNode;

/**
 * The Nutrition seam: the mod compiles against Nutrition 1.0.1 ({@code compileOnly}) but GTNH 2.8.4 ships
 * {@code nutrition-0.1.3.jar}, whose {@code ca.wescook.nutrition.api} package does not exist at all. A direct
 * {@code invokestatic} on {@code api.NutritionManager} therefore survives {@code compileJava}, survives startup and
 * survives {@code Loader.isModLoaded("nutrition")} - and then throws {@code NoClassDefFoundError} the first time a Body
 * or Life Stone feeds a player. That was the crash this seam was rewritten for.
 *
 * <p><b>Why bytes and not calls.</b> The test JVM has no Nutrition at all (the dependency is {@code compileOnly}), so
 * nothing here can be proven by invoking the helper. What decides whether the 0.1.3 runtime can load these classes is
 * where the reference physically lives: a method reference inside {@code NutritionHelper$Internal} is resolved when
 * that method executes, so it must sit behind a runtime probe and in a separate holder class that is never touched on
 * 0.1.3. The class files say exactly that, and a later "simplification" that inlines them would keep every other test
 * green while putting the crash back.</p>
 *
 * <p><b>What is not covered here.</b> That the reflective 0.1.3 path really adds nutrient values in a live world, and
 * that the 1.0.x path still behaves as before, are not testable without the game: both stay UNVERIFIED by this file.
 * The names the reflection looks up were checked against the real {@code nutrition-0.1.3.jar} with {@code javap}, and
 * that jar's class list (62 entries, no {@code api/}) is the authority for the split below.</p>
 */
public class NutritionHelperIsolationTest {

    private static final String PKG = "moze_intel/projecte/integration/helpers/";
    private static final String OUTER = "NutritionHelper";
    private static final String INTERNAL = "NutritionHelper$Internal";
    private static final String API_HOLDER = "NutritionHelper$Api";
    private static final String LEGACY_HOLDER = "NutritionHelper$Legacy";

    /** Nutrition 1.0.0+ only: the package the 0.1.3 runtime must never be asked to resolve. */
    private static final String API_PKG = "ca/wescook/nutrition/api/";
    private static final String API_MANAGER = API_PKG + "NutritionManager";
    private static final String API_MANAGER_DOTTED = "ca.wescook.nutrition.api.NutritionManager";

    /** Nutrition 0.1.3's data classes: reached by name only, never linked. */
    private static final String LEGACY_DATA_PKG = "ca/wescook/nutrition/data/";
    private static final String LEGACY_HANDLER_DOTTED = "ca.wescook.nutrition.data.PlayerDataHandler";
    private static final String LEGACY_MANAGER_DOTTED = "ca.wescook.nutrition.data.NutrientManager";

    /** Present in both generations with the same signature, so a direct call is safe either way. */
    private static final String SHARED_NUTRIENT_UTILS = "ca/wescook/nutrition/nutrients/NutrientUtils";
    private static final String SHARED_NUTRIENT_LIST = "ca/wescook/nutrition/nutrients/NutrientList";

    // ------------------------------------------------------------------ the two generations must not mix

    /**
     * The 1.0.1 reference is legal in exactly one place. If this ever fails, the 0.1.3 runtime resolves a class that
     * is not on its classpath and the Body/Life Stones crash the server on the first feed.
     */
    @Test
    public void theModernApiIsLinkedFromItsOwnHolderOnly() throws Exception {
        assertTrue("$Api must actually call " + API_MANAGER,
            typeRefs(API_HOLDER).contains(API_MANAGER));

        for (String name : new String[] { OUTER, INTERNAL, LEGACY_HOLDER }) {
            final List<String> refs = typeRefs(name);
            for (String ref : refs) {
                assertFalse(name + " must not link against " + API_PKG + " (found " + ref + ")",
                    ref.startsWith(API_PKG));
            }
        }
    }

    /**
     * The probe itself may mention the modern class, but only as a string handed to {@code Class.forName}: a string in
     * the constant pool is never resolved by the JVM.
     */
    @Test
    public void theInternalHolderOnlyKnowsTheModernApiAsAString() throws Exception {
        assertTrue("$Internal must probe the modern API by name", stringConstants(INTERNAL).contains(API_MANAGER_DOTTED));
        assertFalse("$Internal must not resolve the modern API as a type", typeRefs(INTERNAL).contains(API_MANAGER));
    }

    /**
     * 0.1.3 is reached through reflection, so the holder must carry the class names as strings and the method names it
     * looks up - and must not link against the data package, or the same failure moves one generation down.
     */
    @Test
    public void theLegacyHolderReachesTheDataPackageByNameOnly() throws Exception {
        final List<String> strings = stringConstants(LEGACY_HOLDER);
        assertTrue(strings.contains(LEGACY_HANDLER_DOTTED));
        assertTrue(strings.contains(LEGACY_MANAGER_DOTTED));
        assertTrue("the three reflective lookups must keep their names", strings.contains("getForPlayer")
            && strings.contains("setForPlayer") && strings.contains("add"));

        for (String ref : typeRefs(LEGACY_HOLDER)) {
            assertFalse("$Legacy must not link against " + LEGACY_DATA_PKG + " (found " + ref + ")",
                ref.startsWith(LEGACY_DATA_PKG));
        }
    }

    /**
     * Only the two classes that exist in both generations may be called directly, and the outer class must stay free of
     * every Nutrition type: it is the one that loads even when the mod is absent (see the nested-class rule at the top
     * of {@code NutritionHelper}).
     */
    @Test
    public void onlySharedGenerationClassesAreCalledDirectly() throws Exception {
        assertTrue(typeRefs(INTERNAL).contains(SHARED_NUTRIENT_UTILS));
        assertTrue(typeRefs(LEGACY_HOLDER).contains(SHARED_NUTRIENT_LIST));

        for (String ref : typeRefs(OUTER)) {
            assertFalse(OUTER + " must stay free of Nutrition types (found " + ref + ")",
                ref.startsWith("ca/wescook/nutrition/"));
        }
    }

    // ------------------------------------------------------------------ helpers

    private static ClassNode read(String simpleName) throws Exception {
        final ClassNode node = new ClassNode();
        try (InputStream in = NutritionHelperIsolationTest.class.getClassLoader()
            .getResourceAsStream(PKG + simpleName + ".class")) {
            assertNotNull(simpleName + ".class is not on the test classpath", in);
            new ClassReader(in).accept(node, 0);
        }
        return node;
    }

    /** Every type this class can be asked to resolve: hierarchy, members and instruction operands. */
    private static List<String> typeRefs(String simpleName) throws Exception {
        final ClassNode node = read(simpleName);
        final List<String> refs = new ArrayList<>();
        if (node.superName != null) refs.add(node.superName);
        refs.addAll(node.interfaces);
        for (org.spongepowered.asm.lib.tree.FieldNode field : node.fields) {
            refs.addAll(typeRefsInDescriptor(field.desc));
        }
        for (MethodNode method : node.methods) {
            refs.addAll(typeRefsInDescriptor(method.desc));
            for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode) {
                    refs.add(((MethodInsnNode) insn).owner);
                } else if (insn instanceof FieldInsnNode) {
                    refs.add(((FieldInsnNode) insn).owner);
                } else if (insn instanceof TypeInsnNode) {
                    refs.add(((TypeInsnNode) insn).desc);
                } else if (insn instanceof LdcInsnNode && ((LdcInsnNode) insn).cst instanceof Type) {
                    refs.add(((Type) ((LdcInsnNode) insn).cst).getInternalName());
                }
            }
        }
        return refs;
    }

    /** Dotted names are irrelevant here; descriptors carry {@code L...;} names, which is what the JVM resolves. */
    private static List<String> typeRefsInDescriptor(String desc) {
        final List<String> refs = new ArrayList<>();
        int i = 0;
        while (i < desc.length()) {
            if (desc.charAt(i) == 'L') {
                final int end = desc.indexOf(';', i);
                if (end < 0) break;
                refs.add(desc.substring(i + 1, end));
                i = end + 1;
            } else {
                i++;
            }
        }
        return refs;
    }

    private static List<String> stringConstants(String simpleName) throws Exception {
        final List<String> strings = new ArrayList<>();
        for (MethodNode method : read(simpleName).methods) {
            for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof LdcInsnNode && ((LdcInsnNode) insn).cst instanceof String) {
                    strings.add((String) ((LdcInsnNode) insn).cst);
                }
            }
        }
        return strings;
    }
}
