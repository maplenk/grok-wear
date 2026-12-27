package si.zya.grokwear;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.text.BidiFormatter;
import android.text.Layout;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * After-call screen matching Apple Watch 1.34: static HOME glow, small happy face between the top controls,
 * "Call ended" and the real length in the middle (plus confirmed transcript status), wide Done button at the
 * bottom where Hang up was, Chat/Transcript at top start and Call again at top end. All three ignore taps
 * for 700 ms, and arriving from a call cross-fades smoothly without a blank frame.
 */
final class AfterCallStage {
    private AfterCallStage(){}

    /** Captures the outgoing call screen once before swapping views so After-call cross-fades seamlessly. */
    static Bitmap capture(View view){
        if(view==null||view.getWidth()<=0||view.getHeight()<=0)return null;
        try{
            // The call screen is opaque black, so RGB_565 halves crossfade snapshot RAM (412 KB vs 824 KB at 454 px).
            Bitmap shot=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.RGB_565);
            view.draw(new Canvas(shot));
            return shot;
        }catch(RuntimeException|OutOfMemoryError ignored){return null;}
    }

    static void build(
        Context context,FrameLayout root,int side,boolean round,float fontScale,
        int botColor,String durationLine,int syncRes,boolean hasWords,boolean staging,
        AfterCall.TapGuard guard,Bitmap callSnapshot,
        BotAvatarView face,Runnable onChat,Runnable onCallAgain,Runnable onDone
    ){
        float density=context.getResources().getDisplayMetrics().density;
        int strokePx=Math.max(1,Math.round(density));
        float visual=RoundStage.sideVisual(side);
        float topX=RoundStage.homeTopX(side),topY=RoundStage.homeTopY(side);
        float hangY=RoundStage.hangUpY(side);

        // 1. Static Bot-coloured HOME glow on its own bottom View.
        View glow=new View(context);
        glow.setBackground(new GlowDrawable(GlowDrawable.Kind.HOME,botColor));
        glow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root.addView(glow,0,new FrameLayout.LayoutParams(-1,-1));

        // 2. Small happy face in the clear gap between the top start/end StageButtons, below TimeArc.
        float topGapDp=Math.max(0,(side-2*topX)-RoundStage.TOUCH);
        float faceDp=Math.min(Math.max(28,topGapDp-8),side<200?34:42);
        float faceTopDp=Math.max(RoundStage.clockY(side)+10,topY-faceDp/2f);
        float textTopDp=faceTopDp+faceDp+4;
        boolean showFace=topGapDp>=34&&(fontScale<=1.2f||side>=205);
        if(showFace){
            int facePx=Math.round(faceDp*density);
            face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            face.setLively(true,.78f);
            FrameLayout.LayoutParams fp=new FrameLayout.LayoutParams(facePx,facePx,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            fp.topMargin=Math.round(faceTopDp*density);
            root.addView(face,fp);
        }else{
            textTopDp=topY+visual/2f-4;
        }

        // 3. Bottom wide Done pill centred where Hang up was.
        float doneH=Math.max(RoundStage.TOUCH,Math.min(50f,RoundStage.hangUp(side)));
        float doneTopDp=hangY-doneH/2f;
        float doneGapDp=Math.max(6f,side-(hangY+doneH/2f));
        float doneW=round?Math.min(side*.68f,EdgeScale.edgeWidth(side/2f,doneH,doneGapDp,EdgeScale.EDGE_CLEAR)):side*.68f;
        doneW=Math.max(doneH,doneW);

        // 4. Middle summary text ("Call ended", length, and confirmed transcript status), strictly above Done.
        float textBottomDp=doneTopDp-4;
        float bandDp=Math.max(54,textBottomDp-textTopDp);
        float widthDp=round?Math.max(96,RoundStage.width(side,textTopDp+8,textBottomDp-4,8)):side*.84f;
        boolean compact=fontScale>1.15f||side<200;
        boolean tight=fontScale>1.2f&&side<200;

        ScrollView middleScroll=new ScrollView(context);
        middleScroll.setFillViewport(true);
        middleScroll.setVerticalScrollBarEnabled(false);
        middleScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout content=new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        middleScroll.addView(content,new ScrollView.LayoutParams(-1,-2));

        TextView heading=label(context,context.getString(R.string.after_call_ended),tight?13.5f:compact?15f:16.5f,Look.onSurface,MainActivity.font(600));
        heading.setSingleLine(true);heading.setHorizontallyScrolling(false);heading.setEllipsize(TextUtils.TruncateAt.END);
        heading.setAccessibilityHeading(true);
        if(durationLine!=null&&!durationLine.isEmpty())heading.setContentDescription(context.getString(R.string.after_call_ended_time,durationLine));
        content.addView(heading,new LinearLayout.LayoutParams(-1,-2));

        if(durationLine!=null&&!durationLine.isEmpty()){
            TextView len=label(context,BidiFormatter.getInstance().unicodeWrap(durationLine),tight?11.5f:compact?13f:14.5f,Look.onSurfaceVariant,MainActivity.font(500));
            len.setSingleLine(true);len.setHorizontallyScrolling(false);len.setEllipsize(TextUtils.TruncateAt.END);
            len.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
            lp.topMargin=Math.round((tight?1:2)*density);
            content.addView(len,lp);
        }

        if(syncRes!=0){
            int syncColor=syncRes==R.string.after_call_saved?Look.tertiary:syncRes==R.string.after_call_not_saved?Look.error:Look.onSurfaceVariant;
            TextView sync=label(context,context.getString(syncRes),tight?10.5f:compact?11f:12f,syncColor,MainActivity.font(400));
            sync.setMaxLines(2);sync.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);
            sp.topMargin=Math.round((tight?1:3)*density);
            content.addView(sync,sp);
        }

        FrameLayout.LayoutParams box=new FrameLayout.LayoutParams(Math.round(widthDp*density),Math.round(bandDp*density),Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        box.topMargin=Math.round(textTopDp*density);
        root.addView(middleScroll,box);

        // 5. Top start: Chat / Transcript (same position as Home's Chat button), guarded for 700 ms.
        StageButton chat=new StageButton(context,visual,RoundStage.TOUCH)
            .icon(hasWords?R.drawable.ic_m_history:R.drawable.ic_m_chat,20);
        chat.setContentDescription(context.getString(hasWords?R.string.action_transcript:R.string.action_open_chat));
        chat.setOnClickListener(v->{
            if(!guard.allowAction())return;
            v.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
            onChat.run();
        });
        chat.place(root,topX,topY);

        // 6. Top end: Call again, guarded for 700 ms and disabled while history is saving.
        StageButton redial=new StageButton(context,visual,RoundStage.TOUCH)
            .icon(R.drawable.ic_m_call,20);
        redial.setContentDescription(context.getString(R.string.action_call_again));
        if(staging){redial.setEnabled(false);redial.setAlpha(.45f);}
        redial.setOnClickListener(v->{
            if(!guard.allowRedial(staging))return;
            v.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
            onCallAgain.run();
        });
        redial.place(root,side-topX,topY);

        // 7. Bottom centre: wide Done pill where Hang up was, guarded for 700 ms, returns to this Bot's Home page.
        Button done=new Button(context);
        done.setText(R.string.action_done);
        done.setTextSize(compact?14f:15.5f);
        done.setTextColor(Look.onSurface);
        done.setTypeface(MainActivity.font(600));
        done.setAllCaps(false);done.setIncludeFontPadding(false);
        done.setMinHeight(0);done.setMinimumHeight(0);
        done.setPadding(Math.round(16*density),0,Math.round(16*density),0);
        done.setSingleLine(true);done.setHorizontallyScrolling(false);done.setEllipsize(TextUtils.TruncateAt.END);
        done.setStateListAnimator(null);done.setElevation(0);
        done.setContentDescription(context.getString(R.string.action_done));
        done.setBackground(PagesLook.card(Look.GLASS_FILL,Look.GLASS_RIM,doneH/2f*density,strokePx));
        done.setOnClickListener(v->{
            if(!guard.allowAction())return;
            v.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
            onDone.run();
        });
        FrameLayout.LayoutParams dpLayout=new FrameLayout.LayoutParams(Math.round(doneW*density),Math.round(doneH*density),Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        dpLayout.topMargin=Math.round(doneTopDp*density);
        root.addView(done,dpLayout);

        // 8. Cross-fade directly from the previous call screen without a blank frame.
        if(callSnapshot!=null&&!callSnapshot.isRecycled()){
            ImageView crossfade=new ImageView(context);
            crossfade.setImageBitmap(callSnapshot);
            crossfade.setScaleType(ImageView.ScaleType.FIT_XY);
            crossfade.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            root.addView(crossfade,new FrameLayout.LayoutParams(-1,-1));
            crossfade.animate().alpha(0f).setDuration(240).setInterpolator(new DecelerateInterpolator()).withEndAction(()->{
                root.removeView(crossfade);
                crossfade.setImageDrawable(null);
                callSnapshot.recycle();
            }).start();
        }
    }

    private static TextView label(Context context,CharSequence text,float sp,int color,Typeface font){
        TextView v=new TextView(context);
        v.setText(text);v.setTextSize(sp);v.setTextColor(color);v.setTypeface(font);
        v.setGravity(Gravity.CENTER);v.setIncludeFontPadding(false);
        v.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
        return v;
    }
}
