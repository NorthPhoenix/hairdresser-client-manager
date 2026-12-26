// A tracer provider for tests, with the wide event processor writing into an array instead of
// stdout. Each call replaces the previous global provider.
import { context, propagation, trace, type Context } from "@opentelemetry/api";
import { AsyncLocalStorageContextManager } from "@opentelemetry/context-async-hooks";
import { W3CTraceContextPropagator } from "@opentelemetry/core";
import { BasicTracerProvider, SimpleSpanProcessor, type ReadableSpan, type Span, type SpanExporter, type SpanProcessor } from "@opentelemetry/sdk-trace-base";
import { readConfig, type TelemetryConfig } from "./config";
import { WideEventProcessor } from "./processor";
import { registry } from "./state";

export type SetUpOptions = {
  config?: Partial<TelemetryConfig>;
  write?: (line: string) => void;
  random?: () => number;
  /** Also export every span here, as Vercel's or an OTLP exporter would. */
  exporter?: SpanExporter;
  /** Put the exporting processor before the wide event processor instead of after it. */
  exporterFirst?: boolean;
  /** Wrap the processors as @vercel/otel does in production (`EndsOpenSpansWithRoot`). */
  endsOpenSpansWithRoot?: boolean;
};

/**
 * What @vercel/otel does around the processors it is given (registerTelemetry): when the root span
 * of a trace ends, it first ends every span of that trace that is still open.
 */
class EndsOpenSpansWithRoot implements SpanProcessor {
  private readonly traces = new Map<string, { rootSpanId: string; open: Span[] }>();

  constructor(private readonly processors: SpanProcessor[]) {}

  onStart(span: Span, parentContext: Context): void {
    const { traceId, spanId } = span.spanContext();

    if (!span.parentSpanContext?.spanId || !this.traces.has(traceId)) {
      this.traces.set(traceId, { rootSpanId: spanId, open: [] });
    } else {
      this.traces.get(traceId)?.open.push(span);
    }

    for (const processor of this.processors) {
      processor.onStart(span, parentContext);
    }
  }

  onEnding(span: Span): void {
    for (const processor of this.processors) {
      processor.onEnding?.(span);
    }
  }

  onEnd(span: ReadableSpan): void {
    const { traceId, spanId } = span.spanContext();
    const tracked = this.traces.get(traceId);

    if (tracked?.rootSpanId === spanId) {
      this.traces.delete(traceId);

      for (const open of tracked.open) {
        if (!open.ended) {
          open.end();
        }
      }
    } else if (tracked) {
      tracked.open = tracked.open.filter((open) => open.spanContext().spanId !== spanId);
    }

    for (const processor of this.processors) {
      processor.onEnd(span);
    }
  }

  async forceFlush(): Promise<void> {
    await Promise.all(this.processors.map((processor) => processor.forceFlush()));
  }

  async shutdown(): Promise<void> {
    await Promise.all(this.processors.map((processor) => processor.shutdown()));
  }
}

export function setUpTelemetry(options: SetUpOptions = {}) {
  const lines: string[] = [];

  trace.disable();
  context.disable();
  propagation.disable();
  registry().instance.internalErrors = 0;
  registry().instance.requestCount = 0;
  registry().skipped = new WeakSet();

  const processor = new WideEventProcessor({
    serviceName: "hcm-test",
    config: { ...readConfig({}), ...options.config },
    write: options.write ?? ((line) => lines.push(line)),
    random: options.random
  });
  const exporting = options.exporter ? [new SimpleSpanProcessor(options.exporter)] : [];
  const processors: SpanProcessor[] = options.exporterFirst ? [...exporting, processor as never] : [processor as never, ...exporting];
  const provider = new BasicTracerProvider({ spanProcessors: options.endsOpenSpansWithRoot ? [new EndsOpenSpansWithRoot(processors)] : processors });

  context.setGlobalContextManager(new AsyncLocalStorageContextManager().enable());
  propagation.setGlobalPropagator(new W3CTraceContextPropagator());
  trace.setGlobalTracerProvider(provider);

  return {
    lines,
    events: () => lines.map((line) => JSON.parse(line) as Record<string, unknown>),
    tracer: trace.getTracer("test")
  };
}

export function tearDownTelemetry() {
  trace.disable();
  context.disable();
  propagation.disable();
}

/**
 * Finds `phone` in a printed event or span, however it got written there: as typed, with its
 * digits run together ("+13125550100"), grouped another way ("555-01-00"), or cut short while
 * seven of its digits are left ("+1 312 555 ****"). It looks for seven digits that follow each
 * other in the number, with nothing but separators between them, so a piece of six digits or fewer
 * ("312 555") is not found. A test must not look for one: the same line holds random trace and
 * span ids and timings, and the shorter the piece, the more often they hold it by chance. Three
 * digits ("555") failed one test run in twelve; seven match about one line in a million. So a
 * number with fewer than seven digits is refused.
 */
export function phonePattern(phone: string): RegExp {
  const digits = phone.replace(/\D/g, "");

  if (digits.length < 7) {
    throw new Error(`A phone to look for needs seven digits or more: "${phone}" has ${digits.length}.`);
  }

  const runs = Array.from({ length: digits.length - 6 }, (_, start) => digits.slice(start, start + 7).split("").join("[\\s()./+\u2010-\u2014\u2212-]*"));

  return new RegExp(runs.join("|"));
}
