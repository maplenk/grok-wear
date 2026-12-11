package si.zya.grokwear;

/**
 * Where the full-screen call face and its controls sit on a round screen, in dp from the screen's top left.
 * The face takes the middle; mute and hang up ride the lower curve, leaving the bottom edge for the status.
 */
final class FaceStage {
    /** Largest body radius as a share of the screen's radius, and the face's centre as a share of its height. */
    static final float BODY=.54f,CENTER_Y=.42f;
    /**
     * Headroom for the clips: Idle_B grows the body 7%, Done_A squashes it 9.5% wider at the base, and Blocked_A
     * hops sideways. The face is sized so even then it stays GAP clear of the controls.
     */
    static final float GROWN=1.12f,GAP=2;
    /** Round controls, how far round from the bottom they sit, and their gap to the bezel. */
    static final float BUTTON=46,ANGLE=58,EDGE=5;
    /** The outlines fill 92 of the 100-unit artwork, so the view's fill is a little larger than the body. */
    static final float ART=.92f;
    private FaceStage(){}
    static float faceCenterY(float radius){return 2*radius*CENTER_Y;}
    /** BODY of the screen, or less where the controls would otherwise meet the face at its largest (small watches). */
    static float faceRadius(float radius){
        float[] b=button(radius,false);float reach=(float)Math.hypot(b[0]-radius,b[1]-faceCenterY(radius));
        return Math.min(radius*BODY,(reach-BUTTON/2-GAP)/GROWN);
    }
    /** The share of a view as wide as the screen that the artwork fills. */
    static float fill(float radius){return faceRadius(radius)/radius/ART;}
    /** Centre of the left (mute) or right (hang up) control. */
    static float[] button(float radius,boolean right){
        double a=Math.toRadians(ANGLE);float d=radius-BUTTON/2-EDGE;
        return new float[]{radius+(right?1:-1)*(float)(d*Math.sin(a)),radius+(float)(d*Math.cos(a))};
    }
    /** Arc length free for the curved status between the two controls, at the text's radius. */
    static float labelRoom(float radius,float textRadius){
        float d=radius-BUTTON/2-EDGE,r=BUTTON/2;
        double reach=Math.acos(Math.max(-1,Math.min(1,(textRadius*textRadius+d*d-r*r)/(2*textRadius*d))));
        return (float)(2*(Math.toRadians(ANGLE)-reach)*textRadius);
    }
}
