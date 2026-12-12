package moze_intel.projecte.integration.ae2;

import java.util.List;

import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.util.DimensionalCoord;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import appeng.items.misc.ItemEncodedPattern;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.utils.PELogger;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

/**
 * W49: the NC ("not consumed") encoded pattern.
 * <p>
 * Extending AE2's own item is the cheap of the two options. The parent already is an
 * {@code ICraftingPatternItem} (appeng/items/misc/ItemEncodedPattern.java:56), it owns the whole NBT parse -
 * {@code new PatternHelper(is, w)} at :188-194, including the "No pattern here!" guards PatternHelper raises - it
 * registers the pattern item renderer on the client (:68-70) and it carries the sneak-click reset back to a blank pattern
 * (:88-109) and the pattern tooltip (:112-185). Re-implementing {@code ICraftingPatternItem} on a fresh AEBaseItem would
 * mean repeating that parse and losing the renderer, so this class only wraps what the parent parsed. Because the item
 * really is an {@code ItemEncodedPattern}, every AE2 instanceof check keeps working as well
 * (SlotRestrictedInput.java:220, ContainerMAC.java:52, TileMolecularAssembler.java:204, ContainerInterfaceTerminal.java:133).
 * <p>
 * W51 adds two things to the item: a pattern can be bound to the GregTech controller that runs it (sneak + left click,
 * see {@link ControllerBinding}, stored under {@link NCProcessor#CONTROLLER_KEY}), and a pattern the wrapper refuses is
 * answered with "invalid pattern" instead of an exception (see {@link #getPatternForItem}).
 */
public class ItemNCEncodedPattern extends ItemEncodedPattern {

    public ItemNCEncodedPattern() {
        // The display name key is "item." + unlocalizedName + ".name": Item.java:614-617 prepends "item." and :742-745
        // appends ".name", so the lang files carry item.pe.ae.nc_pattern.name.
        setUnlocalizedName("pe.ae.nc_pattern");
        // AE2 names its own pattern texture after the registered item name (appeng/core/features/
        // ItemFeatureHandler.java:56, "appliedenergistics2:" + name) and ships it as
        // assets/appliedenergistics2/textures/items/ItemEncodedPattern.png, so no new png is added here.
        setTextureName("appliedenergistics2:ItemEncodedPattern");
        setCreativeTab(ObjHandler.tab);
    }

    /**
     * Parses like the parent and wraps the result. A null answer (no tag, a broken recipe, an exception inside
     * PatternHelper) stays null so the tooltip, the encoder slot and AE2's own validity checks all see the same
     * "invalid pattern" they saw before.
     * <p>
     * A pattern the wrapper refuses is handled the same way: {@link NCPatternDetails} rejects a workbench pattern that
     * carries NC cells and a pattern with no consumed input at all, and both can only come from a hand-edited or foreign
     * tag - this mod's encoder cannot write either (TerminalContainer.encode writes every workbench cell through
     * {@code patternTag(cell, false)}, which drops a zero-count cell instead of writing it). Answering null keeps that
     * refusal out of a tooltip render and out of a slot click; the reason is logged once per parse on the server side,
     * which is where the refusal actually matters.
     */
    @Override
    public ICraftingPatternDetails getPatternForItem(ItemStack is, World w) {
        ICraftingPatternDetails raw = super.getPatternForItem(is, w);
        if (raw == null) return null;
        try {
            return new NCPatternDetails(raw);
        } catch (IllegalArgumentException rejected) {
            if (w != null && !w.isRemote) PELogger.logWarn("Refused an NC pattern: " + rejected.getMessage());
            return null;
        }
    }

    /*
     * Registered on the Forge event bus when this class is initialised, which happens in pre-init: AEContent creates
     * the item (AEContent.java:88-89), and that constructor call is what initialises the class. The static block is here
     * rather than beside the other handlers of this mod (PECore.java:93-109) because that file is not part of this
     * change: registering from the class that owns the behaviour needs no edit there.
     */
    static {
        MinecraftForge.EVENT_BUS.register(new ControllerBinding());
    }

