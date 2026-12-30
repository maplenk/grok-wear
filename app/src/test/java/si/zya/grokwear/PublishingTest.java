package si.zya.grokwear;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/** Publish cards and AppPublishService replies shaped like Grok Bot desktop 1.15.1; all values synthetic. */
public class PublishingTest {
    static JSONObject entry(String status)throws Exception {
        return new JSONObject().put("id","t9s1").put("kind","send-message").put("message",new JSONObject().put("type","publish-approval").put("approval",new JSONObject()
            .put("proposalId","pp_1").put("bcId","bc-1").put("projectDir","/workspace/orbit").put("slug","orbit-clock").put("apex","apps.example").put("status",status).put("createdAtMs",1000)));
    }
    static JSONObject proposal()throws Exception {
        return new JSONObject().put("proposalId","pp_1").put("bcId","bc-1").put("projectDir","/workspace/orbit").put("slug","orbit-clock").put("apex","apps.example").put("createdAtMs","1000")
            .put("visibility","APP_VISIBILITY_PRIVATE").put("status","PUBLISH_PROPOSAL_STATUS_PENDING").put("kind","PUBLISH_PROPOSAL_KIND_CREATE");
    }
    static JSONObject reply(JSONObject... proposals)throws Exception {JSONArray all=new JSONArray();for(JSONObject p:proposals)all.put(p);return new JSONObject().put("proposals",all);}
    static GrokCore.Failure refused(int status,String base64)throws Exception {
        GrokCore.Failure f=new GrokCore.Failure("Grok request failed.",status<500,"failed_precondition",status);
        f.refusal=ServiceRefusal.parse(status,null,new JSONObject().put("code","failed_precondition").put("details",new JSONArray().put(new JSONObject().put("type","aiserver.v1.AppPublishRefusalDetail").put("value",base64))).toString().getBytes("UTF-8"));return f;
    }

