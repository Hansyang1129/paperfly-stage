package cn.paperfly.workbench;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/** An upright app icon for a preview corner or icon-only card, including a split-member indicator. */
final class RailAppBadge extends FrameLayout {
    final ImageView icon;
    private final TextView count;
    private String name="";
    private boolean paused,deferred;
    RailAppBadge(Context context){
        super(context);setClipChildren(false);
        icon=new ImageView(context);icon.setScaleType(ImageView.ScaleType.FIT_CENTER);icon.setPadding(dp(1),dp(1),dp(1),dp(1));
        GradientDrawable background=new GradientDrawable();background.setColor(0x2416181d);background.setCornerRadius(dp(12));background.setStroke(Math.max(1,dp(.5f)),0x14ffffff);icon.setBackground(background);icon.setClipToOutline(true);
        addView(icon,new LayoutParams(-1,-1));
        count=new TextView(context);count.setTextSize(9);count.setTextColor(WorkbenchUi.ON_ACCENT);count.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));count.setGravity(Gravity.CENTER);
        GradientDrawable circle=new GradientDrawable();circle.setColor(WorkbenchUi.ACCENT);circle.setCornerRadius(dp(8));count.setBackground(circle);
        LayoutParams lp=new LayoutParams(dp(16),dp(16),Gravity.TOP|Gravity.RIGHT);lp.topMargin=-dp(3);lp.rightMargin=-dp(3);addView(count,lp);
        setElevation(dp(2));setFocusable(true);
    }
    void describe(String name,int members){this.name=name;updateDescription();setTooltipText(name);count.setVisibility(members>1?VISIBLE:GONE);if(members>1)count.setText(Integer.toString(members));}
    void setPausedDescription(boolean value){if(paused==value)return;paused=value;updateDescription();}
    void setDeferredDescription(boolean value){if(deferred==value)return;deferred=value;updateDescription();}
    private void updateDescription(){
        String suffix=deferred?"，未打开，点按打开":(paused?"，已暂停，点按恢复":"");
        setContentDescription("切换到"+name+suffix);
    }
    private int dp(float value){return Math.round(value*getResources().getDisplayMetrics().density);}
}
