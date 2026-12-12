package moze_intel.projecte.rendering;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.gameObjs.items.tools.RedStar;
import moze_intel.projecte.utils.ToolSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.MovingObjectPosition;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import org.lwjgl.opengl.GL11;

/**
 * 红物质钉头锤「区段清理」开关的线框预览：已上膛画那一段 16³ 的实框，未上膛画当前注视方块的区段淡框。
 *
 * <h2>为什么上膛状态放在这个类的 static 字段里</h2>
 * 状态是"客户端点了几下右键"，而 {@code RedStar} 是通用类——它每次都会被服务端加载，所以状态不能落在
 * 物品字段上（服务端那份副本永远收不到，语义还会变成"每个手里的栈一份"）。这个类整体标了
 * {@code @SideOnly(Side.CLIENT)}，用它的 static 方法当唯一入口，服务端一侧既看不到这些字段也不会碰它们。
 *
 * <h2>为什么不用 RenderGlobal 的方块外框</h2>
 * 那套按方块画，4096 个方块会变成上千次 draw call；这里照 {@code MercurialEyeRenderer} 的做法把整段
 * 合成 12 条线，一次 {@code Tessellator.draw()} 就完。GL 状态也照它那样 {@code glPushAttrib} 一整块包起来，
 * 免得关掉的深度测试、混纺、线宽漏到后面的渲染里。
 */
@SideOnly(Side.CLIENT)
public class StarSectionPreviewRenderer
{
	/** 区段的一边长度：与区块对齐的 16。 */
	private static final int SECTION_SIZE = 16;

	// 上膛状态（客户端唯一真源，RedStar 的客户端分支通过下面三个方法读写）
	private static boolean armed;
	private static int armedX;
	private static int armedY;
	private static int armedZ;

	/** 上膛到某一段：只记段原点，坐标必须已经是 16 的倍数。 */
	public static void arm(int x, int y, int z)
	{
		armed = true;
		armedX = x;
		armedY = y;
		armedZ = z;
	}

	public static void disarm()
	{
		armed = false;
	}

	/** 再次右键时用来判断"是不是同一段"：换段就得重新上膛，不能拿旧段去挖。 */
	public static boolean isArmedAt(int x, int y, int z)
	{
		return armed && armedX == x && armedY == y && armedZ == z;
	}

	@SubscribeEvent
	public void onWorldRenderLast(RenderWorldLastEvent event)
	{
		final Minecraft mc = Minecraft.getMinecraft();
		final EntityPlayer player = mc.thePlayer;

		if (player == null || player.worldObj == null)
		{
			disarm();
			return;
		}

		final ItemStack held = player.getHeldItem();

		// 先挡"换工具"：下面判开关时 held 已确定是钉头锤，不用再兜空
		if (held == null || !(held.getItem() instanceof RedStar))
		{
			disarm();
			return;
		}

		// 换工具、关掉区段清理、开精确挖掘都会让"已上膛"作废：不作废的话再切回区段清理时，右键会跳过预览直接清段
		if (!ToolSetting.STAR_SECTION_DIG.isEnabled(held) || ToolSetting.STAR_PRECISION.isEnabled(held))
		{
			disarm();
			return;
		}

		final MovingObjectPosition mop = mc.objectMouseOver;

		// 未上膛时只画"注视方块所在的段"，当作选框提示；已上膛时画的就是上膛那一段
		int minX;
		int minY;
		int minZ;
		float red;
		float green;
		float blue;
		float alpha;

		if (armed)
		{
			minX = armedX;
			minY = armedY;
			minZ = armedZ;
			red = 1.0F; green = 0.45F; blue = 0.2F; alpha = 0.75F;
		}
		else if (mop != null && mop.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK)
		{
			minX = (mop.blockX >> 4) << 4;
			minY = (mop.blockY >> 4) << 4;
			minZ = (mop.blockZ >> 4) << 4;
			red = 1.0F; green = 1.0F; blue = 1.0F; alpha = 0.22F;
		}
		else
		{
			return;
		}

		final double px = player.lastTickPosX + (player.posX - player.lastTickPosX) * event.partialTicks;
		final double py = player.lastTickPosY + (player.posY - player.lastTickPosY) * event.partialTicks;
		final double pz = player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * event.partialTicks;

		GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT
			| GL11.GL_LINE_BIT | GL11.GL_CURRENT_BIT);
		GL11.glPushMatrix();

		try
		{
			GL11.glEnable(GL11.GL_BLEND);
			OpenGlHelper.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
			GL11.glDisable(GL11.GL_TEXTURE_2D);
			GL11.glDisable(GL11.GL_LIGHTING);
			GL11.glDisable(GL11.GL_DEPTH_TEST);
			GL11.glDepthMask(false);
			GL11.glLineWidth(armed ? 2.5F : 1.5F);
			GL11.glColor4f(red, green, blue, alpha);

			final Tessellator tess = Tessellator.instance;
			tess.setTranslation(-px, -py, -pz);
			tess.startDrawing(GL11.GL_LINES);
			drawWireframe(tess, minX, minY, minZ, minX + SECTION_SIZE, minY + SECTION_SIZE, minZ + SECTION_SIZE);
			tess.draw();
			tess.setTranslation(0, 0, 0);
		}
		finally
		{
			Tessellator.instance.setTranslation(0, 0, 0);
			GL11.glPopMatrix();
			GL11.glPopAttrib();
		}
	}

	/** 12 条棱：上下各 4 条 + 4 条竖棱。 */
	private void drawWireframe(Tessellator tess, double minX, double minY, double minZ, double maxX, double maxY, double maxZ)
	{
		// 底面
		tess.addVertex(minX, minY, minZ); tess.addVertex(maxX, minY, minZ);
		tess.addVertex(maxX, minY, minZ); tess.addVertex(maxX, minY, maxZ);
		tess.addVertex(maxX, minY, maxZ); tess.addVertex(minX, minY, maxZ);
		tess.addVertex(minX, minY, maxZ); tess.addVertex(minX, minY, minZ);

		// 顶面
		tess.addVertex(minX, maxY, minZ); tess.addVertex(maxX, maxY, minZ);
		tess.addVertex(maxX, maxY, minZ); tess.addVertex(maxX, maxY, maxZ);
		tess.addVertex(maxX, maxY, maxZ); tess.addVertex(minX, maxY, maxZ);
		tess.addVertex(minX, maxY, maxZ); tess.addVertex(minX, maxY, minZ);

		// 竖棱
		tess.addVertex(minX, minY, minZ); tess.addVertex(minX, maxY, minZ);
		tess.addVertex(maxX, minY, minZ); tess.addVertex(maxX, maxY, minZ);
		tess.addVertex(maxX, minY, maxZ); tess.addVertex(maxX, maxY, maxZ);
		tess.addVertex(minX, minY, maxZ); tess.addVertex(minX, maxY, maxZ);
	}
}
