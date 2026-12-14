package moze_intel.projecte.integration.gt;

import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import cpw.mods.fml.common.registry.GameRegistry;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;

/**
 * {@link HatchRole#PURE_DAISY_FIELD} of {@link MTEHatchProjectEBase}: the <b>white daisy field</b> - the materials Botania's
 * pure daisy converts, held as real items in a hatch of this block.
 *
 * <p><b>A real hatch, modelled on {@link MTEHatchStarInputPort}.</b> Same base ({@code MTEHatchInputBus}), same constructor
 * shape, same region API and the same owner-attach idiom: the port holds its block, is created lazily by it
 * ({@link MTEHatchProjectEBase#pe$daisyMaterialPort()}) and answers {@link #functional()} from the block's own role switch,
 * so a port whose role is off keeps its place and does nothing ({@link HatchPort}). {@code disableSort} is on, because
 * sorting an input bus compacts items into the first slots and would shuffle the absolute indices the conversion walks.</p>
 *
 * <p><b>The flowers are not a port, they are a number.</b> {@code n} - the size of the field, the number every rate below
 * is keyed by - lives on the block as one {@code int} ({@link MTEHatchProjectEBase#pe$daisies()}), the way role 24 keeps its
 * astral arrays ({@code MTEHatchProjectEBase#pe$moveAstral}). This class only takes that number as an argument, so the
 * conversion has no flower inventory to read and cannot disagree with the block's own count.</p>
 *
 * <p><b>The rates are integer tick arithmetic.</b> 20 ticks are one second and a period is clamped to at least one tick, so a
 * small field is slower by a fraction of a second rather than converting on every tick:
 * <ul>
 * <li>cap 60 (dark matter hatch): 8 matches every {@code max(1, 1200/n)} ticks - {@code n=60} is 8 per 20 ticks (one
 * second), {@code n=1} is 8 per 1200 ticks (60 s);</li>
 * <li>cap 3000 (red matter hatch): while {@code ceil(900/n)} is longer than a second, 9 matches per that period
 * ({@code n=1} is 9 per 900 ticks, i.e. per 45 s); once it would be a second or shorter ({@code n>=45}) the period is pinned
 * at 20 ticks and the amount becomes {@code max(1, n/5)} - {@code n=45} is 9/s, {@code n=3000} is 600/s;</li>
 * <li>cap 1 (pan-galactic hatch): every second, every material in the hatch whose recipe matches.</li>
 * </ul>
 *
 * <p><b>Material leaves only after the product did.</b> One match is one recipe application: the output is asked with
 * {@code storePartial(stack, true)} and committed with {@code storePartial(stack, false)} (the idiom of
 * {@code PeStarCrushing#pe$storeOrQueue}), and only a committed product decrements the material slot. A full ME output
 * therefore leaves the material where it lies - the pass stops at that slot instead of deleting anything - and a role 5 that
 * is switched off refuses everything, so nothing can be eaten without a way out of the block.</p>
 *
 * <p><b>No Botania type is named here.</b> A flower is recognised through {@link PeBotaniaLink#pe$isSpecialFlower} and its
 * NBT {@code type} through {@link PeBotaniaLink#pe$flowerType}; the recipes come from {@code PeBotaniaRecipes}. The
 * {@code puredaisy} literal below is that NBT <b>value</b> (the key is {@code "type"}: {@code SubTileEntity.java:49} in
 * {@code Botania-1.12.28-GTNH-sources.jar}), never an API member, and {@link #pe$pureDaisyStack} rebuilds a stack from the
 * registry name - the same name {@code PeBotaniaLink#pe$isSpecialFlower} matches by.</p>
 */
public class MTEHatchDaisyFieldPort extends MTEHatchInputBus implements HatchPort {

