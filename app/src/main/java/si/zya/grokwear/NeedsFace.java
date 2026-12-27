package si.zya.grokwear;

import android.content.ComponentName;
import android.content.Context;
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * What the "Needs you" complication shows, decided from the roster the app already saved, and when to ask the watch
 * face for it again. Never any message or request text: only which Bot, its name and its face.
 */
final class NeedsFace {
    private NeedsFace(){}
    enum State { SIGNED_OUT, NONE, ONE, MANY }
    static final class Shown {
        final State state;
        /** How many Bots wait for you. */
        final int count;
        /** The waiting Bot active most recently; with none waiting, the Main Bot. Null when there is neither. */
        final JSONObject bot;
        Shown(State state,int count,JSONObject bot){this.state=state;this.count=count;this.bot=bot;}
        String id(){return bot==null?"":bot.optString("id","");}
        String name(){return bot==null?"":GrokTileService.name(bot.optString("name",""));}
        boolean waiting(){return state==State.ONE||state==State.MANY;}
    }

    /** The Bot list's "Needs you" mark: a question or a request for your OK is waiting. Unread messages don't count. */
    static boolean waits(JSONObject bot){return bot!=null&&bot.optBoolean("awaiting");}

    /**
     * roster is rosterSummary()'s {present, bots, preferences}, or null when signed out. Bots hidden in the account or on
     * this watch don't count; muted Bots do, as in the Bot list.
     */
    static Shown of(JSONObject roster,Set<String> hiddenHere)throws Exception{
        if(roster==null)return new Shown(State.SIGNED_OUT,0,null);
        JSONArray bots=roster.optBoolean("present")?roster.optJSONArray("bots"):null;
        if(bots==null)return new Shown(State.NONE,0,null);
        int count=0;JSONObject latest=null;long latestAt=-1;
        for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);
            if(!waits(b)||b.optString("id").isEmpty()||b.optString("id").length()>512||b.optBoolean("hiddenFromSidebar")||hiddenHere.contains(b.optString("id")))continue;
            count++;long at=b.optLong("lastActivityAt",0);if(at>latestAt){latest=b;latestAt=at;}}
        if(count>0)return new Shown(count==1?State.ONE:State.MANY,count,latest);
        JSONObject primary=GrokTileService.pick(roster).optJSONObject("primary");
        if(primary!=null)for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);if(b!=null&&primary.optString("id").equals(b.optString("id")))return new Shown(State.NONE,0,b);}
        return new Shown(State.NONE,0,null);
    }

    /** Changes exactly when something on the watch face would: the state, the number, the Bot, its name or its face. */
    static int signature(Shown shown){
        JSONObject b=shown.bot;
        return java.util.Objects.hash(shown.state.name(),shown.count,shown.id(),shown.name(),b==null?"":AvatarPolicy.shape(b),b==null?"":AvatarPolicy.color(b),b==null?0:b.optInt("photo"));
    }

    /** What a live Bot row changes on the saved one: the fields a complication can show. Absent fields are left alone, but a row without "awaiting" isn't waiting. */
    static boolean differs(JSONObject saved,JSONObject live){
        if(waits(saved)!=waits(live))return true;
        for(String key:LOOK)if(live.has(key)&&!live.opt(key).equals(saved.opt(key)))return true;
        return live.has("hiddenFromSidebar")&&live.optBoolean("hiddenFromSidebar")!=saved.optBoolean("hiddenFromSidebar");
    }
    static final String[] LOOK={"name","avatarShape","avatarColor"};
    static void apply(JSONObject saved,JSONObject live)throws Exception{
        if(waits(live)){saved.put("awaiting",true);if(live.has("lastActivityAt"))saved.put("lastActivityAt",live.get("lastActivityAt"));}
        else{saved.remove("awaiting");saved.remove("awaitingUserResponse");}
        for(String key:LOOK)if(live.has(key))saved.put(key,live.get(key));
        if(live.has("hiddenFromSidebar"))saved.put("hiddenFromSidebar",live.optBoolean("hiddenFromSidebar"));
    }

    static Set<String> hiddenHere(Context context){
        try{return context.getSharedPreferences("grokwear_ui",Context.MODE_PRIVATE).getStringSet(MainActivity.HIDDEN_BOTS,java.util.Collections.emptySet());}
        catch(RuntimeException unavailable){return java.util.Collections.emptySet();}
    }
    /** Off the main thread: reads the vault. */
    static Shown read(Context context,BotAccount account){
        try{return of(account.rosterSummary(),hiddenHere(context));}catch(Exception signedOutOrUnread){return new Shown(State.SIGNED_OUT,0,null);}
    }
    /** The shown Bot's photo, from the full saved list (the summary has none); "" for a designed face. */
    static String photo(BotAccount account,Shown shown){
        if(shown.bot==null||!shown.bot.has("photo")&&!shown.bot.has("avatarDataUrl"))return "";
        try{JSONArray bots=account.cachedRoster().optJSONArray("bots");
            if(bots!=null)for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);if(b!=null&&shown.id().equals(b.optString("id")))return b.optString("avatarDataUrl","");}}
        catch(Exception unavailable){}
        return "";
    }

    private static final ExecutorService WORK=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"grok-needs-face");t.setDaemon(true);return t;});
    private static final String SHOWN="needs_face_shown";
    private static BotAccount account;
    private static synchronized BotAccount account(Context app){if(account==null)account=new BotAccount(app);return account;}

    /** Something saved changed: ask the watch face to read again, unless it would show the same. */
    static void refresh(Context context){
        Context app=context.getApplicationContext();
        WORK.execute(()->{try{
            int now=signature(read(app,account(app)));
            if(remember(app,now))ComplicationDataSourceUpdateRequester.create(app,new ComponentName(app,NeedsComplicationService.class)).requestUpdateAll();
        }catch(RuntimeException ignored){}});
    }
    /** Keeps what the watch face was last given; false when it's the same as before. */
    static boolean remember(Context context,int signature){
        android.content.SharedPreferences prefs=context.getSharedPreferences("grokwear_ui",Context.MODE_PRIVATE);
        if(prefs.contains(SHOWN)&&prefs.getInt(SHOWN,0)==signature)return false;
        prefs.edit().putInt(SHOWN,signature).apply();return true;
    }

    /**
     * Live Bot rows the app just received: what they say about waiting is saved, so the complication still knows after
     * the app is gone. No network; writes only when something shown differs.
     */
    static void live(Context context,String identity,Collection<JSONObject> rows){
        Context app=context.getApplicationContext();
        // Copied now: listeners on the main thread may go on to change these rows.
        List<JSONObject> copies=new ArrayList<>(rows.size());
        for(JSONObject row:rows)if(row!=null)try{copies.add(SameJson.copy(row));}catch(Exception ignored){}
        if(copies.isEmpty())return;
        WORK.execute(()->{try{account(app).saveLive(identity,copies);}catch(Exception signedOutOrChanged){}});
    }
}
