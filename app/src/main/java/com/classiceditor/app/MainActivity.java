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

    private VideoView videoView;
    private ImageView imageLayer;
    private Uri audioUri;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_editor);

        FrameLayout preview = (FrameLayout) findViewById(R.id.previewArea);

        videoView = new VideoView(this);
        preview.addView(videoView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        imageLayer = new ImageView(this);
        imageLayer.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imageLayer.setVisibility(View.GONE);
        preview.addView(imageLayer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        click(R.id.btnAddMedia, new Runnable() {
            public void run() { pickFile("video/*", PICK_VIDEO); }
        });
        click(R.id.btnMusic, new Runnable() {
            public void run() { pickFile("audio/*", PICK_AUDIO); }
        });
        click(R.id.btnPlay, new Runnable() {
            public void run() { togglePlay(); }
        });
        click(R.id.btnLayer, new Runnable() {
            public void run() { showLayerMenu(); }
        });

        msg(R.id.btnHome, "Home");
        msg(R.id.btnUndo, "Undo");
        msg(R.id.btnRedo, "Redo");
        msg(R.id.btnKeyframe, "Key frame");
        msg(R.id.btnScreenshot, "Screenshot");
        msg(R.id.btnTrim, "Trim");
        msg(R.id.btnExport, "Export");
        msg(R.id.btnUp1, "Up 1");
        msg(R.id.btnUp2, "Up 2");
        msg(R.id.btnPencil, "Pencil");
        msg(R.id.btnFx, "FX");
        msg(R.id.btnMic, "Mic");
        msg(R.id.btnText, "Text");
    }

    private void showLayerMenu() {
        String[] items = {"Videos layer", "Images layer"};
        new AlertDialog.Builder(this)
                .setTitle("Layer")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            pickFile("video/*", PICK_VIDEO);
                        } else {
                            pickFile("image/*", PICK_IMAGE);
                        }
                    }
                })
                .show();
    }

    private void click(int id, final Runnable action) {
        findViewById(id).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { action.run(); }
        });
    }

    private void msg(int id, final String text) {
        click(id, new Runnable() {
            public void run() {
                Toast.makeText(MainActivity.this, text, Toast.LENGTH_SHORT).show();
            }
        });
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
        if (videoView.isPlaying()) {
            videoView.pause();
        } else {
            videoView.start();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;

        if (requestCode == PICK_VIDEO) {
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
