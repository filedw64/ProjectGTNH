package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.PeIndustrialChoicePKT;
import moze_intel.projecte.network.packets.PeIndustrialMultiplierPKT;

/**
 * <b>工业转化桌的窗口：纯代码画的面板，没有自己的纹理。</b>与 {@code PEGTHatchPatternGui} 同一个风格——面板、槽井、
 * 标题和两行标语全是 {@code drawRect} 与 {@code fontRendererObj}，所以本特性一张 png 都不新增。那张会转的炼金法阵
 * （{@link PeAlchemicalCircle}）也是同一路：GL 线框加点阵方块，一位一像素，同样不吃任何 png。</p>
 *
 * <p><b>法阵不再只在仪式那一屏出现。</b>标题横线下面多出一条 {@link PeIndustrialTableContainer#PE_CIRCLE_BAND} 高的
 * 带，半径 60 的阵<b>每帧都画</b>：样板区模式下它是常驻的底纹（角度照转），仪式模式下换个圆心、加上淡入——
 * 同一个角度、同一个画法、同一个半径。整张槽位表与这一页的每一行字都因此下移同样一段，两边引的是同一个常量。</p>
 *
 * <p><b>标题与标语是三段中文常量</b>（{@link PeIndustrialTable#PE_TITLE} / {@code #PE_LINE_1} / {@code #PE_LINE_2}）：
 * 缺键时 {@code StatCollector} 会把键名原样打出来，所以这一页不用 {@code .lang} 键，而长句用
 * {@link PeTextWrap#wrap(String, int, PeTextWrap.Measure)} 折行，绝不指望它自己换行。</p>
 *
 * <p><b>两个模式，同一扇窗。</b>{@link PeIndustrialTable#pe$ritePending()} 为真时是
 * <b>仪式</b>：左栏那串角色名一行一行碎掉、下面的行顶上来，全部碎完之后十六行独白与三个选择淡入；这期间 27 格样板区
 * 与玩家背包<b>一格都不在屏幕上</b>（格子被挪到屏幕外，见 {@link #pe$slotsOnScreen(boolean)}），{@link #mouseClicked}
 * 也一次都不交给原版。玩家点过任一个选择，{@link PeIndustrialTable#pe$riteConsumed()} 收起镜头、
 * {@link PeIndustrialChoicePKT} 告诉服务端"这个存档看过了"，这扇窗接着当样板区用（不重开窗口：容器一直在）。</p>
 *
 * <p><b>为什么每帧读一次标志，而不是在构造函数里读一次。</b>仪式那一包（{@code PeIndustrialRitePKT}）与开窗那一包走的
 * 不是同一个网络通道，到达顺序没有保证：客户端完全可能先有窗口、后有"播"。所以模式每 tick 由
 * {@link #updateScreen()} 重判，晚到的那一包最迟一 tick 后就会把窗口换成镜头。</p>
 *
 * <p><b>镜头按 tick 走，不按帧走。</b>动画状态全在 {@link #updateScreen()} 里推进（原版每 tick 调一次），
 * {@link #drawGuiContainerForegroundLayer} 只读状态画；所以 30fps 与 240fps 看到的是同一段镜头，碎片也不受帧率影响。</p>
 *
 * <p><b>碎的是这台机器真正的职能。</b>那串名字来自容器背后的方块自己的 {@code pe$supportedRoles()}（
 * {@link PeIndustrialTableContainer#pe$roles()}）：它是这一档能做的全部行，顺序就是角色面板的行序。行数多于栏位时
 * <b>不截断</b>，只是让窗口跟着往下滚（{@link #pe$done} 就是滚动量），所以"它失去了什么"一句都没被省略。</p>
 *
 * <p><b>样板区那一屏多了三行控件，全部 {@code drawRect} + 一个 {@code GuiTextField}。</b>标题行右边是两个开关
 * （<b>矿典输入</b> / <b>多重输入</b>，缺省都开）；窗口底部是<b>放大倍数</b>的输入框与五个预制按钮
 * （{@code ×1 / ×1e3 / ×1e6 / ×1e12 / ×1e18}，点一下把输入框设成那个数，不是互斥单选）。三者的值都存在方块的 NBT 里，
 * 客户端只显示服务端经原版进度条通道推回来的那一份，<b>从不自己算最终值</b>（见
 * {@link PeIndustrialTableContainer#pe$multiplierText()}）。控件吃掉的点击不会落到槽位上。</p>
 *
 * <p><b>为什么底部占了两行。</b>{@code ×1e12} 是五个字符（约 28px），五个按钮加 1px 间隔要 159px，而窗口内宽只有 160px
 * ——和输入框挤不进同一行。所以输入框一行、五个按钮一行；标题那一行的右边本来就只有两个开关，宽度够。</p>
 *
 * <p><b>独白是一条一行、不折行的。</b>文案是 {@link PeIndustrialTable#PE_LORE} 里那十六条，一条就是屏幕上的一行，
 * 逐行居中、行距 {@value #LORE_LINE_H}；最宽的一行要是超过 {@value #LORE_MAX_WIDTH}，整块共用一个系数等比缩小
 * （{@link #pe$loreScale(FontRenderer)}），放不下就砍行（{@link #pe$loreRowsRoom()} 那道底部护栏）。</p>
 *
 * <p><b>第 13 条独白里的那个休止符是手画的。</b>{@link PeIndustrialTable#PE_LORE_REST} 里的 U+1D13D 在 BMP 之外，
 * 1.7.10 的 {@code FontRenderer} 只会给出一个空框，所以那一行由 {@link #pe$drawLoreLine} 分段画、那个码点走
 * {@link #pe$drawRest} 的点阵。字符串本身一个字都没改。</p>
 */
@SideOnly(Side.CLIENT)
public final class PeIndustrialTableGui extends GuiContainer {

    /** 窗口宽度：与三行九格的样板区同宽，右侧余量照 {@code PEGTHatchPatternGui} 的边框。 */
    public static final int PE_X = 176;
    /**
     * 窗口高度：顶部法阵带 + 27 格样板区 + 玩家背包 + 快捷栏 + 那两行标语 + 底部两行控件。
     *
     * <p>从 {@code 268} 长到 {@code 400} 只为一样东西：<b>让那张会转的炼金法阵常驻</b>。它原来只在仪式里出现，
     * 现在要一直看得见，而半径 60 的阵占 120px——176px 宽的窗口里唯一的余地就是高度，于是标题横线下面插进一条
     * {@link PeIndustrialTableContainer#PE_CIRCLE_BAND} 高的带，下面所有东西（槽井、标语、背包、快捷栏、两条分隔线、
     * 倍数输入框、五个预制按钮）跟着下移同一段。宽度仍是 {@value #PE_X}。</p>
     *
     * <p><b>GUIScale 2 下 800px</b>：1080p 还放得下；GUIScale 3 要 1200px，得 1440p 以上。这是那张阵的设计尺寸
     * （16px 字形、{@code 🜏} 的两个圆孔读得出来）换来的一段高度，所以没有为了"再矮一点"把阵缩小的理由。</p>
     *
     * <p>仪式那一屏用的是它自己那组绝对坐标（计数在 {@code 262}、进度条在 {@code 274}），只按带高的一半下移
     * （{@link #RITE_SHIFT}）：那一段本来就是"覆盖整张面板"的一屏，新加的一段上下对半分，构图一处都不变。</p>
     */
    public static final int PE_Y = 268 + PeIndustrialTableContainer.PE_CIRCLE_BAND;

    // ---------------------------------------------------------------- 配色（全部 drawRect 的实参）

    private static final int COLOR_PANEL = 0xFF0C0C10;
    private static final int COLOR_EDGE = 0xFF2A2A34;
    private static final int COLOR_RULE = 0xFF34343E;
    private static final int COLOR_WELL = 0xFF050508;
    private static final int COLOR_WELL_EDGE = 0xFF26262E;
    private static final int COLOR_TITLE = 0xFFE6E6F2;
    private static final int COLOR_TEXT = 0xFFA8A8B6;
    private static final int COLOR_DIM = 0xFF6A6A76;
    private static final int COLOR_ROW = 0xFF16161C;
    private static final int COLOR_ROW_EDGE = 0xFF2E2E38;
    private static final int COLOR_PROGRESS = 0xFF8A8AC8;
    private static final int COLOR_CHOICE_TEXT = 0xFFDCDCE8;
    private static final int COLOR_CHOICE_EDGE = 0xFF4A4A58;
    private static final int COLOR_HOT = 0xFFFFFFFF;

    // ---------------------------------------------------------------- 模式

    private static final int MODE_PATTERN = 0;
    private static final int MODE_RITE = 1;

    // ---------------------------------------------------------------- 版式：样板区那半边（与容器同源）

    /**
     * <b>顶部法阵带把这一页的每一行字下移多少。</b>值只有一个：容器的 {@link PeIndustrialTableContainer#PE_CIRCLE_BAND}，
     * 那边用它推三个槽位上边缘，这边用它推标语、两条分隔线、输入框与预制按钮——两边算的是同一个加法，差不了 1px。
     */
    private static final int BAND_SHIFT = PeIndustrialTableContainer.PE_CIRCLE_BAND;

    /** 标题下面那条横线：<b>不动</b>。标题与两个开关是固定的表头，法阵带插在横线下面、样板区上面。 */
    private static final int PATTERN_RULE_Y = 16;
    /** 两行标语的第一行；折行宽度是窗口内宽。 */
    private static final int NOTE_TOP = 86 + BAND_SHIFT;
    /** 标语的左右边距与行高。 */
    private static final int NOTE_MARGIN = 8;
    private static final int NOTE_LINE_H = 10;

    // ---------------------------------------------------------------- 顶部那条常驻的法阵带

    /** 带的上沿：标题横线下面那一格。 */
    private static final int BAND_TOP = PATTERN_RULE_Y + 1;
    /** 带的下沿：第一口槽井的上边缘（{@code PE_GRID_TOP - 1}）——阵画到这上面为止，绝不压住槽井与物品。 */
    private static final int BAND_BOTTOM = PeIndustrialTableContainer.PE_GRID_TOP - 1;
    /**
     * <b>常驻法阵：半径 60，就是设计尺寸。</b>与仪式那张是同一个数，理由也一样：缩到 45 以下符号从 16px 掉回点阵，
     * {@code 🜏} 的两个圆孔会糊成麻点，而那正是这条带存在的理由。
     *
     * <p>圆心水平居中（{@code 88}），竖直落在带的<b>正中间</b>（{@code (17 + 153) / 2 = 85}）：上下各 8px，
     * 左右各 28px，带里除了它没有第二样东西。</p>
     */
    private static final float BAND_CIRCLE_RADIUS = 60.0F;
    private static final float BAND_CIRCLE_CX = PE_X / 2.0F;
    private static final float BAND_CIRCLE_CY = (BAND_TOP + BAND_BOTTOM) / 2.0F;
    /**
     * 常驻那张阵的满亮乘数。<b>比仪式那一屏暗一档</b>（{@link #RITE_CIRCLE_ALPHA} 是 {@code 0.34}）：那一屏的字要压在阵上，
     * 这一屏带上没有字压它，但它也不该抢下面样板区的注意力——细圆落在 {@code 0.14}、符号 {@code 0.25}，是一层会转的暗金水印。
     */
    private static final float BAND_CIRCLE_ALPHA = 0.26F;

