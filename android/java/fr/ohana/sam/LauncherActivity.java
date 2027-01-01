package fr.ohana.sam;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class LauncherActivity extends Activity {
    static { System.loadLibrary("main"); }

    private static final int PICK_DISC = 1, PICK_CODE = 2, PICK_PICTURE = 3, SAVE_COPY = 4, LOAD_COPY = 5;
    static final String[] SCALES = {"0", "1", "2", "2.5", "3", "4"};
    private static final String[] PICTURES = {"Automatique", "Économe (x1)", "Nette (x2)", "Plus nette (x2,5)", "Très nette (x3)", "Maximum (x4)"};
    private static final String[] EDGES = {"Non", "Légers", "Nets (x2)", "Très nets (x4)"};
    private static String busy = "", problem = "";
    private static LauncherActivity current;

    private static int formerScale(Context context) {
        int former = TouchLayout.number(context, "scale", 0, 0, 4);
        return former < 3 ? former : former + 1;
    }
    static int scale(Context context) { return TouchLayout.number(context, "picture", formerScale(context), 0, SCALES.length - 1); }

    private Look look;
    private ImageView scene;
    private Bitmap wallpaper;
    private ScrollView scroll;
    private boolean settings;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        settings = state != null && state.getBoolean("settings");
        look = new Look(this);
        look.edges();
        loadWallpaper();
    }
    @Override protected void onResume() {
        super.onResume();
        current = this;
        build();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("settings", settings);
    }
    @Override public void onBackPressed() {
        if (settings) open(false);
        else super.onBackPressed();
    }
    private void open(boolean page) {
        settings = page;
        scroll = null;
        build();
    }
    @Override protected void onDestroy() {
        if (current == this) current = null;
        super.onDestroy();
    }
    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        build();
    }

    private static void update() {
        LauncherActivity activity = current;
        if (activity != null) activity.runOnUiThread(() -> { if (!activity.isDestroyed()) activity.build(); });
    }

    private void build() {
        boolean wide = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Look.DEEP);
        scene = new ImageView(this);
        scene.setScaleType(ImageView.ScaleType.CENTER_CROP);
        showWallpaper();
        scene.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root.addView(scene, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout title = new LinearLayout(this);
        title.setOrientation(LinearLayout.VERTICAL);
        TextView name = look.label("Ohana Sam", 40, Color.WHITE, true);
        name.setShadowLayer(look.dp(6), 0, look.dp(2), Color.argb(160, 40, 10, 0));
        title.addView(name);
        TextView below = look.label("Next Encounter sur ton téléphone", 16, Look.PALE, true);
        below.setShadowLayer(look.dp(4), 0, look.dp(1), Color.argb(200, 40, 10, 0));
        title.addView(below);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        if (settings) fillSettings(panel);
        else fillHome(panel);

        LinearLayout page = new LinearLayout(this);
        page.setPadding(look.dp(20), look.dp(16), look.dp(20), look.dp(16));
        if (wide) {
            page.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, -2, 1);
            left.gravity = Gravity.TOP;
            left.setMarginEnd(look.dp(24));
            page.addView(title, left);
            page.addView(panel, new LinearLayout.LayoutParams(0, -2, 1.2f));
        } else {
            page.setOrientation(LinearLayout.VERTICAL);
            page.addView(title, look.row(12));
            page.addView(new Space(this), new LinearLayout.LayoutParams(1, 0, 1));
            page.addView(panel, look.row(16));
        }
        int place = scroll == null ? 0 : scroll.getScrollY();
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(page);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        if (place > 0) { ScrollView view = scroll; view.post(() -> view.scrollTo(0, place)); }
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        root.setKeepScreenOn(!busy.isEmpty());
        setContentView(root);
    }

    private void fillSteps(LinearLayout panel, boolean all) {
        boolean disc = Disc.installed(this), code = Disc.codeReady(this), free = busy.isEmpty();
        if (all || !code)
            panel.addView(step("1. Le fichier du jeu", code ? "Prêt" : "Choisis serious.jeu", code, view -> { if (free) pick(PICK_CODE); }), look.row(8));
        if (all || !disc)
            panel.addView(step("2. Ton disque (ISO)", disc ? "Prêt" : "Choisis ton fichier .iso européen", disc, view -> { if (free) pick(PICK_DISC); }), look.row(8));
        if (busy.isEmpty() && problem.isEmpty()) return;
        TextView message = look.label(busy.isEmpty() ? problem : busy, 15, Color.WHITE, true);
        message.setPadding(look.dp(14), look.dp(10), look.dp(14), look.dp(10));
        message.setBackground(look.card(busy.isEmpty() ? Look.CORAL : Look.CARD, 16));
        panel.addView(message, look.row(8));
    }

    private View cheatButton() {
        TextView[] button = new TextView[1];
        button[0] = look.button("Triches\n" + Cheats.summary(this), 15, Color.WHITE, Look.CARD,
            view -> Cheats.show(this, () -> button[0].setText("Triches\n" + Cheats.summary(this))));
        return button[0];
    }

    private void fillHome(LinearLayout panel) {
        fillSteps(panel, false);
        TextView play = look.button("JOUER", 26, Look.DEEP, Look.SUN, view -> startActivity(new Intent(this, GameActivity.class)));
        play.setMinHeight(look.dp(84));
        play.setEnabled(Disc.installed(this) && Disc.codeReady(this) && busy.isEmpty());
        play.setAlpha(play.isEnabled() ? 1 : .45f);
        panel.addView(play, look.row(10));
        TextView more = look.button("Réglages", 15, Color.WHITE, Look.CARD, view -> open(true));
        more.setMinHeight(look.dp(60));
        panel.addView(line(cheatButton(), more), look.row(12));
    }

    private TextView go(String name, View.OnClickListener tap) { return look.button(name, 15, Color.WHITE, Look.CARD, tap); }

    private void section(LinearLayout panel, String name) {
        TextView title = look.label(name, 15, Look.SUN, true);
        title.setShadowLayer(look.dp(4), 0, look.dp(1), Color.BLACK);
        panel.addView(title, look.row(16));
    }

    private void fillSettings(LinearLayout panel) {
        panel.addView(look.button("\u2039  Retour", 16, Look.DEEP, Look.SUN, view -> open(false)), look.row(0));
        section(panel, "Image");
        panel.addView(line(option("Netteté", "picture", formerScale(this), PICTURES), option("Bords lisses", "smooth", 1, EDGES)), look.row(6));
        panel.addView(line(option("Compteur FPS", "counter", 1, new String[] {"Caché", "Affiché"}),
            go("Fond d'écran", view -> chooseWallpaper())), look.row(8));
        panel.addView(option("Écran partagé à 2 joueurs", "split", 0, new String[] {"L'un au-dessus de l'autre", "Côte à côte"}), look.row(8));
        section(panel, "Commandes");
        panel.addView(line(go("Boutons tactiles", view -> startActivity(new Intent(this, ControlsActivity.class))),
            go("Manette", view -> startActivity(new Intent(this, PadActivity.class)))), look.row(6));
        panel.addView(line(option("Gyroscope", "gyro", 2, Gyro.SPEEDS), option("Vibrations", "vibration", 2, Vibration.LEVELS)), look.row(8));
        section(panel, "Sauvegarde et fichiers");
        panel.addView(line(go("Copie de sauvegarde", view -> showSaves()), go("Journal", view -> showJournal())), look.row(6));
        fillSteps(panel, true);
    }

    private void tell(String title, String text) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("D'accord", null).show();
    }

    private int gameProcess() {
        java.util.List<android.app.ActivityManager.RunningAppProcessInfo> list = getSystemService(android.app.ActivityManager.class).getRunningAppProcesses();
        if (list != null) for (android.app.ActivityManager.RunningAppProcessInfo info : list)
            if (info.processName.equals(getPackageName() + ":game")) return info.pid;
        return 0;
    }

    private void withGameClosed(Runnable action) {
        if (gameProcess() == 0) { action.run(); return; }
        new AlertDialog.Builder(this).setTitle("Le jeu est encore ouvert")
            .setMessage("Il faut le fermer d'abord. Ce que tu n'as pas sauvegardé dans le jeu sera perdu.")
            .setPositiveButton("Fermer le jeu", (view, which) -> {
                int process = gameProcess();
                if (process != 0) android.os.Process.killProcess(process);
                new android.os.Handler(getMainLooper()).postDelayed(() -> { if (!isDestroyed()) action.run(); }, 600);
            }).setNegativeButton("Annuler", null).show();
    }

    private void showSaves() {
        new AlertDialog.Builder(this).setTitle("Copie de sauvegarde")
            .setItems(new String[] {"Copier ma sauvegarde dans un fichier", "Remettre une sauvegarde depuis un fichier",
                "Revenir à une copie automatique"}, (dialog, choice) -> {
                if (choice == 0) saveCopy();
                else if (choice == 1) withGameClosed(() -> pick(LOAD_COPY));
                else showCopies();
            }).setNegativeButton("Fermer", null).show();
    }

    private void saveCopy() {
        if (!SaveFiles.exists(getFilesDir())) {
            tell("Aucune sauvegarde", "Joue et sauvegarde une première fois dans le jeu.");
            return;
        }
        String day = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(new java.util.Date());
        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream")
            .putExtra(Intent.EXTRA_TITLE, "ohana-sam-sauvegarde-" + day + ".raw"), SAVE_COPY);
    }

    private void writeCopy(Uri uri) {
        try (OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
            if (output == null) throw new IOException("open");
            SaveFiles.export(getFilesDir(), output);
        } catch (IOException | RuntimeException error) {
            android.util.Log.e("OhanaSam", "Save not exported", error);
            tell("La copie a échoué", "Essaie dans un autre dossier.");
            return;
        }
        tell("Sauvegarde copiée", "Garde bien ce fichier. Tu pourras la remettre ici, même après une réinstallation.");
    }

    private void readCopy(InputStream source) {
        try (InputStream input = source) {
            if (input == null) throw new IOException("open");
            SaveFiles.restore(getFilesDir(), input);
        } catch (SaveFiles.NotSaveException error) {
            tell("Ce n'est pas une sauvegarde du jeu", "Ta partie actuelle n'a pas changé.");
            return;
        } catch (IOException | RuntimeException error) {
            android.util.Log.e("OhanaSam", "Save not restored", error);
            tell("Je n'arrive pas à lire ce fichier", "Ta partie actuelle n'a pas changé.");
            return;
        }
        tell("Sauvegarde remise", "Tu peux jouer. Celle d'avant est gardée dans les copies automatiques.");
    }

    private void showCopies() {
        File[] copies = SaveFiles.copies(getFilesDir());
        if (copies.length == 0) {
            tell("Aucune copie pour l'instant", "L'appli en fait une toute seule au lancement du jeu, dès que ta sauvegarde a changé.");
            return;
        }
        String[] names = new String[copies.length];
        for (int i = 0; i < names.length; ++i) names[i] = SaveFiles.when(copies[i]);
        new AlertDialog.Builder(this).setTitle("Quelle copie remettre ?").setItems(names, (dialog, choice) -> withGameClosed(() -> {
            try { readCopy(new java.io.FileInputStream(copies[choice])); }
            catch (IOException error) { tell("Cette copie n'existe plus", "Ta partie actuelle n'a pas changé."); }
        })).setNegativeButton("Annuler", null).show();
    }

    private LinearLayout line(View left, View right) {
        LinearLayout line = new LinearLayout(this);
        line.addView(left, look.share(1, 0));
        line.addView(right, look.share(1, 8));
        return line;
    }

    private View step(String name, String state, boolean done, View.OnClickListener tap) {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setPadding(look.dp(16), look.dp(9), look.dp(16), look.dp(9));
        view.setBackground(look.card(Look.CARD, 18));
        view.addView(look.label(name, 16, Color.WHITE, true));
        view.addView(look.label(done ? "\u2713 " + state : state, 14, done ? Look.MINT : Look.SUN, true));
        view.setOnClickListener(tap);
        Look.role(view);
        return view;
    }

    private View option(String name, String key, int fallback, String[] values) {
        TextView[] button = new TextView[1];
        button[0] = look.button("", 15, Color.WHITE, Look.CARD, view -> {
            int next = (TouchLayout.number(this, key, fallback, 0, values.length - 1) + 1) % values.length;
            try { MobileSettings.put(this, key, "" + next); }
            catch (IOException error) { android.util.Log.e("OhanaSam", "Setting not saved", error); }
            button[0].setText(name + "\n" + values[TouchLayout.number(this, key, fallback, 0, values.length - 1)]);
        });
        button[0].setText(name + "\n" + values[TouchLayout.number(this, key, fallback, 0, values.length - 1)]);
        return button[0];
    }

    private void pick(int request) {
        problem = "";
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(request == PICK_PICTURE ? "image/*" : "*/*"), request);
    }

    private File wallpaperFile() { return new File(getFilesDir(), "wallpaper.jpg"); }

    private void chooseWallpaper() {
        if (!wallpaperFile().isFile()) { pick(PICK_PICTURE); return; }
        new AlertDialog.Builder(this).setTitle("Fond d'écran")
            .setItems(new String[] {"Choisir une autre image", "Remettre le désert"}, (dialog, choice) -> {
                if (choice == 0) { pick(PICK_PICTURE); return; }
                wallpaperFile().delete();
                wallpaper = null;
                showWallpaper();
            }).setNegativeButton("Annuler", null).show();
    }

    private void importWallpaper(Uri uri) {
        new Thread(() -> {
            File part = new File(getFilesDir(), "wallpaper.part");
            try {
                Bitmap picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), uri), (decoder, info, source) -> {
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    int width = info.getSize().getWidth(), height = info.getSize().getHeight(), side = Math.max(width, height);
                    if (side > 3200) decoder.setTargetSize(Math.max(1, (int) (width * 3200L / side)), Math.max(1, (int) (height * 3200L / side)));
                });
                try (FileOutputStream output = new FileOutputStream(part)) {
                    if (!picture.compress(Bitmap.CompressFormat.JPEG, 92, output)) throw new IOException("compress");
                }
                if (!part.renameTo(wallpaperFile())) throw new IOException("rename");
                runOnUiThread(() -> { wallpaper = picture; showWallpaper(); });
            } catch (IOException | RuntimeException error) {
                part.delete();
                android.util.Log.e("OhanaSam", "Wallpaper not imported", error);
                runOnUiThread(() -> Toast.makeText(this, "Je n'arrive pas à ouvrir cette image", Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void loadWallpaper() {
        if (!wallpaperFile().isFile()) return;
        new Thread(() -> {
            Bitmap picture = BitmapFactory.decodeFile(wallpaperFile().getPath());
            runOnUiThread(() -> { wallpaper = picture; showWallpaper(); });
        }).start();
    }

    private void showWallpaper() {
        if (scene == null) return;
        if (wallpaper != null) scene.setImageBitmap(wallpaper);
        else scene.setImageResource(look.drawable("launcher_scene"));
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null || !busy.isEmpty()) return;
        Uri uri = data.getData();
        if (request == PICK_PICTURE) { importWallpaper(uri); return; }
        if (request == SAVE_COPY) { writeCopy(uri); return; }
        if (request == LOAD_COPY) {
            try { readCopy(getContentResolver().openInputStream(uri)); }
            catch (IOException | RuntimeException error) { tell("Je n'arrive pas à lire ce fichier", "Ta partie actuelle n'a pas changé."); }
            return;
        }
        Context context = getApplicationContext();
        busy = "Copie en cours\u2026";
        new Thread(() -> {
            int[] shown = {-1};
            Disc.changed = () -> {
                if (Disc.percent == shown[0]) return;
                shown[0] = Disc.percent;
                busy = "Copie du disque : " + shown[0] + " %";
                update();
            };
            String answer;
            try { answer = request == PICK_DISC ? Disc.install(context, uri) : Disc.installCode(context, uri); }
            catch (Throwable error) { answer = "La copie a échoué : " + error; }
            Disc.changed = null;
            busy = "";
            problem = answer;
            update();
        }, "import").start();
        build();
    }

    private String journal() {
        File folder = getFilesDir();
        StringBuilder text = new StringBuilder("Ohana Sam, " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + ", " + Disc.nativeAbi() + "\n");
        text.append("\n=== DERNIER LANCEMENT ===\n").append(Disc.tail(new File(folder, "journal.txt"), 300000));
        text.append("\n=== LANCEMENT D'AVANT ===\n").append(Disc.tail(new File(folder, "journal.txt.old"), 100000));
        text.append("\n=== ANDROID ===\n");
        try {
            Process process = new ProcessBuilder("logcat", "-d", "-t", "400", "AudioTrack:S", "*:I").redirectErrorStream(true).start();
            try (InputStream input = process.getInputStream()) {
                byte[] buffer = new byte[16384];
                for (int got; (got = input.read(buffer)) > 0; ) text.append(new String(buffer, 0, got, StandardCharsets.UTF_8));
            }
        } catch (IOException error) { text.append(error); }
        return text.toString();
    }

    private void showJournal() {
        new Thread(() -> {
            String text = journal();
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                new AlertDialog.Builder(this).setTitle("Journal")
                    .setMessage(text.length() > 4000 ? text.substring(0, 4000) + "\n\u2026" : text)
                    .setPositiveButton("Enregistrer", (dialog, which) -> saveJournal(text))
                    .setNeutralButton("Copier la fin", (dialog, which) -> getSystemService(ClipboardManager.class)
                        .setPrimaryClip(ClipData.newPlainText("journal", text.substring(Math.max(0, text.length() - 60000)))))
                    .setNegativeButton("Fermer", null).show();
            });
        }).start();
    }

    private void saveJournal(String text) {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, "ohana-sam-journal.txt");
        values.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        String told = "Journal enregistré dans Téléchargements";
        try {
            Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new IOException("insert");
            try (OutputStream output = getContentResolver().openOutputStream(uri)) {
                if (output == null) throw new IOException("open");
                output.write(text.getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException | RuntimeException error) {
            android.util.Log.e("OhanaSam", "Journal not saved", error);
            told = "Je n'arrive pas à enregistrer le journal";
        }
        Toast.makeText(this, told, Toast.LENGTH_LONG).show();
    }
}
