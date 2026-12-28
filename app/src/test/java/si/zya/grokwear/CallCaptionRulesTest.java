package si.zya.grokwear;

import org.junit.Test;
import static org.junit.Assert.*;
import static si.zya.grokwear.CallStatus.*;

public final class CallCaptionRulesTest {
    @Test public void wordsAppearOneAtATime(){
        String text="Hey, Emerson.  Is it?";int at=WordPace.next(text,0);assertEquals("Hey,",text.substring(0,at));
        at=WordPace.next(text,at);assertEquals("Hey, Emerson.",text.substring(0,at));
        at=WordPace.next(text,at);assertEquals("Hey, Emerson.  Is",text.substring(0,at));
        assertEquals(text.length(),WordPace.next(text,WordPace.next(text,at)));
        // No spaces to go by.
        assertEquals(2,WordPace.next("こんにちは",0));assertEquals(5,WordPace.next("こんにちは",4));
        assertEquals(0,WordPace.next("",0));
    }
    @Test public void newWordsAreFollowedOnlyAtTheBottom(){
        assertTrue(FollowNewest.atBottom(0,80,100,8));assertTrue(FollowNewest.atBottom(195,300,100,8));
        assertFalse(FollowNewest.atBottom(100,300,100,8));assertEquals(0,FollowNewest.bottom(50,100));
    }
    @Test public void statusWordsAreGrokBots(){
        assertEquals(Line.CALLING,line("connecting",false));assertEquals(Line.LOADING_CHAT,line("connecting",true));
        assertEquals(Line.RECONNECTING,line("reconnecting",false));assertEquals(Line.ENDING,line("ending",false));
        assertEquals(Line.PAUSED,line("paused",false));
        for(String live:new String[]{"listening","thinking","speaking","muted"})assertEquals(Line.NONE,line(live,false));
    }
    @Test public void onlyAForgottenCallEndsByItself(){
        long minute=60_000;
        assertFalse(CallStatus.forgotten(10*minute-1,false,false));assertTrue(CallStatus.forgotten(10*minute,false,false));
        // A long answer still playing isn't a forgotten call.
        assertFalse(CallStatus.forgotten(15*minute,true,false));assertTrue(CallStatus.forgotten(20*minute,true,false));
        // A goodbye whose sound never finishes must not keep the call open.
        assertFalse(CallStatus.forgotten(minute,true,true));assertTrue(CallStatus.forgotten(2*minute,true,true));
    }
    @Test public void aLongStatusShrinksThenTakesTheNamesLine(){
        assertEquals(Place.UNDER,place(60,50,60,false));assertEquals(Place.UNDER_SMALL,place(70,60,60,false));
        assertEquals(Place.NAME,place(90,75,60,false));assertEquals(Place.NAME,place(10,8,60,true));
    }
    @Test public void theSavedBigFaceChoiceIsKept(){
        assertTrue(CaptionSetting.captions(null));assertFalse(CaptionSetting.captions(true));assertTrue(CaptionSetting.captions(false));
        assertFalse(CaptionSetting.captions(CaptionSetting.toSave(false)));assertTrue(CaptionSetting.captions(CaptionSetting.toSave(true)));
    }
}
