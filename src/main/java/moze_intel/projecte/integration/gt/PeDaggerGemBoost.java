package moze_intel.projecte.integration.gt;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;

import WayofTime.alchemicalWizardry.api.event.SacrificeKnifeUsedEvent;
import WayofTime.alchemicalWizardry.common.tileEntity.TEAltar;
import moze_intel.projecte.gameObjs.items.armor.GemChest;
import moze_intel.projecte.gameObjs.items.armor.GemFeet;
import moze_intel.projecte.gameObjs.items.armor.GemHelmet;
import moze_intel.projecte.gameObjs.items.armor.GemLegs;

/**
 * <b>Gem armour and the two sacrificial daggers.</b> With the gem chestplate on, one use fills the altar for a fraction
 * of that altar capacity instead of the dagger flat amount - 0.5% for the BloodMagic dagger, 1% for the BloodArsenal
 * glass one - and with the whole gem set on those become 50% and 100% and the dagger costs the player nothing at all.
 *
 * <p><b>Why a Forge event and not an injection.</b> BloodMagic posts {@code SacrificeKnifeUsedEvent} from its own
 * {@code SacrificialDagger#onItemRightClick} with {@code shouldDrainHealth} and {@code shouldFillAltar} as PUBLIC fields,
 * and that event class carries {@code @Cancelable}. Cancelling it makes the dagger return before it touches health or the
 * altar, which hands the whole action to this handler without a single byte of injected code. Injection is not an option
 * in this pack anyway: BloodMagic is a plain mod, so its classes do not exist yet when Mixin prepares its targets (see
 * {@link PeBloodMagicLink} for the launch log that proved it).</p>
 *
 * <p><b>When this handler stays out of the way.</b> No gem chestplate: return without touching the event, so every other
 * player keeps the stock dagger. Gem chestplate but no altar within the reach the dagger itself uses (five by five by four
 * around the player): also return, because cancelling there would cost the player health for nothing.</p>
 */
public final class PeDaggerGemBoost {

    /** 只穿胸甲：BloodMagic 献祭匕首填祭坛容量的这个比例。 */
    private static final double PE_BM_CHEST = 0.005D;
    /** 只穿胸甲：BloodArsenal 玻璃牺牲匕首填祭坛容量的这个比例。 */
    private static final double PE_BA_CHEST = 0.01D;
    /** 穿齐一套：献祭匕首。 */
    private static final double PE_BM_FULL = 0.50D;
    /** 穿齐一套：玻璃牺牲匕首。 */
    private static final double PE_BA_FULL = 1.00D;
    /** 只穿胸甲时的自损量：与两把匕首自己扣的那一点一致。 */
    private static final float PE_SELF_DAMAGE = 2.0F;
    /**
     * 两把匕首的类名，按字符串比较而不是 import：玻璃匕首来自 BloodArsenal，那个模组可能没装，
     * 在类级别 import 它会让这个处理器在没装时整个加载不起来。
     */
    private static final String[] PE_DAGGERS = new String[] {
        "WayofTime.alchemicalWizardry.common.items.SacrificialDagger",
        "com.arc.bloodarsenal.common.items.tool.GlassSacrificialDagger" };

    /**
     * Takes the dagger over for gem armour wearers.
     *
     * <p>Server side only: {@code onItemRightClick} runs on both sides, but only the server owns the altar tank and the
     * player health that matters.</p>
     */
    @SubscribeEvent
    public void onKnifeUsed(SacrificeKnifeUsedEvent event) {
        try {
            final EntityPlayer player = event == null ? null : event.player;
            if (player == null || player.worldObj == null || player.worldObj.isRemote) return;
            // 不是这两把匕首之一：一个字段都不碰，原版路径完全不动。
            final int dagger = pe$daggerKind(player.getHeldItem());
            if (dagger < 0) return;
            // 没穿宝石胸甲：同上，不接管。
            final ItemStack chest = pe$armour(player, 2);
            if (chest == null || !(chest.getItem() instanceof GemChest)) return;
            final TEAltar altar = pe$altarAround(player.worldObj, player);
            // 附近没有祭坛：不接管。取消事件会让玩家白掉血，那比原版更糟。
            if (altar == null) return;
            final boolean full = pe$fullSet(player);
            final double fraction = dagger == 0 ? (full ? PE_BM_FULL : PE_BM_CHEST)
                : (full ? PE_BA_FULL : PE_BA_CHEST);
            event.setCanceled(true);
            // 穿齐一套就不再有任何使用代价；只穿胸甲时仍然付那 2 点血，与原版一致。
            if (!full) player.setHealth(player.getHealth() - PE_SELF_DAMAGE);
            final long want = (long) (altar.getCapacity() * fraction);
            final int fill = (int) Math.min(Integer.MAX_VALUE, want);
            if (fill > 0) altar.fillMainTank(fill);
        } catch (Throwable t) {
            // 事件在右键路径上：这里抛出去会打断玩家的操作，交给诊断收着。
            PEDiagnostics.note("pe.dagger.gem", t);
        }
    }

    /**
     * Which dagger is in hand: {@code 0} for the BloodMagic one, {@code 1} for the BloodArsenal glass one, {@code -1}
     * for anything else. Decided by walking the item class hierarchy against {@link #PE_DAGGERS}, so a missing
     * BloodArsenal cannot break this class.
     */
    private static int pe$daggerKind(ItemStack held) {
        if (held == null || held.getItem() == null) return -1;
        Class<?> type = held.getItem().getClass();
        while (type != null) {
            final String name = type.getName();
            for (int i = 0; i < PE_DAGGERS.length; i++) {
                if (PE_DAGGERS[i].equals(name)) return i;
            }
            type = type.getSuperclass();
        }
        return -1;
    }

    /** The armour piece in one slot, or {@code null}; 1.7.10 maps 0..3 to feet, legs, chest, helmet. */
    private static ItemStack pe$armour(EntityPlayer player, int slot) {
        return player.getCurrentArmor(slot);
    }

    /** All four pieces of the gem set, which is what "no cost at all" means here. */
    private static boolean pe$fullSet(EntityPlayer player) {
        return pe$armour(player, 0) != null && pe$armour(player, 0).getItem() instanceof GemFeet
            && pe$armour(player, 1) != null && pe$armour(player, 1).getItem() instanceof GemLegs
            && pe$armour(player, 2) != null && pe$armour(player, 2).getItem() instanceof GemChest
            && pe$armour(player, 3) != null && pe$armour(player, 3).getItem() instanceof GemHelmet;
    }

    /**
     * The altar the dagger itself would have found: the same five by five by four box around the player, walked in the
     * same order, so this handler and vanilla never disagree about whether an altar is in reach.
     */
    private static TEAltar pe$altarAround(World world, EntityPlayer player) {
        final int posX = (int) Math.round(player.posX - 0.5D);
        final int posY = (int) player.posY;
        final int posZ = (int) Math.round(player.posZ - 0.5D);
        for (int i = -2; i <= 2; i++) {
            for (int j = -2; j <= 2; j++) {
                for (int k = -2; k <= 1; k++) {
                    final int x = posX + i;
                    final int y = posY + j;
                    final int z = posZ + k;
                    if (!world.blockExists(x, y, z)) continue;
                    final TileEntity tile = world.getTileEntity(x, y, z);
                    if (tile instanceof TEAltar) return (TEAltar) tile;
                }
            }
        }
        return null;
    }
}
