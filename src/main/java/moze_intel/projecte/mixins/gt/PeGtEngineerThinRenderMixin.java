package moze_intel.projecte.mixins.ae2;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.common.GTClient;
import moze_intel.projecte.utils.EngineerMode;

/**
 * Engineer mode 1/3: the held item hides pipes and covers, so GT renders them thin.
 *
 * <p><b>Why this exact method.</b> {@code GTClient.shouldHeldItemHideThings()} ({@code GTClient.java:655-668}) is the only
 * producer of the {@code hideThings} flag: the client tick reads its answer into {@code newHideValue} ({@code :489}) and
 * only when that differs from the stored flag does it set {@code hideThings} and {@code changeDetected = 5} ({@code :491-492}),
 * which is what schedules the texture update. Short-circuiting {@code shouldHideThings()} ({@code :636-638}) instead would
 * make every renderer see the new value while the tick never notices a change, so the pipe renders would keep their old
 * textures - the flag itself is the input here, not the output.</p>
 *
 * <p><b>Client only.</b> {@code GTClient} does not exist on a dedicated server, so this class is registered in the
 * {@code client} array of {@code mixins.ProjectE.json} and nowhere else.</p>
 *
 * <p><b>What an engineer-mode player gets.</b> With the mode on, the answer is {@code true} for exactly the same call the
 * client tick makes, so the mode reads as "holding a soldering iron" to GT: thin pipe and cover rendering, and the
 * {@code changeDetected} countdown fires when the mode is switched on or off. A player without the mode, and every player
 * who really holds a soldering iron, keeps the stock answer - the handler only ever raises {@code false} to {@code true}.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one
 * package the single loaded config ({@code mixins.ProjectE.json}, {@code package}) can reach - the same note as
 * {@code PeGtDrillerMixin}.</p>
 */
@Mixin(value = GTClient.class, remap = false)
public abstract class PeGtEngineerThinRenderMixin {

    @Inject(method = "shouldHeldItemHideThings()Z", at = @At("RETURN"), cancellable = true, require = 1)
    private static void pe$engineerHideThings(CallbackInfoReturnable<Boolean> cir) {
        final EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        if (player != null && EngineerMode.isEnabled(player)) cir.setReturnValue(true);
    }
}
