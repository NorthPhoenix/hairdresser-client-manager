import { describe, expect, it, vi } from "vitest";
import { z } from "zod";
import { foldSpaces, maxAmountCents, textLimits, toOneLine } from "./input";
import { appRouter } from "./root";
import { additionalClientsLimit } from "./routers/appointment";
import type { TRPCContext } from "./context";
import { firstIssueOf, withTransaction } from "./testSupport";

const stylist = {
  id: "stylist_1",
  clerkId: "clerk_1",
  language: "en",
  timezone: "America/Chicago",
  salonAddress: "500 Salon Ave",
  onboardingCompletedAt: new Date(),
  createdAt: new Date(),
  updatedAt: new Date()
};

// A database that stores nothing: these tests are about what is refused before anything is
// written, and about the cleaned values that reach a create.
function createCaller() {
  const row = {
    id: "row_1",
    stylistId: "stylist_1",
    name: "",
    language: "en",
    defaultPriceCents: 0,
    createdAt: new Date(),
    updatedAt: new Date()
  };
  const db = {
    stylist: {
      findUnique: vi.fn().mockResolvedValue(stylist),
      update: vi.fn().mockResolvedValue(stylist)
    },
    client: {
      create: vi.fn().mockResolvedValue(row),
      findMany: vi.fn().mockResolvedValue([])
    },
    serviceMenuItem: {
      create: vi.fn().mockResolvedValue(row)
    },
    appointment: {
      updateMany: vi.fn()
    }
  };
  const caller = appRouter.createCaller({
    clerkAuth: {
      userId: "clerk_1"
    },
    db: withTransaction(db),
    photoOrigins: []
  } as unknown as TRPCContext);

  return {
    caller,
    db
  };
}

const tooLong = (limit: number) => "x".repeat(limit + 1);

