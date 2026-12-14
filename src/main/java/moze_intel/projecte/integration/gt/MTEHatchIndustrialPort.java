package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import net.minecraftforge.common.util.ForgeDirection;

import appeng.api.AEApi;
import appeng.api.implementations.ICraftingPatternItem;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.storage.data.IAEItemStack;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;

/**
 * <b>工业转化桌的样板区：3 行 9 列，{@value #PE_PATTERN_SLOTS} 格，只收编码样板。</b>桌压在本方块正上方、且本特性开着时
 * 这个端口存在，于是 AE2 的合成 CPU 把打进来的样板在这里结算（{@link PeIndustrialTransmutation}）。
 *
 * <p><b>没有 {@link HatchRole}，也不实现 {@link HatchPort}。</b>工业态下这座方块不做任何一个角色（
 * {@code MTEHatchProjectEBase#pe$roleEnabled} 的第一条闸门），所以这个端口没有角色位可挂：
 * {@code HatchRoles.pe$registerPort} 没有它的一支，{@code MTEHatchProjectEBase#pe$ports} 也没有它的位置。它只被方块的
 * {@code provideCrafting}/{@code pushPattern} 两张清单直接转发，所以<b>它必须同时出现在那两张清单里</b>——那两张清单就是
 * AE2 能看到的全部 provider（见 {@code MTEHatchProjectEBase} 里那两段的注释）。</p>
 *
 * <p><b>节点、代理、电源全部复用方块的。</b>端口自己不建节点、不建代理：它和
 * {@code MTEHatchOutputMEPort}/{@code MTEHatchAlchemyPatternPort} 一样挂在方块已经有的那个代理上，产物注入走
 * {@code PeIndustrialOutputs}，动作来源是方块的 {@code pe$source()}。</p>
 *
 * <p><b>与 {@code MTEHatchAlchemyPatternPort} 的关系。</b>逐行照抄的那一份（同样的父类、同样的构造形状、
 * 同样的 {@code disableSort}、同样的"方块的 IfAny getter 只在端口已存在时才读"），差别只有三处：格数恒为 27
 * （不按区数算），{@link #functional()} 改问工业态而不是某个角色位，以及广播时按两个输入开关把一张样板
 * <b>展开成若干张</b>（{@link PeIndustrialPatternVariant}）。</p>
 */
public class MTEHatchIndustrialPort extends MTEHatchInputBus implements ICraftingProvider {

    /** 样板区的列数：九，一张合成样板本身的宽度。 */
    public static final int PE_PATTERN_COLUMNS = 9;
    /** 样板区的行数：三。 */
    public static final int PE_PATTERN_ROWS = 3;
    /** 样板区的格数，{@code 3 * 9 = 27}。 */
    public static final int PE_PATTERN_SLOTS = PE_PATTERN_COLUMNS * PE_PATTERN_ROWS;

    /**
     * <b>五个预制档位：窗口里那五个快捷按钮，点一下把倍数输入框设成它。</b>
     * {@code ×1 / ×1e3 / ×1e6 / ×1e12 / ×1e18}，顺序就是按钮的顺序。
     *
     * <p>用 {@link BigInteger} 而不是 {@code long}：这一档产品的数量本来就要越过 {@code long}（用户的原话是"一次样板产出
     * 2^63 个"），而乘法的结果（{@code 1 × 10^18}）恰好还在 {@code long} 里，{@code 10^18 × 10^18} 就不在了——所以
     * <b>这里只声明倍数，乘积的宽度由结算体用 {@code BigInteger} 算</b>，中间不落进任何一个 {@code long}。</p>
     *
     * <p>它们<b>只是快捷输入</b>，不是可选档位的全集：倍数本身是玩家随便填的十进制整数（见
     * {@link #pe$setMultiplierText}），这五个数只是"最常用的那五个"。</p>
     */
    public static final BigInteger[] PE_MULTIPLIERS = { BigInteger.ONE, BigInteger.valueOf(1000L),
        BigInteger.valueOf(1000000L), BigInteger.valueOf(1000000000000L), BigInteger.TEN.pow(18) };

