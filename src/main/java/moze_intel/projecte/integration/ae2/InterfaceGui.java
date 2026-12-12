package moze_intel.projecte.integration.ae2;

import java.util.Arrays;
import java.util.Collections;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import appeng.api.config.AdvancedBlockingMode;
import appeng.api.config.FuzzyMode;
import appeng.api.config.InsertionMode;
import appeng.api.config.LockCraftingMode;
import appeng.api.config.Settings;
import appeng.api.config.Upgrades;
import appeng.api.config.YesNo;
import appeng.client.gui.implementations.GuiUpgradeable;
import appeng.client.gui.widgets.GuiImgButton;
import appeng.client.gui.widgets.GuiSimpleImgButton;
import appeng.client.gui.widgets.GuiTabButton;
import appeng.client.gui.widgets.GuiToggleButton;
import appeng.core.AELog;
import appeng.core.localization.ButtonToolTips;
import appeng.core.localization.GuiColors;
import appeng.core.localization.GuiText;
import appeng.core.sync.GuiBridge;
import appeng.core.sync.network.NetworkHandler;
import appeng.core.sync.packets.PacketConfigButton;
import appeng.core.sync.packets.PacketInventoryAction;
import appeng.core.sync.packets.PacketSwitchGuis;
import appeng.core.sync.packets.PacketValueConfig;
import appeng.helpers.InventoryAction;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

/**
 * AE2's interface GUI (695 appeng/client/gui/implementations/GuiInterface.java) on top of {@link InterfaceContainer},
 * i.e. the same priority tab, blocking/insertion/optimization/terminal/fuzzy/advanced-blocking/lock-crafting buttons and
 * the same four upgrade slots, plus the page controls for the tier sized pattern book.
 *
 * <p>It extends {@link GuiUpgradeable} instead of GuiInterface because GuiInterface only offers a constructor that
 * builds its own plain ContainerInterface (695 GuiInterface:56-59), while GuiUpgradeable keeps the container in a final
 * protected field (695 GuiUpgradeable:55, :68-72) that the button state is read back from. Every interface specific
 * button below is a verbatim copy of 695 GuiInterface:62-144 / :206-271, so the widget set and its behaviour stay AE2's.
 *
 * <p>On top of that sits the AE2FC fluid half of a dual interface: when the host is an ae2fc dual host the tab at
 * {@code guiLeft + 132} (ae2fc GuiDualInterface:73-80) opens {@link InterfaceFluidGui}, ae2fc's own fluid screen, over
 * an ae2fc container (see {@link InterfaceContainer#doAction}). Without AE2FC the tab, the id and both files of that
 * half stay unreachable, so this screen is exactly what it was.
 *
 * <p>The part form has one control AE2 does not: the push face picker of the Yuheng ME interface. The left hand
 * settings column carries a trigger under its last widget and, once it is clicked, the six cells of {@link PeFacePanel}
 * open left of it, outside the panel (the panel itself has no free strip, see {@link #pePanelX()}); a picked face
 * travels to the server as {@link InterfaceContainer#FACE_TARGET} on AE2's own container action packet. The block form
 * keeps the screen it always had, because {@link InterfaceContainer#peMountFace} is -1 there.
 */
@SideOnly(Side.CLIENT)
public final class InterfaceGui extends GuiUpgradeable {

