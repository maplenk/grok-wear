package si.zya.grokwear;

import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class GrokCoreTest {
    static class Memory implements GrokCore.Store {
        JSONObject data=new JSONObject();boolean fail;
        /** The Bot list's own store (GrokCore.roster), shared by every core over this account state. */
        final Memory roster;
        Memory(){this(true);}
        private Memory(boolean account){roster=account?new Memory(false):null;}
        public JSONObject read()throws Exception{return GrokCore.copy(data);}
        public void write(JSONObject v)throws Exception{if(fail)throw new Exception("disk failure");data=GrokCore.copy(v);}
    }
    static GrokCore core(Memory store,GrokCore.Transport transport){return new GrokCore(store,store.roster,transport);}
    static GrokCore core(Memory store,GrokCore.Transport transport,GrokCore.ConfigProvider configs){return new GrokCore(store,store.roster,transport,configs);}
    static JSONObject config()throws Exception{return new JSONObject().put("gatewayUrl","https://box.cursorvm.com")
            .put("gatewayToken","synthetic-token").put("headers",new JSONObject().put("x-anyrun-network-token","synthetic-route"));}
    static final class Fixture {
        Memory mem=new Memory();List<String> calls=new ArrayList<>();JSONObject send=new JSONObject(),thread=new JSONObject(),tail=new JSONObject(),lastSend;
        Exception sendError;GrokCore c;
        Fixture()throws Exception {
            c=GrokCoreTest.core(mem,(cfg,method,body)->{calls.add(method);switch(method){
                case "listAgents":return new JSONObject().put("agents",new JSONArray().put(new JSONObject().put("id","main").put("name","Main Bot")));
                case "sendPrompt":lastSend=new JSONObject(body.toString());if(sendError!=null)throw sendError;return send;
                case "getAgentThread":assertEquals("receipt",body.getString("rootId"));return thread;
                case "getAgentTranscriptTail":return tail;
                case "setAgentUnread":assertEquals("main",body.getString("id"));assertFalse(body.getBoolean("isUnread"));return new JSONObject();
            }throw new AssertionError(method);});
            c.link(config());c.bots();c.select("main");calls.clear();send.put("messageId","receipt");
        }
    }
    static JSONObject entry(String id,String kind,String text)throws Exception{return new JSONObject().put("id",id).put("kind",kind).put("text",text);}
    static JSONObject transcript(JSONObject...entries)throws Exception{return new JSONObject().put("entries",new JSONArray(Arrays.asList(entries)));}

    @Test public void gatewayHeadersSignWithTheCredentialWhenThereIsOne()throws Exception {
        JSONObject legacy=GrokCore.gatewayHeaders(GrokCore.validateConfig(config()));
        assertEquals("Bearer synthetic-token",legacy.getString("Authorization"));assertEquals("synthetic-route",legacy.getString("x-anyrun-network-token"));
        assertFalse(legacy.has("x-sand-gateway-token"));assertEquals(2,legacy.length());
        // Routing headers can't stand in for the sign-in ones.
        JSONObject withCredential=GrokCore.validateConfig(config().put("gatewayCredential","synthetic-credential")
                .put("headers",new JSONObject().put("x-anyrun-port-token","synthetic-port").put("x-sand-gateway-token","routing-says")));
        JSONObject signed=GrokCore.gatewayHeaders(withCredential);
        assertEquals("Bearer synthetic-credential",signed.getString("Authorization"));assertEquals("synthetic-token",signed.getString("x-sand-gateway-token"));
        assertEquals("synthetic-port",signed.getString("x-anyrun-port-token"));assertEquals(3,signed.length());
        assertEquals("synthetic-credential",GrokCore.configKey(withCredential));assertEquals("synthetic-token",GrokCore.configKey(config()));
        for(Object bad:new Object[]{"","a\r\nb",JSONObject.NULL,42}) {
            try{GrokCore.validateConfig(config().put("gatewayCredential",bad));fail(String.valueOf(bad));}catch(Exception expected){}
        }
    }
    @Test public void aBotListReadMeanwhileNeverLosesAMessage()throws Exception {
        // One core merges a changed Bot list while another prepares a message: whichever saves last keeps both.
        Thread merging=Thread.currentThread();java.util.concurrent.CountDownLatch read=new java.util.concurrent.CountDownLatch(1);boolean[] on={false};
        Memory mem=new Memory(){
            @Override public void write(JSONObject v)throws Exception{
                // Held here, between the merge's read and its write, long enough for the other to get in if it can.
                if(on[0]&&Thread.currentThread()==merging){read.countDown();Thread.sleep(300);}
                synchronized(this){super.write(v);}}};
        String[] name={"Main"};GrokCore.Transport grok=(cfg,method,body)->new JSONObject().put("agents",new JSONArray().put(new JSONObject().put("id","main").put("name",name[0])));
        GrokCore app=GrokCoreTest.core(mem,grok),service=GrokCoreTest.core(mem,grok);app.link(config());app.bots();app.select("main");
        String[] id={""};Thread sending=new Thread(()->{try{read.await();id[0]=app.prepare("Hello");}catch(Exception failed){throw new AssertionError(failed);}});
        name[0]="Renamed";on[0]=true;sending.start();service.bots();sending.join(5000);on[0]=false;
        assertEquals("Hello",app.job(id[0]).getString("text"));
    }
    @Test public void whatHappensDuringASendIsKept()throws Exception {
        for(String change:new String[]{"another message","sign out","another account"}){Memory mem=new Memory();GrokCore[] other={null};String[] second={""};
            GrokCore.Transport grok=(cfg,method,body)->{
                if(method.equals("sendPrompt")&&body.getString("prompt").equals("First")){
                    if(change.equals("another message")){other[0].select("two");second[0]=other[0].prepare("Second");}
                    else if(change.equals("sign out"))other[0].unlink();else mem.data.put("profile","someone else").put("jobs",new JSONArray());}
                return method.equals("sendPrompt")?new JSONObject():new JSONObject().put("agents",new JSONArray().put(new JSONObject().put("id","one").put("name","One")).put(new JSONObject().put("id","two").put("name","Two")));};
            GrokCore app=GrokCoreTest.core(mem,grok);other[0]=GrokCoreTest.core(mem,grok);app.link(config());app.bots();app.select("one");
            String first=app.prepare("First");assertEquals(change,"sent",app.submit(first).getString("state"));
            if(change.equals("another message")){assertEquals("sent",app.job(first).getString("state"));assertEquals("Second",app.job(second[0]).getString("text"));assertEquals("two",mem.data.getJSONObject("bot").getString("id"));assertEquals("sent",other[0].submit(second[0]).getString("state"));}
            else if(change.equals("sign out"))assertFalse("not signed in again",mem.data.has("config"));
            else{assertEquals("someone else",mem.data.getString("profile"));assertEquals(0,mem.data.getJSONArray("jobs").length());}}
    }
    @Test public void anOlderCheckNeverUndoesALaterTry()throws Exception {
        // While one core reads the chat for an unconfirmed message, another sends it again: what that came to stays.
        for(boolean lostAgain:new boolean[]{false,true}){Memory mem=new Memory();GrokCore[] other={null};String[] id={""};boolean[] lost={true};int[] sends={0};
            GrokCore.Transport grok=(cfg,method,body)->{
                if(method.equals("sendPrompt")){sends[0]++;
                    // Its own check, by either core, leaves one on its way alone.
                    if(sends[0]>1)assertEquals("submitting",GrokCoreTest.core(mem,null).poll(id[0]).getString("state"));
                    if(lost[0])throw new java.io.IOException("network");return new JSONObject();}
                if(method.equals("getAgentTranscriptTail")){if(sends[0]==1){lost[0]=lostAgain;other[0].retry(id[0]);}
                    return new JSONObject().put("entries",new JSONArray());}
                return new JSONObject().put("agents",new JSONArray().put(new JSONObject().put("id","main").put("name","Main")));};
            GrokCore app=GrokCoreTest.core(mem,grok);other[0]=GrokCoreTest.core(mem,grok);app.link(config());app.bots();app.select("main");
            id[0]=app.prepare("Hello");assertEquals("unknown",app.submit(id[0]).getString("state"));
            long old=System.currentTimeMillis()-GrokCore.GIVE_UP_MS-1000;mem.data.getJSONArray("jobs").getJSONObject(0).put("created",old).put("attempted",old);
            JSONObject seen=app.poll(id[0]);assertEquals(lostAgain?"unknown":"sent",seen.getString("state"));assertEquals(2,seen.getInt("attempts"));
            assertEquals(seen.toString(),other[0].job(id[0]).toString());
            // Grok not having had the first try says nothing about the second.
            assertEquals(seen.getString("state"),app.settle(id[0],1,new GrokCore.Failure("No",true)).getString("state"));}
    }
    @Test public void twoRetriesAtOnceAreOneTry()throws Exception {
        Memory mem=new Memory();GrokCore[] other={null};String[] id={""};int[] sends={0};
        GrokCore.Transport grok=(cfg,method,body)->{if(method.equals("sendPrompt")){sends[0]++;if(sends[0]==2)assertEquals("one on its way isn't sent again","submitting",other[0].retry(id[0]).getString("state"));throw new java.io.IOException("network");}
            return new JSONObject().put("agents",new JSONArray().put(new JSONObject().put("id","main").put("name","Main")));};
        GrokCore app=GrokCoreTest.core(mem,grok);other[0]=GrokCoreTest.core(mem,grok);app.link(config());app.bots();app.select("main");
        id[0]=app.prepare("Hello");app.submit(id[0]);app.retry(id[0]);other[0].retry(id[0]);app.retry(id[0]);other[0].retry(id[0]);
        assertEquals("three in all",3,sends[0]);
    }
    @Test public void lookingAtOneBotSavesNothing()throws Exception {
        Fixture f=new Fixture();String account=f.mem.data.toString(),roster=f.mem.roster.data.toString();f.mem.fail=f.mem.roster.fail=true;
        assertEquals("Main Bot",f.c.rowNow("main").getString("name"));assertNull(f.c.rowNow("other"));
        assertEquals(account,f.mem.data.toString());assertEquals(roster,f.mem.roster.data.toString());
    }
    @Test public void movedGatewayGetsAFreshConfigAndOneRetryLikeTheOfficialClient()throws Exception {
        List<String> calls=new ArrayList<>();int[] stale={0};int[] refusals={1};int[] status={417};List<String> nonces=new ArrayList<>();
        GrokCore.ConfigProvider configs=new GrokCore.ConfigProvider(){
            public JSONObject current(JSONObject root)throws Exception{return root.getJSONObject("config");}
            public void stale(JSONObject config){stale[0]++;}
        };
        GrokCore c=GrokCoreTest.core(new Memory(),(cfg,method,body)->{calls.add(method);
            if(method.equals("sendPrompt"))nonces.add(body.getString("clientNonce"));
            if(refusals[0]-->0)throw new GrokCore.Failure("Grok request failed (HTTP "+status[0]+").",true,"",status[0]);
            if(method.equals("sendPrompt"))return new JSONObject();
            return new JSONObject().put("agents",new JSONArray().put(new JSONObject().put("id","main").put("name","Main")));},configs);
        c.link(config());assertEquals(1,c.bots().length());assertEquals(Arrays.asList("listAgents","listAgents"),calls);assertEquals(1,stale[0]);
        c.select("main");
        refusals[0]=1;String id=c.prepare("Hello");assertEquals("sent",c.submit(id).getString("state"));
        assertEquals(2,nonces.size());assertEquals("The retry reuses the nonce, so the service keeps one copy",nonces.get(0),nonces.get(1));
        assertEquals(2,stale[0]);
        // A refusal that isn't about the config is not retried.
        calls.clear();refusals[0]=1;status[0]=403;
        try{c.bots();fail();}catch(GrokCore.Failure expected){assertEquals(403,expected.status);}
        assertEquals(1,calls.size());assertEquals(2,stale[0]);
    }
    @Test public void restrictCredentialDestinations()throws Exception {
        for(String url:Arrays.asList("http://box.cursorvm.com","https://cursorvm.com.evil.test","https://evil.test/cursor.com","https://user@box.cursorvm.com","https://box.cursorvm.com:444","https://box.cursorvm.com/?token=x","https://box.cursorvm.com/#frag","https://box.cursorvm.com/a/../b")){
            try{GrokCore.validateConfig(config().put("gatewayUrl",url));fail(url);}catch(Exception expected){}
        }
    }
    @Test public void prohibitHeaderInjection()throws Exception {
        for(String key:Arrays.asList("Authorization","Host","Cookie","Content-Length","Proxy-Authorization")){
            try{GrokCore.validateConfig(config().put("headers",new JSONObject().put(key,"x")));fail(key);}catch(Exception expected){}
        }
        try{GrokCore.validateConfig(config().put("headers",new JSONObject().put("x-route","a\r\nb")));fail();}catch(Exception expected){}
    }
    @Test public void sanitizeViewAndExplicitSelection()throws Exception {
        Fixture f=new Fixture();String s=f.c.view().toString();assertFalse(s.contains("synthetic-token"));assertFalse(s.contains("synthetic-route"));
        try{f.c.select("other");fail();}catch(Exception expected){}
        assertFalse(f.c.view().getBoolean("voice"));
    }
    @Test public void groupRecordsCannotBeSelectedAsMainBot()throws Exception {
        Memory m=new Memory();GrokCore c=GrokCoreTest.core(m,(cfg,method,body)->new JSONObject().put("agents",new JSONArray()
                .put(new JSONObject().put("id","group").put("memberAgentIds",new JSONArray().put("member")))
                .put(new JSONObject().put("id","main").put("name","Main"))));
        c.link(config());assertEquals(1,c.bots().length());
        try{c.select("group");fail();}catch(GrokCore.Failure expected){}c.select("main");
    }
    @Test public void singleAgentResponseIsRecognized()throws Exception {
        GrokCore c=GrokCoreTest.core(new Memory(),(cfg,method,body)->new JSONObject().put("agent",new JSONObject().put("agentId","main").put("name","Main")));
        c.link(config());assertEquals(1,c.bots().length());c.select("main");
    }
    @Test public void onlyKnownAvatarIdentifiersSurviveDiscoveryAndSelection()throws Exception {
        Memory memory=new Memory();
        GrokCore c=GrokCoreTest.core(memory,(cfg,method,body)->new JSONObject().put("agents",new JSONArray()
                .put(new JSONObject().put("id","styled").put("name","Styled").put("avatarShape","cloud").put("avatarColor","orange").put("avatarUrl","https://example.invalid/private"))
                .put(new JSONObject().put("id","unknown").put("name","Unknown").put("avatarShape","https://example.invalid/path").put("avatarColor","#123456"))
                .put(new JSONObject().put("id","legacy").put("name","Legacy"))));
        c.link(config());JSONArray bots=c.bots();
        assertEquals("cloud",bots.getJSONObject(0).getString("avatarShape"));
        assertEquals("orange",bots.getJSONObject(0).getString("avatarColor"));
        assertFalse(bots.toString().contains("example.invalid"));
        for(int i=1;i<3;i++){assertFalse(bots.getJSONObject(i).has("avatarShape"));assertFalse(bots.getJSONObject(i).has("avatarColor"));}
        c.select("styled");assertEquals("orange",c.view().getJSONObject("bot").getString("avatarColor"));
        c.select("legacy");assertFalse(c.view().getJSONObject("bot").has("avatarColor"));
    }
    @Test public void runtimeSettingsPrimaryAndPinOrderAreExplicitAndTyped()throws Exception {
        JSONObject settings=new JSONObject().put("mainAgentId","actual-id").put("pinnedAgents",new JSONObject()
            .put("agentIds",new JSONArray().put("second").put("first").put("second")));
        JSONObject result=GrokCore.botPreferences(new JSONObject().put("settings",settings));
        assertEquals("actual-id",result.getString("mainAgentId"));assertEquals("[\"second\",\"first\"]",result.getJSONArray("pinnedAgentIds").toString());
        assertEquals(0,GrokCore.botPreferences(new JSONObject()).length());
        settings.put("mainAgentId","bad\nvalue").getJSONObject("pinnedAgents").put("agentIds",new JSONArray().put(1));
        assertEquals(0,GrokCore.botPreferences(new JSONObject().put("settings",settings)).length());
    }
    @Test public void optionalRosterMetadataStaysTypedBoundedAndNeverInfersPrimary()throws Exception {
        JSONObject known=new JSONObject().put("id","known").put("name","Main Bot")
            .put("hasUnread",true).put("unreadCount",3).put("isRunning",false).put("isRunningTurn",true)
            .put("lastActivityAt",1234).put("lastMessagePreview","Hello\n  world\t!")
            .put("avatarDataUrl","data:image/png;base64,AQID").put("isPrimary",true).put("pinnedAtMs",3);
        JSONObject invalid=new JSONObject().put("id","invalid").put("hasUnread","true")
            .put("isRunning",1).put("unreadCount",-1).put("lastViewedAt",1.5)
            .put("lastMessagePreview",new JSONObject().put("text","secret"))
            .put("avatarDataUrl","data:image/svg+xml;base64,AQID");
        GrokCore core=GrokCoreTest.core(new Memory(),(cfg,method,body)->new JSONObject().put("agents",new JSONArray()
            .put(known).put(invalid).put(new JSONObject().put("id","missing"))));
        core.link(config());JSONArray rows=core.bots();JSONObject row=rows.getJSONObject(0);
        assertTrue(row.getBoolean("hasUnread"));assertEquals(3,row.getInt("unreadCount"));
        assertFalse(row.getBoolean("isRunning"));assertTrue(row.getBoolean("isRunningTurn"));
        assertEquals("Hello world !",row.getString("lastMessagePreview"));assertEquals(1234,row.getLong("lastActivityAt"));
        assertEquals("data:image/png;base64,AQID",row.getString("avatarDataUrl"));
        assertFalse(row.has("isPrimary"));assertFalse(row.has("pinnedAtMs"));
        for(int i=1;i<3;i++)for(String key:Arrays.asList("hasUnread","isRunning","unreadCount","lastViewedAt","lastMessagePreview","avatarDataUrl"))
            assertFalse(rows.getJSONObject(i).has(key));
        core.select("known");assertTrue(core.view().getJSONObject("bot").getBoolean("hasUnread"));
    }
    @Test public void unreadThreadsCountAsUnreadLikeTheOfficialBadge()throws Exception {
        assertTrue(GrokCore.rosterRow(new JSONObject().put("id","a").put("hasUnread",false).put("unreadCount",0).put("unreadThreadCount",2),0).getBoolean("hasUnread"));
        assertTrue("no flag at all",GrokCore.rosterRow(new JSONObject().put("id","a").put("unreadThreadCount",1),0).getBoolean("hasUnread"));
        JSONObject read=GrokCore.rosterRow(new JSONObject().put("id","a").put("hasUnread",false).put("unreadThreadCount",0),0);
        assertFalse(read.getBoolean("hasUnread"));assertEquals("the chat's own count stays its own",0,GrokCore.rosterRow(new JSONObject().put("id","a").put("unreadCount",0).put("unreadThreadCount",3),0).getInt("unreadCount"));
        assertFalse("not a number",GrokCore.rosterRow(new JSONObject().put("id","a").put("unreadThreadCount","2"),0).has("hasUnread"));
    }
    @Test public void aBotWaitingForYouIsKeptAsAFlagOnly()throws Exception {
        JSONObject waiting=GrokCore.rosterRow(new JSONObject().put("id","a").put("awaitingUserResponse",new JSONObject().put("reason","Approval needed: call Luigi's")
            .put("reasonCopy",new JSONObject().put("kind","auto_review_approval"))),0);
        assertTrue(waiting.getBoolean("awaiting"));assertFalse("never its words",waiting.toString().contains("Luigi"));assertFalse(waiting.has("awaitingUserResponse"));
        assertFalse("null while it isn't waiting",GrokCore.rosterRow(new JSONObject().put("id","a").put("awaitingUserResponse",JSONObject.NULL),0).has("awaiting"));
        assertFalse(GrokCore.rosterRow(new JSONObject().put("id","a").put("awaitingUserResponse","yes"),0).has("awaiting"));
        assertFalse(GrokCore.rosterRow(new JSONObject().put("id","a").put("awaiting","true"),0).has("awaiting"));
        assertTrue("a server row's state says it as a flag",GrokCore.rosterRow(new JSONObject().put("id","a").put("awaiting",true),0).getBoolean("awaiting"));
    }
    @Test public void verifiedOwnershipSessionAndNativeMissingDefaultSurviveDiscovery()throws Exception {
        GrokCore core=GrokCoreTest.core(new Memory(),(cfg,method,body)->new JSONObject().put("agents",new JSONArray()
            .put(new JSONObject().put("id","owner").put("name","Owner"))
            .put(new JSONObject().put("id","teammate").put("name","Teammate").put("viewerIsOwner",false).put("viewerSessionId","dm:known"))
            .put(new JSONObject().put("id","bad-bool").put("viewerIsOwner","true"))
            .put(new JSONObject().put("id","bad-session").put("viewerIsOwner",false).put("viewerSessionId","bad\n\nvalue"))));
        core.link(config());JSONArray bots=core.bots();assertTrue(bots.getJSONObject(0).getBoolean("viewerIsOwner"));
        assertFalse(bots.getJSONObject(1).getBoolean("viewerIsOwner"));assertEquals("dm:known",bots.getJSONObject(1).getString("viewerSessionId"));
        assertTrue(bots.getJSONObject(2).getBoolean("viewerMetadataInvalid"));assertFalse(bots.getJSONObject(2).getBoolean("viewerIsOwner"));
        assertTrue(bots.getJSONObject(3).getBoolean("viewerMetadataInvalid"));assertFalse(bots.getJSONObject(3).has("viewerSessionId"));
        core.select("teammate");assertEquals("dm:known",core.view().getJSONObject("bot").getString("viewerSessionId"));
    }
    static JSONObject pinned(Object ids)throws Exception {
        JSONObject pins=new JSONObject();if(ids!=null)pins.put("agentIds",ids);
        return new JSONObject().put("settings",new JSONObject().put("mainAgentId","main").put("pinnedAgents",pins));
    }
    @Test public void pinningAppendsAndUnpinningRemovesWithoutTouchingOtherPins()throws Exception {
        JSONArray stored=new JSONArray().put("b").put("main").put("c");
        assertEquals("[\"b\",\"main\",\"c\",\"d\"]",GrokCore.withPin(pinned(stored),"d",true).toString());
        assertEquals("Pinning an already pinned Bot keeps the order","[\"b\",\"main\",\"c\"]",GrokCore.withPin(pinned(stored),"main",true).toString());
        assertEquals("[\"b\",\"c\"]",GrokCore.withPin(pinned(stored),"main",false).toString());
        assertEquals("[\"b\",\"main\",\"c\"]",GrokCore.withPin(pinned(stored),"x",false).toString());
        assertEquals("Connect JSON leaves out an empty list","[\"d\"]",GrokCore.withPin(pinned(null),"d",true).toString());
        assertEquals("[\"d\"]",GrokCore.withPin(new JSONObject(),"d",true).toString());
    }
    @Test public void unreadablePinListsAreNeverWrittenBack()throws Exception {
        assertNull(GrokCore.withPin(pinned(new JSONArray().put("b").put(3)),"d",true));
        assertNull(GrokCore.withPin(pinned(new JSONArray().put("b\nc")),"d",true));
        assertNull(GrokCore.withPin(pinned("b"),"d",true));
        assertNull(GrokCore.withPin(pinned(new JSONArray()),"",true));
    }
    @Test public void storedPinsComeFromTheServerReply()throws Exception {
        JSONArray sent=new JSONArray().put("b").put("d");
        JSONObject prefs=GrokCore.storedPins(pinned(new JSONArray().put("b")),new JSONObject().put("settings",new JSONObject().put("pinnedAgents",new JSONObject().put("agentIds",sent))),sent);
        assertEquals("[\"b\",\"d\"]",prefs.getJSONArray("pinnedAgentIds").toString());assertEquals("main",prefs.getString("mainAgentId"));
        JSONObject cleared=GrokCore.storedPins(pinned(new JSONArray().put("b")),new JSONObject().put("settings",new JSONObject().put("pinnedAgents",new JSONObject())),new JSONArray());
        assertEquals(0,cleared.getJSONArray("pinnedAgentIds").length());
        try{GrokCore.storedPins(pinned(null),new JSONObject().put("settings",new JSONObject()),sent);fail("A reply without the list was not stored");}
        catch(GrokCore.Failure expected){}
    }
    @Test public void botVoiceSettingsSurviveDiscoveryNormalizedLikeTheOfficialApps()throws Exception {
        GrokCore core=GrokCoreTest.core(new Memory(),(cfg,method,body)->new JSONObject().put("agents",new JSONArray()
            .put(new JSONObject().put("id","custom").put("voiceId","ara").put("voiceSpeed",1.3).put("voiceLanguage","hi"))
            .put(new JSONObject().put("id","text-speed").put("voiceSpeed","0.6").put("voiceLanguage","auto"))
            .put(new JSONObject().put("id","bad").put("voiceId","bad voice\n").put("voiceSpeed",-2).put("voiceLanguage","not a language"))));
        core.link(config());JSONArray bots=core.bots();
        JSONObject custom=bots.getJSONObject(0);assertEquals("ara",custom.getString("voiceId"));assertEquals(1.25,custom.getDouble("voiceSpeed"),0);assertEquals("hi",custom.getString("voiceLanguage"));
        JSONObject text=bots.getJSONObject(1);assertEquals(.5,text.getDouble("voiceSpeed"),0);assertFalse(text.has("voiceLanguage"));
        JSONObject bad=bots.getJSONObject(2);assertFalse(bad.has("voiceId"));assertFalse(bad.has("voiceSpeed"));assertFalse(bad.has("voiceLanguage"));
    }
    @Test public void botRoleLineSurvivesDiscoverySingleLineAndBounded()throws Exception {
        String longTitle=new String(new char[81]).replace('\0','x');
        GrokCore core=GrokCoreTest.core(new Memory(),(cfg,method,body)->new JSONObject().put("agents",new JSONArray()
            .put(new JSONObject().put("id","ops").put("title","Platform\n  ops"))
            .put(new JSONObject().put("id","long").put("title",longTitle))
            .put(new JSONObject().put("id","none"))));
        core.link(config());JSONArray bots=core.bots();
        assertEquals("Platform ops",bots.getJSONObject(0).getString("title"));
        assertFalse(bots.getJSONObject(1).has("title"));assertFalse(bots.getJSONObject(2).has("title"));
    }
    @Test public void harnessSurvivesDiscoveryOnlyWhenWellFormed()throws Exception {
        GrokCore core=GrokCoreTest.core(new Memory(),(cfg,method,body)->new JSONObject().put("agents",new JSONArray()
            .put(new JSONObject().put("id","temporal").put("harness","temporal"))
            .put(new JSONObject().put("id","bad").put("harness","Temporal\nx"))
            .put(new JSONObject().put("id","none"))));
        core.link(config());JSONArray bots=core.bots();
        assertEquals("temporal",bots.getJSONObject(0).getString("harness"));assertTrue(CallHandoff.applies(bots.getJSONObject(0)));
        assertFalse(bots.getJSONObject(1).has("harness"));assertFalse(bots.getJSONObject(2).has("harness"));
        core.select("temporal");assertEquals("temporal",core.view().getJSONObject("bot").getString("harness"));
    }
    @Test public void rosterRefreshUpdatesPreviouslySelectedMetadataAndRemovesMissingBot()throws Exception {
        Memory memory=new Memory();JSONObject[] reply={new JSONObject().put("agents",new JSONArray().put(new JSONObject().put("id","main").put("name","Initial")))};
        GrokCore core=GrokCoreTest.core(memory,(cfg,method,body)->reply[0]);core.link(config());core.bots();core.select("main");
        memory.data.getJSONObject("bot").remove("viewerIsOwner"); // old installed selection before ownership was retained
        reply[0]=new JSONObject().put("agents",new JSONArray().put(new JSONObject().put("id","main").put("name","Updated").put("viewerIsOwner",false).put("viewerSessionId","dm:updated")));
        core.bots();JSONObject selected=core.view().getJSONObject("bot");assertEquals("main",selected.getString("id"));assertEquals("Updated",selected.getString("name"));assertFalse(selected.getBoolean("viewerIsOwner"));assertEquals("dm:updated",selected.getString("viewerSessionId"));
        reply[0]=new JSONObject().put("agents",new JSONArray());core.bots();assertTrue(core.view().isNull("bot"));
    }
    @Test public void cacheBotAndPersistBeforeSending()throws Exception {
        Fixture f=new Fixture();String id=f.c.prepare("hello");assertEquals("prepared",f.c.job(id).getString("state"));assertTrue(f.calls.isEmpty());
        assertEquals("sent",f.c.submit(id).getString("state"));assertEquals(Collections.singletonList("sendPrompt"),f.calls);
        f.c.submit(id);assertEquals(1,f.calls.size());
    }
    @Test public void diskFailurePreventsTransmission()throws Exception {
        Fixture f=new Fixture();String id=f.c.prepare("hello");f.mem.fail=true;
        try{f.c.submit(id);fail();}catch(Exception expected){}assertTrue(f.calls.isEmpty());
    }
    @Test public void crashDuringSubmitNeverResends()throws Exception {
        Fixture f=new Fixture();String id=f.c.prepare("hello");f.mem.data.getJSONArray("jobs").getJSONObject(0).put("state","submitting");
        f.c.submit(id);assertTrue(f.calls.isEmpty());f.c.poll(id);assertEquals("unknown",f.c.job(id).getString("state"));assertFalse(f.calls.contains("sendPrompt"));
    }
    @Test public void cancelledAdmissionNeverSendsOrRetries()throws Exception {
        Fixture f=new Fixture();String id=f.c.prepare("hello");
        assertEquals("failed",f.c.submit(id,()->false).getString("state"));
        f.c.submit(id,()->true);assertTrue(f.calls.isEmpty());
    }
    @Test public void admissionIsCheckedAfterDurableWrite()throws Exception {
        Fixture f=new Fixture();String id=f.c.prepare("hello");
        f.c.submit(id,()->{assertEquals("submitting",f.mem.data.optJSONArray("jobs").optJSONObject(0).optString("state"));return false;});
        assertTrue(f.calls.isEmpty());
    }
    @Test public void changedBotInvalidatesReview()throws Exception {
        Fixture f=new Fixture();String profile=f.c.view().getString("profile");
        f.mem.data.put("bot",new JSONObject().put("id","other").put("name","Other"));
        try{f.c.prepare("hello",profile,"main");fail();}catch(GrokCore.Failure expected){}
        assertTrue(f.calls.isEmpty());assertEquals(0,f.c.view().getJSONArray("jobs").length());
    }
    @Test public void relinkInvalidatesReviewEvenForSameBotId()throws Exception {
        Fixture f=new Fixture();String profile=f.c.view().getString("profile");
        f.c.unlink();f.c.link(config());f.c.bots();f.c.select("main");f.calls.clear();
        try{f.c.prepare("hello",profile,"main");fail();}catch(GrokCore.Failure expected){}
        assertTrue(f.calls.isEmpty());
    }
    @Test public void markReadSendsTheOfficialOpAndClearsTheSavedBadge()throws Exception {
        Fixture f=new Fixture();JSONObject root=f.mem.data;
        f.mem.roster.data.getJSONArray("candidates").getJSONObject(0).put("hasUnread",true).put("unreadCount",3);root.getJSONObject("bot").put("hasUnread",true).put("unreadCount",3);
        f.c.markRead("main");assertEquals(Collections.singletonList("setAgentUnread"),f.calls);
        JSONObject row=f.mem.roster.data.getJSONArray("candidates").getJSONObject(0);assertFalse(row.getBoolean("hasUnread"));assertEquals(0,row.getInt("unreadCount"));
        assertEquals(0,f.mem.data.getJSONObject("bot").getInt("unreadCount"));
    }
    @Test public void emptyOrAcceptedReplyMeansSent()throws Exception {
        Fixture f=new Fixture();f.send=new JSONObject();String id=f.c.prepare("hello");assertEquals("sent",f.c.submit(id).getString("state"));
        f.c.submit(id);assertEquals(1,f.calls.size());
        Fixture g=new Fixture();g.send=new JSONObject().put("accepted",true);assertEquals("sent",g.c.submit(g.c.prepare("hello")).getString("state"));
    }
    @Test public void sendBodyMatchesTheOfficialMobileClient()throws Exception {
        Fixture f=new Fixture();String id=f.c.prepare("  Use three sentences  ");JSONObject job=f.c.job(id);f.c.submit(id);
        assertEquals("main",f.lastSend.getString("agentId"));assertEquals("Use three sentences",f.lastSend.getString("prompt"));
        assertEquals(job.getString("nonce"),f.lastSend.getString("clientNonce"));assertEquals("mobile",f.lastSend.getString("source"));
        assertEquals("Typed in the chat, as Android 1.17.0 labels its composer","chat",f.lastSend.getString("sendSource"));
        assertEquals(job.getLong("created"),f.lastSend.getLong("firstSentAtMs"));assertFalse(f.lastSend.has("sessionId"));
        JSONObject root=f.mem.data;root.getJSONObject("bot").put("viewerIsOwner",false).put("viewerSessionId","dm:viewer");
        f.c.submit(f.c.prepare("Team question"));assertEquals("dm:viewer",f.lastSend.getString("sessionId"));
    }
    @Test public void timeoutAndRejectedAreDifferent()throws Exception {
        Fixture f=new Fixture();f.sendError=new java.io.IOException("network");String id=f.c.prepare("hello");assertEquals("unknown",f.c.submit(id).getString("state"));
        Fixture g=new Fixture();g.sendError=new GrokCore.Failure("Denied",true);assertEquals("failed",g.c.submit(g.c.prepare("hello")).getString("state"));
    }
    @Test public void onlyAnUnconfirmedMessageBlocksTheNext()throws Exception {
        Fixture f=new Fixture();f.c.submit(f.c.prepare("first"));f.c.submit(f.c.prepare("second"));assertEquals(2,f.calls.size());
        f.sendError=new java.io.IOException("network");f.c.submit(f.c.prepare("third"));
        try{f.c.prepare("fourth");fail();}catch(GrokCore.Failure expected){}assertEquals(3,f.calls.size());
    }
    static JSONObject storedJob(Fixture f,String id)throws Exception {
        JSONArray jobs=f.mem.data.getJSONArray("jobs");
        for(int i=0;i<jobs.length();i++)if(id.equals(jobs.getJSONObject(i).getString("id")))return jobs.getJSONObject(i);
        throw new AssertionError(id);
    }
    @Test public void aStuckMessageOnlyBlocksItsOwnBot()throws Exception {
        Fixture f=new Fixture();f.sendError=new java.io.IOException("network");String stuck=f.c.prepare("first");f.c.submit(stuck);
        try{f.c.prepare("same Bot");fail();}catch(GrokCore.Failure expected){assertTrue(expected.getMessage().contains("this Bot"));}
        storedJob(f,stuck).put("botId","other");
        f.sendError=null;assertEquals("sent",f.c.submit(f.c.prepare("this Bot is free")).getString("state"));
        assertEquals("unknown",f.c.job(stuck).getString("state"));
    }
    @Test public void anUnconfirmedMessageGivesUpTenMinutesAfterItsLastAttempt()throws Exception {
        Fixture f=new Fixture();f.sendError=new java.io.IOException("network");String stuck=f.c.prepare("hello");f.c.submit(stuck);
        long old=System.currentTimeMillis()-GrokCore.GIVE_UP_MS-1000;
        storedJob(f,stuck).put("created",old);
        try{f.c.prepare("a retry moments ago still counts");fail();}catch(GrokCore.Failure expected){}
        storedJob(f,stuck).put("attempted",old);
        JSONObject shown=f.c.messages("main").getJSONObject(0);
        assertEquals("failed",shown.getString("state"));assertTrue(shown.getBoolean("unconfirmed"));assertFalse(shown.has("resend"));
        assertEquals("hello",shown.getString("text"));assertEquals(GrokCore.COULD_NOT_CONFIRM,shown.getString("notice"));
        f.c.retry(stuck);f.c.poll(stuck);assertEquals("Never sent again on its own",1,Collections.frequency(f.calls,"sendPrompt"));
        f.sendError=null;assertEquals("sent",f.c.submit(f.c.prepare("next")).getString("state"));
    }
    @Test public void aPollThatStillFindsNothingGivesUpOnceTimeIsUp()throws Exception {
        Fixture f=new Fixture();f.sendError=new java.io.IOException("network");String stuck=f.c.prepare("hello");f.c.submit(stuck);
        f.tail=transcript();assertEquals("unknown",f.c.poll(stuck).getString("state"));
        long old=System.currentTimeMillis()-GrokCore.GIVE_UP_MS-1000;storedJob(f,stuck).put("created",old).put("attempted",old);
        assertEquals("failed",f.c.poll(stuck).getString("state"));
    }
    @Test public void aMessageLeftPreparedIsNotSentAndOnlyATapSendsIt()throws Exception {
        Fixture f=new Fixture();String left=f.c.prepare("hello");
        storedJob(f,left).put("created",System.currentTimeMillis()-GrokCore.GIVE_UP_MS-1000);
        JSONObject shown=f.c.messages("main").getJSONObject(0);
        assertEquals("failed",shown.getString("state"));assertTrue(shown.getBoolean("resend"));assertTrue(f.calls.isEmpty());
        f.c.submit(left);assertTrue("submit never sends a settled message",f.calls.isEmpty());
        assertEquals("sent",f.c.retry(left).getString("state"));assertEquals(1,Collections.frequency(f.calls,"sendPrompt"));
    }
    @Test public void unknownConfirmsOnlyFromItsOwnNonceAndTextAndNeverResends()throws Exception {
        Fixture f=new Fixture();f.sendError=new java.io.IOException("network");String id=f.c.prepare("hello");f.c.submit(id);String nonce=f.c.job(id).getString("nonce");
        f.tail=transcript(entry("u","message","hello").put("clientNonce","other"));assertEquals("unknown",f.c.poll(id).getString("state"));
        f.tail=transcript(entry("u","message","different").put("clientNonce",nonce));assertEquals("unknown",f.c.poll(id).getString("state"));
        f.tail=transcript(entry("u","message","hello").put("clientNonce",nonce));assertEquals("sent",f.c.poll(id).getString("state"));
        assertEquals(1,Collections.frequency(f.calls,"sendPrompt"));
    }
    @Test public void ambiguousEchoDoesNotConfirm()throws Exception {
        JSONObject j=new JSONObject().put("nonce","n").put("text","hello");
        assertFalse(GrokCore.echoed(transcript(entry("a","message","hello").put("clientNonce","n"),entry("b","message","hello").put("clientNonce","n")),j));
        assertFalse(GrokCore.echoed(transcript(entry("a","send-message","hello").put("clientNonce","n")),j));
    }
    @Test public void retryReusesTheNonceOnlyWhileUnconfirmedAndAtMostThreeTimes()throws Exception {
        Fixture f=new Fixture();f.sendError=new java.io.IOException("network");String id=f.c.prepare("hello");f.c.submit(id);String nonce=f.lastSend.getString("clientNonce");
        f.c.retry(id);assertEquals(nonce,f.lastSend.getString("clientNonce"));f.c.retry(id);f.c.retry(id);
        assertEquals("Three attempts at most",3,Collections.frequency(f.calls,"sendPrompt"));
        f.sendError=null;Fixture g=new Fixture();String sent=g.c.prepare("ok");g.c.submit(sent);g.c.retry(sent);assertEquals(1,g.calls.size());
    }
    @Test public void grokSendStatusSettlesAnUnconfirmedMessageWithoutSending()throws Exception {
        Fixture f=new Fixture();f.sendError=new java.io.IOException("network");
        String id=f.c.prepare("hello");f.c.submit(id);JSONObject sent=f.c.settle(id,null);
        assertEquals("sent",sent.getString("state"));assertEquals("Sent",sent.getString("notice"));
        assertEquals("settled once",sent.toString(),f.c.settle(id,new GrokCore.Failure("No",true)).toString());
        String refused=f.c.prepare("two");f.c.submit(refused);JSONObject no=f.c.settle(refused,new GrokCore.Failure("Grok refused the message. Nothing was sent.",true));
        assertEquals("failed",no.getString("state"));assertEquals("Grok refused the message. Nothing was sent.",no.getString("notice"));assertFalse(no.has("resend"));
        f.c.retry(refused);assertEquals("a refused message isn't sent again",2,Collections.frequency(f.calls,"sendPrompt"));
        assertEquals("only an unconfirmed message settles","prepared",f.c.settle(f.c.prepare("three"),null).getString("state"));
    }
    @Test public void aMessageGrokNeverGotIsSentAgainOnlyByTheUserWithItsNonce()throws Exception {
        Fixture f=new Fixture();f.sendError=new java.io.IOException("network");String id=f.c.prepare("hello");f.c.submit(id);String nonce=f.lastSend.getString("clientNonce");
        JSONObject lost=f.c.settle(id,new GrokCore.Failure("Grok never got this message. Nothing was sent.",true,GrokCore.NOT_RECEIVED));
        assertEquals("failed",lost.getString("state"));assertTrue(lost.getBoolean("resend"));
        assertEquals(1,Collections.frequency(f.calls,"sendPrompt"));
        f.c.delete(f.c.prepare("next")); // Not sent doesn't hold up the next message.
        f.sendError=null;JSONObject again=f.c.retry(id);
        assertEquals("sent",again.getString("state"));assertEquals(nonce,f.lastSend.getString("clientNonce"));assertFalse(again.has("resend"));
        assertEquals(2,Collections.frequency(f.calls,"sendPrompt"));
        f.c.retry(id);assertEquals("sent, so never again",2,Collections.frequency(f.calls,"sendPrompt"));
    }
    @Test public void unlinkSeparatesAccountsAndDeletesInbox()throws Exception {
        Fixture f=new Fixture();String id=f.c.prepare("private old text");f.c.unlink();f.c.link(config());
        assertFalse(f.c.view().toString().contains("private old text"));assertNull(f.c.view().optJSONObject("bot"));
        try{f.c.submit(id);fail();}catch(Exception expected){}assertTrue(f.calls.isEmpty());
    }
    @Test public void replacingConnectionNeedsUnlink()throws Exception {
        Fixture f=new Fixture();try{f.c.link(config());fail();}catch(GrokCore.Failure expected){}assertEquals("Main Bot",f.c.view().getJSONObject("bot").getString("name"));
    }
    @Test public void secretNetworkErrorsNeverReachUi()throws Exception {
        Fixture f=new Fixture();f.sendError=new Exception("synthetic-token");String id=f.c.prepare("hello");assertFalse(f.c.submit(id).toString().contains("synthetic-token"));
        assertFalse(GrokCore.safe(new Exception("sensitive")).contains("sensitive"));
    }
    @Test public void inboxDeleteDoesNotSendRemoteAction()throws Exception {
        Fixture f=new Fixture();String id=f.c.prepare("hello");f.c.delete(id);assertEquals(0,f.c.view().getJSONArray("jobs").length());assertTrue(f.calls.isEmpty());
    }
    @Test public void encryptedStoreDraftSurvivesCoreRecreationWithoutEnteringView()throws Exception {
        Fixture f=new Fixture();f.c.saveDraft("private draft",true);
        GrokCore recreated=GrokCoreTest.core(f.mem,f.c.transport);
        assertEquals("private draft",recreated.draft().getString("text"));
        assertTrue(recreated.draft().getBoolean("gateway"));
        assertFalse(recreated.view().toString().contains("private draft"));
        recreated.unlink();assertEquals("",recreated.draft().getString("text"));
    }
    @Test public void preparationAtomicallyClearsOnlyMatchingGatewayDraft()throws Exception {
        Fixture f=new Fixture();f.c.saveDraft("hello",true);f.c.prepare("hello");
        assertEquals("",f.c.draft().getString("text"));
        Fixture g=new Fixture();g.c.saveDraft("hello",false);g.c.prepare("hello");
        assertEquals("hello",g.c.draft().getString("text"));
    }
    @Test public void browserLinkIsIdempotentOnlyForSameAccountAndLogin()throws Exception {
        Memory m=new Memory();GrokCore c=GrokCoreTest.core(m,(a,b,d)->new JSONObject());
        c.linkBrowser(config(),"account","login");String profile=c.view().getString("profile");
        c.saveDraft("keep",true);c.linkBrowser(config(),"account","login");
        assertEquals(profile,c.view().getString("profile"));assertEquals("keep",c.draft().getString("text"));
        try{c.linkBrowser(config(),"other","login");fail();}catch(GrokCore.Failure expected){}
        try{c.linkBrowser(config(),"account","new-login");fail();}catch(GrokCore.Failure expected){}
    }
    @Test public void firstLinkPreservesUnsentDraftButRelinkDoesNotCarryOldAccountData()throws Exception {
        for(boolean browser:new boolean[]{true,false}) {
            GrokCore c=GrokCoreTest.core(new Memory(),(a,b,d)->new JSONObject());
            c.saveDraft("review me",true);
            if(browser)c.linkBrowser(config(),"account","login");else c.link(config());
            assertEquals("review me",c.draft().getString("text"));
            c.unlink();c.link(config());assertEquals("",c.draft().getString("text"));
        }
    }
    @Test public void cancellationDuringCredentialRenewalPreventsSend()throws Exception {
        Fixture f=new Fixture();boolean[] admitted={true};
        GrokCore c=GrokCoreTest.core(f.mem,f.c.transport,root->{admitted[0]=false;return root.getJSONObject("config");});
        String id=c.prepare("hello");assertEquals("failed",c.submit(id,()->admitted[0]).getString("state"));
        assertTrue(f.calls.isEmpty());
    }
    @Test public void refusedRenewalNeverUsesStaleGatewayOrRepeatsPrompt()throws Exception {
        Fixture f=new Fixture();GrokCore c=GrokCoreTest.core(f.mem,f.c.transport,root->{throw new GrokCore.Failure("Relink",true);});
        String id=c.prepare("hello");assertEquals("failed",c.submit(id).getString("state"));c.submit(id);
        assertTrue(f.calls.isEmpty());
    }
    @Test public void refusedPollStopsBackgroundObservationWithoutChangingDelivery()throws Exception {
        Fixture f=new Fixture();f.sendError=new java.io.IOException("network");String id=f.c.prepare("hello");f.c.submit(id);f.calls.clear();
        GrokCore c=GrokCoreTest.core(f.mem,f.c.transport,root->{throw new GrokCore.Failure("Relink",true);});
        JSONObject result=c.poll(id);assertEquals("unknown",result.getString("state"));
        assertTrue(result.getBoolean("polling_finished"));assertTrue(result.getBoolean("poll_error"));assertEquals("Relink",result.getString("notice"));assertTrue(f.calls.isEmpty());
    }
    @Test public void malformedRefreshedConfigStopsBeforeGatewayAndAutomaticPolling()throws Exception {
        Fixture f=new Fixture();f.sendError=new java.io.IOException("network");String waiting=f.c.prepare("first");f.c.submit(waiting);f.calls.clear();
        GrokCore c=GrokCoreTest.core(f.mem,f.c.transport,root->config().put("gatewayUrl","https://bad host.cursorvm.com"));
        assertTrue(c.poll(waiting).getBoolean("polling_finished"));assertTrue(f.calls.isEmpty());
        Fixture g=new Fixture();GrokCore submit=GrokCoreTest.core(g.mem,g.c.transport,root->{throw new java.io.IOException("private-details");});
        JSONObject failed=submit.submit(submit.prepare("hello"));assertEquals("failed",failed.getString("state"));
        assertFalse(failed.toString().contains("private-details"));assertTrue(g.calls.isEmpty());
    }
    @Test public void hiddenFromSidebarCarriesThroughRosterSavedListAndClientStateBody()throws Exception {
        // Server field, gateway field, missing, and malformed values all normalize to a boolean.
        assertTrue(GrokCore.rosterRow(new JSONObject().put("id","a").put("name","A").put("hiddenFromSidebar",true),0).getBoolean("hiddenFromSidebar"));
        assertFalse(GrokCore.rosterRow(new JSONObject().put("id","a").put("name","A").put("hiddenFromSidebar",false),0).getBoolean("hiddenFromSidebar"));
        assertTrue(GrokCore.rosterRow(new JSONObject().put("id","a").put("name","A").put("isHiddenFromSidebar",true),0).getBoolean("hiddenFromSidebar"));
        assertFalse(GrokCore.rosterRow(new JSONObject().put("id","a").put("name","A").put("isHiddenFromSidebar",false),0).getBoolean("hiddenFromSidebar"));
        assertFalse(GrokCore.rosterRow(new JSONObject().put("id","a").put("name","A"),0).getBoolean("hiddenFromSidebar"));
        assertFalse(GrokCore.rosterRow(new JSONObject().put("id","a").put("name","A").put("hiddenFromSidebar","true"),0).getBoolean("hiddenFromSidebar"));
        assertFalse(GrokCore.rosterRow(new JSONObject().put("id","a").put("name","A").put("isHiddenFromSidebar",1),0).getBoolean("hiddenFromSidebar"));
        assertFalse(GrokCore.rosterRow(new JSONObject().put("id","a").put("name","A").put("hiddenFromSidebar",JSONObject.NULL),0).getBoolean("hiddenFromSidebar"));
        // Explicit hiddenFromSidebar wins over isHiddenFromSidebar; malformed hiddenFromSidebar falls back.
        assertFalse(GrokCore.rosterRow(new JSONObject().put("id","a").put("name","A").put("hiddenFromSidebar",false).put("isHiddenFromSidebar",true),0).getBoolean("hiddenFromSidebar"));
        assertTrue(GrokCore.rosterRow(new JSONObject().put("id","a").put("name","A").put("hiddenFromSidebar","bad").put("isHiddenFromSidebar",true),0).getBoolean("hiddenFromSidebar"));
        // Saved list, RosterIndex, summary, and saveHidden keep it in sync.
        Memory mem=new Memory(),summaryMem=new Memory();
        GrokCore c=new GrokCore(mem,mem.roster,summaryMem,(cfg,m,b)->new JSONObject().put("agents",new JSONArray()
            .put(new JSONObject().put("id","srv").put("name","Server").put("harness","temporal").put("hiddenFromSidebar",true))
            .put(new JSONObject().put("id","box").put("name","Box").put("harness","box").put("isHiddenFromSidebar",true))),
            root->root.getJSONObject("config"));
        c.linkBrowser(config(),"acc","gen");c.bots();c.select("srv");
        JSONObject cached=c.cachedRoster("acc","gen");
        assertTrue(cached.getJSONArray("bots").getJSONObject(0).getBoolean("hiddenFromSidebar"));
        assertTrue(cached.getJSONArray("bots").getJSONObject(1).getBoolean("hiddenFromSidebar"));
        assertTrue(c.rosterIndex("acc","gen").byId.get("srv").getBoolean("hiddenFromSidebar"));
        assertTrue(c.rosterSummary("acc","gen").getJSONArray("bots").getJSONObject(0).getBoolean("hiddenFromSidebar"));
        c.saveHidden("srv",false);
        assertFalse(c.cachedRoster("acc","gen").getJSONArray("bots").getJSONObject(0).getBoolean("hiddenFromSidebar"));
        assertFalse(c.view().getJSONObject("bot").getBoolean("hiddenFromSidebar"));
        assertFalse(c.rosterSummary("acc","gen").getJSONArray("bots").getJSONObject(0).optBoolean("hiddenFromSidebar"));
        // Official SetGrokBotAgentClientState body and response confirmation.
        JSONObject hideBody=BotAccount.hiddenClientStateBody("agt_1",true);
        assertEquals(2,hideBody.length());assertEquals("agt_1",hideBody.getString("agentId"));assertTrue(hideBody.getBoolean("hiddenFromSidebar"));
        JSONObject showBody=BotAccount.hiddenClientStateBody("agt_1",false);
        assertEquals(2,showBody.length());assertEquals("agt_1",showBody.getString("agentId"));assertFalse(showBody.getBoolean("hiddenFromSidebar"));
        for(String bad:new String[]{null,"","bad\nid"}){
            try{BotAccount.hiddenClientStateBody(bad,true);fail(String.valueOf(bad));}catch(GrokCore.Failure expected){}
        }
        assertTrue(BotAccount.confirmedHidden(new JSONObject().put("state",new JSONObject().put("agentId","agt_1").put("hiddenFromSidebar",true)),false));
        assertFalse("proto3 omitted false in state means shown",BotAccount.confirmedHidden(new JSONObject().put("state",new JSONObject().put("agentId","agt_1")),true));
        assertTrue("missing/broken state falls back to requested",BotAccount.confirmedHidden(null,true));
        assertFalse(BotAccount.confirmedHidden(new JSONObject(),false));
        assertTrue(BotAccount.confirmedHidden(new JSONObject().put("state",new JSONObject().put("hiddenFromSidebar","bad")),true));
    }
}
