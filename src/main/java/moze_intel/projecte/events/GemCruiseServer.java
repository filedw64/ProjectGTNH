package moze_intel.projecte.events;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent.PlayerLoggedOutEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.GemCruiseInputPKT;
import moze_intel.projecte.network.packets.GemCruisePositionPKT;
import moze_intel.projecte.utils.GemCruise;
import moze_intel.projecte.utils.GemCruiseMotion;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.DamageSource;
import net.minecraftforge.event.entity.living.LivingAttackEvent;

public final class GemCruiseServer {
    /** Implemented on NetHandlerPlayServer. Vanilla alone decides when an S08 is acknowledged. */
    public interface LocalTravel { boolean pe$applyCruiseInput(); }
    public interface TeleportState { boolean pe$cruisePositionConfirmed(); }

    private static final Map<EntityPlayerMP, GemCruiseInputPKT> INPUT = Collections.synchronizedMap(new WeakHashMap<EntityPlayerMP, GemCruiseInputPKT>());
    private static final Map<EntityPlayerMP, Flight> FLIGHTS = new WeakHashMap<EntityPlayerMP, Flight>();
    private static final class Flight {
        final GemCruiseMotion motion = new GemCruiseMotion();
        final int dimension;
        int keys, missed;
        Flight(int dimension) { this.dimension = dimension; }
    }

    public static void offer(EntityPlayerMP player, GemCruiseInputPKT sample) { INPUT.put(player, sample); }

    @SubscribeEvent
    public void serverTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        for (Object value : MinecraftServer.getServer().getConfigurationManager().playerEntityList) {
            EntityPlayerMP p = (EntityPlayerMP) value;
            GemCruiseInputPKT sample = INPUT.remove(p);
            tick(p, sample != null && sample.dimension == p.dimension ? sample.keys : -1);
        }
    }

    public static void tick(EntityPlayerMP p, int keys) {
        Flight f = FLIGHTS.get(p);
        if (f != null && f.dimension != p.dimension) { FLIGHTS.remove(p); f = null; }
        if (!GemCruise.isActive(p)) {
            if (f != null) finish(p, true);
            return;
        }
        if (!(p.playerNetServerHandler instanceof TeleportState handler) || !handler.pe$cruisePositionConfirmed()) return;
        if (f == null) {
            if (keys < 0) return;
            f = new Flight(p.dimension);
            FLIGHTS.put(p, f);
        }
        if (keys >= 0) { f.keys = keys; f.missed = 0; }
        else if (++f.missed >= 4) f.keys = 0;
        f.motion.step(p, f.keys);
        MinecraftServer.getServer().getConfigurationManager().updatePlayerPertinentChunks(p);
        PacketHandler.sendTo(new GemCruisePositionPKT(p), p);
    }

    public static boolean controls(EntityPlayerMP p) { return FLIGHTS.containsKey(p); }

    /** A command or dimension change starts a fresh flight at its destination after vanilla's ACK. */
    public static void forget(EntityPlayerMP p) { FLIGHTS.remove(p); INPUT.remove(p); }

    private static void finish(EntityPlayerMP p, boolean sync) {
        Flight f = FLIGHTS.remove(p);
        if (f == null || f.dimension != p.dimension || !p.isEntityAlive()) return;
        f.motion.exit(p);
        if (sync && p.playerNetServerHandler != null)
            p.playerNetServerHandler.setPlayerLocation(p.posX, p.posY, p.posZ, p.rotationYaw, p.rotationPitch);
    }

    @SubscribeEvent
    public void logout(PlayerLoggedOutEvent event) {
        if (event.player instanceof EntityPlayerMP p) { finish(p, false); INPUT.remove(p); }
    }

    @SubscribeEvent
    public void suffocation(LivingAttackEvent event) {
        if (event.source == DamageSource.inWall && event.entityLiving instanceof EntityPlayerMP p && controls(p)) {
            if (!GemCruise.isActive(p)) finish(p, true);
            event.setCanceled(true);
        }
    }
}
