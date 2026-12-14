package moze_intel.projecte.integration.gt;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import cpw.mods.fml.common.registry.GameRegistry;

import moze_intel.projecte.integration.Integration;

import thaumcraft.api.ThaumcraftApiHelper;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;
import thaumcraft.api.aspects.IEssentiaContainerItem;

/**
 * <b>The only seam between this mod's super hatches and Thaumcraft 4.2.3.5, and one of the two classes allowed to import
 * {@code thaumcraft.*}</b> (the other is {@link PeThaumcraftRecipes}). The block side calls in here and never names a
 * Thaumcraft type, so every public signature takes or returns {@link ItemStack}, {@link String}, {@link Map} or a plain
 * number. This class is loaded whether or not Thaumcraft is installed, so every method starts with
 * {@link #pe$present()} and answers its neutral value when the mod is absent; a {@code LinkageError} catch covers the
 * odd case where the flag says present but a Thaumcraft class cannot be linked yet.
 *
 * <p><b>Why nothing from {@code thaumcraft.common.*} is imported.</b> The four things this seam recognises - the arcane
 * workbench, the crucible, the casting wand and the jarred node - are all reachable through their registration names, and
 * a name lookup costs one map read the first time and nothing afterwards. The concrete classes
 * ({@code thaumcraft.common.config.ConfigBlocks}/{@code ConfigItems}, {@code ItemWandCasting}, {@code ItemJarNode})
 * would each drag a {@code common} payload - a tile entity, a client icon, a rod registry - into any environment that
 * merely touches this class, and the recipe seam next door reads the api alone. Names keep that surface at
 * {@code thaumcraft.api.*} and nothing else.</p>
 *
 * <p><b>Checked against {@code Thaumcraft-1.7.10-4.2.3.5a}.</b> {@code ConfigBlocks} registers the two blocks under its
 * own mod id ({@code ConfigBlocks.java:254} {@code "blockMetalDevice"}, {@code :258} {@code "blockTable"}), and
 * {@code ConfigItems} registers the two items explicitly ({@code ConfigItems.java:225} {@code "WandCasting"},
 * {@code :336} {@code "BlockJarNodeItem"}); the mod id is {@code "Thaumcraft"}. The metadata values are the
 * discriminator inside a block: {@code BlockTable.createTileEntity} builds a {@code TileArcaneWorkbench} for meta
 * {@code 15} ({@code BlockTable.java:80-81}, the only meta the creative tab adds, {@code :70}), and
 * {@code BlockMetalDevice} builds a {@code TileCrucible} for meta {@code 0} ({@code :375}).</p>
 *
 * <p><b>The wand's vis is read and written as NBT, because that is exactly what the mod does.</b>
 * {@code ItemWandCasting.getVis} answers {@code 0} unless the stack carries a tag compound with the aspect's own tag,
 * and otherwise returns that integer ({@code ItemWandCasting.java:610}); {@code storeVis} writes the same key
 * ({@code :611}). {@code Aspect.getTag()} is the key ({@code Aspect.java:74}). Reading and writing those keys here is
 * therefore not a reimplementation of a rule - it is the rule, minus the class load. The one thing that does <b>not</b>
 * come out of the stack is the capacity: {@code getMaxVis} multiplies the rod's own capacity by 100, or 150 for a
 * sceptre ({@code :36-38}), and the rod is a {@code common} object, so {@link #pe$wandStatus} reports stored vis without
 * a denominator and never guesses one.</p>
 *
 * <p><b>Item aspects come from the api, per item.</b> {@code ThaumcraftApiHelper.getObjectAspects} forwards to the
 * internal implementation ({@code ThaumcraftApiHelper.java:94}) and answers <b>one item's</b> aspects, never a stack's,
 * and {@code null} where no data exists - with Thaumcraft absent it is the dummy implementation, which answers
 * {@code null} rather than throwing. {@link #pe$aspectsOf} therefore multiplies by {@code stackSize} itself and turns a
 * null or an exception into an empty map.</p>
 */