describe("text limits", () => {
  it.each([
    ["Client name", "name", { name: tooLong(textLimits.name) }],
    ["Client phone", "phone", { name: "Anna", phone: tooLong(textLimits.phone) }],
    ["Client email", "email", { name: "Anna", email: `${tooLong(textLimits.email)}@example.com` }],
    ["Client address", "address", { name: "Anna", address: tooLong(textLimits.address) }],
    ["Client Note", "note", { name: "Anna", note: tooLong(textLimits.note) }]
  ])("refuses a %s that is too long", async (_label, field, input) => {
    const { caller, db } = createCaller();

    await expect(firstIssueOf(caller.clientProfile.save(input))).resolves.toEqual({
      code: "BAD_REQUEST",
      message: "Text is too long.",
      field
    });
    expect(db.client.create).not.toHaveBeenCalled();
  });

  it("refuses every other free text above its limit", async () => {
    const { caller } = createCaller();
    const appointmentId = "appointment_1";
    const clientId = "client_1";
    const startsAt = "2026-06-13T15:00:00.000Z";
    const refused = [
      [() => caller.clientProfile.list({ search: tooLong(textLimits.name) }), "search"],
      [() => caller.stylist.saveSettings({ language: "en", timezone: "UTC", salonAddress: tooLong(textLimits.address) }), "salonAddress"],
      [() => caller.stylist.bootstrap({ deviceTimezone: tooLong(textLimits.timezone) }), "deviceTimezone"],
      [() => caller.serviceMenu.save({ name: tooLong(textLimits.name) }), "name"],
      [() => caller.appointment.create({ inlineClientName: tooLong(textLimits.name), startsAt }), "inlineClientName"],
      [
        () => caller.appointment.create({ primaryClientId: clientId, startsAt, customLocationAddress: tooLong(textLimits.address) }),
        "customLocationAddress"
      ],
      [() => caller.appointment.update({ id: appointmentId, note: tooLong(textLimits.note) }), "note"],
      [() => caller.appointment.update({ id: appointmentId, customLocationAddress: tooLong(textLimits.address) }), "customLocationAddress"],
      [() => caller.appointment.addService({ appointmentId, clientId, name: tooLong(textLimits.name) }), "name"],
      [() => caller.appointment.addService({ appointmentId, clientId, name: "Cut", note: tooLong(textLimits.note) }), "note"],
      [() => caller.appointment.updateService({ id: "service_1", name: tooLong(textLimits.name), priceCents: 0 }), "name"],
      [() => caller.appointment.updateService({ id: "service_1", name: "Cut", priceCents: 0, note: tooLong(textLimits.note) }), "note"],
      [() => caller.appointment.addColorFormula({ appointmentServiceId: "service_1", formula: tooLong(textLimits.formula) }), "formula"],
      [
        () => caller.appointment.addColorFormula({ appointmentServiceId: "service_1", formula: "7N", placement: tooLong(textLimits.placement) }),
        "placement"
      ],
      [() => caller.appointment.updateColorFormula({ id: "formula_1", formula: tooLong(textLimits.formula) }), "formula"],
      [
        () => caller.appointment.updateColorFormula({ id: "formula_1", formula: "7N", placement: tooLong(textLimits.placement) }),
        "placement"
      ],
      [() => caller.appointment.addPhoto({ appointmentId, clientId, category: "after", fileKey: tooLong(200), url: "https://utfs.io/f/a" }), "fileKey"],
      [() => caller.appointment.addPhoto({ appointmentId, clientId, category: "after", fileKey: "a", url: `https://utfs.io/f/${tooLong(2000)}` }), "url"]
    ] as const;

    for (const [call, field] of refused) {
      await expect(firstIssueOf(call()), field).resolves.toEqual({
        code: "BAD_REQUEST",
        message: "Text is too long.",
        field
      });
    }
  });

  it("counts a limit in code points, so the app's own count (UTF-16 units) never passes it", async () => {
    const { caller, db } = createCaller();
    // One code point, two UTF-16 units as the app counts them.
    const emoji = "💇";

    await caller.clientProfile.save({ name: emoji.repeat(textLimits.name) });

    expect(db.client.create).toHaveBeenCalledWith({
      data: expect.objectContaining({ name: emoji.repeat(textLimits.name) })
    });
    await expect(firstIssueOf(caller.clientProfile.save({ name: emoji.repeat(textLimits.name + 1) }))).resolves.toEqual({
      code: "BAD_REQUEST",
      message: "Text is too long.",
      field: "name"
    });
  });

  it("accepts text of exactly the limit, counted after trimming", async () => {
    const { caller, db } = createCaller();
    const name = "x".repeat(textLimits.name);
    const note = "y".repeat(textLimits.note);

    await caller.clientProfile.save({
      name: `  ${name}  `,
      note: `\n${note}\n`
    });

    expect(db.client.create).toHaveBeenCalledWith({
      data: expect.objectContaining({
        name,
        note
      })
    });
  });
});

