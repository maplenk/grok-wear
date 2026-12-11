package si.zya.grokwear;

import org.json.*;
import org.junit.Test;
import java.nio.file.*;
import static org.junit.Assert.*;

public class FaceStageTest {
    // Pixel Watch 1–3 and Galaxy Watch screens run from about 192 to 240 dp across.
    private static final float[] RADII={96,102,114,120};
    private static float distance(float ax,float ay,float bx,float by){return (float)Math.hypot(ax-bx,ay-by);}

    @Test public void controlsStayInsideTheCircleAndClearOfEachOther(){
        for(float r:RADII)for(boolean right:new boolean[]{false,true}){
            float[] b=FaceStage.button(r,right);
            assertTrue("bezel "+r,distance(b[0],b[1],r,r)+FaceStage.BUTTON/2<=r-4);
            assertTrue("lower half "+r,b[1]>r);
        }
        for(float r:RADII){float[] left=FaceStage.button(r,false),right=FaceStage.button(r,true);assertTrue(distance(left[0],left[1],right[0],right[1])>FaceStage.BUTTON+40);}
    }
    @Test public void faceIsLargeClearsTheClockAndNeverMeetsTheControls(){
        for(float r:RADII){
            float cy=FaceStage.faceCenterY(r),fr=FaceStage.faceRadius(r);
            assertTrue("half the screen or more "+r,2*fr>=r*.95f);
            assertTrue("never above BODY",fr<=r*FaceStage.BODY+1e-4);
            // At its largest in a clip, the body still clears the clock.
            assertTrue("below the clock "+r,cy-fr*FaceStage.GROWN>=26);
            for(boolean right:new boolean[]{false,true}){float[] b=FaceStage.button(r,right);
                assertTrue("clear of the controls "+r,distance(b[0],b[1],r,cy)-FaceStage.BUTTON/2-fr*FaceStage.GROWN>=FaceStage.GAP-1e-3);}
        }
        // Pixel Watch 3 45 mm and larger screens get the full BODY.
        assertEquals(109.5f*FaceStage.BODY,FaceStage.faceRadius(109.5f),1e-3);
    }
    @Test public void statusArcHasRoomForANameAndTimer(){
        // "Main Bot · 0:42" at 13 sp is about 100 dp; longer muted or time-limit lines ellipsize on the smallest screens.
        for(float r:RADII)assertTrue("room "+r,FaceStage.labelRoom(r,r-12)>=(r<100?130:140));
        for(float r:RADII)assertEquals(FaceStage.faceRadius(r)/r/FaceStage.ART,FaceStage.fill(r),1e-6);
    }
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
