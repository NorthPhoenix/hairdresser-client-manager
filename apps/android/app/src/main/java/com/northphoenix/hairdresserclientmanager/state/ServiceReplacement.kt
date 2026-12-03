package com.northphoenix.hairdresserclientmanager.state

import com.northphoenix.hairdresserclientmanager.data.ApiException
import com.northphoenix.hairdresserclientmanager.data.toApiException
import kotlinx.coroutines.CancellationException

/**
 * Replacing a Service of an Appointment with Services picked from the menu ("Replace…" in the
 * question before a Service is deleted): the picks are added first, and the Service they replace
 * is deleted once they are in. Two requests, so that a failure never leaves the Appointment
 * without either: a failed add changes nothing, and a delete that fails after the add leaves both,
 * which the Stylist sees and can delete by hand.
 *
 * Each step is safe to send again. The add goes under the sheet's request key, so a second try
 * after a failed delete adds nothing more, and a Service that is gone already (deleted by the
 * first try, whose reply never came, or elsewhere) is as good as deleted.
 */
internal object ServiceReplacement {
    /** What the server answers to the delete of a Service it does not have (`appointment.deleteService`). */
    const val SERVICE_NOT_FOUND = "Appointment Service not found."

    /**
     * Runs [add], then [onAdded] (the add is saved from there on, whatever comes of the delete),
     * then [delete]. A failure of [add] is thrown before anything else runs; one of [delete] is
     * thrown after [onAdded], unless it says the Service is gone already.
     */
    suspend fun replace(add: suspend () -> Unit, onAdded: () -> Unit, delete: suspend () -> Unit) {
        add()
        onAdded()
        try {
            delete()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (!isGone(error.toApiException())) {
                throw error
            }
        }
    }

    /** The server's own "no such Service": only that one, not a "not found" of anything else on the way. */
    fun isGone(error: ApiException): Boolean = error.isNotFound && error.message == SERVICE_NOT_FOUND
}
