package moze_intel.projecte.integration.gt;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;

/**
 * <b>Role 55's celestial node anchor, the logic half</b> ({@link HatchRole#NODE_ANCHOR_CELESTIAL}): one slot that eats any
 * item for its Thaumcraft aspects, the five forced node types, the refining switch and the four state bits the user has specced
 * as flags only. Its window is W4's, so nothing here draws anything and every entry point is a server method a button will
 * call.
 *
 * <p><b>The binding is not this port's.</b> Role 56 already binds a node per block - a casting wand clicked on the block, the
 * first node along the block's own facing within sixteen blocks, stored under {@code peNodeX}/{@code peNodeY}/{@code peNodeZ}/
 * {@code peNodeBound} in the block's own save ({@link PeThaumcraftNodeLink#pe$bind}, {@link PeThaumcraftNodeLink#pe$read}) -
 * and <b>this row shares that one binding on purpose</b>: two rows on one block, two bindings to keep in step and two ways for
 * the pair to disagree is a worse trade than one node per block. So {@link #pe$binding()} asks the block's role 56 port for the
 * triple and this class stores no coordinate of its own. The cost is stated rather than hidden: on a block whose row 56 was
 * never on there is no producer for that triple, and this row reports {@link PeNodeAnchorCore#PE_STATE_UNBOUND}.</p>
 *
 * <p><b>No Thaumcraft type is named here</b>, not even an api one: the node, its type, its caps, the draw and the feed all go
 * through {@link PeThaumcraftNodeLink}, and every formula through {@link PeNodeAnchorCore}. The mod's presence is asked once,
 * in {@link #functional()}.</p>
 *
 * <p><b>What each switch does now.</b> All five are real rules, and each one is a call rather than a state of its own:</p>
 * <ul>
 * <li><b>refined</b> - one refill a second ({@link PeNodeAnchorCore#pe$refill});</li>
 * <li><b>stabilised / stabilised advanced</b> - write the bound node's {@code nodeLock}: {@code 1} behind the plain switch,
 * {@code 2} behind the advanced one, {@code 0} when both are off. The number is {@link PeNodeAnchorCore#pe$nodeLock} and
 * nowhere else; the write is {@link PeThaumcraftNodeLink#pe$setNodeLockAt} (reflection, because that field is
 * {@code thaumcraft.common}'s);</li>
 * <li><b>charged</b> - the node transducer: switching it swaps the bound node for an energized one and back
 * ({@link PeThaumcraftNodeLink#pe$convert}), on the edge only, and only behind one of the two stabilisers;</li>
 * <li><b>view radius</b> - an integer {@code 0..32} ({@link #pe$viewRadius}), leased to the hungry node once a second
 * ({@link #pe$leaseRadius}) so {@code PeNodeAnchorHungryMixin} can act on it: {@code 0} stops the bite, {@code 16} is
 * Thaumcraft's own reach and steps the mixin aside, anything else is that reach.</li>
 * </ul>
 *
 * <p><b>Two of the four old bits are gone as bits.</b> A radius is not a boolean, so {@code peNodeViewRadius} is an integer
 * now; and the stabilisation pair no longer merely remembers itself, it locks the node. The <b>charged</b> bit is the one that
 * did not fit a byte: an energized node is a different tile entity, so the bit is a remembered intent and the tile is the
 * truth.</p>
 */
public class MTEHatchNodeAnchorPort extends MTEHatchInputBus implements HatchPort {

    /** The one slot of this row: it takes any item at all and destroys what it can pay for. */
    public static final int PE_INPUT_SLOT = 0;
    /** Whole inventory: one slot, because this row holds nothing else. */
    public static final int PE_INVENTORY_SIZE = PE_INPUT_SLOT + 1;

