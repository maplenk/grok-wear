package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure logic for the Home one-Bot-per-page pager: page order, preserving the current Bot by id
 * across live roster updates, status marks, Bot glow colours, and the touch/crown gesture rules
 * that guarantee only a clean tap on the settled page can press a control or start a call.
 */
final class BotPages {
    private BotPages(){}

    enum Status { NONE, NEEDS_YOU, WORKING, UNREAD }

    /** Vertical lock requires vertical travel to exceed 1.5x horizontal travel past touch slop. */
    static final float VERTICAL_SLOPE=1.5f;
    /** Commit a page change past 25% of the page height, or on a vertical fling over platform min. */
    static final float COMMIT_FRACTION=.25f;
    /** Soft rubber-band limit at the first/last page as a fraction of page height. */
    static final float END_MAX_FRACTION=.14f;
    /** Snap settle duration in ms (cubic ease-out, no overshoot). */
    static final int SNAP_MS=220;

    private static final Map<String,Integer> THEME_DARK=themeDark();
    private static Map<String,Integer> themeDark(){
        HashMap<String,Integer> m=new HashMap<>();
        m.put("black",0xffffffff);m.put("brown",0xff855c36);m.put("red",0xffe02135);
        m.put("orange",0xffff6700);m.put("yellow",0xffff9800);m.put("green",0xff009957);
        m.put("cyan",0xff00a592);m.put("blue",0xff0e74e0);m.put("violet",0xff804ee0);
        m.put("magenta",0xffe02a88);m.put("gray",0xff777777);
        return Collections.unmodifiableMap(m);
    }

    /**
     * Vertical page order for Home: Main Bot first, then pinned Bots in account order, then the
     * remaining Bots by {@code lastActivityAt} newest first (Bots without it keep server order at
     * the end). Bots hidden locally or in the account ({@code hiddenFromSidebar}) are left out
     * unless every Bot is hidden and none is main or pinned.
     */
    static List<JSONObject> order(JSONArray bots,JSONObject preferences,Set<String> hiddenIds){
        ArrayList<JSONObject> result=new ArrayList<>();
        if(bots==null||bots.length()==0)return result;
        JSONObject prefs=preferences==null?new JSONObject():preferences;
        Set<String> hidden=effectiveHidden(bots,hiddenIds);

        // Deduplicated list of valid Bots in server order, plus fast lookup by id.
        ArrayList<JSONObject> all=new ArrayList<>(bots.length());
        HashMap<String,JSONObject> byId=new HashMap<>();
        for(int i=0;i<bots.length();i++){
            JSONObject b=bots.optJSONObject(i);if(b==null)continue;
            String id=b.optString("id","");if(id.isEmpty()||byId.containsKey(id))continue;
            byId.put(id,b);all.add(b);
        }
        if(all.isEmpty())return result;

        HashSet<String> added=new HashSet<>();
        String mainId=prefs.optString("mainAgentId","");
        if(!mainId.isEmpty()&&byId.containsKey(mainId)&&added.add(mainId))result.add(byId.get(mainId));

        JSONArray pins=prefs.optJSONArray("pinnedAgentIds");
        if(pins!=null)for(int i=0;i<pins.length();i++){
            String id=pins.optString(i,"");
            if(!id.isEmpty()&&byId.containsKey(id)&&added.add(id))result.add(byId.get(id));
        }

        // Remaining Bots sorted by lastActivityAt descending; those without it keep server order at the end.
        ArrayList<JSONObject> rest=new ArrayList<>();
        ArrayList<JSONObject> hiddenRest=new ArrayList<>();
        for(JSONObject b:byActivity(all)){
            String id=b.optString("id","");
            if(added.contains(id))continue;
            if(hidden.contains(id))hiddenRest.add(b);else rest.add(b);
        }
        for(JSONObject b:rest)if(added.add(b.optString("id","")))result.add(b);
        if(result.isEmpty())for(JSONObject b:hiddenRest)if(added.add(b.optString("id","")))result.add(b);
        return result;
    }

