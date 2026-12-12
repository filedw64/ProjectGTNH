package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class SecondSelfTest {
    @Test public void arbitrationKeepsTheSmallestCoordinates() {
        // Three blocks claim the same map. The middle one is listed first on purpose: the winner is decided by (x,y,z) and
        // not by the order the siblings were enumerated in, which is what keeps the serving block stable across structure
        // re-checks.
        final List<int[]> coords = Arrays.asList(new int[] { 10, 64, 10 }, new int[] { 2, 64, 90 },
            new int[] { 2, 64, 30 });
        final List<String> claims = Arrays.asList("assembler", "assembler", "assembler");
        assertEquals(2, PeSecondSelf.arbitrateIndex(coords, claims, "assembler"));
    }

    @Test public void arbitrationTieOnHigherCoordinateFallsThrough() {
        // Same x, so y is compared before z: 5/19/99 beats both 5/20 blocks, and the corner block holds another map so it is
        // not a rival at all here.
        final List<int[]> coords = Arrays.asList(new int[] { 5, 20, 7 }, new int[] { 5, 20, 3 },
            new int[] { 5, 19, 99 }, new int[] { 0, 0, 0 });
        final List<String> rivals = Arrays.asList("centrifuge", "centrifuge", "centrifuge", "lathe");
        assertEquals(2, PeSecondSelf.arbitrateIndex(coords, rivals, "centrifuge"));
        // A block that holds a claim alone wins wherever it stands - the coordinates only decide between rivals.
        final List<String> alone = Arrays.asList("centrifuge", "centrifuge", "centrifuge", "assembler");
        assertEquals(3, PeSecondSelf.arbitrateIndex(coords, alone, "assembler"));
        assertEquals(-1, PeSecondSelf.arbitrateIndex(coords, alone, "electrolyzer"));
    }

    @Test public void arbitrationWithoutAClaimAnswersNothing() {
        final List<int[]> coords = Arrays.asList(new int[] { 1, 1, 1 });
        final List<String> claims = Collections.singletonList("");
        assertEquals(-1, PeSecondSelf.arbitrateIndex(coords, claims, ""));
        assertEquals(-1, PeSecondSelf.arbitrateIndex(coords, claims, null));
        assertEquals(-1, PeSecondSelf.arbitrateIndex(Collections.emptyList(), Collections.emptyList(), "assembler"));
    }

    @Test public void selectableDropsTheCurrentClaim() {
        final List<String> all = Arrays.asList("assembler", "centrifuge", "electrolyzer");
        assertEquals(Arrays.asList("centrifuge", "electrolyzer"), PeSecondSelf.selectableNames(all, "assembler"));
        // An unclaimed block - and a claim the host no longer offers - is dropped by nobody.
        assertEquals(all, PeSecondSelf.selectableNames(all, ""));
        assertEquals(all, PeSecondSelf.selectableNames(all, "not_on_this_machine"));
        assertTrue(PeSecondSelf.selectableNames(null, "assembler").isEmpty());
    }

    @Test public void stepWrapsBothWays() {
        final List<String> names = Arrays.asList("assembler", "centrifuge", "electrolyzer");
        assertEquals("centrifuge", PeSecondSelf.step(names, "assembler", 1));
        assertEquals("assembler", PeSecondSelf.step(names, "electrolyzer", 1));
        assertEquals("electrolyzer", PeSecondSelf.step(names, "assembler", -1));
        // A claim the host does not list any more lands on an end rather than nowhere.
        assertEquals("assembler", PeSecondSelf.step(names, "gone", 1));
        assertEquals("electrolyzer", PeSecondSelf.step(names, "gone", -1));
        assertNull(PeSecondSelf.step(Collections.emptyList(), "assembler", 1));
    }

    @Test public void nextAvailableSkipsOccupiedModes() {
        final List<String> modes = Arrays.asList("washer", "simple_washer", "chemical_leach");
        assertEquals("simple_washer", PeSecondSelf.nextAvailable(
            modes, "", 1, Collections.singleton("washer")));
        assertEquals("chemical_leach", PeSecondSelf.nextAvailable(
            modes, "", -1, Collections.singleton("simple_washer")));
        assertNull(PeSecondSelf.nextAvailable(
            modes, "", 1, Arrays.asList("washer", "simple_washer", "chemical_leach")));
    }

    @Test public void nextAvailableAllowsLeavingOwnClaim() {
        final List<String> modes = Arrays.asList("washer", "simple_washer", "chemical_leach");
        assertEquals("chemical_leach", PeSecondSelf.nextAvailable(
            modes, "simple_washer", 1, Collections.singleton("simple_washer")));
        assertEquals("washer", PeSecondSelf.nextAvailable(
            modes, "simple_washer", -1, Collections.singleton("simple_washer")));
    }

    @Test public void claimedNamesDropsEmptyAndNullClaims() {
        assertEquals(Collections.singleton("washer"), PeSecondSelf.claimedNames(
            Arrays.asList("", null, "washer", "washer")));
    }
    @Test public void occupiedModesAndInvalidNamesCannotBeSelected() {
        assertNull(PeSecondSelf.nextAvailable(Arrays.asList("a", "b"), "a", 1, Arrays.asList("b")));
        assertEquals("c", PeSecondSelf.nextAvailable(Arrays.asList(null, "", "a", "b", "c"), "a", 1,
            Arrays.asList("b")));
        assertEquals("chemical_leach", PeSecondSelf.nextAvailable(Arrays.asList("washer", "chemical_leach"), "", 1,
            Arrays.asList("washer")));
    }

    @Test public void packetNamesHandleMissingAndEmptyEntries() {
        assertEquals(Arrays.asList("a", "b"), PeSecondSelf.splitNames("\na\n\nb\n", '\n'));
        assertTrue(PeSecondSelf.splitNames(null, '\n').isEmpty());
    }

    @Test public void optionalMergeBudgetHasBothTimeAndSearchBounds() {
        assertTrue(PeSecondSelf.withinSearchBudget(10L, 11L, 127));
        assertFalse(PeSecondSelf.withinSearchBudget(10L, 11L, 128));
        assertFalse(PeSecondSelf.withinSearchBudget(10L, 5_000_010L, 0));
        assertTrue(PeSecondSelf.withinSearchBudget(Long.MAX_VALUE - 2L, Long.MIN_VALUE + 2L, 0));
    }

    @Test public void directSelectionNeverAllocatesAnUnrequestedMode() {
        final List<String> all = Arrays.asList("washer", "simple", "chemical");
        assertTrue(PeSecondSelf.canSelect(all, "simple", "chemical", Arrays.asList("washer")));
        assertFalse(PeSecondSelf.canSelect(all, "simple", "washer", Arrays.asList("washer")));
        assertFalse(PeSecondSelf.canSelect(all, "simple", "simple", Collections.emptyList()));
        assertFalse(PeSecondSelf.canSelect(all, "simple", "unknown", Collections.emptyList()));
        assertFalse(PeSecondSelf.canSelect(all, "simple", null, Collections.emptyList()));
        assertTrue(PeSecondSelf.canSelect(null, null, "", null));
    }

    @Test public void resolveRejectsUnknownNames() {
        final List<String> all = Arrays.asList("assembler", "centrifuge");
        assertEquals("centrifuge", PeSecondSelf.resolveName(all, "centrifuge"));
        assertNull(PeSecondSelf.resolveName(all, "chemical_reactor"));
        assertNull(PeSecondSelf.resolveName(all, null));
        assertNull(PeSecondSelf.resolveName(all, ""));
    }
}
