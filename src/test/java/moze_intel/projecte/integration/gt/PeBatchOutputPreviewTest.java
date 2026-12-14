package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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
 * The batch summary on the machine panel: where the numbers come from, how they are rendered, and what stays untouched.
 *
 * <p><b>Why the summary is text and not the output arrays.</b> {@code MTEMultiBlockBaseGui:793-794} mirrors
 * {@code mOutputItems}/{@code mOutputFluids} to the client, but on the wide lane those two arrays must stay empty: the
 * products travel by ledger ({@code PeBigRecipeHelper.finish} -> {@code pe$acceptOutputs} -> {@code PeBatchOutputs}), and
 * a non-empty array would be delivered a second time by {@code MTEMultiBlockBase.runMachine:735-736}. So nothing here
 * fills them; the panel receives a string built from the settled ledger and appended where GregTech only synchronises
 * (the {@code RETURN} of {@code generateCurrentRecipeInfoString}). The claims pinned below are the conjunction of that:
 * the renderer, its limits, the one booking point, the untouched arrays, and the two language files.</p>
 *
 * <p><b>Amplified, not recipe.</b> The quantities on that line have to be what really lands in the hatch:
 * {@code PeBigRecipeHelper} builds the ledger as {@code perCopy * P} and amplifies it <em>in place</em> at
 * {@code :118}, so the object handed to {@code pe$acceptOutputs} at {@code :125} already holds the amplified totals.
 * GregTech's own panel reads {@code mOutputItems}, the pre-amplification recipe product - a machine showing 2.15G for a
 * batch that stores 98.70P is this file's reason to exist. The amounts are read as {@code BigInteger} out of the
 * ledger's {@code peAmount} row, never through {@code ItemStack.stackSize} or a {@code long}.</p>
 */
public class PeBatchOutputPreviewTest {

    /** {@code PeGtWideControllerMixin} - it declares {@code package moze_intel.projecte.mixins.ae2}; the file sits in {@code mixins/gt}. */
    private static final String MIXIN = "moze_intel.projecte.mixins.ae2.PeGtWideControllerMixin";
    private static final String HELPER = "moze_intel.projecte.integration.gt.PeBigRecipeHelper";
    /** The ordinary (single recipe) settlement; the file sits in {@code mixins/gt} and declares the same package. */
    private static final String SPECTRAL = "moze_intel.projecte.mixins.ae2.PeGtSpectralBatchMixin";
    private static final String ITEM_ARRAY = "[Lnet/minecraft/item/ItemStack;";
    private static final String FLUID_ARRAY = "[Lnet/minecraftforge/fluids/FluidStack;";
    private static final String MTEMULTIBLOCKBASE = "Lgregtech/api/metatileentity/implementations/MTEMultiBlockBase;";
    private static final String LEDGER = "Lmoze_intel/projecte/integration/gt/PeBatchOutputs;";
    private static final String SPECTRAL_RULE = "Lmoze_intel/projecte/integration/gt/PeSpectralRule;";

    private static final String MIXIN_DESC = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String INJECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String CALLBACK_RETURNABLE =
            "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;";
    private static final String CALLBACK_OWNER = "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";
    private static final String REDIRECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Redirect;";
    private static final String DEBUG_CONFIG = "moze_intel/projecte/integration/gt/GTHatchConfig";
    private static final String LOGGER = "moze_intel/projecte/utils/PELogger";

    private static final String LANG_KEY = "pe.big.output";
    private static final String EN_LANG = "assets/projecte/lang/en_US.lang";
    private static final String ZH_LANG = "assets/projecte/lang/zh_CN.lang";
    /** The one glyph the appended line adds beyond the two wordings; escaped so this source stays ASCII. */
    private static final String ELLIPSIS = "\u2026";
    /** The two wordings; both say the amounts are the settled, amplified ones. */
    private static final String EN_WORDING = "Produced (after amplification)";
    /** The Chinese wording, "actual output" - it says amplified, not recipe, in one word. */
    private static final String ZH_WORDING = "\u5b9e\u9645\u4ea7\u51fa";

    // ---------------------------------------------------------------- the numbers

    @Test
    public void narrowAmountsKeepEveryDigit() {
        assertEquals("0", PeWideController.pe$amount(BigInteger.ZERO));
        assertEquals("1", PeWideController.pe$amount(BigInteger.ONE));
        assertEquals("4096", PeWideController.pe$amount(new BigInteger("4096")));
        assertEquals("the last amount below the suffix range is still a plain integer", "9999",
                PeWideController.pe$amount(new BigInteger("9999")));
        assertEquals("null renders as zero rather than as an exception", "0",
                PeWideController.pe$amount(null));
    }

