package moze_intel.projecte.integration.gt;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.fluids.IFluidHandler;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEBasicTank;
import moze_intel.projecte.PECore;
import moze_intel.projecte.utils.Constants;
import moze_intel.projecte.utils.PELogger;

/**
 * The sage stone's <b>wireless send binding</b>: sneak-use a block of this line to pick it up, then sneak-use targets to
 * finish - after which roles 64 and 66 of that block deliver to <b>every</b> bound position (up to
 * {@link MTEHatchProjectEBase#PE_WIRELESS_MAX_TARGETS}), each through its own filter area.
 *
 * <p><b>Why a class of its own instead of a branch inside {@code RemoteBinding}.</b> {@code RemoteBinding} is the AE2
 * wireless-access feature, and its state machine is written around AE2 devices: it answers {@code true} for a plain
 * click on a device so the device's GUI does not open, and it clears the selection when a sneaking click lands on
 * something that is not a device. This feature has the opposite needs (the first click is always a sneaking click on a
 * hatch of this line, and the second one is a plain block of the world), so sharing {@code peRemoteAccess} would make
 * each feature's "is this my selection" test reject the other's - and the AE2 path is exactly what must not change.
 * The stone therefore asks this class <b>first</b> and falls through to {@code AEIntegration.bind} only when nothing here
 * claimed the click (see {@code PhilosophersStone.onItemUseFirst}).</p>
 *
 * <p><b>The timing contract is {@code RemoteBinding}'s, verbatim</b> ({@code RemoteBinding.java:21-31}):</p>
 * <ul>
 * <li>this method is {@code Item.onItemUseFirst}, so it runs on <b>both</b> sides;</li>
 * <li>the <b>client must answer {@code false}</b>. A client-side {@code true} makes {@code PlayerControllerMP} return
 * before it queues the C08 packet ({@code PlayerControllerMP.java:367-389}) and the server never sees the click -
 * so the first line below returns {@code false} on the client for every branch, without exception;</li>
 * <li>the <b>server answers {@code true} only for the clicks it consumes</b>, which is what keeps the block behind the
 * click from activating ({@code ItemInWorldManager.java:393-422}). Every branch below is server-only.</li>
 * </ul>
 *
 * <p><b>The two gestures the user settled on</b> (wave 26 D3):</p>
 * <ul>
 * <li><b>Shift + right click</b> - on a hatch of this line: select it; on a container: <b>add</b> it to the list (the
 * session stays open, so up to {@link MTEHatchProjectEBase#PE_WIRELESS_MAX_TARGETS} targets can be bound one after
 * another); on anything else: end the session ({@code pe.gt.hatch.send.cleared}).</li>
 * <li><b>Plain left click</b> on a container that is already bound to the sender the stone last selected: open
 * <b>that target's</b> filter page. <b>Shift + left click</b> on the same: drop exactly that one binding. Both are
 * {@link #pe$leftClick}, entered from {@code PlayerEvents.onPlayerInteract}'s new {@code LEFT_CLICK_BLOCK} arm, and both
 * answer {@code false} - so nothing is cancelled and no state changes - for every click that is not exactly this.</li>
 * </ul>
 * <p><b>Why the stone remembers the sender.</b> A filter area belongs to the <b>sending</b> block
 * ({@link MTEHatchProjectEBase#pe$wirelessFilter(int)}), so opening "this target's filter" needs the sender, and a
 * container can be bound by more than one. The stone therefore keeps the last sender it selected
 * ({@value #KEY_LAST}) - a hint, not the binding: the binding itself lives on the block and is never cleared when the
 * session ends, which is why the left-click gesture still works after the session is over. A container the remembered
 * sender does not own answers "not mine" and changes nothing.</p>
 *
 * <p><b>What the block carries, and what the stone carries.</b> The stone only remembers <em>which block is being
 * bound</em> (one compound, {@value #KEY}) and the last sender ({@value #KEY_LAST}); the binding itself is written into
 * the <b>block's own NBT</b> by {@code MTEHatchProjectEBase.pe$wirelessBind} (a list of targets, each with its filter -
 * wave 26 D1). A stone that is lost or a player who logs out therefore cannot take a binding with it, and the block
 * keeps delivering.</p>
 */
