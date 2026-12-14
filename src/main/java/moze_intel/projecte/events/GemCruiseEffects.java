package moze_intel.projecte.events;

import java.util.IdentityHashMap;
import java.util.Map;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.utils.GemCruise;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Vec3;
import net.minecraftforge.client.event.RenderBlockOverlayEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import org.lwjgl.opengl.GL11;

@SideOnly(Side.CLIENT)
public final class GemCruiseEffects
{
	private static final int RING_TICKS = 9;
	private static final int RING_SEGMENTS = 40;
	private static final double EFFECT_RANGE_SQ = 32.0D * 32.0D;
	private static final int MAX_REMOTE_RINGS = 12;
	private static final int MAX_REMOTE_SOUNDS_PER_TICK = 4;
	private static final double[] CIRCLE_X = new double[RING_SEGMENTS + 1];
	private static final double[] CIRCLE_Y = new double[RING_SEGMENTS + 1];

	static
	{
		for (int i = 0; i <= RING_SEGMENTS; i++)
		{
			final double angle = i * 2.0D * Math.PI / RING_SEGMENTS;
			CIRCLE_X[i] = Math.cos(angle);
			CIRCLE_Y[i] = Math.sin(angle);
		}
	}

	private static GemCruiseEffects instance;
	private final Map<EntityPlayer, FlightSample> remotes = new IdentityHashMap<>();
	private final FlightSample localFlight = new FlightSample();
	private WorldClient world;
	private EntityPlayer localPlayer;
	private int dimension;
	private int tick;

	public GemCruiseEffects()
	{
		instance = this;
	}

	@SubscribeEvent
	public void onClientTick(TickEvent.ClientTickEvent event)
	{
		if (event.phase != TickEvent.Phase.END)
			return;

		final Minecraft mc = Minecraft.getMinecraft();
		final EntityPlayer player = mc.thePlayer;
		final int currentDimension = player == null ? 0 : player.dimension;
		if (world != mc.theWorld || localPlayer != player || dimension != currentDimension)
		{
			world = mc.theWorld;
			localPlayer = player;
			dimension = currentDimension;
			remotes.clear();
			localFlight.clear();
		}
		if (world == null || player == null || mc.isGamePaused())
			return;

		tick++;
		if (GemCruise.isActive(player))
		{
			if (localFlight.sample(player, tick, false))
				mc.getSoundHandler().playSound(PositionedSoundRecord.func_147673_a(new ResourceLocation("random.explode")));
		}
		else
		{
			localFlight.clear();
		}

		int sounds = 0;
		for (EntityPlayer remote : world.playerEntities)
		{
			// S39 飞行能力包只发给本人。远端要求设置开启、腾空且持续高速。
			if (remote == player || remote.onGround || remote.isInvisibleToPlayer(player)
				|| remote.getDistanceSqToEntity(player) > EFFECT_RANGE_SQ || !GemCruise.canCruise(remote))
				continue;

			final FlightSample sample = remotes.computeIfAbsent(remote, ignored -> new FlightSample());
			if (sample.sample(remote, tick, true) && sounds < MAX_REMOTE_SOUNDS_PER_TICK)
			{
				playBoom(remote);
				sounds++;
			}
		}
		remotes.values().removeIf(sample -> sample.tick != tick);
	}

	private void playBoom(EntityPlayer player)
	{
		world.playSound(player.posX, eyeY(player), player.posZ, "random.explode", 0.85F, 0.86F, false);
	}

	/** Called only for the final world projection angle, after vanilla and Forge FOV modifiers. */
	public static float worldFov(float original, float partialTicks)
	{
		final GemCruiseEffects effects = instance;
		if (effects == null)
			return original;

		final Minecraft mc = Minecraft.getMinecraft();
		final EntityPlayer player = mc.thePlayer;
		final boolean localCruiseCamera = player != null && player == mc.renderViewEntity && player == effects.localPlayer
			&& player.worldObj == effects.world && player.dimension == effects.dimension
			&& effects.localFlight.matchesEquipment(player) && GemCruise.isActive(player);
		return localCruiseCamera ? effects.localFlight.speed.worldFov(original, partialTicks) : original;
	}

