// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import kotlinx.serialization.Serializable

/** Why synchronisation is not up to date. None of them loses or blocks what is on the phone. */
@Serializable
sealed interface Problem {
    /** There is no connection, or the server does not answer. It is tried again by itself. */
    @Serializable
    data object Offline : Problem

    /** The server is busy or under maintenance. It is tried again by itself. */
    @Serializable
    data object ServerBusy : Problem

    /** The server no longer accepts this phone: it has to be connected again. */
    @Serializable
    data object AccessDenied : Problem

    /** The phone can no longer read its key and the server's password: it has to be connected again. */
    @Serializable
    data object ConnectionLost : Problem

    @Serializable
    data object NoSpace : Problem

    /** The address is not that of a WebDAV folder. */
    @Serializable
    data object NotWebDav : Problem

    /** The address does not start with https. */
    @Serializable
    data object NotSecure : Problem

    /** The server's certificate has expired or is not trusted by the phone. */
    @Serializable
    data object BadCertificate : Problem

    /** This device requires post-quantum connections, and the server cannot make them. */
    @Serializable
    data object NotPostQuantum : Problem

    @Serializable
    data class ServerError(val code: Int) : Problem

    @Serializable
    data object WrongPassword : Problem

    /** The password was changed on another phone: the new one is needed. */
    @Serializable
    data object PasswordChanged : Problem

    /** There is already data in the folder: join it with its password instead of creating it. */
    @Serializable
    data object AlreadyCreated : Problem

    /** There is no data in the folder to join. */
    @Serializable
    data object NothingToJoin : Problem

    /** Another phone has a newer version of the app and has written something this one cannot read. */
    @Serializable
    data object UpdateNeeded : Problem

    /** Some files cannot be read and nobody has a copy of them. The rest is up to date. */
    @Serializable
    data class Damaged(val files: Int) : Problem

    /** Another phone has seen changes that are not in the folder yet. */
    @Serializable
    data object MissingChanges : Problem

    /** The data went to another folder, which this phone cannot reach by itself. */
    @Serializable
    data object Moved : Problem

    /** Something unexpected failed on this phone, such as where the system keeps keys. [what] is only a technical name. */
    @Serializable
    data class PhoneFailed(val what: String) : Problem

    /** What the server returns is not what was sent. */
    @Serializable
    data object ServerAltersFiles : Problem
}

class SyncException(val problem: Problem, cause: Throwable? = null) : Exception(problem.toString(), cause)

/** What a synchronisation did. With a [problem], what could be done was done. */
data class SyncResult(val received: Int, val sent: Int, val problem: Problem? = null)