public final class WirelessSendBinder {

    /** The stone's own key: the position of the block being bound, or absent. Never the binding itself. */
    private static final String KEY = "peWirelessSendSource";
    /** The stone's other key: the sender whose targets the left-click gesture edits. Survives the end of a session. */
    private static final String KEY_LAST = "peWirelessSendLast";
    private static final String KEY_DIM = "dim";
    private static final String KEY_X = "x";
    private static final String KEY_Y = "y";
    private static final String KEY_Z = "z";

    private WirelessSendBinder() {}

    /**
     * Entry point of {@code Item.onItemUseFirst}. Answers {@code false} on the client and for every click that is not
     * this feature's; {@code true} on the server for each click it consumes.
     */
    public static boolean use(ItemStack stone, EntityPlayer player, World world, int x, int y, int z) {
        if (world == null || world.isRemote || stone == null || player == null) return false;
        try {
            final NBTTagCompound pending = pending0(stone);
            if (pending != null) return finish(pending, stone, player, world, x, y, z);
            // Picking up a block is a sneaking click only, for the same reason as on the AE2 connector: a plain click on a
            // hatch is the player asking to open its panel, and this feature must never take that away.
            if (!player.isSneaking()) return false;
            if (hatch(world, x, y, z) == null) return false;
            return select(stone, player, world, x, y, z);
        } catch (Throwable t) {
            PELogger.getLogger()
                .warn(
                    "Wireless send binding failed at " + world.provider.dimensionId + ":" + x + ":" + y + ":" + z,
                    t);
            player.addChatMessage(new ChatComponentTranslation("pe.gt.hatch.send.failed"));
            clear(stone);
            return true;
        }
    }

    /**
     * <b>The plain left click on an already bound container</b> - open that target's filter page, or with Shift held drop
     * exactly that one binding. Entered from {@code PlayerEvents.onPlayerInteract}'s {@code LEFT_CLICK_BLOCK} arm, which
     * cancels the event (and with it the block breaking) <b>only</b> when this answers {@code true}.
     *
     * <p><b>Every test below is a refusal, not a heuristic</b>, because a false positive here takes away the player's
     * ability to mine: server side only; the stone has to be in hand; the stone has to remember a sender; that sender has to
     * still be there, still be a block of this line, and actually own this exact position. Anything else answers
     * {@code false} and changes no state at all - not the binding, not the stone, not the event.</p>
     *
     * @param stone the item in the player's hand; the caller has already checked it is the sage stone
     * @return whether the click was consumed
     */
    public static boolean pe$leftClick(ItemStack stone, EntityPlayer player, World world, int x, int y, int z) {
        if (world == null || world.isRemote || stone == null || player == null) return false;
        final NBTTagCompound last = compound0(stone, KEY_LAST);
        if (last == null) return false;
        final int dim = last.getInteger(KEY_DIM);
        // 同一维度是硬前提，不是省事：{@code player.openGui} 把世界对象和坐标一起交给 Forge，而客户端那一半是用
        // <b>玩家所在世界</b>去解析那些坐标的（{@code Minecraft.thePlayer.worldObj}）。跨维度开窗会打开一扇客户端建不出
        // 容器的空窗。跨维度的目标仍然照常投递，只是它的筛选页要站在发送方那一侧才开得出来。
        if (dim != world.provider.dimensionId) return false;
        final int sx = last.getInteger(KEY_X);
        final int sy = last.getInteger(KEY_Y);
        final int sz = last.getInteger(KEY_Z);
        final World sourceWorld = DimensionManager.getWorld(dim);
        final MTEHatchProjectEBase source = sourceWorld != null && sourceWorld.blockExists(sx, sy, sz)
            ? hatch(sourceWorld, sx, sy, sz) : null;
        if (source == null) return false;
        final int index = source.pe$wirelessIndexOf(world.provider.dimensionId, x, y, z);
        if (index < 0) {
            player.addChatMessage(new ChatComponentTranslation("pe.gt.wireless.send.notowner"));
            return false;
        }
        if (player.isSneaking()) {
            // Shift + left click: this one binding goes, the other eight stay, both caches keep their contents.
            source.pe$wirelessRemove(index);
            player.addChatMessage(new ChatComponentTranslation("pe.gt.wireless.send.removed"));
            return true;
        }
        // The window is opened on the <b>sender</b>: the handler resolves the block at those coordinates and reads its
        // filter array, and the id's low digits carry which target of it the page edits.
        player.openGui(
            PECore.instance,
            Constants.PEGT_WIRELESS_FILTER_GUI + index,
            sourceWorld,
            sx,
            sy,
            sz);
        return true;
    }

