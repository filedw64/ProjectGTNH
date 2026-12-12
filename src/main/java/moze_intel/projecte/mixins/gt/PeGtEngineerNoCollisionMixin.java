package moze_intel.projecte.mixins.ae2;

import java.util.List;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import gregtech.api.metatileentity.MetaPipeEntity;
import moze_intel.projecte.utils.EngineerMode;

/**
 * Engineer mode 2/3: an engineer-mode player walks through pipes instead of being stopped by them.
 *
 * <p><b>Why this host covers the whole pipe family.</b> {@code MetaPipeEntity.addCollisionBoxesToList}
 * ({@code MetaPipeEntity.java:737-747}) is the declaring class of the collision shape: {@code MTECable} (:59),
 * {@code MTEFluidPipe} (:73), {@code MTEItemPipe} (:35) and {@code MTEFrame} (:20) all extend
 * {@code MetaPipeEntity} and none of them overrides this method, so one injection covers cables, fluid pipes, item pipes
 * and frames. Both block entry points hand the real collider down: {@code BlockMachines.java:277-278} and
 * {@code BlockFrameBox.java:288-289} pass the {@code Entity} they were given, so the entity type is the world's own
 * collision query and not a synthesised stand-in.</p>
 *
 * <p><b>What is cancelled and what is not.</b> Only the query made by an engineer-mode {@code EntityPlayer} is cancelled,
 * and cancelling at {@code HEAD} leaves {@code outputAABB} untouched - no full block box ({@code :739-742}) and no
 * physical pipe box ({@code :745-746}). Every other entity (mobs, items, other players) and every player without the mode
 * runs the stock body unchanged.</p>
 *
 * <p><b>Both sides.</b> Collision is computed on the server for players and on the client for the local player, and this
 * class references no client type, so it is registered in the {@code mixins} array and is safe on a dedicated server.</p>
 */
@Mixin(value = MetaPipeEntity.class, remap = false)
public abstract class PeGtEngineerNoCollisionMixin {

    @Inject(
        method = "addCollisionBoxesToList(Lnet/minecraft/world/World;IIILnet/minecraft/util/AxisAlignedBB;Ljava/util/List;Lnet/minecraft/entity/Entity;)V",
        at = @At("HEAD"),
        cancellable = true,
        require = 1)
    private void pe$engineerNoCollision(World world, int x, int y, int z, AxisAlignedBB inputAABB,
        List<AxisAlignedBB> outputAABB, Entity collider, CallbackInfo ci) {
        if (!(collider instanceof EntityPlayer)) return;
        if (!EngineerMode.isEnabled((EntityPlayer) collider)) return;
        ci.cancel();
    }
}
