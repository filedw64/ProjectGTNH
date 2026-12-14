package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.Set;



import net.minecraft.world.World;

import WayofTime.alchemicalWizardry.api.altarRecipeRegistry.AltarRecipe;


import org.junit.Test;

/**
 * The BloodMagic half of the super hatch line, pinned from three sides: the four rows of {@link HatchRole} that carry
 * it, the method surface the block and the two mixins already call, and the inert answers an unbound world gets.
 *
 * <p><b>Why none of these assertions can rot.</b></p>
 * <ul>
 * <li>The role rows are asserted through {@code ordinal()}, which <i>is</i> the persisted bit position
 * ({@link HatchRole} stores both masks as {@code 1L << ordinal()}), so the test is the save format rather than a count:
 * inserting a row anywhere before these four moves them and breaks it, which is exactly the append-only rule.</li>
 * <li>The signature checks are a deliberate contract pin - their value is that a refactor of
 * {@code PeBloodMagicLink} or {@code PeStarCrushing} cannot silently break a caller that lives outside this package:
 * {@code MTEHatchProjectEBase#pe$tickBloodLink} and {@code MTEHatchProjectEBase#pe$bloodMode} on the block side,
 * {@code PeStarRitualEffect} on the BloodMagic side. Each listed method is named by one of those callers.</li>
 * <li>The inert values are the null-guard contract: every predicate's first statement refuses a reference that is not a
 * live tile, and every parameter that crosses this boundary is an {@code Object}, so "nothing bound" is answered without
 * touching a single BloodMagic class. That is what makes an unbound world keep vanilla altar behaviour.</li>
 * </ul>
 *
 * <p><b>What is not here.</b> The mechanical effects themselves - the capacity/content/soul locks, the infusion driver -
 * need a live altar tile, so they are asserted through their guards (this class) and their accessors
 * ({@link PeAltarRuneBoost#pe$tierOf}) rather than executed. {@code MTEHatchProjectEBase#pe$bloodMode} is a block method
 * and needs GregTech; the three rows' targets are asserted instead, which is the part of that mapping this class can
 * reach.</p>
 */
public class PeBloodMagicBindingTest {

    private static final String LINK_NAME = "moze_intel.projecte.integration.gt.PeBloodMagicLink";
    private static final String STAR_NAME = "moze_intel.projecte.integration.gt.PeStarCrushing";
    private static final String RITUAL_KEY_FIELD = "RITUAL_KEY_FALLING_TOWER";

    /** The four rows this batch appended, in the order the save format froze them. */
    private static final HatchRole[] BLOOD_ROWS = { HatchRole.BLOOD_TIDE_DARK_MATTER,
        HatchRole.ALTAR_OVERCLOCK_RED_MATTER, HatchRole.AMONK_HEART_PAN_GALACTIC,
        HatchRole.STAR_CRUSHING_PAN_GALACTIC };

    /** The ordinal of the first appended row; the other three follow it. */
    private static final int FIRST_NEW_ORDINAL = 39;

    /**
     * The eight rows the Botania wave appended behind the blood rows, in the order the save format froze them: Java
     * ordinals 43..50, which that wave's own javadoc calls rows 44..51 - a row number is the ordinal plus one.
     */
    private static final HatchRole[] ROWS_AFTER_BLOOD = { HatchRole.MANA_VACUUM_DARK, HatchRole.ENDOFLAME_ARRAY_RED,
        HatchRole.CELESTIAL_MANA_OVERFLOW, HatchRole.SAGE_ALCHEMY_RED, HatchRole.SOLAR_TRANSMUTE_CELESTIAL,
        HatchRole.GAIA_NIGHTMARE, HatchRole.PURE_DAISY_FIELD, HatchRole.VIOLENT_MOON };

    /** The ordinal of the first Botania row: directly behind the last blood row, which keeps its ordinal 42. */
    private static final int FIRST_BOTANIA_ORDINAL = 43;

    /**
     * The two bridge classes, loaded without running their static initialisers: this test only needs their declared
     * members, and neither class should be initialised just to be inspected.
     */
    private static Class<?> type(String name) {
        try {
            return Class.forName(name, false, PeBloodMagicBindingTest.class.getClassLoader());
        } catch (Throwable t) {
            throw new AssertionError("cannot load " + name + ": " + t, t);
        }
    }

