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

      public enum TrackType { VIDEO, AUDIO, TEXT, EFFECT }

      public static class Clip {
          public String name;        // "Clip 1", "Music" ...
          public String uri;         // media uri (text/effect me null)
          public long startMs;       // timeline par kahan se shuru
          public long durationMs;    // timeline par kitni der
          public long trimInMs;      // source media me kahan se kaatna shuru
          public String text;        // sirf TEXT layer ke liye
          public String effectName;  // sirf EFFECT layer ke liye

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
              Collections.sort(clips, new Comparator<Clip>() {
                  @Override
                  public int compare(Clip a, Clip b) {
                      return a.startMs < b.startMs ? -1 : (a.startMs > b.startMs ? 1 : 0);
                  }
              });
              return c;
          }

          /** Video track me naya clip pichle clip ke turant baad lagao. */
          public Clip appendClip(String name, String uri, long durationMs) {
              long start = clips.isEmpty() ? 0 : clips.get(clips.size() - 1).endMs();
              return addClip(new Clip(name, uri, start, durationMs));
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

      public long durationMs() {
          long end = 0;
          for (Track t : tracks) end = Math.max(end, t.endMs());
          return end;
      }

      /** Exactly tree wala sample: Clip 1 (0-5s), Clip 2 (5-10s), Music, Text, Effect. */
      public static Project createDefault(String clip1Uri, String clip2Uri, String musicUri) {
          Project p = new Project();

          Track video = p.addTrack("Video Track", TrackType.VIDEO);
          video.addClip(new Clip("Clip 1", clip1Uri, 0, 5000));
          video.addClip(new Clip("Clip 2", clip2Uri, 5000, 5000));

          Track audio = p.addTrack("Audio Track", TrackType.AUDIO);
          audio.addClip(new Clip("Music", musicUri, 0, 10000));

          p.addTrack("Text Layer", TrackType.TEXT);
          p.addTrack("Effect Layer", TrackType.EFFECT);
          return p;
      }
  }
  private static final int PICK_VIDEO = 10;
  private static final int PICK_AUDIO = 11;
  private static final int PICK_IMAGE = 12;
  private static final int PICK_LAYER_VIDEO = 13;
  // timeline layout (fractions of screen) - normal mode
  private static final float PH = 0.4555f;     // playhead x
  private static final float VX0 = 0.0742f;    // timeline left edge
  private static final float TOP = 0.652f;     // ruler top
  private static final float RULER_B = 0.700f; // ruler bottom
  private static final float V1_T = 0.710f, V1_B = 0.850f;
  private static final float A1_T = 0.860f, A1_B = 0.925f;
  private static final float T1_T = 0.935f, T1_B = 0.995f;
  private FrameLayout overlay;
  private FrameLayout box;
  private VideoView videoView;
  private FrameLayout canvas;      // 16:9 / 9:16 frame, always centered in box
  private VideoView layerVideo;    // overlay video layer (PIP)
  private boolean layerReady = false;
  private float aspect = 16f / 9f;
  private TextView aspectBtn;
  private ImageView imageLayer;
  private ImageView playIcon;
  private boolean lastPlaying = false;
  private Uri audioUri;
  private Uri videoUri;
  // Project -> Video Track / Audio Track / Text Layer / Effect Layer
  private final Project project = new Project();
  private MediaPlayer musicPlayer;
  private boolean musicReady = false;
  private TextView textOverlay;
  private int W, H;
  // clips: {srcStartMs, srcEndMs}
