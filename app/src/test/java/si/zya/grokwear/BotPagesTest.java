package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.util.List;
import java.util.Set;
import static org.junit.Assert.*;

public final class BotPagesTest {
    private static JSONObject bot(String id,String name)throws Exception{
        return new JSONObject().put("id",id).put("name",name);
    }
    private static JSONArray bots(String... ids)throws Exception{
        JSONArray a=new JSONArray();
        for(String id:ids)a.put(bot(id,"Bot "+id));
        return a;
    }
    private static String ids(List<JSONObject> list){
        StringBuilder out=new StringBuilder();
        for(int i=0;i<list.size();i++){if(i>0)out.append(',');out.append(list.get(i).optString("id"));}
        return out.toString();
    }

    // --- Page ordering & keeping page by Bot id ---

    @Test public void ordersMainFirstThenPinsThenNewestActivitySkippingHiddenAndSidebarHidden()throws Exception{
        JSONArray list=new JSONArray()
            .put(bot("a","Bot a").put("lastActivityAt",1000))
            .put(bot("b","Bot b").put("lastActivityAt",500))
            .put(bot("c","Bot c").put("lastActivityAt",9000))
            .put(bot("d","Bot d").put("lastActivityAt",200))
            .put(bot("e","Bot e").put("lastActivityAt",5000))
            .put(bot("f","Bot f"))
            .put(bot("g","Bot g").put("lastActivityAt",8000).put("hiddenFromSidebar",true))
            .put(bot("h","Bot h"));
        JSONObject prefs=new JSONObject()
            .put("mainAgentId","d")
            .put("pinnedAgentIds",new JSONArray().put("d").put("b").put("ghost"));
        List<JSONObject> pages=BotPages.order(list,prefs,Set.of("c"));
        // Main (d), pinned (b), then newest activity first (e=5000, a=1000), then no-timestamp in server order (f, h).
        // c (watch-hidden) and g (hiddenFromSidebar) are left out of pages.
        assertEquals("d,b,e,a,f,h",ids(pages));
    }

    @Test public void effectiveHiddenCombinesLocalAndAccountHiddenFromSidebar()throws Exception{
        JSONArray list=new JSONArray()
            .put(bot("a","Bot a"))
            .put(bot("b","Bot b").put("hiddenFromSidebar",true))
            .put(bot("c","Bot c").put("hiddenFromSidebar",false));
        Set<String> hidden=BotPages.effectiveHidden(list,Set.of("a"));
        assertTrue(hidden.contains("a"));
        assertTrue(hidden.contains("b"));
        assertFalse(hidden.contains("c"));
    }

    @Test public void ordersWithoutSectionsOrMain()throws Exception{
        JSONObject prefs=new JSONObject().put("pinnedAgentIds",new JSONArray().put("c"));
        List<JSONObject> pages=BotPages.order(bots("a","b","c","d"),prefs,Set.of("b"));
        assertEquals("c,a,d",ids(pages));
    }

    @Test public void fallsBackToHiddenBotsIfEveryBotIsHidden()throws Exception{
        List<JSONObject> pages=BotPages.order(bots("a","b"),new JSONObject(),Set.of("a","b"));
        assertEquals("a,b",ids(pages));
    }

    @Test public void keepsPageByBotIdAcrossReordersInsertionsAndRemovals()throws Exception{
        List<JSONObject> before=BotPages.order(bots("a","b","c"),new JSONObject(),Set.of());
        assertEquals(1,BotPages.resolveIndex(before,"b",0));

        // Bot b moves from index 1 to index 2 after a pin reorder.
        JSONObject prefs=new JSONObject().put("pinnedAgentIds",new JSONArray().put("c").put("a"));
        List<JSONObject> reordered=BotPages.order(bots("a","b","c"),prefs,Set.of());
        assertEquals("c,a,b",ids(reordered));
        assertEquals(2,BotPages.resolveIndex(reordered,"b",1));

        // Bot b is removed: clamps fallback index to valid bounds.
        List<JSONObject> smaller=BotPages.order(bots("c","a"),prefs,Set.of());
        assertEquals(1,BotPages.resolveIndex(smaller,"b",2));
        assertEquals(-1,BotPages.resolveIndex(List.of(),"b",0));
    }

