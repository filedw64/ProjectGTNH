package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.interfaces.IItemContainer;
import tectech.thing.CustomItemList;

/**
 * Client half of the hatch GUI: <b>a role rail on the left, one pane per selected role on the right</b>.
 *
 * <p><b>The rail is the block's whole role set, not a page of it.</b> One 20x20 cell per role of the block's
 * {@link MTEHatchProjectEBase#pe$supportedRoles()}, in ordinal order, each carrying its icon and the three state mark of
 * {@link PEGTHatchRail}. A role the block cannot fill has no cell, so two blocks show two different rails instead of the
 * same rail with dead entries.</p>
 *
 * <p><b>The panes.</b> Nothing is selected in the rail: the <i>overview</i> - the role table with its switches, the
 * "no role enabled" warning and the "enable every implemented role" button, i.e. the window this mod always had. A
 * selected role switches the right panel by what that role actually is:</p>
 * <ul>
 * <li>{@link HatchRole#PATTERN_INPUT} - the pattern pane, whose button asks the server to open the pattern bus
 * container ({@link PEGTHatchPatternContainer}); the server opens it, so the client never picks the window itself.</li>
 * <li>{@link HatchRole#ME_OUTPUT_BUS} - the ME pane: link state, power, cache depth, and the switch.</li>
 * <li>{@link HatchRole#MANUAL_INPUT_4X4}, {@link HatchRole#DUAL_INPUT_ME} and {@link HatchRole#MAINTENANCE} - one pane
 * each, whose button asks the server for that role's page ({@link PEGTHatchPatternContainer}, families 1 to 3). The
 * button only appears while the role is switched on, because a page over a switched off role has nothing to show; the
 * pane says why it is missing.</li>
 * <li>{@link HatchRole#CATALYST}, {@link HatchRole#BULK_CATALYST}, {@link HatchRole#DATA_ORB},
 * {@link HatchRole#DATA_ACCESS}, {@link HatchRole#UNCERTAINTY_PARSER}, {@link HatchRole#WATER_INTAKE},
 * {@link HatchRole#AIR_INTAKE} and {@link HatchRole#CLOUD_SERVER} - the note pane: what the port does and what the host
 * sees while the role is off. These ports exist, so the pane must not claim otherwise; none of them has a container
 * page or a parameter of its own, which is why this pane carries no button beyond the switch.</li>
 * <li>{@link HatchRole#CELESTIAL_DIVERGENCE} - the note pane plus <b>the one slot this panel has</b>: 64 astral arrays
 * that buy the machine's thread count ({@code MTEHatchProjectEBase#pe$threads}). The slot is drawn and usable whether or
 * not the row is switched on, so arrays put into it can always be taken back out.</li>
 * <li>every other supported role - the placeholder pane: the wave the row is planned for, and the switch, because the
 * switch semantics are implemented even when the port behind it is not.</li>
 * </ul>
 *
 * <p><b>Three client local states, no new window id.</b> The rail selection is one int in this screen and never leaves
 * the client. The ME numbers arrive with the open packet (two ints), which is the only packet this pane needed.</p>
 *
 * <p><b>Vanilla widgets on purpose</b>: no container and no widget library, and the one slot of role 24 is a box this
 * screen draws rather than a {@code Slot} of a {@code Container} - its content is one number on the block. Each click is
 * the local copy plus one packet; the authoritative sets are the tile's own and come back with every description
 * packet.</p>
 */
@SideOnly(Side.CLIENT)
public final class PEGTHatchClient {

    private PEGTHatchClient() {}

    /**
     * Shows the role panel of the hatch at these coordinates - or, when that very panel is already on screen, replaces the
     * numbers the block owns and leaves the rail, the selected role and the page where the player left them.
     *
     * <p>The second half is what makes a re-pushed open packet usable: {@code PEGTHatchNetwork.RoleHandler} answers a
     * step of role 16's parameter with a whole open packet ({@code MTEHatchProjectEBase#pe$openRolePanel}), and opening a
     * fresh screen for it would throw the player back to the overview after every click.</p>
     */
    public static void openGui(int x, int y, int z, long[] registered, long[] active, long[] supported, int meState,
        int meCache, long computation, long debugComputation, int harmonyTime, int harmonyChance, boolean childInherit,
        int childExcludeCount, PEGTHatchNetwork.ModuleRow[] moduleRows, int beamEnergy, int beamFocus,
        boolean beamPhoton, int beamParticle, int beamFrequency, int beamObserverFrequency, int pcbMask,
        int pcbParamsA, int pcbParamsB, int pcbWUm10, int pcbExtra, int atomMultiplier, boolean inputIsolated) {
        final GuiScreen current = Minecraft.getMinecraft().currentScreen;
        if (current instanceof Screen && ((Screen) current).pe$isSameBlock(x, y, z)) {
            ((Screen) current).pe$updateState(
                registered,
                active,
                computation,
                debugComputation,
                harmonyTime,
                harmonyChance,
                childInherit,
                childExcludeCount,
                moduleRows,
                beamEnergy,
                beamFocus,
                beamPhoton,
                beamParticle,
                beamFrequency,
                beamObserverFrequency,
                pcbMask,
                pcbParamsA,
                pcbParamsB,
                pcbWUm10,
                pcbExtra,
                atomMultiplier,
                inputIsolated);
            return;
        }
        Minecraft.getMinecraft()
            .displayGuiScreen(
                new Screen(
                    x,
                    y,
                    z,
                    registered,
                    active,
                    supported,
                    meState,
                    meCache,
                    computation,
                    debugComputation,
                    harmonyTime,
                    harmonyChance,
                    childInherit,
                    childExcludeCount,
                    moduleRows,
                    beamEnergy,
                    beamFocus,
                    beamPhoton,
                    beamParticle,
                    beamFrequency,
                    beamObserverFrequency,
                    pcbMask,
                    pcbParamsA,
                    pcbParamsB,
                    pcbWUm10,
                    pcbExtra,
                    atomMultiplier,
                    inputIsolated));
    }

    /**
     * Hands one server answer about {@code NYAR_TOUCH_NET} to the panel that is on screen, and to nothing else: a message
     * for a window this client does not have open lands nowhere, the rule {@link PEGTHatchNetwork.NyarPanelHandler} applies
     * to the whitelist page as well.
     *
     * <p>The two numbers are the block's, so they arrive from the server and never from a client-side guess: the frequency
     * is the block's NBT and "on" is {@code role enabled && frequency != 0}.</p>
     */
    public static void pe$applyNyar(int x, int y, int z, boolean active, int freq) {
        final GuiScreen current = Minecraft.getMinecraft().currentScreen;
        if (!(current instanceof Screen)) return;
        final Screen screen = (Screen) current;
        if (!screen.pe$isSameBlock(x, y, z)) return;
        screen.pe$setNyar(active, freq);
    }

    /** The overview window: the rail plus one pane per selected role. */
    static final class Screen extends GuiScreen {
        /** Pane of the rail selection; {@code -1} (nothing selected) is the overview. */
        private static final int PE_PANE_OVERVIEW = 0;
        private static final int PE_PANE_PATTERN = 1;
        private static final int PE_PANE_ME = 2;
        private static final int PE_PANE_PLACEHOLDER = 3;
        private static final int PE_PANE_MANUAL = 4;
        private static final int PE_PANE_STOCKING = 5;
        private static final int PE_PANE_MAINTENANCE = 6;
        /** The plain two-line pane of an implemented role that has no container page of its own. */
        private static final int PE_PANE_NOTES = 7;
        /**
         * Role 16's pane: the one role whose parameter is edited <b>here</b> and not in a container page. Two buttons and
         * the number they change - the value belongs to the block ({@code MTEHatchProjectEBase#NBT_REQUIRED_COMPUTATION}),
         * so the click is a packet and the answer is a fresh open packet, never a local-only edit.
         */
        private static final int PE_PANE_CLOUD_CLIENT = 8;
        /**
         * Role 19's pane: three read-only lines. The row has no parameter - the ceiling is the config's and the world's,
         * not the player's - so this pane only reports which switch is in force and what the machine is allowed to ask
         * for. Nothing here is clickable, and nothing here is needed for the role to work.
         */
        private static final int PE_PANE_INFINITE_PARALLEL = 9;
        /**
         * Role 18's pane: the one role whose parameter is <b>typed</b>. The value belongs to the block
         * ({@code MTEHatchProjectEBase#NBT_DEBUG_COMPUTATION}), so Enter sends it and the answer - a fresh open packet, queued
         * by {@code PEGTHatchNetwork.SetComputationHandler} - replaces what the field shows; the field itself never decides
         * what a legal value is.
         */
        private static final int PE_PANE_DEBUG_DATA = 10;
        /**
         * The submodule section's own window: the controller's module list, eight rows per page. A pane of its own rather
         * than more rows on the overview, because the overview's table already takes every line the footer leaves - and
         * the section has to print a name, three coordinates and a state per row.
         */
        private static final int PE_PANE_MODULES = 11;
        /**
         * Role 28's pane: the claimed recipe map and the conflict flag.
         *
         * <p>Both are block state ({@code NBT_SECOND_SELF_*}), so every line is read off the tile through
         * {@link #pe$block()} and every click is a packet: a client cannot arbitrate between two hatches, because the
         * host that does ({@code PeBigParallel.pe$siblings}) is a server side reference and is null here.</p>
         */
        private static final int PE_PANE_SECOND_SELF = 12;
        /**
         * Role 31's pane: <b>three typed numbers and two buttons</b>. Energy, focus and frequency are typed (the shape role
         * 18's and 27's fields already use - a number a player can set has no business being stepped a thousand at a time),
         * the particle selector and the photon override are two buttons beside them.
         *
         * <p>All five values belong to the block ({@code MTEHatchProjectEBase#pe$setBeamParameter} writes them, through the
         * clamp each one owns), so every edit is a packet and the answer is a fresh open packet: the fields never decide
         * what a legal value is, and what they show while unfocused is what the block really holds.</p>
         */
        private static final int PE_PANE_QUANTUM_EMITTER = 13;
        /** Role 32's pane: the one frequency it listens on, typed like the emitter's fields. */
        private static final int PE_PANE_QUANTUM_OBSERVER = 14;
        /**
         * Role 50's pane: the white daisy field's status line and its two clicks. The 64 material slots are not drawn here -
         * they are a page of their own ({@link #pe$hasPage}, {@code Constants#PEGT_DAISY_GUI}), the split roles 40 and 41
         * already follow, because a real item grid needs a {@code Container} and this screen has none.
         */
        private static final int PE_PANE_DAISY_FIELD = 15;
        /**
         * Role 51's pane: the violent moon's status line only. Its slots - the N machine slots and one 3x9 encoded pattern
         * area per machine - are a page of their own ({@link #pe$hasPage}, {@code Constants#PEGT_VIOLENT_MOON_GUI}), the
         * same split role 50 and both BloodMagic rows follow, because a real item grid needs a {@code Container} and this
         * screen has none.
         */
        private static final int PE_PANE_VIOLENT_MOON = 16;
        /**
         * Row 44's pane: the negative-pressure chamber's <b>two counts with their four clicks</b> and the status line the
         * block mirrors. <b>No page</b>: the chamber has no material port at all, so there is no item grid for a window
         * to show and {@link #pe$hasPage} does not list it - the pane is the whole interface of this row.
         */
        private static final int PE_PANE_MANA_VACUUM = 17;
        /**
         * Row 45's pane: the circulation array's <b>three counts with their six clicks</b> and its status line. The row's
         * two 64 slot material ports are a page of their own ({@link #pe$hasPage}, {@code Constants#PEGT_ENDOFLAME_GUI}) -
         * one port per page, because a real item grid needs a {@code Container} and this screen has none.
         */
        private static final int PE_PANE_ENDOFLAME = 18;
        /**
         * Row 46's pane: the overflow array's status line only. The array carries neither counts nor slots - it pushes
         * what the two producers above it made into the bound pool - so there is nothing else to draw and no page.
         */
        private static final int PE_PANE_CELESTIAL = 19;
        /**
         * Rows 47/48's shared pane: the alchemy chamber's status line (the recipe kind of the area and the bound pool
         * against the cheapest application). The ghost pattern areas are a page of their own ({@link #pe$hasPage},
         * {@code Constants#PEGT_ALCHEMY_RED_GUI} / {@code PEGT_ALCHEMY_CELESTIAL_GUI}), because a pattern grid needs a
         * {@code Container} and this screen has none. <b>One pane for both rows</b>: the pane draws the same one line,
         * and the header above it already names which chamber the rail selection is.
         */
        private static final int PE_PANE_ALCHEMY_CHAMBER = 20;
        /**
         * Role 49's pane: the nightmare's status line (is the katar in its slot, which input is being worked, is the
         * remainder still leaving). The ten <b>real</b> item slots are a page of their own ({@link #pe$hasPage},
         * {@code Constants#PEGT_GAIA_GUI}) - the same split role 50 follows, and here it is not optional: a katar slot
         * that only accepts the katar has to be a real {@code Slot}.
         */
        private static final int PE_PANE_GAIA_NIGHTMARE = 21;
        /**
         * {@code HatchRole#AURA_CORE_ARCANE}'s pane: the bridge's status line, the area count with the slots one area
         * holds, and the rod the header slots are powered from. Its {@code 2 header + 27 pattern} slots per area are a page
         * of their own ({@link #pe$hasPage}, {@code Constants#PEGT_ARCANE_GUI}), one area a page - the split role 50 and
         * the alchemy chambers follow, because a real item grid needs a {@code Container} and this screen has none.
         */
        private static final int PE_PANE_ARCANE_CHAMBER = 22;
        /**
         * {@code HatchRole#AURA_CORE_CRUCIBLE}'s pane: the same three lines with one header slot per area instead of two.
         * Its page is {@code Constants#PEGT_CRUCIBLE_GUI}, again one area a page.
         */
        private static final int PE_PANE_CRUCIBLE_CHAMBER = 23;
        /**
         * {@code HatchRole#INFUSION_MATRIX_CELESTIAL}'s pane: the status line the block mirrors from its port, the two
         * counters the absorbing wells feed ({@code 0..49} pedestals, {@code 0..1024} stabilisers with the stability they
         * are worth) and one line naming the page's shape. Its {@code 11 structure + 27 pattern} slots are a page of their
         * own ({@link #pe$hasPage}, {@code Constants#PEGT_INFUSION_GUI}) - five pages of 27 patterns, the structure region
         * being the same eleven slots on every page.
         */
        private static final int PE_PANE_INFUSION_MATRIX = 24;
        /**
         * {@code HatchRole#NODE_ANCHOR_CELESTIAL}（角色 55）的窗格：标题 → 状态行 → 这一页怎么用。它那一格与
         * 类型列表、五个开关一起在<b>页</b>上（{@code Constants#PEGT_NODE_ANCHOR_GUI}）：那些点击改的是容器的状态，
         * 而角色面板这个 Screen 没有容器，发不出 {@code PageMessage}（见 {@code PEGTHatchNetwork.RoleHandler}），
         * 所以窗格是只读的说明与状态，控制全在页上。
         */
        private static final int PE_PANE_NODE_ANCHOR = 25;
        /**
         * {@code HatchRole#RESEARCH_TABLE_CELESTIAL}（角色 56）的窗格：标题 → 状态行 → 六种原初源质各自一次结算的
         * 代价 → 一行说明。存量那一半在页上（{@code Constants#PEGT_RESEARCH_GUI}），只有服务端读得到节点。
         */
        private static final int PE_PANE_HEAVENLY_RESEARCH = 26;
        /**
         * Role 57's pane: the five PCB factory structures, each row one button whose label is the state the last open
         * packet carried. No page: the price is paid out of the player's own inventory, so there is no item grid for a
         * window to show and {@link #pe$hasPage} does not list the row.
         */
        private static final int PE_PANE_PCB = 27;
        /**
         * {@code HatchRole#BEE_EDEN_RED} 与 {@code HatchRole#BEE_PARADISE_PAN}（角色 57/58）的窗格：标题 → 林业在不在 →
         * 这一行怎么用 → 三行种群（品种 + 雄 / 雌繁殖度 + 冻结位）→ 红物质那一行的十秒闸门 → 端口上一次的回答。
         *
         * <p><b>格子与控件全在页上</b>（{@code Constants#PEGT_BEE_GUI}）：十格 / 九格真物品要有 {@code Container} 才画得出来，
         * 六个页签的点击改的是容器自己的合同，而这个角色面板的 Screen 没有容器、发不出 {@code PageMessage}
         * （见 {@code PEGTHatchNetwork.RoleHandler}）。窗格因此是只读的状态块，加那两行本来就必须有的正文与说明。</p>
         */
        private static final int PE_PANE_BEE = 28;
        /**
         * 角色 61（人造生物圈）的窗格：标头 → <b>一个真实物品槽</b> → 认出/认不出的状态 → 点击规则 → 那一句"方块真持有"。
         *
         * <p><b>为什么槽画在这里而不是在页上。</b>这个 Screen 没有 {@code Container}，画不出真 {@code Slot}；本工程
         * 既有的面板可用槽先例是角色 24 的星界阵列格（{@code pe$drawAstralSlot} / {@code pe$insideAstralSlot} /
         * {@code pe$clickAstral}）：物品在"玩家手上 ↔ 方块私有字段"之间经 {@code PEGTHatchNetwork.sendOp} 移动，从不进
         * GT 的槽位面。本窗格照同一套写，所以放进去的那一叠真的归方块所有（存
         * {@code MTEHatchProjectEBase#NBT_BIOSPHERE_ITEM}），却永远不在 {@code getStackInSlot} 上、因而永远不会被抽取。</p>
         */
        private static final int PE_PANE_BIOSPHERE = 29;
        /**
         * 角色 62（天国计划）的窗格：标头 → <b>四个幽灵培养皿槽</b> → 已填几格 → 点击规则 → 那一句"不动玩家物品"。
         *
         * <p>与角色 61 的窗格是同一套绘制与同一套 op，差别只在语义：这四个格子只把手上那叠<b>复制</b>一份进
         * {@code MTEHatchProjectEBase#NBT_HEAVEN_CULTURES}，手上的一枚不少；清空也不还给谁。两句话都印在窗格里，
         * 因为玩家没法从格子的样子看出这个差别。</p>
         */
        private static final int PE_PANE_HEAVEN = 30;
        /**
         * 角色 15 的窗格：<b>只读状态 + 「打开页面」入口</b>。
         *
         * <p>为什么它必须是一页自己的窗格而不是两行备注：容量/速率/免堵口径/气路模式/标记名是几组只有方块知道的数，
         * 两行笔记印不出来。气路三态的操作按钮<b>不在这里</b>：它和那一格维度标记一起在集气仓页面
         * （{@code Constants.PEGT_GAS_CHAMBER_GUI}）里，本页只显示当前状态，所以同一个状态不会有两个地方能改。</p>
         *
         * <p><b>编号（R2）：</b>{@code 31} 是 {@link #PE_PANE_HEAVEN} 之后的下一个空闲 pane 号；角色 30 是
         * {@code HOT_INGOT_ZERO_COOLING} 的 ordinal 29，与这些 id 没有关系。</p>
         */
        private static final int PE_PANE_AIR_INTAKE = 31;
        /**
         * 角色 63（地下油田模块）自己的窗格：档位名、作用范围、耗材与上限倍数，外加一颗「打开页面」按钮。三档共用一个
         * 窗格，页里的字全部由方块的档位决定（{@code MTEHatchProjectEBase#pe$oilFieldTier()}）。
         */
        private static final int PE_PANE_OIL_FIELD = 32;
        private static final int PE_PANE_NYAR = 33;

        private static final int PE_BUTTON_ENABLE_AVAILABLE = 100;
        private static final int PE_BUTTON_PAGE_PREV = 101;
        private static final int PE_BUTTON_PAGE_NEXT = 102;
        /** Opens the pattern window of role 1 from its own pane. */
        private static final int PE_BUTTON_OPEN_PATTERN = 103;
        private static final int PE_BUTTON_BACK = 104;
        /** Opens the page of roles 2, 3 and 8 from their own pane; role 1 keeps its own id above. */
        private static final int PE_BUTTON_OPEN_PAGE = 106;
        /** The switch of the selected role, on its own pane. */
        private static final int PE_BUTTON_TOGGLE = 105;
        /** Role 16's two steps: 1000 per click, 10000 while Shift is held (the same reach as the maintenance page). */
        private static final int PE_BUTTON_CLOUD_DOWN = 107;
        private static final int PE_BUTTON_CLOUD_UP = 108;
        /**
         * The submodule switch, on the overview only ({@link #pe$childRowShown()}). One id for one row, like the two above,
         * and above the eighteen role ids the table uses (a role row's id is its ordinal, so a button id that is not an
         * ordinal cannot be mistaken for one).
         */
        private static final int PE_BUTTON_CHILD_INHERIT = 113;
        /** The submodule section's entry, in the same row as the switch above and to its right. */
        private static final int PE_BUTTON_CHILD_MODULES = 114;
        /** The section's single page button, on its title line; it walks the pages and wraps. */
        private static final int PE_BUTTON_MODULE_PAGE = 115;
        /**
         * Role 28's two map steps, on the row under its three body lines. The payload is the direction ({@code -1} /
         * {@code +1}): which maps the block may offer is settled on the server, so the neighbour is picked there.
         */
        private static final int PE_BUTTON_SECOND_SELF_PREV = 116;
        private static final int PE_BUTTON_SECOND_SELF_NEXT = 117;
        private static final int PE_BUTTON_SECOND_SELF_CLEAR = 118;
        /**
         * Role 31's particle selector, one click per state: electron, neutron, proton, alpha, and back to the electron. The
         * payload is the next selector value and the state is the block's, so the click never has to be corrected locally.
         *
         * <p>The two ids sit above role 27's order button ({@link #PE_BUTTON_SPECTRAL_ORDER}, 119) and below the section's
         * rows ({@link #PE_BUTTON_MODULE_ROW}, 300) for the reason every control here is numbered: a role row's id is its
         * ordinal, so a control id that is not one can never be mistaken for a row.</p>
         */
        private static final int PE_BUTTON_BEAM_PARTICLE = 120;
        /**
         * Role 31's photon override: the toggle beside the selector, which makes the beam a photon whatever the selector
         * says ({@code PeQuantumBeam#pe$particleId}). The click sends the flipped value, so the label answers at once and
         * the packet confirms it.
         */
        private static final int PE_BUTTON_BEAM_PHOTON = 121;
        /**
         * Role 23's guaranteed spacetime switch, on the ceiling row's free right half (see {@link #PE_SPACETIME_BUTTON_X}).
         * The id is 122: 109..112 are role 23's own step buttons, 113..121 belong to other panes and 119 is role 27's
         * order row, so this is the next free number under the section's rows ({@link #PE_BUTTON_MODULE_ROW}, 300) - a
         * role row's id is its ordinal, so a control id that is not one can never be mistaken for a row.
         */
        private static final int PE_BUTTON_HARMONY_SPACETIME = 122;
        /**
         * Role 36's threshold steps, on body line 5 of its own pane: the two buttons the number walks, one
         * {@code PE_REACTOR_THRESHOLD_STEP} each. Ids 123 and 124 continue the control range above, for the reason every
         * control here carries one: a role row's id is its ordinal, so a control id that is not one can never be mistaken
         * for a row.
         */
        private static final int PE_BUTTON_REACTOR_THRESHOLD_DOWN = 123;
        private static final int PE_BUTTON_REACTOR_THRESHOLD_UP = 124;
        /** Role 36's overclock switch, on body line 7 of the same pane. */
        private static final int PE_BUTTON_REACTOR_OVERCLOCK = 125;
        /** Role 50's two clicks: {@code +1} puts the held pure daisies into the block's field, {@code -1} takes them back. */
        private static final int PE_BUTTON_DAISY_INSERT = 126;
        private static final int PE_BUTTON_DAISY_WITHDRAW = 127;
        /**
         * Row 44's two counts, one pair of clicks each: the left button puts the held flower in ({@code +1}), the right
         * one gives the whole count back ({@code -1}). Ten ids for the five counts of rows 44/45, because the operation
         * each click sends is the row's own ({@link MTEHatchProjectEBase#PE_OP_VACUUM_DAYBLOOM} and its four siblings) and
         * a pane that could not tell two counts apart would send the wrong one.
         */
        private static final int PE_BUTTON_VACUUM_DAYBLOOM_INSERT = 128;
        private static final int PE_BUTTON_VACUUM_DAYBLOOM_WITHDRAW = 129;
        private static final int PE_BUTTON_VACUUM_NIGHTSHADE_INSERT = 130;
        private static final int PE_BUTTON_VACUUM_NIGHTSHADE_WITHDRAW = 131;
        /** Row 45's three counts, on the same rule. */
        private static final int PE_BUTTON_ENDOFLAME_INSERT = 132;
        private static final int PE_BUTTON_ENDOFLAME_WITHDRAW = 133;
        private static final int PE_BUTTON_DANDELIFEON_INSERT = 134;
        private static final int PE_BUTTON_DANDELIFEON_WITHDRAW = 135;
        private static final int PE_BUTTON_OVERGROWTH_INSERT = 136;
        private static final int PE_BUTTON_OVERGROWTH_WITHDRAW = 137;
        /**
         * Role 57's five purchase rows, one id each in {@link PePcbUpgrade} ordinal order: the row the click names is the
         * payload of {@code PE_OP_PCB_INSTALL}, so the ids and the ordinals have to agree - {@link #PE_BUTTON_PCB_ROW} plus
         * the index is the id of that row's button.
         */
        private static final int PE_BUTTON_PCB_ROW = 138;
        /**
         * <b>Role 57's ten parameters, two runs of ids, because the handler resolves them differently.</b> A stepper names a
         * row and a direction: {@code PE_BUTTON_PCB_STEP + 2*index} is parameter {@code index}'s "-", {@code +1} its "+".
         * A flag names the flag itself: {@code PE_BUTTON_PCB_FLAG + index - PE_PARAM_G}. Every downstream decision - which
         * parameter, which sign - is derived from the id, so the layout only has to agree with these two runs.
         */
        private static final int PE_BUTTON_PCB_STEP = 143;
        private static final int PE_BUTTON_PCB_FLAG = 151;
        /**
         * Role 57's four preset buttons, one id each in {@link PePcbPresets} column order. The ids sit above the six flag
         * ids (151..156) and the click's payload is the column the id names, so the block re-resolves the row itself.
         */
        private static final int PE_BUTTON_PCB_PRESET = 157;
        /** Role 57's celestial switch: the one control only the celestial hatch draws. */
        private static final int PE_BUTTON_PCB_CELESTIAL = 161;
        /**
         * 角色 15 的「打开页面」按钮（op {@link MTEHatchProjectEBase#PE_OP_OPEN_GAS_CHAMBER}）：这一颗<b>替代</b>了原来的
         * 气路循环按钮（{@code 162}）。三态那个操作搬进了集气仓页面本身，面板只剩"看一眼状态 + 走去那一页"两件事，
         * 所以同一个状态不会在两处都能改。
         *
         * <p>它挂在按钮栏最上一格（{@code backY - 48}，与别的角色页的「打开页面」同一个位置），正文那五行一个像素都不
         * 让路（PLAN R10）：这一页的行数、行距与底部开关行都保持原样。</p>
         *
         * <p>{@code 162} 是 {@code 161} 之后、{@code 200} 之前第一个空闲 id（151..156 是 PCB 六个开关，157..160 是四个
         * 预设；162 原本是气路循环，现在归这一颗）。</p>
         */
        private static final int PE_BUTTON_OPEN_GAS_CHAMBER = 162;
        /**
         * 角色 63 的「打开页面」按钮（{@code 163}）：与集气仓那一颗同一个位置（{@code backY - 48}），发的是一条 op
         * （{@link MTEHatchProjectEBase#PE_OP_OPEN_OIL_FIELD}）。面板上没有 {@code Slot}，那一格耗材只能在页面里放。
         */
        private static final int PE_BUTTON_OPEN_OIL_FIELD = 163;
        /**
         * {@code HatchRole#NYAR_TOUCH_NET} 那一行右侧的白名单按钮（{@code 164}）：打开按频率共享的那一份筛选页
         * （{@code PEGTHatchGuiHandler#PE_GUI_NYAR_FILTER}）。频率不过线——页是服务端按方块上的 {@code pe$nyarFreq()}
         * 建的，两端由同一个方块建出同一份页。
         */
        private static final int PE_BUTTON_NYAR_FILTER = 164;
        private static final int PE_BUTTON_NYAR_INPUT = 165;
        private static final int PE_BUTTON_INPUT_ISOLATION = 166;
        /** 频率输入框的宽度：五行数字（{@code 32767} 是五位数）加一个插入符。 */
        private static final int PE_NYAR_FIELD_WIDTH = 42;
        /** 白名单按钮的宽度：只印一个词，够点就行——同一行还要摆得下输入框。 */
        private static final int PE_NYAR_BUTTON_WIDTH = 76;
        /** 那一行上输入框与按钮之间的缝，也用作按钮与行标签之间的缝。 */
        private static final int PE_NYAR_ROW_GAP = 4;
        /**
         * 那个簇收窄时的地板：输入框先缩到这个宽度，之后才轮到按钮缩（{@link #PE_NYAR_BUTTON_MIN}）。两个数一起决定
         * 这一行在窄窗口里还画不画得下——没有它们，右锚定的簇会直接压到行标签上，或者整簇跑到面板外面去。
         */
        private static final int PE_NYAR_FIELD_MIN = 20;
        /** 按钮的地板：再窄就点不中了，所以宁可让框先缩。 */
        private static final int PE_NYAR_BUTTON_MIN = 24;
        /**
         * 总览那一行为它自己的行按钮留的宽度：行按钮就是那一行的标签，控件簇再挤也不许挤进这条带里。详情页没有这条带
         * （那一行的标签是 {@code pe.gt.nyar.panel.frequency}，宽度由 {@code pe$nyarLabelWidth()} 实测）。
         */
        private static final int PE_NYAR_ROW_LABEL_MIN = 40;
        /** One stepper glyph: wide enough to hit, and the pair of them leaves a row's own text 172px at the nominal width. */
        private static final int PE_PCB_STEP_BUTTON_WIDTH = 24;
        /**
         * The stride of the parameter block: one button high, with no air between rows. That is what lets the pane carry
         * ten rows - the nine it always had plus the presets - inside the height it needed for nine 20-high ones.
         */
        private static final int PE_PCB_PARAM_ROW = 18;
        /**
         * The slots that block needs: three numbers, two captions, two button rows, the factors line - which carries the
         * host-side width note as well, one row less than the hint it replaced - the celestial switch where the block has
         * one, and the four presets under it.
         */
        private static final int PE_PCB_ROW_FINISH_CAPTION = 3;
        private static final int PE_PCB_ROW_FINISH = 4;
        private static final int PE_PCB_ROW_MATTER_CAPTION = 5;
        private static final int PE_PCB_ROW_MATTER = 6;
        /**
         * The factors line: the numbers, the width they were settled at and - with the celestial mode on - the note that
         * the width no longer takes part. It is the row the old width hint was folded into.
         */
        private static final int PE_PCB_ROW_FACTORS = 7;
        /** The celestial switch's row: under the factors line, on the one block that carries it. */
        private static final int PE_PCB_ROW_CELESTIAL = 8;
        /** The four presets, one row: under that switch, or on its row on the block that has none. */
        private static final int PE_PCB_ROW_PRESET = 9;
        /** The pair of clicks beside one count row of rows 44/45: a glyph wide enough to hit, one line high. */
        private static final int PE_MANA_BUTTON_WIDTH = 56;
        private static final int PE_MANA_BUTTON_HEIGHT = 18;
        /** The stride of those count rows: the button is 18 high and the row prints its number at the top of it. */
        private static final int PE_MANA_ROW = 22;
        private int secondSelfPage;
        /**
         * The body lines role 29's clonable list may use. Two is what the vertical budget affords: the pane's rows are the
         * title, this list, the active line and the reserved conflict line, and the button row then sits at
         * {@code bodyTop() + 60} - 20 pixels of button ending 32 pixels above the switch button on the shortest window this
         * panel is built for (240 tall, see {@code initGui}). A third list line would move the buttons to +72 and halve
         * that clearance, which is the margin the maintenance row was made to respect.
         */
        private static final int PE_SECOND_SELF_LIST_LINES = 2;
        /** The most table names the list prints over those lines; the rest are hidden behind an ellipsis. */
        private static final int PE_SECOND_SELF_LIST_MAX = 8;
        /**
         * Role 27's order step, cycling the two amplification orders ({@code PE_SPECTRAL_PARALLEL_FIRST} and
         * {@code PE_SPECTRAL_AMPLIFY_FIRST}). Above the three role 29 controls for the reason they carry ids of their own:
         * a role row's id is its ordinal, so a button id that is not one can never be mistaken for a row.
         */
        private static final int PE_BUTTON_SPECTRAL_ORDER = 119;
        /**
         * Ids of the section's own rows, one per module of the page ({@code PE_BUTTON_MODULE_ROW + index}). Above every
         * other id on this screen - the role rows are ordinals and the controls are 100..115 - so a row id can never be
         * mistaken for either.
         */
        private static final int PE_BUTTON_MODULE_ROW = 300;
        /** Rows the section draws per page; the second page exists only when the controller lists more than this. */
        private static final int PE_MODULE_ROWS_PER_PAGE = 8;
        private static final int PE_MODULE_ROW_HEIGHT = 14;
        /** Room above the section's first row: its title line and, under it, the count line. */
        private static final int PE_MODULE_HEADER_HEIGHT = 34;
        /** Room the section's own entry takes out of the overview's submodule row, on its right. */
        private static final int PE_MODULE_ENTRY_WIDTH = 64;
        /**
         * The body line of role 18's pane the text field occupies ({@code pe$bodyTop() + PE_DEBUG_FIELD_ROW * 12}, 12 high,
         * see {@code initGui}). The pane leaves that line empty on purpose, so the widget and the text never overlap.
         */
        private static final int PE_DEBUG_FIELD_ROW = 3;
        /**
         * The row of role 27's pane the exponent field occupies, counted from the first row the note text leaves free
         * ({@code pe$bodyLineTop(pe$noteRow(role) + PE_SPECTRAL_FIELD_ROW)}, 12 high, see {@code initGui}). The value line
         * sits on the free row itself and the range line two rows below it, so the field never moves under text that grew
         * a line: the note text pushes the whole block down instead.
         */
        private static final int PE_SPECTRAL_FIELD_ROW = 1;
        /**
         * The row of role 23's pane the ceiling field occupies, counted from the first row the note text leaves free, 12
         * high, see {@code initGui}. The harmony values line is on that free row itself, the field is one row under it and
         * its four step buttons start two rows under it; the numbers the field means are printed four and five rows under
         * it - all of them derived from {@code pe$noteRow(role)}, so longer note text moves the whole block rather than
         * landing on it.
         */
        private static final int PE_PARALLEL_FIELD_ROW = 1;
        /** How far right of the panel edge that field starts: the "ceiling" label sits at panel left + 4. */
        private static final int PE_PARALLEL_LABEL_WIDTH = 44;
        /** Wide enough for the largest legal ceiling typed bare: {@code 1073741824}. */
        private static final int PE_PARALLEL_FIELD_WIDTH = 78;
        /**
         * Where role 23's spacetime switch starts: right after the ceiling field on that field's own line, the only room
         * this pane leaves. A row of its own is impossible on the shortest window this panel is built for (240 tall): the
         * pane's two number lines are 6 and 7, i.e. y=140 and y=152, and the role switch starts at 168 ({@code height - 72},
         * see {@link #PE_PARALLEL_FIELD_ROW}). Its height is therefore the field's own line ({@link #PE_BODY_LINE_HEIGHT}),
         * so the row stays one line and cannot reach the four step buttons on the line under it.
         */
        private static final int PE_SPACETIME_BUTTON_X = 4 + PE_PARALLEL_LABEL_WIDTH + PE_PARALLEL_FIELD_WIDTH + 4;
        /**
         * How many number fields role 31's pane owns - energy, focus and frequency - in the order
         * {@link #PE_BEAM_FIELD_IDS} names their wire ids, one body line each starting at {@link #PE_BEAM_FIELD_ROW}.
         *
         * <p>Their own lines rather than one shared row, because each field carries a label of its own at panel left + 4
         * and the value has to stay readable next to it: three lines at 12 pixels are 36, and the pane still ends 40 pixels
         * above the switch on the shortest window this panel is built for (240 tall, see {@code initGui}).</p>
         */
        private static final int PE_BEAM_FIELD_SLOTS = 3;
        /** The wire id of each of those three slots, in layout order; see {@code MTEHatchProjectEBase.PE_BEAM_FIELD_*}. */
        private static final int[] PE_BEAM_FIELD_IDS = { MTEHatchProjectEBase.PE_BEAM_FIELD_ENERGY,
            MTEHatchProjectEBase.PE_BEAM_FIELD_FOCUS, MTEHatchProjectEBase.PE_BEAM_FIELD_FREQUENCY };
        /** The body line role 31's first field occupies; the second and third are one line each below it. */
        private static final int PE_BEAM_FIELD_ROW = 0;
        /** Body line of role 31's two override buttons, under the three fields and their hint line. */
        private static final int PE_BEAM_BUTTON_ROW = 4;
        /** How far right of the panel edge those three fields start: the labels sit at panel left + 4. */
        private static final int PE_BEAM_LABEL_WIDTH = 60;
        /** The body line role 32's single field occupies, under its hint line. */
        private static final int PE_OBSERVER_FIELD_ROW = 1;
        /**
         * The row role 24's slot starts on, counted from the first row the note text leaves free, 16 high: its icon and the
         * count sit on this row, the thread count on the next and the click rule on the one after. The offset is 0 because
         * the slot is the first thing this pane prints under the text; the row itself is never a constant, so a longer
         * celestial divergence note pushes the slot down instead of being drawn over.
         */
        private static final int PE_ASTRAL_SLOT_ROW = 0;
        /** How far right of the panel edge the slot's text starts: the icon is 16 wide and sits at panel left + 4. */
        private static final int PE_ASTRAL_TEXT_INSET = 24;
        /** Ordinary step of role 16's parameter, in computation units. */
        private static final int PE_COMPUTATION_STEP = 1000;
        /** Step while Shift is held. */
        private static final int PE_COMPUTATION_STEP_SHIFT = 10000;
        private static final int PE_BUTTON_DONE = 200;

        private static final int PE_PANEL_WIDTH = 236;
        private static final int PE_RAIL_GAP = 4;
        private static final int PE_PANEL_TOP = 22;
        /** Room the overview footer needs: paging (14), done (20), enable available (20). */
        private static final int PE_FOOTER_HEIGHT = 80;
        /**
         * Height of the overview's submodule switch row. It is taken out of the table area only on a block that is offered
         * the row ({@link #pe$rowsBottom()}), so a block without it keeps the table height it always had.
         */
        private static final int PE_CHILD_ROW_HEIGHT = 20;
        private static final int PE_ROW_HEIGHT = 19;
        /** The shared "the controller lists no module" rows, so an empty section holds no array of its own. */
        private static final PEGTHatchNetwork.ModuleRow[] PE_NO_MODULE_ROWS = new PEGTHatchNetwork.ModuleRow[0];
        /**
         * The one {@code RenderItem} this screen draws its single item with, created on the first draw. A
         * {@code GuiScreen} owns none - {@code itemRender} belongs to {@code GuiContainer} - and the pattern window of
         * this mod draws its cells with exactly this call, so the slot shows the item the way every other window does.
         */
        private static RenderItem pe$itemRender;

        private static final int PE_COLOR_PANEL = 0xC0202020;
        /**
         * English fallbacks for role 19's pane. A key this build has no translation for still shows words, which is the
         * same rule {@code lang(String, String)} applies to every other line of this panel.
         */
        private static final String PE_PARALLEL_BODY_FALLBACK = "Asks GregTech for up to 2^31 parallels; the machine's"
            + " own EU, inputs and output room decide what really runs.";
        private static final String PE_PARALLEL_OFF_FALLBACK = "bigParallel is off in gt_hatch.cfg - the machine keeps"
            + " GregTech's own parallel ceiling.";
        private static final String PE_PARALLEL_HOST_FALLBACK = "EU source: the host machine's own EU buffer.";
        private static final String PE_PARALLEL_THROUGHPUT_FALLBACK = "Duration: as fast as the resources allow.";
        private static final String PE_COLLAPSE_ON_FALLBACK = "Chanced outputs: exact expectation, no roll.";
        private static final String PE_COLLAPSE_OFF_FALLBACK = "Chanced outputs: GregTech's own roll.";
        private static final String PE_CERTAIN_ON_FALLBACK = "Chanced outputs: all of them guaranteed, no roll -"
            + " including the QFT and the Eye of Harmony.";
        private static final String PE_PARALLEL_EXACT_NOTE_FALLBACK = "This role needs parallels that make whole units:"
            + " if the inputs cannot fill one exact batch, the machine stops and says so - that is not a fault.";

        private static final int PE_COLOR_TEXT = 0xFFFFFF;        private static final int PE_COLOR_DIM = 0xA0A0A0;
        private static final int PE_COLOR_WARN = 0xFF5555;
        private static final int PE_COLOR_NOTICE = 0xFFCC55;
        /** Blue for the rare-air note lines ("an anomaly is detected"); orange is {@link #PE_COLOR_NOTICE}. */
        private static final int PE_COLOR_INFO = 0x66CCFF;
        private static final int PE_COLOR_GOOD = 0x60FF60;
        private static final int PE_COLOR_BAD = 0xFF6060;
        private static final int PE_COLOR_BODY = 0xE0E0E0;
        /** The frame of role 24's slot: one box of the same family as the panel behind it, one step lighter. */
        private static final int PE_COLOR_SLOT = 0x40FFFFFF;
        /**
         * 组网开启时压在样板输入总成那一行上的灰层：半透明的白，盖住彩色的行标签但不把它擦掉——它要读起来像"这一行
         * 现在不参与"，而不是像"这一行不存在"。
         */
        private static final int PE_COLOR_NYAR_VEIL = 0x60808080;

        /**
         * One line of a role pane's body. Every row of every pane is numbered in these ({@link #pe$drawBodyLine}), which
         * is also why the flavour row - a row the header owns - moves the body and every control hanging off it: the
         * panes count from {@link #pe$bodyTop()}, and that one adds the row in.
         */
        private static final int PE_BODY_LINE_HEIGHT = 12;
        /** Hues the flavour name walks through, one step per {@link #PE_FLAVOR_PHASE_MS}: five steps a second. */
        private static final int[] PE_FLAVOR_RAINBOW = { 0xFF5555, 0xFFAA00, 0xFFFF55, 0x55FF55, 0x55FFFF, 0x5555FF,
            0xFF55FF };
        private static final long PE_FLAVOR_PHASE_MS = 200L;
        /** Two glyphs to a hue: one hue per glyph flickers instead of reading as a gradient on a wide glyph. */
        private static final int PE_FLAVOR_GLYPHS_PER_HUE = 2;
        /** Alpha of the glow copy: bright enough to read over the panel, dim enough to stay under the crisp glyphs. */
        private static final int PE_FLAVOR_GLOW_ALPHA = 0x40;
        /** The label every flavour row starts with: one key, one colour, one draw - only the name after it is rainbow. */
        private static final String PE_FLAVOR_LABEL_KEY = "pe.gt.hatch.gui.recipe_flavor_label";
        private static final String PE_FLAVOR_LABEL_FALLBACK = "Available recipe: ";

        private final int tileX;
        private final int tileY;
        private final int tileZ;
        /** The supported roles of this block in ordinal order; also the order of the rail and of the table rows. */
        private final PEGTHatchRail rail;
        // The two role masks are long[] of HatchRole.words() words, like the block's own: one bit per row, row n in word
        // n >>> 6 at bit n & 63 (HatchRole.word()/bit()). Every test below goes through HatchRole.has/set/clear, which is
        // what keeps rows 64-66 off the bits of rows 0-2.
        private long[] registered;
        private long[] active;
        /** ME link flags of the tile at the moment the window opened, and how full its output cache is. */
        private final int meState;
        private final int meCache;
        /**
         * Role 16's parameter as the last open packet carried it. Not final: every click moves this copy by the step it
         * sends, so the number reacts immediately, and the server's answer (a fresh open packet, queued by
         * {@code PEGTHatchNetwork.RoleHandler}) replaces it with the clamped truth one round trip later.
         */
        private long computation;
        /**
         * Role 18's computation as the last open packet carried it. Never moved locally: the text field is the only editor,
         * and what it shows while unfocused is this number (see {@code pe$drawDebugDataPane}).
         */
        private long debugComputation;
        /**
         * Role 18's text field, on the pane that has one and nowhere else. Rebuilt on every layout with the text it keeps
         * ({@code pe$keepDebugText}), and drawn by its own pane rather than by the button list.
         */
        private GuiTextField debugField;
        /**
         * Role 27's exponent field, on the one notes pane that carries a widget and nowhere else. Rebuilt on every layout
         * with the text it keeps ({@code pe$hasSpectralField}), and drawn by its own pane rather than by the button list.
         */
        private GuiTextField spectralField;
        private GuiTextField atomField;
        private int atomMultiplier;
        private boolean inputIsolated;
        /**
         * Role 23's parallel ceiling field, on the notes pane that role owns and nowhere else. Rebuilt on every layout with
         * the text it keeps ({@code pe$hasParallelField}), and drawn by that pane rather than by the button list; the two
         * numbers it means are printed under it by {@code pe$drawParallelCeiling}.
         */
        private GuiTextField parallelField;
        /**
         * Role 31's three number fields, index parallel with {@link #PE_BEAM_FIELD_IDS}, and null on every other pane. Each
         * is rebuilt on every layout with the text it keeps while it is the one being typed into ({@code pe$keepBeamText}),
         * and each is drawn by its own pane rather than by the button list.
         */
        private GuiTextField[] beamFields;
        /** Role 32's one number field, null on every other pane. Same rules as the three above. */
        private GuiTextField observerField;
        /** Shared by the NT detail pane and the registered NT row on the overview. */
        private GuiTextField nyarField;
        /**
         * 那个方块现在的频率与组网开关，<b>两个都只来自 {@code NyarPanelMessage} 的答案</b>（以及打开面板时的一次
         * 只读请求）。客户端不自己算：频率在方块 NBT 里，开关是"角色启用 && 频率非零"，两者都由服务端给。
         */
        private int nyarFreq;
        private boolean nyarActive;
        /**
         * 上一次提交被拒（越界、空串、非数字）时为真：屏幕底部那行红字就是它，下一次成功提交或换页时清掉。输入框本身
         * 已经回退成方块的那个数，所以红字说的是"你输的东西没被接受"，而不是"现在的值是什么"。
         */
        private boolean nyarRejected;
        /** Read on open and after operations that can change the networking switch. */
        private boolean nyarAsked;
        private GuiButton nyarOpen;
        /**
         * 样板输入总成那一行在总览表里的矩形（{@code -1} = 这一页没有那一行）：组网开启时整行变灰用的就是它。
         */
        private int patternRowY = -1;
        /**
         * Roles 31 and 32's parameters as the last open packet carried them. Never moved locally except by the two override
         * buttons, which send the value they show: a number is only ever the block's, and a click the block refused is
         * corrected by the packet that answers it.
         */
        private int beamEnergy;
        private int beamFocus;
        private int beamFrequency;
        private int beamObserverFrequency;
        private int beamParticle;
        private boolean beamPhoton;
        private int harmonyTime;
        private int harmonyChance;
        /**
         * The submodule switch as the last open packet carried it; see {@link MTEHatchProjectEBase#pe$childInherit()}. The
         * click moves this copy and the absolute state follows in the packet, exactly like role 16's parameter - the open
         * packet the server answers with is what replaces the copy with the authoritative answer.
         */
        private boolean childInherit;
        /**
         * The submodule section's rows as the last open packet carried them, and the local copy of each row's switch:
         * the two are index parallel, exactly like the role masks next to them - a click moves the copy, the packet the
         * server re-pushes replaces both. Never rebuilt from a client side guess, because a client cannot resolve the
         * controller whose modules these are.
         */
        private PEGTHatchNetwork.ModuleRow[] moduleRows = PE_NO_MODULE_ROWS;
        private boolean[] moduleExcluded = new boolean[0];
        /** How full the block's exclusion list is, from the same packet; the section prints it against the block's cap. */
        private int childExcludeCount;
        /**
         * The block's five PCB factory grants as the last open packet carried them; see
         * {@link MTEHatchProjectEBase#pe$pcbUpgrades()}. Never moved locally: a purchase is answered by that packet, and the
         * five row buttons are drawn from this number alone.
         */
        private int pcbMask;
        /**
         * Role 57's ten PCB parameters as the last open packet carried them, in {@link PePcbParams}' two words, plus the
         * decoded set the pane prints and the six flag buttons are labelled from. Never moved locally either: the panel
         * sends an intent and the block answers with a fresh packet carrying what it actually stored, which is also how a
         * value clamped at an end of its range comes back to this side.
         */
        private int pcbParamsA;
        private int pcbParamsB;
        private PePcbParams pcbParams = new PePcbParams();
        /**
         * The line width the factors line below the parameter block is computed at, in tenths of a um as the open packet
         * carries it ({@link PEGTHatchNetwork#pe$packWUm}); {@code 0} means the block could not resolve a controller, and
         * the line then shows the formula's default width and says so. Only the host knows a width, which is why this is a
         * field of the packet and not something this side derives.
         */
        private int pcbWUm10;
        /**
         * Role 57's three non numeric facts as the open packet carries them ({@code MTEHatchProjectEBase#pe$pcbExtra}):
         * this block's flag policy, whether it carries the celestial switch and whether that switch is on. The policy is
         * what the two parameter words are decoded with - a celestial set may hold S and O at once, and a panel that
         * decoded it as a button group would hide one of them - and it is also what the two group captions say.
         */
        private int pcbExtra;
        /** Page of the submodule section; client local, like {@link #page} for the role table. */
        private int modulePage;
        /** Whether the submodule section is what is on screen; cleared by every rail selection. */
        private boolean modulePane;
        /**
         * Whether this block is offered the submodule switch at all: its supported mask holds a role some submodule can
         * inherit ({@code PeCelestialModules#pe$inheritsToSubmodules}). A property of the block, not of the panel, so it is
         * decided once in the constructor.
         */
        private final boolean childRow;
        /** Rail index of the selected role, or -1 for the overview. Client local: it never reaches the server. */
        private int selected = -1;
        private int page;
        /** Local only: the last action released a slot, so remind the player to re-check the machine. */
        private boolean released;

        Screen(int tileX, int tileY, int tileZ, long[] registered, long[] active, long[] supported, int meState,
            int meCache, long computation, long debugComputation, int harmonyTime, int harmonyChance, boolean childInherit,
            int childExcludeCount, PEGTHatchNetwork.ModuleRow[] moduleRows, int beamEnergy, int beamFocus,
            boolean beamPhoton, int beamParticle, int beamFrequency, int beamObserverFrequency, int pcbMask,
            int pcbParamsA, int pcbParamsB, int pcbWUm10, int pcbExtra, int atomMultiplier, boolean inputIsolated) {
            this.tileX = tileX;
            this.tileY = tileY;
            this.tileZ = tileZ;
            this.registered = HatchRole.copyMask(registered);
            this.active = HatchRole.copyMask(active);
            this.meState = meState;
            this.meCache = meCache;
            this.computation = computation;
            this.debugComputation = debugComputation;
            this.harmonyTime = harmonyTime;
            this.harmonyChance = harmonyChance;
            this.childInherit = childInherit;
            this.childExcludeCount = childExcludeCount;
            this.beamEnergy = beamEnergy;
            this.beamFocus = beamFocus;
            this.beamPhoton = beamPhoton;
            this.beamParticle = beamParticle;
            this.beamFrequency = beamFrequency;
            this.beamObserverFrequency = beamObserverFrequency;
            this.pcbMask = pcbMask;
            this.pcbWUm10 = pcbWUm10;
            // The policy first: it is what the two words are decoded with.
            this.pcbExtra = pcbExtra;
            this.atomMultiplier = atomMultiplier;
            this.inputIsolated = inputIsolated;
            pe$setPcbParams(pcbParamsA, pcbParamsB);
            pe$setModuleRows(moduleRows);
            this.childRow = PeCelestialModules.pe$inheritsToSubmodules(supported);
            this.rail = new PEGTHatchRail(supported);
        }

        PEGTHatchRail pe$rail() {
            return rail;
        }

        /** Whether this panel belongs to the block at these coordinates; the test behind {@link #openGui}. */
        boolean pe$isSameBlock(int x, int y, int z) {
            return tileX == x && tileY == y && tileZ == z;
        }

        /**
         * The numbers of a re-pushed open packet, applied to the panel that is already on screen. Only what the block owns
         * is replaced: role 16's parameter always, the submodule switch when it moved (which needs no re-layout, only a
         * fresh label), the two role masks when they moved (which is when the rail, the table and the pane buttons have to
         * be rebuilt), and the submodule rows whenever they arrive - a row toggle is answered with this packet, so that
         * whole window is rebuilt from it and the local copies of its switches are replaced by the server's answers.
         */
        void pe$updateState(long[] registered, long[] active, long computation, long debugComputation, int harmonyTime,
            int harmonyChance, boolean childInherit, int childExcludeCount, PEGTHatchNetwork.ModuleRow[] moduleRows,
            int beamEnergy, int beamFocus, boolean beamPhoton, int beamParticle, int beamFrequency,
            int beamObserverFrequency, int pcbMask, int pcbParamsA, int pcbParamsB, int pcbWUm10,
            int pcbExtra, int atomMultiplier, boolean inputIsolated) {
            this.atomMultiplier = atomMultiplier;
            if (atomField != null && !atomField.isFocused()) atomField.setText(pe$atomText());
            if (this.inputIsolated != inputIsolated) {
                this.inputIsolated = inputIsolated;
                refreshLabels();
            }
            this.beamEnergy = beamEnergy;
            // The width can move without anything else in this packet moving (the machine's roughness slider is its own
            // control), and the factors line is drawn from it, so it is taken here beside the parameters it multiplies.
            this.pcbWUm10 = pcbWUm10;
            this.beamFocus = beamFocus;
            this.beamParticle = beamParticle;
            this.beamFrequency = beamFrequency;
            this.beamObserverFrequency = beamObserverFrequency;
            // A purchase is answered by this packet and by nothing else, and the row buttons print the mask: they are
            // relabelled here, the rule the submodule rows and role 31's controls follow. No re-layout, because the five
            // buttons exist for as long as the pane is selected.
            if (this.pcbMask != pcbMask) {
                this.pcbMask = pcbMask;
                refreshLabels();
            }
            // A parameter change is answered by this packet too, and the ten controls print what they hold: the flags are
            // relabelled here and the four numbers the pane draws are read off the same fields, so one answer moves both.
            // The three facts beside them move the labels too (a group caption, the celestial button), so they are taken
            // first and a change in them is answered like a change of the parameters.
            final boolean extraMoved = this.pcbExtra != pcbExtra;
            this.pcbExtra = pcbExtra;
            if (this.pcbParamsA != pcbParamsA || this.pcbParamsB != pcbParamsB || extraMoved) {
                pe$setPcbParams(pcbParamsA, pcbParamsB);
                refreshLabels();
            }
            // The two overrides are the only labels a packet moves without a re-layout: their buttons are already on screen
            // and their text is the state, so the click and its answer have to show the same thing.
            if (this.beamPhoton != beamPhoton) {
                this.beamPhoton = beamPhoton;
                refreshLabels();
            }
            refreshBeamFields();
            this.harmonyTime = harmonyTime;
            this.harmonyChance = harmonyChance;
            this.childExcludeCount = childExcludeCount;
            pe$setModuleRows(moduleRows);
            if (this.childInherit != childInherit) {
                this.childInherit = childInherit;
                refreshLabels();
            }
            this.computation = computation;
            this.debugComputation = debugComputation;
            // A focused field keeps what the player is typing; an unfocused one is the block's number, which is what makes
            // the answer to a submit visible without a second packet.
            if (debugField != null && !debugField.isFocused()) debugField.setText(Long.toString(debugComputation));
            if (!HatchRole.same(this.registered, registered) || !HatchRole.same(this.active, active)) {
                if (pe$isActive(HatchRole.NYAR_TOUCH_NET) != HatchRole.has(active, HatchRole.NYAR_TOUCH_NET)) {
                    nyarAsked = false;
                }
                this.registered = HatchRole.copyMask(registered);
                this.active = HatchRole.copyMask(active);
                initGui();
            } else if (pe$pane() == PE_PANE_MODULES) {
                // The rows themselves are the packet's answer to the click that caused this re-push, so the section is
                // rebuilt from them; that is what makes a toggle visible - and a refused one visible as unchanged -
                // without reopening the window. Nothing else on this screen holds state a rebuild could lose: the
                // section has no text field.
                initGui();
            }
        }

        /**
         * Replaces the section's rows and their local switch copies together, so the two arrays can never drift apart;
         * see {@link #moduleExcluded} for why the copy exists at all.
         */
        private void pe$setModuleRows(PEGTHatchNetwork.ModuleRow[] rows) {
            moduleRows = rows == null ? PE_NO_MODULE_ROWS : rows;
            moduleExcluded = new boolean[moduleRows.length];
            for (int i = 0; i < moduleRows.length; i++) moduleExcluded[i] = moduleRows[i].pe$excluded();
            final int pages = pe$modulePageCount();
            if (modulePage >= pages) modulePage = pages - 1;
            if (modulePage < 0) modulePage = 0;
        }

        long[] pe$registered() {
            return registered;
        }

        long[] pe$active() {
            return active;
        }

        int pe$selected() {
            return selected;
        }

        /**
         * Selection coming back from the pattern window's own rail; the pattern pane is not re-opened from here, because
         * that window is already on screen. A role this block has not enabled is selected like any other - viewing is
         * not enabling, and its own pane says which line of the view switches it on.
         */
        void pe$selectFromRail(int index) {
            pe$select(index, false);
            initGui();
        }

        // ---------------------------------------------------------------- geometry

        /** Rail and panel are one column pair, centred: the rail never drifts away from the pane it belongs to. */
        private int pe$railLeft() {
            final int total = PEGTHatchRail.WIDTH + PE_RAIL_GAP + PE_PANEL_WIDTH;
            return Math.max(2, width / 2 - total / 2);
        }

        private int pe$panelLeft() {
            return pe$railLeft() + PEGTHatchRail.WIDTH + PE_RAIL_GAP;
        }

        private int pe$panelRight() {
            return Math.min(width - 2, pe$panelLeft() + PE_PANEL_WIDTH);
        }

        private int pe$panelWidth() {
            return Math.max(80, pe$panelRight() - pe$panelLeft());
        }

        private int pe$panelTop() {
            return PE_PANEL_TOP;
        }

        /** The panel leaves one line free under itself for the window-wide hint. */
        private int pe$panelBottom() {
            return height - 20;
        }

        private int pe$rowsBottom() {
            return pe$isolationRowTop();
        }

        private int pe$isolationRowTop() {
            return pe$childRowTop() + (pe$childRowShown() ? 0 : PE_CHILD_ROW_HEIGHT) - 24;
        }

        /** The row of the submodule switch, between the table and the footer's own buttons. */
        private int pe$childRowTop() {
            return pe$panelBottom() - PE_FOOTER_HEIGHT - PE_CHILD_ROW_HEIGHT;
        }

        /**
         * Whether the submodule switch is on screen: the overview of a block that carries at least one inheritable role.
         * Every other window - a role's own pane, and the overview of a block whose roles no submodule can inherit - keeps
         * the layout it had, since there is nothing there for the switch to decide.
         */
        private boolean pe$childRowShown() {
            return childRow && pe$pane() == PE_PANE_OVERVIEW;
        }

        /** Room the two line heading of an overview needs before the table starts. */
        private int pe$rowsTop() {
            return pe$panelTop() + (pe$overviewTopLine() ? 30 : 16);
        }

        private int pe$rowsPerPage() {
            return Math.max(1, (pe$rowsBottom() - pe$rowsTop()) / PE_ROW_HEIGHT);
        }

        private int pe$pageCount() {
            return Math.max(1, (rail.size() + pe$rowsPerPage() - 1) / pe$rowsPerPage());
        }

        private boolean pe$overviewTopLine() {
            return HatchRole.isEmpty(registered);
        }

        // ---------------------------------------------------------------- state machine

        private HatchRole pe$selectedRole() {
            return rail.role(selected);
        }

        private int pe$pane() {
            // The submodule section is not a role, so it is decided before the rail is asked: the list is shown while no
            // rail index is selected at all.
            if (modulePane) return PE_PANE_MODULES;
            final HatchRole role = pe$selectedRole();
            if (role == null) return PE_PANE_OVERVIEW;
            if (role == HatchRole.NYAR_TOUCH_NET) return PE_PANE_NYAR;
            if (role == HatchRole.PATTERN_INPUT) return PE_PANE_PATTERN;
            if (role == HatchRole.ME_OUTPUT_BUS) return PE_PANE_ME;
            if (role == HatchRole.MANUAL_INPUT_4X4) return PE_PANE_MANUAL;
            if (role == HatchRole.DUAL_INPUT_ME) return PE_PANE_STOCKING;
            if (role == HatchRole.MAINTENANCE) return PE_PANE_MAINTENANCE;
            if (role == HatchRole.CLOUD_CLIENT) return PE_PANE_CLOUD_CLIENT;
            if (role == HatchRole.DEBUG_DATA_HATCH) return PE_PANE_DEBUG_DATA;
            if (role == HatchRole.INFINITE_PARALLEL) return PE_PANE_INFINITE_PARALLEL;
            // Before the notes list: role 28 has a pane with controls of its own, and a row that also matched
            // pe$hasNotes would otherwise be answered with the plain two lines.
            if (role == HatchRole.SECOND_SELF_STACK) return PE_PANE_SECOND_SELF;
            // The two quantum rows before the notes list, on the same rule role 28 is: both have parameters of their own
            // (pe$hasNotes answers true for them as well, because their port exists), and a pane that only prints two lines
            // could not edit one.
            if (role == HatchRole.QUANTUM_BEAM_EMITTER) return PE_PANE_QUANTUM_EMITTER;
            if (role == HatchRole.QUANTUM_BEAM_OBSERVER) return PE_PANE_QUANTUM_OBSERVER;
            // Role 50 before the notes list: its pane prints the field's status line and carries the two clicks, which a
            // pane of two note lines could not do.
            if (role == HatchRole.PURE_DAISY_FIELD) return PE_PANE_DAISY_FIELD;
            // Role 51 on the same rule: its pane prints the block's status line, which a pane of two note lines cannot.
            if (role == HatchRole.VIOLENT_MOON) return PE_PANE_VIOLENT_MOON;
            // Rows 44-46 on that same rule, and each has a reason of its own: 44 and 45 print counts the pane must also
            // be able to move, 46 prints the one line that says whether the pool pass is happening at all.
            if (role == HatchRole.MANA_VACUUM_DARK) return PE_PANE_MANA_VACUUM;
            if (role == HatchRole.ENDOFLAME_ARRAY_RED) return PE_PANE_ENDOFLAME;
            if (role == HatchRole.CELESTIAL_MANA_OVERFLOW) return PE_PANE_CELESTIAL;
            // 行 47/48/49 同样在备注列表之前：三条行各自有方块镜像的状态行，两行笔记的窗格印不出来。
            if (role == HatchRole.SAGE_ALCHEMY_RED) return PE_PANE_ALCHEMY_CHAMBER;
            if (role == HatchRole.SOLAR_TRANSMUTE_CELESTIAL) return PE_PANE_ALCHEMY_CHAMBER;
            if (role == HatchRole.GAIA_NIGHTMARE) return PE_PANE_GAIA_NIGHTMARE;
            // 两个神秘时代核心同样在备注列表之前：两条行各有方块端口的状态行，两行笔记的窗格印不出来。
            if (role == HatchRole.AURA_CORE_ARCANE) return PE_PANE_ARCANE_CHAMBER;
            if (role == HatchRole.AURA_CORE_CRUCIBLE) return PE_PANE_CRUCIBLE_CHAMBER;
            // 注魔矩阵同样在备注列表之前：两条计数行与方块镜像的状态行，两行笔记的窗格印不出来。
            if (role == HatchRole.INFUSION_MATRIX_CELESTIAL) return PE_PANE_INFUSION_MATRIX;
            // 角色 55/56：两行各一族一个窗格，控制与数据都在各自的页上。
            if (role == HatchRole.NODE_ANCHOR_CELESTIAL) return PE_PANE_NODE_ANCHOR;
            if (role == HatchRole.RESEARCH_TABLE_CELESTIAL) return PE_PANE_HEAVENLY_RESEARCH;
            // Role 57 before the notes list on the same rule as the rows above: it sells five rows of its own.
            if (role == HatchRole.PCB_FACTORY) return PE_PANE_PCB;
            // 两个蜂巢仓同样在备注列表之前：林业状态与三行种群是两行笔记印不出来的东西。
            if (role == HatchRole.BEE_EDEN_RED || role == HatchRole.BEE_PARADISE_PAN) return PE_PANE_BEE;
            // 行 61/62 同样在备注列表之前：两行各有自己的槽（一行真持有、一行纯虚拟），而"两行笔记"画不出格子，
            // 也印不出"这个槽归方块所有"这类必须说的话。
            if (role == HatchRole.BIOSPHERE_RED) return PE_PANE_BIOSPHERE;
            if (role == HatchRole.HEAVEN_PLAN_PAN) return PE_PANE_HEAVEN;
            // 角色 15 同样在备注列表之前：三档数字、免堵口径、气路状态与标记名都不是两行笔记画得出来的东西，
            // 而这一页还要挂一颗「打开页面」按钮（PE_BUTTON_OPEN_GAS_CHAMBER），备注页没有按钮位。
            if (role == HatchRole.AIR_INTAKE) return PE_PANE_AIR_INTAKE;
            // 角色 63：与角色 15 同一条理由——三档数字、作用范围与耗材都不是两行笔记画得出来的东西，而且这一页也要挂
            // 一颗「打开页面」按钮（PE_BUTTON_OPEN_OIL_FIELD），备注页没有按钮位。
            if (role == HatchRole.OIL_FIELD_GUARD) return PE_PANE_OIL_FIELD;
            if (pe$hasNotes(role)) return PE_PANE_NOTES;
            return PE_PANE_PLACEHOLDER;
        }

        /**
         * The roles whose port exists and whose pane is therefore its own two note lines instead of the placeholder.
         * Gated on {@link HatchRole#implemented()} as well: a row this build does not fill must keep saying so, whatever
         * its pane would be, and none of these thirty-six has a container page ({@link #pe$hasPage}) or a parameter pane
         * to switch to.
         */
        private static boolean pe$hasNotes(HatchRole role) {
            if (role == null || !role.implemented()) return false;
            switch (role) {
                case CATALYST:
                case BULK_CATALYST:
                case DATA_ORB:
                case DATA_ACCESS:
                case UNCERTAINTY_PARSER:
                case WATER_INTAKE:
                // Roles 5 and 7 are finished ports with nothing to configure: the fluid output and the muffler are the
                // host's own output and exhaust, so their pane is one sentence each instead of a "not provided" label.
                case ME_OUTPUT_HATCH:
                case MUFFLER:
                case CLOUD_SERVER:
                case PROBABILITY_COLLAPSE:
                case MULTIVERSE_COLLAPSE:
                case COSMIC_ENERGY:
                case BOUNDLESS_HARMONY:
                case CELESTIAL_DIVERGENCE:
                case SPACETIME_STASIS:
                case HYPERSPACETIME_BOOST:
                case SPECTRAL_DECOMPOSITION:
                case ATOM_SPECTRAL:
                // The hot ingot pair: one row per rewrite of the host's product, and one sentence per row, because the
                // header above already carries the state and the switch is already dimmed while the rival is on.
                case HOT_INGOT_ZERO_COOLING:
                case HOT_INGOT_HEAT_TRANSFER:
                // The petrochemical trio: neither a container page nor a parameter - their panes are the four recipes,
                // the arbitration and the two numbers that hold for all three (the body and hint keys say which).
                case PETROCHEM_DARK_MATTER:
                case PETROCHEM_RED_MATTER:
                case PETROCHEM_PAN_GALACTIC:
                    return true;
                // The IC2 reactor trio: no GT list, no port, no container page - the pane is their status rows (plus role
                // 36's two parameters), which is more than the placeholder could say and exactly what pe$hasNotes is for.
                case SELF_CONTROL_REACTOR:
                case MOX_REACTOR_DREAM:
                case PHONON_CIRCULATION:
                    return true;
                // The BloodMagic four: same rule as the reactor trio - no GT list, no port that GT collects, no container
                // page - so their pane is the body and the hint of the row, and the two status rows are phase 2's.
                case BLOOD_TIDE_DARK_MATTER:
                case ALTAR_OVERCLOCK_RED_MATTER:
                case AMONK_HEART_PAN_GALACTIC:
                case STAR_CRUSHING_PAN_GALACTIC:
                    return true;
                // 两个蜂巢仓（57/58）：同样是"没有 GT 列表、端口私有"的一族——它们的窗格是林业状态、三行种群与状态句，
                // 页面则装着格子与六个页签。写在这里是为了让 {@code pe$hasNotes} 对这两行的答案与它们的窗格一致。
                case BEE_EDEN_RED:
                case BEE_PARADISE_PAN:
                    return true;
                // 行 60：连续统化——没有 port、没有容器页、也没有可编辑参数，窗格就是这一行的 body 与 hint；
                // 档位不在这里选，标题自己按方块分档（HatchRole#displayName 读 pe.gt.hatch.role.<block>.*）。
                case CONTINUUM_MECHANICS:
                    return true;
                // 行 64/65/66（波次 25 的三行）：端口自己进了 GT 的标准列表，可编辑参数一个也没有，所以窗格仍是这一行的
                // body 与 hint（keys 由 pe$noteKey 按枚举名生成：pe.gt.hatch.gui.<role>_body / _hint）。<b>但三行各自还有
                // 一页容器缓存</b>（{@link #pe$hasPage}：64 的 121 格物品、65 与 66 各 25 个流体罐），所以备注页上还有一颗
                // 「打开页面」按钮——pe$noteBlockHeight 因此为这三行留出那 24px，"备注页没有按钮位"这个前提在它们身上
                // 不再成立。
                case WIRELESS_SEND_BUS:
                case MANUAL_FLUID_INPUT:
                case WIRELESS_SEND_HATCH:
                    return true;
                default:
                    return false;
            }
        }

        /**
         * Lang key of one note line: the role named as its enum constant, lower case, so no table lives in the code.
         *
         * <p><b>按方块覆盖 → 全局回落（PLAN §3.8 第 8 条 / §0.0 覆盖 1）。</b>先问
         * {@code <role>_<suffix>.<block token>}（{@code air_intake_body.dark_matter} 这一类），只有那一条<b>真的有一份
         * 翻译</b>时才用它；没有就回落到全局的 {@code <role>_<suffix>}。于是"三档进气仓各自一句说明"完全由两份 lang
         * 文件决定，代码里没有档位开关，而没写覆盖的几十行角色一个字都不变（`lang()` 的三态——没键 / 空串 / 键等于
         * 返回值——就是 StatCollector 的"没有翻译"）。</p>
         *
         * <p><b>为什么这里返回 key 而不是文本。</b>四个调用点的取法不一样：一个要走
         * {@code StatCollector.translateToLocal}、另一个要走带英文兜底的 {@code lang(key, fallback)}。返回 key 让每
         * 一处保留自己的兜底策略；"覆盖有没有"这件事只在这一个地方判定，所以四处不可能判出四种答案。</p>
         *
         * <p>名字那一半不在这里：它走 {@link HatchRole#displayName(String)}（键 {@code pe.gt.hatch.role.<block>.<suffix>}），
         * 那是同一套"按方块覆盖"的既有机制，本方法只补 body/hint 这一半。</p>
         */
        private String pe$noteKey(HatchRole role, String suffix) {
            if (role == null) return "pe.gt.hatch.gui.placeholder";
            final String base = "pe.gt.hatch.gui." + role.name()
                .toLowerCase(Locale.ROOT) + "_" + suffix;
            final String token = pe$roleBlockToken();
            if (token.isEmpty()) return base;
            final String perBlock = base + "." + token;
            return lang(perBlock, "").isEmpty() ? base : perBlock;
        }

        /** The roles whose pane opens a container page of its own ({@link PEGTHatchPatternContainer}). */
        private boolean pe$hasPage(HatchRole role) {
            // 40/41 也在这里：红物质那 64 格物品组和天界那 256 个编码样板组各自有一页，
            // 页面 id 见 PEGTHatchGuiHandler#guiIdOf，少了这两个分支面板上就永远不出现"打开"按钮。
            return role == HatchRole.PATTERN_INPUT || role == HatchRole.MANUAL_INPUT_4X4
                || role == HatchRole.DUAL_INPUT_ME
                || role == HatchRole.MAINTENANCE
                || role == HatchRole.ALTAR_OVERCLOCK_RED_MATTER
                || role == HatchRole.AMONK_HEART_PAN_GALACTIC
                || role == HatchRole.STAR_CRUSHING_PAN_GALACTIC
                // 角色 50 的 64 格料槽也是一页：没有这一行，面板上永远不会出现"打开页面"。
                || role == HatchRole.PURE_DAISY_FIELD
                // 角色 51 的机器槽与样板区同样是一页（{@code Constants#PEGT_VIOLENT_MOON_GUI}）。
                || role == HatchRole.VIOLENT_MOON
                // 角色 45 的两个 64 格料仓（燃料 / 启命英格子）是同一页的两页（{@code Constants#PEGT_ENDOFLAME_GUI}）。
                // 角色 44 和 46 不在这里：它们没有端口，也就没有格子可开（它们的窗格就是全部界面）。
                || role == HatchRole.ENDOFLAME_ARRAY_RED
                // 行 47/48 的 3x9 幽灵样板区（27 / 54 格）各自是一页：两个 id，同一族。
                || role == HatchRole.SAGE_ALCHEMY_RED
                || role == HatchRole.SOLAR_TRANSMUTE_CELESTIAL
                // 行 49 的十格真物品（卡塔纳 + 九格输入）是一页；没有这一行，面板上永远不会出现"打开页面"。
                || role == HatchRole.GAIA_NIGHTMARE
                // 两个神秘时代核心的区页（{@code Constants#PEGT_ARCANE_GUI} / {@code PEGT_CRUCIBLE_GUI}）：一区一页。
                || role == HatchRole.AURA_CORE_ARCANE
                || role == HatchRole.AURA_CORE_CRUCIBLE
                // 角色 54 的 11 格结构区与 5 页样板（{@code Constants#PEGT_INFUSION_GUI}）：少了这一行，
                // 面板上永远不会出现"打开页面"，那 5 页也就没有入口。
                || role == HatchRole.INFUSION_MATRIX_CELESTIAL
                // 角色 55/56 各一格一页（{@code Constants#PEGT_NODE_ANCHOR_GUI} / {@code PEGT_RESEARCH_GUI}）：
                // 少了这两行，面板上永远不会出现“打开页面”，55 的类型列表与六个开关就没有入口。
                || role == HatchRole.NODE_ANCHOR_CELESTIAL
                || role == HatchRole.RESEARCH_TABLE_CELESTIAL
                // 角色 57/58 的十格 / 九格与六个页签都在一页上（{@code Constants#PEGT_BEE_GUI}，两行共用一个 id）：
                // 少了这两行，面板上永远不会出现"打开页面"，那六个页签也就没有入口。
                || role == HatchRole.BEE_EDEN_RED
                || role == HatchRole.BEE_PARADISE_PAN
                // 角色 61/62 的放射材料格与四个幽灵培养皿格都在页上（{@code Constants#PEGT_BIOVAT_GUI}）：这一页有玩家背包，
                // 所以格子能放东西、NEI 也能把物品拖进来——面板那块自绘屏幕两样都没有，这正是把它们搬到页上的原因。
                // 少了这两行，面板上永远不会出现"打开页面"，那五个格子也就没有入口。
                || role == HatchRole.BIOSPHERE_RED
                || role == HatchRole.HEAVEN_PLAN_PAN
                // 波次 25 的三行各一页：64 的 121 格物品缓存（{@code PE_GUI_WIRELESS_SEND_BUS}）、65 与 66 的 25 个
                // 流体罐（{@code PE_GUI_MANUAL_FLUID} / {@code PE_GUI_WIRELESS_SEND_HATCH}）。少了这三行，面板上永远
                // 不会出现"打开页面"，玩家的物品/流体也就没有手动取放的入口——用户实机提的正是这个。
                || role == HatchRole.WIRELESS_SEND_BUS
                || role == HatchRole.MANUAL_FLUID_INPUT
                || role == HatchRole.WIRELESS_SEND_HATCH;
        }

        /** Selecting a rail index; {@code openPattern} fires the list request for the pattern role, never the wheel. */
        private void pe$select(int index, boolean openPattern) {
            // Every rail selection leaves the submodule section: the rail is the overview's list of roles, and one window
            // is shown at a time.
            modulePane = false;
            if (index < 0 || index >= rail.size()) {
                selected = -1;
                return;
            }
            selected = index;
            if (openPattern && rail.role(index) == HatchRole.PATTERN_INPUT) pe$requestPattern();
        }

        /** Asks the server to open the pattern bus container; it answers only while role 1 is registered and on. */
        private void pe$requestPattern() {
            if (!pe$isOn(HatchRole.PATTERN_INPUT)) return;
            PEGTHatchNetwork.requestOpenPattern(tileX, tileY, tileZ);
        }

        /**
         * Asks the server to open the page of roles 2, 3 and 8; it answers only while that role is registered and on
         * ({@link PEGTHatchGuiHandler#pe$mayOpen}), and it builds the window itself, so the client never picks an id.
         */
        private void pe$requestPage(HatchRole role) {
            if (role == null || !pe$isOn(role)) return;
            PEGTHatchNetwork.requestOpenPage(tileX, tileY, tileZ, role.ordinal());
        }

        /**
         * 角色 15 的集气仓页面：一条 op（{@link MTEHatchProjectEBase#PE_OP_OPEN_GAS_CHAMBER}）交给服务端，方块自己
         * 重新解支持位、距离与坐标后开窗。这里<b>不</b>判断角色开关——那一页是方块自己的读数台，标记格在角色关着时也
         * 必须能放/取（这正是它从样板窗口搬出来的理由）。
         */
        private void pe$requestGasChamber() {
            PEGTHatchNetwork.sendOp(
                tileX,
                tileY,
                tileZ,
                HatchRole.AIR_INTAKE.ordinal(),
                MTEHatchProjectEBase.PE_OP_OPEN_GAS_CHAMBER);
        }

        /**
         * 角色 63 的页面请求：一条 op 交给服务端，方块自己重新解支持位、距离与坐标后开窗。与集气仓那一颗同一条形状，
         * 这里同样<b>不</b>判断角色开关——那一格耗材要能在角色开着之前先放进去。
         */
        private void pe$requestOilField() {
            PEGTHatchNetwork.sendOp(
                tileX,
                tileY,
                tileZ,
                HatchRole.OIL_FIELD_GUARD.ordinal(),
                MTEHatchProjectEBase.PE_OP_OPEN_OIL_FIELD);
        }

        private boolean pe$isRegistered(HatchRole role) {
            return HatchRole.has(registered, role) || (nyarActive && PeNyarNet.provides(role));
        }

        private boolean pe$isActive(HatchRole role) {
            return PeNyarNet.effective(role, HatchRole.has(active, role), nyarActive);
        }

        /** Managed switches retain their standalone values while the subnet supplies the effective state. */
        private boolean pe$nyarManaged(HatchRole role) {
            return PeNyarNet.managed(role, nyarActive);
        }

        private boolean pe$blocked(HatchRole role) {
            if (pe$nyarManaged(role)) return false;
            if (role == null) return false;
            final HatchRole rival = MTEHatchProjectEBase.pe$rival(role);
            return rival != null && !pe$isActive(role) && HatchRole.has(active, rival);
        }

        /** Whether any row on this screen is refused right now, i.e. whether the conflict line has something to say. */
        private boolean pe$anyBlocked() {
            for (HatchRole role : HatchRole.values()) {
                if (participates(role) && pe$blocked(role)) return true;
            }
            return false;
        }

        /** Whether this screen would show a row for that role at all. */
        private boolean participates(HatchRole role) {
            return role != null && role.implemented() && rail.indexOf(role) >= 0;
        }

        /**
         * Switched on: the active bit on a row this block can hold - the client half of
         * {@code MTEHatchProjectEBase#pe$roleEnabled}, which is the master switch folded with that very bit (registration
         * is a different question). A detached row, the IC2 reactor trio, is never registered - it owns no GT slot and
         * reaches no GT list - so that row is asked for the active bit alone; on every other row this is unchanged.
         */
        private boolean pe$isOn(HatchRole role) {
            return pe$isActive(role) && (pe$isRegistered(role) || pe$detached(role));
        }

        /**
         * Rail click: show that role's pane. A role this block has not enabled is <b>viewed, never switched on</b> - its
         * pane carries the "switch it on in the overview first" line and the switch itself.
         */
        private void pe$clickRail(int mouseX, int mouseY) {
            final int index = rail.indexAt(pe$railLeft(), mouseX, mouseY, pe$panelTop(), pe$panelBottom());
            if (index < 0) return;
            pe$select(index, true);
            initGui();
        }

        /** Rail wheel or arrow key: walk the rail and show that role's pane. Never fires the pattern request. */
        private void pe$step(int delta) {
            final int next = rail.step(selected, delta);
            if (next < 0) return;
            if (atomField != null && atomField.isFocused()) pe$submitAtomMultiplier();
            pe$select(next, false);
            initGui();
        }

        private boolean pe$cursorInRail(int mouseX) {
            return rail.inRail(pe$railLeft(), mouseX);
        }

        // ---------------------------------------------------------------- widgets

        @Override
        public void initGui() {
            final String draft = nyarField != null && nyarField.isFocused() ? nyarField.getText() : null;
            nyarField = null;
            nyarOpen = null;
            patternRowY = -1;
            pe$layout();
            if (nyarField == null) nyarRejected = false;
            else if (draft != null) {
                nyarField.setText(draft);
                nyarField.setFocused(true);
            }
            if (!nyarAsked && rail.indexOf(HatchRole.NYAR_TOUCH_NET) >= 0) {
                nyarAsked = true;
                PEGTHatchNetwork.NyarFreqMessage.pe$send(tileX, tileY, tileZ, 0);
            }
        }

        private void pe$layout() {
            buttonList.clear();
            final GuiTextField previousAtomField = atomField;
            atomField = null;
            final int left = pe$panelLeft();
            final int w = pe$panelWidth();
            if (pe$pane() == PE_PANE_OVERVIEW) {
                pe$initOverview(left, w);
                return;
            }
            if (pe$pane() == PE_PANE_MODULES) {
                pe$initModules(left, w);
                return;
            }
            final int backY = pe$panelBottom() - 28;
            buttonList.add(
                new GuiButton(
                    PE_BUTTON_BACK,
                    left,
                    backY,
                    w,
                    20,
                    StatCollector.translateToLocal("pe.gt.hatch.gui.back_overview")));
            final HatchRole role = pe$selectedRole();
            if (role == HatchRole.ATOM_SPECTRAL && pe$isRegistered(role)) {
                final boolean editing = previousAtomField != null && previousAtomField.isFocused();
                atomField = new GuiTextField(Minecraft.getMinecraft().fontRenderer, left + 4,
                    pe$bodyLineTop(pe$noteRow(role) + 1), w - 8, 12);
                atomField.setMaxStringLength(5);
                atomField.setText(editing ? previousAtomField.getText() : pe$atomText());
                atomField.setFocused(editing);
            }
            final GuiButton toggle = new GuiButton(
                PE_BUTTON_TOGGLE,
                left,
                backY - 24,
                w,
                20,
                StatCollector.translateToLocal(
                    pe$isActive(role) ? "pe.gt.hatch.gui.toggle_off" : "pe.gt.hatch.gui.toggle_on"));
            // The same rule as the row of the overview: a switch the block refuses is not offered.
            toggle.enabled = !pe$blocked(role) && !pe$nyarManaged(role);
            buttonList.add(toggle);
            if (pe$pane() == PE_PANE_PATTERN && pe$isOn(role)) {
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_OPEN_PATTERN,
                        left,
                        backY - 48,
                        w,
                        20,
                        lang("pe.gt.pattern.gui.open", "Open pattern bus")));
            }
            if (pe$hasPage(role) && pe$pane() != PE_PANE_PATTERN && pe$isOn(role)) {
                // A role that is only registered has nothing to show yet: the page would hold no slots, so the button
                // only appears once the role is switched on. The pane says how to get there.
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_OPEN_PAGE,
                        left,
                        backY - 48,
                        w,
                        20,
                        lang("pe.gt.hatch.gui.open_page", "Open page")));
            }
            if (pe$pane() == PE_PANE_NYAR) pe$initNyarRow(left, pe$bodyLineTop(2), w);
            if (pe$pane() == PE_PANE_NYAR && nyarActive) {
                buttonList.add(new GuiButton(PE_BUTTON_NYAR_INPUT, left, backY - 48, w, 20,
                    HatchRole.DUAL_INPUT_ME.displayName(pe$roleBlockToken())));
            }
            if (pe$pane() == PE_PANE_OIL_FIELD) {
                // 角色 63 的页面：一格耗材槽（暗物质 / 红物质 / Klein Star Omega）+ 只读读数。按钮与集气仓那一颗同一位置。
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_OPEN_OIL_FIELD,
                        left,
                        backY - 48,
                        w,
                        20,
                        lang("pe.gt.hatch.gui.open_page", "Open page")));
            }
            if (pe$pane() == PE_PANE_DAISY_FIELD && pe$isRegistered(role)) {
                // 两个方向就在状态行下面：左边把手上白雏菊放进田里，右边把整份退回手上。只在行已登记时给按钮——
                // 一株没进过田的行没什么可取回的，而关掉（DISABLE）后登记位仍在，所以取回按钮在关机状态下依然可用。
                final int y = pe$bodyLineTop(1);
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_DAISY_INSERT,
                        left,
                        y,
                        w / 2 - 2,
                        20,
                        lang("pe.gt.hatch.gui.daisy_field_insert", "Put the held daisies in")));
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_DAISY_WITHDRAW,
                        left + w / 2 + 2,
                        y,
                        w / 2 - 2,
                        20,
                        lang("pe.gt.hatch.gui.daisy_field_withdraw", "Take the daisies back")));
            }
            if (pe$pane() == PE_PANE_MANA_VACUUM && pe$isRegistered(role)) {
                // 两个数各一对按钮，就挂在各自那一行上（行高见 pe$manaCountTop）：左边放进手上那一朵，右边退回整份。
                // 只在行已登记时给按钮，与白雏菊那一页同一条规则——关掉（DISABLE）后登记位仍在，退回按钮因此一直可用。
                pe$addManaCountButtons(left, w, 0, PE_BUTTON_VACUUM_DAYBLOOM_INSERT,
                    PE_BUTTON_VACUUM_DAYBLOOM_WITHDRAW, "pe.gt.hatch.gui.vacuum_daybloom_insert",
                    "pe.gt.hatch.gui.vacuum_daybloom_withdraw");
                pe$addManaCountButtons(left, w, 1, PE_BUTTON_VACUUM_NIGHTSHADE_INSERT,
                    PE_BUTTON_VACUUM_NIGHTSHADE_WITHDRAW, "pe.gt.hatch.gui.vacuum_nightshade_insert",
                    "pe.gt.hatch.gui.vacuum_nightshade_withdraw");
            }
            if (pe$pane() == PE_PANE_ENDOFLAME && pe$isRegistered(role)) {
                // 三个数的六对按钮同理；两行端口（燃料 / 启命英格子）走的是页面按钮，不在这个窗格里。
                pe$addManaCountButtons(left, w, 0, PE_BUTTON_ENDOFLAME_INSERT, PE_BUTTON_ENDOFLAME_WITHDRAW,
                    "pe.gt.hatch.gui.endoflame_insert", "pe.gt.hatch.gui.endoflame_withdraw");
                pe$addManaCountButtons(left, w, 1, PE_BUTTON_DANDELIFEON_INSERT, PE_BUTTON_DANDELIFEON_WITHDRAW,
                    "pe.gt.hatch.gui.endoflame_dandelifeon_insert", "pe.gt.hatch.gui.endoflame_dandelifeon_withdraw");
                pe$addManaCountButtons(left, w, 2, PE_BUTTON_OVERGROWTH_INSERT, PE_BUTTON_OVERGROWTH_WITHDRAW,
                    "pe.gt.hatch.gui.endoflame_seed_insert", "pe.gt.hatch.gui.endoflame_seed_withdraw");
            }
            if (role == HatchRole.BOUNDLESS_HARMONY && pe$isRegistered(role)) {
                // Two rows under the note text: the values line and the ceiling field sit above these four buttons.
                final int y = pe$bodyLineTop(pe$noteRow(role) + 2);
                buttonList.add(new GuiButton(109, left, y, 48, 20, "t -"));
                buttonList.add(new GuiButton(110, left + 52, y, 48, 20, "t +"));
                buttonList.add(new GuiButton(111, left + 104, y, 48, 20, "% -"));
                buttonList.add(new GuiButton(112, left + 156, y, 48, 20, "% +"));
                // The spacetime switch shares the ceiling field's line (see PE_SPACETIME_BUTTON_X): same row, same height,
                // so it costs the pane no second line and the two numbers under the field stay where they are.
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_HARMONY_SPACETIME,
                        left + PE_SPACETIME_BUTTON_X,
                        pe$bodyLineTop(pe$noteRow(role) + PE_PARALLEL_FIELD_ROW),
                        w - PE_SPACETIME_BUTTON_X - 4,
                        PE_BODY_LINE_HEIGHT,
                        pe$harmonySpacetimeLabel()));
            }
            if (pe$pane() == PE_PANE_AIR_INTAKE) {
                // 集气仓页面：角色 15 自己的容器页（真标记格 + 只读读数 + 气路三态按钮）。按钮在按钮栏最上一格，
                // 正文五行在它上面，所以不占正文预算、也不压到底部开关行（PLAN R10）。
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_OPEN_GAS_CHAMBER,
                        left,
                        backY - 48,
                        w,
                        20,
                        lang("pe.gt.hatch.gui.open_page", "Open page")));
            }
            if (pe$pane() == PE_PANE_SECOND_SELF && pe$isRegistered(role)) {
                // The claim only exists once the port does, and the two controls only exist while there is a table to
                // step to: the host's list minus the one it already runs. Gating on "the host has a table" instead drew
                // a `>` on a machine whose whole list is that one table - the host answered a name, the steppable list
                // was empty, and the press did nothing. The row is derived from the pane's rows
                // (pe$secondSelfButtonTop), never from a fixed offset - that is the shape the maintenance row had to be
                // repaired into after a body line grew above it.
                final int y = pe$secondSelfButtonTop();
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_SECOND_SELF_PREV,
                        left,
                        y,
                        24,
                        20,
                        lang("pe.gt.hatch.gui.second_self_prev", "\u25C0")));
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_SECOND_SELF_NEXT,
                        left + 28,
                        y,
                        24,
                        20,
                        lang("pe.gt.hatch.gui.second_self_next", "\u25B6")));
                buttonList.add(new GuiButton(PE_BUTTON_SECOND_SELF_CLEAR, left + 56, y, w - 56, 20,
                    lang("pe.gt.hatch.gui.second_self_clear", "Release claim")));
            }
            if (pe$pane() == PE_PANE_NOTES && role == HatchRole.SELF_CONTROL_REACTOR && pe$isOn(role)) {
                // Role 36's three controls, under the three rows pe$drawDetachedStatus fills (link/heat, then the threshold
                // line): the two steps of the threshold three rows under the note text and the overclock switch five rows
                // under it. Both offsets are derived from pe$noteRow(role), so the note text above them may grow without
                // either row landing on it - and pe$noteBlockHeight keeps the room for exactly this block.
                final int stepY = pe$bodyLineTop(pe$noteRow(role) + 3);
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_REACTOR_THRESHOLD_DOWN,
                        left,
                        stepY,
                        40,
                        20,
                        lang("pe.gt.hatch.gui.ic2_threshold_down", "-")));
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_REACTOR_THRESHOLD_UP,
                        left + 44,
                        stepY,
                        40,
                        20,
                        lang("pe.gt.hatch.gui.ic2_threshold_up", "+")));
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_REACTOR_OVERCLOCK,
                        left,
                        pe$bodyLineTop(pe$noteRow(role) + 5),
                        w,
                        20,
                        pe$reactorOverclockLabel()));
            }
            if (pe$pane() == PE_PANE_NOTES && pe$hasSpectralField(role)) {
                // Role 27's order row. The pane owns the three rows under the note text (the value, the exponent field and
                // the range), so the row takes the fourth - and pe$noteBlockHeight counts it in when the note text above it
                // is measured, so a longer note does not push it off the pane.
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_SPECTRAL_ORDER,
                        left,
                        pe$bodyLineTop(pe$noteRow(role) + 3),
                        w,
                        20,
                        pe$spectralOrderLabel()));
            }
            if (pe$pane() == PE_PANE_CLOUD_CLIENT && pe$isRegistered(role)) {
                // The one parameter edited on this screen instead of a container page: two steps around the number, which
                // the pane prints between them (see pe$drawCloudPane for the line layout they reserve).
                final int y = pe$bodyTop() + 24;
                buttonList.add(new GuiButton(PE_BUTTON_CLOUD_DOWN, left, y, 40, 20, "-"));
                buttonList.add(new GuiButton(PE_BUTTON_CLOUD_UP, left + w - 40, y, 40, 20, "+"));
            }
            if (pe$pane() == PE_PANE_PCB && pe$isRegistered(role)) {
                // The five rows of role 57, on the line under the pane's own one and 22 apart (18 high, 4 of air): the
                // label is the state, so a purchase relabels them without a re-layout (refreshLabels).
                for (int i = 0; i < PePcbUpgrade.values().length; i++) {
                    final GuiButton row = new GuiButton(PE_BUTTON_PCB_ROW + i, left, pe$pcbRowTop(i), w, 18, pe$pcbLabel(i));
                    row.enabled = pe$pcbRowEnabled(PePcbUpgrade.byIndex(i));
                    buttonList.add(row);
                }
                // The ten parameters, under the five rows: the same gate, so a block whose row is off shows none of them.
                pe$initPcbParams(left, w);
                // The preset row at the very bottom of the pane, and the celestial switch above it where the block has one.
                pe$initPcbPresets(left, w);
            }
            if (pe$pane() == PE_PANE_QUANTUM_EMITTER && pe$isRegistered(role)) {
                // The two controls under role 31's three fields: the particle selector, and the photon override beside it.
                // The selector is disabled while the override is on, because that is exactly what the override means - the
                // block reads the selector only while the toggle is off (PeQuantumBeam#pe$particleId), so offering a click
                // that changes nothing would be the panel lying about the block.
                final int beamButtonY = pe$bodyTop() + PE_BEAM_BUTTON_ROW * PE_BODY_LINE_HEIGHT;
                final int half = (w - 4) / 2;
                final GuiButton particle = new GuiButton(
                    PE_BUTTON_BEAM_PARTICLE,
                    left,
                    beamButtonY,
                    half,
                    20,
                    pe$particleLabel());
                particle.enabled = !beamPhoton;
                buttonList.add(particle);
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_BEAM_PHOTON,
                        left + half + 4,
                        beamButtonY,
                        w - half - 4,
                        20,
                        pe$photonLabel()));
            }
            if (pe$pane() == PE_PANE_DEBUG_DATA && pe$isRegistered(role)) {
                // Role 18's parameter is typed, not stepped: one field on its own body line, rebuilt with the text the player
                // is in the middle of (a re-layout must not invent a number, see pe$updateState).
                final String kept = debugField != null && debugField.isFocused() ? debugField.getText()
                    : Long.toString(debugComputation);
                // The font renderer is passed in explicitly: the inherited field is only filled once the screen has a world,
                // and a text field built before that would draw with null. 1.7.10's constructor takes no id (compare
                // PEGTHatchPatternGui.pe$stockField).
                debugField = new GuiTextField(
                    Minecraft.getMinecraft().fontRenderer,
                    left + 4,
                    pe$bodyTop() + PE_DEBUG_FIELD_ROW * 12,
                    w - 8,
                    12);
                // 19 digits is the longest long this field can hold; the block parses the number itself, so this is a
                // comfort limit and not the range (the same budget the stocking fields use).
                debugField.setMaxStringLength(19);
                debugField.setText(kept == null ? "" : kept);
                spectralField = null;
                parallelField = null;
                beamFields = null;
                observerField = null;
            } else if (pe$hasSpectralField(role)) {
                // Role 27's parameter is typed as well, and the same rule holds: a re-layout keeps what the player is in the
                // middle of typing (it must not invent a number), and an unfocused field shows the block's exponent.
                final String kept = spectralField != null && spectralField.isFocused() ? spectralField.getText()
                    : pe$spectralText();
                // Five characters hold every text this field accepts - "1", "1.5", "1.25", "0.50" .. "1.50". What the text
                // means, and where the range is, is the block's answer, so this is a comfort limit and not the range.
                spectralField = new GuiTextField(
                    Minecraft.getMinecraft().fontRenderer,
                    left + 4,
                    pe$bodyLineTop(pe$noteRow(role) + PE_SPECTRAL_FIELD_ROW),
                    w - 8,
                    12);
                spectralField.setMaxStringLength(5);
                spectralField.setText(kept == null ? "" : kept);
                debugField = null;
                parallelField = null;
                beamFields = null;
                observerField = null;
            } else if (pe$hasParallelField(role)) {
                // Role 23's ceiling is typed for the same reason role 27's exponent is: a text field has nothing to step. A
                // re-layout keeps what the player is in the middle of ({@code pe$updateState} can rebuild this screen when a
                // role bit moves), and an unfocused field shows the block's number, which the description packet refreshes.
                final String kept = parallelField != null && parallelField.isFocused() ? parallelField.getText()
                    : pe$parallelText();
                // The field holds the number bare - no separators - because it is also the text the player types back into
                // it; the grouped form is what the line underneath prints.
                parallelField = new GuiTextField(
                    Minecraft.getMinecraft().fontRenderer,
                    left + 4 + PE_PARALLEL_LABEL_WIDTH,
                    pe$bodyLineTop(pe$noteRow(role) + PE_PARALLEL_FIELD_ROW),
                    PE_PARALLEL_FIELD_WIDTH,
                    12);
                parallelField.setMaxStringLength(10);
                parallelField.setText(kept == null ? "" : kept);
                debugField = null;
                spectralField = null;
                beamFields = null;
                observerField = null;
            } else if (pe$pane() == PE_PANE_QUANTUM_EMITTER && pe$isRegistered(role)) {
                // Role 31's three numbers are typed for the same reason role 18's is: none of them is a count of anything,
                // so there is nothing to step. Each keeps the text of the field being typed into and shows the block's
                // number otherwise (see pe$keepBeamText), and each sits on its own body line so its label stays readable.
                final GuiTextField[] kept = beamFields;
                beamFields = new GuiTextField[PE_BEAM_FIELD_SLOTS];
                for (int i = 0; i < PE_BEAM_FIELD_SLOTS; i++) {
                    final GuiTextField previous = kept == null || kept.length != PE_BEAM_FIELD_SLOTS ? null : kept[i];
                    beamFields[i] = new GuiTextField(
                        Minecraft.getMinecraft().fontRenderer,
                        left + 4 + PE_BEAM_LABEL_WIDTH,
                        pe$bodyTop() + (PE_BEAM_FIELD_ROW + i) * PE_BODY_LINE_HEIGHT,
                        w - 8 - PE_BEAM_LABEL_WIDTH,
                        PE_BODY_LINE_HEIGHT);
                    // Four digits is the longest legal value of the three (7500 keV); what the text means, and where the
                    // range is, is the block's answer, so this is a comfort limit and not the range.
                    beamFields[i].setMaxStringLength(4);
                    beamFields[i]
                        .setText(previous != null && previous.isFocused() ? previous.getText() : pe$beamText(i));
                }
                debugField = null;
                spectralField = null;
                parallelField = null;
                observerField = null;
            } else if (pe$pane() == PE_PANE_QUANTUM_OBSERVER && pe$isRegistered(role)) {
                // Role 32 has one parameter and no second line: the same field, one row lower than its hint line.
                final String keptObserver = observerField != null && observerField.isFocused() ? observerField.getText()
                    : Integer.toString(beamObserverFrequency);
                observerField = new GuiTextField(
                    Minecraft.getMinecraft().fontRenderer,
                    left + 4 + PE_BEAM_LABEL_WIDTH,
                    pe$bodyTop() + PE_OBSERVER_FIELD_ROW * PE_BODY_LINE_HEIGHT,
                    w - 8 - PE_BEAM_LABEL_WIDTH,
                    PE_BODY_LINE_HEIGHT);
                observerField.setMaxStringLength(2);
                observerField.setText(keptObserver == null ? "" : keptObserver);
                debugField = null;
                spectralField = null;
                parallelField = null;
                beamFields = null;
            } else {
                debugField = null;
                spectralField = null;
                parallelField = null;
                beamFields = null;
                observerField = null;
            }
        }

        /** Where the submodule section's rows start: under its title line and the count line beneath it. */
        private int pe$moduleRowsTop() {
            return pe$panelTop() + PE_MODULE_HEADER_HEIGHT;
        }

        /** Pages of the section, from the rows the last open packet carried; never {@code 0}, like the role table's. */
        private int pe$modulePageCount() {
            return Math.max(1, (moduleRows.length + PE_MODULE_ROWS_PER_PAGE - 1) / PE_MODULE_ROWS_PER_PAGE);
        }

        /**
         * The submodule section's window: one row per submodule of the page, the page button on the title line when there
         * is more than one page, and the way back to the overview. Rows are buttons like the role table's, so a click is
         * one widget and the hit test is the widget's own.
         *
         * <p>The eight rows of a page start at {@code pe$moduleRowsTop()} (panel top + 34) and are 16 apart, so the last
         * one ends 162 under the panel top; the way back starts at {@code pe$panelBottom() - 28}, i.e. 48 under the window
         * bottom. On the shortest window this panel is built for - 240 tall, 1080p at GUI scale 3 - that leaves eight
         * pixels between the last row and the button, which is why the page count is a constant here and not a second
         * layout calculation like the role table's.</p>
         */
        private void pe$initModules(int left, int w) {
            int top = pe$moduleRowsTop();
            final int from = modulePage * PE_MODULE_ROWS_PER_PAGE;
            final int to = Math.min(moduleRows.length, from + PE_MODULE_ROWS_PER_PAGE);
            for (int i = from; i < to; i++) {
                buttonList.add(
                    new GuiButton(PE_BUTTON_MODULE_ROW + i, left, top, w, PE_MODULE_ROW_HEIGHT, pe$moduleLabel(i)));
                top += PE_MODULE_ROW_HEIGHT + 2;
            }
            final int pages = pe$modulePageCount();
            if (pages > 1) {
                // One button that walks the pages and wraps, on the title line: the footer's line belongs to the way back,
                // and a second pager down there would be a second thing to press for a list this GUI caps at two pages.
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_MODULE_PAGE,
                        left + w - PE_MODULE_ENTRY_WIDTH,
                        pe$panelTop() + 2,
                        PE_MODULE_ENTRY_WIDTH,
                        14,
                        (modulePage + 1) + " / " + pages));
            }
            buttonList.add(
                new GuiButton(
                    PE_BUTTON_BACK,
                    left,
                    pe$panelBottom() - 28,
                    w,
                    20,
                    StatCollector.translateToLocal("pe.gt.hatch.gui.back_overview")));
        }

        /**
         * One row's label: the module's name as the server resolved it, its controller block's coordinates, and the state
         * the row's switch shows. Clipped to the panel because a button does not clip its own text and the name is
         * whatever a module class calls itself.
         */
        private String pe$moduleLabel(int index) {
            final PEGTHatchNetwork.ModuleRow row = moduleRows[index];
            final String text = row.pe$name() + "  [" + row.pe$x() + ", " + row.pe$y() + ", " + row.pe$z() + "]  "
                + (moduleExcluded[index] ? lang("pe.gt.hatch.gui.child_module_off", "not inherited")
                    : lang("pe.gt.hatch.gui.child_module_on", "inherited"));
            // The renderer is taken from the client rather than the inherited field: this runs from initGui, and the
            // field is only filled once the screen has a world (the same reason the two text fields name it explicitly).
            return Minecraft.getMinecraft().fontRenderer.trimStringToWidth(text, pe$panelWidth() - 8);
        }

        /**
         * One click of a submodule row: the local copy flips first and the absolute state follows in the packet, the shape
         * {@code pe$flipChildInherit} gives the master row. The open packet the server answers with replaces the copy with
         * the authoritative answer - which is what corrects a click the block refused, the one that would have been the
         * (PE_CHILD_EXCLUDE_MAX + 1)th excluded position.
         */
        private void pe$flipChildExcluded(int index) {
            if (index < 0 || index >= moduleRows.length) return;
            moduleExcluded[index] = !moduleExcluded[index];
            final PEGTHatchNetwork.ModuleRow row = moduleRows[index];
            PEGTHatchNetwork.sendSubmodule(tileX, tileY, tileZ, row.pe$x(), row.pe$y(), row.pe$z(), moduleExcluded[index]);
            refreshLabels();
        }

        /** The section's title and its count line; the rows themselves are the buttons {@link #pe$initModules} adds. */
        private void pe$drawModulePane() {
            final int left = pe$panelLeft() + 4;
            fontRendererObj
                .drawString(lang("pe.gt.hatch.gui.child_modules_title", "Submodules"), left, pe$panelTop() + 4, PE_COLOR_TEXT);
            if (moduleRows.length == 0) {
                // A controller that lists nothing gets one line and no box: an empty list is an answer, not a fault.
                fontRendererObj.drawString(
                    lang("pe.gt.hatch.gui.child_modules_empty", "No connected submodules"),
                    left,
                    pe$moduleRowsTop(),
                    PE_COLOR_WARN);
                return;
            }
            final boolean full = childExcludeCount >= MTEHatchProjectEBase.PE_CHILD_EXCLUDE_MAX;
            fontRendererObj.drawString(
                full
                    ? lang(
                        "pe.gt.hatch.gui.child_modules_full",
                        "The exclusion list is full: a new exclusion is refused until one is switched back on")
                    : childExcludeCount + " / " + MTEHatchProjectEBase.PE_CHILD_EXCLUDE_MAX,
                left,
                pe$panelTop() + 16,
                full ? PE_COLOR_WARN : PE_COLOR_DIM);
        }

        /**
         * 那一行右侧的两件控件：频率输入框与白名单按钮。两者都由面板右边界往回摆，但左边界是行标签的右边——详情页那一
         * 行左边印着 {@code pe.gt.nyar.panel.frequency}，总览那一行的左边则是这一行自己的按钮。
         *
         * <p><b>为什么宽度要算而不能写死。</b>右锚定的 {@code left + w - 122} 只在标称宽度成立：{@code pe$panelWidth()}
         * 的地板是 80，而 {@code pe$panelRight()} 在窄窗口里被 {@code width - 2} 顶住（{@code width < 266} 时
         * {@code w = width - 30}），于是标签与框各按各的锚点落位，窗口一窄就叠在一起，再窄一点框还整块跑到面板左边
         * 去。这里把标签带算成一个数（{@link #pe$nyarLabelWidth()}，量的与画的是同一次测量），再把簇从右往左收：
         * 框先缩到地板，然后才轮到按钮。标称宽度下三个数与原式逐像素相同——236 的面板里框仍在 {@code left + 114}、
         * 按钮仍在 {@code left + 160}。</p>
         */
        private void pe$initNyarRow(int left, int top, int w) {
            // 详情页给标签留出它自己那一条带；总览那一行的标签是行按钮本身，控件从面板左边起算，但至少留出那条带的宽度。
            final int contentLeft = pe$pane() == PE_PANE_NYAR ? left + 4 + pe$nyarLabelWidth() + PE_NYAR_ROW_GAP
                : left + PE_NYAR_ROW_LABEL_MIN;
            final int right = left + w;
            // 按钮先让到"框的地板"右边，框再吃掉剩下的宽度：这是窄窗口里"先缩框、再缩按钮"的那一半。
            final int buttonWidth = Math.max(
                PE_NYAR_BUTTON_MIN,
                Math.min(PE_NYAR_BUTTON_WIDTH, right - contentLeft - PE_NYAR_FIELD_MIN - PE_NYAR_ROW_GAP));
            nyarOpen = new GuiButton(
                PE_BUTTON_NYAR_FILTER,
                right - buttonWidth,
                top,
                buttonWidth,
                16,
                lang("pe.gt.nyar.panel.open_filter", "Stock / Filter"));
            nyarOpen.enabled = nyarFreq >= PeNyarNet.PE_MIN_FREQ;
            buttonList.add(nyarOpen);
            final int fieldRight = nyarOpen.xPosition - PE_NYAR_ROW_GAP;
            final int fieldWidth = Math.max(
                PE_NYAR_FIELD_MIN,
                Math.min(PE_NYAR_FIELD_WIDTH, fieldRight - contentLeft));
            nyarField = new GuiTextField(
                Minecraft.getMinecraft().fontRenderer,
                fieldRight - fieldWidth,
                top + 2,
                fieldWidth,
                12);
            // 五位是这一行的全部合法值（1..32767）；范围由提交这一侧与方块两处把关，这里只是方便。
            nyarField.setMaxStringLength(5);
            nyarField.setText(pe$nyarText());
        }

        /**
         * 详情页那一行左边的标签，原样：布局（{@link #pe$initNyarRow} 的标签带）与绘制（{@code pe$drawNyarPane}）
         * 读同一个字符串，所以两个数永远不会是两种语言。
         */
        private String pe$nyarLabel() {
            return lang("pe.gt.nyar.panel.frequency", "Frequency");
        }

        /**
         * 那条标签带占多宽：量的是当前语言下真正要画的字，所以换语言不会把它自己推进框里。上限是面板的一半——剩下
         * 的宽度要留给框和按钮，标签再长也只在极端情况下被裁（裁由 {@code pe$drawNyarPane} 那一次 trim 完成）。
         */
        private int pe$nyarLabelWidth() {
            final FontRenderer font = Minecraft.getMinecraft().fontRenderer;
            if (font == null) return 0;
            return Math.min(font.getStringWidth(pe$nyarLabel()), Math.max(0, pe$panelWidth() / 2 - 4));
        }

        /** 那一行现在该印的频率文本：没有频率就是空串，于是框里是空的而不是一个假的 0。 */
        private String pe$nyarText() {
            return nyarFreq >= PeNyarNet.PE_MIN_FREQ ? Integer.toString(nyarFreq) : "";
        }

        /** 行标签按按钮的宽度裁一次：整行文字不裁剪，会压到同一行的输入框上。 */
        private String pe$fitLabel(HatchRole role, int width) {
            final FontRenderer font = Minecraft.getMinecraft().fontRenderer;
            final String full = label(role);
            return font == null ? full : font.trimStringToWidth(full, Math.max(8, width - 4));
        }

        /** 频率框的命中框；这一页没有那一行时恒为假。 */
        private boolean pe$insideNyarField(int mouseX, int mouseY) {
            if (nyarField == null) return false;
            return mouseX >= nyarField.xPosition && mouseX < nyarField.xPosition + nyarField.width
                && mouseY >= nyarField.yPosition && mouseY < nyarField.yPosition + nyarField.height;
        }

        /**
         * 提交频率框里的文本。三条出路，与其它输入框同一条规矩：空串、非数字、越界一律<b>回退成方块现在的值</b>并在
         * 屏幕底部留一行红字说明没被接受。
         *
         * <p><b>越界按拒绝处理，而不是夹紧。</b>把 {@code 32768} 悄悄改成 {@code 32767} 会让方块加入一个玩家从没打算
         * 加入的组——频率是这一行唯一的身份，与把 {@code 0} 夹成 {@code 1} 是同一类风险，所以两者都拒。真正落库的
         * 夹紧在服务端（{@code NyarFreqHandler} 走 {@code PeNyarNet.pe$clamp}），所以手改的包仍然有界。</p>
         */
        private void pe$submitNyarFrequency() {
            if (nyarField == null) return;
            final String text = nyarField.getText() == null ? "" : nyarField.getText().trim();
            nyarField.setFocused(false);
            if (text.isEmpty()) {
                nyarRejected = true;
                nyarField.setText(pe$nyarText());
                return;
            }
            final int value;
            try {
                value = Integer.parseInt(text);
            } catch (NumberFormatException notANumber) {
                nyarRejected = true;
                nyarField.setText(pe$nyarText());
                return;
            }
            if (value < PeNyarNet.PE_MIN_FREQ || value > PeNyarNet.PE_MAX_FREQ) {
                nyarRejected = true;
                nyarField.setText(pe$nyarText());
                return;
            }
            nyarRejected = false;
            if (value == nyarFreq) {
                nyarField.setText(pe$nyarText());
                return;
            }
            // 打出去的值先留在框里：方块的答案是这条消息的回复，所以被拒或被夹紧的号码由服务端纠正，不由这一侧猜。
            PEGTHatchNetwork.NyarFreqMessage.pe$send(tileX, tileY, tileZ, value);
        }

        /** 服务端那一条答案（或打开面板时那次只读）落到面板上：频率、开关，以及跟着开关走的灰显标签。 */
        void pe$setNyar(boolean active, int freq) {
            final boolean moved = nyarActive != active || nyarFreq != freq;
            nyarActive = active;
            nyarFreq = freq;
            if (nyarOpen != null) nyarOpen.enabled = freq >= PeNyarNet.PE_MIN_FREQ;
            if (freq >= PeNyarNet.PE_MIN_FREQ) nyarRejected = false;
            if (nyarField != null && !nyarField.isFocused()) nyarField.setText(pe$nyarText());
            // Rebuild the input shortcut and effective I/O switches after the server confirms the frequency.
            if (moved) initGui();
        }

        private void pe$drawNyarOverlay(int mouseX, int mouseY) {
            if (nyarField != null) nyarField.drawTextBox();
            if (nyarRejected) {
                drawCenteredString(
                    fontRendererObj,
                    lang("pe.gt.nyar.panel.invalid", "Frequency must be 1..32767 - not stored"),
                    width / 2,
                    height - 36,
                    PE_COLOR_WARN);
            }
            if (!nyarActive) return;
            if (patternRowY >= 0) {
                // 样板行的原始开关保留，组网期间由服务端停用。
                Gui.drawRect(pe$panelLeft(), patternRowY, pe$panelRight(), patternRowY + 16, PE_COLOR_NYAR_VEIL);
                if (mouseX >= pe$panelLeft() && mouseX < pe$panelRight()
                    && mouseY >= patternRowY
                    && mouseY < patternRowY + 16) {
                    final List<String> lines = new ArrayList<>(1);
                    lines.add(
                        lang(
                            "pe.gt.nyar.panel.pattern_off",
                            "Line networking is on: the pattern input bus is disabled"));
                    drawHoveringText(lines, mouseX, mouseY, fontRendererObj);
                }
            }
        }

        private void pe$initOverview(int left, int w) {
            final int perPage = pe$rowsPerPage();
            final int pages = pe$pageCount();
            if (page >= pages) page = pages - 1;
            if (page < 0) page = 0;
            int top = pe$rowsTop();
            final int from = page * perPage;
            final int to = Math.min(rail.size(), from + perPage);
            for (int i = from; i < to; i++) {
                final HatchRole role = rail.role(i);
                // 组网那一行右侧要摆频率输入框和白名单按钮，所以它自己的按钮收窄；标签也按剩下的宽度裁一次，
                // 因为 drawCenteredString 不裁剪，长名字会直接压到输入框上（裁的是显示，不是印出来的状态）。
                final boolean nyarRow = role == HatchRole.NYAR_TOUCH_NET && pe$isRegistered(role);
                // 先摆控件，再拿它们**真正落到的左边界**去裁这一行的按钮：两个数各算一遍（原来是 w - 122 与 Math.max(40)
                // 各说各话），窄窗口里就会各自漂开，行按钮压到框上。
                if (nyarRow) {
                    pe$initNyarRow(left, top, w);
                }
                final int rowWidth = nyarRow ? Math.max(0, nyarField.xPosition - left - PE_NYAR_ROW_GAP) : w;
                // A row id is the role ordinal: the same number the mask bit and the packet use.
                final GuiButton row = new GuiButton(
                    role.ordinal(),
                    left,
                    top,
                    rowWidth,
                    16,
                    nyarRow ? pe$fitLabel(role, rowWidth) : label(role));
                // Greyed out when the block would refuse the switch: the server's answer, shown before the click is sent.
                row.enabled = !pe$blocked(role) && !pe$nyarManaged(role);
                buttonList.add(row);
                if (role == HatchRole.PATTERN_INPUT) patternRowY = top;
                top += PE_ROW_HEIGHT;
            }
            final int bottom = pe$panelBottom();
            buttonList.add(new GuiButton(PE_BUTTON_INPUT_ISOLATION, left, pe$isolationRowTop(), w, 20,
                pe$isolationLabel()));
            buttonList.add(
                new GuiButton(
                    PE_BUTTON_ENABLE_AVAILABLE,
                    left,
                    bottom - 76,
                    w,
                    20,
                    StatCollector.translateToLocal("pe.gt.hatch.gui.enable_available")));
            buttonList.add(
                new GuiButton(PE_BUTTON_DONE, left, bottom - 52, w, 20, StatCollector.translateToLocal("gui.done")));
            if (pages > 1) {
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_PAGE_PREV,
                        left,
                        bottom - 28,
                        60,
                        14,
                        StatCollector.translateToLocal("pe.gt.hatch.gui.page_prev")));
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_PAGE_NEXT,
                        left + w - 60,
                        bottom - 28,
                        60,
                        14,
                        StatCollector.translateToLocal("pe.gt.hatch.gui.page_next")));
            }
            if (pe$childRowShown()) {
                // One row above the footer's own buttons, in the shape the maintenance page's lock button already uses - a
                // label that names the state, one click per state - because that is this GUI's pattern for a switch that is
                // not a role. The table gave the row its height back in pe$rowsBottom().
                // The row also carries the way into the submodule section, on its right: the section lists which submodules
                // the switch above applies to, so the two belong on the same line, and the table gives up no second row.
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_CHILD_INHERIT,
                        left,
                        pe$childRowTop(),
                        w - PE_MODULE_ENTRY_WIDTH - 4,
                        PE_CHILD_ROW_HEIGHT - 4,
                        pe$childInheritLabel()));
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_CHILD_MODULES,
                        left + w - PE_MODULE_ENTRY_WIDTH,
                        pe$childRowTop(),
                        PE_MODULE_ENTRY_WIDTH,
                        PE_CHILD_ROW_HEIGHT - 4,
                        lang("pe.gt.hatch.gui.child_modules_open", "Submodules")));
            }
        }

        @Override
        protected void actionPerformed(GuiButton button) {
            if (button.id == PE_BUTTON_INPUT_ISOLATION) {
                PEGTHatchNetwork.sendOp(tileX, tileY, tileZ, 0, MTEHatchProjectEBase.PE_OP_INPUT_ISOLATION,
                    inputIsolated ? 0 : 1);
                return;
            }
            if (button.id == PE_BUTTON_NYAR_INPUT) {
                pe$requestPage(HatchRole.DUAL_INPUT_ME);
                return;
            }
            if (button.id == PE_BUTTON_NYAR_FILTER) {
                // 打开按频率共享的白名单页。请求只带角色号，服务端用方块上的 {@code pe$nyarFreq()} 建页
                // （{@code PEGTHatchGuiHandler#pe$openRole} → {@code PE_GUI_NYAR_FILTER}），所以频率不需要过线，
                // 两端也必然建出同一份页。
                PEGTHatchNetwork.requestOpenPage(tileX, tileY, tileZ, HatchRole.NYAR_TOUCH_NET.ordinal());
                return;
            }
            if (button.id >= PE_BUTTON_MODULE_ROW && button.id < PE_BUTTON_MODULE_ROW + moduleRows.length) {
                pe$flipChildExcluded(button.id - PE_BUTTON_MODULE_ROW);
                return;
            }
            if (button.id >= 109 && button.id <= 112) {
                final boolean time = button.id <= 110;
                final int step = time ? (isShiftKeyDown() ? 128 : 1) : (isShiftKeyDown() ? 1000 : 100);
                PEGTHatchNetwork.sendOp(tileX, tileY, tileZ, HatchRole.BOUNDLESS_HARMONY.ordinal(),
                    time ? MTEHatchProjectEBase.PE_OP_HARMONY_TIME : MTEHatchProjectEBase.PE_OP_HARMONY_CHANCE,
                    (button.id % 2 == 1 ? -step : step));
                return;
            }
            if (button.id >= PE_BUTTON_PCB_STEP && button.id < PE_BUTTON_PCB_STEP + 2 * (PePcbParams.PE_PARAM_L + 1)) {
                // Row and sign are both in the id: PE_BUTTON_PCB_STEP + 2*index is that number's "-", +1 its "+". Shift
                // multiplies the step, the rule the harmony pair above follows, because a 1 um step cannot cross 200.
                final int offset = button.id - PE_BUTTON_PCB_STEP;
                pe$sendPcbParam(offset / 2, (offset % 2 == 0 ? -1 : 1) * (isShiftKeyDown() ? 10 : 1));
                return;
            }
            if (button.id >= PE_BUTTON_PCB_FLAG && button.id < PE_BUTTON_PCB_FLAG + PePcbParams.PE_FLAG_COUNT) {
                // The button group, exactly as the two captions describe it: a click on the lit button clears it, and a
                // click on another one asks for that flag - the block clears the rest of the group before it sets this one
                // (PePcbParams#pe$setFlag), so no click can leave two of a group on.
                final int index = PePcbParams.PE_PARAM_G + button.id - PE_BUTTON_PCB_FLAG;
                pe$sendPcbParam(index, pcbParams.pe$flag(index) ? 0 : 1);
                return;
            }
            if (button.id >= PE_BUTTON_PCB_PRESET && button.id < PE_BUTTON_PCB_PRESET + PePcbPresets.PE_PRESET_COUNT) {
                // The column is the whole payload: which row it names is the block's own decision, because only the block
                // knows which tier it is (MTEHatchProjectEBase#PE_OP_PCB_PRESET).
                PEGTHatchNetwork.sendOp(
                    tileX,
                    tileY,
                    tileZ,
                    HatchRole.PCB_FACTORY.ordinal(),
                    MTEHatchProjectEBase.PE_OP_PCB_PRESET,
                    button.id - PE_BUTTON_PCB_PRESET);
                return;
            }
            if (button.id == PE_BUTTON_PCB_CELESTIAL) {
                // The absolute state, like the two beam overrides: the packet confirms what the click asked for, and the
                // answer is a fresh open packet carrying the mode the block actually holds.
                PEGTHatchNetwork.sendOp(
                    tileX,
                    tileY,
                    tileZ,
                    HatchRole.PCB_FACTORY.ordinal(),
                    MTEHatchProjectEBase.PE_OP_PCB_CELESTIAL,
                    pe$pcbCelestialOn() ? 0 : 1);
                return;
            }
            if (button.id == PE_BUTTON_OPEN_OIL_FIELD) {
                // 角色 63 的页面：一条 op 交给服务端（PE_OP_OPEN_OIL_FIELD），由方块自己重新解坐标/支持位/距离后开窗。
                pe$requestOilField();
                return;
            }
            if (button.id == PE_BUTTON_OPEN_GAS_CHAMBER) {
                // 集气仓页面：一条 op 交给服务端（PE_OP_OPEN_GAS_CHAMBER），由方块自己重新解坐标/支持位/距离后开窗。
                // 不在这一侧判断角色开关：那一页是方块自己的读数台，标记格要能在角色关着时装上。
                pe$requestGasChamber();
                return;
            }
            switch (button.id) {
                case PE_BUTTON_DONE:
                    mc.displayGuiScreen(null);
                    return;
                case PE_BUTTON_BACK:
                    // Both a role's pane and the submodule section come back through here; clearing the section's flag is
                    // what leaves the overview as the one destination.
                    modulePane = false;
                    selected = -1;
                    initGui();
                    return;
                case PE_BUTTON_CHILD_MODULES:
                    modulePane = true;
                    selected = -1;
                    modulePage = 0;
                    initGui();
                    return;
                case PE_BUTTON_MODULE_PAGE:
                    modulePage++;
                    if (modulePage >= pe$modulePageCount()) modulePage = 0;
                    initGui();
                    return;
                case PE_BUTTON_PAGE_PREV:
                    page--;
                    initGui();
                    return;
                case PE_BUTTON_PAGE_NEXT:
                    page++;
                    initGui();
                    return;
                case PE_BUTTON_ENABLE_AVAILABLE:
                    for (HatchRole role : HatchRole.values()) {
                        if (!role.implemented() || rail.indexOf(role) < 0) continue;
                        // The block skips a role whose rival it has already switched on in this same sweep; skipping the same
                        // ones here keeps the local copy equal to the answer that comes back.
                        if (pe$nyarManaged(role) || pe$blocked(role)) continue;
                        HatchRole.set(registered, role);
                        HatchRole.set(active, role);
                    }
                    PEGTHatchNetwork.sendOp(tileX, tileY, tileZ, 0, MTEHatchProjectEBase.PE_OP_ENABLE_AVAILABLE);
                    nyarAsked = false;
                    initGui();
                    return;
                case PE_BUTTON_CHILD_INHERIT:
                    pe$flipChildInherit();
                    return;
                case PE_BUTTON_HARMONY_SPACETIME:
                    pe$clickHarmonySpacetime();
                    return;
                case PE_BUTTON_REACTOR_THRESHOLD_DOWN:
                    pe$stepReactorThreshold(-MTEHatchProjectEBase.PE_REACTOR_THRESHOLD_STEP);
                    return;
                case PE_BUTTON_REACTOR_THRESHOLD_UP:
                    pe$stepReactorThreshold(MTEHatchProjectEBase.PE_REACTOR_THRESHOLD_STEP);
                    return;
                case PE_BUTTON_REACTOR_OVERCLOCK:
                    pe$clickReactorOverclock();
                    return;
                case PE_BUTTON_BEAM_PARTICLE:
                    // The next selector state, wrapping: the block clamps and stores it, and this click is only a request.
                    PEGTHatchNetwork.sendBeamParameter(
                        tileX,
                        tileY,
                        tileZ,
                        HatchRole.QUANTUM_BEAM_EMITTER.ordinal(),
                        MTEHatchProjectEBase.PE_BEAM_FIELD_PARTICLE,
                        (beamParticle + 1) % PeQuantumBeam.PE_PARTICLE_SELECTOR_COUNT);
                    return;
                case PE_BUTTON_BEAM_PHOTON:
                    // The flipped override, so the label answers on the click; the packet that follows carries the block's
                    // own state back and would correct a refusal.
                    PEGTHatchNetwork.sendBeamParameter(
                        tileX,
                        tileY,
                        tileZ,
                        HatchRole.QUANTUM_BEAM_EMITTER.ordinal(),
                        MTEHatchProjectEBase.PE_BEAM_FIELD_PHOTON,
                        beamPhoton ? 0 : 1);
                    return;
                case PE_BUTTON_TOGGLE:
                    pe$applySwitch(pe$selectedRole(), isShiftKeyDown());
                    initGui();
                    return;
                case PE_BUTTON_OPEN_PATTERN:
                    pe$requestPattern();
                    return;
                case PE_BUTTON_OPEN_PAGE:
                    pe$requestPage(pe$selectedRole());
                    return;
                case PE_BUTTON_SECOND_SELF_PREV:
                    secondSelfPage = Math.max(0, secondSelfPage - 1);
                    return;
                case PE_BUTTON_SECOND_SELF_NEXT:
                    secondSelfPage = Math.min(pe$secondSelfPages() - 1, secondSelfPage + 1);
                    return;
                case PE_BUTTON_SECOND_SELF_CLEAR:
                    PEGTHatchNetwork.sendSecondSelf(tileX, tileY, tileZ, "");
                    return;
                case PE_BUTTON_SPECTRAL_ORDER:
                    pe$stepSpectralOrder();
                    return;
                case PE_BUTTON_DAISY_INSERT:
                    pe$clickDaisy(1);
                    return;
                case PE_BUTTON_DAISY_WITHDRAW:
                    pe$clickDaisy(-1);
                    return;
                case PE_BUTTON_VACUUM_DAYBLOOM_INSERT:
                    pe$clickManaCount(HatchRole.MANA_VACUUM_DARK, MTEHatchProjectEBase.PE_OP_VACUUM_DAYBLOOM, 1);
                    return;
                case PE_BUTTON_VACUUM_DAYBLOOM_WITHDRAW:
                    pe$clickManaCount(HatchRole.MANA_VACUUM_DARK, MTEHatchProjectEBase.PE_OP_VACUUM_DAYBLOOM, -1);
                    return;
                case PE_BUTTON_VACUUM_NIGHTSHADE_INSERT:
                    pe$clickManaCount(HatchRole.MANA_VACUUM_DARK, MTEHatchProjectEBase.PE_OP_VACUUM_NIGHTSHADE, 1);
                    return;
                case PE_BUTTON_VACUUM_NIGHTSHADE_WITHDRAW:
                    pe$clickManaCount(HatchRole.MANA_VACUUM_DARK, MTEHatchProjectEBase.PE_OP_VACUUM_NIGHTSHADE, -1);
                    return;
                case PE_BUTTON_ENDOFLAME_INSERT:
                    pe$clickManaCount(HatchRole.ENDOFLAME_ARRAY_RED, MTEHatchProjectEBase.PE_OP_ENDOFLAME, 1);
                    return;
                case PE_BUTTON_ENDOFLAME_WITHDRAW:
                    pe$clickManaCount(HatchRole.ENDOFLAME_ARRAY_RED, MTEHatchProjectEBase.PE_OP_ENDOFLAME, -1);
                    return;
                case PE_BUTTON_DANDELIFEON_INSERT:
                    pe$clickManaCount(HatchRole.ENDOFLAME_ARRAY_RED, MTEHatchProjectEBase.PE_OP_DANDELIFEON, 1);
                    return;
                case PE_BUTTON_DANDELIFEON_WITHDRAW:
                    pe$clickManaCount(HatchRole.ENDOFLAME_ARRAY_RED, MTEHatchProjectEBase.PE_OP_DANDELIFEON, -1);
                    return;
                case PE_BUTTON_OVERGROWTH_INSERT:
                    pe$clickManaCount(HatchRole.ENDOFLAME_ARRAY_RED, MTEHatchProjectEBase.PE_OP_OVERGROWTH_SEED, 1);
                    return;
                case PE_BUTTON_OVERGROWTH_WITHDRAW:
                    pe$clickManaCount(HatchRole.ENDOFLAME_ARRAY_RED, MTEHatchProjectEBase.PE_OP_OVERGROWTH_SEED, -1);
                    return;
                case PE_BUTTON_PCB_ROW:
                case PE_BUTTON_PCB_ROW + 1:
                case PE_BUTTON_PCB_ROW + 2:
                case PE_BUTTON_PCB_ROW + 3:
                case PE_BUTTON_PCB_ROW + 4:
                    // The row the click names is the whole payload: the block re-resolves it (PE_OP_PCB_INSTALL) and
                    // answers with the mask, so a click this side got wrong costs nothing but a redraw.
                    PEGTHatchNetwork.sendOp(tileX, tileY, tileZ, HatchRole.PCB_FACTORY.ordinal(),
                        MTEHatchProjectEBase.PE_OP_PCB_INSTALL, button.id - PE_BUTTON_PCB_ROW);
                    return;
                case PE_BUTTON_CLOUD_DOWN:
                    pe$adjustComputation(-(isShiftKeyDown() ? PE_COMPUTATION_STEP_SHIFT : PE_COMPUTATION_STEP));
                    return;
                case PE_BUTTON_CLOUD_UP:
                    pe$adjustComputation(isShiftKeyDown() ? PE_COMPUTATION_STEP_SHIFT : PE_COMPUTATION_STEP);
                    return;
                default:
                    break;
            }
            final HatchRole role = HatchRole.byIndex(button.id);
            if (role == null || rail.indexOf(role) < 0) return;
            pe$applySwitch(role, isShiftKeyDown());
            if (role == HatchRole.NYAR_TOUCH_NET) initGui();
        }

        /**
         * One switch, three outcomes - the same table the two sets need: shift-click releases the slot (the only action
         * that gives it back), a click on a switched on role switches it off, anything else switches it on and registers
         * it. The local copy moves first and the packet follows; the tile decides what actually happens.
         */
        private void pe$applySwitch(HatchRole role, boolean shift) {
            if (role == null || pe$nyarManaged(role)) return;
            // A disabled button does not answer a click, but the packet path must not depend on that: the local masks would
            // move to a state the block does not have, and only the next open of the panel would correct them.
            if (!shift && pe$blocked(role)) return;
            if (shift && pe$isRegistered(role)) {
                HatchRole.clear(registered, role);
                HatchRole.clear(active, role);
                released = true;
                PEGTHatchNetwork.sendOp(tileX, tileY, tileZ, role.ordinal(), MTEHatchProjectEBase.PE_OP_RELEASE);
            } else if (pe$isActive(role)) {
                HatchRole.clear(active, role);
                PEGTHatchNetwork.sendOp(tileX, tileY, tileZ, role.ordinal(), MTEHatchProjectEBase.PE_OP_DISABLE);
            } else {
                HatchRole.set(registered, role);
                HatchRole.set(active, role);
                PEGTHatchNetwork.sendOp(tileX, tileY, tileZ, role.ordinal(), MTEHatchProjectEBase.PE_OP_ENABLE);
            }
            if (role == HatchRole.NYAR_TOUCH_NET) nyarAsked = false;
            refreshLabels();
        }

        /**
         * One click of the submodule switch. The local copy flips first and the absolute state follows in the packet, the
         * shape {@code pe$adjustComputation} uses below: the row reacts at once, and the answer the server pushes back
         * ({@code PEGTHatchNetwork.RoleHandler} re-opens the panel) replaces the copy with the authoritative one.
         */
        private void pe$flipChildInherit() {
            childInherit = !childInherit;
            final int state = childInherit ? 1 : 0;
            PEGTHatchNetwork.sendOp(tileX, tileY, tileZ, 0, MTEHatchProjectEBase.PE_OP_CHILD_INHERIT, state);
            refreshLabels();
        }

        /** The submodule row's label: the state it currently shows, in the two lang keys the row owns. */
        private String pe$childInheritLabel() {
            return lang(
                childInherit ? "pe.gt.hatch.gui.child_inherit_on" : "pe.gt.hatch.gui.child_inherit_off",
                childInherit ? "Applies to all submodules: ON" : "Applies to all submodules: OFF");
        }

        /**
         * One step of role 16's parameter. The local copy moves first - clamped to the same range the server enforces, so
         * the number never shows a value the block cannot hold - and the packet follows; the server writes the clamped
         * value and re-pushes the whole panel, which is what replaces this copy with the authoritative one. The step is
         * the client's to choose, because only the client knows whether Shift is held.
         */
        private void pe$adjustComputation(int step) {
            final long next = Math.max(
                MTEHatchProjectEBase.PE_COMPUTATION_MIN,
                Math.min(MTEHatchProjectEBase.PE_COMPUTATION_MAX, computation + step));
            if (next == computation) return;
            computation = next;
            PEGTHatchNetwork.sendOp(
                tileX,
                tileY,
                tileZ,
                HatchRole.CLOUD_CLIENT.ordinal(),
                MTEHatchProjectEBase.PE_OP_COMPUTATION,
                step);
        }

        /** Rewrites the six switch labels, the per-frame half of the celestial rainbow; see the pane draw for why. */
        private void pe$renewPcbFlagLabels() {
            for (Object element : buttonList) {
                final GuiButton button = (GuiButton) element;
                if (button.id < PE_BUTTON_PCB_FLAG || button.id >= PE_BUTTON_PCB_FLAG + PePcbParams.PE_FLAG_COUNT) continue;
                button.displayString = pe$pcbFlagLabel(PePcbParams.PE_PARAM_G + button.id - PE_BUTTON_PCB_FLAG);
            }
        }

        private void refreshLabels() {
            for (Object element : buttonList) {
                final GuiButton button = (GuiButton) element;
                // The submodule row is not a role row: its id is not an ordinal and its label is the state it shows.
                if (button.id == PE_BUTTON_CHILD_INHERIT) button.displayString = pe$childInheritLabel();
                if (button.id == PE_BUTTON_INPUT_ISOLATION) button.displayString = pe$isolationLabel();
                if (button.id >= PE_BUTTON_MODULE_ROW && button.id < PE_BUTTON_MODULE_ROW + moduleRows.length) {
                    button.displayString = pe$moduleLabel(button.id - PE_BUTTON_MODULE_ROW);
                }
                // Role 31's two controls: their text is the state the last packet carried, so a re-push rewrites it here
                // instead of rebuilding the window (the same reason the submodule row above is relabelled).
                if (button.id == PE_BUTTON_BEAM_PARTICLE) {
                    button.displayString = pe$particleLabel();
                    button.enabled = !beamPhoton;
                }
                if (button.id == PE_BUTTON_BEAM_PHOTON) button.displayString = pe$photonLabel();
                if (button.id >= PE_BUTTON_PCB_ROW && button.id < PE_BUTTON_PCB_ROW + PePcbUpgrade.values().length) {
                    final PePcbUpgrade upgrade = PePcbUpgrade.byIndex(button.id - PE_BUTTON_PCB_ROW);
                    button.displayString = pe$pcbLabel(button.id - PE_BUTTON_PCB_ROW);
                    button.enabled = pe$pcbRowEnabled(upgrade);
                }
                // The six flag buttons print the group the block says they are in, so a click that switches one on and
                // its predecessor off is shown by the packet that answered it and by nothing else.
                if (button.id >= PE_BUTTON_PCB_FLAG && button.id < PE_BUTTON_PCB_FLAG + PePcbParams.PE_FLAG_COUNT) {
                    button.displayString = pe$pcbFlagLabel(PePcbParams.PE_PARAM_G + button.id - PE_BUTTON_PCB_FLAG);
                }
                // The celestial switch prints the mode the packet carried, and the preset row prints nothing that moves:
                // a preset is a write, so its buttons keep their four names for the life of the pane.
                if (button.id == PE_BUTTON_PCB_CELESTIAL) button.displayString = pe$pcbCelestialLabel();
                // 角色 15 的「打开页面」按钮不刷标签：它印的是一个动作，不是状态（状态在窗格里只读）。
                final HatchRole role = HatchRole.byIndex(button.id);
                if (role != null && rail.indexOf(role) >= 0) {
                    button.displayString = role == HatchRole.NYAR_TOUCH_NET && nyarField != null
                        ? pe$fitLabel(role, button.width) : label(role);
                }
            }
        }

        private String label(HatchRole role) {
            final String stateKey = pe$isActive(role) ? "pe.gt.hatch.state.active"
                : pe$isRegistered(role) ? "pe.gt.hatch.state.idle" : "pe.gt.hatch.state.unset";
            String text = role.displayName(pe$roleBlockToken()) + "  ["
                + StatCollector.translateToLocal(stateKey) + "]";
            if (!role.implemented()) {
                text = text + " " + EnumChatFormatting.DARK_GRAY + "("
                    + StatCollector.translateToLocal("pe.gt.hatch.gui.reserved") + ")";
            }
            if (role == HatchRole.PATTERN_INPUT && nyarActive) text = EnumChatFormatting.DARK_GRAY + text;
            if (pe$nyarManaged(role)) text = "[" + pe$nyarLabel() + " " + nyarFreq + "] " + text;
            return text;
        }

        /** A lang key with an English fallback, so a key this build has no translation for still shows words. */
        private static String lang(String key, String fallback) {
            final String text = StatCollector.translateToLocal(key);
            return text == null || text.isEmpty() || key.equals(text) ? fallback : text;
        }

        /**
         * The same for a key that carries format arguments. The test is on the key alone: a value that translates and
         * then formats is the ordinary case, and a value that does not translate answers itself, which
         * {@link StatCollector} turns into the key before the format arguments are ever applied.
         */
        private static String lang(String key, String fallback, Object... args) {
            final String text = StatCollector.translateToLocalFormatted(key, args);
            return text == null || text.isEmpty() || key.equals(text) ? fallback : text;
        }

        /**
         * The same as {@link #lang(String, String, Object...)} with the fallback formatted too. The plain overload hands the
         * fallback back as written, which is right for a sentence and wrong for a line of digits: a key this build has no
         * translation for would drop the numbers it is about.
         */
        private static String langFormat(String key, String fallback, Object... args) {
            final String text = StatCollector.translateToLocalFormatted(key, args);
            if (text != null && !text.isEmpty() && !key.equals(text)) return text;
            return String.format(fallback, args);
        }

        /**
         * <b>Resolves one status line the block mirrored to this client.</b> The wire format is a language key plus its
         * arguments, separated by {@code |} - for example
         * {@code pe.gt.hatch.status.overflow.machine|2400|@pe.gt.hatch.status.kind.terra@|123|}.
         *
         * <p><b>Why the server cannot do this itself.</b> Those lines are built where the block is, and a dedicated server
         * loads one language file - English - so a line translated there would reach a Chinese player in English. The
         * client has the player's file, so the key travels and the words are chosen here.</p>
         *
         * <p><b>An argument wrapped in {@code @} is itself a key</b>, which lets a line carry a translated word - a machine
         * kind, a "done" suffix - without the two sides agreeing on English first.</p>
         *
         * <p><b>Anything else is handed back unchanged</b>: a plain sentence mirrored by a block from another version, or a
         * key this build does not carry. An older server therefore degrades to exactly the text it sent, never to a raw
         * key.</p>
         */
        /** {@code @key@} inside a composed line: the one way a phrase the server glued together can be translated. */
        private static final java.util.regex.Pattern PE_STATUS_WORD = java.util.regex.Pattern.compile("@([^@]+)@");

        /**
         * Resolves every {@code @key@} fragment of an already-chosen line. A line the server builds out of several
         * phrases - "cat x64 · no machine in the slots" - is not a key itself, so its words are marked instead and folded
         * here; a fragment this build does not carry is left exactly as it came.
         */
        private static String pe$statusWords(String text) {
            if (text == null || text.indexOf('@') < 0) return text;
            final java.util.regex.Matcher matcher = PE_STATUS_WORD.matcher(text);
            final StringBuffer out = new StringBuffer();
            while (matcher.find()) {
                final String wordKey = matcher.group(1);
                matcher.appendReplacement(
                    out,
                    java.util.regex.Matcher.quoteReplacement(
                        StatCollector.canTranslate(wordKey) ? StatCollector.translateToLocal(wordKey) : matcher.group()));
            }
            matcher.appendTail(out);
            return out.toString();
        }

        private static String pe$status(String raw) {
            if (raw == null || raw.isEmpty()) return raw;
            final int bar = raw.indexOf('|');
            final String key = bar < 0 ? raw : raw.substring(0, bar);
            if (!StatCollector.canTranslate(key)) return pe$statusWords(raw);
            if (bar < 0) return pe$statusWords(StatCollector.translateToLocal(key));
            final String[] parts = raw.substring(bar + 1)
                .split("\\|", -1);
            for (int i = 0; i < parts.length; i++) {
                if (parts[i].length() > 2 && parts[i].startsWith("@") && parts[i].endsWith("@")) {
                    parts[i] = StatCollector.translateToLocal(parts[i].substring(1, parts[i].length() - 1));
                }
            }
            return pe$statusWords(StatCollector.translateToLocalFormatted(key, (Object[]) parts));
        }

        private String pe$stateText(HatchRole role) {
            final String stateKey = pe$isActive(role) ? "pe.gt.hatch.state.active"
                : pe$isRegistered(role) ? "pe.gt.hatch.state.idle" : "pe.gt.hatch.state.unset";
            return StatCollector.translateToLocal("pe.gt.hatch.gui.role_state") + ": "
                + StatCollector.translateToLocal(stateKey);
        }

        // ---------------------------------------------------------------- input

        @Override
        protected void keyTyped(char typed, int code) {
            if (nyarField != null && nyarField.isFocused()) {
                // 与下面几个输入框同一套三分支：Escape 放弃文本、回车提交、其余交给输入框自己（并且只留数字）。
                if (code == Keyboard.KEY_ESCAPE) {
                    nyarField.setFocused(false);
                    nyarField.setText(pe$nyarText());
                    nyarRejected = false;
                    return;
                }
                if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) {
                    pe$submitNyarFrequency();
                    return;
                }
                nyarField.textboxKeyTyped(typed, code);
                // GuiTextField 什么都收（字母、粘贴进来的中文），所以打字之后就地把非法字符滤掉；提交那一侧仍然再验一遍
                // 文本（粘贴、程序写入都可能绕过这一层）。
                pe$keepNumeric(nyarField);
                return;
            }
            if (pe$pane() == PE_PANE_DEBUG_DATA && debugField != null && debugField.isFocused()) {
                // The field owns the keyboard while it has the focus: Escape abandons what was typed and shows the block's
                // number again, Enter submits, everything else is the field's own text handling (the rule
                // PEGTHatchPatternGui.keyTyped applies to the stocking fields, and the reason the panel is still usable
                // while a number is being typed).
                if (code == Keyboard.KEY_ESCAPE) {
                    debugField.setFocused(false);
                    debugField.setText(Long.toString(debugComputation));
                    return;
                }
                if (code == Keyboard.KEY_RETURN) {
                    pe$submitDebugComputation();
                    return;
                }
                debugField.textboxKeyTyped(typed, code);
                return;
            }
            final int beamSlot = pe$beamFocusSlot();
            if (beamSlot >= 0) {
                // The same three branches as the field above: Escape abandons the text and shows the block's number again,
                // Enter submits, everything else is the field's own text handling.
                if (code == Keyboard.KEY_ESCAPE) {
                    beamFields[beamSlot].setFocused(false);
                    beamFields[beamSlot].setText(pe$beamText(beamSlot));
                    return;
                }
                if (code == Keyboard.KEY_RETURN) {
                    pe$submitBeamField(beamSlot);
                    return;
                }
                beamFields[beamSlot].textboxKeyTyped(typed, code);
                return;
            }
            if (pe$hasObserverFocus()) {
                if (code == Keyboard.KEY_ESCAPE) {
                    observerField.setFocused(false);
                    observerField.setText(Integer.toString(beamObserverFrequency));
                    return;
                }
                if (code == Keyboard.KEY_RETURN) {
                    pe$submitObserverFrequency();
                    return;
                }
                observerField.textboxKeyTyped(typed, code);
                return;
            }
            if (atomField != null && atomField.isFocused()) {
                if (code == Keyboard.KEY_ESCAPE) {
                    atomField.setFocused(false);
                    atomField.setText(pe$atomText());
                } else if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) {
                    pe$submitAtomMultiplier();
                } else {
                    atomField.textboxKeyTyped(typed, code);
                }
                return;
            }
            if (pe$hasSpectralFocus()) {
                // The same three branches as the field above: Escape abandons the text and shows the block's exponent again,
                // Enter submits, everything else is the field's own text handling.
                if (code == Keyboard.KEY_ESCAPE) {
                    spectralField.setFocused(false);
                    spectralField.setText(pe$spectralText());
                    return;
                }
                if (code == Keyboard.KEY_RETURN) {
                    pe$submitSpectralExponent();
                    return;
                }
                spectralField.textboxKeyTyped(typed, code);
                return;
            }
            if (pe$hasParallelFocus()) {
                // The same three branches as the two fields above: Escape abandons the text and shows the block's ceiling
                // again, Enter submits, everything else is the field's own text handling.
                if (code == Keyboard.KEY_ESCAPE) {
                    parallelField.setFocused(false);
                    parallelField.setText(pe$parallelText());
                    return;
                }
                if (code == Keyboard.KEY_RETURN) {
                    pe$submitHarmonyParallel();
                    return;
                }
                parallelField.textboxKeyTyped(typed, code);
                return;
            }
            if (code == Keyboard.KEY_ESCAPE) {
                // ESC walks back one level: pane -> overview -> out of the window.
                if (pe$pane() != PE_PANE_OVERVIEW) {
                    selected = -1;
                    initGui();
                    return;
                }
                mc.displayGuiScreen(null);
                return;
            }
            if (code == Keyboard.KEY_UP || code == Keyboard.KEY_DOWN) {
                pe$step(code == Keyboard.KEY_UP ? -1 : 1);
                return;
            }
            super.keyTyped(typed, code);
        }

        @Override
        public void handleMouseInput() {
            super.handleMouseInput();
            final int wheel = Mouse.getEventDWheel();
            if (wheel == 0) return;
            final int delta = wheel > 0 ? -1 : 1;
            final int mouseX = Mouse.getEventX() * width / mc.displayWidth;
            if (pe$cursorInRail(mouseX)) {
                pe$step(delta);
                return;
            }
            // Outside the rail the wheel keeps its old job: page the role table.
            if (pe$pane() != PE_PANE_OVERVIEW) return;
            final int pages = pe$pageCount();
            final int next = page + delta;
            if (next < 0 || next >= pages) return;
            page = next;
            initGui();
        }

        /**
         * 只保留数字与一个前导负号。
         *
         * <p>{@code GuiTextField} 什么都收（字母、粘贴进来的中文），所以打字之后就地把非法字符滤掉：不过滤的话提交那一侧
         * 只能把整条文本拒掉，读起来像"打字没反应"。</p>
         *
         * <p><b>负号是特意留下的。</b>把 {@code -1} 里的负号滤掉，文本就变成 {@code 1}——一个合法频率，于是玩家的负数
         * 会被<b>悄悄当成正数落库</b>。留下负号，提交那一侧就能把它认成越界、回退并给出红字，玩家的输入与结果之间才没有
         * 一步静默的改写。</p>
         */
        private static void pe$keepNumeric(GuiTextField field) {
            final String text = field.getText();
            if (text == null || text.isEmpty()) return;
            final StringBuilder kept = new StringBuilder(text.length());
            for (int i = 0; i < text.length(); i++) {
                final char c = text.charAt(i);
                if (c >= '0' && c <= '9') kept.append(c);
                else if (c == '-' && kept.length() == 0) kept.append(c);
            }
            if (kept.length() != text.length()) field.setText(kept.toString());
        }

        @Override
        protected void mouseClicked(int mouseX, int mouseY, int button) {
            // 频率框：点进来就聚焦（并把光标交给它），点出去就是提交——与其它输入框同一条规矩，一个数字不会因为玩家
            // 点了别处就丢掉。
            if (pe$insideNyarField(mouseX, mouseY)) {
                if (button == 0) {
                    nyarField.mouseClicked(mouseX, mouseY, button);
                    nyarField.setFocused(true);
                }
                return;
            }
            if (nyarField != null && nyarField.isFocused()) pe$submitNyarFrequency();
            // Role 24's slot answers the two buttons directly: there is no widget, no container and no field behind it.
            if (pe$insideAstralSlot(mouseX, mouseY)) {
                if (button == 0 || button == 1) pe$clickAstral(button == 0 ? 1 : -1);
                return;
            }
            // Roles 61/62 have no clickable slot on this screen any more: the row's slots live on its page
            // (Constants#PEGT_BIOVAT_GUI), which has a player inventory and NEI's panel, so both the click and the drop are
            // handled there (PEGTHatchPatternGui#pe$bioVatSlotAt).
            if (pe$insideDebugField(mouseX, mouseY)) {
                if (button == 0) {
                    debugField.mouseClicked(mouseX, mouseY, button);
                    debugField.setFocused(true);
                }
                return;
            }
            final int beamSlot = pe$beamFieldAt(mouseX, mouseY);
            if (beamSlot >= 0) {
                // Only the clicked one is focused and the two it is not are left showing the block's numbers, so the panel
                // never holds two half-typed values at once.
                if (button == 0) {
                    for (GuiTextField field : beamFields) {
                        if (field != null) field.setFocused(false);
                    }
                    beamFields[beamSlot].mouseClicked(mouseX, mouseY, button);
                    beamFields[beamSlot].setFocused(true);
                }
                return;
            }
            if (pe$insideObserverField(mouseX, mouseY)) {
                if (button == 0) {
                    observerField.mouseClicked(mouseX, mouseY, button);
                    observerField.setFocused(true);
                }
                return;
            }
            if (atomField != null) {
                final boolean focused = atomField.isFocused();
                if (button == 0) atomField.mouseClicked(mouseX, mouseY, button);
                if (atomField.isFocused()) return;
                if (focused) pe$submitAtomMultiplier();
            }
            if (pe$insideSpectralField(mouseX, mouseY)) {
                if (button == 0) {
                    spectralField.mouseClicked(mouseX, mouseY, button);
                    spectralField.setFocused(true);
                }
                return;
            }
            if (pe$insideParallelField(mouseX, mouseY)) {
                if (button == 0) {
                    parallelField.mouseClicked(mouseX, mouseY, button);
                    parallelField.setFocused(true);
                }
                return;
            }
            // A click outside the field submits what was typed there, so a number is never lost because the player clicked the
            // switch instead of pressing Enter (the same rule the stocking fields follow).
            if (pe$pane() == PE_PANE_DEBUG_DATA && debugField != null && debugField.isFocused()) {
                pe$submitDebugComputation();
            }
            // The quantum panes follow the same rule, for the same reason: a number typed and then abandoned by clicking
            // the switch must not be lost.
            if (pe$hasBeamFocus()) pe$submitBeamField(pe$beamFocusSlot());
            if (pe$hasObserverFocus()) pe$submitObserverFrequency();
            if (pe$hasSpectralFocus()) pe$submitSpectralExponent();
            if (pe$hasParallelFocus()) pe$submitHarmonyParallel();
            if (pe$cursorInRail(mouseX)) {
                pe$clickRail(mouseX, mouseY);
                return;
            }
            if (pe$clickSecondSelfRow(mouseX, mouseY, button)) return;
            super.mouseClicked(mouseX, mouseY, button);
        }

        @Override
        public boolean doesGuiPauseGame() {
            return false;
        }

        // ---------------------------------------------------------------- drawing

        @Override
        public void drawScreen(int mouseX, int mouseY, float partialTicks) {
            drawDefaultBackground();
            rail.draw(fontRendererObj, pe$railLeft(), pe$panelTop(), pe$panelBottom(), registered, active, selected);
            Gui.drawRect(pe$panelLeft(), pe$panelTop(), pe$panelRight(), pe$panelBottom(), PE_COLOR_PANEL);
            switch (pe$pane()) {
                case PE_PANE_OVERVIEW:
                    pe$drawOverview();
                    break;
                case PE_PANE_PATTERN:
                    pe$drawPatternPane();
                    break;
                case PE_PANE_ME:
                    pe$drawMePane();
                    break;
                case PE_PANE_MANUAL:
                    pe$drawManualPane();
                    break;
                case PE_PANE_STOCKING:
                    pe$drawStockingPane();
                    break;
                case PE_PANE_MAINTENANCE:
                    pe$drawMaintenancePane();
                    break;
                case PE_PANE_NOTES:
                    pe$drawNotesPane();
                    break;
                case PE_PANE_CLOUD_CLIENT:
                    pe$drawCloudPane();
                    break;
                case PE_PANE_DEBUG_DATA:
                    pe$drawDebugDataPane();
                    break;
                case PE_PANE_INFINITE_PARALLEL:
                    pe$drawInfiniteParallelPane();
                    break;
                case PE_PANE_SECOND_SELF:
                    pe$drawSecondSelfPane();
                    break;
                case PE_PANE_MODULES:
                    pe$drawModulePane();
                    break;
                case PE_PANE_QUANTUM_EMITTER:
                    pe$drawQuantumEmitterPane();
                    break;
                case PE_PANE_QUANTUM_OBSERVER:
                    pe$drawQuantumObserverPane();
                    break;
                case PE_PANE_DAISY_FIELD:
                    pe$drawDaisyPane();
                    break;
                case PE_PANE_VIOLENT_MOON:
                    pe$drawViolentMoonPane();
                    break;
                case PE_PANE_MANA_VACUUM:
                    pe$drawManaVacuumPane();
                    break;
                case PE_PANE_ENDOFLAME:
                    pe$drawEndoflamePane();
                    break;
                case PE_PANE_CELESTIAL:
                    pe$drawCelestialPane();
                    break;
                case PE_PANE_ALCHEMY_CHAMBER:
                    pe$drawAlchemyPane();
                    break;
                case PE_PANE_GAIA_NIGHTMARE:
                    pe$drawGaiaPane();
                    break;
                case PE_PANE_ARCANE_CHAMBER:
                    pe$drawArcanePane();
                    break;
                case PE_PANE_CRUCIBLE_CHAMBER:
                    pe$drawCruciblePane();
                    break;
                case PE_PANE_INFUSION_MATRIX:
                    pe$drawInfusionPane();
                    break;
                case PE_PANE_NODE_ANCHOR:
                    pe$drawNodeAnchorPane();
                    break;
                case PE_PANE_HEAVENLY_RESEARCH:
                    pe$drawResearchPane();
                    break;
                case PE_PANE_PCB:
                    pe$drawPcbPane();
                    break;
                case PE_PANE_BEE:
                    pe$drawBeePane();
                    break;
                case PE_PANE_BIOSPHERE:
                    pe$drawBiospherePane();
                    break;
                case PE_PANE_HEAVEN:
                    pe$drawHeavenPane();
                    break;
                case PE_PANE_AIR_INTAKE:
                    pe$drawAirIntakePane();
                    break;
                case PE_PANE_NYAR:
                    pe$drawNyarPane();
                    break;
                case PE_PANE_OIL_FIELD:
                    pe$drawOilFieldPane();
                    break;
                default:
                    pe$drawPlaceholderPane();
                    break;
            }
            // Role lore for every pane that does not draw its own. The note pane folds it under its own text and the
            // parallel pane accumulates it with a row cursor; the three list pages show no single role and have none. All
            // the others print their facts at the top and leave the foot of the panel empty - which is exactly the room a
            // four-line quote needs, and why the block is bottom-aligned here.
            final int pane = pe$pane();
            if (pane != PE_PANE_NOTES && pane != PE_PANE_INFINITE_PARALLEL && pane != PE_PANE_OVERVIEW
                && pane != PE_PANE_MODULES && pane != PE_PANE_PATTERN && pane != PE_PANE_MANUAL
                && pane != PE_PANE_STOCKING) {
                pe$drawRoleLore(pane == PE_PANE_NYAR ? 4 : 0, 0);
            }
            final String footerKey = released ? "pe.gt.hatch.gui.released" : "pe.gt.hatch.gui.hint";
            final String footer = StatCollector.translateToLocal(footerKey);
            drawCenteredString(fontRendererObj, footer, width / 2, height - 12, released ? PE_COLOR_NOTICE : PE_COLOR_DIM);
            // The reason the last operation was refused, on the line above the window hint: without it the panel would
            // only look like it had stopped working. The block's own reason wins, because it names the click the player
            // just made; the derived "some row is greyed out" hint stays as the fallback for the case the block has
            // nothing to say. A key the footer already prints is skipped, so one sentence never fills two lines.
            final String statusKey = pe$statusKey();
            final String reasonKey = !statusKey.isEmpty() ? statusKey
                : (pe$anyBlocked() ? "pe.gt.hatch.gui.conflict_hint" : "");
            if (!reasonKey.isEmpty() && !reasonKey.equals(footerKey)) {
                drawCenteredString(
                    fontRendererObj,
                    StatCollector.translateToLocal(reasonKey),
                    width / 2,
                    height - 24,
                    PE_COLOR_WARN);
            }
            super.drawScreen(mouseX, mouseY, partialTicks);
            // 组网那一行的频率框（画在按钮之上）与样板输入总成那一行的灰显；两个都在 super 之后，所以盖在行按钮上。
            pe$drawNyarOverlay(mouseX, mouseY);
            pe$drawRailTooltip(mouseX, mouseY);
            pe$drawChildInheritTooltip(mouseX, mouseY);
            pe$drawIsolationTooltip(mouseX, mouseY);
        }

        private void pe$drawOverview() {
            final int left = pe$panelLeft() + 4;
            fontRendererObj
                .drawString(
                    StatCollector.translateToLocal("pe.gt.hatch.gui.title"),
                    left,
                    pe$panelTop() + 4,
                    PE_COLOR_TEXT);
            if (HatchRole.isEmpty(registered)) {
                fontRendererObj.drawString(
                    StatCollector.translateToLocal("pe.gt.hatch.gui.empty"),
                    left,
                    pe$panelTop() + 18,
                    PE_COLOR_WARN);
            }
            if (pe$pageCount() > 1) {
                final String pagesText = (page + 1) + " / " + pe$pageCount();
                fontRendererObj.drawString(
                    pagesText,
                    pe$panelRight() - 4 - fontRendererObj.getStringWidth(pagesText),
                    pe$panelTop() + 4,
                    PE_COLOR_DIM);
            }
        }

        private void pe$drawPatternPane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            if (!pe$isRegistered(role)) return;
            final String line = !pe$isActive(role) ? "pe.gt.hatch.gui.pattern_off" : "pe.gt.hatch.gui.pattern_opening";
            pe$drawBodyLine(0, StatCollector.translateToLocal(line), PE_COLOR_BODY);
            if (pe$isOn(role)) {
                pe$drawBodyLine(1, StatCollector.translateToLocal("pe.gt.hatch.gui.pattern_hint"), PE_COLOR_DIM);
            }
        }

        private void pe$drawMePane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            final boolean proxy = (meState & MTEHatchProjectEBase.PE_ME_PROXY) != 0;
            final boolean powered = (meState & MTEHatchProjectEBase.PE_ME_POWERED) != 0;
            final boolean online = (meState & MTEHatchProjectEBase.PE_ME_ONLINE) != 0;
            pe$drawBodyLine(
                0,
                StatCollector.translateToLocal("pe.gt.hatch.me.link") + ": " + StatCollector.translateToLocal(
                    !proxy ? "pe.gt.hatch.info.no_proxy" : online ? "pe.gt.hatch.info.online" : "pe.gt.hatch.info.offline"),
                !proxy ? PE_COLOR_DIM : online ? PE_COLOR_GOOD : PE_COLOR_BAD);
            pe$drawBodyLine(
                1,
                StatCollector.translateToLocal("pe.gt.hatch.me.power") + ": "
                    + StatCollector.translateToLocal(powered ? "gui.yes" : "gui.no"),
                powered ? PE_COLOR_BODY : PE_COLOR_BAD);
            pe$drawBodyLine(
                2,
                StatCollector.translateToLocal("pe.gt.hatch.me.cache") + ": " + meCache + " / "
                    + MTEHatchProjectEBase.PE_MAX_CACHED_STACKS,
                meCache >= MTEHatchProjectEBase.PE_MAX_CACHED_STACKS ? PE_COLOR_WARN : PE_COLOR_BODY);
            pe$drawBodyLine(3, StatCollector.translateToLocal("pe.gt.hatch.me.note"), PE_COLOR_DIM);
        }

        private void pe$drawManualPane() {
            final String tier = pe$roleBlockToken();
            final boolean assembly = "red_matter".equals(tier) || "pan_galactic".equals(tier);
            final String body = assembly
                ? lang("pe.gt.hatch.gui.manual_assembly_body", "18 item slots and 18 tanks of 2,147,483,647 mB each.")
                : lang("pe.gt.hatch.gui.manual_body", "Manual input with 121 item slots and a virtual circuit.");
            final String hint = assembly
                ? lang("pe.gt.hatch.gui.manual_assembly_hint", "Load items above. Fill or drain the tanks below.")
                : lang("pe.gt.hatch.gui.manual_hint", "Open the page to load items and set the virtual circuit.");
            pe$drawInputPagePane(body, hint);
        }

        private void pe$drawStockingPane() {
            final boolean pan = "pan_galactic".equals(pe$roleBlockToken());
            final String body = lang("pe.gt.hatch.gui.stocking_body", "Draws items and fluids from the network on demand.");
            final String hint = pan
                ? lang("pe.gt.hatch.gui.stocking_pan_hint", "Drag item and fluid markers from NEI and set the virtual circuit.")
                : lang("pe.gt.hatch.gui.stocking_hint", "Drag items and fluids from NEI onto their marker slots.");
            pe$drawInputPagePane(body, hint);
        }

        private void pe$drawInputPagePane(String body, String hint) {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            if (!pe$isRegistered(role)) return;
            final int rows = Math.max(0, (pe$poolRoom() - pe$bodyTop()) / PE_BODY_LINE_HEIGHT);
            final boolean pageOpen = pe$isOn(role);
            final List<String> shownBody = PeTextWrap.cap(PeTextWrap.wrap(body, pe$noteWidth(), pe$noteMeasure()),
                Math.max(0, rows - (pageOpen ? 1 : 2)), pe$noteWidth(), pe$noteMeasure());
            final List<String> shownHint = PeTextWrap.cap(PeTextWrap.wrap(hint, pe$noteWidth(), pe$noteMeasure()),
                Math.max(0, rows - shownBody.size() - (pageOpen ? 0 : 1)), pe$noteWidth(), pe$noteMeasure());
            pe$drawNoteLines(0, shownBody, PE_COLOR_BODY);
            pe$drawNoteLines(shownBody.size(), shownHint, PE_COLOR_DIM);
            int freeRow = shownBody.size() + shownHint.size();
            if (!pageOpen && freeRow < rows) {
                pe$drawBodyLine(freeRow++, lang("pe.gt.hatch.gui.page_off", "Switch this role on to open its page."),
                    PE_COLOR_NOTICE);
            }
            pe$drawRoleLore(freeRow, 0);
        }

        /** Role 8's pane: the repair, and which of the two parameters this block keeps. */
        private void pe$drawMaintenancePane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            if (!pe$isRegistered(role)) return;
            pe$drawBodyLine(
                0,
                lang("pe.gt.hatch.gui.maintenance_body", "Repairs the machine for free: no tools, no supplies."),
                PE_COLOR_BODY);
            pe$drawBodyLine(
                1,
                lang(
                    "pe.gt.hatch.gui.maintenance_hint",
                    "The page holds the recipe parameters of this block's tier."),
                PE_COLOR_DIM);
            if (!pe$isOn(role)) {
                pe$drawBodyLine(
                    2,
                    lang("pe.gt.hatch.gui.page_off", "Switch this role on to open its page."),
                    PE_COLOR_NOTICE);
            }
        }

        /**
         * <b>Role 57's pane: the five PCB factory structures, one purchase row each.</b> The pane prints the tier the
         * grants unlock and nothing else: every row is a button, because the price is paid in one click out of the
         * player's own inventory ({@code PePcbState#install}) and a row that has nothing to step has nothing to type.
         *
         * <p><b>What a row's label is.</b> The state, not the row's name alone - unlocked, ready (the inventory covers
         * the whole price), short of material, or waiting for its prerequisite - and it is refreshed from the open packet
         * rather than from a local guess ({@link #refreshLabels}), so a row the block refused comes back unchanged with
         * the reason in the panel's footer ({@code MTEHatchProjectEBase#pe$setStatus}).</p>
         *
         * <p><b>The two dependencies are drawn, not enforced here.</b> {@link #pe$pcbRowEnabled} greys out a row whose
         * prerequisite is missing, which is the same rule the block applies; the block stays the one that decides.</p>
         */
        private void pe$drawPcbPane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            if (!pe$isRegistered(role)) return;
            // The celestial mode paints the six switch names with a moving rainbow, and refreshLabels runs on events
            // only - a label written there would sit on one frame of it. Rewriting them here is six short strings a
            // frame, and nothing at all while the mode is off.
            if (pe$pcbCelestialOn()) pe$renewPcbFlagLabels();
            final int level = PePcbState.level(pcbMask);
            pe$drawBodyLine(
                0,
                lang("pe.gt.hatch.gui.pcb_level", "Structures unlocked") + ": " + (level <= 0 ? "-" : Integer.toString(level)),
                level <= 0 ? PE_COLOR_DIM : PE_COLOR_GOOD);
            // The parameters, on the rows their buttons occupy: the three numbers print what the block holds (the current
            // is derived from C and L and has no row of its own), the two captions name the groups whose flags the button
            // rows under them switch, and the last line says where the line width comes from - the host side owns W, so
            // this pane deliberately has no control for it.
            for (int i = 0; i <= PePcbParams.PE_PARAM_L; i++) {
                pe$drawPcbParamLine(i, pe$pcbParamLabel(i), pe$pcbParamTextWidth(), PE_COLOR_TEXT);
            }
            // The two captions name the rule the block applies: "one at most" where the switches are a button group, and
            // "any combination" on the celestial hatch, where they are six independent switches (pcbExtra).
            pe$drawPcbParamLine(
                PE_PCB_ROW_FINISH_CAPTION,
                (pe$pcbMultiFlags() ? lang("pe.gt.hatch.gui.pcb_group_finish_multi", "Surface finish, any combination")
                    : lang("pe.gt.hatch.gui.pcb_group_finish", "Surface finish, one at most")) + ": "
                    + pe$pcbFlagState(PePcbParams.PE_PARAM_G, PePcbParams.PE_PARAM_O),
                pe$panelWidth() - 8,
                PE_COLOR_DIM);
            pe$drawPcbParamLine(
                PE_PCB_ROW_MATTER_CAPTION,
                (pe$pcbMultiFlags() ? lang("pe.gt.hatch.gui.pcb_group_matter_multi", "Matter grade, any combination")
                    : lang("pe.gt.hatch.gui.pcb_group_matter", "Matter grade, one at most")) + ": "
                    + pe$pcbFlagState(PePcbParams.PE_PARAM_M, PePcbParams.PE_PARAM_R),
                pe$panelWidth() - 8,
                PE_COLOR_DIM);
            // The last line of the parameters, and the last thing this pane draws: the factors and the width they were
            // settled at share it, which is one row less than the hint and the factors took before. Under it only
            // controls sit - the celestial switch where the block has one, then the four presets, which have no caption of
            // their own because a preset's name is what its button says.
            pe$drawPcbFactorsLine();
        }

        /** The y of purchase row {@code index}: one line under the pane's own, 22 apart (18 high, 4 of air). */
        private int pe$pcbRowTop(int index) {
            return pe$bodyTop() + PE_BODY_LINE_HEIGHT + 2 + index * PE_MANA_ROW;
        }

        /** One row's label: the row's name, then the state the last open packet left it in. */
        private String pe$pcbLabel(int index) {
            final PePcbUpgrade upgrade = PePcbUpgrade.byIndex(index);
            if (upgrade == null) return "";
            return PePcbGrants.pe$text(upgrade.langKey(), upgrade.name()) + " - " + pe$pcbStateText(upgrade);
        }

        private String pe$pcbStateText(PePcbUpgrade upgrade) {
            if (PePcbState.has(pcbMask, upgrade)) return lang("pe.gt.hatch.gui.pcb_granted", "Unlocked");
            final PePcbUpgrade prerequisite = upgrade.prerequisite();
            if (prerequisite != null && !PePcbState.has(pcbMask, prerequisite)) {
                return lang("pe.gt.hatch.gui.pcb_needs", "Needs") + " "
                    + PePcbGrants.pe$text(prerequisite.langKey(), prerequisite.name());
            }
            final EntityPlayer player = Minecraft.getMinecraft().thePlayer;
            return PePcbState.affordable(player, upgrade) ? lang("pe.gt.hatch.gui.pcb_ready", "Ready")
                : lang("pe.gt.hatch.gui.pcb_short", "Materials missing");
        }

        /** A row is clickable while it is not granted yet and its prerequisite is: the block's own rule, drawn here. */
        private boolean pe$pcbRowEnabled(PePcbUpgrade upgrade) {
            if (upgrade == null || PePcbState.has(pcbMask, upgrade)) return false;
            final PePcbUpgrade prerequisite = upgrade.prerequisite();
            return prerequisite == null || PePcbState.has(pcbMask, prerequisite);
        }

        /**
         * <b>The ten parameters of role 57's pane: four steppers, and the two flag button groups under them.</b> A number
         * gets a row of its own - its value and its domain drawn at the left of it, "-" and "+" at the right of the very
         * same row - and the six flags share two rows, one per group, because a group is what those rows mean: G/S/A/O
         * hold at most one lit button and M/R hold at most one, and the block applies that same rule when a click arrives
         * ({@link PePcbParams#pe$setFlag}), so the button that is lit is always the one the block holds.
         *
         * <p>The block starts under the five purchase rows ({@link #pe$pcbRowTop}) and is ten rows of
         * {@link #PE_PCB_PARAM_ROW} - the nine controls and the factors line, then the presets - which is {@code 180}
         * pixels, the height nine 20-high rows used to take. Shift on a stepper multiplies its step by ten, which is what
         * makes 50..200 um usable at all.</p>
         */
        private void pe$initPcbParams(int left, int w) {
            for (int i = 0; i <= PePcbParams.PE_PARAM_L; i++) {
                final int y = pe$pcbParamTop(i);
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_PCB_STEP + 2 * i,
                        left + w - 2 * PE_PCB_STEP_BUTTON_WIDTH - 4,
                        y,
                        PE_PCB_STEP_BUTTON_WIDTH,
                        18,
                        "-"));
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_PCB_STEP + 2 * i + 1,
                        left + w - PE_PCB_STEP_BUTTON_WIDTH,
                        y,
                        PE_PCB_STEP_BUTTON_WIDTH,
                        18,
                        "+"));
            }
            final int finishWidth = (w - 3 * 4) / 4;
            for (int i = PePcbParams.PE_PARAM_G; i <= PePcbParams.PE_PARAM_O; i++) {
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_PCB_FLAG + i - PePcbParams.PE_PARAM_G,
                        left + (i - PePcbParams.PE_PARAM_G) * (finishWidth + 4),
                        pe$pcbParamTop(PE_PCB_ROW_FINISH),
                        finishWidth,
                        18,
                        pe$pcbFlagLabel(i)));
            }
            final int matterWidth = (w - 4) / 2;
            for (int i = PePcbParams.PE_PARAM_M; i <= PePcbParams.PE_PARAM_R; i++) {
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_PCB_FLAG + i - PePcbParams.PE_PARAM_G,
                        left + (i - PePcbParams.PE_PARAM_M) * (matterWidth + 4),
                        pe$pcbParamTop(PE_PCB_ROW_MATTER),
                        matterWidth,
                        18,
                        pe$pcbFlagLabel(i)));
            }
        }

        /**
         * <b>The preset row, and the celestial switch above it where the block carries one.</b> The switch is one button
         * across the pane - its label is the state, the rule every switch of this panel follows - and the four presets
         * share the row under it, a quarter of the width each. The block without the switch puts them on its row
         * ({@link #pe$pcbPresetSlot}), so neither tier carries an empty gap and the caption row the presets used to need
         * is gone: a preset's name is what its button says.
         *
         * <p>Which table a click names is <b>not</b> decided here: the four columns carry the same names in both tiers, and
         * the block resolves its own row ({@code MTEHatchProjectEBase#PE_OP_PCB_PRESET}).</p>
         */
        private void pe$initPcbPresets(int left, int w) {
            if (pe$pcbCelestialSupported()) {
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_PCB_CELESTIAL,
                        left,
                        pe$pcbParamTop(PE_PCB_ROW_CELESTIAL),
                        w,
                        18,
                        pe$pcbCelestialLabel()));
            }
            final int presetWidth = (w - 3 * 4) / 4;
            for (int i = 0; i < PePcbPresets.PE_PRESET_COUNT; i++) {
                buttonList.add(
                    new GuiButton(
                        PE_BUTTON_PCB_PRESET + i,
                        left + i * (presetWidth + 4),
                        pe$pcbParamTop(pe$pcbPresetSlot()),
                        presetWidth,
                        18,
                        pe$pcbPresetLabel(i)));
            }
        }

        /** Whether the block's six PCB switches are independent, as the last open packet said (see {@link #pcbExtra}). */
        private boolean pe$pcbMultiFlags() {
            return (pcbExtra & MTEHatchProjectEBase.PE_PCB_EXTRA_MULTI_FLAGS) != 0;
        }

        /** Whether the block carries role 57's celestial switch: the one row this pane draws only for one tier. */
        private boolean pe$pcbCelestialSupported() {
            return (pcbExtra & MTEHatchProjectEBase.PE_PCB_EXTRA_CELESTIAL) != 0;
        }

        /** Whether that switch is on. */
        private boolean pe$pcbCelestialOn() {
            return (pcbExtra & MTEHatchProjectEBase.PE_PCB_EXTRA_CELESTIAL_ON) != 0;
        }

        /**
         * The slot the four preset buttons occupy: the row under the celestial switch on the block that carries one, and
         * that switch's row on the block that does not - so the red matter pane carries no empty gap where a switch it
         * does not have would be, and the two tiers still share one layout. The pane's height is derived from this, never
         * typed twice.
         */
        private int pe$pcbPresetSlot() {
            return pe$pcbCelestialSupported() ? PE_PCB_ROW_PRESET : PE_PCB_ROW_CELESTIAL;
        }

        /** One preset's button: the column's name from the language file - the same four names in both tiers. */
        private String pe$pcbPresetLabel(int column) {
            final PePcbPresets.Preset preset = PePcbPresets.pe$preset(column, pe$pcbCelestialSupported());
            return preset == null ? "" : PePcbGrants.pe$text(preset.pe$langKey(), preset.pe$name());
        }

        /**
         * The celestial switch's label: the state, the rule every switch of this panel follows - and, while the mode is
         * on, what that mode settles to. That second half was a line of its own under the switch until the pane had to
         * lose a row; the button is where a player looks for the state, so it carries it now.
         */
        private String pe$pcbCelestialLabel() {
            return lang("pe.gt.hatch.gui.pcb_celestial", "Celestial mode") + ": "
                + (pe$pcbCelestialOn() ? lang("pe.gt.hatch.gui.pcb_celestial_on_fixed", "on (fixed output)")
                    : lang("pe.gt.hatch.gui.pcb_celestial_off", "off"));
        }

        /** The y of one row of the parameter block, counted from the first row under the five purchase rows. */
        private int pe$pcbParamTop(int slot) {
            return pe$pcbRowTop(PePcbUpgrade.values().length) + slot * PE_PCB_PARAM_ROW;
        }

        /** How much of a parameter row its text may use: what the two stepper glyphs at the right of it leave. */
        private int pe$pcbParamTextWidth() {
            return Math.max(24, pe$panelWidth() - 2 * PE_PCB_STEP_BUTTON_WIDTH - 12);
        }

        /** One line of the parameter block, folded to the width its row leaves; the row's own buttons draw themselves. */
        private void pe$drawPcbParamLine(int slot, String text, int width, int color) {
            fontRendererObj.drawString(
                fontRendererObj.trimStringToWidth(text, width),
                pe$panelLeft() + 4,
                pe$pcbParamTop(slot) + 5,
                color);
        }

        /**
         * <b>The factors line: what the nine parameters above produce at the width the machine really runs.</b> The three
         * multipliers and the yield are {@link PePcbFormula}'s, computed here instead of sent, because that class is plain
         * arithmetic both sides can run and four more numbers in the packet would be a second copy of it -
         * {@link PePcbParams#pe$formula} is the very assembly the block's own recipe check uses. The width is the host's and
         * arrives with the open packet; {@code 0} there means no controller answered, which is drawn as
         * {@link PePcbFormula#PE_DEFAULT_W}.
         *
         * <p><b>One line, and it has to stay inside the panel.</b> The width rides this line as its last token instead of
         * on a line of its own - that row is where the celestial switch and the presets went - so the token is the short
         * form ({@code W=100um}, with neither "from the host" nor "by default") and the separator is two spaces: that is
         * what keeps the widest set inside {@code pe$panelWidth() - 8}, 228 pixels at the nominal width. With the celestial
         * mode on the token's value is the scrambled stand-in ({@link #pe$pcbScramble}) and the numbers beside it are the
         * fixed ones ({@link #pe$pcbFactors}). The line is drawn through {@link #pe$drawPcbParamLine}, so a font that still
         * measures it wider is folded to that width rather than written past the panel edge.</p>
         *
         * <p>A parameter set the formula refuses draws one line saying so instead: the block runs GregTech's own numbers in
         * that state, so printing four values nobody would use would be worse than printing none.</p>
         */
        private void pe$drawPcbFactorsLine() {
            final double hostWUm = PEGTHatchNetwork.pe$unpackWUm(pcbWUm10);
            final double wUm = hostWUm > 0.0 ? hostWUm : PePcbFormula.PE_DEFAULT_W;
            // Both states print one token; only its value differs - the width the host sent, or the stand-in for a mode
            // that reads none of D, C, L and W.
            final String width = langFormat(
                "pe.gt.hatch.gui.pcb_w_value",
                "W=%sum",
                pe$pcbCelestialOn() ? pe$pcbScramble() : pe$pcbWidthText(wUm));
            final PePcbFormula.Result result = pe$pcbFactors(wUm);
            if (result == null) {
                pe$drawPcbParamLine(
                    PE_PCB_ROW_FACTORS,
                    lang(
                        "pe.gt.hatch.gui.pcb_factors_invalid",
                        "My/Mt/Mc/yield: a parameter is out of its range"),
                    pe$panelWidth() - 8,
                    PE_COLOR_WARN);
                return;
            }
            final String factors = langFormat(
                "pe.gt.hatch.gui.pcb_factors",
                "My %s  Mt %s  Mc %s  \u03B7 %s",
                pe$pcbMultiplier(result.my),
                pe$pcbMultiplier(result.mt),
                pe$pcbMultiplier(result.mc),
                pe$pcbNumber(result.eta * 100.0, 1) + "%");
            pe$drawPcbParamLine(
                PE_PCB_ROW_FACTORS,
                factors + "  " + width,
                pe$panelWidth() - 8,
                result.eta >= PePcbFormula.PE_ETA_DETERMINISTIC_THRESHOLD ? PE_COLOR_TEXT : PE_COLOR_NOTICE);
        }

        /**
         * <b>The four numbers of that line, or {@code null} where the formula refuses the set.</b> Two paths, one answer:
         * with the celestial mode on, the four fixed numbers of {@code PePcbHost#pe$result} - the mode reads none of the
         * nine parameters, so pricing them would print numbers the machine does not run - and otherwise the formula over
         * the set the block holds, evaluated under the block's own flag form
         * ({@link PePcbParams#pe$multiFlags()}) because the exclusive form would refuse to price a celestial set that is
         * legal on the block.
         */
        private PePcbFormula.Result pe$pcbFactors(double wUm) {
            if (pe$pcbCelestialOn()) {
                return PePcbFormula.pe$of(
                    PePcbHost.PE_CELESTIAL_MY,
                    PePcbHost.PE_CELESTIAL_MT,
                    PePcbHost.PE_CELESTIAL_MC,
                    PePcbHost.PE_CELESTIAL_ETA);
            }
            try {
                return PePcbFormula.pe$compute(pcbParams.pe$formula(wUm), pe$pcbMultiFlags());
            } catch (RuntimeException outOfDomain) {
                // Not a fault: PePcbParams#pe$valid answers the same way for the same numbers, and the block then runs
                // the machine's own recipe. The pane draws the line that says so.
                return null;
            }
        }

        /**
         * One number of that line. A non-finite value prints as {@code -} instead of {@code NaN}/{@code Infinity}: the
         * formula's domain allows neither, so this can only come from a save file, and a dash is what the pane already uses
         * for "not set". The decimals are the line's own - two for a multiplier, one for a percentage.
         */
        private static String pe$pcbNumber(double value, int decimals) {
            if (Double.isNaN(value) || Double.isInfinite(value)) return "-";
            return String.format("%." + decimals + "f", value);
        }

        /**
         * One multiplier of that line, at the precision it needs. Two decimals read every multiplier the formula prices,
         * but under a hundredth they would print the celestial mode's {@code Mt 0.002} as {@code 0.00} - a number that says
         * no time at all. So a third decimal, and a fourth for a value smaller still, carries it instead; past that the
         * zero itself is the honest answer.
         */
        private static String pe$pcbMultiplier(double value) {
            if (Double.isNaN(value) || Double.isInfinite(value)) return "-";
            if (Math.abs(value) >= 0.01) return String.format("%.2f", value);
            int decimals = 3;
            while (decimals < 6 && Math.round(value * Math.pow(10.0, decimals)) == 0) decimals++;
            return String.format("%." + decimals + "f", value);
        }

        /**
         * One line width as the factors line prints it: a whole width without a tail ({@code W=100um}), a fractional one
         * with its single decimal. The line has 228 pixels for four numbers and this token, so the {@code .0} of a whole
         * width is two pixels nobody can spare - and every preset's width is whole.
         */
        private static String pe$pcbWidthText(double um) {
            return um == Math.rint(um) ? pe$pcbNumber(um, 0) : pe$pcbNumber(um, 1);
        }

        /**
         * One number's row: its name, its domain and the value the block holds, in the unit the block reads it in. The two
         * ends of the domain are {@link PePcbParams}' constants and not a second copy in the language file, so a label can
         * never name a range the block does not clamp to; only the name and the unit are translated.
         */
        private String pe$pcbParamLabel(int index) {
            // The mode reads none of these three, so their values take the stand-in and only the name and the domain - which
            // still say what the dial means - stay readable.
            final String value = pe$pcbCelestialOn() ? pe$pcbScramble() : pe$pcbValueText(index);
            switch (index) {
                case PePcbParams.PE_PARAM_D:
                    return lang(
                        "pe.gt.hatch.gui.pcb_param_d",
                        "D thickness (mm)",
                        pe$pcbBound(PePcbParams.PE_D_MIN),
                        pe$pcbBound(PePcbParams.PE_D_MAX)) + ": " + value;
                case PePcbParams.PE_PARAM_C:
                    return lang(
                        "pe.gt.hatch.gui.pcb_param_c",
                        "C copper (oz)",
                        pe$pcbBound(PePcbParams.PE_C_MIN),
                        pe$pcbBound(PePcbParams.PE_C_MAX)) + ": " + value;
                case PePcbParams.PE_PARAM_L:
                    return lang(
                        "pe.gt.hatch.gui.pcb_param_l",
                        "L spacing (um)",
                        pe$pcbBound(PePcbParams.PE_L_MIN),
                        pe$pcbBound(PePcbParams.PE_L_MAX)) + ": " + value;
                default:
                    return "";
            }
        }

        /** One number as the block holds it: D and C on their 0.1 grid, L in whole units. */
        private String pe$pcbValueText(int index) {
            final double raw = pcbParams.pe$raw(index);
            if (index == PePcbParams.PE_PARAM_D || index == PePcbParams.PE_PARAM_C) {
                final long tenths = Math.round(raw * 10.0);
                return (tenths / 10L) + "." + Math.abs(tenths % 10L);
            }
            return Long.toString(Math.round(raw));
        }

        /** One end of a domain as a label prints it: a whole number without a tail, the 0.1 grid with its one decimal. */
        private static String pe$pcbBound(double bound) {
            final long tenths = Math.round(bound * 10.0);
            return tenths % 10L == 0L ? Long.toString(tenths / 10L) : (tenths / 10L) + "." + (tenths % 10L);
        }

        /** One flag's name; the six words live in the language files, like every other string of this panel. */
        private String pe$pcbFlagName(int index) {
            switch (index) {
                case PePcbParams.PE_PARAM_G:
                    return lang("pe.gt.hatch.gui.pcb_flag_g", "G gold");
                case PePcbParams.PE_PARAM_S:
                    return lang("pe.gt.hatch.gui.pcb_flag_s", "S tin");
                case PePcbParams.PE_PARAM_A:
                    return lang("pe.gt.hatch.gui.pcb_flag_a", "A silver");
                case PePcbParams.PE_PARAM_O:
                    return lang("pe.gt.hatch.gui.pcb_flag_o", "O OSP");
                case PePcbParams.PE_PARAM_M:
                    return lang("pe.gt.hatch.gui.pcb_flag_m", "M dark");
                case PePcbParams.PE_PARAM_R:
                    return lang("pe.gt.hatch.gui.pcb_flag_r", "R red");
                default:
                    return "";
            }
        }

        /**
         * One flag button's label. On an ordinary block the tint is the one its group holds; under the celestial mode, which
         * reads none of the six, the name takes a per-letter gradient instead, so no button claims a switch that does
         * nothing. Either way the label and the caption ({@link #pe$pcbFlagState}) are drawn from the block's last answer
         * rather than from a click this side made, so the two cannot disagree - and the caption spells the choice out,
         * because a tint alone would be the only thing saying which of four finishes is installed.
         */
        private String pe$pcbFlagLabel(int index) {
            final String name = pe$pcbFlagName(index);
            // The mode reads none of the six either, so their buttons carry the gradient and no tint: a lit button would
            // point at a choice the block does not make. The caption above them still names the set.
            if (pe$pcbCelestialOn()) return pe$pcbGradient(name);
            return pcbParams.pe$flag(index) ? "\u00A7a" + name : name;
        }

        /**
         * <b>The stand-in a value takes while the celestial mode is on: this mod's own rainbow glitch.</b> Three glyphs, one
         * hue each, every one of them under its own obfuscation run - which is what {@code ToolTipHelper.getRainbowGlitch}
         * emits and what a single leading {@code \u00A7k} cannot do: in 1.7.10 a colour code <em>clears</em> obfuscation, so
         * one code in front of three colours would print three plain letters. The mode reads none of D, C, L and W, so the
         * pane shows that a value exists without naming the one the block ignores.
         */
        private static String pe$pcbScramble() {
            return moze_intel.projecte.utils.ToolTipHelper.getRainbowGlitch(3);
        }

        /**
         * That stand-in's readable cousin: GregTech's own per-letter rainbow ({@code StringUtils.applyRainbow}), the one the
         * pack already uses for names like the paradox line. No obfuscation here - these six names are the choice itself and
         * have to stay legible.
         */
        private static String pe$pcbGradient(String text) {
            // The hue walks with the clock: applyRainbow's offset parameter exists for exactly this, and a label painted
            // once would freeze one frame of the cycle the pack's own rainbow names show.
            return gregtech.api.util.StringUtils.applyRainbow(text, (int) (System.currentTimeMillis() / 80L));
        }

        /**
         * The flags one group currently holds, comma separated, or "-": what that group's caption line prints beside its
         * own name. All of them, not the first: on a block whose switches are independent a group can hold several, and a
         * caption that named one of them would be the panel hiding the other.
         */
        private String pe$pcbFlagState(int from, int to) {
            final StringBuilder held = new StringBuilder();
            for (int i = from; i <= to; i++) {
                if (!pcbParams.pe$flag(i)) continue;
                if (held.length() > 0) held.append(", ");
                held.append(pe$pcbFlagName(i));
            }
            return held.length() == 0 ? "-" : held.toString();
        }

        /**
         * One parameter intent to the block. Nothing is applied locally: the answer is a fresh open packet
         * ({@code MTEHatchProjectEBase#PE_OP_PCB_PARAM}), which is also how a value clamped at an end of its domain comes
         * back to this side - so the panel never prints a number the block does not hold.
         */
        private void pe$sendPcbParam(int index, int payload) {
            PEGTHatchNetwork.sendOp(
                tileX,
                tileY,
                tileZ,
                HatchRole.PCB_FACTORY.ordinal(),
                MTEHatchProjectEBase.PE_OP_PCB_PARAM,
                PePcbParams.pe$intent(index, payload));
        }

        /** Replaces the decoded set from the packet's two words; the caller decides whether that needs a relabel. */
        private void pe$setPcbParams(int a, int b) {
            this.pcbParamsA = a;
            this.pcbParamsB = b;
            this.pcbParams = PePcbParams.pe$fromWire(a, b, pe$pcbMultiFlags());
        }

        /**
         * The pane of a role whose port is implemented but which has no window: what it does, then what the host sees
         * without it. The text lives in the lang files only - one pane serves five roles, so the strings are written
         * once per language instead of twice, and the header above already carries the on/off state that the four page
         * panes repeat as {@code page_off}.
         *
         * <p><b>Both lines wrap now ({@link #pe$drawNoteText}).</b> A note pane used to print its body and its hint as one
         * {@code drawString} each, which ran straight past the panel's right edge once a sentence was longer than the
         * 228px column: the petrochemical trio's hints are three times that. They are now folded to the pane's own content
         * width, and the folded lines are given the room they need ({@link #pe$noteRows}) - what the pane prints under them
         * starts at {@link #pe$noteRow} and moves down with them, so the note text ends above the role switch instead of
         * running into it, and only a pane too short for both is cut at all.</p>
         */
        private void pe$drawNotesPane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            // Role 24's slot comes before the "not registered" return below, alone of everything this pane draws: a slot
            // that a switched off row still holds arrays in has to stay visible, and this pane is the only way to take
            // them back out.
            if (role == HatchRole.CELESTIAL_DIVERGENCE) pe$drawAstralSlot();
            // A detached row (the IC2 reactor trio) is never registered - it owns no GT slot and is switched on by the block
            // itself - so the "nothing enabled here" return below must not swallow its pane: the status rows and role 36's
            // two parameters are the whole of what the row does.
            if (!pe$isRegistered(role) && !pe$detached(role)) return;
            pe$drawNoteText(role);
            // Everything under the note text counts from this row, never from a constant: the text is as tall as its own
            // wrapped line count, and the block below it follows instead of being overrun by it.
            final int row = pe$noteRow(role);
            // The ritual link's status line, on the row the note text left free: the client's own copy of what
            // PeStarCrushing#pe$statusOf built on the server, so the player sees why the offering bus did nothing
            // without a [PEStar] log behind a debug switch they cannot read.
            if (role == HatchRole.STAR_CRUSHING_PAN_GALACTIC) pe$drawStarStatusLine(row);
            // 角色 7（消声仓）：v4-b 的三个数（固定减污、触发概率、返还率）与它们的那条规矩。两行笔记说不清"这一档
            // 到底减多少"，而这三个数就是这一行全部的可配置答案——没有按钮，也不需要按钮。
            if (role == HatchRole.MUFFLER) pe$drawMufflerValues(row);
            if (pe$reactorTrio(role)) pe$drawDetachedStatus(role);
            if (role == HatchRole.BOUNDLESS_HARMONY) {
                pe$drawBodyLine(row,
                    StatCollector.translateToLocalFormatted("pe.gt.hatch.gui.harmony_values", harmonyTime,
                        harmonyChance / 100d),
                    PE_COLOR_GOOD);
                pe$drawParallelCeiling(row);
                // The switch's label is the block's answer, so it follows the description packet without a re-layout - the
                // rule pe$refreshSpectralOrderLabel follows for role 27's row in the branch under this one.
                pe$refreshHarmonySpacetimeLabel();
            }
            if (atomField != null) {
                pe$drawBodyLine(row, langFormat("pe.gt.hatch.gui.atom_multiplier_value", "Multiplier: %sx",
                    pe$atomText()), PE_COLOR_TEXT);
                atomField.drawTextBox();
                pe$drawWrappedRow(row + 2, pe$atomHint(), PE_COLOR_DIM);
            }
            if (role == HatchRole.SPECTRAL_DECOMPOSITION) {
                // Role 27's exponent: the block's current number, the field that replaces it, and the grid it is snapped to.
                // The field itself is drawn here rather than by the button list because it is not a button, exactly like
                // role 18's (PE_SPECTRAL_FIELD_ROW is the line it owns, and no text is drawn there).
                pe$drawBodyLine(
                    row,
                    lang("pe.gt.hatch.gui.spectral_exponent", "Exponent") + ": " + pe$spectralText(),
                    PE_COLOR_TEXT);
                pe$drawBodyLine(
                    row + 2,
                    lang(
                        "pe.gt.hatch.gui.spectral_exponent_range",
                        "Type 0.50 to 1.50, step 0.05, then press Enter; default 1.25"),
                    PE_COLOR_DIM);
                // The order row's label is the block's answer rather than a fixed word, and this pane already reads the tile
                // every frame for the exponent - so the label follows the description packet without a re-layout.
                pe$refreshSpectralOrderLabel();
                if (spectralField != null) {
                    // The block answers a submit with a description packet, and the handler re-pushes no open packet for
                    // this operation - so this pane, unlike role 18's, has to read the answer back itself. Unfocused means
                    // the block's number: that is what turns the "1.33" just typed into the 1.35 it was snapped to.
                    if (!spectralField.isFocused()) {
                        final String text = pe$spectralText();
                        if (!text.equals(spectralField.getText())) spectralField.setText(text);
                    }
                    spectralField.drawTextBox();
                }
            }
        }

        /**
         * <b>The note text, folded to the pane and given the height it actually needs.</b> Body first, hint under it, both
         * wrapped by {@link PeTextWrap#wrap(String, int, PeTextWrap.Measure)} on the panel's own content width
         * ({@code pe$panelWidth() - 8} = 228px at the nominal width) and measured with the very
         * {@code FontRenderer#getStringWidth} every other line of this panel is measured with - so folding and drawing can
         * never disagree about what fits.
         *
         * <p><b>Nothing is cut while the pane can hold the text.</b> The rows are {@link #pe$noteRows}: the folded line
         * count itself, or {@link #pe$noteMaxRows} - the room above the role switch, less the block this role prints under
         * the text ({@link #pe$noteBlockHeight}) - when that is the smaller of the two. Only then does
         * {@link PeTextWrap#cap} end a line with an ellipsis: the hint keeps {@code min(its line count, max(1, max / 2))} of
         * the budget, the body gets the rest and the hint then takes whatever the body did not use, so a long hint is never
         * squeezed out by a long body, and a pane whose hint has no translation (the hot ingot pair) hands the whole budget
         * to the body.</p>
         *
         * <p><b>What sits under the text follows it.</b> Role 24's slot, role 23's values and field, role 27's exponent and
         * range, the IC2 trio's status rows, and the buttons {@code initGui} places all count from {@link #pe$noteRow} -
         * a long note pushes that block down instead of being overrun by it, and {@link #pe$noteMaxRows} keeps the room for
         * that block - so a window too short for both is what cuts the text, never the text itself.</p>
         */
        // ---------------------------------------------------------------- roles 36-38: the IC2 reactor trio

        /**
         * Whether {@code role} is a detached row (the IC2 reactor trio). Decided off the role's own target, never off the
         * tile: it is a property of the family - {@code MTEHatchProjectEBase#pe$detached} asks the same question of the
         * same field - and going through the block made it answer "no" whenever the chunk was not loaded here, which is
         * the one case where the padlock hint and the pane's early return must not lie.
         */
        private boolean pe$detached(HatchRole role) {
            if (role == null) return false;
            final HatchRole.Target target = role.target();
            return target == HatchRole.Target.PRIVATE_IC2_REACTOR || target == HatchRole.Target.PRIVATE_BLOOD_ALTAR
                || target == HatchRole.Target.PRIVATE_RITUAL_STONE;
        }

        /**
         * Whether {@code role} belongs to the IC2 reactor trio, i.e. whether the two reactor status rows under the note text
         * are this row's. The BloodMagic four are detached on the same rule but read no reactor, so they must not get those
         * two lines printed above their own body text.
         */
        private boolean pe$reactorTrio(HatchRole role) {
            return role != null && role.target() == HatchRole.Target.PRIVATE_IC2_REACTOR;
        }

        /**
         * Whether the pane treats {@code role} as a row that is running: a registered row, or a detached one.
         *
         * <p>The IC2 reactor trio is switched on by the block itself and owns no GT slot, so it is never registered (see
         * {@code MTEHatchProjectEBase#pe$detached}) - gating the header on registration alone would print the padlock hint
         * on a row that is working, and would drop the body a line for a pane that has no such hint.</p>
         */
        private boolean pe$reachable(HatchRole role) {
            return pe$isRegistered(role) || pe$detached(role);
        }

        /** Role 36's threshold as the block holds it, or its default while this side cannot see the tile. */
        private int pe$reactorThreshold() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? MTEHatchProjectEBase.PE_REACTOR_THRESHOLD_DEFAULT : block.pe$reactorThresholdPercent();
        }

        /** Role 36's overclock switch as the block holds it; off while this side cannot see the tile. */
        private boolean pe$reactorOverclock() {
            final MTEHatchProjectEBase block = pe$block();
            return block != null && block.pe$reactorOverclock();
        }

        /** Whether the block is driving an IC2 reactor, as of its last description packet. */
        private boolean pe$reactorBound() {
            final MTEHatchProjectEBase block = pe$block();
            return block != null && block.pe$reactorBound();
        }

        /** Whether that reactor is shut down by the block's module right now. */
        private boolean pe$reactorShutdown() {
            final MTEHatchProjectEBase block = pe$block();
            return block != null && block.pe$reactorShutdown();
        }

        /** How long that shutdown has lasted in seconds, or {@code 0} while there is none. */
        private int pe$reactorShutdownSeconds() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? 0 : Math.max(0, block.pe$reactorShutdownSeconds());
        }

        /** The linked reactor's heat in percent, or {@code -1} while the block is not linked to one. */
        private int pe$reactorHeatPercent() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? -1 : block.pe$reactorHeatPercent();
        }

        /**
         * One step of role 36's threshold. This side keeps no copy of the number: the block clamps and snaps what arrives,
         * writes it and issues the description packet ({@code MTEHatchProjectEBase#pe$markReactorChanged}), and the pane
         * prints the block's answer one packet later - the rule {@link #pe$clickHarmonySpacetime} follows.
         */
        private void pe$stepReactorThreshold(int step) {
            PEGTHatchNetwork.sendOp(
                tileX,
                tileY,
                tileZ,
                HatchRole.SELF_CONTROL_REACTOR.ordinal(),
                MTEHatchProjectEBase.PE_OP_REACTOR_THRESHOLD,
                step);
        }

        /** One click of the overclock switch: the absolute state it is <b>not</b> showing goes out. */
        private void pe$clickReactorOverclock() {
            PEGTHatchNetwork.sendOp(
                tileX,
                tileY,
                tileZ,
                HatchRole.SELF_CONTROL_REACTOR.ordinal(),
                MTEHatchProjectEBase.PE_OP_REACTOR_OVERCLOCK,
                pe$reactorOverclock() ? 0 : 1);
        }

        /** The overclock switch's label: the state the block answers with, in the two keys the row owns. */
        private String pe$reactorOverclockLabel() {
            final boolean on = pe$reactorOverclock();
            return lang(
                on ? "pe.gt.hatch.gui.ic2_overclock_on" : "pe.gt.hatch.gui.ic2_overclock_off",
                on ? "Overclock radiator: ON" : "Overclock radiator: OFF");
        }

        /** Puts the block's current state on that switch; a no-op while the switch is not part of this pane. */
        private void pe$refreshReactorOverclockLabel() {
            for (Object element : buttonList) {
                final GuiButton button = (GuiButton) element;
                if (button.id == PE_BUTTON_REACTOR_OVERCLOCK) button.displayString = pe$reactorOverclockLabel();
            }
        }

        /**
         * <b>The IC2 reactor trio's status rows</b>, on the two rows the note text leaves free ({@link #pe$noteRow}) - as
         * many rows as the text took, never a fixed 2 and 3. Everything printed here is the block's answer from its last
         * description packet, so the pane can neither claim a link the block does not have nor hide a shutdown it is in; the
         * shutdown replaces the link line rather than adding one, because that is the state the player has to read first.
         *
         * <p>Role 36 owns the row under them as well (the threshold its two buttons walk), because those buttons and the
         * overclock switch are drawn under it by {@code initGui} - from the same row this method counts from.</p>
         */
        private void pe$drawDetachedStatus(HatchRole role) {
            final int row = pe$noteRow(role);
            final boolean bound = pe$reactorBound();
            final boolean shutdown = bound && pe$reactorShutdown();
            pe$drawBodyLine(
                row,
                shutdown
                    ? StatCollector
                        .translateToLocalFormatted("pe.gt.hatch.gui.ic2_shutdown", pe$reactorShutdownSeconds())
                    : lang(
                        bound ? "pe.gt.hatch.gui.ic2_linked" : "pe.gt.hatch.gui.ic2_unlinked",
                        bound ? "Reactor: linked" : "Reactor: not linked"),
                shutdown ? PE_COLOR_NOTICE : bound ? PE_COLOR_GOOD : PE_COLOR_DIM);
            final int heat = pe$reactorHeatPercent();
            pe$drawBodyLine(
                row + 1,
                heat < 0 ? lang("pe.gt.hatch.gui.ic2_heat_none", "Heat: -")
                    : StatCollector.translateToLocalFormatted("pe.gt.hatch.gui.ic2_heat", heat),
                PE_COLOR_TEXT);
            if (role != HatchRole.SELF_CONTROL_REACTOR) return;
            pe$drawBodyLine(
                row + 2,
                StatCollector.translateToLocalFormatted("pe.gt.hatch.gui.ic2_stop_at", pe$reactorThreshold()),
                PE_COLOR_TEXT);
            // The switch's text is the block's answer, so it follows the description packet without a re-layout - the rule
            // role 23's row follows in pe$drawNotesPane above.
            pe$refreshReactorOverclockLabel();
        }

        private void pe$drawNoteText(HatchRole role) {
            final PeTextWrap.Measure measure = pe$noteMeasure();
            final int width = pe$noteWidth();
            final int max = pe$noteMaxRows(role);
            final List<String> bodyLines = pe$noteBodyLines(role);
            final List<String> hintLines = pe$noteHintLines(role);
            final List<String> shownBody;
            final List<String> shownHint;
            if (bodyLines.size() + hintLines.size() <= max) {
                // The pane can hold the whole text: nothing is folded away, and the rows under it start that much lower.
                shownBody = bodyLines;
                shownHint = hintLines;
            } else {
                // Only a window too short for the block under the text gets here. The hint keeps a share of what is left
                // (at most half, at least one line) and the body takes the rest, so a long hint is never squeezed out by a
                // long body - and nothing is ever drawn below the last line of the budget.
                final int reserve = hintLines.isEmpty() ? 0 : Math.min(hintLines.size(), Math.max(1, max / 2));
                shownBody = PeTextWrap.cap(bodyLines, Math.max(1, max - reserve), width, measure);
                shownHint = PeTextWrap.cap(hintLines, Math.max(0, max - shownBody.size()), width, measure);
            }
            pe$drawNoteLines(0, shownBody, PE_COLOR_BODY);
            pe$drawNoteLines(shownBody.size(), shownHint, PE_COLOR_DIM);
            // Role lore, in the rows the block under the text leaves free. It never moves that block: the block starts at
            // pe$noteRow, which counts the note text alone.
            pe$drawRoleLore(shownBody.size() + shownHint.size(), pe$noteBlockHeight(role) / PE_BODY_LINE_HEIGHT);
        }

        /** One body line per entry, in order, starting at {@code firstIndex}. */
        private void pe$drawNoteLines(int firstIndex, List<String> lines, int color) {
            for (int i = 0; i < lines.size(); i++) pe$drawBodyLine(firstIndex + i, lines.get(i), color);
        }

        /**
         * One body row of text, folded to the pane and drawn over as many rows as it needs; answers the next free row.
         *
         * <p><b>Why a cursor instead of an index.</b> A pane whose sentences are longer than one panel line used to draw
         * them straight through the frame - the fixed index said where the text starts and nothing said where it
         * stopped. With a cursor every line below follows the one above it, and nothing is drawn past
         * {@link #pe$noteBottom()}, the row the role switch owns. A line that does not fit the last free row is dropped
         * whole rather than clipped mid-glyph.</p>
         */
        private int pe$drawWrappedRow(int row, String text, int color) {
            final List<String> lines = PeTextWrap.wrap(text, pe$noteWidth(), pe$noteMeasure());
            int drawn = 0;
            for (String line : lines) {
                if (pe$bodyLineTop(row + drawn) > pe$noteBottom()) break;
                pe$drawBodyLine(row + drawn, line, color);
                drawn++;
            }
            return row + Math.max(1, drawn);
        }

        /** How many numbered lore lines one role may carry, i.e. the highest {@code <role>.<n>} looked for. */
        private static final int PE_LORE_ROLE_LINES = 8;

        /**
         * <b>The scale the lore block is drawn at.</b> A lore line is prose - thirty-odd characters - and the panel is
         * 228px of nine-pixel glyphs, so at full size a single sentence needs two rows and four sentences turned the pane
         * into a wall of text. At three quarters a line fits one row, and the block reads as the four lines it is; the
         * block is the only thing on this screen drawn off 1.0, and {@link #pe$loreAt} wraps against the same number so
         * measurement and drawing can never disagree.
         */
        private static final float PE_LORE_SCALE = 0.75F;

        /** The role's own key suffix: {@code me_output_hatch} for {@code pe.gt.hatch.role.me_output_hatch}. */
        private static String pe$roleSuffix(HatchRole role) {
            if (role == null) return "";
            final String key = role.langKey();
            final String prefix = "pe.gt.hatch.role.";
            return key.startsWith(prefix) ? key.substring(prefix.length()) : "";
        }

        /**
         * <b>The lore of one role, folded to the pane.</b> {@code pe.gt.hatch.lore.<block>.<role>.<n>} wins when this
         * block carries its own entry - the two roles that read differently per tier are the parallel amplifier (dark and
         * red) and the pure daisy field (all three) - and {@code pe.gt.hatch.lore.<role>.<n>} answers everything else.
         * Numbers run from 1 and stop at the first one without text, the rule the block tooltip's desc lines follow; the
         * lines are then flowed into one paragraph, because four short lines wrap badly in a 228px pane.
         */
        private List<String> pe$loreLines(HatchRole role) {
            final String suffix = pe$roleSuffix(role);
            if (suffix.isEmpty()) return Collections.emptyList();
            final MTEHatchProjectEBase block = pe$block();
            final String token = block == null ? "" : block.pe$loreBlock();
            if (!token.isEmpty()) {
                final List<String> tiered = pe$loreAt("pe.gt.hatch.lore." + token + "." + suffix + ".");
                if (!tiered.isEmpty()) return tiered;
            }
            return pe$loreAt("pe.gt.hatch.lore." + suffix + ".");
        }

        /**
         * The numbered lines under {@code prefix}, each folded on its own; empty when number 1 is not translated.
         *
         * <p><b>One number, one paragraph.</b> The lines of a role's lore are separate sentences, not one run of prose -
         * joining them and folding the result was what turned four lines into a solid block of characters with the
         * sentence breaks gone. Each is wrapped on its own here, so a line always starts on a line of its own and only
         * a line too long for the pane is folded, which is what the reader expects of a list.</p>
         */
        private List<String> pe$loreAt(String prefix) {
            final List<String> lines = new ArrayList<String>();
            // The room the lore is measured against is the pane's width divided by the scale it is drawn at: a line that
            // fits here occupies one row there.
            final int room = (int) (pe$noteWidth() / PE_LORE_SCALE);
            for (int i = 1; i <= PE_LORE_ROLE_LINES; i++) {
                final String key = prefix + i;
                final String line = StatCollector.translateToLocal(key);
                if (line == null || line.isEmpty() || key.equals(line)) break;
                lines.addAll(PeTextWrap.wrap(line, room, pe$noteMeasure()));
            }
            return lines;
        }

        /**
         * The role's lore, <b>bottom-aligned</b> in whatever the pane has left under {@code firstFreeRow} plus the
         * {@code blockRows} the pane prints there.
         *
         * <p><b>Why the bottom and not under the note text.</b> Every pane's block of controls starts at
         * {@code pe$noteRow} and is as tall as {@link #pe$noteBlockHeight} says, so the space it leaves is at the foot of
         * the panel - and the foot is exactly where nobody else draws. A pane with no room gets no lore instead of a line
         * drawn across its buttons.</p>
         */
        private void pe$drawRoleLore(int firstFreeRow, int blockRows) {
            final List<String> lore = pe$loreLines(pe$selectedRole());
            if (lore.isEmpty()) return;
            final int pane = pe$pane();
            final int bottom = pane == PE_PANE_MANUAL || pane == PE_PANE_STOCKING ? pe$poolRoom()
                : pane == PE_PANE_NYAR && nyarActive ? pe$noteBottom() - 24 : pe$noteBottom();
            final int total = Math.max(0, (bottom - pe$bodyTop()) / PE_BODY_LINE_HEIGHT);
            final int lowest = firstFreeRow + blockRows;
            if (total <= lowest) return;
            final List<String> shown = PeTextWrap.cap(lore, total - lowest, (int) (pe$noteWidth() / PE_LORE_SCALE),
                pe$noteMeasure());
            final int start = Math.max(lowest, total - shown.size());
            // Drawn at PE_LORE_SCALE, so every coordinate is divided by it before the transform - including the 4px
            // margin and the 2px that keep the smaller glyphs off the baseline of the row above.
            GL11.glPushMatrix();
            GL11.glScalef(PE_LORE_SCALE, PE_LORE_SCALE, 1.0F);
            for (int i = 0; i < shown.size(); i++) {
                fontRendererObj.drawString(
                    shown.get(i),
                    (int) ((pe$panelLeft() + 4) / PE_LORE_SCALE),
                    (int) ((pe$bodyLineTop(start + i) + 2) / PE_LORE_SCALE),
                    PE_COLOR_DIM);
            }
            GL11.glPopMatrix();
        }

        /**
         * The measuring half of the folding: the same call {@code pe$drawBodyLine} ends up in, one pixel width per line.
         * An object per pane draw rather than a field, because this screen's renderer is only there once the screen has a
         * world (the same reason {@code pe$moduleLabel} names it explicitly).
         */
        private PeTextWrap.Measure pe$noteMeasure() {
            return new PeTextWrap.Measure() {

                @Override
                public int widthOf(String text) {
                    // 取客户端的那一份而不是继承的字段：pe$noteRows 也从 initGui 调用，那时 fontRendererObj 还没填
                    // （同一个理由让 pe$moduleLabel 显式点名它）。两者在绘制期是同一个对象，所以量与画永远一致。
                    return Minecraft.getMinecraft().fontRenderer.getStringWidth(text);
                }
            };
        }

        /** The content width of the note text: the panel less the two 4px margins {@code pe$drawBodyLine} keeps. */
        private int pe$noteWidth() {
            return pe$panelWidth() - 8;
        }

        /** The role's note body, folded to the pane; never empty, since a key this build lacks falls back to its own name. */
        private List<String> pe$noteBodyLines(HatchRole role) {
            return PeTextWrap
                .wrap(StatCollector.translateToLocal(pe$noteKey(role, "body")), pe$noteWidth(), pe$noteMeasure());
        }

        /** The role's note hint, folded to the pane; empty for the roles whose pane has no such key. */
        private List<String> pe$noteHintLines(HatchRole role) {
            final String hint = lang(pe$noteKey(role, "hint"), "");
            return hint.isEmpty() ? Collections.<String>emptyList()
                : PeTextWrap.wrap(hint, pe$noteWidth(), pe$noteMeasure());
        }

        /**
         * <b>How many body rows the note text of {@code role} takes up: its own wrapped line count.</b> Body then hint,
         * folded to the pane's content width - two lines for a short note, eleven for the phonon circulation's - and cut
         * only when the pane cannot spare even that ({@link #pe$noteMaxRows}).
         *
         * <p>Everything printed under the text counts from {@link #pe$noteRow}: the IC2 trio's status rows
         * ({@code pe$drawDetachedStatus}), the harmony, spectral and astral rows, and the buttons {@code initGui} places.
         * A longer note therefore pushes that block down instead of running into it.</p>
         */
        private int pe$noteRows(HatchRole role) {
            return Math.min(pe$noteBodyLines(role).size() + pe$noteHintLines(role).size(), pe$noteMaxRows(role));
        }

        /**
         * The first body row under the note text - the row the pane's own block starts on. {@code 0} for a pane that
         * prints no note text at all, which is role 24's locked row: its astral slot is drawn before the "not registered"
         * return of {@link #pe$drawNotesPane}, and it must not be pushed down by text that pane never draws.
         */
        private int pe$noteRow(HatchRole role) {
            if (pe$pane() != PE_PANE_NOTES || !pe$reachable(role)) return 0;
            return pe$noteRows(role);
        }

        /**
         * The lowest pixel a role pane's content may reach: the top edge of the role switch, which {@code initGui} puts at
         * {@code backY - 24} - one 20px button above the back button at {@code pe$panelBottom() - 28}.
         */
        private int pe$noteBottom() {
            return pe$panelBottom() - 52;
        }

        /**
         * How many body rows the note text may use: the room between {@link #pe$bodyTop()} and {@link #pe$noteBottom()},
         * less the block this role prints under the text ({@link #pe$noteBlockHeight}), one body line apiece. Two rows are
         * the floor, so a pane always has a body and a hint whatever the window - below that size the block under the text
         * is what overflows the switch, not the text.
         *
         * <p>On the shortest window this panel is built for (240 tall) the room is 112px for a pane without a flavour row
         * and 100 for one with it, so the IC2 trio lands on 2 free rows (all three status rows are role 36's) and the
         * celestial divergence on 5. A taller window is what the long notes need: at 640x360 the same panes get 17, 12
         * and 15.</p>
         */
        private int pe$noteMaxRows(HatchRole role) {
            return Math.max(2, (pe$noteBottom() - pe$bodyTop() - pe$noteBlockHeight(role)) / PE_BODY_LINE_HEIGHT);
        }

        /**
         * The height in pixels of what {@code role} prints under its note text, counted from the first row the text leaves
         * free: the status rows and the controls that used to be nailed to body lines 2, 3, 4, 5 and 7. Every one of those
         * is now {@code pe$noteRow(role) + offset}, so this number is the whole of the pane's fixed part and the only thing
         * {@link #pe$noteMaxRows} has to keep room for.
         */
        private int pe$noteBlockHeight(HatchRole role) {
            // 波次 25 的三行：备注页上还要挂一颗「打开页面」按钮（{@code backY - 48}），而备注页的正文预算原本只算到
            // 开关那一行（{@code backY - 24}）。不在这里留出那 24px，长 body 就会落到按钮上。这两行 12px 就是按钮
            // 20px 加它与正文之间的 4px。
            if (role == HatchRole.WIRELESS_SEND_BUS || role == HatchRole.MANUAL_FLUID_INPUT
                || role == HatchRole.WIRELESS_SEND_HATCH) {
                return 2 * PE_BODY_LINE_HEIGHT;
            }
            if (role == HatchRole.CELESTIAL_DIVERGENCE) {
                // The slot's three rows: the icon and its count, the thread count, the click rule.
                return 3 * PE_BODY_LINE_HEIGHT;
            }
            if (role == HatchRole.BOUNDLESS_HARMONY) {
                // Values, ceiling field, the four step buttons (20 high), the two number lines under those buttons, and
                // the hint - folded, since it is the one sentence of this pane that does not fit one line in Chinese.
                return 7 * PE_BODY_LINE_HEIGHT;
            }
            if (role == HatchRole.SPECTRAL_DECOMPOSITION) {
                // Value, exponent field, range, then the order button (20 high) under them.
                return 3 * PE_BODY_LINE_HEIGHT + 20;
            }
            if (role == HatchRole.ATOM_SPECTRAL) {
                final int hintRows = PeTextWrap.wrap(pe$atomHint(), pe$noteWidth(), pe$noteMeasure()).size();
                return (2 + hintRows) * PE_BODY_LINE_HEIGHT;
            }
            if (role == HatchRole.SELF_CONTROL_REACTOR) {
                // Link/shutdown, heat, the threshold line, its two step buttons (20 high), the overclock switch (20 high).
                return 5 * PE_BODY_LINE_HEIGHT + 20;
            }
            if (role == HatchRole.MOX_REACTOR_DREAM || role == HatchRole.PHONON_CIRCULATION) {
                // The two status rows alone: neither of them owns a parameter.
                return 2 * PE_BODY_LINE_HEIGHT;
            }
            if (role == HatchRole.MUFFLER) {
                // 角色 7：减污、概率、返还率三行数字，加那一句规矩（逐类型取整/角色关掉），后者按面板宽度折行——所以预
                // 留五行。240 高的最短窗口下 noteMaxRows = (112 - 60) / 12 = 4，而这一行的笔记正好 4 行，仍不越过
                // pe$noteBottom()（R10）。
                return 5 * PE_BODY_LINE_HEIGHT;
            }
            return 0;
        }

        /**
         * <b>Role 24's slot: the astral arrays this block turns into threads.</b> Drawn on the three rows the note text
         * leaves free ({@link #pe$noteRow}) - the frame and the item icon on the first, the count beside it, the thread
         * count on the second and the click rule on the third, all counted from that row - and drawn <b>before</b> the
         * "not registered" return of {@link #pe$drawNotesPane}, because a slot that a switched off row still holds arrays
         * in must stay visible: that is the only way to take them back out.
         *
         * <p>Every number printed here comes off the tile, never off the open packet: the count is role 24's own
         * ({@code MTEHatchProjectEBase#NBT_ASTRAL_ARRAYS}) and the description packet is what puts it on this copy of
         * the block, exactly like role 27's exponent two panes below.</p>
         */
        private void pe$drawAstralSlot() {
            final int arrays = pe$astralArrays();
            final int threads = pe$threads();
            final int row = pe$noteRow(HatchRole.CELESTIAL_DIVERGENCE) + PE_ASTRAL_SLOT_ROW;
            final int x = pe$panelLeft() + 4;
            final int y = pe$bodyLineTop(row);
            Gui.drawRect(x - 1, y - 1, x + 17, y + 17, PE_COLOR_SLOT);
            pe$drawItem(pe$astralIcon(arrays), x, y);
            pe$drawSlotLine(
                row,
                lang("pe.gt.hatch.gui.celestial_divergence_slot", "Astral arrays") + " "
                    + arrays
                    + " / "
                    + MTEHatchProjectEBase.PE_ASTRAL_SLOT_CAP,
                PE_COLOR_TEXT);
            // A full slot is not a number of threads but the absence of a bound, so it is named instead of printed.
            final String label = lang("pe.gt.hatch.gui.celestial_divergence_threads", "Threads");
            if (threads <= 0) {
                // Not a state the block has: this side simply cannot see the tile (its chunk is not loaded here).
                pe$drawSlotLine(row + 1, label + " ?", PE_COLOR_DIM);
            } else if (threads == Integer.MAX_VALUE) {
                // A full array set is the absence of a bound, so the line stops naming a number and names the paradox -
                // and that word is drawn in the flavour row's rainbow, the one signal on this panel that means "end of
                // the line". The label keeps the plain colour: only the state is special.
                final String prefix = label + " ";
                pe$drawSlotLine(row + 1, prefix, PE_COLOR_TEXT);
                pe$drawFlavorRun(
                    StatCollector.translateToLocal("pe.gt.hatch.gui.celestial_divergence_paradox"),
                    pe$panelLeft() + PE_ASTRAL_TEXT_INSET + fontRendererObj.getStringWidth(prefix),
                    pe$bodyLineTop(row + 1),
                    (System.currentTimeMillis() / PE_FLAVOR_PHASE_MS) % PE_FLAVOR_RAINBOW.length,
                    255);
            } else {
                pe$drawSlotLine(row + 1, label + " " + threads, PE_COLOR_TEXT);
            }
            pe$drawSlotLine(
                row + 2,
                lang(
                    "pe.gt.hatch.gui.celestial_divergence_slot_hint",
                    "Left click: put the held stack in, right click: take the slot back"),
                PE_COLOR_DIM);
        }

        /** One line of the slot block: the rows of every body line, moved right so the icon never sits under the text. */
        private void pe$drawSlotLine(int index, String text, int color) {
            fontRendererObj.drawString(text, pe$panelLeft() + PE_ASTRAL_TEXT_INSET, pe$bodyLineTop(index), color);
        }

        /** Draws one stack at a pixel position, with the one renderer this screen keeps (see {@link #pe$itemRender}). */
        private void pe$drawItem(ItemStack stack, int x, int y) {
            if (stack == null) return;
            if (pe$itemRender == null) pe$itemRender = new RenderItem();
            // <b>The item renderer is not GUI-neutral.</b> It enables the standard item lighting, tints with the stack's
            // own colour and may leave blending on, and every widget this screen draws afterwards inherits that state -
            // the role switch and the back button came out grey on the one pane that renders an icon (the astral slot),
            // because {@code super.drawScreen} runs after the pane. The state is therefore put back here, at the one call
            // that changes it, instead of at each of its callers.
            RenderHelper.enableGUIStandardItemLighting();
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            pe$itemRender.renderItemAndEffectIntoGUI(fontRendererObj, mc.getTextureManager(), stack, x, y);
            RenderHelper.disableStandardItemLighting();
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        }

        /**
         * The icon the slot shows: the fabricator itself, out of the same TecTech table {@link PEGTHatchIcons} reads, and
         * a stack of {@code arrays} so the renderer prints the count - one item on an empty slot, so the frame always
         * says what belongs in it. {@code null} where this pack has no such row: the frame and the count are then all the
         * pane can show, which is still the whole state of the slot.
         */
        private static ItemStack pe$astralIcon(int arrays) {
            final IItemContainer row = CustomItemList.astralArrayFabricator;
            final ItemStack one = row == null ? null : row.get(1);
            if (one == null) return null;
            one.stackSize = Math.max(1, Math.min(MTEHatchProjectEBase.PE_ASTRAL_SLOT_CAP, arrays));
            return one;
        }

        /** Role 24's slot as the block holds it; {@code 0} while this side cannot see the tile. */
        private int pe$astralArrays() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? 0 : block.pe$astralArrays();
        }

        /** The threads that slot buys; {@code 0} while this side cannot see the tile, which the pane prints as "?". */
        private int pe$threads() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? 0 : block.pe$threads();
        }

        /**
         * Whether the cursor is on the slot's icon box, on the pane that owns one: role 24's, and only there. Answered
         * from the same numbers {@link #pe$drawAstralSlot} draws with, so the box the player sees is the box that answers.
         */
        private boolean pe$insideAstralSlot(int mouseX, int mouseY) {
            if (pe$pane() != PE_PANE_NOTES || pe$selectedRole() != HatchRole.CELESTIAL_DIVERGENCE) return false;
            final int x = pe$panelLeft() + 4;
            final int y = pe$bodyLineTop(pe$noteRow(HatchRole.CELESTIAL_DIVERGENCE) + PE_ASTRAL_SLOT_ROW);
            return mouseX >= x - 1 && mouseX < x + 17 && mouseY >= y - 1 && mouseY < y + 17;
        }

        /**
         * One click on the slot: left puts the held stack in, right takes the slot back. The direction is all this side
         * decides - how much fits, and whether anything moved at all, is the block's answer
         * ({@code MTEHatchProjectEBase#pe$moveAstral}), and the panel prints its copy one description packet later.
         */
        private void pe$clickAstral(int direction) {
            PEGTHatchNetwork.sendOp(
                tileX,
                tileY,
                tileZ,
                HatchRole.CELESTIAL_DIVERGENCE.ordinal(),
                MTEHatchProjectEBase.PE_OP_ASTRAL_ARRAYS,
                direction);
        }

        // ---------------------------------------------------------------- roles 61/62: the bacterial vat slots

        /**
         * <b>Role 61's pane, two lines: what the slot holds and where the slot is.</b> This panel has no player inventory
         * and NEI does not draw over it, so an item can neither be put in nor dragged in here - the clickable frame this
         * pane used to draw could never be used, which is why the slot itself lives on the page
         * ({@code PEGTHatchPatternGui}, {@code Constants#PEGT_BIOVAT_GUI}). What stays is the readout: the specimen's name
         * and the sievert it stands for, or the reason it stands for none.
         *
         * <p>Every number comes off the tile ({@code MTEHatchProjectEBase#pe$biosphereItem}), never off the open packet, and
         * the sievert is computed from the specimen itself ({@link PeBioVatSievert}) rather than through
         * {@link PeBioVatModule#pe$bioVatSievert()}: the pane must show what the material is worth even while the row is
         * switched off.</p>
         */
        private void pe$drawBiospherePane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            final ItemStack specimen = pe$biosphereItem();
            final int sievert = PeBioVatSievert.pe$sievertOf(specimen);
            if (specimen == null) {
                pe$drawBodyLine(0, lang("pe.gt.hatch.gui.biosphere_red_slot_empty", "Empty"), PE_COLOR_DIM);
            } else if (sievert > 0) {
                pe$drawBodyLine(
                    0,
                    specimen.getDisplayName() + "  " + sievert + " Sv",
                    PE_COLOR_TEXT);
            } else {
                pe$drawBodyLine(0, lang("pe.gt.hatch.gui.biosphere_red_not_radioactive", "Not radioactive"), PE_COLOR_WARN);
            }
            pe$drawBodyLine(1, lang("pe.gt.hatch.gui.biovat_open_page", "Open the page to set it up"), PE_COLOR_DIM);
        }

        /** Role 61's slot as the block holds it; {@code null} while this side cannot see the tile or the slot is empty. */
        private ItemStack pe$biosphereItem() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? null : block.pe$biosphereItem();
        }

        /**
         * <b>Role 62's pane, two lines: how many dishes are recorded and where the slots are.</b> Same reason as role 61's
         * pane above - no inventory, no NEI, so no frame and no click here; the four ghost slots are on the page
         * ({@code Constants#PEGT_BIOVAT_GUI}), where a dish can be recorded with a click and dragged in from NEI.
         *
         * <p>Only dishes count, and a record the gate would refuse is named rather than shown as a red frame: such a record
         * cannot come from this build, and the row stays off while one is there (it is not counted), so the sentence is the
         * only way the player learns why.</p>
         */
        private void pe$drawHeavenPane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            final ItemStack[] dishes = pe$heavenCultures();
            int filled = 0;
            boolean invalid = false;
            for (ItemStack dish : dishes) {
                if (dish == null) continue;
                if (PeBioVatDish.pe$isPetriDish(dish)) filled++;
                else invalid = true;
            }
            String count = lang("pe.gt.hatch.gui.heaven_plan_pan_count", "Dishes") + " " + filled + " / " + dishes.length;
            if (invalid) count = count + "  " + lang("pe.gt.hatch.gui.heaven_plan_pan_needs_dish", "Needs a Petri dish");
            else if (filled <= 0) {
                count = count + "  " + lang("pe.gt.hatch.gui.heaven_plan_pan_missing", "Needs at least one dish");
            }
            pe$drawBodyLine(0, count, filled > 0 ? PE_COLOR_GOOD : PE_COLOR_WARN);
            pe$drawBodyLine(1, lang("pe.gt.hatch.gui.biovat_open_page", "Open the page to set it up"), PE_COLOR_DIM);
        }

        /**
         * 角色 15 的窗格（{@link #PE_PANE_AIR_INTAKE}）：三档数字、免堵口径、气路状态与（只有泛银河才有的）维度标记名，
         * 外加一颗「打开页面」按钮（{@link #PE_BUTTON_OPEN_GAS_CHAMBER}）。
         *
         * <p><b>数字一律取方块自己的答案</b>（{@link MTEHatchProjectEBase#pe$airIntakeCapacity()} /
         * {@link MTEHatchProjectEBase#pe$airIntakePerSecond()} / {@link MTEHatchProjectEBase#pe$airClearanceRadius()}），
         * 不取打开包里的字段：打开包没有这三个字段，而方块那一份是描述包同步过来的同一个数（{@code getDescriptionData}）。
         * 端口那三个覆写读的就是这几个钩子，所以面板与 info 行印的是同一对数。</p>
         *
         * <p><b>五行，一行不多（PLAN R10）。</b>行 0 容量、行 1 免堵、行 2 气路（<b>只读</b>）、行 3 标记格、行 4 当前
         * 产出。行 0..2 是单行文本（超过面板宽度的部分由 {@code trimStringToWidth} 切掉）；行 3/4 用
         * {@link #pe$drawWrappedRow}，它自己在 {@link #pe$noteBottom()} 之前收手，所以 240px 的最短窗口下也不会压到
         * 底部开关行。那颗「打开页面」按钮在按钮栏上（{@code backY - 48}），不占这五行。多气直排的橙/蓝提示行画在
         * 行 4 之后，与行 4 共用同一套折行与收手规矩（{@link PeAirIntakeRules#pe$rareNotes}）。</p>
         *
         * <p><b>气路三态的操作按钮搬进了集气仓页面，这里只显示状态。</b>同一个状态在两处都能改会漂（一边切完另一边
         * 还印着旧值），所以面板这一行是纯文本；要切档就点「打开页面」，页面里那一颗发的仍是同一条 op 30。</p>
         *
         * <p><b>标记那一行显示的是"方块现在拿着什么"，不是"这一页能放什么"。</b>标记是方块自己的真格
         * （{@code PeDimensionMarkerSlot}），玩家在<b>集气仓页面</b>里直接放/取（那一页有容器与背包，也铺 NEI）；
         * 这一页只把名字印出来——面板没有 {@code Slot}，点击不经过它。真格的放取是原版 {@code Container} 的事
         * （含 Shift+左键与右键半组），再发一遍 op 就是两套所有权。</p>
         */
        /**
         * 角色 63 的窗格（{@link #PE_PANE_OIL_FIELD}）：档位、作用范围、耗材与上限倍数，外加开关状态。数字全部问方块
         * （{@code pe$oilFieldTier()} 与 {@link PeOilFieldGuard} 的常量），不取打开包里的字段——三档的差别只在方块类上，
         * 包里没有第二个答案。
         *
         * <p>四行：行 0 这一档的名字（与角色栏那一行同一个字符串）、行 1 作用范围、行 2 耗材与上限倍数、行 3 开关状态。
         * 那一格耗材是方块自己的（{@code PeOilFieldFuelSlot}），面板上放不了东西，所以这一页只印"该放什么"，放取在
         * 「打开页面」那一页里——与集气仓页面把标记格搬出面板是同一条规矩。</p>
         */
        private void pe$drawOilFieldPane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            final MTEHatchProjectEBase block = pe$block();
            if (block == null) return;
            final int tier = block.pe$oilFieldTier();
            if (tier < 0) {
                pe$drawBodyLine(
                    0,
                    lang("pe.gt.hatch.gui.oil_field_unsupported", "This block does not carry the underground-oil guard"),
                    PE_COLOR_WARN);
                return;
            }
            // 行 0：作用范围。行 1：耗材与上限倍数。行 2：提示。**这三行之外不再重复印角色名**——标题那一行
            // （pe$drawRoleHeader）已经是同一个字符串，正文再印一次就是第一次实机里那两行连着的"龙脉分析仪"。
            pe$drawBodyLine(
                0,
                lang("pe.gt.hatch.gui.oil_field_pane_area", "Area: %s chunks")
                    .replace("%s", Integer.toString(PeOilFieldGuard.pe$areaChunkCount(tier))),
                PE_COLOR_BODY);
            // 两个占位符必须走 String.format：String.replace("%s", x) 会把**所有** %s 一起换掉，第二次替换就无事可做——
            // 第一次实机里"上限 10 倍"印成耗材名就是这个原因。
            pe$drawBodyLine(
                1,
                fontRendererObj.trimStringToWidth(
                    String.format(
                        lang("pe.gt.hatch.gui.oil_field_pane_fuel", "Fuel: %s, cap %sx"),
                        StatCollector.translateToLocal(PeOilFieldGuard.pe$fuelKey(tier)),
                        Integer.toString(PeOilFieldGuard.PE_CAP_MULTIPLIER[tier])),
                    pe$noteWidth()),
                PE_COLOR_BODY);
            pe$drawBodyLine(
                2,
                lang("pe.gt.hatch.gui.oil_field_pane_state", "Open the page to load the fuel and read the field"),
                PE_COLOR_DIM);
        }

        private void pe$drawAirIntakePane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            final MTEHatchProjectEBase block = pe$block();
            if (block == null) return;
            // 方块的钩子答 -1 时印的是 GT++ 父类的原值（128,000 L / 5,000 L 每 20 tick），端口也正是这么回落的。
            final int capacity = block.pe$airIntakeCapacity() > 0 ? block.pe$airIntakeCapacity() : 128_000;
            final int perSecond = block.pe$airIntakePerSecond() > 0 ? block.pe$airIntakePerSecond() : 5_000;
            pe$drawBodyLine(
                0,
                lang("pe.gt.hatch.gui.air_intake_capacity", "Capacity") + ": " + capacity + " L, " + perSecond + " L/s",
                PE_COLOR_BODY);
            // 行 1：免堵口径。-1 = 父类正面判据、MAX = 无条件，其余是三边相等的立方体（与 MTEHatchAirIntakePort 的 info 行
            // 同一个读法，只是这里会说人话）。
            final int radius = block.pe$airClearanceRadius();
            final String clearance;
            if (radius < 0) {
                clearance = lang(
                    "pe.gt.hatch.gui.air_intake_clearance_parent",
                    "Clearance: the host's front face rule");
            } else if (radius == PeAirIntakeRules.PE_RADIUS_UNLIMITED) {
                clearance = lang("pe.gt.hatch.gui.air_intake_clearance_always", "Clearance: none needed");
            } else {
                final int side = 2 * radius + 1;
                clearance = String.format(
                    lang("pe.gt.hatch.gui.air_intake_clearance_cube", "Clearance %s"),
                    side + "x" + side + "x" + side);
            }
            pe$drawBodyLine(1, fontRendererObj.trimStringToWidth(clearance, pe$noteWidth()), PE_COLOR_BODY);
            // 行 2：生效模式（只读；操作按钮在集气仓页面里，见 PE_BUTTON_OPEN_GAS_CHAMBER 与 PE_OP_AIR_MODE）。
            final boolean forced = pe$airModeForced();
            final String modeText = forced ? lang("pe.gt.hatch.gui.air_intake_liquid_forced", "Liquid (forced)")
                : pe$airModeOn() == PeAirIntakeRules.PE_AIR_MODE_RARE
                    ? lang("pe.gt.hatch.gui.air_intake_rare_on", "Rare")
                    : pe$airModeOn() == PeAirIntakeRules.PE_AIR_MODE_LIQUID
                        ? lang("pe.gt.hatch.gui.air_intake_liquid_on", "Liquid")
                        : lang("pe.gt.hatch.gui.air_intake_gas_on", "Gas");
            pe$drawBodyLine(
                2,
                fontRendererObj.trimStringToWidth(modeText, pe$noteWidth()),
                forced ? PE_COLOR_NOTICE : PE_COLOR_BODY);
            // 行 3：标记格。没有这一格的方块（暗/红物质）印一句"只有泛银河带"，空槽与有标记各一句。
            final ItemStack marker = block.pe$dimensionMarker();
            final String markerLine;
            if (!block.pe$dimensionMarkerSupported()) {
                markerLine = lang(
                    "pe.gt.hatch.gui.air_intake_marker_only_pan",
                    "Only the pan-galactic tier has this slot");
            } else if (marker == null) {
                markerLine = lang(
                    "pe.gt.hatch.gui.air_intake_marker_empty",
                    "Marker: empty (gas of the current dimension)");
            } else {
                final String name = PeDimensionMarker.pe$name(marker);
                markerLine = lang("pe.gt.hatch.gui.air_intake_marker", "Marker") + ": " + name;
            }
            int row = pe$drawWrappedRow(3, markerLine, marker == null ? PE_COLOR_DIM : PE_COLOR_BODY);
            // 行 4：当前产出。解析链与端口里那条完全相同（维度/标记 → applyMode → PeAirIntakeFluids），所以印出来的
            // 名字就是端口会灌进去的那一条流体；SNL 缺失且要的是末地空气时追加一句回落说明。
            row = pe$drawWrappedRow(
                row,
                lang("pe.gt.hatch.gui.air_intake_output", "Producing: %s").replace(
                    "%s",
                    pe$airOutputText(block)),
                PE_COLOR_BODY);
            if (pe$snlMissingForEnd()) {
                pe$drawWrappedRow(
                    row,
                    lang(
                        "pe.gt.hatch.gui.air_intake_snl_missing",
                        "ScienceNotLeisure is not installed, the End falls back to plain air"),
                    PE_COLOR_WARN);
            }
            // 多气直排的提示行（橙/蓝/灰）：表面溅射 / 异常物质 / 悖论 / 离子化大气。它们只是说明，
            // 不进产物表、也不影响产出口（PeAirIntakeRules#pe$rareNotes）；空输出维度（BF/VB）同样看得见。
            if (block.pe$airMultiRareTier()) {
                for (PeAirIntakeRules.Note note : PeAirIntakeRules.pe$rareNotes(pe$airDimensionKey(block))) {
                    row = pe$drawWrappedRow(row, pe$noteText(note), pe$noteColor(note.color));
                }
            }
        }

        /**
         * 角色 7（消声仓，{@link HatchRole#MUFFLER}，ordinal 6）的四行：固定减污、触发概率、返还率，以及那一步的规矩。
         *
         * <p><b>数字一律取方块自己的答案</b>（{@link MTEHatchProjectEBase#pe$mufflerReductionPermille()} /
         * {@link MTEHatchProjectEBase#pe$mufflerChancePermyriad()} /
         * {@link MTEHatchProjectEBase#pe$mufflerRefundPermille()}），不在这里抄一份三档常量表：这三个钩子就是端口
         * （{@code MTEHatchMufflerPort#calculatePollutionReduction}）与注入点（{@code pe$onInputsConsumed}）读的那三个数，
         * 换档只换方块，面板跟着走。看不到方块时（描述包还没到）一行都不画，绝不猜一个数。</p>
         *
         * <p><b>三套单位，别互相代入。</b>减污与返还是千分比（1000 = 100%），触发概率是万分比（10000 = 100%），
         * 分母常量在 {@link PeMufflerRefund} 里。本方法只负责把 750 印成 "75%"、把 100/10000 印成 "1%"。</p>
         *
         * <p><b>第四行是状态，不是数字。</b>角色关掉时印"不减排也不回收"（{@code pe.gt.hatch.gui.muffler_off}），
         * 开着时印那条规矩（{@code pe.gt.hatch.gui.muffler_refund_note}：逐类型向下取整、余数丢弃、收不下就不发）。
         * 那句话按面板宽度折行，所以 {@link #pe$noteBlockHeight} 为这一臂留了五行（三行数字 + 两行说明，240 高的
         * 最短窗口下仍不越过 {@link #pe$noteBottom()}，R10）。</p>
         */
        private void pe$drawMufflerValues(int row) {
            final MTEHatchProjectEBase block = pe$block();
            if (block == null) return;
            final boolean on = pe$isOn(HatchRole.MUFFLER);
            pe$drawBodyLine(
                row,
                lang("pe.gt.hatch.gui.muffler_reduction", "Reduction %s")
                    .replace("%s", pe$permilleText(block.pe$mufflerReductionPermille())),
                PE_COLOR_BODY);
            pe$drawBodyLine(
                row + 1,
                lang("pe.gt.hatch.gui.muffler_chance", "Trigger chance %s (once per batch)")
                    .replace("%s", pe$permyriadText(block.pe$mufflerChancePermyriad())),
                PE_COLOR_BODY);
            pe$drawBodyLine(
                row + 2,
                lang("pe.gt.hatch.gui.muffler_refund", "On a hit, refunds %s of what the batch actually consumed")
                    .replace("%s", pe$permilleText(block.pe$mufflerRefundPermille())),
                PE_COLOR_BODY);
            pe$drawWrappedRow(
                row + 3,
                on ? lang(
                    "pe.gt.hatch.gui.muffler_refund_note",
                    "Rounded down per item type, the remainder is dropped and never carried over; nothing is granted if it"
                        + " does not fit")
                    : lang(
                        "pe.gt.hatch.gui.muffler_off",
                        "Role switched off: nothing is reduced or recycled, the host pollutes as before"),
                on ? PE_COLOR_DIM : PE_COLOR_WARN);
        }

        /** 千分比 → 百分比文本：750 → "75%"，875 → "87.5%"，1 → "0.1%"，1000 → "100%"。 */
        private static String pe$permilleText(int permille) {
            return pe$ratioText(permille, PeMufflerRefund.PE_PERMILLE);
        }

        /** 万分比 → 百分比文本：100 → "1%"，250 → "2.5%"，500 → "5%"。 */
        private static String pe$permyriadText(int permyriad) {
            return pe$ratioText(permyriad, PeMufflerRefund.PE_PERMYRIAD);
        }

        /**
         * 比例 → 百分比文本，<b>整数算术</b>：先把分母缩到 100（千分比 1000 → 10、万分比 10000 → 100），于是
         * {@code numerator / 分母} 的整数商就是"百分之几"，余数再取一位小数。不经过 {@code double}，因为这一格是显示
         * 而不是计算，而"87.5%" 与 "87.499999" 的区别在这里就是全部。
         */
        private static String pe$ratioText(int numerator, int denominator) {
            if (numerator <= 0) return "0%";
            final int perPercent = denominator / 100;
            final int whole = numerator / perPercent;
            final int tenths = (int) Math.floorDiv((long) (numerator % perPercent) * 10L, (long) perPercent);
            return tenths == 0 ? whole + "%" : whole + "." + tenths + "%";
        }

        /**
         * 这一档气路<b>实际生效</b>的模式是否被角色 30（{@code HOT_INGOT_ZERO_COOLING}，ordinal 29）压成液态。
         *
         * <p>判据与 {@link MTEHatchProjectEBase#pe$airModeEffective()} 的第一行是同一个问题，所以这里问的是同一个
         * 方法：方块把"强制"合并进生效值，面板只要知道"是不是它干的"就能决定该印哪一句。看不到方块时答 {@code false}
         * （与 {@link #pe$airModeOn()} 的缺省一致）。</p>
         */
        private boolean pe$airModeForced() {
            final MTEHatchProjectEBase block = pe$block();
            return block != null && block.pe$roleEnabled(HatchRole.HOT_INGOT_ZERO_COOLING);
        }

        /**
         * 面板行 4 的那个名字：<b>与端口同一整条解析链</b>——维度/标记 → {@link PeAirIntakeRules#pe$applyMode} →
         * {@link PeAirIntakeFluids#pe$fluid}，取到的流体再走 {@code FluidStack#getLocalizedName()}（同一个写法见
         * {@code PEGTHatchPatternGui} 的流体那一行）。
         *
         * <p>世界或方块拿不到时答空串，调用方那一行就只剩 "Producing: "；这不是错误路径——面板可能在描述包到达
         * 之前被画出来一帧。</p>
         */
        private String pe$airOutputName(MTEHatchProjectEBase block) {
            try {
                final World world = Minecraft.getMinecraft().theWorld;
                if (world == null) return "";
                final int dimension = world.provider.dimensionId;
                final int mode = block.pe$airModeEffective();
                final PeAirIntakeRules.Kind kind = PeAirIntakeRules
                    .pe$kindFor(PeDimensionMarker.pe$token(block.pe$dimensionMarker()), dimension);
                final Fluid fluid = PeAirIntakeFluids.pe$fluidFor(kind, mode);
                return fluid == null ? "" : new FluidStack(fluid, 1).getLocalizedName();
            } catch (Throwable unresolved) {
                // 材质表被整合包改写、世界正在切换：面板不为了一个名字崩掉（这一行只是显示）。
                return "";
            }
        }

        /**
         * 行 4 的追加条件：<b>要的是末地空气，而 SNL 不在</b>。
         *
         * <p>判据只问"这一族是不是 ENDER_AIR"（维度或标记决定，与产物解析同一条纯函数），不问解析结果——SNL 装了但材质
         * 还没注册时 {@link PeAirIntakeFluids#pe$fluid} 也会回落普通空气，那种情况在客户端分辨不出来，而面板说"未装
         * SNL"会是假话。所以这里只说它真的知道的那一句。</p>
         */
        private boolean pe$snlMissingForEnd() {
            if (PeAirIntakeFluids.pe$snlPresent()) return false;
            final MTEHatchProjectEBase block = pe$block();
            final World world = Minecraft.getMinecraft().theWorld;
            if (block == null || world == null) return false;
            final PeAirIntakeRules.Kind kind = PeAirIntakeRules
                .pe$kindFor(PeDimensionMarker.pe$token(block.pe$dimensionMarker()), world.provider.dimensionId);
            return kind == PeAirIntakeRules.Kind.ENDER_AIR;
        }

        /**
         * 行 4 的完整内容：普通档是<b>一条</b>流体名（{@link #pe$airOutputName}），<b>泛银河 + 稀有档（多气直排）是这一
         * 维度的产物清单</b>，空输出维度是"无法捕集有效成分"。
         *
         * <p><b>为什么稀有档要换一句话。</b>多气直排的产物根本不进罐（PLAN §0.4 v5），再印"当前产出：邪恶气体"说的是
         * 旧口径——玩家会去罐里找一个永远不会满的罐。清单与产出口是<b>同一个表、同一条解析链</b>
         * （{@link PeAirIntakeRules#pe$rareProducts(String, boolean)} + {@link PeAirIntakeFluids#pe$stack}），所以面板
         * 印出来的名字就是推进角色 5 的那几条。条目之间用中点分隔，这一行由 {@link #pe$drawWrappedRow} 负责折行。</p>
         *
         * <p><b>空输出是一条正常答案。</b>20 个维度键里有 7 个（{@code EA}/{@code As}/{@code Ha}/{@code BE}/{@code BF}/
         * {@code VB}/{@code MB}）与所有表外的键一张产物表都没有，面板印 {@code gas_chamber_rare_none}
         * （"无法捕集有效成分"）而不是一个空的"当前产出："；{@code BF}/{@code VB} 的说明行由
         * {@link #pe$drawAirIntakePane()} 在下一段画，<b>不是产物</b>。</p>
         *
         * <p>解析不出名字的条目直接略过（{@link PeAirIntakeFluids#pe$stack} 答 {@code null} 的那种），与产出口"跳过
         * 这一条、其余照常"同一个行为；一条都没解析出来时同样印"没有可解析的产物"那一句。</p>
         */
        private String pe$airOutputText(MTEHatchProjectEBase block) {
            if (!block.pe$airMultiRareTier()) return pe$airOutputName(block);
            try {
                final World world = Minecraft.getMinecraft().theWorld;
                if (world == null) return "";
                final PeAirIntakeRules.Product[] products = PeAirIntakeRules
                    .pe$rareProducts(pe$airDimensionKey(block), PeAirIntakeFluids.pe$snlPresent(), PeAirIntakeFluids.pe$tstPresent());
                if (products.length == 0) return lang(
                    "pe.gt.hatch.gui.gas_chamber_rare_none",
                    "No usable component can be captured on this dimension");
                final StringBuilder out = new StringBuilder();
                for (PeAirIntakeRules.Product product : products) {
                    final FluidStack stack = PeAirIntakeFluids.pe$stack(product.token, 1);
                    if (stack == null) continue;
                    if (out.length() > 0) out.append(" \u00b7 ");
                    out.append(stack.getLocalizedName())
                        .append(' ')
                        // 千分位固定 Locale.ROOT：同一台服上不同语言的客户端印出来的数字必须一样（同集气仓页面）。
                        .append(String.format(java.util.Locale.ROOT, "%,d", product.perSecond))
                        .append(" L/s");
                }
                // 表里有产物、但这一帧一条都解析不出名字（整合包删了全部材质）：印"没有可解析的产物"，不留一个空行。
                return out.length() > 0 ? out.toString()
                    : lang("pe.gt.hatch.gui.gas_chamber_rare_empty", "No product resolves on this dimension");
            } catch (Throwable unresolved) {
                // 与 pe$airOutputName 同一条兜底：这一行只是显示，不为一个名字崩掉。
                return "";
            }
        }

        /**
         * 本档的维度键（{@code Ow}/…/{@code DD}）：标记优先、空槽按客户端世界维度。
         *
         * <p>与产出口 {@code MTEHatchProjectEBase#pe$multiRareOutlet} 和集气仓页面共用
         * {@link PeAirIntakeRules#pe$dimensionKeyFor}——三处查的必须是同一张表行，否则面板会印一个机器不产的清单。
         * 世界拿不到的某一帧按主世界键答（同 {@code pe$dimensionKeyFor(null, 0)}）。</p>
         */
        private String pe$airDimensionKey(MTEHatchProjectEBase block) {
            final World world = Minecraft.getMinecraft().theWorld;
            return PeAirIntakeRules.pe$dimensionKeyFor(
                PeDimensionMarker.pe$token(block.pe$dimensionMarker()),
                world == null ? 0 : world.provider.dimensionId);
        }

        /** 一条提示行的文字：键是 {@code pe.gt.hatch.gui.gas_chamber_note_<token>}，缺翻译时退回 token 本身。 */
        private static String pe$noteText(PeAirIntakeRules.Note note) {
            return lang("pe.gt.hatch.gui.gas_chamber_note_" + note.token, note.token);
        }

        /** {@link PeAirIntakeRules#NOTE_COLOR_ORANGE}/{@code blue}/其余 → 面板的三个颜色常量（提示不影响产出）。 */
        private static int pe$noteColor(String color) {
            if (PeAirIntakeRules.NOTE_COLOR_BLUE.equals(color)) return PE_COLOR_INFO;
            if (PeAirIntakeRules.NOTE_COLOR_ORANGE.equals(color)) return PE_COLOR_NOTICE;
            return PE_COLOR_DIM;
        }

        /**
         * 方块当前<b>生效</b>的气路模式（含角色 30 的强制液态）；这一侧看不到方块时答缺省气态。
         *
         * <p>读的是方块的 {@link MTEHatchProjectEBase#pe$airModeEffective()}，不是缓存：描述包每帧都可能把它换掉，
         * 而面板与按钮标签必须印服务端真正在用的那一档。看不到方块时答缺省，同 {@code pe$heavenCultures} 的规矩。</p>
         */
        private int pe$airModeOn() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? PeAirIntakeRules.PE_AIR_MODE_DEFAULT : block.pe$airModeEffective();
        }

        /** Role 62's four slots as this block holds them, as copies; four empty entries while this side cannot see the tile. */
        private ItemStack[] pe$heavenCultures() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? new ItemStack[MTEHatchProjectEBase.PE_HEAVEN_CULTURE_SLOTS]
                : block.pe$heavenCulturesCopy();
        }

        /**
         * The page's own drop entry point has moved with the slots: {@code PEGTHatchPatternGui#pe$handleNeiDrop}. Nothing
         * of this screen accepts an item any more, because this screen has no inventory and NEI does not draw over it.
         */

        /**
         * <b>Role 50's pane: the white daisy field.</b> The field's 64 material slots are a page of their own
         * ({@link #pe$hasPage}, {@code Constants#PEGT_DAISY_GUI}), because a real item grid needs a {@code Container} and
         * this screen has none; what a page cannot carry is here: the status line the block mirrors, which is the daisy
         * count against the cap, the matches per fire and the period, and the two clicks under it
         * ({@code initGui}) that move flowers.
         *
         * <p>The line is the block's own text and carries no language entry, so it is folded to the pane the way the
         * note text is ({@link #pe$statusLines}) - one row here, because the two clicks own body row 1
         * ({@link #pe$statusRowCount}) - and an empty field, where the block mirrors the empty string, prints this pane's
         * own sentence instead of a blank row. A fact that still does not fit is cut with {@link PeTextWrap#ELLIPSIS}
         * rather than silently lost past the panel's edge, which is what {@code trimStringToWidth} used to do.</p>
         */
        private void pe$drawDaisyPane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            pe$drawManaStatus(pe$daisyStatus(), "pe.gt.hatch.gui.daisy_field_empty", "No pure daisies in this field");
        }

        /**
         * The field's status line as the block last mirrored it ({@code MTEHatchProjectEBase#NBT_DAISY_STATUS}): daisy
         * count, matches per fire and period, or the empty string while the field holds no flower.
         */
        private String pe$daisyStatus() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? "" : block.pe$daisyStatusOf();
        }

        /**
         * <b>Role 51's pane: the violent moon.</b> The N machine slots and the 3x9 encoded pattern area of each machine are a
         * page of their own ({@link #pe$hasPage}, {@code Constants#PEGT_VIOLENT_MOON_GUI}); what a page cannot carry is here -
         * the line the block mirrors: the machine kind it runs, how many it counts, the parallel of the tier and, on the
         * paying tier, the bound pool's mana against the bill of one full push.
         *
         * <p>That line is built on the server and carried by the description packet
         * ({@code MTEHatchProjectEBase#NBT_VIOLENT_MOON_STATUS}), because it reads the machine kinds in the port and the mana
         * of a pool a client holds no binding for. It is plain text with no language entry, so it is folded to the pane the
         * way role 50's line is ({@link #pe$statusLines}), on two rows where the facts need them - and a row that holds no
         * machine, where the block mirrors the empty string, prints this pane's own sentence instead of a blank row.</p>
         */
        private void pe$drawViolentMoonPane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            final int rows = pe$drawManaStatus(pe$violentMoonStatus(), "pe.gt.hatch.gui.violent_moon_empty",
                "No machine in the slots yet - open the page to fill them");
            // The binding under the machine line: the pool this row pays its elven trades from, on the first body row the
            // line above leaves free - the second one when that line had to fold.
            pe$drawPoolLine(rows);
        }

        /**
         * Role 51's status line as the block last mirrored it ({@code MTEHatchProjectEBase#pe$violentMoonStatusOf}): machine
         * kind, machine count, parallel and mana, or the empty string while the row is off or holds no machine.
         */
        private String pe$violentMoonStatus() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                if (block == null) return "";
                final String line = block.pe$violentMoonStatusOf();
                return line == null ? "" : line;
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$violentMoonStatus", t);
                return "";
            }
        }

        /**
         * One of the field's two clicks: {@code +1} puts the held pure daisies in, {@code -1} gives the whole count back.
         * The direction is all this side decides - how much fits, and whether anything moved at all, is the block's answer
         * ({@code MTEHatchProjectEBase#pe$moveDaisies}) - and the pane prints its copy one description packet later.
         */
        private void pe$clickDaisy(int direction) {
            PEGTHatchNetwork.sendOp(
                tileX,
                tileY,
                tileZ,
                HatchRole.PURE_DAISY_FIELD.ordinal(),
                MTEHatchProjectEBase.PE_OP_DAISY_FIELD,
                direction);
        }

        /**
         * <b>Row 44's pane: the negative-pressure chamber.</b> The status line the block mirrors - the cache against its
         * cap, the rate, the half of the day and the {@code x1.25} of both fields full - and the two counts with their
         * clicks under it. The counts have rows of their own, so the line does not repeat them: it used to lead with both
         * of them and the values above fell off the panel's edge ({@code PeManaVacuum#pe$statusText}).
         * <b>No page</b>: the chamber owns no material port at all, so there is no item grid for a window to show and
         * {@link #pe$hasPage} does not list the row; the pane is this row's whole interface, which is why the two counts
         * are moved from here instead of from a slot.
         */
        private void pe$drawManaVacuumPane() {
            pe$drawRoleHeader(pe$selectedRole());
            pe$drawManaStatus(pe$vacuumStatus(), "pe.gt.hatch.gui.vacuum_empty", "No flower in this chamber");
            pe$drawManaCount(0, "pe.gt.hatch.gui.vacuum_daybloom", "Daybloom", pe$vacuumDaybloomCount(),
                PeManaVacuum.PE_DAYBLOOM_CAP);
            pe$drawManaCount(1, "pe.gt.hatch.gui.vacuum_nightshade", "Nightshade", pe$vacuumNightshadeCount(),
                PeManaVacuum.PE_NIGHTSHADE_CAP);
            // The binding under the count rows: the first body line their buttons leave free (the second row of
            // pe$manaCountTop ends at pe$bodyTop() + 55).
            pe$drawPoolLine(5);
        }

        /**
         * <b>Row 45's pane: the circulation array.</b> The mirrored status line (the fuel of the last burn, the
         * dandelifeon cell count, the rate and the {@code x1.5} of the full state - the three counts have rows of their
         * own right under it, {@code PeEndoflameArray#pe$statusText}), the two bindings this row feeds (the mana pool and
         * the plate/altar it pours into, {@link #pe$drawPoolLine} and {@link #pe$drawMachineLine}) and the three counts with
         * their clicks. The row's
         * two material ports are <b>not</b> drawn
         * here: they are the page of their own ({@link #pe$hasPage}, {@code Constants#PEGT_ENDOFLAME_GUI}), one port per
         * page, reached with the page button the pane already offers.
         */
        private void pe$drawEndoflamePane() {
            pe$drawRoleHeader(pe$selectedRole());
            pe$drawManaStatus(pe$endoflameStatus(), "pe.gt.hatch.gui.endoflame_empty", "No flower in this array");
            pe$drawManaCount(0, "pe.gt.hatch.gui.endoflame_flowers", "Endoflame", pe$endoflameCount(),
                PeEndoflameArray.PE_ENDOFLAME_CAP);
            pe$drawManaCount(1, "pe.gt.hatch.gui.endoflame_dandelifeon", "Dandelifeon", pe$dandelifeonCount(),
                PeEndoflameArray.PE_DANDELIFEON_CAP);
            pe$drawManaCount(2, "pe.gt.hatch.gui.endoflame_seeds", "Overgrowth seed", pe$overgrowthSeedCount(),
                PeEndoflameArray.PE_SEED_CAP);
            // The binding under the three count rows, on the first body line their buttons leave free (the third row of
            // pe$manaCountTop ends at pe$bodyTop() + 77), and the machine this row drives on the line right under it.
            pe$drawPoolLine(7);
            pe$drawMachineLine(8);
        }

        /**
         * <b>Row 46's pane: the overflow array.</b> One line, the block's own - whether the pool pass is running and which
         * machine it finishes - and under it the two bindings it reads: the pool ({@link #pe$drawPoolLine}) and the
         * plate/altar ({@link #pe$drawMachineLine}). The array has no slots and no counts, so this row has neither buttons
         * nor a page.
         */
        private void pe$drawCelestialPane() {
            pe$drawRoleHeader(pe$selectedRole());
            final int rows = pe$drawManaStatus(pe$celestialStatus(), "pe.gt.hatch.gui.celestial_empty",
                "Nothing to drain yet");
            // The array is a relay into the bound pool and a finisher of the plate or altar it binds, so the two bindings
            // are the row's whole second block: the pool on the first body row the line above leaves free, the machine on
            // the one under it.
            pe$drawPoolLine(rows);
            pe$drawMachineLine(rows + 1);
        }

        /**
         * <b>Rows 47/48's pane: an alchemy chamber.</b> One line, the block's own: which recipe table the chamber's areas
         * convert and the bound pool's mana against the cheapest application. The ghost pattern areas are a page of their
         * own ({@link #pe$hasPage}, {@code Constants#PEGT_ALCHEMY_RED_GUI} / {@code PEGT_ALCHEMY_CELESTIAL_GUI}) - one
         * whole 3x9 area a page, so the celestial chamber's conversion area is page 0 and its alchemy area page 1 - and
         * what a page cannot carry is this line, because it reads a pool no client holds a binding for.
         *
         * <p>The two rows share the pane: the line is the same one ({@code MTEHatchProjectEBase#pe$alchemyStatusOf} is
         * built by {@code PeAlchemyChambers} for whichever row the block carries) and the header above it already names
         * the chamber the rail selection is.</p>
         */
        private void pe$drawAlchemyPane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            final int rows = pe$drawManaStatus(
                pe$alchemyStatus(),
                "pe.gt.hatch.gui.alchemy_empty",
                "No encodable pattern yet - open the page and fill an area");
            // Only the row that pays its alchemy cost from the pool: the free celestial chamber (role 48) shares this pane
            // and reads no pool at all, so it keeps the single line it has.
            if (role == HatchRole.SAGE_ALCHEMY_RED) pe$drawPoolLine(rows);
        }

        /**
         * Rows 47/48's status line as the block last mirrored it ({@code MTEHatchProjectEBase#pe$alchemyStatusOf}): the
         * recipe kind of the area and the pool against the cheapest application, or the empty string while the row is off
         * or holds no pattern at all.
         */
        private String pe$alchemyStatus() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                if (block == null) return "";
                final String line = block.pe$alchemyStatusOf();
                return line == null ? "" : line;
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$alchemyStatus", t);
                return "";
            }
        }

        /**
         * <b>The arcane core's pane: the areas of its port.</b> The {@value PEGTHatchPatternContainer#ARCANE_HEADERS} header
         * slots and the 3x9 pattern grid of every area are a page of their own ({@link #pe$hasPage},
         * {@code Constants#PEGT_ARCANE_GUI}), one area a page; what a page cannot carry is here - the status line the
         * bridge builds from that port, the area count with the slots one area holds, and the rod the header slots are
         * powered from.
         *
         * <p>Nothing on this pane writes: the status is only asked for ({@code PeAuraCoreArcane#pe$status}) and the wand row
         * only reads a stack, so a pane a client happens to have open can never move an item or a block state.</p>
         */
        private void pe$drawArcanePane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            final int rows = pe$drawManaStatus(
                pe$arcaneStatus(),
                "pe.gt.hatch.gui.arcane_empty",
                "No arcane workbench in an area's first slot - open the page and fill one");
            pe$drawChamberLine(rows, pe$arcaneAreas(), "pe.gt.hatch.gui.arcane_areas",
                "%s areas - 2 header + 27 pattern slots each");
            // The power row sits where the paying panes put their pool line, and it is drawn by the same helper.
            pe$drawPoolLine(rows + 1, pe$arcanePower());
            // Under it, what that slot wants on this tier: a rod, or a jarred node - a node tier refuses a wand and the
            // other way round, so the row is not decoration.
            pe$drawHintLine(
                rows + 2,
                pe$arcaneUsesNode() ? "pe.gt.hatch.gui.arcane_power_node" : "pe.gt.hatch.gui.arcane_power_wand",
                pe$arcaneUsesNode() ? "Second slot of every area: a jarred node - this tier runs on nodes, not wands"
                    : "Second slot of every area: a wand - the row above reads the vis it stores");
        }

        /**
         * <b>The crucible core's pane: the areas of its port.</b> The same three lines as the arcane core's, with one
         * header slot per area and no power row of its own - a crucible holds its own essentia, so there is no rod to read
         * ({@code Constants#PEGT_CRUCIBLE_GUI} is the page of its areas, one area a page).
         */
        private void pe$drawCruciblePane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            final int rows = pe$drawManaStatus(
                pe$crucibleStatus(),
                "pe.gt.hatch.gui.crucible_empty",
                "No crucible in an area's slot - open the page and fill one");
            pe$drawChamberLine(rows, pe$crucibleAreas(), "pe.gt.hatch.gui.crucible_areas",
                "%s areas - 1 crucible + 27 pattern slots each");
            // What the header slot of every area takes, under the counts: a crucible and nothing else.
            pe$drawHintLine(rows + 1, "pe.gt.hatch.gui.crucible_crucible_slot",
                "First slot of every area: a crucible");
        }

        /**
         * <b>The infusion matrix's pane: the two counters its wells feed.</b> The eleven structure slots and this page's 27
         * patterns are a page of their own ({@link #pe$hasPage}, {@code Constants#PEGT_INFUSION_GUI}), five pages of 27;
         * what a page cannot carry is here - the status line the block mirrors from its port, the two counters against
         * their caps, and one line naming the shape of the page.
         *
         * <p><b>Nothing on this pane writes.</b> Both counters only go up by putting a pedestal or a stabiliser into one of
         * the two wells, which is a click on the page; this side reads them and prints what the last description packet
         * carried. The stability is the port's own text ({@code PeInfusionMatrixCore#pe$tenthsText}) instead of a second
         * format written here, so the panel and the block cannot disagree about the number.</p>
         */
        private void pe$drawInfusionPane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            final int rows = pe$drawManaStatus(
                pe$infusionStatusLine(),
                "pe.gt.hatch.gui.infusion_empty",
                "No runic matrix in the structure slot - open the page and fill one");
            // 两个计数只认宿主镜像过来的那行字（见 pe$infusionMirror / pe$infusionCount）：这一侧手上那份端口副本是
            // 空壳，槽里的物品不过线，它的计数器恒为 0，拿它画就等于永远显示"没吸"。上限仍是端口自己的常量
            // （49 / 1024），稳定度是那批稳定物折算出来的数，不在这里另算一遍。
            final String mirror = pe$infusionMirror();
            final int pedestals = pe$infusionCount(mirror, "ped ");
            final int stabilisers = pe$infusionCount(mirror, "stab ");
            pe$drawPoolLine(
                rows,
                lang("pe.gt.hatch.gui.infusion_pedestals", "Pedestals") + " "
                    + pe$infusionCountText(pedestals, PeInfusionMatrixCore.PEDESTALS_MAX));
            pe$drawPoolLine(
                rows + 1,
                lang("pe.gt.hatch.gui.infusion_stabilisers", "Stabilisers") + " "
                    + pe$infusionCountText(stabilisers, PeInfusionMatrixCore.STABILISERS_MAX)
                    + (stabilisers < 0 ? ""
                        : " " + PE_STATUS_JOIN
                            + " "
                            + lang("pe.gt.hatch.gui.infusion_stability", "stability")
                            + " "
                            + PeInfusionMatrixCore.pe$tenthsText(PeInfusionMatrixCore.pe$stabilityTenths(stabilisers))));
            // 一行说明这一页的形状：结构区三行在最上面、样板区三行在分隔线下面、5 页共 135 格样板。
            pe$drawHintLine(
                rows + 2,
                "pe.gt.hatch.gui.infusion_hint",
                "First row: matrix + two absorbing wells; 4 stone, 4 bricks; 5 pages of 27 patterns");
        }

        /**
         * 宿主镜像过来的那行状态字（{@code MTEHatchProjectEBase#pe$infusionStatusOf()}），还没描述过自己时是空串。
         * <b>两个计数只认这一条</b>：{@code MTEHatchInfusionMatrixPort#pe$statusText()} 在原因之后追加
         * {@code · ped N/49 · stab M/1024}，服务端那条串里的 N/M 是端口真实的计数；而这一侧自己的端口副本会拼出
         * 同样格式的串，只是 N/M 恒为 0，所以它不能当来源。
         */
        private String pe$infusionMirror() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                final String mirrored = block == null ? null : block.pe$infusionStatusOf();
                return mirrored == null ? "" : mirrored;
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$infusionMirror", t);
                return "";
            }
        }

        /**
         * The mirror with the counter suffix cut off - what the status line itself draws. The suffix
         * ({@code " · ped N/49 · stab M/1024"}) only exists so the two lines under it can be parsed; printing it on the
         * status line too would say the same numbers twice and cost the pane a line it does not have. Parsing always
         * reads {@link #pe$infusionMirror()} uncut.
         */
        private String pe$infusionStatusLine() {
            final String mirror = pe$infusionMirror();
            final int at = mirror.indexOf(" " + PE_STATUS_JOIN + " ped ");
            return at < 0 ? mirror : mirror.substring(0, at);
        }

        /**
         * 状态串里 {@code marker}（{@code "ped "} / {@code "stab "}）后面那个数字，读不到答 {@code -1}。
         * 取最后一处：计数段固定挂在原因之后，所以串里最后一个标记就是计数本身；解析不到就答 {@code -1}，
         * 由 {@link #pe$infusionCountText} 画成 {@code "-"}，绝不用 0 冒充真值。
         */
        private int pe$infusionCount(String status, String marker) {
            if (status == null) return -1;
            final int at = status.lastIndexOf(marker);
            if (at < 0) return -1;
            int end = at + marker.length();
            final int from = end;
            while (end < status.length() && Character.isDigit(status.charAt(end))) end++;
            if (end == from) return -1;
            try {
                return Integer.parseInt(status.substring(from, end));
            } catch (NumberFormatException t) {
                PEDiagnostics.note("PEGTHatchClient.pe$infusionCount", t);
                return -1;
            }
        }

        /** One of the two counters as the panel prints it: {@code N/cap}, or {@code "-"} when nothing arrived yet. */
        private String pe$infusionCountText(int value, int cap) {
            return value < 0 ? "-" : value + "/" + cap;
        }

        /**
         * The one business line under a chamber pane's status row: how many areas this block's port carries and how many
         * slots each of them holds - the numbers the page's own {@code Area x/y y-y/z} header walks. Drawn short (one
         * line, cut) because it is the pane's own arithmetic and not a mirrored sentence.
         */
        private void pe$drawChamberLine(int row, int areas, String key, String fallback) {
            if (areas <= 0) return;
            pe$drawBodyLine(
                row,
                fontRendererObj.trimStringToWidth(lang(key, fallback, Integer.valueOf(areas)), pe$noteWidth()),
                PE_COLOR_DIM);
        }

        /**
         * The one hint line under a chamber pane's own rows: what a header slot of every area takes on this tier, cut to
         * the panel like the pool line and skipped on a window too short to hold it.
         */
        private void pe$drawHintLine(int row, String key, String fallback) {
            if (pe$bodyLineTop(row) + PE_BODY_LINE_HEIGHT > pe$poolRoom()) return;
            pe$drawBodyLine(row, fontRendererObj.trimStringToWidth(lang(key, fallback), pe$noteWidth()), PE_COLOR_DIM);
        }

        /**
         * The arcane core's status line: which of its six blocking reasons stops the port right now, or {@code ready}.
         * Read only - nothing is written - and folded to the panel by {@link #pe$statusLines} on the way out
         * ({@link #pe$drawManaStatus}).
         *
         * <p><b>The block's mirror first, the bridge second, and the order is the whole point.</b>
         * {@code MTEHatchProjectEBase#pe$arcaneStatusOf()} is the line the <i>server</i> built from the server's port and
         * pushed here ({@code NBT_ARCANE_STATUS}), so it is the only one this side can answer with. The bridge
         * ({@code PeAuraCoreArcane#pe$status}) reads the port <i>this</i> side holds, whose inventory carries no items -
         * asked first, it would report "no workbench" for a running core. It is therefore the fallback for a block that
         * has not described itself yet, never the first answer.</p>
         */
        private String pe$arcaneStatus() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                if (block == null) return "";
                final String mirrored = block.pe$arcaneStatusOf();
                if (mirrored != null && !mirrored.isEmpty()) return mirrored;
                return PeAuraCoreArcane.pe$status(block.pe$arcanePortIfAny(), block);
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$arcaneStatus", t);
                return "";
            }
        }

        /** The crucible core's status line, on the rule above ({@code PeAuraCoreCrucible#pe$status} as the fallback). */
        private String pe$crucibleStatus() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                if (block == null) return "";
                final String mirrored = block.pe$crucibleStatusOf();
                if (mirrored != null && !mirrored.isEmpty()) return mirrored;
                return PeAuraCoreCrucible.pe$status(block.pe$cruciblePortIfAny(), block);
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$crucibleStatus", t);
                return "";
            }
        }

        /** How many areas the arcane core's port carries here (1 / 3 / 5), or {@code 0} while it is not materialised. */
        private int pe$arcaneAreas() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                final MTEHatchThaumcraftArcanePort port = block == null ? null : block.pe$arcanePortIfAny();
                return port == null ? 0 : port.pe$areaCount();
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$arcaneAreas", t);
                return 0;
            }
        }

        /** How many areas the crucible core's port carries here (1 / 3), on the rule above. */
        private int pe$crucibleAreas() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                final MTEHatchThaumcraftCruciblePort port = block == null ? null : block.pe$cruciblePortIfAny();
                return port == null ? 0 : port.pe$areaCount();
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$crucibleAreas", t);
                return 0;
            }
        }

        /**
         * The power item of the arcane core's first area, as the seam spells it: {@code wand aer 12 terra 3} on a wand
         * tier, {@code node terra 12 aer 5} on a node tier, and the seam's own {@code no wand} / {@code no node} for an
         * empty slot. <b>Which one is asked depends on the tier</b> ({@code MTEHatchThaumcraftArcanePort#pe$usesNode()}):
         * a node tier's second slot holds a jarred node, so asking the wand seam about it would answer "no wand" for a
         * slot that is filled - the one thing this row must not say. Only ever read.
         */
        private String pe$arcanePower() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                final MTEHatchThaumcraftArcanePort port = block == null ? null : block.pe$arcanePortIfAny();
                if (port == null || port.pe$areaCount() <= 0) return "";
                final ItemStack power = port.pe$slot(port.pe$wandSlotOf(0));
                return port.pe$usesNode() ? PeThaumcraftLink.pe$nodeStatus(power) : PeThaumcraftLink.pe$wandStatus(power);
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$arcanePower", t);
                return "";
            }
        }

        /** Whether this block's arcane areas are powered by jarred nodes instead of wands ({@code pe$usesNode}). */
        private boolean pe$arcaneUsesNode() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                final MTEHatchThaumcraftArcanePort port = block == null ? null : block.pe$arcanePortIfAny();
                return port != null && port.pe$usesNode();
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$arcaneUsesNode", t);
                return false;
            }
        }

        /**
         * <b>Role 49's pane: the nightmare.</b> One line, the block's own: whether the red matter katar is in slot 0,
         * which input is being worked and how much of the rolled loot is still owed to the ME output. The ten <b>real</b>
         * item slots are a page of their own ({@link #pe$hasPage}, {@code Constants#PEGT_GAIA_GUI}) - the split role 50
         * follows, and here it is not a choice, because a katar slot that accepts the katar alone has to be a real
         * {@code Slot}. What a page cannot carry is this line, and the line matters: the katar slot alone decides whether
         * the row does anything at all.
         */
        private void pe$drawGaiaPane() {
            pe$drawRoleHeader(pe$selectedRole());
            pe$drawManaStatus(
                pe$gaiaStatus(),
                "pe.gt.hatch.gui.gaia_empty",
                "No katar in slot 0 - open the page and put one in");
        }

        /**
         * <b>角色 55 的窗格：状态行 + 这一页怎么用。</b>那一格销毁槽、类型列表与五个开关都在页上
         * （{@code Constants#PEGT_NODE_ANCHOR_GUI}），因为那些点击改的是<b>容器</b>的状态：这个角色面板是一个没有
         * 容器的 GuiScreen，{@code PageMessage} 到不了它，唯一能改容器的方法就是页自己。
         *
         * <p>状态行按三档取值，顺序在 {@link #pe$nodeAnchorStatus()} 里：方块镜像的那一句
         * （{@code MTEHatchProjectEBase#pe$nodeAnchorStatusOf}）→ 客户端端口自己的 {@code pe$statusText} /
         * {@code pe$nodeStateText} → 回落键 {@code pe.gt.hatch.gui.node_anchor_empty}。先读镜像，因为客户端那一侧的
         * 端口没有绑定也没有那五个位，先问它只会得到一句假的“no node bound”。</p>
         */
        private void pe$drawNodeAnchorPane() {
            pe$drawRoleHeader(pe$selectedRole());
            final int rows = pe$drawManaStatus(
                pe$nodeAnchorStatus(),
                "pe.gt.hatch.gui.node_anchor_empty",
                "No node read on this side - open the page for the type list, the five switches and the binding");
            pe$drawHintLine(rows, "pe.gt.hatch.gui.node_anchor_hint",
                "Page: type list (pick, then Apply), refined, charged, stabilised, stabilised+ and view radius");
        }

        /**
         * <b>角色 56 的窗格：状态行 + 六种原初源质一次结算各要多少。</b>那六个数字是常量
         * （{@code PeHeavenlyResearchTable#PE_PRIMAL_COST}），所以这一侧答得出来；节点上“还有多少”只有服务端读得到
         * （绑定在服务端的端口里），因此那一半在页上，与这里的代价并排印出来。
         */
        private void pe$drawResearchPane() {
            pe$drawRoleHeader(pe$selectedRole());
            final int rows = pe$drawManaStatus(
                pe$researchStatus(),
                "pe.gt.hatch.gui.research_empty",
                "No research note in the queue - open the page and put one in");
            final int cost = PeHeavenlyResearchTable.PE_PRIMAL_COST;
            // 六种原初源质排成两列三行：一行一种，写的是“一次结算要多少”。
            for (int i = 0; i < PeThaumcraftNodeLink.PE_PRIMAL.length; i++) {
                final int row = rows + i / 2;
                final int column = i % 2;
                final int top = pe$bodyLineTop(row);
                if (top + PE_BODY_LINE_HEIGHT > pe$poolRoom()) break;
                fontRendererObj.drawString(
                    PeThaumcraftNodeLink.PE_PRIMAL[i] + " " + cost,
                    pe$panelLeft() + 4 + column * 110,
                    top,
                    PE_COLOR_TEXT);
            }
            pe$drawHintLine(rows + 3, "pe.gt.hatch.gui.research_hint",
                "Nine note slots convert by themselves, one book each per 20 ticks: 10 of each primordial aspect");
        }


        /**
         * <b>角色 57/58 的窗格。</b>按玩家提问的顺序排：林业在不在（不在的话端口的每个动作都被拒绝，A11）、这一行怎么用
         * （语言文件里那句正文）、三行种群各自的品种与雄 / 雌繁殖度，最后一句说明这个蜂巢自己的状态印在页上。
         *
         * <p><b>十秒闸门与端口的二十条状态不在这里印。</b>这两个数由服务端的动作算出来（{@code pe$cooldownTicks} 与
         * {@code pe$statusCode}），方块同步到这一侧的只是存档里那一份旧值：于是窗格会在闸门正走着的时候说
         * “Gate: open”，在刚被拒绝之后说 “Idle”——那两句是假话，而页上有真话（快照-fed，逐条状态各一句）。
         * 这个窗格只印它真的知道的事：林业在不在、这个方块上有没有端口、种群与状态印在页上。</p>
         *
         * <p><b>端口缺失与林业缺失都只是少几行字。</b>{@link #pe$beePort()} 只读、整段包在 try 里，林业的每一次查询都走
         * {@code PeBeeLink}（唯一碰林业的类），而那个接缝在林业缺失时答 {@code false}/{@code null}。所以这一页在一块被
         * 剥掉端口的方块上、在一个没装林业的客户端上、在一台还没把方块描述过来的机器上都能画完。</p>
         */
        private void pe$drawBeePane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            final boolean forestry = PeBeeLink.pe$present();
            int row = pe$drawWrappedRow(
                0,
                lang(
                    forestry ? "pe.gt.hatch.gui.bee_forestry_on" : "pe.gt.hatch.gui.bee_forestry_off",
                    forestry ? "Forestry is loaded: the six operations work while this row is on"
                        : "Forestry is not installed: every operation of this nest is refused"),
                forestry ? PE_COLOR_TEXT : PE_COLOR_WARN);
            final String body = lang(pe$noteKey(role, "body"), "");
            if (!body.isEmpty()) row = pe$drawWrappedRow(row, body, PE_COLOR_BODY);
            final MTEHatchBeePort nest = pe$beePort();
            if (nest == null) {
                row = pe$drawWrappedRow(
                    row,
                    lang("pe.gt.hatch.gui.bee_no_port", "Waiting for the block to describe its nest..."),
                    PE_COLOR_DIM);
            } else {
                // 三行种群存在服务端的 WorldSavedData 里，所以这一侧读到的三行永远是空的——那样印出来的
                // “<空>” 会是一句假话（玩家的种群并没有空）。读得到就印三行，读不到就说明它印在页上。
                if (pe$beeRowsReadable(nest)) {
                    for (int index = 0; index < MTEHatchBeePort.PE_SPECIES_ROWS; index++) {
                        row = pe$drawWrappedRow(row, pe$beeRowText(nest, index), PE_COLOR_TEXT);
                    }
                } else {
                    row = pe$drawWrappedRow(
                        row,
                        lang(
                            "pe.gt.hatch.gui.bee_rows_on_page",
                            "The three population rows are printed on the page: this side cannot read the nest"),
                        PE_COLOR_DIM);
                }
                // 闸门（D4）与端口上一次的回答由服务端的动作算出来，同步到这一侧的只是存档里那一份旧值：印出来就是
                // 说假话（"Gate: open" / "Idle"）。这一侧只说明它们印在页上，页是快照-fed 的，那里才是真话所在。
                row = pe$drawWrappedRow(
                    row,
                    lang(
                        "pe.gt.hatch.gui.bee_state_on_page",
                        "This nest's own state is shown on the page: the panel cannot read it"),
                    PE_COLOR_DIM);
            }
            pe$drawHintLine(
                row,
                pe$noteKey(role, "hint"),
                "Page: the slots, then six tabs - purify, modify, equalize, evolve, swarm and kill");
        }

        /**
         * 品种的显示名，与页上那一份同一个规则：{@code PeBeeLink} 答不出来（林业缺失 / uid 不认识）就退回 uid 本身。
         * 包在 {@code Throwable} 里，因为这里是绘制路径，而一个存档里的 uid 加上一个被卸掉的林业会抛 {@code LinkageError}。
         */
        private static String pe$beeSpeciesName(String uid) {
            if (uid == null) return "";
            try {
                final String name = PeBeeLink.pe$speciesName(uid);
                return name == null || name.isEmpty() ? uid : name;
            } catch (Throwable absent) {
                return uid;
            }
        }

        /**
         * 三行种群在这一侧读不读得到：种群存在<b>服务端</b>的 {@code WorldSavedData} 里，客户端的端口副本只有那三行空
         * 数组，所以"三个都是 null"意味着"这一侧不知道"，而不是"玩家的种群是空的"。
         */
        private boolean pe$beeRowsReadable(MTEHatchBeePort nest) {
            final String[] uids = nest.pe$speciesUids();
            if (uids == null) return false;
            for (String uid : uids) {
                if (uid != null && !uid.isEmpty()) return true;
            }
            return false;
        }

        /**
         * 一行种群：品种名（问林业的注册表，答不出来就退回 uid）· 雄 / 雌繁殖度 · 冻结位。空行写"空着"，因为三行是固定
         * 的三行（面板三行是硬上限，D10）。
         */
        private String pe$beeRowText(MTEHatchBeePort nest, int index) {
            final String[] uids = nest.pe$speciesUids();
            final String uid = uids == null || index >= uids.length ? null : uids[index];
            if (uid == null || uid.isEmpty()) return lang("pe.gt.hatch.gui.bee_row_empty", "<empty>");
            final long[] rates = nest.pe$speciesRates();
            final int base = index * 2;
            // 繁殖度是 long，一路 long 印出来：这一页从不让一个速率经过 int。
            final long male = rates == null || base >= rates.length ? 0L : rates[base];
            final long female = rates == null || base + 1 >= rates.length ? 0L : rates[base + 1];
            final boolean[] frozen = nest.pe$speciesFrozen();
            final boolean paused = frozen != null && index < frozen.length && frozen[index];
            return pe$beeSpeciesName(uid) + "  " + lang("pe.gt.hatch.gui.bee_male", "M")
                + Long.toString(male) + " / " + lang("pe.gt.hatch.gui.bee_female", "F") + Long.toString(female)
                + (paused ? "  " + lang("pe.gt.hatch.gui.bee_frozen", "frozen") : "");
        }

        /**
         * 这个方块上的蜂巢仓，或 {@code null}。{@code pe$beePortIfAny()} 是<b>只读</b>的那个 getter（不建端口），整段包在
         * try 里：被剥掉端口的方块、还没同步过来的方块、乃至林业缺失时的每一次查询都只会让窗格少印几行，不会抛出去。
         */
        private MTEHatchBeePort pe$beePort() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                return block == null ? null : block.pe$beePortIfAny();
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$beePort", t);
                return null;
            }
        }

        /**
         * 角色 56 的状态行，就是方块每秒镜像过来的那一句（{@code MTEHatchProjectEBase#pe$researchStatusOf}）：空字符串
         * 意味着服务端还没描述过这个方块，或者那一行是关着的——上面的“等方块”行才是那一刻该印的东西。
         */
        private String pe$researchStatus() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                if (block == null) return "";
                final String line = block.pe$researchStatusOf();
                return line == null ? "" : line;
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$researchStatus", t);
                return "";
            }
        }

        /**
         * <b>角色 55 的状态行，按先后三档取值</b>（与角色 52/54/56 同形）：
         * <ol>
         * <li>先是方块每秒镜像过来的那一句（{@code MTEHatchProjectEBase#pe$nodeAnchorStatusOf}，
         * {@code NBT_NODE_ANCHOR_STATUS}）——它由服务端重建，绑定、节点类型与五个位都是服务端的事实；</li>
         * <li>镜像还空着，才退到客户端这一侧端口自己的 {@code pe$statusText()}（再退到 {@code pe$nodeStateText}）——
         * 只有在页先被打开过、这一侧的端口带着事实时它才有话说；</li>
         * <li>两档都空，就返回空字符串，由回落键 {@code pe.gt.hatch.gui.node_anchor_empty} 说出“去页上看”。</li>
         * </ol>
         * 这一侧的端口<b>默认没有事实</b>（绑定与那五个位都不过描述包），所以顺序不能反：先问它只会得到一个假的
         * “no node bound”。
         */
        private String pe$nodeAnchorStatus() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                if (block == null) return "";
                final String mirrored = block.pe$nodeAnchorStatusOf();
                if (mirrored != null && !mirrored.isEmpty()) return mirrored;
                final MTEHatchNodeAnchorPort port = block.pe$nodeAnchorPortIfAny();
                if (port == null || !port.functional()) return "";
                final String line = port.pe$statusText();
                if (line != null && !line.isEmpty()) return line;
                final String state = port.pe$nodeStateText(Minecraft.getMinecraft().theWorld);
                return state == null ? "" : state;
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$nodeAnchorStatus", t);
                return "";
            }
        }

        /**
         * Role 49's status line as the block last mirrored it ({@code MTEHatchProjectEBase#pe$gaiaStatusOf}): katar
         * present, the input being worked, the remainder still leaving - or the empty string while the row is off or the
         * slot holds no katar.
         */
        private String pe$gaiaStatus() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                if (block == null) return "";
                final String line = block.pe$gaiaStatusOf();
                return line == null ? "" : line;
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$gaiaStatus", t);
                return "";
            }
        }

        /**
         * Whether a description packet has ever told this side that the block's own lines are built
         * ({@code MTEHatchProjectEBase#pe$statusMirrored}, i.e. {@code NBT_STATUS_MIRRORED}). False means every mirror the
         * panes print still holds its initial value, so "nothing is here" would be an accusation with nothing behind it.
         */
        private boolean pe$statusMirrored() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                return block != null && block.pe$statusMirrored();
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$statusMirrored", t);
                return false;
            }
        }

        // ---------------------------------------------------------------- the status line's fold

        /**
         * The glyph a status line joins its facts with. The three Botania blocks build their lines with it
         * ({@code PeEndoflameArray#pe$statusText}, {@code PeManaVacuum#pe$statusText},
         * {@code PeCelestialOverflow#pe$statusText}); the comma and space the other panes' lines are still built with
         * (the violent moon's, the alchemy chamber's, the nightmare's, the daisy field's) breaks a line here just as
         * well, so one fold serves every pane.
         */
        private static final char PE_STATUS_JOIN = '\u00b7';

        /**
         * <b>The most body rows one status line may use.</b> Two is the budget of a pane whose second row is free;
         * {@link #pe$statusRowCount()} hands out one where it is not - the daisy field's two clicks sit on body row 1
         * across the whole panel, so a second line there would be drawn over them.
         */
        private static final int PE_STATUS_ROWS = 2;

        /**
         * <b>The fold: a mirrored status line's facts packed into at most {@code maxRows} rows.</b> The facts are the
         * pieces between the separators ({@link #PE_STATUS_JOIN} and the older {@code ", "}); every candidate row is
         * measured whole by {@code measure}, the first against {@code firstWidth} and the rest against
         * {@code restWidth}, so no row can run past the panel.
         *
         * <p><b>Nothing is dropped in silence.</b> A fact that does not fit is moved to the next row; once the budget is
         * spent the remaining facts stay on the last row and only that row is cut - at its end, with
         * {@link PeTextWrap#ELLIPSIS} marking where - so a number that cannot fit says so instead of vanishing, and a
         * row is never wider than the width it was measured against. Every row is a substring of {@code status} itself,
         * so no separator, sign or digit is re-spelled on the way out: a line that already fits comes back untouched.</p>
         *
         * <p>Pure: no renderer and no field - {@code measure} is the caller's (the panel passes its font's width, an
         * offline test a fixed one), which is what makes the rule checkable without a client.</p>
         */
        static List<String> pe$statusLines(String status, int firstWidth, int restWidth, int maxRows,
            PeTextWrap.Measure measure) {
            final List<String> lines = new ArrayList<String>();
            if (status == null || status.isEmpty() || maxRows <= 0 || firstWidth <= 0) return lines;
            if (measure.widthOf(status) <= firstWidth) {
                lines.add(status);
                return lines;
            }
            if (maxRows == 1) {
                lines.add(pe$cutToWidth(status, firstWidth, measure));
                return lines;
            }
            final List<int[]> facts = pe$statusFacts(status);
            if (facts.isEmpty()) {
                // Nothing but separators: one row, cut - never an index into an empty list.
                lines.add(pe$cutToWidth(status, firstWidth, measure));
                return lines;
            }
            int first = 0;
            for (int i = 1; i < facts.size(); i++) {
                final int width = lines.isEmpty() ? firstWidth : restWidth;
                if (measure.widthOf(status.substring(facts.get(first)[0], facts.get(i)[1])) <= width) continue;
                // The next fact does not fit this row: close it before that fact and carry on from there.
                lines.add(status.substring(facts.get(first)[0], facts.get(i - 1)[1]));
                first = i;
                if (lines.size() >= maxRows - 1) break;
            }
            final int width = lines.isEmpty() ? firstWidth : restWidth;
            lines.add(
                pe$cutToWidth(status.substring(facts.get(first)[0], facts.get(facts.size() - 1)[1]), width, measure));
            return lines;
        }

        /**
         * The facts of a status line as {@code {start, end}} index pairs into it - a trimmed start and an
         * <b>exclusive</b> end, i.e. the arguments of {@code String#substring} - split at a {@link #PE_STATUS_JOIN} and
         * at a comma-space. An empty piece is skipped, so a line that opens or closes with a separator yields no empty
         * row.
         */
        private static List<int[]> pe$statusFacts(String status) {
            final List<int[]> facts = new ArrayList<int[]>();
            final int length = status.length();
            int start = -1;
            for (int i = 0; i < length; i++) {
                final char c = status.charAt(i);
                if (c != PE_STATUS_JOIN && (c != ',' || i + 1 >= length || status.charAt(i + 1) != ' ')) {
                    if (start < 0 && c != ' ') start = i;
                    continue;
                }
                pe$addFact(facts, status, start, i - 1);
                start = -1;
                if (c == ',') i++;
            }
            pe$addFact(facts, status, start, length - 1);
            return facts;
        }

        /** One fact of the pair list, its own end trimmed and one past its last character, when it holds anything. */
        private static void pe$addFact(List<int[]> facts, String status, int start, int end) {
            if (start < 0) return;
            int last = end;
            while (last > start && status.charAt(last) == ' ') last--;
            if (last >= start) facts.add(new int[] { start, last + 1 });
        }

        /**
         * The line itself while it fits, or its head plus {@link PeTextWrap#ELLIPSIS} where it had to be cut: the one
         * case the fold cannot solve - a single fact wider than the row it starts - still ends inside the row instead of
         * past its edge.
         */
        private static String pe$cutToWidth(String line, int width, PeTextWrap.Measure measure) {
            if (measure.widthOf(line) <= width) return line;
            int end = line.length();
            while (end > 0) {
                end -= Character.charCount(line.codePointBefore(end));
                final String cut = line.substring(0, end) + PeTextWrap.ELLIPSIS;
                if (measure.widthOf(cut) <= width) return cut;
            }
            return PeTextWrap.ELLIPSIS;
        }

        /**
         * <b>The pane's status line: the block's own string, folded to the panel and drawn on up to
         * {@link #PE_STATUS_ROWS} body rows.</b> It used to be one row cut at the panel's right edge
         * ({@code FontRenderer#trimStringToWidth}), which lost whatever sat past the edge - for rows 44 and 45 exactly
         * the values the player opens the pane for, since their line led with the counts the pane already prints on rows
         * of their own. Now each row is measured before it is drawn ({@link #pe$statusLines}) and the surplus moves to the
         * row under it.
         *
         * <p>Answers the number of rows it used, so a pane whose own block hangs under the line - the bound pool's row
         * ({@link #pe$drawPoolLine}) - starts under the last row the line took instead of under the first.</p>
         */
        private int pe$drawManaStatus(String status, String emptyKey, String emptyFallback) {
            // The block has not described its lines to this side yet: nothing is known about the slots, so a neutral row is
            // printed instead of the "nothing is here" sentence - an empty string here means "not told", not "empty".
            if (!pe$statusMirrored()) {
                pe$drawBodyLine(0, lang("pe.gt.hatch.gui.status_pending", "Waiting for the block..."), PE_COLOR_DIM);
                return 1;
            }
            final boolean empty = status.isEmpty();
            final List<String> lines = pe$statusLines(
                empty ? lang(emptyKey, emptyFallback) : pe$status(status),
                pe$noteWidth(),
                pe$statusRestWidth(),
                pe$statusRowCount(),
                pe$noteMeasure());
            for (int i = 0; i < lines.size(); i++) {
                pe$drawBodyLine(i, lines.get(i), empty ? PE_COLOR_DIM : PE_COLOR_TEXT);
            }
            return Math.max(1, lines.size());
        }

        /**
         * How many body rows this pane's status line may use: one where body row 1 belongs to the pane's own block - the
         * daisy field's two clicks span the panel on that row ({@code initGui}) - and {@link #PE_STATUS_ROWS} elsewhere.
         * Rows 44/45 keep the second row on purpose: their count rows start 4px lower ({@code pe$manaCountTop}) and
         * their buttons start to the right of it ({@link #pe$statusRestWidth}), so a folded line fits beside them
         * without a row moving.
         */
        private int pe$statusRowCount() {
            return pe$pane() == PE_PANE_DAISY_FIELD ? 1 : PE_STATUS_ROWS;
        }

        /**
         * The width of the status rows after the first. Rows 44/45 print a pair of clicks at the second row's height
         * ({@code pe$manaCountTop(row) - 1}, {@value #PE_MANA_BUTTON_HEIGHT} high) against the panel's right edge, so a
         * folded line stops where the count text stops ({@link #pe$manaTextWidth}) instead of running under a button.
         * Every other pane has the second row to itself.
         */
        private int pe$statusRestWidth() {
            final int pane = pe$pane();
            return pane == PE_PANE_MANA_VACUUM || pane == PE_PANE_ENDOFLAME ? pe$manaTextWidth() : pe$noteWidth();
        }

        /**
         * The bound pool's line as the block last mirrored it ({@code MTEHatchProjectEBase#NBT_POOL_STATUS}): 'unbound'
         * while no wand has bound one, 'no pool at x, y, z' when the bound block is gone, 'pool x, y, z: mana/cap' on the
         * row that reads it - and the empty string until the first server second has described the block this side.
         */
        private String pe$poolStatus() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                if (block == null) return "";
                final String line = block.pe$poolStatusOf();
                return line == null ? "" : line;
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$poolStatus", t);
                return "";
            }
        }

        /**
         * The machine line as the block last mirrored it ({@code MTEHatchProjectEBase#NBT_MACHINE_STATUS}): the kind,
         * position and mana of the bound 泰拉凝聚板 / 符文祭坛, 'adjacent ...' while only the six-face fallback sees one,
         * 'no machine at x, y, z' when the bound one is gone, and the empty string until the first server second has
         * described this block - which is the one state this line must not turn into a claim.
         */
        private String pe$machineStatus() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                if (block == null) return "";
                final String line = block.pe$machineStatusOf();
                return line == null ? "" : line;
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$machineStatus", t);
                return "";
            }
        }

        /**
         * The pool line on one body row of a pane whose row pushes mana into the pool, applies from it or pays its elven
         * trades from it: the string the block mirrors, so the player can confirm a wand binding and read why one failed.
         * Cut with {@code FontRenderer#trimStringToWidth}, the helper role 40's star line and role 51's machine line are
         * cut with, because it is block-built text and no language entry exists for it.
         *
         * <p><b>An unbound row says so.</b> {@code PeBotaniaPool#pe$status} answers "unbound" while no triple is stored,
         * and that word is printed - it used to be suppressed here, which left the row blank and therefore
         * indistinguishable from a hatch nobody has ever bound, the one state the player has to see to fix it. Only the
         * empty string is still drawn for nothing: that is a block no server second has described yet, and it keeps the
         * "waiting" row above ({@link #pe$drawManaStatus}), so this line never claims "unbound" before the server has
         * spoken.</p>
         *
         * <p>Nothing is drawn over the pane's own bottom block either: row 45's three count rows hang off the top of the
         * body while its page button hangs off the bottom of the panel, so on the shortest window this panel is built for
         * (240 tall) they leave 11px between them - less than one body line. That row then shows what it showed before
         * and the line comes back on a taller window; no pane, line or button moves for either case.</p>
         */
        private void pe$drawPoolLine(int row) {
            pe$drawPoolLine(row, pe$status(pe$poolStatus()));
        }

        /**
         * The same row for a line the pane builds itself instead of reading the block's pool binding - the arcane core's
         * wand ({@link #pe$arcanePower()}). Same room check and same cut, so a window too short for it skips the lane
         * instead of pushing it over the pane's own block, and no other pane's line moves.
         */
        private void pe$drawPoolLine(int row, String line) {
            if (line == null || line.isEmpty()) return;
            if (pe$bodyLineTop(row) + PE_BODY_LINE_HEIGHT > pe$poolRoom()) return;
            pe$drawBodyLine(row, fontRendererObj.trimStringToWidth(line, pe$noteWidth()), PE_COLOR_TEXT);
        }

        /**
         * <b>The machine line, on the body row under the pool line</b> ({@link #pe$drawPoolLine}) and in the same style: the
         * string the block mirrors, cut to the panel, on the first row that line leaves free. Only the panes of the two rows
         * that drive a machine draw it - 45 and 46 - so row 44 keeps the single binding line it had.
         *
         * <p><b>Nothing is claimed that the mirror has not delivered.</b> The empty string is drawn as nothing, exactly like
         * the pool line: it means "no server second has described this block yet", never "no machine", and the "waiting"
         * row above ({@link #pe$drawManaStatus}) is what that state prints. Both lines go through the same room check, so on
         * a window too short for them the lane is skipped instead of pushed over the pane's own block.</p>
         */
        private void pe$drawMachineLine(int row) {
            final String line = pe$status(pe$machineStatus());
            if (line.isEmpty()) return;
            if (pe$bodyLineTop(row) + PE_BODY_LINE_HEIGHT > pe$poolRoom()) return;
            pe$drawBodyLine(row, fontRendererObj.trimStringToWidth(line, pe$noteWidth()), PE_COLOR_TEXT);
        }

        /**
         * The top edge of what {@code role}'s pane prints under its body: the page button when the pane offers one, the
         * role switch otherwise - the same two widgets {@code initGui} places at {@code backY - 48} and {@code backY - 24},
         * so the pool line stops above whichever of them this pane carries.
         */
        private int pe$poolRoom() {
            final HatchRole role = pe$selectedRole();
            final boolean page = pe$hasPage(role) && pe$pane() != PE_PANE_PATTERN && pe$isOn(role);
            return page ? pe$noteBottom() - 24 : pe$noteBottom();
        }

        /**
         * One count row of rows 44/45: the flower's name, the count against its cap, and - to the right, on the same line
         * - the pair of clicks whose ids {@code initGui} added. The count is the tile's, i.e. what the last description
         * packet said ({@code MTEHatchProjectEBase#pe$announceCountChange} issues one per move), so a refusal simply
         * shows the number that did not move.
         */
        private void pe$drawManaCount(int row, String nameKey, String nameFallback, int count, int cap) {
            final String text = lang(nameKey, nameFallback) + " " + count + "/" + cap;
            fontRendererObj.drawString(
                fontRendererObj.trimStringToWidth(text, pe$manaTextWidth()),
                pe$panelLeft() + 4,
                pe$manaCountTop(row) + 4,
                count > 0 ? PE_COLOR_TEXT : PE_COLOR_DIM);
        }

        /** The line one count row prints on; the pair of clicks sits on it (see {@code initGui}). */
        private int pe$manaCountTop(int row) {
            return pe$bodyTop() + 16 + row * PE_MANA_ROW;
        }

        /** How much of the pane a count row's text may use: what the two buttons beside it leave. */
        private int pe$manaTextWidth() {
            return Math.max(24, pe$panelWidth() - 2 * PE_MANA_BUTTON_WIDTH - 16);
        }

        /** One count row's two clicks, placed at the right of that row; the labels are the caller's own keys. */
        private void pe$addManaCountButtons(int left, int w, int row, int insertId, int withdrawId, String insertKey,
            String withdrawKey) {
            final int y = pe$manaCountTop(row) - 1;
            buttonList.add(
                new GuiButton(
                    insertId,
                    left + w - 2 * PE_MANA_BUTTON_WIDTH - 4,
                    y,
                    PE_MANA_BUTTON_WIDTH,
                    PE_MANA_BUTTON_HEIGHT,
                    lang(insertKey, "+")));
            buttonList.add(
                new GuiButton(
                    withdrawId,
                    left + w - PE_MANA_BUTTON_WIDTH,
                    y,
                    PE_MANA_BUTTON_WIDTH,
                    PE_MANA_BUTTON_HEIGHT,
                    lang(withdrawKey, "-")));
        }

        /**
         * One of the five counts' two clicks: {@code +1} puts the held flower in, {@code -1} gives the whole count back.
         * The direction is all this side decides - how much fits, whether the hand holds that flower and whether anything
         * moved at all is the block's answer ({@code MTEHatchProjectEBase#pe$moveManaCount}) - and the pane prints its
         * copy one description packet later, like the daisy field's two clicks.
         */
        private void pe$clickManaCount(HatchRole role, byte op, int direction) {
            PEGTHatchNetwork.sendOp(tileX, tileY, tileZ, role.ordinal(), op, direction);
        }

        /** Row 44's daybloom count as the last description packet carried it. */
        private int pe$vacuumDaybloomCount() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? 0 : block.pe$vacuumDaybloom();
        }

        /** Row 44's nightshade count, on the rule above. */
        private int pe$vacuumNightshadeCount() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? 0 : block.pe$vacuumNightshade();
        }

        /** Row 45's endoflame count, on the rule above. */
        private int pe$endoflameCount() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? 0 : block.pe$endoflameCount();
        }

        /** Row 45's dandelifeon count, on the rule above. */
        private int pe$dandelifeonCount() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? 0 : block.pe$dandelifeonCount();
        }

        /** Row 45's overgrowth seed count, on the rule above. */
        private int pe$overgrowthSeedCount() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? 0 : block.pe$overgrowthSeedCount();
        }

        /** Row 44's status line as the block last mirrored it ({@code MTEHatchProjectEBase#NBT_VACUUM_STATUS}). */
        private String pe$vacuumStatus() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                if (block == null) return "";
                final String line = block.pe$vacuumStatusOf();
                return line == null ? "" : line;
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$vacuumStatus", t);
                return "";
            }
        }

        /** Row 45's status line as the block last mirrored it ({@code MTEHatchProjectEBase#NBT_ENDOFLAME_STATUS}). */
        private String pe$endoflameStatus() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                if (block == null) return "";
                final String line = block.pe$endoflameStatusOf();
                return line == null ? "" : line;
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$endoflameStatus", t);
                return "";
            }
        }

        /** Row 46's status line as the block last mirrored it ({@code MTEHatchProjectEBase#NBT_CELESTIAL_STATUS}). */
        private String pe$celestialStatus() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                if (block == null) return "";
                final String line = block.pe$celestialStatusOf();
                return line == null ? "" : line;
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$celestialStatus", t);
                return "";
            }
        }

        /** Puts the block's current order on the row; a no-op while that row is not part of this pane. */
        private void pe$refreshSpectralOrderLabel() {
            for (Object element : buttonList) {
                final GuiButton button = (GuiButton) element;
                if (button.id == PE_BUTTON_SPECTRAL_ORDER) button.displayString = pe$spectralOrderLabel();
            }
        }

        /**
         * Role 23's switch as the block holds it, or its default while this side cannot see the tile - the same fallback
         * {@code pe$harmonyParallel} uses, and for the same reason: a chunk that is not loaded here is not a block with the
         * supplement switched off.
         */
        private boolean pe$harmonySpacetime() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null || block.pe$harmonySpacetime();
        }

        /** The switch's label: the state the block answers with, in the two lang keys the row owns. */
        private String pe$harmonySpacetimeLabel() {
            final boolean on = pe$harmonySpacetime();
            return lang(
                on ? "pe.gt.hatch.gui.harmony_spacetime_on" : "pe.gt.hatch.gui.harmony_spacetime_off",
                on ? "Spacetime: ON" : "Spacetime: OFF");
        }

        /**
         * One click of the switch: the absolute state it is <b>not</b> showing goes out, and the block's answer arrives one
         * description packet later - {@code MTEHatchProjectEBase#pe$setHarmonySpacetime} issues it, and
         * {@link #pe$refreshHarmonySpacetimeLabel} puts it on the row without rebuilding the window. This side therefore
         * keeps no copy of the switch, the rule the ceiling beside it already follows.
         */
        private void pe$clickHarmonySpacetime() {
            PEGTHatchNetwork.sendOp(
                tileX,
                tileY,
                tileZ,
                HatchRole.BOUNDLESS_HARMONY.ordinal(),
                MTEHatchProjectEBase.PE_OP_HARMONY_SPACETIME,
                pe$harmonySpacetime() ? 0 : 1);
        }

        /** Puts the block's current state on the switch; a no-op while that switch is not part of this pane. */
        private void pe$refreshHarmonySpacetimeLabel() {
            for (Object element : buttonList) {
                final GuiButton button = (GuiButton) element;
                if (button.id == PE_BUTTON_HARMONY_SPACETIME) button.displayString = pe$harmonySpacetimeLabel();
            }
        }

        /**
         * Role 16's pane: what the port does, the number its two buttons change, the range and the step. The buttons sit
         * between the second and the fourth line ({@code pe$bodyTop() + 24}, 20 high, see {@code initGui}), so the lines
         * below them start at index 4.
         *
         * <p>The last line is the state: switched off means nothing is downloaded at all, and both cloud roles on one
         * block means the server role keeps the slot ({@link HatchRoles#pe$cloudClientSlot}) - a player who switched
         * everything on has to be told why nothing arrives.</p>
         */
        private void pe$drawCloudPane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            if (!pe$isRegistered(role)) return;
            pe$drawBodyLine(
                0,
                lang("pe.gt.hatch.gui.cloud_client_body", "Downloads the computation this block asks for from its owner"),
                PE_COLOR_BODY);
            pe$drawBodyLine(
                1,
                StatCollector.translateToLocal("pe.gt.hatch.gui.cloud_client_value") + ": " + computation,
                PE_COLOR_TEXT);
            pe$drawBodyLine(
                4,
                StatCollector.translateToLocalFormatted(
                    "pe.gt.hatch.gui.cloud_client_range",
                    MTEHatchProjectEBase.PE_COMPUTATION_MIN,
                    MTEHatchProjectEBase.PE_COMPUTATION_MAX,
                    PE_COMPUTATION_STEP,
                    PE_COMPUTATION_STEP_SHIFT),
                PE_COLOR_DIM);
            if (!pe$isOn(role)) {
                pe$drawBodyLine(
                    5,
                    lang("pe.gt.hatch.gui.cloud_client_off", "Switched off: nothing is downloaded"),
                    PE_COLOR_NOTICE);
            } else if (pe$isRegistered(HatchRole.CLOUD_SERVER)) {
                pe$drawBodyLine(
                    5,
                    lang(
                        "pe.gt.hatch.gui.cloud_client_conflict",
                        "The server role keeps the slot: use one cloud role per block"),
                    PE_COLOR_WARN);
            }
        }

        /**
         * Role 18's pane: what the port is, the number the block supplies right now, the field that replaces it, the range,
         * and the two states in which nothing arrives.
         *
         * <p>The field sits on {@code PE_DEBUG_FIELD_ROW}, which this pane leaves empty on purpose, and it is drawn here
         * rather than by the button list because it is not a button. Its text is the player's while it has the focus and the
         * block's number otherwise ({@code pe$updateState} replaces it with every open packet), so the pane never shows a
         * number the block does not hold for longer than one round trip.</p>
         */
        private void pe$drawDebugDataPane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            if (!pe$isRegistered(role)) return;
            pe$drawBodyLine(
                0,
                lang(
                    "pe.gt.hatch.gui.debug_data_body",
                    "Creative computation source: this block is the machine's data, not a client of an owner's cloud."),
                PE_COLOR_BODY);
            pe$drawBodyLine(
                1,
                lang("pe.gt.hatch.gui.debug_data_value", "Computation supplied") + ": " + debugComputation,
                PE_COLOR_TEXT);
            pe$drawBodyLine(
                4,
                lang(
                    "pe.gt.hatch.gui.debug_data_range",
                    "Type a value from %s to %s, then press Enter",
                    Long.valueOf(MTEHatchProjectEBase.PE_DEBUG_COMPUTATION_MIN),
                    Long.valueOf(MTEHatchProjectEBase.PE_DEBUG_COMPUTATION_MAX)),
                PE_COLOR_DIM);
            if (!pe$isOn(role)) {
                pe$drawBodyLine(
                    5,
                    lang(
                        "pe.gt.hatch.gui.debug_data_off",
                        "Switched off: the machine gets no computation from this block"),
                    PE_COLOR_NOTICE);
            } else if (pe$isRegistered(HatchRole.CLOUD_SERVER)) {
                pe$drawBodyLine(
                    5,
                    lang(
                        "pe.gt.hatch.gui.debug_data_conflict",
                        "The cloud server role keeps the data slot: one data role per block"),
                    PE_COLOR_WARN);
            }
            if (debugField != null) debugField.drawTextBox();
        }

        /**
         * Enter on role 18's field: the text leaves as a number and the field is released. The client neither clamps nor
         * corrects - the block owns the range ({@code MTEHatchProjectEBase#pe$setDebugComputation}) and answers with a fresh
         * panel - so the only question decided here is whether the text is a number at all.
         *
         * <p>Empty text is ignored rather than sent, and a text that is not a number is abandoned; both put the block's own
         * value back, the two outcomes {@code PEGTHatchPatternGui.pe$submitStock} has.</p>
         */
        private void pe$submitDebugComputation() {
            if (debugField == null) return;
            final String text = debugField.getText() == null ? "" : debugField.getText().trim();
            debugField.setFocused(false);
            if (text.isEmpty()) {
                debugField.setText(Long.toString(debugComputation));
                return;
            }
            final long value;
            try {
                value = Long.parseLong(text);
            } catch (NumberFormatException notANumber) {
                debugField.setText(Long.toString(debugComputation));
                return;
            }
            // The typed text stays until the answer arrives: pe$updateState replaces it with the block's clamped value, so a
            // number above the ceiling is corrected by the server and never by this side.
            PEGTHatchNetwork.sendComputation(tileX, tileY, tileZ, HatchRole.DEBUG_DATA_HATCH.ordinal(), value);
        }

        /** The field's own hit box; a pane that owns no field never answers a click. */
        private boolean pe$insideDebugField(int mouseX, int mouseY) {
            // The pane is asked as well: a selection change that skipped initGui (the wheel over the rail) would otherwise
            // leave a focused field behind, invisible and still eating the keyboard.
            if (pe$pane() != PE_PANE_DEBUG_DATA || debugField == null) return false;
            return mouseX >= debugField.xPosition && mouseX < debugField.xPosition + debugField.width
                && mouseY >= debugField.yPosition && mouseY < debugField.yPosition + debugField.height;
        }

        /**
         * Whether this role's pane owns the exponent field: role 27 is the one entry of {@link #pe$hasNotes}'s list that
         * carries a widget, and only once the row is registered - an unregistered row draws no pane body at all
         * ({@code pe$drawNotesPane} returns on it) and owns no slot.
         */
        private boolean pe$hasSpectralField(HatchRole role) {
            return role == HatchRole.SPECTRAL_DECOMPOSITION && pe$isRegistered(role);
        }

        // ---------------------------------------------------------------- roles 31 and 32: the quantum beam pair

        /**
         * <b>Role 31's pane:</b> the three numbers it emits with, the particle it emits as, and the photon override.
         *
         * <p>One label and one field per line, the shape role 23's ceiling row already uses
         * ({@code PE_PARALLEL_LABEL_WIDTH}): a number a player sets has no business being stepped, and a label printed to
         * the left of its field keeps all three values the same width. The two controls take the line under them, and the
         * hint line above them is clipped to the panel the way the submodule rows are ({@code pe$moduleLabel}) - it is one
         * sentence from the language file, so its length is not this pane's to assume.</p>
         *
         * <p>Nothing here is a local truth: an unfocused field shows what the last open packet carried, and every submit is
         * answered with a fresh one ({@code PEGTHatchNetwork.SetBeamParameterHandler}).</p>
         */
        private void pe$drawQuantumEmitterPane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            if (!pe$isRegistered(role)) return;
            pe$drawBeamLabel(0, "pe.gt.hatch.gui.quantum_beam_energy", "Beam energy");
            pe$drawBeamLabel(1, "pe.gt.hatch.gui.quantum_beam_focus", "Focus");
            pe$drawBeamLabel(2, "pe.gt.hatch.gui.quantum_beam_frequency", "Frequency");
            pe$drawBodyLine(
                PE_BEAM_BUTTON_ROW - 1,
                fontRendererObj.trimStringToWidth(
                    lang(
                        "pe.gt.hatch.gui.quantum_beam_emitter_hint",
                        "Energy, focus, particle and frequency are this block's own"),
                    pe$panelWidth() - 8),
                PE_COLOR_DIM);
            if (beamFields != null) {
                for (GuiTextField field : beamFields) {
                    if (field != null) field.drawTextBox();
                }
            }
            // No "switched off" line on this pane: the row's own switch below the pane already says which state it is in,
            // and the hint line above the fields would have to grow a second sentence to repeat it.
        }

        /**
         * <b>Role 32's pane:</b> the one frequency it listens on. A hint line, the field, and the range under it; the
         * reception itself belongs to the observer's port and shows up at the machine the port stands in, not here.
         */
        private void pe$drawQuantumObserverPane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            if (!pe$isRegistered(role)) return;
            pe$drawBodyLine(
                0,
                fontRendererObj.trimStringToWidth(
                    lang("pe.gt.hatch.gui.quantum_beam_observer_hint", "The observer has one parameter: its frequency"),
                    pe$panelWidth() - 8),
                PE_COLOR_DIM);
            pe$drawBeamLabel(PE_OBSERVER_FIELD_ROW, "pe.gt.hatch.gui.quantum_beam_observer_frequency", "Observed frequency");
            pe$drawBodyLine(
                PE_OBSERVER_FIELD_ROW + 1,
                lang("pe.gt.hatch.gui.quantum_beam_observer_frequency_range", "Type 1 to 64, then press Enter"),
                PE_COLOR_DIM);
            if (observerField != null) observerField.drawTextBox();
        }

        /** One of role 31's three labels, on the body line of the field it belongs to. */
        private void pe$drawBeamLabel(int slot, String key, String fallback) {
            fontRendererObj.drawString(lang(key, fallback), pe$panelLeft() + 4, pe$bodyLineTop(slot), PE_COLOR_TEXT);
        }

        /** One of role 31's three numbers as its field shows it, in {@link #PE_BEAM_FIELD_IDS} order. */
        private String pe$beamText(int slot) {
            switch (PE_BEAM_FIELD_IDS[slot]) {
                case MTEHatchProjectEBase.PE_BEAM_FIELD_FOCUS:
                    return Integer.toString(beamFocus);
                case MTEHatchProjectEBase.PE_BEAM_FIELD_FREQUENCY:
                    return Integer.toString(beamFrequency);
                default:
                    return Integer.toString(beamEnergy);
            }
        }

        /** The particle selector's label: the key's word for the selected particle, never a local guess. */
        private String pe$particleLabel() {
            return lang("pe.gt.hatch.gui.quantum_beam_particle", "Source particle") + ": "
                + lang(pe$particleKey(beamParticle), "Electron");
        }

        /** The language key of one selector state; an id this build does not know answers the electron. */
        private static String pe$particleKey(int selector) {
            switch (selector) {
                case 1:
                    return "pe.gt.hatch.gui.quantum_beam_particle_neutron";
                case 2:
                    return "pe.gt.hatch.gui.quantum_beam_particle_proton";
                case 3:
                    return "pe.gt.hatch.gui.quantum_beam_particle_alpha";
                default:
                    return "pe.gt.hatch.gui.quantum_beam_particle_electron";
            }
        }

        /** The photon override's label, from the two keys the pair already had. */
        private String pe$photonLabel() {
            return lang(
                beamPhoton ? "pe.gt.hatch.gui.quantum_beam_photon_on" : "pe.gt.hatch.gui.quantum_beam_photon_off",
                beamPhoton ? "Particle: photon" : "Particle: electron");
        }

        /** Which of role 31's three fields has the keyboard, or {@code -1} while none does. */
        private int pe$beamFocusSlot() {
            if (pe$pane() != PE_PANE_QUANTUM_EMITTER || beamFields == null) return -1;
            for (int i = 0; i < beamFields.length; i++) {
                if (beamFields[i] != null && beamFields[i].isFocused()) return i;
            }
            return -1;
        }

        /** Whether one of role 31's fields is being typed into; the gate both halves of {@code keyTyped} read. */
        private boolean pe$hasBeamFocus() {
            return pe$beamFocusSlot() >= 0;
        }

        /** Whether role 32's field is being typed into. */
        private boolean pe$hasObserverFocus() {
            return pe$pane() == PE_PANE_QUANTUM_OBSERVER && observerField != null && observerField.isFocused();
        }

        /** The slot of role 31's field under the cursor, or {@code -1}; every other pane owns none. */
        private int pe$beamFieldAt(int mouseX, int mouseY) {
            if (pe$pane() != PE_PANE_QUANTUM_EMITTER || beamFields == null) return -1;
            for (int i = 0; i < beamFields.length; i++) {
                final GuiTextField field = beamFields[i];
                if (field == null) continue;
                if (mouseX >= field.xPosition && mouseX < field.xPosition + field.width && mouseY >= field.yPosition
                    && mouseY < field.yPosition + field.height) {
                    return i;
                }
            }
            return -1;
        }

        /** Role 32's field hit box. */
        private boolean pe$insideObserverField(int mouseX, int mouseY) {
            if (pe$pane() != PE_PANE_QUANTUM_OBSERVER || observerField == null) return false;
            return mouseX >= observerField.xPosition && mouseX < observerField.xPosition + observerField.width
                && mouseY >= observerField.yPosition && mouseY < observerField.yPosition + observerField.height;
        }

        /**
         * Enter on one of role 31's three fields: the text leaves as a number and the field is released. The client neither
         * clamps nor corrects - the block owns the range ({@code MTEHatchProjectEBase#pe$setBeamEnergy} and its siblings)
         * and answers with a fresh panel - so the only question decided here is whether the text is a number at all.
         */
        private void pe$submitBeamField(int slot) {
            final GuiTextField field = beamFields == null || slot < 0 || slot >= beamFields.length ? null : beamFields[slot];
            if (field == null) return;
            final String text = field.getText() == null ? "" : field.getText().trim();
            field.setFocused(false);
            if (text.isEmpty()) {
                field.setText(pe$beamText(slot));
                return;
            }
            final int value;
            try {
                value = Integer.parseInt(text);
            } catch (NumberFormatException notANumber) {
                field.setText(pe$beamText(slot));
                return;
            }
            // The typed text stays until the answer arrives: the packet replaces it with the block's clamped value, so a
            // number above the ceiling is corrected by the server and never by this side.
            PEGTHatchNetwork.sendBeamParameter(
                tileX,
                tileY,
                tileZ,
                HatchRole.QUANTUM_BEAM_EMITTER.ordinal(),
                PE_BEAM_FIELD_IDS[slot],
                value);
        }

        /** Role 32's half of {@link #pe$submitBeamField}; the same three outcomes, one parameter. */
        private void pe$submitObserverFrequency() {
            if (observerField == null) return;
            final String text = observerField.getText() == null ? "" : observerField.getText().trim();
            observerField.setFocused(false);
            if (text.isEmpty()) {
                observerField.setText(Integer.toString(beamObserverFrequency));
                return;
            }
            final int value;
            try {
                value = Integer.parseInt(text);
            } catch (NumberFormatException notANumber) {
                observerField.setText(Integer.toString(beamObserverFrequency));
                return;
            }
            PEGTHatchNetwork.sendBeamParameter(
                tileX,
                tileY,
                tileZ,
                HatchRole.QUANTUM_BEAM_OBSERVER.ordinal(),
                MTEHatchProjectEBase.PE_BEAM_FIELD_OBSERVER_FREQUENCY,
                value);
        }

        /**
         * Replaces what the number fields show with the numbers a re-pushed open packet carried, leaving the one the player
         * is typing in alone - exactly the rule {@code pe$updateState} applies to role 18's field. Also refreshes the two
         * override labels, because those are the only pane controls whose text <em>is</em> the state.
         */
        private void refreshBeamFields() {
            if (beamFields != null && beamFields.length == PE_BEAM_FIELD_SLOTS) {
                for (int i = 0; i < PE_BEAM_FIELD_SLOTS; i++) {
                    if (beamFields[i] != null && !beamFields[i].isFocused()) beamFields[i].setText(pe$beamText(i));
                }
            }
            if (observerField != null && !observerField.isFocused()) {
                observerField.setText(Integer.toString(beamObserverFrequency));
            }
            refreshLabels();
        }

        /** The field's focus test, used by both halves of {@code keyTyped} and {@code mouseClicked}. */
        private boolean pe$hasSpectralFocus() {
            return pe$pane() == PE_PANE_NOTES && spectralField != null && spectralField.isFocused();
        }

        /** The exponent field's own hit box; that pane owns no field for any other role. */
        private boolean pe$insideSpectralField(int mouseX, int mouseY) {
            if (pe$pane() != PE_PANE_NOTES || spectralField == null) return false;
            return mouseX >= spectralField.xPosition && mouseX < spectralField.xPosition + spectralField.width
                && mouseY >= spectralField.yPosition && mouseY < spectralField.yPosition + spectralField.height;
        }

        /** Role 23's ceiling field exists on exactly one pane, and only for a registered row. */
        private boolean pe$hasParallelField(HatchRole role) {
            return role == HatchRole.BOUNDLESS_HARMONY && pe$isRegistered(role);
        }

        /** That field's focus test, used by both halves of {@code keyTyped} and {@code mouseClicked}. */
        private boolean pe$hasParallelFocus() {
            return pe$pane() == PE_PANE_NOTES && parallelField != null && parallelField.isFocused();
        }

        /** That field's hit box; the notes pane owns it for role 23 alone. */
        private boolean pe$insideParallelField(int mouseX, int mouseY) {
            if (pe$pane() != PE_PANE_NOTES || parallelField == null) return false;
            return mouseX >= parallelField.xPosition && mouseX < parallelField.xPosition + parallelField.width
                && mouseY >= parallelField.yPosition && mouseY < parallelField.yPosition + parallelField.height;
        }

        /**
         * Role 23's three numbers, printed under the field that edits the first of them: <b>the ceiling the player set, what
         * the star arrays alone allow, and what the machine actually runs</b>.
         *
         * <p><b>Why all three, when one of them is a setting.</b> The ceiling is a cap and not a promise, so a machine that
         * keeps one parallel out of two million has to say so right here - a cap whose effect is invisible is
         * indistinguishable from a broken machine, and "why is my eye of harmony running a single parallel" is the exact
         * question this line answers. The middle number is the one the client cannot compute: the arrays belong to the eye
         * of harmony and only the server's recipe check sees them, so it arrives through the block
         * ({@link MTEHatchProjectEBase#pe$harmonyRawExponent()}). "Not measured" means no check has run on this save yet, and
         * the right hand number then falls back to what the ceiling alone promises.</p>
         *
         * <p>All three are decimal with thousands separators: {@code 2^21} is how the code thinks and not how a player reads
         * a number, and one window showing both forms is how a "1" and a "2,097,152" get mistaken for each other.</p>
         *
         * <p>{@code row} is the first body row the note text left free ({@link #pe$noteRow}): the label rides the field's
         * own line, and the two numbers sit on the fourth and fifth rows under it - the same offsets they always had, now
         * counted from a row that moves with the text.</p>
         */
        private void pe$drawParallelCeiling(int row) {
            final int cap = pe$harmonyParallel();
            final int raw = pe$harmonyRawExponent();
            final boolean measured = raw != MTEHatchProjectEBase.PE_HARMONY_RAW_UNKNOWN;
            fontRendererObj.drawString(
                lang("pe.gt.hatch.gui.harmony_parallel_label", "Ceiling"),
                pe$panelLeft() + 4,
                pe$bodyLineTop(row + PE_PARALLEL_FIELD_ROW),
                PE_COLOR_TEXT);
            pe$drawBodyLine(
                row + 4,
                StatCollector.translateToLocalFormatted(
                    "pe.gt.hatch.gui.harmony_parallel_line",
                    measured ? PeAstralOverflow.formatParallel(PeAstralOverflow.parallelForExponent(raw))
                        : lang("pe.gt.hatch.gui.harmony_parallel_unknown", "not measured"),
                    PeAstralOverflow.formatParallel(
                        measured ? PeAstralOverflow.effectiveParallel(raw, cap) : PeAstralOverflow.effectiveParallel(cap))),
                PE_COLOR_TEXT);
            // The hint is the one sentence here that does not fit a panel line in Chinese: it runs from the ceiling
            // rule to "raise it to use the arrays" and used to print straight through the frame. Folded, it is the last
            // thing this block draws, so its extra row lands under the buttons and moves nothing.
            pe$drawWrappedRow(
                row + 5,
                lang(
                    "pe.gt.hatch.gui.harmony_parallel_hint",
                    "The ceiling is the exact parallel count, and EU is billed on it; default 1 = one parallel, raise it to use the arrays"),
                PE_COLOR_DIM);
            if (parallelField != null) {
                // Unfocused means the block's number, the rule role 27's field follows for the same reason: the block answers a
                // submit with a description packet, so this is what turns a typed "0" or "999999999999" into the value the
                // block actually stored - the client never echoes a number back to itself.
                if (!parallelField.isFocused()) {
                    final String text = pe$parallelText();
                    if (!text.equals(parallelField.getText())) parallelField.setText(text);
                }
                parallelField.drawTextBox();
            }
        }

        /** The block's ceiling as the field shows it: the number bare, because this text is also what the player types. */
        private String pe$parallelText() {
            return Integer.toString(pe$harmonyParallel());
        }

        /**
         * The ceiling as the block holds it, or its default while this side cannot see the tile - the same fallback
         * {@code pe$spectralMilli} uses, and for the same reason: a chunk that is not loaded here is not a block without a
         * ceiling.
         */
        private int pe$harmonyParallel() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? MTEHatchProjectEBase.PE_HARMONY_PARALLEL_DEFAULT : block.pe$harmonyParallel();
        }

        /** What the star arrays alone allow, or {@link MTEHatchProjectEBase#PE_HARMONY_RAW_UNKNOWN} if nothing measured it. */
        private int pe$harmonyRawExponent() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? MTEHatchProjectEBase.PE_HARMONY_RAW_UNKNOWN : block.pe$harmonyRawExponent();
        }

        /**
         * Enter on role 23's ceiling field: the text leaves as the number it spells and the field is released. The client
         * neither clamps nor bounds it - the block owns both ({@link MTEHatchProjectEBase#PE_OP_HARMONY_PARALLEL} applies
         * {@code PeAstralOverflow.clampParallel}) - so the only question decided here is what the text means.
         *
         * <p>Empty text and a text that is not a number are abandoned rather than sent, and both put the block's ceiling
         * back: the two outcomes {@code pe$submitDebugComputation} and {@code pe$submitSpectralExponent} have. A number
         * outside the range is <em>not</em> abandoned - it goes to the block, which answers with the clamped value, so "0"
         * and "-5" become the 1 the block stores instead of a field that silently refuses what was typed.</p>
         */
        private void pe$submitHarmonyParallel() {
            if (parallelField == null) return;
            final String text = parallelField.getText() == null ? "" : parallelField.getText().trim();
            parallelField.setFocused(false);
            if (text.isEmpty()) {
                parallelField.setText(pe$parallelText());
                return;
            }
            final int cap;
            try {
                cap = Integer.parseInt(text);
            } catch (NumberFormatException notANumber) {
                parallelField.setText(pe$parallelText());
                return;
            }
            // The typed text stays until the description packet arrives with the clamped value, so an out of range number is
            // corrected by the block and never by this side.
            PEGTHatchNetwork.sendOp(
                tileX,
                tileY,
                tileZ,
                HatchRole.BOUNDLESS_HARMONY.ordinal(),
                MTEHatchProjectEBase.PE_OP_HARMONY_PARALLEL,
                cap);
        }

        /**
         * The block this panel belongs to, as the client has it, or null while its chunk is not loaded here.
         *
         * <p>Role 27's exponent is read off the tile and not out of the open packet: it is a parameter of the block
         * ({@code MTEHatchProjectEBase#NBT_SPECTRAL_EXPONENT}), the open packet has no field for it, and the description packet
         * is what puts it on this copy of the tile ({@code onDescriptionPacket}). The pane therefore prints what the block
         * holds, and an edit is answered by a fresh description packet instead of a re-pushed open packet.</p>
         *
         * <p>The lookup itself is {@code PEGTHatchGuiHandler.host}, the same path the network side resolves a packet's block
         * through: GT's tile is a {@code BaseMetaTileEntity} implementing {@code IGregTechTileEntity}, and the MTE hangs off
         * {@code getMetaTileEntity()} - so a second hand written conversion here would be a second place for that rule to
         * drift, and {@code instanceof MTEHatchProjectEBase} on the tile itself would never be true.</p>
         */
        /** The open block's tier token ({@code dark_matter} ...), or an empty string while this side cannot see it. */
        private String pe$roleBlockToken() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? "" : block.pe$loreBlock();
        }

        private MTEHatchProjectEBase pe$block() {
            return PEGTHatchGuiHandler.host(Minecraft.getMinecraft().theWorld, tileX, tileY, tileZ);
        }

        private String pe$atomText() {
            return String.format(Locale.ROOT, "%d.%03d", atomMultiplier / 1000, atomMultiplier % 1000);
        }

        private static String pe$atomHint() {
            return lang("pe.gt.hatch.gui.atom_multiplier_hint", "Type 1.000 to 1.500 and press Enter. Default: 1.500.");
        }

        private void pe$submitAtomMultiplier() {
            final int milli = pe$spectralMilliOf(atomField.getText().trim());
            atomField.setFocused(false);
            atomField.setText(pe$atomText());
            if (milli >= 0 && milli != atomMultiplier) {
                PEGTHatchNetwork.sendOp(tileX, tileY, tileZ, HatchRole.ATOM_SPECTRAL.ordinal(),
                    MTEHatchProjectEBase.PE_OP_ATOM_MULTIPLIER, milli);
            }
        }

        /** Role 27's exponent in milli-units: the block's own, or its default while this side cannot see the tile. */
        private int pe$spectralMilli() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? MTEHatchProjectEBase.PE_SPECTRAL_EXPONENT_DEFAULT : block.pe$spectralExponent();
        }

        /**
         * That number as the pane and the field write it: {@code 1250} is "1.25", {@code 500} is "0.50", {@code 1500} is
         * "1.50". Integer arithmetic only - {@link #pe$spectralMilliOf} inverts this exactly, so a value that goes out as
         * text comes back as the same milli-units, and no {@code double} is involved on either side.
         */
        private String pe$spectralText() {
            final int milli = pe$spectralMilli();
            final int fraction = (milli % 1000) / 10;
            return Integer.toString(milli / 1000) + "." + (fraction < 10 ? "0" : "") + Integer.toString(fraction);
        }

        /**
         * Enter on role 27's field: the text leaves as milli-units and the field is released. The client neither snaps nor
         * clamps - the block owns both ({@link MTEHatchProjectEBase#PE_OP_SPECTRAL_EXPONENT} applies
         * {@code PeHatchArithmetic.snapExponent}) - so the only question decided here is what the text means.
         *
         * <p>Empty text is ignored rather than sent, and a text that is not a number this field accepts is abandoned; both put
         * the block's own exponent back, the two outcomes {@code PEGTHatchPatternGui.pe$submitStock} and
         * {@code pe$submitDebugComputation} have.</p>
         */
        private void pe$submitSpectralExponent() {
            if (spectralField == null) return;
            final String text = spectralField.getText() == null ? "" : spectralField.getText().trim();
            spectralField.setFocused(false);
            if (text.isEmpty()) {
                spectralField.setText(pe$spectralText());
                return;
            }
            final int milli = pe$spectralMilliOf(text);
            if (milli < 0) {
                spectralField.setText(pe$spectralText());
                return;
            }
            // The typed text stays until the description packet arrives with the snapped value, so "1.33" is corrected by the
            // block (to 1350) and never by this side.
            PEGTHatchNetwork.sendOp(
                tileX,
                tileY,
                tileZ,
                HatchRole.SPECTRAL_DECOMPOSITION.ordinal(),
                MTEHatchProjectEBase.PE_OP_SPECTRAL_EXPONENT,
                milli);
        }

        /**
         * The decimal text of role 27's field as milli-units, <b>parsed as text and never through a floating point parser</b>:
         * the exponent reaches the formula as an integer and the whole chain stays integers, so a floating point parser would
         * break that promise and would also smuggle in values off the 0.05 grid ("1.305" is not a legal exponent).
         *
         * <p>One optional fraction of at most three digits, each digit a milli-unit digit of the result:
         * {@code milli = whole * 1000 + fraction padded to three places}. So "1" is 1000, "1.5" is 1500, "1.25" is 1250,
         * "0.5" is 500 - the four forms the panel documents.</p>
         *
         * @return the milli-unit figure, or -1 when the text is not a number this rule accepts
         */
        private static int pe$spectralMilliOf(String text) {
            final int dot = text.indexOf('.');
            final String whole = dot < 0 ? text : text.substring(0, dot);
            final String fraction = dot < 0 ? "" : text.substring(dot + 1);
            if (whole.isEmpty() && fraction.isEmpty()) return -1;
            if (whole.length() > 4 || fraction.length() > 3) return -1;
            if (!pe$digits(whole) || !pe$digits(fraction)) return -1;
            int units = 0;
            for (int i = 0; i < whole.length(); i++) units = units * 10 + (whole.charAt(i) - '0');
            int thousandths = 0;
            for (int i = 0; i < fraction.length(); i++) thousandths = thousandths * 10 + (fraction.charAt(i) - '0');
            for (int i = fraction.length(); i < 3; i++) thousandths *= 10;
            return units * 1000 + thousandths;
        }

        /** Whether every character is an ASCII digit; an empty string counts as digits, i.e. as "0". */
        private static boolean pe$digits(String text) {
            for (int i = 0; i < text.length(); i++) {
                final char c = text.charAt(i);
                if (c < '0' || c > '9') return false;
            }
            return true;
        }

        /**
         * Role 19's read-only pane: what the row does, which of the two switches decides whether it does it, and how a
         * batch is timed.
         *
         * <p><b>Deliberately not a parameter editor.</b> The parallel ceiling is not a number the player chooses - it is
         * the {@code int} ceiling, narrowed by whatever the machine can actually pay for - so the only things worth
         * saying are "the row is on" and "which EU source is configured". Both come from the open packet's role masks
         * plus the local config, i.e. nothing here asks the server for an answer it already has.</p>
         *
         * <p><b>Rows are accumulated, never hard-coded.</b> Three of these sentences do not fit one panel line in
         * Chinese - the body, the host line and the batch-duration line all ran past the frame when each was pinned to a
         * fixed index - so the pane keeps a row cursor ({@link #pe$drawWrappedRow}) and every line follows the one above
         * it, folded to the pane's content width. The one blank row in front of the collapse rule is kept explicit.</p>
         */
        private void pe$drawInfiniteParallelPane() {
            pe$drawRoleHeader(pe$selectedRole());
            int row = pe$drawWrappedRow(
                0,
                lang("pe.gt.hatch.gui.parallel_body", PE_PARALLEL_BODY_FALLBACK),
                PE_COLOR_TEXT);
            if (!GTHatchConfig.enabled()) {
                pe$drawWrappedRow(row, lang("pe.gt.hatch.gui.parallel_off", PE_PARALLEL_OFF_FALLBACK), PE_COLOR_WARN);
                return;
            }
            // One answer: the host's own EU buffer. There is no wallet switch here, because the only other wallet
            // (the wireless network) cannot raise the ceiling - see docs/super_hatch_status.md section 4.
            row = pe$drawWrappedRow(
                row,
                lang("pe.gt.hatch.gui.parallel_host", PE_PARALLEL_HOST_FALLBACK),
                PE_COLOR_GOOD);
            final int target = GTHatchConfig.bigParallelTargetDuration();
            row = pe$drawWrappedRow(
                row,
                target <= 0 ? lang("pe.gt.hatch.gui.parallel_throughput", PE_PARALLEL_THROUGHPUT_FALLBACK)
                    : StatCollector.translateToLocalFormatted("pe.gt.hatch.gui.parallel_target", Integer.valueOf(target)),
                PE_COLOR_DIM);
            // The two collapse rows answer different questions, which is why this line and the one below it read different
            // roles - and why this line has three states rather than two. Its order follows the settlement, not the ordinals:
            // all three readers treat row 21 as the superior one (PeBigRecipeHelper:35-36 answers certain() before it ever
            // asks row 20, PeGtBigParallelMixin:131-132 prefers certainHost over collapseHost, and PeGtQftExactMixin:34-35
            // returns as soon as row 21 is present), so a machine carrying both rows really runs "everything drops" and the
            // line has to say that - row 20's exact expectation would describe a rule the machine is not using. Row 21 alone
            // is the pan-galactic case since this version (row 20 moved to the red matter block), row 20 alone is the red
            // matter case, and with neither row on nothing is collapsed, so the roll stays GregTech's own.
            final String collapseLine;
            final int collapseColor;
            if (pe$isOn(HatchRole.MULTIVERSE_COLLAPSE)) {
                collapseLine = lang("pe.gt.hatch.gui.multiverse_collapse_body", PE_CERTAIN_ON_FALLBACK);
                collapseColor = PE_COLOR_GOOD;
            } else if (pe$isOn(HatchRole.PROBABILITY_COLLAPSE)) {
                collapseLine = lang("pe.gt.hatch.gui.collapse_body", PE_COLLAPSE_ON_FALLBACK);
                collapseColor = PE_COLOR_GOOD;
            } else {
                collapseLine = lang("pe.gt.hatch.gui.collapse_off", PE_COLLAPSE_OFF_FALLBACK);
                collapseColor = PE_COLOR_DIM;
            }
            row = pe$drawWrappedRow(row + 1, collapseLine, collapseColor);
            // The one state a player reads as "broken": a collapsible recipe whose affordable parallel count rounds to
            // zero stops the machine with pe_collapse_need_parallel. The pane cannot name the recipe (it has no recipe),
            // so it states the rule instead - "whole units or nothing" - which is what turns that message from a fault
            // into an instruction. Unlike the line above, this note is role 20's alone: the integral batch is the
            // exact-expectation rule and row 21 has no counterpart to it - nothing is rounded there, every output drops.
            if (pe$isOn(HatchRole.PROBABILITY_COLLAPSE)) {
                row = pe$drawWrappedRow(
                    row,
                    lang("pe.gt.hatch.gui.parallel_exact_note", PE_PARALLEL_EXACT_NOTE_FALLBACK),
                    PE_COLOR_DIM);
            }
            pe$drawRoleLore(row, 0);
        }

        /**
         * Role 29's pane: which tables the host offers, which of them the host occupies, and which one this block has
         * cloned - plus the two cycle controls under them.
         *
         * <p>Every value is read off the tile ({@link #pe$block()}) and none out of the open packet. The claim and the
         * conflict flag are block state ({@code NBT_SECOND_SELF_*}), and the host's list cannot be computed on this side at
         * all - a controller reference does not exist on a client - so all of it arrives by description packet. A click is
         * therefore answered by a fresh packet instead of a label patched here, which is also why the list and the red mark
         * are read from the same copy of the tile: a list from one packet next to a host name from another would paint the
         * wrong entry.</p>
         *
         * <p><b>Rows are accumulated, never hard-coded.</b> The pane numbers its rows through
         * {@link #pe$secondSelfTitleRow}, {@link #pe$secondSelfListRow}, {@link #pe$secondSelfActiveRow} and
         * {@link #pe$secondSelfConflictRow}, and the button row follows the last of them
         * ({@link #pe$secondSelfButtonTop}), so a line added or dropped here moves the controls with it. The conflict row is
         * reserved even while it prints nothing, which is what keeps the buttons from moving under the cursor between two
         * description packets.</p>
         *
         * <p>Vertical budget: the flavour row is the header's own line (it is above {@code bodyTop()}), so the rows below it
         * keep their old distance and the buttons still land on {@code bodyTop() + 60}, the row role 27's order button uses
         * on the shortest window this panel is built for (240 tall, switch at {@code height - 72}), where they end 20
         * pixels clear of it.</p>
         */
        private void pe$drawSecondSelfPane() {
            pe$drawRoleHeader(pe$selectedRole());
            pe$drawBodyLine(0, lang("pe.gt.hatch.gui.second_self_pick", "Click an available mode to claim it"), PE_COLOR_DIM);
            pe$drawSecondSelfActiveLine();
            if (pe$secondSelfTables().isEmpty()) {
                pe$drawBodyLine(3, lang("pe.gt.hatch.gui.second_self_host_unformed", "No formed host"), PE_COLOR_WARN);
                return;
            }
            if (pe$secondSelfConflict()) {
                pe$drawBodyLine(2, lang("pe.gt.hatch.gui.second_self_conflict", "Claim conflicts with another holder"),
                    PE_COLOR_WARN);
            } else {
                pe$drawBodyLine(2, (secondSelfPage + 1) + " / " + pe$secondSelfPages(), PE_COLOR_DIM);
            }
            pe$drawSecondSelfTables(pe$secondSelfTables());
        }


        /** Body-line index of the pane's title. */
        private int pe$secondSelfTitleRow() {
            return 0;
        }

        /** First body line of the clonable list; it uses {@link #PE_SECOND_SELF_LIST_LINES} lines. */
        private int pe$secondSelfListRow() {
            return 3;
        }

        /** The line that prints the table this block has cloned. */
        private int pe$secondSelfActiveRow() {
            return 1;
        }

        /** The conflict line's slot, reserved whether or not it prints, so the button row never moves. */
        private int pe$secondSelfConflictRow() {
            return pe$secondSelfActiveRow() + 1;
        }

        /** The two cycle buttons' y: one body line under the last row the pane can print. */
        private int pe$secondSelfButtonTop() {
            return pe$panelBottom() - 76;
        }

        /** The tables the host offers as the last description packet carried them; empty while it carried none. */
        private List<String> pe$secondSelfTables() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? Collections.<String>emptyList() : block.pe$secondSelfCloneNames();
        }

        /**
         * The tables the two cycle buttons can reach: the host's list minus the one it is switched to, i.e. the entries
         * the pane prints in the normal colour. Empty while there is nothing to step to - and that emptiness, not the
         * length of the host's own list, is what decides whether the buttons exist at all.
         */
        private List<String> pe$secondSelfClonable() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? Collections.<String>emptyList() : block.pe$secondSelfClonableNames();
        }

        /** The table the host occupies, see {@code MTEHatchProjectEBase#NBT_SECOND_SELF_HOST_MAP}. */
        private String pe$secondSelfHostMapName() {
            final MTEHatchProjectEBase block = pe$block();
            final String name = block == null ? null : block.pe$secondSelfHostMapName();
            return name == null ? "" : name.trim();
        }

        /**
         * Paints the label and then the host's table names, the one the host occupies in
         * {@code EnumChatFormatting.RED}'s colour - {@link #PE_COLOR_WARN}, {@code 0xFF5555}: that is the message "this
         * one cannot be cloned", and it is the same entry the cycle buttons skip.
         *
         * <p><b>Filled by measurement, not by a count per line.</b> A name is placed only while it fits the panel's width;
         * the first one that does not starts the next line, and the first one that fits on neither line ends the list with
         * an ellipsis. A fixed "N per line" would let one long unlocalized name cross the panel edge. A single name wider
         * than the whole line is cut with an ellipsis, because a shortened key is better than text outside the panel.</p>
         */
        private int pe$secondSelfRows() {
            return Math.max(1, (pe$secondSelfButtonTop() - pe$bodyLineTop(3) - 4) / 14);
        }

        private int pe$secondSelfPages() {
            return Math.max(1, (pe$secondSelfTables().size() + pe$secondSelfRows() - 1) / pe$secondSelfRows());
        }

        private boolean pe$clickSecondSelfRow(int x, int y, int button) {
            if (pe$pane() != PE_PANE_SECOND_SELF || !pe$isRegistered(HatchRole.SECOND_SELF_STACK)
                || x < pe$panelLeft() + 4 || x >= pe$panelRight() - 4
                || y < pe$bodyLineTop(3) || y >= pe$bodyLineTop(3) + pe$secondSelfRows() * 14) return false;
            final int row = secondSelfPage * pe$secondSelfRows() + (y - pe$bodyLineTop(3)) / 14;
            final List<String> tables = pe$secondSelfTables();
            if (button == 0 && row < tables.size()) {
                final String name = tables.get(row);
                final MTEHatchProjectEBase block = pe$block();
                if (!name.equals(pe$secondSelfHostMapName()) && block != null
                    && !block.pe$secondSelfOccupiedNames().contains(name)) {
                    PEGTHatchNetwork.sendSecondSelf(tileX, tileY, tileZ, name);
                }
            }
            return true;
        }

        private void pe$drawSecondSelfTables(List<String> tables) {
            secondSelfPage = Math.max(0, Math.min(secondSelfPage, pe$secondSelfPages() - 1));
            final MTEHatchProjectEBase block = pe$block();
            final List<String> occupied = block == null ? Collections.<String>emptyList()
                : block.pe$secondSelfOccupiedNames();
            final int from = secondSelfPage * pe$secondSelfRows();
            for (int i = from; i < Math.min(tables.size(), from + pe$secondSelfRows()); i++) {
                final String name = tables.get(i);
                final boolean host = name.equals(pe$secondSelfHostMapName());
                final boolean taken = occupied.contains(name);
                final boolean mine = name.equals(pe$secondSelfMapName());
                final String state = host ? lang("pe.gt.hatch.gui.second_self_host", "Host")
                    : taken ? lang("pe.gt.hatch.gui.second_self_taken", "Occupied")
                    : mine ? lang("pe.gt.hatch.gui.second_self_selected", "Selected")
                    : lang("pe.gt.hatch.gui.second_self_free", "Available");
                final String translated = StatCollector.translateToLocal(name);
                final String text = "[" + state + "] " + translated;
                final int y = pe$bodyLineTop(3) + (i - from) * 14;
                Gui.drawRect(pe$panelLeft() + 3, y - 1, pe$panelRight() - 3, y + 12, 0x55333333);
                fontRendererObj.drawString(fontRendererObj.trimStringToWidth(text, pe$panelWidth() - 12),
                    pe$panelLeft() + 6, y, host || taken ? PE_COLOR_WARN : mine ? PE_COLOR_GOOD : PE_COLOR_TEXT);
            }
        }


        /**
         * "current: name" - the one row that says what this block serves now, so the pane never prints that state twice.
         * The value is painted red while it is the table the host occupies (a save written before the host changed its
         * mode lands here), which is how the player sees that this claim cannot serve anything.
         */
        private void pe$drawSecondSelfActiveLine() {
            final String current = pe$secondSelfMapName();
            final String hostMap = pe$secondSelfHostMapName();
            final boolean occupied = !current.isEmpty() && current.equals(hostMap);
            final String label = lang("pe.gt.hatch.gui.second_self_active_label", "Active:");
            final String value = current.isEmpty() ? lang("pe.gt.hatch.gui.second_self_active_none", "none")
                : StatCollector.translateToLocal(current);
            final int x = pe$panelLeft() + 4;
            final int y = pe$bodyTop() + pe$secondSelfActiveRow() * 12;
            fontRendererObj.drawString(label, x, y, PE_COLOR_DIM);
            fontRendererObj.drawString(
                fontRendererObj.trimStringToWidth(value,
                    Math.max(0, pe$panelWidth() - fontRendererObj.getStringWidth(label) - 12)),
                x + fontRendererObj.getStringWidth(label) + 3,
                y,
                occupied ? PE_COLOR_WARN : current.isEmpty() ? PE_COLOR_DIM : PE_COLOR_TEXT);
        }

        /** The table this block has cloned as this side sees it: empty while it is out of view or has claimed nothing. */
        private String pe$secondSelfMapName() {
            final MTEHatchProjectEBase block = pe$block();
            final String name = block == null ? null : block.pe$secondSelfMapName();
            return name == null ? "" : name.trim();
        }

        private boolean pe$secondSelfConflict() {
            final MTEHatchProjectEBase block = pe$block();
            return block != null && block.pe$secondSelfConflict();
        }

        /**
         * The star crushing row's status line, or the empty string while the block has told this side nothing: "stone 12
         * 65 -3, queued 4, no meteor offering in the bus". A frozen copy of {@code PeStarCrushing#pe$statusOf} that the
         * description packet already carried ({@code MTEHatchProjectEBase#NBT_STAR_STATUS}), so this is one field read
         * per frame and never a request - a block that has never been described this side holds "" and prints no row.
         */
        private String pe$starStatus() {
            try {
                final MTEHatchProjectEBase block = pe$block();
                if (block == null) return "";
                final String line = block.pe$starStatusOf();
                return line == null ? "" : line;
            } catch (Throwable t) {
                PEDiagnostics.note("PEGTHatchClient.pe$starStatus", t);
                return "";
            }
        }

        /**
         * That line on one body row, cut to the pane with {@code FontRenderer#trimStringToWidth} - the helper every other
         * trimmed label of this screen uses - because it is plain text the block built and no language entry exists for
         * it. Nothing is drawn for an empty line, so an unbound row keeps the pane it had.
         */
        private void pe$drawStarStatusLine(int index) {
            final String line = pe$starStatus();
            if (line.isEmpty()) return;
            pe$drawBodyLine(index, fontRendererObj.trimStringToWidth(line, pe$noteWidth()), PE_COLOR_WARN);
        }

        /** The block's last refusal as a language key, or the empty string while it has nothing to explain. */
        private String pe$statusKey() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? "" : block.pe$statusKey();
        }

        /**
         * One step of role 28's map. The direction is everything this side sends: the list of maps the siblings may
         * still offer is the server's ({@code PeBigParallel.pe$siblings}), so the neighbour is picked there and the
         * answer arrives as a description packet.
         */

        /**
         * Role 27's order as this side sees it: the block's own, or the default while its chunk is not loaded here - the
         * default is a real order, so a row that cannot see the tile still names one of the two instead of nothing.
         */
        private int pe$spectralOrder() {
            final MTEHatchProjectEBase block = pe$block();
            return block == null ? MTEHatchProjectEBase.PE_SPECTRAL_PARALLEL_FIRST : block.pe$spectralOrder();
        }

        /** The order row's label: what the row is and which of the two orders the block holds right now. */
        private String pe$spectralOrderLabel() {
            return lang("pe.gt.hatch.gui.spectral_order", "Order") + ": " + pe$spectralOrderName(pe$spectralOrder());
        }

        /**
         * The name of one order. A number this build does not know answers with the default order instead of throwing: the
         * figure is read off the block, and one key more to print is no reason to break the pane.
         */
        private static String pe$spectralOrderName(int order) {
            return order == MTEHatchProjectEBase.PE_SPECTRAL_AMPLIFY_FIRST
                ? lang("pe.gt.hatch.gui.spectral_order_amplify_first", "amplify first")
                : lang("pe.gt.hatch.gui.spectral_order_parallel_first", "parallel first");
        }

        /**
          * One step of role 27's order: {@code 0 -> 1 -> 0}. The absolute order travels although the button only steps:
          * the operation is role 27's own ({@code PE_OP_SPECTRAL_ORDER}), so the single int a
          * {@link PEGTHatchNetwork.RoleMessage} carries is unambiguous on the wire.
         */
        private void pe$stepSpectralOrder() {
            final int next = (pe$spectralOrder() + 1) % MTEHatchProjectEBase.PE_SPECTRAL_ORDERS;
            PEGTHatchNetwork.sendOp(
                tileX,
                tileY,
                tileZ,
                HatchRole.SPECTRAL_DECOMPOSITION.ordinal(),
                // The constant is an int in the block (operations are numbered there), the wire field is a byte; the cast
                // is the one place those two types meet.
                (byte) MTEHatchProjectEBase.PE_OP_SPECTRAL_ORDER,
                next);
        }

        /**
         * 组网那一行自己的窗格：在线状态、怎么填、以及那一行的标签。三行都按面板的内容宽裁一次——{@code drawBodyLine}
         * 不裁剪，而最长的那一句（英文 {@code "Enter 1..32767 and press Enter"}）在 236 的标称面板里放得下，在窄窗口里
         * 会越过面板右边框，与这一屏其它每一条长文本（{@code pe$fitLabel} / {@code pe$fitFlavorName} /
         * {@code pe$drawStarStatusLine}）都裁过的写法保持一致。
         *
         * <p><b>标签只占它自己那一条带。</b>框的位置由 {@link #pe$nyarLabelWidth()} 决定，画的也是按同一个数裁过的
         * 标签，所以"标签"与"框"在任何宽度下都碰不到一起：量宽与落位读的是同一次测量。</p>
         */
        private void pe$drawNyarPane() {
            pe$drawRoleHeader(HatchRole.NYAR_TOUCH_NET);
            pe$drawBodyLine(0, pe$fitNyarLine(nyarActive ? lang("pe.gt.nyar.panel.online", "Network online")
                : lang("pe.gt.nyar.panel.offline", "Network offline"), pe$noteWidth()),
                nyarActive ? PE_COLOR_GOOD : PE_COLOR_DIM);
            pe$drawBodyLine(1, pe$fitNyarLine(lang("pe.gt.nyar.panel.edit", "Enter 1..32767 and press Enter"),
                pe$noteWidth()), PE_COLOR_TEXT);
            pe$drawBodyLine(2, pe$fitNyarLine(pe$nyarLabel(), pe$nyarLabelWidth()), PE_COLOR_TEXT);
        }

        /** 那一行的一段文字裁到给定宽度：与这一屏其它长文本同一条规矩，放得下时原样返回。 */
        private String pe$fitNyarLine(String text, int width) {
            return fontRendererObj.trimStringToWidth(text, Math.max(0, width));
        }

        private void pe$drawPlaceholderPane() {
            final HatchRole role = pe$selectedRole();
            pe$drawRoleHeader(role);
            pe$drawBodyLine(
                0,
                StatCollector.translateToLocal("pe.gt.hatch.gui.placeholder"),
                PE_COLOR_NOTICE);
            pe$drawBodyLine(1, StatCollector.translateToLocal("pe.gt.hatch.gui.placeholder_hint"), PE_COLOR_DIM);
        }

        private void pe$drawRoleHeader(HatchRole role) {
            if (role == null) return;
            final int left = pe$panelLeft() + 4;
            fontRendererObj
                .drawString(role.displayName(pe$roleBlockToken()), left, pe$panelTop() + 4, PE_COLOR_TEXT);
            fontRendererObj.drawString(
                pe$stateText(role),
                left,
                pe$panelTop() + 18,
                pe$isOn(role) ? PE_COLOR_GOOD : pe$isRegistered(role) ? PE_COLOR_NOTICE : PE_COLOR_DIM);
            if (pe$headerHintShown(role)) {
                // The rail cell is a padlock for this role: say what the way in is, before anything else on the pane.
                fontRendererObj.drawString(
                    StatCollector.translateToLocal("pe.gt.hatch.gui.rail_locked"),
                    left,
                    pe$panelTop() + 32,
                    PE_COLOR_NOTICE);
            }
            // The flavour row is the header's last line, and pe$bodyTop counts it in - so no pane has to know whether
            // its role owns one, and no pane's first body line can land on it.
            final String flavor = pe$recipeFlavorName(role);
            if (flavor != null) pe$drawRecipeFlavorRow(left, pe$recipeFlavorTop(), flavor);
        }

        /**
         * Whether the header carries the "enable this role first" line. <b>The one place that decides it</b>: the draw
         * ({@link #pe$drawRoleHeader}) and the reservation ({@link #pe$bodyTop}) both ask here, so the pane can never keep
         * a line the header does not print - which is what an unregistered {@code NYAR_TOUCH_NET} row would otherwise
         * get, since that row's own field is live without a registration bit (the server gates the write on
         * {@code pe$supportsRole} alone, see {@code PEGTHatchNetwork.NyarFreqHandler}).
         */
        private boolean pe$headerHintShown(HatchRole role) {
            return role != null && !pe$reachable(role) && role != HatchRole.NYAR_TOUCH_NET;
        }

        /**
         * Where a role pane's own lines start: one line lower when the header carries the "not enabled" warning, and one
         * more when the header carries a flavour row ({@link #pe$recipeFlavorName}). Everything that hangs off a body
         * line - the harmony and spectral controls, role 29's cycle buttons, both text fields ({@code initGui}) - is
         * derived from here, so growing the header moves the controls instead of dropping them onto the new line.
         */
        private int pe$bodyTop() {
            final HatchRole role = pe$selectedRole();
            final int header = pe$panelTop() + (pe$headerHintShown(role) ? 46 : 34);
            return header + (pe$recipeFlavorName(role) == null ? 0 : PE_BODY_LINE_HEIGHT);
        }

        /** The y of one body line, for the rows that are not a single string (the flavour row draws two passes). */
        private int pe$bodyLineTop(int index) {
            return pe$bodyTop() + index * PE_BODY_LINE_HEIGHT;
        }

        /** One line of a role pane's body; 0 is the line just under the header. */
        private void pe$drawBodyLine(int index, String text, int color) {
            fontRendererObj.drawString(text, pe$panelLeft() + 4, pe$bodyLineTop(index), color);
        }

        // ---------------------------------------------------------------- flavour row

        /**
         * <b>The flavour name of one role, or {@code null} for a role whose pane has no such row.</b> The row is decided by
         * the language file alone: the key is built from the role's own suffix
         * ({@code pe.gt.hatch.role.<suffix>} next to {@code pe.gt.hatch.gui.recipe_flavor.<suffix>}), so adding a name to
         * {@code en_US.lang} and {@code zh_CN.lang} is the whole edit - no case to add here, and no table in the code that
         * can fall behind the two files.
         *
         * <p>This used to be a switch over eleven roles, which is why the fifteen modules named in this version showed no
         * row at all while their keys sat in the language files unread.</p>
         */
        private static String pe$recipeFlavorName(HatchRole role) {
            if (role == null) return null;
            final String suffix = pe$roleSuffix(role);
            if (suffix.isEmpty()) return null;
            final String key = "pe.gt.hatch.gui.recipe_flavor." + suffix;
            final String name = StatCollector.translateToLocal(key);
            return name == null || name.isEmpty() || key.equals(name) ? null : name;
        }

        /** The flavour row's own line: exactly one body line above {@link #pe$bodyTop()}, which counts it in. */
        private int pe$recipeFlavorTop() {
            return pe$bodyTop() - PE_BODY_LINE_HEIGHT;
        }

        /**
         * One flavoured recipe row: the plain label, then the name walked glyph by glyph through the rainbow, with a
         * translucent copy of the name one pixel down and right as its glow.
         *
         * <p><b>The label is one colour and one draw.</b> "Available recipe:" is what the player reads as the fixed word
         * of the row; cycling it would smear the only thing that says what the colours are, and a glow on it would only
         * turn a plain label grey.</p>
         *
         * <p><b>Why blending is managed here.</b> {@code FontRenderer.renderString} publishes the colour itself -
         * {@code GL11.glColor4f(r, g, b, a)}, with {@code a} taken from the colour's top byte and forced to 255 only
         * while those six bits are all zero - so a {@code 0x40RRGGBB} copy really is translucent, but it only <i>shows</i>
         * as translucent while {@code GL_BLEND} is on, and the panel's own background rect has just turned that off. The
         * enable, the blend function and the colour are therefore all put back in the {@code finally} block below: this
         * runs every frame, and a leaked quarter alpha would tint every element drawn after it.</p>
         */
        private void pe$drawRecipeFlavorRow(int x, int y, String name) {
            final String label = lang(PE_FLAVOR_LABEL_KEY, PE_FLAVOR_LABEL_FALLBACK);
            // One clock read for the whole row: the glow copy and the crisp glyphs must not straddle a phase step and
            // print two different hues of the same glyph in one frame.
            final long phase = (System.currentTimeMillis() / PE_FLAVOR_PHASE_MS) % PE_FLAVOR_RAINBOW.length;
            final boolean blended = GL11.glIsEnabled(GL11.GL_BLEND);
            final int blendSrc = GL11.glGetInteger(GL11.GL_BLEND_SRC);
            final int blendDst = GL11.glGetInteger(GL11.GL_BLEND_DST);
            try {
                GL11.glEnable(GL11.GL_BLEND);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                fontRendererObj.drawString(label, x, y, PE_COLOR_BODY);
                final int nameLeft = x + fontRendererObj.getStringWidth(label);
                // The label is never cut - it is the row's anchor, and half of it would read as another word - so only
                // the name is fitted to the room the panel has left. Its content edge is the one pe$moduleLabel already
                // trims against (panelWidth() - 8), less the 2 px that keep the glow copy clear of the frame.
                final String shown = pe$fitFlavorName(name, pe$panelLeft() + pe$panelWidth() - 8 - nameLeft - 2);
                pe$drawFlavorRun(shown, nameLeft + 1, y + 1, phase, PE_FLAVOR_GLOW_ALPHA);
                pe$drawFlavorRun(shown, nameLeft, y, phase, 0xFF);
            } finally {
                GL11.glColor4f(1F, 1F, 1F, 1F);
                GL11.glBlendFunc(blendSrc, blendDst);
                if (!blended) GL11.glDisable(GL11.GL_BLEND);
            }
        }

        /**
         * The name cut to the room left of the panel's content edge, with an ellipsis standing in for what was dropped.
         * A name that already fits is returned untouched - the trim costs a width walk per frame and an unchanged string
         * keeps the hues on the same glyphs.
         */
        private String pe$fitFlavorName(String name, int room) {
            if (fontRendererObj.getStringWidth(name) <= room) return name;
            final String ellipsis = "\u2026";
            final int ellipsisWidth = fontRendererObj.getStringWidth(ellipsis);
            // Not even the ellipsis fits: print nothing rather than a lone dot hanging over the frame.
            if (room < ellipsisWidth) return "";
            return fontRendererObj.trimStringToWidth(name, room - ellipsisWidth) + ellipsis;
        }

        /**
         * One pass of the name, one glyph at a time: {@code drawString} carries a single colour per call while the hues
         * step every {@link #PE_FLAVOR_GLYPHS_PER_HUE} glyphs, so the run has to be walked. The advance is the return
         * value of {@code drawString} - the cursor it ended on - rather than {@code getCharWidth}: that is the width the
         * renderer itself moved by, wide CJK glyphs and all.
         */
        private void pe$drawFlavorRun(String text, int x, int y, long phase, int alpha) {
            int cursor = x;
            for (int i = 0; i < text.length(); i++) {
                final int hue = PE_FLAVOR_RAINBOW[(int) ((phase + i / PE_FLAVOR_GLYPHS_PER_HUE)
                    % PE_FLAVOR_RAINBOW.length)];
                cursor = fontRendererObj.drawString(String.valueOf(text.charAt(i)), cursor, y, alpha << 24 | hue);
            }
        }

        /**
         * The sentence behind the submodule row, on hover - the channel {@code pe$drawRailTooltip} already uses, and for the
         * same reason: the row is one label long and the rule behind it is not, and the panel's single footer line is taken.
         */
        private void pe$drawChildInheritTooltip(int mouseX, int mouseY) {
            if (!pe$childRowShown()) return;
            final int left = pe$panelLeft();
            final int top = pe$childRowTop();
            // The section's own button occupies the right end of the row, so the switch's hint stops before it.
            if (mouseX < left || mouseX >= left + pe$panelWidth() - PE_MODULE_ENTRY_WIDTH - 4 || mouseY < top
                || mouseY >= top + PE_CHILD_ROW_HEIGHT - 4) return;
            drawHoveringText(
                Collections.singletonList(
                    lang(
                        "pe.gt.hatch.gui.child_inherit_hint",
                        "This block's roles also serve every submodule of its host controller; off, only the machine"
                            + " the block sits in uses them")),
                mouseX,
                mouseY,
                fontRendererObj);
        }

        private String pe$isolationLabel() {
            return inputIsolated ? lang("pe.gt.hatch.gui.input_isolation_on", "Inputs: Isolated")
                : lang("pe.gt.hatch.gui.input_isolation_off", "Inputs: Shared");
        }

        private void pe$drawIsolationTooltip(int mouseX, int mouseY) {
            if (pe$pane() != PE_PANE_OVERVIEW || mouseX < pe$panelLeft() || mouseX >= pe$panelRight()
                || mouseY < pe$isolationRowTop() || mouseY >= pe$isolationRowTop() + 20) return;
            final String hint = lang("pe.gt.hatch.gui.input_isolation_hint",
                "Choose whether manual and stocking inputs merge with other shared hatches. Pattern inputs stay separate.");
            drawHoveringText(PeTextWrap.wrap(hint, pe$noteWidth(), pe$noteMeasure()), mouseX, mouseY, fontRendererObj);
        }

        private void pe$drawRailTooltip(int mouseX, int mouseY) {
            if (!pe$cursorInRail(mouseX)) return;
            final int index = rail.indexAt(pe$railLeft(), mouseX, mouseY, pe$panelTop(), pe$panelBottom());
            if (index < 0) return;
            final List<String> lines = rail.tooltip(rail.role(index), registered, active, pe$roleBlockToken());
            if (!lines.isEmpty()) drawHoveringText(lines, mouseX, mouseY, fontRendererObj);
        }
    }
}
