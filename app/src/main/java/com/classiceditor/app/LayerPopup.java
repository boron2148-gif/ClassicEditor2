package com.classiceditor.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.PopupWindow;
import android.widget.Toast;

public class LayerPopup {

    public interface Listener {
        void onVideoLayer();
        void onImageLayer();
    }

    private final Context context;
    private final Listener listener;
    private PopupWindow popup;

    public LayerPopup(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
    }

    // Use when the button is drawn in code and has no View of its own.
    // parent = any view on screen (overlay), centerX/topY = button position in pixels
    public void showAt(View parent, int centerX, int topY) {
        if (popup != null && popup.isShowing()) {
            popup.dismiss();
            return;
        }

        View content = LayoutInflater.from(context).inflate(R.layout.popup_layer, null);

        content.findViewById(R.id.btnVideoLayer).setOnClickListener(v -> {
            listener.onVideoLayer();
            popup.dismiss();
        });

        content.findViewById(R.id.btnImageLayer).setOnClickListener(v -> {
            listener.onImageLayer();
            popup.dismiss();
        });

        content.findViewById(R.id.btnComingSoon).setOnClickListener(v ->
                Toast.makeText(context, "Coming soon", Toast.LENGTH_SHORT).show());

        popup = new PopupWindow(content,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);

        content.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int popupWidth = content.getMeasuredWidth();
        int popupHeight = content.getMeasuredHeight();

        int[] loc = new int[2];
        parent.getLocationOnScreen(loc);
        int x = loc[0] + centerX - popupWidth / 2;
        int y = loc[1] + topY - popupHeight;

        popup.showAtLocation(parent, android.view.Gravity.NO_GRAVITY, x, y);
    }

    public void show(View anchor) {
        int[] loc = new int[2];
        anchor.getLocationOnScreen(loc);
        showAt(anchor, anchor.getWidth() / 2, 0);
    }
}
