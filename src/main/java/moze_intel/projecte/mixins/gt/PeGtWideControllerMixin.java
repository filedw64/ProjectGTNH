package moze_intel.projecte.mixins.ae2;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.StatCollector;
import net.minecraftforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import moze_intel.projecte.integration.gt.GTHatchConfig;
import moze_intel.projecte.integration.gt.MTEHatchPanGalactic;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PeBatchLineMessage;
import moze_intel.projecte.integration.gt.PeBatchOutputs;
import moze_intel.projecte.integration.gt.PeBigSchedule;
import moze_intel.projecte.integration.gt.PeCelestialModules;
import moze_intel.projecte.integration.gt.PeHotIngotConversion;
import moze_intel.projecte.integration.gt.PeWideController;
import moze_intel.projecte.utils.PELogger;

/** The controller owns unfinished goods, including after a save or a disabled destination. */
@Mixin(value = MTEMultiBlockBase.class, remap = false)
public abstract class PeGtWideControllerMixin implements PeWideController, PeBigSchedule {
    @Shadow public int mMaxProgresstime;
    @Inject(method = "checkRecipe()Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$blockPending(CallbackInfoReturnable<Boolean> callback) {
        if (!pe$goods.isEmpty()) callback.setReturnValue(false);
    }
    @Unique private PeBatchOutputs pe$goods = new PeBatchOutputs();
    /** The last settled batch, kept apart from {@code pe$goods} because delivery drains that one. */
    @Unique private PeBatchOutputs pe$lastBatch = new PeBatchOutputs();
    /**
     * {@link #pe$describe} of {@code pe$lastBatch}: empty means "nothing to show", the panel's own test.
     *
     * <p>Volatile because the two writes come from different threads: the server books the batch and this class's own
     * tick thread reads it, and on a client the value arrives on the netty thread
     * ({@code PeBatchLineMessage.Handler}) while the panel reads it once per tick from the render thread.</p>
     */
    @Unique private volatile String pe$lastBatchInfo = "";
    /** The description-packet key of {@link #pe$lastBatchInfo}; one name for the writer and the reader. */
    @Unique private static final String PE_LAST_BATCH_LINE = "peWideLastBatchLine";
    /** At most one preview line per channel per second; both render hooks are asked once per tick by design. */
    @Unique private static final long PE_PREVIEW_LOG_MS = 1000L;
    /** The panel's last print and the tooltip's own, kept apart so a GUI sync cannot silence the tooltip. */
    @Unique private static long pe$guiPreviewAt;
    @Unique private static long pe$wailaPreviewAt;
    @Unique private int pe$dimension;
    @Unique private int pe$x, pe$y, pe$z;
    @Unique private boolean pe$ready;
    @Unique private java.math.BigInteger pe$parallelCount = java.math.BigInteger.ZERO;
    @Unique private boolean pe$selecting;
    @Override public boolean pe$selectingBigRecipe() { return pe$selecting; }
    @Override public void pe$selectingBigRecipe(boolean selecting) { pe$selecting = selecting; }
    @Override public java.math.BigInteger pe$plannedParallels() { return pe$parallelCount; }

