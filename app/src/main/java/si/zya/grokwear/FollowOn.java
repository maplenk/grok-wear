package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/**
 * "Starting on it now" isn't the end of a long job. After a reply alert, this decides from the Bot's chat alone when the
 * work is done and what is worth a second buzz: what the Bot writes while it, or a cloud agent it handed the work to, is
 * still at it is only how far it is, and the last of it buzzes once everything has settled. A request for your OK or a
 * question buzzes at once. LongWork reads the chat, asks Grok and keeps this state; no Android here, so it can be tested.
 *
 * One piece of work is {bot, name, nonce, sessionId?, identity, gen, boot, sentAt, until, due, prefs, replied, placed,
 * cursor, cursorAt, prior?, said?, saidId?, saidAt?, asked?, misses, idleSince, newest, readTo, readIds, agents: {id: {back, done, doneSince}}}.
 * Everything in the chat up to the cursor has been dealt with; times of entries are Grok's own, the rest the watch's.
 * prefs is whether the Bot was muted when last known; prior, an earlier message whose hand-offs are yet to be read; asked,
 * the request you have yet to answer.
 */
final class FollowOn {
    private FollowOn(){}
    static final long LIMIT_MS=2*60*60_000L,LATE_MS=15*60_000L,SETTLE_MS=10_000L,QUIET_MS=2*60_000L,ASK_MS=60_000L;
    /** The most agents Grok is asked about in one look; the others still count as at work. */
    static final int MOST_ASKS=6;

