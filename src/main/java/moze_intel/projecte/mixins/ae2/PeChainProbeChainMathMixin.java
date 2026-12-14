package moze_intel.projecte.mixins.ae2;

import java.util.List;
import java.util.Set;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import moze_intel.projecte.integration.NEI.PeChainProbe;

/** 取证：NEI 合成链的输入与结论。只读，不改返回值。 */
@Mixin(targets = "codechicken.nei.recipe.chain.RecipeChainMath", remap = false)
public class PeChainProbeChainMathMixin {

    @Inject(method = "of", at = @At("RETURN"), require = 1)
    private static void pe$probeOf(List<?> items, Set<?> recipes, CallbackInfoReturnable<Object> cir) {
        try {
            PeChainProbe.snapshotOnce();
            PeChainProbe.beginTimeline();
            StringBuilder in = new StringBuilder(512);
            if (items != null) {
                int n = 0;
                for (Object o : items) {
                    if (n++ >= 64) break;
                    in.append('{');
                    try {
                        Object st = o.getClass().getMethod("getItemStack").invoke(o);
                        in.append(PeChainProbe.stack((net.minecraft.item.ItemStack) st));
                        try {
                            Object amt = o.getClass().getMethod("getAmount").invoke(o);
                            in.append("|amt=").append(amt);
                        } catch (Throwable ignored) {}
                    } catch (Throwable t) {
                        in.append("err:").append(t.getClass().getSimpleName());
                    }
                    in.append('}');
                }
            }
            Object math = cir.getReturnValue();
            String out = "n/a";
            String miss = "n/a";
            if (math != null) {
                try {
                    Object or = math.getClass().getField("outputRecipes").get(math);
                    out = or == null ? "null" : or.toString();
                } catch (Throwable t) {
                    out = "err";
                }
                try {
                    Object m = math.getClass().getMethod("getMissedItems").invoke(math);
                    miss = m == null ? "null" : m.toString();
                } catch (Throwable t) {
                    miss = "err";
                }
            }
            PeChainProbe.kv("C", "bookmarks=" + in, "recipeSetSize=" + (recipes == null ? -1 : recipes.size()),
                "outputRecipes=" + out, "missed=" + miss);
        } catch (Throwable ignored) {}
    }
}
