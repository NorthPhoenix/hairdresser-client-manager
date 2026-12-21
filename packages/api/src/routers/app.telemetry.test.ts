import { traceRequest } from "@hcm/telemetry";
import { phonePattern, setUpTelemetry, tearDownTelemetry } from "@hcm/telemetry/testing";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import type { TRPCContext } from "../context";
import { appRouter } from "../root";
import { withTransaction } from "../testSupport";

let telemetry: ReturnType<typeof setUpTelemetry>;

beforeEach(() => {
  telemetry = setUpTelemetry();
});

afterEach(tearDownTelemetry);

function callerFor(userId: string | null = "clerk_1") {
  return appRouter.createCaller({
    clerkAuth: { userId },
    // A crash report reads and writes nothing: any query would fail here.
    db: withTransaction({}),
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

  // What an app could send beside the report never gets into the line.
  for (const personal of ["Anna", "Petrova", "example.com"]) {
    expect(line).not.toContain(personal);
  }

  expect(line).not.toMatch(phonePattern("+1 312 555 0100"));

  const [event] = telemetry.events();

  expect(event).not.toHaveProperty("telemetry.blocked_keys");
  return event ?? {};
}

const minutes = 60_000;

describe("app.reportCrash", () => {
  it("writes the crash into the request's event", async () => {
    const happenedAt = Date.now() - 90 * minutes;
    const frames = Array.from({ length: 24 }, (_, index) => `s4.d.b${index}(SourceFile:${index + 10})`);

    const event = await eventOf(() =>
      callerFor().app.reportCrash({
        kind: "crash",
        happenedAt,
        versionCode: 46,
        versionName: "1.44.0",
        exceptions: ["java.lang.IllegalStateException", "java.lang.NumberFormatException"],
        frames,
        thread: "main",
        inForeground: true,
        droppedCount: 2
      })
    );

    expect(event).toMatchObject({
      outcome: "success",
      "trpc.procedure": "app.reportCrash",
      "app.crash.kind": "crash",
      "app.crash.happened_at": new Date(happenedAt).toISOString(),
      "app.crash.age_minutes": 90,
      "app.crash.version_code": 46,
      "app.crash.version": "1.44.0",
      "app.crash.exceptions": ["java.lang.IllegalStateException", "java.lang.NumberFormatException"],
      // The top 20 of them, and how many were sent.
      "app.crash.frames": frames.slice(0, 20),
      "app.crash.frame_count": 24,
      "app.crash.thread": "main",
      "app.crash.in_foreground": true,
      "app.crash.dropped_count": 2
    });
    expect(event["db.query_count"] ?? 0).toBe(0);
    expect(event).not.toHaveProperty("app.crash.unreadable_line_count");
  });

  it("takes the frames as Android prints them, and leaves out a line that is not a class or a frame", async () => {
    const frames = [
      "java.lang.Thread.sleep(Native method)",
      "s4.d.b(Unknown Source:43)",
      "com.northphoenix.hairdresserclientmanager.state.AppViewModel$loadStylist$1.invokeSuspend(AppViewModel.kt:611)",
      "a.B.<init>(B.kt:12)",
      "com.foo.Bar.-$$Nest$mstart(Unknown Source:0)",
      "androidx.compose.runtime.internal.ComposableLambdaImpl.invoke(ComposableLambda.jvm.kt:130)",
      "Anna Petrova, 10 Client St",
      "Позвонить завтра в 10:30"
    ];

    const event = await eventOf(() =>
      callerFor().app.reportCrash({
        kind: "crash",
        happenedAt: Date.now(),
        exceptions: ["java.lang.IllegalStateException", "Couldn't parse: anna@example.com", "ri.e$a"],
        frames
      })
    );

    expect(event).toMatchObject({
      "app.crash.exceptions": ["java.lang.IllegalStateException", "ri.e$a"],
      "app.crash.frames": frames.slice(0, 6),
      "app.crash.frame_count": 6,
      "app.crash.unreadable_line_count": 3
    });
    expect(JSON.stringify(event)).not.toContain("Позвонить");
  });

  it("writes a freeze with only what Android says of it", async () => {
    const event = await eventOf(() =>
      callerFor().app.reportCrash({ kind: "anr", happenedAt: Date.now() - 5 * minutes, frames: ["android.os.MessageQueue.nativePollOnce(Native Method)"], inForeground: true })
    );

    expect(event).toMatchObject({ "app.crash.kind": "anr", "app.crash.age_minutes": 5, "app.crash.frame_count": 1 });
    expect(event).not.toHaveProperty("app.crash.version_code");
    expect(event).not.toHaveProperty("app.crash.exceptions");
    expect(event).not.toHaveProperty("app.crash.thread");
  });

  it("keeps a report whose details it cannot read, and leaves what an exception said out", async () => {
    const event = await eventOf(() =>
      callerFor().app.reportCrash({
        kind: "out_of_memory",
        happenedAt: Date.now(),
        // A newer app's values, and text no app sends: left out, not refused, and never in the event.
        thread: "worker",
        versionCode: -1,
        versionName: "1.44.0 for Anna",
        frames: "s4.d.b(SourceFile:10)",
        message: "Anna Petrova, +1 312 555 0100, anna@example.com"
      } as never)
    );

    expect(event).toMatchObject({ outcome: "success", "app.crash.kind": "other", "app.crash.age_minutes": 0 });
    expect(event).not.toHaveProperty("app.crash.thread");
    expect(event).not.toHaveProperty("app.crash.version_code");
    expect(event).not.toHaveProperty("app.crash.version");
    expect(event).not.toHaveProperty("app.crash.frames");
    expect(event).not.toHaveProperty("app.crash.frame_count");
  });

  it("refuses a report without the time it happened", async () => {
    await expect(callerFor().app.reportCrash({ kind: "crash" } as never)).rejects.toMatchObject({ code: "BAD_REQUEST" });
    await expect(callerFor().app.reportCrash({ kind: "crash", happenedAt: 9e15 })).rejects.toMatchObject({ code: "BAD_REQUEST" });
  });

  it("refuses a report from someone not signed in, before writing anything of it", async () => {
    const event = await eventOf(() => callerFor(null).app.reportCrash({ kind: "crash", happenedAt: Date.now() }));

    expect(event).toMatchObject({ "trpc.error_code": "UNAUTHORIZED" });
    expect(event).not.toHaveProperty("app.crash.kind");
  });
});
