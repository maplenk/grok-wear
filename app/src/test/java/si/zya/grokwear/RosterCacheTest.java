package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class RosterCacheTest {
    private static final String ACCOUNT="synthetic-account",GENERATION="synthetic-generation";
    private static JSONObject roster(String suffix)throws Exception {
        return new JSONObject().put("agents",new JSONArray()
            .put(new JSONObject().put("id","first").put("name","First "+suffix).put("avatarColor","blue"))
            .put(new JSONObject().put("id","second").put("name","Second "+suffix)));
    }
    private static GrokCore linked(GrokCoreTest.Memory store,GrokCore.Transport transport)throws Exception {
        GrokCore core=GrokCoreTest.core(store,transport);core.linkBrowser(GrokCoreTest.config(),ACCOUNT,GENERATION);return core;
    }
    private static JSONObject preferences()throws Exception {
        return GrokCore.botPreferences(new JSONObject().put("settings",new JSONObject()
            .put("mainAgentId","first").put("pinnedAgents",new JSONObject().put("agentIds",new JSONArray().put("second")))));
    }
    private static JSONObject cache(GrokCore core)throws Exception{return core.cachedRoster(ACCOUNT,GENERATION);}

    @Test public void signingOutReplacesADamagedVault()throws Exception {
        boolean[] damaged={true};JSONObject[] written={null};
        GrokCore.Store account=new GrokCore.Store(){
            public JSONObject read()throws Exception{if(damaged[0])throw new GrokCore.Failure("Grok storage is unreadable.",true);return new JSONObject();}
            public void write(JSONObject value){damaged[0]=false;written[0]=value;}
        };
        new GrokCore(account,new GrokCoreTest.Memory(),new GrokCoreTest.Memory(),(config,method,body)->{throw new AssertionError("Signing out is local");},root->root).unlink();
        assertNotNull(written[0]);assertEquals(0,written[0].length());
    }

    @Test public void savedRosterAndPreferencesSurviveRestartWithoutNetwork()throws Exception {
        GrokCoreTest.Memory store=new GrokCoreTest.Memory();
        GrokCore original=linked(store,(config,method,body)->roster("saved"));
        assertFalse(cache(original).getBoolean("present"));
        original.bots();original.saveBotPreferences(preferences(),ACCOUNT,GENERATION);original.select("second");
        GrokCore restarted=GrokCoreTest.core(store,(config,method,body)->{throw new AssertionError("Cache must not use network");});
        JSONObject cached=cache(restarted);
        assertTrue(cached.getBoolean("present"));assertTrue(cached.getLong("fetchedAtMs")>0);
        assertEquals(2,cached.getJSONArray("bots").length());assertEquals("blue",cached.getJSONArray("bots").getJSONObject(0).getString("avatarColor"));
        assertEquals("first",cached.getJSONObject("preferences").getString("mainAgentId"));
        assertEquals("second",cached.getJSONObject("preferences").getJSONArray("pinnedAgentIds").getString(0));
        assertEquals("second",restarted.view().getJSONObject("bot").getString("id"));
        cached.getJSONArray("bots").getJSONObject(0).put("name","Changed local copy");
        cached.getJSONObject("preferences").put("mainAgentId","changed");
        assertEquals("First saved",cache(restarted).getJSONArray("bots").getJSONObject(0).getString("name"));
        assertEquals("first",cache(restarted).getJSONObject("preferences").getString("mainAgentId"));
    }

    @Test public void existingCandidatesMigrateWithoutFetchAndEmptyRosterIsStillCached()throws Exception {
        GrokCoreTest.Memory store=new GrokCoreTest.Memory();
        GrokCore core=linked(store,(config,method,body)->new JSONObject().put("agents",new JSONArray()));
        store.data.put("candidates",roster("old").getJSONArray("agents"));
        assertTrue(cache(core).getBoolean("present"));assertEquals(0,cache(core).getLong("fetchedAtMs"));
        assertEquals(2,cache(core).getJSONArray("bots").length());
        core.bots();assertTrue(cache(core).getBoolean("present"));assertEquals(0,cache(core).getJSONArray("bots").length());
    }

    @Test public void failedMalformedOrUnwritableRefreshKeepsGoodCacheAndPreferences()throws Exception {
        GrokCoreTest.Memory store=new GrokCoreTest.Memory();int[] outcome={0};
        GrokCore core=linked(store,(config,method,body)->{
            if(outcome[0]==1)throw new java.io.IOException("synthetic offline");
            return outcome[0]==2?new JSONObject():roster(outcome[0]==3?"new":"saved");
        });
        core.bots();core.saveBotPreferences(preferences(),ACCOUNT,GENERATION);
        // Both stores: the account state and the Bot list's own (GrokCore.roster).
        String saved=store.read()+"\n"+store.roster.read();
        for(int test:new int[]{1,2,3}){
            outcome[0]=test;store.fail=store.roster.fail=test==3;
            try{core.bots();fail("Refresh should fail");}catch(Exception expected){}
            assertEquals(saved,store.read()+"\n"+store.roster.read());
        }
        store.fail=store.roster.fail=true;
        try{core.saveBotPreferences(new JSONObject(),ACCOUNT,GENERATION);fail();}catch(Exception expected){}
        assertEquals(saved,store.read()+"\n"+store.roster.read());
    }

    @Test public void accountGenerationAndUnlinkCannotExposeOrRestoreAnotherCache()throws Exception {
        GrokCoreTest.Memory store=new GrokCoreTest.Memory();GrokCore core=linked(store,(config,method,body)->roster("saved"));
        core.bots();core.saveBotPreferences(preferences(),ACCOUNT,GENERATION);
        String saved=store.read().toString();
        for(String[] identity:new String[][]{{"other-account",GENERATION},{ACCOUNT,"other-generation"},{"",GENERATION},{ACCOUNT,""}}){
            try{core.cachedRoster(identity[0],identity[1]);fail();}catch(GrokCore.Failure expected){}
            try{core.saveBotPreferences(new JSONObject(),identity[0],identity[1]);fail();}catch(GrokCore.Failure expected){}
            assertEquals(saved,store.read().toString());
        }
        core.unlink();try{cache(core);fail();}catch(GrokCore.Failure expected){}
        core.linkBrowser(GrokCoreTest.config(),ACCOUNT,"new-generation");
        JSONObject fresh=core.cachedRoster(ACCOUNT,"new-generation");
        assertFalse(fresh.getBoolean("present"));assertEquals(0,fresh.getJSONArray("bots").length());assertEquals(0,fresh.getJSONObject("preferences").length());
    }

    @Test public void slowRosterFetchDoesNotBlockCachedSelectionAndMergesLatestLocalState()throws Exception {
        GrokCoreTest.Memory store=new GrokCoreTest.Memory();CountDownLatch networkEntered=new CountDownLatch(1),release=new CountDownLatch(1);
        AtomicBoolean slow=new AtomicBoolean();
        GrokCore core=linked(store,(config,method,body)->{
            if(slow.get()){networkEntered.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new AssertionError("Test release missing");}
            return roster(slow.get()?"updated":"saved");
        });
        core.bots();core.select("first");slow.set(true);ExecutorService workers=Executors.newFixedThreadPool(2);
        try{
            Future<JSONArray> fetch=workers.submit(()->core.bots());assertTrue(networkEntered.await(5,TimeUnit.SECONDS));
            Future<String> selection=workers.submit(()->{
                assertEquals(2,cache(core).getJSONArray("bots").length());core.select("second");
                core.saveDraft("A newer local draft",true);return core.view().getJSONObject("bot").getString("id");
            });
            assertEquals("second",selection.get(2,TimeUnit.SECONDS));
            release.countDown();fetch.get(5,TimeUnit.SECONDS);
            assertEquals("second",core.view().getJSONObject("bot").getString("id"));
            assertEquals("Second updated",core.view().getJSONObject("bot").getString("name"));
            assertEquals("A newer local draft",core.draft().getString("text"));
        }finally{release.countDown();workers.shutdownNow();}
    }

    @Test public void staleFetchAfterUnlinkAndRelinkCannotPopulateNewLogin()throws Exception {
        GrokCoreTest.Memory store=new GrokCoreTest.Memory();CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        GrokCore core=linked(store,(config,method,body)->{
            entered.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new AssertionError("Test release missing");return roster("stale");
        });
        ExecutorService workers=Executors.newFixedThreadPool(2);
        try{
            Future<JSONArray> fetch=workers.submit(()->core.bots());assertTrue(entered.await(5,TimeUnit.SECONDS));
            workers.submit(()->{core.unlink();core.linkBrowser(GrokCoreTest.config(),ACCOUNT,"new-generation");return true;}).get(2,TimeUnit.SECONDS);
            release.countDown();
            try{fetch.get(5,TimeUnit.SECONDS);fail("Stale response accepted");}
            catch(java.util.concurrent.ExecutionException expected){assertTrue(expected.getCause() instanceof GrokCore.Failure);}
            JSONObject current=core.cachedRoster(ACCOUNT,"new-generation");assertFalse(current.getBoolean("present"));
            assertFalse(store.read().has("bot"));assertFalse(store.read().has("candidates"));
        }finally{release.countDown();workers.shutdownNow();}
    }

    @Test public void recreatedActivitySelectionCannotBeOverwrittenInsideOldRosterCommit()throws Exception {
        java.util.concurrent.atomic.AtomicReference<String> data=new java.util.concurrent.atomic.AtomicReference<>("{}");
        CountDownLatch mergeRead=new CountDownLatch(1),releaseMerge=new CountDownLatch(1),selectionStarted=new CountDownLatch(1),selectionRead=new CountDownLatch(1);
        AtomicBoolean pauseMerge=new AtomicBoolean(),refresh=new AtomicBoolean();
        GrokCore.Store store=new GrokCore.Store(){
            public JSONObject read()throws Exception {
                JSONObject snapshot=new JSONObject(data.get());
                if(Thread.currentThread().getName().equals("old-roster")&&pauseMerge.compareAndSet(true,false)){
                    mergeRead.countDown();if(!releaseMerge.await(10,TimeUnit.SECONDS))throw new AssertionError("Missing merge release");
                }
                if(Thread.currentThread().getName().equals("new-selection"))selectionRead.countDown();
                return snapshot;
            }
            public void write(JSONObject root){data.set(root.toString());}
        };
        GrokCore.Store savedBots=new GrokCoreTest.Memory();
        GrokCore oldActivity=new GrokCore(store,savedBots,(config,method,body)->{
            if(refresh.get())pauseMerge.set(true);return roster(refresh.get()?"updated":"saved");
        });
        oldActivity.linkBrowser(GrokCoreTest.config(),ACCOUNT,GENERATION);oldActivity.bots();oldActivity.select("first");
        GrokCore newActivity=new GrokCore(store,savedBots,(config,method,body)->{throw new AssertionError("Selection must stay local");});
        ExecutorService workers=Executors.newFixedThreadPool(2);refresh.set(true);
        try{
            Future<JSONArray> fetch=workers.submit(()->{Thread.currentThread().setName("old-roster");return oldActivity.bots();});
            assertTrue(mergeRead.await(5,TimeUnit.SECONDS));
            Future<?> selection=workers.submit(()->{Thread.currentThread().setName("new-selection");selectionStarted.countDown();newActivity.select("second");return null;});
            assertTrue(selectionStarted.await(5,TimeUnit.SECONDS));
            // The merge has captured an old snapshot. Another instance must wait for this
            // short local transaction, rather than write a choice that it would overwrite.
            assertFalse("Selection entered a half-finished roster transaction",selectionRead.await(250,TimeUnit.MILLISECONDS));
            releaseMerge.countDown();fetch.get(5,TimeUnit.SECONDS);selection.get(5,TimeUnit.SECONDS);
            assertEquals("second",newActivity.view().getJSONObject("bot").getString("id"));
            assertEquals("Second updated",newActivity.view().getJSONObject("bot").getString("name"));
            assertEquals(2,cache(newActivity).getJSONArray("bots").length());
        }finally{releaseMerge.countDown();workers.shutdownNow();}
    }

    // #51: the Bot list, with its photos, lives in its own store; account-state changes stay small.
    @Test public void theBotListIsSavedApartFromTheAccountState()throws Exception {
        GrokCoreTest.Memory store=new GrokCoreTest.Memory();GrokCore core=linked(store,(config,method,body)->roster("saved"));
        core.bots();core.saveBotPreferences(preferences(),ACCOUNT,GENERATION);
        for(String key:new String[]{"candidates","roster_fetched_at_ms","bot_preferences","preferences_fetched_at_ms"})
            assertFalse(key+" stayed in the account state",store.data.has(key));
        JSONObject saved=store.roster.data;
        assertEquals(2,saved.getJSONArray("candidates").length());assertEquals("first",saved.getJSONObject("bot_preferences").getString("mainAgentId"));
        assertEquals(store.data.getString("profile"),saved.getString("profile"));
        assertEquals(ACCOUNT,saved.getString("auth_account"));assertEquals(GENERATION,saved.getString("auth_generation"));
    }
    @Test public void smallChangesDoNotRewriteTheBotList()throws Exception {
        GrokCoreTest.Memory store=new GrokCoreTest.Memory();GrokCore core=linked(store,(config,method,body)->roster("saved"));
        core.bots();JSONObject list=store.roster.data;
        core.select("first");core.saveDraft("hello",true);core.harnessOf("second");
        assertSame("Selecting, a draft or a lookup rewrote the Bot list",list,store.roster.data);
        assertEquals("first",core.view().getJSONObject("bot").getString("id"));
        // Clearing a badge rewrites each store only when it had one to clear.
        JSONObject account=store.data;core.clearUnread("nobody");core.clearUnread("first");
        assertSame(list,store.roster.data);assertSame(account,store.data);
        store.roster.data.getJSONArray("candidates").getJSONObject(1).put("hasUnread",true).put("unreadCount",2);list=store.roster.data;
        core.clearUnread("second");assertNotSame(list,store.roster.data);assertSame(account,store.data);
        assertEquals(0,store.roster.data.getJSONArray("candidates").getJSONObject(1).getInt("unreadCount"));
    }
    @Test public void anOldAccountStateMovesItsBotListOnce()throws Exception {
        GrokCoreTest.Memory store=new GrokCoreTest.Memory();GrokCore core=linked(store,(config,method,body)->{throw new AssertionError("Moving must not fetch");});
        store.data.put("candidates",roster("old").getJSONArray("agents")).put("roster_fetched_at_ms",1234L).put("bot_preferences",preferences());
        GrokCore restarted=GrokCoreTest.core(store,core.transport);
        JSONObject cached=restarted.cachedRoster(ACCOUNT,GENERATION);
        assertEquals(2,cached.getJSONArray("bots").length());assertEquals(1234L,cached.getLong("fetchedAtMs"));
        assertEquals("first",cached.getJSONObject("preferences").getString("mainAgentId"));
        assertFalse(store.data.has("candidates"));assertFalse(store.data.has("bot_preferences"));assertFalse(store.data.has("roster_fetched_at_ms"));
        assertEquals(2,store.roster.data.getJSONArray("candidates").length());
        // The move leaves the rest of the account state as it was, and selecting works from the moved list.
        assertTrue(store.data.has("config"));restarted.select("second");assertEquals("second",restarted.view().getJSONObject("bot").getString("id"));
    }
    @Test public void aListSavedForAnotherLinkIsNeverShown()throws Exception {
        GrokCoreTest.Memory store=new GrokCoreTest.Memory();GrokCore core=linked(store,(config,method,body)->roster("saved"));
        core.bots();JSONObject other=GrokCore.copy(store.roster.data);
        core.unlink();assertEquals(0,store.roster.data.length());
        core.linkBrowser(GrokCoreTest.config(),ACCOUNT,GENERATION);
        // Same account and sign-in, but a new link (profile): a list left from the old one doesn't count.
        store.roster.data=other;
        assertFalse(core.cachedRoster(ACCOUNT,GENERATION).getBoolean("present"));
        try{core.select("first");fail("Selected from another link's list");}catch(GrokCore.Failure expected){}
        assertEquals("",core.harnessOf("first"));
    }
    @Test public void rosterIndexOmitsPhotosAndRespectsLinkBinding()throws Exception {
        GrokCoreTest.Memory store=new GrokCoreTest.Memory();
        GrokCore core=linked(store,(config,method,body)->new JSONObject().put("agents",new JSONArray()
            .put(new JSONObject().put("id","srv").put("name","Server").put("harness","temporal").put("avatarDataUrl","data:image/webp;base64,AAAA"))
            .put(new JSONObject().put("id","box").put("name","Box").put("harness","box"))));
        core.bots();
        GrokCore.RosterIndex idx=core.rosterIndex(ACCOUNT,GENERATION);
        assertTrue(idx.present);assertTrue(idx.hasServerBots);assertEquals(2,idx.byId.size());
        assertFalse("photo omitted from live index",idx.byId.get("srv").has("avatarDataUrl"));
        assertEquals("temporal",core.harnessOf("srv"));assertEquals("box",core.harnessOf("box"));
        // States.over(Map, ids, now) returns updated row without touching unrelated bots.
        ServerTranscripts.States states=new ServerTranscripts.States();
        states.apply(new JSONObject().put("client",new JSONArray().put(new JSONObject().put("agentId","srv").put("unreadCount",3))));
        java.util.List<JSONObject> rows=states.over(idx.byId,java.util.Collections.singleton("srv"),1000L);
        assertEquals(1,rows.size());assertEquals(3,rows.get(0).getInt("unreadCount"));assertFalse(rows.get(0).has("avatarDataUrl"));
        // Unlink invalidates index for old account.
        core.unlink();try{core.rosterIndex(ACCOUNT,GENERATION);fail();}catch(GrokCore.Failure expected){}
    }
    @Test public void unchangedRefreshAndPreferencesDoNotRewriteVaults()throws Exception {
        GrokCoreTest.Memory mem=new GrokCoreTest.Memory();
        int[] writes={0,0};
        GrokCore.Store account=new GrokCore.Store(){public JSONObject read()throws Exception{return mem.read();}public void write(JSONObject v)throws Exception{writes[0]++;mem.write(v);}};
        GrokCore.Store rosterStore=new GrokCore.Store(){public JSONObject read()throws Exception{return mem.roster.read();}public void write(JSONObject v)throws Exception{writes[1]++;mem.roster.write(v);}};
        GrokCore core=new GrokCore(account,rosterStore,(config,method,body)->roster("saved"));
        core.linkBrowser(GrokCoreTest.config(),ACCOUNT,GENERATION);
        core.bots();core.select("first");core.saveBotPreferences(preferences(),ACCOUNT,GENERATION);
        writes[0]=0;writes[1]=0;
        core.bots();core.saveBotPreferences(preferences(),ACCOUNT,GENERATION);
        assertEquals("unchanged selected Bot must not rewrite account vault",0,writes[0]);
        assertEquals("unchanged roster and preferences must not rewrite roster vault",0,writes[1]);
    }
    @Test public void rosterSummaryServesTileAndComplicationWithoutReadingFullPhotoRoster()throws Exception {
        GrokCoreTest.Memory mem=new GrokCoreTest.Memory();
        GrokCoreTest.Memory summaryMem=new GrokCoreTest.Memory();
        int[] rosterReads={0};
        GrokCore.Store countedRoster=new GrokCore.Store(){
            public JSONObject read()throws Exception{rosterReads[0]++;return mem.roster.read();}
            public void write(JSONObject v)throws Exception{mem.roster.write(v);}
        };
        GrokCore core=new GrokCore(mem,countedRoster,summaryMem,(cfg,m,b)->new JSONObject().put("agents",new JSONArray()
            .put(new JSONObject().put("id","first").put("name","First Bot").put("avatarDataUrl","data:image/webp;base64,AAAA"))
            .put(new JSONObject().put("id","second").put("name","Second Bot").put("avatarDataUrl","data:image/webp;base64,BBBB"))),
            root->root.getJSONObject("config"));
        core.linkBrowser(GrokCoreTest.config(),ACCOUNT,GENERATION);
        core.bots();core.saveBotPreferences(preferences(),ACCOUNT,GENERATION);
        assertFalse("summary omits photos",summaryMem.data.toString().contains("avatarDataUrl"));
        rosterReads[0]=0;
        JSONObject sum=core.rosterSummary(ACCOUNT,GENERATION);
        assertEquals("summary read must not touch photo-laden roster vault",0,rosterReads[0]);
        assertTrue(SameJson.same(GrokTileService.pick(core.cachedRoster(ACCOUNT,GENERATION)),GrokTileService.pick(sum)));
        assertEquals("first",ComplicationChoice.target(ComplicationChoice.MAIN,"",sum).getString("id"));
        // Pre-upgrade missing summary falls back to cachedRoster cleanly.
        summaryMem.data=new JSONObject();
        assertEquals(2,core.rosterSummary(ACCOUNT,GENERATION).getJSONArray("bots").length());
        // Unlink clears summary vault too.
        core.unlink();assertEquals(0,summaryMem.data.length());
    }

    @Test public void liveRowsAreSavedForTheNeedsYouComplication()throws Exception {
        GrokCoreTest.Memory mem=new GrokCoreTest.Memory(),summaryMem=new GrokCoreTest.Memory();
        GrokCore core=new GrokCore(mem,mem.roster,summaryMem,(cfg,m,b)->new JSONObject().put("agents",new JSONArray()
            .put(new JSONObject().put("id","first").put("name","First Bot").put("avatarDataUrl","data:image/webp;base64,AAAA"))),root->root.getJSONObject("config"));
        core.linkBrowser(GrokCoreTest.config(),ACCOUNT,GENERATION);core.bots();
        int[] changes={0};core.summaryChanged=()->changes[0]++;
        JSONObject waiting=new JSONObject().put("id","first").put("awaiting",true);
        core.saveLive(ACCOUNT,GENERATION,java.util.List.of(waiting,new JSONObject().put("id","unlisted").put("awaiting",true)));
        JSONObject saved=core.rosterSummary(ACCOUNT,GENERATION).getJSONArray("bots").getJSONObject(0);
        assertTrue(saved.getBoolean("awaiting"));assertTrue(saved.has("photo"));assertEquals(1,changes[0]);
        core.saveLive(ACCOUNT,GENERATION,java.util.List.of(waiting));assertEquals("unchanged rows write nothing",1,changes[0]);
        core.saveLive(ACCOUNT,GENERATION,java.util.List.of(new JSONObject().put("id","first")));
        assertFalse(core.rosterSummary(ACCOUNT,GENERATION).getJSONArray("bots").getJSONObject(0).has("awaiting"));assertEquals(2,changes[0]);
    }
}
