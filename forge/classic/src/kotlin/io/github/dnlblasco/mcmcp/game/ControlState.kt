package io.github.dnlblasco.mcmcp.game

import java.util.concurrent.TimeUnit

/** Whether the client is currently being driven over MCP. Read by mixins. */
object ControlState {
    /** Blocks to raise the camera by while an off-screen view is being rendered. Client thread only. */
    @JvmField
    var cameraHeight = 0.0

    /** Where to put the camera instead of at the player's eyes: x, y, z, yaw and pitch. Client thread only. */
    @JvmField
    var cameraPose: DoubleArray? = null

    private val LEASE_NANOS = TimeUnit.MINUTES.toNanos(5)

    @Volatile
    private var lastActivity: Long? = null

    /** False after the player hits the panic key, until they hit it again. */
    @Volatile
    var enabled = true
        private set

    @Volatile
    @JvmStatic
    var isHoldingAttack = false
        internal set

    /** True from the first controlling call until a while after the last one. */
    @JvmStatic
    val isControlling: Boolean
        get() = lastActivity?.let { enabled && System.nanoTime() - it < LEASE_NANOS } ?: false

    /** How long the player is still told they are being controlled, so it does not flicker between actions. */
    private val ACTIVE_NANOS = TimeUnit.SECONDS.toNanos(15)

    @Volatile
    private var running = 0

    @Volatile
    private var activeUntil: Long? = null

    /** True while an action is running and for a moment after it. */
    @JvmStatic
    val isActive: Boolean
        get() = enabled && (running > 0 || activeUntil?.let { System.nanoTime() - it < 0 } == true)

    @Synchronized
    fun begin() {
        running++
        lastActivity = System.nanoTime()
        activeUntil = System.nanoTime() + ACTIVE_NANOS
    }

    @Synchronized
    fun end() {
        running = (running - 1).coerceAtLeast(0)
        lastActivity = System.nanoTime()
        if (enabled) activeUntil = System.nanoTime() + ACTIVE_NANOS
    }

    @Synchronized
    fun toggle(): Boolean {
        enabled = !enabled
        lastActivity = null
        activeUntil = null
        return enabled
    }
}
