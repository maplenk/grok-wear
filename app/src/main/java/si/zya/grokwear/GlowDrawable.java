package si.zya.grokwear;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/**
 * The Bot-coloured light behind Home and calls, after the Apple Watch app: black at the top, the Bot's colour rising from
 * the bottom, and in a call a brighter band along the bottom edge. A white Bot gives the grey its screenshots show.
 * Its shaders are built once per size and colour and nothing here animates; give it its own View so moving parts above
 * it don't redraw it.
 */
final class GlowDrawable extends Drawable {
    enum Kind{HOME,CALL}
    private final Paint wash=new Paint(),light=new Paint(Paint.ANTI_ALIAS_FLAG);private final Matrix squash=new Matrix();
    private Kind kind;private int bot;private boolean stale=true;
    GlowDrawable(Kind kind,int botColor){this.kind=kind;bot=botColor|0xff000000;wash.setDither(true);light.setDither(true);}
    void set(Kind next,int botColor){int color=botColor|0xff000000;if(next==kind&&color==bot)return;kind=next;bot=color;stale=true;invalidateSelf();}
    /** The wash's colour at the bottom edge, and halfway down. */
    static int washBottom(int bot){return Look.mix(Look.BACKGROUND,bot,.25f);}
    static int washMiddle(int bot){return Look.mix(Look.BACKGROUND,bot,.10f);}
    /** The band's colour: the Bot's, lightened. */
    static int band(int bot){return Look.mix(bot,0xffffffff,.35f);}
    @Override protected void onBoundsChange(Rect bounds){stale=true;}
    private void build(Rect b){
        stale=false;float h=b.height(),w=b.width();
        wash.setShader(new LinearGradient(0,b.top,0,b.bottom,new int[]{Look.BACKGROUND,Look.BACKGROUND,washMiddle(bot),washBottom(bot)},new float[]{0,.22f,.55f,1},Shader.TileMode.CLAMP));
        if(kind==Kind.CALL){
            // A flat ellipse centred just below the edge, so the light runs the width of the screen rather than pooling in a spot.
            int color=band(bot);RadialGradient radial=new RadialGradient(0,0,1,new int[]{Look.alpha(color,.8f),Look.alpha(color,.34f),Look.alpha(color,0)},new float[]{0,.5f,1},Shader.TileMode.CLAMP);
            squash.setScale(w*.72f,h*.24f);squash.postTranslate(b.exactCenterX(),b.bottom+h*.02f);radial.setLocalMatrix(squash);light.setShader(radial);
        }else{
            light.setShader(null);
        }
    }
    @Override public void draw(Canvas canvas){Rect b=getBounds();if(b.isEmpty())return;if(stale)build(b);
        canvas.drawRect(b,wash);if(kind==Kind.CALL)canvas.drawRect(b.left,b.bottom-b.height()*.24f,b.right,b.bottom,light);}
    @Override public void setAlpha(int alpha){wash.setAlpha(alpha);light.setAlpha(alpha);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter filter){wash.setColorFilter(filter);light.setColorFilter(filter);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