public final class PeThaumcraftLink {

    private PeThaumcraftLink() {}

    /** The mod id every lookup below is made under. */
    private static final String PE_MOD_ID = "Thaumcraft";

    /** The registry names of the four blocks and items this seam recognises ({@code ConfigBlocks}/{@code ConfigItems}). */
    private static final String PE_BLOCK_TABLE = "blockTable";
    private static final String PE_BLOCK_METAL_DEVICE = "blockMetalDevice";
    private static final String PE_ITEM_WAND = "WandCasting";
    private static final String PE_ITEM_JAR_NODE = "BlockJarNodeItem";

    /** The two metadata values that select the tile entity inside those two blocks. */
    private static final int PE_META_ARCANE_WORKBENCH = 15;
    private static final int PE_META_CRUCIBLE = 0;

    /**
     * 节点那一行的长度上限（字符）：超过了才退化成 {@code node 6 aspects 3000}。留 64 是为了让六个原质（例如
     * {@code node aer 500 aqua 500 ignis 500 ordo 500 perditio 500 terra 500}，63 字符）完整印出来。
     */
    private static final int PE_NODE_STATUS_MAX = 64;

    private static Block pe$tableBlock;
    private static boolean pe$tableKnown;
    private static Block pe$metalDeviceBlock;
    private static boolean pe$metalDeviceKnown;
    private static Item pe$wandItem;
    private static boolean pe$wandKnown;
    private static Item pe$jarNodeItem;
    private static boolean pe$jarNodeKnown;

    /** Whether Thaumcraft is installed in this game; {@code false} makes every method below answer its neutral value. */
    public static boolean pe$present() {
        return Integration.thaumcraft;
    }

    /**
     * A registry lookup that remembers a hit and retries a miss.
     *
     * <p>A miss is not cached on purpose: these lookups happen as early as a block's first panel call, which on a broken
     * load order can precede Thaumcraft's own {@code registerBlock}/{@code registerItem}. Both maps are cheap reads, so
     * asking again costs nothing while caching a {@code null} would disable this seam for the whole session.</p>
     */
    private static Block pe$block(String name, boolean wantTable) {
        if (wantTable ? pe$tableKnown : pe$metalDeviceKnown) return wantTable ? pe$tableBlock : pe$metalDeviceBlock;
        final Block found = GameRegistry.findBlock(PE_MOD_ID, name);
        if (found == null) return null;
        if (wantTable) {
            pe$tableBlock = found;
            pe$tableKnown = true;
        } else {
            pe$metalDeviceBlock = found;
            pe$metalDeviceKnown = true;
        }
        return found;
    }

    /** The same contract as {@link #pe$block}: a hit sticks, a miss is asked again on the next call. */
    private static Item pe$item(String name, boolean wantWand) {
        if (wantWand ? pe$wandKnown : pe$jarNodeKnown) return wantWand ? pe$wandItem : pe$jarNodeItem;
        final Item found = GameRegistry.findItem(PE_MOD_ID, name);
        if (found == null) return null;
        if (wantWand) {
            pe$wandItem = found;
            pe$wandKnown = true;
        } else {
            pe$jarNodeItem = found;
            pe$jarNodeKnown = true;
        }
        return found;
    }

    /**
     * Whether the stack places Thaumcraft's arcane workbench: the registered {@code blockTable} block item at metadata
     * {@code 15}, the meta whose tile entity is {@code TileArcaneWorkbench} ({@code BlockTable.java:80-81}).
     */
    public static boolean pe$isArcaneWorkbench(ItemStack stack) {
        return pe$blockItemMatches(stack, PE_BLOCK_TABLE, PE_META_ARCANE_WORKBENCH, true);
    }

