package moze_intel.projecte.integration.gt;

import net.minecraft.client.renderer.OpenGlHelper;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * <b>工业转化桌窗口里那个会转的中世纪炼金法阵，整张图一个像素都不来自纹理。</b>
 *
 * <p><b>契约：{@link #pe$draw} 是纯函数。</b>同一个 {@code (cx, cy, radius, rotationDegrees, alpha)} 画出来的东西
 * 一定一样——类里没有 tick、没有字段、不碰世界；<b>旋转由调用方给</b>，本类只把它按不同速率分给各层，所以一次调用
 * 就同时带动外圈正向、内外符号环反向、内层反向；<b>{@code alpha} 是整张阵的亮度乘数</b>，淡入淡出也归调用方。</p>
 *
 * <p><b>18 个符号是烤进类里的点阵，不是文字，也不是手写的笔画。</b>形状由 {@code tools/glyph_emit_java.py}
 * 直接从真实字体轮廓栅格化：{@code seguisym.ttf} 出 10 个行星与炼金记号（♂♀♃♄♅♆♁♇☿🜏），
 * {@code seguihis.ttf} 出 8 个卢恩（ᚺᛃᛖᛞᚨᛈᛒᛉ），存成 {@link #PE_SYMBOLS} 的 16×16 位掩码
 * （设计半径 60px、直径 120px 时一位正好一像素，见 {@link #PE_CANON_RADIUS}）。
 * 运行时只做一件事：把置位的方块当矩形画出来。不查字体、不读文件、不建纹理。</p>
 *
 * <p><b>之所以不能直接画字。</b>这些码点不在原版 ASCII 字库页里，且其中一个在 BMP 之外（🜏 = U+1F70F），
 * 1.7.10 的 {@code FontRenderer} 按 {@code char} 取字形，<b>永远</b>取不到它；之所以也不手写笔画：形状必须是
 * 字体里的真形状，凭记忆画出来的符号不可接受。</p>
 *
 * <p><b>为什么要 {@code glPushAttrib}。</b>调用方在 {@code GuiContainer} 的矩阵里，画完还要接着画槽位与物品；
 * 关掉 {@code GL_TEXTURE_2D} / {@code GL_DEPTH_TEST} 之后不还回去，后面的 GUI 会整片糊掉。所以本类只借用
 * {@code ENABLE / COLOR_BUFFER / CURRENT / LINE} 四位属性，出栈一次还清，函数自己不用记状态。</p>
 */
@SideOnly(Side.CLIENT)
public final class PeAlchemicalCircle {

    // ---------------------------------------------------------------- 尺度

    /**
     * 基准半径：下面所有半径常数都写成 {@code 像素 / 60}，<b>60px 是唯一让 16×16 点阵一位正好一像素的那一档</b>
     * （直径 120px）。调用方按 60 画就是设计尺寸，画大了整张阵等比放大、一位占两三个像素反而更清楚。
     */
    private static final float PE_CANON_RADIUS = 60.0F;

    /**
     * 一个符号格子 16px：16 位点阵一位一像素，这是符号轮廓真正读得出来的那一档。
     *
     * <p>12px 那一版不是"小一点而已"：{@code 🜏} 底部的两个圆孔在 12px 里各剩 1px、只存在两行，看上去是麻点而不是
     * 两个圈。16px 是同一个字形在同一个光栅器里的下一档整数尺寸（不是把 12 放大——放大只会把两个孔一起放大成两团糊），
     * 那里两个孔各有 3 行高、2~3 px 宽。</p>
     */
    private static final float PE_SYMBOL_CELL = 16.0F / PE_CANON_RADIUS;
    /** 内环 7 个符号的轨道 29px：字带 21..37px，内缘给中心印记留出 21px 的空白。 */
    private static final float PE_INNER_ORBIT = 29.0F / PE_CANON_RADIUS;
    /** 外环 11 个符号的轨道 45.5px：字带 37.5..53.5px，与内环字带之间仍空 0.5px，两环字不贴边。 */
    private static final float PE_OUTER_ORBIT = 45.5F / PE_CANON_RADIUS;

    /** 最外一道细圆 60px；三道装饰圆 56/55/54px，把外圈装饰全压在外环字外缘（53.5px）之外那 6.5px 里。 */
    private static final float PE_RIM = 60.0F / PE_CANON_RADIUS;
    private static final float PE_RING_OUTER = 56.0F / PE_CANON_RADIUS;
    private static final float PE_RING_MID = 55.0F / PE_CANON_RADIUS;
    private static final float PE_RING_INNER = 54.0F / PE_CANON_RADIUS;

    /** 内层六芒星整体缩到 13.8..18.2px：内环字的内缘在 21px，星盘必须整个缩进那道圆里才不碰字。 */
    private static final float PE_LATTICE_OUTER = 18.2F / PE_CANON_RADIUS;
    private static final float PE_LATTICE_HEX = 17.4F / PE_CANON_RADIUS;
    private static final float PE_LATTICE_INNER = 13.8F / PE_CANON_RADIUS;

    /** 中心印记压到 10px 以内：内环字从 21px 起，两者之间必须留得下这 10px，否则挤成一坨。 */
    private static final float PE_CORE_RING = 10.0F / PE_CANON_RADIUS;
    private static final float PE_CORE_INNER = 5.8F / PE_CANON_RADIUS;
    private static final float PE_CORE_RAY = 8.6F / PE_CANON_RADIUS;
    private static final float PE_CORE_DOT = 1.2F / PE_CANON_RADIUS;

    /** 圆环分段：直径 120px 时 64 段每段弦高只有 0.07px，肉眼看不出折线，再高只是白烧顶点。 */
    private static final int PE_RING_SEGMENTS = 64;
    /** 分度线数量：72 道 = 每 5° 一道，每 6 道加长一档（12 个主刻度，像刻度盘）。 */
    private static final int PE_TICK_COUNT = 72;
    private static final float PE_TAU = (float) (Math.PI * 2.0F);

    // ---------------------------------------------------------------- 符号点阵（来自真实字体）

    /**
     * 环上 18 个符号，分两环：内环 7 个、外环 11 个。
     *
     * <p>为什么是 7/11：两环要<b>疏密一致</b>（每格弧长相等，{@code 2πr1/n1 == 2πr2/n2}）又要<b>不径向重叠</b>
     * （{@code r2 - r1 >= 字高 16px}），两条一起解出来就是 7/11、轨道 29px 与 45.5px——每格弧长 26.03 / 25.99px，
     * 差 0.2%，肉眼一样密。这两个半径同时把两头都占满：内环字内缘 21px，比星盘外圈（18.2px）还宽出 2.8px；
     * 外环字外缘 53.5px，正好抵住 54px 那道装饰圆。</p>
     *
     * <p>换别的分配就填不满这一档：6/12 每格弧长只有 {@code 0.524r}，要让 16px 的字互不贴住，内环半径最小
     * 30.6px、外环随之到 61px，整张阵得撑到 150px 以上直径——塞不进 176px 宽的窗口；5/13 反过来，内环只需 12.7px，
     * 字带 4.7..20.7px 会直接压在中心印记与星盘上。7/11 是唯一既让两环等密、又刚好用满 120px 的那一组。</p>
     *
     * <p>顺序就是表序，不重排：内环拿前 7 个（♂ ♀ ♃ ♄ ♅ ♆ ♁），外环拿剩下的 11 个（♇ ☿ 🜏 + 8 个卢恩）。</p>
     */
    private static final int PE_SYMBOL_COUNT = 18;
    private static final int PE_INNER_COUNT = 7;
    private static final int PE_OUTER_COUNT = PE_SYMBOL_COUNT - PE_INNER_COUNT;
    private static final int PE_INNER_FIRST = 0;
    private static final int PE_OUTER_FIRST = PE_INNER_COUNT;

    /** 点阵边长：一位一个方块，16×16。表就是按这个宽度的行掩码烤出来的。 */
    private static final int PE_SYMBOL_GRID = 16;
    /** 只认低 16 位：表里某行写宽了也不许画到格子外面去。 */
    private static final int PE_ROW_MASK = (1 << PE_SYMBOL_GRID) - 1;
    /**
     * 单个方块的放粗系数。阵一直在转，正好 1px 的矩形旋转后可能一个像素中心都盖不到而被整格丢掉
     * （GUI 默认不开 MSAA）；1.10 倍的横向留边让每个方块至少压住一个像素，代价是笔画略粗一点。
     */
    private static final float PE_GLYPH_INK = 1.10F;

    /**
     * 18 个符号的 16×16 点阵。<b>一位一个方块：最低位是最左一列，第 0 个 {@code int} 是最上一行。</b>
     *
     * <p>数据由 {@code tools/glyph_emit_java.py 16 ...} 从真实字体轮廓直接栅格化到 16px（参数就是该工具的
     * {@code grid}），<b>不是</b>把 12×12 的表重采样上来——12→16 不是整数倍，面积滤波会把所有 1px 宽的竖笔
     * （♄ 的立柱、ᚨ 的字干）糊开一圈，而最近邻又会随机补一行、把两个相邻的圆孔连成一条。只有让光栅器直接按 16px
     * 采样，每一根细笔和 🜏 的两个圆孔才是它们自己的形状。每行末尾的 {@code // U+XXXX} 是它来自哪个码点，改表时必须留着。</p>
     */
    private static final int[][] PE_SYMBOLS = {
        { 0x0000, 0x7C00, 0x7000, 0x7800, 0x5CE0, 0x4FF8, 0x071C, 0x060E, 0x0C06, 0x0C06, 0x0C06, 0x0406, 0x060C, 0x03FC, 0x01F0, 0x0000 }, // U+2642
        { 0x0000, 0x03C0, 0x0FF0, 0x0C30, 0x0810, 0x1818, 0x0810, 0x0C30, 0x07E0, 0x03C0, 0x0180, 0x07E0, 0x07E0, 0x0180, 0x0180, 0x0000 }, // U+2640
        { 0x0000, 0x2000, 0x2000, 0x20F0, 0x21F8, 0x239C, 0x230C, 0x2304, 0x2300, 0x2300, 0x3FFC, 0x3FFC, 0x2000, 0x2000, 0x2000, 0x0000 }, // U+2643
        { 0x0000, 0x0020, 0x01F0, 0x01F0, 0x0020, 0x0720, 0x0FA0, 0x0C60, 0x0860, 0x0820, 0x0C20, 0x0C20, 0x0420, 0x0420, 0x0420, 0x0000 }, // U+2644
        { 0x0000, 0x399C, 0x399C, 0x1998, 0x1998, 0x1FF8, 0x1FF8, 0x1998, 0x1998, 0x399C, 0x3BDC, 0x0660, 0x0660, 0x07E0, 0x03C0, 0x0000 }, // U+2645
        { 0x0000, 0x0180, 0x23C4, 0x73CE, 0x6186, 0x2184, 0x318C, 0x1188, 0x1998, 0x0DB0, 0x07E0, 0x0180, 0x07E0, 0x07E0, 0x0180, 0x0000 }, // U+2646
        { 0x0000, 0x0180, 0x0180, 0x07E0, 0x07E0, 0x0180, 0x03C0, 0x07E0, 0x0C30, 0x0810, 0x1818, 0x0810, 0x0C30, 0x0FF0, 0x03C0, 0x0000 }, // U+2641
        { 0x0000, 0x07F0, 0x0FF0, 0x0C10, 0x0C10, 0x0C10, 0x0C10, 0x0FF0, 0x03F0, 0x0010, 0x0010, 0x0010, 0x0010, 0x0FF0, 0x0FF0, 0x0000 }, // U+2647
        { 0x0000, 0x0C30, 0x0420, 0x07E0, 0x07E0, 0x0420, 0x0C30, 0x0810, 0x0C30, 0x0660, 0x03C0, 0x0180, 0x03C0, 0x03C0, 0x0180, 0x0000 }, // U+263F
        { 0x0000, 0x0180, 0x0180, 0x0180, 0x0FF0, 0x0180, 0x0FF0, 0x0FF0, 0x0180, 0x07E0, 0x0FF0, 0x1998, 0x1188, 0x1BD8, 0x0FF0, 0x0000 }, // U+1F70F
        { 0x0000, 0x0810, 0x0810, 0x0810, 0x0810, 0x0810, 0x0870, 0x0BF0, 0x0F90, 0x0C10, 0x0810, 0x0810, 0x0810, 0x0810, 0x0810, 0x0000 }, // U+16BA
        { 0x0000, 0x00E0, 0x00F0, 0x0078, 0x0038, 0x071C, 0x0F1C, 0x0E38, 0x1C78, 0x38F0, 0x38E0, 0x1C00, 0x1E00, 0x0E00, 0x0700, 0x0000 }, // U+16C3
        { 0x0000, 0x0C30, 0x0E70, 0x0E70, 0x0BD0, 0x0990, 0x0810, 0x0810, 0x0810, 0x0810, 0x0810, 0x0810, 0x0810, 0x0810, 0x0810, 0x0000 }, // U+16D6
        { 0x0000, 0x0830, 0x0C30, 0x0E70, 0x0E70, 0x0BD0, 0x0BD0, 0x0990, 0x0990, 0x0BD0, 0x0BD0, 0x0E70, 0x0C30, 0x0C30, 0x0810, 0x0000 }, // U+16DE
        { 0x0000, 0x01C0, 0x03C0, 0x0240, 0x00C0, 0x03C0, 0x03C0, 0x0040, 0x0040, 0x0040, 0x0040, 0x0040, 0x0040, 0x0040, 0x0040, 0x0000 }, // U+16A8
        { 0x0000, 0x0CF0, 0x0FF0, 0x03B0, 0x0030, 0x0030, 0x0030, 0x0030, 0x0030, 0x0030, 0x0030, 0x0030, 0x03B0, 0x0FF0, 0x0CF0, 0x0000 }, // U+16C8
        { 0x0000, 0x0070, 0x01F0, 0x07B0, 0x0E30, 0x0730, 0x03B0, 0x00F0, 0x01F0, 0x07B0, 0x0E30, 0x0E30, 0x03B0, 0x01F0, 0x0070, 0x0000 }, // U+16D2
        { 0x0000, 0x1998, 0x1DB8, 0x0DB0, 0x07E0, 0x07E0, 0x03C0, 0x0180, 0x0180, 0x0180, 0x0180, 0x0180, 0x0180, 0x0180, 0x0180, 0x0000 }, // U+16C9
    };

    private PeAlchemicalCircle() {
        // 纯静态工具类：不实例化，也就没有可被 tick 的状态
    }

    /**
     * 以 {@code (cx, cy)} 为心、{@code radius} 为外沿半径画一整张法阵。
     *
     * @param rotationDegrees 外圈的角度（度，逆时针为正）；其余各层由它派生出不同速率的转向
     * @param alpha           全局亮度乘数，&lt;= 0 时整张阵都不画
     */
    public static void pe$draw(float cx, float cy, float radius, float rotationDegrees, float alpha) {
        // 写成取反判断，NaN 也一并挡掉：NaN <= 0 是 false，会让后面的三角函数算出脏顶点
        if (!(radius > 0.0F) || !(alpha > 0.0F)) {
            return;
        }
        float a = alpha > 1.0F ? 1.0F : alpha;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_LINE_BIT);
        try {
            GL11.glEnable(GL11.GL_BLEND);
            OpenGlHelper.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glLineWidth(1.0F);
            GL11.glPushMatrix();
            try {
                GL11.glTranslatef(cx, cy, 0.0F);
                float cell = radius * PE_SYMBOL_CELL;
                // 五个转速都从同一个 rotationDegrees 派生：外圈正转、外环符号同向慢转、内环反向，一次调用整张阵就活了
                pe$drawOuterBand(radius, rotationDegrees, a);
                pe$drawSymbolRing(radius * PE_OUTER_ORBIT, cell, PE_OUTER_FIRST, PE_OUTER_COUNT,
                        0.350F * rotationDegrees, a);
                pe$drawSymbolRing(radius * PE_INNER_ORBIT, cell, PE_INNER_FIRST, PE_INNER_COUNT,
                        -0.500F * rotationDegrees, a);
                pe$drawInnerLattice(radius, -1.250F * rotationDegrees, a);
                pe$drawCenterSigil(radius, -0.250F * rotationDegrees, a);
            } finally {
                GL11.glPopMatrix();
            }
        } finally {
            // 颜色、线宽、混合与各开关全由这次出栈还原——GUI 后面还要画槽位和物品，一位都不能漏
            GL11.glPopAttrib();
        }
    }

    /** 外层：60px 细圆 + 56/55/54 三道装饰圆 + 72 道分度。短刻度压 56..60，主刻度再向内越过 55。 */
    private static void pe$drawOuterBand(float radius, float rotationDegrees, float alpha) {
        GL11.glPushMatrix();
        try {
            GL11.glRotatef(rotationDegrees, 0.0F, 0.0F, 1.0F);
            GL11.glColor4f(0.72F, 0.57F, 0.26F, 0.55F * alpha);
            pe$ring(radius * PE_RIM, PE_RING_SEGMENTS);
            pe$ring(radius * PE_RING_OUTER, PE_RING_SEGMENTS);
            pe$ring(radius * PE_RING_MID, PE_RING_SEGMENTS);
            pe$ring(radius * PE_RING_INNER, PE_RING_SEGMENTS);
            // 分两趟画：短刻度压暗、12 个主刻度提亮加长，远看才有"刻度盘"而不是一圈绒毛
            for (int pass = 0; pass < 2; pass++) {
                boolean major = pass == 1;
                GL11.glColor4f(0.80F, 0.64F, 0.30F, (major ? 0.72F : 0.44F) * alpha);
                GL11.glBegin(GL11.GL_LINES);
                for (int i = 0; i < PE_TICK_COUNT; i++) {
                    if (((i % 6) == 0) != major) {
                        continue;
                    }
                    double angle = i * (PE_TAU / PE_TICK_COUNT);
                    float cos = (float) Math.cos(angle);
                    float sin = (float) Math.sin(angle);
                    float inner = radius * (major ? PE_RING_MID : PE_RING_OUTER);
                    GL11.glVertex2f(cos * inner, sin * inner);
                    GL11.glVertex2f(cos * radius * PE_RIM, sin * radius * PE_RIM);
                }
                GL11.glEnd();
            }
        } finally {
            GL11.glPopMatrix();
        }
    }

    /**
     * 一圈符号：先整环转到本环的转角，再逐个槽位"平移到轨道 + 自转"，最后把点阵贴上去。
     *
     * <p>一个字的朝向沿用本类既定的决定：<b>贴它自己的径向轴，字头朝圆心、字底朝外</b>——不是贴切线，也不是
     * 屏幕直立。{@code spinDeg + 90} 让局部 +y 指向圆心，所以点阵第 0 行（字头）落在 +y 一侧，两环同一条规矩。</p>
     */
    private static void pe$drawSymbolRing(float orbit, float cell, int first, int count,
            float rotationDegrees, float alpha) {
        GL11.glPushMatrix();
        try {
            GL11.glRotatef(rotationDegrees, 0.0F, 0.0F, 1.0F);
            for (int i = 0; i < count; i++) {
                float spinDeg = i * (360.0F / count);
                double angle = Math.toRadians(spinDeg);
                GL11.glPushMatrix();
                try {
                    GL11.glTranslatef((float) (Math.cos(angle) * orbit), (float) (Math.sin(angle) * orbit), 0.0F);
                    GL11.glRotatef(spinDeg + 90.0F, 0.0F, 0.0F, 1.0F);
                    int slot = first + i;
                    if (slot >= 0 && slot < PE_SYMBOLS.length && PE_SYMBOLS[slot] != null) {
                        GL11.glColor4f(0.99F, 0.84F, 0.45F, 0.92F * alpha);
                        pe$blitGlyph(PE_SYMBOLS[slot], cell);
                    }
                    // 表缺项就留空槽，不画替代形状：宁可少一个符号，也不画一个假符号
                } finally {
                    GL11.glPopMatrix();
                }
            }
        } finally {
            GL11.glPopMatrix();
        }
    }

    /**
     * 点阵画手：整字只开一次 {@code GL_QUADS}，逐行把<b>连续置位的位段并成一个矩形</b>再发 4 个顶点。
     *
     * <p>按位段并而不是一像素一个矩形：顶点少一半，也少了共边处的重复混合；但纵向不合并，相邻两行的矩形
     * 各画各的——多出来的那点顶点比一次矩形并查集便宜得多，也更好读。</p>
     */
    private static void pe$blitGlyph(int[] rows, float cell) {
        float bit = cell / PE_SYMBOL_GRID;
        float bleed = bit * (PE_GLYPH_INK - 1.0F) * 0.5F;
        float half = cell * 0.5F;
        GL11.glBegin(GL11.GL_QUADS);
        for (int row = 0; row < PE_SYMBOL_GRID; row++) {
            int bits = rows[row] & PE_ROW_MASK;
            if (bits == 0) {
                continue;
            }
            // 第 0 行在最上面：局部 +y 指向圆心，所以 y 从 +half 往 -half 走
            float yTop = half - row * bit + bleed;
            float yBottom = half - (row + 1) * bit - bleed;
            int col = 0;
            while (col < PE_SYMBOL_GRID) {
                if ((bits & (1 << col)) == 0) {
                    col++;
                    continue;
                }
                int run = col;
                while (run < PE_SYMBOL_GRID && (bits & (1 << run)) != 0) {
                    run++;
                }
                float xLeft = col * bit - half - bleed;
                float xRight = run * bit - half + bleed;
                GL11.glVertex2f(xLeft, yTop);
                GL11.glVertex2f(xRight, yTop);
                GL11.glVertex2f(xRight, yBottom);
                GL11.glVertex2f(xLeft, yBottom);
                col = run;
            }
        }
        GL11.glEnd();
    }

    /** 内层：界圈 + 大小两个六芒星（两个错开 180° 的三边形）+ 六道辐条，12 个尖互相穿插。 */
    private static void pe$drawInnerLattice(float radius, float rotationDegrees, float alpha) {
        GL11.glPushMatrix();
        try {
            GL11.glRotatef(rotationDegrees, 0.0F, 0.0F, 1.0F);
            GL11.glColor4f(0.82F, 0.68F, 0.34F, 0.62F * alpha);
            pe$ring(radius * PE_LATTICE_OUTER, PE_RING_SEGMENTS);
            // 大六芒星的外接圆贴住界圈内侧；两个三边形顶点集正好是 6/2 星形的 6 个尖
            pe$regularPolygon(radius * PE_LATTICE_HEX, 3, 90.0F);
            pe$regularPolygon(radius * PE_LATTICE_HEX, 3, 270.0F);
            GL11.glColor4f(0.82F, 0.68F, 0.34F, 0.55F * alpha);
            pe$ring(radius * PE_LATTICE_INNER, PE_RING_SEGMENTS);
            // 小六芒星相对大星转 30°，两星之间留一圈可读的空隙
            pe$regularPolygon(radius * PE_LATTICE_INNER, 3, 30.0F);
            pe$regularPolygon(radius * PE_LATTICE_INNER, 3, 150.0F);
            // 六道辐条把两层星盘钉在一起：两端都落在两个星的顶点上，不落在边中间
            GL11.glColor4f(0.88F, 0.74F, 0.38F, 0.45F * alpha);
            GL11.glBegin(GL11.GL_LINES);
            for (int i = 0; i < 6; i++) {
                double angle = Math.toRadians(30.0 + i * 60.0);
                float cos = (float) Math.cos(angle);
                float sin = (float) Math.sin(angle);
                GL11.glVertex2f(cos * radius * PE_LATTICE_INNER, sin * radius * PE_LATTICE_INNER);
                GL11.glVertex2f(cos * radius * PE_LATTICE_HEX, sin * radius * PE_LATTICE_HEX);
            }
            GL11.glEnd();
        } finally {
            GL11.glPopMatrix();
        }
    }

    /** 中心印记：小六芒星 + 内圈 + 六道短芒 + 一点。让圆心不是一块空白，但也不抢外圈的戏。 */
    private static void pe$drawCenterSigil(float radius, float rotationDegrees, float alpha) {
        GL11.glPushMatrix();
        try {
            GL11.glRotatef(rotationDegrees, 0.0F, 0.0F, 1.0F);
            GL11.glColor4f(1.00F, 0.90F, 0.56F, 0.90F * alpha);
            pe$ring(radius * PE_CORE_RING, 36);
            pe$regularPolygon(radius * PE_CORE_RING, 3, 90.0F);
            pe$regularPolygon(radius * PE_CORE_RING, 3, 270.0F);
            GL11.glColor4f(0.95F, 0.82F, 0.46F, 0.60F * alpha);
            pe$ring(radius * PE_CORE_INNER, 24);
            GL11.glBegin(GL11.GL_LINES);
            for (int i = 0; i < 6; i++) {
                double angle = Math.toRadians(30.0 + i * 60.0);
                float cos = (float) Math.cos(angle);
                float sin = (float) Math.sin(angle);
                GL11.glVertex2f(cos * radius * PE_CORE_INNER, sin * radius * PE_CORE_INNER);
                GL11.glVertex2f(cos * radius * PE_CORE_RAY, sin * radius * PE_CORE_RAY);
            }
            GL11.glEnd();
            // 中心一点用小圆环画：glPointSize 的点在各驱动尺寸不一致，1px 的环才稳
            GL11.glColor4f(1.00F, 0.94F, 0.70F, 0.95F * alpha);
            pe$dot(0.0F, 0.0F, Math.max(0.5F, radius * PE_CORE_DOT), 8);
        } finally {
            GL11.glPopMatrix();
        }
    }

    // ---------------------------------------------------------------- 图元

    /** 闭合圆：LINE_LOOP 而不是在 STRIP 里重复首点，驱动接缝更少。 */
    private static void pe$ring(float radius, int segments) {
        GL11.glBegin(GL11.GL_LINE_LOOP);
        for (int i = 0; i < segments; i++) {
            double angle = i * (PE_TAU / segments);
            GL11.glVertex2f(radius * (float) Math.cos(angle), radius * (float) Math.sin(angle));
        }
        GL11.glEnd();
    }

    /** 正多边形：六芒星就是两个起始角相差 180° 的三边形。 */
    private static void pe$regularPolygon(float radius, int sides, float startDegrees) {
        GL11.glBegin(GL11.GL_LINE_LOOP);
        for (int i = 0; i < sides; i++) {
            double angle = Math.toRadians(startDegrees + i * (360.0F / sides));
            GL11.glVertex2f(radius * (float) Math.cos(angle), radius * (float) Math.sin(angle));
        }
        GL11.glEnd();
    }

    /** 极小的圆环，当"点"用；段数少，远看就是一个像素。 */
    private static void pe$dot(float cx, float cy, float radius, int segments) {
        int seg = segments < 3 ? 3 : segments;
        GL11.glBegin(GL11.GL_LINE_LOOP);
        for (int i = 0; i < seg; i++) {
            double angle = i * (PE_TAU / seg);
            GL11.glVertex2f(cx + radius * (float) Math.cos(angle), cy + radius * (float) Math.sin(angle));
        }
        GL11.glEnd();
    }
}
