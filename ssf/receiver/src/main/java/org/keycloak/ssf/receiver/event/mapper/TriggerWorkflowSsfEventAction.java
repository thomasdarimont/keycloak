package org.keycloak.ssf.receiver.event.mapper;

import org.keycloak.models.UserModel;
import org.keycloak.models.workflow.ResourceType;
import org.keycloak.models.workflow.Workflow;
import org.keycloak.models.workflow.WorkflowProvider;

import org.jboss.logging.Logger;

/**
 * Activates a workflow for the user identified by the subject of the event. The workflow is
 * referenced via the {@link SsfCustomEventMapper#ACTION_PARAM action parameter} of the mapper, either
 * by its id or by its name.
 *
 * <p>The workflow is activated ad-hoc for the user, its own activation conditions still apply.
 * The SSF event itself is not available to the steps of the workflow.
 */
public class TriggerWorkflowSsfEventAction implements SsfEventAction {

    protected static final Logger LOG = Logger.getLogger(TriggerWorkflowSsfEventAction.class);

    public static final String ID = "trigger-workflow";

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public void execute(SsfEventActionContext context) {

        String receiverAlias = context.getMapper().getIdentityProviderAlias();
        String mapperName = context.getMapper().getName();

        // the workflow trigger mapper names the workflow in its own option, the custom event mapper in the action parameter
        String workflowRef = context.getMapper().getConfig().get(SsfWorkflowTriggerMapper.WORKFLOW);
        if (workflowRef == null || workflowRef.isBlank()) {
            workflowRef = context.getActionParam();
        }
        if (workflowRef == null) {
            LOG.warnf("SSF event mapper triggers a workflow but names none, skipping. receiver=%s mapper=%s",
                    receiverAlias, mapperName);
            return;
        }

        WorkflowProvider workflowProvider = context.getSession().getProvider(WorkflowProvider.class);
        if (workflowProvider == null) {
            LOG.warnf("Workflows are not available, cannot trigger workflow for SSF event. receiver=%s mapper=%s workflow=%s",
                    receiverAlias, mapperName, workflowRef);
            return;
        }

        Workflow workflow = resolveWorkflow(workflowProvider, workflowRef);
        if (workflow == null) {
            LOG.warnf("SSF event mapper refers to an unknown workflow, skipping. receiver=%s mapper=%s workflow=%s",
                    receiverAlias, mapperName, workflowRef);
            return;
        }

        if (!workflow.isEnabled()) {
            LOG.debugf("Workflow is disabled, not triggered for SSF event. receiver=%s mapper=%s workflow=%s",
                    receiverAlias, mapperName, workflowRef);
            return;
        }

        if (workflow.getSupportedType() != ResourceType.USERS) {
            LOG.warnf("SSF event mapper refers to a workflow that does not operate on users, skipping. receiver=%s mapper=%s workflow=%s",
                    receiverAlias, mapperName, workflowRef);
            return;
        }

        UserModel user = context.resolveUser();
        if (user == null) {
            LOG.debugf("Could not resolve user for SSF event, no workflow triggered. realm=%s eventType=%s",
                    context.getRealm().getName(), context.getEvent().getEventType());
            return;
        }

        workflowProvider.activate(workflow, ResourceType.USERS, user.getId());
        LOG.debugf("Triggered workflow for user. realm=%s userId=%s workflow=%s eventType=%s",
                context.getRealm().getName(), user.getId(), workflow.getName(), context.getEvent().getEventType());
    }

    /**
     * Resolves the workflow by id, falling back to its name.
     */
    protected Workflow resolveWorkflow(WorkflowProvider workflowProvider, String workflowRef) {
        Workflow workflow = workflowProvider.getWorkflow(workflowRef);
        if (workflow != null) {
            return workflow;
        }
        return workflowProvider.getWorkflows()
                .filter(candidate -> workflowRef.equals(candidate.getName()))
                .findFirst()
                .orElse(null);
    }
}
