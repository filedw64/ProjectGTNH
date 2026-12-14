package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.List;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.FieldInsnNode;
import org.spongepowered.asm.lib.tree.FieldNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;

import moze_intel.projecte.mixins.ae2.AEMixinPlugin;

/**
 * The fuel-linked promoter rules of the three GT engines - {@code PeGtUniversalChemicalFuelEngineMixin},
 * {@code PeGtDieselEngineMixin} and {@code PeGtMultiNqGeneratorMixin} - and the dependency bytecode they are pinned to.
 *
 * <p>The rule under test, with {@code x} = the fuel the machine burned in the cycle being run:
 * <ul>
 * <li>{@code pe$cost(x) = x}: one litre of our fluid per litre of fuel, per participating fluid;</li>
 * <li>{@code pe$darkMultiplier(x) = max(1, ln x)}, {@code pe$redMultiplier(x) = max(1, cbrt x)};</li>
 * <li>{@code pe$multiplier(BOTH, x) = ln x + cbrt x}, and 1.0 in the NONE state.</li>
 * </ul>
 * The arithmetic is read off the mixin classes reflectively - it is {@code private static} by rule, not because it is a
 * secret. The same four functions are checked in all three mixins, so one machine cannot drift away from the others. No
 * {@code FluidStack} is built anywhere in this class: its constructor initialises Forge's {@code FluidRegistry}, which a
 * unit-test JVM has no registry for.</p>
 */
public class UniversalChemicalFuelEnginePromoterTest {

    private static final String TARGET = "goodgenerator/blocks/tileEntity/MTEUniversalChemicalFuelEngine";
    private static final String DIESEL = "gregtech/common/tileentities/machines/multi/MTEDieselEngine";
    private static final String REACTOR = "goodgenerator/blocks/tileEntity/MTEMultiNqGenerator";

    private static final String MIXIN = "moze_intel.projecte.mixins.ae2.PeGtUniversalChemicalFuelEngineMixin";
    private static final String MIXIN_CLASS = "moze_intel/projecte/mixins/ae2/PeGtUniversalChemicalFuelEngineMixin";
    private static final String DIESEL_MIXIN = "moze_intel.projecte.mixins.ae2.PeGtDieselEngineMixin";
    private static final String REACTOR_MIXIN = "moze_intel.projecte.mixins.ae2.PeGtMultiNqGeneratorMixin";

    private static final String FLUID = "Lnet/minecraftforge/fluids/FluidStack;";
    /** {@code (FluidStack, List)V} - both {@code consumeAllLiquid} instructions the {@code ordinal = 1} counts over. */
    private static final String CONSUME_ALL_DESC = "(" + FLUID + "Ljava/util/List;)V";
    /** {@code findLiquidAmount}'s descriptor, the call that carries {@code FuelAmount}. */
    private static final String FIND_AMOUNT_DESC = "(" + FLUID + "Ljava/util/List;)J";
    /** {@code depleteInput(FluidStack)} - fuel, booster and lubricant share it. */
    private static final String DEPLETE_DESC = "(" + FLUID + ")Z";
    /** {@code consumeFuel(FluidStack, FluidStack[])} - liquid air and {@code lockedFluid} share it. */
    private static final String CONSUME_FUEL_DESC = "(" + FLUID + "[" + FLUID + ")Z";
    /** Every {@code ln} / {@code cbrt} assertion is exact to this many units in the last place. */
    private static final double TOLERANCE = 1e-12D;

    private static final long[] FUEL_AMOUNTS = { 1L, 2L, 3L, 8L, 20L, 100L, 180L, 1000L, 10000L, 1000000L };

    private static Class<?> mixin(String name) throws Exception {
        return Class.forName(name);
    }

    private static Object call(Class<?> owner, String name, Class<?>[] types, Object... args) throws Exception {
        final Method method = owner.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(null, args);
    }

    private static double doubleCall(Class<?> owner, String name, Class<?>[] types, Object... args) throws Exception {
        return ((Double) call(owner, name, types, args)).doubleValue();
    }

    private static long longCall(Class<?> owner, String name, Class<?>[] types, Object... args) throws Exception {
        return ((Long) call(owner, name, types, args)).longValue();
    }

    private static int intCall(Class<?> owner, String name, Class<?>[] types, Object... args) throws Exception {
        return ((Integer) call(owner, name, types, args)).intValue();
    }

    private static final Class<?>[] ONE_LONG = { long.class };

    private static Class<?>[] longInt() {
        return new Class<?>[] { long.class, int.class };
    }

