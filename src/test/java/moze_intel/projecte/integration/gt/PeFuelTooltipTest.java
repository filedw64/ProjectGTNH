package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.tree.AnnotationNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.FieldNode;
import org.spongepowered.asm.lib.tree.MethodNode;

import moze_intel.projecte.mixins.ae2.AEMixinPlugin;

/**
 * The auxiliary-fuel tooltip row: {@code PeGtFuelTooltipMixin} (GregTech's diesel engine) and
 * {@code PeGtFuelTooltipMixinEm} (GoodGenerator's universal chemical fuel engine and large naquadah reactor).
 *
 * <p>The rule the line states is the one {@code UniversalChemicalFuelEnginePromoterTest} already pins: with {@code x} the
 * fuel a cycle burns, dark matter multiplies by {@code ln x}, red matter by {@code cbrt x}, and each pays {@code x}
 * litres. What is checked here is the delivery of that rule to the player, not the rule again:</p>
 * <ul>
 * <li>both classes exist and are registered in {@code AEMixinPlugin.getMixins()} - a mixin the config never names is
 * never applied, and the failure is silent;</li>
 * <li>{@code @Mixin} names the two tooltip bases with {@code remap = false}, and the injected method is
 * {@code getPrimaryDescription} at {@code RETURN} with a {@code CallbackInfoReturnable} - the callback type has to match
 * the host method's {@code String[]} return, and a mismatch is a crash at class load, not a compile error;</li>
 * <li>the line comes from one language key, present with a wording of its own in both {@code en_US.lang} and
 * {@code zh_CN.lang}, and named by the same constant in both mixins - three machines, one wording;</li>
 * <li>appending produces a new array: the host hands out the very array it cached, so a handler that appended in place
 * would add one line per tooltip render.</li>
 * </ul>
 *
 * <p>The mixins are read as bytecode wherever the check is about an annotation: that is the form Mixin itself reads
 * before it applies a class, and it needs no host class to be loaded just to look at one.</p>
 */
public class PeFuelTooltipTest {

    /** Package of the single loaded config; both files sit in {@code mixins/gt} but declare this one. */
    private static final String MIXIN_PACKAGE = "moze_intel.projecte.mixins.ae2.";

    private static final String DIESEL_MIXIN = "PeGtFuelTooltipMixin";
    private static final String FUEL_MIXIN = "PeGtFuelTooltipMixinEm";

    private static final String MIXIN_DESC = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String INJECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String AT_DESC = "Lorg/spongepowered/asm/mixin/injection/At;";
    private static final String CALLBACK_RETURNABLE =
            "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;";

    /** {@code MTETooltipMultiBlockBase}, the base GregTech's diesel engine gets its tooltip from. */
    private static final String DIESEL_TARGET = "Lgregtech/api/metatileentity/implementations/MTETooltipMultiBlockBase;";
    /** {@code MTETooltipMultiBlockBaseEM}, the base the two GoodGenerator machines share. */
    private static final String FUEL_TARGET = "Lgoodgenerator/blocks/tileEntity/base/MTETooltipMultiBlockBaseEM;";

    private static final String KEY_FIELD = "PE_FUEL_TOOLTIP_KEY";
    private static final String LANG_KEY = "pe.fuel.tooltip1";
    private static final String EN_LANG = "assets/projecte/lang/en_US.lang";
    private static final String ZH_LANG = "assets/projecte/lang/zh_CN.lang";

    @Test
    public void bothMixinsAreRegisteredInTheConfigPlugin() {
        final List<String> registered = new AEMixinPlugin().getMixins();
        assertTrue(DIESEL_MIXIN + " must be registered, or GT's tooltip base is never patched",
                registered.contains(DIESEL_MIXIN));
        assertTrue(FUEL_MIXIN + " must be registered, or the two GoodGenerator machines are never patched",
                registered.contains(FUEL_MIXIN));
    }

    @Test
    public void theMixinsNameTheirHostWithRemapOff() throws Exception {
        // remap = false on the class: a mod class of GT or GoodGenerator has no SRG name to remap to.
        assertMixinAnnotation(DIESEL_MIXIN, DIESEL_TARGET);
        assertMixinAnnotation(FUEL_MIXIN, FUEL_TARGET);
    }

    @Test
    public void bothMixinsInjectAtTheReturnOfThePrimaryDescription() throws Exception {
        assertInjection(DIESEL_MIXIN);
        assertInjection(FUEL_MIXIN);
    }

    @Test
    public void oneLanguageKeyCarriesBothWordings() throws Exception {
        final String english = entry(EN_LANG, LANG_KEY);
        final String chinese = entry(ZH_LANG, LANG_KEY);
        assertNotNull("en_US.lang must define " + LANG_KEY, english);
        assertNotNull("zh_CN.lang must define " + LANG_KEY, chinese);
        assertFalse("the two wordings must be different languages", english.equals(chinese));
        // The same constant in both mixins is what keeps the three machines on one wording.
        assertEquals("the diesel engine must use the shared key", LANG_KEY, constant(DIESEL_MIXIN, KEY_FIELD));
        assertEquals("the GoodGenerator machines must use the shared key", LANG_KEY, constant(FUEL_MIXIN, KEY_FIELD));
    }

