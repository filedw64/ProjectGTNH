package moze_intel.projecte.gameObjs.container.arcane;

import moze_intel.projecte.gameObjs.container.ArcaneTransmutationContainer;
import moze_intel.projecte.gameObjs.container.inventory.ArcaneExtraInventory;
import moze_intel.projecte.gameObjs.container.inventory.TransmutationInventory;
import moze_intel.projecte.utils.EMCHelper;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;

import java.util.Set;

/**
 * 奥术转化桌的熔炼槽检索与熔炼结算。客户端用 pe$furnaceResult 做产物预览，服务端用 pe$search
 * 把「还没学到的产物」按 PE_SMELT_COST 扣 EMC 记进知识库。
 */
public final class PeArcaneSmelt {
	/**
	 * 每个学到的产物固定消耗的 EMC，与知识学习分开计价（熔炼一次可能一次学到多种产物）。
	 */
	public static final double PE_SMELT_COST = 64.0D;

	/**
	 * 客户端：熔炼槽里这件物品在原版熔炉里的产物，没有配方返回 null。
	 */
	public static ItemStack pe$furnaceResult(ItemStack input) {
		if (input == null || input.getItem() == null) return null;

		// 熔炉配方按「一件」登记，整堆传进去会让带数量的物品匹配不上
		ItemStack single = input.copy();
		single.stackSize = 1;

		ItemStack result = FurnaceRecipes.smelting().getSmeltingResult(single);
		// 配方表里的实例是全局共享的：直接交出去，谁改一次 stackSize 就写坏了整张熔炉配方表
		return result == null ? null : result.copy();
	}

	/**
	 * 服务端：扫描 4 个熔炼槽，把没学过的产物学进知识库并扣 EMC，返回本次实扣的 EMC 总额。
	 * 槽里的物品只是「样本」，全程只读，绝不消耗。
	 */
	public static double pe$search(EntityPlayer player, TransmutationInventory transmutation, ArcaneExtraInventory extra) {
		if (player == null || transmutation == null || extra == null || player.worldObj.isRemote) return 0.0D;

		// 知识库几千条，逐槽线性扫描会把一次点击拖成卡顿；口径与容器里的 NEI 摆料完全一致
		Set<String> knowledgeIndex = ArcaneTransmutationContainer.knowledgeIndexOf(player);
		double spent = 0.0D;

		for (int i = 0; i < ArcaneExtraInventory.MELT_COUNT; i++) {
			ItemStack input = extra.getStackInSlot(i);
			if (input == null) continue;

			ItemStack product = pe$furnaceResult(input);
			if (product == null) continue; // 没有原版熔炉配方
			if (!EMCHelper.doesItemHaveEmc(product) || EMCHelper.getEmcValue(product) <= 0) continue; // 产物没有 EMC，学了也造不出来
			if (ArcaneTransmutationContainer.isCreatableFromEmc(knowledgeIndex, product)) continue; // 已经学过，不收费

			// EMC 不够就整轮停下：跳过它去学后面更便宜的槽，等于偷换了「按槽序扣费」的顺序
			if (transmutation.emc < PE_SMELT_COST) break;

			transmutation.removeEmc(PE_SMELT_COST);
			transmutation.handleKnowledge(product.copy());
			spent += PE_SMELT_COST;

			// 同一种产物可能占两个槽，学完立刻进索引，第二个槽不能再收一次钱
			String key = ArcaneTransmutationContainer.knowledgeKey(ArcaneTransmutationContainer.cleanForKnowledge(product));
			if (key != null) knowledgeIndex.add(key);
		}

		return spent;
	}
}
