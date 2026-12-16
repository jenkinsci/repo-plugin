package hudson.plugins.repo;

import hudson.FilePath;
import hudson.Launcher;
import hudson.model.FreeStyleBuild;
import hudson.model.TaskListener;
import hudson.util.ArgumentListBuilder;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Iterator;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.jvnet.hudson.test.JenkinsRule;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class ChangeLogTest {
    @Rule
    public JenkinsRule j = new JenkinsRule();

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void roundTripCommitWithControlCharacter() throws Exception {
        assertRoundTrip("Fix & preserve <text> \u001b[200~ pasted input", false);
    }

    @Test
    public void readLegacyXml10ChangeLog() throws Exception {
        assertRoundTrip("Fix & preserve <text>", true);
    }

    private void assertRoundTrip(String message, boolean legacyXml) throws Exception {
        FilePath workspace = new FilePath(temporaryFolder.newFolder());
        FilePath project = workspace.child("project");
        project.mkdirs();
        Launcher launcher = new Launcher.LocalLauncher(TaskListener.NULL);
        git(launcher, project, "init");
        git(launcher, project, "-c", "user.name=Test User", "-c", "user.email=test@example.com",
                "-c", "commit.gpgsign=false", "commit", "--allow-empty", "-m", "Initial commit");
        RevisionState previous = revisionState(git(launcher, project, "rev-parse", "HEAD").trim());
        project.child("file.txt").write("content", "UTF-8");
        git(launcher, project, "add", "file.txt");
        git(launcher, project, "-c", "user.name=Test User", "-c", "user.email=test@example.com",
                "-c", "commit.gpgsign=false", "commit", "-m", message);
        String revision = git(launcher, project, "rev-parse", "HEAD").trim();
        File changelog = temporaryFolder.newFile();
        ChangeLog.saveChangeLog(revisionState(revision), previous, changelog, launcher, workspace, false);
        if (legacyXml) {
            String xml = Files.readString(changelog.toPath(), StandardCharsets.UTF_8);
            Files.writeString(changelog.toPath(), xml.replace("version='1.1'", "version='1.0'"),
                    StandardCharsets.UTF_8);
        }
        FreeStyleBuild build = j.buildAndAssertSuccess(j.createFreeStyleProject());
        Iterator<ChangeLogEntry> entries = new ChangeLog().parse(build, null, changelog).iterator();
        ChangeLogEntry entry = entries.next();
        assertEquals(revision, entry.getRevision());
        assertEquals(message + "\n", entry.getCommitText());
        assertEquals("file.txt", entry.getAffectedPaths().iterator().next());
        assertFalse(entries.hasNext());
    }

    private RevisionState revisionState(String revision) {
        return new RevisionState("<manifest><project name='project' revision='" + revision
                + "'/></manifest>", "manifest-revision", "https://example.com/manifest", "main", "default.xml", null);
    }

    private String git(Launcher launcher, FilePath directory, String... arguments) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ArgumentListBuilder command = new ArgumentListBuilder("git").add(arguments);
        assertEquals(0, launcher.launch().cmds(command).pwd(directory).stdout(output).join());
        return output.toString(StandardCharsets.UTF_8);
    }
}
