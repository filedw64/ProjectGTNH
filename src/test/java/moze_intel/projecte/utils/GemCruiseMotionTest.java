package moze_intel.projecte.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.IChunkProvider;
import org.junit.Test;

/**
 * Real-1.7.10 motion regression for {@link GemCruiseMotion}: the production class
 * is driven through the actual {@code EntityPlayer}/{@code World}/AABB code, with
 * collision boxes supplied by a minimal {@link World} instead of a running game.
 *
 * <p>Why the player is allocated without its constructor: the real
 * {@code EntityPlayer} constructor creates a {@code ContainerPlayer}, which in
 * 1.7.10 initialises the global {@code CraftingManager} and therefore needs the
 * FML item registry (a full game bootstrap). Motion only touches position,
 * bounding box, world and motion fields, so the constructor is skipped and those
 * fields are set explicitly. Every movement/collision class remains the real one.</p>
 */
public class GemCruiseMotionTest
{
	/** Reached by class name (internal API), same route as PeBigProductChannelsTest. */
	private static final Object UNSAFE;
	private static final Method ALLOCATE_INSTANCE;
	private static final Field BOUNDING_BOX;
	private static final double EPS = 1.0e-6D;

	static
	{
		try
		{
			final Class<?> unsafeType = Class.forName("sun.misc.Unsafe");
			final Field field = unsafeType.getDeclaredField("theUnsafe");
			field.setAccessible(true);
			UNSAFE = field.get(null);
			ALLOCATE_INSTANCE = unsafeType.getMethod("allocateInstance", Class.class);
			BOUNDING_BOX = Entity.class.getDeclaredField("boundingBox");
			BOUNDING_BOX.setAccessible(true);
		}
		catch (ReflectiveOperationException e)
		{
			throw new ExceptionInInitializerError(e);
		}
	}

	@Test
	public void horizontalFlightCrossesThickWallWithoutEditingBlocks()
	{
		final FakeWorld world = wallWorld();
		final TestPlayer player = newPlayer(world, 0.5D, 64.0D, 0.5D);
		final GemCruiseMotion motion = new GemCruiseMotion();

		motion.step(player, 0);
		for (int i = 0; i < 40; i++)
		{
			motion.step(player, GemCruiseMotion.FORWARD);
			assertEquals("cruise must keep altitude", 64.0D, player.posY, EPS);
		}

		assertTrue("body must end past the 7-block wall", player.posZ > 9.0D + 0.3D);
		assertEquals("cruise must not modify blocks", 0, world.setBlockCalls);
		assertTrue("cruise must query world collision", world.collidingCalls > 0);
	}

	@Test
	public void verticalFlightStopsBelowCeilingAndAboveFloor()
	{
		final FakeWorld ceiling = new FakeWorld();
		ceiling.addBox(-5.0D, 66.0D, -5.0D, 5.0D, 67.0D, 5.0D);
		final TestPlayer up = newPlayer(ceiling, 0.5D, 64.0D, 0.5D);
		final GemCruiseMotion ascent = new GemCruiseMotion();
		ascent.step(up, 0);
		for (int i = 0; i < 40; i++)
			ascent.step(up, GemCruiseMotion.UP);

		assertTrue("head (posY+0.18) must stay below the ceiling", up.posY <= 66.0D - 0.18D + 1.0e-4D);
		assertTrue("ascent must actually move", up.posY > 65.0D);

		final FakeWorld floor = new FakeWorld();
		floor.addBox(-5.0D, 58.0D, -5.0D, 5.0D, 60.0D, 5.0D);
		final TestPlayer down = newPlayer(floor, 0.5D, 64.0D, 0.5D);
		final GemCruiseMotion descent = new GemCruiseMotion();
		descent.step(down, 0);
		for (int i = 0; i < 40; i++)
			descent.step(down, GemCruiseMotion.DOWN);

		assertTrue("feet (posY-1.62) must stay above the floor", down.posY >= 60.0D + 1.62D - 1.0e-4D);
		assertTrue("descent must actually move", down.posY < 62.5D);
	}

