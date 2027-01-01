package cn.zhifan.nativeapp;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Runs the 6 pure-Java logic suites directly on the host JVM (zero external dependencies). */
public final class HostChecks {
    private HostChecks() {}

    private static String readUtf8(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException("Usage: HostChecks <recall-study/content dir>");
        }
        Path contentDir = Paths.get(args[0]);
        String templateJson = readUtf8(contentDir.resolve("题库模板.json"));
        String exampleJson = readUtf8(contentDir.resolve("example.json"));
        String promptTxt = readUtf8(contentDir.resolve("知返通用制题提示词.txt"));

        BackupChecks.checkCore();
        PlannerChecks.checkCore(exampleJson);
        BankIOChecks.checkCore(templateJson, exampleJson, promptTxt);
        AiCancelChecks.check();
        System.out.println("AiCancelChecks: passed");
        UpdateChecks.checkCore();
        NoticeChecks.checkCore();
        SearchAndWrongChecks.checkCore();
        TermAndReviewChecks.checkCore();
        System.out.println("HostChecks: all 8 pure-Java suites passed.");
    }
}
