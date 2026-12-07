package panel.btbridge;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * A card for an AI coding agent's notification (Claude Code, Codex), sent from the PC over the bridge (NOTE frames,
 * see PROTOCOL.md): the whole message in the agent's colour with its logo, over a dimmed panel. A tap beside the card
 * or Done closes it, and it closes by itself after a while (30 s, 90 s when the agent needs you). Several notes queue
 * up ("1 of 3"). A note {"clear": "<session id>"} drops that session's notes: the user went on in that session on the
 * PC. While PhoneBox shows a permission card (CARD frame = 1) the note steps aside so the card can be answered, and
 * comes back after. Drawn as an overlay, like the idle clock, which it keeps away while shown.
 */
final class NoteCard {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final int BG = 0xFF0E1317, TEXT = 0xFFF1F5F7, MUTED = 0xFF9FB0B6, SCRIM = 0x99000000;
    static final int CLAUDE = 0xFFD97757, CODEX = 0xFFFFFFFF, OTHER = 0xFF2DD4BF;
    private static final int MAX_QUEUE = 20, MAX_SP = 22, MIN_SP = 14;
    private static final long CLOSE_AFTER_MS = 30_000, CLOSE_NEEDS_AFTER_MS = 90_000;

    private static final List<JSONObject> queue = new ArrayList<>();
    private static View view;
    private static boolean cardWaiting;
    private static Runnable autoClose;

    private NoteCard() { }

    static boolean showing() { return view != null; }

    /** The agent's colour: Claude Code orange, Codex white, OpenCode violet, WorkBuddy green, Windows blue, others teal. */
    static int accentFor(String source) {
        String s = source == null ? "" : source.toLowerCase();
        return s.contains("codex") ? CODEX : s.contains("claude") ? CLAUDE : s.contains("opencode") ? 0xFFA78BFA
                : s.contains("workbuddy") ? 0xFF34D399 : s.contains("windows") ? 0xFF60A5FA : OTHER;
    }

    /** A NOTE frame's JSON (any thread). */
    static void onNote(Context ctx, String json) {
        Context c = ctx.getApplicationContext();
        MAIN.post(() -> {
            JSONObject n;
            try { n = new JSONObject(json); } catch (Exception e) { Log.w(BridgeService.TAG, "note: bad JSON"); return; }
            String clear = n.optString("clear", "");
            if (!clear.isEmpty()) {
                boolean shownGone = !queue.isEmpty() && clear.equals(queue.get(0).optString("sessionId"));
                for (int i = queue.size() - 1; i >= 0; i--) if (clear.equals(queue.get(i).optString("sessionId"))) queue.remove(i);
                if (shownGone || queue.isEmpty()) refresh(c);
                return;
            }
            // a newer note of the same session replaces the older one: only the latest turn matters
            String sid = n.optString("sessionId", "");
            if (!sid.isEmpty()) for (int i = queue.size() - 1; i >= 0; i--) if (sid.equals(queue.get(i).optString("sessionId"))) queue.remove(i);
            queue.add(0, n);
            while (queue.size() > MAX_QUEUE) queue.remove(queue.size() - 1);
            buzz(c, "needs".equals(n.optString("kind")));
            refresh(c);
        });
    }

    /** CARD frame: a PhoneBox permission card is (not) waiting (any thread). */
    static void onCardWaiting(Context ctx, boolean waiting) {
        Context c = ctx.getApplicationContext();
        MAIN.post(() -> { cardWaiting = waiting; refresh(c); });
    }

    /** The shown note goes; the next one, if any, takes its place. */
    private static void next(Context c) {
        if (!queue.isEmpty()) queue.remove(0);
        refresh(c);
    }

    private static void refresh(Context c) {
        hide();
        if (cardWaiting || queue.isEmpty()) return;
        JSONObject n = queue.get(0);
        if (!show(c, n, queue.size())) return;
        autoClose = () -> { autoClose = null; next(c); };
        MAIN.postDelayed(autoClose, "needs".equals(n.optString("kind")) ? CLOSE_NEEDS_AFTER_MS : CLOSE_AFTER_MS);
    }

    private static void hide() {
        if (autoClose != null) { MAIN.removeCallbacks(autoClose); autoClose = null; }
        if (view == null) return;
        try { ((WindowManager) view.getContext().getSystemService(Context.WINDOW_SERVICE)).removeView(view); } catch (Exception ignored) { }
        view = null;
    }