	@Test
	public void altitudeIsFrozenWhileBodyIntersectsWall()
	{
		final FakeWorld world = wallWorld();
		final TestPlayer player = newPlayer(world, 0.5D, 64.0D, 0.5D);
		final GemCruiseMotion motion = new GemCruiseMotion();
		motion.step(player, 0);
		motion.step(player, GemCruiseMotion.FORWARD);
		motion.step(player, GemCruiseMotion.FORWARD);

		assertTrue("test setup: body must be inside the wall", player.posZ + 0.3D > 2.0D && player.posZ < 9.0D);

		final double yInside = player.posY;
		for (int i = 0; i < 20; i++)
			motion.step(player, GemCruiseMotion.UP);

		assertEquals("vertical motion must be locked while intersecting blocks", yInside, player.posY, EPS);
	}

	@Test
	public void exitRestoresSafeAnchorAndClearsInertia()
	{
		final FakeWorld world = wallWorld();
		final TestPlayer player = newPlayer(world, 0.5D, 64.0D, 0.5D);
		final GemCruiseMotion motion = new GemCruiseMotion();
		motion.step(player, 0);
		motion.step(player, GemCruiseMotion.FORWARD);
		motion.step(player, GemCruiseMotion.FORWARD);

		player.motionX = 1.5D;
		player.motionY = -2.0D;
		player.motionZ = 3.5D;
		player.fallDistance = 12.0F;

		motion.exit(player);

		assertTrue("exit must place the body clear of the wall", player.posZ + 0.3D <= 2.0D + EPS);
		assertEquals("exit must restore the safe altitude", 64.0D, player.posY, EPS);
		assertEquals(0.0D, player.motionX, 0.0D);
		assertEquals(0.0D, player.motionY, 0.0D);
		assertEquals(0.0D, player.motionZ, 0.0D);
		assertEquals(0.0F, player.fallDistance, 0.0F);
		assertEquals("exit must not modify blocks", 0, world.setBlockCalls);
	}

	@Test
	public void forwardAndDiagonalReachMachLimitAndBrakeWithinThreeBlocks()
	{
		for (int steering : new int[] {0, GemCruiseMotion.LEFT, GemCruiseMotion.RIGHT}) {
			final FakeWorld world = new FakeWorld();
			final TestPlayer p = newPlayer(world, 0.5, 64, 0.5);
			p.rotationYaw = 23;
			final GemCruiseMotion motion = new GemCruiseMotion();
			int keys = GemCruiseMotion.FORWARD | steering;
			double speed = 0;
			for (int i = 0; i < 60; i++) {
				double x = p.posX, z = p.posZ, previous = speed;
				motion.step(p, keys);
				speed = Math.hypot(p.posX - x, p.posZ - z);
				assertTrue(speed <= 47.6 + EPS && speed - previous <= 1.8 + EPS);
				if (i == 0) assertTrue(speed > 0 && speed < 1);
			}
			assertEquals(47.6, speed, EPS);
			double x = p.posX, z = p.posZ;
			for (int i = 0; i < 20; i++) motion.step(p, keys);
			assertEquals(952.0, Math.hypot(p.posX - x, p.posZ - z), EPS);

			x = p.posX;
			z = p.posZ;
			for (int i = 0; i < 24; i++) motion.step(p, 0);
			assertTrue(Math.hypot(p.posX - x, p.posZ - z) < 3);
			x = p.posX;
			z = p.posZ;
			motion.step(p, 0);
			assertEquals(x, p.posX, EPS);
			assertEquals(z, p.posZ, EPS);
		}
	}

	@Test
	public void fullSpeedCannotSkipAnUnloadedIntermediateChunk()
	{
		final FakeWorld world = new FakeWorld();
		final TestPlayer p = newPlayer(world, 0.5, 64, 0.5);
		final GemCruiseMotion motion = new GemCruiseMotion();
		for (int i = 0; i < 60; i++) motion.step(p, GemCruiseMotion.FORWARD);
		double before = p.posZ;
		world.missingChunkZ = ((int) before >> 4) + 1;
		assertTrue(((int) (before + 47.6) >> 4) > world.missingChunkZ);
		motion.step(p, GemCruiseMotion.FORWARD);
		assertEquals(before, p.posZ, EPS);
		world.missingChunkZ = Integer.MIN_VALUE;
		motion.step(p, GemCruiseMotion.FORWARD);
		assertTrue(p.posZ > before && p.posZ < before + 1);
	}

	// ------------------------------------------------------------------

