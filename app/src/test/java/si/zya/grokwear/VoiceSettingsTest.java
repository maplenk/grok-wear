package si.zya.grokwear;

import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class VoiceSettingsTest {
    private static JSONObject bot(String harness)throws Exception{return new JSONObject().put("id","b1").put("harness",harness);}
    private static List<String> keys(JSONObject o){List<String> keys=new ArrayList<>();o.keys().forEachRemaining(keys::add);Collections.sort(keys);return keys;}
    private static void refused(String botId,String field,Object value){
        try{VoiceSettings.body(botId,field,value);fail(field+" "+value+" was accepted");}catch(Exception expected){assertEquals(VoiceSettings.FAILED,expected.getMessage());}
    }

    @Test public void serverBotsAndGatewayBotsGetTheSameBodyByTheirOwnMethod()throws Exception {
        assertEquals("SetGrokBotAgentVoice",VoiceSettings.method(bot("temporal")));
        assertEquals("setAgentVoice",VoiceSettings.method(bot("box")));
        assertEquals("a Bot with no harness is the gateway's, as in the official app","setAgentVoice",VoiceSettings.method(new JSONObject().put("id","b1")));
    }
    @Test public void oneChangeSendsTheBotAndThatFieldOnly()throws Exception {
        JSONObject voice=VoiceSettings.body("b1",VoiceSettings.VOICE,"liora");
        assertEquals(Arrays.asList("id","voiceId"),keys(voice));assertEquals("b1",voice.getString("id"));assertEquals("liora",voice.getString("voiceId"));
        JSONObject speed=VoiceSettings.body("b1",VoiceSettings.SPEED,1.5);
        assertEquals(Arrays.asList("id","voiceSpeed"),keys(speed));assertEquals(1.5,speed.getDouble("voiceSpeed"),0);assertTrue(speed.get("voiceSpeed") instanceof Number);
        JSONObject language=VoiceSettings.body("b1",VoiceSettings.LANGUAGE,"pt-BR");
        assertEquals(Arrays.asList("id","voiceLanguage"),keys(language));assertEquals("pt-BR",language.getString("voiceLanguage"));
    }
    @Test public void defaultsAreSentAsTheOfficialValuesAndNoVoiceIsNeverSent()throws Exception {
        assertEquals("auto",VoiceSettings.body("b1",VoiceSettings.LANGUAGE,"auto").getString("voiceLanguage"));
        assertEquals(1,VoiceSettings.body("b1",VoiceSettings.SPEED,1d).getDouble("voiceSpeed"),0);
        refused("b1",VoiceSettings.VOICE,"");
        JSONObject bare=bot("temporal");
        assertEquals("",VoiceSettings.current(bare,VoiceSettings.VOICE));
        assertEquals(1d,VoiceSettings.current(bare,VoiceSettings.SPEED));
        assertEquals("auto",VoiceSettings.current(bare,VoiceSettings.LANGUAGE));
    }
    @Test public void onlyTheOfficialListsCanBeWritten(){
        assertEquals(29,VoiceSettings.VOICES.length);assertEquals(28,VoiceSettings.LANGUAGES.length);assertEquals(6,GrokCore.VOICE_SPEEDS.length);
        refused("b1",VoiceSettings.VOICE,"nova2");refused("b1",VoiceSettings.VOICE,"Liora");
        refused("b1",VoiceSettings.SPEED,1.1);refused("b1",VoiceSettings.SPEED,1.75);refused("b1",VoiceSettings.SPEED,"1");
        refused("b1",VoiceSettings.LANGUAGE,"pt");refused("b1",VoiceSettings.LANGUAGE,"");
        refused("b1","name","x");refused("",VoiceSettings.VOICE,"ara");
    }
    @Test public void namesAreTheOfficialOnesAndUnknownValuesShowAsTheyAre()throws Exception {
        assertEquals("Liora",VoiceSettings.voiceName("liora"));assertEquals("nova2",VoiceSettings.voiceName("nova2"));assertEquals("",VoiceSettings.voiceName(""));
        assertEquals("0.5x",VoiceSettings.speedName(.5));assertEquals("1x",VoiceSettings.speedName(1));assertEquals("1.25x",VoiceSettings.speedName(1.25));assertEquals("2x",VoiceSettings.speedName(2));
        JSONObject row=bot("temporal").put("voiceId","nova2").put("voiceLanguage","xx");
        assertEquals("nova2",VoiceSettings.current(row,VoiceSettings.VOICE));assertEquals("xx",VoiceSettings.current(row,VoiceSettings.LANGUAGE));
    }
    @Test public void onlyTheOwnerChangesAServerBotsVoice()throws Exception {
        assertTrue(VoiceSettings.editable(bot("temporal")));
        assertTrue(VoiceSettings.editable(bot("temporal").put("viewerIsOwner",true)));
        assertFalse(VoiceSettings.editable(bot("temporal").put("viewerIsOwner",false)));
        assertTrue("the official app doesn't check a gateway Bot",VoiceSettings.editable(bot("box").put("viewerIsOwner",false)));
    }
    @Test public void theServersReplyWinsOverWhatWasSent()throws Exception {
        JSONObject sent=VoiceSettings.body("b1",VoiceSettings.VOICE,"ara");
        assertEquals("ara",VoiceSettings.confirmed(sent,null).getString("voiceId"));
        JSONObject kept=VoiceSettings.confirmed(sent,new JSONObject().put("voiceId","eve").put("voiceSpeed",2));
        assertEquals("eve",kept.getString("voiceId"));assertEquals("only the field asked for",Arrays.asList("voiceId"),keys(kept));
        assertEquals("ara",VoiceSettings.confirmed(sent,new JSONObject().put("voiceId","")).getString("voiceId"));
    }
    @Test public void refusedSignInKeepsItsWordsAndAnythingElseCouldNotBeSaved(){
        assertEquals("Sign in again.",VoiceSettings.problem(new GrokCore.Failure("Sign in again.",true,"",401)));
        assertEquals(VoiceSettings.FAILED,VoiceSettings.problem(new GrokCore.Failure("Grok request failed (HTTP 400).",true,"",400)));
        assertEquals(VoiceSettings.FAILED,VoiceSettings.problem(new GrokCore.Failure("Grok connection failed.",false)));
        assertEquals(VoiceSettings.FAILED,VoiceSettings.problem(new IllegalStateException("x")));
    }

    /** Runs what was queued when asked, so a reply can arrive after the screen has moved on. */
    private static final class Later implements java.util.concurrent.Executor {
        final List<Runnable> queued=new ArrayList<>();
        public void execute(Runnable task){queued.add(task);}
        void run(){while(!queued.isEmpty())queued.remove(0).run();}
    }
    @Test public void aChangeShowsAsSavingAndIsSentOnce()throws Exception {
        Later io=new Later();VoiceSettings.Saves saves=new VoiceSettings.Saves(io,Runnable::run);int[] sent={0};List<JSONObject> done=new ArrayList<>();
        saves.listen((who,bot,confirmed)->done.add(confirmed));
        VoiceSettings.Saves.Send send=()->{sent[0]++;return new JSONObject().put("voiceId","ara");};
        assertTrue(saves.start("me/1","b1",VoiceSettings.VOICE,"ara",send));
        assertFalse("a second tap sends nothing",saves.start("me/1","b1",VoiceSettings.VOICE,"eve",send));
        assertEquals("ara",saves.pending("me/1","b1",VoiceSettings.VOICE));
        io.run();
        assertEquals(1,sent[0]);assertNull(saves.pending("me/1","b1",VoiceSettings.VOICE));assertEquals("",saves.error("me/1","b1"));
        assertEquals("ara",done.get(0).getString("voiceId"));
    }
    @Test public void aFailedChangeGoesBackAndIsNotSentAgain() {
        Later io=new Later();VoiceSettings.Saves saves=new VoiceSettings.Saves(io,Runnable::run);int[] sent={0};List<JSONObject> done=new ArrayList<>();
        saves.listen((who,bot,confirmed)->done.add(confirmed));
        saves.start("me/1","b1",VoiceSettings.SPEED,2d,()->{sent[0]++;throw new GrokCore.Failure("Grok connection failed.",false);});
        io.run();io.run();
        assertEquals(1,sent[0]);assertNull(done.get(0));assertNull(saves.pending("me/1","b1",VoiceSettings.SPEED));
        assertEquals(VoiceSettings.FAILED,saves.error("me/1","b1"));
        saves.clearError("me/1","b1");assertEquals("",saves.error("me/1","b1"));
    }
    @Test public void aReplyAfterSwitchingBotsOrAccountsStaysWithItsOwn() {
        Later io=new Later();VoiceSettings.Saves saves=new VoiceSettings.Saves(io,Runnable::run);List<String> done=new ArrayList<>();
        saves.listen((who,bot,confirmed)->done.add(who+" "+bot));
        saves.start("me/1","b1",VoiceSettings.VOICE,"ara",()->{throw new GrokCore.Failure("no",true);});
        assertNull("another Bot isn't saving",saves.pending("me/1","b2",VoiceSettings.VOICE));
        assertNull("nor the same id under another sign-in",saves.pending("you/2","b1",VoiceSettings.VOICE));
        assertTrue(saves.start("you/2","b1",VoiceSettings.VOICE,"eve",JSONObject::new));
        io.run();
        assertEquals(Arrays.asList("me/1 b1","you/2 b1"),done);
        assertEquals(VoiceSettings.FAILED,saves.error("me/1","b1"));assertEquals("",saves.error("you/2","b1"));assertEquals("",saves.error("me/1","b2"));
    }
    @Test public void aConfirmedChangeIsKeptOnTheSavedAndSelectedBotUntilTheNextList()throws Exception {
        GrokCoreTest.Memory memory=new GrokCoreTest.Memory();String[] voice={"ara"};
        GrokCore core=GrokCoreTest.core(memory,(cfg,method,body)->new JSONObject().put("agents",new JSONArray()
            .put(new JSONObject().put("id","b1").put("name","One").put("voiceId",voice[0]).put("voiceLanguage","hi"))
            .put(new JSONObject().put("id","b2").put("name","Two").put("voiceId","rex"))));
        core.linkBrowser(GrokCoreTest.config(),"me","g1");core.bots();core.select("b1");
        String account="me",generation="g1";
        core.saveVoice(account,generation,"b1",new JSONObject().put("voiceId","eve"));
        core.saveVoice(account,generation,"b1",new JSONObject().put("voiceLanguage","auto"));
        core.saveVoice(account,generation,"b1",new JSONObject().put("voiceSpeed",2));
        for(JSONObject row:new JSONObject[]{core.cachedRoster(account,generation).getJSONArray("bots").getJSONObject(0),core.view().getJSONObject("bot")}){
            assertEquals("eve",row.getString("voiceId"));assertEquals(2,row.getDouble("voiceSpeed"),0);assertFalse(row.has("voiceLanguage"));
        }
        core.saveVoice(account,generation,"b2",new JSONObject().put("voiceId","leo"));
        assertEquals("another Bot's change leaves the selected one","eve",core.view().getJSONObject("bot").getString("voiceId"));
        try{core.saveVoice("someone-else",generation,"b1",new JSONObject().put("voiceId","sal"));fail("another account's reply was kept");}
        catch(GrokCore.Failure expected){}
        assertEquals("eve",core.view().getJSONObject("bot").getString("voiceId"));
        voice[0]="luna";core.bots();
        assertEquals("the phone's newer value wins","luna",core.view().getJSONObject("bot").getString("voiceId"));
    }
}
