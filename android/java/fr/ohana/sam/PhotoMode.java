package fr.ohana.sam;

import android.app.Activity;
import android.content.ContentValues;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class PhotoMode {
    private static final int OFF = 0, ON = 2, REFUSED = 4;

    private final Activity activity;
    private final SurfaceView surface;
    private final Runnable closed;
    private final Look look;
    private final Handler main = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private View flash;
    private boolean live, over, saving;
    private float rise, zoom;

    private static native int nativeState();
    private static native void nativeHold(float rise, float zoom);

    PhotoMode(Activity activity, SurfaceView surface, Runnable closed) {
        this.activity = activity;
        this.surface = surface;
        this.closed = closed;
        look = new Look(activity);
        GameActivity.nativeStartPhoto();
        wait(0);
    }

    private void wait(int tries) {
        if (over) return;
        int state = nativeState();
        if (state == ON) { open(); return; }
        if (state == REFUSED || tries > 120) {
            say("Le mode photo marche en partie solo, à pied, hors des menus et des cinématiques");
            close();
            return;
        }
        main.postDelayed(() -> wait(tries + 1), 50);
    }

    private void say(String text) { Toast.makeText(activity, text, Toast.LENGTH_SHORT).show(); }

    private void open() {
        live = true;
        root = new FrameLayout(activity);
        root.setOnTouchListener((view, event) -> touch(event));
        LinearLayout bar = new LinearLayout(activity);
        bar.addView(look.button("Quitter", 15, Color.WHITE, Look.CARD, view -> close()));
        bar.addView(hold("Monter", 1, 0), gap());
        bar.addView(hold("Descendre", -1, 0), gap());
        bar.addView(hold("Zoom +", 0, 1), gap());
        bar.addView(hold("Zoom \u2212", 0, -1), gap());
        bar.addView(look.button("Prendre la photo", 15, Look.DEEP, Look.SUN, view -> capture()), gap());
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        place.topMargin = look.dp(10);
        root.addView(bar, place);
        TextView help = look.label("Côté gauche : se déplacer    Côté droit : regarder", 13, Color.WHITE, true);
        help.setShadowLayer(look.dp(3), 0, 0, Color.BLACK);
        FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bottom.bottomMargin = look.dp(12);
        root.addView(help, bottom);
        help.animate().alpha(0).setStartDelay(5000).setDuration(600).start();
        flash = new View(activity);
        flash.setBackgroundColor(Color.WHITE);
        flash.setAlpha(0);
        root.addView(flash, new FrameLayout.LayoutParams(-1, -1));
        activity.addContentView(root, new ViewGroup.LayoutParams(-1, -1));
        watch();
    }

    private View hold(String name, float up, float closer) {
        TextView button = look.button(name, 15, Color.WHITE, Look.CARD, view -> { });
        button.setOnTouchListener((view, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) { rise += up; zoom += closer; view.setPressed(true); }
            else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) { rise -= up; zoom -= closer; view.setPressed(false); }
            else return true;
            nativeHold(rise, zoom);
            return true;
        });
        return button;
    }

    private LinearLayout.LayoutParams gap() {
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-2, -2);
        place.leftMargin = look.dp(8);
        return place;
    }

    private void watch() {
        if (over) return;
        if (nativeState() != ON) close();
        else main.postDelayed(this::watch, 200);
    }

    void close() {
        if (over) return;
        over = true;
        live = false;
        nativeHold(0, 0);
        GameActivity.nativeTouch(false, 0, 0, 0);
        GameActivity.nativeEndPhoto();
        if (root != null) ((ViewGroup) root.getParent()).removeView(root);
        closed.run();
    }

    private int mover = -1, looker = -1;
    private float startX, startY, lastX, lastY;

    private boolean touch(MotionEvent event) {
        if (!live) return true;
        int action = event.getActionMasked(), index = event.getActionIndex(), id = event.getPointerId(index);
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            float x = event.getX(index), y = event.getY(index);
            if (x < root.getWidth() * .45f) { if (mover < 0) { mover = id; startX = x; startY = y; } }
            else if (looker < 0) { looker = id; lastX = x; lastY = y; }
        }
        boolean done = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL;
        if (done || action == MotionEvent.ACTION_POINTER_UP) {
            if (done || id == mover) { mover = -1; GameActivity.nativeTouch(true, 0, 0, 0); }
            if (done || id == looker) looker = -1;
        }
        for (int i = 0; i < event.getPointerCount(); ++i) {
            float x = event.getX(i), y = event.getY(i);
            if (event.getPointerId(i) == mover) {
                float dx = (x - startX) / look.dp(80), dy = (startY - y) / look.dp(80), length = Math.max(1, (float) Math.hypot(dx, dy));
                GameActivity.nativeTouch(true, 0, dx / length, dy / length);
            } else if (event.getPointerId(i) == looker) {
                GameActivity.nativeLook((x - lastX) / root.getHeight(), (y - lastY) / root.getHeight());
                lastX = x;
                lastY = y;
            }
        }
        return true;
    }

    boolean key(KeyEvent event) {
        int code = event.getKeyCode();
        boolean first = event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0, up = event.getAction() == KeyEvent.ACTION_UP;
        if (code == KeyEvent.KEYCODE_BUTTON_A) { if (first) capture(); return true; }
        if (code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_BUTTON_SELECT) { if (up) close(); return true; }
        return false;
    }

    private void capture() {
        if (!live || saving || surface.getWidth() == 0) return;
        saving = true;
        Bitmap picture = Bitmap.createBitmap(surface.getWidth(), surface.getHeight(), Bitmap.Config.ARGB_8888);
        try {
            PixelCopy.request(surface, picture, result -> {
                if (result != PixelCopy.SUCCESS) {
                    saving = false;
                    say("La photo n'a pas marché, réessaie");
                    return;
                }
                flash.setAlpha(.8f);
                flash.animate().alpha(0).setDuration(300).start();
                new Thread(() -> {
                    boolean saved = true;
                    try { save(picture); }
                    catch (Exception error) {
                        saved = false;
                        Log.e("OhanaSamPhoto", "Save failed", error);
                    }
                    boolean done = saved;
                    main.post(() -> {
                        saving = false;
                        if (!activity.isDestroyed()) say(done ? "Photo enregistrée dans ta galerie" : "Impossible d'enregistrer la photo");
                    });
                }).start();
            }, main);
        } catch (IllegalArgumentException error) {
            saving = false;
            say("La photo n'a pas marché, réessaie");
        }
    }

    private void save(Bitmap picture) throws IOException {
        picture.setHasAlpha(false);
        String name = "Ohana Sam " + new SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.ROOT).format(new Date()) + ".png";
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "image/png");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Ohana Sam");
        Uri uri = activity.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IOException("insert");
        try (OutputStream output = activity.getContentResolver().openOutputStream(uri)) {
            if (output == null) throw new IOException("open");
            write(picture, output);
        } catch (IOException error) {
            activity.getContentResolver().delete(uri, null, null);
            throw error;
        }
    }

    private static void write(Bitmap picture, OutputStream output) throws IOException {
        if (!picture.compress(Bitmap.CompressFormat.PNG, 100, output)) throw new IOException("compress");
    }
}
