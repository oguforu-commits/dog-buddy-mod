package dev.dogbuddy;

import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import org.vosk.Model;
import org.vosk.Recognizer;

import javax.sound.sampled.*;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.*;
import java.util.function.Consumer;
import java.util.regex.*;
import java.util.zip.*;

/** Offline speech recognition: audio is processed on this PC and never saved. */
public class Voice {
    private static final String NAME = "vosk-model-en-us-0.22-lgraph";
    private static final Pattern WAKE = Pattern.compile("\\b(?:z|zee|zed|see) (sit|roll over|lay down|lie down|bark|come|stand)\\b");
    private volatile Thread thread;
    public volatile boolean test;

    public void start(Consumer<String> onQuestion, Consumer<String> status) {
        if (thread != null) return;
        thread = new Thread(() -> listen(onQuestion, status), "dogbuddy-voice");
        thread.setDaemon(true);
        thread.start();
    }

    public void stop() { thread = null; }

    private void listen(Consumer<String> onQuestion, Consumer<String> status) {
        Thread me = Thread.currentThread();
        try {
            Path dir = FabricLoader.getInstance().getConfigDir().resolve("dogbuddy-voice");
            Path modelDir = dir.resolve(NAME);
            if (!Files.exists(modelDir.resolve("ready"))) {
                status.accept("Downloading the voice model (about 130 MB, one time)...");
                download(dir);
                Files.createFile(modelDir.resolve("ready"));
            }
            AudioFormat format = new AudioFormat(16000, 16, 1, true, false);
            try (Model model = new Model(modelDir.toString());
                 Recognizer recognizer = new Recognizer(model, 16000);
                 TargetDataLine mic = AudioSystem.getTargetDataLine(format)) {
                mic.open(format);
                mic.start();
                status.accept("Listening! Say \"z sit\".");
                byte[] buffer = new byte[4096];
                long awakeUntil = 0;
                while (thread == me) {
                    int n = mic.read(buffer, 0, buffer.length);
                    if (!recognizer.acceptWaveForm(buffer, n)) continue;
                    String heard = JsonParser.parseString(recognizer.getResult())
                            .getAsJsonObject().get("text").getAsString();
                    if (test && !heard.isBlank()) status.accept("Heard: " + heard);
                    Matcher m = WAKE.matcher(heard);
                    if (m.find()) {
                        if (m.group(1).isBlank()) {
                            awakeUntil = System.currentTimeMillis() + 8000;
                            status.accept("Yes? I'm listening...");
                        } else {
                            onQuestion.accept(m.group(1));
                        }
                    } else if (!heard.isBlank() && System.currentTimeMillis() < awakeUntil) {
                        awakeUntil = 0;
                        onQuestion.accept(heard);
                    }
                }
            }
        } catch (Exception | LinkageError e) {
            status.accept("Voice didn't start: " + e);
        } finally {
            if (thread == me) thread = null;
        }
    }

    private void download(Path dir) throws Exception {
        Files.createDirectories(dir);
        URI url = URI.create("https://alphacephei.com/vosk/models/" + NAME + ".zip");
        try (InputStream in = url.toURL().openStream(); ZipInputStream zip = new ZipInputStream(in)) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                Path out = dir.resolve(e.getName()).normalize();
                if (!out.startsWith(dir)) continue;
                if (e.isDirectory()) Files.createDirectories(out);
                else {
                    Files.createDirectories(out.getParent());
                    Files.copy(zip, out, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }
}
