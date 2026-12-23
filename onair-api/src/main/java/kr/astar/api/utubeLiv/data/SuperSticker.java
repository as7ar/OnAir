package kr.astar.api.utubeLiv.data;

public class SuperSticker {
    private final Author author;
    private final String amount;
    private final String stickerId;
    private final String videoId;
    private final String timestamp;

    public SuperSticker(Author author, String amount, String stickerId, String videoId, String timestamp) {
        this.author = author;
        this.amount = amount;
        this.stickerId = stickerId;
        this.videoId = videoId;
        this.timestamp = timestamp;
    }

    public String getAmount() {
        return amount;
    }

    public String getStickerID() {
        return stickerId;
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
