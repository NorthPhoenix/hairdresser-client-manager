import { traceRequest } from "@hcm/telemetry";
import { setUpTelemetry, tearDownTelemetry } from "@hcm/telemetry/testing";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { ProviderSession, SignInProvider, TRPCContext } from "./context";
import { appRouter } from "./root";
import { sessionRenewalMinAgeMinutes } from "./sessionRenewal";
import { withTransaction } from "./testSupport";

let telemetry: ReturnType<typeof setUpTelemetry>;

beforeEach(() => {
  telemetry = setUpTelemetry();
});

afterEach(tearDownTelemetry);

const hours = 60 * 60_000;
const ticket = "sit_secretTicketValue123";

/** A provider that knows one session, of [session], and hands out [ticket]; it records what it was asked. */
function providerWith(session: ProviderSession | null, overrides: Partial<SignInProvider> = {}) {
  const asked = { sessions: [] as string[], tickets: [] as string[] };
  const provider: SignInProvider = {
    session: async (sessionId) => {
      asked.sessions.push(sessionId);
      return session;
    },
    signInTicket: async (userId) => {
      asked.tickets.push(userId);
      return ticket;
    },
    ...overrides
  };

  return { provider, asked };
}

function callerFor(auth: { userId: string | null; sessionId?: string | null }, signInProvider: SignInProvider | null) {
  return appRouter.createCaller({
    clerkAuth: auth,
    // A renewal reads and writes nothing in the database: any query would fail here.
    db: withTransaction({}),
    photoOrigins: [],
    signInProvider
  } as unknown as TRPCContext);
}

/** Runs one `app.renewSession` as an HTTP request: its answer, or what it threw, and its wide event as printed. */
async function renewal(auth: { userId: string | null; sessionId?: string | null }, provider: SignInProvider | null, input: { clientId?: string } = { clientId: "client_1" }) {
  let answer: { ticket: string | null } | undefined;
  let thrown: unknown;

  await traceRequest({ method: "POST", route: "/api/trpc/[trpc]" }, async () => {
    try {
      answer = await callerFor(auth, provider).app.renewSession(input);
      return { status: 200 };
    } catch (error) {
      thrown = error;
      return { status: (error as { code?: string }).code === "UNAUTHORIZED" ? 401 : 500 };
    }
  });

  expect(telemetry.lines).toHaveLength(1);
  // The ticket signs the Stylist in: it is never written down.
  expect(telemetry.lines[0]).not.toContain(ticket);

  const [event] = telemetry.events();

  expect(event).not.toHaveProperty("telemetry.blocked_keys");
  return { answer, thrown, event: event ?? {} };
}

const signedIn = { userId: "user_1", sessionId: "sess_1" };
const active = (ageHours: number, userId = "user_1"): ProviderSession => ({ userId, status: "active", createdAt: Date.now() - ageHours * hours, clientId: "client_1" });

