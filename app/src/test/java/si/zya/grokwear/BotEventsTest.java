package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

/** Frames shaped like the gateway's /events stream as Grok Bot Android 1.17.0 reads it; all values synthetic. */
public class BotEventsTest {
    private static String upserted(JSONObject agent)throws Exception{
        return new JSONObject().put("channel","agent-upserted").put("payload",new JSONObject().put("agent",agent).put("activeAgentId","bot-1")
            .put("ordered",new JSONObject().put("epoch","e").put("replicaKey","roster").put("sequence",7))).toString();
    }
    private static String appended(String botId,JSONObject entry)throws Exception{
        return new JSONObject().put("channel","transcript").put("payload",new JSONObject().put("type","appended").put("agentId",botId).put("entry",entry)
            .put("ordered",new JSONObject().put("epoch","e").put("replicaKey","transcript").put("sequence",9))).toString();
    }
    private static JSONObject agent(long unread,boolean running)throws Exception{
        return new JSONObject().put("id","bot-1").put("name","Synthetic Bot").put("avatarShape","star").put("avatarColor","blue").put("avatarDataUrl",JSONObject.NULL)
            .put("hasUnread",unread>0).put("unreadCount",unread).put("isRunning",running).put("isRunningTurn",running).put("isComposingMessage",false)
            .put("lastMessagePreview","Synthetic  reply\ntext").put("isGroup",false).put("memberIds",new JSONArray()).put("notifyOnUpdatesEnabled",true);
    }
    private static JSONObject reply(String text)throws Exception{
        return new JSONObject().put("id","entry-2").put("seq",12).put("kind","send-message").put("role","").put("content","").put("isStreaming",false)
            .put("message",new JSONObject().put("type","text").put("content",text)).put("timestampMs",1000);
    }
    private static JSONObject mine()throws Exception{
        return new JSONObject().put("id","entry-1").put("seq",11).put("kind","message").put("role","user").put("content","Synthetic question")
            .put("clientNonce","nonce").put("isStreaming",false).put("timestampMs",900);
    }

