package moze_intel.projecte.integration.NEI;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.SlotCrafting;
import net.minecraft.item.ItemStack;

/**
 * <b>一次性取证通道（临时，交付前整体撤除）。</b>把 NEI 合成链失败现场需要的一切写进
 * {@code <游戏目录>/pe-diag4/chain.txt}，格式统一 {@code TAG|k=v|k=v}。
 *
 * <p>本整合包里 {@code PELogger}/{@code System.out} 都不进 {@code latest.log}，所以只能写文件。</p>
 *
 * <p><b>三条自我约束。</b>① 任何异常都在这里结束，绝不外抛；② 只读、绝不改变任何返回值或控制流；
 * ③ 全局 30000 行写满即永久静默，且**相邻完全相同的行会被丢弃**（时间线采样否则会把配额吃光）。</p>
 */
public final class PeChainProbe {

    private static final int MAX_LINES = 30000;
    private static final String DIR = "pe-diag4";
    private static final String FILE = "chain.txt";

    private static Writer out;
    private static boolean resolved;
    private static boolean full;
    private static int lines;
    private static String last;

    /** 时间线：{@code RecipeChainMath.of} 一被调用就开始，之后每 tick 记一行，最多 {@link #TICK_LIMIT} 行。 */
    private static int ticksLeft;
    public static final int TICK_LIMIT = 200;
    /** 相邻相同行去重的“指纹”，由调用方拼。 */
    private static String lastTickSig;

    private static boolean snapshotDone;

    // ---------------------------------------------------------------- 按标签配额（防饿死）

    /**
     * 关键标签：各自 3000 行、**互不侵占**、也不受全局上限约束。
     * 六个标签合计 18000，加噪声池 6000 = 24000 < {@link #MAX_LINES}，所以全局兜底永远不会先于本预算生效。
     */
    private static final int KEY_BUDGET = 3000;
    /** 噪声标签共用的池：{@code M}（矩阵变化）与 {@code T}（逐 tick 时间线）从这里取，写满即停。 */
    private static final int NOISE_BUDGET = 6000;

    private static final Set<String> KEY_TAGS;
    static {
        Set<String> s = new HashSet<>();
        s.add("X");
        s.add("S");
        s.add("H");
        s.add("A");
        s.add("K");
        s.add("Q");
        s.add("C");      // 链本身算出来的 bookmarks/outputRecipes —— 关键证据，绝不能与 M/T 共享池子
        KEY_TAGS = s;
    }

    /** 每个标签已写行数；键为标签名（{@code K|before} 记为 {@code K}）。 */
    private static final Map<String, int[]> BY_TAG = new HashMap<>();
    /** 每个标签是否已经写过 {@code tag|firstSeen=1}。这一行不占预算。 */
    private static final Set<String> FIRST_SEEN = new HashSet<>();
    /** {@code M}/{@code T} 共用的已写行数。 */
    private static int noiseLines;

    /** 链活跃窗口：{@code RecipeChainMath.of} 一被调用就置位，之后 400 tick 内 {@code M/T} 才允许写。 */
    private static int activeLeft;
    private static final int ACTIVE_TICKS = 400;

    private PeChainProbe() {}

    // ---------------------------------------------------------------- 通道

