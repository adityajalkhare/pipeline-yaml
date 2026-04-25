package io.jenkins.plugins.pipeline_as_yaml_ng.model.step;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.build.BuildStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.build.CopyArtifactsStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.build.WaitForBuildStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control.EachStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control.IfStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control.ItemsExpression;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control.SwitchStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control.TryCatchStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control.WaitUntilStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control.WhileStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core.*;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file.*;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.generic.GenericStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.metadata.BuildDescriptionStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.metadata.BuildNameStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.notification.EmailextStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.notification.GoogleChatNotificationStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.notification.MailStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.notification.Office365ConnectorSendStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.notification.SlackSendStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.report.PublishChecksStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.report.PublishHTMLStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.report.RecordCoverageStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.report.RecordIssuesStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.scm.GitStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.scm.LibraryStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.scm.ReadTrustedStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.util.FingerprintStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.util.LockStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.util.MilestoneStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.util.UnarchiveStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.wrapper.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deserializes a step entry from a YAML list.
 *
 * Each step is a map with a single key identifying the step type. The value
 * is either a scalar (shorthand) or a map of parameters.
 */
public class StepDeserializer extends StdDeserializer<Step> {

    public StepDeserializer() {
        super(Step.class);
    }

