package com.classiceditor.app;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int PICK_VIDEO = 10;
    private static final int PICK_AUDIO = 11;
    private VideoView videoView;
    private TextView clipLabel;
    private TextView videoClip;
    private TextView timeLabel;
    private int durationMs = 0;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            updateTime();
            handler.postDelayed(this, 250);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        buildUi();
    }

    @Override protected void onResume() {
        super.onResume();
        handler.post(ticker);
    }

    @Override protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
    }

    private int dp(float v) { return (int)(v * getResources().getDisplayMetrics().density + 0.5f); }

    private String fmt(int ms) {
        int s = ms / 1000;
        return String.format(Locale.US, "%02d:%02d", s / 60, s % 60);
    }

    private void updateTime() {
        if (videoView == null || timeLabel == null) return;
        timeLabel.setText(fmt(videoView.getCurrentPosition()) + " / " + fmt(durationMs));
    }

    private TextView text(String value, int size, int color) {
        TextView t = new TextView(this);
        t.setText(value); t.setTextSize(size); t.setTextColor(color);
        t.setGravity(Gravity.CENTER); return t;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private void addButton(LinearLayout parent, String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label); b.setTextSize(11); b.setAllCaps(false);
        b.setTextColor(Color.WHITE); b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(53,56,63)));
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(44), 1);
        p.setMargins(dp(3), dp(3), dp(3), dp(3));
        parent.addView(b, p);
    }

    private void buildUi() {
        LinearLayout root = column();
        root.setBackgroundColor(Color.rgb(16,17,20));
        setContentView(root);

        LinearLayout top = row(); top.setPadding(dp(10),0,dp(10),0);
        top.setBackgroundColor(Color.rgb(25,27,32));
        TextView brand = text("CLASSIC EDITOR", 16, Color.WHITE);
        brand.setTypeface(null, Typeface.BOLD);
        top.addView(brand, new LinearLayout.LayoutParams(0, dp(48), 1));
        top.addView(text("16:9  •  1080p workspace", 11, Color.LTGRAY),
            new LinearLayout.LayoutParams(-2, dp(48)));
        root.addView(top);

        LinearLayout work = row();
        LinearLayout.LayoutParams workP = new LinearLayout.LayoutParams(-1, 0, 6.2f);
        work.setPadding(dp(8), dp(8), dp(8), dp(4));
        root.addView(work, workP);

        LinearLayout tools = column();
        tools.setBackgroundColor(Color.rgb(25,27,32));
        tools.setPadding(dp(5),dp(5),dp(5),dp(5));
        work.addView(tools, new LinearLayout.LayoutParams(dp(105), -1));
        addButton(tools,"＋ Media",this::pickVideo);
        addButton(tools,"♪ Audio",this::pickAudio);
        addButton(tools,"T Text",()->toast("Text tool: coming in the next build"));
        addButton(tools,"✦ Effects",()->toast("Effects tool: coming in the next build"));
        addButton(tools,"Split",()->toast("Split: coming in the next build"));
        addButton(tools,"Trim",()->toast("Trim: coming in the next build"));

        LinearLayout previewCol = column();
        previewCol.setGravity(Gravity.CENTER);
        work.addView(previewCol, new LinearLayout.LayoutParams(0,-1,1));
        videoView = new VideoView(this);
        videoView.setBackgroundColor(Color.BLACK);
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(-1,0,1);
        vp.gravity = Gravity.CENTER;
        previewCol.addView(videoView, vp);
        clipLabel = text("Preview • Import a video to begin", 12, Color.LTGRAY);
        previewCol.addView(clipLabel, new LinearLayout.LayoutParams(-1,dp(28)));

        LinearLayout right = column();
        right.setGravity(Gravity.CENTER);
        right.setBackgroundColor(Color.rgb(25,27,32));
        work.addView(right, new LinearLayout.LayoutParams(dp(110),-1));
        addButton(right,"▶ Play",()-> { if(videoView.isPlaying()) videoView.pause(); else videoView.start(); });
        addButton(right,"Export",()->toast("Export pipeline will be added in the next build"));
        addButton(right,"Settings",()->toast("Project: 16:9 landscape"));

        LinearLayout timeline = column();
        timeline.setBackgroundColor(Color.rgb(24,26,31));
        timeline.setPadding(dp(8),dp(5),dp(8),dp(5));
        root.addView(timeline, new LinearLayout.LayoutParams(-1,0,3.8f));
        LinearLayout timeHead = row();
        timeHead.addView(text("TIMELINE",12,Color.WHITE), new LinearLayout.LayoutParams(0,dp(28),1));
        timeLabel = text("00:00 / 00:00",11,Color.LTGRAY);
        timeHead.addView(timeLabel);
        timeline.addView(timeHead);
        videoClip = addTrack(timeline,"VIDEO 1","#4D765F");
        videoClip.setSingleLine(true);
        videoClip.setEllipsize(TextUtils.TruncateAt.END);
        videoClip.setOnClickListener(v -> pickVideo());
        addTrack(timeline,"OVERLAY","#66528A");
        addTrack(timeline,"TEXT","#8B6840");
        addTrack(timeline,"AUDIO","#3D6D88");
    }

    private TextView addTrack(LinearLayout parent, String name, String color) {
        LinearLayout r = row();
        r.setPadding(0,dp(2),0,dp(2));
        TextView label = text(name,10,Color.LTGRAY);
        label.setBackgroundColor(Color.rgb(38,41,47));
        r.addView(label,new LinearLayout.LayoutParams(dp(82),dp(34)));
        TextView clip = text("＋  Add "+name.toLowerCase()+" clip",10,Color.WHITE);
        clip.setBackgroundColor(Color.parseColor(color));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0,dp(34),1);
        cp.setMargins(dp(5),0,0,0);
        r.addView(clip,cp);
        parent.addView(r);
        return clip;
    }

    private void pickVideo() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType("video/*"); i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(i,PICK_VIDEO);
    }

    private void pickAudio() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType("audio/*"); i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(i,PICK_AUDIO);
    }

    private String displayName(Uri uri) {
        String result = "Video";
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) result = c.getString(idx);
            }
        } catch (Exception e) { }
        return result;
    }

    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data) {
        super.onActivityResult(requestCode,resultCode,data);
        if(resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if(requestCode == PICK_VIDEO) {
            try {
                getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception e) { }
            final String name = displayName(uri);
            videoView.setOnPreparedListener(mp -> {
                mp.setLooping(false);
                durationMs = mp.getDuration();
                videoClip.setText("▶  " + name + "  •  " + fmt(durationMs));
                videoClip.setBackgroundColor(Color.rgb(95,163,126));
                clipLabel.setText("Video loaded • Tap Play");
                updateTime();
                toast("Video added to timeline");
            });
            videoView.setVideoURI(uri);
        } else if(requestCode == PICK_AUDIO) {
            Toast.makeText(this,"Audio selected. Timeline audio mixing is coming next.",Toast.LENGTH_LONG).show();
        }
    }

    private void toast(String s) { Toast.makeText(this,s,Toast.LENGTH_SHORT).show(); }
}
