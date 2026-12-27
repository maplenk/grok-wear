package si.zya.grokwear;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.BidiFormatter;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Home screen: one Bot per vertical page, after the Apple Watch app and 01-home / 02-browse.
 * Replaces the vertical ScrollView on Home so vertical drags page 1:1 with neighbour peek,
 * two-colour glow transition, section title under the clock while browsing, amber "another Bot
 * needs you" dot on the Bot list button, horizontal swipes yielding to Wear OS dismiss, crown
 * stepping one Bot per detent, and only a clean tap on the settled Call button starting a call.
 */
final class BotPagerView extends FrameLayout {
    interface Callbacks {
        void onPageChanged(JSONObject bot);
        void onOpenChat(JSONObject bot);
        void onCall(JSONObject bot);
        void onOpenList();
        void onOpenSettings(JSONObject bot);
    }

    private static final int GREEN=0xff6dd58c,ORANGE=0xffffb340,UNREAD_BLUE=0xff1084fe;
    /** BotAvatarView draws its non-lively face at 76% of its view box. */
    private static final float AVATAR_FILL=.76f;
    /** Distance between current and peeking neighbour centres as a share of stage height. */
    private static final float STRIDE_RATIO=.72f;
    private static final float PRESSED_SCALE=.92f;
    private static final long DOT_FADE_MS=150;

    private final float density,sideDp;
    private final int stagePx;
    private final BotPages.Gesture gesture;
    private final CrownSteps crownSteps=new CrownSteps();
    private final BrowseGlowView glowView;
    private final PageSlot currentSlot,neighbourSlot;
    private final FrameLayout controls;
    private final StageButton chatButton,listButton,callButton,settingsButton;
    private final View needsYouDot,updateDot,browseScrim;
    private final TextView browseSection;
    private final Rect hitRect=new Rect();

    private Callbacks callbacks;
    private boolean preview,hostVisible=true,controlsEnabled=true;
    private Map<String,Double> initialIdleSeconds;
    private List<JSONObject> pages=new ArrayList<>();
    private JSONArray rosterBots=new JSONArray();
    private JSONObject preferences=new JSONObject();
    private Set<String> hiddenIds=Collections.emptySet();
    private String mainId="",currentId="";
    private int index=-1,neighbourIndex=-1;
    private int currentGlowColor=0xffffffff,neighbourGlowColor=0xffffffff;
    private float visualOffsetPx;
    private boolean animating,snapCancelled,dispatchingTouchUp,previewDragging,needsYouShown;
    private int snapTargetIndex=-1;
    private ValueAnimator snapAnimator;
    private VelocityTracker velocityTracker;
    private int activePointerId=MotionEvent.INVALID_POINTER_ID;
    private View touchDownTarget;
    private boolean cancelledChildrenForGesture;

    // Deferred roster updates received while a finger is down so rows/pages never jump mid-touch.
    private List<JSONObject> deferredPages;
    private JSONArray deferredRoster;
    private JSONObject deferredPrefs;
    private Set<String> deferredHidden;
    private String deferredMainId;

    BotPagerView(Context context){this(context,null);}
    BotPagerView(Context context,AttributeSet attrs){
        super(context,attrs);
        density=getResources().getDisplayMetrics().density;
        int w=getResources().getDisplayMetrics().widthPixels,h=getResources().getDisplayMetrics().heightPixels;
        stagePx=Math.min(w,h);
        sideDp=stagePx/density;
        ViewConfiguration vc=ViewConfiguration.get(context);
        gesture=new BotPages.Gesture(vc.getScaledTouchSlop(),vc.getScaledMinimumFlingVelocity());
        setClipChildren(false);
        setClipToPadding(false);
        setFocusable(true);

        // 1. Bottom layer: Bot-coloured glow (two simultaneous glows while browsing, zero allocations per frame).
        glowView=new BrowseGlowView(context);
        glowView.setFaceCenterY(px(RoundStage.homeFaceY(sideDp)));
        glowView.setReducedMotion(reducedMotion());
        addView(glowView,new LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT));

        // 2. Middle layer: moving page slots (neighbour stays GONE except while dragging/snapping).
        neighbourSlot=new PageSlot(context,false);
        neighbourSlot.setVisibility(GONE);
        neighbourSlot.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        addView(neighbourSlot,stageParams());

        currentSlot=new PageSlot(context,true);
        addView(currentSlot,stageParams());

        // 3. Browsing top scrim + coloured section title under the clock (fades in as buttons fade out, 02-browse.png).
        FrameLayout browseChrome=new FrameLayout(context);
        browseChrome.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        addView(browseChrome,stageParams());

        float fontScale=getResources().getConfiguration().fontScale;
        float sectionY=RoundStage.callNameY(sideDp,fontScale);
        float sectionSp=sideDp<205f&&fontScale>1.2f?12.5f:14f;
        float sectionH=sectionSp*Math.max(1f,fontScale)*1.3f;
        float sectionW=Math.max(72f,RoundStage.width(sideDp,sectionY-sectionH/2f,sectionY+sectionH/2f,10f));

