package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

import gregtech.api.util.GTRecipe;

/**
 * <b>"If four dishes really conflict, read them from the left."</b> The virtual-culture lookup used to return the union of
 * every dish that matched, so when two dishes each had a runnable recipe both were in the stream and GregTech's own order
 * decided which one ran - a dish in the first slot could run the fourth one's recipe. {@link PeBioVatHost#firstMatching}
 * is the rule that replaced it: candidates are scanned in {@code cultureCandidates} order and <b>the first candidate with a
 * match answers the whole search</b>; the later ones are not even queried.
 *
 * <p>Everything here is a fake query, so the two things that matter can be asserted directly: <b>which list came back</b> (by
 * identity, never a merge) and <b>how many times the query ran</b> (which is what "stopped at the first hit" means).</p>
 */
public class PeBioVatFirstMatchTest {

    /** The package the production classes and the two mixins this test reads live in. */
    private static final String SOURCE = "src/main/java/moze_intel/projecte/integration/gt/";

    /** A stand-in for any recipe; {@code firstMatching} only ever asks whether a result is empty. */
    private static final GTRecipe RECIPE = null;

    private static final Item DISH_ITEM = new Item();

    /** A dish stack; the culture is NBT in game, so the tests only need distinct stacks. */
    private static ItemStack dish() {
        return new ItemStack(DISH_ITEM, 1);
    }

    /** Records the cultures it was asked about and answers from a fixed table, one list per candidate. */
    private static final class Fake implements PeBioVatHost.CultureQuery {

        private final List<List<GTRecipe>> answers;

        private final List<ItemStack> asked = new ArrayList<>();

        private Fake(List<List<GTRecipe>> answers) {
            this.answers = answers;
        }

        @Override
        public List<GTRecipe> query(gregtech.api.recipe.RecipeMap<?> map, ItemStack culture) {
            asked.add(culture);
            final int index = asked.size() - 1;
            return index < answers.size() ? answers.get(index) : Collections.<GTRecipe>emptyList();
        }

        int calls() {
            return asked.size();
        }
    }

    private static List<GTRecipe> hit() {
        return Collections.singletonList(RECIPE);
    }

    private static List<GTRecipe> miss() {
        return Collections.<GTRecipe>emptyList();
    }

    /**
     * <b>The first candidate that hits answers, and the scan stops there.</b> Two calls for a hit in slot 2 is the whole
     * point: the third and fourth dishes are never queried, so they cannot influence the result and cost nothing.
     */
    @Test
    public void theScanStopsAtTheFirstCandidateThatHits() {
        final List<GTRecipe> second = hit();
        final Fake query = new Fake(Arrays.asList(miss(), second, hit(), hit()));
        final List<GTRecipe> answer = PeBioVatHost
            .firstMatching(null, new ItemStack[] { dish(), dish(), dish(), dish() }, query);
        assertSame("the second candidate's own list, not a copy and not a merge", second, answer);
        assertEquals("two lookups: the first missed, the second hit", 2, query.calls());
    }

    /**
     * <b>Two dishes with matches: the leftmost wins.</b> One lookup, and the answer is the first candidate's list - the
     * regression this rule exists for, because the union would have carried both.
     */
    @Test
    public void theLeftmostCandidateWinsWhenSeveralWouldMatch() {
        final List<GTRecipe> first = hit();
        final Fake query = new Fake(Arrays.asList(first, hit(), hit(), hit()));
        final List<GTRecipe> answer = PeBioVatHost
            .firstMatching(null, new ItemStack[] { dish(), dish(), dish(), dish() }, query);
        assertSame("the first candidate's own list", first, answer);
        assertEquals("and nothing behind it was queried", 1, query.calls());
    }

    /** Nothing matches anywhere: every candidate is asked once and the answer is empty (never null). */
    @Test
    public void nothingMatchingAsksEveryCandidateAndAnswersEmpty() {
        final Fake query = new Fake(Arrays.asList(miss(), miss(), miss(), miss()));
        final List<GTRecipe> answer = PeBioVatHost
            .firstMatching(null, new ItemStack[] { dish(), dish(), dish(), dish() }, query);
        assertNotNull("the answer is a list, not null", answer);
        assertTrue("and it is empty", answer.isEmpty());
        assertEquals("all four candidates were asked", 4, query.calls());
        assertTrue("no candidate array means no question", PeBioVatHost
            .firstMatching(null, null, query)
            .isEmpty());
        assertEquals("and the query was not called for it", 4, query.calls());
    }

