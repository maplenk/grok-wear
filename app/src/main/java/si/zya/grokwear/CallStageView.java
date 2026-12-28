package si.zya.grokwear;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.List;

/**
 * The whole call screen, made once per call and updated in place, after the Apple Watch app. Home's Call button slides
 * to the centre and becomes Hang up, which never moves again; mute and audio join it once connected. The Bot's one
 * face moves between calling, connected and captions. Sizes come from RoundStage.
 */
@android.annotation.SuppressLint("ViewConstructor")
final class CallStageView extends FrameLayout {
    interface Actions{void mute();void hangUp();void interrupt();void audio();}
    /** What to show now. status is empty while the call is live and normal. */
    static final class State{
        String bot="",status="";boolean connecting,muted,paused,speaking,captions,visible=true;float level;List<CaptionLog.Line> lines;
    }
    /**
     * Where the face and Hang up last stood, centre and diameter in dp from the screen's left and top, for the screen
     * after the call to cross-fade from.
     */
    static final class Frame{float faceX,faceY,face,hangX,hangY,hang;boolean captions;}
    static final Frame lastFrame=new Frame();
    /** The shipped outlines fill 92 of the 100-unit artwork. */
    private static final float ART=.92f,BOX=1.4f,CALLING=.82f;
    private static final long MOVE_MS=250,ENTER_MS=300;
    private final float density,side,faceSize,nameY;private final boolean rtl;
    private final Paint measurePaint=new Paint();
    private final Rings rings;private final BotAvatarView face;private final View faceTap;private final TextView name,status;
    private final CaptionPane captions;private final StageButton calling,mute,hang,audio,latest;
    private boolean first=true,captionsShown,live,lastStatusWords,lastStatusConnecting;private int muteLook=-1;private float[] from;
    private String lastStatusText="";private CallStatus.Place lastStatusPlace;private float lastStatusSize=13;

