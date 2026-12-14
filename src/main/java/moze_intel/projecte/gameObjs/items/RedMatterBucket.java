package moze_intel.projecte.gameObjs.items;

/**
 * 红物质桶：12 种流体 × 每种 25_600_000 mB。世界里零右键行为，只在机器与 AE2 流体终端里进出。
 */
public class RedMatterBucket extends FluidBucket
{
	public RedMatterBucket()
	{
		super("red_matter_bucket", 12, 25_600_000);
	}
}
