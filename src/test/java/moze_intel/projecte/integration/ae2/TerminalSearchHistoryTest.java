package moze_intel.projecte.integration.ae2;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TerminalSearchHistoryTest {
    @Test
    public void bothEndsClampAndDownRestoresTheExactDraft() {
        TerminalSearchHistory history = new TerminalSearchHistory();
        String draft = "  @gregtech plat";
        assertEquals(draft, history.older(draft));
        history.remember("iron");
        history.remember("@gregtech #128 plate");
        String current = history.older(draft);
        assertEquals("@gregtech #128 plate", current);
        assertEquals("iron", history.older(current));
        assertEquals("iron", history.older("iron"));
        assertEquals(current, history.newer("iron"));
        assertEquals(draft, history.newer(current));
        assertEquals(draft, history.newer(draft));
    }

    @Test
    public void editingARecalledQueryStartsANewDraft() {
        TerminalSearchHistory history = new TerminalSearchHistory();
        history.remember("iron");
        assertEquals("iron", history.older("gold"));
        history.endBrowsing();
        assertEquals("iron plate", history.newer("iron plate"));
        assertEquals("iron", history.older("iron plate"));
        assertEquals("iron plate", history.newer("iron"));
    }

    @Test
    public void resubmissionMovesAQueryToTheFrontAndBlanksAreIgnored() {
        TerminalSearchHistory history = new TerminalSearchHistory();
        history.remember("iron");
        history.remember("gold");
        history.remember("iron");
        history.remember("  ");
        assertEquals("iron", history.older(""));
        assertEquals("gold", history.older("iron"));
        assertEquals("gold", history.older("gold"));
        history.endBrowsing();
        assertEquals("gold", history.older("iron"));
        assertEquals("iron", history.newer("gold"));
    }

    @Test
    public void eachWindowKeepsOnlyItsOwnLast32Queries() {
        TerminalSearchHistory first = new TerminalSearchHistory();
        TerminalSearchHistory second = new TerminalSearchHistory();
        for (int i = 0; i < 40; i++) first.remember("query " + i);
        assertEquals("draft", second.older("draft"));
        String current = "";
        for (int i = 39; i >= 8; i--) {
            current = first.older(current);
            assertEquals("query " + i, current);
        }
        assertEquals(current, first.older(current));
    }
}