	@SubscribeEvent
	public void onBlockOverlay(RenderBlockOverlayEvent event)
	{
		if (event.overlayType == RenderBlockOverlayEvent.OverlayType.BLOCK && GemCruise.isActive(event.player))
			event.setCanceled(true);
	}

	@SubscribeEvent
	public void onRenderWorldLast(RenderWorldLastEvent event)
	{
		final Minecraft mc = Minecraft.getMinecraft();
		final EntityLivingBase camera = mc.renderViewEntity;
		if (camera == null || world == null || world != mc.theWorld || localPlayer == null
			|| localPlayer != mc.thePlayer || localPlayer.dimension != dimension)
			return;

		final boolean drawLocal = localFlight.hasRing(localPlayer) && GemCruise.isActive(localPlayer);
		if (!drawLocal && (remotes.isEmpty() || remotes.values().stream().noneMatch(sample -> sample.ringTicks > 0)))
			return;

		final float partial = event.partialTicks;
		final double cameraX = interpolate(camera.lastTickPosX, camera.posX, partial);
		final double cameraY = interpolate(camera.lastTickPosY, camera.posY, partial);
		final double cameraZ = interpolate(camera.lastTickPosZ, camera.posZ, partial);
		final Tessellator tess = Tessellator.instance;

		GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT
			| GL11.GL_CURRENT_BIT | GL11.GL_LIGHTING_BIT);
		GL11.glPushMatrix();
		try
		{
			GL11.glEnable(GL11.GL_BLEND);
			OpenGlHelper.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
			GL11.glDisable(GL11.GL_TEXTURE_2D);
			GL11.glDisable(GL11.GL_LIGHTING);
			GL11.glDisable(GL11.GL_CULL_FACE);
			GL11.glDepthMask(false);
			tess.startDrawingQuads();

			if (drawLocal)
			{
				final boolean firstPerson = camera == localPlayer && mc.gameSettings.thirdPersonView == 0;
				drawRing(tess, localPlayer, localFlight, firstPerson, partial, cameraX, cameraY, cameraZ);
			}

			int rendered = 0;
			for (Map.Entry<EntityPlayer, FlightSample> entry : remotes.entrySet())
			{
				final EntityPlayer player = entry.getKey();
				final FlightSample sample = entry.getValue();
				if (sample.hasRing(player) && GemCruise.canCruise(player) && !player.isInvisibleToPlayer(localPlayer))
				{
					drawRing(tess, player, sample, false, partial, cameraX, cameraY, cameraZ);
					if (++rendered >= MAX_REMOTE_RINGS)
						break;
				}
			}
			tess.draw();
		}
		finally
		{
			GL11.glPopMatrix();
			GL11.glPopAttrib();
		}
	}

	private static void drawRing(Tessellator tess, EntityPlayer player, FlightSample flight, boolean firstPerson,
		float partial, double cameraX, double cameraY, double cameraZ)
	{
		final double progress = (RING_TICKS - flight.ringTicks + partial) / RING_TICKS;
		final double opacity = (1.0D - progress) * (1.0D - progress);
		final double radius = 0.72D + 1.65D * progress;
		final Vec3 axis = firstPerson ? player.getLook(partial) : flight.ringAxis;
		final Vec3 reference = Math.abs(axis.yCoord) < 0.95D
			? Vec3.createVectorHelper(0.0D, 1.0D, 0.0D) : Vec3.createVectorHelper(0.0D, 0.0D, 1.0D);
		final Vec3 side = axis.crossProduct(reference).normalize();
		final Vec3 up = side.crossProduct(axis);
		// 第一人称的环随视线保持在眼前，其余视角下环面与实际飞行方向垂直。
		final double ahead = firstPerson ? 2.2D + 1.8D * progress : 0.65D - 2.4D * progress;
		final double x = interpolate(player.lastTickPosX, player.posX, partial) - cameraX + axis.xCoord * ahead;
		final double y = interpolate(player.lastTickPosY, player.posY, partial) - cameraY
			+ 1.62D - player.yOffset - (firstPerson ? 0.0D : 0.48D) + axis.yCoord * ahead;
		final double z = interpolate(player.lastTickPosZ, player.posZ, partial) - cameraZ + axis.zCoord * ahead;

		// 两个渐隐环带，共用一次 Tessellator 提交。深度测试保留，避免隔墙显示。
		drawBand(tess, x, y, z, side, up, radius, 0.085D, (float) (0.80D * opacity));
		drawBand(tess, x - axis.xCoord * 0.26D, y - axis.yCoord * 0.26D, z - axis.zCoord * 0.26D,
			side, up, radius * 0.83D, 0.046D, (float) (0.44D * opacity));
	}

	private static void drawBand(Tessellator tess, double x, double y, double z, Vec3 side, Vec3 up,
		double radius, double width, float alpha)
	{
		for (int i = 0; i < RING_SEGMENTS; i++)
		{
			tess.setColorRGBA_F(0.96F, 1.0F, 1.0F, alpha);
			addRingVertex(tess, x, y, z, side, up, radius - width, i);
			addRingVertex(tess, x, y, z, side, up, radius - width, i + 1);
			tess.setColorRGBA_F(0.57F, 0.87F, 1.0F, 0.12F * alpha);
			addRingVertex(tess, x, y, z, side, up, radius + width, i + 1);
			addRingVertex(tess, x, y, z, side, up, radius + width, i);
		}
	}

	private static void addRingVertex(Tessellator tess, double x, double y, double z, Vec3 side, Vec3 up,
		double radius, int point)
	{
		final double across = radius * CIRCLE_X[point];
		final double height = radius * CIRCLE_Y[point];
		tess.addVertex(x + across * side.xCoord + height * up.xCoord,
			y + across * side.yCoord + height * up.yCoord, z + across * side.zCoord + height * up.zCoord);
	}

	private static double eyeY(EntityPlayer player)
	{
		return player.posY + 1.62D - player.yOffset;
	}

	private static double interpolate(double previous, double current, float partial)
	{
		return previous + (current - previous) * partial;
	}

	private static final class FlightSample
	{
		final GemCruiseSpeed speed = new GemCruiseSpeed();
		ItemStack boots;
		int tick;
		int ringTicks;
		double x;
		double y;
		double z;
		Vec3 ringAxis;

		boolean sample(EntityPlayer player, int currentTick, boolean remote)
		{
			final double dx = player.posX - x;
			final double dy = player.posY - y;
			final double dz = player.posZ - z;
			final boolean consecutive = matchesEquipment(player) && tick == currentTick - 1;
			// 原版位置纠正会重置 prevPos。巡航的位置快照在实体更新中应用，保留插值端点。
			final boolean corrected = !remote && (player.lastTickPosX != x || player.lastTickPosY != y || player.lastTickPosZ != z
				|| ((dx != 0.0D || dy != 0.0D || dz != 0.0D)
					&& player.prevPosX == player.posX && player.prevPosY == player.posY && player.prevPosZ == player.posZ));
			boots = player.getCurrentArmor(0);
			x = player.posX;
			y = player.posY;
			z = player.posZ;
			tick = currentTick;

			if (!consecutive || corrected || GemCruiseSpeed.isDiscontinuity(dx, dy, dz))
			{
				resetEffects();
				return false;
			}
			if (ringTicks > 0)
				ringTicks--;
			if (!speed.tick(Math.sqrt(dx * dx + dz * dz), remote))
				return false;

			ringAxis = Vec3.createVectorHelper(dx, dy, dz).normalize();
			ringTicks = RING_TICKS;
			return true;
		}

		boolean matchesEquipment(EntityPlayer player)
		{
			return boots != null && boots == player.getCurrentArmor(0);
		}

		boolean hasRing(EntityPlayer player)
		{
			return ringTicks > 0 && matchesEquipment(player);
		}

		void clear()
		{
			boots = null;
			resetEffects();
		}

		private void resetEffects()
		{
			speed.reset();
			ringTicks = 0;
			ringAxis = null;
		}
	}
}
