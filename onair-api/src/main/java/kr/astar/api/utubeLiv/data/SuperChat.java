package kr.astar.api.utubeLiv.data;

public class SuperChat {
    private final Author author;
    private final String amount;
    private final String currency;
    private final String message;
    private final String videoId;
    private final String timestamp;

    public SuperChat(Author author, String amount, String currency, String message, String videoId, String timestamp) {
        this.author = author;
        this.amount = amount;
        this.currency = currency;
        this.message = message;
        this.videoId = videoId;
        this.timestamp = timestamp;
    }

    public String getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public String getMessage() {
        return message;
    }

    public String getVideoId() {
        return videoId;
    }

    public String getTimestamp() {
        return timestamp;
    }

    public Author author() {
        return author;
    }
}
