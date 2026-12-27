package si.zya.grokwear;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/**
 * List items shrink a little as they near the round screen's top and bottom, as Wear OS's transforming lists do, so
 * a row never runs into the bezel at full width. Rows are the page's direct children, and the children of a list
 * nested in it (tag "list" or "chat"); a view tagged "hero" keeps its size.
 */
final class EdgeScale {
    private EdgeScale(){}
    /** Fraction of the screen height, at each end, over which a row shrinks. */
    static final float ZONE=.24f;
    /** Smallest scale, at the very edge. */
    static final float MIN=.82f;

    /** Scale for a row whose centre is at y (0 top … 1 bottom of the screen). */
    static float scale(float y){
        float edge=Math.min(y,1-y);if(edge>=ZONE)return 1;if(edge<=0)return MIN;
        float t=1-edge/ZONE;t=t*t*(3-2*t);return 1-(1-MIN)*t;
    }

    private static final int[] LOC=new int[2];

    static void apply(ScrollView scroll,LinearLayout body){
        if(body==null||scroll.getHeight()==0)return;
        if(!scroll.getResources().getConfiguration().isScreenRound())return;
        scroll.getLocationOnScreen(LOC);
        float screen=scroll.getRootView().getHeight();if(screen<=0)return;
        each(body,LOC[1]-scroll.getScrollY(),screen);
    }
    static boolean rowVisible(float top,float bottom,float screen){return bottom>0&&top<screen;}
    private static void each(ViewGroup group,int originY,float screen){
        for(int i=0;i<group.getChildCount();i++){View row=group.getChildAt(i);
            if("hero".equals(row.getTag())||row.getVisibility()!=View.VISIBLE)continue;
            int h=row.getHeight();
            if(h==0)continue;
            int top=originY+row.getTop();
            if(!rowVisible(top,top+h,screen))continue;
            if(row instanceof LinearLayout&&("list".equals(row.getTag())||"chat".equals(row.getTag()))){each((ViewGroup)row,top,screen);continue;}
            float centre=top+h/2f;
            float s=scale(centre/screen);
            if(Math.abs(row.getScaleX()-s)>.002f){row.setPivotX(row.getWidth()/2f);row.setPivotY(h/2f);row.setScaleX(s);row.setScaleY(s);}
        }
    }
    // The bottom action's pill, in dp: its height, its gap above the screen's edge, and the room kept clear at its corners.
    static final int EDGE_H=52,EDGE_GAP=16,EDGE_CLEAR=6;
    /** The widest pill of height h whose bottom sits gap above a round screen's edge, with its corners clear inside it. */
    static float edgeWidth(float radius,float h,float gap,float clear){float r=h/2,a=radius-clear-r,b=radius-gap-r;return a<=0||b<0||a<=b?h:2*((float)Math.sqrt(a*a-b*b)+r);}
}
