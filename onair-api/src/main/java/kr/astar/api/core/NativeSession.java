package kr.astar.api.core;

import com.google.gson.JsonObject;

import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/** One native connection and the thread that delivers its events. */
public final class NativeSession implements AutoCloseable {
    private static final Logger LOGGER = Logger.getLogger("OnAir");

    private final long id;
    private final Consumer<JsonObject> handler;
    private final Thread thread;
    private volatile boolean closed;

    NativeSession(long id, Consumer<JsonObject> handler) {
        this.id = id;
        this.handler = handler;
        this.thread = new Thread(this::run, "onair-events-" + id);
        this.thread.setDaemon(true);
    }

    long id() {
        return id;
    }

    void start() {
        thread.start();
    }

    private void run() {
        try {
            deliver();
        } catch (Throwable error) {
            LOGGER.log(Level.SEVERE, "OnAir session " + id + " stopped unexpectedly", error);
        } finally {
            closed = true;
            try {
                NativeRuntime.release(this);
            } catch (Throwable error) {
                LOGGER.log(Level.WARNING, "Failed to release native session " + id, error);
            }
        }
    }

    private void deliver() {
        while (true) {
            JsonObject event = NativeRuntime.poll(id);
            if (event == null) continue;
            String type = event.get("type").getAsString();
            if (type.equals("closed")) return;
            if (closed && !type.equals("token")) continue;
            try {
                handler.accept(event);
            } catch (Throwable error) {
                LOGGER.log(Level.WARNING, "OnAir event handler failed", error);
            }
        }
    }

    public boolean isClosed() {
        return closed;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        NativeRuntime.release(this);
    }

    void await() {
        if (Thread.currentThread() == thread) return;
        try {
            thread.join(2000);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
    }
}
