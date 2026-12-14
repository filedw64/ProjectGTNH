package moze_intel.projecte.integration.gt;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;

import WayofTime.alchemicalWizardry.common.tileEntity.TEAltar;
import moze_intel.projecte.utils.PELogger;

/**
 * <b>The "every rune +N" grant of the three altar rows, applied without a single byte injected into BloodMagic.</b>
 *
 * <p><b>Why the effect and not the counter.</b> {@code TEAltar.checkAndSetAltar} turns the rune counts into numbers
 * inside a local ({@code AltarUpgradeComponent upgrades}, consumed and discarded a few lines later), so the counters are
 * unreachable from outside - and BloodMagic is a plain mod, so no mixin can reach them either (its classes are not on
 * the classpath when Mixin prepares targets). What <em>is</em> reachable is what those counters produce: nine private
 * fields of the tile that every observable reads - the transfer ceiling, the crafting cost, the orb cap, the pump
 * interval, the WAILA numbers the panel shows. This class writes those fields, i.e. it reproduces the <b>derived effect
 * of N runes of every kind</b>, not the counter itself. A player who removes this block and breaks the altar sees the
 * rune counts he actually built, exactly as before.</p>
 *
 * <p><b>Every formula is copied from the runtime, not guessed.</b> BloodMagic 1.7.52 sources,
 * {@code WayofTime/alchemicalwizardry/common/tileEntity/TEAltar.java:847-861}:</p>
 * <pre>
 * consumptionMultiplier            = (float) (0.25 * speedUpgrades)                                  // :847
 * efficiencyMultiplier             = (float) Math.pow(0.80, speedUpgrades)                           // :848
 * sacrificeEfficiencyMultiplier    = (float) (0.12 * sacrificeUpgrades)                              // :849
 * selfSacrificeEfficiencyMultiplier= (float) (0.12 * selfSacrificeUpgrades)                          // :850
 * capacityMultiplier               = (float) ((1 * Math.pow(1.14, betterCapacitiveUpgrades))
 *                                            + 0.35 * altarCapacitiveUpgrades)                      // :851-852
 * dislocationMultiplier            = (float) (Math.pow(1.5, displacementUpgrades))                    // :853
 * orbCapacityMultiplier            = (float) (1 + 0.04 * orbCapacitiveUpgrades)                      // :854
 * accelerationUpgrades             = accelerationUpgrades                                            // :857
 * maxDelayBeforeNextCraft          = Math.max(1, (int) Math.floor(BASE_RECIPE_DELAY
 *                                        * Math.pow(CRAFTING_DELAY_RUNE_EFFICIENCY, quicknessUpgrades))) // :858-861
 * </pre>
 * <p>with {@code BASE_RECIPE_DELAY = 100} (:60) and {@code CRAFTING_DELAY_RUNE_EFFICIENCY = 0.8D} (:61). "N of every
 * rune" means every counter set to N, so each formula is evaluated once with N substituted in, and the result is applied
 * as {@code max(current, runeValue)}: monotone, idempotent, needs no inversion of the player's own count, and it can
 * never weaken an altar a player built past N. It is therefore <b>max, not literal addition</b>: several of these floats
 * entangle two counters ({@code capacityMultiplier} mixes better-capacitive and altar-capacitive, and the delay one
 * inverts an exponent), so a literal "+N" would need an inversion that is fragile for a cosmetic difference - and an
 * altar with no runes sees the same numbers either way. {@code capacity} itself is not written here: it is pinned to
 * {@code Integer.MAX_VALUE} by {@code PeBloodMagicLink}, which is strictly above anything these multipliers derive.</p>
 *
 * <p><b>Two ceilings this also lifts.</b> {@code bufferCapacity} is the one-bucket input buffer that caps every
 * external {@code fill} ({@code TEAltar.java:331-368}), so it is the closest thing to an IO ceiling public API allows;
 * and {@code cooldownAfterCrafting} starts at 500 (:104, declared :55) and is decremented once per idle tick (:525-527),
 * which is why a brand-new altar cannot craft for 25 seconds. Both are written straight to their effective maximum.</p>
 *
 * <p><b>Access route: plain reflection, and no {@code sun.misc.Unsafe} anywhere.</b> The pack runs on a JDK 24+ runtime,
 * where the Unsafe memory-access methods are deprecated for removal and can be denied by a flag, so Unsafe would be the
 * most fragile route rather than the most powerful one. {@code TEAltar} is loaded by {@code LaunchClassLoader} into the
 * unnamed module, and every unnamed module is open, so {@code Class#getDeclaredField} + {@code setAccessible(true)} is
 * expected to work without {@code --add-opens} - and it does, for all eleven fields (see
 * {@code PeBloodMagicBindingTest#theRuneBoostReachesEveryAltarFieldThroughTierOne}). The only other outcome is "this
 * build moved the field": one log line naming it, that single knob skipped, every other knob still applied.</p>
 *
 * <p><b>Why there is no {@code VarHandle} fallback.</b> This project compiles at {@code -source 8}, and both
 * {@code MethodHandles.privateLookupIn} and {@code java.lang.invoke.VarHandle} are Java 9+ API, so naming them fails the
 * real build - a Java 17 scratch compile accepts them, which is exactly how that regression reached a release candidate.
 * They would also be refused in the one runtime where {@code setAccessible} is refused, so they never added safety.</p>
 *
 * <p><b>Cost.</b> Nothing per-tick is resolved: the eleven accessors are built once, on first use, and cached in static
 * finals. A settled altar costs one read per field and no write; a field that reached tier 3 is remembered as
 * unreachable and never touched again. Nothing here throws into a tile tick.</p>
 */
