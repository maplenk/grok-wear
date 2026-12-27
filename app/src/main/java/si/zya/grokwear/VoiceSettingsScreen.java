package si.zya.grokwear;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A Bot's voice, speed and language, as three rows with their current values (rows, for any screen) that each open a
 * list with radio marks. The values are the saved Bot list's, read again from Grok when the rows appear, so a change
 * made on the phone shows.
 */
final class VoiceSettingsScreen {
    /** The few views MainActivity lends the page, so it looks like its other lists. */
    interface Ui {
        Context context();
        void title(String text);
        TextView line(String text,boolean strong);
        /**
         * A row, not yet added anywhere. With picked null it opens something, else it is a radio choice; with choose
         * null it only shows its value.
         */
        View row(String name,String detail,int icon,Boolean picked,Runnable choose);
        void add(View view);
        void back(Runnable back);
        /** Shows the list screen, from whatever screen holds the rows; false when the list screen was already shown. */
        boolean showList();
        /** Back to the screen the list was opened from. */
        void leave();
        /** Draws the page again; top starts it at the top. Does nothing when the rows aren't on screen. */
        void redraw(boolean top);
        void saved(String botId,JSONObject confirmed);
    }
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final ExecutorService READS=daemon("grok-voice-read");
    // Kept for the process, so a change still on its way survives the screen being recreated.
    private static final VoiceSettings.Saves SAVES=new VoiceSettings.Saves(daemon("grok-voice-save"),MAIN::post);
    private static ExecutorService daemon(String name){
        return Executors.newSingleThreadExecutor(task->{Thread thread=new Thread(task,name);thread.setDaemon(true);return thread;});
    }

    private final Ui ui;private final BotAccount account;
    private JSONObject row=new JSONObject();private String botId="",identity="",list="",demo="";
    private boolean preview,embedded;private int generation;private long loadedAt;
    private static final long FRESH_MS=30_000;

    VoiceSettingsScreen(Ui ui,BotAccount account){this.ui=ui;this.account=account;SAVES.listen(this::done);}

