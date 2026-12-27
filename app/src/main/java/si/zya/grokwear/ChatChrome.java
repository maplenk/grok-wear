package si.zya.grokwear;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.text.BidiFormatter;
import android.text.Layout;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Visual building blocks for the restyled Chat screen: compact Bot header, time-line separator,
 * "New messages" unread divider, typing-dots bubble, and the paired Message + Call bottom dock
 * with enough scroll clearance that the last message never sits under the buttons.
 */
final class ChatChrome {
    private ChatChrome(){}
    /** Bottom padding reserved on the chat ScrollView so the last message clears the dock and scrim. */
    static final int BOTTOM_ROOM_DP=88;
    /** Height of the transparent-to-black bottom scrim behind the paired dock. */
    static final int SCRIM_HEIGHT_DP=84;
    /** Horizontal half-spacing between the paired dock button centres (48 dp squares fit on 192/227/240 dp). */
    static final float DOCK_OFFSET_DP=29f;
    /** Bottom inset of the paired dock on round screens (dp). */
    static final float DOCK_INSET_ROUND_DP=17f;
    static final float DOCK_INSET_SQUARE_DP=10f;

    /** Clear at the top, black from the buttons' upper edge (solid, a share of the height) down, so no words show around them. */
    static GradientDrawable edgeFade(float solid){
        GradientDrawable fade=new GradientDrawable();fade.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        fade.setColors(new int[]{0x00000000,0xf0000000,0xff000000,0xff000000},new float[]{0f,solid,solid+.2f,1f});return fade;
    }

    /** Adds the compact Bot header (face beside Bot-tinted name, optional pin row, and 48 dp Bots/Settings pills). */
    static void addHeader(
        Context context,LinearLayout body,int side,float fontScale,
        BotAvatarView face,String botName,int botColor,View[] pinViews,
        View botsButton,View settingsButton
    ){
        float d=context.getResources().getDisplayMetrics().density;
        LinearLayout hero=new LinearLayout(context);
        hero.setTag("hero");
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setPadding(Math.round(side*.08f*d),Math.round(28*d),Math.round(side*.08f*d),Math.round(4*d));

        LinearLayout titleRow=new LinearLayout(context);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER);
        int facePx=Math.round((fontScale>1.2f?28:34)*d);
        face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        titleRow.addView(face,new LinearLayout.LayoutParams(facePx,facePx));

