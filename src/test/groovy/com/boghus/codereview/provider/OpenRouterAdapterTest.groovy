package com.boghus.codereview.provider

import org.junit.jupiter.api.Test

import static org.assertj.core.api.Assertions.assertThat
import static org.assertj.core.api.Assertions.assertThatThrownBy

class OpenRouterAdapterTest {
    @Test
    void 'builds OpenAI-compatible chat messages with trusted instructions separated from repository content'() {
        ReviewRequest request = new ReviewRequest('system rules', 'developer rules', 'review this diff', 'untrusted diff')
        Map<String, Object> payload = OpenRouterAdapter.buildPayload(request, 'openrouter/free')
        List<Map<String, Object>> messages = (List<Map<String, Object>>) payload.messages

        assertThat(payload.model).isEqualTo('openrouter/free')
        assertThat(payload.temperature).isEqualTo(0.1)
        assertThat(payload.max_tokens).isEqualTo(OpenRouterAdapter.MAX_OUTPUT_TOKENS)
        assertThat(payload).doesNotContainKey('max_completion_tokens')
        assertThat(payload).doesNotContainKey('response_format')
        assertThat(payload).doesNotContainKey('provider')
        assertThat(messages).hasSize(2)
        assertThat(messages[0].role).isEqualTo('system')
        assertThat(messages[0].content.toString()).isEqualTo('system rules\n\ndeveloper rules')
        assertThat(messages[1].role).isEqualTo('user')
        assertThat(messages[1].content.toString()).isEqualTo('review this diff\n\nuntrusted diff')
    }

    @Test
    void 'extracts assistant content from chat completions response'() {
        Map<String, Object> response = [choices: [[message: [role: 'assistant', content: '{"findings":[]}']]]]
        assertThat(OpenRouterAdapter.extractContent(response)).isEqualTo('{"findings":[]}')
    }

    @Test
    void 'returns null for malformed or empty chat completions response'() {
        assertThat(OpenRouterAdapter.extractContent([choices: []])).isNull()
        assertThat(OpenRouterAdapter.extractContent([choices: [[message: [content: null]]]])).isNull()
        assertThat(OpenRouterAdapter.extractContent('not-json')).isNull()
    }

    @Test
    void 'describes an empty response with metadata only'() {
        Map<String, Object> response = [
            id     : 'gen-123',
            model  : 'vendor/reasoning-model:free',
            provider: 'SomeProvider',
            choices: [[
                finish_reason       : 'length',
                native_finish_reason: 'max_tokens',
                message             : [role: 'assistant', content: '', reasoning: 'private chain of thought']
            ]],
            usage  : [completion_tokens: 8192, completion_tokens_details: [reasoning_tokens: 8192]]
        ]

        String description = OpenRouterAdapter.describeEmptyResponse(response)

        assertThat(description).isEqualTo(
            'id=gen-123, model=vendor/reasoning-model:free, provider=SomeProvider, choices=1, ' +
                'finish_reason=length, native_finish_reason=max_tokens, completion_tokens=8192, ' +
                'reasoning_tokens=8192, reasoning_present=true'
        )
        assertThat(description).doesNotContain('private chain of thought')
        assertThat(RuntimeErrorSanitizer.sanitize(description)).isEqualTo(description)
    }

    @Test
    void 'describes an empty response that carries a provider error code'() {
        Map<String, Object> response = [
            model  : 'vendor/model:free',
            choices: [[finish_reason: 'error', message: [content: null], error: [code: 502, message: 'upstream detail']]]
        ]

        String description = OpenRouterAdapter.describeEmptyResponse(response)

        assertThat(description).contains('finish_reason=error', 'error_code=502', 'reasoning_present=false')
        assertThat(description).doesNotContain('upstream detail')
    }

    @Test
    void 'describes a response without choices'() {
        assertThat(OpenRouterAdapter.describeEmptyResponse([choices: []])).contains('choices=0', 'finish_reason=null')
        assertThat(OpenRouterAdapter.describeEmptyResponse('not-json')).contains('choices=0')
    }

    @Test
    void 'rejects blank API key and model'() {
        assertThatThrownBy { new OpenRouterAdapter(' ', 'openrouter/free') }
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining('API key')
        assertThatThrownBy { new OpenRouterAdapter('key', ' ') }
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining('model')
    }

    @Test
    void 'classifies payment and rate limits as quota failures'() {
        assertThat(OpenRouterAdapter.translateStatus(402).category).isEqualTo(AiProviderErrorCategory.QUOTA)
        assertThat(OpenRouterAdapter.translateStatus(402).userMessage).contains('credits')
        assertThat(OpenRouterAdapter.translateStatus(429).category).isEqualTo(AiProviderErrorCategory.QUOTA)
    }

    @Test
    void 'classifies request timeouts as timeout failures'() {
        assertThat(OpenRouterAdapter.translateStatus(408).category).isEqualTo(AiProviderErrorCategory.TIMEOUT)
        assertThat(OpenRouterAdapter.translateStatus(504).category).isEqualTo(AiProviderErrorCategory.TIMEOUT)
    }

    @Test
    void 'classifies server errors as temporary unavailability'() {
        assertThat(OpenRouterAdapter.translateStatus(500).category).isEqualTo(AiProviderErrorCategory.UNAVAILABLE)
        assertThat(OpenRouterAdapter.translateStatus(502).category).isEqualTo(AiProviderErrorCategory.UNAVAILABLE)
        assertThat(OpenRouterAdapter.translateStatus(503).category).isEqualTo(AiProviderErrorCategory.UNAVAILABLE)
    }
}
