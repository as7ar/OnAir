package kr.astar.onair.core.events

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class EventBus(
    private val onListenerError: (Throwable) -> Unit = {}
) : AutoCloseable {
    private val listeners = ConcurrentHashMap<Class<*>, CopyOnWriteArrayList<(StreamEvent) -> Unit>>()
    @Volatile
    private var closed = false

    inline fun <reified T : StreamEvent> subscribe(noinline listener: (T) -> Unit): Subscription =
        subscribe(T::class.java, listener)

    fun <T : StreamEvent> subscribe(
        type: Class<T>,
        listener: (T) -> Unit
    ): Subscription {
        check(!closed) { "Event bus is closed" }

        val handler: (StreamEvent) -> Unit = { event -> listener(type.cast(event)) }
        val handlers = listeners.computeIfAbsent(type) { CopyOnWriteArrayList() }
        handlers += handler

        return Subscription {
            handlers -= handler
            if (handlers.isEmpty()) listeners.remove(type, handlers)
        }
    }

    fun publish(event: StreamEvent) {
        check(!closed) { "Event bus is closed" }

        listeners.forEach { (type, handlers) ->
            if (!type.isInstance(event)) return@forEach
            handlers.forEach { handler ->
                runCatching { handler(event) }
                    .onFailure(onListenerError)
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        listeners.clear()
    }

    class Subscription internal constructor(
        private val unsubscribe: () -> Unit
    ) : AutoCloseable {
        @Volatile
        private var closed = false

        override fun close() {
            if (closed) return
            closed = true
            unsubscribe()
        }
    }
}