    /** Stable sort by {@code lastActivityAt} descending; Bots without it (> 0) keep their original order at the end. */
    static List<JSONObject> byActivity(List<JSONObject> source){
        ArrayList<JSONObject> out=new ArrayList<>(source);
        out.sort((a,b)->{
            long ta=activityAt(a),tb=activityAt(b);
            if(ta>0&&tb>0)return Long.compare(tb,ta);
            if(ta>0)return -1;
            if(tb>0)return 1;
            return 0;
        });
        return out;
    }

    private static long activityAt(JSONObject bot){
        if(bot==null)return 0;
        long v=bot.optLong("lastActivityAt",0);
        return v>0?v:0;
    }

    /** Watch-hidden ids plus any Bot marked {@code hiddenFromSidebar} in the account. */
    static Set<String> effectiveHidden(JSONArray bots,Set<String> localHidden){
        HashSet<String> out=new HashSet<>();
        if(localHidden!=null)out.addAll(localHidden);
        if(bots!=null)for(int i=0;i<bots.length();i++){
            JSONObject b=bots.optJSONObject(i);
            if(b!=null&&b.optBoolean("hiddenFromSidebar")){String id=b.optString("id","");if(!id.isEmpty())out.add(id);}
        }
        return out;
    }

    /**
     * Whether any visible (non-hidden) Bot OTHER than {@code currentBotId} needs you
     * ({@code awaiting == true}: approvals or questions waiting for an answer).
     * Plain unread messages, working status, and hidden Bots do not count.
     */
    static boolean anotherBotNeedsYou(JSONArray bots,String currentBotId,Set<String> localHidden){
        if(bots==null||bots.length()==0)return false;
        Set<String> hidden=effectiveHidden(bots,localHidden);
        String current=currentBotId==null?"":currentBotId;
        for(int i=0;i<bots.length();i++){
            JSONObject b=bots.optJSONObject(i);if(b==null)continue;
            String id=b.optString("id","");
            if(id.isEmpty()||id.equals(current)||hidden.contains(id))continue;
            if(b.optBoolean("awaiting"))return true;
        }
        return false;
    }

    /** Section title shown under the clock while browsing Home pages (02-browse.png). */
    enum SectionKind { MAIN, PINNED, CUSTOM, BOTS }
    static final class SectionInfo {
        final SectionKind kind;
        final String customName;
        SectionInfo(SectionKind kind,String customName){this.kind=kind;this.customName=customName;}
    }

    static SectionInfo sectionOf(JSONObject bot,JSONObject preferences){
        if(bot==null)return new SectionInfo(SectionKind.BOTS,"");
        String id=bot.optString("id","");
        JSONObject prefs=preferences==null?new JSONObject():preferences;
        if(!id.isEmpty()&&id.equals(prefs.optString("mainAgentId","")))return new SectionInfo(SectionKind.MAIN,"");
        JSONArray pins=prefs.optJSONArray("pinnedAgentIds");
        if(pins!=null)for(int i=0;i<pins.length();i++)if(id.equals(pins.optString(i,"")))return new SectionInfo(SectionKind.PINNED,"");
        JSONArray sections=prefs.optJSONArray("sections");
        if(sections!=null)for(int i=0;i<sections.length();i++){
            JSONObject s=sections.optJSONObject(i);if(s==null)continue;
            if(GrokCore.OTHER_SECTION.equals(s.optString("id","")))continue;
            JSONArray ids=s.optJSONArray("agentIds");
            if(ids!=null)for(int k=0;k<ids.length();k++)if(id.equals(ids.optString(k,""))){
                String name=s.optString("name","").trim();
                return name.isEmpty()?new SectionInfo(SectionKind.BOTS,""):new SectionInfo(SectionKind.CUSTOM,name);
            }
        }
        return new SectionInfo(SectionKind.BOTS,"");
    }

    /** Keeps the current page by Bot id across live updates; falls back to a clamped index if removed. */
    static int resolveIndex(List<JSONObject> pages,String currentId,int fallbackIndex){
        if(pages==null||pages.isEmpty())return -1;
        if(currentId!=null&&!currentId.isEmpty()){
            for(int i=0;i<pages.size();i++){
                JSONObject b=pages.get(i);
                if(b!=null&&currentId.equals(b.optString("id","")))return i;
            }
        }
        if(fallbackIndex<0)return 0;
        return Math.min(fallbackIndex,pages.size()-1);
    }

