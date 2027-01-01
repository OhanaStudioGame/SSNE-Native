package fr.ohana.sam;

import android.app.Activity;
import android.graphics.Canvas;
import android.hardware.input.InputManager;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;

final class TouchControls extends View implements InputManager.InputDeviceListener {
    private static final class Finger {
        final TouchLayout.Item item;
        float x, y;
        Finger(TouchLayout.Item item, float x, float y) { this.item = item; this.x = x; this.y = y; }
    }

    private final Runnable menu;
    private final InputManager input;
    private final float density = getResources().getDisplayMetrics().density;
    private final SparseArray<Finger> fingers = new SparseArray<>();
    private TouchLayout layout;
    private float size = 1;

    TouchControls(Activity activity, Runnable menu) {
        super(activity);
        this.menu = menu;
        input = activity.getSystemService(InputManager.class);
        setContentDescription("Commandes tactiles");
        reload();
    }

    void reload() {
        layout = new TouchLayout(getContext());
        setAlpha(TouchLayout.number(getContext(), "touch_opacity", 70, 15, 100) / 100f);
        size = TouchLayout.number(getContext(), "touch_size", 100, 80, 120) / 100f;
        arrange();
        showIfNeeded();
    }

    static boolean gamepad(InputDevice device) {
        if (device == null || device.isVirtual()) return false;
        int sources = device.getSources();
        return (sources & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
            || (sources & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
    }

    private void showIfNeeded() {
        boolean controller = false;
        for (int id : InputDevice.getDeviceIds()) controller |= gamepad(InputDevice.getDevice(id));
        if (controller) release();
        setVisibility(controller ? INVISIBLE : VISIBLE);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        input.registerInputDeviceListener(this, new Handler(Looper.getMainLooper()));
        requestApplyInsets();
    }
    @Override protected void onDetachedFromWindow() {
        input.unregisterInputDeviceListener(this);
        super.onDetachedFromWindow();
    }
    @Override public void onInputDeviceAdded(int id) { showIfNeeded(); }
    @Override public void onInputDeviceChanged(int id) { showIfNeeded(); }
    @Override public void onInputDeviceRemoved(int id) { showIfNeeded(); }

    @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
            insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
        arrange();
        return insets;
    }
    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        release();
        arrange();
    }
    private void arrange() {
        layout.place(getPaddingLeft(), getPaddingTop(), Math.max(1, getWidth() - getPaddingLeft() - getPaddingRight()),
            Math.max(1, getHeight() - getPaddingTop() - getPaddingBottom()), density, size);
        invalidate();
    }

    void release() {
        fingers.clear();
        GameActivity.nativeTouch(false, 0, 0, 0);
        invalidate();
    }

    private Finger holding(TouchLayout.Item item) {
        for (int i = 0; i < fingers.size(); ++i) if (fingers.valueAt(i).item == item) return fingers.valueAt(i);
        return null;
    }

    private static float reach(Finger finger, boolean vertical) {
        float dx = (finger.x - finger.item.px) / finger.item.radius, dy = (finger.item.py - finger.y) / finger.item.radius;
        float length = Math.max(1, (float) Math.hypot(dx, dy));
        return (vertical ? dy : dx) / length;
    }

    private void press(int pointer, float x, float y) {
        TouchLayout.Item item = layout.hit(x, y, 1.2f, false);
        if (item != null && item.kind == TouchLayout.MENU) { post(menu); return; }
        if (item != null && item.kind == TouchLayout.STICK && holding(item) != null) return;
        if (item == null && (!layout.freeCamera || x < getWidth() * .4f)) return;
        fingers.put(pointer, new Finger(item, x, y));
    }

    private static boolean looks(Finger finger) { return finger.item == null || finger.item.kind == TouchLayout.CAMERA || finger.item.bits == TouchLayout.R; }

    private void publish() {
        int bits = 0;
        float x = 0, y = 0;
        for (int i = 0; i < fingers.size(); ++i) {
            Finger finger = fingers.valueAt(i);
            if (finger.item == null) continue;
            if (finger.item.kind == TouchLayout.STICK) { x = reach(finger, false); y = reach(finger, true); }
            else if (finger.item.kind == TouchLayout.CROSS) bits |= TouchLayout.cross(finger.item, finger.x, finger.y);
            else bits |= finger.item.bits;
        }
        GameActivity.nativeTouch(true, bits, x, y);
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked(), index = event.getActionIndex();
        if (action == MotionEvent.ACTION_CANCEL) { release(); return true; }
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN)
            press(event.getPointerId(index), event.getX(index), event.getY(index));
        for (int i = 0; i < event.getPointerCount(); ++i) {
            Finger finger = fingers.get(event.getPointerId(i));
            if (finger == null) continue;
            float dx = event.getX(i) - finger.x, dy = event.getY(i) - finger.y;
            if (looks(finger) && (dx != 0 || dy != 0)) GameActivity.nativeLook(dx / getHeight(), dy / getHeight());
            finger.x = event.getX(i);
            finger.y = event.getY(i);
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) fingers.remove(event.getPointerId(index));
        publish();
        return true;
    }

    @Override protected void onDraw(Canvas canvas) {
        for (TouchLayout.Item item : layout.items) {
            if (!item.shown) continue;
            Finger finger = holding(item);
            boolean stick = finger != null && item.kind == TouchLayout.STICK;
            layout.draw(canvas, item, finger != null, stick ? reach(finger, false) : 0, stick ? reach(finger, true) : 0, density);
        }
    }
}
