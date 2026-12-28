package si.zya.grokwear;

import org.json.*;
import org.junit.Test;
import java.nio.file.*;
import static org.junit.Assert.*;

public class AvatarClipsTest {
    @Test public void clipExpressionsSwapWithTheLidsClosed()throws Exception {
        Path file=Paths.get("src/main/assets/bot-avatar.json");if(!Files.exists(file))file=Paths.get("app/src/main/assets/bot-avatar.json");
        JSONArray clips=new JSONObject(new String(Files.readAllBytes(file),java.nio.charset.StandardCharsets.UTF_8)).getJSONObject("timings").getJSONArray("clips");
        JSONObject eyes=new JSONObject(new String(Files.readAllBytes(file),java.nio.charset.StandardCharsets.UTF_8)).getJSONObject("shapes").getJSONObject("blob").getJSONObject("eyes");
        AvatarMotion working=null;
        for(int i=0;i<clips.length();i++){AvatarMotion m=new AvatarMotion(clips.getJSONObject(i));
            for(int j=1;j<m.moodTimes.length;j++)assertTrue("ordered",m.moodTimes[j]>=m.moodTimes[j-1]);
            for(String mood:m.moods)assertTrue(mood,eyes.has(mood));
            if(clips.getJSONObject(i).getString("name").equals("Working_B"))working=m;}
        assertNotNull(working);
        assertEquals("inspecting",working.mood(0,"inspecting"));
        assertEquals("inspecting",working.mood(1,"neutral"));
        assertEquals("surprised",working.mood(working.moodTimes[1],"neutral"));
        assertEquals(working.moods[working.moods.length-1],working.mood(working.duration,"neutral"));
        double change=working.moodTimes[0];
        assertEquals(1,working.moodLids(change),1e-9);assertEquals(0,working.moodLids(change+AvatarMotion.MOOD_HALF+.01),0);assertTrue(working.moodLids(change-.07)>.4);
    }
}
