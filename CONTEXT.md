# Hairdresser Client Manager

This context describes the client-management domain for independent hair and beauty professionals managing client records, appointments, service history, photos, reminders, and shared client information.

## Language

**Stylist**:
The solo professional who uses the app to manage clients, appointments, visit history, photos, reminders, and shared client records. A Stylist can have one optional salon or business address and has a configurable timezone, always a named IANA timezone, that defaults from the device timezone.
_Avoid_: Hair dresser, hairdresser, provider, user

**Stylist Account Deletion**:
Not a v1 concept. Removing a Stylist account and all stylist-owned data is deferred beyond v1.
_Avoid_: Account closure, data purge

**Stylist Display Name**:
Not a v1 concept. Client-facing Stylist identity uses the Stylist account identity rather than a separate app-specific display name: the first and last name on the Stylist's sign-in account, when the account has them. The account's email address is a personal contact detail and never stands in for the name; an account without a name shows none.
_Avoid_: Business name, public name

**Stylist Availability**:
Not a v1 concept. The app does not manage business hours, availability rules, or booking constraints.
_Avoid_: Business hours, schedule rules, availability calendar

**Stylist Onboarding**:
A minimal first-use setup where the Stylist confirms timezone and can optionally add a salon or business address. Google Calendar, Stylist Reminders, and Service Menu Items are optional after onboarding.
_Avoid_: Setup wizard, account setup, profile setup

