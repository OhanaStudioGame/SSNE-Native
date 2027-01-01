package fr.ohana.sam;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.util.AtomicFile;
import android.util.Log;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

final class Cheats {
    private static final String[] NAMES = {"Vie infinie", "Munitions infinies", "Toutes les armes", "Tout débloquer",
        "Choisir n'importe quel niveau", "Hauteur de saut", "Dégâts des armes", "Vitesse de Sam", "Vol libre"};
    private static final String[] NOTES = {null, null, null, "Niveaux cachés et galerie", "Dans le menu Solo du jeu", null, null, null, "Solo seulement. SAUT pour monter, TIR pour descendre"};
    private static final String[] SWITCH = {"Non", "Oui"}, JUMPS = {"Normale", "x1,5", "x2", "x3"}, FORCES = {"Normaux", "x2", "x5", "x10"}, SPEEDS = {"Normale", "x1,25", "x1,5", "x2"};
    private static final int JUMP = 5, FORCE = 6, SPEED = 7, FLY = 8;
    private static final float[] BOOSTS = {1, 1.5f, 2, 3}, BLOWS = {1, 2, 5, 10}, RUNS = {1, 1.25f, 1.5f, 2};

    private static native void nativeSet(int cheats, float jump, float damage, float speed);

    private static String[] choices(int cheat) { return cheat == JUMP ? JUMPS : cheat == FORCE ? FORCES : cheat == SPEED ? SPEEDS : SWITCH; }
    private static AtomicFile file(Context context) { return new AtomicFile(new File(context.getFilesDir(), "cheats.txt")); }

    private static int[] read(Context context) {
        int[] values = new int[NAMES.length];
        try {
            String[] words = new String(file(context).readFully(), StandardCharsets.UTF_8).trim().split(" ");
            for (int i = 0; i < Math.min(words.length, values.length); ++i)
                values[i] = Math.max(0, Math.min(choices(i).length - 1, Integer.parseInt(words[i])));
        } catch (FileNotFoundException none) {
            return values;
        } catch (IOException | NumberFormatException error) {
            Log.e("OhanaSamCheats", "Read failed", error);
        }
        return values;
    }

    private static void write(Context context, int[] values) {
        StringBuilder text = new StringBuilder();
        for (int value : values) text.append(value).append(' ');
        AtomicFile file = file(context);
        FileOutputStream output = null;
        try {
            output = file.startWrite();
            output.write(text.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
        } catch (IOException error) {
            if (output != null) file.failWrite(output);
            Log.e("OhanaSamCheats", "Save failed", error);
        }
    }

    static String summary(Context context) {
        int count = 0;
        for (int value : read(context)) if (value != 0) ++count;
        return count == 0 ? "Aucune" : count == 1 ? "1 activée" : count + " activées";
    }

    static void apply(Context context) {
        int[] values = read(context);
        int flags = 0;
        for (int i = 0; i < JUMP; ++i) flags |= values[i] << i;
        if (values[FLY] != 0) flags |= 32;
        nativeSet(flags, BOOSTS[values[JUMP]], BLOWS[values[FORCE]], RUNS[values[SPEED]]);
    }

    static AlertDialog show(Activity activity, Runnable changed) {
        Look look = new Look(activity);
        int[] values = read(activity);
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(look.dp(20), look.dp(4), look.dp(20), look.dp(4));
        TextView[] states = new TextView[NAMES.length];
        Runnable refresh = () -> {
            for (int i = 0; i < states.length; ++i) {
                states[i].setText(choices(i)[values[i]]);
                states[i].setTextColor(values[i] == 0 ? Look.PALE : Look.SUN);
            }
        };
        for (int i = 0; i < NAMES.length; ++i) {
            final int cheat = i;
            LinearLayout row = new LinearLayout(activity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(look.dp(52));
            row.setPadding(look.dp(16), look.dp(6), look.dp(16), look.dp(6));
            row.setBackground(look.card(Look.DEEP, 16));
            LinearLayout names = new LinearLayout(activity);
            names.setOrientation(LinearLayout.VERTICAL);
            names.addView(look.label(NAMES[i], 16, Color.WHITE, true));
            if (NOTES[i] != null) names.addView(look.label(NOTES[i], 13, Look.PALE, false));
            row.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(states[i] = look.label("", 15, Look.SUN, true));
            Look.role(row);
            row.setOnClickListener(view -> {
                values[cheat] = (values[cheat] + 1) % choices(cheat).length;
                write(activity, values);
                refresh.run();
                changed.run();
            });
            list.addView(row, look.row(8));
        }
        refresh.run();
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(list);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("Triches (solo et coopération)").setView(scroll)
            .setPositiveButton("Fermer", null).setNeutralButton("Tout désactiver", null).show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> {
            java.util.Arrays.fill(values, 0);
            write(activity, values);
            refresh.run();
            changed.run();
        });
        return dialog;
    }
}
