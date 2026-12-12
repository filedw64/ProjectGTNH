package moze_intel.projecte.manual;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.util.ResourceLocation;

import java.util.Arrays;
import java.util.List;

/**
 * A shim class that very slightly modifies the behavior of the default fontrenderer. The modifed area is indicated via comment.
 */
@SideOnly(Side.CLIENT)
public class ManualFontRenderer extends FontRenderer
{
    public ManualFontRenderer()
    {
        super(Minecraft.getMinecraft().gameSettings, new ResourceLocation("textures/font/ascii.png"), Minecraft.getMinecraft().renderEngine, false);
    }

    @Override
    public List<String> listFormattedStringToWidth(String string, int width)
    {
        return Arrays.asList(this.wrapFormStringToWidth(string, width).split("\n"));
    }

    String wrapFormStringToWidth(String str, int width)
    {
        int j = this.sizeStringToWidth(str, width);

        if (str.length() <= j)
        {
            return str;
        }

        // sizeStringToWidth 把断行点报成「该行最后一个空格的下标」。若那个空格恰好成了剩余串的第一个
        // 字符，它会返回 0——中文与英文/数字混排时很常见（正文里「…供给 EMC…」这种就够）。返回 0 时
        // 下面那句 substring 一个字符都不前进，递归入参与原串相同 ⇒ 无限自递归 ⇒ StackOverflowError；
        // 而 ManualPageHandler 在 Initializing game 阶段就把所有正文排一遍，等于启动即崩。
        // 原版 FontRenderer 这里永远是 substring(j + 1)，天然前进一个字符；本类为了保留行尾空格改成了
        // 只在换行时前进，因此必须自己补上「至少前进一次」的保证。丢掉那个空格也正是原版的行为。
        if (j <= 0)
        {
            return this.wrapFormStringToWidth(str.substring(1), width);
        }

        String s1 = str.substring(0, j);
        char c0 = str.charAt(j);
        boolean flag = c0 == 10; // Changed here: Remove check for space (ascii 32)
        String s2 = getFormatFromString(s1) + str.substring(j + (flag ? 1 : 0));

        // 兜底：s1 里带 § 颜色码时 getFormatFromString 会把长度补回来；万一补回的量不小于前进量，
        // 递归入参就没真正变短，仍会原地打转。宁可这一段不折行，也不要冒第二次无限递归的风险。
        if (s2.length() >= str.length())
        {
            return str;
        }

        return s1 + "\n" + this.wrapFormStringToWidth(s2, width);
    }

    /*
     * Copy of some fontrenderer methods because they are private in the superclass
     */
    private int sizeStringToWidth(String p_78259_1_, int p_78259_2_)
    {
        int j = p_78259_1_.length();
        int k = 0;
        int l = 0;
        int i1 = -1;

        for (boolean flag = false; l < j; ++l)
        {
            char c0 = p_78259_1_.charAt(l);

            switch (c0)
            {
                case 10:
                    --l;
                    break;
                case 167:
                    if (l < j - 1)
                    {
                        ++l;
                        char c1 = p_78259_1_.charAt(l);

                        if (c1 != 108 && c1 != 76)
                        {
                            if (c1 == 114 || c1 == 82 || isFormatColor(c1))
                            {
                                flag = false;
                            }
                        } else
                        {
                            flag = true;
                        }
                    }

                    break;
                case 32:
                    i1 = l;
                default:
                    k += Minecraft.getMinecraft().fontRenderer.getCharWidth(c0); // Need to call it on the real fontrenderer due to state stuff >.>

                    if (flag)
                    {
                        ++k;
                    }
            }

            if (c0 == 10)
            {
                ++l;
                i1 = l;
                break;
            }

            if (k > p_78259_2_)
            {
                break;
            }
        }

        return l != j && i1 != -1 && i1 < l ? i1 : l;
    }

    private static String getFormatFromString(String p_78282_0_)
    {
        String s1 = "";
        int i = -1;
        int j = p_78282_0_.length();

        while ((i = p_78282_0_.indexOf(167, i + 1)) != -1)
        {
            if (i < j - 1)
            {
                char c0 = p_78282_0_.charAt(i + 1);

                if (isFormatColor(c0))
                {
                    s1 = "\u00a7" + c0;
                } else if (isFormatSpecial(c0))
                {
                    s1 = s1 + "\u00a7" + c0;
                }
            }
        }

        return s1;
    }

    private static boolean isFormatColor(char p_78272_0_)
    {
        return p_78272_0_ >= 48 && p_78272_0_ <= 57 || p_78272_0_ >= 97 && p_78272_0_ <= 102 || p_78272_0_ >= 65 && p_78272_0_ <= 70;
    }

    private static boolean isFormatSpecial(char p_78270_0_)
    {
        return p_78270_0_ >= 107 && p_78270_0_ <= 111 || p_78270_0_ >= 75 && p_78270_0_ <= 79 || p_78270_0_ == 114 || p_78270_0_ == 82;
    }

}