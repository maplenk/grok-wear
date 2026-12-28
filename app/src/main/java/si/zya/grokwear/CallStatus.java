package si.zya.grokwear;

/**
 * The call's one status line: "Calling…" until it connects, "Reconnecting…" after a drop, and nothing while the call is
 * live and normal.
 */
final class CallStatus {
    private CallStatus(){}
    enum Line{NONE,CALLING,RECONNECTING,LOADING_CHAT,PAUSED,ENDING}
    static Line line(String phase,boolean loadingChat){
        if(phase.equals("ending"))return Line.ENDING;
        if(phase.equals("connecting"))return loadingChat?Line.LOADING_CHAT:Line.CALLING;
        if(phase.equals("reconnecting"))return Line.RECONNECTING;
        return phase.equals("paused")?Line.PAUSED:Line.NONE;
    }
    static final long QUIET_MS=10*60_000,STILL_PLAYING_MS=2*QUIET_MS,GOODBYE_MS=2*60_000;
    /**
     * Calls have no time limit, as in Grok Bot. One that was left open and forgotten ends by itself, to spare the
     * battery and the Bot's usage: nobody heard for ten minutes. An answer still playing gets twice that, and a
     * goodbye that never finishes two minutes.
     */
    static boolean forgotten(long quietMs,boolean playing,boolean ending){return quietMs>=(ending?GOODBYE_MS:playing?STILL_PLAYING_MS:QUIET_MS);}
    /** Under the face at its size, smaller, or else on the name's line. Captions have no room under the face. */
    enum Place{UNDER,UNDER_SMALL,NAME}
    static Place place(float width,float smallWidth,float room,boolean captions){
        if(captions)return Place.NAME;
        return width<=room?Place.UNDER:smallWidth<=room?Place.UNDER_SMALL:Place.NAME;
    }
}
