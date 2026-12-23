package kr.astar.api.soopliv.soop;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import kr.astar.api.core.NativeException;
import kr.astar.api.core.NativeRuntime;

public class SoopApi {
    public static SoopLiveInfo getPlayerLive(String bjid) {
        return getPlayerLive(bjid, false);
    }

    public static SoopLiveInfo getPlayerLive(String bjid, boolean isDebug) {
        JsonObject request = new JsonObject();
        request.addProperty("kind", "soop_live");
        request.addProperty("id", bjid);
        try {
            return new Gson().fromJson(NativeRuntime.call(request), SoopLiveInfo.class);
        } catch (NativeException error) {
            if (isDebug) System.out.println("[SOOP] " + error.getMessage());
            return null;
        }
    }
}