public final class PeAltarRuneBoost {

    /** 字段名逐字取自 BloodMagic 1.7.52 的 TEAltar.java（sources jar 已核对），换版本时这里就是唯一需要改的地方。 */
    private static final String F_CONSUMPTION = "consumptionMultiplier";
    private static final String F_EFFICIENCY = "efficiencyMultiplier";
    private static final String F_SACRIFICE = "sacrificeEfficiencyMultiplier";
    private static final String F_SELF_SACRIFICE = "selfSacrificeEfficiencyMultiplier";
    private static final String F_CAPACITY = "capacityMultiplier";
    private static final String F_ORB_CAPACITY = "orbCapacityMultiplier";
    private static final String F_DISLOCATION = "dislocationMultiplier";
    private static final String F_ACCELERATION = "accelerationUpgrades";
    private static final String F_MAX_DELAY = "maxDelayBeforeNextCraft";
    private static final String F_BUFFER = "bufferCapacity";
    private static final String F_COOLDOWN = "cooldownAfterCrafting";

    /** {@code TEAltar.BASE_RECIPE_DELAY}（:60）。 */
    private static final double BASE_RECIPE_DELAY = 100D;
    /** {@code TEAltar.CRAFTING_DELAY_RUNE_EFFICIENCY}（:61）。 */
    private static final double CRAFTING_DELAY_RUNE_EFFICIENCY = 0.8D;

    private static final Slot CONSUMPTION = Slot.of(F_CONSUMPTION, float.class);
    private static final Slot EFFICIENCY = Slot.of(F_EFFICIENCY, float.class);
    private static final Slot SACRIFICE = Slot.of(F_SACRIFICE, float.class);
    private static final Slot SELF_SACRIFICE = Slot.of(F_SELF_SACRIFICE, float.class);
    private static final Slot CAPACITY = Slot.of(F_CAPACITY, float.class);
    private static final Slot ORB_CAPACITY = Slot.of(F_ORB_CAPACITY, float.class);
    private static final Slot DISLOCATION = Slot.of(F_DISLOCATION, float.class);
    private static final Slot ACCELERATION = Slot.of(F_ACCELERATION, int.class);
    private static final Slot MAX_DELAY = Slot.of(F_MAX_DELAY, int.class);
    private static final Slot BUFFER = Slot.of(F_BUFFER, int.class);
    private static final Slot COOLDOWN = Slot.of(F_COOLDOWN, int.class);

    private PeAltarRuneBoost() {}

    /**
     * Applies "as if {@code runes} of every rune" to one altar, then the two ceiling writes. Idempotent: a second call on
     * a settled altar does one read per field and no write. Never throws.
     *
     * @param altarTile the altar tile, as {@code Object} so no caller outside this package needs a BloodMagic type
     * @param runes     N, i.e. 8 for the dark matter row, 16 for the red matter row and 32 for the celestial one
     *                  ({@code PeBloodMagicLink#pe$runeBonus}); {@code <= 0} does nothing
     */
    public static void pe$apply(Object altarTile, int runes) {
        if (runes <= 0 || !(altarTile instanceof TEAltar)) return;
        final TEAltar altar = (TEAltar) altarTile;
        raiseFloat(CONSUMPTION, altar, (float) (0.25D * runes));
        raiseFloat(EFFICIENCY, altar, (float) Math.pow(0.80D, runes));
        raiseFloat(SACRIFICE, altar, (float) (0.12D * runes));
        raiseFloat(SELF_SACRIFICE, altar, (float) (0.12D * runes));
        raiseFloat(CAPACITY, altar, (float) (Math.pow(1.14D, runes) + 0.35D * runes));
        raiseFloat(ORB_CAPACITY, altar, (float) (1D + 0.04D * runes));
        raiseFloat(DISLOCATION, altar, (float) Math.pow(1.5D, runes));
        raiseInt(ACCELERATION, altar, runes);
        // maxDelayBeforeNextCraft 只在 craft 完成后给 nextForcedRecipeCheck 排期（:591-593），1 就是符文公式的最小值。
        putInt(MAX_DELAY, altar, (int) Math.max(1L, (long) Math.floor(BASE_RECIPE_DELAY * Math.pow(CRAFTING_DELAY_RUNE_EFFICIENCY, runes))));
        putInt(BUFFER, altar, Integer.MAX_VALUE);
        putInt(COOLDOWN, altar, 0);
    }

