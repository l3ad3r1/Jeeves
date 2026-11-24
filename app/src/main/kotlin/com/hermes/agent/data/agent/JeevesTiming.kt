package com.hermes.agent.data.agent

/**
 * Where a turn's time goes, in the device log under tag `JeevesTiming` (android.util.Log, so it
 * shows in release builds, where Timber is silent): routing, context lookups, the provider picked,
 * each model round, each tool (confirmation wait included) and the turn's total.
 *
 *   adb logcat -s JeevesTiming
 */
internal object JeevesTiming {
    fun log(message: String) {
        android.util.Log.i("JeevesTiming", message)
    }

    fun since(startMs: Long): Long = System.currentTimeMillis() - startMs
}
