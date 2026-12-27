package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;
import static org.junit.Assert.*;

public class ChatTimelineTest {
    private static final ZoneId UTC=ZoneId.of("UTC");

    @Test public void timeLineAppearsOnFirstMessage15MinGapOrNewDay(){
        long base=ZonedDateTime.of(2026,12,27,14,0,0,0,UTC).toInstant().toEpochMilli();
        assertTrue("first message gets a time line",ChatTimeline.needsTimeLine(0,base,UTC));
        assertFalse("14 min later stays in same group",ChatTimeline.needsTimeLine(base,base+14*60_000L,UTC));
        assertTrue("15 min gap opens new group",ChatTimeline.needsTimeLine(base,base+15*60_000L,UTC));
        long late=ZonedDateTime.of(2026,12,27,23,58,0,0,UTC).toInstant().toEpochMilli();
        long afterMidnight=ZonedDateTime.of(2026,12,28,0,2,0,0,UTC).toInstant().toEpochMilli();
        assertTrue("new local day opens new group even 4 min later",ChatTimeline.needsTimeLine(late,afterMidnight,UTC));
        assertFalse("missing timestamp never adds a line",ChatTimeline.needsTimeLine(base,0,UTC));
    }

    @Test public void formatsTodayYesterdayAndOlderDates(){
        long now=ZonedDateTime.of(2026,12,27,16,30,0,0,UTC).toInstant().toEpochMilli();
        long today=ZonedDateTime.of(2026,12,27,14,5,0,0,UTC).toInstant().toEpochMilli();
        long yesterday=ZonedDateTime.of(2026,12,26,9,15,0,0,UTC).toInstant().toEpochMilli();
        long earlier=ZonedDateTime.of(2026,12,20,8,0,0,0,UTC).toInstant().toEpochMilli();
        long lastYear=ZonedDateTime.of(2025,11,5,19,45,0,0,UTC).toInstant().toEpochMilli();
        assertEquals("Today 14:05",ChatTimeline.format(today,now,UTC,Locale.US,true,"Today","Yesterday"));
        assertEquals("Today 2:05 PM",ChatTimeline.format(today,now,UTC,Locale.US,false,"Today","Yesterday"));
        assertEquals("Yesterday 09:15",ChatTimeline.format(yesterday,now,UTC,Locale.US,true,"Today","Yesterday"));
        assertEquals("Dec 20 08:00",ChatTimeline.format(earlier,now,UTC,Locale.US,true,"Today","Yesterday"));
        assertEquals("Nov 5, 2025 19:45",ChatTimeline.format(lastYear,now,UTC,Locale.US,true,"Today","Yesterday"));
    }

    @Test public void findsFirstUnreadMessageByLastViewedOrCount()throws Exception {
        JSONArray entries=new JSONArray()
            .put(new JSONObject().put("id","1").put("role","user").put("atMs",1000))
            .put(new JSONObject().put("id","2").put("role","assistant").put("atMs",2000))
            .put(new JSONObject().put("id","3").put("role","user").put("atMs",3000))
            .put(new JSONObject().put("id","4").put("role","assistant").put("atMs",4000))
            .put(new JSONObject().put("id","5").put("role","assistant").put("atMs",5000));
        assertEquals(-1,ChatTimeline.firstUnreadIndex(entries,0,0,false));
        assertEquals("by lastViewedAtMs",3,ChatTimeline.firstUnreadIndex(entries,2500,2,true));
        assertEquals("by unreadCount=2",3,ChatTimeline.firstUnreadIndex(entries,0,2,true));
        assertEquals("by unreadCount=1",4,ChatTimeline.firstUnreadIndex(entries,0,1,true));
        assertEquals("by hasUnread fallback",4,ChatTimeline.firstUnreadIndex(entries,0,0,true));
    }

    @Test public void breakFlagsMatchChronologicalGaps()throws Exception {
        long t0=ZonedDateTime.of(2026,12,27,10,0,0,0,UTC).toInstant().toEpochMilli();
        JSONArray entries=new JSONArray()
            .put(new JSONObject().put("id","a").put("atMs",t0))
            .put(new JSONObject().put("id","b").put("atMs",t0+60_000L))
            .put(new JSONObject().put("id","c").put("atMs",t0+20*60_000L));
        boolean[] breaks=ChatTimeline.timeLineBreaks(entries,UTC);
        assertArrayEquals(new boolean[]{true,false,true},breaks);
    }
}