    /** The grey guis/interface.png paints its panel with, used for the strip the page controls sit on. */
    private static final int PANEL = 0xFFC6C6C6;
    /** Border and label colours of the self drawn push face controls, same convention as the page strip. */
    private static final int EDGE = 0xFF8B8B8B;
    private static final int HOVER = 0xFFDEDEDE;
    private static final int CHOSEN = 0xFF9ACD6A;
    private static final int LABEL = 0xFF404040;
    /**
     * Trigger button of the push face picker: the left hand settings column, right under its last widget. That column
     * runs from {@code guiTop + 8} in steps of 18 (see {@link #addButtons()}), so the eighth button sits at
     * {@code guiTop + 134} and - AE2's {@link GuiImgButton}/{@link GuiSimpleImgButton}/{@link GuiToggleButton} are all
     * 16x16 - ends at {@code guiTop + 150}; 154 leaves the gap and is empty for good.
     *
     * <p>The right hand band is no option: its upgrade strip is drawn over (177,0)-(212,86), this screen's page blocks
     * take (177,86)-(211,114) and (177,116)-(211,146), and a network tool's toolbox covers (178,121)-(246,189) or
     * (178,114)-(282,218) for the advanced one, with its slots at x=186 downwards. Nothing of that reaches the left
     * column, so the trigger lives there.</p>
     */
    private static final int PE_BUTTON_X = -18, PE_BUTTON_Y = 154, PE_BUTTON_WIDTH = 18, PE_BUTTON_HEIGHT = 18;
    /**
     * The popup and its title row live outside the panel, because inside it there is no free strip at all: the config
     * row sits at y=15..31, the return row at 33..49, the pattern grid at 54..125 and the player inventory - 695
     * ContainerUpgradeable:119 binds it at 211-82 - at 128..205, all of them spanning x=7..169. {@link #pePanelX()} and
     * {@link #pePanelY()} therefore compute the anchor, and both the drawing and the hit test ask them.
     */
    /** Title row above the six cells; {@link PeFacePanel} describes the cells alone. */
    private static final int PE_PANEL_HEADER = 10;

    private final InterfaceContainer container;
    private GuiTabButton ifacePriority;
    /** Only present for a host with AE2FC's fluid half; see {@link #addButtons()}. */
    private GuiTabButton ifaceFluid;
    private GuiImgButton ifaceBlockMode;
    private GuiImgButton ifaceSmartBlockMode;
    private GuiToggleButton ifaceTerminalMode;
    private GuiImgButton ifaceInsertionMode;
    private GuiSimpleImgButton ifaceDoublePatterns;
    private GuiToggleButton ifacePatternOptimization;
    private GuiImgButton ifaceAdvancedBlockingMode;
    private GuiImgButton ifaceLockCraftingMode;
    private GuiImgButton ifaceFuzzyMode;
    private GuiSimpleImgButton previousPage;
    private GuiSimpleImgButton nextPage;
    private GuiSimpleImgButton previousReturnPage;
    private GuiSimpleImgButton nextReturnPage;
    private int page;
    private int returnPage;
    /** True while the six cell popup is up; it is modal, see {@link #mouseClicked(int, int, int)}. */
    private boolean pePanelOpen;

    public InterfaceGui(InterfaceContainer container) {
        super(container);
        this.container = container;
        // 695 GuiInterface:58: the interface panel is 211 tall (695 ContainerInterface:117-120).
        this.ySize = 211;
    }

    /**
     * The page arrows are AE2's own states.png icons: 695 GuiImgButton:205-216 maps RelativeDirection.LEFT to icon 51 and
     * RIGHT to icon 50, and 695 GuiSimpleImgButton:16-25 with :41-50 draws exactly such an index off guis/states.png
     * (decoding that sheet shows 51 as a left pointing and 50 as a right pointing arrow). GuiSimpleImgButton is also
     * what 695 GuiInterface:100-102 uses for the icon only button of this very GUI, empty tooltip included; the page
     * counter beside them carries the information.
     */
    @Override
    public void initGui() {
        super.initGui();
        this.previousPage = new GuiSimpleImgButton(this.guiLeft + 177, this.guiTop + 88, 51,
                StatCollector.translateToLocal("pe.ae.interface.pattern.previous"));
        this.nextPage = new GuiSimpleImgButton(this.guiLeft + 195, this.guiTop + 88, 50,
                StatCollector.translateToLocal("pe.ae.interface.pattern.next"));
        this.buttonList.add(this.previousPage);
        this.buttonList.add(this.nextPage);
        // Second pager of the same strip, one row below the pattern pager: the return area is paged the same way.
        this.previousReturnPage = new GuiSimpleImgButton(this.guiLeft + 177, this.guiTop + 118, 51,
                StatCollector.translateToLocal("pe.ae.interface.return.previous"));
        this.nextReturnPage = new GuiSimpleImgButton(this.guiLeft + 195, this.guiTop + 118, 50,
                StatCollector.translateToLocal("pe.ae.interface.return.next"));
        this.buttonList.add(this.previousReturnPage);
        this.buttonList.add(this.nextReturnPage);
        this.showPage(this.page);
        this.showReturnPage(this.returnPage);
    }

