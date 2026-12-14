package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import org.junit.Test;

/**
 * <b>The semantics of role 3's ore filter, pinned before it was optimised.</b> The rule used to live inside
 * {@code MTEHatchStockingInputPort#pe$matchesOre}, which no test can instantiate (its parent is a GregTech MTE), so this
 * matrix was written against that implementation's <em>behaviour as written</em> - including the corners - and it stayed
 * green through the change from "compile a {@code Pattern} per ore name" to "compile once per filter". That is the whole
 * point: equivalence is what this file says, not what the optimisation claims.
 *
 * <p>Every case below is a sentence of the old code: comma separated entries, {@code *} as a wildcard, everything else
 * quoted literally, a full (anchored) match, first hit wins, and an empty filter accepting everything.</p>
 */
public class PeOreFilterTest {

    private static final String[] INGOT_IRON = { "ingotIron" };

    private static final String[] NONE = {};

    /** A plain name matches itself and nothing else - the match is anchored, not a substring search. */
    @Test
    public void aPlainNameMatchesOnlyItself() {
        assertTrue(PeOreFilter.pe$matches("ingotIron", INGOT_IRON));
        assertFalse("a substring must not match", PeOreFilter.pe$matches("ingot", INGOT_IRON));
        assertFalse("and neither must a longer name", PeOreFilter.pe$matches("ingotIronHot", INGOT_IRON));
    }

    /** Several comma separated entries are alternatives; one hit is enough, and spaces around an entry are ignored. */
    @Test
    public void commaSeparatedEntriesAreAlternatives() {
        assertTrue(PeOreFilter.pe$matches("ingotIron,ingotGold", INGOT_IRON));
        assertTrue(PeOreFilter.pe$matches("ingotGold , ingotIron", INGOT_IRON));
        assertFalse(PeOreFilter.pe$matches("ingotGold,ingotCopper", INGOT_IRON));
        // split(",") with no limit drops trailing empty entries: "ingotIron," names one entry, not two.
        assertTrue(PeOreFilter.pe$matches("ingotIron,", INGOT_IRON));
        // ... and "," alone names none at all, which is the "matches nothing" state rather than "match everything".
        assertFalse(PeOreFilter.pe$matches(",", INGOT_IRON));
    }

    /** A {@code *} is "anything, including nothing" - and a trailing one keeps its empty tail, so "ingot*" is a prefix. */
    @Test
    public void theWildcardSpansAnyRunIncludingAnEmptyOne() {
        assertTrue(PeOreFilter.pe$matches("ingot*", INGOT_IRON));
        assertTrue(PeOreFilter.pe$matches("*Iron", INGOT_IRON));
        assertTrue(PeOreFilter.pe$matches("ing*tIron", INGOT_IRON));
        assertTrue("two wildcards side by side change nothing", PeOreFilter.pe$matches("ingot**", INGOT_IRON));
        assertTrue("a bare wildcard accepts every name", PeOreFilter.pe$matches("*", INGOT_IRON));
        assertFalse("the wildcard is still anchored at both ends", PeOreFilter.pe$matches("*Ingot", INGOT_IRON));
        // and this is a genuine tail match: "ingotIron" really does end in "ron", which is why the anchored case above uses
        // a prefix instead of a lowercase suffix.
        assertTrue(PeOreFilter.pe$matches("*ron", INGOT_IRON));
    }

    /** Everything that is not a wildcard is literal: a filter's dots, brackets and stars-in-name are quoted, not regex. */
    @Test
    public void regexMetacharactersInANameAreLiteral() {
        final String dotted = "dust.small.iron";
        assertTrue("a dot in the filter is a dot", PeOreFilter.pe$matches("dust.small.iron", new String[] { dotted }));
        assertFalse("and it does not stand for any character", PeOreFilter.pe$matches("dustXsmall.iron", new String[] { dotted }));
        final String bracketed = "ore(fake)";
        assertTrue("brackets are literal", PeOreFilter.pe$matches("ore(fake)", new String[] { bracketed }));
        final String starred = "star*literal";
        assertTrue("a star in the *name* is just a character; in the filter it is a wildcard over it",
            PeOreFilter.pe$matches("star*literal", new String[] { starred }));
        assertTrue("so the wildcard can consume it", PeOreFilter.pe$matches("star*", new String[] { starred }));
        assertFalse("but a name that is only a dot is not accepted by a two character filter",
            PeOreFilter.pe$matches("ab", new String[] { "." }));
    }

