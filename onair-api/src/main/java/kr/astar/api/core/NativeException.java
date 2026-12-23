package kr.astar.api.core;

/** Failure reported by the Rust core. */
public class NativeException extends RuntimeException {
    private final String code;

    public NativeException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
