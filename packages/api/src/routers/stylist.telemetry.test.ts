import { traceRequest } from "@hcm/telemetry";
import { setUpTelemetry, tearDownTelemetry } from "@hcm/telemetry/testing";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { TRPCContext } from "../context";
import { appRouter } from "../root";

let telemetry: ReturnType<typeof setUpTelemetry>;

beforeEach(() => {
  telemetry = setUpTelemetry();
});

afterEach(tearDownTelemetry);

const stylistRow = {
  id: "stylist_1",
  clerkId: "clerk_1",
  language: "ru",
  timezone: "America/Chicago",
  salonAddress: null,
  onboardingCompletedAt: new Date("2026-06-13T12:00:00.000Z"),
  updatedAt: new Date("2026-06-13T12:00:00.000Z")
};

function callerFor(stylist: typeof stylistRow | null = stylistRow, create = vi.fn().mockResolvedValue(stylistRow)) {
  return appRouter.createCaller({
    clerkAuth: { userId: "clerk_1" },
    db: {
      stylist: {
        findUnique: vi.fn().mockResolvedValue(stylist),
        create,
        update: vi.fn()
      }
    },
    photoOrigins: []
  } as unknown as TRPCContext);
}

/** Runs one call as an HTTP request and returns its wide event, as printed. */
async function eventOf(call: () => Promise<unknown>) {
  await traceRequest({ method: "GET", route: "/api/trpc/[trpc]" }, async () => {
    await call();
    return { status: 200 };
  });

  expect(telemetry.lines).toHaveLength(1);

  const [event] = telemetry.events();

  expect(event).not.toHaveProperty("telemetry.blocked_keys");
  return event ?? {};
}

function deviceFieldsOf(event: Record<string, unknown>) {
  return Object.fromEntries(Object.entries(event).filter(([key]) => key.startsWith("app.device.")));
}

const phone = {
  screenWidthDp: 384,
  screenHeightDp: 832,
  fontScale: 1.149_999_976_158_142,
  densityDpi: 450,
  stableDensityDpi: 420,
  fontWeightAdjustment: 0,
  androidSdk: 35
};

describe("stylist.bootstrap: the phone's display facts", () => {
  it("writes what the app says of its phone into the request's event", async () => {
    const event = await eventOf(() => callerFor().stylist.bootstrap({ deviceLanguage: "ru", deviceTimezone: "America/Chicago", device: phone }));

    expect(event).toMatchObject({ outcome: "success", "trpc.procedure": "stylist.bootstrap", "trpc.input_fields": ["deviceLanguage", "deviceTimezone", "device"] });
    expect(deviceFieldsOf(event)).toEqual({
      "app.device.screen_width_dp": 384,
      "app.device.screen_height_dp": 832,
      // A Float of the phone's, to a hundredth.
      "app.device.font_scale": 1.15,
      "app.device.density_dpi": 450,
      "app.device.stable_density_dpi": 420,
      "app.device.font_weight_adjustment": 0,
      "app.device.android_sdk": 35
    });
  });

  it("writes none for an app that does not send them, as before", async () => {
    const event = await eventOf(() => callerFor().stylist.bootstrap());

    expect(event).toMatchObject({ outcome: "success", "stylist.id": "stylist_1" });
    expect(deviceFieldsOf(event)).toEqual({});
  });

  it("leaves out what it cannot read, and never refuses the settings for it", async () => {
    const odd = {
      screenWidthDp: -5,
      screenHeightDp: 812.5,
      fontScale: "large",
      densityDpi: 0,
      stableDensityDpi: 1_000_000,
      fontWeightAdjustment: 300,
      androidSdk: 36,
      // A newer app's field: not read.
      screenRound: true
    };

    const event = await eventOf(() => callerFor().stylist.bootstrap({ device: odd as unknown as typeof phone }));

    expect(event).toMatchObject({ outcome: "success" });
    expect(deviceFieldsOf(event)).toEqual({ "app.device.font_weight_adjustment": 300, "app.device.android_sdk": 36 });

    // A font size out of Android's range is left out; one in it is written to a hundredth.
    for (const [fontScale, written] of [[0.05, undefined], [11, undefined], [0.850_000_023_841_857_9, 0.85], [2, 2], [1.3, 1.3]] as const) {
      telemetry.lines.length = 0;

      const scaled = await eventOf(() => callerFor().stylist.bootstrap({ device: { fontScale } }));

      expect(scaled).toMatchObject({ outcome: "success" });
      expect(scaled["app.device.font_scale"]).toBe(written);
    }

    // A phone that does not say the rest: what it says is written.
    telemetry.lines.length = 0;
    const partial = await eventOf(() => callerFor().stylist.bootstrap({ device: { androidSdk: 26 } }));

    expect(partial).toMatchObject({ outcome: "success" });
    expect(deviceFieldsOf(partial)).toEqual({ "app.device.android_sdk": 26 });

    for (const notAnObject of ["384x832", 42, null, [384, 832]]) {
      telemetry.lines.length = 0;

      const answered = await eventOf(() => callerFor().stylist.bootstrap({ device: notAnObject as unknown as typeof phone }));

      expect(answered).toMatchObject({ outcome: "success" });
      expect(deviceFieldsOf(answered)).toEqual({});
    }
  });

  it("creates a new account's Stylist from the device's defaults beside them", async () => {
    const create = vi.fn().mockResolvedValue({ ...stylistRow, language: "en", onboardingCompletedAt: null });

    await expect(
      callerFor(null, create).stylist.bootstrap({ deviceLanguage: "en", deviceTimezone: "America/Chicago", device: phone })
    ).resolves.toMatchObject({ id: "stylist_1", language: "en" });
    expect(create).toHaveBeenCalledWith({ data: { clerkId: "clerk_1", language: "en", timezone: "America/Chicago" } });
  });
});
