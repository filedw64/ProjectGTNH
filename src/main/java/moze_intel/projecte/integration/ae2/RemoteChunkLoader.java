package moze_intel.projecte.integration.ae2;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import moze_intel.projecte.PECore;
import moze_intel.projecte.utils.PELogger;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.ForgeChunkManager;
import net.minecraftforge.common.ForgeChunkManager.Ticket;
import net.minecraftforge.common.ForgeChunkManager.Type;

/**
 * Forge chunk tickets for bound wireless targets. Nothing is forced unless the {@code chunkLoading} switch is on.
 * Tickets are owned per access block and persisted in ticket NBT, so the feature survives a server restart.
 */
public final class RemoteChunkLoader implements ForgeChunkManager.LoadingCallback {
    private static final String NBT_OWNER = "peOwner";
    private static final String NBT_CHUNKS = "peChunks";
    private static final RemoteChunkLoader INSTANCE = new RemoteChunkLoader();
    private static final Map<Integer, Dimension> DIMENSIONS = new LinkedHashMap<>();

    private static Object mod;
    private static boolean limitWarned;
    private static boolean disabled;

    private RemoteChunkLoader() {}

    /** Registers the loading callback; ForgeChunkManager refuses requestTicket() without one. */
    public static void register(Object mod) {
        RemoteChunkLoader.mod = mod;
        ForgeChunkManager.setForcedChunkLoadingCallback(mod, INSTANCE);
    }

