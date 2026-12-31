package si.zya.grokwear;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * Which launches may do more than open the app. HomeActivity and its launcher and assistant aliases are exported, so any
 * app on the watch can start them with any action and extras. Starting a call or opening a Bot's chat (which marks it
 * read) needs proof that Grok Wear made the launch:
 * - it came through NoticeActivity, the alias that isn't exported: notices, complications and the assistant session; or
 * - it carries this install's launch token: the Tile, which can only open exported activities.
 */
final class OwnLaunch {
    private OwnLaunch(){}
    static final String TOKEN="launch_token";
    private static final String PREFS="grokwear_launch";

    static boolean trusted(Context context,Intent intent){
        if(ReplyAlertService.fromNotice(intent))return true;
        String given;try{given=intent==null?null:intent.getStringExtra(TOKEN);}catch(RuntimeException unreadable){return false;}
        return given!=null&&matches(token(context),given);
    }
    /** A launch that asks for a call or a chat, whoever sent it. */
    static boolean asks(Intent intent){
        try{return intent!=null&&(intent.hasExtra(GrokTileService.TALK)||intent.hasExtra(ReplyAlertService.OPEN_BOT));}catch(RuntimeException unreadable){return false;}
    }
    /** An unset or short saved token matches nothing. */
    static boolean matches(String saved,String given){
        return saved!=null&&given!=null&&saved.length()>=32&&java.security.MessageDigest.isEqual(
            saved.getBytes(java.nio.charset.StandardCharsets.UTF_8),given.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    /** Random, made once per install and kept in the app's private storage. Only the Tile's layout carries it. Never log it. */
    static synchronized String token(Context context){
        SharedPreferences prefs=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
        String saved=prefs.getString(TOKEN,"");if(saved.length()>=32)return saved;
        byte[] random=new byte[32];new java.security.SecureRandom().nextBytes(random);
        StringBuilder hex=new StringBuilder(64);for(byte b:random)hex.append(String.format(java.util.Locale.ROOT,"%02x",b));
        prefs.edit().putString(TOKEN,hex.toString()).commit();return hex.toString();
    }
    /** The app was updated: a Tile or complication drawn by the version before may lack what trusted() looks for. */
    public static final class Updated extends BroadcastReceiver{
        @Override public void onReceive(Context context,Intent intent){
            if(intent!=null&&Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction()))GrokTileService.refresh(context.getApplicationContext());
        }
    }
}
