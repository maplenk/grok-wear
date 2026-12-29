package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;
import java.net.URI;
import java.util.Iterator;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/** Watch-owned messaging state. No account discovery, retries of sends, or approvals. */
final class GrokCore {
    /** read() gives the caller its own copy, never an object another read shares. */
    interface Store {
        JSONObject read() throws Exception;
        void write(JSONObject value) throws Exception;
        default <T> T readProjection(String projectionKey,VaultSnapshotCache.Projector<T> projector) throws Exception {return projector.project(read());}
    }
    interface Transport { JSONObject post(JSONObject config, String method, JSONObject body) throws Exception; }
    interface ConfigProvider {
        JSONObject current(JSONObject root) throws Exception;
        /** The gateway no longer accepts this config; the next current() fetches a fresh one. */
        default void stale(JSONObject config) throws Exception {}
    }
    static final class Failure extends Exception {
        final boolean rejected;
        /** Connect error code from the service (for example "resource_exhausted"), or "". */
        final String code;
        /** HTTP status of a refused gateway request, or 0. */
        final int status;
        Failure(String safeMessage, boolean rejected) { this(safeMessage, rejected, ""); }
        Failure(String safeMessage, boolean rejected, String code) { this(safeMessage, rejected, code, 0); }
        /** Where the phone can fix it (an https paywall or onboarding page, shown as a QR code), or "". */
        final String link;
        /** The backend's safe refusal details when it refused this request, or null. */
        ServiceRefusal refusal;
        Failure(String safeMessage, boolean rejected, String code, int status) { this(safeMessage, rejected, code, status, ""); }
        Failure(String safeMessage, boolean rejected, String code, int status, String link) { super(safeMessage); this.rejected = rejected; this.code = code; this.status = status; this.link = link == null ? "" : link; }
    }
    /**
     * Like the official Android client: a gateway answering 401, 404 or 417 has moved on from this
     * config (for example after the host restarted). It refused before acting, so one retry with a
     * fresh config is safe, even for a send.
     */
    static boolean staleGateway(Exception e) { return e instanceof Failure && (((Failure)e).status == 401 || ((Failure)e).status == 404 || ((Failure)e).status == 417); }
    // Activities and the voice service own separate core instances over the same vault.
    // Serialize their local roster/account transactions, never renewal or transport calls.
    private static final Object ACCOUNT_STATE_LOCK=new Object();
    /** Messages on their way right now, by any core: "submitting" without this was cut off by the app's end. */
    private static final java.util.Set<String> ON_ITS_WAY=java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Still the sign-in and connection that root was read for. */
    private static boolean sameLink(JSONObject now,JSONObject root){if(!now.has("config"))return false;for(String key:new String[]{"profile","auth_account","auth_generation"})if(!now.optString(key).equals(root.optString(key)))return false;return true;}
    /**
     * Saves what became of one message after asking Grok, which can take a while: into the state as it is now, since
     * another core may have saved a message, a Bot or a new sign-in meanwhile. Returns the message as it is kept: one
     * that was settled meanwhile stays so, and of one tried again since, only that it was sent still counts. Nothing
     * is saved for another sign-in.
     */
    private JSONObject record(JSONObject root,JSONObject job)throws Exception {
        synchronized(ACCOUNT_STATE_LOCK){JSONObject now=store.read();if(!sameLink(now,root))return copy(job);
            JSONArray jobs=now.getJSONArray("jobs");
            for(int i=0;i<jobs.length();i++){JSONObject kept=jobs.getJSONObject(i);if(!job.getString("id").equals(kept.optString("id")))continue;
                boolean sent=job.getString("state").equals("sent");
                if(kept.optString("state").equals("sent")||!sent&&(kept.optInt("attempts")!=job.optInt("attempts")||!pending(kept.optString("state"))&&pending(job.getString("state"))))return copy(kept);
                if(sent)job.put("attempts",Math.max(kept.optInt("attempts"),job.optInt("attempts")));
                jobs.put(i,copy(job));store.write(now);break;}
            return copy(job);}
    }
    /** Latest in-process roster fetch timestamps per link binding so unchanged refreshes can skip rewriting the 1 MB vault. */
    private static final java.util.concurrent.ConcurrentHashMap<String,Long> ROSTER_FETCHED_AT=new java.util.concurrent.ConcurrentHashMap<>();
    private static String bindingKey(JSONObject root){return root.optString("profile")+"\n"+root.optString("auth_account")+"\n"+root.optString("auth_generation");}
    private static long effectiveFetchedAt(JSONObject root,long stored){
        Long recent=ROSTER_FETCHED_AT.get(bindingKey(root));
        return recent==null?Math.max(0,stored):Math.max(Math.max(0,stored),recent);
    }
    final Store store;
    /**
     * The saved Bot list, apart from the account state: it carries every Bot's photo (up to RosterStream.PHOTOS), so
     * in one document a draft, a badge or a send would read and write all of them. Valid only for the link it was
     * saved under (BINDING).
     */
    final Store roster;
    /** Optional photo-free encrypted summary ({present, bots:[{id,name}], preferences}) for Tile & Complication cold reads. */
    final Store summary;
    final Transport transport;
    final ConfigProvider configs;
    GrokCore(Store store, Store roster, Transport transport) { this(store, roster, null, transport, root -> root.getJSONObject("config")); }
    GrokCore(Store store, Store roster, Transport transport, ConfigProvider configs) { this(store, roster, null, transport, configs); }
    GrokCore(Store store, Store roster, Store summary, Transport transport, ConfigProvider configs) {
        this.store = store; this.roster = roster; this.summary = summary; this.transport = transport; this.configs = configs;
    }
    /** What the Bot list keeps; versions before the split kept these in the account state. */
    private static final String[] ROSTER_KEYS={"candidates","roster_fetched_at_ms","bot_preferences","preferences_fetched_at_ms"};
    /** A saved Bot list counts only for the link, account and sign-in it was saved under. */
    private static final String[] BINDING={"profile","auth_account","auth_generation"};
    /**
     * The Bot list saved for this account state, or an empty one bound to it. A list an older version kept in the
     * account state moves here first: written here before it leaves there, so a crash between repeats the move.
     * Callers hold ACCOUNT_STATE_LOCK.
     */
    private JSONObject rosterOf(JSONObject root) throws Exception {
        boolean old=false;for(String key:ROSTER_KEYS)old|=root.has(key);
        if(old){JSONObject moved=bound(new JSONObject(),root);
            for(String key:ROSTER_KEYS)if(root.has(key)){moved.put(key,root.get(key));root.remove(key);}
            roster.write(moved);store.write(root);return moved;}
        JSONObject saved=roster.read();
        for(String key:BINDING)if(!root.optString(key).equals(saved.optString(key)))return bound(new JSONObject(),root);
        return saved;
    }
    private void saveRoster(JSONObject root,JSONObject saved) throws Exception {roster.write(bound(saved,root));syncSummary(root,saved);}
    /** Updates the tiny photo-free summary vault (Tile & Complication) only when Bot ids/names or preferences changed. */
    private void syncSummary(JSONObject root,JSONObject saved) throws Exception {
        if(summary==null)return;
        JSONArray candidates=saved.optJSONArray("candidates");
        JSONArray compact=new JSONArray();
        if(candidates!=null)for(int i=0;i<candidates.length();i++){
            JSONObject b=candidates.optJSONObject(i);if(b==null)continue;
            JSONObject entry=new JSONObject().put("id",b.optString("id")).put("name",b.optString("name"));
            if(b.optBoolean("hiddenFromSidebar"))entry.put("hiddenFromSidebar",true);
            // For the "Needs you" complication: who waits (NeedsFace.waits), and each Bot's look.
            if(NeedsFace.waits(b)){entry.put("awaiting",true);if(b.has("lastActivityAt"))entry.put("lastActivityAt",b.opt("lastActivityAt"));}
            for(String key:new String[]{"avatarShape","avatarColor"})if(b.has(key))entry.put(key,b.opt(key));
            // No photos here: only that one exists and which, so the complication fetches the one face it draws.
            if(b.has("avatarDataUrl"))entry.put("photo",b.optString("avatarDataUrl").hashCode());
            compact.put(entry);
        }
        JSONObject prefs=saved.optJSONObject("bot_preferences");
        JSONObject compactPrefs=new JSONObject();
        if(prefs!=null){
            if(prefs.has("mainAgentId"))compactPrefs.put("mainAgentId",prefs.optString("mainAgentId"));
            if(prefs.optJSONArray("pinnedAgentIds")!=null)compactPrefs.put("pinnedAgentIds",SameJson.copy(prefs.getJSONArray("pinnedAgentIds")));
        }
        JSONObject next=bound(new JSONObject().put("v",SUMMARY_VERSION).put("present",candidates!=null).put("bots",compact).put("preferences",compactPrefs),root);
        try{if(SameJson.same(summary.read(),next))return;}catch(Exception unreadable){}
        summary.write(next);
        Runnable changed=summaryChanged;if(changed!=null)changed.run();
    }
    /** Summaries from before a field was added are rebuilt from the roster. */
    private static final int SUMMARY_VERSION=2;
    /** Told after the summary was rewritten; must only post work elsewhere, as locks are held. */
    Runnable summaryChanged;
    /** Lightweight photo-free roster summary for Tile/Complication cold reads; falls back to cachedRoster before first sync. */
    synchronized JSONObject rosterSummary(String account,String generation) throws Exception {
        synchronized(ACCOUNT_STATE_LOCK){
            JSONObject root=rosterRoot(account,generation);
            if(summary!=null){
                try{
                    JSONObject saved=summary.read();
                    boolean matches=saved.has("present")&&saved.optInt("v")==SUMMARY_VERSION;
                    if(matches)for(String key:BINDING)if(!root.optString(key).equals(saved.optString(key))){matches=false;break;}
                    if(matches)return new JSONObject().put("present",saved.optBoolean("present"))
                        .put("bots",saved.optJSONArray("bots")==null?new JSONArray():SameJson.copy(saved.getJSONArray("bots")))
                        .put("preferences",saved.optJSONObject("preferences")==null?new JSONObject():copy(saved.getJSONObject("preferences")));
                }catch(Exception fallback){}
                try{syncSummary(root,rosterOf(root));}catch(Exception stillReadable){}
            }
            return cachedRoster(account,generation);
        }
    }
    private static JSONObject bound(JSONObject saved,JSONObject root) throws Exception {
        for(String key:BINDING){if(root.has(key))saved.put(key,root.getString(key));else saved.remove(key);}
        return saved;
    }
    /**
     * Photo-free in-memory index of the saved roster, cached inside VaultSnapshotCache under the exact
     * verified file version. Live updates, harness lookups, and reply-alert activity checks read this in O(1)
     * without parsing or copying up to 1 MB of Base64 Bot photos.
     */
    static final class RosterIndex {
        static final RosterIndex EMPTY=new RosterIndex("","","",false,false,0,java.util.Collections.emptyMap());
        final String profile,authAccount,authGeneration;
        final boolean present,hasServerBots;
        final long fetchedAtMs;
        final java.util.Map<String,JSONObject> byId;
        private RosterIndex(String profile,String authAccount,String authGeneration,boolean present,boolean hasServerBots,long fetchedAtMs,java.util.Map<String,JSONObject> byId){
            this.profile=profile;this.authAccount=authAccount;this.authGeneration=authGeneration;
            this.present=present;this.hasServerBots=hasServerBots;this.fetchedAtMs=fetchedAtMs;this.byId=byId;
        }
        boolean matches(JSONObject root){
            return root.optString("profile").equals(profile)&&root.optString("auth_account").equals(authAccount)&&root.optString("auth_generation").equals(authGeneration);
        }
        static RosterIndex from(JSONObject saved)throws Exception {
            if(saved==null)return EMPTY;
            String profile=saved.optString("profile"),account=saved.optString("auth_account"),generation=saved.optString("auth_generation");
            JSONArray bots=saved.optJSONArray("candidates");
            if(bots==null)return new RosterIndex(profile,account,generation,false,false,Math.max(0,saved.optLong("roster_fetched_at_ms")),java.util.Collections.emptyMap());
            java.util.Map<String,JSONObject> map=new java.util.HashMap<>(Math.max(4,bots.length()*2));
            boolean server=false;
            for(int i=0;i<bots.length();i++){
                JSONObject row=bots.optJSONObject(i);if(row==null)continue;
                String id=row.optString("id");if(id.isEmpty())continue;
                if(SERVER_HARNESS.equals(row.optString("harness")))server=true;
                if(!map.containsKey(id))map.put(id,copyWithoutPhoto(row));
            }
            return new RosterIndex(profile,account,generation,true,server,Math.max(0,saved.optLong("roster_fetched_at_ms")),java.util.Collections.unmodifiableMap(map));
        }
        private static JSONObject copyWithoutPhoto(JSONObject row)throws Exception {
            JSONObject out=new JSONObject();
            for(Iterator<String> keys=row.keys();keys.hasNext();){
                String key=keys.next();
                if("avatarDataUrl".equals(key))continue;
                out.put(key,row.opt(key));
            }
            return out;
        }
    }
    /** Photo-free index of the saved roster for this account state; migrates legacy account-embedded lists first. */
    private RosterIndex rosterIndexOf(JSONObject root)throws Exception {
        for(String key:ROSTER_KEYS)if(root.has(key)){rosterOf(root);break;}
        RosterIndex index=roster.readProjection("roster_index",RosterIndex::from);
        return index.matches(root)?index:RosterIndex.EMPTY;
    }
    /** Photo-free index for the signed-in account and generation, or null if sign-in changed. */
    synchronized RosterIndex rosterIndex(String account,String generation)throws Exception {
        synchronized(ACCOUNT_STATE_LOCK){
            JSONObject root=rosterRoot(account,generation);
            RosterIndex index=rosterIndexOf(root);
            if(!index.present)return index;
            long fetched=effectiveFetchedAt(root,index.fetchedAtMs);
            return fetched==index.fetchedAtMs?index:new RosterIndex(index.profile,index.authAccount,index.authGeneration,index.present,index.hasServerBots,fetched,index.byId);
        }
    }

