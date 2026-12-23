package kr.astar.api.toonLiv.data;

import java.util.Objects;

public class Chatting {
    private final String id;
    private final String nickName;
    private final String comment;

    public Chatting(String id, String nickName, String comment) {
        this.id = id;
        this.nickName = nickName;
        this.comment = comment;
    }

    public String getId() {
        return id;
    }

    public String getNickName() {
        return nickName;
    }

    public String getComment() {
        if (comment==null) return "";
        return comment;
    }

    @Override
    public String toString() {
        return "Chatting{" +
                "id='" + id + '\'' +
                ", nickName='" + nickName + '\'' +
                ", comment='" + comment + '\'' +
                '}';
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        Chatting chatting = (Chatting) o;

        return Objects.equals(id, chatting.id)
                && Objects.equals(nickName, chatting.nickName)
                && Objects.equals(comment, chatting.comment);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, nickName, comment);
    }
}

