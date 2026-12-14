package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.recipe.check.CheckRecipeResult;
import gtnhlanth.common.hatch.MTEBusInputFocus;
import gtnhlanth.common.hatch.MTEHatchInputBeamline;
import gtnhlanth.common.tileentity.MTETargetChamber;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.MTEHatchQuantumObserverPort;
import moze_intel.projecte.integration.gt.PEDiagnostics;
import moze_intel.projecte.integration.gt.PeStructureWaiver;

/**
 * The per-host patch of role 32 ({@link HatchRole#QUANTUM_BEAM_OBSERVER}) on GT:NH's collision target chamber: lets a
 * block of this mod standing in the machine's beamline slot be its beamline hatch.
 *
 * <p><b>Target: {@code MTETargetChamber.addBeamLineInputHatch} (private, {@code MTETargetChamber.java:115-126}).</b> The
 * chamber's Dot 5 element is a hatch adder of its own ({@code :95}: {@code buildHatchAdder(...)
 * .hatchClass(MTEHatchInputBeamline.class).casingIndex(CASING_INDEX_CENTRE).dot(5)
 * .adder(MTETargetChamber::addBeamLineInputHatch).build()}), and {@code HatchElementBuilder.build()} decides a position by
 * that adder alone ({@code HatchElementBuilder.java:434-438}: {@code mAdder.apply(t, tileEntity, casing)}, nothing else);
 * {@code hatchClass} only feeds the placement preview (:441-451). The stock body tests {@code instanceof
 * MTEHatchInputBeamline} on the MTE that stands at the position (:121-122).</p>
 *
 * <p><b>Why the block cannot simply be handed the adder.</b> The element hands it the tile at Dot 5, and that tile's MTE is
 * this mod's own block ({@code MTEHatchPanGalactic}), never a beamline hatch - so the stock test answers false and the
 * machine does not form. An {@code @Invoker} cannot deliver that either: it changes who may call the method, not what the
 * tile at Dot 5 holds, and the observer is a <b>port the block owns</b>
 * ({@code MTEHatchProjectEBase#pe$quantumObserverPortIfAny}, :2013-2015), not a tile in the world. The slot and the list
 * therefore have to be answered in one step, which is what this injection does: it adds the port to the very list the
 * stock body writes ({@code private final ArrayList<MTEHatchInputBeamline> mInputBeamline}, :67 - reached through
 * {@code @Shadow}, the same read/write bridge {@code CraftingCacheMixin} and {@code PeGtDataOutputAccess} use) and answers
 * {@code true}, the value {@code List#add} answers in the stock body (:122).</p>
 *
 * <p><b>What the machine gets from that.</b> {@code checkMachine} clears both of its hatch lists and then requires exactly
 * one beamline entry ({@code mInputBeamline.size() == 1}, :399 and :405), so one structure check is one add; and
 * {@code getInputInformation} (:378-385) reads {@code dataPacket} of the first entry, which is the port the observer role
 * keeps fed from {@code PeQuantumBeamRegistry} ({@code MTEHatchQuantumObserverPort#pe$tick}). The block keeps standing in
 * the slot - it is not replaced, it is the hatch.</p>
 *
 * <p><b>What this seam deliberately does not do: {@code HatchRoles.pe$attach}.</b> That call is the one every other host
 * goes through, but it also hands a machine <em>every</em> port the block has registered - including the block itself as
 * an output bus ({@code HatchRoles.java:213-226}) - while the chamber counts its slots exactly
 * ({@code MTETargetChamber.java:405-408}). The only thing the block loses here is its recorded controller
 * ({@code MTEHatchProjectEBase#pe$host}, :906-908), which the observer role never reads: the panel renders it as "no
 * connected submodules", the documented answer for a block in no recorded structure.</p>
 *
 * <p><b>The failure modes stay honest, because the role is the gate.</b> The question asked here is
 * {@code MTEHatchProjectEBase#pe$roleEnabled}, :804-806 - the same one the port answers for its own function and the same
 * one the block files its claim in {@code PeQuantumBeamRegistry} under. Switched off, this method returns before it
 * touches anything, the stock body answers false for a tile whose MTE is not a beamline hatch, the element fails and the
 * chamber's next structure check ({@code MTEMultiBlockBase.onPostTick}, :592-593 -> {@code checkStructure}, :505-517)
 * stops it being a formed machine - the same answer GT gives when the hatch has been taken out. No state is left behind
 * either, since that check clears the list before it rebuilds it (:399). A block whose role was never registered answers
 * nothing at all ({@code pe$roleEnabled} folds the active bit with the master switch), and a tile that is not one of this
 * mod's returns at the first line ({@code HatchRoles.pe$isProjectEHatch}, {@code HatchRoles.java:112-117}).</p>
 *
 * <p><b>Zero effect on every other machine and on stock hatches.</b> The target is this one class, so no other machine
 * runs this code at all; inside it, the two guards above are the whole condition, so a stock {@code MTEHatchInputBeamline}
 * placed in Dot 5 is collected by the untouched stock body exactly as before.</p>
 *
 * <p><b>The mask rule: a chamber that takes its beam from role 32 never wears its mask out.</b> The chamber's own
 * {@code checkProcessing} writes the focus stack twice - once with the accumulated depletion
 * ({@code stack.setItemDamage(...)}, {@code MTETargetChamber.java:368}) and once to consume a worn-out stack
 * ({@code stack.stackSize--}, :366) - on the reading that a sub-quark collision is perfect and the mask therefore sees
 * no wear. The mask itself stays an input: it is still matched (:300-305) and still defines the recipe, and the batching
 * ceiling that reads its remaining durability (:314-323) keeps its stock value because the durability it reads simply
 * never changes - the mask is permanent, the machine is not faster.</p>
 *
 * <p><b>Why the wear is undone rather than redirected - a startup crash taught this, and it is the rule this file must
 * not forget.</b> A member named inside an annotation string is invisible to {@code reobfJar}, which is what remaps this
 * mod's compiled code; such a string only reaches the runtime name through a refmap entry. This mixin is registered by
 * {@code AEMixinPlugin.getMixins()} instead of the config's own array, and no refmap entry is ever generated for it -
 * measured, not assumed: the built {@code mixins.ProjectE.refmap.json} holds exactly one class and it is not this one,
 * with or without {@code @At(remap = true)}. A {@code net.minecraft} target in {@code @At} therefore stayed
 * {@code setItemDamage} while the runtime bytecode is {@code func_77964_b} (Forge's own {@code srgs/mcp-srg.srg}), Mixin
 * answered {@code Scanned 0 target(s)}, {@code require = 1} turned that into an {@code InjectionError}, and the class
 * transform died with the game at {@code Initializing game}. {@code remap = false} would have pinned the MCP name just as
 * hard; the way out is not a flag on the target but having no target.</p>
 *
 * <p><b>So the two anchors below name no member at all.</b> {@code HEAD} remembers every mask's damage and stack size and
 * {@code RETURN} writes them back, on the very {@code ItemStack} objects the chamber holds:
 * {@code getContentUsageSlots} hands out the live slots ({@code MTEHatchNbtConsumable.java:164-172} adds
 * {@code mInventory[i]} itself, not a copy) and the chamber only decrements and re-damages those objects, never replaces
 * them (:361-372). One restore answers both writes at once, including the worn-out stack the stock loop would drop.</p>

 * <p><b>The gate.</b> {@link #pe$perfectCollision()} asks the machine's own beamline list for this mod's observer port
 * and then asks that port whether its role is on ({@code HatchPort#functional}), so a block whose row was switched off
 * wears masks again from that tick even before the chamber's next structure check removes the port. Every other
 * machine is untouched: this class targets one host, and inside it the two redirects only decline to perform a write
 * the stock body would otherwise have performed.</p>

 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one
 * package the single loaded config ({@code mixins.ProjectE.json:4}) can reach - the same note as
 * {@code PeGtChemicalPlantMixin}. This class is registered in {@code AEMixinPlugin.getMixins()}, the list that is
 * additive to that config's own seven names ({@code AEMixinPlugin.java:139-153}), and the plugin's default answer
 * ({@code :42}) applies it only when the target class is on the classpath.</p>
 */
