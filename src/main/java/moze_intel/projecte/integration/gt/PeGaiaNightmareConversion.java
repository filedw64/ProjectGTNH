package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import net.minecraft.item.ItemStack;

/**
 * <b>Row 49's conversion (盖亚的梦魇): one input item in, the loot of a fixed number of Gaia Guardian kills out.</b> No boss
 * is spawned and no world is touched - {@link PeGaiaNightmare} holds the drop table and {@link PeGaiaNightmare#pe$roll} is
 * one simulated kill, so this class only decides <i>how many</i> kills one item buys and what happens to the loot.
 *
 * <p><b>The katar gate.</b> Nothing at all happens while
 * {@link MTEHatchGaiaNightmarePort#PE_KATAR_SLOT} holds no red matter katar: no consumption, no roll, no output
 * ({@link PeGaiaNightmareConversion#pe$tick} returns before it reads an input), and
 * {@link #pe$statusText} says so. The gate is the item identity, not the presence of a port, so a port that still exists
 * after the row was switched off is equally inert.</p>
 *
 * <p><b>One item buys this many kills.</b> One <b>terrasteel ingot</b> ({@code PeBotaniaRecipes.pe$terrasteelOutput()},
 * {@code manaResource} metadata 4) buys {@value #PE_TERRASTEEL_GAIA_ONE} kills of Gaia Guardian I; one <b>Gaia Ingot</b>
 * (盖亚魂锭, {@link PeGaiaNightmare#pe$gaiaIngot()}, the ingot the player crafts) buys {@value #PE_GAIA_INGOT_GAIA_ONE} kills
 * of Gaia Guardian I plus {@value #PE_GAIA_INGOT_GAIA_TWO} kills of Gaia Guardian II. The I kills are rolled first, then
 * the II kills, each pass appending to one loot list.</p>
 *
 * <p><b>The pace is one input item per tick - the user's ruling for this row</b>, not a rate that scales with anything:
 * a tick either drains the remainder it is still owed or buys exactly one item, never both. A block with nine ingots in
 * the input area therefore needs nine ticks to roll their loot, and a full ME output slows it down instead of losing
 * anything.</p>
 *
 * <p><b>Loot leaves only through the ME output, ask then commit.</b> Every stack is offered with
 * {@code storePartial(stack, true)} and committed with {@code storePartial(stack, false)} (the idiom of
 * {@link MTEHatchDaisyFieldPort}), and the input slot is decremented <i>after</i> the loot it paid for is accounted for:
 * <ul>
 * <li>the output refuses the <b>first</b> stack - nothing of that roll was taken, so the input stays exactly where it is
 * and the roll is simply dropped; the next tick rolls again;</li>
 * <li>the output takes part of the roll - what fits is committed, the rest goes into the port's remainder
 * ({@link MTEHatchGaiaNightmarePort#pe$pending()}, saved as {@link MTEHatchGaiaNightmarePort#NBT_PENDING}) and the input
 * is consumed, because the loot it bought now exists in one of two places and re-rolling it would duplicate;</li>
 * <li>the remainder is drained before any new input is read, so a full network delays the chamber instead of deleting an
 * item, and a reload resumes the same remainder.</li>
 * </ul>
 *
 * <p><b>No Botania type is named here.</b> The two inputs come from the seams
 * ({@code PeBotaniaRecipes.pe$terrasteelOutput()} and {@link PeGaiaNightmare#pe$gaiaIngot()}), both {@code null} when
 * Botania is absent, in which case {@link #pe$isInput} answers {@code false} and the conversion never runs - a neutral
 * block, not an exception.</p>
 */
public final class PeGaiaNightmareConversion {

    /** Kills of Gaia Guardian I one terrasteel ingot (泰拉钢锭) buys. */
    public static final int PE_TERRASTEEL_GAIA_ONE = 8;
    /** Kills of Gaia Guardian I one Gaia Ingot (盖亚魂锭) buys. */
    public static final int PE_GAIA_INGOT_GAIA_ONE = 64;
    /** Kills of Gaia Guardian II one Gaia Ingot additionally buys. */
    public static final int PE_GAIA_INGOT_GAIA_TWO = 8;
    /** The pace: one input item per tick, the user's ruling (see the class doc); never scaled by anything. */
    public static final int PE_INPUTS_PER_TICK = 1;

