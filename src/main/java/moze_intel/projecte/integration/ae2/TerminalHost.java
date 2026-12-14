package moze_intel.projecte.integration.ae2;

import java.util.UUID;

import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.tile.misc.TileSecurity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;

/**
 * Decouples the terminal container from whatever backs it - a block, an AE2 part, or the item a portable terminal rides
 * in - so the container never asks which form it is talking to: every form dependent branch is either a {@link #caps()}
 * bit or a method of this contract.
 */
public interface TerminalHost {
    /** No capability bits: the block form. */
    int CAP_NONE = 0;
    /** The host rides in a player inventory slot: the container locks that slot and the host can be lost. */
    int CAP_ITEM_HOST = 1;
    /**
     * The host can name what interrupted a session ({@link #failure}), and the container then closes the window with a
     * localized line instead of leaving it frozen. Only the portable form carries this bit: the block and part forms
     * keep their existing silent behaviour, on purpose.
     */
    int CAP_INTERRUPT_NOTICES = 2;

    /** {@link #failure} answers; {@link #FAIL_NONE} means the host can serve the session. */
    int FAIL_NONE = 0, FAIL_NETWORK_OFFLINE = 1, FAIL_SECURITY_UNLOADED = 2, FAIL_SECURITY_MISSING = 3,
            FAIL_DIMENSION = 4, FAIL_HOST_LOST = 5;

    /**
     * W59: the management and encoding switches ride in one compound of the host itself - the item NBT of the portable
     * form, the tile or part NBT of the other two. This is their only storage: the container keeps no field for any of
     * them, so a switch cannot disagree with itself the way the two combine/mergeMaterials flags of the reference mod
     * did. Display choices only, never a gameplay permission.
     */
    String SETTINGS_KEY = "peTerminalSettings";
    /**
     * The ten switches, one key each inside {@link #SETTINGS_KEY}; values are ints, booleans as 1 and 0. Two are
     * P2-CD's encoding options and their names say what they are allowed to touch: {@link #MERGE_TRANSFER} only acts on
     * a recipe that a NEI transfer brings in (never on a hand built grid), {@link #CYCLE_OUTPUT} only on the output
     * column of a processing pattern. The third is P2-E's hot-ingot mapping, {@link #HOT_INGOT}, which acts on the cells
     * of the encoder column only (see {@code TerminalContainer.encoderGhost}) and reads as off while unset. The last two
     * are the AE2FC alignment switches below. None of them is stored anywhere else.
     */
    String UPLOAD = "upload", DISPLAY_MODE = "displayMode", SHOW_SLOTS = "showSlots", SEARCH_MODE = "searchMode",
            EXPANDED = "expanded", MERGE_TRANSFER = "mergeTransfer", CYCLE_OUTPUT = "cycleOutputs",
            HOT_INGOT = "hotIngot";
    /**
     * AE2FC alignment (see docs/align-pattern/ALIGN-天权终端-操作模式对齐.md): {@link #PRIORITIZE} is the reference
     * mod's "fluid prioritized" switch - 1 puts the fluid cells of the two ghost regions ahead of the item cells when the
     * region is re-sorted, 0 keeps the item-first order - and {@link #INVERTED} is its {@code PatternTerminal.Invert}
     * switch, the two regions swapping places vertically (the reference mod swings them left/right because its columns
     * are horizontal; this window stacks them). Both are display choices of the editor, so they live here with the eight
     * above and are written by the same action.
     */
    String PRIORITIZE = "prioritize", INVERTED = "inverted";

    /**
     * 3x3 手摆格的<b>语义开关</b>：0 = 合成台（格子里的东西是真物品，NEI 补全必须由真实持有支撑），
     * 1 = 编码态（回落到样板终端：NEI 补全只写编码区的 ghost，不需要也不产生任何真物品）。
     *
     * <p><b>为什么必须有一个开关。</b>没有它时同一块 3x3 同时扮演两个角色：{@code fillCrafting} 把配方物品
     * 直接写进真实合成矩阵 {@code crafting}（不查网络、不查背包、不查 EXTRACT 权限），而
     * {@code onCraftMatrixChanged} 会立刻算产物并 {@code persist()} 落盘——那就是"用 NEI 快速补全把没有的
     * 物品变出来"的完整链路。两种语义只能显式二选一，见 {@code TerminalContainer#fillCrafting}。</p>
     */
    String CRAFT_MODE = "craftMode";
    /**
     * A2: the upload map - one search key, one interface identity in the {@code dim/x/y/z/side} form of
     * {@link TerminalContainer.InterfaceRef#key()}. It lives next to {@link #SETTINGS_KEY} for the same reason: the host
     * owns it, the container keeps no field for it, so there is exactly one copy per terminal and a missing or damaged
     * compound degrades to an empty map instead of a failed delivery.
     */
    String UPLOAD_MAP_KEY = "peTerminalUploadMap";

