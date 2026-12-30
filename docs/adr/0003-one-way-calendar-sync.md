# One-way Calendar Integration through the phone's calendar

Calendar Integration mirrors Appointments from the app to one of the Stylist's Google calendars, and the app remains the source of truth. We are not importing arbitrary Google Calendar events or reconciling edits made directly in Google Calendar, which avoids sync conflicts while still giving Stylists calendar visibility.

## The phone writes the events, not the server

The Android app writes the mirrored events into the phone's own calendar store (`CalendarContract`), in a Google calendar that is on the phone, and Android's Google account sync carries them to Google Calendar everywhere else. The server is not involved: it keeps no Google tokens and runs no background jobs, and there is no Google OAuth redirect to the web app.

We chose this over the Google Calendar API from the server because the app has one Stylist client, the Android app (ADR 0013), and one Stylist on one phone. The server route needs a Google OAuth consent screen that Google verifies for calendar scopes, refresh tokens that an unverified app in testing loses every seven days, encrypted token storage, and a job runner the hosting plan does not have. Writing on the phone needs only the calendar permission.

## A calendar of its own

By default the events go into a calendar of their own, named "Клиенты" (or "Clients" in English), so the Stylist can show, hide or color all of them at once in Google Calendar. Neither Android's `CalendarContract` nor the Google Calendar app can create a Google calendar: only Google Calendar in a browser can, or the Google Calendar API. The Stylist creates it once on calendar.google.com, with the steps on the setup screen, and the screen watches the phone for a calendar of that name and offers it as soon as it arrives. We chose this over creating it through the API (the `calendar.app.created` scope, on the phone with Google Play services), which would need a Google Cloud project, an OAuth consent screen with the Stylist as a test user and an "unverified app" warning on it, all for one action done once. She can also pick any other Google calendar on the phone she may write to.

The screen can tell whether the phone's auto-sync is on, but not whether one account's calendar sync is. For apps that target Android 12L or later, Android answers an account's sync settings ("off") and drops its sync requests unless the account is shared with the app, and making it so would put Android's account picker into the setup. So only auto-sync being off is said as a problem; when the calendar does not come, the screen shows, when asked, how to check the calendar sync of its account. While it waits, it asks Android to sync the calendars of all accounts (accounts whose sync is off stay as they are), which reaches Google Calendar's sync adapter because the manifest declares it visible to the app (`<queries>`). It asks only when the screen comes to the front, and no more than once in five minutes: each ask is a sync job per account that runs on the Google Calendar app's budget of background jobs (75 in 40 minutes on Android 17), and asking every 20 seconds used it up in five minutes and stopped all calendar sync on the phone.

## Mirroring is a comparison, not a hook per change

What an event shows depends on many changes besides those of its Appointment: a Client's new name or address, a Client Merge, a Client deleted from a group Appointment, a new salon address. Instead of following each of them, the app compares: it builds the events the Appointments should have now (from `appointment.list`), compares them with the events it wrote, and creates, changes or deletes what differs. It does this after every change the Stylist makes in the app, and when the app is opened.

To know its events the app keeps, on the phone, which event it wrote for which Appointment and what it wrote then. It also tags each event with the Appointment (`CUSTOM_APP_URI`). An event whose Appointment is not there any more, or is canceled, is deleted (but for an earlier connection's events, see "What is mirrored"). An event that was deleted in Google Calendar is written again. One that was edited there is replaced the next time its Appointment changes. That list is device-local bookkeeping about the copy, not domain data (ADR 0009). The event ids in it are the phone's own row numbers, which the phone gives out again when it rebuilds its calendar store (its storage cleared, the events synced back from Google). So a remembered event is the Appointment's while it carries the Appointment's tag, or no tag while no other event carries it: one with another Appointment's tag is that Appointment's, and one without a tag beside the Appointment's tagged event is not the app's. When the connected calendar comes back as a row of another number, the app forgets the events it remembers and finds them by their tags. Without tags, one of the Stylist's own events under a remembered number cannot be told from the app's.

## What is mirrored

The Appointments that start after the Calendar Integration was connected are mirrored; none from before it. Canceled Appointments are not.

When an Appointment has no end time, the mirrored event uses a default 60-minute duration. The app Appointment remains start-time-only unless the Stylist sets an end time.

Mirrored events use the Stylist's timezone.

Completing or marking an Appointment as a no-show does not change the mirrored event. Canceling or deleting an Appointment removes the mirrored event. Setting a canceled Appointment back to scheduled mirrors it again.

Group Appointments mirror as one event for the Appointment, not one event per Client.

The event is named after the primary Client, with the number of other Clients in a group Appointment. Changing the primary Client changes the event details that depend on the primary Client.

Calendar Integration does not send Google Calendar invites to Clients. The events have no notifications of their own; the app has Stylist Reminders for that.

Mirrored events include the Appointment location when available.

Mirrored events include the names of the Services, the other Clients of a group Appointment, and the primary Client's phone. They exclude Color Formulas, notes, prices, Tips and Appointment Photos.

Calendar sync failures are non-blocking: the Appointment remains saved in the app. When the phone cannot mirror for a reason the Stylist can fix (calendar access was taken away, the calendar is gone from the phone), Home and the Calendar Integration screen say what to do. A failure that passes on its own, such as no connection to the server, is retried on the next change or opening.

Disconnecting stops the mirroring and leaves the events that were mirrored in the calendar. Connecting again, to the same calendar or after the app was installed again, starts a new connection, which mirrors nothing from before it: the events of an earlier connection that start before the new one are left as they are, also those of Appointments canceled or deleted meanwhile; an Appointment it mirrors takes over its event by the tag, wherever that event starts; and an event that starts from the new connection on whose Appointment it does not mirror is deleted.

## Consequences

The mirror is only as current as the phone: a change saved elsewhere reaches Google Calendar once this phone mirrors again. The connection belongs to the phone and to the Stylist signed in on it; signing out pauses it and signing in as the same Stylist resumes it.

On a new phone, and after the connected calendar came back as a row of another number, the app knows only the events it can find by their tag. If Google's sync does not keep the tag, the events written before stay in the calendar beside the ones written again.
