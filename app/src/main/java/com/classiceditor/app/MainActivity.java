package com.classiceditor.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Toast;
import android.widget.VideoView;

public class MainActivity extends Activity {

    private static final int PICK_VIDEO = 10;
    private static final int PICK_AUDIO = 11;
    private static final int PICK_IMAGE = 12;

    private FrameLayout overlay;
    private VideoView videoView;
    private ImageView imageLayer;
    private Uri audioUri;
    private int W, H;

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

    private void build() {
        // Video area (black box in your design)
        FrameLayout box = new FrameLayout(this);
        place(box, 0.0756f, 0.0294f, 0.7037f, 0.6115f);

        videoView = new VideoView(this);
        FrameLayout.LayoutParams full = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT);
        box.addView(videoView, full);

        imageLayer = new ImageView(this);
        imageLayer.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imageLayer.setVisibility(View.GONE);
        box.addView(imageLayer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        // Left bar
        msg("Home", 0.003f, 0.005f, 0.060f, 0.113f);
        msg("Undo", 0.003f, 0.119f, 0.060f, 0.211f);
        msg("Redo", 0.003f, 0.235f, 0.060f, 0.339f);
        msg("Key frame", 0.003f, 0.358f, 0.060f, 0.511f);
        msg("Screenshot", 0.003f, 0.542f, 0.060f, 0.670f);

        // Right panel row 1
        btn(0.732f, 0.018f, 0.803f, 0.123f, new Runnable() {
            public void run() { showAddMenu(); }
        });
        msg("Trim", 0.810f, 0.018f, 0.864f, 0.123f);
        btn(0.870f, 0.018f, 0.934f, 0.123f, new Runnable() {
            public void run() { pickFile("audio/*", PICK_AUDIO); }
        });
        msg("Export", 0.939f, 0.018f, 0.998f, 0.123f);

        // Row 2
        msg("Up 1", 0.733f, 0.135f, 0.859f, 0.217f);
        msg("Up 2", 0.863f, 0.135f, 0.995f, 0.217f);

        // Row 3
        msg("Pencil", 0.732f, 0.250f, 0.862f, 0.343f);
        msg("FX", 0.866f, 0.250f, 0.995f, 0.343f);

        // Row 4
        btn(0.733f, 0.373f, 0.861f, 0.480f, new Runnable() {
            public void run() { showLayerMenu(); }
        });
        msg("Mic", 0.866f, 0.373f, 0.996f, 0.480f);

        // Row 5
        msg("Text", 0.733f, 0.505f, 0.861f, 0.630f);
        btn(0.866f, 0.505f, 0.996f, 0.630f, new Runnable() {
            public void run() { togglePlay(); }
        });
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
        if (videoView.getDuration() <= 0) {
            Toast.makeText(this, "Pehle + se video chuno", Toast.LENGTH_SHORT).show();
            return;
        }
        if (videoView.isPlaying()) videoView.pause();
        else videoView.start();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;

        if (requestCode == PICK_VIDEO) {
            imageLayer.setVisibility(View.GONE);
            videoView.setVideoURI(data.getData());
            videoView.seekTo(1);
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
