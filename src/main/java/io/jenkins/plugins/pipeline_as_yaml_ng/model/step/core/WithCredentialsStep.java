package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * {@code withCredentials:} step.
 *
 * Phase 0 supports string binding only. Phase 1 extends to all 6 binding types.
 *
 * <pre>
 * - withCredentials:
 *     bindings:
 *       - string:
 *           variable: MY_TOKEN
 *           credentialsId: my-token-id
 *     steps:
 *       - sh: "curl -H 'Authorization: Bearer $MY_TOKEN' ..."
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WithCredentialsStep extends Step {

    @JsonProperty("bindings")
    private List<Binding> bindings;

    @JsonProperty("steps")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> steps;

    public List<Binding> getBindings() { return bindings; }
    public void setBindings(List<Binding> bindings) { this.bindings = bindings; }

    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override
    public void accept(StepVisitor visitor) {
        visitor.visitWithCredentials(this);
    }

    /**
     * A single credential binding entry.
     *
     * Supported kinds (Phase 0: string only; Phase 1: all):
     * string, usernamePassword, file, sshUserPrivateKey, certificate, usernameColonPassword
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Binding {

        public enum Kind { STRING, USERNAME_PASSWORD, FILE, SSH_USER_PRIVATE_KEY, CERTIFICATE, USERNAME_COLON_PASSWORD }

        private Kind kind;
        private String variable;
        private String credentialsId;
        private String usernameVariable;
        private String passwordVariable;
        private String keyFileVariable;
        private String passphraseVariable;

        public Kind getKind() { return kind; }
        public void setKind(Kind kind) { this.kind = kind; }

        public String getVariable() { return variable; }
        public void setVariable(String variable) { this.variable = variable; }

        public String getCredentialsId() { return credentialsId; }
        public void setCredentialsId(String credentialsId) { this.credentialsId = credentialsId; }

        public String getUsernameVariable() { return usernameVariable; }
        public void setUsernameVariable(String usernameVariable) { this.usernameVariable = usernameVariable; }

        public String getPasswordVariable() { return passwordVariable; }
        public void setPasswordVariable(String passwordVariable) { this.passwordVariable = passwordVariable; }

        public String getKeyFileVariable() { return keyFileVariable; }
        public void setKeyFileVariable(String keyFileVariable) { this.keyFileVariable = keyFileVariable; }

        public String getPassphraseVariable() { return passphraseVariable; }
        public void setPassphraseVariable(String passphraseVariable) { this.passphraseVariable = passphraseVariable; }

        private String keystoreVariable;
        private String aliasVariable;

        public String getKeystoreVariable() { return keystoreVariable; }
        public void setKeystoreVariable(String keystoreVariable) { this.keystoreVariable = keystoreVariable; }

        public String getAliasVariable() { return aliasVariable; }
        public void setAliasVariable(String aliasVariable) { this.aliasVariable = aliasVariable; }
    }
}
