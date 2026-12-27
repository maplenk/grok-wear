package si.zya.grokwear;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class CaptionPaceTest {
    @Test public void readingTimeGrowsWithTheSentenceWithinLimits(){
        assertEquals(CaptionPace.MIN_MS,CaptionPace.readMs("Sure."));
        assertEquals(11*CaptionPace.PER_WORD_MS,CaptionPace.readMs("Your next meeting is at ten with the design team today."));
        assertEquals(CaptionPace.MAX_MS,CaptionPace.readMs("one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen twenty twenty-one"));
        assertEquals(CaptionPace.MIN_MS,CaptionPace.readMs(""));
        assertEquals(CaptionPace.MIN_MS,CaptionPace.readMs(null));
        assertEquals(CaptionPace.MIN_MS,CaptionPace.readMs("   \t\n  "));
        assertEquals(6*CaptionPace.PER_WORD_MS,CaptionPace.readMs("  one   two\tthree\nfour   five six  "));
    }
    @Test public void eachSentenceStaysUpUntilItCanBeRead(){
        String first="Your next meeting is at ten with the design team today.";
        assertEquals(0,CaptionPace.next(0,2,CaptionPace.readMs(first)-1,first));
        assertEquals(1,CaptionPace.next(0,2,CaptionPace.readMs(first),first));
        // One step at a time, even after a long pause, so no sentence is skipped.
        assertEquals(1,CaptionPace.next(0,2,60_000,first));
    }
    @Test public void theLastSentenceStaysAndNeverGoesPastTheEnd(){
        assertEquals(2,CaptionPace.next(2,2,60_000,"Done."));
        assertEquals(1,CaptionPace.next(3,1,0,"Done."));
        assertEquals(-1,CaptionPace.waitMs(2,2,0,"Done."));
        assertEquals(CaptionPace.MIN_MS-500,CaptionPace.waitMs(0,1,500,"Sure."));
    }
    @Test public void sentencesSplitWhereTheSpokenLineDoes(){
        String answer="Rainbows start with sunlight. Each color bends differently! Why? Light";
        assertEquals(java.util.List.of("Rainbows start with sunlight.","Each color bends differently!","Why?","Light"),MessageText.sentences(answer));
        for(String part:MessageText.sentences(answer))assertEquals(part,MessageText.sentenceAt(answer,(answer.indexOf(part)+.5)/answer.length()));
        assertEquals(java.util.List.of(),MessageText.sentences(""));
        assertEquals(java.util.List.of("3.5 km away."),MessageText.sentences("3.5 km away."));
    }
}
