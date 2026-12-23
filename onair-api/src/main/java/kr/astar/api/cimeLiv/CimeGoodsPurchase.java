package kr.astar.api.cimeLiv;

public record CimeGoodsPurchase(
        String channelId,
        String senderId,
        String nickname,
        String message,
        String shopName,
        String itemName,
        long itemCount,
        Long totalAmount,
        String currency
) {}
