package com.classiceditor.app;

import android.content.Context;
import android.graphics.Color;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

public class LayerPopup {

    public interface Listener {
        void onVideoLayer();
        void onImageLayer();
    }

    private static final String TAG = "layer_popup";

    private final Context context;
    private final FrameLayout overlay;
    private final int W, H;
    private final Listener listener;

    public LayerPopup(Context context, FrameLayout overlay, int W, int H, Listener listener) {
        this.context = context;
        this.overlay = overlay;
        this.W = W;
        this.H = H;
        this.listener = listener;
    }

    // Layer button dobara dabane par popup band ho jata hai
    public void show() {
        View old = overlay.findViewWithTag(TAG);
        if (old != null) {
            overlay.removeView(old);
            return;
        }

        final int pw = (int) (0.086f * W);
        final int ph = (int) (0.56f * H);

        final FrameLayout root = new FrameLayout(context);
        root.setTag(TAG);

        ImageView frame = new ImageView(context);
        frame.setImageResource(R.drawable.layer_popup_bg);
        frame.setScaleType(ImageView.ScaleType.FIT_XY);
        root.addView(frame, new FrameLayout.LayoutParams(pw, ph));

        root.addView(slot("Video", 0.135f, 1f, pw, ph, new Runnable() {
            public void run() { remove(root); listener.onVideoLayer(); }
        }));
        root.addView(slot("Image", 0.395f, 1f, pw, ph, new Runnable() {
            public void run() { remove(root); listener.onImageLayer(); }
        }));
        root.addView(slot("Soon", 0.656f, 0.4f, pw, ph, new Runnable() {
            public void run() {
                Toast.makeText(context, "Coming soon", Toast.LENGTH_SHORT).show();
            }
        }));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(pw, ph);
        lp.leftMargin = (int) (0.719f * W);
        lp.topMargin = 0;
        overlay.addView(root, lp);
        root.bringToFront();
    }

    private void remove(View v) {
        overlay.removeView(v);
    }

    private TextView slot(String text, float centerY, float alpha, int pw, int ph, final Runnable click) {
        TextView t = new TextView(context);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setAlpha(alpha);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 0.2f * pw);
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { click.run(); }
        });
        int sh = (int) (0.2f * ph);
        int sw = (int) (0.7f * pw);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(sw, sh);
        lp.leftMargin = (int) (0.574f * pw - sw / 2f);
        lp.topMargin = (int) (centerY * ph - sh / 2f);
        t.setLayoutParams(lp);
        return t;
    }
}
