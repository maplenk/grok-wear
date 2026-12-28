package si.zya.grokwear;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

/** Settings → App icon. Each icon is a launcher alias in the manifest, and exactly one is enabled. */
enum AppIcon {
    FACE("MainActivity",R.mipmap.ic_launcher,R.string.icon_face,R.string.icon_face_detail),
    BUBBLE_WHITE("IconBubbleWhite",R.mipmap.ic_launcher_bubble_white,R.string.icon_bubble_white,R.string.icon_bubble_white_detail),
    BUBBLE("IconBubble",R.mipmap.ic_launcher_bubble,R.string.icon_bubble,R.string.icon_bubble_detail);
    final String alias;final int icon,name,detail;
    AppIcon(String alias,int icon,int name,int detail){this.alias=alias;this.icon=icon;this.name=name;this.detail=detail;}
    private ComponentName component(Context context){return new ComponentName(context.getPackageName(),"si.zya.grokwear."+alias);}
    /** The enabled icon. The face is the default, so it counts unless another was turned on. */
    static AppIcon current(Context context){
        for(AppIcon icon:values())if(icon!=FACE&&state(context,icon)==PackageManager.COMPONENT_ENABLED_STATE_ENABLED)return icon;
        return FACE;
    }
    private static int state(Context context,AppIcon icon){try{return context.getPackageManager().getComponentEnabledSetting(icon.component(context));}catch(RuntimeException unavailable){return PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;}}
    /** Turns the new entry on before the others off, so the app never leaves the launcher. */
    static void set(Context context,AppIcon chosen){
        PackageManager packages=context.getPackageManager();
        packages.setComponentEnabledSetting(chosen.component(context),PackageManager.COMPONENT_ENABLED_STATE_ENABLED,PackageManager.DONT_KILL_APP);
        for(AppIcon icon:values())if(icon!=chosen)packages.setComponentEnabledSetting(icon.component(context),PackageManager.COMPONENT_ENABLED_STATE_DISABLED,PackageManager.DONT_KILL_APP);
    }
}
