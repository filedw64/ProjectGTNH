package moze_intel.projecte.integration.ae2;

import appeng.api.util.IInterfaceViewable;
import net.minecraft.item.ItemStack;

/** Revision checked bridge for the two GT machines authorized for the terminal's dynamic pattern view. */
public interface ChamberPatternHost extends IInterfaceViewable {
    long pe$terminalPatternRevision();

    boolean pe$replaceTerminalPattern(long revision, int slot, ItemStack expected, ItemStack replacement);
}
