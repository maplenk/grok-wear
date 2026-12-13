package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class PwFeaturesTest {
    @Test public void identicalTextDoesNotMatchAnotherNonce()throws Exception {
        JSONObject first=new JSONObject().put("role","user").put("clientNonce","first").put("text","OK").put("atMs",5000);
        JSONArray entries=new JSONArray().put(first).put(new JSONObject().put("role","assistant"));
        assertFalse(ChatSync.found(entries,"second","OK",5001,true));
        assertTrue(ChatSync.found(entries,"first","OK",5000,true));
        first.remove("clientNonce");
        assertTrue(ChatSync.found(entries,"first","OK",5000,true));
        assertFalse(ChatSync.found(entries,"first","OK",500000,true));
    }
    @Test public void partialUpdatesPreserveNameAndAvatar()throws Exception {
        JSONObject b=new JSONObject().put("name","Bot").put("avatarColor","blue").put("awaiting",true);
        assertTrue(ChatSync.mergeBotRow(b,new JSONObject().put("name","").put("unreadCount",2)));
        assertEquals("Bot",b.getString("name"));assertEquals("blue",b.getString("avatarColor"));assertFalse(b.has("awaiting"));
    }
    @Test public void boostOnlyOnWatchMedia(){
        assertTrue(NativeAudio.shouldBoostVoice(new int[]{2},true,900));
        assertFalse(NativeAudio.shouldBoostVoice(new int[]{2,8},true,900));
        assertFalse(NativeAudio.shouldBoostVoice(new int[]{2},false,900));
        assertFalse(NativeAudio.shouldBoostVoice(new int[]{2},true,0));
    }
    @Test public void echoGateOnlyWhileAudibleOnSpeaker(){
        assertTrue(NativeAudio.suppressEcho(false,true,false,true));
        assertFalse(NativeAudio.suppressEcho(true,true,false,true));
        assertFalse(NativeAudio.suppressEcho(false,false,false,true));
        assertFalse(NativeAudio.suppressEcho(false,true,true,true));
        assertFalse(NativeAudio.suppressEcho(false,true,false,false));
    }
    @Test public void interruptedSpeechUsesWholeWords(){
        assertEquals("",NativeVoiceSession.heardPrefix("hello there",0));
        assertEquals("hello [interrupted]",NativeVoiceSession.heardPrefix("hello there",0.6));
        assertEquals("",NativeVoiceSession.heardPrefix("hello there",Double.NaN));
    }
    @Test public void reconnectIsBounded(){
        assertEquals(0,NetBackoff.voice(0,1000,false,1));
        assertEquals(0,NetBackoff.voice(7,1000,true,1));
        assertEquals(10000,NetBackoff.voice(20,1000,false,1));
        assertEquals(500,NetBackoff.voice(1,1000,false,0));
    }
    @Test public void upstreamVersionsIgnorePwSuffix(){
        assertEquals("",UpdateCheck.newer("v0.8.2","0.8.2-pw"));
        assertEquals("0.8.3",UpdateCheck.newer("v0.8.3","0.8.2-pw"));
    }
}