describe("one-line text", () => {
  it.each([
    ["a pasted line break", "Paste Test\nsecond line", "Paste Test second line"],
    ["a Windows line break with spaces around it", "Anna \r\n  Petrova", "Anna Petrova"],
    ["a vertical tab from a device contact", "Kim\u000bVert Importa", "Kim Vert Importa"],
    ["a tab", "Anna\tPetrova", "Anna Petrova"],
    ["a line separator", "Anna\u2028Petrova", "Anna Petrova"],
    ["an invisible control character", "Zoe\u0001Ctrl", "ZoeCtrl"],
    ["control characters at the ends", "\u0001 Anna \u007f", "Anna"]
  ])("stores a Client name with %s as one clean line", async (_label, typed, stored) => {
    const { caller, db } = createCaller();

    await caller.clientProfile.save({
      name: typed
    });

    expect(db.client.create).toHaveBeenCalledWith({
      data: expect.objectContaining({
        name: stored
      })
    });
  });

  it("makes one space of a run of line breaks with the spaces around it", async () => {
    const { caller, db } = createCaller();

    await caller.clientProfile.save({
      name: "  Anna \n \r\n\t  Maria\u0085\u0085Petrova  \n",
      phone: `${" ".repeat(4000)}+1 512\n${" ".repeat(4000)}555  0100\n`
    });

    expect(db.client.create).toHaveBeenCalledWith({
      data: expect.objectContaining({
        name: "Anna Maria Petrova",
        // Spaces that are not next to a line break stay as they were typed.
        phone: "+1 512 555  0100"
      })
    });
  });

  it("refuses a one-line text far over its limit, also when it is all spaces", async () => {
    const { caller, db } = createCaller();
    const refusedAs = (field: string) => ({
      code: "BAD_REQUEST",
      message: "Text is too long.",
      field
    });

    // Cleaning these took the server minutes before it was told how long they are.
    for (const name of [" ".repeat(1_000_000), `x${" ".repeat(200_000)}y`, `Anna${" ".repeat(10_000)}`]) {
      await expect(firstIssueOf(caller.clientProfile.save({ name }))).resolves.toEqual(refusedAs("name"));
    }

    await expect(firstIssueOf(caller.clientProfile.save({ name: "Anna", phone: " \n".repeat(100_000) }))).resolves.toEqual(
      refusedAs("phone")
    );
    await expect(firstIssueOf(caller.serviceMenu.save({ name: `x${" ".repeat(200_000)}y` }))).resolves.toEqual(
      refusedAs("name")
    );
    expect(db.client.create).not.toHaveBeenCalled();
    expect(db.serviceMenuItem.create).not.toHaveBeenCalled();
  });

  it("cleans a megabyte in the time it takes to read it", () => {
    const startedAt = performance.now();

    expect(toOneLine(" ".repeat(1_000_000))).toBe("");
    expect(toOneLine(`x${" ".repeat(1_000_000)}y`)).toHaveLength(1_000_002);
    expect(toOneLine(" \n".repeat(500_000))).toBe("");
    expect(toOneLine("a\n".repeat(500_000))).toBe(`${"a ".repeat(499_999)}a`);
    expect(toOneLine("\u0001".repeat(1_000_000))).toBe("");
    // Milliseconds. The pattern this replaced needed five seconds for 80,000 spaces.
    expect(performance.now() - startedAt).toBeLessThan(2000);
  });

  it("keeps the characters that join letters and emoji", async () => {
    const { caller, db } = createCaller();
    const family = "\u{1F469}\u200d\u{1F467}";

    await caller.clientProfile.save({
      name: `${family} Нина`
    });

    expect(db.client.create).toHaveBeenCalledWith({
      data: expect.objectContaining({
        name: `${family} Нина`
      })
    });
  });

  it.each([
    ["only a control character", "\u0001"],
    ["only line breaks", "\n\r\n"],
    ["only a zero-width space", "\u200b"],
    ["only invisible formatting characters", "\u200e\u2060\ufeff"]
  ])("refuses a name of %s like an empty one", async (_label, name) => {
    const { caller, db } = createCaller();

    await expect(caller.clientProfile.save({ name })).rejects.toMatchObject({
      code: "BAD_REQUEST"
    });
    await expect(caller.serviceMenu.save({ name })).rejects.toMatchObject({
      code: "BAD_REQUEST"
    });
    expect(db.client.create).not.toHaveBeenCalled();
    expect(db.serviceMenuItem.create).not.toHaveBeenCalled();
  });

  it("names the rule when a name has no visible character", async () => {
    const { caller } = createCaller();

    await expect(firstIssueOf(caller.clientProfile.save({ name: "\u200b" }))).resolves.toEqual({
      code: "BAD_REQUEST",
      message: "Name is required.",
      field: "name"
    });
  });

  it("cleans the phone and the Service Menu Item name the same way and keeps line breaks in a note", async () => {
    const { caller, db } = createCaller();

    await caller.clientProfile.save({
      name: "Anna",
      phone: "+1 512\n555 0100",
      address: "742 Evergreen Terrace\nAustin, TX",
      note: "Line one\nLine two"
    });
    await caller.serviceMenu.save({
      name: "Root\ncolor\u0001"
    });

    expect(db.client.create).toHaveBeenCalledWith({
      data: expect.objectContaining({
        phone: "+1 512 555 0100",
        address: "742 Evergreen Terrace\nAustin, TX",
        note: "Line one\nLine two"
      })
    });
    expect(db.serviceMenuItem.create).toHaveBeenCalledWith({
      data: expect.objectContaining({
        name: "Root color"
      })
    });
  });

  it("makes one space of each run of spaces in a Service Menu Item's name and group, also of other kinds of space", async () => {
    const { caller, db } = createCaller();

    // Written with escapes: a no-break space (U+00A0), an ideographic space (U+3000), an en space (U+2002), a thin space (U+2009).
    await caller.serviceMenu.save({
      name: "  Укладка вечерняя \u00a0 длинные\u3000волосы ",
      group: "Укладка\u2002\u2009 вечерняя"
    });

    expect(db.serviceMenuItem.create).toHaveBeenCalledWith({
      data: expect.objectContaining({
        name: "Укладка вечерняя длинные волосы",
        group: "Укладка вечерняя"
      })
    });
  });

  it("counts a Service Menu Item's name after its spaces are made one", async () => {
    const { caller, db } = createCaller();

    await caller.serviceMenu.save({
      name: `${"x".repeat(50)}${" ".repeat(500)}${"y".repeat(49)}`
    });

    expect(db.serviceMenuItem.create).toHaveBeenCalledWith({
      data: expect.objectContaining({
        name: `${"x".repeat(50)} ${"y".repeat(49)}`
      })
    });
    await expect(firstIssueOf(caller.serviceMenu.save({ name: `${"x".repeat(51)}  ${"y".repeat(50)}` }))).resolves.toEqual({
      code: "BAD_REQUEST",
      message: "Text is too long.",
      field: "name"
    });
  });

  it("keeps the characters that are not spaces when it makes one of each run", () => {
    // A zero-width space (U+200B) and a zero-width no-break space (U+FEFF) show nothing and are no
    // spaces: they stay where they were, as in a Client's name.
    expect(foldSpaces(" Root\u200b \t color\u00a0\u00a0×2 ")).toBe("Root\u200b color ×2");
    expect(foldSpaces("Root\ufeffcolor")).toBe("Root\ufeffcolor");
    expect(foldSpaces("Haircut")).toBe("Haircut");
    expect(foldSpaces("   ")).toBe("");
  });
});

