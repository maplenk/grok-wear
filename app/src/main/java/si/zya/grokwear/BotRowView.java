package si.zya.grokwear;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.BidiFormatter;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;

/**
 * One row of the Bot list: an unscaled clickable hit container (>= 52 dp, >= 62 dp at large type,
 * tagged "list" so EdgeScale only shrinks the decorative card child), updated in place on live
 * roster events without rebuilding the list.
 */
final class BotRowView {
    private static final int GREEN=0xff6dd58c,ORANGE=0xffffb340,UNREAD_BLUE=0xff1084fe,UNREAD_INK=0xff101012;

    final LinearLayout hitRow;
    private final Context context;
    private final float density;
    private final boolean preview;
    private final BotAvatarView face;
    private final ImageView starBadge;
    private final View workingDot;
    private final TextView nameLabel,subLabel,unreadPill,checkMark;
    private final View unreadDot;
    private final Rect focusRect=new Rect();
    private String avatarKey="";

    BotRowView(Context context,boolean preview){
        this.context=context;
        this.preview=preview;
        density=context.getResources().getDisplayMetrics().density;
        boolean largeFont=context.getResources().getConfiguration().fontScale>1.2f;
        int minH=dp(largeFont?62:52);

        // Outer clickable row stays unscaled at screen edges (EdgeScale descends into tag "list").
        hitRow=new LinearLayout(context);
        hitRow.setTag("list");
        hitRow.setOrientation(LinearLayout.VERTICAL);
        hitRow.setClickable(true);
        hitRow.setFocusable(true);
        hitRow.setMinimumHeight(minH);
        hitRow.setOnFocusChangeListener((v,hasFocus)->{
            if(hasFocus){focusRect.set(0,0,v.getWidth(),v.getHeight());v.requestRectangleOnScreen(focusRect,false);}
        });

        LinearLayout card=new LinearLayout(context);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setMinimumHeight(minH);
        card.setPadding(dp(10),dp(6),dp(10),dp(6));
        card.setDuplicateParentStateEnabled(true);
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(Look.surface);
        bg.setCornerRadius(dp(26));
        card.setBackground(new RippleDrawable(ColorStateList.valueOf(Look.alpha(Look.onSurface,.16f)),bg,null));
        hitRow.addView(card,new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT));

        // Avatar box (static face in the list: only settled Home face animates).
        FrameLayout avatar=new FrameLayout(context);
        face=new BotAvatarView(context);
        face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        avatar.addView(face,new FrameLayout.LayoutParams(dp(34),dp(34)));

        starBadge=new ImageView(context);
        starBadge.setImageResource(R.drawable.ic_m_star);
        starBadge.setImageTintList(ColorStateList.valueOf(0xffffffff));
        starBadge.setScaleType(ImageView.ScaleType.FIT_CENTER);
        starBadge.setPadding(dp(2.5f),dp(2.5f),dp(2.5f),dp(2.5f));
        GradientDrawable starBg=new GradientDrawable();
        starBg.setShape(GradientDrawable.OVAL);
        starBg.setColor(Look.STAR);
        starBg.setStroke(Math.max(1,dp(1.5f)),Look.surface);
        starBadge.setBackground(starBg);
        starBadge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        starBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams stp=new FrameLayout.LayoutParams(dp(14),dp(14),Gravity.BOTTOM|Gravity.END);
        avatar.addView(starBadge,stp);

        workingDot=new View(context);
        GradientDrawable dotBg=new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(GREEN);
        dotBg.setStroke(Math.max(1,dp(2)),Look.surface);
        workingDot.setBackground(dotBg);
        workingDot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        workingDot.setVisibility(View.GONE);
        FrameLayout.LayoutParams wdp=new FrameLayout.LayoutParams(dp(10),dp(10),Gravity.BOTTOM|Gravity.END);
        avatar.addView(workingDot,wdp);
        card.addView(avatar,new LinearLayout.LayoutParams(dp(34),dp(34)));

        LinearLayout names=new LinearLayout(context);
        names.setOrientation(LinearLayout.VERTICAL);