    @Test public void framesJoinDataLinesAndSkipKeepAlives(){
        BotEvents.Frames frames=new BotEvents.Frames();
        assertNull(frames.line(": keep-alive"));assertNull(frames.line(""));
        assertNull(frames.line("event: message"));assertNull(frames.line("data: {\"a\":"));assertNull(frames.line("data:1}"));
        assertEquals("{\"a\":\n1}",frames.line(""));
        assertNull("one frame per blank line",frames.line(""));
    }
    @Test public void oversizedFramesAreDroppedAndTheNextOneStillReads(){
        BotEvents.Frames frames=new BotEvents.Frames();char[] big=new char[BotEvents.MAX_FRAME];java.util.Arrays.fill(big,'x');
        assertNull(frames.line("data: "+new String(big)));assertNull(frames.line("data: more"));assertNull(frames.line(""));
        assertNull(frames.line("data: ok"));assertEquals("ok",frames.line(""));
    }
    @Test public void rosterEventsBecomeSanitizedRowsWithoutPhotos()throws Exception{
        BotEvents.Event event=BotEvents.parse(upserted(agent(2,true).put("avatarDataUrl","data:image/png;base64,AAAA").put("avatarShape","not-a-shape")));
        assertEquals("bot",event.kind);assertEquals("bot-1",event.botId);
        assertEquals(2,event.value.getLong("unreadCount"));assertTrue(event.value.getBoolean("isRunning"));
        assertEquals("Synthetic reply text",event.value.getString("lastMessagePreview"));
        assertFalse("live rows never carry a photo",event.value.has("avatarDataUrl"));assertFalse(event.value.has("avatarShape"));
        assertFalse(event.value.getBoolean("hiddenFromSidebar"));
        assertTrue(BotEvents.parse(upserted(agent(0,false).put("isHiddenFromSidebar",true))).value.getBoolean("hiddenFromSidebar"));
        assertTrue(BotEvents.parse(upserted(agent(0,false).put("hiddenFromSidebar",true))).value.getBoolean("hiddenFromSidebar"));
        assertNull("groups are not Bots",BotEvents.parse(upserted(agent(0,false).put("isGroup",true))));
    }
    @Test public void liveRowsCarryWaitingForYouAndUnreadThreads()throws Exception{
        BotEvents.Event waiting=BotEvents.parse(upserted(agent(0,false).put("awaitingUserResponse",new JSONObject().put("reason","Waiting for you: a question")).put("unreadThreadCount",1)));
        assertTrue(waiting.value.getBoolean("awaiting"));assertFalse("never its words",waiting.value.toString().contains("question"));
        assertTrue("an unread thread counts",waiting.value.getBoolean("hasUnread"));assertEquals(0,waiting.value.getLong("unreadCount"));
        BotEvents.Event idle=BotEvents.parse(upserted(agent(0,false).put("awaitingUserResponse",JSONObject.NULL).put("unreadThreadCount",0)));
        assertFalse(idle.value.has("awaiting"));assertFalse(idle.value.getBoolean("hasUnread"));
    }
    @Test public void aChatReadElsewhereClearsOnlyNoticesPostedBeforeIt()throws Exception{
        JSONObject read=BotEvents.parse(upserted(agent(0,false).put("lastViewedAt",5000))).value;
        assertEquals(5000,BotEvents.viewedAt(read));
        assertTrue(BotEvents.readAfter(read,4000));assertTrue(BotEvents.readAfter(read,5000));assertFalse("posted after the read",BotEvents.readAfter(read,5001));
        assertFalse("never posted",BotEvents.readAfter(read,0));
        assertEquals("still unread",0,BotEvents.viewedAt(BotEvents.parse(upserted(agent(2,false).put("lastViewedAt",5000))).value));
        assertEquals("an unread thread too",0,BotEvents.viewedAt(BotEvents.parse(upserted(agent(0,false).put("lastViewedAt",5000).put("unreadThreadCount",1))).value));
        assertEquals("never viewed",0,BotEvents.viewedAt(BotEvents.parse(upserted(agent(0,false))).value));
        assertEquals("unread not known",0,BotEvents.viewedAt(new JSONObject().put("id","bot-1").put("lastViewedAt",5000)));
        assertEquals(0,BotEvents.viewedAt(null));assertFalse(BotEvents.readAfter(null,1));
        // A server Bot's row says the same through its stream state.
        ServerTranscripts.States states=new ServerTranscripts.States();
        states.apply(new JSONObject().put("client",new JSONArray().put(new JSONObject().put("agentId","bot-1").put("unreadCount",0).put("lastViewedAtMs","7000"))));
        assertEquals(7000,BotEvents.viewedAt(states.over(new JSONObject().put("id","bot-1"),8000)));
    }
    private static String updated(String botId,JSONObject entry)throws Exception{
        return new JSONObject().put("channel","transcript").put("payload",new JSONObject().put("type","updated").put("agentId",botId).put("entry",entry)).toString();
    }
    @Test public void aQuestionFromTheBotsPhoneCallComesLiveWithoutItsIds()throws Exception{
        BotEvents.Event asked=BotEvents.parse(appended("bot-1",CallQuestionsTest.entry(CallQuestionsTest.phoneCallQuestion())));
        JSONObject question=asked.value.getJSONObject("question");assertFalse(asked.value.getBoolean("reply"));
        assertEquals("Luigi's Trattoria",question.getString("askedBy"));assertEquals("Is 7:30 OK instead of 7?",question.getString("prompt"));
        assertEquals(CallQuestionsTest.DEADLINE,question.getLong("deadlineAtMs"));assertEquals(CallQuestionsTest.REVEAL,question.getLong("revealAtMs"));
        assertFalse("no ids an answer needs",question.has("entryId")||question.has("agentId"));
        BotEvents.Event closed=BotEvents.parse(updated("bot-1",CallQuestionsTest.entry(CallQuestionsTest.phoneCallQuestion().put("closed","ended"))));
        assertEquals("an answered or closed question comes live too","ended",closed.value.getJSONObject("question").getString("closed"));
        assertNull("a stale row is nothing",BotEvents.parse(updated("bot-1",CallQuestionsTest.entry(null))));
    }
    @Test public void aBotsOwnQuestionComesLiveAndEndsTheWaitWhileOpen()throws Exception{
        BotEvents.Event asked=BotEvents.parse(appended("bot-1",WidgetsTest.entry(WidgetsTest.widget())));
        JSONObject widget=asked.value.getJSONObject("widget");assertTrue(widget.getBoolean("open"));assertEquals("Can I read today's events on your phone calendar?",widget.getString("prompt"));
        assertFalse("never its ids",widget.has("entryId"));
        BotEvents.Event answered=BotEvents.parse(updated("bot-1",WidgetsTest.entry(WidgetsTest.widget()).put("respondedValue","allow")));
        assertFalse("answered elsewhere comes live too",answered.value.getJSONObject("widget").getBoolean("open"));
        BotEvents.Waits waits=new BotEvents.Waits();waits.start("bot-1","TheBot","msg-1",0);
        assertNull("an answered one doesn't buzz",waits.entry("bot-1",answered.value,0));assertTrue(waits.waiting("bot-1"));
        JSONObject alert=waits.entry("bot-1",asked.value,0);
        assertTrue(alert.getBoolean("question"));assertEquals("TheBot is asking",alert.getString("title"));assertEquals("Can I read today's events on your phone calendar?",alert.getString("text"));
        assertFalse(waits.waiting("bot-1"));
        JSONObject ask=new JSONObject().put("id","perm-1").put("kind","send-message").put("message",new JSONObject().put("type","local-tool-permission")
            .put("ask",new JSONObject().put("status","pending").put("action","run-phone-tool")));
        assertTrue("an ask for the phone comes live",BotEvents.parse(updated("bot-1",ask)).value.getBoolean("phoneTool"));
    }
    @Test public void aSavedRosterTellsIdleButLeavesTheUnreadBaselineToLiveRows()throws Exception{
        JSONArray saved=new JSONArray().put(new JSONObject().put("id","bot-1").put("unreadCount",1).put("isRunning",false).put("lastMessagePreview","From before the send")
            .put("avatarDataUrl","data:image/webp;base64,AAAA")).put(new JSONObject().put("id","bot-2").put("isComposingMessage",true));
        JSONArray rows=BotEvents.Waits.activityOnly(saved);
        JSONObject first=rows.getJSONObject(0),second=rows.getJSONObject(1);
        assertEquals(2,first.length());assertEquals("bot-1",first.getString("id"));assertFalse(first.getBoolean("isRunning"));
        assertEquals(2,second.length());assertEquals("bot-2",second.getString("id"));assertTrue(second.getBoolean("isComposingMessage"));
        BotEvents.Waits waits=new BotEvents.Waits();waits.start("bot-1","Ava","msg-1",0);
        assertNull(waits.bot(rows.getJSONObject(0),1000));
        // The saved count was 1, but the first live row sets the baseline, so an older unread message doesn't buzz.
        assertNull(waits.bot(new JSONObject().put("id","bot-1").put("unreadCount",2),2000));assertTrue(waits.waiting("bot-1"));
        assertEquals("Hi",waits.bot(new JSONObject().put("id","bot-1").put("unreadCount",3).put("lastMessagePreview","Hi"),3000).getString("text"));
        // Idle from the saved row on: quiet for two minutes, a wait lapses.
        waits.start("bot-1","Ava","msg-2",0);waits.bot(rows.getJSONObject(0),1000);waits.expire(1000+BotEvents.Waits.QUIET_MS+1);assertFalse(waits.waiting("bot-1"));
    }
    @Test public void aSavedRosterNeverMarksABotIdleOnceItsLiveRowSaidOtherwise()throws Exception{
        JSONObject saved=BotEvents.Waits.activityOnly(new JSONArray().put(new JSONObject().put("id","bot-1").put("isRunning",false))).getJSONObject(0);
        BotEvents.Waits waits=new BotEvents.Waits();waits.start("bot-1","Ava","msg-1",0);
        // The Bot starts on the message while the chat check is still loading; the roster saved before the send lands after.
        waits.bot(new JSONObject().put("id","bot-1").put("isRunning",true),1000);waits.saved(saved,2000);
        waits.expire(2000+BotEvents.Waits.QUIET_MS+1);assertTrue("still working, so still waiting",waits.waiting("bot-1"));
        // With no live row yet, the saved one still says it's idle.
        waits.start("bot-1","Ava","msg-2",0);waits.saved(saved,1000);waits.expire(1000+BotEvents.Waits.QUIET_MS+1);assertFalse(waits.waiting("bot-1"));
    }
    @Test public void aQuestionFromTheBotsPhoneCallEndsTheWaitOnceGrokRevealsIt()throws Exception{
        long wall=CallQuestionsTest.REVEAL-1000;JSONObject entry=BotEvents.entry(CallQuestionsTest.entry(CallQuestionsTest.phoneCallQuestion()));
        BotEvents.Waits waits=new BotEvents.Waits();waits.start("bot-1","Ava","msg-1",0);
        assertNull("held back: no buzz yet",waits.entry("bot-1",entry,wall));assertTrue(waits.waiting("bot-1"));assertNull(waits.reveal(wall+500));
        JSONObject alert=waits.reveal(CallQuestionsTest.REVEAL);
        assertTrue(alert.getBoolean("question"));assertEquals("Luigi's Trattoria is asking",alert.getString("title"));assertEquals("Is 7:30 OK instead of 7?",alert.getString("text"));
        assertEquals("bot-1",alert.getString("bot"));assertFalse(waits.waiting("bot-1"));assertNull(waits.reveal(CallQuestionsTest.REVEAL));
        // Already revealed: at once. Past its deadline, or closed: nothing to answer, so no buzz.
        waits.start("bot-1","Ava","msg-2",0);assertTrue(waits.entry("bot-1",entry,CallQuestionsTest.REVEAL).getBoolean("question"));
        waits.start("bot-1","Ava","msg-3",0);assertNull(waits.entry("bot-1",entry,CallQuestionsTest.DEADLINE));
        assertNull(waits.entry("bot-1",BotEvents.entry(CallQuestionsTest.entry(CallQuestionsTest.phoneCallQuestion().put("closed","timed_out"))),CallQuestionsTest.REVEAL));
        assertTrue(waits.waiting("bot-1"));
        BotEvents.Waits none=new BotEvents.Waits();assertNull("no wait, no buzz",none.entry("bot-1",entry,CallQuestionsTest.REVEAL));
    }
    @Test public void aBotsSendMessageIsAReplyWithItsText()throws Exception{
        BotEvents.Event event=BotEvents.parse(appended("bot-1",reply("Synthetic\nreply")));
        assertEquals("entry",event.kind);assertEquals("bot-1",event.botId);
        assertTrue(event.value.getBoolean("reply"));assertEquals("Synthetic reply",event.value.getString("text"));
        assertEquals("markdown reads as the chat shows it","Cheapest: Thu Oct 29, fare drop",BotEvents.parse(appended("bot-1",reply("Cheapest: **Thu Oct 29**, `fare` drop"))).value.getString("text"));
        JSONObject own=BotEvents.parse(appended("bot-1",mine())).value;
        assertFalse(own.getBoolean("reply"));assertTrue(own.getBoolean("user"));assertEquals("your own text is never kept","",own.getString("text"));
        JSONObject streaming=BotEvents.parse(appended("bot-1",new JSONObject().put("kind","message").put("role","assistant").put("content","Partial").put("isStreaming",true))).value;
        assertFalse("a reply still streaming isn't one yet",streaming.getBoolean("reply"));
        assertTrue(BotEvents.parse(appended("bot-1",new JSONObject().put("kind","message").put("role","assistant").put("content","Done").put("isStreaming",false))).value.getBoolean("reply"));
    }
    @Test public void otherChannelsAndMalformedFramesAreIgnored()throws Exception{
        assertNull(BotEvents.parse(new JSONObject().put("channel","box-disk-pressure").put("payload",JSONObject.NULL).toString()));
        assertNull(BotEvents.parse(new JSONObject().put("channel","transcript").put("payload",new JSONObject().put("type","updated").put("agentId","bot-1").put("entry",reply("x"))).toString()));
        assertNull(BotEvents.parse(appended("",reply("x"))));
        assertNull(BotEvents.parse("not json"));assertNull(BotEvents.parse("{}"));
    }
    @Test public void aReplyEndsTheWaitButYourOwnEchoDoesNot()throws Exception{
        BotEvents.Waits waits=new BotEvents.Waits();waits.start("bot-1","Synthetic Bot","m1",0);
        assertNull(waits.entry("bot-1",BotEvents.entry(mine())));
        assertNull("other Bots don't end it",waits.entry("bot-2",BotEvents.entry(reply("Elsewhere"))));
        JSONObject alert=waits.entry("bot-1",BotEvents.entry(reply("Synthetic answer")));
        assertEquals("bot-1",alert.getString("bot"));assertEquals("Synthetic Bot",alert.getString("name"));assertEquals("Synthetic answer",alert.getString("text"));
        assertTrue(waits.isEmpty());
    }
    @Test public void aRisingUnreadCountEndsTheWaitWhenTheStreamMissedTheReply()throws Exception{
        BotEvents.Waits waits=new BotEvents.Waits();waits.start("bot-1","Synthetic Bot","m1",0);
        JSONObject row=GrokCore.rosterRow(agent(3,true),0);
        assertNull("the first count seen is the baseline",waits.bot(row,100));
        assertNull(waits.bot(GrokCore.rosterRow(agent(1,true),0),200));
        JSONObject alert=waits.bot(GrokCore.rosterRow(agent(2,false),0),300);
        assertEquals("Synthetic reply text",alert.getString("text"));assertTrue(waits.isEmpty());
    }
    @Test public void waitsLapseAfterTenMinutesOrWhenTheBotStaysIdle()throws Exception{
        BotEvents.Waits waits=new BotEvents.Waits();waits.start("slow","Slow","m1",0);waits.start("quiet","Quiet","m2",0);waits.start("busy","Busy","m3",0);
        waits.bot(GrokCore.rosterRow(agent(0,false).put("id","quiet"),0),1000);
        waits.bot(GrokCore.rosterRow(agent(0,true).put("id","quiet"),0),1500);
        waits.bot(GrokCore.rosterRow(agent(0,false).put("id","quiet"),0),2000);
        waits.bot(GrokCore.rosterRow(agent(0,true).put("id","busy"),0),2000);
        waits.expire(2000+BotEvents.Waits.QUIET_MS);assertTrue("working again restarted the idle clock",waits.waiting("quiet"));
        waits.expire(2001+BotEvents.Waits.QUIET_MS);assertFalse(waits.waiting("quiet"));
        assertTrue("no news, so it waits on",waits.waiting("slow"));assertTrue("still working",waits.waiting("busy"));
        waits.expire(BotEvents.Waits.LIMIT_MS+1);assertTrue(waits.isEmpty());
    }
    @Test public void aReplyThatLandedBeforeTheWaitBeganDoesNotAlert()throws Exception{
        BotEvents.Waits waits=new BotEvents.Waits();waits.start("bot-1","Synthetic Bot","m1",0);
        assertNull("the count already includes the reply: it's only the baseline",waits.bot(GrokCore.rosterRow(agent(1,false),0),10));
        waits.expire(11+BotEvents.Waits.QUIET_MS);assertTrue(waits.isEmpty());
    }
    @Test public void sendingAgainKeepsTheBaselineAndRestartsTheClock()throws Exception{
        BotEvents.Waits waits=new BotEvents.Waits();waits.start("bot-1","Synthetic Bot","m1",0);
        waits.bot(GrokCore.rosterRow(agent(4,true),0),10);
        waits.start("bot-1","Synthetic Bot","m2",BotEvents.Waits.LIMIT_MS);waits.expire(BotEvents.Waits.LIMIT_MS+5);assertTrue(waits.waiting("bot-1"));
        assertNotNull(waits.bot(GrokCore.rosterRow(agent(5,false),0),BotEvents.Waits.LIMIT_MS+6));
    }
    @Test public void theChatCheckFindsTheFirstBotMessageAfterYoursByOrder()throws Exception{
        JSONObject job=new JSONObject().put("nonce","nonce").put("text","Synthetic question");
        JSONObject earlier=reply("Older answer"),tail=new JSONObject().put("entries",new JSONArray().put(earlier).put(mine()).put(reply("Synthetic answer")).put(reply("Later")));
        assertEquals("Synthetic answer",GrokCore.replyAfter(tail,job).getString("text"));
        assertNull("nothing after yours yet",GrokCore.replyAfter(new JSONObject().put("entries",new JSONArray().put(earlier).put(mine())),job));
        assertNull("yours isn't in the chat yet",GrokCore.replyAfter(new JSONObject().put("entries",new JSONArray().put(earlier)),job));
        BotEvents.Waits waits=new BotEvents.Waits();waits.start("bot-1","Synthetic Bot","m1",0);
        assertNull("an older message's check doesn't end a newer wait",waits.found("bot-1","m0",BotEvents.entry(reply("x"))));
        assertEquals("Synthetic answer",waits.found("bot-1","m1",GrokCore.replyAfter(tail,job)).getString("text"));assertTrue(waits.isEmpty());
    }
    @Test public void onlyWhatTheChatShowsCountsAsAReply()throws Exception{
        assertFalse("suppressed",BotEvents.entry(reply("Hidden").put("suppressed",new JSONObject().put("reason","x"))).getBoolean("reply"));
        assertFalse("Bot to Bot",BotEvents.entry(reply("Between Bots").put("toAgent","bot-2")).getBoolean("reply"));
        assertFalse("voice channel",BotEvents.entry(reply("Spoken").put("channel","voice")).getBoolean("reply"));
        assertFalse("voice channel on the message",BotEvents.entry(reply("Spoken").put("message",new JSONObject().put("type","text").put("content","x").put("channel","voice"))).getBoolean("reply"));
        assertFalse("not text",BotEvents.entry(reply("x").put("message",new JSONObject().put("type","image").put("content","x"))).getBoolean("reply"));
        assertFalse("still streaming",BotEvents.entry(reply("x").put("streaming",true)).getBoolean("reply"));
        assertTrue(BotEvents.entry(reply("Shown")).getBoolean("reply"));
        assertTrue(BotEvents.entry(reply("Shown").put("suppressed",JSONObject.NULL).put("toAgent",JSONObject.NULL)).getBoolean("reply"));
        assertFalse("a tool step is neither",BotEvents.entry(new JSONObject().put("kind","tool-call").put("role","assistant")).getBoolean("reply"));
    }

