import type {
  SsfReceiverMapperState,
  SsfReceiverMapperStatusRepresentation,
  SsfReceiverStreamSyncStatusRepresentation,
} from "@keycloak/keycloak-admin-client/lib/defs/ssfRepresentation";
import { HelpItem, useFetch } from "@keycloak/keycloak-ui-shared";
import {
  Alert,
  FormGroup,
  Label,
  LabelGroup,
  List,
  ListItem,
} from "@patternfly/react-core";
import { useState } from "react";
import { useTranslation } from "react-i18next";
import { useAdminClient } from "../../admin-client";
import useFormatDate, { FORMAT_DATE_AND_TIME } from "../../utils/useFormatDate";

const STATE_COLORS: Record<
  SsfReceiverMapperState,
  "green" | "grey" | "orange" | "red"
> = {
  DELIVERED: "green",
  UNKNOWN: "grey",
  PENDING_SYNC: "orange",
  NOT_DELIVERED: "red",
  NO_STREAM: "grey",
};

/**
 * Shows whether the event of an SSF event mapper is requested by the stream
 * of the receiver and delivered by the transmitter.
 */
export const SsfMapperStateLabel = ({
  state,
}: {
  state?: SsfReceiverMapperState;
}) => {
  const { t } = useTranslation();
  if (!state) {
    return null;
  }
  return (
    <Label
      color={STATE_COLORS[state]}
      data-testid={`ssf-mapper-state-${state}`}
    >
      {t(`ssfMapperState.${state}`)}
    </Label>
  );
};

/**
 * The full event type URIs a mapper handles, if they say more than what is
 * configured on the mapper: a mapper usually refers to its event by alias,
 * e.g. {@code RiscAccountPurged}.
 */
export const ssfEventTypeUris = (
  configuredEventType: string | undefined,
  mapperStatus: SsfReceiverMapperStatusRepresentation | undefined,
) => {
  const uris = Object.keys(mapperStatus?.eventTypes ?? {});
  return uris.length === 1 && uris[0] === configuredEventType ? [] : uris;
};

/**
 * Shows the event type as configured on an SSF event mapper, with the full
 * event type URI behind an info icon when the mapper refers to it by alias.
 */
export const SsfEventTypeWithUri = ({
  eventType,
  uris = [],
}: {
  eventType?: string;
  uris?: string[];
}) => {
  if (!eventType) {
    return null;
  }
  return (
    <>
      {eventType}
      {uris.length > 0 && (
        <span className="pf-v5-u-ml-sm">
          <HelpItem
            helpText={uris.map((uri) => (
              <div key={uri}>{uri}</div>
            ))}
            fieldLabelId="ssfMapperEventType"
          />
        </span>
      )}
    </>
  );
};

/**
 * Loads the sync status of the stream of an SSF receiver. The status is
 * computed by the server from the stream state it stored at the last stream
 * creation, refresh or sync, the transmitter is not called.
 */
export const useSsfStreamSyncStatus = (
  alias: string | undefined,
  enabled: boolean,
  refreshKey?: unknown,
) => {
  const { adminClient } = useAdminClient();
  const [status, setStatus] =
    useState<SsfReceiverStreamSyncStatusRepresentation>();

  useFetch(
    async () =>
      enabled && alias
        ? await adminClient.ssf.getReceiverStreamSyncStatus({ alias })
        : undefined,
    (result) => setStatus(result ?? undefined),
    [alias, enabled, refreshKey],
  );

  return status;
};

const EventTypeList = ({ eventTypes }: { eventTypes: string[] }) => (
  <LabelGroup numLabels={10}>
    {eventTypes.map((eventType) => (
      <Label key={eventType}>{eventType}</Label>
    ))}
  </LabelGroup>
);

/**
 * Summary of how the SSF event mappers of a receiver relate to its stream.
 */
export const SsfStreamSyncSummary = ({
  status,
}: {
  status?: SsfReceiverStreamSyncStatusRepresentation;
}) => {
  const { t } = useTranslation();
  const formatDate = useFormatDate();

  if (status?.linkedIdentityProviderMissing) {
    return (
      <Alert
        isInline
        variant="danger"
        title={t("ssfLinkedIdentityProviderMissing", {
          alias: status.linkedIdentityProviderAlias,
        })}
        data-testid="ssf-linked-idp-missing"
      />
    );
  }

  if (!status?.streamId) {
    return null;
  }

  const notRequested = status.notRequested ?? [];
  const notDelivered = status.notDelivered ?? [];
  const requestedWithoutMapper = status.requestedWithoutMapper ?? [];
  const hasFindings =
    notRequested.length > 0 ||
    notDelivered.length > 0 ||
    requestedWithoutMapper.length > 0;

  const lastRefreshed = status.lastRefreshedAt
    ? formatDate(new Date(status.lastRefreshedAt * 1000), FORMAT_DATE_AND_TIME)
    : undefined;

  return (
    <FormGroup
      label={t("ssfStreamSync")}
      labelIcon={
        <HelpItem
          helpText={t("ssfStreamSyncHelp")}
          fieldLabelId="ssfStreamSync"
        />
      }
      fieldId="kc-ssf-stream-sync"
    >
      <Alert
        isInline
        isPlain={!hasFindings}
        variant={hasFindings ? "warning" : "success"}
        title={
          hasFindings ? t("ssfStreamSyncDiverged") : t("ssfStreamSyncInSync")
        }
        data-testid="ssf-stream-sync-status"
      >
        {hasFindings && (
          <List isPlain>
            {notRequested.length > 0 && (
              <ListItem>
                {t(
                  status.keycloakManaged
                    ? "ssfStreamSyncNotRequested"
                    : "ssfStreamSyncNotRequestedExternal",
                )}
                <EventTypeList eventTypes={notRequested} />
              </ListItem>
            )}
            {requestedWithoutMapper.length > 0 && (
              <ListItem>
                {t(
                  status.keycloakManaged
                    ? "ssfStreamSyncRequestedWithoutMapper"
                    : "ssfStreamSyncRequestedWithoutMapperExternal",
                )}
                <EventTypeList eventTypes={requestedWithoutMapper} />
              </ListItem>
            )}
            {notDelivered.length > 0 && (
              <ListItem>
                {t("ssfStreamSyncNotDelivered")}
                <EventTypeList eventTypes={notDelivered} />
              </ListItem>
            )}
          </List>
        )}
        {lastRefreshed && (
          <p>{t("ssfStreamSyncAsOf", { date: lastRefreshed })}</p>
        )}
      </Alert>
    </FormGroup>
  );
};
