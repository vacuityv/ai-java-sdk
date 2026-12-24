package me.vacuity.ai.sdk.test.unit;

import me.vacuity.ai.sdk.claude.ClaudeClient;
import me.vacuity.ai.sdk.claude.entity.ChatFunction;
import me.vacuity.ai.sdk.claude.entity.ChatMessage;
import me.vacuity.ai.sdk.claude.entity.Resumption;
import me.vacuity.ai.sdk.claude.error.ChatResponseError;
import me.vacuity.ai.sdk.claude.request.ChatRequest;
import me.vacuity.ai.sdk.claude.response.ChatResponse;
import me.vacuity.ai.sdk.claude.response.StreamChatResponse;
import me.vacuity.ai.sdk.common.VacSdkException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import me.vacuity.ai.sdk.claude.entity.ChatMessageContent;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Resumable Messages through the SDK against the live API, on Claude Haiku 5.5 with a small
 * max_tokens so each run costs a fraction of a cent.
 * <p>
 * What this proves: the API accepts the request shape the SDK writes, and the SDK reads the
 * paused response, the stream flags and the error code. Whether a token is issued is the
 * API's call ("a short response might not get a resumption token"), so a test asserts the
 * shape. The round trips are {@link #aTurnStoppedAt32kResumesFromWhereItStopped} and
 * {@link #aPauseTurnWithServerToolBlocksResumes}, which run only with
 * CLAUDE_RESUMPTION_LIVE_LONG=1.
 *
 * @author vacuity
 */
@EnabledIfEnvironmentVariable(named = "CLAUDE_API_KEY", matches = ".+")
public class ClaudeResumptionLiveSmokeTest {

    private static final String MODEL = "claude-haiku-5-5";
    private static final String BETA = "resumption-2026-10-08";
    private static final String PROMPT = "Write a 3000-word essay on how B-tree indexes work. Plain prose, no headings.";

    private ClaudeClient client() {
        String base = System.getenv("CLAUDE_BASE_URL");
        String key = System.getenv("CLAUDE_API_KEY");
        return base == null || base.isEmpty()
                ? new ClaudeClient(key, Duration.ofSeconds(300))
                : new ClaudeClient(key, Duration.ofSeconds(300), base);
    }

    private static ChatRequest.ChatRequestBuilder request(List<ChatMessage> messages, Resumption resumption) {
        return ChatRequest.builder()
                .model(MODEL)
                .maxTokens(1024)
                .betas(Collections.singletonList(BETA))
                .messages(messages)
                .resumption(resumption);
    }

    private static List<ChatMessage> question() {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(new ChatMessage("user", PROMPT));
        return messages;
    }

    @Test
    public void aPausedResponseCarriesStopDetailsAndIncompleteContent() {
        ClaudeClient client = client();
        List<ChatMessage> messages = question();
        ChatResponse paused = client.chat(request(messages, Resumption.enabled()).build());

        assertEquals("max_tokens", paused.getStopReason());
        assertNotNull(paused.getStopDetails(), "with resumption enabled every response has stop_details");
        assertEquals("max_tokens", paused.getStopDetails().getType());
        assertNotNull(paused.getStopDetails().getResumption(), "a max_tokens stop must say whether it can resume");
        assertNotNull(paused.getIncompleteContent());
        assertFalse(paused.getIncompleteContent().isEmpty(), "the essay stops inside a block");
        assertTrue(paused.getIncompleteContent().get(0).getType().startsWith("incomplete_"),
                paused.getIncompleteContent().get(0).getType());

    }

    /**
     * The full round trip: a stop at 32768 output tokens that is issued a token, then a
     * resuming request built from the SDK's own classes. Takes about three minutes and a few
     * cents on Haiku, so it runs only with CLAUDE_RESUMPTION_LIVE_LONG=1.
     * <p>
     * The output length is driven by the input (a bilingual copy of this repository's
     * README-eng.md), because a prompt like "write 30,000 words" ends at end_turn long
     * before the limit. On 2026-12-24 every max_tokens stop up to 16384 output tokens came
     * back "unavailable", while a 32768 stop was issued a token.
     */
    @Test
    public void aTurnStoppedAt32kResumesFromWhereItStopped() throws Exception {
        assumeTrue("1".equals(System.getenv("CLAUDE_RESUMPTION_LIVE_LONG")), "set CLAUDE_RESUMPTION_LIVE_LONG=1 to run");
        String readme = new String(Files.readAllBytes(Paths.get("README-eng.md")), StandardCharsets.UTF_8);
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(new ChatMessage("user", "Go through the document below from its first line to its last. For every"
                + " paragraph, code block and table row, first copy it verbatim, then give its full Chinese translation."
                + " Do not summarize, skip, or stop early.\n\n" + readme));
        ClaudeClient client = client();

        // First request, streamed, assembled the way the docs describe.
        List<StreamChatResponse> events = client.streamChat(request(messages, Resumption.enabled()).maxTokens(32768).build())
                .toList().blockingGet();
        Map<Integer, ChatMessageContent> blocks = new TreeMap<>();
        Map<Integer, StringBuilder> text = new HashMap<>(), thinking = new HashMap<>(), signature = new HashMap<>();
        Set<Integer> incomplete = new HashSet<>();
        String token = null;
        String stop = "no message_delta";
        for (StreamChatResponse e : events) {
            if (e == null) {
                continue;
            }
            switch (e.getType()) {
                case "content_block_start":
                    blocks.put(e.getIndex(), e.getContentBlock());
                    text.put(e.getIndex(), new StringBuilder());
                    thinking.put(e.getIndex(), new StringBuilder());
                    signature.put(e.getIndex(), new StringBuilder());
                    break;
                case "content_block_delta":
                    ChatMessageContent d = e.getDelta();
                    if (d.getText() != null) {
                        text.get(e.getIndex()).append(d.getText());
                    }
                    if (d.getThinking() != null) {
                        thinking.get(e.getIndex()).append(d.getThinking());
                    }
                    if (d.getSignature() != null) {
                        signature.get(e.getIndex()).append(d.getSignature());
                    }
                    break;
                case "content_block_stop":
                    if (Boolean.TRUE.equals(e.getIncomplete())) {
                        incomplete.add(e.getIndex());
                    }
                    break;
                case "message_delta":
                    stop = e.getDelta().getStopReason() + ", output_tokens " + e.getUsage().getOutputTokens();
                    Resumption r = e.getDelta().getStopDetails().getResumption();
                    token = r != null && r.isAvailable() ? r.getToken() : null;
                    break;
                default:
            }
        }
        assumeTrue(token != null, "the API issued no token for this stop (" + stop + ")");

        List<ChatMessageContent> complete = new ArrayList<>();
        String cut = null;
        for (Map.Entry<Integer, ChatMessageContent> en : blocks.entrySet()) {
            ChatMessageContent b = en.getValue();
            int i = en.getKey();
            if ("thinking".equals(b.getType())) {
                b.setThinking(thinking.get(i).toString());
                b.setSignature(signature.get(i).toString());
            } else if ("text".equals(b.getType())) {
                b.setText(text.get(i).toString());
            }
            if (incomplete.contains(i)) {
                cut = text.get(i).toString();
            } else {
                complete.add(b);
            }
        }
        assertNotNull(cut, "the stop at max_tokens leaves an incomplete text block");

        // Resuming request: the complete blocks in one assistant message, plus the token.
        if (!complete.isEmpty()) {
            messages.add(new ChatMessage("assistant", complete));
        }
        ChatResponse resumed = client.chat(request(messages, Resumption.resume(token)).maxTokens(32768).build());

        StringBuilder continued = new StringBuilder();
        List<ChatMessageContent> where = resumed.getIncompleteContent() != null && !resumed.getIncompleteContent().isEmpty()
                ? resumed.getIncompleteContent() : resumed.getContent();
        for (ChatMessageContent b : where) {
            if (b.getText() != null) {
                continued.append(b.getText());
            }
        }
        assertTrue(continued.length() > cut.length(), "the resumed block must be longer than the cut one");
        assertTrue(continued.toString().startsWith(cut), "the resumed block must carry on from the exact cut");
    }

    /**
     * A pause_turn stop, resumed with server-tool blocks in the assistant message. The SDK
     * omits null fields such as page_age when it sends those blocks back, and this shows the
     * API does not treat that as a changed block. Each query depends on the previous result,
     * because independent searches run in parallel and never pause. Searches are billed per
     * request, so it runs only with CLAUDE_RESUMPTION_LIVE_LONG=1.
     */
    @Test
    public void aPauseTurnWithServerToolBlocksResumes() {
        assumeTrue("1".equals(System.getenv("CLAUDE_RESUMPTION_LIVE_LONG")), "set CLAUDE_RESUMPTION_LIVE_LONG=1 to run");
        ChatMessage question = new ChatMessage("user", "Play a link-chain game with web_search. Search 1 is 'B-tree'."
                + " Every later query must be the exact title of the LAST result of the search just before it, so you can"
                + " only issue one search at a time and must read its results before the next. Continue until you have done"
                + " 14 searches in a row, without writing any text between them. Then list the queries.");
        ChatFunction search = ChatFunction.builder().type("web_search_20250305").name("web_search").build();
        ClaudeClient client = client();
        ChatResponse paused = client.chat(request(Collections.singletonList(question), Resumption.enabled())
                .maxTokens(16000).tools(Collections.singletonList(search)).build());
        assumeTrue("pause_turn".equals(paused.getStopReason()), "the model did not pause: " + paused.getStopReason());
        assertNotNull(paused.getResumptionToken(), "a pause_turn stop is resumable");

        ChatResponse resumed = client.chat(request(Arrays.asList(question, new ChatMessage("assistant", paused.getContent())),
                Resumption.resume(paused.getResumptionToken()))
                .maxTokens(16000).tools(Collections.singletonList(search)).build());

        // The call left pending at the pause is answered first in the resumed response.
        ChatMessageContent last = paused.getContent().get(paused.getContent().size() - 1);
        if ("server_tool_use".equals(last.getType())) {
            assertEquals("web_search_tool_result", resumed.getContent().get(0).getType());
            assertEquals(last.getId(), resumed.getContent().get(0).getToolUseId());
        }
        assertNotNull(resumed.getStopReason());
    }

    @Test
    public void streamingMarksTheIncompleteBlock() {
        List<StreamChatResponse> events = client().streamChat(request(question(), Resumption.enabled()).build())
                .toList().blockingGet();

        boolean sawIncomplete = false;
        StreamChatResponse messageDelta = null;
        for (StreamChatResponse e : events) {
            if (e == null) {
                continue;
            }
            if ("content_block_stop".equals(e.getType()) && Boolean.TRUE.equals(e.getIncomplete())) {
                sawIncomplete = true;
            }
            if ("content_block_delta".equals(e.getType())) {
                assertNotNull(e.getReplayed(), "with resumption enabled every delta says whether it is replayed");
            }
            if ("message_delta".equals(e.getType())) {
                messageDelta = e;
            }
        }
        assertTrue(sawIncomplete, "the block cut by max_tokens must close with incomplete: true");
        assertNotNull(messageDelta);
        assertNotNull(messageDelta.getDelta().getStopDetails().getResumption());
    }

    @Test
    public void aForgedTokenIsRejectedWithItsErrorCode() {
        VacSdkException e = assertThrows(VacSdkException.class, () -> client().chat(
                request(question(), Resumption.resume("Er0BCkYIBxgCforged")).maxTokens(64).build()));
        ChatResponseError detail = (ChatResponseError) e.getDetail();
        assertEquals("resumption_token_invalid", detail.getError().getDetails().getErrorCode());
        assertNotNull(detail.getRequestId());
    }

    @Test
    public void aServerTimeoutBelowFifteenIsRejectedAndFifteenIsAccepted() {
        assertThrows(VacSdkException.class, () -> client().chat(
                request(question(), Resumption.enabled()).maxTokens(16).serverTimeoutMinutes(10).build()));
        ChatResponse ok = client().chat(request(question(), Resumption.enabled()).maxTokens(16).serverTimeoutMinutes(15).build());
        assertNotNull(ok.getStopReason());
    }
}