    // ---------------------------------------------------------------- 版式：带左上角的「重现」

    /**
     * <b>「重现」按钮：法阵带左上角那块空白。</b>常驻那张阵是圆心 (88, 85)、半径 60 的一个圆，也就是 x 28..148、
     * y 25..145 那一块；带里剩下的余地只有左右两栏各 28px。按钮整个落在 <b>x 5..27</b>（阵的 bbox 之外），所以它在
     * <b>任何 y 上都不会碰到阵</b>；竖直方向顶在标题横线（{@link #PATTERN_RULE_Y}）下面两格，高 11 与标题行那两个
     * 开关一样高，字也在 {@code y + 2} 这一条基线上——这是这一页所有小控件的同一个数。
     *
     * <p><b>为什么只有 23px 宽。</b>左栏真正能用的宽度是 27px（阵从 28 起），而「重现」是 2 个全角字约 18px：23px 的
     * 块里左右各留 2px 正好。再宽就越过 x=28，虽然那个高度上阵的圆弧还没张开到那儿，但"按钮压着阵的 bbox"这件事
     * 不该靠几何去解释。</p>
     */
    private static final int REPLAY_X = 5;
    private static final int REPLAY_Y = 19;
    private static final int REPLAY_W = 23;
    private static final int REPLAY_H = 11;

    // ---------------------------------------------------------------- 版式：标题行的两个开关

    /**
     * 标题行右边那两个开关。标题「工业转化桌」五个全角字约 45px，从 8 起画到 53；开关从 60 起，两个 52px 宽、间隔 4px，
     * 右边缘落在 168（窗口内宽 176，右边距 8）。高度 11 与一行字同高，底边停在横线（{@link #PATTERN_RULE_Y}）之前。
     */
    private static final int SWITCH_Y = 4;
    private static final int SWITCH_W = 52;
    private static final int SWITCH_H = 11;
    private static final int SWITCH_ORE_X = 60;
    private static final int SWITCH_MULTI_X = 116;
    /** 开关里那个方块指示灯：左边距、边长、文字起始偏移。 */
    private static final int SWITCH_LAMP = 5;
    private static final int SWITCH_TEXT = 11;

    // ---------------------------------------------------------------- 版式：底部的倍数输入框与五个预制按钮

    /** 底部那条分隔线：快捷栏（{@code 340..356}）下面，与标题那条横线同一个画法。 */
    private static final int FOOT_RULE_Y = 230 + BAND_SHIFT;
    /** 输入框：左边距 8、宽 64（能显示 10 位数，更长的数字框内滚动），高 12。 */
    private static final int MULT_FIELD_X = 8;
    private static final int MULT_FIELD_Y = 234 + BAND_SHIFT;
    private static final int MULT_FIELD_W = 64;
    private static final int MULT_FIELD_H = 12;
    /** 输入框右边那行说明字（"放大倍数"），与框同一条基线上。 */
    private static final int MULT_LABEL_X = 76;
    private static final int MULT_LABEL_Y = 236 + BAND_SHIFT;
    /** 五个预制按钮：31px 宽 + 1px 间隔，五个正好 159px，落在 8 到 167。 */
    private static final int PRESET_Y = 250 + BAND_SHIFT;
    private static final int PRESET_X = 8;
    private static final int PRESET_W = 31;
    private static final int PRESET_H = 12;
    private static final int PRESET_STEP = PRESET_W + 1;
    /** 输入框里最多能敲多少位：{@code 10^30} 是 31 位，32 给一位余量（服务端另有同样的上限）。 */
    private static final int MULT_TEXT_MAX = 32;
    /** {@code Enter} 与 {@code Escape} 的键码（1.7.10 的 {@code Keyboard} 常量在这里没有引用，直接写字面量）。 */
    private static final int KEY_RETURN = 28;
    private static final int KEY_ESCAPE = 1;

    // ---------------------------------------------------------------- 那个画不出来的休止符

    /**
     * <b>U+1D13D MUSICAL SYMBOL QUARTER REST。</b>它在 BMP 之外，而 1.7.10 的 {@code FontRenderer} 按 {@code char}
     * 取字形：这个码点交给字体只会得到一个空白方框（tofu）。{@link PeIndustrialTable#PE_LORE_REST} 那个字符串一个字都
     * 不改，改的是这一行<b>怎么画</b>——遇到这个码点就换成下面这份手绘点阵。
     */
    private static final int PE_REST_CODEPOINT = 0x1D13D;

    /** 手绘符号的宽度（像素列）与它后面那一格空隙：字体量不到这个字，宽度只能由这里记账。 */
    private static final int PE_REST_WIDTH = 5;
    private static final int PE_REST_ADVANCE = PE_REST_WIDTH + 1;

    /**
     * 四分休止符的点阵：{@value #PE_REST_WIDTH} 列 × 7 行，每行只有低 5 位有效。
     *
     * <p>形状是那个字真正的样子——<b>两笔反向下行的钩 + 一条更短的尾巴</b>：从右上起笔向左下，转回来再向左下，末尾
     * 收细。7 行正好落在 9px 的字行里（字顶在 {@code y}，字底在 {@code y + 7}），所以它和左右那两个「」在同一条基线上，
     * 看起来是"一个休止符"，而不是一块贴上去的色块。</p>
     */
    private static final int[] PE_REST_ROWS = { 0x06, 0x0C, 0x18, 0x0C, 0x06, 0x03, 0x06 };

    // ---------------------------------------------------------------- 版式：仪式那半边

    /**
     * <b>仪式那一段整体下移多少。</b>窗口长高了 {@link PeIndustrialTableContainer#PE_CIRCLE_BAND}，而镜头本来就是
     * "覆盖整张面板"的一屏，于是把新加的那一段<b>上下对半分</b>（一半给上、一半给下），这一段里每个绝对坐标都加它：
     * 行栏、独白、计数、进度条、法阵圆心。<b>相对位置一个都没改</b>——原来离面板中心多远，现在还是多远。
     */
    private static final int RITE_SHIFT = PeIndustrialTableContainer.PE_CIRCLE_BAND / 2;

    /** 角色行那一栏：左边距、行高、可见行数；行数多于栏位时列表跟着 {@link #pe$done} 往下滚。 */
    private static final int RITE_TEXT_X = 20;
    private static final int RITE_CHIP_LEFT = 8;
    private static final int RITE_CHIP_RIGHT = 136;
    private static final int RITE_TOP = 26 + RITE_SHIFT;
    private static final int RITE_ROW_H = 11;
    private static final int RITE_VISIBLE = 15;
    /**
     * 行首那个图标：<b>现成物品的 stack</b>（{@code PEGTHatchIcons.pe$icon}），一张贴图都不新增。
     *
     * <p>它画在 chip 左边 2px 处、与那一行字同一条竖直基线上（{@code rowY .. rowY + 7}），占 8px：原版那 16×16 的
     * 物品图在这里用 {@code glScalef(0.5)} 缩到一半，正好与 8px 的字等高。行高只有 11px，16px 的图会顶出 chip；
     * 缩一半之后 chip 上下各留 2px，与纯文字那一版一样高。文字从 {@link #RITE_TEXT_X}（= 图标右边缘 + 2）起画。</p>
     */
    private static final int RITE_ICON_X = RITE_CHIP_LEFT + 2;
    private static final int RITE_ICON_SIZE = 8;
    private static final float RITE_ICON_SCALE = 0.5F;
    /**
     * 碎片活多久：<b>40..60 tick</b>（两到三秒）。原来 12..20 tick 一闪就没了，那是一道闪光而不是"碎开的东西还在
     * 飘"；拉长之后最后几行的碎片会一直飘到独白淡入之后（{@link #pe$drawFragments} 两个阶段都画），镜头因此是淡出的，
     * 而不是一屏干净地断开。整段仪式的时长不变：lore 仍然按 {@link #REVEAL_TICKS} 的节奏出现，不等碎片消失。
     */
    private static final int FRAGMENT_LIFE_MIN = 40;
    private static final int FRAGMENT_LIFE_SPAN = 21;
    /** 初始速度与重力：跟着寿命一起调小，否则飘三秒的碎片会飞出面板。满寿命下坠约 100px，右移约 40px。 */
    private static final float FRAGMENT_VX_MIN = 0.15F;
    private static final float FRAGMENT_VX_SPAN = 0.9F;
    private static final float FRAGMENT_VY_MIN = -1.0F;
    private static final float FRAGMENT_VY_SPAN = 0.8F;
    private static final float FRAGMENT_GRAVITY = 0.09F;

    // ---------------------------------------------------------------- 音效（原版 id，纯客户端）

    /** 一行碎掉是一声碎玻璃；独白开始淡入那一下补一个低音收尾，让这一屏有个落点。 */
    private static final String PE_SOUND_SHATTER = "random.glass";
    private static final String PE_SOUND_REVEAL = "mob.endermen.portal";
    /** 每一声的音量/音高都各自扰动：46 行按 4 tick 一行连着响，不加扰动就是一串机械节拍。 */
    private static final float PE_SHATTER_VOL_MIN = 0.35F;
    private static final float PE_SHATTER_VOL_SPAN = 0.35F;
    private static final float PE_SHATTER_PITCH_MIN = 0.75F;
    private static final float PE_SHATTER_PITCH_SPAN = 0.5F;
    /** 列表底下那条进度：计数器在上，条在下。 */
    private static final int RITE_COUNTER_Y = 196 + RITE_SHIFT;
    private static final int RITE_BAR_TOP = 208 + RITE_SHIFT;
    private static final int RITE_BAR_BOTTOM = 211 + RITE_SHIFT;
    /**
     * 一整段镜头的 tick 预算与每行的上下界：行越多，一行给的时间越短，但一行至少 {@value #RITE_ROW_MIN} tick
     * （再短就看不出"碎"与"顶上来"是两件事了）。这台仓室有 46 行，于是 4 tick 一行、整段约 9 秒。
     */
    private static final int RITE_MAX_TICKS = 200;
    private static final int RITE_ROW_MIN = 4;
    private static final int RITE_ROW_MAX = 9;
    /** 独白 + 三个选择的淡入长度。 */
    private static final int REVEAL_TICKS = 20;
    /**
     * 独白第一行、行高、段间距；三个选择接在独白最后一行下面。
     *
     * <p><b>段间距是 0。</b>独白现在是"一条文案就是一行"（{@link #pe$wrapLore()} 不再折行），段间距隔的是"段与段"，
     * 而这里已经没有段了——留着 4 会变成每行之间多出 4px 的空档，行距就成 15 了。常量本身保留：{@link #pe$loreBottom()}
     * 与 {@link #pe$drawReveal} 两处都还按段落加它，两处相加的必须是同一个数。</p>
     */
    private static final int LORE_TOP = 40 + RITE_SHIFT;
    private static final int LORE_MARGIN = 10;
    private static final int LORE_LINE_H = 11;
    private static final int LORE_GAP = 0;
    private static final int CHOICE_TOP_GAP = 8;
    private static final int CHOICE_W = 112;
    private static final int CHOICE_H = 18;
    private static final int CHOICE_GAP = 6;
    /** 一行独白最多占多宽：两侧各留 {@link #LORE_MARGIN}。超宽的行整块等比缩小，见 {@link #pe$loreScale(FontRenderer)}。 */
    private static final int LORE_MAX_WIDTH = PE_X - 2 * LORE_MARGIN;
    /**
     * 面板底边给独白留的那一点白：与 {@link #NOTE_MARGIN} 同一个量级（{@value #NOTE_MARGIN}px）。
     *
     * <p>它是{@link #pe$loreRowsRoom() 底部护栏}的一半——另一半是三个选择自己的高度：独白行数涨上去时，
     * 先砍独白的行，绝不让选择压到面板外面去。这一屏的文案以后还会改，护栏就是为那一天留的。</p>
     */
    private static final int LORE_BOTTOM_PAD = NOTE_MARGIN;

