package kr.astar.api.utubeLiv;

import kr.astar.api.utubeLiv.exception.NullVideoID;
import kr.astar.api.utubeLiv.listener.YouTubeEventListener;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;

public class YouTubeBuilder {
    public String API_KEY = "KEY";
    public String VIDEO_ID;
    public List<YouTubeEventListener> listeners = new ArrayList<>();
    public long pollingInterval = 5000;
    public boolean isDebug = false;
    public int chat_length = 0;

    public YouTubeBuilder setApiKey(String key) {
        this.API_KEY = key;
        return this;
    }

    public YouTubeBuilder setVideoId(String id) {
        this.VIDEO_ID = id;
        return this;
    }

    public YouTubeBuilder setDebug(boolean debug) {
        this.isDebug = debug;
        return this;
    }

    public YouTubeBuilder setPollingInterval(long interval) {
        this.pollingInterval = interval;
        return this;
    }

    public YouTubeBuilder addListener(YouTubeEventListener listener) {
        this.listeners.add(listener);
        return this;
    }

    public Youtube build() {
        if (VIDEO_ID == null) throw new NullVideoID();
        try {
            return new Youtube(this);
        } catch (GeneralSecurityException | IOException error) {
            throw new RuntimeException(error);
        }
    }
}
