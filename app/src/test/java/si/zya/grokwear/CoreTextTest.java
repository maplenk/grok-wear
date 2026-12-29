package si.zya.grokwear;

import static org.junit.Assert.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.*;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.*;

public class CoreTextTest {
    private static File main(String path){File file=new File("src/main/"+path);return file.exists()?file:new File("app/src/main/"+path);}
    /** core_messages as the watch reads it in English: each @string reference looked up, escapes undone. */
    private static String[] english()throws Exception {
        Map<String,String> strings=new HashMap<>();List<String> listed=new ArrayList<>();
        for(String name:new String[]{"strings.xml","core_messages.xml"}){
            Element root=DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(main("res/values/"+name)).getDocumentElement();
            NodeList all=root.getElementsByTagName("string");
            for(int i=0;i<all.getLength();i++){Element s=(Element)all.item(i);strings.put(s.getAttribute("name"),s.getTextContent().replace("\\'","'").replace("\\\"","\"").replace("\\n","\n"));}
            NodeList arrays=root.getElementsByTagName("string-array");
            for(int i=0;i<arrays.getLength();i++){Element array=(Element)arrays.item(i);if(!array.getAttribute("name").equals("core_messages"))continue;
                NodeList items=array.getElementsByTagName("item");for(int j=0;j<items.getLength();j++)listed.add(items.item(j).getTextContent().replace("@string/",""));}
        }
        String[] out=new String[listed.size()];
        for(int i=0;i<out.length;i++){out[i]=strings.get(listed.get(i));assertNotNull(listed.get(i),out[i]);}
        assertEquals("no entry twice",out.length,new HashSet<>(Arrays.asList(out)).size());
        return out;
    }
    /** The same list in a made-up language that keeps each value but swaps the order of two. */
    private static CoreText translated()throws Exception {
        String[] english=english(),shown=new String[english.length];
        for(int i=0;i<shown.length;i++)shown[i]="["+english[i].replace("%1$s","%9$s").replace("%2$s","%1$s").replace("%9$s","%2$s")+"]";
        for(int i=0;i<shown.length;i++)if(!english[i].contains("%2$s"))shown[i]="["+english[i]+"]";
        return new CoreText(english,shown);
    }

