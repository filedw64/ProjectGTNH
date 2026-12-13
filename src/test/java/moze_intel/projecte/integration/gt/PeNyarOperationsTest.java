package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

import appeng.api.config.Actionable;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;

public class PeNyarOperationsTest {

    @Test
    public void disconnectedMembersCountAndCanUseTheElectedAnchor() {
        final Object requester = new Object(), anchor = new Object(), later = new Object();
        PeNyarOperations.Group<Object> group = new PeNyarOperations.Group<>(requester);
        group.member(anchor, true, 8, 1, 1, 0);
        assertNull(group.reflowAnchor()); // A stale requester cannot trigger a transfer on someone else's frequency.
        group.member(requester, false, 0, 0, 0, 0);
        group.member(later, true, -8, 1, 1, 1);
        assertEquals(3, group.members);
        assertEquals(2, group.online);
        assertSame(anchor, group.reflowAnchor());
    }

    @Test
    public void disconnectedGroupHasMembersAndNoTransferTarget() {
        final Object host = new Object();
        PeNyarOperations.Group<Object> group = new PeNyarOperations.Group<>(host);
        group.member(host, false, 0, 2, 3, 4);
        group.member(new Object(), false, 1, 0, 0, 0);
        assertEquals(2, group.members);
        assertNull(group.reflowAnchor());
        assertNull(group.anchor);
    }

    @Test
    public void dimensionBreaksOnlyAnExactCoordinateTieInEitherJoinOrder() {
        final Object low = new Object(), high = new Object();
        for (boolean reverse : new boolean[] { false, true }) {
            PeNyarOperations.Group<Object> group = new PeNyarOperations.Group<>(high);
            if (reverse) group.member(high, true, Integer.MAX_VALUE, -1, 2, -3);
            group.member(low, true, Integer.MIN_VALUE, -1, 2, -3);
            if (!reverse) group.member(high, true, Integer.MAX_VALUE, -1, 2, -3);
            assertSame(low, group.reflowAnchor());
            assertEquals(Integer.MIN_VALUE, group.dim);
            assertEquals(-1, group.x);
            assertEquals(2, group.y);
            assertEquals(-3, group.z);
        }
    }

    @Test
    public void duplicateRulesOfferOnlyOnceAndPartialAcceptanceLeavesTheRemainder() {
        final ItemStack template = new ItemStack(new Item(), 1);
        final PeNyarFilter filter = new PeNyarFilter();
        filter.pe$item(0, template);
        filter.pe$keepItem(0, 40);
        filter.pe$item(3, template);
        filter.pe$keepItem(3, 65);
        final IAEItemStack live = stack(IAEItemStack.class, 100, template);
        final IAEItemStack unlisted = stack(IAEItemStack.class, 170, new ItemStack(new Item(), 1));
        final AtomicInteger calls = new AtomicInteger();
        final IMEInventory<IAEItemStack> inventory = inventory(request -> {
            calls.incrementAndGet();
            assertNotSame(live, request);
            assertEquals(35L, request.getStackSize());
            return request.setStackSize(12);
        });
        final Map<IAEItemStack, BigInteger> stock = new LinkedHashMap<>();
        stock.put(unlisted, BigInteger.valueOf(170));
        stock.put(live, BigInteger.valueOf(100));
        assertEquals(BigInteger.valueOf(23), PeNyarPool.pe$reflow(stock,
            key -> filter.pe$keepOfItem(key.getItemStack()), inventory, null));
        assertEquals(1, calls.get());
        assertEquals(BigInteger.valueOf(77), stock.get(live));
        assertEquals(BigInteger.valueOf(170), stock.get(unlisted));
        assertEquals(BigInteger.ZERO, PeNyarPool.pe$reflow(stock,
            key -> filter.pe$keepOfItem(key.getItemStack()), inventory(request -> request), null));
        assertEquals(BigInteger.valueOf(77), stock.get(live));
    }

    @Test
    public void acceptedFluidTotalsAreExactBeyondTheCapacityOfOneLong() {
        final IAEFluidStack first = stack(IAEFluidStack.class, Long.MAX_VALUE, null);
        final IAEFluidStack second = stack(IAEFluidStack.class, 3001, null);
        final Map<IAEFluidStack, BigInteger> stock = new LinkedHashMap<>();
        stock.put(first, BigInteger.valueOf(first.getStackSize()));
        stock.put(second, BigInteger.valueOf(second.getStackSize()));
        final BigInteger moved = PeNyarPool.pe$reflow(stock, key -> 1L, inventory(request -> null), null);
        assertEquals(BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.valueOf(2999)), moved);
        assertEquals(BigInteger.ONE, stock.get(first));
        assertEquals(BigInteger.ONE, stock.get(second));
    }

    private static <S extends IAEStack<S>> S stack(Class<S> type, long initialSize, ItemStack item) {
        final long[] size = { initialSize };
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (self, method, args) -> {
            switch (method.getName()) {
                case "hashCode": return System.identityHashCode(self);
                case "equals": return self == args[0];
                case "copy": return stack(type, size[0], item);
                case "getItemStack": return item.copy();
                case "getStackSize": return size[0];
                case "setStackSize": size[0] = (Long) args[0]; return self;
                default: throw new AssertionError(method);
            }
        }));
    }

    @SuppressWarnings("unchecked")
    private static <S extends IAEStack<S>> IMEInventory<S> inventory(Function<S, S> inject) {
        return (IMEInventory<S>) Proxy.newProxyInstance(IMEInventory.class.getClassLoader(),
            new Class<?>[] { IMEInventory.class }, (self, method, args) -> {
                assertEquals("injectItems", method.getName());
                assertSame(Actionable.MODULATE, args[1]);
                return inject.apply((S) args[0]);
            });
    }
}
