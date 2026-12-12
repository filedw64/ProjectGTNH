package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;

import WayofTime.alchemicalWizardry.api.rituals.IMasterRitualStone;
import WayofTime.alchemicalWizardry.api.rituals.Rituals;
import WayofTime.alchemicalWizardry.api.soulNetwork.SoulNetworkHandler;
import WayofTime.alchemicalWizardry.common.summoning.meteor.Meteor;
import WayofTime.alchemicalWizardry.common.summoning.meteor.MeteorComponent;
import WayofTime.alchemicalWizardry.common.summoning.meteor.MeteorRegistry;
import WayofTime.alchemicalWizardry.common.tileEntity.TEMasterStone;
import gregtech.api.util.GTUtility;
import moze_intel.projecte.utils.PELogger;

/**
 * <b>The BloodMagic-facing half of {@link PeStarCrushing}: the ritual wrapper, its installer, and the {@code 粉碎星辰} NEI
 * page.</b> Everything in this file names a BloodMagic type, and the file is only ever loaded from the ritual side:
 * {@link PeStarCrushing#pe$tryPerform} calls into {@link #pe$perform}, and {@link #pe$installRitualWrapper()} is called by
 * {@link PeStarCrushing} only after a resource lookup proved that BloodMagic is on this side. The hatch's own tick path -
 * {@code pe$refresh}, {@code pe$enabled}, {@code pe$statusOf}, {@code pe$forget} - names no type from this file, so a pack
 * without BloodMagic never defines it.
 *
 * <p><b>The takeover, member by member</b>, mirroring {@code RitualEffectSummonMeteor#performEffect} so that the same
 * inputs produce the same decision:</p>
 * <ul>
 * <li>the offer is the {@code EntityItem} whose stack {@code MeteorRegistry#isValidMeteorFocusItem} accepts inside the AABB
 * {@code (x, y+1, z) .. (x+1, y+2, z+1)} - the single block directly above the stone, the same box the ritual scans;</li>
 * <li>the meteor is {@code MeteorRegistry#getMeteorIDForItem} into {@code MeteorRegistry.meteorList}, the same two calls
 * the ritual makes;</li>
 * <li>the price is {@code Meteor.cost} against {@code SoulNetworkHandler#getCurrentEssence(owner)}; the ritual pays with
 * {@code SoulNetworkHandler#syphonFromNetwork(owner, cost)} <em>after</em> the effect, which is the order kept here;</li>
 * <li>the effect ends with {@code IMasterRitualStone#setActive(false)} - the ritual cancels itself after one meteor, and
 * a takeover that left the stone active would try to fire again on the next ramp-up.</li>
 * </ul>
 *
 * <p><b>Why the products are the expected value of {@code Meteor#createMeteorImpact}.</b> That method places blocks, never
 * items: at every lattice point strictly inside the sphere it makes one ore-or-filler decision and then one weighted roll.
 * The expected number of blocks of one ore component is therefore {@code N * oreShare * weight / totalWeight} with
 * {@code N = #{i*i + j*j + k*k < (r + 0.5)^2}}, {@code oreShare = (100 - fillerChance) / 100} and {@code totalWeight} the
 * sum of {@code MeteorComponent#getWeight} over the surviving components; the arithmetic and its bound live in
 * {@link PeStarCrushing#pe$latticeCount} and {@link PeStarCrushing#pe$expectedCount}. Two details are mirrored rather than
 * assumed:</p>
 * <ul>
 * <li><b>Components that demand a reagent are dropped.</b> {@code Meteor#createMeteorImpact} runs
 * {@code Meteor#removeBlocksMissingRequiredReagents} first, and this module drains no reagent, so a component whose
 * {@code MeteorComponent#getRequiredReagents} is not empty can never be reached by the impact this module is standing in
 * for. If that leaves nothing, {@code MeteorComponent.defaultMeteorBlock} is used - the same fallback
 * {@code removeBlocksMissingRequiredReagents} applies.</li>
 * <li><b>The radius is not randomised.</b> {@code Meteor#getNewRadius} only adds reagent-driven changes and clamps to at
 * least 1 ({@code MeteorReagentRegistry#getLargestRadiusIncrease} / {@code getLargestRadiusDecrease} walk the given reagent
 * list), so with no reagents the impact radius is {@code Meteor.radius}. There is nothing to average.</li>
 * </ul>
 *
 * <p><b>BloodMagic's own four focus items</b> ({@code minecraft:stone}, {@code minecraft:iron_block},
 * {@code minecraft:diamond}, {@code minecraft:nether_star}) have radii 16, 7, 5 and 3 and ore weights 250, 1080, 575 and
 * 710 against {@code maxWeight} 1000, which {@code Meteor#maxWeightToFillerChance} turns into {@code fillerChance} 75, 0,
 * 42.5 and 29 - so the ore share is 0.25, 1.0, 0.575 and 0.71, the lattice counts are 18853, 1791, 739 and 179, and
 * the floors emit 4711, 1787, 422 and 121 blocks respectively, every one of them well under its own {@code N}. They are
 * four <em>examples</em> and not the table: {@code MeteorRegistry#meteorList} is runtime-extensible, a pack replaces it
 * wholesale through {@code config/BloodMagic/meteors} (the GTNH instance ships 54 files there, the widest carrying 36 ore
 * components) and any mod may add its own through {@code MeteorRegistry#registerMeteor}, so every number below is per
 * meteor and nothing here may assume a fixed four.</p>
 *
 * <p><b>The NEI page.</b> A hand-drawn {@code NEIStarCrushingHandler} (a {@code TemplateRecipeHandler}, registered by
 * {@code NEIInit#init}) with one row per meteor focus item: the focus as the input, {@link #pe$expected} of one offering as
 * the payout. This class only supplies the rows ({@link #pe$neiRows}), which is the same seam {@link #pe$busPass} and
 * {@link #pe$perform} keep - the handler lives in the NEI package, cannot name this package-private class, and must not
 * name a BloodMagic type either. It replaced a private GT recipe map whose large-table frontend let a wide row run off
 * the page and whose header printed EU and a time for a ritual that pays LP and items, so no recipe map, no time field,
 * no EU/t field and no display-name registration are left here.</p>
 */
