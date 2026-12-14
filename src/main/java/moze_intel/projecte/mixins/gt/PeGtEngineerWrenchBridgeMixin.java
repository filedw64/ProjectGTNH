package moze_intel.projecte.mixins.ae2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.GregTechAPI;
import gregtech.api.enums.SoundResource;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.metatileentity.BaseMetaPipeEntity;
import gregtech.api.metatileentity.MetaPipeEntity;
import gregtech.api.util.GTModHandler;
import gregtech.api.util.GTUtility;
import moze_intel.projecte.utils.EngineerMode;

/**
 * Engineer mode 3/3: a wrench acts as a wire cutter and a wire cutter acts as a wrench on pipes.
 *
 * <p><b>Why the host is the right one.</b> {@code BaseMetaPipeEntity.onRightclick}
 * ({@code BaseMetaPipeEntity.java:765-...) is the single place that decides which tool branch a pipe right-click takes:
 * the wrench branch ({@code :786-793}) calls {@code onWrenchRightClick}, the wire cutter branch ({@code :833-841}) calls
 * {@code onWireCutterRightClick}. The two methods are disjoint on purpose - {@code MTECable} only overrides the wire
 * cutter side ({@code MTECable.java:393-407}) while {@code MTEFluidPipe} ({@code :609}) and {@code MTEItemPipe}
 * ({@code :234}) only override the wrench side - so before this handler a wrench could never connect a cable and a wire
 * cutter could never connect a pipe.</p>
 *
 * <p><b>Intervention rule.</b> Three conditions must hold, otherwise nothing happens and GT runs its stock body:
 * server side ({@code !aPlayer.worldObj.isRemote}), engineer mode on, and the held item in
 * {@code GregTechAPI.sWrenchList} or {@code sWireCutterList}. Sneaking is deliberately not one of them: the pipe
 * implementations spell "lock the flow direction" as {@code aPlayer.isSneaking()} inside
 * {@code MTEFluidPipe.onWrenchRightClick} ({@code :609-...}) and {@code MTEItemPipe.onWrenchRightClick}
 * ({@code :234-247}), so a bare right-click connects or disconnects and a sneaking one locks the direction. A sneak gate
 * here would pass that same flag to the routed call and turn the player's "connect" into a direction lock - measured in
 * game: a wire cutter plus shift-right-click on a pipe locks the flow instead of connecting it - while the
 * wrench-into-{@code MTECable.onWireCutterRightClick} direction only seemed to work because that method reads no sneak
 * state at all. The swap therefore runs on a bare right-click and leaves the key state to the called implementation,
 * which is what the stock branches do. A wrench then asks the target for
 * {@code onWireCutterRightClick}, a wire cutter asks for {@code onWrenchRightClick}; the side argument is
 * {@code GTUtility.determineWrenchingSide}, the same call the stock body makes ({@code :767}). A {@code true} answer means
 * the action happened, so the handler marks the tile dirty and claims the click; a {@code false} answer means the target
 * has no implementation for that side of the swap (e.g. a cable asked for its wrench behaviour), and the click is handed
 * back to GT's own path rather than forced - that fallback is what makes a cable still open its covers and a pipe still
 * cut its connections the stock way.</p>
 *
 * <p><b>Durability, once per successful action.</b> The stock branches differ here, and each swapped call keeps its own
 * branch's accounting:</p>
 * <ul>
 *     <li>{@code MTECable.onWireCutterRightClick} ({@code MTECable.java:396}) charges the tool itself
 *     ({@code damageOrDechargeItem(currentItem, 1, 500, player)}), and the stock wire cutter branch adds nothing on top
 *     ({@code BaseMetaPipeEntity.java:834-838} has no damage call - "logic handled internally"). A wrench routed into it
 *     therefore pays that same 1/500 and must not be charged again here.</li>
 *     <li>{@code MTEFluidPipe.onWrenchRightClick} ({@code :609-...}) and {@code MTEItemPipe.onWrenchRightClick}
 *     ({@code :234-247}) do not charge anything: neither file contains a {@code damageOrDechargeItem} call at all. The
 *     stock wrench branch charges after a {@code true} answer ({@code BaseMetaPipeEntity.java:790},
 *     {@code damageOrDechargeItem(tCurrentItem, 1, 1000, aPlayer)}), so the wire cutter routed into them is charged here
 *     with exactly that call and that amount.</li>
 * </ul>
 *
 * <p><b>Post-steps follow the branch that ran, not the tool in the hand.</b> The stock wire cutter branch plays
 * {@code GTCEU_OP_WIRECUTTER} on success ({@code BaseMetaPipeEntity.java:838}) and then calls {@code doEnetUpdate()}
 * unconditionally ({@code :840}, {@code BaseTileEntity.java:601-604}), while the wrench branch plays
 * {@code GTCEU_OP_WRENCH} ({@code :791}) and never touches the enet. A cancelled stock branch would otherwise connect or
 * disconnect a cable without telling the energy net - the tile state changes but the graph does not, which reads as
 * "connected, yet no power flows" until an unrelated event forces an update. So the routed wire cutter action pays the
 * wire cutter's post-steps and the routed wrench action pays the wrench's. The sound itself is raised through
 * {@code GTUtility.sendSoundToPlayers} ({@code GTUtility.java:2382-2391}), the static call the tile entity's own
 * {@code protected} wrapper ({@code CommonBaseMetaTileEntity.java:174-177}) delegates to, so strength and modulation
 * match and no {@code @Shadow} of an inherited member is needed.</p>
 *
 * <p><b>Both sides.</b> No client type is referenced, so this class is registered in the {@code mixins} array. The
 * server-side guard is the first condition precisely because the client half of {@code onRightclick}
 * ({@code :770-775}) has its own sneak behaviour that must stay untouched.</p>
 */