    static JSONObject start(JSONObject place,String identity,String name,String gen,int boot,long sentAt)throws Exception {
        JSONObject work=new JSONObject().put("bot",place.getString("bot")).put("nonce",place.getString("nonce")).put("name",name).put("identity",identity).put("gen",gen)
            .put("sentAt",sentAt).put("until",sentAt+LIMIT_MS).put("boot",boot).put("prefs",new JSONObject()).put("agents",new JSONObject());
        return place.has("sessionId")?work.put("sessionId",place.getString("sessionId")):work;
    }
    /** A new message in a chat whose Bot still has agents out ("How is it going?"): they're followed on, with what they may have been handed since. */
    static void goOn(JSONObject work,JSONObject before,long now)throws Exception {
        if(before==null||over(before,work.optInt("boot"),now))return;
        for(String key:new String[]{"bot","identity","sessionId"})if(!work.optString(key).equals(before.optString(key)))return;
        for(String id:open(before))work.getJSONObject("agents").put(id,before.getJSONObject("agents").getJSONObject(id));
        if(before.optLong("readTo")==0)work.put("prior",before.optString("prior",before.optString("nonce")));
        else for(String key:new String[]{"readTo","readIds"})if(before.has(key))work.put(key,before.get(key));
    }
    /** Too old to say anything about, or begun before the watch restarted. */
    static boolean over(JSONObject work,int boot,long now){return now>work.optLong("until")+LATE_MS||now<work.optLong("sentAt")-LIMIT_MS||boot!=work.optInt("boot");}
    static void prefs(JSONObject work,JSONObject row)throws Exception {if(row!=null)BotEvents.Waits.copyPrefs(row,work.getJSONObject("prefs"));}
    /** The reply alert has buzzed for this entry; without its id (only an unread count told), for this text. */
    static void announced(JSONObject work,String entryId,long entryAt,String text,boolean reply)throws Exception {
        if(reply)work.put("replied",true);else if(!entryId.isEmpty())work.put("asked",entryId);work.put("misses",0);work.remove("said");work.remove("saidId");work.remove("saidAt");
        if(!entryId.isEmpty())work.put("saidId",entryId).put("saidAt",entryAt);else work.put("said",text);
    }
    /** Whether everything on this page was written after what the reply alert said, which has scrolled off it. */
    private static boolean later(JSONObject work,JSONArray page){long said=work.optLong("saidAt");return said>0&&page.length()>0&&at(page.optJSONObject(0))>said;}
    private static long at(JSONObject entry){return entry==null?0:entry.optLong("timestampMs");}
    private static void moveTo(JSONObject work,JSONObject entry)throws Exception {
        if(!GrokCore.text(entry,"id").isEmpty())work.put("cursor",GrokCore.text(entry,"id"));work.put("cursorAt",Math.max(work.optLong("cursorAt"),at(entry)));
    }
    private static int find(JSONArray page,String key,String value){
        if(!value.isEmpty())for(int i=page.length()-1;i>=0;i--)if(value.equals(GrokCore.text(page.optJSONObject(i),key)))return i;
        return -1;
    }
    /** Where what's not dealt with yet begins, or -1 when this page can't be placed: it may hold only older messages. */
    private static int from(JSONObject work,JSONArray page){
        int seen=find(page,"id",work.optString("cursor"));
        if(!work.optBoolean("placed")){seen=find(page,"clientNonce",work.optString("nonce"));
            // Your message has scrolled off, but the reply that buzzed came after it: so did this whole page.
            if(seen<0&&(find(page,"id",work.optString("saidId"))>=0||later(work,page)))return 0;}
        if(seen>=0)return seen+1;long since=work.optLong("cursorAt");if(since<=0)return -1;
        for(int i=0;i<page.length();i++)if(at(page.optJSONObject(i))>since)return i;
        return page.length();
    }
    /**
     * Places the page (the chat's newest entries, oldest first) and notes the hand-offs in it. False when it can't be
     * placed, so nothing in it may buzz.
     */
    static boolean read(JSONObject work,JSONArray page)throws Exception {
        int from=from(work,page);if(from<0)return false;
        if(!work.optBoolean("placed")&&from>0)moveTo(work,page.getJSONObject(from-1));work.put("placed",true);
        // What the reply alert said is dealt with too.
        if(work.has("saidId")||work.has("said")){int told=-1,first=-1;String id=work.optString("saidId");
            if(!id.isEmpty())told=find(page,"id",id);
            if(told<0&&!id.isEmpty()&&later(work,page)){notes(work,page,0);work.put("cursor",id).put("cursorAt",Math.max(work.optLong("cursorAt"),work.optLong("saidAt")));work.remove("saidId");work.remove("saidAt");return true;}
            // The very same words before a shortened copy of them; of those the earliest, so a later one is still news.
            for(int look=0;look<2&&told<0;look++)for(int i=page.length()-1;i>=from;i--){String words=words(BotEvents.entry(page.optJSONObject(i)));if(words==null)continue;
                first=i;if((told<0||look==1)&&id.isEmpty()&&same(words,work.optString("said"),look==1))told=i;}
            // Not there yet, or put another way in the Bot list: then it was the first thing it said or asked.
            if(told<0){work.put("misses",work.optInt("misses")+1);if(first<0||work.optInt("misses")<3)return false;told=first;}
            // A request it wrote before those words waits for you too: decide() sees whether it's been answered.
            for(int i=Math.min(from,told);i<=told;i++)if(asks(BotEvents.entry(page.optJSONObject(i))))work.put("asked",GrokCore.text(page.optJSONObject(i),"id"));
            notes(work,page,from);if(told>=from-1)moveTo(work,page.getJSONObject(told));work.remove("said");work.remove("saidId");work.remove("saidAt");
        }else notes(work,page,from);
        return true;
    }
    private static boolean asks(JSONObject entry){return entry!=null&&(entry.has("approval")||entry.has("publish")||entry.has("question")||entry.has("widget"));}
    /** What the Bot says to you with this entry, or asks you, answered or not; null when neither. */
    private static String words(JSONObject entry){
        if(entry==null||!asks(entry))return entry==null||!entry.optBoolean("reply")?null:entry.optString("text");
        for(String key:new String[]{"approval","publish"})if(entry.has(key))return entry.optJSONObject(key).optString("line");
        return entry.optJSONObject(entry.has("question")?"question":"widget").optString("prompt");
    }
    /** Which cloud agents were handed work, and which have written back since. */
    private static void notes(JSONObject work,JSONArray page,int from)throws Exception {
        JSONObject agents=work.getJSONObject("agents");long readTo=work.optLong("readTo"),newest=readTo;
        // Two entries can share a time: those read already are known by id.
        JSONObject had=work.optJSONObject("readIds"),ids=had==null?new JSONObject():had;
        // What an earlier message set going, sent on before anyone looked. Off the page, it's older than all of it.
        int start=readTo>0?0:from;if(readTo==0&&work.has("prior"))start=Math.min(start,find(page,"clientNonce",work.optString("prior"))+1);work.remove("prior");
        for(int i=start;i<page.length();i++){JSONObject entry=page.optJSONObject(i);if(entry==null||at(entry)<readTo)continue;String entryId=GrokCore.text(entry,"id");if(at(entry)==readTo&&(entryId.isEmpty()||had!=null&&had.has(entryId)))continue;
            if(at(entry)>newest){newest=at(entry);ids=new JSONObject();}if(at(entry)==newest)ids.put(entryId,true);
            String to=BotEvents.cloudAgent(entry,"toAgent"),back=BotEvents.cloudAgent(entry,"fromAgent");
            if(!to.isEmpty())agents.put(to,new JSONObject());else if(!back.isEmpty())agents.put(back,new JSONObject().put("back",true));}
        work.put("readTo",newest).put("readIds",ids);
    }
    /** Agents still at work as far as the watch knows, the longest unasked first. */
    static List<String> open(JSONObject work){
        JSONObject agents=work.optJSONObject("agents");List<String> open=new ArrayList<>();if(agents==null)return open;
        for(java.util.Iterator<String> ids=agents.keys();ids.hasNext();){String id=ids.next();if(!agents.optJSONObject(id).optBoolean("done"))open.add(id);}
        open.sort((a,b)->Long.compare(agents.optJSONObject(a).optLong("asked"),agents.optJSONObject(b).optLong("asked")));return open;
    }
    /**
     * Grok's word on an agent: done, busy, or unknown, which changes nothing. One that hasn't written back yet is given a
     * minute after Grok calls it done, for its report to reach the Bot.
     */
    static void status(JSONObject work,String agent,String state,long now)throws Exception {
        JSONObject a=work.getJSONObject("agents").optJSONObject(agent);if(a==null)return;a.put("asked",now);
        if(state.equals("busy"))a.remove("doneSince");
        else if(state.equals("done")){if(!a.has("doneSince"))a.put("doneSince",now);if(a.optBoolean("back")||now-a.optLong("doneSince")>=ASK_MS)a.put("done",true);}
    }
    static boolean muted(JSONObject work){return "mute".equals(BotEvents.notifyMode(work.optJSONObject("prefs")));}
    /** The alert this entry gives by the reply alert's own rules, one entry at a time, or null. */
    private static JSONObject alert(JSONObject work,JSONObject entry,long now)throws Exception {
        BotEvents.Waits one=new BotEvents.Waits();one.start(work.getString("bot"),work.optString("name"),"",0);one.prefs(work.getString("bot"),work.getJSONObject("prefs"));
        return one.entry(work.getString("bot"),entry,now);
    }
    private static boolean request(JSONObject alert){return alert!=null&&(alert.optBoolean("approval")||alert.optBoolean("question"));}
    static boolean running(JSONObject row){return row!=null&&(row.optBoolean("isRunning")||row.optBoolean("isRunningTurn")||row.optBoolean("isComposingMessage"));}

