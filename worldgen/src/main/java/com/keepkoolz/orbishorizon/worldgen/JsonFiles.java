package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.logger.HytaleLogger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;

/**
 * Writes the registry files of the extension on a thread of their own, so that a change made on the world thread (a step, a building, a
 * station) never waits for the disk, and the lock of a registry is never held during a write. The caller hands the whole text of the
 * file; when a file changes again before its write starts, only the last text is written. Each file is written to a .tmp sibling and
 * moved into place. {@link #flush} waits for the writes handed so far (a registry is read again), {@link #drainBeforeStop} waits for them
 * when a world or the extension stops. The writing thread is not a daemon (the JVM does not exit with a write half done, it ends after
 * {@link #IDLE_MS} without work) and a JVM shutdown hook drains what is still queued.
 */
final class JsonFiles {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    /** Longest wait of {@link #flush}. */
    static final long FLUSH_WAIT_MS = 10_000;
    /** Longest wait of {@link #drainBeforeStop}. */
    static final long STOP_WAIT_MS = 5_000;
    /** The writing thread ends after this long without a write; the next write starts another. */
    static final long IDLE_MS = 2_000;

    private static final Object LOCK = new Object();
    /** Texts waiting for their write, by file, in the order they were first handed. */
    private static final Map<Path, String> PENDING = new LinkedHashMap<>();
    private static boolean writing;
    private static Thread thread;
    private static boolean hooked;

    private JsonFiles() {
    }

    /** Hands the text of a file to the writing thread. Never blocks on the disk, never throws. */
    static void write(Path file, String text) {
        synchronized (LOCK) {
            PENDING.put(file, text);
            if (!hooked) {
                hooked = true;
                try {
                    Runtime.getRuntime().addShutdownHook(new Thread(() -> drainBeforeStop("JVM shutdown"), "OrbisHorizon-Worldgen-Save-Exit"));
                } catch (IllegalStateException | SecurityException e) {
                    // the JVM is already shutting down: the thread below still writes, it is not a daemon
                }
            }
            if (thread == null || !thread.isAlive()) {
                thread = new Thread(JsonFiles::drain, "OrbisHorizon-Worldgen-Save");
                thread.setDaemon(false);
                thread.start();
            }
            LOCK.notifyAll();
        }
    }

    /** Waits until every text handed so far is written (10 s at most). False when the wait ran out. */
    static boolean flush() {
        return flush(FLUSH_WAIT_MS);
    }

    /**
     * Waits until every text handed so far is written (5 s at most) when a world or the extension stops, with a warning when the wait
     * runs out. Never throws.
     */
    static boolean drainBeforeStop(String what) {
        try {
            if (flush(STOP_WAIT_MS)) {
                return true;
            }
            LOGGER.at(Level.WARNING).log("Registry files not all written within %d ms (%s)", STOP_WAIT_MS, what);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Registry files not written (%s)", what);
        }
        return false;
    }

    /** Waits until every text handed so far is written, waitMs at most. False when the wait ran out. */
    static boolean flush(long waitMs) {
        long end = System.currentTimeMillis() + waitMs;
        synchronized (LOCK) {
            while (!PENDING.isEmpty() || writing) {
                long left = end - System.currentTimeMillis();
                if (left <= 0) {
                    return false;
                }
                try {
                    LOCK.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return true;
        }
    }

    private static void drain() {
        while (true) {
            Path file;
            String text;
            synchronized (LOCK) {
                writing = false;
                LOCK.notifyAll();
                while (PENDING.isEmpty()) {
                    try {
                        LOCK.wait(IDLE_MS);
                    } catch (InterruptedException e) {
                        thread = null;
                        return;
                    }
                    if (PENDING.isEmpty()) {
                        // idle: the thread ends, the next write starts another
                        thread = null;
                        return;
                    }
                }
                Map.Entry<Path, String> next = PENDING.entrySet().iterator().next();
                file = next.getKey();
                text = next.getValue();
                PENDING.remove(file);
                writing = true;
            }
            writeNow(file, text);
        }
    }

    private static void writeNow(Path file, String text) {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, text, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot write %s", file.getFileName());
            try {
                WorldgenApi.telemetry().error("worldgen", e, null, "save");
            } catch (RuntimeException | LinkageError ignored) {
                // no telemetry (tests)
            }
        }
    }
}
