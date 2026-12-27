package si.zya.grokwear;

import android.media.AudioDeviceInfo;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class AudioRouteTest {
    private static final AudioRoute.Device SPEAKER=dev(1,AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,"","Watch"),
        EARPIECE=dev(9,AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,"","Watch"),
        A2DP=dev(2,AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,"AA:BB","Buds"),SCO=dev(3,AudioDeviceInfo.TYPE_BLUETOOTH_SCO,"AA:BB","Buds"),
        BLE=dev(4,AudioDeviceInfo.TYPE_BLE_HEADSET,"CC:DD","LE Buds"),
        WIRED=dev(5,AudioDeviceInfo.TYPE_WIRED_HEADPHONES,"","Watch"),USB=dev(6,AudioDeviceInfo.TYPE_USB_HEADSET,"","USB DAC");
    private static AudioRoute.Device dev(int id,int type,String address,String name){return new AudioRoute.Device(id,type,address,name);}

    /** A watch that moves the voice wherever it is asked, unless told otherwise. */
    private static final class Watch implements AudioRoute.Hardware {
        int sdk=34,volume=5;boolean raw,paused,refuse,stuck;
        final List<AudioRoute.Device> outputs=new ArrayList<>(Arrays.asList(SPEAKER)),calls=new ArrayList<>(Arrays.asList(SPEAKER));
        final List<AudioRoute.Plan> applied=new ArrayList<>();
        AudioRoute.Device routed=SPEAKER,communication=SPEAKER;
        void buds(){outputs.add(A2DP);calls.add(SCO);}
        public int sdk(){return sdk;}
        public List<AudioRoute.Device> outputs(){return outputs;}
        public List<AudioRoute.Device> communicationDevices(){return sdk>=31?calls:new ArrayList<>();}
        public int mediaVolume(){return volume;}
        public boolean rawMic(){return raw;}
        public boolean paused(){return paused;}
        public boolean apply(AudioRoute.Plan plan){
            applied.add(plan);if(refuse)return false;if(stuck)return true;
            if(plan.communication!=null)communication=plan.communication;
            routed=plan.preferred!=null?plan.preferred:plan.communication!=null?plan.communication:SPEAKER;return true;
        }
        public AudioRoute.Device routed(){return routed;}
        public AudioRoute.Device communication(){return sdk>=31?communication:null;}
        public AudioRoute.Device microphone(){return null;}
    }
    private static List<String> names(List<AudioRoute.Row> rows){
        List<String> names=new ArrayList<>();for(AudioRoute.Row row:rows)names.add(row.id.startsWith("headset:")?row.name:row.id);return names;
    }
    private static AudioRoute.Row row(Watch watch,String name){
        for(AudioRoute.Row row:AudioRoute.rows(watch.sdk,watch.outputs,watch.communicationDevices()))if(row.name.equals(name)||row.id.equals(name))return row;
        throw new AssertionError(name);
    }
    private static long run(AudioRoute route,long from,long until){long now=from;for(;now<=until&&route.switching();now+=200)route.tick(now);return now;}

    @Test public void rowsAreAutomaticThenHeadsetsInGrokBotsOrderThenSpeaker(){
        Watch watch=new Watch();watch.outputs.addAll(Arrays.asList(USB,WIRED,A2DP));watch.calls.addAll(Arrays.asList(EARPIECE,USB,WIRED,SCO));
        assertEquals(Arrays.asList("auto","Buds","Watch","USB DAC","speaker"),names(AudioRoute.rows(34,watch.outputs,watch.calls)));
    }
    @Test public void oneHeadsetOverTwoProfilesIsOneRow(){
        Watch watch=new Watch();watch.buds();
        assertEquals(Arrays.asList("auto","Buds","speaker"),names(AudioRoute.rows(34,watch.outputs,watch.calls)));
        AudioRoute.Row buds=row(watch,"Buds");assertEquals(A2DP,buds.media);assertEquals(SCO,buds.call);
        // Some watches give the two profiles different addresses; two earbuds of one model on one profile stay apart.
        watch.calls.set(1,dev(3,AudioDeviceInfo.TYPE_BLUETOOTH_SCO,"ZZ","Buds"));
        assertEquals(3,AudioRoute.rows(34,watch.outputs,watch.calls).size());
        watch.outputs.add(dev(8,AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,"EE:FF","Buds"));
        assertEquals(4,AudioRoute.rows(34,watch.outputs,watch.calls).size());
    }
    @Test public void noSpeakerNoSpeakerRow(){
        assertEquals(Arrays.asList("auto","Buds"),names(AudioRoute.rows(34,Arrays.asList(A2DP),Arrays.asList())));
    }
    @Test public void beforeApi31OnlyWhatATrackCanReachIsOffered(){
        List<AudioRoute.Device> scoOnly=Arrays.asList(SPEAKER,SCO);
        assertEquals(Arrays.asList("auto","speaker"),names(AudioRoute.rows(30,scoOnly,Arrays.asList())));
        Watch watch=new Watch();watch.sdk=30;watch.buds();
        AudioRoute.Row buds=row(watch,"Buds");assertNull(buds.call);
        List<AudioRoute.Plan> plans=AudioRoute.plans(buds,30,watch.outputs,watch.communicationDevices(),5,false);
        assertEquals(1,plans.size());assertTrue(plans.get(0).media);assertNull(plans.get(0).communication);assertEquals(A2DP,plans.get(0).preferred);
    }
    @Test public void automaticIsTheCallsOwnRule(){
        Watch watch=new Watch();AudioRoute.Row auto=row(watch,"auto");
        AudioRoute.Plan alone=AudioRoute.plans(auto,34,watch.outputs,watch.calls,5,false).get(0);
        assertTrue(alone.media&&alone.speaker&&alone.callMode);assertEquals(SPEAKER,alone.communication);assertNull(alone.preferred);
        assertFalse(AudioRoute.plans(auto,34,watch.outputs,watch.calls,5,true).get(0).callMode);
        assertFalse(AudioRoute.plans(auto,34,watch.outputs,watch.calls,0,false).get(0).media);
        watch.buds();AudioRoute.Plan headset=AudioRoute.plans(auto,34,watch.outputs,watch.calls,5,false).get(0);
        assertFalse(headset.media||headset.speaker);assertEquals(SCO,headset.communication);
    }
    @Test public void speakerNeverPlaysAsSilentMedia(){
        Watch watch=new Watch();watch.buds();
        List<AudioRoute.Plan> loud=AudioRoute.plans(row(watch,"speaker"),34,watch.outputs,watch.calls,5,false);
        assertEquals(2,loud.size());assertTrue(loud.get(0).media);assertFalse(loud.get(1).media);assertTrue(loud.get(1).speaker);
        List<AudioRoute.Plan> muted=AudioRoute.plans(row(watch,"speaker"),34,watch.outputs,watch.calls,0,false);
        assertEquals(1,muted.size());assertFalse(muted.get(0).media);
    }
    @Test public void aHeadsetWithoutCallAudioTakesTheVoiceOnly(){
        Watch watch=new Watch();watch.outputs.add(A2DP);
        AudioRoute.Plan plan=AudioRoute.plans(row(watch,"Buds"),34,watch.outputs,watch.calls,5,false).get(0);
        assertTrue(plan.media);assertEquals(SPEAKER,plan.communication);assertEquals(A2DP,plan.preferred);
    }
    @Test public void nothingIsTouchedUntilARowIsPicked(){
        Watch watch=new Watch();AudioRoute route=new AudioRoute(watch);
        assertEquals("auto",route.state().checked);assertNull(route.held());
        watch.buds();route.devicesChanged();watch.outputs.remove(A2DP);route.devicesChanged();
        route.tick(100000);assertTrue(watch.applied.isEmpty());
    }
    @Test public void aRowIsCheckedOnlyOnceTheVoiceIsThere(){
        Watch watch=new Watch();watch.buds();watch.stuck=true;AudioRoute route=new AudioRoute(watch);
        String buds=row(watch,"Buds").id;route.choose(buds,0);
        route.tick(200);route.tick(400);
        assertEquals("",route.state().checked);assertEquals(buds,route.state().switching);
        // The track moving is not enough while the communication device hasn't.
        watch.routed=SCO;route.tick(600);route.tick(800);assertTrue(route.switching());
        watch.communication=SCO;route.tick(1000);assertTrue(route.switching());route.tick(1200);
        assertEquals(buds,route.state().checked);assertFalse(route.switching());assertNotNull(route.held());
        // The system pulling it away again takes the mark off.
        watch.routed=SPEAKER;assertEquals("",route.state().checked);
    }
    @Test public void aSwitchThatNeverArrivesIsSaidAndUndone(){
        Watch watch=new Watch();watch.buds();watch.stuck=true;AudioRoute route=new AudioRoute(watch);
        watch.routed=SPEAKER;route.choose(row(watch,"Buds").id,0);
        run(route,200,60000);
        assertEquals("Buds",route.state().failed);assertEquals("auto",route.state().checked);assertNull(route.held());
        // Call audio first, then media to the headset, then back to automatic.
        assertEquals(3,watch.applied.size());assertFalse(watch.applied.get(0).media);assertTrue(watch.applied.get(1).media);
    }
    @Test public void aRefusalFailsAtOnce(){
        Watch watch=new Watch();watch.buds();watch.refuse=true;AudioRoute route=new AudioRoute(watch);
        route.choose(row(watch,"speaker").id,0);
        assertFalse(route.switching());assertNotNull(route.state().failed);
    }
    @Test public void timeHeldByAnotherAppDoesNotCount(){
        Watch watch=new Watch();watch.buds();watch.stuck=true;watch.paused=true;AudioRoute route=new AudioRoute(watch);
        route.choose(row(watch,"Buds").id,0);run(route,200,60000);assertTrue(route.switching());assertEquals(1,watch.applied.size());
    }
    @Test public void speakerCanBePickedWithAHeadsetConnected(){
        Watch watch=new Watch();watch.buds();watch.routed=A2DP;AudioRoute route=new AudioRoute(watch);
        route.choose("speaker",0);run(route,200,1000);
        assertEquals("speaker",route.state().checked);assertTrue(watch.applied.get(0).speaker);
    }
    @Test public void aPickedHeadsetThatGoesAwayIsDroppedQuietly(){
        Watch watch=new Watch();watch.buds();AudioRoute route=new AudioRoute(watch);
        route.choose(row(watch,"Buds").id,0);run(route,200,1000);
        watch.outputs.remove(A2DP);watch.calls.remove(SCO);route.devicesChanged();
        assertEquals("auto",route.state().checked);assertNull(route.state().failed);assertNull(route.held());
        assertTrue(watch.applied.get(watch.applied.size()-1).speaker);
    }
    @Test public void aHeadsetThatGoesAwayMidSwitchFailed(){
        Watch watch=new Watch();watch.buds();watch.stuck=true;AudioRoute route=new AudioRoute(watch);
        route.choose(row(watch,"Buds").id,0);watch.outputs.remove(A2DP);watch.calls.remove(SCO);route.devicesChanged();
        assertFalse(route.switching());assertEquals("Buds",route.state().failed);
    }
    @Test public void aNewDeviceDoesNotTakeThePickedOutput(){
        Watch watch=new Watch();AudioRoute route=new AudioRoute(watch);
        route.choose("speaker",0);run(route,200,1000);
        watch.buds();int before=watch.applied.size();route.devicesChanged();
        assertEquals(before+1,watch.applied.size());assertTrue(watch.applied.get(before).speaker);assertEquals("speaker",route.state().checked);
    }
    @Test public void withNoCallTheMarkIsOnTheNextCallsOutput(){
        Watch watch=new Watch();List<AudioRoute.Row> alone=AudioRoute.rows(34,watch.outputs,watch.calls);
        AudioRoute.State state=AudioRoute.idle(alone,null);assertEquals("auto",state.checked);assertEquals(SPEAKER,state.playing);
        watch.buds();List<AudioRoute.Row> rows=AudioRoute.rows(34,watch.outputs,watch.calls);
        assertEquals("Buds",AudioRoute.idle(rows,null).playing.name);
        state=AudioRoute.idle(rows,"speaker");assertEquals("speaker",state.checked);assertEquals(SPEAKER,state.playing);
        // A picked headset that has gone is no longer marked.
        String buds=row(watch,"Buds").id;assertEquals(buds,AudioRoute.idle(rows,buds).checked);
        assertEquals("auto",AudioRoute.idle(alone,buds).checked);
    }
    @Test public void aHeadsetThatGoesAwayOnTheWayToAutomaticIsNotAFailure(){
        Watch watch=new Watch();watch.buds();AudioRoute route=new AudioRoute(watch);
        route.choose("speaker",0);long now=run(route,200,1000);
        watch.stuck=true;route.choose("auto",now);
        watch.outputs.remove(A2DP);watch.calls.remove(SCO);watch.stuck=false;route.devicesChanged();run(route,now+200,now+2000);
        assertEquals("auto",route.state().checked);assertNull(route.state().failed);
    }
    @Test public void pickingAutomaticAgainLetsGo(){
        Watch watch=new Watch();watch.buds();watch.routed=SCO;watch.communication=SCO;AudioRoute route=new AudioRoute(watch);
        route.choose("speaker",0);long now=run(route,200,1000);
        route.choose("auto",now);run(route,now+200,now+2000);
        assertEquals("auto",route.state().checked);assertNull(route.held());
    }
}