    public static void line(String text) {
        if (full) return;
        synchronized (PeChainProbe.class) {
            if (full) return;
            try {
                if (text == null) return;
                if (text.equals(last)) return;            // 相邻完全相同 → 丢
                final String tag = tagOf(text);
                final boolean key = KEY_TAGS.contains(tag);
                // ① 按标签预算：关键标签看自己的 3000，噪声标签看共用的 6000。写满只停本类，不停别的标签。
                if (key) {
                    int[] c = BY_TAG.get(tag);
                    if (c == null) { c = new int[1]; BY_TAG.put(tag, c); }
                    if (c[0] >= KEY_BUDGET) return;
                } else if (!tag.isEmpty()) {
                    if (noiseLines >= NOISE_BUDGET) return;
                }
                // ② 全局兜底（预算合计 24000 < MAX_LINES，所以正常路径下不会先于 ① 生效）。
                if (lines >= MAX_LINES) {
                    full = true;
                    return;
                }
                Writer w = writer();
                if (w == null) {
                    full = true;
                    return;
                }
                // ③ 每个标签首次写入时先落一行 firstSeen：它不占预算，保证「这段探针跑没跑」永远可判。
                if (!tag.isEmpty() && FIRST_SEEN.add(tag)) {
                    w.write(tag + "|firstSeen=1\n");
                    lines++;
                }
                w.write(text);
                w.write('\n');
                w.flush();
                last = text;
                lines++;
                if (key) {
                    BY_TAG.get(tag)[0]++;
                } else if (!tag.isEmpty()) {
                    noiseLines++;
                }
            } catch (Throwable ignored) {
                full = true;
                out = null;
            }
        }
    }

    /** {@code "K|before|..."} → {@code "K"}；没有分隔符就整串当标签。 */
    private static String tagOf(String text) {
        final int i = text.indexOf('|');
        return i <= 0 ? text : text.substring(0, i);
    }

    private static Writer writer() throws Exception {
        if (!resolved) {
            resolved = true;
            File home = null;
            try {
                home = (File) Class.forName("net.minecraft.launchwrapper.Launch").getField("minecraftHome").get(null);
            } catch (Throwable ignored) {}
            File dir = new File(home == null ? new File(".") : home, DIR);
            if (!dir.isDirectory() && !dir.mkdirs()) return null;
            File f = new File(dir, FILE);
            out = new OutputStreamWriter(new FileOutputStream(f, true), "UTF-8");
            String abs = "unknown";
            try {
                abs = f.getAbsolutePath();
            } catch (Throwable ignored) {}
            out.write("X|writer=" + abs + "\n");
            out.write("X|alive=1\n");
            out.flush();
        }
        return out;
    }

    // ---------------------------------------------------------------- 通用格式化

    public static String stack(ItemStack s) {
        if (s == null) return "null";
        try {
            String nbt = s.stackTagCompound == null ? "-" : s.stackTagCompound.toString();
            if (nbt.length() > 120) nbt = nbt.substring(0, 120) + "…";
            return (s.getItem() == null ? "noitem" : s.getItem().getClass().getSimpleName())
                + "|dmg=" + s.getItemDamage()
                + "|n=" + s.stackSize
                + "|max=" + s.getMaxStackSize()
                + "|nbt=" + nbt;
        } catch (Throwable t) {
            return "err:" + t.getClass().getSimpleName();
        }
    }

    public static String inv(IInventory inv) {
        if (inv == null) return "null";
        StringBuilder sb = new StringBuilder(256);
        try {
            int size = inv.getSizeInventory();
            sb.append(inv.getClass().getName()).append("|size=").append(size)
                .append("|limit=").append(inv.getInventoryStackLimit()).append("|slots=");
            for (int i = 0; i < size && i < 64; i++) {
                ItemStack s = inv.getStackInSlot(i);
                if (s == null) continue;
                sb.append('[').append(i).append(':').append(stack(s)).append(']');
            }
        } catch (Throwable t) {
            sb.append("err:").append(t.getClass().getSimpleName());
        }
        return sb.toString();
    }

    /**
     * 矩阵变化的**轻量**记录：只写 {@code limit} 与数量向量，不写物品细节、不写栈。
     *
     * <p>{@code M} 是最吵的标签（每次矩阵变化都触发），旧版为它写了整份 9 格 dump + 调用栈，
     * 结果一启动就把 30000 行配额烧光、把 {@code K/A/Q/S} 全饿死。这里只保留「每一格多少件」这一个
     * 维度——它已经足够看出「原料有没有摆对、有没有被灌成整叠」。</p>
     */
    public static String matrixCounts(IInventory inv) {
        if (inv == null) return "null";
        StringBuilder sb = new StringBuilder(96);
        try {
            int size = inv.getSizeInventory();
            int limit;
            try {
                limit = inv.getInventoryStackLimit();
            } catch (Throwable t) {
                limit = -1;
            }
            sb.append(inv.getClass().getSimpleName()).append("|limit=").append(limit).append("|n=[");
            for (int i = 0; i < size && i < 16; i++) {
                if (i > 0) sb.append(',');
                ItemStack s = inv.getStackInSlot(i);
                sb.append(s == null ? 0 : s.stackSize);
            }
            sb.append(']');
        } catch (Throwable t) {
            sb.append("err:").append(t.getClass().getSimpleName());
        }
        return sb.toString();
    }

