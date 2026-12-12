package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.FieldInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.util.ParallelHelper;

/**
 * Which outputs a big parallel batch may pay, where that answer comes from, and what happens to a batch this mod declines.
 *
 * <p><b>The failure these pin.</b> {@link PeBigRecipeHelper} used to size its product ledger with
 * {@code controller.getItemOutputLimit()} / {@code getFluidOutputLimit()}, i.e. {@code Math.min(limit, recipe length)}.
 * Those two are {@code IVoidable}'s <em>voiding</em> rules - GregTech drops the outputs beyond them - but this path has no
 * voiding step, so the limit did not bound anything: it decided how many channels existed. A machine answering {@code 0}
 * then yields a ledger with no rows, which {@code hasItems()}/{@code hasFluids()} also report as false, so the role gate
 * at {@code PeBigRecipeHelper:45-50} passes too and the batch runs at full parallel to settle an empty ledger - no
 * exception, no log line, no products. The channels now come from {@code recipe.mOutputs} / {@code recipe.mFluidOutputs},
 * which is the same array the settlement pays from.</p>
 *
 * <p><b>Why the class bytes and not the class.</b> {@code GTRecipe} cannot be constructed in this JVM at all: its
 * instance initialiser reads {@code GTMod.proxy} ({@code GTRecipe.java:130}), so the first {@code new GTRecipe(...)}
 * throws {@code ExceptionInInitializerError} from {@code GTMod}'s own static init. A behavioural test of
 * {@code PeBigProducts} is therefore impossible here, and the two facts that make the loss impossible are read off the
 * helper instead - the same trade {@link CosmicEnergyPortBytecodeTest} and {@code ExactAEBytecodeTest} make. The claim
 * "a module with no output bus keeps its products" is the conjunction of the three assertions below: no machine limit is
 * consulted, the recipe's own arrays decide the channel count, and a settled batch is booked where the panel reads.</p>
 */
public class PeBigProductChannelsTest {

    private static ClassNode helper() throws Exception {
        final ClassNode node = new ClassNode();
        try (InputStream in = PeBigProductChannelsTest.class.getClassLoader()
            .getResourceAsStream("moze_intel/projecte/integration/gt/PeBigRecipeHelper.class")) {
            assertNotNull("PeBigRecipeHelper.class is not on the test classpath", in);
            new ClassReader(in).accept(node, 0);
        }
        return node;
    }

    private static MethodNode constructor(ClassNode node) {
        for (MethodNode method : node.methods) {
            if (method.name.equals("<init>")) return method;
        }
        fail(node.name + " declares no constructor");
        return null;
    }

    /**
     * The machine's slot count is not a channel count: nothing in the helper may ask for it.
     *
     * <p>This is the regression pin. With the old body this test fails, because the constructor called both accessors;
     * with the ledger built from the recipe it passes, and no later edit can quietly reintroduce a bound that turns a
     * whole batch into silence.</p>
     */
    @Test
    public void theMachineSlotLimitIsNeverConsulted() throws Exception {
        for (MethodNode method : helper().methods) {
            for (AbstractInsnNode instruction : method.instructions.toArray()) {
                if (!(instruction instanceof MethodInsnNode)) continue;
                final String called = ((MethodInsnNode) instruction).name;
                assertFalse("PeBigRecipeHelper." + method.name + " asks the machine for " + called
                    + ": that is a voiding rule, and this path has nothing to void into", called.equals("getItemOutputLimit")
                        || called.equals("getFluidOutputLimit"));
            }
        }
    }

    /** The recipe's own output arrays decide the channel count, and they decide it by their length. */
    @Test
    public void theRecipeLengthDecidesTheChannelCount() throws Exception {
        final MethodNode constructor = constructor(helper());
        assertLengthOf(constructor, "mOutputs");
        assertLengthOf(constructor, "mFluidOutputs");
    }

    private static void assertLengthOf(MethodNode constructor, String recipeField) {
        final AbstractInsnNode[] instructions = constructor.instructions.toArray();
        for (int i = 0; i < instructions.length; i++) {
            if (!(instructions[i] instanceof FieldInsnNode) || instructions[i].getOpcode() != Opcodes.GETFIELD) continue;
            if (!((FieldInsnNode) instructions[i]).name.equals(recipeField)) continue;
            for (int next = i + 1; next < instructions.length; next++) {
                final int opcode = instructions[next].getOpcode();
                if (opcode < 0) continue; // labels and line numbers, not code
                assertEquals("PeBigRecipeHelper reads recipe." + recipeField + " for its length", Opcodes.ARRAYLENGTH,
                    opcode);
                return;
            }
        }
        fail("PeBigRecipeHelper's constructor never reads recipe." + recipeField);
    }