    /** Copy of 695 GuiInterface:62-144; the field names only differ so they cannot hide GuiUpgradeable's own widgets. */
    @Override
    protected void addButtons() {
        this.ifacePriority = new GuiTabButton(
                this.guiLeft + 154,
                this.guiTop,
                2 + 4 * 16,
                GuiText.Priority.getLocal(),
                itemRender);
        this.buttonList.add(this.ifacePriority);

        // The switch to the fluid half of a dual interface, in the same spot and with the same tooltip as ae2fc's own
        // interface screen (ae2fc GuiDualInterface:73-80), so the pair behaves like the one it mirrors. ae2fc's lang
        // key is used instead of a new one because the button only exists while AE2FC is loaded.
        ItemStack fluidIcon = this.container.fluidHalf && this.container.hostTile != null
                ? AEBlock.stack(this.container.hostTile, "interface")
                : null;
        if (fluidIcon != null) {
            this.ifaceFluid = new GuiTabButton(
                    this.guiLeft + 132,
                    this.guiTop,
                    fluidIcon,
                    StatCollector.translateToLocal("ae2fc.tooltip.switch_fluid_interface"),
                    itemRender);
            this.buttonList.add(this.ifaceFluid);
        }

        int offset = 8;

        this.ifaceBlockMode = new GuiImgButton(this.guiLeft - 18, this.guiTop + offset, Settings.BLOCK, YesNo.NO);
        this.buttonList.add(this.ifaceBlockMode);
        this.ifaceSmartBlockMode = new GuiImgButton(
                this.guiLeft - 36,
                this.guiTop + offset,
                Settings.SMART_BLOCK,
                YesNo.NO);
        this.buttonList.add(this.ifaceSmartBlockMode);

        offset += 18;

        this.ifaceTerminalMode = new GuiToggleButton(
                this.guiLeft - 18,
                this.guiTop + offset,
                84,
                85,
                GuiText.InterfaceTerminal.getLocal(),
                GuiText.InterfaceTerminalHint.getLocal());
        this.buttonList.add(this.ifaceTerminalMode);

        offset += 18;

        this.ifaceInsertionMode = new GuiImgButton(
                this.guiLeft - 18,
                this.guiTop + offset,
                Settings.INSERTION_MODE,
                InsertionMode.DEFAULT);
        this.buttonList.add(this.ifaceInsertionMode);

        offset += 18;

        this.ifaceDoublePatterns = new GuiSimpleImgButton(this.guiLeft - 18, this.guiTop + offset, 71, "");
        this.ifaceDoublePatterns.enabled = false;
        this.buttonList.add(this.ifaceDoublePatterns);

        offset += 18;

        this.ifacePatternOptimization = new GuiToggleButton(
                this.guiLeft - 18,
                this.guiTop + offset,
                178,
                194,
                GuiText.PatternOptimization.getLocal(),
                GuiText.PatternOptimizationHint.getLocal());
        this.buttonList.add(this.ifacePatternOptimization);

        offset += 18;

        this.ifaceAdvancedBlockingMode = new GuiImgButton(
                this.guiLeft - 18,
                this.guiTop + offset,
                Settings.ADVANCED_BLOCKING_MODE,
                AdvancedBlockingMode.DEFAULT);
        this.ifaceAdvancedBlockingMode.visible = this.bc.getInstalledUpgrades(Upgrades.ADVANCED_BLOCKING) > 0;
        this.buttonList.add(this.ifaceAdvancedBlockingMode);

        offset += 18;

        this.ifaceLockCraftingMode = new GuiImgButton(
                this.guiLeft - 18,
                this.guiTop + offset,
                Settings.LOCK_CRAFTING_MODE,
                LockCraftingMode.NONE);
        this.ifaceLockCraftingMode.visible = this.bc.getInstalledUpgrades(Upgrades.LOCK_CRAFTING) > 0;
        this.buttonList.add(this.ifaceLockCraftingMode);

        offset += 18;

        this.ifaceFuzzyMode = new GuiImgButton(
                this.guiLeft - 18,
                this.guiTop + offset,
                Settings.FUZZY_MODE,
                FuzzyMode.IGNORE_ALL);
        this.ifaceFuzzyMode.visible = this.bc.getInstalledUpgrades(Upgrades.FUZZY) > 0;
        this.buttonList.add(this.ifaceFuzzyMode);
    }

