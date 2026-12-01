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
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.util.ArrayList;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final int PICK_VIDEO = 10;
    private static final int PICK_AUDIO = 11;
    private static final int PICK_IMAGE = 12;

    // timeline layout (fractions of screen)
    private static final float PH = 0.413f;      // playhead x
    private static final float VX0 = 0.0762f;    // timeline left edge
    private static final float TOP = 0.790f;     // ruler top
    private static final float RULER_B = 0.846f; // ruler bottom
    private static final float V1_T = 0.858f, V1_B = 0.904f;
    private static final float A1_T = 0.908f, A1_B = 0.954f;
    private static final float T1_T = 0.958f, T1_B = 0.998f;

    private FrameLayout overlay;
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
    private TextView timeText, endText;
    private SeekBar seek;
    private TextView playBtn, elapsed, total;
    private boolean userSeeking = false;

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
        FrameLayout box = new FrameLayout(this);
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

        // ---- Timeline (ruler + tracks, scrolls under fixed playhead) ----
                // ---- Player controls bar (inside preview) ----
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xAA000000);
        int pad = (int) (0.012f * W);
        bar.setPadding(pad, 0, pad, 0);

        playBtn = new TextView(this);
        playBtn.setText("▶");
        playBtn.setTextColor(0xFFFFFFFF);
        playBtn.setTextSize(TypedValue.COMPLEX_UNIT_PX, 0.05f * H);
        playBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { togglePlay(); }
        });
        bar.addView(playBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        elapsed = new TextView(this);
        elapsed.setText("0:00");
        elapsed.setTextColor(0xFFFFFFFF);
        elapsed.setTextSize(TypedValue.COMPLEX_UNIT_PX, 0.035f * H);
        elapsed.setPadding(pad, 0, 0, 0);
        bar.addView(elapsed, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        seek = new SeekBar(this);
        seek.setMax(1000);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                if (fromUser && !clips.isEmpty()) {
                    setTimeline((int) ((long) totalMs() * progress / 1000));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                userSeeking = true;
                if (videoView.isPlaying()) videoView.pause();
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                userSeeking = false;
            }
        });
        bar.addView(seek, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        total = new TextView(this);
        total.setText("0:00");
        total.setTextColor(0xFFFFFFFF);
        total.setTextSize(TypedValue.COMPLEX_UNIT_PX, 0.035f * H);
        bar.addView(total, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        box.addView(bar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                (int) (0.09f * H), Gravity.BOTTOM));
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

    // ================= Timeline view =================
    private class TimelineView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect src = new Rect();
        private final RectF dst = new RectF();
        private final ScaleGestureDetector sgd;
        private float downX, lastX;
        private boolean moved;
        private int mode; // 0 none, 1 scroll, 2 trim left, 3 trim right

        TimelineView(Context c) {
            super(c);
            sgd = new ScaleGestureDetector(c,
                    new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        @Override
                        public boolean onScale(ScaleGestureDetector d) {
                            ppm *= d.getScaleFactor();
                            float mn = 0.01f * W / 1000f;
                            float mx = 0.5f * W / 1000f;
                            if (ppm < mn) ppm = mn;
                            if (ppm > mx) ppm = mx;
                            invalidate();
                            return true;
                        }
                    });
        }

        @Override
        protected void onDraw(Canvas c) {
            if (W == 0 || H == 0) return;
            float phx = PH * W;
            float vx0 = VX0 * W;

            // ---- ruler ----
            c.save();
            c.clipRect(0.0686f * W, TOP * H, 0.989f * W, RULER_B * H);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF4C5EA8);
            c.drawRect(0.0686f * W, TOP * H, 0.989f * W, RULER_B * H, p);
            long left = (long) (tlTime - phx / ppm);
            long right = (long) (tlTime + (W - phx) / ppm);
            long step = pickStep();
            long t0 = Math.max(0L, (left / step) * step);
            p.setColor(0xFFFFFFFF);
            p.setStrokeWidth(0.002f * W);
            p.setTextSize(0.03f * H);
            for (long t = t0; t <= right; t += step) {
                float x = tx(t);
                c.drawLine(x, RULER_B * H - 0.025f * H, x, RULER_B * H, p);
                c.drawText(fmtShort(t), x + 0.004f * W, (TOP + 0.036f) * H, p);
            }
            c.restore();

            // ---- tracks ----
            c.save();
            c.clipRect(vx0, 0.854f * H, W, H);
            float[][] rows = {{V1_T, V1_B}, {A1_T, A1_B}, {T1_T, T1_B}};
            int[] colors = {0xFFBFEFEC, 0xFFF5C3CD, 0xFFDCE7B0};
            String[] names = {"V1", "A1", "T1"};
            p.setTextSize(0.026f * H);
            for (int i = 0; i < 3; i++) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(colors[i]);
                c.drawRect(vx0, rows[i][0] * H, W, rows[i][1] * H, p);
                p.setColor(0xFF555555);
                c.drawText(names[i], vx0 + 0.008f * W,
                        rows[i][1] * H - 0.012f * H, p);
            }

            // clips on V1
            float rowT = V1_T * H, rowB = V1_B * H;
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
            c.drawRect(phx - 0.0015f * W, RULER_B * H, phx + 0.0015f * W, H, p);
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

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            sgd.onTouchEvent(e);
            if (sgd.isInProgress()) {
                mode = 0;
                return true;
            }
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                if (e.getY() < TOP * H || e.getX() < 0.0686f * W || clips.isEmpty()) {
                    return false;
                }
                downX = e.getX();
                lastX = downX;
                moved = false;
                mode = 1;
                float y = e.getY();
                if (sel >= 0 && sel < clips.size()
                        && y >= V1_T * H - 0.02f * H && y <= V1_B * H + 0.02f * H) {
                    float[] xs = clipX(sel);
                    float hit = 0.03f * W;
                    if (Math.abs(downX - xs[0]) < hit) mode = 2;
                    else if (Math.abs(downX - xs[1]) < hit) mode = 3;
                }
                if (mode == 1 && videoView.isPlaying()) videoView.pause();
                return true;
            } else if (a == MotionEvent.ACTION_MOVE) {
                if (e.getPointerCount() > 1) return true;
                float dx = e.getX() - lastX;
                lastX = e.getX();
                if (Math.abs(e.getX() - downX) > 0.01f * W) moved = true;
                if (mode == 1) {
                    setTimeline(tlTime - Math.round(dx / ppm));
                } else if (mode == 2 || mode == 3) {
                    trimBy(mode, Math.round(dx / ppm));
                }
                invalidate();
                return true;
            } else if (a == MotionEvent.ACTION_UP) {
                if (mode == 1 && !moved) tapAt(e.getX(), e.getY());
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

    private void tapAt(float x, float y) {
        int newSel = -1;
        if (y >= V1_T * H - 0.015f * H && y <= V1_B * H + 0.015f * H) {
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
                elapsed.setText(fmtShort(tlTime));
        total.setText(fmtShort(totalMs()));
        playBtn.setText(videoView.isPlaying() ? "II" : "▶");
        if (!userSeeking && totalMs() > 0) {
            seek.setProgress((int) ((long) tlTime * 1000 / totalMs()));
        }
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
                    for (int i = 0; i < 16; i++) {
                        long ms = dur * i / 16L;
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
