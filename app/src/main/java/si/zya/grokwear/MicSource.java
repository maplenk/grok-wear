package si.zya.grokwear;

import android.content.Context;
import android.media.MediaRecorder;

/**
 * Settings → Microphone: which source a call records from.
 * - Call audio (the default, as before): Android's call source, with echo cancelling, so you can talk over the Bot.
 * - Voice recognition or Plain mic: for watches whose call source is far too quiet (an OPPO Watch X, a OnePlus Watch 3).
 *   They record raw, so NativeAudio boosts them when quiet (MicGain) and, with no echo cancelling, mutes them while
 *   the Bot speaks on the watch speaker. Tap the Bot's face to interrupt it instead.
 * A raw source that won't open, or that hears digital silence, falls back to call audio for the rest of the call.
 *
 * Adapted from PWBotes' OPPO Watch X build (github.com/PWBotes/grok-wear).
 */
final class MicSource {
    private MicSource(){}
    static final int CALL=0,RECOGNITION=1,PLAIN=2;
    private static final String PREFS="grokwear_ui",KEY="mic_source";

    static int get(Context context){
        try{return valid(context.getApplicationContext().getSharedPreferences(PREFS,Context.MODE_PRIVATE).getInt(KEY,CALL));}
        catch(RuntimeException unavailable){return CALL;}
    }
    static void set(Context context,int value){
        try{context.getApplicationContext().getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putInt(KEY,valid(value)).apply();}
        catch(RuntimeException ignored){}
    }
    static int valid(int value){return value==RECOGNITION||value==PLAIN?value:CALL;}

    /** The sources to try, in order: the chosen one, then call audio if it isn't that already. */
    static int[] order(int setting){
        switch(valid(setting)){
            case RECOGNITION:return new int[]{MediaRecorder.AudioSource.VOICE_RECOGNITION,MediaRecorder.AudioSource.VOICE_COMMUNICATION};
            case PLAIN:return new int[]{MediaRecorder.AudioSource.MIC,MediaRecorder.AudioSource.VOICE_COMMUNICATION};
            default:return new int[]{MediaRecorder.AudioSource.VOICE_COMMUNICATION};
        }
    }
    /** Raw sources get no echo cancelling from the platform, so the app boosts and gates them itself. */
    static boolean raw(int source){return source!=MediaRecorder.AudioSource.VOICE_COMMUNICATION;}
    /** A short name for logs and Report a problem. */
    static String name(int source){
        switch(source){
            case MediaRecorder.AudioSource.VOICE_COMMUNICATION:return "call";
            case MediaRecorder.AudioSource.VOICE_RECOGNITION:return "recognition";
            case MediaRecorder.AudioSource.MIC:return "plain";
            default:return "source_"+source;
        }
    }
    /** How long after the Bot's voice stops a raw mic stays muted, so the speaker's tail isn't heard as the caller. */
    static final long ECHO_TAIL_MS=400;
    /** Whether a raw mic's frame is replaced with silence: the Bot is audible on the watch speaker, or just was. */
    static boolean echoGate(boolean raw,boolean speaker,boolean silent,long sinceVoiceMs){
        return raw&&speaker&&!silent&&sinceVoiceMs<ECHO_TAIL_MS;
    }

    /** Peak sample magnitude of 16-bit little-endian PCM. */
    static int peak(byte[] pcm,int length){int max=0;
        for(int i=0;i+1<length;i+=2){int s=Math.abs((int)(short)((pcm[i]&255)|(pcm[i+1]<<8)));if(s>max)max=s;}
        return max;
    }
    /** Audio whose peak never rose above this is digital silence: a real microphone always has a noise floor. */
    static final int SILENT_PEAK=4;
    /** About 1.5 s of 24 kHz 16-bit mono is heard before a raw source is judged silent. */
    static final long PROBE_BYTES=24000L*2*3/2;
}
