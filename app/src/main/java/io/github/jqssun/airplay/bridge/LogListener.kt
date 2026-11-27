// SPDX-License-Identifier: GPL-3.0-only
// From jqssun/android-airplay-server v0.0.36; see AIRPLAY-SOURCE.md.
package io.github.jqssun.airplay.bridge

/**
 * log lines from native code, forwarded to UI; called directly from native threads
 * (attached to JVM for the call), implementations must be thread-safe and cheap
 */
interface LogListener {
    fun onLog(msg: String)
}
