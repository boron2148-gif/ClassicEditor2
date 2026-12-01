package com.classiceditor.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.Toast;
import android.widget.VideoView;

public class MainActivity extends Activity {

    private static final int PICK_VIDEO = 10;
    private static final int PICK_AUDIO = 11;

    private VideoView videoView;
    private Uri audioUri;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_editor);

        FrameLayout preview = (FrameLayout) findViewById(R.id.previewArea);
        videoView = new VideoView(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT);
        preview.addView(videoView, lp);

        click(R.id.btnAddMedia, new Runnable() {
            public void run() { pickFile("video/*", PICK_VIDEO); }
        });
        click(R.id.btnMusic, new Runnable() {
            public void run() { pickFile("audio/*", PICK_AUDIO); }
        });
        click(R.id.btnPlay, new Runnable() {
            public void run() { togglePlay(); }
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
        msg(R.id.btnLayer, "Layer");
        msg(R.id.btnMic, "Mic");
        msg(R.id.btnText, "Text");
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
        }
    }
}
