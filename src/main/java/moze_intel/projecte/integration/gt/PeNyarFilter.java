package moze_intel.projecte.integration.gt;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.fluids.FluidStack;

import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;

/**
 * <b>一个频率的「回流白名单 + 每格留存余量」</b>：物品 9 格、流体 9 格，每格一个 {@code long} 余量（物品=个，流体=mB）。
 *
 * <p><b>它跟着池走，不跟着方块走。</b>本类没有 {@code markDirty}，也没有 world：写方是池（{@link PeNyarPool#pe$filter()}）
 * 与存档读取，写完之后由 {@link PeNyarNet#pe$touch()} 让存档知道该写盘。</p>
 *
 * <p><b>匹配只用「材料身份」。</b>物品 = 物品 + 损伤值 + NBT，两条都用原版 API 写出来
 * （{@link ItemStack#isItemEqual} 与 {@link ItemStack#areItemStackTagsEqual}），这就是
 * {@code PeWirelessFilter#pe$allowsItem} 所用的 {@code GTUtility.areStacksEqual} 那一个口径；流体只看
 * {@link FluidStack#getFluid()}，不看 NBT。<b>叠数不参与</b>：一格记的是"哪一种"，"留多少"由
 * {@link #pe$keepItem(int)} 回答。</p>
 *
 * <p><b>同一种材料占多格时取余量最大的那一格</b>（{@link #pe$flowOutItem}）。求和会把同一种材料的两格当成两份留存，
 * 而池里只有一份——那等于凭空格子凭空扣掉流量；取最大值只保证"每一格要求的留存都留够了"。</p>
 *
 * <p><b>存档形状</b>：{@code items}/{@code fluids} 两个 {@link NBTTagList}，每项一个 {@link NBTTagCompound}，
 * 记 {@code cell} + 材料（{@code ItemStack#writeToNBT} / {@code FluidStack#writeToNBT} 的复合格）+ {@code stackSize}
 * + {@code keep}；不写 {@code <CL>}，格号显式存，空档不占位。</p>
 */
public final class PeNyarFilter {

    /** 3x3，物品与流体各一页。 */
    public static final int PE_CELLS = 9;

    private static final String NBT_ITEMS = "items";
    private static final String NBT_FLUIDS = "fluids";
    private static final String NBT_CELL = "cell";
    private static final String NBT_ITEM = "item";
    private static final String NBT_FLUID = "fluid";
    private static final String NBT_STACK = "stackSize";
    private static final String NBT_KEEP = "keep";

    private final ItemStack[] pe$items = new ItemStack[PE_CELLS];
    private final FluidStack[] pe$fluids = new FluidStack[PE_CELLS];
    private final long[] pe$keepItems = new long[PE_CELLS];
    private final long[] pe$keepFluids = new long[PE_CELLS];

    // ---------------------------------------------------------------- 物品格

    /** 一格物品的副本，{@code null} = 空；越界也是 {@code null}。 */
    public ItemStack pe$item(int i) {
        if (i < 0 || i >= PE_CELLS || pe$items[i] == null) return null;
        return pe$items[i].copy();
    }

    /** 写一格物品（存副本，叠数原样保留）；{@code null} 或空叠清空这一格。 */
    public void pe$item(int i, ItemStack v) {
        if (i < 0 || i >= PE_CELLS) return;
        pe$items[i] = v == null || v.getItem() == null || v.stackSize <= 0 ? null : v.copy();
        PeNyarNet.pe$touch();
    }

    /** 这一格的留存余量（个）；越界答 0。 */
    public long pe$keepItem(int i) {
        return i < 0 || i >= PE_CELLS ? 0L : pe$keepItems[i];
    }

    /** 写一格的留存余量；负数夹到 0（"不留"是 0，不是负数）。 */
    public void pe$keepItem(int i, long v) {
        if (i < 0 || i >= PE_CELLS) return;
        pe$keepItems[i] = v < 0L ? 0L : v;
        PeNyarNet.pe$touch();
    }

    // ---------------------------------------------------------------- 流体格

    /** 一格流体的副本，{@code null} = 空；越界也是 {@code null}。 */
    public FluidStack pe$fluid(int i) {
        if (i < 0 || i >= PE_CELLS || pe$fluids[i] == null) return null;
        return pe$fluids[i].copy();
    }

    /** 写一格流体（看的是流体类型，量只是标记载体）；{@code null} 或空叠清空这一格。 */
    public void pe$fluid(int i, FluidStack v) {
        if (i < 0 || i >= PE_CELLS) return;
        pe$fluids[i] = v == null || v.getFluid() == null || v.amount <= 0 ? null : v.copy();
        PeNyarNet.pe$touch();
    }

    /** 这一格的留存余量（mB）；越界答 0。 */
    public long pe$keepFluid(int i) {
        return i < 0 || i >= PE_CELLS ? 0L : pe$keepFluids[i];
    }

    /** 写一格的留存余量（mB）；负数夹到 0。 */
    public void pe$keepFluid(int i, long v) {
        if (i < 0 || i >= PE_CELLS) return;
        pe$keepFluids[i] = v < 0L ? 0L : v;
        PeNyarNet.pe$touch();
    }

    // ---------------------------------------------------------------- 回流额度

    /**
     * 池内该材料现有 {@code poolAmount} 个时，允许多少个回流主网。
     *
     * <p>白名单未命中（{@code -1}）或 {@code poolAmount <= keep} 时答 0：留存量是下限，不是"可流出量"。</p>
     */
    public long pe$flowOutItem(IAEItemStack s, long poolAmount) {
        return pe$flowOut(poolAmount, pe$keepOfItem(s == null ? null : s.getItemStack()));
    }

