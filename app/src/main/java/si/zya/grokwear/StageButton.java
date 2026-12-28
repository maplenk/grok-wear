package si.zya.grokwear;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.*;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;

/** A round control on Home or in a call: translucent glass, or a solid colour such as hang up. Always at least 48 dp to touch. */
final class StageButton extends ImageButton {
    private final float density,visual,touch;private Drawable glyph;private int fill;
    /** visualDp is the drawn circle; the view itself is touchDp square. */
    StageButton(Context context,float visualDp,float touchDp){super(context);density=getResources().getDisplayMetrics().density;visual=visualDp;touch=Math.max(RoundStage.TOUCH,touchDp);
        setScaleType(ScaleType.CENTER);setPadding(0,0,0,0);setHapticFeedbackEnabled(true);fill(Look.GLASS_FILL);}
    private int px(float dp){return Math.round(dp*density);}
    StageButton fill(int color){if(color==fill&&getBackground()!=null)return this;fill=color;
        GradientDrawable circle=new GradientDrawable();circle.setShape(GradientDrawable.OVAL);circle.setColor(color);if(color>>>24!=255)circle.setStroke(Math.max(1,px(1)),Look.GLASS_RIM);
        GradientDrawable mask=new GradientDrawable();mask.setShape(GradientDrawable.OVAL);mask.setColor(0xffffffff);
        setBackground(new InsetDrawable(new RippleDrawable(ColorStateList.valueOf(0x40ffffff),circle,mask),px((touch-visual)/2)));return this;}
    StageButton icon(int drawable,float sizeDp){glyph=getContext().getDrawable(drawable).mutate();glyph.setTint(0xffffffff);
        LayerDrawable sized=new LayerDrawable(new Drawable[]{glyph});sized.setLayerSize(0,px(sizeDp),px(sizeDp));sized.setLayerGravity(0,Gravity.CENTER);setImageDrawable(sized);return this;}
    /** label is what TalkBack reads. The click ticks the watch, as every other button does. */
    StageButton action(CharSequence label,Runnable run){setContentDescription(label);setOnClickListener(v->{v.performHapticFeedback(HapticFeedbackConstants.CONFIRM);run.run();});return this;}
    /** Adds it to a stage the size of the screen, centred at x and y dp. x counts from the start edge, so it mirrors in right-to-left. */
    void place(FrameLayout stage,float x,float y){FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(px(touch),px(touch),Gravity.TOP|Gravity.START);p.setMarginStart(px(x-touch/2));p.topMargin=px(y-touch/2);stage.addView(this,p);}
    @Override public CharSequence getAccessibilityClassName(){return android.widget.Button.class.getName();}
}
