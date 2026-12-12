package moze_intel.projecte.events;

import moze_intel.projecte.utils.GemCruiseMotion;

/** 按实际水平位移保持音爆防抖，并平滑混合原版世界视角和巡航最大视角。 */
final class GemCruiseSpeed
{
	static final double BOOM_SPEED = 2.0D;
	static final double REMOTE_BOOM_SPEED = 1.65D;
	static final double REARM_SPEED = 1.4D;
	private static final int REARM_TICKS = 3;
	// The client can advance through multiple server ticks in one coalesced snapshot.
	private static final double MAX_SAMPLE_DISTANCE = 4.0D * GemCruiseMotion.MAX_FORWARD_SPEED + 2.0D;
	private static final double FOV_START = 0.7D;
	// At large coordinates, subtracting successive positions can fall just short of the cap.
	private static final double FOV_FULL = GemCruiseMotion.MAX_FORWARD_SPEED - 0.01D;
	private static final float MAX_FOV = 178.0F;
	private static final float FOV_SNAP_EPSILON = 0.001F;
	private static final int FOV_SAMPLE_TICKS = 3;

	private final double[] recentSpeeds = new double[FOV_SAMPLE_TICKS];
	private int nextSpeedSample;
	private int fastTicks;
	private int slowTicks;
	private boolean triggered;
	private float previousFovBlend;
	private float fovBlend;

	/** 远端有三 tick 位置插值，要求四个连续采样，避免单次位置修正触发音爆。 */
	boolean tick(double horizontalSpeed, boolean remote)
	{
		if (!remote)
		{
			// A delayed snapshot can advance several ticks at once. Use the travelled distance
			// across a short window so the projection follows speed instead of packet cadence.
			recentSpeeds[nextSpeedSample] = horizontalSpeed;
			nextSpeedSample = (nextSpeedSample + 1) % FOV_SAMPLE_TICKS;
			final double average = (recentSpeeds[0] + recentSpeeds[1] + recentSpeeds[2]) / FOV_SAMPLE_TICKS;
			final double input = Math.max(0.0D, Math.min(1.0D, (average - FOV_START) / (FOV_FULL - FOV_START)));
			final float target = (float) (input * input * (3.0D - 2.0D * input));
			previousFovBlend = fovBlend;
			fovBlend += (target - fovBlend) * 0.28F;
			if (Math.abs(target - fovBlend) < FOV_SNAP_EPSILON)
				fovBlend = target;
		}

		if (triggered)
		{
			slowTicks = horizontalSpeed < REARM_SPEED ? slowTicks + 1 : 0;
			if (slowTicks == REARM_TICKS)
			{
				triggered = false;
				slowTicks = 0;
			}
			return false;
		}

		final double threshold = remote ? REMOTE_BOOM_SPEED : BOOM_SPEED;
		fastTicks = horizontalSpeed >= threshold ? fastTicks + 1 : 0;
		if (fastTicks < (remote ? 4 : 3))
			return false;

		fastTicks = 0;
		triggered = true;
		return true;
	}

	float worldFov(float base, float partialTicks)
	{
		final float blend = previousFovBlend + (fovBlend - previousFovBlend) * partialTicks;
		if (blend == 0.0F)
			return base;
		if (blend == 1.0F || base >= MAX_FOV)
			return MAX_FOV;
		return base + (MAX_FOV - base) * blend;
	}

	void reset()
	{
		fastTicks = 0;
		slowTicks = 0;
		triggered = false;
		previousFovBlend = fovBlend = 0.0F;
		java.util.Arrays.fill(recentSpeeds, 0.0D);
	}

	static boolean isDiscontinuity(double dx, double dy, double dz)
	{
		return !(dx * dx + dy * dy + dz * dz <= MAX_SAMPLE_DISTANCE * MAX_SAMPLE_DISTANCE);
	}
}
