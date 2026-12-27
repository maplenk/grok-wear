package si.zya.grokwear;

/** A phrase that arrives at once appears a word at a time, so the eye can follow it. */
final class WordPace {
    private WordPace(){}
    static final long STEP_MS=50;
    /** Where the next word after shown ends. Text without spaces, such as Japanese, goes two characters at a time. */
    static int next(String text,int shown){
        int n=text.length(),i=Math.max(0,Math.min(shown,n));
        while(i<n&&Character.isWhitespace(text.charAt(i)))i++;
        if(i<n&&text.charAt(i)>=0x2e80){i=Math.min(n,i+2);if(i<n&&Character.isLowSurrogate(text.charAt(i)))i++;return i;}
        while(i<n&&!Character.isWhitespace(text.charAt(i))&&text.charAt(i)<0x2e80)i++;
        return i;
    }
}
