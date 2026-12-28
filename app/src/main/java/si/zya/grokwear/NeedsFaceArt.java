package si.zya.grokwear;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.drawable.Drawable;
import android.view.View;

/** The complication's pictures: the Bot's own face as the app draws it (or the app's glyph), with the waiting dot. */
final class NeedsFaceArt {
    static final int SIDE=144;
    /** The Bot list's amber "Needs you". */
    static final int AMBER=0xffffb340;
    private final Context context;private final NeedsFace.Shown shown;private final String photo;
    NeedsFaceArt(Context context,NeedsFace.Shown shown,String photo){this.context=context;this.shown=shown;this.photo=photo;}

    Bitmap color(){
        Bitmap out=Bitmap.createBitmap(SIDE,SIDE,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(out);
        if(shown.bot==null){Drawable icon=context.getDrawable(R.mipmap.ic_launcher);icon.setBounds(0,0,SIDE,SIDE);icon.draw(canvas);}
        else face(canvas,photo);
        if(shown.waiting())dot(canvas,AMBER);
        return out;
    }
    /** One colour for the watch face to tint: the body is solid, the eyes are holes. A photo becomes a ring. */
    Bitmap mono(){
        Bitmap out=silhouette();
        if(shown.waiting())dot(new Canvas(out),0xffffffff);
        return out;
    }
    /** For ambient mode: only the edges of the mono picture, so few pixels stay lit. */
    Bitmap ambient(){
        Bitmap solid=silhouette();int[] in=new int[SIDE*SIDE],out=new int[SIDE*SIDE];solid.getPixels(in,0,SIDE,0,0,SIDE,SIDE);
        final int line=4;
        for(int y=0;y<SIDE;y++)for(int x=0;x<SIDE;x++){
            if((in[y*SIDE+x]>>>24)<128)continue;
            if(x<line||y<line||x>=SIDE-line||y>=SIDE-line||(in[y*SIDE+x-line]>>>24)<128||(in[y*SIDE+x+line]>>>24)<128||(in[(y-line)*SIDE+x]>>>24)<128||(in[(y+line)*SIDE+x]>>>24)<128)out[y*SIDE+x]=in[y*SIDE+x];
        }
        Bitmap edges=Bitmap.createBitmap(out,SIDE,SIDE,Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888,true);
        if(shown.waiting())dot(new Canvas(edges),0xffffffff);
        return edges;
    }

    private Bitmap silhouette(){
        Bitmap out=Bitmap.createBitmap(SIDE,SIDE,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(out);
        if(shown.bot==null){
            // The launcher's mask: the middle two thirds of the adaptive icon.
            Path mask=new Path();mask.addCircle(SIDE/2f,SIDE/2f,SIDE*.46f,Path.Direction.CW);canvas.clipPath(mask);
            Drawable glyph=context.getDrawable(R.drawable.ic_launcher_monochrome);int edge=SIDE/4;glyph.setBounds(-edge,-edge,SIDE+edge,SIDE+edge);glyph.draw(canvas);return out;
        }
        if(BotAvatarView.cachedPhoto(photo)!=null){
            Paint ring=new Paint(Paint.ANTI_ALIAS_FLAG);ring.setStyle(Paint.Style.STROKE);ring.setStrokeWidth(SIDE*.08f);ring.setColor(0xffffffff);
            canvas.drawCircle(SIDE/2f,SIDE/2f,SIDE*.34f,ring);return out;
        }
        face(canvas,"");
        int[] pixels=new int[SIDE*SIDE];out.getPixels(pixels,0,SIDE,0,0,SIDE,SIDE);
        for(int i=0;i<pixels.length;i++){int p=pixels[i],light=Math.max(p>>16&255,Math.max(p>>8&255,p&255));pixels[i]=light<40?0:(p&0xff000000)|0xffffff;}
        out.setPixels(pixels,0,SIDE,0,0,SIDE,SIDE);return out;
    }
    private void face(Canvas canvas,String picture){
        BotAvatarView face=new BotAvatarView(context);face.setBotName(shown.name());
        face.setAvatar(AvatarPolicy.shape(shown.bot),AvatarPolicy.color(shown.bot));
        if(!picture.isEmpty())face.setPhotoDataUrl(picture);
        int exact=View.MeasureSpec.makeMeasureSpec(SIDE,View.MeasureSpec.EXACTLY);face.measure(exact,exact);face.layout(0,0,SIDE,SIDE);
        face.draw(canvas);
    }
    /** At the face's upper right, with a gap cut around it so it reads on any colour. */
    private static void dot(Canvas canvas,int color){
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);float x=SIDE*.8f,y=SIDE*.2f;
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));canvas.drawCircle(x,y,SIDE*.17f,paint);
        paint.setXfermode(null);paint.setColor(color);canvas.drawCircle(x,y,SIDE*.12f,paint);
    }
}
