package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.Comparator;
import appeng.api.config.SortDir;
import appeng.api.storage.data.IAEItemStack;
import appeng.client.gui.widgets.ISortSource;
import appeng.client.me.ItemRepo;
import appeng.util.ItemSorters;
import moze_intel.projecte.integration.ae2.ExactAmounts;
import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * AE2's own terminal sorts {@code SortOrder.AMOUNT} with {@link ItemSorters#CONFIG_BASED_SORT_BY_SIZE}, whose key
 * extractor is {@code IAEStack.getStackSize()} - a long - so every count above {@code Long.MAX_VALUE} is the same key and
 * that whole group stays in list order. Compare the exact count instead: inside the long range the sign is the vanilla
 * one, so only ties above {@code Long.MAX_VALUE} can move, and a list holding no such count keeps AE2's comparator.
 */
@Mixin(value = ItemRepo.class, remap = false)
public abstract class ExactItemRepoSortMixin {
    @Shadow @Final private ISortSource sortSrc;
    @Shadow private ArrayList<IAEItemStack> view;

    // updateView reads this field exactly once, in the SortOrder.AMOUNT branch; two instructions earlier it handed the
    // same source's direction to ItemSorters.setDirection, so reading it again here cannot disagree with that call.
    @Redirect(method = "updateView", at = @At(value = "FIELD", opcode = Opcodes.GETSTATIC,
            target = "Lappeng/util/ItemSorters;CONFIG_BASED_SORT_BY_SIZE:Ljava/util/Comparator;"), require = 1)
    private Comparator<IAEItemStack> pe$exactAmounts() {
        if (!pe$exceedsLong()) return ItemSorters.CONFIG_BASED_SORT_BY_SIZE;
        final int hint = ((SortDir) sortSrc.getSortDir()).sortHint;
        return (left, right) -> ExactAmounts.compareCount(left, right, hint);
    }

    /** Only a count outside the long range ties under {@code Long.compare}, so nothing else is worth another comparator. */
    @Unique private boolean pe$exceedsLong() {
        for (IAEItemStack stack : view) if (stack != null && !ExactAmounts.fits(ExactAmounts.get(stack))) return true;
        return false;
    }
}
