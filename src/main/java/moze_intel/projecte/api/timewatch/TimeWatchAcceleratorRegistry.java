package moze_intel.projecte.api.timewatch;

import net.minecraft.world.World;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Ordered registry of {@link ITimeWatchAccelerator}s. The first registered accelerator
 * that reports {@link ITimeWatchAccelerator#canAccelerate} wins; when none matches
 * {@link #find} returns null and the caller falls back to the generic tile replay.
 */
public final class TimeWatchAcceleratorRegistry {
	private static final List<ITimeWatchAccelerator> ACCELERATORS = new CopyOnWriteArrayList<>();

	private TimeWatchAcceleratorRegistry() {}

	public static void register(ITimeWatchAccelerator acc) {
		if (acc == null || ACCELERATORS.contains(acc)) return;

		ACCELERATORS.add(acc);
	}

	public static ITimeWatchAccelerator find(World world, int x, int y, int z) {
		if (world == null) return null;

		for (ITimeWatchAccelerator acc : ACCELERATORS) {
			try {
				if (acc.canAccelerate(world, x, y, z)) return acc;
			} catch (Exception | LinkageError e) {
				// 单个插件的加速器出错只跳过它自己，绝不让整轮加速失败
			}
		}

		return null;
	}
}
