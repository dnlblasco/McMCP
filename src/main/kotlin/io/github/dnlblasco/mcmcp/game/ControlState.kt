package io.github.dnlblasco.mcmcp.game

import java.util.concurrent.TimeUnit

/** Whether the client is currently being driven over MCP. Read by mixins. */
object ControlState {
    /** Blocks to raise the camera by while an off-screen view is being rendered. Client thread only. */
    @JvmField
    var cameraHeight = 0.0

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

    fun touch() {
        lastActivity = System.nanoTime()
    }

    fun toggle(): Boolean {
        enabled = !enabled
        lastActivity = null
        return enabled
    }
}
