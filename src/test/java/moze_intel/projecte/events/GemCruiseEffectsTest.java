package moze_intel.projecte.events;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import moze_intel.projecte.utils.GemArmorSetting;
import moze_intel.projecte.utils.GemCruiseMotion;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.Test;

public class GemCruiseEffectsTest
{
	@Test
	public void cruiseKeepsItsWireOrderAndLegacyBootsDefaultToOff()
	{
		final GemArmorSetting cruise = GemArmorSetting.OVERLIMIT_CRUISE;
		final ItemStack boots = new ItemStack(new Item());

		assertEquals(GemArmorSetting.SPIRIT_SHUTTLE.ordinal() + 1, cruise.ordinal());
		assertEquals(GemArmorSetting.Type.TOGGLE, cruise.type);
		assertEquals(0, cruise.armorSlot);
		assertTrue(GemArmorSetting.togglesForArmorSlot(0).contains(cruise));
		assertFalse(cruise.isEnabled(boots));

		boots.setTagCompound(new NBTTagCompound());
		boots.getTagCompound().setBoolean(GemArmorSetting.STEP_ASSIST.nbtKey, true);
		assertFalse(cruise.isEnabled(boots));
		assertTrue(cruise.toggle(boots));
		assertTrue(cruise.isEnabled(boots));
		assertFalse(cruise.toggle(boots));
		assertFalse(cruise.isEnabled(boots));
	}

	@Test
	public void requiresConsecutiveFastTicksAndSustainedDecelerationBeforeRepeating()
	{
		final GemCruiseSpeed speed = new GemCruiseSpeed();
		assertFalse(speed.tick(2.0D, false));
		assertFalse(speed.tick(2.0D, false));
		assertFalse(speed.tick(1.99D, false));
		assertFalse(speed.tick(2.0D, false));
		assertFalse(speed.tick(2.0D, false));
		assertTrue(speed.tick(2.0D, false));

		for (int i = 0; i < 10; i++)
		{
			assertFalse(speed.tick(1.39D, false));
			assertFalse(speed.tick(1.40D, false));
			assertFalse(speed.tick(2.2D, false));
		}
		for (int i = 0; i < 3; i++)
			assertFalse(speed.tick(1.39D, false));
		assertFalse(speed.tick(2.0D, false));
		assertFalse(speed.tick(2.0D, false));
		assertTrue(speed.tick(2.0D, false));
	}

	@Test
	public void remoteInterpolationOfOnePositionUpdateCannotTrigger()
	{
		final GemCruiseSpeed speed = new GemCruiseSpeed();
		for (int i = 0; i < 3; i++)
			assertFalse(speed.tick(3.0D, true));
		assertFalse(speed.tick(0.0D, true));
		for (int i = 0; i < 3; i++)
			assertFalse(speed.tick(1.8D, true));
		assertTrue(speed.tick(1.8D, true));
	}

	@Test
	public void discontinuityThresholdConsidersAllAxesAndRejectsNonFinitePositions()
	{
		final double max = GemCruiseMotion.MAX_FORWARD_SPEED;
		assertFalse(GemCruiseSpeed.isDiscontinuity(max, 2.0D, 0.0D));
		assertFalse(GemCruiseSpeed.isDiscontinuity(4 * max, 2.0D, 0.0D));
		assertTrue(GemCruiseSpeed.isDiscontinuity(4 * max, 40.0D, 0.0D));
		assertTrue(GemCruiseSpeed.isDiscontinuity(0.0D, 0.0D, 200.0D));
		assertTrue(GemCruiseSpeed.isDiscontinuity(Double.NaN, 0.0D, 0.0D));
		assertTrue(GemCruiseSpeed.isDiscontinuity(0.0D, Double.POSITIVE_INFINITY, 0.0D));
	}

	@Test
	public void fovRampsUpAndDownAndClearsOnReset()
	{
		final GemCruiseSpeed speed = new GemCruiseSpeed();
		final double max = GemCruiseMotion.MAX_FORWARD_SPEED;
		final float base = 70.0F;
		assertEquals(base, speed.worldFov(base, 1.0F), 0.0F);
		assertEquals(179.0F, speed.worldFov(179.0F, 1.0F), 0.0F);
		speed.tick(max, false);
		final float first = speed.worldFov(base, 1.0F);
		assertTrue(first > base && first < 178.0F);
		assertEquals(base, speed.worldFov(base, 0.0F), 0.0F);
		assertEquals(178.0F, speed.worldFov(179.0F, 0.5F), 0.0F);
		speed.tick(max, false);
		assertTrue(speed.worldFov(base, 0.5F) > first);
		// One missed update, one on-time update, one doubled advance. The average is still at the cap.
		for (int i = 0; i < 10; i++)
		{
			speed.tick(0.0D, false);
			speed.tick(max, false);
			speed.tick(2.0D * max, false);
		}
		assertEquals(178.0F, speed.worldFov(base, 0.5F), 0.0F);
		assertEquals(178.0F, speed.worldFov(110.0F, 1.0F), 0.0F);
		for (int i = 0; i < 3; i++)
			speed.tick(0.0D, false);
		assertTrue(speed.worldFov(base, 1.0F) > base && speed.worldFov(base, 1.0F) < 178.0F);
		speed.reset();
		assertEquals(base, speed.worldFov(base, 0.5F), 0.0F);
		assertFalse(speed.tick(3.0D, false));
	}
}
