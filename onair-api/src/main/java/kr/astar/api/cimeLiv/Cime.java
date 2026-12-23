package kr.astar.api.cimeLiv;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import kr.astar.api.core.NativeRuntime;
import kr.astar.api.core.NativeSession;

import java.util.List;

public class Cime {
    private final List<CimeEventListener> listeners;
    private final NativeSession session;

    Cime(CimeBuilder builder) {
        this.listeners = List.copyOf(builder.listeners);
        JsonArray events = new JsonArray();
        if (builder.chat) events.add("chat");
        if (builder.donation) events.add("donation");
        if (builder.subscription) events.add("subscription");
        JsonObject config = new JsonObject();
        config.addProperty("kind", "cime");
        config.addProperty("accessToken", builder.accessToken);
        config.addProperty("refreshToken", builder.refreshToken);
        config.addProperty("clientId", builder.clientId);
        config.addProperty("clientSecret", builder.clientSecret);
        config.add("events", events);
        this.session = NativeRuntime.open(config, this::dispatch);
    }

    private static String text(JsonObject object, String name) {
        return object.get(name).getAsString();
    }

    private void dispatch(JsonObject event) {
        switch (text(event, "type")) {
            case "open" -> listeners.forEach(CimeEventListener::onConnect);
            case "disconnected" -> listeners.forEach(CimeEventListener::onDisconnect);
            case "chat" -> {
                CimeChat chat = new CimeChat(text(event, "channelId"), text(event, "senderId"),
                        text(event, "nickname"), text(event, "message"), text(event, "time"));
                listeners.forEach(listener -> listener.onChat(chat));
            }
            case "donation" -> {
                CimeDonation donation = new CimeDonation(text(event, "donationType"), text(event, "channelId"),
                        text(event, "senderId"), text(event, "nickname"),
                        event.get("amount").getAsLong(), text(event, "message"));
                listeners.forEach(listener -> listener.onDonation(donation));
            }
            case "subscribe" -> {
                CimeSubscription subscription = new CimeSubscription(text(event, "channelId"), text(event, "senderId"),
                        text(event, "nickname"), event.get("month").getAsInt(), event.get("tier").getAsInt(),
                        text(event, "tierName"), text(event, "message"));
                listeners.forEach(listener -> listener.onSubscription(subscription));
            }
            case "drops" -> {
                CimeDrops drops = new CimeDrops(text(event, "channelId"), text(event, "campaignId"),
                        text(event, "rewardId"), text(event, "rewardTitle"), event.get("count").getAsLong());
                listeners.forEach(listener -> listener.onDrops(drops));
            }
            case "goodsPurchase" -> {
                Long totalAmount = event.has("totalAmount") && !event.get("totalAmount").isJsonNull()
                        ? event.get("totalAmount").getAsLong() : null;
                CimeGoodsPurchase purchase = new CimeGoodsPurchase(text(event, "channelId"), text(event, "senderId"),
                        text(event, "nickname"), text(event, "message"), text(event, "shopName"),
                        text(event, "itemName"), event.get("itemCount").getAsLong(), totalAmount,
                        text(event, "currency"));
                listeners.forEach(listener -> listener.onGoodsPurchase(purchase));
            }
            case "token" -> listeners.forEach(listener ->
                    listener.onTokenRefresh(text(event, "accessToken"), text(event, "refreshToken")));
            case "error" -> {
                RuntimeException error = new RuntimeException(text(event, "message"));
                listeners.forEach(listener -> listener.onError(error));
            }
            default -> {
            }
        }
    }

    public void close() {
        session.close();
    }
}