    /** The empty filter accepts everything - it is the default state and the "no filter" answer, not "match nothing". */
    @Test
    public void theEmptyFilterAcceptsEverything() {
        assertTrue(PeOreFilter.pe$matches("", INGOT_IRON));
        assertTrue("an item with no ore ids at all is accepted while no filter is set",
            PeOreFilter.pe$matches("", NONE));
        assertTrue(PeOreFilter.pe$matches("", null));
        assertEquals("and the compiled form takes the fast path with no patterns at all", 0,
            PeOreFilter.pe$compile("").pe$size());
        assertTrue(PeOreFilter.pe$compile("").pe$acceptsAll());
    }

    /** An item whose ore list is empty (or missing entirely) matches no filter - there is no name to ask about. */
    @Test
    public void anItemWithNoOreIdsMatchesNoFilter() {
        assertFalse(PeOreFilter.pe$matches("*", NONE));
        assertFalse(PeOreFilter.pe$matches("ingotIron", NONE));
        // A null array: the OLD inline code threw an NPE here, because its loop ran straight over the array. The production
        // caller cannot reach it (OreDictionary.getOreIDs never answers null), so the optimised rule states the answer -
        // "no names, no match" - instead of leaving a latent NPE in a matcher. This is the one behaviour the change
        // deliberately improves, and it is called out in the delivery report rather than hidden.
        assertFalse(PeOreFilter.pe$matches("ingotIron", null));
        // A null *filter* is the empty filter (the field is normalised to "" when it is set), so it accepts everything even
        // when the item has no ore names at all - the check runs before any name is looked at.
        assertTrue(PeOreFilter.pe$matches((String) null, null));
        assertTrue(PeOreFilter.pe$matches((String) null, NONE));
    }

    /** A filter of nothing but whitespace names one entry that trims to the empty string: it matches only an empty name. */
    @Test
    public void aBlankEntryMatchesOnlyAnEmptyName() {
        assertFalse(PeOreFilter.pe$matches(" ", INGOT_IRON));
        assertFalse(PeOreFilter.pe$matches("   ,  ", INGOT_IRON));
        assertTrue("the empty ore name is what a blank entry stands for", PeOreFilter.pe$matches(" ", new String[] { "" }));
        assertEquals("both blank entries survive the comma split", 2, PeOreFilter.pe$compile("  ,  ").pe$size());
    }

    /** Any of the item's ore names may satisfy the filter, not just the first. */
    @Test
    public void anyOfTheItemsOreNamesMayMatch() {
        final String[] two = { "ingotCopper", "ingotIron" };
        assertTrue(PeOreFilter.pe$matches("ingotIron", two));
        assertTrue(PeOreFilter.pe$matches("ingotCopper", two));
        assertFalse(PeOreFilter.pe$matches("ingotGold", two));
    }

    /** The compiled form is reusable: matching twice answers the same, and the filter string is never mutated. */
    @Test
    public void aCompiledFilterAnswersTheSameEveryTime() {
        final PeOreFilter.Compiled compiled = PeOreFilter.pe$compile("ingot*,*Gold");
        assertEquals("two entries were compiled", 2, compiled.pe$size());
        assertTrue(PeOreFilter.pe$matches(compiled, "ingotIron"));
        assertTrue(PeOreFilter.pe$matches(compiled, "ingotGold"));
        assertFalse(PeOreFilter.pe$matches(compiled, "dustIron"));
        assertTrue("and again", PeOreFilter.pe$matches(compiled, "ingotIron"));
        assertFalse("null is not a name", PeOreFilter.pe$matches(compiled, null));
    }
}
