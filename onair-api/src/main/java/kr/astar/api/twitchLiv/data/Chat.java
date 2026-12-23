package kr.astar.api.twitchLiv.data;

import java.util.Set;

public record Chat(String userId, String login, String displayName, String channel, String message, Set<String> badges) {}
