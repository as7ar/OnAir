package kr.astar.api.cimeLiv;

public interface CimeEventListener {
    default void onConnect() {}

    default void onDisconnect() {}

    default void onChat(CimeChat chat) {}

    default void onDonation(CimeDonation donation) {}

    default void onSubscription(CimeSubscription subscription) {}

    default void onTokenRefresh(String accessToken, String refreshToken) {}

    default void onError(Exception error) {}
}
