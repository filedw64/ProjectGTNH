package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.EnumSet;

import org.junit.Test;

import gregtech.api.enums.HatchElement;

/**
 * 「哪个角色有资格占哪个 GT 舱位」这一条映射：{@link HatchRoles#pe$anyRoleInFamily} 与
 * {@link HatchRoles#pe$roleInFamily} 的纯函数部分。
 *
 * <p><b>为什么这些用例能跑在无游戏环境的 JVM 里。</b>被测的两个方法只读 {@link HatchRole} 表本身，不碰方块、不碰世界、
 * 不碰结构检查——成员集合由调用方以 {@code Predicate} 传入（注入方法传 {@code hatch::pe$isRegistered}，这里传一个集合）。
 * 所以「角色 65 忽然又占不到 InputHatch 槽」这类回归在这里先失败，而不是等进游戏看到「未找到可用合成配方」。</p>
 *
 * <p><b>被测的到底是什么。</b>2026-11-27 的实测缺陷：{@code PeGtHatchRoleMixin.pe$collectInputHatch} 的门卫只认
 * {@link HatchRole#WATER_INTAKE}（角色 14）一个名字，而 {@link HatchRole#MANUAL_FLUID_INPUT}（角色 65）的
 * {@code Target} 正是 {@link HatchElement#InputHatch}。于是同一个方块上「人工输入总线」（角色 2，物品）与「人工输入仓」
 * （角色 65，流体）不互通：GT 的流体收集只遍历 {@code mInputHatches}
 * （{@code MTEMultiBlockBase#getStoredFluidsForColor}），而那个列表只有 {@code pe$attach} 会写；LCR 的元素链是
 * {@code atLeast(InputHatch, OutputHatch, InputBus, ...)}（{@code MTELargeChemicalReactor.java:72}），本元素排第一，
 * 门卫把它推给 stock 之后 stock 又拒（方块是 {@code MTEHatchOutputBus}，不是 {@code MTEHatchInput}），
 * 角色 65 的端口要靠后面某个元素碰巧先吃掉这个位置才注册得上。</p>
 *
 * <p><b>断言为什么这样写。</b>「家族里每一行都算」不能靠再写一遍名字——那正是这次出错的地方，所以这里断言的是
 * <b>整张表的性质</b>：遍历 {@link HatchRole#values()}，凡 {@code Target} 指向该元素的都要让它占位。以后再加一行
 * {@code Target.INPUT_HATCH} 的角色，这条用例自动覆盖它，不需要有人想起来改门卫。</p>
 */
public class PeHatchFamilyGateTest {

    /** 只有角色 2（人工输入总线）注册。 */
    @Test
    public void manualItemRowDoesNotHoldTheFluidSlot() {
        assertFalse(HatchRoles.pe$anyRoleInFamily(r -> r == HatchRole.MANUAL_INPUT_4X4, HatchElement.InputHatch));
        // 而它确实持有自己那一族的槽：同一个判据在 InputBus 上答 true。
        assertTrue(HatchRoles.pe$anyRoleInFamily(r -> r == HatchRole.MANUAL_INPUT_4X4, HatchElement.InputBus));
    }

    /** 只有角色 65（人工输入仓）注册——这正是修好之后必须答 true 的那一格。 */
    @Test
    public void manualFluidRowHoldsTheFluidSlot() {
        assertTrue(HatchRoles.pe$anyRoleInFamily(r -> r == HatchRole.MANUAL_FLUID_INPUT, HatchElement.InputHatch));
        assertFalse(HatchRoles.pe$anyRoleInFamily(r -> r == HatchRole.MANUAL_FLUID_INPUT, HatchElement.InputBus));
    }

    /** 用户报的那个场景：同一个方块上两个角色都注册，两族都要答 true，而且互不顶掉对方。 */
    @Test
    public void bothRowsOnOneBlockHoldBothSlots() {
        final EnumSet<HatchRole> registered = EnumSet.of(HatchRole.MANUAL_INPUT_4X4, HatchRole.MANUAL_FLUID_INPUT);
        assertTrue(HatchRoles.pe$anyRoleInFamily(registered::contains, HatchElement.InputBus));
        assertTrue(HatchRoles.pe$anyRoleInFamily(registered::contains, HatchElement.InputHatch));
        // 这一族它一个角色都没有：不能因为"注册过别的行"就跟着占满所有舱位。
        assertFalse(HatchRoles.pe$anyRoleInFamily(registered::contains, HatchElement.OutputBus));
        assertFalse(HatchRoles.pe$anyRoleInFamily(registered::contains, HatchElement.Energy));
    }

    /**
     * 家族里<b>每一行</b>都算，不是只算名字被写进门卫的那一行。这条断言是给未来加行的人用的：新加一个
     * {@code Target} 指向某元素的角色，把 {@code element} 换掉即可，逻辑不需要再改一遍。
     */
    @Test
    public void everyRowInAFamilyIsHonoured() {
        for (HatchElement element : new HatchElement[] { HatchElement.InputHatch, HatchElement.InputBus,
            HatchElement.OutputHatch, HatchElement.OutputBus }) {
            for (HatchRole role : HatchRole.values()) {
                if (!HatchRoles.pe$roleInFamily(role, element)) continue;
                assertTrue(
                    "该行属于这个家族却占不到槽：" + role + " / " + element,
                    HatchRoles.pe$anyRoleInFamily(r -> r == role, element));
            }
        }
    }

    /**
     * 私有族（{@code Target.element() == null}）不算任何 GT 家族的一员：它们由各自宿主的私有 adder 收集，
     * 结构元素根本不存在。角色 14（进水仓）就在这里——它占 {@code InputHatch} 槽靠的是门卫按名字问它，
     * 不能靠本方法。
     */
    @Test
    public void privateTargetsAreNotPartOfAnyElement() {
        assertFalse(HatchRoles.pe$roleInFamily(HatchRole.WATER_INTAKE, HatchElement.InputHatch));
        for (HatchRole role : HatchRole.values()) {
            if (role.target().standard()) continue;
            for (HatchElement element : HatchElement.values()) {
                assertFalse(
                    "私有族不该属于任何结构元素：" + role + " / " + element,
                    HatchRoles.pe$roleInFamily(role, element));
            }
        }
    }

    /** 空集与 null 都答 false，且不抛——注入方法在结构检查里跑，抛出去等于让一次检查死掉。 */
    @Test
    public void nothingRegisteredAnswersFalse() {
        assertFalse(HatchRoles.pe$anyRoleInFamily(r -> false, HatchElement.InputHatch));
        assertFalse(HatchRoles.pe$anyRoleInFamily(null, HatchElement.InputHatch));
        assertFalse(HatchRoles.pe$anyRoleInFamily(r -> true, null));
        assertFalse(HatchRoles.pe$roleInFamily(null, HatchElement.InputHatch));
        assertFalse(HatchRoles.pe$roleInFamily(HatchRole.MANUAL_FLUID_INPUT, null));
    }
}