private final ArrayList<int[]> clips = new ArrayList<int[]>();
private int cur = 0;       // clip under playhead
private int sel = -1;      // selected clip (yellow handles)
private int durationMs = 0;
private int tlTime = 0; // playhead position on timeline (ms)
private float ppm;         // pixels per millisecond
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
     project.addTrack("Video Track", Project.TrackType.VIDEO);
     project.addTrack("Audio Track", Project.TrackType.AUDIO);
     project.addTrack("Text Layer", Project.TrackType.TEXT);
     project.addTrack("Effect Layer", Project.TrackType.EFFECT);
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
    if (musicPlayer != null) { musicPlayer.release(); musicPlayer = null; }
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
          tlTime = 0;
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
// ---- Aspect toggle (16:9 <-> 9:16) ----
aspectBtn = makeText(0xAA000000, 0xFFFFFFFF, 0.01f, 0.06f);
place(aspectBtn, 0.155f, 0.01f, 0.215f, 0.06f);
aspectBtn.setText("16:9");
aspectBtn.setOnClickListener(new View.OnClickListener() {
    @Override
    public void onClick(View v) { setAspect(aspect > 1f ? 9f / 16f : 16f / 9f); }
});
// ---- Time boxes (on the red pill and the gray pill) ----
timeText = makeText(0xFFB71C1C, 0xFFFFFFFF, 0.598f, 0.632f);
place(timeText, 0.410f, 0.598f, 0.500f, 0.632f);
timeText.setText(fmt(0));
endText = makeText(0xFF696C66, 0xFFFFFFFF, 0.610f, 0.645f);
place(endText, 0.890f, 0.610f, 0.978f, 0.645f);
endText.setText(fmt(0));
// ---- Expand button (6th box in left bar) ----
expandBtn = new TextView(this);
expandBtn.setText("▲");
expandBtn.setTextColor(0xFFFFFFFF);
expandBtn.setGravity(Gravity.CENTER);
expandBtn.setTextSize(TypedValue.COMPLEX_UNIT_PX, 0.06f * H);
expandBtn.setOnClickListener(new View.OnClickListener() {
      @Override
      public void onClick(View v) { toggleExpand(true); }
});
place(expandBtn, 0.029f, 0.8626f, 0.0695f, 0.998f);
allBtns.add(expandBtn);
// ---- Left bar ----
btn(0.029f, 0.000f, 0.0695f, 0.153f, new Runnable() {
    public void run() { goHome(); }
});
        // ---- Home icon (small, white) on the Home box ----
        ImageView homeIcon = new ImageView(this);
        homeIcon.setImageResource(R.drawable.home_icon);
        homeIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int hs = (int) (0.024f * W);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(hs, hs);
        hl.leftMargin = (int) (0.04925f * W - hs / 2f);
        hl.topMargin = (int) (0.0765f * H - hs / 2f);
        overlay.addView(homeIcon, hl);
        // ---- Left bar icons (Undo, Redo, Key frame, Screenshot) ----
        addIcon(R.drawable.undo_icon, 0.04925f, 0.2445f);
        addIcon(R.drawable.redo_icon, 0.04925f, 0.4155f);
        addIcon(R.drawable.keyframe_icon, 0.04925f, 0.5915f);
        addIcon(R.drawable.screenshot_icon, 0.04925f, 0.7625f);
msg("Undo", 0.029f, 0.172f, 0.0695f, 0.317f);
msg("Redo", 0.029f, 0.337f, 0.0695f, 0.494f);
msg("Key frame", 0.029f, 0.517f, 0.0695f, 0.666f);
msg("Screenshot", 0.029f, 0.689f, 0.0695f, 0.836f);
// ---- Right panel: top grid ----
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
// ---- Right panel: lower block ----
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
// ---- Play / Pause icon (on the round button) ----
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
              FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams)