describe("app.renewSession", () => {
  it("gives a ticket for the token's own user once its session is 12 hours old", async () => {
    const { provider, asked } = providerWith(active(25));
    const { answer, event } = await renewal(signedIn, provider);

    expect(answer).toEqual({ ticket });
    expect(asked).toEqual({ sessions: ["sess_1"], tickets: ["user_1"] });
    expect(event).toMatchObject({ outcome: "success", "auth.renewal.result": "issued", "auth.renewal.session_age_minutes": 25 * 60 });
  });

  it("gives none for a session younger than that, and asks for no ticket", async () => {
    const { provider, asked } = providerWith(active(sessionRenewalMinAgeMinutes / 60 - 0.5));
    const { answer, event } = await renewal(signedIn, provider);

    expect(answer).toEqual({ ticket: null });
    expect(asked.tickets).toEqual([]);
    expect(event).toMatchObject({ outcome: "success", "auth.renewal.result": "too_young", "auth.renewal.session_age_minutes": 11 * 60 + 30 });
  });

  it("gives none for a session that is no longer active at Clerk, so a revoked one is not brought back", async () => {
    for (const status of ["revoked", "ended", "removed", "expired"]) {
      telemetry.lines.length = 0;

      const { provider, asked } = providerWith({ ...active(30), status });
      const { answer, event } = await renewal(signedIn, provider);

      expect(answer).toEqual({ ticket: null });
      expect(asked.tickets).toEqual([]);
      expect(event).toMatchObject({ "auth.renewal.result": "not_active" });
    }
  });

  it("gives none for a session Clerk does not know", async () => {
    const { provider, asked } = providerWith(null);
    const { answer, event } = await renewal(signedIn, provider);

    expect(answer).toEqual({ ticket: null });
    expect(asked.tickets).toEqual([]);
    expect(event).toMatchObject({ "auth.renewal.result": "not_active" });
  });

  it("gives none for a session of another user than the token's", async () => {
    const { provider, asked } = providerWith(active(30, "user_2"));
    const { answer, event } = await renewal(signedIn, provider);

    expect(answer).toEqual({ ticket: null });
    expect(asked.tickets).toEqual([]);
    expect(event).toMatchObject({ "auth.renewal.result": "other_user" });
  });

  it("gives none for a session on another device than the one that asks, or when the app names none", async () => {
    for (const input of [{ clientId: "client_2" }, {}]) {
      telemetry.lines.length = 0;

      const { provider, asked } = providerWith(active(30));
      const { answer, event } = await renewal(signedIn, provider, input);

      expect(answer).toEqual({ ticket: null });
      expect(asked.tickets).toEqual([]);
      expect(event).toMatchObject({ outcome: "success", "auth.renewal.result": "other_client" });
    }
  });

  it("gives none for a session in which someone else is signed in as the user, so it stays an impersonation", async () => {
    const { provider, asked } = providerWith({ ...active(30), impersonated: true });
    const { answer, event } = await renewal(signedIn, provider);

    expect(answer).toEqual({ ticket: null });
    expect(asked.tickets).toEqual([]);
    expect(event).toMatchObject({ "auth.renewal.result": "impersonated" });
  });

  it("gives none when the token names no session, without asking Clerk", async () => {
    const { provider, asked } = providerWith(active(30));
    const { answer, event } = await renewal({ userId: "user_1", sessionId: null }, provider);

    expect(answer).toEqual({ ticket: null });
    expect(asked).toEqual({ sessions: [], tickets: [] });
    expect(event).toMatchObject({ "auth.renewal.result": "no_session_id" });
  });

  it("gives none on a server without a sign-in provider (the dev backend)", async () => {
    const { answer, event } = await renewal(signedIn, null);

    expect(answer).toEqual({ ticket: null });
    expect(event).toMatchObject({ outcome: "success", "auth.renewal.result": "unavailable" });
  });

  it("fails, so that the app asks again later, when Clerk cannot be asked about the session or for the ticket", async () => {
    const unreachable = new Error("Clerk did not answer");

    for (const overrides of [{ session: vi.fn().mockRejectedValue(unreachable) }, { signInTicket: vi.fn().mockRejectedValue(unreachable) }]) {
      telemetry.lines.length = 0;

      const { provider } = providerWith(active(30), overrides);
      const { answer, thrown, event } = await renewal(signedIn, provider);

      // Not the null of a refusal, after which the app would not ask about this session again.
      expect(answer).toBeUndefined();
      expect(thrown).toMatchObject({ code: "INTERNAL_SERVER_ERROR", cause: unreachable });
      expect(event).toMatchObject({ "auth.renewal.result": "failed", "trpc.error_code": "INTERNAL_SERVER_ERROR" });
    }
  });

  it("is refused without a sign-in, before Clerk is asked", async () => {
    const { provider, asked } = providerWith(active(30));
    const { answer, thrown } = await renewal({ userId: null, sessionId: "sess_1" }, provider);

    expect(answer).toBeUndefined();
    expect(thrown).toMatchObject({ code: "UNAUTHORIZED" });
    expect(asked).toEqual({ sessions: [], tickets: [] });
  });
});

describe("the server's provider (apps/web/server/sessionRenewal.ts)", () => {
  type Provider = { signInProviderFrom: (client: () => unknown) => SignInProvider; ticketLifetimeSeconds: number };

  async function loadProvider(): Promise<Provider> {
    return await import(/* @vite-ignore */ new URL("../../../apps/web/server/sessionRenewal.ts", import.meta.url).href);
  }

  it("knows no session that Clerk answers 404 for, and passes on any other failure", async () => {
    const { signInProviderFrom } = await loadProvider();
    const failing = (status: number) => {
      const error = Object.assign(new Error(`Clerk answered ${status}`), { status });

      return signInProviderFrom(() => ({ sessions: { getSession: vi.fn().mockRejectedValue(error) } }));
    };

    await expect(failing(404).session("sess_1")).resolves.toBeNull();
    await expect(failing(500).session("sess_1")).rejects.toMatchObject({ status: 500 });
    await expect(failing(429).session("sess_1")).rejects.toMatchObject({ status: 429 });
  });

  it("reads the session's user, status, start, client and any impersonation from Clerk", async () => {
    const { signInProviderFrom } = await loadProvider();
    const session = { id: "sess_1", clientId: "client_1", userId: "user_1", status: "active", createdAt: 1_000, expireAt: 2_000, actor: null };
    const getSession = vi.fn().mockResolvedValueOnce(session).mockResolvedValueOnce({ ...session, actor: { sub: "user_admin" } });
    const provider = signInProviderFrom(() => ({ sessions: { getSession } }));

    await expect(provider.session("sess_1")).resolves.toEqual({ userId: "user_1", status: "active", createdAt: 1_000, impersonated: false, clientId: "client_1" });
    await expect(provider.session("sess_1")).resolves.toMatchObject({ impersonated: true });
    expect(getSession).toHaveBeenCalledWith("sess_1");
  });

  it("asks for a ticket for the user that lasts 5 minutes", async () => {
    const { signInProviderFrom, ticketLifetimeSeconds } = await loadProvider();
    const createSignInToken = vi.fn().mockResolvedValue({ token: ticket });
    const provider = signInProviderFrom(() => ({ signInTokens: { createSignInToken } }));

    await expect(provider.signInTicket("user_1")).resolves.toBe(ticket);
    expect(createSignInToken).toHaveBeenCalledWith({ userId: "user_1", expiresInSeconds: 300 });
    expect(ticketLifetimeSeconds).toBe(300);
  });
});