    /**
     * <b>仪式里那张炼金法阵</b>（{@link PeAlchemicalCircle}）：设计半径 60，也就是直径 120、符号 16px 一位一像素
     * 的那一档——<b>不缩小</b>。缩到 45 以下字就从 16px 掉回点阵，{@code 🜏} 的两个圆孔又会糊成麻点，而这正是这次
     * 放大要修的东西；窗口 176 宽放得下 120，所以没有"缩一档"的理由（样板区那条常驻的阵用的是同一个半径）。
     *
     * <p>圆心 (88, 178)：水平仍是正中（左右各 28px，x 28..148）；竖直是原来的 {@code 112} 加 {@link #RITE_SHIFT}，
     * 所以它与那一栏行（{@code 92..257} 的正中偏下 3.5px，和原来 {@code 26..191} 的关系一模一样）、独白、进度条的
     * 相对位置一处都没动，只是跟着整段镜头在变高的面板里重新居中。阵占 y 118..238，窗口 400 的上下各留 118/162——
     * 这一屏的"满"在行栏那一段，不在圆心。阵画在字<b>之前</b>，所以是"字浮在阵上"，不是"阵压在字上"。</p>
     */
    private static final float RITE_CIRCLE_RADIUS = 60.0F;
    private static final float RITE_CIRCLE_CX = PE_X / 2.0F;
    private static final float RITE_CIRCLE_CY = 112.0F + RITE_SHIFT;
    /**
     * 每 tick 转 0.8°（转一圈约 26 秒）：角度在 {@link #pe$spinCircle()} 里推进（两个模式都走它），一帧只读——
     * 帧率不影响转速。<b>常驻那张阵与仪式那张共用这一个角速度</b>，所以"一直在慢慢转"这件事与有没有仪式无关。
     */
    private static final float CIRCLE_SPIN = 0.8F;
    /**
     * 整张阵的<b>满亮</b>乘数（独白全部淡入之后）。阵的每一层自带 0.45~0.95 的分层 alpha，乘 0.34 之后细圆落在
     * 0.19、符号 0.31：面板（{@code 0xFF0C0C10}）上是一条压得住的暗金，独白（{@code 0xFFA8A8B6}）压在它上面仍然
     * 一眼读得出。<b>颜色不给调用方</b>——法阵的颜料烘在 {@link PeAlchemicalCircle} 里（暗金三通道），这里只调亮度；
     * 行还在碎的时候再折到三成（见 {@link #pe$drawRite}），因为那时环几乎全被左边那栏行框盖住，只剩右边缘一道弧。
     * <b>样板区那条常驻的阵不用这个值</b>，它更暗，见 {@link #BAND_CIRCLE_ALPHA}。
     */
    private static final float RITE_CIRCLE_ALPHA = 0.34F;

    /** 把格子挪出窗口的哨兵值：{@code PEGTHatchPatternContainer} 的 {@code OFFSCREEN} 是同一个作用。 */
    private static final int OFFSCREEN = -2000;

    /** 三个选择的文案，顺序即按钮顺序；三者效果完全相同（见 {@link #pe$choose(int)}）。 */
    private static final String[] PE_CHOICES = { PeIndustrialTable.PE_CHOICE_ETERNAL, PeIndustrialTable.PE_CHOICE_FATE,
        PeIndustrialTable.PE_CHOICE_STARS };

    private final PeIndustrialTableContainer container;

    /**
     * 放大倍数的输入框。<b>纯代码绘制</b>（{@code setEnableBackgroundDrawing(false)}，边框与底色由本类用 {@code drawRect}
     * 画，与这一页其它控件同一个风格），所以本特性仍然一张纹理都不新增。
     *
     * <p>它里面是<b>草稿</b>：回车、失焦、点预制按钮或点别处时才提交，提交之后显示的仍是服务端回显的那一份
     * （见 {@link #pe$syncMultiplier()}）。</p>
     */
    private GuiTextField pe$field;

    /** 当前是仪式还是样板区；默认样板区，待播标志为真时开窗那一刻就翻过去（见 {@link #initGui()}）。 */
    private int pe$mode = MODE_PATTERN;
    /** 这一场仪式已经走了多少 tick；全部行碎完之后它继续涨，涨到 {@code 行数 × 每行} + {@value #REVEAL_TICKS} 满。 */
    private int pe$riteTicks;
    /** 已经碎掉的行数，同时也是列表的滚动量。 */
    private int pe$done;
    /** 当前这一行周期里走到第几 tick。 */
    private int pe$inRow;
    /** 一行的周期长度，以及它内部"碎"与"顶上来"两段的长度。 */
    private int pe$rowTicks;
    private int pe$shatterTicks;
    private int pe$shiftTicks;
    /** 点过一次就不再发第二包：双击、或者点完立刻又点一下，都只会有一包出去。 */
    private boolean pe$chosen;
    /**
     * 法阵当前的角度（度）。<b>两个模式共用这一个数</b>，只在 tick 里涨（{@link #pe$spinCircle()}），所以窗口里看到的是
     * "一帧里不动、一 tick 一格"的匀速旋转；<b>进样板区不归零</b>，否则顶部那张常驻的阵会在模式切换处跳一格。
     */
    private float pe$circleDegrees;

    /** 角色行（一次，行号 ↔ 图标要同一份顺序，所以角色与名字在这里成对生成），以及那十六行独白（一行一个元素）。 */
    private List<HatchRole> pe$roleRows;
    private List<String> pe$rows;
    private List<List<String>> pe$lore;

    /** 正在飞的碎片；每 tick 走一步，出界或命尽就丢。 */
    private final List<Fragment> pe$fragments = new ArrayList<Fragment>();
    private final Random pe$random = new Random();
    /** 画行首图标用的那一个 {@code RenderItem}（原版物品渲染，不吃任何 png）；同 {@code PEGTHatchRail} 的写法。 */
    private final RenderItem pe$itemRender = new RenderItem();
    /** 最近一次响过的行号：同一行不再响第二下；重播时由 {@link #pe$enterRite()} 重新武装。 */
    private int pe$soundRow = -1;
    /** 格子原来的位置，第一次摆格子时记下，之后在"屏幕上"与"屏幕外"之间来回搬。 */
    private int[] pe$homeX;
    private int[] pe$homeY;

    public PeIndustrialTableGui(PeIndustrialTableContainer container) {
        super(container);
        this.container = container;
        this.xSize = PE_X;
        this.ySize = PE_Y;
    }

    // ---------------------------------------------------------------- 生命周期

    @Override
    public void initGui() {
        super.initGui();
        // 开窗的那一帧就定下模式：否则要么先闪一帧样板区，要么在第一 tick 之前把已经挪走的格子又摆回来。
        if (pe$mode == MODE_PATTERN && PeIndustrialTable.pe$ritePending()) pe$enterRite();
        pe$captureSlots();
        pe$slotsOnScreen(pe$mode == MODE_PATTERN);
        pe$initField();
    }

    /**
     * <b>关窗就是"这一场重播到此结束"。</b>重播期间直接关窗（Escape、或者点窗口外面）不留下任何标志：重开窗口照常是
     * 样板区，而且这条路上<b>永远不发</b> {@link PeIndustrialChoicePKT}——重播从不告诉服务端任何事。
     */
    @Override
    public void onGuiClosed() {
        PeIndustrialTable.pe$replayEnded();
        super.onGuiClosed();
    }

    /**
     * 造那个输入框（或者把它的文字对回服务端回显的那一份）。<b>控件坐标是窗口坐标</b>：它画在前景层，而前景层已经被
     * {@code guiLeft/guiTop} 平移过（同这一页的每一行字），所以这里给的是窗口内坐标，鼠标那一侧同样先减掉 guiLeft/guiTop。
     */
    private void pe$initField() {
        final FontRenderer font = pe$font();
        if (font == null) return;
        if (pe$field == null) {
            pe$field = new GuiTextField(font, MULT_FIELD_X, MULT_FIELD_Y, MULT_FIELD_W, MULT_FIELD_H);
            pe$field.setEnableBackgroundDrawing(false);
            pe$field.setTextColor(COLOR_TEXT);
            pe$field.setMaxStringLength(MULT_TEXT_MAX);
        }
        if (!pe$field.isFocused()) pe$field.setText(container.pe$multiplierText());
    }

    /**
     * <b>每 tick 一次的状态机。</b>模式每 tick 重判（那一包可能晚到），仪式按 tick 推进；样板区只推法阵的角度与控件同步。
     */
    @Override
    public void updateScreen() {
        super.updateScreen();
        if (pe$mode == MODE_PATTERN) {
            if (PeIndustrialTable.pe$ritePending()) pe$enterRite();
            // 顶部那张常驻的阵也在转：角度只在这里涨，所以样板区里它照样匀速转，与帧率无关。
            pe$spinCircle();
            pe$initField();
            pe$syncMultiplier();
            return;
        }
        // 标志被清掉（玩家已经点过选择）而窗口没重开：把格子摆回原处，这扇窗接着当样板区用。
        // 重播走的是同一台状态机，但 pe$ritePending 在重播期间本来就是 false（那一场早就看过了），所以这里必须把
        // 重播标志也算进来，否则重播会在第一 tick 被这一句踢回样板区。
        if (!PeIndustrialTable.pe$ritePending() && !PeIndustrialTable.pe$replaying()) {
            pe$enterPattern();
            return;
        }
        pe$tickRite();
    }

    /**
     * 输入框跟着服务端回显走：<b>没有焦点时</b>把它对回镜像文本（正在打字时不动，否则会吃掉玩家敲进去的字）。
     *
     * <p>这就是"客户端不自己算最终值"的落点：玩家提交 0012，回显回来的是 12，下一次同步就把框里的字改成 12。</p>
     */
    private void pe$syncMultiplier() {
        if (pe$field == null || pe$field.isFocused()) return;
        final String mirror = container.pe$multiplierText();
        if (mirror != null && !mirror.equals(pe$field.getText())) pe$field.setText(mirror);
    }