    /** Copy of 695 GuiInterface:146-192, plus the page counter of the pattern book. */
    @Override
    public void drawFG(int offsetX, int offsetY, int mouseX, int mouseY) {
        if (this.ifaceBlockMode != null) {
            this.ifaceBlockMode.set(this.container.getBlockingMode());
        }
        if (this.ifaceSmartBlockMode != null) {
            this.ifaceSmartBlockMode.set(this.container.getSmartBlockingMode());
        }

        if (this.ifaceTerminalMode != null) {
            this.ifaceTerminalMode.setState(this.container.getInterfaceTerminalMode() == YesNo.YES);
        }

        if (this.ifaceInsertionMode != null) {
            this.ifaceInsertionMode.set(this.container.getInsertionMode());
        }

        if (this.ifaceDoublePatterns != null) {
            this.ifaceDoublePatterns.enabled = this.container.isAllowedToMultiplyPatterns;
            if (this.ifaceDoublePatterns.enabled) this.ifaceDoublePatterns.setTooltip(
                    ButtonToolTips.DoublePatterns.getLocal() + "\n" + ButtonToolTips.DoublePatternsHint.getLocal());
            else this.ifaceDoublePatterns.setTooltip(
                    ButtonToolTips.DoublePatterns.getLocal() + "\n" + ButtonToolTips.OptimizePatternsNoReq.getLocal());
        }

        if (this.ifacePatternOptimization != null) {
            this.ifacePatternOptimization.setState(this.container.getPatternOptimization() == YesNo.YES);
        }

        if (this.ifaceAdvancedBlockingMode != null) {
            this.ifaceAdvancedBlockingMode.set(this.container.getAdvancedBlockingMode());
        }

        if (this.ifaceLockCraftingMode != null) {
            this.ifaceLockCraftingMode.set(this.container.getLockCraftingMode());
        }

        if (this.ifaceFuzzyMode != null) {
            this.ifaceFuzzyMode.set(this.container.getFuzzyMode());
        }

        String title = this.getGuiDisplayName(GuiText.Interface.getLocal());
        if (this.container.returnUnlimited) {
            // The unlimited tier has nothing to page; say what its nine slots are instead of paging them.
            title = title + " (" + StatCollector.translateToLocal("pe.ae.interface.return_direct") + ")";
        }
        this.fontRendererObj.drawString(title, 8, 6, GuiColors.InterfaceTitle.getColor());
        this.fontRendererObj.drawString(
                (this.page + 1) + "/" + this.container.pages,
                181,
                104,
                GuiColors.InterfaceTitle.getColor());
        if (this.container.returnPages > 1) {
            this.fontRendererObj.drawString(
                    (this.returnPage + 1) + "/" + this.container.returnPages,
                    181,
                    136,
                    GuiColors.InterfaceTitle.getColor());
        }
        // After the page counters, so the popup and its tooltip are the last thing drawn over this panel.
        this.drawPushFace(offsetX, offsetY, mouseX, mouseY);
    }

    /**
     * 695 GuiUpgradeable:161-184 paints only the left 177 columns of the panel (695 GuiUpgradeable:166), so the strip
     * the page controls sit on is filled here instead of with another GUI texture.
     */
    @Override
    public void drawBG(int offsetX, int offsetY, int mouseX, int mouseY) {
        super.drawBG(offsetX, offsetY, mouseX, mouseY);
        drawRect(offsetX + 177, offsetY + 86, offsetX + 211, offsetY + 114, PANEL);
        if (this.container.returnPages > 1) {
            drawRect(offsetX + 177, offsetY + 116, offsetX + 211, offsetY + 146, PANEL);
        }
    }

