package com.northphoenix.hairdresserclientmanager.domain

import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.data.AppointmentService
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus

/**
 * Appointment Copying copies the Services of the Clients attached to both Appointments, with
 * their Color Formulas, but not the Travel Fee: the new Appointment's place decides its fee. What
 * a source of the copy sheet's list stands for is read here: the server names the Clients a copy
 * from it is about (`copyableClientIds`) and the Services it adds (`copyableServiceIds`), and the
 * app shows that part of the source and not the whole of a group Appointment.
 */
object AppointmentCopying {
    /**
     * The Services a copy from [source] adds, in the order they are added. A server that does not
     * name them yet copies every Service of those Clients.
     */
    fun services(source: Appointment): List<AppointmentService> =
        source.copyableServiceIds?.let { ids -> source.services.filter { it.id in ids } }
            ?: source.services.filter { it.clientId in source.copyableClientIds }

    /**
     * The Clients whose Services a copy from [source] adds, by name, in the source's order. For a
     * source that names none, the name the Appointment goes by.
     */
    fun clientNames(source: Appointment): List<String> =
        source.participants.filter { it.clientId in source.copyableClientIds }.map { it.name }.ifEmpty { listOf(AppointmentClients.leadName(source)) }

    /**
     * Whether a copy into [target] asks first, saying when [target] starts. The Services of a
     * Completed Appointment are the record of a visit that is over, and what it earned counts in
     * the Earnings Summary, so a copy into one is checked before it is made: one made on the wrong
     * Appointment's screen, such as the visit the next one was booked from (the same Client and
     * place), is caught. Into an Appointment of any other status, a copy is made at once.
     */
    fun asksBeforeCopy(target: Appointment): Boolean =
        when (target.status) {
            AppointmentStatus.COMPLETED -> true
            AppointmentStatus.SCHEDULED, AppointmentStatus.CANCELED, AppointmentStatus.NO_SHOW -> false
        }
}
