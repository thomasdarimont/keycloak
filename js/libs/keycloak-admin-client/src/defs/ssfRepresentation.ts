export interface SsfStreamDeliveryConfig {
  method?: string;
  endpoint_url?: string;
  authorization_header?: string;
  additional_parameters?: Record<string, unknown>;
}

export interface SsfClientStreamRepresentation {
  streamId?: string;
  description?: string;
  status?: string;
  statusReason?: string;
  audience?: string[];
  delivery?: SsfStreamDeliveryConfig;
  eventsSupported?: string[];
  eventsRequested?: string[];
  eventsDelivered?: string[];
  createdAt?: number;
  updatedAt?: number;
  lastVerifiedAt?: number;
}

export interface SsfStreamConfigInputRepresentation {
  description?: string;
  events_requested?: string[];
  events_delivered?: string[];
  delivery?: SsfStreamDeliveryConfig;
  aud?: string[];
  iss?: string;
  format?: string;
}

export interface SsfStreamStatusRepresentation {
  stream_id?: string;
  status?: string;
  reason?: string;
}

/** SSF 1.0 §7.1.1 stream configuration wire shape. */
export interface SsfStreamRepresentation {
  stream_id?: string;
  description?: string;
  iss?: string;
  aud?: string | string[];
  events_supported?: string[];
  events_requested?: string[];
  events_delivered?: string[];
  delivery?: SsfStreamDeliveryConfig;
  min_verification_interval?: number;
}

export interface SsfConfigRepresentation {
  defaultSupportedEvents?: string[];
  availableSupportedEvents?: string[];
  nativelyEmittedEvents?: string[];
  defaultPushEndpointConnectTimeoutMillis?: number;
  defaultPushEndpointSocketTimeoutMillis?: number;
  defaultUserSubjectFormat?: string;
}

export interface SsfAdminSubjectRequest {
  type?: string;
  value?: string;
}

export interface SsfAdminSubjectResponse {
  status?: string;
  entity_type?: string;
  entity_id?: string;
  source_org_alias?: string;
}

export interface SsfEmitEventRequest {
  eventType?: string;
  sub_id?: Record<string, unknown>;
  subjectType?: string;
  subjectValue?: string;
  event?: Record<string, unknown>;
}

export interface SsfEmitEventResponse {
  status?: string;
  jti?: string;
  message?: string;
}

export interface SsfEventRepresentation {
  jti?: string;
  eventType?: string;
  deliveryMethod?: string;
  status?: string;
  attempts?: number;
  createdAt?: number;
  nextAttemptAt?: number;
  deliveredAt?: number;
  lastError?: string;
  streamId?: string;
  decodedSet?: Record<string, unknown>;
  userId?: string;
}

export interface SsfDeleteEventsResponse {
  deleted?: number;
}

export interface SsfEventStatsStatusEntry {
  count?: number;
  oldestCreatedAt?: string;
}

export interface SsfEventStatsRepresentation {
  statuses?: Record<string, SsfEventStatsStatusEntry>;
}

/**
 * State of an SSF event mapper of a receiver, or of one of the event types it
 * handles, with regard to the stream of the receiver.
 */
export type SsfReceiverMapperState =
  | "DELIVERED"
  | "UNKNOWN"
  | "PENDING_SYNC"
  | "NOT_DELIVERED"
  | "NO_STREAM";

export interface SsfReceiverMapperStatusRepresentation {
  name?: string;
  /** Mappers are applied to an event by ascending priority. */
  priority?: number;
  state?: SsfReceiverMapperState;
  /** State per handled event type, keyed by full event type URI. */
  eventTypes?: Record<string, SsfReceiverMapperState>;
  /**
   * The handled event types in the order of eventTypes, as alias where the
   * event type has one and as full event type URI otherwise.
   */
  eventAliases?: string[];
  /** Ids of the actions the mapper executes for an event, in execution order. */
  actions?: string[];
}

/**
 * How the SSF event mappers of a receiver relate to its stream, computed from
 * the stream state the server stored at the last stream creation, refresh or sync.
 */
export interface SsfReceiverStreamSyncStatusRepresentation {
  /** Alias of the identity provider the receiver is linked to, if any. */
  linkedIdentityProviderAlias?: string;
  /** Whether the linked identity provider does not exist (anymore). */
  linkedIdentityProviderMissing?: boolean;
  streamId?: string;
  keycloakManaged?: boolean;
  /** Seconds since the epoch. */
  lastRefreshedAt?: number;
  inSync?: boolean;
  notRequested?: string[];
  notDelivered?: string[];
  requestedWithoutMapper?: string[];
  /**
   * Status per SSF event mapper, keyed by mapper id, in the order in which
   * the mappers are applied to an event.
   */
  mappers?: Record<string, SsfReceiverMapperStatusRepresentation>;
}

/** An SSF event type selectable for an SSF event mapper of a receiver. */
export interface SsfReceiverEventTypeRepresentation {
  /** Alias of the event type, e.g. CaepSessionRevoked, if it has one. */
  alias?: string;
  /** Full event type URI. */
  eventType: string;
  /** Whether the transmitter supports the event type, if known. */
  supportedByTransmitter?: boolean;
}