    /** 前 12 帧：{@code 类简名.方法:行}。 */
    public static String trace() {
        try {
            StackTraceElement[] st = new Throwable().getStackTrace();
            StringBuilder sb = new StringBuilder(256);
            int n = 0;
            for (StackTraceElement e : st) {
                String cn = e.getClassName();
                if (cn.startsWith("java.") || cn.startsWith("sun.") || cn.startsWith("org.spongepowered")
                    || cn.equals("moze_intel.projecte.integration.NEI.PeChainProbe")) continue;
                if (n++ >= 12) break;
                sb.append(cn.substring(cn.lastIndexOf('.') + 1)).append('.').append(e.getMethodName())
                    .append(':').append(e.getLineNumber()).append('<');
            }
            return sb.toString();
        } catch (Throwable t) {
            return "err";
        }
    }

    // ---------------------------------------------------------------- 时间线

    public static void beginTimeline() {
        ticksLeft = TICK_LIMIT;
        lastTickSig = null;
        activeLeft = ACTIVE_TICKS;      // 链活跃窗口：M/T 只在这段里写
    }

    /** 链是否在活跃窗口内（{@code RecipeChainMath.of} 之后 {@link #ACTIVE_TICKS} tick 内）。 */
    public static boolean chainActive() {
        return activeLeft > 0;
    }

    public static boolean timelineActive() {
        return ticksLeft > 0;
    }

    /** 每 tick 一次；由 {@code Minecraft#runTick} 的探针调用。 */
    public static void tick() {
        if (activeLeft > 0) activeLeft--;   // 活跃窗口独立于时间线，必须每 tick 衰减
        if (ticksLeft <= 0) return;
        try {
            ticksLeft--;
            Minecraft mc = Minecraft.getMinecraft();
            ItemStack cursor = mc.thePlayer == null ? null : mc.thePlayer.inventory.getItemStack();
            ItemStack result = null;
            String matrix = "n/a";
            String suppress = "n/a";
            if (mc.thePlayer != null && mc.thePlayer.openContainer instanceof moze_intel.projecte.gameObjs.container.ArcaneTransmutationContainer) {
                moze_intel.projecte.gameObjs.container.ArcaneTransmutationContainer c =
                    (moze_intel.projecte.gameObjs.container.ArcaneTransmutationContainer) mc.thePlayer.openContainer;
                result = c.craftResult.getStackInSlot(0);
                matrix = inv(c.craftMatrix);
            }
            suppress = String.valueOf(readSuppressFlag());
            String sig = "n=" + (cursor == null ? 0 : cursor.stackSize) + "|res=" + stack(result) + "|mat=" + matrix;
            if (sig.equals(lastTickSig)) return;           // 该 tick 与上一 tick 完全一致 → 不写
            lastTickSig = sig;
            line("T|left=" + ticksLeft + "|cursor=" + stack(cursor) + "|" + sig + "|suppress=" + suppress);
        } catch (Throwable ignored) {}
    }

