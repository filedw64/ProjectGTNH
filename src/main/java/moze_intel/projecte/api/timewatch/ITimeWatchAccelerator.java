package moze_intel.projecte.api.timewatch;

import net.minecraft.world.World;

/**
 * Time Watch acceleration backend. Addons (for example an AE2 plugin) register an
 * implementation with {@link TimeWatchAcceleratorRegistry} to accelerate a bound block
 * in their own way instead of the generic tile replay.
 */
public interface ITimeWatchAccelerator {
	boolean canAccelerate(World world, int x, int y, int z);

	/**
	 * EU price of one injected virtual tick, paid out of the Watch's own charge.
	 * Returning 0 means the injection is free.
	 */
	long getCostPerTick(World world, int x, int y, int z);

	int accelerate(World world, int x, int y, int z, int times);

	String getId();
}
