package si.zya.grokwear;

import org.junit.Test;
import static org.junit.Assert.*;

public class ChatScrollAnchorTest {
    @Test public void preservesExactMessageWhenUserScrolledUpAndNewMessageArrives(){
        ChatScrollAnchor.Saved saved=new ChatScrollAnchor.Saved("msg-2",12,180,false,true);
        // New message arrived at the bottom; msg-2 stays at top 192 -> scrollY stays 180.
        assertEquals(180,ChatScrollAnchor.restore(saved,false,false,100,600,192,true,false));
        // Even if a header above shifted msg-2 down to 220, scroll adjusts to 208 so msg-2 doesn't move on screen.
        assertEquals(208,ChatScrollAnchor.restore(saved,false,false,100,600,220,true,false));
    }

    @Test public void prependingOlderMessagesHoldsCurrentMessageInPlace(){
        ChatScrollAnchor.Saved saved=new ChatScrollAnchor.Saved("msg-10",8,140,true,true);
        // Prepending 400 px of older history shifts msg-10 from top 148 to 548 -> scroll becomes 540.
        assertEquals(540,ChatScrollAnchor.restore(saved,false,false,100,900,548,true,true));
    }

    @Test public void followsNewestWhenAlreadyAtNewestEnd(){
        ChatScrollAnchor.Saved atBottom=new ChatScrollAnchor.Saved("msg-5",10,400,true,true);
        assertEquals(520,ChatScrollAnchor.restore(atBottom,false,false,100,520,410,true,false));
        ChatScrollAnchor.Saved atTopNewestFirst=new ChatScrollAnchor.Saved("msg-5",0,100,true,true);
        assertEquals(100,ChatScrollAnchor.restore(atTopNewestFirst,false,true,100,520,160,true,false));
    }

    @Test public void firstHistoryLoadLandsAtNewestWhenNotScrolledAway(){
        ChatScrollAnchor.Saved empty=new ChatScrollAnchor.Saved("",0,0,true,false);
        assertEquals(480,ChatScrollAnchor.restore(empty,false,false,96,480,null,true,false));
        assertEquals(96,ChatScrollAnchor.restore(empty,false,true,96,480,null,true,false));
    }

    @Test public void explicitScrollToEndOverridesSavedAnchor(){
        ChatScrollAnchor.Saved reading=new ChatScrollAnchor.Saved("msg-2",12,180,false,true);
        assertEquals(600,ChatScrollAnchor.restore(reading,true,false,100,600,192,true,false));
        assertEquals(100,ChatScrollAnchor.restore(reading,true,true,100,600,192,true,false));
    }
}
