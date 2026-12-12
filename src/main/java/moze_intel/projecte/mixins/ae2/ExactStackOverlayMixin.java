package moze_intel.projecte.mixins.ae2;

import appeng.api.config.TerminalFontSize;
import appeng.api.storage.data.IAEItemStack;
import appeng.client.render.AppEngRenderItem;
import appeng.client.render.StackSizeRenderer;
import moze_intel.projecte.integration.ae2.ExactAmounts;
import net.minecraft.client.gui.FontRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = AppEngRenderItem.class, remap = false)
public abstract class ExactStackOverlayMixin {
    @Shadow private IAEItemStack aeStack;
    @Redirect(method = "renderItemOverlayIntoGUI", at = @At(value = "INVOKE",
            target = "Lappeng/client/render/StackSizeRenderer;drawStackSize(IIJLnet/minecraft/client/gui/FontRenderer;Lappeng/api/config/TerminalFontSize;)V", remap = false), remap = true, require = 1)
    private void pe$draw(int x, int y, long value, FontRenderer font, TerminalFontSize size) {
        if (aeStack != null && !ExactAmounts.fits(ExactAmounts.get(aeStack)))
            StackSizeRenderer.drawStackSize(x, y, ExactAmounts.format(aeStack), font, size);
        else StackSizeRenderer.drawStackSize(x, y, value, font, size);
    }
}
