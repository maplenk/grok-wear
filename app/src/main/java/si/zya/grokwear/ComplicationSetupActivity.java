package si.zya.grokwear;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Opened by the watch face editor when the Grok Wear complication is added or edited: which Bot it calls. The Main
 * Bot (as before), the Bot called last, or any Bot in the saved list. It reads only the saved list. Back leaves the
 * complication as it was, or not added.
 */
public final class ComplicationSetupActivity extends Activity {
    private int instance=-1;
    private LinearLayout list;

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        setResult(RESULT_CANCELED);
        instance=getIntent().getIntExtra(ComplicationDataSourceService.EXTRA_CONFIG_COMPLICATION_ID,-1);
        if(instance<0){finish();return;}
        Look.load(this,false);
        int side=Math.min(getResources().getDisplayMetrics().widthPixels,getResources().getDisplayMetrics().heightPixels);
        ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(Look.BACKGROUND);scroll.setVerticalScrollBarEnabled(true);
        list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);list.setGravity(Gravity.CENTER_HORIZONTAL);
        int inset=Math.round(side*.12f);list.setPadding(inset,Math.round(side*.14f),inset,Math.round(side*.2f));
        scroll.addView(list,new ScrollView.LayoutParams(-1,-2));setContentView(scroll);
        // The crown scrolls the list.
        scroll.setFocusable(true);scroll.setFocusableInTouchMode(true);
        scroll.setOnGenericMotionListener((v,e)->{if(e.getAction()!=MotionEvent.ACTION_SCROLL)return false;
            scroll.scrollBy(0,Math.round(-e.getAxisValue(MotionEvent.AXIS_SCROLL)*ViewConfiguration.get(this).getScaledVerticalScrollFactor()));return true;});
        scroll.requestFocus();
        TextView title=text(getString(R.string.complication_setup_title),17,Look.onSurface);title.setTypeface(Typeface.create(Typeface.DEFAULT,600,false));title.setAccessibilityHeading(true);
        list.addView(title,new LinearLayout.LayoutParams(-2,-2));
        // The saved list is an encrypted file: read off the main thread.
        new Thread(()->{JSONObject roster=null;try{roster=new BotAccount(getApplicationContext()).rosterSummary();}catch(Exception signedOutOrUnread){}
            JSONObject found=roster;runOnUiThread(()->{if(!isFinishing())options(found);});},"grok-complication-setup").start();
    }

    private void options(JSONObject roster){
        String current=GrokComplicationService.chosen(this,instance);
        JSONObject primary=null;try{primary=GrokTileService.pick(roster).optJSONObject("primary");}catch(Exception ignored){}
        option(getString(R.string.complication_main),primary==null?getString(R.string.complication_main_detail):primary.optString("name"),ComplicationChoice.MAIN,current);
        option(getString(R.string.complication_recent),getString(R.string.complication_recent_detail),ComplicationChoice.RECENT,current);
        JSONArray bots=roster!=null&&roster.optBoolean("present")?roster.optJSONArray("bots"):null;
        if(bots==null||bots.length()==0){TextView note=text(getString(R.string.complication_signed_out),13,Look.onSurfaceVariant);
            LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,-2);np.topMargin=dp(10);list.addView(note,np);return;}
        TextView header=text(getString(R.string.complication_any),13,Look.onSurfaceVariant);
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);hp.topMargin=dp(12);hp.bottomMargin=dp(2);list.addView(header,hp);
        for(int i=0;i<Math.min(100,bots.length());i++){JSONObject b=bots.optJSONObject(i);if(b==null)continue;
            String id=b.optString("id"),name=b.optString("name");if(id.isEmpty()||name.isEmpty())continue;
            option(name,null,ComplicationChoice.BOT+id,current);}
    }

    /** One choice: a rounded row, filled when it's the current one. */
    private void option(String name,String detail,String choice,String current){
        boolean on=choice.equals(current);
        LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.VERTICAL);row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16),dp(detail==null?12:9),dp(16),dp(detail==null?12:9));row.setMinimumHeight(dp(48));
        GradientDrawable shape=new GradientDrawable();shape.setCornerRadius(dp(26));shape.setColor(on?Look.primaryContainer:Look.surface);
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(Look.alpha(Look.onSurface,.2f)),shape,null));
        TextView label=text(name,15,on?Look.onPrimaryContainer:Look.onSurface);label.setGravity(Gravity.START);label.setSingleLine(true);label.setEllipsize(android.text.TextUtils.TruncateAt.END);row.addView(label);
        if(detail!=null&&!detail.isEmpty()){TextView under=text(detail,12,on?Look.onPrimaryContainer:Look.onSurfaceVariant);under.setGravity(Gravity.START);under.setSingleLine(true);under.setEllipsize(android.text.TextUtils.TruncateAt.END);row.addView(under);}
        row.setContentDescription(detail==null||detail.isEmpty()?name:name+". "+detail);row.setStateDescription(on?getString(R.string.state_on):null);
        row.setClickable(true);row.setFocusable(true);
        row.setOnClickListener(v->{v.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);GrokComplicationService.choose(this,instance,choice);setResult(RESULT_OK);finish();});
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.topMargin=dp(6);list.addView(row,rp);
    }

    private TextView text(String value,int sp,int color){TextView v=new TextView(this);v.setText(value);v.setTextSize(sp);v.setTextColor(color);v.setGravity(Gravity.CENTER);return v;}
    private int dp(float value){return Math.round(value*getResources().getDisplayMetrics().density);}
}