    /** Single priority status mark for Home: Needs you > Working > Unread > None. */
    static Status status(JSONObject bot){
        if(bot==null)return Status.NONE;
        if(bot.optBoolean("awaiting"))return Status.NEEDS_YOU;
        if(bot.optBoolean("isRunning")||bot.optBoolean("isRunningTurn")||bot.optBoolean("isComposingMessage"))return Status.WORKING;
        if(bot.optInt("unreadCount",0)>0||bot.optBoolean("hasUnread"))return Status.UNREAD;
        return Status.NONE;
    }

    /** The Bot's opaque ARGB colour for GlowDrawable, matching its avatar look. */
    static int glowColor(JSONObject bot,boolean preview){
        if(bot==null)return 0xffffffff;
        String shape,token;
        if(preview){
            String[] look=BotAvatarView.previewLook(bot.optString("name",""));
            shape=bot.has("avatarShape")&&AvatarPolicy.validShape(bot.optString("avatarShape",""))?bot.optString("avatarShape"):look[0];
            token=bot.has("avatarColor")&&AvatarPolicy.validColor(AvatarPolicy.savedColor(bot.optString("avatarColor","")))?AvatarPolicy.savedColor(bot.optString("avatarColor")):look[1];
        }else{
            shape=AvatarPolicy.shape(bot);
            token=AvatarPolicy.color(bot);
        }
        if("snowflake".equals(shape))return 0xff8fa8c8;
        Integer argb=THEME_DARK.get(token);
        return argb!=null?argb:0xffffffff;
    }

    /** Soft rubber-band resistance at the first/last page; zero overshoot. */
    static float resist(float rawPx,float maxPx){
        if(maxPx<=0||rawPx==0)return 0;
        float abs=Math.abs(rawPx);
        float damped=maxPx*abs/(abs+maxPx*2f);
        return rawPx<0?-damped:damped;
    }

    /**
     * Stateful touch/crown gate for vertical paging. Every non-tap event (drag, diagonal drag,
     * horizontal swipe, crown turn, running snap, second finger, cancel, or roster update) taints
     * the press so no button click or call can ever fire from it.
     */
    static final class Gesture {
        enum Mode { IDLE, PENDING, DRAGGING, HORIZONTAL, CANCELLED }
        enum MoveAction { STAY, LOCK_DRAG, UPDATE_DRAG, YIELD_HORIZONTAL }
        enum UpAction { NONE, TAP, SNAP }

        static final class UpResult {
            final UpAction action;
            final int targetIndex;
            private UpResult(UpAction action,int targetIndex){this.action=action;this.targetIndex=targetIndex;}
            static UpResult none(){return new UpResult(UpAction.NONE,-1);}
            static UpResult tap(){return new UpResult(UpAction.TAP,-1);}
            static UpResult snap(int targetIndex){return new UpResult(UpAction.SNAP,targetIndex);}
        }

        static final class CrownResult {
            final int targetIndex;
            final boolean moved;
            final boolean atEnd;
            final int direction;
            CrownResult(int targetIndex,boolean moved,boolean atEnd,int direction){
                this.targetIndex=targetIndex;this.moved=moved;this.atEnd=atEnd;this.direction=direction;
            }
        }

        private final float touchSlop,minFlingVelocity;
        private Mode mode=Mode.IDLE;
        private boolean tapAllowed,taintedTouch,touchActive;
        private int generation,pressedGeneration;
        private String pressedBotId="";
        private float downX,downY,dragOriginY,startOffsetPx,offsetPx;

        Gesture(float touchSlop,float minFlingVelocity){
            this.touchSlop=Math.max(1f,touchSlop);
            this.minFlingVelocity=Math.max(1f,minFlingVelocity);
        }

