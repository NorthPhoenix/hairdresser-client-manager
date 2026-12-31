package com.northphoenix.hairdresserclientmanager.ui.screens

import android.net.Uri
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.PersonAddAlt1
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.northphoenix.hairdresserclientmanager.R
import com.northphoenix.hairdresserclientmanager.data.AppointmentCreateSource
import com.northphoenix.hairdresserclientmanager.data.LocationType
import com.northphoenix.hairdresserclientmanager.domain.ImportedContact
import com.northphoenix.hairdresserclientmanager.state.AppViewModel
import com.northphoenix.hairdresserclientmanager.ui.HcmSnackbarHost
import com.northphoenix.hairdresserclientmanager.ui.components.Hairline
import com.northphoenix.hairdresserclientmanager.ui.components.ReturnEffect
import com.northphoenix.hairdresserclientmanager.ui.components.fittedTextStyle
import com.northphoenix.hairdresserclientmanager.ui.theme.HcmColors
import java.time.LocalDate
import kotlinx.coroutines.delay

internal object Routes {
    const val MAIN = "main"

    /** Set on the main screen's entry by a screen above it, before going back to it: the tab it then shows. */
    const val OPEN_TAB = "openTab"
    const val SERVICES = "services"
    const val EARNINGS = "earnings"
    const val RELEASES = "releases"
    const val CALENDAR_INTEGRATION = "calendar-integration"
    const val APPOINTMENT = "appointment/{id}"
    const val NEW_APPOINTMENT = "appointment-new?date={date}&client={client}&others={others}&place={place}&address={address}&source={source}"

    /**
     * The Client editor: a new Client without an id, an existing one with it. A new Client can open
     * with the details of a contact shared to the app ([newClient]).
     */
    const val CLIENT = "client?id={id}&name={name}&phone={phone}&email={email}&address={address}"
    const val CONTACT_IMPORT = "clients-import"

    /**
     * Set on a Client editor's entry by the editor: the id of the Client its form shows while the
     * Client is saved and nothing has been changed in the form since; null otherwise.
     */
    const val UNCHANGED_CLIENT = "unchangedClient"

    /** Between the ids of [newAppointment]'s other Clients, which never hold one. */
    const val OTHERS_SEPARATOR = ","

    /** The Client Profile, read-only, with the way to the editor. */
    const val CLIENT_PROFILE = "client-profile/{id}"

    fun appointment(id: String) = "appointment/$id"

    /**
     * [clientId], [place] and [address] are what "Book again" on a Client Profile opens the form
     * with; on an Appointment's screen, [others] too: the Appointment's other Clients. [source] is
     * where it is opened from, for the server's log.
     */
    fun newAppointment(
        source: AppointmentCreateSource,
        date: LocalDate?,
        clientId: String? = null,
        place: LocationType? = null,
        address: String? = null,
        others: List<String> = emptyList(),
    ): String {
        val arguments = listOfNotNull(
            date?.let { "date=$it" },
            clientId?.let { "client=" + Uri.encode(it) },
            others.takeIf { it.isNotEmpty() }?.let { ids -> "others=" + ids.joinToString(OTHERS_SEPARATOR) { Uri.encode(it) } },
            place?.let { "place=" + it.name },
            address?.let { "address=" + Uri.encode(it) },
            "source=" + source.name,
        )

        return "appointment-new" + if (arguments.isEmpty()) "" else arguments.joinToString("&", prefix = "?")
    }

    /** The arguments of [NEW_APPOINTMENT], each one null when [newAppointment] left it out. */
    val newAppointmentArguments = listOf("date", "client", "others", "place", "address", "source").map { name ->
        navArgument(name) { type = NavType.StringType; nullable = true; defaultValue = null }
    }

    /** Where the form of [NEW_APPOINTMENT] with these [arguments] was opened from; null for a value this version does not know. */
    fun sourceOf(arguments: Bundle?): AppointmentCreateSource? =
        arguments?.getString("source")?.let { source -> AppointmentCreateSource.entries.firstOrNull { it.name == source } }

    fun client(id: String?) = "client" + (id?.let { "?id=$it" } ?: "")

    fun newClient(shared: ImportedContact): String {
        val arguments = listOfNotNull(
            shared.name?.let { "name=" + Uri.encode(it) },
            shared.phone?.let { "phone=" + Uri.encode(it) },
            shared.email?.let { "email=" + Uri.encode(it) },
            shared.address?.let { "address=" + Uri.encode(it) },
        )

        return "client" + if (arguments.isEmpty()) "" else arguments.joinToString("&", prefix = "?")
    }

