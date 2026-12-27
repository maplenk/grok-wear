package si.zya.grokwear;

/**
 * The call's one status line, in Grok Bot for Android's words: "Calling…" while connecting and while reconnecting,
 * and nothing while the call is live and normal.
 */
final class CallStatus {
    private CallStatus(){}
    enum Line{NONE,CALLING,LOADING_CHAT,PAUSED,ENDING,TIME_LIMIT}
    static Line line(String phase,boolean loadingChat,boolean nearLimit){
        if(phase.equals("ending"))return Line.ENDING;
        if(phase.equals("connecting"))return loadingChat?Line.LOADING_CHAT:Line.CALLING;
        if(phase.equals("reconnecting"))return Line.CALLING;
        if(nearLimit)return Line.TIME_LIMIT;
        return phase.equals("paused")?Line.PAUSED:Line.NONE;
    }
    /** Under the face at its size, smaller, or else on the name's line. Captions have no room under the face. */
    enum Place{UNDER,UNDER_SMALL,NAME}
    static Place place(float width,float smallWidth,float room,boolean captions){
        if(captions)return Place.NAME;
        return width<=room?Place.UNDER:smallWidth<=room?Place.UNDER_SMALL:Place.NAME;
    }
}
