package panel.btbridge;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/**
 * PhoneBox's permission and question cards (an AI coding agent asking to run a tool, or asking a question), drawn
 * in the agent's colour with its logo and the buttons on the right, over PhoneBox's own card. The PC bridge sends
 * the agent's pending list (APPROVALS frames, GET /api/approvals); a tap goes back as a DECIDE frame, which the
 * bridge posts to the agent on its local port, where the agent checks it as it checks PhoneBox's own answers. What
 * this card cannot do (typing an answer) is left to PhoneBox's card: "PhoneBox card" steps aside for that request.
 * A high-risk request takes two taps on Allow, as on PhoneBox's card.
 * PhoneBox's own card must never show over or around this one: a dim cover goes up the moment the PC bridge says a
 * card is coming (CARD_SOON, before PhoneBox has fetched and drawn its own), and an answered card stays a moment
 * longer than PhoneBox's, which leaves only after its own fetch.
 */
final class ApprovalCard {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final int BG = 0xFF0E1317, TEXT = 0xFFF1F5F7, MUTED = 0xFF9FB0B6, SCRIM = 0xF0040508,
            DENY = 0xFFFCA5A5, RISK = 0xFFEF4444, CODE_BG = 0xFF070A0D;

    private static JSONArray items = new JSONArray();
    private static long offset; // agent clock minus phone clock
    private static final Set<String> deferred = new HashSet<>(); // requests left to PhoneBox's own card
    private static View view;
    private static String shownId;
    private static TextView countdown, allow;
    private static final View[] buttons = new View[16];
    private static int buttonCount;
    private static boolean confirming, sending;
    private static long sentAt;
    private static Runnable ticker;
    /** The dim cover put up when a card is on its way (CARD_SOON), until the card itself is drawn. */
    private static View shield;
    private static final long SHIELD_MAX_MS = 3000, LINGER_MS = 700;
    private static final Runnable dropShield = ApprovalCard::removeShield;
    /** A hide waiting for PhoneBox's own card under this one to go first. */
    private static Runnable lingering;

    private ApprovalCard() { }

    static boolean showing() { return view != null; }

    /** An APPROVALS frame's JSON (any thread): {"agent":bool,"items":[...],"now":ms}. */
    static void onApprovals(Context ctx, String json) {
        Context c = ctx.getApplicationContext();
        MAIN.post(() -> {
            JSONObject o;
            try { o = new JSONObject(json); } catch (Exception e) { Log.w(BridgeService.TAG, "approvals: bad JSON"); return; }
            IdleClock.onAgentState(c, o.optBoolean("agent", true));
            JSONArray list = o.optJSONArray("items");
            items = list == null ? new JSONArray() : list;
            long now = o.optLong("now", 0);
            if (now > 0) offset = now - System.currentTimeMillis();
            Set<String> ids = new HashSet<>();
            for (int i = 0; i < items.length(); i++) { JSONObject a = items.optJSONObject(i); if (a != null) ids.add(a.optString("id")); }
            deferred.retainAll(ids);
            NoteCard.onCardWaiting(c, items.length() > 0);
            refresh(c);
        });
    }

    /** The link to the PC went down (any thread): what it sent is no longer known to be true. */
    static void onLinkDown() { MAIN.post(() -> { items = new JSONArray(); hide(); removeShield(); }); }

