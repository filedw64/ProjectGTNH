package moze_intel.projecte.utils;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;

/** One server-owned flight in one dimension. Coordinates here use the player's posY. */
public final class GemCruiseMotion {
    public static final int FORWARD = 1, BACK = 2, LEFT = 4, RIGHT = 8, UP = 16, DOWN = 32;
    public static final double MAX_FORWARD_SPEED = 952.0D / 20.0D;
    private static final double MANEUVER_SPEED = 1.5D;
    private double vx, vz, vy;
    private boolean anchored;
    private double safeX, safeY, safeZ;

    public void step(EntityPlayer p, int keys) {
        boolean clear = fits(p, p.boundingBox);
        if (clear) remember(p);
        if (!anchored) {
            // Reconnect, changed terrain, or a teleport inside a block: establish a real exit first.
            if (!recoverColumn(p)) return;
            remember(p);
            clear = true;
        }

        int forward = axis(keys, FORWARD, BACK), left = axis(keys, LEFT, RIGHT);
        double yaw = Math.toRadians(p.rotationYaw);
        double speed = Math.hypot(vx, vz);
        double limit = forward > 0 ? MAX_FORWARD_SPEED : MANEUVER_SPEED;
        double scale = limit / Math.max(1, Math.hypot(forward, left));
        double tx = (left * Math.cos(yaw) - forward * Math.sin(yaw)) * scale;
        double tz = (forward * Math.cos(yaw) + left * Math.sin(yaw)) * scale;
        if (forward > 0) {
            // Bound the change of the entire velocity vector, including when steering diagonally.
            double delta = Math.hypot(tx - vx, tz - vz);
            double acceleration = Math.min(1.8, 0.54 + 0.08 * speed);
            double fraction = delta <= acceleration ? 1 : acceleration / delta;
            vx += (tx - vx) * fraction;
            vz += (tz - vz) * fraction;
        } else {
            // On release/reverse, shed cruise momentum immediately and finish braking smoothly.
            double response = forward == 0 && left == 0 ? 0.42 : 0.18;
            if (speed > MANEUVER_SPEED) {
                vx *= MANEUVER_SPEED / speed;
                vz *= MANEUVER_SPEED / speed;
            }
            vx = approach(vx, tx, response);
            vz = approach(vz, tz, response);
        }
        vy = approach(vy, axis(keys, UP, DOWN) * 0.48, 0.4);

        AxisAlignedBB dest = p.boundingBox.getOffsetBoundingBox(vx, 0, vz);
        if (!loaded(p, p.boundingBox.addCoord(vx, 0, vz)) || Math.abs(dest.minX) >= 29999999
                || Math.abs(dest.minZ) >= 29999999) {
            vx = vz = 0;
            dest = p.boundingBox;
        }
        // Follow a horizontal segment, then a vertical segment. Intersecting blocks cannot
        // constrain calculateYOffset from within, so lock altitude until the body is clear.
        if (!clear || !fits(p, dest)) vy = 0;
        if (vy != 0) {
            for (Object box : p.worldObj.getCollidingBoundingBoxes(p, dest.addCoord(0, vy, 0)))
                vy = ((AxisAlignedBB) box).calculateYOffset(dest, vy);
        }
        p.setPosition(p.posX + vx, p.posY + vy, p.posZ + vz);
        p.onGround = false;
        p.fallDistance = 0;
        if (fits(p, p.boundingBox)) remember(p);
    }

    private static int axis(int keys, int plus, int minus) {
        return ((keys & plus) != 0 ? 1 : 0) - ((keys & minus) != 0 ? 1 : 0);
    }

    private static double approach(double now, double target, double fraction) {
        double next = now + (target - now) * fraction;
        return Math.abs(next - target) < 0.003 ? target : next;
    }

    private static boolean loaded(EntityPlayer p, AxisAlignedBB box) {
        return p.worldObj.checkChunksExist(MathHelper.floor_double(box.minX), 0, MathHelper.floor_double(box.minZ),
                MathHelper.floor_double(box.maxX), 0, MathHelper.floor_double(box.maxZ));
    }

    private static boolean fits(EntityPlayer p, AxisAlignedBB box) {
        return loaded(p, box) && p.worldObj.getCollidingBoundingBoxes(p, box).isEmpty();
    }

    private void remember(EntityPlayer p) {
        safeX = p.posX;
        safeY = p.posY;
        safeZ = p.posZ;
        anchored = true;
    }

    private boolean placeIfClear(EntityPlayer p, double x, double y, double z) {
        if (!fits(p, p.boundingBox.getOffsetBoundingBox(x - p.posX, y - p.posY, z - p.posZ))) return false;
        p.setPosition(x, y, z);
        return true;
    }

    private boolean recoverColumn(EntityPlayer p) {
        // Recenter over one loaded column even at a chunk edge with an unloaded neighbour.
        double x = Math.floor(p.posX) + 0.5, z = Math.floor(p.posZ) + 0.5;
        double offset = p.posY - p.boundingBox.minY;
        int bottom = Math.max(0, MathHelper.floor_double(p.boundingBox.minY));
        int top = Math.max(bottom, p.worldObj.getHeight()) + 2;
        for (int y = bottom; y <= top; y++) {
            if (placeIfClear(p, x, y + offset, z)) return true;
        }
        return false;
    }

    public void exit(EntityPlayer p) {
        if (!fits(p, p.boundingBox) && (!anchored || !placeIfClear(p, safeX, safeY, safeZ))) recoverColumn(p);
        anchored = false;
        vx = vy = vz = 0;
        p.motionX = p.motionY = p.motionZ = 0;
        p.fallDistance = 0;
    }
}
