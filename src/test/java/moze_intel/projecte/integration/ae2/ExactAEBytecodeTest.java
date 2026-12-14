package moze_intel.projecte.integration.ae2;

import static org.junit.Assert.*;
import java.io.InputStream;
import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;

/** Checks the actual 695 dependency bytecode, including inherited generic interface call owners. */
public class ExactAEBytecodeTest {
    private static ClassNode read(String name) throws Exception {
        try (InputStream in = ExactAEBytecodeTest.class.getClassLoader().getResourceAsStream(name + ".class")) {
            assertNotNull(name, in);
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, 0);
            return node;
        }
    }
    private static void invocation(ClassNode node, String method, String owner, String name, String desc) {
        for (MethodNode m : node.methods) if (m.name.equals(method)) {
            for (AbstractInsnNode instruction : m.instructions.toArray()) if (instruction instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) instruction;
                if (call.owner.equals(owner) && call.name.equals(name) && call.desc.equals(desc)) return;
            }
        }
        fail(node.name + "." + method + " missing " + owner + "." + name + desc);
    }
    @Test public void neiDispatchesReleaseAndClickDropCallbacks() throws Exception {
        invocation(read("codechicken/nei/guihook/GuiContainerManager"), "mouseUp",
                "codechicken/nei/guihook/IContainerInputHandler", "onMouseUp",
                "(Lnet/minecraft/client/gui/inventory/GuiContainer;III)V");
        invocation(read("codechicken/nei/PanelWidget"), "handleGUIContainerClick",
                "codechicken/nei/api/INEIGuiHandler", "handleDragNDrop",
                "(Lnet/minecraft/client/gui/inventory/GuiContainer;IILnet/minecraft/item/ItemStack;I)Z");
    }

    @Test public void mountAndDiffNegationTargetsMatch695() throws Exception {
        ClassNode platform = read("appeng/util/Platform");
        String desc = "(J)Lappeng/api/storage/data/IAEStack;";
        invocation(platform, "postChanges", "appeng/api/storage/data/IAEItemStack", "setStackSize", desc);
        invocation(platform, "postChanges", "appeng/api/storage/data/IAEFluidStack", "setStackSize", desc);
        invocation(platform, "postListChanges", "appeng/api/storage/data/IAEStack", "setStackSize", desc);
    }
    @Test public void bothInsertPowerCalculationsMatchRedirectTarget() throws Exception {
        ClassNode platform = read("appeng/util/Platform");
        int calls = 0;
        for (MethodNode method : platform.methods) if (method.name.equals("poweredInsert")) {
            for (AbstractInsnNode instruction : method.instructions.toArray()) if (instruction instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) instruction;
                if (call.owner.equals("appeng/util/Platform") && call.name.equals("ceilDiv")
                        && call.desc.equals("(JJ)J")) calls++;
            }
        }
        assertEquals("Simulation and modulation must both use the overflow-safe redirect", 2, calls);
    }
    @Test public void overlayTargetMatches695() throws Exception {
        invocation(read("appeng/client/render/AppEngRenderItem"), "renderItemOverlayIntoGUI",
                "appeng/client/render/StackSizeRenderer", "drawStackSize",
                "(IIJLnet/minecraft/client/gui/FontRenderer;Lappeng/api/config/TerminalFontSize;)V");
    }
    @Test public void copyAndStorageMethodsExistWithExactDescriptors() throws Exception {
        String[] types = {"Item", "Fluid"};
        for (String type : types) {
            ClassNode stack = read("appeng/util/item/AE" + type + "Stack");
            assertTrue(stack.methods.stream().anyMatch(m -> m.name.equals("copy")
                    && m.desc.equals("()Lappeng/api/storage/data/IAE" + type + "Stack;")));
        }
    }
}
