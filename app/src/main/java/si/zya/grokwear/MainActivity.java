package si.zya.grokwear;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;

/** Native round-watch UI. Debug preview is isolated from account, network and voice code. */
public class MainActivity extends Activity {
    // Material 3 roles, refreshed from Look at each draw (the watch's palette can change): text, quiet text, containers, accent.
    private static int WHITE=0xffffffff,SECONDARY=0xff8d8d93,SURFACE=0xff1e1e1e,BLUE=0xff006ceb,GLASS=0xff2c2c2e,CARD=0xff202020,RED=0xffe5484d,CARD_ROW=0xff1c1c1e;
    private static final int GREEN=0xff6dd58c,ORANGE=0xffffb340,END=0xffe46962,END_ICON=0xff410e0b;
    private static final java.util.Set<String> CALL_SCREENS=java.util.Set.of("connecting","listening","thinking","speaking","muted","paused","reconnecting");
    private static final java.util.Set<String> PIN_PREVIEW_SCREENS=java.util.Set.of("home_pinned","home_overflow","home_sections","bot_actions","pin_error","pins_full","bot_pinned");
    private static final java.util.Set<String> PIN_RERENDER_SCREENS=java.util.Set.of("bots","ready","bot_actions");
    private static final java.util.Set<String> ERROR_FACE_SCREENS=java.util.Set.of("error","dropped","offline");
    private static final java.util.Set<String> REPORTABLE_SCREENS=java.util.Set.of("error","dropped","account_error");
    private void palette(){Look.load(this,preview);WHITE=Look.onSurface;SECONDARY=Look.onSurfaceVariant;SURFACE=Look.surfaceLow;BLUE=Look.primaryDim;GLASS=Look.surface;CARD=Look.surface;CARD_ROW=Look.dynamic?Look.surface:Look.BACKGROUND;RED=Look.error;}
    private final Handler main=new Handler(Looper.getMainLooper());
    // Debug preview only: a demo reply alert outlives the activity, as ReplyAlertService does for real sends.
    private static final Handler PREVIEW_ALERT=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=activityWorker();
    private final ExecutorService preferencesWorker=activityWorker();
    private final ExecutorService rosterWorker=activityWorker();
    // A result that lands after onDestroy can still queue work: a retried send's answer refreshes the chat, say. The
    // workers are shut down by then, and the default policy throws RejectedExecutionException on the main thread, a crash.
    private static ExecutorService activityWorker(){return new java.util.concurrent.ThreadPoolExecutor(1,1,0,java.util.concurrent.TimeUnit.MILLISECONDS,new java.util.concurrent.LinkedBlockingQueue<>(),new java.util.concurrent.ThreadPoolExecutor.DiscardPolicy());}
    private boolean preview,previewMedia,visible,polling,simulated,scrollToEnd;
    private int epoch,previewEpoch,botRequest,navigation,activeRosterRequest;
    private boolean botsLoading,botSelectionPending,botsCached,rosterFetchActive;
    /** Debug builds: this launch ignores the saved Bot list, as a fresh install would. */
    private boolean freshList;
    private String updateReturnScreen="bots";
    private long botsFetchedAtMs,lastBotRefreshAttemptElapsed;
    private static final long BOT_REFRESH_INTERVAL_MS=60000;
    /** Automatic Bot list retries since the last manual load: one with saved Bots, more while none are saved. */
    private int rosterRetries;
    private static final long[] ROSTER_RETRY_MS={15000,30000,60000};
    /** The account couldn't load because Grok was out of reach: not the sign-in's fault, so it retries by itself. */
    private boolean accountOffline;private int offlineRetries;
    private static final long[] OFFLINE_RETRY_MS={5000,10000,20000,30000};
    private final Runnable offlineRetry=this::retryOffline;
    private void retryOffline(){if(visible&&accountOffline&&screen.equals("account_error"))recover();}
    private Runnable rosterRetry;
    private String settingsReturnScreen="bots";
    private static final java.util.concurrent.atomic.AtomicBoolean SIGN_OUT_ACTIVE=new java.util.concurrent.atomic.AtomicBoolean();
    private static volatile boolean signOutFailed;
    private final Runnable signOutObserver=new Runnable(){public void run(){if(!visible)return;if(SIGN_OUT_ACTIVE.get()){main.postDelayed(this,100);return;}finishSignOut();}};
    private String pendingTalkIdentity="";
    private long pendingTalkAt,pendingTalkGrantedAt;
    private int pendingTalkNavigation;
    private boolean awaitingMicrophonePermission,pendingTalkGranted;
    private final Runnable finishGrantedTalk=()->resumeGrantedTalk();
    private String botListError="",botsAccountBinding="";
    private int historyRequest,historyPages;
    private boolean historyLoading,historyStale,historyHasMore;
    private String historyError="",historyAgent="",historyAccount="";
    private Long historyBefore;
    private JSONObject historyBinding;
    private JSONArray historyEntries=new JSONArray();
    // Approval requests answered from this chat: in flight, sent (until the chat says they're settled), refused in words,
    // or ones only the phone can answer. Keyed by entry id; a new chat starts empty.
    private final java.util.Set<String> approvalsSending=new java.util.HashSet<>(),approvalsSent=new java.util.HashSet<>(),approvalsElsewhere=new java.util.HashSet<>();
    private final java.util.Map<String,String> approvalErrors=new java.util.HashMap<>();
    // Phone calls changed from this chat: in flight, asked for (with how Grok's copy looked then, until it moves on),
    // refused in words, and the one whose End call waits for a second tap. Keyed by call id; a new chat starts empty.
    private final java.util.Set<String> callsSending=new java.util.HashSet<>();private final java.util.Map<String,String[]> callsAsked=new java.util.HashMap<>();
    private final java.util.Map<String,String> callErrors=new java.util.HashMap<>();private String callArmed="";
    // Questions from a Bot's phone call answered from this chat: in flight, answered (the answer sent, or "" for Skip,
    // until the chat says so), and failures in words. Keyed by entry id; a new chat starts empty. answering is the
    // question whose answer the input and review screens are writing.
    private final java.util.Set<String> questionsSending=new java.util.HashSet<>();
    private final java.util.Map<String,String> questionsAnswered=new java.util.HashMap<>(),questionErrors=new java.util.HashMap<>();private JSONObject answering;
    // A Bot's questions with option buttons answered from this chat: in flight, answered or dismissed here (shown at once
    // until Grok's copy says so, gone again if Grok refuses), Grok's refusal in words for a moment, and the picks of a
    // question where several apply. Keyed by entry id; a new chat starts empty.
    private final java.util.Set<String> widgetsSending=new java.util.HashSet<>(),widgetsDismissed=new java.util.HashSet<>();
    private final java.util.Map<String,String> widgetsAnswered=new java.util.HashMap<>(),widgetErrors=new java.util.HashMap<>();
    private final java.util.Map<String,java.util.Set<Integer>> widgetPicks=new java.util.HashMap<>();
    // Each talking call's timer line, with when the call connected; each open question's countdown, with its deadline.
    private final java.util.Map<TextView,Long> callTimers=new java.util.LinkedHashMap<>(),questionTimers=new java.util.LinkedHashMap<>();
    private final Runnable callTimer=new Runnable(){public void run(){
        if(!visible||!screen.equals("ready")){callTimers.clear();questionTimers.clear();return;}long now=System.currentTimeMillis();
        for(java.util.Map.Entry<TextView,Long> t:callTimers.entrySet())t.getKey().setText(PhoneCalls.clock(now-t.getValue()));
        // At its deadline a question settles to "No reply in time" here, without waiting for Grok.
        for(java.util.Map.Entry<TextView,Long> t:questionTimers.entrySet()){if(now>=t.getValue()){render();return;}t.getKey().setText(say(CallQuestions.remaining(t.getValue(),now)));}
        if(!callTimers.isEmpty()||!questionTimers.isEmpty())main.postDelayed(this,1000);}};
    private void tick(){main.removeCallbacks(callTimer);main.postDelayed(callTimer,1000);}
    // A question Grok holds back until its reveal time: the chat shows it then.
    private final Runnable questionReveal=new Runnable(){public void run(){if(visible&&screen.equals("ready"))render();}};
    private android.window.OnBackInvokedCallback modernBack;
    private String screen="welcome",botName="Main Bot",caption="",speaker="",safeError="";
    private boolean previewMuted,previewSaving;private long previewElapsedMs=42000,previewCallStartMs;
    /** Media captures count up from Listening like a real call; other previews show a fixed time. */
    private long previewElapsed(){return !previewMedia?previewElapsedMs:previewCallStartMs>0?android.os.SystemClock.elapsedRealtime()-previewCallStartMs:0;}
    private BotAccount account;
    // Pinned Bots: one write at a time, and Home always shows the list the account stored.
    private String pinSavingId="",pinErrorId="",justPinnedId="",pinFadeId="";private boolean pinSavingTarget,pinGridExpanded;private int pinRequest,pinsFullAt=-1,homeScrollY;private long lastPinsReadElapsed;private JSONObject actionsBot,readerEntry;private int readerReturnY;
    // Text messages: the draft under review, this Bot's messages from the watch, and the reply watch after sending.
    private String draftMessage="",editDraft="",markedReadId="";private JSONArray botMessages=new JSONArray();private boolean messageSending;private int replyChecks;private long replyWatchSince;private String replyWatchText="";private Runnable replyWatch;
    private static final int MESSAGE_INPUT=31;
    // Live updates: the gateway's event stream while the app is open. openChat is the Bot whose chat is on
    // screen, so a reply alert stays quiet for it; a reply notification brings its Bot's chat back.
    static volatile String openChat="";private static boolean notificationsAsked;private String pendingOpenBot="",pendingDraft="",pendingDraftBot="",pendingTalkBot="",alertBot="",alertName="",alertMessage="";private long liveReadAt;
    // Settings: a refused notification permission turns Reply alerts back off and says where to allow it.
    private boolean alertsBlocked,previewAlerts=true;
    private static final int NOTIFICATIONS=18;
    // The assistant button: a call with the main Bot once the account has loaded, and its Settings switch.
    private boolean pendingAssist,previewButton,reportedFullyDrawn;private int assistNavigation;private long assistUntil;
    private android.content.BroadcastReceiver unlockReceiver;
    // pickToCall: the assistant button with no main or open Bot, so the next Bot tapped is called.
    // preferencesKnown: the account's main Bot and pins arrived, so "no main Bot" is a fact, not a gap.
    private boolean pickToCall,preferencesKnown;private long rosterStartedElapsed;private TextView loadingLine;private String reportReturnScreen="settings",reportWhere="",accountLink="",authSummary="",logId="",logUploadNote="";private boolean sendLogs,logUploading;private boolean reportByEmail=true;
    private final Runnable loadingTick=()->tickLoading();
    private final Runnable assistTalk=()->continueAssist();
    private FrameLayout root;
    private LinearLayout body;
    private BotAvatarView orb;
    private final java.util.ArrayList<BotAvatarView> avatars=new java.util.ArrayList<>();
    private ScrollView currentScroll;
    private final CrownSteps crownSteps=new CrownSteps(),scrollSteps=new CrownSteps();
    private android.animation.ValueAnimator crownGlide;private ScrollView crownGlideView;private int crownTarget;
    private boolean callStream;private int volumeControlStream=AudioManager.USE_DEFAULT_STREAM_TYPE;
    private TextView callBot,callCaption,callHint;
    private Button callMute,qrCancel;
    private WaveformView waveform;private TextView callStatus;private FrameLayout callStage;private CallVolumeArc volumeArc;private boolean callCompact;
    private boolean bigFaceCall;private CallLabel callLabel;
    private String captionLine="",shownCaption,renderedScreen="",shownMuteState="";private int shownMuteColor,shownCallAccent=WHITE;private float shownStatusSize;private boolean bottomAction;private long shownDurationSec=-1;private String shownDurationText="";
    private final java.util.ArrayList<String> transcript=new java.util.ArrayList<>();private String transcriptLast="";private boolean transcriptPlaceholder;
    private final java.util.Map<String,BotRowHolder> botRows=new java.util.HashMap<>();
    private PrimaryHeroHolder primaryHero;
    private final Runnable callClock=new Runnable(){public void run(){if(visible&&isCall()){updateCallText();main.postDelayed(this,1000);}}};
    private String loginAttempt="";
    private int side;
    private JSONArray bots=new JSONArray();
    private String receiptIdentity="",receiptSync="";private long receiptElapsed;
    /** When the after-call summary appeared (monotonic), so an old one gives way to the Bot page. */
    private long endedAtElapsed;
    /** Where the transcript and the reader go back to. */
    private String transcriptReturnScreen="ready",readerReturnScreen="ready";private boolean previewCalled;private boolean receiptRefreshPending;
    private JSONObject selectedMetadata=new JSONObject();private JSONObject botPreferences=new JSONObject();private LinearLayout transcriptBody;private boolean micTicked;
    private final Runnable voiceListener=()->{
        if(!visible||preview)return;VoiceService.Snapshot status=VoiceService.snapshot();
        if(!status.active&&!receiptIdentity.isEmpty()){receiptElapsed=status.elapsedMs;receiptSync=status.syncStatus;}
        if(status.active||isCall()||screen.equals("done")||screen.equals("error")||screen.equals("dropped"))renderVoice();
        else if(screen.equals("ready")||screen.equals("ended"))render(); // A save completion must not navigate Settings or the picker.
        if(takeOwnHistoryRefresh(status.active,historyStaging()))loadBotChat();
    };
    private final Runnable pollTick=()->pollLogin();
    @Override public void onCreate(Bundle state){super.onCreate(state);ProblemReport.watchCrashes(this);
        preview=BuildConfig.DEBUG&&getIntent().getBooleanExtra("ui_preview",false);
        // Launch-media captures: no preview label, a short demo chat per Bot. Synthetic data only.
        previewMedia=preview&&getIntent().getBooleanExtra("preview_media",false);
        if(BuildConfig.DEBUG&&getIntent().hasExtra("assist_dry_run"))getSharedPreferences("grokwear_ui",MODE_PRIVATE).edit().putBoolean("assist_dry_run",getIntent().getBooleanExtra("assist_dry_run",false)).apply();
        // Real launches show a blank frame until the saved sign-in is read, never a flash of "Sign in".
        if(!preview){botName=getString(R.string.bot_your_bot);screen="launch";getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);account=new BotAccount(this);
            final android.content.Context avatarApp=getApplicationContext();preferencesWorker.execute(()->BotAvatarView.preload(avatarApp));
            // A notification tap opens its Bot once; reopening from recents or after a restart doesn't replay it.
            if(state==null&&(getIntent().getFlags()&Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)==0){pendingOpenBot=openBotExtra(getIntent());noteReply(getIntent());noteAssist(getIntent());}
            // Debug builds: emulator tests open Settings without touching Home, whose Talk button starts a real call.
            if(BuildConfig.DEBUG&&"settings".equals(getIntent().getStringExtra("debug_screen"))){screen="settings";settingsReturnScreen="bots";}
            // Debug builds: open on the Bot list (no chat opened, so nothing is marked read).
            if(BuildConfig.DEBUG&&"bots".equals(getIntent().getStringExtra("debug_screen")))screen="bots";
            // Debug builds: asks GetSandAccessStatus with this sign-in and logs its answer ("Access: granted none").
            if(BuildConfig.DEBUG&&getIntent().getBooleanExtra("access_probe",false)){final BotAccount probing=account;final android.content.Context app=getApplicationContext();
                worker.execute(()->{try{if(probing.accessProbe()==null)ProblemReport.event(app,"Access check: no answer");}catch(Exception failure){ProblemReport.note(app,"Access check",failure);}});}
            // Debug builds: one read-only GrokBotService List*/Get* request; logcat gets its reply's shape, never its values.
            // Debug builds: checks before a release. gateway_down fails every gateway request as an outage would;
            // fresh_list ignores the saved Bot list; pretend_update and update_check_now drive the update notice.
            if(BuildConfig.DEBUG&&getIntent().getBooleanExtra("gateway_down",false))BotAccount.debugGatewayDown=true;
            if(BuildConfig.DEBUG&&getIntent().getBooleanExtra("fresh_list",false))freshList=true;
            if(BuildConfig.DEBUG&&getIntent().hasExtra("pretend_update"))UpdateCheck.debugPretend(this,getIntent().getStringExtra("pretend_update"));
            if(BuildConfig.DEBUG&&getIntent().getBooleanExtra("update_check_now",false))UpdateCheck.debugForget(this);
            if(BuildConfig.DEBUG&&getIntent().hasExtra("gateway_probe")){final BotAccount probing=account;final String body=getIntent().getStringExtra("gateway_probe");
                worker.execute(()->{try{android.util.Log.i("GrokWearProbe","gateway "+probing.gatewayProbe(new JSONObject(body)));}catch(Exception failure){android.util.Log.i("GrokWearProbe","gateway failed: "+failure.getMessage());}});}
            if(BuildConfig.DEBUG&&getIntent().hasExtra("replay_rows"))ServerEvents.debugReplay=Math.max(0,Math.min(20,getIntent().getIntExtra("replay_rows",0)));
            // Debug builds: open the selected Bot's chat once the account has loaded, with no taps.
            if(BuildConfig.DEBUG&&"chat".equals(getIntent().getStringExtra("debug_screen")))main.postDelayed(()->{
                if(!visible)return;if(!selectedMetadata.optString("id").isEmpty()){screen="ready";render();loadBotChat();}
                else if(primaryBot()!=null)primaryAction(primaryBot(),false);},8000);
            // Debug builds: once that chat has loaded, show its newest entries, as a fresh reply does.
            if(BuildConfig.DEBUG&&getIntent().getBooleanExtra("debug_newest",false))main.postDelayed(()->{if(visible&&screen.equals("ready")){scrollToEnd=true;render();}},18000);
            // Debug builds: send one message to the selected Bot through the normal path, then wait for its reply.
            if(BuildConfig.DEBUG&&getIntent().hasExtra("debug_send")){final String text=getIntent().getStringExtra("debug_send");final BotAccount sending=account;
                main.postDelayed(()->{String bot=selectedMetadata.optString("id");if(bot.isEmpty()&&primaryBot()!=null)bot=primaryBot().optString("id");
                    android.util.Log.i("GrokWearProbe","debug_send bot="+(bot.isEmpty()?"none":"chosen"));if(bot.isEmpty()||text==null||text.isEmpty())return;final String target=bot;
                    worker.execute(()->{long started=android.os.SystemClock.elapsedRealtime();
                        try{sending.chooseBot(target);String id=sending.prepareMessage(text,target);JSONObject sent=sending.sendMessage(id,()->true);
                            android.util.Log.i("GrokWearProbe","send state="+sent.optString("state")+" notice="+sent.optString("notice")+" after_ms="+(android.os.SystemClock.elapsedRealtime()-started));
                            if("unknown".equals(sent.optString("state"))){JSONObject polled=sending.confirmMessage(id);android.util.Log.i("GrokWearProbe","confirm state="+polled.optString("state"));}
                            for(int i=0;i<40;i++){Thread.sleep(3000);JSONObject reply=sending.replyAfter(id);
                                if(reply!=null){String said=reply.optString("text");android.util.Log.i("GrokWearProbe","reply after_ms="+(android.os.SystemClock.elapsedRealtime()-started)+" text="+said.substring(0,Math.min(80,said.length())));break;}}
                        }catch(Exception failure){android.util.Log.i("GrokWearProbe","send failed: "+failure.getMessage());}});},9000);}
            String probeMethod=BuildConfig.DEBUG?getIntent().getStringExtra("backend_probe"):null;
            if(probeMethod!=null&&probeMethod.matches("(List|Get)[A-Za-z]{3,60}")){final BotAccount probing=account;final String body=getIntent().getStringExtra("probe_body");
                worker.execute(()->{try{String shape=probing.serverRosterProbe(probeMethod,new JSONObject(body==null?"{}":body));
                    for(int i=0;i<shape.length();i+=3000)android.util.Log.i("GrokWearProbe",probeMethod+" "+shape.substring(i,Math.min(shape.length(),i+3000)));}
                catch(Exception failure){android.util.Log.i("GrokWearProbe",probeMethod+" failed: "+failure.getMessage()+(failure instanceof GrokCore.Failure&&((GrokCore.Failure)failure).refusal!=null?" "+((GrokCore.Failure)failure).refusal.summary():""));}});}}
        side=(int)(getResources().getDisplayMetrics().widthPixels/getResources().getDisplayMetrics().density);
        if(android.os.Build.VERSION.SDK_INT>=33){modernBack=this::handleBack;getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,modernBack);}
        if(preview&&!openBotExtra(getIntent()).isEmpty())openPreviewReply(getIntent().getStringExtra("preview_bot"));
        else if(preview)setPreviewScreen(getIntent().getStringExtra("preview_screen"));else render();
    }
    /** A demo reply alert was tapped: that Bot's chat with the message and the reply, as a real alert opens it. */
    private void openPreviewReply(String name){
        if(name==null||name.isEmpty()){setPreviewScreen(null);return;}
        setPreviewScreen("home_pinned");choosePreview(name);long now=System.currentTimeMillis();
        try{historyEntries.put(new JSONObject().put("id","demo-sent").put("role","user").put("text",previewDraft(name)).put("atMs",now-8000));
            historyEntries.put(new JSONObject().put("id","demo-reply").put("role","assistant").put("text",previewReply(name)).put("atMs",now-4000));}catch(Exception ignored){}
        scrollToEnd=true;render();
    }
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);
        // An existing real-account activity cannot be switched into screenshot mode.
        if(preview&&!openBotExtra(intent).isEmpty())openPreviewReply(intent.getStringExtra("preview_bot"));
        else if(preview){previewMedia=intent.getBooleanExtra("preview_media",false);setPreviewScreen(intent.getStringExtra("preview_screen"));}
        else{pendingOpenBot=openBotExtra(intent);noteReply(intent);noteAssist(intent);} // onResume's account load opens it.
    }
    /**
     * A reply notice's Reply (the typed text, to review before it's sent) or Talk (a call with that Bot). Only our own
     * notices reach the non-exported NoticeActivity alias, so another app can't use these extras to start a call.
     */
    private void noteReply(Intent intent){
        pendingDraft="";pendingDraftBot="";pendingTalkBot="";if(pendingOpenBot.isEmpty()||intent==null)return;
        // Debug builds: emulator tests stand in for the notice, which adb can't reach.
        boolean notice=ReplyAlertService.fromNotice(intent);if(!notice&&!BuildConfig.DEBUG)return;
        Bundle typed=android.app.RemoteInput.getResultsFromIntent(intent);CharSequence text=typed==null?null:typed.getCharSequence(ReplyAlertService.REPLY_INPUT);
        if(text==null&&BuildConfig.DEBUG)text=intent.getStringExtra("debug_reply_text");
        if(text!=null&&!text.toString().trim().isEmpty()){pendingDraft=text.toString().trim();pendingDraftBot=pendingOpenBot;}
        else if(intent.getBooleanExtra(ReplyAlertService.TALK_BOT,false))pendingTalkBot=pendingOpenBot;
        // An action doesn't clear its notice the way a tap on it does.
        if(!pendingDraftBot.isEmpty()||!pendingTalkBot.isEmpty())ReplyAlertService.dismiss(this,pendingOpenBot);
    }
    private void reviewPendingDraft(){draftMessage=pendingDraft;editDraft="";pendingDraft="";pendingDraftBot="";answering=null;screen="compose_review";render();}
    /** The assistant button, through GrokAssistantSessionService: a call with the main Bot after the account loads. */
    private void noteAssist(Intent intent){
        String action=intent==null?null:intent.getAction();
        // The Tile's Talk chip can't set an action, so it says so in an extra.
        boolean tile=intent!=null&&intent.getBooleanExtra(GrokTileService.TALK,false);
        if(!tile&&!Intent.ACTION_ASSIST.equals(action)&&!"android.intent.action.VOICE_ASSIST".equals(action))return;
        pendingAssist=true;pendingOpenBot="";
    }
    /** The assistant button: talk to the main Bot, switching to it first when another Bot is open. */
    private void assist(JSONObject current){
        if(VoiceService.snapshot().active||isCall()){renderVoice();return;}
        JSONObject primary=primaryBot();String id=primary!=null?primary.optString("id",""):current.optString("id","");
        if(id.isEmpty()){openBotPicker();pickToCall=true;render();return;}
        talkTo(current,id);
    }
    /** A call with Bot id once it's open and the watch is unlocked: the assistant button's, or Talk on a reply notice. */
    private void talkTo(JSONObject current,String id){
        if(VoiceService.snapshot().active||isCall()){renderVoice();return;}
        // Debug builds: emulator tests check the launch without calling a real Bot.
        if(BuildConfig.DEBUG&&getSharedPreferences("grokwear_ui",MODE_PRIVATE).getBoolean("assist_dry_run",false)){
            JSONObject primary=primaryBot();
            android.util.Log.i("GrokWearAssist","assist_dry_run bot="+id.hashCode()+" main="+(primary!=null&&id.equals(primary.optString("id","")))+" switch="+!id.equals(current.optString("id","")));
            screen="ready";render();return;}
        if(!id.equals(current.optString("id",""))){screen="bots";render();chooseBot(id,false);}else{screen="ready";render();loadBotChat();}
        assistNavigation=navigation;assistUntil=android.os.SystemClock.elapsedRealtime()+30000;main.removeCallbacks(assistTalk);main.post(assistTalk);
    }
    /** Starts the call once the Bot is open and the watch is awake and unlocked; a tap elsewhere cancels it. */
    private void continueAssist(){
        if(assistUntil==0){dropUnlockReceiver();return;}
        android.os.PowerManager power=getSystemService(android.os.PowerManager.class);android.app.KeyguardManager keyguard=getSystemService(android.app.KeyguardManager.class);
        boolean locked=keyguard!=null&&keyguard.isKeyguardLocked();
        long remaining=assistUntil-android.os.SystemClock.elapsedRealtime();
        if(navigation!=assistNavigation||remaining<=0||VoiceService.snapshot().active||(!visible&&!locked)){assistUntil=0;dropUnlockReceiver();return;}
        // Behind the lock screen, wait for ACTION_USER_PRESENT (or window focus on resume) instead of 10 Hz polling.
        if(locked||!visible||!hasWindowFocus()||power==null||!power.isInteractive()){
            watchUnlock();
            main.removeCallbacks(assistTalk);main.postDelayed(assistTalk,remaining);
            return;
        }
        if(botSelectionPending||!screen.equals("ready")||historyStaging()){main.removeCallbacks(assistTalk);main.postDelayed(assistTalk,100);return;}
        assistUntil=0;dropUnlockReceiver();talk();
    }
    private void watchUnlock(){
        if(unlockReceiver!=null)return;
        unlockReceiver=new android.content.BroadcastReceiver(){@Override public void onReceive(android.content.Context c,Intent i){main.post(assistTalk);}};
        android.content.IntentFilter f=new android.content.IntentFilter(Intent.ACTION_USER_PRESENT);
        if(android.os.Build.VERSION.SDK_INT>=33)registerReceiver(unlockReceiver,f,android.content.Context.RECEIVER_NOT_EXPORTED);else registerReceiver(unlockReceiver,f);
    }
    private void dropUnlockReceiver(){
        if(unlockReceiver!=null){try{unregisterReceiver(unlockReceiver);}catch(RuntimeException ignored){}unlockReceiver=null;}
    }
    @Override public void onWindowFocusChanged(boolean hasFocus){super.onWindowFocusChanged(hasFocus);if(hasFocus&&assistUntil>0)main.post(assistTalk);}
    private static String openBotExtra(Intent intent){String id=intent==null?null:intent.getStringExtra(ReplyAlertService.OPEN_BOT);return id==null||id.length()>512?"":id;}
    @Override protected void onResume(){super.onResume();visible=true;if(!preview)UpdateCheck.maybeCheck(this,()->{if(visible&&(screen.equals("bots")||screen.equals("settings")))render();});for(BotAvatarView face:avatars)face.running(true);if(waveform!=null)waveform.running(true);if(isCall()){main.removeCallbacks(callClock);main.post(callClock);}
        if(!preview&&NativeAudio.matchWatchSound(this)){soundLayout=new android.content.BroadcastReceiver(){@Override public void onReceive(android.content.Context c,Intent i){main.post(()->matchCallLayout());}};
            android.content.IntentFilter ringer=new android.content.IntentFilter(android.media.AudioManager.RINGER_MODE_CHANGED_ACTION);
            if(android.os.Build.VERSION.SDK_INT>=33)registerReceiver(soundLayout,ringer,android.content.Context.RECEIVER_NOT_EXPORTED);else registerReceiver(soundLayout,ringer);}
        matchCallLayout();
        if(!preview){VoiceService.addListener(voiceListener);EventStream.add(this,live);if(SIGN_OUT_ACTIVE.get()){screen="signout_confirm";render();main.removeCallbacks(signOutObserver);main.post(signOutObserver);return;}if(awaitingMicrophonePermission&&!pendingTalkCurrent())clearPendingTalk();rosterRetries=0;
            // The assistant button during a call just shows the call; after one ends, it starts the next from the Bot page.
            if(pendingAssist&&(VoiceService.snapshot().active||isCall()))pendingAssist=false;
            else if(pendingAssist&&(screen.equals("done")||screen.equals("dropped")||screen.equals("error")||screen.equals("ended"))){screen="ready";safeError="";}
            if(screen.equals("ended")&&!AfterCall.fresh(endedAtElapsed,android.os.SystemClock.elapsedRealtime()))screen="ready";
            // A notification tap is used now or not at all: it never switches Bots on some later resume.
            boolean loads=!(VoiceService.snapshot().active||isCall())&&!(screen.equals("done")||screen.equals("dropped")||screen.equals("error")||screen.equals("ended"))&&!awaitingMicrophonePermission&&!pendingTalkGranted;if(!loads){pendingOpenBot="";pendingDraft="";pendingDraftBot="";pendingTalkBot="";}
            if(VoiceService.snapshot().active||isCall())renderVoice();else if(screen.equals("done")||screen.equals("dropped")||screen.equals("error")||screen.equals("ended"))render();else if(loads)loadAccount();}
    }
    @Override protected void onPause(){cancelRosterRetry();main.removeCallbacks(loadingTick);if(pendingTalkGranted)clearPendingTalk();visible=false;epoch++;historyRequest++;historyLoading=false;polling=false;main.removeCallbacks(pollTick);for(BotAvatarView face:avatars)face.running(false);if(waveform!=null)waveform.running(false);main.removeCallbacks(callClock);if(soundLayout!=null){try{unregisterReceiver(soundLayout);}catch(RuntimeException ignored){}soundLayout=null;}
        if(!preview){VoiceService.removeListener(voiceListener);EventStream.remove(live);}openChat="";main.removeCallbacks(liveChat);main.removeCallbacks(liveRender);super.onPause();}
    @Override protected void onStop(){if(!awaitingMicrophonePermission)clearPendingTalk();super.onStop();}
    @Override public void onTrimMemory(int level){super.onTrimMemory(level);if(level>=TRIM_MEMORY_UI_HIDDEN||level==TRIM_MEMORY_RUNNING_LOW||level==TRIM_MEMORY_RUNNING_CRITICAL)BotAvatarView.trimPhotos();}
    @Override protected void onDestroy(){dropUnlockReceiver();if(android.os.Build.VERSION.SDK_INT>=33&&modernBack!=null)getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(modernBack);previewEpoch++;worker.shutdownNow();preferencesWorker.shutdownNow();rosterWorker.shutdownNow();main.removeCallbacksAndMessages(null);super.onDestroy();}
    // API30–32 fallback; API33+ uses the platform gesture dispatcher above.
    @SuppressWarnings("deprecation")
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Override public void onBackPressed(){if(android.os.Build.VERSION.SDK_INT<33)handleBack();}
    public void handleBack(){
        if(!preview&&SIGN_OUT_ACTIVE.get())return;
        navigation++;clearPendingTalk();
        if(screen.equals("signout_confirm")){screen="settings";render();return;}
        if(screen.equals("microphone")||screen.equals("app_icon")){screen="settings";render();return;}
        if(screen.equals("alerts_setup")){finishAlertsSetup(false);return;}
        if(screen.equals("button_setup")){finishButtonSetup(false);return;}
        if(screen.equals("report")){screen=reportReturnScreen;render();return;}
        if(screen.equals("bot_details")){screen="bots";render();return;}
        if(screen.equals("settings")){leaveSettings();return;}
        if(screen.equals("update")){screen=updateReturnScreen;render();return;}
        if(screen.equals("bot_actions")){closeBotActions();return;}
        if(screen.equals("call_transcript")){leaveTranscript();return;}
        if(screen.equals("reader")){closeReader();return;}
        if(screen.equals("compose_edit")){if(draftMessage.isEmpty())answering=null;screen=draftMessage.isEmpty()?"ready":"compose_review";render();return;}
        if(screen.equals("compose_review")){if(!messageSending){draftMessage="";answering=null;screen="ready";render();}return;}
        // Media captures leave from the Bot list as the real app does.
        if(preview&&previewMedia&&screen.equals("bots")){finish();return;}
        if(preview){previewEpoch++;simulated=false;if(isCall()){screen="ready";render();}else if(screen.equals("ready")){screen="bots";render();}else if(!screen.equals("welcome")){screen="ready";render();}else finish();return;}
        if(screen.equals("qr")){cancelLogin();return;}
        if(VoiceService.snapshot().active){moveTaskToBack(true);return;}
        if(screen.equals("ready")){openBotPicker();}else if(!screen.equals("bots")&&!screen.equals("welcome")){goHome();}else finish();
    }
    public void setPreviewScreen(String value){if(!preview||!BuildConfig.DEBUG)return;
        previewEpoch++;simulated=false;previewSaving=false;caption="";speaker="";safeError="";
        screen=value==null?"welcome":value;if(screen.equals("settings")||screen.equals("signout_confirm")||screen.equals("microphone")||screen.equals("app_icon"))settingsReturnScreen="bots";previewElapsedMs=screen.equals("last_minute")?240000:42000;if(screen.equals("last_minute"))screen="listening";if(screen.equals("done_saving")){previewSaving=true;screen="done";}if(screen.equals("ended_saving")){previewSaving=true;screen="ended";}previewCalled=screen.equals("ended")||screen.equals("call_transcript");if(screen.equals("call_transcript"))transcriptReturnScreen="ended";if(screen.equals("completed"))screen="done";if(screen.equals("chats"))screen="recent";previewMuted=screen.equals("muted");
        if(screen.equals("speaking")){speaker=botName;caption="Your next meeting is at ten. You have time for a short walk.";}
        if(screen.equals("thinking")){speaker="You";caption="What is next on my calendar?";}
        if(screen.equals("home_primary")){try{bots=new JSONArray().put(new JSONObject().put("id","preview-primary").put("name","Main Bot").put("lastMessagePreview","Ready when you are"));botPreferences=new JSONObject().put("mainAgentId","preview-primary");}catch(Exception ignored){}screen="bots";}else if(screen.equals("bots")){botPreferences=new JSONObject();}
        if(PIN_PREVIEW_SCREENS.contains(screen))previewPins(screen);
        if(screen.equals("compose_review")){draftMessage=previewMedia?previewDraft("Travel Bot"):"Use three sentences to introduce yourself";botName=previewMedia?"Travel Bot":"Wear test";}
        if(screen.equals("reader")){try{readerEntry=new JSONObject().put("role","assistant").put("atMs",System.currentTimeMillis()).put("text","**Alert:** Taipei to Tokyo one-way. The cheapest this month is **Oct 10 (Sat) NT$3,430**, NT$210 below last time (about **5.8%**), and your lowest on record.\n\nThe cheapest day moved to **Oct 10**; only 2 seats left at this fare. Your Oct 27 pick is now NT$3,980.");botName="Travel Bot";}catch(Exception ignored){}}
        if(screen.equals("ready_long")){clearHistory();try{historyEntries.put(new JSONObject().put("id","long-preview").put("role","assistant").put("text","**Research Bot** has an update.\nThe first task is ready for review.\nThe second task is waiting for input.\nThe third task has a draft.\nThe fourth task is ready tomorrow.\nThe fifth task has a short note.\nThe sixth task is still working.\nThe seventh task is waiting.\nThe eighth task is complete.\nThe ninth task needs review.\nThe tenth task has a summary.\nThe final task is done."));}catch(Exception ignored){}screen="ready";}
        // A question from the Bot's phone call, open with its countdown, and one already answered.
        if(screen.equals("ready_question")){clearHistory();long now=System.currentTimeMillis();
            try{historyEntries.put(new JSONObject().put("id","q-done").put("role","question").put("text","Party of two?").put("atMs",now-60000).put("question",new JSONObject().put("entryId","q-done")
                    .put("askedBy","Luigi's Trattoria").put("prompt","Party of two?").put("deadlineAtMs",now-30000).put("resolution","submitted").put("answer","Yes, two of us")));
                historyEntries.put(new JSONObject().put("id","q-open").put("role","question").put("text","Is 7:30 OK instead of 7?").put("atMs",now).put("question",new JSONObject().put("entryId","q-open")
                    .put("askedBy","Luigi's Trattoria").put("prompt","Is 7:30 OK instead of 7?").put("deadlineAtMs",now+65000)));}catch(Exception ignored){}
            scrollToEnd=true;screen="ready";}
        if(screen.startsWith("history"))previewHistory(screen);
        render();
    }
    private int dp(float value){return Math.round(value*getResources().getDisplayMetrics().density);}
    // The bottom action (Talk, Send…): a whole pill sitting inside the round screen with room to spare at its corners.
    // An edge-hugging button's curved bottom reads as cut off under the Pixel Watch's domed glass. The page still
    // scrolls on behind it to the edge, fading out.
    static final float EDGE_W=.68f;static final int HERO_LIFT=6;static final int EDGE_H=EdgeScale.EDGE_H,EDGE_GAP=EdgeScale.EDGE_GAP,EDGE_CLEAR=EdgeScale.EDGE_CLEAR,EDGE_SPACE=72;
    private boolean roundScreen(){return getResources().getConfiguration().isScreenRound();}
    /** The full-screen face, unless the call's replies are text only (Silent replies, or Match watch sound on vibrate). */
    private boolean wantBigFace(){return bigFace()&&roundScreen()&&!NativeAudio.silentReplies(this);}
    /**
     * With Match watch sound, flipping the watch's sound mid-call silences or restores the voice at once (NativeAudio),
     * so the call screen swaps between the big face and the captioned layout to match, while it's on screen or when it
     * comes back.
     */
    private android.content.BroadcastReceiver soundLayout;
    private void matchCallLayout(){if(!preview&&visible&&isCall()&&bigFaceCall!=wantBigFace())render();}
    private int edgeWidthPx(){return dp(roundScreen()?Math.min(side*EDGE_W,EdgeScale.edgeWidth(side/2f,EDGE_H,EDGE_GAP,EDGE_CLEAR)):side*EDGE_W);}
    private FrameLayout.LayoutParams edgeParams(){FrameLayout.LayoutParams ep=new FrameLayout.LayoutParams(edgeWidthPx(),dp(EDGE_H),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);ep.bottomMargin=dp(roundScreen()?EDGE_GAP:8);return ep;}
    private android.graphics.drawable.Drawable edgeShape(int color){return ripple(shape(color,EDGE_H/2f));}
    /** Lets the page scroll to the screen's edge, fading out behind the edge button. Call before adding the button. */
    private void scrollBehindEdge(){
        FrameLayout.LayoutParams sp=(FrameLayout.LayoutParams)currentScroll.getLayoutParams();sp.bottomMargin=0;currentScroll.setLayoutParams(sp);
        body.setPadding(body.getPaddingLeft(),body.getPaddingTop(),body.getPaddingRight(),body.getPaddingBottom()+dp(EDGE_SPACE));
        View scrim=new View(this);scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x00000000,0xd9000000,0xff000000}));
        scrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);root.addView(scrim,new FrameLayout.LayoutParams(-1,dp(EDGE_SPACE+6),Gravity.BOTTOM));
    }
    private GradientDrawable shape(int color,float radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    /**
     * Listeners on the screen being shown. Once a view is on screen, getViewTreeObserver() is the whole window's,
     * so a listener added to it outlives the screen, and keeps every replaced screen's views in memory, unless
     * render() takes it off again.
     */
    private final java.util.ArrayList<Runnable> screenListeners=new java.util.ArrayList<>();
    private void onScroll(View view,android.view.ViewTreeObserver.OnScrollChangedListener listener){
        view.getViewTreeObserver().addOnScrollChangedListener(listener);
        screenListeners.add(()->{android.view.ViewTreeObserver o=view.getViewTreeObserver();if(o.isAlive())o.removeOnScrollChangedListener(listener);});
    }
    private void onLayout(View view,android.view.ViewTreeObserver.OnGlobalLayoutListener listener){
        view.getViewTreeObserver().addOnGlobalLayoutListener(listener);
        screenListeners.add(()->{android.view.ViewTreeObserver o=view.getViewTreeObserver();if(o.isAlive())o.removeOnGlobalLayoutListener(listener);});
    }
    private void dropScreenListeners(){for(Runnable drop:screenListeners)drop.run();screenListeners.clear();}
    /** Single-line labels and buttons stay one line with their "…", but no longer claim sideways swipes. */
    static void noSideScroll(View view){
        if(view instanceof android.widget.EditText)return;
        if(view instanceof TextView){TextView t=(TextView)view;if(t.canScrollHorizontally(1)||t.canScrollHorizontally(-1))t.setHorizontallyScrolling(false);return;}
        if(view instanceof android.view.ViewGroup){android.view.ViewGroup g=(android.view.ViewGroup)view;for(int i=0;i<g.getChildCount();i++)noSideScroll(g.getChildAt(i));}
    }
    private void render(){
        syncCallVolume();
        // Re-rendering the same screen (history refresh, sync status) keeps the reader's place.
        final int keepY=currentScroll!=null&&screen.equals(renderedScreen)&&!isCall()?currentScroll.getScrollY():0;renderedScreen=screen;bottomAction=false;
        if(!screen.equals("bots"))pickToCall=false;loadingLine=null;
        String chat=visible&&!preview&&screen.equals("ready")?selectedMetadata.optString("id",""):"";
        if(!chat.equals(openChat)){openChat=chat;if(!chat.isEmpty())ReplyAlertService.dismiss(this,chat);}
        for(BotAvatarView face:avatars)face.running(false);avatars.clear();botRows.clear();primaryHero=null;orb=null;if(waveform!=null)waveform.running(false);waveform=null;volumeArc=null;transcriptBody=null;transcriptPlaceholder=false;callStatus=null;callLabel=null;main.removeCallbacks(callClock);
        dropScreenListeners();
        // Window background in AppTheme is already #000000; omitting a second opaque fill on root avoids 1x full-screen overdraw.
        palette();root=new FrameLayout(this);setContentView(root);
        if(screen.equals("launch")){currentScroll=null;body=null;return;}
        ScrollView scroll=new ScrollView(this);currentScroll=scroll;scroll.setFocusable(true);scroll.setFocusableInTouchMode(true);scroll.requestFocus();scroll.setFillViewport(true);scroll.setClipToPadding(false);scroll.setVerticalScrollBarEnabled(false);
        FrameLayout.LayoutParams sp=new FrameLayout.LayoutParams(-1,-1);sp.topMargin=dp(isCall()?(preview?27:19):30);// Pages scroll all the way to the round edge; the gap a hard bottom margin left becomes padding inside the page.
        int edgeRoom=isCall()?0:dp(screen.equals("bots")?9:screen.equals("done")?12:30);sp.bottomMargin=isCall()?dp(side*.12f+50):0;root.addView(scroll,sp);
        body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);body.setGravity(Gravity.CENTER_HORIZONTAL);body.setPadding(dp(side*.12f),dp(isCall()||screen.equals("ready")?0:3),dp(side*.12f),dp(isCall()?0:screen.equals("bots")||screen.equals("done")?12:58)+edgeRoom);scroll.addView(body,new ScrollView.LayoutParams(-1,-2));
        if(isCall()){call();chrome(false);return;}
        // After sending, and when the Bot's reply lands, show the newest message rather than the top of the page:
        // the end of the chat, or its start when the newest comes first.
        if(scrollToEnd&&screen.equals("ready")){scrollToEnd=false;final ScrollView end=scroll;end.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){
            public boolean onPreDraw(){end.getViewTreeObserver().removeOnPreDrawListener(this);View chat=end.findViewWithTag("chat");
                int bottom=Math.max(0,end.getChildAt(0).getHeight()-end.getHeight());end.scrollTo(0,newestFirst()&&chat!=null?Math.min(bottom,chat.getTop()):bottom);return true;}});}
        else if(keepY>0){final ScrollView restored=scroll;restored.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){
            public boolean onPreDraw(){restored.getViewTreeObserver().removeOnPreDrawListener(this);restored.scrollTo(0,keepY);return true;}});}
        switch(screen){
            case "welcome":welcome();break;
            case "qr":qr();break;
            case "bots":botList();break;
            case "bot_actions":if(actionsBot==null){screen="bots";botList();}else botActions();break;
            case "reader":reader();break;
            case "compose_review":composeReview();break;
            case "compose_edit":composeEdit();break;
            case "ready":ready();break;
            case "recent":recent();break;
            case "done":ready();break;
            case "ended":afterCall();break;
            case "call_transcript":callTranscript();break;
            case "launch":break;
            case "dropped":message(getString(R.string.dropped_title),safeError.isEmpty()?getString(R.string.error_text):say(safeError),getString(R.string.action_talk_again),()->talkAgain());break;
            case "attention":task();break;
            case "account_error":accountError();break;
            case "access_link":accessLink();break;
            case "settings":settings();break;
            case "update":update();break;
            case "alerts_setup":alertsSetup();break;
            case "button_setup":buttonSetup();break;
            case "report":report();break;
            case "bot_details":botDetails();break;
            case "signout_confirm":confirmSignOut();break;
            case "microphone":microphone();break;
            case "app_icon":appIcon();break;
            case "approval":approval();break;
            case "task":task();break;
            case "expired":message(getString(R.string.expired_title),getString(R.string.expired_text),getString(R.string.action_new_code),()->beginLogin());break;
            case "offline":message(getString(R.string.offline_title),getString(R.string.offline_text),getString(R.string.action_try_again),()->talkAgain());break;
            case "error":message(getString(R.string.error_title),safeError.isEmpty()?getString(R.string.error_text):say(safeError),getString(R.string.action_try_again),()->talkAgain());break;
            default:screen="ready";ready();break;
        }
        chrome(!screen.equals("report")&&!screen.equals("qr"));
        if(!reportedFullyDrawn&&!screen.equals("launch")){reportedFullyDrawn=true;try{reportFullyDrawn();}catch(RuntimeException ignored){}}
    }
    /**
     * What every Wear OS screen has over its content: the time curved along the top (fading as the page scrolls),
     * a curved scroll indicator by the crown, and list items that shrink as they near the round top and bottom edges.
     */
    private void chrome(boolean transform){
        if(screen.equals("launch"))return;
        final ScrollView scroll=currentScroll;
        TimeArc time=new TimeArc();time.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);root.addView(time,new FrameLayout.LayoutParams(-1,dp(30),Gravity.TOP));
        ScrollArc arc=new ScrollArc(scroll);arc.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);root.addView(arc,new FrameLayout.LayoutParams(-1,-1));
        final float fadeSpan=dp(24);
        final int[] lastState={-1,-1,-1};
        Runnable update=()->{
            int sy=scroll.getScrollY(),sh=scroll.getHeight(),ch=scroll.getChildCount()>0?scroll.getChildAt(0).getHeight():0;
            if(sy==lastState[0]&&sh==lastState[1]&&ch==lastState[2])return;
            lastState[0]=sy;lastState[1]=sh;lastState[2]=ch;
            float a=Math.max(0,1-sy/fadeSpan);if(time.getAlpha()!=a)time.setAlpha(a);
            if(ch>sh+dp(2))arc.invalidate();
            if(transform)EdgeScale.apply(scroll,body0(scroll));
        };
        onScroll(scroll,update::run);
        onLayout(scroll,update::run);
    }
    private static LinearLayout body0(ScrollView scroll){return scroll.getChildCount()>0&&scroll.getChildAt(0) instanceof LinearLayout?(LinearLayout)scroll.getChildAt(0):null;}
    /** The time along the top of the round screen, as Wear OS's TimeText draws it; straight on a square screen. */
    private final class TimeArc extends View {
        private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path=new android.graphics.Path();
        private final android.graphics.RectF oval=new android.graphics.RectF();
        private final float ascent,insetPx;private final boolean round;
        private java.text.SimpleDateFormat fmt;private boolean fmt24;private long shownMinute=-1;private String shownTime="";
        private final Runnable minute=new Runnable(){public void run(){refreshTime();invalidate();scheduleNext();}};
        TimeArc(){super(MainActivity.this);paint.setTypeface(font(500));paint.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,13,getResources().getDisplayMetrics()));paint.setColor(WHITE);paint.setTextAlign(android.graphics.Paint.Align.CENTER);
            ascent=paint.getFontMetrics().ascent;insetPx=dp(6);round=getResources().getConfiguration().isScreenRound();refreshTime();}
        private void refreshTime(){
            long nowMs=System.currentTimeMillis(),min=nowMs/60000;boolean is24=android.text.format.DateFormat.is24HourFormat(getContext());
            if(fmt==null||is24!=fmt24){fmt24=is24;fmt=new java.text.SimpleDateFormat(is24?"H:mm":"h:mm",java.util.Locale.getDefault());shownMinute=-1;}
            if(min!=shownMinute){shownMinute=min;shownTime=fmt.format(new java.util.Date(nowMs));}
        }
        private void scheduleNext(){removeCallbacks(minute);if(getWindowVisibility()==VISIBLE&&isAttachedToWindow())postDelayed(minute,60000-System.currentTimeMillis()%60000);}
        @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){super.onSizeChanged(w,h,oldw,oldh);
            if(round&&w>0){float r=w/2f-insetPx+ascent;oval.set(w/2f-r,w/2f-r,w/2f+r,w/2f+r);path.reset();path.addArc(oval,180,180);}}
        @Override protected void onAttachedToWindow(){super.onAttachedToWindow();refreshTime();scheduleNext();}
        @Override protected void onDetachedFromWindow(){removeCallbacks(minute);super.onDetachedFromWindow();}
        @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);if(visibility==VISIBLE){refreshTime();invalidate();scheduleNext();}else removeCallbacks(minute);}
        @Override protected void onDraw(android.graphics.Canvas canvas){
            if(!round){canvas.drawText(shownTime,getWidth()/2f,insetPx-ascent,paint);return;}
            canvas.drawTextOnPath(shownTime,path,0,0,paint);
        }
    }
    /** Wear OS's curved scroll indicator beside the crown: a short track with the visible part of the page lit. */
    private final class ScrollArc extends View {
        private final ScrollView scroll;private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF ring=new android.graphics.RectF();private final float insetPx,minOverflowPx;private final boolean round;
        ScrollArc(ScrollView scroll){super(MainActivity.this);this.scroll=scroll;paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);paint.setStrokeWidth(dp(4));
            insetPx=dp(5);minOverflowPx=dp(2);round=getResources().getConfiguration().isScreenRound();}
        @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){super.onSizeChanged(w,h,oldw,oldh);
            if(round&&w>0){float r=w/2f-insetPx;ring.set(w/2f-r,h/2f-r,w/2f+r,h/2f+r);}}
        @Override protected void onDraw(android.graphics.Canvas canvas){
            if(scroll.getChildCount()==0)return;int content=scroll.getChildAt(0).getHeight(),view=scroll.getHeight();if(content<=view+minOverflowPx)return;
            float visible=Math.max(.18f,Math.min(1,view/(float)content)),at=Math.min(1,Math.max(0,scroll.getScrollY()/(float)(content-view)));
            float w=getWidth(),h=getHeight();
            if(!round){float top=h*.3f,len=h*.4f;paint.setColor(Look.alpha(WHITE,.25f));canvas.drawLine(w-insetPx,top,w-insetPx,top+len,paint);paint.setColor(WHITE);float t=top+(len-len*visible)*at;canvas.drawLine(w-insetPx,t,w-insetPx,t+len*visible,paint);return;}
            float sweep=36;
            paint.setColor(Look.alpha(WHITE,.25f));canvas.drawArc(ring,-sweep/2,sweep,false,paint);
            float thumb=sweep*visible;paint.setColor(WHITE);canvas.drawArc(ring,-sweep/2+(sweep-thumb)*at,thumb,false,paint);
        }
    }
    /**
     * The watch's own UI font where it has one: Pixel Watch names Google Sans Text "google-sans-text" (with
     * -medium and -bold families). A watch without them gets the default font at the same weight.
     */
    private static final android.util.SparseArray<Typeface> FONTS=new android.util.SparseArray<>();
    static Typeface font(int weight){
        Typeface cached=FONTS.get(weight);if(cached!=null)return cached;
        String family=weight>=600?"google-sans-text-bold":weight>=500?"google-sans-text-medium":"google-sans-text";
        Typeface face=Typeface.create(family,Typeface.NORMAL);
        if(face==null||face.equals(Typeface.DEFAULT))face=Typeface.create(Typeface.DEFAULT,weight,false);
        FONTS.put(weight,face);return face;
    }
    /** Single-line text that stays ellipsized without claiming Wear OS sideways swipe-to-dismiss gestures. */
    private static void oneLine(TextView v,boolean ellipsize){v.setSingleLine(true);v.setHorizontallyScrolling(false);if(ellipsize)v.setEllipsize(android.text.TextUtils.TruncateAt.END);}
    private TextView text(String value,float size,int color){TextView v=new TextView(this);v.setText(value);v.setTextSize(size);v.setTextColor(color);v.setGravity(Gravity.CENTER);v.setIncludeFontPadding(false);v.setPadding(0,0,0,0);
        // Whole words wrap; hyphenated fragments are hard to read on a small round screen.
        v.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);return v;}
    private TextView label(String value,float size,int color){TextView v=text(value,size,color);body.addView(v,new LinearLayout.LayoutParams(-1,-2));return v;}
    private void gap(int amount){View v=new View(this);body.addView(v,new LinearLayout.LayoutParams(1,dp(amount)));}
    /** The screen's title, as Wear's list header: centred, title-medium, with room under the time. */
    private void title(String value){TextView v=label(value,Look.TITLE_L-2,WHITE);v.setTypeface(font(600),Typeface.NORMAL);v.setAccessibilityHeading(true);v.setPadding(dp(8),dp(6),dp(8),0);gap(8);}
    /** A message the app's core wrote, in the watch's language (CoreText). */
    private String say(String message){return CoreText.show(this,message);}
    private Button button(String value,Runnable action){Button b=new Button(this);b.setText(value);b.setTextSize(getResources().getConfiguration().fontScale>1.2f?13:Look.LABEL_M);b.setTextColor(WHITE);b.setTypeface(font(500));b.setAllCaps(false);b.setIncludeFontPadding(false);b.setHorizontallyScrolling(false);b.setMinHeight(0);b.setMinimumHeight(0);b.setPadding(dp(14),dp(6),dp(14),dp(6));b.setBackground(ripple(shape(GLASS,26)));b.setStateListAnimator(null);b.setElevation(0);b.setContentDescription(value);b.setOnClickListener(v->{navigation++;action.run();});return b;}
    private Button action(String value,Runnable action){return action(value,0,action);}
    /** A Material action with its icon at the start, in the accent colour, and the label beside it. */
    private Button action(String value,int icon,Runnable action){
        Button b=button(value,action);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(52));p.topMargin=dp(4);body.addView(b,p);
        Integer resolved=icon!=0?icon:actionIcon(value);if(resolved!=null)iconize(b,resolved,Look.primary);return b;
    }
    /**
     * The app's own actions get Material icons by name, so every list of buttons reads the same way. A label is
     * matched as the watch's language words it.
     */
    private Integer actionIcon(String value){
        for(java.util.Map.Entry<Integer,Integer> e:ACTION_ICON_STRINGS.entrySet())if(value.equals(getString(e.getKey())))return e.getValue();
        return null;
    }
    private static final java.util.Map<Integer,Integer> ACTION_ICON_STRINGS=java.util.Map.ofEntries(
        java.util.Map.entry(R.string.action_try_again,R.drawable.ic_m_refresh),java.util.Map.entry(R.string.action_new_code,R.drawable.ic_m_refresh),
        java.util.Map.entry(R.string.action_report_problem,R.drawable.ic_m_flag),java.util.Map.entry(R.string.action_back,R.drawable.ic_m_back),
        java.util.Map.entry(R.string.action_cancel,R.drawable.ic_m_close),java.util.Map.entry(R.string.action_not_now,R.drawable.ic_m_close),
        java.util.Map.entry(R.string.action_open_chat,R.drawable.ic_m_chat),java.util.Map.entry(R.string.signout_action,R.drawable.ic_m_logout),
        java.util.Map.entry(R.string.settings_title,R.drawable.ic_m_settings),java.util.Map.entry(R.string.action_refresh,R.drawable.ic_m_refresh),
        java.util.Map.entry(R.string.action_details,R.drawable.ic_m_info),java.util.Map.entry(R.string.ready_load_older,R.drawable.ic_m_history),
        java.util.Map.entry(R.string.report_use_email,R.drawable.ic_m_mail),java.util.Map.entry(R.string.report_use_issue,R.drawable.ic_m_phone),
        java.util.Map.entry(R.string.recent_title,R.drawable.ic_m_chat),java.util.Map.entry(R.string.action_message,R.drawable.ic_m_edit));
    private void iconize(Button b,int icon,int tint){
        android.graphics.drawable.Drawable d=getDrawable(icon).mutate();d.setTint(tint);d.setBounds(0,0,dp(22),dp(22));
        b.setCompoundDrawablesRelative(d,null,null,null);b.setCompoundDrawablePadding(dp(10));b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);oneLine(b,true);
    }
    /** Wear's compact button: a short tonal pill with an icon, or a round icon button when it has no label. */
    private Button compact(String value,int icon,Runnable action){
        Button b=button(value,action);b.setTextSize(Look.LABEL_S);android.graphics.drawable.Drawable d=getDrawable(icon).mutate();d.setTint(Look.primary);
        if(value.isEmpty()){b.setPadding(0,0,0,0);b.setForeground(new android.graphics.drawable.InsetDrawable(d,dp(8)));b.setBackground(ripple(shape(GLASS,18)));return b;}
        d.setBounds(0,0,dp(18),dp(18));b.setCompoundDrawablesRelative(d,null,null,null);b.setCompoundDrawablePadding(dp(6));b.setPadding(dp(12),0,dp(14),0);b.setBackground(ripple(shape(GLASS,18)));return b;
    }
    /** A press ripple over a shape, in the content colour, as Material buttons show. */
    private android.graphics.drawable.Drawable ripple(android.graphics.drawable.Drawable shape){
        return new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Look.alpha(Look.onSurface,.16f)),shape,null);
    }
    private void welcome(){boolean large=getResources().getConfiguration().fontScale>1.2f;
        LinearLayout group=new LinearLayout(this);
        group.setGravity(Gravity.CENTER);
        for(String name:new String[]{"Inbox Bot","Grok Wear","Notes Bot"}){
            BotAvatarView face=new BotAvatarView(this,true);
            face.configure(true,"welcome:"+name,name,null,null,null);
            face.state("ready",Look.primary,0);
            face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            boolean centre=name.equals("Grok Wear");
            if(centre){face.running(visible);avatars.add(face);}
            int size=dp(centre?52:32);
            group.addView(face,new LinearLayout.LayoutParams(size,size));
        }
        body.addView(group,new LinearLayout.LayoutParams(-1,dp(52)));
        gap(2);
        TextView welcomeTitle=label("Grok Wear",large?18:Look.DISPLAY_S,WHITE);welcomeTitle.setTypeface(font(600),Typeface.NORMAL);welcomeTitle.setAccessibilityHeading(true);gap(2);
        label(getString(R.string.welcome_tagline),Look.BODY_M,SECONDARY);gap(12);
        gap(66);label(getString(preview?R.string.welcome_preview:R.string.welcome_own_account),Look.BODY_S,SECONDARY);gap(4);label(getString(R.string.welcome_unofficial),Look.BODY_S,SECONDARY);
        String signIn=getString(R.string.action_sign_in);Button connect=pinnedAction(signIn,null,()->beginLogin());iconize(connect,R.drawable.ic_m_login,Look.onPrimary);centreIcon(connect,signIn);
        body.setPadding(body.getPaddingLeft(),dp(34),body.getPaddingRight(),body.getPaddingBottom());
    }
    /** An edge button's icon and label, centred together. */
    private void centreIcon(Button b,String value){b.setGravity(Gravity.CENTER);int inset=Math.max(dp(8),(edgeWidthPx()-dp(22)-dp(10)-(int)Math.ceil(b.getPaint().measureText(value)))/2);b.setPadding(inset,dp(6),inset,dp(6));}
    private void qr(){TextView context=label(getString(preview?R.string.qr_demo_title:R.string.qr_title),13,WHITE);context.setTypeface(font(600),Typeface.NORMAL);gap(3);
        ImageView qr=new ImageView(this);qr.setContentDescription(getString(preview?R.string.qr_demo_description:R.string.qr_description));
        if(preview)drawQr(qr,"https://example.invalid/ui-preview");else loadQr(qr);
        int size=dp(Math.min(94,side*.49f));body.addView(qr,new LinearLayout.LayoutParams(size,size));gap(3);
        label(getString(preview?R.string.qr_demo_note:R.string.qr_scan),12,SECONDARY);
        action(getString(R.string.action_new_code),()->beginLogin());qrCancel=action(getString(R.string.action_cancel),()->cancelLogin());qrCancel.setEnabled(preview||!loginAttempt.isEmpty());
    }
    private void drawQr(ImageView image,String data){
        try{java.util.Map<com.google.zxing.EncodeHintType,Object> hints=new java.util.EnumMap<>(com.google.zxing.EncodeHintType.class);
            hints.put(com.google.zxing.EncodeHintType.MARGIN,2);
            BitMatrix bits=new QRCodeWriter().encode(data,BarcodeFormat.QR_CODE,0,0,hints);
            int m=bits.getWidth();int[] pixels=new int[m*m];
            for(int y=0;y<m;y++){int row=y*m;for(int x=0;x<m;x++)pixels[row+x]=bits.get(x,y)?Color.BLACK:Color.WHITE;}
            Bitmap bitmap=Bitmap.createBitmap(m,m,Bitmap.Config.ARGB_8888);bitmap.setPixels(pixels,0,m,0,0,m,m);
            android.graphics.drawable.BitmapDrawable sharp=new android.graphics.drawable.BitmapDrawable(getResources(),bitmap);sharp.setFilterBitmap(false);
            image.setImageDrawable(sharp);image.setScaleType(ImageView.ScaleType.FIT_XY);
        }catch(Exception ignored){image.setContentDescription(getString(R.string.qr_unavailable));}
    }
    private void loadQr(ImageView image){task(()->account.pendingLogin(),value->{String url=value.optString("login_url","");loginAttempt=value.optString("login_attempt","");if(qrCancel!=null)qrCancel.setEnabled(!loginAttempt.isEmpty());if(!url.isEmpty())drawQr(image,url);else{screen="expired";render();}});}
    private java.util.List<JSONObject> orderedBots(){java.util.ArrayList<JSONObject> result=new java.util.ArrayList<>();java.util.HashSet<String> added=new java.util.HashSet<>();JSONArray pins=botPreferences.optJSONArray("pinnedAgentIds");if(pins!=null)for(int p=0;p<pins.length();p++)for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);if(b!=null&&pins.optString(p).equals(b.optString("id"))&&added.add(b.optString("id")))result.add(b);}for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);if(b!=null&&added.add(b.optString("id")))result.add(b);}return result;}
    private JSONObject primaryBot(){String id=botPreferences.optString("mainAgentId","");if(id.isEmpty())return null;for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);if(b!=null&&id.equals(b.optString("id")))return b;}return null;}
    private boolean compactHero(){return side<200;}
    private JSONObject previewBot(String name,String message,boolean unread){try{return new JSONObject().put("id","preview-"+name.toLowerCase(java.util.Locale.ROOT).replace(' ','-')).put("name",name).put("lastMessagePreview",message).put("hasUnread",unread).put("isRunning",!unread);}catch(Exception impossible){return new JSONObject();}}
    // The Talk label is larger; given as a size, not read from the text, so a translated label keeps it.
    private void styleTalk(Button talk){styleTalk(talk,getString(R.string.action_talk),15);}
    private void styleTalk(Button talk,String label){styleTalk(talk,label,12);}
    private void styleTalk(Button talk,String label,int size){talk.setText(label);talk.setTextSize(size);talk.setCompoundDrawablesRelativeWithIntrinsicBounds(new VoiceGlyph(),null,null,null);talk.setCompoundDrawablePadding(dp(6));oneLine(talk,true);int inset=Math.max(dp(8),(edgeWidthPx()-dp(26)-dp(8)-(int)Math.ceil(talk.getPaint().measureText(label)))/2);talk.setPadding(inset,dp(6),inset,dp(6));}
    private void primaryAction(JSONObject bot,boolean start){if(preview){choosePreview(bot.optString("name"));if(start)talk();}else chooseBot(bot.optString("id"),start);}
    private void botList(){
        JSONObject primary=primaryBot();java.util.List<JSONObject> pinned=pinnedBots(primary);
        if(!pinned.isEmpty())markPinHintDone();
        if(primary!=null){FrameLayout.LayoutParams scroll=(FrameLayout.LayoutParams)currentScroll.getLayoutParams();scroll.topMargin=0;currentScroll.setLayoutParams(scroll);body.setPadding(0,0,0,dp(24));scrollBehindEdge();FrameLayout hero=new FrameLayout(this);hero.setTag("hero");body.addView(hero,new LinearLayout.LayoutParams(-1,dp(side-67)));
            // The hero sits a little high so its last line clears the Talk pill. A new version or the pin hint goes in the list below.
            String update=preview?"":UpdateCheck.available(this);
            boolean hint=!update.isEmpty()||pinned.isEmpty()&&!pinHintDone()&&(preview||botsCached);int lift=compactHero()?0:HERO_LIFT;
            BotAvatarView face=newAvatar(primary.optString("name"),primary);face.state("ready",WHITE,0);face.running(visible);avatars.add(face);face.setContentDescription(getString(primary.optBoolean("awaiting")?R.string.bot_primary_needs_you_description:R.string.bot_primary_description,primary.optString("name")));face.setOnClickListener(v->{navigation++;primaryAction(primary,false);});int faceSize=compactHero()?48:64;FrameLayout.LayoutParams fp=new FrameLayout.LayoutParams(dp(faceSize),dp(faceSize),Gravity.TOP|Gravity.CENTER_HORIZONTAL);fp.topMargin=dp((compactHero()?30:side*.34f-32)-lift);hero.addView(face,fp);
            // A drawn star rather than "★": the glyph comes from a fallback font whose line box sits it low in the circle.
            ImageView star=new ImageView(this);star.setImageResource(R.drawable.ic_m_star);star.setImageTintList(android.content.res.ColorStateList.valueOf(Look.onPrimary));star.setScaleType(ImageView.ScaleType.FIT_CENTER);star.setPadding(dp(5.5f),dp(5.5f),dp(5.5f),dp(5.5f));GradientDrawable badge=shape(Look.primary,12);badge.setStroke(dp(2),Look.BACKGROUND);star.setBackground(badge);star.setContentDescription(getString(R.string.bot_primary));FrameLayout.LayoutParams st=new FrameLayout.LayoutParams(dp(23),dp(23),Gravity.TOP|Gravity.CENTER_HORIZONTAL);st.leftMargin=dp(22);st.topMargin=fp.topMargin+dp(faceSize-21);hero.addView(star,st);
            TextView name=text(primary.optString("name"),getResources().getConfiguration().fontScale>1.2f?12:16,WHITE);oneLine(name,true);FrameLayout.LayoutParams np=new FrameLayout.LayoutParams(dp(side*.76f),dp(22),Gravity.TOP|Gravity.CENTER_HORIZONTAL);np.topMargin=dp((compactHero()?80:side*.535f-11)-lift);hero.addView(name,np);
            boolean primaryAwaiting=primary.optBoolean("awaiting");String primaryPreview=MessageText.plain(primary.optString("lastMessagePreview",primaryAwaiting?"":getString(R.string.bot_ready_to_talk)));
            TextView sub=text(primaryAwaiting?"":primaryPreview,compactHero()?11:12,SECONDARY);sub.setTag(primaryAwaiting?"bot_status":"bot_excerpt");if(primaryAwaiting)sub.setText(needsYou(primaryPreview));oneLine(sub,true);FrameLayout.LayoutParams xp=new FrameLayout.LayoutParams(dp(side*.76f),dp(20),Gravity.TOP|Gravity.CENTER_HORIZONTAL);xp.topMargin=dp(Math.min(side-88,side*.615f-10)-lift);hero.addView(sub,xp);
            primaryHero=new PrimaryHeroHolder(primary.optString("id",""),primary.optString("name",""),primary.optString("avatarShape",""),primary.optString("avatarColor",""),face,sub);
            String talkTo=getString(R.string.bot_talk_description,primary.optString("name",getString(R.string.bot_your_primary)));
            Button talk=button(talkTo,()->primaryAction(primary,true));styleTalk(talk);talk.setContentDescription(talkTo);talk.setTag("home_primary_talk");talk.setTextColor(Look.onPrimary);talk.setBackground(edgeShape(Look.primary));talk.setEnabled(!historyStaging()&&!botSelectionPending);FrameLayout.LayoutParams ep=edgeParams();root.addView(talk,ep);
            LinearLayout list=new LinearLayout(this);list.setTag("list");list.setOrientation(LinearLayout.VERTICAL);list.setPadding(dp(side*.055f),dp(10),dp(side*.055f),0);body.addView(list,new LinearLayout.LayoutParams(-1,-2));body=list;
            if(hint){TextView line;if(update.isEmpty()){line=text(getString(R.string.bots_pin_hint),12,SECONDARY);line.setCompoundDrawablesRelativeWithIntrinsicBounds(new PinGlyph(SECONDARY,12,false,false),null,null,null);line.setCompoundDrawablePadding(dp(4));}
                else{line=text(getString(R.string.bots_update_line,update),12,WHITE);line.setContentDescription(getString(R.string.bots_update_description,update));line.setOnClickListener(v->openUpdate("bots"));}
                LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-2,dp(18));hp.gravity=Gravity.CENTER_HORIZONTAL;hp.bottomMargin=dp(4);body.addView(line,hp);}
            if(!pinned.isEmpty())pinnedGrid(pinned);
        }else{wideList();title(getString(R.string.bots_title));
            String update=preview?"":UpdateCheck.available(this);
            if(!update.isEmpty())action(getString(R.string.settings_update_available,update),()->openUpdate("bots"));
            if(pickToCall)label(getString(R.string.bots_choose_to_call),12,WHITE);
            else if(!preview&&preferencesKnown&&bots.length()>0)label(getString(R.string.bots_no_main),12,SECONDARY);
            gap(8);if(!pinned.isEmpty())pinnedGrid(pinned);}
        if(preview&&bots.length()<2){if(primary==null)botChip("Main Bot",BLUE,()->choosePreview("Main Bot"),previewBot("Main Bot","Latest reply from your Bot",true));botChip("Research Bot",BLUE,()->choosePreview("Research Bot"),previewBot("Research Bot","Your task update is ready",false));action(getString(R.string.settings_title),()->openSettings());return;}
        if(botsLoading&&!botsCached){loadingLine=label(loadingText(),12,SECONDARY);main.removeCallbacks(loadingTick);main.postDelayed(loadingTick,1000);}if(botSelectionPending)label(getString(R.string.bots_switching),12,SECONDARY);
        if(bots.length()==0&&!botsCached&&!selectedMetadata.optString("id","").isEmpty())botChip(botName,BLUE,()->chooseBot(selectedMetadata.optString("id")),selectedMetadata);
        else{java.util.List<GrokCore.SectionGroup> groups=sectionGroups(primary,pinned);
            // No desktop sections: one group, headed "Bots" under the Primary Bot's hero; without a hero the page title says it.
            if(groups==null){java.util.HashSet<String> shown=new java.util.HashSet<>();if(primary!=null)shown.add(primary.optString("id"));for(JSONObject bot:pinned)shown.add(bot.optString("id"));
                java.util.ArrayList<JSONObject> rest=new java.util.ArrayList<>();for(JSONObject bot:orderedBots())if(!shown.contains(bot.optString("id")))rest.add(bot);
                groups=java.util.Collections.singletonList(new GrokCore.SectionGroup(primary!=null?getString(R.string.bots_title):null,"bots",rest));}
            GrokCore.Shelf shelf=GrokCore.shelve(groups,uiSet(HIDDEN_BOTS));java.util.Set<String> folds=uiSet(FOLDED_SECTIONS);
            for(GrokCore.SectionGroup group:shelf.listed){String key="section:"+group.id;boolean folded=group.name!=null&&folds.contains(key);
                if(group.name!=null)sectionHeading(sectionName(group.name),folded,group.bots.size(),()->{toggleUiSet(FOLDED_SECTIONS,key);renderBotListPreservingScroll();});
                if(!folded)for(JSONObject bot:group.bots)botChip(bot.optString("name",getString(R.string.bot_unnamed)),BLUE,()->primaryAction(bot,pickToCall),bot);}
            // Hidden Bots stay one tap away, folded at the end, so a hide is never a dead end.
            if(!shelf.hidden.isEmpty()){sectionHeading(getString(R.string.bots_hidden),!hiddenExpanded,shelf.hidden.size(),()->{hiddenExpanded=!hiddenExpanded;renderBotListPreservingScroll();});
                if(hiddenExpanded)for(JSONObject bot:shelf.hidden)botChip(bot.optString("name",getString(R.string.bot_unnamed)),BLUE,()->primaryAction(bot,pickToCall),bot);}}
        if(!botListError.isEmpty())label(say(botListError),12,SECONDARY);if(botsCached||!botsLoading){if(bots.length()==0&&botListError.isEmpty())label(getString(R.string.bots_none),14,SECONDARY);
            // A refresh of a saved list shows that it's running and when the list last arrived, even when nothing changed.
            if(botsCached&&botsLoading){Button busy=action(getString(R.string.action_refreshing),()->{});busy.setEnabled(false);}else action(getString(botsCached?R.string.action_refresh:R.string.action_try_again),()->loadBots());
            if(botsCached&&!botsLoading&&botsFetchedAtMs>0&&botListError.isEmpty())label(getString(R.string.bots_updated,agoText(botsFetchedAtMs)),11,SECONDARY);}
        // The report summary stays English: it goes to the maintainer.
        if(!preview&&!botListError.isEmpty()){action(getString(R.string.action_report_problem),()->openReport("Bot list: "+botListError,"bots"));action(getString(R.string.action_details),()->{screen="bot_details";render();});}
        action(getString(R.string.settings_title),()->openSettings());
    }
    /** The core's own headings, for a section without a name and for Bots in none, in the watch's language. */
    private String sectionName(String name){return name.equals("Bots")?getString(R.string.bots_title):name.equals("Other Bots")?getString(R.string.bots_other):name;}
    /** The Bots after the Primary and pinned ones, under the desktop sidebar's sections; null without sections. */
    private java.util.List<GrokCore.SectionGroup> sectionGroups(JSONObject primary,java.util.List<JSONObject> pinned){
        java.util.HashSet<String> skip=new java.util.HashSet<>();if(primary!=null)skip.add(primary.optString("id"));for(JSONObject bot:pinned)skip.add(bot.optString("id"));
        return GrokCore.sectionGroups(botPreferences.optJSONArray("sections"),orderedBots(),skip);
    }
    /**
     * A section's name above its Bots, styled like the list headers, with a chevron: tap it to fold the section away.
     * Folded, it shows how many Bots it holds. Folds stay on this watch; the desktop sidebar isn't changed.
     */
    private void sectionHeading(String name,boolean folded,int count,Runnable toggle){
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(10),dp(10),dp(10),dp(6));row.setMinimumHeight(dp(40));
        row.setBackground(ripple(shape(0x00000000,20)));row.setClickable(true);row.setFocusable(true);
        TextView label=text(folded?name+" · "+count:name,Look.TITLE_S,SECONDARY);label.setTypeface(font(500));oneLine(label,true);label.setGravity(Gravity.START);
        row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        ImageView chevron=new ImageView(this);android.graphics.drawable.Drawable d=getDrawable(R.drawable.ic_m_expand).mutate();d.setTint(SECONDARY);chevron.setImageDrawable(d);chevron.setRotation(folded?-90:0);
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);row.addView(chevron,new LinearLayout.LayoutParams(dp(20),dp(20)));
        row.setContentDescription(name+", "+getResources().getQuantityString(R.plurals.bots_count,count,count));row.setStateDescription(getString(folded?R.string.section_collapsed:R.string.section_expanded));row.setAccessibilityHeading(true);
        row.setOnClickListener(v->{navigation++;v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);toggle.run();});
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.topMargin=dp(2);body.addView(row,rp);
    }
    // Watch-only list choices, by Bot id and by section. The Hidden group starts folded each time the app opens.
    static final String HIDDEN_BOTS="hidden_bots",FOLDED_SECTIONS="collapsed_sections";private boolean hiddenExpanded;
    private java.util.Set<String> uiSet(String key){try{return new java.util.HashSet<>(getSharedPreferences("grokwear_ui",MODE_PRIVATE).getStringSet(key,java.util.Collections.emptySet()));}catch(RuntimeException unavailable){return new java.util.HashSet<>();}}
    private void toggleUiSet(String key,String value){java.util.Set<String> set=uiSet(key);if(!set.remove(value))set.add(value);
        try{getSharedPreferences("grokwear_ui",MODE_PRIVATE).edit().putStringSet(key,set).apply();}catch(RuntimeException ignored){}}
    private void openUpdate(String from){updateReturnScreen=from;screen="update";render();}
    /** A newer Grok Wear: a code for the phone to open its release page, where the download and notes are. */
    private void update(){
        String version=UpdateCheck.available(this);
        title(version.isEmpty()?getString(R.string.update_current):getString(R.string.update_title,version));
        if(!version.isEmpty()){
            android.util.DisplayMetrics shape=getResources().getDisplayMetrics();gap(3);
            ImageView code=new ImageView(this);code.setContentDescription(getString(R.string.update_qr_description,version));
            int size=drawDenseQr(code,UpdateCheck.page(version),(int)(Math.min(shape.heightPixels,shape.widthPixels)*.6f));
            body.addView(code,new LinearLayout.LayoutParams(size,size));gap(4);
            label(getString(R.string.update_text),12,SECONDARY);
        }
        action(getString(R.string.action_back),()->{screen=updateReturnScreen;render();});
    }
    private void botChip(String name,int accent,Runnable action){botChip(name,accent,action,null);}
    private void botChip(String name,int accent,Runnable action,JSONObject metadata){
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(10),0,dp(10),0);row.setBackground(ripple(shape(CARD_ROW,26)));row.setClickable(true);row.setFocusable(true);row.setContentDescription(name);row.setOnClickListener(v->{navigation++;action.run();});row.setEnabled(!botSelectionPending);
        boolean selected=preview?name.equals(botName):metadata!=null&&!selectedMetadata.optString("id","").isEmpty()&&metadata.optString("id","").equals(selectedMetadata.optString("id"));
        row.setSelected(selected);if(selected)row.setStateDescription(getString(R.string.state_selected));
        boolean working=working(metadata),awaiting=metadata!=null&&metadata.optBoolean("awaiting");int unread=metadata==null?0:Math.max(0,metadata.optInt("unreadCount",0));boolean hasUnread=metadata!=null&&(unread>0||metadata.optBoolean("hasUnread"));
        // Avatar with a green dot while the Bot is working, like the live status in Grok Bot's watch views.
        FrameLayout avatar=new FrameLayout(this);BotAvatarView face=newAvatar(name,metadata);face.state("ready",BLUE,0);face.running(visible);avatars.add(face);avatar.addView(face,new FrameLayout.LayoutParams(dp(34),dp(34)));
        View dot=statusDot(GREEN,CARD_ROW);dot.setVisibility(working?View.VISIBLE:View.GONE);avatar.addView(dot,dotAt(10,24,24));row.addView(avatar,new LinearLayout.LayoutParams(dp(34),dp(34)));
        TextView nameLabel=text(name,Look.LABEL_M,WHITE);nameLabel.setTypeface(font(hasUnread?700:500));nameLabel.setTag("bot_name");oneLine(nameLabel,true);LinearLayout names=new LinearLayout(this);names.setOrientation(LinearLayout.VERTICAL);nameLabel.setGravity(Gravity.START);nameLabel.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);names.addView(nameLabel,new LinearLayout.LayoutParams(-1,-2));
        // Second line: "Needs you" while the Bot waits for you, "Working…" while busy, else the latest message, else the Bot's role.
        String previewText=metadata==null?"":metadata.optString("lastMessagePreview",""),role=metadata==null?"":metadata.optString("title","");
        String plainPreview=previewText.isEmpty()?"":MessageText.plain(previewText);
        String second=working?getString(R.string.bot_working):!plainPreview.isEmpty()?plainPreview:role;
        TextView sub=text(awaiting?"":second,12,working&&!awaiting?GREEN:SECONDARY);if(awaiting)sub.setText(needsYou(plainPreview));
        sub.setTag(awaiting||working?"bot_status":"bot_excerpt");oneLine(sub,true);sub.setGravity(Gravity.START);sub.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        sub.setVisibility(awaiting||!second.isEmpty()?View.VISIBLE:View.GONE);names.addView(sub,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(0,-2,1);np.setMarginStart(dp(8));row.addView(names,np);
        // The dot needs a fixed width: a plain View that wraps its content takes all the room left, hiding the name.
        View badge=hasUnread?unreadBadge(unread):null;
        if(badge!=null){LinearLayout.LayoutParams ub=new LinearLayout.LayoutParams(unread>0?-2:dp(8),dp(unread>0?18:8));ub.setMarginStart(dp(4));row.addView(badge,ub);}
        row.setContentDescription(name+spokenState(awaiting,working,unread,hasUnread));
        if(selected){TextView check=text("✓",16,BLUE);check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);row.addView(check,new LinearLayout.LayoutParams(dp(20),-2));}
        String botId=metadata==null?"":metadata.optString("id","");
        if(!botId.isEmpty()&&!isPrimaryId(botId))row.setOnLongClickListener(v->{openBotActions(metadata);return true;});
        if(!botId.isEmpty())botRows.put(botId,new BotRowHolder(row,dot,nameLabel,sub,badge,selected,name,metadata.optString("avatarShape",""),metadata.optString("avatarColor","")));
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,dp(getResources().getConfiguration().fontScale>1.2f?62:52));rp.topMargin=dp(6);body.addView(row,rp);
    }
    private boolean working(JSONObject metadata){return metadata!=null&&(metadata.optBoolean("isRunning")||metadata.optBoolean("isRunningTurn")||metadata.optBoolean("isComposingMessage"));}
    /** What TalkBack adds after a Bot's name: that it needs you, is working, or has unread messages. */
    private String spokenState(boolean awaiting,boolean working,int count,boolean unread){
        return (awaiting?", "+getString(R.string.bot_spoken_needs_you):"")+(working?", "+getString(R.string.bot_spoken_working):"")
            +(count>0?", "+getResources().getQuantityString(R.plurals.bot_spoken_unread_count,count,count):unread?", "+getString(R.string.bot_spoken_unread):"");
    }
    /** "Needs you" in orange, then the latest message in the line's own grey: the Bot is waiting for your answer. */
    private CharSequence needsYou(String preview){
        String mark=getString(R.string.bot_needs_you);android.text.SpannableString line=new android.text.SpannableString(preview.isEmpty()?mark:mark+" · "+preview);
        line.setSpan(new android.text.style.ForegroundColorSpan(ORANGE),0,mark.length(),0);return line;
    }
    /** A round status dot with a ring in the surface colour, so it reads against the avatar. */
    private View statusDot(int color,int ring){View dot=new View(this);GradientDrawable mark=new GradientDrawable();mark.setShape(GradientDrawable.OVAL);mark.setColor(color);mark.setStroke(dp(2),ring);dot.setBackground(mark);dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);return dot;}
    private FrameLayout.LayoutParams dotAt(int size,int left,int top){FrameLayout.LayoutParams at=new FrameLayout.LayoutParams(dp(size),dp(size),Gravity.TOP|Gravity.LEFT);at.leftMargin=dp(left);at.topMargin=dp(top);return at;}
    /** Blue pill with the unread count (99+ at most), or a small dot when the count is unknown. */
    private View unreadBadge(int count){
        if(count<=0)return statusDot(BLUE,BLUE);
        TextView badge=text(count>99?"99+":Integer.toString(count),11,WHITE);badge.setTypeface(font(600));badge.setMinWidth(dp(18));badge.setPadding(dp(5),0,dp(5),0);badge.setBackground(shape(BLUE,9));badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);return badge;
    }
    private JSONArray pinIds(){JSONArray pins=botPreferences.optJSONArray("pinnedAgentIds");return pins==null?new JSONArray():pins;}
    private boolean isPinned(String id){JSONArray pins=pinIds();for(int i=0;i<pins.length();i++)if(id.equals(pins.optString(i)))return true;return false;}
    private boolean isPrimaryId(String id){return !id.isEmpty()&&id.equals(botPreferences.optString("mainAgentId",""));}
    private boolean pinsFull(){return pinsFullAt>=0&&pinIds().length()>=pinsFullAt;}
    /** Pins in account order that are in the roster, without the Primary. Ids not loaded are skipped, never removed. */
    private java.util.List<JSONObject> pinnedBots(JSONObject primary){
        java.util.ArrayList<JSONObject> result=new java.util.ArrayList<>();java.util.HashSet<String> added=new java.util.HashSet<>();JSONArray pins=pinIds();
        for(int p=0;p<pins.length();p++)for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);String id=b==null?"":b.optString("id");
            if(!id.isEmpty()&&id.equals(pins.optString(p))&&(primary==null||!id.equals(primary.optString("id")))&&added.add(id))result.add(b);}
        return result;
    }
    private boolean pinHintDone(){if(preview)return false;try{return getSharedPreferences("grokwear_ui",MODE_PRIVATE).getBoolean("pin_hint_done",false);}catch(Exception unavailable){return false;}}
    private void markPinHintDone(){if(preview||pinHintDone())return;try{getSharedPreferences("grokwear_ui",MODE_PRIVATE).edit().putBoolean("pin_hint_done",true).apply();}catch(Exception unavailable){}}
    /** Two columns of 74 × 70 dp tiles. Nine or more pins fold to seven tiles and a "+N" tile. */
    private void pinnedGrid(java.util.List<JSONObject> pins){
        listHeader(getString(R.string.pin_pinned));
        boolean folded=pins.size()>8&&!pinGridExpanded;int shown=folded?7:pins.size(),cells=shown+(folded?1:0);LinearLayout row=null;
        for(int i=0;i<cells;i++){
            if(i%2==0){row=new LinearLayout(this);row.setGravity(Gravity.CENTER_HORIZONTAL);LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,dp(70));if(i>0)rp.topMargin=dp(6);body.addView(row,rp);}
            LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(dp(74),dp(70));if(i%2==1)tp.setMarginStart(dp(6));row.addView(i<shown?pinTile(pins.get(i)):moreTile(pins.size()-7),tp);
        }
        gap(10);
    }
    private View pinTile(JSONObject bot){
        String id=bot.optString("id",""),name=bot.optString("name",getString(R.string.bot_unnamed));
        FrameLayout tile=new FrameLayout(this);tile.setClickable(true);tile.setFocusable(true);tile.setEnabled(!botSelectionPending);
        boolean selected=preview?name.equals(botName):!selectedMetadata.optString("id","").isEmpty()&&id.equals(selectedMetadata.optString("id"));
        if(selected){View ring=new View(this);GradientDrawable halo=new GradientDrawable();halo.setShape(GradientDrawable.OVAL);halo.setStroke(Math.max(1,Math.round(1.5f*getResources().getDisplayMetrics().density)),WHITE);ring.setBackground(halo);FrameLayout.LayoutParams rl=new FrameLayout.LayoutParams(dp(52),dp(52),Gravity.TOP|Gravity.CENTER_HORIZONTAL);rl.topMargin=dp(3);tile.addView(ring,rl);}
        BotAvatarView face=newAvatar(name,bot);face.state("ready",BLUE,0);face.running(visible);avatars.add(face);face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        // The avatar view draws its face at 76% of its box: a 58 dp box shows the 44 dp face.
        tile.addView(face,new FrameLayout.LayoutParams(dp(58),dp(58),Gravity.TOP|Gravity.CENTER_HORIZONTAL));
        int count=Math.max(0,bot.optInt("unreadCount",0));boolean unread=count>0||bot.optBoolean("hasUnread"),working=working(bot),awaiting=bot.optBoolean("awaiting");
        // Working: a green dot at the avatar's lower right. Unread: the count badge (or a dot) at its upper right. Needs you: an orange dot at its upper left.
        if(working)tile.addView(statusDot(GREEN,Color.BLACK),dotAt(12,47,40));
        if(awaiting)tile.addView(statusDot(ORANGE,Color.BLACK),dotAt(12,15,6));
        if(unread){View badge=unreadBadge(count);FrameLayout.LayoutParams at=new FrameLayout.LayoutParams(count>0?-2:dp(12),dp(count>0?18:12),Gravity.TOP|Gravity.LEFT);at.leftMargin=dp(count>0?44:47);at.topMargin=dp(count>0?2:6);tile.addView(badge,at);}
        TextView label=text(name,12,WHITE);oneLine(label,true);FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,dp(16),Gravity.TOP);lp.topMargin=dp(54);tile.addView(label,lp);
        tile.setContentDescription(name+", "+getString(R.string.bot_spoken_pinned)+spokenState(awaiting,working,count,unread)+(selected?", "+getString(R.string.bot_spoken_selected):""));
        tile.setOnClickListener(v->{boolean call=pickToCall;navigation++;primaryAction(bot,call);});tile.setOnLongClickListener(v->{openBotActions(bot);return true;});
        if(id.equals(justPinnedId)){justPinnedId="";tile.setScaleX(.6f);tile.setScaleY(.6f);tile.setAlpha(0);tile.animate().scaleX(1).scaleY(1).alpha(1).setDuration(260).setInterpolator(new android.view.animation.OvershootInterpolator()).start();}
        return tile;
    }
    private View moreTile(int hidden){
        FrameLayout tile=new FrameLayout(this);tile.setClickable(true);tile.setFocusable(true);
        TextView disc=text("+"+hidden,16,WHITE);disc.setTypeface(font(500));GradientDrawable round=new GradientDrawable();round.setShape(GradientDrawable.OVAL);round.setColor(GLASS);disc.setBackground(round);disc.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams fp=new FrameLayout.LayoutParams(dp(44),dp(44),Gravity.TOP|Gravity.CENTER_HORIZONTAL);fp.topMargin=dp(4);tile.addView(disc,fp);
        TextView more=text(getString(R.string.pins_more),12,SECONDARY);more.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,dp(16),Gravity.TOP);lp.topMargin=dp(54);tile.addView(more,lp);
        tile.setContentDescription(getResources().getQuantityString(R.plurals.pins_more_description,hidden,hidden));tile.setOnClickListener(v->{pinGridExpanded=true;renderBotListPreservingScroll();});
        return tile;
    }
    private void openBotActions(JSONObject bot){
        if(botSelectionPending||isPrimaryId(bot.optString("id")))return;
        root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        homeScrollY=currentScroll==null?0:currentScroll.getScrollY();actionsBot=bot;navigation++;screen="bot_actions";render();
    }
    private void closeBotActions(){
        actionsBot=null;screen="bots";render();final ScrollView restored=currentScroll;final int y=homeScrollY;
        restored.post(()->{if(currentScroll==restored&&screen.equals("bots"))restored.scrollTo(0,y);});
    }
    /** Long-press sheet: Pin or Unpin, Talk, Open chat. */
    private void botActions(){
        JSONObject bot=actionsBot;String name=bot.optString("name",getString(R.string.bot_unnamed));
        BotAvatarView face=newAvatar(name,bot);face.state("ready",BLUE,0);face.running(visible);avatars.add(face);face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);body.addView(face,new LinearLayout.LayoutParams(dp(48),dp(48)));gap(2);
        TextView title=label(name,15,WHITE);title.setTypeface(font(500));oneLine(title,true);gap(2);
        View[] pin=pinViews(bot,true);if(pin[0]!=null)body.addView(pin[0],new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,dp(48));pp.topMargin=dp(6);body.addView(pin[1],pp);
        Button talk=action(getString(R.string.action_talk),()->{actionsBot=null;screen="bots";primaryAction(bot,true);});styleTalk(talk);talk.setTextColor(Look.onPrimary);talk.setBackground(shape(Look.primary,26));talk.setContentDescription(getString(R.string.bot_talk_description,name));
        action(getString(R.string.action_open_chat),()->{actionsBot=null;screen="bots";primaryAction(bot,false);});
        // Only list Bots can be hidden: the Primary and pinned ones sit above the list. A hidden Bot can always come back.
        String id=bot.optString("id","");boolean hidden=uiSet(HIDDEN_BOTS).contains(id);JSONObject primary=primaryBot();
        if(!id.isEmpty()&&(hidden||!isPinned(id)&&(primary==null||!id.equals(primary.optString("id"))))){
            Button hide=action(getString(hidden?R.string.bot_show:R.string.bot_hide),hidden?R.drawable.ic_m_visibility:R.drawable.ic_m_visibility_off,()->{
                toggleUiSet(HIDDEN_BOTS,id);root.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);closeBotActions();});
            hide.setContentDescription(getString(hidden?R.string.bot_show_description:R.string.bot_hide_description,name));}
    }
    /** The pin control and the line above it: an error, pins full, offline, or "Pinned" on the Bot page. */
    private View[] pinViews(JSONObject bot,boolean sheet){
        String id=bot.optString("id",""),name=bot.optString("name",getString(R.string.bot_unnamed));boolean pinned=isPinned(id),saving=!pinSavingId.isEmpty()&&pinSavingId.equals(id);
        boolean online=preview||VoiceService.online(this),full=!pinned&&!saving&&pinsFull();
        TextView line=null;
        if(!saving&&id.equals(pinErrorId)){line=text(getString(R.string.pin_save_failed),12,0xffff7a72);line.setCompoundDrawablesRelativeWithIntrinsicBounds(new AlertGlyph(),null,null,null);}
        else if(full){String fullWords=getString(R.string.pins_full);android.text.SpannableString words=new android.text.SpannableString(fullWords+" "+getString(R.string.pins_full_hint));words.setSpan(new android.text.style.ForegroundColorSpan(0xffffb340),0,fullWords.length(),0);words.setSpan(new android.text.style.ForegroundColorSpan(SECONDARY),fullWords.length(),words.length(),0);line=text("",12,SECONDARY);line.setText(words);line.setMaxLines(2);}
        else if(!online&&!saving)line=text(getString(R.string.pin_offline),12,SECONDARY);
        else if(pinned&&!sheet){line=text(getString(R.string.pin_pinned),12,SECONDARY);line.setCompoundDrawablesRelativeWithIntrinsicBounds(new PinGlyph(SECONDARY,11,true,false),null,null,null);if(id.equals(pinFadeId)){pinFadeId="";line.setAlpha(0);line.animate().alpha(1).setDuration(200).start();}}
        if(line!=null)line.setCompoundDrawablePadding(dp(4));
        LinearLayout control=new LinearLayout(this);control.setGravity(Gravity.CENTER);control.setPadding(dp(14),0,dp(14),0);control.setMinimumWidth(dp(90));control.setClickable(true);control.setFocusable(true);
        control.setBackground(new android.graphics.drawable.InsetDrawable(shape(GLASS,22),0,dp(2),0,dp(2)));
        if(saving){ProgressBar spinner=new ProgressBar(this);spinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(WHITE));spinner.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);control.addView(spinner,new LinearLayout.LayoutParams(dp(14),dp(14)));}
        else{ImageView icon=new ImageView(this);icon.setImageDrawable(new PinGlyph(WHITE,16,false,pinned));icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);control.addView(icon,new LinearLayout.LayoutParams(dp(16),dp(16)));}
        TextView words=text(getString(saving?(pinSavingTarget?R.string.pin_pinning:R.string.pin_unpinning):pinned?R.string.pin_unpin:R.string.pin_pin),14,WHITE);words.setTypeface(font(500));oneLine(words,false);LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(-2,-2);wp.setMarginStart(dp(6));control.addView(words,wp);
        boolean usable=!saving&&online&&!full&&!botSelectionPending;control.setEnabled(usable);if(!usable&&!saving)control.setAlpha(.4f);
        control.setContentDescription(getString(saving?(pinSavingTarget?R.string.pin_pinning_description:R.string.pin_unpinning_description):pinned?R.string.pin_unpin_description:R.string.pin_pin_description,name));
        control.setOnClickListener(v->{navigation++;setPinned(bot,!pinned);});
        return new View[]{line,control};
    }
    private void setPinned(JSONObject bot,boolean pin){
        String id=bot.optString("id","");if(id.isEmpty()||!pinSavingId.isEmpty()||isPrimaryId(id))return;
        pinErrorId="";pinSavingId=id;pinSavingTarget=pin;rerenderPins();
        final int request=++pinRequest;
        // The account may still store a late write; Home then shows whatever it stored.
        main.postDelayed(()->{if(request==pinRequest&&id.equals(pinSavingId))pinFailed(request,id,false);},10000);
        if(preview){int mine=previewEpoch;main.postDelayed(()->{if(mine!=previewEpoch)return;
            try{JSONArray ids=GrokCore.withPin(new JSONObject().put("settings",new JSONObject().put("pinnedAgents",new JSONObject().put("agentIds",pinIds()))),id,pin);pinSaved(request,id,pin,new JSONObject(botPreferences.toString()).put("pinnedAgentIds",ids));}
            catch(Exception impossible){pinFailed(request,id,false);}},700);return;}
        final String expected=botsAccountBinding;
        preferencesWorker.execute(()->{
            try{JSONObject prefs=account.setPinned(id,pin);main.post(()->{if(expected.equals(botsAccountBinding))pinSaved(request,id,pin,prefs);});}
            catch(GrokCore.Failure refused){boolean full=BotAccount.PINS_FULL.equals(refused.code);main.post(()->pinFailed(request,id,full));}
            catch(Exception failed){main.post(()->pinFailed(request,id,false));}
        });
    }
    private void pinSaved(int request,String id,boolean pin,JSONObject prefs){
        botPreferences=prefs;GrokTileService.refresh(this);if(pinsFullAt>=0&&pinIds().length()<pinsFullAt)pinsFullAt=-1;
        if(request!=pinRequest){rerenderPins();return;}
        pinSavingId="";pinErrorId="";if(pin){markPinHintDone();justPinnedId=id;pinFadeId=id;}
        if(root!=null)root.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);
        if(visible&&screen.equals("bot_actions")&&actionsBot!=null&&id.equals(actionsBot.optString("id"))){closeBotActions();return;}
        rerenderPins();
    }
    private void pinFailed(int request,String id,boolean full){
        if(request!=pinRequest||!id.equals(pinSavingId))return;
        pinSavingId="";if(full)pinsFullAt=pinIds().length();else pinErrorId=id;
        if(root!=null)root.performHapticFeedback(android.view.HapticFeedbackConstants.REJECT);
        rerenderPins();refreshPins(true);
    }
    private void rerenderPins(){if(visible&&PIN_RERENDER_SCREENS.contains(screen)&&(preview||!VoiceService.snapshot().active))render();}
    /** Pins can change on the phone or desktop: re-read them at most every 30 seconds, or now after a failed write. */
    private void refreshPins(boolean now){
        if(preview||botsAccountBinding.isEmpty())return;long elapsed=android.os.SystemClock.elapsedRealtime();
        if(!now&&lastPinsReadElapsed>0&&elapsed-lastPinsReadElapsed<30000)return;lastPinsReadElapsed=elapsed;
        final int request=botRequest;final String expected=botsAccountBinding;
        preferencesWorker.execute(()->{try{
            if(!expected.equals(accountIdentity(account.authState())))return;
            JSONObject prefs=account.botPreferences();main.post(()->applyBotPreferences(request,expected,prefs));
        }catch(Exception optionalUnavailable){}});
    }
    /** The Bot page's own Bot for the pin control; null for the Primary Bot or an unknown Bot. */
    private JSONObject currentPinBot(){
        if(preview){for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);if(b!=null&&botName.equals(b.optString("name")))return isPrimaryId(b.optString("id"))?null:b;}return null;}
        String id=selectedMetadata.optString("id","");return id.isEmpty()||isPrimaryId(id)?null:selectedMetadata;
    }
    private void previewPins(String value){
        try{bots=new JSONArray().put(new JSONObject().put("id","preview-primary").put("name","Main Bot").put("lastMessagePreview","Ready when you are"));
            String[] names={"Research Bot","Travel Bot","Inbox Bot","Release Bot","Notes Bot","Fitness Bot","Budget Bot","Reading Bot","Garden Bot","Music Bot","Recipe Bot"};
            String[] lines={"3 new papers summarised","Tokyo fare dropped to NT$3,430","","Build 0.4.1 passed all checks","Saved your meeting notes","10,000 steps today","October spending is under plan","","Time to water the tomatoes","New playlist for your run","Dinner idea: miso salmon"};
            for(int i=0;i<names.length;i++){JSONObject b=previewBot(names[i],previewMedia&&!lines[i].isEmpty()?lines[i]:"Latest update from "+names[i],i==1||i==6).put("isRunning",i==2||i==7);
                if(i==1)b.put("unreadCount",3);if(i==6)b.put("unreadCount",12);if(i==8&&!previewMedia){b.remove("lastMessagePreview");b.put("title","Platform ops");}bots.put(b);}
            JSONArray pins=new JSONArray().put("preview-primary");int count=value.equals("home_overflow")?11:value.equals("home_pinned")||value.equals("bot_pinned")||value.equals("home_sections")?4:0;
            for(int i=0;i<count;i++)pins.put(bots.getJSONObject(i+1).getString("id"));
            botPreferences=new JSONObject().put("mainAgentId","preview-primary").put("pinnedAgentIds",pins);
            // Two desktop sections; the Bots in neither land in Other Bots.
            if(value.equals("home_sections"))botPreferences.put("sections",new JSONArray()
                .put(new JSONObject().put("id","preview-work").put("name","Work").put("agentIds",new JSONArray().put(bots.getJSONObject(5).getString("id")).put(bots.getJSONObject(7).getString("id"))))
                .put(new JSONObject().put("id","preview-home").put("name","Home").put("agentIds",new JSONArray().put(bots.getJSONObject(9).getString("id")).put(bots.getJSONObject(11).getString("id")).put(bots.getJSONObject(6).getString("id")))));
            pinErrorId="";pinSavingId="";pinsFullAt=-1;pinGridExpanded=false;actionsBot=null;
            if(value.equals("home_pinned")){botName="Travel Bot";screen="bots";}
            else if(value.equals("home_overflow")||value.equals("home_sections"))screen="bots";
            else if(value.equals("bot_pinned")){botName="Research Bot";screen="ready";}
            else{actionsBot=bots.getJSONObject(1);screen="bot_actions";if(value.equals("pin_error"))pinErrorId=actionsBot.getString("id");if(value.equals("pins_full"))pinsFullAt=0;}
        }catch(Exception ignored){}
    }
    /** Material Symbols "keep" and "keep_off" shapes, drawn on a 24-unit grid. */
    private final class PinGlyph extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);private final android.graphics.Path head=new android.graphics.Path();private final int color,size;private final boolean filled,off;
        PinGlyph(int color,int size,boolean filled,boolean off){this.color=color;this.size=size;this.filled=filled;this.off=off;head.moveTo(9,3);head.lineTo(15,3);head.lineTo(14,9);head.lineTo(17,12);head.lineTo(7,12);head.lineTo(10,9);head.close();}
        @Override public int getIntrinsicWidth(){return dp(size);}@Override public int getIntrinsicHeight(){return dp(size);}
        @Override public void draw(android.graphics.Canvas canvas){android.graphics.Rect b=getBounds();canvas.save();canvas.translate(b.left,b.top);canvas.scale(b.width()/24f,b.height()/24f);
            p.setColor(color);p.setStrokeWidth(2);p.setStrokeCap(android.graphics.Paint.Cap.ROUND);p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            p.setStyle(filled?android.graphics.Paint.Style.FILL_AND_STROKE:android.graphics.Paint.Style.STROKE);canvas.drawPath(head,p);
            p.setStyle(android.graphics.Paint.Style.STROKE);canvas.drawLine(12,12,12,21,p);if(off)canvas.drawLine(4,4,20,20,p);canvas.restore();}
        @Override public void setAlpha(int alpha){p.setAlpha(alpha);}@Override public void setColorFilter(android.graphics.ColorFilter filter){p.setColorFilter(filter);}@Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
    }
    /** Edit pencil, stroked in the text colour. */
    private final class PencilGlyph extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);private final android.graphics.Path pen=new android.graphics.Path();
        PencilGlyph(){pen.moveTo(4,20);pen.lineTo(4.5f,16);pen.lineTo(16,4.5f);pen.lineTo(19.5f,8);pen.lineTo(8,19.5f);pen.close();}
        @Override public int getIntrinsicWidth(){return dp(16);}@Override public int getIntrinsicHeight(){return dp(16);}
        @Override public void draw(android.graphics.Canvas canvas){android.graphics.Rect b=getBounds();canvas.save();canvas.translate(b.left,b.top);canvas.scale(b.width()/24f,b.height()/24f);
            p.setColor(WHITE);p.setStyle(android.graphics.Paint.Style.STROKE);p.setStrokeWidth(2);p.setStrokeJoin(android.graphics.Paint.Join.ROUND);p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            canvas.drawPath(pen,p);canvas.drawLine(13.5f,7,17,10.5f,p);canvas.restore();}
        @Override public void setAlpha(int alpha){p.setAlpha(alpha);}@Override public void setColorFilter(android.graphics.ColorFilter filter){p.setColorFilter(filter);}@Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
    }
    /** Paper-plane send arrow, filled black for the white Send pill. */
    private final class SendGlyph extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);private final android.graphics.Path plane=new android.graphics.Path();
        SendGlyph(){plane.moveTo(3,20.5f);plane.lineTo(21.5f,12);plane.lineTo(3,3.5f);plane.lineTo(3,10);plane.lineTo(15,12);plane.lineTo(3,14);plane.close();}
        @Override public int getIntrinsicWidth(){return dp(18);}@Override public int getIntrinsicHeight(){return dp(18);}
        @Override public void draw(android.graphics.Canvas canvas){android.graphics.Rect b=getBounds();canvas.save();canvas.translate(b.left,b.top);canvas.scale(b.width()/24f,b.height()/24f);if(rtl())canvas.scale(-1,1,12,12);
            p.setColor(Look.onPrimary);p.setStyle(android.graphics.Paint.Style.FILL);
            canvas.drawPath(plane,p);canvas.restore();}
        @Override public void setAlpha(int alpha){p.setAlpha(alpha);}@Override public void setColorFilter(android.graphics.ColorFilter filter){p.setColorFilter(filter);}@Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
    }
    private final class AlertGlyph extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        @Override public int getIntrinsicWidth(){return dp(12);}@Override public int getIntrinsicHeight(){return dp(12);}
        @Override public void draw(android.graphics.Canvas canvas){android.graphics.Rect b=getBounds();canvas.save();canvas.translate(b.left,b.top);canvas.scale(b.width()/24f,b.height()/24f);
            p.setColor(0xffff7a72);p.setStyle(android.graphics.Paint.Style.STROKE);p.setStrokeWidth(2.4f);p.setStrokeCap(android.graphics.Paint.Cap.ROUND);canvas.drawCircle(12,12,10,p);canvas.drawLine(12,7,12,13,p);canvas.drawPoint(12,17,p);canvas.restore();}
        @Override public void setAlpha(int alpha){p.setAlpha(alpha);}@Override public void setColorFilter(android.graphics.ColorFilter filter){p.setColorFilter(filter);}@Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
    }
    private BotAvatarView newAvatar(String name,JSONObject metadata){
        BotAvatarView face=new BotAvatarView(this,true);applyAvatar(face,name,metadata);return face;
    }
    private void applyAvatar(BotAvatarView face,String name,JSONObject metadata){
        String id=metadata==null?"":metadata.optString("id","");
        String shape=!preview&&!id.isEmpty()?AvatarPolicy.shape(metadata):null;
        String color=!preview&&!id.isEmpty()?AvatarPolicy.color(metadata):null;
        String photo=!preview&&metadata!=null&&metadata.has("avatarDataUrl")?metadata.optString("avatarDataUrl",""):null;
        face.configure(preview,id,name,shape,color,photo);
    }
    private void choosePreview(String name){clearHistory();botName=name;
        if(previewMedia)try{String[] chat=name.equals("Travel Bot")?new String[]{"Watch fares to Tokyo for me","On it. I'll message you here when a fare drops."}:new String[]{"What is next on my calendar?","Your next meeting is at ten."};
            long now=System.currentTimeMillis();historyEntries.put(new JSONObject().put("id","demo-user").put("role","user").put("text",chat[0]).put("atMs",now-3600_000L));
            historyEntries.put(new JSONObject().put("id","demo-bot").put("role","assistant").put("text",chat[1]).put("atMs",now-3540_000L));}catch(Exception ignored){}
        screen="ready";render();}
    private static String previewDraft(String bot){if(bot.equals("Notes Bot"))return "Next meeting?";return bot.equals("Travel Bot")?"Find the cheapest flight to Tokyo next week":"Use three sentences to introduce yourself";}
    private static String previewReply(String bot){if(bot.equals("Notes Bot"))return "Design review at **10 AM**.";return bot.equals("Travel Bot")?"Cheapest next week: **Thu Oct 29, NT$3,430**, the lowest this month. Want me to hold a seat?":"Hi! I'm your Bot. Ask me anything from your watch and I'll take care of it.";}
    private int accent(){
        String token=preview?BotAvatarView.previewLook(botName)[1]:selectedMetadata.optString("id","").isEmpty()?"":AvatarPolicy.color(selectedMetadata);
        return BotAvatarView.themeColor(this,token,WHITE);
    }
    private String currentConversationIdentity(){String id=selectedMetadata.optString("id","");if(id.isEmpty()||botsAccountBinding.isEmpty())return "";return new JSONArray().put(botsAccountBinding).put(id).put(selectedMetadata.optBoolean("viewerIsOwner",true)?"":selectedMetadata.optString("viewerSessionId","")).toString();}
    private boolean hasCurrentReceipt(){return !receiptIdentity.isEmpty()&&receiptIdentity.equals(currentConversationIdentity());}
    private boolean takeOwnHistoryRefresh(boolean active,boolean staging){if(active||staging||historyLoading||!receiptRefreshPending||!screen.equals("ready")||!hasCurrentReceipt())return false;receiptRefreshPending=false;return true;}
    private void edgeTalk(){
        Button talk=button(getString(R.string.action_start_voice_chat),()->talk());styleTalk(talk);talk.setTextColor(Look.onPrimary);talk.setBackground(edgeShape(Look.primary));talk.setEnabled(!historyStaging()&&!botSelectionPending);
        FrameLayout.LayoutParams ep=edgeParams();root.addView(talk,ep);
    }
    private void ready(){
        callTimers.clear();questionTimers.clear();main.removeCallbacks(callTimer);main.removeCallbacks(questionReveal);
        FrameLayout.LayoutParams sp=(FrameLayout.LayoutParams)currentScroll.getLayoutParams();sp.topMargin=0;currentScroll.setLayoutParams(sp);body.setPadding(0,0,0,dp(28));scrollBehindEdge();
        // A Bot other than the Primary gets a compact hero with its pin control under the name.
        JSONObject pinBot=currentPinBot();View[] pin=pinBot==null?null:pinViews(pinBot,false);boolean caption=pin!=null&&pin[0]!=null;
        FrameLayout hero=new FrameLayout(this);hero.setTag("hero");hero.setMinimumHeight(dp(side-67));body.addView(hero,new LinearLayout.LayoutParams(-1,pin==null?dp(side-67):-2));
        BotAvatarView face=newAvatar(botName,selectedMetadata);face.state(screen.equals("done")?"done":"ready",accent(),0);face.running(visible);avatars.add(face);int faceSize=pin!=null?(caption?40:47):compactHero()?48:64;FrameLayout.LayoutParams fp=new FrameLayout.LayoutParams(dp(faceSize),dp(faceSize),Gravity.TOP|Gravity.CENTER_HORIZONTAL);fp.topMargin=dp(pin!=null?(caption?32:31)-HERO_LIFT:compactHero()?30:side*.34f-32-HERO_LIFT);hero.addView(face,fp);
        TextView name=text(botName,getResources().getConfiguration().fontScale>1.2f?12:16,WHITE);name.setTypeface(font(600));oneLine(name,true);name.setContentDescription(getString(R.string.ready_current_bot,botName));FrameLayout.LayoutParams np=new FrameLayout.LayoutParams(dp(side*.76f),dp(22),Gravity.TOP|Gravity.CENTER_HORIZONTAL);np.topMargin=dp(pin!=null?(caption?67:74)-HERO_LIFT:compactHero()?80:side*.535f-11-HERO_LIFT);hero.addView(name,np);
        if(pin!=null){LinearLayout stack=new LinearLayout(this);stack.setOrientation(LinearLayout.VERTICAL);stack.setGravity(Gravity.CENTER_HORIZONTAL);
            if(caption){pin[0].setLayoutParams(new LinearLayout.LayoutParams(-2,-2));stack.addView(pin[0]);}
            stack.addView(pin[1],new LinearLayout.LayoutParams(-2,dp(48)));
            FrameLayout.LayoutParams sp2=new FrameLayout.LayoutParams(dp(side*.76f),-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);sp2.topMargin=np.topMargin+dp(22);hero.addView(stack,sp2);}
        else{String last="";if(historyEntries.length()>0){JSONObject entry=historyEntries.optJSONObject(historyEntries.length()-1);if(entry!=null)last=entry.optString("text");}if(last.isEmpty())last=selectedMetadata.optString("lastMessagePreview","");
            TextView excerpt=text(last.isEmpty()?getString(preview?R.string.ready_preview_excerpt:R.string.bot_ready_to_talk):MessageText.plain(last),compactHero()?11:12,SECONDARY);excerpt.setTag("bot_excerpt");oneLine(excerpt,true);FrameLayout.LayoutParams xp=new FrameLayout.LayoutParams(dp(side*.76f),dp(20),Gravity.TOP|Gravity.CENTER_HORIZONTAL);xp.topMargin=dp(Math.min(side-88,side*.615f-10)-(pin==null&&!compactHero()?HERO_LIFT:0));hero.addView(excerpt,xp);}
        LinearLayout chat=new LinearLayout(this);chat.setOrientation(LinearLayout.VERTICAL);chat.setPadding(dp(side*.12f),dp(10),dp(side*.12f),0);body.addView(chat,new LinearLayout.LayoutParams(-1,-2));body=chat;
        // Swipe goes back too; these small buttons are for anyone who doesn't know the gesture. Above the chat, so
        // "scroll to the newest message" still ends on a message.
        LinearLayout nav=new LinearLayout(this);nav.setGravity(Gravity.CENTER);
        nav.addView(compact(getString(R.string.bots_title),R.drawable.ic_m_list,()->openBotPicker()),new LinearLayout.LayoutParams(-2,dp(36)));
        LinearLayout.LayoutParams gear=new LinearLayout.LayoutParams(dp(36),dp(36));gear.setMarginStart(dp(6));Button settingsButton=compact("",R.drawable.ic_m_settings,()->openSettings());settingsButton.setContentDescription(getString(R.string.settings_title));nav.addView(settingsButton,gear);
        body.addView(nav,new LinearLayout.LayoutParams(-1,-2));
        listHeader(getString(R.string.ready_chat));messageButton();if(historyLoading&&historyEntries.length()==0)label(getString(R.string.history_loading),12,SECONDARY);if(historyStale)label(getString(R.string.history_stale),12,SECONDARY);if(!historyError.isEmpty())label(historyError,12,SECONDARY);
        if(historyEntries.length()==0&&!historyLoading)label(getString(R.string.ready_no_messages),12,SECONDARY);
        chat.setTag("chat");boolean newest=newestFirst();int count=historyEntries.length();
        // Grok's usage-limit notice takes the delivery line of the message it answers, else sits at the chat's newest end.
        JSONObject usage=usageTray();int newestEnd=body.getChildCount();
        // Newest first: messages still sending come first, then the chat from its newest message back.
        boolean noticed=newest&&outgoingBubbles(usage);
        for(int k=0;k<count;k++){JSONObject e=historyEntries.optJSONObject(newest?count-1-k:k);if(e==null)continue;if(e.has("approval"))approvalCard(e.optJSONObject("approval"));else if(e.has("call"))phoneCallCard(e.optJSONObject("call"));else if(e.has("question"))questionCard(e.optJSONObject("question"));
            else if(e.has("widget"))widgetCard(e,Widgets.movedOn(historyEntries,newest?count-1-k:k));else if(e.has("phoneTool"))phoneToolCard();else chatBubble(e);}
        if(!newest)noticed=outgoingBubbles(usage);
        if(usage!=null&&!noticed)usageNotice(usage,newest?newestEnd:body.getChildCount(),false);
        if(historyHasMore&&historyPages<5){Button older=action(getString(R.string.ready_load_older),()->loadHistory(true));older.setEnabled(!historyLoading);}
        if(screen.equals("done")||(!preview&&hasCurrentReceipt()&&receiptElapsed>0)){long ms=preview?102000:receiptElapsed;label(getString(R.string.ready_voice_chat,duration(ms)),12,SECONDARY);}
        if(CallTranscript.hasWords(lastCallHere()))action(getString(R.string.action_last_call),R.drawable.ic_m_history,()->openTranscript());
        String sync=preview?(previewSaving?"Saving shared history":""):hasCurrentReceipt()?receiptSync:"";if(!sync.isEmpty())label(syncText(sync),12,SECONDARY);
        if(!safeError.isEmpty())label(say(safeError),12,SECONDARY);edgeTalk();
    }
    private void chatBubble(JSONObject entry){
        String raw=entry.optString("text");MessageText.Styled styled=MessageText.styled(raw);String who=entry.optString("role").equals("user")?getString(R.string.speaker_you):botName;
        TextView bubble=label("",14,WHITE);bubble.setText(rich(styled));bubble.setTag("chat_message");bubble.setGravity(Gravity.START);bubble.setMaxLines(4);bubble.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bubble.setContentDescription(getString(R.string.message_read_description,who,styled.text));bubble.setFocusable(true);bubble.setClickable(true);
        // A tap opens the whole message full screen, in larger text, scrolled with the crown.
        bubble.setOnClickListener(v->{navigation++;readerEntry=entry;readerReturnY=currentScroll==null?0:currentScroll.getScrollY();readerReturnScreen=screen.equals("call_transcript")?"call_transcript":"ready";screen="reader";render();});
        boolean mine=entry.optString("role").equals("user");bubble.setPadding(dp(12),dp(9),dp(12),dp(9));bubble.setTextColor(mine?Look.onPrimaryContainer:WHITE);
        bubble.setBackground(ripple(bubbleShape(mine?Look.primaryContainer:CARD,mine)));bubble.setMaxWidth(dp(side*.76f*.9f));
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-2,-2);bp.gravity=mine?Gravity.END:Gravity.START;bp.topMargin=dp(6);bubble.setLayoutParams(bp);
    }
    /** The app's language reads right to left (Arabic, Hebrew, Urdu), so rows and arrows are mirrored. */
    private boolean rtl(){return getResources().getConfiguration().getLayoutDirection()==View.LAYOUT_DIRECTION_RTL;}
    /** A chat bubble: round corners, with the one nearest its sender tighter, like a speech bubble's tail. */
    private GradientDrawable bubbleShape(int color,boolean mine){GradientDrawable d=new GradientDrawable();d.setColor(color);float r=dp(13),t=dp(5);
        // Yours sit at the end edge: the right, or the left in a right-to-left language.
        d.setCornerRadii(mine!=rtl()?new float[]{r,r,r,r,t,t,r,r}:new float[]{r,r,r,r,r,r,t,t});return d;}
    /** A list's header, as Wear's ListHeader: centred, title-small, quieter than the screen title. */
    private void listHeader(String name){TextView h=label(name,Look.TITLE_S,SECONDARY);h.setTypeface(font(500));h.setAccessibilityHeading(true);oneLine(h,true);h.setPadding(0,dp(10),0,dp(4));}
    /** Message text with **bold** key words and numbers kept bold. */
    private CharSequence rich(MessageText.Styled styled){
        if(styled.bold.length==0)return styled.text;
        android.text.SpannableString text=new android.text.SpannableString(styled.text);
        for(int i=0;i+1<styled.bold.length;i+=2)text.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),styled.bold[i],styled.bold[i+1],android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }
    /** "Message" pill: dictate or type a text message to this Bot, then review it before sending. */
    private void messageButton(){
        if(!preview&&selectedMetadata.optString("id","").isEmpty())return;
        Button message=action(getString(R.string.action_message),()->composeMessage());message.setCompoundDrawablesRelativeWithIntrinsicBounds(new PencilGlyph(),null,null,null);message.setCompoundDrawablePadding(dp(6));
        message.setContentDescription(getString(R.string.message_description,botName));message.setEnabled(!messageSending&&!botSelectionPending);
    }
    static CharSequence[] quickReplies(android.content.Context context){return context.getResources().getTextArray(R.array.quick_replies);}
    private void composeMessage(){
        answering=null;
        if(preview){draftMessage=previewDraft(botName);screen="compose_review";render();return;}
        try{
            android.content.Intent input=androidx.wear.input.RemoteInputIntentHelper.createActionRemoteInputIntent();
            // Quick replies sit above the keyboard and dictation, as on a watch's messages app; a pick still goes to review.
            android.app.RemoteInput field=new android.app.RemoteInput.Builder("message").setLabel(getString(R.string.compose_hint,botName)).setChoices(quickReplies(this)).setAllowFreeFormInput(true).build();
            androidx.wear.input.RemoteInputIntentHelper.putRemoteInputsExtra(input,java.util.Collections.singletonList(field));
            startActivityForResult(input,MESSAGE_INPUT);
        }catch(RuntimeException unavailable){draftMessage="";editDraft="";screen="compose_edit";render();}
    }
    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        super.onActivityResult(request,result,data);
        if(request!=MESSAGE_INPUT||result!=RESULT_OK||data==null)return;
        Bundle values=android.app.RemoteInput.getResultsFromIntent(data);CharSequence text=values==null?null:values.getCharSequence("message");
        if(text==null||text.toString().trim().isEmpty())return;
        draftMessage=text.toString().trim();screen="compose_review";render();
    }
    /** Review before sending, like Grok Bot's watch views: the text, Edit, and a big Send. */
    private void composeReview(){
        body.setPadding(dp(side*.12f),dp(34),dp(side*.12f),dp(8));
        // Inset further than the card so a long Bot name wraps inside the round edge.
        // An answer to a question from the Bot's phone call goes to whoever asks it, through the Bot.
        String asked=answering==null?"":answering.optString("askedBy");
        TextView title=label(answering==null?getString(R.string.compose_send_to,botName):asked.isEmpty()?getString(R.string.compose_answer_call):getString(R.string.compose_answer,asked),14,WHITE);title.setTypeface(font(500));title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);title.setPadding(dp(side*.06f),0,dp(side*.06f),0);gap(4);
        TextView card=label(draftMessage,14,Look.onPrimaryContainer);card.setGravity(Gravity.START);card.setPadding(dp(14),dp(10),dp(14),dp(10));card.setBackground(bubbleShape(Look.primaryContainer,true));card.setMaxLines(8);card.setEllipsize(android.text.TextUtils.TruncateAt.END);card.setContentDescription(getString(R.string.compose_message_description,draftMessage));
        // Tap the message to edit it: a separate Edit button would sit behind Send on a round screen.
        android.graphics.drawable.Drawable pencil=getDrawable(R.drawable.ic_m_edit).mutate();pencil.setTint(Look.alpha(Look.onPrimaryContainer,.8f));pencil.setBounds(0,0,dp(16),dp(16));
        card.setCompoundDrawablesRelative(null,null,pencil,null);card.setCompoundDrawablePadding(dp(8));card.setPadding(dp(14),dp(10),dp(12),dp(10));
        card.setForeground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Look.alpha(Look.onSurface,.16f)),null,bubbleShape(0xffffffff,true)));card.setClickable(true);card.setEnabled(!messageSending);
        card.setOnClickListener(v->{navigation++;editDraft=draftMessage;screen="compose_edit";render();});
        Button send=pinnedAction(getString(messageSending?R.string.state_sending:R.string.action_send),new SendGlyph(),()->sendDraft());send.setEnabled(!messageSending&&!draftMessage.isEmpty());send.setContentDescription(answering==null?getString(R.string.compose_send_description,botName):getString(R.string.compose_send_answer_description));
        if(!safeError.isEmpty()){gap(6);label(say(safeError),12,0xffff7a72);}
    }
    /** A big white button pinned above the bottom edge, like Talk, so it can never scroll off the round screen. */
    private Button pinnedAction(String value,android.graphics.drawable.Drawable icon,Runnable action){
        FrameLayout.LayoutParams sp=(FrameLayout.LayoutParams)currentScroll.getLayoutParams();sp.topMargin=0;currentScroll.setLayoutParams(sp);scrollBehindEdge();
        Button b=button(value,action);b.setTextColor(Look.onPrimary);b.setBackground(edgeShape(Look.primary));b.setTextSize(16);
        if(icon!=null){b.setCompoundDrawablesRelativeWithIntrinsicBounds(icon,null,null,null);b.setCompoundDrawablePadding(dp(8));
            // Centres the icon and label together.
            int inset=Math.max(dp(8),(edgeWidthPx()-icon.getIntrinsicWidth()-dp(8)-(int)Math.ceil(b.getPaint().measureText(value)))/2);b.setPadding(inset,dp(6),inset,dp(6));}
        FrameLayout.LayoutParams ep=edgeParams();root.addView(b,ep);bottomAction=true;
        return b;
    }
    /** Fix the text with the watch keyboard (dictation from the keyboard works too). */
    private void composeEdit(){
        body.setPadding(dp(side*.12f),dp(34),dp(side*.12f),dp(8));
        label(getString(answering==null?R.string.compose_edit:R.string.question_your_answer),13,SECONDARY);gap(6);
        EditText field=new EditText(this);field.setText(editDraft);field.setTextColor(WHITE);field.setTextSize(15);field.setHint(answering==null?getString(R.string.compose_hint,botName):questionHint(answering));field.setHintTextColor(SECONDARY);
        field.setBackground(shape(GLASS,18));field.setPadding(dp(12),dp(10),dp(12),dp(10));
        // The keyboard's action key finishes the edit (a watch keyboard has no other way out); long text still wraps.
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        field.setHorizontallyScrolling(false);field.setMinLines(2);field.setMaxLines(6);field.setSelection(field.getText().length());
        field.setOnEditorActionListener((v,id,event)->{if(id!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE)return false;finishEdit(v);return true;});
        // Kept as typed so a re-render on resume shows the same text.
        field.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence t,int a,int b,int c){}public void onTextChanged(CharSequence t,int a,int b,int c){}public void afterTextChanged(android.text.Editable t){editDraft=t.toString();}});
        body.addView(field,new LinearLayout.LayoutParams(-1,-2));
        pinnedAction(getString(R.string.action_done),null,()->finishEdit(field));
    }
    private void finishEdit(View field){
        ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(field.getWindowToken(),0);
        draftMessage=editDraft.trim();safeError="";if(draftMessage.isEmpty())answering=null;screen=draftMessage.isEmpty()?"ready":"compose_review";render();
    }
    private void sendDraft(){
        if(messageSending||draftMessage.isEmpty())return;
        if(answering!=null){sendAnswer();return;}
        String text=draftMessage;
        if(preview){
            // Simulated: Sending…, then Sent, then the message and a demo reply land in the chat.
            messageSending=true;render();final int mine=++previewEpoch;final long created=System.currentTimeMillis();final String bot=botName;
            main.postDelayed(()->{if(mine!=previewEpoch)return;messageSending=false;draftMessage="";screen="ready";
                try{botMessages=new JSONArray().put(new JSONObject().put("id","demo-send").put("text",text).put("state","submitting").put("created",created));}catch(Exception ignored){}
                scrollToEnd=true;render();},600);
            main.postDelayed(()->{if(mine!=previewEpoch)return;try{botMessages.getJSONObject(0).put("state","sent");}catch(Exception ignored){}render();},1800);
            main.postDelayed(()->{if(mine!=previewEpoch)return;try{historyEntries.put(new JSONObject().put("id","demo-sent").put("role","user").put("text",text).put("atMs",created));
                historyEntries.put(new JSONObject().put("id","demo-reply").put("role","assistant").put("text",previewReply(bot)).put("atMs",System.currentTimeMillis()));}catch(Exception ignored){}
                botMessages=new JSONArray();scrollToEnd=true;render();},4200);
            // Left the app by then (even swiped out of it): the same reply alert a real send gets, for its demo Bot.
            if(previewMedia){final android.content.Context app=getApplicationContext();final String id=previewBot(bot,"",false).optString("id");
                PREVIEW_ALERT.postDelayed(()->{if(!visible)ReplyAlertService.notifyReply(app,id,bot,previewReply(bot),
                    new Intent(app,HomeActivity.class).putExtra("ui_preview",true).putExtra("preview_media",true).putExtra("preview_bot",bot));},4200);}
            return;}
        final String botId=selectedMetadata.optString("id","");if(botId.isEmpty())return;
        messageSending=true;safeError="";render();final int mine=epoch;
        worker.execute(()->{JSONObject result=null;String error="";
            try{String id=account.prepareMessage(text,botId);
                // Once admitted the request can't be recalled; leaving the screen before that cancels it.
                result=account.sendMessage(id,()->visible&&mine==epoch);
                // Cancelled before sending, or refused: it never went out, so the draft stays with the reason and no
                // bubble is left behind for it.
                if("failed".equals(result.optString("state"))){error=result.optString("notice",getString(R.string.outgoing_not_sent));result=null;account.deleteMessage(id);}
            }catch(Exception failed){error=failed instanceof GrokCore.Failure&&failed.getMessage()!=null?failed.getMessage():"Couldn’t send. Check your connection.";}
            JSONObject sent=result;String problem=error;
            main.post(()->{messageSending=false;
                if(!problem.isEmpty()){safeError=problem;if(screen.equals("compose_review"))render();return;}
                draftMessage="";safeError="";if(sent!=null&&"sent".equals(sent.optString("state")))root.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);
                screen="ready";scrollToEnd=true;refreshMessages(botId);watchForReply(text,sent==null?System.currentTimeMillis():sent.optLong("created",System.currentTimeMillis()));render();
                // Only a message that went out (or may have) can be answered.
                if(sent!=null&&("sent".equals(sent.optString("state"))||"unknown".equals(sent.optString("state"))))alertReply(botId,sent.optString("id"));});
        });
    }
    /**
     * The watch's own messages that the chat doesn't show yet, with their delivery state. Returns whether Grok's
     * usage-limit notice took the place of one's "Sent".
     */
    private boolean outgoingBubbles(JSONObject usage){
        long now=System.currentTimeMillis();String answered=usage==null?"":answeredBy(usage,now);
        for(int i=0;i<botMessages.length();i++){JSONObject job=botMessages.optJSONObject(i);if(job==null||!outgoing(job,now))continue;
            String state=job.optString("state"),text=job.optString("text");
            TextView bubble=label(text,14,Look.onPrimaryContainer);bubble.setGravity(Gravity.START);bubble.setPadding(dp(10),dp(8),dp(10),dp(8));bubble.setBackground(shape(userBubble(),14));
            LinearLayout.LayoutParams bp=(LinearLayout.LayoutParams)bubble.getLayoutParams();bp.topMargin=dp(6);bubble.setLayoutParams(bp);
            boolean out=job.optString("id").equals(answered),resend=state.equals("failed")&&job.optBoolean("resend"),again=state.equals("unknown")||resend;
            // Grok said it never got it: not sent, and only a tap sends it again.
            String status=out?say(BotEvents.Waits.USAGE_TITLE):state.equals("sent")?getString(R.string.state_sent):resend?getString(R.string.outgoing_resend):state.equals("failed")?say(job.optString("notice",getString(R.string.outgoing_not_sent))):state.equals("unknown")?getString(R.string.outgoing_unconfirmed):getString(R.string.state_sending);
            if(out)usageNotice(usage,body.getChildCount(),true);
            else{TextView line=label(status,11,state.equals("failed")?0xffff7a72:SECONDARY);line.setGravity(Gravity.END);
                if(again){final String id=job.optString("id");line.setClickable(true);line.setOnClickListener(v->retryMessage(id));}}
            if(again){final String id=job.optString("id");bubble.setOnClickListener(v->retryMessage(id));}
            bubble.setContentDescription(getString(R.string.outgoing_description,text,status));
        }
        return !answered.isEmpty();
    }
    /** A watch message still shown as its own bubble: not in the chat yet, and a sent one for ten minutes at most. */
    private boolean outgoing(JSONObject job,long now){
        long created=job.optLong("created");
        return !inHistory(job.optString("text"),created)&&!(job.optString("state").equals("sent")&&now-created>10*60_000L);
    }
    /** The newest shown message that went out (or may have) before Grok's usage notice, with two minutes' grace for clocks; "" if none. */
    private String answeredBy(JSONObject usage,long now){
        String id="";long newest=Long.MIN_VALUE,at=usage.optLong("createdAt");
        for(int i=0;i<botMessages.length();i++){JSONObject job=botMessages.optJSONObject(i);if(job==null||!outgoing(job,now))continue;
            String state=job.optString("state");long created=job.optLong("created");
            if((state.equals("sent")||state.equals("unknown"))&&(at<=0||created<=at+BotEvents.Waits.CLOCK_GRACE_MS)&&created>=newest){newest=created;id=job.optString("id");}}
        return id;
    }
    /**
     * Grok's usage-limit notice for the open Bot (UsageTrays), unless the chat shows the Bot writing since: then its
     * usage is back, even if the phone hasn't dismissed the notice yet.
     */
    private JSONObject usageTray(){
        if(preview)return null;JSONObject tray=UsageTrays.ALL.latest(botsAccountBinding,selectedMetadata.optString("id",""));if(tray==null)return null;
        long at=tray.optLong("createdAt");
        if(at>0)for(int i=historyEntries.length()-1;i>=0;i--){JSONObject e=historyEntries.optJSONObject(i);if(e!=null&&"assistant".equals(e.optString("role"))&&e.optLong("atMs")>at)return null;}
        return tray;
    }
    /**
     * The out-of-usage notice in the official app's words, at this place in the chat: under a message (attached, in
     * place of its "Sent") or on its own. The reset time is your own usage, so a teammate's Bot never shows it.
     */
    private void usageNotice(JSONObject tray,int at,boolean attached){
        boolean teammate=selectedMetadata.has("viewerIsOwner")&&!selectedMetadata.optBoolean("viewerIsOwner",true);
        String detail=teammate?getString(R.string.usage_owner_out):say(BotEvents.Waits.USAGE_TEXT);
        if(!teammate){String id=tray.optString("id");long reset=UsageTrays.ALL.resetAt(id);
            if(reset<=0)askReset(id);
            else{String line=UsageTrays.resetLine(reset,System.currentTimeMillis(),java.time.ZoneId.systemDefault(),java.util.Locale.getDefault(),android.text.format.DateFormat.is24HourFormat(this));if(!line.isEmpty())detail=getString(R.string.usage_with_reset,detail,say(line));}}
        int gravity=attached?Gravity.END:Gravity.CENTER;
        TextView title=text(say(BotEvents.Waits.USAGE_TITLE),12,0xffff7a72),note=text(detail,12,SECONDARY);title.setGravity(gravity);note.setGravity(gravity);
        title.setTag("usage_notice");title.setContentDescription(say(BotEvents.Waits.USAGE_TITLE)+". "+detail);note.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,-2);if(!attached)tp.topMargin=dp(8);
        body.addView(title,at,tp);body.addView(note,at+1,new LinearLayout.LayoutParams(-1,-2));
    }
    /** Asks Grok once per notice when usage resets, off the main thread; no answer only leaves the time out. */
    private void askReset(String trayId){
        if(!UsageTrays.ALL.claimReset(trayId))return;final BotAccount asking=account;final String botId=selectedMetadata.optString("id","");
        preferencesWorker.execute(()->{long reset=0;try{reset=UsageTrays.resetMs(asking.usageStatus());}catch(Exception optional){}
            UsageTrays.ALL.reset(trayId,reset);
            if(reset>0)main.post(()->{if(visible&&screen.equals("ready")&&botId.equals(selectedMetadata.optString("id")))render();});});
    }
    private boolean inHistory(String text,long created){
        for(int i=historyEntries.length()-1;i>=0;i--){JSONObject e=historyEntries.optJSONObject(i);
            if(e!=null&&"user".equals(e.optString("role"))&&text.equals(e.optString("text").trim())&&e.optLong("atMs")>=created-120_000L)return true;}
        return false;
    }
    private void retryMessage(String id){
        if(preview||messageSending)return;messageSending=true;render();final String botId=selectedMetadata.optString("id","");
        JSONObject job=new JSONObject();for(int i=0;i<botMessages.length();i++){JSONObject j=botMessages.optJSONObject(i);if(j!=null&&id.equals(j.optString("id")))job=j;}final JSONObject retried=job;
        worker.execute(()->{JSONObject[] after={null};try{after[0]=account.retryMessage(id);}catch(Exception ignored){}main.post(()->{messageSending=false;refreshMessages(botId);watchForReply(retried.optString("text"),retried.optLong("created",System.currentTimeMillis()));
            if(after[0]!=null&&("sent".equals(after[0].optString("state"))||"unknown".equals(after[0].optString("state"))))alertReply(botId,id);});});
    }
    private void refreshMessages(String botId){
        if(preview||botId.isEmpty())return;
        worker.execute(()->{try{JSONArray mine=account.messages(botId);boolean checking=false;
            // Confirm anything uncertain from Grok's send status or the chat; this never sends.
            for(int i=0;i<mine.length();i++){JSONObject job=mine.optJSONObject(i);if(job!=null&&("unknown".equals(job.optString("state"))||"submitting".equals(job.optString("state")))){
                JSONObject now=account.confirmMessage(job.optString("id"));mine.put(i,now);checking|=account.checkingSend(now);}}
            JSONArray latest=mine;boolean again=checking;main.post(()->{if(!botId.equals(selectedMetadata.optString("id")))return;botMessages=latest;if(screen.equals("ready"))render();
                // While Grok is asked about a send, ask again in 2 s.
                main.removeCallbacks(sendCheck);if(again)main.postDelayed(sendCheck,SendStatus.POLL_MS);});
        }catch(Exception ignored){}});
    }
    private final Runnable sendCheck=()->{if(visible&&screen.equals("ready"))refreshMessages(selectedMetadata.optString("id",""));};
    /** After sending, refresh the chat with backoff until the Bot replies (about 3 minutes at most). */
    private void watchForReply(String text,long created){
        if(replyWatch!=null)main.removeCallbacks(replyWatch);replyChecks=0;replyWatchText=text;replyWatchSince=created;final String botId=selectedMetadata.optString("id","");
        replyWatch=new Runnable(){public void run(){
            if(!visible||!screen.equals("ready")||!botId.equals(selectedMetadata.optString("id"))||replyChecks>=12||replyWatchText.isEmpty())return;
            if(replyArrived()){replyWatchText="";markRead(botId,true);scrollToEnd=true;render();return;}
            replyChecks++;loadBotChat();refreshMessages(botId);
            // With live updates the chat refreshes as the reply lands; polling is only a slow safety net.
            long[] steps={3000,4000,5000,8000,10000,15000,15000,20000,25000,30000,30000,30000};main.postDelayed(this,EventStream.isOpen()?30000:steps[Math.min(replyChecks,steps.length-1)]);
        }};
        main.postDelayed(replyWatch,3000);
    }
    /** A Bot reply follows the watch's message in the chat. Order, not clocks: the reply can land before the send's own answer. */
    private boolean replyArrived(){boolean reply=false;
        for(int i=historyEntries.length()-1;i>=0;i--){JSONObject e=historyEntries.optJSONObject(i);if(e==null)continue;
            if("assistant".equals(e.optString("role")))reply=true;
            else if("user".equals(e.optString("role"))&&replyWatchText.equals(e.optString("text").trim())&&e.optLong("atMs")>=replyWatchSince-120_000L)return reply;}
        return false;}
    /** A live refresh showed the reply: end the watch now instead of at its next poll. */
    private void checkReply(){
        if(replyWatch==null||replyWatchText.isEmpty()||!screen.equals("ready")||!replyArrived())return;
        main.removeCallbacks(replyWatch);replyWatchText="";markRead(selectedMetadata.optString("id",""),true);scrollToEnd=true;render();
    }
    /** After a send: the watch buzzes when the reply lands if you've left its chat by then. Asks once for notifications. */
    private void alertReply(String botId,String messageId){
        if(preview||botId.isEmpty()||messageId.isEmpty()||!ReplyAlertService.enabled(this))return;
        if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            if(notificationsAsked)return;notificationsAsked=true;alertBot=botId;alertName=botName;alertMessage=messageId;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFICATIONS);return;}
        ReplyAlertService.watch(this,botsAccountBinding,botId,botName,messageId);
    }
    /** Live roster and chat events while the app is open. They only update what's shown; reads stay the source. */
    private final EventStream.Listener live=new EventStream.Listener(){
        public void bot(String identity,JSONObject row){if(liveCurrent(identity))liveBot(row);}
        // Your message or the Bot's reply; tool steps and other entries don't change the chat.
        public void entry(String identity,String botId,JSONObject entry){if(liveCurrent(identity)&&(entry.optBoolean("reply")||entry.optBoolean("user")||entry.has("approval")||entry.has("call")||entry.has("question")||entry.has("widget")||entry.has("phoneTool")))liveEntry(botId);}
        public void connected(String identity,boolean again){
            // Events from the gap are gone: read once the usual way.
            if(!again||!liveCurrent(identity))return;if(screen.equals("ready"))liveEntry(selectedMetadata.optString("id",""));else if(screen.equals("bots"))refreshBotsAfterGap();}
        // Grok's usage-limit notice came or went: the open chat shows or drops it.
        public void usage(String identity,JSONObject pushed){
            if(liveCurrent(identity)&&screen.equals("ready")&&(pushed==null||pushed.optString("agentId").equals(selectedMetadata.optString("id"))))render();}
    };
    /**
     * A stream gap on the Bot list. The stream reconnects on every new network, as a watch moves between Wi-Fi and
     * its phone, and each reconnect used to download the whole roster. One loaded under a minute ago is read again when that minute
     * is up instead, so what the gap missed shows within a minute and a run of reconnects costs one download.
     */
    private void refreshBotsAfterGap(){
        main.removeCallbacks(gapRefresh);long age=System.currentTimeMillis()-botsFetchedAtMs;
        if(botsCached&&botsFetchedAtMs>0&&age>=0&&age<BOT_REFRESH_INTERVAL_MS)main.postDelayed(gapRefresh,BOT_REFRESH_INTERVAL_MS-age);
        else refreshBots(true);
    }
    private final Runnable gapRefresh=()->{if(visible&&!preview&&screen.equals("bots"))refreshBots(true);};
    private boolean liveCurrent(String identity){return visible&&!preview&&!identity.isEmpty()&&identity.equals(botsAccountBinding)&&!VoiceService.snapshot().active&&!isCall();}
    private static final String[] LIVE_KEYS={"name","title","avatarShape","avatarColor","hasUnread","unreadCount","isRunning","isRunningTurn","isComposingMessage","lastMessagePreview","lastActivityAt","lastViewedAt","awaiting"};
    private static final class BotRowHolder {
        final LinearLayout row;final View dot;final TextView nameLabel,sub;View badge;final boolean selected;
        final String name,shape,color;
        BotRowHolder(LinearLayout row,View dot,TextView nameLabel,TextView sub,View badge,boolean selected,String name,String shape,String color){
            this.row=row;this.dot=dot;this.nameLabel=nameLabel;this.sub=sub;this.badge=badge;this.selected=selected;this.name=name;this.shape=shape;this.color=color;
        }
    }
    private static final class PrimaryHeroHolder {
        final String id,name,shape,color;final BotAvatarView face;final TextView sub;
        PrimaryHeroHolder(String id,String name,String shape,String color,BotAvatarView face,TextView sub){
            this.id=id;this.name=name;this.shape=shape;this.color=color;this.face=face;this.sub=sub;
        }
    }
    private boolean updateBotInPlace(String id,JSONObject merged){
        if(primaryHero!=null&&id.equals(primaryHero.id)){
            if(!primaryHero.name.equals(merged.optString("name",""))||!primaryHero.shape.equals(merged.optString("avatarShape",""))||!primaryHero.color.equals(merged.optString("avatarColor","")))return false;
            boolean awaiting=merged.optBoolean("awaiting");
            String plainPreview=MessageText.plain(merged.optString("lastMessagePreview",awaiting?"":getString(R.string.bot_ready_to_talk)));
            primaryHero.sub.setTag(awaiting?"bot_status":"bot_excerpt");
            primaryHero.sub.setText(awaiting?needsYou(plainPreview):plainPreview);
            primaryHero.face.setContentDescription(getString(awaiting?R.string.bot_primary_needs_you_description:R.string.bot_primary_description,primaryHero.name));
            return true;
        }
        BotRowHolder h=botRows.get(id);
        if(h==null)return false;
        if(!h.name.equals(merged.optString("name",""))||!h.shape.equals(merged.optString("avatarShape",""))||!h.color.equals(merged.optString("avatarColor","")))return false;
        boolean working=working(merged),awaiting=merged.optBoolean("awaiting");
        int unread=Math.max(0,merged.optInt("unreadCount",0));boolean hasUnread=unread>0||merged.optBoolean("hasUnread");
        h.dot.setVisibility(working?View.VISIBLE:View.GONE);
        h.nameLabel.setTypeface(font(hasUnread?700:500));
        String previewText=merged.optString("lastMessagePreview",""),role=merged.optString("title","");
        String plainPreview=previewText.isEmpty()?"":MessageText.plain(previewText);
        String second=working?getString(R.string.bot_working):!plainPreview.isEmpty()?plainPreview:role;
        h.sub.setTextColor(working&&!awaiting?GREEN:SECONDARY);
        h.sub.setTag(awaiting||working?"bot_status":"bot_excerpt");
        h.sub.setText(awaiting?needsYou(plainPreview):second);
        h.sub.setVisibility(awaiting||!second.isEmpty()?View.VISIBLE:View.GONE);
        if(h.badge!=null){h.row.removeView(h.badge);h.badge=null;}
        if(hasUnread){
            View badge=unreadBadge(unread);
            LinearLayout.LayoutParams ub=new LinearLayout.LayoutParams(unread>0?-2:dp(8),dp(unread>0?18:8));ub.setMarginStart(dp(4));
            int insertAt=h.selected?h.row.getChildCount()-1:h.row.getChildCount();
            h.row.addView(badge,insertAt,ub);h.badge=badge;
        }
        h.row.setContentDescription(h.name+spokenState(awaiting,working,unread,hasUnread));
        return true;
    }
    private void liveBot(JSONObject row){
        String id=row.optString("id");boolean found=false,changed=false;JSONObject updated=null;
        try{for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);if(b==null||!id.equals(b.optString("id")))continue;found=true;changed|=merge(b,row);updated=b;}
            if(id.equals(selectedMetadata.optString("id")))merge(selectedMetadata,row);}catch(Exception ignored){}
        // A Bot this watch hasn't listed yet: read the roster the usual way.
        if(!found){if(screen.equals("bots"))refreshBots(false);return;}
        // Its chat is on screen, so what it just wrote has been seen. Unread follow-up threads alone aren't in that chat:
        // with a count, only the chat's own unread messages count.
        long now=android.os.SystemClock.elapsedRealtime(),count=row.optLong("unreadCount",-1);
        if(id.equals(openChat)&&(count>0||count<0&&row.optBoolean("hasUnread"))&&now-liveReadAt>2000){liveReadAt=now;markRead(id,true);}
        if(changed&&screen.equals("bots")&&(updated==null||!updateBotInPlace(id,updated))){main.removeCallbacks(liveRender);main.postDelayed(liveRender,300);}
    }
    /** Copies a live row's fields; returns whether a Bot row would look different. */
    private boolean merge(JSONObject into,JSONObject row)throws Exception {
        String before=rowLook(into);
        for(String key:LIVE_KEYS){Object value=row.opt(key);if(value==null)into.remove(key);else into.put(key,value);}
        return !before.equals(rowLook(into));
    }
    private String rowLook(JSONObject b){return b.optString("name")+"|"+b.optString("title")+"|"+b.optString("avatarShape")+"|"+b.optString("avatarColor")+"|"+b.optLong("unreadCount")+"|"+b.optBoolean("hasUnread")+"|"+working(b)+"|"+b.optBoolean("awaiting")+"|"+b.optString("lastMessagePreview");}
    private final Runnable liveRender=()->{if(visible&&screen.equals("bots"))renderBotListPreservingScroll();};
    /** A new entry in the open chat: refresh it once the current read (if any) finishes. */
    private void liveEntry(String botId){
        if(!screen.equals("ready")||botId.isEmpty()||!botId.equals(selectedMetadata.optString("id")))return;
        main.removeCallbacks(liveChat);main.postDelayed(liveChat,250);
    }
    private final Runnable liveChat=new Runnable(){public void run(){
        if(!visible||!screen.equals("ready"))return;if(historyLoading){main.postDelayed(this,500);return;}loadBotChat();}};
    /**
     * A Bot's request for your OK, as a compact card in the chat: its question, one line, and two big answers when the
     * watch can give them (never "always": that writes a standing rule). Settled requests show how they ended.
     */
    private void approvalCard(JSONObject approval){
        if(approval==null)return;String entryId=approval.optString("entryId");
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(10),dp(8),dp(10),dp(10));card.setBackground(shape(CARD,14));card.setTag("approval");
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=dp(6);body.addView(card,cp);
        LinearLayout outer=body;body=card;
        try{
            String question=say(Approvals.headline(approval,botName)),line=say(approval.optString("line"));
            TextView head=label(question,13,WHITE);head.setTypeface(font(600));head.setGravity(Gravity.START);
            if(!line.isEmpty()){gap(3);TextView detail=label(line,12,SECONDARY);detail.setGravity(Gravity.START);detail.setMaxLines(4);detail.setEllipsize(android.text.TextUtils.TruncateAt.END);}
            String[] choices=Approvals.choices(approval);boolean pending="pending".equals(approval.optString("status"));
            // The watch answers only for your own Bots (FEATURES-SPEC §2.4); a teammate's goes through the phone.
            boolean teammate=selectedMetadata.has("viewerIsOwner")&&!selectedMetadata.optBoolean("viewerIsOwner",true);
            String error=approvalErrors.containsKey(entryId)?approvalErrors.get(entryId):"",status;
            if(!pending)status=say(Approvals.settled(approval));
            else if(approvalsSent.contains(entryId))status=getString(R.string.state_sent);
            else if(choices==null||teammate||approvalsElsewhere.contains(entryId))status=say(Approvals.elsewhere(approval));
            else{status="";boolean sending=approvalsSending.contains(entryId);String allow=say(choices[0]),deny=say(choices[1]);
                Button yes=action(sending?getString(R.string.state_sending):allow,()->answerApproval(approval,true));yes.setTextColor(Look.onPrimary);yes.setBackground(shape(Look.primary,26));yes.setEnabled(!sending&&!preview);
                yes.setContentDescription(allow+": "+question);
                Button no=action(deny,()->answerApproval(approval,false));no.setEnabled(!sending&&!preview);no.setContentDescription(deny+": "+question);}
            if(!status.isEmpty()){gap(4);TextView done=label(status,11,SECONDARY);done.setGravity(Gravity.START);}
            if(pending&&!error.isEmpty()){gap(4);TextView problem=label(say(error),11,0xffff7a72);problem.setGravity(Gravity.START);}
        }finally{body=outer;}
    }
    /** Sends one answer, off the main thread, then reads the chat again. Never retried on its own. */
    private void answerApproval(JSONObject approval,boolean approved){
        final String entryId=approval.optString("entryId"),botId=selectedMetadata.optString("id","");
        if(preview||botId.isEmpty()||approvalsSending.contains(entryId)||approvalsSent.contains(entryId))return;
        approvalsSending.add(entryId);approvalErrors.remove(entryId);render();final BotAccount answering=account;
        worker.execute(()->{String problem="";boolean elsewhere=false;
            try{answering.resolveApproval(botId,approval,approved);}
            catch(Exception failed){problem=failed instanceof GrokCore.Failure&&failed.getMessage()!=null?failed.getMessage():"Couldn't answer. Open on phone.";
                elsewhere=failed instanceof GrokCore.Failure&&Approvals.ELSEWHERE.equals(((GrokCore.Failure)failed).code);}
            final String said=problem;final boolean phone=elsewhere;
            main.post(()->{approvalsSending.remove(entryId);if(!botId.equals(selectedMetadata.optString("id")))return;
                if(said.isEmpty()){approvalsSent.add(entryId);root.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);}
                else{approvalErrors.put(entryId,said);if(phone)approvalsElsewhere.add(entryId);}
                if(screen.equals("ready")){render();liveEntry(botId);}});
        });
    }
    /**
     * A phone call the Bot places, as a compact card: who it calls (name, else the number as Grok formats it), the
     * status line or a live timer, and while it lasts End call and, when Grok offers it, Take over. Ended calls are
     * one line. Only your own Bots' calls can be changed, as in the official app.
     */
    private void phoneCallCard(JSONObject call){
        if(call==null)return;String callId=call.optString("callId");
        // Grok's copy of the call moved on since the watch asked: that request is done.
        String[] asked=callsAsked.get(callId);if(asked!=null&&!asked[1].equals(PhoneCalls.state(call))){callsAsked.remove(callId);asked=null;}
        String pending=asked==null?"":asked[0];
        boolean own=!(selectedMetadata.has("viewerIsOwner")&&!selectedMetadata.optBoolean("viewerIsOwner",true)),ended=PhoneCalls.ended(call);
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(10),dp(8),dp(10),dp(ended?8:10));card.setBackground(shape(CARD,14));card.setTag("phone_call");
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=dp(6);body.addView(card,cp);
        LinearLayout outer=body;body=card;
        try{
            String who=say(PhoneCalls.headline(call,botName)),line=say(PhoneCalls.status(call,pending));
            TextView head=label(who,13,WHITE);head.setTypeface(font(600));head.setGravity(Gravity.START);gap(3);
            TextView status=label(line==null?PhoneCalls.timer(call,System.currentTimeMillis()):line,12,SECONDARY);status.setGravity(Gravity.START);
            if(line==null){callTimers.put(status,call.optLong("connectedAtMs"));tick();}
            if(ended||!pending.isEmpty())return;
            boolean sending=callsSending.contains(callId);
            if(PhoneCalls.canTakeOver(call,own)){Button take=action(getString(R.string.phone_call_take_over),()->controlCall(call,true));take.setTextColor(Look.onPrimary);take.setBackground(shape(Look.primary,26));take.setEnabled(!sending&&!preview);
                take.setContentDescription(getString(R.string.phone_call_take_over_description,call.optString("label")));}
            // Ending a call can't be undone, and a wrist brushes buttons: the first tap asks for a second (FEATURES-SPEC §3.5).
            if(PhoneCalls.canEnd(call,own)){boolean armed=callId.equals(callArmed);
                Button end=action(getString(armed?R.string.phone_call_end_confirm:R.string.phone_call_end),()->endCall(call));end.setTextColor(RED);end.setEnabled(!sending&&!preview);}
            String error=callErrors.containsKey(callId)?callErrors.get(callId):"";
            if(!error.isEmpty()){gap(4);TextView problem=label(say(error),11,0xffff7a72);problem.setGravity(Gravity.START);}
        }finally{body=outer;}
    }
    private void endCall(JSONObject call){
        final String callId=call.optString("callId");
        if(callId.equals(callArmed)){controlCall(call,false);return;}
        callArmed=callId;render();
        main.postDelayed(()->{if(callId.equals(callArmed)){callArmed="";if(visible&&screen.equals("ready"))render();}},4000);
    }
    /** End call or Take over, once, off the main thread; the card says "Ending call…" or "Connecting you…" until Grok's copy changes. */
    private void controlCall(JSONObject call,boolean takeOver){
        final String callId=call.optString("callId"),botId=selectedMetadata.optString("id",""),before=PhoneCalls.state(call);
        callArmed="";if(preview||botId.isEmpty()||callsSending.contains(callId))return;
        callsSending.add(callId);callErrors.remove(callId);render();final BotAccount asking=account;
        worker.execute(()->{String problem="";
            try{asking.controlCall(botId,call,takeOver);}
            catch(Exception failed){problem=failed instanceof GrokCore.Failure&&failed.getMessage()!=null?failed.getMessage():PhoneCalls.failed(takeOver);}
            final String said=problem;
            main.post(()->{callsSending.remove(callId);if(!botId.equals(selectedMetadata.optString("id")))return;
                if(said.isEmpty()){callsAsked.put(callId,new String[]{takeOver?"transfer":"hangup",before});root.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);}
                else callErrors.put(callId,said);
                if(!screen.equals("ready"))return;render();liveEntry(botId);
                // A server-run Bot's call reaches the watch only on a read: look again shortly.
                main.postDelayed(()->liveEntry(botId),4000);});
        });
    }
    /**
     * A question someone on the Bot's phone call asks (CallQuestions), as a compact card: who asks, the question, a live
     * "Respond in m:ss", and for your own Bots Send (the usual message input) and Skip. Held back until Grok reveals it;
     * a settled one is a line in the official words, with your answer when it went.
     */
    private void questionCard(JSONObject question){
        if(question==null)return;long now=System.currentTimeMillis();
        if(CallQuestions.heldBack(question,now)){main.postDelayed(questionReveal,Math.min(question.optLong("revealAtMs")-now+50,600_000L));return;}
        String entryId=question.optString("entryId"),prompt=question.optString("prompt"),server=CallQuestions.state(question,now),local=questionsAnswered.get(entryId);
        // Answered here and Grok hasn't said so yet: that answer stands, even past the deadline. Grok's own word wins.
        boolean here=local!=null&&(server.equals("open")||server.equals("timed_out"));
        String state=here?(local.isEmpty()?"skipped":"sent"):server;boolean open=state.equals("open");
        boolean own=!(selectedMetadata.has("viewerIsOwner")&&!selectedMetadata.optBoolean("viewerIsOwner",true));
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(10),dp(8),dp(10),dp(open?10:8));card.setBackground(shape(CARD,14));card.setTag("call_question");
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=dp(6);body.addView(card,cp);
        LinearLayout outer=body;body=card;
        try{
            TextView source=label(open?say(CallQuestions.asking(question)):getString(R.string.question_phone_call),11,SECONDARY);source.setGravity(Gravity.START);
            if(!open){
                TextView done=label((here&&state.equals("sent")?getString(R.string.state_sent):say(CallQuestions.settled(state)))+(prompt.isEmpty()?"":" · "+prompt),12,SECONDARY);done.setGravity(Gravity.START);done.setMaxLines(3);done.setEllipsize(android.text.TextUtils.TruncateAt.END);
                String said=question.optString("answer");if(said.isEmpty()&&local!=null)said=local;
                if(state.equals("sent")&&!said.isEmpty()){gap(4);TextView yours=label(getString(R.string.question_your_answer),11,SECONDARY);yours.setGravity(Gravity.START);
                    TextView answer=label(said,13,WHITE);answer.setGravity(Gravity.START);answer.setMaxLines(4);answer.setEllipsize(android.text.TextUtils.TruncateAt.END);}
                return;
            }
            gap(3);TextView head=label(prompt.isEmpty()?getString(R.string.question_answer_needed):prompt,13,WHITE);head.setTypeface(font(600));head.setGravity(Gravity.START);head.setMaxLines(5);head.setEllipsize(android.text.TextUtils.TruncateAt.END);
            long deadline=question.optLong("deadlineAtMs");
            if(deadline>0){gap(3);TextView left=label(say(CallQuestions.remaining(deadline,now)),12,ORANGE);left.setGravity(Gravity.START);questionTimers.put(left,deadline);tick();}
            if(!own){gap(4);TextView elsewhere=label(getString(R.string.question_answer_on_phone),11,SECONDARY);elsewhere.setGravity(Gravity.START);}
            else{boolean sending=questionsSending.contains(entryId);
                Button send=action(getString(sending?R.string.state_sending:R.string.action_send),()->writeAnswer(question));send.setTextColor(Look.onPrimary);send.setBackground(shape(Look.primary,26));send.setEnabled(!sending&&!preview);send.setContentDescription(getString(R.string.question_answer_description,prompt));
                Button skip=action(getString(R.string.question_skip),()->answerQuestion(question,null));skip.setEnabled(!sending&&!preview);skip.setContentDescription(getString(R.string.question_skip_description,prompt));}
            String error=questionErrors.containsKey(entryId)?questionErrors.get(entryId):"";
            if(!error.isEmpty()){gap(4);TextView problem=label(say(error),11,0xffff7a72);problem.setGravity(Gravity.START);}
        }finally{body=outer;}
    }
    /** The question's own hint as Grok sent it, else "Type what {bot} should say" in the watch's language. */
    private String questionHint(JSONObject question){String hint=CallQuestions.placeholder(question,botName);return question.optString("placeholder").isEmpty()?say(hint):hint;}
    /** Send: the usual message input (dictate, type or draw) with the question's hint and its suggested answer one tap away, then review. */
    private void writeAnswer(JSONObject question){
        if(preview||messageSending)return;answering=question;questionErrors.remove(question.optString("entryId"));String prefill=question.optString("prefill");
        try{
            android.content.Intent input=androidx.wear.input.RemoteInputIntentHelper.createActionRemoteInputIntent();
            android.app.RemoteInput.Builder field=new android.app.RemoteInput.Builder("message").setLabel(questionHint(question));
            if(!prefill.isEmpty())field.setChoices(new CharSequence[]{prefill});
            androidx.wear.input.RemoteInputIntentHelper.putRemoteInputsExtra(input,java.util.Collections.singletonList(field.build()));
            startActivityForResult(input,MESSAGE_INPUT);
        }catch(RuntimeException unavailable){draftMessage="";editDraft=prefill;screen="compose_edit";render();}
    }
    /** The reviewed answer, if the question is still open; past the deadline the card already says so. */
    private void sendAnswer(){
        JSONObject question=answering;if(question==null||messageSending)return;
        if(!"open".equals(CallQuestions.state(question,System.currentTimeMillis()))){answering=null;draftMessage="";screen="ready";render();return;}
        answerQuestion(question,draftMessage);
    }
    /** Send (answer) or Skip (null), once, off the main thread, then reads the chat again. Never retried on its own. */
    private void answerQuestion(JSONObject question,String answer){
        final String entryId=question.optString("entryId"),botId=selectedMetadata.optString("id","");
        if(preview||botId.isEmpty()||questionsSending.contains(entryId)||questionsAnswered.containsKey(entryId))return;
        final boolean reviewing=answer!=null;questionsSending.add(entryId);questionErrors.remove(entryId);if(reviewing){messageSending=true;safeError="";}render();final BotAccount asking=account;
        worker.execute(()->{String problem="";
            try{asking.answerQuestion(botId,question,answer);}
            catch(Exception failed){problem=failed instanceof GrokCore.Failure&&failed.getMessage()!=null?failed.getMessage():CallQuestions.FAILED;}
            final String said=problem;
            main.post(()->{questionsSending.remove(entryId);if(reviewing)messageSending=false;if(!botId.equals(selectedMetadata.optString("id")))return;
                if(said.isEmpty()){questionsAnswered.put(entryId,reviewing?answer.trim():"");root.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);
                    if(reviewing){answering=null;draftMessage="";screen="ready";}}
                else{questionErrors.put(entryId,said);if(reviewing)safeError=said;}
                if(!screen.equals("ready")&&!screen.equals("compose_review"))return;render();if(!screen.equals("ready"))return;liveEntry(botId);
                // A server-run Bot's question reaches the watch only on a read: look again shortly.
                main.postDelayed(()->liveEntry(botId),4000);});
        });
    }
    /**
     * A Bot's question with option buttons (Widgets), as a compact card: the question with ✕ to dismiss it, then a button
     * per option (red when Grok marks it danger), or toggles and Done when several apply. An answer shows at once and, as
     * in the official app, goes back to the buttons if Grok refuses it. Answered, it's the question and your answer.
     */
    private void widgetCard(JSONObject row,boolean stale){
        JSONObject widget=row.optJSONObject("widget");if(widget==null)return;
        String entryId=widget.optString("entryId"),prompt=widget.optString("prompt"),mine=widgetsAnswered.get(entryId),state=Widgets.state(widget,stale);
        if(state.equals("open")&&mine!=null)state="answered";else if(state.equals("open")&&widgetsDismissed.contains(entryId))state="dismissed";
        // Answered with the answer as your own chat message: the question is the Bot's bubble, as in the official chat.
        if(state.equals("echoed")){chatBubble(row);return;}
        if(prompt.isEmpty())prompt=getString(R.string.question_title);
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(10),dp(8),dp(10),dp(state.equals("open")?10:8));card.setBackground(shape(CARD,14));card.setTag("widget");
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=dp(6);body.addView(card,cp);
        LinearLayout outer=body;body=card;
        try{
            boolean sending=widgetsSending.contains(entryId);
            if(!state.equals("open")){
                TextView asked=label(prompt,12,SECONDARY);asked.setGravity(Gravity.START);asked.setMaxLines(3);asked.setEllipsize(android.text.TextUtils.TruncateAt.END);
                if(state.equals("answered")){TextView answer=label(Widgets.answerText(widget,widget.has("answer")?widget.optString("answer"):mine),13,WHITE);answer.setGravity(Gravity.START);answer.setMaxLines(4);answer.setEllipsize(android.text.TextUtils.TruncateAt.END);}
                else{TextView gone=label(getString(R.string.question_dismissed),11,SECONDARY);gone.setGravity(Gravity.START);}
                if(sending){TextView wait=label(getString(R.string.state_sending),11,SECONDARY);wait.setGravity(Gravity.START);}
                return;
            }
            boolean own=!(selectedMetadata.has("viewerIsOwner")&&!selectedMetadata.optBoolean("viewerIsOwner",true)),answerable=own&&Widgets.answerable(widget);
            LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.TOP);
            TextView head=text(prompt,13,WHITE);head.setTypeface(font(600));head.setGravity(Gravity.START);head.setMaxLines(6);head.setEllipsize(android.text.TextUtils.TruncateAt.END);
            top.addView(head,new LinearLayout.LayoutParams(0,-2,1));
            if(own){Button close=button("✕",()->answerWidget(widget,null));close.setContentDescription(getString(R.string.question_dismiss_description));close.setTextColor(SECONDARY);close.setBackground(shape(Color.TRANSPARENT,0));
                close.setPadding(0,0,0,0);close.setEnabled(!sending&&!preview);top.addView(close,new LinearLayout.LayoutParams(dp(32),dp(32)));}
            body.addView(top,new LinearLayout.LayoutParams(-1,-2));
            String help=widget.optString("helpText");if(!help.isEmpty()){gap(2);TextView helping=label(help,11,SECONDARY);helping.setGravity(Gravity.START);helping.setMaxLines(3);helping.setEllipsize(android.text.TextUtils.TruncateAt.END);}
            if(!answerable){if(!widget.optBoolean("allowCustom")||!own||widget.optBoolean("special")){gap(4);TextView elsewhere=label(getString(R.string.question_answer_on_phone),11,SECONDARY);elsewhere.setGravity(Gravity.START);}}
            else{boolean multi=widget.optBoolean("multiSelect");java.util.Set<Integer> picks=widgetPicks.containsKey(entryId)?widgetPicks.get(entryId):new java.util.HashSet<>();
                if(multi){gap(2);TextView all=label(getString(R.string.question_choose_all),11,SECONDARY);all.setGravity(Gravity.START);}
                JSONArray options=widget.optJSONArray("options");
                for(int i=0;i<options.length();i++){JSONObject option=options.optJSONObject(i);final int index=i;boolean picked=multi&&picks.contains(i);String label=option.optString("label"),caption=option.optString("description");
                    Button choice=action((picked?"✓ ":"")+label,()->{if(multi)togglePick(entryId,index);else answerWidget(widget,option.optString("value"));});
                    // A long label wraps rather than being cut.
                    LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)choice.getLayoutParams();lp.height=-2;choice.setLayoutParams(lp);choice.setMinHeight(dp(44));choice.setMinimumHeight(dp(44));choice.setPadding(dp(12),dp(8),dp(12),dp(8));
                    if(picked){choice.setBackground(shape(Look.primary,26));choice.setTextColor(Look.onPrimary);}else if(option.optBoolean("danger"))choice.setTextColor(RED);
                    choice.setEnabled(!sending&&!preview);choice.setContentDescription(label+(caption.isEmpty()?"":", "+caption)+(multi?", "+getString(picked?R.string.bot_spoken_selected:R.string.bot_spoken_not_selected):""));
                    if(!caption.isEmpty()){gap(2);TextView under=label(caption,11,SECONDARY);under.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
                }
                if(multi){Button done=action(getString(sending?R.string.state_sending:R.string.action_done),()->answerWidget(widget,Widgets.joinPicked(widget,picks)));done.setTextColor(Look.onPrimary);done.setBackground(shape(Look.primary,26));done.setEnabled(!picks.isEmpty()&&!sending&&!preview);}
            }
            if(widget.optBoolean("allowCustom")){gap(4);TextView custom=label(getString(R.string.question_answer_in_chat),11,SECONDARY);custom.setGravity(Gravity.START);}
            String error=widgetErrors.containsKey(entryId)?widgetErrors.get(entryId):"";
            if(!error.isEmpty()){gap(4);TextView problem=label(say(error),11,0xffff7a72);problem.setGravity(Gravity.START);}
        }finally{body=outer;}
    }
    private void togglePick(String entryId,int index){
        java.util.Set<Integer> picks=widgetPicks.computeIfAbsent(entryId,k->new java.util.HashSet<>());if(!picks.remove(index))picks.add(index);render();
    }
    /** One answer (or ✕, value null), off the main thread: shown at once, and back to the buttons if Grok refuses it. Never retried on its own. */
    private void answerWidget(JSONObject widget,String value){
        final String entryId=widget.optString("entryId"),botId=selectedMetadata.optString("id","");
        if(preview||botId.isEmpty()||widgetsSending.contains(entryId)||value!=null&&value.isEmpty())return;
        widgetsSending.add(entryId);widgetErrors.remove(entryId);if(value==null)widgetsDismissed.add(entryId);else widgetsAnswered.put(entryId,value);render();final BotAccount asking=account;
        worker.execute(()->{String problem="";
            try{asking.answerWidget(botId,widget,value);}
            catch(Exception failed){problem=failed instanceof GrokCore.Failure&&failed.getMessage()!=null?failed.getMessage():Widgets.FAILED;}
            final String said=problem;
            main.post(()->{widgetsSending.remove(entryId);
                if(said.isEmpty()){widgetPicks.remove(entryId);root.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);}
                else{widgetsAnswered.remove(entryId);widgetsDismissed.remove(entryId);widgetErrors.put(entryId,said);
                    // Grok's words show for a moment; the card is then as it was.
                    main.postDelayed(()->{if(said.equals(widgetErrors.get(entryId))){widgetErrors.remove(entryId);if(visible&&screen.equals("ready"))render();}},6000);}
                if(!botId.equals(selectedMetadata.optString("id"))||!screen.equals("ready"))return;render();liveEntry(botId);
                // A server-run Bot's answer reaches the watch only on a read: look again shortly.
                main.postDelayed(()->liveEntry(botId),4000);});
        });
    }
    /** The Bot asks to run one of its tools on your phone (Widgets.phoneTool): only the phone can answer, so the card says so. */
    private void phoneToolCard(){
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(10),dp(8),dp(10),dp(8));card.setBackground(shape(CARD,14));card.setTag("phone_tool");
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=dp(6);body.addView(card,cp);
        LinearLayout outer=body;body=card;
        try{TextView head=label(getString(R.string.phone_tool_title,botName),13,WHITE);head.setTypeface(font(600));head.setGravity(Gravity.START);
            gap(3);TextView where=label(getString(R.string.question_answer_on_phone),11,SECONDARY);where.setGravity(Gravity.START);}
        finally{body=outer;}
    }
    /** Marks the Bot's chat read on open (and when a reply arrives), as the official apps do. */
    private void markRead(String botId,boolean force){
        if(preview||botId.isEmpty())return;
        boolean unread=selectedMetadata.optBoolean("hasUnread")||selectedMetadata.optInt("unreadCount",0)>0;
        if(!force&&(!unread||botId.equals(markedReadId)))return;markedReadId=botId;
        try{selectedMetadata.put("hasUnread",false).put("unreadCount",0);for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);if(b!=null&&botId.equals(b.optString("id")))b.put("hasUnread",false).put("unreadCount",0);}}catch(Exception ignored){}
        preferencesWorker.execute(()->{try{account.markRead(botId);}catch(Exception optional){}});
    }
    /** Full-screen reading view for one chat message. */
    private void reader(){
        JSONObject entry=readerEntry==null?new JSONObject():readerEntry;String who=entry.optString("role").equals("user")?getString(R.string.speaker_you):botName;
        body.setPadding(dp(side*.11f),dp(18),dp(side*.11f),dp(side*.22f));
        TextView from=label(who+historyTime(entry),12,SECONDARY);oneLine(from,true);gap(6);
        String raw=entry.optString("text",getString(R.string.message_unavailable));
        MessageText.Styled styled=MessageText.styled(raw);
        TextView message=label("",16,WHITE);message.setText(rich(styled));message.setGravity(Gravity.START);message.setLineSpacing(0,1.12f);
        message.setContentDescription(who+": "+styled.text);
    }
    private void closeReader(){
        final String back=readerReturnScreen;readerReturnScreen="ready";
        screen=back;render();final ScrollView restored=currentScroll;final int y=readerReturnY;
        restored.post(()->{if(currentScroll==restored&&screen.equals(back))restored.scrollTo(0,y);});
    }
    private int userBubble(){return Look.primaryContainer;}
    private String duration(long ms){long sec=Math.max(0,ms)/1000;if(sec==shownDurationSec)return shownDurationText;shownDurationSec=sec;shownDurationText=(sec/60)+":"+(sec%60<10?"0":"")+(sec%60);return shownDurationText;}
    private void loadBotChat(){if(preview){previewHistory("history");render();return;}if(historyLoading||VoiceService.snapshot().active)return;historyAgent=selectedMetadata.optString("id");historyAccount=botsAccountBinding;loadHistory(false);
        String id=selectedMetadata.optString("id","");if(replyChecks==0)refreshMessages(id);markRead(id,false);}
    private boolean isCall(){return CALL_SCREENS.contains(screen);}
    private void call(){
        shownCaption=null;shownMuteColor=0;shownMuteState="";shownStatusSize=0;callLabel=null;shownCallAccent=accent();
        // The full-screen face has no room for live captions, so text-only calls keep the captioned layout.
        bigFaceCall=wantBigFace();
        if(bigFaceCall){faceCall();return;}
        FrameLayout.LayoutParams sp=(FrameLayout.LayoutParams)currentScroll.getLayoutParams();sp.topMargin=0;sp.bottomMargin=dp(62);currentScroll.setLayoutParams(sp);body.setPadding(0,0,0,dp(24));
        callStage=new FrameLayout(this);body.addView(callStage,new LinearLayout.LayoutParams(-1,dp(side-62)));callCompact=!caption.isEmpty();
        orb=newAvatar(botName,selectedMetadata);avatars.add(orb);orb.state(CallFace.orb(screen,preview?"":VoiceService.snapshot().state,preview),shownCallAccent,0);orb.running(visible);orb.setOnClickListener(v->{if(preview){screen="listening";caption="";updateCallText();}else VoiceService.interrupt(this);});
        int faceSize=callCompact?44:64;FrameLayout.LayoutParams fp=new FrameLayout.LayoutParams(dp(faceSize),dp(faceSize),Gravity.TOP|Gravity.CENTER_HORIZONTAL);fp.topMargin=dp(side*(callCompact?.25f:.34f)-faceSize/2f);callStage.addView(orb,fp);
        callBot=text(botName,getResources().getConfiguration().fontScale>1.2f?12:15,WHITE);callBot.setTypeface(font(600));oneLine(callBot,true);callBot.setContentDescription(getString(R.string.ready_current_bot,botName));placeCall(callBot,callCompact?.385f:.535f,22);
        LinearLayout status=new LinearLayout(this);status.setGravity(Gravity.CENTER);waveform=new WaveformView(this);waveform.setColor(shownCallAccent);waveform.running(visible);status.addView(waveform,new LinearLayout.LayoutParams(dp(36),dp(18)));callStatus=text("",13,SECONDARY);oneLine(callStatus,true);LinearLayout.LayoutParams statusText=new LinearLayout.LayoutParams(-2,-2);statusText.setMarginStart(dp(10));status.addView(callStatus,statusText);placeCall(status,callCompact?.47f:.615f,22);
        callCaption=text(caption,getResources().getConfiguration().fontScale>1.2f?12:14,WHITE);callCaption.setMaxLines(side<200||getResources().getConfiguration().fontScale>1.2f?1:2);callCaption.setEllipsize(android.text.TextUtils.TruncateAt.END);callCaption.setOnClickListener(v->showCaption());placeCall(callCaption,.56f,side<200?24:40);FrameLayout.LayoutParams captionPosition=(FrameLayout.LayoutParams)callCaption.getLayoutParams();captionPosition.topMargin+=dp(7);callCaption.setLayoutParams(captionPosition);callHint=null;
        // Material 3 call controls: a round mic toggle and a wider red End pill, as Wear OS's call screens pair them.
        LinearLayout controls=new LinearLayout(this);controls.setGravity(Gravity.CENTER);FrameLayout.LayoutParams cp=new FrameLayout.LayoutParams(dp(136),dp(52),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);cp.bottomMargin=dp(side*.04f);root.addView(controls,cp);
        boolean muted=preview?previewMuted:VoiceService.snapshot().muted;callMute=button(getString(muted?R.string.call_unmute:R.string.call_mute),()->toggleMute());callMute.setText("");callMute.setPadding(0,0,0,0);callMute.setForeground(micIcon(muted,false));callMute.setForegroundGravity(Gravity.CENTER);callMute.setBackground(shape(GLASS,26));controls.addView(callMute,new LinearLayout.LayoutParams(dp(52),dp(52)));
        Button end=button(getString(R.string.call_hang_up),()->endCall());end.setText("");end.setPadding(0,0,0,0);android.graphics.drawable.Drawable hang=getDrawable(R.drawable.ic_m_call_end).mutate();hang.setTint(END_ICON);end.setForeground(new android.graphics.drawable.InsetDrawable(hang,dp(20),dp(14),dp(20),dp(14)));end.setBackground(ripple(shape(END,26)));LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(dp(76),dp(52));ep.setMarginStart(dp(8));controls.addView(end,ep);
        callExtras();
    }
    /** The transcript under either call layout, then the first status and the crown's volume arc. */
    private void callExtras(){
        LinearLayout extra=new LinearLayout(this);extra.setOrientation(LinearLayout.VERTICAL);extra.setPadding(dp(side*.12f),dp(12),dp(side*.12f),0);body.addView(extra,new LinearLayout.LayoutParams(-1,-2));TextView heading=text(getString(R.string.call_extras_transcript),15,WHITE);extra.addView(heading);transcriptBody=new LinearLayout(this);transcriptBody.setOrientation(LinearLayout.VERTICAL);extra.addView(transcriptBody);renderTranscript();extra.addView(text(getString(R.string.call_extras_settings),15,WHITE));extra.addView(text(getString(R.string.call_extras_settings_note),12,SECONDARY));extra.addView(text(getString(R.string.call_extras_switch_note),12,SECONDARY));updateCallText();main.postDelayed(callClock,1000);
        // On the screen, not the padded stage, so the arc follows the bezel beside the crown.
        volumeArc=new CallVolumeArc(this);volumeArc.setAccent(accent());root.addView(volumeArc,new FrameLayout.LayoutParams(-1,-1));
    }
    /** The Bot fills the round screen: mute and hang up ride the lower curve, and the status runs along the bottom edge. */
    private void faceCall(){
        FrameLayout.LayoutParams sp=(FrameLayout.LayoutParams)currentScroll.getLayoutParams();sp.topMargin=0;sp.bottomMargin=0;currentScroll.setLayoutParams(sp);body.setPadding(0,0,0,dp(24));
        callStage=new FrameLayout(this);body.addView(callStage,new LinearLayout.LayoutParams(-1,dp(side)));callCompact=false;callBot=null;callCaption=null;callHint=null;
        float radius=side/2f,box=side*.82f;
        callLabel=new CallLabel();callStage.addView(callLabel,new FrameLayout.LayoutParams(-1,dp(side)));
        // A box wider than the body leaves room for the clips' growth and hops, which the view would otherwise clip.
        orb=newAvatar(botName,selectedMetadata);avatars.add(orb);orb.setLively(true,FaceStage.fill(radius)*side/box);orb.state(CallFace.orb(screen,preview?"":VoiceService.snapshot().state,preview),accent(),0);orb.running(visible);orb.setOnClickListener(v->{if(preview){screen="listening";caption="";updateCallText();}else VoiceService.interrupt(this);});
        FrameLayout.LayoutParams fp=new FrameLayout.LayoutParams(dp(box),dp(box),Gravity.TOP|Gravity.CENTER_HORIZONTAL);fp.topMargin=dp(FaceStage.faceCenterY(radius)-box/2);callStage.addView(orb,fp);
        boolean muted=preview?previewMuted:VoiceService.snapshot().muted;callMute=button(getString(muted?R.string.call_unmute:R.string.call_mute),()->toggleMute());callMute.setText("");callMute.setPadding(0,0,0,0);callMute.setForeground(micIcon(muted,false));callMute.setForegroundGravity(Gravity.CENTER);callMute.setBackground(shape(GLASS,26));placeRound(callMute,FaceStage.button(radius,false));
        Button end=button(getString(R.string.call_hang_up),()->endCall());end.setText("");end.setPadding(0,0,0,0);android.graphics.drawable.Drawable hang=getDrawable(R.drawable.ic_m_call_end).mutate();hang.setTint(END_ICON);end.setForeground(new android.graphics.drawable.InsetDrawable(hang,dp(11)));end.setBackground(ripple(shape(END,26)));placeRound(end,FaceStage.button(radius,true));
        callExtras();
    }
    /** On the stage rather than the screen, so the controls scroll away with the face instead of covering the transcript. */
    private void placeRound(View view,float[] at){FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(dp(FaceStage.BUTTON),dp(FaceStage.BUTTON),Gravity.TOP|Gravity.LEFT);p.leftMargin=dp(at[0]-FaceStage.BUTTON/2);p.topMargin=dp(at[1]-FaceStage.BUTTON/2);callStage.addView(view,p);}
    /** The call's status along the bottom of the round screen, between the controls, reading left to right. */
    private final class CallLabel extends View {
        private final android.text.TextPaint paint=new android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG);private final android.graphics.Path path=new android.graphics.Path();private final android.graphics.RectF oval=new android.graphics.RectF();
        private final float descent,insetPx,density;private float roomPx;private String value="",shown="";
        CallLabel(){super(MainActivity.this);paint.setTypeface(font(500));density=getResources().getDisplayMetrics().density;paint.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,13,getResources().getDisplayMetrics()));paint.setColor(WHITE);paint.setTextAlign(android.graphics.Paint.Align.CENTER);descent=paint.getFontMetrics().descent;insetPx=dp(7);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);}
        void show(String text){if(text.equals(value))return;value=text;setContentDescription(getString(R.string.call_status_description,text));rebuildShown();invalidate();}
        private void rebuildShown(){shown=roomPx>0?android.text.TextUtils.ellipsize(value,paint,roomPx,android.text.TextUtils.TruncateAt.END).toString():value;}
        @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){super.onSizeChanged(w,h,oldw,oldh);
            if(w<=0)return;float c=w/2f,r=c-insetPx-descent;oval.set(c-r,c-r,c+r,c+r);path.reset();path.addArc(oval,180,-180);
            roomPx=FaceStage.labelRoom(side/2f,r/density)*density;rebuildShown();}
        @Override protected void onDraw(android.graphics.Canvas canvas){
            if(shown.isEmpty())return;
            canvas.drawTextOnPath(shown,path,0,0,paint);
        }
    }
    private void placeCall(View view,float at,int height){FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(dp(side*.76f),dp(height),Gravity.TOP|Gravity.CENTER_HORIZONTAL);p.topMargin=dp(side*at-height/2f);callStage.addView(view,p);}
    private static final float[] VOICE_BARS={6,12,16,10,5};
    private final class VoiceGlyph extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        @Override public int getIntrinsicWidth(){return dp(20);}@Override public int getIntrinsicHeight(){return dp(20);}
        @Override public void draw(android.graphics.Canvas canvas){android.graphics.Rect b=getBounds();canvas.save();canvas.translate(b.left,b.top);canvas.scale(b.width()/20f,b.height()/20f);p.setColor(Look.onPrimary);p.setStrokeCap(android.graphics.Paint.Cap.ROUND);p.setStrokeWidth(2.2f);for(int i=0;i<5;i++)canvas.drawLine(3+i*3.5f,10-VOICE_BARS[i]/2,3+i*3.5f,10+VOICE_BARS[i]/2,p);canvas.restore();}
        @Override public void setAlpha(int alpha){p.setAlpha(alpha);}@Override public void setColorFilter(android.graphics.ColorFilter filter){p.setColorFilter(filter);}@Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
    }
    /** The call's mic toggle: Material's mic, mic-off while muted, or play while the call is paused. */
    private android.graphics.drawable.Drawable micIcon(boolean muted,boolean resume){
        android.graphics.drawable.Drawable d=getDrawable(resume?R.drawable.ic_m_play:muted?R.drawable.ic_m_mic_off:R.drawable.ic_m_mic).mutate();
        d.setTint(muted&&!resume?Look.onSecondaryContainer:resume?Look.onPrimaryContainer:WHITE);return new android.graphics.drawable.InsetDrawable(d,dp(14));
    }
    private TextView transcriptLineView(String line){
        TextView t=text(MessageText.plain(line),14,line.startsWith(getString(R.string.speaker_you)+": ")?SECONDARY:WHITE);
        t.setGravity(Gravity.START);t.setPadding(0,dp(6),0,dp(6));return t;
    }
    private void renderTranscript(){if(transcriptBody==null)return;transcriptBody.removeAllViews();transcriptPlaceholder=false;
        if(transcript.isEmpty()){transcriptBody.addView(text(getString(R.string.call_no_transcript),12,SECONDARY));transcriptPlaceholder=true;return;}
        for(String line:transcript)transcriptBody.addView(transcriptLineView(line));
    }
    private void updateTranscriptView(String line,boolean replaced){
        if(transcriptBody==null)return;
        if(transcriptPlaceholder){transcriptBody.removeAllViews();transcriptPlaceholder=false;}
        if(replaced&&transcriptBody.getChildCount()>0){
            TextView last=(TextView)transcriptBody.getChildAt(transcriptBody.getChildCount()-1);
            last.setText(MessageText.plain(line));
            last.setTextColor(line.startsWith(getString(R.string.speaker_you)+": ")?SECONDARY:WHITE);
            return;
        }
        transcriptBody.addView(transcriptLineView(line));
        while(transcriptBody.getChildCount()>40)transcriptBody.removeViewAt(0);
    }
    private String callLimitNotice(long elapsedMs){if(elapsedMs<240000)return "";long seconds=Math.max(0,(300000-elapsedMs+999)/1000);return seconds>=60?getString(R.string.call_minute_left):getString(R.string.call_seconds_left,seconds);}
    /** The call's status line, saying first that the call is muted or paused. */
    private String held(String phase,String status){return phase.equals("muted")?getString(R.string.call_muted,status):phase.equals("paused")?getString(R.string.call_paused,status):status;}
    private void updateCallText(){
        if(callBot!=null&&!android.text.TextUtils.equals(callBot.getText(),botName))callBot.setText(botName);
        VoiceService.Snapshot snap=preview?null:VoiceService.snapshot();String phase=preview?screen:snap.state.toLowerCase(java.util.Locale.ROOT);
        long callMs=preview?previewElapsed():CallElapsed.millis(snap.liveStartedAt,snap.elapsedMs,android.os.SystemClock.elapsedRealtime());
        if(callStatus!=null||callLabel!=null){String status=phase.equals("connecting")?getString(preview?R.string.call_calling:snap.syncStatus.equals("Loading shared history")?R.string.call_loading_chat:R.string.call_connecting):phase.equals("reconnecting")?getString(preview?R.string.call_calling:R.string.call_reconnecting):phase.equals("ending")?getString(R.string.call_ending):duration(callMs);status=held(phase,status);long elapsed=callMs;long budgetElapsed=preview?previewElapsed():snap.deadlineElapsedMs>0?300000-Math.max(0,snap.deadlineElapsedMs-android.os.SystemClock.elapsedRealtime()):0;String warning=callLimitNotice(budgetElapsed);
            boolean showLimit=!warning.isEmpty()&&!phase.equals("connecting")&&!phase.equals("reconnecting")&&!phase.equals("ending");
            if(showLimit)status=held(phase,duration(elapsed)+" · "+warning);
            if(callLabel!=null)callLabel.show(botName+" · "+status);else{
            // Snapshots arrive many times a second; only touch views whose content changed.
            float size=showLimit?(getResources().getConfiguration().fontScale>1.2f?11:12):13;if(size!=shownStatusSize){shownStatusSize=size;callStatus.setTextSize(size);}
            if(!android.text.TextUtils.equals(callStatus.getText(),status)){callStatus.setText(status);callStatus.setContentDescription(getString(R.string.call_status_description,status)+(!preview&&snap.muted?" · "+getString(R.string.call_mic_muted):""));}
            if(waveform!=null)waveform.setVisibility(showLimit?View.GONE:View.VISIBLE);
            LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)callStatus.getLayoutParams();int margin=showLimit?0:dp(10);if(p.getMarginStart()!=margin){p.setMarginStart(margin);callStatus.setLayoutParams(p);}
        }}
        if(waveform!=null)waveform.state(phase,preview?(phase.equals("speaking")?.55f:phase.equals("listening")?.22f:0):snap.muted?0:screen.equals("speaking")?snap.outputLevel:snap.inputLevel);
        if(callMute!=null){boolean muted=preview?previewMuted:snap.muted;String muteLabel=getString(phase.equals("paused")?R.string.call_resume:muted?R.string.call_unmute:R.string.call_mute);if(!muteLabel.contentEquals(callMute.getContentDescription())){callMute.setContentDescription(muteLabel);callMute.setForeground(micIcon(muted,phase.equals("paused")));}int muteColor=phase.equals("paused")?Look.primaryContainer:muted?Look.secondaryContainer:GLASS;if(muteColor!=shownMuteColor){shownMuteColor=muteColor;callMute.setBackground(ripple(shape(muteColor,26)));}String muteState=getString(phase.equals("paused")?R.string.call_paused_state:muted?R.string.call_muted_state:R.string.call_mic_on_state);if(!muteState.equals(shownMuteState)){shownMuteState=muteState;callMute.setStateDescription(muteState);}}
        // The on-screen line follows playback; the transcript below keeps the whole answer.
        String spoken=preview||captionLine.isEmpty()?caption:captionLine;
        if(callCaption!=null&&!spoken.equals(shownCaption)){shownCaption=spoken;callCaption.setText(MessageText.plain(spoken));callCaption.setVisibility(spoken.isEmpty()?View.GONE:View.VISIBLE);callCaption.setTextColor("You".equalsIgnoreCase(speaker)?SECONDARY:WHITE);callCaption.setContentDescription((speaker.isEmpty()?"":speakerName()+": ")+spoken);}
        if(!caption.isEmpty()&&!caption.equals(transcriptLast)){String who="You".equalsIgnoreCase(speaker)?getString(R.string.speaker_you):botName;String line=who+": "+caption;boolean replaced=!transcript.isEmpty()&&transcript.get(transcript.size()-1).startsWith(who+": ");if(replaced)transcript.set(transcript.size()-1,line);else transcript.add(line);while(transcript.size()>40)transcript.remove(0);transcriptLast=caption;updateTranscriptView(line,replaced);}
        if(!bigFaceCall&&!caption.isEmpty()&&!callCompact&&orb!=null){callCompact=true;FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)orb.getLayoutParams();p.width=dp(44);p.height=dp(44);p.topMargin=dp(side*.25f-22);orb.setLayoutParams(p);orb.setScaleX(64f/44);orb.setScaleY(64f/44);orb.animate().scaleX(1).scaleY(1).setDuration(android.animation.ValueAnimator.areAnimatorsEnabled()?520:0).start();moveCall(callBot,.385f);if(callStatus!=null)moveCall((View)callStatus.getParent(),.47f);}
    }
    private void moveCall(View v,float at){FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)v.getLayoutParams();p.topMargin=dp(side*at-11);v.setLayoutParams(p);}
    // The focused ScrollView consumes a crown turn on API 26+ before onGenericMotionEvent runs, and jumps by it, so turns are taken here.
    @Override public boolean dispatchGenericMotionEvent(android.view.MotionEvent event){
        if(event.getAction()==android.view.MotionEvent.ACTION_SCROLL&&event.isFromSource(android.view.InputDevice.SOURCE_ROTARY_ENCODER)){
            float turn=event.getAxisValue(android.view.MotionEvent.AXIS_SCROLL);
            if(isCall()){adjustCallVolume(turn);return true;}
            if(currentScroll!=null){crownScroll(currentScroll,turn);return true;}
        }
        return super.dispatchGenericMotionEvent(event);
    }
    // A finger takes over from a crown glide still under way.
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event){
        if(event.getActionMasked()==android.view.MotionEvent.ACTION_DOWN&&crownGlide!=null)crownGlide.cancel();
        return super.dispatchTouchEvent(event);
    }
    /** A crown turn glides the page as far as it used to jump, with a tick for each detent that moves it. */
    private void crownScroll(ScrollView scroll,float axisScroll){
        View child=scroll.getChildAt(0);if(child==null)return;
        int range=Math.max(0,child.getHeight()-(scroll.getHeight()-scroll.getPaddingTop()-scroll.getPaddingBottom()));
        // A turn during a glide adds to where it is going, so a quick turn goes as far as a slow one.
        int from=crownGlide!=null&&crownGlide.isRunning()&&crownGlideView==scroll?crownTarget:scroll.getScrollY();
        float factor=android.view.ViewConfiguration.get(this).getScaledVerticalScrollFactor();
        int to=Math.max(0,Math.min(range,from-Math.round(axisScroll*factor)));
        // performHapticFeedback leaves it to the watch's touch-vibration setting; no tick against the end of the page.
        if(scrollSteps.consume(axisScroll)!=0&&to!=from)scroll.performHapticFeedback(android.os.Build.VERSION.SDK_INT>=34?android.view.HapticFeedbackConstants.SEGMENT_FREQUENT_TICK:android.view.HapticFeedbackConstants.CLOCK_TICK);
        if(to==from)return;
        if(crownGlide!=null)crownGlide.cancel();
        crownGlideView=scroll;crownTarget=to;
        crownGlide=android.animation.ValueAnimator.ofInt(scroll.getScrollY(),to).setDuration(150);
        crownGlide.setInterpolator(new android.view.animation.DecelerateInterpolator());
        crownGlide.addUpdateListener(a->scroll.scrollTo(0,(int)a.getAnimatedValue()));crownGlide.start();
    }
    /** Clockwise raises the call. Scrolling down is scrollBy(0, -AXIS_SCROLL), and that downward turn is clockwise. */
    private void adjustCallVolume(float axisScroll){
        int steps=crownSteps.consume(-axisScroll);if(steps==0)return;
        AudioManager audio=(AudioManager)getSystemService(AUDIO_SERVICE);if(audio==null)return;
        int stream=VoiceService.snapshot().volumeStream;
        int direction=steps>0?AudioManager.ADJUST_RAISE:AudioManager.ADJUST_LOWER;
        for(int i=0,n=Math.abs(steps);i<n;i++){
            audio.adjustStreamVolume(stream,direction,0);
            currentScroll.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        }
        int min=audio.getStreamMinVolume(stream),max=audio.getStreamMaxVolume(stream),volume=audio.getStreamVolume(stream);
        if(volumeArc!=null)volumeArc.show(CallVolume.fraction(volume,min,max),volume,max);
    }
    /** Match side keys and crown to the Bot playback stream; voice-call is the connecting default. */
    private void syncCallVolume(){
        boolean onCall=isCall();int stream=onCall?VoiceService.snapshot().volumeStream:AudioManager.USE_DEFAULT_STREAM_TYPE;
        if(onCall!=callStream){callStream=onCall;if(!onCall)crownSteps.reset();}
        if(stream!=volumeControlStream){volumeControlStream=stream;setVolumeControlStream(stream);}
    }
    /** "You" is the call's own mark for the caller; any other speaker is the Bot, by name. */
    private String speakerName(){return "You".equalsIgnoreCase(speaker)?getString(R.string.speaker_you):speaker;}
    private void showCaption(){String full=caption;if(full.isEmpty())return;ScrollView scroll=new ScrollView(this);TextView t=text(MessageText.plain(full),14,"You".equalsIgnoreCase(speaker)?SECONDARY:WHITE);t.setPadding(dp(18),dp(12),dp(18),dp(12));scroll.addView(t);new android.app.AlertDialog.Builder(this).setTitle(speaker.isEmpty()?getString(R.string.call_caption):speakerName()).setView(scroll).setPositiveButton(getString(R.string.action_close),(d,w)->{}).show();}
    private void message(String heading,String detail,String action,Runnable run){
        if(ERROR_FACE_SCREENS.contains(screen)){BotAvatarView face=newAvatar(botName,selectedMetadata);face.state(screen.equals("error")?"error":"dropped",BLUE,0);face.running(visible);avatars.add(face);body.addView(face,new LinearLayout.LayoutParams(dp(32),dp(32)));}
        title(heading);label(detail,14,SECONDARY);gap(9);
        // A call that broke or a sign-in problem: reported from here, named in the issue, and Back returns here.
        String here=screen;if(REPORTABLE_SCREENS.contains(here))this.action(getString(R.string.action_report_problem),()->openReport(heading+": "+detail,here));
        this.action(getString(R.string.action_back),()->goHome());edgeAction(action,run);}
    /** Primary action pinned above the bottom edge, like Talk: it can never scroll off a round screen. */
    private Button edgeAction(String value,Runnable run){
        bottomAction=true;scrollBehindEdge();
        Button primary=button(value,run);primary.setTextColor(Look.onPrimary);primary.setBackground(edgeShape(Look.primary));
        FrameLayout.LayoutParams ep=edgeParams();root.addView(primary,ep);return primary;
    }
    /**
     * After a call, like the official watch app's summary: the Bot, how long the call ran and where its transcript is
     * in reaching the chat. Call again is pinned like Talk; it waits while the transcript is still being prepared.
     */
    private void afterCall(){
        // Face beside the name, so the summary and both buttons fit above Call again without scrolling.
        LinearLayout heading=new LinearLayout(this);heading.setGravity(Gravity.CENTER);
        BotAvatarView face=newAvatar(botName,selectedMetadata);face.state("done",accent(),0);face.running(visible);avatars.add(face);
        face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);heading.addView(face,new LinearLayout.LayoutParams(dp(30),dp(30)));
        TextView name=text(botName,16,WHITE);name.setTypeface(font(600),Typeface.NORMAL);oneLine(name,true);name.setAccessibilityHeading(true);
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-2,-2);np.setMarginStart(dp(6));heading.addView(name,np);
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);hp.topMargin=dp(10);body.addView(heading,hp);gap(4);
        long ms=preview?previewElapsedMs:hasCurrentReceipt()&&receiptElapsed>0?receiptElapsed:VoiceService.snapshot().elapsedMs;
        label(ms>0?getString(R.string.after_call_ended_time,duration(ms)):getString(R.string.after_call_ended),14,SECONDARY);
        String sync=preview?(previewSaving?"Saving shared history":"synced"):hasCurrentReceipt()?receiptSync:VoiceService.snapshot().syncStatus;
        int saved=AfterCall.syncLine(sync);if(saved!=0)label(getString(saved),12,SECONDARY);
        gap(8);
        LinearLayout next=new LinearLayout(this);next.setGravity(Gravity.CENTER);
        // The transcript when the call had words; otherwise straight to the chat.
        boolean words=CallTranscript.hasWords(lastCallHere());
        next.addView(words?compact(getString(R.string.action_transcript),R.drawable.ic_m_history,()->openTranscript()):compact(getString(R.string.action_open_chat),R.drawable.ic_m_chat,()->openChatAfterCall()),new LinearLayout.LayoutParams(-2,dp(36)));
        LinearLayout.LayoutParams dp36=new LinearLayout.LayoutParams(dp(36),dp(36));dp36.setMarginStart(dp(6));Button done=compact("",R.drawable.ic_m_close,()->goHome());done.setContentDescription(getString(R.string.action_done));next.addView(done,dp36);
        body.addView(next,new LinearLayout.LayoutParams(-1,-2));
        // Waits while the transcript is still being prepared, and looks it.
        String again=getString(R.string.action_call_again);Button call=edgeAction(again,()->talkAgain());call.setCompoundDrawablesRelativeWithIntrinsicBounds(new VoiceGlyph(),null,null,null);call.setCompoundDrawablePadding(dp(6));centreIcon(call,again);
        boolean ready=!historyStaging();call.setEnabled(ready);call.setAlpha(ready?1f:.5f);
    }
    /** The last call with the Bot open, from the call record kept in memory; demo mode makes one up. */
    private JSONObject lastCallHere(){return preview?(previewCalled?previewTranscript():null):CallTranscript.forBot(VoiceService.lastCall(),selectedMetadata.optString("id",""));}
    private void openTranscript(){navigation++;transcriptReturnScreen=screen.equals("ended")?"ended":"ready";screen="call_transcript";render();}
    /** Back to the summary, or to the Bot page's end, where its Last call transcript button is. */
    private void leaveTranscript(){screen=transcriptReturnScreen;transcriptReturnScreen="ready";if(screen.equals("ready"))scrollToEnd=true;render();}
    /**
     * The last call's words, like the official watch app's call transcript: what was said, in order, before it's in
     * the chat. Bubbles open the reader, as in the chat.
     */
    private void callTranscript(){
        JSONObject last=lastCallHere();
        title(getString(R.string.transcript_title));
        long ms=last==null?0:last.optLong("durationMs");label(ms>0?getString(R.string.transcript_detail,botName,duration(ms)):botName,12,SECONDARY);gap(6);
        JSONArray turns=last==null?null:last.optJSONArray("turns");
        if(turns==null||turns.length()==0)label(getString(R.string.transcript_empty),13,SECONDARY);
        else for(int i=0;i<turns.length();i++){JSONObject turn=turns.optJSONObject(i);if(turn!=null)chatBubble(turn);}
        gap(8);
        action(getString(R.string.action_open_chat),R.drawable.ic_m_chat,()->openChatAfterCall());
        action(getString(R.string.action_back),R.drawable.ic_m_back,()->leaveTranscript());
    }
    /** Demo mode's call, the same synthetic lines the demo call speaks. */
    private JSONObject previewTranscript(){
        try{long now=System.currentTimeMillis();JSONArray turns=new JSONArray()
                .put(new JSONObject().put("role","user").put("text","What is next on my calendar?").put("atMs",now-40000))
                .put(new JSONObject().put("role","assistant").put("text","Your next meeting is at ten. You have time for a short walk.").put("atMs",now-36000))
                .put(new JSONObject().put("role","user").put("text","Thanks, that's all.").put("atMs",now-8000))
                .put(new JSONObject().put("role","assistant").put("text","Goodbye, talk soon.").put("atMs",now-5000));
            return new JSONObject().put("botId","").put("botName",botName).put("durationMs",previewElapsedMs).put("turns",turns);}
        catch(Exception impossible){return null;}
    }
    /** The Bot page at its newest message, where the call's transcript lands once saved. */
    private void openChatAfterCall(){
        screen="ready";scrollToEnd=true;render();
        if(!preview&&takeOwnHistoryRefresh(VoiceService.snapshot().active,historyStaging()))loadBotChat();
    }
    /** Real calls retry Talk directly; demo previews return to the Bot page. */
    private void talkAgain(){safeError="";screen="ready";render();if(!preview)talk();}
    private void feedback(String message){if(!visible)return;safeError=message;render();}
    private void goHome(){
        if(!preview&&VoiceService.snapshot().active){renderVoice();return;}
        historyRequest++;historyLoading=false;botListError="";caption="";speaker="";safeError="";
        if(!preview&&selectedMetadata.optString("id","").isEmpty()){finish();return;}
        screen="ready";render();
    }
    /** A call's shared-history state as shown; "Saving shared history" is the preview's own marker. */
    private String syncText(String sync){
        switch(sync){
            case "Saving shared history":return getString(R.string.sync_saving);
            case "synced":return getString(R.string.sync_saved);
            case "pending":case "uncertain":return getString(R.string.sync_pending);
            case "rejected":return getString(R.string.sync_failed);
            default:return sync;
        }
    }
    private boolean historyStaging(){return preview?previewSaving:VoiceService.historyStaging();}
    private void clearHistory(){widgetsSending.clear();widgetsDismissed.clear();widgetsAnswered.clear();widgetErrors.clear();widgetPicks.clear();questionsSending.clear();questionsAnswered.clear();questionErrors.clear();approvalsSending.clear();approvalsSent.clear();approvalsElsewhere.clear();approvalErrors.clear();callsSending.clear();callsAsked.clear();callErrors.clear();callArmed="";historyRequest++;historyLoading=false;historyStale=false;historyHasMore=false;historyBefore=null;historyBinding=null;
        historyEntries=new JSONArray();historyError="";historyAgent="";historyAccount="";historyPages=0;}
    private String historyTime(JSONObject entry){long at=entry.optLong("atMs",0);return at>0?" · "+android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date(at)):"";}
    private boolean historyCurrent(int request,int mine,int route,String id,String binding){
        if(!visible||request!=historyRequest||mine!=epoch||route!=navigation||!screen.equals("ready"))return false;
        if(!preview&&VoiceService.snapshot().active){renderVoice();return false;}
        return id.equals(selectedMetadata.optString("id"))&&binding.equals(botsAccountBinding);
    }
    private void loadHistory(boolean older){
        if(preview){if(older){try{JSONArray next=new JSONArray();next.put(new JSONObject().put("id","demo-old").put("role","assistant").put("text","Earlier message from this Bot."));for(int i=0;i<historyEntries.length();i++)next.put(historyEntries.get(i));historyEntries=next;}catch(Exception ignored){}historyHasMore=false;historyPages++;historyLoading=false;render();}
            else{previewHistory("history");render();}return;}
        if(VoiceService.snapshot().active){renderVoice();return;}if(historyLoading)return;
        final String id=selectedMetadata.optString("id","");if(id.isEmpty()){openBotPicker();return;}
        final String binding=botsAccountBinding;final JSONObject prior=historyBinding;final Long before=older?historyBefore:null;
        if(older&&(before==null||historyPages>=5))return;
        final int request=++historyRequest,mine=epoch,route=navigation;historyLoading=true;historyError="";render();
        worker.execute(()->{try{
            JSONObject pinned=older&&prior!=null?prior:account.historyBinding();
            if(!id.equals(pinned.optString("agentId"))||!binding.equals(pinned.optString("accountKey")+"/"+pinned.optString("authGeneration")))throw new IllegalStateException();
            // Show the saved chat at once; the network refresh below replaces it in place.
            if(!older){JSONObject saved=null;try{saved=account.savedHistory(pinned);}catch(Exception unavailable){}
                if(saved!=null){final JSONObject show=saved;main.post(()->{if(!historyCurrent(request,mine,route,id,binding)||historyEntries.length()>0)return;
                    try{if(!sameHistoryBinding(pinned,show.getJSONObject("binding")))return;historyEntries=show.getJSONArray("entries");historyBinding=show.getJSONObject("binding");
                        historyHasMore=show.optBoolean("hasMore");historyBefore=show.isNull("nextBeforeSeq")?null:show.getLong("nextBeforeSeq");historyPages=1;render();}catch(Exception ignored){}});}}
            JSONObject page=account.historyPage(pinned,before,20);
            // A dropped result still ends the load, or the chat could never refresh again until the app pauses.
            main.post(()->{if(!historyCurrent(request,mine,route,id,binding)){if(request==historyRequest)historyLoading=false;return;}
                try{JSONObject accepted=page.getJSONObject("binding");if(!sameHistoryBinding(pinned,accepted))throw new IllegalStateException();
                    JSONArray fetched=page.getJSONArray("entries"),merged=new JSONArray();java.util.HashSet<String> seen=new java.util.HashSet<>();
                    if(older){for(int i=0;i<fetched.length();i++){JSONObject row=fetched.optJSONObject(i);if(row!=null&&seen.add(row.optString("id")))merged.put(row);}
                        for(int i=0;i<historyEntries.length();i++){JSONObject row=historyEntries.optJSONObject(i);if(row!=null&&seen.add(row.optString("id")))merged.put(row);}}
                    else merged=fetched;
                    historyEntries=merged;historyBinding=accepted;historyHasMore=page.optBoolean("hasMore");historyBefore=page.isNull("nextBeforeSeq")?null:page.getLong("nextBeforeSeq");
                    historyPages=older?historyPages+1:1;historyLoading=false;historyStale=page.optBoolean("stale");
                    historyError="offline".equals(page.optString("syncStatus"))?getString(R.string.history_refresh_failed):"partial".equals(page.optString("syncStatus"))?getString(R.string.history_partial):"";render();if(!older)checkReply();
                    if(historyError.isEmpty()&&takeOwnHistoryRefresh(VoiceService.snapshot().active,historyStaging()))loadBotChat();
                }catch(Exception ignored){historyFailure();}});
        }catch(Exception ignored){main.post(()->{if(historyCurrent(request,mine,route,id,binding))historyFailure();else if(request==historyRequest)historyLoading=false;});}});
    }
    private static boolean sameHistoryBinding(JSONObject a,JSONObject b){
        for(String key:new String[]{"accountKey","authGeneration","agentId","sessionId"})if(!a.optString(key).equals(b.optString(key)))return false;return true;
    }
    private void historyFailure(){historyLoading=false;historyStale=historyEntries.length()>0;historyError=getString(R.string.history_failed);render();}
    private void previewHistory(String variant){
        screen="ready";historyLoading=variant.equals("history_loading");historyStale=variant.equals("history_stale");
        historyError=variant.equals("history_error")?getString(R.string.history_failed):historyStale?getString(R.string.history_refresh_failed):"";
        historyPages=1;historyHasMore=!historyLoading&&!variant.equals("history_empty")&&!variant.equals("history_error");historyBefore=100L;historyEntries=new JSONArray();
        try{if(!historyLoading&&!variant.equals("history_empty")&&!variant.equals("history_error")){
            historyEntries.put(new JSONObject().put("id","demo-user").put("role","user").put("text","What is next on my calendar?").put("atMs",1000));
            historyEntries.put(new JSONObject().put("id","demo-bot").put("role","assistant").put("text","Your next meeting is at ten.").put("atMs",2000));}
        }catch(Exception ignored){}
    }
    private void recent(){title(getString(R.string.recent_title));if(preview){label("Demo chats",12,SECONDARY);action("Voice chat ended · 1:42",()->setPreviewScreen("done"));action("Async tasks · Subagent",()->{screen="task";render();});}
        else label(getString(R.string.recent_not_synced),14,SECONDARY);action(getString(R.string.action_back),()->goHome());}
    /** Part of signing in: reply alerts are offered once per new sign-in, then the Bot list follows. */
    private void alertsSetup(){
        title(getString(R.string.settings_reply_alerts));label(getString(R.string.alerts_setup_text),12,SECONDARY);
        Button on=action(getString(R.string.action_turn_on),()->finishAlertsSetup(true));on.setTextColor(Look.onPrimary);on.setBackground(shape(Look.primary,26));
        action(getString(R.string.action_not_now),()->finishAlertsSetup(false));
        label(getString(R.string.setup_change_later),12,SECONDARY);
    }
    private void finishAlertsSetup(boolean on){
        if(preview){previewAlerts=on;setPreviewScreen("bots");return;}
        setAlertsSetupPending(false);ReplyAlertService.setEnabled(this,on);
        // The permission answer comes back through onResume, whose account load continues to the Bot list.
        if(on&&!notificationsAllowed()){notificationsAsked=true;requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFICATIONS);return;}
        loadAccount();
    }
    private boolean alertsSetupPending(){if(preview)return false;try{return getSharedPreferences("grokwear_ui",MODE_PRIVATE).getBoolean("alerts_setup_pending",false);}catch(RuntimeException unavailable){return false;}}
    private void setAlertsSetupPending(boolean pending){try{getSharedPreferences("grokwear_ui",MODE_PRIVATE).edit().putBoolean("alerts_setup_pending",pending).apply();}catch(RuntimeException ignored){}}
    /** Reply alerts are on when the switch is and the watch lets Grok Wear show notifications. */
    /** Chat order on a Bot's page: newest message first, under the Message button, or last (the default). */
    private boolean newestFirst(){try{return getSharedPreferences("grokwear_ui",MODE_PRIVATE).getBoolean("newest_first",false);}catch(RuntimeException unavailable){return false;}}
    private void setNewestFirst(boolean on){try{getSharedPreferences("grokwear_ui",MODE_PRIVATE).edit().putBoolean("newest_first",on).apply();}catch(RuntimeException ignored){}}
    private boolean replyAlerts(){if(preview)return previewAlerts;return ReplyAlertService.enabled(this)&&notificationsAllowed();}
    private boolean notificationsAllowed(){return android.os.Build.VERSION.SDK_INT<33||checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED;}
    private void toggleReplyAlerts(){
        alertsBlocked=false;
        if(preview){previewAlerts=!previewAlerts;render();return;}
        if(replyAlerts()){ReplyAlertService.setEnabled(this,false);ReplyAlertService.stopAll(this);render();return;} // Waits in progress end too.
        ReplyAlertService.setEnabled(this,true);
        if(!notificationsAllowed()){notificationsAsked=true;requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFICATIONS);return;}
        render();
    }
    /** Part of signing in, after reply alerts: offered once. Turning it on opens the watch's Digital assistant page. */
    private void buttonSetup(){
        title(getString(R.string.settings_assistant_button));JSONObject primary=preview?null:primaryBot();
        label(getString(R.string.button_setup_text,assistTarget(primary)),12,SECONDARY);
        Button on=action(getString(R.string.action_turn_on),()->finishButtonSetup(true));on.setTextColor(Look.onPrimary);on.setBackground(shape(Look.primary,26));
        action(getString(R.string.action_not_now),()->finishButtonSetup(false));
        label(getString(R.string.button_setup_note),12,SECONDARY);
    }
    private void finishButtonSetup(boolean on){
        if(preview){previewButton=on;setPreviewScreen("bots");return;}
        AssistantRole.setSetupPending(this,false);
        // The system page is where the assistant is chosen; the Bot list loads on the way back.
        if(on&&!AssistantRole.held(this))try{startActivity(AssistantRole.settings(this));return;}catch(RuntimeException unavailable){}
        loadAccount();
    }
    /** Whom the button calls: the main Bot, or with none, the Bot open on the watch (assist). */
    private String assistTarget(JSONObject primary){
        if(primary!=null)return primary.optString("name",getString(R.string.bot_your_main));
        return getString(!preview&&preferencesKnown?R.string.bot_last_opened:R.string.bot_your_main);
    }
    /** On while Grok Wear is the watch's assistant. Apps can't take or give up that role, so both ways open the system page. */
    private boolean buttonOn(){return preview?previewButton:AssistantRole.held(this);}
    private void toggleButton(){
        if(preview){previewButton=!previewButton;render();return;}
        try{startActivity(AssistantRole.settings(this));}catch(RuntimeException unavailable){render();}
    }
    /** The app's side for a report: Bots, the main Bot, the last load and reply alerts. No names. */
    private String reportState(){
        if(preview)return "";
        return bots.length()+" Bots"+(botsCached?"":" (none loaded)")+" · main Bot "+(primaryBot()!=null?"set":preferencesKnown?"none":"unknown")
            +" · loaded "+(botsFetchedAtMs>0?ago(botsFetchedAtMs):"never")+" · reply alerts "+(replyAlerts()?"on":"off")
            +(authSummary.isEmpty()?"":" · "+authSummary);
    }
    /** For reports: the sign-in's status, whether a team is chosen and how long its token lasts. No identifiers. */
    static String authSummary(JSONObject state){
        String status=state.optString("status","unknown");if(!state.optBoolean("linked"))return "sign-in "+status;
        long minutes=(state.optLong("expires_at_ms")-System.currentTimeMillis())/60000;
        return "sign-in "+status+", team "+(state.optBoolean("team")?"yes":"no")+", token "+(minutes<0?"expired":minutes+" min");
    }
    /** Report a problem from where it happened: the issue names the place, and Back returns there. */
    private void openReport(String where,String returnTo){reportWhere=where;reportReturnScreen=returnTo;reportByEmail=true;
        // Send logs starts off every time: nothing leaves the watch unless it's turned on for this report.
        sendLogs=false;logId="";logUploadNote="";screen="report";render();}
    /** Uploads this report's details and full log to Sentry, then shows the Log ID in the code. Never blocks the code. */
    private void sendReportLogs(){
        if(logUploading||!sendLogs||preview)return;logUploading=true;logUploadNote="";render();
        final String where=reportWhere,state=reportState();final android.content.Context app=getApplicationContext();
        new Thread(()->{String id="",note;
            try{id=LogUpload.send(app,where,state);note="";}
            catch(GrokCore.Failure failure){note=getString(R.string.report_logs_refused,say(failure.getMessage()));}
            catch(Exception failure){note=getString(R.string.report_logs_failed);}
            final String sent=id,why=note;
            main.post(()->{logUploading=false;if(!sent.isEmpty())logId=sent;logUploadNote=why;if(visible&&screen.equals("report"))render();});
        },"grok-send-logs").start();
    }
    /** After 5 s the wait and the network show, so a stuck list says how long and over what. */
    private String loadingText(){
        long seconds=(android.os.SystemClock.elapsedRealtime()-rosterStartedElapsed)/1000;
        if(seconds<5)return getString(R.string.bots_loading);
        String line=getString(R.string.bots_loading_time,seconds,ProblemReport.network(this));
        // Sign-in renewal and the Bot list can each take up to 30 s.
        return seconds<20?line:line+"\n"+getString(R.string.bots_loading_slow);
    }
    private void tickLoading(){
        if(!visible||loadingLine==null||!screen.equals("bots")||!botsLoading||botsCached)return;
        loadingLine.setText(loadingText());main.postDelayed(loadingTick,1000);
    }
    /** What the Bot list last did and why it failed, with the same log Report a problem sends. */
    private void botDetails(){
        title(getString(R.string.bot_details_title));
        label(botListError.isEmpty()?getString(botsLoading?R.string.bot_details_loading:R.string.bot_details_loaded):say(botListError),13,WHITE);
        label(getString(R.string.bot_details_network,ProblemReport.network(this)),12,SECONDARY);
        label(botsFetchedAtMs>0?getString(R.string.bot_details_loaded_at,agoText(botsFetchedAtMs)):getString(R.string.bot_details_never),12,SECONDARY);gap(6);
        String error=ProblemReport.lastError(this);if(!error.isEmpty()){label(getString(R.string.bot_details_last_error),13,WHITE);label(error,11,SECONDARY);gap(6);}
        label(getString(R.string.bot_details_recent),13,WHITE);int shown=0;
        // Each entry: when and what in white, then how it went.
        for(String line:ProblemReport.log(this).split("\n"))if(!line.isEmpty()&&shown<8){int split=line.indexOf(": ");
            label(split<0?line:line.substring(0,split),11,WHITE);if(split>=0)label(line.substring(split+2),11,SECONDARY);gap(4);shown++;}
        if(shown==0)label(getString(R.string.bot_details_nothing),11,SECONDARY);
        action(getString(R.string.action_try_again),()->{screen="bots";render();loadBots();});
        // The report's summary is for the maintainer, so it stays in English.
        action(getString(R.string.action_report_problem),()->openReport("Bot list: "+botListError,"bot_details"));
        action(getString(R.string.action_back),()->{screen="bots";render();});
    }
    /** {@link #ago} for the screen, in the watch's language; ago() stays English for problem reports. */
    private String agoText(long whenMs){
        long minutes=Math.max(0,System.currentTimeMillis()-whenMs)/60000;
        if(minutes<1)return getString(R.string.time_just_now);
        int count=(int)(minutes<60?minutes:minutes<1440?minutes/60:minutes/1440);
        return getResources().getQuantityString(minutes<60?R.plurals.time_minutes_ago:minutes<1440?R.plurals.time_hours_ago:R.plurals.time_days_ago,count,count);
    }
    private static String ago(long whenMs){
        long minutes=Math.max(0,System.currentTimeMillis()-whenMs)/60000;
        return minutes<1?"just now":minutes<60?minutes+" min ago":minutes<1440?minutes/60+" h ago":minutes/1440+" days ago";
    }
    /**
     * A GitHub issue opened on the phone, as the watch has no browser. Nothing is sent from the watch.
     * The code fills the first screen, centred in the round display's largest square: one partly
     * under the fold doesn't scan. The explanation is below it.
     */
    private void report(){
        android.util.DisplayMetrics screenSize=getResources().getDisplayMetrics();int tall=screenSize.heightPixels;
        TextView scan=label(getString(R.string.qr_scan),12,WHITE);scan.measure(0,0);
        ImageView code=new ImageView(this);code.setContentDescription(getString(R.string.report_qr_description));
        int size=drawDenseQr(code,ProblemReport.url(this,reportWhere,reportState(),reportByEmail,logId),(int)(Math.min(tall,screenSize.widthPixels)*.70f));
        // The scroll view starts 23 dp down and the body adds 3 dp.
        LinearLayout.LayoutParams at=new LinearLayout.LayoutParams(size,size);at.topMargin=Math.max(0,(tall-size)/2-dp(26)-scan.getMeasuredHeight());at.bottomMargin=Math.max(dp(8),(tall-size)/2-dp(23));
        body.addView(code,at);
        title(getString(R.string.action_report_problem));
        label(getString(reportByEmail?R.string.report_text_email:R.string.report_text_issue),12,SECONDARY);
        label(getString(R.string.report_contents),12,SECONDARY);
        if(!logId.isEmpty())label(getString(R.string.report_log_id,logId),12,WHITE);
        if(LogUpload.available()&&!preview){
            gap(6);label(getString(R.string.report_send_logs_title),13,WHITE);
            label(getString(R.string.report_send_logs_text),12,SECONDARY);
            Button toggle=action(getString(R.string.report_send_logs_toggle,getString(sendLogs?R.string.state_on:R.string.state_off)),()->{sendLogs=!sendLogs;logUploadNote="";render();});
            toggle.setContentDescription(getString(sendLogs?R.string.report_send_logs_on_description:R.string.report_send_logs_off_description));
            if(sendLogs&&logId.isEmpty()){Button send=action(getString(logUploading?R.string.report_sending_logs:R.string.report_send_logs_now),()->sendReportLogs());send.setEnabled(!logUploading);}
            if(!logUploadNote.isEmpty())label(logUploadNote,12,0xffff7a72);
        }
        action(getString(reportByEmail?R.string.report_use_issue:R.string.report_use_email),()->{reportByEmail=!reportByEmail;render();});
        action(getString(R.string.action_back),()->{screen=reportReturnScreen;render();});
    }
    /**
     * A long link's code, drawn one pixel per module and scaled by a whole number without smoothing, so
     * every module is the same sharp size for a phone camera. Returns the size to show it at.
     */
    private int drawDenseQr(ImageView image,String data,int most){
        try{java.util.Map<com.google.zxing.EncodeHintType,Object> hints=new java.util.EnumMap<>(com.google.zxing.EncodeHintType.class);
            hints.put(com.google.zxing.EncodeHintType.MARGIN,2);hints.put(com.google.zxing.EncodeHintType.ERROR_CORRECTION,com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.L);
            BitMatrix bits=new QRCodeWriter().encode(data,BarcodeFormat.QR_CODE,0,0,hints);int modules=bits.getWidth();
            int[] pixels=new int[modules*modules];
            for(int y=0;y<modules;y++){int row=y*modules;for(int x=0;x<modules;x++)pixels[row+x]=bits.get(x,y)?Color.BLACK:Color.WHITE;}
            Bitmap bitmap=Bitmap.createBitmap(modules,modules,Bitmap.Config.ARGB_8888);bitmap.setPixels(pixels,0,modules,0,0,modules,modules);
            android.graphics.drawable.BitmapDrawable sharp=new android.graphics.drawable.BitmapDrawable(getResources(),bitmap);sharp.setFilterBitmap(false);
            image.setImageDrawable(sharp);image.setScaleType(ImageView.ScaleType.FIT_XY);
            return Math.max(1,most/modules)*modules;}
        catch(Exception unavailable){image.setContentDescription(getString(R.string.qr_unavailable));return most;}
    }
    /** Settings → Big face in calls. On by default. Off keeps the small face and live captions. */
    private boolean bigFace(){try{return getSharedPreferences("grokwear_ui",MODE_PRIVATE).getBoolean("big_face_calls",true);}catch(RuntimeException unavailable){return true;}}
    private void setBigFace(boolean on){try{getSharedPreferences("grokwear_ui",MODE_PRIVATE).edit().putBoolean("big_face_calls",on).apply();}catch(RuntimeException ignored){}}
    private void openSettings(){settingsReturnScreen=screen.equals("ready")||screen.equals("done")?"ready":"bots";screen="settings";render();}
    private void leaveSettings(){screen=settingsReturnScreen.equals("ready")?"ready":"bots";render();}
    private void settings(){wideList();title(getString(R.string.settings_title));boolean alerts=replyAlerts();
        switchRow(getString(R.string.settings_reply_alerts),getString(alertsBlocked?R.string.settings_reply_alerts_blocked:R.string.settings_reply_alerts_on),alerts,R.drawable.ic_m_notifications,()->toggleReplyAlerts());
        boolean newest=newestFirst();
        switchRow(getString(R.string.settings_newest_first),getString(newest?R.string.settings_newest_first_on:R.string.settings_newest_first_off),newest,R.drawable.ic_m_sort,()->{setNewestFirst(!newest);render();});
        boolean silent=NativeAudio.silentAlways(this),match=NativeAudio.matchWatchSound(this),soundOff=!preview&&NativeAudio.watchSoundOff(this);
        switchRow(getString(R.string.settings_silent_replies),getString(silent?R.string.settings_silent_replies_on:match&&soundOff?R.string.settings_silent_replies_vibrate:R.string.settings_silent_replies_off),silent,R.drawable.ic_m_volume_off,()->{NativeAudio.setSilentReplies(this,!silent);render();});
        switchRow(getString(R.string.settings_match_sound),getString(match?R.string.settings_match_sound_on:R.string.settings_match_sound_off),match,R.drawable.ic_m_vibration,()->{NativeAudio.setMatchWatchSound(this,!match);render();});
        choiceRow(getString(R.string.settings_microphone),getString(micName(MicSource.get(this))),R.drawable.ic_m_mic,null,()->{screen="microphone";render();});
        boolean checking=UpdateCheck.enabled(this);String update=preview?"":UpdateCheck.available(this);
        switchRow(getString(R.string.settings_update_check),!checking?getString(R.string.settings_update_check_off):update.isEmpty()?getString(R.string.settings_update_check_on):getString(R.string.settings_update_available,update),checking,R.drawable.ic_m_refresh,()->{UpdateCheck.setEnabled(this,!checking);if(!checking)UpdateCheck.maybeCheck(this,()->{if(visible&&screen.equals("settings"))render();});render();});
        if(!update.isEmpty())action(getString(R.string.settings_update_get,update),()->openUpdate("settings"));
        boolean big=bigFace();
        switchRow(getString(R.string.settings_big_face),getString(big?R.string.settings_big_face_on:R.string.settings_big_face_off),big,R.drawable.ic_m_face,()->{setBigFace(!big);render();});
        boolean button=buttonOn();String target=assistTarget(preview?null:primaryBot());
        switchRow(getString(R.string.settings_assistant_button),getString(button?R.string.settings_assistant_button_on:R.string.settings_assistant_button_off,target),button,R.drawable.ic_m_sparkle,()->toggleButton());
        if(Look.dynamicAvailable()||preview){boolean colors=Look.watchColors(this);
            switchRow(getString(R.string.settings_watch_colors),getString(colors?R.string.settings_watch_colors_on:R.string.settings_watch_colors_off),colors,R.drawable.ic_m_palette,()->{Look.setWatchColors(this,!colors);render();GrokTileService.refresh(this);});}
        iconRow(getString(R.string.settings_app_icon),getString(shownIcon().name),shownIcon(),null,()->{screen="app_icon";render();});
        listHeader(getString(R.string.settings_help));
        action(getString(R.string.action_report_problem),R.drawable.ic_m_flag,()->openReport("","settings"));
        Button out=action(getString(R.string.settings_sign_out),R.drawable.ic_m_logout,()->{screen="signout_confirm";render();});out.setTextColor(Look.error);iconize(out,R.drawable.ic_m_logout,Look.error);
        listHeader(getString(R.string.settings_about));
        label(getString(R.string.settings_version,BuildConfig.VERSION_NAME),Look.BODY_S,SECONDARY);
        TextView about=label(getString(R.string.settings_about_text),Look.BODY_S,SECONDARY);about.setPadding(dp(8),0,dp(8),0);
        TextView thanks=label(getString(R.string.settings_thanks,thanks()),Look.BODY_S,SECONDARY);thanks.setPadding(dp(8),dp(4),dp(8),0);
        gap(8);action(getString(R.string.action_back),R.drawable.ic_m_back,()->leaveSettings());
    }
    /**
     * A Material 3 switch button: icon, label and a line under it, with the switch at the end. On, the row takes the
     * accent container, as Wear OS's switch buttons do. Talkback reads it as a switch with its state.
     */
    /** Everyone in .all-contributorsrc, as a list in the watch's language ("a, b and c"). */
    static String thanks(){return android.icu.text.ListFormatter.getInstance().format((Object[])BuildConfig.CONTRIBUTORS);}
    /** Lists of buttons run nearly edge to edge, as on Wear OS; rows near the top and bottom shrink to fit the circle. */
    private void wideList(){body.setPadding(dp(side*.055f),body.getPaddingTop(),dp(side*.055f),body.getPaddingBottom());}
    /** Settings → Microphone (MicSource): call audio, the default, or a raw microphone for watches where it's too quiet. */
    private void microphone(){wideList();title(getString(R.string.mic_title));
        TextView intro=label(getString(R.string.mic_intro),Look.BODY_S,SECONDARY);intro.setPadding(dp(8),0,dp(8),0);gap(4);
        int chosen=MicSource.get(this);
        for(int value:new int[]{MicSource.CALL,MicSource.RECOGNITION,MicSource.PLAIN})
            choiceRow(getString(micName(value)),getString(value==MicSource.CALL?R.string.mic_call_detail:R.string.mic_raw_detail),0,chosen==value,()->{MicSource.set(this,value);render();});
        gap(8);action(getString(R.string.action_back),R.drawable.ic_m_back,()->{screen="settings";render();});
    }
    private AppIcon previewIcon=AppIcon.FACE;
    private AppIcon shownIcon(){return preview?previewIcon:AppIcon.current(this);}
    /** Settings → App icon (AppIcon). The demo only shows the choice; it never changes the watch's launcher. */
    private void appIcon(){wideList();title(getString(R.string.icon_title));
        TextView intro=label(getString(R.string.icon_intro),Look.BODY_S,SECONDARY);intro.setPadding(dp(8),0,dp(8),0);gap(4);
        AppIcon chosen=shownIcon();
        for(AppIcon icon:AppIcon.values())iconRow(getString(icon.name),getString(icon.detail),icon,chosen==icon,()->{if(icon==shownIcon())return;if(preview)previewIcon=icon;else AppIcon.set(this,icon);render();});
        gap(8);action(getString(R.string.action_back),R.drawable.ic_m_back,()->{screen="settings";render();});
    }
    /** A choiceRow led by the icon itself, in its own colours and round, as the watch shows it. */
    private void iconRow(String name,String detail,AppIcon icon,Boolean picked,Runnable choose){
        choiceRow(name,detail,0,picked,choose);LinearLayout row=(LinearLayout)body.getChildAt(body.getChildCount()-1);
        ImageView image=new ImageView(this);image.setImageDrawable(getDrawable(icon.icon));image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        image.setOutlineProvider(new android.view.ViewOutlineProvider(){@Override public void getOutline(View view,android.graphics.Outline outline){outline.setOval(0,0,view.getWidth(),view.getHeight());}});image.setClipToOutline(true);
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(32),dp(32));ip.setMarginEnd(dp(10));row.addView(image,0,ip);
    }
    private static int micName(int value){return value==MicSource.RECOGNITION?R.string.mic_recognition:value==MicSource.PLAIN?R.string.mic_plain:R.string.mic_call;}
    /**
     * A row like switchRow for a choice. With picked null it opens one, and TalkBack reads it as a button; otherwise it is
     * one option of several, with a radio mark, read as a radio button with its state.
     */
    private void choiceRow(String name,String detail,int icon,Boolean picked,Runnable choose){
        boolean on=picked!=null&&picked;
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(14),dp(8),dp(12),dp(8));row.setMinimumHeight(dp(52));
        int content=on?Look.onPrimaryContainer:WHITE,quiet=on?Look.alpha(Look.onPrimaryContainer,.8f):SECONDARY;
        row.setBackground(ripple(shape(on?Look.primaryContainer:GLASS,26)));row.setClickable(true);row.setFocusable(true);
        if(icon!=0){ImageView glyph=new ImageView(this);android.graphics.drawable.Drawable d=getDrawable(icon).mutate();d.setTint(Look.primary);glyph.setImageDrawable(d);glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);row.addView(glyph,new LinearLayout.LayoutParams(dp(20),dp(20)));}
        LinearLayout words=new LinearLayout(this);words.setOrientation(LinearLayout.VERTICAL);
        TextView label=text(name,Look.LABEL_M,content);label.setTypeface(font(500));label.setGravity(Gravity.START);words.addView(label,new LinearLayout.LayoutParams(-1,-2));
        TextView under=text(detail,Look.BODY_S,quiet);under.setGravity(Gravity.START);under.setMaxLines(4);under.setPadding(0,dp(2),0,0);words.addView(under,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(0,-2,1);wp.setMarginStart(icon!=0?dp(8):0);wp.setMarginEnd(dp(6));row.addView(words,wp);
        if(picked!=null){View mark=new View(this);mark.setBackground(new RadioGlyph(on));mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);row.addView(mark,new LinearLayout.LayoutParams(dp(20),dp(20)));}
        row.setContentDescription(name+". "+detail);
        if(picked!=null)row.setStateDescription(getString(on?R.string.state_selected:R.string.state_not_selected));
        row.setAccessibilityDelegate(new View.AccessibilityDelegate(){@Override public void onInitializeAccessibilityNodeInfo(View host,android.view.accessibility.AccessibilityNodeInfo info){super.onInitializeAccessibilityNodeInfo(host,info);
            if(picked==null)info.setClassName(Button.class.getName());else{info.setClassName(android.widget.RadioButton.class.getName());info.setCheckable(true);info.setChecked(on);}}});
        row.setOnClickListener(v->{navigation++;v.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);choose.run();});
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.topMargin=dp(4);body.addView(row,rp);
    }
    /** Material 3's radio button: an outlined ring, with a filled dot inside when picked. */
    private final class RadioGlyph extends android.graphics.drawable.Drawable {
        private final boolean on;private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        RadioGlyph(boolean on){this.on=on;}
        @Override public void draw(android.graphics.Canvas canvas){android.graphics.Rect b=getBounds();float stroke=dp(2),r=Math.min(b.width(),b.height())/2f-stroke/2;
            p.setStyle(android.graphics.Paint.Style.STROKE);p.setStrokeWidth(stroke);p.setColor(on?Look.onPrimaryContainer:Look.outline);canvas.drawCircle(b.exactCenterX(),b.exactCenterY(),r,p);
            if(on){p.setStyle(android.graphics.Paint.Style.FILL);canvas.drawCircle(b.exactCenterX(),b.exactCenterY(),r-dp(4),p);}}
        @Override public void setAlpha(int alpha){p.setAlpha(alpha);}@Override public void setColorFilter(android.graphics.ColorFilter filter){p.setColorFilter(filter);}@Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
    }
    private void switchRow(String name,String detail,boolean on,int icon,Runnable toggle){
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(14),dp(8),dp(12),dp(8));row.setMinimumHeight(dp(52));
        int content=on?Look.onPrimaryContainer:WHITE,quiet=on?Look.alpha(Look.onPrimaryContainer,.8f):SECONDARY;
        row.setBackground(ripple(shape(on?Look.primaryContainer:GLASS,26)));row.setClickable(true);row.setFocusable(true);
        ImageView glyph=new ImageView(this);android.graphics.drawable.Drawable d=getDrawable(icon).mutate();d.setTint(on?Look.onPrimaryContainer:Look.primary);glyph.setImageDrawable(d);glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);row.addView(glyph,new LinearLayout.LayoutParams(dp(20),dp(20)));
        LinearLayout words=new LinearLayout(this);words.setOrientation(LinearLayout.VERTICAL);
        TextView label=text(name,Look.LABEL_M,content);label.setTypeface(font(500));label.setGravity(Gravity.START);words.addView(label,new LinearLayout.LayoutParams(-1,-2));
        TextView under=text(detail,Look.BODY_S,quiet);under.setGravity(Gravity.START);under.setMaxLines(3);under.setPadding(0,dp(2),0,0);words.addView(under,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(0,-2,1);wp.setMarginStart(dp(8));wp.setMarginEnd(dp(6));row.addView(words,wp);
        View knob=new View(this);knob.setBackground(new SwitchGlyph(on));knob.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);row.addView(knob,new LinearLayout.LayoutParams(dp(32),dp(20)));
        row.setContentDescription(name+". "+detail);row.setStateDescription(getString(on?R.string.state_on:R.string.state_off));
        row.setAccessibilityDelegate(new View.AccessibilityDelegate(){@Override public void onInitializeAccessibilityNodeInfo(View host,android.view.accessibility.AccessibilityNodeInfo info){super.onInitializeAccessibilityNodeInfo(host,info);info.setClassName(Switch.class.getName());info.setCheckable(true);info.setChecked(on);}});
        row.setOnClickListener(v->{navigation++;v.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);toggle.run();});
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.topMargin=dp(4);body.addView(row,rp);
    }
    /** Material 3's switch: a filled track with a large thumb when on, an outlined track with a small one when off. */
    private final class SwitchGlyph extends android.graphics.drawable.Drawable {
        private final boolean on;private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);private final android.graphics.RectF track=new android.graphics.RectF();
        SwitchGlyph(boolean on){this.on=on;}
        @Override public void draw(android.graphics.Canvas canvas){android.graphics.Rect b=getBounds();float h=b.height(),r=h/2,stroke=dp(2);
            track.set(b.left+stroke/2,b.top+stroke/2,b.right-stroke/2,b.bottom-stroke/2);
            if(on){p.setStyle(android.graphics.Paint.Style.FILL);p.setColor(Look.primary);canvas.drawRoundRect(track,r,r,p);p.setColor(Look.onPrimary);canvas.drawCircle(rtl()?b.left+r:b.right-r,b.top+r,r-dp(4),p);}
            else{p.setStyle(android.graphics.Paint.Style.STROKE);p.setStrokeWidth(stroke);p.setColor(Look.outline);canvas.drawRoundRect(track,r,r,p);p.setStyle(android.graphics.Paint.Style.FILL);canvas.drawCircle(rtl()?b.right-r:b.left+r,b.top+r,r-dp(6),p);}}
        @Override public void setAlpha(int alpha){p.setAlpha(alpha);}@Override public void setColorFilter(android.graphics.ColorFilter filter){p.setColorFilter(filter);}@Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
    }
    private void confirmSignOut(){
        if(!preview&&SIGN_OUT_ACTIVE.get()){title(getString(R.string.signout_busy_title));label(getString(R.string.signout_busy_text),13,SECONDARY);return;}
        title(getString(R.string.signout_title));label(getString(R.string.signout_text),13,SECONDARY);
        action(getString(R.string.action_cancel),()->{screen="settings";render();});gap(18);
        Button signOut=action(getString(R.string.signout_action),()->beginSignOut());signOut.setTextColor(Look.error);iconize(signOut,R.drawable.ic_m_logout,Look.error);
    }
    private void beginSignOut(){
        if(preview){screen="welcome";render();return;}
        if(!SIGN_OUT_ACTIVE.compareAndSet(false,true))return;
        signOutFailed=false;epoch++;polling=false;main.removeCallbacks(pollTick);clearBotCache();screen="signout_confirm";render();
        final BotAccount signingOutAccount=account;
        // Only local encrypted writes: do not queue behind HTTP, or cancel on Activity rotation.
        ReplyAlertService.forget(getApplicationContext());ProblemReport.forget(getApplicationContext());
        new Thread(()->{try{VoiceService.stop(getApplicationContext());signingOutAccount.unlink();}catch(Exception failure){signOutFailed=true;}finally{SIGN_OUT_ACTIVE.set(false);main.post(()->{if(visible&&!isDestroyed())finishSignOut();});}},"grok-local-signout").start();
    }
    private void finishSignOut(){
        main.removeCallbacks(signOutObserver);epoch++;clearBotCache();EventStream.restart();
        if(signOutFailed){safeError=getString(R.string.signout_failed);screen="account_error";render();}
        else{screen="welcome";render();loadAccount();}
    }
    private void approval(){title(getString(R.string.approval_title));label(preview?"Demo request · calendar change":getString(R.string.approval_unavailable),14,SECONDARY);
        if(preview){action(getString(R.string.approval_approve),()->{goHome();feedback("Demo only · no action sent");});action(getString(R.string.approval_deny),()->{goHome();feedback("Demo dismissed");});}
        else action(getString(R.string.action_back),()->goHome());}
    private void task(){label("Async tasks · Subagent",12,SECONDARY);title(getString(R.string.task_title));label(preview?"Demo task · a calendar change needs review":getString(R.string.task_unavailable),14,SECONDARY);
        if(preview)action("Review request",()->setPreviewScreen("approval"));action(getString(R.string.recent_title),()->{screen="recent";render();});action(getString(R.string.action_back),()->goHome());}
    private void talk(){if(botSelectionPending)return;if(historyStaging()){render();return;}if(!preview&&VoiceService.snapshot().active){renderVoice();return;}transcript.clear();transcriptLast="";micTicked=false;if(preview){demo();return;}
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            clearPendingTalk();pendingTalkIdentity=currentConversationIdentity();pendingTalkAt=android.os.SystemClock.elapsedRealtime();pendingTalkNavigation=navigation;awaitingMicrophonePermission=true;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},17);return;
        }
        // No network: say so now, instead of a long "Loading chat" that can only fail.
        if(!VoiceService.online(this)){clearPendingTalk();safeError="";screen="offline";render();return;}
        clearPendingTalk();final String callIdentity=currentConversationIdentity();if(!VoiceService.start(this)){safeError=getString(R.string.talk_unlock_first);screen="ready";render();}else{receiptIdentity=callIdentity;receiptElapsed=0;receiptSync="";receiptRefreshPending=true;historyRequest++;historyLoading=false;GrokComplicationService.called(this,selectedMetadata.optString("id",""));renderVoice();}}
    private void clearPendingTalk(){main.removeCallbacks(finishGrantedTalk);pendingTalkIdentity="";pendingTalkAt=0;pendingTalkGrantedAt=0;awaitingMicrophonePermission=false;pendingTalkGranted=false;}
    private boolean pendingTalkCurrent(){return !pendingTalkIdentity.isEmpty()&&pendingTalkIdentity.equals(currentConversationIdentity())&&pendingTalkNavigation==navigation&&android.os.SystemClock.elapsedRealtime()-pendingTalkAt<=60000&&(screen.equals("ready")||screen.equals("bots"));}
    private void resumeGrantedTalk(){
        if(!pendingTalkGranted)return;
        long now=android.os.SystemClock.elapsedRealtime();
        if(!pendingTalkCurrent()||now-pendingTalkGrantedAt>2000||VoiceService.snapshot().active){clearPendingTalk();return;}
        android.os.PowerManager power=getSystemService(android.os.PowerManager.class);android.app.KeyguardManager keyguard=getSystemService(android.app.KeyguardManager.class);
        if(visible&&hasWindowFocus()&&getWindow().getDecorView().isShown()&&power.isInteractive()&&!keyguard.isKeyguardLocked()){
            // Resume only this one explicit Talk after its permission dialog; never from onResume.
            clearPendingTalk();talk();
        }else main.postDelayed(finishGrantedTalk,100);
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){super.onRequestPermissionsResult(request,permissions,results);
        if(request==NOTIFICATIONS&&!preview){
            boolean allowed=false;for(int i=0;i<Math.min(permissions.length,results.length);i++)if(Manifest.permission.POST_NOTIFICATIONS.equals(permissions[i])&&results[i]==PackageManager.PERMISSION_GRANTED)allowed=true;
            // No means no alerts: the Settings switch shows Off until it's turned on again.
            if(!allowed){ReplyAlertService.setEnabled(this,false);alertsBlocked=screen.equals("settings");}
            else if(!alertBot.isEmpty())ReplyAlertService.watch(this,botsAccountBinding,alertBot,alertName,alertMessage);
            alertBot="";alertName="";alertMessage="";if(screen.equals("settings"))render();return;}
        if(request!=17||preview)return;
        boolean granted=false;for(int i=0;i<Math.min(permissions.length,results.length);i++)if(Manifest.permission.RECORD_AUDIO.equals(permissions[i])&&results[i]==PackageManager.PERMISSION_GRANTED)granted=true;
        if(!awaitingMicrophonePermission||!pendingTalkCurrent()){clearPendingTalk();return;}
        awaitingMicrophonePermission=false;
        if(granted){pendingTalkGranted=true;pendingTalkGrantedAt=android.os.SystemClock.elapsedRealtime();main.post(finishGrantedTalk);}
        else{clearPendingTalk();safeError=getString(R.string.talk_mic_needed);screen="ready";render();}
    }
    private void toggleMute(){if(preview){previewEpoch++;simulated=false;if(screen.equals("paused")){screen="listening";previewMuted=false;}else{previewMuted=!previewMuted;screen=previewMuted?"muted":"listening";}render();}else VoiceService.toggleMute(this);}
    private void endCall(){root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);if(preview){previewEpoch++;simulated=false;previewMuted=false;caption="";previewCalled=true;screen="ended";render();}else{boolean live=VoiceService.snapshot().liveStartedAt>0;VoiceService.stop(this);screen=live?"ended":"ready";if(live)endedAtElapsed=android.os.SystemClock.elapsedRealtime();render();}}
    private void demo(){int mine=++previewEpoch;simulated=true;previewMuted=false;previewCallStartMs=0;screen="connecting";caption="";render();String[] states={"listening","thinking","speaking","listening","thinking","speaking","listening","thinking","speaking","speaking","ended"};for(int i=0;i<states.length;i++){final int turn=i;main.postDelayed(()->{if(!visible||!preview||mine!=previewEpoch)return;screen=states[turn];if(screen.equals("ended"))previewCalled=true;if(previewCallStartMs==0&&screen.equals("listening"))previewCallStartMs=android.os.SystemClock.elapsedRealtime();caption=turn==states.length-2?"Goodbye, talk soon.":screen.equals("thinking")?"What is next on my calendar?":screen.equals("speaking")?"Your next meeting is at ten.":"";speaker=screen.equals("thinking")?"You":botName;render();},1300L+i*1400L);}}  // Listening at 1.3 s: the measured warm Talk to Listening, not faster.
    private void recover(){if(preview){setPreviewScreen("ready");}else{safeError="";accountLink="";GrokAuthCore.releaseHold();loadAccount();}}
    /** Needs attention: what Grok said, where to fix it on the phone, and a way to start over. */
    private void accountError(){
        if(accountOffline&&!preview){
            String heading=getString(R.string.account_offline_title);title(heading);label(say(safeError),14,SECONDARY);label(getString(R.string.account_offline_retrying),12,SECONDARY);gap(9);
            String detail=safeError;action(getString(R.string.action_report_problem),()->openReport(heading+": "+detail,"account_error"));
            action(getString(R.string.action_back),()->goHome());edgeAction(getString(R.string.action_try_again),()->recover());
            return;
        }
        String heading=getString(R.string.account_attention_title);title(heading);label(say(safeError),14,SECONDARY);gap(9);
        if(!accountLink.isEmpty())action(getString(R.string.action_open_on_phone),()->{screen="access_link";render();});
        if(!preview)action(getString(R.string.action_sign_in_again),()->signInAgain());
        String detail=safeError;action(getString(R.string.action_report_problem),()->openReport(heading+": "+detail,"account_error"));
        action(getString(R.string.action_back),()->goHome());edgeAction(getString(R.string.action_try_again),()->recover());
    }
    /** Where the account's access can be fixed, as a code for the phone: the watch has no browser. */
    private void accessLink(){
        android.util.DisplayMetrics screenSize=getResources().getDisplayMetrics();int tall=screenSize.heightPixels;
        TextView scan=label(getString(R.string.qr_scan),12,WHITE);scan.measure(0,0);
        ImageView code=new ImageView(this);code.setContentDescription(getString(R.string.access_qr_description));
        int size=drawDenseQr(code,accountLink,(int)(Math.min(tall,screenSize.widthPixels)*.70f));
        LinearLayout.LayoutParams at=new LinearLayout.LayoutParams(size,size);at.topMargin=Math.max(0,(tall-size)/2-dp(26)-scan.getMeasuredHeight());at.bottomMargin=Math.max(dp(8),(tall-size)/2-dp(23));
        body.addView(code,at);
        title(getString(R.string.access_title));label(say(safeError),12,SECONDARY);
        label(getString(R.string.access_text),12,SECONDARY);
        action(getString(R.string.action_back),()->{screen="account_error";render();});
    }
    /** Starts a new sign-in from Needs attention: removes this watch's sign-in, keeps the problem log. */
    private void signInAgain(){
        if(!SIGN_OUT_ACTIVE.compareAndSet(false,true))return;
        epoch++;polling=false;main.removeCallbacks(pollTick);clearBotCache();GrokAuthCore.releaseHold();accountLink="";
        ProblemReport.event(getApplicationContext(),"Account: sign in again");
        final BotAccount leaving=account;final android.content.Context app=getApplicationContext();
        ReplyAlertService.forget(app);
        new Thread(()->{boolean ok=true;
            try{VoiceService.stop(app);leaving.unlink();}catch(Exception failure){ok=false;ProblemReport.note(app,"Sign in again",failure);}
            finally{SIGN_OUT_ACTIVE.set(false);final boolean done=ok;main.post(()->{if(!visible||isDestroyed())return;EventStream.restart();
                if(done)beginLogin();else{safeError="Couldn’t remove the old sign-in. Try again, or sign out from Settings.";screen="account_error";render();}});}
        },"grok-sign-in-again").start();
    }
    private void renderVoice(){if(preview)return;VoiceService.Snapshot s=VoiceService.snapshot();String previous=screen;
        if(s.active){if(!micTicked&&!s.state.equals("Connecting")&&!s.state.equals("Ending")){micTicked=true;root.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);}botName=s.botName.isEmpty()?botName:s.botName;caption=s.caption;captionLine=s.captionLine;speaker=s.speaker;screen=s.muted?"muted":s.state.toLowerCase(java.util.Locale.ROOT);if(!isCall())screen="connecting";}
        else{safeError=s.error;screen="Call dropped".equals(s.state)?"dropped":s.error.isEmpty()?(AfterCall.shows(isCallScreen(previous),s.elapsedMs)||previous.equals("ended")?"ended":"ready"):"error";if(screen.equals("ended")&&!previous.equals("ended"))endedAtElapsed=android.os.SystemClock.elapsedRealtime();caption="";captionLine="";}
        if(isCall()&&isCallScreen(previous)&&orb!=null){
            syncCallVolume();String face=CallFace.orb(screen,s.state,false);
            orb.state(face,shownCallAccent,face.equals("speaking")?s.outputLevel:s.inputLevel);updateCallText();
        }else render();
    }
    private boolean isCallScreen(String value){return CALL_SCREENS.contains(value);}
    private interface Fetch{JSONObject run()throws Exception;}
    private interface Result{void apply(JSONObject value)throws Exception;}
    private void task(Fetch fetch,Result result){int mine=epoch,route=navigation;String where=taskPlace();worker.execute(()->{try{JSONObject value=fetch.run();main.post(()->{if(!visible||mine!=epoch||route!=navigation)return;if(VoiceService.snapshot().active){renderVoice();return;}try{result.apply(value);}catch(Exception failure){ProblemReport.note(getApplicationContext(),where,failure);showSafeError(failure);}});}catch(Exception failure){ProblemReport.note(getApplicationContext(),where,failure,ProblemReport.network(getApplicationContext()));main.post(()->{if(visible&&mine==epoch&&route==navigation){if(VoiceService.snapshot().active)renderVoice();else showSafeError(failure);}});}});}
    /** Where a background step failed, for the log: sign-in, the account or the screen it ran for. */
    private String taskPlace(){
        switch(screen){case "qr":case "welcome":return "Sign-in";case "launch":case "account_error":case "ready":return "Account";case "bots":return "Bot list";default:return "Step on "+screen;}
    }
    /**
     * The failure's own words when the app wrote them (a refusal, a paywall, a sign-in problem) and where the
     * phone can fix it; a generic line only for errors from the platform or the network stack.
     */
    private void showSafeError(){showSafeError(null);}
    private void showSafeError(Throwable failure){polling=false;main.removeCallbacks(pollTick);main.removeCallbacks(offlineRetry);
        GrokCore.Failure refused=failure instanceof GrokCore.Failure?(GrokCore.Failure)failure:null;
        accountLink=refused==null?"":refused.link;
        safeError=refused!=null&&refused.getMessage()!=null&&!refused.getMessage().isEmpty()?refused.getMessage()
            :"Couldn’t reach Grok. Check the watch’s connection, then try again.";
        // Out of reach (the watch offline, or its network switching): try again by itself, further apart each time.
        accountOffline=failure!=null&&(refused==null||GrokAuthCore.OFFLINE.equals(refused.code));
        if(accountOffline)main.postDelayed(offlineRetry,OFFLINE_RETRY_MS[Math.min(offlineRetries++,OFFLINE_RETRY_MS.length-1)]);else offlineRetries=0;
        screen="account_error";render();}
    private boolean accountResultCurrent(int route){
        if(route!=navigation)return false;
        if(VoiceService.snapshot().active){renderVoice();return false;}
        return true;
    }
    private void clearBotCache(){cancelRosterRetry();preferencesKnown=false;pickToCall=false;rosterRetries=0;clearPendingTalk();receiptIdentity="";receiptSync="";receiptElapsed=0;receiptRefreshPending=false;clearHistory();botRequest++;botsLoading=false;rosterFetchActive=false;activeRosterRequest=0;bots=new JSONArray();botPreferences=new JSONObject();botsCached=false;botsFetchedAtMs=0;lastBotRefreshAttemptElapsed=0;botsAccountBinding="";selectedMetadata=new JSONObject();botName=getString(R.string.bot_your_bot);GrokTileService.refresh(this);}
    private void acceptAccountBot(JSONObject bot){
        selectedMetadata=bot;botName=bot.optString("name",getString(R.string.bot_your_bot));
    }
    private void loadAccount(){int route=navigation;task(()->{
        JSONObject state=account.authState();
        JSONObject out=new JSONObject().put("state",state);
        if("ready".equals(state.optString("status","unlinked"))){
            // Both reads are local; run them in the same worker hop instead of bouncing through the main thread twice.
            JSONObject bot;try{bot=account.selectedBot();}catch(Exception interruptedBinding){account.pollLogin();bot=account.selectedBot();}
            JSONObject roster=account.cachedRoster();
            if(roster.optBoolean("present"))BotAvatarView.preloadPhotos(roster.optJSONArray("bots"));
            out.put("bot",bot).put("roster",roster).put("identity",accountIdentity(account.authState()));
        }
        return out;
    },value->{
        if(!accountResultCurrent(route))return;JSONObject state=value.getJSONObject("state");String status=state.optString("status","unlinked");authSummary=authSummary(state);
        if(status.equals("ready")){
            String binding=state.optString("account_key","")+"/"+state.optString("auth_generation","");
            if(!binding.equals(botsAccountBinding)){clearBotCache();botsAccountBinding=binding;}
            EventStream.expect(binding);if(visible)EventStream.add(this,live); // A new sign-in gets a stream of its own.
            if(!binding.equals(value.optString("identity")))return;
            JSONObject cached=value.getJSONObject("roster");
            if(cached.optBoolean("present")&&!freshList&&(!botsCached||cached.optLong("fetchedAtMs")>=botsFetchedAtMs)){
                bots=cached.getJSONArray("bots");botPreferences=cached.getJSONObject("preferences");botsCached=true;botsFetchedAtMs=cached.optLong("fetchedAtMs");
            }
            JSONObject bot=value.getJSONObject("bot");acceptAccountBot(bot);
            account.recoverPendingInBackground(binding,bot.optString("id"));
            // A new sign-in asks about reply alerts, then the assistant button, once each, before the Bot list.
            if(alertsSetupPending()&&!VoiceService.snapshot().active){pendingAssist=false;screen="alerts_setup";render();return;}
            if(AssistantRole.setupPending(this)&&!VoiceService.snapshot().active){pendingAssist=false;screen="button_setup";render();return;}
            if(pendingAssist){pendingAssist=false;assist(bot);return;}
            // From a reply notification: that Bot's chat, switching Bots if needed.
            String open=pendingOpenBot;pendingOpenBot="";boolean call=open.equals(pendingTalkBot);pendingTalkBot="";
            if(!open.isEmpty()&&!VoiceService.snapshot().active&&!isCall()){
                if(call){talkTo(bot,open);return;}
                if(open.equals(bot.optString("id"))){if(open.equals(pendingDraftBot))reviewPendingDraft();else{screen="ready";render();loadBotChat();}}else{screen="bots";render();chooseBot(open);}return;}
            if(bot.optString("id","").isEmpty()||screen.equals("bots"))openBotPicker();
            else if(screen.equals("settings")||screen.equals("signout_confirm")||screen.equals("microphone")||screen.equals("app_icon")||screen.equals("reader")||screen.equals("call_transcript")||screen.startsWith("compose_"))render();else if(screen.equals("ready")){render();loadBotChat();}else openBotPicker();
        }else if(status.equals("connecting")){task(()->account.pollLogin(),v->{if(accountResultCurrent(route))loadAccount();});}
        else if(status.equals("waiting")){screen="qr";render();schedulePoll();}
        else if(status.equals("unlinked")){clearBotCache();screen="welcome";render();}
        else{safeError="Sign-in needs attention. Start a new sign-in.";screen="account_error";render();}
    });}
    private void openBotPicker(){
        accountOffline=false;offlineRetries=0;main.removeCallbacks(offlineRetry);
        if(!preview&&VoiceService.snapshot().active){renderVoice();return;}
        screen="bots";render();if(!preview)refreshBots(false);
    }
    private String accountIdentity(JSONObject state){return state.optString("account_key","")+"/"+state.optString("auth_generation","");}
    private void loadBots(){rosterRetries=0;cancelRosterRetry();refreshBots(true);}
    private void refreshBots(boolean explicit){
        if(preview||botSelectionPending)return;
        if(VoiceService.snapshot().active){renderVoice();return;}
        // A tap during a background refresh shows that one running, and its result when it lands.
        if(rosterFetchActive){if(explicit){refreshShown=true;renderBotListPreservingScroll();}return;}
        long now=System.currentTimeMillis(),elapsed=android.os.SystemClock.elapsedRealtime();
        boolean fresh=botsCached&&botsFetchedAtMs>0&&now>=botsFetchedAtMs&&now-botsFetchedAtMs<BOT_REFRESH_INTERVAL_MS;
        boolean recentlyAttempted=lastBotRefreshAttemptElapsed>0&&elapsed-lastBotRefreshAttemptElapsed<BOT_REFRESH_INTERVAL_MS;
        if(!explicit&&(fresh||recentlyAttempted)){refreshPins(false);return;}
        boolean hadError=!botListError.isEmpty();
        cancelRosterRetry();lastBotRefreshAttemptElapsed=elapsed;rosterStartedElapsed=elapsed;rosterFetchActive=true;botsLoading=true;botListError="";
        if(explicit)refreshShown=true;
        if(!botsCached||hadError||explicit)renderBotListPreservingScroll();
        final int request=++botRequest;activeRosterRequest=request;final String expected=botsAccountBinding;
        rosterWorker.execute(()->{try{
            if(!expected.equals(accountIdentity(account.authState())))throw new IllegalStateException();
            JSONArray found=account.bots();JSONObject saved=account.cachedRoster();
            BotAvatarView.preloadPhotos(found);
            long took=android.os.SystemClock.elapsedRealtime()-elapsed;
            // Every load is logged; a run of them keeps one line, the latest, so failures stay in view. Where the time
            // went: setup (sign-in and the Bot's sandbox), the server's wait, and the download.
            long[] transfer=BotAccount.LAST_TRANSFER.get();
            String timing=transfer[2]<0?" in "+ProblemReport.seconds(took):", "+ProblemReport.size(transfer[2])+" in "+ProblemReport.seconds(took)
                +" (setup "+ProblemReport.seconds(Math.max(0,took-transfer[0]-transfer[1])).replace(" s","")+", server "+ProblemReport.seconds(transfer[0]).replace(" s","")+", download "+ProblemReport.seconds(transfer[1])+")";
            ProblemReport.event(getApplicationContext(),"Bot list: ok · "+found.length()+" Bots"+timing+" · "+ProblemReport.network(getApplicationContext()),"Bot list: ok");
            if(!expected.equals(accountIdentity(account.authState())))throw new IllegalStateException();
            // bots() saves the full sanitized roster before this UI callback, even if navigation changed.
            main.post(()->{if(activeRosterRequest==request)rosterFetchActive=false;applyBotRefresh(request,expected,found);if(currentBotRefresh(request,expected))botsFetchedAtMs=saved.optLong("fetchedAtMs");});
            preferencesWorker.execute(()->{try{
                if(!expected.equals(accountIdentity(account.authState())))return;
                JSONObject prefs=account.botPreferences();
                if(!expected.equals(accountIdentity(account.authState())))return;
                main.post(()->applyBotPreferences(request,expected,prefs));
            }catch(Exception optionalUnavailable){}});
        }catch(Exception failure){ProblemReport.note(getApplicationContext(),"Bot list",failure,"after "+ProblemReport.seconds(android.os.SystemClock.elapsedRealtime()-elapsed)+" · "+ProblemReport.network(getApplicationContext()));String why=ProblemReport.offline(failure)?"offline":ProblemReport.code(failure);
            GrokCore.Failure refused=failure instanceof GrokCore.Failure?(GrokCore.Failure)failure:null;
            main.post(()->{if(activeRosterRequest==request)rosterFetchActive=false;
                // A dropped stale team changed the account binding: load the account again under the new one.
                if(refused!=null&&BotAccount.TEAM_CHANGED.equals(refused.code)){if(visible&&!VoiceService.snapshot().active)loadAccount();return;}
                // Grok explained why this account can't use Bots: say so, with where to fix it.
                if(refused!=null&&!refused.link.isEmpty()&&!botsCached&&visible&&screen.equals("bots")&&!VoiceService.snapshot().active){showSafeError(refused);return;}
                applyBotRefreshFailure(request,expected,why);});}});
    }
    private boolean currentBotRefresh(int request,String expected){return request==botRequest&&!expected.isEmpty()&&expected.equals(botsAccountBinding);}
    private void applyBotRefresh(int request,String expected,JSONArray found){
        if(!currentBotRefresh(request,expected))return;
        boolean changed=!botsCached||!SameJson.same(bots,found)||!botListError.isEmpty();
        cancelRosterRetry();bots=found;botsCached=true;botsFetchedAtMs=System.currentTimeMillis();botsLoading=false;botListError="";if(changed)GrokTileService.refresh(this);
        if(changed||refreshShown)renderBotListPreservingScroll();refreshShown=false;
    }
    /** A refresh someone asked for: its end redraws the list even when nothing changed, to show "Updated just now". */
    private boolean refreshShown;
    private void applyBotPreferences(int request,String expected,JSONObject prefs){
        if(!currentBotRefresh(request,expected))return;
        boolean prefsChanged=!SameJson.same(botPreferences,prefs);
        boolean revealNoMain=!preferencesKnown&&primaryBot()==null&&bots.length()>0;
        botPreferences=prefs;preferencesKnown=true;
        if(prefsChanged)GrokTileService.refresh(this);
        if(prefsChanged||revealNoMain)renderBotListPreservingScroll();
    }
    /** why: a status or error type, shown so a screenshot of a stuck list says what failed. */
    private void applyBotRefreshFailure(int request,String expected,String why){
        if(!currentBotRefresh(request,expected))return;botsLoading=false;refreshShown=false;why=why.isEmpty()?"":" ("+why+")";
        // Keep saved rows usable. One foreground retry can recover a transient slow link.
        botListError=botsCached?"Showing saved Bots"+why:"Bots aren’t available yet"+why+". Trying again shortly.";renderBotListPreservingScroll();
        // Nothing saved yet (a first sign-in, say on a flaky connection): a few tries, further apart, before giving up.
        int allowed=botsCached?1:ROSTER_RETRY_MS.length;
        if(rosterRetries<allowed&&visible&&screen.equals("bots")){
            long delay=ROSTER_RETRY_MS[rosterRetries];rosterRetries++;rosterRetry=()->{rosterRetry=null;if(visible&&screen.equals("bots")&&currentBotRefresh(request,expected)&&!botSelectionPending&&!VoiceService.snapshot().active)refreshBots(true);};main.postDelayed(rosterRetry,delay);
        }else if(!botsCached){botListError="Bots aren’t available yet"+why+". Try again later.";renderBotListPreservingScroll();}
    }
    // A load that starts also covers any stream gap before it, so a pending gap refresh goes with the retry.
    private void cancelRosterRetry(){if(rosterRetry!=null)main.removeCallbacks(rosterRetry);rosterRetry=null;main.removeCallbacks(gapRefresh);}
    private void renderBotListPreservingScroll(){
        if(!visible||!screen.equals("bots")||VoiceService.snapshot().active)return;
        int y=currentScroll==null?0:currentScroll.getScrollY();render();final ScrollView restored=currentScroll;
        restored.post(()->{if(currentScroll==restored&&screen.equals("bots"))restored.scrollTo(0,y);});
    }
    private void chooseBot(String id){chooseBot(id,false);}
    private void chooseBot(String id,boolean startAfter){
        if(botSelectionPending)return;if(VoiceService.snapshot().active){renderVoice();return;}
        botSelectionPending=true;render();int mine=epoch,route=navigation;final long tappedAt=android.os.SystemClock.elapsedRealtime();
        worker.execute(()->{try{
            if(VoiceService.snapshot().active)throw new IllegalStateException();
            JSONObject chosen=account.chooseBot(id);
            main.post(()->{botSelectionPending=false;if(!visible||mine!=epoch)return;
                if(VoiceService.snapshot().active){renderVoice();return;}clearHistory();selectedMetadata=chosen;botName=chosen.optString("name",getString(R.string.bot_your_bot));if(screen.equals("bots")||screen.equals("ready")){goHome();if(id.equals(pendingDraftBot)&&route==navigation)reviewPendingDraft();else if(startAfter&&route==navigation&&android.os.SystemClock.elapsedRealtime()-tappedAt<=5000&&hasWindowFocus())talk();else loadBotChat();}else render();});
        }catch(Exception ignored){main.post(()->{botSelectionPending=false;if(id.equals(pendingDraftBot)){pendingDraft="";pendingDraftBot="";}if(!visible||mine!=epoch)return;
            if(VoiceService.snapshot().active){renderVoice();return;}botListError="Couldn’t switch Bots. Try again.";render();});}});
    }
    private void beginLogin(){if(preview){setPreviewScreen("qr");return;}GrokAuthCore.releaseHold();clearBotCache();epoch++;polling=false;main.removeCallbacks(pollTick);task(()->account.beginLogin(),value->{loginAttempt=value.optString("login_attempt","");screen="qr";render();schedulePoll();});}
    private void cancelLogin(){if(preview){setPreviewScreen("welcome");return;}final String attempt=loginAttempt;if(attempt.isEmpty())return;epoch++;polling=false;main.removeCallbacks(pollTick);task(()->{account.cancelLogin(attempt);return new JSONObject();},value->{screen="welcome";render();});}
    private void schedulePoll(){if(!visible||preview||!screen.equals("qr"))return;polling=true;main.removeCallbacks(pollTick);main.postDelayed(pollTick,3000);}
    private void pollLogin(){if(preview||!visible||!polling||!screen.equals("qr"))return;task(()->account.pollLogin(),value->{if("waiting".equals(value.optString("status")))schedulePoll();else{polling=false;if("ready".equals(value.optString("status"))){setAlertsSetupPending(true);AssistantRole.setSetupPending(this,true);}loadAccount();}});}
}
