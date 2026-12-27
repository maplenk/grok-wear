package si.zya.grokwear;

/**
 * The after-call screen's rules, after the real Apple Watch app: shown when a call that went live ends, kept while
 * it's fresh, ignoring taps on Done, Chat and Call again for 700 ms after appearing so a double tap on Hang up can't
 * misfire, and naming where the call's transcript is in reaching the Bot's chat.
 */
final class AfterCall {
    private AfterCall(){}
    /** After this long, coming back to the app opens the Bot page instead of an old summary. */
    static final long FRESH_MS=120_000;
    /** Ignore taps on Done, Chat and Call again for 700 ms after the screen appears. */
    static final long TAP_GUARD_MS=700;

    /** Monotonic clock for testable timing guards. */
    interface Clock {long now();}

    /** Stateful tap guard for one after-call screen, driven by an injected clock. */
    static final class TapGuard {
        private final Clock clock;private long shownAt;
        TapGuard(Clock clock){this.clock=clock;}
        void markShown(){shownAt=clock.now();}
        void markShownAt(long atMs){shownAt=atMs;}
        long shownAt(){return shownAt;}
        boolean allowAction(){return canTap(shownAt,clock.now());}
        boolean allowRedial(boolean staging){return canRedial(shownAt,clock.now(),staging);}
    }

    /** A call that went live ends on the summary; one that never connected goes back to Home. */
    static boolean shows(boolean wasCall,long elapsedMs){return wasCall&&elapsedMs>0;}

    static boolean fresh(long endedAtElapsed,long nowElapsed){return endedAtElapsed>0&&nowElapsed>=endedAtElapsed&&nowElapsed-endedAtElapsed<FRESH_MS;}

    /** Done, Chat and Call again ignore taps for 700 ms after the screen appears. */
    static boolean canTap(long shownAtMs,long nowMs){
        return shownAtMs>0&&nowMs>=shownAtMs&&nowMs-shownAtMs>=TAP_GUARD_MS;
    }

    /** Call again accepts a tap only once the 700 ms guard has elapsed and history is no longer staging. */
    static boolean canRedial(long shownAtMs,long nowMs,boolean staging){
        return !staging&&canTap(shownAtMs,nowMs);
    }

    /**
     * The line about the call's transcript for VoiceService's sync status, or 0 when there is nothing to say. Pending
     * means it's stored on the watch and uploading; uncertain means it stays on the watch until a later call sends it.
     * Says "Saved to chat" only once sync is confirmed ("synced").
     */
    static int syncLine(String status){
        switch(status==null?"":status){
            case "Saving shared history":case "pending":return R.string.after_call_saving;
            case "synced":return R.string.after_call_saved;
            case "uncertain":return R.string.after_call_later;
            case "rejected":return R.string.after_call_not_saved;
            default:return 0;
        }
    }
}
