package com.classiceditor.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    // ---- Project model (Project -> Tracks -> Clips) ----
    static class Project {

        public enum TrackType { VIDEO, OVERLAY, AUDIO, TEXT, EFFECT }

        public static class Clip {
            public String name;
            public String uri;
            public long startMs;
            public long durationMs;
            public long trimInMs;
            public long sourceDurMs;
            public boolean isImage;
            public String text;
            public String effectName;

            public Clip(String name, String uri, long startMs, long durationMs) {
                this.name = name;
                this.uri = uri;
                this.startMs = startMs;
                this.durationMs = durationMs;
            }

            public long endMs() { return startMs + durationMs; }
        }

        public static class Track {
            public String name;
            public TrackType type;
            public final List<Clip> clips = new ArrayList<Clip>();

            public Track(String name, TrackType type) {
                this.name = name;
                this.type = type;
            }

            public Clip addClip(Clip c) {
                clips.add(c);
                sortClips();
                return c;
            }

            public void sortClips() {
                Collections.sort(clips, new Comparator<Clip>() {
                    @Override
                    public int compare(Clip a, Clip b) {
                        return a.startMs < b.startMs ? -1 : (a.startMs > b.startMs ? 1 : 0);
                    }
                });
            }

            public long endMs() {
                long end = 0;
                for (Clip c : clips) end = Math.max(end, c.endMs());
                return end;
            }
        }

        public String name = "Project";
        public final List<Track> tracks = new ArrayList<Track>();

        public Track addTrack(String name, TrackType type) {
            Track t = new Track(name, type);
            tracks.add(t);
            return t;
        }

        public Track getTrack(TrackType type) {
            for (Track t : tracks) if (t.type == type) return t;
            return null;
        }
    }

    private static final int PICK_VIDEO = 10;
    private static final int PICK_AUDIO = 11;
    private static final int PICK_IMAGE = 12;
    private static final int PICK_LAYER_VIDEO = 13;

    // timeline layout (fractions of screen) - normal mode
    private static final float PH = 0.4555f;
    private static final float VX0 = 0.0742f;
    private static final float TOP = 0.652f;
    private static final float RULER_B = 0.700f;
    private static final float V1_T = 0.710f, V1_B = 0.850f;
    private static final float A1_T = 0.860f, A1_B = 0.925f;
    private static final float T1_T = 0.935f, T1_B = 0.995f;

    private FrameLayout overlay;
    private FrameLayout box;
    private VideoView videoView;
    private FrameLayout canvas;

    // 2 Video PIP layers + 1 Image layer
    private VideoView layerVideo;
    private boolean layerReady = false;
    private String activeLayerUri = null;

    private VideoView layerVideo2;
    private boolean layer2Ready = false;
    private String activeLayer2Uri = null;

    private ImageView imageLayer;
    private String activeImageUri = null;

    private float aspect = 16f / 9f;
    private TextView aspectBtn;
    private ImageView playIcon;
    private boolean lastPlaying = false;
    private Uri audioUri;
    private Uri videoUri;

    private final Project project = new Project();
    private MediaPlayer musicPlayer;
    private boolean musicReady = false;
    private TextView textOverlay;
    private int W, H;

    // V1 clips: {srcStartMs, srcEndMs}
    private final ArrayList<int[]> clips = new ArrayList<int[]>();
    private int cur = 0;
    private int sel = -1;
    private Project.Clip selOverlay = null;

    // Seek debounce to prevent post-cut/post-seek position glitch
    private long seekHoldUntilUptime = 0L;
    private int heldTlTime = 0;

    private int durationMs = 0;
    private int tlTime = 0;
    private float ppm;

    private final ArrayList<Bitmap> frames = new ArrayList<Bitmap>();
    private final ArrayList<Integer> frameTimes = new ArrayList<Integer>();
    private final ArrayList<View> allBtns = new ArrayList<View>();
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
        initDefaultTracks();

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

    private void initDefaultTracks() {
        project.tracks.clear();
        project.addTrack("V1", Project.TrackType.VIDEO);
        project.addTrack("V2", Project.TrackType.OVERLAY);
        project.addTrack("A1", Project.TrackType.AUDIO);
        project.addTrack("T1", Project.TrackType.TEXT);
        project.addTrack("FX", Project.TrackType.EFFECT);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (musicPlayer != null) {
            musicPlayer.release();
            musicPlayer = null;
        }
        handler.removeCallbacks(ticker);
    }

    private void build() {
        ppm = 0.09f * W / 1000f;

        // ---- Video area (screen) ----
        box = new FrameLayout(this);
        place(box, 0.150f, 0.0f, 0.648f, 0.578f);
        box.setBackgroundColor(0xFF000000);

        canvas = new FrameLayout(this);
        canvas.setBackgroundColor(0xFF000000);
        box.addView(canvas, new FrameLayout.LayoutParams(1, 1, Gravity.CENTER));
        box.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b,
                                       int ol, int ot, int or, int ob) {
                if ((r - l) != (or - ol) || (b - t) != (ob - ot)) applyCanvas();
            }
        });

        videoView = new VideoView(this);
        canvas.addView(videoView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER));

        videoView.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer mp) {
                durationMs = mp.getDuration();
                int vw = mp.getVideoWidth(), vh = mp.getVideoHeight();
                if (vw > 0 && vh > 0) setAspect(vh > vw ? 9f / 16f : 16f / 9f);
                clips.clear();
                clips.add(new int[]{0, durationMs});
                cur = 0;
                sel = 0;
                selOverlay = null;
                tlTime = 0;
                seekHoldUntilUptime = 0L;
                tv.invalidate();
            }
        });

        imageLayer = new ImageView(this);
        imageLayer.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imageLayer.setVisibility(View.GONE);
        canvas.addView(imageLayer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER));

        // Video Layer 1 (bottom-right PIP)
        layerVideo = new VideoView(this);
        layerVideo.setZOrderMediaOverlay(true);
        layerVideo.setVisibility(View.GONE);
        canvas.addView(layerVideo, new FrameLayout.LayoutParams(10, 10,
                Gravity.BOTTOM | Gravity.RIGHT));
        layerVideo.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer mp) {
                mp.setLooping(true);
                mp.setVolume(0f, 0f);
                layerReady = true;
                layerVideo.seekTo(1);
            }
        });

        // Video Layer 2 (top-right second PIP)
        layerVideo2 = new VideoView(this);
        layerVideo2.setZOrderMediaOverlay(true);
        layerVideo2.setVisibility(View.GONE);
        canvas.addView(layerVideo2, new FrameLayout.LayoutParams(10, 10,
                Gravity.TOP | Gravity.RIGHT));
        layerVideo2.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer mp) {
                mp.setLooping(true);
                mp.setVolume(0f, 0f);
                layer2Ready = true;
                layerVideo2.seekTo(1);
            }
        });

        applyCanvas();

        // ---- Text layer preview ----
        textOverlay = new TextView(this);
        textOverlay.setTextColor(0xFFFFFFFF);
        textOverlay.setShadowLayer(4f, 0f, 0f, 0xFF000000);
        textOverlay.setGravity(Gravity.CENTER);
        textOverlay.setTypeface(Typeface.DEFAULT_BOLD);
        textOverlay.setTextSize(TypedValue.COMPLEX_UNIT_PX, 0.05f * H);
        textOverlay.setVisibility(View.GONE);
        canvas.addView(textOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));

        // ---- Timeline ----
        tv = new TimelineView(this);
        overlay.addView(tv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        // ---- Aspect toggle (16:9 <-> 9:16) placed off-screen left ----
        aspectBtn = makeText(0xAA000000, 0xFFFFFFFF, 0.01f, 0.06f);
        place(aspectBtn, -0.25f, 0.01f, -0.19f, 0.06f);
        aspectBtn.setText("16:9");
        aspectBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setAspect(aspect > 1f ? 9f / 16f : 16f / 9f);
            }
        });

        // ---- Time boxes ----
        timeText = makeText(0xFFB71C1C, 0xFFFFFFFF, 0.598f, 0.632f);
        place(timeText, 0.410f, 0.598f, 0.500f, 0.632f);
        timeText.setText(fmt(0));

        endText = makeText(0xFF696C66, 0xFFFFFFFF, 0.610f, 0.645f);
        place(endText, 0.890f, 0.610f, 0.978f, 0.645f);
        endText.setText(fmt(0));

        // ---- Expand button ----
        expandBtn = new TextView(this);
        expandBtn.setText("▲");
        expandBtn.setTextColor(0xFFFFFFFF);
        expandBtn.setGravity(Gravity.CENTER);
        expandBtn.setTextSize(TypedValue.COMPLEX_UNIT_PX, 0.06f * H);
        expandBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleExpand(true);
            }
        });
        place(expandBtn, 0.029f, 0.8626f, 0.0695f, 0.998f);
        allBtns.add(expandBtn);

        // ---- Left bar ----
        btn(0.029f, 0.000f, 0.0695f, 0.153f, new Runnable() {
            public void run() { goHome(); }
        });

        ImageView homeIcon = new ImageView(this);
        homeIcon.setImageResource(R.drawable.home_icon);
        homeIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int hs = (int) (0.024f * W);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(hs, hs);
        hl.leftMargin = (int) (0.04925f * W - hs / 2f);
        hl.topMargin = (int) (0.0765f * H - hs / 2f);
        overlay.addView(homeIcon, hl);

        addIcon(R.drawable.undo_icon, 0.04925f, 0.2445f);
        addIcon(R.drawable.redo_icon, 0.04925f, 0.4155f);
        addIcon(R.drawable.keyframe_icon, 0.04925f, 0.5915f);
        addIcon(R.drawable.screenshot_icon, 0.04925f, 0.7625f);

        msg("Undo", 0.029f, 0.172f, 0.0695f, 0.317f);
        msg("Redo", 0.029f, 0.337f, 0.0695f, 0.494f);
        msg("Key frame", 0.029f, 0.517f, 0.0695f, 0.666f);
        msg("Screenshot", 0.029f, 0.689f, 0.0695f, 0.836f);

        // ---- Right panel ----
        btn(0.7453f, 0.000f, 0.8078f, 0.137f, new Runnable() {
            public void run() { showTrimMenu(); }
        });
        btn(0.8109f, 0.000f, 0.8789f, 0.137f, new Runnable() {
            public void run() { pickFile("video/*", PICK_VIDEO); }
        });
        msg("Export", 0.8813f, 0.000f, 0.9461f, 0.137f);

        btn(0.7453f, 0.1426f, 0.8078f, 0.2696f, new Runnable() {
            public void run() { pickFile("audio/*", PICK_AUDIO); }
        });
        btn(0.8109f, 0.1426f, 0.8789f, 0.2696f, new Runnable() {
            public void run() { showEffectDialog(); }
        });
        msg("Mic", 0.8813f, 0.1426f, 0.9461f, 0.2696f);

        btn(0.7453f, 0.3548f, 0.8078f, 0.4678f, new Runnable() {
            public void run() { showTextDialog(); }
        });
        msg("Pencil", 0.7453f, 0.4730f, 0.8078f, 0.5896f);

        btn(0.8125f, 0.358f, 0.9086f, 0.570f, new Runnable() {
            public void run() {
                new LayerPopup(MainActivity.this, overlay, W, H, new LayerPopup.Listener() {
                    @Override public void onVideoLayer() { pickLayer("video/*", PICK_LAYER_VIDEO); }
                    @Override public void onImageLayer() { pickLayer("image/*", PICK_IMAGE); }
                }).show();
            }
        });

        // ---- Play / Pause icon ----
        playIcon = new ImageView(this);
        playIcon.setImageResource(R.drawable.play_icon);
        playIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int sz = (int) (0.05f * W);
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(sz, sz);
        pl.leftMargin = (int) (0.9156f * W - sz / 2f);
        pl.topMargin = (int) (0.522f * H - sz / 2f);
        overlay.addView(playIcon, pl);
        allBtns.add(playIcon);

        btn(0.8914f, 0.468f, 0.9398f, 0.5757f, new Runnable() {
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
                lp.height = (int) ((e ? 0.42f : 0.578f) * H);
                box.setLayoutParams(lp);
                for (View v : allBtns) {
                    FrameLayout.LayoutParams q = (FrameLayout.LayoutParams) v.getLayoutParams();
                    if (q.topMargin + q.height > 0.42f * H) {
                        v.setVisibility(e ? View.GONE : View.VISIBLE);
                    }
                }
                if (e) {
                    tv.bringToFront();
                } else {
                    overlay.removeView(tv);
                    overlay.addView(tv, 1, new FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT));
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
        private final RectF badgeRect = new RectF();
        private final Path phHead = new Path();
        private final ScaleGestureDetector sgd;

        private float downX, lastX, downY, lastY;
        private boolean moved;
        // 0 none, 1 scroll time, 2 trim V1 left, 3 trim V1 right,
        // 4 undecided, 5 scroll tracks, 6 move overlay/V1 forward/back,
        // 7 trim overlay left, 8 trim overlay right, 9 reorder track up/down
        private int mode;
        private int dragTrackIdx = -1;
        private int dragV1Idx = -1;
        private float v1DragAccumMs = 0f;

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

        private float panelTop() { return 0.42f * H; }
        private float toolbarB() { return 0.50f * H; }
        private float rulerTopPx() { return expanded ? toolbarB() : TOP * H; }
        private float rulerBotPx() { return expanded ? 0.56f * H : RULER_B * H; }
        private float tracksTopPx() { return expanded ? 0.56f * H : 0.705f * H; }
        private int rowCount() { return expanded ? 5 : 3; }

        private float rowHPx() {
            return expanded ? 0.13f * H * rowScale : (V1_B - V1_T) * H;
        }

        private float rowH(int i) {
            Project.TrackType tt = visibleTrackType(i);
            return rowHPx() * ((expanded && tt == Project.TrackType.VIDEO) ? 1.4f : 1f);
        }

        private float rowTopPx(int i) {
            if (!expanded) {
                float[] t = {V1_T, A1_T, T1_T};
                return t[i] * H;
            }
            float y = 0.56f * H + 0.01f * H - scrollY;
            for (int k = 0; k < i; k++) y += rowH(k) + 0.01f * H;
            return y;
        }

        private float rowBotPx(int i) {
            if (!expanded) {
                float[] b = {V1_B, A1_B, T1_B};
                return b[i] * H;
            }
            return rowTopPx(i) + rowH(i);
        }

        private void clampScroll() {
            float tot = 0.01f * H;
            for (int k = 0; k < rowCount(); k++) tot += rowH(k) + 0.01f * H;
            float mx = tot - (H - 0.56f * H);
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
                p.setColor(0xFF181A1F);
                c.drawRect(0, panelTop(), W, H, p);

                p.setColor(0xFF101216);
                c.drawRect(0, panelTop(), W, toolbarB(), p);

                p.setColor(0xFFFFFFFF);
                p.setTextSize(0.045f * H);
                c.drawText(videoView.isPlaying() ? "II" : "▶",
                        0.02f * W, toolbarB() - 0.020f * H, p);

                p.setTextSize(0.036f * H);
                c.drawText(fmt(tlTime) + " / " + fmt(totalMs()),
                        0.10f * W, toolbarB() - 0.022f * H, p);

                if (selOverlay != null) {
                    p.setColor(0xFFD32F2F);
                    badgeRect.set(0.76f * W, panelTop() + 0.012f * H,
                            0.88f * W, toolbarB() - 0.012f * H);
                    c.drawRoundRect(badgeRect, 0.01f * H, 0.01f * H, p);
                    p.setColor(0xFFFFFFFF);
                    p.setTextSize(0.030f * H);
                    c.drawText("Delete", 0.785f * W, toolbarB() - 0.024f * H, p);
                }

                p.setColor(0xFFFFFFFF);
                p.setTextSize(0.045f * H);
                c.drawText("▼", 0.94f * W, toolbarB() - 0.020f * H, p);
            }

            float rl = expanded ? 0 : vx0;
            c.save();
            c.clipRect(rl, rulerTopPx(), W, rulerBotPx());
            p.setStyle(Paint.Style.FILL);
            p.setColor(expanded ? 0xFF252A34 : 0xFF1B1D22);
            c.drawRect(rl, rulerTopPx(), W, rulerBotPx(), p);

            long left = (long) (tlTime - phx / ppm);
            long right = (long) (tlTime + (W - phx) / ppm);
            long step = pickStep();
            long subStep = Math.max(250L, step / 4L);
            long t0 = Math.max(0L, (left / subStep) * subStep);

            p.setStrokeWidth(0.0015f * W);
            for (long t = t0; t <= right; t += subStep) {
                float x = tx(t);
                boolean major = (t % step == 0);
                float tickH = major ? 0.024f * H : 0.012f * H;
                p.setColor(major ? 0xFFFFFFFF : 0x66FFFFFF);
                c.drawLine(x, rulerBotPx() - tickH, x, rulerBotPx(), p);
            }

            p.setColor(0xFFE0E0E0);
            p.setTextSize(0.026f * H);
            long tMajor0 = Math.max(0L, (left / step) * step);
            for (long t = tMajor0; t <= right; t += step) {
                float x = tx(t);
                c.drawText(fmtShort(t), x + 0.004f * W, rulerTopPx() + 0.030f * H, p);
            }
            c.restore();

            c.save();
            c.clipRect(vx0, tracksTopPx(), W, H);

            int[] laneCols = {0xFF23272F, 0xFF20242B, 0xFF1E232A, 0xFF1E2128, 0xFF1B1E24};
            p.setTextSize(0.022f * H);

            for (int i = 0; i < rowCount(); i++) {
                float top = rowTopPx(i);
                float bot = rowBotPx(i);
                if (bot < tracksTopPx() || top > H) continue;

                Project.TrackType tt = visibleTrackType(i);
                p.setStyle(Paint.Style.FILL);
                p.setColor(i == dragTrackIdx ? 0xFF2E3748 : laneCols[i % laneCols.length]);
                c.drawRect(vx0, top, W, bot, p);

                p.setColor(0xFF121418);
                c.drawLine(vx0, bot - 1, W, bot - 1, p);

                // Draw clips for this track type
                if (tt == Project.TrackType.VIDEO) {
                    int start = 0;
                    for (int k = 0; k < clips.size(); k++) {
                        int[] cl = clips.get(k);
                        int len = cl[1] - cl[0];
                        float x0 = tx(start);
                        float x1 = tx(start + len);
                        if (x1 > vx0 && x0 < W) drawClip(c, cl, x0, x1, top, bot);
                        start += len;
                    }
                } else if (tt == Project.TrackType.OVERLAY) {
                    drawBars(c, i, Project.TrackType.OVERLAY, 0xFF00897B);
                } else if (tt == Project.TrackType.AUDIO) {
                    drawBars(c, i, Project.TrackType.AUDIO, 0xFFC2185B);
                } else if (tt == Project.TrackType.TEXT) {
                    drawBars(c, i, Project.TrackType.TEXT, 0xFF558B2F);
                } else if (tt == Project.TrackType.EFFECT) {
                    drawBars(c, i, Project.TrackType.EFFECT, 0xFF7B1FA2);
                }

                // Track badge on left (drag vertically in expanded mode to reorder tracks)
                int bColor = badgeColorFor(tt);
                p.setColor(bColor);
                float bh = Math.min(0.032f * H, (bot - top) * 0.45f);
                badgeRect.set(vx0 + 0.004f * W, top + 0.006f * H,
                        vx0 + 0.042f * W, top + 0.006f * H + bh);
                c.drawRoundRect(badgeRect, 0.006f * H, 0.006f * H, p);

                p.setColor(0xFFFFFFFF);
                p.setTypeface(Typeface.DEFAULT_BOLD);
                c.drawText(trackLabelFor(tt),
                        vx0 + 0.008f * W, top + 0.006f * H + bh * 0.76f, p);
                p.setTypeface(Typeface.DEFAULT);
            }

            // V1 selection border + handles
            int v1Row = trackRow(Project.TrackType.VIDEO);
            if (v1Row >= 0 && sel >= 0 && sel < clips.size()) {
                float[] xs = clipX(sel);
                drawSelectionHandles(c, xs[0], rowTopPx(v1Row), xs[1], rowBotPx(v1Row));
            }

            // Overlay / Audio / Text / Effect selection border + handles
            if (selOverlay != null) {
                Project.TrackType st = findTrackOf(selOverlay);
                int r = trackRow(st);
                if (r >= 0) {
                    float rt = rowTopPx(r), rb = rowBotPx(r);
                    float pad = 0.08f * (rb - rt);
                    drawSelectionHandles(c, tx(selOverlay.startMs), rt + pad,
                            tx(selOverlay.endMs()), rb - pad);
                }
            }

            c.restore();

            // Red playhead
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFE53935);
            float pt = expanded ? toolbarB() : 0.637f * H;
            c.drawRect(phx - 0.0016f * W, pt, phx + 0.0016f * W, H, p);

            float capW = 0.011f * W;
            float capH = 0.016f * H;
            phHead.reset();
            phHead.moveTo(phx - capW, pt);
            phHead.lineTo(phx + capW, pt);
            phHead.lineTo(phx + capW, pt + capH * 0.6f);
            phHead.lineTo(phx, pt + capH);
            phHead.lineTo(phx - capW, pt + capH * 0.6f);
            phHead.close();
            c.drawPath(phHead, p);
        }

        private void drawSelectionHandles(Canvas c, float x0, float t, float x1, float b) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(0.0035f * W);
            p.setColor(0xFFFFD54F);
            c.drawRect(x0, t, x1, b, p);

            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFC107);
            float hw = Math.min(0.013f * W, (x1 - x0) * 0.35f);
            c.drawRect(x0, t, x0 + hw, b, p);
            c.drawRect(x1 - hw, t, x1, b, p);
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

        private void drawBars(Canvas c, int row, Project.TrackType type, int color) {
            if (row < 0) return;
            Project.Track tr = project.getTrack(type);
            if (tr == null) return;
            float t = rowTopPx(row), b = rowBotPx(row);
            float pad = 0.08f * (b - t);

            for (Project.Clip k : tr.clips) {
                float x0 = tx(k.startMs);
                float x1 = tx(k.endMs());
                if (x1 < 0 || x0 > W) continue;

                p.setStyle(Paint.Style.FILL);
                p.setColor(k.isImage ? 0xFFF57C00 : color);
                badgeRect.set(x0, t + pad, x1, b - pad);
                c.drawRoundRect(badgeRect, 0.006f * H, 0.006f * H, p);

                String label = k.name;
                if (type == Project.TrackType.TEXT && k.text != null) label = k.text;
                if (type == Project.TrackType.EFFECT && k.effectName != null) label = k.effectName;

                c.save();
                c.clipRect(x0, t, x1, b);
                p.setColor(0xFFFFFFFF);
                p.setTextSize(0.024f * H);
                c.drawText(label, x0 + 0.008f * W, (t + b) / 2f + 0.008f * H, p);
                c.restore();
            }
        }

        private int rowAtY(float y) {
            for (int i = 0; i < rowCount(); i++) {
                if (y >= rowTopPx(i) && y <= rowBotPx(i)) return i;
            }
            return -1;
        }

        private Project.Clip findOverlayAt(float x, float y) {
            int r = rowAtY(y);
            if (r < 0 || y < tracksTopPx()) return null;
            Project.TrackType type = visibleTrackType(r);
            if (type == null || type == Project.TrackType.VIDEO) return null;
            Project.Track tr = project.getTrack(type);
            if (tr == null) return null;
            for (int i = tr.clips.size() - 1; i >= 0; i--) {
                Project.Clip k = tr.clips.get(i);
                float x0 = tx(k.startMs);
                float x1 = tx(k.endMs());
                if (x >= x0 && x <= x1) return k;
            }
            return null;
        }

        private int findV1ClipAt(float x, float y) {
            int v1Row = trackRow(Project.TrackType.VIDEO);
            if (v1Row < 0) return -1;
            float rt = rowTopPx(v1Row), rb = rowBotPx(v1Row);
            if (y >= rt - 0.015f * H && y <= rb + 0.015f * H && y >= tracksTopPx()) {
                for (int i = 0; i < clips.size(); i++) {
                    float[] xs = clipX(i);
                    if (x >= xs[0] && x <= xs[1]) return i;
                }
            }
            return -1;
        }

        private void tapAt(float x, float y) {
            Project.Clip hitOverlay = findOverlayAt(x, y);
            if (hitOverlay != null) {
                sel = -1;
                selOverlay = hitOverlay;
                return;
            }
            sel = findV1ClipAt(x, y);
            selOverlay = null;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            sgd.onTouchEvent(e);
            if (sgd.isInProgress()) {
                mode = 0;
                dragTrackIdx = -1;
                return true;
            }

            int a = e.getActionMasked();
            float x = e.getX();
            float y = e.getY();

            if (a == MotionEvent.ACTION_DOWN) {
                dragTrackIdx = -1;
                dragV1Idx = -1;
                v1DragAccumMs = 0f;

                if (expanded) {
                    if (y < panelTop()) return false;
                    if (y < toolbarB()) {
                        mode = 0;
                        if (x < 0.10f * W) {
                            togglePlay();
                        } else if (selOverlay != null && x >= 0.76f * W && x <= 0.88f * W) {
                            deleteSelectedOverlay();
                        } else if (x > 0.90f * W) {
                            toggleExpand(false);
                        }
                        invalidate();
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

                    // Touch on left track badge in expanded view -> reorder track up/down
                    if (x >= VX0 * W && x <= (VX0 + 0.055f) * W && y >= tracksTopPx()) {
                        int r = rowAtY(y);
                        if (r >= 0) {
                            dragTrackIdx = r;
                            mode = 9;
                            return true;
                        }
                    }

                    mode = 4;
                } else {
                    if (y < TOP * H || x < VX0 * W || clips.isEmpty()) return false;
                    downX = x;
                    lastX = x;
                    downY = y;
                    lastY = y;
                    moved = false;
                    mode = 1;
                }

                float hit = 0.03f * W;
                int v1Row = trackRow(Project.TrackType.VIDEO);

                if (v1Row >= 0 && sel >= 0 && sel < clips.size()
                        && y >= rowTopPx(v1Row) - 0.02f * H && y <= rowBotPx(v1Row) + 0.02f * H
                        && y >= tracksTopPx()) {
                    float[] xs = clipX(sel);
                    if (Math.abs(downX - xs[0]) < hit) mode = 2;
                    else if (Math.abs(downX - xs[1]) < hit) mode = 3;
                }

                if (selOverlay != null) {
                    Project.TrackType st = findTrackOf(selOverlay);
                    int r = trackRow(st);
                    if (r >= 0 && y >= rowTopPx(r) && y <= rowBotPx(r) && y >= tracksTopPx()) {
                        float ox0 = tx(selOverlay.startMs);
                        float ox1 = tx(selOverlay.endMs());
                        if (Math.abs(downX - ox0) < hit) mode = 7;
                        else if (Math.abs(downX - ox1) < hit) mode = 8;
                        else if (downX > ox0 && downX < ox1) mode = 6;
                    }
                }

                // Allow dragging any V1 clip horizontally to reorder forward/backward
                int hitV1 = findV1ClipAt(downX, downY);
                if (mode != 2 && mode != 3 && hitV1 >= 0) {
                    sel = hitV1;
                    selOverlay = null;
                    dragV1Idx = hitV1;
                    mode = 6;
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
                if (Math.abs(x - downX) > 0.01f * W || Math.abs(y - downY) > 0.01f * W) moved = true;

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
                } else if (mode == 6 || mode == 7 || mode == 8) {
                    float dx = x - lastX;
                    lastX = x;
                    if (dragV1Idx >= 0 && mode == 6) {
                        reorderV1ClipByDrag(dx);
                    } else {
                        editOverlayBy(mode, Math.round(dx / ppm));
                    }
                } else if (mode == 9 && dragTrackIdx >= 0) {
                    int targetRow = rowAtY(y);
                    if (targetRow >= 0 && targetRow != dragTrackIdx) {
                        swapTrackOrder(dragTrackIdx, targetRow);
                        dragTrackIdx = targetRow;
                    }
                }
                invalidate();
                return true;

            } else if (a == MotionEvent.ACTION_UP) {
                if ((mode == 1 || mode == 4 || mode == 6) && !moved) tapAt(x, y);
                mode = 0;
                dragTrackIdx = -1;
                dragV1Idx = -1;
                v1DragAccumMs = 0f;
                invalidate();
                return true;
            }
            return true;
        }

        private void reorderV1ClipByDrag(float dx) {
            if (dragV1Idx < 0 || dragV1Idx >= clips.size()) return;
            v1DragAccumMs += dx / ppm;
            float thresholdMs = 250f;
            if (v1DragAccumMs > thresholdMs && dragV1Idx < clips.size() - 1) {
                int[] curClip = clips.remove(dragV1Idx);
                dragV1Idx++;
                clips.add(dragV1Idx, curClip);
                sel = dragV1Idx;
                cur = dragV1Idx;
                v1DragAccumMs = 0f;
                syncVideoTrack();
                setTimeline(clipStartTl(dragV1Idx));
            } else if (v1DragAccumMs < -thresholdMs && dragV1Idx > 0) {
                int[] curClip = clips.remove(dragV1Idx);
                dragV1Idx--;
                clips.add(dragV1Idx, curClip);
                sel = dragV1Idx;
                cur = dragV1Idx;
                v1DragAccumMs = 0f;
                syncVideoTrack();
                setTimeline(clipStartTl(dragV1Idx));
            }
        }
    }

    // ================= Track order helpers =================
    private Project.TrackType visibleTrackType(int rowIndex) {
        boolean e = tv != null && tv.expanded;
        List<Project.TrackType> order = new ArrayList<Project.TrackType>();
        for (Project.Track tr : project.tracks) {
            if (!e && (tr.type == Project.TrackType.OVERLAY || tr.type == Project.TrackType.EFFECT)) {
                continue;
            }
            order.add(tr.type);
        }
        if (rowIndex < 0 || rowIndex >= order.size()) return null;
        return order.get(rowIndex);
    }

    private String trackLabelFor(Project.TrackType t) {
        if (t == Project.TrackType.VIDEO) return "V1";
        if (t == Project.TrackType.OVERLAY) return "V2";
        if (t == Project.TrackType.AUDIO) return "A1";
        if (t == Project.TrackType.TEXT) return "T1";
        if (t == Project.TrackType.EFFECT) return "FX";
        return "";
    }

    private int badgeColorFor(Project.TrackType t) {
        if (t == Project.TrackType.VIDEO) return 0xFF00ACC1;
        if (t == Project.TrackType.OVERLAY) return 0xFF00897B;
        if (t == Project.TrackType.AUDIO) return 0xFFD81B60;
        if (t == Project.TrackType.TEXT) return 0xFF7CB342;
        return 0xFF8E24AA;
    }

    private void swapTrackOrder(int rowA, int rowB) {
        Project.TrackType ta = visibleTrackType(rowA);
        Project.TrackType tb = visibleTrackType(rowB);
        if (ta == null || tb == null || ta == tb) return;
        int idxA = -1, idxB = -1;
        for (int i = 0; i < project.tracks.size(); i++) {
            if (project.tracks.get(i).type == ta) idxA = i;
            if (project.tracks.get(i).type == tb) idxB = i;
        }
        if (idxA >= 0 && idxB >= 0) {
            Collections.swap(project.tracks, idxA, idxB);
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
        if (clips.isEmpty()) return 0;
        if (cur < 0) cur = 0;
        if (cur >= clips.size()) cur = clips.size() - 1;
        int[] c = clips.get(cur);
        int off = pos - c[0];
        if (off < 0) off = 0;
        if (off > c[1] - c[0]) off = c[1] - c[0];
        return clipStartTl(cur) + off;
    }

    private int srcPosAtPlayhead() {
        if (clips.isEmpty()) return 0;
        int[] c = clips.get(cur);
        int p = c[0] + (tlTime - clipStartTl(cur));
        if (p < c[0]) p = c[0];
        if (p > c[1]) p = c[1];
        return p;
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
                int targetSrc = clips.get(i)[0] + off;
                videoView.seekTo(targetSrc);
                break;
            }
            acc += len;
        }
        tlTime = t;
        heldTlTime = t;
        seekHoldUntilUptime = SystemClock.uptimeMillis() + 260L;
        updateOverlays();
    }

    private void trimBy(int mode, int dMs) {
        if (sel < 0 || sel >= clips.size()) return;
        int[] c = clips.get(sel);
        if (mode == 2) {
            int v = c[0] + dMs;
            if (v < 0) v = 0;
            if (v > c[1] - 300) v = c[1] - 300;
            c[0] = v;
            syncVideoTrack();
            setTimeline(clipStartTl(sel));
        } else {
            int v = c[1] + dMs;
            if (v > durationMs) v = durationMs;
            if (v < c[0] + 300) v = c[0] + 300;
            c[1] = v;
            syncVideoTrack();
            setTimeline(clipStartTl(sel) + (c[1] - c[0]));
        }
    }

    private void editOverlayBy(int mode, int dMs) {
        if (selOverlay == null) return;
        long total = totalMs();
        if (mode == 6) {
            long ns = selOverlay.startMs + dMs;
            if (ns < 0) ns = 0;
            if (ns + selOverlay.durationMs > total) {
                ns = Math.max(0, total - selOverlay.durationMs);
            }
            selOverlay.startMs = ns;
        } else if (mode == 7) {
            long maxStart = selOverlay.endMs() - 300L;
            long ns = selOverlay.startMs + dMs;
            if (ns < 0) ns = 0;
            if (ns > maxStart) ns = maxStart;
            long delta = ns - selOverlay.startMs;
            if (selOverlay.sourceDurMs > 0 && selOverlay.trimInMs + delta < 0) {
                delta = -selOverlay.trimInMs;
                ns = selOverlay.startMs + delta;
            }
            selOverlay.startMs = ns;
            selOverlay.durationMs -= delta;
            if (selOverlay.sourceDurMs > 0) selOverlay.trimInMs += delta;
        } else if (mode == 8) {
            long nd = selOverlay.durationMs + dMs;
            if (nd < 300L) nd = 300L;
            if (selOverlay.startMs + nd > total) nd = total - selOverlay.startMs;
            if (selOverlay.sourceDurMs > 0 && selOverlay.trimInMs + nd > selOverlay.sourceDurMs) {
                nd = selOverlay.sourceDurMs - selOverlay.trimInMs;
            }
            selOverlay.durationMs = Math.max(300L, nd);
        }
        Project.TrackType st = findTrackOf(selOverlay);
        if (st != null) project.getTrack(st).sortClips();
        updateOverlays();
    }

    private void deleteSelectedOverlay() {
        if (selOverlay == null) return;
        Project.TrackType st = findTrackOf(selOverlay);
        if (st != null) {
            project.getTrack(st).clips.remove(selOverlay);
        }
        selOverlay = null;
        updateOverlays();
        toast("Layer delete ho gaya");
    }

    private void updatePlayIcon() {
        if (playIcon == null || videoView == null) return;
        boolean pl = videoView.isPlaying();
        if (pl != lastPlaying) {
            lastPlaying = pl;
            playIcon.setImageResource(pl ? R.drawable.pause_icon : R.drawable.play_icon);
        }
    }

    private void updateTimeline() {
        updatePlayIcon();
        if (videoView == null || clips.isEmpty()) return;

        int total = totalMs();
        if (tlTime > total) tlTime = total;

        long now = SystemClock.uptimeMillis();
        if (now < seekHoldUntilUptime) {
            tlTime = heldTlTime;
        } else if (videoView.isPlaying()) {
            if (cur >= clips.size()) cur = clips.size() - 1;
            int pos = videoView.getCurrentPosition();
            int[] c = clips.get(cur);
            if (pos >= c[1]) {
                if (cur + 1 < clips.size()) {
                    cur++;
                    int nextStart = clips.get(cur)[0];
                    videoView.seekTo(nextStart);
                    tlTime = clipStartTl(cur);
                    heldTlTime = tlTime;
                    seekHoldUntilUptime = now + 220L;
                } else {
                    videoView.pause();
                    videoView.seekTo(c[1]);
                    tlTime = total;
                }
            } else {
                if (pos < c[0]) {
                    pos = c[0];
                    videoView.seekTo(c[0]);
                }
                tlTime = timelineMs(pos);
            }
        }

        syncMusic(videoView.isPlaying());
        updateOverlays();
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

    // ================= Project helpers =================
    private int trackRow(Project.TrackType t) {
        if (t == null) return -1;
        boolean e = tv != null && tv.expanded;
        int r = 0;
        for (Project.Track tr : project.tracks) {
            if (!e && (tr.type == Project.TrackType.OVERLAY || tr.type == Project.TrackType.EFFECT)) {
                continue;
            }
            if (tr.type == t) return r;
            r++;
        }
        return -1;
    }

    private Project.TrackType findTrackOf(Project.Clip target) {
        for (Project.Track tr : project.tracks) {
            if (tr.clips.contains(target)) return tr.type;
        }
        return null;
    }

    private void syncVideoTrack() {
        Project.Track vt = project.getTrack(Project.TrackType.VIDEO);
        if (vt == null) return;
        vt.clips.clear();
        int s = 0;
        for (int i = 0; i < clips.size(); i++) {
            int[] c = clips.get(i);
            int len = c[1] - c[0];
            Project.Clip k = new Project.Clip("Clip " + (i + 1),
                    videoUri == null ? null : videoUri.toString(), s, len);
            k.trimInMs = c[0];
            vt.clips.add(k);
            s += len;
        }
    }

    private Project.Clip musicClip() {
        Project.Track a = project.getTrack(Project.TrackType.AUDIO);
        return (a == null || a.clips.isEmpty()) ? null : a.clips.get(0);
    }

    private long getMediaDurationMs(Uri uri) {
        try {
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            r.setDataSource(this, uri);
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            r.release();
            return d == null ? 0 : Long.parseLong(d);
        } catch (Exception e) {
            return 0;
        }
    }

    private void addMusic(Uri uri) {
        long dur = getMediaDurationMs(uri);
        if (dur <= 0) {
            toast("Music read nahi hua");
            return;
        }
        audioUri = uri;
        long tlDur = clips.isEmpty() ? dur : Math.min(dur, totalMs());
        if (musicPlayer != null) {
            musicPlayer.release();
            musicPlayer = null;
        }
        musicReady = false;
        Project.Track a = project.getTrack(Project.TrackType.AUDIO);
        a.clips.clear();
        Project.Clip mc = new Project.Clip("Music", uri.toString(), 0, tlDur);
        mc.sourceDurMs = dur;
        a.addClip(mc);

        try {
            musicPlayer = new MediaPlayer();
            musicPlayer.setDataSource(this, uri);
            musicPlayer.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    musicReady = true;
                }
            });
            musicPlayer.prepareAsync();
        } catch (Exception e) {
            if (musicPlayer != null) {
                musicPlayer.release();
                musicPlayer = null;
            }
        }
        toast("Music add ho gaya");
        if (tv != null) tv.invalidate();
    }

    private void syncMusic(boolean playing) {
        if (musicPlayer == null || !musicReady) return;
        Project.Clip m = musicClip();
        try {
            long off = (m == null) ? -1 : tlTime - m.startMs;
            boolean inside = m != null && off >= 0 && off < m.durationMs;
            if (!playing || !inside) {
                if (musicPlayer.isPlaying()) musicPlayer.pause();
                return;
            }
            if (!musicPlayer.isPlaying()) {
                musicPlayer.seekTo((int) (off + m.trimInMs));
                musicPlayer.start();
            }
        } catch (IllegalStateException e) {
            // ignore
        }
    }

    private void syncSingleVideoLayer(VideoView view, Project.Clip clip,
                                      boolean isFirstSlot, boolean mainPlaying) {
        if (view == null) return;
        String currentUri = isFirstSlot ? activeLayerUri : activeLayer2Uri;
        boolean ready = isFirstSlot ? layerReady : layer2Ready;

        if (clip != null && clip.uri != null) {
            if (!clip.uri.equals(currentUri)) {
                if (isFirstSlot) {
                    activeLayerUri = clip.uri;
                    layerReady = false;
                } else {
                    activeLayer2Uri = clip.uri;
                    layer2Ready = false;
                }
                ready = false;
                view.setVideoURI(Uri.parse(clip.uri));
            }
            if (view.getVisibility() != View.VISIBLE) {
                view.setVisibility(View.VISIBLE);
            }
            if (ready) {
                int targetPos = (int) ((tlTime - clip.startMs) + clip.trimInMs);
                if (mainPlaying) {
                    if (!view.isPlaying()) {
                        view.seekTo(targetPos);
                        view.start();
                    }
                } else {
                    if (view.isPlaying()) view.pause();
                    view.seekTo(targetPos);
                }
            }
        } else {
            if (view.isPlaying()) view.pause();
            if (view.getVisibility() == View.VISIBLE) {
                view.setVisibility(View.GONE);
            }
        }
    }

    private void updateOverlays() {
        syncVideoTrack();
        boolean mainPlaying = videoView != null && videoView.isPlaying();

        // Pick up to 2 active video clips and 1 active image clip on OVERLAY track
        Project.Track ot = project.getTrack(Project.TrackType.OVERLAY);
        Project.Clip vid1 = null;
        Project.Clip vid2 = null;
        Project.Clip activeImgClip = null;
        if (ot != null) {
            for (Project.Clip k : ot.clips) {
                if (tlTime >= k.startMs && tlTime < k.endMs()) {
                    if (k.isImage) {
                        activeImgClip = k;
                    } else {
                        if (vid1 == null) vid1 = k;
                        else if (vid2 == null) vid2 = k;
                    }
                }
            }
        }

        syncSingleVideoLayer(layerVideo, vid1, true, mainPlaying);
        syncSingleVideoLayer(layerVideo2, vid2, false, mainPlaying);

        if (imageLayer != null) {
            if (activeImgClip != null && activeImgClip.uri != null) {
                if (!activeImgClip.uri.equals(activeImageUri)) {
                    activeImageUri = activeImgClip.uri;
                    imageLayer.setImageURI(Uri.parse(activeImageUri));
                }
                if (imageLayer.getVisibility() != View.VISIBLE) {
                    imageLayer.setVisibility(View.VISIBLE);
                }
            } else if (imageLayer.getVisibility() == View.VISIBLE) {
                imageLayer.setVisibility(View.GONE);
            }
        }

        if (textOverlay == null) return;
        Project.Track tt = project.getTrack(Project.TrackType.TEXT);
        String s = null;
        if (tt != null) {
            for (Project.Clip k : tt.clips) {
                if (tlTime >= k.startMs && tlTime < k.endMs()) s = k.text;
            }
        }
        if (s == null) {
            textOverlay.setVisibility(View.GONE);
        } else {
            textOverlay.setText(s);
            textOverlay.setVisibility(View.VISIBLE);
        }
    }

    private long layerLen() {
        long left = totalMs() - tlTime;
        return Math.max(500L, Math.min(3000L, left));
    }

    private void showTextDialog() {
        if (clips.isEmpty()) {
            toast("Pehle Media se main video add karo");
            return;
        }
        final EditText et = new EditText(this);
        et.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("Text")
                .setView(et)
                .setPositiveButton("Add", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        String s = et.getText().toString().trim();
                        if (s.length() == 0) return;
                        Project.Clip k = new Project.Clip("Text", null, tlTime, layerLen());
                        k.text = s;
                        project.getTrack(Project.TrackType.TEXT).addClip(k);
                        sel = -1;
                        selOverlay = k;
                        toast("Text add ho gaya");
                        tv.invalidate();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showEffectDialog() {
        if (clips.isEmpty()) {
            toast("Pehle Media se main video add karo");
            return;
        }
        final String[] items = {"Blur", "Black & White", "Vignette", "Glitch"};
        new AlertDialog.Builder(this)
                .setTitle("Effect")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        Project.Clip k = new Project.Clip("Effect", null, tlTime, layerLen());
                        k.effectName = items[which];
                        project.getTrack(Project.TrackType.EFFECT).addClip(k);
                        sel = -1;
                        selOverlay = k;
                        toast("Effect add ho gaya (expand karke dekho)");
                        tv.invalidate();
                    }
                })
                .show();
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
            syncVideoTrack();
            setTimeline(clipStartTl(cur));
            sel = cur;
            selOverlay = null;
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
            syncVideoTrack();
            sel = cur;
            selOverlay = null;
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
            selOverlay = null;
            syncVideoTrack();
            setTimeline(clipStartTl(cur));
            toast("Clip split ho gayi");
        } else {
            toast("Lal line ko clip ke beech me rakho");
        }
    }

    private void deleteClip() {
        if (selOverlay != null) {
            deleteSelectedOverlay();
            return;
        }
        if (clips.size() <= 1) {
            toast("Aakhri clip delete nahi hoti");
            return;
        }
        int idx = (sel >= 0 && sel < clips.size()) ? sel : cur;
        int startTl = clipStartTl(idx);
        clips.remove(idx);
        if (cur >= clips.size()) cur = clips.size() - 1;
        sel = -1;
        syncVideoTrack();
        setTimeline(startTl);
        toast("Clip delete ho gayi");
    }

    private void applyCanvas() {
        box.post(new Runnable() {
            @Override
            public void run() {
                int aw = box.getWidth(), ah = box.getHeight();
                if (aw == 0 || ah == 0) return;
                int w = aw;
                int h = Math.round(w / aspect);
                if (h > ah) {
                    h = ah;
                    w = Math.round(h * aspect);
                }
                canvas.setLayoutParams(new FrameLayout.LayoutParams(w, h, Gravity.CENTER));

                int pw = Math.round(w * 0.36f);
                int ph = Math.round(pw / aspect);

                FrameLayout.LayoutParams pp1 = new FrameLayout.LayoutParams(pw, ph,
                        Gravity.BOTTOM | Gravity.RIGHT);
                pp1.rightMargin = Math.round(w * 0.03f);
                pp1.bottomMargin = Math.round(h * 0.03f);
                layerVideo.setLayoutParams(pp1);

                FrameLayout.LayoutParams pp2 = new FrameLayout.LayoutParams(pw, ph,
                        Gravity.TOP | Gravity.RIGHT);
                pp2.rightMargin = Math.round(w * 0.03f);
                pp2.topMargin = Math.round(h * 0.03f);
                layerVideo2.setLayoutParams(pp2);
            }
        });
    }

    private void setAspect(float ratio) {
        aspect = ratio;
        if (aspectBtn != null) aspectBtn.setText(ratio > 1f ? "16:9" : "9:16");
        applyCanvas();
    }

    private void pickLayer(String type, int code) {
        if (clips.isEmpty()) {
            toast("Pehle Media se main video add karo");
            return;
        }
        pickFile(type, code);
    }

    private void pickFile(String type, int code) {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType(type);
        startActivityForResult(i, code);
    }

    private void togglePlay() {
        if (clips.isEmpty()) {
            toast("Pehle Media se video chuno");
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
            layerVideo.stopPlayback();
            layerVideo.setVisibility(View.GONE);
            layerVideo2.stopPlayback();
            layerVideo2.setVisibility(View.GONE);
            layerReady = false;
            layer2Ready = false;
            activeLayerUri = null;
            activeLayer2Uri = null;
            activeImageUri = null;
            project.getTrack(Project.TrackType.OVERLAY).clips.clear();

            clips.clear();
            frames.clear();
            frameTimes.clear();
            cur = 0;
            sel = -1;
            selOverlay = null;
            tlTime = 0;
            durationMs = 0;
            seekHoldUntilUptime = 0L;
            videoUri = data.getData();
            videoView.setVideoURI(data.getData());
            videoView.seekTo(1);
            loadThumbs(data.getData());
            toast("Video add ho gaya");

        } else if (requestCode == PICK_LAYER_VIDEO) {
            Uri u = data.getData();
            long srcDur = getMediaDurationMs(u);
            long left = Math.max(500L, totalMs() - tlTime);
            long dur = (srcDur > 0) ? Math.min(srcDur, left) : layerLen();

            int existingVidCount = 0;
            for (Project.Clip existing : project.getTrack(Project.TrackType.OVERLAY).clips) {
                if (!existing.isImage) existingVidCount++;
            }
            String label = existingVidCount == 0 ? "Video Layer 1" : "Video Layer 2";

            Project.Clip k = new Project.Clip(label, u.toString(), tlTime, dur);
            k.sourceDurMs = srcDur;
            k.isImage = false;
            project.getTrack(Project.TrackType.OVERLAY).addClip(k);

            sel = -1;
            selOverlay = k;
            updateOverlays();
            if (tv != null) tv.invalidate();
            toast(label + " add ho gayi");

        } else if (requestCode == PICK_AUDIO) {
            addMusic(data.getData());

        } else if (requestCode == PICK_IMAGE) {
            if (clips.isEmpty()) {
                toast("Pehle Media se main video add karo");
                return;
            }
            Uri u = data.getData();
            Project.Clip k = new Project.Clip("Image Layer", u.toString(), tlTime, layerLen());
            k.isImage = true;
            project.getTrack(Project.TrackType.OVERLAY).addClip(k);

            sel = -1;
            selOverlay = k;
            updateOverlays();
            if (tv != null) tv.invalidate();
            toast("Image layer add ho gayi");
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

    private void addIcon(int res, float cx, float cy) {
        ImageView iv = new ImageView(this);
        iv.setImageResource(res);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int s = (int) (0.024f * W);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(s, s);
        lp.leftMargin = (int) (cx * W - s / 2f);
        lp.topMargin = (int) (cy * H - s / 2f);
        overlay.addView(iv, lp);
    }

    private void place(View v, float l, float t, float r, float b) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                (int) ((r - l) * W), (int) ((b - t) * H));
        p.leftMargin = (int) (l * W);
        p.topMargin = (int) (t * H);
        overlay.addView(v, p);
    }

    private View btn(float l, float t, float r, float b, final Runnable action) {
        View v = new View(this);
        v.setClickable(true);
        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                action.run();
            }
        });
        place(v, l, t, r, b);
        allBtns.add(v);
        return v;
    }

    private void msg(final String text, float l, float t, float r, float b) {
        btn(l, t, r, b, new Runnable() {
            public void run() {
                toast(text);
            }
        });
    }

    private void goHome() {
        if (clips.isEmpty()) {
            openHome();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Home par jao?")
                .setMessage("Home par jaoge to ye project band ho jayega.")
                .setPositiveButton("Home", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        openHome();
                    }
                })
                .setNegativeButton("Rukho", null)
                .show();
    }

    private void openHome() {
        handler.removeCallbacks(ticker);
        videoView.stopPlayback();
        layerVideo.stopPlayback();
        layerVideo2.stopPlayback();
        Intent i = new Intent(this, HomeActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(i);
        finish();
    }

    @Override
    public void onBackPressed() {
        goHome();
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
