package moze_intel.projecte.integration.ae2;

import static org.junit.Assert.*;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import appeng.api.storage.data.IAEItemStack;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.Test;

public class ExactAmountsTest {
    private static IAEItemStack stack(BigInteger initial) {
        final BigInteger[] amount = {initial};
        return (IAEItemStack) Proxy.newProxyInstance(ExactAmountsTest.class.getClassLoader(),
                new Class<?>[] {IAEItemStack.class, ExactAEStack.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "pe$getExactSize": return amount[0];
                        case "pe$setExactSize": amount[0] = (BigInteger) args[0]; return null;
                        case "getStackSize": return ExactAmounts.saturated(amount[0]);
                        case "setStackSize": amount[0] = BigInteger.valueOf((Long) args[0]); return proxy;
                        case "incStackSize": amount[0] = amount[0].add(BigInteger.valueOf((Long) args[0])); return null;
                        case "toString": return amount[0].toString();
                        default: throw new UnsupportedOperationException(method.getName());
                    }
                });
    }
    @Test public void packetRoundTripConsumesExactlyOneStackExtension() {
        BigInteger[] values = {BigInteger.ZERO, ExactAmounts.MAX, ExactAmounts.MAX.add(BigInteger.ONE),
                BigInteger.TEN.pow(1000), BigInteger.TEN.pow(1000).negate(), BigInteger.valueOf(-1)};
        ByteBuf buffer = Unpooled.buffer();
        try {
            for (BigInteger value : values) ExactAmounts.writePacket(stack(value), buffer);
            for (BigInteger value : values) {
                IAEItemStack decoded = stack(BigInteger.valueOf(ExactAmounts.saturated(value)));
                ExactAmounts.readPacket(decoded, buffer);
                assertEquals(value, ExactAmounts.get(decoded));
            }
            assertEquals(0, buffer.readableBytes());
        } finally { buffer.release(); }
    }
    @Test public void nbtRoundTripPreservesArbitraryPrecisionAndRemovesStaleExtension() {
        IAEItemStack source = stack(BigInteger.TEN.pow(1000));
        NBTTagCompound tag = new NBTTagCompound();
        ExactAmounts.writeNBT(source, tag);
        IAEItemStack decoded = stack(ExactAmounts.MAX);
        ExactAmounts.readNBT(decoded, tag);
        assertEquals(ExactAmounts.get(source), ExactAmounts.get(decoded));
        ExactAmounts.set(source, BigInteger.TEN);
        ExactAmounts.writeNBT(source, tag);
        assertFalse(tag.hasKey("peExactCount"));
    }
    @Test public void aggregateAndCopyDoNotTruncate() {
        IAEItemStack first = stack(ExactAmounts.MAX), second = stack(ExactAmounts.MAX);
        ExactAmounts.add(first, second);
        assertEquals(ExactAmounts.MAX.multiply(BigInteger.valueOf(2)), ExactAmounts.get(first));
        ExactAmounts.copy(first, second);
        assertEquals(ExactAmounts.get(first), ExactAmounts.get(second));
        ExactAmounts.set(second, ExactAmounts.get(second).negate());
        ExactAmounts.add(first, second);
        assertEquals(BigInteger.ZERO, ExactAmounts.get(first));
    }
    @Test public void legacyViewSaturatesWithoutWrapping() {
        assertEquals(Long.MAX_VALUE, stack(BigInteger.TEN.pow(100)).getStackSize());
        assertEquals(Long.MIN_VALUE, stack(BigInteger.TEN.pow(100).negate()).getStackSize());
    }
    @Test public void compactFormatUsesTwoSignificantDigitsWithoutChangingCount() {
        BigInteger value = new BigInteger("50620000000000000000");
        IAEItemStack exact = stack(value);
        assertEquals("5.1e19", ExactAmounts.format(exact));
        assertEquals(value, ExactAmounts.get(exact));
        assertEquals("9.2e18", ExactAmounts.format(ExactAmounts.MAX));
        assertEquals("1.0e20", ExactAmounts.format(new BigInteger("99900000000000000000")));
        assertEquals("-5.1e19", ExactAmounts.format(value.negate()));
        assertEquals("1.0e1000", ExactAmounts.format(BigInteger.TEN.pow(1000)));
        assertEquals("1.0e4", ExactAmounts.format(BigInteger.valueOf(10000)));
        assertEquals("9999", ExactAmounts.format(BigInteger.valueOf(9999)));
        assertEquals("0", ExactAmounts.format(BigInteger.ZERO));
    }
    @Test public void insertPowerCeilDivAcceptsFullLongBatches() {
        long[] counts = {0, 1, 999, 1000, 1001, Long.MAX_VALUE - 1000, Long.MAX_VALUE - 1, Long.MAX_VALUE};
        long[] divisors = {1, 2, 1000, Long.MAX_VALUE};
        for (long count : counts) for (long divisor : divisors) {
            BigInteger[] division = BigInteger.valueOf(count).divideAndRemainder(BigInteger.valueOf(divisor));
            long expected = division[0].add(division[1].signum() == 0 ? BigInteger.ZERO : BigInteger.ONE).longValueExact();
            assertEquals(expected, ExactAmounts.ceilDiv(count, divisor));
        }
    }
    @Test public void fullLongInsertReproducesLegacyPowerOverflow() {
        try {
            Math.addExact(Math.addExact(Long.MAX_VALUE, 1L), -1L);
            fail("The legacy AE2 ceilDiv must overflow for a full item batch");
        } catch (ArithmeticException expected) {
            assertEquals(Long.MAX_VALUE, ExactAmounts.ceilDiv(Long.MAX_VALUE, 1));
        }
    }
    @Test(expected = IllegalArgumentException.class) public void invalidPowerDivisorIsRejected() {
        ExactAmounts.ceilDiv(1, 0);
    }
    @Test(expected = IllegalArgumentException.class) public void negativePowerCountIsRejected() {
        ExactAmounts.ceilDiv(-1, 1);
    }
    @Test(expected = IllegalArgumentException.class) public void malformedPacketIsRejected() {
        ByteBuf buffer = Unpooled.buffer();
        try { buffer.writeByte(1); buffer.writeInt(100); ExactAmounts.readPacket(stack(BigInteger.ZERO), buffer); }
        finally { buffer.release(); }
    }
}