    /** {@code peNodeRefined}: the block's own refining bit, one per block like the binding it refines. */
    public static final String NBT_REFINED = "peNodeRefined";
    /** {@code peNodeCharged}: a state bit, effect pending a specification. */
    public static final String NBT_CHARGED = "peNodeCharged";
    /** {@code peNodeStabilised}: a state bit, and the prerequisite of {@link #NBT_STABILISED_ADVANCED}. */
    public static final String NBT_STABILISED = "peNodeStabilised";
    /** {@code peNodeStabilisedAdvanced}: a state bit that may only be switched on while {@link #NBT_STABILISED} is on. */
    public static final String NBT_STABILISED_ADVANCED = "peNodeStabilisedAdvanced";
    /**
     * {@code peNodeViewRadius}: <b>the radius, an integer from 0 to 32</b> ({@link PeNodeAnchorCore#PE_RADIUS_NATIVE} when the
     * row is fresh). It used to be a boolean; a save written by that build carries a {@code 0}/{@code 1} under this key, which
     * is read as the radius it spells - a value outside {@code [0, 32]} is clamped, so no old save can invent one.
     */
    public static final String NBT_VIEW_RADIUS = "peNodeViewRadius";
    /** NBT key of the last status line inside this port's own tag. */
    public static final String NBT_STATUS = "peNodeAnchorStatus";

    /** The line written when the node could not take a single point: nothing is destroyed on that answer. */
    public static final String PE_STATUS_FULL = "node full";
    /** The line an energized node writes instead of a digest: its essentia is unlimited, so the item is not destroyed. */
    public static final String PE_STATUS_INFINITE = "changed node";
    /** The transducer's prerequisite: nothing converts a node the two stabilisers have not locked first. */
    public static final String PE_STATUS_NEEDS_STABILISED = "needs stabilised";
    /** The line a conversion that did not happen writes; the switch goes back to where it was. */
    public static final String PE_STATUS_TRANSDUCER = "transducer failed";
    /** The refusal of the two stabilisers and of the radius on an energized node: neither switch has a meaning there. */
    public static final String PE_STATUS_NEEDS_NORMAL = "needs a normal node";

    /** The block this port belongs to; its active role set decides whether the port does anything. */
    private final MTEHatchProjectEBase pe$host;

    /** The block's refining bit: a real rule, one refill a second. */
    private boolean pe$refined;
    /** The charged bit; switching it converts the bound node with the transducer ({@link #pe$setCharged}). */
    private boolean pe$charged;
    /** A state bit, and the prerequisite the advanced one is judged against. */
    private boolean pe$stabilised;
    /** A state bit, refused unless {@link #pe$stabilised} is on. */
    private boolean pe$stabilisedAdvanced;
    /** The view radius in blocks, {@code 0..32}; {@link PeNodeAnchorCore#PE_RADIUS_NATIVE} means "leave Thaumcraft alone". */
    private int pe$viewRadius = PeNodeAnchorCore.PE_RADIUS_NATIVE;
    /** The line the panel prints: the last refusal or the last digest, empty when nothing has happened yet. */
    private String pe$status = "";

    public MTEHatchNodeAnchorPort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        super("pe.thaumcraft.nodeanchor", aTier, PE_INVENTORY_SIZE, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
        // One slot and no pattern area: sorting could only move the item this row is about to eat.
        this.disableSort = true;
    }

    // ---------------------------------------------------------------- the shared binding

    /**
     * <b>The block's one binding, read from its role 56 port</b>, or {@code null} while there is none - see the class note for
     * why this row keeps no triple of its own.
     */
    public final int[] pe$binding() {
        final MTEHatchHeavenlyResearchPort shared = pe$host == null ? null : pe$host.pe$heavenlyPortIfAny();
        if (shared == null || !shared.pe$nodeBound()) return null;
        return new int[] { shared.pe$nodeX(), shared.pe$nodeY(), shared.pe$nodeZ() };
    }

    /** Whether the bound node stands in a resident chunk and is really there; the triple itself is {@link #pe$binding()}. */
    public final boolean pe$nodePresent(World world, int[] triple) {
        if (triple == null) return false;
        if (!PeThaumcraftNodeLink.pe$checkable(world, triple[0], triple[1], triple[2])) return false;
        return PeThaumcraftNodeLink.pe$aspectsAt(world, triple[0], triple[1], triple[2]) != null;
    }