    private static Object readSuppressFlag() {
        try {
            Class<?> c = Class.forName("com.phasico.infinistack.helper.SuppressibleCraftMatrix");
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) && f.getType() == boolean.class) {
                    f.setAccessible(true);
                    return f.getName() + "=" + f.getBoolean(null);
                }
            }
        } catch (Throwable ignored) {}
        return "n/a";
    }

    // ---------------------------------------------------------------- 启动快照（首次写时一次）

    public static void snapshotOnce() {
        if (snapshotDone) return;
        snapshotDone = true;
        try {
            line("S|neiVersion=" + neiVersion());
            line("S|chainMath=" + exists("codechicken.nei.recipe.chain.RecipeChainMath"));
            line("S|loaded=" + moze_intel.projecte.integration.gt.PeInfiniStackCompat.loaded());
            line("S|configuredLimit=" + moze_intel.projecte.integration.gt.PeInfiniStackCompat.configuredLimit());
            dumpConfigurables();
            dumpRegisteredHandlers();
            dumpInventoryLimits();
        } catch (Throwable t) {
            line("S|err=" + t.getClass().getSimpleName());
        }
    }

    private static String neiVersion() {
        try {
            return cpw.mods.fml.common.Loader.instance()
                .getIndexedModList().get("NotEnoughItems").getVersion();
        } catch (Throwable t) {
            return "unknown";
        }
    }

    private static String exists(String cn) {
        try {
            Class.forName(cn, false, PeChainProbe.class.getClassLoader());
            return "yes";
        } catch (Throwable t) {
            return "no";
        }
    }

    /** InfiniStack 的 {@code Configurables} 全部 public static 字段，不挑。 */
    private static void dumpConfigurables() {
        try {
            Class<?> c = Class.forName("com.phasico.infinistack.helper.Configurables");
            for (Field f : c.getFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                Object v;
                try {
                    v = f.get(null);
                } catch (Throwable t) {
                    v = "err";
                }
                line("S|cfg." + f.getName() + "=" + v);
            }
        } catch (Throwable t) {
            line("S|cfg=absent");
        }
    }

    /** NEI 的 crafting handler 注册表：把每个集合/映射里的元素类名倒出来。 */
    private static void dumpRegisteredHandlers() {
        try {
            Class<?> c = Class.forName("codechicken.nei.recipe.GuiCraftingRecipe");
            for (Field f : c.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                Class<?> t = f.getType();
                if (!Collection.class.isAssignableFrom(t) && !Map.class.isAssignableFrom(t)) continue;
                f.setAccessible(true);
                Object v = f.get(null);
                line("S|reg." + f.getName() + "=" + summarize(v));
            }
        } catch (Throwable t) {
            line("S|reg=absent:" + t.getClass().getSimpleName());
        }
    }

    private static String summarize(Object v) {
        if (v == null) return "null";
        StringBuilder sb = new StringBuilder(512);
        try {
            if (v instanceof Collection) {
                int n = 0;
                for (Object o : (Collection<?>) v) {
                    if (n++ >= 40) break;
                    sb.append(o == null ? "null" : o.getClass().getSimpleName()).append(',');
                }
                sb.append("#size=").append(((Collection<?>) v).size());
            } else if (v instanceof Map) {
                int n = 0;
                for (Object o : ((Map<?, ?>) v).keySet()) {
                    if (n++ >= 40) break;
                    sb.append(o).append(',');
                }
                sb.append("#size=").append(((Map<?, ?>) v).size());
            }
        } catch (Throwable t) {
            sb.append("err");
        }
        return sb.toString();
    }

    private static void dumpInventoryLimits() {
        try {
            line("S|limit.InventoryCrafting=" + callLimit("net.minecraft.inventory.InventoryCrafting"));
            line("S|limit.InventoryCraftResult=" + callLimit("net.minecraft.inventory.InventoryCraftResult"));
        } catch (Throwable t) {
            line("S|limit.err=" + t.getClass().getSimpleName());
        }
    }

    private static String callLimit(String cn) {
        try {
            Class<?> c = Class.forName(cn);
            Object o = c.getDeclaredConstructor().newInstance();
            Object r = c.getMethod("getInventoryStackLimit").invoke(o);
            return String.valueOf(r) + "@" + o.getClass().getSimpleName();
        } catch (Throwable t) {
            return "err:" + t.getClass().getSimpleName();
        }
    }

    /** 玩家背包全 36 格（格式与矩阵一致）。 */
    public static String playerInv() {
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
            if (mc == null || mc.thePlayer == null) return "noplayer";
            return inv(mc.thePlayer.inventory);
        } catch (Throwable t) {
            return "err:" + t.getClass().getSimpleName();
        }
    }

    /** 前 8 帧。 */
    public static String trace8() {
        try {
            StackTraceElement[] st = new Throwable().getStackTrace();
            StringBuilder sb = new StringBuilder(200);
            int n = 0;
            for (StackTraceElement e : st) {
                String cn = e.getClassName();
                if (cn.startsWith("java.") || cn.startsWith("sun.") || cn.startsWith("org.spongepowered")
                    || cn.equals("moze_intel.projecte.integration.NEI.PeChainProbe")) continue;
                if (n++ >= 8) break;
                sb.append(cn.substring(cn.lastIndexOf('.') + 1)).append('.').append(e.getMethodName())
                    .append(':').append(e.getLineNumber()).append('<');
            }
            return sb.toString();
        } catch (Throwable t) {
            return "err";
        }
    }

    /** arecipes 全表：每条 CachedRecipe 的 result + ingredients（反射取，避免编译期耦合 NEI 类型）。 */
    public static void dumpArecipes(java.util.List<?> arecipes) {
        try {
            if (arecipes == null) {
                line("A|arecipes=null");
                return;
            }
            line("A|arecipesSize=" + arecipes.size());
            int i = 0;
            for (Object r : arecipes) {
                if (i >= 256) break;
                String res = "n/a";
                String ing = "n/a";
                try {
                    res = stack((net.minecraft.item.ItemStack) r.getClass().getMethod("getResult").invoke(r));
                } catch (Throwable t) {
                    res = "err:" + t.getClass().getSimpleName();
                }
                try {
                    Object list = r.getClass().getMethod("getIngredients").invoke(r);
                    StringBuilder sb = new StringBuilder(256);
                    if (list instanceof java.util.List) {
                        int k = 0;
                        for (Object o : (java.util.List<?>) list) {
                            if (k++ >= 9) break;
                            Object st = null;
                            try {
                                st = o == null ? null : o.getClass().getField("item").get(o);
                            } catch (Throwable t) {
                                try {
                                    st = o;
                                } catch (Throwable ignored) {}
                            }
                            sb.append('{').append(st instanceof net.minecraft.item.ItemStack
                                ? stack((net.minecraft.item.ItemStack) st) : String.valueOf(st)).append('}');
                        }
                    }
                    ing = sb.toString();
                } catch (Throwable t) {
                    ing = "err:" + t.getClass().getSimpleName();
                }
                line("A|i=" + i + "|result=" + res + "|ingredients=" + ing + "|cls=" + r.getClass().getSimpleName());
                i++;
            }
        } catch (Throwable t) {
            line("A|err=" + t.getClass().getSimpleName());
        }
    }

    /**
     * 结果槽（{@code SlotCrafting}）的 {@code getSlotStackLimit()}。
     *
     * <p>这是判「取产物那几步被放大了多少」的直接数字：{@code slotClick} 的余量夹子读的就是它。</p>
     */
    public static int resultSlotLimit(Container c) {
        try {
            if (c == null) return -1;
            for (Object o : c.inventorySlots) {
                if (o instanceof SlotCrafting) return ((SlotCrafting) o).getSlotStackLimit();
            }
        } catch (Throwable ignored) {
            // 取不到就答 -1，调用方写进 key=value 里即可看出「没拿到」。
        }
        return -1;
    }

    /** 供 mixin 一次性把一组 key=value 拼成行。 */
    public static void kv(String tag, String... pairs) {
        StringBuilder sb = new StringBuilder(256).append(tag);
        for (String p : pairs) sb.append('|').append(p);
        line(sb.toString());
    }

    public static List<String> strings(int cap, String... s) {
        List<String> r = new ArrayList<>(cap);
        for (String x : s) if (x != null) r.add(x);
        return r;
    }
}