    /**
     * <b>进仪式（首播与重播都走这里）。</b>行清单、每行多少 tick、独白折行都在这一刻定下来，之后整段镜头只读这些字段——
     * 所以一帧里的工作只有"加减一个数 + 画"。<b>法阵角度不在这里归零</b>：样板区那一路也在用它，归零就成了"开始播放时
     * 那张常驻的阵跳一格"；重播更是如此——玩家要的是"再看一遍那段"，不是"那张阵先抖一下"。
     *
     * <p>重播时被重置的只有<b>这一场仪式自己的进度</b>：{@link #pe$riteTicks} / {@link #pe$done} /
     * {@link #pe$inRow} / 碎片 / 独白 / 音效闸；{@link #pe$circleDegrees} 与窗口布局一概不碰。</p>
     */
    private void pe$enterRite() {
        pe$mode = MODE_RITE;
        pe$riteTicks = 0;
        pe$done = 0;
        pe$inRow = 0;
        pe$fragments.clear();
        pe$roleRows = pe$rowRoles();
        pe$rows = pe$roleNames(pe$roleRows);
        // 音效闸重新武装：同一行号只响一次，而重播是一整场从头再来。
        pe$soundRow = -1;
        final int count = pe$rows.size();
        pe$rowTicks = count <= 0 ? RITE_ROW_MAX
            : Math.max(RITE_ROW_MIN, Math.min(RITE_ROW_MAX, RITE_MAX_TICKS / count));
        // 后半段是"下面的行顶上来"：固定两成到三成给位移，剩下的都是碎裂。两段都至少 1 tick。
        pe$shiftTicks = Math.max(1, Math.min(3, pe$rowTicks / 2));
        pe$shatterTicks = Math.max(1, pe$rowTicks - pe$shiftTicks);
        pe$lore = pe$wrapLore();
        pe$slotsOnScreen(false);
    }

    /** 收起镜头：格子摆回屏幕上原来的位置，碎片清空。窗口本身不重开，容器一直是同一个。 */
    private void pe$enterPattern() {
        pe$mode = MODE_PATTERN;
        pe$fragments.clear();
        pe$slotsOnScreen(true);
    }

    /** 仪式那一拍的推进：谁的周期到了就碎谁，然后让所有碎片走一步、把独白折行补上（字体可能在开窗时还没就绪）。 */
    private void pe$tickRite() {
        pe$riteTicks++;
        pe$spinCircle();
        final int count = pe$rows == null ? 0 : pe$rows.size();
        final int cycle = Math.max(1, pe$rowTicks);
        pe$done = Math.min(count, (pe$riteTicks - 1) / cycle);
        pe$inRow = (pe$riteTicks - 1) % cycle;
        if (pe$done < count && pe$inRow == 0) pe$shatterRow(pe$done);
        // 独白开始淡入的那一拍（pe$reveal() 第一次大于 0）：一声低音收尾，让这一屏有个落点。
        if (count > 0 && pe$riteTicks == count * cycle + 1) pe$playReveal();
        pe$stepFragments();
        if (pe$lore == null) pe$lore = pe$wrapLore();
    }

    /**
     * <b>法阵转一 tick：两个模式共用这一个角度。</b>按 tick 涨而不是按帧涨，高帧率玩家不会看到一张转得飞快的阵；
     * 到 360° 就减掉一圈（否则开着一整天之后 {@code float} 在小数位上就只剩噪声，转角会一顿一顿的）。
     * 归零只发生在这里的取模，<b>模式切换不碰它</b>——顶部那张常驻的阵因此是连续转的。
     */
    private void pe$spinCircle() {
        pe$circleDegrees += CIRCLE_SPIN;
        if (pe$circleDegrees >= 360.0F) pe$circleDegrees -= 360.0F;
    }

    /** 全部行碎完之后淡入的进度：0 表示还没开始，1 表示三个选择已经可以点。 */
    private float pe$reveal() {
        final int count = pe$rows == null ? 0 : pe$rows.size();
        final int after = pe$riteTicks - count * Math.max(1, pe$rowTicks);
        if (after <= 0) return 0F;
        return Math.min(1F, after / (float) REVEAL_TICKS);
    }

    // ---------------------------------------------------------------- 格子：仪式期间一格都不许动

    /**
     * <b>仪式期间把每一格挪到屏幕外。</b>原版画物品与命中判定都只看 {@code xDisplayPosition/yDisplayPosition}，
     * 所以挪出去之后这一屏<b>既没有物品、也没有可点的格子</b>——这比在 {@code mouseClicked} 里拦更彻底：拖拽、滚轮、
     * 掉落键（{@code GuiContainer#keyTyped} 里那条 {@code keyBindDrop}）走的都是同一份"鼠标底下是哪一格"，那里一片空白。
     * 与 {@code PEGTHatchPatternContainer} 把不在本页的格子停在 -2000 是同一个手法。</p>
     */
    private void pe$slotsOnScreen(boolean onScreen) {
        if (pe$homeX == null) return;
        for (int i = 0; i < pe$homeX.length; i++) {
            final Slot slot = (Slot) container.inventorySlots.get(i);
            slot.xDisplayPosition = onScreen ? pe$homeX[i] : OFFSCREEN;
            slot.yDisplayPosition = onScreen ? pe$homeY[i] : OFFSCREEN;
        }
    }

    /** 记下每一格原本的位置。只记一次：仪式里再开一次 {@code initGui}（改窗口大小）不能把屏幕外的坐标记成"原位"。 */
    private void pe$captureSlots() {
        if (pe$homeX != null) return;
        final int size = container.inventorySlots.size();
        pe$homeX = new int[size];
        pe$homeY = new int[size];
        for (int i = 0; i < size; i++) {
            final Slot slot = (Slot) container.inventorySlots.get(i);
            pe$homeX[i] = slot.xDisplayPosition;
            pe$homeY[i] = slot.yDisplayPosition;
        }
    }

    // ---------------------------------------------------------------- 输入