    /** Within one candidate nothing is trimmed: three recipes from one dish are all returned, the same three. */
    @Test
    public void oneDishWithThreeRecipesKeepsAllThree() {
        final List<GTRecipe> three = Collections.nCopies(3, RECIPE);
        final Fake query = new Fake(Arrays.asList(three, hit()));
        final List<GTRecipe> answer = PeBioVatHost.firstMatching(null, new ItemStack[] { dish(), dish() }, query);
        assertSame("the very list the dish answered with", three, answer);
        assertEquals("all three recipes are kept - the priority is between candidates", 3, answer.size());
        assertEquals("and the next dish was not asked", 1, query.calls());
    }

    /**
     * <b>The controller's own slot is the last candidate, so it is the fallback.</b> With four dishes recorded but none of
     * them matching, the fifth lookup - the controller slot - is the one that answers; that is the native behaviour the rule
     * falls back to.
     *
     * <p><b>The candidate array is built by hand here, in the shape {@code cultureCandidates} produces</b> (dishes 0..3,
     * then the controller slot). It cannot be built by calling that method with non-null stacks in this JVM: its duplicate
     * test goes through {@code BWUtil.areStacksEqualOrNull} → {@code GTUtility.areStacksEqual}, which dereferences
     * {@code Items.feather} unconditionally ({@code GTUtility.java:1833-1835}) and that field is null without a running
     * game. The order itself is therefore pinned where it can be: the degenerate shape by
     * {@code PeBioVatHostTest#cultureCandidatesKeepsTheControllerSlotEvenWhenEmpty}, and the scanning order - which is what
     * this rule adds - by the tests above.</p>
     */
    @Test
    public void theControllerSlotIsTheLastResort() {
        final ItemStack controller = dish();
        final ItemStack[] candidates = { dish(), dish(), dish(), dish(), controller };
        final List<GTRecipe> fromController = hit();
        final Fake query = new Fake(Arrays.asList(miss(), miss(), miss(), miss(), fromController));
        final List<GTRecipe> answer = PeBioVatHost.firstMatching(null, candidates, query);
        assertSame("the controller slot answered", fromController, answer);
        assertEquals("all five were asked", 5, query.calls());
        assertSame("and the question was put to the controller's stack", controller, query.asked.get(4));
    }

    /**
     * <b>A block with fewer dishes than slots scans only what it has</b> - the candidate array is as long as
     * {@code cultureCandidates} made it, so a red matter block (no dishes at all) asks exactly once, about the controller
     * slot. This is the shape {@code cultureCandidates(null, controller)} returns and the reason {@link
     * PeBioVatHost#firstMatching} never assumes four dishes.
     */
    @Test
    public void aShorterCandidateArrayIsScannedAsItIs() {
        final ItemStack controller = dish();
        final List<GTRecipe> only = hit();
        final Fake query = new Fake(Collections.singletonList(only));
        final List<GTRecipe> answer = PeBioVatHost.firstMatching(null, new ItemStack[] { controller }, query);
        assertSame("the single candidate answered", only, answer);
        assertEquals("one lookup, not five", 1, query.calls());
    }

