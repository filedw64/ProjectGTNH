package moze_intel.projecte.integration.ae2;

import java.math.BigInteger;
import java.math.BigDecimal;
import java.math.MathContext;
import appeng.api.storage.data.IAEStack;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.NBTTagCompound;

/** Shared exact quantity codec. Never stores the extension in the item's identity NBT. */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class ExactAmounts {
    public static final BigInteger MAX = BigInteger.valueOf(Long.MAX_VALUE);
    private static final BigInteger MIN = BigInteger.valueOf(Long.MIN_VALUE);
    private static final String KEY = "peExactCount";
    private ExactAmounts() {}
    public static BigInteger get(IAEStack stack) {
        if (stack == null) return BigInteger.ZERO;
        return stack instanceof ExactAEStack ? ((ExactAEStack) stack).pe$getExactSize()
                : BigInteger.valueOf(stack.getStackSize());
    }
    /** AE2's amount sorter ({@code Long.compare(b, a) * SortDir.sortHint}) carried out on the exact counts. */
    public static int compareCount(IAEStack left, IAEStack right, int sortHint) {
        return get(right).compareTo(get(left)) * sortHint;
    }
    public static boolean fits(BigInteger value) { return value.compareTo(MAX) <= 0 && value.compareTo(MIN) >= 0; }
    public static long saturated(BigInteger value) {
        return value.compareTo(MAX) > 0 ? Long.MAX_VALUE : value.compareTo(MIN) < 0 ? Long.MIN_VALUE : value.longValue();
    }
    public static IAEStack set(IAEStack stack, BigInteger value) {
        if (stack instanceof ExactAEStack) ((ExactAEStack) stack).pe$setExactSize(value);
        else {
            if (!fits(value)) throw new IllegalStateException("ProjectE exact AE2 stack mixin is not installed");
            stack.setStackSize(value.longValue());
        }
        return stack;
    }
    public static void add(IAEStack target, IAEStack source) {
        BigInteger amount = get(source);
        if (fits(amount)) target.incStackSize(amount.longValue());
        else set(target, get(target).add(amount));
    }
    public static void copy(IAEStack source, IAEStack target) { if (target != null) set(target, get(source)); }
    public static void writeNBT(IAEStack stack, NBTTagCompound tag) {
        BigInteger value = get(stack);
        if (!fits(value)) tag.setByteArray(KEY, value.toByteArray());
        else tag.removeTag(KEY);
    }
    public static void readNBT(IAEStack stack, NBTTagCompound tag) {
        if (stack != null && tag.hasKey(KEY, 7)) {
            byte[] bytes = tag.getByteArray(KEY);
            if (bytes.length == 0) throw new IllegalStateException("Empty exact AE quantity in NBT");
            set(stack, new BigInteger(bytes));
        }
    }
    /** Both server and client must run this mod; each legacy stack is followed by a versioned extension flag. */
    public static void writePacket(IAEStack stack, ByteBuf out) {
        BigInteger value = get(stack);
        boolean extended = !fits(value) || value.signum() < 0;
        out.writeByte(extended ? 1 : 0);
        if (extended) {
            byte[] bytes = value.toByteArray();
            out.writeInt(bytes.length);
            out.writeBytes(bytes);
        }
    }
    public static void readPacket(IAEStack stack, ByteBuf in) {
        int flag = in.readUnsignedByte();
        if (flag == 0) return;
        if (flag != 1) throw new IllegalArgumentException("Invalid exact AE stack protocol flag " + flag);
        int size = in.readInt();
        if (size <= 0 || size > in.readableBytes()) throw new IllegalArgumentException("Invalid exact AE quantity length " + size);
        byte[] bytes = new byte[size];
        in.readBytes(bytes);
        if (stack != null) set(stack, new BigInteger(bytes));
    }
    /** AE2 poweredInsert uses non-negative counts; quotient/remainder avoids overflowing count + divisor. */
    public static long ceilDiv(long count, long divisor) {
        if (count < 0 || divisor <= 0) throw new IllegalArgumentException("Expected a non-negative count and positive divisor");
        return count / divisor + (count % divisor == 0 ? 0 : 1);
    }
    public static String format(IAEStack stack) { return format(get(stack)); }
    public static String format(BigInteger value) {
        if (value.abs().compareTo(BigInteger.valueOf(10000)) < 0) return value.toString();
        BigDecimal rounded = new BigDecimal(value).round(new MathContext(2));
        int exponent = rounded.precision() - rounded.scale() - 1;
        return rounded.movePointLeft(exponent).setScale(1).toPlainString() + "e" + exponent;
    }
}