    /**
     * <b>What the first row of the panel says</b>: unbound, not loaded, gone, or bound - the three facts the port can really
     * see, kept apart by {@link PeNodeAnchorCore#pe$nodeState} (see its note on why "not loaded" is not "gone").
     */
    public final String pe$nodeStateText(World world) {
        final int[] triple = pe$binding();
        if (triple == null) return PeNodeAnchorCore.pe$nodeState(false, true, true);
        final boolean resident = PeThaumcraftNodeLink.pe$checkable(world, triple[0], triple[1], triple[2]);
        if (!resident) return PeNodeAnchorCore.pe$nodeState(true, false, false);
        return PeNodeAnchorCore.pe$nodeState(true, true, pe$nodePresent(world, triple));
    }

    // ---------------------------------------------------------------- the five forced types

    /**
     * <b>The type the bound node has right now</b>, as the panel prints it, or {@code ""} when there is nothing to read.
     */
    public final String pe$nodeType(World world) {
        final int[] triple = pe$binding();
        if (world == null || triple == null) return "";
        return PeThaumcraftNodeLink.pe$nodeTypeAt(world, triple[0], triple[1], triple[2]);
    }

    /**
     * <b>The entry point a W4 list button calls: force the bound node to {@code type}.</b> All of the rule is the seam's
     * ({@link PeThaumcraftNodeLink#pe$setNodeTypeAt}): the same type is a no-op and costs no cap, a real switch cuts every
     * aspect's cap to 4/5, clips the vis that no longer fits and marks the node dirty for the clients.
     *
     * @return whether a real switch happened - {@code false} for a same-type call, which writes nothing at all
     */
    public final boolean pe$setNodeType(String type) {
        if (!functional()) return false;
        if (!PeNodeAnchorCore.pe$isType(type)) {
            pe$status = "unknown type " + type;
            return false;
        }
        final World world = pe$world();
        final int[] triple = pe$binding();
        if (world == null || triple == null) {
            pe$status = PeNodeAnchorCore.PE_STATE_UNBOUND;
            return false;
        }
        if (!PeThaumcraftNodeLink.pe$setNodeTypeAt(world, triple[0], triple[1], triple[2], type)) return false;
        pe$status = "type -> " + type;
        return true;
    }

    /** Whether the bound node is {@code HUNGRY}, which is what {@link #pe$setViewRadius} is judged against. */
    public final boolean pe$hungryNode(World world) {
        return PeNodeAnchorCore.PE_TYPE_HUNGRY.equals(pe$nodeType(world));
    }

    // ---------------------------------------------------------------- the refining switch

    /** The block's refining bit; {@code true} means one refill a second, see {@link #pe$tick}. */
    public final boolean pe$refined() {
        return pe$refined;
    }

    /** Sets the refining bit; switching it off only stops the refill, nothing else. */
    public final void pe$setRefined(boolean on) {
        pe$refined = on;
    }

    // ---------------------------------------------------------------- the four state bits

    /** The charged bit: whether this row asked the node transducer to keep the bound node energized. */
    public final boolean pe$charged() {
        return pe$charged;
    }

