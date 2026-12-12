import type { SsfReceiverEventTypeRepresentation } from "@keycloak/keycloak-admin-client/lib/defs/ssfRepresentation";
import {
  HelpItem,
  KeycloakSelect,
  SelectVariant,
  useFetch,
} from "@keycloak/keycloak-ui-shared";
import {
  FormGroup,
  FormHelperText,
  HelperText,
  HelperTextItem,
  SelectOption,
} from "@patternfly/react-core";
import { useState } from "react";
import { Controller, useFormContext } from "react-hook-form";
import { useTranslation } from "react-i18next";
import { useAdminClient } from "../../admin-client";
import { beerify } from "../../util";

/** Config key of the event type of an SSF event mapper. */
export const SSF_EVENT_TYPE_PROPERTY = "ssf.eventType";

type SsfEventTypeSelectProps = {
  /** Alias of the SSF receiver the mapper belongs to. */
  receiverAlias: string;
};

/**
 * Selects the SSF event type of an SSF event mapper.
 *
 * Event types with an alias are offered and stored by alias, with the full
 * event type URI shown below the selection. Event types without an alias are
 * offered by URI, and a custom URI can be entered by typing it into the filter.
 */
export const SsfEventTypeSelect = ({
  receiverAlias,
}: SsfEventTypeSelectProps) => {
  const { adminClient } = useAdminClient();
  const { t } = useTranslation();
  const { control } = useFormContext();

  const [eventTypes, setEventTypes] = useState<
    SsfReceiverEventTypeRepresentation[]
  >([]);
  const [open, setOpen] = useState(false);
  const [filter, setFilter] = useState("");

  useFetch(
    () => adminClient.ssf.getReceiverEventTypes({ alias: receiverAlias }),
    setEventTypes,
    [receiverAlias],
  );

  // dots in config keys are escaped in form field names
  const fieldName: string = `config.${beerify(SSF_EVENT_TYPE_PROPERTY)}`;

  // the value stored on the mapper: the alias where there is one
  const valueOf = (eventType: SsfReceiverEventTypeRepresentation) =>
    eventType.alias ?? eventType.eventType;

  return (
    <FormGroup
      label={t("ssfMapperEventType")}
      labelIcon={
        <HelpItem
          helpText={t("ssfMapperEventTypeHelp")}
          fieldLabelId="ssfMapperEventType"
        />
      }
      fieldId="kc-ssf-event-type"
      isRequired
    >
      <Controller
        name={fieldName}
        defaultValue=""
        control={control}
        rules={{ required: t("required") }}
        render={({ field, fieldState }) => {
          const value = typeof field.value === "string" ? field.value : "";
          // a mapper can also refer to an event type with an alias by its URI
          const selected = eventTypes.find(
            (eventType) =>
              eventType.alias === value || eventType.eventType === value,
          );

          const lowerFilter = filter.toLowerCase();
          const filtered = eventTypes.filter(
            (eventType) =>
              valueOf(eventType).toLowerCase().includes(lowerFilter) ||
              eventType.eventType.toLowerCase().includes(lowerFilter),
          );
          // allow custom event type URIs by offering the filter text as an option
          const customOption =
            filter &&
            !eventTypes.some(
              (eventType) =>
                eventType.alias?.toLowerCase() === lowerFilter ||
                eventType.eventType.toLowerCase() === lowerFilter,
            )
              ? filter
              : undefined;

          return (
            <>
              <KeycloakSelect
                toggleId="kc-ssf-event-type"
                data-testid="ssf-event-type"
                variant={SelectVariant.typeahead}
                typeAheadAriaLabel={t("ssfMapperEventType")}
                placeholderText={t("ssfMapperEventTypePlaceholder")}
                onToggle={setOpen}
                isOpen={open}
                selections={value}
                onSelect={(option) => {
                  field.onChange(option.toString());
                  setFilter("");
                  setOpen(false);
                }}
                onClear={() => {
                  field.onChange("");
                  setFilter("");
                }}
                onFilter={setFilter}
                validated={fieldState.error ? "error" : "default"}
              >
                {[
                  ...filtered.map((eventType) => (
                    <SelectOption
                      key={eventType.eventType}
                      value={valueOf(eventType)}
                      description={
                        eventType.alias ? eventType.eventType : undefined
                      }
                    >
                      {valueOf(eventType)}
                    </SelectOption>
                  )),
                  ...(customOption
                    ? [
                        <SelectOption
                          key={customOption}
                          value={customOption}
                          description={t("ssfMapperEventTypeCustom")}
                        >
                          {customOption}
                        </SelectOption>,
                      ]
                    : []),
                ]}
              </KeycloakSelect>
              <FormHelperText>
                <HelperText>
                  {fieldState.error && (
                    <HelperTextItem variant="error">
                      {fieldState.error.message}
                    </HelperTextItem>
                  )}
                  {selected?.alias && (
                    <HelperTextItem data-testid="ssf-event-type-uri">
                      {selected.eventType}
                    </HelperTextItem>
                  )}
                  {selected?.supportedByTransmitter === false && (
                    <HelperTextItem variant="warning">
                      {t("ssfMapperEventTypeNotSupported")}
                    </HelperTextItem>
                  )}
                </HelperText>
              </FormHelperText>
            </>
          );
        }}
      />
    </FormGroup>
  );
};
