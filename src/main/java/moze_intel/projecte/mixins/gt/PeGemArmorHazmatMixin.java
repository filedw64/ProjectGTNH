package moze_intel.projecte.mixins.ae2;

import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;

import gregtech.api.hazards.Hazard;
import gregtech.api.hazards.IHazardProtector;
import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.gameObjs.items.armor.GemArmorBase;

/**
 * <b>把 GT5-Unofficial 的防化服接口挂到宝石套装基类上——运行期零硬依赖的写法。</b>
 *
 * <h2>为什么不能直接写在 GemArmorBase 的 implements 上</h2>
 * 那是最早的写法，代价是：{@code class GemArmorBase implements IHazardProtector} 的 {@code implements} 子句
 * 属于<b>类链接期</b>必须解析的类型。GT5U 不在时 JVM 在加载 GemArmorBase 的那一刻就抛
 * {@code NoClassDefFoundError: gregtech/api/hazards/IHazardProtector}，整个模组起不来——不是"防化服失效"，
 * 是"ProjectE 崩了"。而 {@code @Optional.Interface} 救不了：1.7.10 的 FML 根本不处理那个注解（整个 FML jar
 * 里没有任何类引用 {@code cpw.mods.fml.common.Optional}），它只是标注。
 *
 * <p>改成把接口<b>混合</b>进目标类之后，{@code GemArmorBase} 自己的字节码里一个 {@code gregtech.*} 都没有，
 * GT 缺席时本类也不会被定义（{@code AEMixinPlugin.shouldApplyMixin} 的判定答 false），于是"没有 GT 就没有防化服，
 * 但模组照常启动"。GT 在场时效果与直接 implements 完全等价：{@code HazardProtection.protectsAgainstHazard} 里的
 * {@code item instanceof IHazardProtector} 看的是运行时类型，而接口是加载期合进目标类的。
 *
 * <h2>判定语义</h2>
 * 单件声明"对任意一类危害都提供防护"，<b>不</b>在这里判断是否穿了全套：GT 的
 * {@code isWearingFullHazmatAgainst} 会遍历 1~4 号护甲槽，任一槽 {@code protectsAgainstHazard} 为 false 就直接
 * return false，四件都为真才判定为全套防化服。换句话说"全套才生效"由 GT 的循环保证，本方法只回答"这一件本身
 * 能不能挡住这类危害"——与 GT 给 IC2 防化服写的 {@code MixinIc2Hazmat} 一致。
 *
 * <p>对全部枚举值返回 true 而不是挑几项：本工程钉的 5.09.51.482 里 {@link Hazard} 只有 BIOLOGICAL / FROST / HEAT /
 * RADIOLOGICAL / ELECTRICAL / GAS 六项，全是防化服该挡的；5.09.52.x 多出来的 {@code SPACE} 也一并算进来，
 * 正好让 GalaxySpace 侧的宇航服判定同样成立（GS 1.1.139 的 {@code checkHazardProtection} 正是问
 * {@code protectsAgainst(stack, Hazard.SPACE)}）。
 *
 * <p>{@code gemArmorHazmat} 关掉时返回 false，GT 那边就当作没穿防化服，与"没有这项能力"一致。
 */
@Mixin(value = GemArmorBase.class, remap = false)
public abstract class PeGemArmorHazmatMixin implements IHazardProtector {

    @Override
    public boolean protectsAgainst(ItemStack itemStack, Hazard hazard) {
        return ProjectEConfig.gemArmorHazmat && hazard != null;
    }
}