    /** 缺省倍率 {@code 10^18}：用户点名的那一档——平衡不是问题，这一档就是为了好玩。缺键/解析失败都落回它。 */
    public static final BigInteger PE_MULTIPLIER_DEFAULT = BigInteger.TEN.pow(18);

    /**
     * <b>单格变体上限。</b>{@link #provideCrafting} 会把一张样板按输入展开成多张（多重输入），所以一条样板格可能变成
     * 好几张样板进 AE2 的合成缓存。这个上限是硬的：超过就播<b>不展开</b>的那一张并记一条诊断。
     */
    public static final int PE_MAX_VARIANTS_PER_SLOT = 64;

    /**
     * <b>整个端口的上限。</b>{@code 27 格 × 64} 是 1728 张，那会把 AE2 每次重建合成网格的代价乘上三个数量级；
     * 超过这个数就整口退回"每格一张"。
     */
    public static final int PE_MAX_VARIANTS_PER_PORT = 256;

    /**
     * 倍数文本的长度上限（十进制位数）。它<b>不是数量的上限</b>——{@code 10^30} 的封顶在
     * {@code PeIndustrialOutputs#pe$amount} 里，只此一处；这里只挡住"一个玩家塞进来一千位数字"这种把服务端
     * {@code BigInteger} 乘法拖慢的输入，31 位（{@code 10^30}）本来就够用。
     */
    private static final int PE_MULTIPLIER_TEXT_MAX = 32;

    /** 倍数、两个开关在方块存档里的键；与那 27 格同在一个复合标签（{@code NBT_INDUSTRIAL_PATTERNS}）里。 */
    private static final String PE_TAG_MULTIPLIER = "peMultiplier";
    private static final String PE_TAG_ORE_DICT = "peOreDictInput";
    private static final String PE_TAG_MULTI_INPUT = "peMultiInput";

    /**
     * 一次推入的放大倍数（十进制文本，服务端权威）。写进方块 NBT，所以重载后还在；缺省 {@link #PE_MULTIPLIER_DEFAULT}。
     */
    private BigInteger pe$multiplier = PE_MULTIPLIER_DEFAULT;
    /** <b>矿典输入</b>：这张样板的输入可以由矿典等价物满足（{@link PeIndustrialPatternVariant#canSubstitute()}）。缺省开。 */
    private boolean pe$oreDictInput = true;
    /** <b>多重输入</b>：任意一个输入到货就够。缺省开。 */
    private boolean pe$multiInput = true;

    /** 这个端口属于哪座方块：{@link #functional()} 与产物注入都问它。 */
    private final MTEHatchProjectEBase pe$host;
    /** 上一次广播给网络的槽位内容，按槽号对齐；换过一个 {@code ItemStack} 对象就算变了。 */
    private final ItemStack[] pe$announced;
    /** 上一次广播时这个端口是否在服务；从"在"变成"不在"也必须广播一次。 */
    private boolean pe$announcedOn;
    /** 上一次广播时两个输入开关的值：翻一次就是"展开方式变了"，同样要广播（见 {@link #pe$patternsChanged()}）。 */
    private boolean pe$announcedOreDict = true;
    private boolean pe$announcedMultiInput = true;

    public MTEHatchIndustrialPort(MTEHatchProjectEBase host, int aTier) {
        super(
            "pe.industrial.transmutation",
            aTier,
            PE_PATTERN_SLOTS,
            new String[] { "Industrial transmutation pattern area", "Slots: " + PE_PATTERN_SLOTS },
            new ITexture[0][0][0]);
        this.pe$host = host;
        this.pe$announced = new ItemStack[PE_PATTERN_SLOTS];
        // 排序会把样板挤进前几格，而下面每一个绝对槽号（以及存档里的槽位表）都按原位读。
        this.disableSort = true;
    }

