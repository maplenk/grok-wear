package si.zya.grokwear;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Follows work that goes on after a Bot's first reply (FollowOn says how), for up to two hours. While the reply alert
 * listens (its first ten minutes) it asks for a look when the chat moves. After that, or if Android has ended the reply
 * alert, an alarm every few minutes starts a short job: holding a connection open for an hour would drain the watch. The
 * alarm keeps the time, since Android may hold a job with a delay back to run it with others; the job, an expedited one,
 * may use the network, which an alarm's receiver may not. Both work in Doze, if less often.
 *
 * What is followed is kept encrypted, for the sign-in it began under, and dropped once its time is up, whether or not
 * the watch has been online, or after a restart. Android's alarm and job carry nothing of it.
 */
public final class LongWork extends JobService {
    private static final int ID=0x4c57;
    private static final long LOST_MS=11*60_000L,BACKUP_MS=5*60_000L;
    // READS asks Grok, and can take a while; TIDY only touches what's saved.
    private static final ExecutorService READS=thread("grok-long-work"),TIDY=thread("grok-long-work-tidy");
    private static ExecutorService thread(String name){return Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,name);t.setDaemon(true);return t;});}
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    // STATE guards the saved work, LOOK lets one look run at a time. epoch: a look begun before a stop says nothing.
    private static final Object STATE=new Object(),LOOK=new Object();
    private static volatile int epoch;
    /** Each Bot's newest message, as its work's gen: from the moment one is sent, looks at older work say nothing. */
    private static final Map<String,String> LATEST=new ConcurrentHashMap<>();
    static String begin(String botId){String gen=java.util.UUID.randomUUID().toString();LATEST.put(botId,gen);return gen;}
    private static final String MUTED="muted";
    private static boolean latest(String botId,String gen){String newest=LATEST.get(botId);return newest==null||newest.equals(gen);}
    /** A job is looking now: scheduling another would stop it. */
    private static volatile boolean busy;

    private interface Change{void on(JSONObject works)throws Exception;}
    private static GrokVault vault(Context context){return new GrokVault(context.getApplicationContext(),".follow-on-v1");}
    private static int boot(Context context){return android.provider.Settings.Global.getInt(context.getContentResolver(),android.provider.Settings.Global.BOOT_COUNT,0);}
    private static void change(Context context,Change change){change(context,1000,change);}
    /** Changes what's followed ({Bot id: work}), less what's over, saves it and sets the alarm for the earliest look, no sooner than soonest. Whether any is left. */
    private static boolean change(Context context,long soonest,Change change){
        synchronized(STATE){try{GrokVault vault=vault(context);JSONObject works;try{works=SameJson.copy(vault.read());}catch(Exception unreadable){works=new JSONObject();}
            String before=works.toString();change.on(works);int boot=boot(context);for(String id:keys(works))if(FollowOn.over(works.getJSONObject(id),boot,System.currentTimeMillis()))works.remove(id);
            if(!works.toString().equals(before))vault.write(works);
            long due=Long.MAX_VALUE;for(Iterator<String> ids=works.keys();ids.hasNext();)due=Math.min(due,works.getJSONObject(ids.next()).optLong("due"));
            alarm(context,due==Long.MAX_VALUE?-1:Math.max(soonest,due-System.currentTimeMillis()));return works.length()>0;
        }catch(Exception unsaved){android.util.Log.w("GrokWear","follow-on not saved: "+unsaved.getClass().getSimpleName());return false;}}
    }
    private static JSONObject work(Context context,String botId){synchronized(STATE){try{JSONObject work=vault(context).read().optJSONObject(botId);return work==null?null:SameJson.copy(work);}catch(Exception unreadable){return null;}}}

    /** A message was sent (begin gave gen): it replaces what that Bot was followed for before, except agents still out. */
    static void start(Context context,String identity,String botId,String name,String messageId,String gen){
        // One that a newer message has overtaken is still noted: that one takes over the agents it sent out.
        final int began=epoch;READS.execute(()->{if(MUTED.equals(LATEST.get(botId)))return;
        try{BotAccount account=new BotAccount(context);JSONObject work=FollowOn.start(account.place(messageId),identity,name,gen,boot(context),System.currentTimeMillis());if(!botId.equals(work.getString("bot")))throw new IllegalStateException();FollowOn.prefs(work,account.savedBot(botId));
            // The reply alert looks before this; the alarm is for one that Android ended, or never let start.
            work.put("due",System.currentTimeMillis()+LOST_MS);
            change(context,works->{if(began!=epoch)return;for(String id:keys(works))if(!identity.equals(works.getJSONObject(id).optString("identity")))works.remove(id);
                FollowOn.goOn(work,works.optJSONObject(botId),System.currentTimeMillis());works.put(botId,work);});}
        catch(Exception gone){change(context,works->works.remove(botId));}});
    }
    /** Runs one of those below in turn, apart from whoever asked: a reply alert that ends leaves nothing half done. */
    static void run(Runnable work){READS.execute(work);}
    /** For a reply alert that couldn't start. */
    static void startAlone(Context context,String identity,String botId,String name,String messageId){start(context.getApplicationContext(),identity,botId,name,messageId,begin(botId));}
    /** The reply alert buzzed: what it said isn't news any more. */
    static void announced(Context context,JSONObject alert){
        change(context,works->{JSONObject work=works.optJSONObject(alert.optString("bot"));if(work==null)return;
            if(alert.optBoolean("usage")){works.remove(alert.optString("bot"));return;}
            FollowOn.announced(work,alert.optString("entryId"),alert.optLong("entryAt"),alert.optString("text"),!alert.optBoolean("approval")&&!alert.optBoolean("question"));});
    }
    /** The reply alert no longer listens for this Bot: the alarm takes over. */
    static void handOver(Context context,String botId){change(context,works->{JSONObject work=works.optJSONObject(botId);if(work!=null)work.put("due",System.currentTimeMillis()+60_000L);});}
    /** The app was opened: what is over needn't wait for the alarm to go, which a restart takes away. */
    static void tidy(Context context){Context app=context.getApplicationContext();MAIN.postDelayed(()->TIDY.execute(()->change(app,works->{})),10_000);}
    /** The Bot turns out to be muted. */
    static void drop(Context context,String botId){LATEST.put(botId,MUTED);Context app=context.getApplicationContext();TIDY.execute(()->change(app,works->works.remove(botId)));}
    /** Alerts turned off, or signed out: nothing is followed any more. */
    static void cancelAll(Context context){
        epoch++;Context app=context.getApplicationContext();JobScheduler jobs=app.getSystemService(JobScheduler.class);if(jobs!=null)jobs.cancel(ID);
        final long at=System.currentTimeMillis();alarm(app,-1);TIDY.execute(()->change(app,works->{for(String id:keys(works))if(works.getJSONObject(id).optLong("sentAt")<=at)works.remove(id);}));
    }
    private static List<String> keys(JSONObject of){List<String> keys=new ArrayList<>();for(Iterator<String> ids=of.keys();ids.hasNext();)keys.add(ids.next());return keys;}

    /**
     * Looks at a followed Bot's chat, buzzes if it's time, and says when to look again, in milliseconds; -1 when there is
     * nothing more to follow. there: whether whoever asked still is; heard: the Bot's row as an open live stream last gave
     * it, or null.
     */
    static long look(Context context,String botId,BooleanSupplier there,Supplier<JSONObject> heard){
        synchronized(LOOK){final int began=epoch;JSONObject work=work(context,botId);if(work==null)return -1;
            final String gen=work.optString("gen");final BooleanSupplier on=()->there.getAsBoolean()&&began==epoch&&latest(botId,gen);if(!on.getAsBoolean())return -1;boolean end=false,read=false;long next=FollowOn.ASK_MS;JSONObject alert=null;
            // Asleep past its time: Grok isn't asked any more.
            if(FollowOn.over(work,boot(context),System.currentTimeMillis()))end=true;
            else try{BotAccount account=new BotAccount(context);
                if(!account.identity().equals(work.optString("identity")))end=true;
                // Once more after a short wait when all that's missing is that it stays quiet.
                for(int pass=0;pass<3&&!end&&alert==null;pass++){
                    if(pass>0)Thread.sleep(next);if(!on.getAsBoolean())return next;read=false;
                    JSONArray page=account.chatEnd(work);boolean placed=FollowOn.read(work,page);JSONObject row=null;
                    if(placed){int asks=0;for(String agent:FollowOn.open(work)){if(asks++==FollowOn.MOST_ASKS||!on.getAsBoolean())break;FollowOn.status(work,agent,account.agentState(agent),System.currentTimeMillis());}
                        if(!on.getAsBoolean())return next;
                        // Whether the Bot itself is at it only matters once no agent is.
                        row=FollowOn.open(work).isEmpty()?account.freshRow(botId,heard.get()):account.knownRow(botId,heard.get());}
                    JSONObject found=placed?FollowOn.decide(work,page,row,System.currentTimeMillis()):new JSONObject().put("end",System.currentTimeMillis()>work.getLong("until"));
                    end=found.optBoolean("end");next=found.optLong("next",FollowOn.ASK_MS);alert=found.optJSONObject("alert");work.put("refused",0);read=true;
                    // Muted since it was last asked?
                    if(alert!=null&&!FollowOn.open(work).isEmpty()){FollowOn.prefs(work,account.freshRow(botId,heard.get()));if(FollowOn.muted(work)){alert=null;end=true;}}
                    if(BuildConfig.DEBUG)android.util.Log.i("GrokWearProbe","follow placed="+placed+" agents_open="+FollowOn.open(work).size()+" bot_running="+(row==null?"unknown":FollowOn.running(row))+" alert="+(alert!=null)+" end="+end+" next_ms="+next);
                    if(next>FollowOn.SETTLE_MS)break;}
            }catch(InterruptedException stopped){Thread.currentThread().interrupt();return next;}
            catch(GrokCore.Failure no){
                // Signed out, or the chat is gone: over. A gateway can refuse while it restarts, so only the third time running.
                try{int refused=no.rejected&&no.status!=429?work.optInt("refused")+1:0;work.put("refused",refused);end=BotAccount.SIGNED_OUT.equals(no.code)||refused>=3;}catch(Exception impossible){}}
            catch(Exception unread){} // No network, say: tried again.
            // But not for ever.
            if(!read&&System.currentTimeMillis()>work.optLong("until"))end=true;
            final boolean over=end;final long wait=next;final JSONObject say=alert;final boolean[] kept={false};
            // Only if it's still the same work: not replaced by a newer message, stopped or signed out meanwhile.
            change(context,works->{JSONObject now=works.optJSONObject(botId);if(began!=epoch||now==null||!latest(botId,gen)||!gen.equals(now.optString("gen")))return;kept[0]=true;
                long at=System.currentTimeMillis();if(over)works.remove(botId);else works.put(botId,work.put("due",at+FollowOn.pause(work,wait,at)));});
            if(!kept[0])return -1;
            if(say!=null)MAIN.post(()->{if(began==epoch&&latest(botId,gen))ReplyAlertService.show(context,say,say.optLong("atMs"));});
            return over?-1:wait;}
    }

    private static void alarm(Context context,long delay){
        AlarmManager alarms=context.getSystemService(AlarmManager.class);if(alarms==null)return;
        Intent intent=new Intent(context,Due.class);
        try{if(delay<0){PendingIntent set=PendingIntent.getBroadcast(context,ID,intent,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_NO_CREATE);if(set!=null)alarms.cancel(set);}
            else alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,SystemClock.elapsedRealtime()+delay,PendingIntent.getBroadcast(context,ID,intent,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));}
        catch(RuntimeException refused){android.util.Log.w("GrokWear","follow-on alarm refused");}
    }
    /** The alarm: time to look. */
    public static final class Due extends BroadcastReceiver {
        @Override public void onReceive(Context context,Intent intent){
            if(!ReplyAlertService.enabled(context))return;final Context app=context.getApplicationContext();final PendingResult pending=goAsync();
            // Should the job never run (offline, say), there's another try while there's still something to follow; the job sets the alarm it wants.
            TIDY.execute(()->{try{if(change(app,BACKUP_MS,works->{})&&!busy)job(app);}finally{pending.finish();}});
        }
        private static void job(Context context){
            JobScheduler jobs=context.getSystemService(JobScheduler.class);if(jobs==null)return;
            try{JobInfo.Builder job=new JobInfo.Builder(ID,new ComponentName(context,LongWork.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
                if(Build.VERSION.SDK_INT>=31&&jobs.schedule(job.setExpedited(true).build())==JobScheduler.RESULT_SUCCESS)return;
                // Out of its allowance of those (or before Android 12), an ordinary job, late as that may be.
                if(Build.VERSION.SDK_INT>=31)job.setExpedited(false);if(jobs.schedule(job.build())!=JobScheduler.RESULT_SUCCESS)android.util.Log.w("GrokWear","follow-on job refused");
            }catch(RuntimeException refused){android.util.Log.w("GrokWear","follow-on job refused");}
        }
    }
    // The job's own turn, on the main thread; another one, or none, once Android has stopped it.
    private Object turn;private volatile Object current;
    @Override public boolean onStartJob(JobParameters job){
        final Object mine=new Object();turn=current=mine;busy=true;Context app=getApplicationContext();
        READS.execute(()->{try{
            if(ReplyAlertService.enabled(app)){List<String> due=new ArrayList<>();
                synchronized(STATE){try{JSONObject works=vault(app).read();for(String id:keys(works))if(works.getJSONObject(id).optLong("due")<=System.currentTimeMillis()+60_000L)due.add(id);}catch(Exception unreadable){}}
                for(String id:due)if(current==mine)look(app,id,()->current==mine,()->null);
                // Whatever came of it, the alarm for the next look.
                if(current==mine)change(app,works->{});}
            }finally{MAIN.post(()->{if(turn!=mine)return;turn=current=null;busy=false;jobFinished(job,false);});}
        });
        return true;
    }
    // The alarm set before this job tries again.
    @Override public boolean onStopJob(JobParameters job){turn=current=null;busy=false;return false;}
}