    /**
     * Whether the stack places Thaumcraft's crucible: the registered {@code blockMetalDevice} block item at metadata
     * {@code 0} ({@code BlockMetalDevice.java:375}). Every other meta of that block is something else - alembic, bellows,
     * lamp - and is not a crucible.
     */
    public static boolean pe$isCrucible(ItemStack stack) {
        return pe$blockItemMatches(stack, PE_BLOCK_METAL_DEVICE, PE_META_CRUCIBLE, false);
    }

    private static boolean pe$blockItemMatches(ItemStack stack, String name, int meta, boolean table) {
        if (!pe$present() || stack == null) return false;
        try {
            final Item item = stack.getItem();
            if (item == null) return false;
            final Block block = pe$block(name, table);
            return block != null && item == Item.getItemFromBlock(block) && stack.getItemDamage() == meta;
        } catch (LinkageError absent) {
            return false;
        }
    }

    /** Whether the stack is Thaumcraft's casting wand or sceptre - one item, {@code "WandCasting"} ({@code ConfigItems.java:225}). */
    public static boolean pe$isWand(ItemStack stack) {
        if (!pe$present() || stack == null) return false;
        try {
            final Item item = stack.getItem();
            return item != null && item == pe$item(PE_ITEM_WAND, true);
        } catch (LinkageError absent) {
            return false;
        }
    }

    /** Whether the stack is Thaumcraft's jarred node ({@code "BlockJarNodeItem"}, {@code ConfigItems.java:336}). */
    public static boolean pe$isJarNode(ItemStack stack) {
        if (!pe$present() || stack == null) return false;
        try {
            final Item item = stack.getItem();
            return item != null && item == pe$item(PE_ITEM_JAR_NODE, false);
        } catch (LinkageError absent) {
            return false;
        }
    }

    /**
     * The aspects one stack of the given item is made of, <b>already multiplied by {@code stackSize}</b>, keyed
     * {@code Aspect.getTag()} and in the mod's own order; an empty map for a {@code null} stack, for an item with no
     * aspect data, for one whose size is not positive, and for anything that goes wrong while asking.
     *
     * <p>{@code ThaumcraftApiHelper.getObjectAspects} answers one item, never a stack
     * ({@code ThaumcraftApiHelper.java:94}), which is why the multiplication is here and not at the call site. Nothing
     * from it escapes by reference: the map is built fresh on every call, so a caller may keep or mutate it.</p>
     */
    public static Map<String, Integer> pe$aspectsOf(ItemStack stack) {
        if (!pe$present() || stack == null || stack.stackSize <= 0) return Collections.emptyMap();
        try {
            final AspectList aspects = ThaumcraftApiHelper.getObjectAspects(stack);
            if (aspects == null) return Collections.emptyMap();
            final int size = stack.stackSize;
            final Map<String, Integer> out = new LinkedHashMap<String, Integer>();
            for (Aspect aspect : aspects.getAspects()) {
                if (aspect == null) continue;
                final int amount = aspects.getAmount(aspect) * size;
                if (amount > 0) out.put(aspect.getTag(), Integer.valueOf(amount));
            }
            return out;
        } catch (Throwable anything) {
            // 源质只是报价：任何一个物品取不到数据都只能是"没有源质"，不能把调用方炸掉。
            return Collections.emptyMap();
        }
    }

    /**
     * The aspects a jarred node carries, keyed {@code Aspect.getTag()} and <b>not</b> multiplied by anything - a node
     * holds one charge, whatever the stack size says. Empty for a stack that is not a jarred node and for one whose node
     * has no aspects; the container interface answers {@code null} in that case ({@code IEssentiaContainerItem.java:6},
     * implemented at {@code ItemJarNode.java:32} and {@code :184}).
     */
    public static Map<String, Integer> pe$jarEssentia(ItemStack stack) {
        if (!pe$isJarNode(stack)) return Collections.emptyMap();
        try {
            final Item item = stack.getItem();
            if (!(item instanceof IEssentiaContainerItem)) return Collections.emptyMap();
            final AspectList aspects = ((IEssentiaContainerItem) item).getAspects(stack);
            if (aspects == null) return Collections.emptyMap();
            final Map<String, Integer> out = new LinkedHashMap<String, Integer>();
            for (Aspect aspect : aspects.getAspects()) {
                if (aspect == null) continue;
                final int amount = aspects.getAmount(aspect);
                if (amount > 0) out.put(aspect.getTag(), Integer.valueOf(amount));
            }
            return out;
        } catch (Throwable anything) {
            return Collections.emptyMap();
        }
    }