    /** Value of one switch, or {@code fallback} while this host carries no value for it. */
    int setting(String key, int fallback);

    /** Writes one switch into this form's own storage; the caller dirties the host afterwards. */
    void setSetting(String key, int value);

    /**
     * The upload map of this host (A2), or null while it carries none and {@code create} is false - a read must never
     * write a tag onto a host that never had one. The block and part forms hold the compound in memory and only save it
     * with the rest of the tile, so {@code create} changes nothing there; the portable form writes it into the item.
     */
    NBTTagCompound uploadMap(boolean create);

    IInventory inventory();
    IGridNode node();
    IActionHost actionHost();
    /** Writes the inventory back to where this form keeps it; false when the host is gone and owns no write any more. */
    boolean markDirty();
    boolean stillValid(EntityPlayer player);
    /** {@link #CAP_ITEM_HOST} / {@link #CAP_INTERRUPT_NOTICES} bits of this form. */
    int caps();
    /** Player inventory slot the host rides in, or -1 when the host is not an item. */
    int hostSlot();
    /** True when {@code stack} is this host or a copy of it, so it must never be stored into the host's own network. */
    boolean owns(ItemStack stack);
    /**
     * What interrupted the session right now, one of the {@code FAIL_*} constants. Only asked when
     * {@link #CAP_INTERRUPT_NOTICES} is set, and only a portable host ever answers something other than FAIL_NONE.
     */
    int failure(EntityPlayer player);

    /** True while no live container holds this host; the session of a player who has moved on is stale, not live. */
    boolean sessionFree();
    /** Registers {@code session} as the one live session, when the host is free. */
    void claimSession(TerminalContainer session);
    /** Releases the host when {@code session} holds it. */
    void releaseSession(TerminalContainer session);

    static TerminalHost of(TileSuperTerminal tile) { return new Tile(tile); }

    static TerminalHost portable(EntityPlayer player, ItemPortableTerminal item, ItemStack stack, int slot) {
        return new Portable(player, item, stack, slot);
    }

    /** Block form: the terminal tile owns the inventory, the grid node and the single session. */
    final class Tile implements TerminalHost {
        private final TileSuperTerminal tile;
        Tile(TileSuperTerminal tile) { this.tile = tile; }

        @Override public IInventory inventory() { return tile.getInternalInventory(); }
        @Override public IGridNode node() { return tile.getActionableNode(); }
        @Override public IActionHost actionHost() { return tile; }
        @Override public boolean markDirty() { tile.markDirty(); return true; }

        @Override public boolean stillValid(EntityPlayer player) {
            return !tile.isInvalid() && tile.getWorldObj() != null && player.worldObj == tile.getWorldObj()
                    && player.getDistanceSq(tile.xCoord + .5, tile.yCoord + .5, tile.zCoord + .5) <= 64
                    && player.worldObj.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile;
        }

        @Override public int caps() { return CAP_NONE; }
        @Override public int hostSlot() { return -1; }
        @Override public boolean owns(ItemStack stack) { return false; }
        @Override public int failure(EntityPlayer player) { return FAIL_NONE; }

        @Override public int setting(String key, int fallback) {
            NBTTagCompound settings = tile.settings();
            return settings.hasKey(key, 3) ? settings.getInteger(key) : fallback;
        }

        @Override public void setSetting(String key, int value) { tile.settings().setInteger(key, value); }

        @Override public NBTTagCompound uploadMap(boolean create) { return tile.uploadMap(); }

        /**
         * The session lives on the tile ({@link TileSuperTerminal#openSession}), and it only counts while the player
         * who opened it still has this very container open: a crashed or logged out player must not block the block.
         */
        @Override public boolean sessionFree() {
            return tile.openSession == null || tile.openSession.player.openContainer != tile.openSession;
        }

        @Override public void claimSession(TerminalContainer session) {
            if (sessionFree()) tile.openSession = session;
        }

