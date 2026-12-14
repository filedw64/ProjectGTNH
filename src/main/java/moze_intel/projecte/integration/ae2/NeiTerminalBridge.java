package moze_intel.projecte.integration.ae2;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentTranslation;

import codechicken.nei.PositionedStack;
import codechicken.nei.api.API;
import codechicken.nei.api.IOverlayHandler;
import codechicken.nei.recipe.GuiOverlayButton.ItemOverlayState;
import codechicken.nei.recipe.IRecipeHandler;
import codechicken.nei.recipe.TemplateRecipeHandler;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.nei.GTNEIDefaultHandler;
import moze_intel.projecte.integration.NEI.IPeFullOutputs;
import moze_intel.projecte.utils.PELogger;

/**
 * NEI one-click transfer into the Tianquan terminal encoder. The GUI never writes its own ghost inventory: the recipe is
 * packed into a string and sent as a version-stamped action, so the server stays authoritative for the pattern slots.
 * Modelled on AE2's NEICraftingHandler (appeng/integration/modules/NEIHelpers/NEICraftingHandler.java:38-58) and
 * ae2fc's FluidPatternTerminalRecipeTransferHandler (com/glodblock/github/nei/:18-40).
 */
@SideOnly(Side.CLIENT)
public final class NeiTerminalBridge implements IOverlayHandler {

    /** Standard NEI grid origin and cell size, the same numbers AE2 uses to place ingredients (NEICraftingHandler:72). */    private static final int GRID_X = 25, GRID_Y = 6, CELL = 18, GRID_SLOTS = 9;
    private static final String[] VANILLA_IDENTS = { "crafting", "crafting2x2", "smelting", "fuel", "brewing" };
    private static final NeiTerminalBridge INSTANCE = new NeiTerminalBridge();
    /** Overlay identifiers already handed to NEI, so a repeated pass only adds what appeared since the last one. */
    private static final Set<String> REGISTERED_IDENTS = new LinkedHashSet<>();
    /** How many identifiers the one info line names per pass before it elides the rest. */
    private static final int REPORT_SAMPLE = 12;
    /** How many client ticks the late pass waits for NEI's plugin boot before registering what it has anyway (~1 min). */
    private static final int WAIT_TICKS = 1200;
    private static boolean registered;
    private static boolean lateArmed;

    private NeiTerminalBridge() {}

    /**
     * Idempotent, client-only registration. Callers must not touch this class when NEI is missing; TerminalGui guards
     * the single call, which keeps NEI's API off the server side entirely. The NEI gui hooks are wired exactly once;
     * every call also runs {@link #ensureRegistered()}, which only adds the identifiers that appeared since the last
     * pass, so a handler a mod registers later is still picked up by the next call.
     */
    static void register() {
        if (registered) {
            ensureRegistered();
            return;
        }
        API.registerNEIGuiHandler(new codechicken.nei.api.INEIGuiAdapter() {
            @Override
            public boolean handleDragNDrop(GuiContainer gui, int mouseX, int mouseY, ItemStack stack, int button) {
                if (!(gui instanceof TerminalGui) || !((TerminalGui) gui).markDraggedStack(mouseX, mouseY, stack))
                    return false;
                stack.stackSize = 0;
                return true;
            }
        });
        codechicken.nei.guihook.GuiContainerManager.addInputHandler(new DropInputHandler());
        registered = true;
        ensureRegistered();
    }

    /**
     * Registers every identifier NEI does not know about yet, one identifier per call, so a single unusable one cannot
     * take the rest down with it. Repeatable by design: a call that finds nothing new makes no NEI call at all and logs
     * nothing, which is what makes "call it whenever you suspect a late handler" affordable.
     */
    static void ensureRegistered() {
        Set<String> added = new LinkedHashSet<>();
        for (String ident : idents()) {
            if (REGISTERED_IDENTS.contains(ident)) continue;
            try {
                API.registerGuiOverlayHandler(TerminalGui.class, INSTANCE, ident);
                REGISTERED_IDENTS.add(ident);
                if (ident != null) added.add(ident);
            } catch (Throwable ignored) {
                // One unusable identifier must not stop the remaining registrations. It stays out of the registered
                // set, so the next pass tries it again instead of silently dropping that recipe type for the session.
            }
        }
        if (!added.isEmpty()) report(added);
    }