final class PeStarCrushingBlood {

    /** One lock for the ritual-map swap: two super hatches tick in the same server tick and may reach it together. */
    private static final Object PE_HOOK_LOCK = new Object();

    private PeStarCrushingBlood() {}

    // ------------------------------------------------------------------ the hook

    /**
     * <b>Puts the takeover in force through BloodMagic's public API.</b> Replaces the {@code AW019FallingTower} entry of
     * {@code Rituals.ritualMap} with an equal entry - {@code crystalLevel}, {@code actCost}, {@code name}, {@code customRenderer}
     * and {@code localizedName} copied from the live one - whose effect is a {@link PeStarRitualEffect} around the original
     * {@code Rituals.effect} object.
     *
     * <p><b>Why the entry and not the effect field.</b> {@code javap} of the runtime jar shows {@code Rituals.effect} as
     * {@code public final}, and an {@code @Inject} into {@code RitualEffectSummonMeteor} cannot apply at all (the game log
     * quoted in {@link PeStarRitualEffect} says why). The map, the constructor and the three abstract methods are what this
     * API leaves public and mutable; changing nothing else is what keeps the ritual's price, crystal level, runes, renderer
     * and name identical to the one BloodMagic registered.</p>
     *
     * <p><b>Idempotent by class identity.</b> An entry whose effect already is a {@code PeStarRitualEffect} is left untouched
     * and answered {@code true}, so a reload or a second clock tick can never nest two wrappers - nesting would route every
     * ritual through two decision layers and hide the original effect behind a wrapper of a wrapper. The lookup also fails
     * cleanly before BloodMagic has registered its rituals, which is why {@code false} means "not now, ask again later" and
     * never "give up".</p>
     *
     * <p><b>Constructing an entry registers it, and that has to be undone.</b> {@code javap} of the runtime jar shows the
     * {@code Rituals} constructor ending in two registrations of its own: {@code keyList.add(name)} and
     * {@code ritualMap.put(name, this)}. {@code Rituals.registerRitual} therefore leaves the map keyed by the ritual
     * <em>key</em> and the key list holding that key, while a direct construction leaves the <em>display name</em> in both -
     * a value that is not a valid key and would appear as a phantom ritual the moment a player cycles rituals with
     * {@code getNextRitualKey} or the seer lists them. Measured on the runtime jar: {@code registerRitual("AW019FallingTower",
     * ...)} ends with {@code keyList == [AW019FallingTower]}, a bare {@code new Rituals(..., "Mark of the Falling Tower")} ends
     * with {@code keyList == [Mark of the Falling Tower]}. This method therefore records both containers before the
     * construction and restores them exactly afterwards, so the replacement ends up registered once, under the key only.</p>
     *
     * @return whether the wrapper is in force afterwards: {@code true} when this call installed it or found it already
     *         installed, {@code false} when the ritual is not registered (yet) or carries no effect
     */
    static boolean pe$installRitualWrapper() {
        synchronized (PE_HOOK_LOCK) {
            final String key = PeStarCrushing.RITUAL_KEY_FALLING_TOWER;
            final Rituals current = Rituals.ritualMap.get(key);
            // 仪式还没登记（或别的模组把它摘了）：这一次什么也不做，调用方会在下一次时钟上重试。
            if (current == null) return false;
            // 幂等防线：这个条目已经指向本模块的包装器，绝不再套第二层。
            if (current.effect instanceof PeStarRitualEffect) return true;
            if (current.effect == null) return false;
            // 构造器会自行登记两处（见下面的方法），所以先把这两处的原样记下来，构造完一并还原。
            final List<String> keys = Rituals.keyList;
            final int keysBefore = keys == null ? -1 : keys.size();
            final Rituals underDisplayName = current.name == null ? null : Rituals.ritualMap.get(current.name);
            // 五个实参都在构造器体执行前求值：getRendererForKey 读到的仍是原条目自己的渲染器。
            final Rituals replacement = new Rituals(
                current.crystalLevel,
                current.actCost,
                new PeStarRitualEffect(current.effect),
                current.name,
                Rituals.getRendererForKey(key));
            pe$undoConstructorRegistration(keys, keysBefore, current.name, underDisplayName);
            // 显示名不是构造参数，setRitualLocalizedName 也只写这一个字段：原样搬过来，仪式的名字一个字符都不变。
            replacement.localizedName = current.localizedName;
            Rituals.ritualMap.put(key, replacement);
            if (GTHatchConfig.debug()) PELogger.logInfo("[PEStar] falling tower ritual taken over through Rituals.ritualMap");
            return true;
        }
    }

