package moze_intel.projecte.events;

import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.GemCruiseInputPKT;
import moze_intel.projecte.network.packets.GemCruisePositionPKT;
import moze_intel.projecte.utils.GemCruise;
import moze_intel.projecte.utils.GemCruiseMotion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.MovementInput;

public final class GemCruiseClient {
    private GemCruiseClient() {}

    public static boolean travel(EntityPlayer player) {
        if (!(player instanceof EntityClientPlayerMP p) || p != Minecraft.getMinecraft().thePlayer) return false;
        if (!GemCruise.isActive(p)) {
            GemCruisePositionPKT.clear();
            return false;
        }
        GemCruisePositionPKT snapshot = GemCruisePositionPKT.latestFor(p.sendQueue, p);
        MovementInput input = p.movementInput;
        int keys = 0;
        if (input.moveForward > 0) keys |= GemCruiseMotion.FORWARD;
        if (input.moveForward < 0) keys |= GemCruiseMotion.BACK;
        if (input.moveStrafe > 0) keys |= GemCruiseMotion.LEFT;
        if (input.moveStrafe < 0) keys |= GemCruiseMotion.RIGHT;
        if (input.jump) keys |= GemCruiseMotion.UP;
        if (input.sneak && !moze_intel.projecte.utils.EngineerMode.shouldBlockSneakDescent(p)) keys |= GemCruiseMotion.DOWN;
        PacketHandler.sendToServer(new GemCruiseInputPKT(keys, p.dimension));
        // Vanilla pushOutOfBlocks and armor acceleration only change motion before travel.
        // Discard their impulses here; keep the player's free look and ordinary render interpolation.
        p.motionX = p.motionY = p.motionZ = 0;
        p.ySize = 0;
        p.onGround = false;
        p.fallDistance = 0;
        if (snapshot != null) {
            // A small display lag gives a missing sample somewhere to interpolate to.
            // Approach only along the authorized horizontal segment; sync feet height exactly.
            double dx = snapshot.x - p.posX, dz = snapshot.z - p.posZ;
            double distance = Math.hypot(dx, dz);
            double factor = distance > 4 * GemCruiseMotion.MAX_FORWARD_SPEED || distance < 0.01 ? 1.0 : 0.72;
            p.setPosition(p.posX + dx * factor, snapshot.feetY + p.yOffset, p.posZ + dz * factor);
        }
        return true;
    }
}
