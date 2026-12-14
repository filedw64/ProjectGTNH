package moze_intel.projecte.gameObjs.tiles;

/**
 * UEGA（终极能量阵列）：{@link AEGUTile} 的 MK3 档特化。
 *
 * 继承而不复制，是被 PlayerEvents 钉死的：绑定动作整条链路都在
 * PlayerEvents.java:211 的 {@code tile instanceof AEGUTile aegu} 里，本轮的改动名额不含那个文件，
 * 所以只有让 UEGATile 真是 AEGUTile 的子类，UEGA 才能被绑上（见交付说明「为什么」）。
 *
 * 与 AEGU 的六处差异全部落在可覆写点上：收集器档次（只认 MK3）、产量（10,737,419 EMC/tick）、
 * 绑定上限（64）、缓冲量程（long）、缓冲 NBT 键。分配算法、GT 软依赖隔离层、
 * 三态贴图语义都直接复用父类，没有第二份实现。
 *
 * 本文件同样不许出现任何 gregtech 类型（GT 引用只在 AEGUTile$Api 里）。
 */
public class UEGATile extends AEGUTile
{
	/** UEGA 绑定上限 64：凝聚阵与 GT 机器共用同一份名额。 */
	public static final int UEGA_MAX_BINDINGS = 64;

	/**
	 * UEGA 的 EMC 缓冲上限：long 满量程。
	 * 用 Long.MAX_VALUE 本身而不是再减一截，是因为入账路径（AEGUTile#addToBuffer）先算
	 * room = cap - cur 再 min，不做 cur + add，cap 取满量程也不会溢出。
	 */
	public static final long UEGA_EMC_BUFFER_CAP = Long.MAX_VALUE;

	/**
	 * UEGA 的 EMC 缓冲：long 量程（AEGU 那口是 int32）。
	 * 字段私有、与父类的 int 字段同名不冲突（父类是 private，子类这个是另一个字段），
	 * 但**所有读写都必须走 {@link #getEmcBuffer()} / {@link #setEmcBuffer(long)}**——
	 * 父类的算法只认这两个虚方法，直写字段不会生效。
	 */
	private long emcBuffer = 0L;

	/** 只认 MK3（AEGU 认 MK1/MK2）。判定方式见 {@link AEGUTile#collectorTierBelow()}。 */
	@Override
	protected boolean acceptsCollectorTier(int tier)
	{
		return tier == 3;
	}

	/** MK3 档产量：10,737,419 EMC/tick ≈ 等效 1A UMV，见 {@link #EMC_PER_TICK_MK3}。 */
	@Override
	protected long productionPerTick()
	{
		return collectorTierBelow() == 3 ? EMC_PER_TICK_MK3 : 0L;
	}

	@Override
	protected int maxBindings()
	{
		return UEGA_MAX_BINDINGS;
	}

	@Override
	protected long bufferCap()
	{
		return UEGA_EMC_BUFFER_CAP;
	}

	@Override
	protected long getEmcBuffer()
	{
		return emcBuffer;
	}

	@Override
	protected void setEmcBuffer(long value)
	{
		emcBuffer = Math.max(0L, Math.min(UEGA_EMC_BUFFER_CAP, value));
	}

	/** 与 AEGU 的 "AEGUEmcBuffer" 分开，两种方块互换方块的旧档不会被对方当成自己的缓冲。 */
	@Override
	protected String emcBufferNbtKey()
	{
		return "UEGAEmcBuffer";
	}

	/** UEGA 的绑定/失败文案走 pe.uega.*，见 {@link AEGUTile#messagePrefix()}。 */
	@Override
	public String messagePrefix()
	{
		return "pe.uega";
	}
}