    /**
     * One info line per pass that found something, plus the full list only when debug logging is on. The first pass of
     * a kitchen-sink pack registers several hundred identifiers, so the line carries a count and a bounded sample: the
     * sample is sorted, which keeps it stable between runs and puts a specific mod's identifiers ("alchemicalwizardry.*",
     * "altarrecipes") where a reader can find them without turning debug on.
     */
    private static void report(Set<String> added) {
        StringBuilder sample = new StringBuilder();
        int shown = 0;
        for (String ident : new TreeSet<>(added)) {
            if (shown == REPORT_SAMPLE) {
                sample.append(", ...");
                break;
            }
            if (shown > 0) sample.append(", ");
            sample.append(ident);
            shown++;
        }
        PELogger.logInfo("NEI overlay handlers of the Tianquan terminal: " + added.size() + " new identifier(s), "
                + REGISTERED_IDENTS.size() + " registered in total [" + sample + "]");
        if (PELogger.getLogger().isDebugEnabled())
            PELogger.logDebug("NEI overlay handler identifiers: " + REGISTERED_IDENTS);
    }

    /**
     * Arms the pass that runs before any terminal is opened; idempotent, client-only. Two hooks cover the two
     * directions a registration order can go wrong in: this one registers everything the pack has once the player is
     * in a world and NEI's plugin boot is over, and the terminal's own first-open call tops up whatever appeared in
     * between.
     */
    static void armLateRegistration() {
        if (lateArmed) return;
        lateArmed = true;
        FMLCommonHandler.instance().bus().register(new LateRegistration());
    }

    /**
     * The pass itself, and the reason it is late enough: NEI registers every mod's {@code IConfigureNEI} - Blood
     * Magic's {@code NEIConfig.loadConfig}, which is what puts its six identifiers in these lists - on its own "NEI
     * Plugin Loader" thread, started as the load state completes (NEIClientConfig.java:977-1008). Completing the mod
     * load is therefore still too early to read the lists, while a joined world is not: FML does not enter a world
     * before the load state is over, and NEI's own {@code isLoaded()} flips true only after that plugin thread has run
     * every plugin (NEIClientConfig.java:1007, :1139-1141). The call unregisters itself on its first pass, which is what
     * keeps the registry scan out of the tick loop; until a world is joined it does nothing but the checks above.
     * {@link #WAIT_TICKS} is the escape hatch for a NEI whose plugin boot never reports itself finished - a wait that is
     * bounded cannot leave the terminal without its overlay handlers for a whole session.
     */
    /**
     * Public on purpose: Forge's ASMEventHandler generates a caller class in {@code cpw.mods.fml.common.eventhandler}
     * from another class loader, so a package private nested type is an IllegalAccessError on every client tick
     * (seen in fml-client-latest.log: "failed to access class ...NeiTerminalBridge$LateRegistration"), which also
     * keeps {@code unregister} from ever running. The handler method stays public for the same reason.
     */
    public static final class LateRegistration {
        private int waited;

