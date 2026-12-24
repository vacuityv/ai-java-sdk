package me.vacuity.ai.sdk.test.unit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import me.vacuity.ai.sdk.claude.ClaudeClient;
import me.vacuity.ai.sdk.claude.entity.ChatFunction;
import me.vacuity.ai.sdk.claude.entity.ChatMessage;
import me.vacuity.ai.sdk.claude.entity.ChatMessageContent;
import me.vacuity.ai.sdk.claude.entity.Resumption;
import me.vacuity.ai.sdk.claude.error.ChatResponseError;
import me.vacuity.ai.sdk.claude.request.ChatRequest;
import me.vacuity.ai.sdk.claude.response.ChatResponse;
import me.vacuity.ai.sdk.claude.response.StreamChatResponse;
import me.vacuity.ai.sdk.common.VacSdkException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Resumable Messages (beta "resumption-2026-10-08"), offline.
 * <p>
 * Fixtures come from two places. Captured from the live API on 2026-12-24: the
 * "unavailable" response, the incomplete_text item (which carries "citations"), the paused
 * stream's content_block_stop and message_delta events (claude-haiku-5-5 stopped at 32768
 * output tokens; token shortened) and the 400 error body. Copied from the official docs: the
 * non-streaming "available" response and the resuming stream. The live round trip itself is
 * {@link ClaudeResumptionLiveSmokeTest#aTurnStoppedAt32kResumesFromWhereItStopped}.
 *
 * @author vacuity
 */
public class ClaudeResumptionTest {

    private static final ObjectMapper MAPPER = ClaudeClient.defaultObjectMapper();
    private static final String BETA = "resumption-2026-10-08";

    /** Live, 2026-12-24 (claude-opus-5-5, max_tokens 400). Signature and text shortened. */
    private static final String PAUSED_UNAVAILABLE = "{"
            + "\"id\":\"msg_01\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-opus-5-5\","
            + "\"content\":[{\"type\":\"thinking\",\"thinking\":\"\",\"signature\":\"CAQS4wcKEwgkGAI4AUII\"}],"
            + "\"incomplete_content\":[{\"type\":\"incomplete_text\",\"text\":\"A B-tree is\",\"citations\":null}],"
            + "\"stop_reason\":\"max_tokens\",\"stop_sequence\":null,"
            + "\"stop_details\":{\"type\":\"max_tokens\",\"resumption\":{\"type\":\"unavailable\"}},"
            + "\"usage\":{\"input_tokens\":42,\"output_tokens\":400}}";

    /** Official docs, "Paused response". */
    private static final String PAUSED_AVAILABLE = "{"
            + "\"id\":\"msg_01XFDUDYJgAACzvnptvVoYEL\",\"type\":\"message\",\"role\":\"assistant\","
            + "\"content\":[{\"type\":\"thinking\",\"thinking\":\"\",\"signature\":\"EqQBCgIYAhIM...\"}],"
            + "\"incomplete_content\":[{\"type\":\"incomplete_text\",\"text\":\"An ind\",\"citations\":null}],"
            + "\"stop_reason\":\"max_tokens\","
            + "\"stop_details\":{\"type\":\"max_tokens\",\"resumption\":{\"type\":\"available\",\"token\":\"Er0BCkYIBxgC...\"}}}";

    /** Live, 2026-12-24: a forged token. */
    private static final String TOKEN_INVALID = "{\"type\":\"error\",\"error\":{\"type\":\"invalid_request_error\","
            + "\"message\":\"resumption.token: This token is not valid. Send the token from the paused response, unchanged.\","
            + "\"details\":{\"error_code\":\"resumption_token_invalid\"}},\"request_id\":\"req_011CiL4CAAv51vcXZic2G1tj\"}";

    // ------------------------------------------------------------ request body

    @Test
    public void firstRequestSendsEnabledWithNoToken() throws Exception {
        JsonNode body = MAPPER.valueToTree(base().resumption(Resumption.enabled()).build());
        assertEquals("{\"type\":\"enabled\"}", body.get("resumption").toString());
    }

    @Test
    public void resumingRequestSendsTheTokenUnderResumption() throws Exception {
        JsonNode body = MAPPER.valueToTree(base().resumption(Resumption.resume("Er0BCkYIBxgC...")).build());
        assertEquals("{\"type\":\"enabled\",\"token\":\"Er0BCkYIBxgC...\"}", body.get("resumption").toString());
    }

    @Test
    public void serverTimeoutMinutesUsesTheWireName() throws Exception {
        JsonNode body = MAPPER.valueToTree(base().serverTimeoutMinutes(15).build());
        assertEquals(15, body.get("server_timeout_minutes").asInt());
        assertFalse(body.has("serverTimeoutMinutes"));
    }

    @Test
    public void unsetResumptionFieldsAreOmitted() throws Exception {
        JsonNode body = MAPPER.valueToTree(base().build());
        assertFalse(body.has("resumption"));
        assertFalse(body.has("server_timeout_minutes"));
    }

    /** The Google-managed platform asks for resumption after messages, or the cache can miss. */
    @Test
    public void resumptionIsWrittenAfterMessages() throws Exception {
        String json = MAPPER.writeValueAsString(base().resumption(Resumption.enabled()).build());
        assertTrue(json.indexOf("\"messages\"") < json.indexOf("\"resumption\""), json);
    }

    /**
     * A resuming request must match the first one byte for byte apart from the fields the
     * API allows to change — key order in tools included, or it returns
     * resumption_request_changed.
     */
    @Test
    public void theSameRequestSerializesToTheSameBytesEveryTime() throws Exception {
        String first = MAPPER.writeValueAsString(withTool());
        String second = MAPPER.writeValueAsString(withTool());
        assertEquals(first, second);
        assertTrue(first.contains("\"input_schema\""), first);
    }

    public static class LookupArgs {
        public String query;
        public Integer limit;
    }

    private static ChatRequest withTool() {
        ChatFunction tool = ChatFunction.builder().name("lookup").description("d")
                .executor(LookupArgs.class, a -> "ok").build();
        return base().tools(Collections.singletonList(tool)).resumption(Resumption.enabled()).build();
    }

    // --------------------------------------------------------------- response

    @Test
    public void anUnavailableStopHasNoToken() throws Exception {
        ChatResponse r = MAPPER.readValue(PAUSED_UNAVAILABLE, ChatResponse.class);
        assertEquals("max_tokens", r.getStopDetails().getType());
        assertEquals(Resumption.TYPE_UNAVAILABLE, r.getStopDetails().getResumption().getType());
        assertFalse(r.getStopDetails().getResumption().isAvailable());
        assertNull(r.getResumptionToken());
    }

    @Test
    public void incompleteContentBindsAndStaysOutOfContent() throws Exception {
        ChatResponse r = MAPPER.readValue(PAUSED_UNAVAILABLE, ChatResponse.class);
        assertEquals(1, r.getContent().size());
        assertEquals("thinking", r.getContent().get(0).getType());
        assertEquals(1, r.getIncompleteContent().size());
        assertEquals("incomplete_text", r.getIncompleteContent().get(0).getType());
        assertEquals("A B-tree is", r.getIncompleteContent().get(0).getText());
    }

    @Test
    public void anAvailableStopExposesItsToken() throws Exception {
        ChatResponse r = MAPPER.readValue(PAUSED_AVAILABLE, ChatResponse.class);
        assertTrue(r.getStopDetails().getResumption().isAvailable());
        assertEquals("Er0BCkYIBxgC...", r.getResumptionToken());
    }

    /** That token belongs to a retry on another model, not to resuming this one. */
    @Test
    public void anOtherModelTokenIsNotReportedAsAvailable() throws Exception {
        ChatResponse r = MAPPER.readValue("{\"stop_reason\":\"refusal\",\"stop_details\":{\"type\":\"refusal\","
                + "\"category\":\"cyber\",\"resumption\":{\"type\":\"available_on_other_model\",\"token\":\"t\"}}}", ChatResponse.class);
        assertEquals("cyber", r.getStopDetails().getCategory());
        assertEquals(Resumption.TYPE_AVAILABLE_ON_OTHER_MODEL, r.getStopDetails().getResumption().getType());
        assertEquals("t", r.getStopDetails().getResumption().getToken());
        assertNull(r.getResumptionToken());
    }

    @Test
    public void endTurnWithoutResumptionHasNoToken() throws Exception {
        ChatResponse r = MAPPER.readValue("{\"stop_reason\":\"end_turn\",\"stop_details\":{\"type\":\"end_turn\"}}", ChatResponse.class);
        assertNull(r.getStopDetails().getResumption());
        assertNull(r.getResumptionToken());
    }

    @Test
    public void theTokenHelperIsNotWrittenToTheWire() throws Exception {
        ChatResponse r = MAPPER.readValue(PAUSED_AVAILABLE, ChatResponse.class);
        JsonNode out = MAPPER.valueToTree(r);
        assertFalse(out.has("resumption_token"));
        assertFalse(out.get("stop_details").get("resumption").has("available"));
    }

    /**
     * The complete blocks go back exactly as they came: an empty thinking string and the
     * signature must survive the SDK's own classes, or the API sees a changed block.
     */
    @Test
    public void completeBlocksGoBackUnchangedInTheResumingRequest() throws Exception {
        ChatResponse paused = MAPPER.readValue(PAUSED_UNAVAILABLE, ChatResponse.class);
        List<ChatMessage> messages = new ArrayList<>(base().build().getMessages());
        messages.add(new ChatMessage("assistant", paused.getContent()));
        ChatRequest resume = base().messages(messages).resumption(Resumption.resume("tok")).build();

        JsonNode sent = MAPPER.valueToTree(resume).get("messages").get(1).get("content");
        JsonNode original = MAPPER.readTree(PAUSED_UNAVAILABLE).get("content");
        assertEquals(original, sent);
    }

    // ----------------------------------------------------------------- stream

    @Test
    public void streamEventsCarryIncompleteReplayedAndTheToken() throws Exception {
        StreamChatResponse stop = MAPPER.readValue(
                "{\"type\":\"content_block_stop\",\"index\":1,\"incomplete\":true}", StreamChatResponse.class);
        assertEquals(Boolean.TRUE, stop.getIncomplete());

        StreamChatResponse replayed = MAPPER.readValue("{\"type\":\"content_block_delta\",\"index\":0,"
                + "\"replayed\":true,\"delta\":{\"type\":\"text_delta\",\"text\":\"An ind\"}}", StreamChatResponse.class);
        assertEquals(Boolean.TRUE, replayed.getReplayed());
        assertEquals("An ind", replayed.getDelta().getText());

        StreamChatResponse md = MAPPER.readValue("{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"max_tokens\","
                + "\"stop_sequence\":null,\"stop_details\":{\"type\":\"max_tokens\",\"resumption\":{\"type\":\"available\","
                + "\"token\":\"Er0BCkYIBxgC...\"}}},\"usage\":{\"output_tokens\":32768}}", StreamChatResponse.class);
        assertTrue(md.getDelta().getStopDetails().getResumption().isAvailable());
        assertEquals("Er0BCkYIBxgC...", md.getDelta().getStopDetails().getResumption().getToken());
    }

    /** Live: complete blocks close with incomplete:false, and message_delta carries container:null. */
    @Test
    public void theLivePausedStreamEventsBind() throws Exception {
        StreamChatResponse done = MAPPER.readValue(
                "{\"type\": \"content_block_stop\", \"index\": 0, \"incomplete\": false}", StreamChatResponse.class);
        assertEquals(Boolean.FALSE, done.getIncomplete());
        StreamChatResponse cut = MAPPER.readValue(
                "{\"type\": \"content_block_stop\", \"index\": 1, \"incomplete\": true}", StreamChatResponse.class);
        assertEquals(Boolean.TRUE, cut.getIncomplete());

        StreamChatResponse md = MAPPER.readValue("{\"type\": \"message_delta\", \"delta\": {\"stop_reason\": \"max_tokens\","
                + " \"stop_sequence\": null, \"stop_details\": {\"type\": \"max_tokens\", \"resumption\": {\"type\": \"available\","
                + " \"token\": \"COgHEu2yAwoX...\"}}, \"container\": null}, \"usage\": {\"input_tokens\": 37059,"
                + " \"cache_creation_input_tokens\": 0, \"cache_read_input_tokens\": 0, \"output_tokens\": 32768,"
                + " \"output_tokens_details\": {\"thinking_tokens\": 1039}}}", StreamChatResponse.class);
        assertEquals("max_tokens", md.getDelta().getStopReason());
        assertEquals("COgHEu2yAwoX...", md.getDelta().getStopDetails().getResumption().getToken());
        assertEquals(32768, md.getUsage().getOutputTokens().intValue());
    }

    // ------------------------------------------------------------------ errors

    @Test
    public void theErrorCodeBinds() throws Exception {
        ChatResponseError e = MAPPER.readValue(TOKEN_INVALID, ChatResponseError.class);
        assertEquals("resumption_token_invalid", e.getError().getDetails().getErrorCode());
        assertEquals("req_011CiL4CAAv51vcXZic2G1tj", e.getRequestId());
    }

    // -------------------------------------------------------- through the client

    private HttpServer server;
    private String baseUrl;
    private final AtomicReference<String> capturedBody = new AtomicReference<>();
    private final AtomicReference<String> capturedBeta = new AtomicReference<>();
    private volatile String responseBody = "{}";
    private volatile String responseContentType = "application/json";
    private volatile int responseStatus = 200;

    @BeforeEach
    public void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    public void stopServer() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws java.io.IOException {
        capturedBeta.set(exchange.getRequestHeaders().getFirst("anthropic-beta"));
        try (InputStream in = exchange.getRequestBody()) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int read;
            while ((read = in.read(chunk)) != -1) {
                buffer.write(chunk, 0, read);
            }
            capturedBody.set(new String(buffer.toByteArray(), StandardCharsets.UTF_8));
        }
        byte[] out = responseBody.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", responseContentType);
        exchange.sendResponseHeaders(responseStatus, out.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(out);
        }
    }

    private ClaudeClient client() {
        return new ClaudeClient("test-key-not-a-real-secret", Duration.ofSeconds(10), baseUrl);
    }

    @Test
    public void chatSendsTheBetaAndBodyAndReadsTheToken() throws Exception {
        responseBody = PAUSED_AVAILABLE;
        ChatResponse r = client().chat(base().betas(Collections.singletonList(BETA))
                .resumption(Resumption.resume("prev")).build());
        assertEquals(BETA, capturedBeta.get());
        assertEquals("{\"type\":\"enabled\",\"token\":\"prev\"}", MAPPER.readTree(capturedBody.get()).get("resumption").toString());
        assertEquals("Er0BCkYIBxgC...", r.getResumptionToken());
        assertEquals("incomplete_text", r.getIncompleteContent().get(0).getType());
    }

    @Test
    public void aRejectedTokenSurfacesItsErrorCode() {
        responseStatus = 400;
        responseBody = TOKEN_INVALID;
        VacSdkException e = assertThrows(VacSdkException.class, () -> client().chat(base()
                .betas(Collections.singletonList(BETA)).resumption(Resumption.resume("bogus")).build()));
        ChatResponseError detail = (ChatResponseError) e.getDetail();
        assertEquals("resumption_token_invalid", detail.getError().getDetails().getErrorCode());
    }

    @Test
    public void aRejectedTokenOnAStreamSurfacesItsErrorCode() {
        responseStatus = 400;
        responseBody = TOKEN_INVALID;
        Throwable t = assertThrows(Throwable.class, () -> client().streamChat(base()
                .betas(Collections.singletonList(BETA)).resumption(Resumption.resume("bogus")).build()).toList().blockingGet());
        while (!(t instanceof VacSdkException) && t.getCause() != null) {
            t = t.getCause();
        }
        assertTrue(t instanceof VacSdkException, String.valueOf(t));
        ChatResponseError detail = (ChatResponseError) ((VacSdkException) t).getDetail();
        assertEquals("resumption_token_invalid", detail.getError().getDetails().getErrorCode());
    }

    /** The resuming stream from the docs: replayed output first, then new output. */
    @Test
    public void streamChatParsesAResumingStream() {
        responseContentType = "text/event-stream";
        responseBody = sse(
                "content_block_start", "{\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}",
                "content_block_delta", "{\"type\":\"content_block_delta\",\"index\":0,\"replayed\":true,\"delta\":{\"type\":\"text_delta\",\"text\":\"An ind\"}}",
                "content_block_delta", "{\"type\":\"content_block_delta\",\"index\":0,\"replayed\":false,\"delta\":{\"type\":\"text_delta\",\"text\":\"ex speeds up\"}}",
                "content_block_stop", "{\"type\":\"content_block_stop\",\"index\":0}",
                "message_delta", "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\",\"stop_details\":{\"type\":\"end_turn\"}},\"usage\":{\"output_tokens\":5}}",
                "message_stop", "{\"type\":\"message_stop\"}");
        List<StreamChatResponse> events = client().streamChat(base().betas(Collections.singletonList(BETA))
                .resumption(Resumption.resume("prev")).build()).toList().blockingGet();

        StringBuilder whole = new StringBuilder(), shown = new StringBuilder();
        for (StreamChatResponse e : events) {
            if ("content_block_delta".equals(e.getType())) {
                whole.append(e.getDelta().getText());
                if (!Boolean.TRUE.equals(e.getReplayed())) {
                    shown.append(e.getDelta().getText());
                }
            }
        }
        assertEquals("An index speeds up", whole.toString());
        assertEquals("ex speeds up", shown.toString());
        StreamChatResponse stop = events.stream().filter(e -> "content_block_stop".equals(e.getType())).findFirst().get();
        assertNull(stop.getIncomplete());
        assertNotNull(events.stream().filter(e -> "message_delta".equals(e.getType())).findFirst().get().getDelta().getStopDetails());
    }

    // ----------------------------------------------------------------- helpers

    private static ChatRequest.ChatRequestBuilder base() {
        return ChatRequest.builder()
                .model("claude-opus-5-6")
                .maxTokens(32768)
                .messages(Collections.singletonList(new ChatMessage("user", "Write a 30,000-word guide to SQL indexes.")));
    }

    private static String sse(String... nameAndData) {
        StringBuilder sb = new StringBuilder();
        Iterator<String> it = Arrays.asList(nameAndData).iterator();
        while (it.hasNext()) {
            sb.append("event: ").append(it.next()).append('\n').append("data: ").append(it.next()).append("\n\n");
        }
        return sb.toString();
    }
}