describe("email", () => {
  it.each(["not an email@@", "plainaddress", "anna@", "@example.com", "anna@example", "anna@example..com", "anna @example.com"])(
    "refuses %s",
    async (email) => {
      const { caller, db } = createCaller();

      await expect(firstIssueOf(caller.clientProfile.save({ name: "Eve Invalid", email }))).resolves.toEqual({
        code: "BAD_REQUEST",
        message: "Email is not valid.",
        field: "email"
      });
      expect(db.client.create).not.toHaveBeenCalled();
    }
  );

  it.each(["", "  ", "anna@example.com", " anna.petrova+salon@mail.example.co.uk ", "анна@почта.рф"])("accepts %j", async (email) => {
    const { caller, db } = createCaller();

    await caller.clientProfile.save({
      name: "Anna",
      email
    });

    expect(db.client.create).toHaveBeenCalledWith({
      data: expect.objectContaining({
        email: email.trim()
      })
    });
  });
});

describe("timezone", () => {
  it.each(["Mars/Phobos", "america/chicago", "+03:00", "GMT+03:00", "12345", "Not a zone"])(
    "refuses %s as the Stylist's timezone",
    async (timezone) => {
      const { caller, db } = createCaller();

      await expect(firstIssueOf(caller.stylist.saveSettings({ language: "ru", timezone, salonAddress: "x" }))).resolves.toEqual({
        code: "BAD_REQUEST",
        message: "Timezone is not valid.",
        field: "timezone"
      });
      expect(db.stylist.update).not.toHaveBeenCalled();
    }
  );

  it.each(["America/Chicago", "Europe/Moscow", "Asia/Kolkata", "US/Central", "UTC", "Etc/GMT+5"])(
    "accepts %s as the Stylist's timezone",
    async (timezone) => {
      const { caller, db } = createCaller();

      await caller.stylist.saveSettings({
        language: "ru",
        timezone
      });

      expect(db.stylist.update).toHaveBeenCalledWith({
        where: {
          id: "stylist_1"
        },
        data: expect.objectContaining({
          timezone
        })
      });
    }
  );
});

