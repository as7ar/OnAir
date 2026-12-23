package kr.astar.api;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import kr.astar.api.cimeLiv.CimeBuilder;
import kr.astar.api.cimeLiv.CimeEventListener;
import kr.astar.api.core.NativeException;
import kr.astar.api.core.NativeRuntime;
import kr.astar.api.core.NativeSession;
import kr.astar.api.soopliv.SoopBuilder;
import kr.astar.api.utubeLiv.YouTubeBuilder;
import kr.astar.api.utubeLiv.exception.NullVideoID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OnAirApiTest {
    @BeforeEach
    void start() {
        NativeRuntime.start();
    }

    @AfterEach
    void stop() {
        NativeRuntime.shutdown();
    }

    @Test
    void buildersKeepSettingsAndRejectMissingValues() {
        SoopBuilder soop = new SoopBuilder().setID("bj").enableBalloon(true);
        assertEquals("bj", soop.getBjid());
        assertTrue(soop.isBalloon());
        assertThrows(NullVideoID.class, () -> new YouTubeBuilder().build());
        assertThrows(IllegalStateException.class, () -> new CimeBuilder().build());
    }

    @Test
    void reportsErrorsFromNativeCalls() {
        JsonObject request = JsonParser.parseString("{\"kind\":\"한글 🎉\"}").getAsJsonObject();
        NativeException error = assertThrows(NativeException.class, () -> NativeRuntime.call(request));
        assertEquals("unknown request", error.getMessage());
    }

    @Test
    void runsAndClosesManySessionsConcurrently() throws InterruptedException {
        List<NativeSession> sessions = new ArrayList<>();
        CountDownLatch errors = new CountDownLatch(8);
        JsonObject config = JsonParser.parseString(
                "{\"kind\":\"cime\",\"accessToken\":\"x\",\"events\":[],\"baseUrl\":\"http://127.0.0.1:1\"}").getAsJsonObject();
        for (int index = 0; index < 8; index++) {
            sessions.add(NativeRuntime.open(config, event -> {
                if (event.get("type").getAsString().equals("error")) errors.countDown();
            }));
        }
        assertTrue(errors.await(10, TimeUnit.SECONDS));
        sessions.forEach(NativeSession::close);
        sessions.forEach(NativeSession::close);
        assertTrue(sessions.stream().allMatch(NativeSession::isClosed));
    }

    @Test
    void rejectsUseAfterShutdownUntilStartedAgain() {
        for (int round = 0; round < 3; round++) {
            new CimeBuilder().setAccessToken("x").addListener(new CimeEventListener() {
            }).build();
            NativeRuntime.shutdown();
            assertThrows(NativeException.class, () -> new CimeBuilder().setAccessToken("x").build());
            NativeRuntime.start();
        }
    }
}
