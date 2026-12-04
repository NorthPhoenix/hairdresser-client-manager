import type { Fields } from "@hcm/telemetry";

// The longest header read: a whole note is about 80 characters.
const maxHeaderLength = 300;
// A word of the note: what the app says happened, never what the sign-in provider said.
const wordPattern = /^[a-z][a-z0-9_]{0,47}$/;
// Whole milliseconds, up to nearly three hours.
const millisPattern = /^\d{1,7}$/;

const words = new Set(["kept", "fresh"]);
const millis = new Set(["kept_ms", "fresh_ms", "retry_ms"]);

/**
 * What the Android app tells about how a request came by its sign-in token, from its
 * `X-App-Sign-In` header, as fields of the request's event (`auth.app_sign_in.*`): why it had no
 * token kept on the phone, what came of asking for a new one before it went out, and how long it
 * waited for each, or for a new token after the server refused the request's sign-in. The server
 * sees only that a request came without a token or with one it refused; why the phone had none is
 * known there alone. The app sends the header only when it did not simply have its kept token, and
 * apps before it send none. Pairs of `key=value` joined by `;`: a pair that is not one of these
 * keys with a value of its kind is left out, so nothing else the header holds is recorded.
 */
export function appSignInFields(headers: Pick<Headers, "get">): Fields {
  const header = headers.get("x-app-sign-in");

  if (header === null) {
    return {};
  }

  const fields: Fields = {};

  if (header.length <= maxHeaderLength) {
    for (const pair of header.split(";")) {
      const [key = "", value = "", ...rest] = pair.split("=").map((part) => part.trim());

      if (rest.length > 0) {
        continue;
      }

      if (words.has(key) && wordPattern.test(value)) {
        fields[`auth.app_sign_in.${key}`] = value;
      } else if (millis.has(key) && millisPattern.test(value)) {
        fields[`auth.app_sign_in.${key}`] = Number(value);
      }
    }
  }

  // Whether any of it could be read: false shows an app that sends it wrong.
  fields["auth.app_sign_in.valid"] = Object.keys(fields).length > 0;

  return fields;
}