    /**
     * Undoes the two registrations the {@code Rituals} constructor performs on its own - {@code keyList.add(name)} and
     * {@code ritualMap.put(name, this)}, both in the constructor's tail per {@code javap} - so the replacement exists exactly
     * once and only under the ritual's key, which is the shape {@code Rituals.registerRitual} leaves behind and the one
     * {@code getNextRitualKey} / {@code getPreviousRitualKey} walk.
     *
     * <p>Both reverts are positional rather than name-based on purpose: the key list is trimmed back to the size it had
     * before the construction, and the display-name slot is either removed or given back the object it held. That holds even
     * in a pack where a ritual was registered with its display name as the name, where the two slots would be the same one.</p>
     *
     * @param keys             {@code Rituals.keyList} as captured before the construction, {@code null} when there is none
     * @param keysBefore       its size at that moment; ignored when {@code keys} is {@code null}
     * @param displayName      the {@code name} the replacement was built with, i.e. exactly what the constructor registered
     * @param underDisplayName whatever {@code ritualMap} held under that name before the construction, {@code null} if nothing
     */
    private static void pe$undoConstructorRegistration(List<String> keys, int keysBefore, String displayName,
        Rituals underDisplayName) {
        if (keys != null) {
            // 只摘构造器追加的那几条：从表尾倒着退回到构造前的大小，别人的条目一个都不动。
            for (int i = keys.size() - 1; i >= keysBefore && i >= 0; i--) keys.remove(i);
        }
        if (displayName == null) return;
        if (underDisplayName == null) {
            Rituals.ritualMap.remove(displayName);
        } else {
            // 这个显示名原本就有条目（反常的登记方式）：把原物放回去，而不是让新条目占用它。
            Rituals.ritualMap.put(displayName, underDisplayName);
        }
    }

