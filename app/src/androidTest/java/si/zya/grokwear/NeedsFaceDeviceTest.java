package si.zya.grokwear;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.wear.watchface.complications.data.*;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.time.Instant;
import static org.junit.Assert.*;

/** Draws what the "Needs you" complication hands the watch face, with made-up Bots, to PNGs in the app's external files. */
@RunWith(AndroidJUnit4.class)
public class NeedsFaceDeviceTest {
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();

    private static JSONObject bot(String id,String name,String shape,String color)throws Exception{return new JSONObject().put("id",id).put("name",name).put("avatarShape",shape).put("avatarColor",color);}
    private static NeedsFace.Shown shown(boolean research,boolean travel)throws Exception{
        JSONArray bots=new JSONArray().put(bot("main","Main Bot","blob","blue"))
            .put(bot("research","Research Bot","clover","cyan").put("awaiting",research).put("lastActivityAt",20))
            .put(bot("travel","Travel Bot","teardrop","orange").put("awaiting",travel).put("lastActivityAt",10));
        return NeedsFace.of(new JSONObject().put("present",true).put("bots",bots).put("preferences",new JSONObject().put("mainAgentId","main")),java.util.Set.of());
    }

    @Test public void drawsEveryTypeAndState()throws Exception{
        NeedsComplicationService service=new NeedsComplicationService();
        Method attach=ContextWrapper.class.getDeclaredMethod("attachBaseContext",Context.class);attach.setAccessible(true);attach.invoke(service,app);
        NeedsFace.Shown[] states={shown(true,false),shown(true,true),shown(false,false),NeedsFace.of(null,java.util.Set.of()),shown(false,true)};
        // The fifth is a Bot with a photo: a made-up one, two plain colours.
        String photo=photo();
        String[] labels={"one waiting","two waiting","none waiting","signed out","photo"};
        File folder=new File(app.getExternalFilesDir(null),"needs-face");folder.mkdirs();
        for(ComplicationType type:new ComplicationType[]{ComplicationType.LONG_TEXT,ComplicationType.SHORT_TEXT,ComplicationType.SMALL_IMAGE,ComplicationType.MONOCHROMATIC_IMAGE}){
            Bitmap sheet=Bitmap.createBitmap(1000,5*190+50,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(sheet);c.drawColor(Color.BLACK);
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(0xff888888);p.setTextSize(22);
            c.drawText(type+" (not a watch face): state | image | monochrome, tinted | ambient | text",12,30,p);
            for(int i=0;i<states.length;i++){
                ComplicationData data=service.data(type,states[i],i==4?photo:"",true);assertNotNull(data);assertEquals(type,data.getType());
                int top=50+i*190;p.setColor(0xff888888);p.setTextSize(22);c.drawText(labels[i],12,top+80,p);
                SmallImage image=null;MonochromaticImage glyph=null;CharSequence text=null,title=null;ComplicationText says=null;
                if(data instanceof LongTextComplicationData){LongTextComplicationData d=(LongTextComplicationData)data;image=d.getSmallImage();glyph=d.getMonochromaticImage();text=read(d.getText());title=read(d.getTitle());says=d.getContentDescription();assertNotNull(d.getTapAction());}
                if(data instanceof ShortTextComplicationData){ShortTextComplicationData d=(ShortTextComplicationData)data;image=d.getSmallImage();glyph=d.getMonochromaticImage();text=read(d.getText());title=read(d.getTitle());says=d.getContentDescription();
                    assertTrue("short text fits: "+text,text.length()<=7);assertTrue(title==null||title.length()<=7);}
                if(data instanceof SmallImageComplicationData){SmallImageComplicationData d=(SmallImageComplicationData)data;image=d.getSmallImage();says=d.getContentDescription();}
                if(data instanceof MonochromaticImageComplicationData){MonochromaticImageComplicationData d=(MonochromaticImageComplicationData)data;glyph=d.getMonochromaticImage();says=d.getContentDescription();}
                if(image!=null)draw(c,image.getImage(),180,top+10,0);
                if(glyph!=null)draw(c,glyph.getImage(),350,top+10,0xff9ecbff);
                draw(c,image!=null?image.getAmbientImage():glyph.getAmbientImage(),520,top+10,0);
                p.setColor(Color.WHITE);p.setTextSize(36);
                if(title!=null){c.drawText(title.toString(),690,top+60,p);}
                if(text!=null)c.drawText(text.toString(),690,top+110,p);
                p.setColor(0xff888888);p.setTextSize(18);c.drawText("TalkBack: "+read(says),180,top+170,p);
            }
            save(sheet,new File(folder,type.toString().toLowerCase(java.util.Locale.ROOT)+".png"));
        }
        pill(service,states[0],new File(folder,"long_text-pill.png"));
        // A tap on a waiting Bot goes through the alias other apps can't start; with none waiting it opens the app.
        assertEquals(ReplyAlertService.NOTICE_ACTIVITY,service.open(states[0]).getComponent().getClassName());
        assertEquals("research",service.open(states[0]).getStringExtra(ReplyAlertService.OPEN_BOT));
        assertFalse(service.open(states[0]).hasExtra(ReplyAlertService.TALK_BOT));
        assertEquals(HomeActivity.class.getName(),service.open(states[2]).getComponent().getClassName());
        assertNull(service.open(states[2]).getStringExtra(ReplyAlertService.OPEN_BOT));
        assertNotNull(service.getPreviewData(ComplicationType.LONG_TEXT));
    }
    private static String photo(){
        Bitmap b=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(b);c.drawColor(0xff7b4fd0);Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(0xfff2c14e);c.drawCircle(48,56,26,p);
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();b.compress(Bitmap.CompressFormat.PNG,100,out);
        return "data:image/png;base64,"+android.util.Base64.encodeToString(out.toByteArray(),android.util.Base64.NO_WRAP);
    }
    /** The approved picture's pill, imitated: a real watch face draws its own. */
    private void pill(NeedsComplicationService service,NeedsFace.Shown shown,File file)throws Exception{
        LongTextComplicationData d=(LongTextComplicationData)service.data(ComplicationType.LONG_TEXT,shown,"",false);
        Bitmap out=Bitmap.createBitmap(454,160,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(out);c.drawColor(Color.BLACK);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(0xff202226);c.drawRoundRect(60,30,394,130,50,50,p);
        draw(c,d.getSmallImage().getImage(),84,40,0,80);
        p.setColor(Color.WHITE);p.setTextSize(22);c.drawText(read(d.getTitle()).toString(),190,70,p);p.setTextSize(30);c.drawText(read(d.getText()).toString(),190,108,p);
        save(out,file);
    }
    private CharSequence read(ComplicationText text){return text==null?null:text.getTextAt(app.getResources(),Instant.now());}
    private void draw(Canvas c,Icon icon,int x,int y,int tint){draw(c,icon,x,y,tint,144);}
    private void draw(Canvas c,Icon icon,int x,int y,int tint,int side){
        Drawable d=icon.loadDrawable(app);if(tint!=0)d.setTint(tint);d.setBounds(x,y,x+side,y+side);d.draw(c);
    }
    private static void save(Bitmap bitmap,File file)throws Exception{try(FileOutputStream out=new FileOutputStream(file)){assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,out));}}
}