    private static NBTTagCompound compound0(ItemStack stone, String key) {
        if (stone == null || !stone.hasTagCompound()) return null;
        final NBTTagCompound tag = stone.getTagCompound();
        return tag.hasKey(key, 10) ? tag.getCompoundTag(key) : null;
    }

    private static NBTTagCompound pending0(ItemStack stone) {
        return compound0(stone, KEY);
    }

    private static void writePosition(ItemStack stone, String key, int dim, int x, int y, int z) {
        if (!stone.hasTagCompound()) stone.setTagCompound(new NBTTagCompound());
        final NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger(KEY_DIM, dim);
        tag.setInteger(KEY_X, x);
        tag.setInteger(KEY_Y, y);
        tag.setInteger(KEY_Z, z);
        stone.getTagCompound()
            .setTag(key, tag);
    }

    private static boolean select(ItemStack stone, EntityPlayer player, World world, int x, int y, int z) {
        writePosition(stone, KEY, world.provider.dimensionId, x, y, z);
        // The same block is remembered as "the sender the left-click gesture edits" - a hint for later, not part of the
        // session: it survives the session's end on purpose.
        writePosition(stone, KEY_LAST, world.provider.dimensionId, x, y, z);
        player.addChatMessage(new ChatComponentTranslation("pe.gt.hatch.send.selected"));
        // Consumed: a sneaking click on a hatch of this line only ever means "pick it up".
        return true;
    }

    private static boolean finish(NBTTagCompound pending, ItemStack stone, EntityPlayer player, World world, int x,
        int y, int z) {
        final int dim = pending.getInteger(KEY_DIM);
        final int sx = pending.getInteger(KEY_X);
        final int sy = pending.getInteger(KEY_Y);
        final int sz = pending.getInteger(KEY_Z);
        // A sneaking click on the source block itself is the way out: the player is in a mode in which nothing transmutes,
        // and there has to be a click that ends it without binding anything.
        if (dim == world.provider.dimensionId && sx == x && sy == y && sz == z) {
            clear(stone);
            player.addChatMessage(new ChatComponentTranslation("pe.gt.hatch.send.cleared"));
            return true;
        }
        final World sourceWorld = DimensionManager.getWorld(dim);
        final MTEHatchProjectEBase source = sourceWorld != null && sourceWorld.blockExists(sx, sy, sz)
            ? hatch(sourceWorld, sx, sy, sz) : null;
        if (source == null) {
            // The block that was picked up is gone (broken, or its chunk unloaded): the mode ends here, and the stone must
            // not stay stuck in it - a stone that swallows every click is worse than a binding that was never made.
            clear(stone);
            player.addChatMessage(new ChatComponentTranslation("pe.gt.hatch.send.unloaded"));
            return true;
        }
        if (!acceptable(source, world, x, y, z)) {
            // Not a container this block can fill: the session ends here, which is also the only "end the session" click
            // that exists - see the note about sneaking into the air in the class doc.
            clear(stone);
            player.addChatMessage(new ChatComponentTranslation("pe.gt.hatch.send.unsupported"));
            return true;
        }
        final int index = source.pe$wirelessBind(world.provider.dimensionId, x, y, z);
        if (index < 0) {
            // The list is full. The session stays open on purpose: the player's next sneaking click is either another
            // (replaceable) target or the way out, and dropping the selection here would make them re-select the sender
            // just to read the answer.
            player.addChatMessage(new ChatComponentTranslation("pe.gt.wireless.send.full"));
            return true;
        }
        // The session stays open (wave 26 D3): "Shift + right click a container" is repeatable up to the cap, so a
        // successful bind must not clear the stone. Ending it is the sneaking click on anything that is not a container.
        player.addChatMessage(
            new ChatComponentTranslation(
                "pe.gt.hatch.send.bound",
                Integer.valueOf(index + 1),
                Integer.valueOf(MTEHatchProjectEBase.PE_WIRELESS_MAX_TARGETS)));
        return true;
    }