    /** The vis this wand stores of one aspect, by its NBT tag; {@code 0} for a wand that never stored any of it. */
    public static int pe$wandVis(ItemStack wand, String aspect) {
        if (!pe$isWand(wand) || aspect == null) return 0;
        final NBTTagCompound tag = wand.getTagCompound();
        return tag == null ? 0 : tag.getInteger(aspect);
    }

    /**
     * Whether the wand can pay every entry of {@code cost} at once, keyed {@code Aspect.getTag()}.
     *
     * <p><b>An empty cost is payable by anything</b> - a recipe that spends no vis needs no wand, so this answers
     * {@code true} without asking for one. Every other cost needs the wand itself and, aspect by aspect, at least the
     * amount asked for.</p>
     */
    public static boolean pe$wandCanPay(ItemStack wand, Map<String, Integer> cost) {
        if (cost == null || cost.isEmpty()) return true;
        if (!pe$isWand(wand)) return false;
        try {
            final Map<String, Integer> stored = pe$wandContents(wand);
            for (Map.Entry<String, Integer> entry : cost.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                final Integer have = stored.get(entry.getKey());
                if (have == null || have.intValue() < entry.getValue().intValue()) return false;
            }
            return true;
        } catch (LinkageError absent) {
            return false;
        }
    }