@Mixin(value = BaseMetaPipeEntity.class, remap = false)
public abstract class PeGtEngineerWrenchBridgeMixin {

    @Inject(
        method = "onRightclick(Lnet/minecraft/entity/player/EntityPlayer;Lnet/minecraftforge/common/util/ForgeDirection;FFF)Z",
        at = @At("HEAD"),
        cancellable = true,
        require = 1)
    private void pe$engineerSwapTool(EntityPlayer aPlayer, ForgeDirection side, float aX, float aY, float aZ,
        CallbackInfoReturnable<Boolean> cir) {
        if (aPlayer == null || aPlayer.worldObj == null || aPlayer.worldObj.isRemote) return;
        if (!EngineerMode.isEnabled(aPlayer)) return;
        final ItemStack held = aPlayer.inventory.getCurrentItem();
        if (held == null) return;
        final boolean wrench = GTUtility.isStackInList(held, GregTechAPI.sWrenchList);
        if (!wrench && !GTUtility.isStackInList(held, GregTechAPI.sWireCutterList)) return;
        final BaseMetaPipeEntity self = (BaseMetaPipeEntity) (Object) this;
        final IMetaTileEntity mte = self.getMetaTileEntity();
        if (!(mte instanceof MetaPipeEntity)) return;
        final MetaPipeEntity pipe = (MetaPipeEntity) mte;
        final ForgeDirection wrenchingSide = GTUtility.determineWrenchingSide(side, aX, aY, aZ);
        final boolean done = wrench
            ? pipe.onWireCutterRightClick(side, wrenchingSide, aPlayer, aX, aY, aZ, held)
            : pipe.onWrenchRightClick(side, wrenchingSide, aPlayer, aX, aY, aZ, held);
        if (!done) return;
        pipe.markDirty();
        if (wrench) {
            // BaseMetaPipeEntity.java:838,840 - success sound, then the enet update the wire cutter branch always makes.
            pe$sound(self, SoundResource.GTCEU_OP_WIRECUTTER);
            self.doEnetUpdate();
        } else {
            // BaseMetaPipeEntity.java:790-791 - the wrench branch's own charge and sound; it never touches the enet.
            GTModHandler.damageOrDechargeItem(held, 1, 1000, aPlayer);
            pe$sound(self, SoundResource.GTCEU_OP_WRENCH);
        }
        cir.setReturnValue(true);
    }

    /**
     * The stock sound call, as a static one: {@code GTUtility.java:2382-2391} is what the {@code protected} instance
     * method of the tile entity ({@code CommonBaseMetaTileEntity.java:174-177}) delegates to, with the same strength and
     * modulation, so the sound and its radius are identical - and the inherited member needs no {@code @Shadow}, which the
     * Mixin annotation processor cannot verify for a superclass member and reports as an unproven warning.
     */
    private static void pe$sound(BaseMetaPipeEntity tile, SoundResource sound) {
        GTUtility
            .sendSoundToPlayers(tile.getWorldObj(), sound, 1.0F, 1.0F, tile.xCoord + .5, tile.yCoord + .5, tile.zCoord + .5);
    }
}