        @SubscribeEvent
        public void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            if (Minecraft.getMinecraft().thePlayer == null) return;
            if (!codechicken.nei.NEIClientConfig.isLoaded() && ++waited < WAIT_TICKS) return;
            FMLCommonHandler.instance().bus().unregister(this);
            ensureRegistered();
        }
    }

    /**
     * Overlay handlers are keyed by (gui class, recipe identifier), and machine handlers invent their own identifiers,
     * so three sources are merged: NEI's live handler registry (what mods actually registered), the vanilla set, and
     * NEI's layout metadata. The live registry is the authoritative one - {@code handlers.csv} is only a table of
     * layout records, so a handler whose identifier has no row there (Blood Magic's {@code altarrecipes}, for example)
     * is still a registered handler and still needs an overlay handler. A null identifier covers handlers that expose
     * none.
     */
    private static Set<String> idents() {
        Set<String> idents = new LinkedHashSet<>();
        Collections.addAll(idents, VANILLA_IDENTS);
        idents.add(null);
        addHandlerIdents(idents, "codechicken.nei.recipe.GuiCraftingRecipe", "craftinghandlers");
        addHandlerIdents(idents, "codechicken.nei.recipe.GuiCraftingRecipe", "serialCraftingHandlers");
        addHandlerIdents(idents, "codechicken.nei.recipe.GuiUsageRecipe", "usagehandlers");
        addHandlerIdents(idents, "codechicken.nei.recipe.GuiUsageRecipe", "serialUsageHandlers");
        addKeys(idents, "codechicken.nei.recipe.RecipeCatalysts", "getPositionedRecipeCatalystMap");
        addKeys(idents, "codechicken.nei.recipe.GuiRecipeTab", "handlerMap");
        return idents;
    }

    /**
     * Adds the overlay identifiers of one of NEI's live handler lists. Reflected by name for the same reason
     * {@link #addKeys} is: the class is only reachable on the client and a NEI version without the field costs a few
     * identifiers instead of the whole overlay. The list is copied before iterating because NEI keeps mutating it under
     * its own lock while mods register handlers; a copy that fails leaves the other sources untouched.
     */
    private static void addHandlerIdents(Set<String> idents, String owner, String member) {
        try {
            Object value = Class.forName(owner).getField(member).get(null);
            if (!(value instanceof Iterable)) return;
            List<Object> snapshot = new ArrayList<>();
            for (Object handler : (Iterable<?>) value) snapshot.add(handler);
            for (Object handler : snapshot) {
                if (!(handler instanceof IRecipeHandler)) continue;
                String ident = ident((IRecipeHandler) handler);
                if (ident != null && !ident.isEmpty()) idents.add(ident);
            }
        } catch (Throwable ignored) {
            // A NEI version without this list keeps whatever the other sources found.
        }
    }

    private static void addKeys(Set<String> idents, String owner, String member) {
        try {
            Class<?> type = Class.forName(owner);
            Object value;
            try {
                value = type.getMethod(member).invoke(null);
            } catch (NoSuchMethodException notAMethod) {
                value = type.getField(member).get(null);
            }
            if (!(value instanceof Map)) return;
            for (Object raw : ((Map<?, ?>) value).keySet()) {
                if (!(raw instanceof String) || ((String) raw).isEmpty()) continue;
                String key = (String) raw;
                idents.add(key);
                // GT style handler ids end with the recipe identifier (NEIGTConfig.java:71), so keep that tail too.
                int at = key.lastIndexOf('@');
                if (at >= 0 && at + 1 < key.length()) idents.add(key.substring(at + 1));
            }
        } catch (Throwable ignored) {
            // Reflection only widens coverage; a renamed NEI helper costs nothing but unknown identifiers.
        }
    }

    /**
     * NEI reaches this through RecipeHandlerRef.fillCraftingGrid, which passes the recipe multiplier as 0, so the shift
     * state is read from the keyboard instead of trusting maxTransfer.
     *
     * <p><b>P2-E: three gestures, checked in this order.</b></p>
     * <ol>
     * <li>Ctrl held (Ctrl+Shift included) on a <em>crafting</em> page: pull the ingredients out of the network into the
     * manual 3x3 grid and register the cells the network cannot fill ({@link TerminalContainer#ACTION_PULL_RECIPE}). The
     * manual grid only exists for a crafting page, so this gesture is defined there only.</li>
     * <li>Shift held: the batch transfer this bridge always did - every amount multiplied by the item's own stack
     * limit. Unchanged.</li>
     * <li>Otherwise: the plain transfer into the encoder column (or into the 3x3 grid's ghost-free fill for a crafting
     * page, as before).</li>
     * </ol>
     * <p>Ctrl on a page that is not a crafting page falls through to (2)/(3): the pull has no grid to fill there, and a
     * modifier some other mod also uses must not change what a processing page does.</p>
     */
    @Override
    public void overlayRecipe(GuiContainer firstGui, IRecipeHandler recipe, int recipeIndex, boolean maxTransfer) {
        if (!(firstGui instanceof TerminalGui) || firstGui.inventorySlots == null || recipe == null) return;
        if (!(firstGui.inventorySlots instanceof TerminalContainer)) return;
        TerminalContainer container = (TerminalContainer) firstGui.inventorySlots;
        boolean wholeStack = GuiScreen.isShiftKeyDown();
        try {
            if (GuiScreen.isCtrlKeyDown() && isCrafting(recipe, recipeIndex)) {
                if (!send(container, TerminalContainer.ACTION_PULL_RECIPE,
                        TerminalContainer.encodeStacks(grid(recipe, recipeIndex)))) warnTooLarge();
                return;
            }
            if (isCrafting(recipe, recipeIndex)) {
                if (!send(container, TerminalContainer.ACTION_FILL_CRAFTING, TerminalContainer.encodeStacks(grid(recipe, recipeIndex))))
                    warnTooLarge();
                return;
            }
            if (!send(container, TerminalContainer.ACTION_FILL_INPUTS,
                    TerminalContainer.encodeStacks(scaled(ingredients(recipe, recipeIndex), wholeStack)))) {
                warnTooLarge();
                return;
            }
            send(container, TerminalContainer.ACTION_FILL_OUTPUTS,
                    TerminalContainer.encodeStacks(scaled(outputs(recipe, recipeIndex), wholeStack)));
        } catch (Throwable ignored) {
            // A broken third-party recipe handler must never take the terminal down with it.
        }
    }

    /** Ghost filling consumes nothing, so every ingredient counts as available and NEI shows no false shortage. */
    @Override
    public List<ItemOverlayState> presenceOverlay(GuiContainer firstGui, IRecipeHandler recipe, int recipeIndex) {
        List<PositionedStack> ingredients = recipe == null ? null : recipe.getIngredientStacks(recipeIndex);
        if (ingredients == null) return new ArrayList<>();
        List<ItemOverlayState> states = new ArrayList<>();
        for (PositionedStack stack : ingredients) {
            // A null slot would make NEI read relx/rely off a null stack while drawing, so hand that case back.
            if (stack == null) return IOverlayHandler.super.presenceOverlay(firstGui, recipe, recipeIndex);
            states.add(new ItemOverlayState(stack, true));
        }
        return states;
    }

    private static boolean send(TerminalContainer container, int action, String text) {
        if (text == null || text.isEmpty()) return false;
        AENetwork.channel.sendToServer(new AENetwork.Action(container.windowId, action, -1,
                container.clientSnapshot.getInteger("version"), text));
        return true;
    }

    /** NEI's standard handler dispatches on click; also accept a real drag followed by mouse release. */
    private static final class DropInputHandler implements codechicken.nei.guihook.IContainerInputHandler {
        @Override public void onMouseUp(GuiContainer gui, int x, int y, int button) {
            if (!(gui instanceof TerminalGui) || button < 0) return;
            codechicken.nei.PanelWidget<?> panel = codechicken.nei.ItemPanels.itemPanel;
            if (panel.draggedStack == null) panel = codechicken.nei.ItemPanels.bookmarkPanel;
            if (panel.draggedStack != null && ((TerminalGui) gui).markDraggedStack(x, y, panel.draggedStack))
                panel.draggedStack = null;
        }
        @Override public boolean keyTyped(GuiContainer gui, char c, int key) { return false; }
        @Override public boolean lastKeyTyped(GuiContainer gui, char c, int key) { return false; }
        @Override public void onKeyTyped(GuiContainer gui, char c, int key) {}
        @Override public boolean mouseClicked(GuiContainer gui, int x, int y, int button) { return false; }
        @Override public void onMouseClicked(GuiContainer gui, int x, int y, int button) {}
        @Override public boolean mouseScrolled(GuiContainer gui, int x, int y, int wheel) { return false; }
        @Override public void onMouseScrolled(GuiContainer gui, int x, int y, int wheel) {}
        @Override public void onMouseDragged(GuiContainer gui, int x, int y, int button, long held) {}
    }

    private static void warnTooLarge() {
        if (Minecraft.getMinecraft().thePlayer != null)
            Minecraft.getMinecraft().thePlayer.addChatMessage(new ChatComponentTranslation("pe.ae.nei_too_large"));
    }

    /**
     * Single source of truth for "crafting page vs processing page": only the vanilla crafting identifiers reach the 3x3
     * grid, everything else - smelting, fuel, brewing, GregTech machines, third-party pages - goes to the encoder input
     * and output slots. Classification is by identifier alone: processing recipe types are countless, so any allow-list
     * of them only ever leaks, while the crafting side is a closed set of two identifiers.
     * <p>
     * NEI's own shaped and shapeless handlers need no class test: ShapedRecipeHandler.getOverlayIdentifier() returns
     * "crafting" (ShapedRecipeHandler.java:171-173) and ShapelessRecipeHandler extends it without overriding
     * (ShapelessRecipeHandler.java:18). A coordinate-based level was tried and rejected - the 3x3 work area is relx
     * 25..61 / rely 6..42 by AE2's own mapping (appeng/integration/modules/NEIHelpers/NEICraftingHandler.java:72-73,
     * {@code col = (relx - 25) / 18}); NEI's furnace page already places its ingredient at (51,6)
     * (FurnaceRecipeHandler.java:25, FuelRecipeHandler.java:28-29), and GregTech pages position ingredients from their
     * own frontend layout plus an offset (gregtech/nei/GTNEIDefaultHandler.java:655-700, {@code pos.x + 1} /
     * {@code pos.y + 1}), so the box cannot separate the two without guessing.
     * <p>
     * The {@code recipeIndex} argument takes no part in the verdict; it stays so the call site keeps the per-recipe
     * shape of the decision point.
     */
    private static boolean isCrafting(IRecipeHandler recipe, int recipeIndex) {
        if (recipe == null) return false;
        String ident = ident(recipe);
        return "crafting".equals(ident) || "crafting2x2".equals(ident);
    }

    private static String ident(IRecipeHandler recipe) {
        return recipe instanceof TemplateRecipeHandler ? ((TemplateRecipeHandler) recipe).getOverlayIdentifier() : null;
    }

    /** Nine slots for the crafting matrix, placed by NEI's own grid coordinates so shaped and 2x2 layouts survive. */
    private static List<ItemStack> grid(IRecipeHandler recipe, int recipeIndex) {
        List<ItemStack> slots = new ArrayList<>(Collections.nCopies(GRID_SLOTS, (ItemStack) null));
        List<PositionedStack> positioned = recipe.getIngredientStacks(recipeIndex);
        if (positioned == null) return slots;
        for (PositionedStack stack : positioned) {
            if (stack == null) continue;
            int offsetX = stack.relx - GRID_X, offsetY = stack.rely - GRID_Y;
            if (offsetX % CELL != 0 || offsetY % CELL != 0) continue;
            int column = offsetX / CELL, row = offsetY / CELL;
            if (column < 0 || column >= 3 || row < 0 || row >= 3) continue;
            int slot = row * 3 + column;
            if (slots.get(slot) == null) slots.set(slot, first(stack));
        }
        return slots;
    }

    /**
     * Recipe order is kept as NEI reports it, matching ae2fc's default extraction (FluidRecipe.java:60-66). GregTech
     * keeps not-consumed catalysts inside the ingredient list (GTNEIDefaultHandler.java:707-709 hands mInputs to NEI)
     * and only marks them with the NC overlay. W58 keeps them instead of dropping them: "not consumed" is exactly a
     * count of zero, so the entry travels as a count of 0 and the server routes it into the NC region of the encoder
     * (TerminalContainer.fillInputs, :NC_START) instead of the input page, where the player decides whether to press the
     * plain or the NC encode button. The count is forced here rather than copied from NEI, because with
     * renderRealStackSizes off GregTech rewrites every {@code items[*].stackSize} to 1
     * (GTNEIDefaultHandler.java:531-535) and the display stack would then claim a consumed ingredient - the public
     * {@code realStackSize} (:514, assigned at :529) is the field that still holds the 0.
     * <p>
     * Only the input side does this. The output side has no "not consumed" notion - an output that is not produced is
     * not an output - so {@link #outputs} leaves every entry exactly as NEI reports it.
     */
    private static List<ItemStack> ingredients(IRecipeHandler recipe, int recipeIndex) {
        List<ItemStack> stacks = new ArrayList<>();
        List<PositionedStack> positioned = recipe.getIngredientStacks(recipeIndex);
        if (positioned == null) return stacks;
        for (PositionedStack stack : positioned) {
            ItemStack item = first(stack);
            if (item == null) continue;
            if (isNotConsumed(stack)) item.stackSize = 0;
            stacks.add(item);
        }
        return stacks;
    }

    private static List<ItemStack> outputs(IRecipeHandler recipe, int recipeIndex) {
        // A page that cycles through several output pages reports only the one on screen through getOtherStacks, so a
        // transfer would carry one page and silently keep the rest (the 粉碎星辰 page is the live example: twelve products
        // on screen, up to three pages of them). Such a handler publishes its whole list through IPeFullOutputs, and the
        // transfer takes that - the display keeps cycling, only the transfer stops being page-scoped.
        if (recipe instanceof IPeFullOutputs) {
            List<ItemStack> all = ((IPeFullOutputs) recipe).pe$allOutputs(recipeIndex);
            if (all != null && !all.isEmpty()) return all;
        }
        List<ItemStack> stacks = new ArrayList<>();
        ItemStack result = first(recipe.getResultStack(recipeIndex));
        if (result != null) stacks.add(result);
        if (!hasRealByproducts(recipe)) return stacks;
        List<PositionedStack> others = recipe.getOtherStacks(recipeIndex);
        if (others == null) return stacks;
        for (PositionedStack other : others) {
            ItemStack stack = first(other);
            if (stack != null) stacks.add(stack);
        }
        return stacks;
    }

    /** Smelting, fuel and brewing handlers report the fuel/catalyst slot as an "other" stack, which is not an output. */
    private static boolean hasRealByproducts(IRecipeHandler recipe) {
        String ident = ident(recipe);
        return ident == null || !("smelting".equals(ident) || "fuel".equals(ident) || "brewing".equals(ident));
    }

    private static ItemStack first(PositionedStack stack) {
        if (stack == null) return null;
        if (stack.items != null) for (ItemStack item : stack.items) if (item != null) return item.copy();
        return stack.item == null ? null : stack.item.copy();
    }

    /** Probe result for {@link #hasGtNeiHandler()}, null until the first call; GregTech is an optional dependency. */
    private static Boolean gtNeiHandler;

    /**
     * Whether GregTech's NEI handler class may be referenced at all. The GT branch of {@link #isNotConsumed} is guarded
     * by this because an unresolvable class costs the whole one-click transfer instead of one verdict. The probe names
     * the class without initialising it: GregTech's static initialisers build recipe state and must not run from a NEI
     * overlay. Loader is asked by qualified name so this file keeps its import list unchanged.
     */
    private static boolean hasGtNeiHandler() {
        if (gtNeiHandler == null) {
            boolean present = false;
            try {
                present = cpw.mods.fml.common.Loader.isModLoaded("gregtech");
                if (present) Class.forName("gregtech.nei.GTNEIDefaultHandler", false,
                        NeiTerminalBridge.class.getClassLoader());
            } catch (Throwable absent) {
                present = false;
            }
            gtNeiHandler = present;
        }
        return gtNeiHandler;
    }

    /**
     * Zero count is GregTech's "not consumed" marker for a catalyst, and GregTech's own predicate is
     * {@code !isFluid() && item.stackSize == 0} (GTNEIDefaultHandler.java:546-548). The public final
     * {@code realStackSize} field (:514, assigned from the item before any normalisation at :529) is read first,
     * because with renderRealStackSizes off GregTech rewrites every {@code items[*].stackSize} to 1 (:531-535) and the
     * live stackSize would then hide the catalyst. Fluid display stacks never report 0 - they carry stackSize 1 and
     * the amount in NBT (GTUtility.java:2003-2005) - so the isFluid() guard only mirrors GregTech's predicate. The GT
     * test lives in {@link GtCatalyst}, which is loaded only after {@link #hasGtNeiHandler()} proved the class
     * resolvable, so the plain stackSize test below is the only one a pack without GregTech ever runs.
     */
    private static boolean isNotConsumed(PositionedStack stack) {
        if (stack == null) return false;
        if (hasGtNeiHandler() && GtCatalyst.isNotConsumed(stack)) return true;
        return stack.item != null && stack.item.stackSize == 0;
    }

    /**
     * The GregTech half of {@link #isNotConsumed}, in its own class on purpose: verifying a method that names GregTech
     * types can resolve those types before any Java-level guard runs, so the outer class names none of them. This class
     * is loaded only when {@link #hasGtNeiHandler()} is true - the same shape as GTNodeBridge, which AEIntegration also
     * calls behind a mod check - and its own initialisation is empty.
     */
    private static final class GtCatalyst {
        static boolean isNotConsumed(PositionedStack stack) {
            if (!(stack instanceof GTNEIDefaultHandler.FixedPositionedStack)) return false;
            GTNEIDefaultHandler.FixedPositionedStack gt = (GTNEIDefaultHandler.FixedPositionedStack) stack;
            return !gt.isFluid() && gt.realStackSize == 0;
        }
    }

    /**
     * The lower bound is 0, not 1: a zero count survives to the encoder as "not consumed" (TerminalContainer encodes an
     * amount <= 0 as an empty slot). Ordinary ingredients always carry stackSize >= 1, so only an already empty stack
     * can scale to 0.
     */
    private static List<ItemStack> scaled(List<ItemStack> stacks, boolean wholeStack) {
        List<ItemStack> out = new ArrayList<>(stacks.size());
        for (ItemStack stack : stacks) {
            if (stack == null) {
                out.add(null);
                continue;
            }
            ItemStack value = stack.copy();
            int multiplier = wholeStack ? Math.max(1, stack.getMaxStackSize()) : 1;
            value.stackSize = (int) Math.max(0, Math.min(Integer.MAX_VALUE, (long) stack.stackSize * multiplier));
            out.add(value);
        }
        return out;
    }
}