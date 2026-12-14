package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.WorldSavedData;
import net.minecraft.world.WorldServer;
import net.minecraft.world.storage.MapStorage;
import net.minecraftforge.common.util.Constants;

/**
 * The two bee nests' populations, kept in the save file rather than in the block (D1).
 *
 * <p><b>Why it is not block NBT.</b> A nest is rewritten every second - a growth draw, sometimes a rate, always the comb
 * payout - and a block's own tag is only flushed when its chunk is saved or the block is broken. A population that lives
 * in the save means the number a player sees after a reload is the number the nest had, and it also means the block can be
 * a plain hatch with no chunk-level state to lose.</p>
 *
 * <p><b>One row per species, three rows per block (D10, A7).</b> Rows are append-only in the order they arrived, and the
 * third slot is a hard limit: a fourth species is refused rather than queued, while a species already listed accumulates.
 * {@link #pe$removeSpecies} takes a row out and drops the whole key when its last row goes, which is also what
 * {@link #pe$delete} does for the block itself when it is broken - a save must not accumulate coordinates of nests that no
 * longer exist.</p>
 *
 * <p><b>Keyed by dimension and position, on one global store (A8).</b> The key is {@code "dim:x,y,z"}; it is written to
 * disk verbatim, so a reload restores exactly the keys that were saved and nothing has to be re-derived. The storage is
 * the world's global {@link MapStorage} - the one instance every {@link WorldServer} shares, reached through
 * {@code worldServers[0]} exactly as {@code MercurialClipboard} does - because a per-dimension store would give the same
 * block two populations depending on which dimension loaded first.</p>
 *
 * <p><b>Rows are row values, not references.</b> {@link #pe$rows} answers a formatted snapshot ({@code "uid|male|female|frozen"},
 * a fixed {@link #PE_ROWS} length, absent rows as {@code null}) so a caller cannot hold a row and mutate the save behind
 * this class's back: every write here goes through a method that marks the data dirty.</p>
 *
 * <p><b>Why the two writers beyond section 4.</b> The frozen flag (A6) and the per-second rate write-back have no other
 * route into the store: {@link #pe$deposit} accumulates and never overwrites a rate, and a nest that has just stepped its
 * rates would otherwise have to deposit a delta it does not have. {@link #pe$setRates} and {@link #pe$setFrozen} are the
 * pair that makes the frozen switch and the growth draw expressible at all.</p>
 */
public class PeBeeWorldData extends WorldSavedData {

    /** The name the save file and the {@link MapStorage} key this record under. */
    public static final String PE_NAME = "projecte_bee_nests";

    /** How many species one block holds; the panel's three rows and the hard limit of D10. */
    public static final int PE_ROWS = 3;

    private static final String PE_TAG_BLOCKS = "peBlocks";
    private static final String PE_TAG_KEY = "peKey";
    private static final String PE_TAG_ROWS = "peRows";
    private static final String PE_TAG_SPECIES = "peSpecies";
    private static final String PE_TAG_MALE = "peMale";
    private static final String PE_TAG_FEMALE = "peFemale";
    private static final String PE_TAG_FROZEN = "peFrozen";

    private final Map<String, List<Row>> pe$nests = new LinkedHashMap<>();
    private long pe$mutations;

    // 1.7.10's MapStorage instantiates the record reflectively through the (String) constructor; the no-argument one is
    // for a direct new in a test.
    public PeBeeWorldData() {
        this(PE_NAME);
    }

    public PeBeeWorldData(String name) {
        super(name);
    }

    /**
     * The save's population record, loaded on first use.
     *
     * <p>The argument is only asked whether there is a world at all: the record is global (A8), so the storage of
     * {@code worldServers[0]} is taken even when another dimension calls, and {@code null} means "no server yet" rather
     * than "nothing recorded".</p>
     */
    public static PeBeeWorldData pe$get(WorldServer world) {
        if (world == null) return null;
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null || server.worldServers.length == 0) return null;