    /** A sign is not a magnitude: zero and a negative (which a settled row must never hold) keep every digit. */
    @Test
    public void zeroAndNegativesNeverTakeASuffix() {
        assertEquals("0", PeWideController.pe$amount(BigInteger.ZERO));
        assertEquals("-1", PeWideController.pe$amount(BigInteger.valueOf(-1)));
        assertEquals("-20000", PeWideController.pe$amount(new BigInteger("-20000")));
        assertEquals("a huge negative stays a plain integer too: no tier can state its sign",
                "-3200000000000000", PeWideController.pe$amount(new BigInteger("-3200000000000000")));
    }

    @Test
    public void wideAmountsCarryASuffixAndTwoDecimals() {
        // 10000 is the first amount the integer form cannot state compactly.
        assertEquals("10.00K", PeWideController.pe$amount(new BigInteger("10000")));
        // The saturated int a hand-rolled int would have printed; the real quantity is a BigInteger.
        assertEquals("2.15G", PeWideController.pe$amount(new BigInteger("2147483647")));
        assertEquals("3.20T", PeWideController.pe$amount(new BigInteger("3200000000000")));
        assertEquals("9.22E", PeWideController.pe$amount(new BigInteger("9223372036854775807")));
        // 9.9995M rounds inside its own tier: two digits in front of the point still share one suffix.
        assertEquals("10.00M", PeWideController.pe$amount(new BigInteger("9999500")));
        // Past Long.MAX_VALUE the ladder has no rung left, so the form falls back to scientific notation.
        assertEquals("1.00e30", PeWideController.pe$amount(BigInteger.TEN.pow(30)));
    }

    /**
     * The staircase: a rung holds 1 to 999.99 of its own unit, so 999.996 of a rung rounds to 1000.00 and has to move
     * up one. Left alone it would print {@code 1000.00K}, a quantity that rung cannot state.
     */
    @Test
    public void roundingAtTheTopOfARungMovesToTheNextSuffix() {
        assertEquals("999.99K", PeWideController.pe$amount(new BigInteger("999994")));
        assertEquals("999.996K carries into M", "1.00M", PeWideController.pe$amount(new BigInteger("999996")));
        assertEquals("1.00M", PeWideController.pe$amount(new BigInteger("999999")));
        assertEquals("1.00M", PeWideController.pe$amount(new BigInteger("1000000")));
        assertEquals("1.00G", PeWideController.pe$amount(new BigInteger("999996000")));
        assertEquals("1.00T", PeWideController.pe$amount(new BigInteger("999996000000")));
        assertEquals("1.00P", PeWideController.pe$amount(new BigInteger("999996000000000")));
        assertEquals("1.00E", PeWideController.pe$amount(new BigInteger("999996000000000000")));
    }

