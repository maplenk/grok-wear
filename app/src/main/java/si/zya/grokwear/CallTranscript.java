package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The last call's words, like the official watch app's call transcript. Made from the call record the app saves to
 * the Bot's chat, so it shows exactly what's being saved. Kept in memory only (VoiceService), never written to disk.
 */
final class CallTranscript {
    private CallTranscript(){}
    /** As many as the watch lists at once; a longer call shows its end, and its chat on the phone has the rest. */
    static final int MAX_TURNS=256;

    /**
     * {botId, botName, durationMs, turns:[{role, text, atMs}]} from the Bot called and its call record. Roles are
     * "user" and "assistant", as chat entries have them, so the transcript reuses the chat's bubbles and reader.
     * Turns with no words are left out.
     */
    static JSONObject from(JSONObject bot,JSONObject record)throws Exception{
        JSONArray turns=new JSONArray(),raw=record==null?null:record.optJSONArray("turns");
        if(raw!=null)for(int i=Math.max(0,raw.length()-MAX_TURNS);i<raw.length();i++){JSONObject t=raw.optJSONObject(i);if(t==null)continue;
            String text=t.optString("text").trim();if(text.isEmpty())continue;
            turns.put(new JSONObject().put("role","user".equals(t.optString("speaker"))?"user":"assistant").put("text",text).put("atMs",t.optLong("atMs",0)));}
        return new JSONObject().put("botId",bot==null?"":bot.optString("id")).put("botName",bot==null?"":bot.optString("name"))
            .put("durationMs",record==null?0:Math.max(0,record.optLong("durationMs"))).put("turns",turns);
    }

    /** The transcript for this Bot, or null when the last call was with another Bot or there is none. */
    static JSONObject forBot(JSONObject last,String botId){
        return last==null||botId==null||botId.isEmpty()||!botId.equals(last.optString("botId"))?null:last;
    }

    static boolean hasWords(JSONObject last){JSONArray turns=last==null?null:last.optJSONArray("turns");return turns!=null&&turns.length()>0;}
}
