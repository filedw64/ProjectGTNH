package moze_intel.projecte.integration.gt;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

/**
 * 角色 63 的那一格耗材槽：<b>一个只有 1 格的 {@link IInventory}，读写都转给方块自己</b>
 * （{@link MTEHatchProjectEBase#pe$oilFieldFuel()} / {@link MTEHatchProjectEBase#pe$setOilFieldFuel(ItemStack)}）。
 *
 * <p><b>为什么不直接用 {@code mInventory}。</b>那个数组是 GT 的仓室库存：宿主机把它当输入/输出面遍历，漏斗与 ME
 * 导入导出都够得到它。耗材槽是<b>方块自己的</b>——放进去的暗物质只给角色 63 花，不能被机器当配方料吃掉。这与角色 15 的
 * 维度标记格（{@link PeDimensionMarkerSlot}）是同一个理由，形状也照它写：本对象不在 GT 的任何列表里，只有窗口里那一个
 * {@code Slot} 能找到它。</p>
 *
 * <p><b>上限就是物品自己的上限。</b>暗物质/红物质可以按 64 叠（玩家一次放一叠，模块每 30 秒扣一个），而 Klein Star
 * Omega 的 {@code getMaxStackSize()} 本来是 1，所以天界档那格天然只放一枚——不需要在代码里按档位分支。</p>
 */
public final class PeOilFieldFuelSlot implements IInventory {

    /** 这一格只有 1 格。 */
    public static final int PE_SIZE = 1;
    /** 唯一的下标。 */
    public static final int PE_INDEX = 0;

    private final MTEHatchProjectEBase pe$host;

    public PeOilFieldFuelSlot(MTEHatchProjectEBase host) {
        this.pe$host = host;
    }

    @Override
    public int getSizeInventory() {
        return PE_SIZE;
    }

    @Override
    public ItemStack getStackInSlot(int index) {
        return index == PE_INDEX ? pe$host.pe$oilFieldFuel() : null;
    }

    /**
     * 拿走至多 {@code count} 枚，语义照 1.7.10 的 {@link IInventory}：<b>返回被拿走的那一叠</b>。
     *
     * <p>写回一律走 {@link MTEHatchProjectEBase#pe$setOilFieldFuel(ItemStack)}，所以"花掉一个"与"玩家从窗口拿走一个"
     * 是同一条写口——方块手里的那一叠永远是唯一的真相，不存在第二份计数。</p>
     */
    @Override
    public ItemStack decrStackSize(int index, int count) {
        if (index != PE_INDEX || count <= 0) return null;
        final ItemStack held = pe$host.pe$oilFieldFuel();
        if (held == null || held.stackSize <= 0) return null;
        if (held.stackSize <= count) {
            final ItemStack taken = held.copy();
            pe$host.pe$setOilFieldFuel(null);
            return taken;
        }
        final ItemStack taken = held.copy();
        taken.stackSize = count;
        final ItemStack left = held.copy();
        left.stackSize = held.stackSize - count;
        pe$host.pe$setOilFieldFuel(left);
        return taken;
    }

    /**
     * 关窗那一下：<b>答 {@code null}，什么也不交出去。</b>这一格是方块的长住槽（耗材要跨会话留着继续花），
     * 原版容器关窗时对每个 {@code Slot} 问一次"要不要把东西还给玩家"，这里必须拒绝——否则玩家每次关窗都会把整叠
     * 暗物质拿回来，模块永远付不出第二期。
     */
    @Override
    public ItemStack getStackInSlotOnClosing(int index) {
        return null;
    }

    @Override
    public void setInventorySlotContents(int index, ItemStack stack) {
        if (index != PE_INDEX) return;
        pe$host.pe$setOilFieldFuel(stack);
    }

    @Override
    public String getInventoryName() {
        return "pe.oil_field.fuel";
    }

    @Override
    public boolean hasCustomInventoryName() {
        return true;
    }

    /** 一次能放多少：由物品自己答（暗/红物质 64，Klein Star Omega 1）。 */
    @Override
    public int getInventoryStackLimit() {
        final ItemStack held = pe$host.pe$oilFieldFuel();
        return held == null || held.getItem() == null ? 64 : Math.max(1, held.getMaxStackSize());
    }

    /**
     * 准入判定：<b>只收本档认的那一种耗材</b>（{@link MTEHatchProjectEBase#pe$isOilFieldFuel}）。
     *
     * <p>与角色 61 的放射槽（"什么都收，错了由面板说"）<b>刻意不同</b>：那一行放错东西只是不产放射，这一格是消耗品，
     * 放错就是"看起来在供能、其实一期都付不出"。所以错的东西进不来；而已经在里面又被改档（换方块/换存档）的旧东西仍可
     * 以照常取走——取走那一侧不看准入。</p>
     */
    @Override
    public boolean isItemValidForSlot(int index, ItemStack stack) {
        return index == PE_INDEX && MTEHatchProjectEBase.pe$isOilFieldFuel(stack, pe$host.pe$oilFieldTier());
    }

    @Override
    public boolean isUseableByPlayer(EntityPlayer player) {
        return player != null && player.worldObj == pe$host.getBaseMetaTileEntity().getWorld()
            && player.getDistanceSq(
                pe$host.getBaseMetaTileEntity().getXCoord() + 0.5D,
                pe$host.getBaseMetaTileEntity().getYCoord() + 0.5D,
                pe$host.getBaseMetaTileEntity().getZCoord() + 0.5D) <= 64.0D;
    }

    @Override
    public void openInventory() {}

    @Override
    public void closeInventory() {}

    @Override
    public void markDirty() {
        pe$host.markDirty();
    }
}
