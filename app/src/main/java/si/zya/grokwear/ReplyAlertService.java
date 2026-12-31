package si.zya.grokwear;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import androidx.core.app.NotificationCompat;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * After you send a Bot a message from the watch, keeps the live event stream open in the background and
 * buzzes when the Bot replies (or Grok says it's out of usage, or the Bot or someone on its phone call asks you something), unless that chat is on screen. Grok Bot's own pushes go to its phone app
 * only, so this is the watch's way to hear back. Waits end as BotEvents.Waits says, at most ten minutes.
 * What the Bot goes on with after that first reply is LongWork's; while this listens, it says when to look.
 */
public final class ReplyAlertService extends Service {
    private static final String WATCH="si.zya.grokwear.WATCH_REPLY";
    static final String ACTION_MARK_READ="si.zya.grokwear.MARK_READ";
    // Keep existing channel IDs ("reply_wait", "bot_replies") so users keep their own sound settings when renamed.
    // 0.5.0's "replies" channel had vibration off, and a channel can't be changed once made: "bot_replies" replaced it.
    static final String WAITING="reply_wait",REPLIES="bot_replies",ATTENTION="bot_attention",SYSTEM_ALERTS="system_alerts";
    private static final String OLD_REPLIES="replies";
    private static final int NOTIFICATION=7,REPLY=8;
    static final String OPEN_BOT="open_bot";
    // A reply notice's actions: Reply (watch input + quick replies -> review screen), Mark as read, and Call (opens app).
    static final String REPLY_INPUT="message",TALK_BOT="talk_bot";
    private static final ExecutorService MARK_READ_EXECUTOR=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"grok-mark-read");t.setDaemon(true);return t;});
    /** Non-exported receiver for the "Mark as read" notification action: works even when the app isn't running. */
    public static final class MarkReadReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context context,Intent intent){
            if(intent==null||!ACTION_MARK_READ.equals(intent.getAction()))return;
            String botId=markReadBotId(intent.getStringExtra(OPEN_BOT));
            if(botId.isEmpty())return;
            boolean preview=intent.getBooleanExtra("ui_preview",false);
            Context app=context.getApplicationContext();
            dismiss(app,botId);
            if(preview)return;
            PendingResult pending=goAsync();
            MARK_READ_EXECUTOR.execute(()->{
                try{new BotAccount(app).markRead(botId);}
                catch(Exception ignored){}
                finally{pending.finish();}
            });
        }
    }
    interface MarkReadCall { void markRead(String botId) throws Exception; }
    /** Validates a Bot id carried on a Mark-as-read action; "" when missing or malformed. */
    static String markReadBotId(String raw){return BotEvents.key(raw)?raw:"";}
    /** Pure mark-as-read flow for unit tests: dismisses immediately, then marks read on the server unless preview. */
    static boolean executeMarkRead(String rawBotId,boolean preview,Runnable dismiss,MarkReadCall call){
        String botId=markReadBotId(rawBotId);
        if(botId.isEmpty())return false;
        if(dismiss!=null)dismiss.run();
        if(preview)return true;
        try{if(call!=null)call.markRead(botId);return true;}
        catch(Exception ignored){return false;}
    }
    /** Which notification channel an alert uses: Account & system alerts, Needs your input, or Bot messages. */
    static String channelFor(JSONObject alert){
        if(alert!=null&&alert.optBoolean("usage"))return SYSTEM_ALERTS;
        if(alert!=null&&(alert.optBoolean("approval")||alert.optBoolean("question")))return ATTENTION;
        return REPLIES;
    }
    // The non-exported alias of HomeActivity that our notices, complications and assistant session open; other apps can't start it.
    static final String NOTICE_ACTIVITY="si.zya.grokwear.NoticeActivity";
    static boolean fromNotice(Intent intent){return intent!=null&&intent.getComponent()!=null&&NOTICE_ACTIVITY.equals(intent.getComponent().getClassName());}
    /** The Settings switch. On unless turned off; Android's notification permission is asked for separately. */
    static boolean enabled(Context context){try{return context.getSharedPreferences("grokwear_ui",MODE_PRIVATE).getBoolean("reply_alerts",true);}catch(RuntimeException unavailable){return true;}}
    static void setEnabled(Context context,boolean on){try{context.getSharedPreferences("grokwear_ui",MODE_PRIVATE).edit().putBoolean("reply_alerts",on).apply();}catch(RuntimeException ignored){}}
    /** Starts or extends the wait for this Bot. Call while the app is on screen, as foreground services require. */
    static void watch(Context context,String identity,String botId,String name,String messageId){
        if(!enabled(context))return;
        try{context.startForegroundService(new Intent(context,ReplyAlertService.class).setAction(WATCH)
            .putExtra("identity",identity).putExtra("bot",botId).putExtra("name",name).putExtra("message",messageId));}
        // Left the screen before Android let it start: the alarm looks instead.
        catch(RuntimeException refused){LongWork.startAlone(context,identity,botId,name,messageId);}
    }
    static void stopAll(Context context){LongWork.cancelAll(context);try{context.stopService(new Intent(context,ReplyAlertService.class));}catch(RuntimeException ignored){}}
    /** Signing out: stop waiting and remove reply notices, which carry the old account's Bots and text. */
    static void forget(Context context){
        stopAll(context);NotificationManager manager=context.getSystemService(NotificationManager.class);if(manager==null)return;
        try{for(android.service.notification.StatusBarNotification shown:manager.getActiveNotifications())if(shown.getTag()!=null&&shown.getTag().startsWith("reply:"))manager.cancel(shown.getTag(),shown.getId());}
        catch(RuntimeException ignored){}
    }
    /** The Bot's chat is open, so its reply notification has done its job. */
    static void dismiss(Context context,String botId){
        NotificationManager manager=context.getSystemService(NotificationManager.class);if(manager!=null)manager.cancel(tag(botId),REPLY);
    }
    private static String tag(String botId){return "reply:"+botId;}
    // Each Bot's last view seen live, so only a new one looks through the shown notifications.
    private static final java.util.Map<String,Long> VIEWED=new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * A live Bot row says its chat was read (BotEvents.viewedAt), say on the phone: its notice goes, as the official
     * app dismisses a viewed Bot's notifications. One posted after that read stays.
     */
    static void viewed(Context context,JSONObject row){
        String botId=row==null?"":row.optString("id");long at=BotEvents.viewedAt(row);
        if(botId.isEmpty()||at<=0)return;Long before=VIEWED.put(botId,at);
        JSONObject held=HELD.get(botId);if(held!=null&&BotEvents.readAfter(row,held.optLong("shownAt")>0?held.optLong("shownAt"):held.optLong("heldWall")))HELD.remove(botId,held);
        if(before!=null&&before==at)return;
        NotificationManager manager=context.getSystemService(NotificationManager.class);if(manager==null)return;
        try{for(android.service.notification.StatusBarNotification shown:manager.getActiveNotifications())
            if(tag(botId).equals(shown.getTag())&&shown.getId()==REPLY&&BotEvents.readAfter(row,shown.getPostTime()))manager.cancel(tag(botId),REPLY);}
        catch(RuntimeException ignored){}
    }
    /** Posts a Bot's reply; tapping it starts open, through the non-exported alias, for that Bot. Also used by the debug preview. */
    static void notifyReply(Context context,String botId,String name,String text,Intent open){post(context,REPLIES,botId,name,text,context.getString(R.string.notice_new_reply),open,true);}
    /** Reply, Mark as read, and Call on a Bot's notice. Call opens the app and never starts a call without the screen. */
    private static NotificationCompat.Action[] actions(Context context,String botId,String name,Intent open){
        String who=name==null||name.isEmpty()?context.getString(R.string.bot_your_bot_inline):name;
        // From the tap's intent, so the preview's sample alert keeps its preview extras.
        Intent notice=new Intent(open).setClassName(context,NOTICE_ACTIVITY).putExtra(OPEN_BOT,botId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        // Mutable so the watch's input screen can fill in the typed reply; the intent names its activity, so only extras change.
        // Named again on the copy, where lint can see it: a mutable implicit intent would be a real hole.
        PendingIntent reply=PendingIntent.getActivity(context,("reply:"+botId).hashCode(),new Intent(notice).setClassName(context,NOTICE_ACTIVITY).setAction("reply:"+botId),PendingIntent.FLAG_MUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        androidx.core.app.RemoteInput input=new androidx.core.app.RemoteInput.Builder(REPLY_INPUT).setLabel(context.getString(R.string.notice_reply_to,who)).setChoices(MainActivity.quickReplies(context)).setAllowFreeFormInput(true).build();
        PendingIntent markRead=PendingIntent.getBroadcast(context,("read:"+botId).hashCode(),
            new Intent(context,MarkReadReceiver.class).setAction(ACTION_MARK_READ).putExtra(OPEN_BOT,botId).putExtra("ui_preview",open.getBooleanExtra("ui_preview",false)),
            PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent call=PendingIntent.getActivity(context,("talk:"+botId).hashCode(),new Intent(notice).setAction("talk:"+botId).putExtra(TALK_BOT,true),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new NotificationCompat.Action[]{
            new NotificationCompat.Action.Builder(R.drawable.ic_m_chat,context.getString(R.string.notice_reply),reply).addRemoteInput(input).setAllowGeneratedReplies(false)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).setShowsUserInterface(true).build(),
            new NotificationCompat.Action.Builder(R.drawable.ic_m_visibility,context.getString(R.string.notice_mark_read),markRead)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ).setShowsUserInterface(false).build(),
            new NotificationCompat.Action.Builder(R.drawable.ic_m_call,context.getString(R.string.action_call),call).setShowsUserInterface(true).build()};
    }
    /** Ensures the target alert channel exists with its official display name while keeping existing channel IDs. */
    private static void ensureChannel(Context context,NotificationManager manager,String channelId){
        int nameRes=ATTENTION.equals(channelId)?R.string.channel_attention:SYSTEM_ALERTS.equals(channelId)?R.string.channel_system_alerts:R.string.channel_replies;
        // A watch buzzes rather than rings, so the channel asks for vibration outright.
        NotificationChannel channel=new NotificationChannel(channelId,context.getString(nameRes),NotificationManager.IMPORTANCE_HIGH);channel.enableVibration(true);
        manager.createNotificationChannel(channel);manager.deleteNotificationChannel(OLD_REPLIES);
    }
    /** The Bot's notice, with name as its title; hidden is all the lock screen shows. */
    private static void post(Context context,String channelId,String botId,String name,String text,String hidden,Intent open){post(context,channelId,botId,name,text,hidden,open,false);}
    /** With actions, a reply gets Reply, Mark as read and Call; notices that ask for input or say usage ran out don't. */
    private static void post(Context context,String channelId,String botId,String name,String text,String hidden,Intent open,boolean actions){
        NotificationManager manager=context.getSystemService(NotificationManager.class);if(manager==null)return;
        ensureChannel(context,manager,channelId);
        text=MessageText.plain(text);if(text.isEmpty())text=context.getString(R.string.notice_new_message);
        PendingIntent tap=PendingIntent.getActivity(context,botId.hashCode(),new Intent(open).setClassName(context,NOTICE_ACTIVITY).setAction("open:"+botId).putExtra(OPEN_BOT,botId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        // The lock screen shows that something came, not what it says.
        Notification neutral=new NotificationCompat.Builder(context,channelId).setSmallIcon(R.drawable.ic_reply_status).setContentTitle("Grok Wear").setContentText(hidden).build();
        NotificationCompat.Builder notice=new NotificationCompat.Builder(context,channelId).setSmallIcon(R.drawable.ic_reply_status)
            .setContentTitle(name).setContentText(text).setStyle(new NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE).setPriority(NotificationCompat.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(neutral).setContentIntent(tap).setAutoCancel(true);
        if(actions)for(NotificationCompat.Action action:actions(context,botId,name,open))notice.addAction(action);
        manager.notify(tag(botId),REPLY,notice.build());
    }

    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final BotEvents.Waits waits=new BotEvents.Waits();
    private String identity="";private boolean listening,destroyed;private int lastStart;
    private final Runnable tick=new Runnable(){public void run(){tickAt=0;int before=waits.size();long now=SystemClock.elapsedRealtime();waits.expire(now);
        for(java.util.Map.Entry<String,Follow> f:new java.util.ArrayList<>(following.entrySet()))if(now>=f.getValue().until)handOver(f.getKey());else if(!waits.waiting(f.getKey())&&!f.getValue().looked)lookIn(f.getKey(),0);
        if(finishIfDone())return;if(waits.size()!=before)waiting();scheduleExpiry(now);}};
    /** A Bot whose work is followed while this still listens (LongWork decides): until when, and its next look. */
    private static final class Follow{final long until;final String name;boolean looked,looking,again;Runnable next;long nextAt,lastAt;/** Its row as the live stream last gave it, null after a gap. */ volatile JSONObject row;Follow(long until,String name){this.until=until;this.name=name;}}
    private final java.util.Map<String,Follow> following=new java.util.LinkedHashMap<>();
    /** Has the Bot's chat looked at after this long, or sooner if that's already coming; its events say when it moves. */
    private void lookIn(String botId,long delay){
        Follow follow=following.get(botId);if(destroyed||follow==null||waits.waiting(botId))return;follow.looked=true;
        if(follow.looking){follow.again=true;return;}
        long now=SystemClock.elapsedRealtime(),at=Math.max(now+delay,follow.lastAt+LOOK_EVERY_MS);if(follow.next!=null){if(follow.nextAt<=at)return;main.removeCallbacks(follow.next);}
        follow.nextAt=at;follow.next=()->{follow.next=null;follow.looking=true;follow.again=false;LongWork.run(()->{long next=LongWork.look(getApplicationContext(),botId,()->!destroyed,()->follow.row);
            main.post(()->{follow.looking=false;follow.lastAt=SystemClock.elapsedRealtime();if(destroyed||following.get(botId)!=follow)return;
                if(next<0){following.remove(botId);if(!finishIfDone())waiting();}else lookIn(botId,follow.again?LOOK_EVERY_MS:next);});});};
        main.postDelayed(follow.next,at-now);
    }
    private static final long LOOK_EVERY_MS=15_000L;
    /** This has listened long enough: LongWork's alarm goes on from here. */
    private void handOver(String botId){Follow follow=following.remove(botId);if(follow==null)return;if(follow.next!=null)main.removeCallbacks(follow.next);Context app=getApplicationContext();LongWork.run(()->LongWork.handOver(app,botId));}
    // The handler's clock stops while the watch sleeps, so look again at least once a waking minute: one long timer
    // could keep this service and its connection open for hours. One already set is never put off: events may come more
    // often than that.
    private long tickAt;
    private void scheduleExpiry(long now){
        long wait=waits.nextExpiryDelayMs(now),delay=wait<0?60_000:Math.min(wait,60_000);for(Follow f:following.values())delay=Math.min(delay,f.until-now);
        long at=SystemClock.uptimeMillis()+Math.max(0,delay);if(tickAt>0&&tickAt<=at)return;
        main.removeCallbacks(tick);tickAt=0;if(wait<0&&following.isEmpty())return;tickAt=at;main.postAtTime(tick,at);
    }
    private final EventStream.Listener events=new EventStream.Listener(){
        public void bot(String account,JSONObject row){if(!account.equals(identity))return;Follow follow=following.get(row.optString("id"));if(follow!=null)follow.row=row;if(!FollowOn.running(row))lookIn(row.optString("id"),FollowOn.SETTLE_MS);handle(()->waits.bot(row,SystemClock.elapsedRealtime()));}
        public void entry(String account,String botId,JSONObject entry){if(!account.equals(identity))return;lookIn(botId,entry.optBoolean("reply")?FollowOn.SETTLE_MS:1000);handle(()->waits.entry(botId,entry,System.currentTimeMillis()));revealLater(entry.optJSONObject("question"));}
        // The stream had a gap: replies in it never arrive as events.
        public void connected(String account,boolean again){if(!again||!account.equals(identity))return;for(Follow f:following.values())f.row=null;catchUp(true);}
        // Grok took the message but the Bot is out of usage: no reply is coming, so say that instead.
        public void usage(String account,JSONObject pushed){if(pushed!=null&&account.equals(identity))handle(()->waits.usage(pushed,SystemClock.elapsedRealtime(),System.currentTimeMillis()));}
    };
    /** A question from the Bot's phone call that Grok reveals later: look again then (BotEvents.Waits.reveal). */
    private void revealLater(JSONObject question){
        long delay=question==null?0:question.optLong("revealAtMs")-System.currentTimeMillis();
        if(delay>0&&delay<=BotEvents.Waits.LIMIT_MS)main.postDelayed(()->handle(()->waits.reveal(System.currentTimeMillis())),delay+100);
    }
    private interface Check{JSONObject run()throws Exception;}
    private void handle(Check check){
        if(destroyed)return; // A read that finished after the service ended.
        // The timer for this stands still while the watch sleeps, and by then LongWork's alarm looks instead.
        waits.expire(SystemClock.elapsedRealtime());
        JSONObject alert;try{alert=check.run();}catch(Exception ignored){return;}
        if(alert!=null){alert(alert);if(finishIfDone())return;waiting();}
        else if(finishIfDone())return;
        scheduleExpiry(SystemClock.elapsedRealtime());
    }

    /**
     * Reads what events can't tell after the fact: each waited-on chat for a Bot message after yours (as the
     * official app reads the transcript tail after a gap), then cached Bot working state. Only falls back to
     * downloading the full roster on a stream gap for non-server Bots whose saved roster is older than ROSTER_FRESH_MS.
     */
    private void catchUp(boolean afterGap){
        waits.expire(SystemClock.elapsedRealtime());if(afterGap)for(String botId:new java.util.ArrayList<>(following.keySet()))lookIn(botId,1000);
        final String expected=identity;final java.util.Map<String,String> pending=waits.messages();if(pending.isEmpty())return;
        worker.execute(()->{BotAccount account=new BotAccount(ReplyAlertService.this);
            // Seed notification preferences (muted / notifyOnlyMe) from the saved roster + live server state before any catch-up alert fires.
            for(String botId:pending.keySet()){
                try{JSONObject row=account.savedBot(botId);
                    if(row!=null)main.post(()->{if(expected.equals(identity)){waits.prefs(botId,row);if("mute".equals(BotEvents.notifyMode(row))){waits.forget(botId);Follow follow=following.remove(botId);if(follow!=null&&follow.next!=null)main.removeCallbacks(follow.next);LongWork.drop(ReplyAlertService.this,botId);finishIfDone();}}});}
                catch(Exception unavailable){}}
            for(java.util.Map.Entry<String,String> wait:pending.entrySet()){
                try{JSONObject reply=account.replyAfter(wait.getValue());
                    if(reply!=null)main.post(()->{if(expected.equals(identity))handle(()->waits.found(wait.getKey(),wait.getValue(),reply));});}
                catch(Exception unavailable){}}
            try{
                JSONArray saved=savedRows(account,afterGap?ROSTER_FRESH_MS:Long.MAX_VALUE);
                if(saved==null&&afterGap&&allCoveredByServerStream(pending.keySet()))return;
                JSONArray rows=saved!=null?saved:afterGap?account.bots():null;
                if(rows==null)return;
                final boolean fromSaved=saved!=null;
                main.post(()->{if(!expected.equals(identity))return;for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row!=null&&pending.containsKey(row.optString("id")))handle(()->fromSaved?waits.saved(row,SystemClock.elapsedRealtime()):waits.bot(row,SystemClock.elapsedRealtime()));}});
            }catch(Exception unavailable){}});
    }
    private static boolean allCoveredByServerStream(java.util.Set<String> botIds){
        if(!ServerEvents.isOpen()||botIds.isEmpty())return false;
        for(String id:botIds)if(!BotAccount.SERVER_STATES.knows(id))return false;
        return true;
    }
    /** As the Bot list's refresh gate: a roster loaded this recently isn't downloaded again. */
    static final long ROSTER_FRESH_MS=60_000L;
    private static JSONArray savedRows(BotAccount account,long freshMs)throws Exception {
        return account.savedActivity(freshMs);
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int startId){ProblemReport.watchCrashes(this);
        lastStart=startId;
        if(intent==null||!WATCH.equals(intent.getAction())){finishIfDone();return START_NOT_STICKY;}
        String account=intent.getStringExtra("identity"),botId=intent.getStringExtra("bot"),name=intent.getStringExtra("name"),message=intent.getStringExtra("message");
        boolean asked=account!=null&&!account.isEmpty()&&botId!=null&&!botId.isEmpty()&&message!=null&&!message.isEmpty();
        try{startForeground(NOTIFICATION,waitingNotification(name),ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);}
        // As in watch: the alarm looks instead.
        catch(RuntimeException refused){if(asked)LongWork.startAlone(this,account,botId,name==null||name.isEmpty()?getString(R.string.bot_your_bot):name,message);stopSelf();return START_NOT_STICKY;}
        if(!asked){finishIfDone();return START_NOT_STICKY;}
        // Another account signed in since: its waits don't carry over.
        if(!account.equals(identity)){waits.clear();following.clear();identity=account;}
        long now=SystemClock.elapsedRealtime();Follow before=following.put(botId,new Follow(now+BotEvents.Waits.LIMIT_MS,name));if(before!=null&&before.next!=null)main.removeCallbacks(before.next);
        LongWork.start(getApplicationContext(),account,botId,name==null||name.isEmpty()?getString(R.string.bot_your_bot):name,message,LongWork.begin(botId));
        waits.start(botId,name==null||name.isEmpty()?getString(R.string.bot_your_bot):name,message,now);
        if(!listening){listening=true;EventStream.add(this,events);}
        scheduleExpiry(now);
        // In case it already answered (say, while a permission dialog was up).
        catchUp(false);if(following.size()>1)waiting();return START_NOT_STICKY;
    }
    @Override public void onDestroy(){destroyed=true;main.removeCallbacksAndMessages(null);if(listening)EventStream.remove(events);listening=false;worker.shutdownNow();super.onDestroy();}
    /** Android 15+ caps data-sync services at six hours a day; at the cap, stop rather than be stopped. */
    @Override public void onTimeout(int startId,int foregroundServiceType){waits.clear();for(String botId:new java.util.ArrayList<>(following.keySet()))handOver(botId);stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
    private boolean finishIfDone(){
        if(!waits.isEmpty()||!following.isEmpty())return false;
        // Only if no newer send has asked to wait meanwhile; that start keeps the service.
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelfResult(lastStart);return true;
    }
    private void waiting(){
        if(following.isEmpty())return;NotificationManager manager=getSystemService(NotificationManager.class);
        if(manager!=null)manager.notify(NOTIFICATION,waitingNotification(following.size()==1?following.values().iterator().next().name:getResources().getQuantityString(R.plurals.bots_count,following.size(),following.size())));
    }
    private void alert(JSONObject alert){
        show(this,alert,alert.optLong("entryAt"));String botId=alert.optString("bot");Context app=getApplicationContext();LongWork.run(()->LongWork.announced(app,alert));
        if(alert.optBoolean("usage"))following.remove(botId);else lookIn(botId,FollowOn.SETTLE_MS);
    }
    // The newest message each Bot's chat has shown on this watch, so LongWork doesn't buzz for what was read there. Not
    // when it was left: a chat that couldn't load, or was behind, showed less.
    private static final java.util.Map<String,Long> SHOWN=new java.util.concurrent.ConcurrentHashMap<>();
    static void shown(String botId,long newestAt){if(newestAt>0)SHOWN.merge(botId,newestAt,Math::max);}
    // Alerts for a chat that was open but may not have loaded their message yet: told after all if you leave before it has.
    private static final java.util.Map<String,JSONObject> HELD=new java.util.concurrent.ConcurrentHashMap<>();
    /** That chat is on screen as Grok had it at a read begun then (elapsedRealtime), with all it had been alerted of before. */
    static void current(String botId,long readAt){JSONObject held=HELD.get(botId);if(held!=null&&held.optLong("heldAt")<=readAt)HELD.remove(botId,held);}
    /** That chat is no longer on screen. */
    static void left(Context context,String botId){JSONObject held=botId.isEmpty()?null:HELD.remove(botId);if(held!=null)show(context,held,held.optLong("shownAt"));}
    /** Posts an alert (BotEvents.Waits); atMs, when known, is when its message was written. */
    static void show(Context context,JSONObject alert,long atMs){
        if(BuildConfig.DEBUG)android.util.Log.i("GrokWearProbe","alert chars="+alert.optString("text").length()+" on_screen="+alert.optString("bot").equals(MainActivity.openChat));
        String botId=alert.optString("bot"),channelId=channelFor(alert);
        // That chat is on screen: the app shows the reply, or is about to. Alerts turned off since: say nothing.
        if(!enabled(context))return;Long shown=SHOWN.get(botId);if(atMs>0&&shown!=null&&atMs<=shown)return;
        Long viewed=VIEWED.get(botId);if(atMs>0&&viewed!=null&&atMs<=viewed)return; // Read elsewhere already.
        if(botId.equals(MainActivity.openChat)){if(alert.optBoolean("usage"))return; // Shown there from the live updates.
            try{HELD.put(botId,new JSONObject(alert.toString()).put("shownAt",atMs).put("heldAt",android.os.SystemClock.elapsedRealtime()).put("heldWall",System.currentTimeMillis()));}catch(org.json.JSONException never){return;}
            if(!botId.equals(MainActivity.openChat))left(context,botId);return;}
        // Out of usage: Grok's own words in place of a reply; the lock screen still names nothing.
        if(alert.optBoolean("usage")){post(context,channelId,botId,CoreText.show(context,BotEvents.Waits.USAGE_TITLE),CoreText.show(context,BotEvents.Waits.USAGE_TEXT),context.getString(R.string.notice_new),new Intent(context,HomeActivity.class));return;}
        // The Bot asks for your OK first: tapping opens its chat, where the request can be answered.
        if(alert.optBoolean("approval")){String line=alert.optString("text");post(context,channelId,botId,context.getString(R.string.notice_needs_ok),line.isEmpty()?context.getString(R.string.approval_needed):CoreText.show(context,line),context.getString(R.string.notice_new),new Intent(context,HomeActivity.class));return;}
        // A question for you, from someone on the Bot's phone call or the Bot's own with options: who asks, then the question; tapping opens its chat to answer.
        if(alert.optBoolean("question")){String line=alert.optString("text");post(context,channelId,botId,CoreText.show(context,alert.optString("title")),line.isEmpty()?context.getString(R.string.notice_answer_in_chat):line.equals("Question")?context.getString(R.string.question_title):line,context.getString(R.string.notice_new),new Intent(context,HomeActivity.class));return;}
        notifyReply(context,botId,alert.optString("name"),alert.optString("text"),new Intent(context,HomeActivity.class));
    }
    private Notification waitingNotification(String name){
        NotificationManager manager=getSystemService(NotificationManager.class);
        if(manager!=null)manager.createNotificationChannel(new NotificationChannel(WAITING,getString(R.string.channel_waiting),NotificationManager.IMPORTANCE_MIN));
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,HomeActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new NotificationCompat.Builder(this,WAITING).setSmallIcon(R.drawable.ic_reply_status).setContentTitle(getString(R.string.notice_waiting))
            .setContentText(name==null||name.isEmpty()?getString(R.string.bot_your_bot):name).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS).build();
    }
}
