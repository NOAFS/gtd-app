// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import kotlin.concurrent.Volatile

/**
 * Connections that somebody could record today and open in some years with a quantum computer, or
 * not. They are always proposed as post-quantum, and the server decides, unless it is required.
 */
object PostQuantum {
    /** Whether this device refuses to talk to a server that does not know how. Each one decides for itself. */
    @Volatile
    var isRequired = false

    /** Whether the last secure connection was. Null if there has been none since the app started. */
    @Volatile
    var isConnected: Boolean? = null
}
