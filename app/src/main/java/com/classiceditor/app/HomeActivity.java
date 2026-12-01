package com.classiceditor.app;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.Toast;

public class HomeActivity extends Activity {

    private FrameLayout overlay;
    private int W, H;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        setContentView(R.layout.activity_home);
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
        // EDIT button (red circle)
        btn(0.047f, 0.325f, 0.356f, 0.900f, new Runnable() {
            public void run() {
                startActivity(new Intent(HomeActivity.this, MainActivity.class));
            }
        });

        // Project boxes
        project("Project 01", 0.436f, 0.245f, 0.977f, 0.423f);
        project("Project 02", 0.436f, 0.457f, 0.978f, 0.678f);
        project("Project 03", 0.437f, 0.716f, 0.977f, 0.972f);
    }

    private void project(final String name, float l, float t, float r, float b) {
        btn(l, t, r, b, new Runnable() {
            public void run() {
                Toast.makeText(HomeActivity.this, name + " jaldi aayega",
                        Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void btn(float l, float t, float r, float b, final Runnable action) {
        View v = new View(this);
        v.setClickable(true);
        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) { action.run(); }
        });
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                (int) ((r - l) * W), (int) ((b - t) * H));
        p.leftMargin = (int) (l * W);
        p.topMargin = (int) (t * H);
        overlay.addView(v, p);
    }
}
