package me.vacuity.ai.sdk.test.unit;

import me.vacuity.ai.sdk.gemini.GeminiClient;
import me.vacuity.ai.sdk.gemini.decision.constant.DecisionConstant;
import me.vacuity.ai.sdk.gemini.decision.entity.ModalityTokenCount;
import me.vacuity.ai.sdk.gemini.decision.request.DecisionInput;
import me.vacuity.ai.sdk.gemini.decision.request.DecisionProcessing;
import me.vacuity.ai.sdk.gemini.decision.request.DecisionQuestion;
import me.vacuity.ai.sdk.gemini.decision.request.DecisionRequest;
import me.vacuity.ai.sdk.gemini.decision.response.Decision;
import me.vacuity.ai.sdk.gemini.decision.response.DecisionAnswer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Decisions API against the real Gemini endpoint. Skipped unless
 * GEMINI_API_KEY is set.
 * <p>
 * This is where the two documentation gaps are pinned: that an input block
 * needs a {@code type} the official field tables omit, and that a yes/no
 * question's {@code criteria} is honoured even though the page's own table
 * says it is unused. Both were established here, not read off the page.
 *
 * @author vacuity
 */
@EnabledIfEnvironmentVariable(named = "GEMINI_API_KEY", matches = ".+")
public class GeminiDecisionLiveSmokeTest {

    private static final String MODEL = "gemini-decision-1";

    private static final String INPUT = "The server returned HTTP 500 on 40% of requests "
            + "for the last 10 minutes. Error logs show connection pool exhaustion.";

    private GeminiClient client() {
        return new GeminiClient(System.getenv("GEMINI_API_KEY"), Duration.ofSeconds(120));
    }

    /**
     * All three question types in one call, which is also the cheapest way to
     * check them: questions share the input and are billed once for it.
     */
    @Test
    public void allThreeQuestionTypesAnswerInOneCall() {
        Map<String, String> causes = new LinkedHashMap<>();
        causes.put("pool", "database connection pool exhaustion");
        causes.put("deploy", "a bad deployment");
        causes.put("network", "a network partition");

        Map<String, DecisionQuestion> questions = new LinkedHashMap<>();
        questions.put("is_outage", DecisionQuestion.noul("Is this an active production outage?"));
        questions.put("root_cause", DecisionQuestion.choice(
                "What is the most likely root cause?", causes));
        questions.put("severity", DecisionQuestion.score("How severe is this?",
                Arrays.asList("negligible", "minor", "moderate", "major", "critical")));

        Decision decision = client().createDecision(DecisionRequest.builder()
                .model(MODEL).input(INPUT).questions(questions).build());

        DecisionAnswer outage = decision.answer("is_outage");
        assertNotNull(outage, "every question id must come back");
        assertNotNull(outage.getNoul(), "a noul answer must carry its probability");
        assertTrue(outage.getNoul() > 0.5,
                "connection pool exhaustion with 40% 500s reads as an outage; got "
                        + outage.getNoul());

        DecisionAnswer cause = decision.answer("root_cause");
        assertEquals("pool", cause.getChoice(),
                "the input names pool exhaustion outright; got " + cause.getChoice()
                        + " with " + cause.getProbabilities());
        assertEquals(3, cause.getProbabilities().size(),
                "the distribution must cover every option");

        DecisionAnswer severity = decision.answer("severity");
        assertNotNull(severity.getScore());
        assertNotNull(severity.getLegend(), "a score answer must carry its legend");
        assertEquals(5, severity.getLegend().size());

        // only input is billed, and the modality breakdown must arrive
        assertEquals(0, decision.getUsage().getTotalOutputTokens(),
                "this endpoint generates no text");
        assertTrue(decision.getUsage().getTotalInputTokens() > 0);
        assertEquals("text",
                decision.getUsage().getInputTokensByModality().get(0).getModality());
    }

    /**
     * An image block, which is the case that proves {@code type} really is
     * required and really is what the SDK sends — the official page's field
     * table for an image block does not mention it.
     */
    @Test
    public void anImageBlockIsAcceptedAndCountedAsItsOwnModality() throws Exception {
        Decision decision = client().createDecision(DecisionRequest.builder()
                .model(MODEL)
                .input(Arrays.asList(
                        DecisionInput.text("Screenshot from monitoring:"),
                        DecisionInput.image(redAlertPng(), "image/png")))
                .questions(Collections.singletonMap("what", DecisionQuestion.choice(
                        "What does the input show?", alertOptions())))
                .build());

        assertEquals("alert", decision.answer("what").getChoice(),
                "got " + decision.answer("what").getChoice()
                        + " with " + decision.answer("what").getProbabilities());

        boolean sawImage = false;
        for (me.vacuity.ai.sdk.gemini.decision.entity.ModalityTokenCount m
                : decision.getUsage().getInputTokensByModality()) {
            if ("image".equals(m.getModality())) {
                sawImage = true;
                assertTrue(m.getTokens() > 0);
            }
        }
        assertTrue(sawImage, "the image must be billed under its own modality: "
                + decision.getUsage().getInputTokensByModality());
    }

