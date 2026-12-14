package moze_intel.projecte.utils;

import java.util.ArrayList;
import java.util.List;

/**
 * 天权终端搜索框的查询语法：把一条查询拆成「文本 / mod / 取反 / 仅可合成 / 数量」五个因子，只做字符串切分。
 *
 * <p>抽成独立类的理由有两个。一是同一套语法还要给别的搜索框复用，各写一份迟早行为分叉；二是这里刻意不碰任何
 * AE2 与 Minecraft 类型（{@code #} 的数量只留原始字符串，解析数字由调用方自己做，AE2 那边用 long，另一处将来
 * 用 double），于是解析规则能在没有游戏运行时的裸 JVM 里用 JUnit 钉住——下面这几条前缀怪癖恰恰是最容易被
 * 「顺手修好」的那类代码。
 *
 * <p>前缀语义逐条沿用旧实现，不得顺手改：
 * <ul>
 * <li>{@code @mod} 收窄到一个 mod；空 payload 不改已有值，所以 {@code @a @} 仍然是 a。</li>
 * <li>{@code #n} 只把 payload 按出现顺序收进 {@link #counts()}，合法与否在这里不判。</li>
 * <li>{@code !term} 把整条查询置为取反，不是逐词取反：{@code !a !b} 是「文本 a b 取反」。</li>
 * <li>{@code $} 只认第一次；第二次的 token 连同 {@code $} 一起退回文本。</li>
 * </ul>
 */
public final class ItemQuery {

	/** null 与空查询共用的实例：搜索框最常见的状态就是空的，不必每次都分配。 */
	private static final ItemQuery EMPTY = new ItemQuery("", null, false, false, new String[0]);

	private final String text;
	private final String mod;
	private final boolean negated;
	private final boolean flag;
	private final String[] counts;

	private ItemQuery(String text, String mod, boolean negated, boolean flag, String[] counts) {
		this.text = text;
		this.mod = mod;
		this.negated = negated;
		this.flag = flag;
		this.counts = counts;
	}

	/** 解析一条查询；{@code null} 与空白串都得到空结果，调用方不必先判空。 */
	public static ItemQuery parse(String raw) {
		if (raw == null) return EMPTY;
		StringBuilder words = new StringBuilder();
		String mod = null;
		boolean negated = false, flag = false;
		List<String> counts = new ArrayList<String>();
		for (String token : raw.trim().split("\\s+")) {
			if (token.isEmpty()) continue;
			char lead = token.charAt(0);
			String rest = token.substring(1);
			if (lead == '@') {
				if (!rest.isEmpty()) mod = rest;
			} else if (lead == '#') {
				counts.add(rest);
			} else if (lead == '$' && !flag) {
				flag = true;
				append(words, rest);
			} else if (lead == '!') {
				negated = true;
				append(words, rest);
			} else {
				// 已经出现过 $ 时第二个 $ token 落到这里，整个 token 连同 $ 一起进文本。
				append(words, token);
			}
		}
		return new ItemQuery(words.toString().trim(), mod, negated, flag, counts.toArray(new String[counts.size()]));
	}

	/** 词与词压成单个空格；首尾多余的空格留给 {@link #parse} 收尾时统一 trim。 */
	private static void append(StringBuilder words, String token) {
		if (token.isEmpty()) return;
		if (words.length() > 0) words.append(' ');
		words.append(token);
	}

	/** 非前缀词以单个空格连接后的文本，无词时是空串。 */
	public String text() {
		return text;
	}

	/** 最后一个带 payload 的 {@code @} 的 payload；没有 {@code @} 时是 null。 */
	public String mod() {
		return mod;
	}

	/** 是否出现过 {@code !}：这是整条查询的开关，不是逐词标记。 */
	public boolean negated() {
		return negated;
	}

	/** 是否出现过第一次 {@code $}。 */
	public boolean flag() {
		return flag;
	}

	/** 每个 {@code #} 的 payload，按出现顺序；没有时是长度 0 的数组，永不 null。返回副本，本类对外不可变。 */
	public String[] counts() {
		return counts.clone();
	}

	/** 五个因子全空，用来区分「搜索框没写东西」与「写了但只写了被吞掉的内容」。 */
	public boolean isEmpty() {
		return text.isEmpty() && mod == null && !flag && counts.length == 0;
	}

	/**
	 * {@code haystack.contains(needle)} 忽略大小写，且不分配任何小写副本。旧的写法把查询词和每一行的 mod id
	 * 都降了一次大小写，一万行列表每秒刷两次就是每秒两万个一次性字符串换一次子串判断。
	 */
	public static boolean containsIgnoreCase(String haystack, String needle) {
		if (haystack == null || needle == null || needle.isEmpty()) return true;
		for (int i = 0, limit = haystack.length() - needle.length(); i <= limit; i++)
			if (haystack.regionMatches(true, i, needle, 0, needle.length())) return true;
		return false;
	}
}
