package si.zya.grokwear;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * Three calm typing dots shown in chat while the Bot is working (isRunning / isComposingMessage).
 * Preallocated Paint, capped at 30 fps, stops immediately when hidden, detached or with reduced motion.
 */
final class TypingDotsView extends View {
    private static final long PERIOD_MS=1100L;
    // 24 ms lands cleanly on the 2nd vsync (33.3 ms = steady 30 fps) on 60 Hz panels instead of overshooting to 20 fps.
    private static final long FRAME_MS=24L;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect visibleRect=new Rect();
    private final long startedAt=SystemClock.uptimeMillis();
    private boolean attached,scheduled;
    private int color=Look.onSurfaceVariant;
    private final Runnable frame=()->{scheduled=false;if(canAnimate())invalidate();};

    TypingDotsView(Context context){this(context,null);}
    TypingDotsView(Context context,AttributeSet attrs){
        super(context,attrs);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        setContentDescription(context.getString(R.string.bot_working));
    }

    void setDotColor(int value){if(value!=color){color=value;paint.setColor(color);invalidate();}}

    private boolean canAnimate(){
        return attached&&isShown()&&getWindowVisibility()==VISIBLE&&ValueAnimator.areAnimatorsEnabled()&&getGlobalVisibleRect(visibleRect);
    }

    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();attached=true;invalidate();}
    @Override protected void onDetachedFromWindow(){attached=false;removeCallbacks(frame);scheduled=false;super.onDetachedFromWindow();}
    @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);if(visibility!=VISIBLE){removeCallbacks(frame);scheduled=false;}else invalidate();}
    @Override protected void onVisibilityChanged(View changed,int visibility){super.onVisibilityChanged(changed,visibility);if(!canAnimate()){removeCallbacks(frame);scheduled=false;}else invalidate();}

    @Override protected void onMeasure(int widthSpec,int heightSpec){
        float d=getResources().getDisplayMetrics().density;
        int w=Math.round(34*d),h=Math.round(14*d);
        setMeasuredDimension(resolveSize(w,widthSpec),resolveSize(h,heightSpec));
    }

    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        float d=getResources().getDisplayMetrics().density;
        float r=3*d,gap=5*d,total=6*r+2*gap,x=(getWidth()-total)/2f+r,cy=getHeight()/2f;
        boolean animate=canAnimate();
        float phase=animate?((SystemClock.uptimeMillis()-startedAt)%PERIOD_MS)/(float)PERIOD_MS:0f;
        for(int i=0;i<3;i++){
            float wave;
            if(animate){
                double angle=2*Math.PI*((phase-i*.16f+1f)%1f);
                wave=(float)((Math.sin(angle-Math.PI/2)+1)*.5);
            }else{
                wave=i==1?1f:.35f;
            }
            paint.setColor(color);
            paint.setAlpha(Math.round((.40f+.60f*wave)*255));
            float lift=animate?wave*2.2f*d:0f;
            canvas.drawCircle(x+i*(2*r+gap),cy-lift+d,r,paint);
        }
        paint.setAlpha(255);
        if(animate&&!scheduled){scheduled=true;postOnAnimationDelayed(frame,FRAME_MS);}
    }
}
