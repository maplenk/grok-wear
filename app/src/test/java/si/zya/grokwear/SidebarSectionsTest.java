package si.zya.grokwear;

import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class SidebarSectionsTest {
    static JSONObject section(String id,String name,String... ids)throws Exception{
        JSONObject s=new JSONObject().put("id",id).put("name",name);
        if(ids.length>0){JSONArray a=new JSONArray();for(String i:ids)a.put(i);s.put("agentIds",a);}
        return s;
    }
    static JSONObject settings(JSONObject... sections)throws Exception{
        JSONArray list=new JSONArray();for(JSONObject s:sections)list.put(s);
        return new JSONObject().put("settings",new JSONObject().put("mainAgentId","main")
            .put("pinnedAgents",new JSONObject().put("agentIds",new JSONArray().put("a")))
            .put("sidebarSections",new JSONObject().put("sections",list)));
    }

    @Test public void keepsSectionsInOrderWithTheOtherSection()throws Exception{
        JSONObject prefs=GrokCore.botPreferences(settings(section("s1","Work","a","b"),section(GrokCore.OTHER_SECTION,"Bots"),section("s2","Home","c")));
        JSONArray s=prefs.getJSONArray("sections");
        assertEquals(3,s.length());
        assertEquals("Work",s.getJSONObject(0).getString("name"));
        assertEquals(GrokCore.OTHER_SECTION,s.getJSONObject(1).getString("id"));
        assertEquals(0,s.getJSONObject(1).getJSONArray("agentIds").length());
        assertEquals("c",s.getJSONObject(2).getJSONArray("agentIds").getString(0));
        // Pins and the Primary Bot still parse alongside the sections.
        assertEquals("main",prefs.getString("mainAgentId"));
        assertEquals("a",prefs.getJSONArray("pinnedAgentIds").getString(0));
    }

    @Test public void skipsBadSectionsAloneAndDedupes()throws Exception{
        JSONObject bad=new JSONObject().put("name","No id").put("agentIds",new JSONArray().put("x"));
        JSONObject mixed=new JSONObject().put("id","s1").put("name","Mixed").put("agentIds",new JSONArray().put("a").put(7).put("").put("a").put("b"));
        JSONObject prefs=GrokCore.botPreferences(settings(bad,section("empty","Empty"),mixed,section("s1","Duplicate id","z")));
        JSONArray s=prefs.getJSONArray("sections");
        assertEquals(1,s.length());
        JSONArray ids=s.getJSONObject(0).getJSONArray("agentIds");
        assertEquals(2,ids.length());assertEquals("a",ids.getString(0));assertEquals("b",ids.getString(1));
        assertEquals("main",prefs.getString("mainAgentId"));
    }

    @Test public void noSectionsLeavesPreferencesAsBefore()throws Exception{
        JSONObject prefs=GrokCore.botPreferences(new JSONObject().put("settings",new JSONObject().put("mainAgentId","main")));
        assertFalse(prefs.has("sections"));
        assertFalse(GrokCore.botPreferences(new JSONObject().put("settings",new JSONObject().put("sidebarSections","oops"))).has("sections"));
    }

    @Test public void capsLongNames()throws Exception{
        StringBuilder longName=new StringBuilder();for(int i=0;i<200;i++)longName.append('n');
        JSONObject prefs=GrokCore.botPreferences(settings(section("s1",longName.toString(),"a")));
        assertEquals(80,prefs.getJSONArray("sections").getJSONObject(0).getString("name").length());
    }

    static java.util.List<JSONObject> bots(String... ids)throws Exception{java.util.ArrayList<JSONObject> list=new java.util.ArrayList<>();for(String id:ids)list.add(new JSONObject().put("id",id).put("name","Bot "+id));return list;}
    static String names(java.util.List<GrokCore.SectionGroup> groups){StringBuilder out=new StringBuilder();
        for(GrokCore.SectionGroup g:groups){out.append(g.name).append(':');for(JSONObject b:g.bots)out.append(b.optString("id"));out.append(' ');}return out.toString().trim();}
    static JSONArray sections(JSONObject... list){JSONArray a=new JSONArray();for(JSONObject s:list)a.put(s);return a;}

    @Test public void groupsFollowTheSidebarWithTheRestWhereTheOtherSectionSits()throws Exception{
        JSONArray s=sections(section("s1","Work","c","a"),section(GrokCore.OTHER_SECTION,"Bots"),section("s2","Home","e"));
        assertEquals("Work:ca Bots:bd Home:e",names(GrokCore.sectionGroups(s,bots("a","b","c","d","e"),java.util.Set.of())));
    }
    @Test public void primaryAndPinnedBotsAreNotRepeatedAndEachBotShowsOnce()throws Exception{
        JSONArray s=sections(section("s1","Work","main","a","b"),section("s2","Also work","b","c"));
        // b is in two sections: it shows under the first. Without an other section, the rest go last.
        assertEquals("Work:b Also work:c Other Bots:d",names(GrokCore.sectionGroups(s,bots("main","a","b","c","d"),java.util.Set.of("main","a"))));
    }
    @Test public void emptyGroupsAreLeftOut()throws Exception{
        JSONArray s=sections(section("s1","Pinned only","a"),section("s2","Home","b"),section(GrokCore.OTHER_SECTION,"Bots"));
        assertEquals("Home:b",names(GrokCore.sectionGroups(s,bots("a","b"),java.util.Set.of("a"))));
    }
    @Test public void sectionsThatNameNoListedBotLeaveTheListAsItWas()throws Exception{
        assertNull(GrokCore.sectionGroups(sections(section("s1","Old","gone")),bots("a"),java.util.Set.of()));
        assertNull(GrokCore.sectionGroups(new JSONArray(),bots("a"),java.util.Set.of()));
        assertNull(GrokCore.sectionGroups(null,bots("a"),java.util.Set.of()));
        assertNull(GrokCore.sectionGroups(sections(section("s1","Work","a")),bots(),java.util.Set.of()));
    }
    @Test public void eachGroupKeepsItsSectionIdForItsFold()throws Exception{
        JSONArray s=sections(section("s1","Work","a"));
        java.util.List<GrokCore.SectionGroup> groups=GrokCore.sectionGroups(s,bots("a","b"),java.util.Set.of());
        assertEquals("s1",groups.get(0).id);assertEquals(GrokCore.OTHER_SECTION,groups.get(1).id);
    }
    @Test public void hiddenBotsLeaveTheirGroupsInListOrder()throws Exception{
        JSONArray s=sections(section("s1","Work","a","b"),section("s2","Home","c","d"));
        GrokCore.Shelf shelf=GrokCore.shelve(GrokCore.sectionGroups(s,bots("a","b","c","d"),java.util.Set.of()),java.util.Set.of("d","a"));
        assertEquals("Work:b Home:c",names(shelf.listed));
        assertEquals("a",shelf.hidden.get(0).optString("id"));assertEquals("d",shelf.hidden.get(1).optString("id"));
        assertEquals("s2",shelf.listed.get(1).id);
    }
    @Test public void aGroupWithEveryBotHiddenGoesAway()throws Exception{
        JSONArray s=sections(section("s1","Work","a"),section("s2","Home","b"));
        GrokCore.Shelf shelf=GrokCore.shelve(GrokCore.sectionGroups(s,bots("a","b"),java.util.Set.of()),java.util.Set.of("a"));
        assertEquals("Home:b",names(shelf.listed));assertEquals(1,shelf.hidden.size());
    }
    @Test public void nothingHiddenLeavesTheGroupsAsTheyWere()throws Exception{
        java.util.List<GrokCore.SectionGroup> one=java.util.List.of(new GrokCore.SectionGroup(null,"bots",bots("a","b")));
        GrokCore.Shelf shelf=GrokCore.shelve(one,java.util.Set.of("gone"));
        assertEquals("null:ab",names(shelf.listed));assertTrue(shelf.hidden.isEmpty());
    }
    @Test public void aHiddenBotThatIsPinnedStaysOnlyInThePinnedGrid()throws Exception{
        // Pinned Bots never reach the groups, so a stale hide can't pull one into Hidden as well.
        JSONArray s=sections(section("s1","Work","a","b"));
        GrokCore.Shelf shelf=GrokCore.shelve(GrokCore.sectionGroups(s,bots("a","b"),java.util.Set.of("a")),java.util.Set.of("a"));
        assertEquals("Work:b",names(shelf.listed));assertTrue(shelf.hidden.isEmpty());
    }
    @Test public void hidingEveryBotLeavesOnlyTheHiddenGroup()throws Exception{
        JSONArray s=sections(section("s1","Work","a"),section(GrokCore.OTHER_SECTION,"Bots"));
        GrokCore.Shelf shelf=GrokCore.shelve(GrokCore.sectionGroups(s,bots("a","b"),java.util.Set.of()),java.util.Set.of("a","b"));
        assertTrue(shelf.listed.isEmpty());assertEquals(2,shelf.hidden.size());
    }
}
