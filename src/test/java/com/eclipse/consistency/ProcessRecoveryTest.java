package com.eclipse.consistency;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class ProcessRecoveryTest {
    @TempDir Path root;
    void run(String mode, int exit) throws Exception {
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("consistency.testClasspath"), JournalCrashProbe.class.getName(),
                root.resolve("db").toString(), root.resolve("store").toString(), mode)
                .redirectErrorStream(true).redirectOutput(root.resolve(mode + ".log").toFile()).start();
        try {
            assertTrue(process.waitFor(25, TimeUnit.SECONDS), "하위 JVM 시간 초과");
            String log = Files.readString(root.resolve(mode + ".log"));
            assertEquals(exit, process.exitValue(), log);
            System.out.println("PROCESS " + mode + " exit=" + process.exitValue() + " " + log);
        } finally { if (process.isAlive()) process.destroyForcibly(); }
    }
    JdbcTemplate jdbc() { return new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:file:" + root.resolve("db") + ";DB_CLOSE_ON_EXIT=FALSE;WRITE_DELAY=0", "sa", "")); }
    long objects() throws Exception {
        try (var files = Files.walk(root.resolve("store"))) { return files.filter(Files::isRegularFile).count(); }
    }
    void verify(String mode, int exit) throws Exception {
        run(mode, exit);
        assertEquals(1L, objects());
        assertEquals(1, jdbc().queryForObject("select count(*) from file_cleanup_task", Integer.class));
        assertEquals(0, jdbc().queryForObject("select count(*) from refs", Integer.class));
        run("recover", 0);
        assertEquals(0L, objects());
        assertEquals(0, jdbc().queryForObject("select count(*) from file_cleanup_task", Integer.class));
        System.out.println("PROCESS_RECOVERY " + mode + " refs=[] objects=[] tasks=0");
    }
    @Test void abruptExitAfterUploadRecoversInNewJvm() throws Exception { verify("upload", 23); }
    @Test void abruptExitAfterCommitRecoversInNewJvm() throws Exception { verify("retire", 24); }
}
