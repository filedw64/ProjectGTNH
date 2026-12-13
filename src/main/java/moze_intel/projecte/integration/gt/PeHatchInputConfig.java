package moze_intel.projecte.integration.gt;

import net.minecraft.nbt.NBTTagCompound;

/** Per-block input settings shared by the save, description packet and GT data stick. */
final class PeHatchInputConfig {
    private static final String ISOLATED = "peInputIsolated";
    private static final String ATOM = "peAtomMultiplier";
    private static final String MANUAL = "peManualCircuit";
    private static final String FLUID = "peManualFluidCircuit";
    private static final String STOCK = "peStockingCircuit";

    private final int tier;
    private int manual = -1;
    private int fluid = -1;
    private int stock = -1;
    private int multiplier = PeHatchArithmetic.ATOM_MULTIPLIER_DEFAULT;
    boolean isolated;

    PeHatchInputConfig(int tier) {
        this.tier = tier;
    }

    boolean supportsCircuit(HatchRole role) {
        if (tier == MTEHatchDarkMatterSuper.PE_TIER) {
            return role == HatchRole.MANUAL_INPUT_4X4 || role == HatchRole.MANUAL_FLUID_INPUT;
        }
        return tier == MTEHatchPanGalactic.PE_TIER && role == HatchRole.DUAL_INPUT_ME;
    }

    int circuit(HatchRole role) {
        if (!supportsCircuit(role)) return -1;
        if (role == HatchRole.MANUAL_INPUT_4X4) return manual;
        return role == HatchRole.MANUAL_FLUID_INPUT ? fluid : stock;
    }

    boolean setCircuit(HatchRole role, int value) {
        if (!supportsCircuit(role) || value < -1 || value > 24 || circuit(role) == value) return false;
        if (role == HatchRole.MANUAL_INPUT_4X4) manual = value;
        else if (role == HatchRole.MANUAL_FLUID_INPUT) fluid = value;
        else stock = value;
        return true;
    }

    /** Shift clears. A circuit held by the player selects its number without moving the stack. */
    static int nextCircuit(int current, int step, int heldCircuit) {
        if (step == 0) return -1;
        if (heldCircuit >= 0 && heldCircuit <= 24) return heldCircuit;
        return Math.floorMod(current + 1 + step, 26) - 1;
    }

    int atomMultiplier() {
        return multiplier;
    }

    boolean setAtomMultiplier(int milli) {
        final int clamped = PeHatchArithmetic.clampAtomMultiplier(milli);
        if (tier != MTEHatchRedMatterUltimate.PE_TIER || clamped == multiplier) return false;
        multiplier = clamped;
        return true;
    }

    void write(NBTTagCompound tag) {
        tag.setBoolean(ISOLATED, isolated);
        if (tier == MTEHatchDarkMatterSuper.PE_TIER) {
            tag.setInteger(MANUAL, manual);
            tag.setInteger(FLUID, fluid);
        } else if (tier == MTEHatchPanGalactic.PE_TIER) {
            tag.setInteger(STOCK, stock);
        } else if (tier == MTEHatchRedMatterUltimate.PE_TIER) {
            tag.setInteger(ATOM, multiplier);
        }
    }

    void read(NBTTagCompound tag) {
        isolated = tag.getBoolean(ISOLATED);
        if (tier == MTEHatchDarkMatterSuper.PE_TIER) {
            manual = readCircuit(tag, MANUAL);
            fluid = readCircuit(tag, FLUID);
        } else if (tier == MTEHatchPanGalactic.PE_TIER) {
            stock = readCircuit(tag, STOCK);
        } else if (tier == MTEHatchRedMatterUltimate.PE_TIER) {
            multiplier = tag.hasKey(ATOM, 3) ? PeHatchArithmetic.clampAtomMultiplier(tag.getInteger(ATOM))
                : PeHatchArithmetic.ATOM_MULTIPLIER_DEFAULT;
        }
    }

    /** Zero is a valid circuit. Missing or corrupt settings must leave the slot empty. */
    private static int readCircuit(NBTTagCompound tag, String key) {
        final int value = tag.hasKey(key, 3) ? tag.getInteger(key) : -1;
        return value >= 0 && value <= 24 ? value : -1;
    }
}
