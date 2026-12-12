package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.Arrays;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.objects.ItemData;
import gregtech.api.util.GTOreDictUnificator;

/**
 * 高炉配方的锭与粒产物：热锭按 1:1 换成同材料的冷却锭，或按形态折算成同材料的熔融金属。
 *
 * <p><b>两个模块各认什么。</b>{@link Mode#ZERO_COOLING} 只认热锭：一个热锭换一个同材料的普通锭（真空冷冻机的配方
 * 本身就是 {@code ingotHot -> ingot}，GT 里没有独立的冷却锭物品），锭、粒、粉一概不动。
 * {@link Mode#HEAT_TRANSFER} 认所有带固定体积的锭与粒：一锭 144 mB、一粒 16 mB（GT 的九粒一锭），换成同材料、
 * 同体积的熔融金属；粉、板、块、宝石、齿轮、电线这些形态没有与材料无关的固定体积，保持原物品。</p>
 *
 * <p><b>为什么只做"换"，不做"增产"。</b>传进来的数组已经是增产之后的结果，本类不重算倍率、不看配方、不碰并行，
 * 只把该改写的行改成目标形态：k 个锭换 144k mB、k 个粒换 16k mB，与这批产物来自几份配方、每份几个、
 * 乘过多少并行都没有关系。</p>
 *
 * <p><b>为什么缺形态时原样保留。</b>熔融金属只有 {@code mStandardMoltenFluid != null} 的材料才有，冷却锭也只有
 * 能取到 {@code OrePrefixes.ingot} 的材料才有。缺任何一种时删掉这一行会让产物凭空消失，退回原物品又等于假装
 * 转换过了，所以这一行原封不动留在数组里，改不改、怎么改交给调用方。</p>
 *
 * <p><b>为什么形态比例只写一处。</b>{@link #convert} 吃的是物品数组，{@link #convertEntry} 吃的是账本里的一条
 * {@code BigInteger} 行，两条路径的落地单位不同，但"哪个前缀每件算多少 mB"只由 {@link #millibucketsPerUnit}
 * 回答，两条路径都拿它的答案。各写一份形态表会在第一次改动时分叉，而分叉的后果是同一次结算里数组那一半已经
 * 液化、账本那一半还是原物品。</p>
 *
 * <p><b>为什么算术单独摊在原始类型上。</b>{@code ItemStack.stackSize} 与 {@code FluidStack.amount} 都是
 * {@code int}，而一批产物的熔融总量很容易越过 {@code Integer.MAX_VALUE}，于是"切成多行、每行不溢出、总和不变"
 * 就是这里唯一值得反复验证的性质。本仓库的 JUnit JVM 里没有 Forge 的流体注册表，构造
 * {@code ItemStack}/{@code FluidStack} 或让 {@code Materials}/{@code OrePrefixes} 做静态初始化都会在断言之前
 * 就失败，因此判定与算术全部只吃 {@code long}/{@code boolean}/{@code String}，GT 类型只出现在 {@link #convert}
 * 与 {@link #convertEntry} 里。</p>
 *
 * <p><b>两条路径依赖的 GT 部分（单测不覆盖，只能在游戏内验证）。</b>
 * {@code GTOreDictUnificator.getAssociation(ItemStack)} 给出前缀与材料；
 * {@code GTOreDictUnificator.get(OrePrefixes.ingot, Materials, long)} 给出普通锭（该材料没有锭形态时返回
 * null）；{@code Materials.mStandardMoltenFluid} 是熔融金属（没有时 {@code getMolten} 返回 null）。</p>
 */
public final class PeHotIngotConversion {

    /** 转换模式：由调用方传入，本类只拿它选目标形态，不认识任何 hatch 语义。 */
    public enum Mode {
        ZERO_COOLING,
        HEAT_TRANSFER
    }

    /** 一锭的熔融体积：1296 mB 是一个熔融块，所以 144 mB 是一个材料。 */
    public static final long MILLIBUCKETS_PER_INGOT = 144L;

    /** 一粒的熔融体积：GT 里九粒是一锭，所以一粒是 144 / 9 = 16 mB。 */
    public static final long MILLIBUCKETS_PER_NUGGET = 16L;

