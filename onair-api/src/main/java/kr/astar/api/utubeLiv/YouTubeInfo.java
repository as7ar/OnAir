package kr.astar.api.utubeLiv;

import com.google.gson.JsonObject;
import kr.astar.api.core.NativeException;
import kr.astar.api.core.NativeRuntime;

public class YouTubeInfo {
    private final String channelName;
    private final String subscriptionCount;

    private YouTubeInfo(String channelName, String subscriptionCount) {
        this.channelName = channelName;
        this.subscriptionCount = subscriptionCount;
    }

    public static YouTubeInfo from(String videoId, String apiKey) {
        JsonObject request = new JsonObject();
        request.addProperty("kind", "youtube_channel");
        request.addProperty("key", apiKey);
        request.addProperty("video", videoId);
        try {
            JsonObject body = NativeRuntime.call(request).getAsJsonObject();
            return new YouTubeInfo(body.get("name").getAsString(), body.get("subscribers").getAsString());
        } catch (NativeException error) {
            System.out.println("[YouTube] " + error.getMessage());
            return null;
        }
    }

    public String getChannelName() {
        return channelName;
    }

    public String getSubscriptionCount() {
        return subscriptionCount;
    }
}