    /**
     * A settled batch reaches the godforge module's statistics, through the one seam that knows what such a module is.
     *
     * <p>The module's own {@code onRecipeStart} cannot do it: {@code PeGtPrepaidProcessingMixin:117-122} zeroes
     * {@code calculatedEut} (the EU was withdrawn here) and this helper reports {@code currentParallel = 1}, so the panel
     * would read 0 EU and 1 recipe for a batch of any size.</p>
     */
    @Test
    public void aSettledBatchIsBookedIntoTheHostTallies() throws Exception {
        boolean found = false;
        for (MethodNode method : helper().methods) {
            for (AbstractInsnNode instruction : method.instructions.toArray()) {
                if (instruction instanceof MethodInsnNode && ((MethodInsnNode) instruction).name
                    .equals("pe$recordGodforgeTally")) found = true;
            }
        }
        assertTrue("PeBigRecipeHelper never books a settled batch into addToPowerTally/addToRecipeTally", found);
    }

    /**
     * The second promise of this change: declining a machine no longer stops it.
     *
     * <p>{@code PeUnsupportedBigHelper} was a helper whose entire body failed the recipe, so a machine that had been
     * running stopped the moment a block of this mod was installed in it. {@code pe$degrade} now hands back the object
     * GregTech itself built - the strongest statement available about the numbers it will compute, because they are the
     * native ones.</p>
     */
    @Test
    public void decliningReturnsTheNativeHelperInsteadOfStoppingTheMachine() {
        final ParallelHelper nativeHelper = new ParallelHelper();
        assertSame(nativeHelper, PeUnsupportedBigHelper.pe$degrade(nativeHelper, null, "policyGate"));
    }

    /**
     * The crash pin: both output getters answer an empty array instead of throwing.
     *
     * <p><b>What used to happen.</b> {@code ProcessingLogic.applyRecipe} reads both getters
     * ({@code ProcessingLogic.java:489-490}), and the base class throws there unless {@code calculateOutputs} is on
     * ({@code ParallelHelper.java:341-358}) - a flag nothing turns on for this wrapper, because the redirect that creates
     * it returns before the ten settings {@code ProcessingLogic.createParallelHelper} applies. One godforge recipe
     * check therefore ended in an {@code IllegalStateException} and left the module in an error state.</p>
     *
     * <p><b>Why the answer must be empty rather than the products.</b> Those arrays are delivered by GregTech itself -
     * copied to {@code mOutputItems} and paid through {@code addOutput} ({@code MTEMultiBlockBase.java:989-990},
     * {@code :735-748}) - while this helper has already paid the same batch into its own ledger
     * ({@code pe$acceptOutputs}). Anything non-empty here would deliver every product a second time, which is silent
     * doubling rather than a visible failure: hence a length assertion and not merely a no-throw one.</p>
     *
     * <p><b>How a getter is called without a constructor.</b> The real constructor consumes a
     * {@link PeBigHelperPolicy}, which only a {@code GTRecipe} can produce, and {@code GTRecipe}'s own initialiser reads
     * {@code GTMod.proxy} ({@code GTRecipe.java:130}) - constructing one throws {@code ExceptionInInitializerError} in
     * this JVM, the wall the other tests here go around by reading bytes. Allocating the instance without running the
     * constructor keeps this one behavioural: every inherited field keeps its default, which is the crash state itself
     * ({@code built == false}, {@code calculateOutputs == false}), and an inherited body would throw at that exact
     * point.</p>
     */
    @Test
    public void theOutputGettersAnswerEmptyInsteadOfThrowing() throws Exception {
        final Method items = PeBigRecipeHelper.class.getMethod("getItemOutputs");
        final Method fluids = PeBigRecipeHelper.class.getMethod("getFluidOutputs");
        assertSame("getItemOutputs must be answered by this helper, not inherited", PeBigRecipeHelper.class,
            items.getDeclaringClass());
        assertSame("getFluidOutputs must be answered by this helper, not inherited", PeBigRecipeHelper.class,
            fluids.getDeclaringClass());
        final Object helper = allocateWithoutConstructor(PeBigRecipeHelper.class);
        assertEquals("a big parallel batch must hand GregTech no items: the ledger already paid them", 0,
            ((ItemStack[]) items.invoke(helper)).length);
        assertEquals("a big parallel batch must hand GregTech no fluids: the ledger already paid them", 0,
            ((FluidStack[]) fluids.invoke(helper)).length);
    }

    /**
     * An instance whose constructor never ran and whose fields were never assigned.
     *
     * <p>{@code Unsafe} is reached by class name rather than by import on purpose: it is internal API, and what this
     * test needs from it is only the constructor that must not run.</p>
     */
    private static Object allocateWithoutConstructor(Class<?> type) throws Exception {
        final Class<?> unsafeType = Class.forName("sun.misc.Unsafe");
        final Field theUnsafe = unsafeType.getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        return unsafeType.getMethod("allocateInstance", Class.class)
            .invoke(theUnsafe.get(null), type);
    }
}
