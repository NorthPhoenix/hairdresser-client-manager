import type { SignInProvider } from "@hcm/api";
import { clerkFromEnvironment } from "./signIn";

/**
 * How long a ticket from `app.renewSession` can be used: 5 minutes. The app signs in with it as
 * soon as the answer comes; a ticket signs in once.
 */
export const ticketLifetimeSeconds = 5 * 60;

type ClerkClient = ReturnType<typeof clerkFromEnvironment>;

/** What a renewal asks of Clerk's Backend API. */
export type RenewalClerk = {
  sessions: Pick<ClerkClient["sessions"], "getSession">;
  signInTokens: Pick<ClerkClient["signInTokens"], "createSignInToken">;
};

/** Clerk, for `app.renewSession` (packages/api sessionRenewal.ts, docs/adr/0021), through [client]. */
export function signInProviderFrom(client: () => RenewalClerk): SignInProvider {
  return {
    async session(sessionId) {
      try {
        const session = await client().sessions.getSession(sessionId);

        return { userId: session.userId, status: session.status, createdAt: session.createdAt, impersonated: session.actor != null, clientId: session.clientId };
      } catch (error) {
        // Clerk answers 404 for a session it does not know. Anything else is a failure to ask it.
        if ((error as { status?: unknown } | null)?.status === 404) {
          return null;
        }

        throw error;
      }
    },

    async signInTicket(userId) {
      const signInToken = await client().signInTokens.createSignInToken({ userId, expiresInSeconds: ticketLifetimeSeconds });

      return signInToken.token;
    }
  };
}

/** The provider of this server, with its own Clerk client. */
export const clerkSignInProvider: SignInProvider = signInProviderFrom(clerkFromEnvironment);
