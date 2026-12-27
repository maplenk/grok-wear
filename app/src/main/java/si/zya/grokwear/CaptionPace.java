package si.zya.grokwear;

/**
 * Captions for silent replies. Playback still runs at zero volume, but nobody hears it, so following it would flash
 * each sentence by at Grok's speaking speed. Each sentence stays up long enough to read instead, and the rest
 * follow after the Bot has finished talking.
 */
final class CaptionPace {
    private CaptionPace(){}
    /** About 200 words a minute, the comfortable end of reading on a small screen; never a flash, never a stall. */
    static final long PER_WORD_MS=300,MIN_MS=1500,MAX_MS=6000;
    static long readMs(String sentence){
        int words=0;boolean in=false;
        if(sentence!=null)for(int i=0,n=sentence.length();i<n;i++){
            if(Character.isWhitespace(sentence.charAt(i)))in=false;
            else if(!in){in=true;words++;}
        }
        return Math.max(MIN_MS,Math.min(MAX_MS,words*PER_WORD_MS));
    }
    /** The sentence to show next: one step at a time, once the shown one has been up for its reading time. */
    static int next(int shown,int last,long shownForMs,String current){
        if(shown>=last)return Math.max(0,last);
        return shownForMs>=readMs(current)?shown+1:shown;
    }
    /** How long until next() would move on, or -1 when the last sentence is showing. */
    static long waitMs(int shown,int last,long shownForMs,String current){return shown>=last?-1:Math.max(0,readMs(current)-shownForMs);}
}