    @Test
    public void appendingNeverTouchesTheArrayTheHostCached() throws Exception {
        final String[] host = { "Default: Produces 2048EU/t at 100% fuel efficiency" };
        final String[] appended = withFuelLine(DIESEL_MIXIN, host, "the line");
        assertEquals("the host's list must grow by exactly one line", 2, appended.length);
        assertEquals("the host's own lines must keep their order", host[0], appended[0]);
        assertEquals("the line goes last, inside the information block", "the line", appended[1]);
        assertEquals("the array handed to the host must not be modified", 1, host.length);
        // A second render of the same tooltip must not produce a second line.
        assertEquals("appending is repeatable", 2, withFuelLine(DIESEL_MIXIN, host, "the line").length);
        assertNotNull("a null list is answered with the single line", withFuelLine(DIESEL_MIXIN, null, "the line"));
        assertEquals(1, withFuelLine(DIESEL_MIXIN, null, "the line").length);
    }

    /** {@code @Mixin(value = target, remap = false)} on {@code mixin}. */
    private static void assertMixinAnnotation(String mixin, String target) throws Exception {
        final AnnotationNode annotation = annotationOf(read(MIXIN_PACKAGE + mixin), MIXIN_DESC);
        assertNotNull(mixin + " must carry @Mixin", annotation);
        assertEquals(mixin + " must name its host", Arrays.asList(target), types(annotation, "value"));
        assertEquals(mixin + " must not remap a mod class", Boolean.FALSE, value(annotation, "remap"));
    }

    /** The one {@code @Inject} handler of {@code mixin}, and the host method it targets. */
    private static void assertInjection(String mixin) throws Exception {
        final ClassNode node = read(MIXIN_PACKAGE + mixin);
        MethodNode handler = null;
        AnnotationNode inject = null;
        int found = 0;
        for (MethodNode method : node.methods) {
            final AnnotationNode candidate = annotationOf(method, INJECT_DESC);
            if (candidate == null) continue;
            handler = method;
            inject = candidate;
            found++;
        }
        assertEquals(mixin + " must carry exactly one injection", 1, found);
        assertNotNull(mixin + " must inject somewhere", handler);
        assertEquals(mixin + " must inject at the method that hands out the list",
                Arrays.asList("getPrimaryDescription"), types(inject, "method"));
        // @Inject.at() is an array of @At: the one instruction this handler asks for is the single element of it.
        final Object at = first(value(inject, "at"));
        assertTrue(mixin + " must point at an instruction", at instanceof AnnotationNode);
        assertEquals(mixin + " must append after the host built its list", "RETURN",
                value((AnnotationNode) at, "value"));
        // getPrimaryDescription answers String[], so the callback has to be a CallbackInfoReturnable; a plain
        // CallbackInfo here would have nothing to append to and no way to return the extended array.
        assertEquals(mixin + " must take a returning callback and answer nothing", "(" + CALLBACK_RETURNABLE + ")V",
                handler.desc);
    }

    /** {@code pe$withFuelLine}, the appending rule both mixins carry. */
    private static String[] withFuelLine(String mixin, String[] lines, String line) throws Exception {
        final Class<?> owner = Class.forName(MIXIN_PACKAGE + mixin);
        final Method method = owner.getDeclaredMethod("pe$withFuelLine", String[].class, String.class);
        method.setAccessible(true);
        return (String[]) method.invoke(null, lines, line);
    }

    /** The {@code private static final String} {@code field} of {@code mixin}. */
    private static String constant(String mixin, String field) throws Exception {
        for (FieldNode node : read(MIXIN_PACKAGE + mixin).fields) {
            if (field.equals(node.name)) return String.valueOf(node.value);
        }
        fail(mixin + " must declare " + field);
        return null;
    }

    /** The value of {@code key} in the {@code KEY=value} line of {@code path}, or null when the file has no such line. */
    private static String entry(String path, String key) throws Exception {
        final InputStream in = loader().getResourceAsStream(path);
        assertNotNull(path + " must be on the test classpath", in);
        if (in == null) return null;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith(key + "=")) return line.substring(key.length() + 1);
            }
        }
        return null;
    }

    private static ClassLoader loader() {
        return PeFuelTooltipTest.class.getClassLoader();
    }

    /** The class file of {@code name}, read without loading the class: no host class is needed to inspect an annotation. */
    private static ClassNode read(String name) throws Exception {
        final InputStream in = loader().getResourceAsStream(name.replace('.', '/') + ".class");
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

    private static AnnotationNode annotationOf(ClassNode node, String desc) {
        return find(node.invisibleAnnotations, node.visibleAnnotations, desc);
    }

    private static AnnotationNode annotationOf(MethodNode node, String desc) {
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