    // Tray frames shaped like FEATURES-SPEC §1.2–1.3 (Grok Bot Android 1.25.0); all values synthetic.
    private static String tray(JSONObject payload)throws Exception{return new JSONObject().put("channel","tray").put("payload",payload).toString();}
    private static String pushed(JSONObject tray)throws Exception{return tray(new JSONObject().put("type","pushed").put("tray",tray));}
    private static JSONObject usageTray(String id)throws Exception{
        return new JSONObject().put("kind","error").put("id",id).put("agentId","bot-1").put("createdAt",1762958400123L).put("count",1)
            .put("title","Usage limit reached").put("errorKind","usage_limit").put("detail","You've used this period's Bot allowance.")
            .put("actions",new JSONArray().put(new JSONObject().put("kind","open-url").put("label","Manage usage").put("url","https://example.invalid/usage")));
    }
    @Test public void aPushedUsageTrayBecomesAUsageNotice()throws Exception{
        BotEvents.Event event=BotEvents.parse(pushed(usageTray("tray_1")));
        assertEquals("tray",event.kind);assertEquals("bot-1",event.botId);assertEquals("pushed",event.value.getString("type"));
        JSONObject notice=event.value.getJSONObject("tray");
        assertEquals("tray_1",notice.getString("id"));assertEquals("bot-1",notice.getString("agentId"));assertEquals(1762958400123L,notice.getLong("createdAt"));
        assertEquals("Usage limit reached",notice.getString("title"));assertEquals("You've used this period's Bot allowance.",notice.getString("detail"));
        assertFalse("actions (top-up links) are never kept",notice.has("actions"));
        assertEquals("a string time reads too",5L,BotEvents.parse(pushed(usageTray("t").put("createdAt","5"))).value.getJSONObject("tray").getLong("createdAt"));
        assertEquals("no time is 0",0L,BotEvents.parse(pushed(usageTray("t").put("createdAt",JSONObject.NULL))).value.getJSONObject("tray").getLong("createdAt"));
    }
    @Test public void trayTextIsBoundedAndOneLine()throws Exception{
        char[] many=new char[513];java.util.Arrays.fill(many,'a');String long513=new String(many);
        JSONObject notice=BotEvents.parse(pushed(usageTray("tray_1").put("title","  Usage\n\tlimit\u0007 reached ").put("detail",long513))).value.getJSONObject("tray");
        assertEquals("Usage limit reached",notice.getString("title"));assertEquals(300,notice.getString("detail").length());
        assertFalse("blank text is left out",BotEvents.parse(pushed(usageTray("t").put("title"," \n"))).value.getJSONObject("tray").has("title"));
        assertNull("an id over 512 characters",BotEvents.parse(pushed(usageTray(long513))));
        assertNotNull("512 is fine",BotEvents.parse(pushed(usageTray(long513.substring(1)))));
        assertNull("a Bot id over 512 characters",BotEvents.parse(pushed(usageTray("t").put("agentId",long513))));
        assertNull("no Bot",BotEvents.parse(pushed(usageTray("t").put("agentId",""))));
        assertNull("a Bot id that isn't text",BotEvents.parse(pushed(usageTray("t").put("agentId",7))));
        assertNull("a control character in an id",BotEvents.parse(pushed(usageTray("t\n1"))));
        assertNull("no id",BotEvents.parse(pushed(usageTray(""))));
    }
    @Test public void onlyUsageLimitErrorTraysCount()throws Exception{
        // Another tray pushed under an id replaces it: that id is no longer a usage notice.
        BotEvents.Event other=BotEvents.parse(pushed(usageTray("tray_2").put("errorKind","provider_overloaded")));
        assertEquals("tray",other.kind);assertEquals("dismissed",other.value.getString("type"));assertEquals("tray_2",other.value.getString("id"));
        assertEquals("dismissed",BotEvents.parse(pushed(usageTray("tray_3").put("kind","info"))).value.getString("type"));
        JSONObject noKind=usageTray("tray_4");noKind.remove("errorKind");
        assertEquals("dismissed",BotEvents.parse(pushed(noKind)).value.getString("type"));
        BotEvents.Event dismissed=BotEvents.parse(tray(new JSONObject().put("type","dismissed").put("id","tray_1")));
        assertEquals("tray",dismissed.kind);assertEquals("dismissed",dismissed.value.getString("type"));assertEquals("tray_1",dismissed.value.getString("id"));
        assertEquals("cleared",BotEvents.parse(tray(new JSONObject().put("type","cleared"))).value.getString("type"));
        assertNull("snapshots are left to a reread",BotEvents.parse(tray(new JSONObject().put("type","snapshot").put("trays",new JSONArray().put(usageTray("tray_1"))))));
        assertNull(BotEvents.parse(tray(new JSONObject().put("type","dismissed"))));
        assertNull(BotEvents.parse(tray(new JSONObject().put("type","pushed"))));
        assertNull(BotEvents.parse(tray(new JSONObject().put("type","pushed").put("tray","not an object"))));
        assertNull(BotEvents.parse(new JSONObject().put("channel","tray").put("payload",JSONObject.NULL).toString()));
    }
    @Test public void aUsageNoticeAfterTheSendEndsTheWaitWithItsWords()throws Exception{
        long wall=1_800_000_000_000L;
        BotEvents.Waits waits=new BotEvents.Waits();waits.start("bot-1","Synthetic Bot","m1",1000);
        JSONObject notice=BotEvents.parse(pushed(usageTray("tray_1").put("createdAt",wall))).value.getJSONObject("tray");
        assertNull("other Bots don't end it",waits.usage(new JSONObject(notice.toString()).put("agentId","bot-2"),6000,wall));
        // Sent five seconds before now: a notice from well before the send is an older one, repeated.
        assertNull(waits.usage(new JSONObject(notice.toString()).put("createdAt",wall-5000-BotEvents.Waits.CLOCK_GRACE_MS-1),6000,wall));
        assertTrue(waits.waiting("bot-1"));
        JSONObject alert=waits.usage(new JSONObject(notice.toString()).put("createdAt",wall-5000-BotEvents.Waits.CLOCK_GRACE_MS),6000,wall);
        assertEquals("a server clock a little behind still counts","bot-1",alert.getString("bot"));assertTrue(alert.getBoolean("usage"));
        assertEquals("Synthetic Bot",alert.getString("name"));assertEquals("This Bot is out of usage until it resets.",alert.getString("text"));
        assertTrue(waits.isEmpty());
        waits.start("bot-1","Synthetic Bot","m2",1000);
        assertNotNull("a notice without a time counts",waits.usage(new JSONObject(notice.toString()).put("createdAt",0),6000,wall));
        assertNull("nothing left to end",waits.usage(notice,6000,wall));
    }