    /**
     * The ritual's execution point. {@code hatch} is this mod's MTE, {@code masterStone} the
     * {@code TEMasterStone} the ritual runs on.
     *
     * @return {@code true} when this module decided the outcome - including every refusal, because letting the stock
     *         effect run in a refusal case is exactly what would spawn the meteor this module exists to prevent;
     *         {@code false} only when the block cannot take items at all, in which case the ritual is not ours to answer
     */
    static boolean pe$perform(Object hatch, Object masterStone, World world, int x, int y, int z) {
        if (!(masterStone instanceof IMasterRitualStone)) return false;
        if (!PeStarCrushing.pe$canStore(hatch)) return false;
        final IMasterRitualStone stone = (IMasterRitualStone) masterStone;
        final String owner = stone.getOwner();
        // 没有主人就没有灵魂网络可比：这种石头不是这条仪式该接管的那一块，原样放行。
        if (owner == null) return false;
        final List<EntityItem> offered = world.getEntitiesWithinAABB(
            EntityItem.class,
            AxisAlignedBB.getBoundingBox(x, y + 1, z, x + 1, y + 2, z + 1));
        if (offered == null || offered.isEmpty()) return true;
        for (int i = 0; i < offered.size(); i++) {
            final EntityItem entityItem = offered.get(i);
            if (entityItem == null || entityItem.isDead) continue;
            final ItemStack stack = entityItem.getEntityItem();
            if (stack == null || stack.stackSize <= 0) continue;
            if (!MeteorRegistry.isValidMeteorFocusItem(stack)) continue;
            final int meteorID = MeteorRegistry.getMeteorIDForItem(stack);
            if (meteorID < 0 || meteorID >= MeteorRegistry.meteorList.size()) continue;
            final Meteor meteor = MeteorRegistry.meteorList.get(meteorID);
            if (meteor == null) continue;
            final int cost = meteor.cost;
            if (SoulNetworkHandler.getCurrentEssence(owner) < cost) {
                // 灵魂网络付不起：祭品不动、陨石不落，下一 tick 再来。与 vanilla 同一条拒绝路径，区别只是不施加反胃。
                return true;
            }
            final List<ItemStack> products = pe$expected(meteor);
            if (products.isEmpty()) return true;
            // 收不下就不动手：模拟先问网络、再问队列，都装不下时祭品留在原地，仪式的下一次执行再试。
            if (!PeStarCrushing.pe$plan(hatch, products)) return true;
            stack.stackSize--;
            if (stack.stackSize <= 0) {
                world.removeEntity(entityItem);
            } else {
                entityItem.setEntityItemStack(stack);
            }
            PeStarCrushing.pe$emit(hatch, products);
            SoulNetworkHandler.syphonFromNetwork(owner, cost);
            stone.setActive(false);
            return true;
        }
        // 这一格上没有有效祭品：vanilla 本来也什么都不做，但裁决权在我们手上。
        return true;
    }

    // ------------------------------------------------------------------ the offering bus