    fun clientProfile(id: String) = "client-profile/$id"

    /**
     * Set on an Appointment's entry by the form that has just created it: its screen opens with the
     * sheet that adds Services (see AppointmentDraft.opensAddingServices), once.
     */
    const val ADD_SERVICES = "addServices"
}

private enum class MainTab(@StringRes val label: Int, val icon: ImageVector) {
    TODAY(R.string.tab_today, Icons.Rounded.WbSunny),
    CALENDAR(R.string.tab_calendar, Icons.Rounded.CalendarMonth),
    CLIENTS(R.string.tab_clients, Icons.Rounded.Group),
    PROFILE(R.string.tab_profile, Icons.Rounded.Settings),
}

@Composable
fun MainNavigation(viewModel: AppViewModel) {
    val navController = rememberNavController()

    // Back in front: the lists may have been changed elsewhere meanwhile. A screen that shows one
    // item (an Appointment, a Client's history) asks for it again itself when it comes into view.
    // Also when Android built the screen again for a settings change made meanwhile (the dark theme at sunset).
    ReturnEffect { viewModel.refreshOnReturn() }

    // In view: the Stylist's day can end, at midnight in the Stylist's timezone. A new timezone has another midnight to wait for.
    // The clock is looked at before the first wait too: Android may have built the screen again, around lists that are of yesterday.
    val lifecycleOwner = LocalLifecycleOwner.current
    val zone by viewModel.zone.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel, lifecycleOwner, zone) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                viewModel.checkDay()
                delay(viewModel.millisUntilDayCheck())
            }
        }
    }

    // A contact shared to the app from another one opens as a new Client, on top of whatever is open,
    // once the app is in view. One with nothing in it to import is said so instead.
    val sharedContact by viewModel.sharedContact.collectAsStateWithLifecycle()

    LaunchedEffect(sharedContact) {
        val shared = viewModel.takeSharedContact() ?: return@LaunchedEffect

        if (shared.hasFields) {
            navController.navigate(Routes.newClient(shared))
        } else {
            viewModel.notify(R.string.share_contact_empty, isError = true)
        }
    }

    // «Записать» on the notice that a new Client is saved or imported (see [BookNewClient]).
    LaunchedEffect(viewModel) {
        viewModel.appointmentCreationRequests.collect { clientId ->
            val top = navController.currentBackStackEntry
            val step = BookNewClient.step(
                clientId,
                appointmentFormOpen = navController.hasAppointmentForm(),
                unchangedOnTop = top?.savedStateHandle?.get<String>(Routes.UNCHANGED_CLIENT),
            )

            if (step == BookNewClient.Step.IN_PLACE_OF_FORM) {
                navController.popBackStack()
            }
            if (step != BookNewClient.Step.NONE) {
                navController.navigate(Routes.newAppointment(AppointmentCreateSource.CLIENT_SAVED_NOTICE, null, clientId))
            }
        }
    }

    NavHost(
        navController,
        startDestination = Routes.MAIN,
        modifier = Modifier.fillMaxSize(),
        // A back swipe moves the screen with the finger instead of the library's shrinking one.
        predictivePopEnterTransition = { edge -> BackSwipe.comeBack(edge) },
        predictivePopExitTransition = { edge -> BackSwipe.leave(edge) },
    ) {
        composable(Routes.MAIN) { entry ->
            val openTab by entry.savedStateHandle.getStateFlow<String?>(Routes.OPEN_TAB, null).collectAsStateWithLifecycle()

            MainScreen(
                viewModel,
                open = { route -> navController.from(entry) { navigate(route) } },
                openTab = MainTab.entries.firstOrNull { it.name == openTab },
                onTabOpened = { entry.savedStateHandle[Routes.OPEN_TAB] = null },
            )
        }
        composable(Routes.EARNINGS) { entry ->
            EarningsScreen(
                viewModel,
                onBack = { navController.from(entry) { popBackStack() } },
                // Back to the main screen, on the Today tab, where the Appointments waiting for an outcome are marked.
                onOpenToday = {
                    navController.from(entry) {
                        previousBackStackEntry?.savedStateHandle?.set(Routes.OPEN_TAB, MainTab.TODAY.name)
                        popBackStack()
                    }
                },
            )
        }
        composable(Routes.RELEASES) { entry ->
            ReleasesScreen(viewModel, onBack = { navController.from(entry) { popBackStack() } })
        }
        composable(Routes.CALENDAR_INTEGRATION) { entry ->
            CalendarIntegrationScreen(viewModel, onBack = { navController.from(entry) { popBackStack() } })
        }
        composable(Routes.SERVICES) { entry ->
            ServiceMenuScreen(viewModel, onBack = { navController.from(entry) { popBackStack() } })
        }
        composable(
            Routes.APPOINTMENT,
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { entry ->
            val justCreated by entry.savedStateHandle.getStateFlow(Routes.ADD_SERVICES, false).collectAsStateWithLifecycle()

            AppointmentDetailScreen(
                viewModel = viewModel,
                appointmentId = entry.arguments?.getString("id").orEmpty(),
                onBack = { navController.from(entry) { popBackStack() } },
                onOpenClient = { navController.from(entry) { navigate(Routes.clientProfile(it)) } },
                // Not over a form of Appointment Creation (a shared contact opens on top of whatever is open, and its
                // Appointments open from there): «Записать снова» would open a second one.
                onBookAgain = if (remember(entry) { navController.hasAppointmentFormUnderTop() }) {
                    null
                } else {
                    { again ->
                        navController.from(entry) {
                            navigate(
                                Routes.newAppointment(
                                    AppointmentCreateSource.APPOINTMENT_AGAIN,
                                    null,
                                    again.primaryClientId,
                                    again.place.locationType,
                                    again.place.address,
                                    again.additionalClientIds,
                                ),
                            )
                        }
                    }
                },
                justCreated = justCreated,
                onOpened = { entry.savedStateHandle[Routes.ADD_SERVICES] = false },
            )
        }
        composable(Routes.NEW_APPOINTMENT, arguments = Routes.newAppointmentArguments) { entry ->
            NewAppointmentScreen(
                viewModel = viewModel,
                initialDate = entry.arguments?.getString("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
                initialClientId = entry.arguments?.getString("client"),
                initialAdditionalClientIds = entry.arguments?.getString("others")?.split(Routes.OTHERS_SEPARATOR)?.filter { it.isNotBlank() }.orEmpty(),
                initialLocationType = entry.arguments?.getString("place")?.let { place -> LocationType.entries.firstOrNull { it.name == place } },
                initialAddress = entry.arguments?.getString("address"),
                source = Routes.sourceOf(entry.arguments),
                onBack = { navController.from(entry) { popBackStack() } },
                onCreated = { appointment ->
                    navController.from(entry) {
                        popBackStack()
                        navigate(Routes.appointment(appointment.id))
                        currentBackStackEntry?.savedStateHandle?.set(Routes.ADD_SERVICES, true)
                    }
                },
            )
        }
        composable(Routes.CONTACT_IMPORT) { entry ->
            ContactImportScreen(viewModel, onBack = { navController.from(entry) { popBackStack() } })
        }
        composable(
            Routes.CLIENT,
            arguments = listOf("id", "name", "phone", "email", "address").map { name ->
                navArgument(name) { type = NavType.StringType; nullable = true; defaultValue = null }
            },
        ) { entry ->
            val arguments = entry.arguments

            ClientEditorScreen(
                viewModel = viewModel,
                clientId = arguments?.getString("id"),
                shared = ImportedContact(
                    name = arguments?.getString("name"),
                    phone = arguments?.getString("phone"),
                    email = arguments?.getString("email"),
                    address = arguments?.getString("address"),
                ).takeIf { it.hasFields },
                onBack = { navController.from(entry) { popBackStack() } },
                onOpenAppointment = { id -> navController.from(entry) { navigate(Routes.appointment(id)) } },
                // Not over a form of Appointment Creation (a shared contact opens on top of whatever is open): «Записать» would open none.
                offersToBook = remember(entry) { !navController.hasAppointmentFormUnderTop() },
                onUnchanged = { id -> entry.savedStateHandle[Routes.UNCHANGED_CLIENT] = id },
                // The Client Profile the editor was opened from has no Client left to show.
                onDeleted = {
                    navController.from(entry) {
                        popBackStack()
                        if (currentBackStackEntry?.destination?.route == Routes.CLIENT_PROFILE) {
                            popBackStack()
                        }
                    }
                },
            )
        }
        composable(
            Routes.CLIENT_PROFILE,
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { entry ->
            val clientId = entry.arguments?.getString("id").orEmpty()

            ClientProfileScreen(
                viewModel = viewModel,
                clientId = clientId,
                onBack = { navController.from(entry) { popBackStack() } },
                onEdit = { navController.from(entry) { navigate(Routes.client(clientId)) } },
                onBookAgain = { rebooking, again ->
                    navController.from(entry) {
                        val source = if (again) AppointmentCreateSource.CLIENT_PROFILE_AGAIN else AppointmentCreateSource.CLIENT_PROFILE
                        navigate(Routes.newAppointment(source, null, clientId, rebooking?.locationType, rebooking?.address))
                    }
                },
                onOpenAppointment = { id -> navController.from(entry) { navigate(Routes.appointment(id)) } },
                onOpenClient = { id -> navController.from(entry) { navigate(Routes.clientProfile(id)) } },
                // This Client was merged into the other one: their profile takes this one's place.
                onMerged = { keptId ->
                    if (keptId != clientId) {
                        navController.from(entry) {
                            popBackStack()
                            navigate(Routes.clientProfile(keptId))
                        }
                    }
                },
            )
        }
    }
}

/**
 * What «Записать» on the notice that a new Client is saved, from the Client form or by a Contact Import
 * of one contact, does with the screens that are open: Appointment Creation with that Client, on top of
 * whatever is open (after an import, usually the Clients View it went back to). The Client form the Client
 * was saved in gives way to it when nothing has been changed in it since, so that Back from the
 * new Appointment goes where the Stylist came from and nothing typed is lost. While the form of
 * Appointment Creation is open already, anywhere under the top screen, nothing opens: a second one
 * would leave the first behind it, filled in, to be created again by mistake. A Client form opened
 * on top of one (from a contact shared to the app) does not offer «Записать» at all.
 */
internal object BookNewClient {
    enum class Step {
        /** Appointment Creation on top of what is open. */
        ON_TOP,

        /** Appointment Creation in place of the Client form on top. */
        IN_PLACE_OF_FORM,

        /** Nothing. */
        NONE,
    }

    /** [unchangedOnTop]: the Client the screen on top shows as saved with nothing changed, when it is a Client form. */
    fun step(clientId: String, appointmentFormOpen: Boolean, unchangedOnTop: String?): Step = when {
        appointmentFormOpen -> Step.NONE
        unchangedOnTop == clientId -> Step.IN_PLACE_OF_FORM
        else -> Step.ON_TOP
    }
}

/** Whether a form of Appointment Creation is open, on top or under other screens. */
private fun NavHostController.hasAppointmentForm(): Boolean = runCatching { getBackStackEntry(Routes.NEW_APPOINTMENT) }.isSuccess

/**
 * Whether a form of Appointment Creation is open under the screen being drawn, not on top: while
 * the Stylist swipes back from a form (predictive back), the screen under it is drawn before the
 * form has left. A screen is drawn only on top or right under the top, so a form that is not on top
 * is under it.
 */
private fun NavHostController.hasAppointmentFormUnderTop(): Boolean =
    runCatching { getBackStackEntry(Routes.NEW_APPOINTMENT) }.getOrNull()?.let { it != currentBackStackEntry } ?: false

/**
 * Navigates from [entry]'s screen only while that screen is still the one on top. Every screen
 * leaves and opens other screens through here, so each of them does it once: the back stack
 * changes with the first tap, and a second tap during the transition, on Back or on whatever
 * opens a screen, finds another screen on top and does nothing. The same goes for a callback that
 * arrives after the Stylist has left (a save that finishes late), which would otherwise act on the
 * screen underneath.
 */
private fun NavHostController.from(entry: NavBackStackEntry, action: NavHostController.() -> Unit) {
    if (currentBackStackEntry?.id == entry.id) {
        action()
    }
}

/** [openTab]: a tab a screen above asked for on the way back, shown once, then [onTabOpened]. */
@Composable
private fun MainScreen(viewModel: AppViewModel, open: (route: String) -> Unit, openTab: MainTab?, onTabOpened: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(MainTab.TODAY) }

    LaunchedEffect(openTab) {
        if (openTab != null) {
            tab = openTab
            onTabOpened()
        }
    }
    // What a tab holds (search text, list position, an unsaved Settings draft) is kept while another tab is shown.
    val tabStates = rememberSaveableStateHolder()
    val openAppointment: (String) -> Unit = { id -> open(Routes.appointment(id)) }
    val calendarDate by viewModel.calendarDate.collectAsStateWithLifecycle()
    val saving by viewModel.saving.collectAsStateWithLifecycle()
    // The tab labels get smaller together, as far as the longest of them needs to stay whole in its tab.
    val tabLabels = MainTab.entries.map { stringResource(it.label) }
    val barWidth = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val tabLabelStyle = fittedTextStyle(tabLabels, MaterialTheme.typography.labelMedium, tabLabelWidth(barWidth, tabLabels.size))

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { HcmSnackbarHost() },
        bottomBar = {
            Column {
                Hairline()
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                    MainTab.entries.forEach { item ->
                        NavigationBarItem(
                            selected = tab == item,
                            onClick = { tab = item },
                            icon = { Icon(item.icon, contentDescription = null, modifier = Modifier.size(24.dp)) },
                            // One line at every font size. The ellipsis is for a tab too narrow for its label at any readable size.
                            label = { Text(stringResource(item.label), style = tabLabelStyle, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            when (tab) {
                MainTab.TODAY -> NewFab(stringResource(R.string.new_appointment_title), Icons.Rounded.Add) { open(Routes.newAppointment(AppointmentCreateSource.HOME, null)) }
                MainTab.CALENDAR -> NewFab(stringResource(R.string.new_appointment_title), Icons.Rounded.Add) { open(Routes.newAppointment(AppointmentCreateSource.CALENDAR, calendarDate)) }
                MainTab.CLIENTS -> NewFab(stringResource(R.string.new_client_action), Icons.Rounded.PersonAddAlt1) { open(Routes.client(null)) }
                MainTab.PROFILE -> Unit
            }
        },
    ) { padding ->
        // The tab bar's part of the screen is taken off here, so a tab that makes room for the keyboard makes room for the rest of it only.
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            tabStates.SaveableStateProvider(tab.name) {
                when (tab) {
                    MainTab.TODAY -> TodayScreen(viewModel, openAppointment, onOpenCalendarIntegration = { open(Routes.CALENDAR_INTEGRATION) })
                    MainTab.CALENDAR -> CalendarScreen(viewModel, openAppointment)
                    MainTab.CLIENTS -> ClientsScreen(viewModel, onOpenClient = { open(Routes.clientProfile(it)) }, onImport = { open(Routes.CONTACT_IMPORT) })
                    MainTab.PROFILE -> ProfileScreen(
                        viewModel,
                        onOpenServiceMenu = { open(Routes.SERVICES) },
                        onOpenEarnings = { open(Routes.EARNINGS) },
                        onOpenReleases = { open(Routes.RELEASES) },
                        onOpenCalendarIntegration = { open(Routes.CALENDAR_INTEGRATION) },
                    )
                }
            }
            BusyBar(saving, Modifier.align(Alignment.TopCenter))
        }
    }
}

/**
 * The width a label has in its tab of the [NavigationBar]. The bar shares its width among the tabs
 * with 8 dp between them: Material's own measure, which it does not expose. 4 dp are kept clear at
 * both edges of a tab, as some releases of Material do themselves and others leave to the label,
 * and one more dp for the rounding to whole pixels.
 */
internal fun tabLabelWidth(barWidth: Dp, tabs: Int): Dp = (barWidth - 8.dp * (tabs - 1)) / tabs - 4.dp * 2 - 1.dp

@Composable
fun NewFab(text: String, icon: ImageVector, onClick: () -> Unit) {
    ExtendedFloatingActionButton(
        onClick = onClick,
        // The extended FAB does not expose its label to accessibility services on its own.
        modifier = Modifier.semantics { contentDescription = text },
        containerColor = HcmColors.Ink,
        contentColor = HcmColors.Surface,
        shape = MaterialTheme.shapes.large,
        elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 3.dp, pressedElevation = 1.dp),
        icon = { Icon(icon, contentDescription = null) },
        text = { Text(text, style = MaterialTheme.typography.labelLarge) },
    )
}

/**
 * Thin progress line shown while a change is being saved, also one the screen shows already
 * (`viewModel.saving`). It is the only sign of such a change: nothing is disabled by it.
 */
@Composable
fun BusyBar(saving: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(saving, modifier = modifier.fillMaxWidth(), enter = fadeIn(), exit = fadeOut()) {
        LinearProgressIndicator(
            Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.primaryContainer,
        )
    }
}

