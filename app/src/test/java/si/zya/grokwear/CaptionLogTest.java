package si.zya.grokwear;

import org.junit.Test;
import static org.junit.Assert.*;

public final class CaptionLogTest {
    private static String at(CaptionLog log,int i){return log.lines().get(i).display();}

    @Test public void aBotTurnShowsAsFarAsPlaybackAndNeverGoesBack(){
        CaptionLog log=new CaptionLog();String said="Hi there. It is ten. Bring a coat.";
        log.update(false,said,"Hi there.");assertEquals("Hi there.",at(log,0));
        log.update(false,said,"It is ten.");assertEquals("Hi there. It is ten.",at(log,0));
        log.update(false,said,"Hi there.");assertEquals("Hi there. It is ten.",at(log,0));
        log.update(false,said,"");assertEquals(said,at(log,0));assertEquals(1,log.lines().size());
    }
    @Test public void anInterruptedTurnStaysWhereItWas(){
        CaptionLog log=new CaptionLog();String said="One. Two. Three.";
        log.update(false,said,"One.");log.cut();log.update(false,said,"Three.");assertEquals("One.",at(log,0));
        log.update(true,"Stop","");log.update(false,"Sure.","Sure.");
        assertEquals(3,log.lines().size());assertEquals("One.",at(log,0));assertEquals("Sure.",at(log,2));
    }
    @Test public void theCallersRevisedWordsReplaceTheirBubbleUntilTheTurnIsOver(){
        CaptionLog log=new CaptionLog();
        log.update(true,"what is","");log.update(true,"What's next","");assertEquals(1,log.lines().size());assertEquals("What's next",at(log,0));
        log.turnOver();log.update(true,"Hello?","");assertEquals(2,log.lines().size());
        // The same words again are the same turn.
        log.turnOver();log.update(true,"Hello?","");assertEquals(2,log.lines().size());
    }
    @Test public void separateBotTurnsAreKeptAndSnapshotsDoNotRepeatThem(){
        CaptionLog log=new CaptionLog();
        log.update(false,"Let me check.","");log.update(false,"Let me check.","");log.update(false,"It's at ten.","");
        assertEquals(2,log.lines().size());assertTrue(log.botSpoke());
    }
    @Test public void markdownIsNotShownEvenHalfway(){
        CaptionLog log=new CaptionLog();log.update(false,"It is **ten. Go** now.","It is **ten.");
        assertEquals("It is ten.",at(log,0));
    }
    @Test public void emptyCaptionsAreIgnoredAndOldTurnsDrop(){
        CaptionLog log=new CaptionLog();log.update(false,"  ","");assertTrue(log.lines().isEmpty());assertFalse(log.botSpoke());
        for(int i=0;i<CaptionLog.MAX+5;i++)log.update(false,"Answer "+i+".","");
        assertEquals(CaptionLog.MAX,log.lines().size());assertEquals("Answer 5.",at(log,0));
        log.clear();assertTrue(log.lines().isEmpty());
    }
    @Test public void previewStatesFillTheLog(){
        CaptionLog log=new CaptionLog();
        assertEquals("connecting",CallPreview.apply("calling",log));assertTrue(log.lines().isEmpty());
        assertEquals("thinking",CallPreview.apply("captions_user",log));assertTrue(log.lines().get(1).user);
        assertEquals("home_primary",CallPreview.apply("home_primary",log));assertTrue(log.lines().isEmpty());
    }
}