    /**
     * 热锭的前缀名。这是 {@code OrePrefixes.ingotHot} 的枚举名，写成字面量是为了让本类的判定逻辑不去触碰 GT 的
     * 静态初始化 —— 那样单测就能在没有 Forge 注册表的 JVM 里验证"哪一行是热锭"。
     */
    private static final String HOT_INGOT_PREFIX = "ingotHot";

    /** 普通锭的前缀名，同理是 {@code OrePrefixes.ingot} 的枚举名。 */
    private static final String INGOT_PREFIX = "ingot";

    /** 粒的前缀名，同理是 {@code OrePrefixes.nugget} 的枚举名。 */
    private static final String NUGGET_PREFIX = "nugget";

    private static final long[] NO_AMOUNTS = new long[0];
    private static final ItemStack[] NO_ITEMS = new ItemStack[0];
    private static final FluidStack[] NO_FLUIDS = new FluidStack[0];

    private PeHotIngotConversion() {}

    /** 一次转换的结果：两个数组加一个"到底改没改"的标志。 */
    public static final class Result {

        private final ItemStack[] items;
        private final FluidStack[] fluids;
        private final boolean changed;

        private Result(ItemStack[] items, FluidStack[] fluids, boolean changed) {
            this.items = items;
            this.fluids = fluids;
            this.changed = changed;
        }

        /** 转换后的物品数组：被熔化的行置为 null，改了形态的行换成新物品，其余行（含 null 行）连顺序都不动。 */
        public ItemStack[] items() {
            return items;
        }

        /** 转换后的流体数组：原有的非空行原位置保留，熔融产物追加在最后一个非空行之后。 */
        public FluidStack[] fluids() {
            return fluids;
        }

        /** 这一遍是否真的改写过至少一行；为 false 时 {@link #items()} / {@link #fluids()} 就是传进来的数组。 */
        public boolean changed() {
            return changed;
        }
    }

    /**
     * 把物品数组里的锭与粒换成冷却锭（{@link Mode#ZERO_COOLING}）或熔融金属（{@link Mode#HEAT_TRANSFER}）。
     * {@code fluids} 传进来是为了把熔融产物追加进去，{@code mode} 为 null 时原样返回、{@code changed()} 为 false。
     * 两个数组都允许为 null，按空数组处理。
     */
    public static Result convert(ItemStack[] items, FluidStack[] fluids, Mode mode) {
        final ItemStack[] source = items == null ? NO_ITEMS : items;
        final FluidStack[] sourceFluids = fluids == null ? NO_FLUIDS : fluids;
        if (mode == null) return new Result(source, sourceFluids, false);

        final Materials[] materials = new Materials[source.length];
        final String[] prefixes = new String[source.length];
        final boolean[] convertible = new boolean[source.length];
        boolean anyConvertible = false;
        for (int i = 0; i < source.length; i++) {
            final ItemStack stack = source[i];
            // 本来就没有东西的行，以及 stackSize 已经是 0 的空行，都不是本类要处理的对象
            if (stack == null || stack.stackSize <= 0) continue;
            final ItemData data = GTOreDictUnificator.getAssociation(stack);
            if (data == null) continue;
            final String prefixName = data.mPrefix == null ? null : data.mPrefix.name();
            if (!convertsIn(mode, prefixName, data.hasValidMaterialData())) continue;
            convertible[i] = true;
            prefixes[i] = prefixName;
            materials[i] = data.mMaterial.mMaterial;
            anyConvertible = true;
        }
        if (!anyConvertible) return new Result(source, sourceFluids, false);

        final ItemStack[] cooled = new ItemStack[source.length];
        final long[][] molten = new long[source.length][];
        int appended = 0;
        for (int i = 0; i < source.length; i++) {
            if (!convertible[i]) continue;
            final Materials material = materials[i];
            final ItemStack coolingIngot = mode == Mode.ZERO_COOLING
                ? GTOreDictUnificator.get(OrePrefixes.ingot, material, source[i].stackSize)
                : null;
            // 缺形态（没有 mStandardMoltenFluid，或取不到 ingot）时这一行保留原物品：不删行、不改数量、不报错
            if (!canConvert(mode, material.mStandardMoltenFluid != null, coolingIngot != null)) continue;
            if (mode == Mode.HEAT_TRANSFER) {
                final long[] amounts = targetAmounts(mode, source[i].stackSize, prefixes[i], true);
                // 换不出任何一行就保留原物品：宁可少换一次，也不留一个既没有物品也没有流体的空位
                if (amounts.length == 0) continue;
                molten[i] = amounts;
                appended += amounts.length;
            } else {
                cooled[i] = coolingIngot;
            }
        }

        final ItemStack[] outItems = source.clone();
        FluidStack[] outFluids = sourceFluids;
        int cursor = 0;
        for (int i = 0; i < sourceFluids.length; i++) if (sourceFluids[i] != null) cursor = i + 1;
        boolean changed = false;
        for (int i = 0; i < source.length; i++) {
            if (cooled[i] != null) {
                outItems[i] = cooled[i];
                changed = true;
            } else if (molten[i] != null) {
                if (outFluids == sourceFluids) outFluids = Arrays.copyOf(sourceFluids, cursor + appended);
                for (long amount : molten[i]) {
                    outFluids[cursor++] = new FluidStack(materials[i].mStandardMoltenFluid, (int) amount);
                }
                outItems[i] = null;
                changed = true;
            }
        }
        return changed ? new Result(outItems, outFluids, true) : new Result(source, sourceFluids, false);
    }