    private PeGaiaNightmareConversion() {}

    // ---------------------------------------------------------------- the two inputs, through the seams only

    /** Whether the stack is one of the two ingots row 49 consumes. */
    public static boolean pe$isInput(ItemStack stack) {
        return pe$isTerrasteel(stack) || pe$isGaiaIngot(stack);
    }

    /** Whether the stack is the terrasteel ingot ({@code PeBotaniaRecipes.pe$terrasteelOutput()}), item and meta. */
    public static boolean pe$isTerrasteel(ItemStack stack) {
        return pe$matches(stack, PeBotaniaRecipes.pe$terrasteelOutput());
    }

    /** Whether the stack is the Gaia Ingot ({@link PeGaiaNightmare#pe$gaiaIngot()}), item and meta. */
    public static boolean pe$isGaiaIngot(ItemStack stack) {
        return pe$matches(stack, PeGaiaNightmare.pe$gaiaIngot());
    }

    /** Item identity, metadata included: the two seams answer {@code null} when Botania is absent, which never matches. */
    private static boolean pe$matches(ItemStack stack, ItemStack reference) {
        if (stack == null || stack.stackSize <= 0 || reference == null) return false;
        return stack.getItem() != null && stack.getItem() == reference.getItem()
            && stack.getItemDamage() == reference.getItemDamage();
    }

    /** Kills of Gaia Guardian I one item buys; {@code 0} for anything that is not one of the two ingots. */
    static int pe$gaiaOneKills(ItemStack input) {
        if (pe$isGaiaIngot(input)) return PE_GAIA_INGOT_GAIA_ONE;
        return pe$isTerrasteel(input) ? PE_TERRASTEEL_GAIA_ONE : 0;
    }

    /** Kills of Gaia Guardian II one item buys; {@code 0} for the terrasteel ingot, which buys none. */
    static int pe$gaiaTwoKills(ItemStack input) {
        return pe$isGaiaIngot(input) ? PE_GAIA_INGOT_GAIA_TWO : 0;
    }

    // ---------------------------------------------------------------- the per-tick conversion

    /**
     * Advances row 49 by one tick: drain the remainder it still owes, or - when nothing is owed - buy exactly one input
     * item ({@link #PE_INPUTS_PER_TICK}) and roll the kills it pays for.
     *
     * <p>Every guard is a plain early return - the role off ({@link MTEHatchGaiaNightmarePort#functional()}), no katar, no
     * input, no table (Botania absent), a roll that the output refused in full - and the body touches only this block's own
     * {@link Random}: never {@code Math.random}, so a save/load cycle cannot swap the distribution source, and never a fresh
     * {@code Random} per roll, so the sequence is the block's own.</p>
     */
    public static void pe$tick(MTEHatchGaiaNightmarePort port, Random random) {
        if (port == null || random == null || !port.functional()) return;
        if (!port.pe$hasKatar()) return;
        // 上一 tick 没交完的余料先走：余料还在库里就绝不开新的一件，所以"一件输入至少一个 tick"是天然成立的。
        if (port.pe$pendingCount() > 0) {
            pe$drain(port);
            return;
        }
        for (int bought = 0; bought < PE_INPUTS_PER_TICK; bought++) {
            if (!pe$buyOne(port, random)) return;
            // 余料还在库里就到此为止：本 tick 不再买第二件，输出越慢节拍就越慢。
            if (port.pe$pendingCount() > 0) return;
        }
    }

