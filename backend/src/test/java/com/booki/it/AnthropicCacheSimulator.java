package com.booki.it;

import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A local stand-in for Claude's Messages API that answers with the prompt-cache
 * usage the real API would report, so a test can check caching without a key.
 *
 * <p>It follows Anthropic's rule: the request is a sequence of blocks in the
 * order tools → system → messages, a {@code cache_control} block writes a cache
 * entry for the whole prefix up to it, and a later request reads the longest
 * stored prefix it repeats <em>exactly</em>. "Tokens" are approximated as
 * canonical-JSON characters / 4 — the ratios are what matter, not the counts.
 * The {@code cache_control} markers themselves are left out of the comparison,
 * and string content counts as one text block, as the API does.
 */
public final class AnthropicCacheSimulator implements AutoCloseable {

    /** What one request did to the cache, in the API's own terms. */
    public record Usage(int inputTokens, int cacheReadInputTokens, int cacheCreationInputTokens) {

        public int total() {
            return inputTokens + cacheReadInputTokens + cacheCreationInputTokens;
        }
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpServer server;
    /** Prefix hash → prefix length in tokens, for every breakpoint written so far. */
    private final Map<String, Integer> cache = new ConcurrentHashMap<>();
    private final List<Usage> usages = new CopyOnWriteArrayList<>();
    /** Canonical blocks of every request, to explain a miss. */
    private final List<List<String>> requests = new CopyOnWriteArrayList<>();

    public AnthropicCacheSimulator() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/v1/messages", exchange -> {
            Usage usage = account(JSON.readTree(exchange.getRequestBody().readAllBytes()));
            usages.add(usage);
            byte[] body = reply(usages.size(), usage).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** Usage of every request so far, in order. */
    public List<Usage> usages() {
        return List.copyOf(usages);
    }

    /**
     * Where request {@code index} (0-based) first stops repeating the request
     * before it: the block number and both versions, shortened. This is the
     * answer to "why did the cache miss?".
     */
    public String divergence(int index) {
        List<String> before = requests.get(index - 1);
        List<String> after = requests.get(index);
        for (int i = 0; i < Math.min(before.size(), after.size()); i++) {
            if (!before.get(i).equals(after.get(i))) {
                return "block " + i + " changed:\n  before: " + shorten(before.get(i)) + "\n  after:  " + shorten(after.get(i));
            }
        }
        return "no change in the first " + Math.min(before.size(), after.size()) + " blocks";
    }

    private static String shorten(String block) {
        return block.length() <= 400 ? block : block.substring(0, 200) + " ... " + block.substring(block.length() - 200);
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private Usage account(JsonNode request) {
        List<JsonNode> blocks = new ArrayList<>();
        List<Boolean> breakpoints = new ArrayList<>();
        request.path("tools").forEach(tool -> add(blocks, breakpoints, tool, "tool"));
        JsonNode system = request.path("system");
        if (system.isString()) {
            add(blocks, breakpoints, JSON.createObjectNode().put("type", "text").put("text", system.asString()), "system");
        } else {
            system.forEach(block -> add(blocks, breakpoints, block, "system"));
        }
        for (JsonNode message : request.path("messages")) {
            String role = message.path("role").asString();
            JsonNode content = message.path("content");
            if (content.isString()) {
                // "content": "text" is the API's shorthand for one text block.
                add(blocks, breakpoints, JSON.createObjectNode().put("type", "text").put("text", content.asString()), role);
            } else {
                content.forEach(block -> add(blocks, breakpoints, block, role));
            }
        }

        requests.add(blocks.stream().map(JsonNode::toString).toList());

        // Walk the prefix once: hash and size at every block boundary.
        MessageDigest digest = sha256();
        int tokens = 0;
        int read = 0;
        int lastBreakpointTokens = 0;
        List<String> toWrite = new ArrayList<>();
        List<Integer> toWriteTokens = new ArrayList<>();
        for (int i = 0; i < blocks.size(); i++) {
            String canonical = blocks.get(i).toString();
            digest.update(canonical.getBytes(StandardCharsets.UTF_8));
            tokens += Math.max(1, canonical.length() / 4);
            String hash = HexFormat.of().formatHex(cloneDigest(digest).digest());
            Integer cached = cache.get(hash);
            if (cached != null) {
                read = Math.max(read, cached);
            }
            if (breakpoints.get(i)) {
                toWrite.add(hash);
                toWriteTokens.add(tokens);
                lastBreakpointTokens = tokens;
            }
        }
        for (int i = 0; i < toWrite.size(); i++) {
            cache.put(toWrite.get(i), toWriteTokens.get(i));
        }
        int created = Math.max(0, lastBreakpointTokens - read);
        return new Usage(tokens - read - created, read, created);
    }

    /** One block of the prefix, without its cache marker, tagged with where it sits. */
    private static void add(List<JsonNode> blocks, List<Boolean> breakpoints, JsonNode block, String where) {
        boolean breakpoint = block.isObject() && block.has("cache_control");
        ObjectNode canonical = JSON.createObjectNode();
        canonical.put("at", where);
        if (block.isObject()) {
            ObjectNode copy = ((ObjectNode) block).deepCopy();
            copy.remove("cache_control");
            canonical.set("block", copy);
        } else {
            canonical.set("block", block);
        }
        blocks.add(sorted(canonical));
        breakpoints.add(breakpoint);
    }

    /** Same JSON with object keys in order: field order on the wire carries no meaning. */
    private static JsonNode sorted(JsonNode node) {
        if (node.isObject()) {
            ObjectNode out = JSON.createObjectNode();
            node.propertyNames().stream().sorted().forEach(name -> out.set(name, sorted(node.get(name))));
            return out;
        }
        if (node.isArray()) {
            var out = JSON.createArrayNode();
            node.forEach(item -> out.add(sorted(item)));
            return out;
        }
        return node;
    }

    private static String reply(int n, Usage usage) {
        return """
                {"id":"msg_%d","type":"message","role":"assistant","model":"stub",
                 "content":[{"type":"text","text":"Reply %d."}],"stop_reason":"end_turn","stop_sequence":null,
                 "usage":{"input_tokens":%d,"output_tokens":3,"cache_read_input_tokens":%d,
                          "cache_creation_input_tokens":%d}}"""
                .formatted(n, n, usage.inputTokens(), usage.cacheReadInputTokens(), usage.cacheCreationInputTokens());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static MessageDigest cloneDigest(MessageDigest digest) {
        try {
            return (MessageDigest) digest.clone();
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
    }
}