    private static String transcript(String type,String botId,JSONObject entry)throws Exception{
        return new JSONObject().put("channel","transcript").put("payload",new JSONObject().put("type",type).put("agentId",botId).put("entry",entry)).toString();
    }
    @Test public void approvalRequestsComeLiveAndSoDoTheirAnswers()throws Exception{
        JSONObject pending=ApprovalsTest.entry("pending",ApprovalsTest.phoneCall());
        BotEvents.Event asked=BotEvents.parse(transcript("appended","agt_A",pending));
        assertEquals("entry",asked.kind);assertFalse("not a reply",asked.value.getBoolean("reply"));
        JSONObject approval=asked.value.getJSONObject("approval");
        assertEquals("pending",approval.getString("status"));assertEquals("phone_call",approval.getString("kind"));assertEquals("Book a table for 2 at 7pm tonight",approval.getString("line"));
        assertFalse("ids stay with the chat page, not the event",approval.has("requestId"));
        // Answered or expired elsewhere: the same entry, changed.
        BotEvents.Event expired=BotEvents.parse(transcript("updated","agt_A",ApprovalsTest.entry("expired",ApprovalsTest.phoneCall())));
        assertEquals("expired",expired.value.getJSONObject("approval").getString("status"));
        assertNull("other changed entries still don't count",BotEvents.parse(transcript("updated","bot-1",reply("x"))));
        assertNull("a hidden one doesn't",BotEvents.parse(transcript("appended","agt_A",ApprovalsTest.entry("pending",null).put("toAgent","agt_B"))).value.optJSONObject("approval"));
        assertNull(BotEvents.parse(transcript("removed","agt_A",pending)));
    }
    @Test public void aPhoneCallMovingOnComesLive()throws Exception{
        BotEvents.Event placed=BotEvents.parse(transcript("appended","agt_A",PhoneCallsTest.entry(PhoneCallsTest.call().put("status","dialing"))));
        assertEquals("dialing",placed.value.getJSONObject("call").getString("status"));assertFalse(placed.value.getBoolean("reply"));
        BotEvents.Event ended=BotEvents.parse(transcript("updated","agt_A",PhoneCallsTest.entry(PhoneCallsTest.call().put("status","ended"))));
        assertEquals("ended",ended.value.getJSONObject("call").getString("status"));assertFalse(ended.value.has("approval"));
        assertNull("not a reply alert",new BotEvents.Waits().entry("agt_A",ended.value));
    }
    @Test public void aRequestForYourOkEndsTheWaitWithItsLine()throws Exception{
        BotEvents.Waits waits=new BotEvents.Waits();waits.start("agt_A","Concierge","m1",0);
        assertNull("a settled one doesn't",waits.entry("agt_A",BotEvents.entry(ApprovalsTest.entry("denied",ApprovalsTest.phoneCall()))));
        assertNull("another Bot's doesn't",waits.entry("agt_B",BotEvents.entry(ApprovalsTest.entry("pending",ApprovalsTest.phoneCall()))));
        JSONObject alert=waits.entry("agt_A",BotEvents.entry(ApprovalsTest.entry("pending",ApprovalsTest.phoneCall())));
        assertTrue(alert.getBoolean("approval"));assertEquals("Concierge",alert.getString("name"));assertEquals("Book a table for 2 at 7pm tonight",alert.getString("text"));
        assertTrue(waits.isEmpty());
    }
    @Test public void nextExpiryDelayTargetsExactLimitOrIdleDeadline()throws Exception{
        BotEvents.Waits waits=new BotEvents.Waits();
        assertEquals(-1,waits.nextExpiryDelayMs(1000));
        waits.start("bot-1","Alpha","m1",1000);
        assertEquals(BotEvents.Waits.LIMIT_MS+1,waits.nextExpiryDelayMs(1000));
        // Marking the Bot idle shortens the next wakeup to QUIET_MS instead of polling every 15 s.
        assertNull(waits.bot(new JSONObject().put("id","bot-1").put("isRunning",false),5000));
        long idleDelay=waits.nextExpiryDelayMs(5000);
        assertEquals(BotEvents.Waits.QUIET_MS+1,idleDelay);
        waits.expire(5000+idleDelay);
        assertTrue(waits.isEmpty());
        assertEquals(-1,waits.nextExpiryDelayMs(5000+idleDelay));
    }
    @Test public void mutedBotsNeverAlertIncludingApprovalsQuestionsAndUsageAndMissingFieldsAlert()throws Exception{
        // Missing or malformed fields default to alert ("all" for own Bot, "only_me" for shared Bot).
        assertEquals("all",BotEvents.notifyMode(null));
        assertEquals("all",BotEvents.notifyMode(new JSONObject()));
        assertEquals("all",BotEvents.notifyMode(new JSONObject().put("notifyOnUpdatesEnabled","false").put("notifyOnlyMe","true")));
        assertEquals("mute",BotEvents.notifyMode(new JSONObject().put("notifyOnUpdatesEnabled",false)));
        assertEquals("mute",BotEvents.notifyMode(new JSONObject().put("notifyOnUpdatesEnabled",false).put("notifyOnlyMe",true)));
        assertEquals("only_me",BotEvents.notifyMode(new JSONObject().put("notifyOnUpdatesEnabled",true).put("notifyOnlyMe",true)));
        assertEquals("only_me",BotEvents.notifyMode(new JSONObject().put("notifyOnUpdatesEnabled",true).put("viewerIsOwner",false)));
        assertEquals("all",BotEvents.notifyMode(new JSONObject().put("notifyOnUpdatesEnabled",true).put("notifyOnlyMe",false).put("viewerIsOwner",false)));
        assertTrue(BotEvents.shouldAlert(new JSONObject(),false));
        assertTrue(BotEvents.shouldAlert(new JSONObject(),true));
        assertFalse(BotEvents.shouldAlert(new JSONObject().put("notifyOnUpdatesEnabled",false),false));
        assertFalse(BotEvents.shouldAlert(new JSONObject().put("notifyOnUpdatesEnabled",false),true));
        // Official meaning of notifyOnlyMe: own replies/questions/approvals alert; ambiguous unread rise on shared Bot does not.
        JSONObject ownOnlyMe=new JSONObject().put("notifyOnUpdatesEnabled",true).put("notifyOnlyMe",true).put("viewerIsOwner",true);
        assertTrue(BotEvents.shouldAlert(ownOnlyMe,false));assertTrue(BotEvents.shouldAlert(ownOnlyMe,true));
        JSONObject sharedOnlyMe=new JSONObject().put("notifyOnUpdatesEnabled",true).put("notifyOnlyMe",true).put("viewerIsOwner",false);
        assertTrue("direct reply to own message still alerts",BotEvents.shouldAlert(sharedOnlyMe,false));
        assertFalse("ambiguous unread rise on shared Bot does not alert",BotEvents.shouldAlert(sharedOnlyMe,true));
        // Muted Bot suppresses reply, unread rise, approval, call question, widget question, found, and usage.
        JSONObject muted=GrokCore.rosterRow(agent(1,false).put("notifyOnUpdatesEnabled",false),0);
        assertFalse(muted.getBoolean("notifyOnUpdatesEnabled"));
        BotEvents.Waits waits=new BotEvents.Waits();
        waits.start("bot-1","Muted","m1",0);waits.prefs("bot-1",muted);
        assertNull(waits.entry("bot-1",BotEvents.entry(reply("Hi"))));assertFalse(waits.waiting("bot-1"));
        waits.start("bot-1","Muted","m2",0);waits.prefs("bot-1",muted);
        assertNull("approval suppressed for muted Bot",waits.entry("bot-1",BotEvents.entry(ApprovalsTest.entry("pending",ApprovalsTest.phoneCall()))));
        assertFalse(waits.waiting("bot-1"));
        waits.start("bot-1","Muted","m3",0);waits.prefs("bot-1",muted);
        assertNull("widget question suppressed for muted Bot",waits.entry("bot-1",BotEvents.entry(WidgetsTest.entry(WidgetsTest.widget())),0));
        waits.start("bot-1","Muted","m4",0);waits.prefs("bot-1",muted);
        assertNull("call question suppressed for muted Bot",waits.entry("bot-1",BotEvents.entry(CallQuestionsTest.entry(CallQuestionsTest.phoneCallQuestion())),CallQuestionsTest.REVEAL));
        waits.start("bot-1","Muted","m5",0);waits.prefs("bot-1",muted);
        assertNull("catch-up reply suppressed for muted Bot",waits.found("bot-1","m5",BotEvents.entry(reply("Late"))));
        waits.start("bot-1","Muted","m6",0);waits.prefs("bot-1",muted);
        assertNull("usage suppressed for muted Bot",waits.usage(BotEvents.parse(pushed(usageTray("t1").put("createdAt",1000))).value.getJSONObject("tray"),1000,1000));
        // Unread count bump on a muted Bot suppresses and clears the wait.
        waits.start("bot-1","Muted","m7",0);
        assertNull(waits.bot(muted,100));
        assertNull(waits.bot(GrokCore.rosterRow(agent(2,false).put("notifyOnUpdatesEnabled",false),0),200));
        assertFalse(waits.waiting("bot-1"));
        // Shared Bot with notifyOnlyMe ignores unread rise (keeps waiting for own reply) and alerts on direct entry.
        waits.start("bot-1","Team","m8",0);
        assertNull(waits.bot(GrokCore.rosterRow(agent(1,true).put("notifyOnUpdatesEnabled",true).put("notifyOnlyMe",true).put("viewerIsOwner",false),0),100));
        assertNull(waits.bot(GrokCore.rosterRow(agent(2,true).put("notifyOnUpdatesEnabled",true).put("notifyOnlyMe",true).put("viewerIsOwner",false),0),200));
        assertTrue("still waiting for own reply after teammate unread bump",waits.waiting("bot-1"));
        assertEquals("Answer",waits.entry("bot-1",BotEvents.entry(reply("Answer"))).getString("text"));
    }
    @Test public void aFileOnlyBotReplyRaisesAReplyAlertAndIsFoundByChatCheck()throws Exception{
        JSONObject fileEntry=new JSONObject().put("id","att-1").put("seq",13).put("kind","send-message").put("timestampMs",1100)
            .put("message",new JSONObject().put("type","attachment").put("url","/workspace/bot/invoice.pdf").put("file_name","invoice.pdf"));
        BotEvents.Event parsed=BotEvents.parse(appended("bot-1",fileEntry));
        assertTrue(parsed.value.getBoolean("reply"));assertEquals("File: invoice.pdf",parsed.value.getString("text"));
        BotEvents.Waits waits=new BotEvents.Waits();waits.start("bot-1","Billing","m1",0);
        JSONObject alert=waits.entry("bot-1",parsed.value);
        assertNotNull(alert);assertEquals("File: invoice.pdf",alert.getString("text"));assertTrue(waits.isEmpty());
        // Photo-only reply also alerts.
        JSONObject photoEntry=new JSONObject().put("id","att-2").put("seq",14).put("kind","send-message").put("timestampMs",1200)
            .put("message",new JSONObject().put("type","attachment").put("url","https://cdn.example.invalid/pic.png"));
        assertEquals("Photo",BotEvents.entry(photoEntry).getString("text"));
        assertTrue(BotEvents.entry(photoEntry).getBoolean("reply"));
        // Catch-up replyAfter finds a file-only reply after the user's message.
        JSONObject job=new JSONObject().put("nonce","nonce").put("text","Send the invoice");
        JSONObject tail=new JSONObject().put("entries",new JSONArray().put(mine()).put(fileEntry));
        JSONObject found=GrokCore.replyAfter(tail,job);
        assertNotNull(found);assertEquals("File: invoice.pdf",found.getString("text"));
        // A user attachment is user, never a reply; broken/empty attachment is neither.
        JSONObject userFile=new JSONObject().put("id","ua-1").put("kind","user-attachment").put("file_name","notes.txt");
        assertTrue(BotEvents.entry(userFile).getBoolean("user"));assertFalse(BotEvents.entry(userFile).getBoolean("reply"));
        assertFalse(BotEvents.entry(new JSONObject().put("id","bad").put("kind","send-message").put("message",new JSONObject().put("type","attachment"))).getBoolean("reply"));
    }
}
