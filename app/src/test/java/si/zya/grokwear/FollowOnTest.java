package si.zya.grokwear;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/** Work a Bot goes on with after its first reply, on synthetic chats shaped like Grok's. */
public class FollowOnTest {
    private static final long T=1_000_000_000L,S=1000,M=60*S;
    private static JSONObject at(JSONObject e,String id,long at)throws Exception {return e.put("id",id).put("timestampMs",at);}
    private static JSONObject mine()throws Exception {return at(new JSONObject().put("kind","message").put("role","user").put("content","Build it").put("clientNonce","n-1"),"u1",T);}
    private static JSONObject says(String id,long at,String text)throws Exception {return at(new JSONObject().put("kind","send-message").put("message",new JSONObject().put("type","text").put("content",text)),id,at);}
    private static JSONObject agent(String id,long at,String key,String agent)throws Exception {return at(new JSONObject().put("kind","message").put("role","assistant").put("content","(to an agent)").put(key,new JSONObject().put("id",agent).put("kind","cloud-agent")),id,at);}
    private static JSONArray page(JSONObject... all)throws Exception {JSONArray page=new JSONArray();for(JSONObject e:all)page.put(e);return page;}
    private static JSONObject row(boolean running)throws Exception {return new JSONObject().put("id","bot-1").put("isRunning",running);}
    private static JSONObject work()throws Exception {return FollowOn.start(new JSONObject().put("bot","bot-1").put("nonce","n-1"),"me/1","Research Bot","g",1,T);}
    /** Followed since its first reply buzzed, from its live entry. */
    private static JSONObject replied(String entryId)throws Exception {JSONObject work=work();FollowOn.announced(work,entryId,T+5*S,"Starting",true);return work;}
    private static JSONObject look(JSONObject work,JSONArray page,JSONObject row,long now)throws Exception {assertTrue(FollowOn.read(work,page));return FollowOn.decide(work,page,row,now);}
    private static String text(JSONObject found){JSONObject alert=found.optJSONObject("alert");return alert==null?null:alert.optString("text");}