    /**
     * The page's field table says a yes/no question does not use criteria; its
     * examples pass one. The examples win — the criteria is billed and it
     * moves the answer, so the SDK offers the three-argument factory.
     */
    @Test
    public void noulCriteriaIsBilledAndActedOn() {
        Decision without = client().createDecision(DecisionRequest.builder()
                .model(MODEL).input(INPUT)
                .questions(Collections.singletonMap("q",
                        DecisionQuestion.noul("Is this an active production outage?")))
                .build());

        Decision with = client().createDecision(DecisionRequest.builder()
                .model(MODEL).input(INPUT)
                .questions(Collections.singletonMap("q", DecisionQuestion.noul(
                        "Is this an active production outage?",
                        "yes, an active outage", "no, not an outage")))
                .build());

        assertTrue(with.getUsage().getTotalInputTokens()
                        > without.getUsage().getTotalInputTokens(),
                "the criteria must reach the wire and be billed: "
                        + without.getUsage().getTotalInputTokens() + " -> "
                        + with.getUsage().getTotalInputTokens());
        assertNotNull(with.answer("q").getNoul());
    }

    /**
     * An unknown resolution is the server's complaint, which is why the SDK
     * keeps no enum of its own.
     */
    @Test
    public void anUnknownResolutionIsRejectedByTheServer() throws Exception {
        String png = redAlertPng();

        me.vacuity.ai.sdk.common.VacSdkException e =
                org.junit.jupiter.api.Assertions.assertThrows(
                        me.vacuity.ai.sdk.common.VacSdkException.class,
                        () -> client().createDecision(DecisionRequest.builder()
                                .model(MODEL)
                                .input(DecisionInput.image(png, "image/png", "bogus"))
                                .questions(Collections.singletonMap("what",
                                        DecisionQuestion.choice("What is it?",
                                                alertOptions())))
                                .build()));

        assertTrue(e.getMessage().contains("low"),
                "the server should list the accepted resolutions: " + e.getMessage());
    }

    // ------------------------------------------------------------- 文档 processing(2.7.0)

    /** Only page 3 of {@link #threePagePdf()} mentions BANANA. */
    private Decision askAboutBanana(DecisionProcessing processing) throws Exception {
        String pdf = threePagePdf();
        return client().createDecision(DecisionRequest.builder()
                .model(MODEL)
                .input(Collections.singletonList(processing == null
                        ? DecisionInput.document(pdf)
                        : DecisionInput.document(pdf, processing)))
                .questions(Collections.singletonMap("banana",
                        DecisionQuestion.noul("Does the document mention the word BANANA?")))
                .build());
    }

    /** The page range must reach the server and change what is read. */
    @Test
    public void aPageRangeLimitsWhatIsRead() throws Exception {
        String both[] = {DecisionConstant.CONTENT_LAYER_PAGE_IMAGE,
                DecisionConstant.CONTENT_LAYER_PAGE_TEXT};
        double withoutPage3 = askAboutBanana(DecisionProcessing.pages(1, 2, both))
                .answer("banana").getNoul();
        double page3Only = askAboutBanana(DecisionProcessing.pages(3, 3, both))
                .answer("banana").getNoul();

        assertTrue(withoutPage3 < 0.5, "pages 1-2 never mention it; P(yes)=" + withoutPage3);
        assertTrue(page3Only > 0.5, "page 3 does; P(yes)=" + page3Only);
    }

    /** page_text alone sends no page images, so nothing is billed as image. */
    @Test
    public void pageTextAloneSendsNoImageTokens() throws Exception {
        Map<String, Integer> full = byModality(askAboutBanana(null));
        Map<String, Integer> textOnly = byModality(askAboutBanana(
                DecisionProcessing.layers(DecisionConstant.CONTENT_LAYER_PAGE_TEXT)));

        assertTrue(full.containsKey("image"), "by default the pages go as images: " + full);
        assertTrue(!textOnly.containsKey("image"), "page_text only: " + textOnly);
    }

    /**
     * The trap the javadoc warns about: once processing is set, the default
     * layer is page_image alone. A page range with no layers is billed exactly
     * like page_image only, so the extracted text is gone.
     */
    @Test
    public void aPageRangeWithoutLayersSendsImagesOnly() throws Exception {
        Map<String, Integer> rangeOnly = byModality(askAboutBanana(DecisionProcessing.pages(1, 3)));
        Map<String, Integer> imageOnly = byModality(askAboutBanana(
                DecisionProcessing.layers(DecisionConstant.CONTENT_LAYER_PAGE_IMAGE)));

        assertEquals(imageOnly, rangeOnly);
    }