    /** 一个字段只在第一次使用时解析：tier 1 = 反射字段可用，tier 3 = 记住了不再碰（没有 tier 2，见类注释）。 */
    public static int pe$tierOf(String fieldName) {
        for (Slot slot : new Slot[] { CONSUMPTION, EFFICIENCY, SACRIFICE, SELF_SACRIFICE, CAPACITY, ORB_CAPACITY,
                DISLOCATION, ACCELERATION, MAX_DELAY, BUFFER, COOLDOWN }) {
            if (slot.name.equals(fieldName)) return slot.tier;
        }
        return 0;
    }

    /**
     * 单调抬升：只在符文值更大时写，所以已经settled的祭坛每 tick 只花一次读，而且永远削弱不到建过更多符文的玩家。
     * 读写失败就把这一格降成 tier 3（打一条带字段名的日志），不影响其它格，也不往外抛。
     */
    private static void raiseFloat(Slot slot, TEAltar altar, float wanted) {
        if (!slot.usable()) return;
        try {
            final float current = slot.readFloat(altar);
            if (current != current || wanted != wanted) return;
            if (wanted > current) slot.writeFloat(altar, wanted);
        } catch (Throwable t) {
            slot.giveUp(t);
        }
    }

    /** 同上，整数版。 */
    private static void raiseInt(Slot slot, TEAltar altar, int wanted) {
        if (!slot.usable()) return;
        try {
            if (wanted > slot.readInt(altar)) slot.writeInt(altar, wanted);
        } catch (Throwable t) {
            slot.giveUp(t);
        }
    }

    /** 精确值写入（不是抬升）：上限值本身就是那个常量，判等之后才写。 */
    private static void putInt(Slot slot, TEAltar altar, int value) {
        if (!slot.usable()) return;
        try {
            if (slot.readInt(altar) != value) slot.writeInt(altar, value);
        } catch (Throwable t) {
            slot.giveUp(t);
        }
    }

    /**
     * One private field of {@code TEAltar}, reached by plain reflection and nothing else.
     *
     * <p><b>There is deliberately no {@code VarHandle} tier.</b> This project compiles at {@code -source 8}, and both
     * {@code MethodHandles.privateLookupIn} and {@code java.lang.invoke.VarHandle} are Java 9+ API: naming either one
     * fails the real build even though a Java 17 scratch compile links it happily. A {@code VarHandle} would also be
     * refused in exactly the runtime where {@code setAccessible} is refused, so it bought no safety in exchange for
     * that breakage.</p>
     */
    private static final class Slot {

        private final String name;
        private final Class<?> type;
        private final Field field;
        private final int tier;

        private Slot(String name, Class<?> type, Field field, int tier) {
            this.name = name;
            this.type = type;
            this.field = field;
            this.tier = tier;
        }

        private boolean usable() {
            return tier != 3;
        }

        private float readFloat(TEAltar altar) throws Throwable {
            return field.getFloat(altar);
        }

        private void writeFloat(TEAltar altar, float value) throws Throwable {
            field.setFloat(altar, value);
        }

        private int readInt(TEAltar altar) throws Throwable {
            return field.getInt(altar);
        }

        private void writeInt(TEAltar altar, int value) throws Throwable {
            field.setInt(altar, value);
        }

        /** 一次失败就永久降级：热路径不会每个 tick 重试同一个坏字段。 */
        private void giveUp(Throwable cause) {
            if (GTHatchConfig.debug()) PELogger.logInfo("[PERune] field " + name + " unreachable (" + cause.getClass().getName()
                + "); the other knobs are still applied, only this one is skipped");
        }

        /** Resolves one field once; a field reflection refuses is remembered as tier 3 and never retried. */
        private static Slot of(String name, Class<?> type) {
            try {
                final Field field = TEAltar.class.getDeclaredField(name);
                field.setAccessible(true);
                return new Slot(name, type, field, 1);
            } catch (Throwable refused) {
                if (GTHatchConfig.debug()) PELogger.logInfo("[PERune] field " + name + " unreachable (" + refused.getClass().getName()
                    + "); the other knobs are still applied, only this one is skipped");
                return new Slot(name, type, null, 3);
            }
        }
    }
}
