package com.classiceditor.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;

/**
 * Export screen. Background picture: res/drawable/export_ui.png
 * Left: scrollable resolution + fps pickers, EXPORT button.
 * Right: adjustable bitrate, estimated video size, scrollable list of exported videos.
 */
public class ExportActivity extends Activity {

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private static final String[] RES_LABELS = {"4K", "2K", "1080p", "480p"};
    private static final int[] RES_HEIGHTS = {2160, 1440, 1080, 480};
    private static final String[] FPS_LABELS = {"60", "30", "24"};
    private static final int[] FPS_VALUES = {60, 30, 24};
    private static final int MIN_MBPS = 1;
    private static final int MAX_MBPS = 50;

    private FrameLayout root;
    private int W, H;
    private long durationMs;
    private float aspect = 16f / 9f;
    private int mbps = 10;

    private TextView pill, sizeText;
    private SnapList resList, fpsList;
    private LinearLayout exportedCol;
    private final ArrayList<String> exportedNames = new ArrayList<String>();
    private final ArrayList<Uri> exportedUris = new ArrayList<Uri>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        durationMs = getIntent().getLongExtra("durationMs", 0L);
        aspect = getIntent().getFloatExtra("aspect", 16f / 9f);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        ImageView bg = new ImageView(this);
        bg.setImageResource(R.drawable.export_ui);
        bg.setScaleType(ImageView.ScaleType.FIT_XY);
        root.addView(bg, new FrameLayout.LayoutParams(MATCH, MATCH));
        setContentView(root);

        root.post(new Runnable() {
            @Override
            public void run() {
                W = root.getWidth();
                H = root.getHeight();
                build();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (exportedCol != null) refreshExported();
    }

    // ---------- helpers ----------
    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void place(View v, float l, float t, float r, float b) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Math.round((r - l) * W), Math.round((b - t) * H));
        lp.leftMargin = Math.round(l * W);
        lp.topMargin = Math.round(t * H);
        root.addView(v, lp);
    }

