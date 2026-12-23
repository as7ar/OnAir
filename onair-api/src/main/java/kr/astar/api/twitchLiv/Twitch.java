package kr.astar.api.twitchLiv;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import kr.astar.api.core.NativeRuntime;
import kr.astar.api.core.NativeSession;
import kr.astar.api.twitchLiv.data.Bits;
import kr.astar.api.twitchLiv.data.Chat;
import kr.astar.api.twitchLiv.data.Redemption;
import kr.astar.api.twitchLiv.data.Subscribe;
import kr.astar.api.twitchLiv.listener.TwitchEventListener;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class Twitch {
    private final String token;
    private final String channel;
    private final List<TwitchEventListener> listeners;
    private final boolean helix;
    private final NativeSession session;

    public Twitch(TwitchBuilder builder) {
        this.token = builder.TOKEN;
        this.channel = builder.id;
        this.helix = builder.enableHelix;
        this.listeners = List.copyOf(builder.listeners);
        JsonObject config = request("twitch");
        config.addProperty("chat", builder.enableChat);
        config.addProperty("pubsub", builder.enablePubsub);
        this.session = NativeRuntime.open(config, this::dispatch);
    }

    private JsonObject request(String kind) {
        JsonObject request = new JsonObject();
        request.addProperty("kind", kind);
        request.addProperty("token", token);
        request.addProperty("channel", channel);
        return request;
    }

    private JsonElement info(String field) {
        if (!helix) throw new IllegalStateException("Helix is disabled");
        JsonObject request = request("twitch_info");
        request.addProperty("field", field);
        return NativeRuntime.call(request);
    }

    public String fetchChannelName() {
        return info("name").getAsString();
    }

    public long fetchChannelFollowers() {
        return info("followers").getAsLong();
    }

    public boolean isLive() {
        return info("live").getAsBoolean();
    }

    private static String text(JsonObject object, String name) {
        return object.get(name).getAsString();
    }

    private void dispatch(JsonObject event) {
        switch (text(event, "type")) {
            case "chat" -> {
                Set<String> badges = new HashSet<>();
                for (JsonElement badge : event.getAsJsonArray("badges")) badges.add(badge.getAsString());
                Chat chat = new Chat(text(event, "id"), text(event, "login"), text(event, "nickname"),
                        text(event, "channel"), text(event, "message"), Set.copyOf(badges));
                listeners.forEach(listener -> listener.onChat(chat));
            }
            case "bits" -> {
                Bits bits = new Bits(text(event, "id"), text(event, "nickname"),
                        event.get("bits").getAsLong(), text(event, "message"));
                listeners.forEach(listener -> listener.onBitsEvent(bits));
            }
            case "subscribe" -> {
                Subscribe subscribe = new Subscribe(text(event, "id"), text(event, "nickname"),
                        text(event, "tier"), event.get("gift").getAsBoolean());
                listeners.forEach(listener -> listener.onSubscribeEvent(subscribe));
            }
            case "redemption" -> {
                Redemption redemption = new Redemption(text(event, "id"), text(event, "nickname"),
                        text(event, "title"), event.get("cost").getAsLong(), text(event, "input"));
                listeners.forEach(listener -> listener.onPointsRedemptionEvent(redemption));
            }
            case "error" -> {
                RuntimeException error = new RuntimeException(text(event, "message"));
                listeners.forEach(listener -> listener.onError(error));
            }
            default -> {
            }
        }
    }

    public void shutdown() {
        session.close();
    }
}
