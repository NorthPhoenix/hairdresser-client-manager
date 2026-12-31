package com.northphoenix.hairdresserclientmanager.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Wire models for the tRPC API in packages/api. Field names match the JSON exactly.

@Serializable
enum class Language(val tag: String) {
    @SerialName("ru")
    RU("ru"),

    @SerialName("en")
    EN("en"),
}

@Serializable
enum class AppointmentStatus(val wire: String) {
    @SerialName("scheduled")
    SCHEDULED("scheduled"),

    @SerialName("completed")
    COMPLETED("completed"),

    @SerialName("canceled")
    CANCELED("canceled"),

    @SerialName("noShow")
    NO_SHOW("noShow"),
}

@Serializable
enum class LocationType(val wire: String) {
    @SerialName("inSalon")
    IN_SALON("inSalon"),

    @SerialName("atHome")
    AT_HOME("atHome"),
}

/**
 * Where in the app a save of a Client comes from, and how the Client form got its details. The server only writes it
 * into the request's event (`client.source` in docs/observability.md) and stores nothing of it.
 */
enum class ClientSaveSource(val wire: String) {
    /** The Client form, with nothing copied into it from a contact since it was opened or last saved. */
    FORM("form"),

    /** The Client form, with a contact shared to the app copied into it. */
    FORM_SHARED("form_shared"),

    /** The Client form, with a contact picked from the phone's contacts («Импорт из контактов») copied into it. */
    FORM_PICKED("form_picked"),

    /** The list of the phone's contacts to tick from the Clients View, one Client a save (also a contact ticked alone). */
    CONTACT_LIST_IMPORT("contact_list_import"),

    /** A Client made from just a name, for a Family. */
    FAMILY_MEMBER("family_member"),

    /** A Client made from just a name and added to an Appointment. */
    APPOINTMENT_CLIENT("appointment_client"),

    /** The Client Profile's offer of who recommended the Client (Referrer), taken. */
    PROFILE_REFERRER("profile_referrer"),
}

/**
 * Where the form of Appointment Creation was opened from, for the server's log only (never stored):
 * which ways to book the Stylist uses. What the form opened with may be changed before the save.
 */
enum class AppointmentCreateSource(val wire: String) {
    /** The Home View's button. */
    HOME("home"),

    /** The Calendar View's button, for the day selected there. */
    CALENDAR("calendar"),

    /** A Client Profile's «Записать», for a Client without a visit. */
    CLIENT_PROFILE("client_profile"),

    /** A Client Profile's «Записать снова». */
    CLIENT_PROFILE_AGAIN("client_profile_again"),

    /** «Записать снова» on an Appointment's screen. */
    APPOINTMENT_AGAIN("appointment_again"),

    /** «Записать» on the notice that a new Client is saved or imported. */
    CLIENT_SAVED_NOTICE("client_saved_notice"),
    ;

    companion object {
        /** A Client Profile's button, by what it said: «Записать снова» ([again]) or «Записать». */
        fun ofProfileButton(again: Boolean): AppointmentCreateSource = if (again) CLIENT_PROFILE_AGAIN else CLIENT_PROFILE
    }
}

@Serializable
enum class PhotoCategory(val wire: String) {
    @SerialName("before")
    BEFORE("before"),

    @SerialName("after")
    AFTER("after"),

    @SerialName("other")
    OTHER("other"),
}

@Serializable
enum class PhotoStatus {
    @SerialName("pendingUpload")
    PENDING_UPLOAD,

    @SerialName("stored")
    STORED,

    @SerialName("failed")
    FAILED,
}

@Serializable
data class Stylist(
    val id: String,
    val language: Language,
    val timezone: String,
    val salonAddress: String = "",
    val onboardingCompletedAt: String? = null,
    /** When the settings were last saved, as the server states it: the version a save names (see [HcmApi.saveSettings]). */
    val updatedAt: String? = null,
    /**
     * Whether the server has photo storage. It is about the server, not the Stylist: without it no
     * Appointment Photo can be added, and the app says so instead of offering an upload that cannot
     * work. A server that does not say (an older one) has it.
     */
    val photoStorageConfigured: Boolean = true,
) {
    val onboardingComplete: Boolean get() = onboardingCompletedAt != null
}

/**
 * What a Profile Share can show of the last completed Appointment, each for the Stylist to include
 * or leave out. [field] is its name in the API; [default] is what a new Profile Share starts with.
 */
