package si.zya.grokwear;

import java.util.Locale;

/** Watch state mapping; expression names are shipped desktop design tokens. */
final class AvatarPolicy {
    private static final java.util.Set<String> SHAPES=java.util.Set.of("blob","pebble","bean","egg","squircle","tablet","capsule","cylinder","hex","gem","crystal","wedge","shield","dome","arch","cloud","teardrop","leaf","square","sparkle","clover","flower","heart","house","star","pumpkin","turkey","snowflake");
    private static final java.util.Set<String> COLORS=java.util.Set.of("black","brown","red","orange","yellow","green","cyan","blue","violet","magenta","gray");
    static String colorHex(String value){
        if(value!=null&&value.matches("#[0-9a-fA-F]{3}"))return "#"+value.charAt(1)+value.charAt(1)+value.charAt(2)+value.charAt(2)+value.charAt(3)+value.charAt(3);
        return value;
    }
    static boolean validShape(String shape){return shape!=null&&SHAPES.contains(shape);}
    static boolean validColor(String color){return color!=null&&COLORS.contains(color);}
    /** "lemon" is Grok Bot's old name for yellow. */
    static String savedColor(String color){return "lemon".equals(color)?"yellow":color;}

    // A Bot with no saved look, or one this app doesn't know, gets the look Grok Bot picks from its id. The order of both lists matters.
    private static final String[] DEALT_SHAPES={"blob","pebble","squircle","tablet","wedge","hex","cloud","teardrop"};
    private static final String[] DEALT_COLORS={"brown","red","orange","yellow","green","cyan","blue","violet","magenta","gray"};
    static String shape(org.json.JSONObject bot){String saved=bot.optString("avatarShape","");return validShape(saved)?saved:dealtShape(bot.optString("id",""));}
    static String color(org.json.JSONObject bot){String saved=savedColor(bot.optString("avatarColor",""));return validColor(saved)?saved:dealtColor(bot.optString("id",""));}
    static String dealtShape(String id){
        int t=hash(id);t=(t^t>>>16)*73244475;t=(t^t>>>13)*0xc2b2ae35;
        return DEALT_SHAPES[Integer.remainderUnsigned(t^t>>>16,DEALT_SHAPES.length)];
    }
    /** One step of the mulberry32 generator, seeded with the id's hash. Grok Bot mixes the seed with the same constant twice, which cancels out. */
    static String dealtColor(String id){
        int t=hash(id)+0x6d2b79f5,n=(t^t>>>15)*(1|t);n=n+(n^n>>>7)*(61|n)^n;
        return DEALT_COLORS[(int)(Integer.toUnsignedLong(n^n>>>14)/4294967296d*DEALT_COLORS.length)];
    }
    /** FNV-1a over UTF-16 units, as JavaScript's charCodeAt gives them. */
    private static int hash(String id){int t=0x811c9dc5;for(int i=0;i<id.length();i++)t=(t^id.charAt(i))*16777619;return t;}

    static String state(String raw){String s=raw==null?"idle":raw.toLowerCase(Locale.ROOT);
        if(s.equals("ready")||s.equals("welcome"))return "idle";
        if(s.equals("completed")||s.equals("done")||s.equals("happy"))return "happy";
        if(s.startsWith("reconnect")||s.equals("dropped")||s.equals("confused"))return "confused";
        if(s.equals("error")||s.equals("sad"))return "sad";
        if(s.equals("paused"))return "sleepy";
        if(s.equals("ending"))return "happy";
        return s;
    }
    static String expression(String state){switch(state){
        case "connecting":case "muted":case "sleepy":return "sleepy";
        case "listening":return "calm";
        case "thinking":return "inspecting";
        case "confused":return "confused";
        case "sad":return "sad";
        case "happy":return "happy";
        default:return "neutral";
    }}
    static boolean loops(String state){return state.equals("listening")||state.equals("thinking")||state.equals("speaking")||state.equals("confused");}
    static String clip(String state){switch(state){
        case "listening":return "Idle_D";
        case "thinking":return "Working_B";
        case "speaking":return "Streaming_A";
        case "confused":return "Blocked_A";
        case "sad":return "Blocked_B";
        case "happy":return "Done_A";
        default:return "Idle_B";
    }}
}