    /** 695 GuiInterface:194-203 picks the texture from the capacity cards; this container always shows four rows. */
    @Override
    protected String getBackground() {
        return "guis/interface.png";
    }

    @Override
    protected void actionPerformed(GuiButton btn) {
        if (btn == this.previousPage) {
            this.showPage(isShiftKeyDown() ? 0 : this.page - 1);
            return;
        }
        if (btn == this.nextPage) {
            this.showPage(isShiftKeyDown() ? this.container.pages - 1 : this.page + 1);
            return;
        }
        if (btn == this.previousReturnPage) {
            this.showReturnPage(isShiftKeyDown() ? 0 : this.returnPage - 1);
            return;
        }
        if (btn == this.nextReturnPage) {
            this.showReturnPage(isShiftKeyDown() ? this.container.returnPages - 1 : this.returnPage + 1);
            return;
        }

        if (btn == this.ifaceFluid) {
            // 695 PacketInventoryAction is the only client to server request AE2 routes to the open container
            // (695 PacketInventoryAction:172), which is this one while the item half is up; the slot field carries the
            // switch sentinel instead of a slot (InterfaceContainer:SWITCH_FLUID).
            try {
                NetworkHandler.instance.sendToServer(new PacketInventoryAction(
                        InventoryAction.PICKUP_OR_SET_DOWN,
                        InterfaceContainer.SWITCH_FLUID,
                        0L));
            } catch (Throwable e) {
                AELog.debug(e);
            }
            return;
        }

        super.actionPerformed(btn);

        final boolean backwards = Mouse.isButtonDown(1);

        if (btn == this.ifacePriority) {
            NetworkHandler.instance.sendToServer(new PacketSwitchGuis(GuiBridge.GUI_PRIORITY));
        }

        if (btn == this.ifaceTerminalMode) {
            NetworkHandler.instance.sendToServer(new PacketConfigButton(Settings.INTERFACE_TERMINAL, backwards));
        }

        if (btn == this.ifaceBlockMode) {
            NetworkHandler.instance.sendToServer(new PacketConfigButton(this.ifaceBlockMode.getSetting(), backwards));
        }
        if (btn == this.ifaceSmartBlockMode) {
            NetworkHandler.instance
                    .sendToServer(new PacketConfigButton(this.ifaceSmartBlockMode.getSetting(), backwards));
        }

        if (btn == this.ifaceInsertionMode) {
            NetworkHandler.instance
                    .sendToServer(new PacketConfigButton(this.ifaceInsertionMode.getSetting(), backwards));
        }

        if (btn == this.ifaceDoublePatterns) {
            try {
                int val = Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) ? 1 : 0;
                if (backwards) val |= 0b10;
                NetworkHandler.instance
                        .sendToServer(new PacketValueConfig("Interface.DoublePatterns", String.valueOf(val)));
            } catch (final Throwable e) {
                AELog.debug(e);
            }
        }

        if (btn == this.ifacePatternOptimization) {
            NetworkHandler.instance.sendToServer(new PacketConfigButton(Settings.PATTERN_OPTIMIZATION, backwards));
        }

        if (btn == this.ifaceAdvancedBlockingMode) {
            NetworkHandler.instance
                    .sendToServer(new PacketConfigButton(this.ifaceAdvancedBlockingMode.getSetting(), backwards));
        }

        if (btn == this.ifaceLockCraftingMode) {
            NetworkHandler.instance
                    .sendToServer(new PacketConfigButton(this.ifaceLockCraftingMode.getSetting(), backwards));
        }

