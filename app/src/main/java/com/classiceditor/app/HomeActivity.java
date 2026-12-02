package com.classiceditor.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

public class HomeActivity extends Activity {

    private static final int GRAY = 0xFF676A64;
    private static final int PROJECT_COUNT = 10;

    private FrameLayout overlay;
    private int W, H;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_home);
        overlay = (FrameLayout) findViewById(R.id.overlay);
        overlay.post(new Runnable() {
            @Override
            public void run() {
                W = overlay.getWidth();
                H = overlay.getHeight();
                build();
            }
        });
    }

    private void build() {
        // ---- ZATT name (top left) ----
        TextView zatt = label("ZATT", 0.14f, Gravity.CENTER_VERTICAL | Gravity.LEFT);
        place(zatt, 0.030f, 0.010f, 0.420f, 0.180f);

        // ---- "Projects" text on the gray arrow bar ----
        TextView projects = label("Projects", 0.040f, Gravity.CENTER_VERTICAL | Gravity.LEFT);
        projects.setPadding((int) (0.015f * W), 0, 0, 0);
        place(projects, 0.4078f, 0.3400f, 0.6406f, 0.4165f);

        // ---- Start box ----
        TextView start = label("Start", 0.045f, Gravity.CENTER);
        start.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(HomeActivity.this, MainActivity.class));
            }
        });
        place(start, 0.1445f, 0.3217f, 0.2457f, 0.4539f);

        // ---- Scrollable project list (right side) ----
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFF000000);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));

        int rowH = (int) (0.088f * H);
        int gap = (int) (0.026f * H);
        for (int i = 1; i <= PROJECT_COUNT; i++) {
            final String name = String.format(Locale.US, "Project %02d", i);
            TextView row = label(name, 0.040f, Gravity.CENTER_VERTICAL | Gravity.LEFT);
            row.setBackgroundColor(GRAY);
            row.setPadding((int) (0.015f * W), 0, 0, 0);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Toast.makeText(HomeActivity.this, name + " - coming soon",
                            Toast.LENGTH_SHORT).show();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, rowH);
            lp.bottomMargin = gap;
            list.addView(row, lp);
        }
        place(sv, 0.7059f, 0.3500f, 0.9547f, 0.9400f);
    }

    // ---------- helpers ----------

    private TextView label(String text, float sizeFracOfH, int gravity) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(0xFFFFFFFF);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setSingleLine(true);
        t.setGravity(gravity);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizeFracOfH * H);
        return t;
    }

    private void place(View v, float l, float t, float r, float b) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                (int) ((r - l) * W), (int) ((b - t) * H));
        p.leftMargin = (int) (l * W);
        p.topMargin = (int) (t * H);
        overlay.addView(v, p);
    }
}