    /** The top rung ends at {@code Long.MAX_VALUE}; one past it the suffix form has no rung and science takes over. */
    @Test
    public void theLadderStopsAtLongMaxValue() {
        assertEquals("1.00E", PeWideController.pe$amount(BigInteger.TEN.pow(18)));
        assertEquals("9.22E", PeWideController.pe$amount(BigInteger.valueOf(Long.MAX_VALUE)));
        assertEquals("one past the top rung: scientific, two decimals",
                "9.22e18", PeWideController.pe$amount(BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE)));
        assertEquals("9.22e18", PeWideController.pe$amount(new BigInteger("9223372036854775808")));
        assertFalse("ten of a suffix is not a number this line may print",
                PeWideController.pe$amount(BigInteger.valueOf(Long.MAX_VALUE)).startsWith("10."));
    }

    /** The quantities never leave BigInteger/BigDecimal: a 53-bit double would drop the digits the line is about. */
    @Test
    public void theAmountIsNeverNarrowedToALongOrADouble() throws Exception {
        final List<AbstractInsnNode> body = code(read("moze_intel.projecte.integration.gt.PeWideController"),
                "pe$amount", "(Ljava/math/BigInteger;)Ljava/lang/String;");
        final List<String> narrowed = Arrays.asList("longValue", "longValueExact", "doubleValue",
                "doubleValueExact", "intValue", "intValueExact", "floatValue", "floatValueExact");
        for (AbstractInsnNode insn : body) {
            if (!(insn instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) insn;
            assertFalse("the amount must never be narrowed: " + call.owner + "." + call.name,
                    narrowed.contains(call.name));
        }
    }

    @Test
    public void aBatchThatStoresTrillionsRendersExactly() {
        // 2.1e9 per copy x 1e6 parallels x the 47x spectral bonus the ledger really holds, and the 21G-shown /
        // 3.2P-stored case a player reported. Both are computed from the amplified ledger rows, so both are exact.
        assertEquals("98.70P", PeWideController.pe$amount(new BigInteger("98700000000000000")));
        assertEquals("3.20P", PeWideController.pe$amount(new BigInteger("3200000000000000")));
        // What an int-only carrier could state about the same row: a saturation, not a quantity.
        assertEquals("2.15G", PeWideController.pe$amount(new BigInteger("2147483647")));
    }

    @Test
    public void oneRowIsANameAndItsExactQuantity() {
        assertEquals("Magnesium Ingot x 2.15G",
                PeWideController.pe$previewRow("Magnesium Ingot", new BigInteger("2147483647")));
        assertEquals("a nameless row stays printable", "? x 5", PeWideController.pe$previewRow(null, new BigInteger("5")));
        assertEquals("? x 5", PeWideController.pe$previewRow("", new BigInteger("5")));
    }

    // ---------------------------------------------------------------- the line

    @Test
    public void theLineNamesAtMostThreeRows() {
        final List<String> rows = Arrays.asList("a x 1", "b x 2", "c x 3");
        assertEquals("Produced: a x 1, b x 2, c x 3", PeWideController.pe$preview("Produced", rows));
        final List<String> four = Arrays.asList("a x 1", "b x 2", "c x 3", "d x 4");
        assertEquals("the fourth row is only counted", "Produced: a x 1, b x 2, c x 3" + ELLIPSIS + "(+1)",
                PeWideController.pe$preview("Produced", four));
        final List<String> many = new ArrayList<>();
        for (int i = 0; i < 10; i++) many.add("r" + i + " x 1");
        assertEquals("the overflow count names every row that is not shown", "Produced: r0 x 1, r1 x 1, r2 x 1"
                + ELLIPSIS + "(+7)", PeWideController.pe$preview("Produced", many));
        assertEquals("the cap is three, not three-ish", 3, PeWideController.PE_PREVIEW_ROWS);
    }

    @Test
    public void theLineStaysOneLineWithinTheCharacterCap() {
        final List<String> rows = new ArrayList<>();
        for (int i = 0; i < 6; i++) rows.add("VERY LONG MATERIAL NAME NUMBER " + i + " x 3.20T");
        final String line = PeWideController.pe$preview("Produced", rows);
        assertEquals("the cap is 120 characters", 120, PeWideController.PE_PREVIEW_CHARS);
        assertTrue("a long batch must be truncated, not wrapped: " + line.length(), line.length() <= 120);
        assertTrue("truncation is marked with an ellipsis", line.endsWith(ELLIPSIS));
        assertFalse("the panel appends one line", line.contains("\n") || line.contains("\r"));
    }

    @Test
    public void noSettledBatchMeansNothingIsAppended() {
        // This is the "no batch, bit-identical line" precondition on the rendering side: an empty answer, and the
        // handler that appends it returns before it touches the callback.
        assertEquals("", PeWideController.pe$preview("Produced", Collections.<String>emptyList()));
        assertEquals("", PeWideController.pe$preview("Produced", null));
        assertEquals("", PeWideController.pe$preview(null, Collections.<String>emptyList()));
    }

    // ---------------------------------------------------------------- the injection

    @Test
    public void theControllerIsPatchedAndRegistered() throws Exception {
        final AnnotationNode mixin = annotationOf(read(MIXIN), MIXIN_DESC);
        assertNotNull("the wide controller must carry @Mixin", mixin);
        assertEquals("it patches the multiblock base itself", Arrays.asList(MTEMULTIBLOCKBASE),
                types(mixin, "value"));
        assertEquals("a mod class has no SRG name to remap to", Boolean.FALSE, value(mixin, "remap"));
        assertTrue("a mixin the config never names is never applied",
                new AEMixinPlugin().getMixins().contains("PeGtWideControllerMixin"));
    }

    @Test
    public void theLineIsInjectedAtTheReturnOfTheRecipeInfoString() throws Exception {
        final ClassNode node = read(MIXIN);
        final MethodNode handler = method(node, "pe$showBatch", "(" + CALLBACK_RETURNABLE + ")V");
        assertNotNull("the handler must be pe$showBatch(CallbackInfoReturnable)", handler);
        assertEquals("an injected handler is private", Opcodes.ACC_PRIVATE, handler.access & Opcodes.ACC_PRIVATE);
        assertEquals("the injected method returns String, so the callback must be a CallbackInfoReturnable<String>",
                "(" + CALLBACK_RETURNABLE + ")V", handler.desc);
        final AnnotationNode inject = annotationOf(handler, INJECT_DESC);
        assertNotNull("pe$showBatch must be an @Inject handler", inject);
        assertEquals("the recipe line is what the panel mirrors", Arrays.asList("generateCurrentRecipeInfoString"),
                types(inject, "method"));
        assertEquals("the handler appends, so the injection must be cancellable", Boolean.TRUE,
                value(inject, "cancellable"));
        final Object at = first(value(inject, "at"));
        assertTrue("@Inject.at must be one @At", at instanceof AnnotationNode);
        assertEquals("appending happens after the host built its own line", "RETURN",
                value((AnnotationNode) at, "value"));
    }

    @Test
    public void nothingIsAppendedBeforeABatchIsKnown() throws Exception {
        // The untouched-line proof, read off the handler: the emptiness test on pe$lastBatchInfo comes first, its
        // branch returns, and only then is the callback's value read and replaced.
        final List<AbstractInsnNode> code = code(read(MIXIN), "pe$showBatch", "(" + CALLBACK_RETURNABLE + ")V");
        final int tested = indexOf(code, Opcodes.INVOKEVIRTUAL, "java/lang/String", "isEmpty");
        final int earlyReturn = indexOf(code, Opcodes.RETURN, null, null);
        final int replaced = indexOf(code, Opcodes.INVOKEVIRTUAL,
                "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable", "setReturnValue");
        final int read = indexOf(code, Opcodes.INVOKEVIRTUAL,
                "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable", "getReturnValue");
        assertTrue("the handler must test whether a batch is known", tested >= 0);
        assertTrue("the handler must return early when none is", earlyReturn > tested);
        assertTrue("only after that guard may the return value be read", read > earlyReturn);
        assertTrue("and only after that guard may it be replaced", replaced > read);
    }

    // ---------------------------------------------------------------- the tooltip

    /**
     * The same line on the crosshair: WAILA asks {@code getInfoData}, the one method
     * {@code bartworks/API/ITileAddsInformation} declares, so the appended line has to live at its {@code RETURN}.
     */
    @Test
    public void theSameLineIsInjectedIntoTheHoveringTooltip() throws Exception {
        final MethodNode handler = method(read(MIXIN), "pe$showBatchInWaila", "(" + CALLBACK_RETURNABLE + ")V");
        assertNotNull("the tooltip handler must be pe$showBatchInWaila(CallbackInfoReturnable)", handler);
        assertEquals("an injected handler is private", Opcodes.ACC_PRIVATE, handler.access & Opcodes.ACC_PRIVATE);
        final AnnotationNode inject = annotationOf(handler, INJECT_DESC);
        assertNotNull("pe$showBatchInWaila must be an @Inject handler", inject);
        assertEquals("the tooltip is exactly this method", Arrays.asList("getInfoData"), types(inject, "method"));
        assertEquals("the handler appends, so the injection must be cancellable", Boolean.TRUE,
                value(inject, "cancellable"));
        assertEquals("the hook must apply exactly once or fail loudly", Integer.valueOf(1), value(inject, "require"));
        final Object at = first(value(inject, "at"));
        assertTrue("@Inject.at must be one @At", at instanceof AnnotationNode);
        assertEquals("appending happens after the host built its own lines", "RETURN",
                value((AnnotationNode) at, "value"));
        for (MethodNode method : read(MIXIN).methods) {
            assertNull("@Redirect is not needed for an appended line: " + method.name,
                    annotationOf(method, REDIRECT_DESC));
        }
    }

    /**
     * The array the host answers with is not ours: it may be a shared or a cached instance. The line is appended by
     * handing back a copy one longer, and a {@code null} answer stays {@code null} instead of throwing.
     */
    @Test
    public void theTooltipLineIsANewArrayAndTheHostsOwnIsNeverTouched() throws Exception {
        final List<AbstractInsnNode> code = code(read(MIXIN), "pe$showBatchInWaila",
                "(" + CALLBACK_RETURNABLE + ")V");
        // javac emits IFNONNULL for an early "answer null back" return, and IFNULL for the inverted form.
        final int nullGuard = indexOfEither(code, Opcodes.IFNULL, Opcodes.IFNONNULL);
        final int copied = indexOf(code, Opcodes.INVOKESTATIC, "java/util/Arrays", "copyOf");
        final int appended = indexOf(code, Opcodes.AASTORE, null, null);
        final int replaced = indexOf(code, Opcodes.INVOKEVIRTUAL, CALLBACK_OWNER, "setReturnValue");
        assertTrue("a null answer is returned as null, so the guard precedes every use of it", nullGuard >= 0);
        assertTrue("the host's array is copied into a longer one", copied > nullGuard);
        assertTrue("the line is written into that copy", appended > copied);
        assertTrue("and the copy is what the host is handed back", replaced > appended);
        assertEquals("exactly one element is written, in the copy: the host's array is never grown or written",
                1, count(code, Opcodes.AASTORE));
    }

    @Test
    public void nothingIsAppendedToTheTooltipBeforeABatchIsKnown() throws Exception {
        final List<AbstractInsnNode> code = code(read(MIXIN), "pe$showBatchInWaila",
                "(" + CALLBACK_RETURNABLE + ")V");
        final int tested = indexOf(code, Opcodes.INVOKEVIRTUAL, "java/lang/String", "isEmpty");
        final int earlyReturn = indexOfReturnAfter(code, tested);
        final int replaced = indexOf(code, Opcodes.INVOKEVIRTUAL, CALLBACK_OWNER, "setReturnValue");
        assertTrue("the handler must test whether a batch is known", tested >= 0);
        assertTrue("the host's array goes back untouched when none is", earlyReturn > tested);
        assertTrue("setReturnValue is unreachable on that path", replaced > earlyReturn);
    }

    /**
     * One formatter for both channels: {@code pe$describe} renders the line once, and the panel's handler and the
     * tooltip's handler each append that field. Neither builds a line of its own.
     */
    @Test
    public void theTwoChannelsAppendTheOneRenderedLine() throws Exception {
        final ClassNode node = read(MIXIN);
        assertEquals("pe$preview is reached from pe$describe and from nowhere else", 1, callSites(node, "pe$preview"));
        assertTrue("pe$describe is that one call",
                indexOfCall(code(node, "pe$describe", "(" + LEDGER + ")Ljava/lang/String;"),
                        "moze_intel/projecte/integration/gt/PeWideController", "pe$preview") >= 0);
        for (String handler : new String[] { "pe$showBatch", "pe$showBatchInWaila" }) {
            assertTrue(handler + " must append the field pe$describe filled",
                    readsField(code(node, handler, "(" + CALLBACK_RETURNABLE + ")V"), "pe$lastBatchInfo"));
        }
        // The panel concatenates the host's recipe line with the appended one; the tooltip appends it alone, so a
        // string assembled there would be the second formatter this test rules out.
        assertFalse("pe$showBatchInWaila must not format a line of its own",
                formats(code(node, "pe$showBatchInWaila", "(" + CALLBACK_RETURNABLE + ")V")));
    }

    // ---------------------------------------------------------------- the diagnostics

    /**
     * What the two lines say, verbatim: the booking side names the path that booked a batch, the render side names the
     * channel that reached it. Both are single lines made of these fragments only.
     */
    @Test
    public void theTwoDiagnosticsCarryTheAgreedWording() throws Exception {
        final ClassNode node = read(MIXIN);
        assertEquals("the booking line, one line and one place", Arrays.asList("[PEOut] batch recorded: items=",
                " fluids=", " source=", " at="), fragments(node, "pe$logBatch", "(" + LEDGER + "Ljava/lang/String;)V"));
        assertEquals("the render line, one line and one place", Arrays.asList("[PEOut] batch preview: rows=",
                " chars=", " source=", " at="), fragments(node, "pe$logPreview", "(Ljava/lang/String;)V"));
        assertTrue("the wide lane names itself", constants(method(node, "pe$acceptOutputs", "(" + LEDGER
                + "Lmoze_intel/projecte/integration/gt/MTEHatchProjectEBase;Ljava/math/BigInteger;)V")).contains("big"));
        assertTrue("the ordinary settle names itself",
                constants(method(node, "pe$recordSettledOutputs", "(" + LEDGER + ")V")).contains("spectral"));
        assertTrue("the panel names itself", constants(method(node, "pe$showBatch",
                "(" + CALLBACK_RETURNABLE + ")V")).contains("gui"));
        assertTrue("the tooltip names itself", constants(method(node, "pe$showBatchInWaila",
                "(" + CALLBACK_RETURNABLE + ")V")).contains("waila"));
    }

    @Test
    public void theDiagnosticsAreSilentUnlessTheDebugSwitchIsOn() throws Exception {
        final ClassNode node = read(MIXIN);
        for (String name : new String[] { "pe$logBatch", "pe$logPreview" }) {
            final String desc = "pe$logBatch".equals(name) ? "(" + LEDGER + "Ljava/lang/String;)V"
                    : "(Ljava/lang/String;)V";
            final List<AbstractInsnNode> code = code(node, name, desc);
            final int asked = indexOf(code, Opcodes.INVOKESTATIC, DEBUG_CONFIG, "debug");
            final int earlyReturn = indexOfReturnAfter(code, asked);
            final int printed = indexOf(code, Opcodes.INVOKESTATIC, LOGGER, "logInfo");
            assertTrue(name + " must ask gt_hatch.cfg: debug first", asked >= 0);
            assertTrue(name + " must return before it builds a line", earlyReturn > asked);
            assertTrue(name + " prints only past that gate", printed > earlyReturn);
            assertTrue(name + " must not print through System.out", !writesSystemOut(code));
        }
    }

    /**
     * The render hooks are asked once per tick, so the line is printed at most once a second per channel - and the two
     * channels keep their own timestamps, or a panel left open would silence the tooltip.
     */
    @Test
    public void thePreviewLineIsThrottledToOnceASecondPerChannel() throws Exception {
        final ClassNode node = read(MIXIN);
        final List<AbstractInsnNode> code = code(node, "pe$logPreview", "(Ljava/lang/String;)V");
        final int clock = indexOf(code, Opcodes.INVOKESTATIC, "java/lang/System", "currentTimeMillis");
        final int compared = indexOfAfter(code, clock, Opcodes.LCMP);
        final int suppressed = indexOfReturnAfter(code, compared);
        final int printed = indexOf(code, Opcodes.INVOKESTATIC, LOGGER, "logInfo");
        assertTrue("the throttle reads the wall clock", clock > 0);
        assertTrue("and compares the elapsed interval", compared > clock);
        assertTrue("a render inside that interval prints nothing", suppressed > compared);
        assertTrue("the line is printed on the remaining path", printed > suppressed);
        assertTrue("the interval is one second", hasLongConstant(code, 1000L));
        final FieldNode panel = field(node, "pe$guiPreviewAt");
        final FieldNode tooltip = field(node, "pe$wailaPreviewAt");
        assertNotNull("the panel keeps its own timestamp", panel);
        assertNotNull("so does the tooltip", tooltip);
        assertEquals("a timestamp is a long", "J", panel.desc);
        assertTrue("the cap is per channel, not per machine", (panel.access & Opcodes.ACC_STATIC) != 0);
        assertTrue((tooltip.access & Opcodes.ACC_STATIC) != 0);
    }

    // ---------------------------------------------------------------- the data

    @Test
    public void nativeColumnOwnsThePreviewWithoutChangingTheProgressString() throws Exception {
        final ClassNode node = read(MIXIN);
        for (MethodNode candidate : node.methods) {
            assertNotEquals("fixed-height progress must remain native", "pe$showBatchOnProgress", candidate.name);
        }
        MethodNode widget = null;
        for (MethodNode candidate : node.methods) if (candidate.name.equals("pe$addBatchText")) widget = candidate;
        assertNotNull(widget);
        final AnnotationNode inject = annotationOf(widget, INJECT_DESC);
        assertNotNull(inject);
        boolean nativeColumn = false, wrappedWidth = false, noDuplicateSync = false;
        for (AbstractInsnNode instruction : widget.instructions.toArray()) {
            if (!(instruction instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) instruction;
            if (call.name.equals("widget")) nativeColumn = true;
            if (call.name.equals("setMaxWidth")) wrappedWidth = true;
            if (call.name.equals("setSynced")) noDuplicateSync = true;
        }
        assertTrue(nativeColumn && wrappedWidth && noDuplicateSync);
    }

    @Test
    public void theSummaryIsBookedWhereTheBatchIsBooked() throws Exception {
        final ClassNode node = read(MIXIN);
        final List<AbstractInsnNode> accept = code(node, "pe$acceptOutputs", "(" + LEDGER
                + "Lmoze_intel/projecte/integration/gt/MTEHatchProjectEBase;Ljava/math/BigInteger;)V");
        assertTrue("the settlement must book the panel's copy", indexOf(accept, Opcodes.INVOKEVIRTUAL, null,
                "pe$rememberBatch") >= 0 || indexOf(accept, Opcodes.INVOKESPECIAL, null, "pe$rememberBatch") >= 0);
        boolean takesMergedGoods = false;
        for (int i = 0; i < accept.size(); i++) {
            final AbstractInsnNode instruction = accept.get(i);
            if (instruction instanceof MethodInsnNode && ((MethodInsnNode) instruction).name.equals("pe$rememberBatch")) {
                final AbstractInsnNode argument = accept.get(i - 1);
                takesMergedGoods = argument instanceof FieldInsnNode
                    && ((FieldInsnNode) argument).name.equals("pe$goods");
            }
        }
        assertTrue("all lanes must be shown, not only the last settlement", takesMergedGoods);
        final List<AbstractInsnNode> remember = code(node, "pe$rememberBatch", "(" + LEDGER + ")V");
        assertTrue("the snapshot must be a copy, not the ledger delivery drains",
                indexOf(remember, Opcodes.INVOKEVIRTUAL, "moze_intel/projecte/integration/gt/PeBatchOutputs", "save") >= 0);
        assertTrue("and it is rebuilt through the pair the ledger itself persists with",
                indexOf(remember, Opcodes.INVOKESTATIC, "moze_intel/projecte/integration/gt/PeBatchOutputs", "load") >= 0);
        // The accessor the interface promises: empty until the first settlement, filled by the one above.
        assertNotNull("the read-only accessor must exist",
                method(read("moze_intel.projecte.integration.gt.PeWideController"), "pe$lastBatchOutputs",
                        "()" + LEDGER));
    }

    @Test
    public void theShownNumbersAreTheAmplifiedOnesNotTheRecipe() throws Exception {
        final ClassNode node = read(HELPER);
        final List<AbstractInsnNode> finish = code(node, "finish", "(Z)V");
        final int amplified = indexOf(finish, Opcodes.INVOKEVIRTUAL,
                "moze_intel/projecte/integration/gt/PeBatchOutputs", "amplify");
        assertTrue("the ledger must be amplified before it is committed", amplified >= 0);
        assertTrue("and the commit that books it comes after: the two earlier ones are the rollback branches",
                indexOfCall(finish.subList(amplified + 1, finish.size()),
                        "moze_intel/projecte/integration/gt/PePrepaidCharge", "finish") >= 0);
        assertEquals("amplify returns void: the object booked afterwards is the amplified one, in place",
                "(" + SPECTRAL_RULE + "J)V", ((MethodInsnNode) finish.get(amplified)).desc);
        // The booked ledger is the same type the summary reads, and no recipe array is anywhere near it.
        MethodNode booking = null;
        for (MethodNode method : node.methods) {
            if (method.name.equals("finish")) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn instanceof MethodInsnNode && "pe$acceptOutputs".equals(((MethodInsnNode) insn).name)) {
                    booking = method;
                }
            }
        }
        assertNotNull("the settlement must hand a ledger to the controller", booking);
        assertTrue("the booked object is the ledger the summary reads: " + booking.desc,
                booking.desc.contains("PeBatchOutputs"));
        for (AbstractInsnNode insn : code(node, booking.name, booking.desc)) {
            if (!(insn instanceof FieldInsnNode)) continue;
            final String name = ((FieldInsnNode) insn).name;
            assertFalse("the summary must never come from the recipe's own array", "mOutputItems".equals(name));
            assertFalse("the summary must never come from the recipe's own array", "mOutputFluids".equals(name));
        }
    }

    @Test
    public void theOrdinaryPathBooksBothCarriersOfEveryRow() throws Exception {
        final ClassNode node = read(SPECTRAL);
        final MethodNode record = method(node, "pe$recordSettled",
                "(" + ITEM_ARRAY + FLUID_ARRAY + LEDGER + ")V");
        assertNotNull("the ordinary settlement must build the batch's total somewhere", record);
        final List<AbstractInsnNode> book = code(node, record.name, record.desc);
        final int carried = indexOfCallDesc(book, "moze_intel/projecte/integration/gt/PeBatchOutputs", "add",
                "(" + ITEM_ARRAY + FLUID_ARRAY + ")V");
        final int queued = indexOfCallDesc(book, "moze_intel/projecte/integration/gt/PeBatchOutputs", "merge",
                "(" + LEDGER + ")V");
        final int handed = indexOfCall(book, "moze_intel/projecte/integration/gt/PeWideController",
                "pe$recordSettledOutputs");
        assertTrue("half one: what a stack carried", carried >= 0);
        assertTrue("half two: what only the exact output channel can carry", queued >= 0);
        assertTrue("a single ledger is handed to the controller", handed >= 0);
        // And it must be this settlement's own halves, not the machine's queue: the formula writes into a fresh
        // ledger, that ledger is merged into the queue, and only then does the panel copy see the sum.
        final List<AbstractInsnNode> settle = code(node, "pe$settleSpectral", "()V");
        final int formula = indexOfCall(settle, "moze_intel/projecte/integration/gt/PeSpectralOutputs", "items");
        final int formulaFluids = indexOfCall(settle, "moze_intel/projecte/integration/gt/PeSpectralOutputs",
                "fluids");
        final int queue = indexOfCall(settle, "moze_intel/projecte/integration/gt/PeSpectralLedger", "overflowFor");
        final int booked = indexOfCall(settle, null, "pe$recordSettled");
        assertTrue("the item array is settled before it is booked", formula >= 0 && formulaFluids > formula);
        assertTrue("the rows no stack could carry are this settlement's own before they are queued",
                queue > formulaFluids);
        assertTrue("and the panel copy is taken from the sum, last", booked > queue);
        // A machine without a spectral hatch has nothing to amplify, so the line must not appear at all.
        assertTrue("no rule, no bonus, nothing to show",
                indexOfCall(settle, "moze_intel/projecte/integration/gt/PeCelestialModules", "spectralRule") >= 0);
        assertTrue("the ordinary settlement must be patched at all",
                new AEMixinPlugin().getMixins().contains("PeGtSpectralBatchMixin"));
    }

    @Test
    public void itemsAreNamedBeforeFluids() throws Exception {
        final List<AbstractInsnNode> rows = code(read(MIXIN), "pe$rows", "(" + LEDGER + ")Ljava/util/List;");
        final int items = indexOfConstant(rows, "items");
        final int fluids = indexOfConstant(rows, "fluids");
        assertTrue("the ledger is read item-first", items >= 0 && fluids > items);
    }

    // ---------------------------------------------------------------- what must not change

    @Test
    public void theOutputArraysStayEmptyAndUnwritten() throws Exception {
        final ClassNode helper = read(HELPER);
        assertEmptyArray(helper, "getItemOutputs", "()[Lnet/minecraft/item/ItemStack;", "net/minecraft/item/ItemStack");
        assertEmptyArray(helper, "getFluidOutputs", "()[Lnet/minecraftforge/fluids/FluidStack;",
                "net/minecraftforge/fluids/FluidStack");
        // The double-delivery guard itself: neither the helper nor the controller may touch the two arrays GT mirrors.
        assertNoArrayWrite(helper);
        assertNoArrayWrite(read(MIXIN));
    }

    // ---------------------------------------------------------------- the words

    @Test
    public void oneLanguageKeyCarriesBothWordings() throws Exception {
        assertEquals("the key must exist with its own wording", EN_WORDING, entry(EN_LANG, LANG_KEY));
        assertEquals("and with a Chinese one of its own", ZH_WORDING, entry(ZH_LANG, LANG_KEY));
        assertEquals("the key must be defined once per file", 1, occurrences(EN_LANG, LANG_KEY));
        assertEquals("the key must be defined once per file", 1, occurrences(ZH_LANG, LANG_KEY));
        assertTrue("the handler must name that key, not a literal",
                constants(read(MIXIN)).contains(LANG_KEY));
    }

    // ---------------------------------------------------------------- helpers

    private static void assertEmptyArray(ClassNode node, String name, String desc, String element) {
        final List<AbstractInsnNode> code = code(node, name, desc);
        assertEquals(name + " must build a zero-length array", 3, code.size());
        assertEquals("no element may be created", Opcodes.ICONST_0, code.get(0).getOpcode());
        assertEquals(Opcodes.ANEWARRAY, code.get(1).getOpcode());
        assertEquals("the array type is the one GT copies into mOutputs", element, ((TypeInsnNode) code.get(1)).desc);
        assertEquals(Opcodes.ARETURN, code.get(2).getOpcode());
    }

    private static void assertNoArrayWrite(ClassNode node) {
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof FieldInsnNode)) continue;
                final String name = ((FieldInsnNode) insn).name;
                assertFalse(method.name + " must not write the array GT delivers",
                        insn.getOpcode() == Opcodes.PUTFIELD && "mOutputItems".equals(name));
                assertFalse(method.name + " must not write the array GT delivers",
                        insn.getOpcode() == Opcodes.PUTFIELD && "mOutputFluids".equals(name));
            }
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

    /** Where {@code owner.name} is called with exactly {@code desc}. */
    private static int indexOfCallDesc(List<AbstractInsnNode> code, String owner, String name, String desc) {
        for (int i = 0; i < code.size(); i++) {
            final AbstractInsnNode insn = code.get(i);
            if (!(insn instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) insn;
            if (owner.equals(call.owner) && name.equals(call.name) && desc.equals(call.desc)) return i;
        }
        return -1;
    }

    private static int indexOfConstant(List<AbstractInsnNode> code, String constant) {
        for (int i = 0; i < code.size(); i++) {
            final AbstractInsnNode insn = code.get(i);
            if (insn instanceof LdcInsnNode && constant.equals(((LdcInsnNode) insn).cst)) return i;
        }
        return -1;
    }

    private static List<String> constants(ClassNode node) {
        final List<String> constants = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn instanceof LdcInsnNode && ((LdcInsnNode) insn).cst instanceof String) {
                    constants.add((String) ((LdcInsnNode) insn).cst);
                }
            }
        }
        return constants;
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

    /** How many {@code KEY=} lines {@code path} holds, so a duplicated key cannot be added silently. */
    private static int occurrences(String path, String key) throws Exception {
        final InputStream in = loader().getResourceAsStream(path);
        assertNotNull(path + " must be on the test classpath", in);
        if (in == null) return 0;
        int found = 0;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith(key + "=")) found++;
            }
        }
        return found;
    }

    private static ClassLoader loader() {
        return PeBatchOutputPreviewTest.class.getClassLoader();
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
    private static List<String> fragments(ClassNode node, String name, String desc) {
        final List<String> fragments = new ArrayList<>();
        for (String constant : constants(method(node, name, desc))) {
            if (constant.startsWith("[PEOut]") || constant.startsWith(" ")) fragments.add(constant);
        }
        return fragments;
    }

    private static FieldNode field(ClassNode node, String name) {
        for (FieldNode field : node.fields) {
            if (name.equals(field.name)) return field;
        }
        return null;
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

    /** Whether the body reads the field {@code name} - the appended line, rather than a line of its own. */
    private static boolean readsField(List<AbstractInsnNode> code, String name) {
        for (AbstractInsnNode insn : code) {
            if (!(insn instanceof FieldInsnNode)) continue;
            if (name.equals(((FieldInsnNode) insn).name) && insn.getOpcode() == Opcodes.GETFIELD) return true;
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

    private static boolean hasLongConstant(List<AbstractInsnNode> code, long value) {
        for (AbstractInsnNode insn : code) {
            if (insn instanceof LdcInsnNode && Long.valueOf(value).equals(((LdcInsnNode) insn).cst)) return true;
        }
        return false;
    }

    private static int count(List<AbstractInsnNode> code, int opcode) {
        int found = 0;
        for (AbstractInsnNode insn : code) {
            if (insn.getOpcode() == opcode) found++;
        }
        return found;
    }

    /** Where the first instruction carrying one of the two opcodes sits, or -1 when the body has neither. */
    private static int indexOfEither(List<AbstractInsnNode> code, int first, int second) {
        for (int i = 0; i < code.size(); i++) {
            final int opcode = code.get(i).getOpcode();
            if (opcode == first || opcode == second) return i;
        }
        return -1;
    }

    /** Where the first instruction with {@code opcode} sits at or after {@code from}, or -1 when there is none. */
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
}
