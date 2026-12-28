package si.zya.grokwear;

import android.content.Context;
import android.view.Window;
import android.view.WindowManager;
import java.util.Set;

/**
 * Settings → Screenshots, off unless turned on. FLAG_SECURE also keeps a screen out of recordings, casts and the
 * recent apps preview. Screens with a sign-in or account link stay blocked either way: a picture of the code is the link.
 */
final class Screenshots {
    private Screenshots(){}
    private static final Set<String> ALWAYS_BLOCKED=Set.of("welcome","qr","expired","access_link");
    static boolean blocked(boolean allowed,String screen){return !allowed||ALWAYS_BLOCKED.contains(screen);}
    static boolean allowed(Context context){try{return context.getSharedPreferences("grokwear_ui",Context.MODE_PRIVATE).getBoolean("allow_screenshots",false);}catch(RuntimeException unavailable){return false;}}
    static void allow(Context context,boolean on){try{context.getSharedPreferences("grokwear_ui",Context.MODE_PRIVATE).edit().putBoolean("allow_screenshots",on).apply();}catch(RuntimeException ignored){}}
    static void apply(Window window,boolean blocked){window.setFlags(blocked?WindowManager.LayoutParams.FLAG_SECURE:0,WindowManager.LayoutParams.FLAG_SECURE);}
    static boolean blocked(Window window){return (window.getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0;}
}