describe("amounts and other numbers", () => {
  it("refuses an amount above the maximum wherever an amount is sent", async () => {
    const { caller, db } = createCaller();
    const tooMuch = maxAmountCents + 1;
    const refused = [
      [() => caller.serviceMenu.save({ name: "Typo Price", defaultPriceCents: tooMuch }), "defaultPriceCents"],
      [() => caller.appointment.addService({ appointmentId: "appointment_1", clientId: "client_1", name: "Typo Price", priceCents: tooMuch }), "priceCents"],
      [() => caller.appointment.updateService({ id: "service_1", name: "Typo Price", priceCents: tooMuch }), "priceCents"],
      [() => caller.appointment.update({ id: "appointment_1", finalTotalCentsOverride: tooMuch }), "finalTotalCentsOverride"],
      // What the app sent for a price it could not hold, and one past the 32-bit limit.
      [() => caller.serviceMenu.save({ name: "Typo Price", defaultPriceCents: 2_147_483_647 }), "defaultPriceCents"],
      [() => caller.serviceMenu.save({ name: "Typo Price", defaultPriceCents: 2_147_483_648 }), "defaultPriceCents"]
    ] as const;

    for (const [call, field] of refused) {
      await expect(firstIssueOf(call()), field).resolves.toEqual({
        code: "BAD_REQUEST",
        message: "Amount is too large.",
        field
      });
    }

    expect(db.serviceMenuItem.create).not.toHaveBeenCalled();
  });

  it("accepts the maximum amount", async () => {
    const { caller, db } = createCaller();

    await caller.serviceMenu.save({
      name: "Extensions",
      defaultPriceCents: maxAmountCents
    });

    expect(db.serviceMenuItem.create).toHaveBeenCalledWith({
      data: expect.objectContaining({
        defaultPriceCents: maxAmountCents
      })
    });
  });

  it("refuses photo dimensions the database cannot hold", async () => {
    const { caller } = createCaller();
    const photo = {
      appointmentId: "appointment_1",
      clientId: "client_1",
      category: "after",
      fileKey: "ut_file_1",
      url: "https://utfs.io/f/ut_file_1"
    } as const;

    await expect(caller.appointment.addPhoto({ ...photo, width: 2_147_483_648 })).rejects.toMatchObject({
      code: "BAD_REQUEST"
    });
    await expect(caller.appointment.addPhoto({ ...photo, height: 2_147_483_648 })).rejects.toMatchObject({
      code: "BAD_REQUEST"
    });
  });

  it("refuses a request key that is not one", async () => {
    const { caller, db } = createCaller();

    for (const requestKey of ["short", "has spaces in the key 123", "x".repeat(65)]) {
      await expect(firstIssueOf(caller.clientProfile.save({ name: "Anna", requestKey }))).resolves.toEqual({
        code: "BAD_REQUEST",
        message: "Request key is not valid.",
        field: "requestKey"
      });
    }

    expect(db.client.create).not.toHaveBeenCalled();
  });
});

