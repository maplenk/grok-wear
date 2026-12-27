package si.zya.grokwear;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioDeviceInfo;
import android.provider.Settings;
import android.text.BidiFormatter;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/**
 * The call's audio output picker: automatic, the watch's speaker, or a connected headset. A dialog, so Back, the
 * system's swipe and the crown belong to it while it is up, and the call underneath is untouched.
 */
final class AudioRouteSheet {
    private AudioRouteSheet(){}
    /** The icon for where the call plays now. */
    static int icon(Context context){
        AudioRoute.State state=VoiceService.audioRoute();
        return state!=null&&state.playing!=null&&AudioRoute.isHeadset(state.playing.type)?R.drawable.ic_m_headset:R.drawable.ic_m_volume_up;
    }
    /** What TalkBack reads for the button that opens this. */
    static String label(Context context){
        AudioRoute.State state=VoiceService.audioRoute();String title=context.getString(R.string.audio_output);
        return state==null||state.playing==null?title:context.getString(R.string.audio_output_now,title,deviceName(context,state.playing));
    }

    /** Weak only for lint: the window holds the sheet for as long as it shows. */
    private static java.lang.ref.WeakReference<Sheet> current=new java.lang.ref.WeakReference<>(null);
    /** Covers root with the picker until something is chosen or close() is called; closed runs once it has gone. */
    static void show(FrameLayout root,Runnable closed){
        close();
        Context context=root.getContext();
        if(!(context instanceof Activity)||((Activity)context).isFinishing()){closed.run();return;}
        Sheet sheet=new Sheet((Activity)context,closed);current=new java.lang.ref.WeakReference<>(sheet);sheet.show();
    }
    static boolean isOpen(){return current.get()!=null;}
    static void close(){Sheet sheet=current.get();if(sheet!=null)sheet.dismiss();}

    /** "Couldn't switch to …", for the sheet and for the notice when it is closed. */
    static String failureText(Context context,AudioRoute.State state){
        String name=state.failed.isEmpty()?context.getString(R.string.audio_that_output):BidiFormatter.getInstance().unicodeWrap(state.failed);
        return context.getString(R.string.audio_switch_failed,name);
    }
    private static String deviceName(Context context,AudioRoute.Device device){
        if(AudioRoute.isSpeaker(device.type))return context.getString(R.string.audio_speaker);
        if(device.type==AudioDeviceInfo.TYPE_BUILTIN_MIC)return context.getString(R.string.audio_watch);
        if(device.type==AudioDeviceInfo.TYPE_WIRED_HEADSET||device.type==AudioDeviceInfo.TYPE_WIRED_HEADPHONES)return context.getString(R.string.audio_wired);
        if(!device.name.isEmpty())return BidiFormatter.getInstance().unicodeWrap(device.name);
        return context.getString(device.type==AudioDeviceInfo.TYPE_USB_HEADSET?R.string.audio_wired:R.string.audio_bluetooth);
    }
    private static String rowName(Context context,AudioRoute.Row row){
        if(row.id.equals(AudioRoute.AUTO))return context.getString(R.string.audio_automatic);
        if(row.id.equals(AudioRoute.SPEAKER))return context.getString(R.string.audio_speaker);
        return deviceName(context,row.devices.get(0));
    }

