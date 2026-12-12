package moze_intel.projecte.integration.gt;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;
import net.minecraftforge.fluids.FluidStack;

import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;

/** One server-side snapshot. Page turns slice this same ordering until a refresh or reflow. */
final class PeNyarStock {
    static final int ROWS = 7;
    static final int NAME_CHARS = 96;
    final boolean fluids;
    private final List<Row> rows;

    static final class Row {
        final int id, damage;
        final String variant, name, translationKey;
        final long amount;

        Row(int id, int damage, String variant, String name, String translationKey, long amount) {
            this.translationKey = translationKey.length() <= NAME_CHARS ? translationKey : "";
            this.id = id;
            this.damage = damage;
            this.variant = variant;
            this.name = name.length() <= NAME_CHARS ? name : name.substring(0, NAME_CHARS - 1) + "…";
            this.amount = amount;
        }
    }

    PeNyarStock(boolean fluids, List<Row> rows) {
        this.fluids = fluids;
        this.rows = rows;
        rows.sort(Comparator.comparingInt((Row r) -> r.id).thenComparingInt(r -> r.damage).thenComparing(r -> r.variant));
    }

    static PeNyarStock read(PeNyarPool pool, boolean fluids) {
        List<Row> rows = new ArrayList<>();
        if (fluids) {
            for (IAEFluidStack entry : pool.pe$fluids()) {
                if (entry == null || entry.getStackSize() <= 0) continue;
                FluidStack s = entry.getFluidStack();
                if (s == null || s.getFluid() == null) continue;
                String name = s.getLocalizedName();
                rows.add(new Row(s.getFluidID(), 0, fingerprint(s.tag), name,
                    translation(s.getUnlocalizedName(), name), entry.getStackSize()));
            }
        } else {
            for (IAEItemStack entry : pool.pe$items()) {
                if (entry == null || entry.getStackSize() <= 0) continue;
                ItemStack s = entry.getItemStack();
                if (s == null || s.getItem() == null) continue;
                String name = s.getDisplayName();
                String key = s.hasDisplayName() ? "" : translation(s.getUnlocalizedName() + ".name", name);
                rows.add(new Row(Item.getIdFromItem(s.getItem()), s.getItemDamage(), fingerprint(s.getTagCompound()),
                    name, key, entry.getStackSize()));
            }
        }
        return new PeNyarStock(fluids, rows);
    }

    private static String translation(String key, String name) {
        return key != null && name.equals(StatCollector.translateToLocal(key)) ? key : "";
    }

    // The digest distinguishes NBT variants even for byte arrays, whose vanilla toString only contains their length.
    private static String fingerprint(NBTTagCompound tag) {
        if (tag == null) return "";
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            OutputStream sink = new OutputStream() {
                @Override public void write(int b) {}
                @Override public void write(byte[] bytes, int offset, int length) {}
            };
            CompressedStreamTools.write(tag, new DataOutputStream(new DigestOutputStream(sink, digest)));
            StringBuilder key = new StringBuilder(64);
            for (byte b : digest.digest()) {
                key.append(Character.forDigit((b >>> 4) & 15, 16));
                key.append(Character.forDigit(b & 15, 16));
            }
            return key.toString();
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    int pages() { return rows.isEmpty() ? 1 : (rows.size() - 1) / ROWS + 1; }

    Row[] page(int index) {
        if (index < 0 || index >= pages()) throw new IllegalArgumentException("page");
        int start = index * ROWS;
        return rows.subList(start, start + Math.min(ROWS, rows.size() - start)).toArray(new Row[0]);
    }
}