    /**
     * Rolls and delivers the loot of exactly one input item, answering whether that item was bought: {@code false} when the
     * input area is empty, when the first item is neither ingot, when there is no table to roll against (Botania absent) or
     * when the output refused the whole roll - and in every one of those cases the input stays exactly where it is.
     *
     * <p>A roll cheaper than a whole delivery is the point: what the output takes is committed, what it refuses goes into
     * the port's remainder, and only then is the item spent.</p>
     */
    private static boolean pe$buyOne(MTEHatchGaiaNightmarePort port, Random random) {
        final int slot = port.pe$firstInput();
        if (slot < 0) return false;
        final ItemStack input = port.pe$inputAt(slot);
        final int oneKills = pe$gaiaOneKills(input);
        final int twoKills = pe$gaiaTwoKills(input);
        if (oneKills <= 0 && twoKills <= 0) return false;
        final List<PeGaiaNightmare.Row> gaiaOneTable = PeGaiaNightmare.pe$gaiaOne();
        if (gaiaOneTable.isEmpty()) return false;
        final List<PeGaiaNightmare.Row> gaiaTwoTable = twoKills > 0 ? PeGaiaNightmare.pe$gaiaTwo() : null;
        final List<ItemStack> loot = new ArrayList<ItemStack>();
        for (int kill = 0; kill < oneKills; kill++) PeGaiaNightmare.pe$roll(random, gaiaOneTable, loot);
        for (int kill = 0; kill < twoKills; kill++) {
            if (gaiaTwoTable == null || gaiaTwoTable.isEmpty()) break;
            PeGaiaNightmare.pe$roll(random, gaiaTwoTable, loot);
        }
        int next = 0;
        while (next < loot.size() && pe$emit(port.pe$host(), loot.get(next))) next++;
        // 一件都没能交付：输入原样留着，这一把骰子作废（下一 tick 重掷），只推迟不吞掉任何东西。
        if (next <= 0) return false;
        for (; next < loot.size(); next++) {
            final ItemStack left = loot.get(next);
            if (left != null && left.stackSize > 0) port.pe$pending().add(left);
        }
        port.pe$consume(slot);
        return true;
    }

    /**
     * Emits what the output will take out of the remainder, oldest first, and stops at the first refusal so the order is
     * kept: an entry is removed only after it really left the block.
     */
    private static void pe$drain(MTEHatchGaiaNightmarePort port) {
        final List<ItemStack> pending = port.pe$pending();
        while (!pending.isEmpty()) {
            final ItemStack head = pending.get(0);
            if (head == null || head.stackSize <= 0) {
                pending.remove(0);
                continue;
            }
            if (!pe$emit(port.pe$host(), head)) return;
            pending.remove(0);
        }
    }

    /**
     * Offers one stack to this block's ME output: ask with {@code simulate = true}, commit with {@code false}, and the two
     * calls get their own copy because a committed store zeroes the stack it is handed. {@code true} only when the stack
     * really left the block, which is what gates both the input decrement and the removal from the remainder.
     */
    private static boolean pe$emit(MTEHatchProjectEBase host, ItemStack output) {
        if (host == null || output == null || output.stackSize <= 0) return false;
        // 27/28 行开着时这块战利品按同一套整数规则放大（见 MTEHatchProjectEBase#pe$spectralAmount），两行都关时原样。
        // 问与交用的是同一个数，否则模拟检查的不是真交出去的那堆。
        final int amount = host.pe$spectralAmount(output, output.stackSize);
        final ItemStack probe = output.copy();
        probe.stackSize = amount;
        if (!host.storePartial(probe, true)) return false;
        final ItemStack commit = output.copy();
        commit.stackSize = amount;
        return host.storePartial(commit, false);
    }

    // ---------------------------------------------------------------- the status line

    /**
     * The line the block mirrors to its client for the panel: no katar, the remainder still owed, the input being worked or
     * idle. Built from the port alone and without a tick counter, so it changes exactly when one of those three facts does
     * and the block can post one description packet per real change.
     */
    public static String pe$statusText(MTEHatchGaiaNightmarePort port) {
        if (port == null) return "";
        if (!port.pe$hasKatar()) return "pe.gt.hatch.status.gaia.no_katar";
        final int pending = port.pe$pendingCount();
        if (pending > 0) return "pe.gt.hatch.status.gaia.pending|" + pending;
        final int slot = port.pe$firstInput();
        if (slot < 0) return "pe.gt.hatch.status.gaia.idle";
        return "pe.gt.hatch.status.gaia.next|" + pe$inputName(port.pe$inputAt(slot));
    }

    /** What the conversion would call one input slot's content, for {@link #pe$statusText}. */
    private static String pe$inputName(ItemStack stack) {
        if (pe$isGaiaIngot(stack)) return "Gaia Ingot";
        return pe$isTerrasteel(stack) ? "terrasteel ingot" : "unusable item";
    }
}
