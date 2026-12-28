package si.zya.grokwear;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class MessageTextTest {
    @Test public void formatsBotRepliesWithoutExposingMarkup() {
        assertEquals("research bot: Ready\n• Use the report (example.test)",
            MessageText.plain("**research bot**: _Ready_\n- Use [the report](https://example.test/report)"));
    }
    @Test public void preservesMathIdentifiersAndLiteralHtmlAsText() {
        assertEquals("2 * 3 = 6; account_key; <script>alert(1)</script>",
            MessageText.plain("2 * 3 = 6; account_key; <script>alert(1)</script>"));
    }
    @Test public void formatsCommonBlockAndCodeSyntax() {
        assertEquals("Summary\nReviewed\nold new\nhello_world()", MessageText.plain(
            "# Summary\n> Reviewed\n~~old~~ `new`\n```java\nhello_world()\n```"));
    }
    @Test public void handlesEmptyAndUnbalancedTextWithoutDroppingIt() {
        assertEquals("", MessageText.plain(null));
        assertEquals("**unfinished and [broken", MessageText.plain("**unfinished and [broken"));
    }
    @Test public void styledKeepsBoldAndHeadingsAsRangesWithPlainText() {
        MessageText.Styled styled = MessageText.styled("# Fares\nCheapest is **10/10 NT$3,430**, __down 5.8%__ and _calm_");
        assertEquals("Fares\nCheapest is 10/10 NT$3,430, down 5.8% and calm", styled.text);
        assertArrayEquals(new int[]{0, 5, 18, 32, 34, 43}, styled.bold);
        assertEquals("Fares", styled.text.substring(styled.bold[0], styled.bold[1]));
        assertEquals("10/10 NT$3,430", styled.text.substring(styled.bold[2], styled.bold[3]));
    }
    @Test public void styledTextMatchesPlainText() {
        for (String sample : new String[]{"**research bot**: _Ready_\n- Use [the report](https://example.test/report)",
                "2 * 3 = 6; account_key", "**unfinished and [broken", "  **lead** trailing  ", "", "~~old~~ `new`",
                "| Day | Fare |\n| --- | --- |\n| **Oct 10** | [Book](https://www.ana.co.jp/fares) |"})
            assertEquals(MessageText.plain(sample), MessageText.styled(sample).text);
        assertArrayEquals(new int[]{0, 4}, MessageText.styled("  **lead** trailing  ").bold);
        assertArrayEquals(new int[0], MessageText.styled("**unfinished and [broken").bold);
    }
    @Test public void sentenceAtFollowsThePositionThroughTheAnswer(){
        String answer="Rainbows start with sunlight. Each color bends differently! Then it reflects? Done";
        assertEquals("Rainbows start with sunlight.",MessageText.sentenceAt(answer,0));
        assertEquals("Each color bends differently!",MessageText.sentenceAt(answer,0.45));
        assertEquals("Then it reflects?",MessageText.sentenceAt(answer,0.8));
        assertEquals("Done",MessageText.sentenceAt(answer,1));
        assertEquals("",MessageText.sentenceAt("",0.5));
    }
    // Long replies are cleaned on the main thread, so no pattern may be quadratic: runs of "[" or of blank lines
    // took seconds at 16K characters, and over 20 s at 64K, before the line-start and link patterns were bounded.
    @Test(timeout=3000) public void longRunsOfBracketsPipesOrBlankLinesStayFast() {
        for (String unit : new String[]{"[", "\n", " \n", "\t\n", "|a"}) {
            String in = unit.repeat(64000 / unit.length());
            MessageText.plain(in); MessageText.styled(in); MessageText.links(in);
        }
    }
    @Test public void linksQuotesBulletsAndFencesAfterBlankLinesStillFormat() {
        assertEquals("see the report (example.test)", MessageText.plain("see [the report](https://example.test/r)"));
        assertEquals("a\n• one\nquoted", MessageText.plain("a\n\n\n- one\n\n> quoted"));
        assertEquals("code", MessageText.plain("\n\n```\ncode\n```"));
        // As the regex did: a link's text runs to the first "]" on its line, "[" included.
        assertEquals("a [b (example.test)", MessageText.plain("[a [b](https://example.test)"));
        assertEquals("x and [[z", MessageText.plain("![x](y) and [[[z](w)"));
    }
    @Test public void plainFastPathAndManyBoldRangesStayExact() {
        assertEquals("Ready when you are", MessageText.plain("  Ready when you are  "));
        MessageText.Styled simple = MessageText.styled("  Ready when you are  ");
        assertEquals("Ready when you are", simple.text);
        assertArrayEquals(new int[0], simple.bold);
        String many = "**a** **b** **c** **d** **e** **f** **g** **h** **i** **j**";
        MessageText.Styled s = MessageText.styled(many);
        assertEquals("a b c d e f g h i j", s.text);
        assertEquals(20, s.bold.length);
        assertEquals(MessageText.plain(many), s.text);
    }
    @Test public void linksKeepSiteNameFullAddressAndRejectAddressesThatHideTheirRealSite() {
        String raw = "Read [Docs](https://www.example.com/guide?page=2), [example.com](https://example.com/same), or visit https://status.example.org/now.";
        MessageText.Styled s = MessageText.styled(raw);
        assertEquals("Read Docs (example.com), example.com, or visit status.example.org.", s.text);
        assertEquals(s.text, MessageText.plain(raw));
        assertEquals(3, s.links.size());
        assertEquals("Docs", s.links.get(0).label);
        assertEquals("https://www.example.com/guide?page=2", s.links.get(0).url);
        assertEquals("example.com", s.links.get(0).host);
        assertEquals("https://example.com/same", s.links.get(1).url);
        assertEquals("https://status.example.org/now", s.links.get(2).url);
        assertEquals("status.example.org", s.links.get(2).host);

        // Spoofing / deceptive addresses are never shown and never kept.
        String[] badUrls = {
            "https://google.com@evil.com/login",
            "https://google.com\\@evil.com/login",
            "https://google.com%2e@evil.com/login",
            "https://xn--pple-43d.com/login",
            "https://\u0430pple.com/login", // Cyrillic 'а' homograph
            "javascript:alert(1)",
            "data:text/html,<b>hi</b>",
            "file:///etc/passwd",
            "sand://internal/page",
            "http://127.0.0.1/admin",
            "https://[::1]/",
            "https://2130706433/",
            "https://localhost/test",
            "https://example.com:8443/secret",
            ""
        };
        for (String bad : badUrls) {
            assertNull(bad, MessageText.safeSite(bad));
            assertEquals("Click", MessageText.plain("[Click](" + bad + ")"));
            assertTrue(bad, MessageText.links("[Click](" + bad + ")").isEmpty());
        }
        // Other bare addresses stay as written, so nothing a Bot says disappears, but are never kept as links.
        assertEquals("Open http://192.168.0.5:8080/setup now", MessageText.plain("Open http://192.168.0.5:8080/setup now"));
        assertEquals("See https://google.com@evil.com/login now", MessageText.styled("See https://google.com@evil.com/login now").text);
        assertTrue(MessageText.styled("See https://google.com@evil.com/login now").links.isEmpty());
        assertTrue(MessageText.links("See https://google.com@evil.com/login now").isEmpty());
        // Duplicate URLs are deduplicated.
        List<MessageText.Link> deduped = MessageText.links("[A](https://example.com/x) and [B](https://example.com/x)");
        assertEquals(1, deduped.size());
    }
    @Test public void simpleTablesReadAsLinesWithoutRawPipesWhilePreservingCodeAndNonTables() {
        String twoCol = "| Day | Fare |\n| --- | ---: |\n| Oct 10 | **NT$3,430** |\n| Oct 27 | NT$3,980 |";
        assertEquals("Oct 10: NT$3,430\nOct 27: NT$3,980", MessageText.plain(twoCol));
        MessageText.Styled styledTwo = MessageText.styled(twoCol);
        assertEquals("Oct 10: NT$3,430\nOct 27: NT$3,980", styledTwo.text);
        assertEquals("NT$3,430", styledTwo.text.substring(styledTwo.bold[0], styledTwo.bold[1]));

        String threeCol = "Airline | Date | Price\n:---|:---:|---:\nANA | Oct 10 | $420\nJAL | Oct 12 | $450";
        assertEquals("ANA · Date: Oct 10 · Price: $420\nJAL · Date: Oct 12 · Price: $450", MessageText.plain(threeCol));

        // Escaped pipe inside a cell stays literal; header-only table renders header line.
        assertEquals("A|B: C", MessageText.plain("| Col1 | Col2 |\n|---|---|\n| A\\|B | C |"));
        assertEquals("Name · Value", MessageText.plain("| Name | Value |\n| --- | --- |"));

        // Non-table pipes and fenced code blocks stay untouched.
        assertEquals("a | b", MessageText.plain("a | b"));
        assertEquals("| a | b |\n| --- | --- |", MessageText.plain("```\n| a | b |\n| --- | --- |\n```"));
    }

    @Test public void cutTextNeverEndsInHalfAnEmoji() {
        assertEquals("abc", MessageText.cut("abc", 3));
        assertEquals("ab", MessageText.cut("abc", 2));
        assertEquals("ab", MessageText.cut("ab\uD83D\uDE00c", 3));
        assertEquals("ab\uD83D\uDE00", MessageText.cut("ab\uD83D\uDE00c", 4));
        assertEquals("", MessageText.cut("\uD83D\uDE00", 1));
        assertEquals("", MessageText.cut("abc", 0));
        String prose = BotEvents.prose("a".repeat(299) + "\uD83D\uDE00 more");
        assertEquals("a".repeat(299), prose);
    }
}
