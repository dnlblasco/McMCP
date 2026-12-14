package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.tools.LogEntry
import io.github.dnlblasco.mcmcp.tools.LogLevel
import io.github.dnlblasco.mcmcp.tools.RingBuffer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.LogEvent
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.appender.AbstractAppender

private val TIME = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())
private const val MAX_STACK_LINES = 30

/** Copies everything that reaches the root logger into [buffer]. */
fun captureLogs(buffer: RingBuffer<LogEntry>) {
    // The older constructor and timeMillis: the log4j of some loaders predates their replacements.
    @Suppress("DEPRECATION")
    val appender = object : AbstractAppender("McMCP", null, null, true) {
        override fun append(event: LogEvent) {
            val message = buildString {
                append(event.message.formattedMessage)
                event.thrown?.let { thrown ->
                    thrown.stackTraceToString().lineSequence().take(MAX_STACK_LINES).forEach { append('\n').append(it) }
                }
            }
            val level = LogLevel.entries.find { it.name == event.level.toString() } ?: LogLevel.INFO
            val logger = event.loggerName.orEmpty().substringAfterLast('.').ifEmpty { "root" }
//#if MC >= 11200
            buffer.add(LogEntry(TIME.format(Instant.ofEpochMilli(event.timeMillis)), level, logger, message))
//#else
//$$             buffer.add(LogEntry(TIME.format(Instant.ofEpochMilli(event.millis)), level, logger, message))
//#endif
        }
    }
    appender.start()
    val context = LogManager.getContext(false) as LoggerContext
//#if MC >= 11200
    context.configuration.rootLogger.addAppender(appender, null, null)
//#else
//$$     context.configuration.getLoggerConfig("").addAppender(appender, null, null)
//#endif
    context.updateLoggers()
}