        @Override public void releaseSession(TerminalContainer session) {
            if (tile.openSession == session) tile.openSession = null;
        }
    }

    /**
     * Portable form: the inventory lives in the save's {@link TerminalInventoryStore} under the identity the item
     * carries, so the item NBT holds one id instead of 404 serialized slots, and nothing is serialized per action.
     */
    final class Portable implements TerminalHost {
        /** Item NBT key of the store record; the name never leaves this package. */
        private static final String ID_KEY = "peTerminalInvUUID";
        /**
         * Security terminal position, written by {@link ItemPortableTerminal#bind}. Mirrored here because that class
         * owns those keys and is outside this change: once {@link ItemPortableTerminal#security} answers null they are
         * the only way to tell "the security terminal's chunk is not loaded" from "the security terminal is gone".
         */
        private static final String SEC_DIM = "peSecurityDim", SEC_X = "peSecurityX", SEC_Y = "peSecurityY",
                SEC_Z = "peSecurityZ";

        private final EntityPlayer player;
        private final ItemPortableTerminal item;
        private final int slot;
        /** Dimension the session was opened in; the container cannot survive a world change. */
        private final int openDim;
        private final TerminalInventoryStore store;
        /** Stands in for the store inventory on the client, where the contents arrive in the snapshot instead. */
        private final IInventory detached = new InventoryBasic("Tianquan", false, TerminalContainer.INVENTORY_SIZE);
        private ItemStack stack;
        /** Store identity of the item this session was opened on; null only when there is no store to ask (client). */
        private String id;

        Portable(EntityPlayer player, ItemPortableTerminal item, ItemStack stack, int slot) {
            this.player = player;
            this.item = item;
            this.stack = stack;
            this.slot = slot;
            this.openDim = player == null || player.worldObj == null ? 0 : player.worldObj.provider.dimensionId;
            this.store = player == null ? null : TerminalInventoryStore.get(player.worldObj);
            open();
        }

        /**
         * The stack currently sitting in the host slot, or null when this very terminal is not there any more. The
         * identity is what makes this an answer instead of a guess: an item of the same type with another UUID is a
         * different terminal, and adopting it would write this session's contents over that one.
         */
        public ItemStack stack() {
            ItemStack current = player == null ? null : player.inventory.getStackInSlot(slot);
            if (current == null || current.getItem() != item) return null;
            if (id != null && !id.equals(storedId(current))) return null;
            stack = current;
            return stack;
        }

        public int slot() { return slot; }
        public ItemPortableTerminal item() { return item; }

        /** The identity of the item, or "" when it carries none yet. */
        private static String storedId(ItemStack value) {
            return value == null || !value.hasTagCompound() ? "" : value.getTagCompound().getString(ID_KEY);
        }

        /** Identifies the item for the store: reads the stored id, mints one on first use. */
        private String identity(ItemStack value) {
            String stored = storedId(value);
            if (!stored.isEmpty()) return stored;
            if (!value.hasTagCompound()) value.setTagCompound(new NBTTagCompound());
            String minted = UUID.randomUUID().toString();
            value.getTagCompound().setString(ID_KEY, minted);
            if (store != null) store.markDirty();
            if (player != null) player.inventory.markDirty();
            return minted;
        }

        /** Resolves the store record of this terminal, minting its identity on first use. */
        private void open() {
            if (stack == null) { id = null; return; }
            if (store == null) { id = storedId(stack); return; }
            id = identity(stack);
        }

        @Override public IInventory inventory() {
            IInventory shared = id == null || store == null ? null : store.inventory(id);
            return shared == null ? detached : shared;
        }

        @Override public IGridNode node() {
            ItemStack value = stack();
            return value == null ? null : item.node(value);
        }

        @Override public IActionHost actionHost() { return null; }

        /**
         * The store record is the live inventory, so nothing is serialized per action: dirtying it is the whole write
         * back. The answer reports whether the host item still owns this session, which is what the container turns
         * into a drop instead of a silent loss when it closes.
         */
        @Override public boolean markDirty() {
            if (player != null && player.worldObj.isRemote) return true;
            if (store == null) return false;
            store.markDirty();
            if (player != null) player.inventory.markDirty();
            return stack() != null;
        }

        @Override public boolean stillValid(EntityPlayer who) {
            if (who == null) return false;
            ItemStack current = who.inventory.getStackInSlot(slot);
            if (current == null || current.getItem() != item || current.stackSize != 1) return false;
            return id == null || id.equals(storedId(current));
        }

