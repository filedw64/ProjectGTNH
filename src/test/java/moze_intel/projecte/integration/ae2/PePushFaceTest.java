package moze_intel.projecte.integration.ae2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PePushFaceTest {

    @Test public void validAcceptsEveryForgeDirectionOrdinal() {
        assertTrue(PePushFace.valid(0)); // DOWN
        assertTrue(PePushFace.valid(5)); // EAST
        for (int face = 0; face < 6; face++) assertTrue("ordinal " + face, PePushFace.valid(face));
    }

    @Test public void validRejectsTheUnsetMarkerAndEverythingPastTheSixFaces() {
        assertFalse(PePushFace.valid(PePushFace.DEFAULT)); // -1
        assertFalse(PePushFace.valid(6)); // ForgeDirection.UNKNOWN
        assertFalse(PePushFace.valid(-2));
        assertFalse(PePushFace.valid(Integer.MIN_VALUE));
        assertFalse(PePushFace.valid(Integer.MAX_VALUE));
    }

    @Test public void resolveKeepsAStoredFace() {
        assertEquals(0, PePushFace.resolve(0, 3));
        assertEquals(5, PePushFace.resolve(5, 0));
    }

    @Test public void resolveFallsBackToTheMountOppositeWhenUnset() {
        assertEquals(3, PePushFace.resolve(PePushFace.DEFAULT, 3));
        assertEquals(0, PePushFace.resolve(PePushFace.DEFAULT, 0));
    }

    @Test public void resolveFallsBackToTheMountOppositeForAnOutOfRangeValue() {
        assertEquals(2, PePushFace.resolve(6, 2));
        assertEquals(4, PePushFace.resolve(-2, 4));
    }
}