    private static boolean show(Context c, JSONObject n, int count) {
        if (!Settings.canDrawOverlays(c)) return false;
        String source = n.optString("source", "claude");
        int accent = accentFor(source);
        boolean needs = "needs".equals(n.optString("kind"));
        boolean windows = "windows".equals(source); // a Windows notification from the laptop (PC bridge), not an agent
        String agent = windows ? n.optString("app", "Laptop") : "codex".equals(source) ? "Codex" : "claude".equals(source) ? "Claude Code" : source;
        int screenW = c.getResources().getDisplayMetrics().widthPixels, screenH = c.getResources().getDisplayMetrics().heightPixels;

        // the dimmed panel around the card: a tap there closes the note
        FrameLayout scrim = new FrameLayout(c);
        scrim.setBackgroundColor(SCRIM);
        scrim.setForceDarkAllowed(false); // keep the agent colours as they are under a system dark mode
        scrim.setOnClickListener(v -> next(c));

        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true); // taps on the card itself do nothing
        GradientDrawable frame = new GradientDrawable();
        frame.setColor(BG);
        frame.setStroke(dp(c, 2), accent);
        frame.setCornerRadius(dp(c, 22));
        card.setBackground(frame);
        card.setPadding(dp(c, 20), dp(c, 14), dp(c, 20), dp(c, 14));

        // header: logo, agent and what happened, session, time and queue, buttons
        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LogoView logo = new LogoView(c, source, accent);
        logo.setIcon(n.optString("icon", ""));
        head.addView(logo, new LinearLayout.LayoutParams(dp(c, 44), dp(c, 44)));
        LinearLayout names = new LinearLayout(c);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setPadding(dp(c, 12), 0, dp(c, 10), 0);
        LinearLayout line1 = new LinearLayout(c);
        line1.setOrientation(LinearLayout.HORIZONTAL);
        line1.setGravity(Gravity.CENTER_VERTICAL);
        line1.addView(text(c, agent, 19, accent, Typeface.create("sans-serif-medium", Typeface.BOLD)));
        TextView chip = text(c, needs ? "Needs you" : windows ? "Laptop" : "Finished", 12, needs ? BG : accent, Typeface.create("sans-serif-medium", Typeface.BOLD));
        GradientDrawable chipBg = new GradientDrawable();
        chipBg.setCornerRadius(dp(c, 12));
        if (needs) chipBg.setColor(accent); else chipBg.setStroke(dp(c, 1), accent);
        chip.setBackground(chipBg);
        chip.setPadding(dp(c, 9), dp(c, 2), dp(c, 9), dp(c, 2));
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        chipLp.leftMargin = dp(c, 10);
        line1.addView(chip, chipLp);
        names.addView(line1);
        // second line: session · time · place in the queue
        long at = n.optLong("at", System.currentTimeMillis());
        String when = DateFormat.format(DateFormat.is24HourFormat(c) ? "HH:mm" : "h:mm a", new Date(at)).toString();
        String session = n.optString("session", "");
        String line2 = (session.isEmpty() ? "" : session + "  ·  ") + when + (count > 1 ? "  ·  1 of " + count : "");
        TextView s = text(c, line2, 14, MUTED, Typeface.DEFAULT);
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        names.addView(s);
        head.addView(names, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (count > 1) {
            TextView all = button(c, "Clear all", accent, false);
            all.setOnClickListener(v -> { queue.clear(); refresh(c); });
            head.addView(all);
        }
        TextView done = button(c, count > 1 ? "Next" : "Done", accent, true);
        done.setOnClickListener(v -> next(c));
        LinearLayout.LayoutParams doneLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        doneLp.leftMargin = dp(c, 10);
        head.addView(done, doneLp);
        card.addView(head);

        View rule = new View(c);
        rule.setBackgroundColor(accent);
        rule.setAlpha(0.45f);
        LinearLayout.LayoutParams ruleLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(c, 1));
        ruleLp.topMargin = dp(c, 10);
        ruleLp.bottomMargin = dp(c, 10);
        card.addView(rule, ruleLp);

