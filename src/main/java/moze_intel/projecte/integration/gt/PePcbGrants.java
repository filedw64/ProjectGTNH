package moze_intel.projecte.integration.gt;

import java.util.List;

import net.minecraft.util.StatCollector;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;

/**
 * <b>What a machine holding one of these blocks may skip.</b> The grants live on the blocks ({@link PePcbState}) and the
 * machine's own structure definition is what they apply to, so this class is the one place that answers both questions a
 * host asks: which pieces of its shape are paid for, and which structure tier those payments unlock.
 *
 * <p><b>The answer is a union over every block in the machine</b> ({@link PeBigParallel#pe$allHatches}), because the rows
 * are permanent unlocks of the player's factory rather than a property of one block: two blocks holding the same row do
 * not stack, and one block holding it is enough for the machine ({@code PePcbState} bit arithmetic). A machine with no
 * grants answers zero, and zero is what keeps this feature invisible to every factory that never bought a row - the
 * structure checks, the info line and the coolant drain all read that zero and behave exactly as GregTech wrote them.</p>
 */
public final class PePcbGrants {

    /** The shape names {@code MTEPCBFactory} registers its pieces under ({@code MTEPCBFactory.java:107-112}). */
    public static final String PIECE_TIER2 = "tier2";
    public static final String PIECE_TIER3 = "tier3";
    public static final String PIECE_BIO = "bioUpgrade";
    public static final String PIECE_COOLANT_WATER = "ocTier1Upgrade";
    public static final String PIECE_COOLANT_AIR = "ocTier2Upgrade";

    /** Language key of the one {@code getInfoData} line; the English text is the fallback of {@link #pe$text}. */
    public static final String LANG_INFO = "pe.gt.hatch.gui.pcb_info";

    private PePcbGrants() {}

    /** Every grant bit held by any block of this mod that sits in {@code machine}. */
    public static int maskFor(MTEMultiBlockBase machine) {
        if (machine == null) return 0;
        final List<MTEHatchProjectEBase> hatches = PeBigParallel.pe$allHatches(machine);
        int mask = 0;
        for (int i = 0, size = hatches.size(); i < size; i++) {
            final MTEHatchProjectEBase hatch = hatches.get(i);
            if (hatch != null) mask |= hatch.pe$pcbUpgrades();
        }
        return PePcbState.sanitize(mask);
    }

    /** The structure tier {@code machine} has paid for: 0 with no grant at all, then 1, 2 or 3. */
    public static int levelFor(MTEMultiBlockBase machine) {
        return PePcbState.level(maskFor(machine));
    }

    /**
     * Whether the piece {@code structureName} of a PCB factory's structure definition may be skipped. The name is the
     * machine's own shape id, which is why this test is one switch and not a copy of {@code checkMachine}'s branches:
     * the host still decides in which order and under which conditions it asks for a piece.
     */
    public static boolean skips(int mask, String structureName) {
        if (structureName == null) return false;
        final int sanitized = PePcbState.sanitize(mask);
        if (PIECE_TIER2.equals(structureName)) return PePcbState.has(sanitized, PePcbUpgrade.TIER2);
        if (PIECE_TIER3.equals(structureName)) return PePcbState.has(sanitized, PePcbUpgrade.TIER3);
        if (PIECE_BIO.equals(structureName)) return PePcbState.has(sanitized, PePcbUpgrade.BIO);
        if (PIECE_COOLANT_WATER.equals(structureName)) return PePcbState.has(sanitized, PePcbUpgrade.COOLANT_WATER);
        if (PIECE_COOLANT_AIR.equals(structureName)) return PePcbState.has(sanitized, PePcbUpgrade.COOLANT_AIR);
        return false;
    }

    /** The {@code getInfoData} line: the tier set in the controller GUI against the tier the grants unlock. */
    public static String infoLine(int setTier, int grantedLevel) {
        return pe$text(
            LANG_INFO,
            "PCB factory: tier set %s / structures unlocked %s",
            Integer.toString(setTier),
            grantedLevel <= 0 ? "-" : Integer.toString(grantedLevel));
    }

    /**
     * {@code key} in the player's language, or {@code fallback} - one English sentence with the same format arguments -
     * when the key is absent. GregTech's own {@code translateToLocal} hands back the key itself in that case, which is what
     * the equality test here detects; a panel line that reads {@code pe.gt.hatch.gui.pcb_info} is worse than English.
     */
    public static String pe$text(String key, String fallback, Object... args) {
        final String translated = StatCollector.translateToLocalFormatted(key, args);
        if (translated != null && !translated.isEmpty() && !key.equals(translated)) return translated;
        return String.format(fallback, args);
    }
}