    /** {@link #pe$containerKinds}: the position takes items (a block of this line counts through its role 2 row). */
    public static final int PE_TARGET_CONTAINER_ITEMS = 1;
    /** {@link #pe$containerKinds}: the position takes fluids (a block of this line counts through its role 65 row). */
    public static final int PE_TARGET_CONTAINER_FLUIDS = 2;

    /**
     * <b>What kind of container a position holds - the one definition of "can a send target be delivered into?"</b>,
     * asked by {@link #acceptable} at bind time and by <b>both</b> ports on every delivery round.
     *
     * <p><b>Why one answer carrying both bits, and never one answer per port.</b> The binding belongs to the block and is
     * shared by roles 64 (items) and 66 (fluids) - up to nine targets. A port that asked only "is this target one of
     * mine?" would drop every target the <em>other</em> half can use: a plain chest bound to a dark matter hatch would
     * lose its binding the moment the machine produced its first fluid, and an item delivery would stop for a reason
     * nothing in the world shows the player. So the question is split in two, exactly as the user's rule splits it: a
     * target that is <b>no container at all</b> removes <b>that one target</b> (D7), a target that <b>is</b> a container -
     * just not one this row can fill - only skips it and keeps the binding.</p>
     *
     * <p>{@code 0} therefore means "nothing any row of this line could ever deliver into", which is the only answer that
     * removes a target. A {@code null} tile (air, a block with no tile entity) is {@code 0} on the same rule; whether the
     * chunk is loaded at all is the earlier, different question ({@code MTEHatchProjectEBase.pe$wirelessTargetLoaded(int)})
     * and it never removes anything.</p>
     *
     * <p><b>The class tests are the ones the ports then dispatch on</b>: {@code IInventory} for items,
     * {@code IFluidHandler} / {@code MTEBasicTank} for fluids, both read off {@code getMetaTileEntity()} for the GregTech
     * half because an MTE is not the world's TileEntity, it hangs off the base tile ({@code HatchRoles.pe$isProjectEHatch}
     * :112-117). A block of this line is answered by its own manual rows as <b>class properties</b>
     * ({@code pe$manualSlots} / {@code pe$manualFluidSlots}), not by whether the port exists yet: ports are built lazily
     * (#GT-06), so a freshly loaded block has no port for a moment and must still read as a container.</p>
     */
    public static int pe$containerKinds(TileEntity target) {
        if (target == null) return 0;
        final IMetaTileEntity targetMte = target instanceof IGregTechTileEntity
            ? ((IGregTechTileEntity) target).getMetaTileEntity() : null;
        if (targetMte instanceof MTEHatchProjectEBase) {
            final MTEHatchProjectEBase other = (MTEHatchProjectEBase) targetMte;
            int kinds = 0;
            if (other.pe$manualSlots() > 0) kinds |= PE_TARGET_CONTAINER_ITEMS;
            if (other.pe$manualFluidSlots() > 0) kinds |= PE_TARGET_CONTAINER_FLUIDS;
            return kinds;
        }
        int kinds = 0;
        if (target instanceof IInventory) kinds |= PE_TARGET_CONTAINER_ITEMS;
        if (target instanceof IFluidHandler || targetMte instanceof MTEBasicTank) kinds |= PE_TARGET_CONTAINER_FLUIDS;
        return kinds;
    }

