package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.util.Set;
import static org.junit.Assert.*;

public class NeedsFaceTest {
    private static JSONObject bot(String id,String name)throws Exception{return new JSONObject().put("id",id).put("name",name);}
    private static JSONObject roster(JSONObject... bots)throws Exception{
        JSONArray list=new JSONArray();for(JSONObject b:bots)list.put(b);
        return new JSONObject().put("present",true).put("bots",list).put("preferences",new JSONObject().put("mainAgentId","main"));
    }
    private static NeedsFace.Shown of(JSONObject roster)throws Exception{return NeedsFace.of(roster,Set.of());}

    @Test public void signedOutHasNoBot()throws Exception{
        NeedsFace.Shown s=of(null);assertEquals(NeedsFace.State.SIGNED_OUT,s.state);assertNull(s.bot);
    }
    @Test public void nothingWaitingShowsTheMainBotAndUnreadDoesNotCount()throws Exception{
        NeedsFace.Shown s=of(roster(bot("r","Research Bot").put("hasUnread",true).put("unreadCount",4),bot("main","Main Bot")));
        assertEquals(NeedsFace.State.NONE,s.state);assertEquals("main",s.id());assertFalse(s.waiting());
    }
    @Test public void noRosterOrNoMainBotHasNoFace()throws Exception{
        assertNull(of(new JSONObject().put("present",false)).bot);
        assertNull(of(roster(bot("r","Research Bot"))).bot);
    }
    @Test public void oneWaiting()throws Exception{
        NeedsFace.Shown s=of(roster(bot("main","Main Bot"),bot("r","Research Bot").put("awaiting",true)));
        assertEquals(NeedsFace.State.ONE,s.state);assertEquals("r",s.id());assertEquals("Research Bot",s.name());
    }
    @Test public void severalShowTheMostRecentlyActive()throws Exception{
        NeedsFace.Shown s=of(roster(bot("main","Main Bot").put("awaiting",true),bot("r","Research Bot").put("awaiting",true).put("lastActivityAt",5),
            bot("t","Travel Bot").put("awaiting",true).put("lastActivityAt",9)));
        assertEquals(NeedsFace.State.MANY,s.state);assertEquals(3,s.count);assertEquals("t",s.id());
    }
    @Test public void hiddenBotsDoNotCountMutedOnesDo()throws Exception{
        JSONObject list=roster(bot("main","Main Bot"),bot("a","A").put("awaiting",true).put("hiddenFromSidebar",true),
            bot("h","H").put("awaiting",true),bot("m","M").put("awaiting",true).put("notifyOnUpdatesEnabled",false));
        NeedsFace.Shown s=NeedsFace.of(list,Set.of("h"));
        assertEquals(NeedsFace.State.ONE,s.state);assertEquals("m",s.id());
    }
    @Test public void signatureChangesOnlyWithWhatIsShown()throws Exception{
        JSONObject r=bot("r","Research Bot").put("awaiting",true);
        int before=NeedsFace.signature(of(roster(r)));
        assertEquals(before,NeedsFace.signature(of(roster(r.put("lastMessagePreview","secret").put("lastActivityAt",7).put("unreadCount",2)))));
        assertNotEquals(before,NeedsFace.signature(of(roster(r.put("name","Renamed")))));
        assertNotEquals(before,NeedsFace.signature(of(roster(r.put("awaiting",false)))));
    }
    @Test public void liveRowsChangeOnlyWhatTheyCarry()throws Exception{
        JSONObject saved=bot("r","Research Bot").put("avatarShape","cloud").put("lastMessagePreview","hello");
        assertFalse(NeedsFace.differs(saved,bot("r","Research Bot").put("isRunning",true)));
        JSONObject waiting=bot("r","Research Bot").put("awaiting",true).put("lastActivityAt",12);
        assertTrue(NeedsFace.differs(saved,waiting));NeedsFace.apply(saved,waiting);
        assertTrue(NeedsFace.waits(saved));assertEquals(12,saved.getLong("lastActivityAt"));assertEquals("cloud",saved.getString("avatarShape"));assertEquals("hello",saved.getString("lastMessagePreview"));
        JSONObject answered=new JSONObject().put("id","r");
        assertTrue(NeedsFace.differs(saved,answered));NeedsFace.apply(saved,answered);
        assertFalse(NeedsFace.waits(saved));assertEquals("Research Bot",saved.getString("name"));
        assertTrue(NeedsFace.differs(saved,bot("r","Research Bot").put("hiddenFromSidebar",true)));
    }
}
