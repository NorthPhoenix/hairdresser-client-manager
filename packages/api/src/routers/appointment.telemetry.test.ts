import { traceRequest } from "@hcm/telemetry";
import { phonePattern, setUpTelemetry, tearDownTelemetry } from "@hcm/telemetry/testing";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { TRPCContext } from "../context";
import { appRouter } from "../root";
import { withTransaction } from "../testSupport";

const stylist = {
  id: "stylist_1",
  clerkId: "clerk_1",
  language: "en",
  timezone: "America/Chicago",
  salonAddress: "500 Salon Ave",
  onboardingCompletedAt: new Date(),
  createdAt: new Date(),
  updatedAt: new Date()
};

const startsAt = new Date("2026-06-13T15:00:00.000Z");

// An Appointment row as the procedures read it, with the personal details an event must never show.
const appointmentRow = {
  id: "appointment_1",
  stylistId: "stylist_1",
  primaryClientId: "client_1",
  startsAt,
  endsAt: null,
  status: "scheduled",
  locationType: "inSalon",
  locationAddress: "500 Salon Ave",
  locationAddressIsCustom: false,
  note: "Allergic to ammonia",
  finalTotalCentsOverride: null,
  tipCents: null,
  primaryClient: {
    id: "client_1",
    name: "Anna Petrova",
    address: "10 Client St",
    phone: "+1 312 555 0100",
    language: "ru"
  },
  participants: [
    {
      id: "participant_1",
      createdAt: startsAt,
      client: {
        id: "client_1",
        name: "Anna Petrova",
        address: "10 Client St",
        phone: "+1 312 555 0100",
        language: "ru"
      }
    }
  ],
  services: [
    {
      id: "service_1",
      appointmentId: "appointment_1",
      clientId: "client_1",
      menuItemId: "menu_1",
      name: "Root touch-up",
      priceCents: 9000,
      note: "",
      createdAt: startsAt,
      colorFormulas: [{ id: "formula_1", appointmentServiceId: "service_1", formula: "7N + 20 vol", placement: "Roots", createdAt: startsAt }]
    }
  ],
  photos: []
};

let telemetry: ReturnType<typeof setUpTelemetry>;

beforeEach(() => {
  telemetry = setUpTelemetry();
});

afterEach(tearDownTelemetry);

function callerFor(models: Record<string, unknown>) {
  const db = withTransaction({
    stylist: {
      findUnique: vi.fn().mockResolvedValue(stylist),
      findUniqueOrThrow: vi.fn().mockResolvedValue(stylist)
    },
    serviceMenuItem: {
      findFirst: vi.fn().mockResolvedValue(null)
    },
    ...models
  });

  return appRouter.createCaller({
    clerkAuth: { userId: "clerk_1" },
    db,
    photoOrigins: [],
    unusedFiles: []
  } as unknown as TRPCContext);
}

/** Runs one procedure call as an HTTP request and returns its wide event, as printed. */
async function eventOf(call: () => Promise<unknown>) {
  await traceRequest({ method: "POST", route: "/api/trpc/[trpc]" }, async () => {
    try {
      await call();
      return { status: 200 };
    } catch {
      // A refusal is answered with a 4xx, as the route handler does.
      return { status: 400 };
    }
  });

  expect(telemetry.lines).toHaveLength(1);

  const line = telemetry.lines[0] ?? "";

  // Nothing personal of the Client gets into the line, whatever the procedure read.
  for (const personal of ["Anna", "Petrova", "Client St", "Salon Ave", "ammonia", "7N", "Roots", "Root touch-up"]) {
    expect(line).not.toContain(personal);
  }

  expect(line).not.toMatch(phonePattern("+1 312 555 0100"));

  const [event] = telemetry.events();

  expect(event).not.toHaveProperty("telemetry.blocked_keys");
  return event ?? {};
}

