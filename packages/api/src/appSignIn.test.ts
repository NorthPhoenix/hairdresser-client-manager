import { annotate, traceRequest } from "@hcm/telemetry";
import { setUpTelemetry, tearDownTelemetry } from "@hcm/telemetry/testing";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { appSignInFields } from "./appSignIn";

function headers(values: Record<string, string>) {
  return new Headers(values);
}

describe("appSignInFields", () => {
  it("reads why the app had no kept token and how long each new token took", () => {
    expect(appSignInFields(headers({ "X-App-Sign-In": "kept=dropped;kept_ms=4;fresh=failed;fresh_ms=152" }))).toEqual({
      "auth.app_sign_in.kept": "dropped",
      "auth.app_sign_in.kept_ms": 4,
      "auth.app_sign_in.fresh": "failed",
      "auth.app_sign_in.fresh_ms": 152,
      "auth.app_sign_in.valid": true
    });
    expect(appSignInFields(headers({ "x-app-sign-in": " retry_ms = 9811 " }))).toEqual({
      "auth.app_sign_in.retry_ms": 9811,
      "auth.app_sign_in.valid": true
    });
    // A word of a later app is taken as it is.
    expect(appSignInFields(headers({ "X-App-Sign-In": "kept=offline_2;fresh=account_changed" }))).toMatchObject({
      "auth.app_sign_in.kept": "offline_2",
      "auth.app_sign_in.fresh": "account_changed"
    });
  });

  it("records nothing for a request without the header, as from apps before it", () => {
    expect(appSignInFields(headers({ "X-App-Version-Code": "34" }))).toEqual({});
  });

  it("leaves out every pair that is not one of its keys with a value of its kind", () => {
    const fields = appSignInFields(
      headers({
        "X-App-Sign-In": "kept=Dropped;fresh=ok;fresh_ms=12.5;retry_ms=-3;kept_ms=12345678;token=abc;fresh=a=b;kept=has space;; =;kept=" + "x".repeat(49)
      })
    );

    expect(fields).toEqual({ "auth.app_sign_in.fresh": "ok", "auth.app_sign_in.valid": true });
  });

  it("counts a header with nothing it can read, and one too long to read", () => {
    expect(appSignInFields(headers({ "X-App-Sign-In": "something else" }))).toEqual({ "auth.app_sign_in.valid": false });
    expect(appSignInFields(headers({ "X-App-Sign-In": `kept=none;${"x".repeat(300)}` }))).toEqual({ "auth.app_sign_in.valid": false });
  });
});

describe("appSignInFields in a request's event", () => {
  let telemetry: ReturnType<typeof setUpTelemetry>;

  beforeEach(() => {
    telemetry = setUpTelemetry();
  });

  afterEach(() => {
    tearDownTelemetry();
  });

  it("are written as they are read", async () => {
    await traceRequest({ method: "GET", route: "/api/trpc/[trpc]" }, async () => {
      annotate(appSignInFields(headers({ "X-App-Sign-In": "kept=no_session;kept_ms=0;fresh=failed;fresh_ms=10012;retry_ms=40" })));
      return { status: 401 };
    });

    const event = telemetry.events()[0]!;

    expect(event).toMatchObject({
      "auth.app_sign_in.kept": "no_session",
      "auth.app_sign_in.kept_ms": 0,
      "auth.app_sign_in.fresh": "failed",
      "auth.app_sign_in.fresh_ms": 10012,
      "auth.app_sign_in.retry_ms": 40,
      "auth.app_sign_in.valid": true
    });
    expect(event["telemetry.blocked_keys"]).toBeUndefined();
  });
});