    /** {@code pe$cost}, the price of one participating fluid for a cycle that burned {@code fuel}. */
    private static long cost(Class<?> mixin, long fuel) throws Exception {
        return longCall(mixin, "pe$cost", ONE_LONG, Long.valueOf(fuel));
    }

    private static double dark(Class<?> mixin, long fuel) throws Exception {
        return doubleCall(mixin, "pe$darkMultiplier", ONE_LONG, Long.valueOf(fuel));
    }

    private static double red(Class<?> mixin, long fuel) throws Exception {
        return doubleCall(mixin, "pe$redMultiplier", ONE_LONG, Long.valueOf(fuel));
    }

    private static double multiplier(Class<?> mixin, int mode, long fuel) throws Exception {
        return doubleCall(mixin, "pe$multiplier", new Class<?>[] { int.class, long.class }, Integer.valueOf(mode),
                Long.valueOf(fuel));
    }

    private static long power(long powerFlow, int mode, long fuel) throws Exception {
        return longCall(mixin(MIXIN), "pe$power", new Class<?>[] { long.class, int.class, long.class },
                Long.valueOf(powerFlow), Integer.valueOf(mode), Long.valueOf(fuel));
    }

    private static int modeCall(long fuel, long darkAmount, long redAmount) throws Exception {
        return intCall(mixin(MIXIN), "pe$mode", new Class<?>[] { long.class, long.class, long.class },
                Long.valueOf(fuel), Long.valueOf(darkAmount), Long.valueOf(redAmount));
    }

    private static boolean paid(int mode, long darkCost, long darkTaken, long redCost, long redTaken)
            throws Exception {
        return ((Boolean) call(mixin(MIXIN), "pe$paid",
                new Class<?>[] { int.class, long.class, long.class, long.class, long.class }, Integer.valueOf(mode),
                Long.valueOf(darkCost), Long.valueOf(darkTaken), Long.valueOf(redCost), Long.valueOf(redTaken)))
                    .booleanValue();
    }

    @Test
    public void everyParticipatingFluidCostsExactlyWhatTheMachineBurned() throws Exception {
        for (String name : new String[] { MIXIN, DIESEL_MIXIN, REACTOR_MIXIN }) {
            final Class<?> mixin = mixin(name);
            assertEquals(name + ": a cycle that burned nothing is charged nothing", 0L, cost(mixin, 0L));
            assertEquals(name, 1L, cost(mixin, 1L));
            assertEquals(name, 3L, cost(mixin, 3L));
            assertEquals(name, 100L, cost(mixin, 100L));
            assertEquals("one litre of ours per litre of fuel, never a fixed price", 1000000L,
                    cost(mixin, 1000000L));
            assertEquals("no fuel amount can be clamped away", Long.MAX_VALUE, cost(mixin, Long.MAX_VALUE));
        }
    }

    @Test
    public void darkMatterPaysTheNaturalLogFlooredAtOne() throws Exception {
        for (String name : new String[] { MIXIN, DIESEL_MIXIN, REACTOR_MIXIN }) {
            final Class<?> mixin = mixin(name);
            assertEquals(name + ": ln(0) is not a multiplier", 1.0D, dark(mixin, 0L), TOLERANCE);
            assertEquals(name + ": ln(1) = 0, floored - a paid fluid never weakens the machine", 1.0D,
                    dark(mixin, 1L), TOLERANCE);
            assertEquals(name + ": ln(2) = 0.69, floored by the same rule", 1.0D, dark(mixin, 2L), TOLERANCE);
            assertEquals(name + ": ln(3) is the first value above the floor", 1.0986122886681098D, dark(mixin, 3L),
                    TOLERANCE);
            assertEquals(name, 2.995732273553991D, dark(mixin, 20L), TOLERANCE);
            assertEquals(name, 4.605170185988092D, dark(mixin, 100L), TOLERANCE);
            assertEquals(name, 6.907755278982137D, dark(mixin, 1000L), TOLERANCE);
            assertEquals(name, 9.210340371976184D, dark(mixin, 10000L), TOLERANCE);
            assertEquals(name, 13.815510557964274D, dark(mixin, 1000000L), TOLERANCE);
            assertEquals(name + ": the natural log, not a base-10 log", 20.72326583694641D, dark(mixin, 1000000000L),
                    TOLERANCE);
        }
    }