        Mode mode(){return mode;}
        float offsetPx(){return offsetPx;}
        int generation(){return generation;}
        boolean tapAllowed(){return tapAllowed;}
        boolean touchActive(){return touchActive;}

        /** Called on ACTION_DOWN. Touching down during a snap can take over dragging, never tap. */
        void onDown(float x,float y,String botId,boolean snapping,float currentOffsetPx){
            downX=x;downY=y;dragOriginY=y;
            startOffsetPx=currentOffsetPx;offsetPx=currentOffsetPx;
            touchActive=true;
            boolean settled=!snapping&&Math.abs(currentOffsetPx)<.5f;
            if(settled&&botId!=null&&!botId.isEmpty()){
                mode=Mode.PENDING;
                tapAllowed=true;
                taintedTouch=false;
                pressedBotId=botId;
                pressedGeneration=generation;
            }else{
                // Stopping a running snap or touching off-rest never counts as a clean tap.
                generation++;
                mode=Mode.PENDING;
                tapAllowed=false;
                taintedTouch=true;
                pressedBotId="";
                pressedGeneration=-1;
            }
        }

        /** Second finger down immediately cancels any pending tap and taints the gesture. */
        boolean onPointerDown(){
            boolean cancelChild=tapAllowed||mode==Mode.PENDING;
            tapAllowed=false;
            taintedTouch=true;
            generation++;
            pressedBotId="";
            pressedGeneration=-1;
            if(mode==Mode.PENDING)mode=Mode.CANCELLED;
            return cancelChild;
        }

        /** Processes ACTION_MOVE. Locks vertical only past slop and abs(dy) > 1.5 * abs(dx). */
        MoveAction onMove(float x,float y,int pageCount,int index,float pageHeight){
            if(mode==Mode.HORIZONTAL||mode==Mode.CANCELLED||mode==Mode.IDLE)return MoveAction.STAY;
            if(mode==Mode.PENDING){
                float dx=x-downX,dy=y-downY;
                if(dx*dx+dy*dy<=touchSlop*touchSlop)return MoveAction.STAY;
                // Past touch slop in any direction: never a clean tap.
                tapAllowed=false;
                taintedTouch=true;
                generation++;
                pressedBotId="";
                pressedGeneration=-1;
                float absDx=Math.abs(dx),absDy=Math.abs(dy);
                if(absDy>VERTICAL_SLOPE*absDx&&pageCount>0){
                    mode=Mode.DRAGGING;
                    // Anchor drag origin at the lock point so there is no sudden jump past slop.
                    dragOriginY=y;
                    updateDragOffset(y,pageCount,index,pageHeight);
                    return MoveAction.LOCK_DRAG;
                }else{
                    mode=Mode.HORIZONTAL;
                    return MoveAction.YIELD_HORIZONTAL;
                }
            }
            if(mode==Mode.DRAGGING){
                updateDragOffset(y,pageCount,index,pageHeight);
                return MoveAction.UPDATE_DRAG;
            }
            return MoveAction.STAY;
        }

        private void updateDragOffset(float y,int pageCount,int index,float pageHeight){
            float raw=startOffsetPx+(y-dragOriginY);
            boolean atTop=index<=0&&raw>0;
            boolean atBottom=index>=pageCount-1&&raw<0;
            if(pageCount<=1||atTop||atBottom){
                offsetPx=resist(raw,pageHeight*END_MAX_FRACTION);
            }else{
                // Clamp drag to one page distance in either direction so a single drag moves at most one page.
                offsetPx=Math.max(-pageHeight,Math.min(pageHeight,raw));
            }
        }

        /** Processes ACTION_UP. Only a clean, untainted PENDING press on the same settled Bot taps. */
        UpResult onUp(float velocityY,int pageCount,int index,float pageHeight,boolean snapping,String currentBotId){
            Mode was=mode;
            float finalOffset=offsetPx;
            mode=Mode.IDLE;
            touchActive=false;
            if(was==Mode.DRAGGING){
                tapAllowed=false;
                return UpResult.snap(settleTarget(finalOffset,velocityY,pageCount,index,pageHeight));
            }
            if(was==Mode.PENDING&&tapAllowed&&!taintedTouch&&!snapping&&Math.abs(finalOffset)<.5f
                &&pressedGeneration==generation&&!pressedBotId.isEmpty()&&pressedBotId.equals(currentBotId)){
                return UpResult.tap();
            }
            tapAllowed=false;
            if(Math.abs(finalOffset)>=.5f&&pageCount>0){
                return UpResult.snap(settleTarget(finalOffset,0f,pageCount,index,pageHeight));
            }
            return UpResult.none();
        }

