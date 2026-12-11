package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Which Bot each watch-face complication calls, like the official watch app's: the Main Bot (the default, as before),
 * the Bot called last, or one chosen when the complication was added. Kept per complication on the watch only.
 */
final class ComplicationChoice {
    private ComplicationChoice(){}
    static final String MAIN="main",RECENT="recent",BOT="bot:";
    /** The Bot of the last call that started, for complications set to Most recent. */
    static final String LAST_CALLED="last_called_bot";
    static final String KEY_PREFIX="complication_bot_";
    static String key(int instance){return KEY_PREFIX+instance;}

    static boolean valid(String choice){
        return MAIN.equals(choice)||RECENT.equals(choice)||(choice!=null&&choice.startsWith(BOT)&&choice.length()>BOT.length()&&choice.length()<=BOT.length()+512);
    }

    /**
     * {id,name} of the Bot this choice calls now, from the saved roster ({present, bots, preferences}). A Bot that's
     * gone from the list, Most recent before any call, and anything unreadable fall back to the Main Bot; null when
     * there is no Main Bot either.
     */
    static JSONObject target(String choice,String lastCalled,JSONObject roster)throws Exception{
        String id=RECENT.equals(choice)?(lastCalled==null?"":lastCalled):valid(choice)&&choice.startsWith(BOT)?choice.substring(BOT.length()):"";
        if(!id.isEmpty()&&roster!=null&&roster.optBoolean("present")){
            JSONArray bots=roster.optJSONArray("bots");
            if(bots!=null)for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);
                if(b!=null&&id.equals(b.optString("id"))&&!b.optString("name").isEmpty())return new JSONObject().put("id",id).put("name",b.optString("name"));}
        }
        return GrokTileService.pick(roster).optJSONObject("primary");
    }
}
