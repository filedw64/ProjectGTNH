package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Slot;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * 角色 15 的<b>集气仓页面</b>（窗口 id {@code Constants.PEGT_GAS_CHAMBER_GUI}）：一个真 {@link Slot}（方块自己持有的
 * 维度标记）加一台只读读数台，外加那一颗气路三态按钮。
 *
 * <p><b>读数一律取方块自己的答案</b>，与面板同一份来源：容量/速率问
 * {@link MTEHatchProjectEBase#pe$airIntakeCapacity()} 与 {@link MTEHatchProjectEBase#pe$airIntakePerSecond()}，
 * 生效模式问 {@link MTEHatchProjectEBase#pe$airModeEffective()}（角色 30 的强制液态已经叠在里面），维度/标记问
 * {@link MTEHatchProjectEBase#pe$dimensionMarker()} 与客户端世界的维度 id，产出名走
 * {@link PeAirIntakeRules#pe$kindFor(String, int)} → {@link PeAirIntakeFluids#pe$fluidFor(PeAirIntakeRules.Kind, int)}
 * ——与端口 {@code getFluidToGenerate()} 同一条链，所以页上印的名字就是端口会灌进去的那一条。存量是例外：罐在端口里
 * （不是 tile，NBT 不过线），所以它走容器的两条进度条（{@link PEGTHatchGasChamberContainer#pe$stock()}）。
 *
 * <p><b>三态按钮在这一页，不在角色面板上。</b>按钮发的仍是同一条 op 30（{@link MTEHatchProjectEBase#PE_OP_AIR_MODE}，
 * 绝对状态而不是方向：下一档在这一侧算，服务端只接受三个合法答案并由方块归一后写 NBT），页面自己一个字节的状态都不
 * 缓存——生效模式每帧读方块，描述包把服务端的答案送回来。角色 30（{@code HOT_INGOT_ZERO_COOLING}）开启时方块把生效
 * 模式强制成液态，这一侧的按钮随之置灰并写清原因（"气路锁定为液态"），那样就不会出现"点了一下、什么都没变"的假按钮。
 *
 * <p><b>没有纹理。</b>窗口、井、两条分隔线全部是 {@code drawRect}，与 {@code PEGTHatchPatternGui} 同一个画法：这一页
 * 不为一张 240×224 的图增加一份资源。最后两行读数是折行后的提示（锁定原因 / 这一格归哪一档 / 切档会丢旧流体）。</p>
 */
@SideOnly(Side.CLIENT)
public final class PEGTHatchGasChamberGui extends GuiContainer {

    /** 气路三态按钮：本屏唯一的一颗，id 从 1 起（本屏没有别的控件，不会与谁撞）。 */
    private static final int BUTTON_GAS_MODE = 1;

    /** 窗口边距与格子足迹，与 {@link PEGTHatchGasChamberContainer} 同一套数（井 18px、描边 1px）。 */
    private static final int EDGE = 8;
    private static final int WELL_SIDE = 18;
    private static final int WELL_BORDER = 1;

    /** 读数行：第一行在标题下 6px，行距 12px；行 5/6 是提示（最长的语言折两行），按钮带从 112 px 起，背包从 140 px 起。 */
    private static final int ROW_TOP = 22;
    private static final int ROW_STEP = 12;
    private static final int ROW_COUNT = 7;
    private static final int HINT_ROW = 5;
    private static final int HINT_ROWS = 2;
    private static final int BUTTON_TOP = 112;
    private static final int BUTTON_HEIGHT = 20;

    private static final int COLOR_PANEL = 0xC0101010;
    private static final int COLOR_WELL_EDGE = 0xFF373737;
    private static final int COLOR_WELL = 0xFF8B8B8B;
    private static final int COLOR_RULE = 0xFF404040;
    private static final int COLOR_TEXT = 0xFFFFFF;
    private static final int COLOR_BODY = 0xE0E0E0;
    private static final int COLOR_DIM = 0xA0A0A0;
    private static final int COLOR_NOTICE = 0xFFCC55;
    /** 提示行里的蓝（"检测到异常物质"）；橙是 {@link #COLOR_NOTICE}，两条都不影响产出。 */
    private static final int COLOR_INFO = 0x66CCFF;

    private final PEGTHatchGasChamberContainer container;

    public PEGTHatchGasChamberGui(PEGTHatchGasChamberContainer container) {
        super(container);
        this.container = container;
        xSize = container.guiWidth();
        ySize = container.guiHeight();
    }

    @Override
    public void initGui() {
        // 窗口尺寸来自容器（这一页只有一种尺寸，但仍然先读再交给父类算 guiLeft/guiTop）。
        xSize = container.guiWidth();
        ySize = container.guiHeight();
        super.initGui();
        buttonList.clear();
        buttonList.add(
            new GuiButton(
                BUTTON_GAS_MODE,
                guiLeft + EDGE,
                guiTop + BUTTON_TOP,
                xSize - 2 * EDGE,
                BUTTON_HEIGHT,
                pe$modeButtonLabel()));
    }

    /** 按钮每帧跟方块走：三态是服务端的答案（描述包），客户端自己算的只有"下一档"。 */
    @Override
    public void updateScreen() {
        super.updateScreen();
        for (Object object : buttonList) {
            final GuiButton button = (GuiButton) object;
            if (button.id != BUTTON_GAS_MODE) continue;
            button.enabled = !pe$forced();
            button.displayString = pe$modeButtonLabel();
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == BUTTON_GAS_MODE) {
            // 强制液态时按钮本来就是灰的；这里再挡一次，免得手搓的点击/键盘激活绕过 enabled。
            if (pe$forced()) return;
            // 同一条 op 30：下一档在本侧算（只有客户端知道按钮印的是哪一档），服务端收到的是绝对状态。
            PEGTHatchNetwork.sendOp(
                container.x(),
                container.y(),
                container.z(),
                HatchRole.AIR_INTAKE.ordinal(),
                MTEHatchProjectEBase.PE_OP_AIR_MODE,
                PeAirIntakeRules.pe$nextAirMode(pe$modeOn()));
            return;
        }
        super.actionPerformed(button);
    }

    // ---------------------------------------------------------------- readouts

    /** 方块；客户端这一侧的副本由描述包更新（容量钩子、气路模式与标记都在里面）。 */
    private MTEHatchProjectEBase pe$block() {
        return container.host();
    }

    /** 实际生效的气路模式（含角色 30 的强制液态）；看不到方块时答缺省气态。 */
    private int pe$modeOn() {
        final MTEHatchProjectEBase block = pe$block();
        return block == null ? PeAirIntakeRules.PE_AIR_MODE_DEFAULT : block.pe$airModeEffective();
    }

    /** 角色 30 是否正在把气路压成液态（与面板同一条判据：{@code pe$roleEnabled}）。 */
    private boolean pe$forced() {
        final MTEHatchProjectEBase block = pe$block();
        return block != null && block.pe$roleEnabled(HatchRole.HOT_INGOT_ZERO_COOLING);
    }

    /** 三态的一句话：气态/液态/稀有，被强制时用"液态（强制）"那一句。 */
    private String pe$modeText() {
        if (pe$forced()) return label("pe.gt.hatch.gui.air_intake_liquid_forced", "Liquid (forced)");
        switch (pe$modeOn()) {
            case PeAirIntakeRules.PE_AIR_MODE_LIQUID:
                return label("pe.gt.hatch.gui.air_intake_liquid_on", "Liquid");
            case PeAirIntakeRules.PE_AIR_MODE_RARE:
                return label("pe.gt.hatch.gui.air_intake_rare_on", "Rare");
            default:
                return label("pe.gt.hatch.gui.air_intake_gas_on", "Gas");
        }
    }

    /** 按钮文案："气路：<当前档>"；被强制时把"锁定"写进按钮本身（置灰的同时仍说得出原因）。 */
    private String pe$modeButtonLabel() {
        final String format = label("pe.gt.hatch.gui.gas_chamber_cycle", "Gas path: %s");
        return String.format(format, pe$modeText());
    }

    /**
     * 这一档会产出的流体名：与端口同一整条解析链（维度/标记 → 气路档位 → 材质）。世界或方块拿不到时答空串——
     * 描述包到达之前的某一帧里这一行只是空的，不是错误。
     */
    private String pe$outputName() {
        try {
            final World world = Minecraft.getMinecraft().theWorld;
            final MTEHatchProjectEBase block = pe$block();
            if (world == null || block == null) return "";
            final PeAirIntakeRules.Kind kind = PeAirIntakeRules
                .pe$kindFor(PeDimensionMarker.pe$token(block.pe$dimensionMarker()), world.provider.dimensionId);
            final Fluid fluid = PeAirIntakeFluids.pe$fluidFor(kind, block.pe$airModeEffective());
            return fluid == null ? "" : new FluidStack(fluid, 1).getLocalizedName();
        } catch (Throwable unresolved) {
            // 材质表被整合包改写、世界正在切换：这一行只是显示，不为一个名字崩掉（同面板那条兜底）。
            return "";
        }
    }

    /** 容量与每秒量：钩子答 -1 时印 GT++ 父类的原值（128,000 L / 5,000 L 每 20 tick），端口正是这么回落的。 */
    private int pe$capacity() {
        final MTEHatchProjectEBase block = pe$block();
        return block != null && block.pe$airIntakeCapacity() > 0 ? block.pe$airIntakeCapacity() : 128_000;
    }

    private int pe$perSecond() {
        final MTEHatchProjectEBase block = pe$block();
        return block != null && block.pe$airIntakePerSecond() > 0 ? block.pe$airIntakePerSecond() : 5_000;
    }

    /** 产哪一族气由"标记或所在维度"决定：有标记印标记名，没有标记印当前维度名。 */
    private String pe$sourceText() {
        final MTEHatchProjectEBase block = pe$block();
        if (block != null) {
            final net.minecraft.item.ItemStack marker = block.pe$dimensionMarker();
            if (marker != null) {
                return label("pe.gt.hatch.gui.gas_chamber_marker", "Marker") + ": "
                    + PeDimensionMarker.pe$name(marker);
            }
        }
        final World world = Minecraft.getMinecraft().theWorld;
        if (world == null) return label("pe.gt.hatch.gui.gas_chamber_dimension", "Dimension") + ": -";
        return label("pe.gt.hatch.gui.gas_chamber_dimension", "Dimension") + ": "
            + world.provider.getDimensionName();
    }

    /** 方块这一档的显示名（暗物质 / 红物质 / 泛银河），与面板用的是同一条 {@code HatchRole#displayName(String)}。 */
    private String pe$tierName() {
        final MTEHatchProjectEBase block = pe$block();
        return HatchRole.AIR_INTAKE.displayName(block == null ? "" : block.pe$loreBlock());
    }

    /** 存量一行：客户端在第一条进度条之前印"--"（不印一个假的 0）。 */
    private String pe$stockText() {
        final String name = label("pe.gt.hatch.gui.gas_chamber_stock", "Stock");
        final String amount = container.pe$stockKnown() ? String.valueOf(container.pe$stock()) : "--";
        return name + ": " + amount + " / " + pe$capacity() + " L";
    }

    /** 第六行：被强制时写清原因；没有标记格时说清只有泛银河带；否则说清切档会丢掉罐里的旧流体。 */
    private String pe$hintText() {
        if (pe$forced()) {
            return label(
                "pe.gt.hatch.gui.gas_chamber_forced",
                "The Zero-Cooling module is on: the gas path is locked to liquid");
        }
        if (!container.pe$markerShown()) {
            return label("pe.gt.hatch.gui.air_intake_marker_only_pan", "Only the pan-galactic tier has this slot");
        }
        return label(
            "pe.gt.hatch.gui.gas_chamber_hint",
            "The button cycles the gas path: gas / liquid / rare; switching drops the old fluid in the tank");
    }

    // ---------------------------------------------------------------- 多气直排的产物清单（PLAN §0.4 v5）

    /**
     * 这一档是不是<b>泛银河 + 稀有档</b>（多气直排，{@link MTEHatchProjectEBase#pe$airMultiRareTier()}）。
     *
     * <p>是的话页面把"存量"那一行换成本维度的<b>产物与速率清单</b>——这一档根本不进罐，存量恒 0，再印一个
     * {@code 0 / 2,000,000,000 L} 只会让玩家以为哪里堵了。暗/红两档的稀有档仍是单项稀有气进罐，页面因此逐字不变。</p>
     */
    private boolean pe$multiRare() {
        final MTEHatchProjectEBase block = pe$block();
        return block != null && block.pe$airMultiRareTier();
    }

    /**
     * 本档的<b>维度键</b>（{@code Ow}/{@code Ne}/…/DD）：标记优先、空槽按客户端所在维度。
     *
     * <p>与产出口（{@code MTEHatchProjectEBase#pe$multiRareOutlet}）是同一个纯函数
     * {@link PeAirIntakeRules#pe$dimensionKeyFor}，所以页面查到的表行与机器真正产出的那组一定相同；世界/方块拿不到的
     * 某一帧按主世界键答（与 {@code pe$dimensionKeyFor(null, 0)} 同一条兜底，不抛）。</p>
     */
    private String pe$dimensionKey() {
        final World world = Minecraft.getMinecraft().theWorld;
        final MTEHatchProjectEBase block = pe$block();
        return PeAirIntakeRules.pe$dimensionKeyFor(
            block == null ? null : PeDimensionMarker.pe$token(block.pe$dimensionMarker()),
            world == null ? 0 : world.provider.dimensionId);
    }

    /**
     * 本维度这一档的产物清单，一行一条（名字 + 速率），最多 {@link #ROW_COUNT}-1 行（行 0 让给"气路 + 来源"）。
     *
     * <p><b>表与解析链都是产出口那一份。</b>产物表问 {@link PeAirIntakeRules#pe$rareProducts(String, boolean)}
     * （维度键 → token + L/s），名字走 {@link PeAirIntakeFluids#pe$stack(String, int)} →
     * {@code FluidStack#getLocalizedName()}——与 {@code MTEHatchProjectEBase#pe$multiRareOutlet} 推进角色 5 的是同一个
     * token、同一个函数，所以"页上写的"就是"机器产出的"。气体名是 GT 自己的本地化，中文名由 GT 的语言文件给，
     * 这一页不硬编码任何一种语言。</p>
     *
     * <p><b>速率印 L/s（规格单位）。</b>机器每 20 tick 推一次、一次推的量正好等于这里的 L/s 数（
     * {@link PeAirIntakeRules.Product#perDelivery()} = 每秒数），所以页上的数字既是一秒的量也是每一拍的推送量，
     * 不必再让玩家自己乘除。<b>不</b>印每 tick 的 L 值：那是同一个数除以 20，两个数并排只会让人分不清哪个是哪个。</p>
     *
     * <p><b>空输出是正常答案。</b>20 个维度键里有 7 个（以及所有表外的键）一张产物表都没有，那时本方法答空表，
     * {@link #pe$drawRareRows()} 印"无法捕集有效成分"；{@code BF}/{@code VB} 的说明行另由
     * {@link PeAirIntakeRules#pe$rareNotes} 提供，<b>不是产物</b>。</p>
     *
     * <p>世界或方块拿不到的某一帧（描述包还没到、正在切维度）答空表，调用方画那行提示——这不是错误。</p>
     */
    private List<String> pe$productLines() {
        final List<String> lines = new ArrayList<>();
        try {
            final MTEHatchProjectEBase block = pe$block();
            if (block == null) return lines;
            final String format = label("pe.gt.hatch.gui.gas_chamber_rare_line", "%s  %s L/s");
            // 末地那一支要问 SNL：未装时整档回落到主世界那五条（表本身就已经回落，见 PeAirIntakeRules#pe$rareProducts）。
            for (final PeAirIntakeRules.Product product : PeAirIntakeRules
                .pe$rareProducts(pe$dimensionKey(), PeAirIntakeFluids.pe$snlPresent(), PeAirIntakeFluids.pe$tstPresent())) {
                lines.add(String.format(format, pe$productName(product.token), pe$number(product.perSecond)));
            }
        } catch (Throwable unresolved) {
            // 显示用的一行：材质表被整合包改写到哪种程度都不该让窗口崩掉（同 pe$outputName 的兜底）。
            return lines;
        }
        return lines;
    }

    /** 一个产物 token 的显示名：走 GT 的流体本地化；解析不出来时印"没有这条材质"，而不是一个空字符串。 */
    private String pe$productName(String token) {
        try {
            final FluidStack stack = PeAirIntakeFluids.pe$stack(token, 1);
            if (stack != null) return stack.getLocalizedName();
        } catch (Throwable unresolved) {
            // 落到下面那一行：名字缺失不该是一屏异常。
        }
        return String.format(label("pe.gt.hatch.gui.gas_chamber_rare_missing", "%s (no material)"), token);
    }

    /**
     * 千分位。<b>固定 {@link Locale#ROOT}</b>：{@code String.format} 不带 locale 时按运行环境的默认 locale 走，某些
     * 语言下十进制分隔符会变成点或窄空格，同一台服上两个人看到的数字就不一样了。
     */
    private static String pe$number(int value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    // ---------------------------------------------------------------- drawing

    /** 一格背后的井：与 {@code PEGTHatchPatternGui#pe$drawWell} 同一个足迹与颜色，两个窗口的格子看起来一样。 */
    private void pe$drawWell(int x, int y) {
        drawRect(
            x - WELL_BORDER,
            y - WELL_BORDER,
            x - WELL_BORDER + WELL_SIDE,
            y - WELL_BORDER + WELL_SIDE,
            COLOR_WELL_EDGE);
        drawRect(x, y, x + WELL_SIDE - 2 * WELL_BORDER, y + WELL_SIDE - 2 * WELL_BORDER, COLOR_WELL);
    }

    /**
     * 面板、两条分隔线与每一格背后的井。
     *
     * <p><b>绝对坐标。</b>{@code GuiContainer.drawScreen} 在调用这一层时还没有按 (guiLeft, guiTop) 平移；下面的
     * {@link #drawGuiContainerForegroundLayer(int, int)} 与物品那一遍才是平移过的，所以这里每一项都自己加上
     * guiLeft/guiTop（与 {@code PEGTHatchPatternGui} 同一套写法）。</p>
     */
    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        drawRect(guiLeft, guiTop, guiLeft + xSize, guiTop + ySize, COLOR_PANEL);
        // 标题下一条、按钮带上一条：这一页只有两块（读数 / 背包），没有它俩字会读成一片。
        drawRect(guiLeft + EDGE, guiTop + 16, guiLeft + xSize - EDGE, guiTop + 17, COLOR_RULE);
        drawRect(guiLeft + EDGE, guiTop + BUTTON_TOP - 4, guiLeft + xSize - EDGE, guiTop + BUTTON_TOP - 3, COLOR_RULE);
        for (Object object : container.inventorySlots) {
            final Slot slot = (Slot) object;
            if (slot.xDisplayPosition < 0) continue;
            pe$drawWell(guiLeft + slot.xDisplayPosition, guiTop + slot.yDisplayPosition);
        }
    }

    /**
     * 标题、六行读数与标记格的标签。坐标是窗口内的（本层已被 guiLeft/guiTop 平移）。
     *
     * <p>六行按 {@link #ROW_COUNT} 固定编号，最后一行是提示（强制锁定 / 只有泛银河带标记格 / 切档会丢旧流体），
     * 所以一页永远读完一个意思就结束，不会因为多一句把按钮或背包顶出窗口。</p>
     *
     * <p><b>两个分支。</b>普通档（含暗/红两档的稀有档）是下面那一串读数与两行提示；泛银河 + 稀有档（多气直排）走
     * {@link #pe$drawRareRows()}——那一档不进罐，存量恒 0，所以"存量/容量/当前产出"三行整块换成产物清单。</p>
     */
    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        fontRendererObj.drawString(label("pe.gt.hatch.gui.gas_chamber_title", "Gas Chamber"), EDGE, 6, COLOR_TEXT);
        // 右端是这一档方块自己的名字（暗物质/红物质/泛银河三档各一句，与面板同一套键）：三档共用一个窗口 id，
        // 不给名字的话玩家分不出自己开的是哪一档。
        final String tier = pe$tierName();
        fontRendererObj.drawString(
            tier,
            xSize - EDGE - fontRendererObj.getStringWidth(tier),
            6,
            COLOR_DIM);
        // 多气直排（PLAN §0.4 v5）：泛银河 + 稀有档把"存量"那一行换成产物清单，其余行让位。
        // 行 0 由两个分支各自画：稀有档那一句还要带上"这一档是哪个维度"，普通档只印气路本身。
        if (pe$multiRare()) {
            pe$drawRareRows();
            pe$drawMarkerLabel();
            return;
        }
        pe$drawRow(0, label("pe.gt.hatch.gui.gas_chamber_path", "Gas path") + ": " + pe$modeText(),
            pe$forced() ? COLOR_NOTICE : COLOR_BODY);
        pe$drawRow(
            1,
            String.format(label("pe.gt.hatch.gui.air_intake_output", "Producing: %s"), pe$outputName()),
            COLOR_BODY);
        pe$drawRow(
            2,
            label("pe.gt.hatch.gui.air_intake_capacity", "Capacity") + ": " + pe$capacity() + " L, " + pe$perSecond()
                + " L/s",
            COLOR_BODY);
        pe$drawRow(3, pe$stockText(), COLOR_BODY);
        pe$drawRow(4, pe$sourceText(), COLOR_BODY);
        // 提示折成两行再画：中文一句、英文两句，两种语言下都读得完；行数上限就是 {@link #HINT_ROWS}，多出来的
        // 那一行不画（这一页的预算在按钮带与背包之间只有两行）。
        final int hintColor = pe$forced() ? COLOR_NOTICE : COLOR_DIM;
        final List<String> hint = PeTextWrap.wrap(pe$hintText(), container.pe$textWidth(), pe$measure());
        for (int row = 0; row < hint.size() && row < HINT_ROWS; row++) {
            pe$drawRow(HINT_ROW + row, hint.get(row), hintColor);
        }
        // 标记格的标签写在井的<b>下面</b>、与井同一条右边缘：写在左边会与第一行读数抢那 200px，写在下面则正好用上
        // 玩家背包上方那条空隙。标签与井同宽 18px 的位置由容器给，所以这块屏幕不需要再猜"这一格在哪"。
        pe$drawMarkerLabel();
    }

    /**
     * 多气直排的读数区：行 1 起一行一条产物（名字 + L/s），然后是本维度的提示行，最多 {@link #ROW_COUNT} 行。
     *
     * <p>"存量"与"容量"两行在这一档没有意义（罐永远空着，也不再按期灌满），所以<b>整块让给清单</b>而不是在它们旁边
     * 挤一行。"这一档是哪个维度"的信息并到行 0 的"气路"那一句后面：那一行本来只印"稀有"，加上来源之后仍然只占一行，
     * 折行会把它顶到产物第一条上。</p>
     *
     * <p><b>产物为空时印"无法捕集有效成分"</b>（{@code pe.gt.hatch.gui.gas_chamber_rare_none}）：那是 7 个空输出
     * 维度与所有表外键的正常答案，不是"材质没解析出来"。提示行（橙/蓝/灰）画在产物之后，
     * {@code BF} 的"悖论"与 {@code VB} 的"离子化大气"因此在空输出维度上也看得见——它们是说明，不是产物。</p>
     */
    private void pe$drawRareRows() {
        pe$drawRow(0, label("pe.gt.hatch.gui.gas_chamber_path", "Gas path") + ": " + pe$modeText() + "  "
            + pe$sourceText(), COLOR_BODY);
        final List<String> products = pe$productLines();
        int row = 1;
        if (products.isEmpty()) {
            pe$drawRow(row++, label(
                "pe.gt.hatch.gui.gas_chamber_rare_none",
                "No usable component can be captured on this dimension"), COLOR_DIM);
        } else {
            for (int i = 0; i < products.size() && row < ROW_COUNT; i++) {
                pe$drawRow(row++, products.get(i), COLOR_BODY);
            }
        }
        pe$drawNoteRows(row);
    }

    /**
     * 提示行（橙/蓝/灰），从 {@code firstRow} 起一行一条，越界就停。
     *
     * <p><b>提示不影响产出。</b>文字全部来自语言文件（{@code pe.gt.hatch.gui.gas_chamber_note_<token>}，中英双份），
     * 颜色由 {@link PeAirIntakeRules.Note#color} 决定：橙 = "表面溅射现象明显"、蓝 = "检测到异常物质"、灰 = 说明
     * （"悖论" / "离子化大气"）。本页只是多印几行，{@code PeAirIntakeRules#pe$rareProducts} 一条都不因此改变。</p>
     */
    private void pe$drawNoteRows(int firstRow) {
        int row = firstRow;
        for (final PeAirIntakeRules.Note note : PeAirIntakeRules.pe$rareNotes(pe$dimensionKey())) {
            // 产物已经占满（漆黑世界的 28 条）就停下：提示不是关键读数，宁可看不见也不压到标记格标签。
            if (row >= ROW_COUNT) return;
            pe$drawRow(row, pe$noteText(note), pe$noteColor(note.color));
            row++;
        }
    }

    /** 一条提示行的文字：键是 {@code pe.gt.hatch.gui.gas_chamber_note_<token>}，缺翻译时退回 token 本身（不硬编码中文）。 */
    private static String pe$noteText(PeAirIntakeRules.Note note) {
        return label("pe.gt.hatch.gui.gas_chamber_note_" + note.token, note.token);
    }

    /** {@link PeAirIntakeRules#NOTE_COLOR_ORANGE} / {@code blue} / 其余 → 本页的三个颜色常量。 */
    private static int pe$noteColor(String color) {
        if (PeAirIntakeRules.NOTE_COLOR_BLUE.equals(color)) return COLOR_INFO;
        if (PeAirIntakeRules.NOTE_COLOR_ORANGE.equals(color)) return COLOR_NOTICE;
        return COLOR_DIM;
    }

    /** 标记格下面那一个词（"标记格"）。两个绘制分支共用，免得一边有标签一边没有。 */
    private void pe$drawMarkerLabel() {
        if (!container.pe$markerShown()) return;
        final String marker = label("pe.gt.hatch.gui.air_intake_marker", "Marker");
        fontRendererObj.drawString(
            marker,
            container.markerX() + WELL_SIDE - fontRendererObj.getStringWidth(marker),
            container.markerY() + WELL_SIDE + 2,
            COLOR_DIM);
    }

    /** 一行读数：超过 {@link PEGTHatchGasChamberContainer#pe$textWidth()} 的部分裁掉（有标记格时给右上角让路）。 */
    private void pe$drawRow(int row, String text, int color) {
        if (row < 0 || row >= ROW_COUNT) return;
        fontRendererObj.drawString(
            fontRendererObj.trimStringToWidth(text, container.pe$textWidth()),
            container.textX(),
            ROW_TOP + row * ROW_STEP,
            color);
    }

    /** 折行用的量宽口径：与绘制同一个 {@code fontRendererObj}，所以"量得下"与"画得下"不会答两样。 */
    private static PeTextWrap.Measure pe$measure() {
        return new PeTextWrap.Measure() {

            @Override
            public int widthOf(String text) {
                return Minecraft.getMinecraft().fontRenderer.getStringWidth(text);
            }
        };
    }

    /** 翻译三态同 {@code PEGTHatchPatternGui#label}：没有翻译（键等于返回值）时用英文兜底。 */
    private static String label(String key, String fallback) {
        final String text = StatCollector.translateToLocal(key);
        return text == null || text.isEmpty() || key.equals(text) ? fallback : text;
    }
}
