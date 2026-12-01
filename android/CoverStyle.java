package app.folderenhancer.android;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.widget.Button;
import android.widget.TextView;

final class CoverStyle {
    static final int SURFACE = 0xff191919;
    static final int CARD = 0xff292929;
    static final int TEXT = 0xfff5f5f5;
    static final int MUTED = 0xffb8b8b8;
    static final int BORDER = 0xff545454;
    static final int ACCENT = 0xff1ed760;
    static final int ERROR = 0xffffb4a9;

    private CoverStyle() {}

    static int dp(Context context, int size) {
        return Math.round(size * context.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable shape(Context context, int color, int radius, int border) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(context, radius));
        if (border != 0) background.setStroke(dp(context, 1), border);
        return background;
    }

    static TextView text(Context context, String label, int size, int color) {
        TextView text = new TextView(context);
        text.setText(label);
        text.setTextSize(size);
        text.setTextColor(color);
        return text;
    }

    static Button button(Context context, String label, boolean primary) {
        Button button = new Button(context, null, android.R.attr.borderlessButtonStyle);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextSize(15);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setLetterSpacing(0);
        button.setMinHeight(dp(context, 48));
        button.setMinimumHeight(dp(context, 48));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(context, 14), dp(context, 8), dp(context, 14), dp(context, 8));
        int[] disabled = {-android.R.attr.state_enabled};
        int[] enabled = {android.R.attr.state_enabled};
        button.setTextColor(new ColorStateList(new int[][]{disabled, enabled},
                new int[]{0xffadadad, primary ? 0xff111111 : TEXT}));
        StateListDrawable fills = new StateListDrawable();
        fills.addState(disabled, shape(context, 0xff333333, 24, 0));
        fills.addState(new int[0], shape(context, primary ? ACCENT : CARD, 24, primary ? 0 : BORDER));
        button.setBackground(new RippleDrawable(
                ColorStateList.valueOf(primary ? 0x42000000 : 0x32ffffff), fills, null));
        return button;
    }
}
