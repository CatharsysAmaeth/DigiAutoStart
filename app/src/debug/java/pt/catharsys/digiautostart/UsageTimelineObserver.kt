package pt.catharsys.digiautostart

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.SystemClock
import java.util.LinkedHashSet

/**
 * Debug-only, pull-based observer for Android usage events. It reads only at
 * lifecycle checkpoints; it does not poll during standby or keep the CPU awake.
 */
object UsageTimelineObserver {
    private val seen = LinkedHashSet<String>()

    @Synchronized
    fun sync(context: Context, trigger: String) {
        if (!DiagnosticsFeature.isCapturing(context)) return
        if (!AutomationFeature.hasUsageAccess(context)) {
            DiagnosticsFeature.record(context, "usage_timeline_unavailable",
                "reason=usage_access_missing,trigger=$trigger")
            return
        }

        val start = DiagnosticsFeature.usageCursor(context)
        val end = System.currentTimeMillis()
        if (end <= start) {
            val clockRegressed = end < start
            if (clockRegressed) DiagnosticsFeature.setUsageCursor(context, end)
            DiagnosticsFeature.record(context, "usage_timeline_clock_boundary",
                "reason=${if (clockRegressed) "wall_clock_regressed" else "wall_clock_not_advanced"},trigger=$trigger")
            return
        }

        try {
            val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val events = manager.queryEvents(start, end) ?: run {
                DiagnosticsFeature.record(context, "usage_timeline_failed",
                    "reason=query_events_unavailable,trigger=$trigger")
                return
            }
            val targetPackage = TargetAppResolver.selectedPackage(context)
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val type = event.eventType
                val targetActivityEvent =
                    (type == UsageEvents.Event.ACTIVITY_RESUMED ||
                        type == UsageEvents.Event.ACTIVITY_PAUSED ||
                        type == UsageEvents.Event.ACTIVITY_STOPPED) &&
                        targetPackage != null && event.packageName == targetPackage
                val systemBoundaryEvent = type == UsageEvents.Event.SCREEN_INTERACTIVE ||
                    type == UsageEvents.Event.SCREEN_NON_INTERACTIVE ||
                    type == UsageEvents.Event.DEVICE_STARTUP ||
                    type == UsageEvents.Event.DEVICE_SHUTDOWN
                if (!targetActivityEvent && !systemBoundaryEvent) continue
                val key = "$type|${event.timeStamp}|${event.className.orEmpty()}"
                if (seen.add(key)) recordRelevantEvent(context, event, trigger)
                while (seen.size > 512) seen.remove(seen.first())
            }
            DiagnosticsFeature.setUsageCursor(context, end)
            DiagnosticsFeature.record(context, "usage_timeline_checkpoint",
                "trigger=$trigger,query_window_ms=${end - start}",
                cycleId = DiagnosticsFeature.currentCycleId(context))
        } catch (error: SecurityException) {
            DiagnosticsFeature.record(context, "usage_timeline_failed",
                "reason=security_exception,trigger=$trigger")
        } catch (error: RuntimeException) {
            DiagnosticsFeature.record(context, "usage_timeline_failed",
                "reason=${error.javaClass.simpleName},trigger=$trigger")
        }
    }

    private fun recordRelevantEvent(context: Context, event: UsageEvents.Event, trigger: String) {
        val eventTime = event.timeStamp
        val packageName = event.packageName.orEmpty()
        val targetPackage = TargetAppResolver.selectedPackage(context)
        val eventType = event.eventType

        if (eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
            eventType == UsageEvents.Event.ACTIVITY_PAUSED ||
            eventType == UsageEvents.Event.ACTIVITY_STOPPED
        ) {
            if (targetPackage == null || packageName != targetPackage) return
            val name = when (eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> "resumed"
                UsageEvents.Event.ACTIVITY_PAUSED -> "paused"
                else -> "stopped"
            }
            val className = event.className?.take(180) ?: "unknown"
            DiagnosticsFeature.record(context, "target_activity_usage_event",
                "state=$name,activity_class=$className,trigger=$trigger",
                cycleId = DiagnosticsFeature.currentCycleId(context),
                sourceEventTimeMs = eventTime)
            return
        }

        when (eventType) {
            UsageEvents.Event.SCREEN_NON_INTERACTIVE -> {
                val cycleId = DiagnosticsFeature.nextCycleId(context)
                DiagnosticsFeature.setNoninteractiveAt(context, eventTime)
                DiagnosticsFeature.record(context, "system_usage_event",
                    "type=SCREEN_NON_INTERACTIVE,trigger=$trigger",
                    cycleId = cycleId,
                    sourceEventTimeMs = eventTime)
            }
            UsageEvents.Event.SCREEN_INTERACTIVE -> {
                val cycleId = DiagnosticsFeature.currentCycleId(context)
                val startedAt = DiagnosticsFeature.noninteractiveAt(context)
                val duration = if (startedAt > 0L && eventTime >= startedAt) eventTime - startedAt else -1L
                DiagnosticsFeature.setNoninteractiveAt(context, 0L)
                DiagnosticsFeature.record(context, "system_usage_event",
                    "type=SCREEN_INTERACTIVE,standby_interval_ms=$duration,trigger=$trigger",
                    cycleId = cycleId,
                    sourceEventTimeMs = eventTime)
            }
            UsageEvents.Event.DEVICE_SHUTDOWN ->
                DiagnosticsFeature.record(context, "system_usage_event",
                    "type=DEVICE_SHUTDOWN,trigger=$trigger",
                    cycleId = DiagnosticsFeature.currentCycleId(context),
                    sourceEventTimeMs = eventTime)
            UsageEvents.Event.DEVICE_STARTUP ->
                DiagnosticsFeature.record(context, "system_usage_event",
                    "type=DEVICE_STARTUP,trigger=$trigger,elapsed_realtime_ms=${SystemClock.elapsedRealtime()}",
                    cycleId = DiagnosticsFeature.currentCycleId(context),
                    sourceEventTimeMs = eventTime)
        }
    }
}
