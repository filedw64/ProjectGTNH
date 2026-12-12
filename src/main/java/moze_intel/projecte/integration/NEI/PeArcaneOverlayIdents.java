package moze_intel.projecte.integration.NEI;

import gregtech.api.recipe.RecipeCategory;

import java.util.ArrayList;
import java.util.List;

/**
 * GT 配方类别 id 的守卫类：注解里的 gregtech 类型只出现在方法体内，类本身没有 gregtech 的字段、父类或接口，
 * 所以它只在 {@code Loader.isModLoaded("gregtech")} 成立后才可能被解析。
 * <p>
 * 为什么需要这一层：{@code gregtech} 是 compileOnly，整合包里没有 GT 时本类一旦被别的类的静态成员引用就会在
 * 类解析阶段抛 {@code NoClassDefFoundError}；把引用关进独立类、再由调用点用 try/catch(Throwable) 兜住，
 * 没 GT 的环境就只是少注册几条，不会让 NEI 集成整体起不来。
 * <p>
 * 数据源选 {@code RecipeCategory.ALL_RECIPE_CATEGORIES} 而不是 {@code RecipeMaps} 的静态字段：前者才是
 * GTNEIDefaultHandler 取 ident 的那个注册表 —— {@code GTNEIDefaultHandler.getOverlayIdentifier()} 直接读
 * {@code recipeCategory.unlocalizedName}（GT5-Unofficial-5.09.51.482，{@code javap -c} 已复核），
 * 而其它模组往 GT 的 RecipeMap 上挂的类别也在这张表里，不会漏。
 */
public final class PeArcaneOverlayIdents {

	/**
	 * 全部 GT 配方类别 id。返回空表表示这份 GT 没建过类别（或表结构变了），调用方按「只注册非 GT 的 ident」降级。
	 */
	public static List<String> gtRecipeCategoryIdents() {
		List<String> idents = new ArrayList<>();
		for (RecipeCategory category : RecipeCategory.ALL_RECIPE_CATEGORIES.values()) {
			if (category == null || category.unlocalizedName == null) continue;
			idents.add(category.unlocalizedName);
		}
		return idents;
	}

	private PeArcaneOverlayIdents() {}
}
