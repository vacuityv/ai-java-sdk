package me.vacuity.ai.sdk.claude.entity;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Extra detail about why generation stopped. Without Resumable Messages it is
 * populated only when stop_reason is "refusal". With Resumable Messages enabled
 * (beta "resumption-2026-10-08") every response carries it, and {@link #resumption}
 * says whether the turn can be resumed.
 *
 * @author: vacuity
 * @create: 2026-08-10
 **/
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class StopDetails {

    /**
     * Mirrors the stop reason: "refusal", or with Resumable Messages also
     * "max_tokens", "server_timeout", "pause_turn" and the others.
     */
    private String type;

    /**
     * The policy category that declined the request, e.g. "cyber", "bio",
     * "reasoning_extraction". An open set — may also be null.
     */
    private String category;

    /**
     * Human-readable explanation. Not guaranteed to be present.
     */
    private String explanation;

    /**
     * Resumable Messages (beta): {@code {"type":"available","token":"..."}} when the
     * turn can be resumed. Absent at stops such as end_turn or tool_use.
     * See {@link Resumption}.
     * @since 2.8.0
     */
    private Resumption resumption;
}
