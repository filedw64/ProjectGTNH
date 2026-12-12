package moze_intel.projecte.utils;

import com.google.common.collect.ImmutableMap;
import cpw.mods.fml.client.registry.RenderingRegistry;
import net.minecraft.util.ResourceLocation;
import moze_intel.projecte.PECore;

import java.text.DecimalFormat;

public final class Constants
{
	public static final DecimalFormat EMC_FORMATTER = new DecimalFormat("##.##");
	public static final float PLAYER_WALK_SPEED = 0.1F;

	public static final double[] MAX_KLEIN_EMC = new double[] {5e4, 2e5, 8e5, 3.2e6, 1.28e7, 5.12e7};
	public static final int[] RELAY_KLEIN_CHARGE_RATE = new int[] {16, 48, 160};
	public static final float[] COLLECTOR_LIGHT_VALS = new float[] {0.4375F, 0.6875F, 1.0F};

	public static final float[] EXPLOSIVE_LENS_RADIUS = new float[] {4.0F, 8.0F, 12.0F, 16.0F, 16.0F, 16.0F, 16.0F, 16.0F};
	public static final int[] EXPLOSIVE_LENS_COST = new int[] {384, 768, 1536, 2304, 2304, 2304, 2304, 2304};

	public static final double TILE_MAX_EMC = Double.MAX_VALUE;

	public static final int COLLECTOR_MK1_MAX = 10000;
	public static final int COLLECTOR_MK2_MAX = 30000;
	public static final int COLLECTOR_MK3_MAX = 60000;
	public static final int COLLECTOR_MK1_GEN = 4;
	public static final int COLLECTOR_MK2_GEN = 12;
	public static final int COLLECTOR_MK3_GEN = 40;

	public static final int RELAY_MK1_OUTPUT = 64;
	public static final int RELAY_MK2_OUTPUT = 192;
	public static final int RELAY_MK3_OUTPUT = 640;

	public static final int RELAY_MK1_MAX = 100000;
	public static final int RELAY_MK2_MAX = 1000000;
	public static final int RELAY_MK3_MAX = 10000000;

	public static final int COAL_BURN_TIME = 1600;
	public static final int ALCH_BURN_TIME = COAL_BURN_TIME * 4;
	public static final int MOBIUS_BURN_TIME = ALCH_BURN_TIME * 4;
	public static final int AETERNALIS_BUR_TIME = MOBIUS_BURN_TIME * 4;

