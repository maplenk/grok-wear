package si.zya.grokwear;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

/** A Bot without a saved look gets the one Grok Bot picks from its id. Expected values come from running Grok Bot desktop 1.15.1's own functions. */
public final class DealtLookTest {
    @Test public void picksTheSameLookAsGrokBot(){
        String[][] expected={
            {"","hex","blue"},
            {"a","wedge","blue"},
            {"bot-1","squircle","violet"},
            {"bot-2","tablet","magenta"},
            {"agent_01HZX","teardrop","gray"},
            {"7f3c2a10-5b1e-4c55-9d0a-2b7f3f6a9e11","tablet","brown"},
            {"0b9d2f6e-aaaa-4bbb-8ccc-1234567890ab","tablet","green"},
            {"ffffffff-ffff-4fff-bfff-ffffffffffff","blob","green"},
            {"नमस्ते","teardrop","orange"},
            {"😀-bot","teardrop","magenta"}};
        for(String[] e:expected){assertEquals("shape of "+e[0],e[1],AvatarPolicy.dealtShape(e[0]));assertEquals("color of "+e[0],e[2],AvatarPolicy.dealtColor(e[0]));}
    }
    @Test public void aSavedLookWinsAndEachHalfFallsBackAlone()throws Exception {
        JSONObject bot=new JSONObject().put("id","bot-1").put("avatarShape","star").put("avatarColor","red");
        assertEquals("star",AvatarPolicy.shape(bot));assertEquals("red",AvatarPolicy.color(bot));
        bot.remove("avatarShape");assertEquals("squircle",AvatarPolicy.shape(bot));assertEquals("red",AvatarPolicy.color(bot));
        bot.put("avatarShape","star").put("avatarColor","teal");assertEquals("star",AvatarPolicy.shape(bot));assertEquals("violet",AvatarPolicy.color(bot));
    }
    @Test public void theOldLemonNameMeansYellow()throws Exception {
        assertEquals("yellow",AvatarPolicy.savedColor("lemon"));
        assertEquals("yellow",GrokCore.rosterRow(new JSONObject().put("id","bot-1").put("name","B").put("avatarColor","lemon"),0).getString("avatarColor"));
    }
    @Test public void everyDealtLookCanBeDrawn(){
        for(int i=0;i<500;i++){assertTrue(AvatarPolicy.validShape(AvatarPolicy.dealtShape("bot-"+i)));String c=AvatarPolicy.dealtColor("bot-"+i);assertTrue(AvatarPolicy.validColor(c));assertNotEquals("black",c);}
    }
}
