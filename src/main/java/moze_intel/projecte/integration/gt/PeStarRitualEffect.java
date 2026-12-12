package moze_intel.projecte.integration.gt;

import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;

import WayofTime.alchemicalWizardry.api.alchemy.energy.Reagent;
import WayofTime.alchemicalWizardry.api.rituals.IMasterRitualStone;
import WayofTime.alchemicalWizardry.api.rituals.LocalRitualStorage;
import WayofTime.alchemicalWizardry.api.rituals.RitualBreakMethod;
import WayofTime.alchemicalWizardry.api.rituals.RitualComponent;
import WayofTime.alchemicalWizardry.api.rituals.RitualEffect;

/**
 * <b>The ritual takeover, written as a subclass instead of an injection.</b> This object wraps the one
 * {@code RitualEffectSummonMeteor} that BloodMagic registered under {@code AW019FallingTower} and stands in its place inside
 * {@code Rituals.ritualMap} (see {@link PeStarCrushingBlood#pe$installRitualWrapper()}). {@link #performEffect} first offers
 * the master stone to {@link PeStarCrushing} and calls the original effect only when nothing took the ritual over.
 *
 * <p><b>Why the injection route is gone.</b> {@code @Inject} into a BloodMagic class cannot apply in this pack: mixin resolves
 * its targets at the earliest launch phase, while BloodMagic is a plain mod whose classes are not on the classpath yet - the
 * game log says it outright ({@code Error loading class: WayofTime/alchemicalWizardry/common/tileEntity/TEAltar},
 * {@code ClassNotFoundException}; the GregTech and IC2 targets survive only because those mods are coremods). The public API
 * is the seam that remains: {@code Rituals.ritualMap} is a mutable {@code Map<String, Rituals>}, {@code Rituals.effect} is
 * the field {@code Rituals.performEffect(IMasterRitualStone, String)} dispatches to, and {@code RitualEffect} declares exactly
 * three abstract members - so the entry can be replaced by an equal one whose effect wraps the original object.</p>
 *
 * <p><b>Why wrapping instead of re-implementing.</b> Everything the ritual is besides its effect stays untouched: the
 * replacement entry keeps the original {@code crystalLevel}, {@code actCost} (which {@code Rituals.getCostForActivation}
 * answers, i.e. the master stone's crystal requirement and activation price are unchanged), {@code name},
 * {@code customRenderer} and {@code localizedName}. This class delegates the three abstract members and every overridable
 * concrete member to the original object, so the focus-item scan, the soul-network arithmetic, the meteor table, the reagent
 * questions and the local ritual storage all remain BloodMagic's own code operating on BloodMagic's own state.</p>
 *
 * <p><b>The takeover is per stone, not per ritual.</b> {@link #performEffect} asks {@link PeStarCrushing#pe$enabled(Object)}
 * first (cheap: "is a super hatch with the star crushing row switched on registered against this stone right now") and
 * {@link PeStarCrushing#pe$tryPerform} second (it decides and, when it answers {@code true}, has already emitted the expected
 * products, consumed the focus item, paid the soul network and deactivated the stone). A {@code false} from either one is the
 * vanilla path, and that path is the original effect's own {@code performEffect} called with the very same stone instance and
 * no state change of any kind - which is what makes a world with no such hatch behave exactly like an unmodified one.</p>
 *
 * <p><b>Client side, and the absent mod.</b> {@code world == null || world.isRemote} short-circuits before the bridge is
 * touched, the same client-side guard the ritual's own callers apply, so a client never decides a ritual's outcome. This class
 * names BloodMagic types and is therefore only ever loaded from the ritual side
 * ({@link PeStarCrushingBlood#pe$installRitualWrapper()}, which is reached only after a resource lookup proved that BloodMagic
 * is on this side): a pack without the mod never defines it.</p>
 */
final class PeStarRitualEffect extends RitualEffect {

