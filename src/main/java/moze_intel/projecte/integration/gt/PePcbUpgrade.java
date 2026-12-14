package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;

import org.apache.commons.lang3.tuple.Pair;

import cpw.mods.fml.common.registry.GameRegistry;
import gregtech.api.GregTechAPI;
import gregtech.api.enums.Materials;
import gregtech.api.enums.Mods;
import gregtech.api.util.GlassTier;

/**
 * <b>The five PCB factory structures this mod can pay for in materials instead of raising the structure itself.</b> A row
 * is one piece of {@code MTEPCBFactory}'s structure definition: the ids are the names that machine registers its shapes
 * under ({@code MTEPCBFactory.java:107-112}), and a grant means exactly "this piece may be skipped on every structure
 * check from now on" - the effects of the upgrade are the machine's own and none of them is reimplemented here.
 *
 * <p><b>The prices are the structure's own materials</b>, one entry per block, in the order the structure asks for them.
 * Two of the ids are frames ({@code GregTechAPI.sBlockFrames} plus a {@code Materials} sub id) and the rest are casings
 * ({@code sBlockCasingsN} plus a meta), because that is how the shapes spell them; {@link #explosionProofGlass()} resolves
 * the bio structure's glass through GregTech's own tiered glass registry instead of naming a block here.</p>
 *
 * <p><b>Ordinals are the wire format</b> of {@code MTEHatchProjectEBase.PE_OP_PCB_INSTALL}: the click sends
 * {@link #index()} and the block answers through {@link #byIndex(int)}, so a row may only ever be appended.</p>
 *
 * <p><b>The two dependencies are a switch and not a constructor argument.</b> An enum constant's arguments may not name
 * another constant of the same enum (JLS 8.9.2, the note {@code HatchRole} carries for its own placeholder rows), so
 * {@code TIER3} after {@code TIER2} and {@code COOLANT_AIR} after {@code COOLANT_WATER} live in
 * {@link #prerequisite()}.</p>
 */
public enum PePcbUpgrade {

    /** Tier two's shell: duranium frames and reinforced photo-lithographic frames. */
    TIER2,
    /** Tier three's shell: radiation-proof photo-lithographic frames and放射硅岩合金 machine casings. */
    TIER3,
    /** The bio processing upgrade: clean stainless casings, damascus steel frames and explosion-proof glass. */
    BIO,
    /** The water-cooled overclock upgrade: its structure needs a coolant input hatch in the machine as well. */
    COOLANT_WATER,
    /** The air-cooled overclock upgrade, the wider of the two: it overrides {@link #COOLANT_WATER} inside the machine. */
    COOLANT_AIR;

    /** Ordinal, i.e. the number {@code PE_OP_PCB_INSTALL} carries. */
    public int index() {
        return ordinal();
    }

    /** Null for an index this build does not know (a client of another version sent the click). */
    public static PePcbUpgrade byIndex(int index) {
        final PePcbUpgrade[] all = values();
        return index < 0 || index >= all.length ? null : all[index];
    }

    /**
     * The row this one cannot be granted without, or {@code null} when it stands alone: tier three needs tier two's
     * structure bought first, and the air cooler is the water cooler's successor rather than an alternative to it.
     */
    public PePcbUpgrade prerequisite() {
        switch (this) {
            case TIER3:
                return TIER2;
            case COOLANT_AIR:
                return COOLANT_WATER;
            default:
                return null;
        }
    }

    /** The name of this row, as a language key; {@code pe.gt.hatch.pcb.tier2} and its four siblings. */
    public String langKey() {
        return "pe.gt.hatch.pcb." + name().toLowerCase(Locale.ROOT);
    }

    /**
     * What this row costs, one {@link Cost} per material. Built per call rather than cached in a static field: the blocks
     * of {@link GregTechAPI} are filled during pre-init, and a table captured before that would hold {@code null} forever.
     */
    public List<Cost> costs() {
        final List<Cost> list = new ArrayList<>();
        switch (this) {
            case TIER2:
                add(list, frame(Materials.Duranium), 51);
                add(list, casing(GregTechAPI.sBlockCasings8, 12), 237);
                break;
            case TIER3:
                add(list, casing(GregTechAPI.sBlockCasings8, 13), 438);
                add(list, casing(GregTechAPI.sBlockCasings8, 10), 114);
                break;
            case BIO:
                add(list, casing(GregTechAPI.sBlockCasings4, 1), 102);
                add(list, frame(Materials.DamascusSteel), 60);
                add(list, explosionProofGlass(), 108);
                break;
            case COOLANT_WATER:
                add(list, frame(Materials.DamascusSteel), 60);
                add(list, casing(GregTechAPI.sBlockCasings8, 10), 102);
                add(list, casing(GregTechAPI.sBlockCasings8, 4), 18);
                add(list, casing(GregTechAPI.sBlockCasings2, 15), 30);
                add(list, casing(GregTechAPI.sBlockCasings8, 12), 31);
                break;
            case COOLANT_AIR:
                add(list, frame(Materials.Americium), 60);
                add(list, casing(GregTechAPI.sBlockCasings8, 12), 61);
                add(list, casing(GregTechAPI.sBlockCasings1, 15), 12);
                add(list, casing(GregTechAPI.sBlockCasings2, 15), 30);
                add(list, casing(GregTechAPI.sBlockCasings8, 14), 72);
                break;
            default:
                break;
        }
        return list;
    }

    /**
     * <b>The explosion-proof glass the bio structure asks for, resolved through GregTech's own glass registry.</b> The
     * structure collects that slot with {@code GTStructureUtility.chainAllGlasses()} ({@code GTStructureUtility.java:764-766}),
     * which offers every block {@code GlassTier} knows; IC2's {@code blockAlloyGlass} is one of them, registered at
     * {@code GlassTier.java:167} as {@code addCustomGlass(IndustrialCraft2.ID, "blockAlloyGlass", 0, 4, 6)}. The stack is
     * resolved from the very same pair - mod id and unlocalised name, meta 0 - so this mod cannot disagree with the
     * structure about which block the count buys. An IC2 that is absent (or a registry entry this build cannot see) falls
     * back to the first tiered glass GregTech lists, which is a legal glass for the same slot by construction.
     */
    public static ItemStack explosionProofGlass() {
        final Block alloy = GameRegistry.findBlock(Mods.IndustrialCraft2.ID, "blockAlloyGlass");
        if (alloy != null) return new ItemStack(alloy, 1, 0);
        final List<Pair<Block, Integer>> glasses = GlassTier.getGlassList();
        if (glasses == null || glasses.isEmpty()) return null;
        final Pair<Block, Integer> first = glasses.get(0);
        return new ItemStack(first.getLeft(), 1, first.getRight());
    }

    private static void add(List<Cost> list, ItemStack stack, int amount) {
        if (stack != null && amount > 0) list.add(new Cost(stack, amount));
    }

    private static ItemStack frame(Materials material) {
        if (material == null || GregTechAPI.sBlockFrames == null) return null;
        return new ItemStack(GregTechAPI.sBlockFrames, 1, material.mMetaItemSubID);
    }

    private static ItemStack casing(Block block, int meta) {
        return block == null ? null : new ItemStack(block, 1, meta);
    }

    /** One line of a row's price: the stack whose item and damage are matched, and how many of it. */
    public static final class Cost {

        public final ItemStack stack;
        public final int amount;

        Cost(ItemStack stack, int amount) {
            this.stack = stack;
            this.amount = amount;
        }
    }
}
