package si.zya.grokwear;

import org.junit.Test;
import static org.junit.Assert.*;

public class AfterCallTest {
    @Test public void onlyACallThatWentLiveEndsOnTheSummary(){
        assertTrue(AfterCall.shows(true,42_000));
        assertFalse("cancelled while connecting",AfterCall.shows(true,0));
        assertFalse("not coming from a call",AfterCall.shows(false,42_000));
    }
    @Test public void theSummaryStaysForTwoMinutes(){
        long ended=1_000_000;
        assertTrue(AfterCall.fresh(ended,ended));
        assertTrue(AfterCall.fresh(ended,ended+AfterCall.FRESH_MS-1));
        assertFalse(AfterCall.fresh(ended,ended+AfterCall.FRESH_MS));
        assertFalse("no call ended yet",AfterCall.fresh(0,ended));
        assertFalse("clock before the end, as after a reboot",AfterCall.fresh(ended,ended-1));
    }
    @Test public void eachSaveStateHasItsLine(){
        assertEquals(R.string.after_call_saving,AfterCall.syncLine("Saving shared history"));
        assertEquals(R.string.after_call_saving,AfterCall.syncLine("pending"));
        assertEquals(R.string.after_call_saved,AfterCall.syncLine("synced"));
        assertEquals(R.string.after_call_later,AfterCall.syncLine("uncertain"));
        assertEquals(R.string.after_call_not_saved,AfterCall.syncLine("rejected"));
        // Call-setup states and unknown values say nothing rather than show an internal word.
        assertEquals(0,AfterCall.syncLine("Connected"));
        assertEquals(0,AfterCall.syncLine(""));
        assertEquals(0,AfterCall.syncLine(null));
    }
}
