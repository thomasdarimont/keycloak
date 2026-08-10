import {
  HelpItem,
  KeycloakSelect,
  PasswordControl,
  SelectControl,
  SelectVariant,
  TextControl,
  useEnvironment,
  useFetch,
} from "@keycloak/keycloak-ui-shared";
import { ClipboardCopy, FormGroup, SelectOption } from "@patternfly/react-core";
import { useState } from "react";
import { useTranslation } from "react-i18next";
import { Controller, useFormContext, useWatch } from "react-hook-form";
import { useAdminClient } from "../../admin-client";
import { ClientIdSecret } from "../component/ClientIdSecret";
import { useRealm } from "../../context/realm-context/RealmContext";
import { addTrailingSlash } from "../../util";

const toEventList = (value?: string) =>
  (value ?? "")
    .split(",")
    .map((entry) => entry.trim())
    .filter((entry) => entry.length > 0);

/**
 * Multi-select over the SSF event type aliases known to the server's event registry.
 * Custom event type URIs can still be added by typing them into the filter.
 * The selection is stored as a comma-separated string in {@code config.supportedEventTypes}.
 */
const SsfEventsRequestedSelect = () => {
  const { adminClient } = useAdminClient();
  const { t } = useTranslation();
  const { control } = useFormContext();

  const [availableEvents, setAvailableEvents] = useState<string[]>([]);
  const [eventsOpen, setEventsOpen] = useState(false);
  const [eventsFilter, setEventsFilter] = useState("");

  useFetch(
    () => adminClient.ssf.getReceiverAvailableEvents(),
    setAvailableEvents,
    [],
  );

  return (
    <FormGroup
      label={t("ssfEventsRequested")}
      labelIcon={
        <HelpItem
          helpText={t("ssfReceiverSupportedEventsHelp")}
          fieldLabelId="ssfEventsRequested"
        />
      }
      fieldId="kc-ssf-events-requested"
    >
      <Controller
        name="config.supportedEventTypes"
        defaultValue=""
        control={control}
        render={({ field }) => {
          const selected = toEventList(field.value);
          const filtered = availableEvents.filter((event) =>
            event.toLowerCase().includes(eventsFilter.toLowerCase()),
          );
          // allow custom event type URIs by offering the filter text as an option
          const options =
            eventsFilter &&
            !filtered.some(
              (event) => event.toLowerCase() === eventsFilter.toLowerCase(),
            )
              ? [...filtered, eventsFilter]
              : filtered;
          return (
            <KeycloakSelect
              toggleId="kc-ssf-events-requested"
              data-testid="ssf-events-requested"
              variant={SelectVariant.typeaheadMulti}
              chipGroupProps={{
                numChips: 5,
                expandedText: t("hide"),
                collapsedText: t("showRemaining"),
              }}
              typeAheadAriaLabel={t("ssfEventsRequested")}
              onToggle={setEventsOpen}
              isOpen={eventsOpen}
              selections={selected}
              onSelect={(value) => {
                const option = value.toString();
                if (!option) return;
                const next = selected.includes(option)
                  ? selected.filter((event) => event !== option)
                  : [...selected, option];
                field.onChange(next.join(","));
                setEventsFilter("");
              }}
              onClear={() => {
                field.onChange("");
                setEventsFilter("");
              }}
              onFilter={setEventsFilter}
            >
              {options.map((event) => (
                <SelectOption key={event} value={event}>
                  {event}
                </SelectOption>
              ))}
            </KeycloakSelect>
          );
        }}
      />
    </FormGroup>
  );
};

const SsfPushEndpointUrl = () => {
  const { environment } = useEnvironment();
  const { t } = useTranslation();
  const { realm } = useRealm();
  const alias = useWatch({ name: "alias" });

  const pushEndpointUrl = `${addTrailingSlash(
    environment.serverBaseUrl,
  )}realms/${realm}/broker/${alias}/endpoint/push`;

  return (
    <FormGroup
      label={t("ssfPushEndpointUrl")}
      labelIcon={
        <HelpItem
          helpText={t("ssfPushEndpointUrlHelp")}
          fieldLabelId="ssfPushEndpointUrl"
        />
      }
      fieldId="kc-ssf-push-endpoint-url"
    >
      <ClipboardCopy isReadOnly>{pushEndpointUrl}</ClipboardCopy>
    </FormGroup>
  );
};

