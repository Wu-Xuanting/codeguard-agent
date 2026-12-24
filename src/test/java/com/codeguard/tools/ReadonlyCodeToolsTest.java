package com.codeguard.tools;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ReadonlyCodeToolsTest {

    @TempDir
    Path tempDir;

    @Test
    void tools_shouldFormatResultsAndBlockTraversalGracefully() throws Exception {
        Path file = tempDir.resolve("src/Demo.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class Demo {\n  int run() { return 1; }\n}\n");

        ReadonlyCodeTools tools = new ReadonlyCodeTools(new LocalRepoWorkspace(tempDir));

        assertThat(tools.listFiles(".", 3)).contains("src/Demo.java");
        assertThat(tools.searchCode("int run", ".")).contains("src/Demo.java:2: int run() { return 1; }");
        assertThat(tools.readFileLines("src/Demo.java", 1, 3))
                .contains("File: src/Demo.java (lines 1-3 of 3)")
                .contains("2 |   int run() { return 1; }");

        // 恶意路径穿越应返回受控错误文本，不抛异常暴露堆栈
        assertThat(tools.readFileLines("../../.env", 1, 10))
                .startsWith("ERROR: Path traversal blocked");
    }
}
