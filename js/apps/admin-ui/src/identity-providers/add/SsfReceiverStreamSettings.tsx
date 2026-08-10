import { HelpItem, TextControl } from "@keycloak/keycloak-ui-shared";
import { FormGroup, Label, LabelGroup } from "@patternfly/react-core";
import { useWatch } from "react-hook-form";
import { useTranslation } from "react-i18next";

/**
 * Read-only display of a server-owned, comma-separated event type list
 * (config keys with dots are flat map keys, not react-hook-form paths,
 * hence the whole config object is watched).
 */
const SsfStreamEventList = ({
  configKey,
  label,
  helpText,
}: {
  configKey: string;
  label: string;
  helpText: string;
}) => {
  const config: Record<string, string> | undefined = useWatch({
    name: "config",
  });
  const eventTypes = (config?.[configKey] ?? "")
    .split(",")
    .filter((eventType) => eventType.length > 0);

  if (eventTypes.length === 0) {
    return null;
  }

  return (
    <FormGroup
      label={label}
      labelIcon={<HelpItem helpText={helpText} fieldLabelId={label} />}
      fieldId={`kc-${configKey}`}
    >
      <LabelGroup numLabels={10}>
        {eventTypes.map((eventType) => (
          <Label key={eventType} color="blue">
            {eventType}
          </Label>
        ))}
      </LabelGroup>
    </FormGroup>
  );
};

/**
 * Read-only display of the stream status reported by the transmitter's
 * status endpoint, computed on stream refresh.
 */
const SsfStreamStatus = () => {
  const { t } = useTranslation();
  const config: Record<string, string> | undefined = useWatch({
    name: "config",
  });
  const streamStatus = config?.["ssf.stream.status"];

  if (!streamStatus) {
    return null;
  }

  return (
    <FormGroup
      label={t("ssfStreamStatus")}
      labelIcon={
        <HelpItem
          helpText={t("ssfStreamStatusHelp")}
          fieldLabelId="ssfStreamStatus"
        />
      }
      fieldId="kc-ssf-stream-status"
    >
      <Label color={streamStatus === "enabled" ? "green" : "orange"}>
        {streamStatus}
      </Label>
    </FormGroup>
  );
};

export const SsfReceiverStreamSettings = () => {
  const { t } = useTranslation();

  return (
    <>
      <TextControl
        name="config.streamId"
        label={t("ssfStreamId")}
        labelIcon={t("ssfReceiverStreamIdHelp")}
      />

      <SsfStreamStatus />

      <SsfStreamEventList
        configKey="ssf.stream.eventsDelivered"
        label={t("ssfEventsDelivered")}
        helpText={t("ssfEventsDeliveredHelp")}
      />

      <SsfStreamEventList
        configKey="ssf.stream.eventsSupported"
        label={t("ssfSupportedEvents")}
        helpText={t("ssfReceiverEventsSupportedHelp")}
      />
    </>
  );
};
