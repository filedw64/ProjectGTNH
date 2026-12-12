package moze_intel.projecte.integration.gt;

import java.util.Map;
import java.util.Random;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import moze_intel.projecte.integration.Integration;

/**
 * <b>Role 56's arithmetic and the pure note's own use</b> ({@link HatchRole#RESEARCH_TABLE_CELESTIAL}): what one settlement
 * costs, how the six primordial aspects are checked, and what a right click on a pure note does to the player's research and
 * warp.
 *
 * <p><b>Why the mod is reached by name and not by import.</b> Everything here is either plain arithmetic or Minecraft's own
 * {@link ItemStack}/{@link NBTTagCompound}/{@link EntityPlayer}; not one Thaumcraft type is named, and the five calls that do
 * reach the mod - the research note's key, {@code completeResearch}, {@code ThaumcraftApi#getWarp}, the four warp
 * numbers of {@code IPlayerKnowledge} and the two warp additions - go through {@code Class.forName}. Two reasons, and the
 * second is the one that shaped the class: the ports of this mod must link without Thaumcraft (see
 * {@code MTEHatchThaumcraftArcanePort}), and <b>the unit test JVM cannot load a single Thaumcraft class</b> - it compiles
 * against the mod with {@code compileOnly} - so a class that imported one could not be tested at all. Reflection keeps this
 * file loadable on a bare JVM, which is what makes {@link #pe$warp}, {@link #pe$ladder} and {@link #pe$shortfall} unit
 * testable.</p>
 *
 * <p><b>The warp rule in one line: permanent warp only ever goes down.</b> {@link #pe$ladder} maps the three tiers one rung
 * down - permanent to sticky, sticky to temporary, temporary to nothing - and the discovery's own point value is added as
 * <b>sticky</b> ({@code Thaumcraft#addStickyWarpToPlayer}); no call in this class raises permanent warp, by name or by
 * reflection, and the knowledge object's only permanent-warp write is the ladder's own zero (see {@link #pe$use}).</p>
 */
public final class PeHeavenlyResearchTable {

    // ---------------------------------------------------------------- what one settlement costs

    /** Of each primordial aspect, this much: six aspects of ten, the user's price for one pure note. */
    public static final int PE_PRIMAL_COST = 10;

    /** NBT key of the research key copied into a pure note; the only key this mod writes on that item. */
    public static final String NBT_PURE_KEY = "pePureKey";

    /** No node is bound to the block, so there is nothing to draw from. */
    public static final String PE_NO_NODE = "no bound node";
    /** The bound node's chunk is not loaded, so its aspects cannot be read - a different answer from "no node". */
    public static final String PE_NODE_UNLOADED = "node unloaded";
    /** One of the six primordial aspects is below {@link #PE_PRIMAL_COST}; the whole settlement is refused. */
    public static final String PE_ESSENTIA_SHORT = "essentia short";
    /** The input slot holds no research note. */
    public static final String PE_NO_INPUT = "no research note";
    /** The research note carries no research key, so the pure note it would become could never finish anything. */
    public static final String PE_NO_KEY = "no research key";
    /** The ME output refused the product. */
    public static final String PE_NO_OUTPUT = "no output space";

    /** The mod's main class, reached as a name; its {@code proxy} field is the way in. */
    private static final String PE_THAUMCRAFT = "thaumcraft.common.Thaumcraft";
    /** {@code thaumcraft.common.Thaumcraft#proxy}. */
    private static final String PE_PROXY_FIELD = "proxy";
    /** The research manager's own class, reached by name for {@code getData}. */
    private static final String PE_RESEARCH_MANAGER_CLASS = "thaumcraft.common.lib.research.ResearchManager";
    /** The research manager, through the proxy's own accessor. */
    private static final String PE_RESEARCH_MANAGER = "getResearchManager";
    /** {@code ResearchManager#completeResearch(EntityPlayer, String)} - the mod's own "this research is done". */
    private static final String PE_COMPLETE_RESEARCH = "completeResearch";
    /** {@code ResearchManager#getData(ItemStack)} - the accessor that answers a note's key. */
    private static final String PE_NOTE_DATA = "getData";
    /** The public field of that data object holding the note's research key. */
    private static final String PE_NOTE_KEY_FIELD = "key";
    /** {@code thaumcraft.api.ThaumcraftApi#getWarp(String)} - what a discovery would have granted. */
    private static final String PE_THAUMCRAFT_API = "thaumcraft.api.ThaumcraftApi";
    private static final String PE_GET_WARP = "getWarp";
    /** {@code Thaumcraft#addWarpToPlayer(EntityPlayer, int, boolean)}. */
    private static final String PE_ADD_WARP = "addWarpToPlayer";
    /** {@code Thaumcraft#addStickyWarpToPlayer(EntityPlayer, int)} - sticky only, deliberately. */
    private static final String PE_ADD_STICKY = "addStickyWarpToPlayer";
    /** {@code ConfigItems}, the class that holds the research-note item, reached by name rather than imported. */
    private static final String PE_CONFIG_ITEMS = "thaumcraft.common.config.ConfigItems";
    /** Its research-note field ({@code ConfigItems.java:225} registers it as {@code "ResearchNotes"}). */
    private static final String PE_RESEARCH_NOTE_FIELD = "itemResearchNotes";
    /** {@link #pe$researchNote()}'s answer, resolved once. */
    private static volatile Item PE_NOTE_ITEM;
    /** The proxy's knowledge accessor and the six knowledge calls this class is allowed to make. */
    private static final String PE_KNOWLEDGE = "getPlayerKnowledge";
    private static final String PE_WARP_PERM = "getWarpPerm";
    private static final String PE_WARP_STICKY = "getWarpSticky";
    private static final String PE_WARP_TEMP = "getWarpTemp";
    private static final String PE_SET_PERM = "setWarpPerm";
    private static final String PE_SET_STICKY = "setWarpSticky";
    private static final String PE_SET_TEMP = "setWarpTemp";

