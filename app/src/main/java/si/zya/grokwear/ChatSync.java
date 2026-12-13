package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;

/** Match a local send by nonce first, falling back to text only on older chat rows. */
final class ChatSync {
    private static final String[] LIVE_KEYS={"name","title","avatarShape","avatarColor","hasUnread","unreadCount","isRunning","isRunningTurn","isComposingMessage","lastMessagePreview","lastActivityAt","lastViewedAt","awaiting"};
    private ChatSync(){}
    static boolean matches(JSONObject entry,String nonce,String text,long created){
        if(entry==null||!"user".equals(entry.optString("role")))return false;
        String actual=entry.optString("clientNonce","").trim();
        if(nonce!=null&&!nonce.isBlank()){
            if(nonce.equals(actual)||nonce.equals(entry.optString("id")))return true;
            if(!actual.isEmpty())return false;
        }
        return text!=null&&!text.isBlank()&&text.trim().equals(entry.optString("text").trim())
            &&entry.optLong("atMs")>=created-120_000L;
    }
    static boolean found(JSONArray entries,String nonce,String text,long created,boolean needReply){
        boolean replied=false;
        for(int i=entries.length()-1;i>=0;i--){
            JSONObject e=entries.optJSONObject(i);
            if(e==null)continue;
            if("assistant".equals(e.optString("role")))replied=true;
            else if(matches(e,nonce,text,created))return !needReply||replied;
        }
        return false;
    }
    static boolean mergeBotRow(JSONObject into,JSONObject row)throws Exception {
        String before=rowLook(into);
        for(String key:LIVE_KEYS){
            if(row.isNull(key)||("name".equals(key)&&row.optString(key).isBlank()))continue;
            into.put(key,row.get(key));
        }
        boolean status=row.has("isRunning")||row.has("isRunningTurn")||row.has("isComposingMessage")||row.has("hasUnread")||row.has("unreadCount");
        if((status||row.has("awaiting"))&&!row.optBoolean("awaiting"))into.remove("awaiting");
        return !before.equals(rowLook(into));
    }
    private static boolean working(JSONObject b){return b.optBoolean("isRunning")||b.optBoolean("isRunningTurn")||b.optBoolean("isComposingMessage");}
    private static String rowLook(JSONObject b){return b.optString("name")+"|"+b.optString("title")+"|"+b.optString("avatarShape")+"|"+b.optString("avatarColor")+"|"+b.optLong("unreadCount")+"|"+b.optBoolean("hasUnread")+"|"+working(b)+"|"+b.optBoolean("awaiting")+"|"+b.optString("lastMessagePreview");}
}
