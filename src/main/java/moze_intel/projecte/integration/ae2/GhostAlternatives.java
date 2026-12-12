package moze_intel.projecte.integration.ae2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.google.common.io.BaseEncoding;

import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IItemList;
import moze_intel.projecte.integration.gt.PeHotIngotConversion;

/**
 * P2-E: everything one encoder ghost cell needs to know about the <em>other</em> stacks it could hold.
 *
 * <p>Three duties, all of them about "one cell, several possible contents":</p>
 * <ol>
 * <li>{@link #alternatives} - the cycle list of a cell, built from what this network really holds (tier 1 only, see
 * its own note), never from a per cell allow list, because this terminal has no such list: an encoder ghost cell is a
 * single stack, and the only place a "template" exists is the encoded pattern's substitute flag, which AE2 evaluates at
 * craft time and not at edit time.</li>
 * <li>{@link #step} - the cycle arithmetic, so the wheel does not grow a second copy of it.</li>
 * <li>{@link #encode}/{@link #decode} - the wire pair for the shipped list. WCWT's defect is not repeated here: the
 * reader loops the count the writer wrote ({@code NBTTagList.tagCount()}), it does not walk a fixed {@code 0..31}.</li>
 * </ol>
 *
 * <p>The hot-ingot mapping ({@link #mapped}) is applied to the cell's own entry and to every alternative, which is the
 * "替代项一起映射" half of P2-E H3: a list where only the visible entry was cooled would put the hot ingot back on the
 * first wheel tick.</p>
 */
final class GhostAlternatives {

    private GhostAlternatives() {}

    /**
     * How many alternatives one cell may carry. This is a <em>builder</em> bound, not a transport bound: the payload is
     * counted by {@code NBTTagList.tagCount()} and has no fixed width. The number exists so that one cell whose item has
     * a thousand NBT variants cannot turn a wheel tick into a thousand decoded stacks.
     */
    static final int CANDIDATE_MAX = 64;

    /**
     * How many of them travel to the client for the hover label. The snapshot budget ({@code SNAPSHOT_BUDGET}) is shared
     * with the storage page and the plan cells, so this is a snapshot bound and again not a wire bound: the cycle itself
     * always runs over the whole {@link #CANDIDATE_MAX} list on the server.
     */
    static final int SHIP_MAX = 8;

    /** Key of the one list in the encoded compound; a list of compounds, one per entry, in cycle order. */
    private static final String LIST_KEY = "l";

    /** Probe result for {@link HotIngot}, null until the first call: GregTech is an optional dependency. */
    private static Boolean gtLoaded;

    /**
     * The cycle list of one cell: the entry the cell holds now at index 0, then every <em>distinct</em> stack of this
     * network that may stand in for it.
     *
     * <p><b>Candidate source: tier 1, "what the network really holds".</b> An entry counts only when
     * {@code getStackSize() > 0}; a craftable-but-empty entry does not, because a pattern is fed by stock and a wheel
     * that offered "the network could craft it" would produce a cell the interface can never fill. The reason tier 1 and
     * not tier 2 is in the class note: there is no per-cell template to enumerate. What "may stand in for it" is decided
     * by {@link #sameIdentity} - same item and damage for an item cell, same fluid for a fluid cell. That is exactly the
     * pair the brief names (same item, different NBT; same fluid, and in this codebase its carriers are already one
     * item - {@code FluidBridge.ghost} normalises every container to AE2FC's fluid drop before it lands in a cell,
     * FluidBridge:10-22).</p>
     *
     * <p><b>Fluid cells: the list is usually one entry long, on purpose.</b> The walk above reads the item inventory,
     * and AE2FC keeps fluids in its own fluid inventory; turning an {@code IAEFluidStack} into the drop item a cell holds
     * needs a converter this round did not add (FluidBridge has none, and it is outside this round's boundary). A cell
     * whose fluid variants only exist as fluid storage therefore has no alternatives and keeps the old wheel meaning.
     * A fluid drop that <em>is</em> in the item inventory is matched by {@link #sameIdentity} like any other item, with
     * its FluidTag as the difference - so the criterion is in place and only the source is narrow.</p>
     *
     * <p><b>An unmapped base stays at index 0.</b> The first entry is what the cell holds (after {@link #mapped}), not
     * what the network holds, so a cell the player filled by hand still cycles through the network's variants and back
     * to his own stack instead of losing it.</p>
     *
     * @param cold true while the hot-ingot switch is on: every entry, the base included, goes through {@link #mapped}.
     */
    static List<ItemStack> alternatives(ItemStack base, IItemList<IAEItemStack> network, boolean cold) {
        List<ItemStack> out = new ArrayList<>();
        if (base == null) return out;
        add(out, mapped(base, cold));
        if (network == null) return out;
        for (IAEItemStack candidate : network) {
            if (out.size() >= CANDIDATE_MAX) break;
            if (candidate == null || candidate.getStackSize() <= 0) continue;
            ItemStack stack = candidate.getItemStack();
            if (stack == null || !sameIdentity(base, stack)) continue;
            add(out, mapped(stack, cold));
        }
        return out;
    }