    /**
     * 单行的 {@link #convert}：给定一个锭或粒的样板与它的总量，把目标形态写进 {@code target}。
     *
     * <p><b>为什么需要它。</b>{@link #convert} 吃的是物品数组，而数组的行宽是 {@code int}：结算把一种产物超过
     * {@link Integer#MAX_VALUE} 的部分留在 {@code PeBatchOutputs} 里，那里的量是 {@code BigInteger}，按数组的写法
     * 要么截断、要么切出上亿行。这一版把"哪一行该换、该换成什么、换多少"仍然留在本类，只把落地单位从"数组里的
     * 一个 int 行"换成"账本里的一条 BigInteger 行"，于是材料映射与每件体积在整个模块里只有一份。</p>
     *
     * <p><b>为什么先写目标、再让调用方删原行。</b>返回 {@code false} 时调用方什么都不该动；返回 {@code true} 时目标
     * 已经落进 {@code target}，删原行由调用方做，因为只有它知道原行在哪。这样"缺形态"和"没写成"都落到同一条
     * 结果上——原样保留——不会出现哪个量两边都不在。</p>
     *
     * <p>{@code amount} 才是这一行的真实总量，{@code stack.stackSize} 不参与计算：账本里的样板恒为 1 个，
     * 数量单独记在 {@code BigInteger} 上，所以 {@code k} 个粒就是精确的 {@code 16k} mB。</p>
     *
     * @return 这一行是否真的换了形态，也就是 {@code target} 是否已经被写入。
     */
    public static boolean convertEntry(Mode mode, ItemStack stack, BigInteger amount, PeBatchOutputs target) {
        if (mode == null || stack == null || target == null || amount == null || amount.signum() <= 0) return false;
        final ItemData data = GTOreDictUnificator.getAssociation(stack);
        if (data == null) return false;
        final String prefixName = data.mPrefix == null ? null : data.mPrefix.name();
        if (!convertsIn(mode, prefixName, data.hasValidMaterialData())) return false;
        final Materials material = data.mMaterial.mMaterial;
        // 数量走账本，所以这里只要"这个材料的普通锭长什么样"：取 1 个，与要换多少无关，也就不会撞上 int 宽度
        final ItemStack coolingIngot = mode == Mode.ZERO_COOLING
            ? GTOreDictUnificator.get(OrePrefixes.ingot, material, 1L)
            : null;
        if (!canConvert(mode, material.mStandardMoltenFluid != null, coolingIngot != null)) return false;
        if (mode == Mode.HEAT_TRANSFER) {
            target.add(
                new FluidStack(material.mStandardMoltenFluid, 1),
                moltenAmount(amount, millibucketsPerUnit(prefixName)));
        } else {
            target.add(coolingIngot, amount);
        }
        return true;
    }

