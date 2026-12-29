package si.zya.grokwear;

import org.json.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/** Account/Bot-scoped final text only. A lost write response is never replayed automatically. */
final class HistoryCoordinator {
    interface Store {JSONObject read()throws Exception;void write(JSONObject root)throws Exception;}
    interface Transport {Object request(String method,JSONObject body,JSONObject binding)throws Exception;}
    interface Guard {void check(JSONObject binding,boolean selected)throws Exception;}
    interface Clock {long now();}
    static final class Context {
        final String accountKey,authGeneration,agentId,sessionId;
        private final String identity,recent;
        Context(JSONObject binding,JSONArray turns)throws Exception {accountKey=binding.getString("accountKey");authGeneration=binding.getString("authGeneration");agentId=binding.getString("agentId");sessionId=binding.optString("sessionId","");identity=binding.toString();recent=turns.toString();}
        JSONArray turns()throws Exception{return new JSONArray(recent);}
        JSONObject binding()throws Exception{return new JSONObject(identity);}
    }
    private static final Object LOCK=new Object();
    private static final Set<String> INFLIGHT=new HashSet<>();
    private static final int MAX_STORE=1500*1024,MAX_CALL=640*1024,MAX_TEXT=8192;
    /** How old a saved page may be and still seed a call when the network cannot refresh it. */
    static final long SAVED_CONTEXT_MS=15*60_000L;
    private final Store store,outboxStore;private final Transport transport;private final Guard guard;private final Clock clock;
    HistoryCoordinator(Store store,Transport transport,Guard guard,Clock clock){this(store,null,transport,guard,clock);}
    /** Split-store mode: cached chat pages (up to 1.5 MB) live apart from the tiny call outbox (a few KB). */
    HistoryCoordinator(Store pagesStore,Store outboxStore,Transport transport,Guard guard,Clock clock){
        this.store=pagesStore;this.outboxStore=outboxStore;this.transport=transport;this.guard=guard;this.clock=clock;
    }
    static Context prepare(BotAccount account,JSONObject bot)throws Exception {
        JSONObject binding=account.historyBinding();if(!binding.getString("agentId").equals(bot.optString("id")))throw fail("Grok Bot changed. Start the call again.");
        return account.continuity.prepare(binding);
    }
    static JSONObject stage(BotAccount account,Context context,JSONObject record)throws Exception{return account.continuity.stage(context,record);}
    static JSONObject record(BotAccount account,Context context,JSONObject record)throws Exception{return account.continuity.record(context,record);}
    private static final class CacheBatch {
        final String revision;final Map<String,JSONObject> pages=new LinkedHashMap<>();
        CacheBatch(String revision){this.revision=revision;}
    }
    Context prepare(JSONObject binding)throws Exception {
        long deadline=clock.now()+45000;
        validateBinding(binding);guard.check(binding,true);CacheBatch batch;
        synchronized(LOCK){guard.check(binding,true);batch=new CacheBatch(scope(binding).getString("revision"));}
        Map<String,JSONObject> voiceRecords=new HashMap<>();Long before=null;List<JSONObject> eligible=new ArrayList<>();Set<String> seen=new HashSet<>();boolean more=false;
        for(int pageNumber=0;pageNumber<3;pageNumber++){
            JSONObject page;
            // Older pages only deepen context. A weak watch link must not refuse a call
            // that already has the newest page.
            if(pageNumber==0)page=readPage(binding,before,50,deadline,voiceRecords,batch);
            else try{page=readPage(binding,before,50,deadline,voiceRecords,batch);}catch(GrokCore.Failure weak){break;}
            if(page.optBoolean("stale")){
                // A recent saved page of this exact conversation can start the call; an old one cannot.
                if(pageNumber>0)break;
                long age=clock.now()-page.optLong("fetchedAtMs",0);
                if(age<0||age>SAVED_CONTEXT_MS)throw fail("Couldn't load this chat on the current connection. Try again with a stronger signal.");
            }
            // A missing voice-call detail leaves its summary row; the remaining text is still current.
            JSONArray entries=page.getJSONArray("entries");List<JSONObject> older=new ArrayList<>();
            for(int i=0;i<entries.length();i++){JSONObject row=entries.getJSONObject(i);String role=row.optString("role");if(!role.equals("user")&&!role.equals("assistant")||row.optString("source").equals("attachment"))continue;String key=row.getString("id")+"@"+row.optString("seq");if(seen.add(key))older.add(row);}
            older.addAll(eligible);eligible=older;more=page.optBoolean("hasMore");
            List<JSONObject> window=recent(eligible);
            if(window.size()>=20||!more||page.optBoolean("stale"))break;
            before=cursor(page.opt("nextBeforeSeq"));if(before==null)break;
        }
        List<JSONObject> selected=recent(eligible);
        if(selected.isEmpty()&&more)throw fail("Recent shared history needs more pages. Open History before starting voice.");
        boolean hasUser=false;for(JSONObject row:eligible)if(row.optString("role").equals("user")){hasUser=true;break;}
        if(selected.isEmpty()&&hasUser)throw fail("Recent shared history is too large to load safely.");
        JSONArray turns=new JSONArray();for(JSONObject row:selected)turns.put(new JSONObject().put("id",row.getString("id")).put("speaker",row.getString("role")).put("text",row.getString("text")).put("atMs",row.optLong("atMs")));
        guard.check(binding,true);
        try {synchronized(LOCK){
            guard.check(binding,true);JSONObject root=active(binding,batch.revision),pages=root.getJSONObject("pages");
            JSONObject outRoot=outboxView(root,binding);int pendingNow=pending(outRoot,binding);
            boolean dirty=false;
            for(Map.Entry<String,JSONObject> entry:batch.pages.entrySet()){
                JSONObject current=pages.optJSONObject(entry.getKey()),incoming=entry.getValue();
                if(current==null||current.optLong("fetchedAtMs")<=incoming.optLong("fetchedAtMs")){
                    if(current!=null&&sameCachedPage(current,incoming,pendingNow))continue;
                    pages.put(entry.getKey(),copy(incoming).put("pendingCount",pendingNow));dirty=true;
                }
            }
            if(dirty){trimPages(pages);write(root);}
        }}catch(GrokCore.Failure safe){throw safe;}
        catch(Exception ignored){throw fail("Could not save shared history safely. Try again before starting voice.");}
        guard.check(binding,true);return new Context(binding,turns);
    }
    private static List<JSONObject> recent(List<JSONObject> rows)throws Exception {
        List<JSONObject> selected=new ArrayList<>();int chars=0;
        for(int i=rows.size()-1;i>=0&&selected.size()<20;i--){JSONObject row=rows.get(i);String text=row.getString("text");if(chars+text.length()>12000)break;chars+=text.length();selected.add(row);}
        Collections.reverse(selected);while(!selected.isEmpty()&&!selected.get(0).optString("role").equals("user"))selected.remove(0);return selected;
    }
    JSONObject page(JSONObject binding,Long before,int limit)throws Exception {return readPage(binding,before,limit,clock.now()+45000,new HashMap<>(),null);}
    /** Blocking bounded background work; history reads never upload or reconcile. */
    void recoverPending(JSONObject binding)throws Exception {
        validateBinding(binding);guard.check(binding,true);
        JSONObject recovery=copy(binding).put("deadlineMs",clock.now()+30000);recoverOne(recovery);guard.check(binding,true);
    }
    private JSONObject readPage(JSONObject binding,Long before,int limit,long deadline,Map<String,JSONObject> voiceRecords,CacheBatch batch)throws Exception {
        validateBinding(binding);if(limit<1||limit>100||before!=null&&before<0)throw fail("Invalid history page request.");guard.check(binding,true);
        String revision;JSONObject cached;
        synchronized(LOCK){guard.check(binding,false);JSONObject root=batch==null?scope(binding):active(binding,batch.revision);revision=root.getString("revision");cached=cached(root,binding,before,limit);
            if(cached==null&&before==null)cached=newest(root,binding);}
        JSONObject requestBinding=copy(binding).put("deadlineMs",deadline);
        try {
            if(clock.now()>=deadline)throw fail("Shared history took too long to load.");
            JSONObject body=new JSONObject().put("id",binding.getString("agentId")).put("limit",limit);if(before!=null)body.put("beforeSeq",before);if(!binding.optString("sessionId").isEmpty())body.put("sessionId",binding.getString("sessionId"));
            Object reply=transport.request("getAgentTranscriptTail",body,requestBinding);if(clock.now()>deadline)throw fail("Shared history took too long to load.");if(!(reply instanceof JSONObject))throw fail("Grok returned an unsupported history page.");
            JSONObject raw=(JSONObject)reply;JSONArray rawEntries=raw.optJSONArray("entries");if(rawEntries==null)throw fail("Grok returned an unsupported history page.");
            boolean[] incomplete={false};JSONArray entries=normalize(rawEntries,requestBinding,incomplete,voiceRecords);if(clock.now()>deadline)throw fail("Shared history took too long to load.");Long cursor=cursor(raw.opt("nextBeforeSeq"));if(before!=null&&cursor!=null&&cursor>=before)throw fail("Grok returned a repeated history cursor.");
            JSONObject page=new JSONObject().put("binding",copy(binding)).put("entries",entries).put("nextBeforeSeq",cursor==null?JSONObject.NULL:cursor).put("hasMore",cursor!=null).put("stale",false).put("syncStatus",incomplete[0]?"partial":"synced").put("fetchedAtMs",clock.now());
            guard.check(binding,true);synchronized(LOCK){JSONObject root=active(binding,revision);JSONObject outRoot=outboxView(root,binding);int pendingNow=pending(outRoot,binding);page.put("pendingCount",pendingNow);
                // Keep only the remote baseline: local pending turns are merged for
                // this caller, never embedded in a later cached/offline baseline.
                String key=pageKey(binding,before,limit);
                if(batch==null){
                    JSONObject pages=root.getJSONObject("pages"),existing=pages.optJSONObject(key);
                    if(existing==null||!sameCachedPage(existing,page,pendingNow)){pages.put(key,copy(page));trimPages(pages);write(root);}
                } else batch.pages.put(key,copy(page));
                if(before==null)mergeLocal(page,binding,outRoot);
            }
            return copy(page);
        }catch(Exception problem){guard.check(binding,true);synchronized(LOCK){JSONObject root=active(binding,revision);JSONObject outRoot=outboxView(root,binding);if(cached!=null){JSONObject fallback=copy(cached).put("stale",true).put("syncStatus","offline").put("pendingCount",pending(outRoot,binding));if(before==null)mergeLocal(fallback,binding,outRoot);return fallback;}
                JSONObject local=new JSONObject().put("binding",copy(binding)).put("entries",new JSONArray()).put("nextBeforeSeq",JSONObject.NULL).put("hasMore",false).put("stale",true).put("syncStatus","offline").put("pendingCount",pending(outRoot,binding));
                if(before==null){mergeLocal(local,binding,outRoot);if(local.getJSONArray("entries").length()>0)return local;}
            }throw fail("Could not load shared history. Check the connection and try again.");}
    }
    /** True when an already-cached page matches content and is fresh enough that rewriting up to 1.5 MB adds nothing. */
    private static boolean sameCachedPage(JSONObject existing,JSONObject incoming,int pendingNow){
        long age=incoming.optLong("fetchedAtMs")-existing.optLong("fetchedAtMs");
        if(age<0||age>=SAVED_CONTEXT_MS/2)return false;
        return existing.optInt("pendingCount",-1)==pendingNow
            &&existing.optBoolean("hasMore")==incoming.optBoolean("hasMore")
            &&existing.optString("syncStatus").equals(incoming.optString("syncStatus"))
            &&SameJson.same(existing.opt("nextBeforeSeq"),incoming.opt("nextBeforeSeq"))
            &&SameJson.same(existing.opt("binding"),incoming.opt("binding"))
            &&SameJson.same(existing.opt("entries"),incoming.opt("entries"));
    }
    private void recoverOne(JSONObject binding)throws Exception {
        JSONObject record=null,owner=null;
        synchronized(LOCK){guard.check(binding,true);JSONObject root=outboxReadForRecovery(binding);if(root==null||!same(root.optJSONObject("binding"),binding))return;JSONObject out=root.optJSONObject("outbox");if(out==null)return;Iterator<String> ids=out.keys();JSONObject chosen=null;long oldest=Long.MAX_VALUE;
            while(ids.hasNext()){JSONObject item=out.getJSONObject(ids.next()),candidate=item.getJSONObject("binding");if(item.optString("state").equals("confirmed")||!candidate.optString("agentId").equals(binding.optString("agentId"))||!candidate.optString("sessionId").equals(binding.optString("sessionId")))continue;long order=item.optLong("recoveryOrder");if(order<oldest){oldest=order;chosen=item;}}
            if(chosen!=null){long order=root.optLong("recoveryCounter")+1;root.put("recoveryCounter",order);chosen.put("recoveryOrder",order);writeOutbox(root);record=copy(chosen.getJSONObject("record"));owner=copy(chosen.getJSONObject("binding")).put("deadlineMs",binding.optLong("deadlineMs"));}}
        if(record!=null)record(new Context(owner,new JSONArray()),record);
    }
    private static void mergeLocal(JSONObject page,JSONObject binding,JSONObject root)throws Exception {
        JSONObject out=root==null?null:root.optJSONObject("outbox");
        if(out==null||out.length()==0)return;
        String agentId=binding.optString("agentId"),sessionId=binding.optString("sessionId");
        boolean any=false;
        for(Iterator<String> check=out.keys();check.hasNext();){
            JSONObject item=out.optJSONObject(check.next()),owner=item==null?null:item.optJSONObject("binding");
            if(owner!=null&&same(owner,binding)&&owner.optString("agentId").equals(agentId)&&owner.optString("sessionId").equals(sessionId)){any=true;break;}
        }
        if(!any)return;
        JSONArray entries=page.getJSONArray("entries");Set<String> ids=new HashSet<>();List<JSONObject> rows=new ArrayList<>();for(int i=0;i<entries.length();i++){JSONObject row=entries.getJSONObject(i);rows.add(row);ids.add(row.getString("id"));}
        Iterator<String> names=out.keys();while(names.hasNext()){
            JSONObject item=out.getJSONObject(names.next()),owner=item.getJSONObject("binding");if(!same(owner,binding)||!owner.optString("agentId").equals(agentId)||!owner.optString("sessionId").equals(sessionId))continue;
            JSONObject record=item.getJSONObject("record");String call=record.getString("callId");JSONArray turns=record.getJSONArray("turns");for(int i=0;i<turns.length();i++){JSONObject turn=turns.getJSONObject(i);String id=call+"/"+turn.getString("id");if(ids.add(id))rows.add(new JSONObject().put("id",id).put("role",turn.getString("speaker")).put("text",turn.getString("text")).put("atMs",turn.getLong("atMs")).put("source","voice").put("callId",call).put("syncStatus",item.optString("state").equals("confirmed")?"synced":"pending"));}
        }
        rows.sort((a,b)->Long.compare(a.optLong("atMs"),b.optLong("atMs")));JSONArray merged=new JSONArray();for(JSONObject row:rows)merged.put(row);page.put("entries",merged);
    }
    private JSONArray normalize(JSONArray raw,JSONObject binding,boolean[] incomplete,Map<String,JSONObject> voiceRecords)throws Exception {
        JSONArray result=new JSONArray();Set<String> seen=new HashSet<>(),cards=new HashSet<>();Set<String> expandIds=new HashSet<>();
        for(int i=raw.length()-1;i>=0&&expandIds.size()<2;i--){JSONObject e=raw.optJSONObject(i);if(e!=null&&e.optString("kind").equals("voice-call")&&e.optJSONObject("call")!=null)expandIds.add(e.getJSONObject("call").optString("callId"));}
        for(int i=0;i<raw.length();i++){JSONObject e=raw.optJSONObject(i);if(e!=null&&e.optString("kind").equals("voice-call")&&e.optJSONObject("call")!=null)cards.add(e.getJSONObject("call").optString("callId"));}
        // Details are independent reads. Start both before consuming either, then
        // normalize in transcript order; a failed detail still makes the page partial.
        Map<String,Future<Object>> details=new HashMap<>();ExecutorService reads=null;
        try {
        for(int i=0;i<Math.min(raw.length(),500);i++){
            JSONObject e=raw.optJSONObject(i);if(e==null||e.optString("id").isEmpty()||e.optString("id").length()>512)continue;
            if(e.opt("suppressed")!=null&&e.opt("suppressed")!=JSONObject.NULL||isDeleted(e)||e.opt("fromAgent")!=null&&e.opt("fromAgent")!=JSONObject.NULL||e.opt("toAgent")!=null&&e.opt("toAgent")!=JSONObject.NULL||!e.optString("channel").isEmpty())continue;
            JSONObject summary=e.optJSONObject("call");if(!e.optString("kind").equals("voice-call")||summary==null)continue;
            String call=summary.optString("callId");if(call.isEmpty()||call.length()>512||!expandIds.contains(call)||details.containsKey(call)||voiceRecords.containsKey(call))continue;
            if(reads==null)reads=Executors.newFixedThreadPool(2);
            JSONObject requestBinding=copy(binding);String callId=call;
            details.put(call,reads.submit(()->{
                guard.check(requestBinding,true);
                if(clock.now()>=requestBinding.optLong("deadlineMs"))throw fail("Shared history took too long to load.");
                Object response=transport.request("getVoiceCall",new JSONObject().put("id",requestBinding.getString("agentId")).put("callId",callId),requestBinding);
                guard.check(requestBinding,true);
                return response instanceof JSONObject?copy((JSONObject)response):response;
            }));
        }
        for(int i=0;i<Math.min(raw.length(),500);i++){
            JSONObject e=raw.optJSONObject(i);if(e==null||e.optString("id").isEmpty()||e.optString("id").length()>512)continue;
            if(e.opt("suppressed")!=null&&e.opt("suppressed")!=JSONObject.NULL||isDeleted(e))continue;
            if(e.opt("fromAgent")!=null&&e.opt("fromAgent")!=JSONObject.NULL||e.opt("toAgent")!=null&&e.opt("toAgent")!=JSONObject.NULL)continue;
            if(!e.optString("channel").isEmpty())continue;
            String kind=e.optString("kind"),text="",role="system",source="text",call="";
            // A Bot's request for your OK, a phone call it places, a question from that call, a question with option
            // buttons, or an ask only your phone can answer becomes a card in the chat (Approvals, PhoneCalls,
            // CallQuestions, Widgets), with what an answer or End call needs. A stale question row (its id, no
            // question) is a user form like any other: never shown, as in the official chat.
            JSONObject approval=Approvals.of(e,binding.getString("agentId")),phoneCall=approval==null?PhoneCalls.of(e):null;
            JSONObject question=approval==null&&phoneCall==null?CallQuestions.of(e,binding.getString("agentId")):null;
            JSONObject widget=approval==null&&phoneCall==null&&question==null?Widgets.of(e,binding.getString("agentId")):null;
            JSONObject publish=approval==null&&phoneCall==null&&question==null&&widget==null?Publishing.of(e):null;
            JSONObject phoneTool=approval==null&&phoneCall==null&&question==null&&widget==null?Widgets.phoneTool(e):null;
            if(approval!=null){role="approval";text=approval.getString("line");if(text.isEmpty())text="Approval needed";}
            else if(phoneCall!=null){role="call";text=phoneCall.getString("label").isEmpty()?"Phone call":"Phone call to "+phoneCall.getString("label");}
            else if(question!=null){role="question";text=question.getString("prompt").isEmpty()?CallQuestions.asking(question):question.getString("prompt");}
            else if(widget!=null){role="widget";text=widget.getString("prompt").isEmpty()?"Question":widget.getString("prompt");}
            else if(publish!=null){role="publish";text=Publishing.headline(publish,null);}
            else if(phoneTool!=null){role="phone_tool";text="Wants to use your phone";}
            else if(kind.equals("message")){if(e.opt("suppressed")!=null&&e.opt("suppressed")!=JSONObject.NULL||e.optBoolean("isStreaming"))continue;role=e.optString("role");if(!role.equals("user")&&!role.equals("assistant"))continue;if(role.equals("user")&&!ownUser(e,binding))continue;text=string(e,"content");if(text.isEmpty()){text=attachmentText(e);if(!text.isEmpty())source="attachment";}call=voiceChannel(e.optString("channel"));}
            else if(kind.equals("user-attachment")){if(e.optBoolean("isStreaming")||e.optBoolean("streaming")||!ownUser(e,binding))continue;role="user";source="attachment";text=attachmentText(e);}
            else if(kind.equals("send-message")){
                JSONObject m=e.optJSONObject("message");if(m==null||!m.optString("channel").isEmpty()||e.optBoolean("streaming")||e.optBoolean("isStreaming"))continue;
                String mType=m.optString("type");
                if(mType.equals("text")){role="assistant";text=string(m,"content");if(text.isEmpty()){text=attachmentText(e);if(!text.isEmpty())source="attachment";}call=voiceChannel(m.optString("channel"));}
                else if(mType.equals("attachment")){role="assistant";source="attachment";text=attachmentText(e);call=voiceChannel(m.optString("channel"));}
                else{text=fallbackCardText(e);if(text.isEmpty())continue;role="system";}
            }
            else if(kind.equals("mcp-app")){if(e.optBoolean("streaming")||e.optBoolean("isStreaming"))continue;text="App card · Open on your phone";}
            else if(kind.equals("notice")){text=string(e,"text");if(text.startsWith("A background task was stopped "))continue;}
            else if(kind.equals("voice-call")){
                JSONObject summary=e.optJSONObject("call");if(summary==null)continue;call=summary.optString("callId");if(call.isEmpty()||call.length()>512)continue;source="voice";
                if(expandIds.contains(call)){boolean consumed=false;try{long remaining=binding.optLong("deadlineMs")-clock.now();if(remaining<=0)throw fail("Shared history took too long to load.");
                    Object full=voiceRecords.containsKey(call)?copy(voiceRecords.get(call)):details.get(call).get(remaining,TimeUnit.MILLISECONDS);guard.check(binding,true);
                    if(full instanceof JSONObject){JSONObject record=(JSONObject)full;if(!call.equals(record.optString("callId"))||!binding.getString("agentId").equals(record.optString("agentId")))throw fail("Voice history belongs to another Bot.");JSONArray turns=record.optJSONArray("turns");if(turns!=null){voiceRecords.put(call,copy(record));consumed=true;for(int j=Math.max(0,turns.length()-CallTranscript.MAX_TURNS);j<turns.length();j++){JSONObject turn=turns.optJSONObject(j);if(turn==null)continue;String speaker=turn.optString("speaker"),value=string(turn,"text");if(!speaker.equals("user")&&!speaker.equals("assistant")||value.isEmpty())continue;String id=call+"/"+turn.optString("id");if(seen.add(id))result.put(row(id,e,speaker,value,turn.optLong("atMs"),"voice",call));}continue;}}
                }catch(Exception ignored){if(ignored instanceof InterruptedException)Thread.currentThread().interrupt();guard.check(binding,true);incomplete[0]=true;}if(!consumed)incomplete[0]=true;}
                long seconds=Math.max(0,summary.optLong("durationMs")/1000);text=String.format(Locale.ROOT,"Voice chat · %d:%02d",seconds/60,seconds%60);
            }else continue;
            if(text.isEmpty()||!call.isEmpty()&&source.equals("text")&&cards.contains(call))continue;
            if(!call.isEmpty())source="voice";String id=e.getString("id");if(seen.add(id+"@"+e.optString("seq"))){JSONObject made=row(id,e,role,text,e.optLong("timestampMs"),source,call);if(approval!=null)made.put("approval",approval);if(phoneCall!=null)made.put("call",phoneCall);if(question!=null)made.put("question",question);if(widget!=null)made.put("widget",widget);if(publish!=null)made.put("publish",publish);if(phoneTool!=null)made.put("phoneTool",phoneTool);result.put(made);}
        }
        return result;
        }finally{for(Future<Object> detail:details.values())detail.cancel(true);if(reads!=null)reads.shutdownNow();}
    }
    private static final char[] HEX="0123456789abcdef".toCharArray();
    private static final class AuthorHash {
        final String id,hash;
        AuthorHash(String id,String hash){this.id=id;this.hash=hash;}
    }
    private static volatile AuthorHash LAST_AUTHOR;
    private static boolean ownUser(JSONObject entry,JSONObject binding)throws Exception {
        JSONObject author=entry.optJSONObject("author");
        if(author!=null){
            if(!author.optString("kind").equals("cursor_user"))return false;
            String authorKey=binding.optString("authorKey");if(authorKey.isEmpty())return false;
            String id=author.optString("id");
            AuthorHash cached=LAST_AUTHOR;
            String hashed;
            if(cached!=null&&cached.id.equals(id))hashed=cached.hash;
            else{hashed=digest(id);LAST_AUTHOR=new AuthorHash(id,hashed);}
            return hashed.equals(authorKey);
        }
        return binding.optBoolean("viewerIsOwner",true)&&entry.opt("fromUser")==null&&entry.opt("channelSender")==null;
    }
    private static JSONObject row(String id,JSONObject original,String role,String text,long at,String source,String call)throws Exception {
        String bounded=MessageText.cut(text,MAX_TEXT);
        JSONObject row=new JSONObject().put("id",id).put("role",role).put("text",bounded).put("atMs",Math.max(0,at)).put("source",source);
        Long seq=cursor(original.opt("seq"));if(seq!=null)row.put("seq",seq);if(!call.isEmpty())row.put("callId",call);
        if(("assistant".equals(role)||"user".equals(role))&&!"attachment".equals(source)){
            List<MessageText.Link> links=MessageText.links(bounded);
            if(!links.isEmpty()){
                JSONArray out=new JSONArray();
                for(MessageText.Link link:links)out.put(new JSONObject().put("label",link.label).put("url",link.url).put("host",link.host));
                row.put("links",out);
            }
        }
        return row;
    }
    JSONObject stage(Context context,JSONObject input)throws Exception {
        JSONObject binding=context.binding();validateBinding(binding);guard.check(binding,false);JSONObject record=canonicalRecord(binding,input);String call=record.getString("callId"),digest=digest(record.toString());
        synchronized(LOCK){guard.check(binding,false);JSONObject root=outboxScope(binding);JSONObject out=root.getJSONObject("outbox"),old=out.optJSONObject(call);
            if(old!=null){if(!digest.equals(old.optString("digest")))throw fail("This call already has a different saved transcript.");return status(root,call,old.optString("state").equals("confirmed")?"synced":old.optString("state").equals("uncertain")?"uncertain":"pending",binding);}
            out.put(call,new JSONObject().put("binding",copy(binding)).put("record",record).put("digest",digest).put("state","staged"));writeOutbox(root);return status(root,call,"pending",binding);
        }
    }
    JSONObject record(Context context,JSONObject input)throws Exception {
        JSONObject binding=context.binding();validateBinding(binding);guard.check(binding,false);JSONObject record=canonicalRecord(binding,input);String call=record.getString("callId"),digest=digest(record.toString()),revision,inflightKey=binding.getString("accountKey")+"/"+binding.getString("authGeneration")+"/"+call;boolean reconcile=false;
        synchronized(LOCK){guard.check(binding,false);JSONObject root=outboxScope(binding);revision=root.getString("revision");JSONObject out=root.getJSONObject("outbox"),existing=out.optJSONObject(call);
            if(existing!=null){if(!digest.equals(existing.optString("digest")))throw fail("This call already has a different saved transcript.");String state=existing.optString("state");if(state.equals("confirmed"))return status(root,call,"synced",binding);if(state.equals("attempting")&&INFLIGHT.contains(inflightKey))return status(root,call,"pending",binding);if(!state.equals("staged")){existing.put("state","uncertain");writeOutbox(root);reconcile=true;}}
            else{out.put(call,new JSONObject().put("binding",copy(binding)).put("record",record).put("digest",digest).put("state","staged"));}
            if(!reconcile){out.getJSONObject(call).put("state","attempting");writeOutbox(root);INFLIGHT.add(inflightKey);}
        }
        if(reconcile)return reconcile(binding,revision,call,record);
        String state="uncertain";
        try{guard.check(binding,false);transport.request("recordVoiceCall",new JSONObject().put("record",record),copy(binding));guard.check(binding,false);state="confirmed";}
        catch(Exception ignored){/* Once attempting is durable, every ambiguous failure remains uncertain. */}
        finally{synchronized(LOCK){INFLIGHT.remove(inflightKey);}}
        synchronized(LOCK){JSONObject root=activeOutbox(binding,revision);root.getJSONObject("outbox").getJSONObject(call).put("state",state);writeOutbox(root);return status(root,call,state.equals("confirmed")?"synced":"uncertain",binding);}
    }
    private JSONObject reconcile(JSONObject binding,String revision,String call,JSONObject expected)throws Exception {
        boolean confirmed=false;try{guard.check(binding,false);Object remote=transport.request("getVoiceCall",new JSONObject().put("id",binding.getString("agentId")).put("callId",call),copy(binding));guard.check(binding,false);confirmed=remote instanceof JSONObject&&containsFinalTurns(expected,(JSONObject)remote);}catch(Exception ignored){guard.check(binding,false);}
        synchronized(LOCK){JSONObject root=activeOutbox(binding,revision);root.getJSONObject("outbox").getJSONObject(call).put("state",confirmed?"confirmed":"uncertain");writeOutbox(root);return status(root,call,confirmed?"synced":"uncertain",binding);}
    }
    private static boolean containsFinalTurns(JSONObject expected,JSONObject remote)throws Exception {
        if(!expected.getString("callId").equals(remote.optString("callId"))||!expected.getString("agentId").equals(remote.optString("agentId")))return false;
        JSONArray turns=remote.optJSONArray("turns");if(turns==null)return false;Map<String,JSONObject> found=new HashMap<>();for(int i=0;i<turns.length();i++){JSONObject t=turns.optJSONObject(i);if(t!=null)found.put(t.optString("id"),t);}
        JSONArray wanted=expected.getJSONArray("turns");for(int i=0;i<wanted.length();i++){JSONObject t=wanted.getJSONObject(i),other=found.get(t.getString("id"));if(other==null||!t.getString("text").equals(other.optString("text"))||!t.getString("speaker").equals(other.optString("speaker"))||t.getLong("atMs")!=other.optLong("atMs",-1))return false;}return true;
    }
    private static JSONObject canonicalRecord(JSONObject binding,JSONObject input)throws Exception {
        String call=required(input,"callId",512);if(!binding.getString("agentId").equals(required(input,"agentId",512)))throw fail("Call belongs to another Bot.");
        String ending=required(input,"ending",32);if(!Arrays.asList("hung-up","disconnected","failed").contains(ending))throw fail("Unsupported call ending.");
        long started=number(input,"startedAtMs"),ended=number(input,"endedAtMs"),duration=number(input,"durationMs");if(ended<started||duration>ended-started+1000)throw fail("Unsupported call timing.");
        JSONArray raw=input.optJSONArray("turns");if(raw==null||raw.length()>NativeVoiceSession.MAX_TURNS)throw fail("Call transcript is too large.");LinkedHashMap<String,JSONObject> unique=new LinkedHashMap<>();
        for(int i=0;i<raw.length();i++){JSONObject t=raw.getJSONObject(i);String id=required(t,"id",512),speaker=required(t,"speaker",16),text=required(t,"text",MAX_TEXT);if(!speaker.equals("user")&&!speaker.equals("assistant"))throw fail("Unsupported call speaker.");unique.put(id,new JSONObject().put("id",id).put("speaker",speaker).put("text",text).put("atMs",number(t,"atMs")));}
        JSONArray turns=new JSONArray();for(JSONObject t:unique.values())turns.put(t);
        JSONObject record=new JSONObject().put("callId",call).put("agentId",binding.getString("agentId")).put("model","").put("startedAtMs",started).put("endedAtMs",ended).put("durationMs",duration).put("ending",ending).put("turns",turns).put("nudges",new JSONArray()).put("harnessMayCollect",false);
        if(input.opt("realtimeConversationId") instanceof String)record.put("realtimeConversationId",required(input,"realtimeConversationId",1024));
        if(record.toString().getBytes(StandardCharsets.UTF_8).length>MAX_CALL)throw fail("Call transcript is too large to save safely.");return record;
    }
    void clear()throws Exception{synchronized(LOCK){if(outboxStore!=null)outboxStore.write(new JSONObject().put("revision",UUID.randomUUID().toString()));store.write(new JSONObject().put("revision",UUID.randomUUID().toString()));}}
    private JSONObject scope(JSONObject binding)throws Exception {JSONObject root=store.read();if(!same(root.optJSONObject("binding"),binding)){root=new JSONObject().put("schema",1).put("revision",UUID.randomUUID().toString()).put("binding",copy(binding)).put("pages",new JSONObject()).put("outbox",new JSONObject());write(root);}return root;}
    private JSONObject active(JSONObject binding,String revision)throws Exception{JSONObject root=store.read();if(!same(root.optJSONObject("binding"),binding)||!revision.equals(root.optString("revision")))throw fail("Grok account changed. Nothing else was synced.");return root;}
    private JSONObject outboxScope(JSONObject binding)throws Exception {
        if(outboxStore==null)return scope(binding);
        JSONObject root=outboxStore.read();
        if(!same(root.optJSONObject("binding"),binding)){
            // One-time crash-safe migration of any legacy outbox entries from the pages vault into the outbox vault.
            JSONObject migratedOutbox=new JSONObject();long counter=0;
            JSONObject pagesRoot=store.read();boolean hasLegacy=false;
            if(same(pagesRoot.optJSONObject("binding"),binding)){
                JSONObject legacy=pagesRoot.optJSONObject("outbox");
                if(legacy!=null&&legacy.length()>0){migratedOutbox=copy(legacy);counter=pagesRoot.optLong("recoveryCounter");hasLegacy=true;}
            }
            root=new JSONObject().put("schema",1).put("revision",UUID.randomUUID().toString()).put("binding",copy(binding)).put("outbox",migratedOutbox);
            if(counter>0)root.put("recoveryCounter",counter);
            writeOutbox(root);
            if(hasLegacy){pagesRoot.put("outbox",new JSONObject());write(pagesRoot);}
        }
        return root;
    }
    private JSONObject activeOutbox(JSONObject binding,String revision)throws Exception {
        if(outboxStore==null)return active(binding,revision);
        JSONObject root=outboxStore.read();
        if(!same(root.optJSONObject("binding"),binding)||!revision.equals(root.optString("revision")))throw fail("Grok account changed. Nothing else was synced.");
        return root;
    }
    private JSONObject outboxReadForRecovery(JSONObject binding)throws Exception {
        if(outboxStore==null)return store.read();
        JSONObject root=outboxStore.read();
        if(same(root.optJSONObject("binding"),binding))return root;
        // Check for legacy unmigrated outbox before giving up on recovery.
        JSONObject pagesRoot=store.read();
        if(same(pagesRoot.optJSONObject("binding"),binding)&&pagesRoot.optJSONObject("outbox")!=null&&pagesRoot.optJSONObject("outbox").length()>0)return outboxScope(binding);
        return root;
    }
    private JSONObject outboxView(JSONObject pagesRoot,JSONObject binding)throws Exception {
        if(outboxStore==null)return pagesRoot;
        JSONObject outRoot=outboxStore.read();
        if(same(outRoot.optJSONObject("binding"),binding))return outRoot;
        return pagesRoot.optJSONObject("outbox")!=null&&pagesRoot.optJSONObject("outbox").length()>0?pagesRoot:null;
    }
    private static boolean same(JSONObject a,JSONObject b){return a!=null&&a.optString("accountKey").equals(b.optString("accountKey"))&&a.optString("authGeneration").equals(b.optString("authGeneration"));}
    private static String pageKey(JSONObject b,Long before,int limit){return b.optString("agentId")+"\n"+b.optString("sessionId")+"\n"+(before==null?"tail":before)+"/"+limit;}
    private static JSONObject cached(JSONObject root,JSONObject binding,Long before,int limit)throws Exception{return root.getJSONObject("pages").optJSONObject(pageKey(binding,before,limit));}
    /** Newest saved tail page of this conversation, whatever page size fetched it. */
    private static JSONObject newest(JSONObject root,JSONObject binding)throws Exception{
        JSONObject pages=root.getJSONObject("pages"),best=null;String prefix=binding.optString("agentId")+"\n"+binding.optString("sessionId")+"\ntail/";Iterator<String> keys=pages.keys();
        while(keys.hasNext()){String key=keys.next();JSONObject page=pages.optJSONObject(key);if(page!=null&&key.startsWith(prefix)&&(best==null||page.optLong("fetchedAtMs")>best.optLong("fetchedAtMs")))best=page;}
        return best;
    }
    /** Saved newest page for immediate display; never contacts Grok. Null when nothing is saved. */
    JSONObject savedTail(JSONObject binding)throws Exception{
        validateBinding(binding);guard.check(binding,true);
        synchronized(LOCK){JSONObject root=store.read();if(!same(root.optJSONObject("binding"),binding)||root.optJSONObject("pages")==null)return null;
            JSONObject page=newest(root,binding);if(page==null)return null;
            JSONObject outRoot=outboxView(root,binding);
            JSONObject view=copy(page).put("stale",true).put("syncStatus","saved").put("pendingCount",pending(outRoot,binding));mergeLocal(view,binding,outRoot);return view;}
    }
    private static void trimPages(JSONObject pages){while(pages.length()>6){Iterator<String> keys=pages.keys();String oldest=null;long time=Long.MAX_VALUE;while(keys.hasNext()){String key=keys.next();JSONObject page=pages.optJSONObject(key);if(page!=null&&page.optLong("fetchedAtMs")<time){oldest=key;time=page.optLong("fetchedAtMs");}}if(oldest==null)break;pages.remove(oldest);}}
    private static void pruneConfirmed(JSONObject root)throws Exception {
        JSONObject out=root.optJSONObject("outbox");if(out==null)return;
        while(true){int count=0;String oldest=null;long earliest=Long.MAX_VALUE;Iterator<String> keys=out.keys();while(keys.hasNext()){String key=keys.next();JSONObject item=out.getJSONObject(key);if(!item.optString("state").equals("confirmed"))continue;count++;long ended=item.getJSONObject("record").optLong("endedAtMs");if(ended<earliest){earliest=ended;oldest=key;}}if(count<=8||oldest==null)return;out.remove(oldest);}
    }
    private void write(JSONObject root)throws Exception {
        pruneConfirmed(root);
        byte[] encoded=root.toString().getBytes(StandardCharsets.UTF_8);
        while(encoded.length>MAX_STORE&&root.optJSONObject("pages")!=null&&root.getJSONObject("pages").length()>0){
            Iterator<String> keys=root.getJSONObject("pages").keys();root.getJSONObject("pages").remove(keys.next());
            encoded=root.toString().getBytes(StandardCharsets.UTF_8);
        }
        if(encoded.length>MAX_STORE)throw fail("Watch history storage is full. Existing unsynced calls were kept.");
        store.write(root);
    }
    private void writeOutbox(JSONObject root)throws Exception {
        if(outboxStore==null){write(root);return;}
        pruneConfirmed(root);
        if(root.toString().getBytes(StandardCharsets.UTF_8).length>MAX_STORE)throw fail("Watch history storage is full. Existing unsynced calls were kept.");
        outboxStore.write(root);
    }
    private static int pending(JSONObject root,JSONObject binding){JSONObject out=root==null?null:root.optJSONObject("outbox");if(out==null)return 0;int count=0;Iterator<String> keys=out.keys();while(keys.hasNext()){JSONObject e=out.optJSONObject(keys.next());if(e!=null&&!e.optString("state").equals("confirmed")){JSONObject owner=e.optJSONObject("binding");if(owner!=null&&same(owner,binding)&&owner.optString("agentId").equals(binding.optString("agentId"))&&owner.optString("sessionId").equals(binding.optString("sessionId")))count++;}}return count;}
    private static JSONObject status(JSONObject root,String call,String state,JSONObject binding)throws Exception{return new JSONObject().put("callId",call).put("syncStatus",state).put("pendingCount",pending(root,binding));}
    private static void validateBinding(JSONObject b)throws Exception {required(b,"accountKey",128);required(b,"authGeneration",128);required(b,"agentId",512);Object session=b.opt("sessionId");if(session!=null&&(!(session instanceof String)||((String)session).length()>512||((String)session).contains("\n")))throw fail("Unsupported conversation binding.");}
    private static String required(JSONObject o,String key,int max)throws Exception {String value=string(o,key);if(value.trim().isEmpty()||value.length()>max||value.indexOf('\n')>=0&&(!key.equals("text")))throw fail("Unsupported history value.");return value;}
    private static final Set<String> SETTLED_STATES=new HashSet<>(Arrays.asList(
        "approved","always","denied","expired","submitted","dismissed","cancelled","canceled",
        "completed","connected","done","sent","discarded","rejected","closed","resolved",
        "accepted","declined","skipped","failed","withdrawn","allowed"));
    private static final String[] CARD_PAYLOAD_KEYS={"draft","approval","ask","permission","request","challenge","secretRequest","credentialRequest","formRequest","trigger","event"};
    private static boolean isDeleted(JSONObject e){
        return e.optBoolean("deleted")||e.optBoolean("isDeleted")
            ||(e.opt("deletedAt")!=null&&e.opt("deletedAt")!=JSONObject.NULL)
            ||(e.opt("deletedAtMs")!=null&&e.opt("deletedAtMs")!=JSONObject.NULL);
    }
    private static boolean isSettled(String value){return !value.isEmpty()&&SETTLED_STATES.contains(value.toLowerCase(Locale.ROOT));}
    private static boolean isSecureUserForm(JSONObject formRequest){
        JSONArray fields=formRequest==null?null:formRequest.optJSONArray("fields");
        if(fields==null)return false;
        for(int i=0;i<Math.min(fields.length(),64);i++){
            JSONObject f=fields.optJSONObject(i);if(f==null)continue;
            if(f.optBoolean("secret"))return true;
            String t=string(f,"type");
            if("password".equals(t)||"otp".equals(t))return true;
        }
        return false;
    }
    private static boolean cardSettled(JSONObject entry,JSONObject m){
        if(!string(entry,"formResolution").isEmpty())return true;
        if(entry.opt("respondedValue") instanceof String||entry.optBoolean("widgetDismissed"))return true;
        for(String k:new String[]{"draftSendState","status","state","resolution"})if(isSettled(string(entry,k)))return true;
        for(String k:new String[]{"status","state","resolution","sendState"})if(isSettled(string(m,k)))return true;
        for(String child:CARD_PAYLOAD_KEYS){
            JSONObject obj=m.optJSONObject(child);if(obj==null)continue;
            for(String k:new String[]{"status","state","resolution","sendState"})if(isSettled(string(obj,k)))return true;
        }
        return false;
    }
    private static boolean cardPending(JSONObject m){
        if("pending".equals(string(m,"status"))||"pending".equals(string(m,"state")))return true;
        for(String child:CARD_PAYLOAD_KEYS){
            JSONObject obj=m.optJSONObject(child);if(obj==null)continue;
            if("pending".equals(string(obj,"status"))||"pending".equals(string(obj,"state")))return true;
        }
        return false;
    }
    /**
     * Plain fallback line for a send-message card the watch doesn't draw natively: "{Kind} · Answer on your phone"
     * when waiting for the user, "{Kind} · Open on your phone" otherwise, or "" when the official chat hides it or it
     * is already answered/settled. Never exposes contents of secure forms or requests.
     */
    static String fallbackCardText(JSONObject entry){
        if(entry==null||!"send-message".equals(string(entry,"kind")))return "";
        if(entry.optBoolean("streaming")||entry.optBoolean("isStreaming")||isDeleted(entry))return "";
        JSONObject m=entry.optJSONObject("message");
        if(m==null||!string(m,"channel").isEmpty())return "";
        String type=string(m,"type");
        if(type.isEmpty()||!type.matches("[a-z0-9_-]{1,64}"))return "";
        if(type.equals("text")||type.equals("attachment")||type.equals("auto-review-approval")||type.equals("phone-call")
            ||type.equals("spend-initiation")||type.equals("error"))return "";
        // Official chat drops stale phone-call-question user-form rows that lack phoneCallQuestion (kw / isDroppedRow).
        if(type.equals("user-form")&&m.optJSONObject("phoneCallQuestion")==null&&string(entry,"id").startsWith(CallQuestions.PREFIX))return "";
        if(cardSettled(entry,m))return "";
        if(type.equals("local-tool-permission")){
            JSONObject ask=m.optJSONObject("ask");
            if(ask==null||!"pending".equals(string(ask,"status")))return "";
        }
        if(type.equals("connector-grant")){
            JSONObject ask=m.optJSONObject("ask");
            if(ask!=null&&!string(ask,"status").isEmpty()&&!"pending".equals(string(ask,"status")))return "";
        }
        String label="";boolean waiting=false;
        switch(type){
            case "email-draft":label="Email draft";waiting=true;break;
            case "slack-draft":label="Slack draft";waiting=true;break;
            case "imessage-draft":label="iMessage draft";waiting=true;break;
            case "android-sms-draft":label="SMS draft";waiting=true;break;
            case "meeting-chat-draft":label="Message draft";waiting=true;break;
            case "secret-request":case "app-secrets-request":label="Secure form";waiting=true;break;
            case "credential-request":label="Credential request";waiting=true;break;
            case "user-form":label=isSecureUserForm(m.optJSONObject("formRequest"))?"Secure form":"Form";waiting=true;break;
            case "permission-request":case "local-tool-permission":case "mobile-tool-permission":label="Permission request";waiting=true;break;
            case "connector":
                if("connected".equals(string(m,"variant"))){label="Connected app";waiting=false;}
                else{label="Connector request";waiting=true;}
                break;
            case "connector-grant":case "connectors":case "listener-connect":case "scm-connect":case "onepassword-connect":case "slack-connect":
                label="Connector request";waiting=true;break;
            case "meeting-join-consent":label="Meeting request";waiting=true;break;
            case "cookie-origin-approval":label="Login approval";waiting=true;break;
            case "virtual-card-approval":case "wallet-approval":case "x-money-challenge":label="Payment approval";waiting=true;break;
            case "publish-approval":label="Publish approval";waiting=true;break;
            case "automation-purchase":label="Purchase approval";waiting=true;break;
            case "automation-suggestion":label="Routine suggestion";waiting=true;break;
            case "task-suggestion":label="Task suggestion";waiting=true;break;
            case "appearance-picker":label="Bot look";waiting=true;break;
            case "notifications-enable":label="Notifications";waiting=true;break;
            case "email-offer":label="Email setup";waiting=true;break;
            case "messaging-setup":label="Phone setup";waiting=true;break;
            case "team-access":label="Team access";waiting=true;break;
            case "widget":label="Question";waiting=true;break;
            case "calendar-event":label="Calendar event";waiting=false;break;
            case "visualization":label="Chart";waiting=false;break;
            case "cursor-agent":label="Coding task";waiting=false;break;
            case "connected-bot":label="Connected Bot";waiting=false;break;
            case "bot-resources":label="Bot details";waiting=false;break;
            case "bot-template-share":label="Shared Bot";waiting=false;break;
            case "status-pill":label="Status";waiting=false;break;
            default:waiting=cardPending(m);break;
        }
        String action=waiting?"Answer on your phone":"Open on your phone";
        return label.isEmpty()?action:label+" · "+action;
    }
    private static final Set<String> IMAGE_EXTS=new HashSet<>(Arrays.asList(
        ".avif",".bmp",".gif",".heic",".heif",".hif",".ico",".jpeg",".jpg",".png",".svg",".webp"));
    private static boolean hasImageExt(String pathOrName){
        if(pathOrName==null||pathOrName.isEmpty())return false;
        String clean=stripQueryFragment(pathOrName).toLowerCase(Locale.ROOT);
        int dot=clean.lastIndexOf('.');
        return dot>=0&&IMAGE_EXTS.contains(clean.substring(dot));
    }
    private static String stripQueryFragment(String raw){
        int cut=raw.length();
        int q=raw.indexOf('?'),h=raw.indexOf('#');
        if(q>=0&&q<cut)cut=q;if(h>=0&&h<cut)cut=h;
        return raw.substring(0,cut);
    }
    private static String baseName(String raw){
        if(raw==null||raw.isEmpty())return "";
        if(raw.regionMatches(true,0,"data:",0,5))return "";
        String clean=stripQueryFragment(raw);
        // Strip scheme://host so a bare domain URL isn't mistaken for a filename.
        int scheme=clean.indexOf("://");
        if(scheme>=0){int slash=clean.indexOf('/',scheme+3);if(slash<0)return "";clean=clean.substring(slash+1);}
        int slash=Math.max(clean.lastIndexOf('/'),clean.lastIndexOf('\\'));
        String tail=slash>=0?clean.substring(slash+1):clean;
        try{tail=java.net.URLDecoder.decode(tail,"UTF-8");}catch(Exception ignored){}
        tail=BotEvents.prose(tail);
        if(tail.equals(".")||tail.equals(".."))return "";
        return tail.length()>120?tail.substring(0,120):tail;
    }
    private static String describeAttachment(String name,String pathOrUrl,String mime,boolean hasDimensions){
        String safeName=baseName(name);
        if(safeName.isEmpty())safeName=baseName(pathOrUrl);
        boolean isImage=(mime!=null&&mime.toLowerCase(Locale.ROOT).startsWith("image/"))
            ||(pathOrUrl!=null&&pathOrUrl.regionMatches(true,0,"data:image/",0,11))
            ||hasImageExt(safeName)||hasImageExt(pathOrUrl)
            ||(hasDimensions&&safeName.indexOf('.')<0);
        if(isImage)return "Photo";
        return safeName.isEmpty()?"File":"File: "+safeName;
    }
    /**
     * Plain display row for a photo or file entry (user-attachment, send-message type attachment, or attachment-only
     * message): "Photo", "File: name.pdf", or "File". Never exposes workspace paths, query params, or credentials.
     */
    static String attachmentText(JSONObject entry){
        if(entry==null||isDeleted(entry))return "";
        String kind=string(entry,"kind");
        if("user-attachment".equals(kind)){
            String name=firstNonEmpty(entry,"file_name","fileName","name");
            String path=firstNonEmpty(entry,"file_path","filePath","url");
            String mime=firstNonEmpty(entry,"mimeType","mime_type","contentType");
            boolean dims=entry.optLong("width",0)>0&&entry.optLong("height",0)>0;
            if(name.isEmpty()&&path.isEmpty()&&mime.isEmpty()&&!dims)return "";
            return describeAttachment(name,path,mime,dims);
        }
        if("send-message".equals(kind)){
            JSONObject m=entry.optJSONObject("message");if(m==null)return "";
            String type=string(m,"type");
            if("attachment".equals(type)){
                String name=firstNonEmpty(m,"file_name","fileName","name");
                String url=firstNonEmpty(m,"url","file_path","filePath");
                String mime=firstNonEmpty(m,"mimeType","mime_type","contentType");
                boolean dims=m.optLong("width",0)>0&&m.optLong("height",0)>0;
                if(name.isEmpty()&&url.isEmpty()&&mime.isEmpty()&&!dims)return "";
                return describeAttachment(name,url,mime,dims);
            }
            if("text".equals(type))return mediaArrayText(m.optJSONArray("images"),m.optJSONArray("attachments"));
        }
        if("message".equals(kind))return mediaArrayText(entry.optJSONArray("images"),entry.optJSONArray("attachments"));
        return "";
    }
    private static String mediaArrayText(JSONArray images,JSONArray attachments){
        if(images!=null&&images.length()>0)return "Photo";
        if(attachments!=null&&attachments.length()>0){
            JSONObject first=attachments.optJSONObject(0);
            if(first==null)return "File";
            String name=firstNonEmpty(first,"file_name","fileName","name");
            String path=firstNonEmpty(first,"url","file_path","filePath");
            String mime=firstNonEmpty(first,"mimeType","mime_type","contentType");
            return describeAttachment(name,path,mime,first.optLong("width",0)>0&&first.optLong("height",0)>0);
        }
        return "";
    }
    private static String firstNonEmpty(JSONObject o,String... keys){
        for(String k:keys){String v=string(o,k).trim();if(!v.isEmpty())return v;}
        return "";
    }
    private static String string(JSONObject o,String key){return o.opt(key) instanceof String?o.optString(key):"";}
    private static long number(JSONObject o,String key)throws Exception{Long value=cursor(o.opt(key));if(value==null)throw fail("Unsupported history timestamp.");return value;}
    private static Long cursor(Object value)throws Exception{if(value==null||value==JSONObject.NULL)return null;if(!(value instanceof Number))throw fail("Unsupported history cursor.");double n=((Number)value).doubleValue();if(!Double.isFinite(n)||n<0||n>9_007_199_254_740_991L||Math.floor(n)!=n)throw fail("Unsupported history cursor.");return ((Number)value).longValue();}
    private static String voiceChannel(String channel){return channel.startsWith("voice:")?channel.substring(6):"";}
    private static JSONObject copy(JSONObject value)throws Exception{return SameJson.copy(value);}
    private static String digest(String text)throws Exception{
        byte[] bytes=MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        char[] out=new char[bytes.length*2];
        for(int i=0;i<bytes.length;i++){int b=bytes[i]&255;out[i*2]=HEX[b>>>4];out[i*2+1]=HEX[b&15];}
        return new String(out);
    }
    private static GrokCore.Failure fail(String safe){return new GrokCore.Failure(safe,true);}
}
