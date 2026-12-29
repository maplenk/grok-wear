package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Locale;

/**
 * An app a Bot built and wants to publish, as Grok Bot desktop 1.15.1 shows it: a send-message chat entry whose message
 * is a publish-approval. The chat entry only points at the proposal; Grok's AppPublishService has its current state
 * (ListPublishProposals), takes the answer (ConfirmPublishProposal, DismissPublishProposal) and says how a publish is
 * going (GetPublishStatus). The watch publishes what the card shows, with the audience the Bot proposed; when first-time
 * publishing terms come with the proposal, the user reads them on the watch and agrees there. Changing the audience or
 * name and adding secrets stay on the phone. No Android here, so it can be tested.
 */
final class Publishing {
    private Publishing(){}
    static final String SERVICE="AppPublishService";
    /** The official Grok Bot apps' value for where the answer was given. */
    private static final String VIA="grok_bot";
    /** Failure codes: the answer belongs on the phone (the buttons go), or the card is out of date (read it again). */
    static final String ELSEWHERE="publish_elsewhere",STALE="publish_stale";
    static final String FAILED="Couldn't publish. Open on phone.",UNSURE="Couldn't confirm. Check the chat before trying again.",CHANGED="This changed. Check it, then answer again.",AGAIN="Your answer didn't get through. Try again.";
    /** Reads of a publish under way: the official app's pace, then once a minute, for ten minutes. */
    private static final long[] PACE={4000,4000,15000,15000};
    static final int MOST_READS=PACE.length+10;
    static long pause(int reads){return reads<PACE.length?PACE[reads]:60000;}

    /**
     * The card in a transcript entry: {entryId, bcId, projectDir, slug, apex, status, atMs, proposalId?}. Null for any
     * other entry, or one that names no agent run to ask about.
     */
    static JSONObject of(JSONObject entry){
        try{
            if(entry==null||!"send-message".equals(GrokCore.text(entry,"kind")))return null;
            JSONObject message=entry.optJSONObject("message");if(message==null||!"publish-approval".equals(GrokCore.text(message,"type")))return null;
            // Still being written, or said on another channel: not in this chat, as for any message.
            if(entry.optBoolean("streaming")||entry.optBoolean("isStreaming")||!GrokCore.text(message,"channel").isEmpty())return null;
            JSONObject approval=message.optJSONObject("approval");if(approval==null)return null;
            String entryId=GrokCore.text(entry,"id"),bcId=GrokCore.text(approval,"bcId");
            if(!BotEvents.key(entryId)||!BotEvents.key(bcId))return null;
            String status=GrokCore.text(approval,"status");
            if(!java.util.Arrays.asList("pending","confirming","published","dismissed").contains(status))status="closed";
            JSONObject out=new JSONObject().put("entryId",entryId).put("bcId",bcId).put("status",status).put("atMs",approval.optLong("createdAtMs"));
            for(String key:new String[]{"projectDir","slug","apex"})out.put(key,BotEvents.prose(GrokCore.text(approval,key)));
            String proposal=GrokCore.text(approval,"proposalId");if(BotEvents.key(proposal))out.put("proposalId",proposal);
            return out;
        }catch(Exception unreadable){return null;}
    }
    /** "orbit-clock" reads "Orbit clock", as the official card names an app; one without a name goes by its folder. */
    static String name(JSONObject card){
        String slug=card.optString("slug");
        if(slug.isEmpty()){String folder=card.optString("projectDir");folder=folder.substring(folder.lastIndexOf('/')+1);return folder.isEmpty()||folder.equals(".")?"this app":folder;}
        String words=slug.replace('-',' ');return words.substring(0,1).toUpperCase(Locale.ROOT)+words.substring(1);
    }
    /** The name it would be published under, once Grok's own record of it is read. */
    static String name(JSONObject card,JSONObject proposal){return name(proposal!=null&&!proposal.optString("slug").isEmpty()?proposal:card);}
    static JSONObject listBody(JSONObject card)throws Exception {return new JSONObject().put("bcId",card.getString("bcId"));}
    static JSONObject statusBody(String publishId)throws Exception {return new JSONObject().put("publishId",publishId);}