    /**
     * <b>The pattern path must not keep a recipe set that was cached for different dishes.</b> GT keys its per-pattern cache
     * by the pattern slot and stores the answer the pattern resolved to the first time it matched
     * ({@code ProcessingLogic:139-173}); it only drops that entry when the pattern changes, and a ghost dish lives on the
     * <em>block</em>, so nothing on the pattern ever changes. This is asserted on the source because the fix lives in a
     * GregTech MTE ({@code MTEHatchPatternInputPort}), which no test can instantiate.
     *
     * <p>The second half pins the other half of the same bug: the virtual-culture hook must not narrow itself to "both input
     * arrays are non-null". The native query accepts nulls ({@code FindRecipeQuery.items/fluids} are {@code @Nullable}) and
     * the pattern path legitimately hands it a pattern with no fluids, so that guard switched the whole feature off exactly
     * where it was needed.</p>
     */
    @Test
    public void thePatternRecipeCacheIsDroppedWhenTheDishesChange() {
        final String port = read(SOURCE + "MTEHatchPatternInputPort.java");
        assertTrue("the dish signature is kept", port.contains("pe$dishesSeen"));
        assertTrue("and compared on every walk", port.contains("pe$dropCachesIfDishesChanged()"));
        assertTrue("which drops GT's per-pattern entries", port.contains("pl.removeInventoryRecipeCache(slot)"));
        // The comparison runs inside inventories(), which is the one method GT calls per recipe check (GT :1040).
        final int inventories = port.indexOf("public Iterator<? extends IDualInputInventoryWithPattern> inventories()");
        assertTrue("inventories() must be the place", inventories > 0);
        final int call = port.indexOf("pe$dropCachesIfDishesChanged();", inventories);
        assertTrue("and the check must happen on that path", call > inventories);
        final String mixin = read("src/main/java/moze_intel/projecte/mixins/gt/PeGtBioVatValidationMixin.java");
        assertFalse(
            "the virtual-culture hook must not require non-null inputs - the pattern path passes null there",
            mixin.contains("if (this.inputItems == null || this.inputFluids == null) return;"));
    }

    /**
     * <b>The pattern path's parallel gate must be able to see the machine's own fluid hatches.</b> On that path GT sets
     * {@code inputFluids} from the pattern slot alone ({@code MTEMultiBlockBase:1056}) and then asks
     * {@code maxParallelCalculatedByInputs(1, inputFluids, inputItems) == 1} before accepting any cached recipe
     * ({@code ProcessingLogic:388-392}); a pattern that declares no fluid of its own - catalyst in the not-consumed slots,
     * water in a normal fluid hatch - made the gate compute zero and the machine answered {@code NO_RECIPE} forever.
     * {@code IDualInputHatch#getAllFluids} would have been the natural bridge and has <b>no call site</b> in GT at all, which
     * is why the fix has to sit in the slot's own answer.
     *
     * <p>Source-level for the same reason as its neighbours: the slot is an inner class of a GregTech MTE. What is pinned:
     * the fallback exists, it reads the controller's stored fluids (the live tank stacks, so consumption is still real), and
     * the pushed-fluid path is untouched.</p>
     */
    @Test
    public void theFluidGateSeesTheMachinesOwnHatches() {
        final String port = read(SOURCE + "MTEHatchPatternInputPort.java");
        assertTrue("the fallback must read the controller's fluids", port.contains("controller.getStoredFluids()"));
        assertTrue("through the block's host", port.contains("pe$host.pe$host()"));
        // Only the empty case takes the fallback: a pattern with its own pushed fluid keeps GT's own array untouched.
        final int fluidInputs = port.indexOf("public FluidStack[] getFluidInputs()");
        assertTrue("the slot's answer must exist", fluidInputs > 0);
        final int guard = port.indexOf("if (isFluidEmpty()) {", fluidInputs);
        assertTrue("the fallback is gated on the empty case", guard > fluidInputs);
        assertTrue("and the pushed array is still what a non-empty pattern answers",
            port.indexOf("return fluidInventory.toArray(new FluidStack[fluidInventory.size()]);", fluidInputs) > guard);
        // No copies: the live tank stacks are what GT lowers, so one round really costs its fluid.
        assertFalse("the fallback must not copy", port.contains("new FluidStack(fluid.getFluid()"));
    }

    /** The whole file as text, found from the project root with the same fallbacks the other source tests use. */
    private static String read(String path) {
        for (String root : Arrays.asList(".", "..", "../..")) {
            final java.io.File file = new java.io.File(root, path);
            if (!file.isFile()) continue;
            final StringBuilder text = new StringBuilder();
            java.io.BufferedReader reader = null;
            try {
                reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new java.io.FileInputStream(file), "UTF-8"));
                String line = reader.readLine();
                while (line != null) {
                    text.append(line)
                        .append('\n');
                    line = reader.readLine();
                }
            } catch (Exception e) {
                throw new AssertionError("cannot read " + file, e);
            } finally {
                if (reader != null) {
                    try {
                        reader.close();
                    } catch (Exception ignored) {
                        // The text is already in hand.
                    }
                }
            }
            return text.toString();
        }
        throw new AssertionError("file not found from any test root: " + path);
    }
}
