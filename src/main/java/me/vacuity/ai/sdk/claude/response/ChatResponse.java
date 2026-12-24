package me.vacuity.ai.sdk.claude.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import me.vacuity.ai.sdk.claude.entity.ChatMessageContent;
import me.vacuity.ai.sdk.claude.entity.InputTransformation;
import me.vacuity.ai.sdk.claude.entity.StopDetails;
import me.vacuity.ai.sdk.claude.entity.Usage;

import java.util.List;

/**
 * @description:
 * @author: vacuity
 * @create: 2024-03-06 10:17
 **/


@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ChatResponse {

    private String id;

    private String type;

    private String role;

    private List<ChatMessageContent> content;

    private String model;

    @JsonProperty("stop_reason")
    private String stopReason;

    @JsonProperty("stop_sequence")
    private String stopSequence;

    /**
     * Without Resumable Messages, populated only when stopReason is "refusal" —
     * carries the policy category that declined the request. With Resumable
     * Messages enabled, present on every response; its {@code resumption} holds
     * the token for resuming the turn.
     */
    @JsonProperty("stop_details")
    private StopDetails stopDetails;

    /**
     * Blocks the API dropped from the request. Only populated when the
     * "thinking-binding-controls-2026-08-01" beta flag is sent; without it
     * drops are silent.
     */
    @JsonProperty("input_transformations")
    private List<InputTransformation> inputTransformations;

    private Usage usage;

    /** The code-execution container this response ran in ({@code id}, {@code expires_at}). Pass its id back to reuse the container across turns. @since 2.7.0 */
    @com.fasterxml.jackson.annotation.JsonProperty("container")
    private java.util.Map<String, Object> container;
    /** Which context-management edits were applied, and what they cleared. @since 2.7.0 */
    @com.fasterxml.jackson.annotation.JsonProperty("context_management")
    private java.util.Map<String, Object> contextManagement;
    /** Cache diagnostics, when the request asked for them (beta). @since 2.7.0 */
    @com.fasterxml.jackson.annotation.JsonProperty("diagnostics")
    private java.util.Map<String, Object> diagnostics;
    /**
     * Resumable Messages (beta): the block the response stopped inside, from its start,
     * typed "incomplete_" plus the block type (e.g. "incomplete_text",
     * "incomplete_thinking", "incomplete_tool_use"). For display only — never send these
     * back in messages; the API replays them when you resume. Empty when the response
     * stopped between blocks. {@link #content} then holds only the complete blocks.
     * @since 2.8.0
     */
    @com.fasterxml.jackson.annotation.JsonProperty("incomplete_content")
    private List<ChatMessageContent> incompleteContent;

    /**
     * The token to resume this turn with, or null when {@code stop_details.resumption}
     * is not "available". Not a wire field.
     * @since 2.8.0
     */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public String getResumptionToken() {
        if (stopDetails == null || stopDetails.getResumption() == null
                || !stopDetails.getResumption().isAvailable()) {
            return null;
        }
        return stopDetails.getResumption().getToken();
    }
}
