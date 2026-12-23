package kr.astar.api.weflabLiv;

import com.google.gson.JsonObject;
import kr.astar.api.core.NativeRuntime;
import kr.astar.api.core.NativeSession;
import kr.astar.api.weflabLiv.data.alert.Donation;
import kr.astar.api.weflabLiv.data.alert.DonationData;
import kr.astar.api.weflabLiv.data.alert.PlatformData;
import kr.astar.api.weflabLiv.data.alert.User;
import kr.astar.api.weflabLiv.data.streamer.StreamerData;
import kr.astar.api.weflabLiv.listener.WeflabListener;

import java.util.List;

public class Weflab {
    private final List<WeflabListener> listeners;
    private final StreamerData streamerData;
    private final NativeSession session;

    public Weflab(WeflabBuilder builder) {
        this.listeners = List.copyOf(builder.getListeners());
        JsonObject request = new JsonObject();
        request.addProperty("kind", "weflab_login");
        request.addProperty("key", builder.getKey());
        JsonObject data = NativeRuntime.call(request).getAsJsonObject();
        this.streamerData = new StreamerData(
                text(data, "loginType"),
                text(data, "idx"),
                text(data, "userid"),
                text(data, "name"),
                text(data, "email"),
                data.get("mobile").getAsBoolean(),
                data.get("ios").getAsBoolean()
        );
        JsonObject config = new JsonObject();
        config.addProperty("kind", "weflab");
        config.addProperty("key", builder.getKey());
        this.session = NativeRuntime.open(config, this::dispatch);
    }

    private static String text(JsonObject object, String name) {
        return object.get(name).getAsString();
    }

    private void dispatch(JsonObject event) {
        switch (event.get("type").getAsString()) {
            case "open" -> listeners.forEach(WeflabListener::onConnect);
            case "error" -> {
                RuntimeException error = new RuntimeException(text(event, "message"));
                listeners.forEach(listener -> listener.onFail(error));
            }
            case "donation" -> {
                Donation donation = new Donation(
                        new User(text(event, "nickname"), text(event, "uid")),
                        text(event, "message"),
                        event.get("amount").getAsLong(),
                        event.get("test").getAsBoolean(),
                        event.get("time").getAsLong(),
                        new DonationData(text(event, "page"), text(event, "idx"), text(event, "pageid"), text(event, "preset")),
                        new PlatformData(text(event, "platform"), text(event, "donationType"))
                );
                listeners.forEach(listener -> listener.onDonation(donation));
            }
            default -> {
            }
        }
    }

    public boolean close() {
        if (session.isClosed()) return true;
        session.close();
        listeners.forEach(listener -> listener.onDisconnect(1000, "Client closing"));
        return true;
    }

    public StreamerData getStreamerData() {
        return streamerData;
    }

    public String getIdx() {
        return streamerData.idx();
    }
}
