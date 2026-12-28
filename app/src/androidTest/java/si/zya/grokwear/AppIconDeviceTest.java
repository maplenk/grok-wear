package si.zya.grokwear;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.List;
import static org.junit.Assert.*;

/** Settings → App icon on a real launcher: one entry at a time, with the picked icon, and it opens the app. */
@RunWith(AndroidJUnit4.class)
public final class AppIconDeviceTest {
    private static Context app(){return InstrumentationRegistry.getInstrumentation().getTargetContext();}
    @After public void backToDefault(){AppIcon.set(app(),AppIcon.FACE);}
    @Test public void eachIconLeavesExactlyOneLauncherEntry(){
        assertEquals(AppIcon.FACE,AppIcon.current(app()));
        for(AppIcon icon:new AppIcon[]{AppIcon.BUBBLE,AppIcon.BUBBLE_WHITE,AppIcon.FACE}){
            AppIcon.set(app(),icon);assertEquals(icon,AppIcon.current(app()));
            Intent launcher=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(app().getPackageName());
            List<ResolveInfo> entries=app().getPackageManager().queryIntentActivities(launcher,0);
            assertEquals(1,entries.size());assertEquals("si.zya.grokwear."+icon.alias,entries.get(0).activityInfo.name);assertEquals(icon.icon,entries.get(0).getIconResource());
            assertEquals(HomeActivity.class.getName(),entries.get(0).activityInfo.targetActivity);
            // The Tile, notices and complication open this name whatever the icon.
            assertNotNull(app().getPackageManager().resolveActivity(new Intent().setComponent(new ComponentName(app(),HomeActivity.class)),0));
        }
    }
}
