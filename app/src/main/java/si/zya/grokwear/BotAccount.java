package si.zya.grokwear;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import okhttp3.*;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.concurrent.TimeUnit;

/** Blocking account API. Use background workers, never the UI thread; roster refresh may run separately. */
final class BotAccount {
    private final GrokAuthClient auth;
    private final GrokCore core;
    private final Context app;
    final HistoryCoordinator continuity;
    private static final java.util.concurrent.atomic.AtomicBoolean RECOVERING=new java.util.concurrent.atomic.AtomicBoolean();
    private static final java.util.concurrent.ExecutorService RECOVERY=java.util.concurrent.Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"grok-history-recovery");t.setDaemon(true);return t;});
    private static final java.util.concurrent.ExecutorService ROSTER_PARALLEL=java.util.concurrent.Executors.newCachedThreadPool(r->{Thread t=new Thread(r,"grok-roster-io");t.setDaemon(true);return t;});
    private static volatile boolean clientsReady;
    /** Lazily initialized on the first network call (never on the UI thread during Activity.onCreate). */
    private static final class Clients {
        static final OkHttpClient HTTP=new OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS)
            .readTimeout(20,TimeUnit.SECONDS).writeTimeout(20,TimeUnit.SECONDS).callTimeout(30,TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build();
        // History reads are small. A transfer that stalls this long on a weak watch link is
        // usually a dead connection, so the single read retry below starts a fresh one.
        static final OkHttpClient HISTORY=HTTP.newBuilder().readTimeout(8,TimeUnit.SECONDS).build();
        // An account with many Bots or large Bot photos sends a Bot list of several megabytes.
        static final OkHttpClient ROSTER=HTTP.newBuilder().callTimeout(60,TimeUnit.SECONDS).build();
        // Each send-status ask gets the official 5 s deadline.
        static final OkHttpClient SEND_STATUS=HTTP.newBuilder().callTimeout(SendStatus.DEADLINE_MS,TimeUnit.MILLISECONDS).build();
        // The stream stays open; the gateway sends a keep-alive about every 15 s, so a longer silence is a dead link.
        // Each attempt dials fresh: a pooled connection that died with the last network would hang until that timeout.
        static final OkHttpClient EVENTS=HTTP.newBuilder().readTimeout(45,TimeUnit.SECONDS).callTimeout(0,TimeUnit.SECONDS)
            .connectionPool(new okhttp3.ConnectionPool(0,1,TimeUnit.SECONDS)).build();
        // The server sends some frame at least every 35 s (the official client's stall limit), so a longer silence is a dead link.
        static final OkHttpClient SERVER_EVENTS=HTTP.newBuilder().readTimeout(40,TimeUnit.SECONDS).callTimeout(0,TimeUnit.SECONDS)
            .connectionPool(new okhttp3.ConnectionPool(0,1,TimeUnit.SECONDS)).build();
        static { clientsReady=true; }
    }
    /** Shared base OkHttpClient so GrokAuthClient and BotAccount reuse one HTTP/2 pool and TLS session cache to api2.cursor.sh. */
    static OkHttpClient sharedHttp(){return Clients.HTTP;}
    /**
     * The network changed: close idle pooled connections so the next request dials fresh instead of
     * waiting out a read timeout on a connection that died with the old network.
     */
    static void networkChanged(){if(clientsReady)try{Clients.HTTP.connectionPool().evictAll();}catch(RuntimeException ignored){}GrokAuthClient.networkChanged();NativeVoiceSession.networkChanged();}
    BotAccount(Context context) {
        app=context.getApplicationContext();
        auth=new GrokAuthClient(context);
        // The Bot list, with its photos, has its own vault (GrokCore.roster): account state stays a few KB.
        // A tiny photo-free encrypted summary (.summary-v1) serves Tile and Complication cold reads without decrypting photos.
        core=new GrokCore(new GrokVault(context),new GrokVault(context,".roster-v1"),new GrokVault(context,".summary-v1"),this::coreRequest,new GrokCore.ConfigProvider(){
            public JSONObject current(JSONObject root)throws Exception{
                JSONObject before=auth.state();verify(root,before);JSONObject config=auth.currentConfig();JSONObject after=auth.state();
                // Grok dropped a stale team during this sign-in: the account binding changed, so relink cleanly
                // and let the caller start over rather than finish with the old binding.
                if(teamChanged(before,after)){relink(config,after.optString("auth_generation"));throw new GrokCore.Failure("Grok dropped an old team from this sign-in. Loading again.",true,TEAM_CHANGED);}
                verify(root,after);return config;}
            public void stale(JSONObject config)throws Exception{RETRYING.set(true);auth.forgetConfig(GrokCore.configKey(config));}
        });
        core.summaryChanged=()->NeedsFace.refresh(app);
        GrokVault privateHistory=new GrokVault(context,".continuity-v1");
        GrokVault privateOutbox=new GrokVault(context,".outbox-v1");
        continuity=new HistoryCoordinator(new HistoryCoordinator.Store(){
            public JSONObject read()throws Exception{return privateHistory.read();}
            public void write(JSONObject root)throws Exception{privateHistory.write(root);}
        },new HistoryCoordinator.Store(){
            public JSONObject read()throws Exception{return privateOutbox.read();}
            public void write(JSONObject root)throws Exception{privateOutbox.write(root);}
        },this::historyGateway,this::verifyHistoryBinding,System::currentTimeMillis);
    }
    JSONObject beginLogin() throws Exception {return auth.begin();}
    JSONObject pendingLogin() throws Exception {return auth.pendingLogin();}
    JSONObject authState() throws Exception {return auth.state();}
    JSONObject pollLogin() throws Exception {
        JSONObject state=auth.poll();
        if("ready".equals(state.optString("status"))) {
            String expectedGeneration=state.optString("auth_generation");
            JSONObject config=auth.currentConfig();
            state=relink(config,expectedGeneration);
        }
        return state;
    }
    static final String TEAM_CHANGED="team_changed";
    /** Same sign-in, different account binding: Grok dropped the team chosen at sign-in. */
    private static boolean teamChanged(JSONObject before,JSONObject after){
        return before.optBoolean("linked")&&after.optBoolean("linked")&&before.optString("auth_generation").equals(after.optString("auth_generation"))
            &&!before.optString("account_key").equals(after.optString("account_key"));
    }
    /**
     * Links the core to the current sign-in. When the same sign-in's binding changed because a stale team was
     * dropped, the old binding's local state (selection, outbox, saved Bots) is cleared first, like a new account.
     */
    private JSONObject relink(JSONObject config,String expectedGeneration) throws Exception {
        synchronized(core){synchronized(GrokAuthCore.LOCK){
            JSONObject state=auth.state();
            if(!"ready".equals(state.optString("status"))||!expectedGeneration.equals(state.optString("auth_generation")))throw new GrokCore.Failure("Grok sign-in was cancelled. Start a new sign-in.",true);
            JSONObject root=core.store.read();String account=state.getString("account_key");
            if(root.has("config")&&expectedGeneration.equals(root.optString("auth_generation"))&&!account.equals(root.optString("auth_account")))core.unlink();
            core.linkBrowser(config,account,state.getString("auth_generation"));
            return state;
        }}
    }
    /** Debug builds: asks GetSandAccessStatus with this sign-in and logs the answer. */
    SandAccess accessProbe() throws Exception {auth.core.backendContext();return auth.core.accessStatus();}
    /**
     * Debug builds: asks backend ListGrokBotAgents (read-only) and describes its reply's shape: field names,
     * types, array sizes and the values of a few enum-like fields. Never names, messages or links.
     */
    String serverRosterProbe(String service,String method,JSONObject body) throws Exception {
        if(!BuildConfig.DEBUG)throw new GrokCore.Failure("Debug only.",true);
        bound();
        // "@bot" stands for the selected Bot's id (or the first Bot's), so a probe needs no ids typed in.
        if("@bot".equals(body.optString("agentId"))){String id=selectedBot().optString("id");if(id.isEmpty()){JSONArray rows=core.cachedRoster(auth.state().getString("account_key"),auth.state().getString("auth_generation")).optJSONArray("bots");if(rows!=null&&rows.length()>0)id=rows.getJSONObject(0).optString("id");}body.put("agentId",id);}
        JSONObject context=auth.core.backendContext();bound();
        JSONObject reply=execute(backendRequest("AppPublishService".equals(service)||"BackgroundComposerService".equals(service)?service:"GrokBotService",method,context),body,false);
        // Transcript pages: show each entry's decoded shape rather than its base64 body.
        JSONArray entries=reply.optJSONArray("entries");if(entries!=null)for(int i=0;i<entries.length();i++){JSONObject row=entries.optJSONObject(i);JSONObject entry=row==null?null:ServerTranscripts.entryOf(row);if(entry!=null)row.put("body",entry);}
        return shapeOf(reply,"");
    }
    private static final java.util.Set<String> SHOWN=new java.util.HashSet<>(java.util.Arrays.asList("harness","visibility","isGroup","viewerIsOwner","hiddenFromSidebar","removedFromSidebar","notifyOnUpdatesEnabled","kind","state","status","entryId","entryKind","seq","updatedSeq","role","id","nextBeforeSeq","awaitingUserResponse","unreadThreadCount","unreadCount","unread","awaitingReason","needsAttention","type","fieldType","workflowStatus","mode","resolution","options"));
    /** Debug builds: the same shape for one read-only gateway history call (getAgentTranscriptTail). */
    String gatewayProbe(JSONObject body) throws Exception {
        if(!BuildConfig.DEBUG)throw new GrokCore.Failure("Debug only.",true);
        bound();if("@bot".equals(body.optString("id")))body.put("id",selectedBot().optString("id"));
        JSONObject config=GrokCore.validateConfig(auth.currentConfig());
        String op=body.has("op")?String.valueOf(body.remove("op")):"getAgentTranscriptTail";
        return shapeOf(gateway(config,op,body),"");
    }
    static String shapeOf(Object value,String key){
        if(value instanceof JSONObject){JSONObject o=(JSONObject)value;StringBuilder out=new StringBuilder("{");
            java.util.List<String> keys=new java.util.ArrayList<>();o.keys().forEachRemaining(keys::add);java.util.Collections.sort(keys);
            for(String k:keys)out.append(k).append(':').append(shapeOf(o.opt(k),k)).append(',');return out.append('}').toString();}
        if(value instanceof JSONArray){JSONArray a=(JSONArray)value;
            // Union of the elements' shapes, with how often each enum-like value appears.
            java.util.TreeMap<String,Integer> shapes=new java.util.TreeMap<>();
            for(int i=0;i<a.length();i++)shapes.merge(shapeOf(a.opt(i),key),1,Integer::sum);
            return "["+a.length()+"x "+shapes+"]";}
        if(value instanceof String)return SHOWN.contains(key)?"\""+((String)value).replaceAll("[^A-Za-z0-9_.-]","")+"\"":"s"+(((String)value).isEmpty()?"0":"");
        if(value instanceof Boolean)return SHOWN.contains(key)?value.toString():"b";
        if(value instanceof Number)return SHOWN.contains(key)?value.toString():"n";
        return value==JSONObject.NULL?"null":"?";
    }
    void cancelLogin(String attempt) throws Exception {
        synchronized(core){synchronized(GrokAuthCore.LOCK){if(auth.core.cancelAttempt(attempt)){core.unlink();}}}
    }
    void unlink() throws Exception {auth.unlink();core.unlink();continuity.clear();BotAvatarView.forgetPhotos();PhotoShrink.forget();GrokComplicationService.forget(app);NeedsFace.refresh(app);VoiceService.forgetLastCall();}
    JSONArray bots() throws Exception {bound();JSONArray result=core.bots();bound();return result;}
    /** A text message reviewed for this Bot; refused if the account or selected Bot changed since. */
    String prepareMessage(String text,String botId) throws Exception {bound();String id=core.prepare(text,core.view().getString("profile"),botId);bound();return id;}
    JSONObject sendMessage(String id,java.util.function.BooleanSupplier admitted) throws Exception {bound();return core.submit(id,admitted);}
    /**
     * Settles an unconfirmed message without sending it. One whose send through Grok's server went unanswered is
     * asked about there (GetGrokBotSendStatus, see SendStatus), one ask per call at most every 2 s; otherwise, and
     * once that check gives up (or Grok lacks it), the chat is read for it.
     */
    JSONObject confirmMessage(String id) throws Exception {
        bound();JSONObject job=core.job(id);String nonce=job.optString("nonce");SendStatus.Check check=SendStatus.ALL.get(nonce);
        if(check!=null&&"unknown".equals(job.optString("state"))){
            String step=check.next(System.currentTimeMillis()),result;
            if(SendStatus.WAITING.equals(step))return job;
            if(SendStatus.ASK.equals(step)){
                try{result=SendStatus.answer(sendStatus(check.request));}
                // A lost or failed ask counts towards giving up; a refusal (or no such method) leaves it to the chat.
                catch(GrokCore.Failure failed){result=failed.rejected||serverPathMissing(failed)?SendStatus.GIVE_UP:SendStatus.UNREACHED;}
                catch(Exception failed){result=SendStatus.UNREACHED;}
                switch(check.answered(result,System.currentTimeMillis())){
                    case SendStatus.WAITING:return core.job(id);
                    case SendStatus.SENT:SendStatus.ALL.end(nonce,check);return core.settle(id,null);
                    case SendStatus.REJECTED:SendStatus.ALL.end(nonce,check);return core.settle(id,job.optInt("attempts"),sendRefused(""));
                    // Never sent again on its own: the user may (GrokCore.retry), with the same nonce.
                    case SendStatus.NOT_FOUND:SendStatus.ALL.end(nonce,check);return core.settle(id,job.optInt("attempts"),new GrokCore.Failure("Grok never got this message. Nothing was sent.",true,GrokCore.NOT_RECEIVED));
                    default:break;
                }
            }
            SendStatus.ALL.end(nonce,check);
        }
        return core.poll(id);
    }
    /** True while Grok is still being asked about this unconfirmed message: confirm it again in SendStatus.POLL_MS. */
    boolean checkingSend(JSONObject job){
        SendStatus.Check check=SendStatus.ALL.get(job.optString("nonce"));
        return check!=null&&"unknown".equals(job.optString("state"))&&check.open(System.currentTimeMillis());
    }
    JSONObject retryMessage(String id) throws Exception {bound();return core.retry(id);}
    /** Forgets a watch message that never went out. Local only: nothing is sent. */
    void deleteMessage(String id) throws Exception {bound();core.delete(id);}
    JSONArray messages(String botId) throws Exception {bound();return core.messages(botId);}
    JSONObject place(String messageId) throws Exception {bound();return core.place(messageId);}
    JSONArray chatEnd(JSONObject place) throws Exception {bound();JSONArray entries=core.chatEnd(place);bound();return entries;}
    /** The sign-in in use, as the app names it: what was begun under another isn't this one's. */
    String identity() throws Exception {
        JSONObject state=auth.state();if(!state.optBoolean("linked"))throw new GrokCore.Failure("Not signed in.",true,SIGNED_OUT);
        return state.optString("account_key","")+"/"+state.optString("auth_generation","");
    }
    JSONObject replyAfter(String messageId) throws Exception {bound();JSONObject reply=core.replyAfter(messageId);bound();return reply;}
    /**
     * Marks a Bot's chat read. Bots run on Grok's server keep that state there (SetGrokBotAgentClientState), as
     * Grok Bot Android 1.25.0 does; others, and a server that doesn't take it, use the gateway.
     */
    void markRead(String botId) throws Exception {markRead(identity(),botId);}
    /** Only for that sign-in ("account_key/auth_generation"), whatever happens meanwhile. */
    void markRead(String identity,String botId) throws Exception {
        signedInAs(identity);bound();
        if(serverRouted(botId)){
            try{serverCall("SetGrokBotAgentClientState",new JSONObject().put("agentId",botId).put("markRead",true),()->{signedInAs(identity);bound();});
                signedInAs(identity);core.clearUnread(botId);return;}
            catch(GrokCore.Failure refused){if(!serverPathMissing(refused))throw refused;}
            signedInAs(identity);
        }
        core.markRead(botId);
    }
    /** Official SetGrokBotAgentClientState request body for hiding or showing a server Bot. */
    static JSONObject hiddenClientStateBody(String botId,boolean hidden) throws Exception {
        if(!BotEvents.key(botId))throw new GrokCore.Failure("Couldn't save. Try again",true);
        return new JSONObject().put("agentId",botId).put("hiddenFromSidebar",hidden);
    }
    /** Confirmed hiddenFromSidebar value from a SetGrokBotAgentClientState reply ({state:{hiddenFromSidebar?}}). */
    static boolean confirmedHidden(JSONObject reply,boolean requested){
        JSONObject state=reply==null?null:reply.optJSONObject("state");
        if(state==null)return requested;
        Object raw=state.opt("hiddenFromSidebar");
        if(raw instanceof Boolean)return (Boolean)raw;
        return raw==null&&state.length()>0?false:requested;
    }
    /**
     * Hides or shows a server Bot in the account through SetGrokBotAgentClientState, built like the official apps.
     * Updates the saved list locally once confirmed; not connected to a button yet.
     */
    boolean setServerBotHidden(String botId,boolean hidden) throws Exception {
        bound();
        if(!serverRouted(botId))throw new GrokCore.Failure("Couldn't save. Try again",true);
        JSONObject reply=serverCall("SetGrokBotAgentClientState",hiddenClientStateBody(botId,hidden));
        boolean confirmed=confirmedHidden(reply,hidden);
        core.saveHidden(botId,confirmed);
        return confirmed;
    }
    boolean serverRouted(String botId) throws Exception {return GrokCore.SERVER_HARNESS.equals(core.harnessOf(botId));}
    /**
     * Grok's server doesn't handle this Bot's request there (not admitted, a failed precondition or a method it
     * lacks): like the official app, use the gateway instead. Only a refusal counts, never a lost reply.
     */
    static boolean serverPathMissing(GrokCore.Failure refused){
        ServiceRefusal r=refused.refusal;
        return r!=null&&(r.status==403||r.status==404||r.status==412||r.status==501||"failed_precondition".equals(r.code)||"unimplemented".equals(r.code));
    }
    /** One GrokBotService request with this sign-in, recovering a 401 the way the sandbox start does. */
    private JSONObject serverCall(String method,JSONObject body) throws Exception {return serverCall(method,body,this::bound);}
    /** check runs once the credentials for each try are at hand, right before it goes out. */
    private JSONObject serverCall(String method,JSONObject body,Check check) throws Exception {
        JSONObject context=auth.core.backendContext();check.run();
        return recovering(Clients.HTTP,method,body,context,check);
    }
    /** One GetGrokBotSendStatus ask: what became of a message ({agentId, messageId, sessionId?, taskId?}). Read-only. */
    private JSONObject sendStatus(JSONObject request) throws Exception {
        JSONObject context=auth.core.backendContext();bound();
        return recovering(Clients.SEND_STATUS,"GetGrokBotSendStatus",request,context,this::bound);
    }
    /** Disk-only account-scoped roster; never renews credentials or contacts Grok. */
    JSONObject cachedRoster() throws Exception {
        synchronized(core){synchronized(GrokAuthCore.LOCK){
            JSONObject state=auth.state();verify(core.store.read(),state);
            return core.cachedRoster(state.getString("account_key"),state.getString("auth_generation"));
        }}
    }
    /** Photo-free encrypted summary ({present, bots:[{id,name}], preferences}) for Tile & Complication cold reads. */
    JSONObject rosterSummary() throws Exception {
        synchronized(core){synchronized(GrokAuthCore.LOCK){
            JSONObject state=auth.state();verify(core.store.read(),state);
            return core.rosterSummary(state.getString("account_key"),state.getString("auth_generation"));
        }}
    }
    JSONObject chooseBot(String id) throws Exception {bound();core.select(id);return selectedBot();}
    JSONObject selectedBot() throws Exception {
        JSONObject root=core.store.read();verify(root,auth.state());
        JSONObject bot=root.optJSONObject("bot");return bot==null?new JSONObject():SameJson.copy(bot);
    }
    private void bound() throws Exception {verify(core.store.read(),auth.state());}
    private static void verify(JSONObject root,JSONObject state) throws Exception {
        if(!state.optBoolean("linked")||!root.optString("auth_account").equals(state.optString("account_key"))
            ||!root.optString("auth_generation").equals(state.optString("auth_generation")))
            throw new GrokCore.Failure("Grok sign-in changed. Sign in again before continuing.",true);
    }
    JSONObject backend(String method,JSONObject body) throws Exception {return backend(Clients.HTTP,method,body);}
    /**
     * For a dropped call's redial: a fresh connection every time, so the request can't ride a pooled
     * connection that died with the old network, and a 10 s deadline instead of 30 s.
     */
    JSONObject redialBackend(String method,JSONObject body) throws Exception {
        return backend(Clients.HTTP.newBuilder().connectionPool(new okhttp3.ConnectionPool(0,1,TimeUnit.SECONDS)).callTimeout(10,TimeUnit.SECONDS).build(),method,body);
    }
    private JSONObject backend(OkHttpClient client,String method,JSONObject body) throws Exception {
        if(!java.util.Arrays.asList("MintSandVoiceCallSecret","VoiceCallHarnessSession","VoiceCallHarnessTool").contains(method))
            throw new GrokCore.Failure("This Grok voice operation is not enabled.",true);
        bound();String selected=selectedBot().optString("id");
        if(selected.isEmpty())throw new GrokCore.Failure("Choose a Bot first.",true);
        if(!"MintSandVoiceCallSecret".equals(method)&&!selected.equals(body.optString("agentId")))
            throw new GrokCore.Failure("Grok Bot changed. Start the call again.",true);
        JSONObject context=auth.core.backendContext();bound();
        return recovering(client,method,body,context,this::bound);
    }
    interface Check { void run() throws Exception; }
    /**
     * Grok's account-wide usage numbers (DashboardService/GetSandUsageStatus, body {}), read once for an out-of-usage
     * notice's reset time (UsageTrays.resetMs). Read-only, with the usual headers and 401 recovery.
     */
    JSONObject usageStatus() throws Exception {
        bound();JSONObject context=auth.core.backendContext();bound();
        return recovering(Clients.HTTP,"DashboardService","GetSandUsageStatus",new JSONObject(),context,this::bound);
    }
    /** A GrokBotService request with this sign-in's token and team. */
    private static Request.Builder backendRequest(String method,JSONObject context)throws Exception {return backendRequest("GrokBotService",method,context);}
    /** The same request to another aiserver.v1 service (DashboardService). */
    private static Request.Builder backendRequest(String service,String method,JSONObject context)throws Exception {
        Request.Builder request=new Request.Builder().url(GrokAuthCore.BACKEND+"/aiserver.v1."+service+"/"+method)
            .header("Authorization","Bearer "+context.getString("accessToken"))
            .header("connect-protocol-version","1").header("x-cursor-client-type","sand")
            .header("x-cursor-client-version",GrokAuthCore.clientVersion()).header("x-sand-box-namespace","prod");
        if(context.has("selectedTeamId"))request.header("x-cursor-team-id",Long.toString(context.getLong("selectedTeamId")));
        // The official app sends its time zone with a message as this header, never in the body.
        if("SendGrokBotUserMessage".equals(method))request.header("x-cursor-timezone",java.time.ZoneId.systemDefault().getId());
        return request;
    }
    /**
     * Like Grok Bot Android 1.18.0: a 401 refused the request before it acted, so after dropping a stale team
     * or renewing the sign-in once it is asked once more. A refusal that remains is explained (failure hint
     * or GetSandAccessStatus). A dropped team changes the account binding: the call starts over.
     */
    private JSONObject recovering(OkHttpClient client,String method,JSONObject body,JSONObject context,Check check)throws Exception {
        return recovering(client,"GrokBotService",method,body,context,check);
    }
    private JSONObject recovering(OkHttpClient client,String service,String method,JSONObject body,JSONObject context,Check check)throws Exception {
        String asked=signIn(auth.state());
        try{return execute(client,backendRequest(service,method,context),body,false);}
        catch(GrokCore.Failure refused){
            if(refused.refusal==null)throw refused;
            int recovered=auth.core.recoverRejected(context,refused.refusal);
            if(recovered==GrokAuthCore.TEAM_DROPPED){
                JSONObject state=auth.state();relink(auth.currentConfig(),state.optString("auth_generation"));
                throw new GrokCore.Failure("Grok dropped an old team from this sign-in. Start again.",true,TEAM_CHANGED,401);
            }
            if(recovered==GrokAuthCore.RENEWED||recovered==GrokAuthCore.VERSION_UPDATED){
                JSONObject fresh=auth.core.backendContext();check.run();
                // Never again for whoever signed in meanwhile.
                if(!asked.equals(signIn(auth.state())))throw new GrokCore.Failure("Grok sign-in changed.",true);
                try{return execute(client,backendRequest(service,method,fresh),body,false);}
                catch(GrokCore.Failure again){throw explained(again);}
            }
            throw explained(refused);
        }
    }
    private GrokCore.Failure explained(GrokCore.Failure refused)throws Exception {
        if(refused.refusal==null||(refused.refusal.status!=401&&refused.refusal.status!=403&&refused.refusal.hintMessage().isEmpty()))return refused;
        return auth.core.refusalFailure(refused.refusal,"Grok refused this sign-in. Sign in again.");
    }
    /** The finished call's own Bot, not the current selection: the user may switch Bots right after hanging up. */
    JSONObject handoffTool(JSONObject binding,JSONObject body) throws Exception {
        if(!CallHandoff.TOOL.equals(body.optString("name")))throw new GrokCore.Failure("Only the end-of-call handoff is enabled.",true);
        verifyHistoryBinding(binding,false);
        if(!binding.optString("agentId").equals(body.optString("agentId")))throw new GrokCore.Failure("Grok Bot changed. Nothing was sent.",true);
        JSONObject context=auth.core.backendContext();verifyHistoryBinding(binding,false);
        return recovering(Clients.HTTP,"VoiceCallHarnessTool",body,context,()->verifyHistoryBinding(binding,false));
    }
    /** Saves live rows of this sign-in's Bots for the "Needs you" complication; no network. */
    void saveLive(String identity,java.util.List<JSONObject> rows) throws Exception {
        signedInAs(identity);JSONObject state=auth.state();
        core.saveLive(state.getString("account_key"),state.getString("auth_generation"),rows);
    }
    /**
     * Changes one Bot's voice, speed or language (VoiceSettings) for this sign-in ("account_key/auth_generation"),
     * once: on Grok's server for a Bot run there, else on the gateway. Returns what Grok confirmed, now saved.
     */
    JSONObject setVoice(String identity,String botId,String field,Object value) throws Exception {
        signedInAs(identity);
        GrokCore.RosterIndex index=rosterIndex();JSONObject row=index==null?null:index.byId.get(botId);
        if(row==null||!VoiceSettings.editable(row))throw new GrokCore.Failure(VoiceSettings.FAILED,true);
        JSONObject body=VoiceSettings.body(botId,field,value),reply;
        if(VoiceSettings.SERVER_METHOD.equals(VoiceSettings.method(row))){
            JSONObject context=auth.core.backendContext();signedInAs(identity);
            reply=recovering(Clients.HTTP,VoiceSettings.SERVER_METHOD,body,context,()->signedInAs(identity));
        }else{
            JSONObject config=GrokCore.validateConfig(auth.currentConfig());signedInAs(identity);
            try{reply=gateway(config,VoiceSettings.GATEWAY_METHOD,body);}
            catch(GrokCore.Failure refused){if(GrokCore.staleGateway(refused))auth.forgetConfig(GrokCore.configKey(config));throw refused;}
        }
        signedInAs(identity);
        JSONObject confirmed=VoiceSettings.confirmed(body,reply.optJSONObject("agent"));
        JSONObject state=auth.state();
        core.saveVoice(state.getString("account_key"),state.getString("auth_generation"),botId,confirmed);
        return confirmed;
    }
    /** A call-scoped lease, created after normal renewal, never used for later tool calls. */
    NativeVoiceSession.Backend startupBackend(JSONObject requestedBinding) throws Exception {
        final JSONObject binding=new JSONObject(requestedBinding.toString());
        verifyHistoryBinding(binding,true);
        final JSONObject credentials=auth.core.backendContext();
        verifyHistoryBinding(binding,true);
        return (method,body)->{
            if(!method.equals("VoiceCallHarnessSession")&&!method.equals("MintSandVoiceCallSecret"))
                throw new GrokCore.Failure("This startup operation is not enabled.",true);
            verifyHistoryBinding(binding,true);
            if(method.equals("VoiceCallHarnessSession")&&!binding.getString("agentId").equals(body.optString("agentId")))
                throw new GrokCore.Failure("Grok Bot changed. Start the call again.",true);
            JSONObject result=recovering(Clients.HTTP,method,body,credentials,()->verifyHistoryBinding(binding,true));verifyHistoryBinding(binding,true);return result;
        };
    }
    /** Read-only account settings. Optional UI enhancement; failure must not block Bots. */
    JSONObject botPreferences() throws Exception {
        bound();JSONObject identity=auth.state(),context=auth.core.backendContext();bound();sameIdentity(identity);
        JSONObject response=execute(settings(context,"GetGrokBotUserRuntimeSettings"),new JSONObject(),false);
        return savePreferences(identity,GrokCore.botPreferences(response));
    }
    /**
     * Pins or unpins one Bot the way the official clients do: re-read the account's list, change
     * only this Bot, write the whole list back and keep the list the server stored.
     */
    JSONObject setPinned(String botId,boolean pinned) throws Exception {
        bound();JSONObject identity=auth.state(),context=auth.core.backendContext();bound();sameIdentity(identity);
        JSONObject before=execute(settings(context,"GetGrokBotUserRuntimeSettings"),new JSONObject(),false);
        JSONArray ids=GrokCore.withPin(before,botId,pinned);
        if(ids==null)throw new GrokCore.Failure("Couldn't save. Try again",true);
        sameIdentity(identity);
        JSONObject after;
        try{after=execute(settings(context,"UpdateGrokBotUserRuntimeSettings"),new JSONObject().put("pinnedAgents",new JSONObject().put("agentIds",ids)),false);}
        catch(GrokCore.Failure refused){
            if("resource_exhausted".equals(refused.code))throw new GrokCore.Failure("Pins are full. Unpin one first.",true,PINS_FULL);
            throw refused;
        }
        return savePreferences(identity,GrokCore.storedPins(before,after,ids));
    }
    static final String PINS_FULL="pins_full";
    private Request.Builder settings(JSONObject context,String method)throws Exception {
        Request.Builder request=new Request.Builder().url(GrokAuthCore.BACKEND+"/aiserver.v1.GrokBotService/"+method)
            .header("Authorization","Bearer "+context.getString("accessToken"))
            .header("connect-protocol-version","1").header("x-cursor-client-type","sand")
            .header("x-cursor-client-version",GrokAuthCore.clientVersion()).header("x-sand-box-namespace","prod");
        if(context.has("selectedTeamId"))request.header("x-cursor-team-id",Long.toString(context.getLong("selectedTeamId")));
        return request;
    }
    private void sameIdentity(JSONObject identity)throws Exception {
        JSONObject current=auth.state();
        if(!identity.optString("account_key").equals(current.optString("account_key"))||!identity.optString("auth_generation").equals(current.optString("auth_generation")))
            throw new GrokCore.Failure("Grok sign-in changed. Refresh Bots.",true);
    }
    private JSONObject savePreferences(JSONObject identity,JSONObject preferences)throws Exception {
        synchronized(core){synchronized(GrokAuthCore.LOCK){
            bound();sameIdentity(identity);JSONObject current=auth.state();
            core.saveBotPreferences(preferences,current.getString("account_key"),current.getString("auth_generation"));
            return preferences;
        }}
    }
    /**
     * Answers a Bot's approval request from its open chat (Approvals), as Grok Bot Android 1.25.0 does: a Bot run on
     * Grok's server through ResolveGrokBotAutoReviewApproval, a box Bot through the gateway's resolveAutoReviewApproval.
     * Allow or deny only. Sent once: a reply that never arrived is not sent again; the chat shows what happened.
     */
    void resolveApproval(String chatBot,JSONObject approval,boolean approved) throws Exception {
        bound();JSONObject bot=selectedBot();
        if(chatBot.isEmpty()||!chatBot.equals(bot.optString("id")))throw new GrokCore.Failure("Grok Bot changed. Nothing was sent.",true);
        // The watch answers only for your own Bots (FEATURES-SPEC §2.4); a teammate's goes through the phone.
        if(!bot.optBoolean("viewerIsOwner",true))throw new GrokCore.Failure("Answer this on your phone.",true,Approvals.ELSEWHERE);
        String harness=core.harnessOf(chatBot);
        if(GrokCore.SERVER_HARNESS.equals(harness)){
            JSONObject reply;
            try{reply=serverCall("ResolveGrokBotAutoReviewApproval",Approvals.serverBody(approval,approved));}
            catch(GrokCore.Failure refused){throw Approvals.problem(refused,true);}
            // The official app treats anything but dispatched:true as a refusal (409).
            if(!reply.optBoolean("dispatched"))throw new GrokCore.Failure("Couldn't answer. Open on phone.",true,"",409);
            return;
        }
        // Another kind of Bot has no answer lane in the official app either.
        if(!harness.isEmpty()&&!harness.equals("box"))throw new GrokCore.Failure("Answer this on your phone.",true,Approvals.ELSEWHERE);
        JSONObject body=Approvals.gatewayBody(approval,approved),config=GrokCore.validateConfig(auth.currentConfig());bound();
        try{gateway(config,"resolveAutoReviewApproval",body);}
        catch(GrokCore.Failure refused){
            // A gateway that moved on from this config refused before acting: once more with a fresh one.
            if(!GrokCore.staleGateway(refused))throw Approvals.problem(refused,false);
            auth.forgetConfig(GrokCore.configKey(config));config=GrokCore.validateConfig(auth.currentConfig());bound();
            try{gateway(config,"resolveAutoReviewApproval",body);}catch(GrokCore.Failure again){throw Approvals.problem(again,false);}
        }
    }
    /**
     * Where a Bot's publish card stands ({proposal?, progress?}, see Publishing): Grok's own record of the proposal and,
     * once it's answered, of the publish; open: about to be opened, so whether Grok has turned the app off as well.
     * Read-only. Only for your own Bots, from their open chat.
     */
    JSONObject publishState(String chatBot,JSONObject card,boolean open) throws Exception {
        ownChat(chatBot);JSONObject proposal,out=new JSONObject();
        try{proposal=Publishing.find(publishCall("ListPublishProposals",Publishing.listBody(card)),card);}
        catch(GrokCore.Failure refused){if(!refused.rejected)throw refused;throw Publishing.problem(refused);}
        if(proposal==null)return out;
        if(Publishing.needsReach(proposal))try{Publishing.reaching(proposal,publishCall("ListApps",new JSONObject()));}
            catch(GrokCore.Failure refused){if(!refused.rejected||refused.status==401)throw refused;Publishing.reaching(proposal,null);}
        out.put("proposal",proposal);
        if(proposal.has("publishId")){String publish=proposal.getString("publishId");
            // A look that doesn't get through leaves the rest standing; the card is read again anyway.
            try{out.put("progress",Publishing.own(proposal,Publishing.progress(publishCall("GetPublishStatus",Publishing.statusBody(publish)))));}
            catch(GrokCore.Failure unread){bound();if(unread.status==404&&"published".equals(proposal.optString("status")))out.put("progress",Publishing.forgotten(publish));}}
        JSONObject progress=out.optJSONObject("progress");
        if(open&&progress!=null&&"ready".equals(progress.optString("step")))try{if(Publishing.turnedOff(proposal,publishCall("ListApps",new JSONObject())))progress.put("step","off");}catch(GrokCore.Failure unread){bound();}
        return out;
    }
    /**
     * Publishes the app a Bot proposed, or turns it down, as the official apps do for every kind of Bot. The proposal is
     * the one the card showed; it's read once more first, and if anything about it changed (answered on the phone, a new
     * audience, newer files) nothing is sent and the card asks again. Sent once, never again on its own, not
     * even when Grok refuses the sign-in's old key: that's renewed, and you answer again. identity: who tapped.
     */
    JSONObject answerPublish(String identity,String chatBot,JSONObject card,JSONObject proposal,boolean publish,boolean agreedToTerms) throws Exception {
        Check still=()->{signedInAs(identity);ownChat(chatBot);};
        still.run();JSONObject body=publish?Publishing.confirmBody(proposal,agreedToTerms):Publishing.dismissBody(proposal),reply;
        if(!Publishing.unchanged(proposal,publishState(chatBot,card,false).optJSONObject("proposal")))throw new GrokCore.Failure(Publishing.CHANGED,true,Publishing.STALE);
        boolean[] asked={false};
        try{reply=publishCall(publish?"ConfirmPublishProposal":"DismissPublishProposal",body,()->{if(asked[0])throw new GrokCore.Failure(Publishing.AGAIN,true,Publishing.STALE);still.run();asked[0]=true;});}
        catch(GrokCore.Failure refused){throw Publishing.problem(refused);}
        JSONObject decided=reply.optJSONObject("proposal");
        if(decided==null||!proposal.optString("proposalId").equals(GrokCore.text(decided,"proposalId")))throw new GrokCore.Failure(Publishing.UNSURE,false,Publishing.STALE);
        JSONObject out=new JSONObject().put("proposal",Publishing.proposal(decided)),progress=Publishing.own(out.getJSONObject("proposal"),Publishing.progress(reply.optJSONObject("publish")));
        if(progress!=null)out.put("progress",progress);
        return out;
    }
    private void ownChat(String chatBot) throws Exception {
        bound();JSONObject bot=selectedBot();
        if(chatBot.isEmpty()||!chatBot.equals(bot.optString("id")))throw new GrokCore.Failure("Grok Bot changed. Nothing was sent.",true);
        if(!bot.optBoolean("viewerIsOwner",true))throw new GrokCore.Failure("Answer this on your phone.",true,Publishing.ELSEWHERE);
    }
    /** How a cloud agent a Bot handed work to is doing, as Grok's own record says: busy, done or unknown. Read-only. */
    String agentState(String agent) throws Exception {
        JSONObject context=auth.core.backendContext();bound();
        try{return agentState(recovering(Clients.HTTP,"BackgroundComposerService","GetBackgroundComposerInfo",new JSONObject().put("bcId",agent).put("doNotThrowIfSetupNotFinished",true),context,this::bound));}
        // Gone, or not yours to see: nothing more will come of it. Anything else may be passing.
        catch(GrokCore.Failure refused){if(refused.status==401||SIGNED_OUT.equals(refused.code))throw refused;return refused.status==403||refused.status==404?"done":"unknown";}
    }
    /** Its workflow status tells one waiting on something it started, which its plain status calls finished. */
    static String agentState(JSONObject info){
        JSONObject outer=info==null?null:info.optJSONObject("composer"),composer=outer==null?null:outer.optJSONObject("composer");if(composer==null)return "unknown";
        String flow=GrokCore.text(composer,"workflowStatus").replace("CLOUD_AGENT_WORKFLOW_STATUS_",""),status=GrokCore.text(composer,"status").replace("BACKGROUND_COMPOSER_STATUS_","");
        switch(flow.isEmpty()||flow.equals("UNSPECIFIED")?status:flow){
            case "RUNNING":case "CREATING":case "NOT_YET_STARTED":case "WAITING_FOR_BACKGROUND_WORK":return "busy";
            case "IDLE":case "FINISHED":case "ERROR":case "EXPIRED":case "ARCHIVED":return "done";
            default:return "unknown";
        }
    }
    /**
     * A Bot's row with its working, read and muted state as Grok has it now, for when no live stream is open; null when it
     * can't be read. The server's stream begins with that state for all its Bots, so one is opened just for that; the
     * gateway's Bots come with its list, unless heard is what its open stream last said. Saves nothing.
     */
    JSONObject freshRow(String botId,JSONObject heard) throws Exception {
        if(!serverRouted(botId)){if(heard!=null)return heard;bound();JSONObject row=core.rowNow(botId);bound();return row;}
        if(ServerEvents.isOpen()&&SERVER_STATES.knows(botId))return savedBot(botId);
        ServerTranscripts.States now=new ServerTranscripts.States();
        try{watchServer(new JSONArray(),new ServerSink(){
            public void opened(okhttp3.Call call){call.timeout().timeout(15,TimeUnit.SECONDS);}
            public void connected(String identity){}
            public boolean frame(JSONObject frame){JSONObject state=frame.optJSONObject("agentState");if(state==null)return true;now.apply(state);return !now.knows(botId);}
        });}catch(GrokCore.Failure refused){if(SIGNED_OUT.equals(refused.code))throw refused;return null;}
        catch(java.io.IOException unread){return null;}
        GrokCore.RosterIndex index=rosterIndex();JSONObject base=index==null||!index.present?null:index.byId.get(botId);
        return base==null||!now.knows(botId)?null:now.over(base,System.currentTimeMillis());
    }
    /** Its row as far as the watch knows without asking. Whether it's muted is left out when that may be old. */
    JSONObject knownRow(String botId,JSONObject heard) throws Exception {
        if(heard!=null&&!serverRouted(botId))return heard;
        JSONObject row=savedBot(botId);if(row==null||ServerEvents.isOpen()&&SERVER_STATES.knows(botId))return row;
        row=SameJson.copy(row);for(String key:new String[]{"notifyOnUpdatesEnabled","notifyOnlyMe","viewerIsOwner"})row.remove(key);return row;
    }
    private JSONObject publishCall(String method,JSONObject body) throws Exception {return publishCall(method,body,this::bound);}
    /** still says, right before each sending, that the answer is still for this sign-in and Bot. */
    private JSONObject publishCall(String method,JSONObject body,Check still) throws Exception {
        JSONObject context=auth.core.backendContext();still.run();
        return recovering(Clients.HTTP,Publishing.SERVICE,method,body,context,still);
    }
    /**
     * End call (HangUpGrokBotOutboundCall) or Take over (TransferGrokBotOutboundCall) for a phone call the open chat's
     * Bot is placing (PhoneCalls), on Grok's server for every kind of Bot, as Grok Bot Android 1.25.0 does. Sent once;
     * a refusal comes back in its own words.
     */
    void controlCall(String chatBot,JSONObject call,boolean takeOver) throws Exception {
        bound();JSONObject bot=selectedBot();
        if(chatBot.isEmpty()||!chatBot.equals(bot.optString("id")))throw new GrokCore.Failure("Grok Bot changed. Nothing was sent.",true);
        // Like the official app, only your own Bots' calls are yours to end or take over.
        if(!bot.optBoolean("viewerIsOwner",true))throw new GrokCore.Failure("Only this Bot's owner can change its call.",true);
        JSONObject reply;
        try{reply=serverCall(takeOver?"TransferGrokBotOutboundCall":"HangUpGrokBotOutboundCall",PhoneCalls.body(call));}
        catch(GrokCore.Failure refused){
            // Sign-in trouble already comes in words; anything else reads as the official app's toast.
            if(refused.rejected&&(refused.status==401||refused.status==403))throw refused;
            GrokCore.Failure failed=new GrokCore.Failure(PhoneCalls.failed(takeOver),refused.rejected,refused.code,refused.status);failed.initCause(refused);throw failed;
        }
        String problem=PhoneCalls.refused(reply,takeOver);
        if(problem!=null)throw new GrokCore.Failure(problem,true,"",409);
    }
    /**
     * Tells the Bot's gateway this watch's voice call is on the line or off it (setVoiceCallPresence {id, callId,
     * isOnTheLine, acceptsOverheard}), as Grok Bot Android 1.25.0 does for every harness: that's how its finished work
     * finds the call (CallNudges). For the call's own Bot, even if another is selected by the time it ends.
     */
    void presence(JSONObject binding,JSONObject body) throws Exception {
        verifyHistoryBinding(binding,false);
        if(!binding.optString("agentId").equals(body.optString("id")))throw new GrokCore.Failure("Grok Bot changed. Nothing was sent.",true);
        JSONObject config=GrokCore.validateConfig(auth.currentConfig());verifyHistoryBinding(binding,false);gateway(config,"setVoiceCallPresence",body);
    }
    /**
     * Answers (Send) or declines (Skip, answer null) a Bot's question during its phone call (CallQuestions), as Grok Bot
     * Android 1.25.0 does: a Bot run on Grok's server through SubmitGrokBotUserForm or DismissGrokBotUserForm, a box Bot
     * through the gateway's submitUserForm or dismissUserForm. Only your own Bots, from their open chat. Sent once,
     * never again on its own.
     */
    void answerQuestion(String chatBot,JSONObject question,String answer) throws Exception {
        bound();JSONObject bot=selectedBot();
        if(chatBot.isEmpty()||!chatBot.equals(bot.optString("id"))||!chatBot.equals(question.optString("agentId")))throw new GrokCore.Failure("Grok Bot changed. Nothing was sent.",true);
        if(!bot.optBoolean("viewerIsOwner",true))throw new GrokCore.Failure("Answer this on your phone.",true);
        String harness=core.harnessOf(chatBot);
        if(GrokCore.SERVER_HARNESS.equals(harness)){
            JSONObject reply;
            try{reply=serverCall(answer==null?"DismissGrokBotUserForm":"SubmitGrokBotUserForm",CallQuestions.serverBody(question,answer));}
            catch(GrokCore.Failure refused){throw CallQuestions.problem(refused);}
            String problem=CallQuestions.refused(reply);if(problem!=null)throw new GrokCore.Failure(problem,true,"",409);
            return;
        }
        // Another kind of Bot has no answer lane in the official app either.
        if(!harness.isEmpty()&&!harness.equals("box"))throw new GrokCore.Failure("Answer this on your phone.",true);
        JSONObject body=CallQuestions.gatewayBody(question,answer),config=GrokCore.validateConfig(auth.currentConfig());bound();
        try{gateway(config,answer==null?"dismissUserForm":"submitUserForm",body);}catch(GrokCore.Failure refused){throw CallQuestions.problem(refused);}
    }
    /**
     * Answers a Bot's question with option buttons (Widgets) with an option's value, or dismisses it (value null), as
     * Grok Bot Android 1.25.0 does: a Bot run on Grok's server through RespondGrokBotWidget or DismissGrokBotWidget, a box
     * Bot through the gateway's respondToWidget or dismissWidget. Only your own Bots, from their open chat. Sent once,
     * never again on its own; a refusal comes back in Grok's words.
     */
    void answerWidget(String chatBot,JSONObject widget,String value) throws Exception {
        bound();JSONObject bot=selectedBot();
        if(chatBot.isEmpty()||!chatBot.equals(bot.optString("id"))||!chatBot.equals(widget.optString("agentId")))throw new GrokCore.Failure("Grok Bot changed. Nothing was sent.",true);
        if(!bot.optBoolean("viewerIsOwner",true))throw new GrokCore.Failure("Answer this on your phone.",true);
        JSONObject body=Widgets.body(widget,value),reply;String harness=core.harnessOf(chatBot);boolean server=GrokCore.SERVER_HARNESS.equals(harness);
        if(server){try{reply=serverCall(value==null?"DismissGrokBotWidget":"RespondGrokBotWidget",body);}catch(GrokCore.Failure refused){throw Widgets.problem(refused);}}
        else{
            // Another kind of Bot has no answer lane in the official app either.
            if(!harness.isEmpty()&&!harness.equals("box"))throw new GrokCore.Failure("Answer this on your phone.",true);
            JSONObject config=GrokCore.validateConfig(auth.currentConfig());bound();
            try{reply=gateway(config,value==null?"dismissWidget":"respondToWidget",body);}catch(GrokCore.Failure refused){throw Widgets.problem(refused);}
        }
        String said=Widgets.refused(reply,server);
        if(said!=null)throw new GrokCore.Failure(said.isEmpty()?Widgets.FAILED:said,true,"",409);
    }
    private static final String INTERRUPTED="History connection was interrupted. Sync may need attention.";
    JSONObject historyPage(JSONObject binding,Long beforeSeq,int limit)throws Exception{return continuity.page(binding,beforeSeq,limit);}
    JSONObject savedHistory(JSONObject binding)throws Exception{return continuity.savedTail(binding);}
    /** One background outbox attempt on foreground entry, never joined by Talk or history reads. */
    void recoverPendingInBackground(String identity,String botId){
        if(botId.isEmpty()||!RECOVERING.compareAndSet(false,true))return;
        RECOVERY.execute(()->{try{
            if(VoiceService.snapshot().active||VoiceService.historyStaging())return;
            JSONObject binding=historyBinding();
            if(!identity.equals(binding.optString("accountKey")+"/"+binding.optString("authGeneration"))||!botId.equals(binding.optString("agentId")))return;
            continuity.recoverPending(binding);
        }catch(Exception ignored){/* Durable outbox keeps pending/uncertain state; never replay uncertain writes. */}
        finally{RECOVERING.set(false);}});
    }
    JSONObject historyPage(Long beforeSeq,int limit)throws Exception{return historyPage(historyBinding(),beforeSeq,limit);}
    JSONObject historyBinding() throws Exception {
        JSONObject root=core.store.read(),state=auth.state();verify(root,state);
        JSONObject bot=root.optJSONObject("bot");if(bot==null)bot=new JSONObject();
        String id=bot.optString("id");
        if(id.isEmpty())throw new GrokCore.Failure("Choose a Bot first.",true);
        if(!bot.has("viewerIsOwner")){core.bots();root=core.store.read();state=auth.state();verify(root,state);bot=root.optJSONObject("bot");if(bot==null||!id.equals(bot.optString("id")))throw new GrokCore.Failure("Choose an available Bot before opening History.",true);}
        if(bot.optBoolean("viewerMetadataInvalid"))throw new GrokCore.Failure("Grok returned unsupported conversation ownership. Refresh Bots.",true);
        String session=bot.optString("viewerSessionId","");
        if(!bot.has("viewerIsOwner")||bot.optBoolean("viewerIsOwner",true))session="";
        else if(session.isEmpty())throw new GrokCore.Failure("This Bot's conversation is not available on the watch.",true);
        return new JSONObject().put("accountKey",state.getString("account_key")).put("authGeneration",state.getString("auth_generation"))
            .put("agentId",id).put("sessionId",session).put("authorKey",state.optString("author_key")).put("viewerIsOwner",bot.optBoolean("viewerIsOwner",true));
    }
    void verifyHistoryBinding(JSONObject binding,boolean requireSelected) throws Exception {
        JSONObject root=core.store.read(),state=auth.state();verify(root,state);
        if(!state.optString("account_key").equals(binding.optString("accountKey"))
            ||!state.optString("auth_generation").equals(binding.optString("authGeneration"))
            ||binding.optString("agentId").isEmpty())throw new GrokCore.Failure("Grok account changed. Reopen History.",true);
        if(requireSelected){
            JSONObject bot=root.optJSONObject("bot");
            if(bot==null||!bot.has("viewerIsOwner")){
                JSONObject current=historyBinding();
                if(!current.optString("agentId").equals(binding.optString("agentId"))||!current.optString("sessionId").equals(binding.optString("sessionId")))
                    throw new GrokCore.Failure("Grok conversation changed. Reopen History.",true);
                return;
            }
            if(bot.optBoolean("viewerMetadataInvalid"))throw new GrokCore.Failure("Grok returned unsupported conversation ownership. Refresh Bots.",true);
            String session=bot.optBoolean("viewerIsOwner",true)?"":bot.optString("viewerSessionId","");
            if(!bot.optBoolean("viewerIsOwner",true)&&session.isEmpty())throw new GrokCore.Failure("This Bot's conversation is not available on the watch.",true);
            if(!bot.optString("id").equals(binding.optString("agentId"))||!session.equals(binding.optString("sessionId")))
                throw new GrokCore.Failure("Grok conversation changed. Reopen History.",true);
        }
    }
    /** Narrow original gateway shapes, used by history and its live contract probe only. */
    Object historyGateway(String method,JSONObject body,JSONObject binding) throws Exception {
        if(!java.util.Arrays.asList("getAgentTranscriptTail","getConversationOutline","getVoiceCall","recordVoiceCall").contains(method))
            throw new GrokCore.Failure("This history operation is not enabled.",true);
        boolean write=method.equals("recordVoiceCall"),selectionRequired=method.equals("getAgentTranscriptTail")||method.equals("getConversationOutline");verifyHistoryBinding(binding,selectionRequired);
        String agent=write?body.getJSONObject("record").optString("agentId"):body.optString("id");
        if(!binding.optString("agentId").equals(agent))throw new GrokCore.Failure("Grok Bot changed. Nothing was synced.",true);
        // A server Bot's chat pages come from the server, in the gateway's shape.
        if(method.equals("getAgentTranscriptTail")&&serverRouted(agent)){
            try{JSONObject page=serverPage(body);verifyHistoryBinding(binding,selectionRequired);return page;}
            catch(GrokCore.Failure refused){if(!serverPathMissing(refused))throw refused;}
        }
        // Bots run on Grok's server keep their call records there (Grok Bot Android 1.18.0 and later). A server that
        // doesn't take this Bot's record sends it to the gateway; a reply that never arrived is never replayed there.
        if((write||method.equals("getVoiceCall"))&&serverRouted(agent)){
            try{
                if(write){serverCall("RecordGrokBotVoiceCall",new JSONObject().put("agentId",agent).put("record",body.getJSONObject("record")));verifyHistoryBinding(binding,false);return null;}
                JSONObject reply=serverCall("GetGrokBotVoiceCall",new JSONObject().put("agentId",agent).put("callId",body.getString("callId")));
                verifyHistoryBinding(binding,false);return reply.optJSONObject("record");
            }catch(GrokCore.Failure refused){if(!serverPathMissing(refused))throw refused;}
        }
        JSONObject config=GrokCore.validateConfig(auth.currentConfig());verifyHistoryBinding(binding,selectionRequired);
        Request.Builder request=historyRequest(config,method);
        long remaining=binding.optLong("deadlineMs",System.currentTimeMillis()+30000)-System.currentTimeMillis();if(remaining<=0)throw new GrokCore.Failure("Shared history took too long to load.",true);
        Object result;
        try{result=historyWire(request,body,method,Math.min(30000,remaining));}
        catch(GrokCore.Failure interrupted){
            // A gateway that moved on from this config refused before acting: one retry with a fresh one.
            long left=binding.optLong("deadlineMs",System.currentTimeMillis()+30000)-System.currentTimeMillis();
            if(GrokCore.staleGateway(interrupted)&&left>=3000){auth.forgetConfig(GrokCore.configKey(config));config=GrokCore.validateConfig(auth.currentConfig());verifyHistoryBinding(binding,selectionRequired);
                result=historyWire(historyRequest(config,method),body,method,Math.min(30000,left));verifyHistoryBinding(binding,selectionRequired);return result;}
            // Reads are idempotent; one fresh attempt within the same deadline. Writes are never replayed.
            if(write||!INTERRUPTED.equals(interrupted.getMessage())||left<3000)throw interrupted;
            verifyHistoryBinding(binding,selectionRequired);result=historyWire(request,body,method,Math.min(30000,left));
        }
        verifyHistoryBinding(binding,selectionRequired);return result;
    }
    /** Adds the gateway's sign-in and routing headers (GrokCore.gatewayHeaders) to a gateway request. */
    private static Request.Builder signed(Request.Builder request,JSONObject config)throws Exception{
        JSONObject headers=GrokCore.gatewayHeaders(config);Iterator<String> keys=headers.keys();
        while(keys.hasNext()){String key=keys.next();request.header(key,headers.getString(key));}
        return request;
    }
    private static Request.Builder historyRequest(JSONObject config,String method)throws Exception{
        return signed(new Request.Builder().url(config.getString("gatewayUrl")+"/api/"+method),config);
    }
    private static Object historyWire(Request.Builder request,JSONObject body,String method,long timeoutMs)throws Exception {
        byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);
        try {
            if(bytes.length>1024*1024)throw new GrokCore.Failure("History request is too large.",true);
            RequestBody payload=new RequestBody(){public MediaType contentType(){return MediaType.get("application/json; charset=utf-8");}
                public long contentLength(){return bytes.length;}public boolean isOneShot(){return true;}
                public void writeTo(okio.BufferedSink sink)throws java.io.IOException{sink.write(bytes);}};
            okhttp3.Call call=(method.equals("recordVoiceCall")?Clients.HTTP:Clients.HISTORY).newCall(request.post(payload).build());call.timeout().timeout(timeoutMs,TimeUnit.MILLISECONDS);
            try(Response response=call.execute()){
                if(response.code()!=200&&!(method.equals("recordVoiceCall")&&response.code()==204))throw new GrokCore.Failure("History sync failed (HTTP "+response.code()+").",true,"",response.code());
                byte[] received=response.body()==null?new byte[0]:GrokVault.readBounded(response.body().byteStream(),1024*1024);
                try{
                    String raw=new String(received,StandardCharsets.UTF_8).trim();
                    Object result=raw.isEmpty()?null:new org.json.JSONTokener(raw).nextValue();
                    if(method.equals("recordVoiceCall")&&(result==null||result==JSONObject.NULL||(result instanceof JSONObject&&((JSONObject)result).length()==0)))return null;
                    if(method.equals("getVoiceCall")&&(result==JSONObject.NULL||result==null))return null;
                    if(method.equals("getConversationOutline")&&result instanceof JSONArray)return result;
                    if(!method.equals("getConversationOutline")&&!method.equals("recordVoiceCall")&&result instanceof JSONObject)return result;
                    throw new GrokCore.Failure("Grok returned an unsupported history response.",true);
                }finally{java.util.Arrays.fill(received,(byte)0);}
            }
        }catch(GrokCore.Failure safe){throw safe;}
        catch(Exception ignored){throw new GrokCore.Failure(INTERRUPTED,true);}
        finally{java.util.Arrays.fill(bytes,(byte)0);}
    }
    /** Receives the live event stream: the call once made, the account once open, then each frame's data until it returns false. */
    static final String SIGNED_OUT="signed_out";
    interface EventSink {
        void opened(okhttp3.Call call);
        void connected(String identity);
        boolean frame(String data) throws Exception;
    }
    /**
     * Reads the gateway's live event stream with the same credentials as its /api calls, as Grok Bot Android
     * 1.17.0 does, until it ends, the sink stops or the call is cancelled. Blocking.
     */
    void events(String channels,EventSink sink) throws Exception {
        JSONObject state=auth.state();
        // Only a missing sign-in stops the stream. "connecting" (a config fetch in flight, or one a killed process
        // left marked) is still signed in: currentConfig() below fetches the config or fails and the stream retries.
        if(!state.optBoolean("linked"))throw new GrokCore.Failure("Not signed in.",true,SIGNED_OUT);
        String identity=state.optString("account_key","")+"/"+state.optString("auth_generation","");
        JSONObject config=GrokCore.validateConfig(auth.currentConfig());
        if(BuildConfig.DEBUG&&debugGatewayDown)throw new GrokCore.Failure("Live updates refused (HTTP 404).",true,"",404);
        Request.Builder request=new Request.Builder().get()
            .url(config.getString("gatewayUrl")+"/events?channels="+java.net.URLEncoder.encode(channels,"UTF-8")+"&surface=mobile")
            .header("Accept","text/event-stream").header("Accept-Encoding","identity");
        signed(request,config);
        okhttp3.Call call=Clients.EVENTS.newCall(request.build());sink.opened(call);
        try(Response response=call.execute()){
            if(response.code()!=200||response.body()==null){
                // Like the gateway's /api calls: a moved gateway gets a fresh config on the next attempt.
                if(response.code()==401||response.code()==404||response.code()==417)auth.forgetConfig(GrokCore.configKey(config));
                throw new GrokCore.Failure("Live updates refused (HTTP "+response.code()+").",true,"",response.code());
            }
            sink.connected(identity);
            okio.BufferedSource source=response.body().source();BotEvents.Frames frames=new BotEvents.Frames();
            while(true){
                String line;
                // A line longer than any frame is a broken stream; end it and let the caller reconnect.
                try{line=source.readUtf8LineStrict(BotEvents.MAX_FRAME);}catch(java.io.EOFException ended){return;}
                String data=frames.line(line);if(data!=null&&!sink.frame(data))return;
            }
        }
    }
    /**
     * The gateway's current trays (getTrays, read-only, as the official app reads them on each connect), for this
     * account ("account_key/auth_generation"): what the stream may have missed. Another account's sign-in refuses.
     */
    JSONArray trays(String identity) throws Exception {
        signedInAs(identity);JSONObject reply=gateway(GrokCore.validateConfig(auth.currentConfig()),"getTrays",new JSONObject());signedInAs(identity);
        // A bare array, as listAgents sends, comes back under "agents".
        JSONArray trays=reply.optJSONArray("agents");if(trays==null)trays=reply.optJSONArray("trays");
        if(trays==null)throw new GrokCore.Failure("Grok returned unsupported trays.",true);
        return trays;
    }
    private static String signIn(JSONObject state){return state.optString("account_key")+"/"+state.optString("auth_generation");}
    private void signedInAs(String identity) throws Exception {
        JSONObject state=auth.state();
        if(!state.optBoolean("linked")||!identity.equals(state.optString("account_key")+"/"+state.optString("auth_generation")))throw new GrokCore.Failure("Grok sign-in changed.",true);
    }
    /** The service's own refusal codes for a message, in words; anything else stays a plain refusal. */
    static GrokCore.Failure sendRefused(String code){
        switch(code==null?"":code){
            case "send/message-too-long":return new GrokCore.Failure("This message is too long for Grok. Nothing was sent.",true,code);
            case "send/agent-unavailable":return new GrokCore.Failure("This Bot can't take messages right now. Nothing was sent.",true,code);
            case "send/agent-no-access":return new GrokCore.Failure("You can't message this Bot. Nothing was sent.",true,code);
            case "send/nonce-digest-mismatch":return new GrokCore.Failure("Grok already has a different message with this id. Nothing new was sent.",true,code);
            default:return new GrokCore.Failure("Grok refused the message. Nothing was sent.",true,code==null?"":code);
        }
    }

    // ---- Bots run on Grok's server (harness "temporal"), as Grok Bot Android 1.25.0 reaches them ----

    /** The live stream's per-Bot state (unread, preview, working), shared by the Bot list and ServerEvents. */
    static final ServerTranscripts.States SERVER_STATES=new ServerTranscripts.States();
    private static final ThreadLocal<Boolean> RETRYING=ThreadLocal.withInitial(()->false);
    /** Debug builds: every gateway request fails as if the gateway were unreachable (404), to check the fallbacks. */
    static volatile boolean debugGatewayDown;
    /** Gateway row fields a server row lacks: the photo the watch already shrank, the role line, a teammate's session. */
    private static final String[] GATEWAY_EXTRAS={"avatarDataUrl","title","viewerSessionId","hasUnread","unreadCount","isRunning","isRunningTurn","isComposingMessage","lastMessagePreview","lastActivityAt","lastViewedAt","awaitingUserResponse","notifyOnUpdatesEnabled","notifyOnlyMe"};

    /**
     * GrokCore's requests. Bots run on Grok's server are listed, read and messaged there, like the official app;
     * everything else, and anything the server doesn't take, goes to the gateway.
     */
    private JSONObject coreRequest(JSONObject config,String method,JSONObject body) throws Exception {
        // GrokCore's second try after it dropped a stale gateway config (stale) is this thread's next request.
        boolean retrying=RETRYING.get();RETRYING.set(false);
        switch(method){
            case "listAgents":{
                // Overlap the server roster fetch (own + team) with the gateway listAgents download.
                java.util.concurrent.Future<JSONArray> serverFuture=ROSTER_PARALLEL.submit(this::serverRoster);
                JSONObject box;
                try{box=gateway(config,method,body);}
                catch(Exception unavailable){
                    // A 401, 404 or 417 (a box asleep) first gets GrokCore's one fresh sandbox start and retry.
                    if(!retrying&&GrokCore.staleGateway(unavailable)){serverFuture.cancel(false);throw unavailable;}
                    // Then, like Grok Bot 1.25, Grok's own list still stands without the gateway's.
                    return serverRosterOnly(unavailable,serverFuture);
                }
                // Report a problem's timings describe the gateway list, not the server's.
                long[] transfer=LAST_TRANSFER.get().clone();
                try{return withServerRoster(box,serverFuture);}finally{LAST_TRANSFER.set(transfer);}
            }
            case "getAgentTranscriptTail":
                if(serverRouted(body.optString("id")))try{return serverPage(body);}catch(GrokCore.Failure refused){if(!serverPathMissing(refused))throw refused;}
                break;
            case "sendPrompt":
                // The official app sends every message through the server since 1.18.0.
                try{return serverSend(body);}catch(GrokCore.Failure refused){if(!serverPathMissing(refused))throw refused;}
                break;
            default:break;
        }
        return gateway(config,method,body);
    }
    /**
     * The gateway's Bot list with the server's over it: the server's row for a Bot run there (with the gateway's
     * photo and, until the live stream knows the Bot, its state), the gateway's for the rest. A Bot the server
     * runs but no longer lists is gone. If the server list can't be read, the gateway's stands.
     */
    private JSONObject withServerRoster(JSONObject box,java.util.concurrent.Future<JSONArray> serverFuture) throws Exception {
        JSONArray server;
        try{server=serverFuture.get();}
        catch(Exception unavailable){Throwable cause=unavailable instanceof java.util.concurrent.ExecutionException&&unavailable.getCause()!=null?unavailable.getCause():unavailable;
            android.util.Log.i("GrokWearServer","roster from gateway only: "+cause.getClass().getSimpleName());return box;}
        JSONArray boxRows=box.optJSONArray("agents");if(boxRows==null)boxRows=new JSONArray();
        JSONArray merged=ServerTranscripts.roster(server,boxRows,GATEWAY_EXTRAS,SERVER_STATES,System.currentTimeMillis());
        if(BuildConfig.DEBUG)android.util.Log.i("GrokWearServer","roster server="+server.length()+" gateway="+boxRows.length()+" listed="+merged.length());
        return new JSONObject().put("agents",merged);
    }
    /**
     * The gateway's list couldn't be read: the server's list alone, so Bots run on Grok's servers stay usable. If
     * the server's can't be read either, the gateway's failure stands, as before.
     */
    private JSONObject serverRosterOnly(Exception gatewayFailure,java.util.concurrent.Future<JSONArray> serverFuture) throws Exception {
        JSONArray server;
        try{server=serverFuture.get();}catch(Exception alsoUnavailable){throw gatewayFailure;}
        String why=gatewayFailure instanceof GrokCore.Failure&&((GrokCore.Failure)gatewayFailure).status>0?"HTTP "+((GrokCore.Failure)gatewayFailure).status:gatewayFailure.getClass().getSimpleName();
        android.util.Log.i("GrokWearServer","roster from server only: gateway "+why);
        ProblemReport.event(app,"Bot list: gateway unavailable ("+why+"), listed Grok's server Bots");
        return new JSONObject().put("agents",ServerTranscripts.roster(server,new JSONArray(),GATEWAY_EXTRAS,SERVER_STATES,System.currentTimeMillis()));
    }
    /** ListGrokBotAgents: your own Bots, and with a team the team's Bots you added in parallel, as the official app asks. */
    private JSONArray serverRoster() throws Exception {
        JSONObject context=auth.core.backendContext();bound();
        java.util.concurrent.Future<JSONArray> teamFuture=context.has("selectedTeamId")
            ?ROSTER_PARALLEL.submit(()->recovering(Clients.HTTP,"ListGrokBotAgents",new JSONObject().put("includeTeamAgents",true).put("addedTeamAgentsOnly",true),context,this::bound).optJSONArray("agents"))
            :null;
        JSONArray rows=new JSONArray();
        try{
            JSONObject own=recovering(Clients.HTTP,"ListGrokBotAgents",new JSONObject(),context,this::bound);
            JSONArray list=own.optJSONArray("agents");
            if(list==null)throw new GrokCore.Failure("Grok returned an unsupported Bot list.",true);
            for(int i=0;i<Math.min(500,list.length());i++)rows.put(list.get(i));
            if(teamFuture!=null){
                JSONArray team=teamFuture.get();
                if(team!=null)for(int i=0;i<Math.min(500,team.length());i++)rows.put(team.get(i));
            }
            return rows;
        }catch(Exception failed){
            // Never interrupt: the request may be renewing the sign-in, and a renewal cut off halfway can sign the watch out.
            if(teamFuture!=null)teamFuture.cancel(false);
            if(failed instanceof java.util.concurrent.ExecutionException&&failed.getCause() instanceof Exception)throw (Exception)failed.getCause();
            throw failed;
        }
    }
    /** A chat page from the server, in the gateway's shape: {id, limit, beforeSeq?, sessionId?} to {entries, nextBeforeSeq?}. */
    private JSONObject serverPage(JSONObject body) throws Exception {
        if(BuildConfig.DEBUG)android.util.Log.i("GrokWearServer","chat page via server limit="+body.optInt("limit")+" before="+body.has("beforeSeq"));
        int limit=Math.max(1,Math.min(499,body.optInt("limit",50)));
        JSONObject request=new JSONObject().put("agentId",body.getString("id")).put("limit",limit+1);
        if(!body.optString("sessionId").isEmpty())request.put("sessionId",body.getString("sessionId"));
        if(body.has("beforeSeq"))request.put("beforeSeq",Long.toString(body.getLong("beforeSeq")));
        JSONObject reply=serverCall("ListGrokBotTranscriptEntries",request);
        // The newest page of a Bot's main chat: the server stream follows that chat from here.
        if(!body.has("beforeSeq")&&body.optString("sessionId").isEmpty())ServerEvents.follow(body.getString("id"),ServerTranscripts.marks(reply));
        return ServerTranscripts.page(reply,limit);
    }
    /**
     * A message through the server (SendGrokBotUserMessage), from GrokCore's gateway body. A refusal comes back as
     * the service's words; a lost reply stays uncertain for GrokCore, which never sends it again on its own, and
     * confirmMessage asks Grok what became of it (SendStatus).
     */
    private JSONObject serverSend(JSONObject body) throws Exception {
        String session=body.optString("sessionId",""),nonce=body.getString("clientNonce");
        JSONObject request=new JSONObject().put("agentId",body.getString("agentId")).put("messageId",nonce)
            .put("text",body.getString("prompt")).put("sentAtMs",Long.toString(body.optLong("firstSentAtMs",System.currentTimeMillis())))
            .put("isFork",false).put("attachmentPaths",new JSONArray()).put("attachmentNames",new JSONArray())
            .put("source","GROK_BOT_CLIENT_SURFACE_MOBILE").put("renderedCardKinds",new JSONArray()).put("sendSource","GROK_BOT_SEND_SOURCE_CHAT");
        if(!session.isEmpty()){request.put("sessionId",session);if(session.startsWith("task:"))request.put("taskId",session.substring(5));}
        String language=java.util.Locale.getDefault().getLanguage();if(language.matches("[a-z]{2,3}"))request.put("language",language);
        JSONObject reply;
        try{reply=serverCall("SendGrokBotUserMessage",request);}
        catch(GrokCore.Failure failed){
            if(!failed.rejected&&!serverPathMissing(failed)){
                JSONObject ask=new JSONObject().put("agentId",request.getString("agentId")).put("messageId",nonce);
                for(String key:new String[]{"sessionId","taskId"})if(request.has(key))ask.put(key,request.getString(key));
                SendStatus.ALL.start(nonce,ask,System.currentTimeMillis());
            }else SendStatus.ALL.end(nonce);
            throw failed;
        }
        SendStatus.ALL.end(nonce);
        if(BuildConfig.DEBUG)android.util.Log.i("GrokWearServer","send via server delivery="+reply.optString("delivery","(none)"));
        if("GROK_BOT_USER_MESSAGE_DELIVERY_REFUSED".equals(reply.optString("delivery"))){
            JSONObject refusal=reply.optJSONObject("refusal");throw sendRefused(refusal==null?"":refusal.optString("failureCode",""));
        }
        return new JSONObject().put("accepted",true);
    }
    /** Whether any listed Bot runs on Grok's server, from the photo-free roster index (no network). */
    boolean hasServerBots() throws Exception {
        GrokCore.RosterIndex index=rosterIndex();
        return index!=null&&index.hasServerBots;
    }
    /** A saved Bot row with the live stream's state over it, for a live update; null for a Bot not listed yet. */
    JSONObject serverRow(String botId,JSONObject changed) throws Exception {
        GrokCore.RosterIndex index=rosterIndex();
        if(index==null||!index.present)return null;
        JSONObject base=index.byId.get(botId);if(base==null)return null;
        JSONObject row=SameJson.copy(base);
        if(changed!=null){JSONObject fresh=GrokCore.rosterRow(changed,0);
            if(fresh!=null)for(String key:new String[]{"name","title","avatarShape","avatarColor","voiceId","voiceSpeed","voiceLanguage","hiddenFromSidebar","notifyOnUpdatesEnabled","notifyOnlyMe"}){if(fresh.has(key))row.put(key,fresh.get(key));}}
        return SERVER_STATES.over(row,System.currentTimeMillis());
    }
    /** Saved photo-free row for one Bot with live server state over it, or null when not listed yet. */
    JSONObject savedBot(String botId) throws Exception {
        if(botId==null||botId.isEmpty())return null;
        GrokCore.RosterIndex index=rosterIndex();
        if(index==null||!index.present)return null;
        JSONObject base=index.byId.get(botId);
        return base==null?null:SERVER_STATES.over(base,System.currentTimeMillis());
    }
    /**
     * The saved rows for these Bots with the live stream's state over them, for one agentState frame; Bots not listed
     * yet are left out. Uses the photo-free RosterIndex in O(|botIds|) instead of re-parsing the photo-laden roster.
     */
    java.util.List<JSONObject> serverRows(java.util.Collection<String> botIds) throws Exception {
        if(botIds.isEmpty())return new java.util.ArrayList<>();
        GrokCore.RosterIndex index=rosterIndex();
        return index==null||!index.present?new java.util.ArrayList<>():SERVER_STATES.over(index.byId,botIds,System.currentTimeMillis());
    }
    /** Timestamp of the cached roster for the signed-in account, without parsing or copying any Bot rows. */
    long rosterFetchedAtMs() throws Exception {
        GrokCore.RosterIndex index=rosterIndex();
        return index==null?0:index.fetchedAtMs;
    }
    /** Activity-only rows for reply-alert catch-up if the saved roster is fresher than freshMs, else null. */
    JSONArray savedActivity(long freshMs) throws Exception {
        GrokCore.RosterIndex index=rosterIndex();
        if(index==null||!index.present)return null;
        long age=System.currentTimeMillis()-index.fetchedAtMs;
        if(index.fetchedAtMs<=0||age<0||age>=freshMs)return null;
        JSONArray activity=new JSONArray();
        for(JSONObject row:index.byId.values()){
            JSONObject kept=new JSONObject().put("id",row.optString("id"));
            for(String key:new String[]{"isRunning","isRunningTurn","isComposingMessage","notifyOnUpdatesEnabled","notifyOnlyMe","viewerIsOwner"})if(row.has(key))kept.put(key,row.opt(key));
            activity.put(kept);
        }
        return activity;
    }
    /** The photo-free roster index for the signed-in account (disk/cache only), or null when signed out. */
    private GrokCore.RosterIndex rosterIndex() throws Exception {
        JSONObject state=auth.state();if(!state.optBoolean("linked"))return null;
        return core.rosterIndex(state.getString("account_key"),state.getString("auth_generation"));
    }
    interface ServerSink {
        void opened(okhttp3.Call call);
        void connected(String identity);
        boolean frame(JSONObject frame) throws Exception;
    }
    /**
     * WatchGrokBotTranscripts: the server's live stream of Bot state for this account, until it ends or the sink
     * stops: Bot state, roster changes and, for the chats in cursors, their new and changed entries.
     */
    void watchServer(JSONArray cursors,ServerSink sink) throws Exception {
        JSONObject state=auth.state();
        if(!state.optBoolean("linked"))throw new GrokCore.Failure("Not signed in.",true,SIGNED_OUT);
        String identity=state.optString("account_key","")+"/"+state.optString("auth_generation","");
        JSONObject context=auth.core.backendContext();bound();
        byte[] bytes=ServerTranscripts.envelope(new JSONObject().put("cursors",cursors)
            .put("includeUnlistedAgents",context.has("selectedTeamId")).put("inlineBodyMaxBytes",65536));
        RequestBody payload=new RequestBody(){
            public MediaType contentType(){return MediaType.get("application/connect+json");}
            public long contentLength(){return bytes.length;}
            public boolean isOneShot(){return true;}
            public void writeTo(okio.BufferedSink sink)throws java.io.IOException{sink.write(bytes);}
        };
        okhttp3.Call call=Clients.SERVER_EVENTS.newCall(backendRequest("WatchGrokBotTranscripts",context).header("Content-Type","application/connect+json").post(payload).build());
        sink.opened(call);
        try(Response response=call.execute()){
            if(response.code()!=200||response.body()==null){
                byte[] raw=null;try{if(response.body()!=null)raw=GrokVault.readBounded(response.body().byteStream(),16384);}catch(Exception unreadable){raw=null;}
                ServiceRefusal refusal=ServiceRefusal.parse(response.code(),response.header(ServiceRefusal.HINT_HEADER),raw);
                // A rejected token or an old client version recovers before the next attempt.
                try{auth.core.recoverRejected(context,refusal);}catch(Exception ignored){}
                GrokCore.Failure refused=new GrokCore.Failure("Live updates refused (HTTP "+response.code()+").",true,"",response.code());refused.refusal=refusal;throw refused;
            }
            sink.connected(identity);
            ServerTranscripts.Frames frames=new ServerTranscripts.Frames(response.body().byteStream());
            while(true){JSONObject frame=frames.next();if(frame==null||!sink.frame(frame))return;}
        }
    }

    private static JSONObject gateway(JSONObject config,String method,JSONObject body) throws Exception {
        if(!java.util.Arrays.asList("listAgents","setVoiceCallPresence","sendPrompt","getAgentTranscriptTail","setAgentUnread","resolveAutoReviewApproval","setAgentVoice","getTrays","submitUserForm","dismissUserForm","respondToWidget","dismissWidget").contains(method))throw new GrokCore.Failure("This Grok operation is not enabled.",true);
        JSONObject valid=GrokCore.validateConfig(config);
        if(BuildConfig.DEBUG&&debugGatewayDown)throw new GrokCore.Failure("Grok request failed (HTTP 404).",true,"",404);
        Request.Builder request=signed(new Request.Builder().url(valid.getString("gatewayUrl")+"/api/"+method),valid);
        if("listAgents".equals(method))return execute(Clients.ROSTER,request,body,true,true);
        if(!"sendPrompt".equals(method))return execute(request,body,true);
        try{return execute(request,body,false);}
        catch(GrokCore.Failure refused){
            if(!refused.rejected)throw refused;
            throw sendRefused(refused.code);
        }
    }
    /** The Connect error code token of a refused call, or "". Nothing else from the body is kept. */
    static String errorCode(byte[] received){
        if(received==null)return "";
        try{JSONObject error=new JSONObject(new String(received,StandardCharsets.UTF_8));String code=error.optString("failureCode",error.optString("code"));return code.matches("[a-z_/-]{1,60}")?code:"";}
        catch(Exception unreadable){return "";}
    }
    private static JSONObject execute(Request.Builder request,JSONObject body,boolean arrayAllowed) throws Exception {return execute(Clients.HTTP,request,body,arrayAllowed);}
    /**
     * The last gateway reply on this thread, for Report a problem: ms until the reply started, ms to read
     * it, and its size in bytes; -1 when unknown. Tells a slow server from a slow link.
     */
    static final ThreadLocal<long[]> LAST_TRANSFER=ThreadLocal.withInitial(()->new long[]{-1,-1,-1});
    private static JSONObject execute(OkHttpClient client,Request.Builder request,JSONObject body,boolean arrayAllowed) throws Exception {return execute(client,request,body,arrayAllowed,false);}
    /** roster: the Bot list, read through RosterStream instead of the 1 MB cap. */
    private static JSONObject execute(OkHttpClient client,Request.Builder request,JSONObject body,boolean arrayAllowed,boolean roster) throws Exception {
        byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);LAST_TRANSFER.set(new long[]{-1,-1,-1});long sent=System.nanoTime();
        try {
            if(bytes.length>1024*1024)throw new GrokCore.Failure("Grok request is too large.",true);
            RequestBody payload=new RequestBody(){
                public MediaType contentType(){return MediaType.get("application/json; charset=utf-8");}
                public long contentLength(){return bytes.length;}
                public boolean isOneShot(){return true;}
                public void writeTo(okio.BufferedSink sink)throws java.io.IOException{sink.write(bytes);}
            };
            try(Response response=client.newCall(request.post(payload).build()).execute()) {
                // A 4xx is the service refusing; a 5xx may or may not have taken effect.
                if(response.code()!=200){
                    byte[] raw=null;
                    try{if(response.body()!=null)raw=GrokVault.readBounded(response.body().byteStream(),16384);}catch(Exception unreadable){raw=null;}
                    try{
                        String hint=response.header(ServiceRefusal.HINT_HEADER);if(hint==null)hint=response.header("trailer-"+ServiceRefusal.HINT_HEADER);
                        GrokCore.Failure refused=new GrokCore.Failure("Grok request failed (HTTP "+response.code()+").",response.code()<500,errorCode(raw),response.code());
                        refused.refusal=ServiceRefusal.parse(response.code(),hint,raw);throw refused;
                    }finally{if(raw!=null)java.util.Arrays.fill(raw,(byte)0);}
                }
                if(response.body()==null)throw new java.io.IOException();
                long started=System.nanoTime();
                long[] raw={-1};
                byte[] received=roster?RosterStream.read(response.body().byteStream(),raw,PhotoShrink.INSTANCE):GrokVault.readBounded(response.body().byteStream(),1024*1024);
                LAST_TRANSFER.set(new long[]{(started-sent)/1_000_000,(System.nanoTime()-started)/1_000_000,roster?raw[0]:received.length});
                try {String text=new String(received,StandardCharsets.UTF_8);
                    // Some operations answer with nothing (or null) on success.
                    if(text.trim().isEmpty()||text.trim().equals("null"))return new JSONObject();
                    if(arrayAllowed&&text.trim().startsWith("["))return new JSONObject().put("agents",new JSONArray(text));
                    return new JSONObject(text);
                }finally{java.util.Arrays.fill(received,(byte)0);}
            }
        }catch(GrokCore.Failure safe){throw safe;}
        // A dropped or timed-out request may have reached Grok: not a refusal.
        // The cause stays for Report a problem; only this wording is shown.
        catch(Exception failure){GrokCore.Failure lost=new GrokCore.Failure("Grok connection failed. Check sign-in before trying again.",false);lost.initCause(failure);throw lost;}
        finally{java.util.Arrays.fill(bytes,(byte)0);}
    }
}
