package si.zya.grokwear;

import android.Manifest;
import android.content.Context;
import android.media.AudioManager;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/**
 * Settings → Microphone on a real audio stack: each choice opens, records and closes cleanly, and the watch is left
 * in the audio mode it was in. Emulator only; nothing leaves the device, and the audio is only counted.
 */
@RunWith(AndroidJUnit4.class)
public class MicSourceDeviceTest {
    private static Context app(){return InstrumentationRegistry.getInstrumentation().getTargetContext();}
    private AudioManager manager;private int modeBefore;

    @Before public void grantMicrophone(){
        InstrumentationRegistry.getInstrumentation().getUiAutomation().grantRuntimePermission(app().getPackageName(),Manifest.permission.RECORD_AUDIO);
        manager=app().getSystemService(AudioManager.class);modeBefore=manager.getMode();
    }
    @After public void restoreTheDefault(){MicSource.set(app(),MicSource.CALL);}

    private static final class Run {final AtomicInteger frames=new AtomicInteger();final AtomicReference<String> failure=new AtomicReference<>();int modeDuring;String note;}
    private Run call(int setting)throws Exception{
        MicSource.set(app(),setting);Run run=new Run();
        NativeAudio audio=new NativeAudio(app(),new NativeAudio.Listener(){
            public void input(byte[] pcm,float level){run.frames.incrementAndGet();}
            public void output(float level){}
            public void drained(){}
            public void failure(String safe){run.failure.compareAndSet(null,safe);}
        });
        try{audio.start(false);
            // Past the ~1.5 s probe, so a raw source that hears digital silence has handed over to call audio.
            Thread.sleep(2500);run.modeDuring=manager.getMode();run.note=audio.micNote();
        }finally{audio.close();}
        return run;
    }
    private void assertRecordedAndRestored(Run run){
        assertNull("The call failed: "+run.failure.get(),run.failure.get());
        assertTrue("No microphone frames arrived",run.frames.get()>10);
        assertEquals("The audio mode wasn't put back",modeBefore,manager.getMode());
    }

