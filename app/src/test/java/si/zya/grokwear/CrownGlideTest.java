package si.zya.grokwear;

import org.junit.Test;
import static org.junit.Assert.*;

/** A crown glide moves on every frame, never overshoots, and a new target mid-glide keeps its pace. */
public final class CrownGlideTest {
    private static final long FRAME=CrownGlide.FIRST_FRAME_NANOS;

    @Test public void firstFrameAlreadyMoves(){
        float at=CrownGlide.step(0,100,FRAME);
        assertTrue(at>20&&at<100);
    }
    @Test public void halfwayAfterTheTimeConstantTimesLnTwo(){
        long half=Math.round(CrownGlide.TIME_CONSTANT_MS*Math.log(2)*1e6);
        assertEquals(50,CrownGlide.step(0,100,half),.01f);
        assertEquals(-50,CrownGlide.step(0,-100,half),.01f);
    }
    @Test public void twoShortFramesEqualOneLongOne(){
        float split=CrownGlide.step(CrownGlide.step(0,300,FRAME),300,FRAME);
        assertEquals(CrownGlide.step(0,300,2*FRAME),split,.01f);
    }
    @Test public void neverOvershootsAndSettlesOnTheTarget(){
        float at=0;int frames=0;
        while(at!=240&&frames<100){float next=CrownGlide.step(at,240,FRAME);assertTrue(next>=at&&next<=240);at=next;frames++;}
        assertEquals(240,at,0);
        assertTrue("settles in about a third of a second",frames<=20);
    }
    @Test public void aNewTargetMidGlideKeepsMovingWithoutAPause(){
        float at=CrownGlide.step(0,100,FRAME);
        float before=at;at=CrownGlide.step(at,200,FRAME);
        assertTrue(at-before>before*.9f);
    }
    @Test public void aStalledFrameCountsAsAtMostTheCap(){
        assertEquals(CrownGlide.step(0,1000,CrownGlide.MAX_FRAME_NANOS),CrownGlide.step(0,1000,5_000_000_000L),0);
        assertEquals(10,CrownGlide.step(10,1000,-5),0);
    }
}
