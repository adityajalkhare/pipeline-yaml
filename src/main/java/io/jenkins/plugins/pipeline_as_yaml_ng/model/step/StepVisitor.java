package io.jenkins.plugins.pipeline_as_yaml_ng.model.step;

import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.build.BuildStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.build.CopyArtifactsStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.build.WaitForBuildStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control.EachStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control.ForEachStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control.IfStep;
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

/**
 * Visitor interface for step code generation.
 * Each visit method corresponds to a typed step subclass.
 */
public interface StepVisitor {

    // --- Phase 0 core ---
    void visitSh(ShStep step);
    void visitBat(BatStep step);
    void visitEcho(EchoStep step);
    void visitCheckout(CheckoutStep step);
    void visitArchiveArtifacts(ArchiveArtifactsStep step);
    void visitJunit(JunitStep step);
    void visitStash(StashStep step);
    void visitUnstash(UnstashStep step);
    void visitWithCredentials(WithCredentialsStep step);
    void visitScript(ScriptStep step);

    // --- Phase 1 core additions ---
    void visitPwsh(PwshStep step);
    void visitNode(NodeStep step);
    void visitDir(DirStep step);
    void visitWs(WsStep step);
    void visitRetry(RetryStep step);
    void visitTimeout(TimeoutStep step);
    void visitSleep(SleepStep step);
    void visitWithEnv(WithEnvStep step);
    void visitError(ErrorStep step);
    void visitCatchError(CatchErrorStep step);
    void visitDeleteDir(DeleteDirStep step);
    void visitCleanWs(CleanWsStep step);
    void visitUnstable(UnstableStep step);
    void visitIsUnix(IsUnixStep step);

    // --- SCM ---
    void visitGit(GitStep step);
    void visitReadTrusted(ReadTrustedStep step);
    void visitLibrary(LibraryStep step);

    // --- File I/O ---
    void visitReadFile(ReadFileStep step);
    void visitWriteFile(WriteFileStep step);
    void visitFileExists(FileExistsStep step);
    void visitReadJSON(ReadJSONStep step);
    void visitWriteJSON(WriteJSONStep step);
    void visitReadYaml(ReadYamlStep step);
    void visitWriteYaml(WriteYamlStep step);
    void visitReadProperties(ReadPropertiesStep step);
    void visitPwd(PwdStep step);
    void visitTouch(TouchStep step);
    void visitFindFiles(FindFilesStep step);
    void visitSha1(Sha1Step step);
    void visitSha256(Sha256Step step);
    void visitMd5(Md5Step step);
    void visitZip(ZipStep step);
    void visitUnzip(UnzipStep step);
    void visitTar(TarStep step);
    void visitUntar(UntarStep step);
    void visitReadCsv(ReadCsvStep step);
    void visitWriteCsv(WriteCsvStep step);
    void visitReadMavenPom(ReadMavenPomStep step);
    void visitWriteMavenPom(WriteMavenPomStep step);
    void visitReadToml(ReadTomlStep step);

    // --- Notifications ---
    void visitMail(MailStep step);
    void visitEmailext(EmailextStep step);
    void visitSlackSend(SlackSendStep step);
    void visitGoogleChatNotification(GoogleChatNotificationStep step);
    void visitOffice365ConnectorSend(Office365ConnectorSendStep step);

    // --- Reporting ---
    void visitPublishHTML(PublishHTMLStep step);
    void visitRecordIssues(RecordIssuesStep step);
    void visitRecordCoverage(RecordCoverageStep step);
    void visitPublishChecks(PublishChecksStep step);

    // --- Build triggers ---
    void visitBuild(BuildStep step);
    void visitCopyArtifacts(CopyArtifactsStep step);
    void visitWaitForBuild(WaitForBuildStep step);

    // --- Utilities ---
    void visitLock(LockStep step);
    void visitMilestone(MilestoneStep step);
    void visitFingerprint(FingerprintStep step);
    void visitUnarchive(UnarchiveStep step);

    // --- Metadata ---
    void visitBuildName(BuildNameStep step);
    void visitBuildDescription(BuildDescriptionStep step);

    // --- Wrapper steps ---
    void visitWarnError(WarnErrorStep step);
    void visitSshAgent(SshAgentStep step);
    void visitConfigFileProvider(ConfigFileProviderStep step);
    void visitAnsiColor(AnsiColorStep step);
    void visitTimestamps(TimestampsStep step);
    void visitWithMaven(WithMavenStep step);
    void visitWithSonarQubeEnv(WithSonarQubeEnvStep step);
    void visitWaitForQualityGate(WaitForQualityGateStep step);
    void visitWithDockerContainer(WithDockerContainerStep step);
    void visitWithDockerRegistry(WithDockerRegistryStep step);
    void visitWithChecks(WithChecksStep step);
    void visitContainer(ContainerStep step);
    void visitPodTemplate(PodTemplateStep step);
    void visitWrap(WrapStep step);

    // --- Control flow ---
    void visitIf(IfStep step);
    void visitForEach(ForEachStep step);
    void visitEach(EachStep step);
    void visitTryCatch(TryCatchStep step);
    void visitWaitUntil(WaitUntilStep step);
    void visitWhile(WhileStep step);
    void visitSwitch(SwitchStep step);

    // --- Generic fallback ---
    void visitGeneric(GenericStep step);
}


