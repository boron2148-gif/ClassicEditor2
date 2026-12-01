package com.classiceditor.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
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
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.util.ArrayList;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final int PICK_VIDEO = 10;
    private static final int PICK_AUDIO = 11;
    private static final int PICK_IMAGE = 12;

    private static final float BAR_L = 0.09f;
    private static final float BAR_R = 1.0f;

    private static final float V1_T = 0.858f, V1_B = 0.904f;
    private static final float A1_T = 0.908f, A1_B = 0.954f;
    private static final float T1_T = 0.958f, T1_B = 0.998f;

    private FrameLayout overlay;
    private VideoView videoView;
    private ImageView imageLayer;
    private Uri audioUri;
    private int W, H;

    // clips: each item = {startMs, endMs} of the source video
    private final ArrayList<int[]> clips = new ArrayList<int[]>();
    private int cur = 0;
    private int durationMs = 0;

    private final ArrayList<Bitmap> frames = new ArrayList<Bitmap>();
    private final ArrayList<Integer> frameTimes = new ArrayList<Integer>();

    private LinearLayout clipBar;
    private View playhead;
    private TextView timeText, endText;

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
                rebuildClips();
            }
        });

        imageLayer = new ImageView(this);
        imageLayer.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imageLayer.setVisibility(View.GONE);
        box.addView(imageLayer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        // ---- Time boxes ----
        timeText = makeText(0xFFCE1E2B, 0xFFFFFFFF, 0.784f, 0.844f);
        place(timeText, 0.346f, 0.784f, 0.480f, 0.844f);
        timeText.setText(fmt(0));

        endText = makeText(0xFFFF551B, 0xFF222222, 0.790f, 0.842f);
        place(endText, 0.885f, 0.790f, 0.985f, 0.842f);
        endText.setText(fmt(0));

        // ---- Track bars (empty) ----
        TextView v1 = makeTrack("V1", 0xFF17DCD3, 0xFF0B4F4C);
        place(v1, BAR_L, V1_T, BAR_R, V1_B);
        TextView a1 = makeTrack("A1", 0xFFF53658, 0xFFFFFFFF);
        place(a1, BAR_L, A1_T, BAR_R, A1_B);
        TextView t1 = makeTrack("T1   New text", 0xFFACC546, 0xFF3A4A12);
        place(t1, BAR_L, T1_T, BAR_R, T1_B);

        // ---- Video clips on V1 track ----
        clipBar = new LinearLayout(this);
        clipBar.setOrientation(LinearLayout.HORIZONTAL);
        clipBar.setVisibility(View.GONE);
        clipBar.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                if (clips.isEmpty()) return true;
                int total = totalMs();
                float f = e.getX() / v.getWidth();
                if (f < 0) f = 0;
                if (f > 1) f = 1;
                int t = (int) (f * total);
                int acc = 0;
                int idx = clips.size() - 1;
                int off = 0;
                for (int i = 0; i < clips.size(); i++) {
                    int len = clips.get(i)[1] - clips.get(i)[0];
                    if (t < acc + len || i == clips.size() - 1) {
                        idx = i;
                        off = t - acc;
                        if (off > len) off = len;
                        break;
                    }
                    acc += len;
                }
                if (off < 0) off = 0;
                boolean changed = (idx != cur);
                cur = idx;
                videoView.seekTo(clips.get(idx)[0] + off);
                if (changed) rebuildClips();
                return true;
            }
        });
        place(clipBar, BAR_L, V1_T, BAR_R, V1_B);

        // ---- Playhead ----
        playhead = new View(this);
        playhead.setBackgroundColor(0xFFD0182C);
        place(playhead, BAR_L, 0.844f, BAR_L + 0.003f, 1.0f);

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

    // ---------- helpers ----------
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

    private TextView makeTrack(String label, int bg, int fg) {
        TextView t = new TextView(this);
        t.setBackgroundColor(bg);
        t.setTextColor(fg);
        t.setText(label);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding((int) (0.01f * W), 0, 0, 0);
        t.setSingleLine(true);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 0.025f * H);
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
            public void run() {
                Toast.makeText(MainActivity.this, text, Toast.LENGTH_SHORT).show();
            }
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

    // ---------- clip math ----------
    private int totalMs() {
        int t = 0;
        for (int[] c : clips) t += c[1] - c[0];
        return t;
    }

    private int timelineMs(int pos) {
        int t = 0;
        for (int i = 0; i < cur && i < clips.size(); i++) {
            int[] c = clips.get(i);
            t += c[1] - c[0];
        }
        int[] c = clips.get(cur);
        int off = pos - c[0];
        if (off < 0) off = 0;
        if (off > c[1] - c[0]) off = c[1] - c[0];
        return t + off;
    }

    // ---------- timeline drawing ----------
    private void rebuildClips() {
        clipBar.removeAllViews();
        if (clips.isEmpty()) return;
        clipBar.setVisibility(View.VISIBLE);

        int gap = (int) (0.002f * W);
        int border = (int) (0.004f * W);

        for (int i = 0; i < clips.size(); i++) {
            int[] c = clips.get(i);
            boolean selected = (i == cur);

            FrameLayout seg = new FrameLayout(this);
            seg.setBackgroundColor(selected ? 0xFFFFFFFF : 0xFF17DCD3);
            int pad = selected ? border : 0;
            seg.setPadding(pad, pad, pad, pad);

            LinearLayout strip = new LinearLayout(this);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            strip.setBackgroundColor(0xFF17DCD3);

            ArrayList<Bitmap> use = new ArrayList<Bitmap>();
            for (int k = 0; k < frames.size(); k++) {
                int ft = frameTimes.get(k);
                if (ft >= c[0] && ft <= c[1]) use.add(frames.get(k));
            }
            if (use.isEmpty() && !frames.isEmpty()) {
                int best = 0;
                int bestDist = Integer.MAX_VALUE;
                for (int k = 0; k < frames.size(); k++) {
                    int d = Math.abs(frameTimes.get(k) - c[0]);
                    if (d < bestDist) {
                        bestDist = d;
                        best = k;
                    }
                }
                use.add(frames.get(best));
            }
            for (Bitmap bm : use) {
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setImageBitmap(bm);
                strip.addView(iv, new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.MATCH_PARENT, 1f));
            }
            seg.addView(strip, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));

            float weight = (float) Math.max(1, c[1] - c[0]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.MATCH_PARENT, weight);
            lp.leftMargin = gap;
            lp.rightMargin = gap;
            clipBar.addView(seg, lp);
        }
    }

    private void updateTimeline() {
        if (videoView == null || clips.isEmpty()) return;
        int pos = videoView.getCurrentPosition();
        int[] c = clips.get(cur);

        if (videoView.isPlaying()) {
            if (pos >= c[1]) {
                if (cur + 1 < clips.size()) {
                    cur++;
                    videoView.seekTo(clips.get(cur)[0]);
                    rebuildClips();
                } else {
                    videoView.pause();
                    videoView.seekTo(c[1]);
                }
            } else if (pos < c[0]) {
                videoView.seekTo(c[0]);
            }
        }

        c = clips.get(cur);
        if (pos < c[0]) pos = c[0];
        if (pos > c[1]) pos = c[1];

        int tl = timelineMs(pos);
        int total = totalMs();
        timeText.setText(fmt(tl));
        endText.setText(fmt(total));

        if (total > 0) {
            float barW = (BAR_R - BAR_L) * W;
            playhead.setTranslationX(barW * tl / (float) total);
        }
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
                    for (int i = 0; i < 12; i++) {
                        long ms = dur * i / 12L;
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
                        rebuildClips();
                    }
                });
            }
        }).start();
    }

    // ---------- Trim ----------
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
        int pos = videoView.getCurrentPosition();
        int[] c = clips.get(cur);
        if (pos >= c[0] && pos < c[1] - 200) {
            c[0] = pos;
            videoView.seekTo(pos);
            rebuildClips();
            toast("Start set");
        } else {
            toast("Lal line ko is clip ke andar rakho");
        }
    }

    private void trimEnd() {
        int pos = videoView.getCurrentPosition();
        int[] c = clips.get(cur);
        if (pos > c[0] + 200 && pos <= c[1]) {
            c[1] = pos;
            rebuildClips();
            toast("End set");
        } else {
            toast("Lal line ko is clip ke andar rakho");
        }
    }

    private void splitClip() {
        int pos = videoView.getCurrentPosition();
        int[] c = clips.get(cur);
        if (pos > c[0] + 200 && pos < c[1] - 200) {
            clips.add(cur + 1, new int[]{pos, c[1]});
            c[1] = pos;
            cur = cur + 1;
            rebuildClips();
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
        clips.remove(cur);
        if (cur >= clips.size()) cur = clips.size() - 1;
        videoView.seekTo(clips.get(cur)[0]);
        rebuildClips();
        toast("Clip delete ho gayi");
    }

    // ---------- Menus ----------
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
            int pos = videoView.getCurrentPosition();
            int[] c = clips.get(cur);
            if (pos >= c[1] - 50 && cur == clips.size() - 1) {
                cur = 0;
                c = clips.get(0);
                rebuildClips();
                videoView.seekTo(c[0]);
            } else if (pos < c[0] || pos >= c[1] - 50) {
                videoView.seekTo(c[0]);
            }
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
            durationMs = 0;
            clipBar.removeAllViews();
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
}