    /**
     * Whether the clicked position can be the target of {@code source}: it has to be a container of the kind <b>at least
     * one</b> of the source's two rows delivers into (a block of this line is answered by its own manual rows - role 2 for
     * items, role 65 for fluids).
     *
     * <p><b>Half a match is enough, on purpose</b>: the player may want to use only the item half or only the fluid half,
     * so a chest is a legal binding for a block that carries both rows even though the fluid row can never fill it. That
     * is not a contradiction with delivery any more: the row that cannot use the target sends nothing to it and leaves the
     * binding alone ({@link #pe$containerKinds}, and the two ports' {@code pe$tick}).</p>
     */
    private static boolean acceptable(MTEHatchProjectEBase source, World world, int x, int y, int z) {
        if (world == null) return false;
        final TileEntity target = world.getTileEntity(x, y, z);
        if (target == null) return false;
        // A block of this line is never its own target: its own rows would deliver into themselves.
        final IMetaTileEntity targetMte = target instanceof IGregTechTileEntity
            ? ((IGregTechTileEntity) target).getMetaTileEntity() : null;
        if (targetMte == source) return false;
        final int kinds = pe$containerKinds(target);
        // The slot counts above are class properties: every block of this line that declares row 64 carries the same
        // count whether the player has the row switched on or not. Delivery is not - both ports' pe$tick start with
        // functional(), which is pe$roleEnabled(row) and nothing else. Asking only the count therefore accepted a
        // binding the block could never honour: the chat said "bound" and the port then sent nothing, every tick,
        // silently. So the bind test asks the same question delivery asks, through the same method - a row that is
        // off is not a legal target for this block, and the caller answers it with pe.gt.hatch.send.unsupported.
        final boolean items = source.pe$roleEnabled(HatchRole.WIRELESS_SEND_BUS)
            && source.pe$wirelessSendSlots() > 0
            && (kinds & PE_TARGET_CONTAINER_ITEMS) != 0;
        final boolean fluids = source.pe$roleEnabled(HatchRole.WIRELESS_SEND_HATCH)
            && source.pe$wirelessSendHatchSlots() > 0
            && (kinds & PE_TARGET_CONTAINER_FLUIDS) != 0;
        return items || fluids;
    }

    /** The block at that position, if it is one of this line and carries at least one wireless send row. */
    private static MTEHatchProjectEBase hatch(World world, int x, int y, int z) {
        if (world == null) return null;
        final TileEntity tile = world.getTileEntity(x, y, z);
        final IMetaTileEntity mte = tile instanceof IGregTechTileEntity
            ? ((IGregTechTileEntity) tile).getMetaTileEntity() : null;
        if (!(mte instanceof MTEHatchProjectEBase)) return null;
        final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) mte;
        return hatch.pe$wirelessSendSlots() > 0 || hatch.pe$wirelessSendHatchSlots() > 0 ? hatch : null;
    }

    private static void clear(ItemStack stone) {
        if (stone.hasTagCompound()) stone.getTagCompound()
            .removeTag(KEY);
    }

    /**
     * Drops the selection this stone carries, if any, and answers whether one was actually there. The removal itself is
     * {@link #clear}, so this entry point and the four clicks that already cancel a selection cannot drift apart. Never
     * touches the binding: that one lives on the block ({@link MTEHatchProjectEBase#pe$wirelessBind}).
     */
    public static boolean clearPending(ItemStack stone) {
        if (stone == null || pending0(stone) == null) return false;
        clear(stone);
        return true;
    }
}
