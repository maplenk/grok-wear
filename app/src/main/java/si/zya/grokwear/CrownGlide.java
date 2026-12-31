package si.zya.grokwear;

/**
 * Where a crown glide is after a frame. The page closes the same share of the distance left in every equal stretch
 * of time, so a turn that lands mid-glide only moves the target: the page keeps its pace instead of restarting.
 * A crown that reports small turns many times a second (Pixel Watch) then scrolls smoothly, and a detented one
 * still eases into each step.
 */
final class CrownGlide {
    private CrownGlide(){}
    /** About 96% of the way after 150 ms, as long as the old fixed glide took. */
    static final float TIME_CONSTANT_MS=46f;
    /** A late frame counts as this long at most, so a stall never throws the page past where a frame would. */
    static final long MAX_FRAME_NANOS=100_000_000L;
    /** One frame at 60 Hz: the first frame of a glide moves by this much, never by nothing. */
    static final long FIRST_FRAME_NANOS=16_666_667L;

    static float step(float at,float target,long frameNanos){
        long dt=Math.max(0,Math.min(MAX_FRAME_NANOS,frameNanos));
        float left=target-at;
        float next=at+left*(float)(1-Math.exp(-dt/1e6/TIME_CONSTANT_MS));
        return settled(next,target)?target:next;
    }
    /** Within half a pixel: the page is where it is going. */
    static boolean settled(float at,float target){return Math.abs(target-at)<.5f;}
}
