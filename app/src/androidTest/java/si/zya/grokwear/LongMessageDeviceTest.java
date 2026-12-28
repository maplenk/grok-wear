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

/** A message too long to keep whole, on a real encrypted vault. Synthetic text only. */
@RunWith(AndroidJUnit4.class)
public class LongMessageDeviceTest {
    private static final String CHATS=".test-long-message";
    private static Context app(){return InstrumentationRegistry.getInstrumentation().getTargetContext();}
    private static File file(){return new File(app().getNoBackupFilesDir(),"grokwear/grok-v1"+CHATS+".enc");}
    private static JSONObject binding(String bot)throws Exception{return new JSONObject().put("accountKey","synthetic-account").put("authGeneration","synthetic-generation").put("agentId",bot).put("sessionId","");}
    private static HistoryCoordinator chats(JSONArray entries){
        GrokVault vault=new GrokVault(app(),CHATS);
        HistoryCoordinator.Store store=new HistoryCoordinator.Store(){
            public JSONObject read()throws Exception{return vault.read();}
            public void write(JSONObject root)throws Exception{vault.write(root);}
        };
        return new HistoryCoordinator(store,(method,body,b)->new JSONObject().put("entries",entries).put("nextBeforeSeq",JSONObject.NULL),(b,selected)->{},System::currentTimeMillis);}
    private static JSONObject message(int i,String text)throws Exception{return new JSONObject().put("id","m"+i).put("kind","message").put("role",i%2==0?"user":"assistant").put("content",text).put("timestampMs",1000L+i);}
    private static String letters(int length){StringBuilder text=new StringBuilder();for(int i=0;i<length;i++)text.append((char)('a'+i%26));return text.toString();}
    /** The cache is keyed on the file's stamp, so a new one makes the next read come from the file. */
    private static void forgetCache(){assertTrue(file().setLastModified(file().lastModified()-5000));}
    @After public void forget()throws Exception{new GrokVault(app(),CHATS).write(new JSONObject());}

    /** Long messages are cut at 8,192 characters. Half an emoji has no UTF-8 form, so it can't be saved as it is. */
    @Test public void aMessageCutAtAnEmojiIsSaved()throws Exception {
        String kept=letters(8191);
        HistoryCoordinator chats=chats(new JSONArray().put(message(0,kept+"\uD83D\uDE00 and more")));
        JSONObject page=chats.page(binding("bot-0"),null,50);assertFalse(page.getBoolean("stale"));
        assertEquals(kept,page.getJSONArray("entries").getJSONObject(0).getString("text"));
        forgetCache();assertEquals(kept,chats.savedTail(binding("bot-0")).getJSONArray("entries").getJSONObject(0).getString("text"));
    }
}
