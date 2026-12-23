package kr.astar.api.utubeLiv.data;

public class Chatting {
    private final Author author;
    private final String message;
    private final String videoId;

    public Chatting(Author author, String message, String videoId) {
        this.author = author;
        this.message = message;
        this.videoId = videoId;
    }

    public String getMessage() {
        return message;
    }

    public String getVideoId() {
        return videoId;
    }

    public Author author() {
        return author;
    }
}
