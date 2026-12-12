package moze_intel.projecte.integration.gt;

import java.lang.ref.WeakReference;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.registry.GameRegistry;
import net.minecraft.block.Block;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTankInfo;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.implementations.IPowerChannelState;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.networking.energy.IEnergySource;
import appeng.api.networking.events.MENetworkCraftingPatternChange;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.MachineSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.util.item.AEItemStack;
import appeng.api.storage.data.IItemList;
import appeng.api.util.AECableType;
import appeng.api.util.DimensionalCoord;
import moze_intel.projecte.integration.ae2.ChamberPatternHost;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import appeng.util.Platform;
import gregtech.api.GregTechAPI;
import gregtech.api.enums.ItemList;
import gregtech.api.interfaces.IItemContainer;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.items.MetaGeneratedTool;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.objects.XSTR;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchOutputBus;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.render.TextureFactory;
import gregtech.api.util.GTUtility;
import gregtech.common.items.ItemIntegratedCircuit;
import gregtech.common.tileentities.machines.IDualInputHatch;
import gregtech.common.tileentities.machines.IDualInputHatchWithPattern;
import gregtech.common.tileentities.machines.IDualInputInventory;
import gregtech.common.tileentities.machines.IDualInputInventoryWithPattern;
import moze_intel.projecte.PECore;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.utils.Constants;
import moze_intel.projecte.utils.PELogger;
import tectech.thing.CustomItemList;
import tectech.thing.item.ItemAstralArrayFabricator;
import tectech.thing.metaTileEntity.multi.godforge.MTEBaseModule;

/**
 * Base of every ProjectE GregTech hatch: one block that has to be able to fill several of GT's typed hatch roles at
 * once, plus an ME node.
 *
 * <p>Wave 1 is the ME output bus, so the main tile itself extends {@link MTEHatchOutputBus}: GT's collectors ask
 * {@code instanceof MTEHatchOutputBus} ({@code MTEMultiBlockBase.java:1968} and {@code :2100}), therefore the main tile
 * passes every read-side cast in GT without a single injected line. The other rows of {@link HatchRole} - output hatch,
 * input bus, muffler, maintenance, ... - are typed to unrelated classes and Java allows one superclass only, so they are
 * carried by <b>ports</b>: real {@code MTEHatch*} instances owned by this tile, sharing its block and its
 * {@link IGregTechTileEntity}, and never ticked. Each port gets its own view of the base tile
 * ({@link #pe$tileView}) because GT's {@code setBaseMetaTileEntity} writes the tile's MTE slot
 * ({@code MetaTileEntity.java:149-159}); the view swallows that write so the main tile stays the block's MTE.</p>
 *
 * <p><b>The fluid output and the muffler are ports too</b> (roles 5 and 7, added by the wave that made their rows real):
 * a real {@code MTEHatchOutputME} whose AE2 node is <em>this</em> block's ({@code MTEHatchOutputMEPort}) and a real
 * {@code MTEHatchMuffler} whose reduction is a function of this block's tier ({@code MTEHatchMufflerPort}). Both are in
 * {@link #pe$ports()} whenever their role is registered, both are written into a child tag by
 * {@link #saveNBTData}, and both short-circuit while their role is off.</p>
 *
 * <p><b>One role does not need a port in GT's list at all.</b> GregTech asks the base tile's MTE whether it is an
 * {@link IDualInputHatch} and moves that object into {@code mDualInputHatches} before it ever looks for a
 * {@code MTEHatchInputBus} ({@code MTEMultiBlockBase.java:2076-2081}), so this class implements the interface and
 * forwards every call to the pattern port, which is the object that really holds the patterns. That is how role 1
 * reaches {@code doCheckRecipe} (:1040-1068), {@code getAllStoredInputs} (:1814-1821) and {@code drain} (:1740-1754)
 * with no injected line at all.</p>
 *
 * <p><b>Roles 2 and 3 take that same route, because it is the only one they have.</b> The manual input
 * ({@link MTEHatchManualInputPort}) and the stocking input ({@link MTEHatchStockingInputPort}) are real
 * {@code MTEHatchInputBus} instances owned by this block, but neither may be put into {@code mInputBusses} - the
 * collector above diverts this block as a whole into {@code mDualInputHatches} and returns, so a bus of it would never be
 * read. Each of the two is therefore one more member of {@link #inventories()}, exactly like the pattern slots, switched
 * by its own role bit: the manual region hands out its own slots live, and role 3 hands out what this block's AE2 node
 * <em>can</em> give, charging the difference after the check through the injected window the class below describes. See
 * the two classes for what "live" has to mean on this path.</p>
 *
 * <p><b>Two persistent sets, both empty by default, both a {@code long[]} mask over {@link HatchRole#bit()}.</b> Each one is
 * stored as one NBT key per mask word - {@value #NBT_REGISTERED_ROLES} and {@value #NBT_ACTIVE_ROLES} plus the word index -
 * and both the save and the load go through the one codec ({@link HatchRole#pe$readMask} / {@link HatchRole#pe$writeMask}),
 * whose width comes from {@link HatchRole#words()}. There is no narrow legacy key any more: the {@code int}, and later the
 * single {@code long}, are both gone with the widening to rows 64-66.</p>
 * <ul>
 * <li>{@code registeredRoles} - everything the player has ever switched on. Only
 * these roles are put into GT's hatch lists, so a fresh block is not a hatch at all and occupies no hatch slot.</li>
 * <li>{@code activeRoles} - what currently does something. Switching a role off removes
 * it from here only: it stays registered, keeps its slot and the host structure stays intact, but the data paths below
 * short-circuit.</li>
 * </ul>
 * <p>Releasing a placeholder removes the role from both sets, which is the only way to give the slot back; GT re-checks
 * the structure on the next scan, hence the chat hint that the machine may have to be re-formed.</p>
 *
 * <p><b>What a block can be</b> is a third, static question, not a per tile one: {@link #pe$supportedRoles()}, answered
 * by each block class. The GUI draws a row for the supported roles only, never for the rest of the table, and
 * {@link #pe$applyFromGui} refuses a role outside the set even if a packet names it.
 * The same gate covers the two row parameters that are not list rows either: {@link #PE_OP_AIR_MODE} (role 15's gas
 * path, refused on every block without that row - see {@link #pe$airModeEffective()}) is answered only where
 * {@link #pe$supportsRole} says yes, so a hand built packet cannot put a red matter hatch into a mode whose port it
 * does not carry.</p>
 *
 * <p><b>ME half</b>, mirroring GT's own {@code MTEHatchOutputBusME}: the proxy is created lazily against the
 * <em>base</em> tile entity, which is the {@link IGridProxyable} AE2 knows ({@code BaseMetaTileEntity.java:92} and
 * {@code :2129-2141}), asks for a channel, connects on every face (see {@link #getCableConnectionType} for why this
 * block is wider than GT's own hatch there), and is written to/read from NBT with the tile.</p>
 *
 * <p>WAILA 呈现：已裁决不做（见计划） - the role states are shown by {@link #getInfoData()} only.</p>
 */
public abstract class MTEHatchProjectEBase extends MTEHatchOutputBus
    implements IGridProxyable, IPowerChannelState, ICraftingProvider, ChamberPatternHost,
    IDualInputHatch, IDualInputHatchWithPattern, MTEHatchStockingInputPort.PEStockingRecipeHook {

    /**
     * 石化模块三张配方表的挂载点，<b>只挂一次</b>：{@link PePetrochemical#pe$schedule()} 把注册排进
     * {@code GregTechAPI.sAfterGTPostload}（排空过时就地注册一次，见那里的兜底）。
     *
     * <p><b>为什么挂在这个类的类初始化上。</b>配方表必须在 NEI 建分类之前、在第一次配方检查之前就存在，而这条线上最早
     * 确定会跑的一次加载是 {@code GTContent.register()}：它由 {@code PeGtInitMixin} 挂在
     * {@code LoaderMetaTileEntities.run()} 上（{@code GTMod.java:322}，即在 postload 之前），并在那里 {@code new}
     * 出三个仓室方块——子类初始化必然先初始化本类，所以本块正好落在那个时刻，两侧（客户端与服务端）都跑。
     * {@code GTContent} 与 {@code GTRecipes} 本轮不在可改范围内，而这张钩子必须从某个加载点发出；本类是整条仓室线的
     * 共同父类，也就是最不容易随某一个方块改动而失效的那一处。</p>
     *
     * <p><b>为什么不在每次结构检查里挂。</b>{@code pe$attach} 已经在那个频率上跑（{@code PeBigParallel} 的注册就在
     * 那里），但一条每帧结构检查都要问一次的钩子，会让"表什么时候存在"变成"玩家什么时候把方块摆下去"，而 NEI 的
     * 分类在单人游戏里可能已经建完了。</p>
     */
    static {
        PePetrochemical.pe$schedule();
    }

    /** GUI/packet operations, see {@link #pe$applyFromGui}. */
    public static final byte PE_OP_DISABLE = 0;
    public static final byte PE_OP_ENABLE = 1;
    public static final byte PE_OP_RELEASE = 2;
    /** Enables every role this build actually implements; the convenience button of the GUI. */
    public static final byte PE_OP_ENABLE_AVAILABLE = 3;
    /**
     * Adds the signed step of the packet ({@link PEGTHatchNetwork.RoleMessage}) to role 16's requested computation, then
     * clamps it to {@link #PE_COMPUTATION_MIN}..{@link #PE_COMPUTATION_MAX}. The only operation that carries a number;
     * the step is the client's (1000, or 10000 with Shift held) because only the client knows the key state.
     */
    public static final byte PE_OP_COMPUTATION = 4;
    public static final byte PE_OP_HARMONY_TIME = 5;
    public static final byte PE_OP_HARMONY_CHANCE = 6;
    /**
     * Role 27's exponent as the player typed it into the role panel: <b>the absolute value, not a step</b>, in milli-units
     * ({@value #PE_SPECTRAL_EXPONENT_MIN}..{@value #PE_SPECTRAL_EXPONENT_MAX}). It replaces the stored number instead of
     * moving it, because the panel's editor is a text field and a text field has nothing to step - the two step operations
     * are {@link #PE_OP_COMPUTATION} and the harmony pair above.
     */
    public static final byte PE_OP_SPECTRAL_EXPONENT = 7;
    /**
     * The submodule switch ({@link #pe$childInherit()}) as the role panel's row shows it: <b>the absolute state</b>, not a
     * step - {@code value != 0} switches inheritance on and {@code 0} switches it off, the same shape
     * {@link #PE_OP_SPECTRAL_EXPONENT} uses and for the same reason. It is the only operation of this class that changes
     * nothing but {@link #NBT_CHILD_INHERIT}: no role bit moves, no port appears or disappears, and no structure check is
     * asked for, because the switch decides what a <em>submodule</em> may use, never what this block itself does.
     */
    public static final byte PE_OP_CHILD_INHERIT = 8;
    /**
     * Role 29's cycle button: <b>the direction the claim was stepped in</b>, {@code -1} or {@code +1}, applied by
     * {@link #pe$cycleSecondSelfMap(int)}. A direction and not an absolute name, because the list the claim walks is the
     * host's own and only the block can read it - a client that sent a name would be proposing a map this machine may not
     * offer at all.
     */
    public static final byte PE_OP_SECOND_SELF = 9;
    public static final byte PE_OP_SECOND_SELF_SELECT = 13;
    /**
     * Role 27's cycle button: <b>the absolute order</b> the amplification is applied in, {@link #PE_SPECTRAL_PARALLEL_FIRST}
     * or {@link #PE_SPECTRAL_AMPLIFY_FIRST}, written by {@link #pe$setSpectralOrder(int)}. An operation of its own next to
     * the role 29 row above (9 = the map direction, 11 = this one) for their reason:
     * {@code PEGTHatchNetwork.RoleMessage} carries one {@code int}, so an order and a step would be the same number on the
     * wire and the server would have to guess which of the two the player pressed.
     */
    public static final int PE_OP_SPECTRAL_ORDER = 11;
    /**
     * Role 24's slot: <b>the direction the click moved the astral arrays in</b>, {@code +1} to put the held stack in and
     * {@code -1} to give the slot back, applied by {@link #pe$moveAstral(EntityPlayer, int)}. A direction and not an
     * amount, because the amount is an answer only the block can give - how much room is left under
     * {@link #PE_ASTRAL_SLOT_CAP}, and what the hand actually holds. {@link #PE_OP_DAISY_FIELD} and the five count
     * rows of the mana trio ({@link #PE_OP_VACUUM_DAYBLOOM}..{@link #PE_OP_OVERGROWTH_SEED}) are the six others that carry
     * a direction, for the same reason; every remaining one carries either nothing or a number that is itself the value
     * ({@link #PE_OP_COMPUTATION}), and a direction would be indistinguishable from such a number on the one {@code int}
     * {@code PEGTHatchNetwork.RoleMessage} has.
     */
    public static final byte PE_OP_ASTRAL_ARRAYS = 12;
    /**
     * Role 23's parallel ceiling as the player typed it into the role panel: <b>the absolute number</b>, not a step, and
     * so the same shape {@link #PE_OP_SPECTRAL_EXPONENT} has for role 27 - a text field has nothing to step. It caps the
     * parallel <em>exponent</em> and not the parallel count; {@link PeAstralOverflow} says why those are two different
     * numbers and why only the exponent may be clamped.
     */
    public static final byte PE_OP_HARMONY_PARALLEL = 14;
    /**
     * Role 23's guaranteed spacetime switch ({@link #pe$harmonySpacetime()}) as the role panel's row shows it:
     * <b>the absolute state</b>, not a step - {@code value != 0} switches the supplement on and {@code 0} switches it off,
     * the shape {@link #PE_OP_CHILD_INHERIT} uses and for its reason. It changes nothing but
     * {@link #NBT_HARMONY_SPACETIME}: no role bit moves, no port appears or disappears and no structure check is asked for,
     * because the switch decides only what this block adds to a batch the eye of harmony has already finished.
     */
    public static final byte PE_OP_HARMONY_SPACETIME = 15;
    /**
     * Role 36's <b>restart-temperature</b> row: <b>the signed step in percent</b>, applied by
     * {@code pe$stepReactorThreshold} (which snaps and clamps it, so a hand built message can move the number to either
     * end of {@link #PE_REACTOR_THRESHOLD_MIN}..{@link #PE_REACTOR_THRESHOLD_MAX} and no further). A step and not an
     * absolute value for the same reason {@link #PE_OP_COMPUTATION} carries one: the row is two buttons, and only the
     * client knows whether Shift makes the step a bigger one.
     */
    public static final byte PE_OP_REACTOR_THRESHOLD = 16;
    /**
     * Role 36's overclock switch: <b>the absolute state</b>, {@code value != 0} switches it on - the shape
     * {@link #PE_OP_CHILD_INHERIT} has, and for its reason: the row prints the answer the block gave, so an operation
     * that changes no answer is refused rather than sent.
     */
    public static final byte PE_OP_REACTOR_OVERCLOCK = 17;
    /**
     * Role 50's field: <b>the direction the click moved the pure daisies in</b>, {@code +1} to put the held flowers in and
     * {@code -1} to give the whole count back, applied by {@link #pe$moveDaisies(EntityPlayer, int)}. The shape
     * {@link #PE_OP_ASTRAL_ARRAYS} has and for its reason: the amount is an answer only the block can give - how much room
     * is left under {@link #pe$daisyCap()}, and what the hand actually holds.
     */
    public static final byte PE_OP_DAISY_FIELD = 18;
    /**
     * Rows 44/45's <b>five count rows, one operation each</b> (this one and the four below it): <b>the direction the
     * click moved the count in</b>, {@code +1} to put the held flowers in and {@code -1} to give the whole count back,
     * applied by that row's own move method ({@link #pe$moveVacuumDaybloom(EntityPlayer, int)} and its four siblings).
     * Five operations and not one, because {@code PEGTHatchNetwork.RoleMessage} carries a single {@code int} and rows 44
     * and 45 each own two and three counts: nothing but the operation number could say which count a direction belongs
     * to. The shape is {@link #PE_OP_DAISY_FIELD}'s, and for its reason - the amount is an answer only the block can
     * give.
     */
    public static final byte PE_OP_VACUUM_DAYBLOOM = 19;
    /** Row 44's second count (夜颠茄); see {@link #PE_OP_VACUUM_DAYBLOOM}. */
    public static final byte PE_OP_VACUUM_NIGHTSHADE = 20;
    /** Row 45's first count (火红莲); see {@link #PE_OP_VACUUM_DAYBLOOM}. */
    public static final byte PE_OP_ENDOFLAME = 21;
    /** Row 45's second count (启命英); see {@link #PE_OP_VACUUM_DAYBLOOM}. */
    public static final byte PE_OP_DANDELIFEON = 22;
    /** Row 45's third count (增生之种); see {@link #PE_OP_VACUUM_DAYBLOOM}. */
    public static final byte PE_OP_OVERGROWTH_SEED = 23;
    /**
     * Action: buy one PCB factory structure. {@code value} is a {@link PePcbUpgrade#index()} - a row, not a step - and the
     * whole price is charged in one transaction ({@link PePcbState#install}), so a refused click changes nothing but the
     * reason the block prints. Answered with a fresh open packet, because the pane is drawn from the mask that packet
     * carries.
     */
    public static final byte PE_OP_PCB_INSTALL = 24;
    /**
     * Action: change one of role 57's ten PCB parameters. {@code value} is {@link PePcbParams#pe$intent} - the parameter
     * index in the high byte and, in the low one, a signed number of grid steps for a number ({@code D}, {@code C},
     * {@code L}, {@code I}) or {@code 0}/{@code 1} for a flag ({@code G S A O M R}) - so one operation covers the whole
     * block of ten and an index this build does not know is dropped rather than guessed at. The stored set is replaced
     * whole and only if it still passes the formula's domain check ({@link #pe$applyPcbParam}), and the answer is a fresh
     * open packet, the channel {@link #PE_OP_PCB_INSTALL} above already uses.
     */
    public static final byte PE_OP_PCB_PARAM = 25;
    /**
     * Action: write one of role 57's presets. {@code value} is the preset's column ({@link PePcbPresets}), never a number:
     * the row is the block's own ({@code PePcbPresets#pe$preset} over {@link #pe$celestialSupported()}), so a client
     * cannot ask the red matter hatch for a celestial set. The block builds the whole set beside the stored one, writes
     * the preset's line width to the controller ({@code PePcbHost#pe$setLineWidthUm}) and only then replaces its own -
     * one assignment of a set that already passed {@link PePcbParams#pe$valid()}, so a refused preset leaves both sides
     * untouched. Answered with a fresh open packet, the channel the two operations above already use, and with the one
     * line that says "no controller answered" when there was none to write to.
     */
    public static final byte PE_OP_PCB_PRESET = 26;
    /**
     * Action: switch the celestial mode of the celestial hatch ({@link PePcbParams#pe$celestial()}). {@code value} is the
     * absolute state, {@code 0} or {@code 1}. Refused on every block that does not carry the switch
     * ({@link #pe$celestialSupported()}), so a hand built packet cannot put a red matter hatch into a mode whose host
     * side it does not implement.
     */
    public static final byte PE_OP_PCB_CELESTIAL = 27;
    /**
     * 角色 61 的放射槽：{@code value} 是方向（{@code +1} 把手上那叠放进方块、{@code -1} 取出还给玩家），
     * 由 {@link #pe$moveBiosphereItem(EntityPlayer, int)} 执行。与 {@link #PE_OP_ASTRAL_ARRAYS} 同一套规矩：方向是客户端
     * 输入，所以除这两个值以外一律拒绝而不是钳位；门禁用的是<b>支持集</b>而不是注册集，因为槽比开关活得久——行关掉
     * 了槽里的东西还得拿得出来。
     *
     * <p><b>这个槽是"真持有"，不是"记一个 id"。</b>放进去的那一叠真的从玩家手里转移到方块的私有字段
     * （{@link #NBT_BIOSPHERE_ITEM}），退出重进存档仍在，且永不被消耗、永不被 GT 抽取：它不在
     * {@link #getStackInSlot(int)} 的面上，也就不在主机那份 ME 输出总线的抽取面里。</p>
     */
    public static final byte PE_OP_BIOSPHERE_ITEM = 28;
    /**
     * 角色 62 的幽灵培养皿槽：{@code value} 的正负是方向、绝对值减一是槽号（{@code +(i+1)} 记录第 i 格、
     * {@code -(i+1)} 清空第 i 格），由 {@link #pe$moveCultureDish(EntityPlayer, int, int)} 执行。越界的槽号与 0 一律拒绝。
     *
     * <p><b>"幽灵"就是不动玩家物品。</b>记录只把手上那叠<b>复制</b>一份进 {@link #NBT_HEAVEN_CULTURES}（数量归一为 1），
     * 手上的一枚不少；清空则把这一格丢掉，什么也不还给谁。这是它与角色 61 那个真持有槽的唯一差别，两边的面板文案都要
     * 把这句话说出来。</p>
     */
    public static final byte PE_OP_HEAVEN_CULTURE = 29;
    /**
     * 角色 15 的<b>气路三态循环</b>（PLAN §0.0 覆盖 2）：{@code value} 是绝对状态，{@code 0} 气态 / {@code 1} 液态 /
     * {@code 2} 稀有，由 {@link #pe$setAirMode(int)} 执行，三档各自独立存。
     *
     * <p><b>为什么是绝对值而不是方向。</b>面板上那一个按钮是循环键（气态→液态→稀有→气态），只有客户端知道它印
     * 的是哪一档；服务端收到的必须是"要变成哪一档"，否则一次迟到的包会把三态切错一格。面板读回状态的通道是描述包
     * （{@link #getDescriptionData} / {@link #onDescriptionPacket}），打开包没有这个字段。</p>
     *
     * <p><b>编号陷阱（R2）。</b>本 op 号是 {@code 30}；{@link HatchRole#HOT_INGOT_ZERO_COOLING}（"角色 30"）的
     * {@code ordinal()} 是 {@code 29}，而包里的 {@code index} 用的是 <b>ordinal</b>（角色 15 =
     * {@link HatchRole#AIR_INTAKE} = {@code 14}）。三个数字互不代替。</p>
     */
    public static final byte PE_OP_AIR_MODE = 30;
    /**
     * 角色 15 的<b>集气仓页面</b>：为玩家打开 {@link Constants#PEGT_GAS_CHAMBER_GUI}（独立容器
     * {@link PEGTHatchGasChamberContainer} + {@link PEGTHatchGasChamberGui}）。{@code value} 不读，{@code index} 必须是
     * {@link HatchRole#AIR_INTAKE} 的 ordinal、方块必须支持这一行，窗口坐标由消息里的 {@code x/y/z} 给出——
     * 服务端不复用客户端说的任何东西（{@link #pe$openGasChamber} 重新解一遍方块、距离与支持位）。
     *
     * <p><b>为什么是 op 而不是"请求某个角色的页面"（{@code PEGTHatchNetwork.requestOpenPage}）。</b>那一张表按角色号
     * 解析 {@code PEGTHatchGuiHandler#guiIdOf}，而集气仓页面是角色 15 自己的方块页面、不是某个端口的槽表：它的门禁是
     * "本块支持角色 15"，与角色开关和结构注册位都无关（标记格要能在角色关着时装上）。把它挂在这条分派链上，入口就与
     * 别的"角色操作"走同一条消息、同一处校验；页面里的气路按钮仍走 {@link #PE_OP_AIR_MODE}，这一条只负责开窗。</p>
     *
     * <p><b>编号陷阱（R2）。</b>本 op 号是 {@code 31}；角色 15 的 ordinal 是 {@code 14}，角色 30 的 ordinal 是
     * {@code 29}。三者互不代替。</p>
     */
    public static final byte PE_OP_OPEN_GAS_CHAMBER = 31;
    /**
     * 角色 63 的<b>地下油田页面</b>：为玩家打开 {@link Constants#PEGT_OIL_FIELD_GUI}（独立容器
     * {@link PEGTHatchOilFieldContainer} + {@link PEGTHatchOilFieldGui}）。与 {@link #PE_OP_OPEN_GAS_CHAMBER} 同一条形状：
     * {@code value} 不读，{@code index} 必须是 {@link HatchRole#OIL_FIELD_GUARD} 的 ordinal，坐标由消息给出但服务端
     * 重新解析方块与距离（{@link #pe$openOilFieldPage}）。三档方块打开的是同一个 id。
     *
     * <p><b>为什么是 op 而不是 {@code requestOpenPage}。</b>同集气仓页面那一条：这一页的内容是方块自己的那一格耗材，门禁
     * 是"本块支持角色 63"，与角色开关和结构注册位都无关——料要能在角色开着之前先放进去。</p>
     *
     * <p><b>编号。</b>{@code 32}，紧接集气仓的 {@code 31}；角色 63 的 ordinal 是 {@code 62}，两者不是一回事。</p>
     */
    public static final byte PE_OP_OPEN_OIL_FIELD = 32;
    /**
     * 气路模式的存档键，缺省 {@code 0} = 气态 = 本键出现之前的行为。只在非 0 时写入，所以没碰过这一行的方块存出来
     * 的标签与上一版逐字节相同（同 {@link #NBT_ASTRAL_ARRAYS} 的规矩，见 {@code saveNBTData}）。
     */
    public static final String NBT_AIR_MODE = "peAirMode";
    /**
     * 进气仓的灌注周期：GT++ 的 {@code getMaxTickTime()} 是"每 N tick 灌一次"，一次灌
     * {@code getAmountOfFluidToGenerate()} L（{@code MTEHatchFluidGenerator.java:94-100}、:127-142）。
     * 端口用它把"每秒 X L"翻译成 GT++ 的周期（{@link MTEHatchAirIntakePort#getMaxTickTime()}）。
     */
    public static final int PE_AIR_FILL_TICKS = PeAirIntakeRules.PE_TICKS_PER_FILL;
    /**
     * Open packet bit: this block's six PCB switches are independent - the celestial hatch, which may run S+O+M+R at
     * once (see {@link PePcbParams#pe$multiFlags()}). The panel draws its two group captions and decodes the flag word
     * from it, so the buttons it lights are the ones the block holds.
     */
    public static final int PE_PCB_EXTRA_MULTI_FLAGS = 1;
    /** Open packet bit: this block carries the celestial switch at all, i.e. the panel draws that row. */
    public static final int PE_PCB_EXTRA_CELESTIAL = 2;
    /** Open packet bit: the celestial switch is on, so the panel prints the fixed-output notice. */
    public static final int PE_PCB_EXTRA_CELESTIAL_ON = 4;
    /** {@link #pe$applyPcbPreset} answered: the block and the controller both took the preset. */
    public static final int PE_PRESET_OK = 0;
    /** The preset was written, but no controller answered, so the line width was left alone and the pane says so. */
    public static final int PE_PRESET_NO_HOST = 1;
    /** The preset was refused and nothing at all was written; the reason is in the block's status line already. */
    public static final int PE_PRESET_REFUSED = -1;
    /** NBT tag of role 23's parallel ceiling: saved with the block and mirrored to the client by the description packet. */
    public static final String NBT_HARMONY_PARALLEL = "peHarmonyParallel";
    /**
     * NBT tag of role 23's guaranteed spacetime switch, see {@link #pe$harmonySpacetime()}: saved with the block and
     * mirrored to the client by the description packet, the channel {@link #NBT_HARMONY_PARALLEL} next to it already uses.
     * Read with an <b>absent key meaning on</b> (see {@code loadNBTData}), the rule {@link #NBT_CHILD_INHERIT} follows: a
     * save from a build without this switch keeps supplementing exactly the way it always did.
     */
    public static final String NBT_HARMONY_SPACETIME = "peHarmonySpacetime";
    /**
     * Description packet key of {@link #pe$harmonyRawExponent}: what the star arrays alone allow, as the last recipe check
     * saw it. Not saved - see that field for why.
     */
    public static final String NBT_HARMONY_RAW_EXPONENT = "peHarmonyRawExponent";
    /** Lower end of {@link #NBT_HARMONY_PARALLEL}: one parallel, i.e. no parallelism at all. */
    public static final int PE_HARMONY_PARALLEL_MIN = 1;
    /**
     * Upper end of {@link #NBT_HARMONY_PARALLEL}: {@code 2^30}, the largest parallel count GT's own ceiling reaches and the
     * largest one that stands at all - {@link PeAstralOverflow} derives why {@code 2^31} cannot fit GT's {@code int} cast.
     * A ceiling above it could never change an answer, so it is not a legal value.
     */
    public static final int PE_HARMONY_PARALLEL_MAX = 1 << 30;
    /**
     * Default of {@link #NBT_HARMONY_PARALLEL}: <b>one parallel</b>.
     *
     * <p>Deliberately the low end, and deliberately not the obvious {@code 2^30}. The number this ceiling caps is paid in EU
     * and multiplied into every product, so the default is chosen by what a mistake costs rather than by what looks
     * generous: a machine running a single parallel says so on the role panel (the two numbers beside the field) and is
     * fixed with one typed number, while a default that trusted the formula would multiply an unchecked recipe by up to
     * {@code 2^30} before anyone had looked at it. Turning it up is a decision for the player, never one this build makes
     * for them.</p>
     */
    public static final int PE_HARMONY_PARALLEL_DEFAULT = 1;
    /** {@link #pe$harmonyRawExponent} before the eye of harmony has run a check: "no number yet", not "zero". */
    public static final int PE_HARMONY_RAW_UNKNOWN = -1;
    private int pe$harmonyTime = 128;
    private int pe$harmonyChance = 5000;
    public final int pe$harmonyTime() { return pe$harmonyTime; }
    public final double pe$harmonyChance() { return pe$harmonyChance / 10000d; }
    public final int pe$harmonyChanceUnits() { return pe$harmonyChance; }
    /** Role 23's parallel ceiling, see {@link #NBT_HARMONY_PARALLEL}. Always inside the documented range. */
    private int pe$harmonyParallel = PE_HARMONY_PARALLEL_DEFAULT;
    /**
     * Whether this block supplements the successful part of an eye of harmony batch with molten spacetime, see
     * {@link #NBT_HARMONY_SPACETIME}. On by default and on for every save that never wrote the key, because the supplement
     * is what this role did before the switch existed: no save may switch it off by saying nothing.
     */
    private boolean pe$harmonySpacetime = true;
    /**
     * The exponent the star arrays alone would give, as the eye of harmony's last check reported it;
     * {@link #PE_HARMONY_RAW_UNKNOWN} until one ran.
     *
     * <p><b>Not saved.</b> It is what the arrays look like <em>now</em>, and a number carried over from the previous session
     * would be printed on the panel exactly like a fresh one. {@code cappedExponent} is not stored either: it is a function
     * of this number and the ceiling, and a third copy could disagree with both.</p>
     */
    private int pe$harmonyRawExponent = PE_HARMONY_RAW_UNKNOWN;
    public final int pe$harmonyParallel() { return pe$harmonyParallel; }
    public final int pe$harmonyRawExponent() { return pe$harmonyRawExponent; }
    public final boolean pe$harmonySpacetime() { return pe$harmonySpacetime; }

    /**
     * Writes role 23's parallel ceiling; {@code false} when the number did not move.
     *
     * <p><b>The one place the range is applied.</b> {@link PeAstralOverflow#clampParallel} is called here and by the two
     * readers of a stored number ({@code loadNBTData} and {@code onDescriptionPacket}) - never re-implemented at a call
     * site, because two boundary checks drift and the drift is silent: one of them would leave the panel printing a number
     * the block does not hold, the other would let a hand built packet store a ceiling the formula cannot use.</p>
     */
    private boolean pe$setHarmonyParallel(int cap) {
        final int next = PeAstralOverflow.clampParallel(cap);
        if (next == pe$harmonyParallel) return false;
        pe$harmonyParallel = next;
        markDirty();
        // The panel prints this number off the block and the open packet carries no field for it, so the ceiling reaches
        // the client's copy the way role 27's exponent does: through the description packet, issued here.
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
        return true;
    }

    /**
     * Writes role 23's guaranteed spacetime switch; {@code false} when the state did not move.
     *
     * <p>It marks the tile dirty for the reason every stored value does, and it issues the tile update for the reason
     * {@link #pe$setHarmonyParallel} does: the panel's switch prints this state off the block it belongs to, the open packet
     * carries no field for it, and {@link #PE_OP_HARMONY_SPACETIME} is therefore answered through the description packet
     * alone.</p>
     */
    private boolean pe$setHarmonySpacetime(boolean value) {
        if (value == pe$harmonySpacetime) return false;
        pe$harmonySpacetime = value;
        markDirty();
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
        return true;
    }

    /**
     * The eye of harmony's exponent injection reports the exponent the star arrays alone would give.
     *
     * <p><b>Why the block keeps it.</b> The panel's line prints "star arrays allow 2^21, ceiling 1, 2^0 effective", and that
     * middle number is the answer to the only question a player with a single-parallel machine asks - and it can only be
     * read where the arrays are, i.e. on this side of the wire. The client holds no copy of them and cannot derive it.</p>
     *
     * <p>The update is issued only when the number actually moved. This runs inside a recipe check, once every three
     * seconds for every machine in the world, so an unconditional push would be a description packet per check forever.</p>
     */
    public final void pe$noteParallelExponent(long rawExponent) {
        final int raw = (int) Math.max(PE_HARMONY_RAW_UNKNOWN, Math.min(Integer.MAX_VALUE, rawExponent));
        if (raw == pe$harmonyRawExponent) return;
        final boolean wasKnown = pe$harmonyRawExponent != PE_HARMONY_RAW_UNKNOWN;
        pe$harmonyRawExponent = raw;
        // An open panel showing the previous number is told once. The unknown-to-known step is not pushed: nothing can be
        // looking at it yet on a machine whose first check has not run, and the packet that opens the panel carries it.
        if (!wasKnown) return;
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
    }

    /**
     * The registration set, as one NBT key per {@code long} word of the mask: this constant plus the word index
     * ({@code peRegisteredRoles0} is rows 0..63, {@code peRegisteredRoles1} the next 64). {@link HatchRole#pe$writeMask} and
     * {@link HatchRole#pe$readMask} are the only two places that know the shape - the width comes from
     * {@link HatchRole#words()}, so no caller spells the key out.
     */
    public static final String NBT_REGISTERED_ROLES = "peRegisteredRoles";
    /** Tag of the pattern input port (role 1), written only while that port exists. */
    public static final String NBT_PATTERN_INPUT = "pePatternInput";
    /**
     * Role 66's frequency of the private pool shared by the blocks of one number; absent (or {@code 0}) is <b>not filled
     * in</b>, which is the state of every save written before that row existed. Written only while it is non zero.
     */
    public static final String NBT_NYAR_FREQ = "peNyarFreq";
    /** Role 41's 64 real slots ({@link #pe$bloodInputPort()}); a child MTE is never saved by the base tile itself. */
    public static final String NBT_BLOOD_INPUT = "peBloodInput";
    /** Role 42's 256 patterns ({@link #pe$bloodPatternPort()}); same reason as {@link #NBT_BLOOD_INPUT}. */
    public static final String NBT_BLOOD_PATTERN = "peBloodPattern";
    /**
     * Role 51's whole port inventory ({@link #pe$violentMoonPort()}): the machine slots followed by one 3x9 ghost pattern
     * area per machine slot. A child MTE, so - like {@link #NBT_BLOOD_INPUT} - only this key makes the machines and the
     * patterns survive a reload; an absent key loads an empty port, which is every save written before this row existed.
     */
    public static final String NBT_VIOLENT_MOON_INVENTORY = "peViolentMoon";
    /**
     * Roles 47/48's whole port inventory ({@link #pe$alchemyPort()}): one 3x9 ghost pattern area on the red matter block
     * ({@link HatchRole#SAGE_ALCHEMY_RED}) and two of them on the celestial one
     * ({@link HatchRole#SOLAR_TRANSMUTE_CELESTIAL}). A child MTE like {@link #NBT_VIOLENT_MOON_INVENTORY}, so only this
     * key makes the patterns survive a reload; an absent key loads an empty port, which is every save written before these
     * rows existed.
     */
    public static final String NBT_ALCHEMY_INVENTORY = "peAlchemyPatterns";
    /**
     * <b>工业转化桌的 27 格样板区</b>（{@link #pe$industrialPort()}）。这个端口<b>没有</b> {@link HatchRole}，所以它既不在
     * {@code pe$ports} 里，也没有 {@code HatchRoles.pe$registerPort} 的一支可挂；它一样是子 MTE，所以只有这个键能让
     * 样板活过一次重载，缺键就是"这张桌还没被用过"。
     */
    public static final String NBT_INDUSTRIAL_PATTERNS = "peIndustrialTablePatterns";
    /**
     * Role 52's whole port inventory ({@link #pe$arcanePort()}): the two header slots of every area (the arcane workbench and
     * the power item) followed by one 3x9 ghost pattern area each, so {@code 29 * areas} slots - 29 / 87 / 145 for this
     * block's {@link #pe$arcaneAreas()} of 1 / 3 / 5. A child MTE like {@link #NBT_ALCHEMY_INVENTORY}, so only this key
     * makes the workbench, the wand and the patterns survive a reload; an absent key loads an empty port, which is every
     * save written before this row existed.
     */
    public static final String NBT_ARCANE_INVENTORY = "peArcanePatterns";
    /**
     * Role 53's whole port inventory ({@link #pe$cruciblePort()}): the crucible slot of every area followed by one 3x9 ghost
     * pattern area each, so {@code 28 * areas} slots - 28 / 84 for this block's {@link #pe$crucibleAreas()} of 1 / 3. Same
     * reason as {@link #NBT_ARCANE_INVENTORY}: a child MTE, so only this key makes the crucibles and the patterns survive a
     * reload.
     */
    public static final String NBT_CRUCIBLE_INVENTORY = "peCruciblePatterns";
    /**
     * Role 54's whole port ({@link #pe$infusionPort()}): the nine structure slots and the pattern area beside them, plus the
     * two counters and the last status line in the same compound ({@link MTEHatchInfusionMatrixPort#NBT_PEDESTALS}).
     * A child MTE like {@link #NBT_ARCANE_INVENTORY}, so only this key makes the matrix, the stone and both counts survive
     * a reload; an absent key loads an empty port, which is every save written before this row existed.
     */
    public static final String NBT_INFUSION_INVENTORY = "peInfusionMatrix";
    /**
     * Role 56's whole port ({@link #pe$heavenlyPort()}): the 3x3 research-note slots and the 3x9 pattern area, plus the bound node's
     * four keys ({@link PeThaumcraftNodeLink#NBT_NODE_X}) and the last status line in the same compound. A child MTE like
     * {@link #NBT_ARCANE_INVENTORY}, so only this key makes the note, the patterns and the binding survive a reload; an absent
     * key loads an empty port, which is every save written before this row existed.
     */
    public static final String NBT_HEAVENLY_INVENTORY = "peHeavenlyResearch";
    /**
     * Role 55's whole port ({@link #pe$nodeAnchorPort()}): its one item slot, its five state bits
     * ({@link MTEHatchNodeAnchorPort#NBT_REFINED}) and the last status line in the same compound. A child MTE like
     * {@link #NBT_HEAVENLY_INVENTORY}, so only this key makes the slot and the bits survive a reload; an absent key loads an
     * empty port, which is every save written before this row existed. <b>The node binding is not here</b>: role 55 shares role
     * 56's one per-block binding, which that port's own tag carries.
     */
    public static final String NBT_NODE_ANCHOR_INVENTORY = "peNodeAnchor";
    /**
     * {@link HatchRole#STAR_CRUSHING_PAN_GALACTIC}'s 64 offering slots ({@link #pe$starInputPort()}); same reason as
     * {@link #NBT_BLOOD_INPUT} - the port is a child MTE, so only this key makes an offering survive a reload.
     */
    public static final String NBT_STAR_INPUT = "peStarInput";
    /**
     * Tag of {@link HatchRole#PURE_DAISY_FIELD}'s <b>daisy count</b>: how many pure daisies this block's field holds,
     * {@code 0..}{@link #pe$daisyCap()}. One int and not a flower inventory - the flowers are counted on the block itself,
     * the rule role 24's slot follows (see {@link #pe$moveDaisies(EntityPlayer, int)}) - and every rate is keyed by it.
     */
    public static final String NBT_DAISY_COUNT = "peDaisyCount";
    /**
     * {@link HatchRole#PURE_DAISY_FIELD}'s material slots ({@link #pe$daisyMaterialPort()}): the real items waiting to be
     * converted. A child MTE, so - like {@link #NBT_BLOOD_INPUT} - only this key makes them survive a reload.
     */
    public static final String NBT_DAISY_MATERIALS = "peDaisyMaterials";
    /**
     * {@link HatchRole#PURE_DAISY_FIELD}'s pass clock, {@code 0..}{@code pe$periodTicks(cap, daisies)}, written <b>inside</b>
     * the {@link #NBT_DAISY_MATERIALS} tag and never as a key of its own: the number belongs to that port and the block
     * already owns the tag, so the two stay one fact. An absent entry is every save written before it existed and reads as
     * {@code 0}; a present one is clamped into the period it belongs to
     * ({@link MTEHatchDaisyFieldPort#pe$loadAccumulatorTicks(int, int)}).
     */
    public static final String NBT_DAISY_TICKS = "peDaisyTicks";
    /**
     * {@link HatchRole#BEE_EDEN_RED}'s whole nest ({@link #pe$edenPort()}): its ten slots through {@link #pe$saveSlots}
     * plus the port's own scalars through {@link MTEHatchBeePort#pe$writeState}. A child MTE like
     * {@link #NBT_DAISY_MATERIALS}, so only this key makes the player's bees and the panel state survive a reload.
     */
    public static final String NBT_BEE_EDEN_PORT = "peEdenPort";
    /**
     * {@link HatchRole#BEE_PARADISE_PAN}'s whole nest ({@link #pe$paradisePort()}): the same compound on nine slots, and
     * one key of its own for the reason {@link #NBT_BEE_EDEN_PORT} records - the two rows are two different blocks and
     * nothing says only one of them is ever built.
     */
    public static final String NBT_BEE_PARADISE_PAN = "peParadisePort";
    /**
     * Row 49's whole port inventory ({@link #pe$gaiaPort()}): slot 0 is the red matter katar, slots 1-9 the two ingots. A
     * child MTE like {@link #NBT_DAISY_MATERIALS}, so only this key makes the katar and the ingots survive a reload; an
     * absent key loads an empty port, which is every save written before this row existed.
     */
    public static final String NBT_GAIA_INVENTORY = "peGaiaNightmare";
    /**
     * Tag of {@link HatchRole#MANA_VACUUM_DARK}'s <b>daybloom count</b> (太阳花), {@code 0..}
     * {@link PeManaVacuum#PE_DAYBLOOM_CAP}. One int and not a flower inventory, the rule {@link #NBT_DAISY_COUNT} follows
     * and for its reason: the count <i>is</i> the field's whole content and every rate is a function of it.
     */
    public static final String NBT_VACUUM_DAYBLOOM = "peVacuumDaybloom";
    /** See {@link #NBT_VACUUM_DAYBLOOM}: the nightshade count (夜颠茄), {@code 0..}{@link PeManaVacuum#PE_NIGHTSHADE_CAP}. */
    public static final String NBT_VACUUM_NIGHTSHADE = "peVacuumNightshade";
    /** Row 44's internal mana cache, {@code 0..}{@link PeManaVacuum#PE_CACHE}; saved so a reload loses no produced mana. */
    public static final String NBT_VACUUM_MANA = "peVacuumMana";
    /**
     * Tag of {@link HatchRole#ENDOFLAME_ARRAY_RED}'s <b>endoflame count</b> (火红莲), {@code 0..}
     * {@link PeEndoflameArray#PE_ENDOFLAME_CAP}.
     */
    public static final String NBT_ENDOFLAME_FLOWERS = "peEndoflameFlowers";
    /**
     * See {@link #NBT_ENDOFLAME_FLOWERS}: the dandelifeon count (启命英), {@code 0..}
     * {@link PeEndoflameArray#PE_DANDELIFEON_CAP}.
     */
    public static final String NBT_DANDELIFEON_FLOWERS = "peDandelifeonFlowers";
    /**
     * See {@link #NBT_ENDOFLAME_FLOWERS}: the overgrowth seed count (增生之种), {@code 0..}
     * {@link PeEndoflameArray#PE_SEED_CAP} - 64 seeds are exactly {@code +100%}.
     */
    public static final String NBT_OVERGROWTH_SEEDS = "peOvergrowthSeeds";
    /** Row 45's internal mana cache, {@code 0..}{@link PeEndoflameArray#PE_CACHE}. */
    public static final String NBT_ENDOFLAME_MANA = "peEndoflameMana";
    /** Row 45's fuel buffer in flower-ticks; saved because the items it came from already left the fuel port. */
    public static final String NBT_ENDOFLAME_FUEL = "peEndoflameFuel";
    /** The fuel port's 64 slots ({@link #pe$fuelPort()}); a child MTE, so only this key makes its items survive a reload. */
    public static final String NBT_ENDOFLAME_FUEL_PORT = "peEndoflameFuelPort";
    /** The dandelifeon port's 64 slots ({@link #pe$cellPort()}); same reason as {@link #NBT_ENDOFLAME_FUEL_PORT}. */
    public static final String NBT_DANDELIFEON_CELL_PORT = "peDandelifeonCells";
    /**
     * {@link HatchRole#ENDOFLAME_ARRAY_RED}'s dandelifeon round clock, {@code 0..}{@link PeEndoflameArray#PE_ROUND_TICKS},
     * written <b>inside</b> the {@link #NBT_DANDELIFEON_CELL_PORT} tag for the reason {@link #NBT_DAISY_TICKS} records. An
     * absent entry reads as {@code 0}, so a save written before it existed starts a fresh round instead of failing.
     */
    public static final String NBT_DANDELIFEON_TICKS = "peDandelifeonTicks";
    /**
     * Tag of the ME output hatch port (role 5), written only while that port exists. A child tag on purpose: the parent
     * writes its payload ({@code cachedFluids}, {@code lockedFluids}, {@code baseCapacity}, ...) at the top level of the
     * tag it is given, and the AE2 node must never land in a second place (see {@code MTEHatchOutputMEPort}).
     */
    public static final String NBT_ME_OUTPUT_HATCH = "peMeOutputHatch";
    /** Tag of the muffler port (role 7), written only while that port exists. */
    public static final String NBT_MUFFLER = "peMuffler";
    /**
     * Tag of the manual input port (role 2), written only while that port exists. A child tag like the two above: the port
     * is not a world tile, so no other NBT path will ever save the material the player loaded into it.
     */
    public static final String NBT_MANUAL_INPUT = "peManualInput";
    /** Tag of the stocking input port (role 3); the same argument as {@link #NBT_MANUAL_INPUT}. */
    public static final String NBT_STOCKING_INPUT = "peStockingInput";
    /** Tag of the catalyst port (role 10), written only while that port exists. A child tag like every port above. */
    public static final String NBT_CATALYST = "peCatalyst";
    /** Tag of the bulk catalyst port (role 11), written only while that port exists. */
    public static final String NBT_BULK_CATALYST = "peBulkCatalyst";
    /**
     * Tag of the data orb port (role 12), written only while that port exists. A child tag like every port above: the
     * port's orbs and the circuit that selects one are the player's material and nothing in the MTE NBT chain would save
     * them (a port is not a world tile).
     */
    public static final String NBT_DATA_ORB = "peDataOrb";
    /** Tag of the data access port (role 13); the same argument as {@link #NBT_DATA_ORB}, for the data sticks. */
    public static final String NBT_DATA_ACCESS = "peDataAccess";
    /**
     * Tag of the uncertainty parser port (role 9), written only while that port exists. A child tag like every port above: the
     * port is not a world tile, so nothing in the MTE NBT chain would save the matrix it computed its answer from
     * ({@code MTEHatchUncertaintyPort#pe$writeToNBT}).
     */
    public static final String NBT_UNCERTAINTY = "peUncertainty";
    /**
     * Tag of the water intake port (role 14), written only while that port exists. A child tag like every port above: the
     * port is not a world tile, so nothing else would save the water it has drawn (key {@code "mFluid"},
     * {@code MTEBasicTank.java:71-78}) or its cycle counter ({@code "mProgresstime"} / {@code "mMaxProgresstime"},
     * {@code MTEHatchFluidGenerator.java:203-214}).
     */
    public static final String NBT_RESERVOIR = "peReservoir";
    /** Tag of the air intake port (role 15); the same argument and the same keys as {@link #NBT_RESERVOIR}. */
    public static final String NBT_AIR_INTAKE = "peAirIntake";
    /**
     * Tag of the cloud server port (role 17), written only while that port exists. It carries the pending packet
     * ({@code "eDATA"}) and the routing id ({@code "eID"}, {@code MTEHatchDataConnector.java:76-91}) plus the requested
     * computation ({@code "comp"}, {@code MTEHatchDataOutput.java:67-78}).
     */
    public static final String NBT_CLOUD_SERVER = "peCloudServer";
    /**
     * Tag of the cloud client port (role 16), written only while that port exists. It carries the pending packet and the
     * routing id of its parent ({@code "eDATA"} / {@code "eID"}, {@code MTEHatchDataConnector.java:76-91}) plus the
     * {@code "requiredComputation"} key of {@code MTEHatchWirelessComputationInput.java:109-113} - the value in there is
     * only the mirror of {@link #NBT_REQUIRED_COMPUTATION} and is re-read from it on load.
     */
    public static final String NBT_CLOUD_CLIENT = "peCloudClient";
    /**
     * <b>Role 16's parameter: the computation this block asks its owner's cloud for, per download.</b> A long on the block
     * itself, not in the port's child tag, because the block is what the player edits (the role panel of
     * {@link PEGTHatchClient}) and what survives a role switch: the port copies it into the field its parent's download
     * reads ({@code MTEHatchWirelessComputationInput#requiredComputation}, {@code :43} and :78-88) immediately before
     * every download.
     *
     * <p>Default {@value #PE_COMPUTATION_DEFAULT} - the stock hatch's own default ({@code
     * MTEHatchWirelessComputationInput.java:43}) so a freshly placed block asks for exactly what TecTech's hatch asks for.
     * Range {@value #PE_COMPUTATION_MIN}..{@value #PE_COMPUTATION_MAX}: the stock text field accepts
     * {@code 1..Integer.MAX_VALUE} ({@code :191}), but the packet's content is a per-cycle figure a machine consumes in
     * one go, and the owner's pool is what the number is charged against - the cap keeps one block from draining a whole
     * cloud. It is written with {@code setLong} and read back with {@code getLong} like the parent's key.</p>
     */
    public static final String NBT_REQUIRED_COMPUTATION = "peRequiredComputation";
    /** Default of {@link #NBT_REQUIRED_COMPUTATION}: the stock hatch's own default ({@code MTEHatchWirelessComputationInput.java:43}). */
    public static final long PE_COMPUTATION_DEFAULT = 10000L;
    /** Lower end of {@link #NBT_REQUIRED_COMPUTATION}: the stock field refuses {@code 0} ({@code :191}). */
    public static final long PE_COMPUTATION_MIN = 1L;
    /** Upper end of {@link #NBT_REQUIRED_COMPUTATION}; see the constant above for why the stock field allows more. */
    public static final long PE_COMPUTATION_MAX = 1000000L;
    /**
     * <b>Role 18's parameter: the computation this block contributes to its machine on its own.</b> A long on the block
     * itself, exactly like {@link #NBT_REQUIRED_COMPUTATION} and for the same reason: the player types it in the role panel
     * ({@link PEGTHatchClient}), the port is not a tile and owns nothing, and the value has to survive a role switch and a
     * restart.
     *
     * <p>Read it next to {@code MTEHatchCreativeData.java:33}: that hatch calls the same number {@code production} and
     * hard codes it to {@code Long.MAX_VALUE}. Here it is the player's, and the default is
     * {@value #PE_DEBUG_COMPUTATION_DEFAULT} - see {@link #PE_DEBUG_COMPUTATION_MAX} for why that is not the ceiling of a
     * {@code long}.</p>
     */
    public static final String NBT_DEBUG_COMPUTATION = "peDebugComputation";
    /** Lower end of {@link #NBT_DEBUG_COMPUTATION}: one unit, i.e. a hatch that actually contributes something. */
    public static final long PE_DEBUG_COMPUTATION_MIN = 1L;
    /**
     * Upper end of {@link #NBT_DEBUG_COMPUTATION}: <b>2^60, not {@code Long.MAX_VALUE}</b>.
     *
     * <p><b>The machine adds these numbers up.</b> {@code MTEQuantumComputer.outputAfterRecipe_EM}
     * ({@code MTEQuantumComputer.java:336-341}) sums {@code q.getContent()} of every entry of {@code eInputData} into one
     * {@code long} ({@code eHatchData += hatch.q.getContent()}) and then adds {@code eAvailableData} to it (:343) - so a
     * hatch at {@code Long.MAX_VALUE} makes that sum overflow on the first addition, i.e. the packet the machine hands to
     * its output hatches is negative or tiny while the hatch itself looks perfectly healthy. {@code TTMultiblockBase}'s own
     * {@code getAvailableData_EM} (:563-579) adds the same way for every other consumer of the family.</p>
     *
     * <p><b>Why 2^60 leaves room.</b> It is about 1.15e18, i.e. one eighth of the {@code long} ceiling: a machine carrying
     * <b>seven</b> more hatches of this size still sums below {@code Long.MAX_VALUE} (8 * 2^60 = 2^63), and the machine's own
     * {@code eAvailableData} - a long sum of its racks as well - has headroom left. A ceiling set at the {@code long}
     * maximum would be a number no structure can hold two of, which is precisely the failure the constant exists to
     * prevent.</p>
     */
    public static final long PE_DEBUG_COMPUTATION_MAX = 1L << 60;
    /** Default of {@link #NBT_DEBUG_COMPUTATION}: the whole ceiling, i.e. "be a creative source until told otherwise". */
    public static final long PE_DEBUG_COMPUTATION_DEFAULT = 1L << 60;

    /**
     * <b>Role 36's parameter: the heat percentage at which the dark matter module lets the reactor run again.</b> The trip
     * is not this number - it is always 100% of the hull's heat capacity, where the explosion is intercepted and the
     * reactor is stopped at once; this is the other end: the heat falls while the reactor is stopped, and it only runs
     * again once that heat is at or below this percentage. A percentage of the reactor hull's own heat capacity, so the
     * number means the same on a 10 000 HU and on a 40 000 HU reactor; what it <em>does</em> is the IC2 side's business
     * ({@link PeI2ReactorLink#pe$refresh} receives it), this block only stores it and hands it over. Range
     * {@value #PE_REACTOR_THRESHOLD_MIN}..{@value #PE_REACTOR_THRESHOLD_MAX} percent on the grid of
     * {@value #PE_REACTOR_THRESHOLD_STEP}, default {@value #PE_REACTOR_THRESHOLD_DEFAULT}: a restart at half heat leaves
     * the widest band between "running again" and the next trip.
     */
    public static final String NBT_REACTOR_THRESHOLD = "peReactorThreshold";
    /** Default of {@link #NBT_REACTOR_THRESHOLD}: half heat. */
    public static final int PE_REACTOR_THRESHOLD_DEFAULT = 50;
    /**
     * Lower end of {@link #NBT_REACTOR_THRESHOLD}: a restart point this low means the reactor has to cool almost all the
     * way down before it runs again - the safest setting, and the slowest one to come back.
     */
    public static final int PE_REACTOR_THRESHOLD_MIN = 10;
    /**
     * Upper end of {@link #NBT_REACTOR_THRESHOLD}: a restart point this high sits close to the 100% trip, so the reactor
     * runs again long before it has cooled down - which is exactly the run/cool cycle the 100% trip is there to prevent.
     */
    public static final int PE_REACTOR_THRESHOLD_MAX = 90;
    /**
     * The grid every writer of {@link #NBT_REACTOR_THRESHOLD} lands on: one click of the panel's two buttons, and the
     * unit {@code pe$clampReactorThreshold} snaps a hand built packet's number to - a value off the grid would be a
     * restart point nothing else in this feature is expressed in.
     */
    public static final int PE_REACTOR_THRESHOLD_STEP = 5;
    /**
     * <b>Role 36's second mode: the overclock radiator.</b> While it is on the reactor's heat is pinned at 0 and its EU
     * output is multiplied by the average remaining durability of every fuel rod inside it - the IC2 side owns both
     * halves, this block only carries the switch ({@link PeI2ReactorLink#pe$refresh} receives the flag). Default off,
     * saved per block.
     */
    public static final String NBT_REACTOR_OVERCLOCK = "peReactorOverclock";
    /**
     * <b>Whether this tag already carries the answer the detached rows' default asks for.</b> Written by
     * {@link #saveNBTData}, read once by {@link #loadNBTData}: a tag <em>without</em> this key was written before the IC2
     * reactor trio existed (and a block that has just been placed never loads a tag at all), so
     * {@link #pe$migrateRoles(boolean)} switches those rows on for it - that is the "old world, new feature" half, and
     * {@link #pe$detachedSeedMask()} narrows it to every detached row but the phonon one.
     * A tag <em>with</em> the key carries the player's own answer, "all three off" included, and nothing here overrides
     * it - that is the "the player switched it off, keep it off" half. See {@link #pe$detached(HatchRole)}.
     */
    public static final String NBT_DETACHED_SEED = "peDetachedSeed";
    /**
     * <b>Whether role 42 has already been watched for.</b> The star ritual row ships <em>off</em> and stays off until the
     * panel switch turns it on: {@link #pe$armStarRow} only records the first sight of a BloodMagic master ritual stone in
     * the block directly above and writes no bit (see {@link #pe$detachedSeedMask()}). The key therefore means "the world
     * has already been looked at for this block", which is what keeps the one-time probe from running every tick.
     *
     * <p>Written only on that first sight, which makes "the key is present" and "this block has looked" the same fact: a
     * tag without it - every save written before this row existed, and a block that has just been placed - has not looked
     * yet. Read with a defaulted boolean read, i.e. absent answers {@code false} (see {@link #loadNBTData}).</p>
     */
    public static final String NBT_STAR_ARMED = "peStarArmed";
    /**
     * Class name of the BloodMagic master ritual stone, compared as a string: this class may not name a BloodMagic type (a
     * pack without the mod still loads it and every other block of the line runs unchanged), and role 42's arming is the
     * one place here that has to recognise that tile. {@code PeStarCrushing} compares the same name for the same reason.
     */
    private static final String PE_MASTER_STONE_CLASS = "WayofTime.alchemicalWizardry.common.tileEntity.TEMasterStone";
    /**
     * 血之祭坛的类名，同样只做字符串比较：{@link #pe$altarAround} 用它决定"这个方块下面该不该自己打开祭坛那一行"。
     * 与 {@link #PE_MASTER_STONE_CLASS} 一样，本类不 import 任何 BloodMagic 类型，缺该模组时照常加载。
     */
    private static final String PE_ALTAR_CLASS = "WayofTime.alchemicalWizardry.common.tileEntity.TEAltar";
    /**
     * 祭坛那一行是否已经自己开过一次（三类祭坛行共用一位：一个方块只可能支持其中一行）。与
     * {@link #NBT_STAR_ARMED} 同一个写法，键"存在"就是"已经开过"，玩家手动关掉后不会再被旁边的祭坛点亮。
     */
    public static final String NBT_ALTAR_ARMED = "peAltarArmed";
    /** Description packet: whether this block is driving an IC2 reactor right now (never saved, see {@link #pe$tickReactor}). */
    public static final String NBT_REACTOR_BOUND = "peReactorBound";
    /** Description packet: whether that reactor is currently shut down by this block's module. */
    public static final String NBT_REACTOR_SHUTDOWN = "peReactorShutdown";
    /** Description packet: how long that shutdown has lasted in seconds, or {@code -1} while it is not shut down. */
    public static final String NBT_REACTOR_SHUTDOWN_SECONDS = "peReactorShutdownSeconds";
    /** Description packet: the linked reactor's heat in percent, or {@code -1} while this block is not linked to one. */
    public static final String NBT_REACTOR_HEAT_PERCENT = "peReactorHeatPercent";
    /** Description packet: the BloodMagic mode this block handed to {@code PeBloodMagicLink} (never saved). */
    public static final String NBT_BLOOD_MODE = "peBloodMode";
    /**
     * Description packet: whether the altar next to this block accepted the registration. Never saved, and {@code false}
     * while {@code PeBloodMagicLink.pe$statusOf} answers nothing, which is every state of phase 1.
     */
    public static final String NBT_BLOOD_BOUND = "peBloodBound";
    /** Description packet: the altar link's own status line, empty while nothing is linked. */
    public static final String NBT_BLOOD_STATUS = "peBloodStatus";
    /** Description packet: the ritual link's own status line, empty while nothing is linked. */
    public static final String NBT_STAR_STATUS = "peStarStatus";
    /** Description packet: the daisy field's status line (daisy count, matches per fire, period), empty while it has none. */
    public static final String NBT_DAISY_STATUS = "peDaisyStatus";
    /**
     * Description packet: row 49's status line (katar present? which input is next? is the remainder still leaving); see
     * {@link #pe$gaiaStatus}. Never saved, for the reason {@link #NBT_VACUUM_STATUS} gives: the twenty-tick mirror rebuilds
     * it from the port and the world after a reload, so a saved copy could only print a line that was already stale.
     */
    public static final String NBT_GAIA_STATUS = "peGaiaStatus";
    /**
     * Description packet: whether the twenty-tick mirror has built this block's lines at least once
     * ({@link #pe$statusBuilt}). A pane reads an empty line as "nothing is here", which is a claim about the player's
     * own setup, so it has to be able to tell the block's empty answer from an answer that never arrived - this flag is
     * that difference, and it rides the one packet that carries the lines.
     */
    public static final String NBT_STATUS_MIRRORED = "peStatusMirrored";
    /**
     * Description packet: row 44's status line (both counts against their caps, the {@code x1.25}, the cache and the rate).
     * Never saved: it is derived from the counts and the world's daytime, so a saved copy would print the wrong half.
     */
    public static final String NBT_VACUUM_STATUS = "peVacuumStatus";
    /** Description packet: row 45's status line (three counts, fuel, cells, cache). Never saved, for the reason above. */
    public static final String NBT_ENDOFLAME_STATUS = "peEndoflameStatus";
    /** Description packet: row 46's status line (the pool pass and the machine it finishes). Never saved. */
    public static final String NBT_CELESTIAL_STATUS = "peCelestialStatus";
    /**
     * Description packet: role 51's status line (machine kind, machine count, the tier's parallel count and, on the paying
     * tier, the bound pool's mana against the bill of one full push). Empty while the hatch holds no machine. Never saved:
     * it is derived from the slots and the world, so a saved copy would print a pool's mana from before a restart.
     */
    public static final String NBT_VIOLENT_MOON_STATUS = "peViolentMoonStatus";
    /**
     * Description packet: roles 47/48's status line (which recipe kind the chamber reads and whether the bound pool can pay
     * the cheapest application). Never saved, for the reason {@link #NBT_VIOLENT_MOON_STATUS} gives: it is derived from the
     * world, so a saved copy would print a pool's mana from before a restart.
     */
    public static final String NBT_ALCHEMY_STATUS = "peAlchemyStatus";
    /**
     * Description packet: role 52's status line - which of the six blocking reasons stops the arcane areas right now
     * ({@link PeAuraCoreArcane}) - or empty while the row is off. Never saved, for the reason
     * {@link #NBT_VIOLENT_MOON_STATUS} gives: it is derived from the slots, so a saved copy would print a workbench the
     * player has since pulled out.
     */
    public static final String NBT_ARCANE_STATUS = "peArcaneStatus";
    /**
     * Description packet: role 54's status line - the missing structure piece, else the last refusal, else the altar's own
     * numbers - or empty while the row is off. Never saved, for the same reason the line above is not: it is derived from
     * the slots and the counters.
     */
    public static final String NBT_INFUSION_STATUS = "peInfusionStatus";
    /**
     * Description packet: role 56's status line - the last refusal, else what the row is ready with (the bound node, or that
     * it is unbound) - or empty while the row is off. Never saved, for the same reason the line above is not.
     */
    public static final String NBT_HEAVENLY_STATUS = "peHeavenlyStatus";
    /**
     * Description packet: role 55's status line - the binding's state, the node's type, the bits that are on and the last
     * refusal or digest - or empty while the row is off. Never saved, for the same reason the line above is not.
     */
    public static final String NBT_NODE_ANCHOR_STATUS = "peNodeAnchorStatus";
    /**
     * Description packet: role 53's status line - which of the five blocking reasons stops the crucible areas right now
     * ({@link PeAuraCoreCrucible}) - or empty while the row is off. Never saved, for the reason above.
     */
    public static final String NBT_CRUCIBLE_STATUS = "peCrucibleStatus";
    /**
     * The three coordinates of the mana pool this block is bound to, written <b>only while bound</b> - so "the keys are
     * absent" and "this block is unbound" are one fact, which is also what every save written before this infrastructure
     * existed carries. Read symmetrically in {@link #loadNBTData}: an absent {@link #NBT_POOL_Y} loads
     * {@link PeBotaniaPool#PE_POOL_UNBOUND_Y}, and so does <b>any</b> negative y - the load normalises it, so a hand-edited
     * {@code -7} cannot leave a phantom triple behind that every unbound test would treat as bound.
     *
     * <p><b>The sentinel is a negative y - {@code -1} - and not {@code 0}</b>: a real pool can stand at y=0, x=0 or z=0,
     * and the wand of the forest writes exactly {@code -1} for "nothing bound" ({@code ItemTwigWand:279}), so the stored
     * triple and the wand's own NBT cannot be read against each other wrongly. {@code x} and {@code z} are kept at 0 while
     * unbound.</p>
     *
     * <p><b>Three ints and not a tile reference:</b> a pool in a chunk that is not loaded has no tile to hold, while its
     * coordinates survive that and name it again when the chunk comes back - the lease rule
     * {@code PeStarCrushing} and {@code PeBloodMagicLink} follow for their own bindings.</p>
     */
    public static final String NBT_POOL_X = "pePoolX";
    /** See {@link #NBT_POOL_X}: the pool's y, {@link PeBotaniaPool#PE_POOL_UNBOUND_Y} while this block is unbound. */
    public static final String NBT_POOL_Y = "pePoolY";
    /** See {@link #NBT_POOL_X}: the pool's z. */
    public static final String NBT_POOL_Z = "pePoolZ";
    /**
     * Description packet: the binding's status line - the pool's coordinates with the mana and cap it holds, or the reason
     * the binding is not usable. Rebuilt by {@link #pe$tickPool} on the daisy/star clock and sent only when it changed.
     * <b>Never saved:</b> it is derived from the world, so a saved copy would greet the player with the mana of a pool
     * from before a restart.
     */
    public static final String NBT_POOL_STATUS = "pePoolStatus";
    /**
     * The three coordinates of the 泰拉凝聚板 (terra plate) or 符文祭坛 (rune altar) this block is bound to, under exactly the
     * rules of the pool triple above ({@link #NBT_POOL_X}): three ints, written <b>only while bound</b>, read symmetrically
     * in {@link #loadNBTData}, any negative y normalised to {@link PeBotaniaReach#PE_MACHINE_UNBOUND_Y}. They are kept apart
     * from the pool's triple because the two are bound separately and either may exist without the other, and only the rows
     * that drive a machine write them (45 and 46, never 44). A triple and not a tile reference, for the pool's reason: a
     * machine in an unloaded chunk has no tile to hold, while its coordinates name it again when the chunk comes back.
     */
    public static final String NBT_MACHINE_X = "peMachineX";
    /** See {@link #NBT_MACHINE_X}: the machine's y, {@link PeBotaniaReach#PE_MACHINE_UNBOUND_Y} while this block is unbound. */
    public static final String NBT_MACHINE_Y = "peMachineY";
    /** See {@link #NBT_MACHINE_X}: the machine's z. */
    public static final String NBT_MACHINE_Z = "peMachineZ";
    /**
     * Description packet: the machine binding's line - the kind, its position and the mana it holds, "adjacent ..." while
     * only the six-face fallback sees one, or the reason the binding is not usable. <b>Never saved</b>, for the reason
     * {@link #NBT_POOL_STATUS} gives: it is derived from the world.
     */
    public static final String NBT_MACHINE_STATUS = "peMachineStatus";
    /**
     * Role 41's slot count: the red matter block's BloodMagic input port ({@code MTEHatchBloodInputPort}). A constant of
     * this class rather than of one block, because {@link #pe$bloodInputPort()} creates the port here and every block that
     * carries the row asks for the same number.
     */
    public static final int PE_BLOOD_INPUT_SLOTS = 64;
    /** Role 42's pattern slot count, created by {@link #pe$bloodPatternPort()} on the same rule as above. */
    public static final int PE_BLOOD_PATTERN_SLOTS = 256;
    /**
     * {@link HatchRole#STAR_CRUSHING_PAN_GALACTIC}'s slot count: the pan-galactic block's star crushing offering bus
     * ({@code MTEHatchStarInputPort}). The same 64 as the blood input port and for the same reason - an 8x8 grid is what
     * {@code PEGTHatchPatternContainer#pe$squareColumns} lays out as one square page - and a constant of this class because
     * {@link #pe$starInputPort()} creates the port here.
     */
    public static final int PE_STAR_INPUT_SLOTS = 64;
    /**
     * {@link HatchRole#PURE_DAISY_FIELD}'s material slots ({@link #pe$daisyMaterialPort()}): 8x8 real items, walked in slot
     * order by the conversion. A second inventory rather than the role 2 manual grid, so a field never mixes with the hand
     * loaded input of the same block.
     */
    public static final int PE_DAISY_MATERIAL_SLOTS = 64;
    /**
     * Role 51's ghost pattern slots <b>per machine slot</b> ({@link MTEHatchViolentMoonPort}): 3 rows of 9, one area per
     * machine. The port's whole inventory is therefore {@code (1 + 27) * M} slots - 28 / 56 / 112 for the block's
     * {@link #pe$violentMoonSlots()} of 1 / 2 / 4 - and this class creates the port, so the number lives here.
     */
    public static final int PE_VIOLENT_MOON_PATTERN_SLOTS = MTEHatchViolentMoonPort.PE_PATTERN_SLOTS;
    /**
     * Roles 47/48's ghost pattern slots <b>per area</b> ({@link MTEHatchAlchemyPatternPort}): 3 rows of 9, one area on the
     * red matter block and two on the celestial one, so 27 / 54 slots - {@link #pe$alchemyAreas()} decides which. The same
     * area the violent moon hatch lays out behind each machine, which is why the number comes from there.
     */
    public static final int PE_ALCHEMY_PATTERN_SLOTS = MTEHatchAlchemyPatternPort.PE_PATTERN_SLOTS;
    /**
     * <b>Role 27's parameter: the exponent E of this block's ceil(n^E) boost</b>, in milli-units, so {@code 1250} is
     * ceil(n^1.25) - exactly the fixed exponent this block paid before the panel could edit it.
     *
     * <p>An {@code int} on the block itself, not in a port's child tag, for the reasons {@link #NBT_REQUIRED_COMPUTATION}
     * and {@link #NBT_DEBUG_COMPUTATION} give: the player edits it in the role panel ({@link PEGTHatchClient}), it has to
     * survive a role switch and a restart, and that panel is also where the value is printed again. Milli-units and not a
     * {@code double}: the whole chain from the typed text to {@code PeHatchArithmetic} is integers, so the stored number is
     * always exactly one of the twenty-one grid values the panel offers and never a rounded float that missed it (see
     * {@link PeHatchArithmetic#snapExponent}).</p>
     */
    public static final String NBT_SPECTRAL_EXPONENT = "peSpectralExponent";
    /** Lower end of {@link #NBT_SPECTRAL_EXPONENT}: 0.50, the panel's own lower bound. */
    public static final int PE_SPECTRAL_EXPONENT_MIN = 500;
    /** Upper end of {@link #NBT_SPECTRAL_EXPONENT}: 1.50, the panel's own upper bound. */
    public static final int PE_SPECTRAL_EXPONENT_MAX = 1500;
    /** Grid of {@link #NBT_SPECTRAL_EXPONENT}: 0.05, i.e. the step every legal value is a multiple of. */
    public static final int PE_SPECTRAL_EXPONENT_STEP = 50;
    /** Default of {@link #NBT_SPECTRAL_EXPONENT}: 1.25, the exponent a block has when nobody ever set one. */
    public static final int PE_SPECTRAL_EXPONENT_DEFAULT = 1250;
    /**
     * Role 27's amplification order, see {@link #pe$spectralOrder()}: which side of the exponent the parallel count is
     * multiplied in. Read back behind a {@code hasKey} guard like every parameter here, so a block that carries no tag yet
     * keeps the default its field starts with instead of whatever a raw {@code getInteger} answers for a missing key.
     */
    public static final String NBT_SPECTRAL_ORDER = "peSpectralOrder";
    /**
     * Tag of role 24's slot: how many astral arrays this block holds, {@code 0} .. {@link #PE_ASTRAL_SLOT_CAP}. One int
     * and not an item stack, because the slot takes exactly one item and nothing else - see
     * {@link #pe$moveAstral(EntityPlayer, int)} for why that makes the count the slot's whole content.
     */
    public static final String NBT_ASTRAL_ARRAYS = "peAstralArrays";
    /**
     * Tag of role 61's slot: the stack this block <b>holds</b>, written as a full {@code ItemStack} compound (an absent key
     * is an empty slot). It is a stack and not an id because the slot really owns the item: the player hands it over, it
     * lives here through every save, it is never consumed and it is never read by GregTech's inventory walk - the block's
     * own {@link #getStackInSlot(int)} surface is the ME output bus and carries none of this.
     *
     * <p>The amount is <em>not</em> the sievert: the item is a specimen, so {@code 1} of it stands for the material as
     * well as {@code 64} do, and {@code pe$bioVatSievert()} answers the material's own number
     * ({@code RadioHatchMaterial#recipeSievert}) whatever the stack size. See
     * {@link #pe$moveBiosphereItem(EntityPlayer, int)}.</p>
     */
    public static final String NBT_BIOSPHERE_ITEM = "peBiosphereItem";
    /**
     * Tag of role 15's dimension marker slot: the one stack the {@link PeDimensionMarkerSlot} adapter holds, written as a
     * full {@code ItemStack} compound (an absent key is an empty slot).
     *
     * <p><b>为什么这个键存在。</b>标记不在 {@code mInventory} 里（PLAN §0.3 第 2 条：多一格会被 GT 算成多一份输出
     * 空间），所以 GT 的 {@code CommonBaseMetaTileEntity#saveMetaTileNBT} 不会替它存盘——这块方块得自己写一个键，
     * 写法与 {@link #NBT_BIOSPHERE_ITEM} 相同：<b>有一叠才写</b>，所以没碰过这一格的方块存出来的标签与上一版逐字节
     * 相同，缺键读回来就是空槽（R9）。</p>
     *
     * <p><b>只写这一处。</b>{@code saveNBTData} 与 {@code loadNBTData} 各一行，别的路径（端口、描述包）不经手它；
     * 描述包那一侧走同一对方法，见 {@link PeDimensionMarkerSlot} 的类注释最后一段。</p>
     */
    public static final String NBT_DIMENSION_MARKER = "peDimensionMarker";
    /**
     * Tag of role 62's four ghost slots: one {@code NBTTagList} of item compounds, <b>always four entries in slot order</b>
     * (an empty slot writes an empty compound, which loads back as {@code null}). Writing the holes as well is what keeps
     * "the third slot" the third slot across a save instead of shifting the survivors up.
     *
     * <p>Nothing here was ever taken from the player: a ghost slot records a <b>copy</b> of the held dish, so the save holds
     * a specimen of a recipe and not an inventory. See {@link #pe$moveCultureDish(EntityPlayer, int, int)}.</p>
     */
    public static final String NBT_HEAVEN_CULTURES = "peHeavenCultures";
    /**
     * Tag of role 63's slot: the stack the block owns for its underground-oil guard - one dark matter (tier 0), one red
     * matter (tier 1) or one Klein Star Omega (tier 2). Written as a full {@code ItemStack} compound, and <b>only while the
     * slot holds something</b>, the same rule as {@link #NBT_BIOSPHERE_ITEM}: a block that never filled it saves exactly the
     * tag the previous build wrote, and an absent key loads as an empty slot.
     *
     * <p><b>Why the block owns this stack.</b> The slot is not in {@code mInventory} (a slot there would be GT's, i.e. the
     * host machine's input or output face), so nothing GregTech, no hopper and no ME import can reach it; the page's real
     * {@code Slot} moves it in and out through {@link #pe$setOilFieldFuel}. What the guard spends is one item per
     * {@link PeOilFieldGuard#PE_PERIOD_TICKS} tick period - see {@link #pe$settleOilField(World, IGregTechTileEntity, int, long)}.</p>
     */
    public static final String NBT_OIL_FIELD_FUEL = "peOilFieldFuel";
    /**
     * Tag of role 63's clock: the world time ({@code World#getTotalWorldTime}) of the next settlement. Absent means "never
     * settled", which is what a freshly placed block and a save written before this row existed both have - the first tick
     * with the row switched on therefore settles at once instead of waiting 30 seconds for a clock it never started.
     */
    public static final String NBT_OIL_FIELD_NEXT = "peOilFieldNext";
    /**
     * Tag of role 63's power deadline: the world time until which the guard is paid for. Written so a save/reload does not
     * silently drop protection two seconds into a period the block already paid for; the claims themselves are rebuilt from
     * it every second ({@code PeOilFieldGuard.pe$claim}).
     */
    public static final String NBT_OIL_FIELD_POWERED = "peOilFieldPowered";
    /**
     * Tag of role 63's last settlement result, in liters: what the whole area grew by in the last 30 seconds. It is a
     * readout (the page prints it) and it is written only while it is not zero, so an idle block keeps the tag it had.
     */
    public static final String NBT_OIL_FIELD_LAST = "peOilFieldLast";
    /** Order {@code 0}: the parallel count is multiplied in first, so the total is raised - {@code (perCopy x P)^E}. */
    public static final int PE_SPECTRAL_PARALLEL_FIRST = 0;
    /** Order {@code 1}: the exponent is raised first and the result multiplied - {@code ceil(perCopy^E) x P}. */
    public static final int PE_SPECTRAL_AMPLIFY_FIRST = 1;
    /** Number of orders above: every writer clamps to this many, so no reader needs a case for an unknown one. */
    public static final int PE_SPECTRAL_ORDERS = 2;
    /**
     * Role 29's claim: the unlocalized name of the {@code RecipeMap} this block has taken for itself. The <b>empty string is
     * the unclaimed state</b> and the key is written only while something is claimed, so a block that never claimed keeps
     * the tag list of the previous build - and an absent key has to load as "nothing claimed", which is why this is a
     * {@code String} and not a map reference: a save may only name a map, it may not hold one.
     */
    public static final String NBT_SECOND_SELF_MAP = "peSecondSelfMap";
    /**
     * Role 29's arbitration result, <b>transient</b>: it is derived from the other blocks of the same machine, so a saved
     * copy would be a claim about a structure that may not exist after a reload. It travels in the description packet only.
     */
    public static final String NBT_SECOND_SELF_CONFLICT = "peSecondSelfConflict";
    /**
     * Role 29's pane, <b>transient</b> for the same reason as the two keys above: it is the <em>host's</em> answer about
     * {@code getAvailableRecipeMaps()}, not this block's state, and it has to follow a machine whose mode changes. The value
     * is the names joined by {@link #PE_SECOND_SELF_LIST_SEPARATOR}, in the host's own order, capped at
     * {@link #PE_SECOND_SELF_LIST_MAX}; it travels in the description packet only.
     */
    public static final String NBT_SECOND_SELF_CLONABLE = "peSecondSelfClonable";
    /**
     * The one entry of {@link #NBT_SECOND_SELF_CLONABLE} the host itself is switched to - the table this block may neither
     * claim nor clone - by name, or the empty string while the host answers none. Derived on the server through
     * {@link #pe$hostOwned}, so the pane's red mark and {@link #pe$claimedRecipeMap}'s exclusion are one judgement and not
     * two that can drift.
     */
    public static final String NBT_SECOND_SELF_HOST_MAP = "peSecondSelfHostMap";
    /**
     * The separator of {@link #NBT_SECOND_SELF_CLONABLE}. A recipe map's unlocalized name is a translation key and never
     * holds a line break, so the split needs no escaping and the packet stays one small string.
     */
    public static final char PE_SECOND_SELF_LIST_SEPARATOR = '\n';
    /** How many names {@link #NBT_SECOND_SELF_CLONABLE} may carry: a bound on the packet, not on what the pane draws. */
    public static final int PE_SECOND_SELF_LIST_MAX = 16;
    /**
     * The last refusal this block has to explain, see {@link #pe$setStatus(String)}: <b>transient</b> like
     * {@link #NBT_SECOND_SELF_CONFLICT} and for the same reason - it is a note about the last click, so a saved copy would
     * greet the player with a reason from before a restart. It travels in the description packet only.
     */
    public static final String NBT_STATUS = "peStatusKey";

    /**
     * The five PCB factory grants of this block, as the bit mask of {@link PePcbUpgrade} ordinals
     * ({@link PePcbState#NBT_KEY}): <b>saved state, unlike the status above</b>, because a purchase is permanent - it
     * outlives a broken controller, a chunk unload and a restart, which is the whole point of paying for a structure in
     * materials. An absent key reads as zero, i.e. a block that never bought a row leaves its host's structure checks
     * exactly as GregTech wrote them.
     */
    public static final String NBT_PCB_UPGRADES = PePcbState.NBT_KEY;

    /**
     * The submodule switch, see {@link #pe$childInherit()}. Written on every save and read with an <b>absent key meaning
     * on</b>: a save from a build that had no switch keeps behaving exactly as it did, and no save can silently turn the
     * feature off. A {@code boolean} on the block itself, like the role masks next to it, because this block owns the
     * switch and this block is what a submodule reads.
     */
    public static final String NBT_CHILD_INHERIT = "peChildInherit";
    /**
     * The submodules this block's roles are <b>not</b> inherited by, see {@link #pe$childExcluded}: positions as
     * {@code (x,y,z)} triples with y on a {@code short}, so an {@code int} array holds each one exactly.
     *
     * <p><b>The chamber's dimension is deliberately not part of a position.</b> A hatch is part of one structure in one
     * world - it is loaded with that world and saves with that world - so a coordinate that names a module here cannot
     * name another module elsewhere for this block, and a stored dimension would be a second field to keep in step with
     * the only one that can change, which is the position. A block that is moved keeps its tag, and its stored positions
     * then name nothing; that is inert by construction, see {@link #pe$childExcluded}.</p>
     *
     * <p>Written only while the list is non-empty, so a block that never excluded a submodule saves exactly the tag the
     * previous build wrote; an absent key and an empty array both mean "nothing excluded", which is the same rule
     * {@link #NBT_CHILD_INHERIT} follows in the other direction.</p>
     */
    public static final String NBT_CHILD_EXCLUDE = "peChildExclude";
    /**
     * Hard cap on {@link #NBT_CHILD_EXCLUDE}, in positions. The cap is required rather than tidy: the tag is read from a
     * save file, i.e. from data this mod does not own, and an unbounded array there is an NBT griefing surface - a hand
     * written or corrupted tag could hold as many triples as the file allows and every load would allocate them. 64 is
     * far above the number of modules a controller can hold: the Forge of the Gods bounds its own list with
     * {@code maxModuleCount} and the space elevator with {@code ElevatorUtil.getModuleSlotsUnlocked(motorTier)}, so no
     * real setup ever reaches the cap.
     */
    public static final int PE_CHILD_EXCLUDE_MAX = 64;
    /** The functional set, on the same one-key-per-word shape; see {@link #NBT_REGISTERED_ROLES}. */
    public static final String NBT_ACTIVE_ROLES = "peActiveRoles";
    /** Set whenever the registration set changes; the hint that the host may want a fresh structure check. */
    public static final String NBT_STRUCTURE_CHECK_NEEDED = "peStructureCheckNeeded";
    /**
     * Guards the item cache against a network that never accepts anything (see {@link #pe$storePartial}).
     *
     * <p><b>It is the config key, not a constant.</b> {@code gt_hatch.cfg: outputCacheTypes}, default
     * {@link GTHatchConfig#DEFAULT_OUTPUT_CACHE_TYPES}, {@code 0} = no cap; {@link GTHatchConfig#load} writes the
     * effective value here through {@link #pe$applyCacheTypeLimit}. It stays a field rather than a getter because two
     * readers outside this class name it - {@code PeGtHatchRoleMixin} (:333, the void-protection answer "the product
     * really lands in ME") and {@code PEGTHatchClient} (:834, the cache line of the ME pane) - and those two must
     * never disagree with what {@link #pe$storePartial} actually enforces.</p>
     *
     * <p><b>What the number counts, and what it cannot be reached by.</b> It counts <em>entries of the
     * {@code IItemList}</em>, i.e. distinct item types - never stacks and never amounts. A batch at the {@code int}
     * ceiling presents dozens of {@code Integer.MAX_VALUE}-sized stacks (that is {@code ParallelHelper.addItemsLong}
     * :621-629 splitting a {@code long} product) and still occupies <b>one</b> entry per output type - at most
     * {@code GTRecipe.mOutputs.length} of them, which GregTech itself bounds with {@code getItemOutputLimit()}. Nor
     * does one type's amount grow this count: {@link #pe$absorb} keeps the excess above {@code Long.MAX_VALUE} in
     * {@link #pe$overflow}, so the entry count is untouched by how much the machine produces. The cap exists for the
     * other failure, a grid that accepts nothing for a long time; {@link #pe$storePartial} drains first
     * ({@code flushCache()}) and refuses only if the network still will not take the stack.</p>
     */
    public static int PE_MAX_CACHED_STACKS = GTHatchConfig.DEFAULT_OUTPUT_CACHE_TYPES;

    /**
     * Applies {@code gt_hatch.cfg: outputCacheTypes} to {@link #PE_MAX_CACHED_STACKS}; called once from
     * {@link GTHatchConfig#load}.
     *
     * <p>{@link GTHatchConfig#NO_CAP} (and anything below it) is stored as {@link Integer#MAX_VALUE} rather than
     * {@code 0}, because both outside readers compare against this field with {@code >=}: a stored {@code 0} would make
     * {@code PeGtHatchRoleMixin}'s check true for every block, i.e. the machine would be told "the product does not fit
     * in ME" forever and void its output - the exact failure this cache exists to prevent.</p>
     */
    public static void pe$applyCacheTypeLimit(int aConfigured) {
        PE_MAX_CACHED_STACKS = aConfigured <= GTHatchConfig.NO_CAP ? Integer.MAX_VALUE : aConfigured;
    }

    /**
     * How many AE2 insert attempts one flush pass may make; see {@link #pe$flushCache}. Three is not a throughput
     * figure: each round moves up to {@link Long#MAX_VALUE} out of one type's exact remainder
     * ({@link #pe$refillFromOverflow}), so three rounds per pass already express {@code 2.7e19} items of one type per
     * 20 ticks, and the only thing a fourth round could add is latency to a case that cannot occur.
     */
    private static final int PE_FLUSH_ROUNDS_PER_TYPE = 3;
    /** {@link BigInteger} view of {@link Long#MAX_VALUE}, i.e. what one cache entry - and one AE2 insert - can hold. */
    private static final BigInteger PE_LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

    /**
     * ME link flags of the open packet's GUI: the bits the ME output pane needs and the client cannot know, since the
     * proxy, its power and its grid all live on the server. Packed into one int to keep the packet at one field.
     */
    public static final int PE_ME_PROXY = 1;
    public static final int PE_ME_POWERED = 2;
    public static final int PE_ME_ONLINE = 4;

    /** The shared "nothing excluded" arrays, so a block that excludes no submodule holds no array of its own. */
    private static final int[] PE_NO_POSITIONS = new int[0];
    private static final long[] PE_NO_KEYS = new long[0];
    /** The namespace GregTech builds a machine's translation key in; see {@link #pe$moduleName}. */
    private static final String PE_MODULE_KEY_PREFIX = "gt.blockmachines.";

    private AENetworkProxy pe$proxy;
    /**
     * The persisted registration set over {@link HatchRole#bit()}, <b>one {@code long} per {@link HatchRole#words()} word</b>:
     * sixty four rows fit a single {@code long}, and wave 25 put rows 64, 65 and 66 past that (see {@link HatchRole#word()}).
     * Both masks are read and written through {@link HatchRole#pe$readMask}/{@link HatchRole#pe$writeMask}, and every test of
     * a single row goes through {@link HatchRole#has} - never {@code mask & role.bit()} on a bare {@code long}, which is what
     * would let row 64 alias row 0.
     */
    private long[] pe$registeredRoles = HatchRole.newMask();
    /** The persisted functional set, on the same widened mask; see {@link #pe$registeredRoles}. */
    private long[] pe$activeRoles = HatchRole.newMask();
    /** Only a marker for the player: this mod never re-checks, re-forms or stops the host machine itself. */
    private boolean pe$structureCheckNeeded;
    /** Monotonic revision for terminal-visible role and pattern inventory changes; never persisted. */
    private long pe$terminalPatternRevision;
    /**
     * Whether this block's roles also serve the submodules of the controller it sits in; see {@link #pe$childInherit()}.
     * On by default, and the only state the switch owns: it is deliberately not a bit of either role mask, so throwing it
     * can never register, release or re-check anything.
     */
    private boolean pe$childInherit = true;
    /**
     * The excluded submodules of {@link #pe$childInherit} as {@code (x,y,z)} triples in key order, see
     * {@link #NBT_CHILD_EXCLUDE}; {@link #pe$childExcludeKeys} is the index the recipe path reads.
     *
     * <p><b>Two arrays and one invariant.</b> {@code pe$childExcludeKeys[i]} is
     * {@code pe$packChildPos(pe$childExclude[3i], pe$childExclude[3i + 1], pe$childExclude[3i + 2])}, the key array is
     * ascending, and both arrays are written by exactly two methods - {@link #pe$addExcluded} and
     * {@link #pe$removeExcluded} - which splice them at the same slot. The split exists because the save has to carry
     * the coordinates the player chose, while a lookup must not pay three comparisons per stored position: a binary
     * search over the packed keys is one {@code long} compare per step, allocates nothing, and nothing ever unpacks a key
     * back into coordinates.</p>
     */
    private int[] pe$childExclude = PE_NO_POSITIONS;
    /** {@link #pe$childExclude} as ascending packed keys; see there for the invariant that ties the two arrays. */
    private long[] pe$childExcludeKeys = PE_NO_KEYS;
    /**
     * The controller this block was last attached to, see {@link #pe$host()}: weak, because a controller is a structure
     * in the world and this block must never be the reason one cannot be collected.
     */
    private WeakReference<MTEMultiBlockBase> pe$host;
    private final Map<HatchRole, MetaTileEntity> pe$ports = new EnumMap<>(HatchRole.class);
    /** Role 1's port; created on demand, see {@link #pe$patternPort()}. Kept as its own field because the AE2 half and the GUI need it typed. */
    private MTEHatchPatternInputPort pe$patternPort;
    /** Role 5's port; created on demand, see {@link #pe$meOutputHatchPort()}. */
    private MTEHatchOutputMEPort pe$meOutputHatchPort;
    private MTEHatchCosmicEnergyPort pe$cosmicEnergyPort;
    private MTEHatchCelestialOutputPort pe$celestialOutputPort;

    public final MTEHatchCelestialOutputPort pe$celestialOutputPort() {
        if (pe$celestialOutputPort == null) {
            pe$celestialOutputPort = new MTEHatchCelestialOutputPort(this);
            pe$celestialOutputPort.setBaseMetaTileEntity(pe$tileView(pe$celestialOutputPort));
        }
        return pe$celestialOutputPort;
    }
    /** Role 7's port; created on demand, see {@link #pe$mufflerPort()}. */
    private MTEHatchMufflerPort pe$mufflerPort;
    /** Role 8's port; created on demand, see {@link #pe$maintenancePort()}. */
    private MTEHatchMaintenancePort pe$maintenancePort;
    /** Role 8's time multiplier in percent, see {@link #pe$maintenancePercent()}; 100 = the recipe as GregTech computed it. */
    private int pe$maintenancePercent = PEMaintenanceDuration.PE_NO_SCALING;
    /**
     * The five PCB factory grants of this block, see {@link #pe$pcbUpgrades()} and {@link PePcbState}: a bit mask of
     * {@link PePcbUpgrade} ordinals, written by {@link #saveNBTData} and read by {@link #loadNBTData}.
     */
    private int pe$pcbUpgrades;
    /**
     * <b>The ten PCB parameters, exactly as the player left them in role 57's pane.</b> {@link PePcbParams} owns their
     * domain, their save format and their clamping; this block only stores them, hands them to the open packet and
     * replaces them whole (see {@link #pe$applyPcbParam}). Nothing here acts on them: what they mean is
     * {@link PePcbFormula}'s arithmetic, and who reads them is the host side that builds the recipe.
     */
    private PePcbParams pe$pcbParams = pe$pcbDefaults();
    /** Role 8's lock switch, celestial tier only, see {@link #pe$maintenanceLock()}. */
    private boolean pe$maintenanceLock;
    /** The lock's tick count, see {@link #pe$maintenanceLockTicks()}. */
    private int pe$maintenanceLockTicks = PE_DEFAULT_MAINTENANCE_LOCK_TICKS;
    /**
     * One warning per block for an out of range write of a role 8 parameter, see
     * {@link #pe$setMaintenancePercent(int)}: a client that asks for the same nonsense every tick would otherwise turn
     * the log into the reason the server stalls.
     */
    private boolean pe$maintenanceRangeWarned;
    /** Role 2's port; created on demand, see {@link #pe$manualInputPort()}. */
    private MTEHatchManualInputPort pe$manualInputPort;
    /**
     * <b>How often this block scans its six neighbours for material to pull into role 2's manual region</b>, in server
     * ticks: 20, i.e. once per second (see {@link #pe$tickManualSuction}).
     *
     * <p>The cost buys the number. One scan is six {@code blockExists} + {@code getTileEntity} pairs plus, per container
     * found, a walk of its slots - against a block that already runs more than sixty roles' work every single tick. Per
     * tick that walk would be pure waste: a chest does not fill itself in a twentieth of a second, the region is read by
     * the recipe check only when a recipe starts, and a player who drops a stack next to the block does not notice one
     * second. One second is also the rhythm this class already gives everything that is not a machine cycle
     * ({@code aTick % 20} at :8485, :8488, :8494, :8573).</p>
     *
     * <p>This is a <b>cap on scan frequency, not a rate limit that accumulates</b>: a tick that is not a multiple of the
     * period does nothing and banks nothing.</p>
     */
    public static final int PE_MANUAL_SUCTION_PERIOD = 20;
    /**
     * <b>How many stacks one neighbouring face may contribute to one scan</b>: 8 (see {@link #pe$tickManualSuction}).
     *
     * <p>Without it a single scan could move a whole double chest (27 stacks) - or a modded barrel - into the region in
     * one tick, which is a visible stall on the server thread and one recipe check for a burst nobody asked for. Eight
     * stacks a second per face is up to 512 items a second from one side, orders of magnitude above what any machine of
     * this line consumes, while bounding a scan at 6 x 8 stack moves however the neighbours are filled.</p>
     *
     * <p>The count is <b>per face and per scan, and it does not accumulate</b>: an empty face does not let the next face
     * move sixteen, and a scan that used nothing does not let the next scan move more.</p>
     */
    public static final int PE_MANUAL_SUCTION_PER_FACE = 8;
    /** Role 65's port; created on demand, see {@link #pe$manualFluidInputPort()}. Null on a block whose row is 0 wide. */
    private MTEHatchManualFluidInputPort pe$manualFluidInputPort;
    /**
     * Tag of the manual fluid input port (role 65); the same argument as {@link #NBT_MANUAL_INPUT}. A port is not a world
     * tile, so nothing in the MTE NBT chain would ever save the 25 tanks - the block writes them itself.
     */
    public static final String NBT_MANUAL_FLUID_INPUT = "peManualFluidInput";
    /** Role 41's port; created on demand, see {@link #pe$bloodInputPort()}. */
    private MTEHatchBloodInputPort pe$bloodInputPort;
    /** Role 42's port; created on demand, see {@link #pe$bloodPatternPort()}. */
    private MTEHatchBloodPatternPort pe$bloodPatternPort;
    /** {@link HatchRole#STAR_CRUSHING_PAN_GALACTIC}'s port; created on demand, see {@link #pe$starInputPort()}. */
    private MTEHatchStarInputPort pe$starInputPort;
    /**
     * {@link HatchRole#PURE_DAISY_FIELD}'s <b>field size</b>: how many pure daisies this block holds, {@code 0..}
     * {@link #pe$daisyCap()}. One int instead of a flower inventory, for the reason role 24's slot records
     * ({@code NBT_ASTRAL_ARRAYS}): "how many are in the field" <i>is</i> the field's whole content, every rate is a function
     * of it, and a stack this class had to rebuild on every read would only be a second copy of that number.
     */
    private int pe$daisies;
    /** {@link HatchRole#PURE_DAISY_FIELD}'s material port; created on demand, see {@link #pe$daisyMaterialPort()}. */
    private MTEHatchDaisyFieldPort pe$daisyMaterialPort;
    /** {@link HatchRole#BEE_EDEN_RED}'s nest; created on demand, see {@link #pe$edenPort()}. */
    private MTEHatchEdenPort pe$edenPort;
    /** {@link HatchRole#BEE_PARADISE_PAN}'s nest; created on demand, see {@link #pe$paradisePort()}. */
    private MTEHatchParadisePort pe$paradisePort;
    /** {@link HatchRole#GAIA_NIGHTMARE}'s port; created on demand, see {@link #pe$gaiaPort()}. */
    private MTEHatchGaiaNightmarePort pe$gaiaPort;
    /** Roles 61/62's port; created on demand, see {@link #pe$bioVatPort()}. */
    private PeBioVatPort pe$bioVatPort;
    /**
     * Row 49's dice source, and <b>this block's own</b>: {@link PeGaiaNightmareConversion#pe$tick} draws every kill from this
     * field and never from {@code Math.random}, so a save/load cycle changes the state of a {@link Random} but never the
     * source the distribution comes from.
     */
    private final Random pe$gaiaRandom = new Random();

    // Rows 44-46, the three mana modules: five counts (the rule {@link #NBT_DAISY_COUNT} follows), two caches, the fuel
    // buffer and the clock of the dandelifeon round. Every accumulator is transient - a fraction of a mana or a fraction of
    // a second is not worth an NBT key - while every count, both caches and the fuel are saved, because they stand for
    // items and mana that really exist.
    /** Row 44's daybloom count (太阳花), {@code 0..}{@link PeManaVacuum#PE_DAYBLOOM_CAP}; see {@link #NBT_VACUUM_DAYBLOOM}. */
    private int pe$vacuumDaybloom;
    /** Row 44's nightshade count (夜颠茄), {@code 0..}{@link PeManaVacuum#PE_NIGHTSHADE_CAP}. */
    private int pe$vacuumNightshade;
    /** Row 44's mana cache, {@code 0..}{@link PeManaVacuum#PE_CACHE}; pushed into the bound pool every tick. */
    private int pe$vacuumMana;
    /** Row 44's production accumulator in {@code 1/}{@link PeManaVacuum#PE_SCALE}ths of a mana; never saved. */
    private int pe$vacuumAccum;
    /** Row 45's endoflame count (火红莲), {@code 0..}{@link PeEndoflameArray#PE_ENDOFLAME_CAP}. */
    private int pe$endoflameFlowers;
    /** Row 45's dandelifeon count (启命英), {@code 0..}{@link PeEndoflameArray#PE_DANDELIFEON_CAP}. */
    private int pe$dandelifeonFlowers;
    /** Row 45's overgrowth seed count (增生之种), {@code 0..}{@link PeEndoflameArray#PE_SEED_CAP}. */
    private int pe$overgrowthSeeds;
    /** Row 45's mana cache, {@code 0..}{@link PeEndoflameArray#PE_CACHE}. */
    private int pe$endoflameMana;
    /** Row 45's fuel buffer in flower-ticks; see {@link #NBT_ENDOFLAME_FUEL}. */
    private int pe$endoflameFuel;
    /**
     * The fuel the last burn actually used, i.e. how many flowers burned in the last tick ({@code min(flowers, fuel)}
     * after the refill). The buffer is already spent by the time the once-a-second status line is built, so the panel and
     * the full-state test beside it read this instead of {@link #pe$endoflameFuel}'s residue; never saved - it is a
     * reading of the last tick, not state.
     */
    private int pe$endoflameBurned;
    /** Row 45's endoflame accumulator in {@code 1/}{@link PeEndoflameArray#PE_UNITS}ths of a mana; never saved. */
    private int pe$endoflameAccum;
    /** Row 45's dandelifeon round clock, {@code 0..}{@link PeEndoflameArray#PE_ROUND_TICKS}; see {@link #NBT_DANDELIFEON_TICKS}. */
    private int pe$dandelifeonTicks;
    /** The cell blocks the dandelifeon port held at the last scan; the full-state test reads it without a scan per tick. */
    private int pe$dandelifeonCells;
    /** The sub-mana fraction a round left over, in {@code 1/}{@link PeEndoflameArray#PE_ROUND_SCALE}ths; never saved. */
    private long pe$dandelifeonRemainder;
    /** Row 45's fuel port; created on demand, see {@link #pe$fuelPort()}. */
    private MTEHatchBotaniaManaPort pe$fuelPort;
    /** Row 45's dandelifeon port; created on demand, see {@link #pe$cellPort()}. */
    private MTEHatchBotaniaManaPort pe$cellPort;
    /**
     * The plate/altar rows 45 and 46 drive, re-resolved once a second: <b>the explicit binding while it is still valid,
     * otherwise the six-face scan</b> ({@link #pe$resolveManaMachine}). {@code null} while neither sees one.
     */
    private PeBotaniaReach.Target pe$manaMachine;
    /** Row 44's status line; mirrored through {@link #NBT_VACUUM_STATUS}. */
    private String pe$vacuumStatus = "";
    /** Row 45's status line; mirrored through {@link #NBT_ENDOFLAME_STATUS}. */
    private String pe$endoflameStatus = "";
    /** Row 46's status line; mirrored through {@link #NBT_CELESTIAL_STATUS}. */
    private String pe$celestialStatus = "";
    /** {@link HatchRole#VIOLENT_MOON}'s port; created on demand, see {@link #pe$violentMoonPort()}. */
    private MTEHatchViolentMoonPort pe$violentMoonPort;
    /** Roles 47/48's port (one chamber, one port); created on demand, see {@link #pe$alchemyPort()}. */
    private MTEHatchAlchemyPatternPort pe$alchemyPort;
    /**
     * 工业转化桌的 27 格样板端口；桌压在本块正上方且本特性开着时才存在，见 {@link #pe$industrialPort()}。
     * 它没有角色位，所以不进 {@code pe$ports}，方块的 tick 与存档都直接持有它。
     */
    private MTEHatchIndustrialPort pe$industrialPort;
    /**
     * {@link #pe$industrialMode()} 的缓存答案，每秒由 {@link #pe$tickIndustrial} 刷新一次：{@link #pe$roleEnabled} 每个端口
     * 每 tick 都会问它，而一次方块查询不是能放进 tick 循环的成本。
     */
    private boolean pe$industrialFlag;
    /** 上一次刷新时的绝对 tick；{@link Long#MIN_VALUE} = 从未刷新（首 tick 必须真的判一次）。 */
    private long pe$industrialStamp = Long.MIN_VALUE;
    /** {@link HatchRole#AURA_CORE_ARCANE}'s port; created on demand, see {@link #pe$arcanePort()}. */
    private MTEHatchThaumcraftArcanePort pe$arcanePort;
    /** {@link HatchRole#AURA_CORE_CRUCIBLE}'s port; created on demand, see {@link #pe$cruciblePort()}. */
    private MTEHatchThaumcraftCruciblePort pe$cruciblePort;
    /** {@link HatchRole#INFUSION_MATRIX_CELESTIAL}'s port; created on demand, see {@link #pe$infusionPort()}. */
    private MTEHatchInfusionMatrixPort pe$infusionPort;
    /** {@link HatchRole#RESEARCH_TABLE_CELESTIAL}'s port; created on demand, see {@link #pe$heavenlyPort()}. */
    private MTEHatchHeavenlyResearchPort pe$heavenlyResearchPort;
    /** {@link HatchRole#NODE_ANCHOR_CELESTIAL}'s port; created on demand, see {@link #pe$nodeAnchorPort()}. */
    private MTEHatchNodeAnchorPort pe$nodeAnchorPort;
    /**
     * 本块的血魔法热路径句柄：{@code PeBloodMagicLink} 每 tick 直接读它，方块只负责持有，见
     * {@link PeBloodMagicLink.Fast}。
     */
    private final PeBloodMagicLink.Fast pe$bloodFast = new PeBloodMagicLink.Fast();
    /** Role 3's port; created on demand, see {@link #pe$stockingInputPort()}. */
    private MTEHatchStockingInputPort pe$stockingInputPort;
    /** Role 10's port; created on demand, see {@link #pe$catalystPort()}. */
    private MTEHatchCatalystPort pe$catalystPort;
    /** Role 11's port; created on demand, see {@link #pe$bulkCatalystPort()}. */
    private MTEHatchBulkCatalystPort pe$bulkCatalystPort;
    /** Role 12's port; created on demand, see {@link #pe$dataOrbPort()}. */
    private MTEHatchDataOrbPort pe$dataOrbPort;
    /** Role 13's port; created on demand, see {@link #pe$dataAccessPort()}. */
    private MTEHatchDataAccessPort pe$dataAccessPort;
    /** Role 9's port; created on demand, see {@link #pe$uncertaintyPort()}. */
    private MTEHatchUncertaintyPort pe$uncertaintyPort;
    /** Role 14's port; created on demand, see {@link #pe$reservoirPort()}. */
    private MTEHatchReservoirPort pe$reservoirPort;
    /** Role 15's port; created on demand, see {@link #pe$airIntakePort()}. */
    private MTEHatchAirIntakePort pe$airIntakePort;
    /**
     * 是否已经在本方块的第一次 tick 补建过一次端口（{@link #pe$ensurePorts()}）。
     *
     * <p>只解决"独立方块"这一条路：结构检查不在时，没有任何东西会调 {@link #pe$ports()}，端口也就不会建——
     * 面板读掩码照旧说"已启用"，而罐不存在，页面上表现为"存量恒 0、怎么等都不动"。</p>
     */
    private boolean pe$portsSeeded;
    /** Role 31's port; created on demand, see {@link #pe$quantumEmitterPort()}. */
    private MTEHatchQuantumEmitterPort pe$quantumEmitterPort;
    /** Role 32's port; created on demand, see {@link #pe$quantumObserverPort()}. */
    private MTEHatchQuantumObserverPort pe$quantumObserverPort;
    /** Role 31's parameter, see {@link #NBT_BEAM_ENERGY}; every writer goes through {@link #pe$clampBeamEnergy}. */
    private int pe$beamEnergy = PE_BEAM_ENERGY_DEFAULT;
    /** Role 31's parameter, see {@link #NBT_BEAM_FOCUS}; every writer goes through {@link #pe$clampBeamFocus}. */
    private int pe$beamFocus = PE_BEAM_FOCUS_DEFAULT;
    /** Role 31's particle choice, see {@link #NBT_BEAM_PHOTON}; {@code false} is the electron, the id this build defaults to. */
    private boolean pe$beamPhotonMode = PE_BEAM_PHOTON_DEFAULT;
    /** Role 31's frequency, see {@link #NBT_BEAM_FREQUENCY}; every writer goes through {@link #pe$clampBeamFrequency}. */
    private int pe$beamFrequency = PE_BEAM_FREQUENCY_DEFAULT;
    /** Role 32's frequency, see {@link #NBT_BEAM_OBSERVER_FREQUENCY}; every writer goes through {@link #pe$clampBeamFrequency}. */
    private int pe$beamObserverFrequency = PE_BEAM_FREQUENCY_DEFAULT;
    /** Role 31's particle selector, see {@link #NBT_BEAM_PARTICLE}; every writer goes through {@link #pe$clampBeamParticle}. */
    private int pe$beamParticle = PE_BEAM_PARTICLE_DEFAULT;
    /**
     * The frequency this block currently holds role 31's claim on in {@link PeQuantumBeamRegistry}, or {@code -1} while it
     * holds none. Derived state, never saved: the claim itself does not survive a save, and a frequency this field still
     * remembers after a save is one this block would otherwise fail to release.
     */
    private int pe$emitterClaim = -1;
    /** Role 32's half of {@link #pe$emitterClaim}, on the same rule. */
    private int pe$observerClaim = -1;
    /** Role 17's port; created on demand, see {@link #pe$cloudServerPort()}. */
    private MTEHatchWirelessOutputPort pe$cloudServerPort;
    /** Role 16's port; created on demand, see {@link #pe$cloudClientPort()}. */
    private MTEHatchWirelessInputPort pe$cloudClientPort;
    /** Role 16's parameter, see {@link #NBT_REQUIRED_COMPUTATION}; the port reads it once per tick. */
    private long pe$requiredComputation = PE_COMPUTATION_DEFAULT;
    /** Role 18's port; created on demand, see {@link #pe$debugDataPort()}. */
    private MTEHatchDebugDataPort pe$debugDataPort;
    /**
     * Role 64's port (the wireless send bus), created on demand by {@link #pe$wirelessSendPort()} once the role is on.
     *
     * <p><b>Typed as the parent {@link MetaTileEntity} because that is what the port map holds</b> ({@link #pe$ports} is
     * a {@code Map<HatchRole, MetaTileEntity>}), and because every driver of this field has to answer "no port yet" without
     * creating one: the tick in {@link #onPostTick} and the tag reader in {@code loadNBTData} both test it with
     * {@code instanceof} before casting (#GT-06 - a tick or a load must never be the thing that allocates an inventory).</p>
     */
    private MetaTileEntity pe$wirelessSendPort;
    /** Role 66's port (the wireless send hatch); typed and driven for the same reasons as {@link #pe$wirelessSendPort}. */
    private MetaTileEntity pe$wirelessSendHatchPort;
    // ------------------------------------------------ roles 64/66: the binding (wave 25 D5/D7, multi-target wave 26 D1)
    /**
     * {@link #pe$wirelessDim} while nothing is bound. Deliberately not {@code -1}: that is the nether, and a block bound
     * in the nether must not read as unbound.
     */
    private static final int PE_WIRELESS_UNBOUND = Integer.MIN_VALUE;
    /**
     * <b>How many targets one block may deliver to</b> - the user's number, and a hard cap rather than a default: the
     * filter page is one 3x3 grid per target and the open-window id encodes the target index, so a tenth target would have
     * nowhere to live and nothing to open.
     */
    public static final int PE_WIRELESS_MAX_TARGETS = 9;
    /**
     * The four keys of <b>one</b> target - the shape a save written before multi-target support carries. They are still
     * <b>written</b> (target 0's position) so that a rollback to that build reads a working binding instead of nothing, and
     * still <b>read</b> when the list key below is absent.
     */
    public static final String NBT_WIRELESS_SEND_DIM = "peWirelessSendDim";
    public static final String NBT_WIRELESS_SEND_X = "peWirelessSendX";
    public static final String NBT_WIRELESS_SEND_Y = "peWirelessSendY";
    public static final String NBT_WIRELESS_SEND_Z = "peWirelessSendZ";
    /** The list of targets, one compound each: {@link #NBT_WIRELESS_TARGET_DIM}…{@code Z} plus {@link #NBT_WIRELESS_TARGET_FILTER}. */
    public static final String NBT_WIRELESS_SEND_TARGETS = "peWirelessSendTargets";
    public static final String NBT_WIRELESS_TARGET_DIM = "dim";
    public static final String NBT_WIRELESS_TARGET_X = "x";
    public static final String NBT_WIRELESS_TARGET_Y = "y";
    public static final String NBT_WIRELESS_TARGET_Z = "z";
    /** One target's filter area ({@link PeWirelessFilter}), a child compound of that target's entry. */
    public static final String NBT_WIRELESS_TARGET_FILTER = "filter";
    /** Tag of role 64's cache, the 121 slots ({@link MTEHatchWirelessSendPort}). */
    public static final String NBT_WIRELESS_SEND_BUS = "peWirelessSendBus";
    /** Tag of role 66's cache, the 25 tanks ({@link MTEHatchWirelessSendHatchPort}). */
    public static final String NBT_WIRELESS_SEND_HATCH = "peWirelessSendHatch";

    /**
     * The dimensions of the bound targets, entry {@code 0..{@link #pe$wirelessCount} - 1} live. The position belongs to the
     * <b>block</b>, not to a port, because the item half and the fluid half deliver to the same place (wave 25 D5) and because
     * a port is not a world tile: nothing in the MTE NBT chain would ever save a binding that lived there.
     *
     * <p><b>Why parallel arrays and a count instead of a list of objects.</b> A block is saved and loaded on every chunk
     * crossing and these arrays are read once per target per tick by two ports; a fixed
     * {@code PE_WIRELESS_MAX_TARGETS} array is the shape that cannot allocate on the delivery path, and the count is the only
     * thing that has to be kept in step (every writer goes through {@link #pe$wirelessBind} / {@link #pe$wirelessRemove} /
     * {@link #pe$readWirelessBinding}).</p>
     */
    private final int[] pe$wirelessDim = new int[PE_WIRELESS_MAX_TARGETS];
    private final int[] pe$wirelessX = new int[PE_WIRELESS_MAX_TARGETS];
    private final int[] pe$wirelessY = new int[PE_WIRELESS_MAX_TARGETS];
    private final int[] pe$wirelessZ = new int[PE_WIRELESS_MAX_TARGETS];
    /**
     * <b>One filter area per target</b>, index-aligned with the four arrays above ({@link PeWirelessFilter}). It lives here, on
     * the <b>sending</b> block, and not on the target container: a target may be anybody's chest and has nowhere to keep our
     * NBT, while this block is already the owner of the save. That is also what makes "the filter goes away with its target"
     * true for free - {@link #pe$wirelessRemove(int)} shifts it out with the position.
     */
    private final PeWirelessFilter[] pe$wirelessFilters = new PeWirelessFilter[PE_WIRELESS_MAX_TARGETS];
    /** How many of the entries above are live; {@code 0} is the whole of "nothing is bound". */
    private int pe$wirelessCount;

    /**
     * <b>How many item slots role 64's wireless send bus carries</b> ({@link HatchRole#WIRELESS_SEND_BUS}, row 64):
     * {@code 0} here, which means "this block carries no wireless send bus", and {@code 121} on the dark matter hatch
     * ({@link MTEHatchDarkMatterSuper#PE_WIRELESS_SEND_SLOTS}, the 11x11 grid the manual input row also uses).
     *
     * <p>Like {@link #pe$manualSlots()} this is a property of the block class: not persisted, not synced, and therefore
     * unable to disagree with the inventory the port allocated. A block that answers {@code 0} never builds the port, so
     * the row cannot exist without a cache either.</p>
     */
    protected int pe$wirelessSendSlots() {
        return 0;
    }

    /**
     * <b>How many fluid tanks role 66's wireless send hatch carries</b> ({@link HatchRole#WIRELESS_SEND_HATCH}, row 66):
     * {@code 0} here, and {@code 25} on the dark matter hatch
     * ({@link MTEHatchDarkMatterSuper#PE_WIRELESS_SEND_HATCH_TANKS}). Every tank is 12,800,000 mB
     * ({@link MTEHatchWirelessSendHatchPort#PE_TANK_SIZE}, GT's own fluid hatch size), the same order as the manual fluid
     * input row (wave 25 D4).
     *
     * <p>The same rule as {@link #pe$wirelessSendSlots()}: a block property, never a stored number.</p>
     */
    protected int pe$wirelessSendHatchSlots() {
        return 0;
    }

    /** Whether this block currently delivers to at least one bound position. Says nothing about whether those are still legal. */
    public final boolean pe$wirelessBound() {
        return pe$wirelessCount > 0;
    }

    /** How many targets are bound right now, {@code 0..{@link #PE_WIRELESS_MAX_TARGETS}}. */
    public final int pe$wirelessTargetCount() {
        return pe$wirelessCount;
    }

    /**
     * The index of the target at that position, or {@code -1}. The binder asks this before it binds so that clicking an
     * already-bound container answers "already bound" instead of burning a second slot on the same place.
     */
    public final int pe$wirelessIndexOf(int aDim, int aX, int aY, int aZ) {
        for (int i = 0; i < pe$wirelessCount; i++) {
            if (pe$wirelessDim[i] == aDim && pe$wirelessX[i] == aX && pe$wirelessY[i] == aY && pe$wirelessZ[i] == aZ) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Records a position this block should deliver to and answers <b>its index</b>, or {@code -1} when the list is full
     * ({@link #PE_WIRELESS_MAX_TARGETS}).
     *
     * <p><b>An already-bound position is answered with its existing index and changes nothing</b> - including its filter. The
     * caller has already checked that the position is a container one of the two rows accepts
     * ({@code WirelessSendBinder.acceptable}). A new entry starts with a <b>default filter</b> (whitelist, empty grid), which is
     * the user's stated default: an empty whitelist sends nothing, so a freshly bound target delivers nothing until the player
     * marks what belongs in it - that is the semantics of a whitelist, and the filter page is the only way to fill it.</p>
     */
    public final int pe$wirelessBind(int aDim, int aX, int aY, int aZ) {
        final int existing = pe$wirelessIndexOf(aDim, aX, aY, aZ);
        if (existing >= 0) return existing;
        if (pe$wirelessCount >= PE_WIRELESS_MAX_TARGETS) return -1;
        final int index = pe$wirelessCount;
        pe$wirelessDim[index] = aDim;
        pe$wirelessX[index] = aX;
        pe$wirelessY[index] = aY;
        pe$wirelessZ[index] = aZ;
        if (pe$wirelessFilters[index] == null) pe$wirelessFilters[index] = new PeWirelessFilter();
        pe$wirelessCount = index + 1;
        pe$markWirelessDirty();
        return index;
    }

    /**
     * <b>Drops exactly one target</b> and nothing else: the entries after it shift down, its filter area goes with it (the
     * filter belongs to the target, user's rule), and both caches keep every item and every drop of fluid. Answers whether
     * anything was removed.
     *
     * <p>This is the multi-target replacement for the old "an invalid target unbinds the block": one target that was broken
     * must not take the other eight deliveries with it. A block answers {@link #pe$wirelessBound()} {@code false} only once the
     * last entry is gone.</p>
     */
    public final boolean pe$wirelessRemove(int aIndex) {
        if (aIndex < 0 || aIndex >= pe$wirelessCount) return false;
        for (int i = aIndex; i < pe$wirelessCount - 1; i++) {
            pe$wirelessDim[i] = pe$wirelessDim[i + 1];
            pe$wirelessX[i] = pe$wirelessX[i + 1];
            pe$wirelessY[i] = pe$wirelessY[i + 1];
            pe$wirelessZ[i] = pe$wirelessZ[i + 1];
            pe$wirelessFilters[i] = pe$wirelessFilters[i + 1];
        }
        final int last = pe$wirelessCount - 1;
        pe$wirelessDim[last] = PE_WIRELESS_UNBOUND;
        pe$wirelessFilters[last] = null;
        pe$wirelessCount = last;
        pe$markWirelessDirty();
        return true;
    }

    /**
     * Drops <b>every</b> target and <b>nothing else</b>. Both caches stay exactly as they are: wave 25 D7 says an invalid
     * target cancels the send and unbinds, and a target that went away must never void the player's material - the panel is
     * where they take it out.
     */
    public final void pe$wirelessUnbind() {
        for (int i = 0; i < PE_WIRELESS_MAX_TARGETS; i++) {
            pe$wirelessDim[i] = PE_WIRELESS_UNBOUND;
            pe$wirelessFilters[i] = null;
        }
        pe$wirelessCount = 0;
        pe$markWirelessDirty();
    }

    private void pe$markWirelessDirty() {
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null) base.markDirty();
    }

    /** The dimension of one target; {@link #PE_WIRELESS_UNBOUND} for an index outside the live range. */
    public final int pe$wirelessTargetDim(int aIndex) {
        return aIndex >= 0 && aIndex < pe$wirelessCount ? pe$wirelessDim[aIndex] : PE_WIRELESS_UNBOUND;
    }

    public final int pe$wirelessTargetX(int aIndex) {
        return aIndex >= 0 && aIndex < pe$wirelessCount ? pe$wirelessX[aIndex] : 0;
    }

    public final int pe$wirelessTargetY(int aIndex) {
        return aIndex >= 0 && aIndex < pe$wirelessCount ? pe$wirelessY[aIndex] : 0;
    }

    public final int pe$wirelessTargetZ(int aIndex) {
        return aIndex >= 0 && aIndex < pe$wirelessCount ? pe$wirelessZ[aIndex] : 0;
    }

    /** One target's filter area, or {@code null} for an index outside the live range. Never creates one. */
    public final PeWirelessFilter pe$wirelessFilter(int aIndex) {
        return aIndex >= 0 && aIndex < pe$wirelessCount ? pe$wirelessFilters[aIndex] : null;
    }

    /** One target's mode on one channel, or {@code aFallback} clamped when that target has no filter area (an old save). */
    public final byte pe$filterMode(int aIndex, byte aChannel, byte aFallback) {
        final PeWirelessFilter filter = pe$wirelessFilter(aIndex);
        return filter == null ? PeWirelessSplit.pe$clampMode(aFallback) : filter.pe$mode(aChannel);
    }

    /**
     * Writes one target's mode on one channel - the landing point of the filter page's three-state button. Answered
     * {@code false} for an index that carries no target and for a mode that changes nothing, so the caller can tell
     * "refused" from "written".
     */
    public final boolean pe$setFilterMode(int aIndex, byte aChannel, int aMode) {
        final PeWirelessFilter filter = pe$wirelessFilter(aIndex);
        if (filter == null) return false;
        if (!filter.pe$setMode(aChannel, aMode)) return false;
        pe$markWirelessDirty();
        return true;
    }

    /** The bound position as text, for the one log line an auto-unbind writes. */
    public final String pe$wirelessWhereText(int aIndex) {
        if (aIndex < 0 || aIndex >= pe$wirelessCount) return "<none>";
        return pe$wirelessDim[aIndex] + ":" + pe$wirelessX[aIndex] + ":" + pe$wirelessY[aIndex] + ":"
            + pe$wirelessZ[aIndex];
    }

    /**
     * Whether one bound position is reachable <b>right now</b>. {@code false} means "not loaded", which is the one answer
     * that must <em>not</em> unbind: a chunk that unloaded comes back, and a binding that survived the trip is the whole
     * point of storing it on the block. A loaded position whose tile is <b>no container at all</b> is the other case - it is
     * gone, and the port removes <b>that one</b> target ({@link MTEHatchWirelessSendPort#pe$tick}).
     *
     * <p>Between those two sits the case the shared binding makes necessary: a loaded target that <b>is</b> a container but
     * not one a given row can fill (a chest for role 66, a tank for role 64) is answered by
     * {@code WirelessSendBinder.pe$containerKinds} with the other bit only. That row sends nothing to <i>that target</i> and
     * keeps the binding - removing it there would let the half that noticed first destroy the other half's delivery.</p>
     */
    public final boolean pe$wirelessTargetLoaded(int aIndex) {
        if (aIndex < 0 || aIndex >= pe$wirelessCount) return false;
        final World world = net.minecraftforge.common.DimensionManager.getWorld(pe$wirelessDim[aIndex]);
        return world != null && world.blockExists(pe$wirelessX[aIndex], pe$wirelessY[aIndex], pe$wirelessZ[aIndex]);
    }

    /** The tile at one bound position, or {@code null}; the loaded/not-loaded distinction is {@link #pe$wirelessTargetLoaded(int)}. */
    public final TileEntity pe$wirelessTargetTile(int aIndex) {
        if (aIndex < 0 || aIndex >= pe$wirelessCount) return null;
        final World world = net.minecraftforge.common.DimensionManager.getWorld(pe$wirelessDim[aIndex]);
        if (world == null || !world.blockExists(pe$wirelessX[aIndex], pe$wirelessY[aIndex], pe$wirelessZ[aIndex])) {
            return null;
        }
        return world.getTileEntity(pe$wirelessX[aIndex], pe$wirelessY[aIndex], pe$wirelessZ[aIndex]);
    }

    /**
     * Writes the whole target list, filters included, and <b>also</b> the four legacy ints of target 0.
     *
     * <p><b>Why the legacy keys are still written.</b> A build that predates multi-target support reads exactly those four keys
     * and nothing else; a block saved by this build and then loaded by that one would otherwise come back unbound and stop
     * delivering, which is the one failure mode a rollback must not add. The cost is three redundant ints on a block that has a
     * binding. Reading never prefers them: {@link #pe$readWirelessBinding} takes the list when it is there, and only falls back
     * to the four ints when it is not - that is the "a save from the old build still loads" half of the same rule.</p>
     */
    public final void pe$writeWirelessBinding(NBTTagCompound aNBT) {
        if (pe$wirelessCount <= 0) return;
        final NBTTagList targets = new NBTTagList();
        for (int i = 0; i < pe$wirelessCount; i++) {
            final NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger(NBT_WIRELESS_TARGET_DIM, pe$wirelessDim[i]);
            entry.setInteger(NBT_WIRELESS_TARGET_X, pe$wirelessX[i]);
            entry.setInteger(NBT_WIRELESS_TARGET_Y, pe$wirelessY[i]);
            entry.setInteger(NBT_WIRELESS_TARGET_Z, pe$wirelessZ[i]);
            final PeWirelessFilter filter = pe$wirelessFilters[i];
            if (filter != null) {
                final NBTTagCompound filterTag = new NBTTagCompound();
                filter.pe$writeToNBT(filterTag);
                entry.setTag(NBT_WIRELESS_TARGET_FILTER, filterTag);
            }
            targets.appendTag(entry);
        }
        aNBT.setTag(NBT_WIRELESS_SEND_TARGETS, targets);
        aNBT.setInteger(NBT_WIRELESS_SEND_DIM, pe$wirelessDim[0]);
        aNBT.setInteger(NBT_WIRELESS_SEND_X, pe$wirelessX[0]);
        aNBT.setInteger(NBT_WIRELESS_SEND_Y, pe$wirelessY[0]);
        aNBT.setInteger(NBT_WIRELESS_SEND_Z, pe$wirelessZ[0]);
    }

    /**
     * Reads the target list, or - when the save predates it - the four legacy ints as <b>one</b> target with a default filter.
     *
     * <p><b>The migration is lossy in one way, on purpose and by the user's rule</b>: the old save carries no filter, so the
     * migrated target starts on the default (whitelist, empty grid), and an empty whitelist sends nothing. That is exactly what
     * the user specified ("旧的四 int 键 → 一个目标 + 默认筛选（白名单、空筛选区）"), and the alternative - treating an absent filter
     * as "no filter" - would make the same save deliver differently depending on which build read it. The consequence is
     * documented in the delivery notes: after upgrading, a block that was delivering keeps its binding but sends nothing until
     * the player marks the target's filter page.</p>
     */
    public final void pe$readWirelessBinding(NBTTagCompound aNBT) {
        pe$wirelessCount = 0;
        for (int i = 0; i < PE_WIRELESS_MAX_TARGETS; i++) {
            pe$wirelessDim[i] = PE_WIRELESS_UNBOUND;
            pe$wirelessFilters[i] = null;
        }
        final NBTTagList targets = aNBT == null ? null : aNBT.getTagList(NBT_WIRELESS_SEND_TARGETS, 10);
        if (targets != null) {
            for (int k = 0; k < targets.tagCount() && pe$wirelessCount < PE_WIRELESS_MAX_TARGETS; k++) {
                final NBTTagCompound entry = targets.getCompoundTagAt(k);
                final int dim = entry.getInteger(NBT_WIRELESS_TARGET_DIM);
                if (dim == PE_WIRELESS_UNBOUND) continue;
                final int index = pe$wirelessCount;
                pe$wirelessDim[index] = dim;
                pe$wirelessX[index] = entry.getInteger(NBT_WIRELESS_TARGET_X);
                pe$wirelessY[index] = entry.getInteger(NBT_WIRELESS_TARGET_Y);
                pe$wirelessZ[index] = entry.getInteger(NBT_WIRELESS_TARGET_Z);
                final PeWirelessFilter filter = new PeWirelessFilter();
                if (entry.hasKey(NBT_WIRELESS_TARGET_FILTER, 10)) {
                    filter.pe$readFromNBT(entry.getCompoundTag(NBT_WIRELESS_TARGET_FILTER));
                }
                pe$wirelessFilters[index] = filter;
                pe$wirelessCount = index + 1;
            }
        }
        if (pe$wirelessCount > 0 || aNBT == null) return;
        // No list key at all: a save from the single-target build. One target, default filter - see the javadoc above.
        if (!aNBT.hasKey(NBT_WIRELESS_SEND_DIM)) return;
        final int dim = aNBT.getInteger(NBT_WIRELESS_SEND_DIM);
        if (dim == PE_WIRELESS_UNBOUND) return;
        pe$wirelessDim[0] = dim;
        pe$wirelessX[0] = aNBT.getInteger(NBT_WIRELESS_SEND_X);
        pe$wirelessY[0] = aNBT.getInteger(NBT_WIRELESS_SEND_Y);
        pe$wirelessZ[0] = aNBT.getInteger(NBT_WIRELESS_SEND_Z);
        pe$wirelessFilters[0] = new PeWirelessFilter();
        pe$wirelessCount = 1;
    }
    /** Role 18's parameter, see {@link #NBT_DEBUG_COMPUTATION}; the port copies it into a packet once per tick. */
    private long pe$debugComputation = PE_DEBUG_COMPUTATION_DEFAULT;
    /** Role 36's threshold, see {@link #NBT_REACTOR_THRESHOLD}; every writer goes through {@code pe$clampReactorThreshold}. */
    private int pe$reactorThresholdPercent = PE_REACTOR_THRESHOLD_DEFAULT;
    /** Role 36's overclock switch, see {@link #NBT_REACTOR_OVERCLOCK}. */
    private boolean pe$reactorOverclock;
    /**
     * Whether an IC2 reactor is bound to this block, as of the last server tick - the bridge's answer, mirrored to the
     * client through the description packet ({@link #NBT_REACTOR_BOUND}). Both the panel's status row and
     * {@link #getTexture} read <em>this</em> field and never the bridge: the appearance is decided on the render thread,
     * where a field read is the only thing this class may do.
     */
    private boolean pe$reactorBound;
    /** Whether that reactor is shut down by this block's module, mirrored like {@link #pe$reactorBound}. */
    private boolean pe$reactorShutdown;
    /** How long that shutdown has lasted in seconds, {@code -1} while it is not shut down; mirrored like the two above. */
    private int pe$reactorShutdownSeconds = -1;
    /** The linked reactor's heat in percent, {@code -1} while this block is not linked; mirrored like the three above. */
    private int pe$reactorHeatPercent = -1;
    /**
     * Whether this block's binding was already attempted since it was built or loaded; never saved, and {@code false}
     * is the whole point of it: the trio polls every ten ticks, but a reactor that started before a save was read is
     * already hot when the block appears, so the first binding must happen on the very next tick (see {@link #onPostTick}).
     */
    private boolean pe$reactorBoundOnce;
    /** The client's own copy of the flag above. Never saved, and the two sides never read each other's. */
    private boolean pe$reactorClientBoundOnce;
    /**
     * Set the moment {@link #onBlockDestroyed()} released this block's reactor binding; never saved, and cleared by
     * {@link #loadNBTData}. {@link #pe$refreshReactorBinding} reads it so a tick that still arrives after the block is
     * gone cannot bind the reactor back (see {@link #pe$releaseReactorBinding}).
     */
    private boolean pe$reactorReleased;
    /**
     * {@code PeBloodMagicLink.MODE_*} as of the last server tick, mirrored to the client through
     * {@link #NBT_BLOOD_MODE}. The panel prints <em>this</em> field and never the bridge: the value is what the bridge
     * acknowledged, and a client's own table is not the server's (see {@link #pe$tickReactor} for the same argument).
     */
    private int pe$bloodModeMirror = PeBloodMagicLink.MODE_NONE;
    /** Whether the altar next to this block accepted the registration, mirrored like {@link #NBT_BLOOD_BOUND} says. */
    private boolean pe$bloodBound;
    /** The altar link's status line, empty while nothing is linked; mirrored through {@link #NBT_BLOOD_STATUS}. */
    private String pe$bloodStatus = "";
    /** The ritual link's status line, empty while nothing is linked; mirrored through {@link #NBT_STAR_STATUS}. */
    private String pe$starStatus = "";
    /** The daisy field's status line (daisies, matches per fire, period); mirrored through {@link #NBT_DAISY_STATUS}. */
    private String pe$daisyStatus = "";
    /** Row 49's status line (katar, next input, remainder); mirrored through {@link #NBT_GAIA_STATUS}. */
    private String pe$gaiaStatus = "";
    /** Server: the twenty-tick mirror has built its lines at least once, so this side's answer is now the answer. */
    private boolean pe$statusBuilt;
    /** Client: the last description packet carried {@link #NBT_STATUS_MIRRORED}, i.e. the panes may print what they hold. */
    private boolean pe$statusMirrored;
    /** Role 51's status line (machine kind, machines, parallel); mirrored through {@link #NBT_VIOLENT_MOON_STATUS}. */
    private String pe$violentMoonStatus = "";
    /** Roles 47/48's status line (recipe kind, pool mana against the cheapest application); mirrored through {@link #NBT_ALCHEMY_STATUS}. */
    private String pe$alchemyStatus = "";
    /** Role 52's status line (the blocking reason of the arcane areas); mirrored through {@link #NBT_ARCANE_STATUS}. */
    private String pe$arcaneStatus = "";
    /** Role 53's status line (the blocking reason of the crucible areas); mirrored through {@link #NBT_CRUCIBLE_STATUS}. */
    private String pe$crucibleStatus = "";
    /** Role 54's status line (the missing structure piece or the last refusal); mirrored through {@link #NBT_INFUSION_STATUS}. */
    private String pe$infusionStatus = "";
    /** Role 56's status line; mirrored through {@link #NBT_HEAVENLY_STATUS}. */
    private String pe$heavenlyStatus = "";
    /** Role 55's status line; mirrored through {@link #NBT_NODE_ANCHOR_STATUS}. */
    private String pe$nodeAnchorStatus = "";
    /** The bound mana pool's x, see {@link #NBT_POOL_X}; only meaningful while {@link #pe$poolY} is not negative. */
    private int pe$poolX;
    /**
     * The bound mana pool's y, see {@link #NBT_POOL_Y}; {@link PeBotaniaPool#PE_POOL_UNBOUND_Y} is the unbound state, and
     * every read for a decision tests {@code >= 0}, so no other negative a hand-edited save could hold is ever "bound".
     */
    private int pe$poolY = PeBotaniaPool.PE_POOL_UNBOUND_Y;
    /** The bound mana pool's z, see {@link #NBT_POOL_X}. */
    private int pe$poolZ;
    /** The binding's status line, mirrored through {@link #NBT_POOL_STATUS}; empty until the first server second ran. */
    private String pe$poolStatus = "";
    /** The bound machine's x, see {@link #NBT_MACHINE_X}; only meaningful while {@link #pe$machineY} is not negative. */
    private int pe$machineX;
    /**
     * The bound machine's y, see {@link #NBT_MACHINE_Y}; {@link PeBotaniaReach#PE_MACHINE_UNBOUND_Y} is the unbound state,
     * and every read for a decision tests {@code >= 0}, so no other negative a hand-edited save could hold is ever "bound".
     */
    private int pe$machineY = PeBotaniaReach.PE_MACHINE_UNBOUND_Y;
    /** The bound machine's z, see {@link #NBT_MACHINE_X}. */
    private int pe$machineZ;
    /** The machine binding's line, mirrored through {@link #NBT_MACHINE_STATUS}; empty until the first server second ran. */
    private String pe$machineStatus = "";
    /**
     * Whether the BloodMagic half of the tick already ran once; never saved, and {@code false} is again the point of it:
     * the first binding must happen on the very next tick, because a chunk that was just loaded has an altar standing
     * next to it while the ten-tick rhythm is still nine ticks away (the rule {@link #pe$reactorBoundOnce} follows).
     */
    private boolean pe$bloodSeeded;
    /** Whether role 42 has already armed itself, see {@link #NBT_STAR_ARMED}; never cleared while the block lives. */
    private boolean pe$starArmed;
    /** Whether this block's own altar row has already armed itself, see {@link #NBT_ALTAR_ARMED}; never cleared. */
    private boolean pe$altarArmed;
    /** 碎星触发点的一次性日志标志（每块仓室各一次，见 pe$tickBloodLink）。 */
    private boolean pe$starLogged;
    /** Role 24's slot, see {@link #NBT_ASTRAL_ARRAYS}; the divergence schedule reads it once per plan. */
    private int pe$astralArrays;
    /**
     * 角色 61 的放射槽，见 {@link #NBT_BIOSPHERE_ITEM} 与 {@link #pe$moveBiosphereItem(EntityPlayer, int)}：
     * <b>方块真的持有这一叠物品</b>（不是记一个物品 id），{@code null} 是空槽。行 61 的 sievert 每次结算都从它算出来。
     */
    private ItemStack pe$biosphereItem;
    /**
     * 角色 15 的气路模式，见 {@link #PE_OP_AIR_MODE} 与 {@link #NBT_AIR_MODE}：{@code 0} 气态 / {@code 1} 液态 /
     * {@code 2} 稀有。<b>缺省 0 就是本字段出现之前的行为</b>，所以旧存档与没碰过这一行的方块都不变（R9）。
     * 角色 30（{@link HatchRole#HOT_INGOT_ZERO_COOLING}）的"强制液态"不写进这里——那是
     * {@link #pe$airModeEffective()} 在读的时候叠加的，存档里留住玩家自己选的那一档。
     */
    private int pe$airMode = PeAirIntakeRules.PE_AIR_MODE_DEFAULT;
    /**
     * 角色 15 的维度标记格：<b>方块自己持有的 1 格库存</b>，{@code null} 以外的一切都在
     * {@link PeDimensionMarkerSlot} 里（PLAN §0.3 第 2 条）。
     *
     * <p><b>为什么不再是一格 {@code mInventory}。</b>B1 把标记放在库存末格（{@code PE_SLOTS + 1}），但 GT 的主机是
     * 按 {@code getSizeInventory()} 数输出空间的，多一格就多算一份并行上限与空保房间，产物也可能落进标记格；所以
     * 标记搬到了这个适配器里——玩家窗口里仍是真 {@code Slot}（标准槽位语义：光标放/取、Shift 左右移动、右键半组、
     * NEI 拖入），GT 的账目看不见它。</p>
     *
     * <p><b>为什么每个方块都有一个实例，而不是只有泛银河才有。</b>一个空对象比"按支持集懒建再到处判空"便宜，
     * 且 {@link #pe$dimensionMarker()} 因此不必分支：没写过这一格的方块读到的永远是 {@code null}，与上一版逐字节
     * 相同。哪些方块<b>用</b>这一格由 {@link #pe$dimensionMarkerSupported()} 回答（三档里只有泛银河答 true）。</p>
     */
    private final PeDimensionMarkerSlot pe$dimensionMarkerSlot = new PeDimensionMarkerSlot(this);
    /**
     * 角色 62 的四个幽灵培养皿槽，见 {@link #NBT_HEAVEN_CULTURES} 与 {@link #pe$moveCultureDish(EntityPlayer, int, int)}：
     * 每格存一份<b>副本</b>（数量归一为 1），{@code null} 是空格。数组长度固定，所以"第几格"不会随存档漂移。
     */
    private final ItemStack[] pe$heavenCultures = new ItemStack[PE_HEAVEN_CULTURE_SLOTS];
    /**
     * 角色 63 的耗材槽，见 {@link #NBT_OIL_FIELD_FUEL}：方块真的持有这一叠（不是记一个 id），{@code null} 是空槽。
     * 暗物质/红物质每结算一次扣 1 个，天界档的 Klein Star Omega 在位即供能、永不消耗。
     */
    private ItemStack pe$oilFieldFuel;
    /** 角色 63 的节拍：下一次结算的绝对世界时刻，见 {@link #NBT_OIL_FIELD_NEXT}。{@code 0} = 还没开始。 */
    private long pe$oilFieldNext;
    /** 角色 63 的供电到期时刻，见 {@link #NBT_OIL_FIELD_POWERED}；护脉登记只在它之后才继续续期。 */
    private long pe$oilFieldPoweredUntil;
    /** 角色 63 上一次结算的增量（L），页面把这一条印成"上次提升"，见 {@link #NBT_OIL_FIELD_LAST}。 */
    private int pe$oilFieldLastBoost;
    /**
     * 角色 63 最后一次续期护脉时的<b>世界时刻</b>，<b>不存盘</b>（{@code -1} = 还没续过）。
     *
     * <p><b>为什么需要它。</b>续期那一行按 {@code now % 20 == 0} 定位，而加速火把一类的助推模组会在同一游戏刻里把
     * {@code onPostTick} 连调多次——每一次都会满足那个取模条件，于是同一批护脉被重复登记 N 次（红物质档是 64 格 × N）。
     * 登记本身幂等（写进去的还是同一批 key、同一个过期时刻），但白白重写 N 遍。记住"这一游戏刻已经续过"就把多余的那些
     * 挡在门外，同时不影响正常节奏：世界时刻每刻只加 1，所以正常情况下这一句恒为假。</p>
     */
    private long pe$oilFieldClaimedAt = -1L;
    /**
     * 角色 63 的分批推进游标：天界档一期 1600 格拆成 25 片（一片一个大区域），{@code -1} = 没有在推进。**不存盘**——
     * 存档落在推进中途最多丢 25 tick（不到一期 4%）的活，而存一个游标反倒要在读档时对着一个可能已经搬走的方块解开。
     */
    private int pe$oilFieldSweep = -1;
    /** Role 27's parameter, see {@link #NBT_SPECTRAL_EXPONENT}; the formula reads it once per settlement. */
    private int pe$spectralExponent = PE_SPECTRAL_EXPONENT_DEFAULT;
    /** Role 27's order, see {@link #NBT_SPECTRAL_ORDER}; read once per settlement, like the exponent above. */
    private int pe$spectralOrder = PE_SPECTRAL_PARALLEL_FIRST;
    /** Role 29's claim, see {@link #NBT_SECOND_SELF_MAP}; the empty string means this block serves no map yet. */
    private String pe$secondSelfMap = "";
    /** Role 29's arbitration result, see {@link #NBT_SECOND_SELF_CONFLICT}; refreshed by the post-tick poll, never saved. */
    private boolean pe$secondSelfConflict;
    /** Whether the one-off "arbitration unavailable" line was already written; never reset, never saved. */
    private boolean pe$secondSelfWarned;
    /** Names currently claimed by other second-self hatches, sent only in the description packet for the GUI picker. */
    private String pe$secondSelfOccupiedRaw = "";
    /** Incremented whenever this block's claim changes; derived recipe state may bind itself to this revision. */
    private int pe$secondSelfClaimRevision;
    private String pe$secondSelfPanelState = "";
    private String pe$secondSelfDiagnostic = "";
    private long pe$secondSelfDiagnosticAt;
    /** The host's offered table names as the last description packet carried them, see {@link #NBT_SECOND_SELF_CLONABLE}. */
    private String pe$cloneListRaw = "";
    /** The table the host is switched to, see {@link #NBT_SECOND_SELF_HOST_MAP}; the empty string while it answers none. */
    private String pe$hostMapName = "";

    /** The last refusal, as the language key the panel prints; the empty string means there is nothing to explain. */
    private String pe$statusKey = "";
    /** The reasons already written to the log, so a repeated press cannot repeat a line; created on the first refusal. */
    private Set<String> pe$statusWarned;
    /**
     * The extra members of {@link #inventories()} - roles 2 and 3 - cached together with the mask of the two switches they
     * answer to. The machine asks for that iterator once per recipe check, and a list rebuilt per call would allocate on
     * a path whose whole point is that it does not.
     */
    private List<IDualInputInventoryWithPattern> pe$extraInventories;
    /** The switch mask {@link #pe$extraInventories} was built for; -1 means "never built". */
    private int pe$extraInventoriesMask = -1;
    /** Whether this build has already handed its viewable class to AE2's interface terminal registry. */
    private static boolean pe$viewableRegistered;
    /** Created on first use, not in the constructor: the prototype MTE is built while AE2 is still starting up. */
    private IItemList<IAEItemStack> pe$itemCache;
    /**
     * The amount of one type that did not fit into its cache entry's {@code long}, per type. Sparse on purpose: absent
     * means "nothing above {@link Long#MAX_VALUE}", so the ordinary machine (and the ordinary 2^31 batch) never
     * allocates this map, never touches it, and pays only the {@code != null} test in {@link #pe$absorb}.
     *
     * <p>Keyed by {@code IAEItemStack} whose {@code equals}/{@code hashCode} are the item's <em>definition</em>
     * ({@code AEItemStack.java:426-464}: item, damage and NBT - the stack size is not part of either), which is also
     * why the entry's own {@code setStackSize} calls cannot corrupt the cache's map, and why a key keeps working after
     * AE2 replaces the entry instance it was created from.</p>
     */
    private Map<IAEItemStack, BigInteger> pe$overflow;
    /**
     * Where the budgeted flush stopped last time, as an index into the cache's iteration order; the next flush resumes
     * there instead of restarting at the head. Without it a cache larger than one pass's budget would only ever drain
     * its first N types and the rest would never be offered to the network at all.
     */
    private int pe$flushSkip;
    private BaseActionSource pe$source;
    /** Last line the dual-input forwarder printed and how often it was called; only touched while patternDebug is on. */
    private String pe$dualLine;
    private long pe$dualCalls;
    /** How many times the item cache has been purged; the throttle of the one line the purge prints. */
    private long pe$purgeCalls;

    /** Registering constructor: {@code MTEHatchOutputBus.java:64-67}, which registers the MTE by id. */
    protected MTEHatchProjectEBase(int aID, String aName, String aNameRegional, int aTier, int aSlots,
        String[] aDescription) {
        super(aID, aName, aNameRegional, aTier, aDescription, aSlots);
    }

    /** Per-block constructor: {@code MTEHatchOutputBus.java:73-75}, used by {@code newMetaEntity}. */
    protected MTEHatchProjectEBase(String aName, int aTier, int aSlots, String[] aDescription,
        ITexture[][][] aTextures) {
        super(aName, aTier, aSlots, aDescription, aTextures);
        // The detached rows (the IC2 reactor trio) are on from the first tick of a block that was just placed: placing a
        // machine never loads a tag (BlockMachines.onBlockPlacedBy, :680-685), so no read point runs for it and the masks
        // would otherwise stay zero until the player found the switch. The call reaches the subclass's own declaration of
        // pe$supportedRoles(), which is one static final set per block class and is initialized before this constructor.
        pe$seedDetachedRoles();
    }

    // ---------------------------------------------------------------- the two sets

    /** The persistent registration set; only these roles ever reach a GT hatch list. A mask over {@link HatchRole#bit()}. */
    public final long[] pe$registeredRoles() {
        return pe$registeredRoles;
    }

    /** The persistent functional set; what actually does something right now. A mask over {@link HatchRole#bit()}. */
    public final long[] pe$activeRoles() {
        return pe$activeRoles;
    }

    public final boolean pe$isRegistered(HatchRole role) {
        return HatchRole.has(pe$registeredRoles, role);
    }

    public final boolean pe$isOn(HatchRole role) {
        return HatchRole.has(pe$activeRoles, role);
    }

    /** Function gate: the master switch and this role's own bit. Registration is a different question. */
    public final boolean pe$roleEnabled(HatchRole role) {
        // 组网开启时，样板输入总成（角色 1）在服务端强制视为关闭：样板槽与槽里的内容一个字节都不动，关掉组网即恢复，
        // 因为这里只让这一个问题答"不"，任何人问到的都还是同一份 mInventory 与同一份样板表。
        if (role == HatchRole.PATTERN_INPUT && pe$nyarActive()) return false;
        // 工业转化桌是"失去全部原有职能"的唯一闸门（§3.3 item 4）：桌压在本块上方时，60 余行角色一律不生效。
        // 它与下面那条"逐端口工作整段跳过"的第二道闸门是一对：这一条管"角色答不答应"，那一条管"根本不去问"。
        return GTHatchConfig.enabled() && !pe$industrialMode() && pe$isOn(role);
    }

    // ---------------------------------------------------------------- 组网（同频私有池，角色 66）

    /**
     * <b>What this section owns and what it does not.</b> The pool, its whitelist and the frequency tables live in
     * {@link PeNyarNet}/{@link PeNyarPool}/{@link PeNyarFilter} and are written to the world save by
     * {@code PeNyarWorldData}; this block only asks them questions and tells them what it did. Everything below is gated
     * by {@link #pe$nyarActive()} at the call site, so a save that never filled in a frequency runs the code written before
     * this row existed, byte for byte.
     */
    private int pe$nyarFreq;

    /** 组网频率，{@code 0} 表示未填（{@link #NBT_NYAR_FREQ}）。 */
    public final int pe$nyarFreq() {
        return pe$nyarFreq;
    }

    /**
     * Writes the group frequency and keeps the member table in step with it.
     *
     * <p>The table is told even when the row is switched off: {@code 0} is the only value that means "this block is in no
     * group", and every functional path asks {@link #pe$nyarActive()} - not the table - before it does anything. Leaving
     * the block registered while the row is off therefore costs one entry that the anchor arbitration skips, and it keeps
     * the two switches ({@code PE_OP_ENABLE} on the row, a number in the config) from having to know about each other's
     * ordering.</p>
     */
    public final void pe$setNyarFreq(int f) {
        final int next = PeNyarNet.pe$clamp(f);
        final int old = pe$nyarFreq;
        if (next == old) return;
        if (old != 0) PeNyarNet.pe$leave(old, this);
        final boolean wasVisible = shouldDisplay();
        pe$nyarFreq = next;
        if (wasVisible != shouldDisplay()) pe$terminalPatternChanged();
        markDirty();
        if (next != 0) PeNyarNet.pe$join(next, this);
    }

    /** 组网是否生效：角色 66 打开<b>且</b>频率非 0。 */
    public final boolean pe$nyarActive() {
        return pe$nyarFreq != 0 && pe$roleEnabled(HatchRole.NYAR_TOUCH_NET);
    }

    /** 本块自己的 AE 节点是否在线；锚点判定唯一依据，不看 tick 计数（这个方块族的端口从不 tick）。 */
    public final boolean pe$nyarConnected() {
        final AENetworkProxy proxy = getProxy();
        return proxy != null && proxy.isActive();
    }

    /** The online member with the smallest (x, y, z, dimension) tuple on this frequency. */
    public static MTEHatchProjectEBase pe$nyarAnchor(int freq) {
        return PeNyarOperations.scan(freq, null).anchor;
    }

    /** One line per second while several blocks of a group are competing, in the tone of role 29's {@code second-self}. */
    private static String pe$nyarAnchorLogged = "";
    private static long pe$nyarAnchorLoggedAt;

    static void pe$logNyarAnchor(int freq, MTEHatchProjectEBase winner, int online) {
        final String state = freq + ":" + (winner == null ? "none" : winner.pe$where()) + ":" + online;
        final long now = System.nanoTime();
        if (state.equals(pe$nyarAnchorLogged) || now - pe$nyarAnchorLoggedAt < 1_000_000_000L) return;
        pe$nyarAnchorLogged = state;
        pe$nyarAnchorLoggedAt = now;
        PELogger.logInfo("[PEHatch] nyar-anchor freq=" + freq + " at=" + (winner == null ? "none" : winner.pe$where())
            + " online=" + online + " rivals=" + (online - 1));
    }

    /**
     * Whether this block may reach the <b>main</b> network: always while the group is off (the behaviour before this row
     * existed), and - while it is on - only for the anchor. A member that is not the anchor takes from the pool alone and
     * keeps its output in it, which is what makes the cables optional in the first place.
     */
    public final boolean pe$nyarMayUseMainNet() {
        return !pe$nyarActive() || pe$nyarAnchor(pe$nyarFreq) == this;
    }

    /** The pool of this block's frequency, or {@code null} while the group is off or the frequency is {@code 0}. */
    public final PeNyarPool pe$nyarPool() {
        if (!pe$nyarActive()) return null;
        return PeNyarNet.pe$pool(pe$nyarFreq);
    }

    /** Marks the pool dirty as well as this block: the pool is one object shared by every member of the frequency. */
    final void pe$nyarTouch() {
        markDirty();
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.getWorld() != null) PeNyarNet.pe$markDirty(base.getWorld());
    }

    /**
     * 组网输出（角色 4）：one offered stack into the pool instead of this block's own network.
     *
     * @param stack    the stack the host machine offered; emptied when it was accepted, exactly as {@link #storePartial} promises
     * @param simulate {@code true} only asks whether it would fit, and touches neither the pool nor the stack
     * @return whether the whole stack is in the pool; {@code false} means the caller keeps its old path
     */
    public final boolean pe$nyarStoreItem(ItemStack stack, boolean simulate) {
        final PeNyarPool pool = pe$nyarPool();
        if (pool == null || stack == null || stack.stackSize <= 0) return false;
        final IAEItemStack probe = AEApi.instance().storage().createItemStack(stack);
        if (!pool.pe$storeItem(simulate ? stack.copy() : stack, simulate)) return false;
        if (simulate) return true;
        stack.stackSize = 0;
        pe$nyarTouch();
        pe$nyarReflowItem(pool, probe);
        return true;
    }

    /**
     * 组网输出（角色 5）：the fluid counterpart. Returns the amount GregTech may consider delivered, which is what
     * {@code MTEMultiBlockBase.dumpFluid} :1544-1551 subtracts - a fill never drains the stack it is handed
     * ({@code MTEHatchOutputME.fill} :159-164 answers {@code aFluid.amount} and leaves it alone), and this path keeps that.
     */
    public final int pe$nyarStoreFluid(FluidStack stack, boolean doStore) {
        final PeNyarPool pool = pe$nyarPool();
        if (pool == null || stack == null || stack.amount <= 0) return 0;
        final int amount = stack.amount;
        final IAEFluidStack probe = AEApi.instance().storage().createFluidStack(stack);
        if (!pool.pe$storeFluid(stack.copy(), doStore)) return 0;
        if (!doStore) return amount;
        pe$nyarTouch();
        pe$nyarReflowFluid(pool, probe);
        return amount;
    }

    /**
     * 取料（角色 3）：what the pool can give of {@code marker}, capped by {@code want}.
     *
     * <p><b>This block's own production is not skipped.</b> The pool is one inventory per frequency and a block that
     * produced something there is served by it like any other member; a "not mine" filter here would undo the whole point
     * of the row.</p>
     *
     * @param simulate {@code true} answers without taking anything out
     */
    public final long pe$nyarTakeItem(ItemStack marker, long want, boolean simulate) {
        final PeNyarPool pool = pe$nyarPool();
        if (pool == null || marker == null || want <= 0L) return 0L;
        final IAEItemStack probe = AEApi.instance().storage().createItemStack(marker);
        if (probe == null) return 0L;
        final IAEItemStack live = pool.pe$items().findPrecise(probe);
        if (live == null) return 0L;
        final long have = live.getStackSize();
        if (have <= 0L) return 0L;
        final long take = Math.min(want, have);
        if (!simulate) {
            live.setStackSize(have - take);
            pe$nyarTouch();
        }
        return take;
    }

    /** The fluid counterpart of {@link #pe$nyarTakeItem}. */
    public final long pe$nyarTakeFluid(FluidStack marker, long want, boolean simulate) {
        final PeNyarPool pool = pe$nyarPool();
        if (pool == null || marker == null || want <= 0L) return 0L;
        final IAEFluidStack probe = AEApi.instance().storage().createFluidStack(marker);
        if (probe == null) return 0L;
        final IAEFluidStack live = pool.pe$fluids().findPrecise(probe);
        if (live == null) return 0L;
        final long have = live.getStackSize();
        if (have <= 0L) return 0L;
        final long take = Math.min(want, have);
        if (!simulate) {
            live.setStackSize(have - take);
            pe$nyarTouch();
        }
        return take;
    }

    /** 把一笔预留原样还给池子（大额分配被拒时用）；超过一个 {@code int} 的量分几次写回，绝不截断。 */
    public final void pe$nyarGiveBackItem(ItemStack template, long amount) {
        final PeNyarPool pool = pe$nyarPool();
        if (pool == null || template == null || amount <= 0L) return;
        long left = amount;
        while (left > 0L) {
            final ItemStack back = template.copy();
            back.stackSize = (int) Math.min(left, Integer.MAX_VALUE);
            if (!pool.pe$storeItem(back, false)) return;
            left -= back.stackSize;
        }
        pe$nyarTouch();
    }

    /** The fluid counterpart of {@link #pe$nyarGiveBackItem}. */
    public final void pe$nyarGiveBackFluid(FluidStack template, long amount) {
        final PeNyarPool pool = pe$nyarPool();
        if (pool == null || template == null || amount <= 0L) return;
        long left = amount;
        while (left > 0L) {
            final FluidStack back = template.copy();
            back.amount = (int) Math.min(left, Integer.MAX_VALUE);
            if (!pool.pe$storeFluid(back, false)) return;
            left -= back.amount;
        }
        pe$nyarTouch();
    }

    /**
     * <b>回流: the part of the pool the whitelist lets out, and only the anchor pushes it.</b>
     *
     * <p>What may leave is decided by {@link PeNyarFilter} against the pool's <em>current</em> amount of that type
     * ({@code pe$flowOutItem(live, poolAmount)}), so the retention margin of every material stays in the pool and the rest
     * of the group's stock is invisible to the main network. The push itself is a bare {@code injectItems}: no AE2 power is
     * spent, because the material was already the group's and this is not a request to the grid. Whatever the network
     * refuses stays in the pool - nothing is dropped. A member that is not the anchor keeps it all and retries when it
     * becomes one.</p>
     */
    private void pe$nyarReflowItem(PeNyarPool pool, IAEItemStack probe) {
        if (probe == null) return;
        final IAEItemStack live = pool.pe$items().findPrecise(probe);
        if (live == null || live.getStackSize() <= 0L) return;
        final PeNyarFilter filter = pool.pe$filter();
        if (filter == null) return;
        final long poolAmount = live.getStackSize();
        final long allow = Math.min(poolAmount, filter.pe$flowOutItem(live, poolAmount));
        if (allow <= 0L || pe$nyarAnchor(pe$nyarFreq) != this) return;
        final AENetworkProxy proxy = getProxy();
        final BaseActionSource source = pe$actionSource();
        if (proxy == null || !proxy.isActive() || source == null) return;
        try {
            if (PeNyarOperations.transfer(live, allow, proxy.getStorage().getItemInventory(), source) > 0L) {
                pe$nyarTouch();
            }
        } catch (GridAccessException ignored) {
            // The main network is out of reach: the material stays in the pool and the next product retries.
        }
    }

    /** The fluid counterpart of {@link #pe$nyarReflowItem}. */
    private void pe$nyarReflowFluid(PeNyarPool pool, IAEFluidStack probe) {
        if (probe == null) return;
        final IAEFluidStack live = pool.pe$fluids().findPrecise(probe);
        if (live == null || live.getStackSize() <= 0L) return;
        final PeNyarFilter filter = pool.pe$filter();
        if (filter == null) return;
        final long poolAmount = live.getStackSize();
        final long allow = Math.min(poolAmount, filter.pe$flowOutFluid(live, poolAmount));
        if (allow <= 0L || pe$nyarAnchor(pe$nyarFreq) != this) return;
        final AENetworkProxy proxy = getProxy();
        final BaseActionSource source = pe$actionSource();
        if (proxy == null || !proxy.isActive() || source == null) return;
        try {
            if (PeNyarOperations.transfer(live, allow, proxy.getStorage().getFluidInventory(), source) > 0L) {
                pe$nyarTouch();
            }
        } catch (GridAccessException ignored) {
            // Same as the item half: nothing leaves the pool on a failed push.
        }
    }

    /**
     * Whether {@code role} is one of the <b>detached</b> rows: a role whose host is not a GregTech machine at all (the
     * IC2 reactor trio, {@link HatchRole.Target#PRIVATE_IC2_REACTOR}, and the BloodMagic pair,
     * {@link HatchRole.Target#PRIVATE_BLOOD_ALTAR} and {@link HatchRole.Target#PRIVATE_RITUAL_STONE}). A detached row
     * <ul>
     * <li><b>never reaches a GT list</b> - its target is a private family, so {@code HatchRoles.pe$registerPort} falls
     * into its do-nothing default, {@code HatchRoles.pe$whitelistFor} skips it through {@code element() == null}, and
     * this block's own port map holds no entry for it;</li>
     * <li><b>does not need {@code HatchRoles.pe$attach}</b> to do anything, and that is the whole reason this method
     * exists: the structure check is the only writer of the two role masks, and a block standing on its own next to a
     * reactor is never part of a structure - its masks would stay zero forever. {@link #pe$seedDetachedRoles()} switches
     * the rows of {@link #pe$detachedSeedMask()} on without it, the phonon row excepted;</li>
     * <li><b>is switched by the same two operations as every other row.</b> {@code PE_OP_ENABLE} and
     * {@code PE_OP_DISABLE} ({@link #pe$applyFromGui}) work on this block's masks and on nothing else, so they need no
     * target family to exist - a detached row is refused by no branch there.</li>
     * </ul>
     */
    public final boolean pe$detached(HatchRole role) {
        if (role == null) return false;
        final HatchRole.Target target = role.target();
        return target == HatchRole.Target.PRIVATE_IC2_REACTOR || target == HatchRole.Target.PRIVATE_BLOOD_ALTAR
            || target == HatchRole.Target.PRIVATE_RITUAL_STONE;
    }

    /**
     * The detached rows of {@link #pe$supportedRoles()} that are <b>on by default</b>, as a mask - <b>none are, and the
     * answer is {@code 0} on every block of the line</b>.
     *
     * <p><b>Why the mask is empty on purpose.</b> A detached row takes over another block's host (an IC2 reactor, a
     * blood altar, a master ritual stone), so switching it on is a decision about a neighbour the player built and never
     * a default. The rows that used to watch for those hosts - {@link #pe$armStarRow} and {@link #pe$armAltarRow} - only
     * record that one was seen ({@link #NBT_STAR_ARMED}, {@link #NBT_ALTAR_ARMED}) and write no bit, so the panel switch
     * is the only way on. This method is the only place that answer is written down - {@link #pe$seedDetachedRoles()} and
     * {@link #pe$migrateRoles(boolean)} both seed through it, so a freshly placed block and a tag written before
     * {@link #NBT_DETACHED_SEED} existed get the same answer.</p>
     */
    private long[] pe$detachedSeedMask() {
        final long[] mask = HatchRole.newMask();
        for (HatchRole role : pe$supportedRoles()) {
            // 血魔法四行一个都不在这里开：它们的宿主是具体某种方块（祭坛 / 主仪式石），谁能开由 pe$armAltarRow 与
            // pe$armStarRow 按邻面判断，"已经开过一次"由 NBT_ALTAR_ARMED / NBT_STAR_ARMED 记着。若不排除，
            // 放在主仪式石下面的天界仓会连祭坛那一行一起点亮，反之亦然。
            // 反应堆三行（36/37/38）同样不种入：它们接管的是别的方块的反应堆，开不开必须由玩家明确表态。
            if (role.target() == HatchRole.Target.PRIVATE_IC2_REACTOR || pe$bloodRow(role)) continue;
            if (pe$detached(role)) HatchRole.set(mask, role);
        }
        return mask;
    }

    /**
     * Switches this block's <b>default-on</b> detached rows on and touches nothing else: <b>the "on by default" half of
     * {@link #pe$detached(HatchRole)}</b>, read through {@link #pe$detachedSeedMask()} - the IC2 reactor rows are placed
     * switched off and are the player's switch in the panel alone.
     *
     * <p>Called from two places, and it has to be both. The per-block constructor covers a block that was just placed -
     * {@code BlockMachines.onBlockPlacedBy} (:680-685) only sets the facing and never loads a tag, so no read point runs
     * for it and the masks would stay zero until the player found the switch in the panel. {@link #pe$migrateRoles(boolean)}
     * covers the other read point - a tag written before {@link #NBT_DETACHED_SEED} existed - and it is the same method,
     * so one rule holds for both.</p>
     *
     * <p><b>Active only, never registered.</b> A registered bit would raise {@link #pe$structureCheckNeeded} on a block
     * that has no structure to check, and it would put a bit into a mask whose whole meaning is "GT may find this role" -
     * for a row GT has no list for. The switch in the panel sets both, exactly as it does for every other row; only this
     * default is the narrow one.</p>
     */
    private void pe$seedDetachedRoles() {
        HatchRole.orInto(pe$activeRoles, pe$detachedSeedMask());
    }

    /**
     * Whether this block's roles may also serve the submodules of the controller it sits in, i.e. the switch the role
     * panel's "submodule" row shows. Read by {@code PeCelestialModules#pe$childAllowed} and by nothing else, which is what
     * keeps the rule at one place: local use of a role never asks this question.
     *
     * <p><b>A function gate, not a role gate.</b> It never touches {@link #pe$registeredRoles()} or
     * {@link #pe$activeRoles()}, never invalidates a port and never asks for a structure check, so switching it off leaves
     * the machine formed and this block's own role paid exactly as before - only a submodule's inherited lookup stops
     * finding this block.</p>
     */
    public final boolean pe$childInherit() {
        return pe$childInherit;
    }

    /**
     * Writes {@link #pe$childInherit()}; see there for what it does and does not touch.
     *
     * <p>It marks the tile dirty for the same reason every other stored value does - the next save has to carry it - and
     * it issues no tile update: the only reader on the client side is the role panel, which the server re-pushes with
     * {@link #PE_OP_CHILD_INHERIT} ({@code PEGTHatchNetwork.RoleHandler}), so the description packet keeps carrying exactly
     * the two masks it carried before.</p>
     */
    public final void pe$setChildInherit(boolean value) {
        if (pe$childInherit == value) return;
        pe$childInherit = value;
        markDirty();
    }
    /** {@link #pe$packChildPos}'s x and z half: 2^25, one bit more than the 30,000,000 a 1.7.10 world can hold. */
    private static final int PE_CHILD_POS_BOUND = 1 << 25;
    /** {@link #pe$packChildPos}'s x and z mask: the 26 bits those halves occupy. */
    private static final int PE_CHILD_POS_MASK = (1 << 26) - 1;
    /** {@link #pe$packChildPos}'s y half: 0..4095, i.e. what twelve bits hold, against the 0..255 a world has. */
    private static final int PE_CHILD_Y_MAX = 0xFFF;

    /**
     * Whether {@code child} is one of the submodules this block's roles are <b>not</b> inherited by - the second half of
     * the one gate {@code PeCelestialModules#pe$childAllowed} applies, and the reason a player can keep a controller's
     * chamber working for most modules while switching one of them off.
     *
     * <p><b>A submodule is identified by its controller block's coordinates</b>, read from its own base tile
     * ({@code MTEMultiBlockBase#getBaseMetaTileEntity()}, then {@code int getXCoord()}, {@code short getYCoord()} and
     * {@code int getZCoord()} of {@code IHasWorldObjectAndCoords}) - never by the object: object identity does not
     * survive a save, a restart or a chunk reload, a coordinate does. See {@link #NBT_CHILD_EXCLUDE} for why the
     * dimension is not part of that identity.</p>
     *
     * <p><b>What a lookup costs.</b> One array length test on a block that excludes nothing, which is every block that
     * never used this switch, and otherwise one binary search over at most {@link #PE_CHILD_EXCLUDE_MAX} packed keys:
     * no allocation, no NBT read, no world access and no iteration over the stored positions. A stored coordinate that
     * matches no current module is therefore inert - it is a compare that misses - and becomes live again by itself the
     * moment a module stands there again.</p>
     */
    public final boolean pe$childExcluded(MTEMultiBlockBase child) {
        final long[] keys = pe$childExcludeKeys;
        if (keys.length == 0 || child == null) return false;
        final IGregTechTileEntity base = child.getBaseMetaTileEntity();
        if (base == null) return false;
        return Arrays.binarySearch(keys, pe$packChildPos(base.getXCoord(), base.getYCoord(), base.getZCoord())) >= 0;
    }

    /**
     * Adds ({@code excluded}) or removes ({@code !excluded}) one submodule position; see {@link #pe$childExcluded} for
     * what a position means.
     *
     * <p><b>Refused, not clipped, in three cases</b>, and the recipe path never depends on which: a coordinate
     * {@link #pe$packChildPos} cannot hold exactly (storing it would store a <em>different</em> position), a position
     * already in the requested state, and - when adding - a list that already holds {@link #PE_CHILD_EXCLUDE_MAX}
     * positions. The panel reports the last case, and a refused click is corrected by the open packet the server
     * re-pushes afterwards, exactly as a refused role switch is.</p>
     *
     * <p>It marks the tile dirty for the same reason every other stored value does - the next save has to carry it - and
     * it issues no tile update: the only reader outside the recipe path is the role panel, which the server re-pushes
     * ({@code PEGTHatchNetwork.SubmoduleHandler}), so the description packet keeps carrying exactly the two masks it
     * carried before.</p>
     */
    public final void pe$setChildExcluded(int x, int y, int z, boolean excluded) {
        if (!pe$packableChildPos(x, y, z)) return;
        if (excluded ? !pe$addExcluded(x, y, z) : !pe$removeExcluded(pe$packChildPos(x, y, z))) return;
        markDirty();
    }

    /**
     * How many submodule positions this block excludes; the role panel prints it against
     * {@link #PE_CHILD_EXCLUDE_MAX} so the player sees why a click stopped taking effect.
     */
    public final int pe$childExcludeCount() {
        return pe$childExcludeKeys.length;
    }

    /**
     * The controller this block was last attached to, or {@code null} - the panel's only route to the submodule list,
     * since a client cannot resolve a controller and a block that was never attached has none to name.
     *
     * <p>Written by {@code HatchRoles.pe$attach}, the one event that runs on every structure check of every block and is
     * therefore the only place this mod learns which machine a block belongs to, and held weakly: the reference is to a
     * structure in the world, not something this block owns. A cleared reference answers {@code null}, which the panel
     * renders as "no connected submodules" and the enable gate reads as "nothing to inherit", because the gate asks this
     * accessor as well ({@link #pe$cosmicPowerReachable()}).</p>
     */
    public final MTEMultiBlockBase pe$host() {
        return pe$host == null ? null : pe$host.get();
    }

    /** Records {@link #pe$host()}; called from {@code HatchRoles.pe$attach} and from nowhere else. */
    public final void pe$setHost(MTEMultiBlockBase machine) {
        if (machine == null) return;
        if (pe$host != null && pe$host.get() == machine) return;
        pe$host = new WeakReference<>(machine);
    }

    /**
     * The packed key of one position in {@link #pe$childExcludeKeys}: {@code x} in the top 26 bits, {@code y} in the next
     * 12, {@code z} in the low 26.
     *
     * <p><b>Why these widths are exact and not a hash.</b> Two different positions may never share a key, or excluding
     * one submodule would silently exclude another as well. 26 signed bits hold -33,554,432..33,554,431, a margin over
     * the -30,000,000..30,000,000 a 1.7.10 world can hold, and 12 bits hold 0..4095 against the 0..255 a world has;
     * {@link #pe$packableChildPos} refuses everything outside those ranges, so the packing is injective for every
     * position this block stores.</p>
     */
    private static long pe$packChildPos(int x, int y, int z) {
        return ((long) x << 38) | ((long) (y & PE_CHILD_Y_MAX) << 26) | (z & PE_CHILD_POS_MASK);
    }

    /** Whether {@link #pe$packChildPos} holds this position exactly; see there for why that has to be asked. */
    private static boolean pe$packableChildPos(int x, int y, int z) {
        return x > -PE_CHILD_POS_BOUND && x < PE_CHILD_POS_BOUND && z > -PE_CHILD_POS_BOUND && z < PE_CHILD_POS_BOUND
            && y >= 0 && y <= PE_CHILD_Y_MAX;
    }

    /**
     * Stores one position at its key's slot in both arrays, keeping them parallel and the keys ascending - the one writer
     * of that invariant besides {@link #pe$removeExcluded}. {@code false} when the position is already stored (the caller
     * then has nothing to do) or the list is at {@link #PE_CHILD_EXCLUDE_MAX}.
     */
    private boolean pe$addExcluded(int x, int y, int z) {
        final long key = pe$packChildPos(x, y, z);
        final int at = Arrays.binarySearch(pe$childExcludeKeys, key);
        if (at >= 0 || pe$childExcludeKeys.length >= PE_CHILD_EXCLUDE_MAX) return false;
        final int count = pe$childExcludeKeys.length;
        final int slot = -at - 1;
        final long[] keys = new long[count + 1];
        final int[] positions = new int[(count + 1) * 3];
        System.arraycopy(pe$childExcludeKeys, 0, keys, 0, slot);
        System.arraycopy(pe$childExclude, 0, positions, 0, slot * 3);
        keys[slot] = key;
        positions[slot * 3] = x;
        positions[slot * 3 + 1] = y;
        positions[slot * 3 + 2] = z;
        System.arraycopy(pe$childExcludeKeys, slot, keys, slot + 1, count - slot);
        System.arraycopy(pe$childExclude, slot * 3, positions, (slot + 1) * 3, (count - slot) * 3);
        pe$childExcludeKeys = keys;
        pe$childExclude = positions;
        return true;
    }

    /** The other direction of {@link #pe$addExcluded}; {@code false} when the key is not stored. */
    private boolean pe$removeExcluded(long key) {
        final int at = Arrays.binarySearch(pe$childExcludeKeys, key);
        if (at < 0) return false;
        final int count = pe$childExcludeKeys.length;
        final long[] keys = new long[count - 1];
        final int[] positions = new int[(count - 1) * 3];
        System.arraycopy(pe$childExcludeKeys, 0, keys, 0, at);
        System.arraycopy(pe$childExclude, 0, positions, 0, at * 3);
        System.arraycopy(pe$childExcludeKeys, at + 1, keys, at, count - at - 1);
        System.arraycopy(pe$childExclude, (at + 1) * 3, positions, at * 3, (count - at - 1) * 3);
        pe$childExcludeKeys = keys;
        pe$childExclude = positions;
        return true;
    }

    /**
     * Reads {@link #NBT_CHILD_EXCLUDE} on the way in: at most {@link #PE_CHILD_EXCLUDE_MAX} positions, a trailing
     * partial triple dropped, an unrepresentable coordinate refused and duplicates collapsed, so a hand written or
     * truncated tag loads into a state this class's invariant still holds for instead of into a broken one.
     *
     * <p>Every stored position goes through {@link #pe$addExcluded}, i.e. the load path and the click path end in the
     * same statements - there is no second way to build the two arrays. A stored position that matches no module is
     * kept: it costs one compare per lookup and is live again the moment that module is part of the controller again.</p>
     */
    private void pe$loadChildExclude(int[] stored) {
        pe$childExclude = PE_NO_POSITIONS;
        pe$childExcludeKeys = PE_NO_KEYS;
        if (stored == null) return;
        final int usable = Math.min(stored.length - stored.length % 3, PE_CHILD_EXCLUDE_MAX * 3);
        for (int i = 0; i < usable; i += 3) {
            if (!pe$packableChildPos(stored[i], stored[i + 1], stored[i + 2])) continue;
            pe$addExcluded(stored[i], stored[i + 1], stored[i + 2]);
        }
    }

    /**
     * The rows of the role panel's submodule section: the controller's own live module list
     * ({@link PeCelestialModules#pe$panelModules}), each module with the name the panel prints, its coordinates and
     * whether this block inherits to it.
     *
     * <p><b>The list comes from the server and from the gate's own source.</b> A client cannot resolve a controller, and
     * a second list built for the panel would be a second answer to "which modules exist" that can disagree with the
     * one {@code PeCelestialModules} resolves through; so this reads the same accessor and is built once per open
     * packet, on the server thread that also forms the machine. A module without a base tile has no position to be
     * identified by and is left out - it cannot be named, inherited from, or excluded.</p>
     */
    private PEGTHatchNetwork.ModuleRow[] pe$moduleRows() {
        final MTEMultiBlockBase controller = pe$host();
        if (controller == null) return new PEGTHatchNetwork.ModuleRow[0];
        final List<MTEMultiBlockBase> modules = PeCelestialModules.pe$panelModules(controller);
        final List<PEGTHatchNetwork.ModuleRow> rows = new ArrayList<>(modules.size());
        for (MTEMultiBlockBase module : modules) {
            final IGregTechTileEntity base = module.getBaseMetaTileEntity();
            if (base == null) continue;
            rows.add(
                new PEGTHatchNetwork.ModuleRow(
                    pe$moduleName(module),
                    base.getXCoord(),
                    base.getYCoord(),
                    base.getZCoord(),
                    pe$childExcluded(module)));
        }
        return rows.toArray(new PEGTHatchNetwork.ModuleRow[0]);
    }

    /**
     * The name the panel prints for one module: what the block calls itself, or its class simple name when it has no
     * translation of its own.
     *
     * <p>{@code getLocalName()} is resolved on the server by GregTech's own language manager, so it is either words or -
     * when no line exists for the block - the key that lookup missed; {@code MetaTileEntity:192} builds that key as
     * {@code "gt.blockmachines." + mName + ".name"}, which is why a name still inside that namespace is exactly the
     * "nothing translated" case and the class name is what the panel shows instead. A name a subclass overrode with a
     * literal string passes through unchanged.</p>
     */
    private static String pe$moduleName(MTEMultiBlockBase module) {
        final String type = module.getClass()
            .getSimpleName();
        final String name = module.getLocalName();
        if (name == null || name.trim()
            .isEmpty() || name.startsWith(PE_MODULE_KEY_PREFIX)) return type;
        return name;
    }


    /**
     * Repairs both masks on the way in: clips them to {@link #pe$supportedRoles()}, and does nothing else.
     *
     * <p><b>Why a read point has to do this at all.</b> {@code registeredRoles} and {@code activeRoles} are <em>historical</em>
     * data - they record what the player switched on in the build that saved the tile - while {@link #pe$supportedRoles()} is
     * a declaration of the <em>current</em> build, and that declaration does change (this version drops
     * {@link HatchRole#PROBABILITY_COLLAPSE} from the pan-galactic hatch). A bit outside the supported set is not harmless
     * history: it stays in the mask, is saved back unchanged, keeps the block registered into a family its own structure may
     * no longer want, and would come back to life the day a later build supported the row again. Clipping here keeps the
     * invariant the rest of this class reads - both masks are always subsets of the supported set.</p>
     *
     * <p><b>Nothing is migrated any more, and the name is history.</b> An earlier build of this line carried a leftover row 20
     * ({@link HatchRole#PROBABILITY_COLLAPSE}) bit over to row 21 ({@link HatchRole#MULTIVERSE_COLLAPSE}) on the blocks that
     * traded one for the other. That build never shipped, so the branch was deleted rather than kept for saves nobody has, and
     * a row 20 bit on a block that does not declare the row is simply clipped away below - nothing turns it into row 21. The
     * red matter hatch still declares row 20 and does not declare row 21 at all
     * ({@code MTEHatchRedMatterUltimate.pe$supportedRoles()}), so its bit is inside its own supported set and that block loads
     * exactly as it was saved.</p>
     *
     * <p><b>Idempotent.</b> A mask already inside the supported set comes back untouched, so a second load (or a packet that
     * repeats what the server already repaired) writes nothing and logs nothing.</p>
     */
    private void pe$migrateRoles() {
        pe$migrateRoles(false);
    }

    /**
     * The same repair, with the one extra input the load path has and the packet path has not: whether this tag asks for
     * the detached rows' default.
     *
     * <p>{@code seedDetached} is the "on by default" half of {@link #pe$detached(HatchRole)} on the read side: it is
     * handed in by {@link #loadNBTData} as {@code !aNBT.hasKey(NBT_DETACHED_SEED)}, i.e. true for a tag written before
     * the IC2 reactor trio existed and false for one this build wrote - and a save this build wrote carries the player's
     * answer for those three rows, "all three off" included, which is why it must not be seeded again. What it seeds is
     * {@link #pe$detachedSeedMask()} - the very mask the constructor seeds through, so the phonon row is seeded from
     * neither path. The seeding runs <em>before</em> the clip below, so a bit outside this block's supported set is
     * dropped by the same rule as any other (it never is: the mask is built from that very set).</p>
     */
    private void pe$migrateRoles(boolean seedDetached) {
        final long[] registered = HatchRole.copyMask(pe$registeredRoles);
        final long[] active = HatchRole.copyMask(pe$activeRoles);
        if (seedDetached) HatchRole.orInto(active, pe$detachedSeedMask());
        // A bit this block does not declare cannot be honoured, so it does not survive the load.
        final long[] supported = HatchRole.newMask();
        for (HatchRole role : pe$supportedRoles()) HatchRole.set(supported, role);
        final long[] droppedRegistered = HatchRole.copyMask(registered);
        final long[] droppedActive = HatchRole.copyMask(active);
        HatchRole.andNotInto(droppedRegistered, supported);
        HatchRole.andNotInto(droppedActive, supported);
        HatchRole.andNotInto(registered, droppedRegistered);
        HatchRole.andNotInto(active, droppedActive);
        if (HatchRole.same(registered, pe$registeredRoles) && HatchRole.same(active, pe$activeRoles)) return;
        pe$registeredRoles = registered;
        pe$activeRoles = active;
        // The registration set decides what a host would find, so the player has to re-check the machine.
        pe$structureCheckNeeded = true;
        if (!HatchRole.isEmpty(droppedRegistered) || !HatchRole.isEmpty(droppedActive)) {
            PELogger.logInfo(
                "ProjectE hatch at " + pe$where() + " dropped role bits this block does not support: registered "
                    + HatchRole.pe$hex(droppedRegistered) + ", active " + HatchRole.pe$hex(droppedActive));
        }
    }

    // ---------------------------------------------------------------- roles 1 and 3 exclude each other

    /**
     * The role {@code role} cannot be active next to, or {@code null} for a role with no rival.
     *
     * <p><b>Why roles 1 and 3 in particular.</b> Both feed the same machine from the same block, but they answer the check
     * differently: role 1 hands the machine the pattern bus, role 3 a window of declarations. Two inventories that both claim
     * to be the machine's input make the recipe check read one of them and the other look like a second, contradictory
     * source - the machine then runs a recipe from whichever answered first while the player believes it is running from the
     * other. The fix is a rule, not a heuristic: at most one of the two is active on a block.</p>
     *
     * <p><b>Roles 30 and 31 are the second such pair</b> ({@link HatchRole#HOT_INGOT_ZERO_COOLING} and
     * {@link HatchRole#HOT_INGOT_HEAT_TRANSFER}), and it is the same rule read from the other end: both rewrite the hot
     * ingot the host produces, one into a cooled ingot and one into molten metal, so only one of them can describe what
     * leaves the block. Nothing else of the table has a rival: every other role may share a block with both of them.</p>
     *
     * <p>Static and side-effect free because the panel needs the same answer on the client, off its own copy of the two
     * masks (which is all the open packet carries).</p>
     */
    public static HatchRole pe$rival(HatchRole role) {
        if (role == HatchRole.DUAL_INPUT_ME) return HatchRole.PATTERN_INPUT;
        if (role == HatchRole.PATTERN_INPUT) return HatchRole.DUAL_INPUT_ME;
        // One product stack cannot leave the block as a cooled ingot and as molten metal at once, so the hot ingot pair is
        // exclusive in both directions - the same answer the two rows above give, for the same kind of reason.
        if (role == HatchRole.HOT_INGOT_ZERO_COOLING) return HatchRole.HOT_INGOT_HEAT_TRANSFER;
        if (role == HatchRole.HOT_INGOT_HEAT_TRANSFER) return HatchRole.HOT_INGOT_ZERO_COOLING;
        return null;
    }

    /** Whether switching {@code role} on would put it next to its rival that is already active. */
    public final boolean pe$blockedByRival(HatchRole role) {
        final HatchRole rival = pe$rival(role);
        return rival != null && pe$isOn(rival);
    }

    // ---------------------------------------------------------------- what this block can be

    /**
     * Which rows of {@link HatchRole} this block can fill at all. Declared per block class, not per tile: the three
     * blocks of the line differ exactly here (and in what their maintenance row stands for). Abstract on purpose - a
     * new block has to state its table, it cannot inherit "supports everything" or "supports nothing" by accident.
     *
     * <p>A role outside this set is hidden by the GUI and refused by {@link #pe$applyFromGui}, so a block can never be
     * registered into a hatch family its own structure would not accept.</p>
     */
    protected abstract Set<HatchRole> pe$supportedRoles();

    /** The supported set as the mask the open packet and the GUI work with; a {@code long[]}, like both other masks. */
    public final long[] pe$supportedRoleMask() {
        final long[] mask = HatchRole.newMask();
        for (HatchRole role : pe$supportedRoles()) HatchRole.set(mask, role);
        return mask;
    }

    public final boolean pe$supportsRole(HatchRole role) {
        return role != null && pe$supportedRoles()
            .contains(role);
    }

    /** Whether the host should be re-checked by the player; nothing here acts on it by itself. */
    public final boolean pe$structureCheckNeeded() {
        return pe$structureCheckNeeded;
    }

    /**
     * Stores a candidate pair of masks, and does nothing at all when the candidate equals the stored state.
     *
     * <p>The two arguments are copies the caller built with {@link HatchRole#copyMask}: they are stored as they are, so a
     * caller can never alias the block's own arrays, and {@code pe$mutate} never writes through a candidate it was handed.</p>
     */
    private void pe$mutate(long[] registered, long[] active) {
        if (HatchRole.same(registered, pe$registeredRoles) && HatchRole.same(active, pe$activeRoles)) return;
        // A change of the registration set changes what the host would find, so flag it for the player. Changing only
        // the active set does not: the block keeps its place and merely stops doing something.
        if (!HatchRole.same(registered, pe$registeredRoles)) pe$structureCheckNeeded = true;
        final boolean claimRoleChanged = HatchRole.has(registered, HatchRole.SECOND_SELF_STACK) != HatchRole
            .has(pe$registeredRoles, HatchRole.SECOND_SELF_STACK)
            || HatchRole.has(active, HatchRole.SECOND_SELF_STACK) != HatchRole.has(pe$activeRoles, HatchRole.SECOND_SELF_STACK);
        final boolean wasVisible = shouldDisplay();
        pe$registeredRoles = HatchRole.copyMask(registered);
        pe$activeRoles = HatchRole.copyMask(active);
        if (wasVisible != shouldDisplay()) pe$terminalPatternChanged();
        // A switch that went through answers the last refusal, and the packet below carries the cleared reason with it.
        pe$statusKey = "";
        // Roles 31 and 32 own no GT list, so a switch has to reach their claims here: DISABLE and RELEASE drop the claim,
        // ENABLE files it again, and the same call is what a retuned frequency needs. It runs before markDirty below for
        // no reason other than order - the claim is not saved.
        pe$syncQuantumBeam();
        markDirty();
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
        // issueTileUpdate is not the door the host listens on: it only sets a flag (CommonBaseMetaTileEntity.java:299-302)
        // that ends in markBlockForUpdate (BaseMetaTileEntity.java:367-369), never in onMachineBlockUpdate. A switch alone
        // therefore never makes a formed host look at itself again, and the port a newly opened role builds would sit
        // outside mInputBusses until some later check that may never come. That is why the switch requests one here.
        pe$causeHostUpdate(base);
        if (claimRoleChanged) {
            pe$secondSelfClaimRevision++;
            pe$markSecondSelfChanged();
        }
    }

    /**
     * Asks the surrounding multi-block to run its structure check again, so the port of a role that was switched on after
     * the host formed reaches the list the host reads.
     *
     * <p>Only the server acts. {@link GregTechAPI#causeMachineUpdate} answers false for a remote world by itself, and the
     * test here merely spares the crossing. The update travels by coordinate (GregTechAPI.java:278-284 ->
     * RunnableMachineUpdate.run():183-184 -> BaseMetaTileEntity.onMachineBlockUpdate():913-916 ->
     * MTEMultiBlockBase.onMachineBlockUpdate():476-478), so nothing here needs a reference from this block to the
     * controller it sits in.</p>
     */
    private void pe$causeHostUpdate(IGregTechTileEntity base) {
        if (base == null) return;
        final World world = base.getWorld();
        if (world == null || world.isRemote) return;
        try {
            GregTechAPI.causeMachineUpdate(world, base.getXCoord(), base.getYCoord(), base.getZCoord());
        } catch (Throwable t) {
            // The mask is already stored, so a GT chain that is not there must not reach the packet handler.
            PEDiagnostics.note("MTEHatchProjectEBase.pe$causeHostUpdate", t);
        }
    }

    /**
     * The GUI's four role actions. Validated by the packet handler; the sets are the only state written here.
     *
     * @return whether the block changed, so the caller can tell the player to re-form the machine
     */
    public final boolean pe$applyFromGui(EntityPlayer player, int index, byte op) {
        return pe$applyFromGui(player, index, op, 0);
    }

    /**
     * The same five actions, with the number {@link #PE_OP_COMPUTATION} carries: the signed step of role 16's parameter
     * ({@link #NBT_REQUIRED_COMPUTATION}), in the unit the client's buttons use (1000, or 10000 with Shift held). Every
     * other operation ignores {@code value}, which is why the three-argument overload above stays the one the role
     * switches use.
     *
     * <p><b>Why the server clamps instead of trusting the step.</b> A packet's number is client input like the row index
     * next to it: the range is enforced here ({@link #pe$clampComputation}), so a hand built message can move the value to
     * either end of it and no further. The role has to be registered as well - an unregistered row owns no slot, and a
     * number written there would be invisible in the panel and would come back with the next enable.</p>
     */
    public final boolean pe$applyFromGui(EntityPlayer player, int index, byte op, int value) {
        if (!GTHatchConfig.enabled()) return false;
        if (op == PE_OP_ENABLE_AVAILABLE) {
            final long[] registered = HatchRole.copyMask(pe$registeredRoles);
            final long[] active = HatchRole.copyMask(pe$activeRoles);
            for (HatchRole role : pe$supportedRoles()) {
                if (!role.implemented()) continue;
                // The table must not do what a single click is refused for: roles 1 and 3 exclude each other here too, and
                // the one the table reaches first keeps the slot. Both are named in the same set, so this is decided by
                // the set's order (an EnumSet is ordinal order), not by luck.
                final HatchRole rival = pe$rival(role);
                if (rival != null && HatchRole.has(active, rival)) continue;
                HatchRole.set(registered, role);
                HatchRole.set(active, role);
            }
            pe$mutate(registered, active);
            // 刚打开的这些角色现在就补建端口：独立方块没有结构检查来触发 pe$ports()，而第一次 tick 的补建只跑一遍，
            // 玩家之后才打开的角色否则要等下一次结构检查（可能永远没有）才会真的有罐。
            pe$ensurePorts();
            return true;
        }
        if (op == PE_OP_HARMONY_TIME || op == PE_OP_HARMONY_CHANCE) {
            if (HatchRole.byIndex(index) != HatchRole.BOUNDLESS_HARMONY
                || !pe$supportsRole(HatchRole.BOUNDLESS_HARMONY)
                || !pe$isRegistered(HatchRole.BOUNDLESS_HARMONY)) return false;
            if (op == PE_OP_HARMONY_TIME) pe$harmonyTime = (int) Math.max(1L,
                Math.min(Integer.MAX_VALUE, (long) pe$harmonyTime + value));
            else pe$harmonyChance = (int) Math.max(0L, Math.min(10000L, (long) pe$harmonyChance + value));
            markDirty();
            return true;
        }
        if (op == PE_OP_HARMONY_PARALLEL) {
            if (HatchRole.byIndex(index) != HatchRole.BOUNDLESS_HARMONY
                || !pe$supportsRole(HatchRole.BOUNDLESS_HARMONY)
                || !pe$isRegistered(HatchRole.BOUNDLESS_HARMONY)) return false;
            // An absolute value, and the client's text is client input like the row index next to it: the range is applied on
            // this side (PeAstralOverflow.clampParallel inside the setter), so a hand built message can move the ceiling to
            // either end of PE_HARMONY_PARALLEL_MIN..PE_HARMONY_PARALLEL_MAX and no further.
            return pe$setHarmonyParallel(value);
        }
        if (op == PE_OP_HARMONY_SPACETIME) {
            if (HatchRole.byIndex(index) != HatchRole.BOUNDLESS_HARMONY
                || !pe$supportsRole(HatchRole.BOUNDLESS_HARMONY)
                || !pe$isRegistered(HatchRole.BOUNDLESS_HARMONY)) return false;
            // The absolute state, refused when it changes nothing - the shape PE_OP_CHILD_INHERIT above has, and for its
            // reason: the panel prints the answer the block gave, so an operation that changes no answer is not one.
            return pe$setHarmonySpacetime(value != 0);
        }
        if (op == PE_OP_SPECTRAL_EXPONENT) {
            if (HatchRole.byIndex(index) != HatchRole.SPECTRAL_DECOMPOSITION
                || !pe$supportsRole(HatchRole.SPECTRAL_DECOMPOSITION)
                || !pe$isRegistered(HatchRole.SPECTRAL_DECOMPOSITION)) return false;
            // The number is an absolute value and the client's text is client input like the row index next to it: the grid
            // and the range are applied here (PeHatchArithmetic.snapExponent), so a hand built message can move the
            // exponent to either end of PE_SPECTRAL_EXPONENT_MIN..PE_SPECTRAL_EXPONENT_MAX and no further - and only ever
            // onto a legal grid value, which is what keeps "1.33" from becoming a 1330 the formula would then pay.
            final int next = PeHatchArithmetic.snapExponent(value);
            if (next == pe$spectralExponent) return false;
            pe$spectralExponent = next;
            markDirty();
            // The panel prints this number from the block, and the description packet is the only channel that carries it
            // there: PEGTHatchNetwork.RoleHandler re-pushes the open packet for the step operations alone, and the open
            // packet has no field for role 27. Issue the update here, exactly as pe$mutate does for the role masks.
            final IGregTechTileEntity base = getBaseMetaTileEntity();
            if (base != null && base.isServerSide()) base.issueTileUpdate();
            return true;
        }
        if (op == PE_OP_COMPUTATION) {
            final HatchRole client = HatchRole.byIndex(index);
            if (client != HatchRole.CLOUD_CLIENT) return false;
            if (!pe$supportsRole(client) || !pe$isRegistered(client)) return false;
            final long next = pe$clampComputation(pe$requiredComputation + value);
            if (next == pe$requiredComputation) return false;
            pe$requiredComputation = next;
            markDirty();
            // Both sets are unchanged, so no structure flag and no fresh structure check: the number only changes what the
            // next download asks for (MTEHatchProjectEBase#NBT_REQUIRED_COMPUTATION).
            return true;
        }
        if (op == PE_OP_CHILD_INHERIT) {
            // The absolute state, like the exponent above, and refused the same way when it changes nothing: the panel's
            // row is drawn from the answer the last open packet carried, and this operation is what changes that answer.
            final boolean next = value != 0;
            if (next == pe$childInherit) return false;
            pe$setChildInherit(next);
            return true;
        }
        if (op == PE_OP_SECOND_SELF) {
            if (!pe$secondSelfRow(index)) return false;
            // The payload is a direction, and it is client input like the row index: anything but one step is refused rather
            // than clamped into a step the player did not press.
            if (value != -1 && value != 1) return false;
            if (!pe$cycleSecondSelfMap(value, player)) return false;
            pe$markSecondSelfChanged();
            return true;
        }
        if (op == PE_OP_SPECTRAL_ORDER) {
            final HatchRole spectral = HatchRole.SPECTRAL_DECOMPOSITION;
            if (HatchRole.byIndex(index) != spectral || !pe$supportsRole(spectral) || !pe$isRegistered(spectral)) {
                return false;
            }
            // The absolute order, clamped here the way every writer of it is clamped: a hand built message can move it to
            // either end of PE_SPECTRAL_PARALLEL_FIRST..PE_SPECTRAL_AMPLIFY_FIRST and no further.
            final int next = pe$clampSpectralOrder(value);
            if (next == pe$spectralOrder) return false;
            pe$setSpectralOrder(next);
            return true;
        }
        if (op == PE_OP_ASTRAL_ARRAYS) {
            // The row is client input like the index, so the role is checked here too - and through the supported set
            // rather than the registered one, because the slot outlives the switch (see pe$moveAstral). Anything but
            // the two directions is refused instead of clamped: a hand built message must not be able to move half a
            // stack out of a slot whose click has no amount.
            if (HatchRole.byIndex(index) != HatchRole.CELESTIAL_DIVERGENCE) return false;
            if (value != 1 && value != -1) return false;
            return pe$moveAstral(player, value);
        }
        if (op == PE_OP_BIOSPHERE_ITEM) {
            // Role 61's slot, on the discipline of the one above: the row is client input and is re-resolved here, the
            // direction is refused rather than clamped, and the gate is the supported set - a switched off row keeps its
            // specimen and taking it back out has to stay possible (see pe$moveBiosphereItem).
            if (HatchRole.byIndex(index) != HatchRole.BIOSPHERE_RED || !pe$supportsRole(HatchRole.BIOSPHERE_RED)) {
                return false;
            }
            if (value != 1 && value != -1) return false;
            return pe$moveBiosphereItem(player, value);
        }
        if (op == PE_OP_HEAVEN_CULTURE) {
            // Role 62's four ghost slots, on the same rule plus one of their own: the payload carries both the slot and the
            // direction, so a value of zero - which names no slot - is refused before it can be read as "slot -1".
            if (HatchRole.byIndex(index) != HatchRole.HEAVEN_PLAN_PAN || !pe$supportsRole(HatchRole.HEAVEN_PLAN_PAN)) {
                return false;
            }
            if (value == 0) return false;
            return pe$moveCultureDish(player, Math.abs(value) - 1, value > 0 ? 1 : -1);
        }
        if (op == PE_OP_AIR_MODE) {
            // 角色 15 的气路三态（PLAN §0.0 覆盖 2）：value 是绝对状态，三个合法值以外一律拒绝而不是钳位——循环键
            // 的下一档是客户端算出来的，服务端只接受"要变成哪一档"这三个答案。
            if (HatchRole.byIndex(index) != HatchRole.AIR_INTAKE || !pe$supportsRole(HatchRole.AIR_INTAKE)) return false;
            // 门禁是支持集而不是注册集，规矩与角色 24/50 的槽相同：行关掉了，玩家也得能把模式切回来
            // （槽和开关都比这一行活得久，见 pe$moveAstral 的注释）。
            if (!PeAirIntakeRules.pe$validAirMode(value)) return false;
            return pe$setAirMode(value);
        }
        if (op == PE_OP_OPEN_GAS_CHAMBER) {
            // 角色 15 的集气仓页面：行号由客户端给出，但这里重新问一遍方块支持不支持；坐标、距离与方块本身都由
            // pe$openGasChamber 从这一侧重新解析，包里的数字没有一个被直接交给 openGui。
            if (HatchRole.byIndex(index) != HatchRole.AIR_INTAKE) return false;
            if (!pe$supportsRole(HatchRole.AIR_INTAKE)) return false;
            return pe$openGasChamber(player);
        }
        if (op == PE_OP_OPEN_OIL_FIELD) {
            // 角色 63 的地下油田页面：行号由客户端给出，这里重新问一遍方块支持不支持；方块、坐标与距离都由
            // pe$openOilFieldPage 从这一侧重新解析。
            if (HatchRole.byIndex(index) != HatchRole.OIL_FIELD_GUARD) return false;
            if (!pe$supportsRole(HatchRole.OIL_FIELD_GUARD)) return false;
            return pe$openOilFieldPage(player);
        }
        if (op == PE_OP_DAISY_FIELD) {
            // The same discipline as the slot above, and the same gate: the supported set rather than the registered one,
            // because a switched off field keeps its flowers and taking them back out has to stay possible (see
            // pe$moveDaisies). Anything but the two directions is refused instead of clamped - a hand built message must
            // not move half a field out of a count whose click has no amount.
            if (HatchRole.byIndex(index) != HatchRole.PURE_DAISY_FIELD) return false;
            if (value != 1 && value != -1) return false;
            return pe$moveDaisies(player, value);
        }
        if (op == PE_OP_VACUUM_DAYBLOOM || op == PE_OP_VACUUM_NIGHTSHADE) {
            // The same discipline as the two rows above, and the same gate: the supported set rather than the registered
            // one, because a chamber switched off keeps its flowers and taking them back out has to stay possible (see
            // pe$moveManaCount). Anything but the two directions is refused instead of clamped - a hand built message
            // must not move half a count whose click has no amount.
            if (HatchRole.byIndex(index) != HatchRole.MANA_VACUUM_DARK) return false;
            if (value != 1 && value != -1) return false;
            return op == PE_OP_VACUUM_DAYBLOOM ? pe$moveVacuumDaybloom(player, value)
                : pe$moveVacuumNightshade(player, value);
        }
        if (op == PE_OP_ENDOFLAME || op == PE_OP_DANDELIFEON || op == PE_OP_OVERGROWTH_SEED) {
            // Row 45's three rows, on the rule above: the role first, then the direction, then the move itself.
            if (HatchRole.byIndex(index) != HatchRole.ENDOFLAME_ARRAY_RED) return false;
            if (value != 1 && value != -1) return false;
            if (op == PE_OP_ENDOFLAME) return pe$moveEndoflame(player, value);
            if (op == PE_OP_DANDELIFEON) return pe$moveDandelifeon(player, value);
            return pe$moveOvergrowthSeed(player, value);
        }
        if (op == PE_OP_REACTOR_THRESHOLD || op == PE_OP_REACTOR_OVERCLOCK) {
            final HatchRole reactor = HatchRole.SELF_CONTROL_REACTOR;
            if (HatchRole.byIndex(index) != reactor || !pe$supportsRole(reactor)) return false;
            // Switched on, not registered: a detached row owns no GT slot, so it is never registered (see pe$detached).
            // A gate on pe$isRegistered would refuse both operations in every state the module can be in - and this is
            // the one place in this method where that difference has to be honoured.
            if (!pe$isOn(reactor)) return false;
            if (op == PE_OP_REACTOR_OVERCLOCK) return pe$setReactorOverclock(value != 0);
            // A step of zero is not a step: the row prints the block's number, so an operation that cannot move it is
            // refused rather than answered with a number that did not change.
            return value != 0 && pe$stepReactorThreshold(value);
        }
        if (op == PE_OP_PCB_INSTALL) {
            // The row index and the row's own number are client input like every other value here: both are re-resolved
            // on this side, and the transaction owns the range anyway (PePcbState#install).
            final HatchRole pcb = HatchRole.PCB_FACTORY;
            if (HatchRole.byIndex(index) != pcb || !pe$supportsRole(pcb) || !pe$isRegistered(pcb)) return false;
            final PePcbUpgrade upgrade = PePcbUpgrade.byIndex(value);
            if (upgrade == null) return false;
            final int granted = PePcbState.install(player, pe$pcbUpgrades, upgrade);
            if (granted < 0) {
                // Same channel as every other refusal: the panel is re-pushed and the reason is written after it,
                // because opening the panel drops the last one.
                pe$openRolePanel(player);
                pe$setStatus(
                    granted == PePcbState.PE_REFUSED_PREREQUISITE ? "pe.gt.hatch.gui.pcb_need_prerequisite"
                        : granted == PePcbState.PE_REFUSED_GRANTED ? "pe.gt.hatch.gui.pcb_already_granted"
                            : "pe.gt.hatch.gui.pcb_need_materials");
                return false;
            }
            pe$setPcbUpgrades(granted);
            // The price was paid out of the player's own inventory, so the copy the client keeps has to follow before the
            // panel is re-pushed - a row that still reads "materials missing" after a purchase would be a lie.
            if (player.inventoryContainer != null) player.inventoryContainer.detectAndSendChanges();
            // The grant changes what the host may skip, so the panel is re-pushed with the mask that answers it - the
            // open packet is this pane's only channel (PEGTHatchNetwork.requestOpen), and the machine re-checks its
            // structure on its own timer the moment this line has run.
            pe$openRolePanel(player);
            return true;
        }
        if (op == PE_OP_PCB_PARAM) {
            // The intent is client input like the row index beside it: both fields are re-resolved here (the index by
            // PePcbParams#pe$apply, which drops one it does not know) and the stored set only moves when the whole
            // candidate passes, so a refused write leaves all ten parameters where they were.
            final HatchRole pcb = HatchRole.PCB_FACTORY;
            if (HatchRole.byIndex(index) != pcb || !pe$supportsRole(pcb) || !pe$isRegistered(pcb)) return false;
            if (!pe$applyPcbParam(value)) return false;
            // The answer is the open packet, the rule PE_OP_PCB_INSTALL follows above: the pane is drawn from it, so the
            // value the block actually stored - clamped at a domain end, say - is the one the player then reads.
            pe$openRolePanel(player);
            return true;
        }
        if (op == PE_OP_PCB_PRESET) {
            // The column is client input like every other value here: the row is this block's own (see pe$applyPcbPreset),
            // and the whole set is built and checked before anything is stored.
            final HatchRole pcb = HatchRole.PCB_FACTORY;
            if (HatchRole.byIndex(index) != pcb || !pe$supportsRole(pcb) || !pe$isRegistered(pcb)) return false;
            final int outcome = pe$applyPcbPreset(value);
            if (outcome == PE_PRESET_REFUSED) return false;
            pe$openRolePanel(player);
            // The one answer the packet cannot carry as a number: the preset went into the block and nowhere else, because
            // no controller answered. Written after the re-push, which drops a stale reason by design.
            if (outcome == PE_PRESET_NO_HOST) pe$setStatus("pe.gt.hatch.gui.pcb_preset_no_host");
            return true;
        }
        if (op == PE_OP_PCB_CELESTIAL) {
            final HatchRole pcb = HatchRole.PCB_FACTORY;
            if (HatchRole.byIndex(index) != pcb || !pe$supportsRole(pcb) || !pe$isRegistered(pcb)) return false;
            // The mode is the celestial hatch's alone; the red matter block answers "no such operation" rather than
            // storing a bit whose host side it does not implement.
            if (!pe$celestialSupported()) return false;
            pe$setPcbCelestial(value != 0);
            pe$openRolePanel(player);
            return true;
        }
        final HatchRole role = HatchRole.byIndex(index);
        // The client only shows supported rows, but the packet is client input: an unsupported row is refused here too.
        if (!pe$supportsRole(role)) return false;
        switch (op) {
            case PE_OP_ENABLE:
                // Server side, before a single bit moves: a block never has roles 1 and 3 active at the same time. The
                // rival is deliberately left running - switching it off here would take the machine's patterns or its
                // stocking window away without the player asking for it, and the next check would run on the other input
                // without a word.
                if (pe$blockedByRival(role)) {
                    pe$refuseRival(player, role);
                    return false;
                }
                // Role 19 has no output dependency of its own: its products leave through whatever output destination the
                // block carries - the ME bus (role 4) where that row still exists, the wireless send bus (role 64) on the
                // dark matter block, or the host's own output rooms. The pair used to be locked in both directions, which
                // is exactly what the dark matter block cannot carry any more: it has no role 4 at all (W1, wave 25).
                // The same shape one step further: role 29 only adds the table it claims to the host's own recipe search,
                // so the EU of the batches that table yields is the host's to pay, and role 22 is the road to wireless
                // power. Enabled with no source of power the host has nothing to draw from - a role that looks broken
                // rather than one that is missing its dependency.
                if (role == HatchRole.SECOND_SELF_STACK && !pe$cosmicPowerReachable()) {
                    pe$refuseDependency(
                        player,
                        role,
                        HatchRole.COSMIC_ENERGY,
                        "pe.gt.hatch.gui.second_self_needs_cosmic");
                    return false;
                }
                final long[] enableRegistered = HatchRole.copyMask(pe$registeredRoles);
                final long[] enableActive = HatchRole.copyMask(pe$activeRoles);
                HatchRole.set(enableRegistered, role);
                HatchRole.set(enableActive, role);
                pe$mutate(enableRegistered, enableActive);
                // 同 ENABLE_AVAILABLE：独立方块的角色一打开就有端口（否则那一行只是掩码上"开着"）。
                pe$ensurePorts();
                return true;
            case PE_OP_DISABLE:
                // Switching off the power the host draws for a claimed table is the other half of the same dependency: the
                // batch in flight would stop on the next tick, which is a machine that breaks while the player watches it.
                if (role == HatchRole.COSMIC_ENERGY && pe$isOn(HatchRole.SECOND_SELF_STACK)) {
                    pe$refuseDependency(
                        player,
                        role,
                        HatchRole.SECOND_SELF_STACK,
                        "pe.gt.hatch.gui.cosmic_holds_second_self");
                    return false;
                }
                // Keep it registered: the slot stays ours, the structure must not collapse under the player.
                pe$returnStock(role);
                final long[] disableActive = HatchRole.copyMask(pe$activeRoles);
                HatchRole.clear(disableActive, role);
                pe$mutate(HatchRole.copyMask(pe$registeredRoles), disableActive);
                return true;
            case PE_OP_RELEASE:
                // Releasing the row has to be refused for the same reason as switching it off: both take the power away
                // from a host that is already running a claimed table.
                if (role == HatchRole.COSMIC_ENERGY && pe$isOn(HatchRole.SECOND_SELF_STACK)) {
                    pe$refuseDependency(
                        player,
                        role,
                        HatchRole.SECOND_SELF_STACK,
                        "pe.gt.hatch.gui.cosmic_holds_second_self");
                    return false;
                }
                pe$returnStock(role);
                final long[] releaseRegistered = HatchRole.copyMask(pe$registeredRoles);
                final long[] releaseActive = HatchRole.copyMask(pe$activeRoles);
                HatchRole.clear(releaseRegistered, role);
                HatchRole.clear(releaseActive, role);
                pe$mutate(releaseRegistered, releaseActive);
                // Set after the switch, because a switch that went through clears the last reason (pe$mutate).
                pe$setStatus("pe.gt.hatch.gui.released");
                return true;
            default:
                return false;
        }
    }

    /**
     * <b>Whether role 29 has a power source it can reach: this block's own row 22, the parent machine's, or - on the
     * godforge module family only - that family's own wireless account.</b> The local row answers first, so a block that
     * carries role 22 behaves as it always did, and only a block without it asks the controller, through the same
     * {@code PeBigParallel.moduleHost} lookup this method falls back to below.
     *
     * <p><b>Why two families need no energy hatch above them.</b> {@code MTEForgeOfGods} refuses to form with any energy
     * hatch at all ({@code MTEForgeOfGods.java:425-434}: {@code if (!mEnergyHatches.isEmpty()) return false;}), and
     * {@code PeBigParallel.containsEnergyPort} answers by asking the <em>parent machine's own</em> {@code mEnergyHatches}
     * ({@code PeBigParallel.java:209-211}), so inheritance has no source above a godforge module: that lookup can only
     * ever answer {@code null} there. This family therefore never needs one - its power is its own wireless account - so
     * the enable must not keep demanding a row 22 nothing here uses.
     * The gate is unchanged for every other host: each of those still has to reach a row 22, its own on this block or the
     * parent machine's, exactly as before.</p>
     *
     * <p><b>The second family is the space-elevator one, for a different reason.</b> Its controller <em>can</em> hold a row
     * 22, so inheritance has a source there - but the module pays from its own buffer either way
     * ({@code TileEntityModuleBase.java:187-203}), which is the module's own account, so a row 22 is a
     * payment upgrade on that family, not a prerequisite. It is matched on {@code TileEntityModuleBase} alone and not on
     * {@code TTMultiblockBase}: that is the only class it shares with every other TecTech machine, and widening on it would
     * have made this gate accept all of them.</p>
     *
     * <p>A block with no controller yet answers {@code false}, which is the pre-existing answer for a block whose own
     * row 22 is off: the enable is a switching rule, and a block that sits in no formed structure has no parent to
     * inherit from.</p>
     */
    private boolean pe$cosmicPowerReachable() {
        if (pe$isOn(HatchRole.COSMIC_ENERGY)) return true;
        final MTEMultiBlockBase host = pe$host();
        if (host == null) return false;
        if (PeBigParallel.moduleHost(host, HatchRole.COSMIC_ENERGY) != null) return true;
        // The space-elevator module family is the sibling of the godforge one, for the same kind of reason: its own
        // drainEnergyInput (TileEntityModuleBase.java:187-203) spends the module's own buffer, which is that module's
        // own account, so a COSMIC_ENERGY hatch is a power upgrade there - it moves that drain onto the wireless
        // ledger (PeGtTTCosmicEnergyMixin.java:49-50) - and never a prerequisite. Matched on this one class and not on
        // TTMultiblockBase, the only class it shares with every other TecTech machine: that test would have widened the
        // gate to all of them. The base is abstract, so the match is its modules, none of which is anything else.
        if (host instanceof gtnhintergalactic.tile.multi.elevatormodules.TileEntityModuleBase) return true;
        // The same family whose power needs no hatch at all: its own wireless account settles it, because a godforge
        // controller can never hold a COSMIC_ENERGY hatch (MTEForgeOfGods refuses to form with any energy hatch), so
        // inheritance has no source there. Same test on the same object: the host this method just read.
        return host instanceof MTEBaseModule;
    }

    /**
     * Notes why an enable was refused: the reason goes to the panel and one line goes to the log, and nothing is said in
     * chat - a refusal belongs where the player is looking ({@link #pe$setStatus(String)}).
     *
     * <p>The panel is re-pushed before the reason is written, because opening it drops the last one: what has to survive
     * is the word about this click. Re-pushing is the channel the panel already uses for an operation the server answers
     * with state ({@link #pe$openRolePanel}), so nothing new is introduced here.</p>
     *
     * <p><b>The reason key belongs to the pair, not to the channel.</b> {@code conflict_hint} spells out roles 1 and 3, so
     * it is only the truth for that pair; the hot ingot pair answers with its own body line, which already states the
     * exclusion. A reason that named two roles the player is not holding would send them to the wrong switch, which is worse
     * than the shorter sentence.</p>
     */
    private void pe$refuseRival(EntityPlayer player, HatchRole role) {
        final HatchRole rival = pe$rival(role);
        pe$openRolePanel(player);
        // The shared hint names roles 1 and 3, which is only the truth for that pair: the hot ingot pair answers with its
        // own body line, because a reason naming two other roles would point the player at the wrong switch.
        final String statusKey = role == HatchRole.HOT_INGOT_ZERO_COOLING
            ? "pe.gt.hatch.gui.hot_ingot_zero_cooling_body"
            : role == HatchRole.HOT_INGOT_HEAT_TRANSFER ? "pe.gt.hatch.gui.hot_ingot_heat_transfer_body"
                : "pe.gt.hatch.gui.conflict_hint";
        pe$setStatus(statusKey);
        pe$warnOnce(
            statusKey,
            "[PEHatch] refused to switch role " + (role == null ? -1 : role.ordinal())
                + " on at "
                + pe$where()
                + ": role "
                + (rival == null ? -1 : rival.ordinal())
                + " is active and the two cannot both apply in one block");
    }

    /**
     * Switching role 3 off (or releasing it) settles the exposure window and nothing else: that role never holds material,
     * so there is nothing to give back - only a consumption GregTech made before the switch was thrown still has to be paid
     * for ({@link MTEHatchStockingInputPort#pe$settlePending()}). The manual region (role 2) is deliberately not touched:
     * that material is the player's own and a switch must never void it - the same rule the fluid output port follows for
     * its cache.
     */
    /**
     * Notes why an operation was refused because of <b>another role's state</b>: role 29 needs role 22 running, and role 22
     * cannot be stopped while role 29 runs.
     *
     * <p><b>Role 19 is no longer such a pair.</b> Its three gates against role 4 (enable, disable and release) were removed
     * in wave 25: the dark matter block does not carry role 4 at all, and the products of a settled batch leave through
     * whichever output row the block does carry. What is left is the cosmic pair (roles 22 and 29), which is a real
     * dependency - role 29 adds a table whose EU the host pays.</p>
     *
     * <p>Same channel as {@link #pe$refuseRival} and for the same reason: the panel is re-pushed before the reason is
     * written, because the button the player pressed was drawn from the masks the open packet carried and this is exactly
     * the case where that copy and the block now disagree. The log line names both roles, so "why can I not switch this on"
     * stays answerable from a log; the player reads the reason on the panel.</p>
     */
    private void pe$refuseDependency(EntityPlayer player, HatchRole role, HatchRole required, String statusKey) {
        pe$openRolePanel(player);
        pe$setStatus(statusKey);
        pe$warnOnce(
            statusKey,
            "[PEHatch] refused role " + (role == null ? -1 : role.ordinal())
                + " at "
                + pe$where()
                + ": it depends on role "
                + (required == null ? -1 : required.ordinal())
                + " and that role's state does not allow it");
    }

    /**
     * Records why the last operation was refused and pushes it to the panel, see {@link #NBT_STATUS}.
     *
     * <p>The server never speaks: a refusal is answered where the player is already looking, and the panel is a screen
     * without a container, so this packet is the only channel the reason has. The empty string clears it, which the block
     * does after a switch that went through ({@link #pe$mutate}) and when the panel is opened
     * ({@link #pe$openRolePanel}) - a reason the player has already acted on must not outlive the click that caused it.</p>
     */
    public final void pe$setStatus(String key) {
        final String next = key == null ? "" : key;
        if (next.equals(pe$statusKey)) return;
        pe$statusKey = next;
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
    }

    /** The last refusal of this block as a language key, or the empty string while there is nothing to explain. */
    public final String pe$statusKey() {
        return pe$statusKey;
    }

    /** One log line per reason per block: a refusal repeats on every press, and the log is not a chat window. */
    private void pe$warnOnce(String key, String line) {
        if (pe$statusWarned == null) pe$statusWarned = new HashSet<>();
        if (!pe$statusWarned.add(key)) return;
        PELogger.logInfo(line);
    }

    private void pe$returnStock(HatchRole role) {
        if (role != HatchRole.DUAL_INPUT_ME) return;
        final MTEHatchStockingInputPort stocking = pe$stockingInputPortIfAny();
        if (stocking != null) stocking.pe$settlePending();
    }

    /** How many roles of this block have code behind them, i.e. what {@link #PE_OP_ENABLE_AVAILABLE} would switch on. */
    public final int pe$availableRoleCount() {
        int count = 0;
        for (HatchRole role : pe$supportedRoles()) {
            if (role.implemented()) count++;
        }
        return count;
    }

    private String pe$where() {
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        return base == null ? "unplaced" : base.getXCoord() + "/" + base.getYCoord() + "/" + base.getZCoord();
    }

    // ---------------------------------------------------------------- ports

    /** The port of every role that has one; the main tile itself is not in here. */
    public final Map<HatchRole, MetaTileEntity> pe$ports() {
        pe$ensurePorts();
        return pe$ports;
    }

    /** A read-only display snapshot of the material held locally by this chamber and its existing ports. */
    public final PeBatchOutputs pe$displayContents(boolean items) {
        final PeBatchOutputs contents = new PeBatchOutputs();
        if (items) {
            contents.add(getRealInventory(), null);
            contents.add(pe$heavenCultures, null);
            if (pe$itemCache != null) {
                for (IAEItemStack entry : pe$itemCache) {
                    contents.add(entry.getItemStack(), BigInteger.valueOf(entry.getStackSize()).add(pe$overflowOf(entry)));
                }
            }
        }
        for (MetaTileEntity port : pe$ports.values()) {
            if (port instanceof MTEHatchStockingInputPort stocking) {
                stocking.pe$collectRefunds(contents, items);
                continue;
            }
            if (items) {
                contents.add(port.getRealInventory(), null);
                if (port instanceof MTEHatchCatalystPort catalyst) catalyst.pe$collectOverflow(contents);
                if (port instanceof MTEHatchGaiaNightmarePort gaia) {
                    for (ItemStack stack : gaia.pe$pending()) contents.add(stack, BigInteger.valueOf(stack.stackSize));
                }
            }
            if (port instanceof MTEHatchPatternInputPort pattern) {
                pattern.pe$collectStoredInputs(contents, items);
            } else if (!items && port instanceof MTEHatchOutputMEPort output) {
                output.pe$collectStoredFluids(contents);
            } else if (!items && (port instanceof MTEHatchManualFluidInputPort
                || port instanceof MTEHatchWirelessSendHatchPort || port instanceof MTEHatchReservoirPort
                || port instanceof MTEHatchAirIntakePort)) {
                for (FluidTankInfo tank : port.getTankInfo(ForgeDirection.UNKNOWN)) {
                    final FluidStack fluid = tank == null ? null : tank.fluid;
                    if (fluid != null) contents.add(fluid, BigInteger.valueOf(fluid.amount));
                }
            }
        }
        pe$recovery.pe$copyChannelTo(contents, items);
        return contents;
    }

    // ---------------------------------------------------------------- role 1: the pattern input port

    /**
     * How many pattern slots this block's pattern input bus carries: <b>the block decides</b>, and every value runs the
     * same code path.
     *
     * <p>576 on the red matter hatch ({@link MTEHatchRedMatterUltimate#PE_PATTERN_COUNT}) and 1152 on the pan-galactic one
     * ({@link MTEHatchPanGalactic#PE_PATTERN_COUNT}); the 240 below is only the default for a block that overrides nothing,
     * and no block of the line does that any more - the dark matter hatch carries no pattern row at all since wave 25. The
     * value is not persisted and not synced: it is a property of the block class, so it cannot disagree with the inventory
     * that was allocated for it.</p>
     */
    protected int pe$patternCount() {
        return 240;
    }

    /**
     * <b>Whether this block's pattern input bus accepts fluid patterns</b>: {@code true} here, i.e. the behaviour every
     * block had before wave 25, and the hook the red matter hatch turns off (GT5u's {@code supportFluids=false}
     * {@code MTEHatchCraftingInputME} semantics - {@code pushPattern} refuses a pattern that carries a fluid stack).
     *
     * <p><b>Why it is a block question and not a role one.</b> The three blocks share one pattern port class, and the
     * difference between them is a property of the tier, exactly like {@link #pe$patternCount()}: the celestial hatch keeps
     * fluid patterns, the red matter one does not, and neither fact is persisted or synced. W2 wires the reader in
     * {@code MTEHatchPatternInputPort}; this method is the frozen contract it reads.</p>
     */
    protected boolean pe$patternFluids() {
        return true;
    }

    // ---------------------------------------------------------------- roles 2 and 3: the two input inventories

    /**
     * <b>How many manual item slots this block's role 2 carries.</b> The block decides: 121 / 16 / 16 for the dark matter,
     * the red matter and the pan-galactic hatch ({@link MTEHatchDarkMatterSuper#PE_MANUAL_SLOTS},
     * {@link MTEHatchRedMatterUltimate#PE_MANUAL_SLOTS}, {@link MTEHatchPanGalactic#PE_MANUAL_SLOTS}) - 121 is the 11x11
     * grid of the dark matter row, 16 the 4x4 the other two carry. Like {@link #pe$patternCount()} the value is not
     * persisted and not synced: it is a property of the block class, so it cannot disagree with the inventory allocated
     * for it.
     */
    protected int pe$manualSlots() {
        return 16;
    }

    /**
     * <b>默认 {@code false}：只有明确覆写为 {@code true} 的方块才从相邻容器主动吸入</b>（用户需求只点名暗物质仓
     * 「接受自动输入」；红物质仓与天界仓那条只规定了「仅提供 4x4 = 16 格空间」，没有这一条）。
     *
     * <p>与 {@link #pe$patternFluids()} 同形：这是方块类的属性，不是角色属性，不持久化也不同步，所以不可能和它所描述
     * 的方块不符。没覆写的方块连一次扫描都不做——{@link #pe$tickManualSuction} 在读角色、读 tick、读世界之前先问它。</p>
     */
    protected boolean pe$manualSuction() {
        return false;
    }

    /**
     * <b>How many fluid tanks this block's manual fluid input row carries</b> ({@link HatchRole#MANUAL_FLUID_INPUT}, row 65):
     * {@code 0} here, which means "this block carries no manual fluid input at all", and 25 on the dark matter hatch once W3
     * overrides it. Every tank is 12,800,000 mB (GT's own {@code MTEHatchInputHatch} tank size).
     *
     * <p>Like {@link #pe$manualSlots()} this is a property of the block class: not persisted, not synced, and therefore
     * unable to disagree with the inventory that was allocated for it. A block that answers 0 never builds the port, so the
     * row cannot exist without an inventory either.</p>
     */
    protected int pe$manualFluidSlots() {
        return 0;
    }

    /**
     * <b>How many slots <em>per channel</em> this block's role 3 carries:</b> 64 on the red matter hatch and 256 on the
     * pan-galactic one ({@link MTEHatchRedMatterUltimate#PE_STOCKING_SLOTS},
     * {@link MTEHatchPanGalactic#PE_STOCKING_SLOTS}). Those two blocks are the only carriers of role 3: wave 25 removed the
     * row from the dark matter hatch, whose scope shrank to an early-game block, so its former 16-slot tier no longer
     * exists and there is no third number any more. Items and fluids are two AE2 channels and two separate arrays, each
     * with its own numbering, so this number applies to both rather than being split in half - see
     * {@link MTEHatchStockingInputPort}'s class doc for the reasoning.
     */
    protected int pe$stockingSlots() {
        return 36;
    }

    /**
     * <b>How many pure daisies this block's white daisy field counts</b> ({@link HatchRole#PURE_DAISY_FIELD}): 60 on the
     * dark matter hatch, 3000 on the red matter one and 1 on the pan-galactic one
     * ({@link MTEHatchDarkMatterSuper#PE_DAISY_CAP}, {@link MTEHatchRedMatterUltimate#PE_DAISY_CAP},
     * {@link MTEHatchPanGalactic#PE_DAISY_CAP}). Like {@link #pe$patternCount()} the value is a property of the block class -
     * the port allocates its slots from a constant, so this number can only ever be read, never persisted.
     */
    protected int pe$daisyCap() {
        return 60;
    }

    /**
     * <b>How many machine slots role 51's violent moon hatch owns</b> ({@link MTEHatchViolentMoonPort}): 1 on the dark
     * matter hatch, 2 on the red matter one and 4 on the pan-galactic one
     * ({@link MTEHatchDarkMatterSuper#PE_VIOLENT_MOON_SLOTS}, {@link MTEHatchRedMatterUltimate#PE_VIOLENT_MOON_SLOTS},
     * {@link MTEHatchPanGalactic#PE_VIOLENT_MOON_SLOTS}). The number <em>is</em> the tier: {@code N} machines of this
     * block run {@code N} / {@code N*N} / {@code N^4} applications per push ({@link PeViolentMoon#pe$parallelFor}). Like
     * {@link #pe$patternCount()} it is a property of the block class, because the port allocates its slots from it.
     */
    protected int pe$violentMoonSlots() {
        return 1;
    }

    /**
     * <b>Which machine kinds role 51 accepts on this block</b>, as {@code PeBotaniaRecipes.PE_MACHINE_*} values: the petal
     * apothecary alone on the dark matter hatch, plus the elven gateway on the red matter one, plus the runic altar and the
     * terrasteel plate on the pan-galactic one
     * ({@link MTEHatchDarkMatterSuper#PE_VIOLENT_MOON_KINDS}, {@link MTEHatchRedMatterUltimate#PE_VIOLENT_MOON_KINDS},
     * {@link MTEHatchPanGalactic#PE_VIOLENT_MOON_KINDS}). An item of a kind this tier does not allow is refused by the
     * slot itself ({@link MTEHatchViolentMoonPort#setInventorySlotContents}), not by the push.
     */
    protected int[] pe$violentMoonKinds() {
        return new int[] { PeBotaniaRecipes.PE_MACHINE_PETAL_APOTHECARY };
    }

    /**
     * <b>Which of the two alchemy rows this block carries</b> ({@link MTEHatchAlchemyPatternPort}): row 47
     * ({@link HatchRole#SAGE_ALCHEMY_RED}) on the red matter block and row 48
     * ({@link HatchRole#SOLAR_TRANSMUTE_CELESTIAL}) on the celestial one, each overriding this. The row is what decides the
     * bill - {@link PeAlchemyChambers#pe$manaPerApplication(HatchRole, int)} pays on row 47 and never on row 48 - so the
     * port reads it back from its own {@code role()} rather than from an area count.
     */
    protected HatchRole pe$alchemyRole() {
        return HatchRole.SAGE_ALCHEMY_RED;
    }

    /**
     * <b>How many 3x9 pattern areas the alchemy chamber on this block lays out:</b> one on the red matter block (row 47
     * converts the plain infusion rows alone) and two on the celestial one (row 48: conversion then alchemy,
     * {@link PeAlchemyChambers#pe$rows(int)}). Like {@link #pe$violentMoonSlots()} a property of the block class, because
     * the port allocates its slots from it.
     */
    protected int pe$alchemyAreas() {
        return 1;
    }

    /**
     * <b>How many arcane workbench areas role 52 carries</b> ({@link MTEHatchThaumcraftArcanePort}): none on the base class,
     * one on the dark matter hatch, three on the red matter one and five on the pan-galactic one
     * ({@link MTEHatchDarkMatterSuper#PE_ARCANE_AREAS}, {@link MTEHatchRedMatterUltimate#PE_ARCANE_AREAS},
     * {@link MTEHatchPanGalactic#PE_ARCANE_AREAS}). Each area is two header slots - the workbench and the power item - plus
     * one 3x9 ghost pattern grid, so this number is also the inventory length {@code 29 * areas}. Like
     * {@link #pe$violentMoonSlots()} it is a property of the block class, because the port allocates its slots from it; a
     * block that answers {@code 0} carries no arcane area at all and never creates the port.
     */
    protected int pe$arcaneAreas() {
        return 0;
    }

    /**
     * <b>How many crucible areas role 53 carries</b> ({@link MTEHatchThaumcraftCruciblePort}): none on the base class and on
     * the dark matter hatch, one on the red matter one and three on the pan-galactic one
     * ({@link MTEHatchRedMatterUltimate#PE_CRUCIBLE_AREAS}, {@link MTEHatchPanGalactic#PE_CRUCIBLE_AREAS}). One crucible slot
     * plus one 3x9 ghost pattern grid per area, so this number is the inventory length {@code 28 * areas}. A block that
     * answers {@code 0} carries no crucible area and never creates the port.
     */
    protected int pe$crucibleAreas() {
        return 0;
    }

    /**
     * <b>What powers role 52's areas on this block:</b> {@code false} - a casting wand in the power slot, whose vis is
     * checked and paid ({@link PeThaumcraftLink#pe$wandCanPay}) - on the dark matter and the red matter hatch, and
     * {@code true} on the pan-galactic one, where the power slot takes a jarred node
     * ({@link PeThaumcraftLink#pe$isJarNode}) and vis is infinite: nothing is checked and nothing is paid. Like
     * {@link #pe$arcaneAreas()} it is a property of the block class, so it cannot disagree with the slot gate of the port
     * that reads it.
     */
    protected boolean pe$arcaneUsesNode() {
        return false;
    }

    /**
     * The role 1 port, created the first time it is asked for and then owned by this block for good.
     *
     * <p>Creation is lazy on purpose: the prototype MTE GT registers at startup never forms a multiblock, so it never
     * needs a 2482 or 7282 slot inventory. The port is created by the same call that registers it
     * ({@link #pe$ports()}, read by {@code HatchRoles.pe$attach}), by the NBT load when a tag exists, and by the AE2 half
     * - all of them after the player has switched the role on at least once.</p>
     */
    public final MTEHatchPatternInputPort pe$patternPort() {
        if (pe$patternPort == null) {
            pe$patternPort = new MTEHatchPatternInputPort(
                this,
                pe$patternCount(),
                Math.max(1, mTier),
                new String[] { "Pattern input for multiblocks", "Patterns: " + pe$patternCount(),
                    "Nine not consumed slots per pattern, 81 shared" });
            pe$attachPort(pe$patternPort);
        }
        return pe$patternPort;
    }

    /** The port when it already exists; never creates one. */
    public final MTEHatchPatternInputPort pe$patternPortIfAny() {
        return pe$patternPort;
    }

    /**
     * The role 2 port, created the first time it is asked for and then owned by this block for good - lazy for the same
     * reason as every port above: the prototype MTE GregTech registers at startup never forms a multiblock, so the slot
     * array of the highest tier of the line ({@link MTEHatchPanGalactic#PE_MANUAL_SLOTS}) must not be allocated before a
     * player has asked for it.
     *
     * <p>It is a real {@code MTEHatchInputBus} and it takes <b>both</b> input paths. The port itself goes into the
     * host's {@code mInputBusses} ({@code HatchRoles.pe$registerPortUnchecked}, case {@code MANUAL_INPUT_4X4}), so GT's
     * merged branch sees its slots next to every other input bus ({@code getStoredInputsForColor},
     * {@code MTEMultiBlockBase.java:1110-1116}). Next to it, this block is an {@code IDualInputHatch}, so
     * {@code addInputBusToMachineList} (:2076-2081) files the <em>block</em> under {@code mDualInputHatches} and
     * returns - and the port is one more member of {@link #inventories()}, which the dual loop
     * ({@code MTEMultiBlockBase.java:1040-1067}) tries on its own. Both paths, one attempt each.</p>
     */
    public final MTEHatchManualInputPort pe$manualInputPort() {
        if (pe$manualInputPort == null) {
            pe$manualInputPort = new MTEHatchManualInputPort(
                this,
                pe$manualSlots(),
                Math.max(1, mTier),
                new String[] { "Manual item input for multiblocks", "Slots: " + pe$manualSlots(),
                    "Right-click with a stack to load it by hand" });
            pe$attachPort(pe$manualInputPort);
        }
        return pe$manualInputPort;
    }

    /** The role 2 port when it already exists; never creates one. */
    public final MTEHatchManualInputPort pe$manualInputPortIfAny() {
        return pe$manualInputPort;
    }

    // ---------------------------------------------------------------- role 2's clock: active suction

    /**
     * <b>Role 2's clock: the block pulls material out of the containers it stands next to.</b> Called from
     * {@link #onPostTick}, in the same block of port calls as every other port of this line, because a port is never a
     * world tile and GregTech therefore never ticks it (#GT-11: the tile GregTech ticks is the block's own MTE). Once
     * every {@link #PE_MANUAL_SUCTION_PERIOD} ticks, and not at all on a block that does not answer
     * {@link #pe$manualSuction()} (everything but the dark matter hatch), nor while the role is switched off.
     *
     * <p><b>Why active suction, and not "accept a push".</b> Accepting a push the way a GT5u input bus does is
     * unreachable in this architecture: outside automation can only see the <em>block</em>, the manual region lives in a
     * port that is not a world tile, and filing that port in {@code mInputBusses} would either double-read the region
     * ({@link MTEHatchManualInputPort}'s class doc) or, by widening the block's own {@code getSizeInventory()}, destroy the
     * arithmetic GregTech uses to decide how much output room a recipe has
     * ({@code MTEMultiBlockBase.getItemOutputSlots}). So the block does the pulling itself. The user's own decision.</p>
     *
     * <p><b>This does take items a neighbour may still have wanted.</b> There is no item filter, no per-item permission
     * and no "only if it is a chest": anything a neighbour is willing to hand out through the vanilla extraction contract
     * becomes material in this region. That is the accepted cost of the semantic - a suction hatch is a neighbour's
     * problem to route around - and it is written down here so nobody later reads it as a bug and "fixes" it.</p>
     *
     * <p><b>What it does respect.</b> {@code ISidedInventory.canExtractItem} with the side the neighbour sees this block
     * from. A machine that answers "that is my input slot, not my output" is not robbed, and a GT hatch answers that
     * question for its own slots. An inventory that does not implement {@code ISidedInventory} has no such veto - exactly
     * like a vanilla chest next to a pipe.</p>
     *
     * <p><b>Why the neighbour's inventory is read through its tile.</b> A GregTech machine's world {@code TileEntity} is
     * its {@code BaseMetaTileEntity}, and that class implements {@code IInventory} itself, delegating every slot method to
     * {@code mMetaTileEntity} ({@code BaseMetaTileEntity.java:818-828}) - so the plain {@code instanceof IInventory} test
     * already reaches a GT hatch, a GT machine or an AE2 interface, and no special case is needed for the GT base tile.
     * The {@code IGregTechTileEntity} branch behind it is the belt for the one case where that delegation cannot answer:
     * a base tile whose MTE data is not loaded yet ({@code canAccessData() == false} makes its {@code getSizeInventory()}
     * answer 0), where the MTE itself still has usable slots - every MTE is an {@code ISidedInventory}
     * ({@code IMetaTileEntity extends ISidedInventory}, :45).</p>
     */
    private void pe$tickManualSuction(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        // Only a block that answers pe$manualSuction() pulls at all, and this build answers true on the dark matter hatch
        // alone. Asked before the role, the tick and the world, so a block that does not pull never looks at a neighbour:
        // "off" costs one virtual call and nothing else - not even a blockExists().
        if (!pe$manualSuction()) return;
        // A block with no row 2 inventory has nothing to fill, and a switched-off role must not cost even the scan.
        if (pe$manualSlots() <= 0) return;
        if (!pe$roleEnabled(HatchRole.MANUAL_INPUT_4X4)) return;
        if (aTick % PE_MANUAL_SUCTION_PERIOD != 0) return;
        final MTEHatchManualInputPort manual = pe$manualInputPortIfAny();
        if (manual == null || !manual.functional()) return;
        final World world = aBaseMetaTileEntity.getWorld();
        if (world == null) return;
        final int x = aBaseMetaTileEntity.getXCoord();
        final int y = aBaseMetaTileEntity.getYCoord();
        final int z = aBaseMetaTileEntity.getZCoord();
        // VALID_DIRECTIONS is the six real faces. ForgeDirection.values() would also hand out UNKNOWN - offset 0,0,0, i.e.
        // this very block - which is the one "neighbour" that must never be a source; the identity test below is the
        // second belt for any caller that ever hands in a wider array.
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if (side == ForgeDirection.UNKNOWN) continue;
            final int nx = x + side.offsetX;
            final int ny = y + side.offsetY;
            final int nz = z + side.offsetZ;
            // blockExists before getTileEntity, like every other six-neighbour walk here (pe$altarAround :10838): asking
            // what is next to the block must not load a chunk.
            if (!world.blockExists(nx, ny, nz)) continue;
            final TileEntity tile = world.getTileEntity(nx, ny, nz);
            if (tile == null || tile == aBaseMetaTileEntity) continue;
            final IInventory source = pe$inventoryOf(tile);
            // Never out of role 2's own inventory: a neighbour that hands this region back to itself would let the block
            // move its own stacks in a circle.
            if (source == null || source == manual) continue;
            pe$suckFrom(manual, source, side);
        }
    }

    /**
     * The item container behind a neighbour's {@link TileEntity}, or {@code null} when that neighbour is not one. Both
     * routes are needed and neither is a guess - see {@link #pe$tickManualSuction} for the evidence behind them.
     *
     * <p>The size test is the same one GregTech's own item pipe makes of a foreign tile
     * ({@code MTEItemPipe.java:276-277}), and it is what makes the second route reachable at all: a base tile whose data
     * is not loaded answers 0, so the MTE behind it gets the question instead. A neighbour that answers 0 through both
     * routes is simply not a container, which is why the caller needs no separate "is it a container" test.</p>
     */
    private static IInventory pe$inventoryOf(TileEntity tile) {
        if (tile instanceof IInventory) {
            final IInventory direct = (IInventory) tile;
            if (direct.getSizeInventory() > 0) return direct;
        }
        if (tile instanceof IGregTechTileEntity) {
            // Kept as Object on purpose: the MTE's own type is not named anywhere in this class otherwise, and the only
            // question asked of it is the one every MTE answers (IMetaTileEntity extends ISidedInventory).
            final Object mte = ((IGregTechTileEntity) tile).getMetaTileEntity();
            if (mte instanceof IInventory && ((IInventory) mte).getSizeInventory() > 0) return (IInventory) mte;
        }
        return null;
    }

    /**
     * One face's share of {@link #pe$tickManualSuction}: walks that container's slots and moves at most
     * {@link #PE_MANUAL_SUCTION_PER_FACE} stacks out of it.
     *
     * <p>Stops at the first slot that yields nothing, because the region fills from its first free slot onwards: a refusal
     * means the rest of the walk would ask the same question of the same full region, and this keeps a full region from
     * costing a whole walk of the neighbour on every scan.</p>
     *
     * @param side the face this block sees the container on, so the container is asked about the opposite one
     */
    private void pe$suckFrom(MTEHatchManualInputPort manual, IInventory source, ForgeDirection side) {
        final int size = source.getSizeInventory();
        if (size <= 0) return;
        final ForgeDirection from = side.getOpposite();
        int stacks = 0;
        for (int i = 0; i < size && stacks < PE_MANUAL_SUCTION_PER_FACE; i++) {
            final ItemStack stack = source.getStackInSlot(i);
            if (stack == null || stack.stackSize <= 0) continue;
            // The container's own veto on the side it sees this block from: "my input slot, not my output". The side is
            // the vanilla int one (ForgeDirection's ordinal is the same 0..5 numbering the IInventory contract uses).
            if (source instanceof ISidedInventory
                && !((ISidedInventory) source).canExtractItem(i, stack, from.ordinal())) continue;
            if (manual.pe$suck(source, i, stack.stackSize) <= 0) return;
            stacks++;
        }
    }
    /**
     * The role 65 port, created the first time it is asked for and then owned by this block for good - lazy for the same
     * reason as every port above: the prototype MTE GregTech registers at startup never forms a multiblock, so 25 tanks
     * must not be allocated before a player has asked for them.
     *
     * <p>It is a real {@code MTEHatchMultiInput} and it <b>does</b> land in the host's {@code mInputHatches}: that is the
     * one list the recipe check reads fluids from ({@code MTEMultiBlockBase.getStoredFluidsForColor} :1700-1725), and this
     * block's single parent slot is already taken by {@code MTEHatchOutputBus}. The write is done by
     * {@code HatchRoles.pe$registerPortUnchecked}'s existing {@code INPUT_HATCH} branch
     * ({@code HatchRoles.java:394-398}: {@code port instanceof MTEHatchInput} - {@code MTEHatchMultiInput} is one), which
     * the role's own {@link HatchRole.Target#INPUT_HATCH} selects. No change to that class is needed for this row.</p>
     *
     * <p><b>{@code null} on a block whose row is 0 wide.</b> {@link #pe$manualFluidSlots()} is 0 on the red matter and the
     * pan-galactic hatch, and a port with zero tanks would still be a hatch the host could file into its lists - so it is
     * not built at all. Every caller has to answer for the null.</p>
     */
    public final MTEHatchManualFluidInputPort pe$manualFluidInputPort() {
        if (pe$manualFluidSlots() <= 0) return null;
        if (pe$manualFluidInputPort == null) {
            pe$manualFluidInputPort = new MTEHatchManualFluidInputPort(
                this,
                pe$manualFluidSlots(),
                Math.max(1, mTier),
                new String[] { "Manual fluid input for multiblocks", "Tanks: " + pe$manualFluidSlots(),
                    "Capacity: " + MTEHatchManualFluidInputPort.PE_TANK_CAPACITY + " L each" });
            pe$attachPort(pe$manualFluidInputPort);
        }
        return pe$manualFluidInputPort;
    }

    /** The role 65 port when it already exists; never creates one. */
    public final MTEHatchManualFluidInputPort pe$manualFluidInputPortIfAny() {
        return pe$manualFluidInputPort;
    }

    /**
     * The role 41 port, created the first time it is asked for and then owned by this block for good - lazy for the same
     * reason as every port above: the prototype MTE GregTech registers at startup never forms a multiblock and must not
     * allocate 64 slots for a role nobody has switched on.
     *
     * <p>It is a real {@code MTEHatchInputBus}, but the role is detached ({@link #pe$detached}): the port never enters
     * {@code mInputBusses}, no structure check ever collects it and {@code HatchRoles.pe$registerPort} has no case for its
     * target. {@link #pe$attachPort} only hands it this block's tile view and files it in this block's own port map, which
     * is what lets the bridge find it again.</p>
     */
    public final MTEHatchBloodInputPort pe$bloodInputPort() {
        if (pe$bloodInputPort == null) {
            pe$bloodInputPort = new MTEHatchBloodInputPort(
                this,
                PE_BLOOD_INPUT_SLOTS,
                Math.max(1, mTier),
                new String[] { "Blood altar item input", "Slots: " + PE_BLOOD_INPUT_SLOTS,
                    "Read by the altar this block stands next to" });
            pe$attachPort(pe$bloodInputPort);
        }
        return pe$bloodInputPort;
    }

    /** The role 41 port when it already exists; never creates one. */
    public final MTEHatchBloodInputPort pe$bloodInputPortIfAny() {
        return pe$bloodInputPort;
    }

    /** The role 42 port, created the same lazy way and owned by this block for good. */
    public final MTEHatchBloodPatternPort pe$bloodPatternPort() {
        if (pe$bloodPatternPort == null) {
            pe$bloodPatternPort = new MTEHatchBloodPatternPort(
                this,
                PE_BLOOD_PATTERN_SLOTS,
                Math.max(1, mTier),
                new String[] { "Blood altar pattern input", "Patterns: " + PE_BLOOD_PATTERN_SLOTS,
                    "Nine not consumed slots per pattern, 81 shared" });
            pe$attachPort(pe$bloodPatternPort);
        }
        return pe$bloodPatternPort;
    }

    /** The role 42 port when it already exists; never creates one. */
    public final MTEHatchBloodPatternPort pe$bloodPatternPortIfAny() {
        return pe$bloodPatternPort;
    }

    /**
     * <b>The star crushing offering bus</b>, created the first time it is asked for and then owned by this block for
     * good - lazy on the same rule as every port above, and that laziness also covers the load path, where a saved
     * {@link #NBT_STAR_INPUT} tag proves the port existed and recreates it even if the row was switched off afterwards.
     *
     * <p>Detached like the two BloodMagic ports ({@link #pe$detached}): its host is a ritual master stone and not a GT
     * machine, so it never enters a GT list, no structure check collects it and {@link #pe$attachPort} only files it in
     * this block's own port map - which is exactly how {@code PeStarCrushingBlood#pe$busPass} finds it again.</p>
     */
    public final MTEHatchStarInputPort pe$starInputPort() {
        if (pe$starInputPort == null) {
            pe$starInputPort = new MTEHatchStarInputPort(
                this,
                PE_STAR_INPUT_SLOTS,
                Math.max(1, mTier),
                new String[] { "Star crushing offerings", "Slots: " + PE_STAR_INPUT_SLOTS,
                    "Consumed by the falling tower ritual this block serves" });
            pe$attachPort(pe$starInputPort);
        }
        return pe$starInputPort;
    }

    /** The star crushing offering bus when it already exists; never creates one, so a client read allocates nothing. */
    public final MTEHatchStarInputPort pe$starInputPortIfAny() {
        return pe$starInputPort;
    }

    /** The size of this block's white daisy field: how many pure daisies it holds right now, clamped to the cap. */
    public final int pe$daisies() {
        return Math.max(0, Math.min(pe$daisies, pe$daisyCap()));
    }

    /**
     * <b>Role 50's slot: moves pure daisies between the player's hand and this block's field.</b> {@code direction > 0} takes
     * as much of the held stack in as fits under {@link #pe$daisyCap()}, leaving the rest in the hand, and
     * {@code direction < 0} hands the whole count back through the inventory, dropped on the ground only where it does not
     * fit. Answers whether anything moved.
     *
     * <p><b>Flowers are a number, not an inventory.</b> A pure daisy carries no per-stack variation - its whole identity is
     * the NBT {@code type} {@code "puredaisy"} - so "how many are in the field" <i>is</i> the slot's whole content and it is
     * kept as one int ({@link #NBT_DAISY_COUNT}) rather than as a stack this class would have to rebuild on every read. That
     * is the rule role 24's slot follows ({@link #pe$moveAstral(EntityPlayer, int)}), and it is also why the rule is not an
     * {@code isItemValidForSlot} of some flower bus: this block's inventory surface is the ME output bus GregTech walks.</p>
     *
     * <p><b>The materials are a real hatch.</b> What the field converts is real material and lives in
     * {@link #pe$daisyMaterialPort()}'s slots, never here: this method only counts flowers. A switched off row keeps its
     * count - registration is not asked, exactly as role 24 keeps its arrays while its row is off.</p>
     */
    public final boolean pe$moveDaisies(EntityPlayer player, int direction) {
        if (player == null || direction == 0 || !pe$supportsRole(HatchRole.PURE_DAISY_FIELD)) return false;
        final int cap = pe$daisyCap();
        if (direction > 0) {
            final ItemStack held = player.inventory.getCurrentItem();
            if (!MTEHatchDaisyFieldPort.pe$isPureDaisy(held)) return false;
            final int room = cap - pe$daisies();
            if (room <= 0) return false;
            final int moved = Math.min(room, held.stackSize);
            player.inventory.decrStackSize(player.inventory.currentItem, moved);
            pe$daisies = pe$daisies() + moved;
        } else {
            final int held = pe$daisies();
            if (held <= 0) return false;
            pe$daisies = 0;
            // 一件一件地交回手上：一件白雏菊最多叠 64，3000 朵要分 47 次才拿得完。
            int left = held;
            while (left > 0) {
                final ItemStack back = MTEHatchDaisyFieldPort.pe$pureDaisyStack(left);
                if (back == null) {
                    // 认不出这件物品（Botania 缺席）：一朵也不动，计数原样留着。
                    pe$daisies = held;
                    return false;
                }
                left -= back.stackSize;
                if (!player.inventory.addItemStackToInventory(back)) player.dropPlayerItemWithRandomChoice(back, false);
            }
        }
        markDirty();
        // The panel prints the count and the rate off this tile, and the open packet carries no field for either: the
        // description packet is that channel, exactly as it is for role 27's exponent.
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
        return true;
    }

    /**
     * {@link HatchRole#PURE_DAISY_FIELD}'s <b>material port</b>, created the first time it is asked for and then owned by this
     * block for good - lazy on the same rule as every port above, and that laziness also covers the load path, where a saved
     * {@link #NBT_DAISY_MATERIALS} tag recreates the port even if the row was switched off afterwards.
     *
     * <p>Detached like the BloodMagic ports ({@link #pe$detached}): target {@link HatchRole.Target#PRIVATE_BOTANIA} is a
     * private family, so the port never enters a GT hatch list, no structure check collects it and {@link #pe$attachPort}
     * only hands it this block's tile view and the block's port map - which is why the block keeps the port in its own field
     * for the tick and the save.</p>
     */
    public final MTEHatchDaisyFieldPort pe$daisyMaterialPort() {
        if (pe$daisyMaterialPort == null) {
            pe$daisyMaterialPort = new MTEHatchDaisyFieldPort(
                this,
                PE_DAISY_MATERIAL_SLOTS,
                Math.max(1, mTier),
                new String[] { "Pure daisy field: materials", "Slots: " + PE_DAISY_MATERIAL_SLOTS,
                    "Consumed only after the product reached the ME output" });
            pe$attachPort(pe$daisyMaterialPort);
        }
        return pe$daisyMaterialPort;
    }

    /** The material port when it already exists; never creates one. */
    public final MTEHatchDaisyFieldPort pe$daisyMaterialPortIfAny() {
        return pe$daisyMaterialPort;
    }

    /**
     * {@link HatchRole#BEE_EDEN_RED}'s <b>nest</b> - the ten slots, the six tabs and the three-row population behind them -
     * created the first time it is asked for and then owned by this block for good, lazy on the same rule as every port
     * above; that laziness also covers the load path, where a saved {@link #NBT_BEE_EDEN_PORT} tag recreates the port even
     * if the row was switched off afterwards.
     *
     * <p>Detached like the Botania ports ({@link #pe$detached} is not what makes it so - target
     * {@link HatchRole.Target#PRIVATE_BEE_WORLD} has no host at all): the port never enters a GT hatch list, no structure
     * check collects it and {@link #pe$attachPort} only hands it this block's tile view and the block's port map - which is
     * why the block keeps the port in its own field for the tick and the save.</p>
     */
    public final MTEHatchEdenPort pe$edenPort() {
        if (pe$edenPort == null) {
            pe$edenPort = new MTEHatchEdenPort(
                this,
                Math.max(1, mTier),
                new String[] { "Eden - Humming Swarm: bees",
                    "Slots 0-1: gene carriers, 2-3: breeding pair, 4: output, 5: mutation block",
                    "Slots 6-7: swarm column, 8-9: kill column (a pair)" });
            pe$attachPort(pe$edenPort);
        }
        return pe$edenPort;
    }

    /** The Eden nest when it already exists; never creates one. */
    public final MTEHatchEdenPort pe$edenPortIfAny() {
        return pe$edenPort;
    }

    /**
     * {@link HatchRole#BEE_PARADISE_PAN}'s <b>nest</b> - the same panel on nine slots, with no mutation block slot - created
     * the first time it is asked for and then owned by this block for good, for the reason
     * {@link #pe$edenPort()} records; a saved {@link #NBT_BEE_PARADISE_PAN} tag recreates it the same way.
     */
    public final MTEHatchParadisePort pe$paradisePort() {
        if (pe$paradisePort == null) {
            pe$paradisePort = new MTEHatchParadisePort(
                this,
                Math.max(1, mTier),
                new String[] { "Paradise - Humming Echo: bees",
                    "Slots 0-1: gene carriers, 2-3: breeding pair, 4: output",
                    "Slots 5-6: swarm column, 7-8: kill column (a single bee)" });
            pe$attachPort(pe$paradisePort);
        }
        return pe$paradisePort;
    }

    /** The Paradise nest when it already exists; never creates one. */
    public final MTEHatchParadisePort pe$paradisePortIfAny() {
        return pe$paradisePort;
    }

    /** Whichever of the two nests this block already holds, or {@code null}; never creates one. */
    public final MTEHatchBeePort pe$beePortIfAny() {
        if (pe$edenPort != null) return pe$edenPort;
        return pe$paradisePort;
    }

    /**
     * {@link HatchRole#GAIA_NIGHTMARE}'s <b>port</b> - the one red matter katar of slot 0 and the nine input slots of row 49 -
     * created the first time it is asked for and then owned by this block for good, lazy on the same rule as every port
     * above; that laziness also covers the load path, where a saved {@link #NBT_GAIA_INVENTORY} or
     * {@link MTEHatchGaiaNightmarePort#NBT_PENDING} tag recreates the port even if the row was switched off afterwards.
     *
     * <p>No GT list: target {@link HatchRole.Target#PRIVATE_BOTANIA} has no {@code HatchElement} and
     * {@code HatchRoles.pe$registerPort} has no case for it, so the port never enters {@code mInputBusses}, no structure
     * check collects it and {@link #pe$attachPort} only hands it this block's tile view and the block's port map - which is
     * why the block keeps the port in its own field for the tick and the save.</p>
     */
    public final MTEHatchGaiaNightmarePort pe$gaiaPort() {
        if (pe$gaiaPort == null) {
            pe$gaiaPort = new MTEHatchGaiaNightmarePort(
                this,
                Math.max(1, mTier),
                new String[] { "Gaia nightmare: katar and ingots",
                    "Slot 0: red matter katar (required)",
                    "Slots 1-" + MTEHatchGaiaNightmarePort.PE_INPUT_SLOTS + ": terrasteel ingot / Gaia Ingot" });
            pe$attachPort(pe$gaiaPort);
        }
        return pe$gaiaPort;
    }

    /**
     * <b>Roles 61/62's port</b> - the one page inventory of the bacterial vat rows ({@link PeBioVatPort}: the red matter
     * specimen and the four ghost dishes) - created the first time it is asked for and then owned by this block for good,
     * lazy on the same rule as every port above.
     *
     * <p>No GT list: both rows' target is {@link HatchRole.Target#OUTPUT_BUS} only so the block is filed into the host's
     * {@code mOutputBusses}; {@code HatchRoles.pe$registerPort} has no case that would collect this port, so the structure
     * check never sees it and {@link #pe$attachPort} only hands it this block's tile view and port map. The port therefore
     * exists for exactly one reason: a {@code Slot} needs an {@code IInventory}, and the page needs real slots where the
     * player has an inventory and NEI draws its panel.</p>
     */
    public final PeBioVatPort pe$bioVatPort() {
        if (pe$bioVatPort == null) {
            pe$bioVatPort = new PeBioVatPort(
                this,
                Math.max(1, mTier),
                new String[] { "Bacterial vat module slots",
                    "Slot 0: radioactive material (held by this block, never consumed)",
                    "Slots 1-" + PeBioVatPort.PE_DISH_SLOTS + ": ghost culture dishes (recorded, not consumed)" });
            pe$attachPort(pe$bioVatPort);
        }
        return pe$bioVatPort;
    }

    /** The roles 61/62 port when it already exists; never creates one. */
    public final PeBioVatPort pe$bioVatPortIfAny() {
        return pe$bioVatPort;
    }

    /** The row 49 port when it already exists; never creates one. */
    public final MTEHatchGaiaNightmarePort pe$gaiaPortIfAny() {
        return pe$gaiaPort;
    }

    // ---------------------------------------------------------------- rows 44-46, the three mana modules

    /** Row 44's daybloom count (太阳花), clamped to {@link PeManaVacuum#PE_DAYBLOOM_CAP}. */
    public final int pe$vacuumDaybloom() {
        return PeManaVacuum.pe$clamp(pe$vacuumDaybloom, PeManaVacuum.PE_DAYBLOOM_CAP);
    }

    /** Row 44's nightshade count (夜颠茄), clamped to {@link PeManaVacuum#PE_NIGHTSHADE_CAP}. */
    public final int pe$vacuumNightshade() {
        return PeManaVacuum.pe$clamp(pe$vacuumNightshade, PeManaVacuum.PE_NIGHTSHADE_CAP);
    }

    /** Row 44's mana cache: what neither the bound pool nor the tick consumed. The GUI phase prints it. */
    public final int pe$vacuumMana() {
        return PeManaVacuum.pe$addCache(0, pe$vacuumMana);
    }

    /** Row 45's endoflame count (火红莲), clamped to {@link PeEndoflameArray#PE_ENDOFLAME_CAP}. */
    public final int pe$endoflameCount() {
        return PeEndoflameArray.pe$clamp(pe$endoflameFlowers, PeEndoflameArray.PE_ENDOFLAME_CAP);
    }

    /** Row 45's dandelifeon count (启命英), clamped to {@link PeEndoflameArray#PE_DANDELIFEON_CAP}. */
    public final int pe$dandelifeonCount() {
        return PeEndoflameArray.pe$clamp(pe$dandelifeonFlowers, PeEndoflameArray.PE_DANDELIFEON_CAP);
    }

    /** Row 45's overgrowth seed count (增生之种), clamped to {@link PeEndoflameArray#PE_SEED_CAP}. */
    public final int pe$overgrowthSeedCount() {
        return PeEndoflameArray.pe$clamp(pe$overgrowthSeeds, PeEndoflameArray.PE_SEED_CAP);
    }

    /** Row 45's fuel buffer in flower-ticks, and row 45's mana cache next to it. */
    public final int pe$endoflameFuel() {
        return Math.max(0, pe$endoflameFuel);
    }

    /** Row 45's mana cache: what neither the adjacent machine nor the bound pool took. */
    public final int pe$endoflameMana() {
        return PeEndoflameArray.pe$addCache(0, pe$endoflameMana);
    }

    /**
     * <b>Row 44's first slot:</b> moves 太阳花 between the player's hand and this block's count, exactly the way
     * {@link #pe$moveDaisies(EntityPlayer, int)} moves pure daisies - {@code direction > 0} takes as much of the held stack
     * as fits under the cap, {@code direction < 0} hands the whole count back. Answers whether anything moved.
     */
    public final boolean pe$moveVacuumDaybloom(EntityPlayer player, int direction) {
        final int next = pe$moveManaCount(player, direction, HatchRole.MANA_VACUUM_DARK, pe$vacuumDaybloom(),
            PeManaVacuum.PE_DAYBLOOM_CAP, PeManaVacuum.PE_DAYBLOOM_TYPE);
        if (next < 0) return false;
        pe$vacuumDaybloom = next;
        pe$announceCountChange();
        return true;
    }

    /** <b>Row 44's second slot:</b> moves 夜颠茄; see {@link #pe$moveVacuumDaybloom(EntityPlayer, int)}. */
    public final boolean pe$moveVacuumNightshade(EntityPlayer player, int direction) {
        final int next = pe$moveManaCount(player, direction, HatchRole.MANA_VACUUM_DARK, pe$vacuumNightshade(),
            PeManaVacuum.PE_NIGHTSHADE_CAP, PeManaVacuum.PE_NIGHTSHADE_TYPE);
        if (next < 0) return false;
        pe$vacuumNightshade = next;
        pe$announceCountChange();
        return true;
    }

    /** <b>Row 45's first slot:</b> moves 火红莲; see {@link #pe$moveVacuumDaybloom(EntityPlayer, int)}. */
    public final boolean pe$moveEndoflame(EntityPlayer player, int direction) {
        final int next = pe$moveManaCount(player, direction, HatchRole.ENDOFLAME_ARRAY_RED, pe$endoflameCount(),
            PeEndoflameArray.PE_ENDOFLAME_CAP, PeEndoflameArray.PE_ENDOFLAME_TYPE);
        if (next < 0) return false;
        pe$endoflameFlowers = next;
        pe$announceCountChange();
        return true;
    }

    /** <b>Row 45's second slot:</b> moves 启命英; see {@link #pe$moveVacuumDaybloom(EntityPlayer, int)}. */
    public final boolean pe$moveDandelifeon(EntityPlayer player, int direction) {
        final int next = pe$moveManaCount(player, direction, HatchRole.ENDOFLAME_ARRAY_RED, pe$dandelifeonCount(),
            PeEndoflameArray.PE_DANDELIFEON_CAP, PeEndoflameArray.PE_DANDELIFEON_TYPE);
        if (next < 0) return false;
        pe$dandelifeonFlowers = next;
        pe$announceCountChange();
        return true;
    }

    /**
     * <b>Row 45's third slot:</b> moves 增生之种, matched by registry name rather than by a flower {@code type} (the seed is
     * a plain item). See {@link #pe$moveVacuumDaybloom(EntityPlayer, int)} for the two directions.
     */
    public final boolean pe$moveOvergrowthSeed(EntityPlayer player, int direction) {
        final int next = pe$moveManaCount(player, direction, HatchRole.ENDOFLAME_ARRAY_RED, pe$overgrowthSeedCount(),
            PeEndoflameArray.PE_SEED_CAP, null);
        if (next < 0) return false;
        pe$overgrowthSeeds = next;
        pe$announceCountChange();
        return true;
    }

    /**
     * The one body behind the five moves above: {@code -1} when nothing may move (the role is not supported by this block,
     * the hand holds the wrong item, the count is already at its cap, or Botania is absent), otherwise the count the field
     * must take. The hand-back path gives the flowers back one stack at a time, because a stack holds 64 and a field holds
     * up to 3000 - the same loop, and the same "drop what does not fit" rule, as role 50's slot.
     *
     * @param flowerType the NBT {@code type} of the flower, or {@code null} for 增生之种
     */
    private int pe$moveManaCount(EntityPlayer player, int direction, HatchRole role, int current, int cap,
        String flowerType) {
        if (player == null || direction == 0 || !pe$supportsRole(role)) return -1;
        final int held = Math.max(0, Math.min(current, cap));
        if (direction > 0) {
            final ItemStack stack = player.inventory.getCurrentItem();
            if (!pe$countItemMatches(stack, flowerType)) return -1;
            final int room = cap - held;
            if (room <= 0) return -1;
            final int moved = Math.min(room, stack.stackSize);
            if (moved <= 0) return -1;
            player.inventory.decrStackSize(player.inventory.currentItem, moved);
            return held + moved;
        }
        if (held <= 0) return -1;
        int left = held;
        while (left > 0) {
            final ItemStack back = pe$countStack(flowerType, left);
            if (back == null) return -1;
            left -= back.stackSize;
            if (!player.inventory.addItemStackToInventory(back)) player.dropPlayerItemWithRandomChoice(back, false);
        }
        return 0;
    }

    /** Whether the stack is the flower that {@code flowerType} names, or 增生之种 when it is {@code null}. */
    private static boolean pe$countItemMatches(ItemStack stack, String flowerType) {
        if (flowerType == null) return PeEndoflameArray.pe$isOvergrowthSeed(stack);
        return PeBotaniaLink.pe$isSpecialFlower(stack) && flowerType.equals(PeBotaniaLink.pe$flowerType(stack));
    }

    /** A stack of one slot's worth of the flower that {@code flowerType} names (or of 增生之种), or {@code null} without Botania. */
    private static ItemStack pe$countStack(String flowerType, int count) {
        if (count <= 0 || !PeBotaniaLink.pe$present()) return null;
        final Item item = flowerType == null ? GameRegistry.findItem("Botania", PeEndoflameArray.PE_SEED_NAME)
            : GameRegistry.findItem("Botania", "specialFlower");
        if (item == null) return null;
        final ItemStack stack = new ItemStack(item, 1);
        if (flowerType != null) {
            final NBTTagCompound tag = new NBTTagCompound();
            tag.setString("type", flowerType);
            stack.setTagCompound(tag);
        }
        // 上限问物品自己：InfiniStack 缺席时 slotCap 与 min(64, getMaxStackSize()) 在这两个物品上逐值相同（它们
        // 都是 64 叠），在场时它答 1e9，一次就能把要的那一整叠还回去，而不是每轮 64 件地循环到 count。
        stack.stackSize = Math.max(1, Math.min(count, PeInfiniStackCompat.slotCap(stack)));
        return stack;
    }

    /** One description packet per count change: the panel prints the counts and the rates off this tile. */
    private void pe$announceCountChange() {
        markDirty();
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
    }

    /**
     * Row 45's <b>fuel port</b>: {@value MTEHatchBotaniaManaPort#PE_SLOTS} slots, created the first time it is asked for and
     * then owned by this block for good - lazy on the same rule as every port above, and that laziness also covers the load
     * path, where a saved {@link #NBT_ENDOFLAME_FUEL_PORT} tag recreates the port even if the row was switched off
     * afterwards.
     */
    public final MTEHatchBotaniaManaPort pe$fuelPort() {
        if (pe$fuelPort == null) {
            pe$fuelPort = new MTEHatchBotaniaManaPort(
                this,
                MTEHatchBotaniaManaPort.PE_SLOTS,
                Math.max(1, mTier),
                new String[] { "Superheated mana array: fuel", "Slots: " + MTEHatchBotaniaManaPort.PE_SLOTS,
                    "Any item with a furnace burn time, whole and uncapped" },
                MTEHatchBotaniaManaPort.PE_MODE_FUEL);
            pe$attachPort(pe$fuelPort);
        }
        return pe$fuelPort;
    }

    /** The fuel port when it already exists; never creates one. */
    public final MTEHatchBotaniaManaPort pe$fuelPortIfAny() {
        return pe$fuelPort;
    }

    /**
     * Row 45's <b>dandelifeon port</b>, the second inventory of the same row: Botania's cell blocks, 8 per flower per round.
     *
     * <p>{@link #pe$ports()} is one table keyed by role and this row already owns the fuel port in it, so this port is
     * attached to this block's tile view <b>without</b> taking the row's entry over: no GT list collects either of them
     * ({@link HatchRole.Target#PRIVATE_BOTANIA} has no adder), and the tick and the save find both through this block's own
     * fields.</p>
     */
    public final MTEHatchBotaniaManaPort pe$cellPort() {
        if (pe$cellPort == null) {
            pe$cellPort = new MTEHatchBotaniaManaPort(
                this,
                MTEHatchBotaniaManaPort.PE_SLOTS,
                Math.max(1, mTier),
                new String[] { "Dandelifeon array: cell blocks", "Slots: " + MTEHatchBotaniaManaPort.PE_SLOTS,
                    PeEndoflameArray.PE_CELLS_PER_FLOWER + " per flower per " + PeEndoflameArray.PE_ROUND_TICKS + "t round" },
                MTEHatchBotaniaManaPort.PE_MODE_CELL);
            pe$cellPort.setBaseMetaTileEntity(pe$tileView(pe$cellPort));
        }
        return pe$cellPort;
    }

    /** The dandelifeon port when it already exists; never creates one. */
    public final MTEHatchBotaniaManaPort pe$cellPortIfAny() {
        return pe$cellPort;
    }

    /**
     * <b>Row 44's tick</b> ({@link HatchRole#MANA_VACUUM_DARK}): sweep the 7x7x7 cube, add this tick's production to the
     * cache and push the whole cache into the bound pool. The arithmetic itself stays in {@link PeManaVacuum} - the block
     * only feeds it this tick's counts and carries the remainder - and an unbound or full pool simply leaves the mana in the
     * cache, because {@link #pe$addPoolMana(int)} answers {@code 0} for both.
     */
    private void pe$tickManaVacuum(IGregTechTileEntity base) {
        // 角色位之外还要问这一档支不支持这一行：搬过来的存档位不该让这块仓去跑别人那一行（下面第一步就是不可逆的枯萎）。
        if (!pe$supportsRole(HatchRole.MANA_VACUUM_DARK)) return;
        final World world = base.getWorld();
        if (world == null) return;
        PeManaVacuum.pe$witherSweep(world, base.getXCoord(), base.getYCoord(), base.getZCoord());
        pe$vacuumAccum += PeManaVacuum.pe$rateUnits(pe$vacuumDaybloom(), pe$vacuumNightshade(), world.isDaytime());
        final int mana = pe$vacuumAccum / PeManaVacuum.PE_SCALE;
        pe$vacuumAccum %= PeManaVacuum.PE_SCALE;
        if (mana > 0) pe$vacuumMana = PeManaVacuum.pe$addCache(pe$vacuumMana, mana);
        final int push = pe$vacuumMana;
        if (push <= 0) return;
        final int taken = pe$addPoolMana(push);
        if (taken > 0) pe$vacuumMana = Math.max(0, push - taken);
    }

    /**
     * <b>Row 45's tick</b> ({@link HatchRole#ENDOFLAME_ARRAY_RED}): refuel from the port, burn what the buffer can carry,
     * run the dandelifeon round on its own clock, then feed the adjacent plate/altar and push the rest into the bound pool.
     *
     * <p><b>The machine comes first, the pool second.</b> The plate needs a fixed {@link PeBotaniaRecipes#PE_TERRASTEEL_MANA}
     * and the altar one recipe's mana; the pool takes everything. Feeding the pool first would starve the machine for as
     * long as the block produces anything at all, so the bounded sink is served first and the unbounded one gets the
     * remainder - the same order role 50 commits a product before it spends the material in.</p>
     *
     * <p>Everything that touches the ports is wrapped once: a port filled by another mod is not this row's to trust, and
     * nothing here may throw into the block's tick ({@link PEDiagnostics#note(String, Throwable)}).</p>
     */
    private void pe$tickEndoflameArray(IGregTechTileEntity base) {
        final int flowers = pe$endoflameCount();
        final int dandelifeons = pe$dandelifeonCount();
        final int seeds = pe$overgrowthSeedCount();
        try {
            if (flowers > 0 && pe$endoflameFuel < flowers) {
                pe$endoflameFuel = pe$fuelPort().pe$drainFuel(pe$endoflameFuel, flowers);
            }
            final int burning = Math.min(flowers, pe$endoflameFuel);
            // 面板和满状态都读这一跳真正烧掉的燃料：燃烧之后缓冲只剩余数，见字段 pe$endoflameBurned。
            pe$endoflameBurned = burning;
            // 满状态必须按现在这一刻的格子数判：扫描值每秒才刷新一次，中间被抽空的仓会让这一秒白拿 x1.5。
            if (pe$cellPortIfAny() != null) pe$dandelifeonCells = pe$cellPort().pe$countCells();
            final boolean full = PeEndoflameArray
                .pe$fullState(flowers, dandelifeons, seeds, pe$endoflameBurned, pe$dandelifeonCells);
            if (burning > 0) {
                pe$endoflameFuel -= burning;
                pe$endoflameAccum += PeEndoflameArray.pe$endoflameUnits(burning, seeds, full);
                final int mana = pe$endoflameAccum / PeEndoflameArray.PE_UNITS;
                pe$endoflameAccum %= PeEndoflameArray.PE_UNITS;
                if (mana > 0) pe$endoflameMana = PeEndoflameArray.pe$addCache(pe$endoflameMana, mana);
            }
            if (dandelifeons > 0 && ++pe$dandelifeonTicks >= PeEndoflameArray.PE_ROUND_TICKS) {
                pe$dandelifeonTicks = 0;
                pe$dandelifeonCells = pe$cellPort().pe$countCells();
                final int need = PeEndoflameArray.pe$cellsPerRound(dandelifeons);
                final long units = PeEndoflameArray.pe$roundUnits(dandelifeons, seeds, full) + pe$dandelifeonRemainder;
                final long mana = units / PeEndoflameArray.PE_ROUND_SCALE;
                // 满仓的这一轮不出格子：先算这一轮的魔力和仓里的空位，装不下就整轮跳过，格子和魔力都不动，下一轮再试。
                if (pe$dandelifeonCells >= need && mana <= (long) PeEndoflameArray.PE_CACHE - pe$endoflameMana) {
                    final int spent = pe$cellPort().pe$consumeCells(need);
                    pe$dandelifeonRemainder = units % PeEndoflameArray.PE_ROUND_SCALE;
                    if (mana > 0) {
                        pe$endoflameMana = PeEndoflameArray
                            .pe$addCache(pe$endoflameMana, (int) Math.min(Integer.MAX_VALUE - 1L, mana));
                    }
                    pe$dandelifeonCells = Math.max(0, pe$dandelifeonCells - spent);
                }
            }
        } catch (Throwable t) {
            PEDiagnostics.note("pe.endoflame.tick", t);
        }
        final PeBotaniaReach.Target machine = pe$manaMachine();
        if (machine != null && pe$endoflameMana > 0) {
            final int taken = PeBotaniaReach.pe$offerMachineMana(machine, pe$endoflameMana);
            if (taken > 0) pe$endoflameMana = Math.max(0, pe$endoflameMana - taken);
        }
        final int push = pe$endoflameMana;
        if (push <= 0) return;
        final int taken = pe$addPoolMana(push);
        if (taken > 0) pe$endoflameMana = Math.max(0, push - taken);
    }

    /**
     * <b>Row 46's tick</b> ({@link HatchRole#CELESTIAL_MANA_OVERFLOW}): finish the adjacent plate/altar in one call, and
     * once a second fill the bound pool to its capacity. The machine is not paid out of the pool - {@code pe$fillBoundPool}
     * writes into the pool and into nothing else - so a block with both keeps both fed, and a block with neither simply
     * does nothing.
     */
    private void pe$tickCelestialOverflow(long tick) {
        final PeBotaniaReach.Target machine = pe$manaMachine();
        if (machine != null) PeBotaniaReach.pe$finishMachine(machine);
        if (PeCelestialOverflow.pe$due(tick)) pe$fillBoundPool();
    }

    /**
     * The plate/altar rows 45 and 46 drive, as the last once-a-second resolution left it. The cached tile is re-checked per
     * tick (a broken machine answers {@code false} at once), and a world read only ever happens on the slow clock - one
     * {@link #pe$resolveManaMachine} per second per block, never a scan per tick.
     */
    private PeBotaniaReach.Target pe$manaMachine() {
        if (pe$manaMachine != null && PeBotaniaReach.pe$machineAlive(pe$manaMachine)) return pe$manaMachine;
        pe$manaMachine = null;
        return null;
    }

    /**
     * <b>Re-resolves {@link #pe$manaMachine} for the next second</b> - called from the 20-tick block of {@link #onPostTick} -
     * and keeps the machine binding's lease on that same clock and by the same rules as the pool's ({@link #pe$tickPool}):
     * <b>the explicit binding first, the six-face scan second</b>, a binding whose machine is really gone dropped within one
     * second, a binding whose chunk is merely unloaded kept.
     *
     * <p><b>Only a loaded chunk can testify.</b> {@link PeBotaniaReach#pe$machineLoaded} is asked before the position is, so
     * this lease never pulls a chunk in and never mistakes "nobody has looked yet" for "the machine is gone" - the rule
     * {@link PeBotaniaPool#pe$loaded} gives the pool. A machine five blocks down the hatch's facing, in a chunk the player
     * walked away from, therefore stays bound.</p>
     *
     * <p><b>The line is built before the drop.</b> The second a machine goes missing is the only second its coordinates are
     * worth reading: published first, that packet says "no machine at x, y, z"; the next second's says "unbound (no
     * machine)", which is the state from then on. The same order and the same reason as {@link #pe$tickPool}.</p>
     */
    private void pe$resolveManaMachine(IGregTechTileEntity base) {
        final World world = base.getWorld();
        final PeBotaniaReach.Target adjacent = pe$adjacentMachine(base);
        final boolean testable = pe$machineY >= 0
            && PeBotaniaReach.pe$machineLoaded(world, pe$machineX, pe$machineY, pe$machineZ);
        final PeBotaniaReach.Target boundAt = testable
            ? PeBotaniaReach.pe$machineAt(world, pe$machineX, pe$machineY, pe$machineZ) : null;
        // Server only, for the reason pe$tickPool is: the client holds no triple (it never travels) and must not overwrite the
        // mirrored line with a guess of its own.
        if (base.isServerSide()) {
            pe$publishMachineStatus(base, adjacent);
            if (testable && boundAt == null) pe$clearMachineBinding();
        }
        pe$manaMachine = boundAt != null ? boundAt : adjacent;
        if (pe$cellPort != null) pe$dandelifeonCells = pe$cellPort.pe$countCells();
    }

    /** The machine the six-face scan sees from this block's own position - the fallback of the explicit binding. */
    private PeBotaniaReach.Target pe$adjacentMachine(IGregTechTileEntity aBaseMetaTileEntity) {
        final World world = aBaseMetaTileEntity == null ? null : aBaseMetaTileEntity.getWorld();
        return world == null ? null
            : PeBotaniaReach.pe$adjacentMachine(world, aBaseMetaTileEntity.getXCoord(), aBaseMetaTileEntity.getYCoord(),
                aBaseMetaTileEntity.getZCoord());
    }

    /** Whether this block carries a row that drives a plate or an altar: 45 and 46, never 44. */
    private boolean pe$machineRowEnabled() {
        return pe$roleEnabled(HatchRole.ENDOFLAME_ARRAY_RED) || pe$roleEnabled(HatchRole.CELESTIAL_MANA_OVERFLOW);
    }

    /** Clears the machine triple: the one place that writes the sentinel, so every site agrees on what unbound means. */
    private void pe$clearMachineBinding() {
        pe$machineX = 0;
        pe$machineY = PeBotaniaReach.PE_MACHINE_UNBOUND_Y;
        pe$machineZ = 0;
    }

    /** The chat key of the kind a click just bound - one sentence per machine, so the name translates with it. */
    private static String pe$machineBoundKey(int kind) {
        return kind == PeBotaniaRecipes.PE_MACHINE_RUNE_ALTAR ? "pe.gt.hatch.machine.bound.rune_altar"
            : "pe.gt.hatch.machine.bound.terra_plate";
    }

    /** Pushes the machine binding's line to the client, and only when it really changed (one packet per change). */
    private void pe$publishMachineStatus(IGregTechTileEntity aBaseMetaTileEntity, PeBotaniaReach.Target adjacent) {
        final World world = aBaseMetaTileEntity == null ? null : aBaseMetaTileEntity.getWorld();
        final String status = PeBotaniaReach.pe$machineStatusText(world, pe$machineX, pe$machineY, pe$machineZ, adjacent);
        if (status.equals(pe$machineStatus)) return;
        pe$machineStatus = status;
        pe$publishDescription(aBaseMetaTileEntity);
    }

    /**
     * <b>Role 51's port</b>, created the first time it is asked for and then owned by this block for good - lazy on the
     * same rule as every port above, and that laziness also covers the load path, where a saved
     * {@link #NBT_VIOLENT_MOON_INVENTORY} tag proves the port existed and recreates it even if the row was switched off
     * afterwards.
     *
     * <p>It is a real {@code MTEHatchInputBus} carrying the machine slots and one 3x9 ghost pattern area per machine, and
     * it is detached like the BloodMagic and daisy ports ({@link HatchRole.Target#PRIVATE_BOTANIA} is a private family):
     * no GT structure check collects it, {@code HatchRoles.pe$registerPort} has no case for it, and
     * {@link #pe$attachPort} only files it in this block's own port map - which is how AE2's crafting medium reaches it and
     * how the tick and the save find it again.</p>
     */
    public final MTEHatchViolentMoonPort pe$violentMoonPort() {
        if (pe$violentMoonPort == null) {
            final int machines = Math.max(1, pe$violentMoonSlots());
            pe$violentMoonPort = new MTEHatchViolentMoonPort(
                this,
                machines,
                pe$violentMoonKinds(),
                Math.max(1, mTier),
                new String[] { "Violent moon machine input", "Machines: " + machines,
                    "Patterns: " + machines * PE_VIOLENT_MOON_PATTERN_SLOTS });
            pe$attachPort(pe$violentMoonPort);
        }
        return pe$violentMoonPort;
    }

    /** Role 51's port when it already exists; never creates one, so a client read allocates nothing. */
    public final MTEHatchViolentMoonPort pe$violentMoonPortIfAny() {
        return pe$violentMoonPort;
    }

    /**
     * <b>Roles 47/48's port</b>, created the first time it is asked for and then owned by this block for good - lazy on the
     * same rule as {@link #pe$violentMoonPort()}, and that laziness also covers the load path, where a saved
     * {@link #NBT_ALCHEMY_INVENTORY} tag proves the port existed and recreates it even if the row was switched off
     * afterwards.
     *
     * <p>It is a real {@code MTEHatchInputBus} carrying {@link #pe$alchemyAreas()} ghost pattern areas and nothing else, and
     * it is detached like every other port of the Botania family ({@link HatchRole.Target#PRIVATE_BOTANIA} is a private
     * one): no GT structure check collects it, {@code HatchRoles.pe$registerPort} has no case for it, and
     * {@link #pe$attachPort} only files it in this block's own port map.</p>
     */
    public final MTEHatchAlchemyPatternPort pe$alchemyPort() {
        if (pe$alchemyPort == null) {
            final HatchRole role = pe$alchemyRole() == null ? HatchRole.SAGE_ALCHEMY_RED : pe$alchemyRole();
            final int areas = Math.max(1, pe$alchemyAreas());
            pe$alchemyPort = new MTEHatchAlchemyPatternPort(this, role, areas, Math.max(1, mTier),
                new String[] { "Alchemy pattern area", "Recipe rows: " + PeAlchemyChambers.pe$kindName(role),
                    "Patterns: " + areas * PE_ALCHEMY_PATTERN_SLOTS });
            pe$attachPort(pe$alchemyPort);
        }
        return pe$alchemyPort;
    }

    /** Roles 47/48's port when it already exists; never creates one, so a client read allocates nothing. */
    public final MTEHatchAlchemyPatternPort pe$alchemyPortIfAny() {
        return pe$alchemyPort;
    }

    // ---------------------------------------------------------------- 工业转化桌（§3.3 items 3/4/7）

    /**
     * <b>工业转化桌的样板端口</b>，第一次被问到才创建，之后归本方块所有——懒建的理由与 {@link #pe$alchemyPort()} 相同：
     * 存档里那一段 tag 就是"这个端口存在过"的证据，角色位关掉之后它也照样要活过来。
     *
     * <p><b>它不进 {@code pe$ports}，也不走 {@link #pe$attachPort}。</b>那个方法要求端口带一个 {@link HatchRole}（它按
     * {@code port.role()} 归档），而工业态下这座方块不做任何一个角色——所以这里只做
     * {@code setBaseMetaTileEntity(pe$tileView(port))} 这一步，与 {@link #pe$cellPort()} 这类没有角色位的端口相同。节点、
     * 代理与动作来源全部复用本方块自己的（见 {@link #getProxy()}），端口不建第二个。</p>
     */
    public final MTEHatchIndustrialPort pe$industrialPort() {
        if (pe$industrialPort == null) {
            pe$industrialPort = new MTEHatchIndustrialPort(this, Math.max(1, mTier));
            pe$industrialPort.setBaseMetaTileEntity(pe$tileView(pe$industrialPort));
        }
        return pe$industrialPort;
    }

    /** 工业态端口在它已经存在时；不创建，所以客户端读一行也不分配。 */
    public final MTEHatchIndustrialPort pe$industrialPortIfAny() {
        return pe$industrialPort;
    }

    /**
     * <b>这一档能不能当工业转化桌的宿主</b>：缺省 {@code false}，只有泛银河天界仓室覆写成 {@code true}
     * （{@code MTEHatchPanGalactic}）。这是这一档的物理能力而不是配置，所以它在代码里，不在 {@code gt_hatch.cfg} 里。
     */
    protected boolean pe$industrialCapable() {
        return false;
    }

    /**
     * <b>工业态</b>：本块此刻只剩「样板宿主 + ME 桥」两个身份，60 余行原有角色一个都不干活。
     *
     * <p>四个条件同时成立才算：这一档支持（{@link #pe$industrialCapable()}）、<b>总开关打开</b>
     * （{@code GTHatchConfig#enabled()}）、本特性打开（{@code GTHatchConfig#industrialTransmutation()}）、正上方压着一张
     * 转化桌（{@link PeIndustrialTable#pe$covers}）。<b>总开关必须是这一条的一部分</b>：它关掉时窗口与 NEI 那一页都
     * 不在了，若这里还答"是"，那只 ME 桥就成了唯一还在跑的一半——本特性只允许"全在"或"全不在"。
     * 答案按秒缓存——{@link #pe$roleEnabled} 会被每一个端口每一 tick 问一次，而查一次方块不能放进 tick 循环。</p>
     */
    public final boolean pe$industrialMode() {
        return pe$industrialFlag;
    }

    /**
     * 重算 {@link #pe$industrialMode()} 的缓存；由 {@link #pe$tickIndustrial} 在 {@code aTick % 20 == 0} 时调用。
     *
     * <p>写成"先记 tick、再问判据"而不是反过来：即便判据那边抛了，{@code pe$industrialStamp} 也已经是这一秒，异常被上层
     * 捕获后不会让这里每一 tick 重试一次。</p>
     */
    private void pe$refreshIndustrialMode(long aTick) {
        pe$industrialStamp = aTick;
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        boolean next = false;
        if (base != null && pe$industrialCapable() && GTHatchConfig.enabled()
            && GTHatchConfig.industrialTransmutation()) {
            // 判据只有 PeIndustrialTable#pe$covers 一份：桌自己与这座仓室问的是同一句，所以两边不可能给出不同答案。
            final World world = base.getWorld();
            next = world != null
                && PeIndustrialTable.pe$covers(world, base.getXCoord(), base.getYCoord() + 1, base.getZCoord());
        }
        // 没有翻转就什么都不做：这一拍每秒都会跑，而登记表与 NEI 那一页只在工业态真的进出时才该变。
        if (next == pe$industrialFlag) return;
        pe$industrialFlag = next;
        pe$terminalPatternChanged();
        // 侧面集合跟着模式走（这就是为什么翻转必须在这里处理，而不是等下一次 getProxy()）：翻进工业态时把六个面
        // 收成空集，AENetworkProxy.setValidSides 会顺带 updateState，把之前已经接上的线缆边当场拆掉；翻回来时恢复
        // 六面。无线接入器那条边一点事都没有——createGridConnection 从不过问侧面。
        pe$updateValidSides();
        if (base == null) return;
        final World world = base.getWorld();
        if (world == null) return;
        final int x = base.getXCoord();
        final int y = base.getYCoord();
        final int z = base.getZCoord();
        if (next) {
            // 端口必须先建出来：NEI 那一页是从"当前槽位内容"推导的，没有端口就没有槽位可读。
            pe$industrialPort();
            PeIndustrialPatternBook.pe$attach(world, x, y, z);
        } else {
            // 桌被拆/配置关：坐标从登记表里走人，它那 27 格样板立刻从页面上消失（方块 NBT 里一个都不动）。
            PeIndustrialPatternBook.pe$detach(world, x, y, z);
        }
    }

    /**
     * <b>工业态的每秒一拍，也是逐端口 tick 的第二道闸门（§3.3 item 7）。</b>返回值 {@code true} 表示本次 post-tick 的
     * 逐端口工作整段跳过。
     *
     * <p><b>为什么需要第二道闸门。</b>{@link #pe$roleEnabled} 已经让每一个角色答"不"，但 {@code onPostTick} 里有几处是
     * <i>无条件下</i>调端口的（端口自己首行查 {@code functional()}）。桌下那座仓室必须"什么都没在做"，所以那些调用本身
     * 也不该发生——一个已经失去全部职能的方块，没有任何理由每秒去问自己的每一个端口。</p>
     *
     * <p><b>状态翻转要广播。</b>桌刚放上去那一秒，AE2 的网络里这个方块还挂着原来那几十个 provider；桌被拆走那一秒，27 格
     * 样板必须立刻从网络上消失。两个方向各发一次 {@code MENetworkCraftingPatternChange}；工业态里样板区的任何变化也在
     * 同一个节拍上重播（与 {@code onPostTick} 里角色 47/48 那一段同一个写法）。</p>
     */
    private boolean pe$tickIndustrial(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        if (aBaseMetaTileEntity == null || !pe$industrialCapable() || !GTHatchConfig.industrialTransmutation()) {
            return false;
        }
        if (aTick % 20 == 0) {
            final boolean before = pe$industrialFlag;
            pe$refreshIndustrialMode(aTick);
            if (pe$industrialFlag != before) {
                if (pe$industrialFlag) pe$industrialPort();
                pe$postCraftingPatternChange();
            }
            final MTEHatchIndustrialPort port = pe$industrialPortIfAny();
            if (pe$industrialFlag && port != null && port.pe$patternsChanged()) pe$postCraftingPatternChange();
        }
        return pe$industrialFlag;
    }

    /**
     * <b>Role 52's port</b>, created the first time it is asked for and then owned by this block for good - lazy on the same
     * rule as {@link #pe$alchemyPort()}, and that laziness also covers the load path, where a saved
     * {@link #NBT_ARCANE_INVENTORY} tag proves the port existed and recreates it even if the row was switched off afterwards.
     *
     * <p>It is a real {@code MTEHatchInputBus} carrying {@link #pe$arcaneAreas()} areas of two header slots plus one 3x9
     * ghost pattern grid, and it is detached like the other private-family ports
     * ({@link HatchRole.Target#PRIVATE_THAUMCRAFT} carries no GT {@code HatchElement}): no GT structure check collects it,
     * {@code HatchRoles.pe$registerPort} has no case for it, and {@link #pe$attachPort} only files it in this block's own
     * port map - which is how AE2's crafting medium reaches it and how the tick and the save find it again.</p>
     */
    public final MTEHatchThaumcraftArcanePort pe$arcanePort() {
        if (pe$arcanePort == null) {
            final int areas = Math.max(1, pe$arcaneAreas());
            pe$arcanePort = new MTEHatchThaumcraftArcanePort(
                this,
                areas,
                Math.max(1, mTier),
                new String[] { "Arcane workbench pattern area", "Areas: " + areas,
                    "Patterns: " + areas * MTEHatchThaumcraftArcanePort.PE_PATTERN_SLOTS });
            pe$attachPort(pe$arcanePort);
        }
        return pe$arcanePort;
    }

    /** Role 52's port when it already exists; never creates one, so a client read allocates nothing. */
    public final MTEHatchThaumcraftArcanePort pe$arcanePortIfAny() {
        return pe$arcanePort;
    }

    /**
     * <b>Role 53's port</b>, created the first time it is asked for and then owned by this block for good - lazy on the same
     * rule as {@link #pe$arcanePort()}, and that laziness also covers the load path, where a saved
     * {@link #NBT_CRUCIBLE_INVENTORY} tag proves the port existed and recreates it even if the row was switched off
     * afterwards.
     *
     * <p>It is a real {@code MTEHatchInputBus} carrying {@link #pe$crucibleAreas()} areas of one crucible slot plus one 3x9
     * ghost pattern grid, and it is detached like every other port of this family - see {@link #pe$arcanePort()} for the
     * three consequences.</p>
     */
    public final MTEHatchThaumcraftCruciblePort pe$cruciblePort() {
        if (pe$cruciblePort == null) {
            final int areas = Math.max(1, pe$crucibleAreas());
            pe$cruciblePort = new MTEHatchThaumcraftCruciblePort(
                this,
                areas,
                Math.max(1, mTier),
                new String[] { "Crucible pattern area", "Areas: " + areas,
                    "Patterns: " + areas * MTEHatchThaumcraftCruciblePort.PE_PATTERN_SLOTS });
            pe$attachPort(pe$cruciblePort);
        }
        return pe$cruciblePort;
    }

    /** Role 53's port when it already exists; never creates one, so a client read allocates nothing. */
    public final MTEHatchThaumcraftCruciblePort pe$cruciblePortIfAny() {
        return pe$cruciblePort;
    }

    /**
     * <b>Role 54's port</b>, created the first time it is asked for and then owned by this block for good - lazy on the same
     * rule as {@link #pe$arcanePort()}, and that laziness also covers the load path, where a saved
     * {@link #NBT_INFUSION_INVENTORY} tag proves the port existed and recreates it even if the row was switched off
     * afterwards.
     *
     * <p>It is a real {@code MTEHatchInputBus} carrying the nine structure slots (the runic matrix, four arcane stone
     * blocks and four arcane stone bricks) followed by one 3x9 ghost pattern area, and it is detached like the other
     * private-family ports ({@link HatchRole.Target#PRIVATE_THAUMCRAFT} carries no GT {@code HatchElement}): no GT
     * structure check collects it, {@code HatchRoles.pe$registerPort} has no case for it, and {@link #pe$attachPort} only
     * files it in this block's own port map - which is how AE2's crafting medium reaches it, how the tick finds it again
     * and how the save writes it.</p>
     */
    public final MTEHatchInfusionMatrixPort pe$infusionPort() {
        if (pe$infusionPort == null) {
            pe$infusionPort = new MTEHatchInfusionMatrixPort(
                this,
                Math.max(1, mTier),
                new String[] { "Infusion matrix altar", "Structure: matrix + 4 stone + 4 brick",
                    "Counters: pedestals / stabilisers, right click to load" });
            pe$attachPort(pe$infusionPort);
        }
        return pe$infusionPort;
    }

    /** Role 54's port when it already exists; never creates one, so the ten-tick status read allocates nothing. */
    public final MTEHatchInfusionMatrixPort pe$infusionPortIfAny() {
        return pe$infusionPort;
    }

    /**
     * <b>Role 56's port</b>, created the first time it is asked for and then owned by this block for good - lazy on the same
     * rule as {@link #pe$infusionPort()}, and that laziness also covers the load path, where a saved
     * {@link #NBT_HEAVENLY_INVENTORY} tag proves the port existed and recreates it even if the row was switched off
     * afterwards.
     *
     * <p>It is a real {@code MTEHatchInputBus} carrying one research-note slot followed by one 3x9 ghost pattern area, and it
     * is detached like the other private-family ports ({@link HatchRole.Target#PRIVATE_THAUMCRAFT} carries no GT
     * {@code HatchElement}): no GT structure check collects it, {@code HatchRoles.pe$registerPort} has no case for it, and
     * {@link #pe$attachPort} only files it in this block's own port map - which is how AE2's crafting medium reaches it, how
     * the tick finds it again and how the save writes it.</p>
     */
    public final MTEHatchHeavenlyResearchPort pe$heavenlyPort() {
        if (pe$heavenlyResearchPort == null) {
            pe$heavenlyResearchPort = new MTEHatchHeavenlyResearchPort(
                this,
                Math.max(1, mTier),
                new String[] { "Heavenly research table", "Nine note slots in, one pure note per note converted",
                    "Cost: 6 primordial aspects x 10 from the bound node" });
            pe$attachPort(pe$heavenlyResearchPort);
        }
        return pe$heavenlyResearchPort;
    }

    /** Role 56's port when it already exists; never creates one, so the twenty-tick status read allocates nothing. */
    public final MTEHatchHeavenlyResearchPort pe$heavenlyPortIfAny() {
        return pe$heavenlyResearchPort;
    }

    /**
     * <b>Role 55's port</b>, created the first time it is asked for and then owned by this block for good - lazy on the same
     * rule as {@link #pe$heavenlyPort()}, and that laziness also covers the load path, where a saved
     * {@link #NBT_NODE_ANCHOR_INVENTORY} tag proves the port existed and recreates it even if the row was switched off
     * afterwards.
     *
     * <p>It is a real {@code MTEHatchInputBus} carrying one item slot, and it is detached like the other private-family ports
     * ({@link HatchRole.Target#PRIVATE_THAUMCRAFT} carries no GT {@code HatchElement}): no GT structure check collects it,
     * {@code HatchRoles.pe$registerPort} has no case for it, and {@link #pe$attachPort} only files it in this block's own port
     * map - which is how the tick finds it again and how the save writes it. It advertises no pattern, so it is in neither of
     * the AE2 forwarders.</p>
     */
    public final MTEHatchNodeAnchorPort pe$nodeAnchorPort() {
        if (pe$nodeAnchorPort == null) {
            pe$nodeAnchorPort = new MTEHatchNodeAnchorPort(
                this,
                Math.max(1, mTier),
                new String[] { "Celestial node anchor", "One slot: any item, destroyed for its aspects",
                    "Five forced node types, refining +0.1% cap a second" });
            pe$attachPort(pe$nodeAnchorPort);
        }
        return pe$nodeAnchorPort;
    }

    /** Role 55's port when it already exists; never creates one, so the once-a-second status read allocates nothing. */
    public final MTEHatchNodeAnchorPort pe$nodeAnchorPortIfAny() {
        return pe$nodeAnchorPort;
    }

    /**
     * <b>This block's AE2 grid in the shape {@link PeEssentiaNetwork} takes</b>: the proxy is handed over and the seam asks
     * it for the grid ({@link PeEssentiaNetwork#pe$gridOf(Object)} accepts an {@code IGridHost}, an {@code IActionHost} or a
     * grid). A block with no proxy, no cable or no channel answers {@code null}, which role 54 reports as
     * {@code no essentia network} rather than as a shortage.
     */
    public final Object pe$essentiaGrid() {
        return PeEssentiaNetwork.pe$gridOf(getProxy());
    }

    /**
     * The machine one essentia draw is attributed to: the base tile when AE2 knows it as an {@code IActionHost}, else this
     * MTE (which is one through {@code IGridProxyable}). {@code PeEssentiaNetwork} builds a {@code MachineSource} out of it,
     * so the request names this block in the grid instead of being anonymous.
     */
    public final Object pe$essentiaMachine() {
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        return base instanceof IActionHost ? base : this;
    }

    /**
     * The hot-path handle of {@code PeBloodMagicLink}: the block owns the object, the link reads and writes its fields, so
     * a settled block costs a field comparison per tick instead of three map lookups under a global lock.
     */
    public final PeBloodMagicLink.Fast pe$bloodFast() {
        return pe$bloodFast;
    }

    /**
     * The role 3 port, created the same lazy way as the pattern bus. It carries two arrays of
     * {@link #pe$stockingSlots()} <b>declarations</b> (items and fluids) - one sample of a type each, no material - which it
     * fills from this block's AE2 node for the duration of a recipe check and settles afterwards; see
     * {@link MTEHatchStockingInputPort}'s class doc for the accounting in full.
     */
    public final MTEHatchStockingInputPort pe$stockingInputPort() {
        if (pe$stockingInputPort == null) {
            pe$stockingInputPort = new MTEHatchStockingInputPort(
                this,
                pe$stockingSlots(),
                Math.max(1, mTier),
                new String[] { "Stocking input for multiblocks", "Retrieves items and fluids directly from ME",
                    "Slots: " + pe$stockingSlots() + " item and " + pe$stockingSlots() + " fluid types" });
            pe$attachPort(pe$stockingInputPort);
        }
        return pe$stockingInputPort;
    }

    /** The role 3 port when it already exists; never creates one. */
    public final MTEHatchStockingInputPort pe$stockingInputPortIfAny() {
        return pe$stockingInputPort;
    }

    /**
     * Role 3's exposure window, opened by {@code PeGtMultiBlockStockingMixin} at the head of the host machine's
     * {@code startRecipeProcessing()}. <b>This method is on the block, not on the port, because the block is what GT
     * collects into {@code mDualInputHatches}</b> ({@code MTEMultiBlockBase.addToMachineList} :1946-1952) - the controller
     * never sees a port, and that list is the only place the mixin can reach either of them.
     */
    @Override
    public void pe$beginRecipe() {
        final MTEHatchStockingInputPort stocking = pe$stockingInputPortIfAny();
        if (stocking != null) stocking.pe$beginRecipe();
    }

    /**
     * Role 3's settlement, at the head of {@code endRecipeProcessing()}: the port charges the network for what the check
     * consumed, rotates its group cursor, and its answer is applied to the machine's own result here (the same channel GT
     * uses for its hatches, {@code MTEMultiBlockBase.java:1928}).
     *
     * @param recipeSucceeded the result of the check that is being closed, read by the mixin off
     *                        {@code MTEMultiBlockBase#checkRecipeResult} - GT writes that field at :690 and only then calls
     *                        {@code endRecipeProcessing()} at :691, so the value here is this check's own answer and not a
     *                        copy that could be stale
     */
    @Override
    public CheckRecipeResult pe$endRecipe(MTEMultiBlockBase controller, boolean recipeSucceeded) {
        final MTEHatchStockingInputPort stocking = pe$stockingInputPortIfAny();
        return stocking == null ? null : stocking.pe$endRecipe(controller, recipeSucceeded);
    }

    // ---------------------------------------------------------------- roles 10 and 11: the two catalyst families

    /**
     * The role 10 port (the ExxonMobil chemical plant's catalyst hatch), created the first time it is asked for and then
     * owned by this block for good - lazy like every port above: the prototype MTE GregTech registers at startup never
     * forms a multiblock, and this port allocates 32 slots when it is constructed ({@code MTEHatchNbtConsumable.java:33},
     * {@code aInputSlots * 2}).
     */
    public final MTEHatchCatalystPort pe$catalystPort() {
        if (pe$catalystPort == null) {
            pe$catalystPort = new MTEHatchCatalystPort(
                this,
                new String[] { "Catalyst hatch for multiblocks", "Fills the catalyst slot of a chemical plant",
                    "One catalyst type at a time" });
            pe$attachPort(pe$catalystPort);
        }
        return pe$catalystPort;
    }

    /** The role 10 port when it already exists; never creates one. */
    public final MTEHatchCatalystPort pe$catalystPortIfAny() {
        return pe$catalystPort;
    }

    /**
     * The role 11 port (the quantum force transformer's bulk catalyst housing), created the same lazy way. Its tier is
     * this block's: the housing reports it and the transformer never overrides it.
     */
    public final MTEHatchBulkCatalystPort pe$bulkCatalystPort() {
        if (pe$bulkCatalystPort == null) {
            pe$bulkCatalystPort = new MTEHatchBulkCatalystPort(
                this,
                Math.max(1, mTier),
                new String[] { "Bulk catalyst housing for multiblocks",
                    "Fills the catalyst slot of a quantum force transformer", "Keeps its contents while the role is on" });
            pe$attachPort(pe$bulkCatalystPort);
        }
        return pe$bulkCatalystPort;
    }

    /** The role 11 port when it already exists; never creates one. */
    public final MTEHatchBulkCatalystPort pe$bulkCatalystPortIfAny() {
        return pe$bulkCatalystPort;
    }

    // ---------------------------------------------------------------- roles 12 and 13: the two data families

    /**
     * The role 12 port (the large elemental replicator's data orb repository), created the first time it is asked for and
     * then owned by this block for good - lazy like every port above: the prototype MTE GregTech registers at startup
     * never forms a multiblock, and this port allocates 17 slots when it is constructed
     * ({@code MTEHatchElementalDataOrbHolder.java:50-52}).
     *
     * <p>The tier is this block's, which is what decides where the circuit slot sits: the parent derives it as
     * {@code getSlots(mTier)} ({@code MTEHatch.java:42-44}), 16 on every tier of this line, and
     * {@link MTEHatchDataOrbPort#getCircuitSlot()} spells that as the last of the 17 slots so the two cannot drift.</p>
     */
    public final MTEHatchDataOrbPort pe$dataOrbPort() {
        if (pe$dataOrbPort == null) {
            pe$dataOrbPort = new MTEHatchDataOrbPort(
                this,
                Math.max(1, mTier),
                new String[] { "Data orb repository for multiblocks",
                    "Fills the data orb slot of an elemental duplicator",
                    "Programmed circuit selects the orb (1-16)" });
            pe$attachPort(pe$dataOrbPort);
        }
        return pe$dataOrbPort;
    }

    /** The role 12 port when it already exists; never creates one. */
    public final MTEHatchDataOrbPort pe$dataOrbPortIfAny() {
        return pe$dataOrbPort;
    }

    /**
     * The role 13 port (the assembly line's data access hatch and its three siblings), created the same lazy way. Its
     * slot count is the parent's own tier formula ({@code MTEHatchDataAccess.java:47-49}: 4 on tier 4, 16 above), so
     * nothing about the size is decided here either.
     */
    public final MTEHatchDataAccessPort pe$dataAccessPort() {
        if (pe$dataAccessPort == null) {
            pe$dataAccessPort = new MTEHatchDataAccessPort(
                this,
                Math.max(1, mTier),
                new String[] { "Data access hatch for multiblocks",
                    "Provides assembly line recipes from data sticks",
                    "Sticks: " + (Math.max(1, mTier) == 4 ? 4 : 16), "Right-click with a data stick to load it" });
            pe$attachPort(pe$dataAccessPort);
        }
        return pe$dataAccessPort;
    }

    /** The role 13 port when it already exists; never creates one. */
    public final MTEHatchDataAccessPort pe$dataAccessPortIfAny() {
        return pe$dataAccessPort;
    }

    // ---------------------------------------------------------------- role 9: the debug uncertainty parser

    /**
     * The role 9 port (TecTech's uncertainty resolution hatch, {@code MTEHatchUncertaintyPort}), created the first time it is
     * asked for and then owned by this block for good - lazy like every port above: the prototype MTE the mod registers at
     * startup never forms a multiblock.
     *
     * <p>It exists before the first structure check of the quantum computer, because that check is what asks
     * {@link HatchRoles#pe$attach} for it: the TecTech adder accepts a slot only for a class of its own family
     * ({@code TTMultiblockBase.java:1903}), so the block's answer is the port's tile view
     * ({@link #pe$portTileView}). The tier is this block's, and it changes nothing in the port: the parent's inventory is empty
     * ({@code MTEHatchUncertainty.java:62} / :67 pass a slot count of {@code 0}) and the mass matrix is fixed by the debug parent
     * ({@code MTEHatchCreativeUncertainty.java:40-42}).</p>
     */
    public final MTEHatchUncertaintyPort pe$uncertaintyPort() {
        if (pe$uncertaintyPort == null) {
            pe$uncertaintyPort = new MTEHatchUncertaintyPort(
                this,
                Math.max(1, mTier),
                new String[] { "Uncertainty resolution for multiblocks",
                    "Feeds a TecTech quantum computer a certain state", "No configuration needed: switch it on" });
            pe$attachPort(pe$uncertaintyPort);
        }
        return pe$uncertaintyPort;
    }

    /** The role 9 port when it already exists; never creates one. */
    public final MTEHatchUncertaintyPort pe$uncertaintyPortIfAny() {
        return pe$uncertaintyPort;
    }

    // ---------------------------------------------------------------- roles 14, 15 and 17: the three supply/data ports

    /**
     * The role 14 port (GT++'s infinite water supply, {@code MTEHatchReservoirPort}), created the first time it is asked
     * for and then owned by this block for good - lazy like every port above: the prototype MTE the mod registers at
     * startup never forms a multiblock.
     *
     * <p>It exists before the first structure check of a machine offering a fluid input slot, because that check is what
     * asks {@link HatchRoles#pe$attach} for it: GT's adder accepts a slot only for an {@code MTEHatchInput}
     * ({@code MTEMultiBlockBase.java:2115}), so the block's answer is the port's tile view and the port is that family
     * ({@code MTEHatchReservoir.java:15} -> {@code MTEHatchFluidGenerator} :23 -> {@code MTEHatchInput}). The payload needs
     * no configuration: the parent decides the fluid, the amount and the cycle (see {@link MTEHatchReservoirPort}).</p>
     */
    public final MTEHatchReservoirPort pe$reservoirPort() {
        if (pe$reservoirPort == null) {
            pe$reservoirPort = new MTEHatchReservoirPort(
                this,
                Math.max(1, mTier),
                new String[] { "Water intake for multiblocks", "Draws water out of thin air",
                    "Fills the tank to capacity every 5 seconds" });
            pe$attachPort(pe$reservoirPort);
        }
        return pe$reservoirPort;
    }

    /** The role 14 port when it already exists; never creates one. */
    public final MTEHatchReservoirPort pe$reservoirPortIfAny() {
        return pe$reservoirPort;
    }

    /**
     * The role 15 port (GT++'s air intake, {@code MTEHatchAirIntakePort}), created the same lazy way. Its host keeps its
     * own air intake list ({@code GTPPMultiBlockBase.java:105}) and its adder tests the port's family (:677), which is why
     * the port has to exist before that machine's first structure check.
     */
    public final MTEHatchAirIntakePort pe$airIntakePort() {
        if (pe$airIntakePort == null) {
            pe$airIntakePort = new MTEHatchAirIntakePort(
                this,
                Math.max(1, mTier),
                new String[] { "Air intake for multiblocks", "Draws air in from the surrounding environment",
                    "Needs a free face: keep it unobstructed" });
            pe$attachPort(pe$airIntakePort);
        }
        return pe$airIntakePort;
    }

    /** The role 15 port when it already exists; never creates one. */
    public final MTEHatchAirIntakePort pe$airIntakePortIfAny() {
        return pe$airIntakePort;
    }

    // ---------------------------------------------------------------- 角色 15：数值钩子、气路模式与免堵判据

    /**
     * 进气仓的罐容量（L）；{@link PeAirIntakeRules#PE_CAPACITY_PARENT}（{@code -1}）= 沿用 GT++ 的 128,000 L。
     *
     * <p><b>为什么是钩子而不是常量。</b>三档方块共用同一个端口类（{@link MTEHatchAirIntakePort}），端口在运行期才知道
     * 自己挂在哪个方块上；数值必须问方块，而且默认值必须是"父类原值"，否则任何一个<b>没覆写本钩子</b>的方块
     * （以及将来第三方继承本基类的方块）都会在一夜之间换掉容量。</p>
     */
    public int pe$airIntakeCapacity() {
        return PeAirIntakeRules.PE_CAPACITY_PARENT;
    }

    /** 进气仓每 20 tick 灌入的量（L）；{@link PeAirIntakeRules#PE_PER_SECOND_PARENT}（{@code -1}）= 沿用 GT++ 的 5,000。 */
    public int pe$airIntakePerSecond() {
        return PeAirIntakeRules.PE_PER_SECOND_PARENT;
    }

    /**
     * 免堵判据的半径；{@link PeAirIntakeRules#PE_RADIUS_PARENT}（{@code -1}）= <b>沿用 GT 的正面判据</b>，
     * {@link PeAirIntakeRules#PE_RADIUS_UNLIMITED}（{@code Integer.MAX_VALUE}）= 无条件，{@code 0..n} = 以本方块为中心
     * {@code (2r+1)^3} 内任意一格空气即可。
     *
     * <p>消声仓（角色 7）将来复用同一个钩子与同一个扫描方法（{@link #pe$airClearancePasses()}），本波只有进气仓读它
     * （PLAN §0.0 HOLD 1）。</p>
     */
    public int pe$airClearanceRadius() {
        return PeAirIntakeRules.PE_RADIUS_PARENT;
    }

    /**
     * 本方块带不带角色 15 的<b>维度标记格</b>；默认 {@code false} = <b>没有这一格</b>，未覆写的方块行为逐字节不变。
     *
     * <p>三档里只有泛银河答 {@code true}（{@code MTEHatchPanGalactic}）。这一格<b>不在</b> {@code mInventory} 里
     * （PLAN §0.3 第 2 条）：它是 {@link #pe$dimensionMarkerInventory()} 那一个 1 格适配器，玩家窗口里照常注册一个
     * 真 {@code Slot}，GT 的库存面看不见它。</p>
     */
    public boolean pe$dimensionMarkerSupported() {
        return false;
    }

    /**
     * 标记格的库存对象；<b>永远非 {@code null}</b>（每个方块都有一个空适配器，见 {@code pe$dimensionMarkerSlot} 字段）。
     *
     * <p>集气仓页面的那一半（{@link PEGTHatchGasChamberContainer} 注册 {@code Slot}）与存档那一侧都通过这一点拿同一
     * 对象，所以"哪一格是标记"只有一个答案。没覆写 {@link #pe$dimensionMarkerSupported()} 的方块即使被页面问到，格子里
     * 也永远是空的（页面按支持集决定注册不注册那一格）。</p>
     */
    public final PeDimensionMarkerSlot pe$dimensionMarkerInventory() {
        return pe$dimensionMarkerSlot;
    }

    /** 玩家选的气路模式（{@code 0}/{@code 1}/{@code 2}），见 {@link #PE_OP_AIR_MODE}。 */
    public final int pe$airMode() {
        return pe$airMode;
    }

    /**
     * <b>实际生效</b>的模式：角色 30（{@link HatchRole#HOT_INGOT_ZERO_COOLING}，ordinal 29）开着时<b>强制液态</b>，
     * 否则是玩家选的那一档。
     *
     * <p><b>为什么读的时候叠加而不是写进存档。</b>角色 30 是个开关，关掉之后玩家上一秒选的模式要原样回来；
     * 把 1 写进 {@link #NBT_AIR_MODE} 会让"开过一次角色 30"永久改掉玩家自己的选择（PLAN §0.0 覆盖 2 最后一条）。</p>
     */
    public final int pe$airModeEffective() {
        if (pe$roleEnabled(HatchRole.HOT_INGOT_ZERO_COOLING)) return PeAirIntakeRules.PE_AIR_MODE_LIQUID;
        return pe$airMode;
    }

    /**
     * 写模式；返回是否真的改了。越界值<b>归一成气态</b>（不是宽进：op 那一侧已经先拒绝，能走到这里的是存档与
     * 描述包，那里只能收拾成缺省，见 {@link PeAirIntakeRules#pe$normalizeAirMode}）。
     *
     * <p>更新走的是 {@link #pe$setHarmonySpacetime} 那条路：{@code markDirty()} + 服务端
     * {@code issueTileUpdate()}，因为面板印的就是描述包里的那一份。</p>
     */
    public final boolean pe$setAirMode(int aMode) {
        final int mode = PeAirIntakeRules.pe$normalizeAirMode(aMode);
        if (mode == pe$airMode) return false;
        pe$airMode = mode;
        markDirty();
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
        return true;
    }

    /**
     * 两个端口共用的<b>唯一免堵判据</b>：默认沿用父类（正前方那一格必须是空气），带半径的档位扫一个立方体，
     * 泛银河无条件通过。
     *
     * <p><b>为什么必须共用一处。</b>判据有两份实现就会漂：消声仓将来复用同一个方法（PLAN §0.0 HOLD 1 的最后一句），
     * 三档方块的半径各自覆写同一个钩子，扫描只写一遍。</p>
     *
     * <p><b>默认必须让未覆写的方块完全不变。</b>{@link #pe$airClearanceRadius()} 的默认是
     * {@link PeAirIntakeRules#PE_RADIUS_PARENT}，走的就是 {@code MTEHatchAirIntake.getAirAtSide(getFrontFacing())}
     * （{@code MTEHatchAirIntake.java:69-75}）那一个答案。</p>
     *
     * <p><b>跨区块语义照 GT 的。</b>扫描用的是 {@code getAirOffset}，也就是 GT 自己的 {@code isBlockAir}
     * （{@code BaseTileEntity.java:281-293}、{@code GTUtility.java:2500-2503}）；区块没加载时 GT 会答"是空气"，
     * 这是父类判据本来就有语义，<b>不要</b>在这里另写 {@code world.isAirBlock}（PLAN R7）。</p>
     *
     * <p><b>扫描顺序：由内向外。</b>典型情况（方块旁边就有空气）第一格 {@code (0,0,0)} 就返回，而"把方块整个埋起来"
     * 才走满 {@code (2r+1)^3} 格——暗 125、红 343 次 {@code getAirOffset}，每 20 tick 一次，代价可以忽略。外壳之间的
     * 先后只影响"先命中哪一格"，判据本身是同一格的或运算，所以顺序不是正确性问题，只是别把最可能命中的格排到后面。</p>
     */
    public final boolean pe$airClearancePasses() {
        final int radius = pe$airClearanceRadius();
        if (radius == PeAirIntakeRules.PE_RADIUS_UNLIMITED) return true;
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || base.getWorld() == null) return false;
        // -1（以及任何负数）= 父类原判据：正前方那一格必须是空气（MTEHatchAirIntake.java:69-75 的同一个答案）。
        if (radius < 0) return base.getAirAtSide(base.getFrontFacing());
        // 0..n：以本方块为中心 (2r+1)^3 内任意一格空气即可。d 是切比雪夫距离，所以第 0 圈就是方块自己那一格，
        // 第 1 圈是它的 26 个邻居，与"5x5x5 / 7x7x7"的读法一致。
        for (int d = 0; d <= radius; d++) {
            for (int dx = -d; dx <= d; dx++) {
                for (int dy = -d; dy <= d; dy++) {
                    for (int dz = -d; dz <= d; dz++) {
                        // 内层那三格已经在前几圈问过了：只查当前这一层壳，免得同一个答案问 4 遍。
                        if (Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))) != d) continue;
                        if (base.getAirOffset(dx, dy, dz)) return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * 标记格里的那一叠；空槽答 {@code null}。
     *
     * <p><b>读取入口只有这一条</b>（PLAN §0.0 覆盖 1）：标记是<b>真物品</b>，住在
     * {@link #pe$dimensionMarkerInventory()} 这个 1 格适配器里——不是 {@code mInventory} 的一格，也不是某个 NBT
     * 物品 id。取维度键由 {@link PeDimensionMarker#pe$token(ItemStack)} 回答，本方法只回那一叠。</p>
     *
     * <p>没覆写 {@link #pe$dimensionMarkerSupported()} 的方块读到的永远是 {@code null}（那个适配器从没被写过），
     * 所以"空槽 = 按所在维度产气"这条规则对它们与上一版完全一致。</p>
     */
    public final ItemStack pe$dimensionMarker() {
        return pe$dimensionMarkerSlot.getStackInSlot(PeDimensionMarkerSlot.PE_INDEX);
    }

    // ---------------------------------------------------------------- 角色 15：多气直排（PLAN §0.4 v5）

    /**
     * <b>这一块是不是"泛银河 + 稀有档"</b>——v5 的多气直排只在这一种组合下生效，暗/红两档的稀有档保持旧行为
     * （单项稀有气进罐）。
     *
     * <p>三个调用点共用它，页面与端口因此不会各说一套：端口拿它关掉罐的进料闸门
     * （{@link MTEHatchAirIntakePort#doesHatchMeetConditionsToGenerate()}），产出口
     * （{@link #pe$multiRareOutlet(long)}）拿它决定产不产，集气仓页面拿它决定"存量"那一行画什么。</p>
     *
     * <p><b>为什么判据是 token 而不是 {@code instanceof}。</b>三档方块共用同一个端口类与同一个基类，"哪一档"在运行期
     * 由方块自己回答（{@link #pe$loreBlock()} 是 {@code mName} 的末段，与语言键、lore 键同一个串）；把档位判断收进
     * {@link PeAirIntakeRules#pe$multiRareTier(String, int)} 之后它能被 JUnit 直接断言，端口与页面也不必各自再写一遍。</p>
     */
    public final boolean pe$airMultiRareTier() {
        return PeAirIntakeRules.pe$multiRareTier(pe$loreBlock(), pe$airModeEffective());
    }

    /**
     * 多气直排<b>此刻真的在产</b>吗：{@link #pe$airMultiRareTier()} 之外，角色 15 本身还得开着。
     *
     * <p>与 {@link #pe$airMultiRareTier()} 分开的理由与端口那一侧相同：角色关掉只该让"产出"停下，不该让页面失去
     * 自己的读数（玩家要先能看见这一档是什么，才会去开它）。</p>
     */
    public final boolean pe$airMultiRareActive() {
        return pe$airMultiRareTier() && pe$roleEnabled(HatchRole.AIR_INTAKE);
    }

    /**
     * <b>多气直排的产出口：每 {@link PeAirIntakeRules#PE_TICKS_PER_FILL} tick 把本维度这一档的全部产物推进角色 5。</b>
     *
     * <p><b>为什么在基类、为什么是这个周期。</b>周期与罐的进料周期是同一个数（GT++ 的 {@code getMaxTickTime()}），所以
     * "稀有档不再进罐"之后，这一档的产出节奏与上一版<b>完全对齐</b>——玩家看到的是"同一秒里多出几种气"，不是"频率
     * 变了"。一次投递的量取 {@link PeAirIntakeRules.Product#perDelivery()}（= {@code perSecond}，本切片起<b>不再要求
     * 整除 20</b>），与规格表里的 L/s 同数，<b>不是</b>把 L/s 当每 tick 用（那会差 20 倍），也<b>不是</b>
     * {@code perTick × 20}（那是旧口径，{@code DD} 的 71,428,571 会被截掉 11 L）。</p>
     *
     * <p><b>走的是哪条通道。</b>{@code MTEHatchOutputMEPort#pe$storeBulk(FluidStack, long)}——角色 5 自己的推送
     * api，与物品回收 {@link PeBatchOutputs#deliver} 对那一半走的是<b>同一个方法</b>（{@code PeBatchOutputs.java:223-227}）。
     * 这里<b>不</b>新建队列、不借用 {@link #pe$recoverBigFluid}：那条路的语义是"下一次 20 tick 边界重试"，而宿主对稀有气路
     * 的口径是<b>角色 5 不可用就整批丢弃</b>（不缓存、不回退、不掉地），一条会重试的队列正好与它相反。</p>
     *
     * <p><b>"不可用"的三个答案都在这一处。</b>端口还没建（角色 5 从没注册过，{@link #pe$meOutputHatchPortIfAny()} 答
     * null）、角色 5 关着（{@link MTEHatchOutputMEPort#functional()} 答 false）、ME 网络不在或节点没连上
     * （{@link MTEHatchOutputMEPort#isActive()} 答 false——端口自己的实现是"有代理且代理活跃"，父类
     * {@code MTEHatchOutputME.java:458-461} 同一条）。三种都直接 {@code return}，这一批产物就此消失。第三道询问是必须的：
     * {@code pe$storeBulk} 在角色开着时会把量收进端口自己的账本等一次 flush，网络不在时那个账本就等于一个永久缓存，
     * 与"不缓存"相反（{@code MTEHatchIndustrialPort.java:379-380} 上记着同一条教训）。</p>
     *
     * <p><b>逐条解析、逐条失败。</b>一条产物解析不出来只跳过它（{@link PeAirIntakeFluids#pe$stack} 答 null 并记一行日志），
     * 其余照常进网络；{@code pe$storeBulk} 答 false（AE2 叫不出这条流体）同样是"这一条丢了"，不影响下一条。</p>
     */
    public final void pe$multiRareOutlet(long aTick) {
        if (aTick % PeAirIntakeRules.PE_TICKS_PER_FILL != 0) return;
        if (!pe$airMultiRareActive()) return;
        // 免堵判据与罐同一条：泛银河无条件通过，所以这一行今天恒真；它在这里是为了"判据只有一份"（PLAN §2.1/R7）。
        if (!pe$airClearancePasses()) return;
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || base.getWorld() == null || base.isClientSide()) return;
        // 维度键：标记优先、空槽按方块所在维度（PeAirIntakeRules#pe$dimensionKeyFor，纯函数、可被 JUnit 断言）。
        // 表外的键（例如 De/Pl）答空输出，于是这一拍什么都不推——这是规格，不是解析失败。
        final String dimensionKey = PeAirIntakeRules.pe$dimensionKeyFor(
            PeDimensionMarker.pe$token(pe$dimensionMarker()),
            base.getWorld().provider.dimensionId);
        // 末地那一支要问 SNL：未装时整档回落到主世界那五条（见 PeAirIntakeRules#pe$rareProducts）。
        final PeAirIntakeRules.Product[] products = PeAirIntakeRules
            .pe$rareProducts(dimensionKey, PeAirIntakeFluids.pe$snlPresent(), PeAirIntakeFluids.pe$tstPresent());
        final MTEHatchOutputMEPort port = pe$meOutputHatchPortIfAny();
        // 角色 5 未开/未建/网络不在：整批丢弃（宿主口径，不缓存、不回退、不掉地——见方法注释）。
        if (port == null || !port.functional() || !port.isActive()) return;
        for (final PeAirIntakeRules.Product product : products) {
            final int amount = product.perDelivery();
            if (amount <= 0) continue;
            final net.minecraftforge.fluids.FluidStack stack = PeAirIntakeFluids.pe$stack(product.token, amount);
            // 这一条解析不出来（整合包删了材质）：跳过它，其余条目照常产出。
            if (stack == null) continue;
            // false = AE2 认不出这条流体，或刚好在这一拍角色被关掉：丢掉这一条，不重试。
            port.pe$storeBulk(stack, amount);
        }
        markDirty();
    }

    // ---------------------------------------------------------------- 角色 7：消声仓的三档数值与"本批消耗了什么"

    /**
     * 消声仓的减污比例（千分比）；{@link PeMufflerRefund#PE_REDUCE_PERMILLE_PARENT}（{@code -1}）=
     * <b>沿用 GT 的档位公式</b>（{@code 100 - 12.5 × (tier-1)} 百分比），也是基类默认。
     *
     * <p><b>为什么默认必须是 -1。</b>端口的 {@code calculatePollutionReduction} 在父类<b>字段初始化器</b>里就被
     * 调到（{@code MTEHatchMuffler.java:29}，R4），而那时本类的字段还没初始化；所以 {@code -1} 不只是"没覆写"的
     * 暗号，它还是构造期那一次调用的唯一安全答案。三档方块各自覆写成 750 / 875 / 1000（{@link PeMufflerRefund}）。</p>
     */
    public int pe$mufflerReductionPermille() {
        return PeMufflerRefund.PE_REDUCE_PERMILLE_PARENT;
    }

    /**
     * 消声仓每次配方结算<b>命中概率</b>（万分比）；{@link PeMufflerRefund#PE_CHANCE_PERMYRIAD_OFF}（{@code 0}）
     * = <b>永不命中</b>，也就是所有未覆写方块（以及这一功能出现之前）的行为。
     *
     * <p>三档方块覆写成 100 / 250 / 500，即 1% / 2.5% / 5%（PLAN §0.0 HOLD 1 v4-b 第一步）。掷骰的<b>随机源</b>不在
     * 这里：C 在注入点用 GT 的 {@code XSTR} 掷，本钩子只回答"概率是多少"。</p>
     */
    public int pe$mufflerChancePermyriad() {
        return PeMufflerRefund.PE_CHANCE_PERMYRIAD_OFF;
    }

    /**
     * 命中后的返还率（千分比）；{@link PeMufflerRefund#PE_REFUND_PERMILLE_OFF}（{@code 0}）= 不返还。
     *
     * <p>三档方块覆写成 <b>1 / 5 / 10</b>（千分比），即 0.1% / 0.5% / 1%（PLAN §0.0 HOLD 1 v4-b 第二步；同一组比例的
     * 万分比写法是 10 / 50 / 100，别把两套分母混用，见 {@link PeMufflerRefund})。逐物品类型向下取整、
     * 余数丢弃、<b>不跨批累计</b>——这是"每次运行"的语义，所以本机制<b>没有</b>账本、<b>没有</b> NBT 键。</p>
     */
    public int pe$mufflerRefundPermille() {
        return PeMufflerRefund.PE_REFUND_PERMILLE_OFF;
    }

    /**
     * <b>一笔配方结算刚刚扣掉了什么</b>：每种物品一份"消耗了多少枚"的净差量（{@code null} = 这一批没有物品消耗）。
     *
     * <p>调用方是角色 7 的两个注入点：锁定配方走 {@code PeGtRecipeInputMixin}（
     * {@code SingleRecipeCheck#checkRecipeInputs(true, ...)} 的 HEAD 快照 + RETURN 差量），未锁定配方走
     * {@code PeGtRecipeConsumeMixin}（{@code GTRecipe#consumeInput} 的 HEAD 快照 + RETURN 差量）；两边都按
     * {@code GTUtility.areStacksEqual} 归并做差，再由 {@link #pe$claimRecipeRefundPath(byte)} 保证同一批只认一条路。
     * <b>一次调用 = 一批真消耗</b>，所以掷骰天然"每批一次"、不需要幂等计数（PLAN §0.0 HOLD 1 的实现接入点第 1 条）。</p>
     *
     * <p><b>默认什么都不做</b>，这是刻意的：没有角色 7 的方块、角色关掉的方块、以及一切未覆写本方法的第三方方块，
     * 行为与上一版逐字节相同。{@code PeBigParallel.moduleHost(machine, HatchRole.MUFFLER)} 只会在"本方块在机器里且
     * 角色开着"时把方块交出去，所以空实现的这一层只是保险；三档方块都没有覆写它，真正干活的就是这里的实现。</p>
     *
     * <p><b>三步（PLAN §0.0 HOLD 1 v4-b）。</b>①{@link PeMufflerRefund#pe$triggered(int, int)} 掷一次，随机源是 GT 的
     * {@link XSTR#XSTR_INSTANCE}（{@code GTHatchConfig.mufflerForceTrigger()} 为真时点数固定传 0 = 必中，概率表不动）；
     * ②命中后逐物品类型 {@link PeMufflerRefund#pe$refund(long, int)}（long 里乘、floor、余数丢弃、不跨批累计）；
     * ③产物交给 {@code storePartial(stack, false)}——收不下 / 角色 4 未开 / ME 离线就<b>这一次不发</b>（不记账、
     * 不掉地、下次重新掷骰）。<b>没有</b> NBT 键、<b>没有</b>账本：这套机制无状态。</p>
     */
    public void pe$onInputsConsumed(ItemStack[] consumed) {
        if (consumed == null || consumed.length == 0) return;
        if (!pe$roleEnabled(HatchRole.MUFFLER)) return;
        final int chance = pe$mufflerChancePermyriad();
        if (chance <= 0) return;
        // 第一步·掷骰：一次结算一次掷（调用点就是一次 checkRecipeInputs(true, ...)），空差量在这里已经退出了，
        // 所以没有"空转也消耗随机序列"这件事（PLAN §0.0 HOLD 1 的实现接入点第 3 条）。
        final int roll = GTHatchConfig.mufflerForceTrigger() ? 0
            : XSTR.XSTR_INSTANCE.nextInt(PeMufflerRefund.PE_PERMYRIAD);
        if (!PeMufflerRefund.pe$triggered(roll, chance)) return;
        final int permille = pe$mufflerRefundPermille();
        if (permille <= 0) return;
        // 产物走方块自己的输出总线：角色 4 关着 = 没有输出面，ME 离线 = 这一次不发放；两者都在发放**之前**判，
        // 所以"角色 4 未开/ME 离线"不会先发出半批再停手。
        if (!pe$roleEnabled(HatchRole.ME_OUTPUT_BUS) || !isActive()) return;
        pe$grantMufflerRefund(consumed, permille, roll);
    }

    /**
     * 命中之后的发放：先按类型算量，再<b>整批模拟一次、整批提交一次</b>——任何一类收不下就整批不发放，符合
     * "收不下 / 角色 4 未开 / ME 离线 → 这一次不发放，不记账、不掉地"（PLAN §0.0 HOLD 1 第 2 步）。
     *
     * <p><b>为什么模拟在先。</b>{@code storePartial(stack, true)} 是本树到处在用的"先问再交"（{@code PeAlchemyChambers}
     * 的 {@code pe$apply} 等）：只提交的话，第二类失败时第一类已经进了缓存，"这一次不发放"就变成"发一半"。模拟用的是
     * 自己的副本，因为提交会把它接下的那一堆清零（{@code MTEHatchProjectEBase#pe$storePartial} 末尾
     * {@code stack.stackSize = 0}）。</p>
     *
     * <p><b>逐类型、不跨类型合并。</b>差量已经在注入点按 {@code GTUtility.areStacksEqual}（含 NBT）归并过，所以这里
     * 一个条目就是一类物品，{@link PeMufflerRefund#pe$refund(long, int)} 的 floor 也就正好是"逐物品类型向下取整、
     * 余数丢弃"。{@code stackSize} 是 {@code int}，{@code permille <= 1000} 保证返还量不会比消耗量更大，所以一次
     * {@code storePartial} 装得下这一类的全部返还量。</p>
     *
     * <p><b>维度标记格不会被写。</b>它根本不在 {@code mInventory} 里（PLAN §0.3 第 2 条），而
     * {@code storePartial} 走的是 AE2 缓存，不是对库存数组的遍历——所以这里没有"跳过某一格"的代码，也没有回归面。</p>
     *
     * @param consumed 每类物品"本批实际消耗了多少枚"，{@code stackSize} 就是那个数
     * @param permille 这一档的返还率（千分比）
     * @param roll     已经掷出来的那个点数，只用于诊断行
     */
    private void pe$grantMufflerRefund(ItemStack[] consumed, int permille, int roll) {
        final ItemStack[] products = new ItemStack[consumed.length];
        long units = 0L;
        for (int i = 0; i < consumed.length; i++) {
            final ItemStack type = consumed[i];
            if (type == null || type.stackSize <= 0) continue;
            final long refund = PeMufflerRefund.pe$refund(type.stackSize, permille);
            if (refund <= 0L) continue;
            final ItemStack product = type.copy();
            product.stackSize = (int) Math.min(refund, (long) Integer.MAX_VALUE);
            products[i] = product;
            units += product.stackSize;
        }
        if (units <= 0L) return;
        for (ItemStack product : products) {
            if (product != null && !storePartial(product.copy(), true)) return;
        }
        long granted = 0L;
        for (ItemStack product : products) {
            if (product == null) continue;
            if (!storePartial(product.copy(), false)) {
                // 模拟说收得下、提交却说收不下：与"收不下"同一条语义——这一次不发放，剩下的也不再发。
                return;
            }
            granted += product.stackSize;
        }
        if (GTHatchConfig.outputDebug()) PELogger.logInfo(
            "[PEMuffler] recycle hit roll=" + roll
                + " chance=" + pe$mufflerChancePermyriad()
                + " permille=" + permille
                + " types=" + consumed.length
                + " granted=" + granted);
    }

    // ---------------------------------------------------------------- 角色 7 的注入桥：这一批属于哪台机器

    /**
     * <b>"当前这一批配方结算属于哪台机器"，供注入点读取的线程内引用。</b>
     *
     * <p><b>为什么需要它。</b>{@code SingleRecipeCheck} 不持有机器（字段只有 {@code recipe}/{@code recipeMap}/
     * {@code itemCost}/{@code fluidCost}），机器在<b>调用方</b> {@code ParallelHelper.machine}
     * （{@code ParallelHelper.java:29}）。所以 {@code PeGtParallelHelperMixin} 在
     * {@code ParallelHelper#determineParallel()} 的 HEAD/RETURN 上把 {@code this.machine} 立起来又清掉，
     * {@code PeGtRecipeInputMixin}（锁定配方）与 {@code PeGtRecipeConsumeMixin}（未锁定配方）只读它——<b>不新造第二张
     * "机器 → 方块"表</b>，那张表只有 {@link PeBigParallel} 的 {@code PE_HOSTS} 一张（{@code hostOf}/{@code moduleHost}）。</p>
     *
     * <p><b>为什么是线程内引用而不是字段。</b>与 {@link PeBigParallel#pe$markHelperReplaced(boolean)} 那个
     * {@code PE_CHECK} 同一条理由：两次写读在同一次 {@code determineParallel} 调用、同一条服务端线程上，而按机器做键
     * 要手工清、方法抛异常时还会留脏。只收 {@code MTEMultiBlockBase}（单方块机器不可能挂着消声仓角色），别的机器一律
     * 清空，于是常见路径上连一次 {@code get} 都没有。</p>
     *
     * <p><b>本批走的是哪条消耗路径（本切片的去重）。</b>{@code ParallelHelper#determineParallel} 有两条扣物品的路：
     * 有配方锁定检查器时走 {@code SingleRecipeCheck#checkRecipeInputs(true, …)}（{@code ParallelHelper.java:479}、:513），
     * 否则走 {@code inputConsumer.consume} → {@code GTRecipe#consumeInput}（:485/490/492、:517）。读 5.09.51.482 源码，
     * 两者在<b>同一次</b> {@code determineParallel} 里互斥：:479/:513 在 {@code recipeCheck != null} 分支，:485-492 在
     * {@code recipeCheck == null} 的 else 分支，:517 也是 else 分支。所以正常情况下不会重复记账；这里的 {@code path}
     * 仍是<b>同一批只认一条路</b>的闸门（先到先得，同一条路可多次调用——批处理模式本来就有第二次真扣），免得将来 GT
     * 换分支或第三方 helper 把两条路混跑时，同一批消耗被回收两次。</p>
     */
    private static final class PeRecipeBridge {

        private final IVoidable machine;
        /** {@link #PE_RECIPE_PATH_NONE} 直到本批第一条消耗路径认领它；之后只允许同一条路径再进来。 */
        private byte path;

        private PeRecipeBridge(IVoidable machine) {
            this.machine = machine;
        }
    }

    private static final ThreadLocal<PeRecipeBridge> PE_RECIPE_BRIDGE = new ThreadLocal<PeRecipeBridge>();

    /**
     * <b>预演/报价的嵌套深度。</b>无线预付（{@code PeGtPrepaidHelperMixin#pe$buildPrepaid}）会拿<b>输入的副本</b>跑一次
     * 完整的 {@code build()} 来问时长与电价；那一次 {@code GTRecipe#consumeInput} 扣的是副本，不是玩家的东西。
     * 深度 &gt; 0 时 {@link #pe$claimRecipeRefundPath(byte)} 一律答 {@code false}，所以报价不会掷骰、不会返还真货；
     * 真正的提交（{@code pe$finishPrepaid}）又发生在 {@code determineParallel} 之外、桥已清空，因此也拿不到宿主——这是
     * 已知的覆盖边界，写在 {@code PeGtRecipeConsumeMixin} 的类注释里。</p>
     */
    private static final ThreadLocal<Integer> PE_RECIPE_PREVIEW = new ThreadLocal<Integer>();

    /** 本批还没有任何路径认领（正常路径上只在 {@code determineParallel} 体内出现）。 */
    public static final byte PE_RECIPE_PATH_NONE = 0;
    /** 锁定配方：{@code SingleRecipeCheck#checkRecipeInputs(true, …)}。 */
    public static final byte PE_RECIPE_PATH_LOCKED = 1;
    /** 未锁定配方：{@code GTRecipe#consumeInput}（默认 {@code inputConsumer}）。 */
    public static final byte PE_RECIPE_PATH_UNLOCKED = 2;

    /** 进入一次 {@code ParallelHelper#determineParallel()}；见 {@link #PeRecipeBridge}。 */
    public static void pe$enterRecipeMachine(IVoidable machine) {
        if (machine instanceof MTEMultiBlockBase) PE_RECIPE_BRIDGE.set(new PeRecipeBridge(machine));
        else PE_RECIPE_BRIDGE.remove();
    }

    /** 离开那次调用：{@code remove()} 而不是 {@code set(null)}，线程池里的线程不替上一次的机器留引用。 */
    public static void pe$leaveRecipeMachine() {
        PE_RECIPE_BRIDGE.remove();
    }

    /** 这台机器，或 {@code null}（不在一次结算里、或机器不是多方块）。注入点拿不到就零效果退出。 */
    public static IVoidable pe$recipeMachine() {
        final PeRecipeBridge bridge = PE_RECIPE_BRIDGE.get();
        return bridge == null ? null : bridge.machine;
    }

    /**
     * <b>同一批消耗只让一条路径回收。</b>第一条带着"本批有真消耗"的路径（{@link #PE_RECIPE_PATH_LOCKED} 或
     * {@link #PE_RECIPE_PATH_UNLOCKED}）认领这一批；之后同一条路径可以继续（批处理模式的第二次真扣、锁定检查器构建期
     * 的两段真扣），另一条路径一律答 {@code false}。不在一次结算里、或正处于预演/报价（{@link #PE_RECIPE_PREVIEW}）
     * 时也答 {@code false}——注入点因此零效果退出，不掷骰、不返还。
     */
    public static boolean pe$claimRecipeRefundPath(byte path) {
        if (path == PE_RECIPE_PATH_NONE) return false;
        final Integer preview = PE_RECIPE_PREVIEW.get();
        if (preview != null && preview.intValue() > 0) return false;
        final PeRecipeBridge bridge = PE_RECIPE_BRIDGE.get();
        if (bridge == null) return false;
        if (bridge.path == PE_RECIPE_PATH_NONE) {
            bridge.path = path;
            return true;
        }
        return bridge.path == path;
    }

    /** 进入一次预演/报价（见 {@link #PE_RECIPE_PREVIEW}）；按深度配对，必须与 {@link #pe$leaveRecipePreview()} 成对调用。 */
    public static void pe$enterRecipePreview() {
        final Integer depth = PE_RECIPE_PREVIEW.get();
        PE_RECIPE_PREVIEW.set(depth == null ? Integer.valueOf(1) : Integer.valueOf(depth.intValue() + 1));
    }

    /** 离开一次预演/报价；深度归零时 {@code remove()}，线程池里的线程不留状态。 */
    public static void pe$leaveRecipePreview() {
        final Integer depth = PE_RECIPE_PREVIEW.get();
        if (depth == null || depth.intValue() <= 1) PE_RECIPE_PREVIEW.remove();
        else PE_RECIPE_PREVIEW.set(Integer.valueOf(depth.intValue() - 1));
    }

    // ---------------------------------------------------------------- roles 31 and 32: the quantum beam pair

    /**
     * The range of role 31's beam energy, in keV, and its default.
     *
     * <p>The bounds are this mod's own, not a GT constant: {@code BeamInformation} carries the energy as a bare
     * {@code float} with no range of its own ({@code BeamInformation.java:13-19}, read back at :21-23), so a tag edited
     * by hand, or written by a build with another cap, is the only thing that could leave it - and the clamp on the way
     * in is what keeps it inside.</p>
     */
    public static final int PE_BEAM_ENERGY_MIN = 1;
    public static final int PE_BEAM_ENERGY_MAX = 7500;
    public static final int PE_BEAM_ENERGY_DEFAULT = 1000;
    /** {@link #PE_BEAM_ENERGY_MIN}..{@link #PE_BEAM_ENERGY_MAX}'s twin for role 31's focus, in the same no-range payload. */
    public static final int PE_BEAM_FOCUS_MIN = 1;
    public static final int PE_BEAM_FOCUS_MAX = 100;
    public static final int PE_BEAM_FOCUS_DEFAULT = 50;
    /**
     * Role 31's particle choice, and its default: {@code true} is the photon, {@code false} the electron.
     *
     * <p>The ids are ordinals of GT:NH's {@code Particle} enum - ELECTRON 0, PHOTON 1
     * ({@code Particle.java:7-8}) - and {@code BeamInformation}'s constructor takes the id and resolves the enum with it
     * ({@code BeamInformation.java:16-18}), so an id outside 0..4 would throw there; the block stores the choice as a
     * boolean and never as a raw id for exactly that reason.</p>
     */
    public static final boolean PE_BEAM_PHOTON_DEFAULT = true;
    /**
     * The range both quantum roles' frequency is clamped to, and its default. The bounds are
     * {@link PeQuantumBeamRegistry#PE_FREQUENCY_MIN}..{@link PeQuantumBeamRegistry#PE_FREQUENCY_MAX}: one table decides
     * what a legal frequency is, and the block only repeats it here so the GUI and the load agree with it.
     */
    public static final int PE_BEAM_FREQUENCY_DEFAULT = 1;
    /**
     * Role 31's particle selector and its range: four states, one per particle a source chamber can feed, in the order
     * {@link PeQuantumBeam#pe$particleId(int, boolean)} reads them - electron, neutron, proton, alpha.
     *
     * <p>The photon is <b>not</b> a state of this selector: it is the toggle beside it
     * ({@link #pe$beamPhotonMode()}), which overrides whatever this selector says. That is the one place the choice is
     * made, so the two fields can never disagree about which particle a beam carries.</p>
     */
    public static final int PE_BEAM_PARTICLE_MIN = 0;
    public static final int PE_BEAM_PARTICLE_MAX = PeQuantumBeam.PE_PARTICLE_SELECTOR_COUNT - 1;
    public static final int PE_BEAM_PARTICLE_DEFAULT = PE_BEAM_PARTICLE_MIN;

    /** Role 31's energy tag; see {@link #PE_BEAM_ENERGY_MIN}. */
    public static final String NBT_BEAM_ENERGY = "peBeamEnergy";
    /** Role 31's focus tag; see {@link #PE_BEAM_FOCUS_MIN}. */
    public static final String NBT_BEAM_FOCUS = "peBeamFocus";
    /** Role 31's particle choice tag; see {@link #PE_BEAM_PHOTON_DEFAULT}. */
    public static final String NBT_BEAM_PHOTON = "peBeamPhoton";
    /** Role 31's frequency tag; see {@link #PE_BEAM_FREQUENCY_DEFAULT}. */
    public static final String NBT_BEAM_FREQUENCY = "peBeamFrequency";
    /** Role 32's frequency tag; the observer has no other parameter. */
    public static final String NBT_BEAM_OBSERVER_FREQUENCY = "peBeamObserverFrequency";
    /**
     * Role 31's particle selector tag. A key of this wave, so it is absent on every block saved by an earlier build and
     * loads as {@link #PE_BEAM_PARTICLE_DEFAULT} - the same rule the five keys above follow.
     */
    public static final String NBT_BEAM_PARTICLE = "peBeamParticle";

    /**
     * The five parameters of roles 31 and 32 as one wire format, used by
     * {@code PEGTHatchNetwork.SetBeamParameterMessage} and answered by {@link #pe$setBeamParameter}: one number per
     * message, and this constant says which number it is.
     *
     * <p>The four of role 31 are the emitter's own ({@link #pe$setBeamEnergy(int)}, {@link #pe$setBeamFocus(int)},
     * {@link #pe$setBeamPhotonMode(boolean)}, {@link #pe$setBeamFrequency(int)}, {@link #pe$setBeamParticle(int)}), and
     * {@link #PE_BEAM_FIELD_OBSERVER_FREQUENCY} is role 32's single one. They are numbered rather than ASCII names because
     * the field travels as an {@code int} next to the role index, and the handler refuses any field that does not belong to
     * the role that arrived with it.</p>
     */
    public static final int PE_BEAM_FIELD_ENERGY = 0;
    public static final int PE_BEAM_FIELD_FOCUS = 1;
    /** Role 31's photon toggle: {@code 0} is off, anything else is on. */
    public static final int PE_BEAM_FIELD_PHOTON = 2;
    public static final int PE_BEAM_FIELD_FREQUENCY = 3;
    /** Role 31's particle selector, in {@link #PE_BEAM_PARTICLE_MIN}..{@link #PE_BEAM_PARTICLE_MAX}. */
    public static final int PE_BEAM_FIELD_PARTICLE = 4;
    /** Role 32's frequency; the observer has no other field. */
    public static final int PE_BEAM_FIELD_OBSERVER_FREQUENCY = 5;
    /** The highest field id, so the handler can refuse anything above the range it knows without a default case. */
    public static final int PE_BEAM_FIELD_MAX = PE_BEAM_FIELD_OBSERVER_FREQUENCY;

    /**
     * The role 31 port ({@link MTEHatchQuantumEmitterPort}), created the first time it is asked for and then owned by this
     * block for good - lazy like every port above, because the prototype MTE the mod registers at startup never forms a
     * multiblock.
     *
     * <p>Its family is the emitting half of GT:NH's beamline hatches, which is the class the four beamline hosts test with
     * {@code instanceof} when they collect a hatch ({@code MTETargetChamber.java:121-122},
     * {@code MTELINAC.java:221-222}, {@code MTESynchrotron.java:551-552}); the port exists before the first structure
     * check of such a machine because that check is what asks {@link HatchRoles#pe$attach} for it
     * ({@link #pe$ensurePorts}).</p>
     */
    public final MTEHatchQuantumEmitterPort pe$quantumEmitterPort() {
        if (pe$quantumEmitterPort == null) {
            pe$quantumEmitterPort = new MTEHatchQuantumEmitterPort(
                this,
                Math.max(1, mTier),
                new String[] { "Quantum beam emitter for multiblocks", "Emits one fixed-frequency beam",
                    "Two emitters on one frequency decohere the whole band" });
            pe$attachPort(pe$quantumEmitterPort);
        }
        return pe$quantumEmitterPort;
    }

    /** The role 31 port when it already exists; never creates one. */
    public final MTEHatchQuantumEmitterPort pe$quantumEmitterPortIfAny() {
        return pe$quantumEmitterPort;
    }

    /**
     * The role 32 port ({@link MTEHatchQuantumObserverPort}), created the same lazy way; its family is the receiving half
     * of the same beamline hatching ({@code MTEHatchInputBeamline.java:16}, collected by the same four hosts at the line
     * numbers above).
     */
    public final MTEHatchQuantumObserverPort pe$quantumObserverPort() {
        if (pe$quantumObserverPort == null) {
            pe$quantumObserverPort = new MTEHatchQuantumObserverPort(
                this,
                Math.max(1, mTier),
                new String[] { "Quantum beam observer for multiblocks", "Reads the beam of one fixed frequency",
                    "Two observers on one frequency decohere the whole band" });
            pe$attachPort(pe$quantumObserverPort);
        }
        return pe$quantumObserverPort;
    }

    /** The role 32 port when it already exists; never creates one. */
    public final MTEHatchQuantumObserverPort pe$quantumObserverPortIfAny() {
        return pe$quantumObserverPort;
    }

    /** Role 31's beam energy in keV, inside {@link #PE_BEAM_ENERGY_MIN}..{@link #PE_BEAM_ENERGY_MAX}. */
    public final int pe$beamEnergy() {
        return pe$beamEnergy;
    }

    /** Role 31's focus, inside {@link #PE_BEAM_FOCUS_MIN}..{@link #PE_BEAM_FOCUS_MAX}. */
    public final int pe$beamFocus() {
        return pe$beamFocus;
    }

    /** Role 31's particle choice: {@code true} for the photon, {@code false} for the electron (see {@link #PE_BEAM_PHOTON_DEFAULT}). */
    public final boolean pe$beamPhotonMode() {
        return pe$beamPhotonMode;
    }

    /** Role 31's frequency, inside {@link PeQuantumBeamRegistry#PE_FREQUENCY_MIN}..{@link PeQuantumBeamRegistry#PE_FREQUENCY_MAX}. */
    public final int pe$beamFrequency() {
        return pe$beamFrequency;
    }

    /** Role 32's frequency, on the same range as {@link #pe$beamFrequency()}. */
    public final int pe$beamObserverFrequency() {
        return pe$beamObserverFrequency;
    }

    /** {@link #pe$beamEnergy()}'s one clamp: the load and every later writer go through it. */
    public static int pe$clampBeamEnergy(int keV) {
        return Math.max(PE_BEAM_ENERGY_MIN, Math.min(PE_BEAM_ENERGY_MAX, keV));
    }

    /** {@link #pe$beamFocus()}'s one clamp, on the same rule. */
    public static int pe$clampBeamFocus(int focus) {
        return Math.max(PE_BEAM_FOCUS_MIN, Math.min(PE_BEAM_FOCUS_MAX, focus));
    }

    /** The clamp both frequencies go through: {@link #pe$beamFrequency()} and {@link #pe$beamObserverFrequency()}. */
    public static int pe$clampBeamFrequency(int frequency) {
        return Math.max(PeQuantumBeamRegistry.PE_FREQUENCY_MIN, Math.min(PeQuantumBeamRegistry.PE_FREQUENCY_MAX, frequency));
    }

    /** Role 31's particle selector, inside {@link #PE_BEAM_PARTICLE_MIN}..{@link #PE_BEAM_PARTICLE_MAX}. */
    public final int pe$beamParticle() {
        return pe$beamParticle;
    }

    /** The clamp the particle selector goes through: {@link #pe$beamParticle()}'s range and nothing else. */
    public static int pe$clampBeamParticle(int selector) {
        return Math.max(PE_BEAM_PARTICLE_MIN, Math.min(PE_BEAM_PARTICLE_MAX, selector));
    }

    /**
     * <b>The six write points of roles 31 and 32's parameters.</b> Every one of them goes through the clamp that already
     * owns the range ({@link #pe$clampBeamEnergy}, {@link #pe$clampBeamFocus}, {@link #pe$clampBeamFrequency},
     * {@link #pe$clampBeamParticle}) - there is no second clamp anywhere, and the {@link #markDirty()} is the same call
     * every other parameter of this block makes, so the tag reaches the next save.
     *
     * <p><b>The two frequencies also reconcile the claim.</b> A claim in {@link PeQuantumBeamRegistry} is filed per
     * frequency, so a retune has to release the old one now and not on the next second-long tick: the same
     * {@link #pe$syncQuantumBeam()} the GUI switch calls from {@link #pe$mutate} runs here, which is what keeps the table
     * from carrying a frequency this block no longer emits on. That call is a no-op on a block that is not in a world yet
     * ({@link #pe$syncQuantumBeam} returns on a null or client side tile), which is why a caller may use these setters
     * unconditionally.</p>
     *
     * <p>The out of range value is clamped and stored as the clamped one, never refused: a text field is a client's guess,
     * and the panel is re-pushed with what the block really holds ({@code PEGTHatchNetwork.SetBeamParameterHandler}), so
     * the player sees the correction instead of a number that silently did nothing.</p>
     */
    public final void pe$setBeamEnergy(int keV) {
        final int next = pe$clampBeamEnergy(keV);
        if (next == pe$beamEnergy) return;
        pe$beamEnergy = next;
        markDirty();
    }

    /** {@link #pe$setBeamEnergy(int)}'s twin for role 31's focus, through {@link #pe$clampBeamFocus}. */
    public final void pe$setBeamFocus(int focus) {
        final int next = pe$clampBeamFocus(focus);
        if (next == pe$beamFocus) return;
        pe$beamFocus = next;
        markDirty();
    }

    /**
     * Role 31's photon toggle. A boolean has no range, so there is no clamp to go through - the value is stored as asked
     * and the next beam carries the photon ({@link PeQuantumBeam#pe$particleId(int, boolean)}).
     */
    public final void pe$setBeamPhotonMode(boolean photon) {
        if (photon == pe$beamPhotonMode) return;
        pe$beamPhotonMode = photon;
        markDirty();
    }

    /** Role 31's frequency, through {@link #pe$clampBeamFrequency}; retunes the claim as well, see the block above. */
    public final void pe$setBeamFrequency(int frequency) {
        final int next = pe$clampBeamFrequency(frequency);
        if (next == pe$beamFrequency) return;
        pe$beamFrequency = next;
        markDirty();
        pe$syncQuantumBeam();
    }

    /** Role 32's single parameter, through the same {@link #pe$clampBeamFrequency}. */
    public final void pe$setBeamObserverFrequency(int frequency) {
        final int next = pe$clampBeamFrequency(frequency);
        if (next == pe$beamObserverFrequency) return;
        pe$beamObserverFrequency = next;
        markDirty();
        pe$syncQuantumBeam();
    }

    /** Role 31's particle selector, through {@link #pe$clampBeamParticle}. */
    public final void pe$setBeamParticle(int selector) {
        final int next = pe$clampBeamParticle(selector);
        if (next == pe$beamParticle) return;
        pe$beamParticle = next;
        markDirty();
    }

    /**
     * <b>The GT particle id this block's beam carries</b>: the photon while the toggle is on, otherwise the selector's
     * particle - {@link PeQuantumBeam#pe$particleId(int, boolean)} decides it, and the port reads it once per tick.
     */
    public final int pe$beamParticleId() {
        return PeQuantumBeam.pe$particleId(pe$beamParticle, pe$beamPhotonMode);
    }

    /**
     * <b>The one number the beam and the bill are both built from:</b> the block's clamped energy, capped by the source
     * ceiling of the particle it is emitted as ({@link PeQuantumBeam#pe$effectiveEnergyKeV}).
     *
     * <p>A 7000 keV electron beam is a 5000 keV beam ({@code Particle.java:7}) - the source cannot feed more - and the
     * owner pays for 5000. The clamped energy is passed in explicitly, so this method cannot acquire a second clamp:
     * {@link #pe$clampBeamEnergy} is the only one, and it already ran on the way into the field.</p>
     */
    public final int pe$beamEffectiveEnergyKeV() {
        return PeQuantumBeam.pe$effectiveEnergyKeV(pe$clampBeamEnergy(pe$beamEnergy), pe$beamParticleId());
    }

    /**
     * <b>What one second of this block's beam costs its owner, in EMC</b>:
     * {@code ceil(4096 * effectiveEnergyKeV / 1000 * focus / 100)} ({@link PeQuantumBeam#pe$emcBill}).
     *
     * <p>The energy it is computed from is {@link #pe$beamEffectiveEnergyKeV()} - the same number the published
     * {@code BeamInformation} carries - so the price and the beam can never describe two different settings. The focus is
     * passed through its own clamp on the way in, for the same "one clamp per parameter" reason the energy is.</p>
     */
    public final int pe$beamEmcBill() {
        return PeQuantumBeam.pe$emcBill(pe$beamEffectiveEnergyKeV(), pe$clampBeamFocus(pe$beamFocus));
    }

    /**
     * <b>One parameter of roles 31 and 32, as a client typed or clicked it.</b> The server side half of
     * {@code PEGTHatchNetwork.SetBeamParameterMessage}: the role and the field have to agree with each other before a
     * value is stored, so a hand built packet cannot write the observer's frequency through the emitter's row or reach a
     * role this block does not carry.
     *
     * <p>The value itself is not validated here - each setter clamps through the one clamp its parameter owns (see
     * {@link #pe$setBeamEnergy(int)} and its five siblings) - and a {@code false} answer covers both "refused" and
     * "already held that value", because the caller's answer is the re-pushed panel either way.</p>
     *
     * @param role  the row the panel was showing; only {@link HatchRole#QUANTUM_BEAM_EMITTER} and
     *              {@link HatchRole#QUANTUM_BEAM_OBSERVER} are answered
     * @param field one of {@link #PE_BEAM_FIELD_ENERGY}..{@link #PE_BEAM_FIELD_MAX}
     * @param value the number as the client parsed it; the range is the setter's
     */
    public final boolean pe$setBeamParameter(HatchRole role, int field, int value) {
        if (role != HatchRole.QUANTUM_BEAM_EMITTER && role != HatchRole.QUANTUM_BEAM_OBSERVER) return false;
        if (field < 0 || field > PE_BEAM_FIELD_MAX) return false;
        if (!pe$supportsRole(role) || !pe$isRegistered(role)) return false;
        // Role 32 owns one field; every other field of the wire format belongs to role 31.
        if (role == HatchRole.QUANTUM_BEAM_OBSERVER) {
            if (field != PE_BEAM_FIELD_OBSERVER_FREQUENCY) return false;
            pe$setBeamObserverFrequency(value);
            return true;
        }
        switch (field) {
            case PE_BEAM_FIELD_ENERGY:
                pe$setBeamEnergy(value);
                return true;
            case PE_BEAM_FIELD_FOCUS:
                pe$setBeamFocus(value);
                return true;
            case PE_BEAM_FIELD_PHOTON:
                pe$setBeamPhotonMode(value != 0);
                return true;
            case PE_BEAM_FIELD_FREQUENCY:
                pe$setBeamFrequency(value);
                return true;
            case PE_BEAM_FIELD_PARTICLE:
                pe$setBeamParticle(value);
                return true;
            default:
                return false;
        }
    }

    /**
     * Reconciles this block's two claims in {@link PeQuantumBeamRegistry} with its own role bits and parameters - the only
     * place either claim is filed or dropped, called from {@link #pe$mutate} (a GUI switch, i.e. at once) and from
     * {@link #onPostTick} once per second (a world load, a chunk reload, a retuned frequency).
     *
     * <p><b>Why the gate is {@link #pe$roleEnabled} and not {@link #pe$isRegistered}.</b> The GUI's off is
     * {@code PE_OP_DISABLE}, which keeps the bit in the registered set and clears only the active one ("Keep it registered:
     * the slot stays ours", the {@code PE_OP_DISABLE} branch of {@link #pe$applyFromGui}); a rule keyed on registration
     * would keep counting a block the player switched off, and the frequency would stay decohered by a block that does
     * nothing. {@code pe$roleEnabled} is the active bit folded with {@link GTHatchConfig#enabled()} (:761-763), which is
     * the same answer every port's {@link HatchPort#functional()} gives.</p>
     *
     * <p><b>Why the frequency is remembered.</b> A claim is filed per frequency, so a block that is retuned - or switched
     * off and later back on at another frequency - has to release the frequency it held, and the two memo fields
     * ({@code -1} = none) are that memory. They are derived state and are never saved: the table itself does not survive
     * a save, and a fresh instance files its claim again on its first post-tick.</p>
     */
    private void pe$syncQuantumBeam() {
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || !base.isServerSide() || base.getWorld() == null) return;
        final World world = base.getWorld();
        pe$emitterClaim = pe$syncBeamClaim(world, HatchRole.QUANTUM_BEAM_EMITTER, pe$beamFrequency, true, pe$emitterClaim);
        pe$observerClaim = pe$syncBeamClaim(
            world,
            HatchRole.QUANTUM_BEAM_OBSERVER,
            pe$beamObserverFrequency,
            false,
            pe$observerClaim);
    }

    /**
     * One side of {@link #pe$syncQuantumBeam()}: returns the frequency the block now holds claimed ({@code -1} for none),
     * after dropping a claim on another frequency and after filing the one its role asks for.
     */
    private int pe$syncBeamClaim(World world, HatchRole role, int frequency, boolean emitter, int claimed) {
        if (!pe$roleEnabled(role)) {
            if (claimed >= 0) PeQuantumBeamRegistry.release(world, claimed, emitter, this);
            return -1;
        }
        if (claimed == frequency) {
            // The same frequency asked for again, which is what the post-tick does every second: an idempotent re-file, so
            // a claim that lapsed with its world (the band of a reloaded dimension is a new one) is restored without the
            // release half having to know about it.
            PeQuantumBeamRegistry.claim(world, frequency, emitter, this);
            return claimed;
        }
        if (claimed >= 0) PeQuantumBeamRegistry.release(world, claimed, emitter, this);
        PeQuantumBeamRegistry.claim(world, frequency, emitter, this);
        return frequency;
    }


    /**
     * The role 17 port (TecTech's wireless computation output, {@code MTEHatchWirelessOutputPort}), created the same lazy
     * way. The quantum computer collects it with the adder of its own hatch element
     * ({@code MTEQuantumComputer.addWirelessDataOutputToMachineList} :500-516), which tests the port's family (:508) and
     * writes both of its lists - so the port exists before that machine's first structure check and the host does the
     * rest.
     */
    public final MTEHatchWirelessOutputPort pe$cloudServerPort() {
        if (pe$cloudServerPort == null) {
            pe$cloudServerPort = new MTEHatchWirelessOutputPort(
                this,
                Math.max(1, mTier),
                new String[] { "Wireless computation output for multiblocks",
                    "Uploads the computer's computation to its owner",
                    "No configuration needed: switch it on and enable wireless mode" });
            pe$attachPort(pe$cloudServerPort);
        }
        return pe$cloudServerPort;
    }

    /** The role 17 port when it already exists; never creates one. */
    public final MTEHatchWirelessOutputPort pe$cloudServerPortIfAny() {
        return pe$cloudServerPort;
    }

    /**
     * The role 16 port (TecTech's wireless computation input, {@code MTEHatchWirelessInputPort}), created the same lazy
     * way as every port above. Its hosts collect it with the adder of TecTech's own {@code HatchElement.InputData}
     * ({@code TTMultiblockBase.addDataInputToMachineList} :1954-1968), which tests the port's family (:1962) - so the port
     * exists before the first structure check of a machine that offers that element.
     */
    public final MTEHatchWirelessInputPort pe$cloudClientPort() {
        if (pe$cloudClientPort == null) {
            pe$cloudClientPort = new MTEHatchWirelessInputPort(
                this,
                Math.max(1, mTier),
                new String[] { "Wireless computation input for multiblocks",
                    "Downloads the computation this block asks for from its owner",
                    "The amount is set in the role panel of this block" });
            pe$attachPort(pe$cloudClientPort);
        }
        return pe$cloudClientPort;
    }

    /** The role 16 port when it already exists; never creates one. */
    public final MTEHatchWirelessInputPort pe$cloudClientPortIfAny() {
        return pe$cloudClientPort;
    }

    /**
     * <b>Role 16's parameter as the port reads it, once per tick:</b> the computation this block asks for, in one
     * download ({@link #NBT_REQUIRED_COMPUTATION}). Always inside {@link #PE_COMPUTATION_MIN}..{@link #PE_COMPUTATION_MAX}:
     * the field is clamped on every write (the panel operation of {@link #pe$applyFromGui}, the NBT load) and the value
     * stored here starts at the default. A block that is not a client and has no port answers the same number - it is a
     * parameter of the block, not of the port.
     */
    public final long pe$requiredComputation() {
        return pe$requiredComputation;
    }

    /** {@link #PE_COMPUTATION_MIN}..{@link #PE_COMPUTATION_MAX}, applied to every write of role 16's parameter. */
    public static long pe$clampComputation(long value) {
        return Math.max(PE_COMPUTATION_MIN, Math.min(PE_COMPUTATION_MAX, value));
    }

    // ---------------------------------------------------------------- role 18: the debug data port

    /**
     * The role 18 port (a real {@code MTEHatchDataInput}, {@link MTEHatchDebugDataPort}), created the same lazy way as
     * every port above. Its hosts collect it with the adder of TecTech's own {@code HatchElement.InputData}
     * ({@code TTMultiblockBase.addDataInputToMachineList} :1954-1968), which tests the port's family (:1962) and appends it
     * to {@code eInputData} (:134) itself - so the port exists before the first structure check of a machine that offers
     * that element.
     */
    public final MTEHatchDebugDataPort pe$debugDataPort() {
        if (pe$debugDataPort == null) {
            pe$debugDataPort = new MTEHatchDebugDataPort(
                this,
                Math.max(1, mTier),
                new String[] { "Creative computation data source for multiblocks",
                    "Supplies this block's own computation to the machine it is part of",
                    "The amount is typed into the role panel of this block" });
            pe$attachPort(pe$debugDataPort);
        }
        return pe$debugDataPort;
    }

    /** The role 18 port when it already exists; never creates one. */
    public final MTEHatchDebugDataPort pe$debugDataPortIfAny() {
        return pe$debugDataPort;
    }

    /**
     * <b>Role 18's parameter as the port reads it, once per tick:</b> the computation this block contributes on its own
     * ({@link #NBT_DEBUG_COMPUTATION}). Always inside
     * {@link #PE_DEBUG_COMPUTATION_MIN}..{@link #PE_DEBUG_COMPUTATION_MAX}: every write goes through
     * {@link #pe$clampDebugComputation} (the panel submit, the NBT load) and the field starts at the default. A block that is
     * not a debug source answers the same number - it is a parameter of the block, not of the port.
     */
    public final long pe$debugComputation() {
        return pe$debugComputation;
    }

    /**
     * {@link #PE_DEBUG_COMPUTATION_MIN}..{@link #PE_DEBUG_COMPUTATION_MAX}, applied to every write of role 18's parameter.
     */
    public static long pe$clampDebugComputation(long value) {
        return Math.max(PE_DEBUG_COMPUTATION_MIN, Math.min(PE_DEBUG_COMPUTATION_MAX, value));
    }

    /**
     * Writes role 18's parameter - <b>the server clamps, and never trusts the number a client typed.</b> The value is typed
     * into a text field, turned into a long on the client and delivered in a packet, which is exactly the kind of input
     * {@link #pe$applyFromGui}'s step already refuses to believe: it is pushed through {@link #pe$clampDebugComputation}
     * here, so a hand built message can move the number to either end of the range and no further. The two guards are the
     * ones the step of role 16 uses: a block that does not support the row, or a row that is not registered, owns no slot -
     * a number written there would be invisible in the panel and would come back with the next enable.
     *
     * @param player the sender as the packet handler has it; nothing is written back to them here, because the panel is
     *               re-pushed with a fresh value by the handler instead
     * @return whether the block changed, i.e. whether the new value differs from the stored one
     */
    public final boolean pe$setDebugComputation(EntityPlayer player, long value) {
        final HatchRole role = HatchRole.DEBUG_DATA_HATCH;
        if (!pe$supportsRole(role) || !pe$isRegistered(role)) return false;
        final long next = pe$clampDebugComputation(value);
        if (next == pe$debugComputation) return false;
        pe$debugComputation = next;
        markDirty();
        return true;
    }

    // ---------------------------------------------------------------- role 24: the astral array slot

    /**
     * <b>The cap of role 24's slot: 64 astral arrays</b>, i.e. one full stack of the item. The last of them is a
     * different count and not a bigger one - see {@link #pe$threadsFor(int)} - so the cap is also the boundary between
     * the saturated band and the paradox value.
     */
    public static final int PE_ASTRAL_SLOT_CAP = 64;
    /**
     * 角色 62 的幽灵培养皿槽数：<b>四</b>格。最少一格有东西这一行才启用（{@code MTEHatchPanGalactic#pe$bioVatMode}），
     * 最多就是这四格，所以 {@code pe$bioVatCultures()} 返回的数组长度固定为它——存档里的"第几格"因此永远有意义。
     */
    public static final int PE_HEAVEN_CULTURE_SLOTS = 4;
    /**
     * What the saturated band pays: the same 65536 the sixteenth array already reached, so an array above the sixteenth
     * buys nothing and the paradox value stays reserved for the one full slot.
     */
    public static final int PE_THREADS_SATURATED = 65536;
    /** The last array the doubling band can express: {@code 1 << 16} is {@link #PE_THREADS_SATURATED}. */
    private static final int PE_THREADS_EXPONENT_LIMIT = 16;

    /**
     * <b>The threads {@code arrays} astral arrays buy: how many cross-parallel lanes this block's divergence schedule
     * may run at once</b> ({@code PeGtDivergenceMixin#pe$scheduleBig}).
     *
     * <p>Four bands, no rounding anywhere, and the count clamped into {@code 0..}{@link #PE_ASTRAL_SLOT_CAP} before any
     * of them is asked - a save written by another build, or a count edited by hand, therefore cannot reach a fifth:</p>
     * <ul>
     * <li>{@code 0} - <b>1</b>: an empty slot is the machine's ordinary single lane, i.e. exactly what every block of
     * this line did before the slot existed.</li>
     * <li>{@code 1..16} - <b>2^n</b>: 2, 4, 8, ... {@value #PE_THREADS_SATURATED}, one doubling per array.</li>
     * <li>{@code 17..63} - <b>{@value #PE_THREADS_SATURATED}</b>: saturated, because {@code 1 << 16} is already the top
     * of the band below and a wider lane set than the scheduler could ever spend is not a bigger number of lanes.</li>
     * <li>{@code 64} - <b>{@link Integer#MAX_VALUE}</b>: the paradox value, i.e. "no bound an {@code int} can hold".
     * It is a <b>quota and never a loop bound on its own</b>: the schedule's loop is ended by its wall clock deadline,
     * not by this number - see the loop it drives in {@code PeGtDivergenceMixin#pe$scheduleBig}.</li>
     * </ul>
     */
    private static int pe$threadsFor(int arrays) {
        final int n = Math.max(0, Math.min(PE_ASTRAL_SLOT_CAP, arrays));
        if (n == 0) return 1;
        if (n == PE_ASTRAL_SLOT_CAP) return Integer.MAX_VALUE;
        if (n > PE_THREADS_EXPONENT_LIMIT) return PE_THREADS_SATURATED;
        return 1 << n;
    }

    /** How many astral arrays this block holds: the server's own, and the description packet's copy on the client. */
    public final int pe$astralArrays() {
        return pe$astralArrays;
    }

    /** <b>The threads this block's slot buys</b>: {@link #pe$threadsFor(int)} applied to {@link #pe$astralArrays()}. */
    public final int pe$threads() {
        return pe$threadsFor(pe$astralArrays);
    }

    /**
     * <b>Role 24's slot: moves astral arrays between the player's hand and this block.</b> {@code direction > 0} puts
     * as much of the held stack in as fits under {@link #PE_ASTRAL_SLOT_CAP}, leaving the rest in the hand, and
     * {@code direction < 0} hands the whole slot back through the inventory, dropped on the ground only when it does
     * not fit. Answers whether anything moved.
     *
     * <p><b>One item, so one number.</b> The slot takes the fabricator and nothing else - the item the eye of harmony
     * counts ({@code tectech.thing.CustomItemList#astralArrayFabricator}, {@code MTEEyeOfHarmony.java:126}) - whose
     * class is {@link ItemAstralArrayFabricator}. Nothing of that item is per stack: it has no damage and no NBT a
     * player could set, so "how many are in the slot" <i>is</i> the slot's whole content, and it is kept as one int
     * ({@link #NBT_ASTRAL_ARRAYS}) rather than as a stack this class would have to rebuild on every read. That is
     * also why the rule lives here and not in {@code isItemValidForSlot}: this block's inventory surface
     * ({@link #getSizeInventory()}, {@link #getStackInSlot(int)}) is the ME output bus GregTech walks, and a slot added
     * to it would be a slot the block's own output logic reads.
     *
     * <p><b>A switched off row keeps its slot.</b> Registration is deliberately not asked: the panel prints the slot
     * whether or not role 24 is on, and a take that were refused while the row is off would leave the player's arrays
     * inside a block whose pane no longer shows them.</p>
     */
    public final boolean pe$moveAstral(EntityPlayer player, int direction) {
        if (player == null || direction == 0 || !pe$supportsRole(HatchRole.CELESTIAL_DIVERGENCE)) return false;
        if (direction > 0) {
            final ItemStack held = player.inventory.getCurrentItem();
            if (!pe$isAstralArray(held)) return false;
            final int room = PE_ASTRAL_SLOT_CAP - pe$astralArrays;
            if (room <= 0) return false;
            final int moved = Math.min(room, held.stackSize);
            player.inventory.decrStackSize(player.inventory.currentItem, moved);
            pe$astralArrays += moved;
        } else {
            // The whole slot leaves at once: the panel's click carries no amount, and half a slot is not a thread count.
            final ItemStack back = pe$astralBack(pe$astralArrays);
            if (back == null) return false;
            pe$astralArrays = 0;
            if (!player.inventory.addItemStackToInventory(back)) player.dropPlayerItemWithRandomChoice(back, false);
        }
        markDirty();
        // The panel prints the count and the thread count off this tile, and the open packet carries no field for
        // either: the description packet is that channel, exactly as it is for role 27's exponent.
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
        return true;
    }

    /**
     * Whether this stack is what the slot takes: the fabricator itself. Asked by class and not by stack equality,
     * because the class <i>is</i> the item here - the row is registered as exactly this item, with no sub-items and no
     * damage - and an absent TecTech row cannot make a stack of it in the first place.
     */
    private static boolean pe$isAstralArray(ItemStack stack) {
        return stack != null && stack.stackSize > 0 && stack.getItem() instanceof ItemAstralArrayFabricator;
    }

    /** {@code n} astral arrays as a stack for the player, or {@code null} where the pack has no such item to make one. */
    private static ItemStack pe$astralBack(int n) {
        if (n <= 0) return null;
        final IItemContainer row = CustomItemList.astralArrayFabricator;
        final ItemStack one = row == null ? null : row.get(1);
        return one == null ? null : new ItemStack(one.getItem(), n);
    }

    // ---------------------------------------------------------------- roles 61/62: the bacterial vat slots

    /**
     * <b>Role 61's slot: moves the specimen between the player's hand and this block.</b> {@code direction > 0} puts the
     * held stack in and {@code direction < 0} hands the slot back, and both answer whether anything moved.
     *
     * <p><b>The block really owns the item.</b> Putting it in empties the hand and fills {@link #NBT_BIOSPHERE_ITEM}; the
     * item then lives on this block through every save and is handed back whole by a take. It is never consumed - row 61
     * supplies a material's radioactivity, and a specimen that stood for 83 Sv on the first tick stands for 83 Sv forever
     * ({@link PeBioVatSievert}) - and it is never read by GregTech: this block's inventory surface
     * ({@link #getSizeInventory()}, {@link #getStackInSlot(int)}) is the ME output bus, so no extractor, no auto-output and
     * no ME import can reach this field. That is the same rule {@link #pe$moveAstral(EntityPlayer, int)} follows, and for
     * the same reason.</p>
     *
     * <p><b>Anything may sit in the slot, and anything may come back out.</b> The slot is not gated on the material table
     * on the way in: a player who puts the wrong item in it must be able to take it out again, which is impossible if the
     * put is refused and the item is dropped on the floor by a half-done move. What the table decides is only the
     * <em>answer</em> the row gives while that item is in there - {@code 0} sievert and a panel line saying it is not a
     * radioactive material ({@code MTEHatchRedMatterUltimate#pe$bioVatMode}). A put therefore only fails when the slot is
     * already occupied, and the panel's take is the one way out.</p>
     *
     * <p><b>A switched off row keeps its slot.</b> Registration and the switch are deliberately not asked, exactly as for
     * the astral slot above: an item must never be stranded inside a row the panel no longer shows.</p>
     */
    public final boolean pe$moveBiosphereItem(EntityPlayer player, int direction) {
        if (player == null || direction == 0 || !pe$supportsRole(HatchRole.BIOSPHERE_RED)) return false;
        if (direction > 0) {
            // One slot, one stack: the hand moves in only while the slot is empty, so nothing is ever overwritten and
            // nothing of the player's is silently destroyed by a second click.
            if (pe$biosphereItem != null) return false;
            final ItemStack held = player.inventory.getCurrentItem();
            if (held == null || held.stackSize <= 0) return false;
            // The stack itself leaves the hand - this slot holds an item, it does not remember one.
            pe$biosphereItem = held.copy();
            player.inventory.setInventorySlotContents(player.inventory.currentItem, null);
        } else {
            final ItemStack back = pe$biosphereItem;
            if (back == null) return false;
            pe$biosphereItem = null;
            if (!player.inventory.addItemStackToInventory(back)) player.dropPlayerItemWithRandomChoice(back, false);
        }
        markDirty();
        // The panel prints the slot's name and the sievert off this tile and the open packet carries no field for either:
        // the description packet is that channel, exactly as it is for the astral count (pe$moveAstral).
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
        return true;
    }

    /**
     * <b>Role 62's slot {@code slot}: records or clears one ghost culture dish.</b> {@code direction > 0} stores a copy of
     * the held stack (normalised to one item) and {@code direction < 0} empties the slot; the hand is never touched by
     * either direction. <b>A put only accepts a culture dish</b> ({@link PeBioVatDish}) - anything else is refused and
     * nothing is recorded, because a slot that held a random item would enable the row and then match no recipe.
     *
     * <p><b>Why a copy, and why nothing is given back.</b> The four slots hold <em>specimens</em>: what a Bacterial Vat
     * recipe compares is a culture dish's identity, not a supply of them ({@code MTEBioVat} compares
     * {@code recipe.mSpecialItems} against its controller slot, {@code MTEBioVat.java:258}), so one dish standing in its
     * slot is the whole of what the row needs. Taking the held stack instead would make the module consume the player's
     * dishes for nothing, which is the opposite of what a ghost slot promises - the panel says so in both languages. A
     * clear therefore discards the record and hands nothing out, because nothing was ever taken in.</p>
     *
     * <p>The size is normalised to {@code 1} so two dishes of the same culture are the same record: the row answers "which
     * cultures", and a stack size would be an amount nobody reads.</p>
     */
    public final boolean pe$moveCultureDish(EntityPlayer player, int slot, int direction) {
        if (player == null || direction == 0 || !pe$supportsRole(HatchRole.HEAVEN_PLAN_PAN)) return false;
        if (slot < 0 || slot >= pe$heavenCultures.length) return false;
        if (direction > 0) {
            final ItemStack held = player.inventory.getCurrentItem();
            if (held == null || held.stackSize <= 0 || held.getItem() == null) return false;
            // <b>The gate: a slot records a culture dish or nothing.</b> Without it the row would enable on a random item,
            // the panel would print "1 dish" and no Bacterial Vat recipe could ever match - a module that looks switched on
            // and never works. The predicate is {@link PeBioVatDish}, i.e. the item identity of Bartworks' dish and not its
            // NBT (the NBT only says which culture, which is what the host compares).
            if (!PeBioVatDish.pe$isPetriDish(held)) return false;
            final ItemStack specimen = held.copy();
            specimen.stackSize = 1;
            // Recording the same dish twice changes nothing, so it is refused rather than answered with a change that is
            // not one (the rule every writer of every stored value here follows).
            if (pe$heavenCultures[slot] != null && ItemStack.areItemStacksEqual(pe$heavenCultures[slot], specimen)) {
                return false;
            }
            pe$heavenCultures[slot] = specimen;
        } else {
            if (pe$heavenCultures[slot] == null) return false;
            pe$heavenCultures[slot] = null;
        }
        markDirty();
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
        return true;
    }

    /** Role 61's slot as this block holds it: the stack itself, {@code null} while empty. Never a copy - the callers only read. */
    public final ItemStack pe$biosphereItem() {
        return pe$biosphereItem;
    }

    /**
     * Writes role 61's slot - the setter behind the page's real {@code Slot} ({@link PeBioVatPort}), so vanilla's own slot
     * mechanics move the specimen and this block is where it lives.
     *
     * <p><b>Nothing is gated and nothing is consumed.</b> Any stack may sit here (a wrong one must be takeable back, and
     * the row answers "not radioactive" in the panel rather than refusing the item), and a write is a transfer, not a
     * payment: the row supplies the material's sievert for as long as it is there. {@code null} empties the slot.</p>
     */
    public final void pe$setBiosphereItem(ItemStack stack) {
        final ItemStack next = stack == null || stack.stackSize <= 0 ? null : stack.copy();
        if (next == null && pe$biosphereItem == null) return;
        if (next != null && pe$biosphereItem != null && ItemStack.areItemStacksEqual(pe$biosphereItem, next)) return;
        pe$biosphereItem = next;
        markDirty();
        // The panel prints the specimen's name and the sievert off this tile: the description packet is that channel, as it
        // is for every other slot of this block.
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
    }

    /** Ghost dish slot {@code slot} of role 62 as recorded, or {@code null}; the array bounds are not checked upstream. */
    public final ItemStack pe$heavenCulture(int slot) {
        return slot < 0 || slot >= pe$heavenCultures.length ? null : pe$heavenCultures[slot];
    }

    /**
     * How many of the four ghost slots of role 62 hold a <b>culture dish</b>, {@code 0}..{@link #PE_HEAVEN_CULTURE_SLOTS}:
     * this is the number that decides whether the row enables ({@code MTEHatchPanGalactic#pe$bioVatMode}).
     *
     * <p><b>Only dishes count, and a non-dish is neither counted nor deleted.</b> Counting is what the row's enable
     * condition rests on, so a slot holding something that is not a dish must not be able to switch the module on - that is
     * the whole reason {@link PeBioVatDish} exists. The stray record is left in place rather than cleared here: this method
     * is called from a recipe check and from the panel, and a reader that deleted state would make a save change shape just
     * by being looked at. A record that cannot come from the current build can only come from a save written before the
     * gate existed, and such a slot is marked invalid on the panel instead, where the player can clear it with one right
     * click.</p>
     */
    public final int pe$heavenCultureCount() {
        int filled = 0;
        for (ItemStack dish : pe$heavenCultures) {
            if (PeBioVatDish.pe$isPetriDish(dish)) filled++;
        }
        return filled;
    }

    /** Whether ghost slot {@code slot} holds something the row does not accept as a dish; {@code false} while empty. */
    public final boolean pe$heavenCultureInvalid(int slot) {
        if (slot < 0 || slot >= pe$heavenCultures.length) return false;
        final ItemStack dish = pe$heavenCultures[slot];
        return dish != null && !PeBioVatDish.pe$isPetriDish(dish);
    }

    /**
     * <b>Records or clears ghost slot {@code slot} from a stack that arrived over the network</b> - the NEI drop path
     * ({@code PeNeiGhostDishMessage}). {@code null} clears the slot, anything else must pass the dish gate
     * ({@link PeBioVatDish}) and is stored as a copy of size one. Answers whether anything changed.
     *
     * <p><b>This is the server's own check, and it trusts nothing upstream.</b> The message handler already proved the
     * coordinates name a loaded chunk, a player within reach and a block of this class
     * ({@code PEGTHatchNetwork#pe$host}); what is re-established <em>here</em> is everything that is the block's business:
     * the row is carried and is <b>registered</b> - i.e. GregTech accepted this block into a formed structure's output-bus
     * slot, which is the "formed" question and needs no second criterion - the slot index is inside
     * {@link #PE_HEAVEN_CULTURE_SLOTS}, and the stack is a culture dish. A refused call changes nothing.</p>
     *
     * <p><b>Nothing of the player's is touched.</b> No inventory slot is read or written, nothing is consumed and no
     * GregTech slot is involved: a ghost slot is a template, so what it needs is a specimen and not a transaction. That
     * asymmetry against {@link #pe$moveBiosphereItem} is deliberate - the red matter slot <em>holds</em> a real item, this
     * one only remembers one.</p>
     */
    public final boolean pe$recordCultureDish(int slot, ItemStack stack) {
        if (!pe$supportsRole(HatchRole.HEAVEN_PLAN_PAN) || !pe$isRegistered(HatchRole.HEAVEN_PLAN_PAN)) return false;
        if (slot < 0 || slot >= pe$heavenCultures.length) {
            // Client input that cannot name a slot is a bug or a hand built packet, so it is reported and dropped rather
            // than clamped into a neighbour the player never pointed at.
            PEDiagnostics.mark("biovat ghost slot " + slot + " out of range");
            return false;
        }
        if (stack == null) {
            if (pe$heavenCultures[slot] == null) return false;
            pe$heavenCultures[slot] = null;
        } else {
            if (!PeBioVatDish.pe$isPetriDish(stack)) return false;
            final ItemStack specimen = stack.copy();
            specimen.stackSize = 1;
            if (pe$heavenCultures[slot] != null && ItemStack.areItemStacksEqual(pe$heavenCultures[slot], specimen)) {
                return false;
            }
            pe$heavenCultures[slot] = specimen;
        }
        markDirty();
        // The four slots travel on the description packet (pe$writeBioVatSlots), so the panel's copy follows one round
        // trip after the drop - the same channel every other slot of this block uses.
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
        return true;
    }

    /**
     * Role 62's four slots as a fresh array in slot order, empty slots as {@code null}. A copy of the array <b>and</b> of
     * every stack in it, because this is what {@code PeBioVatModule#pe$bioVatCultures} hands the host: a mutating reader
     * must not be able to reach the block's own specimens through it.
     *
     * <p>Slots are reported as they stand, including a record the gate would no longer accept: this array describes the
     * storage, while whether the row may be used is {@link #pe$heavenCultureCount()}'s question. A stray record therefore
     * cannot reach the host as an enabled module, and it is still visible (and clearable) in the panel.</p>
     */
    public final ItemStack[] pe$heavenCulturesCopy() {
        final ItemStack[] copy = new ItemStack[pe$heavenCultures.length];
        for (int i = 0; i < pe$heavenCultures.length; i++) {
            copy[i] = pe$heavenCultures[i] == null ? null : pe$heavenCultures[i].copy();
        }
        return copy;
    }

    // ---------------------------------------------------------------- role 63: the underground-oil guard

    /**
     * <b>This block's tier of role 63, or {@code -1} when it does not carry the row at all.</b> 0 = dark matter (its own
     * chunk, +5% per period, cap 1x the fluid's configured maximum, one dark matter per period), 1 = red matter (its 8x8
     * vein, +10%, cap 3x, one red matter per period), 2 = pan-galactic (the 5x5 around it, +25%, cap 10x, a Klein Star Omega
     * in the slot instead of a consumed item).
     *
     * <p><b>Why a tier and not three rows.</b> {@link HatchRole#ordinal()} is the saved bit position and the mask is a
     * {@code long}: the table already holds 62 rows and three more would push it to 65, where {@code 1L << 64} wraps to bit
     * 0 and rewrites every high bit of every saved mask. This is the same shape the line already uses twice - role 15 (air
     * intake) and role 8 (maintenance) are one row each with three tiers of numbers answered by the block.</p>
     */
    public int pe$oilFieldTier() {
        return -1;
    }

    /**
     * Seconds until role 63's next settlement, {@code 0} when it is due now or the row is not running. The page prints it;
     * the number is derived from the block's own clock ({@link #NBT_OIL_FIELD_NEXT}), not stored a second time.
     */
    public final int pe$oilFieldSecondsToNext(World world) {
        if (world == null || pe$oilFieldTier() < 0) return 0;
        final long now = world.getTotalWorldTime();
        if (pe$oilFieldNext <= now) return 0;
        return (int) Math.min(Integer.MAX_VALUE, (pe$oilFieldNext - now) / 20L);
    }

    /** Whether this block carries role 63 at all; the page and the panel ask this instead of the tier. */
    public final boolean pe$supportsOilField() {
        return pe$oilFieldTier() >= 0;
    }

    /**
     * Whether {@code stack} is the fuel of {@code tier}: one dark matter, one red matter, or one Klein Star Omega.
     *
     * <p>The identities are the ProjectE items themselves ({@code ObjHandler.matter} with damage 0 / 1 and
     * {@code ObjHandler.kleinStars} with damage 5 - {@code KleinStar} registers six tiers, Ein at 0 through Omega at 5), not
     * unlocalized names: a renamed or NBT-carried stack is still the same item and must still pay.</p>
     */
    public static boolean pe$isOilFieldFuel(ItemStack stack, int tier) {
        if (stack == null || stack.stackSize <= 0 || stack.getItem() == null) return false;
        if (tier == 0) return stack.getItem() == ObjHandler.matter && stack.getItemDamage() == 0;
        if (tier == 1) return stack.getItem() == ObjHandler.matter && stack.getItemDamage() == 1;
        if (tier == 2) return stack.getItem() == ObjHandler.kleinStars && stack.getItemDamage() == 5;
        return false;
    }

    /**
     * <b>Role 63's slot as the block holds it</b>, {@code null} while empty. Never a copy: the page's {@code Slot} and the
     * settlement both read this reference, and only {@link #pe$setOilFieldFuel} replaces it.
     */
    public final ItemStack pe$oilFieldFuel() {
        return pe$oilFieldFuel;
    }

    /**
     * Writes role 63's slot - the setter behind the page's real {@code Slot}. Anything may sit here (a wrong item must be
     * takeable back, and the guard answers "no fuel" rather than refusing the put), and nothing is consumed by the write
     * itself: the period's payment happens in
     * {@link #pe$settleOilField(World, IGregTechTileEntity, int, long)}. {@code null} empties the slot.
     */
    public final void pe$setOilFieldFuel(ItemStack stack) {
        final ItemStack next = stack == null || stack.stackSize <= 0 ? null : stack.copy();
        if (next == null && pe$oilFieldFuel == null) return;
        if (next != null && pe$oilFieldFuel != null && ItemStack.areItemStacksEqual(pe$oilFieldFuel, next)) return;
        pe$oilFieldFuel = next;
        markDirty();
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
    }

    /**
     * Role 63's slot from the player's hand: {@code direction > 0} puts the held stack in and {@code direction < 0} hands the
     * slot back. A put only moves a stack the row can actually use ({@link #pe$isOilFieldFuel}) - the one difference to
     * {@link #pe$moveBiosphereItem(EntityPlayer, int)}, and on purpose: this slot is a <b>consumable</b> feeder, so a random
     * stack in it would be a row that looks powered and spends nothing. A take always answers, so a wrong stack left behind
     * by an older build (or by a page that wrote one) can never be stranded.
     */
    public final boolean pe$moveOilFieldFuel(EntityPlayer player, int direction) {
        if (player == null || direction == 0 || !pe$supportsOilField()) return false;
        if (direction > 0) {
            if (pe$oilFieldFuel != null) return false;
            final ItemStack held = player.inventory.getCurrentItem();
            if (!pe$isOilFieldFuel(held, pe$oilFieldTier())) return false;
            pe$oilFieldFuel = held.copy();
            player.inventory.setInventorySlotContents(player.inventory.currentItem, null);
        } else {
            final ItemStack back = pe$oilFieldFuel;
            if (back == null) return false;
            pe$oilFieldFuel = null;
            if (!player.inventory.addItemStackToInventory(back)) player.dropPlayerItemWithRandomChoice(back, false);
        }
        markDirty();
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
        return true;
    }

    /** Whether the guard is paid for right now - the page's "已供能 / 缺料" line reads this. */
    public final boolean pe$oilFieldPowered(World world) {
        return world != null && pe$oilFieldPoweredUntil > world.getTotalWorldTime();
    }

    /** World time until which the guard is paid for, see {@link #pe$oilFieldPowered(World)}. */
    public final long pe$oilFieldPoweredUntil() {
        return pe$oilFieldPoweredUntil;
    }

    /** Liters the whole area grew by in the last settlement; {@code 0} while it has not settled or nothing moved. */
    public final int pe$oilFieldLastBoost() {
        return pe$oilFieldLastBoost;
    }

    /**
     * <b>Role 63's whole clock, driven from {@link #onPostTick}.</b> Two jobs on two rhythms:
     *
     * <ul>
     * <li><b>Every 30 seconds</b> ({@link PeOilFieldGuard#PE_PERIOD_TICKS}): settle - pay the period's fuel, then grow every
     * chunk of the tier's area once ({@link PeOilFieldGuard#pe$boost}). A period the fuel cannot pay leaves the guard
     * unpowered, which is the switch the player sees in the page.</li>
     * <li><b>Every second</b>: re-file the protection claims for the area while the guard is powered, so
     * {@code PeGtUndergroundOilMixin} keeps answering "this chunk does not deplete". Claims carry a
     * {@link PeOilFieldGuard#PE_CLAIM_TTL_TICKS} expiry, so a block that is broken, unloaded or switched off simply stops
     * being heard and the field returns to GregTech's own behaviour.</li>
     * </ul>
     *
     * <p>A block whose row is off releases nothing explicitly: it stops renewing, and the claims lapse within three seconds.
     * Doing it explicitly would need a release list in the guard's registry for state that already self-heals.</p>
     */
    private void pe$tickOilFieldGuard(IGregTechTileEntity base, long aTick) {
        final int tier = pe$oilFieldTier();
        if (tier < 0) return;
        final World world = base.getWorld();
        if (world == null || world.isRemote) return;
        if (!pe$roleEnabled(HatchRole.OIL_FIELD_GUARD)) {
            pe$oilFieldNext = 0L;
            pe$oilFieldPoweredUntil = 0L;
            pe$oilFieldSweep = -1;
            return;
        }
        final long now = world.getTotalWorldTime();
        if (pe$oilFieldNext == 0L) pe$oilFieldNext = now;
        if (now >= pe$oilFieldNext) {
            pe$oilFieldNext = now + PeOilFieldGuard.PE_PERIOD_TICKS;
            pe$settleOilField(world, base, tier, now);
        }
        // <b>天界档的分批提升。</b>一期 1600 格拆成 25 片，每 tick 推进一片（64 格），25 tick 走完——窗口有 600 tick，绰绰有余。
        // 放在护脉那一支之前是刻意的：护脉每秒才续一次，而推进是"每 tick 都要动一点"的活，两者互不影响。
        if (tier == 2 && pe$oilFieldSweep >= 0) {
            pe$oilFieldLastBoost += PeOilFieldGuard
                .pe$sweepStep(world, base.getXCoord() >> 4, base.getZCoord() >> 4, pe$oilFieldSweep);
            pe$oilFieldSweep++;
            if (pe$oilFieldSweep >= PeOilFieldGuard.PE_SWEEP_STEPS) {
                pe$oilFieldSweep = -1;
                markDirty();
            }
        }
        if (pe$oilFieldPoweredUntil <= now) return;
        // 一秒一次，且同一游戏刻只做一次：助推模组会在同一刻里多次调用本方法，否则同一批护脉会被重复登记 N 遍
        // （见 pe$oilFieldClaimedAt）。
        if (now % 20L != 0L || now == pe$oilFieldClaimedAt) return;
        pe$oilFieldClaimedAt = now;
        final int chunkX = base.getXCoord() >> 4;
        final int chunkZ = base.getZCoord() >> 4;
        final long until = now + PeOilFieldGuard.PE_CLAIM_TTL_TICKS;
        // <b>护脉按大区域登记，不按区块。</b>暗物质档只有一格，走区块表；红物质档一片、天界档 25 片，各一次写表就够——
        // 天界档若按格登记，一秒要写 1600 条。查询侧仍是 O(1)（PeOilFieldGuard#pe$isProtected 先看格、再看 vein）。
        if (tier == 0) {
            PeOilFieldGuard.pe$claimChunk(world, chunkX, chunkZ, until);
        } else {
            for (int[] vein : PeOilFieldGuard.pe$areaVeins(tier, chunkX, chunkZ)) {
                PeOilFieldGuard.pe$claimVein(world, vein[0], vein[1], until);
            }
        }
        // 天界档额外登记"这里有一处被打通的 5x5 大区域"，油机在 PeGtOilDrillFieldMixin 里按它接管抽取。
        if (tier == 2) PeOilFieldGuard.pe$claimConnection(world, chunkX, chunkZ, until);
    }

    /**
     * One 30-second settlement: pay, then grow the area. A period that cannot be paid clears the power deadline, which is
     * what makes "no fuel" mean "no protection" instead of "protection, but no growth" - the spec's每 30 s 消耗 is what buys
     * both halves, so neither may outlive it.
     */
    private void pe$settleOilField(World world, IGregTechTileEntity base, int tier, long now) {
        if (!pe$consumeOilFieldFuel(tier)) {
            pe$oilFieldLastBoost = 0;
            pe$oilFieldPoweredUntil = 0L;
            pe$oilFieldSweep = -1;
            markDirty();
            return;
        }
        pe$oilFieldPoweredUntil = now + PeOilFieldGuard.PE_PERIOD_TICKS + PeOilFieldGuard.PE_CLAIM_TTL_TICKS;
        // 范围与算术都在 PeOilFieldGuard 里，上限按 vein 算一次复用到 64 格。天界档不在这里做完：它只把计数器清零、把游标
        // 立到第 0 片，之后每 tick 由 pe$tickOilFieldGuard 推进一片（见 pe$oilFieldSweep）。
        if (tier == 2) {
            pe$oilFieldLastBoost = 0;
            pe$oilFieldSweep = 0;
        } else {
            pe$oilFieldLastBoost = PeOilFieldGuard
                .pe$applyPeriod(world, tier, base.getXCoord() >> 4, base.getZCoord() >> 4);
        }
        markDirty();
    }

    /**
     * Spends this period's fuel: one item of the tier's fuel, or - on the pan-galactic tier - nothing at all, because a Klein
     * Star Omega is a <b>key</b>, not a charge ({@code KleinStar} keeps its EMC in NBT and the row never reads it).
     *
     * <p>Stacks are decremented one at a time and cleared at zero, so what the page shows is exactly what the next period can
     * pay. A stack that is not the tier's fuel answers {@code false} and is left untouched (the player can take it back).</p>
     */
    private boolean pe$consumeOilFieldFuel(int tier) {
        final ItemStack fuel = pe$oilFieldFuel;
        if (!pe$isOilFieldFuel(fuel, tier)) return false;
        if (tier == 2) return true;
        if (fuel.stackSize > 1) fuel.stackSize--;
        else pe$oilFieldFuel = null;
        markDirty();
        return true;
    }

    /**
     * Role 63's slot and clock into {@code aNBT}. One writer for the save; the page reads the slot through the vanilla slot
     * channel and the numbers through the description packet, so nothing here is duplicated.
     *
     * <p>Every key is written only while it carries something - the same rule as {@link #pe$writeBioVatSlots} - so a block
     * that never used the row saves exactly the tag the previous build wrote.</p>
     */
    private void pe$writeOilField(NBTTagCompound aNBT) {
        if (pe$oilFieldFuel != null) {
            final NBTTagCompound item = new NBTTagCompound();
            pe$oilFieldFuel.writeToNBT(item);
            aNBT.setTag(NBT_OIL_FIELD_FUEL, item);
        }
        if (pe$oilFieldNext != 0L) aNBT.setLong(NBT_OIL_FIELD_NEXT, pe$oilFieldNext);
        if (pe$oilFieldPoweredUntil != 0L) aNBT.setLong(NBT_OIL_FIELD_POWERED, pe$oilFieldPoweredUntil);
        if (pe$oilFieldLastBoost != 0) aNBT.setInteger(NBT_OIL_FIELD_LAST, pe$oilFieldLastBoost);
    }

    /** The reader of {@link #pe$writeOilField}; an absent key is the empty slot and the "never settled" clock. */
    private void pe$readOilField(NBTTagCompound aNBT) {
        pe$oilFieldFuel = aNBT.hasKey(NBT_OIL_FIELD_FUEL)
            ? ItemStack.loadItemStackFromNBT(aNBT.getCompoundTag(NBT_OIL_FIELD_FUEL)) : null;
        if (pe$oilFieldFuel != null && pe$oilFieldFuel.stackSize <= 0) pe$oilFieldFuel = null;
        pe$oilFieldNext = aNBT.getLong(NBT_OIL_FIELD_NEXT);
        pe$oilFieldPoweredUntil = aNBT.getLong(NBT_OIL_FIELD_POWERED);
        pe$oilFieldLastBoost = aNBT.getInteger(NBT_OIL_FIELD_LAST);
    }

    /**
     * Roles 61/62's slots into {@code aNBT} - <b>one writer for both read points</b>: the save and the description packet
     * call this, so the tile the panel draws is read from a tag the save would also accept, and the two can never drift.
     *
     * <p>Each key is written only while it carries something, the rule every other slot of this block follows: a block that
     * never used either row saves exactly the tag the previous build wrote, and an absent key loads as empty slots.</p>
     */
    private void pe$writeBioVatSlots(NBTTagCompound aNBT) {
        if (pe$biosphereItem != null) {
            final NBTTagCompound item = new NBTTagCompound();
            pe$biosphereItem.writeToNBT(item);
            aNBT.setTag(NBT_BIOSPHERE_ITEM, item);
        }
        // The ghost slots keep their holes: four entries in slot order, an empty compound for an empty slot, so a saved
        // "third slot holds a dish" comes back as the third slot and not as the second (see NBT_HEAVEN_CULTURES).
        boolean any = false;
        for (ItemStack dish : pe$heavenCultures) {
            if (dish != null) {
                any = true;
                break;
            }
        }
        if (!any) return;
        final NBTTagList cultures = new NBTTagList();
        for (ItemStack dish : pe$heavenCultures) {
            final NBTTagCompound entry = new NBTTagCompound();
            if (dish != null) dish.writeToNBT(entry);
            cultures.appendTag(entry);
        }
        aNBT.setTag(NBT_HEAVEN_CULTURES, cultures);
    }

    /**
     * The reader of {@link #pe$writeBioVatSlots}: one parser for the save and the description packet, both of which route
     * through it. A saved tag with fewer than four entries loads the rest as empty slots, so a hand edited tag can never
     * throw or shift the survivors.
     */
    private void pe$readBioVatSlots(NBTTagCompound aNBT) {
        pe$biosphereItem = aNBT.hasKey(NBT_BIOSPHERE_ITEM)
            ? ItemStack.loadItemStackFromNBT(aNBT.getCompoundTag(NBT_BIOSPHERE_ITEM)) : null;
        if (pe$biosphereItem != null && pe$biosphereItem.stackSize <= 0) pe$biosphereItem = null;
        final NBTTagList cultures = aNBT.getTagList(NBT_HEAVEN_CULTURES, 10);
        for (int i = 0; i < pe$heavenCultures.length; i++) {
            pe$heavenCultures[i] = i < cultures.tagCount()
                ? ItemStack.loadItemStackFromNBT(cultures.getCompoundTagAt(i)) : null;
            // One dish is a specimen, never an amount: a hand edited size is normalised here the way a put normalises it.
            if (pe$heavenCultures[i] != null) pe$heavenCultures[i].stackSize = 1;
        }
    }

    /**
     * 角色 15 的维度标记格<b>唯一的一对读写方法</b>：存档（{@link #saveNBTData}/{@link #loadNBTData}）与描述包
     * （{@link #getDescriptionData}/{@link #onDescriptionPacket}）都走它们，形状照 {@link #pe$writeBioVatSlots} 那一对：
     * 一个写口、一个读口，四条调用点不可能漂成两种格式。
     *
     * <p><b>为什么描述包也要带这一叠（PLAN 要求的"客户端可见性"，这是那一处必须加的同步）。</b>标记不在
     * {@code mInventory} 里，GT 的 {@code sendClientData} 与窗口的槽位同步都看不见它；而面板（{@code PEGTHatchClient}
     * 的 {@code PE_PANE_AIR_INTAKE}）与集气仓页面（{@code PEGTHatchGasChamberGui}）都要印标记名与"当前产出"——那两行
     * 都在客户端读这一叠。集气仓页面打开期间原版 {@code Container#detectAndSendChanges} 确实会把真 {@code Slot} 的
     * 内容同步过去，但那是<b>只在那一页打开时</b>成立的通道，面板没有窗口。所以走本方块已有的那一个通道
     * （{@code issueTileUpdate} → 描述包），不新增包、不新增字段类型。</p>
     *
     * <p>写口只在非空时落键：没有这一格的方块（暗/红物质、以及所有未覆写
     * {@link #pe$dimensionMarkerSupported()} 的方块）存出来的标签与上一版逐字节相同（R9）。</p>
     */
    private void pe$writeDimensionMarker(NBTTagCompound aNBT) {
        final ItemStack marker = pe$dimensionMarker();
        if (marker == null) return;
        final NBTTagCompound markerTag = new NBTTagCompound();
        marker.writeToNBT(markerTag);
        aNBT.setTag(NBT_DIMENSION_MARKER, markerTag);
    }

    /**
     * {@link #pe$writeDimensionMarker} 的读口：缺键 = 空槽 = 本键出现之前的行为。
     *
     * <p>写进来的一叠由适配器把数量夹到 1（{@link PeDimensionMarkerSlot#setInventorySlotContents}），所以手改的 64 枚
     * 标记不会撑大这一格；而"缺键就清空"是<b>描述包那一侧必须有</b>的语义——服务端移除标记之后，客户端不能还画着
     * 上一枚（同 {@link #pe$readBioVatSlots} 的规矩）。</p>
     */
    private void pe$readDimensionMarker(NBTTagCompound aNBT) {
        final ItemStack incoming = aNBT.hasKey(NBT_DIMENSION_MARKER)
            ? ItemStack.loadItemStackFromNBT(aNBT.getCompoundTag(NBT_DIMENSION_MARKER)) : null;
        // "空 ↔ 空"也调用一次 setInventorySlotContents 会让客户端每收到一个描述包就 markDirty 一次（那一侧的
        // mInventoryChanged 没有任何东西读），所以先比一次：与适配器现在拿着的一样就什么都不做。
        if (ItemStack.areItemStacksEqual(pe$dimensionMarker(), incoming)) return;
        pe$dimensionMarkerSlot.setInventorySlotContents(PeDimensionMarkerSlot.PE_INDEX, incoming);
    }

    // ---------------------------------------------------------------- role 27: the spectral exponent

    /**
     * <b>Role 27's exponent as the formula reads it:</b> E of ceil(n^E) ({@link #NBT_SPECTRAL_EXPONENT}), in milli-units.
     * Always inside {@link #PE_SPECTRAL_EXPONENT_MIN}..{@link #PE_SPECTRAL_EXPONENT_MAX} and always on the panel's grid:
     * every writer goes through {@link PeHatchArithmetic#snapExponent} (the panel operation of {@link #pe$applyFromGui}, the
     * NBT load, the description packet) and the field starts at {@link #PE_SPECTRAL_EXPONENT_DEFAULT}. A block that does not
     * carry the row answers the same number - it is a parameter of the block - and 1250 is what the row paid while the
     * exponent was a constant.
     */
    public final int pe$spectralExponent() {
        return pe$spectralExponent;
    }

    /**
     * <b>Role 27's order as the formula reads it:</b> {@link #PE_SPECTRAL_PARALLEL_FIRST} or
     * {@link #PE_SPECTRAL_AMPLIFY_FIRST}, i.e. whether the parallel count is multiplied in before or after the exponent.
     * Always one of the two: every writer passes through {@link #pe$clampSpectralOrder(int)} (the panel operation of
     * {@link #pe$applyFromGui}, the NBT load, the description packet), so a number that came out of a save file or out of
     * a client cannot reach a formula that has no case for it.
     */
    public final int pe$spectralOrder() {
        return pe$spectralOrder;
    }

    /**
     * <b>Rows 27 and 28 applied to one product, for the private ports that emit their own output.</b> Answers the amount
     * this block's ME output should be offered - the same rounding every settlement pays
     * ({@code PeCelestialModules#spectralRule} and then {@code PeSpectralOutputs#amplified}) - and the amount it was
     * handed whenever neither row is on.
     *
     * <p><b>Why the block answers instead of a machine.</b> The four emitters
     * ({@code MTEHatchDaisyFieldPort}, {@code PeAlchemyChambers}, {@code PeViolentMoon},
     * {@code PeGaiaNightmareConversion}) are ports of <em>this</em> block: what they emit is one application's or one
     * chunk's worth, already one product, and the hatch a structure puts row 27 or 28 on is this same object. So the
     * rule is read off this block's own switches, exponent and order, the way {@code PeBloodSpectralBoost} reads it for
     * the two BloodMagic bridges, rather than off a controller the port cannot reach. A block that supports neither row
     * never has either bit set, so the port of a dark-matter tier keeps emitting exactly what it emitted before.</p>
     *
     * <p><b>What it deliberately is not: a hook inside {@code storePartial}.</b> The same hatch also receives the
     * outputs of a GregTech recipe, and those reach it through the batch settlement ({@code PeBatchOutputs#amplify} at
     * the settle, or {@code pe$storeBulk}) already rounded. Rounding in the store would pay the bonus a second time on
     * every batch; only the four private emit sites above call this, immediately before their own ask-then-commit, so
     * no batch product can arrive here.</p>
     *
     * <p><b>No parallel count is handed over</b>, so a pan-galactic row set to
     * {@link #PE_SPECTRAL_AMPLIFY_FIRST} is paid at {@link #PE_SPECTRAL_PARALLEL_FIRST}: these four emit one stack at a
     * time and none of them owns a batch, which is why their consumption, parallelism, mana bill and cache arithmetic
     * stay exactly as they were.</p>
     *
     * @param product the product about to be offered, read for the one diagnostic below and never modified
     * @param amount  the amount being emitted
     * @return {@code amount} itself when neither row is on, else the rounded amount
     */
    public final int pe$spectralAmount(ItemStack product, int amount) {
        if (product == null || amount <= 0) return amount;
        // One rule, one role and one formula - the arbitration is PeCelestialModules', never re-derived here.
        final PeSpectralRule rule = PeCelestialModules.spectralRule(
            pe$roleEnabled(HatchRole.SPECTRAL_DECOMPOSITION), pe$spectralExponent(), pe$spectralOrder(),
            pe$roleEnabled(HatchRole.ATOM_SPECTRAL));
        if (rule == null) return amount;
        final BigInteger amplified = PeSpectralOutputs.amplifiedExact(BigInteger.valueOf(amount), rule);
        if (amplified.bitLength() < 32) return amplified.intValue();
        // A stack is an {@code int}: an emission this wide cannot be carried by the one stack these ports emit, so the
        // top of the range is all this boundary may promise. Said out loud instead of truncated in silence - no port of
        // these four emits anywhere near it today, which is precisely why a save or a panel change that did must be
        // reported rather than guessed at.
        PEDiagnostics.note("pe.spectral.amount", new IllegalStateException("role " + rule.role() + " rounds "
            + pe$stackText(product) + " x" + amount + " to " + amplified + ", wider than one stack"));
        return Integer.MAX_VALUE;
    }

    /**
     * Writes role 27's order with the two guards and the one clamp every writer uses: a block that does not support the
     * row, or a row that is not registered, owns no slot - a number written there would be invisible in the panel and
     * would come back with the next enable.
     */
    public final void pe$setSpectralOrder(int order) {
        final HatchRole role = HatchRole.SPECTRAL_DECOMPOSITION;
        if (!pe$supportsRole(role) || !pe$isRegistered(role)) return;
        final int next = pe$clampSpectralOrder(order);
        if (next == pe$spectralOrder) return;
        pe$spectralOrder = next;
        markDirty();
        // The panel prints this order from the description packet, so a change has to be pushed like the exponent's.
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
    }

    /**
     * The one clamp of {@link #pe$spectralOrder()}: the panel operation, the NBT load and the description packet all come
     * through here, so "which orders exist" is written once and a third level cannot be reached by any of the three.
     */
    private static int pe$clampSpectralOrder(int order) {
        return Math.max(PE_SPECTRAL_PARALLEL_FIRST, Math.min(PE_SPECTRAL_ORDERS - 1, order));
    }

    // ---------------------------------------------------------------- role 29: the second self

    /**
     * <b>Role 29's claim as it is stored:</b> the unlocalized name of the recipe map this block has taken
     * ({@link #NBT_SECOND_SELF_MAP}), or the empty string while nothing is claimed. Raw on purpose - the map itself is
     * {@link #pe$claimedRecipeMap()}, and the panel prints this name even when the machine cannot resolve it any more, so
     * that "the map I picked is gone" stays visible instead of turning into "nothing was picked".
     */
    public final String pe$secondSelfMapName() {
        return pe$secondSelfMap;
    }

    /**
     * Whether another block of this machine serves the map this block claims, i.e. whether {@link PeSecondSelf#arbitrate}
     * answered with somebody else. Derived state: refreshed every 20 ticks by {@link #pe$pollSecondSelfConflict} and carried
     * to the panel by the description packet alone ({@link #NBT_SECOND_SELF_CONFLICT}), because a saved copy would be an
     * assertion about a structure that may not exist after a reload.
     */
    public final boolean pe$secondSelfConflict() {
        return pe$secondSelfConflict;
    }

    /** Names currently claimed by other second-self hatches, sent only in the description packet for the GUI picker. */
    public final List<String> pe$secondSelfOccupiedNames() {
        return PeSecondSelf.splitNames(pe$secondSelfOccupiedRaw, PE_SECOND_SELF_LIST_SEPARATOR);
    }

    /** Selects an exact recipe mode from the current host list. An empty name releases this block's claim. */
    public final boolean pe$selectSecondSelfMap(String requested) {
        if (requested == null || requested.length() > 256) return false;
        if (!pe$supportsRole(HatchRole.SECOND_SELF_STACK) || !pe$isRegistered(HatchRole.SECOND_SELF_STACK)) return false;
        final MTEMultiBlockBase host = pe$host();
        final String wanted = requested;
        if (wanted.isEmpty()) {
            if (pe$secondSelfMap.isEmpty()) return false;
            pe$secondSelfMap = "";
            pe$secondSelfConflict = false;
            pe$secondSelfClaimRevision++;
            return true;
        }
        if (host == null || !host.mMachine || !PeBigParallel.attached(host, this)) return false;
        final List<String> occupied = new ArrayList<>();
        for (MTEHatchProjectEBase sibling : PeBigParallel.pe$siblings(host)) {
            if (sibling != null && sibling != this && sibling.isValid()
                && sibling.pe$roleEnabled(HatchRole.SECOND_SELF_STACK)) occupied.add(sibling.pe$secondSelfMapName());
        }
        if (!PeSecondSelf.canSelect(pe$hostTableNames(host), pe$hostOwnedName(host), wanted, occupied)) return false;
        final MTEHatchProjectEBase winner = PeSecondSelf.arbitrate(PeBigParallel.pe$siblings(host), wanted);
        if (winner != null && winner != this) {
            pe$secondSelfConflict = pe$secondSelfConflictNow();
            return false;
        }
        if (wanted.equals(pe$secondSelfMap)) return false;
        pe$secondSelfMap = wanted;
        pe$secondSelfConflict = false;
        pe$secondSelfClaimRevision++;
        return true;
    }

    public final int pe$secondSelfClaimRevision() {
        return pe$secondSelfClaimRevision;
    }

    /**
     * The table names the host offered as the last description packet carried them; empty while it offered none, which the
     * pane reads as "this machine cannot be cloned here" and answers with no buttons at all.
     */
    public final List<String> pe$secondSelfCloneNames() {
        return PeSecondSelf.splitNames(pe$cloneListRaw, PE_SECOND_SELF_LIST_SEPARATOR);
    }

    /** The table the host occupies as the last description packet carried it, or the empty string, see {@link #NBT_SECOND_SELF_HOST_MAP}. */
    public final String pe$secondSelfHostMapName() {
        return pe$hostMapName;
    }

    /**
     * {@link #pe$secondSelfCloneNames()} minus the table the host occupies - the entries the pane's two cycle buttons can
     * actually reach, and the one list whose <b>emptiness</b> decides whether those buttons exist at all.
     *
     * <p>Both lists are needed and neither replaces the other: the pane prints the host's whole list with the occupied
     * entry in the warning colour ({@link #NBT_SECOND_SELF_HOST_MAP}), because that red name is the message "this one
     * cannot be cloned", while the buttons walk only what is left. A host with one table answers one name, that name is
     * the occupied one, and this list is empty - a machine whose whole menu is the table it already runs has nothing to
     * step to, and a button drawn on it would do nothing when pressed.</p>
     *
     * <p>The same judgement as the server's {@link #pe$clonableNames}, read off the packet instead of off the host: a client
     * has no controller to ask.</p>
     */
    public final List<String> pe$secondSelfClonableNames() {
        final List<String> names = pe$secondSelfCloneNames();
        if (names.isEmpty()) return names;
        if (pe$hostMapName.isEmpty()) return names;
        final List<String> out = new ArrayList<>(names.size());
        for (String name : names) {
            if (!pe$hostMapName.equals(name)) out.add(name);
        }
        return out;
    }

    /**
     * Steps role 29's claim by one entry of the maps this machine offers, wrapping around, and refuses a name that another
     * block of the same machine already serves.
     *
     * <p><b>A refusal needs three answers, and all three are allowed to fail.</b> This block has a host, that host still has
     * this block in its structure, and the siblings could be enumerated - a panel can be open before the next structure
     * check, a button can be pressed while the machine is being re-formed, and a registry read can fail. When any of them
     * fails the claim moves anyway and the conflict is left to the runtime arbitration, which is
     * {@link #pe$claimedRecipeMap()} on the read side and {@link #pe$pollSecondSelfConflict} on the panel's: a click that
     * silently did nothing is worse than a claim that loses its arbitration one tick later.</p>
     *
     * <p>This overload carries no player, so a refusal is only logged and flagged; the panel's own path
     * ({@code PE_OP_SECOND_SELF}) explains it in chat.</p>
     */
    public final void pe$cycleSecondSelfMap(int dir) {
        if (pe$cycleSecondSelfMap(dir, null)) pe$markSecondSelfChanged();
    }

    /** The three checks role 29's one operation needs: the packet named its row, this block supports it, it is registered. */
    private boolean pe$secondSelfRow(int index) {
        return HatchRole.byIndex(index) == HatchRole.SECOND_SELF_STACK
            && pe$supportsRole(HatchRole.SECOND_SELF_STACK)
            && pe$isRegistered(HatchRole.SECOND_SELF_STACK);
    }

    /**
     * The two marks every role 29 change owes: the save, and the description packet - the row prints its claimed name and
     * its conflict flag from that packet alone, because the open packet has no field for either.
     */
    final void pe$markSecondSelfChanged() {
        markDirty();
        final MTEMultiBlockBase host = pe$host();
        if (host != null) {
            for (MTEHatchProjectEBase sibling : PeBigParallel.pe$siblings(host)) {
                if (sibling == null || sibling == this) continue;
                sibling.pe$pollSecondSelfConflict();
                final IGregTechTileEntity tile = sibling.getBaseMetaTileEntity();
                if (tile != null && tile.isServerSide()) tile.issueTileUpdate();
            }
        }
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
    }

    /**
     * The step above with the sender it came from.
     *
     * @return whether the claim changed
     */
    private boolean pe$cycleSecondSelfMap(int dir, EntityPlayer player) {
        final int direction = dir > 0 ? 1 : (dir < 0 ? -1 : 0);
        if (direction == 0) return false;
        final HatchRole role = HatchRole.SECOND_SELF_STACK;
        if (!pe$supportsRole(role) || !pe$isRegistered(role)) return false;
        final MTEMultiBlockBase host = pe$host();
        // Without a formed host there is no list to step through, and inventing a name here would claim a map this machine
        // may not even offer; the host answers that list on the next attach, and the pane omits its buttons until it does.
        if (host == null || !host.mMachine) return false;
        // The list the pane prints and the list these buttons walk are one list: the host's own, minus the table it occupies
        // (pe$hostOwned). The claim this block already holds stays in it, because the buttons move within a list and a press
        // has to be able to leave the entry it is on.
        final List<String> available = pe$clonableNames(host);
        final String next;
        try {
            next = pe$nextAvailableSecondSelfMap(host, available, direction);
        } catch (RuntimeException unavailable) {
            return false;
        }
        if (next == null || next.equals(pe$secondSelfMap)) return false;
        try {
            if (PeBigParallel.attached(host, this)) {
                final MTEHatchProjectEBase winner = PeSecondSelf.arbitrate(PeBigParallel.pe$siblings(host), next);
                if (winner != null && winner != this) {
                    // A concurrent click may have claimed the snapshot's free entry. Re-scan once from the same direction.
                    final String retry = pe$nextAvailableSecondSelfMap(host, available, direction);
                    if (retry != null && !retry.equals(next)) {
                        final MTEHatchProjectEBase retryWinner = PeSecondSelf.arbitrate(
                            PeBigParallel.pe$siblings(host), retry);
                        if (retryWinner == null || retryWinner == this) {
                            pe$secondSelfMap = retry;
                            pe$secondSelfClaimRevision++;
                            pe$secondSelfConflict = pe$secondSelfConflictNow();
                            return true;
                        }
                    }
                    pe$secondSelfConflict = pe$secondSelfConflictNow();
                    if (player != null) pe$openRolePanel(player);
                    final IGregTechTileEntity refused = getBaseMetaTileEntity();
                    if (refused != null && refused.isServerSide()) refused.issueTileUpdate();
                    return false;
                }
            }
        } catch (Throwable t) {
            // Degrade, do not refuse: the claim is arbitrated again by the poll, and a broken registry read must not take
            // the player's click with it.
            if (!pe$secondSelfWarned) {
                // Once per block: an arbitration that fails once will fail on every press, and the log is not a chat line
                // but it is still a line per click.
                pe$secondSelfWarned = true;
                if (GTHatchConfig.debug()) PELogger.logInfo("[PEHatch] role 29 arbitration unavailable at " + pe$where() + ": " + t);
            }
        }
        pe$secondSelfMap = next;
        pe$secondSelfClaimRevision++;
        pe$secondSelfConflict = pe$secondSelfConflictNow();
        return true;
    }

    /**
     * <b>Role 29's claim as the machine reads it:</b> the recipe map this block serves, or {@code null} while nothing is
     * claimed or the stored name no longer resolves on this machine. Never throws, for the reason the method exists: it is
     * read on a path that must not fail, and a save that names a map the pack has dropped costs that block its role, not the
     * machine its tick.
     *
     * <p><b>Resolved per call and cached nowhere.</b> The host's own list is the only truth about which maps the machine
     * runs; a cached map would outlive a re-formed machine and answer with a map that is no longer there. It also means
     * there is no claim cache to invalidate when the claim moves - the pattern bus keeps its own per-slot recipe caches, and
     * those are GregTech's to drop when the machine's recipe map changes
     * ({@code ProcessingLogic.getCurrentRecipeMap}, see {@code MTEHatchPatternInputPort} :1057-1059), which is exactly the
     * event a claim change is.</p>
     */
    public final RecipeMap<?> pe$claimedRecipeMap() {
        if (pe$secondSelfMap.isEmpty()) return null;
        try {
            final MTEMultiBlockBase host = pe$host();
            if (host == null || !host.mMachine || !PeBigParallel.attached(host, this)
                || !pe$roleEnabled(HatchRole.SECOND_SELF_STACK)) return null;
            final MTEHatchProjectEBase winner = PeSecondSelf.arbitrate(PeBigParallel.pe$siblings(host), pe$secondSelfMap);
            if (winner != this) return null;
            final RecipeMap<?> claimed = PeSecondSelf.resolve(host.getAvailableRecipeMaps(), pe$secondSelfMap);
            // The host already serves the map it is switched to, so that map is occupied by the host itself: a claim on it
            // would make this block a second server of a recipe the machine chose on its own, and the player would be left
            // wondering what the extra block is for. A host whose mode the player flips onto a claimed map lands here too,
            // which is what turns that save into a conflict instead of silent duplication.
            if (claimed == null || pe$hostOwned(host, claimed)) return null;
            return claimed;
        } catch (Throwable t) {
            // An exception here is the same answer as a name that does not resolve: no claim.
            return null;
        }
    }

    /**
     * Re-reads role 29's arbitration once every 20 ticks and pushes the panel only when the answer changed.
     *
     * <p>Low frequency on purpose: the answer is decided by other blocks' saved names, which change when a player presses a
     * button somewhere else in the same machine, so a per-tick poll would spend a sibling enumeration on an answer that is
     * the same for a whole minute. Cheap on the common path - a block that claims nothing returns on one field read, and the
     * conflict is cleared as soon as the claim is, because a block with no claim cannot be in conflict with anybody.</p>
     */
    private void pe$pollSecondSelfConflict() {
        if (!pe$supportsRole(HatchRole.SECOND_SELF_STACK)) return;
        final MTEMultiBlockBase formed = pe$host();
        if (formed != null && formed.mMachine && !pe$secondSelfMap.isEmpty()) {
            try {
                final Collection<RecipeMap<?>> maps = formed.getAvailableRecipeMaps();
                if (maps != null && !maps.isEmpty() && PeSecondSelf.resolve(maps, pe$secondSelfMap) == null) {
                    pe$secondSelfMap = "";
                    pe$secondSelfClaimRevision++;
                    markDirty();
                    final IGregTechTileEntity tile = getBaseMetaTileEntity();
                    if (tile != null) tile.issueTileUpdate();
                }
            } catch (RuntimeException ignored) {
                // A failed registry read is not evidence that the saved mode disappeared.
            }
        }
        final boolean conflict = pe$secondSelfConflictNow();
        final StringBuilder panel = new StringBuilder(pe$joinTableNames(pe$hostTableNames(formed)));
        panel.append('|').append(pe$hostOwnedName(formed));
        if (formed != null) {
            for (MTEHatchProjectEBase sibling : PeBigParallel.pe$siblings(formed)) {
                if (sibling != null && sibling.isValid()
                    && sibling.pe$roleEnabled(HatchRole.SECOND_SELF_STACK)) {
                    panel.append('|').append(sibling.pe$where()).append(':').append(sibling.pe$secondSelfMapName());
                }
            }
        }
        final String panelState = panel.toString();
        final boolean panelChanged = !panelState.equals(pe$secondSelfPanelState);
        pe$secondSelfPanelState = panelState;
        final boolean conflictChanged = conflict != pe$secondSelfConflict;
        pe$secondSelfConflict = conflict;
        if (GTHatchConfig.debug()) {
            final String diagnostic = pe$secondSelfMap + ':' + conflict + ':' + pe$secondSelfClaimRevision;
            final long now = System.nanoTime();
            if (!diagnostic.equals(pe$secondSelfDiagnostic)
                && now - pe$secondSelfDiagnosticAt >= 1_000_000_000L) {
                pe$secondSelfDiagnostic = diagnostic;
                pe$secondSelfDiagnosticAt = now;
                if (GTHatchConfig.debug()) PELogger.logInfo("[PEHatch] second-self at=" + pe$where() + " claim=" + pe$secondSelfMap
                    + " conflict=" + conflict + " revision=" + pe$secondSelfClaimRevision);
            }
        }
        if (!panelChanged && !conflictChanged) return;
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
    }

    private boolean pe$secondSelfConflictNow() {
        if (pe$secondSelfMap.isEmpty() || !pe$roleEnabled(HatchRole.SECOND_SELF_STACK)) return false;
        final MTEMultiBlockBase host = pe$host();
        if (host == null || !PeBigParallel.attached(host, this)) return false;
        try {
            // Claiming the mode the host is switched to is a conflict against the host itself, even with no sibling near it.
            if (pe$secondSelfMap.equals(pe$hostRecipeMapName(host))) return true;
            final MTEHatchProjectEBase winner = PeSecondSelf.arbitrate(PeBigParallel.pe$siblings(host), pe$secondSelfMap);
            return winner != null && winner != this;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * <b>Whether {@code map} is the table the host itself is switched to.</b> One judgement behind three answers: a claim on
     * it is no claim ({@link #pe$claimedRecipeMap}), the pane paints it red ({@link #NBT_SECOND_SELF_HOST_MAP}) and the two
     * cycle buttons skip it ({@link #pe$clonableNames}). It is written once because a second copy would let a player select
     * the table the machine is already running: that claim would win its arbitration and then serve nothing, which is the
     * silent duplicate this whole role exists to prevent.
     *
     * <p>Identity, not the name: {@code getRecipeMap()} hands out the same {@code RecipeMap} object the machine matches
     * against, and a name comparison would also accept a map that merely shares a translation key. Never throws - it is
     * read from the panel's packet build as well, and an exception there would cost the tile its update.</p>
     */
    private static boolean pe$hostOwned(MTEMultiBlockBase host, RecipeMap<?> map) {
        if (host == null || map == null) return false;
        try {
            return map == host.getRecipeMap();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * <b>No host is excluded from appending, and this note is the whole of that decision.</b> There used to be a list of
     * class names here, and it is gone because "this machine never takes an appended table" cannot be a per-host answer:
     * the append rides on the RETURN of {@code ProcessingLogic.findRecipeMatches(RecipeMap)}, and GT++'s
     * {@code MTEMassFabricator} answers its scrap mode itself ({@code :270-290}) and then returns
     * {@code super.findRecipeMatches(map)} for its other mode ({@code :292}) - one body, two modes, one of them open. A
     * class-name list has one answer for both, so on that machine it would print a refusal over a mode that accepts, and
     * a list whose single entry is wrong is worse than no list at all.
     *
     * <p>That machine is the host the player knows by two names, because the two sources disagree:</p>
     *
     * <ul>
     *   <li><b>物质发生器CPU</b> - the name GTNH's own Chinese material uses;</li>
     *   <li><b>质量发生器CPU</b> - the value the in-game GT language file carries.</li>
     * </ul>
     *
     * <p>The key is {@code gt.blockmachines.industrialmassfab.controller.tier.single.name}, and the two sources are:</p>
     *
     * <ul>
     *   <li>the instance's runtime language file {@code Minecraft_logs/GregTech_zh_CN.lang:35834} = 质量发生器CPU;</li>
     *   <li>the one GT ships itself, {@code assets/gregtech/lang/zh_CN.lang}, does not have the key at all (grep: 0 hits).</li>
     * </ul>
     *
     * <p>Two sources, two names, so both are recorded here rather than one being preferred.</p>
     *
     * <p>What replaces that judgement is a check the pane can make on any host without knowing it: a machine whose whole
     * menu is the table it already runs answers one name, that name is the occupied one, and
     * {@link #pe$secondSelfClonableNames()} is empty - the pane's "nothing to clone" line (the one of its two unavailable
     * lines that speaks of a host which named its table), drawn instead of a list and two buttons nobody could act on. GT's {@code MTEPlasmaForge} (one table, {@code getRecipeMap():718}) is the kind that
     * lands there, as do the GT++ hosts that override no {@code getRecipeMap()} at all
     * ({@code MTEMultiBlockBase:1885-1888} answers {@code null} and the interface default at
     * {@code RecipeMapWorkable:35-41} yields an empty list).</p>
     */

    /** Finds a free mode from a fresh sibling snapshot; the current block's own claim is excluded from occupancy. */
    private String pe$nextAvailableSecondSelfMap(
        MTEMultiBlockBase host, List<String> available, int direction) {
        if (available == null || available.isEmpty()) return null;
        final List<MTEHatchProjectEBase> siblings = PeBigParallel.pe$siblings(host);
        final List<String> claims = new ArrayList<>();
        if (siblings != null && PeBigParallel.attached(host, this)) {
            for (MTEHatchProjectEBase sibling : siblings) {
                if (sibling == null || sibling == this || !sibling.isValid()
                    || !sibling.pe$roleEnabled(HatchRole.SECOND_SELF_STACK)) continue;
                claims.add(sibling.pe$secondSelfMapName());
            }
        }
        return PeSecondSelf.nextAvailable(available, pe$secondSelfMap, direction, PeSecondSelf.claimedNames(claims));
    }

    /**
     * The names of every table the host offers, in the host's own order, or an empty list while there is no usable host.
     *
     * <p>"Usable" is {@code mMachine} - the same formed check the enable gate and GregTech's own progress gate read - so an
     * unformed structure answers no list at all, which is what makes the pane say "unavailable" instead of offering tables
     * the machine could not run. The list is resolved per call and cached nowhere for the reason
     * {@link #pe$claimedRecipeMap} gives: it is the host's answer and a re-formed machine answers differently.</p>
     */
    private static List<String> pe$hostTableNames(MTEMultiBlockBase host) {
        if (host == null || !host.mMachine) return Collections.emptyList();
        try {
            final Collection<RecipeMap<?>> maps = host.getAvailableRecipeMaps();
            if (maps == null || maps.isEmpty()) return Collections.emptyList();
            final List<String> names = new ArrayList<>(maps.size());
            for (RecipeMap<?> map : maps) {
                final String name = map == null ? null : map.unlocalizedName;
                if (name != null && !name.isEmpty()) names.add(name);
            }
            return names;
        } catch (Throwable t) {
            return Collections.emptyList();
        }
    }

    /**
     * {@link #pe$hostTableNames} as {@link #NBT_SECOND_SELF_CLONABLE} carries it, capped at {@link #PE_SECOND_SELF_LIST_MAX}.
     *
     * <p>The cap is on the wire, not on the pane: a machine that offers more tables than that keeps a packet of bounded size
     * and the pane simply shows the first entries with an ellipsis, which is the same thing it does for a list that does not
     * fit its two lines.</p>
     */
    private static String pe$joinTableNames(List<String> names) {
        if (names.isEmpty()) return "";
        final StringBuilder out = new StringBuilder();
        for (int i = 0, size = Math.min(names.size(), PE_SECOND_SELF_LIST_MAX); i < size; i++) {
            if (i > 0) out.append(PE_SECOND_SELF_LIST_SEPARATOR);
            out.append(names.get(i));
        }
        return out.toString();
    }

    /**
     * The name of the table the host occupies, i.e. the one entry of its list {@link #pe$hostOwned} claims, or the empty
     * string. Asked of the host's own list rather than of {@code getRecipeMap()} alone, so a machine whose mode is not in
     * the list it offers (a save written by another build) answers nothing instead of naming a table nobody can see.
     */
    private static String pe$hostOwnedName(MTEMultiBlockBase host) {
        if (host == null || !host.mMachine) return "";
        try {
            final Collection<RecipeMap<?>> maps = host.getAvailableRecipeMaps();
            if (maps == null) return "";
            for (RecipeMap<?> map : maps) {
                if (pe$hostOwned(host, map)) return map.unlocalizedName;
            }
        } catch (Throwable t) {
            // A host whose list cannot be read has nothing to paint red; the pane then shows the plain list.
            return "";
        }
        return "";
    }

    /**
     * The tables this block's two cycle buttons walk: the host's own list minus the table it occupies - i.e. exactly the
     * entries the pane prints in the normal colour, so what a player sees is what a press moves through.
     *
     * <p>The current claim is deliberately <em>not</em> dropped: the buttons move within one list, and a list that omitted
     * the selected entry could not wrap. Claiming is still guarded on the other side - the arbitration in
     * {@link #pe$cycleSecondSelfMap} refuses a name another block already won.</p>
     */
    private static List<String> pe$clonableNames(MTEMultiBlockBase host) {
        final List<String> names = pe$hostTableNames(host);
        if (names.isEmpty()) return names;
        final String owned = pe$hostOwnedName(host);
        if (owned.isEmpty()) return names;
        final List<String> out = new ArrayList<>(names.size());
        for (String name : names) {
            if (!owned.equals(name)) out.add(name);
        }
        return out;
    }

    /** The unlocalized name of the map the host is switched to, or {@code null} while it answers none. */
    private static String pe$hostRecipeMapName(MTEMultiBlockBase host) {
        try {
            final RecipeMap<?> map = host == null ? null : host.getRecipeMap();
            return map == null ? null : map.unlocalizedName;
        } catch (Throwable t) {
            return null;
        }
    }

    /** A registered role must have its port in {@link #pe$ports()}, or the host would never collect it. */
    private void pe$ensurePorts() {
        if (pe$isRegistered(HatchRole.COSMIC_ENERGY) && pe$cosmicEnergyPort == null) {
            pe$cosmicEnergyPort = new MTEHatchCosmicEnergyPort(this);
            pe$attachPort(pe$cosmicEnergyPort);
        }
        if (pe$isRegistered(HatchRole.PATTERN_INPUT) && pe$patternPort == null) pe$patternPort();
        if (pe$isRegistered(HatchRole.ME_OUTPUT_HATCH) && pe$meOutputHatchPort == null) pe$meOutputHatchPort();
        if (pe$isRegistered(HatchRole.MUFFLER) && pe$mufflerPort == null) pe$mufflerPort();
        if (pe$isRegistered(HatchRole.MAINTENANCE) && pe$maintenancePort == null) pe$maintenancePort();
        // Role 2 reaches the recipe check twice over: the block appends its port to inventories() (dual loop) and the port
        // sits in the host's mInputBusses (HatchRoles.pe$registerPortUnchecked, merged loop). Role 3 has no GT bus
        // registration and reaches it through inventories() alone. Either way a registered one only needs its port to
        // exist before the first structure check.
        if (pe$isRegistered(HatchRole.MANUAL_INPUT_4X4) && pe$manualInputPort == null) pe$manualInputPort();
        if (pe$isRegistered(HatchRole.DUAL_INPUT_ME) && pe$stockingInputPort == null) pe$stockingInputPort();
        // Role 65 goes into the host's own mInputHatches (see pe$manualFluidInputPort), which needs the port to exist before
        // the first structure check. #GT-06: this line is the *only* build path for a block standing on its own - the
        // structure check never runs there, so pe$ports() never triggers a rebuild, and pe$ensurePorts() is reached once from
        // the block's first tick (:8291-8295) plus once per role the GUI switches on (:2306). A block whose row is 0 wide
        // answers null and nothing is built.
        if (pe$isRegistered(HatchRole.MANUAL_FLUID_INPUT) && pe$manualFluidInputPort == null) pe$manualFluidInputPort();
        // Roles 10 and 11 have no GT HatchElement either: each one is collected by the private adder of its own host
        // (see HatchRoles.pe$registerPort), which needs the port to exist before the first structure check.
        if (pe$isRegistered(HatchRole.CATALYST) && pe$catalystPort == null) pe$catalystPort();
        if (pe$isRegistered(HatchRole.BULK_CATALYST) && pe$bulkCatalystPort == null) pe$bulkCatalystPort();
        // Roles 12 and 13 have no GT HatchElement either: role 12 is collected by the private adder of the elemental
        // replicator and role 13 by one public adder per host (assembly line, drill, data bank, advanced assembly line).
        // Both need their port to exist before the first structure check, see HatchRoles.pe$registerPort.
        if (pe$isRegistered(HatchRole.DATA_ORB) && pe$dataOrbPort == null) pe$dataOrbPort();
        if (pe$isRegistered(HatchRole.DATA_ACCESS) && pe$dataAccessPort == null) pe$dataAccessPort();
        // Role 9 is a private table of TecTech as well, and its adder needs the port's tile view before the quantum computer's
        // first structure check (see HatchRoles.pe$registerPort, case TT_UNCERTAINTY).
        if (pe$isRegistered(HatchRole.UNCERTAINTY_PARSER) && pe$uncertaintyPort == null) pe$uncertaintyPort();
        // Roles 14, 15 and 17 are three private tables of three different hosts (GT's own InputHatch element, GT++'s
        // mAirIntakes and TecTech's two data lists), and every one of those adders dispatches on the port's family - so
        // each port has to exist before the first structure check that could accept it, exactly like the ports above (see
        // HatchRoles.pe$registerPort, cases PRIVATE_WATER / PRIVATE_AIR / PRIVATE_CLOUD).
        if (pe$isRegistered(HatchRole.WATER_INTAKE) && pe$reservoirPort == null) pe$reservoirPort();
        if (pe$isRegistered(HatchRole.AIR_INTAKE) && pe$airIntakePort == null) pe$airIntakePort();
        if (pe$isRegistered(HatchRole.CLOUD_SERVER) && pe$cloudServerPort == null) pe$cloudServerPort();
        // Role 16 is the same shape from the other side: TecTech's InputData adder dispatches on the port's family, so the
        // port has to exist before the first structure check that could accept it (see HatchRoles.pe$registerPort).
        if (pe$isRegistered(HatchRole.CLOUD_CLIENT) && pe$cloudClientPort == null) pe$cloudClientPort();
        // Role 18 takes the same slot from the same side (TecTech's InputData adder dispatches on the port's family), so it
        // needs the same head start (see HatchRoles.pe$registerPort, case PRIVATE_CLOUD).
        if (pe$isRegistered(HatchRole.DEBUG_DATA_HATCH) && pe$debugDataPort == null) pe$debugDataPort();
        // Roles 31 and 32 are one private table of their own (no GT HatchElement exists for a beam hatch), so a registered
        // one only needs its port to exist: the block owns both, the frequency table is filed against them, and a host
        // that ever collects them asks for the port's own family (see HatchRoles.pe$registerPort, case
        // PRIVATE_QUANTUM_BEAM).
        if (pe$isRegistered(HatchRole.QUANTUM_BEAM_EMITTER) && pe$quantumEmitterPort == null) pe$quantumEmitterPort();
        if (pe$isRegistered(HatchRole.QUANTUM_BEAM_OBSERVER) && pe$quantumObserverPort == null) pe$quantumObserverPort();
        // Roles 52/53 are a private family of Thaumcraft (Target.PRIVATE_THAUMCRAFT carries no GT HatchElement), so a
        // registered one only needs its port to exist - nothing else would ever create it. The area count is this block's
        // own: a block that carries no area of a row never builds that port, and the row is clipped off it on load anyway.
        if (pe$isRegistered(HatchRole.AURA_CORE_ARCANE) && pe$arcaneAreas() > 0 && pe$arcanePort == null) pe$arcanePort();
        if (pe$isRegistered(HatchRole.AURA_CORE_CRUCIBLE) && pe$crucibleAreas() > 0 && pe$cruciblePort == null) {
            pe$cruciblePort();
        }
        // Role 54 is the same private family with no area count: the pan-galactic block is the only one that carries it, so
        // a registered bit is already the whole condition.
        if (pe$isRegistered(HatchRole.INFUSION_MATRIX_CELESTIAL) && pe$infusionPort == null) pe$infusionPort();
        // Role 56 is the same private family and the same rule: a registered bit is the whole condition.
        if (pe$isRegistered(HatchRole.RESEARCH_TABLE_CELESTIAL) && pe$heavenlyResearchPort == null) pe$heavenlyPort();
        // Role 55 is the same private family once more: no area count and no GT HatchElement, so a registered bit is the whole
        // condition and nothing else would ever create the port.
        if (pe$isRegistered(HatchRole.NODE_ANCHOR_CELESTIAL) && pe$nodeAnchorPort == null) pe$nodeAnchorPort();
        // Roles 58/59 are the private bee family: Target.PRIVATE_BEE_WORLD has no host and HatchRoles has no case for it, so
        // a registered bit is again the whole condition and nothing else would ever create the nest.
        if (pe$isRegistered(HatchRole.BEE_EDEN_RED) && pe$edenPort == null) pe$edenPort();
        if (pe$isRegistered(HatchRole.BEE_PARADISE_PAN) && pe$paradisePort == null) pe$paradisePort();
        // The two wireless send rows land in the two standard GT lists this block is collected into, so each port has to
        // exist before the first structure check that could accept it - exactly like roles 5 and 7 above, and for the same
        // reason: a structure check is not the only way a role is switched on (PE_OP_ENABLE and PE_OP_ENABLE_AVAILABLE
        // both rebuild ports), and a block standing on its own never gets a second one (#GT-06).
        if (pe$isRegistered(HatchRole.WIRELESS_SEND_BUS) && pe$wirelessSendPort == null) pe$wirelessSendPort();
        if (pe$isRegistered(HatchRole.WIRELESS_SEND_HATCH) && pe$wirelessSendHatchPort == null) pe$wirelessSendHatchPort();
    }

    // ---------------------------------------------------------------- roles 64 and 66: the two wireless send rows

    /**
     * <b>Role 64's port: the wireless send bus</b> ({@link HatchRole#WIRELESS_SEND_BUS}) - the item output of the dark
     * matter hatch, {@link #pe$wirelessSendSlots()} slots of cache ({@code 121}, the 11x11 grid the manual input row also
     * uses) that the block hands out wirelessly to the position the player bound, and that the player empties by hand when
     * nothing is bound.
     *
     * <p><b>What it is.</b> {@link MTEHatchWirelessSendPort}, a subclass of GregTech's {@code MTEHatchOutputBus}: that
     * family is what {@code HatchRoles.pe$registerPort}'s {@code case OUTPUT_BUS} files into {@code mOutputBusses}, so the
     * host machine's own item output path ({@code MTEMultiBlockBase.dumpItem}) fills this cache and this block writes no
     * list of its own. The slot count comes from {@link #pe$wirelessSendSlots()}, never from the tier formula, and a block
     * that answers {@code 0} carries no row and never builds a port at all.</p>
     *
     * <p><b>Why it is lazy, and why it goes through {@link #pe$attachPort}.</b> Lazy for the reason every port here is: the
     * prototype MTE GregTech registers at startup never forms a multiblock, and this port owns a 121-slot inventory, so
     * nothing is allocated until the role has been switched on at least once. {@code pe$attachPort} hands the port this
     * block's tile view and files it in {@link #pe$ports} under its own {@link HatchRole} - that is what lets a machine's
     * hatch adder read the port off the tile it is given, the same wiring as the 37 ports above.</p>
     *
     * <p><b>Who creates it.</b> {@link #pe$ensurePorts}, on every registered role - a structure check is not the only way a
     * role is switched on ({@code PE_OP_ENABLE} and {@code PE_OP_ENABLE_AVAILABLE} both rebuild ports, and a block standing
     * on its own never gets a second check, #GT-06). The delivery itself is driven from {@link #onPostTick}, because
     * GregTech only ever ticks this block's MTE and a port would otherwise never run (#GT-11).</p>
     */
    protected MetaTileEntity pe$wirelessSendPort() {
        // The 121 slots come from the block (`pe$wirelessSendSlots`), so a block that carries no wireless send row answers
        // 0 here and never builds the port: the row cannot exist without a cache, and the cache cannot exist for a role
        // nobody supports (`pe$migrateRoles` clips the bit off such a block).
        if (pe$wirelessSendPort == null && pe$wirelessSendSlots() > 0) {
            pe$wirelessSendPort = new MTEHatchWirelessSendPort(
                this,
                pe$wirelessSendSlots(),
                Math.max(1, mTier),
                new String[] { "Wireless item output for multiblocks",
                    "Cache: " + pe$wirelessSendSlots() + " slots",
                    "Delivers to the bound position; nothing bound = take it by hand" });
            pe$attachPort((MTEHatchWirelessSendPort) pe$wirelessSendPort);
        }
        return pe$wirelessSendPort;
    }

    /**
     * <b>Role 66's port: the wireless send hatch</b> ({@link HatchRole#WIRELESS_SEND_HATCH}) - the fluid half of the same
     * pair, {@link #pe$wirelessSendHatchSlots()} tanks of {@link MTEHatchWirelessSendHatchPort#PE_TANK_SIZE} mB ({@code 25}
     * × {@code 12,800,000} mB) that go to the fluid container at the position the player bound. Same binding as
     * {@link #pe$wirelessSendPort()} - one target per block, shared by both rows (wave 25 D5).
     *
     * <p><b>What it is.</b> {@link MTEHatchWirelessSendHatchPort}, a subclass of GregTech's {@code MTEHatchOutput}: that
     * family is what {@code HatchRoles.pe$registerPort}'s {@code case OUTPUT_HATCH} files into {@code mOutputHatches}, so the
     * host machine's fluid output path ({@code MTEMultiBlockBase.dumpFluid}) fills the twenty-five tanks itself. The tank
     * count comes from {@link #pe$wirelessSendHatchSlots()}, on the same rule as the item half.</p>
     *
     * <p><b>Lazy, attached and driven exactly like the item half</b>, for the same reasons: see
     * {@link #pe$wirelessSendPort()} for the three parts (the {@code new}, the {@link #pe$attachPort} that files it in
     * {@link #pe$ports}, and the {@link #pe$ensurePorts} line) and for why nothing may be allocated before the role is
     * switched on.</p>
     */
    protected MetaTileEntity pe$wirelessSendHatchPort() {
        // The 25 tanks come from the block (`pe$wirelessSendHatchSlots`), on the same rule as the item half above.
        if (pe$wirelessSendHatchPort == null && pe$wirelessSendHatchSlots() > 0) {
            pe$wirelessSendHatchPort = new MTEHatchWirelessSendHatchPort(
                this,
                pe$wirelessSendHatchSlots(),
                Math.max(1, mTier),
                new String[] { "Wireless fluid output for multiblocks",
                    "Cache: " + pe$wirelessSendHatchSlots() + " tanks x " + MTEHatchWirelessSendHatchPort.PE_TANK_SIZE,
                    "Delivers to the bound position; nothing bound = pump it out by hand" });
            pe$attachPort((MTEHatchWirelessSendHatchPort) pe$wirelessSendHatchPort);
        }
        return pe$wirelessSendHatchPort;
    }

    /**
     * <b>Role 64's port when it already exists; never creates one.</b> The non-allocating twin of
     * {@link #pe$wirelessSendPort()}, for callers that run inside GregTech's own accounting and may not build a
     * 121-slot inventory as a side effect of asking a question: {@code PeGtSteamItemBusesMixin} asks this from
     * {@code MTESteamMultiBase#getItemOutputSlots} and {@code #getStoredOutputs}, which GT calls once per parallel
     * calculation. While the role is on the port is built by {@link #pe$ensurePorts} before any recipe can produce,
     * so {@code null} here means "not built yet", not "this block has no such row".
     */
    public final MTEHatchWirelessSendPort pe$wirelessSendPortIfAny() {
        return pe$wirelessSendPort instanceof MTEHatchWirelessSendPort
            ? (MTEHatchWirelessSendPort) pe$wirelessSendPort
            : null;
    }

    // ---------------------------------------------------------------- roles 5 and 7: the fluid output and the muffler

    /**
     * The role 5 port, created the first time it is asked for and then owned by this block for good.
     *
     * <p>Lazy for the same reason as {@link #pe$patternPort()}: the prototype MTE GT registers at startup never forms a
     * multiblock, and this port carries an AE2 fluid cache and a fluid cell slot, so nothing is built until the player has
     * switched the role on at least once ({@link HatchRoles#pe$attach} is what asks).</p>
     */
    public final MTEHatchOutputMEPort pe$meOutputHatchPort() {
        // TEMP-DIAG (W3a bisect): with the switch on the port is not even constructed, so neither this class nor GT's
        // MTEHatchOutputME enters the load path; every caller treats null as "no port". Remove with the switch.
        if (GTHatchConfig.diagSkipWave3Ports()) {
            PEDiagnostics.mark("diagSkipWave3Ports=true: role 5 port not created");
            return null;
        }
        if (pe$meOutputHatchPort == null) {
            pe$meOutputHatchPort = new MTEHatchOutputMEPort(
                this,
                Math.max(1, mTier),
                // No "128kL" line: the port overrides canAcceptFluid (MTEHatchOutputMEPort) so the cache has no
                // total limit - a bounded buffer is exactly what used to stall the machine.
                new String[] { "Fluid output for multiblocks", "Stores directly into ME",
                    "Caches into ME without a total limit" });
            pe$attachPort(pe$meOutputHatchPort);
        }
        return pe$meOutputHatchPort;
    }

    /** The role 5 port when it already exists; never creates one. */
    public final MTEHatchOutputMEPort pe$meOutputHatchPortIfAny() {
        return pe$meOutputHatchPort;
    }

    /**
     * The role 7 port, created the same lazy way as the two above.
     *
     * <p>Its tier is this block's tier, which is also the only thing the port's reduction formula reads: 6/7/8 for the
     * three blocks of the line, all of them above the tier 2 floor of GT's muffler formula
     * ({@code MTEHatchMuffler.java:173-178}).</p>
     */
    public final MTEHatchMufflerPort pe$mufflerPort() {
        // TEMP-DIAG (W3a bisect): same as the role 5 getter above - no construction, no class load. Remove with the switch.
        if (GTHatchConfig.diagSkipWave3Ports()) {
            PEDiagnostics.mark("diagSkipWave3Ports=true: role 7 port not created");
            return null;
        }
        if (pe$mufflerPort == null) {
            pe$mufflerPort = new MTEHatchMufflerPort(
                this,
                Math.max(1, mTier),
                new String[] { "Pollution output for multiblocks", "Reduces pollution by the hatch tier" });
            pe$attachPort(pe$mufflerPort);
        }
        return pe$mufflerPort;
    }

    /** The role 7 port when it already exists; never creates one. */
    public final MTEHatchMufflerPort pe$mufflerPortIfAny() {
        return pe$mufflerPort;
    }

    // ---------------------------------------------------------------- role 8: the maintenance tier

    /**
     * The role 8 port, created the same lazy way as the three above (the prototype MTE GT registers at startup never
     * forms a multiblock, and this port carries a four slot inventory the parent sizes for the auto-repair supplies).
     *
     * <p>Which tier it is, is not decided here: the block does, through the two getters below, and the port only carries
     * the answer into {@link PEMaintenanceDuration}. All three blocks of the line support role 8
     * ({@code pe$supportedRoles()}), so this getter is reached by every one of them.</p>
     */
    public final MTEHatchMaintenancePort pe$maintenancePort() {
        if (pe$maintenancePort == null) {
            pe$maintenancePort = new MTEHatchMaintenancePort(
                this,
                Math.max(1, mTier),
                new String[] { "Maintenance hatch for multiblocks", "Repairs the host automatically",
                    "Scales the host's recipe duration by this block's time multiplier" });
            pe$attachPort(pe$maintenancePort);
        }
        return pe$maintenancePort;
    }

    /** NBT slot of role 8's time multiplier, in percent; the same key on all three blocks. */
    public static final String NBT_MAINTENANCE_PERCENT = "peMaintenancePercent";
    /** NBT slot of role 8's lock switch, celestial tier only. */
    public static final String NBT_MAINTENANCE_LOCK = "peMaintenanceLock";
    /** NBT slot of role 8's lock, in ticks, celestial tier only. */
    public static final String NBT_MAINTENANCE_LOCK_TICKS = "peMaintenanceLockTicks";
    /** The multiplier key of the model before the time multiplier; read once on load, then dropped. */
    public static final String NBT_MAINTENANCE_LEGACY_PERCENT = "peMaintenanceDurationPercent";
    /** The tick cap key of the model before the time multiplier; read once on load, then dropped. */
    public static final String NBT_MAINTENANCE_LEGACY_CAP = "peMaintenanceDurationCap";
    /** Default of {@link #NBT_MAINTENANCE_LOCK_TICKS}: twenty ticks, i.e. one second. */
    public static final int PE_DEFAULT_MAINTENANCE_LOCK_TICKS = 20;

    /**
     * <b>Role 8's time multiplier, in percent of the recipe duration GregTech computed.</b> Read by
     * {@link PEMaintenanceDuration} for every machine that holds this block's maintenance port, once per recipe check.
     *
     * <p>{@value PEMaintenanceDuration#PE_NO_SCALING} means "no policy" and passes the duration through untouched. The
     * range is the block's own ({@link #pe$maintenanceMinPercent()}..{@link #pe$maintenanceMaxPercent()}); the value is
     * clamped on every write, so a reader never sees one outside it.</p>
     */
    public final int pe$maintenancePercent() {
        return pe$maintenancePercent;
    }

    /**
     * Lower end of {@link #pe$maintenancePercent()} on this block. The base class states
     * {@value PEMaintenanceDuration#PE_NO_SCALING}, i.e. a block without a policy can only stay at "no scaling"; the three
     * blocks of the line narrow it down to their own tier.
     */
    public int pe$maintenanceMinPercent() {
        return PEMaintenanceDuration.PE_NO_SCALING;
    }

    /** Upper end of {@link #pe$maintenancePercent()} on this block; see {@link #pe$maintenanceMinPercent()}. */
    public int pe$maintenanceMaxPercent() {
        return PEMaintenanceDuration.PE_NO_SCALING;
    }

    /** Step of one click on the GUI's multiplier row; a block with a wider range takes a wider step. */
    public int pe$maintenanceStep() {
        return 5;
    }

    /**
     * Writes role 8's time multiplier, clamped to this block's range (the first of the two clamps; the second is the
     * container's, on the request a window sends). An out of range request is written back as the clamped value and
     * reported once per block, because the alternative - a silent clamp - leaves a player whose client and server disagree
     * with no line to look at.
     */
    public final void pe$setMaintenancePercent(int aPercent) {
        final int min = pe$maintenanceMinPercent();
        final int max = pe$maintenanceMaxPercent();
        final int clamped = Math.max(min, Math.min(max, aPercent));
        if (clamped != aPercent) pe$warnMaintenanceRange("multiplier", aPercent, clamped, min, max);
        if (clamped == pe$maintenancePercent) return;
        pe$maintenancePercent = clamped;
        markDirty();
    }

    /** The five PCB factory grants of this block, see {@link NBT_PCB_UPGRADES}; the empty mask buys nothing. */
    public final int pe$pcbUpgrades() {
        return pe$pcbUpgrades;
    }

    /**
     * Writes the grant mask. Every writer goes through {@link PePcbState#sanitize}, so a mask a packet or a save file
     * carried can never set a bit this build does not know - the grant would be invisible in the panel and would still
     * change what the host skips, which is the one thing that must not happen.
     */
    public final void pe$setPcbUpgrades(int aMask) {
        final int sanitized = PePcbState.sanitize(aMask);
        if (sanitized == pe$pcbUpgrades) return;
        pe$pcbUpgrades = sanitized;
        markDirty();
    }

    /**
     * Role 57's ten PCB parameters as this block holds them, see {@link PePcbParams}. Read-only by contract: the object is
     * replaced, never edited, so a caller that wants one value changed goes through {@link #pe$applyPcbParam} (the panel's
     * route) or takes a copy. The host side reads it through {@link PePcbParams#pe$formula} with the line width it owns.
     */
    public final PePcbParams pe$pcbParams() {
        return pe$pcbParams;
    }

    /**
     * <b>Whether role 57's six switches are independent on this block.</b> {@code false} here - the red matter hatch's two
     * groups hold at most one lit button each ({@link PePcbParams#pe$setFlag}) and {@link PePcbParams#pe$valid()} keeps
     * asking the formula for the exclusive combination - and {@code true} on the celestial hatch
     * ({@link MTEHatchPanGalactic}), whose S/O/M/R may stand together. A constant on every tier, which is what lets the
     * field initialiser below ask it before any constructor body has run.
     */
    public boolean pe$multiFlags() {
        return false;
    }

    /** Whether this block carries role 57's celestial mode switch ({@link PePcbParams#pe$celestial()}). */
    public boolean pe$celestialSupported() {
        return false;
    }

    /**
     * A default set that already carries this block's flag policy: the one place a set is built for the block itself, so a
     * fresh block can never start out under its neighbour's policy.
     */
    private PePcbParams pe$pcbDefaults() {
        final PePcbParams out = new PePcbParams();
        out.pe$setMultiFlags(pe$multiFlags());
        return out;
    }

    /** Role 57's celestial mode as this block holds it; {@code false} on every tier without the switch. */
    public final boolean pe$celestial() {
        return pe$pcbParams.pe$celestial();
    }

    /**
     * Switches the celestial mode. A block without the switch answers nothing at all - the panel does not draw the button,
     * and this gate is what keeps a hand built packet from reaching the mode on the red matter hatch. The set is replaced
     * rather than edited, the rule {@link #pe$pcbParams()} documents.
     */
    public final void pe$setPcbCelestial(boolean aOn) {
        if (!pe$celestialSupported() || pe$pcbParams.pe$celestial() == aOn) return;
        final PePcbParams next = new PePcbParams(pe$pcbParams);
        next.pe$setCelestial(aOn);
        pe$pcbParams = next;
        markDirty();
    }

    /**
     * The three facts about role 57 a panel cannot derive from the two parameter words: this block's flag policy, whether
     * it carries the celestial switch, and whether that switch is on ({@link #PE_PCB_EXTRA_MULTI_FLAGS} and its two
     * neighbours). They travel in the open packet, which is also the answer to every click of that pane.
     */
    public final int pe$pcbExtra() {
        int extra = pe$multiFlags() ? PE_PCB_EXTRA_MULTI_FLAGS : 0;
        if (!pe$celestialSupported()) return extra;
        extra |= PE_PCB_EXTRA_CELESTIAL;
        if (pe$pcbParams.pe$celestial()) extra |= PE_PCB_EXTRA_CELESTIAL_ON;
        return extra;
    }

    /**
     * <b>One preset, all of it or none of it.</b> The candidate is built beside the stored set and checked
     * ({@link PePcbPresets#pe$candidate}), the controller's line width is written next - only after that candidate passed,
     * and only when a controller answered - and the block's own set is replaced last. Everything before the assignment can
     * only answer "no", and every "no" returns with nothing stored, so a player who clicks a preset and is refused still
     * holds the set they had.
     *
     * @return {@link #PE_PRESET_OK}, {@link #PE_PRESET_NO_HOST}, or {@link #PE_PRESET_REFUSED} - the last with the reason
     *         already in the block's status line
     */
    private int pe$applyPcbPreset(int column) {
        final PePcbPresets.Preset preset = PePcbPresets.pe$preset(column, pe$celestialSupported());
        final PePcbParams candidate = PePcbPresets.pe$candidate(preset, pe$pcbParams);
        if (candidate == null) {
            pe$setStatus(
                preset == null ? "pe.gt.hatch.gui.pcb_refused_unknown" : "pe.gt.hatch.gui.pcb_refused_domain");
            return PE_PRESET_REFUSED;
        }
        final MTEMultiBlockBase host = pe$host();
        // The controller first: a width the machine refused must not leave the block on a preset it cannot run, and this
        // order is what keeps the two sides from ever disagreeing about which preset the player picked.
        if (host != null && !PePcbHost.pe$setLineWidthUm(host, preset.pe$wUm())) {
            pe$setStatus("pe.gt.hatch.gui.pcb_preset_refused_width");
            return PE_PRESET_REFUSED;
        }
        pe$pcbParams = candidate;
        markDirty();
        return host == null ? PE_PRESET_NO_HOST : PE_PRESET_OK;
    }

    /**
     * One parameter intent from the panel, stored only when it leaves the whole set legal: the candidate is built beside
     * the stored one, moved by {@link PePcbParams#pe$apply} - which refuses a step that would break one of the cross
     * limits - and then checked again with {@link PePcbParams#pe$valid}, so a refused write can never leave half of the
     * nine moved. An unknown index or a payload the parameter cannot take is refused before either check runs, and every
     * refusal is handed to the panel with the key that names it: a click that changes nothing and says nothing is the one
     * outcome this route does not have.
     */
    private boolean pe$applyPcbParam(int intent) {
        final PePcbParams candidate = new PePcbParams(pe$pcbParams);
        final int refusal = candidate
            .pe$apply(PePcbParams.pe$intentIndex(intent), PePcbParams.pe$intentPayload(intent));
        if (refusal != PePcbParams.PE_APPLY_OK) {
            pe$setStatus(pe$pcbRefusalKey(refusal));
            return false;
        }
        if (!candidate.pe$valid()) {
            pe$setStatus("pe.gt.hatch.gui.pcb_refused_domain");
            return false;
        }
        pe$pcbParams = candidate;
        markDirty();
        return true;
    }

    /** The language key naming why one parameter write was refused; see {@link PePcbParams#pe$apply}. */
    private static String pe$pcbRefusalKey(int refusal) {
        switch (refusal) {
            case PePcbParams.PE_APPLY_THICK_COPPER:
                return "pe.gt.hatch.gui.pcb_refused_thick_copper";
            case PePcbParams.PE_APPLY_THIN_BOARD:
                return "pe.gt.hatch.gui.pcb_refused_thin_board";
            case PePcbParams.PE_APPLY_CURRENT:
                return "pe.gt.hatch.gui.pcb_refused_current";
            default:
                return "pe.gt.hatch.gui.pcb_refused_unknown";
        }
    }

    /**
     * <b>Role 8's lock switch</b>, celestial tier only (see {@link #pe$maintenanceLockSupported()}). While it is on, the
     * multiplier stops applying and the duration is {@link #pe$maintenanceLockTicks()} exactly - shorter or longer than
     * the recipe, because the point of the switch is that the power draw stays what GregTech computed and only the time
     * changes.
     */
    public final boolean pe$maintenanceLock() {
        return pe$maintenanceLock;
    }

    /** Whether this block carries the lock at all: the celestial tier does, the other two answer {@code false}. */
    public boolean pe$maintenanceLockSupported() {
        return false;
    }

    /** The lock's tick count, in the range of {@link PEMaintenanceDuration#pe$clampLockTicks(int)}. */
    public final int pe$maintenanceLockTicks() {
        return pe$maintenanceLockTicks;
    }

    /**
     * Switches the lock; a block that does not carry one stays off whatever is asked, so no reader has to check support
     * twice.
     */
    public final void pe$setMaintenanceLock(boolean aLock) {
        final boolean next = aLock && pe$maintenanceLockSupported();
        if (next == pe$maintenanceLock) return;
        pe$maintenanceLock = next;
        markDirty();
    }

    /** Writes the lock's tick count, clamped to {@link PEMaintenanceDuration#PE_MIN_LOCK_TICKS}..{@code MAX}; same rule as {@link #pe$setMaintenancePercent(int)}. */
    public final void pe$setMaintenanceLockTicks(int aTicks) {
        final int clamped = PEMaintenanceDuration.pe$clampLockTicks(aTicks);
        if (clamped != aTicks) {
            pe$warnMaintenanceRange(
                "lock ticks",
                aTicks,
                clamped,
                PEMaintenanceDuration.PE_MIN_LOCK_TICKS,
                PEMaintenanceDuration.PE_MAX_LOCK_TICKS);
        }
        if (clamped == pe$maintenanceLockTicks) return;
        pe$maintenanceLockTicks = clamped;
        markDirty();
    }

    /** {@link #pe$setMaintenancePercent(int)}'s clamp, without the warning: the NBT load is not a request. */
    private int pe$clampMaintenancePercent(int aPercent) {
        return Math.max(pe$maintenanceMinPercent(), Math.min(pe$maintenanceMaxPercent(), aPercent));
    }

    /** The one line an out of range role 8 write costs this block. */
    private void pe$warnMaintenanceRange(String what, int requested, int clamped, int min, int max) {
        if (pe$maintenanceRangeWarned) return;
        pe$maintenanceRangeWarned = true;
        PELogger.logWarn(
            "Role 8 at " + pe$where()
                + ": maintenance "
                + what
                + " "
                + requested
                + " is outside "
                + min
                + ".."
                + max
                + " on "
                + getClass().getSimpleName()
                + ", so "
                + clamped
                + " is used");
    }

    /**
     * Role 8's three parameters, read through the same clamps every writer uses, and the two keys of the model before the
     * time multiplier migrated instead of ignored.
     *
     * <p>The old percentage is the same unit, so it is clamped into this block's new range. The old tick cap was a
     * "shorten only" clamp; it becomes a lock that is explicitly <b>off</b>, because the old semantics must not turn into
     * a stretch on the next load. Both old keys are removed from the tag so a save from here on carries the new keys
     * only.</p>
     */
    private void pe$loadMaintenance(NBTTagCompound aNBT) {
        if (aNBT.hasKey(NBT_MAINTENANCE_PERCENT)) {
            pe$maintenancePercent = pe$clampMaintenancePercent(aNBT.getInteger(NBT_MAINTENANCE_PERCENT));
        } else if (aNBT.hasKey(NBT_MAINTENANCE_LEGACY_PERCENT)) {
            pe$maintenancePercent = pe$clampMaintenancePercent(aNBT.getInteger(NBT_MAINTENANCE_LEGACY_PERCENT));
        }
        aNBT.removeTag(NBT_MAINTENANCE_LEGACY_PERCENT);
        if (aNBT.hasKey(NBT_MAINTENANCE_LOCK_TICKS)) {
            pe$maintenanceLockTicks = PEMaintenanceDuration
                .pe$clampLockTicks(aNBT.getInteger(NBT_MAINTENANCE_LOCK_TICKS));
        } else if (aNBT.hasKey(NBT_MAINTENANCE_LEGACY_CAP)) {
            // The old cap was "shorten only", the new lock stretches as well: off, so the next load cannot lengthen a
            // recipe the player never asked to lengthen.
            pe$maintenanceLockTicks = PEMaintenanceDuration
                .pe$clampLockTicks(aNBT.getInteger(NBT_MAINTENANCE_LEGACY_CAP));
            pe$maintenanceLock = false;
        }
        aNBT.removeTag(NBT_MAINTENANCE_LEGACY_CAP);
        pe$maintenanceLock = pe$maintenanceLockSupported() && aNBT.getBoolean(NBT_MAINTENANCE_LOCK);
    }

    /**
     * Hands this mod's viewable class to AE2's interface terminal, once.
     *
     * <p>AE2 only lists an interface whose <b>class</b> was registered with
     * {@code AEApi.instance().registries().interfaceTerminal()} ({@code InterfaceTerminalRegistry#register}, and
     * {@code ContainerInterfaceTerminal#updateList} walks {@code getSupportedClasses()} at
     * {@code ContainerInterfaceTerminal.java:271-276}); GregTech registers its own crafting input the same way
     * ({@code gregtech/crossmod/ae2/AE2Compat.java:25-28}). Registration is idempotent and retried by {@link #pe$attach},
     * because the first attempt may run before AE2's registries are up.</p>
     */
    public static void pe$registerInterfaceTerminal() {
        if (pe$viewableRegistered) return;
        try {
            // One entry per concrete block, because AE2 keys its machine sets by the exact class of the node's machine
            // (GridNode.getMachineClass, GridNode.java:112-114, and Grid.getMachines is a Map lookup, Grid.java:45-215):
            // registering this abstract base would match nothing.
            AEApi.instance()
                .registries()
                .interfaceTerminal()
                .register(MTEHatchDarkMatterSuper.class);
            AEApi.instance()
                .registries()
                .interfaceTerminal()
                .register(MTEHatchRedMatterUltimate.class);
            AEApi.instance()
                .registries()
                .interfaceTerminal()
                .register(MTEHatchPanGalactic.class);
            pe$viewableRegistered = true;
        } catch (Throwable t) {
            // AE2 not up yet, or absent: the block simply does not appear in interface terminals. Not fatal, and the next
            // attach retries.
            if (GTHatchConfig.debug()) {
                PELogger.logWarn("Could not register the ProjectE hatch with AE2's interface terminal: " + t);
            }
            // The PELogger line above is silent unless debug is on, and this is one of the two places where a start can
            // meet AE2 before AE2 is ready, so the reason is also left where it is always visible (see PEDiagnostics).
            PEDiagnostics.note("MTEHatchProjectEBase.pe$registerInterfaceTerminal", t);
        }
    }

    // ---------------------------------------------------------------- AE2: crafting provider on the node owner

    /*
     * AE2 asks the grid host of the node for patterns, and that host is this tile, not the port (the proxy is created
     * with "this" in getProxy and BaseMetaTileEntity delegates to its MTE, BaseMetaTileEntity.java:2129-2141). Both
     * interfaces are therefore implemented here and forward, so the port stays a plain GT hatch.
     */

    @Override
    public void provideCrafting(ICraftingProviderHelper craftingTracker) {
        final MTEHatchPatternInputPort port = pe$patternPortIfAny();
        final MTEHatchBloodPatternPort blood = pe$bloodPatternPortIfAny();
        final MTEHatchAlchemyPatternPort alchemy = pe$alchemyPortIfAny();
        final MTEHatchViolentMoonPort violentMoon = pe$violentMoonPortIfAny();
        // 角色 52/53（神秘时代两个核心）的两个端口。**这张清单就是 AE2 能看到的全部 provider**：AE2 只问这台方块
        // （CraftingGridCache#addNode 判的是 machine，不是端口），方块在这里转发。一个端口不登记在下面这几行里，
        // 它的 provideCrafting 就永远不被调用：样板一次都不会被 addCraftingOption，AE2 于是认为这台方块什么都不会做，
        // 而端口里的 pe$lastSkip 也永远是 null。**新增任何 provider 端口都必须加进这里和 pushPattern。**
        // 顺序：既有四族保持原样，新族接在它们之后。
        final MTEHatchThaumcraftArcanePort arcane = pe$arcanePortIfAny();
        final MTEHatchThaumcraftCruciblePort crucible = pe$cruciblePortIfAny();
        // 角色 54（注魔矩阵）也接在同一张清单的末尾。**这张清单就是 AE2 能看到的全部 provider**：漏登记一族，那一族的
        // provideCrafting 永远不被调用，样板一次都不会被 addCraftingOption（见上面 4984-4988 的说明）。
        final MTEHatchInfusionMatrixPort infusion = pe$infusionPortIfAny();
        // 角色 56（天堂研究台）同样接在这张清单的末尾：漏一族，那一族的 provideCrafting 永远不被调用，样板一次都不会被
        // addCraftingOption，AE2 于是认为这台方块不会做那件事，端口里的 pe$lastSkip 也永远是 null（见上面 4984-4988 的说明）。
        final MTEHatchHeavenlyResearchPort heavenly = pe$heavenlyPortIfAny();
        // 工业转化桌也接在这张清单的末尾（§3.3 item 5）。它是一个客户端口：没有角色位，工业态之外 functional() 恒假，
        // 所以一条样板都不会被广播——但**必须登记在这里**，否则桌下这座仓室在 AE2 眼里永远不会做这件事。
        final MTEHatchIndustrialPort industrial = pe$industrialPortIfAny();
        if (port == null && blood == null && alchemy == null && violentMoon == null && arcane == null
            && crucible == null && infusion == null && heavenly == null && industrial == null) {
            pe$debugDual("provideCrafting -> nothing advertised, this block owns no crafting provider port");
            return;
        }
        if (port != null) port.provideCrafting(craftingTracker);
        if (blood != null) blood.provideCrafting(craftingTracker);
        if (alchemy != null) alchemy.provideCrafting(craftingTracker);
        if (violentMoon != null) violentMoon.provideCrafting(craftingTracker);
        if (arcane != null) arcane.provideCrafting(craftingTracker);
        if (crucible != null) crucible.provideCrafting(craftingTracker);
        if (infusion != null) infusion.provideCrafting(craftingTracker);
        if (heavenly != null) heavenly.provideCrafting(craftingTracker);
        if (industrial != null) industrial.provideCrafting(craftingTracker);
    }

    /**
     * A push reaches whichever port of this block owns the pattern. AE2 normally calls the <b>medium</b> itself - and
     * both ports name themselves in {@code addCraftingOption} - so this forwarding is the symmetric path for a caller that
     * knows the block instead. The role-1 bus answers {@code false} for a pattern of role 42 before touching anything
     * ({@code MTEHatchPatternInputPort#pushPattern} fails its index lookup first), so trying it costs one lookup.
     */
    @Override
    public boolean pushPattern(ICraftingPatternDetails patternDetails, InventoryCrafting table) {
        final MTEHatchPatternInputPort port = pe$patternPortIfAny();
        if (port != null && port.pushPattern(patternDetails, table)) return true;
        final MTEHatchBloodPatternPort blood = pe$bloodPatternPortIfAny();
        if (blood != null && blood.pushPattern(patternDetails, table)) return true;
        final MTEHatchAlchemyPatternPort alchemy = pe$alchemyPortIfAny();
        if (alchemy != null && alchemy.pushPattern(patternDetails, table)) return true;
        final MTEHatchViolentMoonPort violentMoon = pe$violentMoonPortIfAny();
        if (violentMoon != null && violentMoon.pushPattern(patternDetails, table)) return true;
        // 同 provideCrafting 的那张清单：少登记一族，那一族的样板就永远推不动（它的 pushPattern 谁都不会调）。
        final MTEHatchThaumcraftArcanePort arcane = pe$arcanePortIfAny();
        if (arcane != null && arcane.pushPattern(patternDetails, table)) return true;
        final MTEHatchThaumcraftCruciblePort crucible = pe$cruciblePortIfAny();
        if (crucible != null && crucible.pushPattern(patternDetails, table)) return true;
        // 同 provideCrafting 的那张清单：少登记一族，那一族的样板就永远推不动（它的 pushPattern 谁都不会调）。
        final MTEHatchInfusionMatrixPort infusion = pe$infusionPortIfAny();
        if (infusion != null && infusion.pushPattern(patternDetails, table)) return true;
        // 同 provideCrafting 的那张清单：少登记一族，那一族的样板就永远推不动（它的 pushPattern 谁都不会调）。
        final MTEHatchHeavenlyResearchPort heavenly = pe$heavenlyPortIfAny();
        if (heavenly != null && heavenly.pushPattern(patternDetails, table)) return true;
        // 同 provideCrafting 的那张清单：工业转化桌也在这里（§3.3 item 6）。端口自己首行问 functional()，也就是"桌还在
        // 上方且工业态开着"，关着时它立刻答 false，代价是一次字段读。
        final MTEHatchIndustrialPort industrial = pe$industrialPortIfAny();
        if (industrial != null && industrial.pushPattern(patternDetails, table)) return true;
        pe$debugDual("pushPattern -> refused, no crafting provider port of this block took the pattern");
        return false;
    }

    /**
     * Busy if either port is: the role-1 bus never is, and role 42 settles inside its own push. The two Thaumcraft ports
     * (roles 52/53) are not asked here on purpose - both answer {@code false} unconditionally
     * ({@code MTEHatchThaumcraftArcanePort#isBusy}/{@code MTEHatchThaumcraftCruciblePort#isBusy}), because a push is settled
     * inside {@code pushPattern}, so there is never a batch in flight for AE2 to wait on.
     */
    @Override
    public boolean isBusy() {
        final MTEHatchPatternInputPort port = pe$patternPortIfAny();
        if (port != null && port.isBusy()) return true;
        final MTEHatchBloodPatternPort blood = pe$bloodPatternPortIfAny();
        return blood != null && blood.isBusy();
    }

    /**
     * <b>Tells the network to re-read every provider's pattern list.</b>
     *
     * <p>{@code MENetworkCraftingPatternChange} is the only door: {@code CraftingGridCache} answers it by clearing its
     * crafting tables and calling {@code provideCrafting} on every provider the grid collected. It is therefore posted
     * only when the pattern set really changed ({@link MTEHatchBloodPatternPort#pe$patternsChanged()}), from the ten-tick
     * blood tick - one event per written slot would rebuild the whole grid's pattern cache per slot.</p>
     */
    private void pe$postCraftingPatternChange() {
        final AENetworkProxy proxy = getProxy();
        if (proxy == null || !proxy.isActive()) return;
        try {
            proxy.getGrid()
                .postEvent(new MENetworkCraftingPatternChange(this, proxy.getNode()));
        } catch (Throwable t) {
            PEDiagnostics.note("MTEHatchProjectEBase.pe$postCraftingPatternChange", t);
        }
    }

    /**
     * A line per <b>change</b> of what the forwarder answers, plus every two hundredth identical call: GT polls
     * {@code justUpdated()} every tick (MTEMultiBlockBase.java:700-703), so anything per call would bury the one line
     * that changed. The counter is the answer to "did the machine ever ask this block at all?".
     */
    private void pe$debugDual(String line) {
        if (!GTHatchConfig.patternDebug()) return;
        final long calls = ++pe$dualCalls;
        if (calls % 200 != 0 && line.equals(pe$dualLine)) return;
        pe$dualLine = line;
        if (GTHatchConfig.debug()) PELogger.logInfo("[PEPattern][host " + pe$where() + "] asks=" + calls + " " + line);
    }

    // ---------------------------------------------------------------- IDualInputHatch, answered by role 1's port

    /*
     * This one differs from the two forwardings above: AE2 asks the node's grid host, but GregTech asks the <b>base
     * tile's MTE</b>, and that is this tile. addInputBusToMachineList diverts anything that is an IDualInputHatch into
     * mDualInputHatches and never touches mInputBusses (MTEMultiBlockBase.java:2076-2081), which is how the machine then
     * reaches doCheckRecipe (:1040-1068), getAllStoredInputs (:1814-1821) and drain (:1740-1754) for this block. This
     * class is therefore the object in that list and every answer comes from the port, which is the pattern store.
     */

    /**
     * Polled and cleared by the machine every tick it considers a recipe check (MTEMultiBlockBase.java:700-703), and the
     * polling <b>is</b> the reset. All three sources are therefore asked on every call and none of them may be
     * short-circuited away: the machine's own loop notes why - "check all of them (i.e. do not return early) to reset the
     * state of all of them" (:698-702) - so an early return would leave one port's pending insert set for ever, and a
     * switched off role would answer its old flag on the next enable.
     */
    @Override
    public boolean justUpdated() {
        boolean updated = false;
        final MTEHatchPatternInputPort pattern = pe$patternPortIfAny();
        if (pattern != null) updated |= pattern.justUpdated();
        final MTEHatchManualInputPort manual = pe$manualInputPortIfAny();
        if (manual != null) updated |= manual.pe$justUpdated();
        final MTEHatchStockingInputPort stocking = pe$stockingInputPortIfAny();
        if (stocking != null) updated |= stocking.pe$justUpdated();
        if (!updated && pattern == null) {
            pe$debugDual("justUpdated() -> false, there is no pattern port on this block");
        }
        return updated;
    }

    /**
     * Every {@link IDualInputInventory} this block contributes to the recipe check, in priority order: the pattern slots
     * first (unchanged from before roles 2 and 3 existed), then role 2's manual region, then role 3's stocking
     * declarations. {@code doCheckRecipe} walks exactly this iterator and returns on the first recipe that starts
     * (MTEMultiBlockBase.java:1040-1067), so the order is what decides which recipe wins when several match.
     *
     * <p><b>Why the extra members exist at all.</b> A dual input hatch is the one hatch family GregTech collects from the
     * base tile's MTE itself (:2076-2081), so this block itself can never be in {@code mInputBusses} and a second
     * {@code MTEHatchInputBus} of it would never be read. Roles 2 and 3 are therefore the two extra routes into this
     * loop - the same route the pattern slots already take, and role 3's only route.</p>
     *
     * <p><b>Role 2 also walks the merged branch.</b> Its port <b>is</b> a plain {@code MTEHatchInputBus} and it is
     * registered in the machine's {@code mInputBusses} as well ({@code HatchRoles.pe$registerPortUnchecked}, case
     * {@code MANUAL_INPUT_4X4}), so {@code getStoredInputsForColor} sees the same slots next to every ordinary input bus
     * (:1110-1116). A member of this iterator is tried <em>alone</em> (:1040-1067) and that loop returns on success
     * (:1059-1060), so the two are consecutive attempts - never one batch counted twice.</p>
     *
     * <p><b>Cost.</b> With both switches off, this method is what it always was: one forward to the pattern port's
     * cached list. Only while a role 2 or role 3 switch is on is the pattern list walked into a combined list - once per
     * recipe check, and the machine walks that same list right afterwards anyway.</p>
     */
    @Override
    public Iterator<? extends IDualInputInventoryWithPattern> inventories() {
        final List<IDualInputInventoryWithPattern> extra = pe$extraInventories();
        final MTEHatchPatternInputPort pattern = pe$patternPortIfAny();
        if (extra.isEmpty()) {
            if (pattern == null) {
                pe$debugDual("inventories() -> empty, there is no pattern port on this block");
                return Collections.<IDualInputInventoryWithPattern>emptyList()
                    .iterator();
            }
            return pattern.inventories();
        }
        final List<IDualInputInventoryWithPattern> all = new ArrayList<>();
        if (pattern != null) {
            for (Iterator<? extends IDualInputInventoryWithPattern> it = pattern.inventories(); it.hasNext();) {
                all.add(it.next());
            }
        }
        all.addAll(extra);
        if (GTHatchConfig.patternDebug()) {
            pe$debugDual("inventories() -> " + all.size() + " member(s), of which " + extra.size() + " from roles 2/3");
        }
        return all.iterator();
    }

    /**
     * The members {@link #inventories()} appends behind the pattern slots: <b>role 2's manual region and role 3's
     * stocking buffers</b>, each behind its own switch. The two rows are separate bits of the role table and separate
     * bits of both persistent sets, so switching one off never touches the other, and a role that is off simply stops
     * appearing here (its port keeps its place in {@code pe$ports()}, so the host structure is untouched - see
     * {@link HatchPort}).
     *
     * <p>Role 2 sits on <b>both</b> input paths on purpose, and they are consecutive attempts, not one batch counted
     * twice. As a member of this list the manual region is an independent {@code IDualInputInventory}, which the dual
     * loop tries on its own ({@code MTEMultiBlockBase.java:1040-1067}); its port is <em>also</em> in the host's
     * {@code mInputBusses} ({@code HatchRoles.pe$registerPortUnchecked}, case {@code MANUAL_INPUT_4X4}), so GT's merged
     * branch sees it as well ({@code getStoredInputsForColor} over {@code mInputBusses}, :1110-1116 - that collector
     * walks {@code mInputBusses} only, :1775-1808, never {@code mDualInputHatches}). The dual loop returns on success
     * (:1059-1060), so the merged branch runs only after every dual-input inventory has failed. With input separation on
     * GT walks {@code mInputBusses} one by one itself (:1090-1104) - the "unless" half of the requirement is GT's own
     * branch and this mod writes no switch test of its own. Role 3 has no GT bus registration at all and reaches the
     * recipe check <b>only</b> through this list.</p>
     */
    private List<IDualInputInventoryWithPattern> pe$extraInventories() {
        final boolean manual = pe$manualInputPort != null && pe$manualInputPort.functional();
        final boolean stocking = pe$stockingInputPort != null && pe$stockingInputPort.functional();
        // One bit per switch, so all four on/off combinations of roles 2 and 3 stay distinct cache keys.
        final int mask = (manual ? 1 : 0) | (stocking ? 2 : 0);
        if (mask == pe$extraInventoriesMask && pe$extraInventories != null) return pe$extraInventories;
        final List<IDualInputInventoryWithPattern> built = new ArrayList<>(2);
        if (manual) built.add(pe$manualInputPort);
        if (stocking) built.add(pe$stockingInputPort);
        pe$extraInventories = Collections.unmodifiableList(built);
        pe$extraInventoriesMask = mask;
        return pe$extraInventories;
    }

    /**
     * GT hands the machine's {@link ProcessingLogic} to the object it collected into {@code mDualInputHatches}
     * (MTEMultiBlockBase.java:1944-1956) - that object is <b>this</b> tile, not the port - so this forward is the only
     * way GT's own cache invalidation reaches the list that actually holds the patterns. Without it every
     * {@code removeInventoryRecipeCache} call GT makes for a changed pattern (ProcessingLogic.java:176-178, reached from
     * the port through {@code pe$dropRecipeCaches}) had an empty target, and the recipe set cached for a slot survived
     * every pattern edit: {@code process()} then keeps walking a set the live inputs can no longer satisfy
     * (:388-392) and answers NO_RECIPE while the bus looks full. This is why the host implements
     * {@link IDualInputHatchWithPattern} and not just {@link IDualInputHatch}.
     */
    @Override
    public void setProcessingLogic(ProcessingLogic pl) {
        final MTEHatchPatternInputPort port = pe$patternPortIfAny();
        // Guarded at the call site: the line names the logic, so it would build a string on every structure check.
        if (GTHatchConfig.patternDebug()) {
            pe$debugDual(
                port == null ? "setProcessingLogic(" + pl + ") -> dropped, there is no pattern port on this block"
                    : "setProcessingLogic(" + pl + ") -> forwarded to the pattern port");
        }
        if (port != null) port.setProcessingLogic(pl);
    }

    /**
     * GT reads this for exactly one purpose: the fluid branch of {@code drain}
     * ({@code MTEMultiBlockBase.java:1742-1753}), which walks {@code getFluidInputs()} of the <b>first</b> non-empty
     * inventory and rewrites those amounts in place. A stocking declaration the network currently fills is therefore
     * offered first - a pattern slot that is non-empty but carries no fluid would otherwise answer the drain with "no such
     * fluid" while the stocking fluid sits right next to it. Outside a recipe check nothing is exposed (that is what the
     * exposure window means), so the pattern port answers there, exactly as before.
     */
    @Override
    public Optional<IDualInputInventory> getFirstNonEmptyInventory() {
        final MTEHatchStockingInputPort stocking = pe$stockingInputPortIfAny();
        if (stocking != null && stocking.functional() && !stocking.pe$fluidEmpty()) {
            return Optional.<IDualInputInventory>of(stocking);
        }
        final MTEHatchPatternInputPort port = pe$patternPortIfAny();
        return port == null ? Optional.<IDualInputInventory>empty() : port.getFirstNonEmptyInventory();
    }

    /**
     * Whether any dual input inventory of this block can carry fluids - asked by {@code drain} before it takes the branch
     * above (:1742) and only there. Role 2 is items only; role 1 and role 3 both answer yes.
     */
    @Override
    public boolean supportsFluids() {
        final MTEHatchPatternInputPort port = pe$patternPortIfAny();
        if (port != null && port.supportsFluids()) return true;
        final MTEHatchStockingInputPort stocking = pe$stockingInputPortIfAny();
        return stocking != null && stocking.functional();
    }

    @Override
    public ItemStack[] getSharedItems() {
        final MTEHatchPatternInputPort port = pe$patternPortIfAny();
        return port == null ? new ItemStack[0] : port.getSharedItems();
    }

    // ---------------------------------------------------------------- AE2: interface terminal view

    /** Monotonic revision for the live terminal view, including role toggles and every slot mutation. */
    @Override
    public final long pe$terminalPatternRevision() {
        return pe$terminalPatternRevision;
    }

    /** Called by the pattern port after every persisted terminal-visible slot change. */
    final void pe$terminalPatternChanged() {
        pe$terminalPatternRevision++;
    }

    /** Revision-checked write for AE2: validates the complete observed slot before replacing it. */
    @Override
    public final boolean pe$replaceTerminalPattern(long revision, int slot, ItemStack expected, ItemStack replacement) {
        if (revision != pe$terminalPatternRevision() || !shouldDisplay()) return false;
        return pe$patternPort.pe$replaceTerminalPattern(slot, expected, replacement);
    }

    @Override
    public int rows() {
        final MTEHatchPatternInputPort port = pe$patternPortIfAny();
        return port == null ? 0 : port.pe$rows();
    }

    @Override
    public int rowSize() {
        return MTEHatchPatternInputPort.PE_SHARED_COLUMNS;
    }

    @Override
    public IInventory getPatterns() {
        return shouldDisplay() ? pe$patternPort.pe$patternsView() : null;
    }

    @Override
    public String getName() {
        final MTEHatchPatternInputPort port = pe$patternPortIfAny();
        return port == null ? getLocalName() : port.pe$displayName();
    }

    @Override
    public TileEntity getTileEntity() {
        return (TileEntity) getBaseMetaTileEntity();
    }

    /** Nothing to show while the role is off: the terminal would otherwise list an empty, unusable interface. */
    @Override
    public boolean shouldDisplay() {
        return pe$patternPort != null && pe$isRegistered(HatchRole.PATTERN_INPUT) && pe$patternPort.functional();
    }

    /** Pattern optimisation rewrites pattern NBT in place; on 240/720 patterns that is not a GUI worth having. */
    @Override
    public boolean allowsPatternOptimization() {
        return false;
    }

    /** Required by {@code IGridProxyable} (and by the interface terminal, which uses the same value). */
    @Override
    public DimensionalCoord getLocation() {
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        final World world = base == null ? null : base.getWorld();
        if (world == null) return null;
        return new DimensionalCoord(world, base.getXCoord(), base.getYCoord(), base.getZCoord());
    }

    /** Required by {@code IGridHost}: the node of this block's proxy, on every side. */
    @Override
    public IGridNode getGridNode(ForgeDirection dir) {
        final AENetworkProxy proxy = getProxy();
        return proxy == null ? null : proxy.getNode();
    }

    /**
     * Attaches a port MTE to this block: it answers through the same coordinates as the main tile and never ticks. The
     * port decides its own functional state from {@link HatchPort#functional()}, which reads this block's active set.
     */
    protected final <T extends MetaTileEntity & HatchPort> T pe$attachPort(T port) {
        port.setBaseMetaTileEntity(pe$tileView(port));
        pe$ports.put(port.role(), port);
        return port;
    }

    /**
     * The base tile view of one port: an {@link IGregTechTileEntity} whose {@code getMetaTileEntity()} answers with that
     * port, so a machine's own hatch adder reads the port off the tile it is handed.
     *
     * <p>This is how a port reaches a machine's <b>private</b> hatch list without this mod writing that list: the two
     * catalyst hosts collect with adders of their own that dispatch on {@code getMetaTileEntity()}
     * ({@code MTEChemicalPlant.addToMachineList} :541-551,
     * {@code MTEQuantumForceTransformer.addCatalystHousingToMachineList} :649-658), so they write the list themselves and
     * only ever see a {@code MetaTileEntity} of the family they already accept - see
     * {@code HatchRoles.pe$registerPort}'s two private cases. {@code null} when the role has no port (yet).</p>
     */
    public final IGregTechTileEntity pe$portTileView(HatchRole role) {
        final MetaTileEntity port = pe$ports.get(role);
        return port == null ? null : pe$tileView(port);
    }

    /**
     * A stand-in {@link IGregTechTileEntity} that forwards everything to the real base tile except the MTE slot:
     * {@code getMetaTileEntity} answers with the port and {@code setMetaTileEntity} is swallowed, so GT's setter cannot
     * replace the block's real MTE with the port.
     *
     * <p><b>Why it also declares {@link IActionHost}.</b> {@code MTEHatchOutputME.getRequest()} (:326-329) calls
     * {@code new MachineSource((IActionHost) getBaseMetaTileEntity())}, and that method is {@code private}, so there is no
     * override to put a better answer in front of the cast. The cast therefore has to succeed on the object the port sees
     * as its base tile - this view. Nothing is implemented here: {@code getActionableNode()} falls through to the real
     * {@code BaseMetaTileEntity} ({@code BaseMetaTileEntity.java:2123-2126}), which answers with the node of the host's
     * proxy, so the action source names the block in the grid, exactly like {@link #pe$source()} does for the item path.
     * {@code IActionHost} extends {@code IGridHost}, whose node and cable methods are forwarded the same way.</p>
     */
    private IGregTechTileEntity pe$tileView(final MetaTileEntity port) {
        // TEMP-DIAG (W3a bisect): the interface array is the one thing wave 3 changed in this method. With the switch on the
        // view is back to the pre-wave-3 shape (IGregTechTileEntity only), and the second class literal below is never
        // executed, so AE2's IActionHost is not resolved through this path. Remove the switch and the array becomes a
        // constant again.
        final Class<?>[] interfaces;
        if (GTHatchConfig.diagOmitActionHost()) {
            PEDiagnostics.mark("diagOmitActionHost=true: port tile view without IActionHost");
            interfaces = new Class<?>[] { IGregTechTileEntity.class };
        } else {
            interfaces = new Class<?>[] { IGregTechTileEntity.class, IActionHost.class };
        }
        return (IGregTechTileEntity) Proxy.newProxyInstance(
            IGregTechTileEntity.class.getClassLoader(),
            interfaces,
            (view, method, args) -> {
                if (method.getDeclaringClass() == Object.class) {
                    final String name = method.getName();
                    if ("equals".equals(name)) return view == args[0];
                    if ("hashCode".equals(name)) return System.identityHashCode(view);
                    return "ProjectE hatch port " + port.getMetaName();
                }
                if ("getMetaTileEntity".equals(method.getName())) return port;
                if ("setMetaTileEntity".equals(method.getName())) return null;
                // The view *is* the port, so the port's inventory surface is the view's too. GregTech reads a hatch's slots
                // through the base tile - getStoredInputsForColor walks
                // tileEntity.getSizeInventory()/getStackInSlot(i) (MTEMultiBlockBase.java:1787-1797) - so without this
                // branch that read would land on the main tile's own 16 slots instead of the port's 2482 or 7282.
                if (port instanceof IInventory) {
                    final Object routed = pe$inventoryCall((IInventory) port, method.getName(), args);
                    if (routed != PE$NOT_INVENTORY) return routed;
                }
                final IGregTechTileEntity real = MTEHatchProjectEBase.this.getBaseMetaTileEntity();
                if (real == null) {
                    if ("isDead".equals(method.getName())) return Boolean.TRUE;
                    throw new IllegalStateException("ProjectE hatch port is not attached to a tile");
                }
                try {
                    return method.invoke(real, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            });
    }

    /** Marker for "this method name is not part of the inventory surface", so a {@code null} answer stays meaningful. */
    private static final Object PE$NOT_INVENTORY = new Object();

    /**
     * Answers one inventory call against the port on behalf of {@link #pe$tileView}. Only the read/write surface of
     * {@link IInventory} is routed; everything else - coordinates, world, markDirty, side rules - still comes from the real
     * base tile, because that is where the block lives. The proxy sees MCP names in development and SRG names in a
     * shipped Forge instance. Reobfuscation remaps the calls on the port but leaves these string comparisons alone.
     */
    private static Object pe$inventoryCall(IInventory port, String method, Object[] args) {
        switch (method) {
            case "getSizeInventory", "func_70302_i_":
                return port.getSizeInventory();
            case "getInventoryStackLimit", "func_70297_j_":
                return port.getInventoryStackLimit();
            case "getInventoryName", "func_145825_b":
                return port.getInventoryName();
            case "hasCustomInventoryName", "func_145818_k_":
                return port.hasCustomInventoryName();
            case "getStackInSlot", "func_70301_a":
                if (args == null || args.length != 1) return PE$NOT_INVENTORY;
                return port.getStackInSlot((Integer) args[0]);
            case "setInventorySlotContents", "func_70299_a":
                if (args == null || args.length != 2) return PE$NOT_INVENTORY;
                port.setInventorySlotContents((Integer) args[0], (ItemStack) args[1]);
                return null;
            case "isItemValidForSlot", "func_94041_b":
                if (args == null || args.length != 2) return PE$NOT_INVENTORY;
                return port.isItemValidForSlot((Integer) args[0], (ItemStack) args[1]);
            default:
                return PE$NOT_INVENTORY;
        }
    }

    // ---------------------------------------------------------------- AE2

    @Override
    public AENetworkProxy getProxy() {
        if (pe$proxy == null) {
            final IGregTechTileEntity base = getBaseMetaTileEntity();
            if (base != null) {
                // The first argument is the object AE2 treats as this node's grid host, and role 1 needs that object to be
                // *this* tile: AE2 hands the node's machine to ICraftingProvider (CraftingGridCache.addNode, :167-197) and
                // to IInterfaceViewable (ContainerInterfaceTerminal.java:271-276), so the base tile entity - which knows
                // neither - would hide the pattern bus completely. GregTech's own crafting input does the same
                // (MTEHatchCraftingInputME.java:601); its ME output bus passes the base tile
                // (MTEHatchOutputBusME.java:249) because that role never has to be a grid host. The ME item output path of
                // this class only uses proxy.getStorage()/isActive(), which do not depend on that identity.
                pe$proxy = new AENetworkProxy(this, "proxy", getStackForm(1), true);
                pe$proxy.setFlags(GridFlags.REQUIRE_CHANNEL);
                pe$updateValidSides();
                if (base.getWorld() != null) {
                    pe$proxy.setOwner(base.getWorld().getPlayerEntityByName(base.getOwnerName()));
                }
            }
        }
        if (GTHatchConfig.diagForensic()) pe$debugProxy("getProxy", pe$proxy, pe$proxy != null && pe$proxy.isActive());
        return pe$proxy;
    }

    /**
     * Whether this block wants a <b>live ME node</b> right now; all roles share it, and the industrial transmutation
     * table wants one without any role. The fluid output (role 5) is an ME hatch like the item output, so it is a
     * network role too: without its bit here the cable would answer {@link AECableType#NONE} and the hatch would never
     * see a grid.
     *
     * <p><b>Industrial mode answers {@code true} even though every role answers {@code false}.</b> The two questions
     * are not the same one: this method says "the node must exist so something may join it", and a role says "this row
     * does work". A table on top of the hatch needs a node precisely because the wireless accessor
     * ({@code TileRemoteAccess}) attaches node to node with {@code createGridConnection} - with no node there is
     * nothing to attach to, no storage to deliver into and no {@link #isActive()} to become true once bound. The cable
     * question is answered separately and with the opposite answer, in {@link #getCableConnectionType} and
     * {@link #pe$updateValidSides}: 输出是本块自己的职能，节点必须活着；而组成结构的这一档只允许无线接入器接网，
     * 所以线缆一律拒绝。</p>
     */
    public final boolean pe$usesNetwork() {
        // 工业态：输出是方块自己的职能，节点必须活着；这一句只管"节点在不在"，线缆由 getCableConnectionType 与
        // pe$updateValidSides 拒绝（两个答案在工业态正好相反，所以不能焊在一起）。
        if (pe$industrialMode()) return true;
        return pe$roleEnabled(HatchRole.ME_OUTPUT_BUS) || pe$roleEnabled(HatchRole.PATTERN_INPUT)
            || pe$roleEnabled(HatchRole.ME_OUTPUT_HATCH)
            // Role 3 is a network role in the strongest sense: its whole stock comes from the grid, and without a cable
            // the block would answer AECableType.NONE and never see one.
            || pe$roleEnabled(HatchRole.DUAL_INPUT_ME);
    }

    @Override
    public boolean isActive() {
        if (!pe$usesNetwork()) return false;
        final AENetworkProxy proxy = getProxy();
        final boolean active = proxy != null && proxy.isActive();
        if (GTHatchConfig.diagForensic()) pe$debugProxy("isActive", proxy, active);
        return active;
    }

    @Override
    public boolean isPowered() {
        final AENetworkProxy proxy = getProxy();
        return proxy != null && proxy.isPowered();
    }

    @Override
    public void gridChanged() {}

    @Override
    public void securityBreak() {}

    /**
     * Every real face answers a cable, as long as this block needs the grid at all - the industrial table being the one
     * mode that wants the node and refuses the cable.
     *
     * <p><b>The widening is deliberate.</b> GT's own ME hatch answers {@link AECableType#SMART} on
     * {@code isOutputFacing(side)} only and {@code NONE} on the other five ({@code MTEHatchOutputME.getCableConnectionType},
     * :331-334), and it widens to every face only while its {@code additionalConnection} flag is set
     * ({@code updateValidGridProxySides}, :336-342: {@code EnumSet.complementOf(EnumSet.of(ForgeDirection.UNKNOWN))},
     * otherwise the front face alone). A one-role hatch can live with that switch. This block cannot: it is several
     * hatch roles in one block and the player decides where the cable goes, and a grid side that answers {@code NONE}
     * forms no connection at all - so a cable run round the back yields no channel for role 1's pattern bus or role 5's
     * fluid output, and AE2 reports the block as "missing channel" for ever. The flag GT turns on per hatch is therefore
     * always on here, and {@link #pe$updateValidSides()} applies the matching six-face valid set. What stays as narrow
     * as GT's is the gate above: a block whose network roles are all off still answers {@code NONE} and never joins a
     * grid by accident.</p>
     *
     * <p><b>Industrial mode is the one exception, and it is answered before everything else.</b> A hatch under a
     * transmutation table is the host of the industrial table, which must reach the grid <em>only</em> through this
     * mod's wireless accessor ({@code TileRemoteAccess}: {@code createGridConnection}, node to node, no cable). So the
     * node stays alive ({@link #pe$usesNetwork()} answers {@code true}) while this method answers {@code NONE} on every
     * face. 输出是方块自己的职能，节点必须活着；而组成结构的这一档只允许无线接入器接网，所以线缆一律拒绝。</p>
     *
     * <p><b>Why a valid-side change is needed as well.</b> In AE2 rv3 the edge itself is created by
     * {@code GridNode.FindConnections} and admitted by {@code GridNode.canConnect}, which asks each node's
     * {@code isValidDirection} - a bitmask rebuilt from {@code IGridBlock.getConnectableSides()}
     * ({@code AENetworkProxy.getConnectableSides} returns {@code validSides} verbatim). {@code getCableConnectionType}
     * is what the cable model and this mod's own cable geometry read, not what the edge is decided by, so refusing the
     * type alone would still let a cable in. {@link #pe$updateValidSides()} therefore empties the valid set in the same
     * mode, and the wireless edge is untouched because {@code createGridConnection} never asks about sides.</p>
     *
     * <p>{@link #isActive()} is <em>not</em> relaxed to match: it keeps AE2's meaning, "the node is on a grid and holds
     * a channel" ({@code AENetworkProxy.isActive()}, reached through {@code IGridNode.isActive()} with
     * {@link GridFlags#REQUIRE_CHANNEL} set in {@link #getProxy()}), so the connection above is what makes it true and
     * nothing here fakes it.</p>
     */
    @Override
    public AECableType getCableConnectionType(ForgeDirection forgeDirection) {
        // 工业态第一判据，先于一切：组成结构的这一档只允许无线接入器接网（TileRemoteAccess 直接连节点），
        // 所以任何一面都不给线缆类型——本模组自己的线缆几何、AE2 的线缆外观与 bookkeeping 全在这里读到"没有设备"。
        if (pe$industrialMode()) return AECableType.NONE;
        // Every ME role of this block needs the cable: without it there is no grid, no network to borrow not-consumed
        // inputs from, no pattern bus in AE2, and nowhere to put the fluid of the output hatch.
        if (!pe$usesNetwork()) return AECableType.NONE;
        // UNKNOWN is the "no face" value AE2 uses for bookkeeping questions; no cable can sit there.
        if (forgeDirection == null || forgeDirection == ForgeDirection.UNKNOWN) return AECableType.NONE;
        return AECableType.SMART;
    }

    /**
     * The six real faces are valid connection sides, always - the same set GT reaches with {@code additionalConnection}
     * on ({@code MTEHatchOutputME.updateValidGridProxySides}, :336-342). No front facing is consulted: with several roles
     * in one block there is no single face that owns the cable. The proxy is asked only when it exists, so this is safe
     * from the constructor path of {@link #getProxy()}, which is where it is first called.
     *
     * <p><b>Industrial mode: no face at all.</b> This is the set AE2 really builds cable edges from
     * ({@code GridNode.canConnect} -> {@code isValidDirection} -> {@code getConnectableSides}), so an empty set is the
     * one answer that makes "no cable of any type can attach on any face" true. The wireless accessor is unaffected:
     * {@code createGridConnection} attaches the two nodes directly and never asks either side about faces.</p>
     */
    private void pe$updateValidSides() {
        if (pe$proxy == null) return;
        // 工业态：六个面一个都不申报。输出是方块自己的职能，节点必须活着；而组成结构的这一档只允许无线接入器接网，
        // 所以线缆一律拒绝——AE2 的线缆边正是按这一份 getConnectableSides 判的（不是按 getCableConnectionType）。
        // 非工业态照旧六面全开，与 GT additionalConnection 的那一套一致。
        pe$proxy.setValidSides(
            pe$industrialMode() ? EnumSet.noneOf(ForgeDirection.class)
                : EnumSet.complementOf(EnumSet.of(ForgeDirection.UNKNOWN)));
    }

    @Override
    public void onFacingChange() {
        pe$updateValidSides();
    }

    @Override
    public void onFirstTick(IGregTechTileEntity aBaseMetaTileEntity) {
        super.onFirstTick(aBaseMetaTileEntity);
        final AENetworkProxy proxy = getProxy();
        if (proxy != null) proxy.onReady();
    }

    // ---------------------------------------------------------------- item output

    /** 包内可见而不是 private：工业转化桌的产物注入（{@code PeIndustrialOutputs}）拿的就是这一份动作来源。 */
    BaseActionSource pe$source() {
        if (pe$source == null) {
            final IGregTechTileEntity base = getBaseMetaTileEntity();
            if (base instanceof IActionHost) pe$source = new MachineSource((IActionHost) base);
        }
        return pe$source;
    }

    /**
     * The same source, for a port that has to name this block in an AE2 request - role 3's extracts and inserts are made
     * on the block's behalf and must be attributed to it, exactly like the item output cache's inserts above
     * ({@code MTEHatchInputBusME.getRequestSource} :551-554 does the same for GT's own stocking bus).
     *
     * @return {@code null} while the block has no real base tile to name, which every caller treats as "no network work"
     */
    public final BaseActionSource pe$actionSource() {
        return pe$source();
    }

    private IItemList<IAEItemStack> pe$cache() {
        if (pe$itemCache == null) {
            pe$itemCache = AEApi.instance()
                .storage()
                .createItemList();
        }
        return pe$itemCache;
    }

    /**
     * Take what the host machine offers, straight into the network. Mirrors GT's ME output bus
     * ({@code MTEHatchOutputBusME#storePartial}), including "accept the whole stack and let the flush deal with it", so
     * a recipe that outputs more than the network can take in one tick is not cut in half. Switched off (or never
     * enabled): nothing is accepted, the host keeps the item and simply has no output.
     *
     * <p>An offline node ({@code !isActive()}: not on a grid, or no channel yet) does <em>not</em> refuse the stack -
     * it is buffered exactly like an online one, and {@link #flushCache()} - retried from {@link #onPostTick} - drains
     * the buffer once the grid is back. Whether a stack is taken is decided by the role switch alone, never by the
     * network state, so a cable that is still being laid cannot stall the host machine's recipe with "no output space".
     * {@link #flushCache()} keeps its own {@code proxy == null || !isActive()} early return on purpose: "do not force
     * items into a grid that is not there" and "accept the product" are two separate questions.</p>
     */
    @Override
    public boolean storePartial(ItemStack stack, boolean simulate) {
        if (!GTHatchConfig.diagForensic()) return pe$storePartial(stack, simulate);
        // Read-only, and read before the store runs: stackText has to be taken while the stack still has its size (a
        // successful store zeroes it). These answers are what separates "GT never asked", "GT asked but the output role
        // is off", "GT asked and the cache is full", "GT asked and it was taken" and "GT asked, role 4 is off and
        // role 64's cache took it" - the five cases the "no output space" report mixes up.
        final String stackText = pe$stackText(stack);
        final boolean roleEnabled = pe$roleEnabled(HatchRole.ME_OUTPUT_BUS);
        final boolean wireless = pe$roleEnabled(HatchRole.WIRELESS_SEND_BUS);
        final boolean active = isActive();
        final int cacheEntry = pe$cache()
            .size();
        final boolean result = pe$storePartial(stack, simulate);
        pe$debugOut(
            "store|" + roleEnabled + "|" + active + "|" + (cacheEntry >= PE_MAX_CACHED_STACKS) + "|" + result,
            "[PEOut] storePartial simulate=" + simulate + " stack=" + stackText + " roleEnabled=" + roleEnabled
                + " wireless=" + wireless + " active=" + active + " cacheEntry=" + cacheEntry + " result="
                + result);
        return result;
    }

    /** The item output's actual body; {@link #storePartial} only wraps it while {@code outputDebug} is on. */
    /** Every chamber retains exact output quantities above one long per type. */
    public final boolean pe$unboundedOutput() {
        return true;
    }

    /** Bulk completion path: one lookup per product, independent of its quantity. */
    private PeBatchOutputs pe$recovery = new PeBatchOutputs();
    public final void pe$recoverBigItem(ItemStack item, long amount) {
        pe$recovery.add(item, BigInteger.valueOf(amount)); markDirty();
    }
    public final void pe$recoverBigFluid(net.minecraftforge.fluids.FluidStack fluid, long amount) {
        pe$recovery.add(fluid, BigInteger.valueOf(amount)); markDirty();
    }

    /**
     * <b>One exact deposit, in one entry, without a single {@code long} chunk.</b> The whole amount lands here as the
     * entry's visible {@code long} plus the remainder beside it in {@link #pe$overflow}, and {@link #pe$insertOne} offers
     * both together as one exact {@code injectItems} call - so a batch of {@code 3.95e24} is one injection, not
     * {@code 3.95e24 / Long.MAX_VALUE} of them.
     *
     * <p><b>The remainder is the network's answer, never this method's arithmetic.</b> Whatever a disk cannot take comes
     * back from {@code injectItems} as an exact stack ({@code MatterCellInventory.injectItems}
     * :35-50 returns {@code offered - accepted}), and {@link #pe$insertOne} writes that back here. This method therefore
     * does not decide how much was accepted: it only states the amount.</p>
     */
    public final boolean pe$storeBulk(ItemStack template, BigInteger amount) {
        if (amount == null || amount.signum() <= 0 || template == null) return false;
        if (!pe$unboundedOutput() && amount.compareTo(PE_LONG_MAX) > 0) return false;
        // 工业转化桌也走这一道门：这里的 "output" 不是本块 60 余行角色中的一行，而是它自己的职能（样板宿主 + ME 桥）。
        // 「失去全部原有职能」不等于「不能产出」——样板推入的产物正是它仅剩的那件事。pe$roleEnabled 本身一个字都没动：
        // 工业态下每一个角色照旧答"不"，只有这条"本块自己的产出"另开一道门。
        if (!pe$roleEnabled(HatchRole.ME_OUTPUT_BUS) && !pe$industrialMode()) return false;
        final IAEItemStack probe = AEApi.instance().storage().createItemStack(template);
        if (probe == null) return false;
        final IAEItemStack live = pe$cache().findPrecise(probe);
        if (live == null) {
            // A fresh entry keeps one whole batch in the list: the visible part is what AE2's own long reads, the rest
            // travels beside it. Stored through the list's insert path, so the key the remainder is filed under is the
            // record the list actually holds.
            final BigInteger visible = amount.min(PE_LONG_MAX);
            moze_intel.projecte.integration.ae2.ExactAmounts.set(probe, visible);
            pe$cache().add(probe);
            final IAEItemStack stored = pe$cache().findPrecise(probe);
            final BigInteger rest = amount.subtract(visible);
            if (stored != null && rest.signum() > 0) pe$overflow().merge(stored, rest, BigInteger::add);
        } else {
            pe$absorb(live, amount);
        }
        markDirty();
        return true;
    }

    /**
     * <b>Rows 27 and 28 applied to a whole amount, exactly: the amplified counterpart of
     * {@link #pe$storeBulk(ItemStack, BigInteger)}.</b> {@link #pe$spectralAmount(ItemStack, int)} applies that same rule
     * but has to answer one stack, so an amount that rounds wider than an {@code int} comes back as
     * {@link Integer#MAX_VALUE} plus a diagnostic. A caller that owes a whole second of combs cannot be served by that
     * boundary: {@code 1e9} at an exponent of 1.25 rounds to {@code 177827941004}, and the stack-shaped answer is short
     * by a factor of 82 - so this method carries the same rule and hands the exact {@code BigInteger} straight to the bulk
     * path, which exists precisely to move amounts above a {@code long}.
     *
     * <p><b>The rule is the one arbitration, not a second copy of it.</b> It comes from
     * {@link PeCelestialModules#spectralRule(boolean, int, int, boolean)}, asked with this block's own two role switches,
     * its exponent and its order - the identical call {@code pe$spectralAmount} makes, so a panel change or a reload
     * reaches both or neither. No rule means no amplification, which is also what {@code pe$spectralAmount} answers while
     * neither row is on.</p>
     *
     * <p><b>Delivery belongs to the bulk path.</b> {@link #pe$storeBulk(ItemStack, BigInteger)} is tried first: it owns
     * the {@code ME_OUTPUT_BUS} role gate and the unbounded-output rule, and neither is repeated here. When it answers
     * {@code false} (the output role is off, or AE2 cannot name the stack) the same amount is filed through
     * {@link #pe$recoverBigItem(ItemStack, long)}, so it is either in the network's cache or owed by this block - never
     * merely dropped. That ledger's entry point is a {@code long}, so an exact amount wider than one is filed saturated,
     * the way {@code pe$absorb}'s split already does; filing the unamplified amount instead would hand the amplification
     * back on exactly the path that refused it.</p>
     *
     * @param template the product to store, read for its type and never modified
     * @param amount   the whole amount in that product's units: one second's worth, or any other batch
     * @return whether the amount is committed or owed; {@code false} only for a null template or a non-positive amount,
     *         neither of which names anything to store
     */
    public final boolean pe$storeAmplified(ItemStack template, long amount) {
        if (template == null || amount <= 0L) return false;
        final PeSpectralRule rule = PeCelestialModules.spectralRule(
            pe$roleEnabled(HatchRole.SPECTRAL_DECOMPOSITION), pe$spectralExponent(), pe$spectralOrder(),
            pe$roleEnabled(HatchRole.ATOM_SPECTRAL));
        final BigInteger base = BigInteger.valueOf(amount);
        final BigInteger exact = rule == null ? base : PeSpectralOutputs.amplifiedExact(base, rule);
        if (pe$storeBulk(template, exact)) return true;
        pe$recoverBigItem(template, exact.compareTo(PE_LONG_MAX) > 0 ? Long.MAX_VALUE : exact.longValue());
        return true;
    }

    /**
     * Adds an exact amount to one cache entry, keeping the part above a {@code long} beside it instead of wrapping or
     * splitting it into further deposits.
     *
     * <p>The visible field always keeps at least one item whenever a remainder exists, because AE2 drops a
     * non-meaningful entry (size 0, not craftable) on the next walk of the list - and it would drop the remainder filed
     * under that entry with it.</p>
     */
    private void pe$absorb(IAEItemStack entry, BigInteger amount) {
        final BigInteger total = BigInteger.valueOf(entry.getStackSize())
            .add(pe$overflowOf(entry))
            .add(amount);
        final BigInteger visible = total.min(PE_LONG_MAX);
        entry.setStackSize(visible.longValue());
        final BigInteger excess = total.subtract(visible);
        if (excess.signum() > 0) pe$overflow().put(entry, excess);
        else if (pe$overflow != null) pe$overflow.remove(entry);
    }

    public final boolean pe$storeBulk(ItemStack template, long amount) {
        // 按数量的大宗回收只属于 ME 行：角色 64 的端口只会 stackPartial 那一问（MTEHatchOutputBus.java:187-219 逐格填
        // mInventory，每格最多 getInventoryStackLimit()），amount 在这里没有落点。拆成若干次 storePartial 会把最多
        // 121*64 件放进去，然后要么答 true（对剩下的量撒谎），要么在已经写了一部分之后答 false（调用方按「一件没进」
        // 再记一次账，就成了双份）；拿 amount 造一个宽度超过一叠的副本更糟，mInventory 存的是 int。所以答案是 false，
        // 而每个调用方本来就把它读作「这一条没交出去」：pe$storeAmplified 转 pe$recoverBigItem 记账（:8667 每 20 tick
        // 重试、:9701 随 NBT 存盘），和谐模块则让 GT 自己那条网络路继续跑。角色 4 一开就照旧排空。
        if (!pe$roleEnabled(HatchRole.ME_OUTPUT_BUS)
            || template == null || amount <= 0) return false;
        final IAEItemStack probe = AEApi.instance().storage().createItemStack(template);
        if (probe == null) return false;
        final IAEItemStack live = pe$cache().findPrecise(probe);
        if (!pe$unboundedOutput() && live != null && pe$fits(live.getStackSize(), amount) < amount) return false;
        if (live == null) pe$cache().add(probe.setStackSize(amount));
        else pe$absorb(live, amount);
        markDirty();
        return true;
    }

    private boolean pe$storePartial(ItemStack stack, boolean simulate) {
        if (stack == null || stack.stackSize <= 0) return false;
        // 组网开启：产物写进同频私有池，命中后<b>不</b>再走下面这两条老路（本块的 mInventory / 角色 64 的无线兜底）。
        // 组网关闭时这一句恒假，后面的字节与改动前逐字相同；池拒绝（没有池）时也照旧落到老路，绝不吞掉产物。
        if (pe$nyarActive() && pe$nyarStoreItem(stack, simulate)) return true;
        // Role 4 off is no longer "stores nothing": the dark matter hatch's item entry point is role 64's port,
        // and the answer has to come from the same place the phantom-slot mixin reads (see
        // pe$storePartialIntoWirelessBus).
        if (!pe$roleEnabled(HatchRole.ME_OUTPUT_BUS)) return pe$storePartialIntoWirelessBus(stack, simulate);
        final IAEItemStack probe = AEApi.instance().storage().createItemStack(stack);
        if (probe == null) return false;
        IAEItemStack entry = pe$cache().findPrecise(probe);
        if (entry == null && pe$cache().size() >= PE_MAX_CACHED_STACKS) {
            if (!simulate) flushCache();
            if (pe$cache().size() >= PE_MAX_CACHED_STACKS) return false;
            entry = pe$cache().findPrecise(probe);
        }
        if (!pe$unboundedOutput() && entry != null && pe$fits(entry.getStackSize(), stack.stackSize) < stack.stackSize) {
            return false;
        }
        if (simulate) return true;
        // One hash lookup on the path that matters (the type is already in the cache): the amount then goes through
        // pe$absorb, because IItemList#add would merge it with incStackSize instead (ItemList.java:38-43,
        // AEStack.java:116-118), which wraps silently at Long.MAX_VALUE. A type the cache does not hold yet takes
        // ItemList's own insert path (:45-47, one copy of the probe) and needs no absorb at all: a fresh entry is
        // empty and one ItemStack's size is an int, so the first amount always fits a long. Returns true only when the
        // amount is really in the cache, so a refusal leaves the item with the host machine untouched.
        if (entry == null) {
            pe$cache().add(probe);
        } else {
            pe$absorb(entry, stack.stackSize);
        }
        stack.stackSize = 0;
        markDirty();
        return true;
    }

    /**
     * <b>Role 64's cache is this block's second item entry point, and on the dark matter hatch it is the only one.</b>
     * That block carries {@code WIRELESS_SEND_BUS} (121 slots of {@link MTEHatchWirelessSendPort}'s own
     * {@code mInventory}) and carries no {@code ME_OUTPUT_BUS}, so the gate above answers {@code false} for every stack
     * GregTech offers, and GregTech's own accounting then reads the machine as having no item output space at all:
     * {@code getItemOutputSlots} counts this block's slots, {@code VoidProtectionHelper#isItemFull} turns that into
     * "item output full" and {@code ParallelHelper} refuses to start the recipe. The cache is real, so the answer has to
     * be real too.
     *
     * <p><b>One cache, never two.</b> The stack is handed to the port through the <em>same</em> call GregTech makes on it
     * directly ({@code MTEHatchOutputBus#storePartial}, reached from {@code MTEMultiBlockBase.dumpItem} :1639-1650), and
     * {@code dumpItem} returns at the first bus that answers {@code true} - so whether GregTech asks this block or its
     * port first, exactly one of them writes and both write the one {@code mInventory}. Nothing is stored twice.</p>
     *
     * <p><b>Read off the field, never through {@link #pe$wirelessSendPort()}.</b> The lazy getter would allocate a
     * 121-slot inventory from inside GregTech's own output dump, on a call that may only be a simulation; the port is
     * built by {@link #pe$ensurePorts} as soon as the role is registered, which is before any recipe can produce. A
     * block without the role ({@link #pe$wirelessSendSlots()} answers {@code 0}) never builds a port and keeps answering
     * {@code false}, which is what it answered before this method existed.</p>
     *
     * @param stack    the stack the host machine offered: read for its type, emptied when it was accepted
     * @param simulate {@code true} only asks whether it would fit, and leaves {@code stack} alone
     * @return whether the whole stack is in role 64's cache
     */
    private boolean pe$storePartialIntoWirelessBus(ItemStack stack, boolean simulate) {
        // The other half of the phantom-slot mixin's judgement (PeGtPhantomOutputSlotMixin#pe$phantom): the port only
        // accepts while the role is on, so "this block takes items" stays one question asked in two places.
        if (!pe$roleEnabled(HatchRole.WIRELESS_SEND_BUS)) return false;
        final MetaTileEntity port = pe$wirelessSendPort;
        if (!(port instanceof MTEHatchWirelessSendPort)) return false;
        // GT's storePartial shrinks the stack it is handed even in simulate mode (MTEHatchOutputBus.java:215 sits outside
        // its own !simulate guard), while this block's own path promises the opposite. The probe keeps that promise and
        // still takes the answer from GT's own slot arithmetic.
        final boolean accepted = ((MTEHatchWirelessSendPort) port).storePartial(simulate ? stack.copy() : stack,
            simulate);
        if (!simulate) markDirty();
        return accepted;
    }

    /**
     * Adds one stack's amount to one cache entry, splitting at {@link Long#MAX_VALUE} rather than wrapping it.
     *
     * <p><b>Why a split and not a bigger field.</b> AE2's whole storage path is {@code long}: {@code getStackSize()},
     * {@code injectItems}, {@code Platform.poweredInsert}'s arithmetic. There is no way to hand one amount above
     * {@code Long.MAX_VALUE} to an insert, but there is also no need to: {@code Long.MAX_VALUE} per insert, repeated,
     * expresses any total, so the part that does not fit stays here exactly (a {@code BigInteger}, in
     * {@link #pe$overflow}) and is drained by later flushes. Nothing is rounded, saturated or dropped on this path.</p>
     *
     * @param entry  the live list entry of that type, whose {@code long} is filled first
     * @param amount a positive stack size; {@code ItemStack.stackSize} is an {@code int}, so it always fits a
     *               {@code long} on arrival
     */
    private void pe$absorb(IAEItemStack entry, long amount) {
        final long size = entry.getStackSize();
        final long fits = pe$fits(size, amount);
        if (fits > 0L) entry.setStackSize(size + fits);
        final long excess = amount - fits;
        if (excess > 0L) pe$overflow().merge(entry, BigInteger.valueOf(excess), BigInteger::add);
    }

    /**
     * How much of {@code amount} fits on top of {@code current} inside one {@code long}; the caller keeps the rest
     * exactly.
     *
     * <p>The only arithmetic on the "more than a long" path, and therefore the only place that could truncate: it
     * never returns more than the room left, so {@code current + fits} cannot wrap, and it returns the whole amount
     * whenever it fits, so the common case allocates nothing above the long. Static and package-private so the split
     * can be driven without a tile, a grid or a {@code storePartial} call (a live grid is what the flush above it
     * would need) - see the proof harness in the report.</p>
     */
    static long pe$fits(long current, long amount) {
        return PeHatchArithmetic.fits(current, amount);
    }

    /** The exact per-type remainder map; created on first use, so a cache that never passes a long never allocates it. */
    private Map<IAEItemStack, BigInteger> pe$overflow() {
        if (pe$overflow == null) pe$overflow = new HashMap<>();
        return pe$overflow;
    }

    /** The amount one type holds above its entry's {@code long}; {@link BigInteger#ZERO} when it holds none. */
    private BigInteger pe$overflowOf(IAEItemStack entry) {
        if (pe$overflow == null || pe$overflow.isEmpty()) return BigInteger.ZERO;
        final BigInteger over = pe$overflow.get(entry);
        return over == null ? BigInteger.ZERO : over;
    }

    /**
     * Moves a type's exact remainder into its entry, so the next insert can offer it to AE2 together with what the entry
     * already shows.
     *
     * <p><b>No longer a conveyor of whole longs.</b> It used to be the only way an amount above a {@code long} reached
     * AE2 - one {@code long} per insert - which is what made a huge batch take one flush per {@code Long.MAX_VALUE}. An
     * insert carries the exact amount now ({@link #pe$insertOne}), so this method's remaining job is the invariant below:
     * it is the repair for an entry that was drained to zero while a remainder is still filed under it.</p>
     *
     * <p>Its only caller is {@link #pe$flushCache}, and it is what enforces the invariant that an
     * entry of size 0 never has a remainder behind it: AE2's list drops a non-meaningful entry (size 0, not craftable)
     * on the next iteration ({@code MeaningfulItemIterator.java:28-41}, {@code AEStack#isMeaningful} :111-113), so a
     * zeroed entry with a non-empty remainder would be deleted - with the remainder - by the very iteration that reads
     * past it.</p>
     *
     * @return what the entry now holds: 0 when there was nothing above the long
     */
    private long pe$refillFromOverflow(IAEItemStack entry) {
        final BigInteger over = pe$overflowOf(entry);
        if (over.signum() <= 0) return 0L;
        final long chunk = over.compareTo(PE_LONG_MAX) > 0 ? Long.MAX_VALUE : over.longValue();
        final BigInteger rest = over.subtract(BigInteger.valueOf(chunk));
        if (rest.signum() <= 0) pe$overflow.remove(entry);
        else pe$overflow.put(entry, rest);
        entry.setStackSize(chunk);
        return chunk;
    }

    /** An ME bus never pushes into adjacent inventories; the network is the destination. */
    @Override
    public boolean pushOutputInventory() {
        return false;
    }

    // -------------------------------- the three answers GregTech reads when it decides "no item output space"

    /**
     * <b>Why these three methods are instrumented, and why the verdict is never a question to this class.</b>
     *
     * <p>"Not enough item output space" is {@code CheckRecipeResultRegistry.ITEM_OUTPUT_FULL}
     * ({@code CheckRecipeResultRegistry.java:60}, lang key {@code GT5U.gui.text.item_output_full}, en_US.lang:1402). It is
     * assigned in the generic multiblock path at {@code ParallelHelper.java:463-465}, from
     * {@code VoidProtectionHelper#isItemFull()}, and that helper never asks a bus to store anything: it counts the room
     * that is <em>already</em> visible in the buses' inventories. The whole chain is</p>
     * <ol>
     * <li>{@code ParallelHelper.determineParallel()} :460-466 - {@code setMaxParallel(maxParallel).build()}, then
     * {@code isItemFull()} decides the result. This runs during the recipe check, before a single item is produced.</li>
     * <li>{@code VoidProtectionHelper.determineParallel()} :173-179 - skipped only when
     * {@code machine.canDumpItemToME()} answers true; otherwise {@code maxParallel = min(calculateMaxItemParallels(),
     * maxParallel)} and {@code maxParallel <= 0} sets {@code isItemFull}. {@code maxParallel} cannot arrive as 0
     * ({@code MTEMultiBlockBase.getTrueParallel()} :2789-2795 is at least 1 and
     * {@code OverclockCalculator#calculateMultiplierUnderOneTick} :415-502 returns {@code 1.0} or
     * {@code Math.ceil(...) >= 1}), so the verdict means exactly "the slot list had no room".</li>
     * <li>{@code VoidProtectionHelper.calculateMaxItemParallels()} :282-372 - {@code
     * machine.getItemOutputSlots(itemOutputs)}; a {@code null} entry is free room (:311-313), an entry of
     * {@code stackSize == 65} is one whole stack of infinite room (:314-323).</li>
     * <li>{@code MTEMultiBlockBase.getItemOutputSlots} :2664-2696 - {@code validMTEList(mOutputBusses)}, and for a bus
     * that is <em>not</em> an {@code MTEHatchOutputBusME}: {@code tBus.getBaseMetaTileEntity().getSizeInventory()} slots,
     * each read as {@code tBus.getStackInSlot(i)}. The infinite branch (:2685-2693) and
     * {@code canDumpItemToME()} (:2743-2756) are both closed to a plain {@code MTEHatchOutputBus} subclass by
     * {@code instanceof MTEHatchOutputBusME}, which this block is not.</li>
     * </ol>
     *
     * <p>So the three overrides below are the entire input of that arithmetic: how many slots GregTech thinks this
     * block has ({@link #getSizeInventory()}), what it finds in each of them ({@link #getStackInSlot(int)}) and whether
     * the block survives the list filter at all ({@link #isValid()}). None of them changes an answer while
     * {@code GTHatchConfig.diagForensic()} is off - one boolean read, then the parent's value. {@link #isValid()}
     * deserves the emphasis: {@code GTUtility.filterValidMTEs} (:4047-4050) and {@code GTUtility.validMTEList}
     * (:4055-4058, and {@code ValidMTEList}'s iterator calls {@code iterator.remove()}) do not skip an invalid hatch,
     * they <b>delete it from {@code mOutputBusses}</b>, so one false answer here is not a missed read but a permanent
     * one - and the {@code [PEOut] attach} line's {@code addedToOutputBusses=true} is a snapshot taken inside
     * {@code HatchRoles.pe$attach}, i.e. before any such deletion.</p>
     */
    @Override
    public boolean isValid() {
        final boolean valid = super.isValid();
        if (!GTHatchConfig.diagForensic()) return valid;
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        // Every term of MetaTileEntity.isValid() (:161-164) spelled out: a false answer names which term produced it.
        final boolean basePresent = base != null;
        final boolean metaIsSelf = basePresent && base.getMetaTileEntity() == this;
        final boolean dead = basePresent && base.isDead();
        pe$debugOut(
            "valid|" + valid + "|" + basePresent + "|" + metaIsSelf + "|" + dead,
            "[PEOut] valid=" + valid + " base=" + basePresent + " metaIsSelf=" + metaIsSelf + " dead=" + dead
                + " (false here means GregTech drops this block from mOutputBusses)");
        return valid;
    }

    // 角色 15 的标记格曾经在这里覆写 isValidSlot / isItemValidForSlot（B1：标记占着 mInventory 的末格）。
    // PLAN §0.3 第 2 条把标记搬进 PeDimensionMarkerSlot 之后，这两处覆写<b>整体删除</b>：
    //   - GT 看不见那个适配器，所以没有"要挡住的槽"——isValidSlot 恢复父类原答案；
    //   - 准入判定跟着那一格搬进了适配器（PeDimensionMarkerSlot#isItemValidForSlot），方块自己的库存面
    //     因此在内容过滤上也回到父类行为，未覆写任何东西的方块逐字节不变。
    // 别把这两个覆写加回来：它们只会在人们以为 mInventory 里还有一格标记时才看起来有用。

    /** {@code MTEMultiBlockBase.getItemOutputSlots} bounds its loop by this number; zero slots is a guaranteed "full". */
    @Override
    public int getSizeInventory() {
        final int size = super.getSizeInventory();
        if (!GTHatchConfig.diagForensic()) return size;
        final boolean locked = isLocked();
        pe$debugOut(
            "invs|" + size + "|" + locked,
            "[PEOut] inventory size=" + size + " limit=" + getInventoryStackLimit() + " locked=" + locked
                + " (a locked bus turns every empty slot into a locked-only slot: GT :2672-2680)");
        return size;
    }

    /**
     * GregTech reads every output slot through this method while it computes the free room of a recipe
     * ({@code MTEMultiBlockBase.getItemOutputSlots} :2670). A line from here is therefore the proof that the machine
     * did reach this block - and its absence, while the machine reports the item output as full, is the proof that the
     * block was filtered out of {@code mOutputBusses} before that.
     */
    @Override
    public ItemStack getStackInSlot(int aIndex) {
        final ItemStack stack = super.getStackInSlot(aIndex);
        if (!GTHatchConfig.diagForensic()) return stack;
        pe$debugOut(
            "slot|" + aIndex + "|" + (stack == null ? "empty" : "item"),
            "[PEOut] slotWalk i=" + aIndex + " size=" + super.getSizeInventory() + " stack=" + pe$stackText(stack));
        return stack;
    }

    // ------------------------------------------------ diagnostics (GTHatchConfig#outputDebug)

    /** How often one distinct answer of the output path is printed before it goes quiet. */
    private static final int PE_OUT_REPEATS = 3;
    /** After that, every this many-th occurrence of the same answer is printed again. */
    private static final int PE_OUT_INTERVAL = 200;
    /**
     * One counter per distinct answer, keyed by the answer itself (never by the stack that was offered), so the table has
     * a handful of entries no matter how long the machine runs. Only touched while {@code outputDebug} is on.
     */
    private static final Map<String, int[]> PE_OUT_SEEN = new HashMap<>();

    /**
     * Prints one output-path line per distinct answer: the first {@value #PE_OUT_REPEATS} occurrences, then every
     * {@value #PE_OUT_INTERVAL}th occurrence of that same answer.
     *
     * <p>Why not once per call: {@link #storePartial} is asked by the host machine on every recipe attempt and
     * {@link #flushCache} runs every twenty ticks, so an unthrottled line would bury the one answer that changed. The
     * cadence keeps a steady path to three lines and a path that keeps answering the same way to one line per two
     * hundred calls, which is what makes "the machine is still asking, and the answer is still the same" visible.</p>
     */
    private static void pe$debugOut(String answer, String line) {
        if (!GTHatchConfig.diagForensic()) return;
        final int seen;
        synchronized (PE_OUT_SEEN) {
            int[] counter = PE_OUT_SEEN.get(answer);
            if (counter == null) {
                counter = new int[1];
                PE_OUT_SEEN.put(answer, counter);
            }
            seen = counter[0]++;
        }
        if (seen < PE_OUT_REPEATS || seen % PE_OUT_INTERVAL == 0) PELogger.logInfo(line);
    }

    /**
     * One line per distinct {@code ready/node/active} answer of the AE2 proxy, from both call sites.
     *
     * <p>This is the "did the wireless accessor really put this node on a grid" answer: a block whose roles look right can
     * still have no proxy ({@code ready=false}), a proxy without a node ({@code ready=true node=false}, i.e. AE2 never
     * built one for it) or a node without a channel ({@code node=true active=false}). {@code getNode()} is the same call
     * AE2 itself makes from {@code IGridHost#getGridNode} on this tile.</p>
     */
    private static void pe$debugProxy(String site, AENetworkProxy proxy, boolean active) {
        final boolean ready = proxy != null;
        final boolean node = ready && proxy.getNode() != null;
        pe$debugOut(
            "proxy|" + site + "|" + ready + "|" + node + "|" + active,
            "[PEOut] proxy ready=" + ready + " node=" + node + " active=" + active);
    }

    /** {@code name xCount} of the stack as it arrived; a placeholder name when the stack cannot describe itself. */
    private static String pe$stackText(ItemStack stack) {
        if (stack == null) return "null";
        try {
            return stack.getDisplayName() + "x" + stack.stackSize;
        } catch (Throwable ignored) {
            return "<unnamed>x" + stack.stackSize;
        }
    }

    private void flushCache() {
        if (!GTHatchConfig.diagForensic()) {
            pe$flushCache();
            return;
        }
        // Read, never decided on: entries is the list depth before the flush, inserted how many types moved at all,
        // drained how many were emptied, kept how many still hold something afterwards.
        final int entries = pe$cache()
            .size();
        final boolean active = isActive();
        final long counts = pe$flushCache();
        final int inserted = (int) (counts >>> 32);
        final int drained = (int) counts;
        // One O(1) read, not a walk: ItemList#size is its own set's size (ItemList.java:174-176, a fastutil
        // ObjectOpenHashSet field), and the flush now removes the entries it drained instead of leaving them at size 0,
        // so the depth after the walk *is* "entries still holding something".
        final int kept = pe$cache().size();
        pe$debugOut(
            "flush|" + active + "|" + (entries == 0) + "|" + (inserted == 0) + "|" + (kept == 0),
            "[PEOut] flush entries=" + entries + " drained=" + drained + " active=" + active + " inserted=" + inserted
                + " kept=" + kept);
    }

    /**
     * The flush itself - budgeted, resumable, and exact above a {@code long}.
     *
     * <p><b>Budget.</b> One call makes at most {@code outputCacheFlushTypes} insert attempts - one per type, plus one
     * more for each whole {@code long} a type still holds above its entry - and spends at most
     * {@code outputCacheFlushMillis} ms ({@code 0} = no budget for either). The previous call's stop position is kept
     * in {@link #pe$flushSkip}, so the next call resumes there and a cache larger than one pass drains over several
     * passes; a flush that used its whole budget costs that budget, once per 20 ticks ({@code onPostTick}), instead of
     * the whole cache in one tick.</p>
     *
     * <p><b>Offline.</b> No proxy, no channel, or no action source: this method returns after two field reads and
     * never touches an entry, so an unplugged bus costs nothing per tick and the cache simply grows (that is the
     * documented contract of {@link #storePartial}). Nothing is dropped either - the amounts stay where they are and
     * the next flush once the grid is back starts at the same cursor.</p>
     *
     * <p><b>Exactness.</b> One entry never holds more than {@link Long#MAX_VALUE} ({@link #pe$absorb}), so one insert is
     * always an amount AE2 can express; the part above it is refilled into the entry one {@code long} at a time
     * ({@link #pe$refillFromOverflow}) and inserted in the same pass, up to
     * {@value #PE_FLUSH_ROUNDS_PER_TYPE} rounds per type. A type stays in the cache until both its long and its exact
     * remainder are empty, and is removed by the iteration itself ({@code MeaningfulItemIterator#remove},
     * {@code ItemList.java:196-199}) instead of being rebuilt into a new list - the O(n) copy the previous purge did
     * once per flush is gone.</p>
     *
     * @return insert attempts that moved at least one record in the high half and entries this call emptied in the low
     *         half. Only the second number is used for the purge line; the first exists for the
     *         {@code [PEOut] flush} line.
     */
    private long pe$flushCache() {
        final IItemList<IAEItemStack> cache = pe$cache();
        if (cache.isEmpty()) {
            pe$flushSkip = 0;
            return 0L;
        }
        final AENetworkProxy proxy = getProxy();
        // The whole cost of a flush attempt on an offline bus: two reads, no walk, no entry touched.
        if (proxy == null || !isActive()) return 0L;
        // Platform.poweredInsert calls src.isPlayer() unconditionally on its modify path (:1295-1308), so a null
        // source is a crash inside AE2, not a refusal: the cache keeps everything and waits for the tile's base.
        final BaseActionSource source = pe$source();
        if (source == null) return 0L;
        // The cursor can point past the end after entries were drained; starting over is the only other option.
        if (pe$flushSkip >= cache.size()) pe$flushSkip = 0;
        final int typeBudget = GTHatchConfig.outputCacheFlushTypes();
        final long nsBudget = GTHatchConfig.outputCacheFlushMillis() * 1000000L;
        final long start = nsBudget > 0L ? System.nanoTime() : 0L;
        int attempts = 0;
        int inserted = 0;
        int drained = 0;
        int index = 0;
        boolean stopped = false;
        try {
            final IStorageGrid grid = proxy.getStorage();
            final IMEMonitor<IAEItemStack> monitor = grid.getItemInventory();
            // Both accessors throw GridAccessException (AENetworkProxy#getEnergy/#getStorage); resolving the energy
            // source once per pass keeps that throw out of the per-type path and saves one call per type.
            final IEnergySource energy = proxy.getEnergy();
            final Iterator<IAEItemStack> it = cache.iterator();
            while (it.hasNext()) {
                final IAEItemStack entry = it.next();
                if (index++ < pe$flushSkip) continue;
                final long before = entry == null ? 0L : entry.getStackSize();
                long left = before;
                for (int round = 0; round < PE_FLUSH_ROUNDS_PER_TYPE; round++) {
                    if (left > 0L) {
                        attempts++;
                        left = pe$insertOne(energy, monitor, entry, source);
                    }
                    // The network refused part of it: keep what it refused, this type is done for this pass.
                    if (left > 0L) break;
                    // Nothing above the long any more: the type is empty, not "needs a refill".
                    if (pe$refillFromOverflow(entry) <= 0L) break;
                    left = entry.getStackSize();
                }
                if (left < before) inserted++;
                if (left <= 0L && pe$overflowOf(entry).signum() <= 0) {
                    // The iterator removes the record from both of ItemList's maps; no list rebuild, no second walk.
                    it.remove();
                    drained++;
                } else if (left <= 0L) {
                    // Unreachable while the round loop above refills whenever a remainder exists - and if it ever were
                    // reachable, the next hasNext() would delete the entry (size 0, not craftable: not meaningful) and
                    // the remainder with it. One branch, and the invariant is restored instead of asserted.
                    pe$refillFromOverflow(entry);
                }
                if ((typeBudget > 0 && attempts >= typeBudget)
                    || (nsBudget > 0L && System.nanoTime() - start >= nsBudget)) {
                    pe$flushSkip = index;
                    stopped = true;
                    break;
                }
            }
        } catch (GridAccessException ignored) {
            // No grid (unloaded chunk, cable cut): keep the cache and try again on the next flush, 20 ticks later
            // (onPostTick). Entries a drain did land on are already updated, so nothing is lost or counted twice.
        }
        if (!stopped) pe$flushSkip = 0;
        return ((long) inserted << 32) | (drained & 0xFFFFFFFFL);
    }

    /**
     * Offers one entry's whole list amount to the network and writes back what the network refused.
     *
     * <p>The amount is at most {@link Long#MAX_VALUE} by construction - the entry is the chunker ({@link #pe$absorb}
     * never lets it overflow, {@link #pe$refillFromOverflow} refills it in whole longs) - so an exact total above a
     * long never reaches AE2's long-only {@code injectItems}. The returned remainder is authoritative:
     * {@code Platform.poweredInsert} hands back the untouched input when there is no power (:1313), a filled remainder
     * when the network took part of it (:1288-1300) and {@code null} when it took everything (:1310).</p>
     *
     * @return what the entry holds afterwards: 0 when everything went in, the offered amount when nothing did
     */
    private long pe$insertOne(IEnergySource energy, IMEMonitor<IAEItemStack> monitor, IAEItemStack entry,
        BaseActionSource source) {
        final BigInteger offered = BigInteger.valueOf(entry.getStackSize()).add(pe$overflowOf(entry));
        if (offered.signum() <= 0) return 0L;
        final IAEItemStack request = entry.copy();
        moze_intel.projecte.integration.ae2.ExactAmounts.set(request, offered);
        final IAEItemStack rest = monitor.injectItems(request, appeng.api.config.Actionable.MODULATE, source);
        final BigInteger kept = moze_intel.projecte.integration.ae2.ExactAmounts.get(rest)
            .max(BigInteger.ZERO).min(offered);
        final long visible = kept.min(PE_LONG_MAX).longValue();
        entry.setStackSize(visible);
        final BigInteger excess = kept.subtract(BigInteger.valueOf(visible));
        if (excess.signum() > 0) pe$overflow().put(entry, excess);
        else if (pe$overflow != null) pe$overflow.remove(entry);
        if (kept.compareTo(offered) < 0) markDirty();
        return visible;
    }

    /*
     * Emptied entries are dropped by the flush iteration itself ({@code MeaningfulItemIterator#remove} ->
     * {@code ItemList.java:196-199}, which removes the record from both of the list's maps), so there is no purge
     * pass any more. That iterator also drops a <em>non-meaningful</em> entry on its own while walking
     * ({@code :28-41} with {@code AEStack#isMeaningful} :111-113 = size 0, nothing requestable, not craftable), which
     * is why {@link #pe$absorb} and {@link #pe$refillFromOverflow} never leave an entry at size 0 with a remainder
     * behind it: the walk would delete the remainder with it.
     *
     * <p>The claim this method used to carry - that rv3's {@code IItemList} has no removal method, so the list had
     * to be copied into a fresh one per purge - was wrong: {@code IItemList#iterator} is the removal route, and its
     * {@code remove()} goes straight to the maps. The copy was O(n) per flush and is now O(1) per drained type.</p>
     */
    /**
     * The purge line, throttled to the first purge and every two hundredth after it: a machine that keeps up drains
     * every flush, which is once per 20 ticks ({@code onPostTick}), and a line each would bury the numbers that moved.
     */
    private void pe$debugPurge(int purged, int kept) {
        if (!GTHatchConfig.patternDebug()) return;
        final long calls = ++pe$purgeCalls;
        if (calls != 1 && calls % 200 != 0) return;
        PELogger.logInfo(
            "[PEPattern][host " + pe$where() + "] item cache purge: dropped " + purged + " drained entries, " + kept
                + " left (purge #" + calls + ")");
    }

    /**
     * The pre-tick half of the port tick, and only the two cloud ports are driven from here: TecTech's wireless output
     * uploads in
     * {@code onPreTick} while its packet field is still set ({@code MTEHatchWirelessComputationOutput.java:43-53}) and the
     * family forgets that field in {@code onPostTick} ({@code MTEHatchDataConnector.java:96-110}). A port is not the base
     * tile's MTE, so GregTech never ticks it: without this line the upload would never happen and nothing would say so.
     *
     * <p><b>Why the whole cycle of that port sits here and not half of it in the post-tick below.</b> The machine hands its
     * packet over from its own post-tick ({@code MTEQuantumComputer.outputAfterRecipe_EM} :349-351), i.e. before the port
     * drives below it in the same pass; clearing there would drop a packet that was never uploaded, and since the machine
     * produces one packet per 20-tick cycle (:307), a cycle lining up with the clearing tick would upload nothing at all.
     * Upload-then-clear in the pre-tick cannot lose one. See {@code MTEHatchWirelessOutputPort#pe$tick}.</p>
     *
     * <p><b>Role 16 is driven from the same hook, and its cycle is the mirror image.</b> The cloud client downloads in
     * its own pre-tick ({@code MTEHatchWirelessComputationInput.java:78-88}, only while the packet field is empty) and the
     * family forgets the packet in its post-tick ({@code MTEHatchDataConnector.java:96-110}). Both halves run inside
     * {@code MTEHatchWirelessInputPort#pe$tick}, in the order that keeps a fresh packet from losing one of its two
     * passes, and the amount comes from this block
     * ({@link #pe$requiredComputation()}) immediately before the download - so a number edited in the panel reaches the
     * very next download, and a role switched off drops the pending packet instead of collecting it later.</p>
     *
     * <p><b>Role 18 is the third port of this hook and the only one that writes instead of reading.</b> Its packet is what
     * the machine adds up between ticks ({@code MTEQuantumComputer.java:336-341}), and the family clears it on its
     * {@code MOVE_AT} pass, so the block refills it right after that half ran - see
     * {@code MTEHatchDebugDataPort#pe$tick}.</p>
     *
     * <p>No other port is driven here on purpose. The two supply ports (roles 14 and 15) have their whole cycle in
     * {@code onPostTick} - the parent's pre-tick half only fills and empties containers out of an inventory slot a port
     * never has ({@code MTEBasicTank.onPreTick} :134-183 against {@code MTEHatch.doesFillContainers} false,
     * {@code MTEHatch.java:176-184}) - and every other port of this line has its own poll in the post-tick below or none at
     * all.</p>
     */
    @Override
    public void onPreTick(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        super.onPreTick(aBaseMetaTileEntity, aTick);
        if (!aBaseMetaTileEntity.isServerSide()) return;
        final MTEHatchWirelessOutputPort cloud = pe$cloudServerPortIfAny();
        if (cloud != null) cloud.pe$tick(aBaseMetaTileEntity, aTick);
        final MTEHatchWirelessInputPort cloudClient = pe$cloudClientPortIfAny();
        if (cloudClient != null) cloudClient.pe$tick(aBaseMetaTileEntity, aTick);
        // Role 18 the same way: the machine reads the packet between ticks (MTEQuantumComputer.java:297-301 and :336-341),
        // so the block writes it here and lets the family's own post-tick half clear it (see
        // MTEHatchDebugDataPort#pe$tick).
        final MTEHatchDebugDataPort debugData = pe$debugDataPortIfAny();
        if (debugData != null) debugData.pe$tick(aBaseMetaTileEntity, aTick);
    }

    @Override
    public void onPostTick(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        super.onPostTick(aBaseMetaTileEntity, aTick);
        // <b>端口的补建（独立方块那条路）。</b>{@link #pe$ports()} 是唯一会调 {@link #pe$ensurePorts()} 的入口，
        // 而它只在结构检查（{@code HatchRoles.pe$attach}）或打开面板时被走到。一块<b>单独摆着、从没进过多方块</b>的仓室
        // 因此永远没有端口：面板读掩码会说"已启用"，而端口里的罐根本不存在——集气仓页面的存量就会一直显示 0，
        // 一点错都不报（角色 15 的产气周期正是由本方块驱动端口来跑的，没端口就没有罐、也没有那一拍）。
        // 所以放在第一次 tick 补一次：此时方块已经落在世界里，构造端口是安全的；{@code pe$ensurePorts} 自己按注册位判断，
        // 没有角色要开时它什么也不建。
        if (!pe$portsSeeded) {
            pe$portsSeeded = true;
            pe$ensurePorts();
        }
        // The bridge's binding table is per side, and the client's copy is the one getReactorSize reads: PeI2ReactorLink
        // keeps exactly two calls usable on a client (pe$sizeBonus and pe$gaugeHeat, :36-38), and both answer off a table
        // only pe$refresh ever fills in. Without this line the client asks a table nobody wrote, gets zero back and builds
        // the stock three columns - so the fourth strip the server sizes for is drawn nowhere and clicked nowhere. Only
        // the binding is refreshed here: the state machine is the reactor half's own (pe$tick returns on world.isRemote),
        // and both pushes at the end of pe$tickReactor rebuild a mesh and re-send a packet, which is the server's work.
        if (aBaseMetaTileEntity.isClientSide() && (!pe$reactorClientBoundOnce || aTick % 10 == 0)) {
            pe$refreshReactorBinding();
            pe$reactorClientBoundOnce = true;
        }
        if (!aBaseMetaTileEntity.isServerSide()) return;
        if (aTick % 20 == 0 && !pe$recovery.isEmpty()) pe$recovery.deliver(this);
        // Role 29's claim belongs to one block only, but which block that is depends on the other blocks' saved names, so the
        // answer is re-read on the same slow clock as the recovery delivery rather than per tick.
        if (aTick % 20 == 0) pe$pollSecondSelfConflict();
        // 输入两族的端口每 20 tick 补登记一次：结构检查是 pe$attach 唯一的写入时机，而"先成形、后开角色"只发一次按坐标的
        // 重查请求（pe$causeHostUpdate -> GregTechAPI.causeMachineUpdate），请求丢了就再也不会补。漏登记的后果是静默的：
        // 物品/流体在方块里，配方检索的 ProcessingLogic.inputItems/inputFluids 里没有它们，主机报「未找到可用合成表」。
        // 只在成形的主机上写（HatchRoles.pe$healInputPortLists 第一行判 mMachine），两条分支都有 contains 守卫，重复调用无副作用。
        if (aTick % 20 == 10) HatchRoles.pe$healInputPortLists(pe$host(), this);
        // <b>工业转化桌的第二道闸门（§3.3 item 7）。</b>工业态下整段逐端口 tick 一律不跑：第一道闸门
        // （pe$roleEnabled）已经让每个角色答"不"，但下面有几处是无条件下调端口的，而一个失去全部职能的方块没有任何理由
        // 每秒去问自己的每一个端口。ME 输出缓存与 active 旗标不属于角色，所以照旧每秒跑一次——桌下的仓室仍然是一座能
        // 用的 ME 桥，缓存不会因为桌上放了一张桌而停在那里。
        if (pe$tickIndustrial(aBaseMetaTileEntity, aTick)) {
            if (aTick % 20 == 0) {
                pe$statusBuilt = true;
                flushCache();
                aBaseMetaTileEntity.setActive(isActive());
            }
            return;
        }
        // A port is not the base tile's MTE, so GT never ticks it: its lease poll and pattern sync happen here.
        final MTEHatchPatternInputPort port = pe$patternPortIfAny();
        if (port != null) port.pe$tick(aTick);
        // The fluid output port needs the same absolute tick count: the parent flushes its AE2 cache once the counter is
        // more than 40 ticks past the last output and republishes the active flag every 20 (MTEHatchOutputME.java:463-474).
        // The muffler port is deliberately absent: MTEHatchMuffler.onPostTick (:89-99) only spawns client side particles,
        // which the client - it never holds a port - must not do twice, and its real work sits in polluteEnvironment and
        // calculatePollutionReduction, which the host machine calls when it vents. No tick, no scan, nothing to drive.
        final MTEHatchOutputMEPort meOutput = pe$meOutputHatchPortIfAny();
        if (meOutput != null) meOutput.pe$tick(aTick);
        // Roles 64 and 66 deliver from inside the port, and GregTech only ever ticks this block's MTE (#GT-11): a port is
        // a real MTE but never a base tile, so nothing else would ever move the cache to the bound position. The fields are
        // read directly instead of through the getters on purpose - a getter creates the port, and a tick must never be the
        // thing that allocates an inventory (the role mask and pe$ensurePorts decide that, #GT-06).
        if (pe$wirelessSendPort instanceof MTEHatchWirelessSendPort) {
            ((MTEHatchWirelessSendPort) pe$wirelessSendPort).pe$tick(aTick);
        }
        if (pe$wirelessSendHatchPort instanceof MTEHatchWirelessSendHatchPort) {
            ((MTEHatchWirelessSendHatchPort) pe$wirelessSendHatchPort).pe$tick(aTick);
        }
        // Role 3 reconciles its buffer with the network on its own clock (and gives its stock back once while it is
        // switched off). Role 2 has nothing to poll in the port itself, but the block does: it pulls the six neighbouring
        // containers into the manual region once a second while the role is on AND the block answers pe$manualSuction() -
        // only the dark matter hatch does, so on the red matter and celestial blocks "the role is on" never suctioned
        // anything (pe$tickManualSuction, whose own javadoc says so - the scan, the throttle and the per-face cap all live
        // there, not in the port, because a port is never ticked - #GT-11).
        pe$tickManualSuction(aBaseMetaTileEntity, aTick);
        final MTEHatchStockingInputPort stocking = pe$stockingInputPortIfAny();
        if (stocking != null) stocking.pe$tick(aTick);
        // Role 11's parent keeps the two fields the transformer reads in a tick (MTEHatchNonConsumableBase.java:236-282),
        // so the host runs that here; role 10's port parks its catalyst out of the half the chemical plant reads while the
        // role is off and puts it back when it is on (see MTEHatchCatalystPort.pe$tick).
        final MTEHatchBulkCatalystPort bulkCatalyst = pe$bulkCatalystPortIfAny();
        if (bulkCatalyst != null) bulkCatalyst.pe$tick(aTick);
        final MTEHatchCatalystPort catalyst = pe$catalystPortIfAny();
        if (catalyst != null) catalyst.pe$tick(aTick);
        // Roles 14 and 15 are supply hatches whose entire cycle is the parent's own tick
        // (MTEHatchFluidGenerator.onPostTick :86-102: a progress counter, the isAllowedToWork gate and addFluidToHatch
        // :127-142). GregTech ticks only the MTE of the block, never a port, so the block runs that cycle here - and
        // without this line the tank would simply stay empty, with no error anywhere to explain it. Each port answers
        // functional() itself (first line of its own override), so a switched-off role does nothing at all.
        final MTEHatchReservoirPort reservoir = pe$reservoirPortIfAny();
        if (reservoir != null) reservoir.onPostTick(aBaseMetaTileEntity, aTick);
        final MTEHatchAirIntakePort airIntake = pe$airIntakePortIfAny();
        if (airIntake != null) airIntake.onPostTick(aBaseMetaTileEntity, aTick);
        // 稀有气路（PLAN §0.4 v5）：泛银河档的稀有档不再进罐，改由这一拍把本维度的全部产物直接推进角色 5。
        // 放在端口的 tick 之后是刻意的：端口那一侧先把罐闸门关掉（doesHatchMeetConditionsToGenerate 答 false），
        // 这里再产出，两个动作在同一拍里看得到同一个模式，不会出现"这一秒既进了罐又直排"的中间态。
        pe$multiRareOutlet(aTick);
        // The IC2 reactor trio (roles 36-38) is the one family whose host is not a GT machine: the block is placed next to
        // a reactor and drives it from here, because nothing else ticks it and no structure check ever runs for it. Once
        // every ten ticks - "refresh" means "read the reactor and act", not "poll it" - and through PeI2ReactorLink, so
        // this class never names an IC2 type (see pe$tickReactor).
        // The first binding of a block's life happens on its first tick, not on the next multiple of ten: a reactor that
        // was already running when the chunk loaded is unprotected for those nine ticks, and that is the window this
        // flag closes. Once it has run, the ten-tick rhythm above is restored.
        if (!pe$reactorBoundOnce || aTick % 10 == 0) {
            pe$tickReactor(aBaseMetaTileEntity, aTick);
            pe$reactorBoundOnce = true;
        }
        // Roles 40-43 are the second detached family: a BloodMagic altar or ritual master stone stands next to the block
        // and is never part of a GT structure, so nothing here is reached by a structure check either. Same rhythm as the
        // reactor above and the same first-tick exception - the two bridges decide what to do with the answer, and this
        // class never names a BloodMagic type (see pe$tickBloodLink).
        if (!pe$bloodSeeded || aTick % 10 == 0) {
            pe$tickBloodLink(aBaseMetaTileEntity);
            pe$bloodSeeded = true;
        }
        // 祭坛侧的符文增益与三个锁必须每 tick 重铺：祭坛自己的 checkAndSetAltar（每次起工、以及每 100 tick 自主起工）
        // 会把由符文派生的九个字段按真实符文重算，十 tick 的节奏就意味着中间那段它按未强化的数字干活。
        PeBloodMagicLink.pe$tickBound(this);
        // Role 17 is deliberately absent here: its whole cycle - upload and the family's clearing - is driven from the
        // pre-tick above, because the machine hands its packet over from this very post-tick and a clear after that would
        // drop packets (see MTEHatchWirelessOutputPort#pe$tick).
        // Roles 31 and 32 share one claim in the frequency table, reconciled on the same slow clock as everything above - a
        // second is soon enough for a switch, and a chunk or world that was just loaded has no other way to file its claim
        // (see pe$syncQuantumBeam).
        if (aTick % 20 == 0) pe$syncQuantumBeam();
        // Role 31's cycle is the beam itself, and it is driven here because GregTech ticks only this block's MTE and never a
        // port (the same reason roles 14 and 15 are driven a few lines above). Every tick, not once per second: the beam is
        // what a machine downstream reads, and a slot that is only refreshed once a second would be empty for the other
        // nineteen ticks. The bill inside it keeps its own second-long clock (see MTEHatchQuantumEmitterPort#pe$tick).
        final MTEHatchQuantumEmitterPort emitter = pe$quantumEmitterPortIfAny();
        if (emitter != null) emitter.pe$tick(aBaseMetaTileEntity, aTick);
        // Role 32's cycle is the other half of the same beam: one poll of this block's observer frequency, copied into the
        // port's inherited dataPacket or cleared. Driven here for the same reason as the line above - the receiving machine
        // reads that field, and GregTech never ticks the port that owns it (see MTEHatchQuantumObserverPort#pe$tick).
        final MTEHatchQuantumObserverPort observer = pe$quantumObserverPortIfAny();
        if (observer != null) observer.pe$tick(aBaseMetaTileEntity);
        // Role 50's cycle is a tick accumulator inside the port (20 ticks are one second, the period is a function of the
        // flower count), so the block only advances it - GregTech ticks this block's MTE and never a port, the same reason
        // roles 14/15 and 31/32 are driven a few lines above. The port answers functional() itself, and its own guards cover
        // a missing Botania and an empty field, so a switched-off row costs three field reads per tick.
        if (pe$roleEnabled(HatchRole.PURE_DAISY_FIELD)) pe$daisyMaterialPort().pe$tick(pe$daisies(), pe$daisyCap());
        // Roles 58/59 are the two bee nests and are driven here for the same reason: GregTech ticks this block's MTE and
        // never a port. Each nest owns its own clock - one growth draw and one comb payout per twenty ticks, the red nest's
        // ten-second gate counter on every tick - so the block only asks whether the row is on.
        if (pe$roleEnabled(HatchRole.BEE_EDEN_RED)) pe$edenPort().pe$tick(aTick);
        if (pe$roleEnabled(HatchRole.BEE_PARADISE_PAN)) pe$paradisePort().pe$tick(aTick);
        // Row 49 is driven here for the same reason and on a simpler rhythm: one input item per tick, the user's ruling for
        // this row, and the port's own guards cover an absent Botania, a missing katar and an empty input area. The dice are
        // this block's field, never a fresh Random per roll (see pe$gaiaRandom).
        if (pe$roleEnabled(HatchRole.GAIA_NIGHTMARE)) {
            PeGaiaNightmareConversion.pe$tick(pe$gaiaPort(), pe$gaiaRandom);
        }
        // Rows 44-46 are the three mana modules and are driven here for the same reason: GregTech ticks this block's MTE
        // and never a port, and all three are per-tick producers whose state is on this block. Their arithmetic stays in
        // PeManaVacuum / PeEndoflameArray / PeCelestialOverflow, so each line asks one question only - is the row on, and
        // what does it read this tick.
        if (pe$roleEnabled(HatchRole.MANA_VACUUM_DARK)) pe$tickManaVacuum(aBaseMetaTileEntity);
        if (pe$roleEnabled(HatchRole.ENDOFLAME_ARRAY_RED)) pe$tickEndoflameArray(aBaseMetaTileEntity);
        if (pe$roleEnabled(HatchRole.CELESTIAL_MANA_OVERFLOW)) pe$tickCelestialOverflow(aTick);
        // 角色 63：三档共用的地下油田模块。由本方块自己驱动，因为它的宿主是 GT 的区块数据表而不是某台机器——油机在不在、
        // 是不是同一台都不影响它工作，所以没有任何端口要 tick，也没有结构检查能替它起头（见 pe$tickOilFieldGuard）。
        if (pe$roleEnabled(HatchRole.OIL_FIELD_GUARD) && GTHatchConfig.oilFieldGuard()) {
            pe$tickOilFieldGuard(aBaseMetaTileEntity, aTick);
        }
        // Once every 20 ticks, not each tick: one cache flush and one active-flag republish per second.
        if (aTick % 20 == 0) {
            // From here on the lines below are built ones, and the packet that carries them says so (NBT_STATUS_MIRRORED).
            pe$statusBuilt = true;
            flushCache();
            aBaseMetaTileEntity.setActive(isActive());
            // Role 50's status line follows the same clock: daisy count, matches per fire and the period, rebuilt only once
            // a second, and one description packet only when one of those three really changed.
            final String daisy = pe$roleEnabled(HatchRole.PURE_DAISY_FIELD)
                ? MTEHatchDaisyFieldPort.pe$statusText(pe$daisyCap(), pe$daisies()) : "";
            if (!daisy.equals(pe$daisyStatus)) {
                pe$daisyStatus = daisy;
                pe$publishDescription(aBaseMetaTileEntity);
            }
            // Row 49's line follows the same clock and the same "one packet per real change" rule: it names the katar, the
            // input being worked and the remainder still owed, and it is built from the port alone - a port that does not
            // exist yet reads as the empty line, which is why the IfAny getter is used here and not the creating one.
            final String gaia = pe$roleEnabled(HatchRole.GAIA_NIGHTMARE)
                ? PeGaiaNightmareConversion.pe$statusText(pe$gaiaPortIfAny()) : "";
            if (!gaia.equals(pe$gaiaStatus)) {
                pe$gaiaStatus = gaia;
                pe$publishDescription(aBaseMetaTileEntity);
            }
            // Rows 44-46 follow the same clock and the same "one packet per real change" rule. Row 45 recounts its cells in
            // its own tick as well (a stale count used to pay the x1.5 bonus), so the second-long scan left here is the
            // adjacent plate/altar - six block reads - and the status lines below read the last tick's own figures.
            final String vacuum = pe$roleEnabled(HatchRole.MANA_VACUUM_DARK)
                ? PeManaVacuum.pe$statusText(pe$vacuumDaybloom(), pe$vacuumNightshade(), pe$vacuumMana,
                    aBaseMetaTileEntity.getWorld() != null && aBaseMetaTileEntity.getWorld().isDaytime())
                : "";
            if (!vacuum.equals(pe$vacuumStatus)) {
                pe$vacuumStatus = vacuum;
                pe$publishDescription(aBaseMetaTileEntity);
            }
            if (pe$roleEnabled(HatchRole.ENDOFLAME_ARRAY_RED) || pe$roleEnabled(HatchRole.CELESTIAL_MANA_OVERFLOW)) {
                pe$resolveManaMachine(aBaseMetaTileEntity);
            }
            // Row 45's two material ports stock themselves from the grid on this same second, and only while role 3 - this
            // block's grid node - is on, the user's gate: no second switch, and with role 3 off not one request is made.
            // Both getters are the IfAny ones: a port that was never created has no template and nothing to refill, so the
            // tick must not create one. Each call is one extract at most, and every quiet case (no template, a full port,
            // no proxy, no grid) is an early return inside it, so nothing here can throw into the block's tick.
            if (pe$roleEnabled(HatchRole.DUAL_INPUT_ME)) {
                try {
                    if (pe$fuelPort != null) pe$fuelPort.pe$refillFromNetwork();
                    if (pe$cellPort != null) pe$cellPort.pe$refillFromNetwork();
                } catch (Throwable t) {
                    PEDiagnostics.note("pe.endoflame.ports.refill", t);
                }
            }
            // The fuel figure is the last burn's and not the buffer's residue: by now the burn has already spent the buffer
            // down to what the next tick can still carry, so a buffer-derived number would print a small rate and lose x1.5.
            final String endoflame = pe$roleEnabled(HatchRole.ENDOFLAME_ARRAY_RED)
                ? PeEndoflameArray.pe$statusText(pe$endoflameCount(), pe$dandelifeonCount(), pe$overgrowthSeedCount(),
                    pe$endoflameBurned, pe$dandelifeonCells, pe$endoflameMana,
                    PeEndoflameArray.pe$fullState(pe$endoflameCount(), pe$dandelifeonCount(), pe$overgrowthSeedCount(),
                        pe$endoflameBurned, pe$dandelifeonCells))
                : "";
            if (!endoflame.equals(pe$endoflameStatus)) {
                pe$endoflameStatus = endoflame;
                pe$publishDescription(aBaseMetaTileEntity);
            }
            final String celestial = pe$roleEnabled(HatchRole.CELESTIAL_MANA_OVERFLOW)
                ? PeCelestialOverflow.pe$statusText(pe$poolY >= 0, pe$manaMachine())
                : "";
            if (!celestial.equals(pe$celestialStatus)) {
                pe$celestialStatus = celestial;
                pe$publishDescription(aBaseMetaTileEntity);
            }
            // Role 51 runs on the same clock and is driven here for the same reason: GregTech ticks this block's MTE and
            // never a port, and nothing else would ever create the port of a row the player just switched on. A false
            // answer to functional() (the row went off while the port stayed registered) clears the line and is announced
            // too, so the network stops offering patterns that can no longer be pushed.
            final MTEHatchViolentMoonPort moon = pe$roleEnabled(HatchRole.VIOLENT_MOON)
                ? pe$violentMoonPort() : pe$violentMoonPortIfAny();
            if (moon != null) {
                if (moon.pe$patternsChanged()) pe$postCraftingPatternChange();
                // The line itself is the server's to build: it reads the bound pool's mana, and a client holds no binding
                // (the coordinates never travel) - the client's copy is the description packet's.
                if (aBaseMetaTileEntity.isServerSide()) {
                    final String moonStatus = moon.functional() ? PeViolentMoon.pe$statusText(moon, this) : "";
                    if (!moonStatus.equals(pe$violentMoonStatus)) {
                        pe$violentMoonStatus = moonStatus;
                        pe$publishDescription(aBaseMetaTileEntity);
                    }
                }
            }
            // Roles 47/48 run on the same clock and are driven here for the same reason: GregTech ticks this block's MTE and
            // never a port, and nothing else would ever create the port of a row the player just switched on. A false
            // answer to functional() (the row went off while the port stayed registered) clears the line and is announced
            // too, so the network stops offering patterns that can no longer be pushed.
            final MTEHatchAlchemyPatternPort alchemy = pe$roleEnabled(pe$alchemyRole()) ? pe$alchemyPort()
                : pe$alchemyPortIfAny();
            if (alchemy != null) {
                if (alchemy.pe$patternsChanged()) pe$postCraftingPatternChange();
                if (aBaseMetaTileEntity.isServerSide()) {
                    final String alchemyStatus = alchemy.functional() ? PeAlchemyChambers.pe$statusText(alchemy, this)
                        : "";
                    if (!alchemyStatus.equals(pe$alchemyStatus)) {
                        pe$alchemyStatus = alchemyStatus;
                        pe$publishDescription(aBaseMetaTileEntity);
                    }
                }
            }
            // Roles 52/53 run on the same clock and are driven here for the same reason: GregTech ticks this block's MTE and
            // never a port, and nothing else would ever create the port of a row the player just switched on. A false answer
            // to functional() (the row went off while the port stayed registered, or Thaumcraft is absent) clears the line and
            // is announced too, so the network stops offering patterns that can no longer be pushed. Both getters are guarded
            // by the block's own area count: a block that carries no area of a row never builds that port.
            final MTEHatchThaumcraftArcanePort arcanePort = pe$arcaneAreas() > 0
                && pe$roleEnabled(HatchRole.AURA_CORE_ARCANE) ? pe$arcanePort() : pe$arcanePortIfAny();
            if (arcanePort != null) {
                if (arcanePort.pe$patternsChanged()) pe$postCraftingPatternChange();
                if (aBaseMetaTileEntity.isServerSide()) {
                    final String arcaneStatus = arcanePort.functional()
                        ? PeAuraCoreArcane.pe$status(arcanePort, this) : "";
                    if (!arcaneStatus.equals(pe$arcaneStatus)) {
                        pe$arcaneStatus = arcaneStatus;
                        pe$publishDescription(aBaseMetaTileEntity);
                    }
                }
            }
            final MTEHatchThaumcraftCruciblePort cruciblePort = pe$crucibleAreas() > 0
                && pe$roleEnabled(HatchRole.AURA_CORE_CRUCIBLE) ? pe$cruciblePort() : pe$cruciblePortIfAny();
            if (cruciblePort != null) {
                if (cruciblePort.pe$patternsChanged()) pe$postCraftingPatternChange();
                if (aBaseMetaTileEntity.isServerSide()) {
                    final String crucibleStatus = cruciblePort.functional()
                        ? PeAuraCoreCrucible.pe$status(cruciblePort, this) : "";
                    if (!crucibleStatus.equals(pe$crucibleStatus)) {
                        pe$crucibleStatus = crucibleStatus;
                        pe$publishDescription(aBaseMetaTileEntity);
                    }
                }
            }
            // 角色 54 走同一拍、同一个理由：GT 只 tick 方块的 MTE、从不 tick 端口，而"玩家刚打开那一行"这件事也只有这里
            // 会去建端口。结构件、两个计数器或角色位的任何变化都会让已经广播过的样板变成不可服务的，所以要重新广播。
            final MTEHatchInfusionMatrixPort infusionPort = pe$roleEnabled(HatchRole.INFUSION_MATRIX_CELESTIAL)
                ? pe$infusionPort() : pe$infusionPortIfAny();
            if (infusionPort != null) {
                if (infusionPort.pe$patternsChanged()) pe$postCraftingPatternChange();
                if (aBaseMetaTileEntity.isServerSide()) {
                    final String infusionStatus = infusionPort.functional() ? infusionPort.pe$statusText() : "";
                    if (!infusionStatus.equals(pe$infusionStatus)) {
                        pe$infusionStatus = infusionStatus;
                        pe$publishDescription(aBaseMetaTileEntity);
                    }
                }
            }
            // 角色 56 走同一拍、同一个理由：GT 只 tick 方块的 MTE、从不 tick 端口。输入槽里的笔记、样板区或节点绑定的任何变化
            // 都会让已经广播过的样板变成不可服务的，所以要重新广播；状态行同样按秒镜像给客户端。
            final MTEHatchHeavenlyResearchPort heavenlyPort = pe$roleEnabled(HatchRole.RESEARCH_TABLE_CELESTIAL)
                ? pe$heavenlyPort() : pe$heavenlyPortIfAny();
            if (heavenlyPort != null) {
                if (heavenlyPort.pe$patternsChanged()) pe$postCraftingPatternChange();
                // 角色 56 的被动转化：玩家把研究笔记放进输入槽就是全部操作，而 GT 从不 tick 端口，所以“每秒一本”只有这一行会
                // 推得动。AE2 的推料路径原样留着，两条路进的是同一段结算（MTEHatchHeavenlyResearchPort#pe$craft），一次转化
                // 只可能被其中一条拿到。输入槽空着时端口自己什么都不做，状态串由结算那一份写，这里不重复判断。
                if (aBaseMetaTileEntity.isServerSide()) heavenlyPort.pe$tick(aTick);
                if (aBaseMetaTileEntity.isServerSide()) {
                    final String heavenlyStatus = heavenlyPort.functional() ? heavenlyPort.pe$statusText() : "";
                    if (!heavenlyStatus.equals(pe$heavenlyStatus)) {
                        pe$heavenlyStatus = heavenlyStatus;
                        pe$publishDescription(aBaseMetaTileEntity);
                    }
                }
            }
            // 角色 55 走同一拍、同一个理由：GT 只 tick 方块的 MTE、从不 tick 端口，而炼化的那一秒回补与输入槽的销毁都只有这里
            // 会跑。状态行同样按秒镜像给客户端，规则与上面几行一致。
            if (aBaseMetaTileEntity.isServerSide()) {
                final MTEHatchNodeAnchorPort nodeAnchorPort = pe$roleEnabled(HatchRole.NODE_ANCHOR_CELESTIAL)
                    ? pe$nodeAnchorPort() : pe$nodeAnchorPortIfAny();
                if (nodeAnchorPort != null) {
                    nodeAnchorPort.pe$tick(aTick);
                    final String nodeAnchorStatus = nodeAnchorPort.functional() ? nodeAnchorPort.pe$statusText() : "";
                    if (!nodeAnchorStatus.equals(pe$nodeAnchorStatus)) {
                        pe$nodeAnchorStatus = nodeAnchorStatus;
                        pe$publishDescription(aBaseMetaTileEntity);
                    }
                }
            }
            // The mana pool binding runs on the same once-a-second clock, and on the server only: the client holds no
            // coordinates (they never travel) and asking a client's world whether a pool is still there would answer "no"
            // for every chunk it has not loaded.
            if (aBaseMetaTileEntity.isServerSide()) pe$tickPool(aBaseMetaTileEntity);
        }
    }

    // ---------------------------------------------------------------- the item description (tooltip and NEI)

    /**
     * <b>How many numbered lore lines a block may carry</b>: the highest {@code desc.N} this block looks for. The list
     * ends at the first number the running language file does not answer (see {@link #pe$loreLines()}), so a block's
     * entry is contiguous by construction and its length is read, never declared.
     */
    public static final int PE_LORE_LINES = 32;

    /**
     * <b>The description of this block: the numbered lore lines of its language entry</b>, or the array the constructor
     * was handed when there are none.
     *
     * <p><b>Who reads it.</b> The item tooltip of the machine block ({@code ItemMachines.java:88}) and the NEI
     * description registration ({@code ItemMachines.java:184}), both on a meta entity built through
     * {@link #newMetaEntity} - which is why every subclass has to hand its constructor arguments through instead of
     * caching one instance. The method is {@code public String[] getDescription()} on {@code MTETieredMachineBlock}
     * ({@code :86}) and overridable: no {@code final} sits anywhere on that chain.</p>
     *
     * <p><b>The keys are derived, not declared.</b> {@code gt.blockmachines.<mName>.desc.N}, with {@code mName} the
     * metadata name the subclass hands to GregTech ({@link #mName}, e.g. {@code pe.super_hatch.dark_matter}) - the very
     * string GT already turns into {@code gt.blockmachines.<mName>.name} ({@code CommonMetaTileEntity.java:96-98}). A
     * block therefore needs no code of its own to gain lore lines: adding {@code ...desc.4} to {@code en_US.lang} and
     * {@code zh_CN.lang} is the whole edit.</p>
     *
     * <p><b>Why it is resolved here instead of in the constructor.</b> The three lines each subclass passes to
     * {@code super(...)} are a static English array built once at registration, so they answer the same words to every
     * language. Resolving per call answers in the language the client started with, and it answers it to NEI too, which
     * copies this array into its own description table once during startup
     * ({@code ItemMachines.registerDescription} :174-186).</p>
     *
     * <p><b>What that does not buy.</b> Both consumers re-register every line under a generated key of their own
     * ({@code TileEntity_DESCRIPTION_%05d%s_Index_%02d}, {@code ItemMachines} :152) and {@code GTLanguageManager} pins
     * the first resolution of a key (:112-116); the pinned line is rewritten only while the client runs English
     * (:138-147), so a player switching to another language keeps the old wording, and a restart does not clear it. That
     * is every GregTech machine with a description array, not something this block can fix from here.</p>
     *
     * <p><b>A language the mod's file does not carry still reads English.</b> Vanilla loads {@code en_US} underneath the
     * active language ({@code LanguageManager.onResourceManagerReload} :78-90) and hands the merged table to
     * {@link StatCollector}, so {@code desc.N} is answered from {@code en_US.lang} when {@code zh_CN.lang} has no such
     * number - not from {@link #mDescriptionArray}.</p>
     *
     * <p><b>A block without lore keeps what it was built with.</b> When number 1 is absent - the entry missing
     * altogether, or a language the mod's file does not carry - {@code super.getDescription()} answers
     * {@link #mDescriptionArray} unchanged, so such a client reads exactly what it read before this method existed.</p>
     */
    @Override
    public String[] getDescription() {
        final String[] lore = pe$loreLines();
        return lore.length == 0 ? super.getDescription() : lore;
    }

    /**
     * The lore lines of this block's language entry, numbering from 1 and ending at the first number that has no text.
     *
     * <p>{@link StatCollector} answers a key it cannot find with the key itself, and that is what "absent" means here.
     * An entry whose value is present but empty counts as absent too, so a line can be dropped by blanking it instead of
     * deleting the key - but the list still ends there, because a hole in the middle would make the length of a block's
     * entry depend on which number came last rather than on how many lines it has.</p>
     */
    protected String[] pe$loreLines() {
        final String prefix = "gt.blockmachines." + mName + ".desc.";
        final List<String> lines = new ArrayList<String>();
        for (int i = 1; i <= PE_LORE_LINES; i++) {
            final String key = prefix + i;
            final String line = StatCollector.translateToLocal(key);
            if (line == null || line.isEmpty() || key.equals(line)) break;
            lines.add(line);
        }
        return lines.isEmpty() ? new String[0] : lines.toArray(new String[lines.size()]);
    }

    /**
     * <b>The tier token this block's own language entries are filed under</b>: the last segment of {@link #mName}, i.e.
     * {@code dark_matter}, {@code red_matter} or {@code pan_galactic}. It is the same token
     * {@code gt.blockmachines.pe.super_hatch.<token>.desc.N} carries and the one a per-block role lore entry uses
     * ({@code pe.gt.hatch.lore.<token>.<role>.N}), so one name decides both without a second table to keep in step.
     */
    public final String pe$loreBlock() {
        if (mName == null) return "";
        final int dot = mName.lastIndexOf('.');
        return dot < 0 ? mName : mName.substring(dot + 1);
    }

    // ---------------------------------------------------------------- GUI and info text

    @Override
    public boolean onRightclick(IGregTechTileEntity aBaseMetaTileEntity, EntityPlayer aPlayer) {
        if (!(aPlayer instanceof EntityPlayerMP) || !GTHatchConfig.enabled()) {
            return super.onRightclick(aBaseMetaTileEntity, aPlayer);
        }
        // 工业转化桌：正上方压着转化桌时这座方块只剩「样板宿主 + ME 桥」两个身份，右键唯一的窗口就是工业样板页——它**顶替**
        // 下面每一次「开样板总线 / 开角色面板」的路，而不是与它们并列（工业态下那些角色全部关着，让它们先跑只会开出一页
        // 空白）。判据、开窗与仪式那一包全在 PeIndustrialTable 里；它答 false 的每一种情形（本档不支持、配置关、桌上没放
        // 桌）都让下面每一次点击逐字节不变——这一行只多读一个每秒缓存的布尔。
        if (aBaseMetaTileEntity != null && aBaseMetaTileEntity.getWorld() != null
            && PeIndustrialTable.pe$tryOpen(aPlayer, aBaseMetaTileEntity.getWorld(),
                aBaseMetaTileEntity.getXCoord(), aBaseMetaTileEntity.getYCoord(), aBaseMetaTileEntity.getZCoord())) {
            return true;
        }
        // The wand of the forest binds this block to the mana pool along its own facing, and a sneak click with the
        // same wand clears that binding. This branch sits here - before the tool test and before every "hold it and load
        // it" route below - for a reason that is not cosmetic: Botania's wand declares no Forge tool class, so without it
        // role 2's manual port would take the player's wand as material. It answers true whenever a wand is held, bound or
        // not, so the wand is never material and never a window; a click that finds no pool leaves the previous binding
        // alone (pe$bindOrUnbindPool).
        if (pe$bindOrUnbindPool(aPlayer, aBaseMetaTileEntity)) return true;
        // 角色 56 的节点绑定：手持神秘时代的法杖/权杖右键 = 沿本方块朝向找 16 格内的第一个节点并绑上（找不到就说一句，旧绑定留着）。
        // 它排在下面**每一条"拿在手上装进去"的路**之前，理由与上一行的魔力池完全相同：法杖不声明任何 Forge 工具类，
        // 排在后面就会被角色 2 的手动输入口当成材料吞掉。潜行时不吞点击，好让角色面板仍然点得开。
        if (!aPlayer.isSneaking() && pe$bindNode(aPlayer, aBaseMetaTileEntity)) return true;
        // 再往后才是"把手上那本研究笔记装进输入槽"——绑定必须先判，否则手持笔记时永远绑不上节点（两者是不同的物品，
        // 但顺序就是规则：绑定这一下永远先问）。
        if (!aPlayer.isSneaking() && pe$heavenlyInsert(aPlayer)) return true;
        // 工具右键：只有扳手和软锤继续交给 GregTech，其余工具一律吞掉点击、一个窗口都不开。
        // 为什么必须吞：本方块 extends MTEHatchOutputBus，所以 super.onRightclick(...) 落在 GT 的
        // MTEHatchOutputBus.onRightclick（5.09.51.482 :107）上，而它对着「自己不认识的工具」走的是 openGui(aPlayer)
        // —— 于是玩家手持任意工具右键会打开 GT 给输出总线的那套 16 格 GUI（= 本方块自己的 PE_SLOTS）。
        // 那 16 格在本模组里没有任何写入路径：角色 4 写 AE 缓存、角色 64 写 MTEHatchWirelessSendPort 的 121 格
        // （见 pe$storePartialIntoWirelessBus），谁都不碰方块自己的 mInventory —— 开出来的窗口里每一格都是死的。
        // 输出侧真正的入口是角色 4 / 角色 64，不是这个窗口。
        // 只留扳手和软锤：这两件在 GT 里有自己的语义（扳手 = 旋转朝向，软锤 = 重新启用/停机），不该被本方块吞掉；
        // 判据直接读 GT 自己的登记表 GregTechAPI.sWrenchList / sSoftMalletList，不另立一套物品判断。
        // 数据棒仍排在最前：它不是工具语义而是材料，两个数据端口除了这一下没有别的填充路径。
        final ItemStack heldTool = aPlayer.inventory.getCurrentItem();
        if (!aPlayer.isSneaking() && pe$isToolLike(heldTool)) {
            if (pe$dataInsert(aPlayer)) return true;
            final boolean gtOwnTool = GTUtility.isStackInList(heldTool, GregTechAPI.sWrenchList)
                || GTUtility.isStackInList(heldTool, GregTechAPI.sSoftMalletList);
            if (gtOwnTool) return super.onRightclick(aBaseMetaTileEntity, aPlayer);
            return true;
        }
        // Role 54's two counters come next, and before the manual region on purpose: this wave ships no window for that row,
        // so "hold a pedestal or a stabiliser and click" is the only route into either number, and role 2's manual port
        // would take a pedestal as plain material the moment it is switched on. Nothing but that row's own two item
        // families reaches this branch, and the loading is one-way by construction (see pe$infusionInsert).
        if (!aPlayer.isSneaking() && pe$infusionInsert(aPlayer)) return true;
        // 角色 65 的手灌必须排在角色 2 那一行**之前**：一枚灌装单元在角色 2 眼里就是普通材料，落到下一行就会被当成
        // 4x4 格子里的一个物品收下，流体和单元一起消失。这一条只认 GT/IC2 的整枚流体单元，别的物品一律返回 false，
        // 于是下面每一次点击的含义逐字节不变（见 pe$manualFluidCellInsert）。
        if (!aPlayer.isSneaking() && pe$manualFluidCellInsert(aPlayer)) return true;
        // A plain right click loads the player's held stack into the manual input (role 2) while that role is on; with a
        // plain item the port refuses, or with the role off, it falls through to the two windows below. Both paths are
        // server side: the client never opens a window on its own.
        if (!aPlayer.isSneaking() && pe$manualInsert(aPlayer)) return true;
        // Then the catalyst port of whichever catalyst role this block carries: a port is not a world tile and has no
        // window of its own, so "hold the catalyst and click" is its only loading route in this wave.
        if (!aPlayer.isSneaking() && pe$catalystInsert(aPlayer)) return true;
        // Then the two data ports, same reason and same route: the data orb repository and the data access hatch are read
        // by their hosts out of their own arrays, and nothing but this click ever fills those arrays.
        if (!aPlayer.isSneaking() && pe$dataInsert(aPlayer)) return true;
        // A plain right click opens the pattern bus container, which is the window this role exists for; the role panel
        // - the only place a role can be switched or released - keeps the sneak click, so it stays reachable while the
        // role is on.
        if (!aPlayer.isSneaking() && pe$openPatternGui(aPlayer)) return true;
        // 空手潜行点一下：51 号角色把每一个不能服务的区说给点的人听（一区一句，只给点的人，只在服务端，见
        // MTEHatchViolentMoonPort#pe$dumpAreas）。这一下**不吞**点击：下一行就是角色面板，而"为什么不干活"也正是玩家
        // 打开面板想问的那句话，一次点击两样都拿到。
        if (aPlayer.isSneaking() && aPlayer.inventory.getCurrentItem() == null) pe$reportViolentMoon(aPlayer);
        pe$openRolePanel(aPlayer);
        return true;
    }

    /**
     * Loads one held stack into role 54's altar counters, and answers whether that click belonged to this row at all. The
     * port owns both rules - which items count ({@code MTEHatchInfusionMatrixPort#pe$isPedestal}/
     * {@code #pe$isStabiliser}) and how far up each cap goes - so this only decides that the click is the altar's. A stack
     * that is neither a pedestal nor a stabiliser, and a block that does not carry the row, both answer {@code false}, and
     * the click falls through to the windows below it.
     */
    private boolean pe$infusionInsert(EntityPlayer player) {
        final MTEHatchInfusionMatrixPort port = pe$roleEnabled(HatchRole.INFUSION_MATRIX_CELESTIAL)
            ? pe$infusionPort() : pe$infusionPortIfAny();
        return port != null && port.pe$insert(player);
    }

    /**
     * <b>The binding click: a Thaumcraft casting wand binds this block to the first node along its own facing.</b> The wand's
     * judgement is the seam's ({@link PeThaumcraftLink#pe$isWand}, item {@code "WandCasting"} - both the wand and the staff are
     * that one item), the search and both chat lines are {@link PeThaumcraftNodeLink#pe$bind} ({@code pe.gt.node.bound} /
     * {@code pe.gt.node.none}), and this only decides that the click belongs to a node row of this block. Called from
     * {@link #onRightclick}, which is the server side only, so a binding is never written by a client.
     *
     * <p><b>The binding belongs to the block, not to a row.</b> Roles 55 and 56 share one per-block triple
     * ({@link PeThaumcraftNodeLink#NBT_NODE_X}), so <b>either row being live is enough</b> to bind: a player who switched on
     * the celestial node anchor alone has to be able to bind the node that row is about, and gating this click on row 56 would
     * leave him with no way to. {@link #pe$nodeRowEnabled()} is that "either", and a block that carries neither row answers
     * {@code false} here - a wand click on it keeps meaning exactly what it meant before these rows existed.</p>
     *
     * <p><b>Why the storage is still asked of {@link #pe$heavenlyPort()}.</b> The triple is written into this block's own child
     * tag by the port that owns {@code NBT_HEAVENLY_INVENTORY}, so that port is created on the click and is the one holding it -
     * it stays inert while its own row is off ({@code functional()} is {@code false}) and role 55 reads the same triple through
     * {@code MTEHatchHeavenlyResearchPort#pe$nodeBound}. Nothing about the binding is stored per row, which is what makes the
     * two rows agree by construction.</p>
     *
     * <p>The wand's own binding is not read: a node is not {@code IWandBindable}, and a wand's own use clears its triple when
     * the tile it holds is not - the same correction the mana pool's binding carries in
     * {@link #pe$bindOrUnbindPool}.</p>
     *
     * @return whether the click was this block's - <b>{@code true} for every wand click on a block that carries either node
     *         row</b>, because falling through would hand the wand to role 2's manual port as material
     */
    private boolean pe$bindNode(EntityPlayer player, IGregTechTileEntity aBaseMetaTileEntity) {
        if (!PeThaumcraftLink.pe$isWand(player.inventory.getCurrentItem())) return false;
        // 绑定属于方块而不是某一行:55 或 56 任一行"已注册且已启用"就够了;两条都没开(或本方块不支持它们)时这里返回 false,
        // 法杖右键照旧落到下面那些角色手里——不会变成"谁都能绑"。
        if (!pe$nodeRowEnabled()) return false;
        final MTEHatchHeavenlyResearchPort port = pe$heavenlyPort();
        final ForgeDirection front = aBaseMetaTileEntity.getFrontFacing();
        port.pe$bind(player, aBaseMetaTileEntity.getWorld(), aBaseMetaTileEntity.getXCoord(),
            aBaseMetaTileEntity.getYCoord(), aBaseMetaTileEntity.getZCoord(), front.ordinal());
        pe$publishHeavenlyStatus(aBaseMetaTileEntity);
        return true;
    }

    /**
     * <b>Whether this block carries a live node row</b>: role 55 ({@link HatchRole#NODE_ANCHOR_CELESTIAL}) <em>or</em> role 56
     * ({@link HatchRole#RESEARCH_TABLE_CELESTIAL}) is registered <b>and</b> switched on. The two rows share one per-block
     * binding, so one live row is enough for a wand click to mean something, and neither live means the click is not this
     * block's - which is the whole reason this predicate exists instead of a single-row test.
     */
    private boolean pe$nodeRowEnabled() {
        return (pe$isRegistered(HatchRole.NODE_ANCHOR_CELESTIAL) && pe$roleEnabled(HatchRole.NODE_ANCHOR_CELESTIAL))
            || (pe$isRegistered(HatchRole.RESEARCH_TABLE_CELESTIAL) && pe$roleEnabled(HatchRole.RESEARCH_TABLE_CELESTIAL));
    }

    /**
     * Loads one held research note into role 56's input slot - the only route into it this wave, since the row ships no
     * window. The port owns the rule ({@code MTEHatchHeavenlyResearchPort#pe$isResearchNote}), so this only decides that the
     * click is the row's; a stack that is not a note falls through to the windows below.
     */
    private boolean pe$heavenlyInsert(EntityPlayer player) {
        final MTEHatchHeavenlyResearchPort port = pe$roleEnabled(HatchRole.RESEARCH_TABLE_CELESTIAL)
            ? pe$heavenlyPort() : pe$heavenlyPortIfAny();
        if (port == null || !port.pe$insert(player)) return false;
        pe$publishHeavenlyStatus(getBaseMetaTileEntity());
        return true;
    }

    /**
     * Role 56's status line, published from the click as well as from the clock: the click's own answer must be on the next
     * packet instead of on the next second, which is the rule {@link #pe$publishPoolStatus} carries too.
     */
    private void pe$publishHeavenlyStatus(IGregTechTileEntity aBaseMetaTileEntity) {
        if (aBaseMetaTileEntity == null || !aBaseMetaTileEntity.isServerSide()) return;
        final MTEHatchHeavenlyResearchPort port = pe$heavenlyPortIfAny();
        if (port == null) return;
        final String status = port.functional() ? port.pe$statusText() : "";
        if (status.equals(pe$heavenlyStatus)) return;
        pe$heavenlyStatus = status;
        pe$publishDescription(aBaseMetaTileEntity);
    }

    /**
     * <b>Role 51's one-click self check:</b> every area this block cannot serve, said in the chat of the player who asked
     * ({@code MTEHatchViolentMoonPort#pe$dumpAreas}). The click is the only trigger - there is no timer and no log line
     * behind this - and it costs nothing while role 51 is off or was never created, so every other role's sneak click
     * keeps its meaning and {@link #pe$openRolePanel} still opens on the same click.
     */
    private void pe$reportViolentMoon(EntityPlayer player) {
        final MTEHatchViolentMoonPort moon = pe$roleEnabled(HatchRole.VIOLENT_MOON) ? pe$violentMoonPort()
            : pe$violentMoonPortIfAny();
        if (moon != null && moon.functional()) moon.pe$dumpAreas(player);
    }

    /**
     * <b>角色 65 的手灌：普通右键把手里<b>整枚</b>的 GT/IC2 流体单元倒进本方块该角色的罐里，并返还等量空单元。</b>
     *
     * <p><b>为什么这条路必须排在 {@link #pe$manualInsert} 之前。</b>一枚灌装单元在角色 2 眼里就是一块普通材料：它没有
     * 声明任何 Forge 工具类，{@link #pe$manualInsert} 会把它当成 4x4 格子里的一个物品收下，流体和单元一起消失。
     * {@code onRightclick} 因此把这一条放在角色 2 那一行<b>上面</b>，顺序就是规则。</p>
     *
     * <p><b>为什么只认 GT/IC2 的灌装单元。</b>判据不是"能挤出流体"，而是"挤完之后能还回一个空容器"——两者都由 GT 自己的
     * 灌装容器表回答（{@code GTUtility.getFluidForFilledItem} / {@code getContainerForFilledItem} 的第二个参数传
     * {@code false}，即不看 Forge 的 {@code IFluidContainerItem}）。TimeWatch 蒸汽罐、Volcanite/Evertide 护身符这类
     * {@code IFluidContainerItem} 排空是<b>原地改 NBT</b>，没有"返还空单元"这个动作，所以它们在这一行就出局，点击照旧
     * 落到后面的分支。</p>
     *
     * <p><b>为什么流体量不写常量。</b>单元与单元的容量不同：流体单元 1,000 mB、熔融金属单元 144 mB、压缩空气单元
     * 2,000 mB，唯一的真实来源是 {@code FluidStack.amount}（{@code GTUtility.java:2039-2044} 从那张表里读出来的）。
     * 写死 1000 会让熔融金属多倒 6 倍、压缩空气少倒一半，而且不报错。整枚数与单次上限的全部算术在
     * {@link PeFluidCellPour#cellsToPour} 里，并有 {@code PeFluidCellPourTest} 钉住需求里那两个数字。</p>
     *
     * <p><b>只做一次罐。</b>单次右键的总量上限是<b>一个罐</b>的容量（{@link MTEHatchManualFluidInputPort#PE_TANK_CAPACITY}
     * = 12,800,000 mB），不是一枚单元：罐里剩下的空间决定这一次倒几枚，倒满就停，下一次右键落在下一个罐上。</p>
     *
     * <p><b>只在服务端。</b>{@code onRightclick} 开头已经把非 {@code EntityPlayerMP} 全部退回 {@code super}，
     * 所以走到这里的每一次点击都是服务端的，客户端既不会开罐也不会掉出空单元。</p>
     *
     * @return whether the click belonged to this row, i.e. whether fluid was poured. {@code false} for "no such role",
     *         "not a filled cell", "no tank left" and "not even one whole cell fits", and every one of those leaves the
     *         click to the branches below unchanged.
     */
    private boolean pe$manualFluidCellInsert(EntityPlayer player) {
        // 角色 65 没注册、没打开、或者这块方块根本没有罐（红物质/泛银河的 pe$manualFluidSlots() 是 0）时，这一下点击
        // 不属于它：false 让后面的分支原样继续。
        if (!pe$isRegistered(HatchRole.MANUAL_FLUID_INPUT)) return false;
        // 创建型取用器，理由与 pe$manualInsert 的注释相同：玩家刚把角色打开时机器还没重查结构，端口还不存在。
        final MTEHatchManualFluidInputPort port = pe$manualFluidInputPort();
        if (port == null || !port.functional()) return false;
        final int hand = player.inventory.currentItem;
        final ItemStack held = player.inventory.getCurrentItem();
        if (held == null || held.stackSize <= 0) return false;
        // 第二个参数 false = 只查 GT 的灌装容器表，不看 Forge 的 IFluidContainerItem（理由见方法注释）。
        final net.minecraftforge.fluids.FluidStack content = GTUtility.getFluidForFilledItem(held, false);
        if (content == null || content.getFluid() == null || content.amount <= 0) return false;
        // 没有空容器可还 = 不是"会变成空单元的那类物品"，这条点击不是本行的。
        final ItemStack empty = GTUtility.getContainerForFilledItem(held, false);
        if (empty == null) return false;
        final int tank = pe$fluidCellTargetTank(port, content);
        if (tank < 0) return false;
        final net.minecraftforge.fluids.FluidStack stored = port.pe$tank(tank);
        final int room = MTEHatchManualFluidInputPort.PE_TANK_CAPACITY - (stored == null ? 0 : stored.amount);
        final int cells = PeFluidCellPour.cellsToPour(
            room,
            MTEHatchManualFluidInputPort.PE_TANK_CAPACITY,
            held.stackSize,
            content.amount);
        if (cells <= 0) return false;
        // <b>这一次真倒了多少 mB。</b>不是 poured.amount——那是灌完之后罐里的总量（原存量 + 本次），拿它去填「已灌入
        // %s mB」这句文案，罐里原本 12,799,000、这一下只倒 1,000 时会报成 12,800,000。每枚多少 mB 只有
        // content.amount 知道（1,000 / 144 / 2,000…），所以本次量 = 整枚数 × 每枚 mB。乘出来用 long：cells 最多
        // 12,800,000、content.amount 最小 1，乘积本来就被 cellsToPour 的第三个上限夹在 PE_TANK_CAPACITY 之内，用 long
        // 只是不让它在任何输入下先溢出成负数。
        final long pouredMb = (long) cells * content.amount;
        // 先灌进罐，再从手里扣掉那几枚，最后还空单元：被扣掉的单元一定有流体进了罐，反过来罐里也不会多出一枚手里
        // 没扣过的量。罐内总量按罐的容量夹一次：room = 容量 - 存量 已经保证不越界，这里只是让"+ 之后必定还在 int 里"
        // 这件事不依赖那句推导。
        final int beforeFill = stored == null ? 0 : stored.amount;
        final net.minecraftforge.fluids.FluidStack poured = stored == null ? content.copy() : stored.copy();
        poured.amount = (int) Math.min(MTEHatchManualFluidInputPort.PE_TANK_CAPACITY, beforeFill + pouredMb);
        port.pe$setTank(tank, poured);
        port.markDirty();
        player.inventory.decrStackSize(hand, cells);
        final ItemStack empties = empty.copy();
        empties.stackSize = cells;
        // 背包放得下就进背包（它会自己按上限拆格），放不下的部分掉在方块中心（与 pe$dropDimensionMarkerOnBreak
        // 同一个落点），并按合法堆叠分块——一次右键可以还 12,800 枚，整叠丢一个实体是非法堆叠。
        player.inventory.addItemStackToInventory(empties);
        if (empties.stackSize > 0) pe$dropAsLegalStacks(empties);
        player.addChatMessage(
            new ChatComponentTranslation(
                "pe.gt.manual_fluid.cell_poured",
                (int) pouredMb,
                poured.getLocalizedName(),
                cells));
        return true;
    }

    /**
     * 把一叠放不进背包的空单元掉在地上，<b>按合法堆叠分块</b>（落点是方块中心，服务端专用——调用方已经在服务端）。
     *
     * <p><b>为什么不能整叠丢一次。</b>一个 {@code EntityItem} 就是一个物品堆，一次右键最多还 12,800 枚；原版上限是 64，
     * 堆叠超上限的实体落地后拾取只会拿走一部分、余量留在地上，别的模组（管道、收集器）看到它也会各自出错。</p>
     *
     * <p><b>上限取自哪里，为什么不是写死 64。</b>取自这一叠自己报的 {@code ItemStack#getMaxStackSize()}，再与原版 64
     * 取小：单元通常是 64 堆叠，但容器物品里确实有上限更小的一类，用物品自己报的数字才不会给某一种单元造出超上限实体；
     * 反过来若某个物品报的数字大于原版上限，64 那一侧负责把它压回合法值。{@code Math.max(1, ...)} 只是不让一个荒谬的
     * 0 把循环变成死循环——服务端主线程上一个死循环比少掉一次更糟。</p>
     */
    private void pe$dropAsLegalStacks(ItemStack stack) {
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        final World world = base == null ? null : base.getWorld();
        if (world == null) return;
        final int perItem = Math.max(1, Math.min(stack.getMaxStackSize(), 64));
        int left = stack.stackSize;
        while (left > 0) {
            final ItemStack piece = stack.copy();
            piece.stackSize = Math.min(perItem, left);
            left -= piece.stackSize;
            world.spawnEntityInWorld(
                new EntityItem(
                    world,
                    base.getXCoord() + 0.5D,
                    base.getYCoord() + 0.5D,
                    base.getZCoord() + 0.5D,
                    piece));
        }
    }

    /**
     * 这一次右键倒进哪个罐：<b>第一个装着同种流体且还有空间</b>的罐，没有就<b>第一个空罐</b>，都没有答 {@code -1}。
     *
     * <p>顺序不是随意的：先找同种流体（哪怕它在 25 个罐的中间）才不会把一种流体摊到每一个空罐里各一点点，而 GT 的
     * 配方检查要的是一罐够量。跳过已经满了的同种罐，正是为了让"这一罐满了"继续往下一个同种罐走。</p>
     */
    private static int pe$fluidCellTargetTank(MTEHatchManualFluidInputPort port,
        net.minecraftforge.fluids.FluidStack content) {
        final int tanks = port.pe$tankCount();
        for (int i = 0; i < tanks; i++) {
            final net.minecraftforge.fluids.FluidStack there = port.pe$tank(i);
            if (there == null || there.amount <= 0) continue;
            if (there.amount >= MTEHatchManualFluidInputPort.PE_TANK_CAPACITY) continue;
            if (there.isFluidEqual(content)) return i;
        }
        for (int i = 0; i < tanks; i++) {
            final net.minecraftforge.fluids.FluidStack there = port.pe$tank(i);
            if (there == null || there.amount <= 0) return i;
        }
        return -1;
    }

    /**
     * Loads one held stack into role 2's manual region, which is the only route to those slots this wave has: the block
     * opens its own windows and a container page for them is a GUI change, which this wave may not make. The slot grid is
     * the port's ({@link MTEHatchManualInputPort#pe$insert}), so the same rules as every GT hatch apply - one type per
     * slot, a stack limit per slot.
     *
     * <p><b>Tools keep their own right click.</b> A wrench, a screwdriver, a data stick and every other item that declares
     * Forge tool classes are left alone, so a player can still configure or dismantle the block while the role is on; only
     * plain material is taken, and it is taken from the hand through the inventory slot so a partly loaded stack stays
     * consistent.</p>
     *
     * @return whether something was loaded, i.e. whether the click was consumed
     */
    private boolean pe$manualInsert(EntityPlayer player) {
        // The creating getter, not the lazy one: a player who has just switched the role on may load material before the
        // machine re-checks its structure, and the port holds nothing but its own slot array until the next attach.
        if (!pe$isRegistered(HatchRole.MANUAL_INPUT_4X4)) return false;
        final MTEHatchManualInputPort port = pe$manualInputPort();
        if (!port.functional()) return false;
        final int hand = player.inventory.currentItem;
        final ItemStack held = player.inventory.getCurrentItem();
        if (held == null || held.stackSize <= 0) return false;
        if (pe$isToolLike(held)) return false;
        final int moved = port.pe$insert(held);
        if (moved <= 0) return false;
        player.inventory.decrStackSize(hand, moved);
        return true;
    }

    /**
     * The one definition of "this stack is a tool, not material": GT's meta tools (wrench, soft mallet, screwdriver, ...),
     * every item that declares Forge tool classes, and the data stick, which GT itself treats as a tool in a player's hand.
     *
     * <p>Both callers read it - the right click in {@link #onRightclick} and the manual insert in {@link #pe$manualInsert}
     * - so a rule added here cannot reach one route and miss the other.</p>
     */
    private static boolean pe$isToolLike(ItemStack held) {
        if (held == null || held.stackSize <= 0) return false;
        if (held.getItem() instanceof MetaGeneratedTool) return true;
        final Set<String> classes = held.getItem()
            .getToolClasses(held);
        if (classes != null && !classes.isEmpty()) return true;
        return ItemList.Tool_DataStick.isStackEqual(held, false, true);
    }

    /**
     * Loads one held stack into the catalyst port of the role this block has registered - the same "hold it and click"
     * route as {@link #pe$manualInsert}, for the same reason: the two catalyst hosts read a port that is not a world tile,
     * so nothing else would ever fill it.
     *
     * <p>The two catalyst families belong to two different machines, so a block carries at most one of the two roles; the
     * port itself decides whether it takes the stack ({@code MTEHatchCatalystPort.pe$insert} answers 0 for a non-catalyst
     * and for a second type, {@code MTEHatchBulkCatalystPort.pe$insert} for a second type), and a refused stack leaves the
     * click to the windows below.</p>
     *
     * @return whether something was loaded, i.e. whether the click was consumed
     */
    private boolean pe$catalystInsert(EntityPlayer player) {
        final HatchRole role = pe$isRegistered(HatchRole.CATALYST) ? HatchRole.CATALYST
            : pe$isRegistered(HatchRole.BULK_CATALYST) ? HatchRole.BULK_CATALYST : null;
        if (role == null) return false;
        final int hand = player.inventory.currentItem;
        final ItemStack held = player.inventory.getCurrentItem();
        if (held == null || held.stackSize <= 0) return false;
        // The one rule, not a second copy of it: the right click above already sends every tool away before it gets here.
        if (pe$isToolLike(held)) return false;
        final int moved = role == HatchRole.CATALYST ? pe$catalystPort().pe$insert(held)
            : pe$bulkCatalystPort().pe$insert(held);
        if (moved <= 0) return false;
        player.inventory.decrStackSize(hand, moved);
        return true;
    }

    /**
     * Loads one held stack into the data port of whichever data role this block carries - the same "hold it and click"
     * route as {@link #pe$manualInsert} and {@link #pe$catalystInsert}, and for the same reason: both hosts read a port
     * that is not a world tile, so nothing else would ever fill it (role 12's orbs and its orb-selecting circuit, role
     * 13's data sticks).
     *
     * <p>The two data families belong to different machines, so a block carries at most one of the two roles. Each port
     * decides for itself whether it takes the stack ({@link MTEHatchDataOrbPort#pe$insert} answers 0 for anything that
     * is neither a data orb nor an integrated circuit, {@link MTEHatchDataAccessPort#pe$insert} for anything that is not
     * a data stick), and a refused stack leaves the click to the windows below - which is also why no tool check is
     * repeated here: a wrench is refused by both ports by type.</p>
     *
     * <p><b>A different circuit is a swap, not a second slot.</b> The orb repository owns exactly one circuit slot and
     * this wave adds no window to take a circuit out of again, so a player who right-clicks with another setting would
     * otherwise be stuck with the first one for good. The old circuit is therefore taken out first and handed back
     * through the inventory (dropped on the ground when it does not fit), and only then is the new one loaded.</p>
     *
     * @return whether something was loaded, i.e. whether the click was consumed
     */
    private boolean pe$dataInsert(EntityPlayer player) {
        final boolean orbRole = pe$isRegistered(HatchRole.DATA_ORB);
        final boolean accessRole = pe$isRegistered(HatchRole.DATA_ACCESS);
        if (!orbRole && !accessRole) return false;
        final int hand = player.inventory.currentItem;
        final ItemStack held = player.inventory.getCurrentItem();
        if (held == null || held.stackSize <= 0) return false;
        if (orbRole && held.getItem() instanceof ItemIntegratedCircuit) {
            final MTEHatchDataOrbPort port = pe$dataOrbPort();
            // Only while the role is on: a switched-off role must not take anything, not even out of the block.
            final ItemStack there = port.functional() ? port.pe$circuit() : null;
            if (there != null && !GTUtility.areStacksEqual(there, held)) {
                final ItemStack old = port.pe$takeCircuit();
                if (old != null && !player.inventory.addItemStackToInventory(old)) {
                    player.dropPlayerItemWithRandomChoice(old, false);
                }
            }
        }
        // Both roles can be registered on one block, and the two ports take different stacks, so each is asked in turn:
        // the first that accepts decides the click.
        int moved = 0;
        if (orbRole) moved = pe$dataOrbPort()
            .pe$insert(held);
        if (moved <= 0 && accessRole) moved = pe$dataAccessPort()
            .pe$insert(held);
        if (moved <= 0) return false;
        player.inventory.decrStackSize(hand, moved);
        return true;
    }

    /**
     * Role 3 holds no material, so breaking the block cannot void any: the window is settled one last time so that a
     * consumption GregTech made in the tick the block was broken is still paid for, and the declarations themselves are
     * types, which cost the network nothing. The manual region is deliberately not touched - that material is the player's
     * own, and GregTech's hatches lose their contents when they are broken.
     *
     * <p>This is the block's last call, which is why the reactor trio's binding is released here as well (see
     * {@link #pe$releaseReactorBinding}): the bridge drops an entry on its own only 400 ticks - twenty seconds - after the
     * last {@code pe$refresh}, and a broken block never sends one again.</p>
     */
    @Override
    public void onBlockDestroyed() {
        // Only a block that carries a bee row owns a population record, and the cleanup is what creates that record on first
        // touch (PeBeeWorldData#pe$get registers an absent one): asking on every role block's break would write an empty
        // projecte_bee_nests entry into a world that never had a nest (P8).
        if (pe$supportsRole(HatchRole.BEE_EDEN_RED) || pe$supportsRole(HatchRole.BEE_PARADISE_PAN)) pe$forgetBeeNest();
        final MTEHatchStockingInputPort stocking = pe$stockingInputPortIfAny();
        if (stocking != null) stocking.pe$settlePending();
        // 工业转化桌：拆掉的工业仓室也要把坐标从 NEI 那一页的登记表里划掉。拆毁的方块不会再 tick，而
        // pe$refreshIndustrialMode 只在翻页的那一刻动作——少这一句，它那 27 格样板会一直挂在所有玩家的页面上，
        // 直到下一次有人动别的样板区。服务端才做：客户端那一侧的方块从来没有登记过。
        pe$detachIndustrialOnBreak();
        pe$dropDimensionMarkerOnBreak();
        // 组网：这台方块不再存在，成员表里也要划掉。挂在拆毁钩子上而不是 invalidate()——区块卸载只是"暂时看不见"，
        // 那一侧照旧由存档恢复后的 join 接回来（见 loadNBTData）。
        if (pe$nyarFreq != 0) PeNyarNet.pe$leave(pe$nyarFreq, this);
        super.onBlockDestroyed();
        pe$releaseReactorBinding();
    }

    /**
     * 拆方块时把角色 15 的维度标记掉出来（PLAN §0.3 第 2 条：标记不在 {@code mInventory} 里，GT 不会替它掉落）。
     *
     * <p><b>为什么挂在 {@link #onBlockDestroyed()}。</b>与 {@link #pe$releaseReactorBinding()} 同一个钩子：它只在这块
     * 方块真的不再存在时跑（被挖掉、炸掉、被替换），而"仅离开世界"的区块卸载走的是 {@code invalidate()}——那里掉东西
     * 会把标记丢进虚空。同一条规矩也解释了为什么这里不碰 {@code mInventory}：那一份 GT 自己会掉。</p>
     *
     * <p><b>为什么掉的是副本、而且掉完要清格。</b>实体 {@code EntityItem} 会持有这一叠并在落地后写出它的数量，
     * 而适配器里那一份还要被 {@code loadNBTData}/{@code saveNBTData} 读到窗口关闭之后；掉一份 {@code copy()} 就把
     * 两边的所有权分开。清格不是可选的：方块已经没了，不清的话同一段 tick 里 {@code pe$dimensionMarker()}
     * 还可能被别的路径问到，客户端也会在下一包之前继续画着它。</p>
     *
     * <p><b>为什么用 {@link EntityItem} + {@code spawnEntityInWorld} 而不是 {@code World#dropItem}。</b>后者的重载在
     * 1.7.10 只按 {@code double} 收坐标，而本类手里的坐标是 {@code int}/{@code short}；显式构造实体是把"掉在哪"
     * 写清楚（方块中心 +0.5，与玩家挖掉方块时的落点同一条），也不依赖那个被 Forge 标成过时的重载。</p>
     *
     * <p>守卫照 {@link #pe$detachIndustrialOnBreak()}：只有服务端、底座方块实体还在时才掉——客户端拆方块也会走到这里，
     * 而客户端掉出来的实体没有任何意义。</p>
     */
    private void pe$dropDimensionMarkerOnBreak() {
        final ItemStack marker = pe$dimensionMarker();
        if (marker == null) return;
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || base.isClientSide()) return;
        final World world = base.getWorld();
        if (world == null) return;
        // 掉在方块自己的格子里（与 GT 掉 mInventory 的口径一致）：玩家挖掉的是这一格，标记也就落在这一格的中心。
        world.spawnEntityInWorld(
            new EntityItem(
                world,
                base.getXCoord() + 0.5D,
                base.getYCoord() + 0.5D,
                base.getZCoord() + 0.5D,
                marker.copy()));
        pe$dimensionMarkerSlot.setInventorySlotContents(PeDimensionMarkerSlot.PE_INDEX, null);
    }

    /** {@link #onBlockDestroyed} 的工业那一半：只在这座方块确实处于工业态时问一次，别的方块一个字节都不多走。 */
    private void pe$detachIndustrialOnBreak() {
        if (!pe$industrialCapable() || !pe$industrialMode()) return;
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || base.isClientSide() || base.getWorld() == null) return;
        PeIndustrialPatternBook.pe$detach(base.getWorld(), base.getXCoord(), base.getYCoord(), base.getZCoord());
    }

    /**
     * <b>D10: a broken nest takes its population with it.</b> The rows live in the save, keyed by {@code dim:x,y,z}
     * ({@link PeBeeWorldData}), so without this call a save would accumulate the coordinates of nests that no longer exist -
     * and a nest rebuilt on the same spot would inherit a population it never bred.
     *
     * <p>Guarded three ways, because this runs while the block is being torn down: no base tile (already gone), no world or
     * not a {@link WorldServer} (a client-side break of a block that never ticks anyway), and no record yet (a nest that
     * was never used, or a save that has not created {@link PeBeeWorldData} at all). None of them is an error, and none may
     * throw into the removal.</p>
     */
    private void pe$forgetBeeNest() {
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        final World world = base == null ? null : base.getWorld();
        if (!(world instanceof WorldServer)) return;
        try {
            final PeBeeWorldData data = PeBeeWorldData.pe$get((WorldServer) world);
            if (data != null) {
                data.pe$delete(
                    world.provider.dimensionId,
                    base.getXCoord(),
                    base.getYCoord(),
                    base.getZCoord());
            }
        } catch (Throwable t) {
            PEDiagnostics.note("MTEHatchProjectEBase.pe$forgetBeeNest", t);
        }
    }

    /**
     * <b>Tells the bridge this block is done</b>, instead of leaving the binding to run out its own twenty second lease
     * ({@code PeI2ReactorLink.REFRESH_TIMEOUT}, 400 ticks). Without this call an overclock, a shutdown or a heat cap
     * keeps acting on the reactor - and keeps the fourth column sized - for the rest of that lease after the block is
     * broken, because nothing else ever reports the block gone.
     *
     * <p><b>Why the public contract.</b> The bridge's revoke is {@code pe$forget}, which is private and lives in a file
     * this class does not own. {@code pe$refresh(..., on = false)} is documented there as equivalent to unbinding and
     * ends in the same {@code pe$unbind(hatchKey)}, and it is idempotent: a second call finds no entry and returns.</p>
     *
     * <p><b>Why {@link #onBlockDestroyed()} and not {@code invalidate()}.</b> The destruction hook is the narrow one -
     * it runs as the block stops existing (broken, exploded, replaced) and the tick returns there for nothing else. The
     * invalidate half of a tile entity's teardown is not that narrow in this version: a tile entity that is merely
     * leaving the world with its chunk is torn down through it too, and dropping the binding there would take the
     * protection away from a hatch that still exists and needs it back when the chunk returns.</p>
     *
     * <p><b>Why nothing here can break the removal.</b> The bridge answers a block with no base tile entity with a null
     * key and wraps its own body in a {@code catch (Throwable)}; the guard below makes a failure on this side of the
     * call harmless as well, so a bridge that throws costs a diagnostic line and nothing else.</p>
     */
    private void pe$releaseReactorBinding() {
        pe$reactorReleased = true;
        try {
            PeI2ReactorLink.pe$refresh(this, PeI2ReactorLink.MODE_NONE, false, 0, false);
        } catch (Throwable t) {
            PEDiagnostics.note("MTEHatchProjectEBase.pe$releaseReactorBinding", t);
        }
    }

    @Override
    public String[] getInfoData() {
        final AENetworkProxy proxy = getProxy();
        final List<String> lines = new ArrayList<>();
        lines.add(
            StatCollector.translateToLocal("pe.gt.hatch.info.state") + ": "
                + (!GTHatchConfig.enabled() ? StatCollector.translateToLocal("pe.gt.hatch.info.disabled")
                    : proxy == null ? StatCollector.translateToLocal("pe.gt.hatch.info.no_proxy")
                        : isActive() ? StatCollector.translateToLocal("pe.gt.hatch.info.online")
                            : StatCollector.translateToLocal("pe.gt.hatch.info.offline")));
        final MTEHatchPatternInputPort port = pe$patternPortIfAny();
        if (port != null && pe$isRegistered(HatchRole.PATTERN_INPUT)) {
            lines.add(
                StatCollector.translateToLocal("pe.gt.hatch.info.patterns") + ": " + port.pe$installedCount() + "/"
                    + port.pe$patternCount());
        }
        for (HatchRole role : pe$supportedRoles()) {
            lines.add(
                role.displayName(pe$loreBlock()) + ": " + StatCollector.translateToLocal(pe$stateKey(role)));
        }
        return lines.toArray(new String[0]);
    }

    /** Which of the three states a role is in; shared by the info text and the GUI rows. */
    public final String pe$stateKey(HatchRole role) {
        if (pe$isOn(role)) return "pe.gt.hatch.state.active";
        return pe$isRegistered(role) ? "pe.gt.hatch.state.idle" : "pe.gt.hatch.state.unset";
    }

    /**
     * The one server side entry that opens the pattern bus container, shared by the right click and by the role panel's
     * button ({@code PEGTHatchNetwork.OpenRequestHandler}). Everything is checked here, in this order, because a
     * container built for a block that cannot back it would be a window over nothing: server side, the block's own tile
     * (never a packet's coordinates), then the role - registered <b>and</b> switched on - and finally the reach.
     *
     * <p><b>角色 15 的维度标记格不在这里。</b>那一格住在方块自己的集气仓页面
     * （{@link Constants#PEGT_GAS_CHAMBER_GUI}，入口是 {@link #PE_OP_OPEN_GAS_CHAMBER}），所以样板窗口不再有"角色 1
     * 关着也要能开"的第二入口：这道门禁就是原来那一条，一个字节不变。</p>
     */
    public final boolean pe$openPatternGui(EntityPlayer player) {
        if (!(player instanceof EntityPlayerMP)) return false;
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || base.isClientSide() || base.getWorld() == null) return false;
        final MTEHatchPatternInputPort port = pe$patternPortIfAny();
        final boolean patternBus = port != null && pe$isRegistered(HatchRole.PATTERN_INPUT) && port.functional();
        if (!patternBus) return false;
        // Eight blocks, the same reach the hatch's other windows use (PEGTHatchNetwork:36 PE_MAX_DISTANCE_SQ).
        if (player.getDistanceSq(base.getXCoord() + 0.5D, base.getYCoord() + 0.5D, base.getZCoord() + 0.5D) > 64.0D) {
            return false;
        }
        // Forge's open: the server builds the container through GuiHandler.getServerGuiElement and the client gets the
        // id, so the window id and both containers come from one place (AEBlock:275 opens its terminals the same way).
        player.openGui(PECore.instance, Constants.PEGT_PATTERN_GUI, base.getWorld(), base.getXCoord(), base.getYCoord(),
            base.getZCoord());
        return true;
    }

    /**
     * 角色 15 的<b>集气仓页面</b>：服务端唯一开这一页的入口，只由 {@link #PE_OP_OPEN_GAS_CHAMBER} 的分派调用
     * （按钮在角色 15 面板上，见 {@code PEGTHatchClient#pe$requestGasChamber}）。写法照 {@link #pe$openPatternGui}：
     * 先确认是服务端、方块还在世界里，再确认本方块支持角色 15、玩家在 8 格（64 平方格）内，最后走 Forge 的开窗。
     *
     * <p><b>为什么门禁不问角色开关、也不问注册位。</b>这一页是方块自己的读数台（容量/气路/存量/维度）与方块自己持有的
     * 那一格维度标记；标记格存在的意义正是"玩家随时能放进/取出"，而 GT 的结构检查与角色开关都可能还没发生。所以只问
     * {@code pe$supportsRole(HatchRole.AIR_INTAKE)}——三档都支持，暗/红两档只是页面上没有那一格（
     * {@code PEGTHatchGuiHandler#pe$dimensionMarkerInventory} 答 {@code null}）。</p>
     *
     * <p>坐标一律取方块自己底座上的，不取调用方的数：{@code openGui} 的 x/y/z 会被 Forge 原样回传到两侧
     * {@code GuiHandler}，一处写错就是给另一格方块开窗。</p>
     */
    public final boolean pe$openGasChamber(EntityPlayer player) {
        if (!(player instanceof EntityPlayerMP)) return false;
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || base.isClientSide() || base.getWorld() == null) return false;
        if (!pe$supportsRole(HatchRole.AIR_INTAKE)) return false;
        // Eight blocks, the same reach every window of this line uses (PEGTHatchNetwork PE_MAX_DISTANCE_SQ).
        if (player.getDistanceSq(base.getXCoord() + 0.5D, base.getYCoord() + 0.5D, base.getZCoord() + 0.5D) > 64.0D) {
            return false;
        }
        player.openGui(
            PECore.instance,
            Constants.PEGT_GAS_CHAMBER_GUI,
            base.getWorld(),
            base.getXCoord(),
            base.getYCoord(),
            base.getZCoord());
        return true;
    }

    /**
     * 角色 63 的地下油田页面：服务端唯一开这一页的入口，只由 {@link #PE_OP_OPEN_OIL_FIELD} 的分派调用。写法照
     * {@link #pe$openGasChamber}：方块、坐标与距离全部从这一侧重新解，包里那三个数字一个都不用。
     *
     * <p>门禁只有"本块支持角色 63"——那一格耗材是方块自己的（{@link PeOilFieldFuelSlot}），不需要 GT 的注册位，也不需要
     * 角色已经开着：玩家先放料、再开角色，是这一页存在的顺序。</p>
     */
    public final boolean pe$openOilFieldPage(EntityPlayer player) {
        if (!(player instanceof EntityPlayerMP)) return false;
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || base.isClientSide() || base.getWorld() == null) return false;
        if (!pe$supportsRole(HatchRole.OIL_FIELD_GUARD)) return false;
        if (player.getDistanceSq(base.getXCoord() + 0.5D, base.getYCoord() + 0.5D, base.getZCoord() + 0.5D) > 64.0D) {
            return false;
        }
        player.openGui(
            PECore.instance,
            Constants.PEGT_OIL_FIELD_GUI,
            base.getWorld(),
            base.getXCoord(),
            base.getYCoord(),
            base.getZCoord());
        return true;
    }

    /**
     * The one server side entry that opens the role panel, shared by the sneak right click ({@link #onRightclick}) and
     * by the pattern bus container's "back" button ({@code PEGTHatchNetwork.PageHandler}). The panel is a client screen
     * with no container of its own, so opening it is one packet carrying the state it prints; both role masks and the
     * ME numbers are read here, on the server, because none of them exists on the client.
     */
    public final boolean pe$openRolePanel(EntityPlayer player) {
        if (!(player instanceof EntityPlayerMP)) return false;
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || base.isClientSide() || base.getWorld() == null) return false;
        // The player is asking what is going on now, so the last reason is dropped: a stale one would outlive the click
        // that caused it. Pushed as well, because the panel prints the client tile's copy and nothing else replaces it.
        if (!pe$statusKey.isEmpty()) {
            pe$statusKey = "";
            base.issueTileUpdate();
        }
        PEGTHatchNetwork.requestOpen(
            (EntityPlayerMP) player,
            base.getXCoord(),
            base.getYCoord(),
            base.getZCoord(),
            pe$registeredRoles,
            pe$activeRoles,
            pe$supportedRoleMask(),
            // The ME numbers come along with the open packet: the ME output pane has no other way to learn them, and a
            // second request/answer pair just for a status line would cost a packet per page flip. Role 16's parameter
            // travels with it for the same reason - the panel prints and adjusts it, and this method is also the answer
            // to the adjust operation (it re-pushes the whole panel, see PEGTHatchNetwork.RoleHandler).
            pe$meLinkState(),
            pe$meCacheCount(),
            pe$requiredComputation(),
            pe$debugComputation(),
            pe$harmonyTime,
            pe$harmonyChance,
            pe$childInherit,
            // The submodule section: how full the exclusion list is, and the rows themselves. Built here because only the
            // server knows a controller and its list (see pe$moduleRows), and it travels with every re-push, so the panel
            // never keeps a list of its own that the server has moved on from.
            pe$childExcludeCount(),
            pe$moduleRows(),
            // Roles 31 and 32's parameters, on the same rule as the two numbers above: the panel prints them and edits
            // them, and this method is also the answer to every edit, so one packet carries both the question and the
            // answer (see PEGTHatchNetwork.SetBeamParameterHandler).
            pe$beamEnergy(),
            pe$beamFocus(),
            pe$beamPhotonMode,
            pe$beamParticle,
            pe$beamFrequency(),
            pe$beamObserverFrequency(),
            // The five PCB grants, on the rule the two numbers above follow: only this side holds them, the pane is
            // drawn from them, and this method is also the answer to every purchase (role 57's operation).
            pe$pcbUpgrades(),
            // The ten parameters, on that same rule and in the same packet: the pane prints them, the click that moves one
            // is answered here, and the two words are PePcbParams' packing - this side is the only one that stores them.
            pe$pcbParams.pe$wireA(),
            pe$pcbParams.pe$wireB(),
            // Role 57's pane prints the My/Mt/Mc/eta line of the width the machine really runs at, and the width is the
            // controller's ({@code PePcbHost.pe$wUm}) rather than the block's - only this side can resolve it. Zero when
            // no host answers, which the panel draws as the formula's default width and says so.
            PEGTHatchNetwork.pe$packWUm(PePcbHost.pe$wUm(pe$host())),
            // The three facts of that pane a client cannot derive: this block's flag policy, whether it carries the
            // celestial switch and whether that switch is on (see pe$pcbExtra).
            pe$pcbExtra());
        return true;
    }

    /**
     * The ME side of this block, packed for the GUI's ME output pane: proxy present ({@link #PE_ME_PROXY}), powered
     * ({@link #PE_ME_POWERED}) and online ({@link #PE_ME_ONLINE}). All three live on the server, which is why they
     * travel with the open packet instead of being derived on the client.
     */
    public final int pe$meLinkState() {
        final AENetworkProxy proxy = getProxy();
        if (proxy == null) return 0;
        int state = PE_ME_PROXY;
        if (proxy.isPowered()) state |= PE_ME_POWERED;
        if (isActive()) state |= PE_ME_ONLINE;
        return state;
    }

    /**
     * Item types the ME output bus is holding for the network; shown against {@link #PE_MAX_CACHED_STACKS}.
     *
     * <p>An O(1) read ({@code ItemList.java:174-176} -> the set's own size), which is what lets the two outside readers
     * pay for it per recipe check: {@code PeGtHatchRoleMixin} (:333) calls this before every
     * {@code canDumpItemToME()} answer. It counts types, so it says nothing about how much is inside them - an entry
     * may hold more than a {@code long} (see {@link #pe$absorb}).</p>
     */
    public final int pe$meCacheCount() {
        return pe$itemCache == null ? 0 : pe$itemCache.size();
    }

    // ---------------------------------------------------------------- persistence and sync

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        aNBT.setTag("peExactInputRecovery", pe$recovery.save());
        aNBT.setInteger("peHarmonyTime", pe$harmonyTime);
        aNBT.setInteger("peHarmonyChance", pe$harmonyChance);
        aNBT.setInteger(NBT_HARMONY_PARALLEL, pe$harmonyParallel);
        aNBT.setBoolean(NBT_HARMONY_SPACETIME, pe$harmonySpacetime);
        // 组网频率：非 0 才写，缺键就是"未填"，正是这一行之前所有存档的状态（见 NBT_NYAR_FREQ）。
        if (pe$nyarFreq != 0) aNBT.setInteger(NBT_NYAR_FREQ, pe$nyarFreq);
        final NBTTagList outputCache = new NBTTagList();
        if (pe$itemCache != null) {
            for (IAEItemStack entry : pe$itemCache) {
                if (entry.getStackSize() <= 0L) continue;
                final NBTTagCompound saved = new NBTTagCompound();
                entry.writeToNBT(saved);
                saved.setByteArray("peExactRemainder", pe$overflowOf(entry).toByteArray());
                outputCache.appendTag(saved);
            }
        }
        aNBT.setTag("peOutputLedger", outputCache);
        // Both masks go through the one codec, one NBT key per word: the width is HatchRole.words(), so nothing here has to
        // know how many words a mask is (HatchRole.pe$writeMask).
        HatchRole.pe$writeMask(aNBT, NBT_REGISTERED_ROLES, pe$registeredRoles);
        HatchRole.pe$writeMask(aNBT, NBT_ACTIVE_ROLES, pe$activeRoles);
        // Role 36's two parameters, and the marker that keeps the detached rows' default from being applied twice: this
        // save holds the player's answer for the IC2 reactor trio, so the next load must take that answer as it stands
        // (see NBT_DETACHED_SEED - this one line is the "switched off stays switched off" half of pe$detached).
        aNBT.setInteger(NBT_REACTOR_THRESHOLD, pe$reactorThresholdPercent);
        aNBT.setBoolean(NBT_REACTOR_OVERCLOCK, pe$reactorOverclock);
        aNBT.setBoolean(NBT_DETACHED_SEED, true);
        // 只有武装过才写这个键：键"存在"就是"这一行已经自己开过"，所以从没见过主仪式石的方块不留键、以后还能武装。
        if (pe$starArmed) aNBT.setBoolean(NBT_STAR_ARMED, true);
        if (pe$altarArmed) aNBT.setBoolean(NBT_ALTAR_ARMED, true);
        aNBT.setBoolean(NBT_STRUCTURE_CHECK_NEEDED, pe$structureCheckNeeded);
        final MTEHatchPatternInputPort port = pe$patternPortIfAny();
        if (port != null) {
            final NBTTagCompound pattern = new NBTTagCompound();
            port.pe$writeToNBT(pattern);
            aNBT.setTag(NBT_PATTERN_INPUT, pattern);
            // The NC ledger is the host's, exactly as on GT's own crafting input (GtCraftingInputNcMixin writes it at the
            // host's top level): one key, "peNcSlotLease", read back by the same tile.
            port.pe$lease()
                .writeToNBT(aNBT);
        }
        // 两个血魔法端口的库存是子 MTE 的，底座方块实体不会替它们存：不写这一段，样板与输入槽会在重载后整片消失。
        final MTEHatchBloodInputPort bloodInput = pe$bloodInputPortIfAny();
        if (bloodInput != null) aNBT.setTag(NBT_BLOOD_INPUT, pe$saveSlots(bloodInput.mInventory));
        final MTEHatchBloodPatternPort bloodPattern = pe$bloodPatternPortIfAny();
        if (bloodPattern != null) aNBT.setTag(NBT_BLOOD_PATTERN, pe$saveSlots(bloodPattern.mInventory));
        // 碎星祭品总线同理：它的 64 个格子也是子 MTE 的库存，不写这一句，总线上的祭品在重载后会整片消失。
        final MTEHatchStarInputPort starInput = pe$starInputPortIfAny();
        if (starInput != null) aNBT.setTag(NBT_STAR_INPUT, pe$saveSlots(starInput.mInventory));
        // Role 50: the flower count is a plain int on this block (one key, written only while there is something to write),
        // and the materials are the child MTE's slots - a child MTE is never saved by the base tile itself.
        if (pe$daisies > 0) aNBT.setInteger(NBT_DAISY_COUNT, pe$daisies);
        final MTEHatchDaisyFieldPort daisyMaterials = pe$daisyMaterialPortIfAny();
        if (daisyMaterials != null) {
            // The pass clock rides inside this same tag: the port writes no NBT of its own and its accumulator is a
            // multi-second count, so a chunk unloaded inside one period would otherwise restart the pass every time.
            final NBTTagCompound daisyTag = pe$saveSlots(daisyMaterials.mInventory);
            daisyTag.setInteger(NBT_DAISY_TICKS, daisyMaterials.pe$accumulatorTicks());
            aNBT.setTag(NBT_DAISY_MATERIALS, daisyTag);
        }
        // Roles 58/59 are two child MTEs of the same kind: the slots are this class's to write (a child MTE is never saved
        // by the base tile) and the panel state is the nest's own, so one compound holds both and the port stays the owner
        // of what the numbers mean.
        final MTEHatchEdenPort eden = pe$edenPortIfAny();
        if (eden != null) {
            final NBTTagCompound edenTag = pe$saveSlots(eden.mInventory);
            eden.pe$writeState(edenTag);
            aNBT.setTag(NBT_BEE_EDEN_PORT, edenTag);
        }
        final MTEHatchParadisePort paradise = pe$paradisePortIfAny();
        if (paradise != null) {
            final NBTTagCompound paradiseTag = pe$saveSlots(paradise.mInventory);
            paradise.pe$writeState(paradiseTag);
            aNBT.setTag(NBT_BEE_PARADISE_PAN, paradiseTag);
        }
        // Row 49: the port holds both real item groups (the katar and the ingots) and the loot it rolled but has not handed
        // to the ME output yet. The remainder is the only one of the three that is not derivable from the inventory, which
        // is why the port writes and reads it itself - and the status line is not saved at all, because it is derived: the
        // twenty-tick mirror rebuilds it after a reload just like the seven other lines (see NBT_GAIA_STATUS).
        final MTEHatchGaiaNightmarePort gaia = pe$gaiaPortIfAny();
        if (gaia != null) {
            aNBT.setTag(NBT_GAIA_INVENTORY, pe$saveSlots(gaia.mInventory));
            gaia.pe$writePending(aNBT);
        }
        // Rows 44-46: five counts, two caches and the fuel buffer, each written only while it is not 0 - so "the key is
        // absent" and "nothing is there" stay one fact and an old save loads as five zeroes. The two ports of row 45 are
        // child MTEs and are written only while they exist, for the reason NBT_DAISY_MATERIALS records.
        if (pe$vacuumDaybloom > 0) aNBT.setInteger(NBT_VACUUM_DAYBLOOM, pe$vacuumDaybloom);
        if (pe$vacuumNightshade > 0) aNBT.setInteger(NBT_VACUUM_NIGHTSHADE, pe$vacuumNightshade);
        if (pe$vacuumMana > 0) aNBT.setInteger(NBT_VACUUM_MANA, pe$vacuumMana);
        if (pe$endoflameFlowers > 0) aNBT.setInteger(NBT_ENDOFLAME_FLOWERS, pe$endoflameFlowers);
        if (pe$dandelifeonFlowers > 0) aNBT.setInteger(NBT_DANDELIFEON_FLOWERS, pe$dandelifeonFlowers);
        if (pe$overgrowthSeeds > 0) aNBT.setInteger(NBT_OVERGROWTH_SEEDS, pe$overgrowthSeeds);
        if (pe$endoflameMana > 0) aNBT.setInteger(NBT_ENDOFLAME_MANA, pe$endoflameMana);
        if (pe$endoflameFuel > 0) aNBT.setInteger(NBT_ENDOFLAME_FUEL, pe$endoflameFuel);
        // Row 45's refuel template rides inside the port's own tag, beside the slots: one key per port, so the port's
        // "what do I stock from" survives a save even when the port is empty (MTEHatchBotaniaManaPort#NBT_TEMPLATE).
        final MTEHatchBotaniaManaPort fuelPort = pe$fuelPortIfAny();
        if (fuelPort != null) {
            final NBTTagCompound fuelTag = pe$saveSlots(fuelPort.mInventory);
            fuelPort.pe$writeTemplate(fuelTag);
            aNBT.setTag(NBT_ENDOFLAME_FUEL_PORT, fuelTag);
        }
        final MTEHatchBotaniaManaPort cellPort = pe$cellPortIfAny();
        if (cellPort != null) {
            // The round clock rides inside this same tag, for the reason the daisy clock records beside NBT_DAISY_TICKS.
            final NBTTagCompound cellTag = pe$saveSlots(cellPort.mInventory);
            cellTag.setInteger(NBT_DANDELIFEON_TICKS, pe$dandelifeonTicks);
            cellPort.pe$writeTemplate(cellTag);
            aNBT.setTag(NBT_DANDELIFEON_CELL_PORT, cellTag);
        }
        // Role 51 is one port for both halves - the machine slots and every machine's pattern area - so one tag carries the
        // whole thing, written only while the port exists (a child MTE is never saved by the base tile itself).
        final MTEHatchViolentMoonPort violentMoon = pe$violentMoonPortIfAny();
        if (violentMoon != null) aNBT.setTag(NBT_VIOLENT_MOON_INVENTORY, pe$saveSlots(violentMoon.mInventory));
        // Roles 47/48 are one port as well - one 3x9 area on the red matter block, two on the celestial one - so one tag
        // carries every pattern, written only while the port exists (a child MTE is never saved by the base tile itself).
        final MTEHatchAlchemyPatternPort alchemy = pe$alchemyPortIfAny();
        if (alchemy != null) aNBT.setTag(NBT_ALCHEMY_INVENTORY, pe$saveSlots(alchemy.mInventory));
        // 工业转化桌的 27 格样板区是同一个形状（§3.3 item 8）：一个没有角色位的子 MTE，所以只有这个键能让它活过一次
        // 重载；桌已经拆走的存档也照写不误——那是玩家放进去过的样板，不能因为桌没了就消失。
        final MTEHatchIndustrialPort industrialForSave = pe$industrialPortIfAny();
        if (industrialForSave != null) {
            final NBTTagCompound industrialTag = pe$saveSlots(industrialForSave.mInventory);
            // 放大倍数与那 27 格写在同一个复合标签里（同一个 NBT 键）：端口是子 MTE，方块的存档是它唯一的落盘路径。
            industrialForSave.pe$writeToNBT(industrialTag);
            aNBT.setTag(NBT_INDUSTRIAL_PATTERNS, industrialTag);
        }
        // Roles 52/53 are one port each as well - the header slots of every area followed by its pattern grid - so one tag per
        // port carries the workbench, the wand or the node, the crucibles and every pattern (see NBT_ARCANE_INVENTORY).
        final MTEHatchThaumcraftArcanePort arcanePort = pe$arcanePortIfAny();
        if (arcanePort != null) aNBT.setTag(NBT_ARCANE_INVENTORY, pe$saveSlots(arcanePort.mInventory));
        final MTEHatchThaumcraftCruciblePort cruciblePort = pe$cruciblePortIfAny();
        if (cruciblePort != null) aNBT.setTag(NBT_CRUCIBLE_INVENTORY, pe$saveSlots(cruciblePort.mInventory));
        // Role 54's port is a child MTE as well, and its two counters are not slots: one compound carries the nine structure
        // slots, the pattern area, both counters and the last status line, written only while the port exists.
        final MTEHatchInfusionMatrixPort infusionPort = pe$infusionPortIfAny();
        if (infusionPort != null) {
            final NBTTagCompound infusionTag = pe$saveSlots(infusionPort.mInventory);
            infusionPort.pe$writeToNBT(infusionTag);
            aNBT.setTag(NBT_INFUSION_INVENTORY, infusionTag);
        }
        // Role 56's port is the same shape: one compound carries the note slot, the pattern area, the bound node's four keys
        // and the last status line, written only while the port exists.
        final MTEHatchHeavenlyResearchPort heavenlyPortForSave = pe$heavenlyPortIfAny();
        if (heavenlyPortForSave != null) {
            final NBTTagCompound heavenlyTag = pe$saveSlots(heavenlyPortForSave.mInventory);
            heavenlyPortForSave.pe$writeToNBT(heavenlyTag);
            aNBT.setTag(NBT_HEAVENLY_INVENTORY, heavenlyTag);
        }
        // Role 55's port is the same shape: one compound carries its item slot, its five state bits and the last status line,
        // written only while the port exists.
        final MTEHatchNodeAnchorPort nodeAnchorForSave = pe$nodeAnchorPortIfAny();
        if (nodeAnchorForSave != null) {
            final NBTTagCompound nodeAnchorTag = pe$saveSlots(nodeAnchorForSave.mInventory);
            nodeAnchorForSave.pe$writeToNBT(nodeAnchorTag);
            aNBT.setTag(NBT_NODE_ANCHOR_INVENTORY, nodeAnchorTag);
        }
        // The mana pool binding, written only while it is a binding: the three keys are absent on an unbound block, which
        // is exactly what a save written before this infrastructure existed carries, so both load as "unbound"
        // (see NBT_POOL_X). Nothing else about the binding is saved - the mana itself is Botania's tile, not this block's.
        if (pe$poolY >= 0) {
            aNBT.setInteger(NBT_POOL_X, pe$poolX);
            aNBT.setInteger(NBT_POOL_Y, pe$poolY);
            aNBT.setInteger(NBT_POOL_Z, pe$poolZ);
        }
        // The machine binding is written on the same rule and under its own three keys (see NBT_MACHINE_X): absent while
        // unbound, which is what every save written before it existed carries.
        if (pe$machineY >= 0) {
            aNBT.setInteger(NBT_MACHINE_X, pe$machineX);
            aNBT.setInteger(NBT_MACHINE_Y, pe$machineY);
            aNBT.setInteger(NBT_MACHINE_Z, pe$machineZ);
        }
        // Both new ports write into a child tag of their own: the fluid output's parent writes its payload - cached
        // fluids, the fluid lock, the cache size - at the top level of whatever tag it is handed, and the block's own
        // keys - the AE2 node written just below above all - have to stay unambiguous.
        final MTEHatchOutputMEPort meOutput = pe$meOutputHatchPortIfAny();
        if (meOutput != null) {
            final NBTTagCompound fluidOutput = new NBTTagCompound();
            meOutput.saveNBTData(fluidOutput);
            aNBT.setTag(NBT_ME_OUTPUT_HATCH, fluidOutput);
        }
        final MTEHatchMufflerPort muffler = pe$mufflerPortIfAny();
        if (muffler != null) {
            final NBTTagCompound mufflerTag = new NBTTagCompound();
            muffler.saveNBTData(mufflerTag);
            aNBT.setTag(NBT_MUFFLER, mufflerTag);
        }
        // Roles 2 and 3 keep their slots in their own compounds: a port is not a world tile, so nothing in the MTE NBT
        // chain would ever save the player's material (role 2) or the declared types and caps (role 3).
        final MTEHatchManualInputPort manual = pe$manualInputPortIfAny();
        if (manual != null) {
            final NBTTagCompound manualTag = new NBTTagCompound();
            manual.pe$writeToNBT(manualTag);
            aNBT.setTag(NBT_MANUAL_INPUT, manualTag);
        }
        final MTEHatchStockingInputPort stocking = pe$stockingInputPortIfAny();
        // The other end of the gate in loadNBTData: a block that does not declare row 3 writes no key for it, so a stale
        // key from a save written before this wave is dropped instead of being carried forward forever. A block that does
        // declare it saves exactly as before, switch on or off, which is the rule every sibling port follows: nothing the
        // player loaded is voided by flipping a switch.
        if (stocking != null && pe$supportsRole(HatchRole.DUAL_INPUT_ME)) {
            final NBTTagCompound stockingTag = new NBTTagCompound();
            stocking.pe$writeToNBT(stockingTag);
            aNBT.setTag(NBT_STOCKING_INPUT, stockingTag);
        }
        // Role 65's 25 tanks, for the same reason: a port is not a world tile, so nothing in the MTE NBT chain would save
        // the fluid a player pumped in.
        final MTEHatchManualFluidInputPort manualFluid = pe$manualFluidInputPortIfAny();
        if (manualFluid != null) {
            final NBTTagCompound manualFluidTag = new NBTTagCompound();
            manualFluid.pe$writeToNBT(manualFluidTag);
            aNBT.setTag(NBT_MANUAL_FLUID_INPUT, manualFluidTag);
        }
        // The catalyst of roles 10 and 11 is the player's material and carries its own durability damage, which the hosts
        // spend (MTEChemicalPlant.setDamage :682-684); nothing in the MTE NBT chain would save it, so the block does.
        final MTEHatchCatalystPort catalyst = pe$catalystPortIfAny();
        if (catalyst != null) {
            final NBTTagCompound catalystTag = new NBTTagCompound();
            catalyst.pe$writeToNBT(catalystTag);
            aNBT.setTag(NBT_CATALYST, catalystTag);
        }
        final MTEHatchBulkCatalystPort bulkCatalyst = pe$bulkCatalystPortIfAny();
        if (bulkCatalyst != null) {
            final NBTTagCompound bulkCatalystTag = new NBTTagCompound();
            bulkCatalyst.saveNBTData(bulkCatalystTag);
            aNBT.setTag(NBT_BULK_CATALYST, bulkCatalystTag);
        }
        // Roles 12 and 13 keep their slots in their own compounds for the same reason as every port above: a port is not
        // a world tile, so nothing in the MTE NBT chain would ever save the orbs, the orb-selecting circuit or the data
        // sticks the player loaded by hand.
        final MTEHatchDataOrbPort dataOrb = pe$dataOrbPortIfAny();
        if (dataOrb != null) {
            final NBTTagCompound dataOrbTag = new NBTTagCompound();
            dataOrb.pe$writeToNBT(dataOrbTag);
            aNBT.setTag(NBT_DATA_ORB, dataOrbTag);
        }
        final MTEHatchDataAccessPort dataAccess = pe$dataAccessPortIfAny();
        if (dataAccess != null) {
            final NBTTagCompound dataAccessTag = new NBTTagCompound();
            dataAccess.pe$writeToNBT(dataAccessTag);
            aNBT.setTag(NBT_DATA_ACCESS, dataAccessTag);
        }
        // Role 9 keeps the matrix, the selected cell, the mode and the last status it computed in its own compound for the same
        // reason as every port above: it is not a world tile, so nothing else would ever save them.
        final MTEHatchUncertaintyPort uncertainty = pe$uncertaintyPortIfAny();
        if (uncertainty != null) {
            final NBTTagCompound uncertaintyTag = new NBTTagCompound();
            uncertainty.pe$writeToNBT(uncertaintyTag);
            aNBT.setTag(NBT_UNCERTAINTY, uncertaintyTag);
        }
        // Roles 14, 15 and 17 keep their payload in their own compounds for the same reason as every port above: a port
        // is not a world tile, so nothing in the MTE NBT chain would ever save the water, the air or the packet. The
        // parent's own chain does the writing - the tank (MTEBasicTank.java:71-78, key "mFluid"), the cycle counters
        // (MTEHatchFluidGenerator.java:203-214) and the packet with its routing id (MTEHatchDataConnector.java:76-91).
        final MTEHatchReservoirPort reservoir = pe$reservoirPortIfAny();
        if (reservoir != null) {
            final NBTTagCompound reservoirTag = new NBTTagCompound();
            reservoir.saveNBTData(reservoirTag);
            aNBT.setTag(NBT_RESERVOIR, reservoirTag);
        }
        final MTEHatchAirIntakePort airIntake = pe$airIntakePortIfAny();
        if (airIntake != null) {
            final NBTTagCompound airIntakeTag = new NBTTagCompound();
            airIntake.saveNBTData(airIntakeTag);
            aNBT.setTag(NBT_AIR_INTAKE, airIntakeTag);
        }
        final MTEHatchWirelessOutputPort cloud = pe$cloudServerPortIfAny();
        if (cloud != null) {
            final NBTTagCompound cloudTag = new NBTTagCompound();
            cloud.saveNBTData(cloudTag);
            aNBT.setTag(NBT_CLOUD_SERVER, cloudTag);
        }
        // Role 16's parameter belongs to the block, not to the port: it is edited in the role panel, it survives a role
        // switch and it is what the port asks the owner's cloud for (see NBT_REQUIRED_COMPUTATION). The port's own tag is
        // written next to it for its pending packet only; the value inside it is a mirror and is re-read from this key on
        // load.
        aNBT.setLong(NBT_REQUIRED_COMPUTATION, pe$requiredComputation);
        // Role 18's parameter is the block's for the same reason, and the port has nothing of its own to write: its packet
        // is rebuilt from this number on the first tick after a load (see MTEHatchDebugDataPort#pe$tick).
        aNBT.setLong(NBT_DEBUG_COMPUTATION, pe$debugComputation);
        // Role 27's parameter is the block's for the same reason, and it is written with setInteger: milli-units fit an int,
        // and the field only ever holds a grid value (see NBT_SPECTRAL_EXPONENT), so no float and no rounding is involved on
        // either side of the save.
        aNBT.setInteger(NBT_SPECTRAL_EXPONENT, pe$spectralExponent);
        // Role 27's order is the block's for the same reason, and it is one int slot: the two levels are a choice of
        // formula and nothing else, so the number is written as it stands and clamped on the way back in.
        aNBT.setInteger(NBT_SPECTRAL_ORDER, pe$spectralOrder);
        // Role 24's slot is the block's for the same reason, and the key is written only while the slot holds something:
        // a block that never filled it saves exactly the tag the previous build wrote, and an absent key loads as an
        // empty slot (see NBT_ASTRAL_ARRAYS).
        if (pe$astralArrays > 0) aNBT.setInteger(NBT_ASTRAL_ARRAYS, pe$astralArrays);
        // Roles 61/62's slots are the block's for the same reason, and both go through the one writer the description
        // packet also calls (pe$writeBioVatSlots), so the tag a save accepts and the tag the panel reads are the same shape.
        pe$writeBioVatSlots(aNBT);
        // 角色 63 的耗材槽与节拍：与上面同一个规矩，方块自己持有、GT 的底座方块实体不会替它存（见 pe$writeOilField）。
        pe$writeOilField(aNBT);
        // 角色 15 的维度标记格：与上面几行同一个规矩——方块自己持有的一格（PeDimensionMarkerSlot）不在 mInventory
        // 里，所以 GT 的底座方块实体不会替它存；写口与描述包共用同一个方法（见 pe$writeDimensionMarker）。
        pe$writeDimensionMarker(aNBT);
        // 角色 15 的气路模式：非 0 才写，所以没碰过这一行的方块存出来的标签与上一版逐字节相同，缺键读回来就是气态
        // （NBT_AIR_MODE）。三档各自独立存，换方块不会互相影响。
        if (pe$airMode != PeAirIntakeRules.PE_AIR_MODE_DEFAULT) aNBT.setInteger(NBT_AIR_MODE, pe$airMode);
        // Roles 31 and 32's parameters are the block's as well - a port has no state of its own for them, and the frequency
        // is what the claim is filed under. Each key is written only while it differs from the default, so a block that
        // never touched either row saves exactly the tag the previous build wrote and an absent key loads as the default
        // the field starts with (the same rule as NBT_ASTRAL_ARRAYS above).
        if (pe$beamEnergy != PE_BEAM_ENERGY_DEFAULT) aNBT.setInteger(NBT_BEAM_ENERGY, pe$beamEnergy);
        if (pe$beamFocus != PE_BEAM_FOCUS_DEFAULT) aNBT.setInteger(NBT_BEAM_FOCUS, pe$beamFocus);
        if (pe$beamPhotonMode != PE_BEAM_PHOTON_DEFAULT) aNBT.setBoolean(NBT_BEAM_PHOTON, pe$beamPhotonMode);
        if (pe$beamFrequency != PE_BEAM_FREQUENCY_DEFAULT) aNBT.setInteger(NBT_BEAM_FREQUENCY, pe$beamFrequency);
        if (pe$beamObserverFrequency != PE_BEAM_FREQUENCY_DEFAULT) {
            aNBT.setInteger(NBT_BEAM_OBSERVER_FREQUENCY, pe$beamObserverFrequency);
        }
        if (pe$beamParticle != PE_BEAM_PARTICLE_DEFAULT) aNBT.setInteger(NBT_BEAM_PARTICLE, pe$beamParticle);
        // Role 29's claim is the block's as well, and the key is written only while something is claimed, so a block that
        // never touched the row saves exactly the tag the previous build wrote - and a block that cleared its claim leaves
        // no stale key behind either.
        if (!pe$secondSelfMap.isEmpty()) aNBT.setString(NBT_SECOND_SELF_MAP, pe$secondSelfMap);
        aNBT.setBoolean(NBT_CHILD_INHERIT, pe$childInherit);
        // The excluded submodules, written only while the list is non-empty: a block that never excluded one saves exactly
        // the tag the previous build wrote, and an absent key loads as "nothing excluded" (see NBT_CHILD_EXCLUDE).
        if (pe$childExclude.length > 0) aNBT.setIntArray(NBT_CHILD_EXCLUDE, pe$childExclude);
        final MTEHatchWirelessInputPort cloudClient = pe$cloudClientPortIfAny();
        if (cloudClient != null) {
            final NBTTagCompound cloudClientTag = new NBTTagCompound();
            cloudClient.saveNBTData(cloudClientTag);
            aNBT.setTag(NBT_CLOUD_CLIENT, cloudClientTag);
        }
        // Role 8's three parameters: one set of keys for the whole line, written here so no tier can forget its own.
        aNBT.setInteger(NBT_MAINTENANCE_PERCENT, pe$maintenancePercent);
        aNBT.setBoolean(NBT_MAINTENANCE_LOCK, pe$maintenanceLock);
        aNBT.setInteger(NBT_MAINTENANCE_LOCK_TICKS, pe$maintenanceLockTicks);
        // The five PCB grants, for the same reason the three above live here: one set of keys for the whole line.
        PePcbState.write(aNBT, pe$pcbUpgrades);
        // The ten parameters of the same line, on the same rule: one set of named keys, written by the class that owns
        // their domain, so no tier and no reader can hold a second copy of what a key means.
        pe$pcbParams.pe$writeToNBT(aNBT);
        // The target list this block carries, shared by roles 64 and 66, one entry per target with its own filter area.
        // Written only when it exists: an absent key is "nothing bound", which is what a freshly placed block has. The four
        // legacy single-target keys are written as well by pe$writeWirelessBinding (target 0), so a rollback to the
        // single-target build still reads a working binding instead of nothing.
        pe$writeWirelessBinding(aNBT);
        // The two caches. A port is not a world tile, so nothing in the MTE NBT chain would save the 121 slots or the 25
        // tanks, and the material GT had already handed over would be voided by a chunk unload - the same rule as
        // NBT_MANUAL_INPUT above.
        if (pe$wirelessSendPort instanceof MTEHatchWirelessSendPort) {
            final NBTTagCompound sendBus = new NBTTagCompound();
            ((MTEHatchWirelessSendPort) pe$wirelessSendPort).pe$writeToNBT(sendBus);
            aNBT.setTag(NBT_WIRELESS_SEND_BUS, sendBus);
        }
        if (pe$wirelessSendHatchPort instanceof MTEHatchWirelessSendHatchPort) {
            final NBTTagCompound sendHatch = new NBTTagCompound();
            ((MTEHatchWirelessSendHatchPort) pe$wirelessSendHatchPort).pe$writeToNBT(sendHatch);
            aNBT.setTag(NBT_WIRELESS_SEND_HATCH, sendHatch);
        }
        final AENetworkProxy proxy = getProxy();
        if (proxy != null) proxy.writeToNBT(aNBT);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        pe$terminalPatternChanged();
        // 组网频率先读：下面几条端口恢复路径都可能问 pe$nyarActive()，读到未夹紧的旧值会让它们答错。
        // 缺键的存档落在 0（"未填"），也就是这一行之前的行为。
        pe$nyarFreq = PeNyarNet.pe$clamp(aNBT.getInteger(NBT_NYAR_FREQ));
        // The binding first, because both caches below are restored into ports that do not need it and a reader of the
        // binding (the panel, the delivery tick) must never see the position of a save that is still loading. An absent
        // key is "nothing bound"; a negative dimension other than the sentinel is a real one (the nether is -1).
        // The target list, or - for a save written before multi-target support - the four legacy ints as one target with a
        // default filter area (see pe$readWirelessBinding for why that migration is the user's rule and what it costs).
        pe$readWirelessBinding(aNBT);
        // A saved tag proves the port existed, so it is created even when the role mask was cleared afterwards: dropping
        // the items or the fluid a machine already produced because a switch was flipped would void them - the rule of
        // every port above. A block that carries no such row (a red matter or pan-galactic hatch with a tag written by a
        // hand-edited save) simply gets no port, and the tag is dropped on the next save.
        if (aNBT.hasKey(NBT_WIRELESS_SEND_BUS) && pe$wirelessSendPort() instanceof MTEHatchWirelessSendPort) {
            ((MTEHatchWirelessSendPort) pe$wirelessSendPort).pe$readFromNBT(aNBT.getCompoundTag(NBT_WIRELESS_SEND_BUS));
        }
        if (aNBT.hasKey(NBT_WIRELESS_SEND_HATCH) && pe$wirelessSendHatchPort() instanceof MTEHatchWirelessSendHatchPort) {
            ((MTEHatchWirelessSendHatchPort) pe$wirelessSendHatchPort)
                .pe$readFromNBT(aNBT.getCompoundTag(NBT_WIRELESS_SEND_HATCH));
        }
        pe$recovery = PeBatchOutputs.load(aNBT.getCompoundTag("peExactInputRecovery"));
        pe$harmonyTime = aNBT.hasKey("peHarmonyTime") ? Math.max(1, aNBT.getInteger("peHarmonyTime")) : 128;
        pe$harmonyChance = aNBT.hasKey("peHarmonyChance")
            ? Math.max(0, Math.min(10000, aNBT.getInteger("peHarmonyChance"))) : 5000;
        // A tag written by an older build has no key at all, and that is the one case that must land on the default: a
        // missing ceiling is not "unlimited", it is "nobody chose one yet" (see PE_HARMONY_PARALLEL_DEFAULT).
        pe$harmonyParallel = PeAstralOverflow.clampParallel(
            aNBT.hasKey(NBT_HARMONY_PARALLEL) ? aNBT.getInteger(NBT_HARMONY_PARALLEL) : PE_HARMONY_PARALLEL_DEFAULT);
        // An absent key means on, the rule NBT_CHILD_INHERIT follows above: a save written by a build without this switch
        // must keep supplementing the successful part - which is exactly what it did - and only a save that wrote the key
        // can have switched the supplement off.
        pe$harmonySpacetime = !aNBT.hasKey(NBT_HARMONY_SPACETIME) || aNBT.getBoolean(NBT_HARMONY_SPACETIME);
        // The five PCB factory grants: one integer, no migration of its own, and an absent key is "nothing bought" - the
        // state every save written by a build without this module is in.
        pe$pcbUpgrades = PePcbState.read(aNBT);
        // The ten parameters: an absent key is the parameter's default, and a stored number is snapped onto its grid, so
        // a save written by a build without this module loads exactly the baseline the formula was balanced at.
        pe$pcbParams = PePcbParams.pe$readFromNBT(aNBT, pe$multiFlags());
        pe$itemCache = null;
        pe$overflow = null;
        final NBTTagList outputCache = aNBT.getTagList("peOutputLedger", 10);
        for (int i = 0; i < outputCache.tagCount(); i++) {
            final NBTTagCompound saved = outputCache.getCompoundTagAt(i);
            final IAEItemStack decoded = AEItemStack.loadItemStackFromNBT(saved);
            if (decoded == null || decoded.getStackSize() <= 0L) continue;
            pe$cache().add(decoded);
            final byte[] bytes = saved.getByteArray("peExactRemainder");
            if (bytes.length > 0) {
                final BigInteger remainder = new BigInteger(bytes);
                if (remainder.signum() > 0) pe$overflow().put(pe$cache().findPrecise(decoded), remainder);
            }
        }
        // The widened masks, read word by word: a key that is not there is an empty word, which is what a freshly placed
        // block carries (HatchRole.pe$readMask). Both read points - this one and onDescriptionPacket below - go through
        // that one codec, and pe$migrateRoles right after them clips whatever this block does not support.
        pe$registeredRoles = HatchRole.pe$readMask(aNBT, NBT_REGISTERED_ROLES);
        pe$activeRoles = HatchRole.pe$readMask(aNBT, NBT_ACTIVE_ROLES);
        pe$structureCheckNeeded = aNBT.getBoolean(NBT_STRUCTURE_CHECK_NEEDED);
        // Role 24's slot, clamped on the way in: a save written by a build with another cap, or a tag edited by hand,
        // must not be able to reach a band the formula does not have (see pe$threadsFor).
        pe$astralArrays = Math.max(0, Math.min(PE_ASTRAL_SLOT_CAP, aNBT.getInteger(NBT_ASTRAL_ARRAYS)));
        // Roles 61/62's slots, read by the parser the description packet shares: the stack really is the block's property
        // here, so this is the line that makes "put it in and it is still there next session" true.
        pe$readBioVatSlots(aNBT);
        // 角色 63 的耗材槽与节拍，读的解析器与写入那一行对称：缺键 = 空槽 + 没开始过的节拍（见 pe$readOilField）。
        pe$readOilField(aNBT);
        // 角色 15 的维度标记格，读的解析器与写入那一行对称：缺键 = 空槽 = 本键出现之前的行为；写进来的一叠再由
        // 适配器把数量夹到 1（PeDimensionMarkerSlot#setInventorySlotContents），手改的 64 枚标记不会撑大这一格。
        pe$readDimensionMarker(aNBT);
        // 角色 15 的气路模式，归一后再存：缺键 = 气态 = 本键出现之前的行为；手改的越界值只能收拾成缺省
        // （拒绝一个存档等于让方块带着坏数字活一辈子，见 PeAirIntakeRules#pe$normalizeAirMode）。
        pe$airMode = PeAirIntakeRules
            .pe$normalizeAirMode(aNBT.hasKey(NBT_AIR_MODE) ? aNBT.getInteger(NBT_AIR_MODE) : PeAirIntakeRules.PE_AIR_MODE_DEFAULT);
        // Role 36's two parameters, clamped on the way in for the reason every other stored parameter is: a tag written by
        // a build with another range, or edited by hand, must not reach a number the row's buttons cannot leave again. An
        // absent key is the default, which is what a block saved before the module existed has.
        pe$reactorThresholdPercent = pe$clampReactorThreshold(
            aNBT.hasKey(NBT_REACTOR_THRESHOLD) ? aNBT.getInteger(NBT_REACTOR_THRESHOLD) : PE_REACTOR_THRESHOLD_DEFAULT);
        pe$reactorOverclock = aNBT.getBoolean(NBT_REACTOR_OVERCLOCK);
        // 缺省即"没武装过"：没有这个键的存档（本行存在之前的存档）和新放的方块一样，见到主仪式石时还会武装一次。
        pe$starArmed = aNBT.getBoolean(NBT_STAR_ARMED);
        // 同一条规则：没有这个键就是"还没自己开过"，见到祭坛时还会开一次。
        pe$altarArmed = aNBT.getBoolean(NBT_ALTAR_ARMED);
        // Both masks are history while the supported set is the present, so the read point is where they are repaired - before
        // anything below builds a port or a host list out of the mask. Deliberately after the flag above, so a repair can raise it.
        // The argument is the detached rows' default: a tag without the marker predates the IC2 reactor trio (or never had
        // one, i.e. a block that was just placed), so the rows of pe$detachedSeedMask() are switched on for it - the phonon
        // row excepted - and a tag with the marker carries the player's own answer, including "all three off", which is
        // what makes a switched-off row stay off.
        pe$migrateRoles(!aNBT.hasKey(NBT_DETACHED_SEED));
        // A saved pattern tag proves the port existed, so it is created even when the role mask was cleared afterwards:
        // dropping a 240 slot pattern store because a switch was flipped would lose the player's patterns.
        if (aNBT.hasKey(NBT_PATTERN_INPUT)) {
            final MTEHatchPatternInputPort port = pe$patternPort();
            port.pe$readFromNBT(aNBT.getCompoundTag(NBT_PATTERN_INPUT));
            port.pe$lease()
                .readFromNBT(aNBT);
        }
        // A saved tag proves the port existed, so the port is recreated even when the role bit was cleared afterwards -
        // dropping a filled slot group because a switch was flipped would lose the player's items.
        if (aNBT.hasKey(NBT_BLOOD_INPUT)) {
            pe$loadSlots(pe$bloodInputPort().mInventory, aNBT.getCompoundTag(NBT_BLOOD_INPUT));
        }
        if (aNBT.hasKey(NBT_BLOOD_PATTERN)) {
            pe$loadSlots(pe$bloodPatternPort().mInventory, aNBT.getCompoundTag(NBT_BLOOD_PATTERN));
        }
        // 存档里有这一段就证明端口存在过：即使角色位后来被关掉，也要把端口和它的祭品一起还原，不能丢玩家的物品。
        if (aNBT.hasKey(NBT_STAR_INPUT)) {
            pe$loadSlots(pe$starInputPort().mInventory, aNBT.getCompoundTag(NBT_STAR_INPUT));
        }
        // Role 50: a save written before this row existed has no key, which reads as an empty field - the same rule the two
        // arm flags above follow - and the clamp keeps a save from a block with a bigger cap inside this block's own.
        pe$daisies = Math.max(0, Math.min(pe$daisyCap(), aNBT.getInteger(NBT_DAISY_COUNT)));
        // 存档里有这一段就证明端口存在过：即使角色位后来被关掉，也要把料和它的量一起还原，不能丢玩家的物品。
        if (aNBT.hasKey(NBT_DAISY_MATERIALS)) {
            final NBTTagCompound daisyTag = aNBT.getCompoundTag(NBT_DAISY_MATERIALS);
            final MTEHatchDaisyFieldPort daisyPort = pe$daisyMaterialPort();
            pe$loadSlots(daisyPort.mInventory, daisyTag);
            // 缺键就是本行加入前的旧存档，读作 0，和以前一模一样；有键就按本仓自己的周期夹住，见 pe$loadAccumulatorTicks。
            daisyPort.pe$loadAccumulatorTicks(daisyTag.getInteger(NBT_DAISY_TICKS),
                MTEHatchDaisyFieldPort.pe$periodTicks(pe$daisyCap(), pe$daisies));
        }
        // 存档里有这一段就证明端口存在过：即使角色位后来被关掉，也要把蜂和面板状态一起还原，不能丢玩家的东西。
        if (aNBT.hasKey(NBT_BEE_EDEN_PORT)) {
            final NBTTagCompound edenTag = aNBT.getCompoundTag(NBT_BEE_EDEN_PORT);
            final MTEHatchEdenPort eden = pe$edenPort();
            pe$loadSlots(eden.mInventory, edenTag);
            eden.pe$readState(edenTag);
        }
        // The same rule for the pan nest: its own key, its own port, its own slots.
        if (aNBT.hasKey(NBT_BEE_PARADISE_PAN)) {
            final NBTTagCompound paradiseTag = aNBT.getCompoundTag(NBT_BEE_PARADISE_PAN);
            final MTEHatchParadisePort paradise = pe$paradisePort();
            pe$loadSlots(paradise.mInventory, paradiseTag);
            paradise.pe$readState(paradiseTag);
        }
        // 存档里有这一段就证明端口存在过：即使角色位后来被关掉，也要把卡塔纳、两个锭和没交完的余料一起还原，不能丢玩家的东西。
        if (aNBT.hasKey(NBT_GAIA_INVENTORY)) {
            pe$loadSlots(pe$gaiaPort().mInventory, aNBT.getCompoundTag(NBT_GAIA_INVENTORY));
        }
        if (aNBT.hasKey(MTEHatchGaiaNightmarePort.NBT_PENDING)) pe$gaiaPort().pe$readPending(aNBT);
        // 行 49 的状态行不读：它是推导出来的（卡塔纳在不在、余料还剩多少），由二十 tick 的镜像重建成和其他七行一样的一份。
        // Rows 44-46, read symmetrically with the save above: an absent key reads as 0 through getInteger, and every count
        // is clamped into this build's cap, so a save from a block with a bigger field cannot load out of range and a save
        // written before these rows existed loads as "nothing there" without throwing.
        pe$vacuumDaybloom = PeManaVacuum.pe$clamp(aNBT.getInteger(NBT_VACUUM_DAYBLOOM), PeManaVacuum.PE_DAYBLOOM_CAP);
        pe$vacuumNightshade = PeManaVacuum.pe$clamp(aNBT.getInteger(NBT_VACUUM_NIGHTSHADE),
            PeManaVacuum.PE_NIGHTSHADE_CAP);
        pe$vacuumMana = PeManaVacuum.pe$addCache(0, aNBT.getInteger(NBT_VACUUM_MANA));
        pe$endoflameFlowers = PeEndoflameArray.pe$clamp(aNBT.getInteger(NBT_ENDOFLAME_FLOWERS),
            PeEndoflameArray.PE_ENDOFLAME_CAP);
        pe$dandelifeonFlowers = PeEndoflameArray.pe$clamp(aNBT.getInteger(NBT_DANDELIFEON_FLOWERS),
            PeEndoflameArray.PE_DANDELIFEON_CAP);
        pe$overgrowthSeeds = PeEndoflameArray.pe$clamp(aNBT.getInteger(NBT_OVERGROWTH_SEEDS),
            PeEndoflameArray.PE_SEED_CAP);
        pe$endoflameMana = PeEndoflameArray.pe$addCache(0, aNBT.getInteger(NBT_ENDOFLAME_MANA));
        pe$endoflameFuel = PeEndoflameArray.pe$clamp(aNBT.getInteger(NBT_ENDOFLAME_FUEL),
            PeEndoflameArray.PE_FUEL_CAP);
        // 存档里有这一段就证明端口存在过：即使角色位后来被关掉，也要把燃料和细胞块一起还原，不能丢玩家的物品。
        if (aNBT.hasKey(NBT_ENDOFLAME_FUEL_PORT)) {
            final NBTTagCompound fuelTag = aNBT.getCompoundTag(NBT_ENDOFLAME_FUEL_PORT);
            final MTEHatchBotaniaManaPort fuelPort = pe$fuelPort();
            pe$loadSlots(fuelPort.mInventory, fuelTag);
            // The refuel template, read from the same tag the slots came out of; an absent key is "nothing remembered".
            fuelPort.pe$readTemplate(fuelTag);
        }
        if (aNBT.hasKey(NBT_DANDELIFEON_CELL_PORT)) {
            final NBTTagCompound cellTag = aNBT.getCompoundTag(NBT_DANDELIFEON_CELL_PORT);
            final MTEHatchBotaniaManaPort cellPort = pe$cellPort();
            pe$loadSlots(cellPort.mInventory, cellTag);
            cellPort.pe$readTemplate(cellTag);
            // 缺键读作 0（旧存档，与新加入时完全一致），有键则夹进一轮的长度里，手改的存档既跳不过也提前不了这一轮。
            pe$dandelifeonTicks =
                Math.max(0, Math.min(PeEndoflameArray.PE_ROUND_TICKS, cellTag.getInteger(NBT_DANDELIFEON_TICKS)));
        }
        // 存档里有这一段就证明端口存在过：即使角色位后来被关掉，也要把机器和样板一起还原，不能丢玩家的物品。
        if (aNBT.hasKey(NBT_VIOLENT_MOON_INVENTORY)) {
            pe$loadSlots(pe$violentMoonPort().mInventory, aNBT.getCompoundTag(NBT_VIOLENT_MOON_INVENTORY));
        }
        // 存档里有这一段就证明端口存在过：即使角色位后来被关掉，也要把样板一起还原，不能丢玩家的物品。
        if (aNBT.hasKey(NBT_ALCHEMY_INVENTORY)) {
            pe$loadSlots(pe$alchemyPort().mInventory, aNBT.getCompoundTag(NBT_ALCHEMY_INVENTORY));
        }
        // 同一个规则给工业转化桌（§3.3 item 8）：存档里有这一段就证明端口存在过，所以桌已经拆走、配置已经关掉，样板也要
        // 还原——那是玩家放进去过的东西，不能丢。
        if (aNBT.hasKey(NBT_INDUSTRIAL_PATTERNS)) {
            final NBTTagCompound industrialTag = aNBT.getCompoundTag(NBT_INDUSTRIAL_PATTERNS);
            pe$loadSlots(pe$industrialPort().mInventory, industrialTag);
            // 放大倍数同一个复合标签：没有这个键的旧存档读回缺省值（10^18），而不是被读成 0 号倍率。
            pe$industrialPort().pe$readFromNBT(industrialTag);
        }
        // Same rule for roles 52/53: a tag proves the port existed, so the workbench, the wand or node, the crucibles and the
        // patterns are restored even if the row was switched off afterwards.
        if (aNBT.hasKey(NBT_ARCANE_INVENTORY)) {
            pe$loadSlots(pe$arcanePort().mInventory, aNBT.getCompoundTag(NBT_ARCANE_INVENTORY));
        }
        if (aNBT.hasKey(NBT_CRUCIBLE_INVENTORY)) {
            pe$loadSlots(pe$cruciblePort().mInventory, aNBT.getCompoundTag(NBT_CRUCIBLE_INVENTORY));
        }
        // Same rule for role 54, and the two counters ride in the same compound as the slots: a tag proves the port existed,
        // so the matrix, the stone, both counts and the last status line come back even if the row is off now.
        if (aNBT.hasKey(NBT_INFUSION_INVENTORY)) {
            final NBTTagCompound infusionTag = aNBT.getCompoundTag(NBT_INFUSION_INVENTORY);
            pe$loadSlots(pe$infusionPort().mInventory, infusionTag);
            pe$infusionPort().pe$readFromNBT(infusionTag);
        }
        // Same rule for role 56: the tag proves the port existed, so the note, the patterns, the binding and the status line
        // come back even if the row is off now. An absent binding flag loads as "unbound" (PeThaumcraftNodeLink#pe$read).
        if (aNBT.hasKey(NBT_HEAVENLY_INVENTORY)) {
            final NBTTagCompound heavenlyTag = aNBT.getCompoundTag(NBT_HEAVENLY_INVENTORY);
            pe$loadSlots(pe$heavenlyPort().mInventory, heavenlyTag);
            pe$heavenlyPort().pe$readFromNBT(heavenlyTag);
        }
        // Same rule for role 55: the tag proves the port existed, so the slot and the five bits come back even if the row is
        // off now. Its binding is role 56's and is restored by that port's own tag, which is the whole point of one binding per
        // block.
        if (aNBT.hasKey(NBT_NODE_ANCHOR_INVENTORY)) {
            final NBTTagCompound nodeAnchorTag = aNBT.getCompoundTag(NBT_NODE_ANCHOR_INVENTORY);
            pe$loadSlots(pe$nodeAnchorPort().mInventory, nodeAnchorTag);
            pe$nodeAnchorPort().pe$readFromNBT(nodeAnchorTag);
        }
        // The mana pool binding, read symmetrically with the save above: an absent y key is the unbound sentinel and loads
        // as "unbound" - no exception, no phantom position - and x/z are only read when y says there is a triple to read
        // them for. Any negative y is normalised to the sentinel right here instead of being trusted until the next tick:
        // the drop gate counts every negative as unbound, so a kept one would hold a phantom triple forever and the status
        // line would keep reporting a pool that does not exist. Normalised, the block is either a real triple or nothing,
        // x/z included.
        final int savedY = aNBT.hasKey(NBT_POOL_Y) ? aNBT.getInteger(NBT_POOL_Y) : PeBotaniaPool.PE_POOL_UNBOUND_Y;
        pe$poolY = savedY < 0 ? PeBotaniaPool.PE_POOL_UNBOUND_Y : savedY;
        pe$poolX = pe$poolY < 0 ? 0 : aNBT.getInteger(NBT_POOL_X);
        pe$poolZ = pe$poolY < 0 ? 0 : aNBT.getInteger(NBT_POOL_Z);
        // The machine triple, read with the same symmetry: an absent y key is the sentinel, any negative y is normalised
        // here, and x/z are only read when y says there is a triple to read them for.
        final int savedMachineY = aNBT.hasKey(NBT_MACHINE_Y) ? aNBT.getInteger(NBT_MACHINE_Y)
            : PeBotaniaReach.PE_MACHINE_UNBOUND_Y;
        pe$machineY = savedMachineY < 0 ? PeBotaniaReach.PE_MACHINE_UNBOUND_Y : savedMachineY;
        pe$machineX = pe$machineY < 0 ? 0 : aNBT.getInteger(NBT_MACHINE_X);
        pe$machineZ = pe$machineY < 0 ? 0 : aNBT.getInteger(NBT_MACHINE_Z);
        // A saved tag proves the port existed, so the port is created even when the role mask was cleared afterwards:
        // dropping the cache the player filled because a switch was flipped would void fluids (same rule as role 1).
        // The order matters: the fluid output's parent ends its load with getProxy().readFromNBT(tag), which parks that
        // tag as the proxy's pending node data (AENetworkProxy.readFromNBT :131-143). Reading the ports before this tile
        // reads its own proxy leaves the host's top level tag as the parked one, which is the tag the node has to be built
        // from.
        if (aNBT.hasKey(NBT_ME_OUTPUT_HATCH)) {
            final MTEHatchOutputMEPort fluidOutput = pe$meOutputHatchPort();
            // TEMP-DIAG: the getter answers null while diagSkipWave3Ports is on - no port, so nothing to load.
            if (fluidOutput != null) fluidOutput.loadNBTData(aNBT.getCompoundTag(NBT_ME_OUTPUT_HATCH));
        }
        if (aNBT.hasKey(NBT_MUFFLER)) {
            final MTEHatchMufflerPort muffler = pe$mufflerPort();
            if (muffler != null) muffler.loadNBTData(aNBT.getCompoundTag(NBT_MUFFLER));
        }
        // A saved tag proves the port existed, so it is created even when the role mask was cleared afterwards: dropping
        // the material a player loaded by hand, or the stock this hatch pulled out of the network, because a switch was
        // flipped would void items - the same rule as every port above.
        if (aNBT.hasKey(NBT_MANUAL_INPUT)) {
            pe$manualInputPort()
                .pe$readFromNBT(aNBT.getCompoundTag(NBT_MANUAL_INPUT));
        }
        // Role 3 is gone from the blocks that no longer declare it, and a save written before that still carries this
        // key. The getter creates the port unconditionally, so without this gate every load of such a save would rebuild
        // a port nothing can ever serve - and the save path would then write the key straight back, keeping it alive
        // forever. The gate asks what the block declares, not whether the switch is on: a block that still declares row
        // 3 keeps the player declared stock even with the switch off, which is the rule the comment above spells out.
        if (aNBT.hasKey(NBT_STOCKING_INPUT) && pe$supportsRole(HatchRole.DUAL_INPUT_ME)) {
            pe$stockingInputPort()
                .pe$readFromNBT(aNBT.getCompoundTag(NBT_STOCKING_INPUT));
        }
        // A saved tag proves the port existed, so it is created even when the role mask was cleared afterwards: dropping
        // the fluid a player pumped in because a switch was flipped would void it - the same rule as every port above. The
        // getter answers null on a block whose row is 0 wide, so the tag of a foreign block cannot build a 25-tank row.
        if (aNBT.hasKey(NBT_MANUAL_FLUID_INPUT)) {
            final MTEHatchManualFluidInputPort manualFluid = pe$manualFluidInputPort();
            if (manualFluid != null) manualFluid.pe$readFromNBT(aNBT.getCompoundTag(NBT_MANUAL_FLUID_INPUT));
        }
        // A saved tag proves the port existed, so it is created even when the role mask was cleared afterwards: dropping
        // the catalyst the player loaded because a switch was flipped would void items (the rule of every port above).
        if (aNBT.hasKey(NBT_CATALYST)) {
            pe$catalystPort()
                .pe$readFromNBT(aNBT.getCompoundTag(NBT_CATALYST));
        }
        if (aNBT.hasKey(NBT_BULK_CATALYST)) {
            pe$bulkCatalystPort()
                .loadNBTData(aNBT.getCompoundTag(NBT_BULK_CATALYST));
        }
        // A saved tag proves the port existed, so it is created even when the role mask was cleared afterwards: dropping
        // the orbs, the circuit or the sticks the player loaded because a switch was flipped would void items (the rule of
        // every port above).
        if (aNBT.hasKey(NBT_DATA_ORB)) {
            pe$dataOrbPort()
                .pe$readFromNBT(aNBT.getCompoundTag(NBT_DATA_ORB));
        }
        if (aNBT.hasKey(NBT_DATA_ACCESS)) {
            pe$dataAccessPort()
                .pe$readFromNBT(aNBT.getCompoundTag(NBT_DATA_ACCESS));
        }
        // A saved tag proves the port existed, so it is created even when the role mask was cleared afterwards (the rule of every
        // port above): the matrix the port computed its answer from must not be regenerated behind the player's back.
        if (aNBT.hasKey(NBT_UNCERTAINTY)) {
            pe$uncertaintyPort()
                .pe$readFromNBT(aNBT.getCompoundTag(NBT_UNCERTAINTY));
        }
        // The same rule for roles 14, 15 and 17: a saved tag proves the port existed, so it is created even when the role
        // mask was cleared afterwards - the water and the air already drawn are the reason, and dropping them because a
        // switch was flipped would void fluids. The parent's chain reads the tank and the counters back
        // (MTEBasicTank.java:76-78, MTEHatchFluidGenerator.java:209-214); a tag that carries neither simply leaves the port
        // empty, exactly like a freshly placed hatch.
        if (aNBT.hasKey(NBT_RESERVOIR)) {
            pe$reservoirPort()
                .loadNBTData(aNBT.getCompoundTag(NBT_RESERVOIR));
        }
        if (aNBT.hasKey(NBT_AIR_INTAKE)) {
            pe$airIntakePort()
                .loadNBTData(aNBT.getCompoundTag(NBT_AIR_INTAKE));
        }
        if (aNBT.hasKey(NBT_CLOUD_SERVER)) {
            pe$cloudServerPort()
                .loadNBTData(aNBT.getCompoundTag(NBT_CLOUD_SERVER));
        }
        // Role 16's parameter is read first and clamped, because every writer of it goes through the same clamp
        // (pe$applyFromGui); a tag written by an older build, or by hand, cannot leave the range. A block saved before the
        // key existed keeps the field's own default: getLong on a missing key answers 0, which the clamp would turn into
        // the minimum, i.e. a block that silently asks for one unit of computation instead of the stock 10000.
        if (aNBT.hasKey(NBT_REQUIRED_COMPUTATION)) {
            pe$requiredComputation = pe$clampComputation(aNBT.getLong(NBT_REQUIRED_COMPUTATION));
        }
        // Role 18's parameter: clamped on the way in like every other writer of it, and a block saved before the key
        // existed keeps the field's default rather than load's 0 (the same trap as the key above).
        if (aNBT.hasKey(NBT_DEBUG_COMPUTATION)) {
            pe$debugComputation = pe$clampDebugComputation(aNBT.getLong(NBT_DEBUG_COMPUTATION));
        }
        // Role 27's parameter is read through the snapper first, because every writer of it goes through that same snapper
        // (pe$applyFromGui): a tag written by an older build, or edited by hand, cannot carry a value outside
        // PE_SPECTRAL_EXPONENT_MIN..PE_SPECTRAL_EXPONENT_MAX into the formula, and it cannot carry a half-step value in
        // either. Both bounds are multiples of the grid, so the snap and the clamp agree whatever order they are applied in;
        // what they buy is the promise above, and it is two different repairs: 9999 lands on 1500 and 1 lands on 500,
        // instead of a power this block was never told to pay. A block saved before the key existed keeps the field's default:
        // getInteger on a missing key answers 0, which the snapper would turn into the minimum, i.e. a block that silently
        // pays 0.50 instead of the 1.25 it used to pay (the same trap as the two keys above).
        if (aNBT.hasKey(NBT_SPECTRAL_EXPONENT)) {
            pe$spectralExponent = PeHatchArithmetic.snapExponent(aNBT.getInteger(NBT_SPECTRAL_EXPONENT));
        }
        // Clamped like the exponent is snapped: an edited tag must not reach the formula as a third level. An absent key
        // keeps the default the field starts with, because a block that was just placed carries no tag at all.
        if (aNBT.hasKey(NBT_SPECTRAL_ORDER)) pe$spectralOrder = pe$clampSpectralOrder(aNBT.getInteger(NBT_SPECTRAL_ORDER));
        // Roles 31 and 32's parameters, each through its own clamp: a tag written by a build with another range, or edited
        // by hand, cannot carry a value outside the range a later stage will build a BeamInformation from. An absent key
        // keeps the default the field starts with, because getInteger would answer 0 and 0 is below every minimum here
        // (the same trap as the two keys above).
        if (aNBT.hasKey(NBT_BEAM_ENERGY)) pe$beamEnergy = pe$clampBeamEnergy(aNBT.getInteger(NBT_BEAM_ENERGY));
        if (aNBT.hasKey(NBT_BEAM_FOCUS)) pe$beamFocus = pe$clampBeamFocus(aNBT.getInteger(NBT_BEAM_FOCUS));
        if (aNBT.hasKey(NBT_BEAM_PHOTON)) pe$beamPhotonMode = aNBT.getBoolean(NBT_BEAM_PHOTON);
        if (aNBT.hasKey(NBT_BEAM_FREQUENCY)) pe$beamFrequency = pe$clampBeamFrequency(aNBT.getInteger(NBT_BEAM_FREQUENCY));
        if (aNBT.hasKey(NBT_BEAM_OBSERVER_FREQUENCY)) {
            pe$beamObserverFrequency = pe$clampBeamFrequency(aNBT.getInteger(NBT_BEAM_OBSERVER_FREQUENCY));
        }
        // The selector is clamped the same way, and for the same reason: an id no Particle row has would throw inside
        // BeamInformation's constructor (BeamInformation.java:17-18), and this field is what picks that id.
        if (aNBT.hasKey(NBT_BEAM_PARTICLE)) pe$beamParticle = pe$clampBeamParticle(aNBT.getInteger(NBT_BEAM_PARTICLE));
        // Role 29's claim: the key is absent on a block that never touched the row, and the field already holds the same
        // empty string an absent key would answer - the guard stays because it is the shape every optional key on this
        // block uses, and it keeps a save that never said anything from being read at all.
        if (aNBT.hasKey(NBT_SECOND_SELF_MAP)) pe$secondSelfMap = PeSecondSelf.nameOrEmpty(aNBT.getString(NBT_SECOND_SELF_MAP));
        // An absent key means on, and that is the whole compatibility rule: a block saved by a build without this switch
        // must keep inheriting to the controller's submodules - which is exactly what it did - and only a save that wrote
        // the key can have switched the feature off. Read outside the branch above on purpose: the switch and role 27's
        // exponent are separate values, and a save may carry either key without the other.
        pe$childInherit = !aNBT.hasKey(NBT_CHILD_INHERIT) || aNBT.getBoolean(NBT_CHILD_INHERIT);
        // The excluded submodules: an absent key is the empty list, and a stored one is clipped to PE_CHILD_EXCLUDE_MAX
        // positions because it came out of a save file (see NBT_CHILD_EXCLUDE).
        pe$loadChildExclude(aNBT.getIntArray(NBT_CHILD_EXCLUDE));
        if (aNBT.hasKey(NBT_CLOUD_CLIENT)) {
            final MTEHatchWirelessInputPort cloudClient = pe$cloudClientPort();
            cloudClient.loadNBTData(aNBT.getCompoundTag(NBT_CLOUD_CLIENT));
            // The parent's own load reads its "requiredComputation" key back into the field its download reads; the block
            // is the owner of that number, so the mirror is set from it again here (see NBT_CLOUD_CLIENT).
            cloudClient.requiredComputation = pe$requiredComputation;
        }
        // Role 8's parameters, clamped on the way in and with the two keys of the previous model migrated (see
        // pe$loadMaintenance): a tag written by an older build must load into the new model, not into its defaults.
        pe$loadMaintenance(aNBT);
        if (HatchRole.isEmpty(pe$activeRoles) && GTHatchConfig.debug()) {
            PELogger.logInfo("ProjectE hatch at " + pe$where() + " loaded with every role switched off");
        }
        final AENetworkProxy proxy = getProxy();
        if (proxy != null) proxy.readFromNBT(aNBT);
        pe$updateValidSides();
        // Deliberately at the very end of the load, and deliberately not in the tag: whatever this block bound before it
        // was written down points at a reactor nobody has looked at since, so both sides bind again on their next tick.
        pe$reactorBoundOnce = false;
        pe$reactorClientBoundOnce = false;
        // A loaded block is a live block again: a release belongs to the instance that was destroyed, never to the save.
        pe$reactorReleased = false;
        // 组网：成员表是运行期结构（不存档），所以每读一次档就按当前状态补一次登记——区块重新加载后的第一 tick 之前，
        // 同频的其它方块就已经能看见这一台。频率为 0 时什么也不做，未组网的存档与改动前完全一样。
        if (pe$nyarFreq != 0) PeNyarNet.pe$join(pe$nyarFreq, this);
    }

    /**
     * Pushes this block's description data to every client that tracks it - the one channel each line and count the role
     * panel prints travels on.
     *
     * <p><b>{@code issueClientUpdate()} is not that channel.</b> It sets the flag {@code BaseMetaTileEntity#sendClientData}
     * drains into a {@code GTPacketTileEntity}, which carries the texture bytes and the update/redstone/colour nibbles and
     * <em>no description compound at all</em> ({@code BaseMetaTileEntity.java:629-665}), so a mirror written and then
     * announced that way stayed at whatever the chunk-load packet happened to hold - for a line that is empty until the
     * player fills a slot, the empty string, printed as "nothing is here" from then on.</p>
     *
     * <p><b>{@code issueTileUpdate()} is.</b> It sets the flag the same tick's drain turns into
     * {@code World#markBlockForUpdate} ({@code BaseMetaTileEntity.java:367-370}), whose {@code S35} is built by
     * {@link #getDescriptionData} - the path {@link #pe$markReactorChanged}, {@link #pe$setHarmonyParallel} and every
     * other panel push of this block already used.</p>
     */
    private void pe$publishDescription(IGregTechTileEntity aBaseMetaTileEntity) {
        if (aBaseMetaTileEntity != null) aBaseMetaTileEntity.issueTileUpdate();
    }

    /** Both sets have to reach the client for the GUI and the info text. */
    @Override
    public NBTTagCompound getDescriptionData() {
        final NBTTagCompound tag = super.getDescriptionData();
        // The same codec as the save: this compound is the only channel the two masks have to the client, so it carries
        // both words of each mask, under the same keys the save uses.
        HatchRole.pe$writeMask(tag, NBT_REGISTERED_ROLES, pe$registeredRoles);
        HatchRole.pe$writeMask(tag, NBT_ACTIVE_ROLES, pe$activeRoles);
        // Role 27's exponent travels with them: the panel prints and pre-fills the number from the block it belongs to
        // (PEGTHatchClient reads it off this tile), and the open packet carries no field for it. Every write of the value
        // issues this packet (see pe$applyFromGui), so the client's copy follows an edit one round trip later.
        tag.setInteger(NBT_SPECTRAL_EXPONENT, pe$spectralExponent);
        // Role 27's order travels the same way and for the same reason: the panel's row prints it from this tile, and the
        // open packet carries no field for it.
        tag.setInteger(NBT_SPECTRAL_ORDER, pe$spectralOrder);
        // Role 24's slot travels with the same packet and for the same reason: the panel prints the count and the thread
        // count from this tile, and the open packet carries no field for either (see pe$moveAstral).
        tag.setInteger(NBT_ASTRAL_ARRAYS, pe$astralArrays);
        // Roles 61/62's slots travel here rather than in the open packet, for the reason the count above does: the panel
        // prints the specimen's name, the sievert it stands for and the four dishes off this tile, and no open packet field
        // carries a stack. The write that changes either slot issues this packet itself (pe$moveBiosphereItem,
        // pe$moveCultureDish).
        pe$writeBioVatSlots(tag);
        // 角色 15 的气路模式无条件写：面板按钮印的就是这一份，而"服务端是气态、客户端还印着稀有"是最难查的一类
        // 显示错误——所以这里不省那一个 int（存档那一侧才是"非 0 才写"，见 saveNBTData）。
        tag.setInteger(NBT_AIR_MODE, pe$airMode);
        // 角色 15 的维度标记格：面板与集气仓页面都要印标记名与"当前产出"，而标记不在 mInventory 里、页面的槽位同步又
        // 只在那一页打开时存在——所以这一叠随本包走（同一个键、同一个解析器，见 pe$writeDimensionMarker）。没有这一格的
        // 方块写出来的标签与上一版相同：写口自己判空。
        pe$writeDimensionMarker(tag);
        // Role 23's parallel ceiling and the exponent its arrays would give travel here rather than in the open packet, for
        // the reason the three numbers above do: the panel reads them off this tile, and the write that changes the ceiling
        // issues this packet itself (pe$setHarmonyParallel). The raw exponent is the one number the client cannot compute.
        tag.setInteger(NBT_HARMONY_PARALLEL, pe$harmonyParallel);
        tag.setInteger(NBT_HARMONY_RAW_EXPONENT, pe$harmonyRawExponent);
        // Role 23's guaranteed spacetime switch travels with them and for the same reason: the panel's switch prints the
        // state off this tile, the open packet carries no field for it, and the write that flips it issues this packet
        // itself (pe$setHarmonySpacetime).
        tag.setBoolean(NBT_HARMONY_SPACETIME, pe$harmonySpacetime);
        // Role 29's two values travel with it: the panel prints the claimed name from this tile, and the conflict is derived
        // state that must not be saved, so this packet is the only channel it has.
        tag.setString(NBT_SECOND_SELF_MAP, pe$secondSelfMap);
        tag.setBoolean(NBT_SECOND_SELF_CONFLICT, pe$secondSelfConflict);
        // What the pane needs and this side cannot compute: the tables the host offers and the one it occupies. Both are the
        // host's answer, resolved here where the host reference exists, and both leave empty when it has none - the pane
        // then says "unavailable" instead of printing a list nobody could act on.
        final MTEMultiBlockBase listed = pe$host();
        tag.setString(NBT_SECOND_SELF_CLONABLE, pe$joinTableNames(pe$hostTableNames(listed)));
        tag.setString(NBT_SECOND_SELF_HOST_MAP, pe$hostOwnedName(listed));
        final List<String> occupied = new ArrayList<>();
        if (listed != null) {
            for (MTEHatchProjectEBase sibling : PeBigParallel.pe$siblings(listed)) {
                if (sibling != null && sibling != this && sibling.isValid()
                    && sibling.pe$roleEnabled(HatchRole.SECOND_SELF_STACK)) occupied.add(sibling.pe$secondSelfMapName());
            }
        }
        tag.setString("peSecondSelfOccupied", pe$joinTableNames(occupied));
        // The last refusal is derived state like the conflict flag above - it is what the last click answered - so it is
        // never saved, and this packet is its only channel.
        tag.setString(NBT_STATUS, pe$statusKey);
        // Roles 36-38: the two parameters the panel edits, and the four numbers it prints. Both parameters are stored on
        // this block and the panel prints them off this tile (the rule role 27's exponent follows), while the four reactor
        // numbers are derived - the bridge's answer, mirrored here so a client can draw the status row and decide the
        // appearance without ever asking an IC2 type (see pe$tickReactor).
        tag.setInteger(NBT_REACTOR_THRESHOLD, pe$reactorThresholdPercent);
        tag.setBoolean(NBT_REACTOR_OVERCLOCK, pe$reactorOverclock);
        tag.setBoolean(NBT_REACTOR_BOUND, pe$reactorBound);
        tag.setBoolean(NBT_REACTOR_SHUTDOWN, pe$reactorShutdown);
        tag.setInteger(NBT_REACTOR_SHUTDOWN_SECONDS, pe$reactorShutdownSeconds);
        tag.setInteger(NBT_REACTOR_HEAT_PERCENT, pe$reactorHeatPercent);
        // Roles 40-43: 四个镜像字段，规则与上面四个核反应堆数字逐字相同——服务端写、客户端读，面板只认这份副本。
        tag.setInteger(NBT_BLOOD_MODE, pe$bloodModeMirror);
        tag.setBoolean(NBT_BLOOD_BOUND, pe$bloodBound);
        tag.setString(NBT_BLOOD_STATUS, pe$bloodStatus);
        tag.setString(NBT_STAR_STATUS, pe$starStatus);
        // Role 50: the count and its status line travel here for the reason role 24's slot number does - the panel prints
        // both off this tile and the open packet carries no field for either.
        tag.setInteger(NBT_DAISY_COUNT, pe$daisies());
        tag.setString(NBT_DAISY_STATUS, pe$daisyStatus);
        // Row 49: only the server can build the line (the katar slot and the remainder are its facts), so it travels here for
        // the reason NBT_DAISY_STATUS does, under the same key the save uses.
        tag.setString(NBT_GAIA_STATUS, pe$gaiaStatus);
        // The gate the panes need to tell the block's "nothing is here" from an answer that has not arrived (see the key).
        tag.setBoolean(NBT_STATUS_MIRRORED, pe$statusBuilt);
        // Rows 44-46: the five counts travel for the reason NBT_DAISY_COUNT does - the panel prints them off this tile and
        // the open packet carries no field for any of them - and the three lines travel because only the server can build
        // them (the daytime, the ports' contents and the bound pool are the server's facts).
        tag.setInteger(NBT_VACUUM_DAYBLOOM, pe$vacuumDaybloom());
        tag.setInteger(NBT_VACUUM_NIGHTSHADE, pe$vacuumNightshade());
        tag.setInteger(NBT_ENDOFLAME_FLOWERS, pe$endoflameCount());
        tag.setInteger(NBT_DANDELIFEON_FLOWERS, pe$dandelifeonCount());
        tag.setInteger(NBT_OVERGROWTH_SEEDS, pe$overgrowthSeedCount());
        tag.setString(NBT_VACUUM_STATUS, pe$vacuumStatus);
        tag.setString(NBT_ENDOFLAME_STATUS, pe$endoflameStatus);
        tag.setString(NBT_CELESTIAL_STATUS, pe$celestialStatus);
        // Role 51's line travels the same way and for the same reason: the panel prints it and nothing on the client can
        // rebuild it (the machine kinds and the pool's mana are the server's facts).
        tag.setString(NBT_VIOLENT_MOON_STATUS, pe$violentMoonStatus);
        // Roles 47/48's line travels the same way: the panel prints it and the client cannot rebuild it (the recipe kind
        // and the bound pool's mana are the server's facts).
        tag.setString(NBT_ALCHEMY_STATUS, pe$alchemyStatus);
        // Roles 52/53's lines travel the same way: a workbench, a wand, a jarred node and a crucible are slots only the
        // server can read for the client, and the client never rebuilds a line from its own copy of the inventory.
        tag.setString(NBT_ARCANE_STATUS, pe$arcaneStatus);
        tag.setString(NBT_CRUCIBLE_STATUS, pe$crucibleStatus);
        tag.setString(NBT_INFUSION_STATUS, pe$infusionStatus);
        tag.setString(NBT_HEAVENLY_STATUS, pe$heavenlyStatus);
        // Role 55's line travels the same way and for the same reason: the binding and the node's type are the server's facts.
        tag.setString(NBT_NODE_ANCHOR_STATUS, pe$nodeAnchorStatus);
        // The mana pool binding travels as its status line only: the coordinates never leave the server, because nothing on
        // the client resolves a pool - it prints this string and does nothing else with the binding.
        tag.setString(NBT_POOL_STATUS, pe$poolStatus);
        // The machine binding travels the same way and for the same reason: only its line leaves the server, because
        // nothing on the client resolves a plate or an altar - the pane prints this string and nothing else.
        tag.setString(NBT_MACHINE_STATUS, pe$machineStatus);
        return tag;
    }

    @Override
    public void onDescriptionPacket(NBTTagCompound data) {
        super.onDescriptionPacket(data);
        // A missing key must not clear the client's copy, hence the guard; a present one goes through the same reader as
        // the save. The first word key carries the "is either mask here at all" question the second one would repeat.
        if (data.hasKey(NBT_REGISTERED_ROLES + "0")) {
            pe$registeredRoles = HatchRole.pe$readMask(data, NBT_REGISTERED_ROLES);
        }
        if (data.hasKey(NBT_ACTIVE_ROLES + "0")) {
            pe$activeRoles = HatchRole.pe$readMask(data, NBT_ACTIVE_ROLES);
        }
        // The server wrote a grid value, so the snapper is a no-op here; it stays because this copy is what the panel's field
        // shows and submits against, and one rule for every writer of the field costs nothing to keep - two rules drift.
        if (data.hasKey(NBT_SPECTRAL_EXPONENT)) {
            pe$spectralExponent = PeHatchArithmetic.snapExponent(data.getInteger(NBT_SPECTRAL_EXPONENT));
        }
        if (data.hasKey(NBT_SPECTRAL_ORDER)) pe$spectralOrder = pe$clampSpectralOrder(data.getInteger(NBT_SPECTRAL_ORDER));
        // Role 24's slot follows the same rule as the load: the server wrote a count inside the cap, so the clamp is a
        // no-op here and stays only because this copy is what the panel prints.
        if (data.hasKey(NBT_ASTRAL_ARRAYS)) {
            pe$astralArrays = Math.max(0, Math.min(PE_ASTRAL_SLOT_CAP, data.getInteger(NBT_ASTRAL_ARRAYS)));
        }
        // Roles 61/62's slots, through the parser the save also uses: absent keys mean "the server had nothing to say",
        // which clears them here - this copy is what the panel draws, and a slot the server emptied must not stay drawn.
        pe$readBioVatSlots(data);
        // 角色 15 的气路模式：服务端每次都写，所以这只是"缺键 = 这一侧还不知道"的兜底（面板的按钮标签是这一份）。
        if (data.hasKey(NBT_AIR_MODE)) {
            pe$airMode = PeAirIntakeRules.pe$normalizeAirMode(data.getInteger(NBT_AIR_MODE));
        }
        // 角色 15 的维度标记格：读口一视同仁地清空（缺键 = 服务端没有标记），所以面板不会画着一枚服务端已经取走的标记。
        pe$readDimensionMarker(data);
        // The ceiling goes through the same clamp as the load and the setter; the raw exponent is taken as written, because
        // the server is its only writer and this copy is what the panel prints.
        if (data.hasKey(NBT_HARMONY_PARALLEL)) {
            pe$harmonyParallel = PeAstralOverflow.clampParallel(data.getInteger(NBT_HARMONY_PARALLEL));
        }
        if (data.hasKey(NBT_HARMONY_RAW_EXPONENT)) {
            pe$harmonyRawExponent = Math.max(PE_HARMONY_RAW_UNKNOWN, data.getInteger(NBT_HARMONY_RAW_EXPONENT));
        }
        // Absent keeps the local copy, so an old server that does not carry the switch cannot switch it off here either.
        if (data.hasKey(NBT_HARMONY_SPACETIME)) pe$harmonySpacetime = data.getBoolean(NBT_HARMONY_SPACETIME);
        // The saved value follows the same rule on this side of the wire as the load does in loadNBTData: absent keeps the
        // local copy, present is read through the one name parser a claim has.
        if (data.hasKey(NBT_SECOND_SELF_MAP)) pe$secondSelfMap = PeSecondSelf.nameOrEmpty(data.getString(NBT_SECOND_SELF_MAP));
        if (data.hasKey(NBT_SECOND_SELF_CONFLICT)) pe$secondSelfConflict = data.getBoolean(NBT_SECOND_SELF_CONFLICT);
        // Absent means "the server had nothing to say", which the pane reads the same way it reads an empty list.
        pe$cloneListRaw = data.hasKey(NBT_SECOND_SELF_CLONABLE) ? data.getString(NBT_SECOND_SELF_CLONABLE) : "";
        pe$hostMapName = data.hasKey(NBT_SECOND_SELF_HOST_MAP) ? data.getString(NBT_SECOND_SELF_HOST_MAP) : "";
        pe$secondSelfOccupiedRaw = data.getString("peSecondSelfOccupied");
        if (data.hasKey(NBT_STATUS)) pe$statusKey = data.getString(NBT_STATUS);
        // Roles 36-38, with the same "absent keeps the local copy" rule as the four values above: the server is the only
        // writer of both parameters and of the four reactor numbers, and this copy is what the panel prints and the
        // appearance is decided from. The threshold goes through the clamp for the reason the load does.
        if (data.hasKey(NBT_REACTOR_THRESHOLD)) {
            pe$reactorThresholdPercent = pe$clampReactorThreshold(data.getInteger(NBT_REACTOR_THRESHOLD));
        }
        if (data.hasKey(NBT_REACTOR_OVERCLOCK)) pe$reactorOverclock = data.getBoolean(NBT_REACTOR_OVERCLOCK);
        if (data.hasKey(NBT_REACTOR_BOUND)) pe$reactorBound = data.getBoolean(NBT_REACTOR_BOUND);
        if (data.hasKey(NBT_REACTOR_SHUTDOWN)) pe$reactorShutdown = data.getBoolean(NBT_REACTOR_SHUTDOWN);
        if (data.hasKey(NBT_REACTOR_SHUTDOWN_SECONDS)) {
            pe$reactorShutdownSeconds = data.getInteger(NBT_REACTOR_SHUTDOWN_SECONDS);
        }
        if (data.hasKey(NBT_REACTOR_HEAT_PERCENT)) pe$reactorHeatPercent = data.getInteger(NBT_REACTOR_HEAT_PERCENT);
        // Roles 40-43，同样是"缺键就不动本地副本"：这四个字段只有服务端会写，缺键说明服务端什么都没说。
        if (data.hasKey(NBT_BLOOD_MODE)) pe$bloodModeMirror = data.getInteger(NBT_BLOOD_MODE);
        if (data.hasKey(NBT_BLOOD_BOUND)) pe$bloodBound = data.getBoolean(NBT_BLOOD_BOUND);
        if (data.hasKey(NBT_BLOOD_STATUS)) pe$bloodStatus = data.getString(NBT_BLOOD_STATUS);
        if (data.hasKey(NBT_STAR_STATUS)) pe$starStatus = data.getString(NBT_STAR_STATUS);
        // Role 50: a missing key leaves this side's copy alone, and a present one is clamped exactly like the save's read.
        if (data.hasKey(NBT_DAISY_COUNT)) pe$daisies = Math.max(0, Math.min(pe$daisyCap(), data.getInteger(NBT_DAISY_COUNT)));
        if (data.hasKey(NBT_DAISY_STATUS)) pe$daisyStatus = data.getString(NBT_DAISY_STATUS);
        // Row 49: a missing key leaves this side's copy alone, exactly like the lines above.
        if (data.hasKey(NBT_GAIA_STATUS)) pe$gaiaStatus = data.getString(NBT_GAIA_STATUS);
        // A missing key keeps this side's copy alone, like the lines around it; a present one is the block's own word that
        // the strings above are built and not merely "not sent yet" (NBT_STATUS_MIRRORED).
        if (data.hasKey(NBT_STATUS_MIRRORED)) pe$statusMirrored = data.getBoolean(NBT_STATUS_MIRRORED);
        // Rows 44-46: a missing key leaves this side's copy alone and a present one is clamped exactly like the save's
        // read, so an old server that sends none of them cannot wipe the panel.
        if (data.hasKey(NBT_VACUUM_DAYBLOOM)) {
            pe$vacuumDaybloom = PeManaVacuum.pe$clamp(data.getInteger(NBT_VACUUM_DAYBLOOM),
                PeManaVacuum.PE_DAYBLOOM_CAP);
        }
        if (data.hasKey(NBT_VACUUM_NIGHTSHADE)) {
            pe$vacuumNightshade = PeManaVacuum.pe$clamp(data.getInteger(NBT_VACUUM_NIGHTSHADE),
                PeManaVacuum.PE_NIGHTSHADE_CAP);
        }
        if (data.hasKey(NBT_ENDOFLAME_FLOWERS)) {
            pe$endoflameFlowers = PeEndoflameArray.pe$clamp(data.getInteger(NBT_ENDOFLAME_FLOWERS),
                PeEndoflameArray.PE_ENDOFLAME_CAP);
        }
        if (data.hasKey(NBT_DANDELIFEON_FLOWERS)) {
            pe$dandelifeonFlowers = PeEndoflameArray.pe$clamp(data.getInteger(NBT_DANDELIFEON_FLOWERS),
                PeEndoflameArray.PE_DANDELIFEON_CAP);
        }
        if (data.hasKey(NBT_OVERGROWTH_SEEDS)) {
            pe$overgrowthSeeds = PeEndoflameArray.pe$clamp(data.getInteger(NBT_OVERGROWTH_SEEDS),
                PeEndoflameArray.PE_SEED_CAP);
        }
        if (data.hasKey(NBT_VACUUM_STATUS)) pe$vacuumStatus = data.getString(NBT_VACUUM_STATUS);
        if (data.hasKey(NBT_ENDOFLAME_STATUS)) pe$endoflameStatus = data.getString(NBT_ENDOFLAME_STATUS);
        if (data.hasKey(NBT_CELESTIAL_STATUS)) pe$celestialStatus = data.getString(NBT_CELESTIAL_STATUS);
        if (data.hasKey(NBT_VIOLENT_MOON_STATUS)) pe$violentMoonStatus = data.getString(NBT_VIOLENT_MOON_STATUS);
        if (data.hasKey(NBT_ALCHEMY_STATUS)) pe$alchemyStatus = data.getString(NBT_ALCHEMY_STATUS);
        // Same rule for roles 52/53: a missing key leaves this side's copy alone, and a present one is the server's line.
        if (data.hasKey(NBT_ARCANE_STATUS)) pe$arcaneStatus = data.getString(NBT_ARCANE_STATUS);
        if (data.hasKey(NBT_CRUCIBLE_STATUS)) pe$crucibleStatus = data.getString(NBT_CRUCIBLE_STATUS);
        if (data.hasKey(NBT_INFUSION_STATUS)) pe$infusionStatus = data.getString(NBT_INFUSION_STATUS);
        if (data.hasKey(NBT_HEAVENLY_STATUS)) pe$heavenlyStatus = data.getString(NBT_HEAVENLY_STATUS);
        if (data.hasKey(NBT_NODE_ANCHOR_STATUS)) pe$nodeAnchorStatus = data.getString(NBT_NODE_ANCHOR_STATUS);
        // The binding's status line follows the same "absent keeps the local copy" rule: the server is its only writer.
        if (data.hasKey(NBT_POOL_STATUS)) pe$poolStatus = data.getString(NBT_POOL_STATUS);
        // The machine binding's line follows the same "absent keeps the local copy" rule.
        if (data.hasKey(NBT_MACHINE_STATUS)) pe$machineStatus = data.getString(NBT_MACHINE_STATUS);
        // The packet is the server's view of the same two sets, mirrored here for the panel: clipping it keeps this side's copy
        // inside the supported set too, and the clip is idempotent - a mask the server already repaired comes through
        // untouched, so nothing is logged for it either.
        pe$migrateRoles();
    }

    // ---------------------------------------------------------------- the IC2 reactor trio (roles 36-38)

    /**
     * The role of the IC2 reactor trio this block carries, or {@code null} for one that carries none.
     *
     * <p>Asked of {@link #pe$supportedRoles()} rather than of a mask, because which module a block <em>is</em> cannot
     * change at runtime - the three blocks of the line differ exactly here, and each names one of the three. The order of
     * the tests is therefore a formality, never an arbitration.</p>
     */
    private HatchRole pe$reactorRole() {
        if (pe$supportsRole(HatchRole.SELF_CONTROL_REACTOR)) return HatchRole.SELF_CONTROL_REACTOR;
        if (pe$supportsRole(HatchRole.MOX_REACTOR_DREAM)) return HatchRole.MOX_REACTOR_DREAM;
        if (pe$supportsRole(HatchRole.PHONON_CIRCULATION)) return HatchRole.PHONON_CIRCULATION;
        return null;
    }

    /** Role 36's threshold in percent, see {@link #NBT_REACTOR_THRESHOLD}; the panel edits it, the tick hands it over. */
    public final int pe$reactorThresholdPercent() {
        return pe$reactorThresholdPercent;
    }

    /** Role 36's overclock switch, see {@link #NBT_REACTOR_OVERCLOCK}. */
    public final boolean pe$reactorOverclock() {
        return pe$reactorOverclock;
    }

    /** Whether an IC2 reactor was bound to this block as of the last tick, mirrored from the description packet on a client. */
    public final boolean pe$reactorBound() {
        return pe$reactorBound;
    }

    /** Whether that reactor is currently shut down by this block's module, mirrored like the flag above. */
    public final boolean pe$reactorShutdown() {
        return pe$reactorShutdown;
    }

    /** How long that shutdown has lasted, in seconds, or {@code -1} while the reactor is not shut down. */
    public final int pe$reactorShutdownSeconds() {
        return pe$reactorShutdownSeconds;
    }

    /** The bound reactor's heat in percent, or {@code -1} while this block is not linked to one. */
    public final int pe$reactorHeatPercent() {
        return pe$reactorHeatPercent;
    }

    /**
     * The one place role 36's threshold is made legal: clamps it to
     * {@link #PE_REACTOR_THRESHOLD_MIN}..{@link #PE_REACTOR_THRESHOLD_MAX} and then snaps it onto the grid of
     * {@link #PE_REACTOR_THRESHOLD_STEP}.
     *
     * <p><b>Snap after clamp, and clamp again.</b> The clamp keeps a hand built packet's number out of a band the module
     * has no meaning for; the snap keeps it off a value the row's two buttons could never reach, which matters because the
     * panel prints this number as the restart point the module is using. The lower end is on the grid
     * ({@code 10 = 2 * 5}), so the second clamp only ever guards the case of a negative step that arrived already at the
     * floor - it cannot move a value the first clamp let through.</p>
     */
    private static int pe$clampReactorThreshold(int percent) {
        final int clamped = Math.max(PE_REACTOR_THRESHOLD_MIN, Math.min(PE_REACTOR_THRESHOLD_MAX, percent));
        final int snapped = Math.round(clamped / (float) PE_REACTOR_THRESHOLD_STEP) * PE_REACTOR_THRESHOLD_STEP;
        return Math.max(PE_REACTOR_THRESHOLD_MIN, Math.min(PE_REACTOR_THRESHOLD_MAX, snapped));
    }

    /** One step of role 36's threshold; {@code false} when it changed nothing (see {@link #PE_OP_REACTOR_THRESHOLD}). */
    private boolean pe$stepReactorThreshold(int step) {
        final int next = pe$clampReactorThreshold(pe$reactorThresholdPercent + step);
        if (next == pe$reactorThresholdPercent) return false;
        pe$reactorThresholdPercent = next;
        pe$markReactorChanged();
        return true;
    }

    /** The overclock switch as the panel's row sets it; {@code false} when it already held that state. */
    private boolean pe$setReactorOverclock(boolean value) {
        if (pe$reactorOverclock == value) return false;
        pe$reactorOverclock = value;
        pe$markReactorChanged();
        return true;
    }

    /**
     * The write side of both role 36 parameters: mark the tile dirty and push the description packet.
     *
     * <p>The push is not optional. The panel prints both numbers off this block, and the open packet carries no field for
     * either - the same situation {@link #PE_OP_SPECTRAL_EXPONENT} is in - so this packet is the only channel they have.
     * No structure flag and no texture update: the two values change what the module does to a reactor, never what this
     * block looks like or what a host would find.</p>
     */
    private void pe$markReactorChanged() {
        markDirty();
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
    }

    /**
     * <b>The IC2 reactor trio's whole server half</b>: once every ten ticks it hands {@link PeI2ReactorLink} this block's
     * mode, its two parameters and its own switch, and mirrors what the bridge answers into the four fields the panel and
     * the appearance read.
     *
     * <p><b>Why the mode is derived and not remembered.</b> A block carries exactly one of the three rows
     * ({@link #pe$reactorRole()}), so "which mode am I" is a property of the block, and "is it on" is this block's own
     * switch bit. A row that is supported but switched off sends {@link PeI2ReactorLink#MODE_NONE}, which is also what a
     * block carrying none of the three sends - so the bridge never has to ask a second question, and switching the
     * module off is exactly the same thing as never having had it.</p>
     *
     * <p><b>Why the four mirrored numbers are never saved.</b> They describe the <em>reactor</em>, not this block: a bound
     * flag that survived a save would paint a block that is no longer next to one, and a shutdown timer would keep
     * counting through a chunk unload. They are re-read on the first tick after a load, and this packet is what puts them
     * on the client.</p>
     *
     * <p><b>Two pushes, kept apart on purpose.</b> The appearance follows {@code bound} alone, so
     * {@code issueTextureUpdate} - a rebuild of this position's chunk mesh - is issued only when that flag flips. The
     * panel additionally prints a live heat percentage, so the description packet goes out when any of the four numbers
     * changed, plus once every hundred ticks so an open panel is never more than five seconds stale. A packet every ten
     * ticks for a number only an open window reads would be the wrong trade.</p>
     */
    private void pe$tickReactor(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        final int mode = pe$refreshReactorBinding();
        final boolean on = mode != PeI2ReactorLink.MODE_NONE;
        // Asked once and reused: bound is "on and the bridge agrees", and the debug line at the end reports this same
        // answer, so the two can never disagree about which step was the one that said null.
        final Object reactor = PeI2ReactorLink.pe$reactorOf(this);
        final boolean bound = on && reactor != null;
        final boolean shutdown = bound && PeI2ReactorLink.pe$isShutdown(this);
        final int seconds = shutdown ? PeI2ReactorLink.pe$shutdownSeconds(this) : -1;
        final int heat = bound ? PeI2ReactorLink.pe$heatPercent(this) : -1;
        // The value the client's mirror holds right now, read before the assignment below overwrites it: it is what the
        // panel is showing this tick, and the only thing that says whether a packet was actually owed.
        final boolean mirror = pe$reactorBound;
        final boolean appearance = bound != mirror;
        final boolean panel = appearance || shutdown != pe$reactorShutdown || seconds != pe$reactorShutdownSeconds
            || heat != pe$reactorHeatPercent;
        pe$reactorBound = bound;
        pe$reactorShutdown = shutdown;
        pe$reactorShutdownSeconds = seconds;
        pe$reactorHeatPercent = heat;
        // The description packet goes out first, and the order is load bearing: it is what sets pe$reactorBound on the
        // client, while the texture update below is what rebuilds this position's mesh - the other way round the mesh could
        // be rebuilt from the previous state and keep it until something else happened to rebuild it. The periodic push is
        // only for a block that is actually linked: that is the only case where the panel has a live number to refresh.
        boolean pushed = false;
        if (panel || (bound && aTick % 100 == 0)) {
            pe$publishDescription(aBaseMetaTileEntity);
            pushed = true;
        }
        if (appearance) aBaseMetaTileEntity.issueTextureUpdate();
        // Logged last, and that order is the point: pushed is only true once the tile update has really run this tick.
        // pos/role/on/mode/enabled say which row this block carries and whether the switch lets it run - the reasons
        // pe$refresh can answer "unbound" on its own - while bound, reactorOf, pushed and mirror say the same thing at the
        // far end: bound = on && reactorOf != null, so a bound=false with reactorOf=nonnull is a switch problem and a
        // bound=false with reactorOf=null is a binding problem; mirror is what the panel was still showing when the tick
        // began, and pushed=false next to mirror!=bound is a packet that was owed and never went out. Off by default, so
        // a normal run pays one boolean read per ten ticks and this line costs nothing.
        if (GTHatchConfig.debug()) {
            if (GTHatchConfig.debug()) PELogger.logInfo("[PEI2] tickReactor: pos=(" + aBaseMetaTileEntity.getXCoord() + ","
                + aBaseMetaTileEntity.getYCoord() + "," + aBaseMetaTileEntity.getZCoord() + ") role=" + pe$reactorRole()
                + " on=" + on + " mode=" + mode + " enabled=" + GTHatchConfig.enabled() + " bound=" + bound
                + " reactorOf=" + (reactor == null ? "null" : "nonnull") + " pushed=" + pushed + " mirror=" + mirror);
        }
    }

    /**
     * <b>The binding half of the reactor trio, and the only half both sides run</b> (see {@link #onPostTick}): it asks
     * {@link #pe$reactorMode()} for this block's mode and hands that over with the two parameters. Everything that reads
     * an answer back out of the bridge stays in {@link #pe$tickReactor}, because those answers end in a packet and in a
     * mesh rebuild.
     *
     * <p><b>Why the mapping lives here and not twice.</b> The client call and the server call have to agree on the mode
     * exactly - a client that decided "off" while the server decided {@code MODE_HEAT_LOCK} would size the reactor three
     * columns wide against a server that sized it four - so the mapping is written once and the two callers share it.</p>
     *
     * <p><b>A client can answer "on".</b> {@code pe$roleEnabled} is the master switch folded with this block's own active
     * bit ({@code pe$roleEnabled}), and that bit reaches a client two ways, both of them independent of a structure
     * check: {@link #pe$seedDetachedRoles()} sets it in the constructor every side runs, and the description packet
     * carries the server's mask over ({@link #getDescriptionData}, read back in {@link #onDescriptionPacket}). So the
     * client's {@code on} mirrors the server's once the block is synced, which is well before any window opens on it.</p>
     *
     * @return the mode that was handed over; {@link PeI2ReactorLink#MODE_NONE} exactly when the module is switched off.
     */
    private int pe$refreshReactorBinding() {
        // A released block has nothing left to refresh. A tick can still arrive once after the block is gone, and
        // pe$refresh(on = true) would read the neighbour out of the world again and bind the reactor straight back -
        // exactly the defect the release closes. The "off" half is idempotent, so repeating it costs a map lookup.
        if (pe$reactorReleased) {
            PeI2ReactorLink.pe$refresh(this, PeI2ReactorLink.MODE_NONE, false, 0, false);
            return PeI2ReactorLink.MODE_NONE;
        }
        final int mode = pe$reactorMode();
        // "on" is derived from the mode instead of from a second role test: pe$reactorMode already folds the row and the
        // switch together, so a block that reaches no mode is exactly a block the bridge must be told nothing about.
        final boolean on = mode != PeI2ReactorLink.MODE_NONE;
        PeI2ReactorLink.pe$refresh(this, mode, pe$reactorOverclock(), pe$reactorThresholdPercent(), on);
        return mode;
    }

    /**
     * <b>The one place that answers "which mode is this block", for the bridge as much as for the tick above.</b> The
     * loader races the reactor: a pile that started heating before a save was read can reach {@code explode()} while the
     * bridge's own table for this block is still empty. A bridge that finds no binding there asks this method and claims
     * the reactor it stands next to, instead of guessing from the neighbourhood - which is why the signature is fixed and
     * why the mapping is written only here: a second copy could disagree with the mode the tick hands over.
     *
     * @return {@link PeI2ReactorLink#MODE_SELF_CONTROL}, {@link PeI2ReactorLink#MODE_HEAT_LOCK} or
     *         {@link PeI2ReactorLink#MODE_HEAT_UNBOUNDED} for an enabled row; {@link PeI2ReactorLink#MODE_NONE} both for
     *         a block carrying none of the three and for one whose row is switched off, the master switch included.
     */
    public final int pe$reactorMode() {
        final HatchRole role = pe$reactorRole();
        if (role == null || !pe$roleEnabled(role)) return PeI2ReactorLink.MODE_NONE;
        if (role == HatchRole.SELF_CONTROL_REACTOR) return PeI2ReactorLink.MODE_SELF_CONTROL;
        if (role == HatchRole.MOX_REACTOR_DREAM) return PeI2ReactorLink.MODE_HEAT_LOCK;
        return PeI2ReactorLink.MODE_HEAT_UNBOUNDED;
    }

    // ---------------------------------------------------------------- the BloodMagic family (roles 40-43)

    /**
     * <b>The one place that answers "which BloodMagic mode is this block".</b> The three altar rows are carried one per
     * block, so the precedence below is a formality rather than an arbitration - it is written out all the same, because
     * the mode goes to an altar standing next door and a second copy of this mapping could disagree with the one the
     * bridge acts on (the rule {@link #pe$reactorMode} follows for the reactor trio).
     *
     * <p>{@link #pe$roleEnabled} folds the row's own bit with the master switch, so a block whose row is switched off -
     * and every block of the line that carries none of the three - answers {@link PeBloodMagicLink#MODE_NONE}.</p>
     *
     * @return {@link PeBloodMagicLink#MODE_CELESTIAL_HEART}, {@link PeBloodMagicLink#MODE_RED_OVERCLOCK} or
     *         {@link PeBloodMagicLink#MODE_DARK_TIDE} for an enabled row; {@link PeBloodMagicLink#MODE_NONE} otherwise
     */
    public final int pe$bloodMode() {
        if (pe$roleEnabled(HatchRole.AMONK_HEART_PAN_GALACTIC)) return PeBloodMagicLink.MODE_CELESTIAL_HEART;
        if (pe$roleEnabled(HatchRole.ALTAR_OVERCLOCK_RED_MATTER)) return PeBloodMagicLink.MODE_RED_OVERCLOCK;
        if (pe$roleEnabled(HatchRole.BLOOD_TIDE_DARK_MATTER)) return PeBloodMagicLink.MODE_DARK_TIDE;
        return PeBloodMagicLink.MODE_NONE;
    }

    /**
     * <b>The one-time arming of role 42</b>, run from {@link #pe$tickBloodLink} - i.e. exactly where this block already
     * refreshes its BloodMagic links, on the first tick of its life and once per ten ticks after that. Nothing here
     * depends on a structure check or on anything BloodMagic constructs: the block looks at the tile directly above
     * itself ({@link #pe$masterStoneAbove}) and, the first time that tile is a master ritual stone, switches the row on
     * and writes {@link #NBT_STAR_ARMED}.
     *
     * <p><b>Active only, never registered.</b> The same rule {@link #pe$seedDetachedRoles()} follows, for the same
     * reason: a detached row has no GT list to register into, so a registered bit would only raise
     * {@link #pe$structureCheckNeeded} on a block that has no structure to check. {@link #pe$roleEnabled} reads the
     * active mask, which is what the ritual bridge asks.</p>
     *
     * <p><b>Once, and never again.</b> The flag is set before the bit is written, so a second tick cannot arm twice -
     * and after a load only {@link #NBT_STAR_ARMED} decides, so a row the player switched off after arming stays off
     * across a reload instead of being switched back on by the stone that is still standing there.</p>
     */
    private void pe$armStarRow(IGregTechTileEntity aBaseMetaTileEntity) {
        if (pe$starArmed) return;
        if (!pe$supportsRole(HatchRole.STAR_CRUSHING_PAN_GALACTIC)) return;
        if (!pe$masterStoneAbove(aBaseMetaTileEntity)) return;
        // 用户要求：没有任何自动开启 —— 这一行只由面板开关点亮（PE_OP_ENABLE）。这里只记下"看过了"，不碰掩码，
        // 所以就算将来有人把这个方法接上，它也不会自己把行打开。
        pe$starArmed = true;
        markDirty();
    }

    /**
     * Whether the tile directly above this block is a BloodMagic master ritual stone, decided by class name (see
     * {@link #PE_MASTER_STONE_CLASS}) - the same question {@code PeStarCrushing.pe$refresh} asks before it binds a hatch,
     * asked here without naming the BloodMagic type.
     */
    private boolean pe$masterStoneAbove(IGregTechTileEntity aBaseMetaTileEntity) {
        final World world = aBaseMetaTileEntity.getWorld();
        if (world == null) return false;
        final TileEntity above = world.getTileEntity(
            aBaseMetaTileEntity.getXCoord(), aBaseMetaTileEntity.getYCoord() + 1, aBaseMetaTileEntity.getZCoord());
        if (above == null) return false;
        Class<?> type = above.getClass();
        while (type != null) {
            if (PE_MASTER_STONE_CLASS.equals(type.getName())) return true;
            type = type.getSuperclass();
        }
        return false;
    }

    /**
     * 祭坛那一行的自动开启，与 {@link #pe$armStarRow} 完全对称：放下时不打开，第一次在任意邻面看见血之祭坛时打开一次，
     * 之后只由面板开关决定。
     *
     * <p><b>为什么三类祭坛行共用一个标志。</b>一个方块只支持其中一行（暗/红/天界各一行），
     * 所以在 {@link #pe$supportedRoles()} 里找到第一条 {@link HatchRole.Target#PRIVATE_BLOOD_ALTAR} 就是这一块的那行，
     * 一位标志足够表达"已经开过"，不必按行记三次。</p>
     */
    private void pe$armAltarRow(IGregTechTileEntity aBaseMetaTileEntity) {
        if (pe$altarArmed) return;
        if (!pe$altarAround(aBaseMetaTileEntity)) return;
        for (HatchRole role : pe$supportedRoles()) {
            if (role.target() != HatchRole.Target.PRIVATE_BLOOD_ALTAR) continue;
            // 用户要求：没有任何自动开启 —— 祭坛那一行也只由面板开关点亮。这里只记"看过了"，不碰掩码。
            pe$altarArmed = true;
            markDirty();
            return;
        }
    }

    /**
     * 六邻面里有没有血之祭坛，按类名逐父类比较（{@link #PE_ALTAR_CLASS}）—— 与 {@code PeBloodMagicLink#pe$findAltar}
     * 判的同一个问题，只是一格都不多扫：它在仓室的十 tick 时钟上跑。
     */
    private boolean pe$altarAround(IGregTechTileEntity aBaseMetaTileEntity) {
        final World world = aBaseMetaTileEntity.getWorld();
        if (world == null) return false;
        final int x = aBaseMetaTileEntity.getXCoord();
        final int y = aBaseMetaTileEntity.getYCoord();
        final int z = aBaseMetaTileEntity.getZCoord();
        for (ForgeDirection direction : ForgeDirection.VALID_DIRECTIONS) {
            final int nx = x + direction.offsetX;
            final int ny = y + direction.offsetY;
            final int nz = z + direction.offsetZ;
            if (!world.blockExists(nx, ny, nz)) continue;
            if (pe$tileIs(world.getTileEntity(nx, ny, nz), PE_ALTAR_CLASS)) return true;
        }
        return false;
    }

    /**
     * 把一段库存写成"非空槽位 + 下标"的扁平列表：两个血魔法端口是子 MTE，底座不会替它们存，
     * 而它们的槽位布局是构造参数决定的（64 / 256），所以只记非空槽并记下标，重载后按布局放回去。
     */
    private static NBTTagCompound pe$saveSlots(ItemStack[] inventory) {
        final NBTTagCompound tag = new NBTTagCompound();
        if (inventory == null) return tag;
        final NBTTagList list = new NBTTagList();
        for (int i = 0; i < inventory.length; i++) {
            final ItemStack stack = inventory[i];
            if (stack == null) continue;
            final NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger("slot", i);
            stack.writeToNBT(entry);
            list.appendTag(entry);
        }
        tag.setTag("slots", list);
        return tag;
    }

    /** 读回 {@link #pe$saveSlots} 写的那段；越界槽位直接丢掉，不让旧存档改写现在布局之外的东西。 */
    private static void pe$loadSlots(ItemStack[] inventory, NBTTagCompound tag) {
        if (inventory == null) return;
        for (int i = 0; i < inventory.length; i++) inventory[i] = null;
        if (tag == null) return;
        final NBTTagList list = tag.getTagList("slots", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            final NBTTagCompound entry = list.getCompoundTagAt(i);
            final int slot = entry.getInteger("slot");
            if (slot < 0 || slot >= inventory.length) continue;
            inventory[slot] = ItemStack.loadItemStackFromNBT(entry);
        }
    }

    /** 一个方块实体是不是某个类（或它的子类），按类名比较，不加载该类。 */
    private static boolean pe$tileIs(Object tile, String className) {
        if (tile == null) return false;
        Class<?> type = tile.getClass();
        while (type != null) {
            if (className.equals(type.getName())) return true;
            type = type.getSuperclass();
        }
        return false;
    }

    /** 是不是血魔法族里那四行之一（祭坛三行 + 碎星一行）：它们都靠邻面自行开启，不参与种子掩码。 */
    private static boolean pe$bloodRow(HatchRole role) {
        if (role == null) return false;
        final HatchRole.Target target = role.target();
        return target == HatchRole.Target.PRIVATE_BLOOD_ALTAR || target == HatchRole.Target.PRIVATE_RITUAL_STONE;
    }

    /**
     * <b>The BloodMagic half of the block's tick</b>, run from {@link #onPostTick} on the reactor trio's own rhythm: the
     * mode goes to {@link PeBloodMagicLink} and the ritual row's switch to {@link PeStarCrushing}, and both answers are
     * mirrored into the four fields the description packet carries.
     *
     * <p><b>Why the answers are mirrored instead of asked again.</b> The panel is drawn on the client and each bridge's
     * table is per side; a field read is the only thing the panel and {@link #getTexture} may do. The status strings are
     * what the bridges said about <em>this</em> block, and the mode is the value they were handed, so the two can never
     * disagree about which row is in force.</p>
     *
     * <p><b>Phase 1 costs one packet for nothing.</b> Both bridges answer "nothing is linked" today, so {@code bound}
     * stays {@code false} and the strings stay empty; the four fields are written every time and the packet goes out only
     * when one of them changed, which for a settled block is never.</p>
     */
    private void pe$tickBloodLink(IGregTechTileEntity aBaseMetaTileEntity) {
        // 角色 42 落下来时不打开，而且没有任何自动开启：血魔法四行（祭坛三行 + 碎星一行）一律由玩家在面板上点亮
        // （PE_OP_ENABLE）。两个 arm 方法 pe$armStarRow / pe$armAltarRow 与它们的 NBT 键保留但不再调用——它们只记
        // "看过了"，从不写掩码；老存档里已点亮的位继续有效，玩家可以自己在面板上关。
        // 改这一块之前先看 pe$detachedSeedMask：那份"默认开启"的掩码是空的，这是有意的。
        final int mode = pe$bloodMode();
        final boolean on = mode != PeBloodMagicLink.MODE_NONE;
        PeBloodMagicLink.pe$refresh(this, mode, on);
        // 每块仓室各打一次：面板画的是客户端那份掩码，而这里是服务端真正做判定的地方，
        // 两者不一致时只有把坐标和三个输入并排打出来才看得出来是哪一项不同。
        if (!pe$starLogged) {
            pe$starLogged = true;
            final HatchRole star = HatchRole.STAR_CRUSHING_PAN_GALACTIC;
            if (GTHatchConfig.debug()) PELogger.logInfo("[PEStar] tick at " + aBaseMetaTileEntity.getXCoord() + "/"
                + aBaseMetaTileEntity.getYCoord() + "/" + aBaseMetaTileEntity.getZCoord() + " supports="
                + pe$supportsRole(star) + " activeBit=" + pe$isOn(star) + " cfgEnabled=" + GTHatchConfig.enabled()
                + " -> enabled=" + pe$roleEnabled(star));
        }
        // 不自动开启：血魔法四行一律由玩家在面板上手动打开。IC2 反应堆仓的自动开启已经引出一堆 bug，
        // 同类机制不再引入；两个 arm 方法与它们的 NBT 键保留但不调用（老存档里已点亮的位继续有效）。
        PeStarCrushing.pe$refresh(this, pe$roleEnabled(HatchRole.STAR_CRUSHING_PAN_GALACTIC));
        // 角色 42 的样板集合只有真的变了才让网络重读一次：一个 MENetworkCraftingPatternChange 会让整张网重新收集所有
        // 提供者（CraftingGridCache.updatePatterns），按写入发事件等于按格刷整张网。
        final MTEHatchBloodPatternPort bloodPort = pe$bloodPatternPortIfAny();
        if (bloodPort != null && bloodPort.pe$patternsChanged()) pe$postCraftingPatternChange();
        final String blood = PeBloodMagicLink.pe$statusOf(this);
        final String star = PeStarCrushing.pe$statusOf(this);
        // bound = 模式开着 且 桥那边对这一块给了答复，判据与 pe$tickReactor 的 bound 逐字相同。
        final boolean bound = on && !blood.isEmpty();
        final boolean changed = mode != pe$bloodModeMirror || bound != pe$bloodBound || !blood.equals(pe$bloodStatus)
            || !star.equals(pe$starStatus);
        pe$bloodModeMirror = mode;
        pe$bloodBound = bound;
        pe$bloodStatus = blood;
        pe$starStatus = star;
        if (changed) pe$publishDescription(aBaseMetaTileEntity);
    }

    /** The altar link's status line as of the last server tick, mirrored to the client for the panel. */
    public final String pe$bloodStatusOf() {
        return pe$bloodStatus;
    }

    /** The ritual link's status line as of the last server tick, mirrored to the client for the panel. */
    public final String pe$starStatusOf() {
        return pe$starStatus;
    }

    /** Role 50's status line (daisy count, matches per fire, period) as of the last second, mirrored to the client. */
    public final String pe$daisyStatusOf() {
        return pe$daisyStatus;
    }

    /** Row 44's status line (both counts against their caps, the {@code x1.25}, the cache, the rate) as of the last second. */
    public final String pe$vacuumStatusOf() {
        return pe$vacuumStatus;
    }

    /** Row 45's status line (three counts, fuel, cells, cache) as of the last second, mirrored to the client. */
    public final String pe$endoflameStatusOf() {
        return pe$endoflameStatus;
    }

    /** Row 46's status line (the pool pass and the machine it finishes) as of the last second, mirrored to the client. */
    public final String pe$celestialStatusOf() {
        return pe$celestialStatus;
    }

    /** Role 51's status line (machine kind, machine count, parallel) as of the last second, mirrored to the client. */
    public final String pe$violentMoonStatusOf() {
        return pe$violentMoonStatus;
    }

    /** Roles 47/48's status line (recipe kind, pool mana against the cheapest application) as of the last second. */
    public final String pe$alchemyStatusOf() {
        return pe$alchemyStatus;
    }

    /**
     * Row 49's status line (katar in its slot, the input being worked, the loot still owed) as of the last second. The
     * field and {@link #NBT_GAIA_STATUS} existed when the conversion landed; this is the getter the pane reads, the twin
     * of {@link #pe$alchemyStatusOf()} above.
     */
    public final String pe$gaiaStatusOf() {
        return pe$gaiaStatus;
    }

    /**
     * Role 52's status line (which of the arcane core's six blocking reasons stops the port, or {@code ready}) as of the
     * last second, mirrored to the client through {@link #NBT_ARCANE_STATUS}. The twin of {@link #pe$alchemyStatusOf()}
     * above, and the only line a client can answer with: the port object on that side carries no items.
     */
    public final String pe$arcaneStatusOf() {
        return pe$arcaneStatus;
    }

    /**
     * Role 53's status line (the crucible core's five blocking reasons, or {@code ready}) as of the last second, mirrored
     * through {@link #NBT_CRUCIBLE_STATUS}. Same rule as {@link #pe$arcaneStatusOf()} above.
     */
    public final String pe$crucibleStatusOf() {
        return pe$crucibleStatus;
    }

    /**
     * Role 54's status line (the missing structure piece, else the last refusal, else the altar's own numbers) as of the
     * last second, mirrored through {@link #NBT_INFUSION_STATUS}. Same rule as {@link #pe$arcaneStatusOf()} above.
     */
    public final String pe$infusionStatusOf() {
        return pe$infusionStatus;
    }

    /**
     * <b>Role 56's status line as the block last sent it</b> - the last refusal, else what the row is ready with (the bound
     * node's coordinates, or that it is unbound), or empty while the row is off. Rebuilt once a second on the server and
     * mirrored through {@link #NBT_HEAVENLY_STATUS}. Same rule as {@link #pe$infusionStatusOf()} above: a client reads the
     * mirrored string and never asks its own world about a node.
     */
    public final String pe$researchStatusOf() {
        return pe$heavenlyStatus;
    }

    /**
     * <b>角色 55 的状态行，照方块最后一次送来的样子</b>：绑定的那一行（未绑定 / 区块没加载 / 节点不在 / 已绑定）、
     * 节点当前的类型与五个开关里开着的那些，最后才是上一次拒绝或摘要——那一行是关着的就为空。服务端每秒重建一次并
     * 通过 {@link #NBT_NODE_ANCHOR_STATUS} 镜像出去，规则与上面的 {@link #pe$researchStatusOf()} 完全一样：客户端
     * 只读这个字符串，绝不拿自己的世界去问一个节点（它那一侧没有绑定，问了只能得到一个假的“未绑定”）。
     */
    public final String pe$nodeAnchorStatusOf() {
        return pe$nodeAnchorStatus;
    }

    /**
     * Whether a description packet has ever told this side that the block's own lines are built
     * ({@link #NBT_STATUS_MIRRORED}). A pane reads an empty line as "nothing is here", so it asks this first and prints a
     * neutral row instead while the answer has not arrived - a false accusation about the player's setup is the one
     * outcome that must not happen.
     */
    public final boolean pe$statusMirrored() {
        return pe$statusMirrored;
    }

    // ---------------------------------------------------------------- the mana pool binding

    /**
     * <b>Binds this block to the mana pool along its own facing, or clears the binding.</b> A plain right click with
     * Botania's wand of the forest binds, a sneak right click with the same wand unbinds, and every outcome - bound, no
     * pool on that axis, unbound - says so in chat, because a silent click is what made the old branch feel broken. The
     * search itself is {@link PeBotaniaPool#pe$poolFrom}; called from {@link #onRightclick}, which is the server side only
     * (the guard above it refuses every non-{@link EntityPlayerMP}), so a binding is never written by a client and the
     * trace runs on a click and never on the tick.
     *
     * <p><b>The direction is the hatch's own facing, not the player's line of sight.</b> {@code getFrontFacing()} is read
     * first - {@link IGregTechTileEntity} extends {@code ITurnable}, {@code ITurnable.java:15} - and
     * {@code getBackFacing()} second and last ({@code ITurnable.java:29}), because a player reasonably takes either end of
     * the block's axis to be the way it points. The look vector cannot serve here: the player right-clicks this block, so
     * that vector points <em>at</em> the hatch, and carrying the line on from its centre leads away from the player and
     * past a pool standing beside it (in game, a pool two blocks away was not found). No radius around the block is
     * scanned, and the failure line names the facing that was searched.</p>
     *
     * <p><b>The wand's own binding is not read, and that is the correction.</b> The wand cannot hold a pool:
     * {@code TilePool} is declared {@code implements IManaPool, IDyablePool, IKeyLocked, ISparkAttachable,
     * IThrottledPacket} ({@code TilePool.java:60}) and is not {@code IWandBindable} - only {@code TileSpreader},
     * {@code TileLightRelay} and {@code TileSpecialFlower} are - and the wand's own use ({@code ItemTwigWand.java:67-85})
     * clears itself ({@code setBoundTile(stack, 0, -1, 0)}) when the tile it holds is not {@code IWandBindable}. A player
     * who shift-right-clicked a spreader and then a pool therefore saw {@code 0, -1, 0}: a binding read off the wand can
     * never name a pool.</p>
     *
     * <p><b>Sneaking clears, deliberately.</b> The wand's own sneak meaning - bind the tile I already hold to this one - is
     * meaningless on a block no wand can bind, so the modifier is reused for "forget the pool". The cost is that this
     * block's role panel is not reachable with a wand in hand; a sneak click with any other item still opens it.</p>
     *
     * <p><b>The machine binds on the same click.</b> Rows 45 and 46 drive a 泰拉凝聚板 or 符文祭坛, so those rows walk the
     * same two rays once more for one ({@link PeBotaniaReach#pe$machineFrom}) and bind the first one found into its own
     * triple; row 44 drives no machine and never searches. The two searches are independent - a pool and a plate on one
     * axis both bind on one click - and each says in chat what it did, so a click that finds one but not the other binds
     * the one and names what it did not find.</p>
     *
     * @return whether the held stack is a wand at all - <b>{@code true} for every wand click, bound or not</b>, because the
     *         click has to be consumed either way: falling through would hand the wand to the role 2 manual port as
     *         material, and answering {@code false} would mean the same wand binds on one block and gets eaten on the
     *         next
     */
    private boolean pe$bindOrUnbindPool(EntityPlayer player, IGregTechTileEntity aBaseMetaTileEntity) {
        final ItemStack held = player.inventory.getCurrentItem();
        if (!PeBotaniaLink.pe$isWand(held)) return false;
        if (player.isSneaking()) {
            pe$poolX = 0;
            pe$poolY = PeBotaniaPool.PE_POOL_UNBOUND_Y;
            pe$poolZ = 0;
            // Said in chat whenever there was a machine triple to clear, even on a block whose row was switched off in the
            // meantime: a binding that was really dropped must not disappear in silence.
            final boolean hadMachine = pe$machineY >= 0;
            pe$clearMachineBinding();
            // The explicit machine is gone, so the fallback is resolved right here instead of one second later: a cleared
            // binding must not keep feeding a machine that is now out of reach, and "adjacent" must not be printed for one
            // that is not.
            pe$manaMachine = pe$machineRowEnabled() ? pe$adjacentMachine(aBaseMetaTileEntity) : null;
            pe$publishPoolStatus(aBaseMetaTileEntity);
            pe$publishMachineStatus(aBaseMetaTileEntity, pe$manaMachine);
            player.addChatMessage(new ChatComponentTranslation("pe.gt.hatch.pool.unbound"));
            if (hadMachine || pe$machineRowEnabled()) {
                player.addChatMessage(new ChatComponentTranslation("pe.gt.hatch.machine.unbound"));
            }
            return true;
        }
        final World poolWorld = aBaseMetaTileEntity.getWorld();
        final int poolOriginX = aBaseMetaTileEntity.getXCoord();
        final int poolOriginY = aBaseMetaTileEntity.getYCoord();
        final int poolOriginZ = aBaseMetaTileEntity.getZCoord();
        // The block's own facing, and nothing else: the click points at this block, so the player's look vector leads away
        // from it and would miss a pool standing beside the hatch.
        final ForgeDirection poolFront = aBaseMetaTileEntity.getFrontFacing();
        // Either end of that one axis, front first and its opposite second and last - the same two rays the machine below is
        // searched along, so one click can bind a pool and a plate standing on the same line.
        final ForgeDirection poolBack = aBaseMetaTileEntity.getBackFacing();
        final String searchedFacing = poolFront == null ? ForgeDirection.UNKNOWN.toString() : poolFront.toString();
        int[] target = PeBotaniaPool.pe$poolFrom(poolWorld, poolOriginX, poolOriginY, poolOriginZ, poolFront);
        if (target == null) {
            target = PeBotaniaPool.pe$poolFrom(poolWorld, poolOriginX, poolOriginY, poolOriginZ, poolBack);
        }
        if (target == null) {
            // Nothing found leaves the previous binding alone: a click that sees no pool must not cost a working one, and
            // the line names the facing that was searched rather than the player's view.
            player.addChatMessage(
                new ChatComponentTranslation("pe.gt.hatch.pool.none", searchedFacing, PeBotaniaPool.PE_POOL_RAY_LENGTH));
        } else {
            pe$poolX = target[0];
            pe$poolY = target[1];
            pe$poolZ = target[2];
            player.addChatMessage(new ChatComponentTranslation("pe.gt.hatch.pool.bound", target[0], target[1], target[2]));
        }
        // The machine, on the same click and along the same two rays. Only rows 45 and 46 drive one, so only they search: a
        // row with no machine in its tick must not gain a binding - or a chat line - it would never use.
        if (pe$machineRowEnabled()) {
            PeBotaniaReach.Target machine = PeBotaniaReach
                .pe$machineFrom(poolWorld, poolOriginX, poolOriginY, poolOriginZ, poolFront);
            if (machine == null) {
                machine = PeBotaniaReach.pe$machineFrom(poolWorld, poolOriginX, poolOriginY, poolOriginZ, poolBack);
            }
            if (machine == null) {
                // The pool's rule again: a click that finds nothing costs nothing.
                player.addChatMessage(new ChatComponentTranslation("pe.gt.hatch.machine.none", searchedFacing,
                    PeBotaniaPool.PE_POOL_RAY_LENGTH));
            } else {
                pe$machineX = machine.x;
                pe$machineY = machine.y;
                pe$machineZ = machine.z;
                // The click's own answer is usable on the next tick instead of on the next second.
                pe$manaMachine = machine;
                player.addChatMessage(new ChatComponentTranslation(pe$machineBoundKey(machine.kind), machine.x, machine.y,
                    machine.z));
            }
            pe$publishMachineStatus(aBaseMetaTileEntity, pe$manaMachine);
        }
        // Rebuilt here as well as once a second, so the click's own answer is on the next packet instead of on the clock.
        pe$publishPoolStatus(aBaseMetaTileEntity);
        return true;
    }

    /**
     * <b>The once-a-second half of the binding lease</b> (the rules live in {@link PeBotaniaPool}): a binding whose pool
     * was broken or replaced by something that is not a mana pool is dropped here, and the status line the description
     * packet carries is rebuilt. This is the same lease {@code PeStarCrushing} and {@code PeBloodMagicLink} keep for their
     * bindings, and the same twenty-tick clock the daisy line next to it uses - <b>within one second</b> of the pool going
     * away, the binding is gone.
     *
     * <p><b>Only a loaded chunk can testify.</b> An unloaded chunk answers "no tile" for a pool that is still standing, so
     * the drop is behind {@link PeBotaniaPool#pe$loaded}: a machine whose chunk stays loaded next to a pool whose chunk
     * does not must not forget that pool every time the view moves. The status line says "unloaded at x, y, z" for that
     * state, which is a different answer from "no pool at x, y, z".</p>
     *
     * <p><b>Why the status is built before the drop.</b> The second a binding fails is the only second its reason is worth
     * reading: built first, the packet says "no pool at x, y, z" while the triple is still known; the next second's line
     * says "unbound", which is the state from then on. Built after the drop, the player would get the bare word and no
     * coordinates. One extra packet, one second apart, and the explanation actually lands.</p>
     */
    private void pe$tickPool(IGregTechTileEntity aBaseMetaTileEntity) {
        pe$publishPoolStatus(aBaseMetaTileEntity);
        final World world = aBaseMetaTileEntity.getWorld();
        // Only a pool whose chunk is loaded can be judged: an unloaded chunk answers "no tile" for a pool that is still
        // standing, and dropping the binding there would forget a pool every time its chunk left the view (PeBotaniaPool.pe$loaded).
        if (pe$poolY >= 0 && PeBotaniaPool.pe$loaded(world, pe$poolX, pe$poolY, pe$poolZ)
            && !PeBotaniaPool.pe$valid(world, pe$poolX, pe$poolY, pe$poolZ)) {
            pe$poolX = 0;
            pe$poolY = PeBotaniaPool.PE_POOL_UNBOUND_Y;
            pe$poolZ = 0;
        }
    }

    /** Pushes the binding's status line to the client, and only when it really changed (one packet per change). */
    private void pe$publishPoolStatus(IGregTechTileEntity aBaseMetaTileEntity) {
        final String status = PeBotaniaPool
            .pe$status(aBaseMetaTileEntity.getWorld(), pe$poolX, pe$poolY, pe$poolZ);
        if (status.equals(pe$poolStatus)) return;
        pe$poolStatus = status;
        pe$publishDescription(aBaseMetaTileEntity);
    }

    /**
     * <b>The bound mana pool, or {@code null} while nothing is bound</b> - the one accessor the later phases read instead
     * of resolving a triple of their own. The pool is an {@link Object} because no Botania type may appear on this side;
     * {@link PeBotaniaLink} is the only class that knows what it is, so a caller holding {@code null} has nothing to add
     * mana to and needs no second "is it bound" test.
     */
    public final Object pe$boundPool() {
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null) return null;
        return PeBotaniaPool.pe$pool(base.getWorld(), pe$poolX, pe$poolY, pe$poolZ);
    }

    /**
     * <b>The write path:</b> offers up to {@code amount} mana to the bound pool and answers how much it actually took
     * ({@code 0} while unbound). The arithmetic - the cap, the free space, the clamp receiveMana applies - stays in
     * {@link PeBotaniaLink#pe$addMana}, so no caller can get it wrong a second time.
     */
    public final int pe$addPoolMana(int amount) {
        return PeBotaniaLink.pe$addMana(pe$boundPool(), amount);
    }

    /** <b>The second write path:</b> fills the bound pool in one receive, {@code false} while unbound. See the seam. */
    public final boolean pe$fillBoundPool() {
        return PeBotaniaLink.pe$fillPool(pe$boundPool());
    }

    /** The binding's status line as of the last server second, mirrored to the client; empty before the first tick. */
    public final String pe$poolStatusOf() {
        return pe$poolStatus;
    }

    /**
     * The machine binding's line as of the last server second, mirrored to the client: the kind, position and mana of the
     * bound plate/altar, {@code "adjacent ..."} while only the six-face fallback sees one, or {@code "unbound (no
     * machine)"}. Empty before the first tick, which the pane draws as nothing rather than as a claim.
     */
    public final String pe$machineStatusOf() {
        return pe$machineStatus;
    }

    /**
     * <b>The appearance of a block that is driving an IC2 reactor.</b> {@code super} answers first and its answer is
     * returned unchanged unless two conditions hold - the last description packet said this block is bound to a reactor
     * ({@link #pe$reactorBound}) and IC2 is loaded ({@link #pe$resolveReactorChamberFaces()}) - so every other state of
     * every block of this line renders exactly as it did before, casing and overlay included.
     *
     * <p><b>Why the bound flag and not the bridge.</b> This method runs on the render thread, once per face per frame. A
     * field read is all it may do: no allocation, no world access, no bridge call. The two objects it returns are
     * resolved once and cached ({@link #pe$reactorChamberFaces}) for the same reason.</p>
     */
    @Override
    public ITexture[] getTexture(IGregTechTileEntity aBaseMetaTileEntity, ForgeDirection side, ForgeDirection aFacing,
        int colorIndex, boolean aActive, boolean redstoneLevel) {
        final ITexture[] stock = super.getTexture(aBaseMetaTileEntity, side, aFacing, colorIndex, aActive, redstoneLevel);
        if (!pe$reactorBound) return stock;
        final ITexture[] chamber = pe$reactorChamberFaces();
        return chamber == null ? stock : chamber;
    }

    /** Six faces of the IC2 reactor chamber, resolved once; {@code null} means "no IC2 on this client". */
    private static ITexture[] pe$reactorChamberCache;
    /** Whether the lookup above was attempted; a miss is not retried, so no render frame ever pays for it twice. */
    private static boolean pe$reactorChamberLooked;

    private static ITexture[] pe$reactorChamberFaces() {
        if (!pe$reactorChamberLooked) {
            pe$reactorChamberLooked = true;
            pe$reactorChamberCache = pe$resolveReactorChamberFaces();
        }
        return pe$reactorChamberCache;
    }

    /**
     * The IC2 reactor chamber as the one texture every face of this block wears while it drives a reactor, or
     * {@code null} when IC2 is not loaded.
     *
     * <p><b>Why reflection and not an import.</b> This mod compiles without IC2 on its classpath - the appearance is the
     * only thing in the whole hatch line that wants anything from that mod, and a compile time dependency on it would tie
     * a GregTech addon to a mod it otherwise never mentions. {@code Loader.isModLoaded} answers first, so a client without
     * IC2 pays one string comparison and then remembers the miss.</p>
     *
     * <p><b>Why the block and not an icon.</b> IC2 stitches its icons in its own {@code registerBlockIcons} pass, which
     * runs far too late for anything captured here at construction time. A texture made by
     * {@code TextureFactory.of(Block, meta, side)} copies the block's icon when it renders, so taking the {@link Block} -
     * reached through the item stack {@code Ic2Items.reactorChamber}, which is IC2's own reference to that block - is what
     * keeps the icon correct whenever IC2 happens to stitch its atlas.</p>
     *
     * <p><b>Six faces, one texture.</b> The array has one entry, which GregTech repeats for every side; the reactor
     * chamber is a plain cube with one skin, and the {@link ForgeDirection} handed to the factory only names the side that
     * skin is read from.</p>
     */
    private static ITexture[] pe$resolveReactorChamberFaces() {
        try {
            if (!Loader.isModLoaded("IC2")) return null;
            final Object value = Class.forName("ic2.core.item.Ic2Items")
                .getField("reactorChamber")
                .get(null);
            if (!(value instanceof ItemStack)) return null;
            final ItemStack stack = (ItemStack) value;
            final Block block = Block.getBlockFromItem(stack.getItem());
            if (block == null) return null;
            return new ITexture[] { TextureFactory.of(block, stack.getItemDamage(), ForgeDirection.NORTH) };
        } catch (Throwable t) {
            // No IC2, an IC2 whose field was renamed, or an item that is not a block: all three mean "keep the casing".
            if (GTHatchConfig.debug()) PELogger.logInfo("[PEHatch] no IC2 reactor chamber texture: " + t);
            return null;
        }
    }
}