    private TextView label(String text, int color, int sp, int gravity) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setGravity(gravity);
        return t;
    }

    // ---------- UI ----------
    private void build() {
        // resolution picker (above the red line)
        int resItemH = Math.round(0.32f * H / 3f);
        resList = new SnapList(this, RES_LABELS, resItemH, false);
        place(resList, 0.03f, 0.03f, 0.33f, 0.35f);
        resList.select(2); // 1080p

        // fps picker (below the red line)
        int fpsItemH = Math.round(0.32f * H / 3f);
        fpsList = new SnapList(this, FPS_LABELS, fpsItemH, true);
        place(fpsList, 0.03f, 0.375f, 0.33f, 0.695f);
        fpsList.select(1); // 30 fps

        // EXPORT button
        TextView exportBtn = label("EXPORT", Color.WHITE, 18, Gravity.CENTER);
        exportBtn.setTypeface(Typeface.DEFAULT_BOLD);
        exportBtn.setClickable(true);
        exportBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { doExport(); }
        });
        place(exportBtn, 0.2625f, 0.730f, 0.3805f, 0.8035f);

        // Bit Rate label (on the light-gray box)
        TextView br = label("Bit Rate", 0xFF222222, 18, Gravity.CENTER);
        place(br, 0.474f, 0.0748f, 0.6266f, 0.1513f);

        // live "10 Mbps" pill
        pill = label(mbps + " Mbps", 0xFF1F90B5, 14, Gravity.CENTER);
        GradientDrawable pg = new GradientDrawable();
        pg.setColor(Color.WHITE);
        pg.setCornerRadius(dp(40));
        pill.setBackground(pg);
        place(pill, 0.671f, 0.0957f, 0.8055f, 0.1548f);

        // bitrate slider
        BitrateBar bar = new BitrateBar(this);
        place(bar, 0.4758f, 0.17f, 0.925f + 0.016f, 0.3035f);

        // video size estimate (after the baked "Video size:" text)
        sizeText = label("", Color.WHITE, 14, Gravity.CENTER_VERTICAL | Gravity.LEFT);
        sizeText.setTypeface(Typeface.DEFAULT, Typeface.ITALIC);
        place(sizeText, 0.572f, 0.352f, 0.88f, 0.415f);
        updateSize();

        // scrollable list of exported videos
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        exportedCol = new LinearLayout(this);
        exportedCol.setOrientation(LinearLayout.VERTICAL);
        sv.addView(exportedCol, new FrameLayout.LayoutParams(MATCH, WRAP));
        place(sv, 0.4829f, 0.5809f, 0.7469f, 0.935f);
        refreshExported();
    }

    private void updateSize() {
        if (durationMs <= 0) {
            sizeText.setText("--");
            return;
        }
        double sec = durationMs / 1000.0;
        double mb = (mbps + 0.128) * sec / 8.0; // video + ~128 kbps audio
        if (mb >= 1000) {
            sizeText.setText(String.format("%.2f GB", mb / 1000.0));
        } else {
            sizeText.setText(String.format("%.1f MB", mb));
        }
    }

    private void setMbps(int v) {
        mbps = v;
        pill.setText(v + " Mbps");
        updateSize();
    }

    // ---------- exported list ----------
    private void queryExported() {
        exportedNames.clear();
        exportedUris.clear();
        Cursor c = null;
        try {
            Uri collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
            c = getContentResolver().query(collection,
                    new String[]{MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME},
                    MediaStore.Video.Media.DISPLAY_NAME + " LIKE ?",
                    new String[]{"vidzok_%"},
                    MediaStore.Video.Media.DISPLAY_NAME + " DESC");
            if (c != null) {
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    exportedNames.add(c.getString(1));
                    exportedUris.add(ContentUris.withAppendedId(collection, id));
                }
            }
        } catch (Exception e) {
            // list khali rahegi
        } finally {
            if (c != null) c.close();
        }
    }

    private void refreshExported() {
        queryExported();
        exportedCol.removeAllViews();
        int barH = Math.round(0.0696f * H);
        if (exportedNames.isEmpty()) {
            exportedCol.addView(bar("Abhi koi video export nahi hui", -1), barParams(barH));
            return;
        }
        for (int i = 0; i < exportedNames.size(); i++) {
            exportedCol.addView(bar(exportedNames.get(i), i), barParams(barH));
        }
    }

    private LinearLayout.LayoutParams barParams(int barH) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, barH);
        lp.bottomMargin = barH; // bars ke beech utna hi gap jitna artwork me tha
        return lp;
    }

    private TextView bar(String text, final int index) {
        TextView t = label(text, Color.WHITE, 14, Gravity.CENTER_VERTICAL | Gravity.LEFT);
        t.setPadding(dp(10), 0, dp(10), 0);
        t.setSingleLine(true);
        t.setBackgroundColor(0xFF6B6E68);
        if (index >= 0) {
            t.setClickable(true);
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) { openVideo(exportedUris.get(index)); }
            });
        }
        return t;
    }

    private void openVideo(Uri uri) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "video/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Video kholne wala app nahi mila", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- export ----------
    private String nextName() {
        queryExported();
        int max = 0;
        for (String n : exportedNames) {
            if (n == null || !n.startsWith("vidzok_")) continue;
            int i = 7, v = 0;
            while (i < n.length() && Character.isDigit(n.charAt(i))) {
                v = v * 10 + (n.charAt(i) - '0');
                i++;
            }
            if (v > max) max = v;
        }
        return String.format("vidzok_%03d", max + 1);
    }

    private void doExport() {
        String name = nextName();
        int r = resList.getSelected();
        int f = fpsList.getSelected();
        startRender(name, RES_HEIGHTS[r], FPS_VALUES[f], mbps);
    }

    /**
     * Rendering engine yahan judega (Media3 Transformer). Abhi sirf chuni hui settings dikhata hai.
     * name = vidzok_001 (extension .mp4 baad me), height = 2160/1440/1080/480,
     * fps = 60/30/24, mbps = bitrate.
     */
    private void startRender(String name, int heightPx, int fps, int bitrateMbps) {
        Toast.makeText(this,
                name + " | " + RES_LABELS[resList.getSelected()] + " | " + fps + " fps | "
                        + bitrateMbps + " Mbps\n(rendering engine abhi juda nahi hai)",
                Toast.LENGTH_LONG).show();
    }

    // ---------- scrollable snapping picker ----------
    private class SnapList extends ScrollView {
        private final int itemH;
        private final ArrayList<TextView> items = new ArrayList<TextView>();
        private int selected = -1;
        private Runnable settle;

        SnapList(Context c, String[] labels, int itemH, boolean fps) {
            super(c);
            this.itemH = itemH;
            setVerticalScrollBarEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);

            LinearLayout col = new LinearLayout(c);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(new View(c), new LinearLayout.LayoutParams(1, itemH));
            for (int i = 0; i < labels.length; i++) {
                LinearLayout row = new LinearLayout(c);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(22), 0, 0, 0);
                TextView t = new TextView(c);
                t.setText(labels[i]);
                items.add(t);
                row.addView(t);
                if (fps) {
                    TextView f = new TextView(c);
                    f.setText("Fps");
                    f.setTextColor(0xAAFFFFFF);
                    f.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                    f.setPadding(dp(14), 0, 0, 0);
                    row.addView(f);
                }
                col.addView(row, new LinearLayout.LayoutParams(MATCH, itemH));
            }
            col.addView(new View(c), new LinearLayout.LayoutParams(1, itemH));
            addView(col, new FrameLayout.LayoutParams(MATCH, WRAP));
            style(0);
        }

        int getSelected() {
            return Math.max(0, selected);
        }

        void select(final int idx) {
            post(new Runnable() {
                @Override
                public void run() { scrollTo(0, idx * itemH); }
            });
        }

        private void style(int idx) {
            if (idx == selected) return;
            selected = idx;
            for (int i = 0; i < items.size(); i++) {
                TextView t = items.get(i);
                if (i == idx) {
                    t.setTextColor(0xFFFFFFFF);
                    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32);
                } else {
                    t.setTextColor(0x66FFFFFF);
                    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
                }
            }
        }

        private int indexFor(int y) {
            int idx = Math.round(y / (float) itemH);
            return Math.max(0, Math.min(items.size() - 1, idx));
        }

        @Override
        protected void onScrollChanged(int l, int t, int oldl, int oldt) {
            super.onScrollChanged(l, t, oldl, oldt);
            style(indexFor(t));
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            boolean r = super.onTouchEvent(e);
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) startSettle();
            return r;
        }

        private void startSettle() {
            if (settle != null) removeCallbacks(settle);
            settle = new Runnable() {
                int last = -1;

                @Override
                public void run() {
                    int y = getScrollY();
                    if (y == last) {
                        smoothScrollTo(0, indexFor(y) * itemH);
                    } else {
                        last = y;
                        postDelayed(this, 60);
                    }
                }
            };
            postDelayed(settle, 60);
        }
    }

    // ---------- adjustable bitrate slider (red triangle thumb) ----------
    private class BitrateBar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private float thumbW;
        private float thumbH;

        BitrateBar(Context c) {
            super(c);
            paint.setColor(0xFFE53935);
            paint.setStyle(Paint.Style.FILL);
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            thumbW = 0.016f * W;
            thumbH = 0.10f * H;
        }

        private float trackW() {
            return Math.max(1f, getWidth() - thumbW);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float frac = (mbps - MIN_MBPS) / (float) (MAX_MBPS - MIN_MBPS);
            float x = frac * trackW();
            float cy = getHeight() / 2f;
            path.reset();
            path.moveTo(x, cy - thumbH / 2f);
            path.lineTo(x, cy + thumbH / 2f);
            path.lineTo(x + thumbW, cy);
            path.close();
            canvas.drawPath(path, paint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
                float frac = (e.getX() - thumbW / 2f) / trackW();
                frac = Math.max(0f, Math.min(1f, frac));
                int v = MIN_MBPS + Math.round(frac * (MAX_MBPS - MIN_MBPS));
                if (v != mbps) {
                    setMbps(v);
                    invalidate();
                }
                return true;
            }
            return true;
        }
    }
}
