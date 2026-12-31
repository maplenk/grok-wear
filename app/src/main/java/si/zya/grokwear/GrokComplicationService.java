package si.zya.grokwear;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Icon;
import androidx.wear.watchface.complications.data.ComplicationData;
import androidx.wear.watchface.complications.data.ComplicationText;
import androidx.wear.watchface.complications.data.ComplicationType;
import androidx.wear.watchface.complications.data.MonochromaticImage;
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData;
import androidx.wear.watchface.complications.data.PlainComplicationText;
import androidx.wear.watchface.complications.data.ShortTextComplicationData;
import androidx.wear.watchface.complications.data.SmallImage;
import androidx.wear.watchface.complications.data.SmallImageComplicationData;
import androidx.wear.watchface.complications.data.SmallImageType;
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService;
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester;
import androidx.wear.watchface.complications.datasource.ComplicationRequest;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A watch-face complication: one tap talks to a Bot. Each complication calls the Bot chosen when it was added
 * (ComplicationSetupActivity): the Main Bot, the Bot called last, or one Bot. Short text shows the Bot's name beside a
 * mic; the icon types show the mic alone. It reads only the roster the app saved.
 */
public final class GrokComplicationService extends ComplicationDataSourceService {
    /** Short text holds about seven characters on most faces. */
    static final int SHORT=7;
    private static final ExecutorService READ=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"grok-complication");t.setDaemon(true);return t;});

    @Override public void onComplicationRequest(ComplicationRequest request,ComplicationRequestListener listener){
        int instance=request.getComplicationInstanceId();
        READ.execute(()->{String name="",call=null;
            try{JSONObject roster=new BotAccount(getApplicationContext()).rosterSummary();SharedPreferences prefs=prefs(this);
                JSONObject primary=GrokTileService.pick(roster).optJSONObject("primary");
                JSONObject target=ComplicationChoice.target(prefs.getString(ComplicationChoice.key(instance),ComplicationChoice.MAIN),prefs.getString(ComplicationChoice.LAST_CALLED,""),roster);
                if(target!=null){name=target.optString("name","");String id=target.optString("id","");
                    // The Main Bot keeps the Tile's path; another Bot is called the way a reply alert's Talk calls it.
                    if(!id.isEmpty()&&(primary==null||!id.equals(primary.optString("id"))))call=id;}
            }catch(Exception signedOutOrUnread){}
            try{listener.onComplicationData(data(request.getComplicationType(),name,call,instance));}catch(Exception gone){}
        });
    }
    @Override public ComplicationData getPreviewData(ComplicationType type){return data(type,"",null,0);}
    /** A complication taken off the watch face forgets its Bot. */
    @Override public void onComplicationDeactivated(int instance){try{prefs(this).edit().remove(ComplicationChoice.key(instance)).apply();}catch(RuntimeException ignored){}}

    private ComplicationData data(ComplicationType type,String name,String bot,int instance){
        Icon mic=Icon.createWithResource(this,R.drawable.ic_tile_mic);
        ComplicationText says=new PlainComplicationText.Builder(name.isEmpty()?getString(R.string.complication_open):getString(R.string.chat_call_description,name)).build();
        // Both open the non-exported alias, like a reply alert's Talk, so no other app can start a call with these extras.
        // Without a Bot (the picker's preview, or signed out) it only opens the app, under its own action: it must not replace a live one's Talk.
        PendingIntent tap=bot==null?PendingIntent.getActivity(this,7,new Intent().setClassName(this,ReplyAlertService.NOTICE_ACTIVITY).setAction(name.isEmpty()?"complication:open":"complication:talk").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(GrokTileService.TALK,!name.isEmpty()),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT)
            :PendingIntent.getActivity(this,("complication:"+instance).hashCode(),new Intent().setClassName(this,ReplyAlertService.NOTICE_ACTIVITY).setAction("complication:talk:"+instance)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(ReplyAlertService.OPEN_BOT,bot).putExtra(ReplyAlertService.TALK_BOT,true),
                PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        switch(type){
            case SHORT_TEXT:return new ShortTextComplicationData.Builder(new PlainComplicationText.Builder(name.isEmpty()?"Grok Wear":GrokTileService.shorten(name,SHORT)).build(),says)
                .setMonochromaticImage(new MonochromaticImage.Builder(mic).build()).setTapAction(tap).build();
            case SMALL_IMAGE:return new SmallImageComplicationData.Builder(new SmallImage.Builder(mic,SmallImageType.ICON).build(),says).setTapAction(tap).build();
            case MONOCHROMATIC_IMAGE:return new MonochromaticImageComplicationData.Builder(new MonochromaticImage.Builder(mic).build(),says).setTapAction(tap).build();
            default:return null;
        }
    }

    private static SharedPreferences prefs(Context context){return context.getSharedPreferences("grokwear_ui",Context.MODE_PRIVATE);}
    static void refresh(Context context){try{ComplicationDataSourceUpdateRequester.create(context,new ComponentName(context,GrokComplicationService.class)).requestUpdateAll();}catch(RuntimeException ignored){}}
    /** A call started with this Bot: complications set to Most recent follow it. */
    static void called(Context context,String bot){
        if(bot==null||bot.isEmpty()||bot.length()>512)return;
        try{SharedPreferences prefs=prefs(context);if(bot.equals(prefs.getString(ComplicationChoice.LAST_CALLED,"")))return;
            prefs.edit().putString(ComplicationChoice.LAST_CALLED,bot).apply();refresh(context);}catch(RuntimeException ignored){}
    }
    /** The choice made when a complication was added (or edited on the watch face). */
    static void choose(Context context,int instance,String choice){
        if(instance<0||!ComplicationChoice.valid(choice))return;
        try{prefs(context).edit().putString(ComplicationChoice.key(instance),choice).apply();
            ComplicationDataSourceUpdateRequester.create(context,new ComponentName(context,GrokComplicationService.class)).requestUpdate(instance);}catch(RuntimeException ignored){}
    }
    static String chosen(Context context,int instance){try{return prefs(context).getString(ComplicationChoice.key(instance),ComplicationChoice.MAIN);}catch(RuntimeException unavailable){return ComplicationChoice.MAIN;}}
    /** Sign-out: the Bot called last and each complication's Bot go with the rest of the account's data. */
    static void forget(Context context){
        try{SharedPreferences prefs=prefs(context);SharedPreferences.Editor edit=prefs.edit().remove(ComplicationChoice.LAST_CALLED);
            for(String key:prefs.getAll().keySet())if(key.startsWith(ComplicationChoice.KEY_PREFIX))edit.remove(key);
            edit.apply();refresh(context);}catch(RuntimeException ignored){}
    }
}