	private static FakeWorld wallWorld()
	{
		final FakeWorld world = new FakeWorld();
		world.addBox(-5.0D, 60.0D, 2.0D, 5.0D, 70.0D, 9.0D);
		return world;
	}

	private static TestPlayer newPlayer(FakeWorld world, double x, double y, double z)
	{
		try
		{
			final TestPlayer player = (TestPlayer) ALLOCATE_INSTANCE.invoke(UNSAFE, TestPlayer.class);
			player.worldObj = world;
			player.width = 0.6F;
			player.height = 1.8F;
			player.yOffset = 1.62F;
			player.ySize = 0.0F;
			player.rotationYaw = 0.0F;
			player.motionX = 0.0D;
			player.motionY = 0.0D;
			player.motionZ = 0.0D;
			player.onGround = false;
			player.fallDistance = 0.0F;
			BOUNDING_BOX.set(player, AxisAlignedBB.getBoundingBox(0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D));
			player.setPosition(x, y, z);
			return player;
		}
		catch (ReflectiveOperationException e)
		{
			throw new AssertionError(e);
		}
	}

	/**
	 * Allocation-only subclass: Unsafe#allocateInstance never runs this
	 * constructor, and the super call exists only to satisfy javac.
	 */
	private static final class TestPlayer extends EntityPlayer
	{
		private TestPlayer()
		{
			super(null, null);
		}

		@Override
		public boolean canCommandSenderUseCommand(int level, String command)
		{
			return true;
		}

		@Override
		public void addChatMessage(IChatComponent message)
		{
		}

		@Override
		public ChunkCoordinates getPlayerCoordinates()
		{
			return new ChunkCoordinates((int) Math.floor(posX), (int) Math.floor(posY), (int) Math.floor(posZ));
		}
	}

	/**
	 * Minimal real-1.7.10 World: no chunks, no block registry, no save handler.
	 * Collision geometry is supplied as AABBs; block queries answer air.
	 */
	private static final class FakeWorld extends World
	{
		private static final Block AIR = new Block(Material.air) { };
		private static final int HEIGHT = 256;

		private final List<AxisAlignedBB> boxes = new ArrayList<AxisAlignedBB>();
		private int setBlockCalls;
		private int collidingCalls;
		private int missingChunkZ = Integer.MIN_VALUE;

		private FakeWorld()
		{
			super(null, "cruise-motion-test", new WorldProviderSurface(),
				new WorldSettings(0L, WorldSettings.GameType.CREATIVE, false, false, WorldType.DEFAULT),
				new Profiler());
			this.isRemote = false;
		}

		private void addBox(double minX, double minY, double minZ, double maxX, double maxY, double maxZ)
		{
			boxes.add(AxisAlignedBB.getBoundingBox(minX, minY, minZ, maxX, maxY, maxZ));
		}

		@Override
		public List<AxisAlignedBB> getCollidingBoundingBoxes(Entity entity, AxisAlignedBB area)
		{
			collidingCalls++;
			final List<AxisAlignedBB> result = new ArrayList<AxisAlignedBB>();
			for (AxisAlignedBB box : boxes)
				if (box.intersectsWith(area))
					result.add(box);
			return result;
		}

		@Override
		public boolean checkChunksExist(int minX, int minY, int minZ, int maxX, int maxY, int maxZ)
		{
			return missingChunkZ < (minZ >> 4) || missingChunkZ > (maxZ >> 4);
		}

		@Override
		public int getHeight()
		{
			return HEIGHT;
		}

		@Override
		public Block getBlock(int x, int y, int z)
		{
			return AIR;
		}

		@Override
		public int getBlockMetadata(int x, int y, int z)
		{
			return 0;
		}

		@Override
		public boolean setBlock(int x, int y, int z, Block block, int meta, int flags)
		{
			setBlockCalls++;
			return false;
		}

		@Override
		public boolean setBlock(int x, int y, int z, Block block)
		{
			setBlockCalls++;
			return false;
		}

		@Override
		public boolean func_147470_e(AxisAlignedBB area)
		{
			return false;
		}

		@Override
		public Entity getEntityByID(int id)
		{
			return null;
		}

		@Override
		protected IChunkProvider createChunkProvider()
		{
			return null;
		}

		@Override
		protected int func_152379_p()
		{
			return 10;
		}
	}
}
