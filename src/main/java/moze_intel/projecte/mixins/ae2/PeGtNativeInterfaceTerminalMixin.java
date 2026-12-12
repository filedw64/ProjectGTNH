package moze_intel.projecte.mixins.ae2;

import appeng.api.config.SecurityPermissions;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.util.IInterfaceViewable;
import appeng.container.AEBaseContainer;
import appeng.container.implementations.ContainerInterfaceTerminal;
import appeng.core.sync.network.NetworkHandler;
import appeng.core.sync.packets.PacketInterfaceTerminalUpdate;
import appeng.helpers.InventoryAction;
import moze_intel.projecte.integration.ae2.NativeHatchTerminal;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.player.InventoryPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ContainerInterfaceTerminal.class, remap = false)
public abstract class PeGtNativeInterfaceTerminalMixin extends AEBaseContainer {
    @Shadow private IActionHost anchor;
    @Unique private NativeHatchTerminal pe$hatches;

    private PeGtNativeInterfaceTerminalMixin(InventoryPlayer inventory, Object target) {
        super(inventory, target);
    }

    @Redirect(method = "updateList", at = @At(value = "INVOKE",
            target = "Lappeng/api/util/IInterfaceViewable;shouldDisplay()Z"), require = 1)
    private boolean pe$useNativeTracker(IInterfaceViewable machine) {
        return !NativeHatchTerminal.handles(machine) && machine.shouldDisplay();
    }

    // The production 695 jar overrides func_75142_b. Development jars use its MCP name.
    @Inject(method = {"detectAndSendChanges()V", "func_75142_b()V"}, at = @At("RETURN"), require = 1)
    private void pe$sendHatches(CallbackInfo ci) {
        if (!(getPlayerInv().player instanceof EntityPlayerMP player)) return;
        IGridNode terminal = anchor.getActionableNode();
        if (terminal == null || !terminal.isActive() || terminal.getGrid() == null) {
            if (pe$hatches != null) pe$hatches.disconnected();
            return;
        }
        if (pe$hatches == null) pe$hatches = new NativeHatchTerminal();
        PacketInterfaceTerminalUpdate update = pe$hatches.refresh(terminal.getGrid());
        if (update != null) {
            update.encode();
            NetworkHandler.instance.sendTo(update, player);
        }
    }

    @Inject(method = "doAction", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$editHatch(EntityPlayerMP player, InventoryAction action, int slot, long id, CallbackInfo ci) {
        if (!NativeHatchTerminal.isHatchId(id)) return;
        ci.cancel();
        IGridNode terminal = anchor.getActionableNode();
        if (pe$hatches != null && player.openContainer == (Object) this && player == getPlayerInv().player
                && isValidContainer() && terminal != null && terminal.isActive() && terminal.getGrid() != null
                && hasAccess(SecurityPermissions.BUILD, true)) {
            pe$hatches.act(terminal.getGrid(), player, action, slot, id);
        }
        updateHeld(player);
    }
}
