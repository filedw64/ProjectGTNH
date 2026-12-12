package moze_intel.projecte.integration.ae2;

import appeng.api.config.Upgrades;
import appeng.helpers.DualityInterface;

public enum AETier {
    // id, multiplier, splits, parallel, queue, jobCap, instant, upgrade, pages, bytes, types, energy, generation,
    // returnPages
    DARK("dark", 1.5, 2, 64, 4096, 256, false, Upgrades.SUPERSPEED, 3, 1L << 30, 255, 1048576D, 1024D, 3),
    RED("red", 3, 4, 1024, 65536, 1024, false, Upgrades.SUPERLUMINALSPEED, 5, 32L << 30, 1023, 16777216D, 16384D, 5),
    GEM("gem", 5, 8, Integer.MAX_VALUE, Integer.MAX_VALUE, 1024, true, null, 10, 1L << 40, Integer.MAX_VALUE,
            2147483647D, 2147483647D, 0);

    public final String id;
    public final double multiplier;
    /** Declared concurrency ceiling, not an admission gate: nothing compares the job list against it, which is why
     *  Integer.MAX_VALUE is safe here. What actually limits work is the per-tick budget and the retained-job ceiling
     *  in TileParallelAssembler (TICK_BUDGET / ASSEMBLY_LINE_BUDGET and jobCap). */
    public final int parallel;
    /** Declared queue depth, and the admission gate of the metered tiers (acceptsPlans). jobCap is the real gate and
     *  is deliberately lower, so a base full of these tiles never turns 4096 or 65536 declared slots into live
     *  objects; the declared number is what the block advertises. Unused by an instant tier, whose acceptsPlans is
     *  unconditional, hence Integer.MAX_VALUE there. */
    public final int queue;
    /** Retained jobs ceiling, i.e. the output buffer guard: the real memory bound behind a queue of Integer.MAX_VALUE
     *  and the size the NBT tag is written under. It sits below queue on the metered tiers on purpose, so a declared
     *  depth of 4096 or 65536 never becomes 4096 or 65536 live Job objects. The assembly line sits at 1024 for the
     *  same reason on a different axis: it rarely retains anything, and 4096 retained outputs were worth ~2.4 MB of
     *  chunk tag against ~600 KB here. */
    public final int jobCap;
    /** True for the assembly line: a pushed pattern is delivered on the spot instead of accumulating 10 ticks. */
    public final boolean instant;
    /** The one card this tier installs, and the only card its slots accept (TileParallelAssembler's upgrade inventory
     *  tests it on every write): super speed on dark matter, superluminal speed on red matter, both priced by AE2's
     *  card table. Null on the assembly line, which finishes on push - a card there could only add cost, so it takes
     *  none. */
    public final Upgrades upgrade;
    public final int splits, pages, types;

    /** Slots in one return-area page: 695 DualityInterface:113 NUMBER_OF_STORAGE_SLOTS, i.e. the whole array :128
     *  allocates and :113 also caps the per-tick work loop at (695:760), so page 0 is the only page the interface
     *  itself pulls work from and every further page is pure buffer for the machines standing next to it. */
    public static final int RETURN_SLOTS_PER_PAGE = DualityInterface.NUMBER_OF_STORAGE_SLOTS;

    /** Return-area pages: 3 on dark matter, 5 on red matter, 0 for unlimited. Unlimited cannot be expressed as a slot
     *  count, so {@link #returnSlots()} answers 0 for it and the interface installs a network receiver instead. */
    public final int returnPages;
    public final long bytes;
    public final double energy, generation;

    AETier(String id, double multiplier, int splits, int parallel, int queue, int jobCap, boolean instant,
            Upgrades upgrade, int pages, long bytes, int types, double energy, double generation, int returnPages) {
        this.id = id;
        this.multiplier = multiplier;
        this.splits = splits;
        this.parallel = parallel;
        this.queue = queue;
        this.jobCap = jobCap;
        this.instant = instant;
        this.upgrade = upgrade;
        this.pages = pages;
        this.bytes = bytes;
        this.types = types;
        this.energy = energy;
        this.generation = generation;
        this.returnPages = returnPages;
    }

    /** True for the tier whose return area is the network itself rather than a slot array. */
    public boolean returnUnlimited() {
        return returnPages <= 0;
    }

    /** Return-area slots of a finite tier, or 0 when the area is unlimited. */
    public int returnSlots() {
        return returnUnlimited() ? 0 : returnPages * RETURN_SLOTS_PER_PAGE;
    }
}
