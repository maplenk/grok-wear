package si.zya.grokwear;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/**
 * Talk on a reply notice starts a call, so its extras must only be trusted from Grok Wear's own notices:
 * those open NoticeActivity, which other apps can't start. Emulator only; nothing is posted or called.
 */
@RunWith(AndroidJUnit4.class)
public class NoticeActionsDeviceTest {
    private static Context app(){return InstrumentationRegistry.getInstrumentation().getTargetContext();}

    @Test public void theNoticeAliasIsNotExportedAndOpensMainActivity()throws Exception{
        ActivityInfo info=app().getPackageManager().getActivityInfo(new ComponentName(app(),ReplyAlertService.NOTICE_ACTIVITY),PackageManager.MATCH_DISABLED_COMPONENTS);
        assertFalse("Another app could start a call through the notice alias",info.exported);
        assertEquals(MainActivity.class.getName(),info.targetActivity);
    }
    @Test public void onlyTheNoticeAliasCountsAsANotice(){
        assertTrue(ReplyAlertService.fromNotice(new Intent().setClassName(app(),ReplyAlertService.NOTICE_ACTIVITY)));
        // The launcher's and the assistant's entry points are exported: their extras can come from any app.
        assertFalse(ReplyAlertService.fromNotice(new Intent(app(),MainActivity.class).putExtra(ReplyAlertService.TALK_BOT,true)));
        assertFalse(ReplyAlertService.fromNotice(new Intent().setClassName(app(),"si.zya.grokwear.AssistActivity")));
        assertFalse(ReplyAlertService.fromNotice(new Intent(ReplyAlertService.TALK_BOT)));
        assertFalse(ReplyAlertService.fromNotice(null));
    }
}
