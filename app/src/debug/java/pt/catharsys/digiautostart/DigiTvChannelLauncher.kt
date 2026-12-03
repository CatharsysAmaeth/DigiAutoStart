package pt.catharsys.digiautostart

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock

/**
 * Robust deep-link launcher for DIGI TV supporting parameterized common_id routes.
 * Route schema: digitv://livestream/:channelId
 * Preserves Mode B and records structured diagnostics.
 */
object DigiTvChannelLauncher {
    private const val TARGET_PACKAGE = "ro.digionline.tv"
    private const val ROUTE_TEMPLATE = "digitv://livestream/"

    fun buildChannelIntent(commonId: String): Intent {
        val uri = Uri.parse("$ROUTE_TEMPLATE$commonId")
        return Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(TARGET_PACKAGE)
            addCategory(Intent.CATEGORY_DEFAULT)
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
    }

    fun launchChannel(context: Context, commonId: String, sourceTrigger: String): Boolean {
        val intent = buildChannelIntent(commonId)
        val pm = context.packageManager
        val resolved = intent.resolveActivity(pm)
        val startedAt = SystemClock.elapsedRealtime()

        if (resolved == null) {
            DiagnosticsFeature.record(
                context,
                "digi_tv_channel_launch_not_resolved",
                "common_id=$commonId;uri=${intent.dataString};trigger=$sourceTrigger"
            )
            return false
        }

        try {
            DiagnosticsFeature.record(
                context,
                "digi_tv_channel_launch_requested",
                "common_id=$commonId;uri=${intent.dataString};activity=${resolved.className};trigger=$sourceTrigger;elapsed_realtime_ms=$startedAt"
            )
            context.startActivity(intent)
            DiagnosticsFeature.record(
                context,
                "digi_tv_channel_launch_success",
                "common_id=$commonId;activity=${resolved.className};trigger=$sourceTrigger"
            )
            return true
        } catch (error: Exception) {
            DiagnosticsFeature.record(
                context,
                "digi_tv_channel_launch_failed",
                "common_id=$commonId;exception=${error.javaClass.simpleName};message=${error.message ?: ""};trigger=$sourceTrigger"
            )
            return false
        }
    }
}
