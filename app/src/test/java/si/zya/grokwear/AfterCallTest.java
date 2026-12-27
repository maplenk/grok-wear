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
    @Test public void allThreeButtonsIgnoreTapsFor700MsWithInjectedClock(){
        final long[] now={10_000L};
        AfterCall.TapGuard guard=new AfterCall.TapGuard(()->now[0]);
        assertFalse("never shown",guard.allowAction());
        assertFalse("never shown redial",guard.allowRedial(false));
        guard.markShown();
        assertFalse("at 0 ms action",guard.allowAction());
        assertFalse("at 0 ms redial",guard.allowRedial(false));
        now[0]=10_000L+AfterCall.TAP_GUARD_MS-1;
        assertFalse("at 699 ms action",guard.allowAction());
        assertFalse("at 699 ms redial",guard.allowRedial(false));
        now[0]=10_000L+AfterCall.TAP_GUARD_MS;
        assertTrue("at 700 ms Done/Chat allowed",guard.allowAction());
        assertTrue("at 700 ms Call again allowed when ready",guard.allowRedial(false));
        assertFalse("Call again still blocked while history is saving",guard.allowRedial(true));
        assertTrue("Done/Chat still allowed while history is saving",guard.allowAction());
        now[0]=9_999L;
        assertFalse("clock moved backwards",guard.allowAction());
        assertFalse("clock moved backwards redial",guard.allowRedial(false));
        now[0]=12_000L;
        assertTrue("accepted after guard and save finish",guard.allowRedial(false));
    }
    @Test public void reRenderingKeepsOriginalShownTimestamp(){
        final long[] now={50_000L};
        AfterCall.TapGuard guard=new AfterCall.TapGuard(()->now[0]);
        guard.markShownAt(50_000L);
        now[0]=50_500L;
        assertFalse("500 ms after first show",guard.allowAction());
        // Sync status update re-renders at 500 ms with the same shownAt: guard still ends at +700 ms.
        guard.markShownAt(50_000L);
        now[0]=50_700L;
        assertTrue("700 ms from original show",guard.allowAction());
        assertTrue("700 ms redial from original show",guard.allowRedial(false));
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
