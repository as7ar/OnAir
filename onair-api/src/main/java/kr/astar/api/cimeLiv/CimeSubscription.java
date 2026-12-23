package kr.astar.api.cimeLiv;

public record CimeSubscription(String channelId, String senderId, String nickname, int month, int tier, String tierName, String message) {}
