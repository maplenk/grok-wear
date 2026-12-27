package si.zya.grokwear;

import org.json.JSONObject;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * A Bot's voice, speed and language, changed as Grok Bot Android 1.33.0 changes them: one field per request,
 * SetGrokBotAgentVoice for Bots run on Grok's server (their owner only) and setAgentVoice on the gateway for the
 * rest, both {id, voiceId?, voiceSpeed?, voiceLanguage?}. The lists are the official app's own, in its order. No
 * Android here, so it can be tested.
 */
final class VoiceSettings {
    private VoiceSettings(){}
    static final String VOICE="voiceId",SPEED="voiceSpeed",LANGUAGE="voiceLanguage",AUTO="auto";
    static final String SERVER_METHOD="SetGrokBotAgentVoice",GATEWAY_METHOD="setAgentVoice";
    static final String FAILED="Couldn't save. Try again.";
    /** SAND_VOICES; a voice's name is its id with a capital. */
    static final String[] VOICES={"altair","ara","atlas","aurora","carina","castor","celeste","claudia","cosmo","eve",
        "helios","helix","iris","kepler","leo","liora","lumen","luna","lux","naksh","orion","perseus","rex","rigel","sal",
        "sirius","ursa","zagan","zenith"};
    /** SAND_VOICE_LANGUAGES, after "auto"; the names are R.array.voice_languages, entry by entry. */
    static final String[] LANGUAGES={"en","ar-EG","ar-SA","ar-AE","bn","ca","zh","da","nl","fi","fr","de","hi","hu","id",
        "it","ja","ko","pl","pt-BR","pt-PT","ru","es-MX","es-ES","sv","th","tr","vi"};

    /** The voice's name; an id this list lacks shows as it is, and no voice as "". */
    static String voiceName(String id){
        for(String known:VOICES)if(known.equals(id))return Character.toUpperCase(id.charAt(0))+id.substring(1);
        return id;
    }
    /** "0.5x" … "2x". */
    static String speedName(double speed){return (speed==Math.rint(speed)?Long.toString((long)speed):Double.toString(speed))+"x";}
    /** The saved row's value: a voice id ("" when the Bot has none), a speed (1 by default) or a language ("auto"). */
    static Object current(JSONObject row,String field){
        if(SPEED.equals(field)){double speed=GrokCore.voiceSpeed(row.opt(SPEED));return speed>0?speed:1d;}
        String value=GrokCore.text(row,field);
        return value.isEmpty()&&LANGUAGE.equals(field)?AUTO:value;
    }
    /** Grok Bot lets only the owner set a server Bot's voice; a gateway Bot's is on your own computer. */
    static boolean editable(JSONObject row){
        return !GrokCore.SERVER_HARNESS.equals(row.optString("harness"))||row.optBoolean("viewerIsOwner",true);
    }
    static String method(JSONObject row){return GrokCore.SERVER_HARNESS.equals(row.optString("harness"))?SERVER_METHOD:GATEWAY_METHOD;}
    /**
     * The request for one change. Only the official values are ever written: there is no "default" voice to choose
     * (the official pickers offer none), speed's default is 1 and language's is "auto".
     */
    static JSONObject body(String botId,String field,Object value)throws Exception {
        boolean known=false;
        if(VOICE.equals(field)){for(String id:VOICES)known|=id.equals(value);}
        else if(SPEED.equals(field)){for(double speed:GrokCore.VOICE_SPEEDS)known|=value instanceof Number&&((Number)value).doubleValue()==speed;}
        else if(LANGUAGE.equals(field)){known=AUTO.equals(value);for(String code:LANGUAGES)known|=code.equals(value);}
        if(!known||botId==null||botId.isEmpty())throw new GrokCore.Failure(FAILED,true);
        return new JSONObject().put("id",botId).put(field,value);
    }
    /**
     * What to keep once Grok confirmed request: the value sent, or the one the server's reply holds for that field
     * (SetGrokBotAgentVoice answers with the Bot; the gateway with nothing).
     */
    static JSONObject confirmed(JSONObject request,JSONObject agent)throws Exception {
        JSONObject kept=new JSONObject();
        for(String field:new String[]{VOICE,SPEED,LANGUAGE}){
            if(!request.has(field))continue;
            Object theirs=agent==null?null:agent.opt(field);
            boolean usable=SPEED.equals(field)?GrokCore.voiceSpeed(theirs)>0:theirs instanceof String&&!((String)theirs).isEmpty();
            kept.put(field,usable?theirs:request.get(field));
        }
        return kept;
    }
    /** Puts confirmed values on a saved Bot row, as the Bot list would hold them ("auto" is no language). */
    static void apply(JSONObject row,JSONObject confirmed)throws Exception {
        if(confirmed.has(VOICE))row.put(VOICE,confirmed.getString(VOICE));
        if(confirmed.has(SPEED))row.put(SPEED,GrokCore.voiceSpeed(confirmed.get(SPEED)));
        if(confirmed.has(LANGUAGE)){String language=confirmed.getString(LANGUAGE);
            if(AUTO.equals(language))row.remove(LANGUAGE);else row.put(LANGUAGE,language);}
    }
    /** A refused sign-in keeps its own words; anything else, a lost reply included, is "couldn't save". */
    static String problem(Exception failure){
        GrokCore.Failure refused=failure instanceof GrokCore.Failure?(GrokCore.Failure)failure:null;
        return refused!=null&&refused.rejected&&(refused.status==401||refused.status==403)?refused.getMessage():FAILED;
    }

    /**
     * Changes on their way, by account, Bot and field, so a late reply only ever touches the Bot and sign-in it was
     * made for. While one is out, that field takes no other; nothing is ever sent again on its own.
     */
    static final class Saves {
        interface Send { JSONObject run()throws Exception; }
        interface Done { void done(String identity,String botId,JSONObject confirmed); }
        private final Executor io,main;
        private final Map<String,Object> pending=new HashMap<>();
        private final Map<String,String> errors=new HashMap<>();
        private Done listener;
        Saves(Executor io,Executor main){this.io=io;this.main=main;}
        synchronized void listen(Done value){listener=value;}
        synchronized Object pending(String identity,String botId,String field){return pending.get(key(identity,botId)+'\n'+field);}
        /** Why this Bot's last change failed, or "". */
        synchronized String error(String identity,String botId){String error=errors.get(key(identity,botId));return error==null?"":error;}
        synchronized void clearError(String identity,String botId){errors.remove(key(identity,botId));}
        private static String key(String identity,String botId){return identity+'\n'+botId;}
        /** False when that field is already being saved: nothing is sent. */
        boolean start(String identity,String botId,String field,Object value,Send send){
            String key=key(identity,botId)+'\n'+field;
            synchronized(this){if(pending.containsKey(key))return false;pending.put(key,value);errors.remove(key(identity,botId));}
            io.execute(()->{
                JSONObject confirmed=null;String error="";
                try{confirmed=send.run();}catch(Exception failure){error=problem(failure);}
                JSONObject result=confirmed;String why=error;
                main.execute(()->{
                    Done done;
                    synchronized(this){pending.remove(key);if(!why.isEmpty())errors.put(key(identity,botId),why);done=listener;}
                    if(done!=null)done.done(identity,botId,result);
                });
            });
            return true;
        }
    }
}