    private PeHeavenlyResearchTable() {}

    // ---------------------------------------------------------------- the arithmetic (plain Java, unit tested)

    /**
     * <b>Which of the six aspects is short, or {@code null} when every one of them can pay.</b> The whole settlement is
     * refused on the first short aspect: nothing is written, nothing is drawn, and the note stays where it is. Answered as
     * the tag so the status line can name it, with {@link #pe$shortfallText} for the line itself.
     */
    public static String pe$shortfall(Map<String, Integer> held, String[] tags, int need) {
        if (tags == null) return null;
        for (int i = 0; i < tags.length; i++) {
            final String tag = tags[i];
            if (tag == null) continue;
            if (pe$amount(held, tag) < need) return tag;
        }
        return null;
    }

    /** How much of that aspect a map holds; a missing aspect is zero, never a null that leaks into arithmetic. */
    public static int pe$amount(Map<String, Integer> held, String tag) {
        if (held == null || tag == null) return 0;
        final Integer amount = held.get(tag);
        return amount == null ? 0 : amount.intValue();
    }

    /** The status line for one short aspect: "essentia short aer 6 < 10". */
    public static String pe$shortfallText(String tag, int held, int need) {
        return PE_ESSENTIA_SHORT + " " + tag + " " + held + " < " + need;
    }

    /**
     * <b>The user's B scheme: the discovery's warp is halved while the coin keeps coming up heads, and at least one point
     * always lands.</b> Exactly {@code int add = W; while (add > 1 && rand.nextBoolean()) add /= 2;} - so a warp of {@code 0}
     * grants nothing, a warp of {@code 1} is 1, and every answer is a power-of-two step down from the original that never
     * falls below one. The dice come off the server's own {@code player.worldObj.rand}, which is why this takes the source as
     * an argument: the test can hand it a coin it controls.
     */
    public static int pe$warp(int warp, Random rand) {
        if (warp <= 0) return 0;
        if (rand == null) return 1;
        int add = warp;
        while (add > 1 && rand.nextBoolean()) add /= 2;
        return add;
    }

    /**
     * <b>The whole existing warp, one rung down</b>: permanent becomes sticky, sticky becomes temporary, temporary becomes
     * nothing, and nothing merges - the old temporary is simply gone. Answered as {@code {perm, sticky, temp}} so the only
     * writer reads one array instead of recomputing an order, and the first element is always {@code 0}: permanent warp cannot
     * grow through this method, by construction rather than by review.
     */
    public static int[] pe$ladder(int perm, int sticky, int temp) {
        return new int[] { 0, Math.max(0, perm), Math.max(0, sticky) };
    }

    // ---------------------------------------------------------------- the pure note

    /** The research key written into a pure note, or {@code null} when it carries none. */
    public static String pe$key(ItemStack stack) {
        return stack == null ? null : pe$keyOf(stack.getTagCompound());
    }

    /** {@link #pe$key} on a bare tag, so the read is testable without an {@link ItemStack}. */
    public static String pe$keyOf(NBTTagCompound tag) {
        if (tag == null || !tag.hasKey(NBT_PURE_KEY)) return null;
        final String key = tag.getString(NBT_PURE_KEY);
        return key == null || key.isEmpty() ? null : key;
    }