export const SsfReceiverSettings = () => {
  const { t } = useTranslation();

  const transmitterAuthMethod = useWatch({
    name: "config.transmitterAuthMethod",
    defaultValue: "STATIC_TOKEN",
  });

  const deliveryMethod = useWatch({
    name: "config.deliveryMethod",
  });

  return (
    <>
      <TextControl
        name="alias"
        label={t("alias")}
        labelIcon={t("aliasHelp")}
        rules={{
          required: t("required"),
        }}
      />

      <TextControl
        name="config.description"
        label={t("description")}
        labelIcon={t("descriptionHelp")}
        rules={{}}
      />

      <TextControl
        name="config.issuer"
        label={t("issuer")}
        labelIcon={t("ssfTransmitterIssuerHelp")}
        rules={{
          required: t("required"),
        }}
      />

      <TextControl
        name="config.ssfConfigurationUrl"
        label={t("ssfConfigurationUrl")}
        labelIcon={t("ssfConfigurationUrlHelp")}
        rules={{}}
      />

      <SelectControl
        name="config.transmitterAuthMethod"
        label={t("ssfTransmitterAuthMethod")}
        labelIcon={t("ssfTransmitterAuthMethodHelp")}
        options={[
          {
            key: "STATIC_TOKEN",
            value: t("ssfTransmitterAuthMethod.staticToken"),
          },
          {
            key: "CLIENT_CREDENTIALS",
            value: t("ssfTransmitterAuthMethod.clientCredentials"),
          },
        ]}
        controller={{ defaultValue: "STATIC_TOKEN" }}
      />

      {(!transmitterAuthMethod || transmitterAuthMethod === "STATIC_TOKEN") && (
        <PasswordControl
          name="config.transmitterToken"
          label={t("ssfTransmitterToken")}
          labelIcon={t("ssfTransmitterTokenHelp")}
          rules={{
            required: t("required"),
          }}
        />
      )}

      {transmitterAuthMethod === "CLIENT_CREDENTIALS" && (
        <>
          <TextControl
            name="config.tokenUrl"
            label={t("tokenUrl")}
            labelIcon={t("ssfTokenUrlHelp")}
            rules={{
              required: t("required"),
            }}
          />

          <SelectControl
            name="config.clientAuthMethod"
            label={t("clientAuthentication")}
            options={[
              {
                key: "client_secret_post",
                value: t("clientAuthentications.client_secret_post"),
              },
              {
                key: "client_secret_basic",
                value: t("clientAuthentications.client_secret_basic"),
              },
            ]}
            controller={{ defaultValue: "client_secret_post" }}
          />

          <ClientIdSecret />

          <TextControl
            name="config.scope"
            label={t("ssfScope")}
            labelIcon={t("ssfScopeHelp")}
            rules={{}}
          />
        </>
      )}

      <TextControl
        name="config.streamAudience"
        label={t("ssfStreamAudience")}
        labelIcon={t("ssfStreamAudienceHelp")}
      />

      <SsfEventsRequestedSelect />

      <SelectControl
        name="config.deliveryMethod"
        label={t("ssfDeliveryMethod")}
        labelIcon={t("ssfDeliveryMethodHelp")}
        options={[
          {
            key: "PUSH",
            value: t("ssfDeliveryMethod.push"),
          },
        ]}
        controller={{ defaultValue: "PUSH" }}
      />

      {(!deliveryMethod || deliveryMethod === "PUSH") && (
        <>
          <SsfPushEndpointUrl />
          <PasswordControl
            name="config.pushAuthorizationHeader"
            label={t("ssfPushAuthorizationHeader")}
            labelIcon={t("ssfPushAuthorizationHeaderHelp")}
          />
        </>
      )}
    </>
  );
};