    /**
     * Public YouTube URLs work on video blocks. The docs said otherwise when
     * 2.5.0 shipped; this pins the current behaviour so a reversal shows up.
     * The video is 19 seconds, about 2,000 input tokens.
     */
    @Test
    public void aYouTubeUrlIsAcceptedOnAVideoBlock() {
        Decision decision = client().createDecision(DecisionRequest.builder()
                .model(MODEL)
                .input(Collections.singletonList(DecisionInput.uri(DecisionConstant.INPUT_VIDEO,
                        "https://www.youtube.com/watch?v=jNQXAC9IVRw", "video/mp4")))
                .questions(Collections.singletonMap("zoo",
                        DecisionQuestion.noul("Does the video show a person standing in front of elephants?")))
                .build());

        assertNotNull(decision.answer("zoo").getNoul());
        assertTrue(byModality(decision).containsKey("audio"),
                "the video's soundtrack is read too: " + byModality(decision));
    }

    /**
     * The other trap the javadoc warns about: a start page past the end is not
     * an error. The slice is empty, the call succeeds, and nothing of the
     * document is billed — the model answered without it.
     */
    @Test
    public void aStartPagePastTheEndSucceedsWithoutTheDocument() throws Exception {
        Map<String, Integer> pastEnd = byModality(askAboutBanana(DecisionProcessing.pages(10, null)));

        assertTrue(!pastEnd.containsKey("image"), "no page was read: " + pastEnd);
    }

    private static Map<String, Integer> byModality(Decision decision) {
        Map<String, Integer> m = new TreeMap<>();
        for (ModalityTokenCount c : decision.getUsage().getInputTokensByModality()) {
            m.put(c.getModality(), c.getTokens());
        }
        return m;
    }

    /** A three-page text PDF built by hand, so the test needs no fixture. */
    private static String threePagePdf() {
        String[] pages = {"Page one. Quarterly report: revenue was flat.",
                "Page two. Costs went down slightly.",
                "Page three. The secret code word is BANANA."};
        List<String> objs = new java.util.ArrayList<>();
        objs.add("<< /Type /Catalog /Pages 2 0 R >>");
        objs.add(null);
        objs.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>");
        StringBuilder kids = new StringBuilder();
        for (String text : pages) {
            String stream = "BT /F1 18 Tf 72 700 Td (" + text + ") Tj ET";
            objs.add("<< /Length " + stream.length() + " >>\nstream\n" + stream + "\nendstream");
            int contents = objs.size();
            objs.add("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] "
                    + "/Resources << /Font << /F1 3 0 R >> >> /Contents " + contents + " 0 R >>");
            kids.append(objs.size()).append(" 0 R ");
        }
        objs.set(1, "<< /Type /Pages /Kids [" + kids.toString().trim() + "] /Count " + pages.length + " >>");
        StringBuilder pdf = new StringBuilder("%PDF-1.4\n");
        List<Integer> offsets = new java.util.ArrayList<>();
        for (int i = 0; i < objs.size(); i++) {
            offsets.add(pdf.length());
            pdf.append(i + 1).append(" 0 obj\n").append(objs.get(i)).append("\nendobj\n");
        }
        int xref = pdf.length();
        pdf.append("xref\n0 ").append(objs.size() + 1).append("\n0000000000 65535 f \n");
        for (int off : offsets) {
            pdf.append(String.format("%010d 00000 n \n", off));
        }
        pdf.append("trailer\n<< /Size ").append(objs.size() + 1).append(" /Root 1 0 R >>\nstartxref\n")
                .append(xref).append("\n%%EOF\n");
        return Base64.getEncoder().encodeToString(pdf.toString().getBytes(StandardCharsets.US_ASCII));
    }

    private static Map<String, String> alertOptions() {
        Map<String, String> options = new LinkedHashMap<>();
        options.put("alert", "a warning or alert graphic");
        options.put("cat", "a cat");
        options.put("chart", "a data chart");
        return options;
    }

    /** A small red-bordered image, so the test needs no fixture on disk. */
    private static String redAlertPng() throws Exception {
        BufferedImage img = new BufferedImage(320, 240, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(250, 250, 245));
        g.fillRect(0, 0, 320, 240);
        g.setColor(new Color(200, 30, 30));
        g.setStroke(new BasicStroke(8f));
        g.drawRect(40, 40, 240, 160);
        g.drawString("CRITICAL ALERT", 95, 125);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }
}