    @Override
    public Step deserialize(JsonParser p, DeserializationContext ctx) throws IOException {
        JsonNode node = p.getCodec().readTree(p);

        if (!node.isObject() || node.size() == 0) {
            throw new IOException("A step must be a YAML map with exactly one key identifying the step type. Got: " + node);
        }

        String stepKey = node.fieldNames().next();
        JsonNode value = node.get(stepKey);

        return switch (stepKey) {
            // --- Phase 0 core ---
            case "sh" -> deserializeSh(p, value);
            case "bat" -> deserializeBat(p, value);
            case "echo" -> deserializeEcho(value);
            case "checkout" -> deserializeCheckout(p, value);
            case "archiveArtifacts" -> p.getCodec().treeToValue(value, ArchiveArtifactsStep.class);
            case "junit" -> p.getCodec().treeToValue(value, JunitStep.class);
            case "stash" -> p.getCodec().treeToValue(value, StashStep.class);
            case "unstash" -> deserializeUnstash(p, value);
            case "withCredentials" -> deserializeWithCredentials(p, ctx, value);
            case "script" -> deserializeScript(value);
            // --- Phase 1 core additions ---
            case "powershell", "pwsh" -> deserializePwsh(p, value);
            case "node" -> deserializeNodeStep(p, ctx, value);
            case "dir" -> deserializeDirStep(p, ctx, value);
            case "ws" -> deserializeWsStep(p, ctx, value);
            case "retry" -> deserializeRetryStep(p, ctx, value);
            case "timeout" -> deserializeTimeoutStep(p, ctx, value);
            case "sleep" -> deserializeSleepStep(p, value);
            case "withEnv" -> deserializeWithEnvStep(p, ctx, value);
            case "error" -> deserializeErrorStep(value);
            case "catchError" -> deserializeCatchErrorStep(p, ctx, value);
            case "deleteDir" -> new DeleteDirStep();
            case "cleanWs" -> p.getCodec().treeToValue(value.isNull() ? p.getCodec().createObjectNode() : value, CleanWsStep.class);
            case "unstable" -> deserializeUnstableStep(p, value);
            case "isUnix" -> deserializeIsUnixStep(value);
            // --- SCM ---
            case "git" -> {
                // Support both shorthand string form: "git: URL" and object form: "git: { url: ... }"
                if (value.isTextual()) {
                    GitStep gs = new GitStep();
                    gs.setUrl(value.asText());
                    yield gs;
                }
                yield p.getCodec().treeToValue(value, GitStep.class);
            }
            case "readTrusted" -> p.getCodec().treeToValue(value, ReadTrustedStep.class);
            case "library" -> p.getCodec().treeToValue(value, LibraryStep.class);
            // --- File I/O ---
            case "readFile" -> deserializeReadFileStep(p, value);
            case "writeFile" -> p.getCodec().treeToValue(value, WriteFileStep.class);
            case "fileExists" -> deserializeFileExistsStep(p, value);
            case "readJSON" -> p.getCodec().treeToValue(value, ReadJSONStep.class);
            case "writeJSON" -> p.getCodec().treeToValue(value, WriteJSONStep.class);
            case "readYaml" -> p.getCodec().treeToValue(value, ReadYamlStep.class);
            case "writeYaml" -> p.getCodec().treeToValue(value, WriteYamlStep.class);
            case "readProperties" -> p.getCodec().treeToValue(value, ReadPropertiesStep.class);
            case "pwd" -> p.getCodec().treeToValue(value.isNull() ? p.getCodec().createObjectNode() : value, PwdStep.class);
            case "touch" -> deserializeTouchStep(p, value);
            case "findFiles" -> p.getCodec().treeToValue(value.isNull() ? p.getCodec().createObjectNode() : value, FindFilesStep.class);
            case "sha1" -> deserializeShaStep(p, value, "sha1");
            case "sha256" -> deserializeShaStep(p, value, "sha256");
            case "md5" -> deserializeShaStep(p, value, "md5");
            case "zip" -> p.getCodec().treeToValue(value, ZipStep.class);
            case "unzip" -> p.getCodec().treeToValue(value, UnzipStep.class);
            case "tar" -> p.getCodec().treeToValue(value, TarStep.class);
            case "untar" -> p.getCodec().treeToValue(value, UntarStep.class);
            case "readCSV" -> p.getCodec().treeToValue(value, ReadCsvStep.class);
            case "writeCSV" -> p.getCodec().treeToValue(value, WriteCsvStep.class);
            case "readMavenPom" -> p.getCodec().treeToValue(value.isNull() ? p.getCodec().createObjectNode() : value, ReadMavenPomStep.class);
            case "writeMavenPom" -> p.getCodec().treeToValue(value, WriteMavenPomStep.class);
            case "readTOML", "readToml" -> p.getCodec().treeToValue(value, ReadTomlStep.class);
            // --- Notifications ---
            case "mail" -> p.getCodec().treeToValue(value, MailStep.class);
            case "emailext" -> p.getCodec().treeToValue(value, EmailextStep.class);
            case "slackSend" -> p.getCodec().treeToValue(value, SlackSendStep.class);
            case "googlechatnotification", "googleChatNotification" -> p.getCodec().treeToValue(value, GoogleChatNotificationStep.class);
            case "office365ConnectorSend" -> p.getCodec().treeToValue(value, Office365ConnectorSendStep.class);
            // --- Reporting ---
            case "publishHTML" -> p.getCodec().treeToValue(value, PublishHTMLStep.class);
            case "recordIssues" -> p.getCodec().treeToValue(value, RecordIssuesStep.class);
            case "recordCoverage" -> p.getCodec().treeToValue(value, RecordCoverageStep.class);
            case "publishChecks" -> p.getCodec().treeToValue(value, PublishChecksStep.class);
            // --- Build ---
            case "build" -> p.getCodec().treeToValue(value, BuildStep.class);
            case "copyArtifacts" -> p.getCodec().treeToValue(value, CopyArtifactsStep.class);
            case "waitForBuild" -> p.getCodec().treeToValue(value, WaitForBuildStep.class);
            // --- Utilities ---
            case "lock" -> deserializeLockStep(p, ctx, value);
            case "milestone" -> deserializeMilestoneStep(p, value);
            case "fingerprint" -> deserializeFingerprintStep(p, value);
            case "unarchive" -> p.getCodec().treeToValue(value, UnarchiveStep.class);
            // --- Metadata ---
            case "buildName" -> deserializeBuildNameStep(p, value);
            case "buildDescription" -> deserializeBuildDescriptionStep(p, value);
            // --- Wrapper steps ---
            case "warnError" -> deserializeWarnErrorStep(p, ctx, value);
            case "sshagent", "sshAgent" -> deserializeSshAgentStep(p, ctx, value);
            case "configFileProvider" -> deserializeConfigFileProviderStep(p, ctx, value);
            case "ansiColor" -> deserializeAnsiColorStep(p, ctx, value);
            case "timestamps" -> deserializeTimestampsStep(p, ctx, value);
            case "withMaven" -> deserializeWithMavenStep(p, ctx, value);
            case "withSonarQubeEnv" -> deserializeWithSonarQubeEnvStep(p, ctx, value);
            case "waitForQualityGate" -> p.getCodec().treeToValue(value.isNull() ? p.getCodec().createObjectNode() : value, WaitForQualityGateStep.class);
            case "withDockerContainer" -> deserializeWithDockerContainerStep(p, ctx, value);
            case "withDockerRegistry" -> deserializeWithDockerRegistryStep(p, ctx, value);
            case "withChecks" -> deserializeWithChecksStep(p, ctx, value);
            case "container" -> deserializeContainerStep(p, ctx, value);
            case "podTemplate" -> deserializePodTemplateStep(p, ctx, value);
            case "wrap" -> deserializeWrapStep(p, ctx, value);
            // --- Control flow ---
            case "if" -> deserializeIfStep(p, ctx, value);
            case "each" -> deserializeEachStep(p, ctx, value);
            case "tryCatch", "try" -> deserializeTryCatchStep(p, ctx, value);
            case "waitUntil" -> deserializeWaitUntilStep(p, ctx, value);
            case "while" -> deserializeWhileStep(p, ctx, value);
            case "switch" -> deserializeSwitchStep(p, ctx, value);
            // --- Generic fallback ---
            default -> deserializeGeneric(stepKey, value);
        };
    }