    public static long key(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) ^ (chunkZ & 0xFFFFFFFFL);
    }

    /** Replaces every chunk held for this access block; dimensions missing from the map are released. */
    public static void sync(String owner, Map<Integer, List<Long>> wanted) {
        if (owner == null || wanted == null || mod == null) return;
        if (!RemoteConfig.chunkLoading()) {
            if (!disabled) releaseAll();
            return;
        }
        disabled = false;
        Set<Integer> dimensions = new LinkedHashSet<>(DIMENSIONS.keySet());
        dimensions.addAll(wanted.keySet());
        for (Integer id : dimensions) {
            List<Long> chunks = wanted.get(id);
            Dimension dimension = DIMENSIONS.get(id);
            if (dimension != null && dimension.owners.get(owner) == null && chunks == null) continue;
            World world = DimensionManager.getWorld(id);
            if (world == null) continue; // dimension unloaded: its tickets travel with the world save
            if (dimension == null) {
                dimension = new Dimension(id);
                DIMENSIONS.put(id, dimension);
            }
            dimension.world = world;
            Owner record = dimension.owners.get(owner);
            if (record == null) {
                record = new Owner();
                dimension.owners.put(owner, record);
            }
            reconcile(dimension, owner, record, chunks == null ? Collections.<Long>emptySet() : new LinkedHashSet<>(chunks));
        }
    }

    /** Drops everything this access block held, e.g. once it is broken. */
    public static void release(String owner) {
        if (owner == null) return;
        for (Dimension dimension : DIMENSIONS.values()) {
            Owner record = dimension.owners.remove(owner);
            if (record != null) release(record);
        }
    }

    @Override
    public void ticketsLoaded(List<Ticket> tickets, World world) {
        if (tickets == null || world == null) return;
        if (!RemoteConfig.chunkLoading()) {
            for (Ticket ticket : tickets) ForgeChunkManager.releaseTicket(ticket);
            DIMENSIONS.clear();
            disabled = true;
            return;
        }
        disabled = false;
        Dimension dimension = DIMENSIONS.get(world.provider.dimensionId);
        if (dimension == null) {
            dimension = new Dimension(world.provider.dimensionId);
            DIMENSIONS.put(dimension.id, dimension);
        }
        dimension.world = world;
        for (Ticket ticket : tickets) {
            NBTTagCompound data = ticket.getModData();
            String owner = data.getString(NBT_OWNER);
            int[] packed = data.getIntArray(NBT_CHUNKS);
            if (owner.isEmpty() || packed.length < 2) {
                ForgeChunkManager.releaseTicket(ticket);
                continue;
            }
            Owner record = dimension.owners.get(owner);
            if (record == null) {
                record = new Owner();
                dimension.owners.put(owner, record);
            }
            record.tickets.add(ticket);
            record.used.put(ticket, 0);
            for (int i = 0; i + 1 < packed.length; i += 2) {
                ForgeChunkManager.forceChunk(ticket, new ChunkCoordIntPair(packed[i], packed[i + 1]));
                record.chunks.put(key(packed[i], packed[i + 1]), ticket);
                record.used.put(ticket, record.used.get(ticket) + 1);
            }
        }
    }

    private static void reconcile(Dimension dimension, String owner, Owner record, Set<Long> wanted) {
        for (Iterator<Map.Entry<Long, Ticket>> iterator = record.chunks.entrySet().iterator(); iterator.hasNext(); ) {
            Map.Entry<Long, Ticket> held = iterator.next();
            if (wanted.contains(held.getKey())) continue;
            Ticket ticket = held.getValue();
            ForgeChunkManager.unforceChunk(ticket, pair(held.getKey()));
            Integer used = record.used.get(ticket);
            record.used.put(ticket, used == null ? 0 : Math.max(0, used - 1));
            iterator.remove();
        }
        for (Long chunk : wanted) {
            if (record.chunks.containsKey(chunk)) continue;
            Ticket ticket = ticketWithRoom(dimension, record);
            if (ticket == null) break;
            ForgeChunkManager.forceChunk(ticket, pair(chunk));
            record.chunks.put(chunk, ticket);
            record.used.put(ticket, record.used.get(ticket) + 1);
        }
        for (Iterator<Ticket> iterator = record.tickets.iterator(); iterator.hasNext(); ) {
            Ticket ticket = iterator.next();
            Integer used = record.used.get(ticket);
            if (used != null && used > 0) continue;
            iterator.remove();
            record.used.remove(ticket);
            ForgeChunkManager.releaseTicket(ticket);
        }
        persist(owner, record);
    }

    private static Ticket ticketWithRoom(Dimension dimension, Owner record) {
        int depth = Math.max(1, ForgeChunkManager.getMaxChunkDepthFor(PECore.MODID));
        for (Ticket ticket : record.tickets) {
            Integer used = record.used.get(ticket);
            if (used == null || used < depth) return ticket;
        }
        Ticket ticket = ForgeChunkManager.requestTicket(mod, dimension.world, Type.NORMAL);
        if (ticket == null) {
            if (!limitWarned) {
                limitWarned = true;
                PELogger.logWarn("Wireless chunk loading reached the Forge ticket limit; the rest of the targets stay unloaded.");
            }
            return null;
        }
        record.tickets.add(ticket);
        record.used.put(ticket, 0);
        return ticket;
    }

    private static void persist(String owner, Owner record) {
        for (Ticket ticket : record.tickets) {
            List<Long> chunks = new ArrayList<>();
            for (Map.Entry<Long, Ticket> held : record.chunks.entrySet()) {
                if (held.getValue() == ticket) chunks.add(held.getKey());
            }
            NBTTagCompound data = ticket.getModData();
            data.setString(NBT_OWNER, owner);
            int[] packed = new int[chunks.size() * 2];
            for (int i = 0; i < chunks.size(); i++) {
                long chunk = chunks.get(i);
                packed[i * 2] = (int) (chunk >>> 32);
                packed[i * 2 + 1] = (int) chunk;
            }
            data.setIntArray(NBT_CHUNKS, packed);
        }
    }

    private static ChunkCoordIntPair pair(long chunk) {
        return new ChunkCoordIntPair((int) (chunk >>> 32), (int) chunk);
    }

    private static void releaseAll() {
        disabled = true;
        for (Dimension dimension : DIMENSIONS.values()) {
            for (Owner record : dimension.owners.values()) release(record);
        }
        DIMENSIONS.clear();
    }

    private static void release(Owner record) {
        for (Ticket ticket : record.tickets) ForgeChunkManager.releaseTicket(ticket);
        record.tickets.clear();
        record.chunks.clear();
        record.used.clear();
    }

    private static final class Dimension {
        final int id;
        final Map<String, Owner> owners = new LinkedHashMap<>();
        World world;

        Dimension(int id) {
            this.id = id;
        }
    }

    private static final class Owner {
        final List<Ticket> tickets = new ArrayList<>();
        final Map<Long, Ticket> chunks = new LinkedHashMap<>();
        final Map<Ticket, Integer> used = new LinkedHashMap<>();
    }
}
