package si.zya.grokwear;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.text.BidiFormatter;
import android.text.Layout;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Touch-safe, OLED-dark row primitives for Settings, Microphone and App icon.
 * Each clickable row is an unscaled TouchRow (>= 52 dp, or 62 dp at fontScale > 1.2) whose decorative
 * inner card is tagged EdgeScale.VISUAL_TAG so EdgeScale shrinks only the drawing near the round edge,
 * never the touch target. Pressed state and ripple hotspots forward immediately on frame 1.
 */
final class SettingsRows {
    private SettingsRows(){}
    static final int MIN_ROW_DP=52,LARGE_ROW_DP=62;

    /** Unscaled clickable wrapper that forwards pressed state and ripple hotspot straight to its visual child. */
    static final class TouchRow extends FrameLayout {
        private View visual;
        TouchRow(Context context){this(context,null);}
        TouchRow(Context context,AttributeSet attrs){super(context,attrs);setClickable(true);setFocusable(true);}
        void setVisual(View child){visual=child;child.setTag(EdgeScale.VISUAL_TAG);child.setDuplicateParentStateEnabled(true);}
        @Override public void drawableHotspotChanged(float x,float y){
            super.drawableHotspotChanged(x,y);
            if(visual!=null)visual.drawableHotspotChanged(x-visual.getLeft(),y-visual.getTop());
        }
    }

    static int minHeightPx(Context context){
        float d=context.getResources().getDisplayMetrics().density;
        float fs=context.getResources().getConfiguration().fontScale;
        return Math.round((fs>1.2f?LARGE_ROW_DP:MIN_ROW_DP)*d);
    }

