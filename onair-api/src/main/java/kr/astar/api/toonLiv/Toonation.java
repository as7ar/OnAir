package kr.astar.api.toonLiv;

import com.google.gson.JsonObject;
import kr.astar.api.core.NativeException;
import kr.astar.api.core.NativeRuntime;
import kr.astar.api.core.NativeSession;
import kr.astar.api.toonLiv.data.Donation;
import kr.astar.api.toonLiv.exception.TokenNotFound;
import kr.astar.api.toonLiv.listener.ToonationEventListener;
import kr.astar.api.toonLiv.utilities.Streamer;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

public class Toonation {
    private final String key;
    private final boolean debug;
    private final List<ToonationEventListener> listeners;
    private final NativeSession session;
    private volatile boolean timeout;
//    private final Debugger debugger;

    public static Future<Streamer> getStreamerAsync(String id) {
        return CompletableFuture.supplyAsync(() -> getStreamer(id));
    }

    public static Streamer getStreamer(String id) {
        JsonObject request = new JsonObject();
        request.addProperty("kind", "toonation_streamer");
        request.addProperty("id", id);
        try {
            return new Streamer(id, NativeRuntime.call(request).getAsString());
        } catch (NativeException error) {
            System.out.println("[Toonation] " + error.getMessage());
            return null;
        }
    }

    public Toonation(ToonationBuilder builder) {
        this.key = builder.key;
        this.timeout = builder.timeout;
//        this.debugger = new Debugger(builder.debug);
        this.debug = builder.debug;
        this.listeners = List.copyOf(builder.listeners);
        JsonObject check = new JsonObject();
        check.addProperty("kind", "toonation_payload");
        check.addProperty("key", key);
        try {
            NativeRuntime.call(check);
        } catch (NativeException error) {
            throw new RuntimeException(new TokenNotFound());
        }
        JsonObject config = new JsonObject();
        config.addProperty("kind", "toonation");
        config.addProperty("key", key);
        this.session = NativeRuntime.open(config, this::dispatch);
    }

    private void dispatch(JsonObject event) {
        switch (event.get("type").getAsString()) {
            case "open" -> {
                if (!timeout) listeners.forEach(ToonationEventListener::onConnect);
                timeout = false;
            }
            case "disconnected" -> {
                timeout = true;
                listeners.forEach(ToonationEventListener::onFail);
            }
            case "donation" -> {
                Donation donation = new Donation(
                        event.get("id").getAsString(),
                        event.get("nickname").getAsString(),
                        event.get("message").getAsString(),
                        event.get("amount").getAsLong(),
                        key
                );
                listeners.forEach(listener -> listener.onDonation(donation));
            }
            case "error" -> {
                if (debug) System.out.println("[Toonation] " + event.get("message").getAsString());
            }
            default -> {
            }
        }
    }

    public void close() {
        if (session.isClosed()) return;
        session.close();
        listeners.forEach(ToonationEventListener::onDisconnect);
    }

    public String getKey() {
        return key;
    }

    public boolean isTimeout() {
        return timeout;
    }
}