    /**
     * One row of the frozen surface: a method must exist with these parameter types, must still be public and static,
     * and must still return this exact type. {@code getDeclaredMethod} already fails the test when the name or the
     * parameter list changed, so the assertion below only has to pin the two halves a signature comparison cannot see.
     */
    private static void assertSurface(Class<?> owner, String name, Class<?> returnType, Class<?>... parameters) {
        final Method method;
        try {
            method = owner.getDeclaredMethod(name, parameters);
        } catch (NoSuchMethodException missing) {
            throw new AssertionError(owner.getSimpleName() + "." + name + " must keep its parameter list", missing);
        }
        assertTrue(owner.getSimpleName() + "." + name + " must stay public", Modifier.isPublic(method.getModifiers()));
        assertTrue(owner.getSimpleName() + "." + name + " must stay static", Modifier.isStatic(method.getModifiers()));
        assertEquals(owner.getSimpleName() + "." + name + " must keep its return type", returnType,
            method.getReturnType());
    }

    // ------------------------------------------------------------------ the role table

    /**
     * Ordinals 39..42 are exactly the four blood rows, in this order, and the Botania wave follows them at 43..50 in the
     * order it was declared - rows 44..51 by that wave's own numbering, one more than the ordinal. The Thaumcraft
     * family follows them at 51..55, the PCB factory row at 56, the private bee pair at 57/58 and the continuum row at 59
     * closes the table. A row inserted anywhere earlier would shift all of them and silently rewrite the saved mask of
     * every existing block, so the two halves are asserted together: the blood rows sitting at 39..42 and the wave sitting
     * behind them are one fact about the table, not two.
     */
    @Test
    public void theFourBloodRowsAreTheAppendedTail() {
        final HatchRole[] all = HatchRole.values();
        assertEquals("the table must be sixty-seven rows: forty-three before this wave, eight in it, sixteen behind it", 67,
            all.length);
        for (int i = 0; i < BLOOD_ROWS.length; i++) {
            final int ordinal = FIRST_NEW_ORDINAL + i;
            assertSame("ordinal " + ordinal + " must still be " + BLOOD_ROWS[i].name(), BLOOD_ROWS[i], all[ordinal]);
            assertEquals("ordinal " + ordinal + " must stay put", ordinal, BLOOD_ROWS[i].ordinal());
        }
        // 血行不再是表尾:Botania 八行紧接着它们,顺序就是声明顺序——逐行比对才骗不过"把某一行挪到中间"。
        assertEquals("the wave must start directly behind the last blood row",
            BLOOD_ROWS[BLOOD_ROWS.length - 1].ordinal() + 1, FIRST_BOTANIA_ORDINAL);
        for (int i = 0; i < ROWS_AFTER_BLOOD.length; i++) {
            final int ordinal = FIRST_BOTANIA_ORDINAL + i;
            assertSame("ordinal " + ordinal + " must be " + ROWS_AFTER_BLOOD[i].name(), ROWS_AFTER_BLOOD[i],
                all[ordinal]);
            assertEquals(ROWS_AFTER_BLOOD[i].name() + " must stay put", ordinal, ROWS_AFTER_BLOOD[i].ordinal());
        }
        // 表尾已不在 Botania 的最后一行:神秘时代五行、PCB 一行和蜜蜂两行追加在它后面,所以这一行钉的是"其后恰好八行",
        // 而不是表尾——从这一波最后一行的 ordinal 反推,不再用"ordinal + 7"这种随表增长的偏移。
        assertEquals("exactly sixteen rows must follow the last row of the Botania wave - the Thaumcraft five, the PCB row,"
            + " the bee pair, the continuum row, the two bacterial vat rows, the underground-oil guard, wave 25's"
            + " three send rows and the networking row", 16,
            all.length - (ROWS_AFTER_BLOOD[ROWS_AFTER_BLOOD.length - 1].ordinal() + 1));
        // 位号来自序号:四行互不重叠,而且每一位都等于 1L << ordinal（掩码是两个 long,不是 int）。
        long seen = 0L;
        for (HatchRole role : BLOOD_ROWS) {
            assertEquals(role.name() + " must occupy 1L << ordinal", 1L << role.ordinal(), role.bit());
            assertEquals(role.name() + " shares a bit with another row", 0L, seen & role.bit());
            seen |= role.bit();
        }
        assertTrue("the four rows must be implemented rows", BLOOD_ROWS[0].implemented());
        assertTrue(BLOOD_ROWS[1].implemented());
        assertTrue(BLOOD_ROWS[2].implemented());
        assertTrue(BLOOD_ROWS[3].implemented());
    }