    /**
     * <b>Sets {@link #NBT_CHARGED} and, on the edge only, converts the bound node with the node transducer</b>: on turns it
     * into an energized node, off turns it back ({@link PeThaumcraftNodeLink#pe$convert}, which carries the type, the modifier
     * and the aspect base across, and re-resolves the tile entity). A conversion that fails leaves the bit where it was and
     * writes {@link #PE_STATUS_TRANSDUCER}.
     *
     * <p><b>The prerequisite is the block's own.</b> A node transducer only takes a node that is protected by a node
     * stabiliser, so switching the charged bit on needs {@link #pe$stabilised} or {@link #pe$stabilisedAdvanced}; without one
     * of them the call is refused with {@link #PE_STATUS_NEEDS_STABILISED} and nothing is placed.</p>
     *
     * <p><b>Only edges convert.</b> Nothing here checks the node per tick: the swap happens when this method is called with a
     * value the bit does not already hold, so a row that is switching something else never re-runs a conversion. A save is
     * <b>not</b> converted on load either - after a reload the node stays whatever it is, and the player's next click is what
     * puts the two back in step (the bit itself is saved, so the panel shows the truth the player last asked for).</p>
     *
     * @return whether the bit now holds what was asked
     */
    public final boolean pe$setCharged(boolean on) {
        if (pe$charged == on) return true;
        if (on && !pe$stabilised && !pe$stabilisedAdvanced) {
            pe$status = PE_STATUS_NEEDS_STABILISED;
            return false;
        }
        final World world = pe$world();
        final int[] triple = pe$binding();
        if (world == null || triple == null) {
            pe$status = PeNodeAnchorCore.PE_STATE_UNBOUND;
            return false;
        }
        if (!PeThaumcraftNodeLink.pe$convert(world, triple[0], triple[1], triple[2], on)) {
            pe$status = PE_STATUS_TRANSDUCER;
            return false;
        }
        pe$charged = on;
        // 新方块实体上没有锁字段的旧值:两个稳定化开关在位,"新节点"要按它们重新锁一次。
        pe$applyLock();
        pe$status = PeThaumcraftNodeLink.pe$kindText(world, triple[0], triple[1], triple[2]);
        return true;
    }

    /** A state bit: <b>effect waits for a specification</b>; also the prerequisite of {@link #pe$setStabilisedAdvanced}. */
    public final boolean pe$stabilised() {
        return pe$stabilised;
    }

    /**
     * <b>Sets {@link #NBT_STABILISED} and writes the node lock the two bits now spell</b> ({@link #pe$applyLock}): the plain
     * stabiliser's {@code 1}, the advanced one's {@code 2}, or {@code 0} when both are off. The arithmetic is
     * {@link PeNodeAnchorCore#pe$nodeLock} and nowhere else, so the two switches can never disagree.
     */
    public final void pe$setStabilised(boolean on) {
        pe$stabilised = on;
        pe$applyLock();
    }

    /** A state bit: <b>effect waits for a specification</b>. */
    public final boolean pe$stabilisedAdvanced() {
        return pe$stabilisedAdvanced;
    }

    /**
     * <b>Switching this on needs the plain stabilisation on</b> ({@link PeNodeAnchorCore#pe$advancedAllowed}); switching it off
     * is always allowed. A refusal writes the reason and changes nothing.
     *
     * @return whether the bit now holds what was asked
     */
    public final boolean pe$setStabilisedAdvanced(boolean on) {
        if (!PeNodeAnchorCore.pe$advancedAllowed(pe$stabilised, on)) {
            pe$status = "advanced stabilisation needs stabilisation";
            return false;
        }
        pe$stabilisedAdvanced = on;
        pe$applyLock();
        return true;
    }

    /** The view radius in blocks, {@code 0..32}; {@code 16} is Thaumcraft's own reach and the value nothing intervenes at. */
    public final int pe$viewRadius() {
        return pe$viewRadius;
    }

    /**
     * <b>Sets the radius, clamped into {@code [0, 32]} by {@link PeNodeAnchorCore#pe$radius}</b>, and refuses on a node the
     * radius cannot govern.
     *
     * <p>Two refusals, both written to the status line: an <b>energized</b> node has no hungry pass to steer
     * ({@link #PE_STATUS_NEEDS_NORMAL}), and a node that is not {@code HUNGRY} cannot be given a radius above zero - a radius
     * that is being switched <b>off</b> ({@code 0}) is always accepted, on the same "a switch you cannot turn off is a trap"
     * rule the two stabilisers follow ({@link PeNodeAnchorCore#pe$radiusAllowed}).</p>
     *
     * @return whether the radius now holds what was asked
     */
    public final boolean pe$setViewRadius(int radius) {
        final int wanted = PeNodeAnchorCore.pe$radius(radius);
        if (pe$energized()) {
            pe$status = PE_STATUS_NEEDS_NORMAL;
            return false;
        }
        if (!PeNodeAnchorCore.pe$radiusAllowed(pe$hungryNode(pe$world()), wanted > PeNodeAnchorCore.PE_RADIUS_MIN)) {
            pe$status = "view radius needs a hungry node";
            return false;
        }
        pe$viewRadius = wanted;
        return true;
    }

