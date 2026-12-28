package si.zya.grokwear;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import java.util.HashMap;
import java.util.Map;

/**
 * Home background glow: at rest, soft Bot-coloured light rising from the bottom with pure black at
 * the top. While browsing (drag or crown), draws BOTH Bots' colours simultaneously tied frame by
 * frame to the vertical offset: the current Bot's glow moves and fades with its face while the
 * incoming Bot's glow rises from the edge it enters from. Zero allocations per frame.
 */
final class BrowseGlowView extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix=new Matrix();
    private final Map<Integer,RadialGradient> auraCache=new HashMap<>();
    private final Map<Integer,LinearGradient> restCache=new HashMap<>();

    private int cachedHeight;
    private int currentColor=0xffffffff,nextColor=0xffffffff;
    private float progress,offsetPx,faceCenterY;
    private int direction; // +1 next rising from bottom, -1 prev entering from top, 0 settled
    private boolean reducedMotion;

    BrowseGlowView(Context context){this(context,null);}
    BrowseGlowView(Context context,AttributeSet attrs){
        super(context,attrs);
        paint.setDither(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setFaceCenterY(float yPx){faceCenterY=yPx;}

    void setReducedMotion(boolean reduced){
        if(reducedMotion==reduced)return;
        reducedMotion=reduced;
        invalidate();
    }

    void setRest(int color){
        int opaque=color|0xff000000;
        prepare(opaque);
        if(opaque==currentColor&&direction==0&&progress==0f)return;
        currentColor=opaque;
        nextColor=opaque;
        progress=0f;
        offsetPx=0f;
        direction=0;
        invalidate();
    }

    /** Updates both glows frame-by-frame during a vertical drag or crown snap (zero allocations). */
    void setBrowse(int cur,int incoming,float offset,float frac,int dir){
        int c=cur|0xff000000,n=incoming|0xff000000;
        prepare(c);
        prepare(n);
        float clamped=Math.max(0f,Math.min(1f,frac));
        if(c==currentColor&&n==nextColor&&dir==direction&&Math.abs(clamped-progress)<.002f&&Math.abs(offset-offsetPx)<.5f)return;
        currentColor=c;
        nextColor=n;
        offsetPx=offset;
        progress=clamped;
        direction=clamped<.002f?0:dir;
        invalidate();
    }

    private void prepare(int opaque){
        if(!auraCache.containsKey(opaque)){
            auraCache.put(opaque,new RadialGradient(
                0f,0f,1f,
                new int[]{Look.alpha(opaque,.72f),Look.alpha(opaque,.32f),Look.alpha(opaque,0f)},
                new float[]{0f,.50f,1f},
                Shader.TileMode.CLAMP
            ));
        }
        if(cachedHeight>0&&!restCache.containsKey(opaque)){
            restCache.put(opaque,new LinearGradient(
                0f,0f,0f,cachedHeight,
                new int[]{Look.BACKGROUND,Look.BACKGROUND,GlowDrawable.washMiddle(opaque),GlowDrawable.washBottom(opaque)},
                new float[]{0f,.22f,.55f,1f},
                Shader.TileMode.CLAMP
            ));
        }
    }

    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
        super.onSizeChanged(w,h,oldw,oldh);
        if(h>0&&h!=cachedHeight){
            cachedHeight=h;
            restCache.clear();
            prepare(currentColor);
            prepare(nextColor);
        }
    }

    /** The Bot's light on the bottom edge while its page rests. */
    private void light(Canvas canvas,int color,float strength,int w,int h){
        RadialGradient aura=auraCache.get(color);
        if(aura==null||strength<=.01f)return;
        matrix.setScale(w*.52f,h*.34f);
        matrix.postTranslate(w*.5f,h*1.06f);
        aura.setLocalMatrix(matrix);
        paint.setShader(aura);
        paint.setAlpha(Math.round(255*.8f*strength));
        canvas.drawRect(0,0,w,h,paint);
    }

    @Override protected void onDraw(Canvas canvas){
        int w=getWidth(),h=getHeight();
        if(w<=0||h<=0)return;
        canvas.drawColor(Look.BACKGROUND);

        LinearGradient curRest=restCache.get(currentColor);
        if(direction==0||progress<=.002f){
            if(curRest!=null){
                paint.setShader(curRest);
                paint.setAlpha(255);
                canvas.drawRect(0,0,w,h,paint);
            }
            light(canvas,currentColor,1f,w,h);
            paint.setShader(null);
            paint.setAlpha(255);
            return;
        }

        if(reducedMotion){
            if(curRest!=null){
                paint.setShader(curRest);
                paint.setAlpha(Math.round(255*(1f-progress)));
                canvas.drawRect(0,0,w,h,paint);
            }
            light(canvas,currentColor,1f-progress,w,h);
            light(canvas,nextColor,progress,w,h);
            LinearGradient nextRest=restCache.get(nextColor);
            if(nextRest!=null){
                paint.setShader(nextRest);
                paint.setAlpha(Math.round(255*progress));
                canvas.drawRect(0,0,w,h,paint);
            }
            paint.setShader(null);
            paint.setAlpha(255);
            return;
        }

        // 1. Resting bottom wash fades smoothly out of current and into incoming at the endpoints.
        float outRest=(1f-progress)*(1f-progress);
        if(curRest!=null&&outRest>.01f){
            paint.setShader(curRest);
            paint.setAlpha(Math.round(255*outRest));
            canvas.drawRect(0,0,w,h,paint);
        }
        light(canvas,currentColor,outRest,w,h);
        LinearGradient nextRest=restCache.get(nextColor);
        float inRest=progress*progress;
        if(nextRest!=null&&inRest>.01f){
            paint.setShader(nextRest);
            paint.setAlpha(Math.round(255*inRest));
            canvas.drawRect(0,0,w,h,paint);
        }

        light(canvas,nextColor,inRest,w,h);

        // 2. Current Bot's colourful glow wraps and moves with its face, fading as it departs.
        RadialGradient curAura=auraCache.get(currentColor);
        if(curAura!=null){
            float curAlpha=(1f-progress)*(.85f);
            if(curAlpha>.01f){
                float cy=(faceCenterY>0?faceCenterY:h*.42f)+offsetPx;
                float rx=w*.62f,ry=h*.46f;
                matrix.setScale(rx,ry);
                matrix.postTranslate(w*.5f,cy);
                curAura.setLocalMatrix(matrix);
                paint.setShader(curAura);
                paint.setAlpha(Math.round(255*curAlpha));
                canvas.drawRect(0,0,w,h,paint);
            }
        }

        // 3. Incoming Bot's colourful glow rises from the bottom (or descends from top) with its face.
        RadialGradient nextAura=auraCache.get(nextColor);
        if(nextAura!=null){
            float nextAlpha=Math.min(1f,progress*2.4f)*(1f-.35f*progress*progress);
            if(nextAlpha>.01f){
                float edgeY=direction>0
                    ?h*(1.08f-.36f*progress)
                    :h*(-.08f+.36f*progress);
                float rx=w*(.54f+.26f*progress);
                float ry=h*(.36f+.22f*progress);
                matrix.setScale(rx,ry);
                matrix.postTranslate(w*.5f,edgeY);
                nextAura.setLocalMatrix(matrix);
                paint.setShader(nextAura);
                paint.setAlpha(Math.round(255*nextAlpha));
                canvas.drawRect(0,0,w,h,paint);
            }
        }

        paint.setShader(null);
        paint.setAlpha(255);
    }
}
