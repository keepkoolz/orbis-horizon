package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.logger.HytaleLogger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.logging.Level;

/**
 * Writes one text file on a thread of its own. Only the last text handed in is kept: the thread writes it atomically
 * (temporary file, then move) and stops after an idle period. The thread is not a daemon, so a pending text is written
 * even when the server stops.
 */
final class BackgroundJsonFile {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final long IDLE_MS = 2_000;

    private final Path file;
    private final String threadName;
    private final Object lock = new Object();
    private String pendingText;
    private boolean writing;
    private Thread writer;

    BackgroundJsonFile(Path file, String threadName) {
        this.file = file;
        this.threadName = threadName;
    }

    /** Keeps a copy of an unreadable file next to it, as {@code <name>.bad}, before the next save replaces it. Never throws. */
    static void keepUnreadable(Path file) {
        try {
            Files.copy(file, file.resolveSibling(file.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot copy %s to .bad", file.getFileName());
        }
    }

    /** Hands the text to the writer thread, replacing any text not written yet. Never blocks on the disk. */
    void enqueue(String text) {
        synchronized (lock) {
            pendingText = text;
            if (writer == null || !writer.isAlive()) {
                writer = new Thread(this::drain, threadName);
                writer.setDaemon(false);
                writer.start();
            }
            lock.notifyAll();
        }
    }

    private void drain() {
        while (true) {
            String text;
            synchronized (lock) {
                writing = false;
                lock.notifyAll();
                if (pendingText == null) {
                    try {
                        lock.wait(IDLE_MS);
                    } catch (InterruptedException e) {
                        writer = null;
                        return;
                    }
                    if (pendingText == null) {
                        writer = null;
                        return;
                    }
                }
                text = pendingText;
                pendingText = null;
                writing = true;
            }
            writeNow(text);
        }
    }

    /** Waits until the text handed so far is written (5 s at most). Called when the plugin stops. Never throws. */
    void flush() {
        String name = file.getFileName().toString();
        try {
            long end = System.currentTimeMillis() + 5_000;
            synchronized (lock) {
                while (pendingText != null || writing) {
                    long left = end - System.currentTimeMillis();
                    if (left <= 0) {
                        LOGGER.at(Level.WARNING).log("%s not written within 5000 ms", name);
                        return;
                    }
                    lock.wait(left);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("%s not written", name);
        }
    }

    private void writeNow(String text) {
        String name = file.getFileName().toString();
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(name + ".tmp");
            Files.writeString(tmp, text, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot write %s", name);
            Telemetry.error("residents", e, null, "save");
        }
    }
}