describe("the wide event of the appointment router", () => {
  it("describes a new Appointment and the overlap it has", async () => {
    const overlapping = { ...appointmentRow, id: "appointment_0", startsAt: new Date("2026-06-13T14:45:00.000Z"), services: [] };
    const caller = callerFor({
      client: { findFirst: vi.fn().mockResolvedValue(appointmentRow.primaryClient) },
      appointment: {
        findMany: vi.fn().mockResolvedValue([overlapping]),
        create: vi.fn().mockResolvedValue({ ...appointmentRow, note: "" })
      }
    });

    const event = await eventOf(() => caller.appointment.create({ primaryClientId: "client_1", startsAt: startsAt.toISOString() }));

    expect(event).toMatchObject({
      outcome: "success",
      "trpc.procedure": "appointment.create",
      "stylist.id": "stylist_1",
      "appointment.id": "appointment_1",
      "appointment.primary_client_id": "client_1",
      "appointment.primary_client_source": "existing",
      "appointment.status": "scheduled",
      "appointment.location_type": "in_salon",
      "appointment.location_source": "salon",
      "appointment.has_location_address": true,
      // 15:00 UTC is 10:00 in Chicago in June.
      "appointment.start_local_hour": 10,
      "appointment.overlap_check": "overlaps",
      "appointment.conflict_count": 1,
      "appointment.conflict_candidate_count": 1,
      "appointment.conflict_ids": ["appointment_0"],
      "appointment.travel_fee_change": "not_applicable",
      "appointment.client_count": 1,
      "appointment.service_count": 1,
      "appointment.color_formula_count": 1,
      "appointment.service_total_minor": 9000,
      "appointment.final_total_minor": 9000,
      "appointment.has_total_override": false
    });
  });

  it("says where Appointment Creation was opened from, and stores none of it", async () => {
    const create = vi.fn().mockResolvedValue({ ...appointmentRow, note: "" });
    const caller = callerFor({
      client: { findFirst: vi.fn().mockResolvedValue(appointmentRow.primaryClient) },
      appointment: { findMany: vi.fn().mockResolvedValue([]), create }
    });

    const event = await eventOf(() =>
      caller.appointment.create({ primaryClientId: "client_1", startsAt: startsAt.toISOString(), source: "appointment_again" })
    );

    expect(event).toMatchObject({ outcome: "success", "trpc.procedure": "appointment.create", "appointment.source": "appointment_again" });
    expect(JSON.stringify(create.mock.calls[0]?.[0])).not.toContain("appointment_again");

    // Every value the app sends (AppointmentCreateSource in the Android app).
    for (const source of ["home", "calendar", "client_profile", "client_profile_again", "appointment_again", "client_saved_notice"] as const) {
      telemetry.lines.length = 0;

      expect(await eventOf(() => caller.appointment.create({ primaryClientId: "client_1", startsAt: startsAt.toISOString(), source }))).toMatchObject({
        "appointment.source": source
      });
    }
  });

  it("creates an Appointment for an app that does not say where its form was opened from, or says it in words this server does not know", async () => {
    const create = vi.fn().mockResolvedValue({ ...appointmentRow, note: "" });
    const caller = callerFor({
      client: { findFirst: vi.fn().mockResolvedValue(appointmentRow.primaryClient) },
      appointment: { findMany: vi.fn().mockResolvedValue([]), create }
    });
    const booking = { primaryClientId: "client_1", startsAt: startsAt.toISOString() };

    for (const source of [undefined, "home_widget", null, 7]) {
      telemetry.lines.length = 0;

      const event = await eventOf(() =>
        caller.appointment.create({ ...booking, source } as unknown as Parameters<typeof caller.appointment.create>[0])
      );

      expect(event).toMatchObject({ outcome: "success", "appointment.id": "appointment_1" });
      expect(event).not.toHaveProperty("appointment.source");
    }

    expect(create).toHaveBeenCalledTimes(4);
  });

  it("records why an edit was refused", async () => {
    const caller = callerFor({ appointment: { findFirst: vi.fn().mockResolvedValue(appointmentRow) } });

    const event = await eventOf(() =>
      caller.appointment.update({ id: "appointment_1", endsAt: new Date("2026-06-13T14:00:00.000Z").toISOString() })
    );

    expect(event).toMatchObject({
      outcome: "refused",
      "appointment.id": "appointment_1",
      "appointment.previous_status": "scheduled",
      "error.type": "TRPCError",
      "error.code": "BAD_REQUEST",
      "error.reason": "end_not_after_start",
      "error.expected": true
    });
  });

  it("names the fields an edit changed, and tells a save that changes nothing", async () => {
    const changed = callerFor({
      appointment: {
        findFirst: vi.fn().mockResolvedValue(appointmentRow),
        update: vi.fn().mockResolvedValue({ ...appointmentRow, status: "completed", tipCents: 1500 })
      }
    });

    expect(await eventOf(() => changed.appointment.update({ id: "appointment_1", status: "completed", tipCents: 1500 }))).toMatchObject({
      "appointment.changed_fields": ["status", "tip"],
      "appointment.changed_field_count": 2,
      "appointment.is_noop_save": false,
      "appointment.previous_status": "scheduled",
      "appointment.status": "completed",
      "appointment.tip_minor": 1500,
      "appointment.overlap_check": "skipped",
      "appointment.travel_fee_change": "not_applicable",
      "appointment.location_source": "unchanged"
    });

    telemetry.lines.length = 0;

    const unchanged = callerFor({
      appointment: {
        findFirst: vi.fn().mockResolvedValue(appointmentRow),
        update: vi.fn().mockResolvedValue(appointmentRow)
      }
    });

    expect(await eventOf(() => unchanged.appointment.update({ id: "appointment_1", status: "scheduled", note: appointmentRow.note }))).toMatchObject({
      "appointment.changed_fields": [],
      "appointment.is_noop_save": true,
      // The note's length, never the note.
      "appointment.note_length": appointmentRow.note.length
    });
  });

  describe("how far from its start an Appointment is when it is booked or given a status", () => {
    // 16:01:03 in Chicago.
    const now = new Date("2026-12-19T22:01:03.000Z");

    beforeEach(() => {
      vi.useFakeTimers({ now, toFake: ["Date"] });
    });

    afterEach(() => {
      vi.useRealTimers();
    });

    function creating(timezone = stylist.timezone) {
      return callerFor({
        stylist: {
          findUnique: vi.fn().mockResolvedValue({ ...stylist, timezone }),
          findUniqueOrThrow: vi.fn().mockResolvedValue({ ...stylist, timezone })
        },
        client: { findFirst: vi.fn().mockResolvedValue(appointmentRow.primaryClient) },
        appointment: {
          findMany: vi.fn().mockResolvedValue([]),
          create: vi.fn().mockResolvedValue({ ...appointmentRow, note: "" })
        }
      });
    }

    async function created(start: string, timezone?: string) {
      telemetry.lines.length = 0;

      const event = await eventOf(() => creating(timezone).appointment.create({ primaryClientId: "client_1", startsAt: start }));

      // The fields are written before the create; it went through, too.
      expect(event).toMatchObject({ outcome: "success", "appointment.id": "appointment_1" });
      return event;
    }

    it("tells a new Appointment at the next full hour, the start Appointment Creation opens with for today", async () => {
      // 17:00, the next full hour: a visit written down at 16:01 and left at the form's start.
      expect(await created("2026-12-19T23:00:00.000Z")).toMatchObject({
        "appointment.starts_in_minutes": 59,
        "appointment.starts_in_days": 0,
        "appointment.start_local_hour": 17,
        "appointment.starts_at_next_full_hour": true
      });
      // 16:30 is within the hour but not on it; 18:00 is on the hour but the one after.
      expect(await created("2026-12-19T22:30:00.000Z")).toMatchObject({
        "appointment.starts_in_minutes": 29,
        "appointment.starts_at_next_full_hour": false
      });
      expect(await created("2026-12-20T00:00:00.000Z")).toMatchObject({
        "appointment.starts_in_minutes": 119,
        "appointment.starts_at_next_full_hour": false
      });
      // 15:00, written down afterwards with the time it had.
      expect(await created("2026-12-19T21:00:00.000Z")).toMatchObject({
        "appointment.starts_in_minutes": -61,
        "appointment.starts_at_next_full_hour": false
      });
      // 17:00 and a few seconds is not a start the form offers.
      expect(await created("2026-12-19T23:00:30.000Z")).toMatchObject({ "appointment.starts_at_next_full_hour": false });
    });

    it("has them on a refused create too, and leaves the hour out for a timezone it cannot read", async () => {
      telemetry.lines.length = 0;

      expect(
        await eventOf(() =>
          creating().appointment.create({ primaryClientId: "client_1", startsAt: "2026-12-19T23:00:00.000Z", endsAt: "2026-12-19T22:30:00.000Z" })
        )
      ).toMatchObject({
        outcome: "refused",
        "error.reason": "end_not_after_start",
        "appointment.starts_in_minutes": 59,
        "appointment.starts_at_next_full_hour": true
      });

      telemetry.lines.length = 0;

      const unreadable = await eventOf(() => creating("Not/A_Zone").appointment.create({ primaryClientId: "client_1", startsAt: "2026-12-19T23:00:00.000Z" }));

      expect(unreadable).toMatchObject({ "appointment.starts_in_minutes": 59 });
      expect(unreadable).not.toHaveProperty("appointment.starts_at_next_full_hour");
    });

    it("counts the hour ahead from exactly on the hour, and not a start that is now", async () => {
      vi.setSystemTime(new Date("2026-12-19T22:00:00.000Z"));

      // At 16:00:00 the form opens at 17:00, a full hour ahead.
      expect(await created("2026-12-19T23:00:00.000Z")).toMatchObject({
        "appointment.starts_in_minutes": 60,
        "appointment.starts_at_next_full_hour": true
      });
      expect(await created("2026-12-19T22:00:00.000Z")).toMatchObject({
        "appointment.starts_in_minutes": 0,
        "appointment.starts_at_next_full_hour": false
      });
    });

    it("finds the next full hour in the Stylist's timezone, also where it is not the hour in UTC", async () => {
      // 03:31:03 in Kolkata (UTC+5:30): the next full hour there is 04:00, at 22:30 UTC.
      expect(await created("2026-12-19T22:30:00.000Z", "Asia/Kolkata")).toMatchObject({ "appointment.starts_at_next_full_hour": true });
      expect(await created("2026-12-19T23:00:00.000Z", "Asia/Kolkata")).toMatchObject({ "appointment.starts_at_next_full_hour": false });
    });

    it("tells how long before or after its start a status was set, and nothing for a save that keeps the status", async () => {
      // A visit booked for 17:00 and completed at 16:01:03.
      const appointment = { ...appointmentRow, startsAt: new Date("2026-12-19T23:00:00.000Z") };
      const saving = (saved: Record<string, unknown>) =>
        callerFor({
          appointment: {
            findFirst: vi.fn().mockResolvedValue(appointment),
            update: vi.fn().mockResolvedValue({ ...appointment, ...saved })
          }
        });

      expect(
        await eventOf(() => saving({ status: "completed" }).appointment.update({ id: "appointment_1", status: "completed" }))
      ).toMatchObject({
        outcome: "success",
        "appointment.changed_fields": ["status"],
        "appointment.starts_in_minutes": 59
      });
      // The form's start matters for a new Appointment only.
      expect(telemetry.events()[0]).not.toHaveProperty("appointment.starts_at_next_full_hour");

      telemetry.lines.length = 0;

      const tipOnly = await eventOf(() => saving({ tipCents: 1000 }).appointment.update({ id: "appointment_1", tipCents: 1000, status: "scheduled" }));

      expect(tipOnly).toMatchObject({ "appointment.changed_fields": ["tip"] });
      expect(tipOnly).not.toHaveProperty("appointment.starts_in_minutes");
      expect(tipOnly).not.toHaveProperty("appointment.starts_at_next_full_hour");

      telemetry.lines.length = 0;

      // Moved to 15:00 in the same save: counted from the new start.
      expect(
        await eventOf(() =>
          saving({ status: "completed", startsAt: new Date("2026-12-19T21:00:00.000Z") }).appointment.update({
            id: "appointment_1",
            status: "completed",
            startsAt: "2026-12-19T21:00:00.000Z"
          })
        )
      ).toMatchObject({
        "appointment.changed_fields": ["status", "starts_at"],
        "appointment.starts_in_minutes": -61,
        "appointment.start_local_hour": 15
      });
    });
  });

  it("tells an edit that switched a Service to another item of the menu, and from which", async () => {
    const service = { ...appointmentRow.services[0], appointment: { services: appointmentRow.services } };
    const caller = callerFor({
      appointmentService: { findFirst: vi.fn().mockResolvedValue(service), update: vi.fn().mockResolvedValue({}) },
      serviceMenuItem: { findMany: vi.fn().mockResolvedValue([{ id: "menu_2", stylistId: "stylist_1", travelFee: false }]) },
      appointment: { findUniqueOrThrow: vi.fn().mockResolvedValue(appointmentRow) }
    });

    expect(
      await eventOf(() => caller.appointment.updateService({ id: "service_1", name: "Longer touch-up", priceCents: 10500, menuItemId: "menu_2" }))
    ).toMatchObject({
      outcome: "success",
      "appointment_service.changed_fields": ["name", "price", "menu_item"],
      "appointment_service.menu_item_id": "menu_2",
      "appointment_service.previous_menu_item_id": "menu_1",
      "appointment_service.previous_price_minor": 9000,
      "appointment_service.price_minor": 10500,
      "appointment_service.is_noop_save": false
    });
  });

  it("counts what Appointment Copying copied", async () => {
    const caller = callerFor({
      appointment: {
        findFirst: vi
          .fn()
          .mockResolvedValueOnce({ id: "appointment_1", participants: [{ clientId: "client_1" }], services: [] })
          .mockResolvedValueOnce({
            id: "source_1",
            status: "completed",
            startsAt: new Date(Date.now() - 42 * 24 * 60 * 60 * 1000),
            participants: [{ clientId: "client_1" }],
            services: appointmentRow.services
          }),
        findUniqueOrThrow: vi.fn().mockResolvedValue(appointmentRow)
      },
      appointmentService: { create: vi.fn() }
    });

    expect(await eventOf(() => caller.appointment.copyServices({ targetAppointmentId: "appointment_1" }))).toMatchObject({
      "appointment.id": "appointment_1",
      "appointment.copy_source_choice": "latest",
      "appointment.copy_source_id": "source_1",
      "appointment.copy_source_age_days": 42,
      "appointment_service.copied_count": 1,
      "appointment_service.copied_minor": 9000,
      "appointment_service.skipped_travel_fee_count": 0,
      "color_formula.copied_count": 1,
      "appointment.service_total_before_minor": 0,
      "appointment.service_total_change_minor": 9000
    });
  });

  // A copy from a source with the Travel Fee and [services] of the same Client, while an item is the Travel Fee.
  function copyCallerWithTravelFee(services: unknown[]) {
    const trip = { ...appointmentRow.services[0], id: "service_trip", menuItemId: "menu_trip", name: "Trip", priceCents: 2000, colorFormulas: [] };

    return callerFor({
      serviceMenuItem: { findFirst: vi.fn().mockResolvedValue({ id: "menu_trip", stylistId: "stylist_1", travelFee: true }) },
      appointment: {
        findFirst: vi
          .fn()
          .mockResolvedValueOnce({ id: "appointment_1", participants: [{ clientId: "client_1" }], services: [] })
          .mockResolvedValueOnce({ id: "source_1", status: "completed", startsAt: new Date(), participants: [{ clientId: "client_1" }], services: [trip, ...services] }),
        findUniqueOrThrow: vi.fn().mockResolvedValue(appointmentRow)
      },
      appointmentService: { create: vi.fn() }
    });
  }

  it("counts the Travel Fee a copy left out", async () => {
    const caller = copyCallerWithTravelFee(appointmentRow.services);

    expect(await eventOf(() => caller.appointment.copyServices({ targetAppointmentId: "appointment_1", sourceAppointmentId: "source_1" }))).toMatchObject({
      outcome: "success",
      "appointment_service.copied_count": 1,
      "appointment_service.copied_minor": 9000,
      "appointment_service.skipped_travel_fee_count": 1
    });
  });

  it("counts the Travel Fee left out of a copy refused for having nothing else", async () => {
    const caller = copyCallerWithTravelFee([]);

    expect(await eventOf(() => caller.appointment.copyServices({ targetAppointmentId: "appointment_1", sourceAppointmentId: "source_1" }))).toMatchObject({
      outcome: "refused",
      "error.reason": "nothing_to_copy",
      "appointment_service.copied_count": 0,
      "appointment_service.skipped_travel_fee_count": 1
    });
  });

  it("tells a delete of an Appointment that is already gone", async () => {
    const caller = callerFor({
      appointment: { deleteMany: vi.fn().mockResolvedValue({ count: 0 }) },
      appointmentPhoto: { findMany: vi.fn().mockResolvedValue([]) }
    });

    expect(await eventOf(() => caller.appointment.delete({ id: "appointment_1" }))).toMatchObject({
      outcome: "success",
      "appointment.id": "appointment_1",
      "appointment.delete_result": "not_found",
      "appointment.photo_count": 0
    });
  });
});
