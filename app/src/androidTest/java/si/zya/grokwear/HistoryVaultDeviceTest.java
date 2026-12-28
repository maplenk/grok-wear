package si.zya.grokwear;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.RandomAccessFile;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Saved chats on a real encrypted vault: what a save costs, and what it must keep or refuse. Synthetic text only. */
@RunWith(AndroidJUnit4.class)
public class HistoryVaultDeviceTest {
    private static final String CHATS=".test-chats-93";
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

    /** Six Bots' chats of 50 long messages, which is as many pages as the store keeps. */
    @Test public void savingAChatIsTimed()throws Exception {
        JSONArray entries=new JSONArray();for(int i=0;i<50;i++)entries.put(message(i,letters(4000)));
        HistoryCoordinator chats=chats(entries);for(int bot=0;bot<6;bot++)chats.page(binding("bot-"+bot),null,50);
        int rounds=10;long start=System.nanoTime();for(int i=0;i<rounds;i++)chats.page(binding("bot-"+i%6),null,50);
        android.util.Log.i("GrokWearHistoryVault",String.format(java.util.Locale.ROOT,"page_ms=%.1f vault_bytes=%d",(System.nanoTime()-start)/1e6/rounds,file().length()));
        forgetCache();assertEquals(50,chats.savedTail(binding("bot-3")).getJSONArray("entries").length());
    }
    @Test public void aChangedFileIsRefused()throws Exception {
        new GrokVault(app(),CHATS).write(new JSONObject().put("kept","yes"));
        forgetCache();assertEquals("yes",new GrokVault(app(),CHATS).read().getString("kept"));
        try(RandomAccessFile raw=new RandomAccessFile(file(),"rw")){raw.seek(raw.length()-1);int last=raw.read();raw.seek(raw.length()-1);raw.write(last^1);}
        try{new GrokVault(app(),CHATS).read();fail("A changed file must not be read");}catch(GrokCore.Failure expected){}
    }
}
