package si.zya.grokwear;

import java.util.ArrayList;
import java.util.List;

/**
 * The call's conversation as captions, turn by turn, from the call's latest caption alone (VoiceService's snapshots).
 * A Bot turn shows only as far as playback has got (captionLine), and never goes back.
 */
final class CaptionLog {
    static final int MAX=40;
    static final class Line{
        final int id;final boolean user;private String text;private int heard;private boolean cut;
        private Line(int id,boolean user,String text){this.id=id;this.user=user;this.text=text;}
        private String shownFor;private int shownHeard;private String shown;
        /** What has been said so far, without markdown. Worked out once per change, as snapshots come many times a second. */
        String display(){
            if(shown==null||heard!=shownHeard||!text.equals(shownFor)){shownFor=text;shownHeard=heard;shown=MessageText.plain(text.substring(0,heard)).replace("**","");}
            return shown;
        }
    }
    private final List<Line> lines=new ArrayList<>();private int ids;private boolean over;
    List<Line> lines(){return lines;}
    boolean botSpoke(){for(Line line:lines)if(!line.user)return true;return false;}
    void clear(){lines.clear();over=false;}
    /** The caller's turn ended with no answer, so what they say next is a new one. */
    void turnOver(){over=true;}
    /** The Bot was interrupted: its turn stays as far as it got. */
    void cut(){Line last=last();if(last!=null&&!last.user)last.cut=true;}
    private Line last(){return lines.isEmpty()?null:lines.get(lines.size()-1);}
    /** spoken is the part being said now, within text; empty or equal to text when there is no playback position. */
    void update(boolean user,String text,String spoken){
        if(text==null||text.trim().isEmpty())return;
        Line last=last();boolean same=last!=null&&last.user==user&&(last.text.equals(text)||text.startsWith(last.text)||last.text.startsWith(text)
            // Transcription revises the caller's words while they talk.
            ||user&&!over);
        if(!same){last=new Line(++ids,user,text);lines.add(last);while(lines.size()>MAX)lines.remove(0);over=false;}
        else last.text=text;
        if(user)last.heard=text.length();
        else{if(!last.cut)last.heard=Math.max(last.heard,end(text,spoken,last.heard));last.heard=Math.min(last.heard,text.length());}
    }
    private static int end(String text,String spoken,int heard){
        if(spoken==null||spoken.isEmpty())return text.length();
        int at=text.indexOf(spoken,Math.max(0,heard-spoken.length()));if(at<0)at=text.indexOf(spoken);
        return at<0?text.length():at+spoken.length();
    }
}