    /** Whether the bound node is an energized one - the kind that holds essentia without limit. */
    public final boolean pe$energized() {
        final World world = pe$world();
        final int[] triple = pe$binding();
        return world != null && triple != null && PeThaumcraftNodeLink.pe$energizedAt(world, triple[0], triple[1], triple[2]);
    }

    /** Whether this row may steer the radius at all: a hungry <b>plain</b> node, which is the only kind that eats blocks. */
    public final boolean pe$radiusUsable() {
        return pe$hungryNode(pe$world()) && !pe$energized();
    }

    /**
     * <b>Writes the node lock the two stabilisation bits spell</b> ({@link PeNodeAnchorCore#pe$nodeLock}) onto the bound node,
     * and says so on the status line when it could not: an energized node has no {@code nodeLock} field, so the two switches
     * are meaningless there ({@link #PE_STATUS_NEEDS_NORMAL}).
     */
    private void pe$applyLock() {
        final World world = pe$world();
        final int[] triple = pe$binding();
        if (world == null || triple == null) return;
        final int lock = PeNodeAnchorCore.pe$nodeLock(pe$stabilised, pe$stabilisedAdvanced);
        if (PeThaumcraftNodeLink.pe$setNodeLockAt(world, triple[0], triple[1], triple[2], lock) < 0) {
            pe$status = PE_STATUS_NEEDS_NORMAL;
        }
    }

    // ---------------------------------------------------------------- the clock

    /**
     * <b>The once-a-second half, driven by the block</b> (a port is not the base tile's MTE, so GregTech never ticks it): the
     * refining refill, then the slot's digest. Server side only - the block's own post-tick returns on a client before it
     * reaches this, and both halves read a world the client would have to answer "unloaded" about.
     *
     * <p><b>The refill is one call into the seam</b> ({@link PeThaumcraftNodeLink#pe$refineAt}): the six primordial aspects,
     * each one raised by {@link PeNodeAnchorCore#pe$refill} of its own cap, and a dirty mark so the clients see it.</p>
     */
    public final void pe$tick(long aTick) {
        if (!functional()) return;
        final World world = pe$world();
        if (world == null) return;
        final int[] triple = pe$binding();
        if (triple == null) return;
        if (pe$refined) PeThaumcraftNodeLink.pe$refineAt(world, triple[0], triple[1], triple[2]);
        pe$leaseRadius(world, triple);
        pe$digest(world, triple[0], triple[1], triple[2]);
    }

    /**
     * <b>Renews (or drops) the radius lease of the bound node, once a second</b> - the same clock that renews the binding.
     *
     * <p>This is what keeps {@code PeNodeAnchorHungryMixin} cheap: the mixin asks the registry one question at the head of a
     * hungry pass and never walks a world to find the chamber. A lease says "this node eats inside this radius"; a node that
     * is not {@code HUNGRY} any more, or a row that cannot speak for the node, releases its entry instead of leaving a stale
     * radius behind. The lease also <b>expires</b> ({@link PeNodeAnchorCore#PE_RADIUS_LEASE_MS}), so three missed seconds -
     * the chunk unloading, the block breaking - is the most a forgotten radius can outlive its row.</p>
     *
     * <p>{@code 0} is leased like any other radius on purpose: zero is the value that <b>cancels</b> the hungry passes, so it
     * has to reach the registry rather than mean "say nothing".</p>
     */
    private void pe$leaseRadius(World world, int[] triple) {
        final int dim = world.provider.dimensionId;
        if (!pe$hungryNode(world)) {
            PeNodeAnchorCore.pe$radiusRelease(dim, triple[0], triple[1], triple[2]);
            return;
        }
        PeNodeAnchorCore.pe$radiusLease(dim, triple[0], triple[1], triple[2], pe$viewRadius, System.currentTimeMillis());
    }