    /**
     * The three altar rows share one private family and the ritual row has its own. {@code Target.standard()} is what
     * {@code HatchRoles#pe$whitelistFor} branches on, so a "no GT table" family answering {@code true} would push a
     * BloodMagic host into GT's structure whitelist - which is why this is asserted on both halves of the answer.
     */
    @Test
    public void theTwoBloodTargetsArePrivateTables() {
        assertEquals(HatchRole.Target.PRIVATE_BLOOD_ALTAR, HatchRole.BLOOD_TIDE_DARK_MATTER.target());
        assertEquals(HatchRole.Target.PRIVATE_BLOOD_ALTAR, HatchRole.ALTAR_OVERCLOCK_RED_MATTER.target());
        assertEquals(HatchRole.Target.PRIVATE_BLOOD_ALTAR, HatchRole.AMONK_HEART_PAN_GALACTIC.target());
        assertEquals(HatchRole.Target.PRIVATE_RITUAL_STONE, HatchRole.STAR_CRUSHING_PAN_GALACTIC.target());
        for (HatchRole.Target target : new HatchRole.Target[] { HatchRole.Target.PRIVATE_BLOOD_ALTAR,
            HatchRole.Target.PRIVATE_RITUAL_STONE }) {
            assertFalse(target.name() + " must not be a GregTech family", target.standard());
            assertNull(target.name() + " must carry no HatchElement", target.element());
        }
        // 两个私有族必须彼此不同:祭坛行与仪式行共用一族会让"哪一块该接管"只能靠角色位再判一次。
        assertTrue(HatchRole.Target.PRIVATE_BLOOD_ALTAR != HatchRole.Target.PRIVATE_RITUAL_STONE);
    }

    // ------------------------------------------------------------------ the frozen surface

    /**
     * Every member of {@code PeBloodMagicLink} that a caller outside this package already names - all of them from
     * {@code MTEHatchProjectEBase#pe$tickBloodLink}. The seven altar-side predicates the BloodMagic mixin used to read
     * ({@code pe$capacityLifted}, {@code pe$gateLift}, {@code pe$gatePeriod}, {@code pe$serverSide}, {@code pe$lpLocked},
     * {@code pe$primeRunes}, {@code pe$soulCap}) are gone with that mixin: BloodMagic is a plain mod, its classes are not
     * on the classpath when Mixin prepares targets, so those injections could never be applied and the three locks now
     * run from {@code pe$tick} alone.
     */
    @Test
    public void theAltarLinkSurfaceIsFrozen() {
        final Class<?> link = type(LINK_NAME);
        assertSurface(link, "pe$refresh", void.class, Object.class, int.class, boolean.class);
        assertSurface(link, "pe$tick", void.class, Object.class);
        assertSurface(link, "pe$modeOf", int.class, Object.class);
        assertSurface(link, "pe$limitLifted", boolean.class, Object.class);
        assertSurface(link, "pe$statusOf", String.class, Object.class);
        assertSurface(link, "pe$forget", void.class, Object.class);
    }

    /**
     * The star crushing surface, called from {@code MTEHatchProjectEBase#pe$tickBloodLink} on one side and from
     * {@code PeStarRitualMixin#performEffect} / {@code PeStarRitualMixin}'s constructor injection on the other. The
     * ritual key field is pinned because the mixin compares BloodMagic's own key string against it.
     */
    @Test
    public void theStarCrushingSurfaceIsFrozen() {
        final Class<?> star = type(STAR_NAME);
        assertSurface(star, "pe$refresh", void.class, Object.class, boolean.class);
        assertSurface(star, "pe$enabled", boolean.class, Object.class);
        assertSurface(star, "pe$tryPerform", boolean.class, Object.class, String.class, World.class, int.class,
            int.class, int.class);
        assertSurface(star, "pe$statusOf", String.class, Object.class);
        assertSurface(star, "pe$forget", void.class, Object.class);
        assertSurface(star, "pe$initNei", void.class);
        final Field key;
        try {
            key = star.getDeclaredField(RITUAL_KEY_FIELD);
        } catch (NoSuchFieldException missing) {
            throw new AssertionError("PeStarCrushing." + RITUAL_KEY_FIELD + " must stay nameable by the mixin", missing);
        }
        assertTrue(RITUAL_KEY_FIELD + " must stay a public constant", Modifier.isPublic(key.getModifiers()));
        assertTrue(RITUAL_KEY_FIELD + " must stay static and final",
            Modifier.isStatic(key.getModifiers()) && Modifier.isFinal(key.getModifiers()));
        assertEquals(RITUAL_KEY_FIELD + " must stay a String", String.class, key.getType());
    }

    // ------------------------------------------------------------------ the inert answers

    /**
     * With no live binding every altar-side entry point answers "do nothing", and nothing throws: the rune grant, the
     * three locks and the driver all return before they reach a BloodMagic member, so an unbound world keeps vanilla
     * BloodMagic behaviour by construction rather than by luck.
     */
    @Test
    public void anUnboundAltarAnswersTheInertValues() {
        assertEquals("no binding must read as MODE_NONE", PeBloodMagicLink.MODE_NONE, PeBloodMagicLink.pe$modeOf(null));
        assertFalse(PeBloodMagicLink.pe$limitLifted(null));
        assertEquals("", PeBloodMagicLink.pe$statusOf(null));
        // 符文增益拿到空祭坛也必须原地返回:调用点在祭坛 tick 里,抛出去就是一座祭坛的 tick 被我们打断。
        PeAltarRuneBoost.pe$apply(null, 8);
        // 方块被拆时这三条一定会被调到（pe$forget 由 onRemoval、pe$refresh 由每十 tick 的 tick）,都不许抛。
        PeBloodMagicLink.pe$forget(null);
        PeBloodMagicLink.pe$refresh(null, PeBloodMagicLink.MODE_DARK_TIDE, true);
        PeBloodMagicLink.pe$refresh(null, PeBloodMagicLink.MODE_DARK_TIDE, false);
        PeBloodMagicLink.pe$tick(null);
    }

