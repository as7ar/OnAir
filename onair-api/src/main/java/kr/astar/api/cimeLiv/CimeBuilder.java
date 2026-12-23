package kr.astar.api.cimeLiv;

import java.util.ArrayList;
import java.util.List;

public class CimeBuilder {
    String accessToken;
    String refreshToken;
    String clientId;
    String clientSecret;
    boolean chat = true;
    boolean donation = true;
    boolean subscription = true;
    final List<CimeEventListener> listeners = new ArrayList<>();

    public CimeBuilder setAccessToken(String accessToken) {
        this.accessToken = accessToken;
        return this;
    }

    public CimeBuilder setRefresh(String clientId, String clientSecret, String refreshToken) {
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.refreshToken = refreshToken;
        return this;
    }

    public CimeBuilder setEvents(boolean chat, boolean donation, boolean subscription) {
        this.chat = chat;
        this.donation = donation;
        this.subscription = subscription;
        return this;
    }

    public CimeBuilder addListener(CimeEventListener listener) {
        listeners.add(listener);
        return this;
    }

    public Cime build() {
        if (accessToken == null || accessToken.isBlank()) throw new IllegalStateException("access token is required");
        return new Cime(this);
    }
}