    /**
     * W51: sneak + <b>left</b> click a block binds that machine as this pattern's controller.
     *
     * <p>The gesture cannot be a right click. {@code ItemEncodedPattern.onItemUseFirst}
     * (appeng/items/misc/ItemEncodedPattern.java:81-86) answers a sneak right click on a block by resetting the pattern
     * back to a blank one (:88-109), and that is AE2's own behaviour - taking it would wipe patterns. Left click is
     * unused by the item, and Forge reports it on the server only: {@code ForgeEventFactory.onPlayerInteract} is called
     * with {@code Action.LEFT_CLICK_BLOCK} from net/minecraft/server/management/ItemInWorldManager.java:157, while the
     * client fires only {@code RIGHT_CLICK_BLOCK} (net/minecraft/Minecraft.java:1528) and {@code RIGHT_CLICK_AIR}
     * (:1556). So there is no client copy of this event to answer, and none is needed: the write lands in the stack the
     * server holds, and the client learns about it through the normal container sync -
     * {@code EntityPlayerMP.onUpdate} runs {@code openContainer.detectAndSendChanges()} every tick
     * (net/minecraft/entity/player/EntityPlayerMP.java:247), which compares each slot against a <em>copy</em> of what it
     * last sent (net/minecraft/inventory/Container.java:90-95), so a tag mutated in place is a change. While a block is
     * being clicked no GUI can be open, i.e. the open container is the player's own inventory, so the held stack is
     * synced on the next tick.
     *
     * <p>Only a block {@link NCProcessor#isMachine} accepts can be bound, i.e. the controller of a multiblock or a single
     * block machine; the GregTech guard lives there. Hatches, buses and pipes are GregTech blocks without a recipe of
     * their own, so they are refused with their own message ({@link NCProcessor#isGregTechBlock}) rather than being
     * accepted and later reported as idle. The event is cancelled only when the gesture was actually ours - an
     * unconditional cancel would stop every other left click on a block, i.e. mining would break while this item is
     * held.
     */
    public static final class ControllerBinding {

        @SubscribeEvent
        public void onPlayerInteract(PlayerInteractEvent event) {
            if (event == null || event.action != PlayerInteractEvent.Action.LEFT_CLICK_BLOCK) return;
            if (event.world == null || event.world.isRemote) return;
            final EntityPlayer player = event.entityPlayer;
            if (player == null || !player.isSneaking()) return;
            final ItemStack held = player.getHeldItem();
            if (held == null || !(held.getItem() instanceof ItemNCEncodedPattern)) return;
            // Ours from here on: the block must not break under the gesture that bound it, exactly as the builders wand
            // swallows the dig it uses for its undo (BuildersWandEventHandler.java:41).
            event.setCanceled(true);
            final TileEntity tile = event.world.getTileEntity(event.x, event.y, event.z);
            if (NCProcessor.isMachine(tile)) {
                NCProcessor.bindController(held, tile);
                player.addChatMessage(new ChatComponentTranslation("pe.ae.nc_bind", event.x + ", " + event.y + ", "
                        + event.z, event.world.provider.dimensionId));
            } else if (NCProcessor.isGregTechBlock(tile)) {
                // A hatch, a bus, a muffler, a pipe: GregTech, but nothing that owns a recipe, so it could only ever
                // report "not active, no recipe" and the reclaim would read that as idle. Say which mistake this is
                // instead of "not a GregTech machine", which is false.
                player.addChatMessage(new ChatComponentTranslation("pe.ae.nc_bind_main"));
            } else {
                player.addChatMessage(new ChatComponentTranslation("pe.ae.nc_bind_fail"));
            }
        }
    }

    /** Lists the bound controller under AE2's own tooltip lines, so a binding stays visible after it is made. */
    @Override
    public void addCheckedInformation(ItemStack stack, EntityPlayer player, List<String> lines,
            boolean displayMoreInfo) {
        super.addCheckedInformation(stack, player, lines, displayMoreInfo);
        final DimensionalCoord bound = NCProcessor.boundController(stack);
        if (bound == null) return;
        lines.add(EnumChatFormatting.AQUA + StatCollector.translateToLocalFormatted("pe.ae.nc_bound",
                bound.x + ", " + bound.y + ", " + bound.z, bound.getDimension()));
    }
}