**Home View**:
The Stylist's default working view, focused on unresolved past Appointments and today's Appointments, with quick access to create Clients and Appointments. A scheduled Appointment on it whose start time has passed (every unresolved one, and one of today's once it has started) can be marked completed, canceled, or no-show straight from its card, without opening it; a day with two or more unresolved Appointments can have all of them marked completed at once. Right after either, the Stylist can undo it, which sets those Appointments back to scheduled by the usual rules, conflict warnings included, and leaves alone one whose outcome was changed elsewhere in the meantime. An unresolved Appointment leaves the view as soon as it is given an outcome, on its card or on its own screen, and only Appointments of today are ever listed as today's. Under today's, it lists tomorrow's scheduled Appointments (in the Stylist's timezone; the section is hidden when there are none), each with a one-tap Client Reminder to the primary Client when that Client has a phone, the time of the last reminder when there was one, and a "Remind all" in the section header that sends the day's reminders in one go (see Client Reminder).
_Avoid_: Dashboard, landing page, overview

**Clients View**:
The Stylist's list and search view for finding, creating, importing, and opening Client Profiles. Each Client's row, here and wherever a Client is picked from a list, shows the name on up to three lines, cutting only a name longer than that, since what follows the first name ("Наташа от Лены") is how the Stylist tells Clients apart, then the phone number and the Client's language, which it names only when it is not the Stylist's. Each Client's row here also says, as the Client Profile counts them, when their next Appointment is ("Запись: завтра, 10:00"), or else how long ago their last visit was ("Последний визит: 3 недели назад"), or that they have had no visit yet. Its search, and the search wherever a Client is picked from a list or a contact to import, finds a name in either alphabet, as the Stylist's Clients are saved both ways: «Ольга» finds "Olga Smith" and "Julia" finds «Юлия Петрова», and «Юлия» finds a Client saved as "Yulia", "Julia" or "Iuliia" alike, as it does for most of the usual ways of writing a Russian name in Latin letters. A name in the other alphabet is found from the start of one of its words; a name written only in the alphabet of the search is found as typed.
_Avoid_: Contacts view, customer list, address book

**Client**:
A person whose relationship, contact details, appointments, visit history, notes, photos, and shared records are managed by exactly one Stylist. In v1, a Client has one display name on a single line with at least one visible character, has an editable language that defaults from the Stylist's current language at creation, and may have one primary phone number, one email address in the form of an email address, and one address.
_Avoid_: Customer, guest, contact

**Appointment**:
A scheduled or completed session between a Stylist and one or more Clients, with one primary Client and optional additional Clients. An Appointment has a start time in the Stylist's timezone, can optionally have an end time, start time, end time, and location stay editable after creation, scheduled Appointments produce conflict warnings that name the overlapping Appointments when an Appointment is created, moved, or set back to scheduled, using a 30-minute minimum duration when no end time is set, past scheduled Appointments remain unresolved until the Stylist marks an outcome, can have zero or more Services, can be completed with zero Services, outcome states remain editable, can have one appointment-level note, which the Client Profile history of each of its Clients shows above their Services, defaults to an in-salon location that shows the Stylist's salon address and follows changes to it while the Appointment is scheduled, can be changed to an at-home location using the primary Client address or a custom address, a custom address typed for a primary Client who has no address (a Client created inline included) can be saved as that Client's address in the same save, which the form offers under the address, switched on, when an Appointment is created or its place is edited (switched off when booking a Client again brings the address typed for an earlier visit, and when the edit opens at the address already typed for the Appointment, so that moving it does not save that address), and the Appointment is then at that Client's address, while a Client who has an address keeps it, an at-home Appointment without a custom address is at its primary Client's address: while it is scheduled it follows a change of that address (a first one and a removed one too), and set back to scheduled it takes the address the Client has then, as an in-salon one does with the salon's, and it takes the address of the new primary Client whenever its primary Client changes so a former primary Client's address never stays on it, can be scheduled, explicitly completed, canceled, or marked as a no-show, the price of its Services defaults to the sum of Service prices and can be overridden by the Stylist with a custom total, which is the price of the Services and not a Tip, neither the sum of its Service prices nor an overridden total exceeds 9,999,999.99, it can have one Tip, and what it comes to is the price of its Services and its Tip together, the Client Profile history shows each charged visit as a receipt that adds up to what the visit came to: each of the Client's Services at its own price, the other Clients' Services of a group Appointment as one line, the discount or surcharge a custom total makes, the Tip, and the total under them, while a canceled or no-show visit shows its Services without amounts, each Client's subtotal is derived from that Client's Services, the primary Client can be changed to another Client attached to the Appointment and is always one of its Clients, Clients are listed with the primary Client first and then in the order they were added, a Client can be removed from the Appointment only when no Services or Appointment Photos are attached to that Client in the Appointment, and deletion removes its Services, Color Formulas, and Appointment Photos. Services are added for one of the Appointment's Clients at a time, picked as the one they are for; a Client can be added to the Appointment right there, an existing one or a minimal one made from just a name as in Appointment Creation, and is then the one picked. The Family of the Appointment's Clients is offered there first, one tap each. An Appointment with several Clients shows its Services under each Client, with what that Client's Services come to.
_Avoid_: Visit, session, booking

**Map Opening**:
A lightweight action that opens an Appointment address in Google Maps. Full route planning, geocoding, and map views are not v1 concepts.
_Avoid_: Navigation integration, route planning, map view

**Appointment Creation**:
The flow for creating a new Appointment. In v1, Appointment Creation supports creating a minimal Client inline and adding group Clients before saving. Booking a Client from their Client Profile starts it with that Client as the primary Client, and once the Client has had a visit («Записать снова»), at the place of their last visit: in the salon, at the address the Stylist typed for it, at the address the Client has now when it was at their own, or at the address of the other Client it was at. The screen of an Appointment offers «Записать снова» as well, whatever its status, because the next visit is often booked at the one going on, or right after a Client did not come: it starts Appointment Creation with that Appointment's Clients, its primary Client as the primary Client, at its place (in the salon, at the address the Stylist typed for it, or at the address the primary Client has now when it was at theirs); the day and time start as always; it is not offered on an Appointment opened while Appointment Creation is open under it. It copies no Services: Appointment Copying does that from the new Appointment. A new Client can be booked straight after being created: the notice that says the Client is saved offers «Записать», which opens Appointment Creation with that Client as the primary Client, in place of the Client form when nothing has been changed in it since. So does the notice of a Contact Import that has added one Client and left no contact undone (a contact ticked alone in the list), on top of the screen that is open then, the Clients View the import goes back to; one that has added several says only how many. It is not offered on a Client form opened while Appointment Creation is open (a contact shared to the app), and it never opens a second Appointment Creation. The form takes no Services, so once it is saved, also after booking a Client again, the new Appointment's screen opens with the sheet that adds them; closing it adds none, and Appointment Copying is still offered on the screen. When the Appointment overlaps another, the screen opens on the overlap warning instead, without the sheet. A start time at night, from 21:00 to before 6:00 in the Stylist's timezone, is most likely AM and PM mixed up, so the form, here and when an Appointment's time is edited, says so under the start time and offers the same time 12 hours away on the same day, with the end time moved by as much. A Scheduled Appointment that starts at night asks the same on its screen, until it is moved or the Stylist says the time is right, which that device remembers for that time; saving the form with the question showing counts as saying so. As a Client Reminder would send that time to the Client, its card in the Home View's tomorrow list asks too, with the same two answers, and "Remind all" starts with its reminder unchecked, saying why; sending it checked counts as saying the time is right.
_Avoid_: Booking flow, scheduling flow

**Recurring Appointment**:
Not a v1 concept. The app does not manage recurring appointment rules, skipped occurrences, or recurrence exceptions.
_Avoid_: Repeat booking, recurring series

**Appointment Copying**:
A convenience action that copies Services and Color Formulas, but not Appointment Photos, from any completed Appointment into another Appointment. Copying only applies to Clients already attached to both Appointments, so a completed Appointment can be copied from only when one of those Clients has Services in it, and the default is the last completed Appointment that can be copied from. It never copies a Service started from the Travel Fee: the Appointment copied into has the fee its own place gives it, so a completed Appointment in which those Clients had only the Travel Fee is not one to copy from. Copied Services and Color Formulas keep the order they have in the source, and copied details can be edited for the new Appointment.
_Avoid_: Recurrence, repeat appointment, template appointment

**Payment Tracking**:
Not a v1 concept. The app records prices, appointment totals and Tips, but does not track paid status, deposits, discounts, taxes, payment methods, invoices, or balances.
_Avoid_: Checkout, invoicing, balance tracking

**Tip**:
The money a Client gives the Stylist on top of the price of the Services of an Appointment, recorded by the Stylist as one amount for the whole Appointment, also for a group Appointment; an Appointment without one has no Tip recorded. A Tip is any amount up to 9,999,999.99, picked as $5, $10, $15 or $20 or typed, can be recorded on an Appointment in any state and without Services, and is apart from the price of the Services, which a custom total replaces and a Tip never changes. Every amount the app shows for an Appointment is the price of its Services and its Tip together, saying the Tip apart where there is room ("incl. $15 tip"), and the Client Profile history shows it as a line of its own above the visit's total. When a custom total is above the sum of the Service prices and no Tip is recorded, the Appointment offers the difference as the Tip: only the Stylist's Yes moves it into the Tip and clears the custom total, and her No is kept on that device for that Appointment. Profile Shares, Share Images and Client Reminders show no Tip.
_Avoid_: Gratuity, extra, surcharge

**Stylist Billing**:
Not a v1 concept. The app does not manage subscriptions, trials, paywalls, or stylist payment plans.
_Avoid_: Subscription, monetization, paywall

**Care Instructions**:
Not a v1 concept. The app does not manage a dedicated client-facing aftercare note.
_Avoid_: Aftercare note, care note, instructions

**Service**:
A type of work performed for exactly one Client during an Appointment, such as a haircut, root touch-up, toner, balayage, blowout, or extensions. A Service has a one-line name, with each run of spaces in it as one, records the actual price for that Appointment up to 9,999,999.99, can have one service-level note, its name, price, and note stay editable after it is added and an edit keeps its Color Formulas, and color details belong to the Service they describe when applicable.
_Avoid_: Work item, treatment, procedure

**Service Menu Item**:
A reusable service option configured by a Stylist with a default one-line name, a default price up to 9,999,999.99, and an optional one-line group, such as "Покраска в один цвет", whose items are its variants (by hair length or volume); each run of spaces in the name or the group counts as one, as in a Service's name. Two groups are the same group when their names differ only in letter case, "ё" and "е", or repeated spaces. The Service Menu lists its items in the order they were created, oldest first, in their groups, each group where its oldest item is, and the items without a group after the groups; editing an item does not move it. Inside its group an item goes by its name without the group's name at its start. A Service can start from a Service Menu Item or be added ad hoc, several Services can be started from Service Menu Items at once for one Client, each at its default price and in the order picked, appointment history stores the Service as it actually happened, and deleting a Service Menu Item does not change existing Services. Editing a Service started from an item of a group offers the group's other variants (never the Travel Fee, nor for a Service of it): picking one puts its name and default price in the form, and the saved Service counts as started from that item from then on, keeping its note and Color Formulas, so a variant settled during the Appointment (longer hair than booked) is changed in place rather than deleted and added again. In one such add an item can be picked more than once for the same Client, such as two children's haircuts under one Client, giving one Service each time, side by side; in one add the Travel Fee can be picked only once per Client. The items a Stylist uses most are the ones the most Services were started from.
_Avoid_: Template service, catalog item, category

**Travel Fee**:
The one Service Menu Item a Stylist may mark as the fee for going to a Client, such as "Выезд на дом к клиенту"; marking one unmarks any other. When a Scheduled Appointment is created at home or changes from in salon to at home, and it has no Service started from the Travel Fee, a Service from it is added at its default price for the primary Client, in the same save, unless that would take the Services total past the largest amount; when a Scheduled Appointment changes from at home to in salon, the Services started from the Travel Fee are removed. Only these changes of place add or remove it, so a Travel Fee the Stylist removed from an at-home Appointment stays removed until the Appointment changes to at home again, a change of primary Client adds no second one, and Appointment Copying copies none. The app says what was added or removed and offers to undo it. Completed, canceled, and no-show Appointments are never changed by it, a Travel Fee Service is a Service like any other once it is added (except that Appointment Copying leaves it out), and unmarking or deleting the Travel Fee changes no existing Service. The Travel Fee is not one of the items a Stylist uses most. While no item is the Travel Fee, an at-home Appointment with a Service started from an item named like one (a whole word such as "выезд", "дорога", "travel" or "trip") asks whether that item is the Travel Fee: "Yes" marks it, as the Service Menu does, and changes no existing Service; "No" is kept on the device, and that item is not asked about again.
_Avoid_: Travel charge, house-call fee, mileage

**Color Formula**:
The formula text and optional placement used for a Service. A Service can have multiple Color Formulas. The formula text can have several lines; Profile Share pages and Share Images keep its line breaks. Any Service can get one, but the Appointment offers it loudest where it is likely wanted: on a Service that has one, whose name names colour work, whose Service Menu Item has had a Color Formula on any Service started from it, or, for a Service without a menu item, whose name equals (without the difference of letter case, ё and е, and repeated spaces) the name of a Service that had one; every other Service keeps a small quiet button. So the offer learns from the Stylist's own formulas, and adding one formula to a Service makes its menu item prominent from then on.
_Avoid_: Dye, recipe, mix

**Color Formula Library**:
Not a v1 concept. Color Formulas live on Services, and reuse happens through Appointment Copying rather than a reusable formula catalog.
_Avoid_: Formula template, formula catalog, saved formula

**Appointment Photo**:
A photo stored by the app in its own photo storage and nowhere else, associated with an Appointment, and categorized as before, after, or other. Appointment Photos can be captured with the camera or selected from the gallery, can be attached to a specific Client in the Appointment, show upload failure state with retry or remove options, an Appointment can have multiple Appointment Photos in each category, an Appointment Photo category can be changed, and an Appointment Photo can be deleted independently. Deleting an Appointment Photo, or the Appointment or Client it belongs to, also deletes its file from photo storage. Photo storage takes JPEG files only, which is what the app makes of every picture, and a failed upload is a state without a stored reason: the app words it in the Stylist's language. A server without photo storage says so, and the app then offers no upload and says why. A picture that is not uploaded yet waits on the Stylist's device; signing out deletes it together with every other copy of a Client's pictures the app kept on that device, after asking the Stylist when photos are still waiting.
_Avoid_: Image, picture, reference photo

**Photo Editing**:
Not a v1 concept. The app does not provide cropping, filters, markup, or retouching tools for Appointment Photos.
_Avoid_: Image editing, crop tool, filters

**Client Note**:
A single persistent note about a Client that remains useful beyond a single Appointment, such as preferences, sensitivities, allergies, or relationship context.
_Avoid_: General note, profile note, memo

**Client Profile**:
The complete record for one Client, including contact details, address, Client Notes, Appointments, Services, Color Formulas, Appointment Photos, and shareable history. A Client Profile belongs to exactly one Stylist, is searchable by Client name and phone number in v1, warns on duplicate phone numbers without blocking them, shows another Client with the same number as a possible duplicate until the Stylist merges the two (Client Merge) or says they are different people, which holds for that pair for good, shows only that Client's Services and relevant Appointment Photos from group Appointments, and deletion removes that Client's data from group Appointments while keeping the Appointment when other Clients remain and promoting another remaining Client to primary when needed. A Client Profile opens for reading, with its editing one step away; it says how many visits the Client has had, when the last one was, how often the Client usually comes once there are two visit days, and the next Scheduled Appointment, where a visit is a completed Appointment and canceled, no-show and Scheduled Appointments are not visits. From it the Stylist can call, text, or open the Client's address in a map app, and book the Client: the button says «Записать снова» ("Book again") once the Client has had a visit, and «Записать» ("Book") before that, also when a first Appointment is already booked.
_Avoid_: Client file, customer profile, record

**Referrer** ("По рекомендации"):
The other Client of the same Stylist who recommended a Client to the Stylist, such as "Надя, от Лены". A Client has at most one Referrer, never themselves. The Referrer is chosen in the Client form and shown on the Client Profile as a tag that opens the Referrer, which in turn lists the Clients they recommended. When the Referrer is deleted the link is cleared; a Client Merge moves it to the kept Client. A name that says "от <Name>" and matches exactly one Client by first word is offered as the Referrer on the profile and is only set when the Stylist taps Yes; the name itself is never changed.

**Client Merge**:
Making two Client Profiles of one person one. The Stylist picks which of the two names stays, and that Client is kept: every Appointment, Service, Color Formula, Appointment Photo and Profile Share of the other goes to them, they take the phone, email and address they do not have, and the other's Client Note is added under their own; then the other Client is deleted. An Appointment both were in keeps the kept Client once, and the kept Client is primary where the other one was. A Scheduled at-home Appointment at the other's address moves to the kept Client's, as for any change of primary Client; one that has happened stays where it was. When both have an active Profile Share, the kept Client's stays and the other link stops working. The Clients the other one recommended (Referrer) are recommended by the kept Client afterwards; the kept Client takes the other's Referrer when they have none, and is never their own Referrer. The kept Client keeps their Family, or takes the other's (with the other's role) when they have none, and two Families of the two become one (Family). A merge is all or nothing, and the same merge sent again is answered as done.
_Avoid_: Combine, dedupe, link contacts

**Phone Number Display**:
Every phone number is shown in one form: a US number (ten digits, or eleven starting with 1) as "(512) 917-4528", any other as typed. Showing does not change what is stored; a save from the Client Profile form stores a US number in that form. Two phone numbers are the same number when their digits are, a US number and a Russian mobile compared without their country code. One rule decides this everywhere a number is compared for being the same: a possible duplicate, Client Merge and Contact Import (a search by digits is not this: it finds a part of a number, typed or pasted with or without the country code, so «+1 512 917» finds a number saved as "(512) 917-4528", and a Russian mobile is found after +7 or 8).
_Avoid_: Phone normalization, canonical phone

**Client Account**:
Not a v1 concept. Clients are represented by Client Profiles and do not authenticate, edit records, or manage appointments themselves.
_Avoid_: Client login, customer account, portal user

**Client Self-Booking**:
Not a v1 concept. Clients cannot request, create, reschedule, or cancel Appointments through Profile Shares.
_Avoid_: Online booking, booking request, reschedule request

**Birthday Tracking**:
Not a v1 concept. Birthday details can be written in the Client Note when needed, but the Client Profile does not have a dedicated birthday field.
_Avoid_: Birthday reminders, birthday field

**Client Archiving**:
Not a v1 concept. Client Profiles can be deleted rather than archived.
_Avoid_: Hide client, inactive client

**Contact Import**:
A one-time action that copies details from a selected device contact, or from a contact shared to the app, into a new or existing Client Profile with Stylist confirmation. In v1, Contact Import does not continuously sync with device contacts. The Clients View also imports several contacts at once: a list of the device contacts that have a phone number, to tick, each of which becomes a new Client with its name (its number when it has none), first number, postal address and note (as the Client Note), in the Stylist's language. A contact one of whose numbers a Client already has, compared as for a possible duplicate (see Phone Number Display), is shown as already a Client and cannot be picked. Each Client is created by its own save with its own request key, so a try sent again creates no second one; the contacts that could not be added stay picked to try again. When the import has added one Client and left no contact undone, its notice offers «Записать», as the notice of a Client created in the Client form does (see Appointment Creation). A contact can also be shared to the app from another one, through "New Client" in the phone's share menu: a contact card (vCard), as the phone's contacts and messaging apps share them, or a text with a phone number or email address in it (a WhatsApp chat link holds the number). It opens a new Client Profile form with the name, first phone number, email and postal address, for the Stylist to save or discard; a text without a number or an email address is a message and imports nothing. WhatsApp and Messenger let no other app read the people in them, and Messenger shares no contact cards, so what they share is all the app gets.
_Avoid_: Contact sync, address book sync

**Family**:
Clients of one Stylist who are one family, such as a parent and their children or a grandmother and her grandchild. A Client is in at most one Family and can have a short role in it, typed by the Stylist ("сын", "мама", "бабушка"), which belongs to that Family. A Family always has at least two Clients: the Client who would be left alone in it, when another leaves it or is deleted, leaves it too, and it is gone. The Client Profile shows the other Clients of the Family with their roles and number of visits, each of which opens, and from it the Stylist adds a Client to the Family (an existing one, or a new one made from just a name), changes a role, or takes a Client out. Adding a Client puts them in the Family of the Client whose profile it is, or in the Family of the one added when only that one has a Family, or in a new Family; a Client added from another Family leaves that Family and its role. When Services are added to an Appointment, the family of its Clients who are not in it yet are offered to add right away. A Client Merge keeps the kept Client in their Family, puts them in the other's Family when they have none, and makes one Family of the two when each had one.
_Avoid_: Household, dependent, relationship, group

**Calendar Integration**:
An optional connection, made on the Stylist's phone, that mirrors Appointments from the app to one of the Stylist's Google calendars: by default a calendar of its own named «Клиенты» ("Clients"), which the Stylist creates once on calendar.google.com (the Google Calendar app cannot create calendars), so all of them can be shown or hidden at once in Google Calendar; any other Google calendar on the phone she may write to can be picked instead. It is set up on a screen that checks each step itself (calendar access, a Google account on the phone, the phone's auto-sync being on, the calendar having arrived on the phone) and says what to do about the one that is missing: it shows how to create the calendar on calendar.google.com and offers it by its name as soon as it reaches the phone. Appointments remain part of the app even when no Calendar Integration is connected, and the app stays their source of truth: nothing changed in Google Calendar comes back, an event deleted there is written again, and one edited there is replaced the next time its Appointment changes. Mirrored are the Appointments that start after the connection was made, none from before it, except canceled ones. Each is one event, a group Appointment too, named after the primary Client with the number of other Clients ("Наташа +2"), at the Appointment's place, from its start time to its end time or for 60 minutes without one, in the Stylist's timezone, listing the names of its Services, its other Clients and the primary Client's phone, never Color Formulas, notes, prices, Tips or Appointment Photos, with no notifications of its own and no invitations. Completing an Appointment or marking it a no-show leaves its event as it is, canceling or deleting it removes the event, and setting it back to scheduled writes it again. The phone mirrors after each change the Stylist makes in the app and when the app is opened; when it cannot for a reason she can fix (calendar access was taken away, the calendar is gone from the phone, the phone's auto-sync is off), the Appointment is saved all the same and the Home View and the Calendar Integration screen say what to do. Disconnecting stops the mirroring and leaves the mirrored events in the calendar. Connecting a calendar the app has written into before (after disconnecting it, or after the app was installed again) leaves the events that start before the new connection as they are, also those of Appointments canceled or deleted meanwhile, takes over the events of the Appointments it mirrors, and deletes the events that start from then on whose Appointment it does not mirror. The connection belongs to the phone and the Stylist signed in on it: signing out pauses it, and signing in again resumes it.
_Avoid_: Calendar source, imported calendar, external schedule

**Calendar View**:
An in-app way for the Stylist to browse Appointments by date: a calendar above the list of the selected day. The calendar shows the selected day's week and is swiped sideways from week to week; pulled down, the week opens into its month, which is swiped sideways from month to month and pushed up into the week again. A swipe to another week selects the same weekday there, a swipe to another month the same day of the month (or its last day). The list of the selected day is swiped sideways to the day before or after it. The calendar marks each day that has an Appointment that is not canceled, and so does the date picker wherever a day is picked for an Appointment: in Appointment Creation and when an Appointment's time is edited. Under the date, the form of Appointment Creation and of that edit lists what the chosen day already has: each other Appointment that is not canceled, with its time, its primary Client (and how many more Clients) and whether it is at home, or says the day has none. Drag-and-drop calendar editing is not a v1 concept.
_Avoid_: Scheduler, calendar editor, booking calendar

**Stylist Reminder**:
A notification automatically shown to the Stylist before a scheduled Appointment. In v1, Stylist Reminders are off by default, use the Stylist's selected default offsets when enabled, support 15 minutes, 1 hour, 2 hours, 1 day, and 2 days before the Appointment, skip offsets that are already in the past, are canceled when an Appointment leaves scheduled state, and include client, time, and location details without private notes or formulas.
_Avoid_: Push reminder, internal reminder, alert

**Client Reminder**:
A Stylist-initiated SMS reminder message before an Appointment, offered for a scheduled Appointment until its start time. In v1, the app composes a fixed default message in the recipient Client's language with Appointment time and location details, sends group Appointment reminders to the primary Client, and requires the reminder recipient to have a phone number. A reminder opens in the Stylist's SMS app, ready to send, from the Appointment screen and from a Home View card; "Remind all" on the Home View's tomorrow list instead sends the reminders of the Appointments the Stylist leaves checked straight from her phone, one SMS each (a long text in several parts) on the default SMS subscription, after asking for the SMS permission at that moment, and shows per Appointment whether it was sent or failed, with a retry; without the permission, or on a device that cannot send SMS, each reminder opens in the SMS app in turn instead. The app records which Appointments were reminded and when (a reminder sent, or opened in the SMS app, counts), on that device only and not on the server: a card and the Appointment screen say "Reminded 19:30", and a second "Remind all" starts with those unchecked unless the Stylist checks them again. A reminder counts for the time the Appointment had then, so one moved to another time counts as not reminded. Whether the Client got or read the SMS is not tracked.
_Avoid_: Client notification, appointment text, confirmation message

**Profile Share**:
A revocable Stylist-selected subset of a Client Profile intended for the Client to view. In v1, each Client has at most one active Profile Share, Profile Shares default to the target Client's language and can be toggled between supported languages on the share page, do not require Client contact details, revoked Profile Share links are not reused and stop showing the page together with its photos (the Client is told, in the Client's language, that the link is no longer available), Profile Shares do not expire by default, and Profile Shares expose all future Appointments and the last completed Appointment by default through unguessable links or share images; group Appointments are scoped to the target Client and do not show other Clients by default; future Appointments show scheduling and location details only, while completed Appointment details can include Color Formulas and successfully stored after photos by default with the option to exclude them, can include successfully stored before or other photos when selected, show every date and time in the Stylist's timezone, show the Stylist name and optional business address, exclude Client contact details except appointment location when relevant, exclude Stylist personal contact details, prices, canceled and no-show Appointments, and internal notes, and do not require a Client Account or passcode. The Stylist makes the three choices (Color Formulas, after photos, before and other photos) when creating a Profile Share and can change them later without changing its link; a Service is still listed by name when its Color Formulas are excluded.
_Avoid_: Shared profile, export, client portal

**Profile Share Analytics**:
Not a v1 concept. The app does not track whether or when a Client views a Profile Share.
_Avoid_: View tracking, read receipt, share analytics

**Consent Tracking**:
Not a v1 concept. The app does not record consent events, signatures, or permissions beyond the Stylist deliberately creating or revoking Profile Shares.
_Avoid_: Release form, consent record, signed waiver

**Share Image**:
A static image generated on demand from selected Client Profile information for sharing outside the app. A Share Image language is chosen at generation time, defaults to the Client's language, and is not revocable after it leaves the app. It shows what the Client's Profile Share page shows, with the same choices of the Stylist, and carries its photos inside itself; where a list or the photos are too many for one picture, or long texts have made it tall, it says how many it leaves out. Text is shown as it was typed and stays inside the picture: a text too long for one line continues on the next, between words where it can, and a Client name with a long word is drawn in smaller letters before the word is cut.
_Avoid_: Profile image, export image, card

**Share Branding**:
Not a v1 concept. Profile Shares and Share Images use the app's standard presentation rather than custom logos, themes, or stylist branding.
_Avoid_: Custom branding, salon logo, branded theme

**Offline Editing**:
Not a v1 concept. The app is online-first and does not support saving or reconciling Client Profile or Appointment changes while offline.
_Avoid_: Offline mode, sync queue, local-first editing

**Audit History**:
Not a v1 concept. The app does not keep a user-facing history of edits or previous values.
_Avoid_: Change log, edit history, version history

**Data Export**:
Not a v1 concept. The app does not export all Stylist or Client Profile data as files or reports.
_Avoid_: CSV export, full export, reports

**Backup and Restore**:
Not a v1 concept. The app does not provide user-facing backup or restore flows.
_Avoid_: Backup, restore, data recovery

**Reporting**:
The app has one report, the Earnings Summary (Итоги), opened from the Profile tab. It is a summary of one week, month or year, with what the periods around it earned beside it, never a dashboard, a service trend over time, or an export. The server adds it up from the Appointments of the periods shown only (`stats.summary`, `stats.trend`).
_Avoid_: Metrics, dashboard, analytics

**Earnings Summary**:
What a week, month or year of the Stylist's Appointments came to, in the Stylist's timezone (a week starts on Monday), stepped back and forward with arrows. An Appointment belongs to the period its start time is in. Earned is the sum over completed Appointments of the price of their Services (the custom total when set) plus their Tip, shown split into Services and Tips, with the number of completed visits, the average per visit, how many visits were at home, and the small counts of canceled and no-show Appointments. For a period that is current or still to come it also shows what is already booked: scheduled Appointments from now to the end of the period, with their count and amount; a period that is over shows none. A scheduled Appointment of the period whose start time has passed is waiting for an outcome, so it is neither earned nor booked: the summary shows those apart, with their count and amount ("Needs an outcome"), and leads to the Home View, where they are marked; once marked, a completed one counts in Earned. Top services are the Service lines of completed Appointments by revenue, where a Service of an Appointment with a custom total counts its share of that total, in proportion to its price, so the lines add up to Earned's Services; five at most, grouped by the group of the Service Menu Item they were started from, else by the Service's name (case, ё/е and repeated spaces do not tell two names apart). Above the summary, bars show what each of six periods of the same length earned side by side (Earned, as above), so neighbouring periods are compared without stepping back and forth: on opening they end with the current period, they stay put while the selected period is among them, and stepping past either end moves them by one (stepping back past their oldest, they end no later than the current period). Tapping the bar of the current period selects today again, so the week, month and year buttons open on today from it. A tap on a bar selects its period. Periods that were over before the Stylist's first Appointment have no bar, and with fewer than two bars, nothing earned in any, or no bar for the selected period, there are none. A period with nothing in it, nothing waiting for an outcome either, says so. It is read-only and records nothing; it does not track what was paid, only what Appointments came to (see Payment Tracking).
_Avoid_: Dashboard, Revenue report, Statistics

**App Update**:
A newer version of the Android app than the one the Stylist runs. The app knows its own version and the server knows the latest published release: the newest one whose APK is on the download server, which says so itself, so a release is offered only once it can be downloaded, and its download is that very version; when that is newer, the Home View shows one quiet card at its top, "Version 1.5.0 is out" with what changed since her version, to update (the download opens in the browser, and she installs it as she installed the app) or to put off until a version newer than that one. While a version she put off is out, Home keeps a small download button in its bottom left corner instead, which opens the same download in one tap. Never a blocking dialog. The app keeps the server's last answer on the device and starts from it, so the card is on Home as soon as it opens rather than appearing above the Appointments a moment later, also while the server cannot be reached; the next answer replaces it. Nothing before the server's first answer on that device, and nothing once an answer says it cannot tell what is published (that answer offers nothing newer). The app tells the server its version with every request, and the server keeps the last one per Stylist; apps before 1.4.0 tell nothing. Updating stays the Stylist's own step: the app does not install anything itself.
_Avoid_: Forced update, auto-update, upgrade prompt

**Release Notes** ("Что нового"):
What a release of the app changed, one plain line per thing the Stylist can see, in Russian and English, kept with the server. After an update the Home View shows the notes of the releases the app was updated past, once, until the Stylist taps "Got it"; on the first start of 1.4.0 over an earlier version, the notes of 1.4.0, and after a fresh install nothing. An App Update card comes before it: while a newer version is out, Home offers that, and after the update the notes of every release since the last ones she saw are shown together. Putting the update off shows the notes card in its place. Like the App Update card, the notes come from the answer the app kept, when it knew the version now running, so they are on Home as it opens; otherwise they wait for the server. The Profile tab shows the app's version and lists every release with its notes.
_Avoid_: Changelog, patch notes, version history

**Admin Tooling**:
Not a v1 concept. The app does not include a dedicated internal admin or support UI.
_Avoid_: Admin dashboard, support console, back office

**Language Support**:
The app supports Russian as the primary language and English as the secondary language in v1. Stylist language defaults from the device language and can be changed by the Stylist; Client language drives Client Reminders and Profile Shares. The app records no gender for a Client, and Clients include men and children, so Russian text about a Client is gender-neutral: a noun or a label with a colon ("По рекомендации: Лена", "Последний визит"), never a verb or pronoun in one gender ("Посоветовала", "Её", "Была").
_Avoid_: English-only, localization later

**Inventory Tracking**:
Not a v1 concept. Color Formulas record what was used, but the app does not manage product stock or decrement inventory.
_Avoid_: Stock tracking, product inventory, supplies
