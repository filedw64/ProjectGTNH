package moze_intel.projecte.gameObjs.items;

/**
 * 桶中宇宙：36 种流体 × 每种 1_024_000_000 mB。世界里零右键行为，只在机器与 AE2 流体终端里进出。
 * <p>
 * 单种容量接近 int 上限的一半，所以账本里所有加法/乘都先转 long（见 {@code MultiFluidStorage}）。
 */
public class UniverseBucket extends FluidBucket
{
	public UniverseBucket()
	{
		super("universe_bucket", 36, 1_024_000_000);
	}
}
