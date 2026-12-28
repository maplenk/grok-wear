package si.zya.grokwear;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/**
 * The scrolling conversation in a call. The Bot's newest words appear one at a time; earlier lines never re-wrap. It
 * follows new words only while at the bottom. A screen reader gets each turn's whole text, never word by word.
 */
@android.annotation.SuppressLint("ViewConstructor")
final class CaptionPane extends ScrollView {
    private static final class Row{final int id;final boolean user;final TextView view;String target="";int shown;Row(int id,boolean user,TextView view){this.id=id;this.user=user;this.view=view;}}
    private final LinearLayout column;private final List<Row> rows=new ArrayList<>();private final float density,sp;private final int width;
    private boolean following=true,returning,touching,primed,ticking;private Runnable followChanged=()->{};
    private final Runnable tick=this::step;
    CaptionPane(Context context,float textSp,int widthPx){super(context);density=getResources().getDisplayMetrics().density;sp=textSp;width=widthPx;
        setVerticalScrollBarEnabled(false);setVerticalFadingEdgeEnabled(true);setFadingEdgeLength(px(18));setFocusable(false);setClipToPadding(true);
        column=new LinearLayout(context);column.setOrientation(LinearLayout.VERTICAL);addView(column,new LayoutParams(-1,-2));}
    private int px(float dp){return Math.round(dp*density);}
    void onFollowChanged(Runnable listener){followChanged=listener;}
    boolean scrolledUp(){return !following;}
    /** Back to the newest words. */
    void newest(){follow(true);returning=true;int to=FollowNewest.bottom(column.getHeight(),getHeight());if(ValueAnimator.areAnimatorsEnabled())smoothScrollTo(0,to);else scrollTo(0,to);}
    /** Preview only: as if the reader had scrolled back to the start. */
    void start(){follow(false);returning=false;scrollTo(0,0);}
    private void follow(boolean value){if(following!=value){following=value;followChanged.run();}}
    /** bot and you name the speakers for a screen reader. The first call shows everything at once: it is what was already said. */
    void sync(List<CaptionLog.Line> lines,String bot,String you,boolean paced){
        while(!rows.isEmpty()&&(lines.isEmpty()||rows.get(0).id<lines.get(0).id))column.removeView(rows.remove(0).view);
        if(rows.isEmpty()){follow(true);}
        for(int i=0;i<lines.size();i++){
            CaptionLog.Line line=lines.get(i);
            if(i==rows.size())rows.add(add(line));
            Row row=rows.get(i);String target=line.display();boolean newest=i==lines.size()-1;
            boolean reveal=paced&&primed&&!line.user&&newest&&ValueAnimator.areAnimatorsEnabled();
            if(target.equals(row.target)){if(!reveal&&row.shown<target.length())show(row,target.length());continue;}
            // Revised words replace what is shown; added words are revealed after it.
            int keep=target.startsWith(row.target.substring(0,Math.min(row.shown,row.target.length())))?row.shown:0;
            row.target=target;row.view.setContentDescription((line.user?you:bot)+": "+target);
            show(row,reveal?Math.min(keep,target.length()):target.length());
            row.view.setVisibility(target.isEmpty()?GONE:VISIBLE);
        }
        primed=true;schedule();
    }
    private Row add(CaptionLog.Line line){
        TextView view=new TextView(getContext());view.setTextSize(sp);view.setTextColor(0xffffffff);view.setIncludeFontPadding(false);
        view.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
        // Greedy line breaks, so words already on screen never move when more arrive.
        view.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE);view.setTextAlignment(TEXT_ALIGNMENT_VIEW_START);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(line.user?-2:-1,-2);if(!rows.isEmpty())p.topMargin=px(8);
        if(line.user){p.gravity=Gravity.END;view.setMaxWidth(Math.round(width*.86f));view.setPadding(px(9),px(5),px(9),px(5));
            GradientDrawable bubble=new GradientDrawable();bubble.setColor(Look.surfaceHigh);bubble.setCornerRadius(px(13));view.setBackground(bubble);}
        column.addView(view,p);return new Row(line.id,line.user,view);
    }
    private void show(Row row,int length){row.shown=length;row.view.setText(row.target.substring(0,length));}
    private Row revealing(){Row last=rows.isEmpty()?null:rows.get(rows.size()-1);return last!=null&&last.shown<last.target.length()?last:null;}
    private void schedule(){if(!ticking&&revealing()!=null&&getWindowVisibility()!=GONE){ticking=true;postDelayed(tick,WordPace.STEP_MS);}}
    private void step(){ticking=false;Row row=revealing();if(row==null)return;
        if(!isShown()){show(row,row.target.length());return;}
        show(row,WordPace.next(row.target,row.shown));schedule();}
    private void finish(){removeCallbacks(tick);ticking=false;Row row=revealing();if(row!=null)show(row,row.target.length());}
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();ticking=false;schedule();}
    @Override protected void onDetachedFromWindow(){removeCallbacks(tick);ticking=false;super.onDetachedFromWindow();}
    @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);if(visibility!=VISIBLE&&column!=null)finish();}
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){super.onLayout(changed,l,t,r,b);
        if(following&&!touching&&!returning)scrollTo(0,FollowNewest.bottom(column.getHeight(),getHeight()));}
    @Override protected void onScrollChanged(int l,int t,int oldl,int oldt){super.onScrollChanged(l,t,oldl,oldt);
        boolean bottom=FollowNewest.atBottom(t,column.getHeight(),getHeight(),px(8));
        if(returning){if(bottom)returning=false;return;}
        follow(bottom);}
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){touching=true;returning=false;}
        else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){touching=false;post(()->follow(FollowNewest.atBottom(getScrollY(),column.getHeight(),getHeight(),px(8))));}
        return super.dispatchTouchEvent(event);
    }
}
