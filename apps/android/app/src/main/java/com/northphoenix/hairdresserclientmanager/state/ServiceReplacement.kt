package com.northphoenix.hairdresserclientmanager.state

import com.northphoenix.hairdresserclientmanager.data.ApiException
import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.data.AppointmentService
import com.northphoenix.hairdresserclientmanager.data.toApiException
import com.northphoenix.hairdresserclientmanager.domain.AppointmentClients
import kotlinx.coroutines.CancellationException

/**
 * Replacing a Service of an Appointment with Services picked from the menu ("Replace…" in the
 * question before a Service is deleted): the picks are added first, and the Service they replace
 * is deleted once they are in. Two requests, so that a failure never leaves the Appointment
 * without either: a failed add changes nothing, and a delete that fails after the add leaves both,
 * which the Stylist is told and can delete by hand.
 *
 * The add goes under the sheet's request key, so a second try of a failed add adds nothing more,
 * and a Service that is gone already (deleted elsewhere, or by a try whose reply never came) is
 * as good as deleted.
 */
internal object ServiceReplacement {
    /** What the server answers to the delete of a Service it does not have (`appointment.deleteService`). */
    const val SERVICE_NOT_FOUND = "Appointment Service not found."

    /**
     * What it answers when the Service was there when the delete looked it up and gone when it
     * deleted it: deleted meanwhile, such as by an earlier try still running (the API's P2025).
     */
    const val RECORD_GONE = "This record no longer exists."

    /** What came of a replacement whose picks were added. */
    sealed interface Result {
        /** The Service is gone: the picks are in its place. */
        data object Replaced : Result

        /** The picks are in, but the delete of the Service failed: the Appointment may have both. */
        data class Kept(val failure: ApiException) : Result
    }

    /**
     * Whether the question before [service] is deleted offers to replace it: once the menu has
     * items to pick, and while the Service's Client is one of the Appointment's Clients, since
     * the picks are for that Client. A Service left from a Client who is no longer in it is
     * only deleted.
     */
    fun offered(appointment: Appointment, service: AppointmentService, menuHasItems: Boolean): Boolean =
        menuHasItems && AppointmentClients.isIn(appointment, service.clientId)

    /**
     * Runs [add], then [onAdded] (the add is saved from there on), then [delete]. A failure of
     * [add] is thrown before anything else runs. A failure of [delete] is not thrown, since the
     * add is saved: it comes back as [Result.Kept], unless it says the Service is gone already.
     * A delete whose reply never came is sent once more: it may have been saved, and then the
     * second one finds the Service gone.
     */
    suspend fun replace(add: suspend () -> Unit, onAdded: () -> Unit, delete: suspend () -> Unit): Result {
        add()
        onAdded()

        val first = deleteFailure(delete) ?: return Result.Replaced
        val failure = if (first.outcomeUnknown) deleteFailure(delete) ?: return Result.Replaced else first

        return Result.Kept(failure)
    }

    /** What failed the delete, or null when the Service is gone: deleted now, or before. */
    private suspend fun deleteFailure(delete: suspend () -> Unit): ApiException? =
        try {
            delete()
            null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            error.toApiException().takeUnless(::isGone)
        }

    /** The server's own "no such Service" to a delete: only that, not a "not found" of anything else on the way. */
    fun isGone(error: ApiException): Boolean = error.isNotFound && (error.message == SERVICE_NOT_FOUND || error.message == RECORD_GONE)
}
