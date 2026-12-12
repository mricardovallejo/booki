package com.booki.config;

import com.booki.agent.AgentCall;
import com.booki.agent.AgentChatClients;
import com.booki.ai.ActivityContent;
import com.booki.agent.SkillCatalog;
import com.booki.agent.SkillTools;
import com.booki.domain.SkillKey;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.util.MimeType;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The real tool loop, end to end, with no API key: BooKI's own Claude and
 * OpenAI-compatible (OpenAI, Kimi) models, pointed at a local stub of each
 * provider's HTTP API. The stub first asks for {@code loadSkill("summary")},
 * then answers; Spring AI must run the tool and send its result back.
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
        AgentChatClients clients = new AgentChatClients(Map.of("kimiChatModel", model), "kimi");
        SkillTools tools = new SkillTools(new SkillCatalog());

        ChatClient.ChatClientRequestSpec call = clients.get("kimi").prompt().user("Summarize").tools(tools);
        clients.cacheOptions("kimi", 42L).ifPresent(call::options);
        String answer = call.call().content();

        assertThat(answer).isEqualTo("Dense notes.");
        assertThat(requests).hasSize(2);
        assertThat(requests.get(0)).contains("\"loadSkill\"");                 // tool offered with its schema
        assertThat(requests.get(0)).contains("\"prompt_cache_key\"", "booki-session-42");  // per-session cache key
        assertThat(requests.get(1)).contains("Condense the supplied pages");   // tool result sent back
        assertThat(tools.firstLoaded()).isEqualTo(SkillKey.SUMMARY);
    }

    private static final String CLAUDE_TOOL_USE = """
            {"id":"msg_1","type":"message","role":"assistant","model":"stub",
             "content":[{"type":"tool_use","id":"toolu_1","name":"loadSkill","input":{"skill":"summary"}}],
             "stop_reason":"tool_use","stop_sequence":null,"usage":{"input_tokens":1,"output_tokens":1}}""";
    private static final String CLAUDE_ANSWER = """
            {"id":"msg_2","type":"message","role":"assistant","model":"stub",
             "content":[{"type":"text","text":"Dense notes."}],
             "stop_reason":"end_turn","stop_sequence":null,"usage":{"input_tokens":1,"output_tokens":1}}""";

    /** Serves the given replies in order on {@code path}, recording every request body. */
    private String stub(String path, List<String> requests, String... replies) throws Exception {
        return stub(path, "application/json", requests, replies);
    }

    private String stub(String path, String contentType, List<String> requests, String... replies) throws Exception {
        Queue<String> queue = new ConcurrentLinkedQueue<>(List.of(replies));
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(path, exchange -> {
            requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = queue.remove().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", contentType);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Test
    void claudeCallsLoadSkillAndReadsTheAttachedPdf() throws Exception {
        List<String> requests = new CopyOnWriteArrayList<>();
        String baseUrl = stub("/v1/messages", requests, CLAUDE_TOOL_USE, CLAUDE_ANSWER);

        ChatModel model = new AiClientsConfig().claudeChatModel("test-key", baseUrl, "claude-stub");
        SkillTools tools = new SkillTools(new SkillCatalog());
        UserMessage withPdf = UserMessage.builder().text("Summarize")
                .media(new Media(MimeType.valueOf("application/pdf"), new ByteArrayResource("%PDF-1.4 stub".getBytes())))
                .build();

        String answer = ChatClient.builder(model).build()
                .prompt(new Prompt(List.of(new SystemMessage("You are BooKI. " + "Stable rules. ".repeat(200)), withPdf)))
                .tools(tools).call().content();

        assertThat(answer).isEqualTo("Dense notes.");
        assertThat(requests).hasSize(2);
        assertThat(requests.get(0))
                .contains("\"loadSkill\"")                      // tool offered
                .contains("\"document\"", "application/pdf")    // the range travels as a PDF document block
                .contains("\"cache_control\"", "ephemeral");     // prompt-caching breakpoints
        assertThat(requests.get(1)).contains("tool_result", "Condense the supplied pages");
        assertThat(tools.firstLoaded()).isEqualTo(SkillKey.SUMMARY);
    }

    private static final String CLAUDE_STREAM_CUT_OFF = """
            event: message_start
            data: {"type":"message_start","message":{"id":"msg_s","type":"message","role":"assistant","model":"stub","content":[],"stop_reason":null,"stop_sequence":null,"usage":{"input_tokens":10,"output_tokens":1}}}

            event: content_block_start
            data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"## Bees\\n"}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"- hexagons"}}

            event: content_block_stop
            data: {"type":"content_block_stop","index":0}

            event: message_delta
            data: {"type":"message_delta","delta":{"stop_reason":"max_tokens","stop_sequence":null},"usage":{"output_tokens":2}}

            event: message_stop
            data: {"type":"message_stop"}

            """;

    @Test
    void claudeStreamsALongReplyWithTheBigBudgetAndFlagsTruncation() throws Exception {
        List<String> requests = new CopyOnWriteArrayList<>();
        String baseUrl = stub("/v1/messages", "text/event-stream", requests, CLAUDE_STREAM_CUT_OFF);
        ChatModel model = new AiClientsConfig().claudeChatModel("test-key", baseUrl, "claude-stub");
        AgentCall agentCall = new AgentCall(new AgentChatClients(Map.of("claudeChatModel", model), "claude"));

        List<String> chunks = new CopyOnWriteArrayList<>();
        AgentCall.StreamEnd end = agentCall.stream("summary", "claude", 7L, "BooKI",
                "You are BooKI. " + "Stable rules. ".repeat(200), List.of(), "Write the summary now.",
                new ActivityContent.PlainText("Bees build hexagons."), chunks::add);

        assertThat(String.join("", chunks)).isEqualTo("## Bees\n- hexagons");
        assertThat(chunks).hasSizeGreaterThan(1);                      // delivered as generated
        assertThat(end.truncated()).isTrue();                          // stop_reason max_tokens
        assertThat(requests.get(0))
                .contains("\"stream\":true")
                .contains("\"max_tokens\":32000")                       // long-reply budget, not the chat one
                .contains("\"model\":\"claude-stub\"")                  // defaults survive the per-request options
                .contains("\"cache_control\"");                         // ...and so does prompt caching
    }
}
