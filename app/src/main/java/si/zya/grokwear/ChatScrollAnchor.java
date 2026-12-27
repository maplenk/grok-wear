package si.zya.grokwear;

import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;

/**
 * Keeps the chat's reading position steady across history refreshes, load-older prepends and incoming messages:
 * anchored to the first visible entry ID so nothing jumps under the reader, while staying pinned to the newest
 * edge when the reader was already there.
 */
final class ChatScrollAnchor {
    private ChatScrollAnchor(){}

    static final class Saved {
        final String anchorId;
        final int anchorOffset,scrollY;
        final boolean atNewest,hadMessages;
        Saved(String anchorId,int anchorOffset,int scrollY,boolean atNewest,boolean hadMessages){
            this.anchorId=anchorId==null?"":anchorId;this.anchorOffset=anchorOffset;this.scrollY=scrollY;
            this.atNewest=atNewest;this.hadMessages=hadMessages;
        }
    }

    /** Captures the current chat viewport before render() rebuilds views. */
    static Saved capture(ScrollView scroll,boolean newestFirst,int slopPx,boolean hadMessages){
        if(scroll==null||scroll.getChildCount()==0)return new Saved("",0,0,true,hadMessages);
        int scrollY=scroll.getScrollY();
        int maxScroll=Math.max(0,scroll.getChildAt(0).getHeight()-scroll.getHeight());
        View chat=scroll.findViewWithTag("chat");
        int chatTop=chat==null?0:chat.getTop();
        boolean atNewest=newestFirst?scrollY<=chatTop+slopPx:scrollY>=Math.max(0,maxScroll-slopPx);
        String id="";int offset=0;
        if(chat instanceof ViewGroup){
            ViewGroup g=(ViewGroup)chat;
            for(int i=0;i<g.getChildCount();i++){
                View child=g.getChildAt(i);
                Object tag=child.getTag(R.id.tag_entry_id);
                if(!(tag instanceof String)||((String)tag).isEmpty())continue;
                int top=chatTop+child.getTop();
                int bottom=top+child.getHeight();
                if(bottom>scrollY+slopPx/2){id=(String)tag;offset=top-scrollY;break;}
            }
        }
        return new Saved(id,offset,scrollY,atNewest,hadMessages);
    }

    /** Looks up the vertical offset (relative to scroll content) of entry anchorId after re-render, or null. */
    static Integer findAnchorTop(ScrollView scroll,String anchorId){
        if(scroll==null||anchorId==null||anchorId.isEmpty())return null;
        View chat=scroll.findViewWithTag("chat");
        if(!(chat instanceof ViewGroup))return null;
        int chatTop=chat.getTop();
        ViewGroup g=(ViewGroup)chat;
        for(int i=0;i<g.getChildCount();i++){
            View child=g.getChildAt(i);
            if(anchorId.equals(child.getTag(R.id.tag_entry_id)))return chatTop+child.getTop();
        }
        return null;
    }

    /** Pure scroll target calculation so every case is unit-tested. */
    static int restore(Saved saved,boolean scrollToEnd,boolean newestFirst,int chatTop,int maxScroll,Integer newAnchorTop,boolean hasMessages,boolean prependedOlder){
        int max=Math.max(0,maxScroll);
        int newestY=newestFirst?clamp(chatTop,0,max):max;
        if(scrollToEnd)return newestY;
        if(saved==null)return 0;
        // First messages arriving for an empty chat: jump to newest only if user hasn't scrolled away.
        if(!saved.hadMessages&&hasMessages&&(saved.scrollY==0||saved.atNewest))return newestY;
        // Prepending older messages always locks the exact message the user was viewing.
        if(prependedOlder&&newAnchorTop!=null)return clamp(newAnchorTop-saved.anchorOffset,0,max);
        // Reader was already at the newest end and a new message arrived: follow to newest.
        if(saved.atNewest&&hasMessages&&!prependedOlder)return newestY;
        // Reader is reading an older message: hold that exact message at the same pixel.
        if(newAnchorTop!=null)return clamp(newAnchorTop-saved.anchorOffset,0,max);
        return clamp(saved.scrollY,0,max);
    }

    private static int clamp(int value,int lo,int hi){return Math.max(lo,Math.min(hi,value));}
}
