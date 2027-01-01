package fr.ohana.sam;

import android.app.Activity;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.Surface;

final class Gyro implements SensorEventListener {
    static final String[] SPEEDS = {"Désactivé", "Lent", "Normal", "Rapide", "Très rapide"};
    private static final float[] GAINS = {0, 1, 1.6f, 2.4f, 3.4f};
    private static final float STILL = .01f;

    private final Activity activity;
    private final SensorManager manager;
    private final Sensor sensor;
    private float gain;
    private long last;

    Gyro(Activity activity) {
        this.activity = activity;
        manager = activity.getSystemService(SensorManager.class);
        sensor = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
    }

    static int speed(Context context) { return TouchLayout.number(context, "gyro", 2, 0, GAINS.length - 1); }

    void start() {
        gain = GAINS[speed(activity)];
        last = 0;
        if (sensor != null && gain > 0) manager.registerListener(this, sensor, 5000);
    }
    void stop() { manager.unregisterListener(this); }

    private static float moving(float rate) { return Math.abs(rate) < STILL ? 0 : rate; }

    @Override public void onSensorChanged(SensorEvent event) {
        long before = last;
        last = event.timestamp;
        if (before == 0) return;
        float seconds = Math.min(.05f, Math.max(0, (event.timestamp - before) * 1e-9f));
        float x = event.values[0], y = event.values[1], tilt, turn;
        switch (activity.getWindowManager().getDefaultDisplay().getRotation()) {
            case Surface.ROTATION_90: tilt = -y; turn = x; break;
            case Surface.ROTATION_180: tilt = -x; turn = -y; break;
            case Surface.ROTATION_270: tilt = y; turn = -x; break;
            default: tilt = x; turn = y; break;
        }
        GameActivity.nativeAim(-moving(turn) * seconds * gain, moving(tilt) * seconds * gain);
    }
    @Override public void onAccuracyChanged(Sensor changed, int accuracy) { }
}
