package kr.astar.api.soopliv;

import kr.astar.api.soopliv.soop.SoopWebSocket;
import kr.astar.api.soopliv.soop.listener.SoopEventListener;

import java.util.Map;

public class SoopBuilder {
    private SoopEventListener listener;
    private String bjid;
    private boolean balloon;

    public SoopBuilder setID(String id) {
        this.bjid = id;
        return this;
    }

    public SoopBuilder setListener(SoopEventListener listener) {
        this.listener = listener;
        return this;
    }

    public SoopBuilder enableBalloon(boolean enable) {
        this.balloon = enable;
        return this;
    }

    public SoopBuilder setUser(Map<String, String> user) {
        return this;
    }

    public SoopEventListener getListener() {
        return listener;
    }

    public String getBjid() {
        return bjid;
    }

    public boolean isBalloon() {
        return balloon;
    }

    public SoopWebSocket build(boolean debug) {
        return new SoopWebSocket(bjid, balloon, debug, listener);
    }
}
