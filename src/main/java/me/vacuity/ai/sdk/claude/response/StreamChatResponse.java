package me.vacuity.ai.sdk.claude.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import me.vacuity.ai.sdk.claude.entity.ChatMessageContent;
import me.vacuity.ai.sdk.claude.entity.ResponseStartMessage;
import me.vacuity.ai.sdk.claude.entity.Usage;
import me.vacuity.ai.sdk.claude.error.ChatResponseError;

/**
 * @description:
 * @author: vacuity
 * @create: 2024-03-06 10:17
 **/


@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class StreamChatResponse {


    private Integer index;
    
    private String type;

    private ResponseStartMessage message;

    private ChatMessageContent delta;
    
    @JsonProperty("content_block")
    private ChatMessageContent contentBlock;

    private ChatResponseError.ChatResponseErrorDetail error;

    private Usage usage;

    /**
     * Resumable Messages (beta), on content_block_stop: true when the block is incomplete.
     * Leave that block out of the content you send back; a stream does not fill
     * incomplete_content.
     * @since 2.8.0
     */
    private Boolean incomplete;

    /**
     * Resumable Messages (beta), on content_block_delta: true when a paused response
     * already returned this output. A resuming stream sends the incomplete block again from
     * its start; build the block from every delta, but skip replayed ones in a display.
     * @since 2.8.0
     */
    private Boolean replayed;
}
