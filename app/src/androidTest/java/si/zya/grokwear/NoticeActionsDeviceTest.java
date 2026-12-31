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
        assertEquals(HomeActivity.class.getName(),info.targetActivity);
    }
    @Test public void onlyTheNoticeAliasCountsAsANotice(){
        assertTrue(ReplyAlertService.fromNotice(new Intent().setClassName(app(),ReplyAlertService.NOTICE_ACTIVITY)));
        // The launcher's and the assistant's entry points are exported: their extras can come from any app.
        assertFalse(ReplyAlertService.fromNotice(new Intent(app(),HomeActivity.class).putExtra(ReplyAlertService.TALK_BOT,true)));
        assertFalse(ReplyAlertService.fromNotice(new Intent().setClassName(app(),"si.zya.grokwear.AssistActivity")));
        assertFalse(ReplyAlertService.fromNotice(new Intent(ReplyAlertService.TALK_BOT)));
        assertFalse(ReplyAlertService.fromNotice(null));
    }
    @Test public void anotherAppsLaunchCannotAskForACallOrAChat(){
        // Everything exported, with every extra and action an app could send.
        for(String name:new String[]{"HomeActivity","MainActivity","IconBubble","IconBubbleWhite","AssistActivity"})
            for(String action:new String[]{Intent.ACTION_MAIN,Intent.ACTION_ASSIST,"android.intent.action.VOICE_ASSIST","complication:talk"}){
                Intent sent=new Intent(action).setClassName(app(),"si.zya.grokwear."+name).putExtra(GrokTileService.TALK,true)
                    .putExtra(ReplyAlertService.TALK_BOT,true).putExtra(ReplyAlertService.OPEN_BOT,"bot");
                assertFalse(name+" "+action,OwnLaunch.trusted(app(),sent));
                for(String guess:new String[]{"","0",OwnLaunch.token(app()).substring(1),"0".repeat(64)})
                    assertFalse(name+" "+action,OwnLaunch.trusted(app(),new Intent(sent).putExtra(OwnLaunch.TOKEN,guess)));
                assertFalse(OwnLaunch.trusted(app(),new Intent(sent).putExtra(OwnLaunch.TOKEN,true)));
            }
        assertFalse(OwnLaunch.trusted(app(),null));
    }
    /** Exported names in the manifest that open the app: a new one must be added to the test above. */
    @Test public void theExportedEntryPointsAreTheOnesTested()throws Exception{
        java.util.Set<String> open=new java.util.TreeSet<>();
        for(ActivityInfo a:app().getPackageManager().getPackageInfo(app().getPackageName(),PackageManager.GET_ACTIVITIES|PackageManager.MATCH_DISABLED_COMPONENTS).activities)
            if(a.exported&&a.name.startsWith("si.zya.grokwear."))open.add(a.name.substring(16));
        assertEquals(new java.util.TreeSet<>(java.util.Arrays.asList("HomeActivity","MainActivity","IconBubble","IconBubbleWhite","AssistActivity","ComplicationSetupActivity")),open);
    }
    @Test public void ourOwnLaunchesAreTrusted(){
        assertTrue(OwnLaunch.trusted(app(),new Intent(Intent.ACTION_ASSIST).setClassName(app(),ReplyAlertService.NOTICE_ACTIVITY)));
        assertTrue(OwnLaunch.trusted(app(),new Intent(app(),HomeActivity.class).putExtra(OwnLaunch.TOKEN,OwnLaunch.token(app()))));
        assertEquals(64,OwnLaunch.token(app()).length());assertEquals(OwnLaunch.token(app()),OwnLaunch.token(app()));
    }
    /** Talk and the pinned Bots on the Tile carry the token; the plain "All Bots" button doesn't need it. */
    @Test public void theTilesButtonsCarryTheToken()throws Exception{
        org.json.JSONObject bot=new org.json.JSONObject().put("id","a").put("name","A");
        org.json.JSONObject picked=new org.json.JSONObject().put("signedIn",true).put("primary",new org.json.JSONObject().put("id","m").put("name","Main")).put("pinned",new org.json.JSONArray().put(bot));
        androidx.wear.protolayout.DeviceParametersBuilders.DeviceParameters device=new androidx.wear.protolayout.DeviceParametersBuilders.DeviceParameters.Builder()
            .setScreenWidthDp(227).setScreenHeightDp(227).setScreenDensity(2f).setScreenShape(androidx.wear.protolayout.DeviceParametersBuilders.SCREEN_SHAPE_ROUND)
            .setDevicePlatform(androidx.wear.protolayout.DeviceParametersBuilders.DEVICE_PLATFORM_WEAR_OS).build();
        String token=OwnLaunch.token(app());
        assertEquals(2,sent(GrokTileService.layout(app(),device,picked)).split(token,-1).length-1);
        assertEquals(0,sent(GrokTileService.layout(app(),device,GrokTileService.pick(null))).split(token,-1).length-1);
    }
    /** What the watch receives for a Tile. */
    private static String sent(androidx.wear.protolayout.LayoutElementBuilders.LayoutElement layout){
        return new String(androidx.wear.protolayout.LayoutElementBuilders.Layout.fromLayoutElement(layout).toByteArray(),java.nio.charset.StandardCharsets.ISO_8859_1);
    }
}