    private ShStep deserializeSh(JsonParser p, JsonNode value) throws IOException {
        ShStep step = new ShStep();
        if (value.isTextual()) {
            step.setScript(value.asText());
        } else {
            step = p.getCodec().treeToValue(value, ShStep.class);
        }
        return step;
    }

    private BatStep deserializeBat(JsonParser p, JsonNode value) throws IOException {
        BatStep step = new BatStep();
        if (value.isTextual()) {
            step.setScript(value.asText());
        } else {
            step = p.getCodec().treeToValue(value, BatStep.class);
        }
        return step;
    }

    private EchoStep deserializeEcho(JsonNode value) {
        EchoStep step = new EchoStep();
        if (value.isTextual()) {
            step.setMessage(value.asText());
        } else if (value.isObject() && value.has("message")) {
            step.setMessage(value.get("message").asText());
        }
        return step;
    }

    private CheckoutStep deserializeCheckout(JsonParser p, JsonNode value) throws IOException {
        CheckoutStep step = new CheckoutStep();
        if (value.isTextual()) {
            step.setScm(value.asText());
        } else if (value.isObject() && value.has("$class")) {
            step.setClassConfig(jsonNodeToMap(value));
        } else {
            step = p.getCodec().treeToValue(value, CheckoutStep.class);
        }
        return step;
    }

    private UnstashStep deserializeUnstash(JsonParser p, JsonNode value) throws IOException {
        UnstashStep step = new UnstashStep();
        if (value.isTextual()) {
            step.setName(value.asText());
        } else {
            step = p.getCodec().treeToValue(value, UnstashStep.class);
        }
        return step;
    }

