package com.devarena;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** 用当前测试 JDK 启动仓库的单文件示例。固定门店时间和随机回环端口，不依赖开发环境进程。 */
record SampleLearner(Process process, URI manifest) implements AutoCloseable {

    static SampleLearner start(String localTime) throws Exception {
        return start(localTime, 8080);
    }

    static SampleLearner start(String localTime, int notificationPort) throws Exception {
        return start(localTime, notificationPort, 7, 7);
    }

    static SampleLearner start(String localTime, int notificationPort, int queryDays, int createDays) throws Exception {
        Path source = Path.of("dev-arena-examples/learner-app/LearnerApp.java");
        if (!Files.isRegularFile(source)) {
            source = Path.of("..").resolve(source);
        }
        var java = Path.of(System.getProperty("java.home"), "bin", "java");
        var builder = new ProcessBuilder(java.toString(), "-Dfile.encoding=UTF-8", "-Dlearner.now=" + localTime,
                "-Dlearner.notificationPort=" + notificationPort, source.toString(), "study-room", "0")
                .redirectErrorStream(true);
        builder.environment().put("DEVARENA_SAMPLE_QUERY_DAYS", Integer.toString(queryDays));
        builder.environment().put("DEVARENA_SAMPLE_CREATE_DAYS", Integer.toString(createDays));
        var process = builder.start();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var ready = executor.submit(() -> {
                var reader = process.inputReader(StandardCharsets.UTF_8);
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("DevArena study-room ")) {
                        var url = URI.create(line.substring(line.indexOf("http://")));
                        if ("127.0.0.1".equals(url.getHost()) && "/dev-arena/v1/manifest".equals(url.getPath())) {
                            return url;
                        }
                    }
                }
                throw new IOException("示例应用未启动");
            });
            try {
                return new SampleLearner(process, ready.get(20, TimeUnit.SECONDS));
            } catch (Exception ex) {
                process.destroyForcibly();
                throw ex;
            }
        }
    }

    @Override
    public void close() throws InterruptedException {
        process.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
    }
}