	public static final int ALCH_CHEST_GUI = 0;
	public static final int ALCH_BAG_GUI = 1;
	@Deprecated
	public static final int TRANSMUTE_STONE_GUI = 2;
	public static final int CONDENSER_GUI = 3;
	public static final int RM_FURNACE_GUI = 4;
	public static final int DM_FURNACE_GUI = 5;
	public static final int COLLECTOR1_GUI = 6;
	public static final int COLLECTOR2_GUI = 7;
	public static final int COLLECTOR3_GUI = 8;
	public static final int RELAY1_GUI = 9;
	public static final int RELAY2_GUI = 10;
	public static final int RELAY3_GUI = 11;
	public static final int PHILOS_STONE_GUI = 13;
	public static final int TRANSMUTATION_GUI = 14;
	public static final int ETERNAL_DENSITY_GUI = 15;
	public static final int CONDENSER_MK2_GUI = 16;
	public static final int PEDESTAL_GUI = 17;
	public static final int TRANSMUTATION_PORTABLE_GUI = 18;
	public static final int ARCANE_TABLET_GUI = 19;
	/** GT pattern input bus: the vanilla container of {@code PEGTHatchPatternContainer}. Outside the ids above and every id of AEGuiHandler. */
	public static final int PEGT_PATTERN_GUI = 0x4701;
	/** Role 2 of the GT hatch line: the manual input page of {@code PEGTHatchPatternContainer}. */
	public static final int PEGT_MANUAL_GUI = 0x4702;
	/** Role 3 of the GT hatch line: the stocking input page of {@code PEGTHatchPatternContainer}. */
	public static final int PEGT_STOCKING_GUI = 0x4703;
	/** Role 8 of the GT hatch line: the maintenance page of {@code PEGTHatchPatternContainer}. */
	public static final int PEGT_MAINTENANCE_GUI = 0x4704;
	/** Role 40 of the GT hatch line: the red matter block's 64 slot BloodMagic input page. */
	public static final int PEGT_BLOOD_INPUT_GUI = 0x4705;
	/** Role 41 of the GT hatch line: the celestial block's 256 pattern BloodMagic pattern page. */
	public static final int PEGT_BLOOD_PATTERN_GUI = 0x4706;
	/**
	 * {@code HatchRole#STAR_CRUSHING_PAN_GALACTIC} of the GT hatch line: the pan-galactic block's 64 slot star crushing
	 * offering bus, the page {@code MTEHatchStarInputPort} is read and written through. Its own id because the page must
	 * reach its own port: the red matter row's page above resolves a different port on a different block.
	 */
	public static final int PEGT_STAR_INPUT_GUI = 0x4707;
	/**
	 * {@code HatchRole#PURE_DAISY_FIELD} of the GT hatch line: the white daisy field's 64 material slots (8x8), the page
	 * {@code MTEHatchDaisyFieldPort} is read and written through. Its own id <b>and</b> its own family, unlike the star row
	 * above: that family resolves its port by support, and all three blocks carrying this row carry one of its two rows as
	 * well, so a third port inside it would have no unambiguous owner.
	 */
	public static final int PEGT_DAISY_GUI = 0x4708;
	/**
	 * {@code HatchRole#VIOLENT_MOON} of the GT hatch line: the N machine slots of {@code MTEHatchViolentMoonPort}
	 * followed by each machine's 3x9 encoded pattern area, the page that port is read and written through. Its own id
	 * <b>and</b> its own family: the pan-galactic block carries role 41 as well, and that row's family resolves its port
	 * by <i>support</i>, so a second port inside it would have no unambiguous owner on that block.
	 */
	public static final int PEGT_VIOLENT_MOON_GUI = 0x4709;
	/**
	 * {@code HatchRole#MANA_VACUUM_DARK} of the GT hatch line: the negative-pressure chamber. The id exists so every row
	 * of the mana trio is answered by {@code PEGTHatchGuiHandler} the same way, but <b>nothing opens it</b>: the chamber
	 * has no material port at all, so its pane carries the status line and the two counts and there is no slot page
	 * behind it ({@code PEGTHatchGuiHandler#pe$mayOpen} refuses it).
	 */
	public static final int PEGT_MANA_VACUUM_GUI = 0x470A;
	/**
	 * {@code HatchRole#ENDOFLAME_ARRAY_RED} of the GT hatch line: the circulation array's <b>two</b> 64 slot material
	 * ports - the fuel port on page 0 and the dandelifeon cell port on page 1. One id and one family for both ports,
	 * because the open request a client may send names a role and not a port: a second id for the same role would leave
	 * the second page unreachable.
	 */
	public static final int PEGT_ENDOFLAME_GUI = 0x470B;
	/**
	 * {@code HatchRole#CELESTIAL_MANA_OVERFLOW} of the GT hatch line: the overflow array. Like row 44 its id is answered
	 * by the handler and opens nothing - the array carries no slots and no counts, only the mirrored status line.
	 */
	public static final int PEGT_CELESTIAL_GUI = 0x470C;
	/**
	 * {@code HatchRole#SAGE_ALCHEMY_RED} of the GT hatch line: the red matter chamber's <b>one</b> 3x9 ghost pattern area
	 * (27 slots), the page {@code MTEHatchAlchemyPatternPort} is read and written through. Row 48 has its own id below,
	 * not a shared one: the open request names a role, and the two rows are gated on different roles.
	 */
	public static final int PEGT_ALCHEMY_RED_GUI = 0x470D;
	/**
	 * {@code HatchRole#SOLAR_TRANSMUTE_CELESTIAL}: the celestial chamber's two 3x9 areas - 54 slots, one whole area a page,
	 * so the page header reads {@code 1-27/54} and {@code 28-54/54}. Same <b>family</b> as the row above, because both read
	 * the block's one alchemy port and the block decides how many areas it carries; a second id only because a role, not a
	 * port, is what the gate and the page button ask.
	 */
	public static final int PEGT_ALCHEMY_CELESTIAL_GUI = 0x470E;
	/**
	 * {@code HatchRole#GAIA_NIGHTMARE}: the nightmare's ten <b>real</b> item slots - slot 0 the red matter katar alone,
	 * slots 1-9 the two gaia ingots. Its own id <b>and</b> its own family: the pan-galactic block carries role 50 as well,
	 * and that row's family resolves its port by <i>support</i>, so a second port inside it would have no unambiguous owner.
	 */
	public static final int PEGT_GAIA_GUI = 0x470F;
	/**
	 * {@code HatchRole#AURA_CORE_ARCANE}: the arcane core's <b>two header slots plus one 3x9 pattern grid per area</b> -
	 * 29 slots a page, one <b>area</b> a page, so the page header reads {@code Area 2/5 28-54/135} on the five area tier
	 * ({@code PEGTHatchPatternGui#pe$pageLabel}). Its own family and its own id: the crucible core below is a different
	 * slot table (one header slot) on a different port.
	 */
	public static final int PEGT_ARCANE_GUI = 0x4710;
	/**
	 * {@code HatchRole#AURA_CORE_CRUCIBLE}: the crucible core's <b>one crucible slot plus one 3x9 pattern grid per area</b> -
	 * 28 slots a page, again one area a page ({@code Area 2/3 28-54/84} on the three area tier).
	 */
	public static final int PEGT_CRUCIBLE_GUI = 0x4711;
	/**
	 * {@code HatchRole#INFUSION_MATRIX_CELESTIAL}: the infusion matrix's <b>eleven structure slots plus 27 patterns</b> -
	 * 38 slots a page, five pages of 27 patterns each (135 in all), so the page header reads {@code Page 2/5 28-54/135}
	 * ({@code PEGTHatchPatternGui#pe$pageLabel}). The structure region is shared by every page and keeps three rows of its
	 * own above the pattern grid instead of joining that 9 column grid.
	 */
	public static final int PEGT_INFUSION_GUI = 0x4712;
	/**
	 * {@code HatchRole#NODE_ANCHOR_CELESTIAL}: 角色 55 天际中介点的页 - <b>一页一格</b>（销毁物品的输入槽），
	 * 类型列表与五个开关由该页自己的控制块画出（{@code PEGTHatchPatternContainer#nodeRowTop(int)}）。
	 */
	public static final int PEGT_NODE_ANCHOR_GUI = 0x4713;
	/**
	 * {@code HatchRole#RESEARCH_TABLE_CELESTIAL}: 角色 56 天堂研究台的页 - <b>一页一格</b>（研究笔记输入槽），
	 * 六种原初源质的代价与节点存量画在那格下面。
	 */
	public static final int PEGT_RESEARCH_GUI = 0x4714;
	/**
	 * {@code HatchRole#BEE_EDEN_RED} / {@code HatchRole#BEE_PARADISE_PAN}: 蜜蜂波次的页族 - 两块方块共用同一个 id，
	 * 角色与方块由开包请求里的 {@code HatchRole#ordinal()} 区分（{@code PEGTHatchGuiHandler}）。
	 */
	public static final int PEGT_BEE_GUI = 0x4715;
	/**
	 * {@code HatchRole#BIOSPHERE_RED} / {@code HatchRole#HEAVEN_PLAN_PAN}：细菌培养缸两行的页族 - 两块方块共用一个
	 * id，一次只开其中一行（一个方块只带一行，见 {@code HatchRole}）。这一页有玩家背包，所以培养皿格与放射材料格
	 * 都能用真 {@code Slot}，NEI 的物品面板也会铺在这一页上。
	 */
	public static final int PEGT_BIOVAT_GUI = 0x4716;
	/**
	 * 工业转化桌：桌下压着泛银河天界仓室时，右键桌打开的那一页——27 格样板区，没有角色、没有 EMC 消耗。
	 * 它不属于仓室面板那一族（{@code PEGTHatchGuiHandler}），路由在 {@code PeIndustrialTable}，
	 * 所以这里只是下一个空号。
	 */
	public static final int PEGT_INDUSTRIAL_TABLE_GUI = 0x4717;
	/**
	 * {@code HatchRole#AIR_INTAKE}（角色 15）的<b>集气仓页面</b>：只属于这一行的独立容器
	 * （{@code PEGTHatchGasChamberContainer} / {@code PEGTHatchGasChamberGui}），方块自己持有的那一格维度标记 +
	 * 容量/存量/气路/维度的只读读数，入口是面板上的「打开页面」按钮（op {@code PE_OP_OPEN_GAS_CHAMBER = 31}）。
	 * 三档方块打开的是同一个 id；暗物质/红物质那一侧不注册标记格，页面其余读数照常显示。
	 */
	public static final int PEGT_GAS_CHAMBER_GUI = 0x4718;