    /**
     * This card's proposal in ListPublishProposals' reply, reduced to what the watch shows and answers with; null when
     * it isn't there. By its id, else by the same app and the very time the card was made: never merely a similar one.
     */
    static JSONObject find(JSONObject reply,JSONObject card)throws Exception {
        JSONArray all=reply==null?null:reply.optJSONArray("proposals");if(all==null)return null;
        String id=card.optString("proposalId");JSONObject found=null;
        for(int i=0;i<all.length();i++){JSONObject p=all.optJSONObject(i);if(p==null||!agrees(p,card,"bcId")||!agrees(p,card,"apex"))continue;
            boolean same=!id.isEmpty()?id.equals(GrokCore.text(p,"proposalId"))
                :GrokCore.text(p,"bcId").equals(card.optString("bcId"))&&GrokCore.text(p,"apex").equals(card.optString("apex"))&&card.optLong("atMs")>0&&p.optLong("createdAtMs")==card.optLong("atMs")&&GrokCore.text(p,"slug").equals(card.optString("slug"))&&GrokCore.text(p,"projectDir").equals(card.optString("projectDir"));
            if(!same)continue;if(found!=null)return null;found=p;}
        if(found==null)return null;
        // As the official app: a proposal its review sent back lives on in the one that fixed it, and an older one for the same folder can't be published.
        for(int hops=0;hops<all.length()&&"review_fix".equals(GrokCore.text(found,"decidedVia"))&&"dismissed".equals(word(found,"status","PUBLISH_PROPOSAL_STATUS_"));hops++){
            JSONObject next=null;for(int i=0;i<all.length();i++){JSONObject p=all.optJSONObject(i);if(newer(p,found)&&(next==null||newer(next,p)))next=p;}
            // One under another name or site isn't the app this card shows, and of two as new as each other neither is surely the fix.
            int alike=0;for(int i=0;next!=null&&i<all.length();i++){JSONObject p=all.optJSONObject(i);if(newer(p,found)&&p.optLong("createdAtMs")==next.optLong("createdAtMs"))alike++;}
            if(next==null||alike!=1||!GrokCore.text(next,"slug").equals(card.optString("slug"))||!GrokCore.text(next,"apex").equals(GrokCore.text(found,"apex"))||!names(next,card,"apex")||!names(next,card,"bcId"))break;found=next;}
        JSONObject out=proposal(found);
        if("pending".equals(out.optString("status")))for(int i=0;i<all.length();i++)if(newer(all.optJSONObject(i),found))return out.put("status","superseded");
        return out;
    }
    /** Says the same there, or nothing. */
    private static boolean agrees(JSONObject p,JSONObject card,String key){String said=GrokCore.text(p,key),shown=card.optString(key);return said.isEmpty()||shown.isEmpty()||said.equals(shown);}
    /** Says what the card says there. */
    private static boolean names(JSONObject p,JSONObject card,String key){String shown=card.optString(key);return shown.isEmpty()||shown.equals(GrokCore.text(p,key));}
    /** Proposed after that one, for the same folder. */
    private static boolean newer(JSONObject p,JSONObject than){return p!=null&&p.optLong("createdAtMs")>than.optLong("createdAtMs")&&GrokCore.text(p,"bcId").equals(GrokCore.text(than,"bcId"))&&GrokCore.text(p,"projectDir").equals(GrokCore.text(than,"projectDir"));}
    /**
     * {proposalId, slug, apex, projectDir, status, visibility, update, content?, team?, teamId?, network?, database?,
     * publishId?, terms?, phone?}. phone is why the watch leaves this one alone, in words; status and visibility are
     * their enum names' last word in lower case; network is the team whose approved networks alone can open it.
     */
    static JSONObject proposal(JSONObject p)throws Exception {
        JSONObject out=new JSONObject().put("proposalId",GrokCore.text(p,"proposalId")).put("slug",GrokCore.text(p,"slug")).put("apex",GrokCore.text(p,"apex")).put("projectDir",GrokCore.text(p,"projectDir"))
            .put("status",word(p,"status","PUBLISH_PROPOSAL_STATUS_")).put("visibility",word(p,"visibility","APP_VISIBILITY_"))
            .put("update","update".equals(word(p,"kind","PUBLISH_PROPOSAL_KIND_")));
        String team=BotEvents.prose(GrokCore.text(p,"teamName")),publish=GrokCore.text(p,"publishId"),content=GrokCore.text(p,"contentHash"),kind=word(p,"kind","PUBLISH_PROPOSAL_KIND_");if(!content.isEmpty())out.put("content",content);
        if(!team.isEmpty())out.put("team",team);String teamId=id(p);if(!teamId.isEmpty())out.put("teamId",teamId);
        String network=BotEvents.prose(GrokCore.text(p,"networkTeamName"));if(!network.isEmpty())out.put("network",network);if(p.optBoolean("declaresDatabase"))out.put("database",true);if(BotEvents.key(publish))out.put("publishId",publish);
        JSONObject rawTerms=p.optJSONObject("terms"),terms=null;
        if(rawTerms!=null){
            String type=GrokCore.text(rawTerms,"type"),version=GrokCore.text(rawTerms,"version"),sha256=GrokCore.text(rawTerms,"sha256"),markdown=GrokCore.text(rawTerms,"markdown");
            // The checksum is what you agree to, so it must be this very text's.
            if(!unclear(rawTerms,"coversTeam")&&!type.trim().isEmpty()&&!version.trim().isEmpty()&&!markdown.trim().isEmpty()&&GrokAuthCore.hexDigest(markdown).equalsIgnoreCase(sha256)){
                terms=new JSONObject().put("type",type).put("version",version).put("sha256",sha256).put("markdown",markdown).put("coversTeam",rawTerms.optBoolean("coversTeam")).put("team",team).put("teamId",teamId);
                out.put("terms",terms);
            }
        }
        String review=word(p.optJSONObject("review"),"state","PUBLISH_REVIEW_STATE_"),phone="";
        if(review.equals("blocked"))phone="The security review blocked this publish";
        else if(review.equals("failed"))phone="The security review couldn't finish. Answer on your phone";
        // Its team keeps apps from being public: only the phone can say what else it could be.
        else if(p.optBoolean("publicVisibilityWithheld")&&kind.equals("create")&&out.getString("visibility").equals("public"))phone="Answer on your phone";
        else if(unclear(p,"declaresDatabase")||unclear(p,"previewOnly")||unclear(p,"publicVisibilityWithheld")||p.optBoolean("previewOnly")||!kind.equals("create")&&!kind.equals("update")||!BotEvents.key(GrokCore.text(p,"proposalId"))||GrokCore.text(p,"slug").isEmpty()
            ||!java.util.Arrays.asList("private","team","public").contains(out.getString("visibility")))phone="Answer on your phone";
        else if(!p.isNull("terms")&&terms==null)phone="Agree to the terms on your phone to publish";
        if(!phone.isEmpty())out.put("phone",phone);
        return out;
    }
    /** Whether the user must read and agree to first-time publishing terms before confirming this proposal. */
    static boolean hasTerms(JSONObject proposal){return proposal!=null&&proposal.optJSONObject("terms")!=null;}
    /**
     * An update goes to whoever can open the app now, which only the live app's own record (ListApps) says: its proposal
     * may name another audience, and never says that a team's app is open to the whole organization. An app that isn't
     * there is somebody else's to say, so it's left to the phone, as is one Grok has turned off.
     */
    static JSONObject reaching(JSONObject proposal,JSONObject reply)throws Exception {
        JSONObject live=listed(proposal,reply);String now=word(live,"visibility","APP_VISIBILITY_");
        if(!java.util.Arrays.asList("private","team","public").contains(now)||"editor".equals(word(live,"viewerRole","APP_VIEWER_ROLE_"))||unclear(live,"openToOrganization"))return proposal.put("visibility","").put("phone",proposal.optString("phone","Answer on your phone"));
        // Nobody can open that one, whoever it was for.
        if(live.optJSONObject("disabledByCursor")!=null)return proposal.put("visibility","").put("phone","This app was turned off. Answer on your phone");
        String team=BotEvents.prose(GrokCore.text(live,"teamName"));if(team.isEmpty())proposal.remove("team");else proposal.put("team",team);
        String teamId=id(live);if(teamId.isEmpty())proposal.remove("teamId");else proposal.put("teamId",teamId);
        // Said only while the live app agrees: it mustn't sound more closed than it is, and which of the two holds is the phone's to say.
        if(!proposal.optString("network").equals(BotEvents.prose(GrokCore.text(live,"networkTeamName")))){proposal.remove("network");proposal.put("phone",proposal.optString("phone","Answer on your phone"));}
        return proposal.put("visibility",now.equals("team")&&live.optBoolean("openToOrganization")?"organization":now);
    }
    /** This proposal's app in ListApps' reply, or null when it isn't there, or not just once. */
    private static JSONObject listed(JSONObject proposal,JSONObject reply){
        JSONArray apps=reply==null?null:reply.optJSONArray("apps");JSONObject live=null;
        for(int i=0;apps!=null&&i<apps.length();i++){JSONObject app=apps.optJSONObject(i);
            if(app!=null&&GrokCore.text(app,"slug").equals(proposal.optString("slug"))&&GrokCore.text(app,"apex").equals(proposal.optString("apex"))){if(live!=null)return null;live=app;}}
        return live;
    }
    /** Whether Grok has turned the published app off. */
    static boolean turnedOff(JSONObject proposal,JSONObject reply){JSONObject live=listed(proposal,reply);return live!=null&&live.optJSONObject("disabledByCursor")!=null;}
    /** Whether an update's audience is still to be read (reaching) before the card can say it, even one for the phone. */
    static boolean needsReach(JSONObject proposal){return proposal.optBoolean("update")&&"pending".equals(proposal.optString("status"));}
    /** Whether what was on the card when you tapped is still what Grok would publish, to the same people. */
    static boolean unchanged(JSONObject shown,JSONObject now){
        if(now==null||now.has("phone")||!"pending".equals(now.optString("status")))return false;
        for(String key:new String[]{"proposalId","slug","apex","projectDir","visibility","team","teamId","network","database","content"})if(!shown.optString(key).equals(now.optString(key)))return false;
        if(shown.optBoolean("update")!=now.optBoolean("update"))return false;
        JSONObject a=shown.optJSONObject("terms"),b=now.optJSONObject("terms");
        if((a==null)!=(b==null))return false;
        if(a!=null){
            for(String key:new String[]{"type","version","sha256","markdown","team","teamId"})if(!a.optString(key).equals(b.optString(key)))return false;
            if(a.optBoolean("coversTeam")!=b.optBoolean("coversTeam"))return false;
        }
        return true;
    }
    /** A yes or no Grok sent as something else: not the watch's to guess. */
    private static boolean unclear(JSONObject from,String key){return !from.isNull(key)&&!(from.opt(key) instanceof Boolean);}
    /** The team's id as Grok wrote it, or "" for none. */
    private static String id(JSONObject from){String id=from.isNull("teamId")?"":String.valueOf(from.opt("teamId")).trim();return id.equals("0")?"":id;}
    private static String word(JSONObject from,String key,String prefix){
        String value=from==null?"":GrokCore.text(from,key);
        return value.startsWith(prefix)?value.substring(prefix.length()).toLowerCase(Locale.ROOT):"";
    }
    /** Who could open the app, and so what a tap on Publish does. */
    static String audience(JSONObject proposal){
        switch(proposal.optString("visibility")){
            // People can be added to a live private app; a new one has nobody yet.
            case "private":return proposal.optBoolean("update")?"Only you and people you added can open it":"Only you can open it";
            case "team":return proposal.optString("team").isEmpty()?"Your team can open it":"Everyone at "+proposal.optString("team")+" can open it";
            case "organization":return "Your whole organization can open it";
            case "public":return "Anyone can open it";
            default:return "";
        }
    }
    /** What else the official card says before you publish: where it opens from, and that it gets a database. */
    static java.util.List<String> conditions(JSONObject proposal){
        java.util.List<String> out=new java.util.ArrayList<>();
        if(!proposal.optString("network").isEmpty())out.add("Opens only from "+proposal.optString("network")+"'s approved networks");
        if(proposal.optBoolean("database"))out.add("This app gets a Postgres database, which may cost extra");
        return out;
    }
    static String headline(JSONObject card,JSONObject proposal){
        return proposal!=null&&proposal.optBoolean("update")?"Publish the update to "+name(card,proposal)+"?":"Publish "+name(card,proposal)+"?";
    }
    /** The button itself says for whom: on a small round screen the line above it can be scrolled out of sight. */
    static String publishLabel(JSONObject proposal){
        switch(proposal.optString("visibility")){
            // An update leaves who can open it as it is.
            case "organization":return "Publish to organization";
            case "private":return "Publish privately";
            case "team":return "Publish to team";
            default:return "Publish publicly";
        }
    }
    /** Primary button after the full terms text, stating both agreement and who can open the app. */
    static String agreePublishLabel(JSONObject proposal){
        switch(proposal.optString("visibility")){
            case "organization":return "Agree and publish to organization";
            case "private":return "Agree and publish privately";
            case "team":return "Agree and publish to team";
            default:return "Agree and publish publicly";
        }
    }
    /** Official on-behalf line when agreeing covers the whole team, else "". */
    static String termsForTeam(JSONObject proposal){
        JSONObject terms=proposal==null?null:proposal.optJSONObject("terms");
        if(terms==null||!terms.optBoolean("coversTeam"))return "";
        // The proposal's own: an update's card names the live app's team, which only says who can open it.
        String team=terms.optString("team");
        return team.isEmpty()?"You're agreeing on behalf of your team, so your teammates won't need to"
            :"You're agreeing on behalf of "+team+", so your teammates won't need to";
    }