    /** The NBT {@code type} value Botania writes on its special flower item for the pure daisy, read through the seam. */
    public static final String PE_DAISY_TYPE = "puredaisy";
    /** Ticks in one second; every period below is counted in this unit. */
    public static final int PE_TICKS_PER_SECOND = 20;
    /** The dark matter hatch's daisy cap, {@code MTEHatchDarkMatterSuper#PE_DAISY_CAP}. */
    public static final int PE_DARK_CAP = 60;
    /** The red matter hatch's daisy cap, {@code MTEHatchRedMatterUltimate#PE_DAISY_CAP}. */
    public static final int PE_RED_CAP = 3000;
    /** The pan-galactic hatch's daisy cap, {@code MTEHatchPanGalactic#PE_DAISY_CAP}. */
    public static final int PE_PAN_CAP = 1;
    /** 8 matches per period on the dark matter tier. */
    public static final int PE_DARK_MATCHES = 8;
    /** 9 matches per period on the red matter tier while its period is longer than a second. */
    public static final int PE_RED_MATCHES = 9;
    /** The dark matter tier's period at {@code n=1}: 60 s, {@code 20 * 60}. */
    public static final int PE_DARK_PERIOD_TICKS = PE_TICKS_PER_SECOND * 60;
    /** The red matter tier's period at {@code n=1}: 45 s, {@code 20 * 45}. */
    public static final int PE_RED_PERIOD_TICKS = PE_TICKS_PER_SECOND * 45;
    /** "Every match this pass", the pan-galactic tier's amount; bounded by the material inventory itself. */
    public static final int PE_ALL_MATCHES = Integer.MAX_VALUE;

    /** The block this port belongs to; its active role set decides whether the port does anything. */
    private final MTEHatchProjectEBase pe$host;
    private final int pe$slotCount;
    /** Tick accumulator of the current period; persisted through the host's tag, see {@link #pe$accumulatorTicks()}. */
    private int pe$accumulatorTicks;

