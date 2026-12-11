package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ComplicationChoiceTest {
    /** A saved roster as BotAccount.cachedRoster() gives it. */
    private static JSONObject roster()throws Exception{
        JSONArray bots=new JSONArray().put(new JSONObject().put("id","main").put("name","TheBot"))
            .put(new JSONObject().put("id","travel").put("name","Travel Bot")).put(new JSONObject().put("id","nameless").put("name",""));
        return new JSONObject().put("present",true).put("bots",bots).put("preferences",new JSONObject().put("mainAgentId","main").put("pinnedAgentIds",new JSONArray()));
    }
    private static String id(JSONObject target){return target==null?null:target.optString("id");}

    @Test public void theMainBotIsTheDefault()throws Exception{
        assertEquals("main",id(ComplicationChoice.target(ComplicationChoice.MAIN,"travel",roster())));
        assertEquals("TheBot",ComplicationChoice.target(ComplicationChoice.MAIN,"",roster()).getString("name"));
        assertEquals("an unknown choice",  "main",id(ComplicationChoice.target("something","travel",roster())));
        assertEquals("no choice saved",    "main",id(ComplicationChoice.target(null,"travel",roster())));
    }
    @Test public void mostRecentFollowsTheLastCall()throws Exception{
        assertEquals("travel",id(ComplicationChoice.target(ComplicationChoice.RECENT,"travel",roster())));
        assertEquals("Travel Bot",ComplicationChoice.target(ComplicationChoice.RECENT,"travel",roster()).getString("name"));
        assertEquals("before any call","main",id(ComplicationChoice.target(ComplicationChoice.RECENT,"",roster())));
        assertEquals("a Bot that's gone","main",id(ComplicationChoice.target(ComplicationChoice.RECENT,"deleted",roster())));
    }
    @Test public void aChosenBotIsCalledWhileItIsInTheList()throws Exception{
        assertEquals("travel",id(ComplicationChoice.target(ComplicationChoice.BOT+"travel","",roster())));
        assertEquals("gone from the list","main",id(ComplicationChoice.target(ComplicationChoice.BOT+"deleted","",roster())));
        assertEquals("no name to show","main",id(ComplicationChoice.target(ComplicationChoice.BOT+"nameless","",roster())));
    }
    @Test public void signedOutThereIsNothingToCall()throws Exception{
        assertNull(ComplicationChoice.target(ComplicationChoice.BOT+"travel","travel",null));
        assertNull(ComplicationChoice.target(ComplicationChoice.RECENT,"travel",new JSONObject().put("present",false)));
    }
    @Test public void onlyKnownChoicesAreSaved(){
        assertTrue(ComplicationChoice.valid(ComplicationChoice.MAIN));
        assertTrue(ComplicationChoice.valid(ComplicationChoice.RECENT));
        assertTrue(ComplicationChoice.valid(ComplicationChoice.BOT+"travel"));
        assertFalse(ComplicationChoice.valid(ComplicationChoice.BOT));
        assertFalse(ComplicationChoice.valid(null));
        assertFalse(ComplicationChoice.valid("travel"));
        StringBuilder huge=new StringBuilder(ComplicationChoice.BOT);for(int i=0;i<513;i++)huge.append('x');
        assertFalse(ComplicationChoice.valid(huge.toString()));
        assertEquals("complication_bot_12",ComplicationChoice.key(12));
    }
}
