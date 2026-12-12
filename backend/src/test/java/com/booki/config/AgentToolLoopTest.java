package com.booki.config;

import com.booki.agent.SkillCatalog;
import com.booki.agent.SkillTools;
import com.booki.domain.SkillKey;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The real tool loop, end to end, with no API key: the OpenAI-compatible model
 * BooKI uses for OpenAI and Kimi, pointed at a local stub of the Chat
 * Completions API. The stub first asks for {@code loadSkill("summary")}, then
 * answers; Spring AI must run the tool and send its result back.
 */
class AgentToolLoopTest {

    private static final String TOOL_CALL = """
            {"id":"r1","object":"chat.completion","created":1,"model":"stub","choices":[{"index":0,
             "message":{"role":"assistant","content":null,"tool_calls":[{"id":"call_1","type":"function",
             "function":{"name":"loadSkill","arguments":"{\\"skill\\":\\"summary\\"}"}}]},
             "finish_reason":"tool_calls"}],"usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}}""";
    private static final String ANSWER = """
            {"id":"r2","object":"chat.completion","created":1,"model":"stub","choices":[{"index":0,
             "message":{"role":"assistant","content":"Dense notes."},"finish_reason":"stop"}],
             "usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}}""";

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void modelCallsLoadSkillAndGetsTheInstructionsBack() throws Exception {
        List<String> requests = new CopyOnWriteArrayList<>();
        AtomicInteger calls = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = (calls.getAndIncrement() == 0 ? TOOL_CALL : ANSWER).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";

        ChatModel model = new AiClientsConfig().kimiChatModel("test-key", baseUrl, "stub");
        SkillTools tools = new SkillTools(new SkillCatalog());

        String answer = ChatClient.builder(model).build()
                .prompt().user("Summarize").tools(tools).call().content();

        assertThat(answer).isEqualTo("Dense notes.");
        assertThat(requests).hasSize(2);
        assertThat(requests.get(0)).contains("\"loadSkill\"");                 // tool offered with its schema
        assertThat(requests.get(1)).contains("Condense the supplied pages");   // tool result sent back
        assertThat(tools.firstLoaded()).isEqualTo(SkillKey.SUMMARY);
    }
}
