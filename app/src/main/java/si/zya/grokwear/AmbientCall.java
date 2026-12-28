package si.zya.grokwear;

import android.app.Activity;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import androidx.lifecycle.*;
import androidx.wear.ambient.AmbientLifecycleObserver;
import androidx.wear.ambient.AmbientLifecycleObserverKt;

/**
 * A call while the wrist is down and the watch keeps its screen on, dimmed: the Bot's outline, its name and one line
 * of state on black. No captions, which would go stale and be readable by others, and no buttons, so nothing is hung
 * up by a sleeve. Only calls ask to stay on: other screens keep the system's own behaviour.
 */
final class AmbientCall {
    /** The one line under the name. status is the call screen's own ("Calling…", "Paused") or empty. */
    enum Line{STATUS,MUTED,IN_CALL}
    static Line line(String status,boolean muted){return !status.isEmpty()?Line.STATUS:muted?Line.MUTED:Line.IN_CALL;}

    interface Listener{void ambient(boolean on,boolean lowBit);void minute();}
    /** The library only asks an activity for its lifecycle's moments, never its state, and ours is a plain Activity. */
    private static final LifecycleOwner OWNER=new LifecycleOwner(){
        private final LifecycleRegistry registry=new LifecycleRegistry(this);
        @Override public Lifecycle getLifecycle(){return registry;}};
    private final Activity activity;private final Listener listener;private AmbientLifecycleObserver observer;private boolean resumed;
    AmbientCall(Activity activity,Listener listener){this.activity=activity;this.listener=listener;}
    /** From the first moment of a call. Watches without Wear's library keep today's behaviour. */
    void attach(){
        if(observer!=null)return;
        try{
            AmbientLifecycleObserver made=AmbientLifecycleObserverKt.AmbientLifecycleObserver(activity,new AmbientLifecycleObserver.AmbientLifecycleCallback(){
                @Override public void onEnterAmbient(AmbientLifecycleObserver.AmbientDetails details){listener.ambient(true,details.getDeviceHasLowBitAmbient());}
                @Override public void onUpdateAmbient(){listener.minute();}
                @Override public void onExitAmbient(){listener.ambient(false,false);}});
            made.onCreate(OWNER);observer=made;if(resumed)made.onResume(OWNER);
        }catch(RuntimeException|LinkageError unsupported){observer=null;}
    }
    /** After the call, so Home, chat and Settings don't stay on because of it. */
    void detach(){
        AmbientLifecycleObserver old=observer;observer=null;if(old==null)return;
        try{if(resumed)old.onPause(OWNER);old.onStop(OWNER);old.onDestroy(OWNER);}catch(RuntimeException|LinkageError ignored){}
    }
    void resume(){resumed=true;if(observer!=null)observer.onResume(OWNER);}
    void pause(){resumed=false;if(observer!=null)observer.onPause(OWNER);}
    void stop(){if(observer!=null)observer.onStop(OWNER);}

    /** Drawn in one go and only when something changed. The face stands where the call screen has it. */
    @android.annotation.SuppressLint("ViewConstructor") // Only ever made in code.
    static final class Screen extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);private final Path body=new Path(),eyes=new Path();private final Matrix place=new Matrix();
        private final float side,density;private final int color;private String name="",line="";
        Screen(Context context,int sideDp,int botColor,BotAvatarView face,boolean lowBit){
            super(context);side=sideDp;density=getResources().getDisplayMetrics().density;color=lowBit?0xffffffff:Look.alpha(Look.botText(botColor),.75f);
            setBackgroundColor(0xff000000);paint.setAntiAlias(!lowBit);paint.setTextAlign(Paint.Align.CENTER);
            // Takes the touch that wakes the watch, so it never lands on Hang up underneath.
            setClickable(true);setSoundEffectsEnabled(false);
            float size=RoundStage.callFace(side)*density;
            face.outline(body,eyes);place.setScale(size/100,size/100);place.postTranslate((side*density-size)/2,RoundStage.callFaceY(side)*density-size/2);
            body.transform(place);eyes.transform(place);
        }
        void show(String name,String line){
            if(name.equals(this.name)&&line.equals(this.line))return;
            this.name=name;this.line=line;setContentDescription(name+". "+line);invalidate();
        }
        @Override protected void onDraw(Canvas canvas){
            float scale=Math.min(1.3f,Math.max(1,getResources().getConfiguration().fontScale)),x=side*density/2;
            paint.setColor(color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.5f*density);canvas.drawPath(body,paint);
            paint.setStyle(Paint.Style.FILL);canvas.drawPath(eyes,paint);
            float y=RoundStage.homeNameY(side)*density;
            text(canvas,name,x,y,RoundStage.nameSp(side)*scale,500,0xffc8c8cc);
            text(canvas,line,x,y+(9+9*scale)*density,13*scale,400,0xff9a9aa0);
        }
        private void text(Canvas canvas,String words,float x,float y,float size,int weight,int ink){
            paint.setTypeface(MainActivity.font(weight));paint.setColor(paint.isAntiAlias()?ink:0xffffffff);paint.setTextSize(size*density);
            float room=RoundStage.width(side,y/density-size/2,y/density+size/2,12)*density;
            String fits=android.text.TextUtils.ellipsize(words,new android.text.TextPaint(paint),room,android.text.TextUtils.TruncateAt.END).toString();
            Paint.FontMetrics m=paint.getFontMetrics();canvas.drawText(fits,x,y-(m.ascent+m.descent)/2,paint);
        }
    }
}