    @Test public void messagesKeepTheirValuesInTheTranslationsOrder()throws Exception {
        CoreText text=new CoreText(new String[]{"Denied","Call %1$s?","Use %1$s tool %2$s for %3$s","Use %1$s tool %2$s"},
            new String[]{"Nee","%1$s bellen?","Voor %3$s: %2$s van %1$s","%2$s van %1$s"});
        assertEquals("Nee",text.show("Denied"));
        assertEquals("$1 \\ Bob bellen?",text.show("Call $1 \\ Bob?"));
        assertEquals("Voor inbox: search van Mail",text.show("Use Mail tool search for inbox"));
        assertEquals("search van Mail",text.show("Use Mail tool search"));
        assertEquals("Grok's own words","Something else",text.show("Something else"));
        assertEquals("",text.show(""));assertNull(text.show(null));
    }
    @Test public void englishComesBackUnchanged()throws Exception {
        String[] english=english();CoreText text=new CoreText(english,english);
        for(String message:english){String sample=message.replace("%1$s","Main Bot").replace("%2$s","Tue").replace("%3$s","a file");assertEquals(sample,text.show(sample));}
    }
    /** A message added to the core without an entry would stay English on a translated watch. */
    @Test public void everyMessageTheCoreWritesHasATranslationEntry()throws Exception {
        CoreText text=translated();
        // Never on screen: debug-only, the log's stream errors, or checks on data that only this app and Grok exchange.
        List<String> hidden=Arrays.asList("Debug only.","Live updates ","Grok returned ","Unsupported ","Invalid ","Unrecognized ","Too many Grok routing headers.",
            "Unexpected client version.","This Grok ","This startup ","This history operation ","Only the end-of-call handoff ","Grok request is too large.","History ",
            "Bot list format ","Grok Bot changed. Nothing was synced.","Voice history belongs ","This call already has ","Call belongs ","Call transcript ","Grok account changed. Nothing else ",
            "Watch history storage ");
        // The first argument of a failure: one literal, or a literal, one value and the rest of the sentence.
        Pattern thrown=Pattern.compile("(?:Failure|failure|fail|lineLost)\\(\"((?:[^\"\\\\]|\\\\.)* (?:[^\"\\\\]|\\\\.)*)\"(?:\\+[^\"]{1,60}\\+\"((?:[^\"\\\\]|\\\\.)*)\")?");
        int checked=0;List<String> missing=new ArrayList<>();
        for(File file:Objects.requireNonNull(main("java/si/zya/grokwear").listFiles())){
            Matcher found=thrown.matcher(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
            while(found.find()){String message=found.group(1)+(found.group(2)==null?"":"503"+found.group(2));checked++;
                if(text.show(message).equals(message)&&hidden.stream().noneMatch(message::startsWith))missing.add(file.getName()+": "+message);}
        }
        assertTrue("found the messages: "+checked,checked>120);assertEquals(Collections.emptyList(),missing);
    }
    @Test public void cardAndRefusalWordsHaveTranslationEntries()throws Exception {
        CoreText text=translated();List<String> said=new ArrayList<>();
        for(String kind:new String[]{"phone_call","phone_call_context","phone_call_terms","email_inbox_claim","shell","mcp","mcp_elicitation"})
            for(String status:new String[]{"pending","approved","always","denied","expired","closed"}){
                org.json.JSONObject approval=new org.json.JSONObject().put("kind",kind).put("status",status);
                said.add(Approvals.headline(approval,"Main Bot"));said.add(Approvals.headline(approval.put("local",true).put("destination","Luigi"),""));
                said.add(Approvals.settled(approval));said.add(Approvals.elsewhere(approval));
                String[] choices=Approvals.choices(approval);if(choices!=null)said.addAll(Arrays.asList(choices));}
        for(String state:new String[]{"sent","skipped","timed_out","ended","closed"})said.add(CallQuestions.settled(state));
        org.json.JSONObject nobody=new org.json.JSONObject();said.add(CallQuestions.asking(nobody));said.add(CallQuestions.asking(new org.json.JSONObject().put("askedBy","Luigi")));
        said.add(CallQuestions.remaining(60_000,0));said.add(CallQuestions.placeholder(nobody,"Main Bot"));said.add(CallQuestions.FAILED);said.add(Widgets.FAILED);
        said.add(PhoneCalls.failed(true));said.add(PhoneCalls.failed(false));said.add(BotEvents.Waits.USAGE_TITLE);said.add(BotEvents.Waits.USAGE_TEXT);
        for(org.json.JSONObject call:new org.json.JSONObject[]{new org.json.JSONObject().put("status","ended"),new org.json.JSONObject().put("status","ended").put("outcome","no_answer"),
            new org.json.JSONObject().put("status","ended").put("outcome","failed"),new org.json.JSONObject().put("status","ended").put("durationMs",61_000),
            new org.json.JSONObject().put("status","ended").put("endReason","handed_off"),new org.json.JSONObject().put("status","dialing").put("label","Luigi")}){
            said.add(PhoneCalls.headline(call,"Main Bot"));for(String pending:new String[]{"","hangup","transfer"})said.add(PhoneCalls.status(call,pending));}
        org.json.JSONObject app=new org.json.JSONObject().put("slug","orbit-clock"),shown=new org.json.JSONObject().put("phone","Agree to the terms on your phone to publish");
        said.add(Publishing.headline(app,null));said.add(Publishing.headline(app,new org.json.JSONObject().put("update",true)));said.add(Publishing.name(new org.json.JSONObject()));said.add(Publishing.FAILED);said.add(Publishing.UNSURE);
        for(String state:new String[]{"checking","phone","publishing","live","published","failed","off","dismissed","closed"})said.add(Publishing.line(state,app,shown));
        for(String who:new String[]{"private","team","organization","public"})for(boolean update:new boolean[]{false,true}){org.json.JSONObject to=new org.json.JSONObject().put("visibility",who).put("update",update).put("team",update?"Acme":"");said.add(Publishing.audience(to));said.add(Publishing.publishLabel(to));said.add(Publishing.agreePublishLabel(to));}
        said.add(Publishing.termsForTeam(new org.json.JSONObject().put("terms",new org.json.JSONObject().put("coversTeam",true).put("team","Acme"))));
        said.add(Publishing.termsForTeam(new org.json.JSONObject().put("terms",new org.json.JSONObject().put("coversTeam",true))));
        said.add(Publishing.CHANGED);said.add(Publishing.AGAIN);
        said.addAll(Publishing.conditions(new org.json.JSONObject().put("network","Acme").put("database",true)));
        {Matcher found=Pattern.compile("(?:because\\(failure,|phone=)\"([^\"]+)\"").matcher(Files.readString(main("java/si/zya/grokwear/Publishing.java").toPath()));int before=said.size();while(found.find())said.add(found.group(1));assertTrue(said.size()>before+8);}
        for(String hint:new String[]{"SAND_CLIENT_UPDATE_REQUIRED","USER_BLOCKED"})assertTrue(hint,Files.readString(main("java/si/zya/grokwear/ServiceRefusal.java").toPath()).contains(hint));
        // The refusal and access classes only return sentences from their switches.
        for(String file:new String[]{"ServiceRefusal.java","SandAccess.java"}){
            Matcher found=Pattern.compile("return \"([A-Z][^\"]* [^\"]*\\.)\"").matcher(Files.readString(main("java/si/zya/grokwear/"+file).toPath()));int before=said.size();
            while(found.find())said.add(found.group(1));assertTrue(file,said.size()>before+8);}
        java.time.ZoneId utc=java.time.ZoneId.of("UTC");for(long hours:new long[]{1,50,400})said.add(UsageTrays.resetLine(hours*3_600_000L,0,utc,Locale.ENGLISH,false));
        List<String> missing=new ArrayList<>();for(String line:said)if(line!=null&&text.show(line).equals(line))missing.add(line);
        assertEquals(Collections.emptyList(),missing);
    }
}
