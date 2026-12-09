package me.vacuity.ai.sdk.gemini.decision.request;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import me.vacuity.ai.sdk.gemini.decision.constant.DecisionConstant;

import java.util.Arrays;
import java.util.List;

/**
 * How a document block is read: which pages, and which layers of each page.
 * Set on {@code DecisionInput.processing}. Every field is optional except
 * {@code type}.
 * <p>
 * <strong>Setting this at all switches the default layer to the page image
 * only.</strong> Without {@code processing} a PDF is sent as both the rendered
 * page images and its extracted text; with {@code processing} but no
 * {@code contentLayers}, only the images go. So slicing pages with
 * {@link #pages(Integer, Integer)} silently drops the text layer — pass the
 * layers you want, e.g.
 * {@code pages(3, 7, DecisionConstant.CONTENT_LAYER_PAGE_IMAGE,
 * DecisionConstant.CONTENT_LAYER_PAGE_TEXT)}.
 * Measured on a three-page PDF, 2026-12-09: no processing, text=233 image=1560;
 * pages 1–3 with no layers, text=141 image=1560 (identical to page_image only);
 * page_text only, text=161 and no image tokens.
 * <p>
 * The layer and type values are not validated here; the server rejects unknown
 * ones and lists what it accepts ({@code Supported values: 'page_image',
 * 'page_text'}). All of the above measured 2026-12-09.
 *
 * @author vacuity
 * @since 2.7.0
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class DecisionProcessing {

    /**
     * Required: "static". The Decisions page's field table does not mention
     * it; leaving it out answers
     * {@code The 'type' parameter is required at 'input[0].processing'}.
     */
    private String type;

    @JsonProperty("page_options")
    private PageOptions pageOptions;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class PageOptions {

        /**
         * First page, 1-indexed, inclusive. Defaults to 1 when only
         * {@code endPage} is set. 0 or less is rejected.
         * <p>
         * <strong>Past the end of the file is not an error.</strong> The slice
         * is empty and the call still succeeds, answering without the document:
         * measured, a question the document answers yes to came back
         * P(yes)=0.43 with only the question's text tokens billed. Check the
         * page count yourself, or look for the missing "image" / document text
         * in {@code usage}.
         */
        @JsonProperty("start_page")
        private Integer startPage;

        /**
         * Last page, 1-indexed, inclusive. Defaults to the last page when only
         * {@code startPage} is set, and clamps to the end of the file. Less
         * than {@code startPage} is rejected.
         */
        @JsonProperty("end_page")
        private Integer endPage;

        /**
         * "page_image", "page_text", or both. Defaults to page_image alone —
         * see the class note.
         */
        @JsonProperty("content_layers")
        private List<String> contentLayers;
    }

    /**
     * A page range, either end may be null. With no layers given only the page
     * images are sent; see the class note.
     */
    public static DecisionProcessing pages(Integer startPage, Integer endPage, String... contentLayers) {
        return of(startPage, endPage, contentLayers);
    }

    /** The whole document, restricted to the given layers. */
    public static DecisionProcessing layers(String... contentLayers) {
        return of(null, null, contentLayers);
    }

    private static DecisionProcessing of(Integer startPage, Integer endPage, String... contentLayers) {
        return DecisionProcessing.builder()
                .type(DecisionConstant.PROCESSING_STATIC)
                .pageOptions(PageOptions.builder()
                        .startPage(startPage)
                        .endPage(endPage)
                        .contentLayers(contentLayers == null || contentLayers.length == 0
                                ? null : Arrays.asList(contentLayers))
                        .build())
                .build();
    }
}
