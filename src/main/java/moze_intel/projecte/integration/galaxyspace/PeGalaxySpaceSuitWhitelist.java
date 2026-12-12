package moze_intel.projecte.integration.galaxyspace;

import java.lang.reflect.Field;
import java.util.List;

import net.minecraft.item.Item;

import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.utils.PELogger;

/**
 * <b>GalaxySpace 宇航服白名单的反射兜底——不依赖任何模组、也不依赖 mixin 一定生效。</b>
 *
 * <p>正常路径是 {@code mixins.galaxyspace.PeGalaxySpaceSuitMixin} 在 GS 自己的
 * {@code registerValidSpaceSuits()} 末尾追加宝石四件。但 mixin 这条路有一类无法在这里验证的失效方式：
 * {@code IMixinConfigPlugin.shouldApplyMixin} 的判定、mixin 配置的准备时机、目标类加载顺序，任何一处不如预期都会
 * 变成"mixin 静默不应用"——游戏不报错，玩家只是发现宇航服能力没了。</p>
 *
 * <p>这个类就是那条兜底线。它由 {@code Integration.init()}（FML 的 {@code postInit}）调用，那时所有模组的
 * {@code init} 都已跑完，GS 的四个名单一定已经建好，所以"晚"不是问题。全程反射：{@code Class.forName} 问
 * "这个类在不在"，在就取四个 {@code public static List<Item>} 字段、缺啥补啥；不在就返回 false，一个字节都不写。
 * 因此它和 mixin 一样不会给本模组增加任何运行期依赖。</p>
 *
 * <p><b>两条路都跑不会重复。</b>追加前都做 {@code contains} 判重，谁先到都一样：mixin 先到，这里就是四次空转；
 * mixin 没应用，这里补上。本类不打印任何正常路径日志，只有字段读写真的失败时才 warn。</p>
 */
public final class PeGalaxySpaceSuitWhitelist {

    /** GalaxySpace 的名单持有者。 */
    private static final String HANDLER_CLASS = "galaxyspace.core.handler.GSSpaceSuitHandler";

    /** 四个名单的字段名，顺序与 {@link #gemArmorPieces()} 一一对应。 */
    private static final String[] LIST_FIELDS = {
        "validSpaceSuitHelmets",
        "validSpaceSuitChestPlates",
        "validSpaceSuitLeggings",
        "validSpaceSuitBoots"
    };

    private PeGalaxySpaceSuitWhitelist() {}

    /** 与 {@link #LIST_FIELDS} 同序的宝石四件。物品是静态字段，访问即触发 {@code ObjHandler} 的类初始化。 */
    private static Item[] gemArmorPieces() {
        return new Item[] { ObjHandler.gemHelmet, ObjHandler.gemChest, ObjHandler.gemLegs, ObjHandler.gemFeet };
    }

    /**
     * 把宝石四件补进 GS 的四个名单。
     *
     * @return 四个名单全部确认包含对应宝石甲时 true；GS 不在、字段改名、类型不符时 false（不抛异常）
     */
    @SuppressWarnings("unchecked")
    public static boolean apply() {
        if (!ProjectEConfig.gemArmorSpacesuit) return false;

        final Class<?> handler;
        try {
            handler = Class.forName(HANDLER_CLASS);
        } catch (ClassNotFoundException | LinkageError absent) {
            // GS 没装：这正是"自动失效"的正确形态，不是错误，所以不打警告。
            return false;
        }

        final Item[] pieces = gemArmorPieces();
        boolean all = true;

        for (int i = 0; i < LIST_FIELDS.length; i++) {
            final Item piece = pieces[i];
            if (piece == null) {
                PELogger.logWarn("[GemArmor] GalaxySpace 白名单：宝石护甲物品尚未创建，%s 跳过", LIST_FIELDS[i]);
                all = false;
                continue;
            }

            try {
                final Field field = handler.getDeclaredField(LIST_FIELDS[i]);
                field.setAccessible(true);
                final Object value = field.get(null);

                if (!(value instanceof List)) {
                    PELogger.logWarn("[GemArmor] GalaxySpace 白名单：%s 不是 List（实际 %s），兜底跳过",
                        LIST_FIELDS[i], value == null ? "null" : value.getClass().getName());
                    all = false;
                    continue;
                }

                final List<Object> list = (List<Object>) value;
                if (!list.contains(piece)) list.add(piece);
            } catch (NoSuchFieldException | IllegalAccessException | RuntimeException failed) {
                PELogger.logWarn("[GemArmor] GalaxySpace 白名单：读写 %s 失败（%s），兜底跳过", LIST_FIELDS[i], failed);
                all = false;
            }
        }

        return all;
    }
}