    /** The effect this object stands in front of. Never {@code null} and never another wrapper; the installer's guard decides that. */
    private final RitualEffect delegate;

    /**
     * @param delegate the effect registered for the ritual, kept and never replaced - this object adds a decision in front of it
     *                 and nothing else
     */
    PeStarRitualEffect(RitualEffect delegate) {
        if (delegate == null) throw new IllegalArgumentException("a wrapper needs the effect it delegates to");
        this.delegate = delegate;
    }

    /**
     * The ritual's execution point. BloodMagic reaches it from {@code Rituals.performEffect(IMasterRitualStone, String)}, i.e.
     * after its own run event and map lookup and around everything else the master stone does per refresh - so replacing the
     * effect here replaces exactly the stock behaviour and leaves the stone's ticking, cooldowns, structure checks, activation
     * cost and bookkeeping untouched.
     */
    @Override
    public void performEffect(IMasterRitualStone ritualStone) {
        if (pe$takeOver(ritualStone)) return;
        // 没有仓室接管：原效果拿到的是同一块石头，所以这条路与没装这段代码时逐字节相同。
        delegate.performEffect(ritualStone);
    }

    /**
     * Whether {@link PeStarCrushing} answered this ritual itself, i.e. whether the stock effect must not run at all.
     * Every failure answer is {@code false}, so an exception can never turn into "the ritual silently does nothing".
     */
    private static boolean pe$takeOver(IMasterRitualStone ritualStone) {
        if (ritualStone == null) return false;
        try {
            final World world = ritualStone.getWorld();
            if (world == null || world.isRemote) return false;
            if (!PeStarCrushing.pe$enabled(ritualStone)) return false;
            return PeStarCrushing.pe$tryPerform(
                ritualStone,
                PeStarCrushing.RITUAL_KEY_FALLING_TOWER,
                world,
                ritualStone.getXCoord(),
                ritualStone.getYCoord(),
                ritualStone.getZCoord());
        } catch (Throwable t) {
            // 任何意外都退回原版：本模组的 bug 不许把"落下陨石"变成"仪式什么也不做"。
            PEDiagnostics.note("PeStarRitualEffect.pe$takeOver", t);
            return false;
        }
    }

    /** The per-refresh LP price the master stone syphons; the original effect's answer, so the cost is unchanged. */
    @Override
    public int getCostPerRefresh() {
        return delegate.getCostPerRefresh();
    }

    /**
     * The ritual's structure. {@code Rituals.checkRitualIsValid} / {@code getRitualList} read it from here, and the wrapper
     * owns no component of its own - the runes a player builds are still the ones {@code RitualEffectSummonMeteor} declares.
     */
    @Override
    public List<RitualComponent> getRitualComponentList() {
        return delegate.getRitualComponentList();
    }

    /** The activation handshake (crystal, activation cost, refusal message) is entirely the original effect's. */
    @Override
    public boolean startRitual(IMasterRitualStone ritualStone, EntityPlayer player) {
        return delegate.startRitual(ritualStone, player);
    }

    /** Whatever the original effect does when the ritual breaks - storage cleanup, messages - still happens. */
    @Override
    public void onRitualBroken(IMasterRitualStone ritualStone, RitualBreakMethod method) {
        delegate.onRitualBroken(ritualStone, method);
    }

    /** The cooldown the stone starts with after activation; the original effect's value. */
    @Override
    public int getInitialCooldown() {
        return delegate.getInitialCooldown();
    }

    /** The reagent question the stone asks every refresh; the original effect answers it, and this module drains nothing itself. */
    @Override
    public boolean canDrainReagent(IMasterRitualStone ritualStone, Reagent reagent, int amount, boolean drain) {
        return delegate.canDrainReagent(ritualStone, reagent, amount, drain);
    }

    /** The ritual's own storage object, so the stone's local storage keeps its type and its contents across the replacement. */
    @Override
    public LocalRitualStorage getNewLocalStorage() {
        return delegate.getNewLocalStorage();
    }
}
