package si.zya.grokwear;

import org.junit.Test;
import static org.junit.Assert.*;

public class EdgeScaleTest {
    @Test public void clickableRowsNeverShrinkBelow48Dp(){
        for(float h:new float[]{48,52,56,62,72,96}){
            float edge=EdgeScale.touchSafeScale(EdgeScale.MIN,h,EdgeScale.MIN_TOUCH_DP);
            assertTrue("height "+h+" scaled to "+h*edge,h*edge>=EdgeScale.MIN_TOUCH_DP-1e-4f);
            assertTrue("scale <= 1",edge<=1f);
        }
        // A 52 dp row would shrink to 42.64 dp at MIN; touchSafeScale holds it at 48/52.
        assertEquals(48f/52f,EdgeScale.touchSafeScale(EdgeScale.MIN,52f,48f),1e-5f);
        // A 48 dp row never shrinks at all vertically.
        assertEquals(1f,EdgeScale.touchSafeScale(EdgeScale.MIN,48f,48f),1e-5f);
        // A tall 80 dp card can shrink all the way to MIN (65.6 dp >= 48 dp).
        assertEquals(EdgeScale.MIN,EdgeScale.touchSafeScale(EdgeScale.MIN,80f,48f),1e-5f);
        // In the middle of the screen (rawScale 1.0), every height stays 1.0.
        assertEquals(1f,EdgeScale.touchSafeScale(1f,52f,48f),1e-5f);
    }
}