    /** 库存格数，恒为 {@value #PE_PATTERN_SLOTS}。 */
    public final int pe$inventorySize() {
        return PE_PATTERN_SLOTS;
    }

    // ---------------------------------------------------------------- 放大倍数、两个输入开关

    /**
     * 当前倍数本身；结算体直接拿它去乘样板自己的产物数量。
     *
     * <p>它不是"第几档"：倍数由玩家在窗口里手填（{@link #pe$setMultiplierText}），{@link #PE_MULTIPLIERS} 那五个数
     * 只是快捷按钮。</p>
     */
    public final BigInteger pe$multiplier() {
        return pe$multiplier;
    }

    /** 当前倍数（十进制文本）；窗口的输入框与那段进度条通道都读它，服务端权威。 */
    public final String pe$multiplierText() {
        return pe$multiplier.toString();
    }

    /**
     * <b>服务端权威地设一次倍数。</b>只认十进制整数字面量：空串/非法字符/超长一律回 {@code 1}，负号与 0 抬到
     * {@code 1}（倍数不能小于 1）。<b>这里没有上限</b>——{@code 10^30} 的封顶只在
     * {@code PeIndustrialOutputs#pe$amount} 里，两处各封一次就是两套答案。
     */
    public final void pe$setMultiplierText(String text) {
        pe$multiplier = pe$parseInput(text);
    }

    /** 矿典输入开关：AE2 的合成计算按它决定这条样板的输入能不能被矿典等价物满足。 */
    public final boolean pe$oreDictInput() {
        return pe$oreDictInput;
    }

    /** 多重输入开关：任意一个输入到货就够（{@code provideCrafting} 按它展开成每个输入一张）。 */
    public final boolean pe$multiInput() {
        return pe$multiInput;
    }

    /** 窗口里的开关：由服务端在收到 {@code PeIndustrialMultiplierPKT} 之后调用（包 handler 只排队）。 */
    public final void pe$setOreDictInput(boolean on) {
        pe$oreDictInput = on;
    }

    /** 同上。 */
    public final void pe$setMultiInput(boolean on) {
        pe$multiInput = on;
    }

    /**
     * 输入框那一侧的解析：<b>空、非法、超长都回 {@code 1}</b>（"随便填，填坏了就当 1"），0 与负数也抬到 1。
     * 与 {@link #pe$readFromNBT} 的"缺键/读不懂回落 10^18"是两件事，所以是两个方法。
     */
    private static BigInteger pe$parseInput(String text) {
        final BigInteger value = pe$parseStrict(text);
        return value == null || value.signum() <= 0 ? BigInteger.ONE : value;
    }

