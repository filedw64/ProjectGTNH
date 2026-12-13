package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongUnaryOperator;

import org.junit.Test;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.energy.IEnergySource;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;

public class PeNyarInputTest {

    @Test
    public void disconnectedWindowCanDebitPoolOnlyAndCommitOnce() {
        final AtomicLong pool = new AtomicLong(90);
        final MTEHatchStockingInputPort.StockingDebit<IAEItemStack> debit = new MTEHatchStockingInputPort.StockingDebit<>(
            withdrawal(pool), pool::addAndGet, null, null, null, null, () -> false);
        assertTrue(debit.reserve(70, true));
        assertEquals(70, debit.commit());
        debit.rollback();
        assertEquals(20, pool.get());
        assertEquals(0, debit.commit());
    }

    @Test
    public void wideFluidReservationSpendsPoolFirstAndChargesOnlyGatewayDeficit() {
        final long amount = (long) Integer.MAX_VALUE + 100;
        final AtomicLong pool = new AtomicLong(70);
        final AtomicLong charged = new AtomicLong();
        final IMEMonitor<IAEFluidStack> monitor = monitor(IAEFluidStack.class, request -> {
            assertEquals(0L, pool.get());
            assertEquals(amount - 70, request);
            return request;
        }, request -> { throw new AssertionError("Committed material was returned"); });
        final MTEHatchStockingInputPort.StockingDebit<IAEFluidStack> debit = new MTEHatchStockingInputPort.StockingDebit<>(
            withdrawal(pool), pool::addAndGet, monitor, stack(IAEFluidStack.class, 1), energy(charged), null, () -> true);
        assertTrue(debit.reserve(amount, true));
        assertEquals(amount, debit.commit());
        debit.rollback();
        assertEquals(amount - 70, charged.get());
    }

    @Test
    public void shortFluidDebitRollsBackEarlierItemAndReturnsOnlyUnacceptedFluidToPool() {
        final AtomicLong itemPool = new AtomicLong(30);
        final AtomicLong fluidPool = new AtomicLong(40);
        final AtomicLong injected = new AtomicLong();
        final MTEHatchStockingInputPort.StockingDebit<IAEItemStack> items = new MTEHatchStockingInputPort.StockingDebit<>(
            withdrawal(itemPool), itemPool::addAndGet, null, null, null, null, () -> false);
        final IMEMonitor<IAEFluidStack> monitor = monitor(IAEFluidStack.class, request -> request - 10, request -> {
            assertEquals(50L, request);
            injected.addAndGet(request - 5);
            return 5L;
        });
        final MTEHatchStockingInputPort.StockingDebit<IAEFluidStack> fluids = new MTEHatchStockingInputPort.StockingDebit<>(
            withdrawal(fluidPool), fluidPool::addAndGet, monitor, stack(IAEFluidStack.class, 1),
            energy(new AtomicLong()), null, () -> true);
        assertTrue(items.reserve(20, true));
        assertFalse(fluids.reserve(100, true));
        MTEHatchStockingInputPort.StockingDebit.rollbackAll(Arrays.asList(items, fluids));
        MTEHatchStockingInputPort.StockingDebit.rollbackAll(Arrays.asList(items, fluids));
        assertEquals(30L, itemPool.get());
        assertEquals(45L, fluidPool.get());
        assertEquals(45L, injected.get());
    }

    @Test
    public void lostGatewayReturnsItsWithdrawalToTheWindowPool() {
        final AtomicLong pool = new AtomicLong(10);
        final IMEMonitor<IAEItemStack> monitor = monitor(IAEItemStack.class, request -> request,
            request -> { throw new AssertionError("Tried to refund through a disconnected gateway"); });
        final MTEHatchStockingInputPort.StockingDebit<IAEItemStack> debit = new MTEHatchStockingInputPort.StockingDebit<>(
            withdrawal(pool), pool::addAndGet, monitor, stack(IAEItemStack.class, 1), energy(new AtomicLong()), null,
            () -> false);
        assertTrue(debit.reserve(50, true));
        debit.rollback();
        debit.rollback();
        assertEquals(50L, pool.get());
    }

    private static LongUnaryOperator withdrawal(AtomicLong pool) {
        return requested -> {
            final long amount = Math.min(requested, pool.get());
            pool.addAndGet(-amount);
            return amount;
        };
    }

    private static IEnergySource energy(AtomicLong charged) {
        return (IEnergySource) Proxy.newProxyInstance(IEnergySource.class.getClassLoader(),
            new Class<?>[] { IEnergySource.class }, (self, method, args) -> {
                assertEquals("extractAEPower", method.getName());
                assertSame(Actionable.MODULATE, args[1]);
                assertSame(PowerMultiplier.CONFIG, args[2]);
                final double amount = ((Number) args[0]).doubleValue();
                charged.addAndGet((long) amount);
                return amount;
            });
    }

    @SuppressWarnings("unchecked")
    private static <S extends IAEStack<S>> IMEMonitor<S> monitor(Class<S> type, LongUnaryOperator extract,
        LongUnaryOperator inject) {
        return (IMEMonitor<S>) Proxy.newProxyInstance(IMEMonitor.class.getClassLoader(),
            new Class<?>[] { IMEMonitor.class }, (self, method, args) -> {
                assertSame(Actionable.MODULATE, args[1]);
                final long size = type.cast(args[0]).getStackSize();
                final long result;
                switch (method.getName()) {
                    case "extractItems": result = extract.applyAsLong(size); break;
                    case "injectItems": result = inject.applyAsLong(size); break;
                    default: throw new AssertionError(method);
                }
                return result == 0L ? null : stack(type, result);
            });
    }

    private static <S extends IAEStack<S>> S stack(Class<S> type, long initialSize) {
        final AtomicLong size = new AtomicLong(initialSize);
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (self, method, args) -> {
            switch (method.getName()) {
                case "copy": return stack(type, size.get());
                case "getStackSize": return size.get();
                case "setStackSize": size.set((long) args[0]); return self;
                default: throw new AssertionError(method);
            }
        }));
    }
}
