package com.classiceditor.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.util.ArrayList;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final int PICK_VIDEO = 10;
    private static final int PICK_AUDIO = 11;
    private static final int PICK_IMAGE = 12;

    // timeline layout (fractions of screen) - small mode
    private static final float PH = 0.413f;      // playhead x
    private static final float VX0 = 0.0762f;    // timeline left edge
    private static final float TOP = 0.790f;     // ruler top
    private static final float RULER_B = 0.846f; // ruler bottom
    private static final float V1_T = 0.858f, V1_B = 0.904f;
    private static final float A1_T = 0.908f;
    private static final float T1_T = 0.958f;

    private FrameLayout overlay;
    private FrameLayout box;
    private VideoView videoView;
    private ImageView imageLayer;
    private Uri audioUri;
    private int W, H;

    // clips: {srcStartMs, srcEndMs}
    private final ArrayList<int[]> clips = new ArrayList<int[]>();
    private int cur = 0;     // clip under playhead
    private int sel = -1;    // selected clip (yellow handles)
    private int durationMs = 0;
    private int tlTime = 0;  // playhead position on timeline (ms)
    private float ppm;       // pixels per millisecond

    private final ArrayList<Bitmap> frames = new ArrayList<Bitmap>();
    private final ArrayList<Integer> frameTimes = new ArrayList<Integer>();

    private TimelineView tv;
    private TextView timeText, endText, expandBtn;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateTimeline();
            handler.postDelayed(this, 80);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_editor);
        overlay = (FrameLayout) findViewById(R.id.overlay);
        overlay.post(new Runnable() {
            public void run() {
                W = overlay.getWidth();
                H = overlay.getHeight();
                build();
            }
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(ticker);
    }

    private void build() {
        ppm = 0.09f * W / 1000f;

        // ---- Video area ----
        box = new FrameLayout(this);
        place(box, 0.0756f, 0.0184f, 0.7021f, 0.7390f);

        videoView = new VideoView(this);
        box.addView(videoView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        videoView.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer mp) {
                durationMs = mp.getDuration();
                clips.clear();
                clips.add(new int[]{0, durationMs});
                cur = 0;
                sel = 0;
                tlTime = 0;
                tv.invalidate();
            }
        });

        imageLayer = new ImageView(this);
        imageLayer.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imageLayer.setVisibility(View.GONE);
        box.addView(imageLayer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        // ---- Timeline ----
        tv = new TimelineView(this);
        overlay.addView(tv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        // ---- Time boxes ----
        timeText = makeText(0xFFCE1E2B, 0xFFFFFFFF, 0.784f, 0.844f);
        place(timeText, 0.346f, 0.784f, 0.480f, 0.844f);
        timeText.setText(fmt(0));

        endText = makeText(0xFFFF551B, 0xFF222222, 0.790f, 0.842f);
        place(endText, 0.885f, 0.790f, 0.985f, 0.842f);
        endText.setText(fmt(0));

        // ---- Expand button (black strip, left) ----
        expandBtn = new TextView(this);
        expandBtn.setText("▲");
        expandBtn.setTextColor(0xFFFFFFFF);
        expandBtn.setGravity(Gravity.CENTER);
        expandBtn.setTextSize(TypedValue.COMPLEX_UNIT_PX, 0.06f * H);
        expandBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { toggleExpand(true); }
        });
        place(expandBtn, 0.012f, 0.83f, 0.066f, 0.985f);

        // ---- Left bar ----
        msg("Home", 0.012f, 0.006f, 0.066f, 0.123f);
        msg("Undo", 0.012f, 0.137f, 0.066f, 0.245f);
        msg("Redo", 0.012f, 0.278f, 0.066f, 0.403f);
        msg("Key frame", 0.012f, 0.429f, 0.066f, 0.616f);
        msg("Screenshot", 0.012f, 0.656f, 0.066f, 0.810f);

        // ---- Right panel ----
        btn(0.724f, 0.012f, 0.793f, 0.135f, new Runnable() {
            public void run() { showAddMenu(); }
        });
        btn(0.800f, 0.012f, 0.853f, 0.135f, new Runnable() {
            public void run() { showTrimMenu(); }
        });
        btn(0.859f, 0.012f, 0.918f, 0.135f, new Runnable() {
            public void run() { pickFile("audio/*", PICK_AUDIO); }
        });
        msg("Export", 0.925f, 0.012f, 0.984f, 0.135f);

        msg("Up 1", 0.726f, 0.154f, 0.849f, 0.251f);
        msg("Up 2", 0.852f, 0.154f, 0.979f, 0.251f);

        msg("Pencil", 0.724f, 0.295f, 0.850f, 0.407f);
        msg("FX", 0.855f, 0.295f, 0.980f, 0.407f);

        btn(0.727f, 0.447f, 0.852f, 0.576f, new Runnable() {
            public void run() { showLayerMenu(); }
        });
        msg("Mic", 0.858f, 0.447f, 0.980f, 0.576f);

        msg("Text", 0.726f, 0.613f, 0.851f, 0.759f);
        btn(0.856f, 0.613f, 0.981f, 0.759f, new Runnable() {
            public void run() { togglePlay(); }
        });

        handler.post(ticker);
    }

    // ================= expand / collapse =================
    private void toggleExpand(final boolean e) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (e == tv.expanded) return;
                tv.expanded = e;
                tv.scrollY = 0;

                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) box.getLayoutParams();
                if (e) {
                    lp.height = (int) ((0.42f - 0.0184f) * H);
                } else {
                    lp.height = (int) ((0.739f - 0.0184f) * H);
                }
                box.setLayoutParams(lp);

                if (e) {
                    tv.bringToFront();
                    expandBtn.setVisibility(View.GONE);
                } else {
                    overlay.removeView(tv);
                    overlay.addView(tv, 1, new FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT));
                    expandBtn.setVisibility(View.VISIBLE);
                }
                tv.invalidate();
            }
        });
    }

    // ================= Timeline view =================
    private class TimelineView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect src = new Rect();
        private final RectF dst = new RectF();
        private final ScaleGestureDetector sgd;
        private float downX, lastX, downY, lastY;
        private boolean moved;
        // 0 none, 1 scroll time, 2 trim left, 3 trim right, 4 undecided, 5 scroll tracks
        private int mode;

        boolean expanded = false;
        float scrollY = 0;
        float rowScale = 1f;

        TimelineView(Context c) {
            super(c);
            sgd = new ScaleGestureDetector(c,
                    new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        @Override
                        public boolean onScale(ScaleGestureDetector d) {
                            if (expanded && d.getCurrentSpanY() > d.getCurrentSpanX() * 1.3f) {
                                rowScale *= d.getScaleFactor();
                                if (rowScale < 0.6f) rowScale = 0.6f;
                                if (rowScale > 2.2f) rowScale = 2.2f;
                                clampScroll();
                            } else {
                                ppm *= d.getScaleFactor();
                                float mn = 0.01f * W / 1000f;
                                float mx = 0.5f * W / 1000f;
                                if (ppm < mn) ppm = mn;
                                if (ppm > mx) ppm = mx;
                            }
                            invalidate();
                            return true;
                        }
                    });
        }

        // ---- geometry ----
        private float panelTop() { return 0.42f * H; }
        private float toolbarB() { return 0.50f * H; }
        private float rulerTopPx() { return expanded ? toolbarB() : TOP * H; }
        private float rulerBotPx() { return expanded ? 0.56f * H : RULER_B * H; }
        private float tracksTopPx() { return expanded ? 0.56f * H : 0.854f * H; }
        private int rowCount() { return expanded ? 6 : 3; }
        private float rowHPx() {
            return expanded ? 0.12f * H * rowScale : (V1_B - V1_T) * H;
        }

        private float rowTopPx(int i) {
            if (!expanded) {
                float[] t = {V1_T, A1_T, T1_T};
                return t[i] * H;
            }
            return 0.56f * H + 0.01f * H + i * (rowHPx() + 0.01f * H) - scrollY;
        }

        private float rowBotPx(int i) { return rowTopPx(i) + rowHPx(); }

        private void clampScroll() {
            float mx = rowCount() * (rowHPx() + 0.01f * H) + 0.01f * H - (H - 0.56f * H);
            if (mx < 0) mx = 0;
            if (scrollY > mx) scrollY = mx;
            if (scrollY < 0) scrollY = 0;
        }

        @Override
        protected void onDraw(Canvas c) {
            if (W == 0 || H == 0) return;
            float phx = PH * W;
            float vx0 = VX0 * W;

            if (expanded) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF2A2A2A);
                c.drawRect(0, panelTop(), W, H, p);
                p.setColor(0xFF1C1C1C);
                c.drawRect(0, panelTop(), W, toolbarB(), p);
                p.setColor(0xFFFFFFFF);
                p.setTextSize(0.05f * H);
                c.drawText(videoView.isPlaying() ? "II" : "▶",
                        0.02f * W, toolbarB() - 0.018f * H, p);
                p.setTextSize(0.04f * H);
                c.drawText(fmt(tlTime) + " / " + fmt(totalMs()),
                        0.10f * W, toolbarB() - 0.02f * H, p);
                p.setTextSize(0.05f * H);
                c.drawText("▼", 0.94f * W, toolbarB() - 0.018f * H, p);
            }

            // ---- ruler ----
            float rl = expanded ? 0 : 0.0686f * W;
            float rr = expanded ? W : 0.989f * W;
            c.save();
            c.clipRect(rl, rulerTopPx(), rr, rulerBotPx());
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF4C5EA8);
            c.drawRect(rl, rulerTopPx(), rr, rulerBotPx(), p);
            long left = (long) (tlTime - phx / ppm);
            long right = (long) (tlTime + (W - phx) / ppm);
            long step = pickStep();
            long t0 = Math.max(0L, (left / step) * step);
            p.setColor(0xFFFFFFFF);
            p.setStrokeWidth(0.002f * W);
            p.setTextSize(0.03f * H);
            for (long t = t0; t <= right; t += step) {
                float x = tx(t);
                c.drawLine(x, rulerBotPx() - 0.025f * H, x, rulerBotPx(), p);
                c.drawText(fmtShort(t), x + 0.004f * W, rulerTopPx() + 0.036f * H, p);
            }
            c.restore();

            // ---- tracks ----
            c.save();
            c.clipRect(vx0, tracksTopPx(), W, H);
            int[] colS = {0xFFBFEFEC, 0xFFF5C3CD, 0xFFDCE7B0};
            String[] namS = {"V1", "A1", "T1"};
            int[] colE = {0xFFBFEFEC, 0xFFBFEFEC, 0xFFF5C3CD, 0xFFF5C3CD, 0xFFDCE7B0, 0xFFDCE7B0};
            String[] namE = {"V1", "V2", "A1", "A2", "T1", "T2"};
            p.setTextSize(0.026f * H);
            for (int i = 0; i < rowCount(); i++) {
                float top = rowTopPx(i);
                float bot = rowBotPx(i);
                if (bot < tracksTopPx() || top > H) continue;
                p.setStyle(Paint.Style.FILL);
                p.setColor(expanded ? colE[i] : colS[i]);
                c.drawRect(vx0, top, W, bot, p);
                p.setColor(0xFF555555);
                c.drawText(expanded ? namE[i] : namS[i], vx0 + 0.008f * W,
                        bot - 0.012f * H, p);
            }

            // clips on V1 (row 0)
            float rowT = rowTopPx(0), rowB = rowBotPx(0);
            int start = 0;
            for (int i = 0; i < clips.size(); i++) {
                int[] cl = clips.get(i);
                int len = cl[1] - cl[0];
                float x0 = tx(start);
                float x1 = tx(start + len);
                if (x1 > vx0 && x0 < W) drawClip(c, cl, x0, x1, rowT, rowB);
                start += len;
            }

            // selection border + yellow handles
            if (sel >= 0 && sel < clips.size()) {
                float[] xs = clipX(sel);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.004f * W);
                p.setColor(0xFFFFFFFF);
                c.drawRect(xs[0], rowT, xs[1], rowB, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFFFFC107);
                float hw = 0.012f * W;
                c.drawRect(xs[0], rowT, xs[0] + hw, rowB, p);
                c.drawRect(xs[1] - hw, rowT, xs[1], rowB, p);
            }
            c.restore();

            // ---- playhead ----
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFD0182C);
            float pt = expanded ? toolbarB() : RULER_B * H;
            c.drawRect(phx - 0.0015f * W, pt, phx + 0.0015f * W, H, p);
        }

        private void drawClip(Canvas c, int[] cl, float x0, float x1, float t, float b) {
            int len = cl[1] - cl[0];
            float gap = 0.0015f * W;
            c.save();
            c.clipRect(x0 + gap, t, x1 - gap, b);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF17DCD3);
            c.drawRect(x0, t, x1, b, p);
            if (!frames.isEmpty()) {
                float tw = (b - t) * 1.78f;
                int n = (int) Math.ceil((x1 - x0) / tw);
                if (n < 1) n = 1;
                float w = (x1 - x0) / n;
                for (int j = 0; j < n; j++) {
                    float dl = x0 + j * w;
                    if (dl + w < 0 || dl > W) continue;
                    int ts = cl[0] + (int) ((j + 0.5f) * len / n);
                    Bitmap bm = nearest(ts);
                    if (bm == null) continue;
                    float da = w / (b - t);
                    float ba = bm.getWidth() / (float) bm.getHeight();
                    int sw = bm.getWidth();
                    int sh = bm.getHeight();
                    int sx = 0;
                    int sy = 0;
                    if (ba > da) {
                        sw = (int) (sh * da);
                        sx = (bm.getWidth() - sw) / 2;
                    } else {
                        sh = (int) (sw / da);
                        sy = (bm.getHeight() - sh) / 2;
                    }
                    src.set(sx, sy, sx + sw, sy + sh);
                    dst.set(dl, t, dl + w, b);
                    c.drawBitmap(bm, src, dst, null);
                }
            }
            c.restore();
        }

        private void tapAt(float x, float y) {
            int newSel = -1;
            float rt = rowTopPx(0);
            float rb = rowBotPx(0);
            if (y >= rt - 0.015f * H && y <= rb + 0.015f * H && y >= tracksTopPx()) {
                for (int i = 0; i < clips.size(); i++) {
                    float[] xs = clipX(i);
                    if (x >= xs[0] && x <= xs[1]) {
                        newSel = i;
                        break;
                    }
                }
            }
            sel = newSel;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            sgd.onTouchEvent(e);
            if (sgd.isInProgress()) {
                mode = 0;
                return true;
            }
            int a = e.getActionMasked();
            float x = e.getX();
            float y = e.getY();

            if (a == MotionEvent.ACTION_DOWN) {
                if (expanded) {
                    if (y < panelTop()) return false;
                    if (y < toolbarB()) {
                        mode = 0;
                        if (x < 0.10f * W) togglePlay();
                        else if (x > 0.90f * W) toggleExpand(false);
                        return true;
                    }
                    if (clips.isEmpty()) {
                        mode = 0;
                        return true;
                    }
                    downX = x;
                    lastX = x;
                    downY = y;
                    lastY = y;
                    moved = false;
                    mode = 4;
                } else {
                    if (y < TOP * H || x < 0.0686f * W || clips.isEmpty()) return false;
                    downX = x;
                    lastX = x;
                    downY = y;
                    lastY = y;
                    moved = false;
                    mode = 1;
                }

                if (sel >= 0 && sel < clips.size()
                        && y >= rowTopPx(0) - 0.02f * H && y <= rowBotPx(0) + 0.02f * H
                        && y >= tracksTopPx()) {
                    float[] xs = clipX(sel);
                    float hit = 0.03f * W;
                    if (Math.abs(downX - xs[0]) < hit) mode = 2;
                    else if (Math.abs(downX - xs[1]) < hit) mode = 3;
                }
                if ((mode == 1 || mode == 4) && videoView.isPlaying()) videoView.pause();
                return true;

            } else if (a == MotionEvent.ACTION_MOVE) {
                if (e.getPointerCount() > 1) return true;
                if (mode == 4) {
                    float adx = Math.abs(x - downX);
                    float ady = Math.abs(y - downY);
                    if (Math.max(adx, ady) > 0.012f * W) {
                        moved = true;
                        mode = (ady > adx) ? 5 : 1;
                    }
                }
                if (Math.abs(x - downX) > 0.01f * W) moved = true;

                if (mode == 1) {
                    float dx = x - lastX;
                    lastX = x;
                    setTimeline(tlTime - Math.round(dx / ppm));
                } else if (mode == 5) {
                    float dy = y - lastY;
                    lastY = y;
                    scrollY -= dy;
                    clampScroll();
                } else if (mode == 2 || mode == 3) {
                    float dx = x - lastX;
                    lastX = x;
                    trimBy(mode, Math.round(dx / ppm));
                }
                invalidate();
                return true;

            } else if (a == MotionEvent.ACTION_UP) {
                if ((mode == 1 || mode == 4) && !moved) tapAt(x, y);
                mode = 0;
                invalidate();
                return true;
            }
            return true;
        }
    }

    // ================= timeline helpers =================
    private float tx(long tl) {
        return PH * W + (tl - tlTime) * ppm;
    }

    private float[] clipX(int idx) {
        int start = clipStartTl(idx);
        int[] cl = clips.get(idx);
        return new float[]{tx(start), tx(start + (cl[1] - cl[0]))};
    }

    private int clipStartTl(int idx) {
        int t = 0;
        for (int i = 0; i < idx && i < clips.size(); i++) {
            t += clips.get(i)[1] - clips.get(i)[0];
        }
        return t;
    }

    private int totalMs() {
        int t = 0;
        for (int[] c : clips) t += c[1] - c[0];
        return t;
    }

    private int timelineMs(int pos) {
        int[] c = clips.get(cur);
        int off = pos - c[0];
        if (off < 0) off = 0;
        if (off > c[1] - c[0]) off = c[1] - c[0];
        return clipStartTl(cur) + off;
    }

    private int srcPosAtPlayhead() {
        return clips.get(cur)[0] + (tlTime - clipStartTl(cur));
    }

    private Bitmap nearest(int ts) {
        int best = -1;
        int bestD = Integer.MAX_VALUE;
        for (int k = 0; k < frames.size(); k++) {
            int d = Math.abs(frameTimes.get(k) - ts);
            if (d < bestD) {
                bestD = d;
                best = k;
            }
        }
        return best < 0 ? null : frames.get(best);
    }

    private long pickStep() {
        long[] s = {1000, 2000, 5000, 10000, 15000, 30000, 60000, 120000, 300000};
        float minPx = 0.07f * W;
        for (long v : s) {
            if (v * ppm >= minPx) return v;
        }
        return 300000;
    }

    private String fmtShort(long ms) {
        long s = ms / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private void setTimeline(int t) {
        if (clips.isEmpty()) return;
        int total = totalMs();
        if (t < 0) t = 0;
        if (t > total) t = total;
        int acc = 0;
        for (int i = 0; i < clips.size(); i++) {
            int len = clips.get(i)[1] - clips.get(i)[0];
            if (t < acc + len || i == clips.size() - 1) {
                cur = i;
                int off = t - acc;
                if (off > len) off = len;
                videoView.seekTo(clips.get(i)[0] + off);
                break;
            }
            acc += len;
        }
        tlTime = t;
    }

    private void trimBy(int mode, int dMs) {
        if (sel < 0 || sel >= clips.size()) return;
        int[] c = clips.get(sel);
        if (mode == 2) {
            int v = c[0] + dMs;
            if (v < 0) v = 0;
            if (v > c[1] - 300) v = c[1] - 300;
            c[0] = v;
            setTimeline(clipStartTl(sel));
        } else {
            int v = c[1] + dMs;
            if (v > durationMs) v = durationMs;
            if (v < c[0] + 300) v = c[0] + 300;
            c[1] = v;
            setTimeline(clipStartTl(sel) + (c[1] - c[0]));
        }
    }

    private void updateTimeline() {
        if (videoView == null || clips.isEmpty()) return;
        if (videoView.isPlaying()) {
            int pos = videoView.getCurrentPosition();
            int[] c = clips.get(cur);
            if (pos >= c[1]) {
                if (cur + 1 < clips.size()) {
                    cur++;
                    videoView.seekTo(clips.get(cur)[0]);
                } else {
                    videoView.pause();
                    videoView.seekTo(c[1]);
                }
            } else if (pos < c[0]) {
                videoView.seekTo(c[0]);
            }
            c = clips.get(cur);
            if (pos < c[0]) pos = c[0];
            if (pos > c[1]) pos = c[1];
            tlTime = timelineMs(pos);
        }
        timeText.setText(fmt(tlTime));
        endText.setText(fmt(totalMs()));
        tv.invalidate();
    }

    private void loadThumbs(final Uri uri) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final ArrayList<Bitmap> fl = new ArrayList<Bitmap>();
                final ArrayList<Integer> tl = new ArrayList<Integer>();
                try {
                    MediaMetadataRetriever r = new MediaMetadataRetriever();
                    r.setDataSource(MainActivity.this, uri);
                    String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                    long dur = Long.parseLong(d);
                    for (int i = 0; i < 20; i++) {
                        long ms = dur * i / 20L;
                        Bitmap bm = r.getFrameAtTime(ms * 1000L,
                                MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                        if (bm != null) {
                            fl.add(bm);
                            tl.add((int) ms);
                        }
                    }
                    r.release();
                } catch (Exception e) {
                    // ignore
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        frames.clear();
                        frameTimes.clear();
                        frames.addAll(fl);
                        frameTimes.addAll(tl);
                        tv.invalidate();
                    }
                });
            }
        }).start();
    }

    // ================= Trim menu =================
    private void showTrimMenu() {
        if (clips.isEmpty()) {
            toast("Pehle video chuno");
            return;
        }
        String[] items = {"Trim Start", "Trim End", "Split Clip", "Delete Clip"};
        new AlertDialog.Builder(this)
                .setTitle("Trim")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) trimStart();
                        else if (which == 1) trimEnd();
                        else if (which == 2) splitClip();
                        else deleteClip();
                    }
                })
                .show();
    }

    private void trimStart() {
        int pos = srcPosAtPlayhead();
        int[] c = clips.get(cur);
        if (pos >= c[0] && pos < c[1] - 200) {
            c[0] = pos;
            setTimeline(clipStartTl(cur));
            sel = cur;
            toast("Start set");
        } else {
            toast("Lal line ko clip ke andar rakho");
        }
    }

    private void trimEnd() {
        int pos = srcPosAtPlayhead();
        int[] c = clips.get(cur);
        if (pos > c[0] + 200 && pos <= c[1]) {
            c[1] = pos;
            sel = cur;
            setTimeline(clipStartTl(cur) + (c[1] - c[0]));
            toast("End set");
        } else {
            toast("Lal line ko clip ke andar rakho");
        }
    }

    private void splitClip() {
        int pos = srcPosAtPlayhead();
        int[] c = clips.get(cur);
        if (pos > c[0] + 200 && pos < c[1] - 200) {
            clips.add(cur + 1, new int[]{pos, c[1]});
            c[1] = pos;
            cur = cur + 1;
            sel = cur;
            toast("Clip split ho gayi");
        } else {
            toast("Lal line ko clip ke beech me rakho");
        }
    }

    private void deleteClip() {
        if (clips.size() <= 1) {
            toast("Aakhri clip delete nahi hoti");
            return;
        }
        int idx = (sel >= 0 && sel < clips.size()) ? sel : cur;
        int startTl = clipStartTl(idx);
        clips.remove(idx);
        sel = -1;
        setTimeline(startTl);
        toast("Clip delete ho gayi");
    }

    // ================= Menus =================
    private void showAddMenu() {
        String[] items = {"Video", "Image"};
        new AlertDialog.Builder(this)
                .setTitle("Add media")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) pickFile("video/*", PICK_VIDEO);
                        else pickFile("image/*", PICK_IMAGE);
                    }
                })
                .show();
    }

    private void showLayerMenu() {
        String[] items = {"Videos layer", "Images layer"};
        new AlertDialog.Builder(this)
                .setTitle("Layer")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) pickFile("video/*", PICK_VIDEO);
                        else pickFile("image/*", PICK_IMAGE);
                    }
                })
                .show();
    }

    private void pickFile(String type, int code) {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType(type);
        startActivityForResult(i, code);
    }

    private void togglePlay() {
        if (clips.isEmpty()) {
            toast("Pehle + se video chuno");
            return;
        }
        if (videoView.isPlaying()) {
            videoView.pause();
        } else {
            if (tlTime >= totalMs() - 50) tlTime = 0;
            setTimeline(tlTime);
            videoView.start();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;

        if (requestCode == PICK_VIDEO) {
            imageLayer.setVisibility(View.GONE);
            clips.clear();
            frames.clear();
            frameTimes.clear();
            cur = 0;
            sel = -1;
            tlTime = 0;
            durationMs = 0;
            videoView.setVideoURI(data.getData());
            videoView.seekTo(1);
            loadThumbs(data.getData());
            toast("Video add ho gaya");
        } else if (requestCode == PICK_AUDIO) {
            audioUri = data.getData();
            toast("Music add ho gaya");
        } else if (requestCode == PICK_IMAGE) {
            imageLayer.setImageURI(data.getData());
            imageLayer.setVisibility(View.VISIBLE);
            toast("Image add ho gayi");
        }
    }

    // ================= small helpers =================
    private TextView makeText(int bg, int fg, float top, float bottom) {
        TextView t = new TextView(this);
        t.setBackgroundColor(bg);
        t.setTextColor(fg);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setSingleLine(true);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, (bottom - top) * H * 0.55f);
        return t;
    }

    private void place(View v, float l, float t, float r, float b) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                (int) ((r - l) * W), (int) ((b - t) * H));
        p.leftMargin = (int) (l * W);
        p.topMargin = (int) (t * H);
        overlay.addView(v, p);
    }

    private void btn(float l, float t, float r, float b, final Runnable action) {
        View v = new View(this);
        v.setClickable(true);
        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) { action.run(); }
        });
        place(v, l, t, r, b);
    }

    private void msg(final String text, float l, float t, float r, float b) {
        btn(l, t, r, b, new Runnable() {
            public void run() { toast(text); }
        });
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private String fmt(int ms) {
        if (ms < 0) ms = 0;
        return String.format(Locale.US, "%02d.%02d.%02d",
                ms / 60000, (ms / 1000) % 60, (ms % 1000) / 10);
    }
}
