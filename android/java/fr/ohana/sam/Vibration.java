package fr.ohana.sam;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.InputDevice;

final class Vibration {
    static final String[] LEVELS = {"Désactivées", "Légères", "Normales", "Fortes"};
    private static final float[] GAIN = {0, .4f, .7f, 1};
    private static final long TICK = 16, LENGTH = 1000;
    private static final AudioAttributes GAME = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build();

    private HandlerThread thread;
    private Handler handler;
    private Vibrator vibrator;
    private MotorFeel feel;
    private float gain;

    static int level(Context context) { return TouchLayout.number(context, "vibration", 2, 0, LEVELS.length - 1); }

    void start(Context context) {
        stop();
        gain = GAIN[level(context)];
        vibrator = context.getSystemService(Vibrator.class);
        for (int id : InputDevice.getDeviceIds()) if (TouchControls.gamepad(InputDevice.getDevice(id))) return;
        if (gain == 0 || vibrator == null || !vibrator.hasVibrator()) return;
        feel = new MotorFeel(vibrator.hasAmplitudeControl());
        thread = new HandlerThread("ohana-vibration");
        thread.start();
        handler = new Handler(thread.getLooper());
        handler.post(tick);
    }

    void stop() {
        if (thread == null) return;
        handler.removeCallbacks(tick);
        thread.quit();
        try { thread.join(200); } catch (InterruptedException error) { Thread.currentThread().interrupt(); }
        thread = null;
        vibrator.cancel();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            long now = SystemClock.uptimeMillis();
            handler.postAtTime(this, now + TICK);
            int amplitude = feel.step(GameActivity.nativeMotor() ? 1 : 0, now);
            if (amplitude == 0) vibrator.cancel();
            else if (amplitude > 0) vibrator.vibrate(VibrationEffect.createOneShot(LENGTH, vibrator.hasAmplitudeControl()
                ? Math.max(1, Math.round(amplitude * gain)) : VibrationEffect.DEFAULT_AMPLITUDE), GAME);
        }
    };
}