// A zod schema as its own description of itself (`_zod.def`), which is how the lists are found.
type SchemaDefinition = { type: string; checks?: { _zod: { def: { check: string } } }[]; [key: string]: unknown };
type Schema = { _zod: { def: SchemaDefinition } };

const isSchema = (value: unknown): value is Schema => typeof value === "object" && value !== null && "_zod" in value && "def" in (value as Schema)._zod;

/**
 * Where [schema] takes a list (an array, a set or a map) whose length zod does not check before its
 * elements, by path. Zod checks it first when the list has a largest size among the size checks
 * it begins with (`.min()`, `.max()`, `.length()`): a check of another kind before `.max()`, such
 * as `.refine()`, may change the list, so zod then reads every element first. A record, a tuple's
 * rest and an object's checked extra keys (`.catchall()`) take any number of entries, and no
 * size check bounds them.
 */
function unboundedLists(schema: Schema, path = "", found: string[] = []): string[] {
  const definition = schema._zod.def;

  if (["array", "set", "map"].includes(definition.type)) {
    const sizeChecks = [];

    for (const check of definition.checks ?? []) {
      if (!/_(length|size)$|_equals$/.test(check._zod.def.check)) {
        break;
      }
      sizeChecks.push(check._zod.def.check);
    }

    if (!sizeChecks.some((check) => check === "max_length" || check === "max_size" || check === "length_equals" || check === "size_equals")) {
      found.push(path);
    }
  }

  const { catchall, rest } = definition;
  const checksExtraKeys = isSchema(catchall) && !["unknown", "any", "never"].includes(catchall._zod.def.type);

  if (definition.type === "record" || (definition.type === "tuple" && isSchema(rest)) || (definition.type === "object" && checksExtraKeys)) {
    found.push(path);
  }

  for (const [key, value] of Object.entries(definition)) {
    if (key === "checks") {
      continue;
    }

    const inner = isSchema(value)
      ? [[value, key === "element" ? `${path}[]` : path] as const]
      : Array.isArray(value)
        ? value.filter(isSchema).map((option) => [option, path] as const)
        : key === "shape" && typeof value === "object" && value !== null
          ? Object.entries(value).filter((entry): entry is [string, Schema] => isSchema(entry[1])).map(([field, child]) => [child, path ? `${path}.${field}` : field] as const)
          : [];

    for (const [child, childPath] of inner) {
      unboundedLists(child, childPath, found);
    }
  }

  return found;
}

type ProcedureWithInputs = { _def: { inputs: Schema[] } };
const procedures = appRouter._def.procedures as unknown as Record<string, ProcedureWithInputs>;

/** The input schema of the procedure called [name], as the router checks a request with it. */
function inputOf(name: string) {
  const [input] = procedures[name]!._def.inputs;

  return input as unknown as z.ZodType;
}