    /**
     * 这一行在 {@code mode} 下要写出的数量，返回值的长度就是要写出的行数：冷却锭模式是一个 k 的锭行（1:1），
     * 熔融模式是"件数 × 每件体积"切成的若干 mB 行。返回空数组表示这一行不转换、应当原样保留 —— 件数为 0、
     * 形态不认识、材料取不到、模式缺失都走这条路：数量为 0 的行永远不写出来。
     */
    public static long[] targetAmounts(Mode mode, long count, String prefixName, boolean materialKnown) {
        if (count <= 0L || !convertsIn(mode, prefixName, materialKnown)) return NO_AMOUNTS;
        if (mode == Mode.ZERO_COOLING) return new long[] { count };
        final long perUnit = millibucketsPerUnit(prefixName);
        // 饱和而不是回绕：回绕会把"很多"变成"没有"，而这一批产物玩家已经付过了
        return splitAmount(count > Long.MAX_VALUE / perUnit ? Long.MAX_VALUE : count * perUnit);
    }

    /**
     * 这一行该换还是该留：熔融模式看材料有没有熔融金属，冷却锭模式看拿不拿得到普通锭。两个参数都取"实际取到了
     * 没有"而不是"理论上应该有"，所以缺形态与模式缺失都落到 false，也就是保留原行。
     */
    public static boolean canConvert(Mode mode, boolean moltenFluidAvailable, boolean coolingIngotAvailable) {
        if (mode == Mode.HEAT_TRANSFER) return moltenFluidAvailable;
        if (mode == Mode.ZERO_COOLING) return coolingIngotAvailable;
        return false;
    }

    /**
     * 这一行是不是热锭：前缀必须正是 {@code ingotHot}，且材料可解析（GT 的 MaterialStack 会拿 {@code _NULL} 占位，
     * 那种行换不出任何形态）。非热锭行一律 false。
     */
    public static boolean isHotIngot(String prefixName, boolean materialKnown) {
        return materialKnown && HOT_INGOT_PREFIX.equals(prefixName);
    }

    /**
     * k 个热锭的熔融总量：144k mB。饱和到 {@code Long.MAX_VALUE}，因为这里唯一会发生的错误是 long 回绕成负数，
     * 而回绕会把"很多"变成"没有"，比少算几 mB 危险得多。
     */
    public static long moltenAmount(long hotIngots) {
        if (hotIngots <= 0) return 0L;
        return hotIngots > Long.MAX_VALUE / MILLIBUCKETS_PER_INGOT
            ? Long.MAX_VALUE
            : hotIngots * MILLIBUCKETS_PER_INGOT;
    }

    /**
     * {@code count} 个热锭的熔融总量，宽到 {@link BigInteger} 的版本：144k mB，精确，不饱和。
     *
     * <p>{@link #moltenAmount(long)} 饱和到 {@code Long.MAX_VALUE}，因为 long 回绕会把"很多"变成"没有"；这里没有
     * 回绕这回事，也就没有牺牲精确性的理由——账本里的量本来就是这个宽度，饱和一笔就会让"进多少件、出多少 mB"
     * 不成立，而这条守恒正是这个类唯一值得反复验证的性质。</p>
     */
    public static BigInteger moltenAmount(BigInteger hotIngots) {
        return moltenAmount(hotIngots, MILLIBUCKETS_PER_INGOT);
    }

    /**
     * {@code count} 件该形态的熔融总量：{@code count × millibucketsPerUnit} mB，精确，不饱和。
     *
     * <p><b>为什么比例要当参数传进来。</b>账本路径（{@link #convertEntry}）既可能是锭也可能是粒，而两者的体积差了
     * 九倍；把 144 写死在这里就等于把"只有热锭"那条旧语义钉在账本上，于是同一次结算里数组那一半按形态液化、
     * 账本那一半仍按锭算 —— 两条路径的形态判断必须一起走 {@link #millibucketsPerUnit}。{@link #moltenAmount(BigInteger)}
     * 是它在"一锭 144 mB"上的特例，留给只数锭数的诊断行。</p>
     */
    public static BigInteger moltenAmount(BigInteger count, long millibucketsPerUnit) {
        if (count == null || count.signum() <= 0 || millibucketsPerUnit <= 0L) return BigInteger.ZERO;
        return count.multiply(BigInteger.valueOf(millibucketsPerUnit));
    }