    /** 严格解析：只有"全是十进制数字、长度不超限、能解析"才算数，其余答 {@code null}。 */
    private static BigInteger pe$parseStrict(String text) {
        if (text == null) return null;
        final String trimmed = text.trim();
        if (trimmed.isEmpty() || trimmed.length() > PE_MULTIPLIER_TEXT_MAX) return null;
        for (int i = 0; i < trimmed.length(); i++) {
            final char c = trimmed.charAt(i);
            if (c < '0' || c > '9') return null;
        }
        try {
            return new BigInteger(trimmed);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 存档那一侧的解析：缺键、非十进制文本、解析失败都落回缺省 {@code 10^18}。 */
    private static BigInteger pe$readMultiplier(NBTTagCompound tag) {
        if (tag == null || !tag.hasKey(PE_TAG_MULTIPLIER)) return PE_MULTIPLIER_DEFAULT;
        // 旧存档把"第几档"存成 int：getString 对非字符串标签答空串，于是它自然落到缺省值，不会读出一个错的倍数。
        final BigInteger parsed = pe$parseStrict(tag.getString(PE_TAG_MULTIPLIER));
        return parsed == null ? PE_MULTIPLIER_DEFAULT : parsed;
    }

    /** 存进方块那个复合标签；与 {@link #pe$readFromNBT} 是同一对（{@code NBT_INDUSTRIAL_PATTERNS}）。 */
    public final void pe$writeToNBT(NBTTagCompound tag) {
        if (tag == null) return;
        tag.setString(PE_TAG_MULTIPLIER, pe$multiplier.toString());
        tag.setBoolean(PE_TAG_ORE_DICT, pe$oreDictInput);
        tag.setBoolean(PE_TAG_MULTI_INPUT, pe$multiInput);
    }

    /** 读回来：倍数缺键回落 {@code 10^18}，两个开关缺键回落 {@code true}（"这个模组故意做得很强"）。 */
    public final void pe$readFromNBT(NBTTagCompound tag) {
        if (tag == null) {
            pe$multiplier = PE_MULTIPLIER_DEFAULT;
            pe$oreDictInput = true;
            pe$multiInput = true;
            return;
        }
        pe$multiplier = pe$readMultiplier(tag);
        pe$oreDictInput = !tag.hasKey(PE_TAG_ORE_DICT) || tag.getBoolean(PE_TAG_ORE_DICT);
        pe$multiInput = !tag.hasKey(PE_TAG_MULTI_INPUT) || tag.getBoolean(PE_TAG_MULTI_INPUT);
    }

    // ---------------------------------------------------------------- 槽位闸门

    /** <b>只放编码样板</b>：玩家的手、漏斗、AE2 的导出总线走的都是这一条。存档由方块直接写 {@code mInventory}，不经过这里。 */
    @Override
    public void setInventorySlotContents(int aIndex, ItemStack aStack) {
        if (aStack != null && !(aStack.getItem() instanceof ICraftingPatternItem)) return;
        // 自指样板在<b>写入这一格之前</b>就被吞掉（见 pe$reclaimSelfReferential）：进了槽它就再也推不完了。
        if (pe$reclaimSelfReferential(aStack)) return;
        super.setInventorySlotContents(aIndex, aStack);
        // 放进、换掉、清空都算"样板区变了"：NEI 那一页是实时映射，多一行少一行都要立刻重算。
        pe$announceSlots();
    }

    /**
     * 玩家或 AE2 把样板从这里拿走走的是这一条（<b>不是</b> {@link #setInventorySlotContents}：槽位取出是
     * {@code IInventory#decrStackSize}），所以那一行必须在同一个写口上消失，否则它会一直挂到下一次有人动样板区。
     */
    @Override
    public ItemStack decrStackSize(int aIndex, int aAmount) {
        final ItemStack taken = super.decrStackSize(aIndex, aAmount);
        if (taken != null) pe$announceSlots();
        return taken;
    }

    /** 样板区变了：只有服务端、且本端口确实在服务时，才需要让 NEI 那一页重算（客户端那一侧只是同一份镜像的使用者）。 */
    private void pe$announceSlots() {
        if (!functional()) return;
        final IGregTechTileEntity base = pe$host == null ? null : pe$host.getBaseMetaTileEntity();
        if (base == null) return;
        final World world = base.getWorld();
        if (world == null || world.isRemote) return;
        PeIndustrialPatternBook.pe$hatchChanged(world, base.getXCoord(), base.getYCoord(), base.getZCoord());
    }

    /** 同一道闸门的面路径；父类仍然有最后一句话（正面、电路槽、配方过滤）。 */
    @Override
    public boolean allowPutStack(IGregTechTileEntity aBaseMetaTileEntity, int aIndex, ForgeDirection side,
        ItemStack aStack) {
        if (aStack == null || !(aStack.getItem() instanceof ICraftingPatternItem)) return false;
        // 这一条是<b>只读预检</b>，一次放入可能被问好几遍，所以它绝不回收。自指样板必须答"能放"：它要在下面那个提交口被
        // 吞掉，预检答"不能"只会让这叠样板卡在光标上（另外三个条件照旧由父类说）。
        final boolean allowed = super.allowPutStack(aBaseMetaTileEntity, aIndex, side, aStack);
        return allowed || pe$selfReferentialHere(aStack);
    }

    // ---------------------------------------------------------------- 自指样板：当场吞掉并回收

    /** 「非法样板已被回收」：本切片不新增 .lang 键，缺键时回落到这个字面量（与 {@code PEGTHatchPatternGui#label} 同一写法）。 */
    private static final String PE_RECLAIMED_KEY = "pe.industrial.pattern.reclaimed";
    private static final String PE_RECLAIMED_TEXT = "非法样板已被回收";

    /**
     * <b>自指样板（产物里含着自己一个输入的那一种）AE2 的合成 CPU 永远推不完</b>：每一 tick 重派一次，终端里只留下一个
     * 永不结束的「合成模拟」。所以这种样板在<b>写入格子之前</b>就被吞掉，换一张空白样板送回 ME 网络。
     *
     * <p><b>为什么只有这一个口回收。</b>{@link #allowPutStack} 是预检、可能一次放入被问好几遍，从它里面回收就会回收好几张；
     * {@link #setInventorySlotContents} 才是一次提交的唯一落点。存档走 {@code MTEHatchProjectEBase#pe$loadSlots}，那里
     * 直接写 {@code mInventory}，根本不经过这里——所以读档永远不会触发回收（旧存档里的自指样板照旧躺着、照旧推不动）。</p>
     *
     * @return {@code true} 表示这张样板已被吞掉，调用方不得再写这一格
     */
    private boolean pe$reclaimSelfReferential(ItemStack aStack) {
        if (aStack == null || aStack.stackSize <= 0 || !pe$selfReferentialHere(aStack)) return false;
        final ItemStack blank = pe$blankPattern();
        if (blank == null) {
            // 取不到 AE2 的空白样板（定义被关掉）：硬编码物品 id 是不许的，也不能静默销毁——照旧放进槽里并留一条日志。
            PEDiagnostics.note(
                "pe.industrial.reclaim",
                new IllegalStateException(
                    "AE2 defines no blank pattern; the self-referential pattern was stored unchanged"));
            return false;
        }
        final World world = pe$world();
        final int units = aStack.stackSize;
        // 一次提交只算一次事件：这一叠全是同一张非法样板，每张换一张空白样板（多张就是多张，不吞玩家的东西）。
        final EntityPlayer player = pe$insertingPlayer(world);
        for (int i = 0; i < units; i++) {
            final ItemStack one = blank.copy();
            one.stackSize = 1;
            pe$reclaimOne(one, player, world);
        }
        pe$announceReclaimed(units, player);
        return true;
    }

    /**
     * <b>自指样板的判据</b>：任意一个产物与任意一个输入是同一件东西（同物品 + 同元数据）。用 {@code getCondensed*}
     * ——去重过的有效格，与 {@code provideCrafting} 广播的是同一张表，所以这里说"自指"的一定就是那张永远推不完的样板。
     */
    private static boolean pe$selfReferential(ICraftingPatternDetails details) {
        if (details == null) return false;
        final IAEItemStack[] inputs = details.getCondensedInputs();
        final IAEItemStack[] outputs = details.getCondensedOutputs();
        if (inputs == null || outputs == null) return false;
        for (int o = 0; o < outputs.length; o++) {
            final IAEItemStack output = outputs[o];
            if (output == null || output.getItem() == null) continue;
            for (int i = 0; i < inputs.length; i++) {
                final IAEItemStack input = inputs[i];
                if (input == null) continue;
                if (output.getItem() == input.getItem() && output.getItemDamage() == input.getItemDamage()) return true;
            }
        }
        return false;
    }

    /** 这张样板此刻是不是自指样板：只有服务端解一次；客户端与解不出来的都答 {@code false}（行为与改动前一致）。 */
    private boolean pe$selfReferentialHere(ItemStack aStack) {
        final World world = pe$world();
        if (world == null || world.isRemote || aStack == null) return false;
        try {
            return pe$selfReferential(pe$decode(aStack, world));
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.reclaim", t);
            return false;
        }
    }

    /** AE2 自己的空白样板（rv3：{@code definitions().materials().blankPattern()}），不硬编码物品 id 与元数据。 */
    private static ItemStack pe$blankPattern() {
        try {
            return AEApi.instance()
                .definitions()
                .materials()
                .blankPattern()
                .maybeStack(1)
                .orNull();
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.reclaim", t);
            return null;
        }
    }

    /**
     * <b>一张非法样板换一张空白样板，一件都不丢。</b>先送进 ME 网络；网络不在（没接无线接入器/没频道）或拒收时给放入的
     * 玩家，连他也收不下才掉在方块旁边。
     *
     * <p><b>为什么不会吃到放大倍数。</b>{@link MTEHatchProjectEBase#pe$storeBulk(ItemStack, BigInteger)} 存的就是
     * 它被告知的量，倍数是在 {@code PeIndustrialOutputs#pe$amount} 那一个调用点上乘的——这里传 {@code ONE}，所以进网络的
     * 恰好是一张，与玩家填的 10^18 无关。</p>
     */
    private void pe$reclaimOne(ItemStack blank, EntityPlayer player, World world) {
        final MTEHatchProjectEBase host = pe$host;
        try {
            // 先问 isActive()：网络不在时 pe$storeBulk 只会把它压进缓存等一次永远不会来的 flush，那不算"送进网络"。
            if (host != null && host.isActive() && host.pe$storeBulk(blank, BigInteger.ONE)) return;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.reclaim", t);
        }
        if (player != null) {
            if (!player.inventory.addItemStackToInventory(blank)) player.dropPlayerItemWithRandomChoice(blank, false);
            return;
        }
        final IGregTechTileEntity base = host == null ? null : host.getBaseMetaTileEntity();
        if (base == null || world == null) return;
        world.spawnEntityInWorld(
            new EntityItem(world, base.getXCoord() + 0.5D, base.getYCoord() + 1.5D, base.getZCoord() + 0.5D, blank));
    }

    /**
     * 放入这张样板的那个人：样板区只在 {@code PeIndustrialTableContainer} 里露出来，所以"开着这个容器、而容器背后的库存就是
     * 这个端口"的玩家就是刚动手的那位。漏斗/导出总线没有玩家，答 {@code null}（那一侧只留一条日志）。
     */
    private EntityPlayer pe$insertingPlayer(World world) {
        if (world == null || world.playerEntities == null) return null;
        for (int i = 0; i < world.playerEntities.size(); i++) {
            final Object entry = world.playerEntities.get(i);
            if (!(entry instanceof EntityPlayer)) continue;
            final EntityPlayer player = (EntityPlayer) entry;
            if (player.openContainer instanceof PeIndustrialTableContainer
                && ((PeIndustrialTableContainer) player.openContainer).pe$patterns() == this) {
                return player;
            }
        }
        return null;
    }

    /** 说一句「非法样板已被回收」：有玩家就发到他的聊天栏，没有玩家（自动化）就走既有诊断通道，一次事件一行。 */
    private void pe$announceReclaimed(int units, EntityPlayer player) {
        if (player != null) {
            player.addChatMessage(new ChatComponentText(pe$label(PE_RECLAIMED_KEY, PE_RECLAIMED_TEXT)));
            return;
        }
        PEDiagnostics.note(
            "pe.industrial.reclaim",
            new IllegalStateException(
                "reclaimed " + units + " self-referential pattern(s) into blank patterns; no player to tell"));
    }

    /** 一条文案：有翻译就用翻译，缺键就用字面量（本切片不新增 .lang 键）。 */
    private static String pe$label(String key, String fallback) {
        final String text = StatCollector.translateToLocal(key);
        return text == null || text.isEmpty() || key.equals(text) ? fallback : text;
    }

    // ---------------------------------------------------------------- AE2 的样板 provider

    /**
     * 把每一个非空槽的编码样板广播给网络，<b>medium 是这个端口</b>。
     *
     * <p><b>两个输入开关都在这一步落地</b>（{@link PeIndustrialPatternVariant}）：多重输入先展开成"每个输入一张"，
     * 矿典输入再把每一张的 {@code canSubstitute()} 改成开关值。所以广播出去的可能是每格好几张样板。</p>
     *
     * <p><b>两个上限是硬的。</b>单格超过 {@value #PE_MAX_VARIANTS_PER_SLOT} 张就把那一格退回"不展开"，整口超过
     * {@value #PE_MAX_VARIANTS_PER_PORT} 张就整口退回"每格一张"，两种都记一条 {@link PEDiagnostics}。无界展开会把
     * AE2 每次重建合成网格的代价按变体数乘一遍，那不是这一个端口能付的账。</p>
     */
    @Override
    public void provideCrafting(ICraftingProviderHelper craftingTracker) {
        if (!functional() || craftingTracker == null) return;
        final ItemStack[] inventory = mInventory;
        if (inventory == null) return;
        final World world = pe$world();
        if (world == null) return;
        final int size = Math.min(pe$inventorySize(), inventory.length);
        final List<List<ICraftingPatternDetails>> perSlot = new ArrayList<List<ICraftingPatternDetails>>(size);
        int total = 0;
        for (int i = 0; i < size; i++) {
            final List<ICraftingPatternDetails> variants = pe$variantsFor(inventory[i], world, true);
            total += variants.size();
            perSlot.add(variants);
        }
        if (total > PE_MAX_VARIANTS_PER_PORT) {
            PEDiagnostics.note("pe.industrial.variants", new IllegalStateException(
                "port would advertise " + total + " pattern variants, above the cap " + PE_MAX_VARIANTS_PER_PORT
                    + "; advertising every pattern unexpanded"));
            perSlot.clear();
            for (int i = 0; i < size; i++) perSlot.add(pe$variantsFor(inventory[i], world, false));
        }
        for (List<ICraftingPatternDetails> variants : perSlot) {
            for (ICraftingPatternDetails details : variants) craftingTracker.addCraftingOption(this, details);
        }
    }

    /**
     * 一格样板这一次要广播的清单；空清单表示这一格没有内容。
     *
     * @param expand 为 {@code false} 时只套矿典开关、不展开多重输入（整口超限时走这一支）
     */
    private List<ICraftingPatternDetails> pe$variantsFor(ItemStack pattern, World world, boolean expand) {
        if (pattern == null || !(pattern.getItem() instanceof ICraftingPatternItem)) {
            return new ArrayList<ICraftingPatternDetails>(0);
        }
        try {
            final ICraftingPatternDetails details = pe$decode(pattern, world);
            final List<ICraftingPatternDetails> built = PeIndustrialPatternVariant.pe$variants(details,
                pe$oreDictInput, expand && pe$multiInput, PE_MAX_VARIANTS_PER_SLOT);
            if (built != null) return built;
            PEDiagnostics.note("pe.industrial.variants", new IllegalStateException(
                "pattern has more inputs than the per-slot variant cap " + PE_MAX_VARIANTS_PER_SLOT
                    + "; advertising it unexpanded"));
            return PeIndustrialPatternVariant.pe$variants(details, pe$oreDictInput, false, PE_MAX_VARIANTS_PER_SLOT);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.provide", t);
            return new ArrayList<ICraftingPatternDetails>(0);
        }
    }

    /**
     * 解一格编码样板（{@link ICraftingPatternItem#getPatternForItem}）：不是编码样板、方块还没落地、或 AE2 解不出来时
     * 答 {@code null}。
     */
    public ICraftingPatternDetails pe$decode(ItemStack pattern, World world) {
        if (pattern == null || world == null || !(pattern.getItem() instanceof ICraftingPatternItem)) return null;
        return ((ICraftingPatternItem) pattern.getItem()).getPatternForItem(pattern, world);
    }

    /**
     * ME 合成 CPU 的那一次推入：整份在这里当场结算。{@code false} 的含义是"再试一次"——AE2 会把合成缓冲区还回去、
     * 把任务留到下一 tick，所以拒绝必须发生在写入之前（见 {@link PeIndustrialTransmutation}）。
     */
    @Override
    public boolean pushPattern(ICraftingPatternDetails details, InventoryCrafting table) {
        if (!functional() || pe$host == null || details == null || table == null) return false;
        try {
            return PeIndustrialTransmutation.pe$craft(pe$host, this, details, table);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.push", t);
            return false;
        }
    }

    /** 恒 {@code false}：一次推入在 {@link #pushPattern} 里就结算完了，没有批次在飞。 */
    @Override
    public boolean isBusy() {
        return false;
    }

    /**
     * 网络看到的样板区与上一次广播的是否不同，并把新的一份记下来。方块每秒问一次；答案为 {@code true} 时它发一个
     * {@code MENetworkCraftingPatternChange}。服务状态也算在答案里，所以"桌被拆掉"同样会广播一次。
     *
     * <p>同一个答案也顺便喂给 NEI 那一页的数据源：这是<b>所有</b>槽位改动都会经过的那一个比较（两个写口只是让它早一秒发生），
     * 所以任何绕过 {@code setInventorySlotContents}/{@code decrStackSize} 的改写最迟一秒后也会出现在页面上。</p>
     *
     * <p><b>两个输入开关也算在这里。</b>它们改的是这一格样板<b>被展开成几张</b>（{@code provideCrafting} 读它们），
     * 所以翻转一次就是"网络看到的样板变了"——不用另开一条通知路径，方块的每秒检查最晚一秒后就会广播。</p>
     */
    public final boolean pe$patternsChanged() {
        final boolean on = functional();
        boolean changed = on != pe$announcedOn;
        pe$announcedOn = on;
        if (pe$oreDictInput != pe$announcedOreDict || pe$multiInput != pe$announcedMultiInput) {
            pe$announcedOreDict = pe$oreDictInput;
            pe$announcedMultiInput = pe$multiInput;
            changed = true;
        }
        final ItemStack[] inventory = mInventory;
        for (int i = 0; i < pe$announced.length; i++) {
            final ItemStack now = on && inventory != null && i < inventory.length ? inventory[i] : null;
            if (now != pe$announced[i]) {
                pe$announced[i] = now;
                changed = true;
            }
        }
        // 只在"还在服务"时报：桌被拆那一刻 NEI 那一页由 pe$detach 收走这一座，不必再推导一次。
        if (changed && on) pe$announceSlots();
        return changed;
    }

    /** 方块所在的世界，或者方块还没落地时的 {@code null}。 */
    private World pe$world() {
        final IGregTechTileEntity base = pe$host == null ? null : pe$host.getBaseMetaTileEntity();
        return base == null ? null : base.getWorld();
    }

    // ---------------------------------------------------------------- 形状

    /**
     * <b>工业态开着才服务。</b>工业态本身是方块的答案（{@code pe$industrialMode}：这一档支持 + 配置开 + 正上方压着桌），
     * 所以这里不重复判任何一个条件——重复判就是第二套答案。
     */
    public boolean functional() {
        return pe$host != null && pe$host.pe$industrialMode();
    }

    /** 宿主是方块；端口从不作为方块落地，这里只要没有副作用。 */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchIndustrialPort(pe$host, mTier);
    }

    /** 最后一格的下一格：父类否则会把最后一个真样板槽变成幽灵电路槽。 */
    @Override
    public int getCircuitSlot() {
        return PE_PATTERN_SLOTS;
    }

    @Override
    public boolean isValidSlot(int aIndex) {
        return aIndex >= 0 && aIndex < PE_PATTERN_SLOTS;
    }
}
