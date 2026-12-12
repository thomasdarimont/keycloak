package org.keycloak.ssf.receiver.event.mapper;

import java.util.ArrayList;
import java.util.List;

import org.keycloak.models.IdentityProviderMapperModel;
import org.keycloak.provider.ProviderConfigProperty;

/**
 * Activates a workflow for the user when the receiver gets an SSF event of the selected type,
 * which opens up everything workflows can do in response to an SSF event.
 */
public class SsfWorkflowTriggerMapper extends SsfCustomEventMapper {

    public static final String PROVIDER_ID = "ssf-workflow-trigger-mapper";

    /**
     * The id or name of the workflow to activate.
     */
    public static final String WORKFLOW = "ssf.workflow";

    protected static final List<ProviderConfigProperty> CONFIG_PROPERTIES = new ArrayList<>();

    static {
        CONFIG_PROPERTIES.add(eventTypeProperty());

        ProviderConfigProperty workflow = new ProviderConfigProperty();
        workflow.setName(WORKFLOW);
        workflow.setLabel("Workflow");
        workflow.setHelpText("The id or name of the workflow to activate for the user the event refers to. The workflow must be enabled and apply to users.");
        workflow.setType(ProviderConfigProperty.STRING_TYPE);
        workflow.setRequired(true);
        CONFIG_PROPERTIES.add(workflow);

        CONFIG_PROPERTIES.addAll(conditionProperties());
        CONFIG_PROPERTIES.add(priorityProperty());
        CONFIG_PROPERTIES.add(recordEventProperty());
    }

    @Override
    public String getId() {
        return PROVIDER_ID;
    }

    @Override
    public String getDisplayType() {
        return "Workflow Trigger";
    }

    @Override
    public String getHelpText() {
        return "Activates a workflow for the user when an SSF event of the given type is received.";
    }

    @Override
    public List<ProviderConfigProperty> getConfigProperties() {
        return CONFIG_PROPERTIES;
    }

    @Override
    public List<SsfEventAction> getActions(IdentityProviderMapperModel mapper, SsfEventActionContext context) {
        return List.of(SsfEventActions.get(TriggerWorkflowSsfEventAction.ID));
    }
}