    /**
     * ConfirmPublishProposal: the proposal as it stands, as the official apps send one with nothing changed (no name; for
     * an update no audience either, since that stays as it is). A new app's audience goes along, so it's the one shown.
     * Proposals with terms require explicit agreement; proposals without terms never send acceptedTerms.
     */
    static JSONObject confirmBody(JSONObject proposal,boolean agreedToTerms)throws Exception {
        if(proposal.has("phone")||!"pending".equals(proposal.optString("status")))throw new GrokCore.Failure("Answer this on your phone.",true,ELSEWHERE);
        JSONObject terms=proposal.optJSONObject("terms");
        if(terms!=null&&!agreedToTerms)throw new GrokCore.Failure("Read and agree to the terms first.",true,STALE);
        JSONObject body=new JSONObject().put("proposalId",proposal.getString("proposalId")).put("via",VIA);
        String visibility=proposal.getString("visibility");
        if(!proposal.optBoolean("update"))body.put("visibility","APP_VISIBILITY_"+visibility.toUpperCase(Locale.ROOT));
        if(terms!=null){
            String type=GrokCore.text(terms,"type"),version=GrokCore.text(terms,"version"),sha256=GrokCore.text(terms,"sha256");
            if(type.trim().isEmpty()||version.trim().isEmpty()||sha256.trim().isEmpty())throw new GrokCore.Failure("Agree to the terms on your phone to publish",true,ELSEWHERE);
            body.put("acceptedTerms",new JSONObject().put("type",type).put("version",version).put("sha256",sha256));
        }
        return body;
    }
    static JSONObject dismissBody(JSONObject proposal)throws Exception {return new JSONObject().put("proposalId",proposal.getString("proposalId")).put("via",VIA);}

