package kr.astar.api.soopliv.soop;

import com.google.gson.JsonObject;
import kr.astar.api.core.NativeRuntime;
import kr.astar.api.core.NativeSession;
import kr.astar.api.soopliv.data.Chat;
import kr.astar.api.soopliv.data.Donate;
import kr.astar.api.soopliv.data.User;
import kr.astar.api.soopliv.soop.listener.SoopEventListener;

import java.util.Map;

public class SoopWebSocket {
    private final SoopEventListener listener;
    private final boolean debug;
    private final NativeSession session;
    private final String nickname;

    public SoopWebSocket(String bjid, Map<String, String> user, boolean balloon, boolean debug, SoopEventListener listener) {
        this.listener = listener;
        this.debug = debug;
        this.nickname = user == null ? bjid : user.getOrDefault("nickname", bjid);
        JsonObject config = new JsonObject();
        config.addProperty("kind", "soop");
        config.addProperty("id", bjid);
        config.addProperty("balloon", balloon);
        this.session = NativeRuntime.open(config, this::dispatch);
    }

    private void dispatch(JsonObject event) {
        String type = event.get("type").getAsString();
        if (debug && type.equals("error")) System.out.println("[SOOP] " + event.get("message").getAsString());
        if (debug && type.equals("open")) System.out.println("[" + nickname + "] 숲 웹소켓 연결됨");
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
        if (debug) System.out.println("[" + nickname + "] 숲 웹소켓 Kill 완료");
    }
}