    /**
     * A CARD_SOON frame (any thread): the agent has just queued a request for the phone. PhoneBox draws its own card
     * (green Allow) once it has fetched the list over Bluetooth; this cover (the card's own dim backdrop, which takes
     * the taps) is up before that, so PhoneBox's card is never seen, and this app's card replaces it when the list
     * (APPROVALS) is here. It goes by itself after 3 s if no card comes.
     */
    static void onCardSoon(Context ctx) {
        Context c = ctx.getApplicationContext();
        MAIN.post(() -> {
            if (view != null || shield != null || !Settings.canDrawOverlays(c)) return;
            View s = new View(c);
            s.setBackgroundColor(SCRIM);
            s.setForceDarkAllowed(false);
            s.setClickable(true); // nothing under it can be tapped meanwhile
            try {
                ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).addView(s, overlay("ApprovalShield"));
                shield = s;
                MAIN.postDelayed(dropShield, SHIELD_MAX_MS);
            } catch (Exception e) { Log.w(BridgeService.TAG, "approval cover: " + e.getMessage()); }
        });
    }

    private static void removeShield() {
        MAIN.removeCallbacks(dropShield);
        if (shield == null) return;
        try { ((WindowManager) shield.getContext().getSystemService(Context.WINDOW_SERVICE)).removeView(shield); } catch (Exception ignored) { }
        shield = null;
    }

    /** A full-screen overlay window like the card's: over everything, not taking the keyboard focus, screen kept on. */
    private static WindowManager.LayoutParams overlay(String title) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.TRANSLUCENT);
        lp.setTitle(title);
        return lp;
    }

    private static JSONObject first() {
        for (int i = 0; i < items.length(); i++) {
            JSONObject a = items.optJSONObject(i);
            if (a != null && !deferred.contains(a.optString("id"))) return a;
        }
        return null;
    }

    private static void refresh(Context c) {
        JSONObject a = first();
        if (a == null) {
            // answered (here or at the PC) or expired: PhoneBox's card under this one goes only after its own fetch over
            // Bluetooth, so this one stays a moment longer, or that green card would show for a moment
            if (view != null && shownId != null && !deferred.contains(shownId)) {
                if (lingering == null) { lingering = () -> { lingering = null; hide(); }; MAIN.postDelayed(lingering, LINGER_MS); }
                return;
            }
            hide();
            return;
        }
        String id = a.optString("id");
        if (view != null && id.equals(shownId)) {
            // the same request again: an answer that the agent did not take (expired, refused) frees the buttons
            if (sending && System.currentTimeMillis() - sentAt > 6000) setSending(false);
            return;
        }
        hide();
        show(c, a, items.length());
    }

    private static void hide() {
        if (lingering != null) { MAIN.removeCallbacks(lingering); lingering = null; }
        if (ticker != null) { MAIN.removeCallbacks(ticker); ticker = null; }
        if (view != null) {
            try { ((WindowManager) view.getContext().getSystemService(Context.WINDOW_SERVICE)).removeView(view); } catch (Exception ignored) { }
        }
        view = null; shownId = null; countdown = null; allow = null; buttonCount = 0; confirming = false; sending = false;
    }

    private static void show(Context c, JSONObject a, int count) {
        if (!Settings.canDrawOverlays(c)) return;
        String source = a.optString("source", "AI agent");
        String low = source.toLowerCase();
        String kind = low.contains("claude") ? "claude" : low.contains("codex") ? "codex" : low;
        int accent = NoteCard.accentFor(source);
        boolean question = "question".equals(a.optString("kind"));
        boolean reply = question && a.optBoolean("reply");
        JSONArray options = question ? a.optJSONArray("options") : null;
        boolean custom = question && a.optBoolean("custom");
        boolean risk = !question && a.optBoolean("highRisk");
        int screenW = c.getResources().getDisplayMetrics().widthPixels, screenH = c.getResources().getDisplayMetrics().heightPixels;

        FrameLayout scrim = new FrameLayout(c);
        scrim.setBackgroundColor(SCRIM);
        scrim.setForceDarkAllowed(false); // keep the agent colours as they are under a system dark mode
        scrim.setClickable(true); // a request is answered or left to time out, never closed by a stray tap

        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true);
        GradientDrawable frame = new GradientDrawable();
        frame.setColor(BG);
        frame.setStroke(NoteCard.dp(c, 2), accent);
        frame.setCornerRadius(NoteCard.dp(c, 22));
        card.setBackground(frame);
        card.setPadding(NoteCard.dp(c, 20), NoteCard.dp(c, 12), NoteCard.dp(c, 20), NoteCard.dp(c, 12));

        // header: logo, agent and kind, project · folder · queue, time left
        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(new NoteCard.LogoView(c, kind, accent), new LinearLayout.LayoutParams(NoteCard.dp(c, 40), NoteCard.dp(c, 40)));
        LinearLayout names = new LinearLayout(c);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setPadding(NoteCard.dp(c, 12), 0, NoteCard.dp(c, 10), 0);
        LinearLayout line1 = new LinearLayout(c);
        line1.setOrientation(LinearLayout.HORIZONTAL);
        line1.setGravity(Gravity.CENTER_VERTICAL);
        line1.addView(NoteCard.text(c, source, 18, accent, Typeface.create("sans-serif-medium", Typeface.BOLD)));
        TextView chip = NoteCard.text(c, reply ? "Reply" : question ? "Question" : "Permission", 12, BG, Typeface.create("sans-serif-medium", Typeface.BOLD));
        GradientDrawable chipBg = new GradientDrawable();
        chipBg.setCornerRadius(NoteCard.dp(c, 12));
        chipBg.setColor(accent);
        chip.setBackground(chipBg);
        chip.setPadding(NoteCard.dp(c, 9), NoteCard.dp(c, 2), NoteCard.dp(c, 9), NoteCard.dp(c, 2));
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        chipLp.leftMargin = NoteCard.dp(c, 10);
        line1.addView(chip, chipLp);
        names.addView(line1);
        String project = a.optString("project", a.optString("session", ""));
        String cwd = a.optString("cwd", "");
        StringBuilder where = new StringBuilder(project);
        if (!cwd.isEmpty() && !cwd.equals(project)) where.append(where.length() > 0 ? "  ·  " : "").append(cwd);
        if (count > 1) where.append("  ·  1 of ").append(count);
        TextView whereView = NoteCard.text(c, where.toString(), 13, MUTED, Typeface.DEFAULT);
        whereView.setSingleLine(true);
        whereView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        names.addView(whereView);
        head.addView(names, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        countdown = NoteCard.text(c, "", 14, MUTED, Typeface.DEFAULT);
        countdown.setGravity(Gravity.END);
        head.addView(countdown);
        card.addView(head);

        View rule = new View(c);
        rule.setBackgroundColor(accent);
        rule.setAlpha(0.45f);
        LinearLayout.LayoutParams ruleLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, NoteCard.dp(c, 1));
        ruleLp.topMargin = NoteCard.dp(c, 8);
        ruleLp.bottomMargin = NoteCard.dp(c, 8);
        card.addView(rule, ruleLp);

        // what it wants: title, description, the risk, the detail (the command, the file, the question)
        LinearLayout body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        body.addView(NoteCard.text(c, a.optString("tool", ""), 21, TEXT, Typeface.create("sans-serif-medium", Typeface.BOLD)));
        String desc = a.optString("description", "");
        if (!desc.isEmpty() && !"null".equals(desc)) body.addView(NoteCard.text(c, desc, 15, MUTED, Typeface.DEFAULT));
        if (risk) {
            TextView r = NoteCard.text(c, "High-risk: tap Allow twice", 13, RISK, Typeface.create("sans-serif-medium", Typeface.BOLD));
            GradientDrawable rb = new GradientDrawable();
            rb.setCornerRadius(NoteCard.dp(c, 10));
            rb.setStroke(NoteCard.dp(c, 1), RISK);
            r.setBackground(rb);
            r.setPadding(NoteCard.dp(c, 10), NoteCard.dp(c, 3), NoteCard.dp(c, 10), NoteCard.dp(c, 3));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = NoteCard.dp(c, 6);
            body.addView(r, rlp);
        }
        String detail = a.optString("detail", "");
        if (!detail.isEmpty()) {
            TextView d = NoteCard.text(c, detail, question ? 16 : 14, TEXT, question ? Typeface.DEFAULT : Typeface.MONOSPACE);
            d.setLineSpacing(0, 1.12f);
            d.setPadding(NoteCard.dp(c, 12), NoteCard.dp(c, 8), NoteCard.dp(c, 12), NoteCard.dp(c, 8));
            GradientDrawable db = new GradientDrawable();
            db.setCornerRadius(NoteCard.dp(c, 12));
            db.setColor(CODE_BG);
            d.setBackground(db);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = NoteCard.dp(c, 8);
            body.addView(d, dlp);
        }
        buttonCount = 0;
        if (options != null && options.length() > 0) {
            for (int i = 0; i < options.length(); i++) {
                JSONObject opt = options.optJSONObject(i);
                if (opt == null) continue;
                String value = opt.optString("value"), label = opt.optString("label", value), odesc = opt.optString("description", "");
                LinearLayout b = new LinearLayout(c);
                b.setOrientation(LinearLayout.VERTICAL);
                b.setPadding(NoteCard.dp(c, 14), NoteCard.dp(c, 8), NoteCard.dp(c, 14), NoteCard.dp(c, 8));
                GradientDrawable ob = new GradientDrawable();
                ob.setCornerRadius(NoteCard.dp(c, 12));
                ob.setStroke(NoteCard.dp(c, 1), accent);
                b.setBackground(ob);
                b.addView(NoteCard.text(c, label, 16, accent, Typeface.create("sans-serif-medium", Typeface.BOLD)));
                if (!odesc.isEmpty() && !"null".equals(odesc)) b.addView(NoteCard.text(c, odesc, 13, MUTED, Typeface.DEFAULT));
                b.setOnClickListener(v -> decide("answer", value));
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                blp.topMargin = NoteCard.dp(c, 8);
                body.addView(b, blp);
                remember(b);
            }
        }
        NoteCard.CappedScroll scroll = new NoteCard.CappedScroll(c, Math.max(NoteCard.dp(c, 80), Math.round(screenH * 0.9f) - NoteCard.dp(c, 140)));
        scroll.addView(body, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        card.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // buttons, on the right; PhoneBox's own card is one tap away for anything this card does not do
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, NoteCard.dp(c, 10), 0, 0);
        TextView phonebox = NoteCard.button(c, custom || reply ? "Type an answer" : "PhoneBox card", MUTED, false);
        String id = a.optString("id");
        phonebox.setOnClickListener(v -> { deferred.add(id); hide(); refresh(c); });
        bar.addView(phonebox);
        View gap = new View(c);
        bar.addView(gap, new LinearLayout.LayoutParams(0, 1, 1));
        if (!question) {
            TextView deny = NoteCard.button(c, "Deny", DENY, false);
            deny.setOnClickListener(v -> decide("deny", null));
            bar.addView(deny);
            remember(deny);
            if (a.optBoolean("always")) {
                TextView always = NoteCard.button(c, "Allow always", accent, false);
                long notBefore = a.optLong("alwaysNotBefore", 0);
                always.setOnClickListener(v -> { if (agentNow() >= notBefore) decide("always", null); });
                bar.addView(always, leftGap(c));
                remember(always);
            }
            allow = NoteCard.button(c, "Allow", accent, true);
            allow.setOnClickListener(v -> {
                if (risk && !confirming) {
                    confirming = true;
                    allow.setText("Tap again");
                    MAIN.postDelayed(() -> { if (allow != null && confirming && !sending) { confirming = false; allow.setText("Allow"); } }, 4000);
                    return;
                }
                decide("allow", null);
            });
            bar.addView(allow, leftGap(c));
            remember(allow);
        } else if ((options == null || options.length() == 0) && !custom) {
            TextView ok = NoteCard.button(c, reply ? "Done" : "Got it", accent, true);
            ok.setOnClickListener(v -> decide("skip", null));
            bar.addView(ok, leftGap(c));
            remember(ok);
        }
        card.addView(bar);

        scrim.addView(card, new FrameLayout.LayoutParams(Math.round(screenW * 0.86f), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        try {
            IdleClock.hide();
            ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).addView(scrim, overlay("ApprovalCard"));
            view = scrim;
            removeShield(); // the card is up: its cover can go
            shownId = id;
            long expires = a.optLong("expiresAt", 0);
            ticker = () -> {
                if (countdown == null) return;
                long left = Math.max(0, (expires - agentNow()) / 1000);
                countdown.setText(left > 0 ? "asked on the PC in " + left / 60 + ":" + String.format("%02d", left % 60) : "");
                MAIN.postDelayed(ticker, 1000);
            };
            ticker.run();
        } catch (Exception e) { Log.w(BridgeService.TAG, "approval card: " + e.getMessage()); view = null; }
    }

    private static long agentNow() { return System.currentTimeMillis() + offset; }

    private static LinearLayout.LayoutParams leftGap(Context c) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = NoteCard.dp(c, 10);
        return lp;
    }

    private static void remember(View b) { if (buttonCount < buttons.length) buttons[buttonCount++] = b; }

    private static void setSending(boolean on) {
        sending = on;
        for (int i = 0; i < buttonCount; i++) { buttons[i].setEnabled(!on); buttons[i].setAlpha(on ? 0.45f : 1f); }
        if (!on && allow != null) { confirming = false; allow.setText("Allow"); }
    }

    /** Sends the answer for the shown request to the PC bridge (DECIDE frame). */
    private static void decide(String decision, String value) {
        if (shownId == null || sending) return;
        try {
            JSONObject d = new JSONObject();
            d.put("id", shownId);
            d.put("decision", decision);
            if (value != null) d.put("value", value);
            byte[] p = d.toString().getBytes(StandardCharsets.UTF_8);
            if (!BridgeService.sendToPc(BridgeService.DECIDE, p)) { if (countdown != null) countdown.setText("PC not connected"); return; }
            sentAt = System.currentTimeMillis();
            setSending(true);
        } catch (Exception e) { Log.w(BridgeService.TAG, "decide: " + e.getMessage()); }
    }
}
