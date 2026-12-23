package kr.astar.api.core;

import io.github.fassionfruit.annotation.NativeLibrary;
import io.github.fassionfruit.annotation.NativeSymbol;

import java.lang.foreign.MemorySegment;

/** FassionFruit binding of the Rust core. */
@NativeLibrary("onair_native")
public interface OnAirNative {
    @NativeSymbol("oa_open")
    long open(String config);

    @NativeSymbol("oa_poll")
    MemorySegment poll(long id, int timeoutMillis);

    @NativeSymbol("oa_call")
    MemorySegment call(String config);

    @NativeSymbol("oa_close")
    void close(long id);

    @NativeSymbol("oa_free")
    void free(MemorySegment pointer);

    @NativeSymbol("oa_shutdown")
    void shutdown();
}