    @Test public void callAudioRecordsInCallModeAsBefore()throws Exception{
        Run run=call(MicSource.CALL);
        assertRecordedAndRestored(run);
        assertEquals(AudioManager.MODE_IN_COMMUNICATION,run.modeDuring);
        assertEquals("",run.note);
    }
    @Test public void voiceRecognitionRecordsOrHandsOverToCallAudio()throws Exception{
        Run run=call(MicSource.RECOGNITION);
        assertRecordedAndRestored(run);
        assertRawOrFellBack(run,"recognition");
    }
    @Test public void plainMicRecordsOrHandsOverToCallAudio()throws Exception{
        Run run=call(MicSource.PLAIN);
        assertRecordedAndRestored(run);
        assertRawOrFellBack(run,"plain");
    }
    /** With no echo cancelling, a raw mic sends silence while the Bot's voice plays on the speaker, then hears again. */
    @Test public void aRawMicIsSilentWhileTheBotSpeaks()throws Exception{
        MicSource.set(app(),MicSource.PLAIN);
        java.util.concurrent.ConcurrentLinkedQueue<long[]> peaks=new java.util.concurrent.ConcurrentLinkedQueue<>();
        AtomicReference<String> failure=new AtomicReference<>();
        NativeAudio audio=new NativeAudio(app(),new NativeAudio.Listener(){
            public void input(byte[] pcm,float level){peaks.add(new long[]{android.os.SystemClock.elapsedRealtime(),MicSource.peak(pcm,pcm.length)});}
            public void output(float level){}
            public void drained(){}
            public void failure(String safe){failure.compareAndSet(null,safe);}
        });
        try{audio.start(false);Thread.sleep(2000);
            org.junit.Assume.assumeTrue("Only a raw mic is gated, and this one handed over to call audio",audio.micNote().equals(" · plain mic"));
            org.junit.Assume.assumeTrue("Only the watch speaker is gated",audio.voiceAsMedia());
            boolean hears=false;for(long[] p:peaks)if(p[1]>0)hears=true;
            byte[] voice=new byte[24000*2];for(int i=0;i<24000;i++){int v=(int)(8000*Math.sin(i*2*Math.PI*300/24000));voice[2*i]=(byte)v;voice[2*i+1]=(byte)(v>>8);}
            long playing=android.os.SystemClock.elapsedRealtime();audio.output(voice);
            Thread.sleep(800);long during=android.os.SystemClock.elapsedRealtime();
            while(!audio.isDrained()&&android.os.SystemClock.elapsedRealtime()-playing<5000)Thread.sleep(50);
            long after=android.os.SystemClock.elapsedRealtime()+MicSource.ECHO_TAIL_MS+200;Thread.sleep(MicSource.ECHO_TAIL_MS+1200);
            int loudDuring=0,framesDuring=0;boolean heardAfter=false;
            for(long[] p:peaks){if(p[0]>=playing+300&&p[0]<=during){framesDuring++;if(p[1]>0)loudDuring++;}if(p[0]>=after&&p[1]>0)heardAfter=true;}
            assertNull(failure.get());
            assertTrue("No frames while the Bot spoke",framesDuring>3);
            assertEquals("The mic sent sound while the Bot spoke on the speaker",0,loudDuring);
            if(hears)assertTrue("The mic stayed silent after the Bot finished",heardAfter);
        }finally{audio.close();}
    }
    /** While muted nothing is recorded and the microphone thread sleeps; unmuting records again, and closing muted ends it. */
    @Test public void aMutedMicRecordsNothingAndSleeps()throws Exception{
        AtomicInteger frames=new AtomicInteger();AtomicReference<String> failure=new AtomicReference<>();
        NativeAudio audio=new NativeAudio(app(),new NativeAudio.Listener(){
            public void input(byte[] pcm,float level){frames.incrementAndGet();}
            public void output(float level){}
            public void drained(){}
            public void failure(String safe){failure.compareAndSet(null,safe);}
        });
        long most=0;
        try{audio.start(false);Thread.sleep(1500);assertTrue("No microphone frames arrived",frames.get()>10);
            for(int round=0;round<3;round++){
                audio.mute(true);Thread.sleep(300);int muted=frames.get();long before=wakes("grok-microphone");
                Thread.sleep(2000);long woke=wakes("grok-microphone")-before;most=Math.max(most,woke);
                assertEquals("Recorded while muted",muted,frames.get());
                long unmuted=android.os.SystemClock.elapsedRealtime();audio.mute(false);
                while(frames.get()==muted&&android.os.SystemClock.elapsedRealtime()-unmuted<2000)Thread.sleep(5);
                android.util.Log.i("GrokWearMicTest","muted_wakes_in_2s="+woke+" first_frame_after_unmute_ms="+(android.os.SystemClock.elapsedRealtime()-unmuted));
                assertTrue("Silent after unmuting",frames.get()>muted);
            }
            audio.mute(true);Thread.sleep(100);
        }finally{audio.close();}
        for(int i=0;i<20&&wakes("grok-microphone")>=0;i++)Thread.sleep(50);
        assertEquals("The microphone thread outlived the call",-1,wakes("grok-microphone"));assertNull(failure.get());
        assertTrue("Woke "+most+" times in 2 s while muted",most<=5);
    }
    /** How often a thread of this app has gone to sleep, or -1 when there's none by that name. */
    private static long wakes(String name)throws Exception{
        java.io.File[] threads=new java.io.File("/proc/self/task").listFiles();if(threads==null)return -1;
        for(java.io.File thread:threads)try{
            boolean found=false;for(String line:java.nio.file.Files.readAllLines(new java.io.File(thread,"status").toPath())){
                if(line.startsWith("Name:"))found=name.startsWith(line.substring(5).trim());
                else if(found&&line.startsWith("voluntary_ctxt_switches:"))return Long.parseLong(line.substring(24).trim());}
        }catch(java.io.IOException ended){}
        return -1;
    }
    /** An emulator's microphone may hear only digital silence; then the call carries on with call audio. */
    private static void assertRawOrFellBack(Run run,String name){
        if(run.note.equals(" · "+name+" mic"))return;
        assertEquals(" · call mic after "+name+" mic",run.note);
        assertEquals("Call audio runs in call mode",AudioManager.MODE_IN_COMMUNICATION,run.modeDuring);
    }
}