        nameLabel=new TextView(context);
        nameLabel.setTextSize(Look.LABEL_M);
        nameLabel.setTextColor(Look.onSurface);
        nameLabel.setTag("bot_name");
        nameLabel.setSingleLine(true);
        nameLabel.setEllipsize(TextUtils.TruncateAt.END);
        nameLabel.setHorizontallyScrolling(false);
        nameLabel.setIncludeFontPadding(false);
        nameLabel.setGravity(Gravity.START);
        nameLabel.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        nameLabel.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        names.addView(nameLabel,new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT));

        subLabel=new TextView(context);
        subLabel.setTextSize(12);
        subLabel.setSingleLine(true);
        subLabel.setEllipsize(TextUtils.TruncateAt.END);
        subLabel.setHorizontallyScrolling(false);
        subLabel.setIncludeFontPadding(false);
        subLabel.setGravity(Gravity.START);
        subLabel.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        subLabel.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        subLabel.setVisibility(View.GONE);
        names.addView(subLabel,new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1);
        np.setMarginStart(dp(8));
        card.addView(names,np);

        // Unread indicator: high-contrast dark ink on Grok Bot blue (5.21:1).
        unreadDot=new View(context);
        GradientDrawable udot=new GradientDrawable();
        udot.setShape(GradientDrawable.OVAL);
        udot.setColor(UNREAD_BLUE);
        unreadDot.setBackground(udot);
        unreadDot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        unreadDot.setVisibility(View.GONE);
        LinearLayout.LayoutParams udp=new LinearLayout.LayoutParams(dp(8),dp(8));
        udp.setMarginStart(dp(4));
        card.addView(unreadDot,udp);

        unreadPill=new TextView(context);
        unreadPill.setTextSize(11);
        unreadPill.setTextColor(UNREAD_INK);
        unreadPill.setTypeface(MainActivity.font(600));
        unreadPill.setGravity(Gravity.CENTER);
        unreadPill.setIncludeFontPadding(false);
        unreadPill.setMinWidth(dp(18));
        unreadPill.setPadding(dp(5),0,dp(5),0);
        GradientDrawable upill=new GradientDrawable();
        upill.setColor(UNREAD_BLUE);
        upill.setCornerRadius(dp(9));
        unreadPill.setBackground(upill);
        unreadPill.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        unreadPill.setVisibility(View.GONE);
        LinearLayout.LayoutParams upp=new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,dp(18));
        upp.setMarginStart(dp(4));
        card.addView(unreadPill,upp);

        // Dedicated non-colour selection cue, separate from unread.
        checkMark=new TextView(context);
        checkMark.setText("✓");
        checkMark.setTextSize(16);
        checkMark.setGravity(Gravity.CENTER);
        checkMark.setIncludeFontPadding(false);
        checkMark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        checkMark.setVisibility(View.GONE);
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(dp(20),LinearLayout.LayoutParams.WRAP_CONTENT);
        cp.setMarginStart(dp(2));
        card.addView(checkMark,cp);
    }

    /** Updates all row fields in place (safe for live roster events without rebuilding the screen). */
    void bind(String name,JSONObject metadata,boolean isMain,boolean selected,boolean enabled){
        hitRow.setEnabled(enabled);
        hitRow.setSelected(selected);
        hitRow.setStateDescription(selected?context.getString(R.string.state_selected):null);

        boolean awaiting=metadata!=null&&metadata.optBoolean("awaiting");
        boolean working=metadata!=null&&(metadata.optBoolean("isRunning")||metadata.optBoolean("isRunningTurn")||metadata.optBoolean("isComposingMessage"));
        int unread=metadata==null?0:Math.max(0,metadata.optInt("unreadCount",0));
        boolean hasUnread=metadata!=null&&(unread>0||metadata.optBoolean("hasUnread"));

        String id=metadata==null?"":metadata.optString("id","");
        String shape=preview?BotAvatarView.previewLook(name)[0]:metadata==null?"blob":AvatarPolicy.shape(metadata);
        String color=preview?BotAvatarView.previewLook(name)[1]:metadata==null?"":AvatarPolicy.color(metadata);
        String photo=preview||metadata==null?"":metadata.optString("avatarDataUrl","");
        String nextKey=id+"|"+name+"|"+shape+"|"+color+"|"+photo.hashCode();
        if(!nextKey.equals(avatarKey)){
            avatarKey=nextKey;
            face.setPreview(preview);
            face.setBotName(name);
            if(!preview&&!id.isEmpty())face.setAvatar(shape,color);
            if(!preview&&!photo.isEmpty())face.setPhotoDataUrl(photo);
            face.state("ready",Look.primaryDim,0);
            face.running(false);
        }

        starBadge.setVisibility(isMain?View.VISIBLE:View.GONE);
        if(working){
            FrameLayout.LayoutParams wdp=(FrameLayout.LayoutParams)workingDot.getLayoutParams();
            int nextGravity=isMain?(Gravity.TOP|Gravity.END):(Gravity.BOTTOM|Gravity.END);
            if(wdp.gravity!=nextGravity){wdp.gravity=nextGravity;workingDot.setLayoutParams(wdp);}
            workingDot.setVisibility(View.VISIBLE);
        }else{
            workingDot.setVisibility(View.GONE);
        }

        if(!TextUtils.equals(nameLabel.getText(),name))nameLabel.setText(name);
        nameLabel.setTypeface(MainActivity.font(hasUnread?700:500));
        nameLabel.setHorizontallyScrolling(false);

        String previewText=metadata==null?"":metadata.optString("lastMessagePreview","");
        String role=metadata==null?"":metadata.optString("title","");
        String second=working?context.getString(R.string.bot_working):!previewText.isEmpty()?MessageText.plain(previewText):role;
        if(awaiting){
            String clean=previewText.isEmpty()?"":MessageText.plain(previewText);
            String mark=context.getString(R.string.bot_needs_you);
            SpannableString line=new SpannableString(clean.isEmpty()?mark:mark+" · "+clean);
            line.setSpan(new ForegroundColorSpan(ORANGE),0,mark.length(),0);
            subLabel.setText(line);
            subLabel.setTextColor(Look.onSurfaceVariant);
            subLabel.setTag("bot_status");
            subLabel.setVisibility(View.VISIBLE);
        }else if(!second.isEmpty()){
            if(!TextUtils.equals(subLabel.getText(),second))subLabel.setText(second);
            subLabel.setTextColor(working?GREEN:Look.onSurfaceVariant);
            subLabel.setTag(working?"bot_status":"bot_excerpt");
            subLabel.setVisibility(View.VISIBLE);
        }else{
            subLabel.setVisibility(View.GONE);
        }
        subLabel.setHorizontallyScrolling(false);

        if(hasUnread&&unread>0){
            unreadDot.setVisibility(View.GONE);
            unreadPill.setText(unread>99?"99+":Integer.toString(unread));
            unreadPill.setVisibility(View.VISIBLE);
        }else if(hasUnread){
            unreadPill.setVisibility(View.GONE);
            unreadDot.setVisibility(View.VISIBLE);
        }else{
            unreadPill.setVisibility(View.GONE);
            unreadDot.setVisibility(View.GONE);
        }

        if(selected){
            checkMark.setTextColor(Look.botText(BotPages.glowColor(metadata,preview)));
            checkMark.setVisibility(View.VISIBLE);
        }else{
            checkMark.setVisibility(View.GONE);
        }

        StringBuilder spoken=new StringBuilder(BidiFormatter.getInstance().unicodeWrap(name));
        if(isMain)spoken.append(", ").append(context.getString(R.string.bot_primary));
        if(awaiting)spoken.append(", ").append(context.getString(R.string.bot_spoken_needs_you));
        if(working)spoken.append(", ").append(context.getString(R.string.bot_spoken_working));
        if(unread>0)spoken.append(", ").append(context.getResources().getQuantityString(R.plurals.bot_spoken_unread_count,unread,unread));
        else if(hasUnread)spoken.append(", ").append(context.getString(R.string.bot_spoken_unread));
        hitRow.setContentDescription(spoken.toString());
    }

    private int dp(float value){return Math.round(value*density);}
}
