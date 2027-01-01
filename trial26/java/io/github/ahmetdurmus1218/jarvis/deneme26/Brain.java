package io.github.ahmetdurmus1218.jarvis.deneme26;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** The program that runs the 26B, next to the app: if Android closes it, the app itself stays. */
final class Brain {
    interface Ear {
        void line(String line);

        void gone(String how);
    }

    private final Process p;
    private final OutputStream to;
    private volatile boolean mine;

    Brain(String program, File model, Ear ear) throws IOException {
        p = new ProcessBuilder(program, model.getPath()).start();
        to = p.getOutputStream();
        // Words of the engine itself: read away, the last ones kept for the report.
        StringBuilder errors = new StringBuilder();
        Thread other = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getErrorStream(), StandardCharsets.UTF_8))) {
                for (String l; (l = r.readLine()) != null; )
                    synchronized (errors) {
                        errors.append(l).append('\n');
                        if (errors.length() > 3000) errors.delete(0, errors.length() - 2000);
                    }
            } catch (IOException ignored) {
                // The program has gone.
            }
        });
        other.start();
        new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                for (String l; (l = r.readLine()) != null; ) ear.line(l);
            } catch (IOException ignored) {
                // The program has gone.
            }
            try {
                int code = p.waitFor();
                other.join(1000);
                synchronized (errors) { if (errors.length() > 0) ear.line("motor|" + Verdict.oneLine(errors.toString().trim())); }
                if (!mine) ear.gone(Verdict.ended(code));
            } catch (InterruptedException ignored) {
                // The app is closing.
            }
        }).start();
    }

    synchronized void say(String line) {
        try {
            to.write((line + "\n").getBytes(StandardCharsets.UTF_8));
            to.flush();
        } catch (IOException ignored) {
            // `gone` tells it.
        }
    }

    void close() {
        mine = true;
        p.destroyForcibly();
    }
}