enum class ShareChoice(val field: String, val default: Boolean) {
    COLOR_FORMULAS("includeColorFormulas", true),
    AFTER_PHOTOS("includeAfterPhotos", true),

    /** Before photos and other photos: one choice for both kinds. */
    OTHER_PHOTOS("includeOtherPhotos", false),
    ;

    companion object {
        val defaults: Set<ShareChoice> = entries.filter { it.default }.toSet()
    }
}

@Serializable
data class ProfileShare(
    val id: String,
    val token: String,
    val language: Language,
    val createdAt: String,
    val includeColorFormulas: Boolean = ShareChoice.COLOR_FORMULAS.default,
    val includeAfterPhotos: Boolean = ShareChoice.AFTER_PHOTOS.default,
    val includeOtherPhotos: Boolean = ShareChoice.OTHER_PHOTOS.default,
) {
    /** What the Stylist chose to show. */
    val included: Set<ShareChoice>
        get() = setOfNotNull(
            ShareChoice.COLOR_FORMULAS.takeIf { includeColorFormulas },
            ShareChoice.AFTER_PHOTOS.takeIf { includeAfterPhotos },
            ShareChoice.OTHER_PHOTOS.takeIf { includeOtherPhotos },
        )
}

@Serializable
data class ClientProfile(
    val id: String,
    val name: String,
    val language: Language,
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val note: String = "",
    val activeProfileShare: ProfileShare? = null,
    /** The Client who recommended this one ("По рекомендации"), and their name as the server last stated it. Null: nobody. */
    val referredById: String? = null,
    val referredByName: String? = null,
    /** The Family the Client is in (null: none), and their role in it as the Stylist typed it, such as "сын" (empty: none). */
    val familyId: String? = null,
    val familyRole: String = "",
    /** When the Client Profile was last saved, as the server states it: the version a save names (see [HcmApi.saveClient]). */
    val updatedAt: String? = null,
    /**
     * The other Clients the Stylist has said this one is not, although their phone numbers match. Only the
     * list says: null in the reply to a save, which does not change it.
     */
    val distinctFromIds: List<String>? = null,
)

/** A Client of a Family as `clientProfile.family` states them: with their role and how many visits (Completed Appointments) they have had. */
@Serializable
data class FamilyMember(
    val id: String,
    val name: String,
    val role: String = "",
    val visits: Int = 0,
)

/**
 * When a Client last came and when they come next, for the Clients View (`clientProfile.visitDates`):
 * the start of their latest Completed Appointment and of their first Scheduled one that had not
 * started when the server answered. The server lists only the Clients who have either.
 */
@Serializable
data class ClientVisitDates(
    val clientId: String,
    val lastVisitAt: String? = null,
    val nextAppointmentAt: String? = null,
)

/** A Client's Family: every Client in it, the Client too, oldest first. No Family: no one. */
@Serializable
data class ClientFamily(
    val familyId: String? = null,
    val members: List<FamilyMember> = emptyList(),
)

/** What a change of a Family has left: the Family the Client is in now, and every Client it touched, as they are now. */
@Serializable
data class FamilyChange(
    val familyId: String? = null,
    val clients: List<ClientProfile> = emptyList(),
)

/** What a merge of two Clients has left: the kept Client as they are now, and the Appointments it changed. */
@Serializable
data class ClientMergeResult(
    val client: ClientProfile,
    val removedId: String,
    val appointmentIds: List<String> = emptyList(),
)

// Every amount is whole cents in a Long: the totals of one Appointment can be more than an Int holds.

@Serializable
data class ServiceMenuItem(
    val id: String,
    val name: String,
    val defaultPriceCents: Long,
    /** One line, such as "Покраска в один цвет": the items of a group are its variants. Null: no group. */
    val group: String? = null,
    /** How many Services were started from this item. Only the menu's list says; a saved item does not. */
    val useCount: Int = 0,
    /** How many of those Services have a Color Formula. Only the menu's list says; a saved item does not. */
    val formulaCount: Int = 0,
    /** Whether this is the Travel Fee: added by itself to a Scheduled Appointment at home. At most one item is. */
    val travelFee: Boolean = false,
)

@Serializable
data class AppointmentParticipant(
    val clientId: String,
    val name: String,
    val address: String = "",
    val phone: String = "",
    val language: Language = Language.RU,
    val isPrimary: Boolean = false,
    val subtotalCents: Long = 0,
)

@Serializable
data class ColorFormula(
    val id: String,
    val formula: String,
    val placement: String = "",
)

