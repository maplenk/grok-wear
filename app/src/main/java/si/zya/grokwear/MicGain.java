package si.zya.grokwear;

/**
 * Digital gain for the raw microphone sources (MicSource), applied in place to 16-bit little-endian mono PCM before
 * it reaches the session. Some watches (an OPPO Watch X, a OnePlus Watch 3) record speech near -45 dBFS from those
 * sources, too quiet for Grok's voice detection to start a turn.
 *
 * A fixed preamp, then slow automatic gain toward a target speech level: it backs off fast when speech is loud and
 * rises slowly. Gain only rises on frames well above the tracked noise floor, and is capped so the noise floor isn't
 * lifted past NOISE_CEILING. A soft knee, then a hard clamp, keep samples from wrapping around.
 * Not thread-safe: the capture thread owns it.
 *
 * Adapted from PWBotes' OPPO Watch X build (github.com/PWBotes/grok-wear).
 */
final class MicGain {
    static final double TARGET_RMS=3500,GATE_RMS=40,NOISE_CEILING=600,KNEE=24000,FULL=32767,PREAMP=4,MAX_GAIN=12;
    private static final double ATTACK=0.5,RELEASE=0.02;
    private double gain=PREAMP,noiseFloor=-1;
    /** The last frame's peak before and after gain, and its sums of squares, for tests and the call's summary. */
    int prePeak,postPeak; double preSumSq,postSumSq; int samples;

    double gain(){return gain;}
    double noiseFloor(){return noiseFloor<0?0:noiseFloor;}

    /** Measures the frame, then applies gain when enabled; a frame that isn't is left as it was, and gain holds. */
    void process(byte[] pcm,int length,boolean enabled){
        samples=length/2;prePeak=0;preSumSq=0;
        for(int i=0;i+1<length;i+=2){int v=(short)((pcm[i]&255)|(pcm[i+1]<<8));preSumSq+=(double)v*v;if(Math.abs(v)>prePeak)prePeak=Math.abs(v);}
        double rms=samples>0?Math.sqrt(preSumSq/samples):0;
        if(!enabled||samples==0){postPeak=prePeak;postSumSq=preSumSq;return;}
        // Noise floor: drops at once to a quieter frame, creeps up slowly.
        if(noiseFloor<0||rms<noiseFloor)noiseFloor=rms;else noiseFloor+=(rms-noiseFloor)*0.005;
        double from=gain,to=gain;
        boolean speech=rms>=GATE_RMS&&rms>=2*noiseFloor;
        double ceiling=Math.max(PREAMP,noiseFloor>0?NOISE_CEILING/noiseFloor:MAX_GAIN);
        double limit=Math.min(MAX_GAIN,ceiling);
        if(rms>0){
            double desired=Math.max(1,Math.min(limit,TARGET_RMS/rms));
            if(desired<gain)to=gain+(desired-gain)*ATTACK;          // Loud: back off quickly.
            else if(speech)to=gain+(desired-gain)*RELEASE;          // Quiet speech: rise slowly.
        }
        if(to>limit&&to>from)to=Math.max(from,limit);
        gain=to;
        postPeak=0;postSumSq=0;
        // The gain ramps across the frame, so a change never clicks.
        for(int i=0,k=0;i+1<length;i+=2,k++){
            double g=from+(to-from)*k/samples;
            int out=clip(((short)((pcm[i]&255)|(pcm[i+1]<<8)))*g);
            pcm[i]=(byte)out;pcm[i+1]=(byte)(out>>8);
            postSumSq+=(double)out*out;if(Math.abs(out)>postPeak)postPeak=Math.abs(out);
        }
    }
    /** Soft knee above KNEE, then a hard clamp: never wraps around. */
    static int clip(double x){
        double a=Math.abs(x);
        if(a>KNEE)a=KNEE+(FULL-KNEE)*Math.tanh((a-KNEE)/(FULL-KNEE));
        long v=Math.round(Math.copySign(Math.min(a,FULL),x));
        return (int)Math.max(-32768,Math.min(32767,v));
    }
}
