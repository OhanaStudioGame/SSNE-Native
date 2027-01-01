package fr.ohana.sam;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

final class SaveFiles {
    static final class NotSaveException extends IOException { }
    private static final int SIZE = 2 * 1024 * 1024, DIRECTORY = 5 * 8192, KEPT = 7;
    private static final byte[] GAME = {'G', '3', 'B', 'P'};

    private static File card(File files) { return new File(files, "saves/MemoryCardA.EUR.raw"); }
    private static File folder(File files) { return new File(files, "copies"); }

    private static boolean valid(byte[] data) {
        if (data.length != SIZE) return false;
        for (int at = 8192; at + GAME.length <= DIRECTORY; at += 64)
            if (Arrays.equals(Arrays.copyOfRange(data, at, at + GAME.length), GAME)) return true;
        return false;
    }

    private static byte[] read(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream(SIZE);
        byte[] buffer = new byte[65536];
        for (int length; (length = input.read(buffer)) > 0;) {
            output.write(buffer, 0, length);
            if (output.size() > SIZE) throw new NotSaveException();
        }
        return output.toByteArray();
    }

    private static byte[] read(File file) throws IOException {
        try (InputStream input = new FileInputStream(file)) { return read(input); }
    }

    private static void write(File target, byte[] data) throws IOException {
        File part = new File(target.getPath() + ".part");
        target.getParentFile().mkdirs();
        try (FileOutputStream output = new FileOutputStream(part)) {
            output.write(data);
            output.getFD().sync();
        }
        if (!part.renameTo(target)) throw new IOException("rename");
    }

    static boolean exists(File files) {
        try { return card(files).isFile() && valid(read(card(files))); }
        catch (IOException error) { return false; }
    }

    static void export(File files, OutputStream target) throws IOException {
        byte[] data = read(card(files));
        if (!valid(data)) throw new IOException("empty");
        target.write(data);
        target.flush();
    }

    static void restore(File files, InputStream source) throws IOException {
        byte[] data = read(source);
        if (!valid(data)) throw new NotSaveException();
        keep(files);
        write(card(files), data);
    }

    static File[] copies(File files) {
        File[] list = folder(files).listFiles((parent, name) -> name.endsWith(".raw"));
        if (list == null) return new File[0];
        Arrays.sort(list, (a, b) -> b.getName().compareTo(a.getName()));
        return list;
    }

    static String when(File copy) {
        return new SimpleDateFormat("d MMMM yyyy 'à' HH:mm", Locale.FRANCE).format(new Date(copy.lastModified()));
    }

    static void keep(File files) throws IOException {
        if (!card(files).isFile()) return;
        byte[] data = read(card(files));
        if (!valid(data)) return;
        File[] copies = copies(files);
        if (copies.length > 0 && Arrays.equals(read(copies[0]), data)) return;
        write(new File(folder(files), new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date()) + ".raw"), data);
        copies = copies(files);
        for (int i = KEPT; i < copies.length; ++i) copies[i].delete();
    }
}