	/**
	 * {@code HatchRole#OIL_FIELD_GUARD}（角色 63）的<b>地下油田页面</b>：三档共用的独立容器
	 * （{@code PEGTHatchOilFieldContainer} / {@code PEGTHatchOilFieldGui}），一格真槽位（方块自己持有的耗材：
	 * 暗物质 / 红物质 / Klein Star Omega）+ 供能状态、上次提升、作用范围与距下次结算的只读读数。入口与集气仓页面同一条：
	 * 角色面板上的「打开页面」按钮（op {@code PE_OP_OPEN_OIL_FIELD = 32}），三块方块打开的是同一个 id。
	 */
	public static final int PEGT_OIL_FIELD_GUI = 0x4719;

	/**
	 * 角色 64/66（{@code HatchRole#WIRELESS_SEND_BUS} / {@code WIRELESS_SEND_HATCH}）的<b>目标筛选页</b>：<b>一个目标一个
	 * id</b>（{@code 本值 + 目标下标 0..8}），页面是 {@code PEGTHatchWirelessFilterContainer} +
	 * {@code PEGTHatchWirelessFilterGui} 这一对独立容器与 GUI。
	 *
	 * <p><b>为什么是一个基号加下标，而不是每页再申请九个独立常量。</b>窗口开在<b>发送方</b>（暗物质仓室）的坐标上——筛选
	 * 区属于发送方，不属目标容器——于是"编辑的是哪一个目标"只能靠 id 带过去：服务端与客户端从同一个数就知道自己在编辑
	 * 哪一个，两边因此构建出同一份槽位表，点击包也就不会错位。</p>
	 *
	 * <p>编号接着 {@link #PEGT_OIL_FIELD_GUI}（{@code 0x4719}）并从 {@code 0x4720} 起：{@code PEGTHatchGuiHandler} 自己
	 * 已经用了 {@code 0x471A..0x471C} 三个号（64 的 121 格缓存、65/66 的流体罐），跳过它们才不会撞。</p>
	 */
	public static final int PEGT_WIRELESS_FILTER_GUI = 0x4720;