    /**
     * 唯一的形态映射：一个前缀每件换出多少 mB，返回 0 表示这个形态不转换。
     *
     * <p><b>为什么只有锭与粒有比例。</b>熔融金属是按体积记的，而 GT 的锭与粒本身就带着与材料无关的固定体积（一锭
     * 144 mB、九粒一锭），所以"几个进、多少 mB 出"能够精确守恒。粉、板、块、宝石、齿轮、电线没有这样一个体积：
     * 一块是 1296 mB，一颗宝石呢？硬给一个数就会凭空造出或吃掉金属，而少换一次只是少一次便利，换错却是
     * 造物 —— 所以这些形态保持原物品。</p>
     *
     * <p><b>为什么 {@code ingotHot} 与 {@code ingot} 同值。</b>两者是同一锭金属的两个温度，热锭并不比冷却锭多
     * 一分金属：热传递模块交出去的是"这锭金属已经冷凝成形，但以熔融温度离开"，所以比例与普通锭完全一致 ——
     * 这正是熵寂零度模块里那条 1:1 在体积上的读法。</p>
     */
    private static long millibucketsPerUnit(String prefixName) {
        if (prefixName == null) return 0L;
        if (INGOT_PREFIX.equals(prefixName) || HOT_INGOT_PREFIX.equals(prefixName)) return MILLIBUCKETS_PER_INGOT;
        if (NUGGET_PREFIX.equals(prefixName)) return MILLIBUCKETS_PER_NUGGET;
        return 0L;
    }

    /**
     * 这一行在 {@code mode} 下该不该动手：模式决定判据，形态只由 {@link #millibucketsPerUnit} 说了算。
     *
     * <p><b>熵寂零度只认热锭，这一点逐位不变。</b>它换出的是普通锭而不是体积，比例与 mB 无关；而且"粒换成锭"
     * 不是它承诺过的事 —— 九粒才是一锭，把粒也算进来等于凭空多出八份金属。所以这里对它只问
     * {@link #isHotIngot}。</p>
     *
     * <p><b>热传递认所有有比例的形态</b>，也就是 {@link #millibucketsPerUnit} 里非 0 的那些。材料取不到时
     * （GT 的 {@code _NULL} 占位）两种模式都保留原行：换不出任何形态的行不该被删掉。</p>
     *
     * <p><b>这也是幂等性的来源。</b>熵寂零度把热锭换成普通锭之后 {@link #isHotIngot} 不再认这一行；热传递把整行
     * 取走变成流体，同一行第二遍连物品都没有了。两边的结果都不是"锭或粒"，所以再走一遍什么都不换，也不会丢行。</p>
     */
    private static boolean convertsIn(Mode mode, String prefixName, boolean materialKnown) {
        if (!materialKnown) return false;
        if (mode == Mode.ZERO_COOLING) return isHotIngot(prefixName, true);
        if (mode == Mode.HEAT_TRANSFER) return millibucketsPerUnit(prefixName) > 0L;
        return false;
    }

    /**
     * 把熔融总量切成每行不超过 {@link Integer#MAX_VALUE} mB 的行，切成几行就是几个 {@code FluidStack}，总和精确
     * 等于传入的总量。总量超过 int 索引能装下的行数（{@code Integer.MAX_VALUE} 行 × {@code Integer.MAX_VALUE} mB）
     * 时不试着分配，直接抛 {@link ArithmeticException}：那种输入已超出任何物品数组能凑出来的量。
     */
    public static long[] splitAmount(long total) {
        if (total <= 0) return NO_AMOUNTS;
        final long rows = (total - 1) / Integer.MAX_VALUE + 1;
        if (rows > Integer.MAX_VALUE) {
            throw new ArithmeticException("Molten total " + total + " needs " + rows + " rows");
        }
        final long[] amounts = new long[(int) rows];
        long left = total;
        for (int i = 0; i < amounts.length; i++) {
            amounts[i] = Math.min(left, Integer.MAX_VALUE);
            left -= amounts[i];
        }
        return amounts;
    }
}