    /** Appends a stack when the list does not already hold that exact stack (identity and the whole tag). */
    private static void add(List<ItemStack> out, ItemStack stack) {
        if (stack == null) return;
        for (ItemStack kept : out) if (sameStack(kept, stack)) return;
        out.add(stack);
    }

    /**
     * The next entry of {@code list} in {@code direction} (+1/-1), wrapping at both ends. A current stack that is not in
     * the list answers the first entry forward and the last one backward, which is the case where the hot-ingot mapping
     * rewrote the base: the first wheel tick then lands on the mapped form instead of doing nothing.
     */
    static ItemStack step(List<ItemStack> list, ItemStack current, int direction) {
        if (list == null || list.isEmpty()) return null;
        int at = indexOf(list, current);
        if (at < 0) at = direction > 0 ? -1 : 0;
        return list.get(Math.floorMod(at + direction, list.size()));
    }

    /** Position of {@code stack} in {@code list}, or -1; the identity test is the whole tag, not just the item. */
    static int indexOf(List<ItemStack> list, ItemStack stack) {
        if (list == null) return -1;
        for (int i = 0; i < list.size(); i++) if (sameStack(list.get(i), stack)) return i;
        return -1;
    }

    /**
     * What two stacks of one cell have in common: the same item and damage, or - for the AE2FC fluid drop both sides are
     * normalised to - the same fluid. Fluid tags are deliberately <em>not</em> part of this test: two drops of the same
     * fluid with a different tag are exactly the "same fluid, different NBT" pair the brief calls a candidate, and
     * {@link #sameStack} is what keeps them from collapsing into one entry.
     */
    static boolean sameIdentity(ItemStack a, ItemStack b) {
        if (a == null || b == null) return a == b;
        net.minecraftforge.fluids.FluidStack fa = fluidOf(a), fb = fluidOf(b);
        if (fa != null || fb != null) return fa != null && fb != null && fa.getFluid() == fb.getFluid();
        return a.getItem() == b.getItem() && a.getItemDamage() == b.getItemDamage();
    }

    /** Identity plus the whole tag compound: "the same entry of the list", not merely the same kind of stack. */
    static boolean sameStack(ItemStack a, ItemStack b) {
        return sameIdentity(a, b) && ItemStack.areItemStackTagsEqual(a, b);
    }

    private static net.minecraftforge.fluids.FluidStack fluidOf(ItemStack stack) {
        return AEIntegration.fluids() && FluidBridge.isFluid(stack) ? FluidBridge.fluid(stack) : null;
    }

    /**
     * P2-E H3: the hot ingot in a stack, replaced by the cooled ingot of the same material, and everything else returned
     * unchanged.
     *
     * <p><b>The mapping table is not written here.</b> {@link PeHotIngotConversion} already answers "hot ingot to ingot"
     * for the multi-block hatches from GT's own unification table ({@code GTOreDictUnificator.getAssociation} for the
     * prefix and the material, {@code GTOreDictUnificator.get(OrePrefixes.ingot, material)} for the result, which is
     * the same pair the vacuum freezer recipe uses). A second copy of that rule in this package would be the first thing
     * to diverge from it, so this method only adapts one stack to that API and is the single place both the cell's own
     * entry and its alternatives pass through.</p>
     *
     * <p><b>Identity, never a name.</b> The judgement is the (prefix, material) pair GT's registry returns for the item
     * and damage; nothing here reads a display name, so a translated or a renamed hot ingot still maps and an item
     * merely called "hot" is untouched. {@link HotIngot} keeps the GT types out of this class and is only loaded after
     * {@link #gtPresent} proved they resolve.</p>
     */
    static ItemStack mapped(ItemStack stack, boolean cold) {
        if (!cold || stack == null || !gtPresent()) return stack;
        if (AEIntegration.fluids() && FluidBridge.isFluid(stack)) return stack;
        return HotIngot.cooled(stack);
    }

