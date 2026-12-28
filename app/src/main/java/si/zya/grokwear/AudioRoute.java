package si.zya.grokwear;

import android.media.AudioDeviceInfo;
import java.util.ArrayList;
import java.util.List;

/**
 * Every decision behind a call's audio output choice, apart from the Android calls themselves: which rows to offer,
 * how to move there, when the move really happened, and what to do when a device goes away. The choice lives as long
 * as this object, which is one call.
 *
 * Android only takes requests (AudioTrack.setPreferredDevice, AudioManager.setCommunicationDevice), so a row is
 * reported as chosen only once the playing track says it is routed there. Until a row is picked nothing here touches
 * the call.
 */
final class AudioRoute {
    static final String AUTO="auto",SPEAKER="speaker";
    /** setCommunicationDevice exists from here; before it only AudioTrack.setPreferredDevice can move the voice. */
    static final int COMMUNICATION_DEVICE_SDK=31;
    /** How long a way of switching gets when another way can follow, and how long the last one gets. */
    static final long NEXT_AFTER_MS=4000,FAIL_AFTER_MS=10000;
    /** Matching answers in a row before a switch counts, so a route the system is passing through doesn't. */
    private static final int CONFIRMATIONS=2;

    /** An output or communication device as Android reports it; id is AudioDeviceInfo.getId(). */
    static final class Device {
        final int id,type;final String address,name;
        Device(int id,int type,String address,String name){this.id=id;this.type=type;this.address=address==null?"":address;this.name=name==null?"":name.trim();}
    }
    /** A row of the picker. A headset often appears as several devices (media and call), grouped here. */
    static final class Row {
        final String id,name;final Device media,call;final List<Device> devices;
        private Row(String id,String name,Device media,Device call,List<Device> devices){
            this.id=id;this.name=name;this.media=media;this.call=call;this.devices=devices;}
    }
    /** One way of playing the call: the track's usage, call mode, and the devices to ask for. */
    static final class Plan {
        final boolean media,callMode,speaker;final Device communication,preferred;
        Plan(boolean media,boolean callMode,boolean speaker,Device communication,Device preferred){
            this.media=media;this.callMode=callMode;this.speaker=speaker;this.communication=communication;this.preferred=preferred;}
    }
    /** What the call's audio owner can see and do. apply returns false when Android refuses the request outright. */
    interface Hardware {
        int sdk();List<Device> outputs();List<Device> communicationDevices();int mediaVolume();boolean rawMic();boolean paused();
        boolean apply(Plan plan);
        /** Where the playing track is routed, or null while Android doesn't say. */
        Device routed();
        /** The communication device in force, or null. */
        Device communication();
        /** Where the recorder is routed, or null. */
        Device microphone();
    }
    /** What the picker shows. */
    static final class State {
        final List<Row> rows;final String checked,switching;
        /** Null, or the name of the output a switch couldn't reach ("" when it has none). */
        final String failed;final Device playing,microphone;
        State(List<Row> rows,String checked,String switching,String failed,Device playing,Device microphone){
            this.rows=rows;this.checked=checked;this.switching=switching;this.failed=failed;this.playing=playing;this.microphone=microphone;}
        /** Changes exactly when something on screen would. */
        String signature(){StringBuilder all=new StringBuilder();for(Row row:rows)all.append(row.id).append('=').append(row.name).append(';');
            return all+"|"+checked+"|"+switching+"|"+failed+"|"+describe(playing)+"|"+describe(microphone);}
        private static String describe(Device device){return device==null?"":device.type+":"+device.name;}
    }

    static boolean isSpeaker(int type){return type==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER||type==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE;}
    static boolean isHeadset(int type){for(int headset:NativeAudio.HEADSETS)if(type==headset)return true;return false;}

