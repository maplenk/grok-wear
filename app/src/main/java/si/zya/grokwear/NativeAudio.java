package si.zya.grokwear;

import android.content.Context;
import android.Manifest;
import android.content.pm.PackageManager;
import android.media.*;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import android.os.SystemClock;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

/** In-memory duplex PCM; microphone starts only after the remote session is ready. */
final class NativeAudio implements AutoCloseable {
    interface Listener { void input(byte[] pcm,float level); void output(float level); void drained(); void failure(String safe); }
    private static final int RATE=24000,FRAME=2048;
    private final Context context; private final AudioManager manager; private final Listener listener;
    private final PcmPlaybackBuffer queue=new PcmPlaybackBuffer();
    private final AtomicBoolean closed=new AtomicBoolean();
    private final Object lock=new Object();
    private volatile AudioRecord record; private volatile AudioTrack track; private volatile AudioEffect[] effects=new AudioEffect[0];
    private AudioFocusRequest focus; private Thread capture,playback;
    /**
     * Settings → Microphone (MicSource): the sources to try and the one in use. A raw source is boosted (MicGain) and
     * muted while the Bot is audible on the speaker; its first ~1.5 s are probed for digital silence. Capture thread only,
     * apart from the swap itself, which holds this monitor.
     */
    private int[] sources={MediaRecorder.AudioSource.VOICE_COMMUNICATION}; private volatile int sourceIndex; private boolean probing,fellBack;
    private long probeBytes; private int probePeak,rawPeak; private final MicGain gain=new MicGain();
    private volatile boolean silent,speakerOut; private long voiceAt=Long.MIN_VALUE/2;
    /**
     * Grok's voice arrives at an ordinary speech level (peaks near full scale, about -19 dBFS on average), which a
     * watch speaker plays too quietly to follow (a Galaxy Watch at full volume). Android's loudness enhancer lifts it
     * by this much and limits the peaks, so it gets louder without clipping. Only on the watch speaker: a headset is
     * loud enough as it is.
     */
    static final int VOICE_BOOST_MB=1000;
    private android.media.audiofx.LoudnessEnhancer boost;
    private final CaptureGate captureGate=new CaptureGate();
    /** A read belongs to one unmuted interval; never accept a result spanning stop/start. */
    static final class CaptureGate {
        private boolean muted=true;private long generation;
        synchronized void mute(boolean value){if(muted!=value){muted=value;generation++;}}
        synchronized long begin(){return muted?-1:generation;}
        synchronized boolean accepts(long ticket){return !muted&&ticket>=0&&ticket==generation;}
        synchronized boolean muted(){return muted;}
    }
    private int oldMode; private boolean changedMode,focusHeld,routed,callMode; private AudioDeviceCallback routes;
    /**
     * Call mode (MODE_IN_COMMUNICATION, and the communication device route() picks) for the call source and for a voice
     * that plays as call audio. A raw source with the voice as media records outside it: on some watches call mode puts
     * every source on the quiet call path. Once on, it stays on until close.
     */
    private void enterCallMode(){
        if(callMode)return;callMode=true;
        if(manager.getMode()!=AudioManager.MODE_IN_COMMUNICATION){manager.setMode(AudioManager.MODE_IN_COMMUNICATION);changedMode=true;}
        route();
        if(android.os.Build.VERSION.SDK_INT>=31&&routes==null){routes=new AudioDeviceCallback(){
            @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added){if(!closed.get())route();}
            @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed){if(!closed.get())route();}};
            manager.registerAudioDeviceCallback(routes,null);}
    }
    /**
     * Like the official Android client: a connected headset (Bluetooth, wired, USB) carries the
     * call, otherwise the built-in speaker; never an earpiece. Re-run when devices come and go.
     */
    private void route(){
        if(android.os.Build.VERSION.SDK_INT<31)return;
        try{AudioDeviceInfo speaker=null,chosen=null;
            for(AudioDeviceInfo device:manager.getAvailableCommunicationDevices()){int type=device.getType();
                if(type==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER){if(speaker==null)speaker=device;}
                else if(type!=AudioDeviceInfo.TYPE_BUILTIN_EARPIECE&&type!=AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE&&chosen==null)chosen=device;}
            if(chosen==null)chosen=speaker;
            if(chosen!=null&&manager.setCommunicationDevice(chosen))routed=true;
        }catch(RuntimeException ignored){}
    }
    private static final int[] HEADSETS={AudioDeviceInfo.TYPE_WIRED_HEADSET,AudioDeviceInfo.TYPE_WIRED_HEADPHONES,AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,AudioDeviceInfo.TYPE_USB_HEADSET,AudioDeviceInfo.TYPE_HEARING_AID,AudioDeviceInfo.TYPE_BLE_HEADSET,AudioDeviceInfo.TYPE_BLE_SPEAKER};
    /**
     * The Bot's voice plays as media on the watch speaker: watches play call audio quietly, and quieter
     * still for its first seconds (found on a Galaxy Watch7). With the call microphone, call mode stays on, so it
     * keeps its voice processing and echo cancelling. A headset keeps call audio, so its call link isn't split
     * from a media link, and so does media volume at zero, so the Bot is never silent.
     */
    static boolean voiceAsMedia(int[] outputs,int mediaVolume){
        if(mediaVolume<=0)return false;
        for(int type:outputs)for(int headset:HEADSETS)if(type==headset)return false;
        return true;
    }
    /** The volume stream matching the usage selected for this call's AudioTrack. */
    static int volumeStream(boolean media){return media?AudioManager.STREAM_MUSIC:AudioManager.STREAM_VOICE_CALL;}
    private volatile boolean media;
    /** Whether this call's voice plays as media; for the problem log. */
    boolean voiceAsMedia(){return media;}
    int volumeStream(){return volumeStream(media);}
    private int[] outputs(){
        try{AudioDeviceInfo[] devices=manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS);int[] types=new int[devices.length];
            for(int i=0;i<devices.length;i++)types[i]=devices[i].getType();return types;}
        catch(RuntimeException unknown){return new int[0];}
    }
    private volatile long framesWritten,framesQueued; private volatile boolean hadOutput;
    /** Whether a call shows its replies as text only: Silent replies is on, or Match watch sound is on and the watch's sound is off. */
    static boolean silentReplies(Context context){
        if(silentAlways(context))return true;
        if(!matchWatchSound(context))return false;
        return watchSoundOff(context);
    }
    /** Cached silence state for the active call, updated immediately via RINGER_MODE_CHANGED_ACTION without per-frame Binder IPC. */
    boolean isSilent(){return silent;}
    static boolean repliesSilent(boolean always,boolean match,boolean soundOff){return always||match&&soundOff;}
    /** Settings → Silent replies, as set: captions only, the Bot's voice muted on the watch. */
    static boolean silentAlways(Context context){try{return context.getSharedPreferences("grokwear_ui",Context.MODE_PRIVATE).getBoolean("silent_replies",false);}catch(RuntimeException unavailable){return false;}}
    /**
     * Settings → Match watch sound: replies are silent too while the watch is on vibrate or mute. Off unless turned on,
     * because the Bot's voice plays as media, which vibrate doesn't silence anywhere else, and many watches stay on vibrate.
     */
    static boolean matchWatchSound(Context context){try{return context.getSharedPreferences("grokwear_ui",Context.MODE_PRIVATE).getBoolean("match_watch_sound",false);}catch(RuntimeException unavailable){return false;}}
    static void setMatchWatchSound(Context context,boolean on){try{context.getSharedPreferences("grokwear_ui",Context.MODE_PRIVATE).edit().putBoolean("match_watch_sound",on).apply();}catch(RuntimeException ignored){}}
    /** The watch's sound toggle: vibrate and mute both count as off. */
    static boolean watchSoundOff(Context context){
        try{AudioManager m=context.getSystemService(AudioManager.class);return m!=null&&m.getRingerMode()!=AudioManager.RINGER_MODE_NORMAL;}catch(RuntimeException unknown){return false;}}
    private volatile android.content.BroadcastReceiver soundToggle;
    /** Zero volume while replies are silent, full otherwise; the stream keeps playing either way. */
    private void applySilence(){AudioTrack t=track;if(t==null||closed.get())return;silent=silentReplies(context);
        try{t.setVolume(silent?0f:1f);}catch(RuntimeException ignored){}android.util.Log.i("GrokWearAudio","voice_output="+(silent?"silent":media?"media":"call"));}
    static void setSilentReplies(Context context,boolean on){try{context.getSharedPreferences("grokwear_ui",Context.MODE_PRIVATE).edit().putBoolean("silent_replies",on).apply();}catch(RuntimeException ignored){}}
    NativeAudio(Context context,Listener listener){this.context=context.getApplicationContext();this.manager=(AudioManager)context.getSystemService(Context.AUDIO_SERVICE);this.listener=listener;}
    void start(boolean initiallyMuted) {
        synchronized(this){userMuted=initiallyMuted;}captureGate.mute(initiallyMuted);
        try {
            if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
                close();listener.failure("Microphone access is required to start voice.");return;
            }
            // Audio focus is always asked for as a call, whichever way the voice plays.
            AudioAttributes attributes=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
            focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener(change->{if(closed.get())return;
                    // Like the official Android client, a short interruption (alarm, timer, assistant)
                    // pauses the call and focus coming back resumes it. A ducking request leaves the
                    // call running; only a permanent loss ends it.
                    if(change==AudioManager.AUDIOFOCUS_GAIN)focusPause(false);
                    else if(change==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)focusPause(true);
                    else if(change==AudioManager.AUDIOFOCUS_LOSS)listener.failure("Audio focus was lost. Start a new call to continue.");
                }).build();
            if(manager.requestAudioFocus(focus)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED)throw new IllegalStateException();
            focusHeld=true;oldMode=manager.getMode();
            int[] devices=outputs();
            media=voiceAsMedia(devices,manager.getStreamVolume(AudioManager.STREAM_MUSIC));
            // No headset: the Bot's voice comes out of the watch itself, where a raw microphone would hear it.
            speakerOut=voiceAsMedia(devices,1);
            sources=MicSource.order(MicSource.get(context));
            if(!MicSource.raw(sources[0])||!media)enterCallMode();
            AudioFormat format=new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
            // ~300 ms of headroom rides out a GC pause or scheduling gap on a watch without polling.
            int out=Math.max(14400,AudioTrack.getMinBufferSize(RATE,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT));
            android.util.Log.i("GrokWearAudio","voice_output="+(media?"media":"call"));
            AudioAttributes voice=media?new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build():attributes;
            track=new AudioTrack.Builder().setAudioAttributes(voice).setAudioFormat(format).setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(out).build();
            if(track.getState()!=AudioTrack.STATE_INITIALIZED)throw new IllegalStateException();
            if(speakerOut){try{boost=new android.media.audiofx.LoudnessEnhancer(track.getAudioSessionId());boost.setTargetGain(VOICE_BOOST_MB);boost.setEnabled(true);}
                catch(RuntimeException unavailable){if(boost!=null)try{boost.release();}catch(RuntimeException ignored){}boost=null;}
                android.util.Log.i("GrokWearAudio","voice_boost "+(boost!=null?"mb="+VOICE_BOOST_MB:"unavailable"));}
            // Silent replies (Settings, or the watch's sound off with Match watch sound): the Bot's voice still streams
            // and plays, so turn-taking and what Grok thinks you heard stay right, but at zero volume; the call shows
            // its captions instead. Flipping the watch's sound mid-call takes effect at once.
            silent=silentReplies(context);if(silent)applySilence();
            if(matchWatchSound(context)){soundToggle=new android.content.BroadcastReceiver(){@Override public void onReceive(Context c,android.content.Intent i){applySilence();}};
                android.content.IntentFilter ringer=new android.content.IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION);
                if(android.os.Build.VERSION.SDK_INT>=33)context.registerReceiver(soundToggle,ringer,Context.RECEIVER_NOT_EXPORTED);else context.registerReceiver(soundToggle,ringer);}
            // The order 0.8.2 used, which watches depend on: the microphone and its echo cancelling are set up before the
            // voice starts, and recording starts after (set up after the voice was already playing, in 0.8.3, a Galaxy
            // Watch played the Bot's voice more quietly).
            synchronized(this){if(!openMic(0,false))throw new IllegalStateException();}
            track.play();
            synchronized(this){if(!startMic())throw new IllegalStateException();}
            capture=new Thread(this::capture,"grok-microphone");playback=new Thread(this::play,"grok-speaker");capture.start();playback.start();
        }catch(SecurityException revoked){close();listener.failure("Microphone access was revoked. Allow microphone access before starting voice again.");}
        catch(Exception ignored){close();listener.failure("Watch audio could not start. Check microphone access and the audio route.");}
    }
    private void capture(){byte[] buffer=new byte[FRAME];int failedReads=0;try{while(!closed.get()){
        long ticket=captureGate.begin();if(ticket<0){Thread.sleep(20);continue;}
        AudioRecord r=record;if(r==null){if(!closed.get())listener.failure("Microphone capture stopped. Start a new call.");return;}
        int n=r.read(buffer,0,buffer.length,AudioRecord.READ_BLOCKING);
        if(closed.get())return;if(!captureGate.accepts(ticket))continue;
        // Like the official Android client, a failed read is retried; only about 2 s of failures end the call,
        // unless a raw source can hand over to call audio first.
        if(n<=0){if(++failedReads>=40){failedReads=0;if(fallback(r))continue;listener.failure("Microphone capture stopped. Start a new call.");return;}Thread.sleep(50);continue;}
        failedReads=0;
        if(probe(r,buffer,n))continue;
        shape(buffer,n);
        byte[] pcm=Arrays.copyOf(buffer,n);try{listener.input(pcm,level(pcm));}finally{Arrays.fill(pcm,(byte)0);}
    }}catch(InterruptedException ignored){Thread.currentThread().interrupt();}catch(Exception ignored){if(!closed.get())listener.failure("Microphone capture failed.");}finally{Arrays.fill(buffer,(byte)0);}}
    /**
     * Opens the first source from index that initialises and, if start and not muted, starts recording. Call audio
     * gets echo cancelling, as before. Caller holds this monitor. False when no source is left.
     */
    private boolean openMic(int from,boolean start){
        int in=Math.max(FRAME*4,AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT));
        for(int i=from;i<sources.length;i++){
            if(closed.get())return false;
            int source=sources[i];AudioRecord candidate=null;AudioEffect[] list=new AudioEffect[0];
            try{
                if(!MicSource.raw(source))enterCallMode();
                candidate=new AudioRecord.Builder().setAudioSource(source)
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
                    .setBufferSizeInBytes(in).build();
                if(candidate.getState()!=AudioRecord.STATE_INITIALIZED)throw new IllegalStateException();
                list=effectsFor(source,candidate.getAudioSessionId());
                if(start&&!captureGate.muted()){
                    candidate.startRecording();
                    if(candidate.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IllegalStateException();
                }
            }catch(SecurityException revoked){release(list);if(candidate!=null)try{candidate.release();}catch(Exception ignored){}throw revoked;}
            catch(Exception failed){
                android.util.Log.w("GrokWearAudio","mic_source_failed="+MicSource.name(source));
                release(list);if(candidate!=null)try{candidate.release();}catch(Exception ignored){}continue;
            }
            record=candidate;effects=list;sourceIndex=i;probing=MicSource.raw(source)&&i+1<sources.length;probeBytes=0;probePeak=0;
            // close() may have run meanwhile; it releases what it finds, so release what it couldn't have seen.
            if(closed.get()){record=null;effects=new AudioEffect[0];try{candidate.stop();}catch(Exception ignored){}try{candidate.release();}catch(Exception ignored){}release(list);return false;}
            android.util.Log.i("GrokWearAudio","mic_source="+MicSource.name(source)+(probing?" probing":""));
            return true;
        }
        return false;
    }
    /**
     * Starts recording on the source openMic set up before the voice played, unless muted (unmuting starts it later).
     * A raw source that won't start hands over to the next, started at once. Caller holds this monitor.
     */
    private boolean startMic(){
        AudioRecord r=record;if(r==null)return false;if(captureGate.muted())return true;
        try{r.startRecording();if(r.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IllegalStateException();return true;}
        catch(SecurityException revoked){throw revoked;}
        catch(Exception failed){
            android.util.Log.w("GrokWearAudio","mic_source_failed="+MicSource.name(sources[sourceIndex]));
            AudioEffect[] old=effects;record=null;effects=new AudioEffect[0];
            try{r.release();}catch(Exception ignored){}release(old);
            return openMic(sourceIndex+1,true);
        }
    }
    /**
     * Call audio: echo cancelling on, as before. A raw source records as it is: echo cancelling, noise suppression and
     * gain control the platform attaches by default are switched off (on an OPPO Watch X they swallowed speech after the
     * Bot spoke). The effects are kept to be released with the recorder.
     */
    private static AudioEffect[] effectsFor(int source,int session){
        java.util.ArrayList<AudioEffect> list=new java.util.ArrayList<>();
        if(!MicSource.raw(source)){
            if(AcousticEchoCanceler.isAvailable()){AcousticEchoCanceler echo=AcousticEchoCanceler.create(session);
                if(echo!=null){list.add(echo);try{echo.setEnabled(true);}catch(RuntimeException failed){release(list.toArray(new AudioEffect[0]));throw failed;}}}
            return list.toArray(new AudioEffect[0]);
        }
        for(int kind=0;kind<3;kind++){AudioEffect effect=null;
            try{
                if(kind==0&&AcousticEchoCanceler.isAvailable())effect=AcousticEchoCanceler.create(session);
                else if(kind==1&&NoiseSuppressor.isAvailable())effect=NoiseSuppressor.create(session);
                else if(kind==2&&AutomaticGainControl.isAvailable())effect=AutomaticGainControl.create(session);
                if(effect!=null){list.add(effect);effect.setEnabled(false);}
            }catch(RuntimeException unavailable){}
        }
        return list.toArray(new AudioEffect[0]);
    }
    private static void release(AudioEffect[] list){if(list!=null)for(AudioEffect effect:list)if(effect!=null)try{effect.release();}catch(Exception ignored){}}
    /** Replaces a raw source that failed or heard silence with the next one, call audio. Capture thread only. */
    private boolean fallback(AudioRecord current){
        synchronized(this){
            if(closed.get()||record!=current||sourceIndex+1>=sources.length)return false;
            android.util.Log.w("GrokWearAudio","mic_fallback from="+MicSource.name(sources[sourceIndex]));
            AudioEffect[] old=effects;record=null;effects=new AudioEffect[0];fellBack=true;
            try{current.stop();}catch(Exception ignored){}try{current.release();}catch(Exception ignored){}release(old);
            try{return openMic(sourceIndex+1,true);}catch(SecurityException revoked){return false;}
        }
    }
    /** Watches a raw source's first ~1.5 s of unmuted capture; true when it heard digital silence and was replaced. */
    private boolean probe(AudioRecord current,byte[] pcm,int n){
        if(!probing)return false;
        probePeak=Math.max(probePeak,MicSource.peak(pcm,n));probeBytes+=n;
        if(probePeak>MicSource.SILENT_PEAK){probing=false;return false;}
        if(probeBytes<MicSource.PROBE_BYTES)return false;
        probing=false;return fallback(current);
    }
    /**
     * A raw source only: silence while the Bot is audible on the watch speaker and briefly after (no echo cancelling,
     * so the caller would interrupt with the Bot's own voice), and otherwise the boost for quiet microphones.
     */
    private void shape(byte[] pcm,int n){
        if(!MicSource.raw(sources[sourceIndex]))return;
        long now=SystemClock.elapsedRealtime();
        if(hadOutput&&!focusPaused)voiceAt=now;
        boolean gate=MicSource.echoGate(true,speakerOut,silent,now-voiceAt);
        gain.process(pcm,n,!gate);if(!gate&&gain.prePeak>rawPeak)rawPeak=gain.prePeak; // The Bot's own echo doesn't count.
        if(gate)Arrays.fill(pcm,0,n,(byte)0);
    }
    /** For Report a problem: the microphone a call used when it wasn't call audio, as " · recognition mic". */
    String micNote(){
        int source=sources[sourceIndex];
        if(!MicSource.raw(source))return fellBack?" · call mic after "+MicSource.name(sources[0])+" mic":"";
        return " · "+MicSource.name(source)+" mic";
    }
    // The microphone records only when the caller hasn't muted and no other app holds audio focus.
    private boolean userMuted=true;private volatile boolean focusPaused;
    synchronized void mute(boolean value){userMuted=value;applyCapture();}
    private synchronized void focusPause(boolean paused){
        if(focusPaused==paused)return;focusPaused=paused;applyCapture();
        AudioTrack t=track;try{if(t!=null){if(paused)t.pause();else t.play();}}catch(Exception ignored){if(!closed.get())listener.failure("Watch audio could not resume.");}
    }
    private void applyCapture(){boolean off=userMuted||focusPaused;if(captureGate.muted()==off)return;captureGate.mute(off);try{AudioRecord r=record;if(r!=null){if(off)r.stop();else r.startRecording();}}catch(Exception ignored){if(!closed.get())listener.failure("Microphone could not change mute state.");}}
    void output(byte[] pcm){if(closed.get()||pcm==null||pcm.length==0)return;
        PcmPlaybackBuffer.Admission admission;int queued;
        synchronized(lock){if(closed.get())return;admission=queue.offer(pcm);queued=queue.size();
            if(admission==PcmPlaybackBuffer.Admission.ACCEPTED){framesQueued+=pcm.length/2;hadOutput=true;lock.notifyAll();return;}}
        if(admission==PcmPlaybackBuffer.Admission.CLOSED)return;
        // Counts only: never put audio, captions, account identifiers or credentials in logs.
        android.util.Log.w("GrokWearAudio","playback_reject cause="+admission+" incoming_bytes="+pcm.length+" queued_bytes="+queued+" capacity_bytes="+queue.capacity());
        listener.failure(admission==PcmPlaybackBuffer.Admission.INVALID_FORMAT
                ?"Grok returned an unsupported audio format. Call ended."
                :"Voice reply exceeded the watch's playback buffer. Call ended.");
    }
    private void play(){byte[] scratch=new byte[FRAME];float[] writtenLevel=new float[1];
        PcmPlaybackBuffer.Writer writer=(pcm,offset,length)->{
            int n=track.write(pcm,offset,length,AudioTrack.WRITE_NON_BLOCKING);
            if(n>0&&n<=length&&(n&1)==0)writtenLevel[0]=level(pcm,offset,n);
            return n;
        };
        try{while(!closed.get()){
            int n=0;boolean drained=false;
            synchronized(lock){
                if(closed.get()||track==null)return;
                // The same lock covers copying, nonblocking write and interrupt/flush. No old
                // speech remains outside the ring to be written after a caller interrupts it.
                if(queue.size()>0){n=queue.writeTo(writer,scratch);if(n>0)framesWritten+=n/2;}
                else if(hadOutput&&Integer.toUnsignedLong(track.getPlaybackHeadPosition())>=framesWritten){hadOutput=false;drained=true;}
                // Successful writes continue immediately. A full native buffer drains ~1 frame
                // per 42 us, so 20 ms waits keep it topped up; an idle player is woken by
                // output(), interrupt() or close().
                if(n==0&&!drained)lock.wait(hadOutput?20:100);
            }
            if(n<0){listener.failure("Watch speaker playback failed.");return;}
            if(n>0)listener.output(writtenLevel[0]);
            if(drained){listener.output(0);listener.drained();}
        }}catch(InterruptedException ignored){Thread.currentThread().interrupt();}
        catch(Exception ignored){if(!closed.get())listener.failure("Watch speaker playback stopped.");}
        finally{Arrays.fill(scratch,(byte)0);}
    }
    boolean isDrained(){synchronized(lock){return !hadOutput&&queue.size()==0;}}
    /** Frames accepted since the last interrupt. Lock-free for UI captions. */
    long queuedFrames(){return framesQueued;}
    /** Frames actually played since the last interrupt. Lock-free for UI captions. */
    long playedFrames(){AudioTrack t=track;if(t==null)return 0;try{return Math.min(framesWritten,Integer.toUnsignedLong(t.getPlaybackHeadPosition()));}catch(RuntimeException released){return 0;}}
    void interrupt(){synchronized(this){
        synchronized(lock){queue.clear();framesWritten=0;framesQueued=0;hadOutput=false;
        // Flushing restarts the track, except while another app holds audio focus: focus coming back plays it.
        if(track!=null)try{track.pause();track.flush();if(!focusPaused)track.play();}catch(Exception ignored){}lock.notifyAll();}}listener.output(0);}
    static float level(byte[] pcm){return level(pcm,0,pcm.length);}
    private static float level(byte[] pcm,int offset,int length){double sum=0;for(int i=offset;i+1<offset+length;i+=2){short sample=(short)((pcm[i]&255)|(pcm[i+1]<<8));sum+=(double)sample*sample;}return length<2?0:(float)Math.min(1,Math.sqrt(sum/(length/2))/10000.0);}
    @Override public void close(){if(!closed.compareAndSet(false,true))return;captureGate.mute(true);
        android.content.BroadcastReceiver toggle=soundToggle;soundToggle=null;if(toggle!=null)try{context.unregisterReceiver(toggle);}catch(Exception ignored){}
        AudioRecord r=record;if(r!=null)try{r.stop();}catch(Exception ignored){}
        if(capture!=null)capture.interrupt();if(playback!=null)playback.interrupt();
        synchronized(lock){queue.close();framesWritten=0;framesQueued=0;hadOutput=false;lock.notifyAll();
            if(track!=null){try{track.pause();track.flush();track.release();}catch(Exception ignored){}track=null;}
            if(boost!=null){try{boost.release();}catch(Exception ignored){}boost=null;}}
        // The capture read is unblocked by stop before release.
        if(capture!=null&&capture!=Thread.currentThread())try{capture.join(250);}catch(InterruptedException ignored){Thread.currentThread().interrupt();}
        if(r!=null)try{r.release();}catch(Exception ignored){}record=null;
        release(effects);effects=new AudioEffect[0];
        // Levels only, never audio: how loud a raw microphone was before the boost, and the boost it reached.
        if(MicSource.raw(sources[0]))android.util.Log.i("GrokWearAudio","mic_summary source="+MicSource.name(sources[sourceIndex])+" fell_back="+fellBack
            +" raw_peak="+rawPeak+" gain="+String.format(java.util.Locale.ROOT,"%.1f",gain.gain()));
        if(android.os.Build.VERSION.SDK_INT>=31){if(routes!=null)try{manager.unregisterAudioDeviceCallback(routes);}catch(Exception ignored){}if(routed)try{manager.clearCommunicationDevice();}catch(Exception ignored){}}
        if(changedMode)try{if(manager.getMode()==AudioManager.MODE_IN_COMMUNICATION)manager.setMode(oldMode);}catch(Exception ignored){}
        if(focusHeld)try{manager.abandonAudioFocusRequest(focus);}catch(Exception ignored){}
    }
}