        if (btn == this.ifaceFuzzyMode) {
            NetworkHandler.instance.sendToServer(new PacketConfigButton(this.ifaceFuzzyMode.getSetting(), backwards));
        }
    }

    @Override
    public void handleMouseInput() {
        final int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            // Use GuiScreen's same scaled event coordinates. Returning before super also precedes NEI's injected wheel
            // dispatch in GuiContainer, so a pager notch cannot become a slot transfer or AE2's Shift+wheel roll.
            final int mouseX = Mouse.getEventX() * this.width / this.mc.displayWidth;
            final int mouseY = this.height - Mouse.getEventY() * this.height / this.mc.displayHeight - 1;
            if (this.pePageWheel(mouseX, mouseY, wheel)) return;
        }
        super.handleMouseInput();
    }

    /** Copy of 695 GuiInterface:259-271. */
    @Override
    protected void handleButtonVisibility() {
        super.handleButtonVisibility();
        if (this.ifaceAdvancedBlockingMode != null) {
            this.ifaceAdvancedBlockingMode
                    .setVisibility(this.bc.getInstalledUpgrades(Upgrades.ADVANCED_BLOCKING) > 0);
        }
        if (this.ifaceLockCraftingMode != null) {
            this.ifaceLockCraftingMode.setVisibility(this.bc.getInstalledUpgrades(Upgrades.LOCK_CRAFTING) > 0);
        }
        if (this.ifaceFuzzyMode != null) {
            this.ifaceFuzzyMode.setVisibility(this.bc.getInstalledUpgrades(Upgrades.FUZZY) > 0);
        }
    }

    /**
     * The pages that are not current are parked off the panel (InterfaceContainer.HIDDEN); skipping them here keeps up
     * to ten pages of slots out of the render loop (minecraft-src GuiContainer calls this once per slot, 695
     * AEBaseGui:1024-1026 forwards it to the AE2 slot renderer).
     */
    @Override
    public void func_146977_a(Slot slot) {
        if (slot.xDisplayPosition < 0 || slot.yDisplayPosition < 0) return;
        super.func_146977_a(slot);
    }

    private void showPage(int page) {
        this.page = Math.max(0, Math.min(this.container.pages - 1, page));
        this.container.showPage(this.page);
        if (this.previousPage != null) this.previousPage.enabled = this.page > 0;
        if (this.nextPage != null) this.nextPage.enabled = this.page < this.container.pages - 1;
    }

    /** Same contract as {@link #showPage(int)}; a single page (or the unlimited tier) keeps both arrows hidden. */
    private void showReturnPage(int page) {
        this.returnPage = Math.max(0, Math.min(this.container.returnPages - 1, page));
        this.container.showReturnPage(this.returnPage);
        if (this.previousReturnPage != null) {
            this.previousReturnPage.visible = this.container.returnPages > 1;
            this.previousReturnPage.enabled = this.returnPage > 0;
        }
        if (this.nextReturnPage != null) {
            this.nextReturnPage.visible = this.container.returnPages > 1;
            this.nextReturnPage.enabled = this.returnPage < this.container.returnPages - 1;
        }
    }

    private boolean pePageWheel(int x, int y, int wheel) {
        final int localX = x - this.guiLeft;
        final int localY = y - this.guiTop;
        if (this.pePanelOpen) {
            final int panelX = this.pePanelX();
            final int panelY = this.pePanelY();
            return localX >= panelX && localX < panelX + PeFacePanel.WIDTH
                    && localY >= panelY && localY < panelY + PE_PANEL_HEADER + PeFacePanel.HEIGHT;
        }
        // Shift+wheel over slots remains AE2/NEI's item shortcut; this GUI claims only plain-wheel page navigation.
        if (isShiftKeyDown() || isCtrlKeyDown() || Keyboard.isKeyDown(Keyboard.KEY_LMENU)
                || Keyboard.isKeyDown(Keyboard.KEY_RMENU)) return false;
        if (localX < 7 || localX >= 169) return false;
        if (localY >= 54 && localY < 126 && this.container.pages > 1) {
            this.showPage(this.page + (wheel < 0 ? 1 : -1));
            return true;
        }
        if (localY >= 33 && localY < 50 && this.container.returnPages > 1) {
            this.showReturnPage(this.returnPage + (wheel < 0 ? 1 : -1));
            return true;
        }
        return false;
    }

    /**
     * Escape closes the push face popup before it closes the screen, the same precedence the terminal's panels have;
     * everything else is 695 GuiScreen/GuiContainer's own key handling, unchanged.
     */
    @Override
    protected void keyTyped(char typedChar, int keyCode) {
        if (keyCode == Keyboard.KEY_ESCAPE && this.pePanelOpen) {
            this.pePanelOpen = false;
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    /**
     * The push face picker is modal while it is open: every click is resolved here and none of it reaches the pattern
     * or inventory slots the popup is drawn over. A click on one of the six cells sends that face, any other click -
     * the trigger included - just closes the popup. While it is closed only the trigger reacts; every other click is
     * AE2's own.
     */
    @Override
    protected void mouseClicked(int xCoord, int yCoord, int btn) {
        if (this.pePickerVisible()) {
            final int mx = xCoord - this.guiLeft;
            final int my = yCoord - this.guiTop;
            if (this.pePanelOpen) {
                final int face = PeFacePanel.faceAt(mx - this.pePanelX(), my - this.pePanelY() - PE_PANEL_HEADER);
                this.pePanelOpen = false;
                if (face >= 0) this.peSendFace(face);
                return;
            }
            if (peTriggerContains(mx, my)) {
                this.pePanelOpen = true;
                return;
            }
        }
        super.mouseClicked(xCoord, yCoord, btn);
    }

    /** A popup that eats clicks must not let a drag place items into the slots it is drawn over either. */
    @Override
    protected void mouseClickMove(int xCoord, int yCoord, int btn, long held) {
        if (this.pePanelOpen) return;
        super.mouseClickMove(xCoord, yCoord, btn, held);
    }

    /**
     * Sends one picked face to the server on AE2's existing container action channel: 695 PacketInventoryAction:172
     * hands the action, the slot and the id to the open container's {@code doAction}, which is this container, and
     * {@link InterfaceContainer#FACE_TARGET} tells it the id is a face and not a slot. Nothing is sent from a draw call.
     */
    private void peSendFace(int face) {
        try {
            NetworkHandler.instance.sendToServer(new PacketInventoryAction(
                    InventoryAction.PICKUP_OR_SET_DOWN, InterfaceContainer.FACE_TARGET, (long) face));
        } catch (Throwable e) {
            AELog.debug(e);
        }
    }

    /**
     * The face the picker shows and highlights: the stored pick, or the face an unset pick falls back to. Negative for
     * every host without a push face (the block form, where {@link InterfaceContainer#peMountFace} is -1), and that
     * single test is what keeps the block form's screen exactly what it was.
     */
    private int peShownFace() {
        if (this.container.peMountFace < 0) return -1;
        return this.container.peFaceTarget >= 0 ? this.container.peFaceTarget : this.container.peMountFace;
    }

    /**
     * Whether the picker exists on this screen at all: only for a host that has a push face, i.e. the part form. The
     * block form keeps the screen it always had, and nothing else - a network tool in the player's inventory included -
     * takes the trigger away, which is why it sits in the left column where no toolbox can reach it.
     */
    private boolean pePickerVisible() {
        return this.peShownFace() >= 0;
    }

    /** Localised name of one face; the six keys are PeFacePanel's, the GUI only translates them. */
    private String peFaceName(int face) {
        final String key = PeFacePanel.langKey(face);
        return key == null ? "" : StatCollector.translateToLocal(key);
    }

    /**
     * First glyph of a localised face name: the 18 pixel trigger and the 18 pixel cells cannot hold "north", while a
     * whole Chinese character fits; the full name goes into the hover text.
     */
    private String peGlyph(int face) {
        final String name = this.peFaceName(face);
        return name.isEmpty() ? "" : name.substring(0, 1);
    }

    private static boolean peTriggerContains(int mx, int my) {
        return mx >= PE_BUTTON_X && my >= PE_BUTTON_Y && mx < PE_BUTTON_X + PE_BUTTON_WIDTH
                && my < PE_BUTTON_Y + PE_BUTTON_HEIGHT;
    }

    /**
     * Left edge of the popup, gui relative, and the one place that decides it - drawing and the hit test both call this.
     *
     * <p>Normally the popup opens left of the trigger with a two pixel gap: from -18-62-2 = -82 to -82+62 = -20, i.e.
     * entirely left of the trigger and of every slot inside the panel. Only a window too narrow to fit that on screen
     * (the anchor would start at screen x < 2) moves it to the right of the panel, where x >= 178 still clears every
     * inventory slot (those end at x=169).</p>
     */
    private int pePanelX() {
        final int left = PE_BUTTON_X - PeFacePanel.WIDTH - 2;
        return this.guiLeft + left >= 2 ? left : 178;
    }

    /** Top edge of the popup, gui relative: 154+18-(10+62) = 100, so its bottom edge sits on the trigger's. */
    private int pePanelY() {
        return PE_BUTTON_Y + PE_BUTTON_HEIGHT - (PE_PANEL_HEADER + PeFacePanel.HEIGHT);
    }

    /**
     * The trigger button and, while open, the six cell popup of {@link PeFacePanel}. Drawn as rectangles and text like
     * {@link #drawBG} instead of with another sheet in guis/interface.png, and the cell rectangles come from
     * PeFacePanel so the hit test above and this drawing cannot drift apart.
     */
    private void drawPushFace(int offsetX, int offsetY, int mouseX, int mouseY) {
        if (!this.pePickerVisible()) return;
        final int shown = this.peShownFace();
        final int mx = mouseX - offsetX;
        final int my = mouseY - offsetY;
        final boolean hoverButton = peTriggerContains(mx, my);

        this.peBox(PE_BUTTON_X, PE_BUTTON_Y, PE_BUTTON_WIDTH, PE_BUTTON_HEIGHT,
                hoverButton || this.pePanelOpen, false);
        final String current = this.peGlyph(shown);
        this.fontRendererObj.drawString(current,
                PE_BUTTON_X + (PE_BUTTON_WIDTH - this.fontRendererObj.getStringWidth(current)) / 2,
                PE_BUTTON_Y + 5,
                LABEL);
        if (hoverButton) {
            this.func_146283_a(Arrays.asList(
                    this.peFaceName(shown),
                    StatCollector.translateToLocal("pe.ae.push_face.button")), mx, my);
        }

        if (!this.pePanelOpen) return;
        final int px = this.pePanelX();
        final int py = this.pePanelY();
        this.peBox(px, py, PeFacePanel.WIDTH, PE_PANEL_HEADER + PeFacePanel.HEIGHT, false, false);
        final String title = this.peFit(StatCollector.translateToLocal("pe.ae.push_face.title"), PeFacePanel.WIDTH - 4);
        this.fontRendererObj.drawString(title, px + 2, py + 2, LABEL);
        final int hovered = PeFacePanel.faceAt(mx - px, my - py - PE_PANEL_HEADER);
        for (int face = 0; face < PeFacePanel.COLS * PeFacePanel.ROWS; face++) {
            final int cellX = PeFacePanel.cellX(face);
            if (cellX < 0) continue; // not a face: the three empty cells of the cross layout
            final int x = px + cellX;
            final int y = py + PE_PANEL_HEADER + PeFacePanel.cellY(face);
            this.peBox(x, y, PeFacePanel.CELL, PeFacePanel.CELL, hovered == face, face == shown);
            final String glyph = this.peGlyph(face);
            this.fontRendererObj.drawString(glyph,
                    x + (PeFacePanel.CELL - this.fontRendererObj.getStringWidth(glyph)) / 2,
                    y + 5,
                    LABEL);
            if (hovered == face) this.func_146283_a(Collections.singletonList(this.peFaceName(face)), mx, my);
        }
    }

    /** One self drawn control: panel coloured body, an edge on all four sides, highlight or chosen fill. */
    private void peBox(int x, int y, int width, int height, boolean highlight, boolean chosen) {
        drawRect(x, y, x + width, y + height, chosen ? CHOSEN : highlight ? HOVER : PANEL);
        drawRect(x, y, x + width, y + 1, EDGE);
        drawRect(x, y + height - 1, x + width, y + height, EDGE);
        drawRect(x, y, x + 1, y + height, EDGE);
        drawRect(x + width - 1, y, x + width, y + height, EDGE);
    }

    /** Trims a label to the width of the control it is drawn in, so no translation can spill out of the panel. */
    private String peFit(String text, int width) {
        return this.fontRendererObj.trimStringToWidth(text, width);
    }
}
