package kr.astar.api.soopliv.soop;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import kr.astar.api.core.NativeException;
import kr.astar.api.core.NativeRuntime;
import kr.astar.api.soopliv.exception.DoneException;
import kr.astar.api.soopliv.exception.ExceptionCode;

import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.Map;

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
            if (error.code().startsWith("status") || error.code().equals("channel")) {
                throw new DoneException(ExceptionCode.API_CHAT_CHANNEL_ID_ERROR);
            }
            return null;
        }
    }

    public static HttpRequest.BodyPublisher ofFormData(Map<Object, Object> data) {
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<Object, Object> entry : data.entrySet()) {
            if (!builder.isEmpty()) builder.append("&");
            builder.append(URLEncoder.encode(entry.getKey().toString(), StandardCharsets.UTF_8));
            builder.append("=");
            builder.append(URLEncoder.encode(entry.getValue().toString(), StandardCharsets.UTF_8));
        }
        return HttpRequest.BodyPublishers.ofString(builder.toString());
    }
}
