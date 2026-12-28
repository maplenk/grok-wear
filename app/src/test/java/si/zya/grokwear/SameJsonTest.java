package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

/** The Bot list's roster comparison: the same answer toString() gave, without serializing either roster. */
public final class SameJsonTest {
    private static JSONArray roster(String preview,int unread)throws Exception{
        return new JSONArray().put(new JSONObject().put("id","bot-1").put("name","Ava").put("unreadCount",unread).put("isRunning",false)
            .put("lastMessagePreview",preview).put("avatarDataUrl","data:image/webp;base64,AAAA").put("awaiting",new JSONArray().put("call")))
            .put(new JSONObject().put("id","bot-2").put("name","Max").put("lastActivityAt",1765000000000L));
    }
    @Test public void aRosterThatCameBackTheSameIsUnchanged()throws Exception{
        assertTrue(SameJson.same(roster("Hi",0),roster("Hi",0)));
        assertTrue("parsed again, as a saved roster is",SameJson.same(roster("Hi",0),new JSONArray(roster("Hi",0).toString())));
    }
    @Test public void anyDifferenceARowCouldShowIsAChange()throws Exception{
        assertFalse("a new preview",SameJson.same(roster("Hi",0),roster("Hello",0)));
        assertFalse("an unread count",SameJson.same(roster("Hi",0),roster("Hi",1)));
        JSONArray photo=roster("Hi",0);photo.getJSONObject(0).put("avatarDataUrl","data:image/webp;base64,AAAB");
        assertFalse("a new photo",SameJson.same(roster("Hi",0),photo));
        JSONArray added=roster("Hi",0);added.getJSONObject(1).put("title","Platform ops");
        assertFalse("a field that wasn't there",SameJson.same(roster("Hi",0),added));
        assertFalse("and one that went",SameJson.same(added,roster("Hi",0)));
        JSONArray nested=roster("Hi",0);nested.getJSONObject(0).getJSONArray("awaiting").put("approval");
        assertFalse("inside a nested list",SameJson.same(roster("Hi",0),nested));
        JSONArray swapped=new JSONArray().put(roster("Hi",0).get(1)).put(roster("Hi",0).get(0));
        assertFalse("the list's order",SameJson.same(roster("Hi",0),swapped));
        JSONArray fewer=roster("Hi",0);fewer.remove(1);
        assertFalse("a Bot gone",SameJson.same(roster("Hi",0),fewer));
    }
    @Test public void keyOrderAndNumberTypesDoNot()throws Exception{
        JSONObject a=new JSONObject().put("id","bot-1").put("unreadCount",3),b=new JSONObject().put("unreadCount",3L).put("id","bot-1");
        assertTrue(SameJson.same(a,b));
        assertTrue(SameJson.same(new JSONObject().put("n",3.0),new JSONObject().put("n",3)));
        assertFalse("a number isn't its text",SameJson.same(new JSONObject().put("n",3),new JSONObject().put("n","3")));
        assertFalse(SameJson.same(new JSONObject().put("n",JSONObject.NULL),new JSONObject().put("n",false)));
        assertTrue(SameJson.same(new JSONObject().put("n",JSONObject.NULL),new JSONObject().put("n",JSONObject.NULL)));
        assertFalse(SameJson.same(new JSONObject(),new JSONArray()));
    }
    @Test public void structuralCopyIsolatesNestedContainersAndPreservesNulls()throws Exception{
        JSONObject original=new JSONObject().put("bots",roster("Hi",2)).put("meta",new JSONObject().put("empty",JSONObject.NULL).put("count",7L));
        JSONObject cloned=SameJson.copy(original);
        assertTrue(SameJson.same(original,cloned));
        assertSame(JSONObject.NULL,cloned.getJSONObject("meta").get("empty"));
        cloned.getJSONArray("bots").getJSONObject(0).put("name","Mutated");
        cloned.getJSONArray("bots").getJSONObject(0).getJSONArray("awaiting").put("mutated");
        cloned.getJSONObject("meta").put("count",99L);
        assertEquals("Ava",original.getJSONArray("bots").getJSONObject(0).getString("name"));
        assertEquals(1,original.getJSONArray("bots").getJSONObject(0).getJSONArray("awaiting").length());
        assertEquals(7L,original.getJSONObject("meta").getLong("count"));
    }
}
