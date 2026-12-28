package si.zya.grokwear;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** A Bot list rebuilt for one row's change must not set every settled face moving again. Emulator only. */
@RunWith(AndroidJUnit4.class)
public class FaceRestDeviceTest {
    private static final double SETTLED=BotAvatarView.IDLE_MOTION_MS/1000.0+1;
    private static BotAvatarView face(){return new BotAvatarView(InstrumentationRegistry.getInstrumentation().getTargetContext());}
    private static void onMain(Runnable check){InstrumentationRegistry.getInstrumentation().runOnMainSync(check);}

    @Test public void aRebuiltFaceStaysSettledAndANewOneMoves(){onMain(()->{
        BotAvatarView before=face();before.continueIdle(SETTLED);before.state("ready",0,0);before.running(true);
        BotAvatarView after=face();after.continueIdle(before.idleSeconds());after.state("ready",0,0);after.running(true);
        assertTrue("still at rest after the rebuild",after.idleSeconds()>=SETTLED);
        BotAvatarView added=face();added.state("ready",0,0);added.running(true);
        assertTrue("a Bot new to the list still blinks",added.idleSeconds()<SETTLED/2);
    });}
    @Test public void comingBackToTheAppAndANewStateStartOver(){onMain(()->{
        BotAvatarView face=face();face.continueIdle(SETTLED);face.running(true);face.running(false);
        assertTrue(face.idleSeconds()>=SETTLED);
        face.greet();face.running(true);assertTrue(face.idleSeconds()<SETTLED/2);
        face.state("thinking",0,0);assertEquals("not idle, so nothing to carry over",-1,face.idleSeconds(),0);
        BotAvatarView next=face();next.continueIdle(face.idleSeconds());next.running(true);assertTrue(next.idleSeconds()<SETTLED/2);
    });}
    @Test public void theDesignsAreReadOnceAndAgreeWithTheScreensColours()throws Exception{
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        long started=System.nanoTime();java.util.Map<String,Integer> colors=BotAvatarView.themeColors(context);
        android.util.Log.i("FaceRestTest","first designs read "+(System.nanoTime()-started)/1000+" us");
        Integer blue=colors.get("blue");assertNotNull(blue);assertEquals(0xff000000,blue&0xff000000);
        assertSame(colors,BotAvatarView.themeColors(context));
    }
}