	/** 目标筛选页占用的 id 个数，等于每方块的目标上限（{@code MTEHatchProjectEBase#PE_WIRELESS_MAX_TARGETS}）。 */
	public static final int PEGT_WIRELESS_FILTER_GUI_COUNT = 9;

	public static final int MAX_CONDENSER_PROGRESS = 102;

	public static final int CHEST_RENDER_ID = RenderingRegistry.getNextAvailableRenderId();
	public static final int CONDENSER_RENDER_ID = RenderingRegistry.getNextAvailableRenderId();
	public static final int CONDENSER_MK2_RENDER_ID = RenderingRegistry.getNextAvailableRenderId();
	public static final int PEDESTAL_RENDER_ID = RenderingRegistry.getNextAvailableRenderId();
	public static final ResourceLocation PEDESTAL_MODELTEX_LOCATION = new ResourceLocation(PECore.MODID.toLowerCase(), "textures/models/pedestaltexmap.png");

	public static final int MAX_VEIN_SIZE = 256;

	public static final int ENCH_EMC_BONUS = 5000;

	public static final ImmutableMap<String, String> SPACE_STRIP_NAME_MAP;

	static {
		ImmutableMap.Builder<String, String> builder = ImmutableMap.builder();
		builder.put("Alchemical Chest", "alchemical_chest");
		builder.put("Interdiction Torch", "interdiction_torch");
		builder.put("Transmutation Stone", "transmutation_table");
		builder.put("Condenser", "condenser_mk1");
		builder.put("Condenser MK2", "condenser_mk2");
		builder.put("RM Furnace", "rm_furnace");
		builder.put("RM Furnace Lit", "rm_furnace_lit");
		builder.put("DM Furnace", "dm_furnace");
		builder.put("DM Furnace Lit", "dm_furnace_lit");
		builder.put("DM Pedestal", "dm_pedestal");
		builder.put("Matter Block", "matter_block");
		builder.put("Fuel Block", "fuel_block");
		builder.put("Collector MK1", "collector_mk1");
		builder.put("Collector MK2", "collector_mk2");
		builder.put("Collector MK3", "collector_mk3");
		builder.put("Relay MK1", "relay_mk1");
		builder.put("Realy MK2", "relay_mk2");
		builder.put("Relay MK3", "relay_mk3");
		builder.put("Nova Catalyst", "nova_catalyst");
		builder.put("Nova Cataclysm", "nova_cataclysm");
		SPACE_STRIP_NAME_MAP = builder.build();
	}
}