        // Every WorldServer shares this one MapStorage; taking the overworld's copy is the idiom MercurialClipboard
        // already relies on (MercurialClipboard.java:63-64).
        MapStorage storage = server.worldServers[0].mapStorage;
        if (storage == null) return null;
        PeBeeWorldData data = (PeBeeWorldData) storage.loadData(PeBeeWorldData.class, PE_NAME);
        if (data == null) {
            data = new PeBeeWorldData(PE_NAME);
            storage.setData(PE_NAME, data);
        }
        return data;
    }

    /**
     * The block's rows as {@code "uid|male|female|frozen"}, always {@link #PE_ROWS} long, with {@code null} where the
     * block holds nothing.
     */
    public String[] pe$rows(int dim, int x, int y, int z) {
        String[] snapshot = new String[PE_ROWS];
        List<Row> rows = pe$nests.get(pe$key(dim, x, y, z));
        if (rows == null) return snapshot;
        for (int index = 0; index < rows.size() && index < PE_ROWS; index++) {
            Row row = rows.get(index);
            snapshot[index] = row.species + "|" + row.male + "|" + row.female + "|" + row.frozen;
        }
        return snapshot;
    }

    /**
     * Adds population to a species, creating its row when there is one free (A2, A7).
     *
     * @return {@code false} when the block already holds {@link #PE_ROWS} species and this one is not among them; a
     *         species already listed always accumulates, and saturates instead of overflowing.
     */
    public boolean pe$deposit(int dim, int x, int y, int z, String speciesUid, long male, long female) {
        if (speciesUid == null || speciesUid.isEmpty()) return false;
        String key = pe$key(dim, x, y, z);
        List<Row> rows = pe$nests.get(key);
        Row existing = pe$row(rows, speciesUid);
        if (existing != null) {
            existing.male = pe$addSat(existing.male, male);
            existing.female = pe$addSat(existing.female, female);
            markDirty();
            return true;
        }
        if (rows == null) {
            rows = new ArrayList<>(PE_ROWS);
            pe$nests.put(key, rows);
        }
        if (rows.size() >= PE_ROWS) return false;

        Row row = new Row();
        row.species = speciesUid;
        row.male = pe$clamp(male);
        row.female = pe$clamp(female);
        rows.add(row);
        markDirty();
        return true;
    }

    /** Removes one species from a block, dropping the block's record once its last row goes. */
    public void pe$removeSpecies(int dim, int x, int y, int z, String speciesUid) {
        String key = pe$key(dim, x, y, z);
        List<Row> rows = pe$nests.get(key);
        Row row = pe$row(rows, speciesUid);
        if (row == null) return;
        rows.remove(row);
        if (rows.isEmpty()) {
            pe$nests.remove(key);
        }
        markDirty();
    }

    /** Forgets a block entirely; the nest is gone, so its coordinates must not keep a row alive (D10). */
    public void pe$delete(int dim, int x, int y, int z) {
        if (pe$nests.remove(pe$key(dim, x, y, z)) != null) {
            markDirty();
        }
    }

    /** Overwrites one row's rates, which is how a growth draw lands back in the save. A missing row is not created. */
    public void pe$setRates(int dim, int x, int y, int z, String speciesUid, long male, long female) {
        Row row = pe$row(pe$nests.get(pe$key(dim, x, y, z)), speciesUid);
        if (row == null) return;
        long nextMale = pe$clamp(male);
        long nextFemale = pe$clamp(female);
        if (row.male == nextMale && row.female == nextFemale) return;
        row.male = nextMale;
        row.female = nextFemale;
        markDirty();
    }

    /** Sets or clears the frozen switch of one row (A6). A missing row is not created. */
    public void pe$setFrozen(int dim, int x, int y, int z, String speciesUid, boolean frozen) {
        Row row = pe$row(pe$nests.get(pe$key(dim, x, y, z)), speciesUid);
        if (row == null || row.frozen == frozen) return;
        row.frozen = frozen;
        markDirty();
    }

    /**
     * Announces every write to the save system, and counts the announcement.
     *
     * <p>The counter is what makes "this record actually told the save system" observable: a nest that only changed its
     * own map would look correct until the next reload, which is the one failure mode D1 chose external storage to
     * avoid. Reading the inherited flag instead would have to name an accessor this Minecraft version does not spell the
     * way a newer one does, so the count is taken on the call the save system itself relies on.</p>
     */
    @Override
    public void markDirty() {
        pe$mutations++;
        super.markDirty();
    }

    /** How many mutations this record has announced since it was created or loaded. */
    public long pe$mutations() {
        return pe$mutations;
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        NBTTagList blocks = new NBTTagList();
        for (Map.Entry<String, List<Row>> entry : pe$nests.entrySet()) {
            if (entry.getValue().isEmpty()) continue;

            NBTTagCompound blockTag = new NBTTagCompound();
            blockTag.setString(PE_TAG_KEY, entry.getKey());
            NBTTagList rows = new NBTTagList();
            for (Row row : entry.getValue()) {
                NBTTagCompound rowTag = new NBTTagCompound();
                rowTag.setString(PE_TAG_SPECIES, row.species);
                rowTag.setLong(PE_TAG_MALE, row.male);
                rowTag.setLong(PE_TAG_FEMALE, row.female);
                rowTag.setBoolean(PE_TAG_FROZEN, row.frozen);
                rows.appendTag(rowTag);
            }
            blockTag.setTag(PE_TAG_ROWS, rows);
            blocks.appendTag(blockTag);
        }
        tag.setTag(PE_TAG_BLOCKS, blocks);
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        pe$nests.clear();
        NBTTagList blocks = tag.getTagList(PE_TAG_BLOCKS, Constants.NBT.TAG_COMPOUND);
        for (int index = 0; index < blocks.tagCount(); index++) {
            NBTTagCompound blockTag = blocks.getCompoundTagAt(index);
            String key = blockTag.getString(PE_TAG_KEY);
            if (key == null || key.isEmpty()) continue;

            NBTTagList rows = blockTag.getTagList(PE_TAG_ROWS, Constants.NBT.TAG_COMPOUND);
            List<Row> restored = new ArrayList<>(PE_ROWS);
            for (int rowIndex = 0; rowIndex < rows.tagCount() && restored.size() < PE_ROWS; rowIndex++) {
                NBTTagCompound rowTag = rows.getCompoundTagAt(rowIndex);
                String species = rowTag.getString(PE_TAG_SPECIES);
                // A row with no species cannot be paid to anyone, and the panel cannot show it; drop just that row.
                if (species == null || species.isEmpty()) continue;

                Row row = new Row();
                row.species = species;
                row.male = pe$clamp(rowTag.getLong(PE_TAG_MALE));
                row.female = pe$clamp(rowTag.getLong(PE_TAG_FEMALE));
                row.frozen = rowTag.getBoolean(PE_TAG_FROZEN);
                restored.add(row);
            }
            if (!restored.isEmpty()) {
                pe$nests.put(key, restored);
            }
        }
    }

    private static Row pe$row(List<Row> rows, String speciesUid) {
        if (rows == null || speciesUid == null) return null;
        for (Row row : rows) {
            if (speciesUid.equals(row.species)) return row;
        }
        return null;
    }

    private static String pe$key(int dim, int x, int y, int z) {
        return dim + ":" + x + "," + y + "," + z;
    }

    /**
     * Adds two counts without ever wrapping, which is what {@link #pe$deposit}'s javadoc promises.
     *
     * <p>Both sides are clamped first, so the sum of two non-negative {@code long}s can only overflow into the negative
     * half of the range - the same test {@code PeBeeSwarm#pe$addSat} uses ({@code PeBeeSwarm.java:133-136}) - and that
     * case answers {@link Long#MAX_VALUE}. Clamping the sum instead turns a row at {@link Long#MAX_VALUE} that receives
     * one more drone into a negative number and then into zero: the largest population in the save would be destroyed by
     * the deposit that was supposed to grow it, and the row would still be alive and pay nothing.</p>
     */
    private static long pe$addSat(long left, long right) {
        long sum = pe$clamp(left) + pe$clamp(right);
        return sum < 0L ? Long.MAX_VALUE : sum;
    }

    private static long pe$clamp(long value) {
        return value < 0L ? 0L : value;
    }

    /** One species of one block: the stored row, exactly as it is written to disk. */
    private static final class Row {
        String species;
        long male;
        long female;
        boolean frozen;
    }
}
