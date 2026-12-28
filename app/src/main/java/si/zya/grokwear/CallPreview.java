package si.zya.grokwear;

/** Demo call states for preview screens. Made-up words; nothing is sent or called. */
final class CallPreview {
    private CallPreview(){}
    private static final String HELLO="Hey, I'm ready. What are we working on?",
        LONG="Here is your day. The design review is at ten in the small room. Lunch with Sam moved to one o'clock. "
            +"Your train home leaves at six fifteen from platform two, and it looks like rain, so take a jacket. Want me to set a reminder?";
    /** The call screen to show for a preview name, after filling the captions; other names come back as they are. */
    static String apply(String name,CaptionLog log){
        log.clear();
        switch(name){
            case "calling":return "connecting";
            case "connected":case "ambient":return "listening";
            case "ambient_calling":return "connecting";
            case "ambient_muted":return "muted";
            case "captions":log.update(false,HELLO,"");return "speaking";
            case "captions_long":log.update(false,LONG,"");return "speaking";
            case "captions_scrolled":log.update(false,HELLO,"");log.update(true,"What's on today?","");log.update(false,LONG,"");return "listening";
            case "captions_user":log.update(false,HELLO,"");log.update(true,"What is next on my calendar today?","");return "thinking";
            case "captions_muted":log.update(false,HELLO,"");return "muted";
            default:return name;
        }
    }
}