    /**
     * <b>One sweep of the block's star crushing offering bus</b> ({@code MTEHatchStarInputPort}), on the block's
     * second-long clock ({@link PeStarCrushing#PE_BUS_PERIOD}) and only while the stone above it is <em>running</em> this
     * ritual.
     *
     * <p>The bus exists so a player can feed the ritual from a slot instead of laying one {@code EntityItem} on the
     * master stone per meteor. It is the same bargain as the ritual path - the same per-offering recipe, the same
     * {@link PeStarCrushing#pe$expectedCount} arithmetic, no meteor and no block placed - and the three decisions this
     * class makes for it are:</p>
     *
     * <ul>
     * <li><b>How many offerings one pass consumes.</b> One pass consumes <em>items</em>, not slots: <b>every</b>
     * offering <b>of one focus type</b> - the type of the first valid focus in sweep order - taken greedily from the
     * slots that hold it, the lowest slot index first. The count is bounded twice and neither bound is a fixed item
     * count: by what the bus really holds of that focus (summed in {@code long}, see {@link #pe$countFocus}) and by
     * {@link PeStarCrushing#pe$maxParallel}, the product-packing bound, so one activation's batch can never wrap an
     * {@code int} before amplification. A second focus type in the same bus waits for the next pass, which is what keeps
     * "the products of one offering, multiplied by {@code parallel}" literally true: a batch is always {@code P} copies of
     * one recipe, exactly the shape the spectral order rule needs to divide one copy back out. The pass reads the bus
     * once - one stack-size read per slot, no allocation per item - and consumes at most one write per slot, which is why
     * a huge count is cheap and needs no cap of its own.</li>
     * <li><b>An item that is not a meteor focus is passed through, not skipped and not blocked.</b> It goes to the block's
     * ME output exactly as it is - same count, same NBT - so a player who fills the bus with the wrong item gets it back in
     * the network instead of a wedged bus. Three rules keep that honest: the pass-through is <b>not</b> a craft and never
     * touches the spectral row (a junk item must not come out multiplied by {@code ceil(n^E)}); it consumes <b>no</b>
     * parallel budget (it is not an offering); and a refused pass-through <b>leaves the item in its slot</b> and puts one
     * line in the block's status row ({@link PeStarCrushing#PE_BUS_REFUSED}) - an item is never voided because a network
     * is full. {@link PeStarCrushing#pe$passThroughLeft} is the conservation rule, in one place.</li>
     * <li><b>Bus and {@code EntityItem} never pay twice, because they are two different activations.</b> A ritual
     * activation consumes the offering above the stone ({@link #pe$perform}) and the bus never reads the ground; a bus
     * activation consumes bus items and never reads the ground. Each pays only for what it removed, on the server thread,
     * in one order. They also do not fight over the stone: the ritual spends the stone's activation
     * ({@code IMasterRitualStone#setActive(false)}), and the bus requires it to be running - so a real offering above the
     * stone takes the activation, the bus pauses until the player re-activates the stone, and the bus itself never spends
     * an activation of its own.</li>
     * </ul>
     *
     * <p>Every refusal here is a no-op: the ME output is asked with {@code simulate = true} for the whole batch before a
     * single offering is decremented ({@link PeStarCrushing#pe$plan}), so a full network costs a delayed pass and never an
     * item - the same rule the ritual path documents.</p>
     */
    static void pe$busPass(MTEHatchProjectEBase block, Object masterStoneTile, World world) {
        if (block == null || world == null || world.isRemote) return;
        if (!(masterStoneTile instanceof TEMasterStone)) {
            PeStarCrushing.pe$noteBus(block, "no master stone above");
            return;
        }
        final MTEHatchStarInputPort port = block.pe$starInputPortIfAny();
        if (port == null || !port.functional()) {
            PeStarCrushing.pe$noteBus(block, "row off or no bus port");
            return;
        }
        if (!PeStarCrushing.pe$canStore(block)) {
            PeStarCrushing.pe$noteBus(block, "ME output row off");
            return;
        }
        // 石头必须是"正在跑坠落之塔"的那一块：仪式没选这一条，或者没被激活，总线一个产物都不发。
        final TEMasterStone stone = (TEMasterStone) masterStoneTile;
        // 不要求仪式真的在跑（{@code isRunning}）：祭坛那条路已经定过口径——宿主只是"门"，由模块自己完成合成。
        // 总线自己提供祭品，没有"跑一轮"的必要；玩家把仪式选成坠落之塔就够，不必再去激活它。
        // 地面祭品那条路仍然要仪式真的在跑（那是血魔法自己的触发条件），两条路各付各的，不会为同一件东西付两次。
        if (!PeStarCrushing.RITUAL_KEY_FALLING_TOWER.equals(stone.getCurrentRitual())) {
            PeStarCrushing.pe$noteBus(block, "stone is not running the falling tower ritual");
            return;
        }
        final String owner = stone.getOwner();
        if (owner == null) {
            PeStarCrushing.pe$noteBus(block, "stone has no owner");
            return;
        }
        try {
            final int slots = port.pe$slotCount();
            // 本次激活的祭品类型：清扫顺序里第一件合法陨石焦点；别的焦点类型留给下一次激活。
            ItemStack focus = null;
            Meteor meteor = null;
            for (int i = 0; i < slots && focus == null; i++) {
                final ItemStack stack = port.getStackInSlot(i);
                final int id = pe$meteorIdOf(stack);
                if (id < 0) continue;
                focus = stack;
                meteor = MeteorRegistry.meteorList.get(id);
            }
            boolean changed = false;
            if (focus == null || meteor == null) {
                PeStarCrushing.pe$noteBus(block, "no meteor offering in the bus");
            } else {
                changed |= pe$payOffering(block, port, owner, focus, meteor, slots);
            }
            // 非祭品整堆原样交出去：不放大、不占并行额度、被拒就留在格子里。
            changed |= pe$passThrough(block, port, slots);
            // 只有真的动过库存才标脏：空闲方块每秒标一次脏等于让区块每秒排一次存档。
            if (changed) port.markDirty();
        } catch (Throwable t) {
            PEDiagnostics.note("PeStarCrushingBlood.pe$busPass", t);
        }
    }