        // the whole message, as big as fits (MAX_SP down to MIN_SP); a very long one scrolls at the smallest size
        TextView body = text(c, n.optString("text", ""), MAX_SP, TEXT, Typeface.DEFAULT);
        body.setLineSpacing(0, 1.18f);
        int maxBody = Math.max(dp(c, 80), Math.round(screenH * 0.84f) - dp(c, 110));
        CappedScroll scroll = new CappedScroll(c, maxBody);
        scroll.addView(body, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        card.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        int cardW = Math.round(screenW * 0.78f);
        fit(body, cardW - dp(c, 40), maxBody);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(cardW, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        scrim.addView(card, cardLp);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.TRANSLUCENT);
        lp.setTitle("NoteCard");
        try {
            IdleClock.hide();
            ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).addView(scrim, lp);
            view = scrim;
            return true;
        } catch (Exception e) { Log.w(BridgeService.TAG, "note card: " + e.getMessage()); view = null; return false; }
    }

    /** The largest text size, from MAX_SP down to MIN_SP, at which the whole message fits in maxHeight pixels. */
    private static void fit(TextView body, int width, int maxHeight) {
        int widthSpec = View.MeasureSpec.makeMeasureSpec(Math.max(1, width), View.MeasureSpec.EXACTLY);
        int heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        for (int sp = MAX_SP; sp >= MIN_SP; sp--) {
            body.setTextSize(sp);
            body.measure(widthSpec, heightSpec);
            if (body.getMeasuredHeight() <= maxHeight) return;
        }
    }

    private static void buzz(Context c, boolean strong) {
        try {
            Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            long[] p = strong ? new long[]{0, 90, 90, 90, 90, 160} : new long[]{0, 70, 110, 70};
            v.vibrate(VibrationEffect.createWaveform(p, -1));
        } catch (Exception ignored) { }
    }

    static TextView text(Context c, String s, int sp, int color, Typeface face) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(face);
        return t;
    }

    static TextView button(Context c, String label, int accent, boolean filled) {
        TextView b = text(c, label, 15, filled ? BG : accent, Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setGravity(Gravity.CENTER);
        b.setMinWidth(dp(c, 96));
        b.setMinHeight(dp(c, 42));
        b.setPadding(dp(c, 16), dp(c, 6), dp(c, 16), dp(c, 6));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(c, 14));
        if (filled) bg.setColor(accent); else bg.setStroke(dp(c, 1), accent);
        b.setBackground(bg);
        return b;
    }

    static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    /** A ScrollView no taller than its content or the given height, whichever is less. */
    static final class CappedScroll extends ScrollView {
        private final int max;

        CappedScroll(Context c, int max) {
            super(c);
            this.max = max;
            setVerticalScrollBarEnabled(true);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST));
        }
    }

    /**
     * The agent's mark: for Claude Code a small pixel robot in its orange, for Codex a white six-loop knot; anything
     * else a dot in its colour.
     */
    static final class LogoView extends View {
        // the robot on a 12 x 8 grid: X body, E eye, space empty (a tall body, two slit eyes, short arms, four legs)
        private static final String[] ROBOT = {
                " XXXXXXXXXX ",
                " XXXXXXXXXX ",
                " XXEXXXXEXX ",
                "XXXEXXXXEXXX",
                " XXXXXXXXXX ",
                " XXXXXXXXXX ",
                " X X    X X ",
                " X X    X X ",
        };
        private final String source;
        private final int color;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private android.graphics.Bitmap icon; // a Windows app's own icon (PNG data URL from the PC), drawn instead

        void setIcon(String dataUrl) {
            int comma = dataUrl.indexOf(',');
            if (!dataUrl.startsWith("data:image/") || comma < 0) return;
            try {
                byte[] b = android.util.Base64.decode(dataUrl.substring(comma + 1), android.util.Base64.DEFAULT);
                icon = android.graphics.BitmapFactory.decodeByteArray(b, 0, b.length);
            } catch (Exception ignored) { icon = null; }
        }

        LogoView(Context c, String source, int color) {
            super(c);
            this.source = source;
            this.color = color;
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            if (icon != null) {
                float s = Math.min(w, h);
                paint.setFilterBitmap(true);
                canvas.drawBitmap(icon, null, new RectF((w - s) / 2, (h - s) / 2, (w + s) / 2, (h + s) / 2), paint);
            } else if ("windows".equals(source)) {
                // no icon: Windows' four panes
                float s = Math.min(w, h) * 0.8f, g = s * 0.06f, x0 = (w - s) / 2, y0 = (h - s) / 2, q = (s - g) / 2;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(color);
                canvas.drawRect(x0, y0, x0 + q, y0 + q, paint);
                canvas.drawRect(x0 + q + g, y0, x0 + s, y0 + q, paint);
                canvas.drawRect(x0, y0 + q + g, x0 + q, y0 + s, paint);
                canvas.drawRect(x0 + q + g, y0 + q + g, x0 + s, y0 + s, paint);
            } else if ("claude".equals(source)) {
                int cols = ROBOT[0].length(), rows = ROBOT.length;
                float cell = Math.min(w / cols, h / rows);
                float x0 = (w - cell * cols) / 2, y0 = (h - cell * rows) / 2;
                paint.setStyle(Paint.Style.FILL);
                for (int r = 0; r < rows; r++) {
                    for (int col = 0; col < cols; col++) {
                        char ch = ROBOT[r].charAt(col);
                        if (ch == ' ') continue;
                        paint.setColor(ch == 'E' ? 0xFF1A1A1A : color);
                        canvas.drawRect(x0 + col * cell, y0 + r * cell, x0 + (col + 1) * cell + 0.5f, y0 + (r + 1) * cell + 0.5f, paint);
                    }
                }
            } else if ("codex".equals(source)) {
                float s = Math.min(w, h), cx = w / 2, cy = h / 2;
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(s * 0.075f);
                paint.setColor(color);
                RectF loop = new RectF(cx - s * 0.13f, cy - s * 0.44f, cx + s * 0.13f, cy + s * 0.06f);
                for (int i = 0; i < 6; i++) {
                    canvas.save();
                    canvas.rotate(60 * i, cx, cy);
                    canvas.translate(s * 0.07f, 0);
                    canvas.drawRoundRect(loop, s * 0.13f, s * 0.13f, paint);
                    canvas.restore();
                }
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(color);
                canvas.drawCircle(w / 2, h / 2, Math.min(w, h) * 0.35f, paint);
            }
        }
    }
}
