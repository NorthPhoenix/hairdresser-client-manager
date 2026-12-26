import type { SignInProvider } from "@hcm/api";
import { clerkFromEnvironment } from "./signIn";

/**
 * How long a ticket from `app.renewSession` can be used: 5 minutes. The app signs in with it as
 * soon as the answer comes; a ticket signs in once.
 */
const ticketLifetimeSeconds = 5 * 60;

/** Clerk, for `app.renewSession` (packages/api sessionRenewal.ts, docs/adr/0021), through this server's own client. */
export const clerkSignInProvider: SignInProvider = {
  async session(sessionId) {
    try {
      const session = await clerkFromEnvironment().sessions.getSession(sessionId);

      return { userId: session.userId, status: session.status, createdAt: session.createdAt };
    } catch (error) {
      // Clerk answers 404 for a session it does not know. Anything else is a failure to ask it.
      if ((error as { status?: unknown } | null)?.status === 404) {
        return null;
      }

      throw error;
    }
  },

  async signInTicket(userId) {
    const signInToken = await clerkFromEnvironment().signInTokens.createSignInToken({ userId, expiresInSeconds: ticketLifetimeSeconds });

    return signInToken.token;
  }
};