    @Test public void statusPriorityMatchesAndroidRules()throws Exception{
        assertEquals(BotPages.Status.NONE,BotPages.status(bot("a","A")));
        assertEquals(BotPages.Status.UNREAD,BotPages.status(bot("a","A").put("hasUnread",true)));
        assertEquals(BotPages.Status.UNREAD,BotPages.status(bot("a","A").put("unreadCount",3)));
        assertEquals(BotPages.Status.WORKING,BotPages.status(bot("a","A").put("isRunning",true).put("unreadCount",3)));
        assertEquals(BotPages.Status.WORKING,BotPages.status(bot("a","A").put("isComposingMessage",true)));
        // Needs you takes precedence over working and unread.
        assertEquals(BotPages.Status.NEEDS_YOU,BotPages.status(bot("a","A").put("awaiting",true).put("isRunning",true).put("hasUnread",true)));
    }

    @Test public void glowColorUsesDarkThemeAndSpecialCases()throws Exception{
        assertEquals(0xffffffff,BotPages.glowColor(bot("a","A").put("avatarColor","black").put("avatarShape","blob"),false));
        assertEquals(0xff8fa8c8,BotPages.glowColor(bot("a","A").put("avatarColor","orange").put("avatarShape","snowflake"),false));
        assertEquals(0xffff6700,BotPages.glowColor(bot("a","A").put("avatarColor","orange").put("avatarShape","cloud"),false));
        assertEquals(0xffff6700,BotPages.glowColor(bot("preview-research","Research Bot"),true));
    }

    // --- Gesture safety: ONLY a clean tap on the settled Call button may start a call ---

    @Test public void cleanTapOnSettledCallButtonIsAllowedOnce(){
        BotPages.Gesture g=new BotPages.Gesture(16f,100f);
        g.onDown(60f,180f,"bot-1",false,0f);
        // Tiny sub-slop finger jitter stays a tap.
        assertEquals(BotPages.Gesture.MoveAction.STAY,g.onMove(64f,184f,3,0,454f));
        BotPages.Gesture.UpResult up=g.onUp(0f,3,0,454f,false,"bot-1");
        assertEquals(BotPages.Gesture.UpAction.TAP,up.action);
        assertTrue(g.canTriggerAction("bot-1",true,true,"bot-1"));
        // Consumed: cannot fire a second time for the same tap.
        assertFalse(g.canTriggerAction("bot-1",true,true,"bot-1"));
    }

    @Test public void verticalDragStartingOnCallButtonNeverStartsACall(){
        BotPages.Gesture g=new BotPages.Gesture(16f,100f);
        g.onDown(60f,180f,"bot-1",false,0f);
        assertEquals(BotPages.Gesture.MoveAction.LOCK_DRAG,g.onMove(62f,150f,3,0,454f));
        assertFalse(g.tapAllowed());
        assertEquals(BotPages.Gesture.MoveAction.UPDATE_DRAG,g.onMove(62f,20f,3,0,454f));
        BotPages.Gesture.UpResult up=g.onUp(-50f,3,0,454f,false,"bot-1");
        assertEquals(BotPages.Gesture.UpAction.SNAP,up.action);
        assertEquals(1,up.targetIndex);
        assertFalse(g.canTriggerAction("bot-1",true,true,"bot-1"));
    }

    @Test public void diagonalDragStartingOnCallButtonNeverStartsACallAndYields(){
        BotPages.Gesture g=new BotPages.Gesture(16f,100f);
        g.onDown(60f,180f,"bot-1",false,0f);
        // dx=20, dy=20 -> abs(dy) <= 1.5 * abs(dx), so diagonal drag yields instead of locking vertical.
        assertEquals(BotPages.Gesture.MoveAction.YIELD_HORIZONTAL,g.onMove(80f,200f,3,0,454f));
        assertFalse(g.tapAllowed());
        BotPages.Gesture.UpResult up=g.onUp(0f,3,0,454f,false,"bot-1");
        assertEquals(BotPages.Gesture.UpAction.NONE,up.action);
        assertFalse(g.canTriggerAction("bot-1",true,true,"bot-1"));
    }

    @Test public void horizontalSwipeOverLongNameBelongsToSystemDismissAndNeverPresses(){
        BotPages.Gesture g=new BotPages.Gesture(16f,100f);
        g.onDown(40f,150f,"bot-1",false,0f);
        assertEquals(BotPages.Gesture.MoveAction.YIELD_HORIZONTAL,g.onMove(90f,154f,3,0,454f));
        assertEquals(BotPages.Gesture.Mode.HORIZONTAL,g.mode());
        assertFalse(g.tapAllowed());
        assertEquals(BotPages.Gesture.UpAction.NONE,g.onUp(0f,3,0,454f,false,"bot-1").action);
        assertFalse(g.canTriggerAction("bot-1",true,true,"bot-1"));
    }

