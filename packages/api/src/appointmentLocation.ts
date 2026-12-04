import { annotate } from "@hcm/telemetry";
import type { Db } from "./context";

type AppointmentLocation = {
  locationType: "inSalon" | "atHome";
  locationAddress: string | null;
  locationAddressIsCustom?: boolean | null;
  primaryClient: {
    address: string | null;
  };
};

/**
 * Whether an at-home Appointment is at an address the Stylist typed rather than at its primary
 * Client's. Appointments from before the flag existed are told apart by comparing the two.
 */
export function hasCustomAddress(appointment: AppointmentLocation) {
  if (appointment.locationType !== "atHome") {
    return false;
  }

  return (
    appointment.locationAddressIsCustom ??
    (appointment.locationAddress ?? "") !== (appointment.primaryClient.address ?? "")
  );
}

export async function getSalonAddress(db: Db, stylistId: string) {
  const stylist = await db.stylist.findUniqueOrThrow({
    where: {
      id: stylistId
    },
    select: {
      salonAddress: true
    }
  });

  return stylist.salonAddress ?? "";
}

export async function getClientAddress(db: Db, clientId: string) {
  const client = await db.client.findUniqueOrThrow({
    where: {
      id: clientId
    },
    select: {
      address: true
    }
  });

  return client.address ?? "";
}

/**
 * Gives Client [clientId]'s new [address] to the Scheduled at-home Appointments that are at the
 * Client's address: those of which the Client is the primary Client and that have no address typed
 * for them. They show it, are mapped to it, and remind the Client of it, as in-salon ones take a new
 * salon address. [previous] is the address the Client had: an Appointment from before there was a
 * flag for a typed address is at the Client's address when it has that one, or none. Appointments
 * with an outcome keep the address they had (until they are Scheduled again).
 */
export async function followClientAddress(db: Db, stylistId: string, clientId: string, previous: string, address: string) {
  if (previous === address) {
    return;
  }

  const moved = await db.appointment.updateMany({
    where: {
      stylistId,
      primaryClientId: clientId,
      status: "scheduled",
      locationType: "atHome",
      OR: [
        {
          locationAddressIsCustom: false
        },
        // From before the flag: at the Client's address, or at none (an address is never typed empty).
        {
          locationAddressIsCustom: null,
          locationAddress: previous
        },
        {
          locationAddressIsCustom: null,
          locationAddress: ""
        },
        {
          locationAddressIsCustom: null,
          locationAddress: null
        }
      ]
    },
    data: {
      locationAddress: address,
      locationAddressIsCustom: false
    }
  });

  annotate(() => ({ "client.appointment_address_moved_count": moved.count }));
}

/**
 * Makes [address], typed for an at-home Appointment, the address of its primary Client [clientId]
 * as well, when that Client has none: the Stylist asked for it in the same save. A Client who has
 * an address keeps it. True when it was saved: the Appointment is then at that Client's address.
 */
export async function saveAddressToClient(db: Db, stylistId: string, clientId: string, address: string) {
  if (!address) {
    annotate({ "appointment.location_save_result": "no_address" });
    return false;
  }

  const client = await db.client.findFirst({
    where: {
      id: clientId,
      stylistId
    },
    select: {
      address: true
    }
  });

  if (!client || client.address?.trim()) {
    annotate({ "appointment.location_save_result": client ? "client_has_address" : "client_not_found" });
    return false;
  }

  // An update of the Client, so that a Client form loaded before it is refused (docs/adr/0015).
  await db.client.update({
    where: {
      id: clientId
    },
    data: {
      address
    }
  });

  annotate({ "appointment.location_save_result": "saved" });
  // Other bookings at this Client's home had no address until now.
  await followClientAddress(db, stylistId, clientId, client.address ?? "", address);

  return true;
}

/**
 * The Appointment fields to write when another Client becomes primary. An at-home Appointment
 * without a custom address is at its primary Client's address, so it moves to the new primary's:
 * a former primary's home address must not stay on the Appointment.
 */
export async function getPrimaryClientChange(db: Db, appointment: AppointmentLocation, clientId: string) {
  if (appointment.locationType !== "atHome" || hasCustomAddress(appointment)) {
    return {
      primaryClientId: clientId
    };
  }

  return {
    primaryClientId: clientId,
    locationAddress: await getClientAddress(db, clientId),
    locationAddressIsCustom: false
  };
}
