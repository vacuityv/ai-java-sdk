package me.vacuity.ai.sdk.claude.error;

import lombok.Data;

/**
 * @description:
 * @author: vacuity
 * @create: 2024-03-06 10:46
 **/


@Data
public class ChatResponseError {

    private String type;

    private ChatResponseErrorDetail error;

    /** The request ID, for support. @since 2.8.0 */
    @com.fasterxml.jackson.annotation.JsonProperty("request_id")
    private String requestId;

    @Data
    public static class ChatResponseErrorDetail {

        private String type;

        private String message;

        /**
         * Machine-readable detail, e.g. {@code {"error_code":"resumption_token_invalid"}}
         * for a Resumable Messages error. Null when the API sends none.
         * @since 2.8.0
         */
        private ErrorDetails details;
    }

    /** @since 2.8.0 */
    @Data
    public static class ErrorDetails {
        /**
         * E.g. "resumption_request_changed", "resumption_token_invalid",
         * "resumption_token_unusable", "resumption_token_required", or a "thread_" code.
         */
        @com.fasterxml.jackson.annotation.JsonProperty("error_code")
        private String errorCode;
    }
}
