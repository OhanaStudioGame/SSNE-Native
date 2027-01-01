package fr.ohana.sam;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

final class Disc {
    private static final String MARK = "OHANA-SAM:";
    static volatile int percent = -1;
    static volatile Runnable changed;

    static native String nativeInstall(int descriptor, String folder);
    static native String nativeAbi();

    static File data(Context context) { return new File(context.getFilesDir(), "game_data"); }
    static File code(Context context) { return new File(context.getFilesDir(), "serious.jeu"); }
    static boolean installed(Context context) { return new File(data(context), "sys/main.dol").isFile(); }

    static String mark(File file) {
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            byte[] tail = new byte[(int) Math.min(64, input.length())];
            input.seek(input.length() - tail.length);
            input.readFully(tail);
            String text = new String(tail, StandardCharsets.ISO_8859_1);
            int at = text.indexOf(MARK);
            return at < 0 ? "" : text.substring(at + MARK.length()).trim();
        } catch (IOException absent) { return ""; }
    }
    static boolean codeReady(Context context) { return mark(code(context)).equals(nativeAbi()); }

    @SuppressWarnings("unused")
    private static boolean progress(long now, long total) {
        percent = total > 0 ? (int) (now * 100 / total) : 0;
        Runnable listener = changed;
        if (listener != null) listener.run();
        return true;
    }

    static void delete(File file) {
        File[] inside = file.listFiles();
        if (inside != null) for (File child : inside) delete(child);
        file.delete();
    }

    static String install(Context context, Uri uri) {
        File part = new File(context.getFilesDir(), "game_data.part");
        delete(part);
        try (ParcelFileDescriptor descriptor = context.getContentResolver().openFileDescriptor(uri, "r")) {
            if (descriptor == null) return "Je n'arrive pas à ouvrir ce fichier.";
            if (context.getFilesDir().getUsableSpace() < 1600L << 20) return "Il faut environ 1,6 Go de libre sur le téléphone.";
            String problem = nativeInstall(descriptor.getFd(), part.getPath());
            if (problem.startsWith("id ")) return "Ce n'est pas la bonne version du jeu (" + problem.substring(3) + "). Il faut le disque européen G3BP9G.";
            if (!problem.isEmpty()) return "La copie a échoué : " + problem;
            delete(data(context));
            return part.renameTo(data(context)) ? "" : "Je n'arrive pas à terminer la copie.";
        } catch (Exception error) {
            return "La copie a échoué : " + error.getMessage();
        } finally { delete(part); }
    }

    static String installCode(Context context, Uri uri) {
        File part = new File(context.getFilesDir(), "serious.part"), target = code(context);
        part.delete();
        try {
            try (InputStream input = context.getContentResolver().openInputStream(uri); FileOutputStream output = new FileOutputStream(part)) {
                if (input == null) return "Je n'arrive pas à ouvrir ce fichier.";
                byte[] buffer = new byte[1 << 18];
                long size = 0;
                for (int got; (got = input.read(buffer)) > 0; ) {
                    output.write(buffer, 0, got);
                    if ((size += got) > 200L << 20) return "Ce n'est pas le fichier du jeu : il s'appelle serious.jeu.";
                }
                output.getFD().sync();
            }
            String mark = mark(part);
            if (mark.isEmpty()) return "Ce n'est pas le fichier du jeu : il s'appelle serious.jeu.";
            if (!mark.equals(nativeAbi())) return "Ce fichier du jeu ne va pas avec cette version de l'appli.";
            part.setReadOnly();
            target.delete();
            return part.renameTo(target) ? "" : "Je n'arrive pas à terminer la copie.";
        } catch (IOException error) {
            return "La copie a échoué : " + error.getMessage();
        } finally { part.delete(); }
    }

    static String tail(File file, int limit) {
        try (FileInputStream input = new FileInputStream(file)) {
            long length = file.length();
            if (length > limit) input.getChannel().position(length - limit);
            byte[] bytes = new byte[(int) Math.min(limit, length)];
            int filled = 0;
            for (int got; filled < bytes.length && (got = input.read(bytes, filled, bytes.length - filled)) > 0; ) filled += got;
            return new String(bytes, 0, filled, StandardCharsets.UTF_8);
        } catch (IOException absent) { return ""; }
    }
}
