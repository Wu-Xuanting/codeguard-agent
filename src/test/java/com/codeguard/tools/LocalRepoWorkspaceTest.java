package com.codeguard.tools;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LocalRepoWorkspaceTest {

    @TempDir
    Path tempDir;

    private LocalRepoWorkspace workspace;

    @BeforeEach
    void setUp() throws Exception {
        write("src/OrderService.java", """
                public class OrderService {
                    public void submit(String userId) {
                        OrderHelper.checkUser(userId);
                    }
                }
                """);
        write("src/OrderHelper.java", """
                public class OrderHelper {
                    public static boolean checkUser(String userId) {
                        return userId != null && !userId.isBlank();
                    }
                }
                """);
        write(".git/HEAD", "ref: refs/heads/main");
        write("target/classes/Ignored.txt", "checkUser should be ignored");
        Files.write(tempDir.resolve("src/logo.bin"), new byte[]{0, 1, 2, 'c', 'h', 'e', 'c', 'k', 0});

        workspace = new LocalRepoWorkspace(tempDir);
    }

    @Test
    void listFiles_shouldSkipIgnoredDirs() {
        RepoWorkspace.FileTreeResult tree = workspace.listFiles(".", 4);

        assertThat(tree.truncated()).isFalse();
        assertThat(tree.paths()).containsExactly(
                "src/OrderHelper.java",
                "src/OrderService.java",
                "src/logo.bin"
        );
    }

    @Test
    void searchCode_shouldFindCrossFileMatchesAndSkipBinaryAndIgnoredDirs() {
        RepoWorkspace.SearchResult result = workspace.searchCode("checkUser", ".");

        assertThat(result.truncated()).isFalse();
        assertThat(result.hits()).hasSize(2);
        assertThat(result.hits())
                .extracting(RepoWorkspace.SearchHit::file, RepoWorkspace.SearchHit::line)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("src/OrderService.java", 3),
                        org.assertj.core.groups.Tuple.tuple("src/OrderHelper.java", 2)
                );
    }

    @Test
    void readFileLines_shouldReturnRealLineNumbersAndCapAt200Lines() throws Exception {
        List<String> lines = new ArrayList<>();
        for (int i = 1; i <= 250; i++) {
            lines.add("lineContent_" + i);
        }
        Files.write(tempDir.resolve("src/LongFile.java"), lines);

        RepoWorkspace.FileSliceResult slice = workspace.readFileLines("src/LongFile.java", 10, 240);

        assertThat(slice.startLine()).isEqualTo(10);
        assertThat(slice.endLine()).isEqualTo(209);
        assertThat(slice.totalLines()).isEqualTo(250);
        assertThat(slice.truncatedByLineLimit()).isTrue();
        assertThat(slice.numberedContent()).startsWith("10 | lineContent_10");
        assertThat(slice.numberedContent()).endsWith("209 | lineContent_209");
    }

    private void write(String relPath, String content) throws Exception {
        Path p = tempDir.resolve(relPath);
        Files.createDirectories(p.getParent());
        Files.writeString(p, content);
    }
}
