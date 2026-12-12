import type {
  SsfAdminSubjectRequest,
  SsfAdminSubjectResponse,
  SsfClientStreamRepresentation,
  SsfConfigRepresentation,
  SsfDeleteEventsResponse,
  SsfEmitEventRequest,
  SsfEmitEventResponse,
  SsfEventRepresentation,
  SsfEventStatsRepresentation,
  SsfStreamConfigInputRepresentation,
  SsfStreamRepresentation,
  SsfStreamStatusRepresentation,
  SsfReceiverEventTypeRepresentation,
  SsfReceiverStreamSyncStatusRepresentation,
} from "../defs/ssfRepresentation.js";
import type { KeycloakAdminClient } from "../client.js";
import Resource from "./resource.js";

export interface SsfClientQuery {
  clientId: string;
}

export interface SsfPendingEventQuery extends SsfClientQuery {
  jti: string;
}

export interface SsfDeleteEventsQuery {
  status: string;
  olderThan?: string;
}

export class Ssf extends Resource<{ realm?: string }> {
  constructor(client: KeycloakAdminClient) {
    super(client, {
      path: "/admin/realms/{realm}/ssf",
      getUrlParams: () => ({
        realm: client.realmName,
      }),
      getBaseUrl: () => client.baseUrl,
    });
  }

  public getConfig = this.makeRequest<void, SsfConfigRepresentation>({
    method: "GET",
    path: "/config",
  });

  public getEventStats = this.makeRequest<void, SsfEventStatsRepresentation>({
    method: "GET",
    path: "/events/stats",
  });

  public deleteEvents = this.makeRequest<
    SsfDeleteEventsQuery,
    SsfDeleteEventsResponse
  >({
    method: "DELETE",
    path: "/events",
    queryParamKeys: ["status", "olderThan"],
  });

  public deleteQueuedEvents = this.makeRequest<void, SsfDeleteEventsResponse>({
    method: "DELETE",
    path: "/events/queued",
  });

  public findClientStream = this.makeRequest<
    SsfClientQuery,
    SsfClientStreamRepresentation | null
  >({
    method: "GET",
    path: "/clients/{clientId}/stream",
    urlParamKeys: ["clientId"],
    catchNotFound: true,
  });

  public createClientStream = this.makeUpdateRequest<
    SsfClientQuery,
    SsfStreamConfigInputRepresentation,
    SsfClientStreamRepresentation
  >({
    method: "POST",
    path: "/clients/{clientId}/stream",
    urlParamKeys: ["clientId"],
  });

  public updateClientStream = this.makeUpdateRequest<
    SsfClientQuery,
    SsfStreamConfigInputRepresentation,
    SsfClientStreamRepresentation
  >({
    method: "PATCH",
    path: "/clients/{clientId}/stream",
    urlParamKeys: ["clientId"],
  });

  public deleteClientStream = this.makeRequest<SsfClientQuery, void>({
    method: "DELETE",
    path: "/clients/{clientId}/stream",
    urlParamKeys: ["clientId"],
  });

  public verifyClientStream = this.makeRequest<SsfClientQuery, void>({
    method: "POST",
    path: "/clients/{clientId}/stream/verify",
    urlParamKeys: ["clientId"],
  });

  public verifyReceiverStream = this.makeRequest<{ alias: string }, void>({
    method: "POST",
    path: "/receivers/{alias}/verify",
    urlParamKeys: ["alias"],
  });

  public createReceiverStream = this.makeRequest<
    { alias: string },
    SsfStreamRepresentation
  >({
    method: "POST",
    path: "/receivers/{alias}/stream",
    urlParamKeys: ["alias"],
  });

  public getReceiverStream = this.makeRequest<
    { alias: string },
    SsfStreamRepresentation | null
  >({
    method: "GET",
    path: "/receivers/{alias}/stream",
    urlParamKeys: ["alias"],
    catchNotFound: true,
  });

  public refreshReceiverStream = this.makeRequest<
    { alias: string },
    SsfStreamRepresentation
  >({
    method: "POST",
    path: "/receivers/{alias}/stream/refresh",
    urlParamKeys: ["alias"],
  });

