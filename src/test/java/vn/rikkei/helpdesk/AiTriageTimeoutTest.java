package vn.rikkei.helpdesk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class AiTriageTimeoutTest {

    private static HttpServer server;
    private static ExecutorService executor;
    private static final AtomicInteger requestCount = new AtomicInteger();

    @DynamicPropertySource
    static void registerSlowServer(DynamicPropertyRegistry registry) throws IOException {
        if (server == null) {
            executor = Executors.newCachedThreadPool();
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.setExecutor(executor);
            server.createContext("/v1/chat/completions", exchange -> {
                requestCount.incrementAndGet();
                byte[] body = "{\"choices\":[{\"message\":{\"content\":\"{}\"}}]}".getBytes(StandardCharsets.UTF_8);
                // Gửi header trước rồi treo phần body lâu hơn timeout để kiểm chứng hạn chót tổng sendAsync().get()
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try {
                    Thread.sleep(4000);
                    try (OutputStream os = exchange.getResponseBody()) {
                        os.write(body);
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (IOException ignored) {
                    // Client đã đóng kết nối do hết thời gian chờ
                } finally {
                    exchange.close();
                }
            });
            server.start();
        }
        registry.add("llm.base-url", () -> "http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
        registry.add("llm.api-key", () -> "timeout-test-key");
        registry.add("llm.model", () -> "fake-slow-model");
        registry.add("llm.timeout-seconds", () -> "1");
    }

    @AfterAll
    static void tearDown() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    @Autowired
    private MockMvc mvc;

    @Test
    void llmTreoBodyQuaHanTra503KipThoi() throws Exception {
        requestCount.set(0);
        long startMs = System.currentTimeMillis();

        mvc.perform(post("/api/ai/triage")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subject\":\"Kiểm tra timeout\",\"body\":\"Server LLM phản hồi quá chậm.\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.error").value("AI_UNAVAILABLE"));

        long elapsedMs = System.currentTimeMillis() - startMs;
        assertThat(elapsedMs).isLessThan(3500L);
        assertThat(requestCount.get()).isEqualTo(1);
    }
}
