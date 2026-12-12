package moze_intel.projecte.integration.ae2;

import static org.junit.Assert.*;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import appeng.api.config.SortDir;
import appeng.api.storage.data.IAEItemStack;
import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.FieldInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;

/**
 * AE2's terminal sorted {@code SortOrder.AMOUNT} with {@code ItemSorters.CONFIG_BASED_SORT_BY_SIZE}, whose key is the
 * saturating {@code getStackSize()}: every count above {@code Long.MAX_VALUE} is the same key, so that group kept list
 * order. These tests pin that target in the real bytecode and prove the exact comparison resolves only those ties.
 */
public class ExactSortOrderTest {
    private static final String SORTERS = "appeng/util/ItemSorters";
    private static final String SIZE_FIELD = "CONFIG_BASED_SORT_BY_SIZE";
    private static final String SORTS = "appeng/api/config/SortOrder";
    private static final String COMPARATOR = "Ljava/util/Comparator;";

    private static ClassNode read(String name) throws Exception {
        try (InputStream in = ExactSortOrderTest.class.getClassLoader().getResourceAsStream(name + ".class")) {
            assertNotNull(name, in);
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, 0);
            return node;
        }
    }

    private static MethodNode method(ClassNode node, String name) {
        for (MethodNode candidate : node.methods) if (candidate.name.equals(name)) return candidate;
        fail(node.name + " has no " + name);
        return null;
    }

    private static int field(MethodNode method, String owner, String name, String desc) {
        AbstractInsnNode[] instructions = method.instructions.toArray();
        for (int i = 0; i < instructions.length; i++) if (instructions[i] instanceof FieldInsnNode) {
            FieldInsnNode read = (FieldInsnNode) instructions[i];
            if (read.owner.equals(owner) && read.name.equals(name) && read.desc.equals(desc)) return i;
        }
        return -1;
    }

    /** The single count-sort hook: updateView reads the size comparator once, inside the AMOUNT branch, and sorts with it. */
    @Test public void terminalAmountBranchSortsWithTheSizeSorter() throws Exception {
        MethodNode updateView = method(read("appeng/client/me/ItemRepo"), "updateView");
        int amount = field(updateView, SORTS, "AMOUNT", "L" + SORTS + ";");
        int size = field(updateView, SORTERS, SIZE_FIELD, COMPARATOR);
        assertTrue("SortOrder.AMOUNT is not compared in updateView", amount >= 0);
        assertTrue("updateView does not read " + SIZE_FIELD, size >= 0);
        assertTrue("the size sorter must be read by the AMOUNT branch", amount < size);
        AbstractInsnNode[] instructions = updateView.instructions.toArray();
        MethodInsnNode sort = null;
        for (int i = size + 1; i < instructions.length && sort == null; i++)
            if (instructions[i] instanceof MethodInsnNode) sort = (MethodInsnNode) instructions[i];
        assertNotNull("the size sorter is never used", sort);
        assertEquals("java/util/ArrayList", sort.owner);
        assertEquals("sort", sort.name);
        assertEquals("(Ljava/util/Comparator;)V", sort.desc);
    }

    /** require = 1 on the redirect is only safe while the whole repo class reads that field once. */
    @Test public void theSizeSorterIsReadOnceInTheWholeRepo() throws Exception {
        ClassNode repo = read("appeng/client/me/ItemRepo");
        // The redirect reads these two through @Shadow, and a mixin registered from the plugin is never checked by the
        // annotation processor, so their names and descriptors are pinned here instead.
        assertTrue(repo.fields.stream().anyMatch(f -> f.name.equals("view") && f.desc.equals("Ljava/util/ArrayList;")));
        assertTrue(repo.fields.stream().anyMatch(
                f -> f.name.equals("sortSrc") && f.desc.equals("Lappeng/client/gui/widgets/ISortSource;")));
        int reads = 0;
        for (MethodNode method : repo.methods)
            for (AbstractInsnNode instruction : method.instructions.toArray()) if (instruction instanceof FieldInsnNode) {
                FieldInsnNode read = (FieldInsnNode) instruction;
                if (read.owner.equals(SORTERS) && read.name.equals(SIZE_FIELD)) reads++;
            }
        assertEquals(1, reads);
        assertTrue(read(SORTERS).fields.stream().anyMatch(f -> f.name.equals(SIZE_FIELD) && f.desc.equals(COMPARATOR)));
        assertTrue(read("appeng/api/storage/data/IAEStack").methods.stream()
                .anyMatch(m -> m.name.equals("getStackSize") && m.desc.equals("()J")));
    }

    /** Mirrors {@code ItemSorters.lambda$static$2}: {@code Long.compare(b, a) * SortDir.sortHint} over the saturated long. */
    private static int vanilla(IAEItemStack left, IAEItemStack right, int hint) {
        return Long.compare(right.getStackSize(), left.getStackSize()) * hint;
    }

    private static IAEItemStack exactStack(BigInteger exact) {
        return (IAEItemStack) Proxy.newProxyInstance(ExactSortOrderTest.class.getClassLoader(),
                new Class<?>[] {IAEItemStack.class, ExactAEStack.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "pe$getExactSize": return exact;
                        case "getStackSize": return ExactAmounts.saturated(exact);
                        case "toString": return exact.toString();
                        default: throw new UnsupportedOperationException(method.getName());
                    }
                });
    }

    private static IAEItemStack legacyStack(long size) {
        return (IAEItemStack) Proxy.newProxyInstance(ExactSortOrderTest.class.getClassLoader(),
                new Class<?>[] {IAEItemStack.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getStackSize": return size;
                        case "toString": return Long.toString(size);
                        default: throw new UnsupportedOperationException(method.getName());
                    }
                });
    }

    /** Sorted permutation of the input positions, so equal counts still expose a different tie order. */
    private static List<Integer> order(List<IAEItemStack> stacks, int hint, boolean vanillaSort) {
        List<Integer> positions = new ArrayList<Integer>();
        for (int i = 0; i < stacks.size(); i++) positions.add(i);
        positions.sort((left, right) -> vanillaSort
                ? vanilla(stacks.get(left), stacks.get(right), hint)
                : ExactAmounts.compareCount(stacks.get(left), stacks.get(right), hint));
        return positions;
    }

    private static List<IAEItemStack> stacks(List<BigInteger> counts) {
        List<IAEItemStack> stacks = new ArrayList<IAEItemStack>();
        for (BigInteger count : counts) stacks.add(exactStack(count));
        return stacks;
    }

    private static final long[] LONG_RANGE = {Long.MIN_VALUE, Long.MIN_VALUE + 1, -999999999999L, -1000, -1, 0, 1,
            2, 1000, 999999999999L, Long.MAX_VALUE - 1, Long.MAX_VALUE};

    @Test public void longRangeOrderIsUntouched() {
        // Every value appears twice, in a scrambled input order: the tie order of the pairs is what a changed comparator
        // would move first, and it is exactly what must not move.
        List<IAEItemStack> stacks = new ArrayList<IAEItemStack>();
        for (int i = 0; i < LONG_RANGE.length; i++) {
            stacks.add(exactStack(BigInteger.valueOf(LONG_RANGE[i])));
            stacks.add(exactStack(BigInteger.valueOf(LONG_RANGE[LONG_RANGE.length - 1 - i])));
        }
        for (int hint : new int[] {SortDir.ASCENDING.sortHint, SortDir.DESCENDING.sortHint}) {
            assertEquals("sortHint " + hint, order(stacks, hint, true), order(stacks, hint, false));
        }
    }

    @Test public void legacyStacksKeepTheirLongOrder() {
        assertEquals(Integer.signum(vanilla(legacyStack(7), legacyStack(9), 1)),
                Integer.signum(ExactAmounts.compareCount(legacyStack(7), legacyStack(9), 1)));
        assertEquals(Integer.signum(vanilla(legacyStack(-4), legacyStack(Long.MAX_VALUE), -1)),
                Integer.signum(ExactAmounts.compareCount(legacyStack(-4), legacyStack(Long.MAX_VALUE), -1)));
    }

    @Test public void countsAboveTheLongRangeNoLongerTie() {
        BigInteger huge = new BigInteger("20000000000000000000000000");
        BigInteger bigger = new BigInteger("30000000000000000000000000");
        List<IAEItemStack> stacks = stacks(new ArrayList<BigInteger>(java.util.Arrays.asList(
                bigger, BigInteger.valueOf(Long.MAX_VALUE), huge, BigInteger.TEN.pow(40))));
        for (int hint : new int[] {SortDir.ASCENDING.sortHint, SortDir.DESCENDING.sortHint}) {
            assertEquals("the saturated long leaves the list untouched", java.util.Arrays.asList(0, 1, 2, 3),
                    order(stacks, hint, true));
        }
        assertEquals(java.util.Arrays.asList(3, 0, 2, 1), order(stacks, SortDir.ASCENDING.sortHint, false));
        assertEquals(java.util.Arrays.asList(1, 2, 0, 3), order(stacks, SortDir.DESCENDING.sortHint, false));
    }

    @Test public void onlyTheTiedGroupIsResolved() {
        BigInteger huge = new BigInteger("20000000000000000000000000");
        List<IAEItemStack> stacks = stacks(new ArrayList<BigInteger>(java.util.Arrays.asList(
                BigInteger.valueOf(Long.MAX_VALUE), BigInteger.valueOf(5), huge, BigInteger.valueOf(3))));
        assertEquals(java.util.Arrays.asList(0, 2, 1, 3), order(stacks, SortDir.ASCENDING.sortHint, true));
        assertEquals("an exact count must still outrank a full long", java.util.Arrays.asList(2, 0, 1, 3),
                order(stacks, SortDir.ASCENDING.sortHint, false));
    }
}
