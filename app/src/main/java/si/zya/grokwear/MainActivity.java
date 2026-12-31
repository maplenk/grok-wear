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
    private static final int GREEN=0xff6dd58c,ORANGE=0xffffb340;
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
    private final ExecutorService preferencesWorker=activityWorker(),readWorker=activityWorker(); // Read marks: what you have read is told even if you quit at once.
    private final ExecutorService rosterWorker=activityWorker();
    // Publish cards: their reads can be slow, and must not hold up messages or switching Bots.
    private final ExecutorService publishWorker=activityWorker();private volatile int publishRound;
    // A result that lands after onDestroy can still queue work: a retried send's answer refreshes the chat, say. The
    // workers are shut down by then, and the default policy throws RejectedExecutionException on the main thread, a crash.
    private static ExecutorService activityWorker(){return new java.util.concurrent.ThreadPoolExecutor(1,1,0,java.util.concurrent.TimeUnit.MILLISECONDS,new java.util.concurrent.LinkedBlockingQueue<>(),new java.util.concurrent.ThreadPoolExecutor.DiscardPolicy());}
    private boolean preview,previewMedia,visible,polling,simulated,scrollToEnd,fingerDown;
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
    private boolean historyLoading,historyStale,historyHasMore,chatPrependedOlder,prevChatHadMessages,previewWorking,previewHasUnread;
    private String chatUnreadBotId="";private long chatUnreadLastViewedMs;private int chatUnreadCount;private boolean chatUnreadFlag;
    private String historyError="",historyAgent="",historyAccount="";
    private Long historyBefore;
    private JSONObject historyBinding;
    private JSONArray historyEntries=new JSONArray();
    // Approval requests answered from this chat: in flight, sent (until the chat says they're settled), refused in words,
    // or ones only the phone can answer. Keyed by entry id; a new chat starts empty.
    private final java.util.Set<String> approvalsSending=new java.util.HashSet<>(),approvalsSent=new java.util.HashSet<>(),approvalsElsewhere=new java.util.HashSet<>();
    private final java.util.Map<String,String> approvalErrors=new java.util.HashMap<>();
    // Apps waiting to be published in this chat (Publishing): what Grok last said of each, reads and answers under way,
    // refusals in words, ones only the phone can answer, and how often a publish was looked at. Keyed by entry id.
    private final java.util.Map<String,JSONObject> publishStates=new java.util.HashMap<>();private final java.util.Map<String,String> publishErrors=new java.util.HashMap<>();
    private final java.util.Set<String> publishReading=new java.util.HashSet<>(),publishSending=new java.util.HashSet<>(),publishElsewhere=new java.util.HashSet<>(),publishFollowing=new java.util.HashSet<>(),publishFramed=new java.util.HashSet<>(),publishedHere=new java.util.HashSet<>(),publishUnsure=new java.util.HashSet<>();
    private final java.util.Map<String,Integer> publishReads=new java.util.HashMap<>();
    private String appLink="",appLinkName="",appLinkNote="";private int appLinkReturnY;private boolean chatMissed;
    private JSONObject termsCard,termsProposal;private String termsBot="",termsBinding="";private int termsReturnY;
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
    // Home one-Bot pager & Bot list in-place updates.
    private BotPagerView homePager;private String homeBotId="",botActionsReturnScreen="bots",botDetailsReturnScreen="bots";
    private final float[] homeFaceBounds=new float[3];private float[] pendingHomeFaceFrom;private String previewUpdate="";private boolean hasHomeFaceBounds,previewHomeList,listTouchDown,listReorderPending;private float previewDragFraction;
    private final java.util.Map<String,BotRowView> listRows=new java.util.HashMap<>();
    /** Visible face circle on Home ({centerX, centerY, diameter} px), so the call screen can start from it. */
    float[] homeFaceBounds(){return hasHomeFaceBounds?homeFaceBounds.clone():null;}
    private float[] takePendingHomeFaceFrom(){float[] out=pendingHomeFaceFrom;pendingHomeFaceFrom=null;return out;}
    // Text messages: the draft under review, this Bot's messages from the watch, and the reply watch after sending.
    private String draftMessage="",editDraft="";private final java.util.Set<String> readDue=new java.util.HashSet<>(),unseen=java.util.concurrent.ConcurrentHashMap.newKeySet();private JSONArray botMessages=new JSONArray();private boolean messageSending;private int replyChecks,readFrom;private long replyWatchSince;private String replyWatchText="";private Runnable replyWatch;
    private static final int MESSAGE_INPUT=31;
    // Live updates: the gateway's event stream while the app is open. openChat is the Bot whose chat is on
    // screen, so a reply alert stays quiet for it; a reply notification brings its Bot's chat back.
    static volatile String openChat="";private static boolean notificationsAsked;private String pendingOpenBot="",pendingDraft="",pendingDraftBot="",pendingTalkBot="",alertBot="",alertName="",alertMessage="";private long liveReadAt;
    // Settings: a refused notification permission turns Reply alerts back off and says where to allow it.
    private boolean alertsBlocked,previewAlerts=true;
    private static final int NOTIFICATIONS=18;
    // The assistant button: a call with the main Bot once the account has loaded, and its Settings switch.
    private boolean pendingAssist,previewButton,reportedFullyDrawn;private int assistNavigation;private long assistUntil;
    // pickToCall: the assistant button with no main or open Bot, so the next Bot tapped is called.
    // preferencesKnown: the account's main Bot and pins arrived, so "no main Bot" is a fact, not a gap.
    private boolean pickToCall,preferencesKnown;private long rosterStartedElapsed;private TextView loadingLine;private String reportReturnScreen="settings",reportWhere="",accountLink="",authSummary="",logId="",logUploadNote="";private boolean sendLogs,logUploading;private boolean reportByEmail=true;
    private final Runnable loadingTick=()->tickLoading();
    private final Runnable assistTalk=()->continueAssist();
    private FrameLayout root;
    private LinearLayout body;
    private BotAvatarView orb;
    private final java.util.ArrayList<BotAvatarView> avatars=new java.util.ArrayList<>();
    /** How far into its idle motion each face was when a render replaced it on the same screen, by Bot. */
    private final java.util.HashMap<String,Double> idleSeconds=new java.util.HashMap<>();
    private ScrollView currentScroll;
    private final CrownSteps crownSteps=new CrownSteps(),scrollSteps=new CrownSteps();
    private ScrollView crownGlideView;private float crownAt;private int crownTarget;private long crownFrameAt;private boolean crownFramePosted;
    /** Moves a crown glide one frame toward its target; see CrownGlide. */
    private final android.view.Choreographer.FrameCallback crownFrame=new android.view.Choreographer.FrameCallback(){public void doFrame(long now){
        crownFramePosted=false;ScrollView scroll=crownGlideView;if(scroll==null||!scroll.isAttachedToWindow()){crownGlideView=null;return;}
        crownAt=CrownGlide.step(crownAt,crownTarget,crownFrameAt<0?CrownGlide.FIRST_FRAME_NANOS:now-crownFrameAt);crownFrameAt=now;
        scroll.scrollTo(0,Math.round(crownAt));
        if(crownAt!=crownTarget){crownFramePosted=true;android.view.Choreographer.getInstance().postFrameCallback(this);}else crownGlideView=null;}};
    private boolean callStream;private int volumeControlStream=AudioManager.USE_DEFAULT_STREAM_TYPE;
    private Button qrCancel;
    // The call screen, updated in place while the call lasts, and its captions, kept across screen rebuilds.
    private CallStageView callView;private final CallStageView.State callState=new CallStageView.State();private CallVolumeArc volumeArc;private final CaptionLog captionLog=new CaptionLog();private String captionPhase="";private boolean cancelledCall;private long captionCrownAt;
    private String captionLine="",renderedScreen="";private boolean bottomAction;private int shownCallAccent=WHITE;private long shownDurationSec=-1;private String shownDurationText="";
    private final Runnable callClock=new Runnable(){public void run(){if(visible&&dimmed==null&&isCall()){updateCallText();main.postDelayed(this,1000);}}};
    private String loginAttempt="";
    private int side;
    private JSONArray bots=new JSONArray();
    private String receiptIdentity="",receiptSync="";private long receiptElapsed;
    /** When the after-call summary appeared (monotonic), so an old one gives way to the Bot page. */
    private long endedAtElapsed;
    private final AfterCall.TapGuard afterCallGuard=new AfterCall.TapGuard(android.os.SystemClock::elapsedRealtime);
    private Bitmap afterCallFade;
    private String previewSync="";
    /** Where the transcript and the reader go back to. */
    private String transcriptReturnScreen="ready",readerReturnScreen="ready";private boolean previewCalled;private boolean receiptRefreshPending;
    private JSONObject selectedMetadata=new JSONObject();private JSONObject botPreferences=new JSONObject();private boolean micTicked;
    private final Runnable voiceListener=()->{
        if(!visible||preview)return;VoiceService.Snapshot status=VoiceService.snapshot();
        if(!status.active&&!receiptIdentity.isEmpty()){receiptElapsed=status.elapsedMs;receiptSync=status.syncStatus;}
        if(status.active||isCall()||screen.equals("done")||screen.equals("error")||screen.equals("dropped"))renderVoice();
        else if(screen.equals("ready")||screen.equals("ended"))render(); // A save completion must not navigate Settings or the picker.
        if(takeOwnHistoryRefresh(status.active,historyStaging()))loadBotChat();
        if(assistUntil!=0&&!historyStaging())continueAssist();
    };
    private final Runnable pollTick=()->pollLogin();
    @Override public void onCreate(Bundle state){super.onCreate(state);ProblemReport.watchCrashes(this);BotAvatarView.preload(this);
        preview=BuildConfig.DEBUG&&getIntent().getBooleanExtra("ui_preview",false);
        // Launch-media captures: no preview label, a short demo chat per Bot. Synthetic data only.
        previewMedia=preview&&getIntent().getBooleanExtra("preview_media",false);
        if(BuildConfig.DEBUG&&getIntent().hasExtra("assist_dry_run"))getSharedPreferences("grokwear_ui",MODE_PRIVATE).edit().putBoolean("assist_dry_run",getIntent().getBooleanExtra("assist_dry_run",false)).apply();
        // Real launches show a blank frame until the saved sign-in is read, never a flash of "Sign in".
        if(!preview){LongWork.tidy(this);botName=getString(R.string.bot_your_bot);screen="launch";getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);account=new BotAccount(this);
            // A notification tap opens its Bot once; reopening from recents or after a restart doesn't replay it.
            if(state==null&&(getIntent().getFlags()&Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)==0)noteLaunch(getIntent());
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
            // Debug builds: open the selected Bot's chat once the account has loaded, with no taps. debug_bot names the
            // Bot exactly, for this and debug_send: no such Bot, and nothing is opened or sent.
            if(BuildConfig.DEBUG&&"chat".equals(getIntent().getStringExtra("debug_screen")))main.postDelayed(()->{
                if(!visible)return;if(getIntent().hasExtra("debug_bot")){JSONObject named=debugBot();android.util.Log.i("GrokWearProbe","debug_bot "+(named==null?"not found":"opened"));if(named!=null)primaryAction(named,false);return;}
                if(!selectedMetadata.optString("id").isEmpty()){screen="ready";render();loadBotChat();}
                else if(primaryBot()!=null)primaryAction(primaryBot(),false);},8000);
            // Debug builds: once that chat has loaded, show its newest entries, as a fresh reply does.
            if(BuildConfig.DEBUG&&getIntent().getBooleanExtra("debug_newest",false))main.postDelayed(()->{if(visible&&screen.equals("ready")){scrollToEnd=true;render();}},18000);
            // Debug builds: send one message to the selected Bot through the normal path, then wait for its reply.
            if(BuildConfig.DEBUG&&getIntent().hasExtra("debug_send")){final String text=getIntent().getStringExtra("debug_send");final BotAccount sending=account;
                main.postDelayed(()->{String bot=selectedMetadata.optString("id");if(bot.isEmpty()&&primaryBot()!=null)bot=primaryBot().optString("id");
                    if(getIntent().hasExtra("debug_bot")){JSONObject named=debugBot();bot=named==null?"":named.optString("id");}
                    android.util.Log.i("GrokWearProbe","debug_send bot="+(bot.isEmpty()?"none":"chosen"));if(bot.isEmpty()||text==null||text.isEmpty())return;final String target=bot;
                    worker.execute(()->{long started=android.os.SystemClock.elapsedRealtime();
                        try{sending.chooseBot(target);String id=sending.prepareMessage(text,target);JSONObject sent=sending.sendMessage(id,()->true);
                            android.util.Log.i("GrokWearProbe","send state="+sent.optString("state")+" notice="+sent.optString("notice")+" after_ms="+(android.os.SystemClock.elapsedRealtime()-started));
                            // As a normal send does: the reply alert waits for the answer.
                            if(getIntent().getBooleanExtra("debug_alert",false))main.post(()->ReplyAlertService.watch(this,botsAccountBinding,target,getIntent().getStringExtra("debug_bot"),id));
                            if("unknown".equals(sent.optString("state"))){JSONObject polled=sending.confirmMessage(id);android.util.Log.i("GrokWearProbe","confirm state="+polled.optString("state"));}
                            for(int i=0;i<40;i++){Thread.sleep(3000);JSONObject reply=sending.replyAfter(id);
                                if(reply!=null){String said=reply.optString("text");android.util.Log.i("GrokWearProbe","reply after_ms="+(android.os.SystemClock.elapsedRealtime()-started)+" text="+said.substring(0,Math.min(80,said.length())));break;}}
                        }catch(Exception failure){android.util.Log.i("GrokWearProbe","send failed: "+failure.getMessage());}});},9000);}
            String probeMethod=BuildConfig.DEBUG?getIntent().getStringExtra("backend_probe"):null;
            if(probeMethod!=null&&probeMethod.matches("(List|Get)[A-Za-z]{3,60}")){final BotAccount probing=account;final String body=getIntent().getStringExtra("probe_body");
                worker.execute(()->{try{String shape=probing.serverRosterProbe(getIntent().getStringExtra("probe_service"),probeMethod,new JSONObject(body==null?"{}":body));
                    for(int i=0;i<shape.length();i+=3000)android.util.Log.i("GrokWearProbe",probeMethod+" "+shape.substring(i,Math.min(shape.length(),i+3000)));}
                catch(Exception failure){android.util.Log.i("GrokWearProbe",probeMethod+" failed: "+failure.getMessage()+(failure instanceof GrokCore.Failure&&((GrokCore.Failure)failure).refusal!=null?" "+((GrokCore.Failure)failure).refusal.summary():""));}});}}
        side=(int)(getResources().getDisplayMetrics().widthPixels/getResources().getDisplayMetrics().density);
        if(android.os.Build.VERSION.SDK_INT>=33){modernBack=this::handleBack;getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,modernBack);}
        if(preview&&!openBotExtra(getIntent()).isEmpty())openPreviewReply(getIntent().getStringExtra("preview_bot"));
        else if(preview)setPreviewScreen(getIntent().getStringExtra("preview_screen"));else render();
    }
    /** Debug builds: the Bot whose name is exactly debug_bot, or null (also when two share it). */
    private JSONObject debugBot(){
        String name=getIntent().getStringExtra("debug_bot");JSONObject found=null;if(name==null||name.isEmpty())return null;
        for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);if(b==null||!name.equals(b.optString("name")))continue;if(found!=null)return null;found=b;}
        return found;
    }
    /** A demo reply alert was tapped: that Bot's chat with the message and the reply, as a real alert opens it. */
    private void openPreviewReply(String name){
        if(name==null||name.isEmpty()){setPreviewScreen(null);return;}
        setPreviewScreen("home_pinned");choosePreview(name);long now=System.currentTimeMillis();
        try{historyEntries.put(new JSONObject().put("id","demo-sent").put("role","user").put("text",previewDraft(name)).put("atMs",now-8000));
            historyEntries.put(new JSONObject().put("id","demo-reply").put("role","assistant").put("text",previewReply(name)).put("atMs",now-4000));}catch(Exception ignored){}
        scrollToEnd=true;render();
    }
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);
        setIntent(intent);
        // An existing real-account activity cannot be switched into screenshot mode.
        if(preview&&!openBotExtra(intent).isEmpty())openPreviewReply(intent.getStringExtra("preview_bot"));
        else if(preview){previewMedia=intent.getBooleanExtra("preview_media",false);setPreviewScreen(intent.getStringExtra("preview_screen"));}
        else noteLaunch(intent); // onResume's account load opens it.
    }
    /** What a launch asks for: a Bot to open, a typed reply to review, or a call. Only our own launches may ask (OwnLaunch). */
    private void noteLaunch(Intent intent){
        boolean ours=OwnLaunch.trusted(this,intent);
        // Debug builds: emulator tests open a Bot over adb, and noteReply lets them stand in for a notice.
        pendingOpenBot=ours||BuildConfig.DEBUG?openBotExtra(intent):"";noteReply(intent);if(ours)noteAssist(intent);
        // Perhaps a Tile or complication the version before drew: redrawn, its next tap works.
        else if(OwnLaunch.asks(intent))GrokTileService.refresh(this);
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
    /** The assistant button, through GrokAssistantSessionService, or Talk on the Tile or complication: a call with the main Bot after the account loads. */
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
    private android.content.BroadcastReceiver assistUnlock;
    private final Runnable assistTimeout=()->cancelAssist();
    private void cancelAssist(){
        assistUntil=0;main.removeCallbacks(assistTalk);main.removeCallbacks(assistTimeout);
        if(assistUnlock!=null){try{unregisterReceiver(assistUnlock);}catch(RuntimeException ignored){}assistUnlock=null;}
    }
    private void watchAssistUnlock(){
        if(assistUnlock!=null)return;
        assistUnlock=new android.content.BroadcastReceiver(){@Override public void onReceive(android.content.Context c,Intent i){main.post(assistTalk);}};
        android.content.IntentFilter filter=new android.content.IntentFilter();
        filter.addAction(Intent.ACTION_USER_PRESENT);filter.addAction(Intent.ACTION_SCREEN_ON);
        if(android.os.Build.VERSION.SDK_INT>=33)registerReceiver(assistUnlock,filter,android.content.Context.RECEIVER_NOT_EXPORTED);else registerReceiver(assistUnlock,filter);
    }
    private void continueAssist(){
        if(assistUntil==0)return;
        long now=android.os.SystemClock.elapsedRealtime();
        android.os.PowerManager power=getSystemService(android.os.PowerManager.class);android.app.KeyguardManager keyguard=getSystemService(android.app.KeyguardManager.class);
        boolean locked=keyguard!=null&&keyguard.isKeyguardLocked();
        if(navigation!=assistNavigation||now>assistUntil||VoiceService.snapshot().active||(!visible&&!locked)){cancelAssist();return;}
        // Behind the lock screen or waiting for focus/selection/staging: wake on unlock, focus, resume, or completion instead of polling at 10 Hz.
        if(locked||!visible||botSelectionPending||!screen.equals("ready")||historyStaging()||!hasWindowFocus()||power==null||!power.isInteractive()){
            if(locked||power==null||!power.isInteractive())watchAssistUnlock();
            main.removeCallbacks(assistTimeout);main.postDelayed(assistTimeout,Math.max(1,assistUntil-now));return;}
        cancelAssist();talk();
    }
    @Override public void onWindowFocusChanged(boolean hasFocus){super.onWindowFocusChanged(hasFocus);if(hasFocus&&assistUntil!=0)continueAssist();}
    private static String openBotExtra(Intent intent){String id=intent==null?null:intent.getStringExtra(ReplyAlertService.OPEN_BOT);return id==null||id.length()>512?"":id;}
    @Override protected void onResume(){super.onResume();visible=true;publishFramed.clear();rereadPublishes();ambient.resume();if(!preview)UpdateCheck.maybeCheck(this,()->{if(visible&&(isBotsScreen()||screen.equals("settings")))render();});for(BotAvatarView face:avatars){face.greet();face.running(true);}if(homePager!=null)homePager.greetAndResume();if(isCall()){main.removeCallbacks(callClock);main.post(callClock);}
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
            if(VoiceService.snapshot().active||isCall())renderVoice();else if(screen.equals("done")||screen.equals("dropped")||screen.equals("error")||screen.equals("ended"))render();else if(loads)loadAccount();
            if(assistUntil!=0)continueAssist();}
    }
    @Override protected void onPause(){ambient.pause();cancelRosterRetry();main.removeCallbacks(loadingTick);if(pendingTalkGranted)clearPendingTalk();visible=false;epoch++;historyRequest++;historyLoading=false;polling=false;main.removeCallbacks(pollTick);for(BotAvatarView face:avatars)face.running(false);if(homePager!=null)homePager.setHostVisible(false);main.removeCallbacks(callClock);if(soundLayout!=null){try{unregisterReceiver(soundLayout);}catch(RuntimeException ignored){}soundLayout=null;}
        if(!preview){VoiceService.removeListener(voiceListener);EventStream.remove(live);}String left=openChat;openChat="";ReplyAlertService.left(getApplicationContext(),left);main.removeCallbacks(liveChat);main.removeCallbacks(liveRender);super.onPause();}
    @Override protected void onStop(){ambient.stop();if(!awaitingMicrophonePermission)clearPendingTalk();super.onStop();}
    @Override public void onTrimMemory(int level){super.onTrimMemory(level);if(level>=TRIM_MEMORY_UI_HIDDEN||level==TRIM_MEMORY_RUNNING_LOW||level==TRIM_MEMORY_RUNNING_CRITICAL)BotAvatarView.trimPhotos();}
    @Override protected void onDestroy(){ambient.detach();cancelAssist();if(android.os.Build.VERSION.SDK_INT>=33&&modernBack!=null)getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(modernBack);previewEpoch++;worker.shutdownNow();preferencesWorker.shutdownNow();readWorker.shutdown();rosterWorker.shutdownNow();publishWorker.shutdownNow();main.removeCallbacksAndMessages(null);super.onDestroy();}
    // API30–32 fallback; API33+ uses the platform gesture dispatcher above.
    @SuppressWarnings("deprecation")
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Override public void onBackPressed(){if(android.os.Build.VERSION.SDK_INT<33)handleBack();}
    public void handleBack(){
        if(!preview&&SIGN_OUT_ACTIVE.get())return;
        if(AudioRouteSheet.isOpen()){AudioRouteSheet.close();return;}
        navigation++;clearPendingTalk();
        if(screen.equals("signout_confirm")){screen="settings";render();return;}
        if(screen.equals("microphone")||screen.equals("app_icon")){screen="settings";render();return;}
        if(screen.equals("alerts_setup")){finishAlertsSetup(false);return;}
        if(screen.equals("button_setup")){finishButtonSetup(false);return;}
        if(screen.equals("report")){screen=reportReturnScreen;render();return;}
        if(screen.equals("voice_settings")){leaveVoiceSettings();return;}
        if(screen.equals("bot_details")){screen=botDetailsReturnScreen;render();return;}
        if(screen.equals("bot_list")){screen="bots";render();return;}
        if(screen.equals("settings")){leaveSettings();return;}
        if(screen.equals("update")){screen=updateReturnScreen;render();return;}
        if(screen.equals("bot_actions")){closeBotActions();return;}
        if(screen.equals("call_transcript")){leaveTranscript();return;}
        if(screen.equals("reader")){closeReader();return;}
        if(screen.equals("app_link")){closeAppLink();return;}
        if(screen.equals("publish_terms")){closePublishTerms();return;}
        if(screen.equals("compose_edit")){if(draftMessage.isEmpty())answering=null;screen=draftMessage.isEmpty()?"ready":"compose_review";render();return;}
        if(screen.equals("compose_review")){if(!messageSending){draftMessage="";answering=null;screen="ready";render();}return;}
        if(isCall()){if(AudioRouteSheet.isOpen()){AudioRouteSheet.close();return;}if(callView!=null&&callView.scrolledUp()){callView.newest();return;}}
        // Media captures and Home leave from Home as the real app does.
        if(preview&&screen.equals("bots")){finish();return;}
        if(preview){previewEpoch++;simulated=false;if(isCall()){screen="ready";render();}else if(screen.equals("ready")){screen="bots";render();}else if(!screen.equals("welcome")){screen="ready";render();}else finish();return;}
        if(screen.equals("qr")){cancelLogin();return;}
        if(VoiceService.snapshot().active){moveTaskToBack(true);return;}
        if(screen.equals("ready")){openBotPicker();}else if(!screen.equals("bots")&&!screen.equals("welcome")){goHome();}else finish();
    }
    public void setPreviewScreen(String value){if(!preview||!BuildConfig.DEBUG)return;
        previewEpoch++;simulated=false;previewSaving=false;previewSync="";previewWorking=false;previewHasUnread=false;previewDragFraction=0f;previewHomeList=false;previewUpdate="";caption="";speaker="";safeError="";callView=null;
        previewAmbient=value!=null&&value.startsWith("ambient");screen=value==null?"welcome":CallPreview.apply(value,captionLog);boolean pickingOutput=screen.equals("audio_route");if(pickingOutput)screen="listening";if(screen.equals("settings")||screen.equals("signout_confirm")||screen.equals("microphone")||screen.equals("app_icon"))settingsReturnScreen="bots";previewElapsedMs=42000;if(screen.equals("done_saving")){previewSaving=true;screen="done";}if(screen.equals("ended_saving")){previewSaving=true;screen="ended";}boolean previewNoWords=screen.equals("ended_no_words");if(previewNoWords)screen="ended";if(screen.equals("ended_later")){previewSync="uncertain";screen="ended";}if(screen.equals("ended_not_saved")){previewSync="rejected";screen="ended";}if(screen.equals("ended"))endedAtElapsed=android.os.SystemClock.elapsedRealtime();previewCalled=(screen.equals("ended")&&!previewNoWords)||screen.equals("call_transcript");if(screen.equals("call_transcript"))transcriptReturnScreen="ended";if(screen.equals("completed"))screen="done";if(screen.equals("chats"))screen="recent";previewMuted=screen.equals("muted");
        if(screen.equals("speaking")&&captionLog.lines().isEmpty()){speaker=botName;caption="Your next meeting is at ten. You have time for a short walk.";}
        if(screen.equals("thinking")&&captionLog.lines().isEmpty()){speaker="You";caption="What is next on my calendar?";}
        if(screen.startsWith("voice_settings")){voiceSettings().preview(screen);screen="voice_settings";voiceReturnScreen="ready";}
        if(java.util.Set.of("bots","home_primary","home_main","home_page","home_drag","home_long_name","home_empty","home_needs_you","home_update").contains(screen))previewHome(screen);
        if(screen.equals("bot_list")||PIN_PREVIEW_SCREENS.contains(screen))previewPins(screen);
        if(screen.equals("compose_review")){draftMessage=previewMedia?previewDraft("Travel Bot"):"Use three sentences to introduce yourself";botName=previewMedia?"Travel Bot":"Wear test";}
        if(screen.equals("reader")){try{readerEntry=new JSONObject().put("role","assistant").put("atMs",System.currentTimeMillis()).put("text","**Alert:** Taipei to Tokyo one-way. The cheapest this month is **Oct 10 (Sat) NT$3,430**, NT$210 below last time (about **5.8%**), and your lowest on record.\n\nThe cheapest day moved to **Oct 10**; only 2 seats left at this fare. Your Oct 27 pick is now NT$3,980.");botName="Travel Bot";}catch(Exception ignored){}}
        if(screen.equals("ready_long")){clearHistory();long now=System.currentTimeMillis();try{historyEntries.put(new JSONObject().put("id","long-preview").put("role","assistant").put("atMs",now-120_000L).put("text","**Research Bot** has an update.\nThe first task is ready for review.\nThe second task is waiting for input.\nThe third task has a draft.\nThe fourth task is ready tomorrow.\nThe fifth task has a short note.\nThe sixth task is still working.\nThe seventh task is waiting.\nThe eighth task is complete.\nThe ninth task needs review.\nThe tenth task has a summary.\nThe final task is done."));}catch(Exception ignored){}screen="ready";}
        if(screen.equals("ready_working")){clearHistory();botName="Research Bot";long now=System.currentTimeMillis();
            try{historyEntries.put(new JSONObject().put("id","w-1").put("role","user").put("atMs",now-24*3600_000L).put("text","Check yesterday's build logs"))
                .put(new JSONObject().put("id","w-2").put("role","assistant").put("atMs",now-24*3600_000L+60_000L).put("text","All checks passed with **0 errors**."))
                .put(new JSONObject().put("id","w-3").put("role","user").put("atMs",now-25*60_000L).put("text","Summarize the release notes for 0.9"))
                .put(new JSONObject().put("id","w-4").put("role","assistant").put("atMs",now-2*60_000L).put("text","Drafting the summary now — **3 sections** ready to review."));}catch(Exception ignored){}
            previewWorking=true;previewHasUnread=true;scrollToEnd=true;screen="ready";}
        // An app ready to publish (for yourself, or for anyone), one with terms, one being published, one that's live, and its link.
        if(screen.startsWith("publish_")||screen.equals("app_link")){String which=screen;clearHistory();botName="Research Bot";long now=System.currentTimeMillis();
            try{JSONObject card=new JSONObject().put("entryId","p-3").put("bcId","demo").put("slug","orbit-clock").put("status","pending").put("atMs",now);
                historyEntries.put(new JSONObject().put("id","p-1").put("role","user").put("atMs",now-240_000L).put("text","Build an orbit clock"))
                    .put(new JSONObject().put("id","p-2").put("role","assistant").put("atMs",now-60_000L).put("text","Your **Orbit Clock** is built. Publish it when you're ready."))
                    .put(new JSONObject().put("id","p-3").put("role","publish").put("atMs",now).put("publish",card));
                JSONObject proposal=new JSONObject().put("proposalId","demo").put("slug","orbit-clock").put("status",which.equals("publish_ask")||which.equals("publish_public")?"pending":"published").put("visibility",which.equals("publish_public")?"public":"private");
                JSONObject state=new JSONObject().put("proposal",proposal);
                if(which.equals("publish_phone"))proposal.put("status","pending").put("database",true).put("phone","Agree to the terms on your phone to publish");
                if(which.equals("publish_terms_card")||which.equals("publish_terms")){
                    proposal.put("status","pending").put("visibility","team").put("team","Example").put("database",true).put("terms",new JSONObject().put("type","sample").put("version","1").put("sha256","sample").put("coversTeam",true).put("team","Example").put("markdown",
                        "## Sample publishing terms\n\n**Sample text for UI preview only — not real legal terms.**\n\n"
                        +"Before you publish an app from Grok Bot, you agree to the terms below for apps hosted on your behalf.\n\n"
                        +"### 1. Your app and content\nYou are responsible for the code, data and behavior of every app you publish, including any updates you approve later.\n\n"
                        +"- Do not publish apps that break the law, abuse other services or mislead people who open them.\n"
                        +"- Keep secrets and personal data out of files that people outside your chosen audience can reach.\n\n"
                        +"### 2. Hosting and databases\nPublished apps run on hosted infrastructure. Apps that request a database receive isolated storage subject to your plan's limits and retention rules.\n\n"
                        +"### 3. Team coverage\nWhen you agree for your team, your agreement covers apps published under that team workspace so teammates do not have to review the same version again.\n\n"
                        +"### 4. Suspension and removal\nA published app may be taken down if it violates policy or poses a security risk. See [example.com/terms](https://example.com/terms) for sample details."));
                    if(which.equals("publish_terms")){termsCard=card;termsProposal=proposal;}
                }
                if(which.equals("publish_going"))state.put("progress",new JSONObject().put("step","building"));if(which.equals("publish_live"))state.put("progress",new JSONObject().put("step","ready").put("url","https://orbit-clock.example.com"));
                publishStates.put("p-3",state);}catch(Exception ignored){}
            appLink="https://orbit-clock.example.com";appLinkName="Orbit clock";appLinkNote="";scrollToEnd=true;if(!which.equals("app_link")&&!which.equals("publish_terms"))screen="ready";}
        // A Bot's request for your OK: one with a lot to read before its buttons, and one too long for the watch.
        if(screen.startsWith("ready_approval")){clearHistory();long now=System.currentTimeMillis();StringBuilder what=new StringBuilder("Find the photos from last week, copy them to the shared folder");
            for(int i=1;i<=(screen.equals("ready_approval_long")?60:8);i++)what.append(", then check album ").append(i);what.append(", then delete the originals");
            try{JSONObject approval=Approvals.of(new JSONObject().put("id","a-1").put("kind","send-message").put("message",new JSONObject().put("type","auto-review-approval").put("approval",new JSONObject().put("requestId","r-1").put("status","pending")
                    .put("summaryCopy",new JSONObject().put("kind","shell").put("params",new JSONObject().put("description",what.toString()).put("surface","host_shell").put("workingDirectory","~/Pictures"))))),"demo");
                historyEntries.put(new JSONObject().put("id","a-1").put("role","approval").put("text",approval.getString("line")).put("atMs",now).put("approval",approval));}catch(Exception ignored){}
            scrollToEnd=true;screen="ready";}
        // A question from the Bot's phone call, open with its countdown, and one already answered.
        if(screen.equals("ready_question")){clearHistory();long now=System.currentTimeMillis();
            try{historyEntries.put(new JSONObject().put("id","q-done").put("role","question").put("text","Party of two?").put("atMs",now-60000).put("question",new JSONObject().put("entryId","q-done")
                    .put("askedBy","Luigi's Trattoria").put("prompt","Party of two?").put("deadlineAtMs",now-30000).put("resolution","submitted").put("answer","Yes, two of us")));
                historyEntries.put(new JSONObject().put("id","q-open").put("role","question").put("text","Is 7:30 OK instead of 7?").put("atMs",now).put("question",new JSONObject().put("entryId","q-open")
                    .put("askedBy","Luigi's Trattoria").put("prompt","Is 7:30 OK instead of 7?").put("deadlineAtMs",now+65000)));}catch(Exception ignored){}
            scrollToEnd=true;screen="ready";}
        if(screen.startsWith("history"))previewHistory(screen);
        render();
        if(pickingOutput)AudioRouteSheet.show(root,()->{});else AudioRouteSheet.close();
        if("captions_scrolled".equals(value)&&callView!=null){final CaptionPane pane=callView.captions();pane.post(pane::start);}
    }
    private int dp(float value){return Math.round(value*getResources().getDisplayMetrics().density);}
    // The bottom action (Talk, Send…): a whole pill sitting inside the round screen with room to spare at its corners.
    // An edge-hugging button's curved bottom reads as cut off under the Pixel Watch's domed glass. The page still
    // scrolls on behind it to the edge, fading out.
    static final float EDGE_W=.68f;static final int HERO_LIFT=6;static final int EDGE_H=EdgeScale.EDGE_H,EDGE_GAP=EdgeScale.EDGE_GAP,EDGE_CLEAR=EdgeScale.EDGE_CLEAR,EDGE_SPACE=72;
    private boolean roundScreen(){return getResources().getConfiguration().isScreenRound();}
    /** Captions unless Settings says face only; silent replies (or Match watch sound on vibrate) always show them. */
    private boolean wantCaptions(){return captionsSetting()||NativeAudio.silentReplies(this);}
    /**
     * With Match watch sound, flipping the watch's sound mid-call silences or restores the voice at once (NativeAudio),
     * so the call screen shows or hides captions to match, while it's on screen or when it comes back.
     */
    private android.content.BroadcastReceiver soundLayout;
    private void matchCallLayout(){if(!preview&&visible&&isCall()&&callView!=null)updateCallText();}
    private int edgeWidthPx(){return dp(roundScreen()?Math.min(side*EDGE_W,EdgeScale.edgeWidth(side/2f,EDGE_H,EDGE_GAP,EDGE_CLEAR)):side*EDGE_W);}
    private FrameLayout.LayoutParams edgeParams(){FrameLayout.LayoutParams ep=new FrameLayout.LayoutParams(edgeWidthPx(),dp(EDGE_H),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);ep.bottomMargin=dp(roundScreen()?EDGE_GAP:8);return ep;}
    private android.graphics.drawable.Drawable edgeShape(int color){return ripple(shape(color,EDGE_H/2f));}
    /** Lets the page scroll to the screen's edge, fading out behind the edge button. Call before adding the button. */
    private void scrollBehindEdge(){
        FrameLayout.LayoutParams sp=(FrameLayout.LayoutParams)currentScroll.getLayoutParams();sp.bottomMargin=0;currentScroll.setLayoutParams(sp);
        body.setPadding(body.getPaddingLeft(),body.getPaddingTop(),body.getPaddingRight(),body.getPaddingBottom()+dp(EDGE_SPACE));
        View scrim=new View(this);scrim.setBackground(ChatChrome.edgeFade(.2f));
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
    private AmbientCall.Screen dimmed;private boolean ambientOn,ambientLowBit,previewAmbient;
    /** Calls stay on screen, dimmed, while the wrist is down; see AmbientCall. */
    private final AmbientCall ambient=new AmbientCall(this,new AmbientCall.Listener(){
        public void ambient(boolean on,boolean lowBit){
            ambientOn=on;ambientLowBit=lowBit;if(on&&AudioRouteSheet.isOpen())AudioRouteSheet.close();
            syncAmbient();if(on||!visible)return;
            for(BotAvatarView face:avatars)face.running(true);if(isCall()){updateCallText();main.removeCallbacks(callClock);main.post(callClock);}
        }
        public void minute(){if(dimmedTime!=null)dimmedTime.invalidate();syncAmbient();}
    });
    private void render(){drawScreen();syncAmbient();}
    /** Puts the dimmed screen over a call, and over how it ended, until the wrist comes up. */
    private void syncAmbient(){
        boolean call=isCall(),over=screen.equals("ended")||screen.equals("dropped")||screen.equals("error");
        if(call)ambient.attach();else if(!ambientOn)ambient.detach();
        if(!(ambientOn||previewAmbient)||!(call||over)||root==null){for(View old:new View[]{dimmed,dimmedTime})if(old!=null&&old.getParent()!=null)((android.view.ViewGroup)old.getParent()).removeView(old);dimmed=null;dimmedTime=null;return;}
        main.removeCallbacks(callClock);for(BotAvatarView face:avatars)face.running(false);
        if(dimmed==null||dimmed.getParent()!=root){
            BotAvatarView face=new BotAvatarView(this);applyAvatar(face,botName,selectedMetadata);
            dimmed=new AmbientCall.Screen(this,side,accent(),face,ambientLowBit);root.addView(dimmed,new FrameLayout.LayoutParams(-1,-1));
            dimmedTime=new TimeArc();dimmedTime.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);root.addView(dimmedTime,new FrameLayout.LayoutParams(-1,dp(30),Gravity.TOP));
        }
        String line;
        if(over)line=getString(screen.equals("dropped")?R.string.ambient_dropped:R.string.after_call_ended);
        else{boolean muted=preview?previewMuted:VoiceService.snapshot().muted;
            switch(AmbientCall.line(callLine,muted)){case STATUS:line=callLine;break;case MUTED:line=getString(R.string.ambient_muted);break;default:line=getString(R.string.ambient_in_call);}}
        dimmed.show(botName,line);
    }
    private TimeArc dimmedTime;
    /** The call screen's status line now, also for the dimmed screen. */
    private String callLine="";
    private void drawScreen(){
        // Before the new screen is drawn, so a sign-in code is never on screen unprotected. The demo has nothing to hide.
        if(!preview)Screenshots.apply(getWindow(),Screenshots.blocked(Screenshots.allowed(this),screen));
        syncCallVolume();
        // Re-rendering the same screen (history refresh, sync status) keeps the reader's place.
        if(screen.equals("ended")&&isCallScreen(renderedScreen)){if(afterCallFade!=null&&!afterCallFade.isRecycled())afterCallFade.recycle();afterCallFade=AfterCallStage.capture(root);}
        else if(!screen.equals("ended")&&afterCallFade!=null){if(!afterCallFade.isRecycled())afterCallFade.recycle();afterCallFade=null;}
        final ChatScrollAnchor.Saved chatAnchor=screen.equals("ready")&&renderedScreen.equals("ready")?ChatScrollAnchor.capture(currentScroll,newestFirst(),dp(24),prevChatHadMessages):null;
        final boolean prependedOlder=chatPrependedOlder;chatPrependedOlder=false;
        final int keepY=currentScroll!=null&&screen.equals(renderedScreen)&&!isCall()?currentScroll.getScrollY():0;
        idleSeconds.clear();if(screen.equals(renderedScreen)){for(BotAvatarView face:avatars)if(face.botKey!=null)idleSeconds.put(face.botKey,face.idleSeconds());
            BotAvatarView homeFace=homePager==null?null:homePager.currentFace();if(homeFace!=null&&homeFace.botKey!=null)idleSeconds.put(homeFace.botKey,homeFace.idleSeconds());}
        renderedScreen=screen;bottomAction=false;
        if(!isBotsScreen())pickToCall=false;loadingLine=null;
        String chat=visible&&!preview&&screen.equals("ready")?selectedMetadata.optString("id",""):"";
        if(!chat.isEmpty()&&chat.equals(historyAgent)){long newest=0;for(int i=0;i<historyEntries.length();i++){JSONObject e=historyEntries.optJSONObject(i);if(e!=null&&!"user".equals(e.optString("role"))&&!(e.optJSONObject("question")!=null&&CallQuestions.heldBack(e.optJSONObject("question"),System.currentTimeMillis())))newest=Math.max(newest,e.optLong("atMs"));}ReplyAlertService.shown(chat,newest);}
        if(!chat.equals(openChat)){String left=openChat;openChat=chat;ReplyAlertService.left(getApplicationContext(),left);if(!chat.isEmpty())ReplyAlertService.dismiss(this,chat);}
        // Where the face is now, so the call screen can move it from there.
        final float[] faceFrom=isCall()&&callView==null?(homePager!=null?homePager.faceFromDp():pendingHomeFaceFrom!=null?takePendingHomeFaceFrom():CallStageView.faceOn(avatars)):null;
        if(!isCall())pendingHomeFaceFrom=null;
        for(BotAvatarView face:avatars)face.running(false);avatars.clear();homePager=null;listRows.clear();listTouchDown=false;listReorderPending=false;orb=null;volumeArc=null;callView=null;if(AudioRouteSheet.isOpen())AudioRouteSheet.close();main.removeCallbacks(callClock);
        dropScreenListeners();
        // Window background in AppTheme is already #000000; omitting a second opaque fill on root avoids 1x full-screen overdraw.
        palette();root=new FrameLayout(this);setContentView(root);
        if(screen.equals("launch")){currentScroll=null;body=null;return;}
        // Home one-Bot pager replaces the vertical ScrollView so paging never nests in a scroll.
        if(showHomePager()){currentScroll=null;body=null;homeStage();TimeArc time=new TimeArc();time.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);root.addView(time,new FrameLayout.LayoutParams(-1,dp(30),Gravity.TOP));return;}
        ScrollView scroll=new ScrollView(this);currentScroll=scroll;scroll.setFocusable(true);scroll.setFocusableInTouchMode(true);scroll.requestFocus();scroll.setFillViewport(true);scroll.setClipToPadding(false);scroll.setVerticalScrollBarEnabled(false);
        FrameLayout.LayoutParams sp=new FrameLayout.LayoutParams(-1,-1);sp.topMargin=dp(isCall()?(preview?27:19):30);// Pages scroll all the way to the round edge; the gap a hard bottom margin left becomes padding inside the page.
        int edgeRoom=isCall()?0:dp(isBotsScreen()?Math.round(side*.35f):screen.equals("done")?12:30);sp.bottomMargin=isCall()?dp(side*.12f+50):0;root.addView(scroll,sp);
        body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);body.setGravity(Gravity.CENTER_HORIZONTAL);body.setPadding(dp(side*.12f),dp(isCall()||screen.equals("ready")?0:3),dp(side*.12f),dp(isCall()?0:isBotsScreen()||screen.equals("done")?12:58)+edgeRoom);scroll.addView(body,new ScrollView.LayoutParams(-1,-2));
        if(isCall()){call(faceFrom);chrome(false);return;}
        // Keep chat reading position anchored across history refreshes, load-older prepends and new messages.
        if(screen.equals("ready")){
            final boolean toEnd=scrollToEnd;scrollToEnd=false;final boolean hasMsgs=historyEntries.length()>0;prevChatHadMessages=hasMsgs;
            if(toEnd||chatAnchor!=null){final ScrollView end=scroll;end.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){
                public boolean onPreDraw(){end.getViewTreeObserver().removeOnPreDrawListener(this);View chat=end.findViewWithTag("chat");
                    int max=Math.max(0,end.getChildAt(0).getHeight()-end.getHeight()),chatTop=chat==null?0:chat.getTop();
                    Integer newTop=chatAnchor==null?null:ChatScrollAnchor.findAnchorTop(end,chatAnchor.anchorId);
                    int y=ChatScrollAnchor.restore(chatAnchor,toEnd,newestFirst(),chatTop,max,newTop,hasMsgs,prependedOlder);
                    // A card that has just asked is read from its top: which app and for whom, then the buttons. Once each time you come to the chat, so nothing moves under a finger.
                    boolean newest=newestFirst();LinearLayout rows=y==(newest?Math.min(chatTop,max):max)&&!fingerDown?(LinearLayout)chat:null;
                    for(int n=rows==null?0:rows.getChildCount(),i=0;i<n;i++){View asks=rows.getChildAt(newest?i:n-1-i);if(!"publish_ask".equals(asks.getTag()))continue;
                        // Below the round edge, which would cut the first words.
                        int top=Math.max(0,chatTop+asks.getTop()-dp(26));
                        // Any of it in view; and where it was put it stays when the chat is drawn again.
                        if(top<y&&chatTop+asks.getBottom()>y&&(publishFramed.add(String.valueOf(asks.getTag(R.id.tag_entry_id)))||!toEnd&&chatAnchor!=null&&chatAnchor.scrollY==top))y=top;
                        break;}
                    end.scrollTo(0,y);return true;}});}
        }else{
            prevChatHadMessages=false;
            if(keepY>0){final ScrollView restored=scroll;restored.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){
                public boolean onPreDraw(){restored.getViewTreeObserver().removeOnPreDrawListener(this);restored.scrollTo(0,keepY);return true;}});}
        }
        switch(screen){
            case "welcome":welcome();break;
            case "qr":qr();break;
            case "bots":case "bot_list":botList();break;
            case "bot_actions":if(actionsBot==null){screen=botActionsReturnScreen;botList();}else botActions();break;
            case "reader":reader();break;
            case "app_link":if(appLink.isEmpty())main.post(()->{if(screen.equals("app_link")){screen="ready";render();}});else appLink();break;
            case "publish_terms":if(!termsReady())main.post(()->{if(screen.equals("publish_terms")){clearPublishTerms();screen="ready";render();}});else publishTerms();break;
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
            case "voice_settings":wideList();voiceSettings().render(selectedMetadata);break;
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
        TimeArc(){super(MainActivity.this);paint.setTypeface(font(500));paint.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,13,getResources().getDisplayMetrics()));if(isCall())paint.setTextSize(dp(13)*Math.min(getResources().getConfiguration().fontScale,RoundStage.CALL_CLOCK_MAX_SCALE));paint.setColor(WHITE);paint.setTextAlign(android.graphics.Paint.Align.CENTER);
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
        // valueOf: with a plain int here, Java unboxes the other side too and a label without an icon crashes.
        Integer resolved=icon!=0?Integer.valueOf(icon):actionIcon(value);if(resolved!=null)iconize(b,resolved,Look.primary);return b;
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
            face.configure(true,name,null,null,null);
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
    private boolean isBotsScreen(){return screen.equals("bots")||screen.equals("bot_list");}
    /** Settings → Home shows: one Bot per page (default) or the Bot list. */
    private boolean homeShowsList(){if(preview)return previewHomeList;try{return getSharedPreferences("grokwear_ui",MODE_PRIVATE).getBoolean("home_shows_list",false);}catch(RuntimeException unavailable){return false;}}
    private void setHomeShowsList(boolean list){if(preview){previewHomeList=list;return;}try{getSharedPreferences("grokwear_ui",MODE_PRIVATE).edit().putBoolean("home_shows_list",list).apply();}catch(RuntimeException ignored){}}
    private java.util.List<JSONObject> homePages(){return BotPages.order(bots,botPreferences,uiSet(HIDDEN_BOTS));}
    private boolean showHomePager(){return screen.equals("bots")&&!homeShowsList()&&!pickToCall&&!homePages().isEmpty();}
    private java.util.List<JSONObject> orderedBots(){java.util.ArrayList<JSONObject> pinned=new java.util.ArrayList<>(),rest=new java.util.ArrayList<>();java.util.HashSet<String> added=new java.util.HashSet<>();JSONArray pins=botPreferences.optJSONArray("pinnedAgentIds");if(pins!=null)for(int p=0;p<pins.length();p++)for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);if(b!=null&&pins.optString(p).equals(b.optString("id"))&&added.add(b.optString("id")))pinned.add(b);}for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);if(b!=null&&added.add(b.optString("id")))rest.add(b);}pinned.addAll(BotPages.byActivity(rest));return pinned;}
    private JSONObject primaryBot(){String id=botPreferences.optString("mainAgentId","");if(id.isEmpty())return null;for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);if(b!=null&&id.equals(b.optString("id")))return b;}return null;}
    private boolean compactHero(){return side<200;}
    private JSONObject previewBot(String name,String message,boolean unread){try{return new JSONObject().put("id","preview-"+name.toLowerCase(java.util.Locale.ROOT).replace(' ','-')).put("name",name).put("lastMessagePreview",message).put("hasUnread",unread).put("isRunning",!unread);}catch(Exception impossible){return new JSONObject();}}
    // The Talk label is larger; given as a size, not read from the text, so a translated label keeps it.
    private void styleTalk(Button talk){styleTalk(talk,getString(R.string.action_talk),15);}
    private void styleTalk(Button talk,String label){styleTalk(talk,label,12);}
    private void styleTalk(Button talk,String label,int size){talk.setText(label);talk.setTextSize(size);talk.setCompoundDrawablesRelativeWithIntrinsicBounds(new VoiceGlyph(),null,null,null);talk.setCompoundDrawablePadding(dp(6));oneLine(talk,true);int inset=Math.max(dp(8),(edgeWidthPx()-dp(26)-dp(8)-(int)Math.ceil(talk.getPaint().measureText(label)))/2);talk.setPadding(inset,dp(6),inset,dp(6));}
    private void primaryAction(JSONObject bot,boolean start){String id=bot.optString("id","");if(!id.isEmpty())homeBotId=id;if(preview){choosePreview(bot.optString("name"));if(start)talk();}else chooseBot(id,start);}
    /** Home screen: one Bot per vertical page, static round controls, Bot-coloured glow. */
    private void homeStage(){
        BotPagerView pager=new BotPagerView(this);homePager=pager;
        pager.setPreview(preview);
        pager.setInitialIdleSeconds(idleSeconds);
        pager.setControlsEnabled(!historyStaging()&&!botSelectionPending);
        pager.setHostVisible(visible);
        pager.setCallbacks(new BotPagerView.Callbacks(){
            @Override public void onPageChanged(JSONObject bot){homeBotId=bot.optString("id","");}
            @Override public void onOpenChat(JSONObject bot){navigation++;primaryAction(bot,false);}
            @Override public void onCall(JSONObject bot){
                hasHomeFaceBounds=pager.faceBounds(homeFaceBounds);
                pendingHomeFaceFrom=pager.faceFromDp();
                navigation++;
                String id=bot.optString("id","");
                if(!id.isEmpty())homeBotId=id;
                acceptAccountBot(bot);
                if(preview){clearHistory();talk();}
                else chooseBot(id,true);
            }
            @Override public void onOpenList(){navigation++;screen="bot_list";render();}
            @Override public void onOpenSettings(JSONObject bot){
                navigation++;
                String id=bot.optString("id","");if(!id.isEmpty())homeBotId=id;
                acceptAccountBot(bot);
                openSettings();
            }
        });
        pager.setUpdate(updateOut());
        pager.setPages(homePages(),bots,botPreferences,uiSet(HIDDEN_BOTS),homeBotId);
        if(preview&&previewDragFraction!=0f)pager.setPreviewDrag(previewDragFraction);
        root.addView(pager,new FrameLayout.LayoutParams(-1,-1));
    }
    private void botList(){
        wideList();title(getString(R.string.bots_title));
        JSONObject primary=primaryBot();java.util.List<JSONObject> pinned=pinnedBots(primary);
        if(!pinned.isEmpty())markPinHintDone();
        String update=preview?"":UpdateCheck.available(this);
        if(!update.isEmpty())action(getString(R.string.settings_update_available,update),()->openUpdate(screen));
        if(pickToCall)label(getString(R.string.bots_choose_to_call),12,WHITE);
        else if(!preview&&preferencesKnown&&bots.length()>0&&primary==null)label(getString(R.string.bots_no_main),12,SECONDARY);
        if(primary!=null)botChip(primary.optString("name",getString(R.string.bot_unnamed)),BLUE,()->primaryAction(primary,pickToCall),primary);
        boolean showHint=pinned.isEmpty()&&!pinHintDone()&&(preview||botsCached)&&bots.length()>0;
        if(showHint){TextView line=text(getString(R.string.bots_pin_hint),12,SECONDARY);line.setCompoundDrawablesRelativeWithIntrinsicBounds(new PinGlyph(SECONDARY,12,false,false),null,null,null);line.setCompoundDrawablePadding(dp(4));LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-2,dp(18));hp.gravity=Gravity.CENTER_HORIZONTAL;hp.topMargin=dp(6);hp.bottomMargin=dp(2);body.addView(line,hp);}
        if(!pinned.isEmpty()){gap(4);pinnedGrid(pinned);}
        if(botsLoading&&!botsCached){loadingLine=label(loadingText(),12,SECONDARY);main.removeCallbacks(loadingTick);main.postDelayed(loadingTick,1000);}if(botSelectionPending)label(getString(R.string.bots_switching),12,SECONDARY);
        if(bots.length()==0&&!botsCached&&!selectedMetadata.optString("id","").isEmpty())botChip(botName,BLUE,()->chooseBot(selectedMetadata.optString("id")),selectedMetadata);
        else{java.util.List<GrokCore.SectionGroup> groups=sectionGroups(primary,pinned);
            if(groups==null){java.util.HashSet<String> shown=new java.util.HashSet<>();if(primary!=null)shown.add(primary.optString("id"));for(JSONObject bot:pinned)shown.add(bot.optString("id"));
                java.util.ArrayList<JSONObject> rest=new java.util.ArrayList<>();for(JSONObject bot:orderedBots())if(!shown.contains(bot.optString("id")))rest.add(bot);
                groups=java.util.Collections.singletonList(new GrokCore.SectionGroup(primary!=null||!pinned.isEmpty()?getString(R.string.bots_title):null,"bots",rest));}
            GrokCore.Shelf shelf=GrokCore.shelve(groups,BotPages.effectiveHidden(bots,uiSet(HIDDEN_BOTS)));java.util.Set<String> folds=uiSet(FOLDED_SECTIONS);
            for(GrokCore.SectionGroup group:shelf.listed){String key="section:"+group.id;boolean folded=group.name!=null&&folds.contains(key);
                if(group.name!=null)sectionHeading(sectionName(group.name),folded,group.bots.size(),()->{toggleUiSet(FOLDED_SECTIONS,key);renderBotListPreservingScroll();});
                if(!folded)for(JSONObject bot:group.bots)botChip(bot.optString("name",getString(R.string.bot_unnamed)),BLUE,()->primaryAction(bot,pickToCall),bot);}
            // Hidden Bots (watch-hidden or hiddenFromSidebar) stay one tap away, folded at the end.
            if(!shelf.hidden.isEmpty()){sectionHeading(getString(R.string.bots_hidden),!hiddenExpanded,shelf.hidden.size(),()->{hiddenExpanded=!hiddenExpanded;renderBotListPreservingScroll();});
                if(hiddenExpanded)for(JSONObject bot:shelf.hidden)botChip(bot.optString("name",getString(R.string.bot_unnamed)),BLUE,()->primaryAction(bot,pickToCall),bot);}}
        if(!botListError.isEmpty())label(say(botListError),12,SECONDARY);if(botsCached||!botsLoading){if(bots.length()==0&&botListError.isEmpty())label(getString(R.string.bots_none),14,SECONDARY);
            // A refresh of a saved list shows that it's running and when the list last arrived, even when nothing changed.
            if(botsCached&&botsLoading){Button busy=action(getString(R.string.action_refreshing),()->{});busy.setEnabled(false);}else action(getString(botsCached?R.string.action_refresh:R.string.action_try_again),()->loadBots());
            if(botsCached&&!botsLoading&&botsFetchedAtMs>0&&botListError.isEmpty())label(getString(R.string.bots_updated,agoText(botsFetchedAtMs)),11,SECONDARY);}
        // The report summary stays English: it goes to the maintainer.
        if(!preview&&!botListError.isEmpty()){action(getString(R.string.action_report_problem),()->openReport("Bot list: "+botListError,screen));action(getString(R.string.action_details),()->{botDetailsReturnScreen=screen;screen="bot_details";render();});}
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
    private String updateOut(){return preview?previewUpdate:UpdateCheck.available(this);}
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
        BotRowView row=new BotRowView(this,preview);
        String id=metadata==null?"":metadata.optString("id","");
        boolean selected=preview?name.equals(botName):!selectedMetadata.optString("id","").isEmpty()&&id.equals(selectedMetadata.optString("id"));
        row.bind(name,metadata,isPrimaryId(id),selected,!botSelectionPending);
        row.hitRow.setOnClickListener(v->{navigation++;action.run();});
        if(metadata!=null&&!id.isEmpty()&&!isPrimaryId(id))row.hitRow.setOnLongClickListener(v->{openBotActions(metadata);return true;});
        if(!id.isEmpty())listRows.put(id,row);
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.topMargin=dp(6);body.addView(row.hitRow,rp);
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
        if(count<=0)return statusDot(0xff1084fe,0xff1084fe);
        TextView badge=text(count>99?"99+":Integer.toString(count),11,0xff101012);badge.setTypeface(font(600));badge.setMinWidth(dp(18));badge.setPadding(dp(5),0,dp(5),0);badge.setBackground(shape(0xff1084fe,9));badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);return badge;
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
        botActionsReturnScreen=screen.equals("bot_list")?"bot_list":"bots";
        homeScrollY=currentScroll==null?0:currentScroll.getScrollY();actionsBot=bot;navigation++;screen="bot_actions";render();
    }
    private void closeBotActions(){
        actionsBot=null;final String back=botActionsReturnScreen;screen=back;render();final ScrollView restored=currentScroll;final int y=homeScrollY;
        if(restored!=null)restored.post(()->{if(currentScroll==restored&&screen.equals(back))restored.scrollTo(0,y);});
    }
    /** Long-press sheet: Pin or Unpin, Call, Open chat. */
    private void botActions(){
        JSONObject bot=actionsBot;String name=bot.optString("name",getString(R.string.bot_unnamed));
        BotAvatarView face=newAvatar(name,bot);face.state("ready",BLUE,0);face.running(visible);avatars.add(face);face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);body.addView(face,new LinearLayout.LayoutParams(dp(48),dp(48)));gap(2);
        TextView title=label(name,15,WHITE);title.setTypeface(font(500));oneLine(title,true);gap(2);
        View[] pin=pinViews(bot,true);if(pin[0]!=null)body.addView(pin[0],new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,dp(48));pp.topMargin=dp(6);body.addView(pin[1],pp);
        Button call=action(getString(R.string.action_call),()->{actionsBot=null;screen=botActionsReturnScreen;primaryAction(bot,true);});styleTalk(call,getString(R.string.action_call),15);call.setTextColor(Look.onPrimary);call.setBackground(shape(Look.primary,26));call.setContentDescription(getString(R.string.bot_call_description,name));
        action(getString(R.string.action_open_chat),()->{actionsBot=null;screen=botActionsReturnScreen;primaryAction(bot,false);});
        // Only list Bots can be hidden: the Primary and pinned ones sit above the list. A hidden Bot can always come back.
        String id=bot.optString("id","");boolean hidden=uiSet(HIDDEN_BOTS).contains(id);JSONObject primary=primaryBot();
        if(!id.isEmpty()&&(hidden||!isPinned(id)&&(primary==null||!id.equals(primary.optString("id"))))){
            Button hide=action(getString(hidden?R.string.bot_show:R.string.bot_hide),hidden?R.drawable.ic_m_visibility:R.drawable.ic_m_visibility_off,()->{
                toggleUiSet(HIDDEN_BOTS,id);NeedsFace.refresh(this);root.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);closeBotActions();});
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
    private void rerenderPins(){if(visible&&(isBotsScreen()||PIN_RERENDER_SCREENS.contains(screen))&&(preview||!VoiceService.snapshot().active)){if(screen.equals("bots")&&homePager!=null)refreshHomePagerInPlace();else render();}}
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
    private void previewHome(String value){
        try{
            if(value.equals("home_empty")){
                bots=new JSONArray();botPreferences=new JSONObject();botsCached=true;botsLoading=false;botListError="";homeBotId="";screen="bots";return;
            }
            previewPins("home_pinned");
            if(value.equals("home_update"))previewUpdate="99.0.0";
            botsCached=true;botsLoading=false;botListError="";
            if(value.equals("home_long_name")){
                JSONObject longBot=new JSONObject().put("id","preview-long-name").put("name","Quarterly Financial Operations Assistant").put("avatarShape","hex").put("avatarColor","cyan").put("isRunning",true);
                JSONArray withLong=new JSONArray().put(longBot);
                for(int i=0;i<bots.length();i++)withLong.put(bots.get(i));
                bots=withLong;botPreferences=new JSONObject();homeBotId="preview-long-name";screen="bots";return;
            }
            if(value.equals("bots")){
                // Plain Home without awaiting Bots so default state has no amber dot.
                for(int i=0;i<bots.length();i++)bots.getJSONObject(i).remove("awaiting");
                botPreferences=new JSONObject();homeBotId="preview-primary";screen="bots";return;
            }
            if(value.equals("home_primary")||value.equals("home_main")){
                for(int i=0;i<bots.length();i++)bots.getJSONObject(i).remove("awaiting");
                JSONArray pins=new JSONArray().put("preview-primary").put(bots.getJSONObject(1).getString("id")).put(bots.getJSONObject(4).getString("id")).put(bots.getJSONObject(3).getString("id"));
                botPreferences.put("pinnedAgentIds",pins);
                homeBotId="preview-primary";screen="bots";return;
            }
            if(value.equals("home_needs_you")){
                // Main Bot with star, while another visible Bot (Release Bot) is awaiting -> 9 dp amber dot on List button (01-home.png).
                for(int i=0;i<bots.length();i++)bots.getJSONObject(i).remove("awaiting");
                bots.getJSONObject(4).put("awaiting",true);
                JSONArray pins=new JSONArray().put("preview-primary").put(bots.getJSONObject(1).getString("id")).put(bots.getJSONObject(4).getString("id")).put(bots.getJSONObject(3).getString("id"));
                botPreferences.put("pinnedAgentIds",pins);
                homeBotId="preview-primary";screen="bots";return;
            }
            if(value.equals("home_page")){
                for(int i=0;i<bots.length();i++)bots.getJSONObject(i).remove("awaiting");
                JSONObject research=bots.getJSONObject(1);research.put("isRunning",true);
                homeBotId=research.getString("id");screen="bots";return;
            }
            if(value.equals("home_drag")){
                // Browsing mid-drag between two vividly contrasting pinned Bots: cyan Release Bot -> orange Research Bot (02-browse.png).
                for(int i=0;i<bots.length();i++)bots.getJSONObject(i).remove("awaiting");
                JSONArray pins=new JSONArray().put("preview-primary").put(bots.getJSONObject(4).getString("id")).put(bots.getJSONObject(1).getString("id")).put(bots.getJSONObject(2).getString("id"));
                botPreferences.put("pinnedAgentIds",pins);
                homeBotId=bots.getJSONObject(4).getString("id");previewDragFraction=.26f;screen="bots";return;
            }
            screen="bots";
        }catch(Exception ignored){screen="bots";}
    }
    private void previewPins(String value){
        try{long now=System.currentTimeMillis();
            bots=new JSONArray().put(new JSONObject().put("id","preview-primary").put("name","Main Bot").put("lastMessagePreview","Ready when you are").put("lastActivityAt",now));
            String[] names={"Research Bot","Travel Bot","Inbox Bot","Release Bot","Notes Bot","Fitness Bot","Budget Bot","Reading Bot","Garden Bot","Music Bot","Recipe Bot"};
            String[] lines={"3 new papers summarised","Tokyo fare dropped to NT$3,430","","Build 0.4.1 passed all checks","Saved your meeting notes","10,000 steps today","October spending is under plan","","Time to water the tomatoes","New playlist for your run","Dinner idea: miso salmon"};
            for(int i=0;i<names.length;i++){JSONObject b=previewBot(names[i],previewMedia&&!lines[i].isEmpty()?lines[i]:"Latest update from "+names[i],i==1||i==6).put("isRunning",i==2||i==7).put("lastActivityAt",now-(i+1)*60_000L);
                if(i==0)b.put("awaiting",false);if(i==3)b.put("awaiting",true);if(i==1)b.put("unreadCount",3);if(i==6)b.put("unreadCount",12);if(i==8&&!previewMedia){b.remove("lastMessagePreview");b.put("title","Platform ops");}bots.put(b);}
            JSONArray pins=new JSONArray().put("preview-primary");int count=value.equals("home_overflow")?11:value.equals("home_pinned")||value.equals("bot_pinned")||value.equals("home_sections")||value.equals("bot_list")?4:0;
            for(int i=0;i<count;i++)pins.put(bots.getJSONObject(i+1).getString("id"));
            botPreferences=new JSONObject().put("mainAgentId","preview-primary").put("pinnedAgentIds",pins);
            // Two desktop sections; the Bots in neither land in Other Bots.
            if(value.equals("home_sections")||value.equals("bot_list"))botPreferences.put("sections",new JSONArray()
                .put(new JSONObject().put("id","preview-work").put("name","Work").put("agentIds",new JSONArray().put(bots.getJSONObject(5).getString("id")).put(bots.getJSONObject(7).getString("id"))))
                .put(new JSONObject().put("id","preview-home").put("name","Home").put("agentIds",new JSONArray().put(bots.getJSONObject(9).getString("id")).put(bots.getJSONObject(11).getString("id")).put(bots.getJSONObject(6).getString("id")))));
            pinErrorId="";pinSavingId="";pinsFullAt=-1;pinGridExpanded=false;actionsBot=null;botsCached=true;botsLoading=false;botListError="";
            if(value.equals("home_pinned")||value.equals("bot_list")){botName="Travel Bot";screen="bot_list";}
            else if(value.equals("home_overflow")||value.equals("home_sections"))screen="bot_list";
            else if(value.equals("bot_pinned")){botName="Research Bot";screen="ready";}
            else{actionsBot=bots.getJSONObject(1);botActionsReturnScreen="bot_list";screen="bot_actions";if(value.equals("pin_error"))pinErrorId=actionsBot.getString("id");if(value.equals("pins_full"))pinsFullAt=0;}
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
        face.botKey=id.isEmpty()?"name:"+name:id;
        Double before=idleSeconds.get(face.botKey);if(before!=null)face.continueIdle(before);
        String shape=!preview&&!id.isEmpty()?AvatarPolicy.shape(metadata):null;
        String color=!preview&&!id.isEmpty()?AvatarPolicy.color(metadata):null;
        String photo=!preview&&metadata!=null&&metadata.has("avatarDataUrl")?metadata.optString("avatarDataUrl",""):null;
        face.configure(preview,name,shape,color,photo);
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
        FrameLayout.LayoutParams sp=(FrameLayout.LayoutParams)currentScroll.getLayoutParams();sp.topMargin=0;sp.bottomMargin=0;currentScroll.setLayoutParams(sp);
        body.setPadding(0,0,0,dp(ChatChrome.BOTTOM_ROOM_DP));
        int botColor=accent();
        BotAvatarView face=newAvatar(botName,selectedMetadata);face.state(screen.equals("done")?"done":"ready",botColor,0);face.running(visible);avatars.add(face);
        JSONObject pinBot=currentPinBot();View[] pin=pinBot==null?null:pinViews(pinBot,false);
        Button botsNav=compact(getString(R.string.bots_title),R.drawable.ic_m_list,()->openBotPicker());botsNav.setMinimumHeight(dp(48));
        Button settingsNav=compact("",R.drawable.ic_m_settings,()->openSettings());settingsNav.setContentDescription(getString(R.string.settings_title));settingsNav.setMinimumHeight(dp(48));
        ChatChrome.addHeader(this,body,side,getResources().getConfiguration().fontScale,face,botName,botColor,pin,botsNav,settingsNav);
        LinearLayout chat=new LinearLayout(this);chat.setOrientation(LinearLayout.VERTICAL);chat.setPadding(dp(side*.08f),dp(4),dp(side*.08f),0);chat.setTag("chat");chat.setContentDescription(getString(R.string.ready_chat));body.addView(chat,new LinearLayout.LayoutParams(-1,-2));body=chat;
        if(historyLoading&&historyEntries.length()==0)label(getString(R.string.history_loading),12,SECONDARY);if(historyStale)label(getString(R.string.history_stale),12,SECONDARY);if(!historyError.isEmpty())label(historyError,12,SECONDARY);
        if(historyEntries.length()==0&&!historyLoading)label(getString(preview?R.string.ready_preview_excerpt:R.string.ready_no_messages),12,SECONDARY);
        boolean newest=newestFirst();int count=historyEntries.length();
        boolean[] timeBreaks=ChatTimeline.timeLineBreaks(historyEntries,java.time.ZoneId.systemDefault());
        int unreadAt=preview?(previewHasUnread?Math.max(0,count-1):-1):ChatTimeline.firstUnreadIndex(historyEntries,chatUnreadLastViewedMs,chatUnreadCount,chatUnreadFlag);
        long nowMs=System.currentTimeMillis();java.time.ZoneId zone=java.time.ZoneId.systemDefault();java.util.Locale locale=java.util.Locale.getDefault();boolean is24=android.text.format.DateFormat.is24HourFormat(this);
        String todayWord=getString(R.string.chat_time_today),yesterdayWord=getString(R.string.chat_time_yesterday);
        boolean isWorking=preview?previewWorking:working(selectedMetadata);
        // Grok's usage-limit notice takes the delivery line of the message it answers, else sits at the chat's newest end.
        JSONObject usage=usageTray();int newestEnd=body.getChildCount();
        // Newest first: typing dots and messages still sending come first, then the chat from its newest message back.
        if(newest&&isWorking)ChatChrome.addTypingBubble(this,chat,botColor,bubbleRadii(false));
        boolean noticed=newest&&outgoingBubbles(usage);
        for(int k=0;k<count;k++){
            int idx=newest?count-1-k:k;JSONObject e=historyEntries.optJSONObject(idx);if(e==null)continue;
            if(!newest&&idx==unreadAt)ChatChrome.addNewMessagesDivider(this,chat,botColor);
            if(timeBreaks[idx])ChatChrome.addTimeLine(this,chat,ChatTimeline.format(e.optLong("atMs",0),nowMs,zone,locale,is24,todayWord,yesterdayWord));
            int before=chat.getChildCount();
            if(e.has("approval"))approvalCard(e.optJSONObject("approval"));else if(e.has("call"))phoneCallCard(e.optJSONObject("call"));else if(e.has("question"))questionCard(e.optJSONObject("question"));
            else if(e.has("widget"))widgetCard(e,Widgets.movedOn(historyEntries,idx));else if(e.has("publish"))publishCard(e.optJSONObject("publish"));else if(e.has("phoneTool"))phoneToolCard();else chatBubble(e);
            String eid=e.optString("id","");if(!eid.isEmpty()&&chat.getChildCount()>before)chat.getChildAt(before).setTag(R.id.tag_entry_id,eid);
            if(newest&&idx==unreadAt)ChatChrome.addNewMessagesDivider(this,chat,botColor);
        }
        if(!newest)noticed=outgoingBubbles(usage);
        if(!newest&&isWorking)ChatChrome.addTypingBubble(this,chat,botColor,bubbleRadii(false));
        if(usage!=null&&!noticed)usageNotice(usage,newest?newestEnd:body.getChildCount(),false);
        if(historyHasMore&&historyPages<5){Button older=action(getString(R.string.ready_load_older),()->loadHistory(true));older.setEnabled(!historyLoading);}
        if(screen.equals("done")||(!preview&&hasCurrentReceipt()&&receiptElapsed>0)){long ms=preview?102000:receiptElapsed;label(getString(R.string.ready_voice_chat,duration(ms)),12,SECONDARY);}
        if(CallTranscript.hasWords(lastCallHere()))action(getString(R.string.action_last_call),R.drawable.ic_m_history,()->openTranscript());
        String sync=preview?(previewSaving?"Saving shared history":""):hasCurrentReceipt()?receiptSync:"";if(!sync.isEmpty())label(syncText(sync),12,SECONDARY);
        if(!safeError.isEmpty())label(say(safeError),12,Look.error);
        boolean canMessage=(preview||!selectedMetadata.optString("id","").isEmpty())&&!messageSending&&!botSelectionPending;
        boolean canCall=!historyStaging()&&!botSelectionPending;
        ChatChrome.addDock(this,root,side,roundScreen(),botName,canMessage,canCall,()->composeMessage(),()->talk());
        bottomAction=true;
    }
    private void chatBubble(JSONObject entry){
        String raw=entry.optString("text");MessageText.Styled styled=MessageText.styled(raw);String who=entry.optString("role").equals("user")?getString(R.string.speaker_you):botName;
        boolean mine=entry.optString("role").equals("user");int botColor=accent(),stroke=Math.max(1,dp(1));
        int fill=mine?PagesLook.userBubbleFill(botColor):PagesLook.botBubbleFill();
        int rim=mine?PagesLook.userBubbleRim(botColor):PagesLook.botBubbleRim();
        int ink=mine?PagesLook.userBubbleText():Look.onSurface;
        TextView bubble=label("",13.5f,ink);bubble.setText(rich(styled));bubble.setTag("chat_message");bubble.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);bubble.setLineSpacing(0,1.22f);bubble.setMaxLines(4);bubble.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bubble.setContentDescription(getString(R.string.message_read_description,who,styled.text));bubble.setFocusable(true);bubble.setClickable(true);bubble.setMinHeight(dp(44));
        // A tap opens the whole message full screen, in larger text, scrolled with the crown.
        bubble.setOnClickListener(v->{navigation++;readerEntry=entry;readerReturnY=currentScroll==null?0:currentScroll.getScrollY();readerReturnScreen=screen.equals("call_transcript")?"call_transcript":"ready";screen="reader";render();});
        bubble.setPadding(dp(12),dp(9),dp(12),dp(9));
        bubble.setBackground(PagesLook.bubble(fill,rim,bubbleRadii(mine),stroke));bubble.setMaxWidth(dp(side*.84f*.9f));
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-2,-2);bp.gravity=mine?Gravity.END:Gravity.START;bp.topMargin=dp(6);bubble.setLayoutParams(bp);
    }
    /** The app's language reads right to left (Arabic, Hebrew, Urdu), so rows and arrows are mirrored. */
    private boolean rtl(){return getResources().getConfiguration().getLayoutDirection()==View.LAYOUT_DIRECTION_RTL;}
    /** Corner radii for a speech bubble: round corners with a tighter tail on the sender's bottom edge. */
    private float[] bubbleRadii(boolean mine){float r=dp(15),t=dp(5);return mine!=rtl()?new float[]{r,r,r,r,t,t,r,r}:new float[]{r,r,r,r,r,r,t,t};}
    /** A chat bubble: round corners, with the one nearest its sender tighter, like a speech bubble's tail. */
    private GradientDrawable bubbleShape(int color,boolean mine){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadii(bubbleRadii(mine));return d;}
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
        TextView card=label(draftMessage,14,PagesLook.userBubbleText());card.setGravity(Gravity.START);card.setBackground(PagesLook.bubble(PagesLook.userBubbleFill(accent()),PagesLook.userBubbleRim(accent()),bubbleRadii(true),Math.max(1,dp(1))));card.setMaxLines(8);card.setEllipsize(android.text.TextUtils.TruncateAt.END);card.setContentDescription(getString(R.string.compose_message_description,draftMessage));
        // Tap the message to edit it: a separate Edit button would sit behind Send on a round screen.
        android.graphics.drawable.Drawable pencil=getDrawable(R.drawable.ic_m_edit).mutate();pencil.setTint(Look.alpha(PagesLook.userBubbleText(),.8f));pencil.setBounds(0,0,dp(16),dp(16));
        card.setCompoundDrawablesRelative(null,null,pencil,null);card.setCompoundDrawablePadding(dp(8));card.setPadding(dp(14),dp(10),dp(12),dp(10));
        card.setClickable(true);card.setEnabled(!messageSending);
        card.setOnClickListener(v->{navigation++;editDraft=draftMessage;screen="compose_edit";render();});
        Button send=pinnedAction(getString(messageSending?R.string.state_sending:R.string.action_send),new SendGlyph(),()->sendDraft());send.setEnabled(!messageSending&&!draftMessage.isEmpty());send.setContentDescription(answering==null?getString(R.string.compose_send_description,botName):getString(R.string.compose_send_answer_description));
        if(!safeError.isEmpty()){gap(6);label(say(safeError),12,Look.error);}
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
        final String botId=selectedMetadata.optString("id",""),name=botName;if(botId.isEmpty())return;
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
                // Another Bot was opened meanwhile (from an alert, say): its chat and draft stay as they are.
                if(!botId.equals(selectedMetadata.optString("id"))){
                    if(screen.equals("compose_review")&&text.equals(draftMessage)){draftMessage="";screen="ready";}
                    if(screen.equals("ready")||screen.equals("compose_review"))render();
                    if(sent!=null&&("sent".equals(sent.optString("state"))||"unknown".equals(sent.optString("state"))))alertReply(botId,name,sent.optString("id"));return;}
                if(!problem.isEmpty()){safeError=problem;if(screen.equals("compose_review"))render();return;}
                draftMessage="";safeError="";if(sent!=null&&"sent".equals(sent.optString("state")))root.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);
                screen="ready";scrollToEnd=true;refreshMessages(botId);watchForReply(text,sent==null?System.currentTimeMillis():sent.optLong("created",System.currentTimeMillis()));render();
                // Only a message that went out (or may have) can be answered.
                if(sent!=null&&("sent".equals(sent.optString("state"))||"unknown".equals(sent.optString("state"))))alertReply(botId,name,sent.optString("id"));});
        });
    }
    /**
     * The watch's own messages that the chat doesn't show yet, with their delivery state. Returns whether Grok's
     * usage-limit notice took the place of one's "Sent".
     */
    private boolean outgoingBubbles(JSONObject usage){
        long now=System.currentTimeMillis();String answered=usage==null?"":answeredBy(usage,now);
        int botColor=accent(),stroke=Math.max(1,dp(1));
        for(int i=0;i<botMessages.length();i++){JSONObject job=botMessages.optJSONObject(i);if(job==null||!outgoing(job,now))continue;
            String state=job.optString("state"),text=job.optString("text");
            TextView bubble=label(text,13.5f,PagesLook.userBubbleText());bubble.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);bubble.setLineSpacing(0,1.22f);bubble.setPadding(dp(12),dp(9),dp(12),dp(9));bubble.setBackground(PagesLook.bubble(PagesLook.userBubbleFill(botColor),PagesLook.userBubbleRim(botColor),bubbleRadii(true),stroke));bubble.setMaxWidth(dp(side*.84f*.9f));
            LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-2,-2);bp.gravity=Gravity.END;bp.topMargin=dp(6);bubble.setLayoutParams(bp);
            boolean out=job.optString("id").equals(answered),resend=state.equals("failed")&&job.optBoolean("resend"),again=state.equals("unknown")||resend;
            // Grok said it never got it: not sent, and only a tap sends it again.
            String status=out?say(BotEvents.Waits.USAGE_TITLE):state.equals("sent")?getString(R.string.state_sent):resend?getString(R.string.outgoing_resend):state.equals("failed")?say(job.optString("notice",getString(R.string.outgoing_not_sent))):state.equals("unknown")?getString(R.string.outgoing_unconfirmed):getString(R.string.state_sending);
            if(out)usageNotice(usage,body.getChildCount(),true);
            else{TextView line=label(status,11,state.equals("failed")?Look.error:SECONDARY);line.setGravity(Gravity.END);
                if(again){final String id=job.optString("id");line.setClickable(true);line.setMinHeight(dp(48));line.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);line.setOnClickListener(v->retryMessage(id));}}
            if(again){final String id=job.optString("id");bubble.setClickable(true);bubble.setOnClickListener(v->retryMessage(id));}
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
        if(preview||messageSending)return;final String botId=selectedMetadata.optString("id",""),name=botName;
        JSONObject job=new JSONObject();for(int i=0;i<botMessages.length();i++){JSONObject j=botMessages.optJSONObject(i);if(j!=null&&id.equals(j.optString("id")))job=j;}final JSONObject retried=job;
        // Only a message shown here, to this Bot.
        if(!botId.equals(job.optString("botId")))return;messageSending=true;render();
        worker.execute(()->{JSONObject[] after={null};try{after[0]=account.retryMessage(id);}catch(Exception ignored){}main.post(()->{messageSending=false;if(!botId.equals(selectedMetadata.optString("id"))){if(screen.equals("ready"))render();}else{refreshMessages(botId);watchForReply(retried.optString("text"),retried.optLong("created",System.currentTimeMillis()));}
            if(after[0]!=null&&("sent".equals(after[0].optString("state"))||"unknown".equals(after[0].optString("state"))))alertReply(botId,name,id);});});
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
            if(replyArrived()){replyWatchText="";markRead(botId,true);scrollToEnd=true;render();liveEntry(botId);return;}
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
    private void alertReply(String botId,String name,String messageId){
        if(preview||botId.isEmpty()||messageId.isEmpty()||!ReplyAlertService.enabled(this))return;
        if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            if(notificationsAsked)return;notificationsAsked=true;alertBot=botId;alertName=name;alertMessage=messageId;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFICATIONS);return;}
        ReplyAlertService.watch(this,botsAccountBinding,botId,name,messageId);
    }
    /** Live roster and chat events while the app is open. They only update what's shown; reads stay the source. */
    private final EventStream.Listener live=new EventStream.Listener(){
        public void bot(String identity,JSONObject row){if(liveCurrent(identity))liveBot(row);}
        public void bots(String identity,java.util.List<JSONObject> rows){if(liveCurrent(identity))liveBots(rows);}
        // Your message or the Bot's reply; tool steps and other entries don't change the chat.
        public void entry(String identity,String botId,JSONObject entry){if(liveCurrent(identity)&&(entry.optBoolean("reply")||entry.optBoolean("user")||entry.has("approval")||entry.has("call")||entry.has("question")||entry.has("publish")||entry.has("widget")||entry.has("phoneTool")))liveEntry(botId);}
        public void connected(String identity,boolean again){
            // Events from the gap are gone: read once the usual way.
            if(!again||!liveCurrent(identity))return;if(screen.equals("ready")||screen.equals("app_link")||screen.equals("publish_terms"))liveEntry(selectedMetadata.optString("id",""));else if(isBotsScreen())refreshBotsAfterGap();}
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
    private final Runnable gapRefresh=()->{if(visible&&!preview&&isBotsScreen())refreshBots(true);};
    private boolean liveCurrent(String identity){return visible&&!preview&&!identity.isEmpty()&&identity.equals(botsAccountBinding)&&!VoiceService.snapshot().active&&!isCall();}
    private static final String[] LIVE_KEYS={"name","title","avatarShape","avatarColor","hasUnread","unreadCount","isRunning","isRunningTurn","isComposingMessage","lastMessagePreview","lastActivityAt","lastViewedAt","awaiting","hiddenFromSidebar"};
    private void liveBot(JSONObject row){
        String id=row.optString("id");boolean found=false,changed=false,orderChanged=false;JSONObject updated=null;
        try{for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);if(b==null||!id.equals(b.optString("id")))continue;found=true;updated=b;
                long prevAt=b.optLong("lastActivityAt",0);boolean prevHidden=b.optBoolean("hiddenFromSidebar");
                changed|=merge(b,row);
                orderChanged|=prevAt!=b.optLong("lastActivityAt",0)||prevHidden!=b.optBoolean("hiddenFromSidebar");}
            if(id.equals(selectedMetadata.optString("id")))merge(selectedMetadata,row);}catch(Exception ignored){}
        // A Bot this watch hasn't listed yet: read the roster the usual way.
        if(!found){if(isBotsScreen())refreshBots(false);return;}
        // Its chat is on screen, so what it just wrote has been seen. Unread follow-up threads alone aren't in that chat:
        // with a count, only the chat's own unread messages count.
        long now=android.os.SystemClock.elapsedRealtime(),count=row.optLong("unreadCount",-1);
        if(count>0||count<0&&row.optBoolean("hasUnread")){unseen.add(id);if(id.equals(openChat))unreadLanded(id,now);}
        if(changed&&isBotsScreen()){
            if(screen.equals("bots")&&homePager!=null){refreshHomePagerInPlace();return;}
            // Update the row in place without rebuilding unless its sort/visibility position changed.
            BotRowView existing=listRows.get(id);
            if(!orderChanged&&existing!=null&&updated!=null){
                boolean selected=!selectedMetadata.optString("id","").isEmpty()&&id.equals(selectedMetadata.optString("id"));
                existing.bind(updated.optString("name",getString(R.string.bot_unnamed)),updated,isPrimaryId(id),selected,!botSelectionPending);
                return;
            }
            main.removeCallbacks(liveRender);main.postDelayed(liveRender,300);
        }
        if(changed&&screen.equals("ready")&&id.equals(selectedMetadata.optString("id")))render();
    }
    /** Unread words in the open chat: read once a fresh look at it has shown them, at most every 2 s for these alone. */
    private void unreadLanded(String botId,long now){
        markRead(botId,true);readFrom=historyRequest+1;
        if(now-liveReadAt>2000){liveReadAt=now;liveEntry(botId);}else if(!main.hasCallbacks(liveChat))main.postDelayed(liveChat,2000);
    }
    /** Applies a whole frame of live Bot rows in O(N) using a single id -> row index and at most one render. */
    private void liveBots(java.util.List<JSONObject> rows){
        if(rows.size()==1){liveBot(rows.get(0));return;}
        java.util.Map<String,JSONObject> byId=new java.util.HashMap<>(Math.max(4,bots.length()*2));
        for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);if(b!=null)byId.put(b.optString("id"),b);}
        boolean changed=false,selectedChanged=false,missing=false,needsListRender=false;String selectedId=selectedMetadata.optString("id");
        long now=android.os.SystemClock.elapsedRealtime();
        try{for(JSONObject row:rows){
            String id=row.optString("id");JSONObject b=byId.get(id);
            if(b==null){missing=true;continue;}
            long prevAt=b.optLong("lastActivityAt",0);boolean prevHidden=b.optBoolean("hiddenFromSidebar");
            boolean rowChanged=merge(b,row);changed|=rowChanged;
            boolean orderChanged=prevAt!=b.optLong("lastActivityAt",0)||prevHidden!=b.optBoolean("hiddenFromSidebar");
            if(id.equals(selectedId)){merge(selectedMetadata,row);selectedChanged|=rowChanged;}
            long count=row.optLong("unreadCount",-1);
            if(count>0||count<0&&row.optBoolean("hasUnread")){unseen.add(id);if(id.equals(openChat))unreadLanded(id,now);}
            if(rowChanged&&isBotsScreen()&&homePager==null){
                BotRowView existing=listRows.get(id);
                if(!orderChanged&&existing!=null)existing.bind(b.optString("name",getString(R.string.bot_unnamed)),b,isPrimaryId(id),!selectedId.isEmpty()&&id.equals(selectedId),!botSelectionPending);
                else needsListRender=true;
            }
        }}catch(Exception ignored){}
        if(missing&&isBotsScreen())refreshBots(false);
        if(changed&&isBotsScreen()){
            if(screen.equals("bots")&&homePager!=null)refreshHomePagerInPlace();
            else if(needsListRender){main.removeCallbacks(liveRender);main.postDelayed(liveRender,300);}
        }
        if(selectedChanged&&screen.equals("ready"))render();
    }
    /** Copies a live row's fields; returns whether a Bot row would look different. */
    private boolean merge(JSONObject into,JSONObject row)throws Exception {
        String before=rowLook(into);
        for(String key:LIVE_KEYS){Object value=row.opt(key);if(value==null)into.remove(key);else into.put(key,value);}
        return !before.equals(rowLook(into));
    }
    private String rowLook(JSONObject b){return b.optString("name")+"|"+b.optString("title")+"|"+b.optString("avatarShape")+"|"+b.optString("avatarColor")+"|"+b.optLong("unreadCount")+"|"+b.optBoolean("hasUnread")+"|"+working(b)+"|"+b.optBoolean("awaiting")+"|"+b.optString("lastMessagePreview")+"|"+b.optLong("lastActivityAt")+"|"+b.optBoolean("hiddenFromSidebar");}
    private final Runnable liveRender=()->{if(visible&&isBotsScreen())renderBotListPreservingScroll();};
    private void refreshHomePagerInPlace(){
        if(homePager==null||!screen.equals("bots"))return;
        java.util.List<JSONObject> pages=homePages();
        if(pages.isEmpty()){render();return;}
        homePager.setControlsEnabled(!historyStaging()&&!botSelectionPending);
        homePager.setUpdate(updateOut());
        homePager.setPages(pages,bots,botPreferences,uiSet(HIDDEN_BOTS),homeBotId);
    }
    /** A new entry in the open chat: refresh it once the current read (if any) finishes. */
    private void liveEntry(String botId){
        if(botId.isEmpty()||!botId.equals(selectedMetadata.optString("id")))return;
        if(screen.equals("app_link")||screen.equals("publish_terms"))chatMissed=true;if(!screen.equals("ready"))return;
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
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(12),dp(10),dp(12),dp(10));card.setBackground(PagesLook.bordered(PagesLook.botBubbleFill(),PagesLook.botBubbleRim(),dp(16),Math.max(1,dp(1))));card.setTag("approval");
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=dp(6);body.addView(card,cp);
        LinearLayout outer=body;body=card;
        try{
            String[] choices=Approvals.choices(approval);boolean pending="pending".equals(approval.optString("status"));
            if(pending&&choices!=null){card.setTag("publish_ask");card.setTag(R.id.tag_entry_id,entryId);} // Read from its top, like a Publish card.
            String question=say(Approvals.headline(approval,botName)),line=say(Approvals.text(approval));
            TextView head=label(question,13,WHITE);head.setTypeface(font(600));head.setGravity(Gravity.START);
            if(!line.isEmpty()){gap(3);TextView detail=label(line,12,SECONDARY);detail.setGravity(Gravity.START);
                // A request you can answer is shown whole, so nothing is allowed unseen; one that's answered is only a reminder.
                if(!pending||choices==null){detail.setMaxLines(4);detail.setEllipsize(android.text.TextUtils.TruncateAt.END);}}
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
     * An app the Bot built, as a compact card (Publishing): its name, who could open it, Publish and Not now; then how
     * the publish is going and, once it's live, Open. The buttons wait for Grok's own record of the proposal, so what
     * is published is what the card shows.
     */
    private void publishCard(JSONObject card){
        if(card==null)return;String entryId=card.optString("entryId");JSONObject known=publishStates.get(entryId);
        // Answered or changed elsewhere since it was read: read again.
        if(!preview&&known!=null&&!known.optString("cardStatus").equals(card.optString("status"))&&!publishSending.contains(entryId)){publishStates.remove(entryId);publishErrors.remove(entryId);known=null;}
        JSONObject proposal=known==null?null:known.optJSONObject("proposal"),progress=known==null?null:known.optJSONObject("progress");
        boolean teammate=selectedMetadata.has("viewerIsOwner")&&!selectedMetadata.optBoolean("viewerIsOwner",true),sending=publishSending.contains(entryId)||proposal!=null&&publishSending.contains(proposal.optString("proposalId")),reading=publishReading.contains(entryId);
        String error=publishErrors.containsKey(entryId)?publishErrors.get(entryId):"",state=Publishing.state(card,proposal,progress);
        // One published a while ago, unless just from here, is only looked up when it's opened.
        boolean settled=state.equals("dismissed")||state.equals("closed")||state.equals("published")&&!publishedHere.contains(entryId)&&System.currentTimeMillis()-card.optLong("atMs")>600_000L;
        if(!preview&&!teammate&&!reading&&!sending){
            final String botId=selectedMetadata.optString("id","");
            if(known==null&&error.isEmpty()&&!settled)main.post(()->{if(botId.equals(selectedMetadata.optString("id","")))readPublish(card,false);});
            else if(state.equals("publishing")||state.equals("checking"))followPublish(card);
        }
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(12),dp(10),dp(12),dp(10));box.setBackground(PagesLook.bordered(PagesLook.botBubbleFill(),PagesLook.botBubbleRim(),dp(16),Math.max(1,dp(1))));box.setTag("publish");
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=dp(6);body.addView(box,cp);
        LinearLayout outer=body;body=box;
        try{
            boolean open=java.util.Set.of("checking","ask","phone").contains(state),ask=state.equals("ask")&&!teammate&&!publishElsewhere.contains(entryId);
            String question=say(open?Publishing.headline(card,proposal):Publishing.name(card,proposal));
            TextView head=label(question,13,WHITE);head.setTypeface(font(600));head.setGravity(Gravity.START);
            if(open&&proposal!=null&&!Publishing.audience(proposal).isEmpty()){gap(3);TextView who=label(say(Publishing.audience(proposal)),12,SECONDARY);who.setGravity(Gravity.START);}
            if(open&&proposal!=null)for(String also:Publishing.conditions(proposal)){gap(3);label(say(also),12,SECONDARY).setGravity(Gravity.START);}
            String status=say(Publishing.line(state,card,proposal));
            // Above the buttons, which fill the rest of the screen: why you're asked again.
            if(!error.isEmpty()){gap(4);TextView problem=label(say(error),11,0xffff7a72);problem.setGravity(Gravity.START);}
            // Waiting for you, here or on the phone.
            if(ask||state.equals("phone")){box.setTag("publish_ask");box.setTag(R.id.tag_entry_id,entryId);}
            if(ask){status="";
                boolean terms=Publishing.hasTerms(proposal);
                String first=terms?getString(R.string.publish_read_terms):say(Publishing.publishLabel(proposal)),later=getString(R.string.action_not_now);
                Button yes=action(sending?getString(R.string.state_sending):first,terms?()->openPublishTerms(card,proposal):()->answerPublish(card,proposal,true,false));yes.setTextColor(Look.onPrimary);yes.setBackground(shape(Look.primary,26));yes.setEnabled(!sending&&(terms||!preview));yes.setTag(terms?"publish_terms":"publish_yes");
                yes.setContentDescription(first+": "+question);
                Button no=action(later,()->answerPublish(card,proposal,false,false));no.setEnabled(!sending&&!preview);no.setContentDescription(later+": "+question);no.setTag("publish_no");wraps(yes);wraps(no);}
            // Grok may list a proposal a moment after its card: say the phone can answer only once a few looks haven't found it.
            else if(open&&(teammate||state.equals("ask")||state.equals("checking")&&(!error.isEmpty()||publishReads.containsKey(entryId)&&publishReads.get(entryId)>3)))status=getString(R.string.question_answer_on_phone);
            else if(!teammate&&(state.equals("live")||state.equals("published"))){
                Button show=action(getString(reading?R.string.publish_opening:R.string.tile_open),()->openPublished(card));show.setEnabled(!reading);show.setContentDescription(getString(R.string.tile_open)+": "+Publishing.name(card,proposal));show.setTag("publish_open");wraps(show);}
            // Looked at for ten minutes: it's read again when the chat is next opened.
            if(state.equals("publishing")&&!reading&&!publishFollowing.contains(entryId)&&publishReads.containsKey(entryId)&&publishReads.get(entryId)>=Publishing.MOST_READS)status=getString(R.string.publish_still);
            if(!status.isEmpty()){gap(4);TextView done=label(status,11,SECONDARY);done.setGravity(Gravity.START);}
        }finally{body=outer;}
    }
    /** A button that grows with its words: larger text or a longer language takes a second line. */
    private void wraps(Button b){b.setSingleLine(false);b.setEllipsize(null);android.view.ViewGroup.LayoutParams p=b.getLayoutParams();p.height=-2;b.setMinHeight(dp(52));b.setLayoutParams(p);}
    /** The messages on screen are this Bot's, so an app is never published from another Bot's card. */
    private boolean chatOf(String botId){return historyBinding==null||botId.equals(historyBinding.optString("agentId"));}
    /** Asks Grok where this app stands, off the main thread, then draws its card again. open: then show its link. */
    private void readPublish(JSONObject card,boolean open){
        final String entryId=card.optString("entryId"),botId=selectedMetadata.optString("id","");
        if(preview||botId.isEmpty()||!chatOf(botId)||!visible||!screen.equals("ready")||publishSending.contains(entryId)||!publishReading.add(entryId))return;
        if(open){publishErrors.remove(entryId);render();}final BotAccount asking=account;final int round=publishRound,route=navigation,mine=epoch;
        publishWorker.execute(()->{if(round!=publishRound)return;JSONObject found=null;String problem="";
            try{found=asking.publishState(botId,card,open);}
            catch(Exception failed){problem=failed instanceof GrokCore.Failure&&failed.getMessage()!=null?failed.getMessage():Publishing.FAILED;}
            final JSONObject state=found;final String said=problem;
            main.post(()->{if(round!=publishRound||asking!=account||!publishReading.remove(entryId)||!botId.equals(selectedMetadata.optString("id")))return;
                // A look at a publish under way that didn't get through is simply taken again.
                if(state!=null){keepPublish(card,state);
                    // Still waiting for an answer, so what became of yours stands; anything else has answered it.
                    if(!publishUnsure.contains(entryId)||!Publishing.state(card,state.optJSONObject("proposal"),state.optJSONObject("progress")).equals("ask"))publishErrors.remove(entryId);}else if(open||!publishStates.containsKey(entryId))publishErrors.put(entryId,said);
                if(!screen.equals("ready"))return;
                // Gone on to something else meanwhile: the card says it's live, and no more.
                if(open&&(!visible||route!=navigation||mine!=epoch)){render();return;}
                if(open&&state!=null&&showAppLink(card,state))return;
                // One that failed or was taken down says so itself.
                if(open&&state!=null&&java.util.Set.of("live","published","publishing").contains(Publishing.state(card,state.optJSONObject("proposal"),state.optJSONObject("progress"))))publishErrors.put(entryId,getString(R.string.publish_no_link));
                render();});
        });
    }
    private void keepPublish(JSONObject card,JSONObject state){try{publishStates.put(card.optString("entryId"),state.put("cardStatus",card.optString("status")));}catch(org.json.JSONException impossible){}}
    /** Back on screen: whatever was read before may have been answered, published or taken down on the phone. What went wrong with your own answer stays until it's known to be settled. */
    private void rereadPublishes(){if(preview)return;publishStates.clear();publishErrors.keySet().retainAll(publishUnsure);publishElsewhere.clear();publishReads.clear();}
    /** Looks again at a publish under way, less often as it goes on, while its chat is on screen. */
    private void followPublish(JSONObject card){
        final String entryId=card.optString("entryId"),botId=selectedMetadata.optString("id","");int reads=publishReads.containsKey(entryId)?publishReads.get(entryId):0;
        if(reads>=Publishing.MOST_READS||!publishFollowing.add(entryId))return;
        publishReads.put(entryId,reads+1);
        main.postDelayed(()->{if(botId.equals(selectedMetadata.optString("id",""))&&publishFollowing.remove(entryId))readPublish(card,false);},Publishing.pause(reads));
    }
    /** Sends one answer, off the main thread. Never sent again on its own: a lost or late one has the card read again. */
    private void answerPublish(JSONObject card,JSONObject proposal,boolean publish,boolean agreedToTerms){
        final String entryId=card.optString("entryId"),botId=selectedMetadata.optString("id",""),proposalId=proposal.optString("proposalId");
        // Two cards can stand for one proposal (its fix): one answer at a time for it too.
        if(preview||botId.isEmpty()||!chatOf(botId)||publishSending.contains(proposalId)||!publishSending.add(entryId))return;publishSending.add(proposalId);
        // A look under way no longer matters: it's read once more before anything is sent.
        publishReading.remove(entryId);
        publishErrors.remove(entryId);publishUnsure.remove(entryId);render();final BotAccount answering=account;final int round=publishRound;final String identity=botsAccountBinding;
        publishWorker.execute(()->{if(round!=publishRound)return;JSONObject decided=null;String problem="",code="";
            try{decided=answering.answerPublish(identity,botId,card,proposal,publish,agreedToTerms);}
            catch(Exception failed){problem=failed instanceof GrokCore.Failure&&failed.getMessage()!=null?failed.getMessage():Publishing.UNSURE;code=failed instanceof GrokCore.Failure?((GrokCore.Failure)failed).code:Publishing.STALE;}
            final JSONObject state=decided;final String said=problem,why=code;
            main.post(()->{if(round!=publishRound||answering!=account||!publishSending.remove(entryId)|!publishSending.remove(proposalId)||!botId.equals(selectedMetadata.optString("id")))return;
                if(state!=null){for(java.util.Iterator<JSONObject> others=publishStates.values().iterator();others.hasNext();){JSONObject p=others.next().optJSONObject("proposal");if(p!=null&&proposalId.equals(p.optString("proposalId")))others.remove();}
                    if(publish)publishedHere.add(entryId);keepPublish(card,state);root.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);}
                else{publishErrors.put(entryId,said);publishUnsure.add(entryId);if(why.equals(Publishing.ELSEWHERE))publishElsewhere.add(entryId);
                    // It may have gone through: no buttons until Grok has said where it stands.
                    if(why.equals(Publishing.STALE))publishStates.remove(entryId);}
                if(!screen.equals("ready"))return;
                render();if(why.equals(Publishing.STALE))readPublish(card,false);});
        });
    }
    /** First-time publishing terms belong to one Bot, sign-in, card and proposal; cleared on close or chat reset. */
    private boolean termsReady(){
        if(termsCard==null||!Publishing.hasTerms(termsProposal))return false;
        if(preview)return true;
        return !termsBot.isEmpty()&&termsBot.equals(selectedMetadata.optString("id",""))&&!termsBinding.isEmpty()&&termsBinding.equals(botsAccountBinding);
    }
    private void clearPublishTerms(){termsCard=null;termsProposal=null;termsBot="";termsBinding="";}
    private void openPublishTerms(JSONObject card,JSONObject proposal){
        if(card==null||!Publishing.hasTerms(proposal)||!preview&&!chatOf(selectedMetadata.optString("id","")))return;
        String entryId=card.optString("entryId"),proposalId=proposal.optString("proposalId");
        if(publishSending.contains(entryId)||publishSending.contains(proposalId))return;
        navigation++;termsCard=card;termsProposal=proposal;termsBot=selectedMetadata.optString("id","");termsBinding=botsAccountBinding;
        termsReturnY=currentScroll==null?0:currentScroll.getScrollY();screen="publish_terms";render();
    }
    private void closePublishTerms(){
        // Waking the watch meanwhile asks for the newest message; you go back to the card.
        clearPublishTerms();screen="ready";scrollToEnd=false;render();final ScrollView restored=currentScroll;final int y=termsReturnY;
        restored.post(()->{if(currentScroll==restored&&screen.equals("ready"))restored.scrollTo(0,y);});
        if(!preview&&chatMissed){chatMissed=false;liveEntry(selectedMetadata.optString("id",""));}
    }
    private void agreePublishTerms(){
        if(preview||!termsReady()){closePublishTerms();return;}
        final JSONObject card=termsCard,proposal=termsProposal;final String botId=termsBot;final int y=termsReturnY;
        // Clear before sending so a double tap cannot fire a second request.
        clearPublishTerms();screen="ready";scrollToEnd=false;
        if(!publishStates.containsKey(card.optString("entryId")))try{keepPublish(card,new JSONObject().put("proposal",proposal));}catch(org.json.JSONException ignored){}
        answerPublish(card,proposal,true,true);
        if(!renderedScreen.equals("ready"))render();
        final ScrollView restored=currentScroll;
        restored.post(()->{if(currentScroll==restored&&screen.equals("ready"))restored.scrollTo(0,y);});
        if(chatMissed){chatMissed=false;liveEntry(botId);}
    }
    /** Full publishing terms, followed by what will be published and the explicit Agree button at the end. */
    private void publishTerms(){
        body.setPadding(dp(side*.11f),dp(3),dp(side*.11f),body.getPaddingBottom());
        title(getString(R.string.publish_terms_title));
        JSONObject terms=termsProposal.optJSONObject("terms");
        MessageText.Styled styled=MessageText.faithful(terms==null?"":terms.optString("markdown"));
        TextView prose=label("",14,WHITE);prose.setText(rich(styled));prose.setGravity(Gravity.START);prose.setLineSpacing(0,1.16f);
        // Long prose must not scale around its midpoint near the bezel.
        prose.setTag("hero");
        gap(12);
        String behalf=Publishing.termsForTeam(termsProposal);
        if(!behalf.isEmpty()){TextView team=label(say(behalf),12,WHITE);team.setGravity(Gravity.START);gap(6);}
        String question=say(Publishing.headline(termsCard,termsProposal));
        TextView head=label(question,13,WHITE);head.setTypeface(font(600));head.setGravity(Gravity.START);
        String who=Publishing.audience(termsProposal);
        if(!who.isEmpty()){gap(3);label(say(who),12,SECONDARY).setGravity(Gravity.START);}
        for(String also:Publishing.conditions(termsProposal)){gap(3);label(say(also),12,SECONDARY).setGravity(Gravity.START);}
        gap(8);
        String entryId=termsCard.optString("entryId"),proposalId=termsProposal.optString("proposalId");
        boolean sending=publishSending.contains(entryId)||publishSending.contains(proposalId);
        String agreeLabel=say(Publishing.agreePublishLabel(termsProposal));
        Button agree=action(sending?getString(R.string.state_sending):agreeLabel,()->agreePublishTerms());
        agree.setTextColor(Look.onPrimary);agree.setBackground(shape(Look.primary,26));agree.setEnabled(!sending&&!preview);
        agree.setContentDescription(agreeLabel+": "+question);agree.setTag("publish_agree");wraps(agree);
        Button back=action(getString(R.string.action_back),R.drawable.ic_m_back,()->closePublishTerms());wraps(back);
    }
    /** Asks again first: it may have been taken down since. */
    private void openPublished(JSONObject card){
        JSONObject known=publishStates.get(card.optString("entryId"));if(!preview)readPublish(card,true);else if(known!=null)showAppLink(card,known);}
    private boolean showAppLink(JSONObject card,JSONObject state){
        JSONObject progress=state.optJSONObject("progress");String url=progress==null||!"ready".equals(progress.optString("step"))?"":progress.optString("url");
        if(url.isEmpty())return false;
        navigation++;appLink=url;appLinkName=Publishing.name(card,state.optJSONObject("proposal"));appLinkNote="";appLinkReturnY=currentScroll==null?0:currentScroll.getScrollY();screen="app_link";render();return true;
    }
    /** Back to the chat where it was, with whatever was said meanwhile. */
    private void closeAppLink(){
        screen="ready";scrollToEnd=false;render();final ScrollView restored=currentScroll;final int y=appLinkReturnY;
        restored.post(()->{if(currentScroll==restored&&screen.equals("ready"))restored.scrollTo(0,y);});
        // Only then: reading the chat again leaves out older messages you had loaded.
        if(!preview&&chatMissed){chatMissed=false;liveEntry(selectedMetadata.optString("id",""));}
    }
    /** A published app's address: a code any phone can scan, and a button that opens it on the watch's own phone. */
    private void appLink(){
        TextView head=label(appLinkName,13,WHITE);head.setTypeface(font(600));oneLine(head,true);gap(4);
        ImageView code=new ImageView(this);code.setContentDescription(getString(R.string.publish_qr_description,appLinkName));
        int size=drawDenseQr(code,appLink,dp(Math.min(112,side*.5f)));body.addView(code,new LinearLayout.LayoutParams(size,size));gap(3);
        label(appLinkNote.isEmpty()?getString(R.string.qr_scan):appLinkNote,12,SECONDARY);
        action(getString(R.string.publish_on_my_phone),()->openOnPhone()).setTag("publish_phone");
        String site=MessageText.safeSite(appLink);if(site!=null){gap(4);label(site,11,SECONDARY);}
        action(getString(R.string.action_back),R.drawable.ic_m_back,()->closeAppLink());
    }
    private void openOnPhone(){
        if(preview)return;final String link=appLink;
        try{com.google.common.util.concurrent.ListenableFuture<Void> sent=new androidx.wear.remote.interactions.RemoteActivityHelper(this,worker).startRemoteActivity(
                new Intent(Intent.ACTION_VIEW).addCategory(Intent.CATEGORY_BROWSABLE).setData(android.net.Uri.parse(link)),null);
            sent.addListener(()->{boolean opened;try{sent.get();opened=true;}catch(Exception noPhone){opened=false;}phoneAnswered(link,opened);},main::post);
        }catch(RuntimeException unavailable){phoneAnswered(link,false);}
    }
    private void phoneAnswered(String link,boolean opened){
        if(!screen.equals("app_link")||!link.equals(appLink))return;
        appLinkNote=getString(opened?R.string.publish_sent_to_phone:R.string.publish_no_phone);render();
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
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(12),dp(10),dp(12),dp(ended?10:12));card.setBackground(PagesLook.bordered(PagesLook.botBubbleFill(),PagesLook.botBubbleRim(),dp(16),Math.max(1,dp(1))));card.setTag("phone_call");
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
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(12),dp(10),dp(12),dp(open?12:10));card.setBackground(PagesLook.bordered(PagesLook.botBubbleFill(),PagesLook.botBubbleRim(),dp(16),Math.max(1,dp(1))));card.setTag("call_question");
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
                Button skip=action(getString(R.string.question_skip),()->answerQuestion(question,null));skip.setBackground(ripple(shape(Look.surface,26)));skip.setEnabled(!sending&&!preview);skip.setContentDescription(getString(R.string.question_skip_description,prompt));}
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
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(12),dp(10),dp(12),dp(state.equals("open")?12:10));card.setBackground(PagesLook.bordered(PagesLook.botBubbleFill(),PagesLook.botBubbleRim(),dp(16),Math.max(1,dp(1))));card.setTag("widget");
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
            if(own){Button close=button("✕",()->answerWidget(widget,null));close.setContentDescription(getString(R.string.question_dismiss_description));close.setTextColor(SECONDARY);close.setBackground(ripple(shape(Color.TRANSPARENT,24)));
                close.setPadding(0,0,0,0);close.setEnabled(!sending&&!preview);top.addView(close,new LinearLayout.LayoutParams(dp(48),dp(48)));}
            body.addView(top,new LinearLayout.LayoutParams(-1,-2));
            String help=widget.optString("helpText");if(!help.isEmpty()){gap(2);TextView helping=label(help,11,SECONDARY);helping.setGravity(Gravity.START);helping.setMaxLines(3);helping.setEllipsize(android.text.TextUtils.TruncateAt.END);}
            if(!answerable){if(!widget.optBoolean("allowCustom")||!own||widget.optBoolean("special")){gap(4);TextView elsewhere=label(getString(R.string.question_answer_on_phone),11,SECONDARY);elsewhere.setGravity(Gravity.START);}}
            else{boolean multi=widget.optBoolean("multiSelect");java.util.Set<Integer> picks=widgetPicks.containsKey(entryId)?widgetPicks.get(entryId):new java.util.HashSet<>();
                if(multi){gap(2);TextView all=label(getString(R.string.question_choose_all),11,SECONDARY);all.setGravity(Gravity.START);}
                JSONArray options=widget.optJSONArray("options");
                for(int i=0;i<options.length();i++){JSONObject option=options.optJSONObject(i);final int index=i;boolean picked=multi&&picks.contains(i);String label=option.optString("label"),caption=option.optString("description");
                    Button choice=action((picked?"✓ ":"")+label,()->{if(multi)togglePick(entryId,index);else answerWidget(widget,option.optString("value"));});
                    // A long label wraps rather than being cut.
                    LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)choice.getLayoutParams();lp.height=-2;choice.setLayoutParams(lp);choice.setMinHeight(dp(48));choice.setMinimumHeight(dp(48));choice.setPadding(dp(12),dp(10),dp(12),dp(10));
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
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(12),dp(10),dp(12),dp(10));card.setBackground(PagesLook.bordered(PagesLook.botBubbleFill(),PagesLook.botBubbleRim(),dp(16),Math.max(1,dp(1))));card.setTag("phone_tool");
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=dp(6);body.addView(card,cp);
        LinearLayout outer=body;body=card;
        try{TextView head=label(getString(R.string.phone_tool_title,botName),13,WHITE);head.setTypeface(font(600));head.setGravity(Gravity.START);
            gap(3);TextView where=label(getString(R.string.question_answer_on_phone),11,SECONDARY);where.setGravity(Gravity.START);}
        finally{body=outer;}
    }
    /**
     * Marks the Bot's chat read on open (and when a reply arrives), as the official apps do. Grok is told once the chat
     * as it is now has been on screen (chatShown): a saved copy may lack what's new, and leaving then isn't reading it, so its badge stays too.
     */
    private void markRead(String botId,boolean force){
        if(preview||botId.isEmpty())return;
        // Opened from the list: what landed since the Bot was saved shows there first.
        for(int i=0;i<bots.length();i++){JSONObject row=bots.optJSONObject(i);if(row==null||!botId.equals(row.optString("id"))||!row.optBoolean("hasUnread")&&row.optInt("unreadCount",0)<=0)continue;
            try{for(String key:new String[]{"hasUnread","unreadCount","lastViewedAt"})selectedMetadata.put(key,row.opt(key));}catch(org.json.JSONException ignored){}}
        if(!botId.equals(chatUnreadBotId)){chatUnreadBotId=botId;chatUnreadLastViewedMs=selectedMetadata.optLong("lastViewedAt",0);chatUnreadCount=Math.max(0,selectedMetadata.optInt("unreadCount",0));chatUnreadFlag=selectedMetadata.optBoolean("hasUnread");}
        boolean unread=selectedMetadata.optBoolean("hasUnread")||selectedMetadata.optInt("unreadCount",0)>0;
        if(!force&&!unread&&!readDue.contains(botId))return;readDue.add(botId);readFrom=Math.max(readFrom,historyRequest);
    }
    /** The chat as Grok had it at this read is on screen. What came after that read began needs the next one (readFrom). */
    private void chatShown(String botId,int request){
        if(request<readFrom||!readDue.remove(botId))return;unseen.remove(botId);
        try{selectedMetadata.put("hasUnread",false).put("unreadCount",0);for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);if(b!=null&&botId.equals(b.optString("id")))b.put("hasUnread",false).put("unreadCount",0);}}catch(Exception ignored){}
        final String identity=botsAccountBinding;
        // Held up until something new landed: that hasn't been on screen, so its own look at the chat tells.
        readWorker.execute(()->{if(unseen.contains(botId))return;try{account.markRead(identity,botId);}catch(Exception failed){main.post(()->{if(identity.equals(botsAccountBinding))readDue.add(botId);});}}); // Then with its next read.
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
    private void call(float[] faceFrom){
        shownCallAccent=accent();
        BotAvatarView face=newAvatar(botName,selectedMetadata);orb=face;avatars.add(face);
        face.state(CallFace.orb(screen,preview?"":VoiceService.snapshot().state,preview),shownCallAccent,0);face.running(visible);
        // The empty page behind stays out of a screen reader's way.
        currentScroll.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        callView=new CallStageView(this,side,shownCallAccent,face,faceFrom,new CallStageView.Actions(){
            public void mute(){navigation++;toggleMute();}
            public void hangUp(){navigation++;endCall();}
            public void interrupt(){captionLog.cut();if(preview){screen="listening";caption="";stepPreview();}else VoiceService.interrupt(MainActivity.this);}
            public void audio(){navigation++;final CallStageView stage=callView;AudioRouteSheet.show(root,stage::refreshAudio);}
        });
        root.addView(callView,new FrameLayout.LayoutParams(-1,-1));
        updateCallText();main.postDelayed(callClock,1000);
        // Above the stage, so the arc follows the bezel beside the crown.
        volumeArc=new CallVolumeArc(this);volumeArc.setAccent(shownCallAccent);root.addView(volumeArc,new FrameLayout.LayoutParams(-1,-1));
    }
    /** A demo call changes the screen in place, as a real one does. */
    private void stepPreview(){if(isCall()&&callView!=null){orb.state(screen,shownCallAccent,0);updateCallText();}else render();}
    private static final float[] VOICE_BARS={6,12,16,10,5};
    private final class VoiceGlyph extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        @Override public int getIntrinsicWidth(){return dp(20);}@Override public int getIntrinsicHeight(){return dp(20);}
        @Override public void draw(android.graphics.Canvas canvas){android.graphics.Rect b=getBounds();canvas.save();canvas.translate(b.left,b.top);canvas.scale(b.width()/20f,b.height()/20f);p.setColor(Look.onPrimary);p.setStrokeCap(android.graphics.Paint.Cap.ROUND);p.setStrokeWidth(2.2f);for(int i=0;i<5;i++)canvas.drawLine(3+i*3.5f,10-VOICE_BARS[i]/2,3+i*3.5f,10+VOICE_BARS[i]/2,p);canvas.restore();}
        @Override public void setAlpha(int alpha){p.setAlpha(alpha);}@Override public void setColorFilter(android.graphics.ColorFilter filter){p.setColorFilter(filter);}@Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
    }
    /** Puts the latest snapshot on the call screen: captions, status, face and controls. */
    private void updateCallText(){
        VoiceService.Snapshot snap=preview?null:VoiceService.snapshot();String phase=preview?screen:snap.state.toLowerCase(java.util.Locale.ROOT);
        if(captionPhase.equals("thinking")&&phase.equals("listening"))captionLog.turnOver();captionPhase=phase;
        // Captions follow playback; muting the mic doesn't stop them.
        if(!speaker.isEmpty())captionLog.update("You".equalsIgnoreCase(speaker),caption,preview?"":captionLine);
        if(callView==null)return;
        CallStageView.State state=callState;state.bot=botName;state.visible=visible;state.lines=captionLog.lines();state.captions=wantCaptions();
        state.connecting=phase.equals("connecting");state.paused=phase.equals("paused");state.muted=preview?previewMuted:snap.muted;state.speaking=phase.equals("speaking");
        state.level=preview?(state.speaking?.55f:phase.equals("listening")?.22f:0):state.speaking?snap.outputLevel:snap.inputLevel;
        switch(CallStatus.line(phase,!preview&&snap.syncStatus.equals("Loading shared history"))){
            case CALLING:state.status=getString(R.string.call_calling);break;
            case RECONNECTING:state.status=getString(R.string.call_reconnecting);break;
            case LOADING_CHAT:state.status=getString(R.string.call_loading_chat);break;
            case ENDING:state.status=getString(R.string.call_ending);break;
            case PAUSED:state.status=getString(R.string.call_paused_short);break;
            default:state.status="";
        }
        callLine=state.status;
        if(dimmed!=null){syncAmbient();return;}
        callView.update(state);
    }
    // The focused ScrollView consumes a crown turn on API 26+ before onGenericMotionEvent runs, and jumps by it, so turns are taken here.
    @Override public boolean dispatchGenericMotionEvent(android.view.MotionEvent event){
        if(event.getAction()==android.view.MotionEvent.ACTION_SCROLL&&event.isFromSource(android.view.InputDevice.SOURCE_ROTARY_ENCODER)){
            float turn=event.getAxisValue(android.view.MotionEvent.AXIS_SCROLL);
            if(isCall()){
                // Volume, except while the audio sheet is open or the captions are scrolled back.
                if(AudioRouteSheet.isOpen())return super.dispatchGenericMotionEvent(event);
                long now=android.os.SystemClock.uptimeMillis();
                if(callView!=null&&callView.scrolledUp()){captionCrownAt=now;crownScroll(callView.captions(),turn);return true;}
                // The turn that brought the captions back to the newest doesn't run on into the volume.
                if(now-captionCrownAt<400){captionCrownAt=now;return true;}
                adjustCallVolume(turn);return true;}
            if(screen.equals("bots")&&homePager!=null){homePager.onCrownScroll(turn);return true;}
            if(currentScroll!=null){crownScroll(currentScroll,turn);return true;}
        }
        return super.dispatchGenericMotionEvent(event);
    }
    // A finger takes over from a crown glide still under way, and keeps Bot list rows stable until lifted.
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event){
        int masked=event.getActionMasked();
        fingerDown=masked!=android.view.MotionEvent.ACTION_UP&&masked!=android.view.MotionEvent.ACTION_CANCEL;
        if(masked==android.view.MotionEvent.ACTION_DOWN)stopCrownGlide();
        if(isBotsScreen()&&homePager==null){
            if(masked==android.view.MotionEvent.ACTION_DOWN)listTouchDown=true;
            else if(masked==android.view.MotionEvent.ACTION_UP||masked==android.view.MotionEvent.ACTION_CANCEL){
                listTouchDown=false;
                if(listReorderPending){listReorderPending=false;main.post(()->renderBotListPreservingScroll());}
            }
        }
        return super.dispatchTouchEvent(event);
    }
    private void stopCrownGlide(){if(crownFramePosted)android.view.Choreographer.getInstance().removeFrameCallback(crownFrame);crownFramePosted=false;crownGlideView=null;}
    /** A crown turn glides the page as far as it used to jump, with a tick for each detent that moves it. */
    private void crownScroll(ScrollView scroll,float axisScroll){
        View child=scroll.getChildAt(0);if(child==null)return;
        int range=Math.max(0,child.getHeight()-(scroll.getHeight()-scroll.getPaddingTop()-scroll.getPaddingBottom()));
        // A turn during a glide adds to where it is going, so a quick turn goes as far as a slow one.
        boolean gliding=crownGlideView==scroll&&crownFramePosted;
        int from=gliding?crownTarget:scroll.getScrollY();
        float factor=android.view.ViewConfiguration.get(this).getScaledVerticalScrollFactor();
        int to=Math.max(0,Math.min(range,from-Math.round(axisScroll*factor)));
        // performHapticFeedback leaves it to the watch's touch-vibration setting; no tick against the end of the page.
        if(scrollSteps.consume(axisScroll)!=0&&to!=from)scroll.performHapticFeedback(android.os.Build.VERSION.SDK_INT>=34?android.view.HapticFeedbackConstants.SEGMENT_FREQUENT_TICK:android.view.HapticFeedbackConstants.CLOCK_TICK);
        if(to==from)return;
        if(!android.animation.ValueAnimator.areAnimatorsEnabled()){stopCrownGlide();scroll.scrollTo(0,to);return;}
        // Restarting an animation on every turn froze the page for the restart's first frame, and a Pixel Watch crown
        // turns many times a second, so the page stuttered. One glide per frame follows a target that turns move instead.
        crownTarget=to;
        if(!gliding){stopCrownGlide();crownGlideView=scroll;crownAt=scroll.getScrollY();crownFrameAt=-1;crownFramePosted=true;android.view.Choreographer.getInstance().postFrameCallback(crownFrame);}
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
     * After a call, matching Apple Watch 1.34: cross-fades from the call screen, shows "Call ended" and the real
     * length in the middle (plus confirmed transcript status), Done at the bottom where Hang up was, Chat/Transcript
     * at top start and Call again at top end. All three ignore taps for 700 ms.
     */
    private void afterCall(){
        currentScroll.setVisibility(View.GONE);
        if(endedAtElapsed<=0)endedAtElapsed=android.os.SystemClock.elapsedRealtime();
        afterCallGuard.markShownAt(endedAtElapsed);
        long ms=preview?previewElapsedMs:hasCurrentReceipt()&&receiptElapsed>0?receiptElapsed:VoiceService.snapshot().elapsedMs;
        String len=ms>0?duration(ms):"";
        String sync=preview?(previewSaving?"Saving shared history":!previewSync.isEmpty()?previewSync:"synced"):hasCurrentReceipt()?receiptSync:VoiceService.snapshot().syncStatus;
        int saved=AfterCall.syncLine(sync);
        // The chat holds a saved call; what was said is offered here only when saving it didn't work out.
        boolean words=saved!=R.string.after_call_saved&&saved!=R.string.after_call_saving&&CallTranscript.hasWords(lastCallHere());
        int botColor=accent();
        BotAvatarView face=newAvatar(botName,selectedMetadata);face.state("done",botColor,0);face.running(visible);avatars.add(face);
        Bitmap fade=afterCallFade;afterCallFade=null;
        AfterCallStage.build(this,root,side,roundScreen(),getResources().getConfiguration().fontScale,
            botColor,len,saved,words,historyStaging(),afterCallGuard,fade,face,
            ()->{if(words)openTranscript();else openChatAfterCall();},()->talkAgain(),()->openBotPicker());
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
    private void clearHistory(){appLink=appLinkName=appLinkNote="";clearPublishTerms();publishStates.clear();publishErrors.clear();publishReading.clear();publishSending.clear();publishElsewhere.clear();publishFollowing.clear();publishFramed.clear();publishedHere.clear();publishUnsure.clear();publishRound++;chatMissed=false;
        // This Bot's messages and the wait for its answer go with its chat; the next chat reads its own.
        botMessages=new JSONArray();if(replyWatch!=null)main.removeCallbacks(replyWatch);replyWatch=null;replyWatchText="";replyChecks=0;main.removeCallbacks(sendCheck);
        publishReads.clear();widgetsSending.clear();widgetsDismissed.clear();widgetsAnswered.clear();widgetErrors.clear();widgetPicks.clear();questionsSending.clear();questionsAnswered.clear();questionErrors.clear();approvalsSending.clear();approvalsSent.clear();approvalsElsewhere.clear();approvalErrors.clear();callsSending.clear();callsAsked.clear();callErrors.clear();callArmed="";historyRequest++;historyLoading=false;historyStale=false;historyHasMore=false;historyBefore=null;historyBinding=null;
        historyEntries=new JSONArray();historyError="";historyAgent="";historyAccount="";historyPages=0;chatUnreadBotId="";chatUnreadLastViewedMs=0;chatUnreadCount=0;chatUnreadFlag=false;chatPrependedOlder=false;prevChatHadMessages=false;}
    private String historyTime(JSONObject entry){long at=entry.optLong("atMs",0);return at>0?" · "+android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date(at)):"";}
    private boolean historyCurrent(int request,int mine,int route,String id,String binding){
        if(!visible||request!=historyRequest||mine!=epoch||route!=navigation||!screen.equals("ready"))return false;
        if(!preview&&VoiceService.snapshot().active){renderVoice();return false;}
        return id.equals(selectedMetadata.optString("id"))&&binding.equals(botsAccountBinding);
    }
    private void loadHistory(boolean older){
        if(preview){if(older){try{JSONArray next=new JSONArray();long oldAt=System.currentTimeMillis()-24*3600_000L;next.put(new JSONObject().put("id","demo-old").put("role","assistant").put("text","Earlier message from this Bot.").put("atMs",oldAt));for(int i=0;i<historyEntries.length();i++)next.put(historyEntries.get(i));historyEntries=next;}catch(Exception ignored){}historyHasMore=false;historyPages++;historyLoading=false;chatPrependedOlder=true;render();}
            else{previewHistory("history");render();}return;}
        if(VoiceService.snapshot().active){renderVoice();return;}if(historyLoading)return;
        final String id=selectedMetadata.optString("id","");if(id.isEmpty()){openBotPicker();return;}
        final String binding=botsAccountBinding;final JSONObject prior=historyBinding;final Long before=older?historyBefore:null;
        if(older&&(before==null||historyPages>=5))return;
        final int request=++historyRequest,mine=epoch,route=navigation;final long began=android.os.SystemClock.elapsedRealtime();historyLoading=true;historyError="";render();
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
                    historyPages=older?historyPages+1:1;historyLoading=false;historyStale=page.optBoolean("stale");if(older)chatPrependedOlder=true;
                    historyError="offline".equals(page.optString("syncStatus"))?getString(R.string.history_refresh_failed):"partial".equals(page.optString("syncStatus"))?getString(R.string.history_partial):"";render();if(!older){checkReply();if(!historyStale){ReplyAlertService.current(id,began);chatShown(id,request);}}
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
            long now=System.currentTimeMillis();
            historyEntries.put(new JSONObject().put("id","demo-user").put("role","user").put("text","What is next on my calendar?").put("atMs",now-20*60_000L));
            historyEntries.put(new JSONObject().put("id","demo-bot").put("role","assistant").put("text","Your next meeting is at **ten**. You have time for a short walk.").put("atMs",now-60_000L));}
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
        if(!visible||loadingLine==null||!isBotsScreen()||!botsLoading||botsCached)return;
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
        action(getString(R.string.action_try_again),()->{screen=botDetailsReturnScreen;render();loadBots();});
        // The report's summary is for the maintainer, so it stays in English.
        action(getString(R.string.action_report_problem),()->openReport("Bot list: "+botListError,"bot_details"));
        action(getString(R.string.action_back),()->{screen=botDetailsReturnScreen;render();});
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
    /** Settings → Captions in calls; see CaptionSetting. */
    private boolean captionsSetting(){try{android.content.SharedPreferences p=getSharedPreferences("grokwear_ui",MODE_PRIVATE);return CaptionSetting.captions(p.contains(CaptionSetting.KEY)?p.getBoolean(CaptionSetting.KEY,false):null);}catch(RuntimeException unavailable){return true;}}
    private void setCaptions(boolean on){try{getSharedPreferences("grokwear_ui",MODE_PRIVATE).edit().putBoolean(CaptionSetting.KEY,CaptionSetting.toSave(on)).apply();}catch(RuntimeException ignored){}}
    private VoiceSettingsScreen voiceScreen;private String voiceReturnScreen="ready";
    /** A Bot's voice, speed and language; voiceSettings().rows(bot) gives the three rows for Settings. */
    private VoiceSettingsScreen voiceSettings(){
        if(voiceScreen==null)voiceScreen=new VoiceSettingsScreen(new VoiceSettingsScreen.Ui(){
            public android.content.Context context(){return MainActivity.this;}
            public void title(String value){MainActivity.this.title(value);}
            public TextView line(String value,boolean strong){return text(value,strong?13:12,strong?WHITE:SECONDARY);}
            public View row(String name,String detail,int icon,Boolean picked,Runnable choose){
                choiceRow(name,detail,icon,picked,choose);
                View row=body.getChildAt(body.getChildCount()-1);body.removeView(row);
                if(choose==null){row.setOnClickListener(null);row.setClickable(false);row.setFocusable(false);row.setAccessibilityDelegate(null);}
                return row;
            }
            public void add(View view){body.addView(view);}
            public void back(Runnable back){gap(8);action(getString(R.string.action_back),R.drawable.ic_m_back,back!=null?back:()->leaveVoiceSettings());}
            public boolean showList(){if(screen.equals("voice_settings"))return false;voiceReturnScreen=screen;screen="voice_settings";render();return true;}
            public void leave(){screen=voiceReturnScreen;render();}
            public void redraw(boolean top){if(!visible||!screen.equals("voice_settings")&&!screen.equals("settings"))return;if(top)renderedScreen="";render();}
            public void saved(String botId,JSONObject confirmed){
                if(botId.equals(selectedMetadata.optString("id")))try{VoiceSettings.apply(selectedMetadata,confirmed);}catch(Exception ignored){}
                for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);if(b!=null&&botId.equals(b.optString("id")))try{VoiceSettings.apply(b,confirmed);}catch(Exception ignored){}}
            }
        },account);
        return voiceScreen;
    }
    private void leaveVoiceSettings(){
        if(voiceSettings().closeList()){renderedScreen="";}else screen=voiceReturnScreen;
        render();
    }
    private void openSettings(){settingsReturnScreen=screen.equals("ready")||screen.equals("done")?"ready":screen.equals("bot_list")?"bot_list":"bots";screen="settings";render();}
    private void leaveSettings(){screen=settingsReturnScreen.equals("ready")||settingsReturnScreen.equals("bot_list")?settingsReturnScreen:"bots";render();}
    /** This Bot's Voice, Speed and Language rows. */
    private void botVoiceSettings(){if(preview)voiceSettings().preview("voice_settings");body.addView(voiceSettings().rows(selectedMetadata));}
    private void settings(){wideList();
        BotAvatarView face=newAvatar(botName,selectedMetadata);face.state("ready",accent(),0);face.running(false);
        SettingsRows.botHeader(this,body,face,botName);
        String update=updateOut();
        if(!update.isEmpty())SettingsRows.actionRow(this,body,getString(R.string.settings_update_get,update),R.drawable.ic_m_refresh,Look.primary,()->{navigation++;openUpdate("settings");});
        botVoiceSettings();
        listHeader(getString(R.string.settings_title));
        boolean listHome=homeShowsList();
        choiceRow(getString(R.string.settings_home_shows),getString(listHome?R.string.settings_home_shows_list:R.string.settings_home_shows_one),R.drawable.ic_m_stack,null,()->{setHomeShowsList(!listHome);render();});
        body.addView(AudioRouteSheet.settingsRow(this));
        boolean alerts=replyAlerts();
        switchRow(getString(R.string.settings_reply_alerts),getString(alertsBlocked?R.string.settings_reply_alerts_blocked:R.string.settings_reply_alerts_on),alerts,R.drawable.ic_m_notifications,()->toggleReplyAlerts());
        boolean newest=newestFirst();
        switchRow(getString(R.string.settings_newest_first),getString(newest?R.string.settings_newest_first_on:R.string.settings_newest_first_off),newest,R.drawable.ic_m_sort,()->{setNewestFirst(!newest);render();});
        boolean silent=NativeAudio.silentAlways(this),match=NativeAudio.matchWatchSound(this),soundOff=!preview&&NativeAudio.watchSoundOff(this);
        switchRow(getString(R.string.settings_silent_replies),getString(silent?R.string.settings_silent_replies_on:match&&soundOff?R.string.settings_silent_replies_vibrate:R.string.settings_silent_replies_off),silent,R.drawable.ic_m_volume_off,()->{NativeAudio.setSilentReplies(this,!silent);render();});
        switchRow(getString(R.string.settings_match_sound),getString(match?R.string.settings_match_sound_on:R.string.settings_match_sound_off),match,R.drawable.ic_m_vibration,()->{NativeAudio.setMatchWatchSound(this,!match);render();});
        choiceRow(getString(R.string.settings_microphone),getString(micName(MicSource.get(this))),R.drawable.ic_m_mic,null,()->{screen="microphone";render();});
        boolean checking=UpdateCheck.enabled(this);
        switchRow(getString(R.string.settings_update_check),!checking?getString(R.string.settings_update_check_off):update.isEmpty()?getString(R.string.settings_update_check_on):getString(R.string.settings_update_available,update),checking,R.drawable.ic_m_refresh,()->{UpdateCheck.setEnabled(this,!checking);if(!checking)UpdateCheck.maybeCheck(this,()->{if(visible&&screen.equals("settings"))render();});render();});
        boolean captions=captionsSetting();
        switchRow(getString(R.string.settings_captions),getString(captions?R.string.settings_captions_on:R.string.settings_captions_off),captions,R.drawable.ic_m_face,()->{setCaptions(!captions);render();});
        boolean button=buttonOn();String target=assistTarget(preview?null:primaryBot());
        switchRow(getString(R.string.settings_assistant_button),getString(button?R.string.settings_assistant_button_on:R.string.settings_assistant_button_off,target),button,R.drawable.ic_m_sparkle,()->toggleButton());
        if(Look.dynamicAvailable()||preview){boolean colors=Look.watchColors(this);
            switchRow(getString(R.string.settings_watch_colors),getString(colors?R.string.settings_watch_colors_on:R.string.settings_watch_colors_off),colors,R.drawable.ic_m_palette,()->{Look.setWatchColors(this,!colors);render();GrokTileService.refresh(this);});}
        boolean shots=Screenshots.allowed(this);
        switchRow(getString(R.string.settings_screenshots),getString(shots?R.string.settings_screenshots_on:R.string.settings_screenshots_off),shots,R.drawable.ic_m_screenshot,()->{Screenshots.allow(this,!shots);render();});
        iconRow(getString(R.string.settings_app_icon),getString(shownIcon().name),shownIcon(),null,()->{screen="app_icon";render();});
        listHeader(getString(R.string.settings_help));
        SettingsRows.actionRow(this,body,getString(R.string.action_report_problem),R.drawable.ic_m_flag,Look.primary,()->{navigation++;openReport("","settings");});
        listHeader(getString(R.string.settings_account));
        label(getString(preview?R.string.settings_demo_mode:R.string.settings_signed_in),Look.BODY_S,SECONDARY);gap(4);
        SettingsRows.actionRow(this,body,getString(R.string.settings_sign_out),R.drawable.ic_m_logout,Look.error,()->{navigation++;screen="signout_confirm";render();});
        listHeader(getString(R.string.settings_about));
        label(getString(R.string.settings_version,BuildConfig.VERSION_NAME),Look.BODY_S,SECONDARY);
        TextView about=label(getString(R.string.settings_about_text),Look.BODY_S,SECONDARY);about.setPadding(dp(8),0,dp(8),0);
        TextView thanks=label(getString(R.string.settings_thanks,thanks()),Look.BODY_S,SECONDARY);thanks.setPadding(dp(8),dp(4),dp(8),0);
        gap(8);SettingsRows.actionRow(this,body,getString(R.string.action_back),R.drawable.ic_m_back,Look.primary,()->{navigation++;leaveSettings();});
    }
    /** Everyone in .all-contributorsrc, as a list in the watch's language ("a, b and c"). */
    static String thanks(){return android.icu.text.ListFormatter.getInstance().format((Object[])BuildConfig.CONTRIBUTORS);}
    /** Lists of rows clear ScrollArc on the end edge and leave bottom room so the last row reaches centre. */
    private void wideList(){body.setPaddingRelative(dp(side*.075f),body.getPaddingTop(),dp(side*.084f),Math.max(body.getPaddingBottom(),dp(side*.28f)));}
    /** Settings → Microphone (MicSource): call audio, the default, or a raw microphone for watches where it's too quiet. */
    private void microphone(){wideList();title(getString(R.string.mic_title));
        TextView intro=label(getString(R.string.mic_intro),Look.BODY_S,SECONDARY);intro.setPadding(dp(8),0,dp(8),0);gap(4);
        int chosen=MicSource.get(this);
        for(int value:new int[]{MicSource.CALL,MicSource.RECOGNITION,MicSource.PLAIN})
            choiceRow(getString(micName(value)),getString(value==MicSource.CALL?R.string.mic_call_detail:R.string.mic_raw_detail),0,chosen==value,()->{MicSource.set(this,value);render();});
        gap(8);SettingsRows.actionRow(this,body,getString(R.string.action_back),R.drawable.ic_m_back,Look.primary,()->{navigation++;screen="settings";render();});
    }
    private AppIcon previewIcon=AppIcon.FACE;
    private AppIcon shownIcon(){return preview?previewIcon:AppIcon.current(this);}
    /** Settings → App icon (AppIcon). The demo only shows the choice; it never changes the watch's launcher. */
    private void appIcon(){wideList();title(getString(R.string.icon_title));
        TextView intro=label(getString(R.string.icon_intro),Look.BODY_S,SECONDARY);intro.setPadding(dp(8),0,dp(8),0);gap(4);
        AppIcon chosen=shownIcon();
        for(AppIcon icon:AppIcon.values())iconRow(getString(icon.name),getString(icon.detail),icon,chosen==icon,()->{if(icon==shownIcon())return;if(preview)previewIcon=icon;else AppIcon.set(this,icon);render();});
        gap(8);SettingsRows.actionRow(this,body,getString(R.string.action_back),R.drawable.ic_m_back,Look.primary,()->{navigation++;screen="settings";render();});
    }
    /** A choiceRow led by the icon itself, in its own colours and round, as the watch shows it. */
    private void iconRow(String name,String detail,AppIcon icon,Boolean picked,Runnable choose){
        LinearLayout card=SettingsRows.choiceRow(this,body,name,detail,0,picked,()->{navigation++;choose.run();});
        ImageView image=new ImageView(this);image.setImageDrawable(getDrawable(icon.icon));image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        image.setOutlineProvider(new android.view.ViewOutlineProvider(){@Override public void getOutline(View view,android.graphics.Outline outline){outline.setOval(0,0,view.getWidth(),view.getHeight());}});image.setClipToOutline(true);
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(32),dp(32));ip.setMarginEnd(dp(10));card.addView(image,0,ip);
    }
    private static int micName(int value){return value==MicSource.RECOGNITION?R.string.mic_recognition:value==MicSource.PLAIN?R.string.mic_plain:R.string.mic_call;}
    /**
     * A touch-safe row for a choice: unscaled outer target >= 52 dp, visual card scaled near edges by EdgeScale.
     * With picked null TalkBack reads it as a button; otherwise a radio button with its selected state.
     */
    private void choiceRow(String name,String detail,int icon,Boolean picked,Runnable choose){
        SettingsRows.choiceRow(this,body,name,detail,icon,picked,()->{navigation++;choose.run();});
    }
    /** Touch-safe OLED-dark switch row; TalkBack reads it as a Switch with its On/Off state. */
    private void switchRow(String name,String detail,boolean on,int icon,Runnable toggle){
        SettingsRows.switchRow(this,body,name,detail,on,icon,rtl(),()->{navigation++;toggle.run();});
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
    private void talk(){if(botSelectionPending)return;if(historyStaging()){render();return;}if(!preview&&VoiceService.snapshot().active){renderVoice();return;}captionLog.clear();captionPhase="";cancelledCall=false;micTicked=false;if(preview){demo();return;}
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            clearPendingTalk();pendingTalkIdentity=currentConversationIdentity();pendingTalkAt=android.os.SystemClock.elapsedRealtime();pendingTalkNavigation=navigation;awaitingMicrophonePermission=true;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},17);return;
        }
        // No network: say so now, instead of a long "Loading chat" that can only fail.
        if(!VoiceService.online(this)){clearPendingTalk();safeError="";screen="offline";render();return;}
        clearPendingTalk();final String callIdentity=currentConversationIdentity();if(!VoiceService.start(this)){safeError=getString(R.string.talk_unlock_first);screen="ready";render();}else{receiptIdentity=callIdentity;receiptElapsed=0;receiptSync="";receiptRefreshPending=true;historyRequest++;historyLoading=false;GrokComplicationService.called(this,selectedMetadata.optString("id",""));renderVoice();}}
    private void clearPendingTalk(){main.removeCallbacks(finishGrantedTalk);pendingTalkIdentity="";pendingTalkAt=0;pendingTalkGrantedAt=0;awaitingMicrophonePermission=false;pendingTalkGranted=false;}
    private boolean pendingTalkCurrent(){return !pendingTalkIdentity.isEmpty()&&pendingTalkIdentity.equals(currentConversationIdentity())&&pendingTalkNavigation==navigation&&android.os.SystemClock.elapsedRealtime()-pendingTalkAt<=60000&&(screen.equals("ready")||isBotsScreen());}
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
    private void toggleMute(){if(preview){previewEpoch++;simulated=false;if(screen.equals("paused")){screen="listening";previewMuted=false;}else{previewMuted=!previewMuted;screen=previewMuted?"muted":"listening";}stepPreview();}else VoiceService.toggleMute(this);}
    private void syncHomeBotFromSelected(){
        String id=selectedMetadata.optString("id","");
        if(!id.isEmpty()){homeBotId=id;return;}
        if(preview&&!botName.isEmpty()){for(int i=0;i<bots.length();i++){JSONObject b=bots.optJSONObject(i);if(b!=null&&botName.equals(b.optString("name",""))){homeBotId=b.optString("id","");return;}}}
    }
    private void endCall(){root.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);syncHomeBotFromSelected();if(preview){previewEpoch++;simulated=false;previewMuted=false;caption="";previewCalled=!screen.equals("connecting");screen=previewCalled?"ended":"bots";render();}else{boolean live=VoiceService.snapshot().liveStartedAt>0;VoiceService.stop(this);
        // Hanging up while still calling goes straight back to Home, with no after-call screen.
        cancelledCall=!live;screen=live?"ended":"bots";if(live)endedAtElapsed=android.os.SystemClock.elapsedRealtime();render();}}
    private void demo(){int mine=++previewEpoch;simulated=true;previewMuted=false;previewCallStartMs=0;screen="connecting";caption="";captionLog.clear();callView=null;render();String[] states={"listening","thinking","speaking","listening","thinking","speaking","listening","thinking","speaking","speaking","ended"};for(int i=0;i<states.length;i++){final int turn=i;main.postDelayed(()->{if(!visible||!preview||mine!=previewEpoch)return;screen=states[turn];if(screen.equals("ended"))previewCalled=true;if(previewCallStartMs==0&&screen.equals("listening"))previewCallStartMs=android.os.SystemClock.elapsedRealtime();caption=turn==states.length-2?"Goodbye, talk soon.":screen.equals("thinking")?"What is next on my calendar?":screen.equals("speaking")?"Your next meeting is at ten.":"";speaker=screen.equals("thinking")?"You":botName;stepPreview();},1300L+i*1400L);}}  // Listening at 1.3 s: the measured warm Talk to Listening, not faster.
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
        // A cancelled call still winding down must not bring the call screen back.
        if(cancelledCall){if(!s.active){cancelledCall=false;captionLog.clear();}return;}
        if(s.active){if(!micTicked&&!s.state.equals("Connecting")&&!s.state.equals("Ending")){micTicked=true;root.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);}botName=s.botName.isEmpty()?botName:s.botName;caption=s.caption;captionLine=s.captionLine;speaker=s.speaker;screen=s.muted?"muted":s.state.toLowerCase(java.util.Locale.ROOT);if(!isCall())screen="connecting";}
        else{safeError=s.error;screen="Call dropped".equals(s.state)?"dropped":s.error.isEmpty()?(AfterCall.shows(isCallScreen(previous),s.elapsedMs)||previous.equals("ended")?"ended":"ready"):"error";if(screen.equals("ended")&&!previous.equals("ended"))endedAtElapsed=android.os.SystemClock.elapsedRealtime();caption="";captionLine="";captionLog.clear();captionPhase="";}
        if(isCall()&&isCallScreen(previous)&&orb!=null){
            syncCallVolume();String face=CallFace.orb(screen,s.state,false);
            if(dimmed==null)orb.state(face,shownCallAccent,face.equals("speaking")?s.outputLevel:s.inputLevel);updateCallText();
        }else render();
    }
    private boolean isCallScreen(String value){return CALL_SCREENS.contains(value);}
    private interface Fetch{JSONObject run()throws Exception;}
    private interface Result{void apply(JSONObject value)throws Exception;}
    private void task(Fetch fetch,Result result){int mine=epoch,route=navigation;String where=taskPlace();worker.execute(()->{try{JSONObject value=fetch.run();main.post(()->{if(!visible||mine!=epoch||route!=navigation)return;if(VoiceService.snapshot().active){renderVoice();return;}try{result.apply(value);}catch(Exception failure){ProblemReport.note(getApplicationContext(),where,failure);showSafeError(failure);}});}catch(Exception failure){ProblemReport.note(getApplicationContext(),where,failure,ProblemReport.network(getApplicationContext()));main.post(()->{if(visible&&mine==epoch&&route==navigation){if(VoiceService.snapshot().active)renderVoice();else showSafeError(failure);}});}});}
    /** Where a background step failed, for the log: sign-in, the account or the screen it ran for. */
    private String taskPlace(){
        switch(screen){case "qr":case "welcome":return "Sign-in";case "launch":case "account_error":case "ready":return "Account";case "bots":case "bot_list":return "Bot list";default:return "Step on "+screen;}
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
    private void clearBotCache(){readDue.clear();cancelRosterRetry();preferencesKnown=false;pickToCall=false;rosterRetries=0;clearPendingTalk();receiptIdentity="";receiptSync="";receiptElapsed=0;receiptRefreshPending=false;clearHistory();botRequest++;botsLoading=false;rosterFetchActive=false;activeRosterRequest=0;bots=new JSONArray();botPreferences=new JSONObject();botsCached=false;botsFetchedAtMs=0;lastBotRefreshAttemptElapsed=0;botsAccountBinding="";selectedMetadata=new JSONObject();botName=getString(R.string.bot_your_bot);GrokTileService.refresh(this);}
    private void acceptAccountBot(JSONObject bot){
        // Another Bot was chosen meanwhile (from a call or an alert): this one's chat isn't its own.
        String before=selectedMetadata.optString("id","");if(!before.isEmpty()&&!before.equals(bot.optString("id","")))clearHistory();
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
                homeBotId=open;
                if(call){talkTo(bot,open);return;}
                if(open.equals(bot.optString("id"))){if(open.equals(pendingDraftBot))reviewPendingDraft();else{screen="ready";render();loadBotChat();}}else{screen="bots";render();chooseBot(open);}return;}
            if(bot.optString("id","").isEmpty()||screen.equals("bots"))openBotPicker();
            else if(screen.equals("settings")||screen.equals("signout_confirm")||screen.equals("microphone")||screen.equals("app_icon")||screen.equals("reader")||screen.equals("app_link")||screen.equals("publish_terms")&&termsReady()||screen.equals("call_transcript")||screen.equals("voice_settings")||screen.startsWith("compose_"))render();else if(screen.equals("ready")){render();loadBotChat();}else openBotPicker();
        }else if(status.equals("connecting")){task(()->account.pollLogin(),v->{if(accountResultCurrent(route))loadAccount();});}
        else if(status.equals("waiting")){screen="qr";render();schedulePoll();}
        else if(status.equals("unlinked")){clearBotCache();screen="welcome";render();}
        else{safeError="Sign-in needs attention. Start a new sign-in.";screen="account_error";render();}
    });}
    private void openBotPicker(){
        accountOffline=false;offlineRetries=0;main.removeCallbacks(offlineRetry);
        if(!preview&&VoiceService.snapshot().active){renderVoice();return;}
        syncHomeBotFromSelected();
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
        preferencesWorker.execute(()->{try{
            if(!expected.equals(accountIdentity(account.authState())))return;
            JSONObject prefs=account.botPreferences();
            if(!expected.equals(accountIdentity(account.authState())))return;
            main.post(()->applyBotPreferences(request,expected,prefs));
        }catch(Exception optionalUnavailable){}});
        rosterWorker.execute(()->{try{
            if(!expected.equals(accountIdentity(account.authState())))throw new IllegalStateException();
            JSONArray found=account.bots();long fetchedAt=account.rosterFetchedAtMs();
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
            main.post(()->{if(activeRosterRequest==request)rosterFetchActive=false;applyBotRefresh(request,expected,found);if(currentBotRefresh(request,expected))botsFetchedAtMs=fetchedAt;});
        }catch(Exception failure){ProblemReport.note(getApplicationContext(),"Bot list",failure,"after "+ProblemReport.seconds(android.os.SystemClock.elapsedRealtime()-elapsed)+" · "+ProblemReport.network(getApplicationContext()));String why=ProblemReport.offline(failure)?"offline":ProblemReport.code(failure);
            GrokCore.Failure refused=failure instanceof GrokCore.Failure?(GrokCore.Failure)failure:null;
            main.post(()->{if(activeRosterRequest==request)rosterFetchActive=false;
                // A dropped stale team changed the account binding: load the account again under the new one.
                if(refused!=null&&BotAccount.TEAM_CHANGED.equals(refused.code)){if(visible&&!VoiceService.snapshot().active)loadAccount();return;}
                // Grok explained why this account can't use Bots: say so, with where to fix it.
                if(refused!=null&&!refused.link.isEmpty()&&!botsCached&&visible&&isBotsScreen()&&!VoiceService.snapshot().active){showSafeError(refused);return;}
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
        boolean changed=!SameJson.same(botPreferences,prefs);boolean wasKnown=preferencesKnown;
        botPreferences=prefs;preferencesKnown=true;if(changed)GrokTileService.refresh(this);
        if(changed||(!wasKnown&&!prefs.has("mainAgentId")))renderBotListPreservingScroll();
    }
    /** why: a status or error type, shown so a screenshot of a stuck list says what failed. */
    private void applyBotRefreshFailure(int request,String expected,String why){
        if(!currentBotRefresh(request,expected))return;botsLoading=false;refreshShown=false;why=why.isEmpty()?"":" ("+why+")";
        // Keep saved rows usable. One foreground retry can recover a transient slow link.
        botListError=botsCached?"Showing saved Bots"+why:"Bots aren’t available yet"+why+". Trying again shortly.";renderBotListPreservingScroll();
        // Nothing saved yet (a first sign-in, say on a flaky connection): a few tries, further apart, before giving up.
        int allowed=botsCached?1:ROSTER_RETRY_MS.length;
        if(rosterRetries<allowed&&visible&&isBotsScreen()){
            long delay=ROSTER_RETRY_MS[rosterRetries];rosterRetries++;rosterRetry=()->{rosterRetry=null;if(visible&&isBotsScreen()&&currentBotRefresh(request,expected)&&!botSelectionPending&&!VoiceService.snapshot().active)refreshBots(true);};main.postDelayed(rosterRetry,delay);
        }else if(!botsCached){botListError="Bots aren’t available yet"+why+". Try again later.";renderBotListPreservingScroll();}
    }
    // A load that starts also covers any stream gap before it, so a pending gap refresh goes with the retry.
    private void cancelRosterRetry(){if(rosterRetry!=null)main.removeCallbacks(rosterRetry);rosterRetry=null;main.removeCallbacks(gapRefresh);}
    private void renderBotListPreservingScroll(){
        if(!visible||!isBotsScreen()||(!preview&&VoiceService.snapshot().active))return;
        if(screen.equals("bots")&&homePager!=null){refreshHomePagerInPlace();return;}
        if(listTouchDown){listReorderPending=true;return;}
        final String kept=screen;
        int y=currentScroll==null?0:currentScroll.getScrollY();render();final ScrollView restored=currentScroll;
        if(restored!=null)restored.post(()->{if(currentScroll==restored&&screen.equals(kept))restored.scrollTo(0,y);});
    }
    private void chooseBot(String id){chooseBot(id,false);}
    private void chooseBot(String id,boolean startAfter){
        if(botSelectionPending)return;if(VoiceService.snapshot().active){renderVoice();return;}
        botSelectionPending=true;if(screen.equals("bots")&&homePager!=null)homePager.setControlsEnabled(false);else render();int mine=epoch,route=navigation;final long tappedAt=android.os.SystemClock.elapsedRealtime();
        worker.execute(()->{try{
            if(VoiceService.snapshot().active)throw new IllegalStateException();
            JSONObject chosen=account.chooseBot(id);
            main.post(()->{botSelectionPending=false;if(!visible||mine!=epoch)return;
                if(VoiceService.snapshot().active){renderVoice();return;}clearHistory();selectedMetadata=chosen;botName=chosen.optString("name",getString(R.string.bot_your_bot));if(isBotsScreen()||screen.equals("ready")){if(id.equals(pendingDraftBot)&&route==navigation){goHome();reviewPendingDraft();}else if(startAfter&&route==navigation&&android.os.SystemClock.elapsedRealtime()-tappedAt<=5000&&hasWindowFocus()){talk();}else{goHome();loadBotChat();}if(assistUntil!=0)continueAssist();}else render();});
        }catch(Exception ignored){main.post(()->{botSelectionPending=false;if(id.equals(pendingDraftBot)){pendingDraft="";pendingDraftBot="";}if(!visible||mine!=epoch)return;
            if(VoiceService.snapshot().active){renderVoice();return;}botListError="Couldn’t switch Bots. Try again.";render();});}});
    }
    private void beginLogin(){if(preview){setPreviewScreen("qr");return;}GrokAuthCore.releaseHold();clearBotCache();epoch++;polling=false;main.removeCallbacks(pollTick);task(()->account.beginLogin(),value->{loginAttempt=value.optString("login_attempt","");screen="qr";render();schedulePoll();});}
    private void cancelLogin(){if(preview){setPreviewScreen("welcome");return;}final String attempt=loginAttempt;if(attempt.isEmpty())return;epoch++;polling=false;main.removeCallbacks(pollTick);task(()->{account.cancelLogin(attempt);return new JSONObject();},value->{screen="welcome";render();});}
    private void schedulePoll(){if(!visible||preview||!screen.equals("qr"))return;polling=true;main.removeCallbacks(pollTick);main.postDelayed(pollTick,3000);}
    private void pollLogin(){if(preview||!visible||!polling||!screen.equals("qr"))return;task(()->account.pollLogin(),value->{if("waiting".equals(value.optString("status")))schedulePoll();else{polling=false;if("ready".equals(value.optString("status"))){setAlertsSetupPending(true);AssistantRole.setSetupPending(this,true);}loadAccount();}});}
}
