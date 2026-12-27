package si.zya.grokwear;

import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.drawable.Icon;
import androidx.wear.watchface.complications.data.ComplicationData;
import androidx.wear.watchface.complications.data.ComplicationText;
import androidx.wear.watchface.complications.data.ComplicationType;
import androidx.wear.watchface.complications.data.LongTextComplicationData;
import androidx.wear.watchface.complications.data.MonochromaticImage;
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData;
import androidx.wear.watchface.complications.data.PlainComplicationText;
import androidx.wear.watchface.complications.data.ShortTextComplicationData;
import androidx.wear.watchface.complications.data.SmallImage;
import androidx.wear.watchface.complications.data.SmallImageComplicationData;
import androidx.wear.watchface.complications.data.SmallImageType;
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService;
import androidx.wear.watchface.complications.datasource.ComplicationRequest;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The "Needs you" watch-face complication: the face of a Bot waiting for your answer, with an amber dot. A tap opens
 * that Bot's chat, or the app when nobody waits. It never starts a call and never answers anything.
 */
public final class NeedsComplicationService extends ComplicationDataSourceService {
    private static final ExecutorService READ=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"grok-needs-data");t.setDaemon(true);return t;});

    @Override public void onComplicationRequest(ComplicationRequest request,ComplicationRequestListener listener){
        READ.execute(()->{try{
            BotAccount account=new BotAccount(getApplicationContext());NeedsFace.Shown shown=NeedsFace.read(this,account);
            NeedsFace.remember(this,NeedsFace.signature(shown));
            listener.onComplicationData(data(request.getComplicationType(),shown,NeedsFace.photo(account,shown),true));
        }catch(Exception gone){android.util.Log.w("GrokWearNeeds","complication "+gone.getClass().getSimpleName());}});
    }
    /** The picker's sample: a made-up face that needs you. */
    @Override public ComplicationData getPreviewData(ComplicationType type){
        try{return data(type,new NeedsFace.Shown(NeedsFace.State.ONE,1,new JSONObject().put("id","preview").put("name","Research Bot").put("avatarShape","cloud").put("avatarColor","cyan")),"",false);}
        catch(Exception unavailable){return null;}
    }

    /** LONG_TEXT's line. */
    String text(NeedsFace.Shown shown){
        switch(shown.state){
            case ONE:return getString(R.string.bot_needs_you);
            case MANY:return getResources().getQuantityString(R.plurals.needs_face_count,shown.count,shown.count);
            case NONE:return getString(R.string.needs_face_none);
            default:return "Grok Wear";
        }
    }
    /** SHORT_TEXT's line: about seven characters fit. */
    String shortText(NeedsFace.Shown shown){
        switch(shown.state){
            case ONE:return getString(R.string.needs_face_short_one);
            case MANY:return getResources().getQuantityString(R.plurals.needs_face_short_count,shown.count,shown.count);
            case NONE:return getString(R.string.needs_face_short_none);
            default:return "Grok";
        }
    }
    /** What TalkBack reads. */
    String description(NeedsFace.Shown shown){
        switch(shown.state){
            case ONE:return getString(R.string.needs_face_one_description,shown.name());
            case MANY:return getResources().getQuantityString(R.plurals.needs_face_many_description,shown.count,shown.count,shown.name());
            case NONE:return getString(R.string.needs_face_none_description);
            default:return getString(R.string.complication_open);
        }
    }

    /** A waiting Bot's chat, through the non-exported alias its notices use, so no other app can send these extras. */
    Intent open(NeedsFace.Shown shown){
        if(!shown.waiting()||shown.id().isEmpty())return new Intent(this,HomeActivity.class).setAction("needs:home").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return new Intent().setClassName(this,ReplyAlertService.NOTICE_ACTIVITY).setAction("needs:"+shown.id())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(ReplyAlertService.OPEN_BOT,shown.id());
    }

    ComplicationData data(ComplicationType type,NeedsFace.Shown shown,String photo,boolean tappable){
        NeedsFaceArt art=new NeedsFaceArt(this,shown,photo);
        Icon color=Icon.createWithBitmap(art.color()),mono=Icon.createWithBitmap(art.mono()),ambient=Icon.createWithBitmap(art.ambient());
        SmallImage face=new SmallImage.Builder(color,SmallImageType.ICON).setAmbientImage(ambient).build();
        MonochromaticImage glyph=new MonochromaticImage.Builder(mono).setAmbientImage(ambient).build();
        ComplicationText says=plain(description(shown));
        PendingIntent tap=tappable?PendingIntent.getActivity(this,("needs:"+shown.id()).hashCode(),open(shown),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT):null;
        switch(type){
            case LONG_TEXT:{LongTextComplicationData.Builder long_=new LongTextComplicationData.Builder(plain(text(shown)),says).setSmallImage(face).setMonochromaticImage(glyph).setTapAction(tap);
                if(shown.state==NeedsFace.State.ONE)long_.setTitle(plain(shown.name()));return long_.build();}
            case SHORT_TEXT:{ShortTextComplicationData.Builder brief=new ShortTextComplicationData.Builder(plain(shortText(shown)),says).setSmallImage(face).setMonochromaticImage(glyph).setTapAction(tap);
                if(shown.state==NeedsFace.State.ONE)brief.setTitle(plain(GrokTileService.shorten(shown.name(),GrokComplicationService.SHORT)));return brief.build();}
            case SMALL_IMAGE:return new SmallImageComplicationData.Builder(face,says).setTapAction(tap).build();
            case MONOCHROMATIC_IMAGE:return new MonochromaticImageComplicationData.Builder(glyph,says).setTapAction(tap).build();
            default:return null;
        }
    }
    private static ComplicationText plain(String text){return new PlainComplicationText.Builder(text).build();}
}