    @Test
    public void redMatterPaysTheCubeRootFlooredAtOne() throws Exception {
        for (String name : new String[] { MIXIN, DIESEL_MIXIN, REACTOR_MIXIN }) {
            final Class<?> mixin = mixin(name);
            assertEquals(name, 1.0D, red(mixin, 0L), TOLERANCE);
            assertEquals(name, 1.0D, red(mixin, 1L), TOLERANCE);
            assertEquals(name, 2.0D, red(mixin, 8L), TOLERANCE);
            assertEquals(name + ": cbrt(20) is the naquadah reactor's 20 L excitation cycle", 2.7144176165949063D,
                    red(mixin, 20L), TOLERANCE);
            assertEquals(name + ": cbrt(100), well under sqrt(100) = 10", 4.641588833612779D, red(mixin, 100L),
                    TOLERANCE);
            assertEquals(name + ": cbrt(180), the uranium/caesium excitation cycle", 5.646216173286171D, red(mixin, 180L),
                    TOLERANCE);
            assertEquals(name, 10.0D, red(mixin, 1000L), TOLERANCE);
            assertEquals(name, 100.0D, red(mixin, 1000000L), TOLERANCE);
        }
    }

    @Test
    public void bothTogetherAddTheirPartsAndNeitherStateIsTheOther() throws Exception {
        for (String name : new String[] { MIXIN, DIESEL_MIXIN, REACTOR_MIXIN }) {
            final Class<?> mixin = mixin(name);
            for (long fuel : FUEL_AMOUNTS) {
                assertEquals(name + ": dark only", dark(mixin, fuel), multiplier(mixin, 1, fuel), TOLERANCE);
                assertEquals(name + ": red only", red(mixin, fuel), multiplier(mixin, 2, fuel), TOLERANCE);
                assertEquals(name + ": both is the sum of the two parts", dark(mixin, fuel) + red(mixin, fuel),
                        multiplier(mixin, 3, fuel), TOLERANCE);
                assertEquals(name + ": the none state is identity", 1.0D, multiplier(mixin, 0, fuel), TOLERANCE);
            }
            // The published table, in one place per machine.
            assertEquals(4.605170185988092D, multiplier(mixin, 1, 100L), TOLERANCE);
            assertEquals(4.641588833612779D, multiplier(mixin, 2, 100L), TOLERANCE);
            assertEquals(9.246759019600871D, multiplier(mixin, 3, 100L), TOLERANCE);
            assertEquals(6.907755278982137D, multiplier(mixin, 1, 1000L), TOLERANCE);
            assertEquals(10.0D, multiplier(mixin, 2, 1000L), TOLERANCE);
            assertEquals(16.907755278982137D, multiplier(mixin, 3, 1000L), TOLERANCE);
        }
    }

    @Test
    public void neitherFluidIsTheOnlyStateThatLeavesPowerAndEfficiencyAlone() throws Exception {
        // The state itself: NONE is produced by two empty amounts, and it is where a machine starts.
        assertEquals(0, modeCall(20L, 0L, 0L));
        // Identity, not a multiplier of 1.0: the very long the host computed comes back unchanged, above 2^53 included.
        assertEquals(123456789L, power(123456789L, 0, 20L));
        assertEquals(0L, power(0L, 0, 20L));
        assertEquals(-5L, power(-5L, 0, 20L));
        assertEquals(Long.MAX_VALUE, power(Long.MAX_VALUE, 0, 20L));
        assertEquals(Long.MIN_VALUE, power(Long.MIN_VALUE, 0, 20L));
    }

    @Test
    public void aCycleThatBurnedNoFuelIsNeverAStateOfOurs() throws Exception {
        // x <= 0: no price, no multiplier - the host's own path, whatever fluid is stored.
        assertEquals(0, modeCall(0L, 64L, 64L));
        assertEquals(0, modeCall(-1L, 64L, 64L));
        assertEquals(1.0D, multiplier(mixin(MIXIN), 3, 0L), TOLERANCE);
        assertEquals(1.0D, multiplier(mixin(MIXIN), 1, 0L), TOLERANCE);
        assertEquals(1.0D, multiplier(mixin(MIXIN), 2, 0L), TOLERANCE);
        // x > 0 keeps the four states the mixin always had.
        assertEquals(0, modeCall(1L, 0L, 0L));
        assertEquals(1, modeCall(1L, 1L, 0L));
        assertEquals(2, modeCall(1L, 0L, 1L));
        assertEquals("both fluids take effect together", 3, modeCall(1L, 1L, 1L));
        assertEquals(3, modeCall(1000000L, 1L, 1L));
    }

