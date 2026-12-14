package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 角色面板说明文字的折行：<b>纯函数，不碰 {@code FontRenderer}、不碰任何 Minecraft 类型</b>。
 *
 * <p><b>为什么要一个独立类。</b>面板 {@code PEGTHatchClient} 是一个 {@code GuiScreen}，它的每一行都靠
 * {@code fontRendererObj.getStringWidth} 量宽度，而 JUnit JVM 里没有字体、没有 {@code FontRenderer}。折行规则本身
 * 与"谁来量"无关，所以这里只把测宽抽成 {@link Measure}：运行时传 {@code fontRendererObj::getStringWidth}，测试传
 * 一个固定字宽的假测宽器（ASCII 6px、宽字符 9px）。规则因此可以被离线断言，而面板只负责画。</p>
 *
 * <p><b>断行口径。</b>三段，顺序固定：</p>
 * <ol>
 * <li><b>分词</b>：一段文字里，一串"窄字符"（码点 &lt; {@value #PE_WIDE_FROM}，即拉丁字母、数字、半角标点与
 * {@code ×} 这类符号）是一个不可分的词；一个宽字符（码点 &gt;= {@value #PE_WIDE_FROM}，即汉字、假名、谚文、全角标点）
 * 自己就是一个单位，所以中文可以在任意两字之间断行。原文的空格记在紧跟其后的那个单位上（{@code spaceBefore}），
 * 于是拉丁词之间的空格保留、CJK 之间不会凭空多出空格。</li>
 * <li><b>贪心填行</b>：逐个单位往当前行放，放不下的那个单位换到下一行；换行处丢掉行首空格。宽度的判据是整行候选串
 * 过一次 {@link Measure#widthOf}，与 {@code FontRenderer} 逐字相加的口径一致。</li>
 * <li><b>超宽单位硬切</b>：一个单位自己就比整行宽（长标识符、URL）时按码点切成放得下的若干段再参与填行——否则
 * 那一行会顶出面板。唯一还会超宽的情形是"单个码点自己就比整行宽"，此时它独占一行，内容仍然一个码点都不丢。</li>
 * </ol>
 *
 * <p><b>不丢字，除非调用者要一个行数上限。</b>{@link #wrap(String, int, Measure)} 返回的若干行拼起来等于原文去掉
 * 多余空格与换行——一个码点都不缺。{@link #cap(List, int, int, Measure)}（与它的便捷形式
 * {@link #wrap(String, int, Measure, int)}）才是"只保留前 N 行"的口径：最后保留的那一行末尾接
 * {@link #ELLIPSIS}，必要时再从行尾往回收几个码点给省略号腾地方。面板用它把文字关进 pane 的高度预算里，被丢掉的是
 * 哪几行由调用者决定（面板先给 body 再给 hint，见 {@code PEGTHatchClient#pe$drawNoteText}）。</p>
 *
 * <p><b>成本。</b>每个候选行量一次宽度，量宽函数是 O(串长)，所以整段是 O(单位数 × 行宽字符数)；面板的一段 hint 是
 * 一百多字，每帧重算一次在噪声量级。没有缓存、没有静态状态，所以两个面板同时开着也不会互相影响。</p>
 */
public final class PeTextWrap {

    /** 行尾省略号：{@link #cap(List, int, int, Measure)} 截断时接在最后保留的那一行后面。 */
    public static final String ELLIPSIS = "\u2026";

    /**
     * 一个候选行的宽度，单位是像素。面板传 {@code FontRenderer#getStringWidth}，测试传固定字宽的假测宽器；这个接口
     * 就是折行逻辑与渲染之间唯一的口子。
     */
    public interface Measure {

        int widthOf(String text);
    }

    /**
     * 从哪个码点起算"宽字符"、也即"可以在它两侧断行"：{@code 0x2E80} 是 CJK 部首补充的起点，汉字、假名、谚文与
     * 全角标点都在它之后；拉丁字母、数字与半角标点在它之前，它们按词断行。这个判据只用于断行，不用来算宽度——
     * 宽度永远由 {@link Measure} 说了算。
     */
    private static final int PE_WIDE_FROM = 0x2E80;

    /**
     * 行首不起的字符：收尾的全角标点与右括号。它们自己比一个字宽不了多少，
     * 但落在行首时读起来像错了一个字（“、并行 2^30”）。一个单位放不下且它是这些字符之一时，
     * 行尾宁可多占几像素也不开新行——宽度预算的目的是“不顶出面板”，而一个全角标点
     * 比字宽本身就大不到儀个个素。
     */
    private static final String PE_NO_LINE_START = "\u3001\u3002\uff0c\uff1b\uff1a\uff1f\uff01\uff09\u3011\u300b\u3009\u300f\u201d\u2019\u2026,.;:?!)%";

    private PeTextWrap() {}

    // ---------------------------------------------------------------- 折行

    /**
     * 把一段文字折成若干行，行数不设上限：{@code maxWidth} 是每行的像素宽度预算，{@code measure} 是量宽口径。
     *
     * <p>空串与 {@code null} 返回空表（没有行可画）；只有一行的文字返回只有一个元素的表。返回的串都不带首尾空格，
     * 也不会出现空串行——原文里的空行（{@code "\n\n"}）被跳过。</p>
     */
    public static List<String> wrap(String text, int maxWidth, Measure measure) {
        if (text == null || text.isEmpty()) return Collections.emptyList();
        final List<Unit> units = pe$units(text, maxWidth, measure);
        final List<String> lines = new ArrayList<String>();
        final StringBuilder current = new StringBuilder();
        for (int i = 0; i < units.size(); i++) {
            final Unit unit = units.get(i);
            if (current.length() == 0) {
                current.append(unit.text);
                continue;
            }
            final String candidate = current + (unit.spaceBefore ? " " : "") + unit.text;
            if (measure.widthOf(candidate) > maxWidth && !pe$noLineStart(unit.text)) {
                lines.add(current.toString());
                current.setLength(0);
                current.append(unit.text);
            } else {
                if (unit.spaceBefore) current.append(' ');
                current.append(unit.text);
            }
        }
        if (current.length() > 0) lines.add(current.toString());
        return lines;
    }

    /** {@link #wrap(String, int, Measure)} 的结果再用 {@link #cap(List, int, int, Measure)} 收到 {@code maxLines} 行。 */
    public static List<String> wrap(String text, int maxWidth, Measure measure, int maxLines) {
        return cap(wrap(text, maxWidth, measure), maxLines, maxWidth, measure);
    }

    // ---------------------------------------------------------------- 行数上限

    /**
     * 只保留前 {@code maxLines} 行；行数本来就够时原表返回（不复制、不加省略号）。
     *
     * <p>截断时最后保留的那一行末尾接 {@link #ELLIPSIS}：放得下就直接接，放不下就从行尾收回若干码点再试，
     * 一直收到省略号自己都放不下为止（此时该行只剩省略号）。被丢掉的是<b>整行</b>，不是行内的一部分——
     * 剩下的文字仍然是完整的词或字。</p>
     */
    public static List<String> cap(List<String> lines, int maxLines, int maxWidth, Measure measure) {
        if (lines == null || lines.isEmpty() || maxLines <= 0) return Collections.emptyList();
        if (lines.size() <= maxLines) return lines;
        final List<String> kept = new ArrayList<String>(lines.subList(0, maxLines));
        kept.set(maxLines - 1, pe$ellipsize(kept.get(maxLines - 1), maxWidth, measure));
        return kept;
    }

    // ---------------------------------------------------------------- 内部：分词与省略号

    /**
     * 一个不可再分的断行单位：一串窄字符（一个词），或一个宽字符；{@code spaceBefore} 记住原文在它前面有没有空格，
     * 折行时行首的那个空格不再输出。
     */
    private static final class Unit {

        final String text;
        final boolean spaceBefore;

        Unit(final String text, final boolean spaceBefore) {
            this.text = text;
            this.spaceBefore = spaceBefore;
        }
    }

    /** 把整段文字切成 {@link Unit}；空行跳过，超宽的单位在这里就被硬切成放得下的若干段。 */
    private static List<Unit> pe$units(final String text, final int maxWidth, final Measure measure) {
        final List<Unit> units = new ArrayList<Unit>();
        // -1 保留末尾空段，让 "a\n" 与 "a" 得到同样的结果；空段本身被跳过。
        final String[] paragraphs = text.split("\n", -1);
        for (int p = 0; p < paragraphs.length; p++) {
            final String paragraph = paragraphs[p];
            if (paragraph.isEmpty()) continue;
            boolean spaceBefore = false;
            final StringBuilder word = new StringBuilder();
            for (int i = 0; i < paragraph.length();) {
                final int codePoint = paragraph.codePointAt(i);
                i += Character.charCount(codePoint);
                if (codePoint == ' ' || codePoint == '\t') {
                    if (word.length() > 0) {
                        pe$add(units, word.toString(), spaceBefore, maxWidth, measure);
                        word.setLength(0);
                    }
                    spaceBefore = true;
                    continue;
                }
                if (codePoint >= PE_WIDE_FROM) {
                    if (word.length() > 0) {
                        pe$add(units, word.toString(), spaceBefore, maxWidth, measure);
                        word.setLength(0);
                        // 词已经连着它前面那个空格一起交出去了，宽字符自己前面不再有空格。
                        spaceBefore = false;
                    }
                    pe$add(units, new String(Character.toChars(codePoint)), spaceBefore, maxWidth, measure);
                    spaceBefore = false;
                    continue;
                }
                word.appendCodePoint(codePoint);
            }
            if (word.length() > 0) pe$add(units, word.toString(), spaceBefore, maxWidth, measure);
        }
        return units;
    }

    /** 这个单位是不是一个不能落在行首的字符（{@link #PE_NO_LINE_START}）。 */
    private static boolean pe$noLineStart(final String text) {
        return text != null && text.length() == 1 && PE_NO_LINE_START.indexOf(text.charAt(0)) >= 0;
    }

    /** 收下一个单位；它自己比整行宽时按码点硬切成放得下的段，切出来的第一段继承原来的 {@code spaceBefore}。 */
    private static void pe$add(final List<Unit> units, final String text, final boolean spaceBefore, final int maxWidth,
        final Measure measure) {
        if (maxWidth <= 0 || measure.widthOf(text) <= maxWidth) {
            units.add(new Unit(text, spaceBefore));
            return;
        }
        final StringBuilder chunk = new StringBuilder();
        boolean first = spaceBefore;
        for (int i = 0; i < text.length();) {
            final int codePoint = text.codePointAt(i);
            i += Character.charCount(codePoint);
            final String glyph = new String(Character.toChars(codePoint));
            if (chunk.length() > 0 && measure.widthOf(chunk.toString() + glyph) > maxWidth) {
                units.add(new Unit(chunk.toString(), first));
                first = false;
                chunk.setLength(0);
            }
            chunk.appendCodePoint(codePoint);
        }
        if (chunk.length() > 0) units.add(new Unit(chunk.toString(), first));
    }

    /** 给一行接省略号：放不下就从行尾收回码点，收到只剩省略号为止。 */
    private static String pe$ellipsize(final String line, final int maxWidth, final Measure measure) {
        String candidate = line + ELLIPSIS;
        if (measure.widthOf(candidate) <= maxWidth) return candidate;
        int end = line.length();
        while (end > 0) {
            end -= Character.charCount(line.codePointBefore(end));
            candidate = line.substring(0, end) + ELLIPSIS;
            if (measure.widthOf(candidate) <= maxWidth) return candidate;
        }
        return ELLIPSIS;
    }
}
