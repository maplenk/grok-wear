package si.zya.grokwear;

/**
 * The after-call screen's rules, like the official watch app's call summary: shown when a call that went live ends,
 * kept while it's fresh, and naming where the call's transcript is in reaching the Bot's chat.
 */
final class AfterCall {
    private AfterCall(){}
    /** After this long, coming back to the app opens the Bot page instead of an old summary. */
    static final long FRESH_MS=120_000;

    /** A call that went live ends on the summary; one that never connected goes back to the Bot page. */
    static boolean shows(boolean wasCall,long elapsedMs){return wasCall&&elapsedMs>0;}

    static boolean fresh(long endedAtElapsed,long nowElapsed){return endedAtElapsed>0&&nowElapsed>=endedAtElapsed&&nowElapsed-endedAtElapsed<FRESH_MS;}

    /**
     * The line about the call's transcript for VoiceService's sync status, or 0 when there is nothing to say. Pending
     * means it's stored on the watch and uploading; uncertain means it stays on the watch until a later call sends it.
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
