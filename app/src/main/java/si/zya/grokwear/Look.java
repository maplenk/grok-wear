package si.zya.grokwear;

import android.content.Context;
import android.os.Build;

/**
 * The app's Material 3 colours for Wear OS: the watch's own dynamic palette when enabled (Wear OS 6, API 36+,
 * from the watch face), else Grok Wear's dark scheme. Read once per screen draw, so a palette change or the
 * Settings switch shows on the next screen.
 */
final class Look {
    private Look(){}
    static int primary,primaryDim,onPrimary,primaryContainer,onPrimaryContainer,
        secondary,secondaryContainer,onSecondaryContainer,tertiary,tertiaryContainer,onTertiaryContainer,
        surfaceLow,surface,surfaceHigh,onSurface,onSurfaceVariant,outline,outlineVariant,
        error,onError,errorContainer,onErrorContainer;
    static final int BACKGROUND=0xff000000;
    // Home and calls, measured on the Apple Watch app. Hang up and the star carry icons, never text.
    static final int GLASS_FILL=0x26ffffff,GLASS_RIM=0x2effffff,HANG_UP=0xfffd5558,STAR=0xffdb941e;
    static boolean dynamic;
    static{baseline();}

    /** Neutral controls leave colour to Bot identities and live status. */
    static void baseline(){
        dynamic=false;
        primary=0xfffafafa;primaryDim=0xffdedee2;onPrimary=0xff101012;primaryContainer=0xff414146;onPrimaryContainer=0xfffafafa;
        secondary=0xffe8e8ea;secondaryContainer=0xff323236;onSecondaryContainer=0xffe8e8ea;
        tertiary=0xffc4eed0;tertiaryContainer=0xff0f5223;onTertiaryContainer=0xffc4eed0;
        surfaceLow=0xff111113;surface=0xff202022;surfaceHigh=0xff303033;onSurface=0xfffafafa;onSurfaceVariant=0xffb4b4ba;outline=0xff919197;outlineVariant=0xff414144;
        error=0xfff2b8b5;onError=0xff601410;errorContainer=0xff8c1d18;onErrorContainer=0xfff9dedc;
    }

    static boolean watchColors(Context context){try{return context.getSharedPreferences("grokwear_ui",Context.MODE_PRIVATE).getBoolean("watch_colors",false);}catch(RuntimeException unavailable){return false;}}
    static void setWatchColors(Context context,boolean on){try{context.getSharedPreferences("grokwear_ui",Context.MODE_PRIVATE).edit().putBoolean("watch_colors",on).apply();}catch(RuntimeException ignored){}}
    /** Dynamic colour exists on phones from API 31, but Wear OS only fills it from the watch face from Wear OS 6. */
    static boolean dynamicAvailable(){return Build.VERSION.SDK_INT>=36;}

    static void load(Context context,boolean preview){
        baseline();
        if(preview||!dynamicAvailable()||!watchColors(context))return;
        try{
            primary=c(context,android.R.color.system_accent1_100);primaryDim=c(context,android.R.color.system_accent1_200);onPrimary=c(context,android.R.color.system_accent1_900);
            primaryContainer=c(context,android.R.color.system_accent1_700);onPrimaryContainer=c(context,android.R.color.system_accent1_100);
            secondary=c(context,android.R.color.system_accent2_100);secondaryContainer=c(context,android.R.color.system_accent2_700);onSecondaryContainer=c(context,android.R.color.system_accent2_100);
            tertiary=c(context,android.R.color.system_accent3_100);tertiaryContainer=c(context,android.R.color.system_accent3_700);onTertiaryContainer=c(context,android.R.color.system_accent3_100);
            surfaceLow=c(context,android.R.color.system_neutral1_900);surface=mix(c(context,android.R.color.system_neutral2_900),c(context,android.R.color.system_neutral2_800),.5f);
            surfaceHigh=c(context,android.R.color.system_neutral2_800);onSurface=c(context,android.R.color.system_neutral1_50);onSurfaceVariant=c(context,android.R.color.system_neutral2_200);
            outline=c(context,android.R.color.system_neutral2_400);outlineVariant=c(context,android.R.color.system_neutral2_700);
            dynamic=true;
        }catch(RuntimeException missing){baseline();}
        // Some watch faces give a palette whose text doesn't read on its own containers; the baseline always does.
        if(dynamic&&!readable())baseline();
    }
    /** Each text colour the app draws on its container (or the black background) at WCAG AA for body text, 4.5:1. */
    static boolean readable(){
        return contrast(onPrimary,primary)>=4.5&&contrast(onPrimaryContainer,primaryContainer)>=4.5&&contrast(onSurface,surface)>=4.5
            &&contrast(onSurfaceVariant,surface)>=4.5&&contrast(onSecondaryContainer,secondaryContainer)>=4.5&&contrast(onTertiaryContainer,tertiaryContainer)>=4.5
            &&contrast(primaryDim,BACKGROUND)>=4.5&&contrast(error,BACKGROUND)>=4.5;
    }
    private static int c(Context context,int id){return context.getColor(id)|0xff000000;}

    static int mix(int a,int b,float t){
        int ar=(a>>16)&255,ag=(a>>8)&255,ab=a&255,br=(b>>16)&255,bg=(b>>8)&255,bb=b&255;
        return 0xff000000|Math.round(ar+(br-ar)*t)<<16|Math.round(ag+(bg-ag)*t)<<8|Math.round(ab+(bb-ab)*t);
    }
    static int alpha(int color,float a){return (Math.round(a*255)<<24)|(color&0xffffff);}
    /** The Bot's colour as text on the black screen: lightened only as far as it needs to read (4.5:1). */
    static int botText(int bot){int color=bot|0xff000000;for(int i=0;i<=20;i++){int tried=mix(color,0xffffffff,i/20f);if(contrast(tried,BACKGROUND)>=5.5)return tried;}return 0xffffffff;}
    /** WCAG contrast ratio of two opaque colours. */
    static double contrast(int a,int b){double la=luminance(a),lb=luminance(b);return (Math.max(la,lb)+.05)/(Math.min(la,lb)+.05);}
    static double luminance(int color){
        double[] rgb={((color>>16)&255)/255d,((color>>8)&255)/255d,(color&255)/255d};
        for(int i=0;i<3;i++)rgb[i]=rgb[i]<=.04045?rgb[i]/12.92:Math.pow((rgb[i]+.055)/1.055,2.4);
        return .2126*rgb[0]+.7152*rgb[1]+.0722*rgb[2];
    }

    // Material 3 for Wear type scale, in sp.
    static final float DISPLAY_S=24,TITLE_L=20,TITLE_M=16,TITLE_S=14,LABEL_L=20,LABEL_M=15,LABEL_S=13,BODY_L=16,BODY_M=14,BODY_S=12,BODY_XS=10;
}
