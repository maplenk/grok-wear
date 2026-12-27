package si.zya.grokwear;

import org.junit.Test;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class MessageTextTest {
    @Test public void formatsBotRepliesWithoutExposingMarkup() {
        assertEquals("research bot: Ready\n• Use the report",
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
                "2 * 3 = 6; account_key", "**unfinished and [broken", "  **lead** trailing  ", "", "~~old~~ `new`"})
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
    @Test(timeout=3000) public void longRunsOfBracketsOrBlankLinesStayFast() {
        for (String unit : new String[]{"[", "\n", " \n", "\t\n"}) {
            String in = unit.repeat(64000 / unit.length());
            MessageText.plain(in);MessageText.styled(in);
        }
    }
    @Test public void linksQuotesBulletsAndFencesAfterBlankLinesStillFormat() {
        assertEquals("see the report", MessageText.plain("see [the report](https://example.test/r)"));
        assertEquals("a\n• one\nquoted", MessageText.plain("a\n\n\n- one\n\n> quoted"));
        assertEquals("code", MessageText.plain("\n\n```\ncode\n```"));
        // As the regex did: a link's text runs to the first "]" on its line, "[" included.
        assertEquals("a [b", MessageText.plain("[a [b](https://example.test)"));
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
}
