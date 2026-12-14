package moze_intel.projecte.gameObjs.items.tools;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import org.junit.Test;

/**
 * 星辰长弓命中扫描的纯几何判定测试：射线×盒子求交（isRayHittingBox）+ 视线遮挡（isShotPathClear）。
 * 铁傀儡尺寸照原版：宽 1.4、高 2.9（中心在 1.45，所以"中心点 + 半径"的球判定漏头漏脚）。
 */
public class PeBowHitscanTest
{
	private static final double PADDING = 0.3D;
	private static final double GOLEM_WIDTH = 1.4D;
	private static final double GOLEM_HEIGHT = 2.9D;
	private static final double RANGE = 64.0D;
	/** 站立玩家的眼位。 */
	private static final Vec3 EYE = Vec3.createVectorHelper(0.0D, 1.62D, 0.0D);

	private static Vec3 look(double x, double y, double z)
	{
		return Vec3.createVectorHelper(x, y, z);
	}

	/** 站在地面（posY=0）的铁傀儡，水平中心 (centerX, centerZ)，按 PADDING 外扩——和 findHitscanTarget 一致。 */
	private static AxisAlignedBB golemBox(double centerX, double centerZ)
	{
		return AxisAlignedBB.getBoundingBox(
			centerX - GOLEM_WIDTH * 0.5D, 0.0D, centerZ - GOLEM_WIDTH * 0.5D,
			centerX + GOLEM_WIDTH * 0.5D, GOLEM_HEIGHT, centerZ + GOLEM_WIDTH * 0.5D)
			.expand(PADDING, PADDING, PADDING);
	}

	/** 从眼睛 (0, 1.62, 0) 指向世界坐标 (x, y, z) 的单位视线。 */
	private static Vec3 aimAt(double x, double y, double z)
	{
		final double dy = y - EYE.yCoord;
		final double len = Math.sqrt(x * x + dy * dy + z * z);
		return look(x / len, dy / len, z / len);
	}

	// ==================== 射线×盒子（isRayHittingBox） ====================

	@Test
	public void hitsBodyAimedAtTheCenter()
	{
		assertTrue(PEBowBase.isRayHittingBox(EYE, aimAt(0.0D, 1.45D, 6.0D), RANGE, golemBox(0.0D, 6.0D)));
	}

	@Test
	public void hitsFeetFarBelowTheCenter()
	{
		// 瞄脚（y=0.1）：中心在 1.45，旧的球判定垂直偏差约 1.31 > 容差 1.0，必判没瞄上
		assertTrue(PEBowBase.isRayHittingBox(EYE, aimAt(0.0D, 0.1D, 6.0D), RANGE, golemBox(0.0D, 6.0D)));
	}

	@Test
	public void hitsHeadFarAboveTheCenter()
	{
		// 瞄头（y=2.8）：垂直偏差约 1.33，旧的球判定同样打不中
		assertTrue(PEBowBase.isRayHittingBox(EYE, aimAt(0.0D, 2.8D, 6.0D), RANGE, golemBox(0.0D, 6.0D)));
	}

	@Test
	public void missesWhenAimedOneBlockToTheSide()
	{
		// 身体右侧 1 格：射线 x 恒为 0，外扩后的盒子左面在 x=1.0
		assertFalse(PEBowBase.isRayHittingBox(EYE, look(0.0D, 0.0D, 1.0D), RANGE, golemBox(2.0D, 6.0D)));
	}

	@Test
	public void lateralToleranceIsHalfWidthPlusPadding()
	{
		// 射线 x 恒为 0；半宽 0.7 + 余量 0.3 = 1.0 ⇒ 中心偏 0.95 命中、1.05 脱靶
		assertTrue(PEBowBase.isRayHittingBox(EYE, look(0.0D, 0.0D, 1.0D), RANGE, golemBox(0.95D, 6.0D)));
		assertFalse(PEBowBase.isRayHittingBox(EYE, look(0.0D, 0.0D, 1.0D), RANGE, golemBox(1.05D, 6.0D)));
	}

	@Test
	public void missesTargetBehindThePlayer()
	{
		assertFalse(PEBowBase.isRayHittingBox(EYE, look(0.0D, 0.0D, 1.0D), RANGE, golemBox(0.0D, -6.0D)));
	}

	@Test
	public void hitsWhenTheRayStartsInsideTheBox()
	{
		// 贴脸：眼睛已经在目标身体里
		assertTrue(PEBowBase.isRayHittingBox(Vec3.createVectorHelper(0.0D, 1.62D, 6.0D),
			look(0.0D, 0.0D, 1.0D), RANGE, golemBox(0.0D, 6.0D)));
	}

	@Test
	public void missesWhenOutOfRange()
	{
		// 目标在 6 格，射程只给 4 格
		assertFalse(PEBowBase.isRayHittingBox(EYE, aimAt(0.0D, 1.45D, 6.0D), 4.0D, golemBox(0.0D, 6.0D)));
	}

	// ==================== 视线遮挡（isShotPathClear） ====================

	private static MovingObjectPosition block(double hitX, double hitY, double hitZ)
	{
		return new MovingObjectPosition(0, 0, 0, 1, Vec3.createVectorHelper(hitX, hitY, hitZ));
	}

	@Test
	public void pathIsClearWithoutAnyBlockHit()
	{
		assertTrue(PEBowBase.isShotPathClear(null, 0.0D, 6.0D));
	}

	@Test
	public void eyeInsideBlockDoesNotBlockTheShot()
	{
		// 实机日志里的 block=0.00：眼位陷在方块里，射线在 0 格处就返回命中。
		// 这种命中绝不能否决目标，否则 29 个候选一箭都打不出去。
		assertTrue(PEBowBase.isShotPathClear(block(0.0D, 1.62D, 0.0D), 0.0D, 6.65D));
		assertTrue(PEBowBase.isShotPathClear(block(0.0D, 1.62D, 0.2D), 0.2D, 6.65D));
	}

	@Test
	public void wallBehindTheTargetDoesNotBlockTheShot()
	{
		// 目标 3 格、方块命中 5 格：墙在目标后面
		assertTrue(PEBowBase.isShotPathClear(block(0.0D, 1.62D, 5.0D), 5.0D, 3.0D));
		// 命中点就在目标身上（同格的方块）
		assertTrue(PEBowBase.isShotPathClear(block(0.0D, 1.62D, 3.0D), 3.0D, 3.0D));
	}

	@Test
	public void wallInFrontOfTheTargetBlocksTheShot()
	{
		// 1.5 格处就是墙，目标在 6 格
		assertFalse(PEBowBase.isShotPathClear(block(0.0D, 1.62D, 1.5D), 1.5D, 6.0D));
		// 正好差 1 格也算挡住（容差只有 0.5）
		assertFalse(PEBowBase.isShotPathClear(block(0.0D, 1.62D, 5.0D), 5.0D, 6.0D));
	}
}
