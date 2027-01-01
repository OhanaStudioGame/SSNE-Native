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
    private static final int SAVE = 1, LOAD = 2, QUIT = 3, PHOTO = 4, PHOTO_END = 5, COUNTER_ON = 6, COUNTER_OFF = 7;

    private TouchControls touch;
    private Gyro gyro;
    private Vibration vibration;
    private Look look;
    private AlertDialog menu;
    private PadMap pad;
    private PhotoMode photo;
    private boolean ready, away, cheats, takePhoto;

    static native void nativeTouch(boolean present, int buttons, float x, float y);
    static native void nativeLook(float dx, float dy);
    static native void nativeAim(float yaw, float pitch);
    static native boolean nativeMotor();
    static native void nativeCommand(int command);
    static native void nativePaused(boolean paused);
    private static native void nativePad(int[] actions);
    static void nativeStartPhoto() { nativeCommand(PHOTO); }
    static void nativeEndPhoto() { nativeCommand(PHOTO_END); }

    @Override protected String[] getLibraries() { return new String[] {"main"}; }
    @Override protected String[] getArguments() {
        return new String[] {"--base", getFilesDir().getPath(), "--data", Disc.data(this).getPath(), "--game", Disc.code(this).getPath(),
            "--counter", String.valueOf(TouchLayout.number(this, "counter", 1, 0, 1)),
            "--split", String.valueOf(TouchLayout.number(this, "split", 0, 0, 1) + 1),
            "--smooth", String.valueOf(TouchLayout.number(this, "smooth", 1, 0, 3)),
            "--scale", LauncherActivity.SCALES[LauncherActivity.scale(this)]};
    }

    @Override protected void onCreate(Bundle state) {
        try {
            android.system.Os.setenv("SSNE_LANGUAGE", "2", true);
            android.system.Os.setenv("TMPDIR", getCacheDir().getPath(), true);
        } catch (android.system.ErrnoException error) { android.util.Log.w("OhanaSam", "environment", error); }
        new File(getFilesDir(), "saves").mkdirs();
        try { SaveFiles.keep(getFilesDir()); }
        catch (java.io.IOException error) { android.util.Log.e("OhanaSam", "Save not copied", error); }
        super.onCreate(state);
        look = new Look(this);
        look.edges();
        calmDisplay();
        if (mBrokenLibraries) return;
        ready = true;
        Cheats.apply(this);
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
        if (!ready || menu != null || photo != null || isFinishing()) return;
        touch.release();
        nativePaused(true);
        boolean counter = TouchLayout.number(this, "counter", 1, 0, 1) != 0;
        menu = new AlertDialog.Builder(this).setTitle("Pause")
            .setItems(new String[] {"Reprendre", "Sauvegarde rapide", "Charger la sauvegarde rapide", "Triches", "Mode photo",
                "Manette", "Placer les boutons", counter ? "Cacher le compteur FPS" : "Afficher le compteur FPS", "Quitter le jeu"}, (dialog, choice) -> {
                if (choice == 1) nativeCommand(SAVE);
                else if (choice == 2) nativeCommand(LOAD);
                else if (choice == 3) cheats = true;
                else if (choice == 4) takePhoto = true;
                else if (choice == 5) startActivity(new android.content.Intent(this, PadActivity.class));
                else if (choice == 6) startActivity(new android.content.Intent(this, ControlsActivity.class).putExtra(ControlsActivity.OVER_GAME, true));
                else if (choice == 7) showCounter(!counter);
                else if (choice == 8) nativeCommand(QUIT);
            }).create();
        menu.setOnDismissListener(dialog -> {
            menu = null;
            if (cheats) {
                cheats = false;
                menu = Cheats.show(this, () -> Cheats.apply(this));
                menu.setOnDismissListener(done -> resumeGame());
            } else resumeGame();
        });
        menu.show();
    }

    private void showCounter(boolean on) {
        nativeCommand(on ? COUNTER_ON : COUNTER_OFF);
        try { MobileSettings.put(this, "counter", on ? "1" : "0"); }
        catch (java.io.IOException error) { android.util.Log.e("OhanaSam", "Setting not saved", error); }
    }

    private void resumeGame() {
        menu = null;
        if (!away) nativePaused(false);
        look.immersive();
        if (!takePhoto) return;
        takePhoto = false;
        touch.setVisibility(android.view.View.INVISIBLE);
        photo = new PhotoMode(this, (android.view.SurfaceView) mSurface, () -> {
            photo = null;
            touch.reload();
        });
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (photo != null && photo.key(event)) return true;
        int button = TouchControls.gamepad(event.getDevice()) ? PadMap.index(key) : -1;
        if (key == KeyEvent.KEYCODE_BACK || button >= 0 && pad != null && pad.actions[button] == PadMap.MENU) {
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
        pad = new PadMap(this);
        nativePad(pad.actions);
        if (photo == null) touch.reload();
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