        @Override public boolean owns(ItemStack other) {
            if (other == null || other.getItem() != item) return false;
            if (other == stack) return true;
            if (id != null && id.equals(storedId(other))) return true;
            // A copy made before the store existed has the same security key but no identity yet: it is still this
            // terminal for the purpose of not putting it into its own network.
            String key = item.getEncryptionKey(other);
            return !key.isEmpty() && stack != null && key.equals(item.getEncryptionKey(stack));
        }

        @Override public int caps() { return CAP_ITEM_HOST | CAP_INTERRUPT_NOTICES; }
        @Override public int hostSlot() { return slot; }

        @Override public int setting(String key, int fallback) {
            NBTTagCompound tag = compound(SETTINGS_KEY, false);
            if (tag == null || !tag.hasKey(key, 3)) return fallback;
            return tag.getInteger(key);
        }

        /**
         * The server is the only writer: the client renders these five from the snapshot, and a client side write into
         * the item NBT would be discarded on the next server sync anyway.
         */
        @Override public void setSetting(String key, int value) {
            if (player == null || player.worldObj.isRemote) return;
            NBTTagCompound tag = compound(SETTINGS_KEY, true);
            if (tag == null) return;
            tag.setInteger(key, value);
            player.inventory.markDirty();
        }

        /**
         * The upload map of the item (A2). Same rule as the switches below it: the server writes, the client reads the
         * snapshot, and a missing key answers null instead of creating one.
         */
        @Override public NBTTagCompound uploadMap(boolean create) {
            if (player == null || player.worldObj.isRemote) return compound(UPLOAD_MAP_KEY, false);
            return compound(UPLOAD_MAP_KEY, create);
        }

        /**
         * One sub compound of the item ({@link #SETTINGS_KEY} for the five switches, {@link #UPLOAD_MAP_KEY} for the
         * upload map), created only when {@code create} asks for it: a read must not write a tag onto an item that never
         * had one. Null when the item is gone or carries no such compound yet. A key of another type is replaced rather
         * than read, because {@code getCompoundTag} throws on it (the same reason :loadViewPrefs tests the type first).
         */
        private NBTTagCompound compound(String key, boolean create) {
            ItemStack value = stack();
            if (value == null) return null;
            NBTTagCompound root = value.getTagCompound();
            if (root == null) {
                if (!create) return null;
                root = new NBTTagCompound();
                value.setTagCompound(root);
            }
            if (!root.hasKey(key, 10)) {
                if (!create) return null;
                root.setTag(key, new NBTTagCompound());
            }
            return root.getCompoundTag(key);
        }

        @Override public int failure(EntityPlayer who) {
            if (player == null || player.worldObj == null) return FAIL_NONE;
            if (player.worldObj.provider.dimensionId != openDim) return FAIL_DIMENSION;
            ItemStack value = stack();
            if (value == null) return FAIL_HOST_LOST;
            TileSecurity security = item.security(value);
            if (security != null) {
                IGridNode node = security.getActionableNode();
                return node == null || !node.isActive() ? FAIL_NETWORK_OFFLINE : FAIL_NONE;
            }
            // security() answered null: the terminal was broken, rekeyed, or its chunk is not loaded. Only the stored
            // position tells those apart, and "no world / no chunk" is exactly what an unloaded chunk looks like.
            NBTTagCompound tag = value.getTagCompound();
            if (tag == null || !tag.hasKey(SEC_DIM)) return FAIL_SECURITY_MISSING;
            World world = DimensionManager.getWorld(tag.getInteger(SEC_DIM));
            if (world == null
                    || !world.blockExists(tag.getInteger(SEC_X), tag.getInteger(SEC_Y), tag.getInteger(SEC_Z)))
                return FAIL_SECURITY_UNLOADED;
            return FAIL_SECURITY_MISSING;
        }

        /** One identity may have one open session, which is also what keeps a duplicated terminal from sharing a GUI. */
        @Override public boolean sessionFree() { return store == null || id == null || store.sessionFree(id); }

        @Override public void claimSession(TerminalContainer session) {
            if (store != null && id != null) store.claimSession(id, session);
        }

        @Override public void releaseSession(TerminalContainer session) {
            if (store != null && id != null) store.releaseSession(id, session);
        }
    }
}
