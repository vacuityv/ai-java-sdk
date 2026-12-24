package me.vacuity.ai.sdk.claude.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Resumable Messages (beta): one {@code {type, token}} shape used in both directions.
 * <ul>
 *   <li><b>Request</b> ({@code ChatRequest#resumption}): {@code {"type":"enabled"}} on the
 *   first request of a turn, {@code {"type":"enabled","token":"..."}} on each resuming
 *   request.</li>
 *   <li><b>Response</b> ({@code stop_details.resumption}): {@code "available"} with a token
 *   when the turn can be resumed; {@code "unavailable"} when it can't; and, at a refusal,
 *   {@code "available_on_other_model"} (token valid 5 minutes, for another model only).
 *   New types can be added, so test for {@link #isAvailable()} rather than ruling others
 *   out.</li>
 * </ul>
 * Send the {@code "resumption-2026-10-08"} flag via {@code ChatRequest#betas}.
 * <p>
 * To resume: append the paused response's {@code content} (the complete blocks only,
 * never {@code incomplete_content}) to one assistant message at the end of
 * {@code messages}, set {@link #resume(String)}, and send the request again unchanged
 * apart from {@code max_tokens}, {@code stream}, {@code server_timeout_minutes},
 * {@code service_tier}, {@code thread}, {@code cache_control}, {@code thinking.block_binding},
 * the authorization tokens in {@code mcp_servers} and the latest {@code container} ID. Any
 * other difference — key order in {@code tools} and {@code output_config} included — is
 * rejected with {@code resumption_request_changed}. The token expires after 24 hours and
 * each resuming request is billed, with the earlier output counted as input.
 *
 * @author vacuity
 * @since 2.8.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class Resumption {

    /** Request: turn Resumable Messages on. */
    public static final String TYPE_ENABLED = "enabled";
    /** Response: a token you can send back. */
    public static final String TYPE_AVAILABLE = "available";
    /** Response: the stop has no token; continue as the troubleshooting guide describes. */
    public static final String TYPE_UNAVAILABLE = "unavailable";
    /** Response, at a refusal: a token for retrying the turn on another model within 5 minutes. */
    public static final String TYPE_AVAILABLE_ON_OTHER_MODEL = "available_on_other_model";

    private String type;

    /** Opaque; send it back unchanged. It grows with the incomplete block. */
    private String token;

    /** First request of a turn: {@code {"type":"enabled"}}, no token. */
    public static Resumption enabled() {
        return new Resumption(TYPE_ENABLED, null);
    }

    /** Resuming request: {@code {"type":"enabled","token":token}}. */
    public static Resumption resume(String token) {
        return new Resumption(TYPE_ENABLED, token);
    }

    /** True only for type {@code "available"} with a token. */
    @JsonIgnore
    public boolean isAvailable() {
        return TYPE_AVAILABLE.equals(type) && token != null;
    }
}
