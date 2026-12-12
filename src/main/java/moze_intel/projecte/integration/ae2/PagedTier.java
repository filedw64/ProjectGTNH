package moze_intel.projecte.integration.ae2;

/**
 * Marks an interface host (block or part) whose pattern storage spans a tier-sized number of pages.
 * The AE2 side reads it from the DualityInterface mixin, so it must stay free of AE2-only members.
 */
public interface PagedTier {
    /** Number of 9x4 pattern pages this host provides. */
    int pe$pages();
}