    /**
     * <b>One pure note carrying that research note's key.</b> The count is one and there is no amplification of any kind: this
     * is a conversion, so no spectral role may multiply it - a "pure" note that arrived twice from one note would double a
     * research's completion for a single settlement. The key is copied only when the note really carries one; a note without a
     * key produces a note that does nothing, which the caller refuses before it gets here ({@link #PE_NO_KEY}).
     */
    public static ItemStack pe$pure(Item pureItem, ItemStack note) {
        if (pureItem == null) return null;
        final ItemStack pure = new ItemStack(pureItem, 1);
        final String key = pe$researchKey(note);
        if (key == null || key.isEmpty()) return null;
        NBTTagCompound tag = pure.getTagCompound();
        if (tag == null) {
            tag = new NBTTagCompound();
            pure.setTagCompound(tag);
        }
        tag.setString(NBT_PURE_KEY, key);
        return pure;
    }

    // ---------------------------------------------------------------- the right click

    /**
     * <b>One right click on a pure note, on the server only.</b> The order is the rule of this wave:
     * <ol>
     * <li>read the key, and do nothing at all without one;</li>
     * <li>read the player's three warp numbers <em>before</em> anything is written, so a build whose knowledge cannot be
     * asked stops here instead of half-applying a reward;</li>
     * <li>finish the research ({@code ResearchManager#completeResearch});</li>
     * <li>roll the discovery's own warp ({@link #pe$warp}) and write the whole ladder down one rung
     * ({@link #pe$ladder}), then one <b>zero-delta</b> {@code addWarpToPlayer(player, 0, false)} so the client is sent the
     * new numbers - the setters above write the server's knowledge and broadcast nothing;</li>
     * <li>add the rolled points as <b>sticky</b> ({@code addStickyWarpToPlayer}), never as permanent;</li>
     * <li>spend the note.</li>
     * </ol>
     *
     * @return whether the note did something, i.e. whether one should be spent
     */
    public static boolean pe$use(ItemStack stack, EntityPlayer player) {
        if (!Integration.thaumcraft || stack == null || stack.stackSize <= 0 || player == null) return false;
        try {
            final String key = pe$key(stack);
            if (key == null) return false;
            final Object knowledge = pe$knowledge();
            if (knowledge == null) return false;
            final String who = player.getCommandSenderName();
            final Integer perm = pe$readWarp(knowledge, PE_WARP_PERM, who);
            final Integer sticky = pe$readWarp(knowledge, PE_WARP_STICKY, who);
            final Integer temp = pe$readWarp(knowledge, PE_WARP_TEMP, who);
            if (perm == null || sticky == null || temp == null) return false;
            if (!pe$complete(player, key)) return false;
            final int add = pe$warp(pe$warpOf(key), player.worldObj == null ? null : player.worldObj.rand);
            final int[] now = pe$ladder(perm.intValue(), sticky.intValue(), temp.intValue());
            // 三档整体降一档:旧的临时丢弃,旧的永久落到粘性上。永久在这里恒为 0,这是"只减不增"的唯一写法。
            if (!pe$writeWarp(knowledge, PE_SET_PERM, who, now[0])
                || !pe$writeWarp(knowledge, PE_SET_STICKY, who, now[1])
                || !pe$writeWarp(knowledge, PE_SET_TEMP, who, now[2])) {
                return false;
            }
            // 零增量:上面三次 set* 只改服务端知识、不发包,这一次 addWarpToPlayer(+0) 才是让客户端数字跟上来的那一次调用。
            pe$sync(player);
            if (!pe$addSticky(player, add)) {
                // 上层调用不可用时退回同一套 set*(粘性,绝不是永久),点数不会因为反射失败而丢失。
                pe$writeWarp(knowledge, PE_SET_STICKY, who, now[1] + add);
            }
            stack.stackSize--;
            return true;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.research.use", t);
            return false;
        }
    }

    // ---------------------------------------------------------------- the five calls into the mod

    /** The research key a Thaumcraft research note carries, or {@code null} for a stack that carries none. */
    public static String pe$researchKey(ItemStack note) {
        if (!Integration.thaumcraft || note == null) return null;
        try {
            final Class<?> manager = pe$type(PE_RESEARCH_MANAGER_CLASS);
            if (manager != null) {
                final Object data = manager.getMethod(PE_NOTE_DATA, ItemStack.class).invoke(null, note);
                if (data != null) {
                    final Object key = data.getClass().getField(PE_NOTE_KEY_FIELD).get(data);
                    if (key instanceof String && !((String) key).isEmpty()) return (String) key;
                }
            }
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.research.key", t);
        }
        // 上一条是模组自己的访问器;取不到时才看两个已知的 NBT 键,免得一个改名就让整行收不了笔记。
        final NBTTagCompound tag = note.getTagCompound();
        if (tag != null) {
            if (tag.hasKey("key") && !tag.getString("key").isEmpty()) return tag.getString("key");
            if (tag.hasKey("research") && !tag.getString("research").isEmpty()) return tag.getString("research");
        }
        return null;
    }