    private WithCredentialsStep deserializeWithCredentials(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        if (!value.isObject()) {
            throw new IOException("withCredentials: requires an object with 'bindings' and 'steps'. Got: " + value);
        }
        WithCredentialsStep step = new WithCredentialsStep();
        if (value.has("bindings")) {
            List<WithCredentialsStep.Binding> bindingList = new ArrayList<>();
            for (JsonNode bindingNode : value.get("bindings")) {
                WithCredentialsStep.Binding binding = new WithCredentialsStep.Binding();
                String bindType = bindingNode.fieldNames().hasNext() ? bindingNode.fieldNames().next() : null;
                if (bindType != null) {
                    JsonNode b = bindingNode.get(bindType);
                    switch (bindType) {
                        case "string":
                            binding.setKind(WithCredentialsStep.Binding.Kind.STRING);
                            if (b.has("variable")) binding.setVariable(b.get("variable").asText());
                            if (b.has("credentialsId")) binding.setCredentialsId(b.get("credentialsId").asText());
                            break;
                        case "usernamePassword":
                            binding.setKind(WithCredentialsStep.Binding.Kind.USERNAME_PASSWORD);
                            if (b.has("usernameVariable")) binding.setUsernameVariable(b.get("usernameVariable").asText());
                            if (b.has("passwordVariable")) binding.setVariable(b.get("passwordVariable").asText());
                            if (b.has("credentialsId")) binding.setCredentialsId(b.get("credentialsId").asText());
                            break;
                        case "file":
                            binding.setKind(WithCredentialsStep.Binding.Kind.FILE);
                            if (b.has("variable")) binding.setVariable(b.get("variable").asText());
                            if (b.has("credentialsId")) binding.setCredentialsId(b.get("credentialsId").asText());
                            break;
                        case "sshUserPrivateKey":
                            binding.setKind(WithCredentialsStep.Binding.Kind.SSH_USER_PRIVATE_KEY);
                            if (b.has("keyFileVariable")) binding.setVariable(b.get("keyFileVariable").asText());
                            if (b.has("credentialsId")) binding.setCredentialsId(b.get("credentialsId").asText());
                            if (b.has("usernameVariable")) binding.setUsernameVariable(b.get("usernameVariable").asText());
                            if (b.has("passphraseVariable")) binding.setPassphraseVariable(b.get("passphraseVariable").asText());
                            break;
                        case "certificate":
                            binding.setKind(WithCredentialsStep.Binding.Kind.CERTIFICATE);
                            if (b.has("credentialsId")) binding.setCredentialsId(b.get("credentialsId").asText());
                            if (b.has("keystoreVariable")) binding.setKeystoreVariable(b.get("keystoreVariable").asText());
                            if (b.has("aliasVariable")) binding.setAliasVariable(b.get("aliasVariable").asText());
                            if (b.has("passwordVariable")) binding.setPasswordVariable(b.get("passwordVariable").asText());
                            break;
                        case "usernameColonPassword":
                            binding.setKind(WithCredentialsStep.Binding.Kind.USERNAME_COLON_PASSWORD);
                            if (b.has("credentialsId")) binding.setCredentialsId(b.get("credentialsId").asText());
                            if (b.has("variable")) binding.setVariable(b.get("variable").asText());
                            break;
                        default:
                            binding.setKind(WithCredentialsStep.Binding.Kind.STRING);
                            if (b.has("variable")) binding.setVariable(b.get("variable").asText());
                            if (b.has("credentialsId")) binding.setCredentialsId(b.get("credentialsId").asText());
                    }
                }
                bindingList.add(binding);
            }
            step.setBindings(bindingList);
        }
        if (value.has("steps")) {
            step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    // -----------------------------------------------------------------------
    // Shared helper: deserialize a JSON array node into List<Step>
    // -----------------------------------------------------------------------

    private List<Step> deserializeStepList(JsonParser p, DeserializationContext ctx, JsonNode arrayNode) throws IOException {
        List<Step> list = new ArrayList<>();
        if (arrayNode == null || !arrayNode.isArray()) return list;
        for (JsonNode stepNode : arrayNode) {
            JsonParser sp = stepNode.traverse(p.getCodec());
            sp.nextToken();
            list.add(deserialize(sp, ctx));
        }
        return list;
    }

    // -----------------------------------------------------------------------
    // Phase 1 deserializers
    // -----------------------------------------------------------------------

    private PwshStep deserializePwsh(JsonParser p, JsonNode value) throws IOException {
        PwshStep step = new PwshStep();
        if (value.isTextual()) {
            step.setScript(value.asText());
        } else {
            step = p.getCodec().treeToValue(value, PwshStep.class);
        }
        return step;
    }

    /** Generic wrapper step with a single string field (e.g. label) and nested steps. */
    private <T> T deserializeWrapperStep(JsonParser p, DeserializationContext ctx, JsonNode value, T step, String scalarField) throws IOException {
        // No-op; callers handle their own specialization. Used as target for node:.
        // Delegate to specific helpers instead.
        return step;
    }

    private NodeStep deserializeNodeStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        NodeStep step = new NodeStep();
        if (value.isTextual()) {
            step.setLabel(value.asText());
        } else if (value.isObject()) {
            if (value.has("label")) step.setLabel(value.get("label").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private DirStep deserializeDirStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        DirStep step = new DirStep();
        if (value.isTextual()) {
            step.setPath(value.asText());
        } else if (value.isObject()) {
            if (value.has("path")) step.setPath(value.get("path").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private WsStep deserializeWsStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        WsStep step = new WsStep();
        if (value.isTextual()) {
            step.setDir(value.asText());
        } else if (value.isObject()) {
            if (value.has("dir")) step.setDir(value.get("dir").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private RetryStep deserializeRetryStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        RetryStep step = new RetryStep();
        if (value.isInt()) {
            step.setCount(value.asInt());
        } else if (value.isObject()) {
            if (value.has("count")) step.setCount(value.get("count").asInt());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private TimeoutStep deserializeTimeoutStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        TimeoutStep step = new TimeoutStep();
        if (value.isObject()) {
            if (value.has("time")) step.setTime(value.get("time").asInt());
            if (value.has("unit")) step.setUnit(value.get("unit").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private SleepStep deserializeSleepStep(JsonParser p, JsonNode value) throws IOException {
        SleepStep step = new SleepStep();
        if (value.isInt() || value.isNumber()) {
            step.setTime(value.asInt());
        } else if (value.isObject()) {
            step = p.getCodec().treeToValue(value, SleepStep.class);
        }
        return step;
    }

    private WithEnvStep deserializeWithEnvStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        WithEnvStep step = new WithEnvStep();
        if (value.isObject()) {
            if (value.has("vars")) {
                List<String> vars = new ArrayList<>();
                for (JsonNode v : value.get("vars")) vars.add(v.asText());
                step.setVars(vars);
            }
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private ErrorStep deserializeErrorStep(JsonNode value) {
        ErrorStep step = new ErrorStep();
        if (value.isTextual()) {
            step.setMessage(value.asText());
        } else if (value.isObject() && value.has("message")) {
            step.setMessage(value.get("message").asText());
        }
        return step;
    }

    private CatchErrorStep deserializeCatchErrorStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        CatchErrorStep step = new CatchErrorStep();
        if (value.isObject()) {
            if (value.has("buildResult")) step.setBuildResult(value.get("buildResult").asText());
            if (value.has("stageResult")) step.setStageResult(value.get("stageResult").asText());
            if (value.has("message")) step.setMessage(value.get("message").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private ReadFileStep deserializeReadFileStep(JsonParser p, JsonNode value) throws IOException {
        ReadFileStep step = new ReadFileStep();
        if (value.isTextual()) {
            step.setFile(value.asText());
        } else {
            step = p.getCodec().treeToValue(value, ReadFileStep.class);
        }
        return step;
    }

    private FileExistsStep deserializeFileExistsStep(JsonParser p, JsonNode value) throws IOException {
        FileExistsStep step = new FileExistsStep();
        if (value.isTextual()) {
            step.setFile(value.asText());
        } else {
            step = p.getCodec().treeToValue(value, FileExistsStep.class);
        }
        return step;
    }

    private LockStep deserializeLockStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        LockStep step = new LockStep();
        if (value.isTextual()) {
            step.setResource(value.asText());
        } else if (value.isObject()) {
            if (value.has("resource")) step.setResource(value.get("resource").asText());
            if (value.has("label")) step.setLabel(value.get("label").asText());
            if (value.has("quantity")) step.setQuantity(value.get("quantity").asInt());
            if (value.has("variable")) step.setVariable(value.get("variable").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private MilestoneStep deserializeMilestoneStep(JsonParser p, JsonNode value) throws IOException {
        MilestoneStep step = new MilestoneStep();
        if (value.isInt()) {
            step.setOrdinal(value.asInt());
        } else {
            step = p.getCodec().treeToValue(value, MilestoneStep.class);
        }
        return step;
    }

    private FingerprintStep deserializeFingerprintStep(JsonParser p, JsonNode value) throws IOException {
        FingerprintStep step = new FingerprintStep();
        if (value.isTextual()) {
            step.setFilesToFingerprint(value.asText());
        } else {
            step = p.getCodec().treeToValue(value, FingerprintStep.class);
        }
        return step;
    }

    private IfStep deserializeIfStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        IfStep step = new IfStep();
        if (value.isObject()) {
            if (value.has("condition")) step.setCondition(value.get("condition").asText());
            // Accept both "then" and "steps" as the body
            if (value.has("then")) step.setThen(deserializeStepList(p, ctx, value.get("then")));
            else if (value.has("steps")) step.setThen(deserializeStepList(p, ctx, value.get("steps")));
            // elseIf chains
            if (value.has("elseIf")) {
                List<IfStep.ElseIfClause> clauses = new java.util.ArrayList<>();
                for (JsonNode clauseNode : value.get("elseIf")) {
                    IfStep.ElseIfClause clause = new IfStep.ElseIfClause();
                    if (clauseNode.has("condition")) clause.setCondition(clauseNode.get("condition").asText());
                    if (clauseNode.has("then")) clause.setThen(deserializeStepList(p, ctx, clauseNode.get("then")));
                    else if (clauseNode.has("steps")) clause.setThen(deserializeStepList(p, ctx, clauseNode.get("steps")));
                    clauses.add(clause);
                }
                step.setElseIf(clauses);
            }
            if (value.has("else")) step.setOtherwise(deserializeStepList(p, ctx, value.get("else")));
        }
        return step;
    }

    private TryCatchStep deserializeTryCatchStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        TryCatchStep step = new TryCatchStep();
        if (value.isObject()) {
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
            if (value.has("catch")) {
                JsonNode catchNode = value.get("catch");
                TryCatchStep.CatchClause clause = new TryCatchStep.CatchClause();
                if (catchNode.isArray()) {
                    // catch: [step list] shorthand
                    clause.setSteps(deserializeStepList(p, ctx, catchNode));
                } else if (catchNode.isObject()) {
                    if (catchNode.has("type")) clause.setExceptionType(catchNode.get("type").asText());
                    if (catchNode.has("variable")) clause.setVariable(catchNode.get("variable").asText());
                    if (catchNode.has("steps")) clause.setSteps(deserializeStepList(p, ctx, catchNode.get("steps")));
                }
                step.setCatchClause(clause);
            }
            if (value.has("finally")) step.setFinallySteps(deserializeStepList(p, ctx, value.get("finally")));
        }
        return step;
    }

    private WaitUntilStep deserializeWaitUntilStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        WaitUntilStep step = new WaitUntilStep();
        if (value.isObject()) {
            if (value.has("condition")) {
                // condition is a single step map
                JsonNode condNode = value.get("condition");
                JsonParser cp = condNode.traverse(p.getCodec());
                cp.nextToken();
                step.setCondition(deserialize(cp, ctx));
            }
            if (value.has("initialRecurrencePeriod")) step.setInitialRecurrencePeriod(value.get("initialRecurrencePeriod").asLong());
            if (value.has("quiet")) step.setQuiet(value.get("quiet").asBoolean());
        }
        return step;
    }

    private WhileStep deserializeWhileStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        WhileStep step = new WhileStep();
        if (value.isObject()) {
            if (value.has("condition")) step.setCondition(value.get("condition").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private SwitchStep deserializeSwitchStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        SwitchStep step = new SwitchStep();
        if (value.isObject()) {
            if (value.has("on")) step.setOn(value.get("on").asText());
            if (value.has("cases")) {
                List<SwitchStep.CaseClause> cases = new java.util.ArrayList<>();
                for (JsonNode caseNode : value.get("cases")) {
                    // Handle "default:" inside cases array
                    if (caseNode.has("default")) {
                        JsonNode defaultBody = caseNode.get("default");
                        if (defaultBody.isObject() && defaultBody.has("steps")) {
                            step.setDefaultSteps(deserializeStepList(p, ctx, defaultBody.get("steps")));
                        } else if (defaultBody.isArray()) {
                            step.setDefaultSteps(deserializeStepList(p, ctx, defaultBody));
                        }
                        continue;
                    }
                    SwitchStep.CaseClause clause = new SwitchStep.CaseClause();
                    if (caseNode.has("case")) clause.setValue(caseNode.get("case").asText());
                    if (caseNode.has("steps")) clause.setSteps(deserializeStepList(p, ctx, caseNode.get("steps")));
                    if (caseNode.has("terminator")) clause.setTerminator(caseNode.get("terminator").asText());
                    cases.add(clause);
                }
                step.setCases(cases);
            }
            // Also support top-level "default:" key
            if (value.has("default")) step.setDefaultSteps(deserializeStepList(p, ctx, value.get("default")));
        }
        return step;
    }

    // -----------------------------------------------------------------------
    // New helper methods for Steps 10-12
    // -----------------------------------------------------------------------

    private UnstableStep deserializeUnstableStep(JsonParser p, JsonNode value) throws IOException {
        UnstableStep step = new UnstableStep();
        if (value.isTextual()) { step.setMessage(value.asText()); }
        else if (value.isObject() && value.has("message")) { step.setMessage(value.get("message").asText()); }
        return step;
    }

    private IsUnixStep deserializeIsUnixStep(JsonNode value) {
        IsUnixStep step = new IsUnixStep();
        if (value != null && value.isObject() && value.has("as")) {
            step.setCaptureAs(value.get("as").asText());
        }
        return step;
    }

    private TouchStep deserializeTouchStep(JsonParser p, JsonNode value) throws IOException {
        TouchStep step = new TouchStep();
        if (value.isTextual()) { step.setFile(value.asText()); }
        else if (value.isObject()) { return p.getCodec().treeToValue(value, TouchStep.class); }
        return step;
    }

    private Step deserializeShaStep(JsonParser p, JsonNode value, String kind) throws IOException {
        return switch (kind) {
            case "sha1" -> {
                Sha1Step s = new Sha1Step();
                if (value.isTextual()) s.setFile(value.asText());
                else if (value.isObject()) {
                    if (value.has("file")) s.setFile(value.get("file").asText());
                    if (value.has("as")) s.setCaptureAs(value.get("as").asText());
                }
                yield s;
            }
            case "sha256" -> {
                Sha256Step s = new Sha256Step();
                if (value.isTextual()) s.setFile(value.asText());
                else if (value.isObject()) {
                    if (value.has("file")) s.setFile(value.get("file").asText());
                    if (value.has("as")) s.setCaptureAs(value.get("as").asText());
                }
                yield s;
            }
            default -> {
                Md5Step s = new Md5Step();
                if (value.isTextual()) s.setFile(value.asText());
                else if (value.isObject()) {
                    if (value.has("file")) s.setFile(value.get("file").asText());
                    if (value.has("as")) s.setCaptureAs(value.get("as").asText());
                }
                yield s;
            }
        };
    }

    private BuildNameStep deserializeBuildNameStep(JsonParser p, JsonNode value) throws IOException {
        BuildNameStep step = new BuildNameStep();
        if (value.isTextual()) { step.setName(value.asText()); }
        else if (value.isObject() && value.has("name")) { step.setName(value.get("name").asText()); }
        return step;
    }

    private BuildDescriptionStep deserializeBuildDescriptionStep(JsonParser p, JsonNode value) throws IOException {
        BuildDescriptionStep step = new BuildDescriptionStep();
        if (value.isTextual()) { step.setDescription(value.asText()); }
        else if (value.isObject() && value.has("description")) { step.setDescription(value.get("description").asText()); }
        return step;
    }

    private WarnErrorStep deserializeWarnErrorStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        WarnErrorStep step = new WarnErrorStep();
        if (value.isObject()) {
            if (value.has("message")) step.setMessage(value.get("message").asText());
            if (value.has("catchInterruptions")) step.setCatchInterruptions(value.get("catchInterruptions").asBoolean());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private SshAgentStep deserializeSshAgentStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        SshAgentStep step = new SshAgentStep();
        if (value.isArray()) {
            List<String> creds = new ArrayList<>();
            for (JsonNode item : value) creds.add(item.asText());
            step.setCredentials(creds);
        } else if (value.isObject()) {
            if (value.has("credentials")) {
                List<String> creds = new ArrayList<>();
                for (JsonNode item : value.get("credentials")) creds.add(item.asText());
                step.setCredentials(creds);
            }
            if (value.has("ignoreMissing")) step.setIgnoreMissing(value.get("ignoreMissing").asBoolean());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private ConfigFileProviderStep deserializeConfigFileProviderStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        ConfigFileProviderStep step = new ConfigFileProviderStep();
        if (value.isObject()) {
            if (value.has("managedFiles")) {
                List<ConfigFileProviderStep.ConfigFile> files = new ArrayList<>();
                for (JsonNode node : value.get("managedFiles")) {
                    ConfigFileProviderStep.ConfigFile cf = new ConfigFileProviderStep.ConfigFile();
                    if (node.has("fileId")) cf.setFileId(node.get("fileId").asText());
                    if (node.has("targetLocation")) cf.setTargetLocation(node.get("targetLocation").asText());
                    if (node.has("variable")) cf.setVariable(node.get("variable").asText());
                    if (node.has("replaceTokens")) cf.setReplaceTokens(node.get("replaceTokens").asBoolean());
                    files.add(cf);
                }
                step.setManagedFiles(files);
            }
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private AnsiColorStep deserializeAnsiColorStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        AnsiColorStep step = new AnsiColorStep();
        if (value.isObject()) {
            if (value.has("colorMapName")) step.setColorMapName(value.get("colorMapName").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        } else if (value.isTextual()) {
            step.setColorMapName(value.asText());
        }
        return step;
    }

    private TimestampsStep deserializeTimestampsStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        TimestampsStep step = new TimestampsStep();
        if (value.isObject() && value.has("steps")) {
            step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private WithMavenStep deserializeWithMavenStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        WithMavenStep step = new WithMavenStep();
        if (value.isObject()) {
            if (value.has("maven")) step.setMaven(value.get("maven").asText());
            if (value.has("jdk")) step.setJdk(value.get("jdk").asText());
            if (value.has("mavenSettingsConfig")) step.setMavenSettingsConfig(value.get("mavenSettingsConfig").asText());
            if (value.has("globalMavenSettingsConfig")) step.setGlobalMavenSettingsConfig(value.get("globalMavenSettingsConfig").asText());
            if (value.has("publisherStrategy")) step.setPublisherStrategy(value.get("publisherStrategy").asText());
            if (value.has("mavenLocalRepo")) step.setMavenLocalRepo(value.get("mavenLocalRepo").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private WithSonarQubeEnvStep deserializeWithSonarQubeEnvStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        WithSonarQubeEnvStep step = new WithSonarQubeEnvStep();
        if (value.isTextual()) {
            step.setInstallationName(value.asText());
        } else if (value.isObject()) {
            if (value.has("installationName")) step.setInstallationName(value.get("installationName").asText());
            if (value.has("credentialsId")) step.setCredentialsId(value.get("credentialsId").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private WithDockerContainerStep deserializeWithDockerContainerStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        WithDockerContainerStep step = new WithDockerContainerStep();
        if (value.isObject()) {
            if (value.has("image")) step.setImage(value.get("image").asText());
            if (value.has("args")) step.setArgs(value.get("args").asText());
            if (value.has("toolName")) step.setToolName(value.get("toolName").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private WithDockerRegistryStep deserializeWithDockerRegistryStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        WithDockerRegistryStep step = new WithDockerRegistryStep();
        if (value.isObject()) {
            if (value.has("url")) step.setUrl(value.get("url").asText());
            if (value.has("credentialsId")) step.setCredentialsId(value.get("credentialsId").asText());
            if (value.has("toolName")) step.setToolName(value.get("toolName").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private WithChecksStep deserializeWithChecksStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        WithChecksStep step = new WithChecksStep();
        if (value.isTextual()) { step.setName(value.asText()); }
        else if (value.isObject()) {
            if (value.has("name")) step.setName(value.get("name").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private ContainerStep deserializeContainerStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        ContainerStep step = new ContainerStep();
        if (value.isTextual()) { step.setName(value.asText()); }
        else if (value.isObject()) {
            if (value.has("name")) step.setName(value.get("name").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private PodTemplateStep deserializePodTemplateStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        PodTemplateStep step = new PodTemplateStep();
        if (value.isObject()) {
            if (value.has("label")) step.setLabel(value.get("label").asText());
            if (value.has("yaml")) step.setYaml(value.get("yaml").asText());
            if (value.has("defaultContainer")) step.setDefaultContainer(value.get("defaultContainer").asText());
            if (value.has("inheritFrom")) step.setInheritFrom(value.get("inheritFrom").asText());
            if (value.has("namespace")) step.setNamespace(value.get("namespace").asText());
            if (value.has("cloud")) step.setCloud(value.get("cloud").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private WrapStep deserializeWrapStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        WrapStep step = new WrapStep();
        if (value.isObject()) {
            if (value.has("$class")) step.setWrapperClass(value.get("$class").asText());
            else if (value.has("wrapperClass")) step.setWrapperClass(value.get("wrapperClass").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
            // Collect all other keys as generic params
            java.util.Map<String, Object> params = new java.util.LinkedHashMap<>();
            value.fields().forEachRemaining(entry -> {
                if (!entry.getKey().equals("$class") && !entry.getKey().equals("wrapperClass") && !entry.getKey().equals("steps")) {
                    params.put(entry.getKey(), entry.getValue().isTextual() ? entry.getValue().asText() : entry.getValue().toString());
                }
            });
            if (!params.isEmpty()) step.setParams(params);
        }
        return step;
    }

    private EachStep deserializeEachStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        EachStep step = new EachStep();
        if (value.isObject()) {
            if (value.has("items")) {
                JsonParser ip = value.get("items").traverse(p.getCodec());
                ip.nextToken();
                step.setItems(ctx.readValue(ip, ItemsExpression.class));
            }
            if (value.has("as")) step.setAs(value.get("as").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private GenericStep deserializeGeneric(String stepKey, JsonNode value) {
        GenericStep step = new GenericStep();
        step.setStepName(stepKey);
        if (value.isTextual()) {
            step.setRawValue(value.asText());
        } else if (value.isNumber()) {
            step.setRawValue(value.numberValue());
        } else if (value.isBoolean()) {
            step.setRawValue(value.booleanValue());
        } else if (value.isObject()) {
            step.setRawValue(jsonNodeToMap(value));
        } else if (value.isArray()) {
            step.setRawValue(jsonNodeToList(value));
        } else {
            step.setRawValue(value.toString());
        }
        return step;
    }

    /** Recursively converts a JsonNode object to a Map preserving nested structure. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> jsonNodeToMap(JsonNode node) {
        Map<String, Object> map = new LinkedHashMap<>();
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            map.put(field.getKey(), jsonNodeToObject(field.getValue()));
        }
        return map;
    }

    private static List<Object> jsonNodeToList(JsonNode node) {
        List<Object> list = new ArrayList<>();
        for (JsonNode element : node) {
            list.add(jsonNodeToObject(element));
        }
        return list;
    }

    private static Object jsonNodeToObject(JsonNode node) {
        if (node.isTextual()) return node.asText();
        if (node.isBoolean()) return node.asBoolean();
        if (node.isInt()) return node.asInt();
        if (node.isLong()) return node.asLong();
        if (node.isDouble() || node.isFloat()) return node.asDouble();
        if (node.isObject()) return jsonNodeToMap(node);
        if (node.isArray()) return jsonNodeToList(node);
        if (node.isNull()) return null;
        return node.toString();
    }

    private ScriptStep deserializeScript(JsonNode value) {
        ScriptStep step = new ScriptStep();
        if (value.isTextual()) {
            step.setBody(value.asText());
        } else if (value.isObject() && value.has("body")) {
            step.setBody(value.get("body").asText());
        }
        return step;
    }
}
