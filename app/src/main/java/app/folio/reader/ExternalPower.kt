package app.folio.reader

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

private val batteryStatus = IntentFilter(Intent.ACTION_BATTERY_CHANGED)

internal fun isOnExternalPower(context: Context): Boolean {
    val battery = context.registerReceiver(null, batteryStatus)
    // A charge limit can pause charging without disconnecting the power supply.
    return (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) > 0
}