    /** 同 {@link #pe$flowOutItem}，单位 mB，只看流体类型。 */
    public long pe$flowOutFluid(IAEFluidStack s, long poolAmount) {
        return pe$flowOut(poolAmount, pe$keepOfFluid(s == null ? null : s.getFluidStack()));
    }

    private static long pe$flowOut(long poolAmount, long keep) {
        if (keep < 0L || poolAmount <= keep) return 0L;
        return poolAmount - keep;
    }

    /** 该物品的留存余量，{@code -1} = 白名单没列过；同材料多格取最大。 */
    long pe$keepOfItem(ItemStack stack) {
        if (stack == null) return -1L;
        long keep = -1L;
        for (int i = 0; i < PE_CELLS; i++) {
            if (pe$sameItem(pe$items[i], stack) && pe$keepItems[i] > keep) keep = pe$keepItems[i];
        }
        return keep;
    }

    /** 该流体的留存余量，{@code -1} = 白名单没列过；同流体多格取最大。 */
    long pe$keepOfFluid(FluidStack stack) {
        if (stack == null || stack.getFluid() == null) return -1L;
        long keep = -1L;
        for (int i = 0; i < PE_CELLS; i++) {
            if (pe$fluids[i] != null && pe$fluids[i].getFluid() == stack.getFluid() && pe$keepFluids[i] > keep) {
                keep = pe$keepFluids[i];
            }
        }
        return keep;
    }

    /** 物品身份：物品 + 损伤值 + NBT，叠数不参与。 */
    private static boolean pe$sameItem(ItemStack listed, ItemStack stack) {
        if (listed == null || stack == null || listed.getItem() == null || stack.getItem() == null) return false;
        return listed.getItem() == stack.getItem() && listed.getItemDamage() == stack.getItemDamage()
            && ItemStack.areItemStackTagsEqual(listed, stack);
    }

    /** 18 格全空且余量全 0：池据此跳过写盘，空池不占存档。 */
    boolean pe$isBlank() {
        for (int i = 0; i < PE_CELLS; i++) {
            if (pe$items[i] != null || pe$fluids[i] != null) return false;
            if (pe$keepItems[i] != 0L || pe$keepFluids[i] != 0L) return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- 存档

    public void pe$writeNBT(NBTTagCompound tag) {
        NBTTagList items = new NBTTagList();
        for (int i = 0; i < PE_CELLS; i++) {
            final ItemStack stack = pe$items[i];
            if (stack == null && pe$keepItems[i] == 0L) continue;
            NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger(NBT_CELL, i);
            if (stack != null) {
                NBTTagCompound material = new NBTTagCompound();
                stack.writeToNBT(material);
                entry.setTag(NBT_ITEM, material);
                entry.setLong(NBT_STACK, stack.stackSize);
            }
            entry.setLong(NBT_KEEP, pe$keepItems[i]);
            items.appendTag(entry);
        }
        tag.setTag(NBT_ITEMS, items);

        NBTTagList fluids = new NBTTagList();
        for (int i = 0; i < PE_CELLS; i++) {
            final FluidStack stack = pe$fluids[i];
            if (stack == null && pe$keepFluids[i] == 0L) continue;
            NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger(NBT_CELL, i);
            if (stack != null) {
                NBTTagCompound material = new NBTTagCompound();
                stack.writeToNBT(material);
                entry.setTag(NBT_FLUID, material);
                entry.setLong(NBT_STACK, stack.amount);
            }
            entry.setLong(NBT_KEEP, pe$keepFluids[i]);
            fluids.appendTag(entry);
        }
        tag.setTag(NBT_FLUIDS, fluids);
    }

    /** 读档先清空 18 格：存档是唯一真相，读进来的是它写了什么，不是它没写什么的残留。 */
    public void pe$readNBT(NBTTagCompound tag) {
        for (int i = 0; i < PE_CELLS; i++) {
            pe$items[i] = null;
            pe$fluids[i] = null;
            pe$keepItems[i] = 0L;
            pe$keepFluids[i] = 0L;
        }

        NBTTagList items = tag.getTagList(NBT_ITEMS, Constants.NBT.TAG_COMPOUND);
        for (int index = 0; index < items.tagCount(); index++) {
            NBTTagCompound entry = items.getCompoundTagAt(index);
            final int cell = entry.getInteger(NBT_CELL);
            if (cell < 0 || cell >= PE_CELLS) continue;
            pe$keepItems[cell] = pe$nonNegative(entry.getLong(NBT_KEEP));
            if (!entry.hasKey(NBT_ITEM)) continue;
            ItemStack stack = ItemStack.loadItemStackFromNBT(entry.getCompoundTag(NBT_ITEM));
            if (stack == null || stack.getItem() == null) continue;
            pe$items[cell] = stack;
        }

        NBTTagList fluids = tag.getTagList(NBT_FLUIDS, Constants.NBT.TAG_COMPOUND);
        for (int index = 0; index < fluids.tagCount(); index++) {
            NBTTagCompound entry = fluids.getCompoundTagAt(index);
            final int cell = entry.getInteger(NBT_CELL);
            if (cell < 0 || cell >= PE_CELLS) continue;
            pe$keepFluids[cell] = pe$nonNegative(entry.getLong(NBT_KEEP));
            if (!entry.hasKey(NBT_FLUID)) continue;
            FluidStack stack = FluidStack.loadFluidStackFromNBT(entry.getCompoundTag(NBT_FLUID));
            if (stack == null || stack.getFluid() == null) continue;
            pe$fluids[cell] = stack;
        }
    }

    private static long pe$nonNegative(long value) {
        return value < 0L ? 0L : value;
    }
}
