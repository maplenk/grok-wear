package si.zya.grokwear;

import org.junit.Test;
import static org.junit.Assert.*;
import static si.zya.grokwear.RoundStage.*;

public final class RoundStageTest {
    private interface Check{void at(float side);}
    /** Every whole dp from the smallest to the largest round watch, not only the three tuned sizes. */
    private static void each(Check check){for(float side=192;side<=250;side++)check.at(side);}
    private static float gap(float ax,float ay,float ar,float bx,float by,float br){return (float)Math.hypot(ax-bx,ay-by)-ar-br;}
    private static void inside(String what,float side,float x,float y,float r){assertTrue(what+" inside at "+side,Math.hypot(x-side/2,y-side/2)+r<=side/2-2.5);}

    @Test public void touchTargetsStayInsideTheScreen(){each(s->{
        inside("chat, list",s,homeTopX(s),homeTopY(s),TOUCH/2);inside("call, settings",s,homeBottomX(s),homeBottomY(s),TOUCH/2);
        inside("mute, audio",s,callSideX(s),callSideY(s),TOUCH/2);inside("hang up",s,s/2,hangUpY(s),hangUp(s)/2);
        assertTrue(hangUp(s)>=TOUCH);});}
    @Test public void touchTargetsNeverOverlap(){each(s->{
        assertTrue(s-2*homeTopX(s)>=TOUCH);assertTrue("call and settings at "+s,s-2*homeBottomX(s)>=TOUCH+8);
        assertTrue(gap(homeTopX(s),homeTopY(s),TOUCH/2,homeBottomX(s),homeBottomY(s),TOUCH/2)>8);
        assertTrue("mute and hang up at "+s,gap(callSideX(s),callSideY(s),TOUCH/2,s/2,hangUpY(s),hangUp(s)/2)>=7);});}
    @Test public void theFaceClearsTheControlsAndText(){each(s->{
        float v=sideVisual(s)/2;
        assertTrue("home top at "+s,gap(s/2,homeFaceY(s),homeFace(s)/2,homeTopX(s),homeTopY(s),v)>=1);
        assertTrue("home name at "+s,homeNameY(s)-10-homeFaceY(s)-homeFace(s)/2>=-1);
        assertTrue("home name and controls at "+s,homeBottomY(s)-v-homeNameY(s)>=8);
        // The clips grow the face by up to 12%.
        float grown=callFace(s)/2*1.12f;
        assertTrue("call side at "+s,gap(s/2,callFaceY(s),grown,callSideX(s),callSideY(s),v)>=2);
        assertTrue("call name at "+s,callFaceY(s)-grown-callNameY(s)>=9);
        assertTrue("status at "+s,statusY(s)-8-callFaceY(s)-callFace(s)/2>=0&&hangUpY(s)-hangUp(s)/2-statusY(s)>=8);});}
    @Test public void ringsSitAroundTheFaceAndInsideTheScreen(){each(s->{
        assertTrue(innerRing(s)>callFace(s)*1.12f+8);assertTrue(outerRing(s)>innerRing(s)+24);
        assertTrue("ring inside at "+s,callFaceY(s)-outerRing(s)/2>=2);});}
    @Test public void theNewestArrowCoversNeitherTextNorHangUp(){each(s->{
        assertTrue("under the text at "+s,latestY(s)-LATEST/2>=captionBottom(s)+2);
        assertTrue("above hang up at "+s,latestY(s)+LATEST/2<=hangUpY(s)-hangUp(s)/2-2);
        assertTrue("between mute and audio at "+s,gap(s/2,latestY(s),LATEST/2,callSideX(s),callSideY(s),sideVisual(s)/2)>=2);
        // Its touch circle may meet Hang up's, but its whole drawn circle is its own.
        assertTrue(latestY(s)+LATEST/2<hangUpY(s)-hangUp(s)/2);});}
    @Test public void aLargeFontMovesTheCallNameOnlyAsFarAsTheCaptionsAllow(){each(s->{
        assertEquals(callNameY(s),callNameY(s,1),.01f);
        for(float scale:new float[]{1.15f,1.3f})assertTrue("header above the text at "+s,callNameY(s,scale)+captionFace(s)/2<=captionTop(s)+1);});}
    @Test public void captionsHaveRoomForThreeLines(){each(s->{
        assertTrue("height at "+s,captionBottom(s)-captionTop(s)>=3*captionSp(s)*1.2f);
        assertTrue("width at "+s,width(s,captionTop(s),captionBottom(s),6)>=s*.7f);});}
}