    /** How a publish is going, from GetPublishStatus or ConfirmPublishProposal's publish: {publishId, step, url?}. */
    static JSONObject progress(JSONObject reply)throws Exception {
        if(reply==null)return null;
        JSONObject out=new JSONObject().put("publishId",GrokCore.text(reply,"publishId")).put("step",reply.optBoolean("unpublished")?"unpublished":word(reply,"step","APP_PUBLISH_STEP_"));
        // Plain ASCII, so the QR code and the phone get the very same address.
        String url=GrokCore.text(reply,"url");okhttp3.HttpUrl address=safe(url)?okhttp3.HttpUrl.parse(url):null;String plain="";
        // OkHttp leaves a fragment as it is; the rest of its address is ASCII already.
        if(address!=null)try{plain=address.uri().toASCIIString();}catch(RuntimeException unusable){}
        if(safe(plain))out.put("url",plain);
        return out;
    }
    /** That progress if it's of this proposal's own publish, else null. */
    static JSONObject own(JSONObject proposal,JSONObject progress){return progress!=null&&!progress.optString("publishId").isEmpty()&&progress.optString("publishId").equals(proposal.optString("publishId"))?progress:null;}
    /** Grok no longer knows the publish: published, but nothing more to follow. */
    static JSONObject forgotten(String publishId)throws Exception {return new JSONObject().put("publishId",publishId).put("step","unknown");}
    /** An https address whose site can be shown as it is (MessageText's rules for links). */
    static boolean safe(String url){return url.startsWith("https://")&&url.length()<=2048&&MessageText.safeSite(url)!=null;}

