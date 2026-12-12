package moze_intel.projecte.integration.ae2;

import static org.junit.Assert.*;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.LdcInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;

/** Inspects compiled wiring because AE2 is compileOnly on the release test classpath. */
public class ChamberPatternBrowserTest {
    private static MethodNode method(String owner, String name) throws Exception {
        try (InputStream input = ChamberPatternBrowserTest.class.getResourceAsStream(owner + ".class")) {
            assertNotNull(owner, input);
            ClassNode cls = new ClassNode();
            new ClassReader(input).accept(cls, 0);
            for (MethodNode method : cls.methods) if (method.name.equals(name)) return method;
            throw new AssertionError(owner + "." + name);
        }
    }

    private static List<String> calls(String owner, String name) throws Exception {
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode instruction : method(owner, name).instructions.toArray()) {
            if (instruction instanceof MethodInsnNode) calls.add(((MethodInsnNode) instruction).name);
        }
        return calls;
    }

    @Test public void discoveryKeepsBlockAndPartAlongsideExactlyTheTwoChambers() throws Exception {
        List<String> allowed = new ArrayList<>();
        for (AbstractInsnNode instruction : method("ChamberPatternSlots", "supports").instructions.toArray()) {
            if (instruction instanceof LdcInsnNode) allowed.add((String) ((LdcInsnNode) instruction).cst);
        }
        assertEquals(2, allowed.size());
        assertTrue(allowed.contains("moze_intel.projecte.integration.gt.MTEHatchRedMatterUltimate"));
        assertTrue(allowed.contains("moze_intel.projecte.integration.gt.MTEHatchPanGalactic"));
        List<String> gather = calls("TerminalContainer", "collectInterfaces");
        for (String method : new String[] {"getMachinesClasses", "supports", "getMachines", "getMachine", "block", "part", "viewable"})
            assertTrue(method, gather.contains(method));
    }

    @Test public void transactionsUseTheHostRevisionAndOrdinaryInterfacesKeepTheirInventory() throws Exception {
        List<String> clicks = calls("ChamberPatternSlots", "click");
        assertEquals(2, java.util.Collections.frequency(clicks, "replace"));
        assertFalse(clicks.contains("setInventorySlotContents"));
        assertTrue(clicks.indexOf("replace") < clicks.indexOf("setItemStack"));
        List<String> uploads = calls("PatternUploader", "deposit");
        assertTrue(uploads.indexOf("onGrid") < uploads.indexOf("mayBuild"));
        assertTrue(uploads.indexOf("mayBuild") < uploads.indexOf("replace"));
        assertTrue(uploads.contains("setInventorySlotContents"));
        assertTrue(calls("TerminalContainer$InterfaceRef", "replace").contains("pe$replaceTerminalPattern"));
        List<String> inventory = calls("TerminalContainer$InterfaceRef", "patterns");
        assertTrue(inventory.contains("shouldDisplay"));
        assertTrue(inventory.contains("getInterfaceDuality"));
    }

    @Test public void liveTargetGuardsAndOptimizationOptOutApplyToChambers() throws Exception {
        List<String> discover = calls("TerminalContainer$InterfaceRef", "viewable");
        for (String method : new String[] {"shouldDisplay", "getTileEntity", "getPatterns", "rows", "rowSize", "attached", "onGrid"})
            assertTrue(method, discover.contains(method));
        List<String> usable = calls("TerminalContainer$InterfaceRef", "usable");
        assertTrue(usable.contains("attached") && usable.contains("onGrid") && usable.contains("mayBuild"));
        assertTrue(calls("TerminalContainer", "multiplyPatterns").contains("allowsPatternOptimization"));
        assertTrue(calls("TerminalContainer", "patternSlots").contains("allowsPatternOptimization"));
    }

    @Test public void clickUsesTheAbsoluteSlotAndTransfersOneTaggedPatternFromTheCursor() {
        InventoryBasic patterns = new InventoryBasic("patterns", false, 576);
        InventoryPlayer player = new InventoryPlayer(null);
        ItemStack stack = new ItemStack(new Item(), 4);
        stack.setTagCompound(new NBTTagCompound());
        stack.getTagCompound().setString("recipe", "legacy");
        player.setItemStack(stack);
        ChamberPatternSlots.Replace edit = (slot, expected, replacement) -> {
            if (!ItemStack.areItemStacksEqual(patterns.getStackInSlot(slot), expected)) return false;
            patterns.setInventorySlotContents(slot, replacement);
            return true;
        };
        assertTrue(ChamberPatternSlots.click(patterns, 575, "", player, edit));
        assertEquals(3, player.getItemStack().stackSize);
        assertEquals(1, patterns.getStackInSlot(575).stackSize);
        assertNull(patterns.getStackInSlot(0));
        assertFalse(ChamberPatternSlots.click(patterns, 575, "one", player, edit));
        player.setItemStack(null);
        assertTrue(ChamberPatternSlots.click(patterns, 575, "", player, edit));
        assertNull(patterns.getStackInSlot(575));
        assertEquals("legacy", player.getItemStack().getTagCompound().getString("recipe"));
    }

    @Test public void staleWriteStaleTakeAndInvisibleSlotLeaveBothInventoriesAlone() {
        InventoryBasic patterns = new InventoryBasic("patterns", false, 9);
        InventoryPlayer player = new InventoryPlayer(null);
        ItemStack held = new ItemStack(new Item(), 3);
        player.setItemStack(held);
        assertFalse(ChamberPatternSlots.click(patterns, 8, "one", player, (s, a, b) -> false));
        assertSame(held, player.getItemStack());
        assertEquals(3, held.stackSize);
        assertNull(patterns.getStackInSlot(8));
        assertFalse(ChamberPatternSlots.click(patterns, 9, "", player, (s, a, b) -> { throw new AssertionError(); }));
        patterns.setInventorySlotContents(8, held);
        player.setItemStack(null);
        assertFalse(ChamberPatternSlots.click(patterns, 8, "take", player, (s, a, b) -> false));
        assertNull(player.getItemStack());
        assertSame(held, patterns.getStackInSlot(8));
    }

    @Test public void fullBackpackRefusesShiftTakeBeforeChangingTheHatch() {
        InventoryBasic patterns = new InventoryBasic("patterns", false, 9);
        InventoryPlayer player = new InventoryPlayer(null);
        Item item = new Item();
        ItemStack existing = new ItemStack(item);
        patterns.setInventorySlotContents(4, existing);
        for (int i = 0; i < player.mainInventory.length; i++) player.mainInventory[i] = new ItemStack(item, 64);
        assertFalse(ChamberPatternSlots.click(patterns, 4, "take", player, (slot, a, b) -> { throw new AssertionError(); }));
        assertSame(existing, patterns.getStackInSlot(4));
        assertNull(player.getItemStack());
    }
}
