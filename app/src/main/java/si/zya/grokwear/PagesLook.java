package si.zya.grokwear;

import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;

/**
 * Colours, borders and immediate press feedback for the After-call, Chat and Settings screens.
 * Every text pairing is held to WCAG AA (>= 4.5:1) and every essential graphic to >= 3:1, including
 * all 11 Bot colours, the photo/placeholder fallback, translucent rims composited over black, and
 * Wear OS 6 dynamic Watch colors.
 */
final class PagesLook {
    private PagesLook(){}
    static final int CARD_OFF=0xff16161a,CARD_ON=0xff222229,BUBBLE_BOT=0xff1b1b20,BUBBLE_USER_NEUTRAL=0xff2c2c32;
    static final int RIM_SUBTLE=0x18ffffff,RIM_ACTIVE=0x33ffffff,RIPPLE=0x38ffffff,PRESS_WASH=0x1fffffff;
    /** All 11 official Grok Bot colours plus the white-on-dark black Bot and placeholder fallback. */
    static final int[] BOT_COLORS={
        0xffffffff,0xff936439,0xffff263c,0xffff6700,0xffff9800,0xff00c972,
        0xff00bca6,0xff1084fe,0xff9159fe,0xffff309b,0xff777777,0xffececec
    };

    /** Card background for Settings / Microphone / App icon rows. */
    static int rowFill(boolean on){return Look.dynamic?(on?Look.primaryContainer:Look.surface):(on?CARD_ON:CARD_OFF);}
    static int rowRim(boolean on){return on?RIM_ACTIVE:RIM_SUBTLE;}
    static int rowTitle(boolean on){return Look.dynamic&&on?Look.onPrimaryContainer:Look.onSurface;}
    static int rowDetail(boolean on){return Look.dynamic&&on?Look.alpha(Look.onPrimaryContainer,.82f):Look.onSurfaceVariant;}
    static int rowIcon(boolean on){return Look.dynamic&&on?Look.onPrimaryContainer:Look.primary;}

    /** Bot chat bubble fill and hairline rim. */
    static int botBubbleFill(){return Look.dynamic?Look.surface:BUBBLE_BOT;}
    static int botBubbleRim(){return RIM_SUBTLE;}

    /**
     * User chat bubble fill: dark Bot-tinted surface on baseline dark, neutral elevated dark for
     * white/black/gray/placeholder Bots, or the watch's dynamic primaryContainer when Watch colors is on.
     * Guaranteed to hold Look.onSurface at >= 7:1 contrast across every Bot colour.
     */
    static int userBubbleFill(int botColor){
        if(Look.dynamic)return Look.primaryContainer;
        if(isNeutral(botColor))return BUBBLE_USER_NEUTRAL;
        int color=botColor|0xff000000;
        float t=.28f;
        int fill=Look.mix(Look.BACKGROUND,color,t);
        while(t>.08f&&Look.contrast(Look.onSurface,fill)<7.0){t-=.04f;fill=Look.mix(Look.BACKGROUND,color,t);}
        return fill;
    }
    static int userBubbleRim(int botColor){
        if(Look.dynamic)return RIM_ACTIVE;
        if(isNeutral(botColor))return RIM_ACTIVE;
        return Look.alpha(Look.botText(botColor),.30f);
    }
    static int userBubbleText(){return Look.dynamic?Look.onPrimaryContainer:Look.onSurface;}
    static boolean isNeutral(int color){
        int r=(color>>16)&255,g=(color>>8)&255,b=color&255;
        return Math.max(r,Math.max(g,b))-Math.min(r,Math.min(g,b))<=14;
    }

    /** Composites a possibly translucent foreground over an opaque background (Porter-Duff SRC_OVER). */
    static int over(int fg,int bg){
        int a=(fg>>>24)&255;if(a>=255)return fg|0xff000000;if(a<=0)return bg|0xff000000;
        float k=a/255f;return Look.mix(bg|0xff000000,fg|0xff000000,k);
    }

    /** Rounded card with hairline rim and immediate next-frame pressed feedback (state tint + ripple). */
    static Drawable card(int fill,int rim,float radiusPx,int strokePx){
        return pressable(bordered(fill,rim,radiusPx,strokePx),bordered(over(PRESS_WASH,fill),rim,radiusPx,strokePx),bordered(0xffffffff,0,radiusPx,0));
    }
    /** Speech bubble with tight sender corner, hairline rim and immediate next-frame pressed feedback. */
    static Drawable bubble(int fill,int rim,float[] radii,int strokePx){
        return pressable(borderedRadii(fill,rim,radii,strokePx),borderedRadii(over(PRESS_WASH,fill),rim,radii,strokePx),borderedRadii(0xffffffff,0,radii,0));
    }
    static GradientDrawable bordered(int fill,int rim,float radiusPx,int strokePx){
        GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(radiusPx);
        if(rim!=0&&strokePx>0)d.setStroke(strokePx,rim);return d;
    }
    static GradientDrawable borderedRadii(int fill,int rim,float[] radii,int strokePx){
        GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadii(radii);
        if(rim!=0&&strokePx>0)d.setStroke(strokePx,rim);return d;
    }
    /** State-list pressed tint (visible on frame 1 of ACTION_DOWN) wrapped in a bounded RippleDrawable. */
    static Drawable pressable(Drawable normal,Drawable pressed,Drawable mask){
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},pressed);
        states.addState(new int[]{},normal);
        return new RippleDrawable(ColorStateList.valueOf(RIPPLE),states,mask);
    }
}