    @Test public void crownTurnDuringAPressCancelsTapAndNeverStartsACall(){
        BotPages.Gesture g=new BotPages.Gesture(16f,100f);
        g.onDown(60f,180f,"bot-1",false,0f);
        assertTrue(g.tapAllowed());
        BotPages.Gesture.CrownResult crown=g.onCrownStep(1,3,0);
        assertTrue(crown.moved);
        assertEquals(1,crown.targetIndex);
        assertFalse(g.tapAllowed());
        assertEquals(BotPages.Gesture.UpAction.NONE,g.onUp(0f,3,1,454f,false,"bot-2").action);
        assertFalse(g.canTriggerAction("bot-1",true,true,"bot-1"));
        assertFalse(g.canTriggerAction("bot-2",true,true,"bot-2"));
    }

    @Test public void touchDuringRunningSnapNeverStartsACallAndTakesOverDragFromCurrentOffset(){
        BotPages.Gesture g=new BotPages.Gesture(16f,100f);
        // Touch down while snap is mid-flight at -60 px.
        g.onDown(60f,180f,"bot-1",true,-60f);
        assertFalse(g.tapAllowed());
        // Lifting immediately without dragging snaps back/settles and never taps.
        BotPages.Gesture.UpResult lift=g.onUp(0f,3,0,454f,false,"bot-1");
        assertEquals(BotPages.Gesture.UpAction.SNAP,lift.action);
        assertFalse(g.canTriggerAction("bot-1",true,true,"bot-1"));

        // Touch down mid-snap and drag further up: continues smoothly from -60 px without jumping to 0.
        g.onDown(60f,180f,"bot-1",true,-60f);
        assertEquals(BotPages.Gesture.MoveAction.LOCK_DRAG,g.onMove(60f,150f,3,0,454f));
        assertEquals(-60f,g.offsetPx(),0.01f);
        assertEquals(BotPages.Gesture.MoveAction.UPDATE_DRAG,g.onMove(60f,70f,3,0,454f));
        assertEquals(-140f,g.offsetPx(),0.01f);
        BotPages.Gesture.UpResult dragUp=g.onUp(0f,3,0,454f,false,"bot-1");
        assertEquals(BotPages.Gesture.UpAction.SNAP,dragUp.action);
        assertEquals(1,dragUp.targetIndex);
        assertFalse(g.canTriggerAction("bot-1",true,true,"bot-1"));
    }

    @Test public void secondFingerDuringAPressNeverStartsACall(){
        BotPages.Gesture g=new BotPages.Gesture(16f,100f);
        g.onDown(60f,180f,"bot-1",false,0f);
        assertTrue(g.onPointerDown());
        assertFalse(g.tapAllowed());
        assertEquals(BotPages.Gesture.UpAction.NONE,g.onUp(0f,3,0,454f,false,"bot-1").action);
        assertFalse(g.canTriggerAction("bot-1",true,true,"bot-1"));
    }

    @Test public void cancelledTouchNeverStartsACallAndSnapsBackIfDragged(){
        BotPages.Gesture g=new BotPages.Gesture(16f,100f);
        g.onDown(60f,180f,"bot-1",false,0f);
        assertFalse(g.onCancel());
        assertFalse(g.tapAllowed());
        assertFalse(g.canTriggerAction("bot-1",true,true,"bot-1"));

        // Cancel mid-drag requests snap back.
        g.onDown(60f,180f,"bot-1",false,0f);
        g.onMove(60f,120f,3,0,454f);
        g.onMove(60f,80f,3,0,454f);
        assertTrue(g.onCancel());
        assertFalse(g.canTriggerAction("bot-1",true,true,"bot-1"));
    }

    @Test public void botListUpdateDuringAPressNeverStartsACall(){
        BotPages.Gesture g=new BotPages.Gesture(16f,100f);
        g.onDown(60f,180f,"bot-1",false,0f);
        assertTrue(g.onRosterUpdate());
        assertFalse(g.tapAllowed());
        assertEquals(BotPages.Gesture.UpAction.NONE,g.onUp(0f,3,0,454f,false,"bot-1").action);
        assertFalse(g.canTriggerAction("bot-1",true,true,"bot-1"));
    }

    @Test public void accessibleClickWorksWhenSettledAndIsBlockedWhileBusy(){
        BotPages.Gesture g=new BotPages.Gesture(16f,100f);
        assertTrue(g.canTriggerAction("bot-1",false,true,"bot-1"));
        assertFalse(g.canTriggerAction("bot-1",false,false,"bot-1"));
        assertFalse(g.canTriggerAction("bot-1",false,true,"bot-2"));
        g.onDown(60f,180f,"bot-1",false,0f);
        assertFalse(g.canTriggerAction("bot-1",false,true,"bot-1"));
    }

