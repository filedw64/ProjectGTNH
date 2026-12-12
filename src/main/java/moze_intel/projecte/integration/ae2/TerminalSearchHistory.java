package moze_intel.projecte.integration.ae2;

import java.util.ArrayList;
import java.util.List;

/** Complete storage queries from one terminal window, oldest first. */
final class TerminalSearchHistory {
    private static final int LIMIT = 32;
    private final List<String> entries = new ArrayList<>();
    private int cursor = -1;
    private String draft;

    void remember(String text) {
        endBrowsing();
        if (text.trim().isEmpty()) return;
        entries.remove(text);
        entries.add(text);
        if (entries.size() > LIMIT) entries.remove(0);
    }

    String older(String current) {
        if (entries.isEmpty()) return current;
        if (cursor < 0) {
            draft = current;
            cursor = entries.size();
            // The last submitted query may still be in the field after Enter or a quick fill.
            if (entries.get(cursor - 1).equals(current)) cursor--;
        }
        if (cursor > 0) cursor--;
        return entries.get(cursor);
    }

    String newer(String current) {
        if (cursor < 0) return current;
        cursor++;
        if (cursor < entries.size()) {
            String next = entries.get(cursor);
            if (cursor < entries.size() - 1 || !next.equals(draft)) return next;
        }
        String restored = draft;
        endBrowsing();
        return restored;
    }

    void endBrowsing() {
        cursor = -1;
        draft = null;
    }
}
