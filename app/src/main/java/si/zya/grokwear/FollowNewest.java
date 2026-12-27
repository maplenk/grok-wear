package si.zya.grokwear;

/** Captions follow new words only while the reader is at the bottom. */
final class FollowNewest {
    private FollowNewest(){}
    /** The furthest a page of this height scrolls in this viewport. */
    static int bottom(int content,int viewport){return Math.max(0,content-viewport);}
    static boolean atBottom(int scroll,int content,int viewport,int slack){return bottom(content,viewport)-scroll<=slack;}
}
