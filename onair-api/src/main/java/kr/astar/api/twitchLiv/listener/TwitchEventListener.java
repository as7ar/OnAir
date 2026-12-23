package kr.astar.api.twitchLiv.listener;

import kr.astar.api.twitchLiv.data.Bits;
import kr.astar.api.twitchLiv.data.Chat;
import kr.astar.api.twitchLiv.data.Redemption;
import kr.astar.api.twitchLiv.data.Subscribe;

public interface TwitchEventListener {
    default void onChat(Chat chat) {}

    default void onBitsEvent(Bits bits) {}

    default void onSubscribeEvent(Subscribe subscribe) {}

    default void onPointsRedemptionEvent(Redemption redemption) {}

    default void onError(Exception error) {}
}