    @Override public PeBatchOutputs pe$lastBatchOutputs() { return pe$lastBatch; }
    /**
     * The rendered line and nothing else: {@link PeWideController#pe$lastBatchLine()} answered from the field
     * {@link #pe$describe} fills where the batch is booked. A caller that asked for a line of its own would be the
     * second formatter this accessor exists to rule out, which is why it hands back the field verbatim.
     */
    @Override public String pe$lastBatchLine() { return pe$lastBatchInfo; }
    /**
     * The client's copy of that field: {@code PeBatchLineMessage.Handler} resolves the tile entity from the packet's
     * coordinates and writes here, so the renderer keeps reading one field on both sides. {@code null} is stored as the
     * empty string, which is the same "nothing to show" the booking side leaves behind.
     */
    @Override public void pe$setLastBatchLine(String line) { pe$lastBatchInfo = line == null ? "" : line; }
    @Override public void pe$recordSettledOutputs(PeBatchOutputs settled) {
        pe$rememberBatch(settled);
        pe$logBatch(settled, "spectral");
    }
    @Override public boolean pe$completedOutputs() { return pe$ready && !pe$goods.isEmpty(); }
    @Override public boolean pe$hasPendingOutputs() { return !pe$goods.isEmpty(); }
    /**
     * Books one settlement into {@code pe$goods}, with its hot ingots already in the form this machine's hatch asks for.
     *
     * <p><b>Why the rewrite stands here.</b> This method has two callers - the wide lane
     * ({@code PeBigRecipeHelper:181}) and the celestial divergence engine ({@code PeGtDivergenceMixin:412}) - and neither
     * passes through {@code PeGtSpectralBatchMixin.pe$deliverQueued}, the one place a queued ledger is converted. Their
     * destination is this object, delivered straight into the pan-galactic hatch by {@link #pe$deliverOutputs()}, so a
     * batch that skipped the rewrite left part of itself as molten metal and the rest as hot ingots - and the ME output
     * bus cannot be counted on to refuse, its room being unreadable ({@code PeSpectralSpaceGate} passes such a machine
     * through untouched), so that remainder would really be delivered. One call covers both callers, and it stands
     * before {@link PeBatchOutputs#merge} so the ledger never holds one settlement in two forms at once.</p>
     *
     * <p><b>Why the mode is asked of this block and not of {@code hatch}.</b> {@code hotIngotMode} is the machine-level
     * arbitration every other settlement point reads ({@code PeGtSpectralBatchMixin:119}, {@code :273}), and which block
     * of the machine receives the rows must not change the answer. That arbitration also reaches this hatch: the wide
     * lane's destination is the block owning the parallel ceiling ({@code PeBigParallel.hostFor},
     * {@code PeGtBigParallelMixin:126}), its role is an output-bus row ({@code HatchRole:309}), and
     * {@code HatchRoles.pe$attachUnchecked} puts such a block into the machine's own {@code mOutputBusses}
     * ({@code :219-226}) - the list {@code hotIngotMode} scans. The two controllers that branch at {@code HatchRoles:220}
     * hold only the block's celestial output port there, which the scan cannot see because the port is an
     * {@code MTEHatchOutputBusME} and not an {@code MTEHatchProjectEBase} ({@code MTEHatchCelestialOutputPort:12}); of
     * those two, {@code MTEForgeOfGods} answers a recipe map that is not a blast furnace's
     * ({@code :3277-3278} returns {@code TecTechRecipeMaps.godforgeFakeUpgradeCostRecipes}), so its recipe-map test has
     * already answered "no mode" before any bus is scanned, while the godforge family that does run blast furnace
     * recipes is a module ({@code MTESmeltingModule:68-69}, {@code MTEBaseModule:118-119}) - an ordinary multiblock on
     * neither exclusion, whose hatch is therefore in its own {@code mOutputBusses}.</p>
     *
     * <p><b>What the two calls below it then show.</b> {@link #pe$rememberBatch} shows the settled form and
     * {@link #pe$logBatch} counts its rows; both read the rewritten ledger, which is wanted here. The panel exists to say
     * what the hatch will be offered, and in heat-transfer mode a row really does move from the item list to the fluid
     * one - the shift that line is read for. Booking the hot form and delivering the other would make the panel disagree
     * with the delivery it describes.</p>
     *
     * <p><b>Conservation, idempotence, and a mode of {@code null}.</b> Which row is a hot ingot, whether its material has
     * the target form and how much metal an amount of it becomes stay in
     * {@link PeHotIngotConversion}/{@link PeBatchOutputs#convertHotIngots}: a row whose material has no target form is
     * left exactly as it was, {@code k} hot ingots become {@code k} cooled ingots or the same {@code k} ingots' worth of
     * molten metal (one volume per unit, from the form mapping in {@link PeHotIngotConversion} - this class owns no second
     * copy, and an ingot and a nugget do not share one),
     * and a rewritten row is no longer a hot ingot, so a settlement that asks again finds nothing to do. A {@code null}
     * mode allocates nothing, reads no ledger row and takes no branch, so {@code pe$goods} receives exactly what it
     * received before this method changed.</p>
     */
    @Override public void pe$acceptOutputs(PeBatchOutputs outputs, MTEHatchProjectEBase hatch,
        java.math.BigInteger parallels) {
        pe$parallelCount = pe$goods.isEmpty() ? parallels : pe$parallelCount.add(parallels);
        // Before the merge, so the rows this settlement just made enter the ledger in their delivered form and the panel
        // below never books a hot ingot this hatch asked to convert. A row the mode does not own is untouched, so a
        // machine with no hot-ingot role hands the merge the very object it always did.
        final PeHotIngotConversion.Mode mode =
            PeCelestialModules.hotIngotMode((MTEMultiBlockBase) (Object) this);
        if (mode != null) {
            final java.math.BigInteger hotIngots = outputs.convertHotIngots(mode);
            if (hotIngots != null) pe$reportConversion(mode, hotIngots, outputs.convertedMelt());
        }
        pe$goods.merge(outputs);
        // Show the entire batch accumulated so far, including every divergence lane.
        // pe$rememberBatch takes a detached snapshot before delivery can drain the goods.
        pe$rememberBatch(pe$goods);
        pe$logBatch(outputs, "big");
        IGregTechTileEntity tile = hatch.getBaseMetaTileEntity();
        pe$dimension = tile.getWorld().provider.dimensionId;
        pe$x = tile.getXCoord(); pe$y = tile.getYCoord(); pe$z = tile.getZCoord();
        pe$ready = false;
        ((MTEMultiBlockBase) (Object) this).markDirty();
    }
    @Override public void pe$deliverOutputs() {
        pe$ready = true;
        MTEMultiBlockBase controller = (MTEMultiBlockBase) (Object) this;
        IGregTechTileEntity base = controller.getBaseMetaTileEntity();
        if (base == null || base.getWorld().provider.dimensionId != pe$dimension || pe$goods.isEmpty()) return;
        if (!base.getWorld().blockExists(pe$x, pe$y, pe$z)) return;
        net.minecraft.tileentity.TileEntity tile = base.getWorld().getTileEntity(pe$x, pe$y, pe$z);
        if (!(tile instanceof IGregTechTileEntity)) return;
        Object mte = ((IGregTechTileEntity) tile).getMetaTileEntity();
        if (!(mte instanceof MTEHatchPanGalactic)) return;
        pe$goods.deliver((MTEHatchProjectEBase) mte);
        controller.markDirty();
    }
    /**
     * One line per accepted settlement that really rewrote rows: which form, and how much hot ingot became it.
     *
     * <p><b>Where the molten total comes from.</b> Not from the consumed count: {@link PeBatchOutputs#convertedMelt()} is
     * the sum of the very rows {@link PeBatchOutputs#convertHotIngots} wrote, sized by
     * {@link PeHotIngotConversion#convertEntry} with the form mapping as it wrote each one - 144 mB for an ingot row, 16
     * for a nugget row, and both at once in a mixed batch, which no single factor over the count can express. The cooled
     * form still reports the count it consumed, one ingot per hot ingot, and both sibling rewrites print their volume the
     * same way ({@code PeGtSpectralBatchMixin:348-355}, {@code :247-263}).</p>
     *
     * <p><b>Why it cannot flood.</b> It is reached only from a settlement that really rewrote rows, and the rewrite
     * leaves no hot ingot row behind, so one batch reports once. The line carries the {@code [PE} prefix, so
     * {@code gt_hatch.cfg: diagnostics=false} turns it off with every other diagnostic.</p>
     */
    @Unique private void pe$reportConversion(PeHotIngotConversion.Mode mode, java.math.BigInteger hotIngots,
        java.math.BigInteger melt) {
        final boolean molten = mode == PeHotIngotConversion.Mode.HEAT_TRANSFER;
        final IGregTechTileEntity tile = ((MTEMultiBlockBase) (Object) this).getBaseMetaTileEntity();
        PELogger.logInfo("[PEHot] " + (tile == null ? "unplaced"
            : tile.getXCoord() + "/" + tile.getYCoord() + "/" + tile.getZCoord()) + " " + mode + " big "
            + (molten ? "mB=" + melt : "ingots=" + hotIngots));
    }
    @Inject(method = "outputAfterRecipe", at = @At("HEAD"), require = 1)
    private void pe$complete(CallbackInfo callback) { pe$deliverOutputs(); }
    @Inject(method = "onPostTick", at = @At("RETURN"), require = 1)
    private void pe$retry(IGregTechTileEntity tile, long tick, CallbackInfo callback) {
        if (tile.isServerSide() && tick % 20 == 0 && pe$ready) pe$deliverOutputs();
    }
    @Inject(method = "getInfoData", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$info(CallbackInfoReturnable<String[]> callback) {
        if (pe$parallelCount.signum() <= 0) return;
        final String[] original = callback.getReturnValue();
        final String[] lines = java.util.Arrays.copyOf(original, original.length + 1);
        lines[original.length] = net.minecraft.util.StatCollector.translateToLocalFormatted(
            "pe.gt.hatch.wide_parallel", pe$parallelCount.toString());
        callback.setReturnValue(lines);
    }

    /**
     * Snapshot of one settlement, taken where the batch is booked and nowhere else.
     *
     * <p>The ledger is copied through its own {@code save()}/{@code load(NBTTagCompound)} pair rather than kept by
     * reference: {@code PeBatchOutputs.merge} shares rows, so a reference would follow every later drain of
     * {@code pe$goods} and the panel would answer "nothing produced" for the batch that just succeeded.</p>
     */
    @Unique private void pe$rememberBatch(PeBatchOutputs settled) {
        // Nothing settled: keep whatever the panel already shows instead of blanking it. A wide batch always has rows,
        // so this is what stops an ordinary settle of an empty array from erasing the batch just booked.
        if (settled == null || settled.isEmpty()) return;
        pe$lastBatch = PeBatchOutputs.load(settled.save());
        pe$lastBatchInfo = pe$describe(pe$lastBatch);
        pe$pushBatch();
        pe$issueTileUpdate();
    }

    /**
     * Pushes the line just booked to the players near this block - the only place the line leaves the server.
     *
     * <p><b>Why here and not in {@code pe$load}.</b> Both callers of {@link #pe$rememberBatch} are settlements, so this
     * is once per batch; {@code loadNBTData} restores the field from the tag it always did and deliberately sends
     * nothing, because the client's copy is a session's own and a re-entered world gets a line again at the next
     * booking.</p>
     *
     * <p><b>Why the coordinates are the controller's own.</b> {@code pe$x}/{@code pe$y}/{@code pe$z} name the hatch the
     * batch is delivered into, which is a different block; the client resolves the packet's coordinates to a tile
     * entity, so it has to be the controller the panel belongs to - {@code getBaseMetaTileEntity} is that block, the
     * same one {@link #pe$at()} prints.</p>
     */
    @Unique private void pe$pushBatch() {
        final IGregTechTileEntity tile = ((MTEMultiBlockBase) (Object) this).getBaseMetaTileEntity();
        if (tile == null || !tile.isServerSide()) return;
        new PeBatchLineMessage(tile.getXCoord(), tile.getYCoord(), tile.getZCoord(), pe$lastBatchInfo)
            .pe$sendNearby(tile.getWorld());
    }

    /**
     * <b>Makes the line part of this block's tile state, so it reaches whoever can see the block and not only the
     * players standing there when the batch settled.</b> {@code issueTileUpdate} sets the flag the server drains next
     * tick into {@code markBlockForUpdate} ({@code BaseMetaTileEntity:367-370}), which sends this block's S35 built by
     * {@link #getDescriptionData()}. Vanilla sends that same packet with the chunk, so a player who walks over an hour
     * later - or re-enters the world - still finds the line, which the near-range push cannot do.
     */
    @Unique private void pe$issueTileUpdate() {
        final IGregTechTileEntity tile = ((MTEMultiBlockBase) (Object) this).getBaseMetaTileEntity();
        if (tile != null && tile.isServerSide()) tile.issueTileUpdate();
    }

    /**
     * The controller's half of that packet. Not an {@code @Override}: {@code MTEMultiBlockBase} overrides nothing here,
     * so {@code IMetaTileEntity.getDescriptionData()}'s null default is the whole of what this replaces, and returning
     * null while the field is empty is what keeps a controller with no settled batch off the wire
     * ({@code CommonBaseMetaTileEntity:262-266} drops a null payload).
     */
    public NBTTagCompound getDescriptionData() {
        if (pe$lastBatchInfo == null || pe$lastBatchInfo.isEmpty()) return null;
        final NBTTagCompound tag = new NBTTagCompound();
        tag.setString(PE_LAST_BATCH_LINE, pe$lastBatchInfo);
        return tag;
    }

    /**
     * Client half: the same field the booking side writes, so the renderer keeps reading one field on both sides.
     * Arrives on the netty thread - hence the volatile field - and is a no-op when the key is absent, which is how a
     * controller that only carries GT's own data stays untouched.
     */
    public void onDescriptionPacket(NBTTagCompound data) {
        if (data != null && data.hasKey(PE_LAST_BATCH_LINE)) {
            pe$lastBatchInfo = data.getString(PE_LAST_BATCH_LINE);
        }
    }
    /** The appended line, or the empty string when this machine has no settled batch to show. */
    @Unique private static String pe$describe(PeBatchOutputs ledger) {
        return PeWideController.pe$preview(StatCollector.translateToLocal("pe.big.output"), pe$rows(ledger));
    }
    /** Items first, then fluids - the same order every other settlement in this mod reads a ledger in. */
    @Unique private static java.util.List<String> pe$rows(PeBatchOutputs ledger) {
        final java.util.List<String> rows = new java.util.ArrayList<>();
        if (ledger == null || ledger.isEmpty()) return rows;
        final NBTTagCompound saved = ledger.save();
        final NBTTagList items = saved.getTagList("items", 10);
        for (int i = 0; i < items.tagCount(); i++) {
            final NBTTagCompound row = items.getCompoundTagAt(i);
            final ItemStack stack = ItemStack.loadItemStackFromNBT(row);
            rows.add(PeWideController.pe$previewRow(stack == null ? "?" : stack.getDisplayName(), pe$ledgerAmount(row)));
        }
        final NBTTagList fluids = saved.getTagList("fluids", 10);
        for (int i = 0; i < fluids.tagCount(); i++) {
            final NBTTagCompound row = fluids.getCompoundTagAt(i);
            final FluidStack stack = FluidStack.loadFluidStackFromNBT(row);
            rows.add(PeWideController.pe$previewRow(stack == null ? "?" : stack.getFluid().getLocalizedName(stack),
                pe$ledgerAmount(row)));
        }
        return rows;
    }
    /** The row's real quantity: {@code Count}/{@code Amount} hold a placeholder 1, {@code peAmount} holds the total. */
    @Unique private static java.math.BigInteger pe$ledgerAmount(NBTTagCompound row) {
        final byte[] amount = row.getByteArray("peAmount");
        return amount.length == 0 ? java.math.BigInteger.ZERO : new java.math.BigInteger(amount);
    }

    /**
     * The one diagnostic of the booking side: what a settlement handed to {@link #pe$rememberBatch}.
     *
     * <p><b>Why it exists.</b> The report to separate is "the panel shows 6.3G and the tooltip shows nothing": a ledger
     * that holds rows but never reached a renderer is a display problem, and a ledger with no rows is a booking problem.
     * The two counts are the tag lists {@link #pe$rows} walks, so {@code items=3 fluids=0} here is exactly the three rows
     * the appended line would name.</p>
     *
     * <p><b>Why {@code source}.</b> Two settlements book a batch - the wide lane ({@code pe$acceptOutputs}, "big") and the
     * ordinary settle ({@code pe$recordSettledOutputs}, "spectral") - and they arrive on different code paths, so the
     * line says which one spoke. Nothing here decides whether a batch is recorded: an empty ledger prints
     * {@code items=0 fluids=0} and {@code pe$rememberBatch} ignores it as it always did, which is why a zero line reads
     * as "nothing was booked".</p>
     *
     * <p><b>Why it cannot flood.</b> Each write point calls it once per settlement, and the whole method is behind
     * {@code gt_hatch.cfg: debug}, so a server that did not ask for it pays one boolean read.</p>
     */
    @Unique private void pe$logBatch(PeBatchOutputs settled, String source) {
        if (!GTHatchConfig.debug()) return;
        final NBTTagCompound saved = settled == null ? new NBTTagCompound() : settled.save();
        PELogger.logInfo("[PEOut] batch recorded: items=" + saved.getTagList("items", 10).tagCount()
            + " fluids=" + saved.getTagList("fluids", 10).tagCount() + " source=" + source + " at=" + pe$at());
    }

    /**
     * Which block booked or draws the line. The booking side and the drawing side are two different objects whenever a
     * structure owns more than one controller, and a line that cannot name its block turns that into a mystery: the
     * record log says a batch exists while the render log says the ledger is empty, and only the position tells them
     * apart. {@code ?} when the tile is gone, which is itself the answer.
     */
    @Unique private String pe$at() {
        final gregtech.api.interfaces.tileentity.IGregTechTileEntity tile =
            ((gregtech.api.metatileentity.implementations.MTEMultiBlockBase) (Object) this).getBaseMetaTileEntity();
        return tile == null ? "?" : tile.getXCoord() + "/" + tile.getYCoord() + "/" + tile.getZCoord();
    }

    /**
     * The one diagnostic of the rendering side, printed once for the panel and once for the tooltip.
     *
     * <p><b>Why it is throttled.</b> Both hooks are asked once per tick while a player watches a machine - the panel
     * through its {@code StringSyncValue}, the tooltip through WAILA's own query - so an unguarded line would be the flood
     * this pair exists to rule out. Each channel prints at most once per {@link #PE_PREVIEW_LOG_MS} and keeps its own
     * timestamp: a panel left open on one machine must not silence the tooltip of another. The first call of each channel
     * prints immediately, because its stored time is {@code 0}.</p>
     *
     * <p><b>Why the numbers are the ledger's.</b> {@code rows} counts the two tag lists of
     * {@link #pe$lastBatchOutputs()} - the same lists {@link #pe$rows} renders - and {@code chars} is the length of the
     * very string both channels append. So {@code rows=0 chars=0} on a machine that just settled says the record was
     * never written, while {@code rows=3 chars=0} is impossible and {@code source=} says which renderer was reached.</p>
     */
    @Unique private void pe$logPreview(String source) {
        if (!GTHatchConfig.debug()) return;
        final boolean waila = "waila".equals(source);
        final long now = System.currentTimeMillis();
        if (now - (waila ? pe$wailaPreviewAt : pe$guiPreviewAt) < PE_PREVIEW_LOG_MS) return;
        if (waila) pe$wailaPreviewAt = now; else pe$guiPreviewAt = now;
        final NBTTagCompound saved = pe$lastBatch.save();
        final int rows = saved.getTagList("items", 10).tagCount() + saved.getTagList("fluids", 10).tagCount();
        PELogger.logInfo("[PEOut] batch preview: rows=" + rows + " chars=" + pe$lastBatchInfo.length()
            + " source=" + source + " at=" + pe$at());
    }

    /**
     * What the batch produced, appended to the recipe line the panel already synchronises.
     *
     * <p>Nothing here delivers: {@code generateCurrentRecipeInfoString} is read for display through a
     * {@code StringSyncValue} and never paid into the world, which is why the summary may live in a string while
     * {@code mOutputItems} stays empty.</p>
     *
     * <p>The quantities are the settled ones, never the recipe's: the ledger is snapshotted in
     * {@code pe$acceptOutputs}, which receives the object {@code PeBigRecipeHelper:125} hands over <em>after</em>
     * {@code outputs.amplify(rule, ...)} mutated it in place, and every amount is read from that row's
     * {@code BigInteger} ({@code peAmount}), never from {@code ItemStack.stackSize}.</p>
     */
    /** An independent auto-height row in GT's native column. The progress widget is only 12 px high and must
     * retain its original single-line text. Native column positioning and wrapping keep the preview below it. */
    @Inject(method = "drawTexts", at = @At("RETURN"), require = 1)
    private void pe$addBatchText(
        com.gtnewhorizons.modularui.common.widget.DynamicPositionedColumn screenElements,
        com.gtnewhorizons.modularui.common.widget.SlotWidget inventorySlot, CallbackInfo callback) {
        if (!((MTEMultiBlockBase) (Object) this).showRecipeTextInGUI()) return;
        screenElements.widget(
            com.gtnewhorizons.modularui.common.widget.TextWidget.dynamicString(() -> {
                pe$logPreview("progress");
                return pe$lastBatchInfo;
            })
                .setSynced(false)
                .setTextAlignment(com.gtnewhorizons.modularui.api.math.Alignment.CenterLeft)
                .setMaxWidth(180)
                .setEnabled(widget -> !pe$lastBatchInfo.isEmpty()));
    }

    @Inject(method = "generateCurrentRecipeInfoString", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$showBatch(CallbackInfoReturnable<String> callback) {
        pe$logPreview("gui");
        // No settled batch: the host's own line goes back untouched, character for character.
        if (pe$lastBatchInfo.isEmpty()) return;
        final String recipe = callback.getReturnValue();
        callback.setReturnValue(recipe == null || recipe.isEmpty() ? pe$lastBatchInfo
            : recipe + " " + pe$lastBatchInfo);
    }

    /**
     * The same line where the player reads it without opening anything: WAILA shows {@code getInfoData}, the one method
     * {@code bartworks/API/ITileAddsInformation} declares for the hovering tooltip.
     *
     * <p><b>Why this is the same line and not a second one.</b> {@link #pe$lastBatchInfo} is
     * {@code pe$preview(pe.big.output, pe$rows(pe$lastBatchOutputs()))}, rendered once where the batch is booked, and it is
     * exactly the string {@link #pe$showBatch} appends to the recipe line. This handler appends that field, so the panel
     * and the tooltip cannot drift apart: the class holds one formatter ({@link #pe$describe}), not two.</p>
     *
     * <p><b>Why a new array.</b> The answer belongs to the host and may be a shared or cached instance, so it is never
     * written to and never grown in place: a copy of {@code length + 1} receives the line and is handed back. A host that
     * answers {@code null} answers {@code null} back, and a machine with no settled batch hands its own array back
     * untouched - {@code setReturnValue} is not reached on either path, which is the same "nothing to show, nothing
     * changes" contract the panel's handler keeps.</p>
     */
    @Inject(method = "getInfoData", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$showBatchInWaila(CallbackInfoReturnable<String[]> callback) {
        final String[] original = callback.getReturnValue();
        // Nothing to append to: null in, null out.
        if (original == null) return;
        pe$logPreview("waila");
        if (pe$lastBatchInfo.isEmpty()) return;
        final String[] lines = java.util.Arrays.copyOf(original, original.length + 1);
        lines[original.length] = pe$lastBatchInfo;
        callback.setReturnValue(lines);
    }

    @Inject(method = "stopMachine(Lgregtech/api/util/shutdown/ShutDownReason;)V", at = @At("HEAD"), require = 1)
    private void pe$abort(gregtech.api.util.shutdown.ShutDownReason reason, CallbackInfo callback) {
        // Native shutdown discards an unfinished recipe's products. Already completed goods remain deliverable.
        if (!pe$ready) pe$goods = new PeBatchOutputs();
    }

    @Inject(method = "saveNBTData", at = @At("RETURN"), require = 1)
    private void pe$save(NBTTagCompound tag, CallbackInfo callback) {
        tag.setByteArray("peWideParallels", pe$parallelCount.toByteArray());
        tag.setTag("peWideGoods", pe$goods.save()); tag.setBoolean("peWideReady", pe$ready);
        tag.setTag("peWideLastBatch", pe$lastBatch.save());
        tag.setInteger("peWideDim", pe$dimension); tag.setInteger("peWideX", pe$x);
        tag.setInteger("peWideY", pe$y); tag.setInteger("peWideZ", pe$z);
    }
    @Inject(method = "loadNBTData", at = @At("RETURN"), require = 1)
    private void pe$load(NBTTagCompound tag, CallbackInfo callback) {
        final byte[] encoded = tag.getByteArray("peWideParallels");
        pe$parallelCount = encoded.length == 0 ? java.math.BigInteger.ZERO : new java.math.BigInteger(encoded);
        pe$goods = PeBatchOutputs.load(tag.getCompoundTag("peWideGoods")); pe$ready = tag.getBoolean("peWideReady");
        pe$lastBatch = PeBatchOutputs.load(tag.getCompoundTag("peWideLastBatch"));
        pe$lastBatchInfo = pe$describe(pe$lastBatch);
        pe$dimension = tag.getInteger("peWideDim"); pe$x = tag.getInteger("peWideX");
        pe$y = tag.getInteger("peWideY"); pe$z = tag.getInteger("peWideZ");
    }
}
