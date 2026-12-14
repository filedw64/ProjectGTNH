package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.io.InputStream;
import java.util.EnumSet;
import java.util.Set;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/** Gate tests plus compiled wiring checks; actual GT constructors require a bootstrapped game. */
public class PeNyarSubnetTest {
    @Test public void onlySubnetSwitchSuppliesBothInputChannelsAndBothOutputs() {
        final Set<HatchRole> io = EnumSet.of(HatchRole.DUAL_INPUT_ME, HatchRole.ME_OUTPUT_BUS, HatchRole.ME_OUTPUT_HATCH);
        for (HatchRole role : HatchRole.values()) {
            assertEquals(role.name(), io.contains(role), PeNyarNet.effective(role, false, true));
            assertEquals(role.name(), role != HatchRole.PATTERN_INPUT, PeNyarNet.effective(role, true, true));
            assertEquals(role.name(), io.contains(role) || role == HatchRole.PATTERN_INPUT, PeNyarNet.managed(role, true));
        }
    }

    @Test public void leavingSubnetRestoresEveryStandaloneSwitch() {
        for (HatchRole role : HatchRole.values()) {
            assertFalse(PeNyarNet.managed(role, false));
            for (boolean original : new boolean[] { false, true }) {
                PeNyarNet.effective(role, original, true);
                assertEquals(original, PeNyarNet.effective(role, original, false));
            }
        }
    }

    @Test public void emptyFilterSlotsKeepBothMarginsAcrossSaves() {
        PeNyarFilter filter = new PeNyarFilter();
        filter.pe$keepItem(8, 12345L);
        filter.pe$keepFluid(0, 777L);
        final NBTTagCompound saved = new NBTTagCompound();
        filter.pe$writeNBT(saved);
        filter = new PeNyarFilter();
        filter.pe$readNBT(saved);
        assertEquals(12345L, filter.pe$keepItem(8));
        assertEquals(777L, filter.pe$keepFluid(0));
        assertNull(filter.pe$item(8));
        assertNull(filter.pe$fluid(0));
        assertFalse(filter.pe$isBlank());
        filter.pe$readNBT(new NBTTagCompound());
        assertTrue(filter.pe$isBlank());
    }

    @Test public void groupedInputsUseNormalGtListsWithASingleSettlementOwner() throws Exception {
        MethodNode attach = method("PeNyarInputs", "attach");
        assertTrue(reads(attach, "mInputBusses"));
        assertTrue(reads(attach, "mInputHatches"));
        assertFalse(reads(attach, "mDualInputHatches"));
        assertEquals(1, calls(method("PeInputRouting", "sync"), "PeNyarInputs", "attach"));
        assertEquals(1, calls(method("PeNyarInputs$Items", "startRecipeProcessing"), "MTEHatchStockingInputPort", "pe$beginRecipe"));
        assertEquals(1, calls(method("PeNyarInputs$Items", "endRecipeProcessing"), "MTEHatchStockingInputPort", "pe$endRecipe"));
        assertEquals(1, calls(method("PeNyarInputs$Items", "getStackInSlot"), "MTEHatchStockingInputPort", "pe$nyarItemAt"));
        assertEquals(1, calls(method("PeNyarInputs$Fluids", "getStoredFluid"), "MTEHatchStockingInputPort", "pe$nyarFluids"));
    }

    @Test public void groupedOrdinaryAndBulkOutputsReachThePool() throws Exception {
        assertEquals(1, calls(method("MTEHatchProjectEBase", "pe$storePartial"), "MTEHatchProjectEBase", "pe$nyarStoreItem"));
        assertEquals(1, calls(method("MTEHatchOutputMEPort", "fill"), "MTEHatchProjectEBase", "pe$nyarStoreFluid"));
        assertEquals(1, calls(method("MTEHatchOutputMEPort", "tryFillAE"), "MTEHatchProjectEBase", "pe$nyarStoreFluid"));
        assertEquals(1, calls(method("MTEHatchProjectEBase", "pe$storeBulk", "Ljava/math/BigInteger;"), "PeNyarPool", "pe$storeItem"));
        assertEquals(1, calls(method("MTEHatchOutputMEPort", "pe$storeBulk", "Ljava/math/BigInteger;"), "PeNyarPool", "pe$storeFluid"));
        assertEquals(1, calls(method("MTEHatchProjectEBase", "onPostTick"), "PeNyarOperations", "tick"));
    }

    @Test public void fillSimulationCannotDepositAndRealFillDepositsExactlyOnce() {
        final int[] writes = { 0 };
        for (boolean fill : new boolean[] { false, false, true }) {
            int accepted = PeNyarNet.fill(1000, fill, simulate -> {
                if (!simulate) writes[0]++;
                return true;
            });
            assertEquals(1000, accepted);
            assertEquals(fill ? 1 : 0, writes[0]);
        }
        assertEquals(0, PeNyarNet.fill(1000, true, simulate -> false));
        assertEquals(0, PeNyarNet.fill(0, true, simulate -> { throw new AssertionError(); }));
    }

    private static MethodNode method(String type, String name, String... descriptorParts) throws Exception {
        final ClassNode node = new ClassNode();
        try (InputStream stream = PeNyarSubnetTest.class.getResourceAsStream(type + ".class")) {
            assertNotNull(type, stream);
            new ClassReader(stream).accept(node, 0);
        }
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && (descriptorParts.length == 0 || method.desc.contains(descriptorParts[0]))) return method;
        }
        throw new AssertionError(type + "." + name);
    }

    private static boolean reads(MethodNode method, String field) {
        for (AbstractInsnNode op : method.instructions.toArray()) {
            if (op instanceof FieldInsnNode access && access.name.equals(field)) return true;
        }
        return false;
    }

    private static int calls(MethodNode method, String type, String name) {
        int count = 0;
        for (AbstractInsnNode op : method.instructions.toArray()) {
            if (op instanceof MethodInsnNode call && call.owner.endsWith("/" + type) && call.name.equals(name)) count++;
        }
        return count;
    }
}