        browseScrim=new View(context);
        browseScrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xff000000,0xe6000000,0xb0000000,0x50000000,0x00000000}));
        browseScrim.setAlpha(0f);
        browseScrim.setVisibility(INVISIBLE);
        browseChrome.addView(browseScrim,new LayoutParams(LayoutParams.MATCH_PARENT,px(sectionY+sectionH/2f+44f),Gravity.TOP));

        browseSection=new TextView(context);
        browseSection.setTextSize(TypedValue.COMPLEX_UNIT_SP,sectionSp);
        browseSection.setTypeface(MainActivity.font(600));
        browseSection.setSingleLine(true);
        browseSection.setEllipsize(TextUtils.TruncateAt.END);
        browseSection.setHorizontallyScrolling(false);
        browseSection.setIncludeFontPadding(false);
        browseSection.setGravity(Gravity.CENTER);
        browseSection.setAlpha(0f);
        browseSection.setVisibility(INVISIBLE);
        LayoutParams secP=new LayoutParams(px(sectionW),px(sectionH+2f),Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        secP.topMargin=px(sectionY-sectionH/2f);
        browseChrome.addView(browseSection,secP);

        // 4. Top layer: four static StageButtons placed strictly from RoundStage + amber dot on Bot list button.
        float visual=RoundStage.sideVisual(sideDp);
        float iconDp=visual*.46f;
        float topX=RoundStage.homeTopX(sideDp),topY=RoundStage.homeTopY(sideDp);
        float botX=RoundStage.homeBottomX(sideDp),botY=RoundStage.homeBottomY(sideDp);

        controls=new FrameLayout(context);
        controls.setClipChildren(false);
        controls.setClipToPadding(false);
        addView(controls,stageParams());

        chatButton=new StageButton(context,visual,RoundStage.TOUCH).icon(R.drawable.ic_m_chat,iconDp);
        chatButton.setContentDescription(context.getString(R.string.ready_chat));
        chatButton.setOnClickListener(v->onControlClick(chatButton));
        chatButton.place(controls,topX,topY);

        listButton=new StageButton(context,visual,RoundStage.TOUCH).icon(R.drawable.ic_m_stack,iconDp);
        listButton.setContentDescription(context.getString(R.string.tile_all_bots));
        listButton.setOnClickListener(v->onControlClick(listButton));
        listButton.place(controls,sideDp-topX,topY);

        // 9 dp amber dot with 1.5 dp black ring at upper outer edge of listButton, mirrored in RTL.
        // Sibling overlay so listButton's 48 dp touch target and position never change.
        float dotDp=9f,btnR=visual/2f;
        int dotPx=px(dotDp);
        needsYouDot=new View(context);
        GradientDrawable dotBg=new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(ORANGE);
        dotBg.setStroke(Math.max(1,px(1.5f)),Look.BACKGROUND);
        needsYouDot.setBackground(dotBg);
        needsYouDot.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        needsYouDot.setAlpha(0f);
        needsYouDot.setVisibility(GONE);
        LayoutParams dotP=new LayoutParams(dotPx,dotPx,Gravity.TOP|Gravity.START);
        dotP.setMarginStart(px(sideDp-topX+btnR*.58f-dotDp/2f));
        dotP.topMargin=px(topY-btnR*.58f-dotDp/2f);
        controls.addView(needsYouDot,dotP);

        callButton=new StageButton(context,visual,RoundStage.TOUCH).icon(R.drawable.ic_m_call,iconDp);
        callButton.setContentDescription(context.getString(R.string.action_call));
        callButton.setOnClickListener(v->onControlClick(callButton));
        callButton.place(controls,botX,botY);

        settingsButton=new StageButton(context,visual,RoundStage.TOUCH).icon(R.drawable.ic_m_settings,iconDp);
        settingsButton.setContentDescription(context.getString(R.string.settings_title));
        settingsButton.setOnClickListener(v->onControlClick(settingsButton));
        settingsButton.place(controls,sideDp-botX,botY);

        // The same dot in blue on Settings: a new Grok Wear is out, and its row is the first one there.
        updateDot=new View(context);
        GradientDrawable updateBg=new GradientDrawable();
        updateBg.setShape(GradientDrawable.OVAL);
        updateBg.setColor(UNREAD_BLUE);
        updateBg.setStroke(Math.max(1,px(1.5f)),Look.BACKGROUND);
        updateDot.setBackground(updateBg);
        updateDot.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        updateDot.setVisibility(GONE);
        LayoutParams updateP=new LayoutParams(dotPx,dotPx,Gravity.TOP|Gravity.START);
        updateP.setMarginStart(px(sideDp-botX+btnR*.58f-dotDp/2f));
        updateP.topMargin=px(botY-btnR*.58f-dotDp/2f);
        controls.addView(updateDot,updateP);
    }

    private LayoutParams stageParams(){
        return new LayoutParams(stagePx,stagePx,Gravity.CENTER);
    }

    private int px(float dp){return Math.round(dp*density);}

    void setPreview(boolean preview){this.preview=preview;}
    void setCallbacks(Callbacks callbacks){this.callbacks=callbacks;}
    /** Preserves settled idle faces across screen rebuilds (PR #128). */
    void setInitialIdleSeconds(Map<String,Double> seconds){initialIdleSeconds=seconds;}
    /** Returning to the app: greet once as on a fresh screen, then resume running. */
    void greetAndResume(){currentSlot.face.greet();setHostVisible(true);}
    /** The settled page's BotAvatarView, for saving idle seconds on rebuild. */
    BotAvatarView currentFace(){return index>=0&&index<pages.size()?currentSlot.face:null;}

    /** The version of a newer Grok Wear, or "" when this one is current. */
    void setUpdate(String version){
        boolean out=!version.isEmpty();
        updateDot.setVisibility(out?VISIBLE:GONE);
        String settings=getContext().getString(R.string.settings_title);
        settingsButton.setContentDescription(out?getContext().getString(R.string.home_settings_update_description,settings,getContext().getString(R.string.settings_update_available,version)):settings);
    }

    void setControlsEnabled(boolean enabled){
        if(controlsEnabled==enabled)return;
        controlsEnabled=enabled;
        chatButton.setEnabled(enabled);
        listButton.setEnabled(enabled);
        callButton.setEnabled(enabled);
        settingsButton.setEnabled(enabled);
        currentSlot.faceHit.setEnabled(enabled);
    }

    void setHostVisible(boolean visible){
        hostVisible=visible;
        if(!visible){
            currentSlot.face.running(false);
            neighbourSlot.face.running(false);
        }else{
            syncRunningFace();
        }
    }

    /** Current settled Bot id, or "" if empty. */
    String currentBotId(){return currentId;}

    /**
     * Exposes the settled/current visible face circle in this view's pixel coordinates:
     * {@code out[0] = centerX}, {@code out[1] = centerY}, {@code out[2] = diameter}.
     * Used by the call screen to begin its continuous movement from Home.
     */
    boolean faceBounds(float[] out){
        if(out==null||out.length<3||index<0||index>=pages.size())return false;
        float left=(getWidth()>0?(getWidth()-stagePx)/2f:0f);
        float top=(getHeight()>0?(getHeight()-stagePx)/2f:0f);
        float faceDp=RoundStage.homeFace(sideDp);
        float cx=left+stagePx/2f;
        float cy=top+px(RoundStage.homeFaceY(sideDp))+currentSlot.getTranslationY();
        float diameter=px(faceDp)*currentSlot.getScaleX();
        out[0]=cx;out[1]=cy;out[2]=diameter;
        return true;
    }

    /**
     * Visible face position and body width in dp ({@code {centerX, centerY, bodyWidth}}),
     * matching {@link CallStageView#faceOn} so Calling travels seamlessly from Home's face.
     */
    float[] faceFromDp(){
        float[] pxBounds=new float[3];
        if(!faceBounds(pxBounds))return null;
        return new float[]{pxBounds[0]/density,pxBounds[1]/density,pxBounds[2]*.92f/density};
    }

    /** Visible face bounds as a {@link RectF} in this view's pixel coordinates. */
    boolean faceRect(RectF out){
        if(out==null)return false;
        float[] b=new float[3];
        if(!faceBounds(b))return false;
        float r=b[2]/2f;
        out.set(b[0]-r,b[1]-r,b[0]+r,b[1]+r);
        return true;
    }

    /**
     * Replaces or updates the vertical pages in place, keeping the current Bot by id.
     * Any live update while a touch is down immediately taints the press so no button can fire,
     * and defers reordering until the finger lifts so the screen never jumps under a finger.
     */
    void setPages(List<JSONObject> nextPages,JSONArray nextRoster,JSONObject nextPrefs,Set<String> nextHidden,String preferredBotId){
        List<JSONObject> safe=nextPages==null?new ArrayList<>():new ArrayList<>(nextPages);
        JSONArray roster=nextRoster==null?new JSONArray():nextRoster;
        JSONObject prefs=nextPrefs==null?new JSONObject():nextPrefs;
        Set<String> hidden=nextHidden==null?Collections.emptySet():nextHidden;
        String main=prefs.optString("mainAgentId","");
        boolean initial=pages.isEmpty()&&index<0;

        if(!initial){
            boolean cancel=gesture.onRosterUpdate();
            if(cancel)cancelChildPress(null);
        }
        if(gesture.touchActive()||animating){
            deferredPages=safe;
            deferredRoster=roster;
            deferredPrefs=prefs;
            deferredHidden=hidden;
            deferredMainId=main;
            return;
        }
        applyPagesNow(safe,roster,prefs,hidden,main,initial?preferredBotId:currentId,initial);
    }

    private void applyPagesNow(List<JSONObject> nextPages,JSONArray nextRoster,JSONObject nextPrefs,Set<String> nextHidden,String nextMainId,String keepId,boolean initial){
        deferredPages=null;deferredRoster=null;deferredPrefs=null;deferredHidden=null;deferredMainId=null;
        pages=nextPages;
        rosterBots=nextRoster;
        preferences=nextPrefs;
        hiddenIds=nextHidden;
        mainId=nextMainId;
        int resolved=BotPages.resolveIndex(pages,keepId,index<0?0:index);
        index=resolved;
        neighbourIndex=-1;
        previewDragging=false;
        if(index<0){
            currentId="";
            currentSlot.setVisibility(GONE);
            neighbourSlot.setVisibility(GONE);
            updateNeedsYouDot(false,!initial);
            return;
        }
        JSONObject bot=pages.get(index);
        String nextId=bot.optString("id","");
        boolean idChanged=!nextId.equals(currentId);
        currentId=nextId;
        currentSlot.setVisibility(VISIBLE);
        currentSlot.bind(bot,currentId.equals(mainId),index,pages.size());
        currentGlowColor=BotPages.glowColor(bot,preview);
        glowView.setReducedMotion(reducedMotion());
        glowView.setRest(currentGlowColor);
        updateButtonLabels(bot);
        updateNeedsYouDot(BotPages.anotherBotNeedsYou(rosterBots,currentId,hiddenIds),!initial);
        if(!animating&&Math.abs(visualOffsetPx)<.5f){
            resetSlotTransforms();
            neighbourSlot.setVisibility(GONE);
            syncRunningFace();
        }
        if(idChanged&&callbacks!=null)callbacks.onPageChanged(bot);
    }

    private void flushDeferredPages(){
        if(deferredPages!=null&&!gesture.touchActive()&&!animating){
            List<JSONObject> pending=deferredPages;
            JSONArray roster=deferredRoster;
            JSONObject prefs=deferredPrefs;
            Set<String> hidden=deferredHidden;
            String pendingMain=deferredMainId;
            deferredPages=null;deferredRoster=null;deferredPrefs=null;deferredHidden=null;deferredMainId=null;
            applyPagesNow(pending,roster,prefs,hidden,pendingMain,currentId,false);
        }
    }

    /** Preview mode only: freezes the pager mid-drag so device-check captures the colourful transition. */
    void setPreviewDrag(float fraction){
        if(pages.size()<2||index<0)return;
        previewDragging=true;
        cancelSnapAnimator();
        float offset=-Math.max(-.95f,Math.min(.95f,fraction))*stridePx();
        visualOffsetPx=offset;
        gesture.setOffsetPx(offset);
        updateDragVisuals(offset);
        currentSlot.face.running(false);
        neighbourSlot.face.running(false);
    }

    /** Crown input: one Bot per detent, light tick on change, none and soft stop at the ends. */
    void onCrownScroll(float axisScroll){
        int steps=crownSteps.consume(-axisScroll);
        if(steps==0||pages.isEmpty()||index<0)return;
        cancelChildPress(null);
        // If a snap to another Bot is already in flight, commit its target seamlessly from the
        // current visual position so rapid crown turns never lag or jump.
        if(animating&&snapTargetIndex>=0&&snapTargetIndex!=index&&snapTargetIndex<pages.size()){
            float s=stridePx();
            int old=index;
            int committed=snapTargetIndex;
            cancelSnapAnimator();
            commitPage(committed);
            visualOffsetPx=visualOffsetPx-(committed>old?-s:s);
            gesture.setOffsetPx(visualOffsetPx);
        }else if(animating){
            cancelSnapAnimator();
        }
        BotPages.Gesture.CrownResult res=gesture.onCrownStep(steps,pages.size(),index);
        if(res.moved){
            performHapticFeedback(Build.VERSION.SDK_INT>=34?HapticFeedbackConstants.SEGMENT_FREQUENT_TICK:HapticFeedbackConstants.CLOCK_TICK);
            snapTo(res.targetIndex);
        }else if(res.atEnd&&!reducedMotion()){
            // No tick at the ends; a subtle rubber-band nudge signals the boundary softly.
            endNudge(-res.direction);
        }
    }

    private void endNudge(int sign){
        cancelSnapAnimator();
        animating=true;
        snapTargetIndex=index;
        snapCancelled=false;
        float peak=sign*px(6);
        snapAnimator=ValueAnimator.ofFloat(0f,1f);
        snapAnimator.setDuration(180);
        snapAnimator.addUpdateListener(a->{
            float f=(float)a.getAnimatedValue();
            float off=(float)Math.sin(f*Math.PI)*peak;
            visualOffsetPx=off;
            gesture.setOffsetPx(off);
            updateDragVisuals(off);
        });
        snapAnimator.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationCancel(Animator animation){snapCancelled=true;}
            @Override public void onAnimationEnd(Animator animation){
                animating=false;snapAnimator=null;snapTargetIndex=-1;
                if(!snapCancelled){visualOffsetPx=0;gesture.setOffsetPx(0);resetSlotTransforms();neighbourSlot.setVisibility(GONE);syncRunningFace();flushDeferredPages();}
            }
        });
        snapAnimator.start();
    }

    @Override public boolean canScrollHorizontally(int direction){return false;}
    @Override public boolean canScrollVertically(int direction){
        if(pages.size()<=1||index<0)return false;
        return direction>0?index<pages.size()-1:index>0;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent ev){
        if(pages.isEmpty()||index<0)return super.dispatchTouchEvent(ev);
        int action=ev.getActionMasked();
        switch(action){
            case MotionEvent.ACTION_DOWN:{
                previewDragging=false;
                cancelledChildrenForGesture=false;
                activePointerId=ev.getPointerId(0);
                if(velocityTracker!=null)velocityTracker.recycle();
                velocityTracker=VelocityTracker.obtain();
                velocityTracker.addMovement(ev);

                boolean wasAnimating=animating;
                float curOffset=visualOffsetPx;
                if(wasAnimating)cancelSnapAnimator();

                gesture.onDown(ev.getX(),ev.getY(),currentId,wasAnimating,curOffset);
                if(!gesture.tapAllowed()){
                    // Stopped a running snap: never forward DOWN to buttons, let drag take over cleanly.
                    touchDownTarget=null;
                    return true;
                }
                touchDownTarget=hitTarget(ev.getX(),ev.getY());
                if(touchDownTarget!=null&&touchDownTarget.isEnabled())setPressedScale(touchDownTarget,true);
                boolean handled=super.dispatchTouchEvent(ev);
                return handled||true;
            }
            case MotionEvent.ACTION_POINTER_DOWN:{
                if(gesture.onPointerDown())cancelChildPress(ev);
                return true;
            }
            case MotionEvent.ACTION_MOVE:{
                if(velocityTracker!=null)velocityTracker.addMovement(ev);
                int pIdx=ev.findPointerIndex(activePointerId);
                if(pIdx<0)return true;
                float x=ev.getX(pIdx),y=ev.getY(pIdx);
                BotPages.Gesture.MoveAction move=gesture.onMove(x,y,pages.size(),index,stridePx());
                switch(move){
                    case LOCK_DRAG:
                        cancelChildPress(ev);
                        currentSlot.face.running(false);
                        visualOffsetPx=gesture.offsetPx();
                        updateDragVisuals(visualOffsetPx);
                        return true;
                    case UPDATE_DRAG:
                        visualOffsetPx=gesture.offsetPx();
                        updateDragVisuals(visualOffsetPx);
                        return true;
                    case YIELD_HORIZONTAL:
                        cancelChildPress(ev);
                        return false;
                    case STAY:
                        if(gesture.mode()==BotPages.Gesture.Mode.HORIZONTAL)return false;
                        if(touchDownTarget!=null&&!isInside(touchDownTarget,x,y))setPressedScale(touchDownTarget,false);
                        if(gesture.tapAllowed())super.dispatchTouchEvent(ev);
                        return true;
                }
                return true;
            }
            case MotionEvent.ACTION_UP:{
                float vy=0f;
                if(velocityTracker!=null){
                    velocityTracker.addMovement(ev);
                    velocityTracker.computeCurrentVelocity(1000);
                    int pIdx=ev.findPointerIndex(activePointerId);
                    if(pIdx>=0)vy=velocityTracker.getYVelocity(activePointerId);
                    velocityTracker.recycle();velocityTracker=null;
                }
                if(touchDownTarget!=null){setPressedScale(touchDownTarget,false);touchDownTarget=null;}
                activePointerId=MotionEvent.INVALID_POINTER_ID;
                BotPages.Gesture.Mode modeBeforeUp=gesture.mode();
                BotPages.Gesture.UpResult up=gesture.onUp(vy,pages.size(),index,stridePx(),animating,currentId);
                if(up.action==BotPages.Gesture.UpAction.TAP){
                    dispatchingTouchUp=true;
                    try{return super.dispatchTouchEvent(ev);}finally{dispatchingTouchUp=false;flushDeferredPages();}
                }
                cancelChildPress(ev);
                if(up.action==BotPages.Gesture.UpAction.SNAP){
                    snapTo(up.targetIndex);
                    return true;
                }
                flushDeferredPages();
                return modeBeforeUp!=BotPages.Gesture.Mode.HORIZONTAL;
            }
            case MotionEvent.ACTION_CANCEL:{
                if(velocityTracker!=null){velocityTracker.recycle();velocityTracker=null;}
                if(touchDownTarget!=null){setPressedScale(touchDownTarget,false);touchDownTarget=null;}
                activePointerId=MotionEvent.INVALID_POINTER_ID;
                boolean needSnap=gesture.onCancel();
                cancelChildPress(ev);
                if(needSnap)snapTo(index);else flushDeferredPages();
                return true;
            }
            default:
                return super.dispatchTouchEvent(ev);
        }
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent ev){
        return gesture.mode()==BotPages.Gesture.Mode.DRAGGING;
    }

    @Override @android.annotation.SuppressLint("ClickableViewAccessibility")
    public boolean onTouchEvent(MotionEvent ev){
        return gesture.mode()!=BotPages.Gesture.Mode.HORIZONTAL;
    }

    private View hitTarget(float x,float y){
        if(isInside(callButton,x,y))return callButton;
        if(isInside(chatButton,x,y))return chatButton;
        if(isInside(listButton,x,y))return listButton;
        if(isInside(settingsButton,x,y))return settingsButton;
        if(isInside(currentSlot.faceHit,x,y))return currentSlot.faceHit;
        return null;
    }

    private boolean isInside(View target,float x,float y){
        if(target==null||target.getVisibility()!=VISIBLE)return false;
        hitRect.set(0,0,target.getWidth(),target.getHeight());
        offsetDescendantRectToMyCoords(target,hitRect);
        return hitRect.contains(Math.round(x),Math.round(y));
    }

    private void setPressedScale(View target,boolean pressed){
        if(target==null)return;
        float s=pressed&&!reducedMotion()?PRESSED_SCALE:1f;
        target.setScaleX(s);
        target.setScaleY(s);
    }

    private void cancelChildPress(MotionEvent source){
        if(touchDownTarget!=null){setPressedScale(touchDownTarget,false);touchDownTarget=null;}
        if(cancelledChildrenForGesture)return;
        cancelledChildrenForGesture=true;
        long now=source!=null?source.getEventTime():SystemClock.uptimeMillis();
        MotionEvent cancel=MotionEvent.obtain(now,now,MotionEvent.ACTION_CANCEL,0,0,0);
        try{super.dispatchTouchEvent(cancel);}finally{cancel.recycle();}
    }

    private void onControlClick(View control){
        if(callbacks==null||index<0||index>=pages.size()||!control.isEnabled())return;
        boolean settled=!animating&&Math.abs(visualOffsetPx)<.5f&&!previewDragging;
        if(!gesture.canTriggerAction(currentId,dispatchingTouchUp,settled,currentId))return;
        JSONObject bot=pages.get(index);
        control.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        if(control==callButton)callbacks.onCall(bot);
        else if(control==chatButton||control==currentSlot.faceHit)callbacks.onOpenChat(bot);
        else if(control==listButton)callbacks.onOpenList();
        else if(control==settingsButton)callbacks.onOpenSettings(bot);
    }

    private float stridePx(){return Math.max(1f,stagePx*STRIDE_RATIO);}

    private void updateDragVisuals(float offset){
        float stride=stridePx();
        float frac=Math.min(1f,Math.abs(offset)/stride);
        int dir=offset<0?1:offset>0?-1:0;
        int nb=offset<0?index+1:offset>0?index-1:-1;
        boolean hasNeighbour=nb>=0&&nb<pages.size()&&Math.abs(offset)>=.5f;

        currentSlot.setTranslationY(offset);
        if(hasNeighbour){
            float curScale=1f-.08f*frac;
            currentSlot.setScaleX(curScale);currentSlot.setScaleY(curScale);
            currentSlot.setAlpha(1f-.35f*frac);

            if(neighbourIndex!=nb){
                neighbourIndex=nb;
                JSONObject nbBot=pages.get(nb);
                neighbourSlot.bind(nbBot,nbBot.optString("id","").equals(mainId),nb,pages.size());
                neighbourSlot.face.running(false);
                neighbourGlowColor=BotPages.glowColor(nbBot,preview);
            }
            neighbourSlot.setVisibility(VISIBLE);
            float nbY=(offset<0?stride:-stride)+offset;
            neighbourSlot.setTranslationY(nbY);
            float nbScale=.92f+.08f*frac;
            neighbourSlot.setScaleX(nbScale);neighbourSlot.setScaleY(nbScale);
            neighbourSlot.setAlpha(.45f+.55f*frac);

            // Two simultaneous glows tied frame by frame to drag/crown offset (02-browse.png).
            glowView.setReducedMotion(reducedMotion());
            glowView.setBrowse(currentGlowColor,neighbourGlowColor,offset,frac,dir);

            // Fade buttons out & reveal top scrim + coloured section title under clock while browsing.
            float browseBlend=Math.min(1f,frac*3.8f);
            float restBlend=Math.max(0f,1f-browseBlend);
            controls.setAlpha(restBlend);
            controls.setVisibility(restBlend<.02f?INVISIBLE:VISIBLE);
            browseScrim.setAlpha(browseBlend);
            browseScrim.setVisibility(browseBlend>.02f?VISIBLE:INVISIBLE);

            JSONObject leadBot=frac>=.5f?pages.get(nb):pages.get(index);
            int leadColor=frac>=.5f?neighbourGlowColor:currentGlowColor;
            String secText=sectionTitleFor(leadBot);
            if(!TextUtils.equals(browseSection.getText(),secText))browseSection.setText(secText);
            browseSection.setTextColor(Look.botText(leadColor));
            // Gentle dip at the 50% handoff so section text swaps cleanly.
            float secAlpha=browseBlend*(1f-.25f*(1f-Math.min(1f,Math.abs(frac-.5f)*6f)));
            browseSection.setAlpha(secAlpha);
            browseSection.setVisibility(secAlpha>.02f?VISIBLE:INVISIBLE);
        }else{
            neighbourSlot.setVisibility(GONE);
            neighbourSlot.face.running(false);
            currentSlot.setScaleX(1f);currentSlot.setScaleY(1f);currentSlot.setAlpha(1f);
            glowView.setRest(currentGlowColor);
            controls.setAlpha(1f);
            controls.setVisibility(VISIBLE);
            browseScrim.setAlpha(0f);
            browseScrim.setVisibility(INVISIBLE);
            browseSection.setAlpha(0f);
            browseSection.setVisibility(INVISIBLE);
        }
    }

    private String sectionTitleFor(JSONObject bot){
        BotPages.SectionInfo info=BotPages.sectionOf(bot,preferences);
        switch(info.kind){
            case MAIN:return getContext().getString(R.string.bot_primary);
            case PINNED:return getContext().getString(R.string.pin_pinned);
            case CUSTOM:return info.customName;
            default:return getContext().getString(R.string.bots_title);
        }
    }

    private void snapTo(int target){
        if(pages.isEmpty()||index<0)return;
        int clamped=Math.max(0,Math.min(pages.size()-1,target));
        cancelSnapAnimator();

        if(reducedMotion()){
            visualOffsetPx=0;gesture.setOffsetPx(0);
            neighbourSlot.setVisibility(GONE);
            if(clamped!=index){
                commitPage(clamped);
                if(ValueAnimator.areAnimatorsEnabled()){
                    currentSlot.setAlpha(.35f);
                    currentSlot.animate().alpha(1f).setDuration(120).start();
                }else{
                    currentSlot.setAlpha(1f);
                }
            }else{
                resetSlotTransforms();
            }
            syncRunningFace();
            flushDeferredPages();
            return;
        }

        float stride=stridePx();
        float endOffset=clamped==index?0f:(clamped>index?-stride:stride);
        if(Math.abs(visualOffsetPx-endOffset)<.5f){
            finishSnap(clamped);
            return;
        }
        animating=true;
        snapTargetIndex=clamped;
        snapCancelled=false;
        currentSlot.face.running(false);
        snapAnimator=ValueAnimator.ofFloat(visualOffsetPx,endOffset);
        snapAnimator.setDuration(BotPages.SNAP_MS);
        // Cubic ease-out: crisp settle with zero overshoot.
        snapAnimator.setInterpolator(t->{float u=1f-t;return 1f-u*u*u;});
        snapAnimator.addUpdateListener(a->{
            visualOffsetPx=(float)a.getAnimatedValue();
            gesture.setOffsetPx(visualOffsetPx);
            updateDragVisuals(visualOffsetPx);
        });
        snapAnimator.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationCancel(Animator animation){snapCancelled=true;}
            @Override public void onAnimationEnd(Animator animation){
                animating=false;snapAnimator=null;snapTargetIndex=-1;
                if(!snapCancelled)finishSnap(clamped);
            }
        });
        snapAnimator.start();
    }

    private void finishSnap(int target){
        visualOffsetPx=0;
        gesture.setOffsetPx(0);
        if(target!=index)commitPage(target);
        resetSlotTransforms();
        neighbourSlot.setVisibility(GONE);
        neighbourSlot.face.running(false);
        glowView.setRest(currentGlowColor);
        syncRunningFace();
        flushDeferredPages();
    }

    private void commitPage(int nextIndex){
        index=nextIndex;
        neighbourIndex=-1;
        JSONObject bot=pages.get(index);
        currentId=bot.optString("id","");
        currentSlot.bind(bot,currentId.equals(mainId),index,pages.size());
        currentGlowColor=BotPages.glowColor(bot,preview);
        glowView.setRest(currentGlowColor);
        updateButtonLabels(bot);
        updateNeedsYouDot(BotPages.anotherBotNeedsYou(rosterBots,currentId,hiddenIds),true);
        if(callbacks!=null)callbacks.onPageChanged(bot);
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SCROLLED);
    }

    private void updateNeedsYouDot(boolean show,boolean animate){
        listButton.setContentDescription(getContext().getString(show?R.string.home_list_needs_you_description:R.string.tile_all_bots));
        if(show==needsYouShown&&((show&&needsYouDot.getVisibility()==VISIBLE)||(!show&&needsYouDot.getVisibility()==GONE)))return;
        needsYouShown=show;
        needsYouDot.animate().cancel();
        if(!animate||reducedMotion()){
            needsYouDot.setAlpha(show?1f:0f);
            needsYouDot.setVisibility(show?VISIBLE:GONE);
            return;
        }
        if(show){
            needsYouDot.setVisibility(VISIBLE);
            needsYouDot.animate().alpha(1f).setDuration(DOT_FADE_MS).withEndAction(null).start();
        }else{
            needsYouDot.animate().alpha(0f).setDuration(DOT_FADE_MS).withEndAction(()->{if(!needsYouShown)needsYouDot.setVisibility(GONE);}).start();
        }
    }

    private void cancelSnapAnimator(){
        if(snapAnimator!=null){snapCancelled=true;snapAnimator.cancel();snapAnimator=null;}
        animating=false;snapTargetIndex=-1;
    }

    private void resetSlotTransforms(){
        currentSlot.setTranslationY(0);currentSlot.setScaleX(1f);currentSlot.setScaleY(1f);currentSlot.setAlpha(1f);
        neighbourSlot.setTranslationY(0);neighbourSlot.setScaleX(1f);neighbourSlot.setScaleY(1f);neighbourSlot.setAlpha(1f);
        controls.setAlpha(1f);controls.setVisibility(VISIBLE);
        browseScrim.setAlpha(0f);browseScrim.setVisibility(INVISIBLE);
        browseSection.setAlpha(0f);browseSection.setVisibility(INVISIBLE);
    }

    private void syncRunningFace(){
        boolean run=hostVisible&&!animating&&!previewDragging&&Math.abs(visualOffsetPx)<.5f&&!reducedMotion();
        currentSlot.face.running(run);
        neighbourSlot.face.running(false);
    }

    private boolean reducedMotion(){return !ValueAnimator.areAnimatorsEnabled();}

    private void updateButtonLabels(JSONObject bot){
        String rawName=bot.optString("name",getContext().getString(R.string.bot_unnamed));
        String bidi=BidiFormatter.getInstance().unicodeWrap(rawName);
        callButton.setContentDescription(getContext().getString(R.string.bot_call_description,bidi));
        chatButton.setContentDescription(getContext().getString(R.string.home_chat_description,bidi));
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){
        super.onInitializeAccessibilityNodeInfo(info);
        if(pages.size()>1&&index>=0){
            info.setScrollable(true);
            if(index<pages.size()-1)info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
            if(index>0)info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        }
    }

    @Override public boolean performAccessibilityAction(int action,Bundle arguments){
        if(action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD&&index>=0&&index<pages.size()-1){
            snapTo(index+1);
            return true;
        }
        if(action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD&&index>0){
            snapTo(index-1);
            return true;
        }
        return super.performAccessibilityAction(action,arguments);
    }

    @Override protected void onDetachedFromWindow(){
        cancelSnapAnimator();
        needsYouDot.animate().cancel();
        if(velocityTracker!=null){velocityTracker.recycle();velocityTracker=null;}
        currentSlot.face.running(false);
        neighbourSlot.face.running(false);
        super.onDetachedFromWindow();
    }

    /** One Bot page (face, optional main-Bot star badge, optional status dot, single-line name). */
    private final class PageSlot extends FrameLayout {
        final BotAvatarView face;
        final View faceHit;
        final ImageView star;
        final View statusDot;
        final GradientDrawable statusDotBg;
        final TextView nameView;
        private String boundAvatarKey="";

        PageSlot(Context context,boolean interactive){
            super(context);
            setClipChildren(false);
            setClipToPadding(false);

            float faceDp=RoundStage.homeFace(sideDp);
            float faceYDp=RoundStage.homeFaceY(sideDp);
            float nameYDp=RoundStage.homeNameY(sideDp);
            float fontScale=getResources().getConfiguration().fontScale;

            // BotAvatarView draws at 76% of its box; size its box so the visible face equals homeFace(side).
            int boxPx=px(faceDp/AVATAR_FILL);
            int facePx=px(faceDp);
            int faceCenterY=px(faceYDp);

            face=new BotAvatarView(context);
            face.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            LayoutParams fp=new LayoutParams(boxPx,boxPx,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            fp.topMargin=faceCenterY-boxPx/2;
            addView(face,fp);

            // Clickable/focusable hit disk matching the visible face (never overlaps corner StageButtons).
            faceHit=new View(context);
            if(interactive){
                GradientDrawable mask=new GradientDrawable();
                mask.setShape(GradientDrawable.OVAL);
                mask.setColor(0xffffffff);
                faceHit.setBackground(new RippleDrawable(ColorStateList.valueOf(0x30ffffff),null,mask));
                faceHit.setClickable(true);
                faceHit.setFocusable(true);
                faceHit.setOnClickListener(v->onControlClick(faceHit));
            }else{
                faceHit.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            }
            LayoutParams hp=new LayoutParams(facePx,facePx,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            hp.topMargin=faceCenterY-facePx/2;
            addView(faceHit,hp);

            // Main Bot amber star badge at lower-end of the visible face (mirrors in RTL).
            float starDp=Math.max(18f,faceDp*.24f);
            int starPx=px(starDp);
            star=new ImageView(context);
            star.setImageResource(R.drawable.ic_m_star);
            star.setImageTintList(ColorStateList.valueOf(0xffffffff));
            star.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int starPad=px(starDp*.21f);
            star.setPadding(starPad,starPad,starPad,starPad);
            GradientDrawable badge=new GradientDrawable();
            badge.setShape(GradientDrawable.OVAL);
            badge.setColor(Look.STAR);
            badge.setStroke(Math.max(1,px(1.5f)),Look.BACKGROUND);
            star.setBackground(badge);
            star.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            star.setVisibility(GONE);
            LayoutParams sp=new LayoutParams(starPx,starPx,Gravity.TOP|Gravity.START);
            sp.setMarginStart(px(sideDp/2f+faceDp*.36f-starDp/2f));
            sp.topMargin=px(faceYDp+faceDp*.36f-starDp/2f);
            addView(star,sp);

            // Single-line white Bot name centred under the face, plus a small real status mark when active.
            float spSize=RoundStage.nameSp(sideDp);
            if(sideDp<205f&&fontScale>1.2f)spSize=Math.min(spSize,13.5f);
            float approxH=spSize*fontScale*1.25f;
            float maxWidthDp=Math.max(96f,RoundStage.width(sideDp,nameYDp-approxH/2f,nameYDp+approxH/2f,10f));

            LinearLayout nameRow=new LinearLayout(context);
            nameRow.setOrientation(LinearLayout.HORIZONTAL);
            nameRow.setGravity(Gravity.CENTER);
            nameRow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);

            statusDot=new View(context);
            statusDotBg=new GradientDrawable();
            statusDotBg.setShape(GradientDrawable.OVAL);
            statusDot.setBackground(statusDotBg);
            statusDot.setVisibility(GONE);
            LinearLayout.LayoutParams dpDot=new LinearLayout.LayoutParams(px(7),px(7));
            dpDot.setMarginEnd(px(5));
            nameRow.addView(statusDot,dpDot);

            nameView=new TextView(context);
            nameView.setTextColor(0xffffffff);
            nameView.setTextSize(TypedValue.COMPLEX_UNIT_SP,spSize);
            nameView.setTypeface(MainActivity.font(500));
            nameView.setSingleLine(true);
            nameView.setMaxLines(1);
            nameView.setEllipsize(TextUtils.TruncateAt.END);
            nameView.setHorizontallyScrolling(false);
            nameView.setIncludeFontPadding(false);
            nameView.setTextDirection(TEXT_DIRECTION_FIRST_STRONG);
            nameView.setGravity(Gravity.CENTER);
            nameView.setMaxWidth(px(Math.max(72f,maxWidthDp-14f)));
            nameRow.addView(nameView,new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.WRAP_CONTENT));

            int rowHeight=px(Math.max(24f,approxH+4f));
            LayoutParams np=new LayoutParams(px(maxWidthDp),rowHeight,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            np.topMargin=px(nameYDp)-rowHeight/2;
            addView(nameRow,np);
        }

        void bind(JSONObject bot,boolean isMain,int pos,int total){
            String name=bot.optString("name",getContext().getString(R.string.bot_unnamed));
            String id=bot.optString("id","");
            String shape=preview?BotAvatarView.previewLook(name)[0]:AvatarPolicy.shape(bot);
            String color=preview?BotAvatarView.previewLook(name)[1]:AvatarPolicy.color(bot);
            if(preview&&bot.has("avatarShape")&&AvatarPolicy.validShape(bot.optString("avatarShape","")))shape=bot.optString("avatarShape");
            if(preview&&bot.has("avatarColor")&&AvatarPolicy.validColor(AvatarPolicy.savedColor(bot.optString("avatarColor",""))))color=AvatarPolicy.savedColor(bot.optString("avatarColor"));
            String photo=preview?"":bot.optString("avatarDataUrl","");
            String avatarKey=id+"|"+name+"|"+shape+"|"+color+"|"+photo.hashCode();
            if(!avatarKey.equals(boundAvatarKey)){
                boundAvatarKey=avatarKey;
                face.botKey=id.isEmpty()?"name:"+name:id;
                face.setPreview(preview);
                face.setBotName(name);
                if(!id.isEmpty())face.setAvatar(shape,color);
                if(!photo.isEmpty())face.setPhotoDataUrl(photo);
                if(initialIdleSeconds!=null){
                    Double prior=initialIdleSeconds.get(face.botKey);
                    if(prior!=null)face.continueIdle(prior);
                }
                face.state("ready",0xffffffff,0f);
            }

            star.setVisibility(isMain?VISIBLE:GONE);
            if(!TextUtils.equals(nameView.getText(),name))nameView.setText(name);
            nameView.setHorizontallyScrolling(false);

            BotPages.Status st=BotPages.status(bot);
            if(st==BotPages.Status.NONE){
                statusDot.setVisibility(GONE);
            }else{
                statusDotBg.setColor(st==BotPages.Status.NEEDS_YOU?ORANGE:st==BotPages.Status.WORKING?GREEN:UNREAD_BLUE);
                statusDot.setVisibility(VISIBLE);
            }

            if(faceHit.isClickable()){
                StringBuilder desc=new StringBuilder();
                desc.append(BidiFormatter.getInstance().unicodeWrap(name));
                if(isMain)desc.append(", ").append(getContext().getString(R.string.bot_primary));
                if(total>1)desc.append(", ").append(getContext().getString(R.string.home_page_position,pos+1,total));
                boolean awaiting=NeedsFace.waits(bot);
                boolean working=bot.optBoolean("isRunning")||bot.optBoolean("isRunningTurn")||bot.optBoolean("isComposingMessage");
                int unread=Math.max(0,bot.optInt("unreadCount",0));
                boolean hasUnread=unread>0||bot.optBoolean("hasUnread");
                if(awaiting)desc.append(", ").append(getContext().getString(R.string.bot_spoken_needs_you));
                if(working)desc.append(", ").append(getContext().getString(R.string.bot_spoken_working));
                if(unread>0)desc.append(", ").append(getResources().getQuantityString(R.plurals.bot_spoken_unread_count,unread,unread));
                else if(hasUnread)desc.append(", ").append(getContext().getString(R.string.bot_spoken_unread));
                desc.append(". ").append(getContext().getString(R.string.home_open_chat));
                faceHit.setContentDescription(desc.toString());
            }
        }
    }
}