  public getReceiverStreamSyncStatus = this.makeRequest<
    { alias: string },
    SsfReceiverStreamSyncStatusRepresentation | null
  >({
    method: "GET",
    path: "/receivers/{alias}/stream/sync-status",
    urlParamKeys: ["alias"],
    catchNotFound: true,
  });

  public syncReceiverStream = this.makeRequest<
    { alias: string },
    SsfReceiverStreamSyncStatusRepresentation
  >({
    method: "POST",
    path: "/receivers/{alias}/stream/sync",
    urlParamKeys: ["alias"],
  });

  public getReceiverEventTypes = this.makeRequest<
    { alias: string },
    SsfReceiverEventTypeRepresentation[]
  >({
    method: "GET",
    path: "/receivers/{alias}/event-types",
    urlParamKeys: ["alias"],
  });

  public getReceiverAvailableEvents = this.makeRequest<void, string[]>({
    method: "GET",
    path: "/receivers/available-events",
  });

  public deleteReceiverStream = this.makeRequest<{ alias: string }, void>({
    method: "DELETE",
    path: "/receivers/{alias}/stream",
    urlParamKeys: ["alias"],
  });

  public updateClientStreamStatus = this.makeUpdateRequest<
    SsfClientQuery,
    SsfStreamStatusRepresentation,
    SsfStreamStatusRepresentation
  >({
    method: "POST",
    path: "/clients/{clientId}/stream/status",
    urlParamKeys: ["clientId"],
  });

  public addSubject = this.makeUpdateRequest<
    SsfClientQuery,
    SsfAdminSubjectRequest,
    SsfAdminSubjectResponse
  >({
    method: "POST",
    path: "/clients/{clientId}/subjects/add",
    urlParamKeys: ["clientId"],
  });

  public removeSubject = this.makeUpdateRequest<
    SsfClientQuery,
    SsfAdminSubjectRequest,
    SsfAdminSubjectResponse
  >({
    method: "POST",
    path: "/clients/{clientId}/subjects/remove",
    urlParamKeys: ["clientId"],
  });

  public ignoreSubject = this.makeUpdateRequest<
    SsfClientQuery,
    SsfAdminSubjectRequest,
    SsfAdminSubjectResponse
  >({
    method: "POST",
    path: "/clients/{clientId}/subjects/ignore",
    urlParamKeys: ["clientId"],
  });

  public checkSubject = this.makeUpdateRequest<
    SsfClientQuery,
    SsfAdminSubjectRequest,
    SsfAdminSubjectResponse | null
  >({
    method: "POST",
    path: "/clients/{clientId}/subjects/check",
    urlParamKeys: ["clientId"],
    catchNotFound: true,
  });

  public emitEvent = this.makeUpdateRequest<
    SsfClientQuery,
    SsfEmitEventRequest,
    SsfEmitEventResponse
  >({
    method: "POST",
    path: "/clients/{clientId}/events/emit",
    urlParamKeys: ["clientId"],
  });

  public findPendingEvent = this.makeRequest<
    SsfPendingEventQuery,
    SsfEventRepresentation | null
  >({
    method: "GET",
    path: "/clients/{clientId}/pending-events/{jti}",
    urlParamKeys: ["clientId", "jti"],
    catchNotFound: true,
  });

  public getClientEventStats = this.makeRequest<
    SsfClientQuery,
    SsfEventStatsRepresentation
  >({
    method: "GET",
    path: "/clients/{clientId}/events/stats",
    urlParamKeys: ["clientId"],
  });

  public deleteClientEvents = this.makeRequest<
    SsfClientQuery & SsfDeleteEventsQuery,
    SsfDeleteEventsResponse
  >({
    method: "DELETE",
    path: "/clients/{clientId}/events",
    urlParamKeys: ["clientId"],
    queryParamKeys: ["status", "olderThan"],
  });

  public deleteClientQueuedEvents = this.makeRequest<
    SsfClientQuery,
    SsfDeleteEventsResponse
  >({
    method: "DELETE",
    path: "/clients/{clientId}/events/queued",
    urlParamKeys: ["clientId"],
  });
}
