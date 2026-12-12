package moze_intel.projecte.gameObjs.items.tools;

/**
 * 星辰长弓（原"风暴弓"）。注册名仍是 {@code pe_storm_bow}，只换了显示名与机制，老存档里的物品不会失效。
 *
 * <h2>命中扫描，没有弹道</h2>
 * 蓄满力之后<b>不生成箭矢实体</b>：沿视线做一次射线检测，方块挡在哪就在哪截止，命中第一个活体直接结算伤害。
 * 所以"箭速无限快"这件事在实现上就是"根本没有飞行过程"——见 {@code PEBowBase#tryHitscan}。
 *
 * <h2>2 tick 蓄满、自动发射</h2>
 * {@link #getDrawTime()} 只要 2 tick，按住右键蓄满就自动打，不需要松手；命中之后计时重置，继续按住就是连射。
 * 空放（准心前面没有目标）不扣 EMC。
 *
 * <h2>伤害</h2>
 * 满蓄力单发伤害 = <b>红物质拳剑的基础攻击</b>（{@link PEToolBase#KATAR_BASE_ATTACK}，23 点），
 * 直接引用同一个常量，别处调整拳剑时这里会跟着走。拳剑的充能加成不参与：那是玩家自己按出来的临时状态，
 * 命中扫描没有对应的操作。
 */
public class StarlightBow extends PEBowBase
{
	public StarlightBow()
	{
		super("storm_bow");
	}

	@Override
	public float getVelocityMultiplier() { return 4.5F; }

	@Override
	public int getDrawTime() { return 2; }

	@Override
	public boolean ignoresGravity() { return true; }

	@Override
	public int getEmcCost() { return 4096; }

	@Override
	public int getHomingTier() { return 0; }

	@Override
	public String getSpecialKey() { return "pe.storm_bow.special"; }

	@Override
	public int getAbilityTier() { return 3; }

	@Override
	public int getOverlayColor() { return 0x2A4FC8; } // 星辰 #2A4FC8

	@Override
	public boolean isHitscan() { return true; }

	/** 满蓄力伤害对齐红物质拳剑的基础攻击。 */
	@Override
	public float getHitscanDamage() { return PEToolBase.KATAR_BASE_ATTACK; }
}