    /** Grok Bot for Android's order: Bluetooth, wired, other named devices; its Speaker comes after them all. */
    private static int order(Row row){
        int type=row.devices.get(0).type;
        if(type==AudioDeviceInfo.TYPE_BLUETOOTH_SCO||type==AudioDeviceInfo.TYPE_BLUETOOTH_A2DP||type==AudioDeviceInfo.TYPE_HEARING_AID
            ||type==AudioDeviceInfo.TYPE_BLE_HEADSET||type==AudioDeviceInfo.TYPE_BLE_SPEAKER)return 0;
        if(type==AudioDeviceInfo.TYPE_USB_HEADSET&&!row.name.isEmpty())return 2;
        return 1;
    }
    /**
     * Automatic, then each connected headset once, then the watch speaker if it has one. Grok Bot for Android has no
     * Automatic row; its own default (a headset if there is one, else the speaker) is what Automatic does.
     */
    static List<Row> rows(int sdk,List<Device> outputs,List<Device> communication){
        List<Row> rows=new ArrayList<>();rows.add(new Row(AUTO,"",null,null,new ArrayList<>()));
        List<Device> all=new ArrayList<>(outputs);if(sdk>=COMMUNICATION_DEVICE_SDK)all.addAll(communication);
        List<List<Device>> headsets=new ArrayList<>();
        for(Device device:all)if(isHeadset(device.type)){List<Device> group=null;
            for(List<Device> known:headsets)if(sameHeadset(known,device)){group=known;break;}
            if(group==null){group=new ArrayList<>();headsets.add(group);}group.add(device);}
        for(List<Device> group:headsets){
            Device media=null,call=null;
            for(Device device:group){
                // The hands-free (SCO) side carries calls only; a track can't be sent to it without setCommunicationDevice.
                if(media==null&&device.type!=AudioDeviceInfo.TYPE_BLUETOOTH_SCO&&contains(outputs,device))media=device;
                if(call==null&&sdk>=COMMUNICATION_DEVICE_SDK&&contains(communication,device))call=device;}
            // Nothing this Android version can send the voice to: the Bluetooth settings row is the way.
            if(media==null&&call==null)continue;
            Device named=group.get(0);
            rows.add(new Row("headset:"+(named.address.isEmpty()?named.name+"#"+named.type:named.address),named.name,media,call,group));
        }
        List<Row> headsetRows=rows.subList(1,rows.size());headsetRows.sort((a,b)->order(a)-order(b));
        Device speaker=first(outputs,AudioDeviceInfo.TYPE_BUILTIN_SPEAKER);
        if(speaker!=null){List<Device> own=new ArrayList<>();own.add(speaker);
            rows.add(new Row(SPEAKER,"",speaker,first(communication,AudioDeviceInfo.TYPE_BUILTIN_SPEAKER),own));}
        return rows;
    }
    /** The same Bluetooth address, or the same name on a different profile (some watches hide or vary addresses). */
    private static boolean sameHeadset(List<Device> group,Device device){
        for(Device known:group)if(!device.address.isEmpty()&&device.address.equalsIgnoreCase(known.address))return true;
        if(device.name.isEmpty())return false;
        for(Device known:group)if(!known.name.equals(device.name)||known.type==device.type&&!known.address.equalsIgnoreCase(device.address))return false;
        return true;
    }
    private static boolean contains(List<Device> list,Device device){for(Device one:list)if(one.id==device.id&&one.type==device.type)return true;return false;}
    private static Device first(List<Device> list,int type){for(Device device:list)if(device.type==type)return device;return null;}
    static Row find(List<Row> rows,String id){for(Row row:rows)if(row.id.equals(id))return row;return null;}
    private static int[] types(List<Device> list){int[] types=new int[list.size()];for(int i=0;i<types.length;i++)types[i]=list.get(i).type;return types;}

    /** The ways to reach a row, best first. Automatic is what a call does by itself when it starts. */
    static List<Plan> plans(Row row,int sdk,List<Device> outputs,List<Device> communication,int mediaVolume,boolean rawMic){
        boolean modern=sdk>=COMMUNICATION_DEVICE_SDK;
        Device speakerCall=modern?first(communication,AudioDeviceInfo.TYPE_BUILTIN_SPEAKER):null;
        List<Plan> plans=new ArrayList<>();
        if(row.id.equals(AUTO)){
            boolean media=NativeAudio.voiceAsMedia(types(outputs),mediaVolume);
            Device chosen=null;
            if(modern)for(Device device:communication)if(!isSpeaker(device.type)&&device.type!=AudioDeviceInfo.TYPE_BUILTIN_EARPIECE){chosen=device;break;}
            plans.add(new Plan(media,!rawMic||!media,NativeAudio.voiceAsMedia(types(outputs),1),chosen!=null?chosen:speakerCall,null));
        }else if(row.id.equals(SPEAKER)){
            // As media first, as a call without a headset plays (louder on watches); never media at volume zero.
            if(mediaVolume>0)plans.add(new Plan(true,!rawMic,true,speakerCall,row.media));
            plans.add(new Plan(false,true,true,speakerCall,row.media));
        }else{
            // Call audio carries the headset's microphone too. Media moves the voice alone, the watch's mic listening.
            if(row.call!=null)plans.add(new Plan(false,true,false,row.call,null));
            if(row.media!=null&&(row.call==null||mediaVolume>0))plans.add(new Plan(true,!rawMic,false,speakerCall,row.media));
        }
        return plans;
    }
    /** Whether the track being routed to routed means the voice is where this row says. */
    static boolean playsOn(Row row,Device routed){
        if(routed==null)return false;
        if(row.id.equals(AUTO))return true;
        if(row.id.equals(SPEAKER))return isSpeaker(routed.type);
        if(!isHeadset(routed.type))return false;
        for(Device device:row.devices)if(device.id==routed.id||!device.address.isEmpty()&&device.address.equalsIgnoreCase(routed.address)
            ||!device.name.isEmpty()&&device.name.equals(routed.name))return true;
        return false;
    }
    /** A call-audio plan also needs the communication device to have changed: the track follows it. */
    private boolean arrived(Row row,Plan plan){
        Device routed=hardware.routed();
        if(!playsOn(row,routed))return false;
        if(row.id.equals(AUTO))return plan.media||plan.communication==null||isSpeaker(plan.communication.type)||isHeadset(routed.type);
        if(plan.media||plan.communication==null)return true;
        Device now=hardware.communication();return now!=null&&playsOn(row,now);
    }