    /**
     * <b>仪式期间一次都不交给原版。</b>{@link GuiContainer#mouseClicked} 会算出"鼠标底下是哪一格"并发出点击包——这扇窗在
     * 仪式里没有一格是合法的，所以这里直接返回；只有淡入走完、鼠标落在某一个选择上时，才把这一次点击算成"选了"。
     *
     * <p>样板区模式里，四个控件先吃点击（带上的「重现」、两个开关、倍数那一行）：它们不在任何槽位后面，落在它们上面时不能
     * 继续交给原版（原版会顺手把光标上的物品塞进最近的那一格）。点在别的任何地方则先<b>提交</b>输入框里的草稿再失焦
     * ——与"点别处就等于确认"同一个手势。</p>
     */
    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        if (pe$mode == MODE_RITE) {
            if (mouseButton == 0 && pe$revealed()) {
                final int hit = pe$choiceAt(mouseX - guiLeft, mouseY - guiTop);
                if (hit >= 0) pe$choose(hit);
            }
            return;
        }
        final int localX = mouseX - guiLeft;
        final int localY = mouseY - guiTop;
        if (mouseButton == 0) {
            // 「重现」：只翻一个客户端标志，一包都不发（见 pe$replay）。
            if (pe$replayAt(localX, localY)) {
                pe$replay();
                return;
            }
            final int sw = pe$switchAt(localX, localY);
            if (sw >= 0) {
                // 只交"我把这个开关拨到哪一边"：真值由服务端落盘，回显再改这里画的那一格。
                final boolean on = sw == 0 ? !container.pe$oreDictInput() : !container.pe$multiInput();
                PacketHandler.sendToServer(new PeIndustrialMultiplierPKT(
                    sw == 0 ? PeIndustrialMultiplierPKT.PE_FIELD_ORE_DICT : PeIndustrialMultiplierPKT.PE_FIELD_MULTI_INPUT,
                    on));
                return;
            }
            final int preset = pe$presetAt(localX, localY);
            if (preset >= 0) {
                // 预制按钮是"快捷输入"，不是互斥单选：点一下把框里设成那个数，玩家仍可继续手改。
                pe$setFieldText(MTEHatchIndustrialPort.PE_MULTIPLIERS[preset].toString());
                pe$commitMultiplier();
                return;
            }
        }
        if (pe$fieldAt(localX, localY)) {
            if (pe$field != null) {
                pe$field.mouseClicked(localX, localY, mouseButton);
                if (mouseButton == 1) {
                    // 右键清空：与仓室其它输入框同一个手势，并且把焦点留在框里（否则下一 tick 的同步会把旧值补回来）。
                    pe$field.setText("");
                    pe$field.setFocused(true);
                }
            }
            return;
        }
        if (pe$field != null && pe$field.isFocused()) {
            pe$commitMultiplier();
            pe$field.setFocused(false);
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    /**
     * <b>键盘：输入框有焦点时整段归它。</b>只放行十进制数字与几个编辑键——用户要的是"非法字符直接忽略输入"，
     * 所以既不发提示也不过一遍正则。
     *
     * <p>回车 = 提交并失焦；{@code Escape} = 放弃草稿并失焦（<b>不关窗</b>：关窗是原版那个 {@code Escape}，玩家按第二下
     * 才会走到）。其余一切照旧交给原版（背包键、数字键换槽都在 {@code GuiContainer#keyTyped} 里）。</p>
     */
    @Override
    protected void keyTyped(char typed, int keyCode) {
        if (pe$mode == MODE_PATTERN && pe$field != null && pe$field.isFocused()) {
            if (keyCode == KEY_RETURN) {
                pe$commitMultiplier();
                pe$field.setFocused(false);
                return;
            }
            if (keyCode == KEY_ESCAPE) {
                pe$field.setText(container.pe$multiplierText());
                pe$field.setFocused(false);
                return;
            }
            if (!pe$isEditKey(typed, keyCode)) return;
            pe$field.textboxKeyTyped(typed, keyCode);
            return;
        }
        super.keyTyped(typed, keyCode);
    }

    /** 输入框收不收这个键：十进制数字，外加退格/删除/左右/首尾。其余（含中文输入法的字符）一律不进去。 */
    private static boolean pe$isEditKey(char typed, int keyCode) {
        if (typed >= '0' && typed <= '9') return true;
        return keyCode == 14 || keyCode == 211 || keyCode == 203 || keyCode == 205 || keyCode == 199
            || keyCode == 207;
    }

    /** 把输入框设成一段文字（光标放到末尾）。字体还没就绪时什么都不做——下一 tick 的同步会把镜像补上。 */
    private void pe$setFieldText(String text) {
        if (pe$field == null) pe$initField();
        if (pe$field == null) return;
        pe$field.setText(text);
        pe$field.setFocused(true);
        pe$field.setCursorPositionEnd();
    }

    /**
     * 把输入框里的草稿交给服务端。<b>不在本地解析、不在本地钳位</b>：空串照原样发（服务端按 1 处理），回显再把框里的字
     * 改成本地不会出现的那一种形态（比如 {@code 0012} → {@code 12}）。
     */
    private void pe$commitMultiplier() {
        if (pe$field == null) return;
        PacketHandler.sendToServer(new PeIndustrialMultiplierPKT(PeIndustrialMultiplierPKT.PE_FIELD_MULTIPLIER,
            pe$field.getText()));
    }

    /** 鼠标落在哪个开关上：0 = 矿典输入，1 = 多重输入，-1 = 都不在。窗口坐标（不是屏幕坐标）。 */
    private int pe$switchAt(int localX, int localY) {
        if (localY < SWITCH_Y || localY >= SWITCH_Y + SWITCH_H) return -1;
        if (localX >= SWITCH_ORE_X && localX < SWITCH_ORE_X + SWITCH_W) return 0;
        if (localX >= SWITCH_MULTI_X && localX < SWITCH_MULTI_X + SWITCH_W) return 1;
        return -1;
    }

    /** 鼠标落在第几个预制按钮上；-1 表示不在。 */
    private int pe$presetAt(int localX, int localY) {
        if (localY < PRESET_Y || localY >= PRESET_Y + PRESET_H) return -1;
        for (int i = 0; i < PeIndustrialTable.PE_MULTIPLIER_LABELS.length; i++) {
            final int left = PRESET_X + i * PRESET_STEP;
            if (localX >= left && localX < left + PRESET_W) return i;
        }
        return -1;
    }

    /** 鼠标是不是落在输入框上。 */
    private boolean pe$fieldAt(int localX, int localY) {
        return localX >= MULT_FIELD_X && localX < MULT_FIELD_X + MULT_FIELD_W && localY >= MULT_FIELD_Y
            && localY < MULT_FIELD_Y + MULT_FIELD_H;
    }

    /** 鼠标是不是落在带左上角那个「重现」上（窗口坐标：前景层已经平移过，鼠标那一侧同样先减掉 guiLeft/guiTop）。 */
    private boolean pe$replayAt(int localX, int localY) {
        return localX >= REPLAY_X && localX < REPLAY_X + REPLAY_W && localY >= REPLAY_Y && localY < REPLAY_Y + REPLAY_H;
    }

    /**
     * <b>玩家点了带上的「重现」：把那一场片头再放一遍。</b>这是<b>纯客户端</b>的一件事：
     *
     * <ul>
     * <li>不碰服务端那个"这个存档看过了"的布尔（{@code PeIndustrialRite} 的 {@code Seen}）：新存档仍然自动播一次，
     * 而且只播一次；</li>
     * <li>不发 {@link PeIndustrialChoicePKT}：重播的退出路径根本不经过服务端（见 {@link #pe$choose(int)}）；</li>
     * <li>复用同一台状态机（{@link #pe$enterRite()}）：{@link #pe$riteTicks} / {@link #pe$done} / {@link #pe$inRow}、
     * 碎片、独白全部从头，但 {@link #pe$circleDegrees} <b>不归零</b>——那张阵一直在转，重播不该让它抖一格。</li>
     * </ul>
     *
     * <p><b>RITE 里再点无效</b>：那一屏根本不画这个按钮（只在前景的样板区分支里画），{@link #mouseClicked} 在仪式模式
     * 第一行就返回了，这里再挡一道——所以连点两下最多进一场重播。</p>
     */
    private void pe$replay() {
        if (pe$mode != MODE_PATTERN) return;
        // 重新武装"每场只认一次"的点击闸：首播那一下已经把它置过了，不复位的话重播里点选择会被当成第二下吞掉。
        pe$chosen = false;
        PeIndustrialTable.pe$replayStarted();
        pe$enterRite();
    }

    /**
     * <b>玩家选了第 {@code index} 个。</b>三个选项效果完全相同：这里不判断选了哪一个，只做三件事——收起镜头、告诉
     * 服务端"这个存档看过了"、让这扇窗继续当样板区。
     *
     * <p><b>重播的那一条分支只做第一件事。</b>重播是从样板区「重现」进来的，服务端那个存档布尔早就写过了：再写一次没有
     * 意义，也不该在"玩家只是想再看一遍"的时候发一包，所以重播退出时不调 {@link PeIndustrialTable#pe$riteConsumed()}、
     * 不发 {@link PeIndustrialChoicePKT}，只把重播标志清掉并收起镜头。三个选项的动作在这里仍然<b>完全相同</b>。</p>
     *
     * <p>{@link #pe$chosen} 是<b>幂等的全部</b>：双击的第二下、同一 tick 里的第二下，都在这里被挡掉，所以一包里最多一包
     * {@link PeIndustrialChoicePKT}。模式已经翻成样板区之后，点击会走回原版的格子逻辑，那条路上没有第二个发包点；
     * 重播开始时 {@link #pe$replay()} 把它复位，所以"一场只发一包"这条性质对每一场都成立。</p>
     */
    private void pe$choose(int index) {
        if (pe$chosen) return;
        pe$chosen = true;
        if (PeIndustrialTable.pe$replaying()) {
            // 重播：只收起镜头并清掉重播标志，服务端一个字节都不动。
            PeIndustrialTable.pe$replayEnded();
            pe$enterPattern();
            return;
        }
        PeIndustrialTable.pe$riteConsumed();
        PacketHandler.sendToServer(new PeIndustrialChoicePKT(index));
        pe$enterPattern();
    }

    private boolean pe$revealed() {
        return pe$reveal() >= 1F && pe$lore != null;
    }

    /** 三个选择在第 {@code index} 行时的上边缘：接在独白最后一行下面，独白剩几行它就跟到哪。 */
    private int pe$choiceTop(int index) {
        return pe$loreBottom() + CHOICE_TOP_GAP + index * (CHOICE_H + CHOICE_GAP);
    }

    /**
     * 独白画完之后的下边缘：<b>唯一来源是 {@link #pe$lore} 本身</b>——截断（{@link #pe$loreRowsRoom()}）发生在
     * {@link #pe$wrapLore()} 里，所以这张表有多少行，屏幕上就画几行，这里求和得到的与绘制走到的 y 必然是同一个数。
     */
    private int pe$loreBottom() {
        int y = LORE_TOP;
        if (pe$lore == null) return y;
        for (List<String> paragraph : pe$lore) y += paragraph.size() * LORE_LINE_H + LORE_GAP;
        return y;
    }

    /** 鼠标落在第几个选择上；窗口坐标（不是屏幕坐标）。 */
    private int pe$choiceAt(int localX, int localY) {
        if (pe$lore == null) return -1;
        final int left = (PE_X - CHOICE_W) / 2;
        for (int i = 0; i < PE_CHOICES.length; i++) {
            final int top = pe$choiceTop(i);
            if (localX >= left && localX < left + CHOICE_W && localY >= top && localY < top + CHOICE_H) return i;
        }
        return -1;
    }

    // ---------------------------------------------------------------- 背景

    /**
     * 面板、边框，以及样板区模式下的槽井。
     *
     * <p><b>绝对坐标。</b>{@code GuiContainer#drawScreen} 在这一层<b>还没有</b>按 (guiLeft, guiTop) 平移，
     * {@link #drawGuiContainerForegroundLayer} 与物品那一趟才有（同 {@code PEGTHatchPatternGui} 的写法和理由）。</p>
     */
    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        drawRect(guiLeft, guiTop, guiLeft + xSize, guiTop + ySize, COLOR_PANEL);
        drawRect(guiLeft, guiTop, guiLeft + xSize, guiTop + 1, COLOR_EDGE);
        drawRect(guiLeft, guiTop + ySize - 1, guiLeft + xSize, guiTop + ySize, COLOR_EDGE);
        drawRect(guiLeft, guiTop, guiLeft + 1, guiTop + ySize, COLOR_EDGE);
        drawRect(guiLeft + xSize - 1, guiTop, guiLeft + xSize, guiTop + ySize, COLOR_EDGE);
        if (pe$mode != MODE_PATTERN) return;
        drawRect(guiLeft + NOTE_MARGIN, guiTop + PATTERN_RULE_Y, guiLeft + xSize - NOTE_MARGIN,
            guiTop + PATTERN_RULE_Y + 1, COLOR_RULE);
        // 底部那两行控件上面也有一条分隔线：快捷栏与它们不是同一组东西，混在一起会被当成槽位。
        drawRect(guiLeft + NOTE_MARGIN, guiTop + FOOT_RULE_Y, guiLeft + xSize - NOTE_MARGIN, guiTop + FOOT_RULE_Y + 1,
            COLOR_RULE);
        for (Object object : container.inventorySlots) {
            final Slot slot = (Slot) object;
            // 仪式里格子全在屏幕外，这一条就把它们连同井一起跳过（与仓室每一页跳过停放的格子同一条判据）。
            if (slot.xDisplayPosition < 0) continue;
            pe$drawWell(guiLeft + slot.xDisplayPosition, guiTop + slot.yDisplayPosition);
        }
    }

    /** 一格背后的井：18x18 的描边 + 内芯，16x16 的自绘物品正好落在里面（与仓室每一页同一个足迹）。 */
    private void pe$drawWell(int x, int y) {
        drawRect(x - 1, y - 1, x + 17, y + 17, COLOR_WELL_EDGE);
        drawRect(x, y, x + 16, y + 16, COLOR_WELL);
    }