@Mixin(value = MTETargetChamber.class, remap = false)
public abstract class PeGtTargetChamberMixin {

    /**
     * The machine's own beamline list ({@code MTETargetChamber.java:67}): the field the stock body writes (:122), and the
     * one this file writes the entry the stock body cannot reach into.
     */
    @Shadow
    @Final
    private ArrayList<MTEHatchInputBeamline> mInputBeamline;

    @Inject(method = "addBeamLineInputHatch(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectObserver(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            final MTEHatchProjectEBase block = (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity();
            if (!block.pe$roleEnabled(HatchRole.QUANTUM_BEAM_OBSERVER)) return;
            final MTEHatchQuantumObserverPort observer = block.pe$quantumObserverPortIfAny();
            if (observer == null) return;
            // Only if absent: a second entry would break the size() == 1 rule the machine is built on, and the list is
            // already cleared by checkMachine before the structure is walked.
            if (!mInputBeamline.contains(observer)) mInputBeamline.add(observer);
            cir.setReturnValue(true);
        } catch (Throwable t) {
            // False is the safe answer: the stock body then decides, exactly as if this mod were not installed.
            PEDiagnostics.note("collect.targetchamber", t);
        }
    }

    /**
     * Whether this chamber is fed by role 32 right now: one of its beamline entries is this mod's observer port and that
     * port's row is switched on. Both halves matter - the list keeps the port for up to a structure-check interval after
     * the row is turned off, and a switched-off role must not keep granting free masks.
     */
    private boolean pe$perfectCollision() {
        for (MTEHatchInputBeamline hatch : mInputBeamline) {
            if (!(hatch instanceof MTEHatchQuantumObserverPort)) continue;
            if (((MTEHatchQuantumObserverPort) hatch).functional()) return true;
        }
        return false;
    }

    /**
     * The focus bus ({@code MTETargetChamber.java:69}), where the chamber's masks live - reached through {@code @Shadow}
     * for the same reason the beamline list above is.
     */
    @Shadow
    @Final
    private ArrayList<MTEBusInputFocus> mInputFocus;

    /** The masks one {@code checkProcessing} call is about to wear, and their state before it ran. */
    private ItemStack[] pe$masks;
    private int[] pe$maskDamage;
    private int[] pe$maskSizes;

    /**
     * Remembers every mask before the chamber's recipe check runs; {@link #pe$restoreMasks} writes the state back at every
     * exit. Nothing is remembered unless role 32 is feeding this chamber, so an ordinary chamber keeps the stock
     * behaviour bit for bit.
     */
    @Inject(method = "checkProcessing()Lgregtech/api/recipe/check/CheckRecipeResult;", at = @At("HEAD"), require = 1)
    private void pe$rememberMasks(CallbackInfoReturnable<CheckRecipeResult> cir) {
        pe$masks = null;
        pe$maskDamage = null;
        pe$maskSizes = null;
        if (!pe$perfectCollision()) return;
        final List<ItemStack> stacks = new ArrayList<>();
        for (MTEBusInputFocus bus : mInputFocus) {
            if (bus == null) continue;
            for (ItemStack stack : bus.getContentUsageSlots()) {
                if (stack != null) stacks.add(stack);
            }
        }
        if (stacks.isEmpty()) return;
        pe$masks = stacks.toArray(new ItemStack[0]);
        pe$maskDamage = new int[pe$masks.length];
        pe$maskSizes = new int[pe$masks.length];
        for (int i = 0; i < pe$masks.length; i++) {
            pe$maskDamage[i] = pe$masks[i].getItemDamage();
            pe$maskSizes[i] = pe$masks[i].stackSize;
        }
    }

    /**
     * Puts every mask back exactly as it was, at every exit of {@code checkProcessing} - including the early refusals,
     * where nothing was worn and the write is a no-op. The size goes back before the damage: a mask the stock loop
     * decremented to zero is alive again either way, but this order never leaves a zero-sized stack holding restored
     * damage.
     */
    @Inject(method = "checkProcessing()Lgregtech/api/recipe/check/CheckRecipeResult;", at = @At("RETURN"), require = 1)
    private void pe$restoreMasks(CallbackInfoReturnable<CheckRecipeResult> cir) {
        if (pe$masks == null) return;
        for (int i = 0; i < pe$masks.length; i++) {
            pe$masks[i].stackSize = pe$maskSizes[i];
            pe$masks[i].setItemDamage(pe$maskDamage[i]);
        }
        pe$masks = null;
        pe$maskDamage = null;
        pe$maskSizes = null;
    }

    // ────────────────────────────────────────────────────────────────────────────────────────────────────────────
    // 结构豁免（分片 S3，站点 4）：碰撞靶室的多方块"仓室数量"强制要求，在超级仓室挂着时不再生效。
    //
    // 站点（Temp/w3/gtfull/gtnhlanth/common/tileentity/MTETargetChamber.java，行号已复核、与 sites.md 一致、未漂），
    // checkMachine 末尾那个单 return（源码 :398 起）：
    //   :405  this.mInputBeamline.size() == 1   → 豁免
    //   :406  this.mInputBusses.size() == 1     → 豁免
    //   :407  this.mOutputBusses.size() == 1    → 豁免
    //   :408  this.mInputFocus.size() == 1      → 豁免
    // 不动的：同一行的 :405 后半 this.mMaintenanceHatches.size() == 1（维护仓，任何形态都不豁免）。
    //
    // 为什么是这四个 ordinal：javap -p -c 实测 MTETargetChamber.checkMachine 里 Ljava/util/ArrayList;size()I 共五次，
    // 顺序为 :38 mInputBeamline（ordinal 0）、:49 mMaintenanceHatches（ordinal 1）、:60 mInputBusses（ordinal 2）、
    // :71 mOutputBusses（ordinal 3）、:82 mInputFocus（ordinal 4）。**ordinal 1 刻意缺席**——那正是维护仓的比对。
    // 方法开头的 :4/:11 是 mInputBeamline.clear() 与 mInputFocus.clear()（ArrayList.clear，另一个 target），不进计数。
    //
    // "读到的 size 会不会是中间态"——不会：两张光束线/焦点表在 clear() 之后由 checkPiece 重新收集，四次 size() 全在
    // checkPiece 返回之后读（字节码 :38 起位于 :26 checkPiece 调用之后），拦的是最终比对。
    //
    // 门卫第一行，未豁免时原答案一个字节都不变：注入体是
    //     PeStructureWaiver.pe$waived(machine) ? 1 : list.size()
    // 即 PeGtOutputSpaceBypassMixin:43-52 的 "A || stock()" 短路在"返回 int 而非 boolean"时的等价写法：门卫为假时右边
    // 原样调用 size()（不伪造数据、不改写列表），为真时右边不求值。豁免值 1：四条原文都要求"恰好 1 个"。
    // ────────────────────────────────────────────────────────────────────────────────────────────────────────────

    /** {@code MTETargetChamber.java:405}（前半）：输入光束线仓必须恰好 1 个（ordinal 0）。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 0), require = 1)
    private int pe$waiveInputBeamlineCount(ArrayList<?> beamlines) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : beamlines.size();
    }

    /** {@code MTETargetChamber.java:406}：输入总线必须恰好 1 个（ordinal 2；ordinal 1 是维护仓，不动）。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 2), require = 1)
    private int pe$waiveInputBusCount(ArrayList<?> busses) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : busses.size();
    }

    /** {@code MTETargetChamber.java:407}：输出总线必须恰好 1 个（ordinal 3）。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 3), require = 1)
    private int pe$waiveOutputBusCount(ArrayList<?> busses) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : busses.size();
    }

    /** {@code MTETargetChamber.java:408}：焦点总线条必须恰好 1 个（ordinal 4）。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 4), require = 1)
    private int pe$waiveInputFocusCount(ArrayList<?> focuses) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : focuses.size();
    }
}