    private static final Pattern ROUTING_HEADER=Pattern.compile("x-[a-z0-9-]{1,80}");
    private static final Pattern WHITESPACE_OR_CTRL=Pattern.compile("[\\s\\p{Cc}]+");
    private static final Pattern WHITESPACE=Pattern.compile("\\s+");
    private static final Pattern HARNESS_PATTERN=Pattern.compile("[a-z][a-z0-9_-]{0,31}");
    private static final Pattern VOICE_ID_PATTERN=Pattern.compile("[A-Za-z0-9_.-]{1,64}");
    private static final Pattern VOICE_LANG_PATTERN=Pattern.compile("[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})?");
    private static final boolean[] BASE64=new boolean[128];
    static {
        for(int c='A';c<='Z';c++)BASE64[c]=true;
        for(int c='a';c<='z';c++)BASE64[c]=true;
        for(int c='0';c<='9';c++)BASE64[c]=true;
        BASE64['+']=true;BASE64['/']=true;
    }
    /** Exact equivalent of {@code data:image/(png|jpeg|webp);base64,[A-Za-z0-9+/]+={0,2}} without regex backtracking. */
    static boolean validPhotoDataUrl(String photo){
        int start;
        if(photo.startsWith("data:image/png;base64,"))start=22;
        else if(photo.startsWith("data:image/jpeg;base64,"))start=23;
        else if(photo.startsWith("data:image/webp;base64,"))start=23;
        else return false;
        int end=photo.length();
        if(end<=start)return false;
        if(end>start&&photo.charAt(end-1)=='=')end--;
        if(end>start&&photo.charAt(end-1)=='=')end--;
        if(end<=start)return false;
        for(int i=start;i<end;i++){char c=photo.charAt(i);if(c>=128||!BASE64[c])return false;}
        return true;
    }

