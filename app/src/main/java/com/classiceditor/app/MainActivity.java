package com.classiceditor.app;

import android.app.Activity;
import android.content.Intent;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MenuItem;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.util.Locale;

public class MainActivity extends Activity {

    private static final int PICK_VIDEO = 10;
    private static final int PICK_AUDIO = 11;
    private static final int PICK_IMAGE = 12;

    private VideoView videoView;
    private ImageView imageLayer;
    private ImageButton btnPlay;
    private TextView timeText, endText;
    private Uri audioUri;
    private boolean lastPlaying = false;
    private int durationMs = 0;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateUi();
            handler.postDelayed(this, 100);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_editor);

        videoView = (VideoView) findViewById(R.id.videoView);
        imageLayer = (ImageView) findViewById(R.id.imageLayer);
        btnPlay = (ImageButton) findViewById(R.id.btnPlay);
        timeText = (TextView) findViewById(R.id.timeText);
        endText = (TextView) findViewById(R.id.endText);

        videoView.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer mp) {
                durationMs = mp.getDuration();
            }
        });

        findViewById(R.id.btnMedia).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showMediaMenu(v); }
        });
        findViewById(R.id.btnTrim).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showTrimMenu(v); }
        });
        findViewById(R.id.btnLayer).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showLayerMenu(v); }
        });
        findViewById(R.id.btnMusic).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { pickFile("audio/*", PICK_AUDIO); }
        });
        btnPlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { togglePlay(); }
        });

        msg(R.id.btnHome, "Home");
        msg(R.id.btnUndo, "Undo");
        msg(R.id.btnRedo, "Redo");
        msg(R.id.btnKeyframe, "Key frame");
        msg(R.id.btnScreenshot, "Screenshot");
        msg(R.id.btnExpand, "Timeline bada karna");
        msg(R.id.btnExport, "Export");
        msg(R.id.btnFx, "FX");
        msg(R.id.btnMic, "Mic");
        msg(R.id.btnText, "Text");
        msg(R.id.btnPencil, "Pencil");
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
    }

    private void msg(int id, final String text) {
        findViewById(id).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { toast(text); }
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

    private void updateUi() {
        timeText.setText(fmt(videoView.getCurrentPosition()));
        endText.setText(fmt(durationMs));
        boolean pl = videoView.isPlaying();
        if (pl != lastPlaying) {
            lastPlaying = pl;
            btnPlay.setImageResource(pl ? R.drawable.pause_icon : R.drawable.play_icon);
        }
    }

    private void togglePlay() {
        if (durationMs <= 0) {
            toast("Pehle + se video chuno");
            return;
        }
        if (videoView.isPlaying()) videoView.pause();
        else videoView.start();
    }

    // ---- menus (open right under the button) ----
    private void showMediaMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 1, 0, "Video");
        pm.getMenu().add(0, 2, 1, "Image");
        pm.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                if (item.getItemId() == 1) pickFile("video/*", PICK_VIDEO);
                else pickFile("image/*", PICK_IMAGE);
                return true;
            }
        });
        pm.show();
    }

    private void showLayerMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 1, 0, "Videos layer");
        pm.getMenu().add(0, 2, 1, "Images layer");
        pm.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                if (item.getItemId() == 1) pickFile("video/*", PICK_VIDEO);
                else pickFile("image/*", PICK_IMAGE);
                return true;
            }
        });
        pm.show();
    }

    private void showTrimMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 1, 0, "Trim Start");
        pm.getMenu().add(0, 2, 1, "Trim End");
        pm.getMenu().add(0, 3, 2, "Split Clip");
        pm.getMenu().add(0, 4, 3, "Delete Clip");
        pm.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                toast(item.getTitle() + " jaldi aayega");
                return true;
            }
        });
        pm.show();
    }

    private void pickFile(String type, int code) {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType(type);
        startActivityForResult(i, code);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;

        if (requestCode == PICK_VIDEO) {
            imageLayer.setVisibility(View.GONE);
            durationMs = 0;
            videoView.setVideoURI(data.getData());
            videoView.seekTo(1);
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