    /**
     * <b>Destroys the whole slot for its essentia, which buys the node a higher ceiling.</b> The stack's own aspects (times
     * {@code stackSize}) are offered aspect by aspect through {@link PeThaumcraftNodeLink#pe$feedAt}, which raises each of
     * their {@code getNodeVisBase} figures rather than filling the node; a stack that carries aspects but could raise nothing
     * (every aspect of it already at the api's own ceiling) stays in the slot with {@link #PE_STATUS_FULL} on the line, because
     * eating an item for nothing is a worse failure than a full slot. A stack that carries no aspect at all is destroyed on the
     * spot - it can never feed a node, so holding it would block the slot forever. An <b>energized</b> node is skipped whole
     * ({@link #PE_STATUS_INFINITE}) and its item is never destroyed.
     *
     * <p><b>One line of diagnostic per digest</b>: the count, the item and the ceiling it bought, kept on {@link #pe$status}
     * for the panel and for the block's own mirrored copy; the log gets one bounded {@code PEDiagnostics.mark} and no
     * per-second spam (see {@link PEDiagnostics}).</p>
     */
    private void pe$digest(World world, int x, int y, int z) {
        final ItemStack stack = pe$slot();
        if (stack == null || stack.stackSize <= 0) return;
        // 充能节点是无限的:灌不进去也没有意义,所以这一格整段跳过、物品一个也不销毁。
        if (PeThaumcraftNodeLink.pe$energizedAt(world, x, y, z)) {
            pe$status = PE_STATUS_INFINITE;
            return;
        }
        final boolean carries = PeThaumcraftNodeLink.pe$carriesAspects(stack);
        final int fed = PeThaumcraftNodeLink.pe$feedAt(world, x, y, z, stack);
        if (carries && fed <= 0) {
            // 上限一点也提不上去(每种源质都已经在 api 的天花板上):这一份不销毁——白吃玩家的物品比卡住一格更坏。
            pe$status = PE_STATUS_FULL;
            return;
        }
        pe$status = "destroyed " + stack.stackSize + " x " + pe$itemName(stack) + " -> cap +" + fed;
        PEDiagnostics.mark("pe.thaumcraft.node.anchor.digest");
        setInventorySlotContents(PE_INPUT_SLOT, null);
    }

    /** The registry name of a stack's item, or {@code "?"} when the registry answers nothing - one diagnostic only. */
    private static String pe$itemName(ItemStack stack) {
        final String name = Item.itemRegistry.getNameForObject(stack.getItem());
        return name == null ? "?" : name;
    }

    // ---------------------------------------------------------------- the page

    /**
     * <b>这一格收不收这份物品</b>（只读访问器，不写任何东西）：角色 55 的那一格<b>什么都收</b>——它把物品换成源质，
     * 一份源质都换不到时留在格子里（{@link #PE_STATUS_FULL}），一份源质都不带的物品当场销毁，两条路都不拒收。
     * 所以这条门只回答“是不是本行那一个格子、拿到的是一个真物品”，与窗口 {@code ContentSlot#isItemValid} 问的
     * 是<b>同一个</b>规则，而不是在窗口里另写一份。
     */
    public final boolean pe$accepts(int index, ItemStack stack) {
        return index == PE_INPUT_SLOT && stack != null && stack.stackSize > 0;
    }

    /** The stack in this row's only slot, or {@code null}. */
    public final ItemStack pe$slot() {
        final ItemStack[] inventory = mInventory;
        if (inventory == null || inventory.length <= PE_INPUT_SLOT) return null;
        return inventory[PE_INPUT_SLOT];
    }

    // ---------------------------------------------------------------- the line