    /**
     * Pays every entry of {@code cost} out of the wand, <b>atomically</b>: {@link #pe$wandCanPay} decides first and
     * writes nothing, and only a payment it accepted reaches the stack, so a refused cost leaves every aspect exactly as
     * it was. Answers {@code true} when the whole cost was taken (or when there was nothing to take), {@code false}
     * when nothing was written.
     *
     * <p>Subtraction is the mod's own arithmetic: {@code storeVis(wand, aspect, getVis(wand, aspect) - amount)}
     * ({@code ItemWandCasting.java:610-611}). The compound is created only when the payment really has an entry to
     * write, which cannot happen for a wand that passed {@link #pe$wandCanPay} with a non-empty cost.</p>
     */
    public static boolean pe$wandPay(ItemStack wand, Map<String, Integer> cost) {
        if (cost == null || cost.isEmpty()) return true;
        if (!pe$wandCanPay(wand, cost)) return false;
        try {
            NBTTagCompound tag = wand.getTagCompound();
            if (tag == null) {
                tag = new NBTTagCompound();
                wand.stackTagCompound = tag;
            }
            for (Map.Entry<String, Integer> entry : cost.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null || entry.getValue().intValue() <= 0) continue;
                tag.setInteger(entry.getKey(), tag.getInteger(entry.getKey()) - entry.getValue().intValue());
            }
            return true;
        } catch (LinkageError absent) {
            return false;
        }
    }

    /**
     * A short line for a panel or a status string: {@code wand aer 12 terra 3} listing every primal aspect the wand
     * actually stores, {@code wand} for one that stores none, {@code no wand} for anything that is not a casting wand,
     * and {@code thaumcraft absent} when the mod is not installed. <b>No denominators:</b> capacity is the rod's, and the
     * rod is a {@code common} object this seam does not load (see the class doc). Never throws and never answers
     * {@code null}.
     */
    public static String pe$wandStatus(ItemStack wand) {
        if (!pe$present()) return "thaumcraft absent";
        if (!pe$isWand(wand)) return "no wand";
        try {
            final StringBuilder out = new StringBuilder("wand");
            final NBTTagCompound tag = wand.getTagCompound();
            if (tag != null) {
                for (Aspect aspect : Aspect.getPrimalAspects()) {
                    if (aspect == null) continue;
                    final int vis = tag.getInteger(aspect.getTag());
                    if (vis <= 0) continue;
                    out.append(' ').append(aspect.getTag()).append(' ').append(vis);
                }
            }
            return out.toString();
        } catch (LinkageError absent) {
            return "no wand";
        }
    }

    /**
     * A short line for a node, the twin of {@link #pe$wandStatus(ItemStack)} on a <b>node tier</b>, where an area's
     * power slot holds a jarred node instead of a rod: {@code node} for a jar whose aspects answer nothing, {@code no node}
     * for anything that is not a jarred node, and {@code thaumcraft absent} when the mod is not installed. The aspect list
     * itself is {@link #pe$nodeStatus(Map)}, which names <b>every</b> non-zero aspect. Never throws, never answers null.
     */
    public static String pe$nodeStatus(ItemStack node) {
        if (!pe$present()) return "thaumcraft absent";
        if (!pe$isJarNode(node)) return "no node";
        try {
            return pe$nodeStatus(pe$jarEssentia(node));
        } catch (Throwable anything) {
            return "node";
        }
    }

    /**
     * 节点那一行的正文：<b>列出全部非零源质</b>，从多到少——{@code node aer 500 aqua 500 ignis 500 ordo 500 perditio 500
     * terra 500}。六个原质都非零就印六个：玩家读到 {@code node aer 500 terra 500 ignis 500} 以为只读到三种，原因不是
     * 节点只带三种，而是旧版只印前三种（{@code PE_NODE_ASPECTS = 3}）。
     *
     * <p>放不下面板时才退化成 {@code node 6 aspects 3000}——<b>种类数 + 总量</b>，绝不只截前几个而不给总量：玩家要能
     * 分辨"读到六种、共 3000"和"读到三种"两件事。折行由面板自己做（{@code PEGTHatchPatternGui} 的两行状态区），这里
     * 只保证交出去的那一行是完整的一句。纯算术：只碰 {@code Map} 与 {@code int}，测试可直接断言。</p>
     */
    public static String pe$nodeStatus(Map<String, Integer> aspects) {
        if (aspects == null || aspects.isEmpty()) return "node";
        final Map<String, Integer> rest = new LinkedHashMap<String, Integer>(aspects);
        int kinds = 0;
        int total = 0;
        for (Map.Entry<String, Integer> entry : rest.entrySet()) {
            final Integer amount = entry.getValue();
            if (amount == null || amount.intValue() <= 0) continue;
            kinds++;
            total += amount.intValue();
        }
        if (kinds == 0) return "node";
        final StringBuilder full = new StringBuilder("node");
        int listed = 0;
        while (listed < kinds) {
            String best = null;
            int amount = 0;
            for (Map.Entry<String, Integer> entry : rest.entrySet()) {
                final Integer value = entry.getValue();
                if (value == null || value.intValue() <= 0) continue;
                if (best == null || value.intValue() > amount) {
                    best = entry.getKey();
                    amount = value.intValue();
                }
            }
            if (best == null) break;
            full.append(' ').append(best).append(' ').append(amount);
            rest.remove(best);
            listed++;
        }
        return full.length() <= PE_NODE_STATUS_MAX ? full.toString() : "node " + kinds + " aspects " + total;
    }

    /**
     * What the wand stores, aspect by aspect, keyed {@code Aspect.getTag()}; every primal aspect is present, so an
     * aspect the wand never held answers {@code 0} rather than being missing. Empty for a stack that is not a wand.
     */
    private static Map<String, Integer> pe$wandContents(ItemStack wand) {
        final Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        final NBTTagCompound tag = wand.getTagCompound();
        for (Aspect aspect : Aspect.getPrimalAspects()) {
            if (aspect == null) continue;
            out.put(aspect.getTag(), Integer.valueOf(tag == null ? 0 : tag.getInteger(aspect.getTag())));
        }
        return out;
    }
}
