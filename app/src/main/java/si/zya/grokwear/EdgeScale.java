package si.zya.grokwear;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/**
 * List items shrink a little as they near the round screen's top and bottom, as Wear OS's transforming lists do, so
 * a row never runs into the bezel at full width. Rows are the page's direct children, and the children of a list
 * nested in it (tag "list" or "chat"); a view tagged "hero" keeps its size.
 *
 * Touch safety: a clickable row whose visual card is a child tagged VISUAL_TAG keeps its outer touch target at
 * scale 1.0 while only its decorative child scales. Any other clickable view is clamped so its vertical touch
 * height never falls below MIN_TOUCH_DP near the screen's edge.
 */
final class EdgeScale {
    private EdgeScale(){}
    /** Tag on a decorative child inside an unscaled clickable row wrapper. */
    static final String VISUAL_TAG="edge_visual";
    /** Fraction of the screen height, at each end, over which a row shrinks. */
    static final float ZONE=.24f;
    /** Smallest scale, at the very edge. */
    static final float MIN=.82f;
    /** Minimum touch height (dp) for any clickable row near the bezel. */
    static final float MIN_TOUCH_DP=48f;

    /** Scale for a row whose centre is at y (0 top … 1 bottom of the screen). */
    static float scale(float y){
        float edge=Math.min(y,1-y);if(edge>=ZONE)return 1;if(edge<=0)return MIN;
        float t=1-edge/ZONE;t=t*t*(3-2*t);return 1-(1-MIN)*t;
    }

    private static final int[] LOC=new int[2];

    /** Vertical scale clamped so a clickable row of heightDp never shrinks below minTouchDp. */
    static float touchSafeScale(float rawScale,float heightDp,float minTouchDp){
        if(heightDp<=0||minTouchDp<=0)return rawScale;
        if(heightDp<=minTouchDp)return 1f;
        return Math.max(rawScale,Math.min(1f,minTouchDp/heightDp));
    }

    /** Returns the decorative visual child tagged VISUAL_TAG if present, else null. */
    static View visualChild(View row){
        if(!(row instanceof ViewGroup))return null;
        ViewGroup g=(ViewGroup)row;
        for(int i=0;i<g.getChildCount();i++){View child=g.getChildAt(i);if(VISUAL_TAG.equals(child.getTag()))return child;}
        return null;
    }

    static boolean rowVisible(float top,float bottom,float screen){return bottom>0&&top<screen;}

    static void apply(ScrollView scroll,LinearLayout body){
        if(body==null||scroll.getHeight()==0)return;
        if(!scroll.getResources().getConfiguration().isScreenRound())return;
        scroll.getLocationOnScreen(LOC);
        float screen=scroll.getRootView().getHeight();if(screen<=0)return;
        float density=scroll.getResources().getDisplayMetrics().density;
        each(body,LOC[1]-scroll.getScrollY(),screen,density);
    }
    private static void each(ViewGroup group,int originY,float screen,float density){
        for(int i=0;i<group.getChildCount();i++){View row=group.getChildAt(i);
            if("hero".equals(row.getTag())||row.getVisibility()!=View.VISIBLE)continue;
            int h=row.getHeight();
            if(h==0)continue;
            int top=originY+row.getTop();
            if(!rowVisible(top,top+h,screen))continue;
            if(row instanceof LinearLayout&&("list".equals(row.getTag())||"chat".equals(row.getTag()))){each((ViewGroup)row,top,screen,density);continue;}
            float centre=top+h/2f;
            float s=scale(centre/screen);
            View visual=visualChild(row);
            if(visual!=null){
                if(row.getScaleX()!=1f||row.getScaleY()!=1f){row.setScaleX(1f);row.setScaleY(1f);}
                if(visual.getWidth()>0&&visual.getHeight()>0&&Math.abs(visual.getScaleX()-s)>.002f){
                    visual.setPivotX(visual.getWidth()/2f);visual.setPivotY(visual.getHeight()/2f);visual.setScaleX(s);visual.setScaleY(s);
                }
                continue;
            }
            float sy=row.isClickable()&&density>0?touchSafeScale(s,h/density,MIN_TOUCH_DP):s;
            if(Math.abs(row.getScaleX()-s)>.002f||Math.abs(row.getScaleY()-sy)>.002f){
                row.setPivotX(row.getWidth()/2f);row.setPivotY(h/2f);row.setScaleX(s);row.setScaleY(sy);
            }
        }
    }
    // The bottom action's pill, in dp: its height, its gap above the screen's edge, and the room kept clear at its corners.
    static final int EDGE_H=52,EDGE_GAP=16,EDGE_CLEAR=6;
    /** The widest pill of height h whose bottom sits gap above a round screen's edge, with its corners clear inside it. */
    static float edgeWidth(float radius,float h,float gap,float clear){float r=h/2,a=radius-clear-r,b=radius-gap-r;return a<=0||b<0||a<=b?h:2*((float)Math.sqrt(a*a-b*b)+r);}
}
