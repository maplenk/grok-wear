package si.zya.grokwear;

import static org.junit.Assert.*;
import android.media.MediaRecorder;
import org.junit.Test;

public class MicSourceTest {
    private static final int CALL=MediaRecorder.AudioSource.VOICE_COMMUNICATION,RECOGNITION=MediaRecorder.AudioSource.VOICE_RECOGNITION,PLAIN=MediaRecorder.AudioSource.MIC;

    @Test public void callAudioStaysTheDefaultAndOnlySource(){
        assertArrayEquals(new int[]{CALL},MicSource.order(MicSource.CALL));
        assertEquals("an unknown saved value is call audio",MicSource.CALL,MicSource.valid(7));
        assertArrayEquals(new int[]{CALL},MicSource.order(-1));
    }
    @Test public void aRawChoiceFallsBackToCallAudio(){
        assertArrayEquals(new int[]{RECOGNITION,CALL},MicSource.order(MicSource.RECOGNITION));
        assertArrayEquals(new int[]{PLAIN,CALL},MicSource.order(MicSource.PLAIN));
        assertTrue(MicSource.raw(RECOGNITION));assertTrue(MicSource.raw(PLAIN));assertFalse(MicSource.raw(CALL));
    }
    @Test public void aRawMicIsMutedOnlyWhileTheBotIsAudibleOnTheWatch(){
        assertTrue("speaking now",MicSource.echoGate(true,true,false,0));
        assertTrue("the speaker's tail",MicSource.echoGate(true,true,false,MicSource.ECHO_TAIL_MS-1));
        assertFalse("after the tail",MicSource.echoGate(true,true,false,MicSource.ECHO_TAIL_MS));
        assertFalse("a headset carries the voice",MicSource.echoGate(true,false,false,0));
        assertFalse("silent replies",MicSource.echoGate(true,true,true,0));
        assertFalse("call audio cancels its own echo",MicSource.echoGate(false,true,false,0));
    }
    @Test public void peakReadsLittleEndianSamples(){
        byte[] pcm={(byte)0x10,(byte)0x00,(byte)0x00,(byte)0x80,(byte)0xff,(byte)0x7f};
        assertEquals(32768,MicSource.peak(pcm,pcm.length));
        assertEquals(16,MicSource.peak(pcm,2));
        assertEquals(0,MicSource.peak(new byte[64],64));
    }
}