describe("lists", () => {
  // Zod looks at a list's length before its elements only when the list has a bound. A list
  // without one, sent with millions of wrong elements (a 4.5 MB request holds two million), makes
  // zod keep an issue for each and the refusal name them all: gigabytes of memory for one request.
  it("has a bound on every list a procedure takes, and no record", () => {
    const found = Object.entries(procedures).flatMap(([name, procedure]) =>
      procedure._def.inputs.flatMap((input) => unboundedLists(input).map((path) => `${name}: ${path}`))
    );

    expect(found).toEqual([]);
  });

  it("finds a list without a bound wherever it is in an input", () => {
    const schema = z.object({
      ids: z.array(z.string()).optional(),
      clients: z.array(z.object({ ids: z.array(z.string()).max(5) })).max(5),
      either: z.union([z.object({ tags: z.set(z.string()) }), z.string()]),
      cleaned: z.array(z.string()).max(5).transform((ids) => ids).pipe(z.array(z.string())),
      checkedFirst: z.array(z.string()).refine((ids) => ids.length > 0).max(5),
      sized: z.array(z.string()).min(1).length(2).refine((ids) => ids.length > 0),
      byName: z.record(z.string(), z.string()),
      pair: z.tuple([z.string(), z.number()]),
      pairThenMore: z.tuple([z.string()]).rest(z.number()),
      extraChecked: z.object({ name: z.string() }).catchall(z.number()),
      extraRefused: z.strictObject({ name: z.string() }),
      extraKept: z.looseObject({ name: z.string() })
    });

    expect(unboundedLists(schema as unknown as Schema)).toEqual(["ids", "either.tags", "cleaned", "checkedFirst", "byName", "pairThenMore", "extraChecked"]);
  });

  it("refuses an Appointment with too many additional Clients without reading them, with one issue", async () => {
    const { caller } = createCaller();
    const tooMany = Array.from({ length: 200_000 }, () => 1) as unknown as string[];
    const refusal = await caller.appointment
      .create({ primaryClientId: "client_1", startsAt: "2026-06-13T15:00:00.000Z", additionalClientIds: tooMany })
      .then(
        () => {
          throw new Error("The call was not refused.");
        },
        (reason: { code: string; message: string }) => reason
      );

    expect(refusal.code).toBe("BAD_REQUEST");
    expect(JSON.parse(refusal.message)).toEqual([expect.objectContaining({ code: "too_big", path: ["additionalClientIds"] })]);
  });

  it("takes an Appointment with as many additional Clients as the bound", () => {
    const create = inputOf("appointment.create");
    const clientIds = (count: number) => Array.from({ length: count }, (_, index) => `client_${index + 2}`);

    expect(create.safeParse({ primaryClientId: "client_1", startsAt: "2026-06-13T15:00:00.000Z", additionalClientIds: clientIds(additionalClientsLimit) }).success).toBe(true);
    expect(create.safeParse({ primaryClientId: "client_1", startsAt: "2026-06-13T15:00:00.000Z", additionalClientIds: clientIds(additionalClientsLimit + 1) }).success).toBe(false);
    expect(create.parse({ primaryClientId: "client_1", startsAt: "2026-06-13T15:00:00.000Z" })).toMatchObject({ additionalClientIds: [] });
  });

  it("refuses a request without a sign-in before it reads the input", async () => {
    const { db } = createCaller();
    const caller = appRouter.createCaller({ clerkAuth: { userId: null }, db: withTransaction(db), photoOrigins: [] } as unknown as TRPCContext);
    const tooMany = Array.from({ length: 1000 }, () => 1) as unknown as string[];

    await expect(caller.appointment.create({ primaryClientId: "client_1", startsAt: "not a time", additionalClientIds: tooMany })).rejects.toMatchObject({
      code: "UNAUTHORIZED"
    });
  });
});

describe("times", () => {
  // The app sends java.time's Instant.toString(), which always has the seconds and has a fraction
  // only when there is one; an expected `updatedAt` is the server's own, with milliseconds. Zod
  // 4.5 and later refuse a time without seconds, which the app has never sent.
  const sent = ["2026-06-13T15:00:00Z", "2026-06-13T15:00:00.120Z", "2026-06-13T15:00:00.123456789Z", new Date("2026-06-13T15:00:00Z").toISOString()];

  it.each(sent)("takes %s wherever the app sends a time", (time) => {
    const inputs = [
      ["appointment.create", { primaryClientId: "client_1", startsAt: time, endsAt: time }],
      ["appointment.update", { id: "appointment_1", startsAt: time, endsAt: time }],
      ["appointment.list", { start: time, end: time }],
      ["clientProfile.save", { id: "client_1", name: "Anna", expectedUpdatedAt: time }],
      ["stylist.saveSettings", { language: "en", timezone: "UTC", salonAddress: "", expectedUpdatedAt: time }]
    ] as const;

    for (const [name, input] of inputs) {
      expect(inputOf(name).safeParse(input).error?.issues, name).toBeUndefined();
    }
  });
});
