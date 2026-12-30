package si.zya.grokwear;

import android.app.NotificationManager;
import android.content.Context;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** A reply that comes while its chat is open buzzes only if you leave before the chat has shown it. Emulator only. */
@RunWith(AndroidJUnit4.class)
public class OpenChatAlertDeviceTest {
    private static int bots;private final String bot="held-bot-"+(++bots);
    private static Context app(){return InstrumentationRegistry.getInstrumentation().getTargetContext();}
    @Before public void open(){
        if(android.os.Build.VERSION.SDK_INT>=33)InstrumentationRegistry.getInstrumentation().getUiAutomation().grantRuntimePermission(app().getPackageName(),android.Manifest.permission.POST_NOTIFICATIONS);
        MainActivity.openChat=bot;
    }
    @After public void clear(){MainActivity.openChat="";app().getSystemService(NotificationManager.class).cancelAll();}
    private void alert(long atMs)throws Exception{ReplyAlertService.show(app(),new JSONObject().put("bot",bot).put("name","Research Bot").put("text","All done"),atMs);}
    private void leave(){MainActivity.openChat="";ReplyAlertService.left(app(),bot);}
    private int buzzed(){SystemClock.sleep(400);int n=0;for(StatusBarNotification shown:app().getSystemService(NotificationManager.class).getActiveNotifications())if(("reply:"+bot).equals(shown.getTag()))n++;return n;}

    @Test public void leavingBeforeTheChatShowedItBuzzes()throws Exception{
        for(long at:new long[]{0,5000}){MainActivity.openChat=bot;alert(at);assertEquals("the chat is about to show it",0,buzzed());leave();assertEquals("at "+at,1,buzzed());
            app().getSystemService(NotificationManager.class).cancelAll();leave();assertEquals("once",0,buzzed());}
    }
    @Test public void whatTheChatShowedStaysQuiet()throws Exception{
        // Only an unread count told: a read of the chat begun since has it, one begun before may not.
        long before=SystemClock.elapsedRealtime()-1;alert(0);ReplyAlertService.current(bot,before);ReplyAlertService.current(bot,SystemClock.elapsedRealtime());leave();assertEquals(0,buzzed());
        MainActivity.openChat=bot;alert(0);ReplyAlertService.current(bot,before);leave();assertEquals(1,buzzed());app().getSystemService(NotificationManager.class).cancelAll();
        // Read on the phone meanwhile.
        for(long at:new long[]{0,6000}){MainActivity.openChat=bot;alert(at);ReplyAlertService.viewed(app(),new JSONObject().put("id",bot).put("hasUnread",false).put("lastViewedAt",at>0?at+1:System.currentTimeMillis()+1));leave();assertEquals("read elsewhere, at "+at,0,buzzed());}
        // That read was heard of first.
        MainActivity.openChat=bot;alert(5500);leave();assertEquals("read before it was told",0,buzzed());
        // Told by its entry: its time says whether it was on screen.
        MainActivity.openChat=bot;alert(System.currentTimeMillis()+90_000);ReplyAlertService.shown(bot,System.currentTimeMillis()+100_000);leave();assertEquals(0,buzzed());
    }
}