    /**
     * One bus activation: {@code parallel} offerings of one focus are consumed and their batch is amplified once, with
     * the activation's real parallel count, and emitted.
     *
     * <p><b>Where the parallel count is placed.</b> The products of one offering are computed once
     * ({@link #pe$expected}) and multiplied by {@code parallel} ({@link PeStarCrushing#pe$batch}), so the batch total per
     * identity is {@code perCopy * P}. That total goes to
     * {@link PeSpectralOutputs#items(ItemStack[], PeSpectralRule, long, PeBatchOutputs)} with the block's own rule - its
     * panel exponent and its order - and {@code P} as the parallel count, which is the one place either order is
     * implemented: {@code PARALLEL_FIRST} pays {@code ceil((perCopy*P)^E)} on the merged total, {@code AMPLIFY_FIRST}
     * divides the exact multiple by {@code P} again and pays {@code ceil(perCopy^E) * P}. No second formula lives here.
     * The red matter row is untouched by this path, and {@code PeSpectralOutputs#amplified} still pays it its fixed
     * linear {@code ceil(5n/4)} for its own products.</p>
     */
    private static boolean pe$payOffering(MTEHatchProjectEBase block, MTEHatchStarInputPort port, String owner,
        ItemStack focus, Meteor meteor, int slots) {
        // 先数料，再算产量：数料只看 stackSize（一趟 64 格，不按件循环），没料时不必去走陨星表。
        // 求和放在 long 里：一格最多 1e9 件，64 格能超过 int，用 int 求和会翻成负数，负的并行数等于白拿一车料。
        final long available = pe$countFocus(port, focus, slots);
        if (available <= 0L) {
            PeStarCrushing.pe$noteBus(block, "no offering of the first focus found");
            return false;
        }
        final List<ItemStack> perCopy = pe$expected(meteor);
        if (perCopy.isEmpty()) {
            PeStarCrushing.pe$noteBus(block, "this meteor has no expected products");
            return false;
        }
        // 总线不向灵魂网络收费。{@code Meteor.cost} 确实是配方表里的字段，但它是一个**每陨星的整笔价**，
        // 而本整合包（以及多数第三方陨星）的 JSON 都不写 cost，于是全部落到 defaultMeteorCost = 1,000,000 上，
        // 与这份配方的实际体量毫无关系；照它收费等于给自动化加一道与配方无关的门槛。
        // 地面祭品那条路仍然按原版收费（那是血魔法自己的仪式语义，改了就不再是"原版行为只换成产物"）。
        // 并行数的界只有一个：本次激活的产物按 int 打包不能溢出（见 PeStarCrushing#pe$maxParallel），
        // 这个界由这颗陨星**自己的产量**决定，不是某个固定件数。
        final int cap = PeStarCrushing.pe$maxParallel(perCopy);
        final int most = PeStarCrushing.pe$parallel(available, Long.MAX_VALUE, cap);
        if (most <= 0) {
            PeStarCrushing.pe$noteBus(block, "this meteor's products cannot be packed into a parallel count");
            return false;
        }
        final PeSpectralRule rule = PeBloodSpectralBoost.pe$ruleFor(block);
        // 整批收不下就折半再试。早先的写法是"整批要么全收、要么一件都不做"，而收不收得下取决于这一批有多大：
        // 并行上限还是 8 的时候批量小，恰好收得下；上限放到整条总线后批量变大，于是一批也发不出去，
        // 模块看起来完全死了。折半是 O(log n) 次尝试，而且总能退到一个 ME 收得下的规模，
        // 总线会分几轮被吃干净，而不是永远卡在"整批被拒"上。
        for (int attempt = most; attempt > 0; attempt = attempt == 1 ? 0 : attempt / 2) {
            final ItemStack[] batch = PeStarCrushing.pe$batch(perCopy, attempt);
            if (batch.length == 0) {
                PeStarCrushing.pe$noteBus(block, "batch of the expected products is empty");
                return false;
            }
            final List<ItemStack> rows = Arrays.asList(PeSpectralOutputs.items(batch, rule, attempt, null));
            if (!PeStarCrushing.pe$plan(block, rows)) {
                if (attempt == 1) {
                    PeStarCrushing.pe$noteBus(block, "ME output refused even a single offering");
                    return false;
                }
                continue;
            }
            // 消耗数与产量来自同一个 attempt：连祭品都凑不齐就一件也不动、一件也不发，绝不让"没消耗"换来产物。
            if (pe$countFocus(port, focus, slots) < attempt) {
                PeStarCrushing.pe$noteBus(block, "offering count fell short between plan and consume");
                return false;
            }
            pe$consume(port, focus, attempt, slots);
            PeStarCrushing.pe$emitDirect(block, rows);
            // 成功了就把上一条拒因清掉，免得面板一直挂着一条早已不成立的"拒收"。
            PeStarCrushing.pe$noteBus(block, null);
            return true;
        }
        return false;
    }