    // ---------------------------------------------------------------- 前景

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        final FontRenderer font = pe$font();
        if (font == null) return;
        font.drawString(PeIndustrialTable.PE_TITLE, NOTE_MARGIN, 6, COLOR_TITLE);
        if (pe$mode == MODE_PATTERN) {
            // 先画那张常驻的阵，再画这一屏的字：带上现在只有角落那一个按钮，顺序按"阵在底下"写，按钮永远浮在它上面。
            pe$drawBandCircle();
            final int localX = mouseX - guiLeft;
            final int localY = mouseY - guiTop;
            pe$drawReplay(font, localX, localY);
            pe$drawSwitches(font, localX, localY);
            pe$drawNotes(font);
            pe$drawMultiplierRow(font, localX, localY);
            return;
        }
        pe$drawRite(font, mouseX - guiLeft, mouseY - guiTop);
    }

    /**
     * <b>顶部那条常驻的法阵：每帧都画，角度由 tick 给。</b>它在标题横线与第一口槽井之间那条带的正中，带里没有别的东西
     * ——没有槽井、没有字，所以它既不会挡住别人，也不会被别人挡住。<b>每帧都调一次</b>（而不是"转起来才画"），
     * 因为这一屏的阵不是动画的一部分，它就是面板的一部分；角度只在 {@link #pe$spinCircle()} 里涨。
     */
    private void pe$drawBandCircle() {
        PeAlchemicalCircle.pe$draw(BAND_CIRCLE_CX, BAND_CIRCLE_CY, BAND_CIRCLE_RADIUS, pe$circleDegrees,
            BAND_CIRCLE_ALPHA);
    }

    /**
     * <b>带左上角那个「重现」：把那一场片头再放一遍。</b>画法与这一页其它小控件完全相同——一块 {@code COLOR_ROW} 底、
     * 四条描边、一行居中的字，<b>没有纹理</b>。悬停时描边与字变白（与标题行那两个开关、五个预制按钮同一个手势：
     * 底色不动，只换边与字），所以"能点"这件事在 23px 的块里也读得出来。
     *
     * <p>它落在带的左栏（x 5..27），阵的 bbox 从 28 起，两者在横向上不相交；画在阵之后，所以即使将来阵的半径变大，
     * 这个按钮也仍然压在它上面，而不是被它盖住。</p>
     */
    private void pe$drawReplay(FontRenderer font, int localX, int localY) {
        final boolean hot = pe$replayAt(localX, localY);
        drawRect(REPLAY_X, REPLAY_Y, REPLAY_X + REPLAY_W, REPLAY_Y + REPLAY_H, COLOR_ROW);
        final int edge = hot ? COLOR_HOT : COLOR_CHOICE_EDGE;
        drawRect(REPLAY_X, REPLAY_Y, REPLAY_X + REPLAY_W, REPLAY_Y + 1, edge);
        drawRect(REPLAY_X, REPLAY_Y + REPLAY_H - 1, REPLAY_X + REPLAY_W, REPLAY_Y + REPLAY_H, edge);
        drawRect(REPLAY_X, REPLAY_Y, REPLAY_X + 1, REPLAY_Y + REPLAY_H, edge);
        drawRect(REPLAY_X + REPLAY_W - 1, REPLAY_Y, REPLAY_X + REPLAY_W, REPLAY_Y + REPLAY_H, edge);
        final String label = PeIndustrialTable.PE_REPLAY_LABEL;
        font.drawString(label, REPLAY_X + (REPLAY_W - font.getStringWidth(label)) / 2, REPLAY_Y + 2,
            hot ? COLOR_HOT : COLOR_TEXT);
    }

    /** 样板区的两行标语：各折成若干行（长句不折会顶出窗口），中间留 2px 的空。 */
    private void pe$drawNotes(FontRenderer font) {
        final PeTextWrap.Measure measure = pe$measure(font);
        final String[] notes = { PeIndustrialTable.PE_LINE_1, PeIndustrialTable.PE_LINE_2 };
        int y = NOTE_TOP;
        for (String note : notes) {
            for (String line : PeTextWrap.wrap(note, xSize - 2 * NOTE_MARGIN, measure)) {
                font.drawString(line, NOTE_MARGIN, y, COLOR_TEXT);
                y += NOTE_LINE_H;
            }
            y += 2;
        }
    }

    /**
     * <b>标题行右边那两个开关。</b>画法与仪式那三个选择完全相同：一块 {@code COLOR_ROW} 底、四条描边、左边一枚纯
     * {@code drawRect} 的指示灯（亮 = 开），右边一行字。显示的是<b>容器镜像</b>（由原版进度条通道下发），不是客户端
     * 自己猜的下一状态。
     */
    private void pe$drawSwitches(FontRenderer font, int localX, int localY) {
        final int hot = pe$switchAt(localX, localY);
        pe$drawSwitch(font, SWITCH_ORE_X, PeIndustrialTable.PE_SWITCH_ORE_DICT, container.pe$oreDictInput(), hot == 0);
        pe$drawSwitch(font, SWITCH_MULTI_X, PeIndustrialTable.PE_SWITCH_MULTI_INPUT, container.pe$multiInput(),
            hot == 1);
    }

    /** 一个开关。 */
    private void pe$drawSwitch(FontRenderer font, int x, String label, boolean on, boolean hot) {
        drawRect(x, SWITCH_Y, x + SWITCH_W, SWITCH_Y + SWITCH_H, COLOR_ROW);
        final int edge = hot ? COLOR_HOT : COLOR_CHOICE_EDGE;
        drawRect(x, SWITCH_Y, x + SWITCH_W, SWITCH_Y + 1, edge);
        drawRect(x, SWITCH_Y + SWITCH_H - 1, x + SWITCH_W, SWITCH_Y + SWITCH_H, edge);
        drawRect(x, SWITCH_Y, x + 1, SWITCH_Y + SWITCH_H, edge);
        drawRect(x + SWITCH_W - 1, SWITCH_Y, x + SWITCH_W, SWITCH_Y + SWITCH_H, edge);
        drawRect(x + 3, SWITCH_Y + 3, x + 3 + SWITCH_LAMP, SWITCH_Y + 3 + SWITCH_LAMP, on ? COLOR_PROGRESS : COLOR_WELL);
        font.drawString(label, x + SWITCH_TEXT, SWITCH_Y + 2, on ? COLOR_TEXT : COLOR_DIM);
    }

    /**
     * <b>底部两行：倍数输入框（上一行）+ 五个预制按钮（下一行）。</b>
     *
     * <p>输入框的底色与边框由这里画（字段本身关掉了背景绘制），文字由 {@code GuiTextField} 画——它会把超出宽度的部分滚动，
     * 所以 {@code 10^18} 这样的长数字也改得了。五个按钮<b>不是互斥单选</b>：它们只是把框里设成那个数的快捷方式，当前值
     * 恰好等于某一档时给那一档描一圈亮边（纯视觉，点它照样有效）。</p>
     */
    private void pe$drawMultiplierRow(FontRenderer font, int localX, int localY) {
        drawRect(MULT_FIELD_X - 1, MULT_FIELD_Y - 1, MULT_FIELD_X + MULT_FIELD_W + 1,
            MULT_FIELD_Y + MULT_FIELD_H + 1, pe$fieldAt(localX, localY) ? COLOR_HOT : COLOR_WELL_EDGE);
        drawRect(MULT_FIELD_X, MULT_FIELD_Y, MULT_FIELD_X + MULT_FIELD_W, MULT_FIELD_Y + MULT_FIELD_H, COLOR_WELL);
        if (pe$field == null) pe$initField();
        if (pe$field != null) pe$field.drawTextBox();
        font.drawString(PeIndustrialTable.PE_MULTIPLIER_TITLE, MULT_LABEL_X, MULT_LABEL_Y, COLOR_DIM);
        pe$drawPresets(font, localX, localY);
    }

    /** 五个预制按钮；当前值与哪一档相等就给哪一档一圈亮边，都不等就都不亮。 */
    private void pe$drawPresets(FontRenderer font, int localX, int localY) {
        final int hot = pe$presetAt(localX, localY);
        final BigInteger value = container.pe$multiplierValue();
        for (int i = 0; i < PeIndustrialTable.PE_MULTIPLIER_LABELS.length; i++) {
            final int left = PRESET_X + i * PRESET_STEP;
            final boolean active = value != null && value.equals(MTEHatchIndustrialPort.PE_MULTIPLIERS[i]);
            drawRect(left, PRESET_Y, left + PRESET_W, PRESET_Y + PRESET_H, COLOR_ROW);
            final int edge = hot == i ? COLOR_HOT : active ? COLOR_PROGRESS : COLOR_CHOICE_EDGE;
            drawRect(left, PRESET_Y, left + PRESET_W, PRESET_Y + 1, edge);
            drawRect(left, PRESET_Y + PRESET_H - 1, left + PRESET_W, PRESET_Y + PRESET_H, edge);
            drawRect(left, PRESET_Y, left + 1, PRESET_Y + PRESET_H, edge);
            drawRect(left + PRESET_W - 1, PRESET_Y, left + PRESET_W, PRESET_Y + PRESET_H, edge);
            final String label = PeIndustrialTable.PE_MULTIPLIER_LABELS[i];
            font.drawString(label, left + (PRESET_W - font.getStringWidth(label)) / 2, PRESET_Y + 2,
                active || hot == i ? COLOR_HOT : COLOR_TEXT);
        }
    }

    /** 仪式那一屏：先是一栏角色名（一行一行碎），全部碎完之后是十六行独白与三个选择。 */
    private void pe$drawRite(FontRenderer font, int localX, int localY) {
        final float reveal = pe$reveal();
        // 法阵最先画：这一屏没有一格是槽位（格子全在屏幕外），所以它背后是干净的面板，而独白、碎片、进度条随后
        // 盖在它上面。它自己也把 GL 状态整段还回来（见 PeAlchemicalCircle），下面的字不会被关掉的纹理开关糊掉。
        // 亮度跟着独白一起淡入：行还在碎的时候只折到三成，独白出现那一刻才真正浮上来。
        PeAlchemicalCircle.pe$draw(RITE_CIRCLE_CX, RITE_CIRCLE_CY, RITE_CIRCLE_RADIUS, pe$circleDegrees,
            RITE_CIRCLE_ALPHA * (0.30F + 0.70F * reveal));
        if (reveal > 0F) pe$drawReveal(font, localX, localY, reveal);
        else pe$drawRows(font);
        // 碎片与进度条在两个阶段之间接着画：最后一行碎开的那几块可能还在飞，进度条则是淡出而不是消失。
        pe$drawFragments(font);
        pe$drawProgress(font, reveal > 0F ? 1F - reveal : 1F);
    }

    /**
     * 那一栏角色行。<b>正在碎的那一行永远是最上面那一行</b>：它碎了之后，下面的行整列上移一格，所以每一拍左边都是
     * "剩下的那些"，窗口随之往下滚一行（{@link #pe$done}）——行数多于栏位时也一样，一行都不会被省略掉。
     * <b>每一行是"图标 + 名字"</b>：图标就是这一行的角色对应的现成物品（{@link #pe$drawRowIcon}），跟着行一起上移。
     */
    private void pe$drawRows(FontRenderer font) {
        final int count = pe$rows == null ? 0 : pe$rows.size();
        if (count <= 0) return;
        // 位移那一段：下面的行从自己原来那一格滑到上一格，{@code shift} 就是还没滑完的那一点距离。
        final boolean shifting = pe$done < count && pe$inRow >= pe$shatterTicks;
        // 正在碎的那一行只剩碎片：它的字已经被丢出去了，这里一格都不该再画。
        final boolean bursting = pe$done < count && pe$inRow < pe$shatterTicks;
        final int first = shifting ? pe$done + 1 : pe$done;
        final float shift = shifting
            ? (1F - Math.min(1F, (pe$inRow - pe$shatterTicks + 1) / (float) pe$shiftTicks)) * RITE_ROW_H
            : 0F;
        for (int row = 0; row < RITE_VISIBLE; row++) {
            final int index = first + row;
            if (index >= count) break;
            if (bursting && row == 0) continue;
            final int y = (int) (RITE_TOP + row * RITE_ROW_H + shift);
            drawRect(RITE_CHIP_LEFT, y - 2, RITE_CHIP_RIGHT, y + 9, COLOR_ROW);
            drawRect(RITE_CHIP_LEFT, y + 9, RITE_CHIP_RIGHT, y + 10, COLOR_ROW_EDGE);
            pe$drawRowIcon(font, pe$rowRole(index), y);
            font.drawString(font.trimStringToWidth(pe$rows.get(index), RITE_CHIP_RIGHT - RITE_TEXT_X - 4), RITE_TEXT_X, y,
                COLOR_TEXT);
        }
    }

    /**
     * 一行行首的图标：<b>这一行的角色对应的现成物品</b>（{@code PEGTHatchIcons.pe$icon(role)}），一张 png 都不新增。
     *
     * <p><b>判空是硬要求。</b>那张表是懒解析的：这个整合包可能根本没有那一行对应的东西（{@code pe$icon} 按设计会答
     * {@code null}，例如退役行、或者 GT / TecTech 的物品还没注册好）。那种情况下退化成一个<b>纯色方块</b>——用
     * {@code PEGTHatchIcons.pe$abbrevColor(role)} 那种"这一族仓室的颜色"，画面上仍然是一行一个图标，只是没有图案；
     * 而不是这行突然短一截、或者仪式抛异常。</p>
     *
     * <p>16×16 的物品图在这里按 {@link #RITE_ICON_SCALE} 缩到 8×8：行高只有 11px，原尺寸会顶穿 chip。缩放用
     * {@code glScalef} 只包住那一次渲染（z 不动），矩阵随即弹回——后面的字与 {@code drawRect} 都还在原来的像素坐标系里。</p>
     */
    private void pe$drawRowIcon(FontRenderer font, HatchRole role, int y) {
        final ItemStack icon = role == null ? null : PEGTHatchIcons.pe$icon(role);
        if (icon == null || icon.getItem() == null) {
            // 退化：一族仓室的颜色当占位图标，一行仍然是一行（而不是文字左边空一块）。
            drawRect(RITE_ICON_X, y, RITE_ICON_X + RITE_ICON_SIZE, y + RITE_ICON_SIZE,
                role == null ? COLOR_ROW_EDGE : PEGTHatchIcons.pe$abbrevColor(role));
            drawRect(RITE_ICON_X, y, RITE_ICON_X + RITE_ICON_SIZE, y + 1, COLOR_CHOICE_EDGE);
            return;
        }
        RenderHelper.enableGUIStandardItemLighting();
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glPushMatrix();
        GL11.glTranslatef(RITE_ICON_X, y, 0.0F);
        GL11.glScalef(RITE_ICON_SCALE, RITE_ICON_SCALE, 1.0F);
        pe$itemRender.renderItemAndEffectIntoGUI(font, Minecraft.getMinecraft().getTextureManager(), icon, 0, 0);
        GL11.glPopMatrix();
        // 物品渲染器会打开光照、留下混合状态（同 PEGTHatchClient#pe$drawItem 那段注释）：不还原的话，紧接着画的字
        // 与后面这一帧剩下的 drawRect 会整片发灰。
        RenderHelper.disableStandardItemLighting();
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /**
     * 碎掉的那一行：把每个字按它在行里的横坐标丢出去，再补几块行框与图标的碎片（字掉了，框和图标也得碎）。
     *
     * <p><b>每一行只到这儿一次</b>：{@link #pe$tickRite()} 只在 {@code pe$inRow == 0} 的那一拍叫它，而行号单调递增，
     * 所以那一声碎玻璃挂在这里就是"碎一次响一声"；{@link #pe$playShatter(int)} 自己还有一道行号闸。</p>
     */
    private void pe$shatterRow(int index) {
        final FontRenderer font = pe$font();
        if (font == null || pe$rows == null || index >= pe$rows.size()) return;
        final String label = pe$rows.get(index);
        int advance = 0;
        for (int i = 0; i < label.length(); i++) {
            final String glyph = String.valueOf(label.charAt(i));
            final int width = font.getStringWidth(glyph);
            pe$fragments.add(pe$fragment(RITE_TEXT_X + advance, RITE_TOP, width, glyph, COLOR_TEXT));
            advance += width;
        }
        // 图标那一块也要碎：取样点就落在它那 8×8 里，否则行首会"整块地消失"，而不是跟着这一行一起碎。
        final HatchRole role = pe$rowRole(index);
        final int iconColor = role == null ? COLOR_TEXT : PEGTHatchIcons.pe$abbrevColor(role);
        for (int i = 0; i < 4; i++) {
            pe$fragments.add(pe$fragment(RITE_ICON_X + pe$random.nextInt(RITE_ICON_SIZE),
                RITE_TOP + pe$random.nextInt(RITE_ICON_SIZE), 2 + pe$random.nextInt(2), null, iconColor));
        }
        for (int i = 0; i < 4; i++) {
            pe$fragments.add(
                pe$fragment(RITE_CHIP_LEFT + pe$random.nextInt(RITE_CHIP_RIGHT - RITE_CHIP_LEFT), RITE_TOP + 2,
                    2 + pe$random.nextInt(3), null, COLOR_ROW_EDGE));
        }
        pe$playShatter(index);
    }

    /**
     * 一块碎片：坐标、初速、重力、自转、寿命都朝"往空白的那半边飞、然后掉下去"这一个方向挑。
     *
     * <p>寿命与速度都跟着 {@link #FRAGMENT_LIFE_MIN} 那一组常量走：<b>40..60 tick</b> 的寿命配更小的初速与重力，
     * 碎下来的东西才是在飘，而不是"一闪之后从面板上消失"。出界的判据仍然是面板边界，所以飘久一点也不会画到窗口外面。</p>
     */
    private Fragment pe$fragment(int x, int y, int size, String text, int color) {
        final Fragment fragment = new Fragment();
        fragment.x = x;
        fragment.y = y;
        // x 速度只往右（右边那半栏本来就是空的），y 速度先向上、再由重力拽下来。
        fragment.vx = FRAGMENT_VX_MIN + pe$random.nextFloat() * FRAGMENT_VX_SPAN;
        fragment.vy = FRAGMENT_VY_MIN + pe$random.nextFloat() * FRAGMENT_VY_SPAN;
        fragment.spin = (pe$random.nextFloat() - 0.5F) * 0.5F;
        fragment.angle = pe$random.nextFloat() * 6.2832F;
        fragment.size = Math.max(1, Math.min(size, 6));
        fragment.text = text;
        fragment.color = color;
        fragment.life = FRAGMENT_LIFE_MIN + pe$random.nextInt(FRAGMENT_LIFE_SPAN);
        fragment.maxLife = fragment.life;
        return fragment;
    }

    /** 碎片走一步：位置、速度、自转、寿命，出界或命尽就丢（所以这一张表的大小有上界）。 */
    private void pe$stepFragments() {
        for (int i = pe$fragments.size() - 1; i >= 0; i--) {
            final Fragment fragment = pe$fragments.get(i);
            fragment.life--;
            fragment.x += fragment.vx;
            fragment.y += fragment.vy;
            fragment.vy += FRAGMENT_GRAVITY;
            fragment.angle += fragment.spin;
            if (fragment.life <= 0 || fragment.x < 0 || fragment.x > PE_X || fragment.y > PE_Y) {
                pe$fragments.remove(i);
            }
        }
    }

    /**
     * 画碎片。<b>字是字，块是块</b>：字用 {@code drawString}（颜色往面板底色上退，就是它淡出的样子），块用
     * {@code drawRect}（alpha 直接降到 0），自转用一个由 {@code cos/sin} 撑开的宽高比假装——一整段只用这两个调用，
     * 没有纹理、没有粒子（粒子是世界坐标的，画不到 GUI 上）。
     */
    private void pe$drawFragments(FontRenderer font) {
        for (Fragment fragment : pe$fragments) {
            final float left = fragment.life / (float) Math.max(1, fragment.maxLife);
            if (fragment.text != null) {
                font.drawString(fragment.text, (int) fragment.x, (int) fragment.y, pe$fade(fragment.color, left));
                continue;
            }
            final float tumble = Math.abs((float) Math.cos(fragment.angle)) * 0.5F + 0.5F;
            final int width = Math.max(1, (int) (fragment.size * tumble));
            final int height = Math.max(1, (int) (fragment.size * (1.5F - tumble)));
            final int alpha = (int) (255F * left) << 24;
            drawRect((int) fragment.x, (int) fragment.y, (int) fragment.x + width, (int) fragment.y + height,
                alpha | fragment.color & 0xFFFFFF);
        }
    }

    /** 左边那栏底下的计数与进度条：还剩多少行、整段走到哪。{@code alpha} 由仪式自己给，独白淡入时它淡出。 */
    private void pe$drawProgress(FontRenderer font, float alpha) {
        if (alpha <= 0F) return;
        final int count = pe$rows == null ? 0 : pe$rows.size();
        if (count <= 0) return;
        final int remaining = Math.max(0, count - pe$done);
        final String counter = remaining + " / " + count;
        font.drawString(counter, xSize - NOTE_MARGIN - font.getStringWidth(counter), RITE_COUNTER_Y,
            pe$fade(COLOR_DIM, alpha));
        final int left = RITE_CHIP_LEFT;
        final int right = xSize - NOTE_MARGIN;
        drawRect(left, RITE_BAR_TOP, right, RITE_BAR_BOTTOM, pe$fade(COLOR_WELL_EDGE, alpha));
        if (pe$done > 0) {
            drawRect(left, RITE_BAR_TOP, left + (right - left) * pe$done / count, RITE_BAR_BOTTOM,
                pe$fade(COLOR_PROGRESS, alpha));
        }
    }

    /**
     * 淡入的那一半：独白逐行居中，三个选择接在下面；鼠标落在选择上时那一格的边框与字变白。
     *
     * <p><b>整块独白共用一个缩放系数。</b>缩放的中心取"面板中线 + 独白顶端"：中线不动，所以每一行原来那份
     * {@code (PE_X - 宽度) / 2} 的坐标缩放之后仍然是居中的（{@code w} 缩成 {@code w·s}，两边余量也等比缩）；
     * 顶端不动，所以缩下去的那一块只会更靠里，不可能压到下面那三个不缩放的选择上。</p>
     */
    private void pe$drawReveal(FontRenderer font, int localX, int localY, float reveal) {
        if (pe$lore != null) {
            final float scale = pe$loreScale(font);
            final boolean scaled = scale < 1F;
            if (scaled) {
                GL11.glPushMatrix();
                GL11.glTranslatef(PE_X / 2F, LORE_TOP, 0F);
                GL11.glScalef(scale, scale, 1F);
                GL11.glTranslatef(-PE_X / 2F, -LORE_TOP, 0F);
            }
            int y = LORE_TOP;
            for (List<String> paragraph : pe$lore) {
                for (String line : paragraph) {
                    // 居中按"手绘字形算一份宽度"的那一份量：字体量不出那个非 BMP 的字，直接用它会偏几个像素。
                    final int width = pe$loreWidth(font, line);
                    pe$drawLoreLine(font, line, (PE_X - width) / 2, y, pe$fade(COLOR_TEXT, reveal));
                    y += LORE_LINE_H;
                }
                y += LORE_GAP;
            }
            if (scaled) GL11.glPopMatrix();
        }
        final boolean live = reveal >= 1F && pe$lore != null;
        final int left = (PE_X - CHOICE_W) / 2;
        for (int i = 0; i < PE_CHOICES.length; i++) {
            final int top = pe$choiceTop(i);
            final boolean hot = live && localX >= left && localX < left + CHOICE_W && localY >= top
                && localY < top + CHOICE_H;
            drawRect(left, top, left + CHOICE_W, top + CHOICE_H, pe$fade(COLOR_ROW, reveal));
            final int edge = pe$fade(hot ? COLOR_HOT : COLOR_CHOICE_EDGE, reveal);
            drawRect(left, top, left + CHOICE_W, top + 1, edge);
            drawRect(left, top + CHOICE_H - 1, left + CHOICE_W, top + CHOICE_H, edge);
            drawRect(left, top, left + 1, top + CHOICE_H, edge);
            drawRect(left + CHOICE_W - 1, top, left + CHOICE_W, top + CHOICE_H, edge);
            final String label = PE_CHOICES[i];
            font.drawString(label, left + (CHOICE_W - font.getStringWidth(label)) / 2, top + (CHOICE_H - 8) / 2,
                pe$fade(hot ? COLOR_HOT : COLOR_CHOICE_TEXT, reveal));
        }
    }

    // ---------------------------------------------------------------- 文字与颜色

    /**
     * <b>一行独白：连续的 BMP 文字交给字体，那个非 BMP 的休止符换成手绘。</b>分段画而不是整行 {@code drawString}——
     * 字体里本来就没有那个字形，而分段同时保住了 BMP 那几段的字距（连续文字仍然是一次 {@code drawString}）。
     *
     * <p>行宽由 {@link #pe$loreWidth} 用同一套记账算，所以"居中"与"画出来"不会各算一次。</p>
     */
    private void pe$drawLoreLine(FontRenderer font, String line, int x, int y, int color) {
        int cursor = x;
        int index = 0;
        while (index < line.length()) {
            final int codePoint = line.codePointAt(index);
            if (codePoint == PE_REST_CODEPOINT) {
                pe$drawRest(cursor, y, color);
                cursor += PE_REST_ADVANCE;
                index += Character.charCount(codePoint);
                continue;
            }
            final int start = index;
            while (index < line.length() && line.codePointAt(index) != PE_REST_CODEPOINT) {
                index += Character.charCount(line.codePointAt(index));
            }
            final String run = line.substring(start, index);
            font.drawString(run, cursor, y, color);
            cursor += font.getStringWidth(run);
        }
    }

    /** {@link #pe$drawLoreLine} 会占多宽：那个非 BMP 的字按 {@link #PE_REST_ADVANCE} 记账，其余仍然问字体。 */
    private int pe$loreWidth(FontRenderer font, String line) {
        int width = 0;
        int index = 0;
        while (index < line.length()) {
            final int codePoint = line.codePointAt(index);
            if (codePoint == PE_REST_CODEPOINT) {
                width += PE_REST_ADVANCE;
                index += Character.charCount(codePoint);
                continue;
            }
            final int start = index;
            while (index < line.length() && line.codePointAt(index) != PE_REST_CODEPOINT) {
                index += Character.charCount(line.codePointAt(index));
            }
            width += font.getStringWidth(line.substring(start, index));
        }
        return width;
    }

    /**
     * <b>那个休止符，一格一格手画。</b>点阵在 {@link #PE_REST_ROWS}，1 的位画一个 1×1 的 {@code drawRect}。
     *
     * <p>为什么不用 GL11 直接贴纹理：这一页从第一版起就是"纯代码、零 png"，一个 5×7 的字形不值得为它开一条新的资源
     * 管线；{@code drawRect} 已经在同一条 {@code Gui#drawRect}（Tessellator + 纯色四边形）上，缩放与淡入都天然跟着走。</p>
     */
    private void pe$drawRest(int x, int y, int color) {
        for (int row = 0; row < PE_REST_ROWS.length; row++) {
            final int bits = PE_REST_ROWS[row];
            for (int column = 0; column < PE_REST_WIDTH; column++) {
                if ((bits & (1 << (PE_REST_WIDTH - 1 - column))) == 0) continue;
                drawRect(x + column, y + row, x + column + 1, y + row + 1, color);
            }
        }
    }

    /** 字体：继承的那个字段只在屏幕拿到世界之后才填好，而折行可能在 {@code initGui} 里就要用（同 {@code PEGTHatchClient}）。 */
    private FontRenderer pe$font() {
        if (fontRendererObj != null) return fontRendererObj;
        final Minecraft client = Minecraft.getMinecraft();
        return client == null ? null : client.fontRenderer;
    }

    private static PeTextWrap.Measure pe$measure(final FontRenderer font) {
        return new PeTextWrap.Measure() {

            @Override
            public int widthOf(String text) {
                return font.getStringWidth(text);
            }
        };
    }

    /**
     * 独白<b>一条一行、不折行</b>：外层一个元素就是屏幕上的一行，内层恰好一个元素。
     *
     * <p>内层那一层留着，是因为 {@link #pe$loreBottom()} 与 {@link #pe$drawReveal} 都是"按段落求和"的形状，
     * 改文案不必再动那两处；同时也让"一行"与"一段"在这里是同一件事，不会出现某处按段、某处按行。</p>
     *
     * <p><b>底部护栏在这里截断。</b>放不下就先砍行（最后保留的那一行接省略号，见
     * {@link PeTextWrap#cap(List, int, int, PeTextWrap.Measure)}），所以 {@link #pe$lore} 里有多少行，
     * 屏幕上就画几行——{@code pe$loreBottom()} 与绘制读的是同一份表，截断之后不会各说各的。</p>
     *
     * <p><b>空串那一条不许被折行逻辑吃掉</b>（{@code PeTextWrap.wrap} 会把空串折成零行），所以这里根本不调它：
     * 一条文案拷贝一个元素，宽度为零的那一条只是"画不出像素"，仍然占一行、仍然占行高。字体还没就绪时答
     * {@code null}，下一 tick 再试（{@link #pe$tickRite()} 里那一句）。</p>
     */
    private List<List<String>> pe$wrapLore() {
        final FontRenderer font = pe$font();
        if (font == null) return null;
        final List<String> lines = new ArrayList<String>(PeIndustrialTable.PE_LORE.length);
        for (String line : PeIndustrialTable.PE_LORE) lines.add(line);
        // 省略号与整块缩放用的是同一把尺（pe$loreWidth）：那个非 BMP 的休止符字体量不到，得按手绘的那份记账。
        final List<String> kept = PeTextWrap.cap(lines, pe$loreRowsRoom(), LORE_MAX_WIDTH, pe$loreMeasure(font));
        final List<List<String>> lore = new ArrayList<List<String>>(kept.size());
        for (String line : kept) {
            final List<String> row = new ArrayList<String>(1);
            row.add(line);
            lore.add(row);
        }
        return lore;
    }

    /** 与 {@link #pe$loreWidth} 同一套记账的量宽口径：给 {@link PeTextWrap#cap} 用，省略号才不会把休止符算小。 */
    private PeTextWrap.Measure pe$loreMeasure(final FontRenderer font) {
        return new PeTextWrap.Measure() {

            @Override
            public int widthOf(String text) {
                return pe$loreWidth(font, text);
            }
        };
    }

    /**
     * 独白最多能占几行：面板底边留 {@link #LORE_BOTTOM_PAD}、三个选择连间隔一起扣掉，剩下的除以 {@link #LORE_LINE_H}。
     *
     * <p>与 {@link #pe$loreBottom()} 用的是同一个行高，所以"能占几行"与"占了几行"是同一把尺。</p>
     */
    private static int pe$loreRowsRoom() {
        final int choices = PE_CHOICES.length * CHOICE_H + (PE_CHOICES.length - 1) * CHOICE_GAP;
        return Math.max(0, (PE_Y - LORE_BOTTOM_PAD - LORE_TOP - CHOICE_TOP_GAP - choices) / LORE_LINE_H);
    }

    /**
     * 整块独白共用的那<b>一个</b>缩放系数：最宽的一行超过 {@link #LORE_MAX_WIDTH} 才缩，缩到刚好放下（{@code min(1, 可用 / 最宽)}）。
     *
     * <p><b>整块一个系数，不是逐行各缩各的。</b>逐行缩放会让每一行的字号都不一样，那读起来像排版事故而不是版式；
     * 统一系数还带来一个好处：缩放的中心取面板中线，每一行在缩放后的坐标系里仍然是它那份居中坐标。</p>
     */
    private float pe$loreScale(FontRenderer font) {
        if (pe$lore == null) return 1F;
        int widest = 0;
        for (List<String> paragraph : pe$lore) {
            for (String line : paragraph) widest = Math.max(widest, pe$loreWidth(font, line));
        }
        return widest <= LORE_MAX_WIDTH ? 1F : LORE_MAX_WIDTH / (float) widest;
    }

    /**
     * 这一档能做的每一行，<b>只迭代容器那个集合一次</b>（行号 ↔ 图标必须是同一份顺序：两次遍历没有理由假设同一个
     * {@code Set} 给出同样的顺序，所以角色与名字在同一次遍历里对好）。
     */
    private List<HatchRole> pe$rowRoles() {
        final List<HatchRole> rows = new ArrayList<HatchRole>();
        final Set<HatchRole> roles = container.pe$roles();
        if (roles == null) return rows;
        for (HatchRole role : roles) rows.add(role);
        return rows;
    }

    /**
     * 每一行的名字，按 {@link #pe$rowRoles()} 的顺序。名字走 {@code HatchRole#displayName}（它自己就是
     * {@code StatCollector}，天界那一档还有分档文案），缺键时退回行自己的短名——键名原样打在屏幕上是最难读的那一种。
     */
    private List<String> pe$roleNames(List<HatchRole> rows) {
        final List<String> names = new ArrayList<String>();
        if (rows == null) return names;
        for (HatchRole role : rows) {
            final String name = role.displayName("pan_galactic");
            names.add(name == null || name.isEmpty() || name.startsWith("pe.gt.hatch.role.") ? role.suffix() : name);
        }
        return names;
    }

    /** 第 {@code index} 行的角色；越界或还没生成行时答 {@code null}（图标与碎片都按"没有这一行"处理）。 */
    private HatchRole pe$rowRole(int index) {
        return pe$roleRows == null || index < 0 || index >= pe$roleRows.size() ? null : pe$roleRows.get(index);
    }

    /** 把颜色往面板底色上退 {@code amount}：0 = 全融进面板，1 = 原色。文字没有 alpha 通道可用，所以用它淡出。 */
    private static int pe$fade(int color, float amount) {
        if (amount >= 1F) return color;
        final float t = Math.max(0F, amount);
        return 0xFF000000 | pe$mix((color >> 16) & 0xFF, (COLOR_PANEL >> 16) & 0xFF, t) << 16
            | pe$mix((color >> 8) & 0xFF, (COLOR_PANEL >> 8) & 0xFF, t) << 8
            | pe$mix(color & 0xFF, COLOR_PANEL & 0xFF, t);
    }

    private static int pe$mix(int from, int to, float t) {
        return (int) (to + (from - to) * t + 0.5F);
    }

    // ---------------------------------------------------------------- 音效（原版 id，纯客户端）

    /**
     * 一行碎掉的那一声。<b>纯客户端</b>：{@code EntityPlayer#playSound} 只在本地播（仓库里
     * {@code GUITimeWatch} / {@code GUITimerWatch} 那几个窗口就是这一句），服务端什么都不知道，也不新增任何资源
     * 文件——id 是原版的 {@value #PE_SOUND_SHATTER}，即"碎玻璃"那一声。
     *
     * <p><b>去重靠行号。</b>{@link #pe$soundRow} 记住最近响过的行，同一个行号再来就直接返回；重播时由
     * {@link #pe$enterRite()} 复位成 -1 重新武装。这一层之外，{@link #pe$shatterRow} 本来也只在每行第一拍被调一次，
     * 所以<b>绝不会每帧播放</b>。</p>
     *
     * <p><b>音量与音高各自扰动。</b>46 行按 4 tick 一行连着响，同一个音高就是一台节拍器；0.35..0.7 的音量加
     * 0.75..1.25 的音高，听起来才是"一串东西依次碎掉"，而不是"一个音被按了 46 次"。</p>
     */
    private void pe$playShatter(int index) {
        if (!PeIndustrialTable.pe$soundEnabled() || index == pe$soundRow) return;
        pe$soundRow = index;
        if (mc == null || mc.thePlayer == null) return;
        mc.thePlayer.playSound(PE_SOUND_SHATTER, PE_SHATTER_VOL_MIN + pe$random.nextFloat() * PE_SHATTER_VOL_SPAN,
            PE_SHATTER_PITCH_MIN + pe$random.nextFloat() * PE_SHATTER_PITCH_SPAN);
    }

    /**
     * 独白开始淡入的那一拍：一声低音收尾（{@value #PE_SOUND_REVEAL}，音高压到 0.7），让这一屏有个落点。
     *
     * <p>它由 {@link #pe$tickRite()} 里"{@code pe$riteTicks} 正好等于 {@code 行数 × 每行} + 1"这一个<b>等值判断</b>
     * 触发，一场只响一次；重播时 {@code pe$riteTicks} 从 0 重新数，所以重播也有这一下。</p>
     */
    private void pe$playReveal() {
        if (!PeIndustrialTable.pe$soundEnabled()) return;
        if (mc == null || mc.thePlayer == null) return;
        mc.thePlayer.playSound(PE_SOUND_REVEAL, 0.8F, 0.7F);
    }

    /** 一块碎片。字段全部是这一小块自己的事，画的时候只读；没有纹理、没有 GL 状态，只有坐标与颜色。 */
    private static final class Fragment {

        private float x;
        private float y;
        private float vx;
        private float vy;
        private float spin;
        private float angle;
        private int size;
        /** 字形碎片带着那个字；行框的碎片是 {@code null}，画成一小块矩形。 */
        private String text;
        private int color;
        private int life;
        private int maxLife;
    }
}
