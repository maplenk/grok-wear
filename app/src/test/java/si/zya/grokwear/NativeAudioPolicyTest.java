package si.zya.grokwear;

import org.junit.Test;
import static org.junit.Assert.*;

public class NativeAudioPolicyTest {
    @Test public void initiallyMutedNeverAdmitsCapture() {
        NativeAudio.CaptureGate gate=new NativeAudio.CaptureGate();
        assertTrue(gate.muted());assertEquals(-1,gate.begin());assertFalse(gate.accepts(-1));
        gate.mute(true);assertEquals(-1,gate.begin());
    }
    @Test public void readErrorFromPriorMuteIntervalIsDiscardedEvenAfterUnmute() {
        NativeAudio.CaptureGate gate=new NativeAudio.CaptureGate();gate.mute(false);
        long oldRead=gate.begin();assertTrue(gate.accepts(oldRead));
        gate.mute(true);assertFalse(gate.accepts(oldRead));
        gate.mute(false);assertFalse(gate.accepts(oldRead));assertTrue(gate.accepts(gate.begin()));
    }
    @Test public void repeatedUnmuteDoesNotInvalidateCurrentCapture() {
        NativeAudio.CaptureGate gate=new NativeAudio.CaptureGate();gate.mute(false);
        long read=gate.begin();gate.mute(false);assertTrue(gate.accepts(read));
    }
    @Test(timeout=5000) public void aMutedCaptureSleepsUntilUnmutedOrClosed() throws Exception {
        NativeAudio.CaptureGate gate=new NativeAudio.CaptureGate();
        java.util.concurrent.atomic.AtomicLong ticket=new java.util.concurrent.atomic.AtomicLong(-1);
        Thread capture=new Thread(()->{try{ticket.set(gate.await());}catch(InterruptedException closed){ticket.set(-2);}});capture.start();
        while(capture.getState()!=Thread.State.WAITING)Thread.sleep(1);
        gate.mute(false);capture.join();assertTrue(gate.accepts(ticket.get()));
        gate.mute(true);Thread closing=new Thread(()->{try{gate.await();}catch(InterruptedException closed){ticket.set(-2);}});closing.start();
        closing.interrupt();closing.join();assertEquals(-2,ticket.get());
    }
    @Test public void voicePlaysAsMediaOnTheWatchSpeaker() {
        assertTrue(NativeAudio.voiceAsMedia(new int[]{android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER},7));
        assertTrue(NativeAudio.voiceAsMedia(new int[0],1));
        assertTrue(NativeAudio.voiceAsMedia(new int[]{android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,android.media.AudioDeviceInfo.TYPE_TELEPHONY},7));
    }
    @Test public void headsetsAndMutedMediaKeepCallAudio() {
        int speaker=android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER;
        for(int headset:new int[]{android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO,android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                android.media.AudioDeviceInfo.TYPE_BLE_HEADSET,android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET,android.media.AudioDeviceInfo.TYPE_USB_HEADSET})
            assertFalse(NativeAudio.voiceAsMedia(new int[]{speaker,headset},7));
        assertFalse(NativeAudio.voiceAsMedia(new int[]{speaker},0));
    }
    @Test public void volumeStreamMatchesAudioTrackUsage() {
        assertEquals(android.media.AudioManager.STREAM_MUSIC,NativeAudio.volumeStream(true));
        assertEquals(android.media.AudioManager.STREAM_VOICE_CALL,NativeAudio.volumeStream(false));
    }
    @Test public void pcmMeterHandlesSignedLittleEndianSilenceAndClipping() {
        assertEquals(0,NativeAudio.level(new byte[20]),0);
        assertEquals(0,NativeAudio.level(new byte[0]),0);
        assertEquals(1,NativeAudio.level(new byte[]{0,(byte)128,(byte)255,127}),0);
        assertEquals(.1f,NativeAudio.level(new byte[]{(byte)232,3,24,(byte)252}),.0001f);
    }
}
