package si.zya.grokwear;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/**
 * #51 on real encrypted vaults: the Bot list, with its photos, has its own vault, so the small writes a watch makes
 * all day (a draft, a selection, a cleared badge) stay a few KB. Synthetic Bots only; nothing goes over the network.
 */
@RunWith(AndroidJUnit4.class)
public class RosterVaultDeviceTest {
    private static final String ACCOUNT=".test-account-51",LIST=".test-roster-51";
    private static Context app(){return InstrumentationRegistry.getInstrumentation().getTargetContext();}
    private static File file(String suffix){return new File(app().getNoBackupFilesDir(),"grokwear/grok-v1"+suffix+".enc");}

    /** 40 Bots, each with a 6 KB photo: a long list of custom photos, well within RosterStream.PHOTOS. */
    private static JSONObject bots()throws Exception {
        StringBuilder photo=new StringBuilder("data:image/webp;base64,");for(int i=0;i<6000;i++)photo.append((char)('A'+i%26));
        JSONArray rows=new JSONArray();
        for(int i=0;i<40;i++)rows.put(new JSONObject().put("id","bot-"+i).put("name","Bot "+i).put("avatarDataUrl",photo.toString()).put("hasUnread",true).put("unreadCount",2));
        return new JSONObject().put("agents",rows);
    }
    private static GrokCore core()throws Exception {
        JSONObject list=bots();
        GrokCore core=new GrokCore(new GrokVault(app(),ACCOUNT),new GrokVault(app(),LIST),(config,method,body)->list);
        core.linkBrowser(new JSONObject().put("gatewayUrl","https://box.cursorvm.com").put("gatewayToken","synthetic-token"),"synthetic-account","synthetic-generation");
        return core;
    }
    @After public void forget()throws Exception {
        GrokCore.Store account=new GrokVault(app(),ACCOUNT),list=new GrokVault(app(),LIST);
        account.write(new JSONObject());list.write(new JSONObject());
    }

    @Test public void photosStayOutOfTheAccountVault()throws Exception {
        GrokCore core=core();core.bots();core.select("bot-3");
        assertEquals(40,core.cachedRoster("synthetic-account","synthetic-generation").getJSONArray("bots").length());
        long account=file(ACCOUNT).length(),list=file(LIST).length();
        android.util.Log.i("GrokWearRosterVault","vault_bytes account="+account+" list="+list);
        // The selected Bot keeps its own photo; the other 39 are only in the list's vault.
        assertTrue("Account vault is "+account+" bytes",account<16_000);
        assertTrue("List vault is "+list+" bytes",list>200_000);
    }
    /** Each everyday step on its own, so the numbers can be compared with the single vault before #51. */
    @Test public void everydayStepsAreTimed()throws Exception {
        GrokCore core=core();core.bots();
        for(int warm=0;warm<3;warm++){core.select("bot-1");core.saveDraft("warm",true);core.view();}
        int rounds=20;
        long t0=System.nanoTime();for(int i=0;i<rounds;i++)core.view();
        long t1=System.nanoTime();for(int i=0;i<rounds;i++)core.select("bot-"+(2+i));
        long t2=System.nanoTime();for(int i=0;i<rounds;i++)core.saveDraft("draft "+i,true);
        long t3=System.nanoTime();for(int i=0;i<rounds;i++)core.clearUnread("bot-"+(2+i));
        long t4=System.nanoTime();for(int i=0;i<rounds;i++)core.cachedRoster("synthetic-account","synthetic-generation");
        long t5=System.nanoTime();
        android.util.Log.i("GrokWearRosterVault",String.format(java.util.Locale.ROOT,"ms_each read=%.2f select=%.1f draft=%.1f badge=%.1f roster=%.2f",
            (t1-t0)/1e6/rounds,(t2-t1)/1e6/rounds,(t3-t2)/1e6/rounds,(t4-t3)/1e6/rounds,(t5-t4)/1e6/rounds));
        assertEquals("bot-21",core.view().getJSONObject("bot").getString("id"));
        assertFalse(core.view().getJSONObject("bot").getBoolean("hasUnread"));
    }
}