    static JSONObject validateConfig(JSONObject input) throws Exception {
        String url = required(input, "gatewayUrl", 2048);
        URI u = new URI(url);
        String host = u.getHost();
        if (host == null || !"https".equals(u.getScheme()) || u.getRawUserInfo() != null
                || u.getRawQuery() != null || u.getRawFragment() != null
                || (u.getPort() != -1 && u.getPort() != 443)
                || !(host.endsWith(".cursor.sh") || host.endsWith(".cursor.com") || host.endsWith(".cursorvm.com"))
                || !u.normalize().equals(u) || url.contains("%") || url.contains("\\"))
            throw new Failure("Unrecognized Grok server. Nothing was linked.", true);
        String token = required(input, "gatewayToken", 32768);
        if (token.contains("\n") || token.contains("\r")) throw new Failure("Invalid Grok credential.", true);
        JSONObject source = input.optJSONObject("headers"), headers = new JSONObject();
        if (source != null) {
            if (source.length() > 16) throw new Failure("Too many Grok routing headers.", true);
            Iterator<String> names = source.keys();
            while (names.hasNext()) {
                String raw = names.next(), key = raw.toLowerCase(java.util.Locale.ROOT);
                String value = required(source, raw, 16384);
                if (!ROUTING_HEADER.matcher(key).matches() || value.contains("\n") || value.contains("\r"))
                    throw new Failure("Unrecognized Grok routing header.", true);
                headers.put(key, value);
            }
        }
        int urlEnd = url.length();
        while (urlEnd > 0 && url.charAt(urlEnd - 1) == '/') urlEnd--;
        JSONObject config = new JSONObject().put("gatewayUrl", urlEnd == url.length() ? url : url.substring(0, urlEnd))
                .put("gatewayToken", token).put("headers", headers);
        if (input.has("gatewayCredential")) {
            String credential = required(input, "gatewayCredential", 32768);
            if (credential.contains("\n") || credential.contains("\r")) throw new Failure("Invalid Grok credential.", true);
            config.put("gatewayCredential", credential);
        }
        long refresh = input.optLong("refreshAfterMs", 0);
        if (refresh > 0) config.put("refreshAfterMs", refresh);
        return config;
    }
    /**
     * Every header a gateway request carries. Like Grok Bot Android 1.31: the short-lived gateway credential as
     * the bearer, with the gateway token beside it in x-sand-gateway-token, when Grok handed one out; otherwise
     * the gateway token as the bearer, as before. The routing headers go first, so they can't replace these.
     */
    static JSONObject gatewayHeaders(JSONObject config) throws Exception {
        JSONObject out = new JSONObject(), routing = config.getJSONObject("headers");
        Iterator<String> keys = routing.keys();
        while (keys.hasNext()) { String key = keys.next(); out.put(key, routing.getString(key)); }
        String credential = config.optString("gatewayCredential", "");
        if (credential.isEmpty()) out.put("Authorization", "Bearer " + config.getString("gatewayToken"));
        else out.put("Authorization", "Bearer " + credential).put("x-sand-gateway-token", config.getString("gatewayToken"));
        return out;
    }
    /** What the gateway checked this config by: its credential when it has one, else its gateway token. */
    static String configKey(JSONObject config) {
        String credential = config.optString("gatewayCredential", "");
        return credential.isEmpty() ? config.optString("gatewayToken", "") : credential;
    }
    static String required(JSONObject o, String name, int max) throws Exception {
        Object v = o.opt(name);
        if (!(v instanceof String) || ((String)v).trim().isEmpty() || ((String)v).length() > max)
            throw new Failure("Grok returned an unsupported response.", true);
        return (String)v;
    }
    static String text(JSONObject o, String name) { return o != null && o.opt(name) instanceof String ? o.optString(name) : ""; }
    synchronized void link(JSONObject config) throws Exception {
        JSONObject root = store.read();
        if (root.has("config")) throw new Failure("Unlink the existing Grok connection first.", true);
        JSONObject draft = root.optJSONObject("draft");
        root = new JSONObject().put("config", validateConfig(config)).put("profile", UUID.randomUUID().toString())
                .put("jobs", new JSONArray()).put("voice", false);
        if (draft != null) root.put("draft", draft);
        store.write(root);roster.write(new JSONObject());if(summary!=null)summary.write(new JSONObject());
    }
    synchronized void unlink() throws Exception { synchronized(ACCOUNT_STATE_LOCK){/* Never read first: a damaged vault must still be replaceable. */ROSTER_FETCHED_AT.clear();store.write(new JSONObject());roster.write(new JSONObject());if(summary!=null)summary.write(new JSONObject());} }
    synchronized void linkBrowser(JSONObject config, String account, String generation) throws Exception {
        synchronized(ACCOUNT_STATE_LOCK){
        if (account == null || account.isEmpty() || generation == null || generation.isEmpty())
            throw new Failure("Grok sign-in could not be verified. Nothing was linked.", true);
        JSONObject root = store.read();
        if (root.has("config")) {
            if (account.equals(root.optString("auth_account")) && generation.equals(root.optString("auth_generation"))) return;
            throw new Failure("Unlink the existing Grok connection first.", true);
        }
        JSONObject draft = root.optJSONObject("draft");
        // A new browser identity gets a new inbox and review identity; manual credentials are never silently migrated.
        root = new JSONObject().put("config", validateConfig(config)).put("profile", UUID.randomUUID().toString())
                .put("jobs", new JSONArray()).put("voice", false).put("auth_account", account).put("auth_generation", generation);
        if (draft != null) root.put("draft", draft);
        store.write(root);roster.write(new JSONObject());if(summary!=null)summary.write(new JSONObject());
        }
    }
    synchronized JSONObject draft() throws Exception {
        JSONObject draft = store.read().optJSONObject("draft");
        return draft == null ? new JSONObject().put("text", "").put("gateway", true) : copy(draft);
    }
    synchronized void saveDraft(String text, boolean gateway) throws Exception {
        if (text == null || text.length() > 4096) throw new Failure("Keep the draft within 4,096 characters.", true);
        synchronized(ACCOUNT_STATE_LOCK){
        JSONObject root = store.read();
        if (text.isEmpty()) root.remove("draft");
        else root.put("draft", new JSONObject().put("text", text).put("gateway", gateway));
        store.write(root);
        }
    }
    private JSONObject post(JSONObject root, String method, JSONObject body) throws Exception {
        JSONObject config = currentConfig(root);
        try { return transport.post(config, method, body); }
        catch(Failure refused) { if(!staleGateway(refused)) throw refused; configs.stale(config); return transport.post(currentConfig(root), method, body); }
    }
    private JSONObject currentConfig(JSONObject root) throws Exception {
        try { return validateConfig(configs.current(copy(root))); }
        catch(Failure failure) { throw failure; }
        catch(Exception invalid) {
            // No gateway request has started. Stop observation and never present this as an uncertain send.
            throw new Failure("Could not prepare the Grok connection. Check sign-in; nothing was sent.", true);
        }
    }
    JSONArray bots() throws Exception {
        JSONObject root;
        synchronized(this){synchronized(ACCOUNT_STATE_LOCK){root=linked();}}
        // Roster discovery must not hold up selecting a saved Bot. Only local snapshots and
        // the final merge hold the monitor; account renewal and the network run outside it.
        JSONObject body = post(root, "listAgents", new JSONObject());
        JSONArray bots = body.optJSONArray("agents");
        if(bots==null&&body.optJSONObject("agent")!=null)bots=new JSONArray().put(body.getJSONObject("agent"));
        if (bots == null) throw new Failure("Bot list format is not recognized. No Bot was selected.", true);
        JSONArray safe = new JSONArray();
        // Photos arrive shrunk to a few KB each (RosterStream, PhotoShrink): enough for about 100 Bots.
        int photoBudget = RosterStream.PHOTOS;
        for (int i = 0; i < Math.min(200, bots.length()); i++) {
            JSONObject candidate = rosterRow(bots.optJSONObject(i), photoBudget);
            if (candidate == null) continue;
            photoBudget -= candidate.optString("avatarDataUrl").length();
            safe.put(candidate);
        }
        synchronized(this){synchronized(ACCOUNT_STATE_LOCK){
            JSONObject current=linked();
            for(String key:new String[]{"profile","auth_account","auth_generation"})
                if(!root.optString(key).equals(current.optString(key)))
                    throw new Failure("Grok sign-in changed. Refresh Bots.",true);
            // Merge into current local state, preserving a Bot selected while the fetch ran.
            // Only select a Bot actually returned by this connection, with an explicit tap.
            long now=System.currentTimeMillis();
            JSONObject saved=rosterOf(current);
            JSONArray previousCandidates=saved.optJSONArray("candidates");
            if(previousCandidates==null||saved.optLong("roster_fetched_at_ms")<=0||!SameJson.same(previousCandidates,safe)){
                saved.put("candidates",safe).put("roster_fetched_at_ms",now);saveRoster(current,saved);
            }
            ROSTER_FETCHED_AT.put(bindingKey(current),now);
            JSONObject previous=current.optJSONObject("bot");
            if(previous!=null){JSONObject refreshed=null;for(int i=0;i<safe.length();i++){JSONObject candidate=safe.getJSONObject(i);if(previous.optString("id").equals(candidate.optString("id"))){refreshed=candidate;break;}}
                if(refreshed==null){current.remove("bot");store.write(current);}
                else if(!SameJson.same(previous,refreshed)){current.put("bot",refreshed);store.write(current);}
            }
        }}
        return safe;
    }
    /** One Bot as its gateway lists it now, or null when it doesn't. Saves nothing: it can run while the app sends and saves. */
    JSONObject rowNow(String botId) throws Exception {
        JSONObject root;synchronized(this){root=linked();}
        JSONArray bots=post(root,"listAgents",new JSONObject()).optJSONArray("agents");
        for(int i=0;bots!=null&&i<bots.length();i++){JSONObject row=rosterRow(bots.optJSONObject(i),0);if(row!=null&&botId.equals(row.optString("id")))return row;}
        return null;
    }
    /**
     * One listAgents row (or a live agent-upserted event's agent) reduced to the fields the watch uses, or
     * null for groups and malformed rows. A photo is kept only within the remaining budget.
     */
    static JSONObject rosterRow(JSONObject b, int photoBudget) throws Exception {
        if (b == null || b.optBoolean("isGroup", false)) return null;
        JSONArray members=b.optJSONArray("memberIds");if(members==null)members=b.optJSONArray("memberAgentIds");
        if(!b.has("isGroup")&&members!=null&&members.length()>0)return null;
        String id = text(b, "id"); if (id.isEmpty()) id = text(b, "agentId");
        if (id.isEmpty() || id.length() > 512 || text(b,"name").length() > 512) return null;
        JSONObject candidate=new JSONObject().put("id", id)
            .put("name", text(b, "name").isEmpty() ? "Unnamed Bot" : text(b, "name"));
        // Optional, bounded design identifiers from the verified listAgents schema.
        // Never load account-supplied paths, fonts or arbitrary color strings.
        String avatarShape=text(b,"avatarShape"),avatarColor=AvatarPolicy.savedColor(text(b,"avatarColor"));
        if(AvatarPolicy.validShape(avatarShape))candidate.put("avatarShape",avatarShape);
        if(AvatarPolicy.validColor(avatarColor))candidate.put("avatarColor",avatarColor);
        // Native entity metadata is optional: absence never implies read/idle status.
        for(String key:new String[]{"hasUnread","isRunning","isRunningTurn","isComposingMessage","notifyOnUpdatesEnabled","notifyOnlyMe"})
            if(b.opt(key) instanceof Boolean)candidate.put(key,b.opt(key));
        // Hidden in the account's sidebar: server rows send hiddenFromSidebar, gateway rows isHiddenFromSidebar.
        Object hidden=b.opt("hiddenFromSidebar");if(!(hidden instanceof Boolean))hidden=b.opt("isHiddenFromSidebar");
        candidate.put("hiddenFromSidebar",Boolean.TRUE.equals(hidden));
        for(String key:new String[]{"unreadCount","lastActivityAt","lastViewedAt"}) {
            Object value=b.opt(key);
            if(value instanceof Number){double n=((Number)value).doubleValue();
                if(Double.isFinite(n)&&n>=0&&n<=9007199254740991d&&n==Math.floor(n))candidate.put(key,((Number)value).longValue());}
        }
        // Like the official badge (countsAsUnread): unread follow-up threads make the Bot unread too.
        Object threads=b.opt("unreadThreadCount");
        if(threads instanceof Number&&((Number)threads).doubleValue()>=1)candidate.put("hasUnread",true);
        // The Bot is waiting for you (a question, a request for your OK). Only that is kept, never its words; a server
        // row's state (ServerTranscripts.States) already says it as awaiting.
        if(b.optJSONObject("awaitingUserResponse")!=null||Boolean.TRUE.equals(b.opt("awaiting")))candidate.put("awaiting",true);
        String preview=text(b,"lastMessagePreview");
        if(!preview.isEmpty()&&preview.length()<=4096)
            candidate.put("lastMessagePreview",WHITESPACE_OR_CTRL.matcher(preview).replaceAll(" ").trim());
        // Inline raster data is already part of native entities. No URL/protocol fetching.
        String photo=text(b,"avatarDataUrl");
        if(photo.length()<=65536&&photo.length()<=photoBudget&&validPhotoDataUrl(photo))
            candidate.put("avatarDataUrl",photo);
        // Native roster mapper defaults absent ownership to owner; only explicit false
        // selects viewerSessionId. Malformed supplied ownership is never treated as owner.
        Object ownership=b.opt("viewerIsOwner");
        if(ownership==null||ownership==JSONObject.NULL)candidate.put("viewerIsOwner",true);
        else if(ownership instanceof Boolean)candidate.put("viewerIsOwner",ownership);
        else candidate.put("viewerIsOwner",false).put("viewerMetadataInvalid",true);
        // Which harness runs the Bot decides the end-of-call handoff (see CallHandoff).
        String harness=text(b,"harness");
        if(!harness.isEmpty()&&HARNESS_PATTERN.matcher(harness).matches())candidate.put("harness",harness);
        // The Bot's role line ("platform ops"), shown when there is no message preview.
        String rawTitle=text(b,"title");
        if(!rawTitle.isEmpty()){String title=WHITESPACE.matcher(rawTitle).replaceAll(" ").trim();if(!title.isEmpty()&&title.length()<=80&&safeSession(title))candidate.put("title",title);}
        // The Bot's own voice, speed and language, which the official apps send in session.update.
        String voiceId=text(b,"voiceId");if(!voiceId.isEmpty()&&VOICE_ID_PATTERN.matcher(voiceId).matches())candidate.put("voiceId",voiceId);
        double speed=voiceSpeed(b.opt("voiceSpeed"));if(speed>0)candidate.put("voiceSpeed",speed);
        String language=text(b,"voiceLanguage");if(!language.isEmpty()&&VOICE_LANG_PATTERN.matcher(language).matches()&&!language.equalsIgnoreCase("auto"))candidate.put("voiceLanguage",language);
        Object session=b.opt("viewerSessionId");
        if(session instanceof String&&safeSession((String)session))candidate.put("viewerSessionId",session);
        else if(session!=null&&session!=JSONObject.NULL)candidate.put("viewerMetadataInvalid",true);
        return candidate;
    }
    /**
     * Local-only view; candidates from older app versions are already a valid saved roster. The rows go to the caller
     * as read: each read parses its own copy, and with every Bot's photo in them a second copy costs as much again.
     */
    synchronized JSONObject cachedRoster(String account,String generation)throws Exception {
        synchronized(ACCOUNT_STATE_LOCK){
        JSONObject accountRoot=rosterRoot(account,generation);
        JSONObject root=rosterOf(accountRoot);
        JSONArray bots=root.optJSONArray("candidates");JSONObject preferences=root.optJSONObject("bot_preferences");
        long fetched=bots==null?0:effectiveFetchedAt(accountRoot,root.optLong("roster_fetched_at_ms"));
        return new JSONObject().put("present",bots!=null)
            .put("bots",bots==null?new JSONArray():bots)
            .put("preferences",preferences==null?new JSONObject():preferences)
            .put("fetchedAtMs",fetched);
        }
    }
    synchronized void saveBotPreferences(JSONObject preferences,String account,String generation)throws Exception {
        synchronized(ACCOUNT_STATE_LOCK){
        JSONObject root=rosterRoot(account,generation),saved=rosterOf(root);
        JSONObject previous=saved.optJSONObject("bot_preferences");
        if(previous!=null&&SameJson.same(previous,preferences))return;
        saved.put("bot_preferences",copy(preferences)).put("preferences_fetched_at_ms",System.currentTimeMillis());
        saveRoster(root,saved);
        }
    }
    /** A voice change Grok confirmed, kept on the saved Bot and the selected one until the next Bot list. */
    synchronized void saveVoice(String account,String generation,String botId,JSONObject confirmed)throws Exception {
        synchronized(ACCOUNT_STATE_LOCK){
        JSONObject root=rosterRoot(account,generation),saved=rosterOf(root);
        JSONArray rows=saved.optJSONArray("candidates");
        if(rows!=null)for(int i=0;i<rows.length();i++){JSONObject row=rows.getJSONObject(i);if(botId.equals(row.optString("id"))){VoiceSettings.apply(row,confirmed);saveRoster(root,saved);break;}}
        JSONObject bot=root.optJSONObject("bot");
        if(bot!=null&&botId.equals(bot.optString("id"))){VoiceSettings.apply(bot,confirmed);store.write(root);}
        }
    }
    /** Updates a saved Bot's hiddenFromSidebar flag locally once Grok confirmed the change. */
    synchronized void saveHidden(String botId,boolean hidden)throws Exception {
        synchronized(ACCOUNT_STATE_LOCK){
        JSONObject root=linked(),saved=rosterOf(root);JSONArray rows=saved.optJSONArray("candidates");boolean listed=false,selected=false;
        if(rows!=null)for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row!=null&&botId.equals(row.optString("id"))&&row.optBoolean("hiddenFromSidebar")!=hidden){row.put("hiddenFromSidebar",hidden);listed=true;}}
        JSONObject bot=root.optJSONObject("bot");if(bot!=null&&botId.equals(bot.optString("id"))&&bot.optBoolean("hiddenFromSidebar")!=hidden){bot.put("hiddenFromSidebar",hidden);selected=true;}
        if(listed)saveRoster(root,saved);
        if(selected)store.write(root);
        }
    }
    /** Saves what live rows say about waiting, names and looks (NeedsFace), when it differs from the saved list. */
    synchronized void saveLive(String account,String generation,java.util.List<JSONObject> live)throws Exception {
        synchronized(ACCOUNT_STATE_LOCK){
        RosterIndex index=rosterIndex(account,generation);
        java.util.Map<String,JSONObject> changed=new java.util.HashMap<>();
        for(JSONObject row:live){JSONObject base=index.byId.get(row.optString("id"));if(base!=null&&NeedsFace.differs(base,row))changed.put(row.optString("id"),row);}
        if(changed.isEmpty())return;
        JSONObject root=rosterRoot(account,generation),saved=rosterOf(root);JSONArray rows=saved.optJSONArray("candidates");
        if(rows==null)return;
        for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);JSONObject now=row==null?null:changed.get(row.optString("id"));if(now!=null)NeedsFace.apply(row,now);}
        saveRoster(root,saved);
        }
    }
    private JSONObject rosterRoot(String account,String generation)throws Exception {
        JSONObject root=linked();
        if(account==null||account.isEmpty()||generation==null||generation.isEmpty()
            ||!account.equals(root.optString("auth_account"))||!generation.equals(root.optString("auth_generation")))
            throw new Failure("Grok sign-in changed. Refresh Bots.",true);
        return root;
    }
    /** Explicit account runtime settings pointer/order; never derived from Bot names. */
    static JSONObject botPreferences(JSONObject response)throws Exception {
        JSONObject result=new JSONObject(),settings=response.optJSONObject("settings");
        if(settings==null)return result;
        String primary=text(settings,"mainAgentId");
        if(!primary.isEmpty()&&safeSession(primary))result.put("mainAgentId",primary);
        JSONObject pins=settings.optJSONObject("pinnedAgents");
        JSONArray ids=pins==null?null:pins.optJSONArray("agentIds");
        if(ids!=null&&ids.length()<=200){JSONArray safe=new JSONArray();java.util.HashSet<String> seen=new java.util.HashSet<>();boolean valid=true;
            for(int i=0;i<ids.length();i++){Object id=ids.opt(i);if(!(id instanceof String)||((String)id).isEmpty()||!safeSession((String)id)){valid=false;break;}
                if(seen.add((String)id))safe.put(id);}
            if(valid)result.put("pinnedAgentIds",safe);
        }
        JSONArray sections=sidebarSections(settings);if(sections.length()>0)result.put("sections",sections);
        return result;
    }
    /** The "everything else" section in the desktop sidebar: Bots no other section lists. */
    static final String OTHER_SECTION="__agents__";
    /** One heading of the grouped Bot list and the Bots under it, in list order. */
    static final class SectionGroup {
        /** The heading, or null for a group shown without one. The id keys the group's fold on this watch. */
        final String name,id;final java.util.List<JSONObject> bots;
        SectionGroup(String name,String id,java.util.List<JSONObject> bots){this.name=name;this.id=id;this.bots=bots;}
    }
    /** The Bot list as shown: groups without the Bots hidden on this watch, and those Bots, in list order. */
    static final class Shelf {
        final java.util.List<SectionGroup> listed=new java.util.ArrayList<>();final java.util.List<JSONObject> hidden=new java.util.ArrayList<>();
    }
    /** Hidden Bots leave their groups for one Hidden group at the end; a group they leave empty goes too. */
    static Shelf shelve(java.util.List<SectionGroup> groups,java.util.Set<String> hiddenIds){
        Shelf shelf=new Shelf();
        for(SectionGroup group:groups){java.util.ArrayList<JSONObject> kept=new java.util.ArrayList<>();
            for(JSONObject bot:group.bots)(hiddenIds.contains(bot.optString("id"))?shelf.hidden:kept).add(bot);
            if(!kept.isEmpty())shelf.listed.add(new SectionGroup(group.name,group.id,kept));}
        return shelf;
    }
    /**
     * The Bot list grouped as the desktop sidebar's sections, in the sidebar's order. The OTHER_SECTION takes every
     * Bot no other section lists, where it sits, or under "Other Bots" at the end if the sidebar has none. A Bot shows
     * once, Bots in {@code skip} (the Primary and pinned ones, shown above) not at all, and empty groups are left out.
     * Null when no section names a listed Bot, so the list stays as it was.
     */
    static java.util.List<SectionGroup> sectionGroups(JSONArray sections,java.util.List<JSONObject> ordered,java.util.Set<String> skip){
        if(sections==null||sections.length()==0||ordered.isEmpty())return null;
        java.util.LinkedHashMap<String,JSONObject> byId=new java.util.LinkedHashMap<>();for(JSONObject bot:ordered)byId.put(bot.optString("id"),bot);
        java.util.HashSet<String> sectioned=new java.util.HashSet<>();
        for(int i=0;i<sections.length();i++){JSONObject section=sections.optJSONObject(i);JSONArray ids=section==null?null:section.optJSONArray("agentIds");
            if(ids!=null)for(int k=0;k<ids.length();k++)if(byId.containsKey(ids.optString(k)))sectioned.add(ids.optString(k));}
        if(sectioned.isEmpty())return null;
        java.util.ArrayList<SectionGroup> groups=new java.util.ArrayList<>();java.util.HashSet<String> placed=new java.util.HashSet<>(skip);boolean otherPlaced=false;
        for(int i=0;i<sections.length();i++){JSONObject section=sections.optJSONObject(i);if(section==null)continue;java.util.ArrayList<JSONObject> members=new java.util.ArrayList<>();
            if(OTHER_SECTION.equals(section.optString("id"))){otherPlaced=true;for(java.util.Map.Entry<String,JSONObject> e:byId.entrySet())if(!sectioned.contains(e.getKey())&&placed.add(e.getKey()))members.add(e.getValue());}
            else{JSONArray ids=section.optJSONArray("agentIds");if(ids!=null)for(int k=0;k<ids.length();k++){JSONObject bot=byId.get(ids.optString(k));if(bot!=null&&placed.add(ids.optString(k)))members.add(bot);}}
            if(!members.isEmpty())groups.add(new SectionGroup(section.optString("name").isEmpty()?"Bots":section.optString("name"),section.optString("id"),members));}
        if(!otherPlaced){java.util.ArrayList<JSONObject> rest=new java.util.ArrayList<>();for(java.util.Map.Entry<String,JSONObject> e:byId.entrySet())if(placed.add(e.getKey()))rest.add(e.getValue());if(!rest.isEmpty())groups.add(new SectionGroup("Other Bots",OTHER_SECTION,rest));}
        return groups;
    }
    /**
     * The desktop app's sidebar sections, read-only and in order: [{id, name, agentIds}]. The OTHER_SECTION
     * entry has no ids. A malformed section is skipped on its own; nothing here is ever written back.
     */
    static JSONArray sidebarSections(JSONObject settings)throws Exception {
        JSONArray result=new JSONArray();
        JSONObject sidebar=settings==null?null:settings.optJSONObject("sidebarSections");
        JSONArray sections=sidebar==null?null:sidebar.optJSONArray("sections");
        if(sections==null)return result;
        java.util.HashSet<String> seenSections=new java.util.HashSet<>();
        for(int i=0;i<Math.min(50,sections.length());i++){
            JSONObject section=sections.optJSONObject(i);if(section==null)continue;
            String id=text(section,"id"),name=text(section,"name").trim();
            if(id.isEmpty()||id.length()>128||!seenSections.add(id))continue;
            if(name.length()>80)name=MessageText.cut(name,79)+"…";
            JSONArray ids=section.optJSONArray("agentIds"),safe=new JSONArray();java.util.HashSet<String> seen=new java.util.HashSet<>();
            if(ids!=null)for(int k=0;k<Math.min(500,ids.length());k++){Object agent=ids.opt(k);
                if(agent instanceof String&&!((String)agent).isEmpty()&&safeSession((String)agent)&&seen.add((String)agent))safe.put(agent);}
            if(!OTHER_SECTION.equals(id)&&safe.length()==0)continue;
            result.put(new JSONObject().put("id",id).put("name",name).put("agentIds",safe));
        }
        return result;
    }
    /**
     * The pin list to write back, as the official clients build it: pinning appends to the end,
     * unpinning removes; every other id keeps its place. Null when the stored list can't be read
     * safely, so a write never drops pins this watch doesn't understand.
     */
    static JSONArray withPin(JSONObject response,String id,boolean pinned){
        JSONObject settings=response.optJSONObject("settings"),pins=settings==null?null:settings.optJSONObject("pinnedAgents");
        // Connect JSON leaves out empty lists, so a missing list is an empty one.
        JSONArray ids=pins==null?null:pins.optJSONArray("agentIds");
        if(pins!=null&&pins.has("agentIds")&&ids==null)return null;
        if(ids==null)ids=new JSONArray();
        if(ids.length()>200||id.isEmpty()||!safeSession(id))return null;
        JSONArray result=new JSONArray();boolean present=false;
        for(int i=0;i<ids.length();i++){Object value=ids.opt(i);
            if(!(value instanceof String)||((String)value).isEmpty()||!safeSession((String)value))return null;
            if(value.equals(id)){present=true;if(!pinned)continue;}
            result.put(value);}
        if(pinned&&!present)result.put(id);
        return result;
    }
    /** Preferences after a pin write: the list the server stored, keeping the Primary Bot from the read before it. */
    static JSONObject storedPins(JSONObject before,JSONObject after,JSONArray sent)throws Exception {
        JSONObject settings=after.optJSONObject("settings"),pins=settings==null?null:settings.optJSONObject("pinnedAgents");
        boolean listed=pins!=null&&pins.optJSONArray("agentIds")!=null;
        if(!listed&&sent.length()>0)throw new Failure("Couldn't save. Try again",true);
        JSONObject result=botPreferences(after),previous=botPreferences(before);
        if(!listed)result.put("pinnedAgentIds",new JSONArray());
        else if(!result.has("pinnedAgentIds"))throw new Failure("Couldn't save. Try again",true);
        if(!result.has("mainAgentId")&&previous.has("mainAgentId"))result.put("mainAgentId",previous.getString("mainAgentId"));
        return result;
    }
    static final double[] VOICE_SPEEDS={.5,.75,1,1.25,1.5,2};
    /** Snaps to the official speed steps, as the apps do; 0 when there is no usable speed. */
    static double voiceSpeed(Object raw){
        double value=Double.NaN;
        if(raw instanceof Number)value=((Number)raw).doubleValue();else if(raw instanceof String)try{value=Double.parseDouble(((String)raw).trim());}catch(NumberFormatException ignored){}
        if(!Double.isFinite(value)||value<=0)return 0;
        double best=VOICE_SPEEDS[0];for(double step:VOICE_SPEEDS)if(Math.abs(step-value)<Math.abs(best-value))best=step;return best;
    }
    private static boolean safeSession(String value){if(value.length()>512)return false;for(int i=0;i<value.length();i++)if(value.charAt(i)<32)return false;return true;}
    synchronized void select(String id) throws Exception {
        synchronized(ACCOUNT_STATE_LOCK){
        JSONObject root = linked(); JSONArray bots = rosterOf(root).optJSONArray("candidates");
        if (bots != null) for (int i=0;i<bots.length();i++) {
            JSONObject b=bots.getJSONObject(i);
            if (id.equals(b.getString("id"))) { root.put("bot",b); store.write(root); return; }
        }
        throw new Failure("Refresh the Bot list before selecting.", true);
        }
    }
    synchronized JSONObject view() throws Exception {
        synchronized(ACCOUNT_STATE_LOCK){
        JSONObject r=store.read(); JSONArray jobs=r.optJSONArray("jobs");
        return new JSONObject().put("linked", r.has("config")).put("browser_auth", r.has("auth_generation")).put("voice",r.optBoolean("voice"))
                .put("profile",r.optString("profile")).put("bot",r.optJSONObject("bot")).put("jobs", jobs==null?new JSONArray():jobs);
        }
    }
    /** A message reviewed for this account and Bot: refused if either changed since the review. */
    synchronized String prepare(String prompt, String profile, String botId) throws Exception {
        synchronized(ACCOUNT_STATE_LOCK){
        JSONObject root=linked(),bot=root.optJSONObject("bot");
        if(!profile.equals(root.optString("profile"))||bot==null||!botId.equals(bot.optString("id")))
            throw new Failure("Grok connection or Bot changed. Review the message again. Nothing was sent.",true);
        return prepare(prompt);
        }
    }
    synchronized String prepare(String prompt) throws Exception {
        if (prompt == null || prompt.trim().isEmpty() || prompt.length()>4096)
            throw new Failure("Use a message between 1 and 4,096 characters.",true);
        synchronized(ACCOUNT_STATE_LOCK){
        JSONObject root=linked(); JSONObject bot=root.optJSONObject("bot");
        if (bot==null) throw new Failure("Choose your Grok Bot first.",true);
        JSONArray jobs=pruned(root.getJSONArray("jobs"));root.put("jobs",jobs);giveUp(jobs,System.currentTimeMillis());
        // Only this Bot's chat waits: a message stuck in another chat can't be seen from here, so it mustn't block it.
        String botId=bot.getString("id");
        for(int i=0;i<jobs.length();i++){JSONObject other=jobs.getJSONObject(i);if(pending(other.optString("state"))&&botId.equals(other.optString("botId")))
            throw new Failure("Wait until your last message to this Bot is confirmed before sending another.",true);}
        String id=UUID.randomUUID().toString();
        JSONObject job=new JSONObject().put("id",id).put("nonce",UUID.randomUUID().toString())
                .put("botId",bot.getString("id")).put("botName",bot.getString("name"))
                .put("text",prompt.trim()).put("state","prepared").put("created",System.currentTimeMillis())
                .put("notice","Not sent yet.");
        // A teammate's Bot answers in the viewer's own session, as the desktop client addresses it.
        if(!bot.optBoolean("viewerIsOwner",true)&&!bot.optString("viewerSessionId").isEmpty())job.put("sessionId",bot.getString("viewerSessionId"));
        jobs.put(job);
        JSONObject draft=root.optJSONObject("draft");
        if(draft!=null&&draft.optBoolean("gateway")&&prompt.trim().equals(draft.optString("text").trim()))root.remove("draft");
        store.write(root);return id;
        }
    }
    /** A message being sent or not yet confirmed blocks the next one to its Bot, so nothing is sent twice by mistake. */
    static boolean pending(String s) { return s.equals("prepared")||s.equals("submitting")||s.equals("unknown"); }
    /**
     * How long, from its last attempt, a message may stay unresolved. An unconfirmed one that the chat never shows
     * and Grok never answers about would otherwise block its Bot's chat until sign-out. Ten minutes is also how long
     * a sent message keeps its own bubble.
     */
    static final long GIVE_UP_MS=10*60_000L;
    static final String COULD_NOT_CONFIRM="Couldn’t confirm it was sent. Check the chat before sending it again.";
    /**
     * Settles messages unresolved for GIVE_UP_MS: one that may have gone out becomes "Couldn't confirm", keeping
     * its text and never sent again on its own; one that never reached the network (left "prepared" when the app
     * died) is not sent, and a tap may send it. Returns whether any changed.
     */
    static boolean giveUp(JSONArray jobs,long now)throws Exception {
        boolean changed=false;
        for(int i=0;i<jobs.length();i++){JSONObject job=jobs.getJSONObject(i);String state=job.optString("state");
            if(!pending(state)||now-Math.max(job.optLong("created"),job.optLong("attempted"))<GIVE_UP_MS)continue;
            if(state.equals("prepared"))job.put("state","failed").put("notice","Not sent. Nothing was sent to Grok.").put("resend",true);
            else job.put("state","failed").put("notice",COULD_NOT_CONFIRM).put("unconfirmed",true);
            changed=true;}
        return changed;
    }
    /** Keeps every unresolved message and the 20 newest settled ones. */
    private static JSONArray pruned(JSONArray jobs)throws Exception {
        int settled=0;for(int i=0;i<jobs.length();i++)if(!pending(jobs.getJSONObject(i).optString("state")))settled++;
        JSONArray keep=new JSONArray();
        for(int i=0;i<jobs.length();i++){JSONObject job=jobs.getJSONObject(i);if(!pending(job.optString("state"))&&settled-->20)continue;keep.put(job);}
        return keep;
    }
    synchronized JSONObject submit(String id) throws Exception {
        return submit(id,()->true);
    }
    synchronized JSONObject submit(String id, BooleanSupplier admitted) throws Exception {
        JSONObject root=linked(), job=find(root,id);
        if(!job.getString("state").equals("prepared")) return copy(job); // Never resend, including after process death.
        return send(root,job,admitted);
    }
    /**
     * Sends an unconfirmed message, or one Grok said it never got, again with the same nonce and text, as the
     * official Android client's retry does: the service keeps one copy per nonce. At most three attempts in all.
     */
    synchronized JSONObject retry(String id) throws Exception {
        JSONObject root=linked(),job=find(root,id);String state=job.getString("state");
        if(!(state.equals("unknown")||state.equals("failed")&&job.optBoolean("resend"))||job.optInt("attempts",1)>=3)return copy(job);
        job.remove("resend");return send(root,job,()->true);
    }
    /** The code of a message Grok says it never got: not sent, and the user may send it again (retry). */
    static final String NOT_RECEIVED="send/not-received";
    /**
     * Settles an unconfirmed message from Grok's own answer about it (GetGrokBotSendStatus): sent when notSent is
     * null, else not sent, in its words. Never sends.
     */
    synchronized JSONObject settle(String id,Failure notSent) throws Exception {return settle(id,-1,notSent);}
    /** attempts is how often it had been sent when Grok was asked: not getting it then says nothing about a later try. */
    synchronized JSONObject settle(String id,int attempts,Failure notSent) throws Exception {
        synchronized(ACCOUNT_STATE_LOCK){
        JSONObject root=linked(),job=find(root,id);
        if(!job.getString("state").equals("unknown")||notSent!=null&&attempts>=0&&attempts!=job.optInt("attempts"))return copy(job);
        if(notSent==null)job.put("state","sent").put("notice","Sent");
        else{job.put("state","failed").put("notice",safe(notSent));if(NOT_RECEIVED.equals(notSent.code))job.put("resend",true);}
        store.write(root);return copy(job);
        }
    }
    private JSONObject send(JSONObject root,JSONObject job,BooleanSupplier admitted)throws Exception {
        String was=job.getString("state"),id=job.getString("id");int tries=job.optInt("attempts",0);job.put("state","submitting").put("attempts",job.optInt("attempts",0)+1).put("attempted",System.currentTimeMillis());
        // Durable uncertainty before touching the network; not for another sign-in, or a message another core has taken up.
        synchronized(ACCOUNT_STATE_LOCK){JSONObject now=store.read();if(!sameLink(now,root))throw new Failure("Grok connection or Bot changed. Review the message again. Nothing was sent.",true);
            JSONObject kept=find(now,id);if(!was.equals(kept.getString("state"))||tries!=kept.optInt("attempts",0))return copy(kept);
            JSONArray jobs=now.getJSONArray("jobs");for(int i=0;i<jobs.length();i++)if(jobs.getJSONObject(i)==kept)jobs.put(i,copy(job));store.write(now);ON_ITS_WAY.add(id);}
        try{return transmit(root,job,admitted);}finally{ON_ITS_WAY.remove(id);}
    }
    private JSONObject transmit(JSONObject root,JSONObject job,BooleanSupplier admitted)throws Exception {
        // Final admission boundary: cancellation during disk I/O must not reach transport.
        // Once admitted, a transmitted request cannot be recalled by closing the screen.
        if(!admitted.getAsBoolean()) {
            job.put("state","failed").put("notice","Cancelled before sending. Nothing was sent to Grok.");
            return record(root,job);
        }
        try {
            JSONObject config=currentConfig(root);
            // Renewal/bootstrap may take time. A cancelled screen must not send once it finishes.
            if(!admitted.getAsBoolean()) {
                job.put("state","failed").put("notice","Cancelled before sending. Nothing was sent to Grok.");
                return record(root,job);
            }
            // The official Android client's body; sessionId addresses a teammate's Bot.
            JSONObject body=new JSONObject().put("agentId",job.getString("botId")).put("prompt",job.getString("text"))
                    .put("clientNonce",job.getString("nonce")).put("source","mobile").put("sendSource","chat").put("firstSentAtMs",job.getLong("created"));
            if(job.has("sessionId"))body.put("sessionId",job.getString("sessionId"));
            JSONObject result;
            try{result=transport.post(config,"sendPrompt",body);}
            catch(Failure refused){if(!staleGateway(refused))throw refused;configs.stale(config);result=transport.post(currentConfig(root),"sendPrompt",body);}
            // The service answers with nothing or {accepted:true}; a repeated nonce is accepted, not doubled.
            if(result!=null&&result.has("accepted")&&!result.optBoolean("accepted"))job.put("state","unknown").put("notice","Not confirmed yet. It won't be sent again on its own.");
            else job.put("state","sent").put("notice","Sent");
        } catch(Exception e) {
            // A refusal is final; a timeout or a dropped connection leaves delivery unknown.
            boolean rejected=e instanceof Failure && ((Failure)e).rejected;
            job.put("state",rejected?"failed":"unknown").put("notice",rejected?safe(e):"Not confirmed yet. It won't be sent again on its own.");
        }
        return record(root,job);
    }
    /** Confirms an unknown message from the chat: its own nonce and text there means it arrived. Never sends. */
    synchronized JSONObject poll(String id) throws Exception {
        JSONObject root=linked(),job=find(root,id);String state=job.getString("state");
        if(state.equals("submitting")){if(ON_ITS_WAY.contains(id))return copy(job); // Its own send tells.
            job.put("state","unknown");job=record(root,job);state=job.getString("state");} // Interrupted mid-send.
        if(!state.equals("unknown")) return copy(job);
        job.remove("polling_finished");job.remove("poll_error");
        try {
            JSONObject body=new JSONObject().put("id",job.getString("botId")).put("limit",50);
            if(job.has("sessionId"))body.put("sessionId",job.getString("sessionId"));
            if(echoed(post(root,"getAgentTranscriptTail",body),job))job.put("state","sent").put("notice","Sent");
            else job.put("notice","Not confirmed yet. It won't be sent again on its own.");
        } catch(Exception e) {job.put("notice",safe(e));if(e instanceof Failure&&((Failure)e).rejected)job.put("polling_finished",true).put("poll_error",true);}
        giveUp(new JSONArray().put(job),System.currentTimeMillis());
        return record(root,job);
    }
    /** Exactly one chat row from the caller carries this message's nonce and text. */
    static boolean echoed(JSONObject tail,JSONObject job) throws Exception {
        JSONArray entries=tail.optJSONArray("entries");
        if(entries==null||entries.length()>200)return false;
        int found=0;
        for(int i=0;i<entries.length();i++) {
            JSONObject e=entries.optJSONObject(i);if(e==null)continue;
            if(job.getString("nonce").equals(text(e,"clientNonce"))&&job.getString("text").equals(entryText(e))&&!"send-message".equals(text(e,"kind"))&&!"assistant".equals(text(e,"role")))found++;
        }
        return found==1;
    }
    static String entryText(JSONObject e) {
        for(String k:new String[]{"text","prompt","content"}) if(!text(e,k).isEmpty())return text(e,k);
        return text(e.optJSONObject("message"),"content");
    }
    /**
     * The Bot's first message after this watch message in its chat, or null. A reply alert reads it when it
     * starts and after a gap in the live stream. Order, not clocks, as on screen. Never sends.
     */
    JSONObject replyAfter(String id) throws Exception {
        JSONObject root,job;synchronized(this){root=linked();job=copy(find(root,id));}
        JSONObject body=new JSONObject().put("id",job.getString("botId")).put("limit",50);
        if(job.has("sessionId"))body.put("sessionId",job.getString("sessionId"));
        return replyAfter(post(root,"getAgentTranscriptTail",body),job);
    }
    static JSONObject replyAfter(JSONObject tail,JSONObject job) throws Exception {
        JSONArray entries=tail.optJSONArray("entries");if(entries==null||entries.length()>200)return null;
        boolean after=false;
        for(int i=0;i<entries.length();i++){JSONObject e=entries.optJSONObject(i);if(e==null)continue;
            if(!after){after=job.getString("nonce").equals(text(e,"clientNonce"));continue;}
            JSONObject entry=BotEvents.entry(e);if(entry.optBoolean("reply"))return entry;}
        return null;
    }
    synchronized JSONObject job(String id) throws Exception { return copy(find(linked(),id)); }
    /** Where this watch message is, to find it in its chat later, when the watch no longer keeps it: {bot, nonce, sessionId?}. */
    JSONObject place(String id) throws Exception {
        JSONObject job=job(id),place=new JSONObject().put("bot",job.getString("botId")).put("nonce",job.getString("nonce"));
        return job.has("sessionId")?place.put("sessionId",job.getString("sessionId")):place;
    }
    /** The newest entries of that chat as Grok keeps them, oldest first. Never sends. */
    JSONArray chatEnd(JSONObject place) throws Exception {
        JSONObject root;synchronized(this){root=linked();}
        JSONObject body=new JSONObject().put("id",place.getString("bot")).put("limit",50);
        if(place.has("sessionId"))body.put("sessionId",place.getString("sessionId"));
        JSONArray entries=post(root,"getAgentTranscriptTail",body).optJSONArray("entries");
        if(entries==null||entries.length()>200)throw new Failure("Grok returned an unsupported history page.",false);
        return entries;
    }
    /** This Bot's messages from the watch, oldest first. */
    synchronized JSONArray messages(String botId) throws Exception {
        synchronized(ACCOUNT_STATE_LOCK){
        JSONObject root=linked();JSONArray jobs=root.getJSONArray("jobs"),mine=new JSONArray();
        if(giveUp(jobs,System.currentTimeMillis()))store.write(root);
        for(int i=0;i<jobs.length();i++)if(botId.equals(jobs.getJSONObject(i).optString("botId")))mine.put(copy(jobs.getJSONObject(i)));
        return mine;
        }
    }
    /**
     * Marks the Bot's chat read, as the official apps do when it is opened (setAgentUnread), and clears
     * the saved roster row so the badge goes at once.
     */
    synchronized void markRead(String botId) throws Exception {
        JSONObject root=linked();post(root,"setAgentUnread",new JSONObject().put("id",botId).put("isUnread",false));
        if(sameLink(store.read(),root))clearUnread(botId);
    }
    /**
     * The harness Grok runs this Bot on, as the Bot list gave it ("temporal" for Bots run on Grok's server),
     * or "" when it isn't known.
     */
    synchronized String harnessOf(String botId) throws Exception {
        synchronized(ACCOUNT_STATE_LOCK){
            JSONObject root=linked(),bot=root.optJSONObject("bot");
            if(bot!=null&&botId.equals(bot.optString("id")))return bot.optString("harness","");
            JSONObject row=rosterIndexOf(root).byId.get(botId);
            return row==null?"":row.optString("harness","");
        }
    }
    /** Bots on this harness keep their chat state on Grok's server (Grok Bot Android 1.25.0's server routing). */
    static final String SERVER_HARNESS="temporal";
    /** Clears the saved unread badge for this Bot, so it goes at once. Local only. */
    synchronized void clearUnread(String botId) throws Exception {
        JSONObject root;
        synchronized(ACCOUNT_STATE_LOCK){
            root=linked();JSONObject saved=rosterOf(root);JSONArray rows=saved.optJSONArray("candidates");boolean listed=false,selected=false;
            // Each store is written only if it had a badge to clear: opening a read chat writes nothing.
            if(rows!=null)for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row!=null&&botId.equals(row.optString("id"))&&badged(row)){row.put("hasUnread",false).put("unreadCount",0);listed=true;}}
            JSONObject bot=root.optJSONObject("bot");if(bot!=null&&botId.equals(bot.optString("id"))&&badged(bot)){bot.put("hasUnread",false).put("unreadCount",0);selected=true;}
            if(listed)saveRoster(root,saved);
            if(selected)store.write(root);
        }
    }
    private static boolean badged(JSONObject row){return row.optBoolean("hasUnread")||row.optInt("unreadCount")!=0;}
    synchronized void delete(String id) throws Exception {
        synchronized(ACCOUNT_STATE_LOCK){
        JSONObject root=linked();JSONArray rows=root.getJSONArray("jobs"), keep=new JSONArray();
        for(int i=0;i<rows.length();i++)if(!id.equals(rows.getJSONObject(i).getString("id")))keep.put(rows.getJSONObject(i));
        root.put("jobs",keep);store.write(root);
        }
    }
    private JSONObject linked() throws Exception {
        JSONObject r=store.read();if(!r.has("config"))throw new Failure("Sign in to Grok on the watch first.",true);return r;
    }
    private static JSONObject find(JSONObject r,String id) throws Exception {
        JSONArray jobs=r.getJSONArray("jobs");for(int i=0;i<jobs.length();i++)if(id.equals(jobs.getJSONObject(i).getString("id")))return jobs.getJSONObject(i);
        throw new Failure("This request is no longer in the Grok inbox.",true);
    }
    static JSONObject copy(JSONObject o) throws Exception {return SameJson.copy(o);}
    static String safe(Exception e) {return e instanceof Failure?e.getMessage():"Grok is unavailable. Check the connection or link again.";}
}