    @Test public void aPlainAnswerIsOverOnceItHasSettled()throws Exception {
        JSONObject work=replied("r1");JSONArray page=page(mine(),says("r1",T+5*S,"Starting"));
        JSONObject found=look(work,page,row(false),T+15*S);assertNull(text(found));assertFalse(found.has("end"));assertEquals(FollowOn.SETTLE_MS,found.getLong("next"));
        found=look(work,page,row(false),T+25*S);assertNull("never the same reply twice",text(found));assertTrue(found.getBoolean("end"));
    }
    @Test public void progressIsHeldWhileTheBotWorksAndItsLastWordBuzzes()throws Exception {
        JSONObject work=replied("r1");
        JSONArray page=page(mine(),says("r1",T+5*S,"Starting"),says("r2",T+11*M,"Halfway through"));
        assertNull("still at it, past ten minutes too",text(look(work,page,row(true),T+11*M)));
        assertNull("can't tell: still at it",text(look(work,page,null,T+12*M)));
        page.put(says("r3",T+20*M,"All done"));JSONObject found=look(work,page,row(false),T+20*M+S);assertNull("a moment to settle",text(found));assertTrue(found.getLong("next")<=FollowOn.SETTLE_MS);
        found=look(work,page,row(false),T+20*M+12*S);assertEquals("All done",text(found));assertTrue(found.getBoolean("end"));assertEquals("bot-1",found.getJSONObject("alert").getString("bot"));assertEquals("Research Bot",found.getJSONObject("alert").getString("name"));
    }
    @Test public void aFinishRightBeforeTheHandOverIsNotLost()throws Exception {
        JSONObject work=replied("r1");JSONArray page=page(mine(),says("r1",T+5*S,"Starting"),agent("a1",T+6*S,"toAgent","bc-1"));
        assertNull(text(look(work,page,row(false),T+30*S)));
        page.put(agent("a2",T+597*S,"fromAgent","bc-1")).put(says("r2",T+598*S,"All done"));
        assertNull(text(look(work,page,row(false),T+599*S)));
        work=new JSONObject(work.toString()); // Kept, and read again by the alarm's job.
        assertTrue(FollowOn.read(work,page));FollowOn.status(work,"bc-1","done",T+13*M);assertTrue(FollowOn.open(work).isEmpty());
        FollowOn.decide(work,page,row(false),T+13*M);assertEquals("All done",text(FollowOn.decide(work,page,row(false),T+13*M+10*S)));
    }
    @Test public void anAgentsReportIsPassedOnBeforeItBuzzes()throws Exception {
        JSONObject work=replied("r1");JSONArray page=page(mine(),says("r1",T+5*S,"Starting"),agent("a1",T+6*S,"toAgent","bc-1"),says("r2",T+M,"It's on step two"));
        assertNull(text(look(work,page,row(false),T+2*M)));
        // Done, but its report hasn't reached the Bot.
        FollowOn.status(work,"bc-1","done",T+3*M);assertEquals(1,FollowOn.open(work).size());
        page.put(agent("a2",T+3*M+5*S,"fromAgent","bc-1"));assertTrue(FollowOn.read(work,page));FollowOn.status(work,"bc-1","done",T+3*M+10*S);assertTrue(FollowOn.open(work).isEmpty());
        FollowOn.decide(work,page,row(false),T+3*M+10*S);assertNull("step two isn't the end",text(FollowOn.decide(work,page,row(false),T+3*M+25*S)));
        page.put(says("r3",T+4*M,"Your app is ready"));look(work,page,row(false),T+4*M+S);
        assertEquals("Your app is ready",text(look(work,page,row(false),T+4*M+12*S)));
    }
    @Test public void aBotThatNeverPassesItOnStillBuzzesWithWhatThereIs()throws Exception {
        JSONObject work=replied("r1");JSONArray page=page(mine(),says("r1",T+5*S,"Starting"),agent("a1",T+6*S,"toAgent","bc-1"),says("r2",T+M,"It's on step two"),agent("a2",T+3*M,"fromAgent","bc-1"));
        assertTrue(FollowOn.read(work,page));FollowOn.status(work,"bc-1","done",T+4*M);FollowOn.decide(work,page,row(false),T+4*M);
        assertEquals("It's on step two",text(FollowOn.decide(work,page,row(false),T+4*M+FollowOn.QUIET_MS)));
    }
    @Test public void onlyGroksWordEndsAnAgentsWork()throws Exception {
        JSONObject work=replied("r1");JSONArray page=page(mine(),says("r1",T+5*S,"Starting"),agent("a1",T+6*S,"toAgent","bc-1"),agent("a2",T+M,"fromAgent","bc-1"),says("r2",T+M+S,"Only an update"));
        assertTrue(FollowOn.read(work,page));
        for(String state:new String[]{"busy","unknown","unknown"}){FollowOn.status(work,"bc-1",state,T+5*M);assertNull(text(FollowOn.decide(work,page,row(false),T+30*M)));}
        // Handed more work: at it again, whatever Grok said before.
        FollowOn.status(work,"bc-1","done",T+31*M);assertTrue(FollowOn.open(work).isEmpty());page.put(agent("a3",T+32*M,"toAgent","bc-1"));assertTrue(FollowOn.read(work,page));assertEquals(1,FollowOn.open(work).size());
        assertTrue("read once, not on every look",FollowOn.read(work,page));FollowOn.status(work,"bc-1","done",T+33*M);FollowOn.status(work,"bc-1","done",T+35*M);assertTrue(FollowOn.read(work,page));assertTrue(FollowOn.open(work).isEmpty());
    }
    @Test public void agentsAreRememberedWhenTheChatMovesOn()throws Exception {
        JSONObject work=replied("r1");JSONArray page=page(mine(),says("r1",T+5*S,"Starting"));for(int i=1;i<=7;i++)page.put(agent("a"+i,T+10*S+i,"toAgent","bc-"+i));
        assertNull(text(look(work,page,row(false),T+M)));assertEquals(7,FollowOn.open(work).size());
        // Sixty entries later neither the hand-offs nor the message itself are on the page.
        JSONArray later=page(says("r8",T+20*M,"Working through it"),says("r9",T+21*M,"More of it"));
        assertNull("they are still out",text(look(work,later,row(false),T+22*M)));assertEquals(7,FollowOn.open(work).size());
        for(int i=1;i<=6;i++){FollowOn.status(work,"bc-"+i,"done",T+23*M);FollowOn.status(work,"bc-"+i,"done",T+25*M);}
        assertEquals("the unasked one next",java.util.Collections.singletonList("bc-7"),FollowOn.open(work));
    }
    @Test public void askingHowItGoesDoesntLoseTheAgent()throws Exception {
        JSONObject before=replied("r1");JSONArray page=page(mine(),says("r1",T+5*S,"Starting"),agent("a1",T+6*S,"toAgent","bc-1"));look(before,page,row(false),T+M);
        JSONObject work=FollowOn.start(new JSONObject().put("bot","bot-1").put("nonce","n-2"),"me/1","Research Bot","g2",1,T+3*M);FollowOn.goOn(work,before,T+3*M);assertEquals(1,FollowOn.open(work).size());
        // Handed out after the last look, before you asked.
        page.put(agent("a2",T+2*M,"toAgent","bc-2")).put(at(new JSONObject().put("kind","message").put("role","user").put("content","How is it going?").put("clientNonce","n-2"),"u2",T+3*M)).put(says("r2",T+3*M+S,"Still working on it"));
        FollowOn.announced(work,"r2",T+3*M+S,"Still working on it",true);assertNull(text(look(work,page,row(false),T+4*M)));assertEquals(2,FollowOn.open(work).size());
        page.put(agent("a3",T+20*M,"fromAgent","bc-1")).put(agent("a4",T+20*M,"fromAgent","bc-2")).put(says("r3",T+20*M+S,"All done"));assertTrue(FollowOn.read(work,page));
        for(String id:new String[]{"bc-1","bc-2"})FollowOn.status(work,id,"done",T+21*M);assertTrue("both that came back at the same moment",FollowOn.open(work).isEmpty());
        FollowOn.decide(work,page,row(false),T+21*M);JSONObject found=FollowOn.decide(work,page,row(false),T+21*M+10*S);assertEquals("All done",text(found));assertTrue(found.getBoolean("end"));
        // Another sign-in's, another conversation's, or from before a restart: not this one's.
        for(String[] other:new String[][]{{"identity","me/2"},{"sessionId","s-2"},{"boot","2"}}){JSONObject fresh=FollowOn.start(new JSONObject().put("bot","bot-1").put("nonce","n-2"),"me/1","Research Bot","g2",1,T+3*M);
            FollowOn.goOn(fresh,new JSONObject(before.toString()).put(other[0],other[1]),T+3*M);assertTrue(other[0],FollowOn.open(fresh).isEmpty());}
    }
    @Test public void aHandOffNobodyHadReadYetIsStillFollowed()throws Exception {
        JSONObject before=work();FollowOn.announced(before,"r1",T+S,"Starting",true);JSONObject work=FollowOn.start(new JSONObject().put("bot","bot-1").put("nonce","n-2"),"me/1","Research Bot","g2",1,T+6*S);FollowOn.goOn(work,before,T+6*S);
        JSONObject third=FollowOn.start(new JSONObject().put("bot","bot-1").put("nonce","n-3"),"me/1","Research Bot","g3",1,T+7*S);FollowOn.goOn(third,work,T+7*S);
        JSONObject second=at(new JSONObject().put("kind","message").put("role","user").put("content","And?").put("clientNonce","n-2"),"u2",T+6*S),last=at(new JSONObject().put("kind","message").put("role","user").put("content","Well?").put("clientNonce","n-3"),"u3",T+7*S);
        JSONArray page=page(agent("old",T-M,"toAgent","bc-0"),mine(),says("r1",T+S,"Starting"),agent("a1",T+3*S,"toAgent","bc-1"),second,last,says("r2",T+8*S,"Still at it"));
        for(JSONObject w:new JSONObject[]{work,third}){FollowOn.announced(w,"r2",T+8*S,"Still at it",true);assertTrue(FollowOn.read(w,page));assertEquals("not one from before either",java.util.Collections.singletonList("bc-1"),FollowOn.open(w));}
    }
    @Test public void anUnansweredRequestIsNotTheEnd()throws Exception {
        for(boolean live:new boolean[]{true,false}){JSONObject work=replied("r1");JSONArray page=page(mine(),says("r1",T+5*S,"Starting"),at(PublishingTest.entry("pending"),"p1",T+M));
            if(live){FollowOn.announced(work,"p1",T+M,"",false);}else assertEquals("Publish Orbit clock?",text(look(work,page,row(false),T+M+S)));
            page.put(says("r2",T+M+S,"Tap Publish when you're ready"));for(int i=2;i<30;i+=5){JSONObject found=look(work,page,row(false),T+i*M);assertNull("said with it, not the end",text(found));assertFalse(found.has("end"));}
            JSONObject late=FollowOn.decide(new JSONObject(work.toString()),page,row(false),T+121*M);assertNull(text(late));assertTrue(late.getBoolean("end"));
            page.put(2,at(PublishingTest.entry("published"),"p1",T+M)).put(says("r3",T+31*M,"It's live"));look(work,page,row(false),T+32*M);assertEquals("It's live",text(look(work,page,row(false),T+32*M+10*S)));}
        // Published without another word: "Tap Publish" isn't news by then, whether it was read before or after the card.
        for(boolean together:new boolean[]{true,false}){JSONObject work=replied("r1");JSONArray page=page(mine(),says("r1",T+5*S,"Starting"),at(PublishingTest.entry("pending"),"p1",T+M));if(!together)look(work,page,row(false),T+M+S);
            page.put(says("r2",T+M+2*S,"Tap Publish when you're ready"));look(work,page,row(false),T+2*M);page.put(2,at(PublishingTest.entry("published"),"p1",T+M));
            for(int i=3;i<12;i++)assertNull(text(look(work,page,row(false),T+i*M)));}
        // You wrote something else instead: that's what it works on now.
        JSONObject work=replied("r1");JSONArray page=page(mine(),says("r1",T+5*S,"Starting"),at(PublishingTest.entry("pending"),"p1",T+M));look(work,page,row(false),T+M+S);
        page.put(at(new JSONObject().put("kind","message").put("role","user").put("content","Make it blue first"),"u2",T+2*M)).put(says("r2",T+3*M,"It's blue"));look(work,page,row(false),T+4*M);assertEquals("It's blue",text(look(work,page,row(false),T+4*M+10*S)));
    }
    @Test public void aRequestBeforeTheWordsThatBuzzedStillWaits()throws Exception {
        // The card and its explanation came together, and the reply alert told only the explanation.
        String words="Tap Publish when you're ready";
        for(boolean live:new boolean[]{true,false}){JSONObject work=work();if(live)FollowOn.announced(work,"r1",T+M+S,words,true);else FollowOn.announced(work,"",0,words,true);
            JSONArray page=page(mine(),at(PublishingTest.entry("pending"),"p1",T+M),says("r1",T+M+S,words));
            for(int i=2;i<30;i+=5){JSONObject found=look(work,page,row(false),T+i*M);assertNull("told already",text(found));assertFalse("it waits for you",found.has("end"));}
            page.put(1,at(PublishingTest.entry("published"),"p1",T+M)).put(says("r2",T+31*M,"It's live"));look(work,page,row(false),T+32*M);assertEquals("It's live",text(look(work,page,row(false),T+32*M+10*S)));}
    }
    @Test public void aQuestionOnlyTheUnreadCountToldIsNotItsAnswer()throws Exception {
        for(String preview:new String[]{"Which color?","Which color? — Blue","New message"}){JSONObject work=work();FollowOn.announced(work,"",0,preview,true);
            JSONObject asks=at(new JSONObject().put("kind","send-message").put("message",new JSONObject().put("type","widget").put("widget",new JSONObject().put("prompt","Which color?").put("options",new JSONArray().put(new JSONObject().put("label","Blue").put("value","Blue"))))),"w1",T+M);
            assertNotNull("still shaped as Grok's",BotEvents.entry(asks).optJSONObject("widget"));JSONArray page=page(mine(),asks);
            for(int i=2;i<8;i++)if(FollowOn.read(work,page)){JSONObject found=FollowOn.decide(work,page,row(false),T+i*M);assertNull(preview,text(found));assertFalse(preview,found.has("end"));}
            page.put(at(new JSONObject().put("kind","message").put("role","user").put("content","Blue"),"u2",T+9*M)).put(says("r2",T+10*M,"All done"));look(work,page,row(false),T+11*M);assertEquals(preview,"All done",text(look(work,page,row(false),T+11*M+10*S)));}
    }
    @Test public void itIsOverWhenItsTimeIsUpOrTheWatchRestarted()throws Exception {
        assertFalse(FollowOn.over(work(),1,T+FollowOn.LIMIT_MS));assertTrue(FollowOn.over(work(),1,T+FollowOn.LIMIT_MS+FollowOn.LATE_MS+1));
        assertTrue("restarted",FollowOn.over(work(),2,T+M));assertTrue("the clock went far back",FollowOn.over(work(),1,T-3*60*M));
    }
    @Test public void aBusyChatIsPlacedByTheReplyThatBuzzed()throws Exception {
        JSONObject work=replied("r1");JSONArray page=page(says("r1",T+5*S,"Starting"));for(int i=0;i<48;i++)page.put(agent("t"+i,T+6*S+i,"toAgent","bc-1"));page.put(says("r2",T+M,"All done"));
        assertTrue("your own message is off the page",FollowOn.read(work,page));FollowOn.status(work,"bc-1","done",T+2*M);FollowOn.status(work,"bc-1","done",T+3*M);assertTrue(FollowOn.read(work,page));
        FollowOn.decide(work,page,row(false),T+3*M);assertEquals("All done",text(FollowOn.decide(work,page,row(false),T+3*M+10*S)));
        // Even the reply has scrolled off: by its time, this is all after it.
        work=replied("r0");page.remove(0);assertTrue(FollowOn.read(work,page));assertEquals(1,FollowOn.open(work).size());FollowOn.status(work,"bc-1","done",T+2*M);FollowOn.status(work,"bc-1","done",T+3*M);
        FollowOn.decide(work,page,row(false),T+3*M);assertEquals("All done",text(FollowOn.decide(work,page,row(false),T+3*M+10*S)));
        assertFalse("nothing to place it by",FollowOn.read(work(),page));
    }
    @Test public void entriesWithoutAnIdOrWithTheSameTimeAreCountedOnce()throws Exception {
        JSONObject work=work();JSONObject bare=says("",T+5*S,"Hello");bare.remove("id");JSONArray page=page(mine(),bare);
        for(int i=1;i<4;i++)assertNull("not in the chat either",text(look(work,page,row(true),T+i*M)));
        work=replied("r1");page=page(mine(),says("r1",T+5*S,"Starting"),agent("a1",T+6*S,"toAgent","bc-1"));assertTrue(FollowOn.read(work,page));
        page.put(agent("a2",T+6*S,"toAgent","bc-2"));assertTrue(FollowOn.read(work,page));assertEquals(2,FollowOn.open(work).size());
        for(int i=2;i<4;i++)for(String id:new String[]{"bc-1","bc-2"})FollowOn.status(work,id,"done",T+i*M);assertTrue(FollowOn.read(work,page));assertTrue("not handed out again",FollowOn.open(work).isEmpty());
    }
    @Test public void aPageThatCantBePlacedSaysNothing()throws Exception {
        JSONObject work=work();assertFalse("yesterday's reply",FollowOn.read(work,page(says("old",T-1000*M,"Yesterday's answer"))));assertFalse(FollowOn.read(work,page()));
        JSONArray page=page(says("old",T-1000*M,"Yesterday's answer"),mine());JSONObject found=look(work,page,row(false),T+11*M);assertNull(text(found));
        // Once placed, Grok's own times tell older from newer.
        assertNull(text(look(work,page(says("old",T-1000*M,"Yesterday's answer")),row(false),T+11*M+S)));
        // Alerted by an entry that isn't in the chat yet: not twice, so not yet.
        work=replied("r1");assertFalse(FollowOn.read(work,page(mine())));assertTrue(FollowOn.read(work,page(mine(),says("r1",T+S,"Starting"))));
    }
    @Test public void aFirstReplyAfterTheReplyAlertBuzzesAndIsFollowed()throws Exception {
        JSONObject work=work();JSONArray page=page(mine());assertNull(text(look(work,page,row(true),T+11*M)));
        page.put(says("r1",T+12*M,"I've started"));JSONObject found=look(work,page,row(true),T+13*M);assertEquals("I've started",text(found));assertFalse(found.has("end"));
        assertNull(text(look(work,page,row(true),T+16*M)));page.put(says("r2",T+18*M,"Finished"));look(work,page,row(false),T+19*M);assertEquals("Finished",text(look(work,page,row(false),T+19*M+10*S)));
    }
    @Test public void whatOnlyTheUnreadCountToldIsNotNewsEither()throws Exception {
        JSONObject work=work();FollowOn.announced(work,"",0,"I'm starting on the clock app now and will…",true);
        JSONArray page=page(mine(),says("r1",T+5*S,"I'm starting on the clock app now and will tell you when it is ready"),says("r2",T+6*S,"Done"));
        look(work,page,row(false),T+20*S);assertEquals("Done",text(look(work,page,row(false),T+30*S)));
        // Worded another way in the Bot list: after a few looks, the first reply.
        work=work();FollowOn.announced(work,"",0,"New message",true);page=page(mine(),says("r1",T+5*S,"Hello"));
        assertFalse(FollowOn.read(work,page));assertFalse(FollowOn.read(work,page));assertTrue(FollowOn.read(work,page));assertNull(text(FollowOn.decide(work,page,row(false),T+M)));
        work=work();FollowOn.announced(work,"",0,"I have finished the report",true);page=page(mine(),says("r1",T+5*S,"I have finished the report"),says("r2",T+M,"I have finished the report and uploaded it"));
        look(work,page,row(false),T+2*M);assertEquals("the very words first","I have finished the report and uploaded it",text(look(work,page,row(false),T+2*M+10*S)));
        work=work();FollowOn.announced(work,"",0,"I have finished the report…",true);page=page(mine(),says("r1",T+5*S,"I have finished the report and am uploading it"),says("r2",T+M,"I have finished the report and uploaded it"));
        look(work,page,row(false),T+2*M);assertEquals("the earliest it can be","I have finished the report and uploaded it",text(look(work,page,row(false),T+2*M+10*S)));
        // One the chat has without an id.
        work=work();JSONObject bare=says("",T+5*S,"Starting");bare.remove("id");FollowOn.announced(work,"",0,"Starting",true);page=page(mine(),bare,says("r2",T+M,"All done"));look(work,page,row(false),T+2*M);assertEquals("All done",text(look(work,page,row(false),T+2*M+10*S)));
        // Two messages that start alike are two messages.
        work=replied("r1");page=page(mine(),says("r1",T+5*S,"I have finished the report"),says("r2",T+M,"I have finished the report and uploaded it"));
        look(work,page,row(false),T+2*M);assertEquals("I have finished the report and uploaded it",text(look(work,page,row(false),T+2*M+10*S)));
    }
    @Test public void aRequestBuzzesAtOnceEvenBeforeLaterWords()throws Exception {
        JSONObject work=replied("r1");JSONArray page=page(mine(),says("r1",T+5*S,"Starting"),at(PublishingTest.entry("pending"),"p1",T+20*M),says("r2",T+20*M+S,"Tap Publish when you're ready"));
        JSONObject found=look(work,page,row(true),T+21*M);assertEquals("Publish Orbit clock?",text(found));assertTrue(found.getJSONObject("alert").getBoolean("approval"));assertFalse(found.has("end"));
        JSONObject answered=at(PublishingTest.entry("published"),"p1",T+20*M);
        look(work,page(mine(),answered,says("r2",T+20*M+S,"Tap Publish when you're ready"),says("r3",T+25*M,"It's live")),row(false),T+26*M);
        assertEquals("It's live",text(look(work,page(mine(),answered,says("r2",T+20*M+S,"Tap Publish when you're ready"),says("r3",T+25*M,"It's live")),row(false),T+26*M+10*S)));
    }
    @Test public void readElsewhereOrMutedDoesNotBuzz()throws Exception {
        JSONObject read=row(false).put("hasUnread",false).put("lastViewedAt",T+6*M);JSONArray page=page(mine(),says("r1",T+5*S,"Starting"),says("r2",T+5*M,"Done"));
        JSONObject work=replied("r1");look(work,page,read,T+7*M);JSONObject found=look(work,page,read,T+7*M+10*S);assertNull(text(found));assertTrue(found.getBoolean("end"));
        found=look(replied("r1"),page,row(false).put("notifyOnUpdatesEnabled",false),T+7*M);assertNull(text(found));assertTrue(found.getBoolean("end"));
        // Known to be muted, though Grok can't say how it is just now.
        work=work();FollowOn.prefs(work,row(false).put("notifyOnUpdatesEnabled",false));found=look(work,page,null,T+7*M);assertNull(text(found));assertTrue(found.getBoolean("end"));
        assertEquals("not muted any more","Starting",text(look(work(),page(mine(),says("r1",T+5*S,"Starting")),null,T+7*M)));
    }
    @Test public void twoHoursIsTheLimitAndLateLooksStaySilent()throws Exception {
        JSONArray page=page(mine(),says("r1",T+5*S,"Starting"),says("r2",T+100*M,"Step nine of ten"));
        assertNull("not a moment early",text(look(replied("r1"),page,row(true),T+118*M)));
        JSONObject found=look(replied("r1"),page,row(true),T+121*M);assertEquals("rather than nothing","Step nine of ten",text(found));assertTrue(found.getBoolean("end"));
        found=look(replied("r1"),page,row(true),T+9*60*M);assertNull("a job held back overnight",text(found));assertTrue(found.getBoolean("end"));
        assertEquals(3*M,FollowOn.pause(work(),M,T+10*M));assertEquals(5*M,FollowOn.pause(work(),M,T+20*M));assertEquals(10*M,FollowOn.pause(work(),M,T+60*M));
    }
    @Test public void grokSaysHowAnAgentIsDoing()throws Exception {
        for(String[] said:new String[][]{{"RUNNING","busy"},{"WAITING_FOR_BACKGROUND_WORK","busy"},{"NOT_YET_STARTED","busy"},{"IDLE","done"},{"ERROR","done"},{"ARCHIVED","done"},{"EXPIRED","done"},{"SOMETHING_NEW","unknown"}})
            assertEquals(said[0],said[1],BotAccount.agentState(new JSONObject().put("composer",new JSONObject().put("composer",new JSONObject().put("status","BACKGROUND_COMPOSER_STATUS_FINISHED").put("workflowStatus","CLOUD_AGENT_WORKFLOW_STATUS_"+said[0])))));
        assertEquals("done",BotAccount.agentState(new JSONObject().put("composer",new JSONObject().put("composer",new JSONObject().put("status","BACKGROUND_COMPOSER_STATUS_FINISHED")))));
        assertEquals("unknown",BotAccount.agentState(new JSONObject()));assertEquals("unknown",BotAccount.agentState((JSONObject)null));
    }
    @Test public void wordsAfterAFirstRequestDontReplaceIt()throws Exception {
        JSONObject work=work();FollowOn.announced(work,"p1",T+M,"Publish Orbit clock?",false);
        JSONArray page=page(mine(),at(PublishingTest.entry("pending"),"p1",T+M),says("r1",T+M+S,"Tap Publish when you're ready"));
        JSONObject found=look(work,page,row(false),T+2*M);assertNull("the request still waits",text(found));assertFalse(found.has("end"));
        page=page(mine(),at(PublishingTest.entry("published"),"p1",T+M),says("r1",T+M+S,"Tap Publish when you're ready"),says("r2",T+5*M,"It's live"));
        assertEquals("answered: its first reply comes","It's live",text(look(work,page,row(false),T+5*M+S)));
    }
}
