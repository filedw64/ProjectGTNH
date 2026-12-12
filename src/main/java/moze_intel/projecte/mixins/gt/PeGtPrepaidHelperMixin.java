package moze_intel.projecte.mixins.ae2;

import java.math.BigInteger;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Shadow;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.OverclockCalculator;
import gregtech.api.util.ParallelHelper;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.interfaces.tileentity.IRecipeLockable;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PeBigHelperPolicy;
import moze_intel.projecte.integration.gt.PeBigProducts;
import moze_intel.projecte.integration.gt.PeNativeOutputPolicy;
import moze_intel.projecte.integration.gt.PePrepaidCharge;
import moze_intel.projecte.integration.gt.PePrepaidHelper;
import moze_intel.projecte.integration.gt.PeWirelessPrepayment;

/** Quote using detached inputs and the original helper, pay, then invoke its original consumer once. */
@Mixin(value = ParallelHelper.class, remap = false)
public abstract class PeGtPrepaidHelperMixin implements PePrepaidHelper, PeNativeOutputPolicy, PeBigHelperPolicy {
    @Shadow protected ItemStack[] itemInputs;
    @Shadow protected FluidStack[] fluidInputs;
    @Shadow protected GTRecipe recipe;
    @Shadow protected OverclockCalculator calculator;
    @Shadow protected ParallelHelper.InputConsumer inputConsumer;
    @Shadow protected IRecipeLockable singleRecipeMachine;
    @Shadow protected boolean isRecipeLocked;
    @Shadow protected boolean consume;
    @Shadow protected CheckRecipeResult result;
    @Shadow protected int currentParallel;
    @Shadow protected double eutModifier;
    @Shadow protected double chanceMultiplier;
    @Shadow protected ParallelHelper.MaxParallelCalculator maxParallelCalculator;
    @Unique private PeBigProducts pe$exactProducts;
    @Unique private static final ParallelHelper pe$defaultHelper = new ParallelHelper();
    @Override public Object pe$bigConsumer() { return inputConsumer; }
    @Override public Object pe$bigMaxCalculator() { return maxParallelCalculator; }
    @Override public boolean pe$bigSupported() {
        return !isRecipeLocked && ((Object) this).getClass() == ParallelHelper.class
            && inputConsumer == ((PeBigHelperPolicy) pe$defaultHelper).pe$bigConsumer()
            && maxParallelCalculator == ((PeBigHelperPolicy) pe$defaultHelper).pe$bigMaxCalculator()
            && (!pe$hasNativeOutputPolicy() || pe$exactProducts != null);
    }
    @Override public GTRecipe pe$bigRecipe() { return recipe; }
    @Override public double pe$bigEuModifier() { return eutModifier; }
    @Override public PeBigProducts pe$bigProducts(int itemLimit, int fluidLimit) {
        return pe$exactProducts == null ? new PeBigProducts(recipe, itemLimit, fluidLimit, chanceMultiplier) : pe$exactProducts;
    }
    @Override public void pe$bigProducts(PeBigProducts products) { pe$exactProducts = products; }
    @Shadow protected java.util.function.Function<Integer, ItemStack[]> customItemOutputCalculation;
    @Shadow protected java.util.function.Function<Integer, FluidStack[]> customFluidOutputCalculation;
    @Override public boolean pe$hasNativeOutputPolicy() {
        return customItemOutputCalculation != null || customFluidOutputCalculation != null;
    }
    @Unique private MTEHatchProjectEBase pe$payer;
    @Unique private PePrepaidCharge pe$reservation;
    @Unique private int pe$quotedDuration;
    @Override public boolean pe$matchesDuration(int duration) { return duration == pe$quotedDuration; }
    @Unique private ItemStack[] pe$commitItems;
    @Unique private FluidStack[] pe$commitFluids;

    @Override public void pe$finishPrepaid(boolean success) {
        if (pe$payer == null) return;
        pe$payer = null;
        pe$reservation.finish(success, () -> inputConsumer.consume(recipe, currentParallel, pe$commitFluids, pe$commitItems));
        pe$reservation = null;
        pe$commitItems = null;
        pe$commitFluids = null;
    }

    @Override public ParallelHelper pe$buildPrepaid(MTEHatchProjectEBase payer, PeDurationQuote quote) {
        final ItemStack[] realItems = itemInputs;
        final FluidStack[] realFluids = fluidInputs;
        final IRecipeLockable lockedMachine = singleRecipeMachine;
        final boolean locked = isRecipeLocked;
        final ParallelHelper.InputConsumer realConsumer = inputConsumer;
        // The same consumer sees detached arrays while quoting and live arrays while committing.
        // Custom consumers with external side effects require an explicit machine adapter.
        itemInputs = realItems == null ? new ItemStack[0] : new ItemStack[realItems.length];
        fluidInputs = realFluids == null ? new FluidStack[0] : new FluidStack[realFluids.length];
        for (int i = 0; i < itemInputs.length; i++) itemInputs[i] = realItems[i] == null ? null : realItems[i].copy();
        for (int i = 0; i < fluidInputs.length; i++) fluidInputs[i] = realFluids[i] == null ? null : realFluids[i].copy();
        // Disable recipe-checker writes while quoting; the selected recipe and original consumer stay unchanged.
        singleRecipeMachine = null;
        isRecipeLocked = false;
        consume = true;
        final ParallelHelper self = (ParallelHelper) (Object) this;
        // 报价是一次"拿输入副本跑完整 build"：GTRecipe#consumeInput 扣的是副本，不是玩家的东西。标出这段窗口，角色 7 的
        // 回收注入点（PeGtRecipeConsumeMixin / PeGtRecipeInputMixin）在预演期间一律不认领、不掷骰、不返还真货。
        MTEHatchProjectEBase.pe$enterRecipePreview();
        try { self.build(); }
        finally {
            MTEHatchProjectEBase.pe$leaveRecipePreview();
            itemInputs = realItems;
            fluidInputs = realFluids;
            singleRecipeMachine = lockedMachine;
            isRecipeLocked = locked;
            inputConsumer = realConsumer;
        }
        if (!result.wasSuccessful()) return self;
        final double ticks = quote.ticks(self, calculator);
        if (!Double.isFinite(ticks) || ticks < 1 || ticks >= Integer.MAX_VALUE) {
            result = CheckRecipeResultRegistry.DURATION_OVERFLOW;
            currentParallel = 0;
            return self;
        }
        final long power = calculator.getConsumption();
        if (power < 0 || power == Long.MAX_VALUE) {
            result = CheckRecipeResultRegistry.POWER_OVERFLOW;
            currentParallel = 0;
            return self;
        }
        pe$quotedDuration = (int) ticks;
        final BigInteger cost = PeWirelessPrepayment.cost(power, pe$quotedDuration);
        pe$reservation = PePrepaidCharge.reserve(cost,
            amount -> PeWirelessPrepayment.withdraw(payer, amount), amount -> PeWirelessPrepayment.refund(payer, amount));
        if (pe$reservation == null) {
            result = SimpleCheckRecipeResult.ofFailure("pe_wireless_prepaid_insufficient");
            currentParallel = 0;
            return self;
        }
        pe$payer = payer;
        pe$commitItems = realItems;
        pe$commitFluids = realFluids;
        return self;
    }
}