    private static boolean gtPresent() {
        if (gtLoaded == null) {
            boolean present = false;
            try {
                present = cpw.mods.fml.common.Loader.isModLoaded("gregtech");
                // Named without initialising it: GregTech's static initialisers build recipe state.
                if (present) Class.forName("gregtech.api.util.GTOreDictUnificator", false,
                        GhostAlternatives.class.getClassLoader());
            } catch (Throwable absent) {
                present = false;
            }
            gtLoaded = present;
        }
        return gtLoaded;
    }

    /**
     * The one call site that names GregTech types, in its own class on purpose: resolving a method that mentions them
     * can link them before any Java-level guard runs, while an inner class is only loaded when it is first used - the
     * same shape NeiTerminalBridge.GtCatalyst and GTNodeBridge use.
     */
    private static final class HotIngot {
        static ItemStack cooled(ItemStack stack) {
            ItemStack probe = stack.copy();
            probe.stackSize = Math.max(1, TerminalContainer.ghostCount(stack));
            // ZERO_COOLING needs the cooled ingot only (PeHotIngotConversion.canConvert:236-240); a fluid mode would
            // append molten rows, which a pattern's ghost cells have nowhere to put.
            PeHotIngotConversion.Result result = PeHotIngotConversion.convert(new ItemStack[] { probe }, null,
                    PeHotIngotConversion.Mode.ZERO_COOLING);
            if (result == null || !result.changed()) return stack;
            ItemStack[] items = result.items();
            if (items.length == 0 || items[0] == null) return stack;
            ItemStack cooled = items[0].copy();
            // The amount belongs to the cell, not to the item: the caller re-applies it with ghostStack, so the value
            // set here is only what the stack has to carry to stay a faithful copy.
            cooled.stackSize = stack.stackSize;
            return cooled;
        }
    }

    /**
     * The shipped list as one string: an NBT list with one compound per entry, gzipped and base64 encoded the same way
     * the NEI payload of this terminal already travels ({@code TerminalContainer.encodeStacks}).
     *
     * <p><b>Variable length, by the real count.</b> The writer appends exactly {@code stacks.size()} tags and the reader
     * loops {@code tagCount()}; the count is carried by the list itself. WCWT's {@code CPacketTransferRecipe} read
     * {@code index 0..31} with the key format {@code index + ":"} (research note 5.4/9.5), so a 33-cell recipe lost its
     * tail; there is no such number anywhere in this pair - the only bound is the builder's {@link #CANDIDATE_MAX}.</p>
     */
    static String encode(List<ItemStack> stacks) {
        NBTTagList list = new NBTTagList();
        if (stacks != null) for (ItemStack stack : stacks) {
            NBTTagCompound tag = new NBTTagCompound();
            if (stack != null) {
                ItemStack value = stack.copy();
                value.writeToNBT(tag);
                // "Count" is a byte in ItemStack.writeToNBT; the ghost amount rides in its own key, exact, so the
                // round trip cannot clamp a fluid amount that the cell legitimately holds.
                tag.setInteger("Count", TerminalContainer.ghostCount(stack));
            }
            list.appendTag(tag);
        }
        NBTTagCompound root = new NBTTagCompound();
        root.setTag(LIST_KEY, list);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            CompressedStreamTools.writeCompressed(root, out);
            return BaseEncoding.base64().encode(out.toByteArray());
        } catch (Exception ignored) {
            return "";
        }
    }

    /** The inverse of {@link #encode}: as many entries as the list carries, empty entries preserved as nulls. */
    static List<ItemStack> decode(String text) {
        if (text == null || text.isEmpty()) return new ArrayList<>();
        try {
            NBTTagCompound root = CompressedStreamTools.readCompressed(
                    new ByteArrayInputStream(BaseEncoding.base64().decode(text)));
            NBTTagList list = root == null ? null : root.getTagList(LIST_KEY, 10);
            if (list == null) return new ArrayList<>();
            List<ItemStack> stacks = new ArrayList<>(list.tagCount());
            for (int i = 0; i < list.tagCount(); i++) {
                NBTTagCompound tag = list.getCompoundTagAt(i);
                if (tag.hasNoTags()) { stacks.add(null); continue; }
                ItemStack stack = appeng.util.Platform.loadItemStackFromNBT(tag);
                stacks.add(stack == null ? null : TerminalContainer.ghostStack(stack, tag.getInteger("Count")));
            }
            return stacks;
        } catch (Exception ignored) {
            return new ArrayList<>();
        }
    }
}
