[[中文]](https://github.com/vacuityv/ai-java-sdk/tree/develop) [[English]](https://github.com/vacuityv/ai-java-sdk/blob/develop/README-eng.md)

# AI-Java-Sdk

> Welcome to experience the interactive website connecting individuals with major AI
> vendors: [AI-CHAT](https://chat.vacuity.me/)

This is a Java SDK created for utilizing APIs provided by various AI companies. It currently supports Anthropic Claude,
Google Gemini and OpenAI, along with OpenAI-compatible vendors such as xAI Grok and DeepSeek.

It targets Java 8 and builds on JDK 8 through 23.

## Supported Claude APIs

- [Chat (support function)](https://docs.anthropic.com/claude/reference/messages_post)
- [Streaming Chat (support function)](https://docs.anthropic.com/claude/reference/messages-streaming)
- Tool choice (`tool_choice`: force a named tool / force any tool / disable tools / disable parallel calls)
- [Prompt caching](https://platform.claude.com/docs/en/build-with-claude/prompt-caching) (breakpoints can be placed on
  the system prompt, message content blocks and tool definitions)
- [Adaptive thinking and effort](https://platform.claude.com/docs/en/build-with-claude/adaptive-thinking)
- [Structured outputs](https://platform.claude.com/docs/en/build-with-claude/structured-outputs) (`output_config.format`)
- Refusal details (`stop_details`), task budgets, context editing, MCP servers, fast mode and more
- Per-request `anthropic-beta` header
- Thinking block prefix validation (`block_binding`) and the thinking-token breakdown (`output_tokens_details`)
- [Resumable Messages](https://platform.claude.com/docs/en/build-with-claude/resumption) (beta, from 2.8.0)

## Supported Google Gemini

- [Chat (support function)](https://ai.google.dev/tutorials/rest_quickstart)
- [Streaming Chat (support function)](https://ai.google.dev/tutorials/rest_quickstart)
- [Veo video generation](https://ai.google.dev/gemini-api/docs/video)
- Built-in tools alongside function declarations (`toolConfig.includeServerSideToolInvocations`)
- [Decisions API](https://aistudio.google.com/docs/decisions-api) (structured judgements, `gemini-decision-1` only)
- Structured output (`responseSchema` / `responseJsonSchema`), `imageConfig`, `speechConfig`, context caching (`cachedContent`)

## Supported openAI

> Support function calls, please refer to OpenaiTest (a large part of the function implementation is based
> on https://github.com/TheoKanning/openai-java).

- [Chat (support function)](https://platform.openai.com/docs/api-reference/chat/create)
- [Streaming Chat (support function)](https://platform.openai.com/docs/api-reference/chat/streaming)
- [Responses API (include stream)](https://developers.openai.com/api/reference/responses/overview)
- [File](https://platform.openai.com/docs/api-reference/files)
- [Assistant (include stream)](https://platform.openai.com/docs/api-reference/assistants)
- [Image](https://platform.openai.com/docs/api-reference/images) (generate / edit / variation, **generate and edit support streaming**)
- [Batch](https://platform.openai.com/docs/api-reference/batch)
- [Realtime session](https://platform.openai.com/docs/api-reference/realtime-sessions)
- [Video (Sora)](https://platform.openai.com/docs/api-reference/videos)
- [Decisions API](https://developers.openai.com/api/docs/guides/decisions) (structured judgements, gpt-6-luna only)

## Importing

### Maven

```xml
<dependency>
    <groupId>me.vacuity.ai.sdk</groupId>
    <artifactId>ai-java-sdk</artifactId>
    <version>${version}</version>       
</dependency>
```

You can get the version here：[Maven Central](https://central.sonatype.com/artifact/me.vacuity.ai.sdk/ai-java-sdk)

## Usage

For regular chat:

```java

@Test
public void chat() {
    ClaudeClient client = new ClaudeClient(API_KEY);
    List<ChatMessage> messages = new ArrayList<>();
    messages.add(new ChatMessage("user", "introduce yourself pls"));
    ChatRequest request = ChatRequest.builder()
            .model("claude-opus-5")
            .messages(messages)
            .maxTokens(1024)
            .build();
    try {
        ChatResponse response = client.chat(request);
        System.out.println(response);
    } catch (VacSdkException e) {
        // detail carries the raw server error object; for Claude it is a ChatResponseError
        if (e.getDetail() instanceof ChatResponseError) {
            ChatResponseError detail = (ChatResponseError) e.getDetail();
            System.out.println(detail.getError().getMessage());
        }
    }
}
```

For streaming chat:

```java

@Test
public void streamChat() {
    ClaudeClient client = new ClaudeClient(API_KEY);
    List<ChatMessage> messages = new ArrayList<>();
    messages.add(new ChatMessage("user", "Why did Lu Xun hit Zhou Shuren"));
    ChatRequest request = ChatRequest.builder()
            .model("claude-opus-5")
            .messages(messages)
            .maxTokens(1024)
            .build();
    Flowable<StreamChatResponse> response = client.streamChat(request);
    response.doOnNext(s -> {
        if ("content_block_delta".equals(s.getType())) {
            ChatMessageContent content = s.getDelta();
            System.out.print(content.getText());
        } else if ("error".equals(s.getType())) {
            System.out.println(s.getError().getMessage());
        }
    }).blockingSubscribe();
}
```

### Forcing a specific tool

```java
ChatRequest request = ChatRequest.builder()
        .model("claude-opus-5")
        .messages(messages)
        .maxTokens(1024)
        .tools(tools)
        .toolChoice(ToolChoice.tool("get_weather"))
        .build();
```

`ToolChoice` also provides `auto()` (the default — the model decides), `any()` (the model must call some tool) and
`none()` (tools are disabled). Call `setDisableParallelToolUse(true)` to allow at most one tool call per turn.

### Prompt caching

Cache reads cost roughly 0.1x the base input price. Put stable content (system prompt, tool definitions) first with a
cache breakpoint, and anything that changes per request after it.

```java
ChatMessageContent system = new ChatMessageContent();
system.setType("text");
system.setText(longSystemPrompt);
system.setCacheControl(CacheControl.ephemeral("1h"));   // or ephemeral() for the default 5m

ChatRequest request = ChatRequest.builder()
        .model("claude-opus-5")
        .system(Collections.singletonList(system))
        .messages(messages)
        .maxTokens(1024)
        .build();

ChatResponse response = client.chat(request);
// Verify the cache is actually hit. If this stays 0 across identical requests,
// something in the prefix is changing.
System.out.println(response.getUsage().getCacheReadInputTokens());
```

Breakpoints can also be set on `ChatMessageContent` (message content blocks), `ChatFunction` (tool definitions), or on
`ChatRequest` itself (applied to the last cacheable block automatically).

### Thinking and effort

```java
ChatRequest request = ChatRequest.builder()
        .model("claude-opus-5")
        .messages(messages)
        .maxTokens(8192)
        .thinking(Thinking.adaptive())                                // the model decides how much to think
        .outputConfig(OutputConfig.builder().effort("high").build())   // low / medium / high / xhigh / max
        .build();
```

Use `Thinking.adaptive("summarized")` to ask for a reasoning summary. The default is `"omitted"`, which still returns
thinking blocks but with empty text. Whether a summary is produced is decided server-side and is not guaranteed.

`Thinking.budgetTokens` is deprecated: it returns a 400 on Opus 4.7 and later, Opus 5, Sonnet 5 and others — use
`effort` instead. The same applies to `temperature` / `topP` / `topK`, which those models no longer accept.

### Using beta features

```java
ChatRequest request = ChatRequest.builder()
        .model("claude-opus-5")
        .messages(messages)
        .maxTokens(1024)
        .betas(Arrays.asList("context-management-2025-06-27"))
        .build();
```

Multiple flags are joined with commas into the `anthropic-beta` header. Leaving `betas` unset keeps the previous
default behaviour.

### Claude per-message effort (2.4.0, beta)

Change effort mid-conversation **without breaking the cached prefix** — which is the whole point of it over a top-level `output_config.effort` change: a per-message change leaves everything before it untouched so the cache still matches, while a top-level change restarts the cache.

```java
ChatRequest request = ChatRequest.builder()
        .model("claude-opus-5-5")
        .maxTokens(1024)
        .outputConfig(OutputConfig.builder().effort("high").build())   // leave the top level alone
        .betas(Arrays.asList("mid-conversation-output-config-2026-07-01"))
        .messages(Arrays.asList(
                new ChatMessage("user", "..."),
                new ChatMessage("assistant", "..."),
                ChatMessage.effortOnly("low"),      // drops to low from here on
                new ChatMessage("user", "...")))
        .build();
```

`ChatMessage.effortOnly(effort)` produces exactly the documented shape: `{"role":"system","content":[],"output_config":{"effort":"low"}}`. `content` **must be an empty array**, and `output_config` is a sibling of `role` and `content`. The field is also settable directly: `.outputConfig(SystemMessageOutputConfig.effort("xhigh"))`.

**When it takes effect**: placed directly after a `user` turn with new input, that turn's reply already uses the new level. Anywhere else — between an `assistant` turn and the next `user` turn, say — it starts at the next `user` turn with new input. **A `user` turn holding only `tool_result` blocks does not count as new input.** The level then holds until another message changes it.

**Placement**: an effort-only message renders nothing, so it is exempt from the placement rules and is accepted anywhere in `messages`, first entry included (verified live). A system message carrying text is not exempt, and if an effort-only message sits next to one that does carry content, both are judged by those rules.

**What returns 400** (all verified live):

| Case | Server error |
|---|---|
| Beta flag missing | `messages.N.output_config: Extra inputs are not permitted` |
| Unsupported model | `output_config.effort requires a model that supports per-turn effort; this model does not` |
| Sent with `clear_at` | `output_config is not permitted on a turn-scoped system message` |
| `effort` set to `"adaptive"` | `Input should be 'low', 'medium', 'high', 'xhigh' or 'max'` — `adaptive` is a thinking type, not an effort level |

**Supported models**: `claude-fable-5-2`, `claude-mythos-5-2`, `claude-fable-5-1`, `claude-mythos-5-1`, `claude-opus-5-5`, `claude-opus-5`, `claude-sonnet-5-5`, `claude-haiku-5-5`. The SDK keeps no model allowlist of its own — an unsupported model is the server's complaint, so a newly supported model needs no SDK release.

Two further rejections come from the thinking mode rather than the model: Claude Sonnet 5.5 with `thinking.type` `between_tools`, and Claude Haiku 5.5 with `disabled`, cannot change effort mid-conversation.

**Caution**: on models with preserved thinking, moving or removing this message after the fact invalidates the thinking blocks in every later `assistant` turn — append it, do not rewrite history around it.


### Streaming image generation

Generating an image usually takes tens of seconds. Streaming delivers partial images before the final one — measured here at roughly 5 seconds earlier for the first viewable image.

```java
CreateImageRequest request = CreateImageRequest.builder()
        .model("gpt-image-2.6-sunburst") // streaming is gpt-image only; dall-e does not support it
        .prompt("a simple orange fox, flat vector style")
        .size("1024x1024")
        .partialImages(2)              // upper bound on partial images, 0-3
        .build();

client.streamCreateImage(request).blockingSubscribe(event -> {
    if (event.isCompleted()) {
        save(event.getB64Json());                 // the final image
        log(event.getUsage().getTotalTokens());   // usage only appears on the completed event
    } else {
        preview(event.getB64Json());              // a partial image
    }
});
```

Editing streams too:

```java
client.streamEditImage(request, imageFile, maskFile)
```

**Every event carries a complete, standalone image rather than an incremental chunk.** This is the opposite of text streaming: replace the whole image (swap the `img` src) instead of appending.

Three things to watch:

- `partialImages` is an upper bound, not a guarantee — the server may send one or none, so don't assume a count
- `usage` is only present on the completed event; it is null on partials
- The payload is large: one low-quality 1024x1024 generation totalled about 3.6MB of base64 across its events

The streaming methods need the internal OkHttpClient, so they **cannot be used with the `new OpenaiClient(OpenaiApi)` constructor** — that throws `IllegalStateException`.

> `gpt-image-1` has been retired upstream — it now answers `The model 'gpt-image-1' does not exist.` — so the examples pin `gpt-image-2.6-sunburst`.

### GPT-Image-2.6: GIF, SVG and markup edits

`gpt-image-2.6-sunburst` and `gpt-image-2.6-flare` add two output formats and two new controls.

**Animated GIF**

```java
ImageResponse gif = client.createImage(CreateImageRequest.builder()
        .model("gpt-image-2.6-sunburst")
        .prompt("a small waving cartoon cat")
        .outputFormat("gif")
        .frameCount(4)                 // 2-16, default 9
        .frameDurationMs(150)          // min 20ms, no upper bound, default 200
        .complexity("low")             // low / medium / high, default high
        .size("512x512")
        .build());

gif.getOutputFormat();                 // "gif" — the server echoes the settings used
gif.getData().get(0).getGenerationId();
```

Frames are rendered as a single sprite sheet before being assembled, so `frameCount` and `size` are not independent: the sheet's longest edge must stay within 3840px. 4 frames at `1024x1024` is rejected (`No supported sheet fits 4 GIF frames`), while the same 4 frames at `512x512` are fine. Lower the size, not the frame count, when that error comes back.

**SVG**

```java
ImageResponse svg = client.createImage(CreateImageRequest.builder()
        .model("gpt-image-2.6-flare")
        .prompt("a flat icon of a bicycle")
        .outputFormat("svg")
        .svg(SvgOptions.model("gpt-6.1-terra"))   // required, 400 otherwise
        .build());

// b64_json holds base64-encoded SVG source text, not a bitmap
String source = new String(Base64.getDecoder()
        .decode(svg.getData().get(0).getB64Json()), StandardCharsets.UTF_8);

svg.getSvgUsage().getModel();          // "gpt-6.1-terra"
svg.getSvgUsage().getTotalTokens();    // billed at the authoring model's own rates
svg.getUsage().getTotalTokens();       // a separate bill — do not add the two together
```

Omitting `svg.model` returns `missing_required_parameter`. SVG is generations-only and requires `n` = 1.

**Markup edits**

`markup` is a PNG matching the input image's dimensions and containing transparent pixels, used to circle the region to change — more flexible than `mask`. It lives on the request object rather than as another method parameter, so the existing `editImage` overloads keep their signatures.

```java
client.editImage(EditImageRequest.builder()
        .model("gpt-image-2.6-sunburst")
        .prompt("paint the circled area bright yellow")
        .markup(annotationPng)         // same size as the first input image, with transparency
        .complexity("low")
        .build(), sourceImage, (File) null);
```

`markup` and `mask` are mutually exclusive — the server returns `mutually_exclusive_parameters`, and the SDK throws `IllegalArgumentException` before spending the round trip.

**Also**

- `safetyIdentifier` is the newer name for `user`; both still work, may be sent together, and are echoed on the response
- The response now echoes `background` / `outputFormat` / `quality` / `size`, which is how to see what defaults the server picked
- `usage.outputTokensDetails` completes the image/text token split on the output side

> 2.1.0's docs gave `frameCount` as 2-64 and `frameDurationMs` as 20-2000ms. Both were wrong. Per the official reference and live testing: `frameCount` is **2-16** on both endpoints, and `frameDurationMs` has a minimum of 20 and **no upper bound** (the encoder rounds to 10ms and caps the encoded delay at 655350ms per frame; 5000 is accepted as sent). `complexity` also has no fixed default — omitting it uses the image model's own configured default.

### GIF edits (2.2.0)

Edits produce animated GIFs too, with the same framing fields:

```java
ImageResponse gif = client.editImage(EditImageRequest.builder()
        .model("gpt-image-2.6-sunburst")
        .prompt("make the shape pulse")
        .outputFormat("gif")
        .frameCount(4)
        .frameDurationMs(150)
        .quality("low")
        .size("512x512")
        .build(), sourceImage, (File) null);
```

That `512x512` is not interchangeable with a plain edit: a PNG edit at the same size is refused as `below the current minimum pixel budget`, because for GIF the budget is measured on the sprite sheet rather than one frame. GIF edits support neither `mask`, `stream`, `partialImages` nor `outputCompression`.

**SVG edits work as of 2.2.1.** They were refused outright until early November 2026 (`Invalid value: 'svg'. Supported values are: 'png', 'webp', and 'jpeg'.`) and now work on gpt-image-2.6 — a change the SDK's own live tests caught. Like SVG generation they need `svg.model` and `n=1` and rule out streaming; unlike it, a mask is accepted:

```java
ImageResponse svg = client.editImage(EditImageRequest.builder()
        .model("gpt-image-2.6-flare")
        .prompt("redraw this as a flat vector icon")
        .outputFormat("svg")
        .svg(SvgOptions.of("gpt-6.1-terra", "low"))
        .build(), sourceImage, (File) null);
```

### Reasoning for the SVG author model (2.2.0)

`svg.reasoning.effort` controls how hard the authoring model thinks, which is a different thing from `complexity` (which controls the reference image):

```java
ImageResponse svg = client.createImage(CreateImageRequest.builder()
        .model("gpt-image-2.6-flare")
        .prompt("a flat icon of a bicycle")
        .outputFormat("svg")
        .svg(SvgOptions.of("gpt-6.1-terra", "low"))   // model + reasoning.effort
        .build());
```

`effort` is one of `none`, `minimal`, `low`, `medium`, `high`, `xhigh`, `max`, and omitting it uses the author model's own default. It moves the bill: for one prompt, `svgUsage.reasoningTokens` measured 501-1226 with the effort unset and 57 at `low`.

### Editing an image the API already holds (2.2.0)

The edit endpoint also has a JSON form, where input images are **referenced** by `file_id` or URL instead of uploaded as bytes. When the same image is edited repeatedly, uploading once beats resending it every time — and the multipart form cannot do this at all.

```java
// upload once
OpenaiFile uploaded = client.uploadFile("vision", "/path/to/mug.png");

// then reference it by id, with no bytes on the wire
ImageResponse result = client.editImage(EditImageRequest.builder()
        .model("gpt-image-2.6-sunburst")
        .prompt("make the mug red")
        .images(Collections.singletonList(ImageReference.fileId(uploaded.getId())))
        .quality("low")
        .size("1024x1024")
        .build());
```

An `ImageReference` carries exactly one of `fileId(..)` or `imageUrl(..)` (a `data:image/png;base64,...` URL works, up to 20MB encoded). `images` holds up to 16. On this path the mask and markup layer are references too, not file fields:

```java
client.editImage(EditImageRequest.builder()
        .prompt("paint the circled area yellow")
        .images(Collections.singletonList(ImageReference.imageUrl(sourceDataUrl)))
        .markupReference(ImageReference.imageUrl(markupDataUrl))
        .build());
```

Streaming works as well. Note that edits emit `image_edit.*` events rather than `image_generation.*` — `isCompleted()` covers both:

```java
client.streamEditImage(request).blockingSubscribe(event -> { ... });
```

**The two paths do not mix.** `editImage(request)` sends JSON and cannot carry the `markup` file field; the overloads taking `java.io.File` send multipart and cannot carry `images` / `maskReference` / `markupReference`. Setting a field the chosen transport cannot send throws `IllegalArgumentException` rather than dropping it silently — silent dropping is how `moderation` stayed dead from 1.9.17 to 1.11.0.

### On client-side validation

The SDK fails fast in exactly two places: `svg` output without an `svg.model`, and a mask given together with a markup layer. Every other format restriction — GIF rules out streaming, SVG requires `n=1`, a transparent background rules out jpeg — is left to the server.

During 2.2.0 all of those were mirrored client-side and then removed. Mirroring a rule means the SDK keeps enforcing it after upstream relaxes it, and it costs the live tests their ability to notice that happening. Those rules are now pinned by `OpenaiImageLiveSmokeTest` against the live API instead: a failure there does not mean the SDK broke, it means the API changed.

### Thinking block validation in multi-turn Claude conversations

For accounts created on or after 2026-08-31, the API enforces a prefix check on thinking blocks by default: if you change the system prompt, the tools, or earlier messages, the block becomes invalid and the request returns a 400. Anthropic states that later models will enforce this for every account.

If your multi-turn code rebuilds history, you can degrade instead of failing:

```java
Thinking thinking = Thinking.adaptive();
thinking.setBlockBinding(BlockBinding.dropBlock());   // the default is error()

ChatRequest request = ChatRequest.builder()
        .model("claude-opus-5")
        .thinking(thinking)
        .betas(Arrays.asList("thinking-binding-controls-2026-08-01"))
        .messages(messages)
        .maxTokens(4096)
        .build();
```

Dropped blocks are listed in the response's `getInputTransformations()`. Separately, `usage.getOutputTokensDetails().getThinkingTokens()` reports how many of the billed output tokens went to internal reasoning.

### Decisions API (structured judgements)

`POST /v1/decisions` returns a typed choice with probabilities instead of free text — useful for classification, routing, and picking an agent's next step. Only **`gpt-6-luna`** supports it, and **only input tokens are billed** ($0.10/1M); output tokens and cache reads/writes are free.

```java
Decision decision = client.createDecision(DecisionRequest.builder()
        .model("gpt-6-luna")
        .input("The app crashes every time I open settings on iOS 18.")
        .questions(Arrays.asList(
                DecisionQuestion.predicate("is_bug", "Does this describe a defect?"),
                DecisionQuestion.choice("area", "Which area?", Arrays.asList(
                        DecisionQuestion.Choice.of("mobile", "iOS or Android client"),
                        DecisionQuestion.Choice.of("backend", "server side"))),
                DecisionQuestion.score("severity", "How severe?", Arrays.asList(
                        DecisionQuestion.Level.of("low", "cosmetic"),
                        DecisionQuestion.Level.of("medium", "degraded but usable"),
                        DecisionQuestion.Level.of("high", "unusable or data loss")))))
        .build());

DecisionAnswer area = decision.answer("area");
if (!area.isRefusal()) {
    System.out.println(area.getChoice() + " @ " + area.getConfidence());
}
```

The three question types:

| Type | Extra fields | Returns |
|---|---|---|
| `predicate` | none | `probability` that the statement holds |
| `choice` | `choices[]` | `choice` + `confidence` + the full distribution |
| `score` | `levels[]` (low to high) | `score` + `confidence` + per-level probabilities |

**`score` is a probability-weighted average of the level indexes, not a level index.** With low/medium/high, 1.94 means "almost certainly high, with slight hesitation". Compare it against a threshold directly — it carries more information than a single label. The order of `levels` is therefore load-bearing: pass them lowest to highest.

Things to watch:

- Check `isRefusal()` before reading any value field; on a refusal they are all null
- Independent questions can share one `questions` array; dependent decisions need separate requests
- Image input must be an inline base64 data URL — hosted http(s) URLs and `file_id` are rejected
- `usage` reports `output_tokens` and `reasoning_tokens`, but the docs state these are not billed

### Combining Gemini built-in tools with function declarations

On `gemini-4-carbon`, a request carrying both function declarations and `googleSearch` must enable `toolConfig.includeServerSideToolInvocations` or the API returns a 400:

> Please enable tool_config.include_server_side_tool_invocations to use Built-in tools with Function calling.

```java
ChatRequest request = ChatRequest.builder()
        .model("gemini-4-carbon")
        .contents(contents)
        .tools(Collections.singletonList(
                Tool.functionsWithGoogleSearch(functions)))   // declarations + built-in search
        .toolConfig(ToolConfig.includeServerSideToolInvocations())
        .build();
```

Use `Tool.googleSearch()` for search alone. When `toolConfig` is unset the field is omitted from the body entirely, so older models are unaffected.

**Enabling it adds two part types to the response:**

```java
for (ChatMessageContentPart part : candidate.getContent().getParts()) {
    if (part.getToolCall() != null) {
        // a tool the model ran server-side, e.g. GOOGLE_SEARCH_WEB with its queries
    } else if (part.getToolResponse() != null) {
        // that call's result
    }
}
```

Both part types **also carry `thoughtSignature`**. Gemini 3/4 expect the previous turn's model parts to be replayed verbatim, so `ChatMessageContentPart` now keeps a catch-all (`getExtra()`): fields the server returns but this SDK has not modelled are preserved and written back out unchanged instead of being silently dropped.

### Cache tokens on OpenAI-compatible chat completions (2.2.1 onwards)

`Usage` mirrors the fields each vendor documents, under that vendor's own wire name, with no normalising layer: hit counts come in two shapes, both are carried, and the SDK neither picks one for you nor does the arithmetic:

```java
Usage u = client.chat(request).getUsage();

u.getPromptTokensDetails().getCachedTokens();              // OpenAI / Bailian / DeepSeek
u.getPromptTokensDetails().getCacheWriteTokens();          // OpenAI, gpt-5.6 onwards
u.getPromptTokensDetails().getCacheCreationInputTokens();  // Bailian's write count
u.getPromptCacheHitTokens();                               // DeepSeek's flat shape
u.getPromptCacheMissTokens();
u.getCompletionTokensDetails().getReasoningTokens();
```

| Field | Used by | Verified against |
|---|---|---|
| `promptTokensDetails.cachedTokens` | OpenAI, Bailian, DeepSeek | all three vendors' docs + live OpenAI |
| `promptTokensDetails.cacheWriteTokens` | OpenAI, gpt-5.6 and later | live gpt-5.6-terra |
| `promptTokensDetails.cacheCreationInputTokens` | Alibaba Bailian compatible mode | Bailian docs (**not live-verified**) |
| `promptCacheHitTokens` / `promptCacheMissTokens` | DeepSeek's flat shape | DeepSeek docs + a real deepseek-v4-flash response (run by the Firefly maintainer, not reproduced here) |
| `completionTokensDetails` | `reasoningTokens` / `audioTokens` / `acceptedPredictionTokens` / `rejectedPredictionTokens` | live OpenAI |

**Containment follows each vendor's own docs and differs between them — bill by the one you are calling:**

- **OpenAI**: `promptTokens` **is** the total; `cachedTokens` and `cacheWriteTokens` are disjoint subsets of it. Measured on gpt-5.6-terra, same prompt twice, `promptTokens` 2655 both times:

  | | ordinary | cached | cacheWrite |
  |---|---|---|---|
  | first call (write) | 3 | 0 | 2652 |
  | second call (read) | 3 | 2652 | 0 |

  The three are priced differently, so a bill has three terms: `ordinary * inputRate + cacheWrite * inputRate * writeMultiplier + cached * inputRate * readMultiplier`. On gpt-5.6+ writes are 1.25x (2.5x for the 12-hour lifetime) and reads 0.1x (0.05x for Sol and Terra); earlier models carry no write charge.

- **DeepSeek**: its docs state `prompt_tokens = prompt_cache_hit_tokens + prompt_cache_miss_tokens`, and describe `cached_tokens` as "Same as `prompt_cache_hit_tokens`". Borne out by a real deepseek-v4-flash response: 1832 = 1664 hit + 168 miss, with 1664 in both shapes. DeepSeek has no write field.

- **Alibaba Bailian**: its docs describe `cached_tokens` as "a part of" `usage.prompt_tokens`. But **they do not state how `cache_creation_input_tokens` relates to `prompt_tokens`**, and the SDK does not guess — OpenAI's equivalent is a subset, but that is OpenAI's behaviour, not a documented fact about Bailian. Check it against your own traffic before billing on it. Bailian's published multipliers: explicit cache writes 1.25x and reads 0.1x; implicit writes 1.0x and reads 0.2x.

A field that is **not returned** reads as `null`, not `0` — "this model does not report it" and "it was zero this time" are different facts, and gpt-5.5 reports no write field at all.

**Streaming has to ask for usage.** Against OpenAI, without `streamOptions.includeUsage` **no chunk carries usage at all** — not even the last one. With it set, a separate usage-only chunk is emitted and every earlier chunk carries `usage: null`:

```java
ChatRequest request = ChatRequest.builder()
        .model("gpt-5.5").messages(messages)
        .streamOptions(StreamOptions.builder().includeUsage(true).build())
        .build();

client.streamChat(request).blockingSubscribe(chunk -> {
    if (chunk.getUsage() != null) bill(chunk.getUsage());   // only the last is non-null
});
```

DeepSeek instead documents usage riding on the last content chunk, with no separate usage-only chunk. Code that bills from a stream must handle both — test `getUsage() != null` rather than counting chunks.

### ⚠️ Claude's cache arithmetic is the opposite of OpenAI's

The easiest thing to get wrong when billing across vendors. The SDK does not reconcile it for you, so this difference is yours to handle:

| | How to get the total prompt tokens |
|---|---|
| OpenAI-compatible | `promptTokens` **is** the total; cache counts are subsets → **subtract** |
| Claude | `inputTokens` is the uncached **remainder** → **add** |

```java
// OpenAI-compatible: promptTokens is the total
openaiUsage.getPromptTokens();

// Claude: do NOT treat inputTokens as the total
claudeUsage.getInputTokens()
        + claudeUsage.getCacheCreationInputTokens()
        + claudeUsage.getCacheReadInputTokens();
```

Measured on claude-opus-5-5 with a ~4.8k-token system prompt under `cache_control`, same request twice:

| | inputTokens | cacheCreation | cacheRead | total |
|---|---|---|---|---|
| first call (write) | 13 | 4763 | 0 | 4776 |
| second call (read) | 13 | 0 | 4763 | 4776 |

**`inputTokens` was 13 both times.** Treating it as a total the way OpenAI's field works would bill this request for 13 tokens instead of 4776.

### Claude cache writes are priced by lifetime (2.3.0)

Claude's write rate depends on the TTL — **1.25x for 5 minutes, 2x for 1 hour** — so `cacheCreationInputTokens` on its own cannot be priced. 2.3.0 adds the split:

```java
claudeUsage.getCacheCreation().getEphemeral5mInputTokens();   // 1.25x
claudeUsage.getCacheCreation().getEphemeral1hInputTokens();   // 2x
```

The two add up to `cacheCreationInputTokens`. Reads run about 0.1x the base input rate (0.05x on Opus 5.5 and Sonnet 5.5, 0.025x on Fable / Mythos 5.1 and later) — rates vary by model, so check your own.

`inferenceGeo` and **`speed`** were added too. `speed` is billing-relevant (fast mode is priced at roughly 2x) and reports the speed that actually served the request, which can differ from the one asked for since a request may fall back to standard. Bill what it reports.

### Gemini Decisions API (structured judgements)

`POST v1beta/decisions` returns calibrated probabilities for the questions you define instead of free text. **Only input is billed** — it generates no output tokens at all, so `total_output_tokens` is always 0. Only `gemini-decision-1` supports it.

```java
Map<String, String> causes = new LinkedHashMap<>();
causes.put("pool", "database connection pool exhaustion");
causes.put("deploy", "a bad deployment");
causes.put("network", "a network partition");

Map<String, DecisionQuestion> questions = new LinkedHashMap<>();
questions.put("is_outage", DecisionQuestion.noul("Is this an active production outage?"));
questions.put("root_cause", DecisionQuestion.choice("What is the most likely root cause?", causes));
questions.put("severity", DecisionQuestion.score("How severe is this?",
        Arrays.asList("negligible", "minor", "moderate", "major", "critical")));

Decision decision = client.createDecision(DecisionRequest.builder()
        .model("gemini-decision-1")
        .input("The server returned HTTP 500 on 40% of requests for the last 10 minutes. ...")
        .questions(questions)
        .build());

decision.answer("is_outage").getNoul();           // 0.95 — probability of yes; no is 1 minus it
decision.answer("root_cause").getChoice();        // "pool"
decision.answer("root_cause").getProbabilities(); // the full distribution, summing to 1
decision.answer("severity").getScore();           // 3.11 — a weighted average, not a level index
decision.answer("severity").getLegend();          // {"0":"negligible", ... "4":"critical"}
decision.getUsage().getTotalOutputTokens();       // always 0
```

**Three question types**: `noul` (yes/no — Google's name for it), `choice` (unordered options) and `score` (ordered levels). Questions and answers are **maps keyed by id**, not lists — a different shape from OpenAI's Decisions API, and the SDK maps each vendor as that vendor defines it rather than making them look alike.

**The order of `score` levels is load-bearing**: pass them lowest first. The answer's `score` is a probability-weighted average of the level indexes, so it is fractional — with five levels, 3.11 sits just past the fourth.

**Multimodal input**:

```java
.input(Arrays.asList(
        DecisionInput.text("Screenshot from monitoring:"),
        DecisionInput.image(base64Png, "image/png", "low"),   // resolution optional
        DecisionInput.document(base64Pdf)))                   // application/pdf only
```

`audio` and `video` work too, as does referencing by URL: `DecisionInput.uri("image", url, "image/png")` — note that **Google fetches the URL**, so it has to be reachable from their side, not just yours. Files API URIs work as well, and a video block can take a public YouTube URL directly (`DecisionInput.uri("video", youtubeUrl, "video/mp4")`). When 2.5.0 shipped the docs said YouTube was unsupported; they have since changed. Both are confirmed live.

**Reading only some pages, or only the text layer, of a PDF** (since 2.7.0):

```java
// Pages 3–7 only, with both the page images and the text
DecisionInput.document(base64Pdf, DecisionProcessing.pages(3, 7,
        DecisionConstant.CONTENT_LAYER_PAGE_IMAGE, DecisionConstant.CONTENT_LAYER_PAGE_TEXT));

// The whole document as extracted text, no page images — no image tokens at all
DecisionInput.document(base64Pdf, DecisionProcessing.layers(DecisionConstant.CONTENT_LAYER_PAGE_TEXT));
```

**Gotcha: once `processing` is set, the default is page images only.** Without it a PDF goes as both page images and extracted text; with `processing` but no `content_layers`, only the images go and the text layer is silently dropped. So when slicing pages, list both layers as in the first example. Measured on a three-page PDF: no processing, text 233 / image 1560; pages 1–3 with no layers, text 141 / image 1560 — identical to page_image only; page_text only, text 161 and no image. `processing.type` is required (the only value is `"static"`); the Decisions page's field table omits it, and the factories set it.

**Another gotcha: a start page past the end of the file is not an error.** The slice is empty, the call succeeds, and the model answers without having seen the document (measured: a question the document answers yes to came back P(yes)=0.43, billing only the question's text tokens). Only `start_page` ≤ 0 and `end_page` < `start_page` are rejected.

**`resolution`, measured**: on a PDF it works — image tokens per page are 520 by default, 266 at `low`, about 1,100 at `high`. On a video referenced by URL (YouTube and an HTTPS mp4 both tried), `low` billed exactly the same as the default.

**Two places where the official page is wrong, corrected against the live API**:

1. **An input block must carry `type`.** The page describes an image block as `data` or `uri` plus `mime_type` and omits the required `type`; without it the request is rejected with `The 'type' parameter is required at 'input[0]'`. The SDK's factory methods always set it.
2. **A `noul` question's `criteria` is not ignored.** The page's field table says criteria is unused for `noul`, while its examples pass one. Measured, the examples are right: the same question answered 0.9514 without criteria and 0.9464 with, and input tokens rose from 119 to 149 — it is sent, billed and acted on. Hence the three-argument `DecisionQuestion.noul(instructions, trueDescription, falseDescription)`.

**This endpoint is snake_case** (`total_input_tokens`, `input_tokens_by_modality`, `mime_type`), unlike the camelCase the rest of the Gemini API uses. The Gemini client's mapper sets no naming strategy, so every such field carries an explicit `@JsonProperty`, with mutation tests behind them — a missing one would simply read as null forever.

**Not supported** (per the official page): context caching, the Batch API, Flex and Priority inference, conversation history, thought blocks, tool-call blocks and `gs://` URIs. A question's `instructions` accepts text only (the docs also allow `TextContent` / `TextContent[]`; measured, they give exactly the same result as the equivalent string, so the SDK keeps `String`).

**Limits**: 1–1000 questions; a 262144-token context window across the input and all questions; 2–255 choice options; 2–255 score levels (2–10 recommended); 100MB of inline data per request, 50MB for PDFs; 15MB per external URL. A safety block returns HTTP 400 with **no `answers`**, so it surfaces as a thrown exception rather than a `Decision` with holes in it.

### Gemini GenerationConfig completed, and the topK type corrected (2.6.0)

Filled in after a field-by-field comparison with the v1beta **discovery document** (`generativelanguage.googleapis.com/$discovery/rest?version=v1beta`) — the machine-readable contract rather than a prose page.

**`topK` changed from `Float` to `Integer`.** The discovery document types it int32. Before the change, `.topK(5.5f)` compiled and was a guaranteed 400: `Invalid value at 'generation_config.top_k' (TYPE_INT32), 5.5`. Whole-valued floats such as `5.0f` were always accepted, so nothing wrong went over the wire — the type merely permitted a value that could not succeed. `topK` must also be non-negative (`-1` is rejected).

**Structured output**:

```java
Map<String, Schema> props = new LinkedHashMap<>();
props.put("ok", Schema.builder().type("BOOLEAN").build());
props.put("why", Schema.builder().type("STRING").build());

.generationConfig(ChatRequest.GenerationConfig.builder()
        .responseMimeType("application/json")
        .responseSchema(Schema.builder().type("OBJECT").properties(props)
                .required(Collections.singletonList("ok"))
                .propertyOrdering(Arrays.asList("ok", "why"))   // verified to be honoured
                .build())
        .build())
```

`Schema` type names are **upper case** (`OBJECT`, `STRING`, `BOOLEAN`, ...), unlike plain JSON Schema's lower case. `enum` is a Java keyword, so the field is `enumValues`; the wire name is still `enum`.

To hand over a plain JSON Schema instead, use `responseJsonSchema` (typed `any` in the discovery document, so the SDK takes an `Object` — a Map works). It also honours `additionalProperties: false`, which `responseSchema` has no field for:

```java
.responseJsonSchema(jsonSchemaAsMap)
```

**Images and speech**:

```java
.imageConfig(ImageConfig.builder().aspectRatio("16:9").imageSize("2K").build())
.speechConfig(SpeechConfig.voice("Kore"))                       // a single voice
.speechConfig(SpeechConfig.builder().languageCode("en-US")      // per-speaker voices
        .multiSpeakerVoiceConfig(MultiSpeakerVoiceConfig.builder()
                .speakerVoiceConfigs(Arrays.asList(
                        SpeakerVoiceConfig.of("Alice", "Kore"),
                        SpeakerVoiceConfig.of("Bob", "Puck"))).build()).build())
```

The audio container **differs by model**: measured `audio/L16;codec=pcm;rate=24000` on `gemini-2.5-flash-preview-tts` and `audio/wav` on `gemini-3.8-flash-tts` — read the part's mimeType rather than assuming one.

**Context caching**: `cachedContent` is a **top-level request field**, not part of generationConfig. Pass the full resource name returned when the cache was created:

```java
ChatRequest.builder().model("gemini-2.5-flash")
        .cachedContent("cachedContents/qvk6m3...")   // the full name, not just the id
        .contents(contents).build();
```

Creating and deleting caches goes through the separate `v1beta/cachedContents` endpoint, which this SDK does not wrap. The hit appears as `usageMetadata.cachedContentTokenCount`, which `Usage` already carries — a measured call reported 3302 cached of 3307 prompt tokens. Works on both the v1alpha and v1beta paths.

**Four fields deliberately left out.** The discovery document also lists `enableAffectiveDialog`, `translationConfig`, `audioTranscriptionConfig` and `responseFormat`. Measured: the first is **rejected outright** on the models reachable here; the other three are accepted and have **no observable effect** (they belong to the Live API or to modalities generateContent cannot reach). Adding them would have meant shipping fields nobody could verify, so they are not modelled — and a test in `GeminiGenerationConfigLiveSmokeTest` pins their current behaviour so it goes red if upstream changes.

### OpenAI: max_completion_tokens and the cache request parameters (2.6.0)

**`maxTokens` no longer works on current models.** Measured: gpt-5.5 and gpt-5.6-terra both answer `Unsupported parameter: 'max_tokens' is not supported with this model. Use 'max_completion_tokens' instead`, and sending both is rejected too. So before 2.6.0 the SDK **could not cap output on these models at all** — the only field it had was a guaranteed error.

```java
ChatRequest.builder().model("gpt-5.6-terra")
        .maxCompletionTokens(16)     // the one current models take
        .messages(messages).build();
```

`maxTokens` stays for models old enough to want it. The two are independent, but do not send both.

**Cache request parameters**:

```java
.promptCacheKey("tenant-A")                                   // partitions the cache
.promptCacheOptions(PromptCacheOptions.builder()
        .mode("implicit").ttl("30m").build())
```

`promptCacheKey` really does **partition** rather than merely label: with one identical prompt, key `tenant-A` wrote 1812 tokens then read back the same 1812, while key `tenant-B` sent the very same bytes and wrote 1812 afresh with nothing cached.

`promptCacheOptions` has two traps:

- **Model-gated**: gpt-5.5 answers `prompt_cache_options is not supported on this model`; it needs gpt-5.6 or later
- **`ttl` accepts only `"30m"`**: `12h` answers `Supported values are: '30m'`. The 12-hour option in OpenAI's caching guide (at 2.5x the write rate) belongs to the Responses API
- **No `prewarm` field**: the guide documents one, but this endpoint answers `Unknown parameter: 'prompt_cache_options.prewarm'`, so the SDK does not model it

`mode` is `implicit` or `explicit`. Measured, `explicit` neither read nor wrote — that mode caches only where something marks a breakpoint.

### Claude: turn-scoped system messages via clear_at (2.6.0, beta)

```java
ChatRequest.builder()
        .model("claude-opus-5-5")
        .betas(Arrays.asList("mid-conversation-system-clear-at-2026-08-21"))
        .messages(Arrays.asList(
                new ChatMessage("user", "..."),
                ChatMessage.turnScopedSystem("Keep answers to one word."),  // one turn only
                new ChatMessage("assistant", "..."),
                new ChatMessage("user", "...")))
        .build();
```

`clearAt` is `next_user_message` or `never` (the default when absent).

**Why reach for it**: injecting a reminder each turn and deleting it the next is a **history edit** — the cache misses from that point, and on models with preserved thinking every later assistant turn's thinking blocks are invalidated. A turn-scoped message is **appended fresh each turn with the old copies left in place**, which avoids both.

**Two restrictions**, both measured:

| | Result |
|---|---|
| With `cache_control` | **400** `cache_control is not permitted on a turn-scoped system message` |
| With `output_config` (so it cannot be combined with 2.4.0's per-message effort) | **400** `output_config is not permitted on a turn-scoped system message` |
| Without the beta flag | **400** `messages.N.clear_at: Extra inputs are not permitted` |
| An unknown value | **400**, with the enum in the message |

By contrast, a **plain mid-conversation system message — no `clear_at` — may carry `cache_control`** and caches normally (measured: 2409 tokens written).

**Placement** is the same as for any system message carrying content: it must follow a `user` turn (or an `assistant` turn ending in a server tool result) and must precede an `assistant` turn or end the array. As `messages[0]` it is rejected, with the server pointing at the top-level `system` parameter instead.

### Claude: Resumable Messages (2.8.0, beta)

When a response stops at `max_tokens`, at the server timeout or with `pause_turn`, the API can return a **resumption token**. Send the complete blocks back with the token and Claude continues from where it stopped instead of starting over. One assistant turn can span several requests.

```java
// The default read timeout is 10 seconds. A non-streaming request returns no bytes until the
// whole output is generated, and 32K of output takes minutes, so give it enough time.
ClaudeClient client = new ClaudeClient(apiKey, Duration.ofMinutes(15));
List<ChatMessage> question = new ArrayList<>();
question.add(new ChatMessage("user", "..."));
ChatRequest.ChatRequestBuilder req = ChatRequest.builder()
        .model("claude-opus-5-6")
        .maxTokens(32768)
        .betas(Collections.singletonList("resumption-2026-10-08"))
        .messages(question);

ChatResponse r = client.chat(req.resumption(Resumption.enabled()).build());
List<ChatMessageContent> turn = new ArrayList<>();   // one assistant message for the whole turn
int resumes = 0;
while (r.getResumptionToken() != null && resumes++ < 3) {   // your own limit: every resume is billed
    turn.addAll(r.getContent());                              // complete blocks only
    List<ChatMessage> next = new ArrayList<>(question);
    if (!turn.isEmpty()) {
        next.add(new ChatMessage("assistant", new ArrayList<>(turn)));
    }
    r = client.chat(req.messages(next).resumption(Resumption.resume(r.getResumptionToken())).build());
}
turn.addAll(r.getContent());
```

Points to know:

- **Complete blocks are in `content`; the block it stopped inside is in `incompleteContent`** (typed `incomplete_text`, `incomplete_thinking`, `incomplete_tool_use` and so on). That one is for display only: **don't send it back**. The API replays it when you resume.
- `getResumptionToken()` returns a token only when `stop_details.resumption.type` is `available`. The `available_on_other_model` token from a refusal is for retrying on another model (valid 5 minutes), and it is not returned.
- **When streaming, the SDK doesn't assemble blocks for you**:
  - Leave out a block whose `content_block_stop` has `incomplete: true`.
  - The token is in `message_delta`'s `delta.stopDetails.resumption`.
  - A resuming stream first sends the incomplete block again from its start, marked `replayed: true`. Build the block from every delta, but skip replayed ones in a display.
- A resuming request **can change only** `max_tokens`, `stream`, `serverTimeoutMinutes`, `service_tier`, `thread`, `cache_control`, `thinking.block_binding`, the authorization tokens in `mcp_servers` and the latest `container` ID. Every other field, the beta headers and the complete blocks must stay the same, key order in `tools` and `output_config` included, or it returns `resumption_request_changed`. A `max_tokens` that is too low also returns it.
- The token expires after **24 hours**. `serverTimeoutMinutes` takes 15–60 (default 60). A client timeout that is too short cuts the request first: it is still billed, and you get no token. Use `streamChat` for long output: bytes keep flowing, so even the 10-second read timeout is enough. The sample uses `chat` only for brevity.
- **Billing**: each resuming request is billed, and the earlier output counts as input. Measured: the second request's input was 69827 = the original 37059 + the first response's 32768.
- The error code is at `((ChatResponseError) e.getDetail()).getError().getDetails().getErrorCode()`, e.g. `resumption_token_invalid`.
- Message Batches don't support it.

**Measured** (2026-12-24):

| Case | Result |
|---|---|
| `max_tokens` stops at 400–16384 output tokens (Opus 5.5 / 5.6, Haiku 5.5; 8 runs) | all `unavailable`, no token |
| A stop at 32768 (Haiku 5.5, a long document as input) | `available`, a token of about 74 KB |
| Sending the complete blocks (empty `thinking` + signature) and the token back through the SDK's classes | accepted; the continued block starts with the text cut off |
| Resuming a stream to the end | 40 `replayed: true` deltas first, which join to exactly the previous incomplete text, then new output; at `end_turn`, `stop_details` has no `resumption` |
| `pause_turn` from a chain of dependent web searches (Haiku 5.5) | `available`, a token of about 2 KB; sent back through the SDK with 10 search-result blocks and accepted. The API ran the search left pending at the pause, and two resumes reached `end_turn` with 25 calls matching 25 results |
| A forged token | 400 `resumption_token_invalid` |
| `serverTimeoutMinutes(10)` | 400; the minimum is 15 |

A prompt like "write 30,000 words" usually ends at `end_turn` long before the limit. The docs' own example did too: it stopped after 5241 tokens. To force long output, make its length depend on the input, for example a paragraph-by-paragraph translation of a long document.

The SDK leaves out null-valued fields when it sends blocks back (global NON_NULL), e.g. `page_age: null` in a `web_search_tool_result`. Measured: the API doesn't treat that as a change.

**Not tested**: the server-timeout (`server_timeout`) pause.

### 2.7.0: a full audit against the official specs

Rather than one feature, this release compares **every wrapped endpoint** of all three vendors against their official specs, field by field: OpenAI's `openapi.json`, Gemini's v1beta discovery document, and Claude's official Python SDK types (generated from its spec). The comparison is scripted rather than done by reading docs, and each suspected problem was then checked against the live API.

**The spec is not the live API.** OpenAI's OpenAPI still lists `/realtime/sessions`, which now answers `Invalid URL` — so endpoints were also checked with a side-effect-free live route sweep.

#### Real failures fixed

| Problem | Symptom | Fix |
|---|---|---|
| OpenAI Realtime | `POST /v1/realtime/sessions` was removed, so `createRealtimeSession` always failed | New `createRealtimeClientSecret` (the GA `/realtime/client_secrets` endpoint); the old method is `@Deprecated` |
| `VectorStore.bytes` | Always null — it read a key the API never sends | Now `getUsageBytes()`; `getBytes()` kept and deprecated |
| `VideoJob` timestamps | All four always null — annotated with camelCase names that overrode the snake_case strategy | Wire names corrected |
| `getSingleContent()` | NullPointerException on null `choices`, ClassCastException on multi-part content, and a fake `single_content` key whenever serialized | Null-safe, safe cast, excluded from JSON |

Using the GA Realtime API:

```java
RealtimeClientSecret secret = client.createRealtimeClientSecret(
        CreateRealtimeClientSecretRequest.builder()
                .session(RealtimeSessionConfig.builder()
                        .type("realtime").model("gpt-realtime").build())
                .build());
secret.getValue();   // a short-lived key for the browser or device — a secret, do not log it
```

The GA session is shaped differently: audio settings nest under `audio.input` / `audio.output`, and `modalities` became `outputModalities`.

#### Marked `@Deprecated`

Kept, but deprecated with the reason and the replacement spelled out: Assistants / Threads / Runs (deprecated by OpenAI in favour of the Responses API), Videos, `imageVariation` (retired — use `editImage` with a prompt), `listResponses` (accepts only browser session keys, so an API key always gets 401), and `createRealtimeSession`.

#### New capabilities worth knowing, and their traps

- **OpenAI chat `refusal` is readable now.** When a model declines, `content` is null and the reason is in `refusal` — previously an SDK user just saw an empty message
- **logprobs can be read now** (OpenAI `choice.getLogprobs()`, Gemini `candidate.getLogprobsResult()`). Before, they could be requested but not read. gpt-5.x rejects logprobs outright — gpt-4.1-mini-class models return them; on the Gemini side no model reachable here has logprobs enabled
- **Function `strict`: annotate every field of the arguments class with `@JsonProperty(required = true)`.** The generated schema already sets `additionalProperties: false`, but lists a property as required only when annotated, and the server otherwise answers `'required' is required to be supplied` (both cases verified live)
- OpenAI `metadata` is only allowed when `store = true`
- Stream chunks carry `obfuscation` padding by default; `StreamOptions.includeObfuscation(false)` turns it off
- **Claude `usage.getServerToolUse()`**: web search and web fetch counts — both are **billed per request**, so a token-only bill misses them
- **Claude `tool_result` `isError`**: set it when a tool fails and Claude treats the call as failed (measured: it replied that the request timed out and it would try again) rather than reading the error text as a result
- Claude document citations: turn them on with `setCitations(ChatMessageContent.citationsEnabled())` on the document block; a returned text block's `getCitations()` is the list. The one field has a different type on each block, hence `Object`
- **Gemini `FunctionCall.getId()` / `FunctionResponse.setId()`**: pairs calls with responses when several run in parallel
- Gemini `Part.setFileData(FileData.of(uri, mime))` references a Files API upload or a YouTube URL; `Tool.urlContext()` lets the model read URLs in the prompt
- **Gemini Decisions PDF `processing`**: `DecisionInput.document(pdf, DecisionProcessing.pages(...) / layers(...))` picks pages and the text or image layer. Setting it makes page images the only default layer — see the Decisions section above. Decisions video blocks now accept YouTube URLs too
- Responses API `input_tokens_details.cache_write_tokens` — added to chat completions in 2.3.0, now on the Responses API too

#### Serialization fixes

Six derived methods (`getSingleContent()`, `isRefusal()`, `isCompleted()` and others) were being written to JSON as if they were fields. They are excluded now, and a contract test requires every property any model class serializes to be backed by a real field.

The hand-written builders of all three `ChatFunction` classes **could not set** this release's new fields (`build()` copied a fixed list). Fixed, with a contract test.

#### Not verified live

- OpenAI's Assistants / Threads / Runs / Videos / `images/variations` — 30 endpoints the configured proxy does not forward (the spec marks the first two groups deprecated and variations retired)
- Chat `refusal` / `annotations`: not reliably triggerable; covered offline only
- Gemini `logprobsResult`: no reachable model has logprobs enabled
- DeepSeek and Alibaba Bailian: no credentials on this machine

### Gemini thinking tokens and billing

On Gemini 2.5 / 3.x / 4 the thinking tokens live in `usageMetadata.thoughtsTokenCount`. They are **not included in `candidatesTokenCount`**, yet Google bills them at the output rate — billing on `candidatesTokenCount` alone undercounts.

```java
Usage usage = response.getUsageMetadata();

usage.getCandidatesTokenCount();        // the visible answer
usage.getThoughtsTokenCount();          // thinking; null when the model did not think
usage.getBillableOutputTokenCount();    // both together, i.e. what is billed as output
```

Also filled in: `cachedContentTokenCount`, `toolUsePromptTokenCount`, `trafficType`, and the four `ModalityTokenCount` breakdowns (`promptTokensDetails` / `candidatesTokensDetails` / `cacheTokensDetails` / `toolUsePromptTokensDetails`). Absent fields stay null.

**Two things matter when billing a stream:**

1. `usageMetadata` arrives on **every chunk**, not just the last one
2. Its counters are **cumulative, not per-chunk deltas** — summing them overcounts badly

So keep the last one you see:

```java
final Usage[] last = new Usage[1];
client.streamChat(request).blockingSubscribe(chunk -> {
    if (chunk != null && chunk.getUsageMetadata() != null) {
        last[0] = chunk.getUsageMetadata();      // overwrite, never accumulate
    }
});
```

**Model behaviour differs:** `gemini-4-carbon` and `gemini-3.8-flash` think by default: thinking tokens are produced and billed even without a `thinkingLevel`. Set `thinkingLevel("low")` to spend fewer of them.

> ⚠️ `gemini-4-argon` is deprecated: since December 15, 2026 its requests route automatically to `gemini-4-carbon` at Carbon rates, and new projects can't call it. Earlier versions of this README said argon doesn't think by default. **That no longer holds**: on 2026-12-24 every request without a `thinkingLevel` reported thinking tokens, so bill from `getBillableOutputTokenCount()`.

### Detecting truncation on a Claude stream

The `delta` of a `message_delta` event now exposes `stop_reason` and `stop_sequence`, so there is no need to infer truncation from `output_tokens >= max_tokens`:

```java
client.streamChat(request).blockingSubscribe(event -> {
    if ("message_delta".equals(event.getType())) {
        String reason = event.getDelta().getStopReason();   // max_tokens / end_turn / tool_use ...
        if ("max_tokens".equals(reason)) {
            // truncated
        }
    }
});
```

Content block deltas (`text_delta` / `thinking_delta` / `input_json_delta` / `signature_delta`) parse exactly as before; both fields are null on those.

### Claude API version (defaults to 2026-10-21 from 2.0.0)

From 2.0.0 the `anthropic-version` header changes from `2023-06-01` to **`2026-10-21`**, and **`temperature` / `topP` / `topK` are removed from `ChatRequest`**.

That API version no longer accepts the three parameters: sending one returns a 400 **even at its former default value** (verified: `temperature: 1.0` fails with `Extra inputs are not permitted`). Since they can no longer be sent, the fields are gone — so these call sites now fail at **compile time** rather than at runtime.

```java
// Gone in 2.0.0; this no longer compiles
ChatRequest.builder().model("claude-opus-5").temperature(0.2f)

// Just drop it
ChatRequest.builder().model("claude-opus-5").maxTokens(1024).build();
```

Per Anthropic: newer models (Claude 4.7 and later) only ever accepted the defaults, so the parameters meant nothing there; on older models a lowered `temperature` loses its effect and **no other setting replaces it**.

The version is still selectable, but note it **cannot** bring sampling back — the fields no longer exist:

```java
ClaudeClient client = new ClaudeClient(
        API_KEY, Duration.ofSeconds(60), null, ClaudeClient.LEGACY_ANTHROPIC_VERSION);
```

It is there for other cases, such as an Amazon Bedrock deployment on a model older than Claude 4.7, which `2026-10-21` does not cover.

The version's other changes do not affect this SDK: `citations` in user messages (no such field here) and the Admin API renames (not covered). But a `document` block placed directly in an `assistant` message now returns a 400 — documents belong in `user` messages.

Authentication is unchanged and still uses `x-api-key`. The official SDKs switching to `Authorization: Bearer` is internal to them; the API accepts either header.

### between_tools thinking

`Thinking.betweenTools()` turns off up-front thinking while keeping the progress updates the model writes between tool calls.

```java
ChatRequest.builder()
        .model("claude-sonnet-5-5")
        .thinking(Thinking.betweenTools())
        .tools(tools)
        .maxTokens(2048)
        .build();
```

**Claude Sonnet 5.5 only** — every other model returns a 400. It exists because Sonnet 5.5 rejects `Thinking.disabled()`, making `between_tools` its only way to reduce thinking. Limits: accepted at effort `high` or below, and it takes no other field, so `display` cannot be combined with it. With no tools in the request the response is plain text.

Check `capabilities.thinking.types.between_tools.supported` on the Models API before sending it to an untested model.

openAI vision：

```java

@Test
public void vision() throws IOException {
    String imagePath = "222.jpg";
    Path path = Paths.get(imagePath);
    // read file
    byte[] imageBytes = Files.readAllBytes(path);

    InputStream is = new BufferedInputStream(new FileInputStream(imagePath));
    String mimeType = URLConnection.guessContentTypeFromStream(is);

    // convert image to base64 data
    String base64Image = Base64.getEncoder().encodeToString(imageBytes);
    base64Image = "data:" + mimeType + ";base64," + Base64.getEncoder().encodeToString(imageBytes);
    String url = "https://upload.wikimedia.org/wikipedia/commons/thumb/d/dd/Gfp-wisconsin-madison-the-nature-boardwalk.jpg/2560px-Gfp-wisconsin-madison-the-nature-boardwalk.jpg";

    OpenaiClient client = new OpenaiClient(API_KEY, Duration.ofSeconds(120));
    List<ChatMessage> messages = new ArrayList<>();

    ChatMessageContent content = new ChatMessageContent();
    ChatMessageContent.ImageUrl imageUrl = new ChatMessageContent.ImageUrl();
    // imageUrl.setUrl(url);
    imageUrl.setUrl(base64Image);
    content.setType("image_url");
    content.setImageUrl(imageUrl);
    ChatMessageContent content2 = new ChatMessageContent();
    content2.setType("text");
    content2.setText("what is this?");

    ChatMessage chatMessage = new ChatMessage("user", Arrays.asList(content, content2));
    messages.add(chatMessage);

    ChatRequest request = ChatRequest.builder()
            .model("gpt-4o")
            .messages(messages)
            .build();
    Flowable<StreamChatResponse> response = client.streamChat(request);
    response.doOnNext(s -> {
        System.out.println(s.getSingleContent());
    }).blockingSubscribe();
}
```

### Customizing the URL and Timeout

```java
ClaudeClient client = new ClaudeClient(API_KEY, Duration.ofSeconds(100), "https://example.com");
```

### Using an HTTP Proxy

```java

@Test
public void proxyChat() {
    String host = "127.0.0.1";
    int port = 7890;
    Proxy proxy = new Proxy(Proxy.Type.HTTP, new InetSocketAddress(host, port));

    ClaudeClient client = new ClaudeClient(API_KEY, Duration.ofSeconds(60), proxy);

    List<ChatMessage> messages = new ArrayList<>();
    messages.add(new ChatMessage("user", "introduce yourself pls"));
    ChatRequest request = ChatRequest.builder()
            .model("claude-opus-5")
            .messages(messages)
            .maxTokens(1024)
            .build();
    try {
        ChatResponse response = client.chat(request);
        System.out.println(response.getContent().get(0).getText());
    } catch (VacSdkException e) {
        // detail carries the raw server error object; for Claude it is a ChatResponseError
        if (e.getDetail() instanceof ChatResponseError) {
            ChatResponseError detail = (ChatResponseError) e.getDetail();
            System.out.println(detail.getError().getMessage());
        }
    }
}
```

## Upgrading from 1.9.x to 1.10.0

`ChatRequest.getSystem()` now returns `Object` instead of `String`, so that the system prompt can be sent as text
blocks carrying a cache breakpoint.

The builder keeps a `system(String)` overload, so **existing builder code is unaffected**. Only code that assigns
`getSystem()` straight to a `String` needs a change:

```java
// before
String sys = request.getSystem();
// after
String sys = (String) request.getSystem();
```

## Additional Information

You can view code examples in ClaudeTest, GeminiTest and OpenaiTest / OpenaiAssistantTest (they need real API keys).

`src/test/java/me/vacuity/ai/sdk/test/unit/` holds the offline tests that need no credentials; `mvn test` runs only
those by default.

## FAQ

### What models are supported?

Mainstream models from Claude, Google Gemini and OpenAI, plus OpenAI-compatible vendors such as xAI Grok and DeepSeek.
Use whichever model IDs are currently live for each vendor — retired models return a 404.

### Are there many other functions of OpenAI that this SDK does not support?

OpenAI currently has corresponding SDK support on GitHub (such as: https://github.com/TheoKanning/openai-java), so it is
not an urgent need, perhaps it will be supported in the future.

## License

Published under the MIT License