    public MTEHatchDaisyFieldPort(MTEHatchProjectEBase host, int slotCount, int aTier, String[] aDescription) {
        // 与 MTEHatchStarInputPort 同一个父类构造：库存就是这一段区域，所以传的是槽位数，不是 getSlots(tier)。
        super("pe.daisy_field." + slotCount, aTier, slotCount, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
        this.pe$slotCount = slotCount;
        // 排序会把物品压到最前面的槽位，那会把这一段区域的绝对下标打乱（转换按槽位顺序走）。
        this.disableSort = true;
    }

    // ---------------------------------------------------------------- the region

    /** First absolute slot of the region; always 0, spelled out so the formula reads as one piece. */
    public int pe$regionStart() {
        return 0;
    }

    /** Size of the region. */
    public int pe$regionSize() {
        return pe$slotCount;
    }

    public final int pe$slotCount() {
        return pe$slotCount;
    }

    /**
     * One past the last slot: the parent points this at {@code getSlots(mTier)}, which would turn a real slot of this region
     * into a ghost circuit slot ({@code MTEHatchInputBus}).
     */
    @Override
    public int getCircuitSlot() {
        return pe$slotCount;
    }

    @Override
    public boolean isValidSlot(int aIndex) {
        return aIndex >= 0 && aIndex < pe$slotCount;
    }

    // ---------------------------------------------------------------- the pure daisy, through the seam only

    /** Whether the stack is Botania's pure daisy: a special flower item whose NBT {@code type} is {@link #PE_DAISY_TYPE}. */
    public static boolean pe$isPureDaisy(ItemStack stack) {
        return PeBotaniaLink.pe$isSpecialFlower(stack) && PE_DAISY_TYPE.equals(PeBotaniaLink.pe$flowerType(stack));
    }

    /**
     * A stack of that many pure daisies, or {@code null} when Botania is absent or its flower item is not registered. Built
     * by registry name plus the NBT {@code type} value, the two facts {@link PeBotaniaLink} matches on, so no Botania class
     * is named and an absent mod answers {@code null} instead of throwing.
     */
    public static ItemStack pe$pureDaisyStack(int count) {
        if (count <= 0 || !PeBotaniaLink.pe$present()) return null;
        final Item item = GameRegistry.findItem("Botania", "specialFlower");
        if (item == null) return null;
        final ItemStack stack = new ItemStack(item, 1);
        final NBTTagCompound tag = new NBTTagCompound();
        tag.setString("type", PE_DAISY_TYPE);
        stack.setTagCompound(tag);
        stack.stackSize = Math.max(1, Math.min(count, stack.getMaxStackSize()));
        return stack;
    }

    // ---------------------------------------------------------------- the rate math

    /**
     * The period of one conversion pass, in ticks, for a field of {@code daisies} flowers whose cap is {@code cap}: 20 on the
     * pan-galactic tier, {@code max(1, 1200/n)} on the dark matter one, and on the red matter one {@code ceil(900/n)} until
     * that would be a second or shorter, from which point the period is pinned at one second.
     *
     * <p>{@code 0} answers "no flowers, no pass". The clamp to one tick is what keeps a huge {@code n} from turning into a
     * zero-tick period, i.e. a conversion every tick at an unbounded rate - on the red matter tier the pin at one second is
     * the stronger form of the same guard.</p>
     */
    public static int pe$periodTicks(int cap, int daisies) {
        if (daisies <= 0) return 0;
        if (cap <= PE_PAN_CAP) return PE_TICKS_PER_SECOND;
        if (cap <= PE_DARK_CAP) return Math.max(1, PE_DARK_PERIOD_TICKS / daisies);
        final int scaled = (PE_RED_PERIOD_TICKS + daisies - 1) / daisies;
        // 缩放后的周期短到一秒以内就按"每秒 max(1, n/5) 个"计：周期钉在一秒，数量随 n 变大。
        return scaled <= PE_TICKS_PER_SECOND ? PE_TICKS_PER_SECOND : scaled;
    }

    /**
     * How many matches one pass converts for that same field: 8 on the dark matter tier, {@code max(1, n/5)} on the red
     * matter tier once its period is one second, 9 while its period is longer, and every match on the pan-galactic tier.
     */
    public static int pe$matchesPerFire(int cap, int daisies) {
        if (daisies <= 0) return 0;
        if (cap <= PE_PAN_CAP) return PE_ALL_MATCHES;
        if (cap <= PE_DARK_CAP) return PE_DARK_MATCHES;
        return pe$periodTicks(cap, daisies) <= PE_TICKS_PER_SECOND ? Math.max(1, daisies / 5) : PE_RED_MATCHES;
    }

    /**
     * The line the block mirrors to its client for the panel - daisy count against the cap, matches per fire and the period
     * in ticks - or the empty string while the field holds no flower. It changes only when one of those three changes, so
     * the block can post a description packet on a change.
     */
    public static String pe$statusText(int cap, int daisies) {
        final int n = Math.max(0, Math.min(daisies, cap));
        if (n <= 0) return "";
        final int amount = pe$matchesPerFire(cap, n);
        final String amountText = amount == PE_ALL_MATCHES ? "all" : String.valueOf(amount);
        return "Daisies " + n + "/" + cap + ", " + amountText + " per " + pe$periodTicks(cap, n) + "t";
    }

    // ---------------------------------------------------------------- the pass clock across a reload

    /**
     * The pass clock as it stands, {@code 0..}{@link #pe$periodTicks}. The block owns the tag this number is written into
     * ({@code MTEHatchProjectEBase.NBT_DAISY_MATERIALS}) and this port owns the number, so the host reads it here.
     */
    public int pe$accumulatorTicks() {
        return pe$accumulatorTicks;
    }

    /**
     * Restores the pass clock from a save, clamped into the period it belongs to: a value above one period is a whole
     * period's worth anyhow (it fires on the next tick) and a negative one could not climb back into range, so neither is a
     * state {@link #pe$tick} can produce. An absent key loads {@code 0}, which is the old save's behaviour exactly.
     */
    public void pe$loadAccumulatorTicks(int loaded, int period) {
        pe$accumulatorTicks = Math.max(0, Math.min(period, loaded));
    }

    // ---------------------------------------------------------------- the per-tick conversion

    /**
     * Advances the field by one tick: the accumulator fires once per period, and a fire converts
     * {@link #pe$matchesPerFire} matches in slot order.
     *
     * <p>Every guard is a plain early return - the role off ({@link #functional()}), Botania absent
     * ({@link PeBotaniaLink#pe$present()}), no flower, no material, no recipe table - and the body that touches
     * {@code PeBotaniaRecipes} is wrapped once: a recipe table built by another feature phase is not this port's to trust,
     * and nothing here may throw into the block's tick.</p>
     */
    public void pe$tick(int daisies, int cap) {
        if (!functional()) return;
        if (!PeBotaniaLink.pe$present()) {
            pe$accumulatorTicks = 0;
            return;
        }
        final int n = Math.max(0, Math.min(daisies, cap));
        if (n <= 0) {
            pe$accumulatorTicks = 0;
            return;
        }
        final int period = pe$periodTicks(cap, n);
        if (period <= 0) return;
        if (++pe$accumulatorTicks < period) return;
        pe$accumulatorTicks = 0;
        try {
            final List<PeBotaniaRecipes.DaisyRecipe> recipes = PeBotaniaRecipes.pe$pureDaisy();
            if (recipes == null || recipes.isEmpty()) return;
            pe$convert(recipes, pe$matchesPerFire(cap, n));
        } catch (Throwable t) {
            PEDiagnostics.note("pe.daisy.tick", t);
        }
    }

    /**
     * Converts up to {@code amount} matches from the region, <b>in slot order</b>: for each slot, one recipe application at a
     * time, and the material slot is decremented only after {@link #pe$emit} committed the product.
     *
     * <p>A slot that matches no recipe, or whose product the ME output refused, <b>ends that slot</b> - the material stays
     * exactly where it is, which is what makes a full network a delay instead of a deletion. The pass is not abandoned
     * across slots: a later slot holding a different material may still fit.</p>
     */
    private void pe$convert(List<PeBotaniaRecipes.DaisyRecipe> recipes, int amount) {
        if (amount <= 0 || mInventory == null) return;
        final int size = Math.min(pe$slotCount, mInventory.length);
        int done = 0;
        for (int slot = 0; slot < size && done < amount; slot++) {
            while (done < amount) {
                final ItemStack there = mInventory[slot];
                if (there == null || there.stackSize <= 0) break;
                final PeBotaniaRecipes.DaisyRecipe recipe = pe$recipeFor(recipes, there);
                if (recipe == null || !pe$emit(recipe.output)) break;
                // 产物已经交出去了，现在才扣料：一件料对应一次配方应用。
                there.stackSize--;
                if (there.stackSize <= 0) mInventory[slot] = null;
                done++;
            }
            final ItemStack left = mInventory[slot];
            if (left != null && left.stackSize <= 0) mInventory[slot] = null;
        }
        if (done > 0) markDirty();
    }

    /** The first recipe in the table whose input matches, or {@code null}; a null input never matches. */
    private static PeBotaniaRecipes.DaisyRecipe pe$recipeFor(List<PeBotaniaRecipes.DaisyRecipe> recipes,
        ItemStack stack) {
        for (int i = 0; i < recipes.size(); i++) {
            final PeBotaniaRecipes.DaisyRecipe recipe = recipes.get(i);
            if (recipe == null || recipe.input == null) continue;
            if (recipe.matches(stack)) return recipe;
        }
        return null;
    }

    /**
     * Offers one product to this block's ME output: ask with {@code simulate = true}, commit with {@code false}, and the two
     * calls get their own copy because a committed store zeroes the stack it is handed. {@code true} only when the product
     * really left the hatch, which is what gates the material decrement.
     */
    private boolean pe$emit(ItemStack output) {
        if (output == null || output.stackSize <= 0 || pe$host == null) return false;
        // 27/28 行开着时交给 ME 的是这两行四舍五入后的数量（见 MTEHatchProjectEBase#pe$spectralAmount）；
        // 两行都关时它就是原样，所以这一层不改变任何数量。问与交用的是同一个数，否则模拟检查的不是真交出去的那堆。
        final int amount = pe$host.pe$spectralAmount(output, output.stackSize);
        final ItemStack probe = output.copy();
        probe.stackSize = amount;
        if (!pe$host.storePartial(probe, true)) return false;
        final ItemStack commit = output.copy();
        commit.stackSize = amount;
        return pe$host.storePartial(commit, false);
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.PURE_DAISY_FIELD;
    }

    /** A port whose role is switched off keeps its place in the block's port map and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.PURE_DAISY_FIELD);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchDaisyFieldPort(pe$host, pe$slotCount, mTier, mDescriptionArray);
    }
}