    @Test public void aCardIsReadFromItsEntryAndNothingElseIs()throws Exception {
        JSONObject card=Publishing.of(entry("pending"));
        assertEquals("t9s1",card.getString("entryId"));assertEquals("bc-1",card.getString("bcId"));assertEquals("pp_1",card.getString("proposalId"));
        assertEquals("Orbit clock",Publishing.name(card));assertEquals("Publish Orbit clock?",Publishing.headline(card,null));
        assertEquals("orbit",Publishing.name(card.put("slug","")));
        assertNull(Publishing.of(null));assertNull(Publishing.of(ApprovalsTest.entry("pending",null)));
        JSONObject lost=entry("pending");lost.getJSONObject("message").getJSONObject("approval").remove("bcId");assertNull("no run to ask about",Publishing.of(lost));
        assertEquals("closed",Publishing.of(entry("something new")).getString("status"));
    }
    @Test public void theAnswerIsExactlyWhatTheCardShows()throws Exception {
        JSONObject card=Publishing.of(entry("pending")),p=Publishing.find(reply(proposal().put("proposalId","pp_0").put("visibility","APP_VISIBILITY_PUBLIC"),proposal()),card);
        assertEquals("ask",Publishing.state(card,p,null));assertEquals("Only you can open it",Publishing.audience(p));assertEquals("Publish privately",Publishing.publishLabel(p));
        JSONObject sent=Publishing.confirmBody(p,false);
        assertEquals("pp_1",sent.getString("proposalId"));assertEquals("APP_VISIBILITY_PRIVATE",sent.getString("visibility"));assertEquals("grok_bot",sent.getString("via"));
        assertEquals("no name, as it isn't changed",3,sent.length());assertFalse(sent.has("acceptedTerms"));
        assertFalse("no acceptedTerms without terms even if flag is true",Publishing.confirmBody(p,true).has("acceptedTerms"));
        assertEquals("pp_1",Publishing.dismissBody(p).getString("proposalId"));
        JSONObject anyone=Publishing.proposal(proposal().put("visibility","APP_VISIBILITY_PUBLIC"));
        assertEquals("APP_VISIBILITY_PUBLIC",Publishing.confirmBody(anyone,false).getString("visibility"));
        assertEquals("an update's audience stays as it is",2,Publishing.confirmBody(Publishing.proposal(proposal().put("kind","PUBLISH_PROPOSAL_KIND_UPDATE").put("visibility","APP_VISIBILITY_PUBLIC")),false).length());
        JSONObject team=Publishing.proposal(proposal().put("visibility","APP_VISIBILITY_TEAM").put("teamName","Acme"));
        assertEquals("the team, as shown, never the organization","APP_VISIBILITY_TEAM",Publishing.confirmBody(team,false).getString("visibility"));assertEquals("Everyone at Acme can open it",Publishing.audience(team));
        assertEquals("Anyone can open it",Publishing.audience(anyone));assertEquals("Publish publicly",Publishing.publishLabel(anyone));
        assertEquals("Publish the update to Orbit clock?",Publishing.headline(card,Publishing.proposal(proposal().put("kind","PUBLISH_PROPOSAL_KIND_UPDATE"))));
    }
    @Test public void withoutAnIdOnlyTheVerySameProposalMatches()throws Exception {
        JSONObject card=Publishing.of(entry("pending"));card.remove("proposalId");
        assertNotNull(Publishing.find(reply(proposal()),card));
        assertNull("another time",Publishing.find(reply(proposal().put("createdAtMs","1001")),card));
        JSONObject bare=proposal();bare.remove("bcId");bare.remove("apex");assertNull("it doesn't say",Publishing.find(reply(bare),card));
        assertNull("another site",Publishing.find(reply(proposal().put("apex","elsewhere.example")),card));
        assertNull("another run's, id or not",Publishing.find(reply(proposal().put("bcId","bc-2")),Publishing.of(entry("pending"))));assertNull(Publishing.find(reply(proposal().put("bcId","bc-2")),card));
        assertNull("another app",Publishing.find(reply(proposal().put("slug","other")),card));
        assertNull("two alike",Publishing.find(reply(proposal(),proposal().put("proposalId","pp_2")),card));
        assertNull(Publishing.find(new JSONObject(),card));
    }
    @Test public void anOlderProposalGivesWayToTheNewerOne()throws Exception {
        JSONObject card=Publishing.of(entry("pending")),newer=proposal().put("proposalId","pp_2").put("createdAtMs","2000");
        JSONObject old=Publishing.find(reply(proposal(),newer),card);assertEquals("closed",Publishing.state(card,old,null));
        try{Publishing.confirmBody(old,false);fail("superseded");}catch(GrokCore.Failure stale){assertTrue(stale.rejected);}
        assertEquals("another folder's doesn't matter","ask",Publishing.state(card,Publishing.find(reply(proposal(),proposal().put("proposalId","pp_3").put("projectDir","/workspace/other").put("createdAtMs","3000")),card),null));
        // Sent back by the review and fixed: the fix is what's left to answer, unless it has another name.
        JSONObject sentBack=proposal().put("status","PUBLISH_PROPOSAL_STATUS_DISMISSED").put("decidedVia","review_fix");
        assertEquals("pp_2",Publishing.find(reply(newer,sentBack),card).getString("proposalId"));
        assertEquals("dismissed",Publishing.state(card,Publishing.find(reply(proposal().put("proposalId","pp_2").put("createdAtMs","2000").put("slug","moon-clock"),sentBack),card),null));
        assertEquals("on another site","dismissed",Publishing.state(card,Publishing.find(reply(proposal().put("proposalId","pp_2").put("createdAtMs","2000").put("apex","elsewhere.example"),sentBack),card),null));
        JSONObject nameless=proposal().put("proposalId","pp_2").put("createdAtMs","2000"),wasNameless=new JSONObject(sentBack.toString());nameless.remove("apex");wasNameless.remove("apex");
        if(!card.optString("apex").isEmpty())assertEquals("no site named, though the card names one","dismissed",Publishing.state(card,Publishing.find(reply(nameless,wasNameless),card),null));
        assertEquals("dismissed",Publishing.state(card,Publishing.find(reply(sentBack),card),null));
        JSONObject twin=proposal().put("proposalId","pp_3").put("createdAtMs","2000").put("visibility","APP_VISIBILITY_PUBLIC");
        for(JSONObject two:new JSONObject[]{reply(sentBack,newer,twin),reply(twin,newer,sentBack)})assertEquals("two as new: neither, in any order","dismissed",Publishing.state(card,Publishing.find(two,card),null));
    }
    @Test public void termsBlocksAndUnknownAudiencesStayOnThePhone()throws Exception {
        JSONObject card=Publishing.of(entry("pending"));
        for(JSONObject p:new JSONObject[]{proposal().put("terms",new JSONObject().put("version","1")),proposal().put("review",new JSONObject().put("state","PUBLISH_REVIEW_STATE_BLOCKED")),
            proposal().put("previewOnly",true),proposal().put("kind","PUBLISH_PROPOSAL_KIND_MOVE"),proposal().put("kind",JSONObject.NULL),proposal().put("visibility","APP_VISIBILITY_FRIENDS"),proposal().put("visibility",JSONObject.NULL),proposal().put("slug",""),
            proposal().put("review",new JSONObject().put("state","PUBLISH_REVIEW_STATE_FAILED")),proposal().put("visibility","APP_VISIBILITY_PUBLIC").put("publicVisibilityWithheld",true)}){
            JSONObject read=Publishing.proposal(p);assertEquals(p.toString(),"phone",Publishing.state(card,read,null));assertFalse(Publishing.line("phone",card,read).isEmpty());
            try{Publishing.confirmBody(read,true);fail(p.toString());}catch(GrokCore.Failure elsewhere){assertEquals(Publishing.ELSEWHERE,elsewhere.code);}}
        try{Publishing.confirmBody(Publishing.proposal(proposal().put("status","PUBLISH_PROPOSAL_STATUS_DISMISSED")),false);fail("already answered");}catch(GrokCore.Failure done){assertTrue(done.rejected);}
    }
    @Test public void aPublishIsFollowedToItsEnd()throws Exception {
        JSONObject card=Publishing.of(entry("pending")),p=Publishing.proposal(proposal().put("status","PUBLISH_PROPOSAL_STATUS_PUBLISHED").put("publishId","pub_1"));
        assertEquals("checking",Publishing.state(card,null,null));
        assertEquals("publishing",Publishing.state(card,Publishing.proposal(proposal().put("status","PUBLISH_PROPOSAL_STATUS_CONFIRMING")),null));
        for(String step:new String[]{"UNSPECIFIED","CREATING_REPO","PROVISIONING","BUILDING","ASSIGNING_URL"})
            assertEquals(step,"publishing",Publishing.state(card,p,Publishing.progress(new JSONObject().put("publishId","pub_1").put("step","APP_PUBLISH_STEP_"+step))));
        assertEquals("its publish isn't listed yet","publishing",Publishing.state(card,p,null));assertEquals("published",Publishing.state(card,p,Publishing.forgotten("pub_1")));
        JSONObject live=Publishing.progress(new JSONObject().put("publishId","pub_1").put("step","APP_PUBLISH_STEP_READY").put("url","https://orbit-clock.apps.example.com"));
        assertEquals("live",Publishing.state(card,p,live));assertEquals("https://orbit-clock.apps.example.com/",live.getString("url"));assertEquals("Orbit clock is live",Publishing.line("live",card,p));
        assertEquals("failed",Publishing.state(card,p,Publishing.progress(new JSONObject().put("step","APP_PUBLISH_STEP_FAILED"))));
        assertEquals("closed",Publishing.state(card,p,Publishing.progress(new JSONObject().put("step","APP_PUBLISH_STEP_READY").put("unpublished",true))));
        assertEquals("dismissed",Publishing.state(Publishing.of(entry("dismissed")),null,null));assertEquals("published",Publishing.state(Publishing.of(entry("published")),null,null));
        for(String bad:new String[]{"http://a.example.com","https://user@evil.example.com","javascript:alert(1)","https://10.0.0.1/x",""})assertFalse(bad,Publishing.progress(new JSONObject().put("url",bad)).has("url"));
        long total=0;for(int i=0;i<Publishing.MOST_READS;i++)total+=Publishing.pause(i);assertTrue("gives up after about ten minutes",total>=600_000&&total<=700_000);
    }
    @Test public void whatElseTheOfficialCardSaysIsSaid()throws Exception {
        assertTrue(Publishing.conditions(Publishing.proposal(proposal().put("networkTeamName",""))).isEmpty());
        JSONObject both=Publishing.proposal(proposal().put("networkTeamName","Acme").put("declaresDatabase",true));
        assertEquals(java.util.Arrays.asList("Opens only from Acme's approved networks","This app gets a Postgres database, which may cost extra"),Publishing.conditions(both));
        for(JSONObject now:new JSONObject[]{proposal(),proposal().put("networkTeamName","Acme"),proposal().put("networkTeamName","Other").put("declaresDatabase",true)})assertFalse(Publishing.unchanged(both,Publishing.proposal(now)));
        JSONObject team=Publishing.proposal(proposal().put("visibility","APP_VISIBILITY_TEAM").put("teamName","Acme").put("teamId","7"));
        assertFalse("another team of that name",Publishing.unchanged(team,Publishing.proposal(proposal().put("visibility","APP_VISIBILITY_TEAM").put("teamName","Acme").put("teamId","8"))));
    }
    @Test public void aFixForAnotherRunIsNotThisOnes()throws Exception {
        JSONObject sentBack=proposal().put("status","PUBLISH_PROPOSAL_STATUS_DISMISSED").put("decidedVia","review_fix"),other=proposal().put("proposalId","pp_2").put("createdAtMs","2000").put("bcId","bc-2");
        JSONObject card=Publishing.of(entry("pending"));assertEquals("dismissed",Publishing.state(card,Publishing.find(reply(sentBack,other),card),null));
    }
    static JSONObject app(String visibility)throws Exception {return new JSONObject().put("slug","orbit-clock").put("apex","apps.example").put("visibility","APP_VISIBILITY_"+visibility);}
    static JSONObject apps(JSONObject... all)throws Exception {JSONArray list=new JSONArray();for(JSONObject a:all)list.put(a);return new JSONObject().put("apps",list);}
    static JSONObject update()throws Exception {return Publishing.proposal(proposal().put("apex","apps.example").put("kind","PUBLISH_PROPOSAL_KIND_UPDATE"));}
    @Test public void anUpdateSaysWhoCanOpenTheLiveApp()throws Exception {
        assertTrue(Publishing.needsReach(update()));assertFalse("a new app's is its own",Publishing.needsReach(Publishing.proposal(proposal())));
        JSONObject open=Publishing.reaching(update(),apps(app("PRIVATE").put("slug","other"),app("PUBLIC")));
        assertEquals("not what the proposal said","Anyone can open it",Publishing.audience(open));assertEquals("Publish publicly",Publishing.publishLabel(open));assertFalse(Publishing.confirmBody(open,false).has("visibility"));
        assertEquals("Your whole organization can open it",Publishing.audience(Publishing.reaching(update(),apps(app("TEAM").put("teamName","Acme").put("openToOrganization",true)))));
        assertEquals("Everyone at Acme can open it",Publishing.audience(Publishing.reaching(update(),apps(app("TEAM").put("teamName","Acme")))));
        assertEquals("Only you and people you added can open it",Publishing.audience(Publishing.reaching(update(),apps(app("PRIVATE")))));
        JSONObject terms=Publishing.proposal(proposal().put("apex","apps.example").put("kind","PUBLISH_PROPOSAL_KIND_UPDATE").put("terms",new JSONObject()));assertTrue("one for the phone says who too",Publishing.needsReach(terms));
        assertEquals("Anyone can open it",Publishing.audience(Publishing.reaching(terms,apps(app("PUBLIC")))));assertEquals("Agree to the terms on your phone to publish",terms.getString("phone"));
        assertEquals("",Publishing.audience(Publishing.reaching(terms,null)));assertEquals("Agree to the terms on your phone to publish",terms.getString("phone"));
        assertFalse("its team now, not the proposal's",Publishing.reaching(update().put("team","Old").put("teamId",3),apps(app("TEAM"))).has("team"));
        // An update whose network limit the live app doesn't share is the phone's to explain, both ways.
        assertFalse(Publishing.reaching(update(),apps(app("TEAM"))).has("phone"));
        assertEquals("Answer on your phone",Publishing.reaching(update(),apps(app("TEAM").put("networkTeamName","Acme"))).getString("phone"));
        assertEquals("Answer on your phone",Publishing.reaching(update().put("network","Acme"),apps(app("TEAM"))).getString("phone"));
        for(String now:new String[]{"Acme","","Other"})assertEquals(now.equals("Acme")?1:0,Publishing.conditions(Publishing.reaching(update().put("network","Acme"),apps(app("TEAM").put("networkTeamName",now)))).size());
        JSONObject off=Publishing.reaching(update(),apps(app("PRIVATE").put("disabledByCursor",new JSONObject().put("reason",""))));assertEquals("phone",Publishing.state(Publishing.of(entry("pending")),off,null));assertTrue(Publishing.line("phone",null,off).contains("turned off"));assertEquals("",Publishing.audience(off));
        for(JSONObject unsure:new JSONObject[]{null,new JSONObject(),apps(),apps(app("PUBLIC").put("apex","elsewhere.example")),apps(app("PRIVATE"),app("PUBLIC")),apps(app("UNSPECIFIED")),apps(app("PRIVATE").put("viewerRole","APP_VIEWER_ROLE_EDITOR"))})
            assertEquals("phone",Publishing.state(Publishing.of(entry("pending")),Publishing.reaching(update(),unsure),null));
    }
    @Test public void aPublishedAppCanHaveBeenTurnedOff()throws Exception {
        JSONObject gone=app("PUBLIC").put("disabledByCursor",new JSONObject().put("reason",""));
        assertTrue(Publishing.turnedOff(update(),apps(app("PUBLIC").put("slug","other"),gone)));assertFalse(Publishing.turnedOff(update(),apps(app("PUBLIC"))));assertFalse(Publishing.turnedOff(update(),null));
        assertEquals("This app was turned off",Publishing.line(Publishing.state(Publishing.of(entry("published")),update(),new JSONObject().put("step","off")),null,null));
    }
    @Test public void onlyWhatTheCardShowedIsPublished()throws Exception {
        JSONObject shown=Publishing.proposal(proposal().put("contentHash","a"));assertTrue(Publishing.unchanged(shown,Publishing.proposal(proposal().put("contentHash","a"))));
        for(JSONObject now:new JSONObject[]{proposal().put("contentHash","b"),proposal().put("contentHash","a").put("visibility","APP_VISIBILITY_PUBLIC"),proposal().put("contentHash","a").put("slug","moon"),proposal().put("contentHash","a").put("proposalId","pp_2"),
            proposal().put("contentHash","a").put("status","PUBLISH_PROPOSAL_STATUS_PUBLISHED"),proposal().put("contentHash","a").put("kind","PUBLISH_PROPOSAL_KIND_UPDATE"),proposal().put("contentHash","a").put("terms",new JSONObject())})
            assertFalse(now.toString(),Publishing.unchanged(shown,Publishing.proposal(now)));
        assertFalse(Publishing.unchanged(shown,null));
    }
    @Test public void onlyItsOwnPublishCounts()throws Exception {
        JSONObject p=Publishing.proposal(proposal().put("status","PUBLISH_PROPOSAL_STATUS_PUBLISHED").put("publishId","pub_1")),ready=new JSONObject().put("step","APP_PUBLISH_STEP_READY").put("url","https://a.example.com/星");
        assertNull(Publishing.own(p,Publishing.progress(new JSONObject(ready.toString()).put("publishId","pub_2"))));assertNull(Publishing.own(p,Publishing.progress(ready)));assertNull(Publishing.own(p,null));
        assertEquals("plain ASCII for the code and the phone alike","https://a.example.com/%E6%98%9F",Publishing.own(p,Publishing.progress(ready.put("publishId","pub_1"))).getString("url"));
        assertEquals("a fragment too","https://a.example.com/#%E6%98%9F",Publishing.progress(new JSONObject().put("url","https://a.example.com/#星")).getString("url"));
    }
    @Test public void unfinishedOrOtherChannelsCardsAreLeftOut()throws Exception {
        assertNull(Publishing.of(entry("pending").put("streaming",true)));assertNull(Publishing.of(entry("pending").put("isStreaming",true)));
        JSONObject elsewhere=entry("pending");elsewhere.getJSONObject("message").put("channel","slack");assertNull(Publishing.of(elsewhere));
    }
    @Test public void refusalsSayWhatToDo()throws Exception {
        // AppPublishRefusalDetail {reason}: field 1, one number.
        assertEquals("terms_not_accepted",refused(400,"CBU=").refusal.publish);assertEquals("agent_archived",refused(400,"CCg").refusal.publish);
        assertEquals("",refused(400,"CGQ=").refusal.publish);assertEquals("",refused(400,"!!").refusal.publish);
        GrokCore.Failure terms=Publishing.problem(refused(400,"CBU="));assertEquals(Publishing.ELSEWHERE,terms.code);assertTrue(terms.getMessage().contains("terms"));
        GrokCore.Failure decided=Publishing.problem(refused(400,"CAI="));assertEquals(Publishing.STALE,decided.code);
        GrokCore.Failure soon=Publishing.problem(refused(400,"CAU="));assertEquals("the buttons stay","",soon.code);
        GrokCore.Failure lost=Publishing.problem(new GrokCore.Failure("Grok connection failed.",false));
        assertFalse("may have landed",lost.rejected);assertEquals("read again, never sent again",Publishing.STALE,lost.code);assertEquals(Publishing.UNSURE,lost.getMessage());
        assertEquals(Publishing.FAILED,Publishing.problem(refused(400,"CA0=")).getMessage());
    }
    static JSONObject terms()throws Exception {
        return new JSONObject().put("type","app_publish").put("version","2026-01").put("sha256","5eec627c69c0f4f9abc4f074415d9b9b1198e7c9fe55a1a06f877adeb705359c").put("markdown","# Terms\n\nBe nice.").put("coversTeam",false);
    }
    @Test public void completeTermsCanBeAgreedOnTheWatchAndIncompleteOnesStayOnThePhone()throws Exception {
        JSONObject card=Publishing.of(entry("pending"));
        JSONObject withTerms=Publishing.proposal(proposal().put("terms",terms()));
        assertTrue(Publishing.hasTerms(withTerms));assertFalse(withTerms.has("phone"));
        assertEquals("ask",Publishing.state(card,withTerms,null));
        assertEquals("app_publish",withTerms.getJSONObject("terms").getString("type"));
        assertEquals("2026-01",withTerms.getJSONObject("terms").getString("version"));
        assertEquals("5eec627c69c0f4f9abc4f074415d9b9b1198e7c9fe55a1a06f877adeb705359c",withTerms.getJSONObject("terms").getString("sha256"));
        assertEquals("# Terms\n\nBe nice.",withTerms.getJSONObject("terms").getString("markdown"));
        assertFalse(withTerms.getJSONObject("terms").getBoolean("coversTeam"));
        assertEquals("",Publishing.termsForTeam(withTerms));

        // Team coverage copy and agree button labels for every audience.
        JSONObject teamCovered=Publishing.proposal(proposal().put("visibility","APP_VISIBILITY_TEAM").put("teamName","Acme").put("terms",terms().put("coversTeam",true)));
        assertEquals("You're agreeing on behalf of Acme, so your teammates won't need to",Publishing.termsForTeam(teamCovered));
        assertEquals("Agree and publish to team",Publishing.agreePublishLabel(teamCovered));
        JSONObject namelessTeam=Publishing.proposal(proposal().put("visibility","APP_VISIBILITY_TEAM").put("terms",terms().put("coversTeam",true)));
        assertEquals("You're agreeing on behalf of your team, so your teammates won't need to",Publishing.termsForTeam(namelessTeam));
        assertEquals("Agree and publish privately",Publishing.agreePublishLabel(withTerms));
        assertEquals("Agree and publish publicly",Publishing.agreePublishLabel(Publishing.proposal(proposal().put("visibility","APP_VISIBILITY_PUBLIC"))));
        assertEquals("Agree and publish to organization",Publishing.agreePublishLabel(new JSONObject().put("visibility","organization")));

        // Each missing, empty or whitespace-only field leaves the proposal on the phone.
        for(String field:new String[]{"type","version","sha256","markdown"}){
            JSONObject missing=terms();missing.remove(field);
            for(JSONObject bad:new JSONObject[]{missing,terms().put(field,""),terms().put(field,"   ")}){
                JSONObject read=Publishing.proposal(proposal().put("terms",bad));
                assertFalse(field,Publishing.hasTerms(read));
                assertEquals(field,"phone",Publishing.state(card,read,null));
                assertEquals(field,"Agree to the terms on your phone to publish",read.getString("phone"));
                try{Publishing.confirmBody(read,true);fail(field);}catch(GrokCore.Failure elsewhere){assertEquals(Publishing.ELSEWHERE,elsewhere.code);}
            }
        }

        // Other phone-only reasons still win when complete terms are present.
        JSONObject blocked=Publishing.proposal(proposal().put("terms",terms()).put("review",new JSONObject().put("state","PUBLISH_REVIEW_STATE_BLOCKED")));
        assertEquals("phone",Publishing.state(card,blocked,null));
        assertEquals("The security review blocked this publish",blocked.getString("phone"));
        try{Publishing.confirmBody(blocked,true);fail("blocked");}catch(GrokCore.Failure elsewhere){assertEquals(Publishing.ELSEWHERE,elsewhere.code);}

        JSONObject failed=Publishing.proposal(proposal().put("terms",terms()).put("review",new JSONObject().put("state","PUBLISH_REVIEW_STATE_FAILED")));
        assertEquals("phone",Publishing.state(card,failed,null));
        assertEquals("The security review couldn't finish. Answer on your phone",failed.getString("phone"));

        JSONObject withheld=Publishing.proposal(proposal().put("terms",terms()).put("visibility","APP_VISIBILITY_PUBLIC").put("publicVisibilityWithheld",true));
        assertEquals("phone",Publishing.state(card,withheld,null));

        JSONObject offUpdate=Publishing.reaching(Publishing.proposal(proposal().put("kind","PUBLISH_PROPOSAL_KIND_UPDATE").put("terms",terms())),apps(app("PRIVATE").put("disabledByCursor",new JSONObject().put("reason",""))));
        assertEquals("phone",Publishing.state(card,offUpdate,null));
        assertTrue(offUpdate.getString("phone").contains("turned off"));
    }
    @Test public void confirmBodyRequiresExplicitAgreementForTerms()throws Exception {
        JSONObject createWithTerms=Publishing.proposal(proposal().put("terms",terms()));
        try{Publishing.confirmBody(createWithTerms,false);fail("must refuse without agreement");}
        catch(GrokCore.Failure refused){assertTrue(refused.rejected);}

        JSONObject sentCreate=Publishing.confirmBody(createWithTerms,true);
        assertEquals(4,sentCreate.length());
        assertEquals("pp_1",sentCreate.getString("proposalId"));
        assertEquals("grok_bot",sentCreate.getString("via"));
        assertEquals("APP_VISIBILITY_PRIVATE",sentCreate.getString("visibility"));
        JSONObject accepted=sentCreate.getJSONObject("acceptedTerms");
        assertEquals(3,accepted.length());
        assertEquals("app_publish",accepted.getString("type"));
        assertEquals("2026-01",accepted.getString("version"));
        assertEquals("5eec627c69c0f4f9abc4f074415d9b9b1198e7c9fe55a1a06f877adeb705359c",accepted.getString("sha256"));

        JSONObject updateWithTerms=Publishing.reaching(Publishing.proposal(proposal().put("kind","PUBLISH_PROPOSAL_KIND_UPDATE").put("terms",terms())),apps(app("PUBLIC")));
        try{Publishing.confirmBody(updateWithTerms,false);fail("update must also refuse without agreement");}
        catch(GrokCore.Failure refused){assertTrue(refused.rejected);}

        JSONObject sentUpdate=Publishing.confirmBody(updateWithTerms,true);
        assertEquals(3,sentUpdate.length());
        assertFalse("update never sends visibility",sentUpdate.has("visibility"));
        assertEquals("pp_1",sentUpdate.getString("proposalId"));
        assertEquals("grok_bot",sentUpdate.getString("via"));
        JSONObject acceptedUpdate=sentUpdate.getJSONObject("acceptedTerms");
        assertEquals(3,acceptedUpdate.length());
        assertEquals("app_publish",acceptedUpdate.getString("type"));
        assertEquals("2026-01",acceptedUpdate.getString("version"));
        assertEquals("5eec627c69c0f4f9abc4f074415d9b9b1198e7c9fe55a1a06f877adeb705359c",acceptedUpdate.getString("sha256"));

        // Without terms, acceptedTerms is never added even if agreedToTerms is true.
        JSONObject noTerms=Publishing.proposal(proposal());
        assertFalse(Publishing.confirmBody(noTerms,false).has("acceptedTerms"));
        assertFalse(Publishing.confirmBody(noTerms,true).has("acceptedTerms"));
    }
    @Test public void unchangedDetectsChangedAddedAndRemovedTerms()throws Exception {
        JSONObject without=Publishing.proposal(proposal());
        JSONObject with=Publishing.proposal(proposal().put("terms",terms()));
        assertTrue(Publishing.unchanged(with,Publishing.proposal(proposal().put("terms",terms()))));
        assertFalse("added terms",Publishing.unchanged(without,with));
        assertFalse("removed terms (e.g. teammate already accepted)",Publishing.unchanged(with,without));
        for(JSONObject changed:new JSONObject[]{
            terms().put("type","other"),
            terms().put("version","2026-02"),
            terms().put("sha256","def456"),
            terms().put("markdown","# Terms\n\nChanged.").put("sha256","ecc6c1a7430febe8e2e36dbdce9ae81cc59f4169fe439ee6f941135e537d3cd3"),
            terms().put("coversTeam",true)
        })assertFalse(changed.toString(),Publishing.unchanged(with,Publishing.proposal(proposal().put("terms",changed))));
    }
    @Test public void aWaitingWatchIsAlertedAndTheChatHearsOfChanges()throws Exception {
        JSONObject seen=BotEvents.entry(entry("pending"));assertEquals("pending",seen.getJSONObject("publish").getString("status"));assertEquals("Publish Orbit clock?",seen.getJSONObject("publish").getString("line"));
        assertFalse("never the ids an answer needs",seen.toString().contains("pp_1"));assertFalse(seen.toString().contains("bc-1"));
    }
    @Test public void agreeingNamesTheProposalsTeamNotTheLiveApps()throws Exception {
        JSONObject update=proposal().put("kind","PUBLISH_PROPOSAL_KIND_UPDATE").put("teamName","Acme").put("terms",terms().put("coversTeam",true));
        JSONObject shown=Publishing.reaching(Publishing.proposal(update),apps(app("TEAM").put("teamName","Beta")));
        assertEquals("You're agreeing on behalf of Acme, so your teammates won't need to",Publishing.termsForTeam(shown));
        assertEquals("Everyone at Beta can open it",Publishing.audience(shown));
        JSONObject moved=Publishing.reaching(Publishing.proposal(new JSONObject(update.toString()).put("teamName","Other")),apps(app("TEAM").put("teamName","Beta")));
        assertFalse(Publishing.unchanged(shown,moved));
        // Another team of the same name, while the live app stays with its own.
        JSONObject first=Publishing.reaching(Publishing.proposal(new JSONObject(update.toString()).put("teamId","7")),apps(app("TEAM").put("teamId","9"))),second=Publishing.reaching(Publishing.proposal(new JSONObject(update.toString()).put("teamId","8")),apps(app("TEAM").put("teamId","9")));
        assertFalse(Publishing.unchanged(first,second));assertTrue(Publishing.unchanged(first,first));
        assertFalse("another folder's app",Publishing.unchanged(Publishing.proposal(proposal()),Publishing.proposal(proposal().put("projectDir","/workspace/unrelated"))));
        assertFalse(Publishing.unchanged(Publishing.proposal(proposal().put("teamId","team-a")),Publishing.proposal(proposal().put("teamId","team-b"))));
        for(String key:new String[]{"declaresDatabase","previewOnly","publicVisibilityWithheld"})assertEquals(key,"Answer on your phone",Publishing.proposal(proposal().put(key,1)).getString("phone"));
        assertEquals("Answer on your phone",Publishing.reaching(update(),apps(app("TEAM").put("openToOrganization",1))).getString("phone"));
        assertEquals("whom it binds must be plain","Agree to the terms on your phone to publish",Publishing.proposal(proposal().put("terms",terms().put("coversTeam",1))).getString("phone"));
    }
    @Test public void termsInAnyOtherShapeStayOnThePhone()throws Exception {
        for(Object odd:new Object[]{new org.json.JSONArray(),"terms",true,7}){JSONObject read=Publishing.proposal(proposal().put("terms",odd));
            assertEquals(String.valueOf(odd),"Agree to the terms on your phone to publish",read.getString("phone"));
            try{Publishing.confirmBody(read,true);fail("nothing may be sent");}catch(GrokCore.Failure expected){assertEquals(Publishing.ELSEWHERE,expected.code);}}
        assertFalse(Publishing.proposal(proposal().put("terms",JSONObject.NULL)).has("phone"));
        assertEquals("a checksum of some other text","Agree to the terms on your phone to publish",Publishing.proposal(proposal().put("terms",terms().put("markdown","# Terms\n\nChanged."))).getString("phone"));
    }
}
