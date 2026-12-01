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

    // timeline start / end (fraction of screen width)
    private static final float BAR_L = 0.09f;
    private static final float BAR_R = 1.0f;

    // track rows (fraction of screen height)
    private static final float V1_T = 0.858f, V1_B = 0.904f;
    private static final float A1_T = 0.908f, A1_B = 0.954f;
    private static final float T1_T = 0.958f, T1_B = 0.998f;

    private FrameLayout overlay;
    private VideoView videoView;
    private ImageView imageLayer;
    private Uri audioUri;
    private int W, H;

    private int trimStart = 0;
    private int trimEnd = -1;
    private int durationMs = 0;

    private LinearLayout clipBar;
    private View dimLeft, dimRight, playhead;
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
        // ---- Video area (black box) ----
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
                updateDims();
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

        // ---- Video clip on V1 track ----
        clipBar = new LinearLayout(this);
        clipBar.setOrientation(LinearLayout.HORIZONTAL);
        clipBar.setBackgroundColor(0xFF17DCD3);
        clipBar.setVisibility(View.GONE);
        clipBar.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                if (durationMs > 0) {
                    float f = e.getX() / v.getWidth();
                    if (f < 0) f = 0;
                    if (f > 1) f = 1;
                    videoView.seekTo((int) (f * durationMs));
                }
                return true;
            }
        });
        place(clipBar, BAR_L, V1_T, BAR_R, V1_B);

        // dim parts removed by trim
        dimLeft = new View(this);
        dimLeft.setBackgroundColor(0xAA000000);
        place(dimLeft, BAR_L, V1_T, BAR_L, V1_B);
        dimRight = new View(this);
        dimRight.setBackgroundColor(0xAA000000);
        place(dimRight, BAR_R, V1_T, BAR_R, V1_B);

        // playhead
        playhead = new View(this);
        playhead.setBackgroundColor(0xFFD0182C);
        place(playhead, BAR_L, 0.844f, BAR_L + 0.003f, 1.0f);

        // ---- Left bar ----
        msg("Home", 0.012f, 0.006f, 0.066f, 0.123f);
        msg("Undo", 0.012f, 0.137f, 0.066f, 0.245f);
        msg("Redo", 0.012f, 0.278f, 0.066f, 0.403f);
        msg("Key frame", 0.012f, 0.429f, 0.066f, 0.616f);
        msg("Screenshot", 0.012f, 0.656f, 0.066f, 0.810f);

        // ---- Right panel row 1 ----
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

        // Row 2
        msg("Up 1", 0.726f, 0.154f, 0.849f, 0.251f);
        msg("Up 2", 0.852f, 0.154f, 0.979f, 0.251f);

        // Row 3
        msg("Pencil", 0.724f, 0.295f, 0.850f, 0.407f);
        msg("FX", 0.855f, 0.295f, 0.980f, 0.407f);

        // Row 4
        btn(0.727f, 0.447f, 0.852f, 0.576f, new Runnable() {
            public void run() { showLayerMenu(); }
        });
        msg("Mic", 0.858f, 0.447f, 0.980f, 0.576f);

        // Row 5
        msg("Text", 0.726f, 0.613f, 0.851f, 0.759f);
        btn(0.856f, 0.613f, 0.981f, 0.759f, new Runnable() {
            public void run() { togglePlay(); }
        });

        handler.post(ticker);
    }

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

    private String fmt(int ms) {
        if (ms < 0) ms = 0;
        return String.format(Locale.US, "%02d.%02d.%02d",
                ms / 60000, (ms / 1000) % 60, (ms % 1000) / 10);
    }

    // ---- Timeline updates ----
    private void updateTimeline() {
        if (videoView == null) return;
        int pos = videoView.getCurrentPosition();

        if (videoView.isPlaying() && trimEnd > 0 && pos >= trimEnd) {
            videoView.pause();
            videoView.seekTo(trimEnd);
            pos = trimEnd;
        }

        timeText.setText(fmt(pos));

        if (durationMs > 0) {
            float barW = (BAR_R - BAR_L) * W;
            float f = pos / (float) durationMs;
            if (f > 1) f = 1;
            playhead.setTranslationX(f * barW);
        }
    }

    private void updateDims() {
        if (durationMs <= 0) return;
        int end = trimEnd > 0 ? trimEnd : durationMs;
        float barW = (BAR_R - BAR_L) * W;

        FrameLayout.LayoutParams a = (FrameLayout.LayoutParams) dimLeft.getLayoutParams();
        a.width = (int) (barW * trimStart / durationMs);
        dimLeft.setLayoutParams(a);

        FrameLayout.LayoutParams b = (FrameLayout.LayoutParams) dimRight.getLayoutParams();
        b.leftMargin = (int) (BAR_L * W + barW * end / durationMs);
        b.width = (int) (barW * (durationMs - end) / durationMs);
        dimRight.setLayoutParams(b);

        endText.setText(fmt(end - trimStart));
    }

    private void loadThumbs(final Uri uri) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final ArrayList<Bitmap> list = new ArrayList<Bitmap>();
                try {
                    MediaMetadataRetriever r = new MediaMetadataRetriever();
                    r.setDataSource(MainActivity.this, uri);
                    String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                    long dur = Long.parseLong(d);
                    for (int i = 0; i < 6; i++) {
                        Bitmap bm = r.getFrameAtTime(dur * 1000L * i / 6L,
                                MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                        if (bm != null) list.add(bm);
                    }
                    r.release();
                } catch (Exception e) {
                    // ignore
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        clipBar.removeAllViews();
                        for (Bitmap bm : list) {
                            ImageView iv = new ImageView(MainActivity.this);
                            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                            iv.setImageBitmap(bm);
                            clipBar.addView(iv, new LinearLayout.LayoutParams(0,
                                    LinearLayout.LayoutParams.MATCH_PARENT, 1f));
                        }
                    }
                });
            }
        }).start();
    }

    // ---- Menus ----
    private void showTrimMenu() {
        if (durationMs <= 0) {
            Toast.makeText(this, "Pehle video chuno", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] items = {"Trim Start", "Trim End", "Split Clip"};
        new AlertDialog.Builder(this)
                .setTitle("Trim")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        int pos = videoView.getCurrentPosition();
                        if (which == 0) {
                            trimStart = pos;
                            updateDims();
                            Toast.makeText(MainActivity.this,
                                    "Start set", Toast.LENGTH_SHORT).show();
                        } else if (which == 1) {
                            trimEnd = pos;
                            updateDims();
                            Toast.makeText(MainActivity.this,
                                    "End set", Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(MainActivity.this,
                                    "Split Clip jaldi aayega", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .show();
    }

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
        if (durationMs <= 0) {
            Toast.makeText(this, "Pehle + se video chuno", Toast.LENGTH_SHORT).show();
            return;
        }
        if (videoView.isPlaying()) {
            videoView.pause();
        } else {
            int pos = videoView.getCurrentPosition();
            if (pos < trimStart || (trimEnd > 0 && pos >= trimEnd)) {
                videoView.seekTo(trimStart);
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
            trimStart = 0;
            trimEnd = -1;
            durationMs = 0;
            clipBar.removeAllViews();
            clipBar.setVisibility(View.VISIBLE);
            videoView.setVideoURI(data.getData());
            videoView.seekTo(1);
            loadThumbs(data.getData());
            Toast.makeText(this, "Video add ho gaya", Toast.LENGTH_SHORT).show();
        } else if (requestCode == PICK_AUDIO) {
            audioUri = data.getData();
            Toast.makeText(this, "Music add ho gaya", Toast.LENGTH_SHORT).show();
        } else if (requestCode == PICK_IMAGE) {
            imageLayer.setImageURI(data.getData());
            imageLayer.setVisibility(View.VISIBLE);
            Toast.makeText(this, "Image add ho gayi", Toast.LENGTH_SHORT).show();
        }
    }
}
