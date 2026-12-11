package si.zya.grokwear;

import org.junit.Test;
import static org.junit.Assert.*;

public class WatchSoundTest {
    @Test public void silentRepliesAlwaysWins(){
        assertTrue(NativeAudio.repliesSilent(true,false,false));
        assertTrue(NativeAudio.repliesSilent(true,true,false));
        assertTrue(NativeAudio.repliesSilent(true,false,true));
    }
    @Test public void matchingFollowsTheWatchsSound(){
        assertTrue(NativeAudio.repliesSilent(false,true,true));
        assertFalse(NativeAudio.repliesSilent(false,true,false));
    }
    @Test public void aWatchOnVibrateAloneDoesNotSilenceTheBot(){
        // Off by default: vibrate doesn't silence media anywhere else.
        assertFalse(NativeAudio.repliesSilent(false,false,true));
        assertFalse(NativeAudio.repliesSilent(false,false,false));
    }
}
