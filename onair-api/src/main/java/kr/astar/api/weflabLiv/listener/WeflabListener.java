package kr.astar.api.weflabLiv.listener;

import kr.astar.api.weflabLiv.data.alert.Donation;

public interface WeflabListener {
    default void onDonation(Donation donation) {}

    default void onConnect() {}

    default void onDisconnect(int code, String reason) {}

    default void onFail(Throwable error) {}
}
