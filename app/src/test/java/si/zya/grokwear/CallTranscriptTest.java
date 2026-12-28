package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class CallTranscriptTest {
    private static JSONObject turn(String speaker,String text,long at)throws Exception{return new JSONObject().put("id",speaker+at).put("speaker",speaker).put("text",text).put("atMs",at);}
    private static JSONObject record(JSONArray turns)throws Exception{return new JSONObject().put("callId","call").put("durationMs",102_000).put("turns",turns);}
    private static final JSONObject BOT;
    static{try{BOT=new JSONObject().put("id","travel").put("name","Travel Bot");}catch(Exception e){throw new RuntimeException(e);}}

    @Test public void theRecordsTurnsBecomeChatEntries()throws Exception{
        JSONObject last=CallTranscript.from(BOT,record(new JSONArray().put(turn("user","When is my flight?",1)).put(turn("assistant","  Thursday at nine.  ",2))));
        assertEquals("travel",last.getString("botId"));assertEquals("Travel Bot",last.getString("botName"));assertEquals(102_000,last.getLong("durationMs"));
        JSONArray turns=last.getJSONArray("turns");assertEquals(2,turns.length());
        assertEquals("user",turns.getJSONObject(0).getString("role"));assertEquals("When is my flight?",turns.getJSONObject(0).getString("text"));
        assertEquals("assistant",turns.getJSONObject(1).getString("role"));assertEquals("Thursday at nine.",turns.getJSONObject(1).getString("text"));
        assertEquals(2,turns.getJSONObject(1).getLong("atMs"));
        assertTrue(CallTranscript.hasWords(last));
    }
    @Test public void turnsWithNoWordsAreLeftOut()throws Exception{
        JSONObject last=CallTranscript.from(BOT,record(new JSONArray().put(turn("user","   ",1)).put(new JSONObject().put("speaker","assistant")).put("not a turn")));
        assertEquals(0,last.getJSONArray("turns").length());assertFalse(CallTranscript.hasWords(last));
        assertFalse(CallTranscript.hasWords(CallTranscript.from(BOT,new JSONObject())));
        assertFalse(CallTranscript.hasWords(null));
    }
    @Test public void aLongCallShowsItsEnd()throws Exception{
        JSONArray many=new JSONArray();for(int i=0;i<300;i++)many.put(turn(i%2==0?"user":"assistant","line "+i,i));
        JSONArray shown=CallTranscript.from(BOT,record(many)).getJSONArray("turns");
        assertEquals(CallTranscript.MAX_TURNS,shown.length());assertEquals("line 299",shown.getJSONObject(shown.length()-1).getString("text"));
    }
    @Test public void onlyTheBotThatWasCalledShowsIt()throws Exception{
        JSONObject last=CallTranscript.from(BOT,record(new JSONArray().put(turn("user","Hi",1))));
        assertSame(last,CallTranscript.forBot(last,"travel"));
        assertNull(CallTranscript.forBot(last,"main"));
        assertNull(CallTranscript.forBot(last,""));
        assertNull(CallTranscript.forBot(null,"travel"));
    }
}
