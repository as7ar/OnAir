package kr.astar.api.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.fassionfruit.FFM;

import java.lang.foreign.MemorySegment;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Entry point to the native library. */
public final class NativeRuntime {
    private static final Set<NativeSession> SESSIONS = ConcurrentHashMap.newKeySet();
    private static volatile OnAirNative library;
    private static volatile boolean stopped;

    private NativeRuntime() {
    }

    private static OnAirNative library() {
        OnAirNative loaded = library;
        if (loaded != null) return loaded;
        synchronized (NativeRuntime.class) {
            if (library == null) library = load();
            return library;
        }
    }

    private static OnAirNative load() {
        try {
            return FFM.load(OnAirNative.class);
        } catch (RuntimeException | LinkageError error) {
            throw new NativeException("library", "OnAir native library could not be loaded for "
                    + System.getProperty("os.name") + " " + System.getProperty("os.arch") + ": " + error.getMessage());
        }
    }

    private static void ensureRunning() {
        if (stopped) throw new NativeException("shutdown", "OnAir native runtime is shut down");
    }

    /** Allows sessions again after {@link #shutdown()}. */
    public static synchronized void start() {
        stopped = false;
    }

    private static String take(MemorySegment pointer) {
        if (pointer == null || pointer.address() == 0) return null;
        try {
            return pointer.reinterpret(Long.MAX_VALUE).getString(0);
        } finally {
            library().free(pointer);
        }
    }

    public static JsonElement call(JsonObject request) {
        ensureRunning();
        String response = take(library().call(request.toString()));
        if (response == null) throw new NativeException("runtime", "native call failed");
        JsonObject body = JsonParser.parseString(response).getAsJsonObject();
        if (!body.has("error")) return body.get("ok");
        JsonObject error = body.getAsJsonObject("error");
        throw new NativeException(error.get("code").getAsString(), error.get("message").getAsString());
    }

    public static synchronized NativeSession open(JsonObject config, Consumer<JsonObject> handler) {
        ensureRunning();
        long id = library().open(config.toString());
        if (id == 0) throw new NativeException("runtime", "failed to open session");
        NativeSession session = new NativeSession(id, handler);
        SESSIONS.add(session);
        session.start();
        return session;
    }

    static JsonObject poll(long id) {
        String event = take(library().poll(id, 500));
        return event == null ? null : JsonParser.parseString(event).getAsJsonObject();
    }

    static void release(NativeSession session) {
        SESSIONS.remove(session);
        library().close(session.id());
    }

    static void forget(NativeSession session) {
        SESSIONS.remove(session);
    }

    public static synchronized void shutdown() {
        stopped = true;
        if (library == null) return;
        Set<NativeSession> open = Set.copyOf(SESSIONS);
        open.forEach(NativeSession::close);
        open.forEach(NativeSession::await);
        library.shutdown();
    }
}
