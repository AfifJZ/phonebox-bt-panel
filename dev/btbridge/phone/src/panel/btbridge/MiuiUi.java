package panel.btbridge;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.function.IntConsumer;

/**
 * The MIUI 12 Settings look (dark), shared by Panel settings and the landscape Settings: colours sampled from MIUI's own
 * screens on this phone, upper-case grey section headers, rows with a round coloured icon, a title, a grey summary and
 * a chevron, switch or slider, MIUI blue (#0D84FF) for switches and sliders.
 */
final class MiuiUi {
    static final int BG = 0xFF000000, TEXT = 0xFFE6E6E6, MUTED = 0xFF8C8C8C, CHEVRON = 0xFF5C5C5C, BLUE = 0xFF0D84FF,
            PRESSED = 0xFF161616, SELECTED = 0xFF1C1C1C, TRACK_OFF = 0xFF3A3A3A, DIVIDER = 0xFF1A1A1A;

    private MiuiUi() { }

    static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static TextView text(Context c, String s, int sp, int color, boolean medium) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (medium) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(0, dp(c, 2), 0, dp(c, 2));
        return t;
    }

    static TextView summary(Context c, String s) { return text(c, s, 13, MUTED, false); }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static void header(Context c, LinearLayout col, String title) {
        TextView h = text(c, title.toUpperCase(), 13, MUTED, false);
        h.setLetterSpacing(0.04f);
        h.setPadding(0, dp(c, 18), 0, dp(c, 6));
        col.addView(h);
    }

    static TextView icon(Context c, int color, String glyph) {
        TextView i = text(c, glyph, 16, 0xFFFFFFFF, true);
        i.setGravity(Gravity.CENTER);
        i.setPadding(0, 0, 0, 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(color);
        i.setBackground(bg);
        return i;
    }

    /** A row: round coloured icon (or none when color is 0), title and summary, and whatever goes on the right. */
    static LinearLayout row(Context c, int color, String glyph, String title, TextView summary, View end) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(c, 60));
        r.setPadding(dp(c, 4), dp(c, 8), dp(c, 4), dp(c, 8));
        if (color != 0) r.addView(icon(c, color, glyph), new LinearLayout.LayoutParams(dp(c, 34), dp(c, 34)));
        LinearLayout words = column(c);
        words.setPadding(color != 0 ? dp(c, 18) : 0, 0, dp(c, 12), 0);
        words.addView(text(c, title, 17, TEXT, false));
        if (summary != null) words.addView(summary);
        r.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (end != null) r.addView(end);
        return r;
    }

    static void pressable(Context c, View v) {
        GradientDrawable pressed = new GradientDrawable();
        pressed.setColor(PRESSED);
        pressed.setCornerRadius(dp(c, 12));
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        v.setBackground(states);
        v.setClickable(true);
    }

    static TextView chevron(Context c) { return text(c, "›", 26, CHEVRON, false); }

    /** A row that opens something: chevron on the right, MIUI's pressed shade while touched. */
    static LinearLayout linkRow(Context c, int color, String glyph, String title, String summary, View.OnClickListener click) {
        LinearLayout r = row(c, color, glyph, title, summary == null ? null : summary(c, summary), chevron(c));
        pressable(c, r);
        r.setOnClickListener(click);
        return r;
    }

    static Switch miuiSwitch(Context c, boolean on, CompoundButton.OnCheckedChangeListener change) {
        Switch s = new Switch(c);
        s.setChecked(on);
        s.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{0xFFFFFFFF, 0xFFBDBDBD}));
        s.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{BLUE, TRACK_OFF}));
        s.setOnCheckedChangeListener(change);
        return s;
    }

    static LinearLayout switchRow(Context c, int color, String glyph, String title, TextView summary, boolean on,
                                  CompoundButton.OnCheckedChangeListener change) {
        Switch s = miuiSwitch(c, on, change);
        LinearLayout r = row(c, color, glyph, title, summary, s);
        r.setOnClickListener(v -> s.toggle());
        return r;
    }

    /** An icon row with a slider under its title, in MIUI blue; reports only the user's own moves. */
    static LinearLayout slider(Context c, int color, String glyph, String title, int max, int value, IntConsumer change) {
        SeekBar bar = new SeekBar(c);
        bar.setMax(max);
        bar.setProgress(value);
        bar.setProgressTintList(ColorStateList.valueOf(BLUE));
        bar.setThumbTintList(ColorStateList.valueOf(0xFFFFFFFF));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(TRACK_OFF));
        bar.setPadding(0, dp(c, 8), 0, dp(c, 4));
        bar.setOnSeekBarChangeListener(new MainActivity.OnUserSeek(change));
        LinearLayout r = row(c, color, glyph, title, null, null);
        LinearLayout words = (LinearLayout) r.getChildAt(color != 0 ? 1 : 0);
        words.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return r;
    }

    /** A pill button in MIUI blue (filled) or outlined. */
    static TextView button(Context c, String label, boolean filled, View.OnClickListener click) {
        TextView b = text(c, label, 15, filled ? 0xFFFFFFFF : BLUE, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 20), dp(c, 10), dp(c, 20), dp(c, 10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(c, 22));
        if (filled) bg.setColor(BLUE); else bg.setStroke(dp(c, 1), BLUE);
        b.setBackground(bg);
        b.setOnClickListener(click);
        return b;
    }
}
