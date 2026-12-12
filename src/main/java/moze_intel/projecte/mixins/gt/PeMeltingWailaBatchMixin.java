package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import moze_intel.projecte.integration.gt.GTHatchConfig;
import moze_intel.projecte.integration.gt.PeWideController;
import moze_intel.projecte.utils.PELogger;
import tectech.thing.metaTileEntity.multi.godforge.MTESmeltingModule;

/**
 * The batch summary on the one Forge of the Gods module that builds its tooltip rows itself.
 *
 * <p><b>Why this class exists beside {@code PeTtWailaBatchMixin}.</b> That one appends to TecTech's override
 * ({@code TTMultiblockBase.getInfoData}, {@code TTMultiblockBase.java:367}), which is the method a godforge module
 * inherits. {@code MTESmeltingModule} is the exception: it overrides the method itself
 * ({@code MTESmeltingModule.java:207-246}), fills a plain {@code ArrayList} and returns {@code str.toArray(new
 * String[0])}, so the inherited body - and with it TT's append point - is never executed for this machine. This class
 * is that machine's own append point, and the fourth renderer of the one line.</p>
 *
 * <p><b>Why a class of its own, not a second target on the TT mixin.</b> {@code MTESmeltingModule} is a descendant of
 * {@code TTMultiblockBase} ({@code MTESmeltingModule:48} -> {@code MTEBaseModule:68} -> {@code TTMultiblockBase}), so
 * {@code @Mixin(value = {TTMultiblockBase.class, MTESmeltingModule.class})} would merge one mixin into an ancestor and
 * into its descendant, and this class would be a private handler whose signature the already-merged parent then
 * carries. No class under {@code mixins/} does that today: every multi-target class here names siblings
 * ({@code ItemList}/{@code HashBasedItemList}, {@code MTEBaseModule}/{@code TileEntityModuleBase}). What the second
 * merge makes of that signature is a property of the Mixin implementation the pack ships, not of this mod, and getting
 * it wrong fails at class load - at launch, where no test in this project would see it. One target per class is the
 * shape every other TT mixin already uses, so this one is the safe side of that unknown.</p>
 *
 * <p><b>Why the line cannot be appended twice.</b> This handler exists in exactly one method body, the {@code RETURN}
 * of {@code MTESmeltingModule.getInfoData}; TT's handler exists in exactly one other, the {@code RETURN} of
 * {@code TTMultiblockBase.getInfoData}. A melting tooltip runs the first and only the first: the melting body contains
 * no call to {@code getInfoData} at all - no {@code super} call, no re-entry - in the source ({@code :207-246}) or in
 * the compiled method ({@code PeTtWailaBatchTest} pins both, the second one by reading the host's own class file). One
 * invocation, one append. This class also never names {@code TTMultiblockBase}, so no second append point is merged
 * into the method it patches.</p>
 *
 * <p><b>Why the helper names differ from the TT mixin's.</b> {@code MTESmeltingModule} inherits whatever the TT mixin
 * merged into its parent ({@code pe$appendBatch}, {@code pe$logPreview}, {@code pe$ttPreviewAt}). Reusing those names
 * would put two same-signature private members into one hierarchy for no reason; distinct names leave the two channels
 * independent by construction, and {@code source=melting} keeps them apart in a log even when both machines are
 * watched at once.</p>
 *
 * <p><b>Why the line is read, never built.</b> As in the TT class: {@link PeWideController#pe$lastBatchLine()} answers
 * the string {@code pe$describe} rendered once where the batch was booked, so the amount tiers, the row cap and the
 * overflow suffix stay in {@code PeWideController.pe$preview} and no renderer can print a different number. A copy of
 * the host's array receives the line; a host that answers {@code null} answers {@code null} back, and a machine with no
 * settled batch hands its own array back untouched.</p>
 */
@Mixin(value = MTESmeltingModule.class, remap = false)
public abstract class PeMeltingWailaBatchMixin {

    /** At most one preview line per second: WAILA asks for these rows once per tick while a player watches. */
    @Unique private static final long PE_MELTING_PREVIEW_LOG_MS = 1000L;
    /**
     * This channel's own clock. A melting module no longer shares TT's, which lives in {@code PeTtWailaBatchMixin} and
     * is merged into {@code TTMultiblockBase}: one machine's tooltip must not silence another's.
     */
    @Unique private static long pe$meltingPreviewAt;

    /**
     * The batch line after the module's own rows, or those rows verbatim when this machine settled no batch.
     *
     * <p>The same three guards the TT channel keeps: a {@code null} array is answered {@code null} (nothing to append
     * to), an empty line returns before {@code copyOf} (so a machine without a batch is untouched character for
     * character), and the host's array is only ever read - the line is written into the copy handed back.</p>
     */
    @Inject(method = "getInfoData", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$appendBatchMelting(CallbackInfoReturnable<String[]> callback) {
        final String[] original = callback.getReturnValue();
        // Nothing to append to: null in, null out.
        if (original == null) return;
        final String line = ((PeWideController) (Object) this).pe$lastBatchLine();
        // Printed before the emptiness test, so 'rows=0' says the renderer was reached and had nothing to show.
        pe$logPreviewMelting(line);
        // No settled batch: the module's own rows go back untouched.
        if (line == null || line.isEmpty()) return;
        final String[] lines = java.util.Arrays.copyOf(original, original.length + 1);
        lines[original.length] = line;
        callback.setReturnValue(lines);
    }

    /**
     * The diagnostic of this channel, in the wording the panel's, GT's and TT's handlers already print, with a source
     * of its own so a log can tell the two TT render points apart.
     *
     * <p>{@code rows} counts the line and not the ledger - this side holds the string the booking point rendered - so
     * {@code rows=1} is "one appended line" and {@code rows=0 chars=0} is the record of a renderer that ran and found
     * nothing. The method sits behind {@code gt_hatch.cfg: debug}, so a server that did not ask for it pays one boolean
     * read, and behind a one-second throttle, so a watched machine cannot flood the log.</p>
     */
    @Unique private void pe$logPreviewMelting(String line) {
        if (!GTHatchConfig.debug()) return;
        final long now = System.currentTimeMillis();
        if (now - pe$meltingPreviewAt < PE_MELTING_PREVIEW_LOG_MS) return;
        pe$meltingPreviewAt = now;
        final int chars = line == null ? 0 : line.length();
        PELogger.logInfo("[PEOut] batch preview: rows=" + (chars == 0 ? 0 : 1) + " chars=" + chars
            + " source=melting");
    }
}