    /**
     * What the card shows. checking: not read yet; ask: Publish and Not now; phone: answered there; publishing; live;
     * failed; off: turned off by Grok; dismissed; closed: over, in a way the watch can't tell.
     */
    static String state(JSONObject card,JSONObject proposal,JSONObject progress){
        String step=progress==null?"":progress.optString("step");
        if(step.equals("ready"))return "live";
        if(step.equals("failed")||step.equals("off"))return step;
        if(step.equals("unpublished"))return "closed";
        if(step.equals("unknown"))return "published";
        String status=proposal==null?card.optString("status"):proposal.optString("status");
        switch(status){
            case "pending":return proposal==null?"checking":proposal.has("phone")?"phone":"ask";
            case "confirming":return "publishing";
            // Just answered, its publish may not be listed yet.
            case "published":return proposal==null?"published":"publishing";
            case "dismissed":return "dismissed";
            default:return "closed";
        }
    }
    /** The card's status line, "" while it asks. */
    static String line(String state,JSONObject card,JSONObject proposal){
        switch(state){
            case "checking":return "Checking…";
            case "phone":return proposal.optString("phone");
            case "publishing":return "Publishing…";
            case "live":return name(card,proposal)+" is live";
            // Not looked at since, so nothing about whether it's up: Open finds out.
            case "published":return "Approved";
            case "failed":return "The publish failed. Ask your Bot to fix it.";
            case "off":return "This app was turned off";
            case "dismissed":return "Not published";
            case "closed":return "Closed";
            default:return "";
        }
    }

