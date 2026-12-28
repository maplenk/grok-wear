package si.zya.grokwear;

/**
 * Settings → Captions in calls. It was "Big face in calls", so the saved choice keeps its key with the meaning turned
 * round: whoever chose the big face gets the face only. Captions are automatic when nothing was chosen.
 */
final class CaptionSetting {
    private CaptionSetting(){}
    static final String KEY="big_face_calls";
    static boolean captions(Boolean savedBigFace){return savedBigFace==null||!savedBigFace;}
    static boolean toSave(boolean captions){return !captions;}
}