        /** Processes ACTION_CANCEL. Taints tap; snaps back to the current page if off-rest. */
        boolean onCancel(){
            boolean needSnap=Math.abs(offsetPx)>=.5f||mode==Mode.DRAGGING;
            mode=Mode.IDLE;
            touchActive=false;
            tapAllowed=false;
            taintedTouch=true;
            generation++;
            pressedBotId="";
            pressedGeneration=-1;
            return needSnap;
        }

        /** Crown detent step: immediately cancels any touch press and computes the next page. */
        CrownResult onCrownStep(int steps,int pageCount,int index){
            tapAllowed=false;
            taintedTouch=true;
            generation++;
            pressedBotId="";
            pressedGeneration=-1;
            if(mode==Mode.PENDING)mode=Mode.CANCELLED;
            if(pageCount<=0||steps==0)return new CrownResult(index,false,false,0);
            int dir=steps>0?1:-1;
            int target=Math.max(0,Math.min(pageCount-1,index+dir));
            boolean moved=target!=index;
            return new CrownResult(target,moved,!moved,dir);
        }

        /** Roster or preferences update during a press immediately taints any pending tap. */
        boolean onRosterUpdate(){
            boolean cancelChild=tapAllowed||mode==Mode.PENDING;
            tapAllowed=false;
            taintedTouch=true;
            generation++;
            pressedBotId="";
            pressedGeneration=-1;
            if(mode==Mode.PENDING)mode=Mode.CANCELLED;
            return cancelChild;
        }

        /** Syncs offset during a snap animation (0 when settled). */
        void setOffsetPx(float offsetPx){this.offsetPx=offsetPx;}

        /**
         * Final gate checked by Call / Chat / List / Settings / Face click handlers before acting.
         * Allows clean touch taps and accessibility clicks (when no touch is active and settled),
         * and rejects every tainted gesture, drag, snap, or stale Bot id.
         */
        boolean canTriggerAction(String targetBotId,boolean fromTouch,boolean settled,String currentBotId){
            if(!settled||targetBotId==null||targetBotId.isEmpty()||!targetBotId.equals(currentBotId))return false;
            if(fromTouch){
                boolean ok=tapAllowed&&!taintedTouch&&pressedGeneration==generation&&targetBotId.equals(pressedBotId);
                // Consume the press so a single tap can never trigger twice.
                tapAllowed=false;
                pressedBotId="";
                pressedGeneration=-1;
                return ok;
            }
            // Accessibility click (TalkBack / switch access): no raw touch required when idle & settled.
            return mode==Mode.IDLE&&!touchActive&&Math.abs(offsetPx)<.5f;
        }

        /** Decides the target page index after a drag ends: at most one page away. */
        int settleTarget(float offset,float velocityY,int pageCount,int index,float pageHeight){
            if(pageCount<=1)return Math.max(0,Math.min(index,pageCount-1));
            float threshold=pageHeight*COMMIT_FRACTION;
            int next=index;
            if(offset<0){
                // Dragged upward toward index + 1.
                boolean flickForward=velocityY<=-minFlingVelocity;
                boolean flickBack=velocityY>=minFlingVelocity;
                if(!flickBack&&(Math.abs(offset)>=threshold||flickForward))next=index+1;
            }else if(offset>0){
                // Dragged downward toward index - 1.
                boolean flickBackward=velocityY>=minFlingVelocity;
                boolean flickBack=velocityY<=-minFlingVelocity;
                if(!flickBack&&(Math.abs(offset)>=threshold||flickBackward))next=index-1;
            }
            return Math.max(0,Math.min(pageCount-1,next));
        }
    }
}
