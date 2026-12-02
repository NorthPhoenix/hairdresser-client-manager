package com.northphoenix.hairdresserclientmanager.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.northphoenix.hairdresserclientmanager.R
import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.data.LocationType
import com.northphoenix.hairdresserclientmanager.domain.AppointmentDraft
import com.northphoenix.hairdresserclientmanager.domain.NightStart
import com.northphoenix.hairdresserclientmanager.ui.LocalTimeFormat
import com.northphoenix.hairdresserclientmanager.ui.components.Hairline
import com.northphoenix.hairdresserclientmanager.ui.components.HcmBottomSheet
import com.northphoenix.hairdresserclientmanager.ui.components.PrimaryButton
import com.northphoenix.hairdresserclientmanager.ui.components.SwitchRow
import java.time.LocalDate

/**
 * Edit Appointment: the day, the times and the place of an Appointment that exists, with the
 * fields and the rules of Appointment Creation.
 *
 * The form is filled from the Appointment when the sheet opens. A part of it starts again from the
 * Appointment when that part changes underneath it, so the form never puts back a time or a place
 * that was changed elsewhere in the meantime. [onSave] gets the times only when the Stylist changed
 * them (see [AppointmentDraft.editedTimes]), the location only when it is sent (null for a place
 * that is kept, see [AppointmentDraft.keepsPlace]), and the at-home address only when it is the
 * Stylist's own, with whether to save it as the address of a primary Client who has none
 * ([AppointmentDraft.offersSavingAddress]); [onRefused] gets the reason, a string resource, for
 * times that cannot be saved.
 */
@Composable
internal fun EditAppointmentSheet(
    appointment: Appointment,
    today: LocalDate,
    busy: Boolean,
    onDismiss: () -> Unit,
    onRefused: (Int) -> Unit,
    onSave: (times: AppointmentDraft.Times.Valid?, locationType: LocationType?, ownAddress: String?, saveAddressToClient: Boolean) -> Unit,
) {
    val format = LocalTimeFormat.current
    val saved = AppointmentDraft.saved(appointment, format)
    val primaryClientAddress = appointment.participants.firstOrNull { it.isPrimary }?.address

    // The day and the times are the Appointment's in the Stylist's timezone: in another timezone they are other ones.
    val zone = format.zone.id
    var date by rememberSaveable(appointment.id, appointment.startsAt, appointment.endsAt, zone) { mutableStateOf(saved.date) }
    var startTime by rememberSaveable(appointment.id, appointment.startsAt, appointment.endsAt, zone) { mutableStateOf(saved.startTime) }
    var endTime by rememberSaveable(appointment.id, appointment.startsAt, appointment.endsAt, zone) { mutableStateOf(saved.endTime) }
    var locationType by rememberSaveable(appointment.id, appointment.locationType, appointment.customLocationAddress) { mutableStateOf(saved.locationType) }
    // What the Stylist typed into the at-home address field. Null shows the primary Client's address, as in Appointment Creation.
    var typedAddress by rememberSaveable(appointment.id, appointment.locationType, appointment.customLocationAddress) { mutableStateOf(saved.ownAddress) }
    var saveAddressToClient by rememberSaveable(appointment.id, appointment.locationType, appointment.customLocationAddress) {
        mutableStateOf(AppointmentDraft.savesAddressAtFirst(saved))
    }
    var picker by rememberSaveable { mutableStateOf<AppointmentTimeField?>(null) }

    val ownAddress = AppointmentDraft.ownAddress(typedAddress, primaryClientAddress)
    // An Appointment with an outcome keeps the place it had, and the form shows that address, until the Stylist changes the place here.
    val placeKept = AppointmentDraft.keepsPlace(saved, locationType, typedAddress)
    // Only for an address that is sent: a kept place sends none.
    val offersSavingAddress = !placeKept && AppointmentDraft.offersSavingAddress(locationType, ownAddress, primaryClientAddress)

    fun save() {
        val place = { times: AppointmentDraft.Times.Valid? ->
            onSave(times, locationType.takeUnless { placeKept }, ownAddress.takeIf { locationType == LocationType.AT_HOME }, offersSavingAddress && saveAddressToClient)
        }

        when (val times = AppointmentDraft.editedTimes(saved, date, startTime, endTime, format)) {
            AppointmentDraft.Times.StartSkipped -> onRefused(R.string.appointment_start_time_skipped)
            AppointmentDraft.Times.EndSkipped -> onRefused(R.string.appointment_end_time_skipped)
            AppointmentDraft.Times.EndNotAfterStart -> onRefused(R.string.appointment_end_before_start)
            is AppointmentDraft.Times.Valid -> place(times)
            null -> place(null)
        }
    }

    HcmBottomSheet(title = stringResource(R.string.edit_appointment), onDismiss = onDismiss) {
        AppointmentTimeFields(
            date = date,
            startTime = startTime,
            endTime = endTime,
            endDate = AppointmentDraft.editedEndDate(saved, date, startTime, endTime),
            onOpen = { picker = it },
            onClearEnd = { endTime = null },
            onDayTime = {
                NightStart.moved(startTime, endTime)?.let {
                    startTime = it.start
                    endTime = it.end
                }
            },
            movingAppointmentId = appointment.id,
        )
        Hairline()
        AppointmentLocationFields(
            locationType = locationType,
            onLocationType = {
                locationType = it
                // An address that is not the Stylist's own does not stay for the other kind of place.
                typedAddress = ownAddress
            },
            address = if (placeKept) appointment.locationAddress else AppointmentDraft.shownAddress(typedAddress, primaryClientAddress),
            onAddress = { typedAddress = it },
        )
        if (offersSavingAddress) {
            SwitchRow(stringResource(R.string.appointment_address_save_to_client), checked = saveAddressToClient, onCheckedChange = { saveAddressToClient = it })
        }
        PrimaryButton(stringResource(R.string.save_appointment_time_and_place), onClick = ::save, modifier = Modifier.fillMaxWidth(), loading = busy)
    }

    AppointmentTimePicker(
        open = picker,
        date = date,
        startTime = startTime,
        endTime = endTime,
        today = today,
        onDismiss = { picker = null },
        onDate = { date = it },
        onStartTime = { startTime = it },
        onEndTime = { endTime = it },
        movingAppointmentId = appointment.id,
    )
}
