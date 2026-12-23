package kr.astar.api.soopliv.soop;

import com.google.gson.JsonObject;
import kr.astar.api.core.NativeRuntime;
import kr.astar.api.core.NativeSession;
import kr.astar.api.soopliv.data.Chat;
import kr.astar.api.soopliv.data.Donate;
import kr.astar.api.soopliv.data.User;
import kr.astar.api.soopliv.soop.listener.SoopEventListener;

public class SoopWebSocket {
    private final SoopEventListener listener;
    private final boolean debug;
    private final NativeSession session;

    public SoopWebSocket(String bjid, boolean balloon, boolean debug, SoopEventListener listener) {
        this.listener = listener;
        this.debug = debug;
        JsonObject config = new JsonObject();
        config.addProperty("kind", "soop");
        config.addProperty("id", bjid);
        config.addProperty("balloon", balloon);
        this.session = NativeRuntime.open(config, this::dispatch);
    }

    private void dispatch(JsonObject event) {
        String type = event.get("type").getAsString();
        if (debug && type.equals("error")) System.out.println("[SOOP] " + event.get("message").getAsString());
        if (listener == null) return;
        if (type.equals("error")) {
            listener.onError(new RuntimeException(event.get("message").getAsString()));
            return;
        }
        if (!type.equals("chat") && !type.equals("donation")) return;
        String streamer = event.get("streamer").getAsString();
        User user = new User(event.get("id").getAsString(), event.get("nickname").getAsString());
        String message = event.get("message").getAsString();
        if (type.equals("chat")) {
            listener.onChat(new Chat(streamer, user, message));
            return;
        }
        listener.onDonation(new Donate(streamer, user, event.get("amount").getAsInt(), message));
    }

    public void kill() {
        session.close();
    }
}