    /** Opens the page for a Bot, from what the app already has of it. */
    void open(JSONObject bot){
        preview=false;demo="";list="";
        if(!botId.equals(bot.optString("id"))){botId=bot.optString("id");identity="";}
        row=copy(bot);loadedAt=SystemClock.elapsedRealtime();SAVES.listen(this::done);load(true);
    }
    /** Demo pages: no sign-in, no request. Choices only change what is shown. */
    void preview(String name){
        preview=true;demo=name;embedded=false;list=name.endsWith("_voices")?VoiceSettings.VOICE:name.endsWith("_speeds")?VoiceSettings.SPEED:name.endsWith("_languages")?VoiceSettings.LANGUAGE:"";
        botId="preview-voice";identity="preview";generation++;
        try{row=new JSONObject().put("id",botId).put("name","Travel Bot").put("harness",GrokCore.SERVER_HARNESS)
                .put("voiceId",name.endsWith("_unknown")?"nova2":"orion").put("voiceSpeed",1.25)
                .put("viewerIsOwner",!name.endsWith("_readonly"));}
        catch(Exception impossible){row=new JSONObject();}
    }
    /** Closes an open list; false when the caller should leave: from the page, or a list opened elsewhere. */
    boolean closeList(){
        if(list.isEmpty()){SAVES.clearError(identity,botId);return false;}
        list="";return !embedded;
    }
    /** The list screen; selected is the app's current Bot, which the page follows. */
    void render(JSONObject selected){
        if(!preview&&!botId.equals(selected.optString("id")))open(selected);
        if(!list.isEmpty()){choices();return;}
        ui.title(ui.context().getString(R.string.call_extras_settings));
        ui.add(ui.line(row.optString("name",ui.context().getString(R.string.bot_your_bot)),false));
        ui.add(views());
        ui.back(null);
    }
    /**
     * Voice, Speed and Language of this Bot as one view, for the top of Settings (under the face and name). Empty when
     * there is no Bot. Each row opens its list, and choosing or Back returns to the screen that holds the rows.
     */
    View rows(JSONObject bot){
        if(!preview&&bot.optString("id").isEmpty())return new View(ui.context());
        if(!preview&&(!botId.equals(bot.optString("id"))||SystemClock.elapsedRealtime()-loadedAt>FRESH_MS))open(bot);
        list="";
        return views();
    }
    private View views(){
        Context context=ui.context();
        LinearLayout group=new LinearLayout(context);group.setOrientation(LinearLayout.VERTICAL);
        group.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
        boolean editable=VoiceSettings.editable(row),online=preview||VoiceService.online(context);
        for(String field:new String[]{VoiceSettings.VOICE,VoiceSettings.SPEED,VoiceSettings.LANGUAGE}){
            Object saving=preview?(demo.endsWith("_saving")&&VoiceSettings.VOICE.equals(field)?"ara":null):SAVES.pending(identity,botId,field);
            String value=name(field,saving!=null?saving:VoiceSettings.current(row,field));
            if(saving!=null)value=context.getString(R.string.voice_saving,value);
            int icon=VoiceSettings.VOICE.equals(field)?R.drawable.ic_m_waveform:VoiceSettings.SPEED.equals(field)?R.drawable.ic_m_speed:R.drawable.ic_m_globe;
            group.addView(ui.row(label(field),value,icon,null,editable&&online?()->openList(field):null));
        }
        String error=preview?(demo.endsWith("_failed")?VoiceSettings.FAILED:""):SAVES.error(identity,botId);
        if(!error.isEmpty())group.addView(ui.line(VoiceSettings.FAILED.equals(error)?context.getString(R.string.voice_failed):CoreText.show(context,error),true));
        if(!editable)group.addView(ui.line(context.getString(R.string.voice_owner_only),false));
        else if(!online)group.addView(ui.line(CoreText.show(context,VoiceService.OFFLINE),false));
        return group;
    }
    private void openList(String field){
        list=field;embedded=ui.showList();if(!embedded)ui.redraw(true);
    }
    private void choices(){
        ui.title(label(list));
        Object saving=preview?null:SAVES.pending(identity,botId,list),shown=saving!=null?saving:VoiceSettings.current(row,list);
        if(saving!=null)ui.add(ui.line(ui.context().getString(R.string.voice_saving,name(list,saving)),false));
        if(VoiceSettings.VOICE.equals(list))for(String id:VoiceSettings.VOICES)choice(id,shown);
        else if(VoiceSettings.SPEED.equals(list))for(double speed:GrokCore.VOICE_SPEEDS)choice(speed,shown);
        else{choice(VoiceSettings.AUTO,shown);for(String code:VoiceSettings.LANGUAGES)choice(code,shown);}
        ui.back(null);
    }
    private void choice(Object value,Object shown){
        String field=list;
        ui.add(ui.row(name(field,value),"",0,value.equals(shown),()->choose(field,value,shown)));
    }
    private void choose(String field,Object value,Object shown){
        list="";
        // The value already shown is never sent.
        if(!value.equals(shown)){
            if(preview){try{VoiceSettings.apply(row,new JSONObject().put(field,value));}catch(Exception ignored){}}
            else if(!identity.isEmpty()){BotAccount owner=account;String who=identity,bot=botId;SAVES.start(who,bot,field,value,()->owner.setVoice(who,bot,field,value));}
        }
        if(embedded)ui.leave();else ui.redraw(true);
    }
    private void done(String who,String bot,JSONObject confirmed){
        if(confirmed!=null&&who.equals(identity))ui.saved(bot,confirmed);
        if(preview||!who.equals(identity)||!bot.equals(botId))return;
        if(confirmed!=null){try{VoiceSettings.apply(row,confirmed);}catch(Exception ignored){}}
        // A failed or lost change may still have taken effect: ask Grok what the Bot has now.
        else load(true);
        ui.redraw(false);
    }
    /** The saved row first, then (refresh) Grok's current Bot list, whose values win. */
    private void load(boolean refresh){
        int mine=++generation;String bot=botId;
        READS.execute(()->{
            try{
                JSONObject state=account.authState();if(!state.optBoolean("linked"))return;
                String who=state.optString("account_key")+"/"+state.optString("auth_generation");
                post(mine,who,find(account.cachedRoster().optJSONArray("bots"),bot));
                if(!refresh)return;
                account.bots();
                post(mine,who,find(account.cachedRoster().optJSONArray("bots"),bot));
            }catch(Exception unavailable){
                // Offline or signed out: the saved values stay; the app's own screens say why.
                android.util.Log.i("GrokWearVoice","voice settings not refreshed: "+unavailable.getClass().getSimpleName());
            }
        });
    }
    private void post(int mine,String who,JSONObject found){
        MAIN.post(()->{if(mine!=generation)return;identity=who;if(found!=null)row=found;ui.redraw(false);});
    }
    private static JSONObject find(JSONArray rows,String id){
        if(rows!=null)for(int i=0;i<rows.length();i++){JSONObject found=rows.optJSONObject(i);if(found!=null&&id.equals(found.optString("id")))return found;}
        return null;
    }
    private static JSONObject copy(JSONObject bot){
        try{return new JSONObject(bot.toString());}catch(Exception impossible){return new JSONObject();}
    }
    private String label(String field){
        return ui.context().getString(VoiceSettings.VOICE.equals(field)?R.string.voice_setting_voice:VoiceSettings.SPEED.equals(field)?R.string.voice_setting_speed:R.string.voice_setting_language);
    }
    private String name(String field,Object value){
        if(VoiceSettings.SPEED.equals(field))return VoiceSettings.speedName(((Number)value).doubleValue());
        String text=String.valueOf(value);
        if(VoiceSettings.VOICE.equals(field))return text.isEmpty()?ui.context().getString(R.string.voice_default):VoiceSettings.voiceName(text);
        if(VoiceSettings.AUTO.equals(text))return ui.context().getString(R.string.voice_language_auto);
        String[] names=ui.context().getResources().getStringArray(R.array.voice_languages);
        for(int i=0;i<VoiceSettings.LANGUAGES.length&&i<names.length;i++)if(VoiceSettings.LANGUAGES[i].equals(text))return names[i];
        return text;
    }
}