box.getLayoutParams();
              lp.height = (int) ((e ? 0.42f : 0.578f) * H);
              box.setLayoutParams(lp);
              for (View v : allBtns) {
                  FrameLayout.LayoutParams q = (FrameLayout.LayoutParams)
v.getLayoutParams();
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
private float tracksTopPx() { return expanded ? 0.56f * H : 0.705f * H; }
private int rowCount() { return expanded ? 6 : 3; }
private float rowHPx() {
    return expanded ? 0.12f * H * rowScale : (V1_B - V1_T) * H;
}
private float rowH(int i) {
    return rowHPx() * ((expanded && i == 0) ? 1.5f : 1f);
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
float rl = expanded ? 0 : vx0;
c.save();
c.clipRect(rl, rulerTopPx(), W, rulerBotPx());
p.setStyle(Paint.Style.FILL);
p.setColor(expanded ? 0xFF4C5EA8 : 0xFF1E1E1E);
c.drawRect(rl, rulerTopPx(), W, rulerBotPx(), p);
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
     int[] colE = {0xFFBFEFEC, 0xFFBFEFEC, 0xFFF5C3CD, 0xFFF5C3CD,
0xFFDCE7B0, 0xFFDCE7B0};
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
// Audio / Text / Effect tracks from Project
drawBars(c, Project.TrackType.AUDIO, 0xFFC2185B);
drawBars(c, Project.TrackType.TEXT, 0xFF558B2F);
drawBars(c, Project.TrackType.EFFECT, 0xFF7B1FA2);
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
    float pt = expanded ? toolbarB() : 0.637f * H;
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
private void drawBars(Canvas c, Project.TrackType type, int color) {
    int row = trackRow(type);
    if (row < 0) return;
    Project.Track tr = project.getTrack(type);
    if (tr == null) return;
    float t = rowTopPx(row), b = rowBotPx(row);
    float pad = 0.1f * (b - t);
    for (Project.Clip k : tr.clips) {
        float x0 = tx(k.startMs);
        float x1 = tx(k.endMs());
        if (x1 < 0 || x0 > W) continue;
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawRect(x0, t + pad, x1, b - pad, p);
        String label = k.name;
        if (type == Project.TrackType.TEXT && k.text != null) label = k.text;
        if (type == Project.TrackType.EFFECT && k.effectName != null) label = k.effectName;
        c.save();
        c.clipRect(x0, t, x1, b);
        p.setColor(0xFFFFFFFF);
        p.setTextSize(0.026f * H);
        c.drawText(label, x0 + 0.006f * W, (t + b) / 2f + 0.009f * H, p);
        c.restore();
    }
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
      if (y < TOP * H || x < VX0 * W || clips.isEmpty()) return false;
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
    if (layerVideo != null && layerReady && !videoView.isPlaying()) layerVideo.seekTo(t);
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
private void updatePlayIcon() {
    if (playIcon == null || videoView == null) return;
    boolean pl = videoView.isPlaying();
    if (pl != lastPlaying) {
        lastPlaying = pl;
        if (layerVideo != null && layerReady) {
            if (pl) { layerVideo.seekTo(tlTime); layerVideo.start(); }
            else layerVideo.pause();
        }
          playIcon.setImageResource(pl ? R.drawable.pause_icon :
R.drawable.play_icon);
      }
  }
  private void updateTimeline() {
      updatePlayIcon();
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
               String d =
r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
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
    boolean e = tv != null && tv.expanded;
    if (t == Project.TrackType.VIDEO) return 0;
    if (t == Project.TrackType.AUDIO) return e ? 2 : 1;
    if (t == Project.TrackType.TEXT) return e ? 4 : 2;
    return e ? 5 : -1; // effect row sirf expanded view me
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
private void addMusic(Uri uri) {
    long dur = 0;
    try {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        r.setDataSource(this, uri);
        dur = Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
        r.release();
    } catch (Exception e) {
        dur = 0;
    }
    if (dur <= 0) { toast("Music read nahi hua"); return; }
    audioUri = uri;
    if (!clips.isEmpty()) dur = Math.min(dur, totalMs());
    if (musicPlayer != null) { musicPlayer.release(); musicPlayer = null; }
    musicReady = false;
    Project.Track a = project.getTrack(Project.TrackType.AUDIO);
    a.clips.clear();
    a.addClip(new Project.Clip("Music", uri.toString(), 0, dur));
    try {
        musicPlayer = new MediaPlayer();
        musicPlayer.setDataSource(this, uri);
        musicPlayer.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer mp) { musicReady = true; }
        });
        musicPlayer.prepareAsync();
    } catch (Exception e) {
        if (musicPlayer != null) { musicPlayer.release(); musicPlayer = null; }
    }
    toast("Music add ho gaya");
    if (tv != null) tv.invalidate();
}
// music video ke saath chale: playhead clip ke andar ho to start, bahar ho ya pause ho to pause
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
        // player abhi ready nahi
    }
}
private void updateOverlays() {
    syncVideoTrack();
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
    if (clips.isEmpty()) { toast("Pehle Media se main video add karo"); return; }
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
                toast("Text add ho gaya");
                tv.invalidate();
            }
        })
        .setNegativeButton("Cancel", null)
        .show();
}
private void showEffectDialog() {
    if (clips.isEmpty()) { toast("Pehle Media se main video add karo"); return; }
    final String[] items = {"Blur", "Black & White", "Vignette", "Glitch"};
    new AlertDialog.Builder(this)
        .setTitle("Effect")
        .setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                Project.Clip k = new Project.Clip("Effect", null, tlTime, layerLen());
                k.effectName = items[which];
                project.getTrack(Project.TrackType.EFFECT).addClip(k);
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
private void applyCanvas() {
    box.post(new Runnable() {
        @Override
        public void run() {
            int aw = box.getWidth(), ah = box.getHeight();
            if (aw == 0 || ah == 0) return;
            int w = aw;
            int h = Math.round(w / aspect);
            if (h > ah) { h = ah; w = Math.round(h * aspect); }
            canvas.setLayoutParams(new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
            int pw = Math.round(w * 0.38f);
            int ph = Math.round(pw / aspect);
            FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(pw, ph,
                    Gravity.BOTTOM | Gravity.RIGHT);
            pp.rightMargin = Math.round(w * 0.03f);
            pp.bottomMargin = Math.round(h * 0.03f);
            layerVideo.setLayoutParams(pp);
        }
    });
}
private void setAspect(float ratio) {
    aspect = ratio;
    if (aspectBtn != null) aspectBtn.setText(ratio > 1f ? "16:9" : "9:16");
    applyCanvas();
}
// overlay layers (Layer button) need the main video from Media first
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
        layerReady = false;
        clips.clear();
        frames.clear();
        frameTimes.clear();
        cur = 0;
        sel = -1;
        tlTime = 0;
        durationMs = 0;
        videoUri = data.getData();
        videoView.setVideoURI(data.getData());
        videoView.seekTo(1);
        loadThumbs(data.getData());
        toast("Video add ho gaya");
    } else if (requestCode == PICK_LAYER_VIDEO) {
        layerReady = false;
        layerVideo.setVisibility(View.VISIBLE);
        layerVideo.setVideoURI(data.getData());
        toast("Video layer add ho gayi");
    } else if (requestCode == PICK_AUDIO) {
        addMusic(data.getData());
        
    } else if (requestCode == PICK_IMAGE) {
        if (clips.isEmpty()) { toast("Pehle Media se main video add karo"); return; }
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
          public void onClick(View view) { action.run(); }
    });
    place(v, l, t, r, b);
    allBtns.add(v);
    return v;
}
private void msg(final String text, float l, float t, float r, float b) {
    btn(l, t, r, b, new Runnable() {
          public void run() { toast(text); }
    });
}
private void goHome() {
    if (clips.isEmpty()) { openHome(); return; }
    new AlertDialog.Builder(this)
        .setTitle("Home par jao?")
        .setMessage("Home par jaoge to ye project band ho jayega.")
        .setPositiveButton("Home", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) { openHome(); }
        })
        .setNegativeButton("Rukho", null)
        .show();
}
private void openHome() {
    handler.removeCallbacks(ticker);
    videoView.stopPlayback();
    layerVideo.stopPlayback();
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