    /**
     * How many offerings of {@code focus} the bus holds - the number {@link #pe$consume} will be able to take, which is why
     * it is asked twice: once to size the activation and once, after the plan, to prove the consume cannot come up short. A
     * shortfall there would either mint products or destroy offerings that were never paid for; asking twice costs one
     * scan of at most 64 slots, and only on a pass that found an offering at all.
     *
     * <p><b>Counted in {@code long}, clamped at {@link Integer#MAX_VALUE}.</b> A slot may hold {@code 1e9} items under
     * InfiniStack, so 64 slots can hold more than an {@code int} can represent: summing here in an {@code int} would wrap
     * to a negative count, and a negative parallel count would silently pay nothing for a full bus. The clamp to
     * {@link Integer#MAX_VALUE} is what makes the answer safe for {@link PeStarCrushing#pe$parallel}, whose result is an
     * {@code int} because no activation can consume more items than that - and because both calls clamp identically, the
     * second one still proves the first. Neither counts per item: it is one stack-size read per slot.</p>
     */
    private static long pe$countFocus(MTEHatchStarInputPort port, ItemStack focus, int slots) {
        long found = 0L;
        for (int i = 0; i < slots; i++) {
            final ItemStack stack = port.getStackInSlot(i);
            if (!pe$sameFocus(stack, focus)) continue;
            found += stack.stackSize;
            if (found >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
        }
        return found;
    }

    /**
     * Takes exactly {@code parallel} items of {@code focus} out of the bus, lowest slot first.
     *
     * <p>No count is returned because the caller proved with {@link #pe$countFocus} that this loop finds at least
     * {@code parallel} units before calling it: an activation that emitted products without taking the same number of
     * offerings would mint meteors, so the proof happens <em>before</em> the first slot is written rather than after -
     * there is no state in which offerings are gone and their products were never handed over.</p>
     */
    private static void pe$consume(MTEHatchStarInputPort port, ItemStack focus, int parallel, int slots) {
        int left = parallel;
        for (int i = 0; i < slots && left > 0; i++) {
            final ItemStack stack = port.getStackInSlot(i);
            if (!pe$sameFocus(stack, focus)) continue;
            final int take = Math.min(stack.stackSize, left);
            final int remaining = stack.stackSize - take;
            port.setInventorySlotContents(i, remaining <= 0 ? null : pe$resized(stack, remaining));
            left -= take;
        }
    }

    /**
     * Hands every non-offering stack in the bus to the block's ME output unchanged, in slot order, and leaves it in place
     * when the network refuses it (see {@link #pe$busPass} for the three rules this pass obeys).
     *
     * <p>Offerings are skipped outright: the activation above has already taken what it pays for, and a focus item it did
     * not take (a second focus type, or a unit beyond the cap) waits for the next pass instead of being shipped to the
     * network as junk.</p>
     */
    private static boolean pe$passThrough(MTEHatchProjectEBase block, MTEHatchStarInputPort port, int slots) {
        boolean refused = false;
        boolean movedAny = false;
        for (int i = 0; i < slots; i++) {
            final ItemStack stack = port.getStackInSlot(i);
            if (stack == null || stack.stackSize <= 0) continue;
            if (pe$meteorIdOf(stack) >= 0) continue;
            final ItemStack probe = stack.copy();
            int moved = 0;
            if (block.storePartial(probe, true)) {
                final ItemStack commit = stack.copy();
                if (block.storePartial(commit, false)) moved = stack.stackSize;
            }
            final int kept = PeStarCrushing.pe$passThroughLeft(stack.stackSize, moved);
            if (kept <= 0) {
                port.setInventorySlotContents(i, null);
                movedAny = true;
            } else if (kept != stack.stackSize) {
                port.setInventorySlotContents(i, pe$resized(stack, kept));
                movedAny = true;
            }
            // 全有或全无：一格没搬走就算这一趟被拒，状态行上留一行（不写日志，这条路每秒都可能被拒一次）。
            if (moved <= 0) refused = true;
        }
        if (refused) PeStarCrushing.pe$noteBus(block, PeStarCrushing.PE_BUS_REFUSED);
        return movedAny;
    }

    /** The meteor a stack is a focus for, or -1; the same two calls the ritual path makes, plus the table guard. */
    private static int pe$meteorIdOf(ItemStack stack) {
        if (stack == null || stack.stackSize <= 0) return -1;
        if (!MeteorRegistry.isValidMeteorFocusItem(stack)) return -1;
        final int id = MeteorRegistry.getMeteorIDForItem(stack);
        if (id < 0 || id >= MeteorRegistry.meteorList.size()) return -1;
        return MeteorRegistry.meteorList.get(id) == null ? -1 : id;
    }

    /** Whether two stacks are the same focus: item and damage, never the count - the criterion the ritual path uses too. */
    private static boolean pe$sameFocus(ItemStack left, ItemStack right) {
        return left != null && right != null && left.getItem() == right.getItem()
            && left.getItemDamage() == right.getItemDamage();
    }

    /** A copy of {@code stack} holding {@code count}, so a slot write never mutates a stack another holder may share. */
    private static ItemStack pe$resized(ItemStack stack, int count) {
        final ItemStack copy = stack.copy();
        copy.stackSize = count;
        return copy;
    }

    /**
     * The expected products of one meteor, one {@link ItemStack} per ore component, counts as computed by
     * {@link PeStarCrushing#pe$expectedCount}. Filler is never emitted: it is what the impact puts where the ore roll did
     * not land, so emitting it would be inventing blocks.
     */
    static List<ItemStack> pe$expected(Meteor meteor) {
        final List<ItemStack> products = new ArrayList<ItemStack>();
        if (meteor == null) return products;
        final List<MeteorComponent> ores = pe$oreComponents(meteor);
        int totalWeight = 0;
        for (int i = 0; i < ores.size(); i++) {
            totalWeight += ores.get(i).getWeight();
        }
        if (totalWeight <= 0) return products;
        final int lattice = PeStarCrushing.pe$latticeCount(meteor.radius);
        for (int i = 0; i < ores.size(); i++) {
            final MeteorComponent component = ores.get(i);
            final int count = PeStarCrushing.pe$expectedCount(
                lattice,
                component.getWeight(),
                totalWeight,
                meteor.fillerChance);
            if (count <= 0) continue;
            final ItemStack stack = GTUtility.copyAmountUnsafe(count, component.getBlock());
            if (stack != null) products.add(stack);
        }
        return products;
    }

    /** The ore components an impact with no reagents can reach, plus {@code defaultMeteorBlock} when it can reach none. */
    private static List<MeteorComponent> pe$oreComponents(Meteor meteor) {
        final List<MeteorComponent> kept = new ArrayList<MeteorComponent>();
        final List<MeteorComponent> source = meteor.ores;
        if (source != null) {
            for (int i = 0; i < source.size(); i++) {
                final MeteorComponent component = source.get(i);
                if (component == null || component.getBlock() == null) continue;
                // 要求试剂的条目在 createMeteorImpact 里会被 removeBlocksMissingRequiredReagents 剔掉，本模块不抽试剂。
                if (!component.getRequiredReagents().isEmpty()) continue;
                kept.add(component);
            }
        }
        if (kept.isEmpty() && MeteorComponent.defaultMeteorBlock != null) kept.add(MeteorComponent.defaultMeteorBlock);
        return kept;
    }

    /**
     * <b>One NEI row per meteor focus item, read from the live table.</b> The walk is {@code MeteorRegistry#meteorList} at
     * call time - never a hardcoded focus list - so a meteor this jar has never heard of (a pack's
     * {@code config/BloodMagic/meteors} file, or another mod's {@code MeteorRegistry#registerMeteor} call) reaches the
     * page with no code change here. The focus is accepted through the same {@code isValidMeteorFocusItem} /
     * {@code getMeteorIDForItem} pair {@link #pe$meteorIdOf} uses, so a row can only describe an offer the ritual would
     * also take; the products are {@link #pe$expected} of <em>one</em> offering, i.e. the numbers the ritual pays, never
     * multiplied by a parallel count, because the page is read to decide whether to pay.
     *
     * <p><b>A row that cannot be described is dropped, not drawn empty.</b> An empty NEI page would claim "this meteor
     * pays nothing", which is a statement this method is not allowed to make from a failed read. Everything is wrapped
     * because the caller is NEI's own page-build path: one bad entry costs that row and nothing else.</p>
     */
    static List<PeStarCrushing.PeStarNeiRow> pe$neiRows() {
        final List<PeStarCrushing.PeStarNeiRow> rows = new ArrayList<PeStarCrushing.PeStarNeiRow>();
        final List<Meteor> meteors = MeteorRegistry.meteorList;
        if (meteors == null) return rows;
        for (int i = 0; i < meteors.size(); i++) {
            final Meteor meteor;
            try {
                meteor = meteors.get(i);
            } catch (Throwable t) {
                // 别的模组可能往 meteorList 里塞进读不出来的一条:跳过这一行,不让它拖垮整页。
                PEDiagnostics.note("PeStarCrushingBlood.pe$neiRows", t);
                continue;
            }
            if (meteor == null || meteor.focusItem == null) continue;
            try {
                final ItemStack focus = GTUtility.copyAmount(1, meteor.focusItem);
                if (focus == null || !MeteorRegistry.isValidMeteorFocusItem(focus)) continue;
                final List<ItemStack> products = pe$expected(meteor);
                // 产不出东西的流星不给空页:仪式真的会给 0 个的情况不属于这一页能保证的范围。
                if (products.isEmpty()) continue;
                rows.add(new PeStarCrushing.PeStarNeiRow(focus, products));
            } catch (Throwable t) {
                if (GTHatchConfig.debug()) PELogger.logWarn("[PEStar] star crushing NEI row skipped: " + t);
                PEDiagnostics.note("PeStarCrushingBlood.pe$neiRows", t);
            }
        }
        return rows;
    }
}
