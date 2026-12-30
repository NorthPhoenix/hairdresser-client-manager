import { annotate } from "@hcm/telemetry";
import type { ClerkAuth, SignInProvider } from "./context";

/**
 * How old a session has to be before it is renewed: 12 hours. The app asks once its session is a
 * day old (auth/SessionRenewal.kt); the half day between leaves room for a phone clock that is
 * off. Below it the server says no, so a fault in the app that asked at every start could not
 * swap the Stylist's session again and again.
 */
export const sessionRenewalMinAgeMinutes = 12 * 60;

/**
 * Why `app.renewSession` gave no ticket: the server has no sign-in provider (`unavailable`), the
 * token names no session (`no_session_id`), the provider knows no such active session
 * (`not_active`: ended, revoked or removed since the token was made), it is someone else's
 * (`other_user`), it is not on the client (device) that asks (`other_client`: the token was used
 * elsewhere, or the app named no client), someone else is signed in as the user (`impersonated`: a
 * ticket would make that an ordinary session), or it is younger than [sessionRenewalMinAgeMinutes]
 * (`too_young`).
 */
export type SessionRenewalRefusal = "unavailable" | "no_session_id" | "not_active" | "other_user" | "other_client" | "impersonated" | "too_young";

/**
 * A sign-in ticket for the user of [auth] when its session may be renewed, else null; docs/adr/0021.
 *
 * Clerk's free plan ends every session 7 days after its sign-in, however much it is used. The
 * Android app trades a session that is a day old for a new one through this ticket, so that a
 * Stylist who uses the app is never asked to sign in, and one who has not opened it for about a
 * week is. The ticket signs in only the user of the token that asked, and only while that
 * token's session is still active at Clerk: a session ended or revoked since its token was made
 * (tokens last a minute) is not brought back. The app names its Clerk client ([clientId]), which
 * the token does not carry, so a token on its own, used anywhere else, gets no ticket.
 *
 * A refusal is an answer, null, after which the app does not ask about this session again while
 * it runs. When the provider cannot be asked, this throws what it threw (`auth.renewal.result`
 * `failed`), so the request fails and the app asks again at its next start or return. What was
 * decided is the request's `auth.renewal.*`.
 */
export async function sessionRenewalTicket(auth: ClerkAuth & { userId: string }, provider: SignInProvider | null | undefined, clientId?: string): Promise<string | null> {
  const refuse = (result: SessionRenewalRefusal, ageMinutes?: number) => {
    annotate({ "auth.renewal.result": result, "auth.renewal.session_age_minutes": ageMinutes });
    return null;
  };

  if (!provider) {
    return refuse("unavailable");
  }
  if (!auth.sessionId) {
    return refuse("no_session_id");
  }

  try {
    const session = await provider.session(auth.sessionId);

    if (!session || session.status !== "active") {
      return refuse("not_active");
    }
    if (session.userId !== auth.userId) {
      return refuse("other_user");
    }
    if (!clientId || session.clientId !== clientId) {
      return refuse("other_client");
    }
    if (session.impersonated) {
      return refuse("impersonated");
    }

    const ageMinutes = Math.floor((Date.now() - session.createdAt) / 60_000);

    if (ageMinutes < sessionRenewalMinAgeMinutes) {
      return refuse("too_young", ageMinutes);
    }

    const ticket = await provider.signInTicket(auth.userId);

    annotate({ "auth.renewal.result": "issued", "auth.renewal.session_age_minutes": ageMinutes });
    return ticket;
  } catch (error) {
    annotate({ "auth.renewal.result": "failed" });
    throw error;
  }
}
