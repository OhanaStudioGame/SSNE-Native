package fr.ohana.sam;

import android.app.AlertDialog;
import android.os.Bundle;
import android.view.Display;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.view.WindowManager;
import java.io.File;
import org.libsdl.app.SDLActivity;

public final class GameActivity extends SDLActivity {
    private static final int SAVE = 1, LOAD = 2, QUIT = 3;

    private TouchControls touch;
    private Gyro gyro;
    private Vibration vibration;
    private Look look;
    private AlertDialog menu;
    private boolean ready, away;

    static native void nativeTouch(boolean present, int buttons, float x, float y);
    static native void nativeLook(float dx, float dy);
    static native void nativeAim(float yaw, float pitch);
    static native boolean nativeMotor();
    static native void nativeCommand(int command);
    static native void nativePaused(boolean paused);

    @Override protected String[] getLibraries() { return new String[] {"main"}; }
    @Override protected String[] getArguments() {
        return new String[] {"--base", getFilesDir().getPath(), "--data", Disc.data(this).getPath(), "--game", Disc.code(this).getPath(),
            "--counter", String.valueOf(TouchLayout.number(this, "counter", 1, 0, 1)),
            "--smooth", String.valueOf(TouchLayout.number(this, "smooth", 1, 0, 3)),
            "--scale", LauncherActivity.SCALES[LauncherActivity.scale(this)]};
    }

    @Override protected void onCreate(Bundle state) {
        try {
            android.system.Os.setenv("SSNE_LANGUAGE", "2", true);
            android.system.Os.setenv("TMPDIR", getCacheDir().getPath(), true);
        } catch (android.system.ErrnoException error) { android.util.Log.w("OhanaSam", "environment", error); }
        new File(getFilesDir(), "saves").mkdirs();
        super.onCreate(state);
        look = new Look(this);
        look.edges();
        calmDisplay();
        if (mBrokenLibraries) return;
        ready = true;
        touch = new TouchControls(this, this::openMenu);
        addContentView(touch, new ViewGroup.LayoutParams(-1, -1));
        gyro = new Gyro(this);
        vibration = new Vibration();
    }

    private void calmDisplay() {
        Display display = getWindowManager().getDefaultDisplay();
        Display.Mode now = display.getMode(), best = null;
        for (Display.Mode mode : display.getSupportedModes())
            if (mode.getPhysicalWidth() == now.getPhysicalWidth() && mode.getPhysicalHeight() == now.getPhysicalHeight()
                && Math.abs(mode.getRefreshRate() - 60) < 1.5f) best = mode;
        if (best == null) return;
        WindowManager.LayoutParams window = getWindow().getAttributes();
        window.preferredDisplayModeId = best.getModeId();
        getWindow().setAttributes(window);
    }

    private void openMenu() {
        if (!ready || menu != null || isFinishing()) return;
        touch.release();
        nativePaused(true);
        menu = new AlertDialog.Builder(this).setTitle("Pause")
            .setItems(new String[] {"Reprendre", "Sauvegarde rapide", "Charger la sauvegarde rapide",
                "Placer les boutons", "Quitter le jeu"}, (dialog, choice) -> {
                if (choice == 1) nativeCommand(SAVE);
                else if (choice == 2) nativeCommand(LOAD);
                else if (choice == 3) startActivity(new android.content.Intent(this, ControlsActivity.class).putExtra(ControlsActivity.OVER_GAME, true));
                else if (choice == 4) nativeCommand(QUIT);
            }).create();
        menu.setOnDismissListener(dialog -> {
            menu = null;
            if (!away) nativePaused(false);
            look.immersive();
        });
        menu.show();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_BUTTON_SELECT) {
            if (event.getAction() == KeyEvent.ACTION_UP) openMenu();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override protected void onResume() {
        super.onResume();
        away = false;
        if (!ready) return;
        if (menu == null) nativePaused(false);
        touch.reload();
        gyro.start();
        vibration.start(this);
    }

    @Override protected void onPause() {
        away = true;
        if (ready) {
            nativePaused(true);
            touch.release();
            gyro.stop();
            vibration.stop();
        }
        super.onPause();
    }
}
