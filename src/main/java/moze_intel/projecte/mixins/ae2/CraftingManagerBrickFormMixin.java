package moze_intel.projecte.mixins.ae2;

import cpw.mods.fml.common.registry.GameRegistry;
import moze_intel.projecte.gameObjs.items.BrickForm;
import moze_intel.projecte.integration.dreamcraft.BrickFormSubstitutedGrid;
import moze_intel.projecte.utils.PELogger;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 让暗物质/红物质砖模板当木砖模板用：整张网格里只要出现一个本模组的砖模板，就用"把这个槽换成木砖模板"的副本网格再匹配一次，
 * 命中就把结果原样交回去。
 *
 * <p><b>为什么在 {@code findMatchingRecipe} 的入口做，而不是注册一批平行的配方。</b>消费木砖模板的配方不止本模组那一条：
 * GTNH 的 dreamcraft 有八条把木砖模板写进原料的合成台配方（原料带 wildcard damage 32767），别的整合包还会再加。逐条复制
 * 意味着每来一条新配方就要跟着抄一遍，抄漏了就是"这个包里能合成、那个包里不能"。换在匹配入口做替换，所有既有的、未来才加
 * 的、第三方注册的配方一律自动生效——它们的代码看到的就是一张写着木砖模板的普通网格。
 *
 * <p><b>为什么递归只有一层。</b>副本网格里的砖模板已经被换成木砖模板，所以这次重入在第 1 步的快速扫描就返回（副本里没有任何
 * {@link BrickForm}），不会再有第二层。这条链能断，靠的是"替换后的东西本身不是砖模板"：若解析到的 {@code dreamcraft} 物品
 * 竟是本模组的砖模板（名被顶掉、或整合包作者故意替换），重入就会无限递归，所以解析结果那里连 {@code instanceof BrickForm}
 * 一起挡掉。
 *
 * <p><b>为什么不许动真实网格。</b>匹配只是一次试探：同一个 tick 里 {@code findMatchingRecipe} 可能被调很多次，玩家最终点下
 * 合成之前，真实网格必须一直是玩家摆的那一张。合成消耗（{@code InventoryCrafting.decrStackSize}）与容器返还
 * （{@link BrickForm#getContainerItem} 的耐久扣减）全部由原版逻辑按真实网格走——往真实网格里写一个木砖模板，玩家手里的
 * 砖模板就会被换成木头的，耐久账和物品归属当场就错了。所以下面只读真实网格，写入的只有副本自己。
 *
 * <p><b>副本为什么要覆盖 {@code getStackInRowAndColumn}。</b>1.7.10 的 {@code InventoryCrafting} 没有宽/高取值方法
 * （{@code inventoryWidth} 是私有字段，源码 inventory/InventoryCrafting.java:11 与 :45-47），而有序配方正是按行/列
 * 查格子（item/crafting/ShapedRecipes.java:82 的 {@code checkMatch}）。若把副本的宽猜成某个定值，所有 3x3 以外的网格
 * （以及本来就不是正方形的那种）都会被按错误的行列映射读，匹配结果会静默地错。这里把副本的宽设成"槽位数、高 1"，只用来
 * 决定本地数组大小，行列查法则直接问真实网格要那一个格子，再把砖模板替换掉——副本因此不需要知道真实几何，也仍然是一份
 * 与真实网格无关的数据（拷贝，不是引用）。
 *
 * <p><b>为什么副本类是 {@code integration.dreamcraft.BrickFormSubstitutedGrid} 而不是本文件的嵌套类。</b>注入体合并进
 * {@code net.minecraft.item.crafting.CraftingManager} 之后才执行，它 {@code new} 一个声明在本包（mixin 包）里的类，
 * 对 Mixin 的 transformer 来说就是"直接引用 mixin 包内类型"，会抛 IllegalClassLoadError；私有嵌套类那版在实机上已经
 * 崩过一次（打开工作台即崩，日志干净）。放 {@code integration.*} 与 {@code integration.ae2.CarryN} 同一套理由。
 */
@Mixin(CraftingManager.class)
public class CraftingManagerBrickFormMixin {

    /** 木砖模板的宿主模组。名字取自 dreamcraft 的 {@code mcmod.info}，大小写照此。 */
    private static final String PE$WOODEN_FORM_MOD = "dreamcraft";
    /** 注册名带 {@code item.} 前缀：1.7.10 的 {@code GameRegistry.registerItem} 用的就是 unlocalizedName。 */
    private static final String PE$WOODEN_FORM_NAME = "item.WoodenBrickForm";
    /** 兜底：有的整合包用类名裸注册。 */
    private static final String PE$WOODEN_FORM_NAME_BARE = "WoodenBrickForm";

    /** 解析结果；{@code null} 表示没找到。 */
    private static Item pe$woodenFormItem;
    /** 解析是否已跑过——失败也要记住，否则每一张带砖模板的网格都会重新查一遍注册表。 */
    private static boolean pe$woodenFormAttempted;
    /** "已装上"那条日志是否打过，只用来保证它一辈子只有一行。 */
    private static boolean pe$woodenFormLogged;

    @Inject(method = "findMatchingRecipe", at = @At("HEAD"), cancellable = true)
    private void pe$substituteBrickForm(InventoryCrafting craftMatrix, World world, CallbackInfoReturnable<ItemStack> cir) {
        // 快速路径：这个方法跟着网格每一次变动跑，绝大多数调用里连一个砖模板都没有，成本必须只有几次 instanceof。
        boolean hasBrickForm = false;
        for (int slot = 0; slot < craftMatrix.getSizeInventory(); slot++) {
            if (BrickForm.isBrickForm(craftMatrix.getStackInSlot(slot))) {
                hasBrickForm = true;
                break;
            }
        }
        if (!hasBrickForm) return;

        Item woodenForm = pe$resolveWoodenForm();
        if (woodenForm == null || woodenForm instanceof BrickForm) return;

        ItemStack substituted = CraftingManager.getInstance()
                .findMatchingRecipe(new BrickFormSubstitutedGrid(craftMatrix, woodenForm), world);
        // 没命中就不 cancel：真实网格上的原版匹配必须照常跑，本模组自己那条"暗物质砖模板 + 8 红物质"配方还要靠它。
        if (substituted != null) cir.setReturnValue(substituted);
    }

    private static Item pe$resolveWoodenForm() {
        if (!pe$woodenFormAttempted) {
            pe$woodenFormAttempted = true;
            pe$woodenFormItem = GameRegistry.findItem(PE$WOODEN_FORM_MOD, PE$WOODEN_FORM_NAME);
            if (pe$woodenFormItem == null) {
                pe$woodenFormItem = GameRegistry.findItem(PE$WOODEN_FORM_MOD, PE$WOODEN_FORM_NAME_BARE);
            }
            // 实机取证：本 mixin 的失效方式是"静默不应用"（门卫那一侧答 false 就跳过，游戏照常启动），光看配方匹配不上
            // 分不清是没装上还是匹配错了。这一行让玩家拿着日志就能判定，而且只打一次，不做成每次刷屏。
            if (pe$woodenFormItem != null && !pe$woodenFormLogged) {
                pe$woodenFormLogged = true;
                PELogger.logInfo("Brick Form substitution armed: dreamcraft wooden form = "
                        + Item.itemRegistry.getNameForObject(pe$woodenFormItem));
            }
        }
        return pe$woodenFormItem;
    }
}