    /**
     * What a refused or lost answer means, in plain words. A lost reply may have landed, so it is never sent again on
     * its own: the proposal is read again instead.
     */
    static GrokCore.Failure problem(GrokCore.Failure failure){
        if(ELSEWHERE.equals(failure.code)||STALE.equals(failure.code))return failure;
        if(!failure.rejected)return because(failure,UNSURE,STALE);
        switch(failure.refusal==null?"":failure.refusal.publish){
            case "proposal_decided":return because(failure,"Already answered.",STALE);
            case "proposal_superseded":return because(failure,"There's a newer version to publish. Check the chat.",STALE);
            case "terms_not_accepted":case "terms_need_signed_in_person":case "terms_need_team_admin":case "terms_pending":return because(failure,"Agree to the terms on your phone to publish",ELSEWHERE);
            case "name_invalid":case "name_not_allowed":case "name_taken":return because(failure,"That name can't be used. Pick another on your phone.",ELSEWHERE);
            case "credentials_in_files":return because(failure,"Its files hold credentials, so it can't be published.",ELSEWHERE);
            case "review_blocked":return because(failure,"The security review blocked this publish",ELSEWHERE);
            case "agent_restarting":case "try_again":case "publish_in_progress":return because(failure,"Not ready yet. Try again in a minute.","");
            case "publishing_off":case "not_available":case "publishing_paused":case "team_turned_apps_off":case "plan_required":case "personal_apps_off_on_team":case "organization_agreement_excludes_apps":
                return because(failure,"Publishing isn't available for this account.",ELSEWHERE);
            default:
                // Sign-in trouble already comes in words.
                return failure.status==401?failure:because(failure,FAILED,ELSEWHERE);
        }
    }
    private static GrokCore.Failure because(GrokCore.Failure cause,String words,String code){
        GrokCore.Failure said=new GrokCore.Failure(words,cause.rejected,code,cause.status);said.refusal=cause.refusal;said.initCause(cause);return said;
    }
}
