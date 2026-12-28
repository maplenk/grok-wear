package si.zya.grokwear;

import org.junit.Test;
import static org.junit.Assert.*;

public class ScreenshotsTest {
    @Test public void everythingIsBlockedUntilAllowed(){for(String screen:new String[]{"launch","bots","ready","settings","listening","qr"})assertTrue(screen,Screenshots.blocked(false,screen));}
    @Test public void signInStaysBlockedWhenAllowed(){
        for(String screen:new String[]{"welcome","qr","expired","access_link"})assertTrue(screen,Screenshots.blocked(true,screen));
        for(String screen:new String[]{"bots","bot_list","ready","settings","listening","ended","account_error"})assertFalse(screen,Screenshots.blocked(true,screen));
    }
}
