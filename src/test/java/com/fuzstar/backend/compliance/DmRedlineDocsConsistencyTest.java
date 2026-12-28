package com.fuzstar.backend.compliance;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DmRedlineDocsConsistencyTest {

    private static Path projectRoot() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null) {
            if (Files.isRegularFile(dir.resolve("AGENTS.md"))) {
                return dir;
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("AGENTS.md not found above working directory");
    }

    private static String read(String relative) throws IOException {
        return Files.readString(projectRoot().resolve(relative));
    }

    @Test
    void redlineDocsShouldStateRestrictedIcebreakerDmInsteadOfNoDm() throws IOException {
        String agents = read("AGENTS.md");
        assertThat(agents).contains("Restricted Icebreaker DMs Only")
                .doesNotContain("No Private Direct Messages (DMs)");

        String handover = read("docs/HANDOVER.md");
        assertThat(handover).contains("受限破冰私信")
                .doesNotContain("无私信群聊（No DMs）");

        String frontend = read("docs/FRONTEND_STANDARDS.md");
        assertThat(frontend).contains("受限破冰私信")
                .doesNotContain("无私信群聊（No DMs）");

        String issueTemplate = read(".github/ISSUE_TEMPLATE/feature_request.yml");
        assertThat(issueTemplate).contains("无私信群聊（仅开放受限破冰 1v1 私信）")
                .doesNotContain("V1 无私信群聊");

        String controller = read("src/main/java/com/fuzstar/backend/social/controller/SocialController.java");
        assertThat(controller).contains("Restricted Icebreaker DM")
                .doesNotContain("No DM");

        String apiReference = read("docs/API_REFERENCE.md");
        assertThat(apiReference).contains("Restricted Icebreaker DM")
                .doesNotContain("- No DM");
    }
}