    /** The recorded refusal or digest, or {@code null} when nothing has happened yet. */
    public final String pe$status() {
        return pe$status;
    }

    /**
     * <b>The line the panel prints</b>: the binding's state, the node's type and the bits that are on, then the last refusal or
     * digest when there is one. Empty while the row is off, so a block that does not carry it prints nothing.
     */
    public final String pe$statusText() {
        if (!functional()) return "";
        final World world = pe$world();
        final String state = pe$nodeStateText(world);
        final String type = pe$nodeType(world);
        final StringBuilder line = new StringBuilder(state);
        if (!type.isEmpty()) line.append(" type ").append(type);
        // 普通节点还是充能节点:这是玩家唯一能看出"换能器把方块实体换掉了"的地方。
        final int[] triple = pe$binding();
        if (triple != null) {
            final String kind = PeThaumcraftNodeLink.pe$kindText(world, triple[0], triple[1], triple[2]);
            if (!kind.isEmpty()) line.append(' ').append(kind);
        }
        if (pe$refined) line.append(" refined");
        if (pe$charged) line.append(" charged");
        if (pe$stabilised) line.append(" stabilised");
        if (pe$stabilisedAdvanced) line.append(" stabilised+");
        line.append(" radius ").append(pe$viewRadius);
        if (!pe$status.isEmpty()) line.append(" | ").append(pe$status);
        return line.toString();
    }

    // ---------------------------------------------------------------- NBT

    /** Writes the five bits and the status line; the slot travels through the block's own slot codec. */
    public final void pe$writeToNBT(NBTTagCompound tag) {
        if (tag == null) return;
        tag.setBoolean(NBT_REFINED, pe$refined);
        tag.setBoolean(NBT_CHARGED, pe$charged);
        tag.setBoolean(NBT_STABILISED, pe$stabilised);
        tag.setBoolean(NBT_STABILISED_ADVANCED, pe$stabilisedAdvanced);
        tag.setInteger(NBT_VIEW_RADIUS, pe$viewRadius);
        tag.setString(NBT_STATUS, pe$status == null ? "" : pe$status);
    }

    /** Reads them back; an absent key loads as {@code false}, which is what a save written before this row carries. */
    public final void pe$readFromNBT(NBTTagCompound tag) {
        if (tag == null) return;
        pe$refined = tag.getBoolean(NBT_REFINED);
        pe$charged = tag.getBoolean(NBT_CHARGED);
        pe$stabilised = tag.getBoolean(NBT_STABILISED);
        pe$stabilisedAdvanced = tag.getBoolean(NBT_STABILISED_ADVANCED);
        // 老存档里这个键是布尔(0/1):它的 getInteger 读不到就是 16,也就是原生半径,两代存档都不会凭空出现一个半径。
        pe$viewRadius = tag.hasKey(NBT_VIEW_RADIUS)
            ? PeNodeAnchorCore.pe$radius(tag.getInteger(NBT_VIEW_RADIUS))
            : PeNodeAnchorCore.PE_RADIUS_NATIVE;
        pe$status = tag.hasKey(NBT_STATUS) ? tag.getString(NBT_STATUS) : "";
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.NODE_ANCHOR_CELESTIAL;
    }

    /**
     * A port whose role is switched off keeps its place in the block's port map and does nothing (see {@link HatchPort}).
     * Thaumcraft itself is part of the answer: with the mod absent there is no node to write and no aspect to read.
     */
    @Override
    public boolean functional() {
        return PeThaumcraftLink.pe$present() && pe$host != null
            && pe$host.pe$roleEnabled(HatchRole.NODE_ANCHOR_CELESTIAL);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchNodeAnchorPort(pe$host, mTier, mDescriptionArray);
    }

    /** The world of the block this port belongs to, or {@code null} while it is not in one. */
    private World pe$world() {
        final IGregTechTileEntity base = pe$host == null ? null : pe$host.getBaseMetaTileEntity();
        return base == null ? null : base.getWorld();
    }
}
