package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import moze_intel.projecte.integration.gt.GTHatchConfig;
import moze_intel.projecte.integration.gt.PeWideController;
import moze_intel.projecte.utils.PELogger;
import tectech.thing.metaTileEntity.multi.base.TTMultiblockBase;

/**
 * The batch summary on TecTech's own WAILA rows.
 *
 * <p><b>Why TT needs a mixin of its own.</b> {@code TTMultiblockBase} overrides {@code getInfoData} at
 * {@code TTMultiblockBase.java:367} and every Forge of the Gods module descends from it ({@code MTEBaseModule:68
 * extends TTMultiblockBase}), so the handler this mod already puts on {@code MTEMultiBlockBase.getInfoData} is not the
 * method that answers a TT machine's tooltip: the override builds its own rows ({@code GT5U.infodata.progress}, the
 * hatch line, the computed EU/t) and that array is what WAILA prints. This class is the append point on the override,
 * and the third renderer of the one line - after the panel ({@code generateCurrentRecipeInfoString}) and after GT's
 * own multiblocks.</p>
 *
 * <p><b>Why the line is read, never built.</b> {@link PeWideController#pe$lastBatchLine()} answers the string
 * {@code pe$describe} rendered once where the batch was booked - the same field the panel's handler appends. Nothing
 * here formats, so the panel and the tooltip cannot disagree, and the amount tiers, the row cap and the overflow
 * suffix all stay in {@code PeWideController.pe$preview}.</p>
 *
 * <p><b>Why a copy of the host's array.</b> The answer belongs to TecTech and may be a shared or cached instance, so
 * it is never written to and never grown in place: a {@code copyOf} of {@code length + 1} receives the line and is
 * handed back. A host that answers {@code null} answers {@code null} back, and a machine with no settled batch hands
 * its own array back untouched - {@code setReturnValue} is unreachable on both paths.</p>
 */
@Mixin(value = TTMultiblockBase.class, remap = false)
public abstract class PeTtWailaBatchMixin {

    /** At most one preview line per second: WAILA asks for these rows once per tick while a player watches. */
    @Unique private static final long PE_TT_PREVIEW_LOG_MS = 1000L;
    /**
     * This channel's own clock, deliberately not shared with the panel's or GT's tooltip's in
     * {@code PeGtWideControllerMixin}: a panel left open on one machine must not silence another machine's tooltip.
     */
    @Unique private static long pe$ttPreviewAt;

    /**
     * The batch line after TecTech's own rows, or those rows verbatim when this machine settled no batch.
     *
     * <p>The three guards are the whole contract: a {@code null} array is answered {@code null} (nothing to append
     * to), an empty line returns before {@code copyOf} (so a machine without a batch is untouched character for
     * character), and the host's array is only ever read - the line is written into the copy handed back.</p>
     */
    @Inject(method = "getInfoData", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$appendBatch(CallbackInfoReturnable<String[]> callback) {
        final String[] original = callback.getReturnValue();
        // Nothing to append to: null in, null out.
        if (original == null) return;
        final String line = ((PeWideController) (Object) this).pe$lastBatchLine();
        // Printed before the emptiness test, so 'rows=0' says the renderer was reached and had nothing to show.
        pe$logPreview(line);
        // No settled batch: the host's own rows go back untouched.
        if (line == null || line.isEmpty()) return;
        final String[] lines = java.util.Arrays.copyOf(original, original.length + 1);
        lines[original.length] = line;
        callback.setReturnValue(lines);
    }

    /**
     * The diagnostic of this channel, in the wording the panel's and GT's handlers already print.
     *
     * <p><b>Why {@code rows} counts the line and not the ledger.</b> This side holds no ledger - it holds the string
     * the booking point rendered - so {@code rows=1} is "one appended line" and {@code rows=0 chars=0} is the record
     * of a renderer that ran and found nothing to append. That is the fact to separate: a batch that was booked but
     * never rendered is a display problem, and this line is what proves which renderer was reached.</p>
     *
     * <p><b>Why it cannot flood.</b> WAILA queries once per tick, so this prints at most once a
     * {@link #PE_TT_PREVIEW_LOG_MS}, and the whole method sits behind {@code gt_hatch.cfg: debug}: a server that did not
     * ask for it pays one boolean read.</p>
     */
    @Unique private void pe$logPreview(String line) {
        if (!GTHatchConfig.debug()) return;
        final long now = System.currentTimeMillis();
        if (now - pe$ttPreviewAt < PE_TT_PREVIEW_LOG_MS) return;
        pe$ttPreviewAt = now;
        final int chars = line == null ? 0 : line.length();
        PELogger.logInfo("[PEOut] batch preview: rows=" + (chars == 0 ? 0 : 1) + " chars=" + chars
            + " source=ttwaila");
    }
}
