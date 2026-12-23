package kr.astar.onair.core

import org.bukkit.plugin.java.JavaPlugin
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KClass

class PluginContext(
    val plugin: JavaPlugin
) {
    private val services = ConcurrentHashMap<KClass<*>, Any>()

    fun <T : Any> register(type: KClass<T>, service: T) {
        check(services.putIfAbsent(type, service) == null) {
            "Service already registered: ${type.qualifiedName}"
        }
    }

    inline fun <reified T : Any> register(service: T) = register(T::class, service)

    fun <T : Any> get(type: KClass<T>): T =
        type.java.cast(services[type])
            ?: error("Service is not registered: ${type.qualifiedName}")

    inline fun <reified T : Any> get(): T = get(T::class)

    fun clear() = services.clear()
}