    /** Bot face and name header at the top of Settings, matching Apple Watch 1.34. */
    static void botHeader(Context context,LinearLayout body,BotAvatarView face,String botName){
        float d=context.getResources().getDisplayMetrics().density;
        float fs=context.getResources().getConfiguration().fontScale;
        LinearLayout header=new LinearLayout(context);
        header.setTag("hero");
        header.setOrientation(LinearLayout.VERTICAL);
        header.setGravity(Gravity.CENTER_HORIZONTAL);
        header.setPadding(Math.round(8*d),Math.round(6*d),Math.round(8*d),Math.round(8*d));
        int facePx=Math.round((fs>1.2f?40:48)*d);
        face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(face,new LinearLayout.LayoutParams(facePx,facePx));
        TextView name=new TextView(context);
        name.setText(BidiFormatter.getInstance().unicodeWrap(botName==null?"":botName));
        name.setTextSize(fs>1.2f?14.5f:16f);
        name.setTextColor(Look.onSurface);
        name.setTypeface(MainActivity.font(600));
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);
        name.setIncludeFontPadding(false);
        name.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
        name.setAccessibilityHeading(true);
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,-2);
        np.topMargin=Math.round(6*d);
        header.addView(name,np);
        body.addView(header,new LinearLayout.LayoutParams(-1,-2));
    }

    /** Builds an unscaled touch-safe choice/navigation row and returns the inner visual LinearLayout (for iconRow). */
    static LinearLayout choiceRow(
        Context context,LinearLayout body,String name,String detail,int icon,Boolean picked,Runnable onChoose
    ){
        float d=context.getResources().getDisplayMetrics().density;
        boolean on=picked!=null&&picked;
        int minH=minHeightPx(context),stroke=Math.max(1,Math.round(d));

        TouchRow row=new TouchRow(context);
        row.setMinimumHeight(minH);
        LinearLayout card=new LinearLayout(context);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPaddingRelative(Math.round(14*d),Math.round(9*d),Math.round(12*d),Math.round(9*d));
        card.setMinimumHeight(minH);
        card.setBackground(PagesLook.card(PagesLook.rowFill(on),PagesLook.rowRim(on),24*d,stroke));
        row.setVisual(card);

        if(icon!=0){
            ImageView glyph=new ImageView(context);
            Drawable gd=context.getDrawable(icon).mutate();
            gd.setTint(PagesLook.rowIcon(on));
            glyph.setImageDrawable(gd);
            glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            card.addView(glyph,new LinearLayout.LayoutParams(Math.round(20*d),Math.round(20*d)));
        }

        LinearLayout words=wordsColumn(context,name,detail,PagesLook.rowTitle(on),PagesLook.rowDetail(on),4);
        LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(0,-2,1);
        wp.setMarginStart(icon!=0?Math.round(10*d):0);
        wp.setMarginEnd(Math.round(6*d));
        card.addView(words,wp);

        if(picked!=null){
            View mark=new View(context);
            mark.setBackground(new RadioDrawable(on,d));
            mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            card.addView(mark,new LinearLayout.LayoutParams(Math.round(20*d),Math.round(20*d)));
        }

        row.addView(card,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER_VERTICAL));
        row.setContentDescription(detail==null||detail.isEmpty()?name:name+". "+detail);
        if(picked!=null)row.setStateDescription(context.getString(on?R.string.state_selected:R.string.state_not_selected));
        row.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(host,info);
                if(picked==null)info.setClassName(Button.class.getName());
                else{info.setClassName(android.widget.RadioButton.class.getName());info.setCheckable(true);info.setChecked(on);}
            }
        });
        row.setOnClickListener(v->{v.performHapticFeedback(HapticFeedbackConstants.CONFIRM);onChoose.run();});
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);
        rp.topMargin=Math.round(4*d);
        body.addView(row,rp);
        return card;
    }

    /** Builds an unscaled touch-safe switch row with OLED-dark surfaces and Material 3 switch glyph. */
    static void switchRow(
        Context context,LinearLayout body,String name,String detail,boolean on,int icon,boolean rtl,Runnable onToggle
    ){
        float d=context.getResources().getDisplayMetrics().density;
        int minH=minHeightPx(context),stroke=Math.max(1,Math.round(d));

        TouchRow row=new TouchRow(context);
        row.setMinimumHeight(minH);
        LinearLayout card=new LinearLayout(context);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPaddingRelative(Math.round(14*d),Math.round(9*d),Math.round(12*d),Math.round(9*d));
        card.setMinimumHeight(minH);
        card.setBackground(PagesLook.card(PagesLook.rowFill(on),PagesLook.rowRim(on),24*d,stroke));
        row.setVisual(card);

        ImageView glyph=new ImageView(context);
        Drawable gd=context.getDrawable(icon).mutate();
        gd.setTint(PagesLook.rowIcon(on));
        glyph.setImageDrawable(gd);
        glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(glyph,new LinearLayout.LayoutParams(Math.round(20*d),Math.round(20*d)));

        LinearLayout words=wordsColumn(context,name,detail,PagesLook.rowTitle(on),PagesLook.rowDetail(on),3);
        LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(0,-2,1);
        wp.setMarginStart(Math.round(10*d));wp.setMarginEnd(Math.round(8*d));
        card.addView(words,wp);

        View knob=new View(context);
        knob.setBackground(new SwitchDrawable(on,rtl,d));
        knob.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(knob,new LinearLayout.LayoutParams(Math.round(34*d),Math.round(20*d)));

        row.addView(card,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER_VERTICAL));
        row.setContentDescription(name+". "+detail);
        row.setStateDescription(context.getString(on?R.string.state_on:R.string.state_off));
        row.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(host,info);
                info.setClassName(Switch.class.getName());info.setCheckable(true);info.setChecked(on);
            }
        });
        row.setOnClickListener(v->{v.performHapticFeedback(HapticFeedbackConstants.CONFIRM);onToggle.run();});
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);
        rp.topMargin=Math.round(4*d);
        body.addView(row,rp);
    }

    /** Single-line action row (Report a problem, Sign out, Back, Get update) in the same touch-safe card style. */
    static void actionRow(
        Context context,LinearLayout body,String label,int iconRes,int tint,Runnable onClick
    ){
        float d=context.getResources().getDisplayMetrics().density;
        int minH=minHeightPx(context),stroke=Math.max(1,Math.round(d));

        TouchRow row=new TouchRow(context);
        row.setMinimumHeight(minH);
        LinearLayout card=new LinearLayout(context);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPaddingRelative(Math.round(14*d),Math.round(10*d),Math.round(14*d),Math.round(10*d));
        card.setMinimumHeight(minH);
        card.setBackground(PagesLook.card(PagesLook.rowFill(false),PagesLook.rowRim(false),24*d,stroke));
        row.setVisual(card);

        if(iconRes!=0){
            ImageView glyph=new ImageView(context);
            Drawable gd=context.getDrawable(iconRes).mutate();
            gd.setTint(tint);
            glyph.setImageDrawable(gd);
            glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            card.addView(glyph,new LinearLayout.LayoutParams(Math.round(20*d),Math.round(20*d)));
        }

        TextView text=new TextView(context);
        text.setText(label);
        text.setTextSize(context.getResources().getConfiguration().fontScale>1.2f?13.5f:Look.LABEL_M);
        text.setTextColor(tint==Look.primary?Look.onSurface:tint);
        text.setTypeface(MainActivity.font(500));
        text.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        text.setSingleLine(true);text.setHorizontallyScrolling(false);text.setEllipsize(TextUtils.TruncateAt.END);
        text.setIncludeFontPadding(false);
        text.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,-2,1);
        tp.setMarginStart(iconRes!=0?Math.round(10*d):0);
        card.addView(text,tp);

        row.addView(card,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER_VERTICAL));
        row.setContentDescription(label);
        row.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(host,info);
                info.setClassName(Button.class.getName());
            }
        });
        row.setOnClickListener(v->{v.performHapticFeedback(HapticFeedbackConstants.CONFIRM);onClick.run();});
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);
        rp.topMargin=Math.round(4*d);
        body.addView(row,rp);
    }

    private static LinearLayout wordsColumn(Context context,String name,String detail,int titleColor,int detailColor,int detailMaxLines){
        float d=context.getResources().getDisplayMetrics().density;
        LinearLayout words=new LinearLayout(context);words.setOrientation(LinearLayout.VERTICAL);
        TextView title=new TextView(context);
        title.setText(name);title.setTextSize(Look.LABEL_M);title.setTextColor(titleColor);
        title.setTypeface(MainActivity.font(500));title.setGravity(Gravity.START);title.setIncludeFontPadding(false);
        title.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
        words.addView(title,new LinearLayout.LayoutParams(-1,-2));
        if(detail!=null&&!detail.isEmpty()){
            TextView under=new TextView(context);
            under.setText(detail);under.setTextSize(Look.BODY_S);under.setTextColor(detailColor);
            under.setGravity(Gravity.START);under.setMaxLines(detailMaxLines);under.setEllipsize(TextUtils.TruncateAt.END);
            under.setIncludeFontPadding(false);under.setPadding(0,Math.round(2*d),0,0);
            under.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
            words.addView(under,new LinearLayout.LayoutParams(-1,-2));
        }
        return words;
    }

    /** Material 3 radio button: outlined ring, with a filled dot when selected. Zero allocation in draw(). */
    static final class RadioDrawable extends Drawable {
        private final boolean on;private final float density;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        RadioDrawable(boolean on,float density){this.on=on;this.density=density;}
        @Override public void draw(Canvas canvas){
            Rect b=getBounds();float stroke=2*density,r=Math.min(b.width(),b.height())/2f-stroke/2f;
            int ink=on?(Look.dynamic?Look.onPrimaryContainer:Look.primary):Look.outline;
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(stroke);paint.setColor(ink);
            canvas.drawCircle(b.exactCenterX(),b.exactCenterY(),r,paint);
            if(on){paint.setStyle(Paint.Style.FILL);canvas.drawCircle(b.exactCenterX(),b.exactCenterY(),Math.max(2*density,r-4*density),paint);}
        }
        @Override public void setAlpha(int alpha){paint.setAlpha(alpha);}
        @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }

    /** Material 3 switch: filled track + large thumb when on; dark fill + outlined track + small thumb when off. Zero allocation in draw(). */
    static final class SwitchDrawable extends Drawable {
        private final boolean on,rtl;private final float density;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF track=new RectF();
        SwitchDrawable(boolean on,boolean rtl,float density){this.on=on;this.rtl=rtl;this.density=density;}
        @Override public void draw(Canvas canvas){
            Rect b=getBounds();float h=b.height(),r=h/2f,stroke=1.8f*density;
            track.set(b.left+stroke/2f,b.top+stroke/2f,b.right-stroke/2f,b.bottom-stroke/2f);
            if(on){
                paint.setStyle(Paint.Style.FILL);paint.setColor(Look.primary);
                canvas.drawRoundRect(track,r,r,paint);
                paint.setColor(Look.onPrimary);
                canvas.drawCircle(rtl?b.left+r:b.right-r,b.top+r,Math.max(3*density,r-3.5f*density),paint);
            }else{
                paint.setStyle(Paint.Style.FILL);paint.setColor(0xff101012);
                canvas.drawRoundRect(track,r,r,paint);
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(stroke);paint.setColor(Look.outline);
                canvas.drawRoundRect(track,r,r,paint);
                paint.setStyle(Paint.Style.FILL);paint.setColor(Look.onSurfaceVariant);
                canvas.drawCircle(rtl?b.right-r:b.left+r,b.top+r,Math.max(2.5f*density,r-5.5f*density),paint);
            }
        }
        @Override public void setAlpha(int alpha){paint.setAlpha(alpha);}
        @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