    private final Hardware hardware;
    private String choice=AUTO,pending;
    private Row target;
    private List<Plan> attempts=new ArrayList<>();
    private int attempt,confirmations;private long since;
    private String failed;
    /** The chosen row's name, for saying what couldn't be reached. */
    private String targetName="";
    AudioRoute(Hardware hardware){this.hardware=hardware;}

    /** True while a switch is under way: tick() should keep coming, and the track needs something to play. */
    boolean switching(){return pending!=null;}
    /** The plan the system's own routing must not override, or null while the call runs by itself. */
    Plan held(){return pending==null&&choice.equals(AUTO)||attempt>=attempts.size()?null:attempts.get(attempt);}
    private List<Row> rows(){return rows(hardware.sdk(),hardware.outputs(),hardware.communicationDevices());}

    void choose(String id,long now){
        List<Row> rows=rows();Row row=find(rows,id);
        if(row==null||id.equals(pending))return;
        if(pending==null&&id.equals(choice)&&(id.equals(AUTO)||playsOn(row,hardware.routed())))return;
        failed=null;
        pending=id;target=row;targetName=row.name;
        attempts=plans(row,hardware.sdk(),hardware.outputs(),hardware.communicationDevices(),hardware.mediaVolume(),hardware.rawMic());
        attempt=-1;next(now);
    }
    private void next(long now){
        while(++attempt<attempts.size()){since=now;confirmations=0;if(hardware.apply(attempts.get(attempt)))return;}
        failed=targetName;automatic();
    }
    /** Back to what the call does by itself. */
    private void automatic(){
        pending=null;choice=AUTO;
        List<Row> rows=rows();target=rows.get(0);
        attempts=plans(target,hardware.sdk(),hardware.outputs(),hardware.communicationDevices(),hardware.mediaVolume(),hardware.rawMic());
        attempt=0;if(!attempts.isEmpty())hardware.apply(attempts.get(0));
    }
    /** Checks a switch under way against where the voice really is. */
    void tick(long now){
        if(pending==null)return;
        // Another app holds audio focus: the track is paused and can't show where it would play.
        if(hardware.paused()){since=now;return;}
        if(arrived(target,attempts.get(attempt))){
            if(++confirmations>=CONFIRMATIONS){choice=pending;pending=null;}
            return;
        }
        confirmations=0;
        if(now-since>=(attempt+1<attempts.size()?NEXT_AFTER_MS:FAIL_AFTER_MS))next(now);
    }
    /** A device came or went. Without a choice the call's own routing handles it, as it always has. */
    void devicesChanged(){
        String wanted=pending!=null?pending:choice;
        if(wanted.equals(AUTO)){
            // Still on the way back to Automatic: what that means has just changed.
            if(pending!=null){attempts=plans(rows().get(0),hardware.sdk(),hardware.outputs(),hardware.communicationDevices(),hardware.mediaVolume(),hardware.rawMic());
                attempt=0;hardware.apply(attempts.get(0));}
            return;
        }
        Row row=find(rows(),wanted);
        // Grok Bot for Android drops a picked device that disconnects without a word; only a switch still under way failed.
        if(row==null){if(pending!=null)failed=targetName;automatic();return;}
        target=row;
        // A new device may have pulled the voice over; ask for the chosen one again.
        if(pending==null&&attempt<attempts.size())hardware.apply(attempts.get(attempt));
    }
    /**
     * The picker with no call: nothing moves, so the mark is on what the next call will be asked to use, and playing
     * is what it would sound on: that output, else Grok Bot's own default, a headset before the watch.
     */
    static State idle(List<Row> rows,String next){
        Row picked=next==null?null:find(rows,next),sounds=picked;
        if(sounds==null)for(Row row:rows)if(!row.id.equals(AUTO)){sounds=row;break;}
        return new State(rows,picked==null?AUTO:picked.id,"",null,sounds==null?null:sounds.devices.get(0),null);
    }
    State state(){
        List<Row> rows=rows();Device routed=hardware.routed();
        String checked="";
        if(pending==null){Row row=find(rows,choice);
            if(row!=null&&(choice.equals(AUTO)||playsOn(row,routed)))checked=choice;}
        return new State(rows,checked,pending==null?"":pending,failed,routed,hardware.microphone());
    }
}
