package moze_intel.projecte.integration.ae2;

/**
 * Which face of the neighbour the Yuheng ME interface pushes pattern ingredients into.
 *
 * <p>Kept as plain ints on purpose: the stored value is a ForgeDirection ordinal, so the only interesting logic is
 * "is this one of the six real faces", and that has to be testable without a Minecraft runtime.</p>
 */
public final class PePushFace {

    /** The value an unset save carries: follow the face opposite the mount side, i.e. exactly AE2's own behaviour. */
    public static final int DEFAULT = -1;

    /** The six legal ForgeDirection ordinals (DOWN=0, UP=1, NORTH=2, SOUTH=3, WEST=4, EAST=5). */
    private static final int FACES = 6;

    /** True for one of the six real directions, false for {@link #DEFAULT} and for anything else out of range. */
    public static boolean valid(int face) {
        return face >= 0 && face < FACES;
    }

    /** The face to push through: {@code stored} when it names a real direction, {@code mountOpposite} otherwise. */
    public static int resolve(int stored, int mountOpposite) {
        return valid(stored) ? stored : mountOpposite;
    }

    private PePushFace() {}
}