@Serializable
data class AppointmentService(
    val id: String,
    val clientId: String,
    val menuItemId: String? = null,
    val name: String,
    val priceCents: Long,
    val note: String = "",
    val colorFormulas: List<ColorFormula> = emptyList(),
)

/**
 * A failed upload is a state without a reason: the app words it itself, in the Stylist's language.
 * Whatever text a reply may still carry for it is not read.
 */
@Serializable
data class AppointmentPhoto(
    val id: String,
    val clientId: String,
    val category: PhotoCategory,
    val status: PhotoStatus = PhotoStatus.STORED,
    val url: String = "",
    val thumbnailUrl: String = "",
)

@Serializable
data class Appointment(
    val id: String,
    val primaryClientId: String,
    val primaryClientName: String,
    val participants: List<AppointmentParticipant> = emptyList(),
    val services: List<AppointmentService> = emptyList(),
    val photos: List<AppointmentPhoto> = emptyList(),
    val serviceTotalCents: Long = 0,
    val finalTotalCents: Long = 0,
    val finalTotalCentsOverride: Long? = null,
    /**
     * The tip for the whole visit, apart from the price of the Services: [finalTotalCents] does not
     * include it. Null when no tip is recorded, and from a server that does not know tips.
     */
    val tipCents: Long? = null,
    val startsAt: String,
    val endsAt: String? = null,
    val status: AppointmentStatus,
    val locationType: LocationType,
    val locationAddress: String = "",
    /** The at-home address the Stylist typed. Empty when [locationAddress] is the salon's or the primary Client's. */
    val customLocationAddress: String = "",
    val note: String = "",
    val mapUrl: String? = null,
    /**
     * Only in the list of what can be copied into one Appointment (`appointment.completedSources`
     * for that target): how many Services a copy from this one adds to it.
     */
    val copyableServiceCount: Int = 0,
    /** Only in that list too: the Clients whose Services are copied, those attached to both Appointments. */
    val copyableClientIds: List<String> = emptyList(),
    /**
     * Only in that list too: the Services a copy from this one adds, which leave out its Travel
     * Fee. Null from a server older than the field.
     */
    val copyableServiceIds: List<String>? = null,
)

/** What the app reads of the reply of `appointment.copyServices`: how many Services the copy added. */
@Serializable
data class CopiedServices(val copiedServiceCount: Int? = null)

/**
 * What the app reads of the reply of `appointment.update`: the time and the place as they are
 * saved, and the other Scheduled Appointments the Appointment overlaps now that it was moved or
 * set back to Scheduled ([conflicts], which name an Appointment and have no Services or photos).
 */
@Serializable
data class UpdatedAppointment(
    val startsAt: String,
    val endsAt: String? = null,
    val locationType: LocationType,
    val locationAddress: String = "",
    val customLocationAddress: String = "",
    val mapUrl: String? = null,
    val conflicts: List<Appointment> = emptyList(),
    val travelFee: TravelFeeChange = TravelFeeChange(),
    /**
     * The primary Client as the Client list states them, when the edit saved the typed address to
     * them. Null when it did not, and from a server older than this answer.
     */
    val savedClient: ClientProfile? = null,
)

@Serializable
data class CreateAppointmentResult(
    val appointment: Appointment,
    val conflicts: List<Appointment> = emptyList(),
    val travelFee: TravelFeeChange = TravelFeeChange(),
    /**
     * The primary Client as the Client list states them, when the creation made them (a Client
     * created inline) or saved the typed address to them. Null when it did neither, and from a
     * server older than this answer.
     */
    val client: ClientProfile? = null,
)

/**
 * What the server did with the Travel Fee when an Appointment was created or changed place: the
 * Services it [added] (at home) or [removed] (back in the salon). Both empty when it did nothing,
 * also from a server that has no Travel Fee.
 */
@Serializable
data class TravelFeeChange(
    val added: List<AppointmentService> = emptyList(),
    val removed: List<AppointmentService> = emptyList(),
)

/**
 * One Appointment in a Client's Appointment history. [services] and [photos] are that Client's
 * alone, also in a group Appointment, and every photo is a stored one.
 */