    @Test
    public void theGrantIsScaledInDoubleAndSaturatesInsteadOfWrapping() throws Exception {
        // ln(20) = 2.9957, so 7 * ln(20) = 20.97 -> 20; a multiplier truncated to an int (2) would have given 14.
        assertEquals(20L, power(7L, 1, 20L));
        // ln(100) = 4.6052, so 100 * ln(100) = 460.5 -> 460.
        assertEquals(460L, power(100L, 1, 100L));
        // cbrt(100) = 4.6416, so 100 -> 464; a multiplier truncated to an int (4) would have given 400.
        assertEquals(464L, power(100L, 2, 100L));
        // ln(100) + cbrt(100) = 9.2467..., so 100 -> 924.
        assertEquals(924L, power(100L, 3, 100L));
        // The product leaves the long range: saturate, never wrap.
        assertEquals(Long.MAX_VALUE, power(Long.MAX_VALUE / 2L, 3, 1000000L));
        assertEquals(Long.MAX_VALUE, power(Long.MAX_VALUE, 1, 3L));
    }

    @Test
    public void peakEfficiencyIsTheHostCeilingTimesTenThousand() throws Exception {
        final java.lang.reflect.Field field = mixin(MIXIN).getDeclaredField("PE_PROMOTER_EFFICIENCY");
        field.setAccessible(true);
        // EFFICIENCY_CEILING (1.5) * 10000, the same number the host's own expression can produce.
        assertEquals(15000L, field.getLong(null));
    }