    private static final class Sheet extends Dialog {
        private final Activity activity;private final Runnable closed;private final float density;
        private final LinearLayout list;private final ScrollView scroll;
        private final boolean demo;private AudioRoute.State demoState;
        private final Runnable changed=this::update;
        private String shown="",picked="",built="";
        private final java.util.Map<String,OutputRow> views=new java.util.HashMap<>();
        private TextView failure,elsewhere,microphone;
        private final Runnable done=this::dismiss;
        Sheet(Activity activity,Runnable closed){
            super(activity,R.style.AudioRouteSheet);this.activity=activity;this.closed=closed;density=activity.getResources().getDisplayMetrics().density;
            demo=BuildConfig.DEBUG&&activity.getIntent().getBooleanExtra("ui_preview",false);
            if(demo)demoState=demo(activity.getIntent().getStringExtra("preview_route"));
            int width=activity.getResources().getDisplayMetrics().widthPixels,height=activity.getResources().getDisplayMetrics().heightPixels;
            scroll=new ScrollView(activity);scroll.setBackgroundColor(Look.BACKGROUND);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(true);
            scroll.setFocusable(true);scroll.setFocusableInTouchMode(true);
            list=new LinearLayout(activity);list.setOrientation(LinearLayout.VERTICAL);
            // Room to bring the first and last row away from the round edge.
            list.setPadding(Math.round(width*.09f),Math.round(height*.11f),Math.round(width*.09f),Math.round(height*.3f));
            scroll.addView(list,new ViewGroup.LayoutParams(-1,-2));setContentView(scroll);
            setTitle(activity.getString(R.string.audio_output));
            setOnDismissListener(d->{
                list.removeCallbacks(done);VoiceService.removeListener(changed);
                activity.getWindow().getDecorView().removeOnAttachStateChangeListener(gone);
                if(current.get()==this)current.clear();this.closed.run();
            });
        }
        /** The screen under the sheet going away takes the sheet with it. */
        private final View.OnAttachStateChangeListener gone=new View.OnAttachStateChangeListener(){
            @Override public void onViewAttachedToWindow(View view){}
            @Override public void onViewDetachedFromWindow(View view){dismiss();}};
        @Override public void show(){
            super.show();
            Window window=getWindow();if(window!=null){window.setLayout(-1,-1);window.setGravity(Gravity.TOP);}
            activity.getWindow().getDecorView().addOnAttachStateChangeListener(gone);
            if(!demo)VoiceService.addListener(changed);
            update();scroll.requestFocus();
        }
        private int dp(float value){return Math.round(value*density);}
        private void update(){
            // The call ended under the sheet: nothing left to choose.
            if(!demo&&!VoiceService.snapshot().active){dismiss();return;}
            AudioRoute.State state=demo?demoState:VoiceService.audioRoute();
            if(!demo&&getWindow()!=null)setVolumeControlStream(VoiceService.snapshot().volumeStream);
            String signature=state==null?"waiting":state.signature();
            if(signature.equals(shown))return;shown=signature;
            List<AudioRoute.Row> rows=state==null?new ArrayList<>():state.rows;
            StringBuilder wanted=new StringBuilder("rows");for(AudioRoute.Row row:rows)wanted.append(';').append(row.id).append('=').append(row.name);
            // Rows are built again only when outputs come or go, so TalkBack keeps its place through a switch.
            if(!wanted.toString().equals(built)){built=wanted.toString();build(rows);}
            show(failure,state==null?activity.getString(R.string.audio_waiting):state.failed!=null?failureText(activity,state):"");
            failure.setTextColor(state==null?Look.onSurfaceVariant:Look.error);
            if(state!=null)for(AudioRoute.Row row:rows){
                boolean switching=row.id.equals(state.switching),checked=row.id.equals(state.checked);
                views.get(row.id).set(switching?activity.getString(R.string.audio_switching)
                    :row.id.equals(AudioRoute.AUTO)&&checked&&state.playing!=null?activity.getString(R.string.audio_playing_on,deviceName(activity,state.playing)):"",checked);
            }
            show(elsewhere,state!=null&&state.checked.isEmpty()&&state.switching.isEmpty()&&state.playing!=null
                ?activity.getString(R.string.audio_playing_on,deviceName(activity,state.playing)):"");
            show(microphone,state!=null&&state.microphone!=null?activity.getString(R.string.audio_microphone_on,deviceName(activity,state.microphone)):"");
            // The row tapped is now where the voice plays: show the mark, then return to the call.
            if(state!=null&&!picked.isEmpty()&&state.switching.isEmpty()){
                if(picked.equals(state.checked))list.postDelayed(done,700);
                picked="";
            }
        }
        private void build(List<AudioRoute.Row> rows){
            list.removeAllViews();views.clear();
            TextView title=text(activity.getString(R.string.audio_output),14,Look.onSurfaceVariant);title.setGravity(Gravity.CENTER);title.setAccessibilityHeading(true);
            list.addView(title,new LinearLayout.LayoutParams(-1,-2));
            failure=note();failure.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            for(AudioRoute.Row row:rows){
                OutputRow view=new OutputRow(rowName(activity,row),true);views.put(row.id,view);
                view.onPick(()->pick(row.id,view.checked));
            }
            elsewhere=note();microphone=note();
            new OutputRow(activity.getString(R.string.audio_bluetooth_settings),false).onPick(this::bluetooth);
        }
        private void pick(String id,boolean checked){
            list.removeCallbacks(done);
            if(checked){dismiss();return;}
            picked=id;
            if(!demo){VoiceService.chooseAudioRoute(id);return;}
            AudioRoute.State from=demoState;
            demoState=new AudioRoute.State(from.rows,"",id,null,from.playing,from.microphone);update();
            list.postDelayed(()->{AudioRoute.Row row=AudioRoute.find(from.rows,id);
                demoState=new AudioRoute.State(from.rows,id,"",null,row.media!=null?row.media:from.playing,from.microphone);update();},900);
        }
        private void bluetooth(){
            try{activity.startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));dismiss();}
            catch(RuntimeException unavailable){android.widget.Toast.makeText(activity,R.string.audio_no_bluetooth_settings,android.widget.Toast.LENGTH_LONG).show();}
        }
        private TextView text(String value,float sp,int color){
            TextView view=new TextView(activity);view.setText(value);view.setTextSize(sp);view.setTextColor(color);
            view.setTextDirection(View.TEXT_DIRECTION_LOCALE);return view;
        }
        private TextView note(){
            TextView view=text("",12,Look.onSurfaceVariant);view.setGravity(Gravity.CENTER);view.setPadding(dp(4),dp(6),dp(4),dp(2));view.setVisibility(View.GONE);
            list.addView(view,new LinearLayout.LayoutParams(-1,-2));return view;
        }
        /** Text only when it changes, so a live region speaks once. */
        private void show(TextView view,String value){
            if(!value.contentEquals(view.getText()))view.setText(value);
            view.setVisibility(value.isEmpty()?View.GONE:View.VISIBLE);
        }
        /** A whole row is one target, at least 52 dp high; an output's row reads as a radio button. */
        private final class OutputRow extends LinearLayout {
            private final boolean radio;private final TextView detail;private final View mark;boolean checked;
            OutputRow(String name,boolean radio){
                super(activity);this.radio=radio;
                setGravity(Gravity.CENTER_VERTICAL);setMinimumHeight(dp(52));setPadding(dp(14),dp(8),dp(12),dp(8));
                GradientDrawable card=new GradientDrawable();card.setColor(Look.surface);card.setCornerRadius(dp(26));
                setBackground(new RippleDrawable(ColorStateList.valueOf(0x40ffffff),card,null));
                LinearLayout words=new LinearLayout(activity);words.setOrientation(LinearLayout.VERTICAL);
                words.addView(text(name,14,Look.onSurface));
                detail=text("",12,Look.onSurfaceVariant);detail.setVisibility(GONE);words.addView(detail);
                addView(words,new LayoutParams(0,-2,1));
                mark=radio?new View(activity):null;
                if(radio){mark.setBackground(mark(false));LayoutParams p=new LayoutParams(dp(20),dp(20));p.setMarginStart(dp(8));addView(mark,p);}
                setClickable(true);setFocusable(true);setScreenReaderFocusable(true);
                LayoutParams p=new LayoutParams(-1,-2);p.topMargin=dp(6);list.addView(this,p);
            }
            void onPick(Runnable run){setOnClickListener(v->{v.performHapticFeedback(HapticFeedbackConstants.CONFIRM);run.run();});}
            void set(String value,boolean on){
                show(detail,value);detail.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
                if(on!=checked){checked=on;mark.setBackground(mark(on));}
            }
            @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(info);
                info.setClassName(radio?android.widget.RadioButton.class.getName():android.widget.Button.class.getName());
                if(radio){info.setCheckable(true);info.setChecked(checked);}
            }
        }
        private android.graphics.drawable.Drawable mark(boolean checked){
            GradientDrawable ring=new GradientDrawable();ring.setShape(GradientDrawable.OVAL);ring.setStroke(dp(2),checked?Look.primary:Look.outline);
            if(!checked)return ring;
            GradientDrawable dot=new GradientDrawable();dot.setShape(GradientDrawable.OVAL);dot.setColor(Look.primary);
            LayerDrawable both=new LayerDrawable(new android.graphics.drawable.Drawable[]{ring,dot});both.setLayerInset(1,dp(5),dp(5),dp(5),dp(5));return both;
        }
        /** Debug preview only: made-up devices, no call and no audio. preview_route: switching or failed. */
        private static AudioRoute.State demo(String kind){
            List<AudioRoute.Device> outputs=new ArrayList<>(),calls=new ArrayList<>();
            AudioRoute.Device speaker=new AudioRoute.Device(1,AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,"","Watch"),
                buds=new AudioRoute.Device(2,AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,"demo-buds","Pixel Buds Pro");
            outputs.add(speaker);outputs.add(buds);calls.add(speaker);
            calls.add(new AudioRoute.Device(3,AudioDeviceInfo.TYPE_BLUETOOTH_SCO,"demo-buds","Pixel Buds Pro"));
            List<AudioRoute.Row> rows=AudioRoute.rows(31,outputs,calls);String headset=rows.get(1).id;
            AudioRoute.Device mic=new AudioRoute.Device(4,AudioDeviceInfo.TYPE_BUILTIN_MIC,"","Watch");
            boolean switching="switching".equals(kind);
            return new AudioRoute.State(rows,switching?"":AudioRoute.AUTO,switching?headset:"","failed".equals(kind)?"Pixel Buds Pro":null,speaker,mic);
        }
    }
}