@Serializable
data class ClientHistoryEntry(
    val id: String,
    val primaryClientName: String,
    val startsAt: String,
    val status: AppointmentStatus,
    /** Null from a server that does not say (an older one). */
    val primaryClientId: String? = null,
    /** Where it was, as on [Appointment]. Null from a server that does not say (an older one). */
    val locationType: LocationType? = null,
    val locationAddress: String = "",
    val customLocationAddress: String = "",
    /** Every Client of it, the primary one first. Empty from a server that does not say (an older one). */
    val participantClientIds: List<String> = emptyList(),
    /**
     * The sum of the prices of the Services of the whole visit, also of a group Appointment, whose
     * [services] here are this Client's alone. Null from a server that does not say (an older one).
     */
    val serviceTotalCents: Long? = null,
    /**
     * The custom total: the price of the Services of the whole visit, also of a group Appointment,
     * when the Stylist set one. Null when the Services are at their own prices, or from a server
     * that does not say (an older one).
     */
    val finalTotalCentsOverride: Long? = null,
    /** The tip for the whole visit, also of a group Appointment. Null when none is recorded. */
    val tipCents: Long? = null,
    /** The note of the whole visit, also of a group Appointment. Empty when it has none, or from a server that does not say (an older one). */
    val note: String = "",
    val services: List<AppointmentService> = emptyList(),
    val photos: List<AppointmentPhoto> = emptyList(),
)

@Serializable
data class ShareImage(val svg: String)

/** What the UploadThing route's `onUploadComplete` returns for an Appointment Photo. */
@Serializable
data class UploadedPhoto(
    val appointmentId: String? = null,
    val clientId: String? = null,
    val category: PhotoCategory? = null,
    val fileKey: String? = null,
    val url: String? = null,
    val thumbnailUrl: String? = null,
)

/** What `stats.summary` answers for one period (Итоги). The days are the Stylist's, "2026-10-21". */
@Serializable
data class EarningsSummary(
    val firstDay: String,
    val lastDay: String,
    /** Whether now is in the period. */
    val isCurrent: Boolean = false,
    /** Completed Appointments: the price of their Services (a custom total replaces the sum) and their tips. */
    val earned: Earned = Earned(),
    /** How many Appointments were completed. */
    val visits: Int = 0,
    val averageCents: Long = 0,
    /** How many of those visits were at the Client's home. */
    val atHomeVisits: Int = 0,
    val canceled: Int = 0,
    val noShow: Int = 0,
    /** Scheduled from now to the end of the period. Null once the period is over. */
    val upcoming: Upcoming? = null,
    /**
     * Scheduled Appointments of the period whose start time has passed: waiting for an outcome, so
     * neither earned nor booked. Null from a server before it was sent.
     */
    val unresolved: Unresolved? = null,
    val topServices: List<TopService> = emptyList(),
) {
    @Serializable
    data class Earned(val totalCents: Long = 0, val servicesCents: Long = 0, val tipsCents: Long = 0)

    @Serializable
    data class Upcoming(val count: Int = 0, val totalCents: Long = 0)

    @Serializable
    data class Unresolved(val count: Int = 0, val totalCents: Long = 0)

    /** A Service, or the group of Service Menu Items it was started from, with what it brought in. */
    @Serializable
    data class TopService(val name: String, val revenueCents: Long = 0, val count: Int = 0)
}

/**
 * What each of the last few weeks, months or years earned (`stats.trend`), oldest first: the
 * period asked for and the ones right before it, without those over before the Stylist's first
 * Appointment.
 */
@Serializable
data class EarningsTrend(val periods: List<Period> = emptyList()) {
    /** One period: [earnedCents] is Earned as in [EarningsSummary.Earned.totalCents], from [visits] completed Appointments. */
    @Serializable
    data class Period(val firstDay: String, val lastDay: String = firstDay, val earnedCents: Long = 0, val visits: Int = 0)
}

/** The Android app's releases (`app.releases`): the latest one, every release newest first, and where the app is downloaded from. */
@Serializable
data class AppReleases(
    val latest: LatestRelease,
    val releases: List<AppRelease> = emptyList(),
    /** Null when the server has no download address: then the app offers no download. */
    val downloadUrl: String? = null,
)

@Serializable
data class LatestRelease(
    val versionCode: Int,
    val versionName: String,
    val date: String = "",
)

@Serializable
data class AppRelease(
    val versionCode: Int,
    val versionName: String,
    /** The day it was published, "2026-10-21". */
    val date: String = "",
    val notes: ReleaseNotes = ReleaseNotes(),
)

/** What a release changed, one line per thing the Stylist can see, in each of the app's languages. */
@Serializable
data class ReleaseNotes(
    val ru: List<String> = emptyList(),
    val en: List<String> = emptyList(),
)
