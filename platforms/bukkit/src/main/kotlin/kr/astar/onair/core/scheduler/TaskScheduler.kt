package kr.astar.onair.core.scheduler

import org.bukkit.Bukkit
import org.bukkit.plugin.java.JavaPlugin
import org.bukkit.scheduler.BukkitTask
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class TaskScheduler(
    private val plugin: JavaPlugin
) : Executor, AutoCloseable {
    private val closed = AtomicBoolean(false)
    private val tasks = ConcurrentHashMap.newKeySet<BukkitTask>()

    override fun execute(command: Runnable) {
        async { command.run() }
    }

    fun main(task: () -> Unit): BukkitTask? =
        schedule({ Bukkit.getScheduler().runTask(plugin, it) }, task)

    fun later(delayTicks: Long, task: () -> Unit): BukkitTask? =
        schedule({ Bukkit.getScheduler().runTaskLater(plugin, it, delayTicks) }, task)

    fun async(task: () -> Unit): BukkitTask? =
        schedule({ Bukkit.getScheduler().runTaskAsynchronously(plugin, it) }, task)

    fun <T> supplyAsync(task: () -> T): CompletableFuture<T> =
        CompletableFuture.supplyAsync(java.util.function.Supplier(task), this)

    private fun schedule(
        submit: (Runnable) -> BukkitTask,
        task: () -> Unit
    ): BukkitTask? {
        if (closed.get() || !plugin.isEnabled) return null

        val reference = AtomicReference<BukkitTask>()
        val wrapped = Runnable {
            try {
                if (!closed.get() && plugin.isEnabled) task()
            } finally {
                reference.get()?.let(tasks::remove)
            }
        }

        return runCatching {
            submit(wrapped).also {
                reference.set(it)
                tasks += it
            }
        }.getOrNull()
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        tasks.forEach { runCatching(it::cancel) }
        tasks.clear()
    }
}