    /** from is where the face was on the last screen (see faceOn), so it travels from there; null to start in place. */
    CallStageView(Context context,int sideDp,int botColor,BotAvatarView face,float[] from,Actions actions){
        super(context);density=getResources().getDisplayMetrics().density;side=sideDp;this.face=face;this.from=from;
        rtl=getResources().getConfiguration().getLayoutDirection()==LAYOUT_DIRECTION_RTL;faceSize=RoundStage.callFace(side);nameY=RoundStage.callNameY(side,getResources().getConfiguration().fontScale);
        View glow=new View(context);glow.setBackground(new GlowDrawable(GlowDrawable.Kind.CALL,botColor));addView(glow,new LayoutParams(-1,-1));
        rings=new Rings(context,botColor);addView(rings,new LayoutParams(-1,-1));
        // A box wider than the body leaves room for the clips' growth and hops, which the view would otherwise clip.
        float box=faceSize*BOX;face.setLively(true,faceSize/(box*ART));face.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        at(face,RoundStage.callFaceY(side),box,box);
        faceTap=new View(context);faceTap.setOnClickListener(v->actions.interrupt());tapOnly(faceTap);at(faceTap,RoundStage.callFaceY(side),faceSize,faceSize);
        name=line(RoundStage.nameSp(side),Look.botText(botColor),MainActivity.font(600));
        status=line(13,0xffffffff,MainActivity.font(500));
        float top=RoundStage.captionTop(side),bottom=RoundStage.captionBottom(side),width=RoundStage.width(side,top,bottom,6);
        captions=new CaptionPane(context,RoundStage.captionSp(side),px(width));at(captions,(top+bottom)/2,width,bottom-top);captions.setVisibility(INVISIBLE);captions.setAlpha(0);
        float visual=RoundStage.sideVisual(side),sideX=RoundStage.callSideX(side),sideY=RoundStage.callSideY(side),end=RoundStage.hangUp(side);
        mute=new StageButton(context,visual,RoundStage.TOUCH);mute.setOnClickListener(v->{tick(v);actions.mute();});mute.place(this,sideX,sideY);
        hang=new StageButton(context,end,end).fill(Look.HANG_UP).icon(R.drawable.ic_m_call_end,end*.5f);
        // No haptic here: ending the call gives its own, and one action vibrates once.
        hang.setContentDescription(context.getString(R.string.call_hang_up));hang.setOnClickListener(v->actions.hangUp());hang.place(this,side/2,RoundStage.hangUpY(side));
        // Home's Call button, seen only while it slides over and turns into Hang up: it
        // fades out on top of it. Hang up itself stays opaque; animating its alpha from 0 lost its icon on the emulator.
        calling=new StageButton(context,visual,RoundStage.TOUCH).icon(R.drawable.ic_m_call,22);calling.place(this,side/2,RoundStage.hangUpY(side));
        calling.setVisibility(GONE);calling.setClickable(false);calling.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        audio=new StageButton(context,visual,RoundStage.TOUCH);audio.setOnClickListener(v->{tick(v);actions.audio();});audio.place(this,side-sideX,sideY);refreshAudio();
        // While the words are scrolled back, "newest" stands in for Audio: next to Hang up a missed tap would end the call,
        // and above the buttons it would cover the words. On top, so during the swap a tap only goes to the newest words.
        latest=new StageButton(context,visual,RoundStage.TOUCH).icon(R.drawable.ic_m_chevron_down,24);
        latest.setContentDescription(context.getString(R.string.captions_latest));latest.setOnClickListener(v->{tick(v);captions.newest();});latest.place(this,side-sideX,sideY);
        latest.setVisibility(GONE);
        captions.onFollowChanged(this::showLatest);
        for(View control:new View[]{mute,hang,audio,latest})tapOnly(control);
        // A screen reader's order: name, status, words, Mute, Hang up, Audio.
        View[] order={name,faceTap,status,captions,latest,mute,hang,audio};
        for(View view:order)if(view.getId()==NO_ID)view.setId(View.generateViewId());
        for(int i=1;i<order.length;i++)order[i].setAccessibilityTraversalAfter(order[i-1].getId());
    }
    private int px(float dp){return Math.round(dp*density);}
    private static void tick(View view){view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);}
    /** Adds a view centred across the screen, at y dp down. */
    private void at(View view,float y,float w,float h){LayoutParams p=new LayoutParams(px(w),px(h),Gravity.TOP|Gravity.CENTER_HORIZONTAL);p.topMargin=px(y)-px(h)/2;addView(view,p);}
    private TextView line(float size,int color,Typeface type){
        TextView view=new TextView(getContext());view.setTextSize(size);view.setTextColor(color);view.setTypeface(type);view.setGravity(Gravity.CENTER);view.setIncludeFontPadding(false);
        view.setSingleLine(true);view.setEllipsize(android.text.TextUtils.TruncateAt.END);view.setHorizontallyScrolling(false);view.setMaxLines(1);
        float height=size*Math.max(1,getResources().getConfiguration().fontScale)*1.35f;
        LayoutParams p=new LayoutParams(-2,px(height),Gravity.TOP|Gravity.CENTER_HORIZONTAL);p.topMargin=px(nameY-height/2);addView(view,p);return view;
    }
    /** A drag that starts on a control, or on the face, is not a tap: scrolling never interrupts, mutes or hangs up. */
    @android.annotation.SuppressLint("ClickableViewAccessibility") // A tap still reaches onTouchEvent, which clicks.
    private static void tapOnly(View view){
        final float slop=ViewConfiguration.get(view.getContext()).getScaledTouchSlop();final float[] down=new float[2];final boolean[] moved={false};
        view.setOnTouchListener((v,e)->{
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:down[0]=e.getRawX();down[1]=e.getRawY();moved[0]=false;break;
                case MotionEvent.ACTION_POINTER_DOWN:moved[0]=true;break;
                case MotionEvent.ACTION_MOVE:if(Math.hypot(e.getRawX()-down[0],e.getRawY()-down[1])>slop)moved[0]=true;break;
            }
            if(!moved[0])return false;
            v.setPressed(false);v.cancelLongPress();return true;
        });
    }
    /**
     * The centre and body width, in dp, of the largest Bot face now on screen, or null. Read it before the screen is
     * replaced.
     */
    static float[] faceOn(List<BotAvatarView> faces){
        BotAvatarView best=null;for(BotAvatarView v:faces)if(v.isShown()&&v.getWidth()>0&&(best==null||v.getWidth()>best.getWidth()))best=v;
        if(best==null)return null;
        float density=best.getResources().getDisplayMetrics().density,width=Math.min(best.getWidth(),best.getHeight())*best.getScaleX();
        if(width<48*density)return null;
        int[] at=new int[2];best.getLocationInWindow(at);
        // BotAvatarView draws a list-sized face's body over .70 of its width.
        return new float[]{(at[0]+best.getWidth()*best.getScaleX()/2)/density,(at[1]+best.getHeight()*best.getScaleY()/2)/density,width*.76f*ART/density};
    }
    CaptionPane captions(){return captions;}
    boolean scrolledUp(){return captionsShown&&captions.scrolledUp();}
    void newest(){captions.newest();}
    void refreshAudio(){Context c=getContext();audio.icon(AudioRouteSheet.icon(c),22);audio.setContentDescription(AudioRouteSheet.label(c));}
    private void showLatest(){boolean up=scrolledUp(),animate=!first&&ValueAnimator.areAnimatorsEnabled();fade(latest,up,animate);fade(audio,live&&!up,animate);}

    void update(State s){
        boolean animate=!first&&ValueAnimator.areAnimatorsEnabled();
        Context context=getContext();
        boolean botSpoke=false;for(CaptionLog.Line l:s.lines)botSpoke|=!l.user;
        boolean words=s.captions&&botSpoke&&!s.connecting;
        captionsShown=words;live=!s.connecting;
        captions.sync(s.lines,s.bot,context.getString(R.string.speaker_you),words);
        fade(captions,words,animate);fade(rings,!words,animate);showLatest();

        // Name and status. The status goes under the face if it fits there, else it takes the name's line.
        float gap=6,header=words?RoundStage.captionFace(side)+gap:0;
        float nameRoom=RoundStage.width(side,nameY-10,nameY+10,6)-header;
        // While calling the line stands where Home had the name, with no side buttons to squeeze it.
        float underY=s.connecting?RoundStage.homeNameY(side):RoundStage.statusY(side);
        float underRoom=s.connecting?RoundStage.width(side,underY-9,underY+9,6):side-2*RoundStage.callSideX(side)-RoundStage.sideVisual(side)-6;
        CallStatus.Place place=null;
        if(!s.status.isEmpty()){
            if(!s.status.equals(lastStatusText)||words!=lastStatusWords||s.connecting!=lastStatusConnecting){
                lastStatusText=s.status;lastStatusWords=words;lastStatusConnecting=s.connecting;
                float normal=measure(status,s.status,13),small=measure(status,s.status,11);
                lastStatusPlace=CallStatus.place(normal,small,px(underRoom),words);
                lastStatusSize=lastStatusPlace==CallStatus.Place.UNDER?13:lastStatusPlace==CallStatus.Place.UNDER_SMALL||normal>px(nameRoom)?11:13;
            }
            place=lastStatusPlace;
            if(status.getTextSize()!=sp(lastStatusSize))status.setTextSize(lastStatusSize);
        }else if(!lastStatusText.isEmpty()){lastStatusText="";lastStatusPlace=null;}
        boolean onName=place==CallStatus.Place.NAME;
        if(!android.text.TextUtils.equals(name.getText(),s.bot)){name.setText(s.bot);name.setContentDescription(context.getString(R.string.ready_current_bot,s.bot));
            faceTap.setContentDescription(context.getString(R.string.call_interrupt,s.bot));}
        // The last words stay while the line fades out.
        if(place!=null&&!android.text.TextUtils.equals(status.getText(),s.status)){status.setText(s.status);status.setContentDescription(context.getString(R.string.call_status_description,s.status));}
        width(name,px(nameRoom));width(status,px(onName?nameRoom:underRoom));
        boolean named=!s.connecting&&!onName;
        fade(name,named,animate);fade(status,place!=null,animate);fade(mute,!s.connecting,animate);
        float headerShift=px(header/2)*(rtl?-1:1);
        move(name,headerShift,0,1,animate);
        if(place!=null)move(status,onName?headerShift:0,onName?0:px(underY-nameY),1,animate);

        // The face: into the rings while calling, up beside the header's text once the Bot speaks.
        float scale=s.connecting?CALLING:1,x=0,y=0;
        if(words){
            float text=Math.min(px(nameRoom),onName?measure(status,s.status,status.getTextSize()/sp(1)):name.getPaint().measureText(s.bot));
            scale=RoundStage.captionFace(side)/faceSize;x=-(text+px(gap))/2*(rtl?-1:1);y=px(nameY-RoundStage.callFaceY(side));
        }
        if(from!=null&&ValueAnimator.areAnimatorsEnabled()){
            float s0=from[2]/faceSize,x0=px(from[0]-side/2),y0=px(from[1]-RoundStage.callFaceY(side));
            face.setScaleX(s0);face.setScaleY(s0);face.setTranslationX(x0);face.setTranslationY(y0);
            move(face,x,y,scale,true,ENTER_MS);
            if(s.connecting)enterCalling();
            else for(View v:words?new View[]{mute,hang,audio}:new View[]{rings,mute,hang,audio})appear(v);
        }else move(face,x,y,scale,animate);
        from=null;
        float tapX=words?x:0,tapY=words?px(RoundStage.TOUCH/2-RoundStage.callFaceY(side)):0;
        move(faceTap,tapX,tapY,words?RoundStage.TOUCH/faceSize:1,false);
        faceTap.setClickable(!s.connecting);faceTap.setImportantForAccessibility(s.connecting?IMPORTANT_FOR_ACCESSIBILITY_NO:IMPORTANT_FOR_ACCESSIBILITY_YES);
        // The face rests while paused, and while muted unless the Bot is talking.
        face.running(s.visible&&!s.paused&&(!s.muted||s.speaking));
        rings.level(s.muted||s.paused||!ValueAnimator.areAnimatorsEnabled()?0:s.level);

        int look=s.paused?2:s.muted?1:0;
        if(look!=muteLook){muteLook=look;
            mute.fill(look==2?Look.primaryContainer:look==1?0xffffffff:Look.GLASS_FILL).icon(look==2?R.drawable.ic_m_play:look==1?R.drawable.ic_m_mic_off:R.drawable.ic_m_mic,22);
            mute.setImageTintList(look==1?android.content.res.ColorStateList.valueOf(0xff000000):null);
            mute.setContentDescription(context.getString(look==2?R.string.call_resume:look==1?R.string.call_unmute:R.string.call_mute));
            mute.setStateDescription(context.getString(look==2?R.string.call_paused_state:look==1?R.string.call_muted_state:R.string.call_mic_on_state));}
        first=false;
        lastFrame.captions=words;lastFrame.faceX=side/2+x/density;lastFrame.faceY=RoundStage.callFaceY(side)+y/density;lastFrame.face=faceSize*scale;
        lastFrame.hangX=side/2;lastFrame.hangY=RoundStage.hangUpY(side);lastFrame.hang=RoundStage.hangUp(side);
    }
    private void appear(View view){view.setAlpha(0);view.animate().alpha(1).setDuration(ENTER_MS);}
    /** The start of a call: Home's Call button slides over as Hang up, the rings spread from the face, "Calling…" fades in. */
    private void enterCalling(){
        float end=RoundStage.hangUp(side),visual=RoundStage.sideVisual(side),dx=px(RoundStage.homeBottomX(side)-side/2)*(rtl?-1:1),dy=px(RoundStage.homeBottomY(side)-RoundStage.hangUpY(side));
        calling.setVisibility(VISIBLE);calling.setTranslationX(dx);calling.setTranslationY(dy);
        calling.animate().translationX(0).translationY(0).scaleX(end/visual).scaleY(end/visual).rotation(135).alpha(0).setDuration(ENTER_MS).setInterpolator(new DecelerateInterpolator()).withEndAction(()->calling.setVisibility(GONE));
        hang.setTranslationX(dx);hang.setTranslationY(dy);hang.setScaleX(visual/end);hang.setScaleY(visual/end);hang.setRotation(-135);
        hang.animate().translationX(0).translationY(0).scaleX(1).scaleY(1).rotation(0).setDuration(ENTER_MS).setInterpolator(new DecelerateInterpolator());
        float edge=faceSize*CALLING/RoundStage.innerRing(side);
        rings.setPivotX(px(side)/2f);rings.setPivotY(px(RoundStage.callFaceY(side)));rings.setScaleX(edge);rings.setScaleY(edge);rings.setAlpha(0);
        rings.animate().scaleX(1).scaleY(1).alpha(1).setDuration(ENTER_MS).setInterpolator(new DecelerateInterpolator());
        if(status.getVisibility()==VISIBLE)appear(status);
    }
    private float sp(float value){return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,value,getResources().getDisplayMetrics());}
    private float measure(TextView view,String text,float size){measurePaint.set(view.getPaint());measurePaint.setTextSize(sp(size));return measurePaint.measureText(text);}
    /** Only alpha is animated here, so a move under way on the same view carries on. */
    private static void fade(View view,boolean shown,boolean animate){
        if(Boolean.valueOf(shown).equals(view.getTag(R.id.call_shown)))return;view.setTag(R.id.call_shown,shown);
        if(shown)view.setVisibility(VISIBLE);
        if(animate)view.animate().alpha(shown?1:0).setDuration(MOVE_MS).withEndAction(()->{if(Boolean.FALSE.equals(view.getTag(R.id.call_shown)))view.setVisibility(INVISIBLE);});
        else{view.setAlpha(shown?1:0);view.setVisibility(shown?VISIBLE:INVISIBLE);}
    }
    /** setMaxWidth lays out again even when nothing changed, and snapshots arrive many times a second. */
    private static void width(TextView view,int max){if(view.getMaxWidth()!=max)view.setMaxWidth(max);}
    /** Ease out from wherever the view is now, so a new state takes over mid-move. Unchanged targets are left alone. */
    private static void move(View view,float x,float y,float scale,boolean animate){move(view,x,y,scale,animate,MOVE_MS);}
    private static void move(View view,float x,float y,float scale,boolean animate,long duration){
        float[] was=(float[])view.getTag(R.id.call_target);
        if(was!=null&&was[0]==x&&was[1]==y&&was[2]==scale)return;
        if(was==null){was=new float[3];view.setTag(R.id.call_target,was);}
        was[0]=x;was[1]=y;was[2]=scale;
        if(animate)view.animate().translationX(x).translationY(y).scaleX(scale).scaleY(scale).setDuration(duration).setInterpolator(new DecelerateInterpolator());
        else{view.setTranslationX(x);view.setTranslationY(y);view.setScaleX(scale);view.setScaleY(scale);}
    }
    /** Two thin rings round the face. They swell a little with the sound, redrawn only when a new level arrives. */
    private final class Rings extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);private final int color;private float shown;
        Rings(Context context,int botColor){super(context);color=botColor;paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.5f*density);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        void level(float value){
            float to=Float.isFinite(value)?(float)Math.sqrt(Math.max(0,Math.min(1,value))):0,next=to==0?0:shown+(to-shown)*.5f;
            if(next!=shown){shown=next;if(getVisibility()==VISIBLE)invalidate();}
        }
        @Override protected void onDraw(Canvas canvas){
            float x=getWidth()/2f,y=RoundStage.callFaceY(side)*density,grow=density/2;
            paint.setColor(Look.alpha(color,.38f));canvas.drawCircle(x,y,RoundStage.innerRing(side)*grow*(1+shown*.04f),paint);
            paint.setColor(Look.alpha(color,.24f));canvas.drawCircle(x,y,RoundStage.outerRing(side)*grow*(1+shown*.06f),paint);
        }
    }
}
