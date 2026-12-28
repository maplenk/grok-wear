package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Pure rules for chat time lines (15-minute gap or new local day, "Today 14:05" / "Yesterday 14:05")
 * and locating the first unread message for the "New messages" divider, matching Grok Bot.
 */
final class ChatTimeline {
    private ChatTimeline(){}
    /** Gap after which a new time line appears between consecutive messages (15 minutes). */
    static final long GAP_MS=15*60_000L;

    static boolean sameDay(long aMs,long bMs,ZoneId zone){
        LocalDate a=Instant.ofEpochMilli(aMs).atZone(zone).toLocalDate();
        LocalDate b=Instant.ofEpochMilli(bMs).atZone(zone).toLocalDate();
        return a.equals(b);
    }

    /** True when a message at curMs should open a new time group after prevMs (<= 0 means first message). */
    static boolean needsTimeLine(long prevMs,long curMs,ZoneId zone){
        if(curMs<=0)return false;
        if(prevMs<=0)return true;
        return Math.abs(curMs-prevMs)>=GAP_MS||!sameDay(prevMs,curMs,zone);
    }

    /** Chronological break flags on entries[0..n-1]: true at index i means a time line belongs before entry i. */
    static boolean[] timeLineBreaks(JSONArray entries,ZoneId zone){
        int n=entries==null?0:entries.length();
        boolean[] out=new boolean[n];
        long prev=0;
        for(int i=0;i<n;i++){
            JSONObject e=entries.optJSONObject(i);
            long at=e==null?0:e.optLong("atMs",0);
            if(at>0){
                out[i]=needsTimeLine(prev,at,zone);
                prev=at;
            }
        }
        return out;
    }

    /** Formats a chat time line like Grok Bot: "Today 14:05", "Yesterday 14:05", "Dec 24 14:05", or "Dec 24, 2025 14:05". */
    static String format(long atMs,long nowMs,ZoneId zone,Locale locale,boolean is24Hour,String todayWord,String yesterdayWord){
        if(atMs<=0)return "";
        ZonedDateTime then=Instant.ofEpochMilli(atMs).atZone(zone);
        ZonedDateTime now=Instant.ofEpochMilli(nowMs).atZone(zone);
        String time=DateTimeFormatter.ofPattern(is24Hour?"HH:mm":"h:mm a",locale).format(then);
        LocalDate thenDate=then.toLocalDate(),nowDate=now.toLocalDate();
        if(thenDate.equals(nowDate))return todayWord+" "+time;
        if(thenDate.equals(nowDate.minusDays(1)))return yesterdayWord+" "+time;
        String datePattern=thenDate.getYear()==nowDate.getYear()?"MMM d":"MMM d, yyyy";
        return DateTimeFormatter.ofPattern(datePattern,locale).format(then)+" "+time;
    }

    /**
     * Index in chronological entries[0..n-1] of the first unread non-user entry, or -1 when there is no
     * unread divider to show. Uses lastViewedAtMs when available, falling back to unreadCount / hasUnread.
     */
    static int firstUnreadIndex(JSONArray entries,long lastViewedAtMs,int unreadCount,boolean hasUnread){
        if(entries==null||entries.length()==0)return -1;
        if(!hasUnread&&unreadCount<=0)return -1;
        int n=entries.length();
        if(lastViewedAtMs>0){
            for(int i=0;i<n;i++){
                JSONObject e=entries.optJSONObject(i);
                if(e!=null&&!"user".equals(e.optString("role"))&&e.optLong("atMs",0)>lastViewedAtMs)return i;
            }
        }
        if(unreadCount>0){
            int seen=0,first=-1;
            for(int i=n-1;i>=0&&seen<unreadCount;i--){
                JSONObject e=entries.optJSONObject(i);
                if(e!=null&&!"user".equals(e.optString("role"))){first=i;seen++;}
            }
            return first;
        }
        for(int i=n-1;i>=0;i--){
            JSONObject e=entries.optJSONObject(i);
            if(e!=null&&!"user".equals(e.optString("role")))return i;
        }
        return -1;
    }
}