    /** Finishes that research for that player; {@code false} when the mod cannot be reached. */
    private static boolean pe$complete(EntityPlayer player, String key) {
        try {
            final Object proxy = pe$proxy();
            if (proxy == null) return false;
            final Object manager = proxy.getClass().getMethod(PE_RESEARCH_MANAGER).invoke(proxy);
            if (manager == null) return false;
            manager.getClass().getMethod(PE_COMPLETE_RESEARCH, EntityPlayer.class, String.class).invoke(manager, player,
                key);
            return true;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.research.complete", t);
            return false;
        }
    }

    /** What that research would have granted as permanent warp ({@code ThaumcraftApi#getWarp}); {@code 0} when unreachable. */
    public static int pe$warpOf(String key) {
        if (!Integration.thaumcraft || key == null) return 0;
        try {
            final Class<?> api = pe$type(PE_THAUMCRAFT_API);
            if (api == null) return 0;
            final Object warp = api.getMethod(PE_GET_WARP, String.class).invoke(null, key);
            return warp instanceof Integer ? ((Integer) warp).intValue() : 0;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.research.warpof", t);
            return 0;
        }
    }

    /** The player's knowledge object, the one place the four warp numbers live. */
    private static Object pe$knowledge() {
        try {
            final Object proxy = pe$proxy();
            if (proxy == null) return null;
            return proxy.getClass().getMethod(PE_KNOWLEDGE).invoke(proxy);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.research.knowledge", t);
            return null;
        }
    }

    /** The mod's own proxy, the way every call above reaches it. */
    private static Object pe$proxy() {
        try {
            final Class<?> main = pe$type(PE_THAUMCRAFT);
            return main == null ? null : main.getField(PE_PROXY_FIELD).get(null);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.research.proxy", t);
            return null;
        }
    }

    /** One of the three warp tiers, or {@code null} when it cannot be read. */
    private static Integer pe$readWarp(Object knowledge, String getter, String who) {
        try {
            final Object amount = knowledge.getClass().getMethod(getter, String.class).invoke(knowledge, who);
            return amount instanceof Integer ? (Integer) amount : null;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.research.readwarp", t);
            return null;
        }
    }

    /** One of the three warp tiers written back; {@code false} when the write did not land. */
    private static boolean pe$writeWarp(Object knowledge, String setter, String who, int amount) {
        try {
            knowledge.getClass().getMethod(setter, String.class, int.class).invoke(knowledge, who, Integer.valueOf(amount));
            return true;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.research.writewarp", t);
            return false;
        }
    }

    /** The zero-delta upper-level call whose only job is to broadcast the three numbers written above. */
    private static void pe$sync(EntityPlayer player) {
        try {
            pe$type(PE_THAUMCRAFT).getMethod(PE_ADD_WARP, EntityPlayer.class, int.class, boolean.class)
                .invoke(null, player, Integer.valueOf(0), Boolean.FALSE);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.research.sync", t);
        }
    }

    /** Sticky warp, the only tier this class ever raises. */
    private static boolean pe$addSticky(EntityPlayer player, int amount) {
        if (amount <= 0) return true;
        try {
            pe$type(PE_THAUMCRAFT).getMethod(PE_ADD_STICKY, EntityPlayer.class, int.class)
                .invoke(null, player, Integer.valueOf(amount));
            return true;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.research.addsticky", t);
            return false;
        }
    }

    /**
     * <b>The mod's research-note item, resolved by field name</b> so a port can compare by identity without importing
     * {@code ConfigItems}; {@code null} when the mod is absent, in which case the caller falls back to the registry name.
     * Resolved once and kept: the field never changes after pre-init.
     */
    public static Item pe$researchNote() {
        Item note = PE_NOTE_ITEM;
        if (note != null) return note;
        try {
            final Class<?> config = pe$type(PE_CONFIG_ITEMS);
            if (config == null) return null;
            final Object field = config.getField(PE_RESEARCH_NOTE_FIELD).get(null);
            if (field instanceof Item) {
                note = (Item) field;
                PE_NOTE_ITEM = note;
            }
            return note;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.research.noteitem", t);
            return null;
        }
    }

    /** A class by name, not initialised, or {@code null} when it is not on the classpath. */
    private static Class<?> pe$type(String name) {
        try {
            return Class.forName(name, false, PeHeavenlyResearchTable.class.getClassLoader());
        } catch (Throwable absent) {
            return null;
        }
    }
}
