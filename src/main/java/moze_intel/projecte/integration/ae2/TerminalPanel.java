package moze_intel.projecte.integration.ae2;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * One area of the terminal window. A panel owns the coordinates of its own area and the drawing and hit code that
 * belongs to them; everything else stays with the host: {@link TerminalGui} holds the state (the server snapshot, the
 * text fields, the page cursors), the button table and the texture, and broadcasts the layers in a fixed order.
 *
 * <p>The split follows ae2thing's {@code IAEBasePanel}: the host iterates its panels and every panel draws and answers
 * for itself. It does not follow its xSize/x=-9000 tricks - this window is a real 500x450 rectangle, so a panel simply
 * does nothing while it is closed instead of parking widgets off screen.</p>
 *
 * <p>Panels are views, not models: they read and write the host's fields but keep no state of their own, which is what
 * keeps a single copy of the snapshot derived values (the CPU cursor, the alert page, the typed amounts).</p>
 */
@SideOnly(Side.CLIENT)
abstract class TerminalPanel {

    protected final TerminalGui gui;

    TerminalPanel(TerminalGui gui) {
        this.gui = gui;
    }

    /** The rectangle this panel answers for, in gui relative coordinates. */
    abstract Rect getRectangle();

    /** False while the panel is not part of the window; only the craft panel ever says no. */
    boolean visible() {
        return true;
    }

    /** Background sub layer: slot frames and item icons. The layer is already translated by guiLeft/guiTop. */
    void drawBackground(float partial, int mx, int my) {}

    /** Foreground sub layer: text, in gui relative coordinates (the layer's origin is already the gui corner). */
    void drawForeground(int mx, int my) {}

    /**
     * Modal rectangle of the background layer, painted after every panel's background so it covers them. The order of
     * the overlays is the dispatch order of {@link TerminalGui}, not the panel order.
     */
    void drawBackgroundOverlay() {}

    /** Modal text of the foreground layer, painted after every panel's foreground. */
    void drawForegroundOverlay(int mx, int my) {}

    /** True when this panel consumed the click; the dispatcher stops there and swallows the rest. */
    boolean mouseClicked(int mx, int my, int button) {
        return false;
    }

    /** Wheel inside this panel's rectangle; the dispatcher has already applied the modal precedence. */
    void mouseWheel(int x, int y, int delta) {}

    /** True when this panel consumed the key. */
    boolean keyTyped(char typed, int key) {
        return false;
    }

    /** Small immutable rectangle, so a panel reports its geometry instead of four loose ints. */
    static final class Rect {

        final int x, y, width, height;

        Rect(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        boolean contains(int px, int py) {
            return px >= x && px < x + width && py >= y && py < y + height;
        }
    }
}