    @Test public void commitThresholdFlingAndEndResistance(){
        BotPages.Gesture g=new BotPages.Gesture(16f,200f);
        // 24% snaps back, 26% commits.
        assertEquals(1,g.settleTarget(-108f,0f,3,1,454f));
        assertEquals(2,g.settleTarget(-118f,0f,3,1,454f));
        assertEquals(0,g.settleTarget(118f,0f,3,1,454f));
        // Fling commits even below 25%; fling in opposite direction cancels commit.
        assertEquals(2,g.settleTarget(-40f,-300f,3,1,454f));
        assertEquals(1,g.settleTarget(-150f,300f,3,1,454f));
        // Ends clamp and apply soft resistance.
        assertEquals(0,g.settleTarget(200f,500f,3,0,454f));
        assertEquals(2,g.settleTarget(-200f,-500f,3,2,454f));
        float limit=454f*BotPages.END_MAX_FRACTION;
        float pulled=BotPages.resist(200f,limit);
        assertTrue(pulled>0&&pulled<limit);
        // Crown at ends reports atEnd with no page change.
        BotPages.Gesture.CrownResult topEnd=g.onCrownStep(-1,3,0);
        assertFalse(topEnd.moved);assertTrue(topEnd.atEnd);        assertEquals(0,topEnd.targetIndex);
        BotPages.Gesture.CrownResult botEnd=g.onCrownStep(1,3,2);
        assertFalse(botEnd.moved);assertTrue(botEnd.atEnd);assertEquals(2,botEnd.targetIndex);
    }

    // --- Amber "another Bot needs you" dot on the Bot list button ---

    @Test public void anotherBotNeedsYouHandlesNoneCurrentOtherHiddenAndPageChange()throws Exception{
        // None awaiting (plain unread and working do not count).
        JSONArray none=new JSONArray()
            .put(bot("a","Main").put("hasUnread",true).put("unreadCount",5))
            .put(bot("b","Research").put("isRunning",true).put("hasUnread",true));
        assertFalse(BotPages.anotherBotNeedsYou(none,"a",Set.of()));

        // Only the current Bot is awaiting -> dot stays off.
        JSONArray onlyCurrent=new JSONArray()
            .put(bot("a","Main").put("awaiting",true))
            .put(bot("b","Research").put("hasUnread",true));
        assertFalse(BotPages.anotherBotNeedsYou(onlyCurrent,"a",Set.of()));

        // Page change away from the awaiting Bot -> dot turns on!
        assertTrue(BotPages.anotherBotNeedsYou(onlyCurrent,"b",Set.of()));

        // Another visible Bot is awaiting -> dot turns on; paging onto it clears dot.
        JSONArray other=new JSONArray()
            .put(bot("a","Main"))
            .put(bot("b","Release").put("awaiting",true));
        assertTrue(BotPages.anotherBotNeedsYou(other,"a",Set.of()));
        assertFalse(BotPages.anotherBotNeedsYou(other,"b",Set.of()));

        // Hidden awaiting Bot (watch-hidden or hiddenFromSidebar) does NOT count.
        assertFalse(BotPages.anotherBotNeedsYou(other,"a",Set.of("b")));
        JSONArray sidebarHidden=new JSONArray()
            .put(bot("a","Main"))
            .put(bot("b","Release").put("awaiting",true).put("hiddenFromSidebar",true));
        assertFalse(BotPages.anotherBotNeedsYou(sidebarHidden,"a",Set.of()));
    }

    @Test public void sectionOfIdentifiesMainPinnedCustomAndDefaultBots()throws Exception{
        JSONObject prefs=new JSONObject()
            .put("mainAgentId","m")
            .put("pinnedAgentIds",new JSONArray().put("m").put("p"))
            .put("sections",new JSONArray()
                .put(new JSONObject().put("id","s1").put("name","Work").put("agentIds",new JSONArray().put("w"))));
        assertEquals(BotPages.SectionKind.MAIN,BotPages.sectionOf(bot("m","Main"),prefs).kind);
        assertEquals(BotPages.SectionKind.PINNED,BotPages.sectionOf(bot("p","Pin"),prefs).kind);
        BotPages.SectionInfo work=BotPages.sectionOf(bot("w","Worker"),prefs);
        assertEquals(BotPages.SectionKind.CUSTOM,work.kind);
        assertEquals("Work",work.customName);
        assertEquals(BotPages.SectionKind.BOTS,BotPages.sectionOf(bot("o","Other"),prefs).kind);
    }
}