    @Test
    public void theCyclePaysBeforeTheTankIsBurnedOrAnythingIsGranted() throws Exception {
        // The guard that sits between the drain and the two statements that grant tEff and the multiplier.
        assertFalse("no promoter is never a paid cycle", paid(0, 0L, 0L, 0L, 0L));
        assertTrue("dark matter paid in full", paid(1, 5L, 5L, 0L, 0L));
        assertFalse("dark matter one short", paid(1, 5L, 4L, 0L, 0L));
        assertTrue("red matter paid in full", paid(2, 0L, 0L, 20L, 20L));
        assertFalse("red matter one short", paid(2, 0L, 0L, 20L, 19L));
        assertTrue("both paid in full", paid(3, 5L, 5L, 20L, 20L));
        assertFalse("dark paid but red short", paid(3, 5L, 5L, 20L, 3L));
        assertFalse("red paid but dark short", paid(3, 5L, 1L, 20L, 20L));
        // A state that is not of ours is never a paid cycle, whatever the amounts say.
        assertFalse(paid(0, 5L, 5L, 20L, 20L));

        // The order itself, read off the handler: the price is computed once, both of our drains run before the guard,
        // and the host's own promoter clear runs after it - our fluid is charged first, the combustion promoter second.
        final MethodNode handler = method(read(MIXIN_CLASS), "pe$consumePromoter");
        assertNotNull("the redirect handler must exist", handler);
        final AbstractInsnNode[] instructions = handler.instructions.toArray();
        int guard = -1;
        int costCalls = 0;
        int costAt = -1;
        int firstDrain = -1;
        int clearBefore = 0;
        int clearAfter = 0;
        int drains = 0;
        int logAfterGuard = 0;
        boolean drainAfterGuard = false;
        for (int i = 0; i < instructions.length; i++) {
            if (!(instructions[i] instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) instructions[i];
            if ("pe$cost".equals(call.name)) {
                if (costCalls == 0) costAt = i;
                costCalls++;
            }
            if ("pe$log".equals(call.name) && guard >= 0) logAfterGuard++;
            if ("pe$paid".equals(call.name)) guard = i;
            if ("pe$drain".equals(call.name)) {
                if (drains == 0) firstDrain = i;
                drains++;
                if (guard >= 0) drainAfterGuard = true;
            }
            if ("consumeAllLiquid".equals(call.name) && CONSUME_ALL_DESC.equals(call.desc)) {
                if (guard < 0) {
                    clearBefore++;
                } else {
                    clearAfter++;
                }
            }
        }
        assertTrue("the guard must be called", guard >= 0);
        assertEquals("the price is computed once and both fluids are charged it", 1, costCalls);
        assertTrue("the price is computed before the first drain", costAt >= 0 && costAt < firstDrain);
        assertTrue("the price is computed before the guard that reads it", costAt < guard);
        assertEquals("dark matter and red matter are charged by two drains", 2, drains);
        assertFalse("no drain may run after the guard", drainAfterGuard);
        assertEquals("the multiplier is only ever read after the guard, through the debug line", 1, logAfterGuard);
        assertEquals("the untouched branch still clears the tank itself", 1, clearBefore);
        // Two clear sites sit after the guard: the unpaid fallback (it grants nothing, so it leaves the host's own
        // cycle alone) and the paid branch, which is the one that burns both.
        assertEquals("the unpaid fallback and the paid branch each clear it", 2, clearAfter);
    }

    @Test
    public void theUniversalEngineTakesItsFuelAmountFromTheOnlyFindLiquidAmountInProcessFuel() throws Exception {
        final ClassNode node = read(TARGET);
        final MethodNode processFuel = method(node, "processFuel");
        assertNotNull("processFuel must exist in " + node.name, processFuel);

        int consumeCalls = 0;
        int amountCalls = 0;
        int firstAmount = -1;
        int fuelClear = -1;
        int promoterClear = -1;
        int powerCalls = 0;
        int efficiencyCalls = 0;
        final AbstractInsnNode[] instructions = processFuel.instructions.toArray();
        for (int i = 0; i < instructions.length; i++) {
            if (!(instructions[i] instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) instructions[i];
            if ("findLiquidAmount".equals(call.name) && TARGET.equals(call.owner) && FIND_AMOUNT_DESC.equals(call.desc)) {
                if (amountCalls == 0) firstAmount = i;
                amountCalls++;
            }
            if ("consumeAllLiquid".equals(call.name) && TARGET.equals(call.owner) && CONSUME_ALL_DESC.equals(call.desc)) {
                if (consumeCalls == 0) fuelClear = i;
                if (consumeCalls == 1) promoterClear = i;
                consumeCalls++;
            }
            if ("setPowerFlow".equals(call.name) && TARGET.equals(call.owner) && "(J)V".equals(call.desc)) powerCalls++;
            if ("calculateEfficiency".equals(call.name) && TARGET.equals(call.owner) && "(JJD)V".equals(call.desc)) {
                efficiencyCalls++;
            }
        }
        assertEquals("exactly one findLiquidAmount, so the probe cannot be ambiguous", 1, amountCalls);
        assertTrue("FuelAmount is read before the fuel is gone", firstAmount < fuelClear);
        assertEquals("the ordinal = 1 counts over exactly these two instructions", 2, consumeCalls);
        assertTrue("the fuel clear comes first", fuelClear < promoterClear);
        assertEquals("one setPowerFlow argument to scale", 1, powerCalls);
        assertEquals("calculateEfficiency is called once, before both clears", 1, efficiencyCalls);

        // The second clear's argument is getPromoter(), which is what makes ordinal = 1 the promoter call.
        boolean fedByGetPromoter = false;
        for (int i = Math.max(0, promoterClear - 4); i < promoterClear; i++) {
            if (!(instructions[i] instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) instructions[i];
            if ("getPromoter".equals(call.name) && TARGET.equals(call.owner)) fedByGetPromoter = true;
        }
        assertTrue("the second consumeAllLiquid must be the getPromoter() one", fedByGetPromoter);

        boolean longTEff = false;
        for (FieldNode field : node.fields) {
            if (!"tEff".equals(field.name)) continue;
            longTEff = "J".equals(field.desc);
        }
        assertTrue("the @Shadow of tEff must stay a long", longTEff);
    }

    @Test
    public void theDieselEngineTakesItsFuelAmountFromTheFirstOfThreeDepletions() throws Exception {
        final MethodNode check = method(read(DIESEL), "checkProcessing");
        assertNotNull("checkProcessing must exist", check);
        final AbstractInsnNode[] instructions = check.instructions.toArray();

        int depletions = 0;
        int fuel = -1;
        int booster = -1;
        int lubricant = -1;
        int nominalCalls = 0;
        for (int i = 0; i < instructions.length; i++) {
            if (!(instructions[i] instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) instructions[i];
            if ("depleteInput".equals(call.name) && DIESEL.equals(call.owner) && DEPLETE_DESC.equals(call.desc)) {
                if (depletions == 0) fuel = i;
                if (depletions == 1) booster = i;
                if (depletions == 2) lubricant = i;
                depletions++;
            }
            if ("getNominalOutput".equals(call.name) && "()I".equals(call.desc)) nominalCalls++;
        }
        assertEquals("fuel, booster and lubricant - the three ordinals the two redirects count over", 3, depletions);
        assertTrue(fuel < booster && booster < lubricant);
        assertEquals("the ordinal = 4 pin means the mEUt operand is the fifth call", 5, nominalCalls);

        // Ordinal 0 is the fuel: the tick's own amount was assigned to fuelConsumption just above it.
        assertTrue("the fuel deplete must follow the fuelConsumption assignment", hasFieldBefore(instructions, fuel,
                "fuelConsumption"));
        // Ordinal 1 is the booster: Materials.getBooster().getGas(...) feeds it.
        assertTrue("the booster deplete must be fed by getBooster/getGas", hasCallBetween(instructions, fuel, booster,
                "getBooster") || hasCallBetween(instructions, fuel, booster, "getGas"));
        // Ordinal 2 is the lubricant, which is why the booster redirect is the middle one.
        assertTrue("the third deplete must be the lubricant", hasCallBetween(instructions, booster, lubricant,
                "getFluid"));
    }

    @Test
    public void theReactorTakesItsFuelAmountFromTheLockedFluidAtOrdinalOne() throws Exception {
        final MethodNode tick = method(read(REACTOR), "onRunningTick");
        assertNotNull("onRunningTick must exist", tick);
        final AbstractInsnNode[] instructions = tick.instructions.toArray();

        int consumes = 0;
        int liquidAir = -1;
        int locked = -1;
        int ends = 0;
        for (int i = 0; i < instructions.length; i++) {
            if (!(instructions[i] instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) instructions[i];
            if ("consumeFuel".equals(call.name) && REACTOR.equals(call.owner) && CONSUME_FUEL_DESC.equals(call.desc)) {
                if (consumes == 0) liquidAir = i;
                if (consumes == 1) locked = i;
                consumes++;
            }
            if ("endRecipeProcessing".equals(call.name) && REACTOR.equals(call.owner)) ends++;
        }
        assertEquals("liquid air and lockedFluid - the two ordinals the redirect counts over", 2, consumes);
        assertTrue("the liquid-air consume comes first", liquidAir < locked);
        assertEquals("the scale injection targets the second endRecipeProcessing", 2, ends);
        // The redirected call's argument is the stored excitation fluid, i.e. the amount the host just burned.
        assertTrue("ordinal 1 must be the lockedFluid consume",
                hasFieldBefore(instructions, locked, "lockedFluid"));
    }

    @Test
    public void theMixinIsRegisteredAndEveryRegisteredNameHasAClass() throws Exception {
        final List<String> registered = new AEMixinPlugin().getMixins();
        assertTrue("a new class name has to be added to getMixins()", registered.contains("PeGtUniversalChemicalFuelEngineMixin"));
        assertTrue(registered.contains("PeGtDieselEngineMixin"));
        assertTrue(registered.contains("PeGtMultiNqGeneratorMixin"));
        assertNotNull("the registered class must exist, or startup fails on it",
                loader().getResource(MIXIN_CLASS + ".class"));
        // The lesson this asserts: a name in getMixins() without a class file behind it is a startup crash.
        for (String name : registered) {
            assertNotNull("getMixins() names " + name + " but no class file exists for it",
                    loader().getResource("moze_intel/projecte/mixins/ae2/" + name + ".class"));
        }
    }

    /** Whether {@code name} is the field of a {@code putfield} in the {@code window} instructions above {@code index}. */
    private static boolean hasFieldBefore(AbstractInsnNode[] instructions, int index, String name) {
        for (int i = Math.max(0, index - 12); i < index; i++) {
            if (!(instructions[i] instanceof FieldInsnNode)) continue;
            if (name.equals(((FieldInsnNode) instructions[i]).name)) return true;
        }
        return false;
    }

    /** Whether {@code name} is called strictly between the two instruction indices. */
    private static boolean hasCallBetween(AbstractInsnNode[] instructions, int from, int to, String name) {
        for (int i = from + 1; i < to; i++) {
            if (!(instructions[i] instanceof MethodInsnNode)) continue;
            if (name.equals(((MethodInsnNode) instructions[i]).name)) return true;
        }
        return false;
    }

    private static ClassLoader loader() {
        return UniversalChemicalFuelEnginePromoterTest.class.getClassLoader();
    }

    private static ClassNode read(String name) throws Exception {
        try (InputStream in = loader().getResourceAsStream(name + ".class")) {
            assertNotNull(name, in);
            final ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, 0);
            return node;
        }
    }

    private static MethodNode method(ClassNode node, String name) {
        for (MethodNode method : node.methods) {
            if (name.equals(method.name)) return method;
        }
        return null;
    }
}
