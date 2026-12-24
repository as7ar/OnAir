package kr.astar.api.utubeLiv;

import com.google.gson.JsonObject;
import kr.astar.api.core.NativeException;
import kr.astar.api.core.NativeRuntime;
import kr.astar.api.core.NativeSession;
import kr.astar.api.utubeLiv.data.Author;
import kr.astar.api.utubeLiv.data.Chatting;
import kr.astar.api.utubeLiv.data.SuperChat;
import kr.astar.api.utubeLiv.data.SuperSticker;
import kr.astar.api.utubeLiv.exception.InvalidApiKeyException;
import kr.astar.api.utubeLiv.exception.NoSuchVideo;
import kr.astar.api.utubeLiv.exception.NullLiveChatId;
import kr.astar.api.utubeLiv.listener.YouTubeEventListener;

import java.util.List;

public class Youtube {
    private final String apiKey;
    private final String videoId;
    private final boolean debug;
    private final List<YouTubeEventListener> listeners;
    private final NativeSession session;

    public Youtube(YouTubeBuilder builder) {
        this.apiKey = builder.API_KEY;
        this.videoId = builder.VIDEO_ID;
        this.debug = builder.isDebug;
        this.listeners = List.copyOf(builder.listeners);
        String chat;
        try {
            chat = NativeRuntime.call(request("youtube_prepare")).getAsString();
        } catch (NativeException error) {
            switch (error.code()) {
                case "apikey" -> throw new InvalidApiKeyException();
                case "video" -> throw new NoSuchVideo();
                case "chat" -> throw new NullLiveChatId();
                default -> throw error;
            }
        }
        JsonObject config = request("youtube");
        config.addProperty("chat", chat);
        config.addProperty("interval", builder.pollingInterval);
        this.session = NativeRuntime.open(config, this::dispatch);
    }

    private JsonObject request(String kind) {
        JsonObject request = new JsonObject();
        request.addProperty("kind", kind);
        request.addProperty("key", apiKey);
        request.addProperty("video", videoId);
        return request;
    }

    private static String text(JsonObject object, String name) {
        return object.get(name).getAsString();
    }

    private void dispatch(JsonObject event) {
        String type = text(event, "type");
        if (type.equals("error")) {
            RuntimeException error = new RuntimeException(text(event, "message"));
            listeners.forEach(listener -> listener.onError(error));
            return;
        }
        if (!event.has("author")) return;
        Author author = new Author(text(event, "author"), text(event, "authorId"));
        String message = text(event, "message");
        if (type.equals("chat")) {
            Chatting chat = new Chatting(author, message, videoId);
            listeners.forEach(listener -> listener.onChat(chat));
            return;
        }
        if (type.equals("superchat")) {
            SuperChat superChat = new SuperChat(author, text(event, "amount"), text(event, "currency"),
                    message, videoId, text(event, "timestamp"));
            listeners.forEach(listener -> listener.onSuperChat(superChat));
            return;
        }
        // Membership notices have no listener yet; they must not pass as paid stickers.
        if (!type.equals("supersticker")) return;
        SuperSticker sticker = new SuperSticker(author, text(event, "amount"), text(event, "sticker"),
                videoId, text(event, "timestamp"));
        listeners.forEach(listener -> listener.onSuperSticker(sticker));
    }

    public String getVideoId() {
        return videoId;
    }

    public boolean isDebug() {
        return debug;
    }

    public boolean isRunning() {
        return !session.isClosed();
    }

    public YouTubeInfo channelInfo() {
        return YouTubeInfo.from(videoId, apiKey);
    }

    public void stop() {
        session.close();
    }

    public void close() {
        stop();
    }
}
