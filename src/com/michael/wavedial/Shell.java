package com.michael.wavedial;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Runs commands as root through Magisk. Never call from the main thread. */
final class Shell {
    static final class Result {
        final int code; final String out;
        Result(int code, String out) { this.code = code; this.out = out; }
        boolean ok() { return code == 0; }
    }

    private Shell() {}

    static Result su(String script) {
        Process p = null;
        try {
            p = new ProcessBuilder("su").redirectErrorStream(true).start();
            final Process proc = p;
            final ByteArrayOutputStream buf = new ByteArrayOutputStream();
            Thread reader = new Thread(() -> {
                byte[] b = new byte[4096];
                try (InputStream in = proc.getInputStream()) {
                    for (int n; (n = in.read(b)) > 0; ) synchronized (buf) { buf.write(b, 0, n); }
                } catch (Exception ignored) { }
            });
            reader.start();
            try (OutputStream os = p.getOutputStream()) {
                os.write((script + "\nexit $?\n").getBytes(StandardCharsets.UTF_8));
            }
            // Long enough for the person to answer Magisk's prompt.
            if (!p.waitFor(40, TimeUnit.SECONDS)) return new Result(-1, "Timed out waiting for root");
            reader.join(1000);
            synchronized (buf) { return new Result(p.exitValue(), buf.toString("UTF-8").trim()); }
        } catch (Exception e) {
            return new Result(-1, "No root access");
        } finally {
            if (p != null) p.destroy();
        }
    }

    static boolean hasRoot() {
        Result r = su("id -u");
        return r.ok() && r.out.trim().equals("0");
    }

    static String quote(String s) { return "'" + s.replace("'", "'\\''") + "'"; }
}