        TextView name=new TextView(context);
        name.setText(BidiFormatter.getInstance().unicodeWrap(botName==null?"":botName));
        name.setTextSize(fontScale>1.2f?14f:16f);
        name.setTextColor(Look.botText(botColor));
        name.setTypeface(MainActivity.font(600));
        name.setSingleLine(true);name.setHorizontallyScrolling(false);name.setEllipsize(TextUtils.TruncateAt.END);
        name.setIncludeFontPadding(false);
        name.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
        name.setAccessibilityHeading(true);
        name.setContentDescription(context.getString(R.string.ready_current_bot,botName));
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-2,-2);
        np.setMarginStart(Math.round(8*d));
        titleRow.addView(name,np);
        hero.addView(titleRow,new LinearLayout.LayoutParams(-1,-2));

        if(pinViews!=null){
            if(pinViews[0]!=null){
                LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,-2);
                cp.topMargin=Math.round(4*d);
                hero.addView(pinViews[0],cp);
            }
            LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-2,Math.round(48*d));
            pp.topMargin=Math.round(2*d);
            hero.addView(pinViews[1],pp);
        }

        if(botsButton!=null||settingsButton!=null){
            LinearLayout nav=new LinearLayout(context);
            nav.setOrientation(LinearLayout.HORIZONTAL);
            nav.setGravity(Gravity.CENTER);
            if(botsButton!=null)nav.addView(botsButton,new LinearLayout.LayoutParams(-2,Math.round(48*d)));
            if(settingsButton!=null){
                LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(Math.round(48*d),Math.round(48*d));
                gp.setMarginStart(Math.round(6*d));
                nav.addView(settingsButton,gp);
            }
            LinearLayout.LayoutParams navP=new LinearLayout.LayoutParams(-1,-2);
            navP.topMargin=Math.round(4*d);
            hero.addView(nav,navP);
        }
        body.addView(hero,new LinearLayout.LayoutParams(-1,-2));
    }

    /** Adds a quiet centred time line ("Today 14:05", "Yesterday 14:05"). */
    static void addTimeLine(Context context,LinearLayout chat,String formatted){
        if(formatted==null||formatted.isEmpty())return;
        float d=context.getResources().getDisplayMetrics().density;
        TextView line=new TextView(context);
        line.setText(BidiFormatter.getInstance().unicodeWrap(formatted));
        line.setTextSize(11f);
        line.setTextColor(Look.onSurfaceVariant);
        line.setTypeface(MainActivity.font(500));
        line.setGravity(Gravity.CENTER);
        line.setIncludeFontPadding(false);
        line.setSingleLine(true);line.setHorizontallyScrolling(false);line.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
        p.topMargin=Math.round(10*d);p.bottomMargin=Math.round(2*d);
        chat.addView(line,p);
    }

    /** Adds the "New messages" divider at the first unread entry, tinted with the Bot's accessible accent. */
    static void addNewMessagesDivider(Context context,LinearLayout chat,int botColor){
        float d=context.getResources().getDisplayMetrics().density;
        int accent=Look.botText(botColor),rule=Look.alpha(accent,.35f);
        LinearLayout row=new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setTag("new_messages_divider");
        View left=new View(context);left.setBackgroundColor(rule);left.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        View right=new View(context);right.setBackgroundColor(rule);right.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int lineH=Math.max(1,Math.round(d));
        row.addView(left,new LinearLayout.LayoutParams(0,lineH,1));
        TextView label=new TextView(context);
        label.setText(R.string.chat_new_messages);
        label.setTextSize(11f);label.setTextColor(accent);label.setTypeface(MainActivity.font(600));
        label.setIncludeFontPadding(false);label.setSingleLine(true);label.setHorizontallyScrolling(false);
        label.setPadding(Math.round(6*d),0,Math.round(6*d),0);
        row.addView(label,new LinearLayout.LayoutParams(-2,-2));
        row.addView(right,new LinearLayout.LayoutParams(0,lineH,1));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
        p.topMargin=Math.round(10*d);p.bottomMargin=Math.round(4*d);
        chat.addView(row,p);
    }

    /** Adds a start-aligned Bot typing-dots bubble while the Bot is working. */
    static void addTypingBubble(Context context,LinearLayout chat,int botColor,float[] botRadii){
        float d=context.getResources().getDisplayMetrics().density;
        int strokePx=Math.max(1,Math.round(d));
        FrameLayout bubble=new FrameLayout(context);
        bubble.setTag("typing_dots");
        bubble.setPadding(Math.round(12*d),Math.round(10*d),Math.round(12*d),Math.round(10*d));
        bubble.setBackground(PagesLook.borderedRadii(PagesLook.botBubbleFill(),PagesLook.botBubbleRim(),botRadii,strokePx));
        TypingDotsView dots=new TypingDotsView(context);
        dots.setDotColor(Look.botText(botColor));
        bubble.addView(dots,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-2,-2);
        bp.gravity=Gravity.START;bp.topMargin=Math.round(6*d);
        chat.addView(bubble,bp);
    }

    /**
     * Adds the bottom scrim and paired 48 dp StageButton dock (Message at start, Call at end) at
     * x = R +/- 29 dp, bottom inset 17 dp (10 dp on square screens), so 48 dp squares fit inside 192/227/240 dp.
     */
    static void addDock(
        Context context,FrameLayout root,int side,boolean round,String botName,
        boolean canMessage,boolean canCall,Runnable onMessage,Runnable onCall
    ){
        float d=context.getResources().getDisplayMetrics().density;
        View scrim=new View(context);
        scrim.setBackground(edgeFade(.24f));
        scrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root.addView(scrim,new FrameLayout.LayoutParams(-1,Math.round(SCRIM_HEIGHT_DP*d),Gravity.BOTTOM));

        float inset=round?DOCK_INSET_ROUND_DP:DOCK_INSET_SQUARE_DP;
        float cy=side-inset-RoundStage.TOUCH/2f;
        float visual=Math.max(40f,RoundStage.sideVisual(side));
        float cxStart=side/2f-DOCK_OFFSET_DP;
        float cxEnd=side/2f+DOCK_OFFSET_DP;

        StageButton message=new StageButton(context,visual,RoundStage.TOUCH)
            .fill(PagesLook.botBubbleFill())
            .icon(R.drawable.ic_m_edit,20)
            .action(context.getString(R.string.message_description,botName),onMessage);
        message.setEnabled(canMessage);
        if(!canMessage)message.setAlpha(.45f);
        message.place(root,cxStart,cy);

        StageButton call=new StageButton(context,visual,RoundStage.TOUCH)
            .fill(Look.primary)
            .icon(R.drawable.ic_m_call,20)
            .action(context.getString(R.string.chat_call_description,botName),onCall);
        call.setColorFilter(Look.onPrimary,PorterDuff.Mode.SRC_IN);
        call.setEnabled(canCall);
        if(!canCall)call.setAlpha(.45f);
        call.place(root,cxEnd,cy);
    }
}