    /**
     * What a placed page comes to: {alert?, end?, next}. alert is worded as a reply alert's (BotEvents.Waits); end: nothing
     * more to follow; next: how long until another look tells more. row is the Bot as Grok has it now, or null when that
     * couldn't be read, which counts as still working, and as muted if it was when last known.
     */
    static JSONObject decide(JSONObject work,JSONArray page,JSONObject row,long now)throws Exception {
        JSONObject out=new JSONObject();
        prefs(work,row);if(now>work.getLong("until")+LATE_MS||muted(work))return out.put("end",true);
        int yours=-1;for(int i=0;i<page.length();i++){JSONObject entry=BotEvents.entry(page.optJSONObject(i));if(entry!=null&&entry.optBoolean("user"))yours=i;}
        // It has asked you something: it isn't done until you've answered, or written something else.
        int request=find(page,"id",work.optString("asked"));boolean yourTurn=request>yours&&request(alert(work,BotEvents.entry(page.getJSONObject(request)),now));if(!yourTurn)work.remove("asked");
        boolean handed=!open(work).isEmpty(),working=handed||yourTurn||row==null||running(row),last=now>=work.getLong("until");
        JSONObject ask=null,said=null,asked=null,reply=null;int back=-1,wrote=-1,askedAt=-1;long reveal=0;
        for(int i=Math.max(0,from(work,page));i<page.length();i++){JSONObject e=page.optJSONObject(i);if(e==null||GrokCore.text(e,"id").isEmpty())continue; // The chat doesn't show one without an id either.
            if(!BotEvents.cloudAgent(e,"fromAgent").isEmpty())back=i;
            JSONObject entry=BotEvents.entry(e,i<yours),question=entry.optJSONObject("question");
            if(question!=null&&"open".equals(CallQuestions.state(question,now))&&CallQuestions.heldBack(question,now))reveal=Math.max(1000,question.optLong("revealAtMs")-now+100);
            JSONObject alert=alert(work,entry,now);if(alert==null)continue;
            if(request(alert)){ask=alert;asked=e;askedAt=i;}else{said=alert;reply=e;wrote=i;}}
        String newest=page.length()==0?"":GrokCore.text(page.optJSONObject(page.length()-1),"id");
        if(working)work.put("idleSince",0);else if(work.optLong("idleSince")==0||!newest.equals(work.optString("newest")))work.put("idleSince",now);work.put("newest",newest);
        // It can't go on without you.
        if(ask!=null){moveTo(work,wrote>askedAt?reply:asked);work.put("asked",GrokCore.text(asked,"id"));return tell(out,ask,asked,row).put("next",ASK_MS);}
        if(reveal>0)return out.put("next",Math.min(reveal,ASK_MS));
        // What it writes while it waits for you goes with its request ("Tap Publish"): old news once you've answered.
        if(said!=null&&yourTurn){moveTo(work,reply);said=null;}
        // Its first answer comes as it is, like any reply. Not over a request still waiting for you, whose notice it would replace.
        if(said!=null&&!work.optBoolean("replied")){moveTo(work,reply);work.put("replied",true);return tell(out,said,reply,row).put("next",SETTLE_MS);}
        // Out of time: how far it has come, rather than nothing.
        if(last){if(said!=null)tell(out,said,reply,row);return out.put("end",true);}
        if(working)return out.put("next",ASK_MS);
        long idle=now-work.optLong("idleSince");
        // Nothing new, or an agent's report the Bot has yet to pass on. A plain answer is over as soon as it has settled.
        if(said==null||back>wrote){long quiet=said==null&&work.optBoolean("replied")&&work.getJSONObject("agents").length()==0?SETTLE_MS:QUIET_MS;
            if(idle<quiet)return out.put("next",quiet-idle);if(said==null)return out.put("end",true);}
        if(idle<SETTLE_MS)return out.put("next",SETTLE_MS-idle);
        moveTo(work,reply);return tell(out,said,reply,row).put("end",true);
    }
    /** With its alert, unless you've read that message on another device already. */
    private static JSONObject tell(JSONObject out,JSONObject alert,JSONObject entry,JSONObject row)throws Exception {
        return BotEvents.readAfter(row,at(entry))?out:out.put("alert",alert.put("atMs",at(entry)));
    }
    /** The same message; shortened: one copy may be a preview of it. */
    private static boolean same(String a,String b,boolean shortened){
        a=MessageText.plain(a).replaceAll("\\s+"," ").replaceAll("[….\\s]+$","");b=MessageText.plain(b).replaceAll("\\s+"," ").replaceAll("[….\\s]+$","");
        return a.equals(b)||shortened&&Math.min(a.length(),b.length())>=20&&(a.startsWith(b)||b.startsWith(a));
    }
    /** How long until the next look once the reply alert no longer listens: less often as the work goes on. */
    static long pause(JSONObject work,long next,long now){long age=now-work.optLong("sentAt");return Math.max(next,age<15*60_000L?3*60_000L:age<45*60_000L?5*60_000L:10*60_000L);}
}
