package si.zya.grokwear;

import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.net.URI;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/** One bounded voice call: lookups and tasks through the Bot's harness, reconnecting a dropped line. Never logs or persists audio/secrets. */
public final class NativeVoiceSession {
    /**
     * The call's harness session request. Like Grok Bot Android 1.25.0 it says whether the caller has an in-call
     * Speed control: the watch doesn't, so the Bot never points to one.
     */
    static JSONObject sessionRequest(String botId,String botName) throws org.json.JSONException {
        return new JSONObject().put("agentId",botId).put("agentName",botName).put("hasSpeedSetting",false);
    }
    public interface Listener {
        /** Content-free diagnostic line (counts, phases, fixed tokens only). */
        default void onDiagnostic(String line){}
        void onState(String state);
        void onAudio(byte[] pcm);
        void onCaption(String who,String text);
        void onSpeechStarted();
        default void onPlaybackInterrupted(){}
        void onComplete(String reason);
        void onFailure(String safeError);
        default void onDisconnected(String safeError){onFailure(safeError);}
        void onReady();
        default boolean hasUnheardReplyAudio(){return false;}
    }
    private static final long MAX_QUEUE=256L*1024;
    private static final int MAX_EVENT=512*1024;
    // The tools the official clients offer: lookups, silence, hanging up, and handing a task to the Bot's main agent.
    private static final Set<String> CALL_TOOLS=Set.of("recall_text_messages","search_conversations","stay_silent","end_the_call","send_task");
    private static final String[] EVENT_ID_KEYS={"response_id","item_id","call_id"};
    private static final Set<String> PRE_READY_EVENTS=Set.of("session.created","session.updated","conversation.created","conversation.item.created","conversation.item.added","error");
    private static final Set<String> PROTOCOL_CLASSES=Set.of("invalid_request_error","server_error","authentication_error","rate_limit_error");
    private static final Set<String> PROTOCOL_CODES=Set.of("internal_error","async_not_enabled","invalid_request_error","missing_tool_call_results");
    private static final java.util.regex.Pattern SECRET_PATTERN=java.util.regex.Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]+");
    private static final java.util.regex.Pattern TOOL_NAME_PATTERN=java.util.regex.Pattern.compile("[a-z_]{1,40}");
    private static final java.util.regex.Pattern OUTPUT_FORMAT_PATTERN=java.util.regex.Pattern.compile("[a-z0-9/._-]{1,30}");
    private static boolean isEventType(String s){
        int n=s.length();if(n<1||n>64)return false;
        for(int i=0;i<n;i++){char c=s.charAt(i);if(!((c>='a'&&c<='z')||c=='_'||c=='.'))return false;}
        return true;
    }
    private final Object callbackGuard=new Object();
    interface Backend {JSONObject request(String method,JSONObject body)throws Exception;}
    interface Wire {boolean send(String text);long queueSize();void cancel();}
    interface WireEvents {void opened();void message(String text);void failed(Integer httpStatus);void closed();default void closedWith(int code){closed();}}
    interface WireFactory {Wire open(HttpUrl url,String secret,WireEvents events);}
    interface PcmCodec {String encode(byte[] pcm);byte[] decode(String text);}
    private final Backend backend;
    private final WireFactory wireFactory;
    private final boolean usesRealWire;
    private final PcmCodec codec;
    private final String botId,botName;
    // "call-" and a UUID, as the official app mints it: the same id goes in harness tool requests, the call record and presence.
    private final String callId=CallNudges.newCallId();
    private final Listener listener;
    private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
    // Independent of blocking account HTTP work: a stalled harness/mint cannot postpone startup expiry.
    private final ScheduledExecutorService startupWatchdog=Executors.newSingleThreadScheduledExecutor();
    private final long startupTimeoutMillis;
    private volatile java.util.concurrent.ScheduledFuture<?> startupDeadline;
    private final java.util.concurrent.ThreadPoolExecutor lookups=new java.util.concurrent.ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,
            new java.util.concurrent.ArrayBlockingQueue<>(8));
    private final Semaphore pcmSlots=new Semaphore(32), eventSlots=new Semaphore(32);
    private final AtomicBoolean terminal=new AtomicBoolean(), started=new AtomicBoolean();
    private final Set<String> offered=new HashSet<>(), calls=new HashSet<>();
    // Pings detect a silently dead socket (for example a Wi-Fi handover) without a read timeout
    // that would also end quiet listening periods. VoiceService reports outright network loss sooner.
    // One client for every call, so its connection pool can hand a warmed connection to the socket.
    private static final OkHttpClient HTTP=new OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS)
            .readTimeout(0,TimeUnit.SECONDS).writeTimeout(15,TimeUnit.SECONDS).pingInterval(15,TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build();
    private final OkHttpClient http=HTTP;
    /**
     * Opens a connection to the voice host while the Bot's plan and credential load, so the socket
     * can skip DNS, TCP and TLS. OkHttp dials WebSockets over HTTP/1.1 from the same pool, so this
     * HEAD uses HTTP/1.1 too. Only a bare HEAD is sent; any failure just means a cold dial.
     */
    static void networkChanged(){try{HTTP.connectionPool().evictAll();}catch(RuntimeException ignored){}}
    static void prewarm(){
        try{HTTP.newBuilder().protocols(java.util.Collections.singletonList(okhttp3.Protocol.HTTP_1_1)).build()
            .newCall(new Request.Builder().url("https://api.x.ai/").head().build()).enqueue(new okhttp3.Callback(){
                public void onFailure(okhttp3.Call call,java.io.IOException failed){}
                public void onResponse(okhttp3.Call call,Response response){response.close();}
            });}catch(RuntimeException ignored){}
    }
    private volatile Wire socket;
    private volatile boolean muted,ending;
    private boolean endingAnnounced;
    private JSONObject plan;
    private JSONObject preparedPlan,preparedCredential;
    private boolean planDeferred,socketOpenWaitingPlan;
    interface StartupGuard {void check()throws Exception;}
    private StartupGuard startupGuard=()->{};
    void preparedStartup(JSONObject plan,JSONObject credential,StartupGuard guard)throws Exception {
        if(started.get())throw new IllegalStateException("Startup must precede start");
        preparedPlan=new JSONObject(plan.toString());preparedCredential=new JSONObject(credential.toString());startupGuard=guard;planDeferred=false;
    }
    /** Opens the WebSocket immediately with the minted credential while VoiceCallHarnessSession finishes in parallel. */
    void preparedCredential(JSONObject credential,StartupGuard guard)throws Exception {
        if(started.get())throw new IllegalStateException("Startup must precede start");
        preparedCredential=new JSONObject(credential.toString());startupGuard=guard;planDeferred=true;
    }
    /** Delivers the harness plan after preparedCredential() started dialing; sends session.update if the socket is already open. */
    void providePlan(JSONObject rawPlan)throws Exception {
        if(terminal.get())return;
        if(!started.get()||!planDeferred)throw new IllegalStateException("Deferred plan requires preparedCredential");
        if(rawPlan==null)throw new IllegalArgumentException("Missing plan");
        JSONObject copy=new JSONObject(rawPlan.toString());
        execute(()->{
            if(plan!=null)return;
            startupGuard.check();
            plan=filterPlan(copy);
            if(socketOpenWaitingPlan){socketOpenWaitingPlan=false;sendSessionUpdate();}
        });
    }
    private JSONObject filterPlan(JSONObject raw)throws Exception {
        JSONArray tools=raw.optJSONArray("tools");
        JSONArray filtered=new JSONArray();StringBuilder dropped=new StringBuilder();
        if(tools!=null)for(int i=0;i<tools.length();i++) {
            JSONObject tool=tools.optJSONObject(i);
            if(tool==null)continue;
            String name=tool.optString("name","");
            if(CALL_TOOLS.contains(name)){filtered.put(new JSONObject(tool.toString()));offered.add(name);}
            else if(TOOL_NAME_PATTERN.matcher(name).matches())dropped.append(dropped.length()>0?" ":"").append(name);
        }
        // Server tools the watch can't serve, by name only: shows when Grok starts offering new ones.
        if(dropped.length()>0)android.util.Log.i("GrokWearVoice","call_tools dropped="+dropped);
        raw.put("tools",filtered);
        if(raw.optString("instructions","").isEmpty())throw new IllegalArgumentException();
        return raw;
    }
    private JSONArray historicalTurns=new JSONArray();
    private boolean historyAvailable=true,historySeeded;
    private final AtomicBoolean deferredHistorySubmitted=new AtomicBoolean();
    private final Object historyGuard=new Object();
    private final java.util.LinkedHashMap<String,JSONObject> spokenTurns=new java.util.LinkedHashMap<>();
    private String realtimeConversationId,assistantItem="",userItem="";
    private long connectedAtMs;
    private int transcriptChars,droppedCallerLines;
    /** The saved record's limits (HistoryCoordinator): about two hours of steady talk. */
    static final int MAX_TURNS=1000,MAX_CHARS=120000,MAX_TURN_CHARS=8000;
    private final Set<String> currentReplyItems=new HashSet<>(),finalizedTurns=new HashSet<>();
    private boolean suppressReplyTranscript;
    /** A conservative omission: generated words not fully heard must not become shared memory. */
    public void discardUnheardReply(){synchronized(historyGuard){suppressReplyTranscript=true;for(String id:currentReplyItems){finalizedTurns.remove(id);JSONObject old=spokenTurns.remove(id);if(old!=null)transcriptChars-=old.optString("text").length();}currentReplyItems.clear();}}
    private volatile boolean didConnect;
    /** Recent shared turns are context only; never execute/re-record them as new turns. */
    public NativeVoiceSession(BotAccount account,JSONObject selectedBot,JSONArray history,Listener listener){
        this(account,selectedBot,listener);setHistory(history);
    }
    void setHistory(JSONArray history){
        if(started.get())throw new IllegalStateException("History must precede start");
        try{historicalTurns=history==null?new JSONArray():new JSONArray(history.toString());}
        catch(Exception invalid){throw new IllegalArgumentException("Invalid history");}
    }
    /** Open the transport while fresh history loads, but never admit audio with missing history. */
    void deferHistory(){
        if(started.get())throw new IllegalStateException("History mode must precede start");
        historyAvailable=false;
    }
    void provideHistory(JSONArray history)throws Exception {
        if(terminal.get())return;
        if(!started.get()||!deferredHistorySubmitted.compareAndSet(false,true))throw new IllegalStateException("History may only be delivered once after start");
        if(history==null)throw new IllegalArgumentException("Missing history");
        JSONArray copy=new JSONArray(history.toString());historyFrames(copy);
        execute(()->{
            if(historyAvailable||historySeeded)throw new IllegalStateException("History was already supplied");
            historicalTurns=copy;historyAvailable=true;seedHistoryIfReady();
        });
    }
    public boolean didConnect(){return didConnect;}
    /** This call's id, as the gateway's setVoiceCallPresence and its voice-call-nudge events name it. */
    String callId(){return callId;}
    // Updates already put into this call (the official spokenUpdates), and nudges waiting for the line to be ready.
    private final Set<String> spokenUpdates=new HashSet<>();private final java.util.ArrayList<JSONArray> heldSeeds=new java.util.ArrayList<>();
    // The Bot's last turn when news came in; news stays owed until it speaks another.
    private String newsIgnoreItem="";
    /**
     * Finished work for this call (a voice-call-nudge, CallNudges), seeded as Grok Bot Android 1.25.0 does: said aloud,
     * or for an overheard note filed silently, and held while the line isn't ready. One diagnostic line, never its text.
     */
    public void nudge(JSONObject nudge){
        if(nudge==null)return;
        if(!execute(()->{
            String why=CallNudges.refusal(nudge,botId,callId,started.get()&&!ending,plan!=null&&plan.optBoolean("hasOverheard"),spokenUpdates);
            if(why!=null){listener.onDiagnostic("call_nudge dropped reason="+why);return;}
            spokenUpdates.add(nudge.optString("update"));String kind=nudge.optString("kind");
            JSONArray frames=CallNudges.frames(nudge,CallNudges.seedId(),System.currentTimeMillis());
            if(CallNudges.spoken(nudge)){newsOwed=true;newsIgnoreItem=lastAssistantItem();}
            if(!ready||reconnecting){if(heldSeeds.size()<8)heldSeeds.add(frames);listener.onDiagnostic("call_nudge held kind="+kind);return;}
            for(int i=0;i<frames.length();i++)send(frames.getJSONObject(i));
            listener.onDiagnostic("call_nudge injected kind="+kind);
        }))listener.onDiagnostic("call_nudge dropped reason=off_line");
    }
    private String lastAssistantItem(){synchronized(historyGuard){String id="";for(java.util.Map.Entry<String,JSONObject> e:spokenTurns.entrySet())if("assistant".equals(e.getValue().optString("speaker")))id=e.getKey();return id;}}
    /** Conversation state the harness expects alongside the end-of-call handoff; read after the call ended. */
    public JSONObject handoffLine()throws Exception{
        return new JSONObject().put("theyJustTalked",callerSpoke).put("newsOwed",newsOwed).put("receiptOwed",receiptOwed).put("alreadySpokeThisTurn",alreadySpoke);
    }
    public JSONObject recordSnapshot(String ending,long endedAtMs,long durationMs)throws Exception {
        synchronized(historyGuard){
            JSONArray turns=new JSONArray();for(java.util.Map.Entry<String,JSONObject> entry:spokenTurns.entrySet())if(finalizedTurns.contains(entry.getKey()))turns.put(new JSONObject(entry.getValue().toString()));
            return new JSONObject().put("callId",callId).put("agentId",botId).put("model","")
                .put("realtimeConversationId",realtimeConversationId==null?JSONObject.NULL:realtimeConversationId)
                .put("startedAtMs",connectedAtMs).put("endedAtMs",endedAtMs).put("durationMs",Math.max(0,durationMs))
                .put("ending",ending).put("turns",turns).put("nudges",new JSONArray()).put("harnessMayCollect",false);
        }
    }
    static JSONArray historyFrames(JSONArray turns)throws Exception {
        JSONArray frames=new JSONArray();int chars=0;
        if(turns.length()>32)throw new IllegalArgumentException("History limit");
        for(int i=0;i<turns.length();i++){
            JSONObject t=turns.getJSONObject(i);String role=t.optString("speaker",t.optString("role","")),text=t.optString("text","");
            if(!role.equals("user")&&!role.equals("assistant"))throw new IllegalArgumentException("Invalid history role");
            if(text.isBlank())continue;chars+=text.length();if(text.length()>8192||chars>32000)throw new IllegalArgumentException("History limit");
            frames.put(new JSONObject().put("type","conversation.item.create").put("item",new JSONObject()
                .put("type","message").put("role",role).put("content",new JSONArray().put(new JSONObject()
                .put("type",role.equals("user")?"input_text":"output_text").put("text",text)))));
        }return frames;
    }
    private void captureTurn(JSONObject event,String who,boolean delta)throws Exception {
        String id=event.optString("item_id","");
        if(id.isEmpty()){
            if(who.equals("user")){if(userItem.isEmpty())userItem="user-"+java.util.UUID.randomUUID();id=userItem;}
            else {if(assistantItem.isEmpty())assistantItem="assistant-"+java.util.UUID.randomUUID();id=assistantItem;}
        }
        String text=event.optString(delta?"delta":"transcript","");
        synchronized(historyGuard){
            if(terminal.get())return;
            if(who.equals("assistant")){if(suppressReplyTranscript)return;currentReplyItems.add(id);}
            JSONObject old=spokenTurns.get(id);if(delta&&old!=null)text=old.optString("text")+text;
            if(text.isBlank())return;int before=old==null?0:old.optString("text").length();
            if(text.length()>MAX_TURN_CHARS)text=text.substring(0,MAX_TURN_CHARS);
            transcriptChars+=text.length()-before;
            if(event.optString("type").endsWith(".done")||event.optString("type").endsWith(".completed"))finalizedTurns.add(id);
            spokenTurns.put(id,new JSONObject().put("id",id).put("speaker",who).put("text",text)
                .put("atMs",old==null?System.currentTimeMillis():old.getLong("atMs")));
            // A very long call keeps its newest words; reaching a limit must never end it.
            while(spokenTurns.size()>MAX_TURNS||transcriptChars>MAX_CHARS){
                java.util.Map.Entry<String,JSONObject> oldest=spokenTurns.entrySet().iterator().next();if(oldest.getKey().equals(id))break;
                String gone=oldest.getValue().optString("text");transcriptChars-=gone.length();
                if(finalizedTurns.remove(oldest.getKey())&&"user".equals(oldest.getValue().optString("speaker"))&&!gone.trim().isEmpty())droppedCallerLines++;
                spokenTurns.remove(oldest.getKey());
            }
        }
    }
    private volatile long received,protocolErrors;
    private volatile String lastProtocolClass="none",lastProtocolCode="none";
    private String activeResponseId="";
    private boolean interruptedReply,cancelRequested;
    private long callerTurn;private int turnTools;
    private final java.util.LinkedHashSet<String> interruptedItems=new java.util.LinkedHashSet<>();
    /** Fixed diagnostic tokens and counters only; never server messages, IDs or transcripts. */
    // Content-free call counters for the call_stop log line: sizes, counts and protocol event names only.
    private volatile long pcmSent,speechStarts,audioOut,heard,toolCalls,toolsServed,toolsRefused,replyAudioBytes,replyTextChars;
    private int replyPeak;private double replySumSq;
    /** Levels only, never the audio: the loudest sample and the energy of the Bot's reply so far. */
    private void measure(byte[] pcm){for(int i=0;i+1<pcm.length;i+=2){int v=(short)((pcm[i]&0xff)|(pcm[i+1]<<8));int a=Math.abs(v);if(a>replyPeak)replyPeak=a;replySumSq+=(double)v*v;}}
    private volatile int tasksRelayed,relayedCallerLines;
    /** Caller lines already handed to the Bot as a task; the end-of-call handoff skips them. */
    public int relayedCallerLines(){synchronized(historyGuard){return Math.max(0,relayedCallerLines-droppedCallerLines);}}
    /** Who spoke last on this call, as the official clients read it from the call record. */
    private String lastSpeaker(){String who="";for(JSONObject turn:spokenTurns.values())who=turn.optString("speaker");return who;}
    private int finalizedCallerLines(){synchronized(historyGuard){int n=0;for(java.util.Map.Entry<String,JSONObject> e:spokenTurns.entrySet())if(finalizedTurns.contains(e.getKey())&&"user".equals(e.getValue().optString("speaker"))&&!e.getValue().optString("text").trim().isEmpty())n++;return n;}}private volatile int seeded,toolsOffered,instructionChars;private volatile String toolNames="",seedShape="";
    private final java.util.Map<String,Integer> eventTypes=new java.util.LinkedHashMap<>();private volatile int eventsAfterReady;
    // Microphone level only: the loudest sample, frames with speech-level sound, and frames of pure zeros.
    private volatile int micPeak;private volatile long micFrames,loudFrames,zeroFrames;
    // Phase times in ms from start(): socket open, settings accepted, ready; and speech end to first reply audio.
    private volatile int poolAtDial=-1;
    private volatile long startedNanos,openMs=-1,updatedMs=-1,readyMs=-1,speechStoppedNanos,lastTtfaMs=-1,maxTtfaMs=-1;
    private long sinceStart(){return startedNanos==0?-1:(System.nanoTime()-startedNanos)/1_000_000;}
    public String protocolDiagnostics(){String types;synchronized(eventTypes){types=eventTypes.toString();}
        return "received="+received+",errors="+protocolErrors+",class="+lastProtocolClass+",code="+lastProtocolCode
        +",ready="+ready+",muted="+muted+",pcm="+pcmSent+",speech="+speechStarts+",heard="+heard+",responses="+responsesSeen+",audio_out="+audioOut
        +",voice="+(voiceId.isEmpty()?"default":"bot")+",speed="+voiceSpeed+",language="+(voiceLanguage.isEmpty()?"auto":"hint")
        +",reconnects="+reconnects+",tasks="+tasksRelayed+",tool_calls="+toolCalls+",tools_served="+toolsServed+",tools_refused="+toolsRefused+",seeded="+seeded+"["+seedShape+"],tools="+toolsOffered+"["+toolNames+"],instructions="+instructionChars
        +",pool="+poolAtDial+",open_ms="+openMs+",updated_ms="+updatedMs+",ready_ms="+readyMs+",ttfa_ms="+lastTtfaMs+",ttfa_max_ms="+maxTtfaMs
        +",after_ready="+eventsAfterReady+",mic_peak="+micPeak+",mic_frames="+micFrames+",loud="+loudFrames+",zero="+zeroFrames+",events="+types;}
    /** Roles, sizes and character classes of the seeded history, never its text. */
    static String seedShape(JSONArray frames){
        StringBuilder roles=new StringBuilder();int total=0,max=0,nonBmp=0,control=0,lone=0;
        for(int i=0;i<frames.length();i++){JSONObject item=frames.optJSONObject(i)==null?null:frames.optJSONObject(i).optJSONObject("item");if(item==null)continue;
            roles.append("user".equals(item.optString("role"))?'U':'A');JSONArray content=item.optJSONArray("content");String text=content==null||content.optJSONObject(0)==null?"":content.optJSONObject(0).optString("text");
            total+=text.length();max=Math.max(max,text.length());
            for(int c=0;c<text.length();c++){char ch=text.charAt(c);
                if(Character.isHighSurrogate(ch)){if(c+1<text.length()&&Character.isLowSurrogate(text.charAt(c+1))){nonBmp++;c++;}else lone++;}
                else if(Character.isLowSurrogate(ch))lone++;else if(ch<32&&ch!='\n'&&ch!='\t')control++;}}
        return roles+" chars="+total+" max="+max+" nonbmp="+nonBmp+" lone="+lone+" ctrl="+control;
    }
    private static String responseId(JSONObject event){
        JSONObject response=event.optJSONObject("response");
        String id=event.optString("response_id",response==null?"":response.optString("id",""));
        if(id.length()>256)throw new IllegalArgumentException("Response identifier limit");
        return id;
    }
    private static void validateIdentifier(JSONObject object,String key){
        if(object==null)return;Object value=object.opt(key);
        if(value!=null&&value!=JSONObject.NULL&&(!(value instanceof String)||((String)value).length()>256))
            throw new IllegalArgumentException("Voice identifier limit");
    }
    private static void validateIdentifiers(JSONObject event){
        for(String key:EVENT_ID_KEYS)validateIdentifier(event,key);
        validateIdentifier(event.optJSONObject("response"),"id");
        validateIdentifier(event.optJSONObject("item"),"id");
        validateIdentifier(event.optJSONObject("conversation"),"id");
    }
    private boolean belongsToCurrentReply(JSONObject event){
        String id=responseId(event);
        return id.isEmpty()||activeResponseId.isEmpty()||id.equals(activeResponseId);
    }
    private void interruptReply(){
        if(replyInFlight||listener.hasUnheardReplyAudio()){
            synchronized(historyGuard){
                // Only the newest matter: late words come for the reply just interrupted.
                interruptedItems.addAll(currentReplyItems);while(interruptedItems.size()>256)interruptedItems.remove(interruptedItems.iterator().next());
                discardUnheardReply();
            }
        }
        interruptedReply=true;
    }
    private void protocolError(JSONObject event){
        JSONObject fault=event.optJSONObject("error");if(fault==null)fault=event;
        String kind=fault.optString("type","");
        lastProtocolClass=PROTOCOL_CLASSES.contains(kind)?kind:"unrecognized";
        String code=fault.optString("code","");
        lastProtocolCode=PROTOCOL_CODES.contains(code)?code:"unrecognized";
        protocolErrors++;
        if(reconnecting&&!settingsAccepted){listener.onDiagnostic("call_reconnect refused class="+lastProtocolClass);droppedConversationId=null;redialLater();return;}
        // Our reply request was refused before any response started: free the line for the next one.
        if(ready&&settingsAccepted&&awaitingCreated){awaitingCreated=false;replyInFlight=false;settleIfQuiet();}
        if(!ready||!settingsAccepted||"authentication_error".equals(kind))fail("Grok refused the voice session or one of its requests.");
        // Live request errors do not imply a closed session. Preserve turn ownership;
        // a subsequent response event or socket close provides the definitive state.
    }
    private volatile boolean ready;
    private volatile boolean settingsAccepted,settingsSent;
    private final String voiceId,voiceLanguage;private final double voiceSpeed;
    /** A call is live once Grok confirmed its settings; a drop before that is a failed start, not a dropped call. */
    private boolean live(){return ready&&settingsAccepted;}
    boolean isLive(){return live();}
    static final long SETTINGS_DEADLINE_MS=10000;
    private final Set<String> pendingHistory=new HashSet<>();
    private boolean callerSpeaking,replyInFlight,callerSpoke,alreadySpoke,newsOwed,receiptOwed,toolReplyOwed,announcedSpeaking;
    /** Lookups started in the current caller turn; older turns' lookups cannot produce its answer. */
    private long responsesSeen;private int pendingLookups;
    static final long THINKING_FALLBACK_MS=8000,GREETING_GRACE_MS=15000;
    volatile long greetingGraceMs=GREETING_GRACE_MS;
    // Tests shorten this so the deadline's guard can be checked without waiting out the real 10 s.
    volatile long settingsDeadlineMs=SETTINGS_DEADLINE_MS;
    volatile long thinkingFallbackMs=THINKING_FALLBACK_MS;

    public NativeVoiceSession(BotAccount account,JSONObject selectedBot,Listener listener) {
        this(account,selectedBot,listener,30000);
    }
    NativeVoiceSession(BotAccount account,JSONObject selectedBot,Listener listener,long timeoutMillis) {
        this(account::backend,selectedBot,null,new PcmCodec(){
            public String encode(byte[] pcm){return Base64.encodeToString(pcm,Base64.NO_WRAP);}
            public byte[] decode(String text){return Base64.decode(text,Base64.DEFAULT);}
        },listener,timeoutMillis);
    }
    NativeVoiceSession(Backend backend,JSONObject selectedBot,WireFactory factory,PcmCodec codec,Listener listener){
        this(backend,selectedBot,factory,codec,listener,30000);
    }
    NativeVoiceSession(Backend backend,JSONObject selectedBot,WireFactory factory,PcmCodec codec,Listener listener,long startupTimeoutMillis){
        if(startupTimeoutMillis<=0)throw new IllegalArgumentException("Startup deadline must be positive");
        this.startupTimeoutMillis=startupTimeoutMillis;
        this.backend=backend;this.listener=listener;this.codec=codec;
        this.usesRealWire=factory==null;
        this.wireFactory=factory==null?this::openRealWire:factory;
        botId=selectedBot.optString("id","").trim();botName=selectedBot.optString("name","").trim();
        voiceId=selectedBot.optString("voiceId","");voiceLanguage=selectedBot.optString("voiceLanguage","");
        double speed=selectedBot.optDouble("voiceSpeed",1);voiceSpeed=Double.isFinite(speed)&&speed>0?speed:1;
    }
    private Wire openRealWire(HttpUrl url,String secret,WireEvents events){
        Request request=new Request.Builder().url(url).header("Sec-WebSocket-Protocol","xai-client-secret."+secret).build();
        AtomicBoolean reported=new AtomicBoolean();
        WebSocket websocket=http.newWebSocket(request,new WebSocketListener(){
            @Override public void onOpen(WebSocket ws,Response response){events.opened();}
            @Override public void onMessage(WebSocket ws,String text){events.message(text);}
            @Override public void onMessage(WebSocket ws,ByteString bytes){fail("Grok voice returned an unexpected audio format.");}
            @Override public void onFailure(WebSocket ws,Throwable error,Response response){events.failed(response==null?null:response.code());}
            // OkHttp reports the server's close frame through onClosing and only calls onClosed after our
            // own close; answer the close and report it once, with its code (1000, 1008, 4001 are final).
            @Override public void onClosing(WebSocket ws,int code,String reason){if(reported.compareAndSet(false,true))events.closedWith(code);ws.close(1000,null);}
            @Override public void onClosed(WebSocket ws,int code,String reason){if(reported.compareAndSet(false,true))events.closedWith(code);}
        });
        return new Wire(){public boolean send(String text){return websocket.send(text);}public long queueSize(){return websocket.queueSize();}public void cancel(){websocket.cancel();}};
    }
    public void start() {
        if(!started.compareAndSet(false,true)||terminal.get())return;startedNanos=System.nanoTime();
        startupDeadline=startupWatchdog.schedule(()->fail("Grok voice did not become ready in time."),startupTimeoutMillis,TimeUnit.MILLISECONDS);
        execute(()->{
            if(botId.isEmpty()||botName.isEmpty()){fail("Choose a Grok Bot before starting voice.");return;}
            emit(()->listener.onState("Connecting · read-only voice preview"));
            try {
                if(terminal.get())return;
                startupGuard.check();
                if(!planDeferred){
                    JSONObject rawPlan=preparedPlan!=null?preparedPlan:backend.request("VoiceCallHarnessSession",sessionRequest(botId,botName));
                    preparedPlan=null;
                    if(terminal.get())return;
                    plan=filterPlan(rawPlan);
                }
                if(terminal.get())return;
                JSONObject credential=preparedCredential!=null?preparedCredential:backend.request("MintSandVoiceCallSecret",new JSONObject());
                preparedCredential=null;
                if(terminal.get())return;
                startupGuard.check();
                dial(credential,null);

            } catch(Exception failure){fail(setupFailure(failure));}
        });
    }
    static String setupFailure(Exception failure){
        // GrokCore.Failure is generated locally with fixed safe messages; arbitrary exceptions may contain credentials.
        if(failure instanceof GrokCore.Failure&&failure.getMessage()!=null&&!failure.getMessage().isBlank())return failure.getMessage();
        return "Could not open this Grok Bot voice preview. Sign in again or try a new call.";
    }
    static String websocketFailure(Integer status){
        return status!=null&&status>=100&&status<=599
            ?"Grok voice connection failed (HTTP "+status+"). Start a new call to try again."
            :"Grok voice connection failed. Start a new call to try again.";
    }
    static HttpUrl voiceUrl(String raw,String model)throws Exception {
        URI uri=new URI(raw);
        if(!"wss".equalsIgnoreCase(uri.getScheme())||!"api.x.ai".equalsIgnoreCase(uri.getHost())
                ||uri.getRawUserInfo()!=null||uri.getRawFragment()!=null||(uri.getPort()!=-1&&uri.getPort()!=443))
            throw new IllegalArgumentException("Invalid voice destination");
        // OkHttp represents a secure WebSocket request with its HTTPS URL internally.
        return HttpUrl.get("https"+raw.substring(raw.indexOf(':'))).newBuilder().setQueryParameter("model",model).build();
    }
    /** Opens one socket generation; after a redial, events from an older socket are ignored. */
    private void dial(JSONObject credential,String conversationId)throws Exception {
        String secret=credential.optString("clientSecret","");
        String model=credential.optString("model","");
        if(credential.optLong("expiresAtUnixSeconds",0)<=System.currentTimeMillis()/1000)throw new IllegalArgumentException();
        if(secret.isEmpty()||model.isEmpty()||!SECRET_PATTERN.matcher(secret).matches())throw new IllegalArgumentException();
        HttpUrl url=voiceUrl(credential.getString("websocketUrl"),model);
        if(conversationId!=null)url=url.newBuilder().setQueryParameter("conversation_id",conversationId).build();
        if(terminal.get())return;
        long generation=++socketGeneration;poolAtDial=HTTP.connectionPool().idleConnectionCount();
        socket=wireFactory.open(url,secret,new WireEvents(){
            boolean current(){return generation==socketGeneration;}
            public void opened(){if(!current())return;synchronized(historyGuard){if(terminal.get())return;
                // The call started at its first connection; a redial must not move it, or the saved record's timing no longer adds up.
                if(!didConnect){didConnect=true;connectedAtMs=System.currentTimeMillis();}if(openMs<0)openMs=sinceStart();}enqueueEvent(()->{if(current())NativeVoiceSession.this.opened();});}
            public void message(String text){if(!current())return;if(text.length()>MAX_EVENT){fail("Voice returned an oversized event.");return;}
                // Signal barge-in before queueing so any audio deltas already waiting on worker skip Base64 decode.
                if(text.length()<512&&text.contains("\"input_audio_buffer.speech_started\""))interruptEpoch.incrementAndGet();
                final long enqueuedEpoch=interruptEpoch.get();
                enqueueEvent(()->{if(current())event(text,enqueuedEpoch);});}
            public void failed(Integer status){if(!current())return;
                if(ending&&status==null){execute(()->{replyInFlight=false;announceEndingIfReady();});}
                else if(reconnecting)execute(()->{if(current())redialLater();});
                else if(live()&&status==null)lineLost("The voice connection was interrupted. Start a new voice chat to reconnect.",-1);
                else fail(websocketFailure(status));
            }
            public void closed(){closedWith(-1);}
            public void closedWith(int code){if(!current())return;
                if(!ending&&(code==1000||code==1008||code==4001)){finalClose(code,"The voice connection closed unexpectedly. Start a new voice chat to reconnect.");return;}
                if(ending){execute(()->{replyInFlight=false;announceEndingIfReady();});}
                else if(reconnecting)execute(()->{if(current())redialLater();});
                else if(live())lineLost("The voice connection closed unexpectedly. Start a new voice chat to reconnect.",code);
                else fail("Grok voice closed before the session became ready. Start a new voice chat to try again.");
            }
        });
        if(terminal.get())socket.cancel();
    }
    static final int RECONNECT_ATTEMPTS=20;static final long RECONNECT_DIAL_MS=15000;
    /** Android 1.17.0's "# Current time" section, added after the Bot's instructions so it knows the caller's day and time. */
    static String currentTimeSection(long startedAtMs,java.time.ZoneId zone){
        java.time.ZonedDateTime at=java.time.Instant.ofEpochMilli(startedAtMs).atZone(zone);
        String spoken=at.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy 'at' h:mm a O",java.util.Locale.US));
        return "# Current time\nThe call started at "+spoken+" (timezone "+zone.getId()+");\nsome time may have passed since then. Do not infer anyone's location from it."
            +"\nThis is silent background context. Do not respond to this.\nIf they ask what day it is, or what today is, answer from this. Do not announce it otherwise."
            +"\nAs YYYY-MM-DD, today is "+at.toLocalDate()+".";
    }
    static final String RESUME="The line dropped for a moment and is back now. Say so in one short phrase, without apologising at length.";
    /** The official clients' resume line: finish an interrupted answer, or pick up after the caller's last words. */
    static String resumeInstructions(String lastSpeaker){
        return RESUME+("assistant".equals(lastSpeaker)?" You were in the middle of answering; finish that answer from where the caller last heard you, without repeating what you already said."
            :" Then pick up exactly where the conversation left off. If the caller had asked something you had not answered yet, answer it now.");
    }
    volatile int reconnectAttempts=RECONNECT_ATTEMPTS;volatile long reconnectBaseMs=1000;
    private volatile boolean reconnecting;private volatile long socketGeneration;private int reconnectAttempt,reconnects;
    private String droppedConversationId,lostReason="",resumeSpeaker="";private boolean owesResume,awaitingCreated;
    /** Lookup results that finished while the line was down; their function calls live in the dropped conversation. */
    private final java.util.ArrayList<JSONObject> heldOutputs=new java.util.ArrayList<>();
    /**
     * Like the official Android client, a live call whose line drops redials instead of ending:
     * a fresh credential, the same conversation, backoff from 1 s to 10 s, up to 20 tries. Policy
     * (1008) and superseded (4001) closes are final, as in the official clients.
     */
    private void lineLost(String safe,int code){
        if(code==1000||code==1008||code==4001){finalClose(code,safe);return;}
        if(ending||terminal.get()){disconnect(safe);return;}
        execute(()->{
            if(reconnecting||!live())return;
            reconnecting=true;ready=false;settingsAccepted=false;settingsSent=false;lostReason=safe;reconnectAttempt=0;reconnects++;
            listener.onDiagnostic("call_reconnect lost code="+code);
            synchronized(historyGuard){droppedConversationId=realtimeConversationId;resumeSpeaker=replyInFlight?"assistant":lastSpeaker();}
            owesResume=replyInFlight||(callerSpoke&&!alreadySpoke);
            replyInFlight=false;callerSpeaking=false;
            Wire old=socket;socketGeneration++;if(old!=null)old.cancel();
            emit(()->listener.onState("Reconnecting"));
            redialLater();
        });
    }
    // Reconnect requests get their own threads: one stuck on a dead network must not hold up the next try.
    private final java.util.concurrent.ExecutorService redials=Executors.newCachedThreadPool(r->{Thread t=new Thread(r,"grok-voice-redial");t.setDaemon(true);return t;});
    /** The watch has a network again: drop any attempt stuck on the old one and redial now. */
    boolean isReconnecting(){return reconnecting;}
    public void networkAvailable(){execute(()->{if(!reconnecting||terminal.get())return;HTTP.connectionPool().evictAll();listener.onDiagnostic("call_reconnect network_back");redialNow=true;redialLater();});}
    private boolean redialNow;
    /** Optional backend for redials (fresh connections); the call's own backend otherwise. */
    volatile Backend redialBackend;
    /** A clean (1000) close is Grok ending the call; policy (1008) and superseded (4001) closes drop it. Never redialled. */
    private void finalClose(int code,String safe){
        listener.onDiagnostic("call_closed code="+code);
        if(code==1000)finish("Grok ended the call.",false);else disconnect(reconnecting?lostReason:safe);
    }
    private void redialLater(){
        if(terminal.get()||!reconnecting)return;
        if(reconnectAttempt>=reconnectAttempts){listener.onDiagnostic("call_reconnect gave_up attempts="+reconnectAttempt);disconnect(lostReason);return;}
        // An attempt that opened but died before confirmation must not leave audio admitted for the next socket.
        if(ready){ready=false;emit(()->listener.onState("Reconnecting"));}settingsSent=false;settingsAccepted=false;
        long delay=reconnectAttempt==0||redialNow?0:Math.min(10000,(long)(reconnectBaseMs*Math.pow(1.2,reconnectAttempt-1)));redialNow=false;
        reconnectAttempt++;long generation=++socketGeneration;listener.onDiagnostic("call_reconnect attempt="+reconnectAttempt+" delay_ms="+delay);
        Wire old=socket;if(old!=null)old.cancel();
        try{worker.schedule(()->{
            try{redials.execute(()->{
                if(terminal.get()||!reconnecting||generation!=socketGeneration)return;
                if(usesRealWire)prewarm();
                try{JSONObject credential=(redialBackend!=null?redialBackend:backend).request("MintSandVoiceCallSecret",new JSONObject());
                    execute(()->{if(!reconnecting||generation!=socketGeneration)return;
                        try{startupGuard.check();}catch(Exception changed){fail(setupFailure(changed));return;}
                        dial(credential,droppedConversationId);watchDial(socketGeneration);});
                }catch(Exception failed){listener.onDiagnostic("call_reconnect mint_failed");execute(()->{if(generation==socketGeneration)redialLater();});}
            });}catch(java.util.concurrent.RejectedExecutionException busy){listener.onDiagnostic("call_reconnect busy");execute(this::redialLater);}
        },delay,TimeUnit.MILLISECONDS);}catch(java.util.concurrent.RejectedExecutionException ignored){}
    }
    /** A redial that hasn't had its settings confirmed within 15 s is abandoned for the next try. */
    private void watchDial(long generation){
        try{worker.schedule(()->execute(()->{if(reconnecting&&generation==socketGeneration&&!settingsAccepted)redialLater();}),RECONNECT_DIAL_MS,TimeUnit.MILLISECONDS);}
        catch(java.util.concurrent.RejectedExecutionException ignored){}
    }
    /** Back on the line: replay this call's turns if the server started a new conversation, then owe the caller a word. */
    private void resumeAfterReconnect()throws Exception {
        String dropped=droppedConversationId,now;droppedConversationId=null;synchronized(historyGuard){now=realtimeConversationId;}
        boolean resumed=dropped!=null&&dropped.equals(now);
        if(resumed){for(JSONObject held:heldOutputs)send(held);}
        else{JSONArray frames=replayFrames();for(int i=0;i<frames.length();i++)send(frames.getJSONObject(i));
            // A new conversation never saw those function calls; their results would be orphans.
            toolReplyOwed=false;}
        heldOutputs.clear();
        if(owesResume){owesResume=false;requestReply(resumeInstructions(resumeSpeaker));}else payToolReply();
    }
    /** This call's settled turns, newest first up to 20 turns or 12,000 characters, as conversation items. */
    private JSONArray replayFrames()throws Exception {
        java.util.ArrayList<JSONObject> settled=new java.util.ArrayList<>();
        synchronized(historyGuard){for(java.util.Map.Entry<String,JSONObject> entry:spokenTurns.entrySet())if(finalizedTurns.contains(entry.getKey()))settled.add(entry.getValue());}
        java.util.ArrayList<JSONObject> kept=new java.util.ArrayList<>();int chars=0;
        for(int i=settled.size()-1;i>=0&&kept.size()<20;i--){String text=settled.get(i).optString("text");if(text.isBlank())continue;if(chars+text.length()>12000)break;chars+=text.length();kept.add(0,new JSONObject().put("speaker",settled.get(i).optString("speaker")).put("text",text));}
        return historyFrames(new JSONArray(kept));
    }
    /** The output format Grok confirms (type and rate only), to check it matches the 24 kHz the watch plays at. */
    static String outputFormat(JSONObject e){
        JSONObject session=e.optJSONObject("session"),audio=session==null?null:session.optJSONObject("audio");
        JSONObject out=audio==null?null:audio.optJSONObject("output"),format=out==null?null:out.optJSONObject("format");
        String type=format==null?"none":format.optString("type","none");if(!OUTPUT_FORMAT_PATTERN.matcher(type).matches())type="other";
        return "session_output type="+type+" rate="+(format==null?-1:format.optInt("rate",-1));
    }
    private void opened()throws Exception {
        if(terminal.get())return;
        if(plan==null){socketOpenWaitingPlan=true;return;}
        sendSessionUpdate();
    }
    private void sendSessionUpdate()throws Exception {
        if(terminal.get())return;
        JSONObject format=new JSONObject().put("type","audio/pcm").put("rate",24000);
        JSONObject transcription=new JSONObject().put("model","grok-transcribe");if(!voiceLanguage.isEmpty())transcription.put("language_hint",voiceLanguage);
        JSONObject audio=new JSONObject().put("input",new JSONObject().put("format",format).put("transcription",transcription))
                .put("output",new JSONObject().put("format",format).put("speed",voiceSpeed));
        instructionChars=plan.getString("instructions").length();JSONArray offered=plan.getJSONArray("tools");toolsOffered=offered.length();
        StringBuilder names=new StringBuilder();for(int i=0;i<offered.length();i++){String name=offered.optJSONObject(i)==null?"":offered.optJSONObject(i).optString("name");if(TOOL_NAME_PATTERN.matcher(name).matches()){if(names.length()>0)names.append(' ');names.append(name);}}toolNames=names.toString();
        String instructions=plan.getString("instructions")+"\n\n"+currentTimeSection(connectedAtMs>0?connectedAtMs:System.currentTimeMillis(),java.time.ZoneId.systemDefault());
        JSONObject session=new JSONObject().put("instructions",instructions)
                .put("tools",plan.getJSONArray("tools")).put("turn_detection",new JSONObject().put("type","server_vad"))
                .put("audio",audio).put("resumption",new JSONObject().put("enabled",true));
        // The Bot's chosen voice, as the official clients send it; otherwise Grok's default.
        if(!voiceId.isEmpty())session.put("voice",voiceId);
        send(new JSONObject().put("type","session.update").put("session",session));
        // Like the official clients, audio may follow the settings on the same ordered socket at
        // once; waiting for session.updated cost about 0.8 s. History, when given, still waits.
        if(historyAvailable&&historicalTurns.length()==0&&!terminal.get()){settingsSent=true;historySeeded=true;
            // A redial waits for Grok to confirm the settings and for the replay before audio flows again.
            if(!reconnecting)admitReady();}
    }
    private final java.util.concurrent.atomic.AtomicLong interruptEpoch=new java.util.concurrent.atomic.AtomicLong();
    public void sendPcm(byte[] pcm) {
        if(pcm==null||pcm.length==0||pcm.length>16384||pcm.length%2!=0||terminal.get()||muted||ending)return;
        if(!pcmSlots.tryAcquire()){fail("Microphone could not keep up with this voice connection.");return;}
        int peak=0;for(int i=0;i+1<pcm.length;i+=2){int sample=Math.abs((short)((pcm[i]&0xff)|(pcm[i+1]<<8)));if(sample>peak)peak=sample;}
        micFrames++;if(peak>micPeak)micPeak=peak;if(peak>=2000)loudFrames++;if(peak==0)zeroFrames++;
        byte[] copy=Arrays.copyOf(pcm,pcm.length);
        if(!execute(()->{
            try {if(ready&&!muted&&!ending){sendAudioAppend(codec.encode(copy));pcmSent+=copy.length;}}
            finally{Arrays.fill(copy,(byte)0);pcmSlots.release();}
        })){Arrays.fill(copy,(byte)0);pcmSlots.release();}
    }
    /** Builds the pure-ASCII audio append frame without JSONObject/LinkedHashMap/escaping/getBytes overhead. */
    private void sendAudioAppend(String encoded){
        if(reconnecting||terminal.get())return;
        StringBuilder sb=new StringBuilder(46+encoded.length());
        sb.append("{\"type\":\"input_audio_buffer.append\",\"audio\":\"").append(encoded).append("\"}");
        sendRaw(sb.toString(),sb.length());
    }
    public void cancelReply(){interruptEpoch.incrementAndGet();execute(()->cancelReplyNow());}
    private void cancelReplyNow()throws Exception {
        interruptReply();
        emit(()->listener.onPlaybackInterrupted());
        if(replyInFlight&&!cancelRequested){cancelRequested=true;send(new JSONObject().put("type","response.cancel"));}
        else if(!replyInFlight)emit(()->listener.onState("speechidle"));
    }
    static final int MUTE_SILENCE_BYTES=28800;
    public void mute(boolean value){
        boolean closing=value&&!muted;muted=value;
        // Like the official Android client: muting mid-sentence sends 600 ms of silence so Grok ends the turn.
        if(closing)execute(()->{if(ready&&callerSpeaking&&!ending&&!terminal.get()){byte[] silence=new byte[MUTE_SILENCE_BYTES/2];
            String encoded=codec.encode(silence);
            for(int i=0;i<2;i++){sendAudioAppend(encoded);pcmSent+=silence.length;}}});
    }
    static final String LOST="Your watch lost its connection.";
    /** The network carrying this call disappeared; its socket cannot recover. */
    public void networkLost(){if(live())lineLost(LOST,-1);else if(!reconnecting)fail(LOST);}
    public void end(){finish("Call ended.",false);}
    /** Service acknowledges that the final native speech has actually left AudioTrack. */
    public void completeAfterPlayback(){execute(()->{if(ending&&!replyInFlight)finish("Grok ended the call.",false);});}
    private void requestGracefulEnd(){
        if(ending)return;ending=true;muted=true;emit(()->listener.onState("finishing"));
        // Synthesis may deliver tens of seconds ahead of real-time playback. Do not cut
        // accepted PCM at an arbitrary wall-clock delay; the service acknowledges drain.
        // VoiceService ends a goodbye that never finishes (CallStatus.forgotten), and hanging up still works.
        announceEndingIfReady();
    }
    private void announceEndingIfReady(){
        if(ending&&!replyInFlight&&!endingAnnounced){endingAnnounced=true;emit(()->listener.onState("ending"));}
    }

    /**
     * For large unescaped response.audio.delta / response.output_audio.delta frames, splices out the raw Base64
     * delta before handing the tiny header JSON to JSONObject so JSONTokener doesn't copy 30 KB char-by-char.
     * Falls back to full JSONObject(raw) on any escape, ambiguity, or non-audio event.
     */
    private static JSONObject parseEvent(String raw,String[] fastDelta)throws Exception {
        if(raw.length()>128&&(raw.contains("\"response.audio.delta\"")||raw.contains("\"response.output_audio.delta\""))){
            int key=raw.indexOf("\"delta\":\"");
            if(key>=0&&raw.indexOf("\"delta\":",key+9)<0){
                int start=key+9,end=raw.indexOf('"',start);
                if(end>start){
                    int esc=raw.indexOf('\\',start);
                    if(esc<0||esc>=end){
                        JSONObject header=new JSONObject(raw.substring(0,start)+raw.substring(end));
                        String t=header.optString("type","");
                        if(("response.audio.delta".equals(t)||"response.output_audio.delta".equals(t))&&header.has("delta")){
                            fastDelta[0]=raw.substring(start,end);
                            return header;
                        }
                    }
                }
            }
        }
        return new JSONObject(raw);
    }

    private void event(String raw,long enqueuedEpoch)throws Exception {
        int eventBytes=raw.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        if(eventBytes>MAX_EVENT){fail("Voice returned an oversized event.");return;}
        received+=eventBytes;
        String[] fastDelta={null};
        JSONObject e=parseEvent(raw,fastDelta);validateIdentifiers(e);String type=e.optString("type","");
        String counted=isEventType(type)?type:"other";synchronized(eventTypes){eventTypes.merge(counted,1,Integer::sum);}if(ready)eventsAfterReady++;
        if(!ready&&!PRE_READY_EVENTS.contains(type))return;
        switch(type) {
            case "conversation.created":
                JSONObject conversation=e.optJSONObject("conversation");if(conversation!=null){String id=conversation.optString("id","");if(!id.isEmpty()&&id.length()<=256)synchronized(historyGuard){realtimeConversationId=id;}}break;
            case "session.created":break; // Created precedes acceptance of our actual settings.
            case "session.updated":if(updatedMs<0)updatedMs=sinceStart();
                listener.onDiagnostic(outputFormat(e));
                if(!settingsAccepted){settingsAccepted=true;
                    // Audio already flows; the account and Bot must still be the ones this call started with.
                    if(ready)try{startupGuard.check();}catch(Exception changed){fail(setupFailure(changed));break;}
                    if(reconnecting){listener.onDiagnostic("call_reconnect confirmed attempts="+reconnectAttempt);reconnecting=false;reconnectAttempt=0;resumeAfterReconnect();admitReady();}
                    seedHistoryIfReady();}
                break;
            case "conversation.item.created":case "conversation.item.added":
                JSONObject item=e.optJSONObject("item");if(item!=null&&pendingHistory.remove(item.optString("id","")))admitReady();break;
            case "input_audio_buffer.speech_started":
                userItem="";callerSpoke=true;callerSpeaking=true;alreadySpoke=false;speechStarts++;
                callerTurn++;turnTools=0;toolReplyOwed=false;pendingLookups=0;interruptReply();
                // server_vad has already cancelled generation. Only stop local playback.
                emit(()->listener.onSpeechStarted());break;
            case "input_audio_buffer.speech_stopped":callerSpeaking=false;speechStoppedNanos=System.nanoTime();emit(()->listener.onState("Thinking"));
                // Speech detection can end on noise that never becomes a reply. Without
                // a response or lookup, return to Listening instead of thinking forever.
                long turn=callerTurn,seenBefore=responsesSeen;
                try{worker.schedule(()->{if(terminal.get()||ending||reconnecting||callerSpeaking||replyInFlight||pendingLookups>0||callerTurn!=turn||responsesSeen!=seenBefore)return;
                    emit(()->listener.onState("speechidle"));},thinkingFallbackMs,TimeUnit.MILLISECONDS);}catch(java.util.concurrent.RejectedExecutionException ignored){}
                break;
            case "response.created":awaitingCreated=false;replyAudioBytes=0;replyTextChars=0;replyPeak=0;replySumSq=0;
                activeResponseId=responseId(e);interruptedReply=callerSpeaking;cancelRequested=false;responsesSeen++;
                synchronized(historyGuard){assistantItem="";currentReplyItems.clear();suppressReplyTranscript=callerSpeaking;}
                replyInFlight=true;announcedSpeaking=false;break;
            case "response.done":case "response.cancelled":
                if(!belongsToCurrentReply(e))break;
                // Counts and levels only. At the 24 kHz asked for, speech runs about 12 to 18 characters a second (far
                // fewer would mean Grok sent another rate); the peak and average level show how loud Grok's voice arrives.
                if(replyAudioBytes>0)listener.onDiagnostic("reply_audio ms_at_24k="+replyAudioBytes*1000/(2*24000)+" chars="+replyTextChars
                    +" peak="+replyPeak+" rms_dbfs="+Math.round(20*Math.log10(Math.max(1e-9,Math.sqrt(replySumSq/(replyAudioBytes/2))/32768))));
                replyInFlight=false;announcedSpeaking=false;
                // A lookup still running will produce the spoken answer; keep showing Thinking.
                if(ending)announceEndingIfReady();else{emit(()->listener.onState(pendingLookups>0?"Thinking":"speechidle"));payToolReply();}break;
            case "response.audio.delta":case "response.output_audio.delta":
                if(enqueuedEpoch==interruptEpoch.get()&&!callerSpeaking&&!interruptedReply&&belongsToCurrentReply(e)){String encoded=fastDelta[0]!=null?fastDelta[0]:e.optString("delta","");
                    if(!encoded.isEmpty()){byte[] pcm=codec.decode(encoded);
                        if(pcm.length%2!=0)throw new IllegalArgumentException();alreadySpoke=true;receiptOwed=false;audioOut+=pcm.length;replyAudioBytes+=pcm.length;measure(pcm);
                        if(speechStoppedNanos!=0){lastTtfaMs=(System.nanoTime()-speechStoppedNanos)/1_000_000;maxTtfaMs=Math.max(maxTtfaMs,lastTtfaMs);speechStoppedNanos=0;}
                        if(!announcedSpeaking){announcedSpeaking=true;emit(()->listener.onState("Speaking"));}emit(()->listener.onAudio(pcm));}}
                break;
            case "conversation.item.input_audio_transcription.updated":case "conversation.item.input_audio_transcription.completed":
                if(type.endsWith(".completed"))heard++;captureTurn(e,"user",false);caption("You",e.optString("transcript",""));break;
            case "response.audio_transcript.delta":case "response.output_audio_transcript.delta":
                if(!interruptedReply&&belongsToCurrentReply(e)&&!interruptedItems.contains(e.optString("item_id",""))){replyTextChars+=e.optString("delta","").length();captureTurn(e,"assistant",true);}break;
            case "response.audio_transcript.done":case "response.output_audio_transcript.done":
                if(!interruptedReply&&belongsToCurrentReply(e)&&!interruptedItems.contains(e.optString("item_id",""))){captureTurn(e,"assistant",false);caption(botName,e.optString("transcript",""));
                    // A new turn since the news came in: the caller has heard it.
                    String said=e.optString("item_id","");if(said.isEmpty())said=assistantItem;if(newsOwed&&!said.equals(newsIgnoreItem))newsOwed=false;}break;
            case "response.function_call_arguments.done":if(!interruptedReply&&belongsToCurrentReply(e))tool(e);break;
            case "error":protocolError(e);break;
            default:break;
        }
    }
    private void seedHistoryIfReady()throws Exception {
        if(!settingsAccepted||!historyAvailable||historySeeded||terminal.get())return;
        startupGuard.check();
        JSONArray seeds=historyFrames(historicalTurns);historySeeded=true;seeded=seeds.length();seedShape=seedShape(seeds);
        for(int i=0;i<seeds.length();i++){
            JSONObject seed=seeds.getJSONObject(i);String id="history-"+java.util.UUID.randomUUID();
            seed.getJSONObject("item").put("id",id);pendingHistory.add(id);
        }
        for(int i=0;i<seeds.length();i++){send(seeds.getJSONObject(i));if(terminal.get())return;}
        historicalTurns=new JSONArray();admitReady();
    }
    private void admitReady(){
        if(!ready&&(settingsAccepted||settingsSent)&&historySeeded&&pendingHistory.isEmpty()&&!terminal.get()){
            try{startupGuard.check();}catch(Exception changed){fail(setupFailure(changed));return;}
            if(terminal.get())return;
            ready=true;if(readyMs<0)readyMs=sinceStart();cancelStartupDeadline();
            // Finished work that came in while the line wasn't ready goes in now, in order.
            if(!heldSeeds.isEmpty()){int held=heldSeeds.size();
                try{for(JSONArray frames:heldSeeds)for(int i=0;i<frames.length();i++)send(frames.getJSONObject(i));}catch(Exception unsent){fail("Grok voice could not process this call safely.");return;}
                heldSeeds.clear();listener.onDiagnostic("call_nudge injected held="+held);}
            // The caller goes first, as in the official clients: the Bot's greeting plays only after 15 s with no speech.
            try{worker.schedule(()->execute(this::greetIfQuiet),greetingGraceMs,TimeUnit.MILLISECONDS);}catch(java.util.concurrent.RejectedExecutionException ignored){}
            // Settings that are never confirmed would leave a call that can't hear the caller.
            // The deadline belongs to this socket only: a later redial has its own dial watchdog.
            long generation=socketGeneration;
            if(!settingsAccepted&&reconnects==0)try{worker.schedule(()->execute(()->{if(!settingsAccepted&&!reconnecting&&generation==socketGeneration&&!terminal.get())fail("Grok voice did not accept the call settings. Start a new call.");}),settingsDeadlineMs,TimeUnit.MILLISECONDS);}catch(java.util.concurrent.RejectedExecutionException ignored){}emit(()->listener.onState("Listening · read-only voice preview"));emit(()->listener.onReady());
        }
    }
    private void greetIfQuiet()throws Exception {
        if(terminal.get()||ending||callerSpoke||replyInFlight||responsesSeen>0||reconnects>0||plan==null)return;
        JSONObject greeting=plan.optJSONObject("greeting");String direction=greeting==null?"":greeting.optString("direction","");
        if(!direction.isBlank())requestReply(direction);
    }
    private void caption(String who,String text){if(!text.isBlank())emit(()->listener.onCaption(who,text.substring(0,Math.min(text.length(),8000))));}
    private void requestReply(String instructions)throws Exception {
        JSONObject response=new JSONObject();
        if(instructions!=null&&!instructions.isBlank())response.put("instructions",instructions);
        send(new JSONObject().put("type","response.create").put("response",response));
        replyInFlight=true;awaitingCreated=true;
    }
    private void tool(JSONObject e)throws Exception {
        String id=e.optString("call_id",""),name=e.optString("name","");toolCalls++;
        if(id.isEmpty()){fail("Grok returned a tool call without an identifier.");return;}
        if(calls.contains(id))return; // One execution per function-call ID, including refusals.
        // A Bot stuck in a loop of lookups; the count starts again when the caller speaks.
        if(++turnTools>128){finish("Call preview reached its tool limit.",false);return;}
        calls.add(id);
        if(!CALL_TOOLS.contains(name)||!offered.contains(name)) {
            toolResultWithReply(id,new JSONObject().put("error","This watch can't do that action."));return;
        }
        if("end_the_call".equals(name)){toolOutput(id,new JSONObject().put("hangUp",true));requestGracefulEnd();return;}
        JSONObject input=new JSONObject(e.optString("arguments","{}"));
        JSONObject line=new JSONObject().put("theyJustTalked",callerSpoke).put("newsOwed",newsOwed)
                .put("receiptOwed",receiptOwed).put("alreadySpokeThisTurn",alreadySpoke);
        JSONObject request=toolRequest(botId,callId,name,input,line);
        long requestedTurn=callerTurn;pendingLookups++;
        try {lookups.execute(()->{
            if(terminal.get()||ending)return;
            try {
                if(terminal.get()||ending)return;
                JSONObject result=backend.request("VoiceCallHarnessTool",request);
                if(terminal.get()||ending)return;
                execute(()->{
                    if(requestedTurn==callerTurn)pendingLookups=Math.max(0,pendingLookups-1);
                    // The wire carries the enum name; the official clients map it to "served" before checking.
                    String kind=result.optString("kind","");
                    if(!"served".equals(kind)&&!CallHandoff.SERVED.equals(kind)) {toolsRefused++;
                        toolResultForTurn(id,new JSONObject().put("error","The requested tool was not available."),requestedTurn);return;
                    }
                    Object output=result.opt("output");toolsServed++;
                    // An accepted task owes the caller a receipt, and its caller lines must not be handed off again after the call.
                    if("send_task".equals(name)&&output instanceof JSONObject&&"accepted".equals(((JSONObject)output).optString("relay"))){receiptOwed=true;tasksRelayed++;synchronized(historyGuard){relayedCallerLines=droppedCallerLines+finalizedCallerLines();}}
                    toolOutput(id,output==null?new JSONObject():output);
                    if(requestedTurn==callerTurn&&(!(output instanceof JSONObject)||!"silent".equals(((JSONObject)output).optString("plan","")))){toolReplyOwed=true;payToolReply();}
                    else settleIfQuiet();
                });
            } catch(Exception ignored){execute(()->{if(requestedTurn==callerTurn)pendingLookups=Math.max(0,pendingLookups-1);toolResultForTurn(id,new JSONObject().put("error","The lookup failed."),requestedTurn);});}
        });} catch(java.util.concurrent.RejectedExecutionException ignored){fail("Call preview reached its pending lookup limit.");}
    }

    private void payToolReply()throws Exception {
        if(toolReplyOwed&&!callerSpeaking&&!replyInFlight&&!ending&&!reconnecting){toolReplyOwed=false;requestReply(null);}
    }
    static JSONObject toolRequest(String botId,String callId,String name,JSONObject input,JSONObject line)throws Exception {
        return new JSONObject().put("agentId",botId).put("callId",callId).put("name",name).put("input",input).put("line",line);
    }
    private void toolResultForTurn(String id,Object output,long turn)throws Exception {
        toolOutput(id,output);if(turn==callerTurn){toolReplyOwed=true;payToolReply();}else settleIfQuiet();
    }
    /** A silent or superseded lookup leaves nothing to say: show Listening again. */
    private void settleIfQuiet(){if(pendingLookups==0&&!replyInFlight&&!callerSpeaking&&!ending&&!reconnecting)emit(()->listener.onState("speechidle"));}
    private void toolResultWithReply(String id,Object output)throws Exception {
        toolOutput(id,output);toolReplyOwed=true;payToolReply();
    }
    static String encodeOutput(Object output)throws Exception {
        // Android JSONObject does not expose valueToString; an array uses the same JSON encoder.
        String wrapped=new JSONArray().put(output==null?JSONObject.NULL:output).toString();
        if(wrapped==null||wrapped.length()<2)throw new IllegalArgumentException();
        return wrapped.substring(1,wrapped.length()-1);
    }
    private void toolOutput(String id,Object output)throws Exception {
        String encoded=encodeOutput(output);
        if(encoded.length()>128*1024){fail("Grok returned an oversized tool result.");return;}
        send(new JSONObject().put("type","conversation.item.create").put("item",new JSONObject()
                .put("type","function_call_output").put("call_id",id).put("output",encoded)));
    }
    private void send(JSONObject frame)throws Exception {
        // While a redial waits for its settings to be confirmed, only the settings may go out.
        if(reconnecting&&!"session.update".equals(frame.optString("type"))){
            JSONObject item=frame.optJSONObject("item");
            if(item!=null&&"function_call_output".equals(item.optString("type"))&&heldOutputs.size()<16)heldOutputs.add(frame);
            return;}
        if(terminal.get())return;
        String text=frame.toString();
        sendRaw(text,text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
    }
    private void sendRaw(String text,int bytes){
        Wire ws=socket;
        if(terminal.get())return;
        if(ws==null||bytes>MAX_QUEUE){fail("Grok voice could not keep up with the connection.");return;}
        // A full outgoing queue or a refused send means the socket is no longer draining:
        // on a watch that is a lost network far more often than a slow encoder.
        if(ws.queueSize()+bytes>MAX_QUEUE||!ws.send(text)){if(live())lineLost(LOST,-1);else if(!reconnecting)fail("Grok voice could not keep up with the connection.");}
    }
    private interface Work {void run()throws Exception;}
    private boolean execute(Work work) {
        if(terminal.get())return false;
        try {worker.execute(()->{if(terminal.get())return;try{work.run();}catch(Exception ignored){fail("Grok voice could not process this call safely.");}});return true;}
        catch(java.util.concurrent.RejectedExecutionException ignored){return false;}
    }
    private void enqueueEvent(Work work) {
        if(terminal.get())return;
        if(!eventSlots.tryAcquire()){fail("Grok voice returned events faster than this watch could process.");return;}
        if(!execute(()->{try{work.run();}finally{eventSlots.release();}}))eventSlots.release();
    }
    private void emit(Runnable callback){synchronized(callbackGuard){if(!terminal.get())callback.run();}}
    private void cancelStartupDeadline(){
        java.util.concurrent.ScheduledFuture<?> deadline=startupDeadline;if(deadline!=null)deadline.cancel(false);
        startupWatchdog.shutdownNow();
    }
    private void fail(String safe){finish(safe,true);}
    private void disconnect(String safe){finish(safe,true,true);}
    private void finish(String reason,boolean failure){finish(reason,failure,false);}
    private void finish(String reason,boolean failure,boolean disconnected) {
        synchronized(callbackGuard){if(!terminal.compareAndSet(false,true))return;}
        cancelStartupDeadline();
        Wire ws=socket;if(ws!=null)ws.cancel();
        // BotAccount's active HTTP request has its own 30s bound; it is not cancellable here.
        // Guards after every backend return prevent a timed-out startup from minting/opening later.
        // The HTTP client is shared with the next call, so only this call's socket is cancelled (above).
        worker.shutdownNow();lookups.shutdownNow();redials.shutdownNow();
        if(disconnected)listener.onDisconnected(reason);else if(failure)listener.onFailure(reason);else listener.onComplete(reason);
    }
}
