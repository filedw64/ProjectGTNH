package moze_intel.projecte.integration.ae2;

/**
 * The N carrier: how many recipes one {@code pushPattern} call is worth (batch folding).
 *
 * <p>Implemented by {@code InventoryCraftingMixin} (merged into {@link net.minecraft.inventory.InventoryCrafting}); the
 * only reader is the CPU side, which writes the value into the crafting table it is about to hand to a medium and reads
 * it straight back before passing it on. It lives here rather than beside the mixin because a mixin package may only
 * contain mixins: any other class in {@code moze_intel.projecte.mixins.ae2} that gets referenced at runtime is rejected
 * by Mixin with {@code IllegalClassLoadError}, which turns into a black screen on world load.
 *
 * <p>Reads must normalise: an untouched table (or one that never had the field merged in) means "one recipe".
 */
public interface CarryN {
    void pe$assemblerSize(long n);

    long pe$assemblerSize();
}
