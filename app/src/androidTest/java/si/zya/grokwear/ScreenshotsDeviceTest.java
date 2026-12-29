package si.zya.grokwear;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** What a real screenshot shows with Settings → Screenshots off and on. No sign-in, so there is no account to show. */
@RunWith(AndroidJUnit4.class)
public class ScreenshotsDeviceTest {
    private final Instrumentation test=InstrumentationRegistry.getInstrumentation();
    private final Context app=test.getTargetContext();
    private MainActivity activity;
    @Before public void open()throws Exception {
        Screenshots.allow(app,false);
        activity=(MainActivity)test.startActivitySync(new Intent(app,HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        // The saved sign-in is read first; with none, the sign-in screen follows.
        for(int i=0;i<50&&!"welcome".equals(screen().get(activity));i++)Thread.sleep(100);
        assertEquals("welcome",screen().get(activity));
    }
    @After public void close(){test.runOnMainSync(()->activity.finish());Screenshots.allow(app,false);}
    private static Field screen()throws Exception{Field field=MainActivity.class.getDeclaredField("screen");field.setAccessible(true);return field;}
    private boolean seen(String name)throws Exception {
        Field screen=screen();Method render=MainActivity.class.getDeclaredMethod("render");render.setAccessible(true);
        test.runOnMainSync(()->{try{screen.set(activity,name);render.invoke(activity);}catch(Exception failure){throw new AssertionError(failure);}});
        test.waitForIdleSync();Thread.sleep(600);
        Bitmap shot=test.getUiAutomation().takeScreenshot();if(shot==null)return false;
        Bitmap pixels=shot.copy(Bitmap.Config.ARGB_8888,false);
        for(int y=pixels.getHeight()/5;y<pixels.getHeight();y+=2)for(int x=0;x<pixels.getWidth();x+=2)if((pixels.getPixel(x,y)&0x00ffffff)>0x202020)return true;
        return false;
    }
    @Test public void screenshotsAreBlockedUntilAllowedAndSignInAlwaysIs()throws Exception {
        assertFalse("Settings, not allowed",seen("settings"));
        Screenshots.allow(app,true);
        assertTrue("Settings, allowed",seen("settings"));
        assertFalse("sign-in, allowed",seen("welcome"));
        assertFalse("expired sign-in, allowed",seen("expired"));
        assertTrue("back in Settings",seen("settings"));
        Screenshots.allow(app,false);
        assertFalse("Settings, not allowed again",seen("settings"));
    }
}