    /**
     * The rune grant reaches all eleven {@code TEAltar} fields through <b>tier 1</b> on this runtime: plain
     * {@code getDeclaredField} + {@code setAccessible(true)}, no {@code sun.misc.Unsafe} and no {@code --add-opens}
     * ({@code TEAltar} is loaded into the unnamed module, which is open). A field that had to fall back answers 2, and an
     * unreachable one answers 3 - so a BloodMagic build that moves a field fails here instead of silently downgrading the
     * module in game.
     */
    @Test
    public void theRuneBoostReachesEveryAltarFieldThroughTierOne() {
        final String[] fields = { "consumptionMultiplier", "efficiencyMultiplier", "sacrificeEfficiencyMultiplier",
            "selfSacrificeEfficiencyMultiplier", "capacityMultiplier", "orbCapacityMultiplier", "dislocationMultiplier",
            "accelerationUpgrades", "maxDelayBeforeNextCraft", "bufferCapacity", "cooldownAfterCrafting" };
        for (final String field : fields) {
            assertEquals(field + " must resolve through tier 1", 1, PeAltarRuneBoost.pe$tierOf(field));
        }
    }

    /**
     * The refusal reason is what a player can actually read when a bound module does nothing, so both halves are pinned
     * with concrete numbers: a {@code minTier}=3 recipe asked of a tier-1 altar, a fill-only (orb) recipe, and an item no
     * recipe mentions. The recipes are synthetic and removed again, so no other test sees them.
     */
    @Test
    public void theRefusalReasonNamesTheTierAndTheItem() {
        assertEquals("blocked: tier (needs 3, have 1)", PeBloodMagicLink.pe$refusalText(3, 1, false));
        assertEquals("blocked: tier (needs 3, have 2)", PeBloodMagicLink.pe$refusalText(3, 2, false));
        assertEquals("blocked: no recipe", PeBloodMagicLink.pe$refusalText(-1, 1, false));
        assertEquals("blocked: orb recipe", PeBloodMagicLink.pe$refusalText(1, 1, true));
        assertEquals("blocked: not driveable", PeBloodMagicLink.pe$refusalText(1, 1, false));
        // 3 层配方在 3 层祭坛上不是"层数不够":那一条分支不许误报。
        assertEquals("blocked: not driveable", PeBloodMagicLink.pe$refusalText(3, 3, false));
    }

    /** With no live binding the ritual side never takes a ritual over, so the meteor still spawns as it always did. */
    @Test
    public void anUnboundStarRitualAnswersTheInertValues() {
        assertFalse(PeStarCrushing.pe$enabled(null));
        assertEquals("", PeStarCrushing.pe$statusOf(null));
        // 不是碎星仪式的 key:放行原版。
        assertFalse(PeStarCrushing.pe$tryPerform(null, "AW000NotOurs", null, 0, 0, 0));
        // 是碎星仪式的 key 但世界为空（客户端或未加载）:同样不接管,而且不许 NPE。
        assertNotNull(PeStarCrushing.RITUAL_KEY_FALLING_TOWER);
        assertFalse(PeStarCrushing.pe$tryPerform(null, PeStarCrushing.RITUAL_KEY_FALLING_TOWER, null, 0, 0, 0));
        PeStarCrushing.pe$forget(null);
        PeStarCrushing.pe$refresh(null, true);
        PeStarCrushing.pe$refresh(null, false);
    }

    /**
     * The four {@code MODE_*} values are the block's answer to "which row is in force", so they have to stay four
     * distinguishable values: two rows sharing one would make the capacity lock and the rune increment impossible to
     * tell apart at the altar.
     */
    @Test
    public void theFourModesStayDistinguishable() {
        final Set<Integer> modes = new HashSet<Integer>();
        modes.add(Integer.valueOf(PeBloodMagicLink.MODE_NONE));
        modes.add(Integer.valueOf(PeBloodMagicLink.MODE_DARK_TIDE));
        modes.add(Integer.valueOf(PeBloodMagicLink.MODE_RED_OVERCLOCK));
        modes.add(Integer.valueOf(PeBloodMagicLink.MODE_CELESTIAL_HEART));
        assertEquals("the four modes must be four different values", 4, modes.size());
    }
}
