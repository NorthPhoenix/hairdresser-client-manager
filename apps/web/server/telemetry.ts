// Sets up telemetry when a route handler's module loads. Imported for that effect alone, at the
// top of every route.ts and of proxy.ts.
//
// Up to Next.js 16.2, instrumentation.ts was not enough on Vercel. There, the framework called a
// route's handler directly and started `register` without waiting for it: the root span of the
// first request on a new instance started before OpenTelemetry was set up, so that request got no
// span and no wide event. The module of a route (and of proxy.ts) loaded before its handler ran,
// so setting up here was always in time. From Next.js 16.5 the framework waits for `register`
// before it opens a request's span, so this is what sets telemetry up when `register` could not
// (docs/observability.md, "How it works").
import { registerTelemetry } from "@hcm/telemetry/node";

// Not while `next build` loads the modules to collect page data: it serves no requests.
if (process.env.NEXT_RUNTIME === "nodejs" && process.env.NEXT_PHASE !== "phase-production-build") {
  // registerTelemetry never throws and does nothing when instrumentation.ts was first.
  registerTelemetry({ serviceName: "hcm-web" });
}
