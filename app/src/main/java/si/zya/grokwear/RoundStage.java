package si.zya.grokwear;

/**
 * Where the Home and call screens' parts sit on a round screen, in dp from its top left, after the Apple Watch app's
 * layout. Tuned at 192, 227 and 240 dp and interpolated between; RoundStageTest holds every size in between to the rules
 * (inside the circle, no overlaps, 48 dp touch targets). Right-hand x values are side minus the left ones.
 */
final class RoundStage {
    private static final float[] SIDES={192,227,240};
    /** Touch size of every round control. The drawn circle of a side control is smaller. */
    static final float TOUCH=48;
    private RoundStage(){}
    private static float at(float side,float a,float b,float c){
        if(side<=SIDES[0])return a*side/SIDES[0];
        if(side>=SIDES[2])return c*side/SIDES[2];
        return side<SIDES[1]?a+(b-a)*(side-SIDES[0])/(SIDES[1]-SIDES[0]):b+(c-b)*(side-SIDES[1])/(SIDES[2]-SIDES[1]);
    }
    /** Drawn diameter of a side control, inside its TOUCH circle. */
    static float sideVisual(float side){return Math.min(TOUCH,at(side,36,40,42));}
    static float nameSp(float side){return at(side,15,16.5f,17);}
    /** Centre of the time, and the baseline-to-top room it needs. */
    static float clockY(float side){return at(side,16,18,19);}

    // Home: chat and list on the upper curve, call and settings on the lower one, the Bot between them.
    static float homeTopX(float side){return at(side,48,53,55);}
    static float homeTopY(float side){return at(side,48,53,55);}
    static float homeBottomX(float side){return at(side,57,69.5f,72);}
    static float homeBottomY(float side){return at(side,152,180,191);}
    static float homeFaceY(float side){return at(side,79,94,100);}
    static float homeFace(float side){return at(side,72,92,98);}
    static float homeNameY(float side){return at(side,124.5f,150.5f,160.5f);}

    // Call: mute and audio on the lower curve, hang up at the bottom, the face and its rings above.
    static float callSideX(float side){return at(side,45,53,54);}
    static float callSideY(float side){return at(side,129,162,172);}
    static float hangUp(float side){return at(side,48,52,55);}
    static float hangUpY(float side){return at(side,160,193,205);}
    static float callNameY(float side){return at(side,33,39,41);}
    static float callFaceY(float side){return at(side,81,98,103);}
    static float callFace(float side){return at(side,66,86,92);}
    static float innerRing(float side){return at(side,116,144,152);}
    static float outerRing(float side){return at(side,152,184,196);}
    /** The one line under the face: "Calling…", "Reconnecting…", the time limit. */
    static float statusY(float side){return at(side,126,153,161);}

    /** A call's clock grows with the watch's font only this far, so the name under it keeps its place. */
    static final float CALL_CLOCK_MAX_SCALE=1.1f;
    /** The name's line in a call, moved down where a large font would take it into the clock. */
    static float callNameY(float side,float fontScale){return Math.max(callNameY(side),23+nameSp(side)*Math.max(1,fontScale)*.6f);}
    /** The captions' "newest" arrow: centred in the gap between the text and Hang up, so it covers neither. */
    static float latestY(float side){return (captionBottom(side)+hangUpY(side)-hangUp(side)/2)/2;}
    /** Drawn diameter of that arrow. */
    static final float LATEST=28;

    // Captions: the face shrinks beside the name and the text takes the middle.
    static float captionFace(float side){return at(side,24,28,30);}
    static float captionTop(float side){return at(side,48,57,61);}
    /** Below this the controls begin; no line of text may cross it. */
    static float captionBottom(float side){return callSideY(side)-TOUCH/2-3;}
    static float captionSp(float side){return at(side,14,14.5f,15);}
    /** Widest a block of text from top to bottom can be and stay inside the circle, less a margin each side. */
    static float width(float side,float top,float bottom,float margin){
        float r=side/2,reach=Math.max(Math.abs(top-r),Math.abs(bottom-r));
        return reach>=r?0:(float)(2*Math.sqrt(r*r-reach*reach))-2*margin;
    }
}
